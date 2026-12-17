package io.featurehub.mr.auth

import java.time.Clock
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ceil
import kotlin.math.min

/**
 * In-memory token buckets, one per key: each holds up to [perMinute] requests and refills at [perMinute] a minute.
 * They are per server, so a limit applies on each MR on its own.
 *
 * The number of buckets is bounded by [maxKeys], as the keys can come from callers (any well-formed token value).
 * A full bucket is the same as no bucket, so those are dropped first; if every bucket is in use, a new key isn't
 * limited (other limits still apply) rather than growing without bound. A scan for full buckets that frees none isn't
 * tried again for [rescanMillis], so a caller sending new keys while every bucket is in use can't make each request
 * pay for a scan of them all.
 */
class RateLimiter @JvmOverloads constructor(
  private val perMinute: Int,
  private val maxKeys: Int = 50_000,
  var clock: Clock = Clock.systemUTC(),
  private val rescanMillis: Long = 1_000,
) {
  private class Bucket(var tokens: Double, var at: Long)

  private val buckets = ConcurrentHashMap<String, Bucket>()

  // until when a scan isn't worth trying, after one that freed nothing
  @Volatile
  private var noScanUntil = 0L

  /** how many scans for full buckets have run, for tests */
  @Volatile
  var scans = 0
    private set

  val enabled: Boolean
    get() = perMinute > 0

  private val perMilli: Double
    get() = perMinute / 60_000.0

  /**
   * Takes one request from [key]'s bucket.
   *
   * @return 0 if the request may go ahead, otherwise how many seconds until it could
   */
  fun acquire(key: String): Long {
    if (!enabled) return 0

    val now = clock.millis()
    if (!buckets.containsKey(key) && buckets.size >= maxKeys) {
      if (now < noScanUntil) return 0
      evictFull(now)
      if (buckets.size >= maxKeys) {
        noScanUntil = now + rescanMillis
        return 0
      }
    }

    val bucket = buckets.computeIfAbsent(key) { Bucket(perMinute.toDouble(), now) }
    synchronized(bucket) {
      refill(bucket, now)
      if (bucket.tokens >= 1.0) {
        bucket.tokens -= 1.0
        return 0
      }
      return ceil((1.0 - bucket.tokens) / perMilli / 1000.0).toLong().coerceAtLeast(1)
    }
  }

  private fun refill(bucket: Bucket, now: Long) {
    if (now > bucket.at) {
      bucket.tokens = min(perMinute.toDouble(), bucket.tokens + (now - bucket.at) * perMilli)
      bucket.at = now
    }
  }

  private fun evictFull(now: Long) {
    scans++
    buckets.entries.removeIf { (_, bucket) ->
      synchronized(bucket) {
        refill(bucket, now)
        bucket.tokens >= perMinute
      }
    }
  }

  /** how many keys have a bucket, for tests */
  fun size(): Int = buckets.size
}
