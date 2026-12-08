package io.featurehub.strategies.matchers


import io.featurehub.mr.model.RolloutStrategyAttributeConditional
import io.featurehub.sse.model.FeatureRolloutStrategyAttribute
import spock.lang.Specification
import spock.lang.Unroll

class StringArrayMatcherSpec extends Specification {
  StringArrayMatcher matcher

  def setup() {
    matcher = new StringArrayMatcher()
  }

  @Unroll
  def 'string array matcher works as expected'() {
    given: 'i create a rollout strategy'
      def rsi = new FeatureRolloutStrategyAttribute().conditional(conditional).values(val)
    when:
      def theResult = matcher.match(suppliedValue.toString(), rsi)
    then:
      theResult == result
    where:
        suppliedValue    | conditional                                        | val                          || result
        'Android'        | RolloutStrategyAttributeConditional.EQUALS         | ['Android']                  || true
        'Android'        | RolloutStrategyAttributeConditional.EQUALS         | ['android']                  || false
        'Android'        | RolloutStrategyAttributeConditional.NOT_EQUALS     | ['Android']                  || false
        'Windows'        | RolloutStrategyAttributeConditional.EXCLUDES     | ['Android', 'ios']                  || true
        'Android'        | RolloutStrategyAttributeConditional.NOT_EQUALS     | ['android']                  || true
        'ios'            | RolloutStrategyAttributeConditional.INCLUDES       | ['android', 'ios', 'chrome'] || true
        'linux'          | RolloutStrategyAttributeConditional.INCLUDES       | ['android', 'ios', 'chrome'] || false
        'ios'            | RolloutStrategyAttributeConditional.EXCLUDES       | ['android', 'ios', 'chrome'] || false // val does not contain "ios" == false, it does
        'linux'          | RolloutStrategyAttributeConditional.EXCLUDES       | ['android', 'ios', 'chrome'] || true // val does not contain "linux" == true, it doesn't
        'peaches'        | RolloutStrategyAttributeConditional.GREATER_EQUALS | ['peaches']                  || true
        'peaches'        | RolloutStrategyAttributeConditional.GREATER_EQUALS | ['zebras']                   || false
        'peaches'        | RolloutStrategyAttributeConditional.GREATER_EQUALS | ['cream', 'zebras']          || true
        'actapus (gold)' | RolloutStrategyAttributeConditional.LESS_EQUALS    | ['mammal']                   || true
        'actapus (gold)' | RolloutStrategyAttributeConditional.LESS           | ['mammal']                   || true
        'actapus (gold)' | RolloutStrategyAttributeConditional.LESS_EQUALS    | ['aardvark']                 || false
        '1'              | RolloutStrategyAttributeConditional.LESS_EQUALS    | ['a', 'b']                   || true
        'c'              | RolloutStrategyAttributeConditional.LESS_EQUALS    | ['a', 'b']                   || false
        'a'              | RolloutStrategyAttributeConditional.LESS_EQUALS    | ['a', 'b']                   || true
        'b'              | RolloutStrategyAttributeConditional.LESS_EQUALS    | ['a', 'b']                   || true
        'actapus (gold)' | RolloutStrategyAttributeConditional.LESS           | ['aardvark', 'aardshark']    || false
        'actapus (gold)' | RolloutStrategyAttributeConditional.REGEX          | ['(.*)gold(.*)']              | true
        'actapus (gold)' | RolloutStrategyAttributeConditional.REGEX          | ['(.*)purple(.*)']            | false
  }

  @Unroll
  def 'NOT_EQUALS and EXCLUDES are true only if no value matches, and REGEX searches: #supplied #conditional #val'() {
    given:
      def rsi = new FeatureRolloutStrategyAttribute().conditional(conditional).values(val)
    expect:
      matcher.match(supplied, rsi) == result
    where:
      supplied          | conditional                                    | val                 || result
      // #790: with several values NOT_EQUALS matched everyone
      'kwong'           | RolloutStrategyAttributeConditional.NOT_EQUALS | ['kwong', 'orm']    || false
      'orm'             | RolloutStrategyAttributeConditional.NOT_EQUALS | ['kwong', 'orm']    || false
      'ling'            | RolloutStrategyAttributeConditional.NOT_EQUALS | ['kwong', 'orm']    || true
      'ling'            | RolloutStrategyAttributeConditional.NOT_EQUALS | []                  || true
      'ling'            | RolloutStrategyAttributeConditional.EXCLUDES   | []                  || true
      'ormkorn'         | RolloutStrategyAttributeConditional.EXCLUDES   | ['orm', 'chago']    || false
      'หลิงหลิง'          | RolloutStrategyAttributeConditional.NOT_EQUALS | ['หลิงหลิง', '鄺玲玲'] || false
      // #792: REGEX is a search, the value is the pattern, and a bad pattern never matches
      'ling kwong'      | RolloutStrategyAttributeConditional.REGEX      | ['kwong']           || true
      'ling kwong'      | RolloutStrategyAttributeConditional.REGEX      | ['^kwong']          || false
      'ling kwong'      | RolloutStrategyAttributeConditional.REGEX      | ['^(ling|orm)\\b'] || true
      'kwong'           | RolloutStrategyAttributeConditional.REGEX      | ['ling kwong']      || false
      'kwong'           | RolloutStrategyAttributeConditional.REGEX      | ['(']               || false
      // values that are not strings are written as JavaScript writes them
      '1'               | RolloutStrategyAttributeConditional.EQUALS     | [1.0d]              || true
      'true'            | RolloutStrategyAttributeConditional.EQUALS     | [true]              || true
  }
}
