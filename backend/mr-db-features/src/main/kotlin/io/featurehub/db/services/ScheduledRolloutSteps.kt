package io.featurehub.db.services

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.JsonNodeFactory
import com.fasterxml.jackson.databind.node.ObjectNode
import io.featurehub.mr.model.FeatureValue
import io.featurehub.mr.model.FeatureValueType
import io.featurehub.mr.model.RolloutStrategy
import io.featurehub.mr.model.ScheduledRolloutTargetType
import java.math.BigDecimal
import java.util.UUID

/** Something to set a field to, which can be null. A field with no [SetTo] is left alone. */
data class SetTo<out T : Any>(val set: T?)

/** What a scheduled rollout's step sets on its target */
data class StepChange(val percentage: SetTo<Int>? = null, val value: SetTo<Any>? = null) {
  /** this, and then [later], as one change */
  fun then(later: StepChange) = StepChange(later.percentage ?: percentage, later.value ?: value)

  fun toJson(): String = ScheduledRolloutSteps.mapper.writeValueAsString(
    JsonNodeFactory.instance.objectNode().also { node ->
      percentage?.let { node.set<ObjectNode>(PERCENTAGE, ScheduledRolloutSteps.setNode(it.set)) }
      value?.let { node.set<ObjectNode>(VALUE, ScheduledRolloutSteps.setNode(it.set)) }
    })

  companion object {
    const val PERCENTAGE = "percentage"
    const val VALUE = "value"

    fun fromJson(json: String): StepChange {
      val node = ScheduledRolloutSteps.mapper.readTree(json)
      return StepChange(
        node.get(PERCENTAGE)?.takeIf { it.isObject }?.let { SetTo(it.get("set")?.takeIf { v -> v.isNumber }?.asInt()) },
        node.get(VALUE)?.takeIf { it.isObject }?.let { SetTo(ScheduledRolloutSteps.fromNode(it.get("set"))) }
      )
    }
  }
}

/** A change to one target of a feature value. [strategyRef] is null for the default value. */
data class TargetChange(
  val targetId: UUID, val type: ScheduledRolloutTargetType, val strategyRef: String?, val change: StepChange
)

/** One field of one target, before and after. */
data class FieldChange(
  val targetId: UUID, val type: ScheduledRolloutTargetType, val field: String, val before: Any?, val after: Any?
) {
  /** what was changed, as it is recorded */
  val kind: String
    get() = when (type) {
      ScheduledRolloutTargetType.FV_DEFAULT -> "DEFAULT_VALUE"
      ScheduledRolloutTargetType.FV_INLINE -> "STRATEGY_FIELD"
      ScheduledRolloutTargetType.FV_APP_LINK, ScheduledRolloutTargetType.FV_PORTFOLIO_LINK -> "LINK_FIELD"
      ScheduledRolloutTargetType.FG_VALUE -> "GROUP_FEATURE_VALUE"
    }
}

/** A feature value, and what it serves in the feature groups it is in: everything a step can change */
class RolloutFeatureValue(val featureValue: FeatureValue, val groupValues: Map<UUID, Any?>)

/**
 * A feature value with steps applied.
 *
 * @param changes the fields that are now different
 * @param missing the targets that aren't there to change: their strategy is gone, or the feature isn't in the group
 */
class StepsApplied(
  val featureValue: FeatureValue, val groupValues: Map<UUID, Any?>, val changes: List<FieldChange>, val missing: Set<UUID>
)

/**
 * Applies a scheduled rollout's steps to a feature value. It is always given the value as it is now, and changes only
 * the fields the steps name, so whatever else a person has changed is kept.
 */
object ScheduledRolloutSteps {
  /** decimals are read as they were written, so a number isn't changed by being stored */
  internal val mapper: ObjectMapper = ObjectMapper()
    .enable(com.fasterxml.jackson.databind.DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)

  /** several steps for the same targets, in order, as one change to each */
  fun merge(steps: List<TargetChange>): List<TargetChange> =
    steps.groupBy { it.targetId }.values.map { changes ->
      changes.reduce { first, later -> first.copy(change = first.change.then(later.change)) }
    }

  /** neither [current] nor what it holds is changed */
  fun apply(current: RolloutFeatureValue, type: FeatureValueType, steps: List<TargetChange>): StepsApplied {
    val changes = mutableListOf<FieldChange>()
    val missing = mutableSetOf<UUID>()
    val fv = copyOf(current.featureValue)
    val groups = current.groupValues.toMutableMap()

    fun percentage(step: TargetChange, before: Int?, set: (Int?) -> Unit) {
      step.change.percentage?.let {
        if (it.set != before) {
          set(it.set)
          changes.add(FieldChange(step.targetId, step.type, StepChange.PERCENTAGE, before, it.set))
        }
      }
    }

    fun value(step: TargetChange, before: Any?, set: (Any?) -> Unit) {
      step.change.value?.let {
        if (!sameValue(it.set, before, type)) {
          set(it.set)
          changes.add(FieldChange(step.targetId, step.type, StepChange.VALUE, typed(before, type), typed(it.set, type)))
        }
      }
    }

    merge(steps).forEach { step ->
      when (step.type) {
        ScheduledRolloutTargetType.FV_DEFAULT -> value(step, currentValue(fv, type)) { setValue(fv, it, type) }

        ScheduledRolloutTargetType.FV_INLINE -> {
          val strategy = inline(fv, step.strategyRef)
          if (strategy == null) missing.add(step.targetId) else {
            percentage(step, strategy.percentage) { strategy.percentage(it) }
            value(step, strategy.value) { strategy.value(typed(it, type)) }
          }
        }

        ScheduledRolloutTargetType.FV_APP_LINK, ScheduledRolloutTargetType.FV_PORTFOLIO_LINK -> {
          val links = if (step.type == ScheduledRolloutTargetType.FV_APP_LINK) fv.rolloutStrategyInstances
            else fv.portfolioStrategyInstances
          val link = links?.find { it.strategyId?.toString() == step.strategyRef }
          if (link == null) missing.add(step.targetId) else {
            percentage(step, link.percentageOverride) { link.percentageOverride(it) }
            value(step, link.value) { link.value(typed(it, type)) }
          }
        }

        ScheduledRolloutTargetType.FG_VALUE -> {
          val group = groups.keys.find { it.toString() == step.strategyRef }
          if (group == null) missing.add(step.targetId) else {
            value(step, groups[group]) { groups[group] = typed(it, type) }
          }
        }
      }
    }

    return StepsApplied(fv, groups, changes, missing)
  }

  /** what a target's field is now, or null if the target isn't there */
  fun currentField(
    current: RolloutFeatureValue, type: FeatureValueType, target: ScheduledRolloutTargetType, ref: String?, field: String
  ): SetTo<Any>? {
    val fv = current.featureValue
    return when (target) {
      ScheduledRolloutTargetType.FV_DEFAULT -> SetTo(currentValue(fv, type))
      ScheduledRolloutTargetType.FV_INLINE -> inline(fv, ref)
        ?.let { SetTo(if (field == StepChange.PERCENTAGE) it.percentage else typed(it.value, type)) }
      ScheduledRolloutTargetType.FV_APP_LINK, ScheduledRolloutTargetType.FV_PORTFOLIO_LINK ->
        (if (target == ScheduledRolloutTargetType.FV_APP_LINK) fv.rolloutStrategyInstances else fv.portfolioStrategyInstances)
          ?.find { it.strategyId?.toString() == ref }
          ?.let { SetTo(if (field == StepChange.PERCENTAGE) it.percentageOverride else typed(it.value, type)) }
      ScheduledRolloutTargetType.FG_VALUE -> current.groupValues.keys.find { it.toString() == ref }
        ?.let { SetTo(typed(current.groupValues[it], type)) }
    }
  }

  /** no [ref] is no strategy, even if there is one that was never given an id */
  private fun inline(fv: FeatureValue, ref: String?): RolloutStrategy? =
    if (ref == null) null else fv.rolloutStrategies?.find { it.id == ref }

  /** the inline strategies that are only a percentage share out everyone, so together they can't be more than everyone */
  fun percentagesOver100(fv: FeatureValue): Boolean =
    (fv.rolloutStrategies ?: listOf()).filter { it.attributes.isNullOrEmpty() }
      .sumOf { (it.percentage ?: 0).toLong() } > EVERYONE

  const val EVERYONE = 1000000

  // the parts a step can change are copied, as they are changed in place
  private fun copyOf(fv: FeatureValue): FeatureValue =
    fv.copy()
      .rolloutStrategies(fv.rolloutStrategies?.map { it.copy() }?.toMutableList())
      .rolloutStrategyInstances(fv.rolloutStrategyInstances?.map { it.copy() }?.toMutableList())
      .portfolioStrategyInstances(fv.portfolioStrategyInstances?.map { it.copy() }?.toMutableList())

  private fun currentValue(fv: FeatureValue, type: FeatureValueType): Any? = typed(
    fv.value ?: when (type) {
      FeatureValueType.BOOLEAN -> fv.valueBoolean
      FeatureValueType.NUMBER -> fv.valueNumber
      FeatureValueType.STRING -> fv.valueString
      FeatureValueType.JSON -> fv.valueJson
    }, type)

  // the older field for each type is cleared: it is used where value is null, so a null would otherwise be ignored
  private fun setValue(fv: FeatureValue, value: Any?, type: FeatureValueType) {
    fv.value(typed(value, type)).valueBoolean(null).valueNumber(null).valueString(null).valueJson(null)
  }

  /** a value is stored as text in some places, and typed in others */
  fun typed(value: Any?, type: FeatureValueType): Any? = when (type) {
    FeatureValueType.BOOLEAN -> value?.toString() == "true"
    FeatureValueType.NUMBER -> value?.let { it.toString().toBigDecimalOrNull() ?: it }
    FeatureValueType.STRING, FeatureValueType.JSON -> value?.toString()
  }

  fun sameValue(a: Any?, b: Any?, type: FeatureValueType): Boolean = comparable(typed(a, type)) == comparable(typed(b, type))

  private fun comparable(value: Any?): Any? = if (value is BigDecimal) value.stripTrailingZeros() else value

  /** whether a feature of this type can have this value: only a boolean always has one */
  fun suits(value: Any?, type: FeatureValueType): Boolean = when (type) {
    FeatureValueType.BOOLEAN -> value is Boolean || value == "true" || value == "false"
    FeatureValueType.NUMBER -> value == null || value is Number || (value as? String)?.toBigDecimalOrNull() != null
    FeatureValueType.STRING -> value == null || value is String
    FeatureValueType.JSON -> value == null || (value is String && isJson(value))
  }

  private fun isJson(value: String): Boolean = try {
    !mapper.reader().with(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
      .readTree(value).isMissingNode
  } catch (e: com.fasterxml.jackson.core.JsonProcessingException) {
    false
  }

  /** the JSON a change record keeps a value in: null is kept, as an object with a null set */
  fun setJson(value: Any?): String = mapper.writeValueAsString(setNode(value))

  fun fromSetJson(json: String?): Any? = json?.let { fromNode(mapper.readTree(it).get("set")) }

  internal fun setNode(value: Any?): ObjectNode =
    JsonNodeFactory.instance.objectNode().also { it.set<JsonNode>("set", mapper.valueToTree(value)) }

  internal fun fromNode(node: JsonNode?): Any? = when {
    node == null || node.isNull -> null
    node.isBoolean -> node.booleanValue()
    node.isInt -> node.intValue()
    node.isNumber -> node.decimalValue()
    node.isTextual -> node.textValue()
    else -> node.toString()
  }
}
