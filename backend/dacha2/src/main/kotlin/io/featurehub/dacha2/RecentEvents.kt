package io.featurehub.dacha2

import com.google.common.cache.Cache
import com.google.common.cache.CacheBuilder
import com.google.common.base.Ticker
import io.featurehub.dacha.model.CacheServiceAccount
import io.featurehub.dacha.model.PublishAction
import io.featurehub.dacha.model.PublishFeatureValue
import java.time.Clock
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * What Dacha2 has recently been told, whether or not it had the environment or service account cached at the time.
 *
 * MR's cache events are not delivered in order, and the caches evict on their own, so an event can find nothing cached
 * to compare itself with:
 *
 * - an older version of an environment or service account arriving after a newer one that has since been evicted
 *   (or was never cached) would be cached as if it were current. The newest version seen is remembered, so it is not.
 * - a feature event for an environment that isn't cached (or is being loaded from MR at that moment) would be lost,
 *   and an environment cached later from an older environment event, or from MR read before the change, would serve
 *   the old feature until it next changed. Feature events are remembered and replayed onto an environment as it is
 *   cached, and onto a cached environment that is read after one it missed. They are versioned, so replaying one
 *   already applied changes nothing to a feature the environment has. Whether a replayed event may add a feature the
 *   environment's list doesn't have is for the cache to decide: see [RememberedFeatureEvent].
 *
 * It is kept for the same window as [RecentDeletes]: events are out of order by seconds, not minutes. Each feature
 * event is kept for the window from when it arrived, however busy its environment is.
 */
class RecentEvents @JvmOverloads constructor(
  private val windowSeconds: Long = RecentDeletes.windowSeconds(),
  private val newFeatureWindowSeconds: Long = EnvironmentFeatures.newFeatureWindowSeconds,
  private val clock: Clock = Clock.systemUTC(),
  maximumEnvironments: Long = MAXIMUM_ENVIRONMENTS
) {
  private val ticker = object : Ticker() {
    override fun read(): Long = TimeUnit.MILLISECONDS.toNanos(clock.millis())
  }

  private val environmentVersions: Cache<UUID, Long> = CacheBuilder.newBuilder().ticker(ticker)
    .expireAfterWrite(windowSeconds, TimeUnit.SECONDS).maximumSize(MAXIMUM_REMEMBERED).build()

  private val serviceAccounts: Cache<UUID, CacheServiceAccount> = CacheBuilder.newBuilder().ticker(ticker)
    .expireAfterWrite(windowSeconds, TimeUnit.SECONDS).maximumSize(MAXIMUM_REMEMBERED).build()

  // compute() (in featureEvent) counts as a write, so an environment's history lasts the window from its last event;
  // EnvironmentFeatureEvents drops each event older than the window itself
  private val featureEvents: Cache<UUID, EnvironmentFeatureEvents> = CacheBuilder.newBuilder().ticker(ticker)
    .expireAfterWrite(windowSeconds, TimeUnit.SECONDS).maximumSize(maximumEnvironments).build()

  private val sequence = AtomicLong()

  /**
   * Remembers this version of the environment. False if a newer version has already been seen: this one is stale.
   */
  fun environmentVersion(envId: UUID, version: Long?): Boolean {
    if (version == null) return true // MR always versions them; nothing to compare with otherwise
    var current = true
    environmentVersions.asMap().compute(envId) { _, seen ->
      if (seen != null && seen > version) {
        current = false
        seen
      } else version
    }
    return current
  }

  /**
   * Remembers this version of the service account. False if a newer version has already been seen: this one is stale.
   */
  fun serviceAccount(sa: CacheServiceAccount): Boolean {
    val version: Long = sa.version ?: return true // MR always versions them; nothing to compare with otherwise
    var current = true
    serviceAccounts.asMap().compute(sa.id) { _, seen ->
      val seenVersion: Long? = seen?.version
      if (seenVersion != null && seenVersion > version) {
        current = false
        seen
      } else sa
    }
    return current
  }

  /** the newest version of this service account seen recently, if any */
  fun newestServiceAccount(id: UUID): CacheServiceAccount? = serviceAccounts.getIfPresent(id)

  /**
   * The sequence of the last feature event remembered. An environment's feature list read (or received) after this
   * already reflects every event up to it.
   */
  fun sequence(): Long = sequence.get()

  /** remembers a feature event for its environment, and returns its sequence (0 for an EMPTY event, not remembered) */
  fun featureEvent(event: PublishFeatureValue): Long {
    if (event.action == PublishAction.EMPTY) return 0
    val seq = sequence.incrementAndGet()
    featureEvents.asMap().compute(event.environmentId) { _, existing ->
      (existing ?: EnvironmentFeatureEvents()).also { it.record(seq, clock.millis(), event) }
    }
    return seq
  }

  /** the sequence of the last feature event remembered for this environment, 0 if none */
  fun latestFeatureEvent(envId: UUID): Long = featureEvents.getIfPresent(envId)?.latest ?: 0

  /**
   * The feature events remembered for this environment after the given sequence, oldest first, and the sequence of the
   * last of them.
   */
  fun featureEventsAfter(envId: UUID, after: Long): Pair<List<RememberedFeatureEvent>, Long> {
    val now = clock.millis()
    return featureEvents.getIfPresent(envId)
      ?.after(after, now - TimeUnit.SECONDS.toMillis(windowSeconds), now - TimeUnit.SECONDS.toMillis(newFeatureWindowSeconds))
      ?: Pair(listOf(), after)
  }

  companion object {
    const val MAXIMUM_REMEMBERED = 100_000L
    const val MAXIMUM_ENVIRONMENTS = 10_000L
  }
}

/**
 * A remembered feature event, in the order it arrived ([sequence]). [recentlyCreated] says the feature had a CREATE
 * within the new-feature window: only then can the event be ahead of an environment's feature list that was read
 * before it arrived. For any other feature missing from that list, the list is more likely right: the feature was
 * deleted, and the delete never reached us.
 */
class RememberedFeatureEvent(val event: PublishFeatureValue, val sequence: Long, val recentlyCreated: Boolean)

/**
 * The feature events of one environment. Only what can still matter is kept for each feature: the newest delete, the
 * newest version of the feature, and the newest value. Applying those in turn leaves a feature as all of its events
 * would, as each is applied only if it is newer than what is there.
 */
class EnvironmentFeatureEvents {
  private class Recorded(val sequence: Long, val at: Long, val event: PublishFeatureValue)

  private class FeatureEvents {
    var delete: Recorded? = null
    var feature: Recorded? = null
    var value: Recorded? = null
    var created: Long? = null // when the newest CREATE arrived

    fun all() = listOfNotNull(delete, feature, value)

    /** forgets what is older than [since]; true if nothing is left */
    fun expire(since: Long): Boolean {
      if ((delete?.at ?: Long.MAX_VALUE) < since) delete = null
      if ((feature?.at ?: Long.MAX_VALUE) < since) feature = null
      if ((value?.at ?: Long.MAX_VALUE) < since) value = null
      if ((created ?: Long.MAX_VALUE) < since) created = null
      return delete == null && feature == null && value == null
    }
  }

  private val features = ConcurrentHashMap<UUID, FeatureEvents>()

  @Volatile
  var latest: Long = 0
    private set

  fun record(sequence: Long, at: Long, event: PublishFeatureValue) {
    if (event.action == PublishAction.EMPTY) return
    val featureVersion = event.feature.feature.version
    val recorded = Recorded(sequence, at, event)

    features.compute(event.feature.feature.id) { _, existing ->
      val events = existing ?: FeatureEvents()

      if (event.action == PublishAction.DELETE) {
        if ((events.delete?.event?.feature?.feature?.version ?: Long.MIN_VALUE) <= featureVersion) events.delete = recorded
      } else {
        if (event.action == PublishAction.CREATE) events.created = at
        if ((events.feature?.event?.feature?.feature?.version ?: Long.MIN_VALUE) <= featureVersion) events.feature = recorded

        event.feature.value?.let { value ->
          if ((events.value?.event?.feature?.value?.version ?: Long.MIN_VALUE) <= value.version) events.value = recorded
        }
      }

      events
    }

    synchronized(this) {
      if (sequence > latest) latest = sequence
    }
  }

  /**
   * The events after [after] that arrived since [since], oldest first, each saying whether its feature was created
   * since [createdSince]. Forgets the events from before [since].
   */
  fun after(after: Long, since: Long, createdSince: Long): Pair<List<RememberedFeatureEvent>, Long> {
    val last = latest
    // under the same per-feature lock as record()
    features.keys.forEach { id -> features.computeIfPresent(id) { _, events -> if (events.expire(since)) null else events } }

    val events = features.values.flatMap { events ->
      val recentlyCreated = (events.created ?: Long.MIN_VALUE) >= createdSince
      events.all().map { Pair(it, recentlyCreated) }
    }
      .filter { it.first.sequence > after }
      .distinctBy { it.first.sequence }
      .sortedBy { it.first.sequence }

    return Pair(
      events.map { RememberedFeatureEvent(it.first.event, it.first.sequence, it.second) },
      maxOf(last, events.maxOfOrNull { it.first.sequence } ?: after)
    )
  }
}
