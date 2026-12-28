package io.featurehub.edge.db.sql

import io.ebean.annotation.Transactional
import io.featurehub.dacha.api.DachaApiKeyService
import io.featurehub.dacha.model.CacheEnvironmentFeature
import io.featurehub.dacha.model.CacheFeature
import io.featurehub.dacha.model.CacheFeatureValue
import io.featurehub.dacha.model.CacheRolloutStrategy
import io.featurehub.dacha.model.CacheRolloutStrategyAttribute
import io.featurehub.dacha.model.DachaKeyDetailsResponse
import io.featurehub.dacha.model.DachaPermissionResponse
import io.featurehub.db.api.EnvironmentPermissions
import io.featurehub.db.model.DbApplicationFeature
import io.featurehub.db.model.DbEnvironment
import io.featurehub.db.model.DbFeatureValue
import io.featurehub.db.model.DbPortfolioStrategyForFeatureValue
import io.featurehub.db.model.DbStrategyForFeatureValue
import io.featurehub.db.model.query.QDbApplication
import io.featurehub.db.model.query.QDbApplicationFeature
import io.featurehub.db.model.query.QDbEnvironment
import io.featurehub.db.model.query.QDbPortfolio
import io.featurehub.db.model.query.QDbApplicationRolloutStrategy
import io.featurehub.db.model.query.QDbFeatureValue
import io.featurehub.db.model.query.QDbPortfolioRolloutStrategy
import io.featurehub.db.model.query.QDbPortfolioStrategyForFeatureValue
import io.featurehub.db.model.query.QDbServiceAccount
import io.featurehub.db.model.query.QDbServiceAccountEnvironment
import io.featurehub.db.model.query.QDbStrategyForFeatureValue
import io.featurehub.db.publish.CacheSourceFeatureGroupApi
import io.featurehub.db.publish.CommonCacheGenerator
import io.featurehub.db.publish.FeatureModelWalker
import io.featurehub.db.services.Conversions
import io.featurehub.mr.model.FeatureValueType
import io.featurehub.mr.model.RoleType
import io.featurehub.mr.model.RolloutStrategy
import io.featurehub.mr.model.RolloutStrategyAttribute
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.*

class DbDachaSqlApi(private val cacheSourceFeatureGroup: CacheSourceFeatureGroupApi,
                    private val featureModelWalker: FeatureModelWalker,
                    private val commonCacheGenerator: CommonCacheGenerator,
                    private val conversions: Conversions) : DachaApiKeyService {
  private val log: Logger = LoggerFactory.getLogger(DbDachaSqlApi::class.java)

  @Transactional(readOnly = true)
  override fun getApiKeyDetails(eId: UUID, serviceAccountKey: String, excludeRetired: Boolean?): DachaKeyDetailsResponse? {
    val saEnv = findMatch(
      eId,
      serviceAccountKey
    ).findOne()

    if (saEnv == null) {
      log.debug("could not find serviceAccountKey {}", serviceAccountKey)
      return null
    }

    val allowedFeatureProperties = conversions.splitEnvironmentRoles(saEnv.permissions).contains(RoleType.EXTENDED_DATA)
    val application = saEnv.environment.parentApplication

    // the features may not have values, so we have to get them separate from finding the
    // values. We may not get all the values because the features have been filtered
    var featureFetch = QDbApplicationFeature()
      .parentApplication.id.eq(saEnv.environment.parentApplication.id)
      .whenArchived.isNull

    if (allowedFeatureProperties) {
      // also pull metadata
      featureFetch = featureFetch.select(
        QDbApplicationFeature.Alias.key,
        QDbApplicationFeature.Alias.id,
        QDbApplicationFeature.Alias.version,
        QDbApplicationFeature.Alias.valueType,
        QDbApplicationFeature.Alias.metaData,
      )
    } else {
      featureFetch = featureFetch.select(
        QDbApplicationFeature.Alias.key,
        QDbApplicationFeature.Alias.id,
        QDbApplicationFeature.Alias.version,
        QDbApplicationFeature.Alias.valueType
      )
    }

    // we filter out unwanted features in the
    if (saEnv.serviceAccount.featureFilters.isNotEmpty()) {
      // in a subquery, as matching them in this one makes it a "select distinct", which Oracle refuses for a query that
      // reads a CLOB (the metadata)
      featureFetch = featureFetch.id.`in`(
        QDbApplicationFeature().select(QDbApplicationFeature.Alias.id)
          .filters.id.`in`(saEnv.serviceAccount.featureFilters.map { it.id }).query()
      )
    }

    val features = featureFetch.findList()

    val foundFeatureValues = QDbFeatureValue()
      .select(QDbFeatureValue.Alias.locked,
        QDbFeatureValue.Alias.feature.key,
        QDbFeatureValue.Alias.version,
        QDbFeatureValue.Alias.retired,
        QDbFeatureValue.Alias.rolloutStrategies,
        QDbFeatureValue.Alias.defaultValue)
      .feature.id.`in`(features.map { it.id })
      .environment.id.eq(eId)
      .findList()

    val fgStrategies = cacheSourceFeatureGroup.collectStrategiesFromGroupsForEnvironment(eId)
    // we have to filter here otherwise the SQL query can "not return"
    val featureValues = foundFeatureValues.map { it.feature.key to it }.toMap()


    return try {
      val response = DachaKeyDetailsResponse()
        .serviceKeyId(saEnv.serviceAccount.id)
        .applicationId(application.id)
        .portfolioId(application.portfolio.id)
        .organizationId(application.portfolio.organization.id)
        .environmentInfo(environmentInfo(saEnv.environment))
        .extendedDataAllowed(allowedFeatureProperties)
        // as Dacha2 does: retired values are left out only when asked
        .features(features.filter { excludeRetired != true || featureValues[it.key]?.retired != true }
          .map { toFeatureValueCacheItem(it, featureValues[it.key], fgStrategies[it.id], allowedFeatureProperties) }.filterNotNull())

      response.etag = etagCalculator(response) + (if (allowedFeatureProperties) "1" else "0")

      response
    } catch (e: Exception) {
      log.error("failed", e)
      null
    }
  }

  private fun findMatch(
    eId: UUID,
    serviceAccountKey: String
  ): QDbServiceAccountEnvironment {
    val q = QDbServiceAccountEnvironment()
      .select(QDbServiceAccountEnvironment.Alias.permissions)
      .serviceAccount.fetch(QDbServiceAccount.Alias.id)
      .environment.fetch(QDbEnvironment.Alias.userEnvironmentInfo, QDbEnvironment.Alias.managementEnvironmentInfo)
      .environment.parentApplication.fetch(QDbApplication.Alias.id)
      .environment.parentApplication.portfolio.fetch(QDbPortfolio.Alias.id, QDbPortfolio.Alias.organization.id)
      .serviceAccount.featureFilters.fetch()
      .environment.whenUnpublished.isNull
      .environment.whenArchived.isNull
      .environment.id.eq(eId)

    return if (serviceAccountKey.contains("*")) {
      q.serviceAccount.apiKeyClientEval.eq(serviceAccountKey)
    } else {
      q.serviceAccount.apiKeyServerEval.eq(serviceAccountKey)
    }
  }

  private fun toFeatureValueCacheItem(
    feature: DbApplicationFeature,
    fv: DbFeatureValue?,
    featureGroupRolloutStrategies: List<RolloutStrategy>?,
    allowedFeatureProperties: Boolean
  ): CacheEnvironmentFeature? {
    val cacheFeature = CacheFeature().version(feature.version).key(feature.key).id(feature.id).valueType(feature.valueType)
    val cacheFeatureValue =
      if (fv == null) toEmptyFeatureValue(feature) else toFeatureValue(fv, featureGroupRolloutStrategies)
    return CacheEnvironmentFeature()
      .feature(cacheFeature)
      .featureProperties(if (allowedFeatureProperties) featureModelWalker.walk(feature, fv, cacheFeature, cacheFeatureValue, featureGroupRolloutStrategies) else null)
      .value(cacheFeatureValue)
  }


  private fun toEmptyFeatureValue(feature: DbApplicationFeature): CacheFeatureValue =
    CacheFeatureValue()
      .key(feature.key)
      .id(feature.id)
      .version(0)
      .locked(false)

  private fun toFeatureValue(dbFeature: DbFeatureValue, featureGroupRolloutStrategies: List<RolloutStrategy>?): CacheFeatureValue {
    val fv = CacheFeatureValue()
      .key(dbFeature.feature.key)
      .locked(dbFeature.isLocked)
      .version(dbFeature.version!!)
      .id(dbFeature.id!!)
      .retired(dbFeature.retired)

    // we haven't implemented shared rollout strategies so don't both to include those
    when (dbFeature.feature.valueType) {
      FeatureValueType.BOOLEAN -> fv.value(dbFeature.defaultValue?.toBoolean())
      FeatureValueType.STRING, FeatureValueType.JSON -> fv.value(dbFeature.defaultValue)
      FeatureValueType.NUMBER -> fv.value(dbFeature.defaultValue?.toBigDecimal())
      else -> fv.value(null)
    }

    fv.rolloutStrategies(commonCacheGenerator.collectCombinedRolloutStrategies(dbFeature, featureGroupRolloutStrategies))

    return fv
  }

  @Transactional(readOnly = true)
  override fun getApiKeyPermissions(
    eId: UUID,
    serviceAccountKey: String,
    featureKey: String
  ): DachaPermissionResponse? {
    // we need to find the api key and its permissions first and foremost
    val sa = QDbServiceAccountEnvironment()
      .select(QDbServiceAccountEnvironment.Alias.permissions)
      .serviceAccount.fetch(QDbServiceAccount.Alias.id)
      .environment.fetch(QDbEnvironment.Alias.userEnvironmentInfo, QDbEnvironment.Alias.managementEnvironmentInfo)
      .environment.parentApplication.portfolio.fetch(QDbPortfolio.Alias.id, QDbPortfolio.Alias.organization.id)
      .environment.id.eq(eId)

    val serviceAccount = if (serviceAccountKey.contains("*")) {
      sa.serviceAccount.apiKeyClientEval.eq(serviceAccountKey)
    } else {
      sa.serviceAccount.apiKeyServerEval.eq(serviceAccountKey)
    }.findOne() ?: return null

    // the key was found in this environment, so the application is known. Joining to its environments makes this a
    // "select distinct", which Oracle refuses for a query that reads a CLOB (the value and its strategies)
    val feature = QDbApplicationFeature()
      .select(
        QDbApplicationFeature.Alias.key,
        QDbApplicationFeature.Alias.id,
        QDbApplicationFeature.Alias.valueType,
        QDbApplicationFeature.Alias.parentApplication.id,
      )
      .parentApplication.id.eq(serviceAccount.environment.parentApplication.id)
      .key.eq(featureKey)
      .whenArchived.isNull
      .environmentFeatures.fetch(
        QDbFeatureValue.Alias.locked,
        QDbFeatureValue.Alias.version,
        QDbFeatureValue.Alias.rolloutStrategies,
        QDbFeatureValue.Alias.defaultValue,
        QDbFeatureValue.Alias.environment.id
      )
      .findOne() ?: return null

    val foundFeatureValue = feature.environmentFeatures.filter { it.feature.whenArchived == null && !it.retired }.find { it.environment.id == eId }
    val fgStrategies = if (foundFeatureValue != null) cacheSourceFeatureGroup.collectStrategiesFromGroupsForEnvironmentFeature(eId, foundFeatureValue.feature.id) else null
    val featureValue = if (foundFeatureValue == null) toEmptyFeatureValue(feature).id(feature.id) else toFeatureValue(
      foundFeatureValue,
      fgStrategies
    )

    // it wants roles, valueType, key, locked, the feature value
    val cacheFeature = CacheFeature().key(featureKey).version(feature.version).id(feature.id).valueType(feature.valueType)
    return DachaPermissionResponse()
      .feature(
        CacheEnvironmentFeature()
          .feature(cacheFeature)
          .value(featureValue)
      )
      .roles(EnvironmentPermissions.forEdge(conversions.splitEnvironmentRoles(serviceAccount.permissions)))
      .serviceKeyId(serviceAccount.serviceAccount.id)
      .applicationId(feature.parentApplication.id)
      .portfolioId(serviceAccount.environment.parentApplication.portfolio.id)
      .organizationId(serviceAccount.environment.parentApplication.portfolio.organization.id)
      .environmentInfo(environmentInfo(serviceAccount.environment))
  }

  /**
   * The environment's info as Dacha gets it from MR (DbCacheSource): the user's, with the management info over it.
   * Edge reads pollInterval, cacheControl and mgmt.cacheControl from it.
   */
  private fun environmentInfo(environment: DbEnvironment): Map<String, String> {
    val info = mutableMapOf<String, String>()
    environment.userEnvironmentInfo?.let { info.putAll(it) }
    environment.managementEnvironmentInfo?.let { info.putAll(it) }
    return info
  }

  companion object {
    private val log: Logger = LoggerFactory.getLogger(DbDachaSqlApi::class.java)

    fun etagCalculator(featureValues: DachaKeyDetailsResponse): String {
      // we convert to list to protect against changes while we are evaluating it
      val calcTag = featureValues.features.toList()
        .map { fvci ->
          fvci.feature.id.toString() + fvci.feature.version + "-" + (fvci.value?.version?.toString() ?: "0000")
        }
        .joinToString("-")

      val messageDigest = MessageDigest.getInstance("MD5")!!
      val hashBytes = messageDigest.digest(calcTag.toByteArray(StandardCharsets.UTF_8))

      val newEtag = HexFormat.of().formatHex(hashBytes)

      log.trace("etag is now {} (from '{}')", newEtag, calcTag)

      return newEtag
    }
  }
}
