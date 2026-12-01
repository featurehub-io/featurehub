package io.featurehub.events.local

import io.cloudevents.CloudEvent
import io.featurehub.events.CloudEventConfig
import io.featurehub.events.CloudEventConfigDiscovery
import io.featurehub.events.CloudEventConfigDiscoveryProcessor
import io.featurehub.events.CloudEventPublisherConfig
import io.featurehub.events.CloudEventSubscriberConfig
import io.featurehub.lifecycle.LifecyclePriority
import io.featurehub.lifecycle.LifecycleShutdown
import io.featurehub.lifecycle.LifecycleStarted
import io.featurehub.utils.ExecutorSupplier
import io.featurehub.utils.FallbackPropertyConfig
import io.opentelemetry.context.Context
import jakarta.inject.Inject
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutorService
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * A single in-process subscriber. Each one has its own single threaded executor so events are delivered to it
 * serially and in the order they were handed over, the same way a NATS subscription delivers on a single dispatcher.
 *
 * The executor's queue is bounded. If a subscriber stalls and its queue fills, further events for it are dropped with
 * a WARN, the same way NATS drops messages for a slow consumer.
 */
class LocalSubscriber(
  val channel: String,
  val subscriber: CloudEventSubscriberConfig,
  private val executor: ExecutorService
) {
  private val dropping = AtomicBoolean(false)

  fun deliver(ce: CloudEvent) {
    try {
      executor.submit {
        try {
          // the handler already applies cloudEventsInclude and routes into the correct ceRegistry
          subscriber.handler(ce)
        } catch (e: Exception) {
          log.error("local: subscriber {} on channel {} failed to process {}", subscriber.name, channel, ce.type, e)
        }
      }

      if (dropping.compareAndSet(true, false)) {
        log.warn("local: subscriber {} on channel {} is accepting events again", subscriber.name, channel)
      }
    } catch (e: RejectedExecutionException) {
      if (executor.isShutdown) {
        log.debug("local: subscriber {} is shut down, dropping {}", subscriber.name, ce.type)
      } else if (dropping.compareAndSet(false, true)) {
        // only warn on the transition into dropping so a stalled subscriber doesn't flood the log
        log.warn("local: subscriber {} on channel {} has a full queue, dropping events (first dropped: {})",
          subscriber.name, channel, ce.type)
      } else {
        log.debug("local: subscriber {} queue full, dropping {}", subscriber.name, ce.type)
      }
    }
  }

  fun shutdown() {
    executor.shutdown()
  }

  /**
   * Waits up to [timeoutMs] for queued events to be processed, then discards whatever is left.
   *
   * @return the number of events discarded
   */
  fun awaitShutdown(timeoutMs: Long): Int {
    if (timeoutMs > 0 && executor.awaitTermination(timeoutMs, TimeUnit.MILLISECONDS)) {
      return 0
    }

    return executor.shutdownNow().size
  }

  companion object {
    private val log: Logger = LoggerFactory.getLogger(LocalSubscriber::class.java)
  }
}

/**
 * The in-process ("local") eventing platform. It is a loopback: every event published on a channel is delivered
 * straight to the subscribers of the same channel in this process. It is driven by the same cloud-events.yaml
 * discovery and tags as NATS, so the routing is identical to a NATS round trip from a single instance.
 *
 * Only used when no external eventing platform is enabled and cloudevents.local.enabled=true.
 */
@LifecyclePriority(priority = LifecyclePriority.APPLICATION_PRIORITY_END)
class LocalConfiguredSource @Inject constructor(
  private val ceConfigDiscovery: CloudEventConfigDiscovery,
  private val executorSupplier: ExecutorSupplier
) : LifecycleStarted, LifecycleShutdown, CloudEventConfigDiscoveryProcessor {
  private val subscribersByChannel = ConcurrentHashMap<String, CopyOnWriteArrayList<LocalSubscriber>>()
  private val publishedChannels = mutableSetOf<String>()
  private val queueSize = FallbackPropertyConfig.getConfig(QUEUE_SIZE_PROPERTY)?.toIntOrNull()?.takeIf { it > 0 }
    ?: DEFAULT_QUEUE_SIZE
  private val shutdownTimeoutMs = FallbackPropertyConfig.getConfig(SHUTDOWN_TIMEOUT_PROPERTY)?.toLongOrNull()
    ?: DEFAULT_SHUTDOWN_TIMEOUT_MS

  override fun started() {
    ceConfigDiscovery.discover(PLATFORM, this)

    publishedChannels.filter { subscribersByChannel[it].isNullOrEmpty() }.forEach { channel ->
      log.info("local: channel {} has publishers but no in-process subscribers; events will be dropped", channel)
    }
  }

  override fun processPublisher(publisher: CloudEventPublisherConfig, config: CloudEventConfig) {
    val channel = config.name
    publishedChannels.add(channel)

    // subscribers are resolved at publish time, discovery processes all publishers before any subscribers.
    // we use the logical channel name, the transport channel names are irrelevant in-process. There is no network
    // so there is no point compressing.
    config.registerPublisher(publisher, channel, false) { ce ->
      val subs = subscribersByChannel[channel]
      if (subs.isNullOrEmpty()) {
        log.debug("local: no in-process subscriber for {} on {}", ce.type, channel)
      } else {
        subs.forEach { it.deliver(ce) }
      }
    }
  }

  override fun processSubscriber(subscriber: CloudEventSubscriberConfig, config: CloudEventConfig) {
    log.trace("local: subscriber {} listening on channel {}", subscriber.name, config.name)
    subscribersByChannel.computeIfAbsent(config.name) { CopyOnWriteArrayList() }
      .add(LocalSubscriber(config.name, subscriber, Context.taskWrapping(
        executorSupplier.executorService(1, 1, 0L, TimeUnit.MILLISECONDS, ArrayBlockingQueue(queueSize), null, null))))
  }

  /**
   * Stops accepting events, gives the subscribers up to cloudevents.local.shutdown-timeout-ms (in total) to finish
   * what is already queued, and logs how many events were discarded.
   */
  override fun shutdown() {
    val subs = subscribersByChannel.values.flatten()
    subscribersByChannel.clear()

    subs.forEach { it.shutdown() }

    val deadline = System.currentTimeMillis() + shutdownTimeoutMs
    subs.forEach { sub ->
      val dropped = sub.awaitShutdown(deadline - System.currentTimeMillis())
      if (dropped > 0) {
        log.warn("local: subscriber {} on channel {} discarded {} queued events on shutdown",
          sub.subscriber.name, sub.channel, dropped)
      }
    }
  }

  /**
   * for testing
   */
  fun subscribers(channel: String): List<LocalSubscriber> = subscribersByChannel[channel] ?: listOf()

  companion object {
    const val PLATFORM = "local"
    const val QUEUE_SIZE_PROPERTY = "cloudevents.local.queue-size"
    const val SHUTDOWN_TIMEOUT_PROPERTY = "cloudevents.local.shutdown-timeout-ms"
    const val DEFAULT_QUEUE_SIZE = 10000
    const val DEFAULT_SHUTDOWN_TIMEOUT_MS = 5000L
    private val log: Logger = LoggerFactory.getLogger(LocalConfiguredSource::class.java)
  }
}
