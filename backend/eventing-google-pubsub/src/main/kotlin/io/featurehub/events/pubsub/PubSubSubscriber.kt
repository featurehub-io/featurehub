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
import io.prometheus.client.Counter
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.util.concurrent.RejectedExecutionException


interface PubSubSubscriber {
  fun start()
  fun stop()
  fun isActive(): Boolean
  fun subscriptionName(): ProjectSubscriptionName
}

/**
 * Hands each Pub/Sub message to the handler, then acknowledges or nacks it exactly once.
 *
 * What happens to a message:
 * - **acknowledged:** the handler returned true.
 * - **nacked, so Pub/Sub delivers it again after the subscription's retry backoff:** the handler returned false or
 *   threw a [RetryException]; or the handler threw an [Error] (which is then rethrown); or the handler's work was
 *   rejected by a full or stopping executor ([RejectedExecutionException]). Each is counted in
 *   `pubsub_nacked_messages`. Nothing limits how often a message is delivered again: to stop one being retried for
 *   ever, give the subscription a dead-letter policy with a maximum number of delivery attempts.
 * - **discarded (logged, counted in `pubsub_discarded_messages`, and acknowledged, so it is gone for good):** the
 *   message could not be decoded, is not a CloudEvent, or the handler threw any other exception. There is no
 *   dead-letter topic.
 *
 * The handler contract that follows from this:
 * - Throw [RetryException] (or return false) for a failure that may succeed later, such as a timeout or a downstream
 *   service being unavailable. Any other exception is treated as permanent and the message is dropped.
 * - The message is acknowledged as soon as the handler returns true, so the handler must finish its work before it
 *   returns. Work it hands off to run later is not covered: if that fails, the message is not delivered again.
 *   (The handlers that [PubsubConfiguredSource] registers decode the event and then pass it to the cloud event
 *   registry's executor, so only decoding failures, and a rejected hand-off, reach this class.)
 *
 * @param subscription the subscription's name for the metrics' `subscription` label: keep it stable across restarts
 */
class PubSubscriberMessageReceiver @JvmOverloads constructor(
  private val message: (msg: CloudEvent) -> Boolean,
  private val subscription: String = "unknown",
  private val reader: (PubsubMessage) -> CloudEvent? = { PubsubMessageFactory.createReader(it).toEvent() },
) : MessageReceiver {
  private val log: Logger = LoggerFactory.getLogger(PubSubscriberMessageReceiver::class.java)

  private enum class Outcome { ACK, NACK, DISCARD }

  override fun receiveMessage(incomingMessage: PubsubMessage, consumer: AckReplyConsumer) {
    log.debug("pubsub: received message id: {} => {}", incomingMessage.messageId, incomingMessage.attributesMap)

    val event = try {
      reader(incomingMessage)
    } catch (e: Exception) {
      discard(incomingMessage, consumer, REASON_DECODE_FAILED, "it could not be decoded", e)
      return
    }

    if (event == null) {
      discard(incomingMessage, consumer, REASON_NOT_CLOUD_EVENT, "it is not a CloudEvent", null)
      return
    }

    // decide what to do here, and ack or nack outside the try, so a failing ack or nack is never followed by a second
    // one, and a message the handler took is never counted as discarded
    var failure: Exception? = null
    var error: Error? = null
    val outcome = try {
      if (message(event)) {
        Outcome.ACK
      } else {
        nacked(REASON_DECLINED)
        Outcome.NACK
      }
    } catch (retry: RetryException) {
      nacked(REASON_RETRY)
      Outcome.NACK
    } catch (rejected: RejectedExecutionException) {
      // the executor the handler hands work to is full or shutting down: another try, or another server, can take it
      log.warn("pubsub: message {} on {} could not be handed off, it will be delivered again: {}",
        incomingMessage.messageId, subscription, rejected.message)
      nacked(REASON_REJECTED)
      Outcome.NACK
    } catch (e: Exception) {
      failure = e
      Outcome.DISCARD
    } catch (e: Error) {
      // nack rather than leave the message unresolved until its lease runs out, then let the Error carry on
      log.error("pubsub: message {} on {} failed with an error, it will be delivered again",
        incomingMessage.messageId, subscription, e)
      nacked(REASON_ERROR)
      error = e
      Outcome.NACK
    }

    when (outcome) {
      Outcome.ACK -> resolve(incomingMessage, "ack") { consumer.ack() }
      Outcome.NACK -> resolve(incomingMessage, "nack") { consumer.nack() }
      Outcome.DISCARD -> discard(incomingMessage, consumer, REASON_HANDLER_FAILED, "processing it failed", failure)
    }

    error?.let { throw it }
  }

  private fun resolve(message: PubsubMessage, action: String, call: () -> Unit) {
    try {
      call()
    } catch (e: Exception) {
      // don't try again: Pub/Sub delivers it again once its ack deadline passes
      log.error("pubsub: failed to {} message {} on {}", action, message.messageId, subscription, e)
    }
  }

  private fun nacked(reason: String) {
    nackedMessages.labels(reason, subscription).inc()
  }

  private fun discard(message: PubsubMessage, consumer: AckReplyConsumer, reason: String, description: String,
                      e: Exception?) {
    // The attributes are set by whoever published the message, so they are only logged at debug. The type and id say
    // which event it was. The metric shows the rate, so a burst of bad messages doesn't need its own alert from here.
    log.warn("pubsub: discarding message {} on {} (type {}, id {}) as {}", message.messageId, subscription,
      message.getAttributesOrDefault("ce-type", "?"), message.getAttributesOrDefault("ce-id", "?"), description, e)
    log.debug("pubsub: discarded message {} attributes {}", message.messageId, message.attributesMap)
    discarded.labels(reason, subscription).inc()
    resolve(message, "ack") { consumer.ack() }
  }

  companion object {
    const val REASON_DECODE_FAILED = "decode_failed"
    const val REASON_NOT_CLOUD_EVENT = "not_cloud_event"
    const val REASON_HANDLER_FAILED = "handler_failed"
    const val REASON_DECLINED = "handler_declined"
    const val REASON_RETRY = "retry_requested"
    const val REASON_REJECTED = "handoff_rejected"
    const val REASON_ERROR = "error"

    // MetricsCollector registers each name once, however many receivers there are
    @JvmField
    val discarded: Counter = MetricsCollector.labelledCounter("pubsub_discarded_messages",
      "Pub/Sub messages dropped for good: acknowledged without being processed, as they could not be decoded or processing them failed",
      "reason", "subscription")

    @JvmField
    val nackedMessages: Counter = MetricsCollector.labelledCounter("pubsub_nacked_messages",
      "Pub/Sub messages nacked, so Pub/Sub will deliver them again",
      "reason", "subscription")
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
