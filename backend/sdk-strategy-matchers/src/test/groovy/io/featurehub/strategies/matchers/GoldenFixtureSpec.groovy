package io.featurehub.strategies.matchers

import com.fasterxml.jackson.databind.ObjectMapper
import java.nio.charset.StandardCharsets
import io.featurehub.mr.model.RolloutStrategyAttributeConditional
import io.featurehub.mr.model.RolloutStrategyFieldType
import io.featurehub.sse.model.FeatureRolloutStrategyAttribute
import io.featurehub.strategies.percentage.Murmur3_32HashFunction
import io.featurehub.strategies.percentage.PercentageMumurCalculator
import spock.lang.Shared
import spock.lang.Specification

/**
 * The conformance suite of the rollout-strategies spec (featurehub-sdk-docs, specs/rollout-strategies.yaml):
 * every matcher case of the golden fixture. This copy MUST stay identical to
 * specs/fixtures/typescript_golden.json in featurehub-sdk-docs.
 *
 * Edge receives every context value as a string, so a supplied number or boolean is written as
 * JavaScript would write it; the attribute's values are decoded by Jackson, as Edge's cache does.
 */
class GoldenFixtureSpec extends Specification {
  @Shared Map fixture = new ObjectMapper().readValue(GoldenFixtureSpec.getResourceAsStream('/typescript_golden.json'), Map)
  @Shared List<Map> cases = fixture.matchers as List<Map>
  @Shared MatcherRegistry registry = new MatcherRegistry()

  def "the fixture has every matcher case"() {
    expect:
      cases.size() == 8833
  }

  def "every matcher case of #type gives the fixture's result"() {
    given:
      def failures = []
    when:
      cases.findAll { it.type == type }.each { c ->
        def attr = new FeatureRolloutStrategyAttribute()
          .fieldName('f')
          .type(RolloutStrategyFieldType.fromValue(c.type as String))
          .conditional(RolloutStrategyAttributeConditional.fromValue(c.conditional as String))
          .values(c.values as List)
        def expected = c.result == true
        def actual
        try {
          actual = registry.findMatcher(attr).match(JsValues.toString(c.supplied), attr)
        } catch (Exception e) {
          actual = "threw ${e.class.simpleName}"
        }
        if (actual != expected) {
          failures << "${c.conditional} ${c.values} supplied ${c.supplied}: expected ${c.result}, got ${actual}"
        }
      }
    then:
      failures.isEmpty() || { println("${type}: ${failures.size()} failures\n  " + failures.take(40).join('\n  ')); false }()
    where:
      type << ['STRING', 'NUMBER', 'SEMANTIC_VERSION', 'DATE', 'DATETIME', 'BOOLEAN', 'IP_ADDRESS']
  }

  def "murmur3 hashes every fixture key as the spec does"() {
    given:
      def murmur = new Murmur3_32HashFunction(0)
      List<Map> keys = fixture.murmur
    expect:
      keys.size() == 15
      // the fixture writes the hash unsigned
      keys.findAll { (murmur.hashString(it.key as String, StandardCharsets.UTF_8) & 0xFFFFFFFFL) != (it.hash as long) }*.key == []
  }

  def "every fixture key and feature value id lands in the fixture's percentage bucket"() {
    given:
      def calculator = new PercentageMumurCalculator()
      List<Map> buckets = fixture.percentage
    expect:
      buckets.size() == 400
      buckets.findAll { calculator.determineClientPercentage(it.key as String, it.id as String) != it.value }
        .collect { "${it.key}/${it.id}" } == []
  }
}
