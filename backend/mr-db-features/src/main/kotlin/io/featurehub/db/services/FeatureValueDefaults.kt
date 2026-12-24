package io.featurehub.db.services

import io.featurehub.db.model.DbApplicationFeature
import io.featurehub.db.model.DbEnvironment
import io.featurehub.db.model.DbFeatureValue
import io.featurehub.db.model.DbFeatureValueVersion
import io.featurehub.db.model.DbPerson
import io.featurehub.mr.model.FeatureValueType

/**
 * How a feature's value starts in an environment, when one is made for it (see
 * [InternalFeatureApi.createMissingFeatureValues]): a boolean starts `false` and locked, and a string, number or JSON
 * value starts with no value and unlocked. None starts retired.
 */
object FeatureValueDefaults {
  fun newValue(feature: DbApplicationFeature, environment: DbEnvironment, whoCreated: DbPerson): DbFeatureValue {
    val boolean = feature.valueType == FeatureValueType.BOOLEAN

    return DbFeatureValue(whoCreated, boolean, feature, environment, if (boolean) false.toString() else null).also {
      it.retired = false
    }
  }

  /**
   * Whether [value] is still as a value starts: as [newValue] makes it, or, for one the after-migration backfill made,
   * with no value and unlocked. No strategies and not retired either way.
   */
  fun isAsItStarted(value: DbFeatureValue): Boolean {
    val unset = value.defaultValue == null && !value.isLocked
    val started = if (value.feature.valueType == FeatureValueType.BOOLEAN)
      unset || (value.defaultValue == false.toString() && value.isLocked) else unset

    return started && !value.retired && value.rolloutStrategies.isEmpty() && value.sharedRolloutStrategies.isEmpty() &&
      value.sharedPortfolioRolloutStrategies.isEmpty()
  }

  /**
   * Whether [entry], one of [value]'s history, holds what [value] does now. Strategies are not compared, so this is only
   * for a value with none ([isAsItStarted]): any [entry] has is a change.
   */
  fun isUnchanged(value: DbFeatureValue, entry: DbFeatureValueVersion): Boolean =
    entry.defaultValue == value.defaultValue && entry.isLocked == value.isLocked && entry.isRetired == value.retired &&
      entry.rolloutStrategies.isEmpty() && entry.sharedRolloutStrategies.isEmpty() &&
      entry.sharedPortfolioRolloutStrategies.isEmpty()
}
