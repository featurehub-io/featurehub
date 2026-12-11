package io.featurehub.edge.strategies

import com.fasterxml.jackson.databind.ObjectMapper
import io.featurehub.mr.model.RolloutStrategyAttributeConditional
import io.featurehub.mr.model.RolloutStrategyFieldType
import io.featurehub.sse.model.FeatureRolloutStrategy
import io.featurehub.sse.model.FeatureRolloutStrategyAttribute
import io.featurehub.strategies.matchers.JsValues
import io.featurehub.strategies.matchers.MatcherRegistry
import io.featurehub.strategies.percentage.PercentageMumurCalculator
import spock.lang.Shared
import spock.lang.Specification

/**
 * The golden fixture's strategy scenarios (rollout-strategies spec, golden_fixture.sections.apply) against
 * Edge's evaluation. This copy MUST stay identical to specs/fixtures/typescript_golden.json in
 * featurehub-sdk-docs, as sdk-strategy-matchers' does.
 *
 * Edge receives every context value as a string, so each is written as JavaScript would write it.
 */
class GoldenApplySpec extends Specification {
  // known_typescript_bugs: the fixture records TypeScript's result, which implementations must not reproduce
  static final Set<String> TYPESCRIPT_BUGS = ['empty strategy first'] as Set

  @Shared List<Map> cases = new ObjectMapper()
    .readValue(GoldenApplySpec.getResourceAsStream('/typescript_golden.json'), Map).apply as List<Map>

  def "the fixture has every scenario"() {
    expect:
      cases.size() == 465
  }

  def "an empty strategy never matches and does not take a share of the percentage"() {
    given:
      def apply = new ApplyFeature(new PercentageMumurCalculator(), new MatcherRegistry())
      def cac = new ClientContext(false)
      cac.attributes.put(ClientContext.USERKEY, ['ling'])
    when:
      def applied = apply.applyFeature([
        new FeatureRolloutStrategy().id('empty').value('never').attributes([]),
        new FeatureRolloutStrategy().id('all').percentage(1000000).value('everyone').attributes([])
      ], 'key', 'fv-empty', cac)
    then:
      applied.matched
      applied.strategyId == 'all'
  }

  def "every apply scenario gives the fixture's result"() {
    given:
      def apply = new ApplyFeature(new PercentageMumurCalculator(), new MatcherRegistry())
      def failures = [:].withDefault { 0 }
      def examples = [:]
    when:
      cases.findAll { !TYPESCRIPT_BUGS.contains(it.name) }.each { c ->
        def cac = new ClientContext(false)
        (c.context as Map).each { k, v ->
          cac.attributes.put(k as String, (v instanceof List ? v : [v]).findAll { it != null }.collect { JsValues.toString(it) })
        }
        def strategies = (c.strategies as List<Map>).collect { s ->
          new FeatureRolloutStrategy().id(s.id as String).percentage(s.percentage as Integer)
            .percentageAttributes(s.percentageAttributes as List).value(s.value)
            .attributes((s.attributes as List<Map> ?: []).collect { a ->
              new FeatureRolloutStrategyAttribute().fieldName(a.fieldName as String)
                .type(RolloutStrategyFieldType.fromValue(a.type as String))
                .conditional(RolloutStrategyAttributeConditional.fromValue(a.conditional as String))
                .values(a.values as List)
            })
        }
        def applied = apply.applyFeature(strategies, 'key', c.featureValueId as String, cac)
        if (applied.matched != c.matched || (c.matched && (applied.strategyId != c.strategyId))) {
          failures[c.name] = failures[c.name] + 1
          examples[c.name] = "${c.context} -> ${applied.matched}/${applied.strategyId}, expected ${c.matched}/${c.strategyId}"
        }
      }
    then:
      failures.isEmpty() || { println(failures); println(examples.values().join('\n')); false }()
  }
}
