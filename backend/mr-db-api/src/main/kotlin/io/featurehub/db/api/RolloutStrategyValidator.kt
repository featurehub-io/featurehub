package io.featurehub.db.api

import io.featurehub.mr.model.*

interface RolloutStrategyValidator {
  class ValidationFailure {
    val customStrategyViolations = mutableMapOf<RolloutStrategy, MutableSet<RolloutStrategyViolation>>()
    val sharedStrategyViolations = mutableMapOf<RolloutStrategyInstance, MutableSet<RolloutStrategyViolation>>()
    val collectionViolationType = mutableSetOf<RolloutStrategyCollectionViolationType>()

    fun add(failure: RolloutStrategyViolation, strategy: RolloutStrategy) {
      customStrategyViolations.computeIfAbsent(strategy) { mutableSetOf() }.add(failure)
    }

    fun add(failure: RolloutStrategyViolation, rsi: RolloutStrategyInstance) {
      sharedStrategyViolations.computeIfAbsent(rsi) { mutableSetOf() }.add(failure)
    }

    fun add(failure: RolloutStrategyCollectionViolationType) {
      collectionViolationType.add(failure)
    }

    @Throws(InvalidStrategyCombination::class)
    fun hasFailedValidation() {
      if (isInvalid) {
        throw InvalidStrategyCombination(this)
      }
    }

    val isInvalid: Boolean
      get() = !(customStrategyViolations.isEmpty() && sharedStrategyViolations.isEmpty() && collectionViolationType.isEmpty())
  }

  class InvalidStrategyCombination(val failure: ValidationFailure) : Exception()

  /**
   * An application or portfolio strategy has a rule with a regular expression that could take exponential time
   * (ATTR_VAL_UNSAFE_REGEX), other than one it already had. [attributeIds] are those rules.
   */
  class UnsafeRegexException(val attributeIds: List<String>) :
    RuntimeException("a rule's regular expression could take too long to match: $attributeIds")

  fun validateStrategies(
    featureValueType: FeatureValueType?, customStrategies: List<RolloutStrategy>,
    sharedStrategies: List<RolloutStrategyInstance>
  ): ValidationFailure

  /**
   * @param persisted the strategies the feature value has now. A rule that is already saved there is not
   * rejected for what the current rollout strategy specification says never matches (see
   * ATTR_CONDITIONAL_NEVER_MATCHES), so a feature value saved before can still have its value or lock changed.
   */
  fun validateStrategies(
    featureValueType: FeatureValueType?,
    customStrategies: List<RolloutStrategy>,
    sharedStrategies: List<RolloutStrategyInstance>, failure: ValidationFailure?,
    persisted: List<RolloutStrategy> = listOf()): ValidationFailure
}
