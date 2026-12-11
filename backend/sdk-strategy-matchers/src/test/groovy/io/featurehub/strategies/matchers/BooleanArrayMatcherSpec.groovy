package io.featurehub.strategies.matchers


import io.featurehub.mr.model.RolloutStrategyAttributeConditional
import io.featurehub.sse.model.FeatureRolloutStrategyAttribute
import spock.lang.Specification
import spock.lang.Unroll

class BooleanArrayMatcherSpec extends Specification {
  BooleanArrayMatcher matcher

  def setup() {
    matcher = new BooleanArrayMatcher()
  }

  @Unroll
  def "all the support variants work as expected"() {
    given: "I create a RolloutStrategyAttribute representing this"
      def rsa = new FeatureRolloutStrategyAttribute().values([val]).conditional(conditional)
    when:
      def theresult = matcher.match(suppliedValue, rsa)
    then:
      theresult == result
    where:
      suppliedValue | conditional                                        | val   || result
      "true"        | RolloutStrategyAttributeConditional.EQUALS         | true  || true
      "true"        | RolloutStrategyAttributeConditional.EQUALS         | false || false
      "false"       | RolloutStrategyAttributeConditional.EQUALS         | false || true
      "false"       | RolloutStrategyAttributeConditional.EQUALS         | true  || false
      "true"        | RolloutStrategyAttributeConditional.NOT_EQUALS     | true  || false
      "true"        | RolloutStrategyAttributeConditional.NOT_EQUALS     | false || true
      "false"       | RolloutStrategyAttributeConditional.NOT_EQUALS     | false || false
      "false"       | RolloutStrategyAttributeConditional.NOT_EQUALS     | true  || true
      "false"       | RolloutStrategyAttributeConditional.INCLUDES       | true  || false
      "false"       | RolloutStrategyAttributeConditional.EXCLUDES       | true  || false
      "false"       | RolloutStrategyAttributeConditional.REGEX          | true  || false
      "false"       | RolloutStrategyAttributeConditional.ENDS_WITH      | true  || false
      "false"       | RolloutStrategyAttributeConditional.STARTS_WITH    | true  || false
      "false"       | RolloutStrategyAttributeConditional.GREATER        | true  || false
      "false"       | RolloutStrategyAttributeConditional.GREATER_EQUALS | true  || false
      "false"       | RolloutStrategyAttributeConditional.LESS_EQUALS    | true  || false
      "false"       | RolloutStrategyAttributeConditional.LESS           | true  || false
      // to_bool: "true" / "false" in any case; anything else is not a boolean and never matches
      "TRUE"        | RolloutStrategyAttributeConditional.EQUALS         | true  || true
      "False"       | RolloutStrategyAttributeConditional.EQUALS         | false || true
      "kwong"       | RolloutStrategyAttributeConditional.EQUALS         | false || false
      "kwong"       | RolloutStrategyAttributeConditional.NOT_EQUALS     | true  || false
      "true"        | RolloutStrategyAttributeConditional.EQUALS         | "TRUE" || true
      "true"        | RolloutStrategyAttributeConditional.EQUALS         | "orm" || false
  }
}
