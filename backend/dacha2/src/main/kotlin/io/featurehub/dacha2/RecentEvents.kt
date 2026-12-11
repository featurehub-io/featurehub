package io.featurehub.dacha2

import com.google.common.cache.Cache
import com.google.common.cache.CacheBuilder
import io.featurehub.dacha.model.CacheServiceAccount
import io.featurehub.dacha.model.PublishAction
import io.featurehub.dacha.model.PublishFeatureValue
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
 *   already applied changes nothing.
 *
 * It is kept for the same window as [RecentDeletes]: events are out of order by seconds, not minutes.
 */
class RecentEvents(windowSeconds: Long = RecentDeletes.windowSeconds()) {
  private val environmentVersions: Cache<UUID, Long> = CacheBuilder.newBuilder()
    .expireAfterWrite(windowSeconds, TimeUnit.SECONDS).maximumSize(MAXIMUM_REMEMBERED).build()

  private val serviceAccounts: Cache<UUID, CacheServiceAccount> = CacheBuilder.newBuilder()
    .expireAfterWrite(windowSeconds, TimeUnit.SECONDS).maximumSize(MAXIMUM_REMEMBERED).build()

  private val featureEvents: Cache<UUID, EnvironmentFeatureEvents> = CacheBuilder.newBuilder()
    .expireAfterWrite(windowSeconds, TimeUnit.SECONDS).maximumSize(MAXIMUM_ENVIRONMENTS).build()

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

  /** remembers a feature event for its environment */
  fun featureEvent(event: PublishFeatureValue) {
    featureEvents.get(event.environmentId) { EnvironmentFeatureEvents() }.record(sequence.incrementAndGet(), event)
  }

  /** the sequence of the last feature event remembered for this environment, 0 if none */
  fun latestFeatureEvent(envId: UUID): Long = featureEvents.getIfPresent(envId)?.latest ?: 0

  /**
   * The feature events remembered for this environment after the given sequence, oldest first, and the sequence of the
   * last of them.
   */
  fun featureEventsAfter(envId: UUID, after: Long): Pair<List<PublishFeatureValue>, Long> =
    featureEvents.getIfPresent(envId)?.after(after) ?: Pair(listOf(), after)

  companion object {
    const val MAXIMUM_REMEMBERED = 100_000L
    const val MAXIMUM_ENVIRONMENTS = 10_000L
  }
}

/**
 * The feature events of one environment. Only what can still matter is kept for each feature: the newest delete, the
 * newest version of the feature, and the newest value. Applying those in turn leaves a feature as all of its events
 * would, as each is applied only if it is newer than what is there.
 */
class EnvironmentFeatureEvents {
  private class Recorded(val sequence: Long, val event: PublishFeatureValue)

  private class FeatureEvents {
    var delete: Recorded? = null
    var feature: Recorded? = null
    var value: Recorded? = null

    fun all() = listOfNotNull(delete, feature, value)
  }

  private val features = ConcurrentHashMap<UUID, FeatureEvents>()

  @Volatile
  var latest: Long = 0
    private set

  fun record(sequence: Long, event: PublishFeatureValue) {
    if (event.action == PublishAction.EMPTY) return
    val featureVersion = event.feature.feature.version
    val recorded = Recorded(sequence, event)

    features.compute(event.feature.feature.id) { _, existing ->
      val events = existing ?: FeatureEvents()

      if (event.action == PublishAction.DELETE) {
        if ((events.delete?.event?.feature?.feature?.version ?: Long.MIN_VALUE) <= featureVersion) events.delete = recorded
      } else {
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

  fun after(after: Long): Pair<List<PublishFeatureValue>, Long> {
    val last = latest
    val events = features.values.flatMap { it.all() }
      .filter { it.sequence > after }
      .distinctBy { it.sequence }
      .sortedBy { it.sequence }

    return Pair(events.map { it.event }, maxOf(last, events.maxOfOrNull { it.sequence } ?: after))
  }
}
