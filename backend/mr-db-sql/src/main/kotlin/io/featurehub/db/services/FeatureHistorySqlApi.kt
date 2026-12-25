package io.featurehub.db.services

import io.featurehub.db.api.FeatureHistoryApi
import io.featurehub.db.model.DbFeatureValueVersion
import io.featurehub.db.model.SharedRolloutStrategyVersion
import io.featurehub.db.model.query.QDbApplicationFeature
import io.featurehub.db.model.query.QDbApplicationRolloutStrategy
import io.featurehub.db.model.query.QDbFeatureValue
import io.featurehub.db.model.query.QDbFeatureValueVersion
import io.featurehub.db.model.query.QDbPerson
import io.featurehub.db.model.query.QDbPortfolioRolloutStrategy
import io.featurehub.db.model.query.QDbScheduledRollout
import io.featurehub.mr.model.*
import java.time.ZoneOffset
import java.util.UUID


interface InternalFeatureHistoryApi

class FeatureHistorySqlApi : InternalFeatureHistoryApi, FeatureHistoryApi {
  fun history(environmentId: UUID, applicationFeature: UUID, featureValue: UUID): List<DbFeatureValueVersion> {
    return QDbFeatureValueVersion().feature.id.eq(applicationFeature).id.id.eq(featureValue).findList()
  }

  override fun listHistory(
    appId: UUID,
    environmentIds: List<UUID>,
    versions: List<Long>,
    keys: List<String>,
    featureIds: List<UUID>,
    max: Int?,
    startAt: Int?,
    orderDescending: Boolean
  ): FeatureHistoryList {
    val highest = ((max ?: 20).coerceAtLeast(1)).coerceAtMost(100)
    val start = (startAt?.coerceAtLeast(0) ?: 0)
    var finder = QDbFeatureValueVersion()
      .select(
        QDbFeatureValueVersion.Alias.id,
        QDbFeatureValueVersion.Alias.defaultValue,
        QDbFeatureValueVersion.Alias.versionFrom,
        QDbFeatureValueVersion.Alias.locked,
        QDbFeatureValueVersion.Alias.retired,
        QDbFeatureValueVersion.Alias.rolloutStrategies,
        QDbFeatureValueVersion.Alias.sharedRolloutStrategies,
        QDbFeatureValueVersion.Alias.sharedPortfolioRolloutStrategies,
        QDbFeatureValueVersion.Alias.featureGroupStrategies,
        QDbFeatureValueVersion.Alias.whenCreated,
        QDbFeatureValueVersion.Alias.featureKey,
        QDbFeatureValueVersion.Alias.valueType,
        QDbFeatureValueVersion.Alias.rolloutId,
        QDbFeatureValueVersion.Alias.rolloutPointAt,
        QDbFeatureValueVersion.Alias.rolloutStepBack,
      )
      .whoUpdated.fetch(QDbPerson.Alias.id, QDbPerson.Alias.name, QDbPerson.Alias.personType, QDbPerson.Alias.email)
      .featureValue.fetch(QDbFeatureValue.Alias.id, QDbFeatureValue.Alias.environment.id)
      .feature.fetch(
        QDbApplicationFeature.Alias.key,
        QDbApplicationFeature.Alias.id,
        QDbApplicationFeature.Alias.valueType
      )
      .feature.parentApplication.id.eq(appId)

    if (environmentIds.isNotEmpty()) {
      finder = finder.featureValue.environment.id.`in`(environmentIds)
    }

    if (featureIds.isNotEmpty()) {
      finder = finder.feature.id.`in`(featureIds)
    } else if (keys.isNotEmpty()) {
      // a key finds the versions of the feature that has it now, and the versions recorded while a feature had it
      finder = finder.or().feature.key.`in`(keys).featureKey.`in`(keys).endOr()
    }

    if (versions.isNotEmpty() && ((featureIds.isNotEmpty() && featureIds.size == 1) || (keys.isNotEmpty() && keys.size == 1))) {
      finder = finder.id.version.`in`(versions)
    }

    val count = finder.findFutureCount()
    finder = finder.setMaxRows(highest).setFirstRow(start)

    // a value's version is its order, but each value has its own versions. So only the history of one value (one feature
    // in one environment) is ordered by version: anything wider is ordered by when each was made (then by version), or
    // the limit would drop a newer change with a lower one. A key may find more than one feature's
    val byTime = environmentIds.size != 1 || featureIds.size != 1
    if (orderDescending) {
      finder = if (byTime) finder.orderBy().whenCreated.desc().id.version.desc() else finder.orderBy().id.version.desc()
    } else {
      finder = if (byTime) finder.orderBy().whenCreated.asc().id.version.asc() else finder.orderBy().id.version.asc()
    }

    val data = finder.findList()

    val scheduledRollouts = data.mapNotNull { it.rolloutId }.toSet().let { ids ->
      if (ids.isEmpty()) emptyMap() else
        QDbScheduledRollout().select(QDbScheduledRollout.Alias.id, QDbScheduledRollout.Alias.name).id.`in`(ids).findList()
          .associate { it.id to it.name }
    }

    val items = mutableMapOf<FeatureHistoryItem, FeatureHistoryItem>()

    data.forEach { it ->
      val key =
        FeatureHistoryItem().featureId(it.feature.id).featureValueId(it.id.id).envId(it.featureValue.environment.id)
      var item = items[key]

      if (item == null) {
        item = key.copy()
        items[key] = item
      }

      // the value is stored as text, so read it with the type the feature had when this version was recorded
      val valueType = it.valueType ?: it.feature.valueType

      // order matters, FG strategies occur before app strategies
      if (it.featureGroupStrategies.isNotEmpty()) {
        // these are already fully resolved (not an id reference to a shared/versioned strategy), as a feature
        // group's strategy applies uniformly to every feature in the group
        it.rolloutStrategies.addAll(it.featureGroupStrategies)
      }


      if (it.sharedRolloutStrategies.isNotEmpty()) {
        // this returns them in a random order, so we need to stuff them into the rollout strategies in the order they
        // appear in the sharedRolloutStrategies map
        val foundSharedStrategies = QDbApplicationRolloutStrategy()
          .id.`in`(it.sharedRolloutStrategies.map { s -> s.strategyId })
          .application.id.eq(appId).findList()

        it.sharedRolloutStrategies.forEach { strategy ->
          foundSharedStrategies.find { it.id == strategy.strategyId }?.let { pairedStrategy ->
            val rs = RolloutStrategy()
              .id(pairedStrategy.shortUniqueCode)
              .value(convert(strategy.value, valueType))
              .name(pairedStrategy.name)

            copySharedRules(rs, pairedStrategy.strategy?.attributes, pairedStrategy.strategy?.percentage,
              pairedStrategy.strategy?.percentageAttributes, strategy)

            if (pairedStrategy.whenArchived != null) {
              rs.name(pairedStrategy.name.split(Conversions.archiveSuffix)[0])
            }

            it.rolloutStrategies.add(rs)
          }
        }
      }

      if (it.sharedPortfolioRolloutStrategies.isNotEmpty()) {
        // this returns them in a random order, so we need to stuff them into the rollout strategies in the order they
        // appear in the sharedRolloutStrategies map
        val foundSharedStrategies = QDbPortfolioRolloutStrategy()
          .id.`in`(it.sharedPortfolioRolloutStrategies.map { s -> s.strategyId })
          .findList()

        it.sharedPortfolioRolloutStrategies.forEach { strategy ->
          foundSharedStrategies.find { it.id == strategy.strategyId }?.let { pairedStrategy ->
            val rs = RolloutStrategy()
              .id(pairedStrategy.shortUniqueCode)
              .value(convert(strategy.value, valueType))
              .name(pairedStrategy.name)

            copySharedRules(rs, pairedStrategy.strategy?.attributes, pairedStrategy.strategy?.percentage,
              pairedStrategy.strategy?.percentageAttributes, strategy)

             if (pairedStrategy.whenArchived != null) {
               rs.name(pairedStrategy.name.split(Conversions.archiveSuffix)[0])
             }

            it.rolloutStrategies.add(rs)
          }
        }
      }

      item!!.addHistoryItem(
        FeatureHistoryValue()
          .versionFrom(it.versionFrom)
          .key(it.featureKey).type(it.valueType)
          .value(convert(it.defaultValue, valueType)).version(it.id.version).retired(it.isRetired)
          .locked(it.isLocked).rolloutStrategies(it.rolloutStrategies).`when`(it.whenCreated.atOffset(ZoneOffset.UTC))
          .who(
            AnemicPerson().id(it.whoUpdated.id).name(it.whoUpdated.name).type(it.whoUpdated.personType)
              .email(it.whoUpdated.email)
          )
          .scheduledRollout(it.rolloutId?.let { id ->
            FeatureHistoryScheduledRollout().id(id).name(scheduledRollouts[id])
              .pointAt(it.rolloutPointAt?.atOffset(ZoneOffset.UTC)).stepBack(it.rolloutStepBack == true)
          })
      )
    }

    return FeatureHistoryList()
      .max(count.get().toLong())
      .items(items.values.toList())
  }

  /**
   * Application and portfolio strategies are stored on the feature value version by reference only, so pull
   * the rules (attributes / percentage) from the shared strategy so the history can show what they are. A
   * per-feature-value percentage override takes precedence over the shared strategy's percentage.
   */
  private fun copySharedRules(
    rs: RolloutStrategy,
    attributes: List<RolloutStrategyAttribute>?,
    percentage: Int?,
    percentageAttributes: List<String>?,
    usage: SharedRolloutStrategyVersion
  ) {
    rs.attributes(attributes?.toMutableList() ?: mutableListOf())
    rs.percentage(usage.getpOride() ?: percentage)
    rs.percentageAttributes(percentageAttributes?.toMutableList())
  }

  // a value can be kept when the feature's type changes, so a version recorded as a number or a boolean may hold text
  // that isn't one. It is shown as the text it is, rather than failing the whole history or showing it as false
  private fun convert(defaultValue: Any?, valueType: FeatureValueType): Any? {
    return when (valueType) {
      FeatureValueType.BOOLEAN -> defaultValue?.let { booleanOrText(it.toString()) } ?: false
      FeatureValueType.STRING -> defaultValue as String?
      FeatureValueType.NUMBER -> defaultValue?.let { it.toString().toBigDecimalOrNull() ?: it }
      FeatureValueType.JSON -> defaultValue as String?
    }
  }

  private fun booleanOrText(text: String): Any = when (text) {
    "true" -> true
    "false" -> false
    else -> text
  }

  private fun convert(defaultValue: String?, valueType: FeatureValueType): Any? {
    return when (valueType) {
      FeatureValueType.BOOLEAN -> defaultValue?.let { booleanOrText(it) } ?: false
      FeatureValueType.STRING -> defaultValue
      FeatureValueType.NUMBER -> defaultValue?.let { it.toBigDecimalOrNull() ?: it }
      FeatureValueType.JSON -> defaultValue
    }
  }
}
