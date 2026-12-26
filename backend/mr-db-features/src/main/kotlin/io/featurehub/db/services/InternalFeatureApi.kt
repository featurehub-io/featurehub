package io.featurehub.db.services

import io.featurehub.jersey.config.CacheJsonMapper
import io.featurehub.db.api.FeatureMessagingOperation
import io.featurehub.db.api.MultiFeatureValueUpdate
import io.featurehub.db.api.RolloutStrategyUpdate
import io.featurehub.db.api.SingleFeatureValueUpdate
import io.featurehub.db.api.SingleNullableFeatureValueUpdate
import io.featurehub.db.messaging.FeatureMessagingParameter
import io.featurehub.db.messaging.FeatureValueChangeSource
import io.featurehub.db.messaging.FeatureMessagingPublisher
import io.featurehub.db.model.DbApplicationFeature
import io.featurehub.db.model.DbApplicationRolloutStrategy
import io.featurehub.db.model.DbEnvironment
import io.featurehub.db.model.DbFeatureValue
import io.featurehub.db.model.DbFeatureValueVersion
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.DbPortfolioRolloutStrategy
import io.featurehub.db.model.DbPortfolioStrategyForFeatureValue
import io.featurehub.db.model.DbStrategyForFeatureValue
import io.featurehub.db.model.query.QDbFeatureValue
import io.featurehub.db.model.query.QDbPortfolioRolloutStrategy
import io.featurehub.db.model.query.QDbPortfolioStrategyForFeatureValue
import io.featurehub.db.model.query.QDbStrategyForFeatureValue
import io.featurehub.db.publish.CacheSourceFeatureGroupApi
import io.featurehub.db.publish.CacheSourceFeatureGroupSqlApi
import io.featurehub.mr.events.common.CacheSource
import io.featurehub.mr.model.RolloutStrategy
import jakarta.inject.Inject
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.util.UUID

interface InternalFeatureApi {
  fun saveFeatureValue(featureValue: DbFeatureValue, forceUpdate: Boolean = false)

  /** As the other, keeping in its history that [source] made the change */
  fun saveFeatureValue(featureValue: DbFeatureValue, forceUpdate: Boolean, source: FeatureValueChangeSource?)

  /**
   * Makes and saves, with its first history entry, the value [feature] starts with in [environment], for each
   * environment of [environments] that has no value for it yet (see [FeatureValueDefaults]). Every feature has a
   * value in every environment: one is made as the feature is created, as an environment is created, and as an
   * archived feature is restored. It is made in [whoCreated]'s name, and needs no permission of theirs in the
   * environment, as how a value starts is the environment's to say. Nothing is published or sent: that is the caller's
   * to do.
   *
   * @return the values made, in the order of [environments]
   */
  fun createMissingFeatureValues(
    feature: DbApplicationFeature, environments: Collection<DbEnvironment>, whoCreated: DbPerson
  ): List<DbFeatureValue>

  /**
   * As [createMissingFeatureValues], for each of [features] that has no value in [environment] yet.
   */
  fun createMissingFeatureValues(
    features: Collection<DbApplicationFeature>, environment: DbEnvironment, whoCreated: DbPerson
  ): List<DbFeatureValue>

  /**
   * Forces every feature value for these features/environment to bump version (and be audited), attributing
   * the change to `person` - used when something outside the feature value itself (e.g. a feature group)
   * changed in a way that affects the evaluated value.
   */
  fun forceVersionBump(featureIds: List<UUID>, envId: UUID, person: DbPerson)

  // we want to collect them before we do anything to the feature value like updating any existing strategies, portfolio strategies, application strategies, feature group strategies
  // this should get passed to the update/detach process so it can correctly export the full message
  fun collectFeatureValueStrategies(fv: DbFeatureValue): List<RolloutStrategy>
  fun collectFeatureValueStrategies(featureValueId: UUID): List<RolloutStrategy>

  // updates and publishes the change in the feature value based on attached strategies (history created)
  fun updatedApplicationStrategy(
    strategyForFeatureValue: DbStrategyForFeatureValue,
    applicationStrategyBeingUpdated: RolloutStrategy,
    personWhoUpdated: DbPerson,
    priorStrategiesToUpdate: List<RolloutStrategy>
  )

  // deletes the attachment to an application strategy and publishes the feature value change (history created)
  fun detachApplicationStrategy(
    strategyForFeatureValue: DbStrategyForFeatureValue,
    applicationStrategyBeingDetached: RolloutStrategy,
    personWhoArchived: DbPerson,
    priorStrategiesToUpdate: List<RolloutStrategy>
  )

  // the portfolio strategy has been updated, so the feature needs publishing (and history created)
  fun updatedPortfolioStrategy(
    portfolioStrategy: DbPortfolioStrategyForFeatureValue,
    portfolioStrategyBeingUpdated: RolloutStrategy,
    personWhoUpdated: DbPerson,
    priorStrategiesToUpdate: List<RolloutStrategy>
  )

  // detaching the portfolio strategy means feature needs publishing (and history created)
  fun detachPortfolioStrategy(
    portfolioStrategy: DbPortfolioStrategyForFeatureValue,
    portfolioStrategyBeingDetached: RolloutStrategy,
    personWhoArchived: DbPerson,
    priorStrategiesToUpdate: List<RolloutStrategy>
  )

  companion object {
    fun toRolloutStrategy(appStrategy: DbApplicationRolloutStrategy): RolloutStrategy {
      return RolloutStrategy().id(appStrategy.shortUniqueCode)
        .percentage(appStrategy.strategy.percentage)
        .percentageAttributes(appStrategy.strategy.percentageAttributes)
        .attributes(appStrategy.strategy.attributes)
        .avatar(appStrategy.strategy.avatar)
        .colouring(appStrategy.strategy.colouring)
        .name(appStrategy.name).disabled(false)
    }

    // as attached to a feature value: its value, and its percentage if this feature value overrides it
    /**
     * The shared strategy as it applies to one feature value: a copy (the shared one is reused for every feature value
     * it is attached to) with that feature value's value and, if it has one, its percentage override.
     */
    fun asAttached(sharedStrategy: RolloutStrategy, value: Any?, percentageOverride: Int?): RolloutStrategy {
      val strategy = CacheJsonMapper.mapper.convertValue(sharedStrategy, RolloutStrategy::class.java).value(value)
      percentageOverride?.let { strategy.percentage(it) }
      return strategy
    }

    fun toRolloutStrategy(sharedStrategy: DbStrategyForFeatureValue): RolloutStrategy {
      val strategy = toRolloutStrategy(sharedStrategy.rolloutStrategy).value(sharedStrategy.value)
      sharedStrategy.percentageOverride?.let { strategy.percentage(it) }
      return strategy
    }

    fun toRolloutStrategy(portStrategy: DbPortfolioRolloutStrategy): RolloutStrategy {
      return RolloutStrategy().id(portStrategy.shortUniqueCode)
        .percentage(portStrategy.strategy.percentage)
        .percentageAttributes(portStrategy.strategy.percentageAttributes)
        .attributes(portStrategy.strategy.attributes)
        .avatar(portStrategy.strategy.avatar)
        .colouring(portStrategy.strategy.colouring)
        .name(portStrategy.name).disabled(false)
    }

    fun toRolloutStrategy(portfolioStrategy: DbPortfolioStrategyForFeatureValue): RolloutStrategy {
      val strategy = toRolloutStrategy(portfolioStrategy.rolloutStrategy).value(portfolioStrategy.value)
      portfolioStrategy.percentageOverride?.let { strategy.percentage(it) }
      return strategy
    }
  }
}

class InternalFeatureSqlApi @JvmOverloads @Inject constructor(
  private val convertUtils: Conversions,
  private val cacheSource: CacheSource,
  private val featureMessagePublisher: FeatureMessagingPublisher,
  private val featureGroupApi: CacheSourceFeatureGroupApi = CacheSourceFeatureGroupSqlApi(),
) : InternalFeatureApi {
  private val log: Logger = LoggerFactory.getLogger(InternalFeatureSqlApi::class.java)

  override fun saveFeatureValue(featureValue: DbFeatureValue, forceUpdate: Boolean) {
    saveFeatureValue(featureValue, forceUpdate, null)
  }

  override fun saveFeatureValue(featureValue: DbFeatureValue, forceUpdate: Boolean, source: FeatureValueChangeSource?) {
    val originalVersion = featureValue.version

    if (forceUpdate) {
      featureValue.markAsDirty()
    }

    featureValue.save()

    if (originalVersion != featureValue.version) { // have we got auditing enabled and did the feature change
      // now saved a versioned copy, including whatever feature-group strategies currently apply to this
      // feature in this environment so history/audit reflects the full picture, not just the feature value's
      // own fields
      val featureGroupStrategies =
        featureGroupApi.collectStrategiesFromGroupsForEnvironmentFeature(featureValue.environment.id, featureValue.feature.id)
      DbFeatureValueVersion.fromDbFeatureValue(featureValue, featureValue.version, featureGroupStrategies).apply {
        rolloutId = source?.id
        rolloutPointAt = source?.pointAt
        rolloutStepBack = source?.stepBack
      }.save()
    }

    ScheduledRolloutHooks.featureValueSaved(featureValue, source?.id)
  }

  override fun createMissingFeatureValues(
    feature: DbApplicationFeature, environments: Collection<DbEnvironment>, whoCreated: DbPerson
  ): List<DbFeatureValue> {
    if (environments.isEmpty()) return listOf()

    val existing = QDbFeatureValue().select(QDbFeatureValue.Alias.environment.id)
      .feature.id.eq(feature.id).environment.id.`in`(environments.map { it.id })
      .findList().map { it.environment.id }.toSet()

    return environments.filter { !existing.contains(it.id) }.map { env ->
      FeatureValueDefaults.newValue(feature, env, whoCreated).also { saveFeatureValue(it) }
    }
  }

  override fun createMissingFeatureValues(
    features: Collection<DbApplicationFeature>, environment: DbEnvironment, whoCreated: DbPerson
  ): List<DbFeatureValue> {
    if (features.isEmpty()) return listOf()

    val existing = QDbFeatureValue().select(QDbFeatureValue.Alias.feature.id)
      .environment.id.eq(environment.id).feature.id.`in`(features.map { it.id })
      .findList().map { it.feature.id }.toSet()

    return features.filter { !existing.contains(it.id) }.map { feature ->
      FeatureValueDefaults.newValue(feature, environment, whoCreated).also { saveFeatureValue(it) }
    }
  }

  override fun forceVersionBump(featureIds: List<UUID>, envId: UUID, person: DbPerson) {
    // force a version change on all these features, attributing it to the person who caused it (e.g. editing
    // the feature group that these features belong to)
    QDbFeatureValue()
      .feature.id.`in`(featureIds)
      .environment.id.eq(envId)
      .findList().forEach {
        it.whoUpdated = person
        saveFeatureValue(it, true)
      }
  }

  override fun collectFeatureValueStrategies(fv: DbFeatureValue): List<RolloutStrategy> {
    val fvDirectStrategies = fv.rolloutStrategies

    val portfolioStrategies = QDbPortfolioStrategyForFeatureValue()
      .select(
        QDbPortfolioStrategyForFeatureValue.Alias.rolloutStrategy,
        QDbPortfolioStrategyForFeatureValue.Alias.value,
        QDbPortfolioStrategyForFeatureValue.Alias.percentageOverride
      )
      .featureValue.id.eq(fv.id).orderBy().sortOrder.asc().findList().map { InternalFeatureApi.toRolloutStrategy(it) }

    val appStrategies = QDbStrategyForFeatureValue()
      .select(QDbStrategyForFeatureValue.Alias.rolloutStrategy, QDbStrategyForFeatureValue.Alias.value, QDbStrategyForFeatureValue.Alias.percentageOverride)
      .featureValue.id.eq(fv.id).orderBy().sortOrder.asc().findList().map { InternalFeatureApi.toRolloutStrategy(it) }

    // missing feature group strategies

    return fvDirectStrategies + portfolioStrategies + appStrategies
  }

  override fun collectFeatureValueStrategies(featureValueId: UUID): List<RolloutStrategy> {
    return QDbFeatureValue().id.eq(featureValueId).select(QDbFeatureValue.Alias.rolloutStrategies).findOne()
      ?.let { fv -> collectFeatureValueStrategies(fv) } ?: emptyList()
  }

  override fun updatedApplicationStrategy(
    strategyForFeatureValue: DbStrategyForFeatureValue,
    applicationStrategyBeingUpdated: RolloutStrategy,
    personWhoUpdated: DbPerson,
    priorStrategiesToUpdate: List<RolloutStrategy>
  ) {
    // we need to bump the feature value version even though nothing ostensibly changed
    strategyForFeatureValue.featureValue.let { fv ->
      fv.whoUpdated = personWhoUpdated
      saveFeatureValue(fv, true)

      // this will cause an audit webhook automatically
      cacheSource.publishFeatureChange(fv)

      publishFeatureMessageApplicationStrategyChange(
        fv, toRolloutStrategyUpdate("updated", priorStrategiesToUpdate,
        InternalFeatureApi.asAttached(applicationStrategyBeingUpdated, strategyForFeatureValue.value, strategyForFeatureValue.percentageOverride),
        InternalFeatureApi.toRolloutStrategy(strategyForFeatureValue))
      )
    }
  }

  override fun updatedPortfolioStrategy(
    portfolioStrategy: DbPortfolioStrategyForFeatureValue,
    portfolioStrategyBeingUpdated: RolloutStrategy,
    personWhoUpdated: DbPerson,
    priorStrategiesToUpdate: List<RolloutStrategy>
  ) {
    portfolioStrategy.featureValue.let { fv ->
      fv.whoUpdated = personWhoUpdated
      saveFeatureValue(fv, true)
      cacheSource.publishFeatureChange(fv)
      publishFeatureMessagePortfolioStrategyChange(
        fv, toRolloutStrategyUpdate(
          "updated", priorStrategiesToUpdate,
          InternalFeatureApi.asAttached(portfolioStrategyBeingUpdated, portfolioStrategy.value, portfolioStrategy.percentageOverride),
          InternalFeatureApi.toRolloutStrategy(portfolioStrategy)
        )
      )
    }
  }

  override fun detachPortfolioStrategy(
    portfolioStrategy: DbPortfolioStrategyForFeatureValue,
    portfolioStrategyBeingDetached: RolloutStrategy,
    personWhoArchived: DbPerson,
    priorStrategiesToUpdate: List<RolloutStrategy>
  ) {
    // this removes the strategy and forces the feature to update & create a new historical record
    QDbFeatureValue().id.eq(portfolioStrategy.featureValue.id).findOne()?.let { fv ->
      // hold onto it because the object will be deleted
      val original = InternalFeatureApi.asAttached(portfolioStrategyBeingDetached, portfolioStrategy.value, portfolioStrategy.percentageOverride)

      if (fv.sharedPortfolioRolloutStrategies.removeIf { it.id == portfolioStrategy.id }) {
        fv.whoUpdated = personWhoArchived
        saveFeatureValue(fv, true)

        // this will cause an audit webhook automatically
        cacheSource.publishFeatureChange(fv)
        publishFeatureMessagePortfolioStrategyChange(
          fv, toRolloutStrategyUpdate(
            "deleted",
            priorStrategiesToUpdate,
            original, null
          )
        )
      }
    }
  }

  private fun publishFeatureMessagePortfolioStrategyChange(
    fv: DbFeatureValue,
    portfolioStrategyUpdates: MultiFeatureValueUpdate<RolloutStrategyUpdate, RolloutStrategy>
  ) {
    publishFeatureMessage(fv, null, portfolioStrategyUpdates)
  }

  private fun toRolloutStrategyUpdate(
    action: String,
    priorStrategies: List<RolloutStrategy>,
    originalStrategy: RolloutStrategy,
    newStrategy: RolloutStrategy?
  ): MultiFeatureValueUpdate<RolloutStrategyUpdate, RolloutStrategy> {
    return MultiFeatureValueUpdate(
      true,
      mutableListOf(RolloutStrategyUpdate(type = action, old = originalStrategy, new = newStrategy)),
      mutableListOf(),
      priorStrategies
    )
  }

  private fun publishFeatureMessageApplicationStrategyChange(
    fv: DbFeatureValue,
    appStrategyUpdates: MultiFeatureValueUpdate<RolloutStrategyUpdate, RolloutStrategy>
  ) {
    publishFeatureMessage(fv, appStrategyUpdates, null)
  }


  private fun publishFeatureMessage(
    fv: DbFeatureValue,
    appStrategyUpdates: MultiFeatureValueUpdate<RolloutStrategyUpdate, RolloutStrategy>?,
    portfolioStrategyUpdates: MultiFeatureValueUpdate<RolloutStrategyUpdate, RolloutStrategy>?,
  ) {
    val singleNotUpdated = SingleFeatureValueUpdate(hasChanged = false, updated = false, previous = false)

    try {
      // this is a more complex diff publish
      featureMessagePublisher.publish(
        FeatureMessagingParameter(
          fv, singleNotUpdated,
          SingleNullableFeatureValueUpdate(false, null, null), singleNotUpdated,
          MultiFeatureValueUpdate(),
          appStrategyUpdates ?: MultiFeatureValueUpdate(), portfolioStrategyUpdates ?: MultiFeatureValueUpdate(),
          SingleNullableFeatureValueUpdate(true, fv.version, fv.version - 1), // (updated, previous)
          operation = FeatureMessagingOperation.UPDATE
        ), convertUtils.organizationId()
      )
    } catch (e: Exception) {
      log.error(
        "failed to process publish request for feature {} (id {} in app {})",
        fv.feature.key, fv.feature.id, fv.feature.parentApplication.id, e
      )
    }
  }

  // this needs to remove the connection, create an audit trail, and publish a new record to Edge, and trigger webhooks
  override fun detachApplicationStrategy(
    strategyForFeatureValue: DbStrategyForFeatureValue,
    applicationStrategyBeingDetached: RolloutStrategy,
    personWhoArchived: DbPerson,
    priorStrategiesToUpdate: List<RolloutStrategy>
  ) {
    // this removes the strategy and forces the feature to update & create a new historical record
    QDbFeatureValue().id.eq(strategyForFeatureValue.featureValue.id).findOne()?.let { fv ->
      // hold onto it because the object will be deleted
      val original = InternalFeatureApi.asAttached(applicationStrategyBeingDetached, strategyForFeatureValue.value, strategyForFeatureValue.percentageOverride)

      if (fv.sharedRolloutStrategies.removeIf { it.id == strategyForFeatureValue.id }) {
        fv.whoUpdated = personWhoArchived
        saveFeatureValue(fv, true)

        // this will cause an audit webhook automatically
        cacheSource.publishFeatureChange(fv)
        publishFeatureMessageApplicationStrategyChange(
          fv,  toRolloutStrategyUpdate("deleted",
          priorStrategiesToUpdate,
          original, null)
        )
      }
    }
  }
}
