package io.featurehub.strategies.matchers


import io.featurehub.mr.model.RolloutStrategyAttributeConditional
import io.featurehub.sse.model.FeatureRolloutStrategyAttribute
import spock.lang.Specification
import spock.lang.Unroll

class NumberArrayMatcherSpec extends Specification {
  NumberArrayMatcher matcher

  def setup() {
    matcher = new NumberArrayMatcher()
  }

  @Unroll
  def 'number array matcher works as expected'() {
    given: 'i create a rollout strategy'
      def rsi = new FeatureRolloutStrategyAttribute().conditional(conditional).values(val)
    when:
      def theResult = matcher.match(suppliedValue.toString(), rsi)
    then:
      theResult == result
    where:
      suppliedValue | conditional                                        | val          || result
      5             | RolloutStrategyAttributeConditional.EQUALS         | [10, 5]      || true
      5             | RolloutStrategyAttributeConditional.EQUALS         | [5]          || true
      5             | RolloutStrategyAttributeConditional.EQUALS         | [4]          || false
      5             | RolloutStrategyAttributeConditional.EQUALS         | [4, 7]       || false
      5             | RolloutStrategyAttributeConditional.INCLUDES       | [4, 7]       || false
      5             | RolloutStrategyAttributeConditional.NOT_EQUALS     | [23, 100923] || true
      5             | RolloutStrategyAttributeConditional.EXCLUDES       | [23, 100923] || false
      5             | RolloutStrategyAttributeConditional.NOT_EQUALS     | [5]          || false
      5             | RolloutStrategyAttributeConditional.GREATER        | [2, 4]       || true
      5             | RolloutStrategyAttributeConditional.GREATER_EQUALS | [2, 5]       || true
      5             | RolloutStrategyAttributeConditional.LESS_EQUALS    | [2, 5]       || true
      5             | RolloutStrategyAttributeConditional.LESS           | [7, 6]       || true

      5             | RolloutStrategyAttributeConditional.GREATER        | [7, 10]      || false
      5             | RolloutStrategyAttributeConditional.GREATER_EQUALS | [6, 7]       || false
      5             | RolloutStrategyAttributeConditional.LESS_EQUALS    | [2, 3]       || false
      5             | RolloutStrategyAttributeConditional.LESS           | [1, -1]      || false
  }

  @Unroll
  def 'numbers are compared as doubles, and are never strings: #supplied #conditional #val'() {
    given:
      def rsi = new FeatureRolloutStrategyAttribute().conditional(conditional).values(val)
    expect:
      matcher.match(supplied, rsi) == result
    where:
      supplied | conditional                                    | val            || result
      '2.50'   | RolloutStrategyAttributeConditional.EQUALS     | [2.5]          || true  // Groovy's 2.5 is a BigDecimal
      '2.5'    | RolloutStrategyAttributeConditional.EQUALS     | ['2.50']       || true
      '1.0'    | RolloutStrategyAttributeConditional.EQUALS     | [1]            || true
      '0.1'    | RolloutStrategyAttributeConditional.EQUALS     | [0.1d]         || true  // a Double, as Jackson decodes it
      '0.3'    | RolloutStrategyAttributeConditional.EQUALS     | [0.1d + 0.2d]  || false
      '2.5'    | RolloutStrategyAttributeConditional.GREATER    | [2.49]         || true
      '2.5'    | RolloutStrategyAttributeConditional.NOT_EQUALS | [2.50, 7]      || false
      '7'      | RolloutStrategyAttributeConditional.NOT_EQUALS | []             || true
      '7'      | RolloutStrategyAttributeConditional.NOT_EQUALS | ['kwong']      || true  // not a number: ignored
      // strict numbers: a supplied value that is not one never matches
      '12abc'  | RolloutStrategyAttributeConditional.EQUALS     | [12]           || false
      '1e3'    | RolloutStrategyAttributeConditional.EQUALS     | [1000]         || false
      ' 3'     | RolloutStrategyAttributeConditional.NOT_EQUALS | [4]            || false
      'kwong'  | RolloutStrategyAttributeConditional.NOT_EQUALS | [4]            || false
      // the string conditionals never match a number (#792: REGEX had the pattern and the value swapped)
      '10'     | RolloutStrategyAttributeConditional.INCLUDES   | [1]            || false
      '10'     | RolloutStrategyAttributeConditional.EXCLUDES   | [7]            || false
      '10'     | RolloutStrategyAttributeConditional.STARTS_WITH | [1]           || false
      '10'     | RolloutStrategyAttributeConditional.ENDS_WITH  | [0]            || false
      '10'     | RolloutStrategyAttributeConditional.REGEX      | ['^1']         || false
      '1'      | RolloutStrategyAttributeConditional.REGEX      | ['10']         || false
  }
}
