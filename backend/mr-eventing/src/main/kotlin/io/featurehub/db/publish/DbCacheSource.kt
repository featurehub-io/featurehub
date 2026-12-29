package io.featurehub.db.publish

import cd.connect.app.config.ConfigKey
import cd.connect.app.config.DeclaredConfigResolver
import io.ebean.DB
import io.ebean.Transaction
import io.ebean.TransactionCallbackAdapter
import io.ebean.datasource.DataSourceConfig
import io.featurehub.dacha.model.*
import io.featurehub.db.api.CacheRefresherApi
import io.featurehub.db.api.EnvironmentPermissions
import io.featurehub.db.model.*
import io.featurehub.db.model.query.*
import io.featurehub.db.services.Conversions
import io.featurehub.mr.events.common.CacheBroadcast
import io.featurehub.mr.events.common.CacheSource
import io.featurehub.mr.events.common.CacheWalker
import io.featurehub.mr.events.common.SelfSyncingCacheBroadcast
import io.featurehub.mr.events.dacha2.CacheApi
import io.featurehub.mr.model.FeatureValueType
import io.featurehub.mr.model.RolloutStrategy
import io.featurehub.mr.model.RolloutStrategyAttribute
import io.featurehub.utils.ExecutorSupplier
import io.featurehub.utils.FallbackPropertyConfig
import jakarta.annotation.PostConstruct
import jakarta.inject.Inject
import org.glassfish.hk2.api.IterableProvider
import org.slf4j.LoggerFactory
import java.util.*
import java.util.concurrent.*
import java.util.stream.Collectors


/**
 * This allows us to have multiple active broadcasters.
 *
 * Every caller is already on the cache executor, so broadcasts are delivered on the calling thread, in order:
 * - self-syncing broadcasters (e.g. Redis) only schedule their own work and never block, so are always called inline.
 * - if only one other broadcaster remains (the usual Dacha2 cloud events case) it is also called inline, so adding
 *   Redis does not change the order or threading of what Dacha2 receives.
 * - only with several blocking broadcasters are they fanned out to the executor, so one slow one cannot hold up
 *   the rest.
 *
 * A failure in one broadcaster never stops the others.
 */
internal class CacheBroadcastProxy(
  broadcasters: List<CacheBroadcast>,
  private val executor: ExecutorService
) : CacheBroadcast {
  private val inline: List<CacheBroadcast>
  private val fanOut: List<CacheBroadcast>

  init {
    val (selfSyncing, others) = broadcasters.partition { it is SelfSyncingCacheBroadcast }
    if (others.size <= 1) {
      inline = others + selfSyncing
      fanOut = listOf()
    } else {
      inline = selfSyncing
      fanOut = others
    }
  }

  private fun deliver(action: (CacheBroadcast) -> Unit) {
    fanOut.forEach { cb -> executor.submit { safely(cb, action) } }
    inline.forEach { cb -> safely(cb, action) }
  }

  private fun safely(cb: CacheBroadcast, action: (CacheBroadcast) -> Unit) {
    try {
      action(cb)
    } catch (e: Exception) {
      log.error("cache broadcaster {} failed", cb.javaClass.name, e)
    }
  }

  override fun publishEnvironment(eci: PublishEnvironment) = deliver { it.publishEnvironment(eci) }

  override fun publishServiceAccount(saci: PublishServiceAccount) = deliver { it.publishServiceAccount(saci) }

  override fun publishFeatures(features: PublishFeatureValues) = deliver { it.publishFeatures(features) }

  companion object {
    private val log = LoggerFactory.getLogger(CacheBroadcastProxy::class.java)
  }
}


open class DbCacheSource @Inject constructor(
  private val convertUtils: Conversions, dsConfig: DataSourceConfig,
  private val cacheBroadcasters: IterableProvider<CacheBroadcast>,
  private val internalFeatureGroupApi: CacheSourceFeatureGroupApi,
  private val featureModelWalker: FeatureModelWalker,
  private val commonCacheGenerator: CommonCacheGenerator,
  executorSupplier: ExecutorSupplier
) : CacheSource, CacheApi, CacheRefresherApi, CacheWalker {
  private val executor: ExecutorService

  @ConfigKey("cache.pool-size")
  private var cachePoolSize: Int?
  private var cacheBroadcast: CacheBroadcast
  // used when publishing *everything* - excludes broadcasters that manage their own full publish (e.g. Redis)
  private var fullPublishBroadcast: CacheBroadcast
  private var selfSyncingBroadcasters: List<SelfSyncingCacheBroadcast> = listOf()

  val featureGroupsEnabled: Boolean

  init {
    featureGroupsEnabled = "true".equals(
      FallbackPropertyConfig.getConfig(
        "feature-groups.enabled", "true"
      ), ignoreCase = true)

    cachePoolSize = dsConfig.maxConnections / 2
    if (cachePoolSize!! < 1) {
      cachePoolSize = 1
    }
    DeclaredConfigResolver.resolve(this)
    log.info("Using maximum of {} connections to service request from Dacha", cachePoolSize)
    executor = executorSupplier.executorService(cachePoolSize!!)
    cacheBroadcast = CacheBroadcastProxy(emptyList(), executor)
    fullPublishBroadcast = cacheBroadcast
  }

  @PostConstruct
  fun publishInit() {
    val all = cacheBroadcasters.toList()
    cacheBroadcast = proxyFor(all)

    selfSyncingBroadcasters = all.filterIsInstance<SelfSyncingCacheBroadcast>()
    fullPublishBroadcast = proxyFor(all.filter { it !is SelfSyncingCacheBroadcast })
  }

  private fun proxyFor(broadcasters: List<CacheBroadcast>): CacheBroadcast =
    if (broadcasters.size == 1) broadcasters.first() else CacheBroadcastProxy(broadcasters, executor)

  /**
   * Change events are raised by the service layer, frequently inside an open transaction (e.g. @Transactional updates
   * or a feature group republishing all of its values). Every publish re-reads the database on another thread, so it
   * must not start until that transaction has committed, otherwise it can read (and publish to Dacha2 and Redis) the
   * pre-commit state. If the transaction rolls back nothing is published, as nothing changed.
   *
   * Known limitation (deliberately not guarded against): the publish is bound to whatever transaction is current on
   * this thread when the publishX call is made, which is assumed to be the one that carried the change. If a caller
   * commits a change in one transaction and then calls publishX while a *different* transaction is open on the same
   * thread, the publish rides on that other transaction - if it rolls back, the committed change is not published
   * until the next full sync (Redis) or cache refresh. No caller does this today; keep it that way.
   */
  private fun afterCommit(task: () -> Unit) {
    // declared nullable: ebean marks it non-null, but it returns null when there is no current transaction
    val txn: Transaction? = DB.currentTransaction()

    if (txn != null && txn.isActive) {
      txn.register(object : TransactionCallbackAdapter() {
        override fun postCommit() {
          submit(task)
        }
      })
    } else {
      submit(task)
    }
  }

  private fun submit(task: () -> Unit) {
    executor.submit {
      try {
        task()
      } catch (e: Exception) {
        log.error("Failed to publish", e)
      }
    }
  }

  override fun publishObjectsAssociatedWithCache() {
    publishObjectsAssociatedWithCache(true)
  }

  override fun publishToStreamingCaches() {
    publishObjectsAssociatedWithCache(false)
  }

  /**
   * Publishes everything to the streaming caches (e.g. Dacha2 via cloud events). If requestSelfSyncing is false,
   * self-syncing broadcasters (Redis) are not asked to do their own full sync - for callers that run it themselves.
   */
  private fun publishObjectsAssociatedWithCache(requestSelfSyncing: Boolean) {
    // self-syncing broadcasters (e.g. Redis) do their own full walk + sweep in the background
    if (requestSelfSyncing) selfSyncingBroadcasters.forEach {
      try {
        it.fullPublishRequested()
      } catch (e: Exception) {
        log.error("Failed to request full publish from {}", it.javaClass.name, e)
      }
    }

    val saFuture = executor.submit { publishToCacheServiceAccounts(fullPublishBroadcast) }
    val envFuture = executor.submit { publishCacheEnvironments(fullPublishBroadcast) }
    try {
      saFuture.get()
      envFuture.get()
    } catch (e: Exception) {
      log.error("Failed to publish cache.", e)
    }
  }

  override fun publishableEnvironmentIds(): List<UUID> {
    return publishableEnvironments()
      .select(QDbEnvironment.Alias.id)
      .findList().map { it.id }
  }

  override fun publishableServiceAccountIds(): List<UUID> {
    return allServiceAccounts().select(QDbServiceAccount.Alias.id).findList().map { it.id }
  }

  override fun publishableEnvironment(id: UUID): PublishEnvironment? {
    return publishableEnvironments().id.eq(id)
      .select(
        QDbEnvironment.Alias.id,
        QDbEnvironment.Alias.version,
        QDbEnvironment.Alias.userEnvironmentInfo,
        QDbEnvironment.Alias.managementEnvironmentInfo,
        QDbEnvironment.Alias.webhookEnvironmentInfo
      ).findOne()?.let { fillEnvironmentCacheItem(0, it, PublishAction.CREATE) }
  }

  override fun publishableServiceAccount(id: UUID): CacheServiceAccount? {
    return allServiceAccounts().id.eq(id).select(
      QDbServiceAccount.Alias.id,
      QDbServiceAccount.Alias.version,
      QDbServiceAccount.Alias.apiKeyClientEval,
      QDbServiceAccount.Alias.apiKeyServerEval,
    ).findOne()?.let { fillServiceAccount(it) }
  }

  private fun publishToCacheServiceAccounts(cacheBroadcast: CacheBroadcast) {
    val saFinder = allServiceAccounts()
    val count = saFinder.findCount()
    if (count == 0) {
      log.info("database has no service accounts, publishing empty cache indicator.")
      cacheBroadcast.publishServiceAccount(PublishServiceAccount().action(PublishAction.EMPTY).count(0))
    } else {
      log.info("publishing {} service accounts", count)
      saFinder.findEach { sa: DbServiceAccount ->
        val saci = PublishServiceAccount()
          .action(PublishAction.CREATE)
          .serviceAccount(fillServiceAccount(sa))
          .count(count)
        cacheBroadcast.publishServiceAccount(saci)
      }
    }
  }

  /**
   * only finds publishable service accounts - this is what dacha2 asks for when it does not have a service account
   * cached, so an unpublished or archived one (or one in an archived organisation) must not come back
   */
  private fun findServiceAccount(key: String): DbServiceAccount? {
    var finder = allServiceAccounts()

    finder = if (key.contains('*')) {
      finder.apiKeyClientEval.eq(key)
    } else {
      finder.apiKeyServerEval.eq(key)
    }

    return finder.select(
      QDbServiceAccount.Alias.id,
      QDbServiceAccount.Alias.version,
      QDbServiceAccount.Alias.apiKeyClientEval,
      QDbServiceAccount.Alias.apiKeyServerEval,
    ).findOne()
  }

  private fun fillServiceAccount(sa: DbServiceAccount): CacheServiceAccount {
    val serviceAccount = CacheServiceAccount()
      .id(sa.id)
      .version(sa.version)
      .apiKeyClientSide(sa.apiKeyClientEval)
      .apiKeyServerSide(sa.apiKeyServerEval)
      .permissions(serviceAccountPermissions(sa.id))
      .filters(
        QDbFeatureFilter()
          .select(QDbFeatureFilter.Alias.id)
          .serviceAccounts.id.eq(sa.id)
          .findList().map { it.id }.ifEmpty { null }
      )

    log.trace("service account publishing: {}", serviceAccount)

    return serviceAccount
  }

  /**
   * The single definition of a publishable service account: not archived, not unpublished, and in an organisation
   * that is not archived. Every query that decides which service accounts reach a cache starts here.
   */
  private fun allServiceAccounts(): QDbServiceAccount {
    return QDbServiceAccount()
      .whenArchived.isNull
      .whenUnpublished.isNull
      .portfolio.organization.whenArchived.isNull
  }

  /**
   * The single definition of a publishable environment: not archived, not unpublished, and in an organisation that
   * is not archived. Every query that decides which environments reach a cache starts here.
   */
  private fun publishableEnvironments(): QDbEnvironment {
    return QDbEnvironment()
      .whenArchived.isNull.whenUnpublished.isNull
      .parentApplication.portfolio.organization.whenArchived.isNull
  }

  private fun publishCacheEnvironments(cacheBroadcast: CacheBroadcast) {
    val count = allEnvironments(true).findCount()
    if (count == 0) {
      log.info("database has no environments, publishing empty environments indicator.")
      val empty = UUID.randomUUID()
      cacheBroadcast.publishEnvironment(
        PublishEnvironment()
          .environment(CacheEnvironment().id(empty).version(Long.MAX_VALUE))
          .organizationId(empty)
          .applicationId(empty)
          .portfolioId(empty)

          .action(PublishAction.EMPTY)
          .count(0)
      )
    } else {
      log.info("publishing {} environments", count)
      allEnvironments(false).findEach { env: DbEnvironment ->
        executor.submit {
          val eci = fillEnvironmentCacheItem(count, env, PublishAction.CREATE)
          cacheBroadcast.publishEnvironment(eci)
        }
      }
    }
  }

  private fun addSelectorToFeatureValue(finder: QDbFeatureValue): QDbFeatureValue {
    return finder.select(
      QDbFeatureValue.Alias.id,
      QDbFeatureValue.Alias.locked,
      QDbFeatureValue.Alias.feature.id,
      QDbFeatureValue.Alias.rolloutStrategies,
      QDbFeatureValue.Alias.version,
      QDbFeatureValue.Alias.retired,
      QDbFeatureValue.Alias.defaultValue,
      QDbFeatureValue.Alias.whoUpdated.id,
    ).feature.whenArchived.isNull.feature.fetch(
      QDbApplicationFeature.Alias.id
    )
  }

  private fun fillEnvironmentCacheItem(
    count: Int,
    env: DbEnvironment,
    publishAction: PublishAction
  ): PublishEnvironment {
    try {
      log.trace("starting env: {} / {} - application features", env.name, env.id)
      // all the features for this environment in this application regardless of values
      val features = QDbApplicationFeature().whenArchived.isNull
        .parentApplication.environments.id.eq(env.id)
        .select(
          QDbApplicationFeature.Alias.id,
          QDbApplicationFeature.Alias.key,
          QDbApplicationFeature.Alias.valueType,
          QDbApplicationFeature.Alias.version
        ).findList().associateBy { it.id!! }.toMutableMap()

      val featureGroupRolloutStrategy = if (featureGroupsEnabled) internalFeatureGroupApi.collectStrategiesFromGroupsForEnvironment(env.id) else mapOf()

      val fvFinder = addSelectorToFeatureValue(QDbFeatureValue())
        .environment.whenArchived.isNull.environment.whenUnpublished.isNull.environment.eq(env)

      val eci = PublishEnvironment()
        .action(publishAction)
        .environment(toEnvironment(env))
        .organizationId(env.parentApplication.portfolio.organization.id)
        .portfolioId(env.parentApplication.portfolio.id)
        .applicationId(env.parentApplication.id)
          // toCacheEnvironmentFeature MUTATES the `features` map and removes any feature values it finds
        .featureValues(fvFinder.findList().map { fv: DbFeatureValue -> toCacheEnvironmentFeature(fv, features, featureGroupRolloutStrategy[fv.feature.id]) })
        .serviceAccounts(
          QDbServiceAccount().select(QDbServiceAccount.Alias.id).serviceAccountEnvironments.environment.id.eq(env.id)
            .findList().map { obj: DbServiceAccount -> obj.id }
        )
        .count(count)

      // now add in the remaining features with empty values, this is a mutated map
      features.values.forEach { feature: DbApplicationFeature ->
        val toCacheFeature = toCacheFeature(feature)
        eci.addFeatureValuesItem(
          CacheEnvironmentFeature().feature(toCacheFeature)
            .featureProperties(featureModelWalker.walk(feature, null, toCacheFeature, null, null))
        )
      }

      log.trace("publishing env: {} / {} - full body {}", env.name, env.id, eci)

      return eci
    } catch (e: Exception) {
      log.error("failed to publish", e)
      throw e
    }
  }

  private fun toCacheEnvironmentFeature(
    dfv: DbFeatureValue,
    features: MutableMap<UUID, DbApplicationFeature>,
    featureGroupRolloutStrategies: List<RolloutStrategy>?
  ): CacheEnvironmentFeature {
    log.trace("cache-environment-feature")
    val feature = features[dfv.feature.id]
    features.remove(dfv.feature.id)
    val toCacheFeature = toCacheFeature(feature!!)
    val toCacheFeatureValue = toCacheFeatureValue(dfv, feature, featureGroupRolloutStrategies)

    return CacheEnvironmentFeature()
      .feature(toCacheFeature)
      .value(toCacheFeatureValue)
      .featureProperties(featureModelWalker.walk(feature, dfv, toCacheFeature, toCacheFeatureValue, featureGroupRolloutStrategies))
  }

  private fun toEnvironment(env: DbEnvironment): CacheEnvironment {
    // match these fields with the finder environmentsByCacheName, so you don't get fields you don't need
    val ce = CacheEnvironment()
      .id(env.id)
      .version(env.version)

    if (env.userEnvironmentInfo != null) {
      ce.environmentInfo.putAll(env.userEnvironmentInfo)
    }

    if (env.managementEnvironmentInfo != null) {
      ce.environmentInfo.putAll(env.managementEnvironmentInfo)
    }

    ce.webhookEnvironment = env.webhookEnvironmentInfo

    return ce
  }

  private fun toCacheFeature(feature: DbApplicationFeature): CacheFeature {
    return CacheFeature()
      .id(feature.id)
      .key(feature.key)
      .version(feature.version)
      .valueType(feature.valueType)
      .filters(
        QDbFeatureFilter()
          .select(QDbFeatureFilter.Alias.id)
          .applicationFeatures.id.eq(feature.id)
          .findList().map { it.id }.ifEmpty { null }
      )
  }

  private fun toCacheFeatureValue(dfv: DbFeatureValue?, feature: DbApplicationFeature, featureGroupRolloutStrategies: List<RolloutStrategy>?): CacheFeatureValue? {
    return if (dfv == null) {
      null
    } else CacheFeatureValue()
      .id(dfv.id!!)
      .version(dfv.version!!)
      .value(featureValueAsObject(dfv.defaultValue, feature.valueType))
      .locked(dfv.isLocked)
      .rolloutStrategies(commonCacheGenerator.collectCombinedRolloutStrategies(dfv, featureGroupRolloutStrategies))
      .key(feature.key)
      .retired(dfv.retired)
      .personIdWhoChanged(dfv.whoUpdated.id)
  }

  private fun featureValueAsObject(value: String?, valueType: FeatureValueType): Any? {
    if (value == null) return null
    if (FeatureValueType.BOOLEAN == valueType) {
      return value.toBoolean()
    }
    if (FeatureValueType.JSON == valueType || FeatureValueType.STRING == valueType) {
      return value
    }

    return if (FeatureValueType.NUMBER == valueType) {
      value.toBigDecimal()
    } else null
  }

  private fun allEnvironments(wantCount: Boolean): QDbEnvironment {
    val envQuery = publishableEnvironments()
      .environmentFeatures.feature.fetch().parentApplication.fetch(
        QDbApplication.Alias.id
      ).parentApplication.portfolio.fetch(QDbPortfolio.Alias.id)
      .parentApplication.portfolio.organization.fetch(
        QDbOrganization.Alias.id
      )

    return if (wantCount) {
      envQuery.select(
        QDbEnvironment.Alias.id,
      )
    } else {
      envQuery.select(
        QDbEnvironment.Alias.id,
        QDbEnvironment.Alias.name,
        QDbEnvironment.Alias.version,
        QDbEnvironment.Alias.userEnvironmentInfo,
        QDbEnvironment.Alias.managementEnvironmentInfo,
        QDbEnvironment.Alias.webhookEnvironmentInfo
      )
    }
  }

  override fun publishFeatureChange(featureValue: DbFeatureValue) {
    afterCommit { innerPublishFeatureValueChange(featureValue, cacheBroadcast) }
  }

  private fun innerPublishFeatureValueChange(
    featureValue: DbFeatureValue,
    cacheBroadcast: CacheBroadcast
  ) {
    val featureGroupRolloutStrategy =  if (featureGroupsEnabled) internalFeatureGroupApi.collectStrategiesFromGroupsForEnvironmentFeature(
      featureValue.environment.id,
      featureValue.feature.id) else listOf()

    cacheBroadcast.publishFeatures(
      PublishFeatureValues().addFeaturesItem(
        PublishFeatureValue()
          .feature(
            toCacheEnvironmentFeature(
              featureValue,
              mutableMapOf(featureValue.feature.id to featureValue.feature),
              featureGroupRolloutStrategy
            )
          )
          .environmentId(featureValue.environment.id)
          .action(PublishAction.UPDATE)
      )
    )
  }




  override fun deleteFeatureChange(feature: DbApplicationFeature, environmentId: UUID) {
    afterCommit {
      cacheBroadcast.publishFeatures(
        PublishFeatureValues().addFeaturesItem(
          PublishFeatureValue()
            .feature(
              CacheEnvironmentFeature()
                .feature(toCacheFeature(feature))
            )
            .environmentId(environmentId)
            .action(PublishAction.DELETE)
        )
      )
    }
  }

  // this call comes in from the service layer
  override fun updateServiceAccount(serviceAccount: DbServiceAccount, publishAction: PublishAction) {
    afterCommit { internalUpdateServiceAccount(serviceAccount, publishAction) }
  }

  private fun internalUpdateServiceAccount(serviceAccount: DbServiceAccount, publishAction: PublishAction) {
    if (publishAction != PublishAction.DELETE) {
      log.debug("Updating service account {} -> {}", serviceAccount.id, serviceAccount.apiKeyServerEval)
      cacheBroadcast.publishServiceAccount(
        PublishServiceAccount()
          .count(allServiceAccounts().findCount())
          .serviceAccount(fillServiceAccount(serviceAccount))
          .action(publishAction)
      )
    } else {
      log.info("can't publish service account, no broadcaster")
    }
  }


  override fun deleteServiceAccount(id: UUID) {
    afterCommit { internalDeleteServiceAccount(id) }
  }

  private fun internalDeleteServiceAccount(id: UUID) {
    log.debug("Sending delete for service account `{}`", id)
    cacheBroadcast.publishServiceAccount(
      PublishServiceAccount()
        .count(allServiceAccounts().findCount() - 1) // now one less
        .serviceAccount(
          CacheServiceAccount()
            .id(id)
            .apiKeyServerSide("")
            .apiKeyClientSide("")
            .version(Long.MAX_VALUE)
            .permissions(serviceAccountPermissions(id))
        ) // the cache only needs the id, the permissions let edge caches (e.g. Fastly) purge what it was served
        .action(PublishAction.DELETE)
    )
  }

  /**
   * The permissions on publishable environments. Archiving and unpublishing a service account only mark it, so these
   * are still present when its delete is published (after commit), which lets edge caches keyed by environment purge.
   */
  private fun serviceAccountPermissions(id: UUID): List<CacheServiceAccountPermission> {
    return QDbServiceAccountEnvironment()
      .select(QDbServiceAccountEnvironment.Alias.permissions)
      .serviceAccount.id.eq(id)
      .environment.whenUnpublished.isNull
      .environment.whenArchived.isNull
      .environment.fetch(QDbEnvironment.Alias.id)
      .findList().map { sap: DbServiceAccountEnvironment ->
        CacheServiceAccountPermission()
          .permissions(EnvironmentPermissions.forEdge(convertUtils.splitServiceAccountPermissions(sap.permissions) ?: listOf()))
          .environmentId(sap.environment.id)
      }
  }

  override fun updateEnvironment(environment: DbEnvironment, publishAction: PublishAction) {
    afterCommit { internalUpdateEnvironment(environment, publishAction) }
  }

  private fun internalUpdateEnvironment(environment: DbEnvironment?, publishAction: PublishAction) {
    if (environment != null) {
      log.trace("publishing environment {} ({})", environment.name, environment.id)
      val environmentCacheItem = fillEnvironmentCacheItem(
        allEnvironments(true).findCount(),
        environment,
        publishAction
      )
      cacheBroadcast.publishEnvironment(environmentCacheItem)
    }
  }

  override fun deleteEnvironment(id: UUID) {
    afterCommit { internalDeleteEnvironment(id) }
  }

  private fun internalDeleteEnvironment(id: UUID) {
    log.debug("deleting environment: `{}`", id)
    val randomUUID = UUID.randomUUID() // we use this to fill in not-nullable fields
    cacheBroadcast.publishEnvironment(
      PublishEnvironment()
        .organizationId(randomUUID)
        .portfolioId(randomUUID)
        .applicationId(randomUUID)
        .count(allEnvironments(true).findCount() - 1)
        .environment(CacheEnvironment().id(id).version(Long.MAX_VALUE))
        .action(PublishAction.DELETE)
    )
  }

  /**
   * unlike pushing out feature values one by one as they change, this can represent the deletion of a feature value
   * across the board.
   */
  private fun publishAppLevelFeatureChange(
    appFeature: DbApplicationFeature,
    action: PublishAction,
    originalKey: String?
  ) {
    val featureValues: MutableMap<UUID, DbFeatureValue> = HashMap()
    if (action != PublishAction.DELETE) {
      // dont' care about values if deleting
      QDbFeatureValue().environment.whenArchived.isNull.environment.whenUnpublished.isNull.environment.parentApplication.eq(
        appFeature.parentApplication
      ).feature.eq(appFeature).findEach { fe: DbFeatureValue -> featureValues[fe.environment.id] = fe }
    }
    val cacheFeature = toCacheFeature(appFeature)

    // deletes cause the key to change, so this restores it, SDKs should be using the ID in any case
    if (originalKey != null) {
      cacheFeature.key = originalKey
    }

    QDbEnvironment().parentApplication.eq(appFeature.parentApplication)
      .whenArchived.isNull
      .whenUnpublished.isNull.findList()
      .forEach { env: DbEnvironment ->
        val featureGroupStrategies = if (featureGroupsEnabled) internalFeatureGroupApi.collectStrategiesFromGroupsForEnvironmentFeature(env.id, appFeature.id) else listOf()
        val dfv = featureValues[env.id]
        val toCacheFeatureValue = toCacheFeatureValue(dfv, appFeature, featureGroupStrategies)
        // deletes cause the key to change, so this restores it, SDKs should be using the ID in any case
        if (originalKey != null && toCacheFeatureValue != null) {
          toCacheFeatureValue.key = originalKey
        }

        cacheBroadcast.publishFeatures(
          PublishFeatureValues().addFeaturesItem(
            PublishFeatureValue()
              .feature(
                CacheEnvironmentFeature()
                  .feature(cacheFeature)
                  .value(toCacheFeatureValue)
                  .featureProperties(featureModelWalker.walk(
                    appFeature,
                    dfv,
                    cacheFeature,
                    toCacheFeatureValue,
                    featureGroupStrategies
                  ))
              )
              .environmentId(env.id).action(action)
          )
        )
      }
  }

  override fun publishFeatureChange(appFeature: DbApplicationFeature, action: PublishAction) {
    afterCommit { publishAppLevelFeatureChange(appFeature, action, null) }
  }

  override fun publishFeatureChange(appFeature: DbApplicationFeature, update: PublishAction, featureKey: String) {
    afterCommit { publishAppLevelFeatureChange(appFeature, update, featureKey) }
  }

  companion object {
    private val log = LoggerFactory.getLogger(DbCacheSource::class.java)
  }

  /**
   * dacha2 asks for this when it does not have the environment cached, so it must only return publishable
   * environments - otherwise an unpublished or archived one (or one in an archived organisation) comes straight back
   */
  override fun getEnvironment(id: UUID): PublishEnvironment? {
    return publishableEnvironment(id)
  }

  override fun getServiceAccount(apiKey: String): CacheServiceAccount? {
    return findServiceAccount(apiKey)?.let {
      fillServiceAccount(it)
    }
  }

  override fun refreshPortfolios(portfolioIds: List<UUID>) {
    val count = allEnvironments(true).findCount()
    allEnvironments(false).parentApplication.portfolio.id.`in`(portfolioIds).findEach {
      executor.submit {
        val eci = fillEnvironmentCacheItem(count, it, PublishAction.UPDATE)
        cacheBroadcast.publishEnvironment(eci)
      }
    }

    val saCount = allServiceAccounts().findCount()

    allServiceAccounts().portfolio.id.`in`(portfolioIds).findEach {
      executor.submit {
        cacheBroadcast.publishServiceAccount(
          PublishServiceAccount()
            .count(saCount)
            .serviceAccount(fillServiceAccount(it))
            .action(PublishAction.UPDATE)
        )
      }
    }
  }

  override fun refreshApplications(applicationIds: List<UUID>) {
    val count = allEnvironments(true).findCount()
    allEnvironments(false).parentApplication.id.`in`(applicationIds).findEach {
      executor.submit {
        val eci = fillEnvironmentCacheItem(count, it, PublishAction.UPDATE)
        cacheBroadcast.publishEnvironment(eci)
      }
    }
  }

  override fun refreshEntireDatabase() {
    publishObjectsAssociatedWithCache()
  }
}
