package io.featurehub.events.kafka

import io.cloudevents.CloudEvent
import io.cloudevents.kafka.CloudEventDeserializer
import io.cloudevents.kafka.CloudEventSerializer
import io.featurehub.health.HealthSource
import io.featurehub.utils.FallbackPropertyConfig
import org.apache.kafka.clients.consumer.Consumer
import org.apache.kafka.clients.consumer.ConsumerConfig
import org.apache.kafka.clients.consumer.KafkaConsumer
import org.apache.kafka.clients.producer.KafkaProducer
import org.apache.kafka.clients.producer.ProducerConfig
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.common.serialization.StringDeserializer
import org.apache.kafka.common.serialization.StringSerializer
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.time.Duration
import java.util.*
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

interface KafkaCloudEventsPublisher {
  fun publish(msg: CloudEvent)
}

interface KafkaListener {
  fun close()
}

interface KafkaFactory {
  fun makePublisher(topic: String): KafkaCloudEventsPublisher
  fun makeSubscriber(
    groupId: String,
    topic: String,
    messageHandler: (CloudEvent) -> Unit
  ): KafkaListener
}

class KafkaFactoryImpl : KafkaFactory, HealthSource {
  private val log: Logger = LoggerFactory.getLogger(KafkaFactoryImpl::class.java)

  private val bootstrapServers: String = FallbackPropertyConfig.getMandatoryConfig("cloudevents.kafka.bootstrap.servers")
  private val securityProtocol: String? = FallbackPropertyConfig.getConfig("cloudevents.kafka.security.protocol")
  private val saslMechanism: String? = FallbackPropertyConfig.getConfig("cloudevents.kafka.sasl.mechanism")
  private val saslJaasConfig: String? = FallbackPropertyConfig.getConfig("cloudevents.kafka.sasl.jaas.config")
  private val producerAcks: String = FallbackPropertyConfig.getConfig("cloudevents.kafka.producer.acks", "1")
  private val producerLingerMs: String = FallbackPropertyConfig.getConfig("cloudevents.kafka.producer.linger.ms", "5")
  private val autotopicCreationForConsumer = FallbackPropertyConfig.getConfig("cloudevents.kafka.consumer.auto-topic-creation", "false")
  private val pollTimeoutMs: Long =
    FallbackPropertyConfig.getConfig("cloudevents.kafka.consumer.poll.timeout.ms", "1000").toLong()

  private val sharedProducer: KafkaProducer<String, CloudEvent> by lazy { createProducer() }
  private val consumers = ConcurrentHashMap<String, ConsumerTracker>()

  private fun baseProperties(): Properties {
    val props = Properties()
    props[ProducerConfig.BOOTSTRAP_SERVERS_CONFIG] = bootstrapServers
    if (securityProtocol != null) props["security.protocol"] = securityProtocol
    if (saslMechanism != null) props["sasl.mechanism"] = saslMechanism
    if (saslJaasConfig != null) props["sasl.jaas.config"] = saslJaasConfig
    return props
  }

  private fun createProducer(): KafkaProducer<String, CloudEvent> {
    val props = baseProperties()
    props[ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG] = StringSerializer::class.java.name
    props[ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG] = CloudEventSerializer::class.java.name
    props[ProducerConfig.ACKS_CONFIG] = producerAcks
    props[ProducerConfig.LINGER_MS_CONFIG] = producerLingerMs
    log.info("kafka: creating shared producer for {}", bootstrapServers)
    return KafkaProducer(props)
  }

  private fun createConsumerProperties(groupId: String): Properties {
    val props = baseProperties()
    props[ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG] = StringDeserializer::class.java.name
    props[ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG] = CloudEventDeserializer::class.java.name
    props[ConsumerConfig.GROUP_ID_CONFIG] = groupId
    props[ConsumerConfig.AUTO_OFFSET_RESET_CONFIG] = "latest"
    props[ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG] = "true"
    props[ConsumerConfig.ALLOW_AUTO_CREATE_TOPICS_CONFIG] = autotopicCreationForConsumer
    return props
  }

  internal inner class ConsumerTracker(
    val groupId: String,
    val topic: String,
    val handler: (CloudEvent) -> Unit,
    private val consumer: Consumer<String, CloudEvent> = KafkaConsumer(createConsumerProperties(groupId)),
    private val firstErrorPauseMs: Long = POLL_ERROR_PAUSE_MS,
    private val maxErrorPauseMs: Long = MAX_POLL_ERROR_PAUSE_MS,
  ) : KafkaListener {
    private val running = AtomicBoolean(true)
    private val closed = CountDownLatch(1)

    /**
     * false once a poll fails, and true again only after [RECOVERY_POLLS] polls in a row succeed, so errors that come
     * and go don't make it flap. A consumer that can't reach any broker at all usually gets no records rather than an
     * error, so this reports errors Kafka raises (authentication, authorisation, metadata), not whether a broker is up.
     */
    @Volatile
    var healthy = true

    // only the poll thread touches these
    private var cleanPolls = 0
    private var errorPauseMs = firstErrorPauseMs
    private var failedPolls = 0L
    private var lastFailureWarning = 0L

    init {
      consumer.subscribe(listOf(topic))
      log.info("kafka: consumer group {} subscribing to topic {}", groupId, topic)

      val thread = Thread(::pollLoop, "kafka-consumer-$groupId-$topic")
      thread.isDaemon = true
      thread.start()
    }

    private fun pollLoop() {
      try {
        while (running.get()) {
          try {
            val records = consumer.poll(Duration.ofMillis(pollTimeoutMs))
            pollSucceeded()
            for (record in records) {
              val ce = record.value()
              if (ce == null) {
                log.error("kafka: received null CloudEvent on topic {}", topic)
                continue
              }
              log.trace("kafka: received {}/{} on topic {}", ce.type, ce.subject, topic)
              try {
                handler(ce)
              } catch (e: Exception) {
                log.error("kafka: unable to process cloud event on topic {}, skipping", topic, e)
              }
            }
          } catch (e: org.apache.kafka.common.errors.WakeupException) {
            if (running.get()) {
              log.warn("kafka: unexpected wakeup on topic {}, re-polling", topic)
            }
            // if !running, exit the loop
          } catch (e: Exception) {
            pollFailed(e)
            pauseAfterPollError()
          }
        }
      } finally {
        // an interrupt would make KafkaConsumer.close() throw before releasing its resources
        val interrupted = Thread.interrupted()
        try {
          consumer.close()
        } catch (e: Exception) {
          log.warn("kafka: error closing consumer for topic {}", topic, e)
        }
        if (interrupted) {
          Thread.currentThread().interrupt()
        }
        log.info("kafka: consumer group {} unsubscribed from topic {}", groupId, topic)
      }
    }

    private fun pollSucceeded() {
      errorPauseMs = firstErrorPauseMs
      if (!healthy && ++cleanPolls >= RECOVERY_POLLS) {
        log.info("kafka: polling topic {} is working again after {} failed polls", topic, failedPolls)
        healthy = true
        failedPolls = 0
      }
    }

    private fun pollFailed(e: Exception) {
      cleanPolls = 0
      failedPolls++
      if (healthy) {
        // the full detail once, when polling starts failing
        log.error("kafka: poll error on topic {}, will retry", topic, e)
        healthy = false
        lastFailureWarning = System.currentTimeMillis()
      } else {
        log.debug("kafka: poll error on topic {}, will retry", topic, e)
        val now = System.currentTimeMillis()
        if (now - lastFailureWarning >= FAILURE_WARNING_INTERVAL_MS) {
          log.warn("kafka: polling topic {} is still failing ({} failed polls): {}", topic, failedPolls, e.toString())
          lastFailureWarning = now
        }
      }
    }

    /**
     * A poll that fails straight away (bad credentials, say) would otherwise retry in a tight loop. The pause doesn't
     * depend on the poll timeout, which can be 0; it doubles while polls keep failing, and ends early on close.
     */
    private fun pauseAfterPollError() {
      if (Thread.interrupted()) {
        // Kafka sets the interrupt flag when a poll is interrupted. Nothing should interrupt this thread (close() is
        // how to stop it), so carry on polling rather than leave the consumer stopped and unhealthy for good.
        log.warn("kafka: consumer thread for topic {} was interrupted, carrying on polling", topic)
      }
      try {
        closed.await(errorPauseMs, TimeUnit.MILLISECONDS)
      } catch (e: InterruptedException) {
        log.warn("kafka: consumer thread for topic {} was interrupted while pausing, carrying on polling", topic)
      }
      errorPauseMs = minOf(errorPauseMs * 2, maxErrorPauseMs)
    }

    override fun close() {
      running.set(false)
      closed.countDown()
      consumer.wakeup()
    }
  }

  companion object {
    /** the first pause after a failed poll; it doubles while polls keep failing, up to [MAX_POLL_ERROR_PAUSE_MS] */
    const val POLL_ERROR_PAUSE_MS = 1000L
    const val MAX_POLL_ERROR_PAUSE_MS = 30_000L
    /** successful polls in a row before a consumer that failed is healthy again */
    const val RECOVERY_POLLS = 3
    /** while polls keep failing, how often to log a warning (each failure is logged at debug) */
    const val FAILURE_WARNING_INTERVAL_MS = 60_000L
  }

  override fun makePublisher(topic: String): KafkaCloudEventsPublisher {
    return object : KafkaCloudEventsPublisher {
      override fun publish(msg: CloudEvent) {
        try {
          log.trace("kafka: publishing {}/{} to topic {}", msg.type, msg.subject, topic)
          val record = ProducerRecord<String, CloudEvent>(topic, msg.id, msg)
          sharedProducer.send(record) { metadata, ex ->
            if (ex != null) {
              log.error("kafka: failed to publish to topic {}", topic, ex)
            } else {
              log.trace("kafka: published to topic {} partition {} offset {}", topic, metadata.partition(), metadata.offset())
            }
          }
        } catch (e: Exception) {
          log.error("kafka: unable to publish cloud event to topic {}", topic, e)
        }
      }
    }
  }

  override fun makeSubscriber(groupId: String, topic: String, messageHandler: (CloudEvent) -> Unit): KafkaListener {
    val tracker = ConsumerTracker(groupId, topic, messageHandler)
    consumers["$groupId:$topic"] = tracker
    return tracker
  }

  override val healthy: Boolean
    get() = consumers.values.all { it.healthy }

  override val sourceName: String
    get() = "kafka-factory"
}
