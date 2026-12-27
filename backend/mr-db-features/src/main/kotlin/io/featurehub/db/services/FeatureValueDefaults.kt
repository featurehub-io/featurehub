package io.featurehub.db.services

import io.featurehub.db.model.DbApplicationFeature
import io.featurehub.db.model.DbEnvironment
import io.featurehub.db.model.DbFeatureValue
import io.featurehub.db.model.DbFeatureValueVersion
import io.featurehub.db.model.DbPerson
import io.featurehub.mr.model.FeatureValueType

/**
 * How a feature's value starts in an environment, when one is made for it (see
 * [InternalFeatureApi.createMissingFeatureValues]). A boolean starts `false`, and a string, number or JSON value with
 * no value.
 *
 * The environment's policy decides whether it starts locked or retired, whatever its type. In an environment with no
 * policy it starts unlocked and not retired. One marked production that is still to be given its production policy
 * ([isWaitingForProductionPolicy]) starts it locked, as that policy does at first. Making a value with these needs no permission in the environment: they are
 * what the environment's policy says, not the choice of whoever caused the value to be made.
 */
object FeatureValueDefaults {
  fun newValue(feature: DbApplicationFeature, environment: DbEnvironment, whoCreated: DbPerson): DbFeatureValue {
    val boolean = feature.valueType == FeatureValueType.BOOLEAN

    return DbFeatureValue(whoCreated, startsLocked(environment), feature, environment, if (boolean) false.toString() else null).also {
      it.retired = startsRetired(environment)
    }
  }

  /**
   * Whether [value] is still as a value starts: as [newValue] makes it for its environment's policy today, or with no
   * value, unlocked and not retired. No strategies either way.
   *
   * The second is how the after-migration backfill makes a value, whatever the policy says, and nothing stored tells
   * one it made apart from one made unlocked under a policy that has since changed, so both are taken. Neither holds a
   * lock or a retirement someone could have set, and the caller checks the value's history for changes, so a client
   * that sends a first value for one overwrites nothing it hasn't seen. A value the policy made locked or retired is
   * taken only while it still says so of new values.
   */
  fun isAsItStarted(value: DbFeatureValue): Boolean {
    val boolean = value.feature.valueType == FeatureValueType.BOOLEAN
    val asMade = value.defaultValue == (if (boolean) false.toString() else null) &&
      value.isLocked == startsLocked(value.environment) && value.retired == startsRetired(value.environment)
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

  private fun startsLocked(environment: DbEnvironment): Boolean =
    environment.policy?.isLockDefault == true || isWaitingForProductionPolicy(environment)

  /**
   * Whether an environment is marked production without a policy that makes it one: an older server marked it, or the
   * upgrade failed for its portfolio. The next start gives it the original production policy.
   */
  private fun isWaitingForProductionPolicy(environment: DbEnvironment): Boolean =
    environment.isProductionEnvironment && environment.policy?.isLegacyProduction != true

  private fun startsRetired(environment: DbEnvironment): Boolean = environment.policy?.isRetireDefault ?: false
}
