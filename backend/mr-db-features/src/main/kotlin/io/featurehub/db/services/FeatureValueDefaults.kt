package io.featurehub.db.services

import io.featurehub.db.model.DbApplicationFeature
import io.featurehub.db.model.DbEnvironment
import io.featurehub.db.model.DbFeatureValue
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
}
