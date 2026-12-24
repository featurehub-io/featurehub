package io.featurehub.db.services

import io.featurehub.db.model.DbApplicationFeature
import io.featurehub.db.model.DbEnvironment
import io.featurehub.db.model.DbEnvironmentLabel
import io.featurehub.db.model.DbFeatureValue
import io.featurehub.db.model.DbFeatureValueVersion
import io.featurehub.db.model.DbPerson
import io.featurehub.mr.model.FeatureValueType

/**
 * How a feature's value starts in an environment, when one is made for it (see
 * [InternalFeatureApi.createMissingFeatureValues]). A boolean starts `false`, and a string, number or JSON value with
 * no value.
 *
 * The environment's labels decide whether it starts locked or retired. Of the labels that say, the stricter wins:
 * locked beats unlocked, and retired beats not retired. When none says, a boolean starts locked and anything else
 * unlocked, and nothing starts retired. Making a value with these needs no permission in the environment: they are
 * what the environment's labels say, not the choice of whoever caused the value to be made.
 */
object FeatureValueDefaults {
  fun newValue(feature: DbApplicationFeature, environment: DbEnvironment, whoCreated: DbPerson): DbFeatureValue {
    val boolean = feature.valueType == FeatureValueType.BOOLEAN
    val labels = environment.labels

    val locked = startsLocked(boolean, labels)
    val retired = startsRetired(labels)

    return DbFeatureValue(whoCreated, locked, feature, environment, if (boolean) false.toString() else null).also {
      it.retired = retired
    }
  }

  /**
   * Whether [value] is still as a value starts: as [newValue] makes it for its environment's labels today, or, for one
   * the after-migration backfill made, with no value, unlocked and not retired. No strategies either way.
   */
  fun isAsItStarted(value: DbFeatureValue): Boolean {
    val boolean = value.feature.valueType == FeatureValueType.BOOLEAN
    val labels = value.environment.labels
    val asMade = value.defaultValue == (if (boolean) false.toString() else null) &&
      value.isLocked == startsLocked(boolean, labels) && value.retired == startsRetired(labels)
    val backfilled = value.defaultValue == null && !value.isLocked && !value.retired

    return (asMade || backfilled) && value.rolloutStrategies.isEmpty() && value.sharedRolloutStrategies.isEmpty() &&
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

  private fun startsLocked(boolean: Boolean, labels: Collection<DbEnvironmentLabel>): Boolean =
    stricter(labels.mapNotNull(DbEnvironmentLabel::getLockDefault)) ?: boolean

  private fun startsRetired(labels: Collection<DbEnvironmentLabel>): Boolean =
    stricter(labels.mapNotNull(DbEnvironmentLabel::getRetireDefault)) ?: false

  /** true if any says true, false if they all say false, null if none says */
  private fun stricter(settings: List<Boolean>): Boolean? =
    if (settings.isEmpty()) null else settings.any { it }
}
