package io.featurehub.db.scheduledrollout

import io.featurehub.db.services.RolloutFeatureValue
import io.featurehub.db.services.ScheduledRolloutSteps
import io.featurehub.db.services.SetTo
import io.featurehub.db.services.StepChange
import io.featurehub.db.services.TargetChange
import io.featurehub.mr.model.FeatureValue
import io.featurehub.mr.model.FeatureValueType
import io.featurehub.mr.model.RolloutStrategy
import io.featurehub.mr.model.RolloutStrategyAttribute
import io.featurehub.mr.model.RolloutStrategyInstance
import io.featurehub.mr.model.ScheduledRolloutTargetType
import spock.lang.Specification
import spock.lang.Unroll

import static io.featurehub.mr.model.ScheduledRolloutTargetType.*

class ScheduledRolloutStepsSpec extends Specification {
  static final UUID APP = UUID.randomUUID()
  static final UUID PORTFOLIO = UUID.randomUUID()
  static final UUID GROUP = UUID.randomUUID()

  static FeatureValue value() {
    new FeatureValue().key("kwong").version(4).locked(false).value("tofu").valueString("tofu")
      .rolloutStrategies([
        new RolloutStrategy().id("ling").name("lingling").percentage(100000).value("char-siu")
          .attributes([new RolloutStrategyAttribute().id("isan").fieldName("isaan")]),
        new RolloutStrategy().id("orm").name("ormkorn").percentage(200000).value("uni")])
      .rolloutStrategyInstances([new RolloutStrategyInstance().strategyId(APP).value("chago").percentageOverride(300000)])
      .portfolioStrategyInstances([new RolloutStrategyInstance().strategyId(PORTFOLIO).value("fiona")])
  }

  static RolloutFeatureValue current() { new RolloutFeatureValue(value(), [(GROUP): "juad"]) }

  static TargetChange change(ScheduledRolloutTargetType type, String ref, StepChange change, UUID id = UUID.randomUUID()) {
    new TargetChange(id, type, ref, change)
  }

  static StepChange percentage(Integer p) { new StepChange(new SetTo(p), null) }
  static StepChange toValue(Object v) { new StepChange(null, new SetTo(v)) }

  static List served(def applied) {
    def fv = applied.featureValue
    [fv.value, fv.rolloutStrategies[0].percentage, fv.rolloutStrategies[0].value, fv.rolloutStrategies[1].percentage,
     fv.rolloutStrategies[1].value, fv.rolloutStrategyInstances[0].percentageOverride, fv.rolloutStrategyInstances[0].value,
     fv.portfolioStrategyInstances[0].percentageOverride, fv.portfolioStrategyInstances[0].value, applied.groupValues[GROUP]]
  }

  @Unroll
  def "a step for #type changes only the #field it names"() {
    when:
      def before = current()
      def applied = ScheduledRolloutSteps.INSTANCE.apply(before, FeatureValueType.STRING, [change(type, ref, step)])
    then:
      served(applied) == expected
      applied.changes.size() == 1
      applied.changes[0].before == from
      applied.changes[0].after == to
      applied.missing.isEmpty()
    and: "the rest of the strategy, and what it was given, are as they were"
      applied.featureValue.rolloutStrategies[0].attributes == value().rolloutStrategies[0].attributes
      applied.featureValue.locked == false
      before.featureValue == value()
      before.groupValues == [(GROUP): "juad"]
    where:
      type              | ref                  | field        | step               || from       | to       | expected
      FV_DEFAULT        | null                 | "value"      | toValue("orm")     || "tofu"     | "orm"    | ["orm", 100000, "char-siu", 200000, "uni", 300000, "chago", null, "fiona", "juad"]
      FV_DEFAULT        | null                 | "value"      | toValue(null)      || "tofu"     | null     | [null, 100000, "char-siu", 200000, "uni", 300000, "chago", null, "fiona", "juad"]
      FV_INLINE         | "ling"               | "percentage" | percentage(500000) || 100000     | 500000   | ["tofu", 500000, "char-siu", 200000, "uni", 300000, "chago", null, "fiona", "juad"]
      FV_INLINE         | "orm"                | "value"      | toValue(null)      || "uni"      | null     | ["tofu", 100000, "char-siu", 200000, null, 300000, "chago", null, "fiona", "juad"]
      FV_APP_LINK       | APP.toString()       | "percentage" | percentage(null)   || 300000     | null     | ["tofu", 100000, "char-siu", 200000, "uni", null, "chago", null, "fiona", "juad"]
      FV_APP_LINK       | APP.toString()       | "value"      | toValue("orm")     || "chago"    | "orm"    | ["tofu", 100000, "char-siu", 200000, "uni", 300000, "orm", null, "fiona", "juad"]
      FV_PORTFOLIO_LINK | PORTFOLIO.toString() | "percentage" | percentage(5)      || null       | 5        | ["tofu", 100000, "char-siu", 200000, "uni", 300000, "chago", 5, "fiona", "juad"]
      FG_VALUE          | GROUP.toString()     | "value"      | toValue("orm")     || "juad"     | "orm"    | ["tofu", 100000, "char-siu", 200000, "uni", 300000, "chago", null, "fiona", "orm"]
  }

  def "a default value set to null isn't replaced by the older field for its type"() {
    when:
      def applied = ScheduledRolloutSteps.INSTANCE.apply(current(), FeatureValueType.STRING, [change(FV_DEFAULT, null, toValue(null))])
    then:
      applied.featureValue.value == null
      applied.featureValue.valueString == null
  }

  @Unroll
  def "a #type target that is gone is reported, and the others are still changed"() {
    given:
      def gone = change(type, ref, toValue("orm"))
    when:
      def applied = ScheduledRolloutSteps.INSTANCE.apply(current(), FeatureValueType.STRING, [gone, change(FV_DEFAULT, null, toValue("orm"))])
    then:
      applied.missing as Set == [gone.targetId] as Set
      applied.featureValue.value == "orm"
      applied.changes.size() == 1
    where:
      type              | ref
      FV_INLINE         | "none"
      FV_APP_LINK       | PORTFOLIO.toString()
      FV_PORTFOLIO_LINK | APP.toString()
      FG_VALUE          | APP.toString()
  }

  def "an inline strategy step that names no strategy doesn't change one that has no id"() {
    given:
      def before = current()
      before.featureValue.rolloutStrategies[0].id(null)
      def step = change(FV_INLINE, null, percentage(500000))
    when:
      def applied = ScheduledRolloutSteps.INSTANCE.apply(before, FeatureValueType.STRING, [step])
    then:
      applied.changes.isEmpty()
      applied.missing == [step.targetId] as Set
      ScheduledRolloutSteps.INSTANCE.currentField(before, FeatureValueType.STRING, FV_INLINE, null, "percentage") == null
  }

  def "applying the same step twice changes nothing the second time"() {
    given:
      def steps = [change(FV_INLINE, "ling", new StepChange(new SetTo(500000), new SetTo("orm"))), change(FG_VALUE, GROUP.toString(), toValue("orm"))]
      def first = ScheduledRolloutSteps.INSTANCE.apply(current(), FeatureValueType.STRING, steps)
    expect:
      first.changes.size() == 3
      ScheduledRolloutSteps.INSTANCE.apply(new RolloutFeatureValue(first.featureValue, first.groupValues), FeatureValueType.STRING, steps).changes.isEmpty()
  }

  def "steps are merged in order, a later one replacing only the fields it names"() {
    given:
      def ling = UUID.randomUUID()
      def orm = UUID.randomUUID()
    when:
      def merged = ScheduledRolloutSteps.INSTANCE.merge([
        change(FV_INLINE, "ling", new StepChange(new SetTo(1), new SetTo("tofu")), ling),
        change(FV_INLINE, "orm", percentage(7), orm),
        change(FV_INLINE, "ling", percentage(2), ling),
        change(FV_INLINE, "ling", toValue(null), ling)])
    then:
      merged*.targetId == [ling, orm]
      merged[0].change == new StepChange(new SetTo(2), new SetTo(null))
      merged[1].change == percentage(7)
  }

  @Unroll
  def "a step is stored as #json, which tells null from left alone"() {
    expect:
      step.toJson() == json
      StepChange.@Companion.fromJson(json) == step
    where:
      step                                          | json
      percentage(300000)                            | '{"percentage":{"set":300000}}'
      new StepChange(new SetTo(null), new SetTo("หลิงหลิง")) | '{"percentage":{"set":null},"value":{"set":"หลิงหลิง"}}'
      toValue(null)                                 | '{"value":{"set":null}}'
      toValue(true)                                 | '{"value":{"set":true}}'
      toValue(1.5)                                 | '{"value":{"set":1.5}}'
  }

  @Unroll
  def "#a and #b as #type: same #same"() {
    expect:
      ScheduledRolloutSteps.INSTANCE.sameValue(a, b, type) == same
    where:
      a      | b      | type                     || same
      null   | false  | FeatureValueType.BOOLEAN || true
      "true" | true   | FeatureValueType.BOOLEAN || true
      1.0    | "1"    | FeatureValueType.NUMBER  || true
      0      | null   | FeatureValueType.NUMBER  || false
      ""     | null   | FeatureValueType.STRING  || false
  }

  @Unroll
  def "#value suits a #type: #suits"() {
    expect:
      ScheduledRolloutSteps.INSTANCE.suits(value, type) == suits
    where:
      value    | type                     || suits
      null     | FeatureValueType.BOOLEAN || false
      true     | FeatureValueType.BOOLEAN || true
      "ling"   | FeatureValueType.BOOLEAN || false
      null     | FeatureValueType.NUMBER  || true
      1.5      | FeatureValueType.NUMBER  || true
      "orm"    | FeatureValueType.NUMBER  || false
      5        | FeatureValueType.STRING  || false
      '{"a":1}'| FeatureValueType.JSON    || true
      '{"a":'  | FeatureValueType.JSON    || false
      ''       | FeatureValueType.JSON    || false
      null     | FeatureValueType.JSON    || true
  }

  def "only strategies that are just a percentage share out everyone"() {
    given:
      def fv = value()
    expect: "ling has a rule"
      fv.rolloutStrategies[0].percentage(900000)
      !ScheduledRolloutSteps.INSTANCE.percentagesOver100(fv)
      fv.rolloutStrategies[0].attributes([])
      ScheduledRolloutSteps.INSTANCE.percentagesOver100(fv)
  }
}
