package io.featurehub.dacha2

import io.featurehub.dacha.model.CacheEnvironmentFeature
import io.featurehub.dacha.model.PublishEnvironment
import io.featurehub.utils.FallbackPropertyConfig
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.Clock
import java.time.Instant
import java.util.*
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentSkipListSet


interface FeatureValues {
  fun getFeatures(): Collection<CacheEnvironmentFeature>
  val environment: PublishEnvironment
  fun getEtag(): String
}

class FilteredEnvironmentFeatures(private val envFeatures: EnvironmentFeatures, private val filters: List<UUID>): FeatureValues {
  val filteredFeatures = envFeatures.getFeatures().filter { feature ->
    feature.feature.filters?.firstOrNull { it in filters } != null
  }
  val calculatedEtag: String = EnvironmentFeatures.etagCalculator(filteredFeatures, envFeatures.getEtag())

  override fun getFeatures(): Collection<CacheEnvironmentFeature> {
    return filteredFeatures
  }

  override val environment: PublishEnvironment
    get() = envFeatures.environment

  override fun getEtag(): String {
    return calculatedEtag
  }
}

class EnvironmentFeatures @JvmOverloads constructor(
  val env: PublishEnvironment,
  private val clock: Clock = Clock.systemUTC()
) : FeatureValues {
  private val log: Logger = LoggerFactory.getLogger(EnvironmentFeatures::class.java)

  // where deletes were up to (RecentDeletes.sequence) when this was read: a delete after that is one it may predate
  @Volatile
  var deletesSequence: Long = Long.MAX_VALUE

  // the last remembered feature event (RecentEvents) applied to this environment
  @Volatile
  var appliedFeatureEvents: Long = 0

  // which remembered feature events (RecentEvents) may add a feature its list doesn't have when replayed: those after
  // listEvents, the last one remembered when the list was read, and if createsMayBeAheadOfList, those of a feature
  // created recently. A list MR read after an event already reflects it, and only a CREATE can overtake a list.
  @Volatile
  var listEvents: Long = 0
  @Volatile
  var createsMayBeAheadOfList: Boolean = false

  fun mayAddFrom(event: RememberedFeatureEvent) =
    event.sequence > listEvents || (createsMayBeAheadOfList && event.recentlyCreated)

  // features added by a feature event rather than by an environment's feature list, and when: see keepNewerFeaturesFrom
  private val addedByEvent = ConcurrentHashMap<UUID, Instant>()

  // Feature::id, CacheFeatureValue
  private val features: MutableMap<UUID, CacheEnvironmentFeature>
  private var etag: String
  private val featureValues =
    ConcurrentSkipListSet<CacheEnvironmentFeature> { t1, t2 -> t1.feature.id.compareTo(t2.feature.id) }

  init {
//    if (log.isTraceEnabled) {
      val uniqueUuid = env.featureValues.map { it.feature.id }.distinct()
      if (uniqueUuid.size != env.featureValues.size) {
        log.error("We have duplicates in {} - this should NEVER happen", env)
      }
//    }
    features = ConcurrentHashMap(env.featureValues.associateBy { f -> f.feature.id }.toMutableMap())
    featureValues.addAll(env.featureValues)

    etag = etagCalculator(featureValues, "<new>")
  }

  fun calculateEtag() {
    etag = etagCalculator(featureValues, etag)
  }

  val featureCount: Int
    get() = features.size

  // the UUID is the FEATURE's UUID NOT the feature value's one
  operator fun get(id: UUID): CacheEnvironmentFeature? {
    return features[id]
  }

  private fun updateEnvironmentFeature(feature: CacheEnvironmentFeature, useValue: Boolean) {
    val id = feature.feature.id

    val existed = features[id]
    if (existed == null) { // a feature created since this environment's feature list was read
      log.trace("Key {} didn't exist, so adding the feature", id)
      features[id] = feature
      addedByEvent[id] = clock.instant()
      try {
        featureValues.add(feature)
      } catch (_: Exception) {
        log.warn("another version of the feature {} just got added to the set", feature)
      }
    } else {
      if (useValue && (existed.value?.version ?: -1) <= (feature.value?.version ?: -1)) {
        log.trace("replacing feature {} with {}", existed.value, feature.value)
        existed.value = feature.value
      } else if (useValue) {
        log.trace("skipping feature value {} with {}", existed.value, feature.value)
      }

      if (existed.feature.version <= feature.feature.version) {
        log.trace("replacing feature {} with {}", existed.feature, feature.feature)
        existed.feature = feature.feature
      } else {
        log.trace("skipping replacing feature {} with {}", existed.feature, feature.feature)
      }

      existed.featureProperties = feature.featureProperties

      log.trace("new entry in feature array is {}", existed)
    }

    env.featureValues = featureValues.toList()
    calculateEtag()
  }

  /**
   * An environment's version and its features' versions move independently, so a newer version of the environment can
   * arrive with features MR read before one of them changed, after that change has already reached us. Keep the newer
   * of each feature and of each feature value from the environment this one replaces, as single feature updates do.
   *
   * The same goes for a feature created after MR read the list: its CREATE event can overtake the list (MR publishes
   * from a thread pool, and Pub/Sub does not keep order or deliver only once), and the list does not have it. So a
   * feature the previous environment had only from a feature event, within the last [newFeatureWindowSeconds], is kept.
   * Older ones are not: a list leaving out a feature is how the cache recovers from a delete it never received (one
   * that arrived while the environment was loading from MR, say), and only a recent CREATE can be ahead of the list.
   * A feature deleted since it was added is not in the previous environment, so it can't come back this way.
   */
  fun keepNewerFeaturesFrom(previous: EnvironmentFeatures) {
    var changed = false

    for (current in features.values) {
      val prior = previous[current.feature.id] ?: continue

      if ((prior.value?.version ?: -1) > (current.value?.version ?: -1)) {
        log.trace("keeping newer feature value {} over {}", prior.value, current.value)
        current.value = prior.value
        changed = true
      }

      if (prior.feature.version > current.feature.version) {
        log.trace("keeping newer feature {} over {}", prior.feature, current.feature)
        current.feature = prior.feature
        changed = true
      }
    }

    val addedSince = clock.instant().minusSeconds(newFeatureWindowSeconds)
    for ((id, added) in previous.addedByEvent) {
      if (features.containsKey(id) || added.isBefore(addedSince)) continue
      val prior = previous[id] ?: continue

      log.trace("keeping feature {}, created after the environment's feature list was read", prior.feature.key)
      features[id] = prior
      featureValues.add(prior)
      addedByEvent[id] = added
      changed = true
    }

    if (changed) {
      env.featureValues = featureValues.toList()
      calculateEtag()
    }
  }

  fun setFeatureValue(feature: CacheEnvironmentFeature) {
    updateEnvironmentFeature(feature, true)
  }

  fun setFeature(feature: CacheEnvironmentFeature) {
    updateEnvironmentFeature(feature, false)
  }

  fun remove(id: UUID) {
    addedByEvent.remove(id)
    features.remove(id)?.let {
      if (!featureValues.remove(it)) {
        // fallback to the slower remove as the value may have changed
        featureValues.removeIf { fv -> fv.feature.id == id }
      }

      env.featureValues = featureValues.toList()

      calculateEtag()
    }
  }

  override fun getFeatures(): Collection<CacheEnvironmentFeature> {
    return features.values
  }

  override val environment: PublishEnvironment
    get() = env

  override fun getEtag(): String {
    return etag
  }

  override fun toString(): String {
    val collect = features.values.map { obj: CacheEnvironmentFeature -> obj.toString() }.toList()

    return String.format(
      "etag: %s, features %s", etag.ifEmpty { "000" }, collect.joinToString(", ")
    )
  }

  companion object {
    private val log: Logger = LoggerFactory.getLogger(EnvironmentFeatures::class.java)
    private val HEX_FORMAT = HexFormat.of()

    fun etagCalculator(featureValues: Collection<CacheEnvironmentFeature>, priorEtag: String): String {
      // we convert to list to protect against changes while we are evaluating it
      val calcTag = featureValues.toList().joinToString("-") { fvci ->
        fvci.feature.id.toString() + fvci.feature.version + "-" + (fvci.value?.version?.toString() ?: "0000")
      }

      val messageDigest = MessageDigest.getInstance("MD5")!!
      val hashBytes = messageDigest.digest(calcTag.toByteArray(StandardCharsets.UTF_8))

      val newEtag = HEX_FORMAT.formatHex(hashBytes)

      if (logUnchangingEtags && priorEtag == newEtag) {
        log.warn("etag {} is the same for {}", newEtag, calcTag)
      }

      log.trace("etag was `{}`, is now {} (from '{}')", priorEtag, newEtag, calcTag)

      return newEtag
    }

    val logUnchangingEtags = FallbackPropertyConfig.getConfig("dacha2.log-unchanging-etags", "false") == "true"

    /**
     * How long a feature added by a feature event survives an environment feature list that doesn't have it: the time
     * a CREATE can be ahead of a list MR read before the feature existed. Defaults to the recent-deletes window.
     */
    val newFeatureWindowSeconds: Long =
      FallbackPropertyConfig.getConfig("dacha2.cache.new-feature-seconds")?.trim()?.toLongOrNull()
        ?.takeIf { it > 0 } ?: RecentDeletes.DEFAULT_WINDOW_SECONDS
  }
}

interface FeatureValuesFactory {
  fun create(env: PublishEnvironment): EnvironmentFeatures
}

class FeatureValuesFactoryImpl : FeatureValuesFactory {
  override fun create(env: PublishEnvironment): EnvironmentFeatures {
    return EnvironmentFeatures(env)
  }

}
