package io.featurehub.events.pubsub

import com.google.cloud.pubsub.v1.AckReplyConsumer
import com.google.cloud.pubsub.v1.MessageReceiver
import com.google.cloud.pubsub.v1.Subscriber
import com.google.cloud.pubsub.v1.SubscriberInterface
import com.google.pubsub.v1.ProjectSubscriptionName
import com.google.pubsub.v1.PubsubMessage
import io.cloudevents.CloudEvent
import io.cloudevents.gpubsub.PubsubMessageFactory
import io.featurehub.metrics.MetricsCollector
import org.slf4j.Logger
import org.slf4j.LoggerFactory


interface PubSubSubscriber {
  fun start()
  fun stop()
  fun isActive(): Boolean
  fun subscriptionName(): ProjectSubscriptionName
}

/**
 * Hands each Pub/Sub message to the handler. A message that cannot be read as a CloudEvent, or that the handler fails
 * on, will fail the same way every time, and there is no dead-letter topic: so it is logged, counted and acknowledged
 * rather than redelivered for ever. Only the handler can ask for a message again, by returning false or throwing a
 * RetryException.
 */
class PubSubscriberMessageReceiver(
  private val message: (msg: CloudEvent) -> Boolean,
) : MessageReceiver {
  private val log: Logger = LoggerFactory.getLogger(PubSubscriberMessageReceiver::class.java)

  override fun receiveMessage(incomingMessage: PubsubMessage, consumer: AckReplyConsumer) {
    log.debug("pubsub: received message id: {} => {}", incomingMessage.messageId, incomingMessage.attributesMap)

    val event = try {
      PubsubMessageFactory.createReader(incomingMessage).toEvent()
    } catch (e: Exception) {
      discard(incomingMessage, consumer, "it could not be decoded", e)
      return
    }

    if (event == null) {
      discard(incomingMessage, consumer, "it is not a CloudEvent", null)
      return
    }

    try {
      if (message(event)) {
        consumer.ack()
      } else {
        consumer.nack()
      }
    } catch (retry: RetryException) {
      consumer.nack() // retry
    } catch (e: Exception) {
      discard(incomingMessage, consumer, "processing it failed", e)
    }
  }

  private fun discard(message: PubsubMessage, consumer: AckReplyConsumer, reason: String, e: Exception?) {
    log.error("pubsub: discarding message {} ({}) as {}", message.messageId, message.attributesMap, reason, e)
    discarded.inc()
    consumer.ack()
  }

  companion object {
    @JvmField
    val discarded = MetricsCollector.counter("pubsub_discarded_messages",
      "Pub/Sub messages acknowledged without being processed, because they could not be decoded or processing failed")
  }
}

class PubSubSubscriberImpl(
  projectId: String, subscriptionId: String,
  receiver: MessageReceiver,
  enricher: PubSubLocalEnricher,
) : PubSubSubscriber {
  private val log: Logger = LoggerFactory.getLogger(PubSubSubscriber::class.java)
  private var subscriber: SubscriberInterface?
  private val subName: ProjectSubscriptionName

  init {
    subName = ProjectSubscriptionName.of(projectId, subscriptionId)

    log.info("pubsub: new subscription to {}", subName)

    val newBuilder = Subscriber.newBuilder(subName, receiver)

    enricher.enrichSubscriberClient(newBuilder)

    subscriber = newBuilder.build()
  }

  override fun start() {
    if (subscriber == null) {
      log.error("pubsub: error attempting to start {} - there is no configuration for it (it has been stopped)", subName)
    } else {
      log.info("pubsub: starting subscriber async {}", subName)
      subscriber!!.startAsync()
    }
  }

  override fun stop() {
    if (subscriber == null) {
      log.error("Attempting to stop {} and it is not initialized", subName)
    } else {
      log.error("Stopping {} and it is not initialized", subName)
      subscriber?.stopAsync()
    }

    subscriber = null
  }

  override fun isActive(): Boolean {
    if (subscriber == null) {
      return false
    }

    val running = subscriber!!.isRunning
    if (!running) {
      log.warn("Subscriber {} should be running and is in {} state",
        subName, subscriber!!.state())

      try {
        start() // try and make it start again
      } catch (e: Exception) {
        log.warn("Subscriber {} could not start {}", subName, e.message) // could be already starting
      }
    }

    return running
  }

  override fun subscriptionName(): ProjectSubscriptionName {
    return subName
  }
}
