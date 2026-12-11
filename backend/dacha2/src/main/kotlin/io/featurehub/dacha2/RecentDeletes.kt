package io.featurehub.dacha2

import com.google.common.cache.Cache
import com.google.common.cache.CacheBuilder
import io.featurehub.utils.FallbackPropertyConfig
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Remembers recent deletes, so an event sent before a delete but arriving after it cannot bring back what was
 * deleted. MR's cache events reach Dacha2 through several thread pools, so two events for the same thing can arrive
 * in either order.
 *
 * - Environments and service accounts are deleted with version Long.MAX_VALUE, so a late event cannot be told apart
 *   from a real change after the delete (an environment published again). For a while after a delete neither is
 *   trusted: the caller drops it from the cache and lets the next request ask MR, which knows.
 * - A feature is deleted with its own version, and bringing it back (unarchiving) raises the version, so only events
 *   at or below the deleted version are ignored.
 */
class RecentDeletes(windowSeconds: Long = windowSeconds()) {
  // id -> the sequence of its delete
  private val deleted: Cache<UUID, Long> = CacheBuilder.newBuilder()
    .expireAfterWrite(windowSeconds, TimeUnit.SECONDS).maximumSize(MAXIMUM_REMEMBERED).build()

  private val sequence = AtomicLong()

  private val deletedFeatures: Cache<String, Long> = CacheBuilder.newBuilder()
    .expireAfterWrite(windowSeconds, TimeUnit.SECONDS).maximumSize(MAXIMUM_REMEMBERED).build()

  /** an environment or service account was deleted */
  fun deleted(id: UUID) {
    deleted.put(id, sequence.incrementAndGet())
  }

  /** was this environment or service account deleted recently? if so, an event for it cannot be trusted */
  fun recentlyDeleted(id: UUID): Boolean = deleted.getIfPresent(id) != null

  /** where deletes are up to: take it before asking MR for something, to pass to [deletedSince] afterwards */
  fun sequence(): Long = sequence.get()

  /**
   * Was this environment or service account deleted after [sequence] was taken? MR may have answered from before the
   * delete, so its answer can't be trusted. One deleted before then, MR knew about: if it answered, it is back.
   */
  fun deletedSince(id: UUID, sequence: Long): Boolean = (deleted.getIfPresent(id) ?: return false) > sequence

  private fun featureKey(environmentId: UUID, featureId: UUID) = "${environmentId}/${featureId}"

  fun featureDeleted(environmentId: UUID, featureId: UUID, version: Long) {
    // a late delete from before the feature was brought back and deleted again must not lower the version
    deletedFeatures.asMap().merge(featureKey(environmentId, featureId), version) { old, new -> maxOf(old, new) }
  }

  /**
   * Is this event for a feature older than its delete? A newer one (the feature brought back) is not, and the delete
   * is then forgotten.
   */
  fun featureEventIsStale(environmentId: UUID, featureId: UUID, version: Long): Boolean {
    val key = featureKey(environmentId, featureId)
    val deletedVersion = deletedFeatures.getIfPresent(key) ?: return false

    if (version <= deletedVersion) {
      return true
    }

    deletedFeatures.invalidate(key)
    return false
  }

  companion object {
    const val DEFAULT_WINDOW_SECONDS = 300L
    const val MAXIMUM_REMEMBERED = 100_000L

    fun windowSeconds(): Long =
      FallbackPropertyConfig.getConfig("dacha2.cache.recent-delete-seconds")?.trim()?.toLongOrNull()
        ?.takeIf { it > 0 } ?: DEFAULT_WINDOW_SECONDS
  }
}
