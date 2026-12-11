package io.featurehub.dacha2

import io.featurehub.dacha2.client.MRUnavailable
import com.google.common.cache.Cache
import com.google.common.cache.CacheBuilder
import com.google.common.cache.CacheLoader
import com.google.common.cache.LoadingCache
import com.google.common.cache.RemovalListener
import io.featurehub.dacha.model.CacheServiceAccount
import io.featurehub.dacha.model.CacheServiceAccountPermission
import io.featurehub.dacha.model.PublishAction
import io.featurehub.dacha.model.PublishEnvironment
import io.featurehub.dacha.model.PublishFeatureValue
import io.featurehub.dacha.model.PublishServiceAccount
import io.featurehub.dacha2.api.Dacha2ServiceClient
import io.featurehub.enricher.EnrichmentEnvironment
import io.featurehub.metrics.MetricsCollector
import io.featurehub.utils.FallbackPropertyConfig
import jakarta.annotation.PreDestroy
import jakarta.inject.Inject
import jakarta.ws.rs.NotFoundException
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.util.*

open class Dacha2CacheImpl @Inject constructor(private val mrDacha2Api: Dacha2ServiceClient,
                                               private val featureValueFactory: FeatureValuesFactory) : Dacha2BaseCache() {
  protected val serviceAccountApiKeyCache: LoadingCache<String, CacheServiceAccount>
  protected val serviceAccountCache: Cache<UUID, CacheServiceAccount>
  protected val serviceAccountMissCache: Cache<String, Boolean>
  protected val environmentCache: LoadingCache<UUID, EnvironmentFeatures>

  // any environment id misses get put into here
  protected val environmentMissCache: Cache<UUID, Boolean>

  // environment id, environment-features
  protected val permsCache: Cache<String, CacheServiceAccountPermission>

  private var maximumServiceAccountMisses = FallbackPropertyConfig.getConfig("dacha2.cache.service-account.miss-size", "10000").toLong()

  private var maximumServiceAccountPermissionsSize = FallbackPropertyConfig.getConfig("dacha2.cache.service-account.perms-size", "10000").toLong()

  private var maximumServiceAccounts = FallbackPropertyConfig.getConfig("dacha2.cache.service-account.size", "10000").toLong()

  private var maximumEnvironments = FallbackPropertyConfig.getConfig("dacha2.cache.environment.size", "10000").toLong()

  private var maximumEnvironmentMisses = FallbackPropertyConfig.getConfig("dacha2.cache.environment.miss-size", "10000").toLong()

  private var cacheStreamedUpdates: Boolean = FallbackPropertyConfig.getConfig("dacha2.cache.all-updates") != "false"
  protected val recentDeletes = RecentDeletes()
  // environments can see feature events without being cached, so at least as many as the environment cache holds
  protected val recentEvents = RecentEvents(maximumEnvironments = FallbackPropertyConfig.getConfig(
    "dacha2.cache.recent-events.environments")?.trim()?.toLongOrNull()?.takeIf { it > 0 }
    ?: maxOf(maximumEnvironments, RecentEvents.MAXIMUM_ENVIRONMENTS))

  // a service account loaded from MR (this instance, not an equal one) -> RecentDeletes.sequence when it was read
  private val serviceAccountDeletesSequence: com.google.common.cache.Cache<CacheServiceAccount, Long> =
    com.google.common.cache.CacheBuilder.newBuilder().weakKeys().build()

  var apiKey: String? = FallbackPropertyConfig.getConfig("dacha2.cache.api-key")
  @Volatile var resettingCache: Boolean = false
  private val metricTimer = Timer()

  init {
    environmentMissCache = CacheBuilder.newBuilder()
      .maximumSize(maximumEnvironmentMisses)
      .build()

    serviceAccountMissCache = CacheBuilder.newBuilder()
      .maximumSize(maximumServiceAccountMisses)
      .build()

    permsCache = CacheBuilder.newBuilder()
      .maximumSize(maximumServiceAccountPermissionsSize)
      .build()

    // an environment leaving this cache doesn't change any service account's permissions in it, so there is no
    // removal listener: deleting an environment clears its permissions (removePermissionsForEnvironment)
    environmentCache = CacheBuilder.newBuilder()
      .maximumSize(maximumEnvironments)
      .build(object : CacheLoader<UUID, EnvironmentFeatures>() {
        override fun load(id: UUID): EnvironmentFeatures {
          try {
            val deletes = recentDeletes.sequence()
            val events = recentEvents.sequence()
            val env = mrDacha2Api.getEnvironment(id, apiKey).env
            return loadedEnvironment(id, env, deletes, events)
          } catch (nfe: NotFoundException) {
            log.trace("environment id {} does not exist", id)
            environmentMissCache.put(id, true)
            throw nfe
          } catch (e: Exception) {
            // quiet (DEBUG, counted, one WARN a minute) when MR is unavailable - an expected part of an outage
            MRUnavailable.loadFailed("environment", id, e, log)
            throw e
          }
        }
      })

    serviceAccountCache = CacheBuilder.newBuilder().maximumSize(maximumServiceAccounts / 2).build()

    serviceAccountApiKeyCache = CacheBuilder.newBuilder()
      .maximumSize(maximumServiceAccounts)
      .removalListener(RemovalListener<String, CacheServiceAccount> { notification ->
        val value = notification.value!!


        if (!resettingCache) {
          // this is cached per service account api key, it has its own removal listener
          permsCache.invalidateAll(value.permissions.map {
            permCacheKey(it.environmentId, notification.key!!)
          })
        }
      })
      .build(object : CacheLoader<String, CacheServiceAccount>() {
        override fun load(key: String): CacheServiceAccount {
          try {
            val deletes = recentDeletes.sequence()
            return loadedServiceAccount(key, mrDacha2Api.getServiceAccount(key, apiKey).serviceAccount, deletes)
          } catch (nfe: NotFoundException) {
            log.trace("service account {} does not exist", key)
            serviceAccountMissCache.put(key, true)
            throw nfe
          } catch (e: Exception) {
            MRUnavailable.loadFailed("service-account", key, e, log)
            throw e
          }
        }
      })

    // there is no real other way to keep them up to date that isn't very complex and very inaccurate
    log.info("[dacha2] starting metric timer for cache size")
    metricTimer.schedule(object : TimerTask() {
      override fun run() {
        resetMetricCounters()
      }
    }, 5000, 5000)
  }

  @PreDestroy
  override fun closeCache() {
    log.info("[dacha2] shutting down metric timer for cache size")
    metricTimer.cancel()
    // nothing is cached once closed (e.g. dropping back to passthrough); a cache that takes over resets it
    gaugeFeaturesInCache.set(0.0)
  }

  fun resetMetricCounters() {
    gaugePermsCache.set(permsCache.size().toDouble())
    gaugeEnvironmentCache.set(environmentCache.size().toDouble())

    gaugeServiceAccountCache.set(serviceAccountCache.size().toDouble())
    gaugeServiceAccountKeyCache.set(serviceAccountApiKeyCache.size().toDouble())

    gaugeEnvironmentMissCache.set(environmentMissCache.size().toDouble())
    gaugeServiceAccountMissCache.set(serviceAccountMissCache.size().toDouble())

    // counted from what is cached rather than kept up to date as environments and features come and go: there are
    // too many ways in and out (loads, events, new and deleted features, evictions) to keep a running total right
    gaugeFeaturesInCache.set(environmentCache.asMap().values.sumOf { it.featureCount }.toDouble())
  }

  fun resetCache() {
    if (!resettingCache) {
      try {
        resettingCache = true
        serviceAccountApiKeyCache.invalidateAll()
        serviceAccountCache.invalidateAll()
        serviceAccountMissCache.invalidateAll()
        environmentCache.invalidateAll()
        environmentMissCache.invalidateAll()
        permsCache.invalidateAll()
      } finally {
        resettingCache = false
      }
    }
  }

  /**
   * this causes us to double-load the api keys in, which is what we want
   */
  fun fillServiceAccountCache(key: String, serviceAccount: CacheServiceAccount) {
    if (serviceAccount.apiKeyClientSide == key) {
      serviceAccountApiKeyCache.put(serviceAccount.apiKeyServerSide, serviceAccount)
    } else {
      serviceAccountApiKeyCache.put(serviceAccount.apiKeyClientSide, serviceAccount)
    }
  }

  private fun permCacheKey(eId: UUID, apiKey: String) = "${eId}/${apiKey}"

  override fun getFeatureCollection(eId: UUID, apiKey: String, allowFiltering: Boolean): FeatureCollection? {
    // if the environment is already in the sin-bin, return not found
    environmentMissCache.getIfPresent(eId)?.let {
      log.trace("environmentMissCache: {}", eId)
      return null
    }

    // same with api key
    serviceAccountMissCache.getIfPresent(apiKey)?.let {
      log.trace("serviceMissCache: {}", apiKey)
      return null
    }

    val comboKey = permCacheKey(eId, apiKey)
    try {
      // resolved before the permissions cache is touched: this can change the api key cache, whose removal listener
      // invalidates permissions, and that must not happen inside the permissions cache's own loader
      val serviceAccount = currentServiceAccount(apiKey) ?: return null
      fillServiceAccountCache(apiKey, serviceAccount)

      var perms = permsCache.get(comboKey) {
        serviceAccount.permissions.find { it.environmentId == eId } ?: run {
          log.trace("Unable to find environment id {} in serviceAccount", serviceAccount)
          // the loader can't return null (Guava doesn't allow it), so say there is no such key
          throw InvalidKeyException()
        }
      }

      // the permissions must be the service account's own: ones worked out from an older version of it while it was
      // being replaced can be left behind in the permissions cache
      if (serviceAccount.permissions.none { it === perms }) {
        permsCache.invalidate(comboKey)
        perms = serviceAccount.permissions.find { it.environmentId == eId } ?: return null
      }

      if (perms.permissions.isEmpty()) {
        log.trace("no permissions for this service account  {}/{}", perms, comboKey)
        return null
      }

      // accessing the environment-cache can cause an exception
      val environment = currentEnvironment(eId) ?: return null

      if (allowFiltering && serviceAccount.filters != null && serviceAccount.filters!!.isNotEmpty()) {
        counterFilterUse.inc()
        return FeatureCollection(FilteredEnvironmentFeatures(environment, serviceAccount.filters!!), perms, serviceAccount.id)
      }

      return FeatureCollection(environment, perms, serviceAccount.id)
    } catch (e: Exception) {
      // Guava wraps what the loader throws
      if (e is InvalidKeyException || e.cause is InvalidKeyException) {
        log.trace("key not found in cache {}", comboKey)
      } else {
        log.trace("could not find in perms cache {}", comboKey, e)
      }
      return null
    }
  }

  override fun invalidateEntries(environmentIds: Set<UUID>, apiKeys: Set<String>) {
    environmentIds.forEach { removeEnvironment(it) }

    apiKeys.forEach { key ->
      serviceAccountApiKeyCache.getIfPresent(key)?.let { serviceAccountCache.invalidate(it.id) }
    }
    serviceAccountApiKeyCache.invalidateAll(apiKeys) // the removal listener clears the related permissions
  }

  /**
   * Removes the environment from the cache. Its cached permissions are not touched here: they don't depend on the
   * environment being cached, and a deleted environment's permissions are dropped by removePermissionsForEnvironment.
   */
  private fun removeEnvironment(envId: UUID) {
    environmentCache.invalidate(envId)
  }

  override fun findEnvironment(eId: UUID): FeatureValues {
    environmentMissCache.getIfPresent(eId)?.let {
      throw RuntimeException()
    }

    return currentEnvironment(eId) ?: throw RuntimeException()
  }

  override fun enableCache(cacheEnable: Boolean) {
  }

  fun isEnvironmentPresent(eId: UUID): Boolean {
    environmentMissCache.getIfPresent(eId)?.let {
      return false
    }

    return environmentCache.getIfPresent(eId) != null
  }

  override fun updateEnvironment(env: PublishEnvironment) {
    if (env.action == PublishAction.EMPTY) return

    synchronized(updateLock(env.environment.id)) {
      updateEnvironmentLocked(env)
    }
  }

  private fun updateEnvironmentLocked(env: PublishEnvironment) {
    val envId = env.environment.id

    if (env.action == PublishAction.DELETE) {
      // recorded first, so a load from MR in progress can tell it may be out of date
      recentDeletes.deleted(envId)
      removeEnvironment(envId)
      removePermissionsForEnvironment(envId)

      environmentMissCache.put(envId, true)
      return
    }

    if (recentDeletes.recentlyDeleted(envId)) {
      // this could be an event from before the delete arriving late, or the environment really coming back (it is
      // deleted with version MAX_VALUE, so we cannot tell). MR knows, so don't cache it: let the next request ask.
      log.debug("environment {} was deleted recently, so not trusting this {}, it will be asked for", envId, env.action)
      removeEnvironment(envId)
      environmentMissCache.invalidate(envId)
      return
    }

    if (!recentEvents.environmentVersion(envId, env.environment.version)) {
      // older than one already seen, which may since have left the cache: caching it would bring back what changed
      log.debug("ignoring {} of environment {} at version {}: a newer version has been seen", env.action, envId,
        env.environment.version)
      return
    }

    var created = false
    val oldEnv = if (cacheStreamedUpdates) {
      environmentCache.get(envId) {
        created = true
        EnvironmentFeatures(env).also { replayOntoReceivedList(it) }
      }
    } else {
      environmentCache.getIfPresent(envId)
    }

    environmentMissCache.invalidate(envId)

    // if we don't have it and it is new, lets ignore it as no-one has asked for it
    if (oldEnv == null) return
    // if we created it, its in the cache now
    if (!created) {
      if (env.environment.version >= oldEnv.environment.environment.version) {
        log.trace("environment {} is same version or newer (incoming {}, old {}), storing", envId, env.environment.version, oldEnv.environment.environment.version)
        environmentCache.put(envId, EnvironmentFeatures(env).also {
          it.keepNewerFeaturesFrom(oldEnv)
          replayOntoReceivedList(it)
        })
      } else if (log.isTraceEnabled) {
        log.trace(
          "received old update to environment {} (current {} vs incoming {}) - ignoring",
          envId,
          oldEnv.environment.environment.version,
          env.environment.version
        )
      }
    }
  }

  override fun updateServiceAccount(serviceAccount: PublishServiceAccount) {
    if (serviceAccount.action == PublishAction.EMPTY || serviceAccount.serviceAccount == null ) return

    serviceAccount.serviceAccount?.let { sa ->
      synchronized(updateLock(sa.id)) {
        updateServiceAccountLocked(serviceAccount.action, sa)
      }
    }
  }

  private fun updateServiceAccountLocked(action: PublishAction, sa: CacheServiceAccount) {
    val sId = sa.id

    if (action == PublishAction.DELETE) {
      recentDeletes.deleted(sId)

      // MR's delete event carries only the id (its keys are blank), so find the keys from what we have cached:
      // serviceAccountCache may have evicted it while its keys are still being served from serviceAccountApiKeyCache
      val keys = cachedApiKeysOf(sId).keys.toMutableSet()
      serviceAccountCache.getIfPresent(sId)?.let { keys.addAll(listOf(it.apiKeyServerSide, it.apiKeyClientSide)) }
      keys.addAll(listOf(sa.apiKeyServerSide, sa.apiKeyClientSide).filter { !it.isNullOrBlank() })

      keys.forEach { serviceAccountMissCache.put(it, true) }
      serviceAccountApiKeyCache.invalidateAll(keys) // the removal listener clears the related permissions
      serviceAccountCache.invalidate(sId)

      return
    } // if a delete, deal with and return

    if (recentDeletes.recentlyDeleted(sId)) {
      // as for environments: deleted with version MAX_VALUE, so this may be late. Don't cache it, let MR answer.
      log.debug("service account {} was deleted recently, so not trusting this {}, it will be asked for", sId, action)
      serviceAccountCache.invalidate(sId)
      serviceAccountApiKeyCache.invalidateAll(listOf(sa.apiKeyServerSide, sa.apiKeyClientSide))
      serviceAccountMissCache.invalidateAll(listOf(sa.apiKeyServerSide, sa.apiKeyClientSide))
      return
    }

    // compare with every version we know of: serviceAccountCache may have evicted it while its keys are still cached,
    // or it may have left both caches since a newer version arrived
    val newestCached = (cachedApiKeysOf(sId).values + listOfNotNull(serviceAccountCache.getIfPresent(sId)))
      .mapNotNull { it.version }.maxOrNull()
    if ((newestCached != null && sa.version != null && newestCached > sa.version) || !recentEvents.serviceAccount(sa)) {
      log.debug("ignoring {} of service account {} at version {}: a newer version has been seen", action, sId, sa.version)
      return
    }

    // a key reset while serviceAccountCache no longer holds the service account would otherwise leave the old key
    // working, as below only compares against what serviceAccountCache holds
    retireReplacedApiKeys(sa)

    var created = false
    val existing = if (cacheStreamedUpdates) {
      serviceAccountCache.get(sId) {
        created = true
        sa
      }
    } else serviceAccountCache.getIfPresent(sId)

    // in case these keys are in the miss cache
    serviceAccountMissCache.invalidateAll(listOf(sa.apiKeyServerSide, sa.apiKeyClientSide))

    if (existing == null) {
      // we are not caching streamed updates and serviceAccountCache has evicted it, but its keys that haven't
      // changed may still be in serviceAccountApiKeyCache with older permissions. Make the next request ask MR.
      dropOutdatedApiKeys(sa)
      return
    }

    if (created) { // it was new so it is a new update and we are caching
      // its already in serviceAccountCache, so we just have to put it in the ApiKey cache
      serviceAccountApiKeyCache.put(sa.apiKeyServerSide, sa)
      serviceAccountApiKeyCache.put(sa.apiKeyClientSide, sa)
    } else if (sa.version >= existing.version) { // it was already in there, checking if its newer
      serviceAccountCache.put(sId, sa) // its equal or newer, we have to store it

      // checking if the API keys changed, and if so, invalidating and caching respectively
      if (existing.apiKeyServerSide != sa.apiKeyServerSide) {
        serviceAccountMissCache.put(existing.apiKeyServerSide, true)
        serviceAccountApiKeyCache.invalidate(existing.apiKeyServerSide)
      }
      if (existing.apiKeyClientSide != sa.apiKeyClientSide) {
        serviceAccountMissCache.put(existing.apiKeyClientSide, true)
        serviceAccountApiKeyCache.invalidate(existing.apiKeyClientSide)
      }

      stashServiceAccount(sa, sId)

      val envs = sa.permissions.associateBy { it.environmentId }

      // filter the envIds in the existing list that don't exist in the new one, map it to a list of
      // perm cache keys we have to remove, flatten, invalidate
      permsCache.invalidateAll(existing.permissions.filter { envs[it.environmentId] == null }.flatMap {
        listOf(
          permCacheKey(it.environmentId, sa.apiKeyServerSide),
          permCacheKey(it.environmentId, sa.apiKeyClientSide)
        )
      })
    } else {
      log.trace("attempted to update {} with older service account {}", existing, sa)
    }
  }

  /**
   * The api keys in serviceAccountApiKeyCache that belong to this service account. serviceAccountCache is half the
   * size and evicts on its own, so it can't be relied on to still know a service account's keys.
   */
  private fun cachedApiKeysOf(sId: UUID): Map<String, CacheServiceAccount> =
    serviceAccountApiKeyCache.asMap().filter { it.value.id == sId }

  /**
   * Stops serving any cached api key of this service account that is no longer one of its keys (a key was reset),
   * unless the cached entry is newer than this update.
   */
  private fun retireReplacedApiKeys(sa: CacheServiceAccount) {
    val current = setOf(sa.apiKeyServerSide, sa.apiKeyClientSide)
    val replaced = serviceAccountApiKeyCache.asMap()
      .filter { it.value.id == sa.id && !current.contains(it.key) && it.value.version <= sa.version }
      .keys.toSet()

    if (replaced.isNotEmpty()) {
      replaced.forEach { serviceAccountMissCache.put(it, true) }
      serviceAccountApiKeyCache.invalidateAll(replaced) // the removal listener clears the related permissions
    }
  }

  /**
   * Stops serving the cached entries for this service account's current api keys that are older than this update,
   * so the next request loads the service account (and its permissions) from MR. The keys are still valid, so they
   * are not put in the miss cache.
   */
  private fun dropOutdatedApiKeys(sa: CacheServiceAccount) {
    val current = setOf(sa.apiKeyServerSide, sa.apiKeyClientSide)
    val outdated = serviceAccountApiKeyCache.asMap()
      .filter { it.value.id == sa.id && current.contains(it.key) && it.value.version < sa.version }
      .keys.toSet()

    if (outdated.isNotEmpty()) {
      serviceAccountApiKeyCache.invalidateAll(outdated) // the removal listener clears the related permissions
    }
  }

  /**
   * Drops every cached permission for this environment (the permission cache key is environment id / api key).
   */
  private fun removePermissionsForEnvironment(envId: UUID) {
    val prefix = "$envId/"
    permsCache.invalidateAll(permsCache.asMap().keys.filter { it.startsWith(prefix) })
  }

  private fun stashServiceAccount(sa: CacheServiceAccount, sId: UUID) {
    serviceAccountApiKeyCache.put(sa.apiKeyServerSide, sa)
    serviceAccountApiKeyCache.put(sa.apiKeyClientSide, sa)
    serviceAccountCache.put(sId, sa)
  }

  private fun receivedNewFeatureForExistingEnvironmentFeatureCache(feature:  PublishFeatureValue, environment: EnvironmentFeatures) {
    if (feature.action == PublishAction.CREATE || feature.action == PublishAction.UPDATE) {
      if (log.isTraceEnabled) {
        log.trace("received new feature `{}` for environment `{}`", feature.feature.feature.key, environment.environment.environment.id)
      }

      if (feature.feature.value != null) {
        environment.setFeatureValue(feature.feature)
      } else {
        environment.setFeature(feature.feature)
      }
    }
  }

  override fun getEnrichableEnvironment(eId: UUID): EnrichmentEnvironment {
    val envFeatures = findEnvironment(eId)
    return EnrichmentEnvironment(envFeatures.getFeatures(), envFeatures.environment)
  }

  override fun updateFeature(feature: PublishFeatureValue) {
    if (log.isTraceEnabled) {
      log.trace("feature update: {}", feature)
    }

    if (feature.action == PublishAction.EMPTY) {
      return
    }

    // under the environment's lock, so a delete and an event from before it, handled at the same time, can't
    // interleave: the late one would put back what the delete removed
    synchronized(updateLock(feature.environmentId)) {
      updateFeatureLocked(feature)
    }
  }

  private fun updateFeatureLocked(feature: PublishFeatureValue) {
    val newFeature = feature.feature.feature

    // remembered whether or not we have the environment: it may be being loaded from MR as we speak, or be cached
    // later from an environment event sent before this one
    if (feature.action == PublishAction.DELETE) {
      recentDeletes.featureDeleted(feature.environmentId, newFeature.id, newFeature.version)
    }
    val caughtUpTo = recentEvents.latestFeatureEvent(feature.environmentId)
    val sequence = recentEvents.featureEvent(feature)

    environmentCache.getIfPresent(feature.environmentId)?.let { ef ->
      applyFeatureEvent(feature, ef)
      // every event for this environment is remembered under its lock, as here, so if it had already caught up it
      // has now seen this one too, and a read doesn't need to replay it
      if (ef.appliedFeatureEvents >= caughtUpTo && sequence > ef.appliedFeatureEvents) ef.appliedFeatureEvents = sequence
    } ?: log.debug("received update for feature {} of uncached environment {}", newFeature.key, feature.environmentId)
  }

  private fun applyFeatureEvent(feature: PublishFeatureValue, ef: EnvironmentFeatures, mayAdd: Boolean = true) {
    val newFeature = feature.feature.feature

    if (feature.action == PublishAction.DELETE) {
      val cached = ef[newFeature.id]
      if (cached != null && cached.feature.version > newFeature.version) {
        // the feature was brought back (unarchived) after this delete, and that arrived first
        log.debug("ignoring delete of feature {} in {}: it is older than the feature", newFeature.key,
          feature.environmentId)
        return
      }
      ef.remove(newFeature.id)
      log.trace("removed feature")
      return
    }

    val newFeatureValue = feature.feature.value

    val existingCachedFeature = ef[newFeature.id]

    // new feature entirely, so skip out
    if (existingCachedFeature == null) {
      if (!mayAdd) {
        // a replayed event from before the environment's feature list, which doesn't have the feature: most likely
        // it was deleted since and we missed the delete, so the list is right
        log.debug("not adding feature {} to {} from an event older than its feature list", newFeature.key,
          feature.environmentId)
        return
      }

      if (recentDeletes.featureEventIsStale(feature.environmentId, newFeature.id, newFeature.version)) {
        log.debug("ignoring {} of feature {} in {}: it is from before the feature was deleted", feature.action,
          newFeature.key, feature.environmentId)
        return
      }

      log.trace("received feature we didn't know about before")
      receivedNewFeatureForExistingEnvironmentFeatureCache(feature, ef)
      return
    }

    // now we know it is an update to an existing feature (maybe)
    val existingFeature = existingCachedFeature.feature
    val existingValue = existingCachedFeature.value

    if (feature.action == PublishAction.CREATE || feature.action == PublishAction.UPDATE) {
      if (existingFeature.version < newFeature.version) {
        log.trace("feature itself updated (old {} new {}), storing the updated feature", existingFeature.version, newFeature.version)
        ef.setFeature(feature.feature)
      }

      if (newFeatureValue != null) {  // values once set are never null as we cannot support versioning if so
        if (existingValue == null || existingValue.version < newFeatureValue.version) {
          log.trace("feature value updated, storing new value")
          ef.setFeatureValue(feature.feature)
          return
        } else if (existingValue.version == newFeatureValue.version) {
          log.trace("feature value didn't change, ignoring")
          return // just ignore it
        } else {
          log.trace("feature value was old,  ignoring as existing is {} vs incoming {}", existingValue, newFeatureValue)
        }
      }
    }
  }

  /**
   * Applies the feature events remembered for this environment since it last caught up with them: ones that arrived
   * while it was not cached, or was being loaded. Each is only applied if newer than what is there.
   */
  private fun replayFeatureEvents(ef: EnvironmentFeatures) {
    val (events, last) = recentEvents.featureEventsAfter(ef.environment.environment.id, ef.appliedFeatureEvents)
    events.forEach { applyFeatureEvent(it.event, ef, ef.mayAddFrom(it)) }
    ef.appliedFeatureEvents = last
  }

  /**
   * An environment event's feature list was read by MR at some point before it got here, so a recent CREATE may be
   * ahead of it; any other event from before it arrived doesn't add a feature it doesn't have.
   */
  private fun replayOntoReceivedList(ef: EnvironmentFeatures) {
    ef.listEvents = recentEvents.sequence()
    ef.createsMayBeAheadOfList = true
    replayFeatureEvents(ef)
  }

  /**
   * An environment as loaded from MR. MR may have been asked before an event reached us, so it catches up with the
   * events since.
   */
  private fun loadedEnvironment(id: UUID, env: PublishEnvironment, deletes: Long, events: Long): EnvironmentFeatures {
    if (recentDeletes.deletedSince(id, deletes)) {
      // MR may have been read before the delete reached it
      log.debug("environment {} was deleted while it was being loaded", id)
      throw NotFoundException()
    }

    recentEvents.environmentVersion(id, env.environment.version)
    return featureValueFactory.create(env).also {
      it.deletesSequence = deletes
      it.listEvents = events // MR read the list after every event up to here, so only later ones can add a feature
      replayFeatureEvents(it)
    }
  }

  /**
   * The cached environment, caught up with any feature event that arrived while it was being loaded, or null if it
   * was deleted while it was being loaded.
   */
  private fun currentEnvironment(eId: UUID): EnvironmentFeatures? {
    val ef = environmentCache[eId]

    if (recentDeletes.deletedSince(eId, ef.deletesSequence)) {
      // deleted after it was read from MR, while it was being loaded, so the delete could not remove it
      environmentCache.invalidate(eId)
      environmentMissCache.put(eId, true)
      return null
    }

    if (recentEvents.latestFeatureEvent(eId) > ef.appliedFeatureEvents) {
      synchronized(updateLock(eId)) {
        replayFeatureEvents(ef)
      }
    }

    return ef
  }

  /**
   * A service account as loaded from MR by one of its api keys. MR may have been asked before a delete or a key reset
   * reached us.
   */
  private fun loadedServiceAccount(key: String, serviceAccount: CacheServiceAccount, deletes: Long): CacheServiceAccount {
    if (recentDeletes.deletedSince(serviceAccount.id, deletes)) {
      log.debug("service account {} was deleted while it was being loaded", serviceAccount.id)
      throw NotFoundException()
    }

    recentEvents.serviceAccount(serviceAccount)
    val newest = recentEvents.newestServiceAccount(serviceAccount.id) ?: serviceAccount
    if (newest.apiKeyServerSide != key && newest.apiKeyClientSide != key) {
      log.debug("service account {} had this key reset while it was being loaded", serviceAccount.id)
      throw NotFoundException()
    }

    serviceAccountCache.asMap().merge(newest.id, newest) { old, new -> if ((new.version ?: 0) >= (old.version ?: 0)) new else old }
    serviceAccountDeletesSequence.put(newest, deletes)
    return newest
  }

  /**
   * The service account this api key belongs to, or null if the key no longer works: the service account was deleted,
   * or the key reset, while it was being loaded from MR.
   */
  private fun currentServiceAccount(apiKey: String): CacheServiceAccount? {
    val serviceAccount = serviceAccountApiKeyCache.get(apiKey)
    val newest = recentEvents.newestServiceAccount(serviceAccount.id)

    // one loaded from MR records where deletes were up to when it was read; any other came from an event, which is
    // not cached after a delete
    val deletes = serviceAccountDeletesSequence.getIfPresent(serviceAccount) ?: Long.MAX_VALUE
    if (recentDeletes.deletedSince(serviceAccount.id, deletes) ||
      (newest != null && isNewer(newest, serviceAccount) &&
        newest.apiKeyServerSide != apiKey && newest.apiKeyClientSide != apiKey)) {
      serviceAccountMissCache.put(apiKey, true)
      serviceAccountApiKeyCache.invalidate(apiKey)
      return null
    }

    if (newest != null && isNewer(newest, serviceAccount)) {
      serviceAccountApiKeyCache.put(apiKey, newest)
      return newest
    }

    return serviceAccount
  }

  /** a version newer than the cached one; the cached one is taken as older if it has none, as the event handler does */
  private fun isNewer(newest: CacheServiceAccount?, cached: CacheServiceAccount): Boolean {
    val newestVersion: Long = newest?.version ?: return false
    val cachedVersion: Long = cached.version ?: return true
    return newestVersion > cachedVersion
  }

  companion object {
    val log: Logger = LoggerFactory.getLogger(Dacha2CacheImpl::class.java)

    val gaugeServiceAccountMissCache = MetricsCollector.gauge(DACHA_2_SERVICE_ACCOUNT_MISS_CACHE, "Requests for service accounts that don't exist")
    val gaugeServiceAccountCache = MetricsCollector.gauge(DACHA_2_SERVICE_ACCOUNT_CACHE, "The size of cache for service accounts")
    val gaugeServiceAccountKeyCache = MetricsCollector.gauge(DACHA_2_SERVICE_ACCOUNT_KEY_CACHE, "The size of cache for service account keys (2x service accounts)")

    val gaugePermsCache = MetricsCollector.gauge(DACHA_2_PERMS_CACHE, "The size of cache for permissions for a service account")

    val gaugeEnvironmentMissCache = MetricsCollector.gauge(DACHA_2_ENVIRONMENT_MISS_CACHE, "Requests for environments that don't exist")
    val gaugeEnvironmentCache = MetricsCollector.gauge(DACHA_2_ENVIRONMENT_CACHE, "The size of cache for environments")

    val gaugeFeaturesInCache = MetricsCollector.gauge(DACHA_2_FEATURES_IN_CACHE, "How many features are in this cache")
    val counterFilterUse = MetricsCollector.counter(DACHA_2_SERVICE_ACCOUNTS_FILTERING, "How many times filtering has been used")
  }
}

