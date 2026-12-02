package io.featurehub.dacha2

import io.featurehub.dacha.model.CacheServiceAccountPermission
import io.featurehub.dacha.model.PublishEnvironment
import io.featurehub.dacha.model.PublishFeatureValue
import io.featurehub.dacha.model.PublishServiceAccount
import io.featurehub.enricher.FeatureEnrichmentCache
import java.util.UUID

public const val DACHA_2_ENVIRONMENT_MISS_CACHE = "dacha2_environment_miss_cache_size"
public const val DACHA_2_SERVICE_ACCOUNT_MISS_CACHE = "dacha2_service_account_miss_cache_size"
public const val DACHA_2_PERMS_CACHE = "dacha2_perms_cache_size"
public const val DACHA_2_ENVIRONMENT_CACHE = "dacha2_environment_cache_size"
public const val DACHA_2_SERVICE_ACCOUNT_CACHE = "dacha2_service_account_cache_size"
public const val DACHA_2_SERVICE_ACCOUNT_KEY_CACHE = "dacha2_service_account_key_cache_size"
public const val DACHA_2_FEATURES_IN_CACHE = "dacha2_features_in_cache_size"
public const val DACHA_2_SERVICE_ACCOUNTS_FILTERING = "dacha2_filter_use"


data class FeatureCollection(
  val features: FeatureValues,
  val perms: CacheServiceAccountPermission,
  val serviceAccountId: UUID
)

interface Dacha2Cache {
  // we specifically DON'T want it implementing the Dacha2CacheListener interface
  fun updateServiceAccount(serviceAccount: PublishServiceAccount)
  fun updateEnvironment(env: PublishEnvironment)
  fun updateFeature(feature: PublishFeatureValue)

  fun getFeatureCollection(eId: UUID, apiKey: String, allowFiltering: Boolean = true): FeatureCollection?

  /**
   * This will throw an exception if it can't be found
   */
  fun findEnvironment(eId: UUID): FeatureValues
  fun enableCache(cacheEnable: Boolean)
  // used by delegator to ensure timer and anything else is reset
  fun closeCache()

  /**
   * Drop these entries so they are re-fetched on next use. Used when MR becomes available again after an
   * outage, to replace entries that were served from the Redis fallback.
   */
  fun invalidateEntries(environmentIds: Set<UUID>, apiKeys: Set<String>) {}
}

abstract class Dacha2BaseCache : Dacha2Cache, FeatureEnrichmentCache {
  /*
   * Updates to one environment or service account are applied one at a time. Pub/Sub can deliver two versions of the
   * same one together, the listener applies them from a thread pool, and each update reads the cached version and then
   * writes several caches: run at once, the older one can finish last and overwrite the newer one (and nothing puts it
   * right until the next update). A fixed set of locks, picked by id, keeps updates to different ids in parallel.
   */
  private val updateLocks = Array(64) { Any() }

  protected fun updateLock(id: UUID): Any = updateLocks[Math.floorMod(id.hashCode(), updateLocks.size)]
}

