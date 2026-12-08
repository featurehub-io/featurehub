package io.featurehub.strategies.matchers


import io.featurehub.mr.model.RolloutStrategyAttributeConditional
import io.featurehub.sse.model.FeatureRolloutStrategyAttribute
import spock.lang.Specification
import spock.lang.Unroll

class SemanticVersionArrayMatcherSpec extends Specification {
  SemanticVersionArrayMatcher matcher

  def setup() {
    matcher = new SemanticVersionArrayMatcher()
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
      suppliedValue | conditional                                        | val                || result
      '2.0.3'       | RolloutStrategyAttributeConditional.EQUALS         | ['2.0.3']          || true
      '2.0.3'       | RolloutStrategyAttributeConditional.EQUALS         | ['2.0.1']          || false
      '2.0.3'       | RolloutStrategyAttributeConditional.EQUALS         | ['2.0.1', '2.0.3'] || true
      '2.0.3'       | RolloutStrategyAttributeConditional.NOT_EQUALS     | ['2.0.3']          || false
      '2.0.3'       | RolloutStrategyAttributeConditional.NOT_EQUALS     | ['2.0.1']          || true
      '2.1'         | RolloutStrategyAttributeConditional.GREATER        | ['2.0']            || true
      '7.1.6'       | RolloutStrategyAttributeConditional.GREATER        | ['7.0']            || true
      '7.1.6'       | RolloutStrategyAttributeConditional.GREATER_EQUALS | ['7.1.0']          || true
      '7.1.6'       | RolloutStrategyAttributeConditional.GREATER        | ['8.1.0']          || false
      '7.1.6'       | RolloutStrategyAttributeConditional.LESS           | ['8.1.0']          || true
      '7.1.6'       | RolloutStrategyAttributeConditional.LESS           | ['7.1.7']          || true
      '7.1.6'       | RolloutStrategyAttributeConditional.LESS           | ['3.1.7']          || false
      '7.1.6'       | RolloutStrategyAttributeConditional.LESS_EQUALS    | ['7.1.6']          || true
      '7.1.6'       | RolloutStrategyAttributeConditional.LESS_EQUALS    | ['6.1.6']          || false
  }

  @Unroll
  def 'versions are SemVer 2.0.0 and INCLUDES and EXCLUDES take ranges: #supplied #conditional #val'() {
    given:
      def rsi = new FeatureRolloutStrategyAttribute().conditional(conditional).values(val)
    expect:
      matcher.match(supplied, rsi) == result
    where:
      supplied        | conditional                                        | val                      || result
      // NOT_EQUALS is true only if no value is equal
      '2.0.3'         | RolloutStrategyAttributeConditional.NOT_EQUALS     | ['2.0.1', '2.0.3']       || false
      '2.0.4'         | RolloutStrategyAttributeConditional.NOT_EQUALS     | ['2.0.1', '2.0.3']       || true
      // precedence: pre-releases, numeric identifiers, build metadata, missing parts
      '1.2.3-beta'    | RolloutStrategyAttributeConditional.LESS           | ['1.2.3']                || true
      '1.2.3-beta.10' | RolloutStrategyAttributeConditional.GREATER        | ['1.2.3-beta.2']         || true
      '1.2.3-1'       | RolloutStrategyAttributeConditional.LESS           | ['1.2.3-alpha']          || true
      '1.2.3+kwong'   | RolloutStrategyAttributeConditional.EQUALS         | ['1.2.3+orm']            || true
      'v2'            | RolloutStrategyAttributeConditional.EQUALS         | ['2.0.0']                || true
      '1.10.0'        | RolloutStrategyAttributeConditional.GREATER        | ['1.9']                  || true
      // what is not a version never matches, NOT_EQUALS included; values that are not are ignored
      'ling'          | RolloutStrategyAttributeConditional.NOT_EQUALS     | ['1.2.3']                || false
      '1.2.3.4'       | RolloutStrategyAttributeConditional.NOT_EQUALS     | ['1.2.3']                || false
      '01.2.3'        | RolloutStrategyAttributeConditional.EQUALS         | ['1.2.3']                || false
      '1.2.3'         | RolloutStrategyAttributeConditional.NOT_EQUALS     | ['kwong']                || true
      '1.2.3'         | RolloutStrategyAttributeConditional.GREATER        | ['kwong']                || false
      // ranges
      '1.2.7'         | RolloutStrategyAttributeConditional.INCLUDES       | ['1.2']                  || true
      '1.2.0'         | RolloutStrategyAttributeConditional.EQUALS         | ['1.2']                  || true
      '1.2.7'         | RolloutStrategyAttributeConditional.EQUALS         | ['1.2']                  || false
      '1.9.0'         | RolloutStrategyAttributeConditional.INCLUDES       | ['^1.2.3']               || true
      '2.0.0'         | RolloutStrategyAttributeConditional.INCLUDES       | ['^1.2.3']               || false
      '0.2.9'         | RolloutStrategyAttributeConditional.INCLUDES       | ['^0.2.3']               || true
      '0.3.0'         | RolloutStrategyAttributeConditional.INCLUDES       | ['^0.2.3']               || false
      '1.2.9'         | RolloutStrategyAttributeConditional.INCLUDES       | ['~1.2.3']               || true
      '1.3.0'         | RolloutStrategyAttributeConditional.INCLUDES       | ['~1.2.3']               || false
      '2.3.4'         | RolloutStrategyAttributeConditional.INCLUDES       | ['1.2.3 - 2.3.4']        || true
      '2.3.5'         | RolloutStrategyAttributeConditional.INCLUDES       | ['1.2.3 - 2.3']          || true
      '3.0.0'         | RolloutStrategyAttributeConditional.INCLUDES       | ['<2 || >=3']            || true
      '2.5.0'         | RolloutStrategyAttributeConditional.INCLUDES       | ['>= 1.2.3 < 2.0.0']     || false
      '1.5.0'         | RolloutStrategyAttributeConditional.INCLUDES       | ['1.x', '3.x']           || true
      '1.5.0'         | RolloutStrategyAttributeConditional.EXCLUDES       | ['1.x', '3.x']           || false
      '2.5.0'         | RolloutStrategyAttributeConditional.EXCLUDES       | ['1.x', '3.x']           || true
      '2.5.0'         | RolloutStrategyAttributeConditional.EXCLUDES       | ['kwong']                || true
      // a pre-release is only in a range that names a pre-release of the same major.minor.patch
      '1.2.3-beta.1'  | RolloutStrategyAttributeConditional.INCLUDES       | ['^1.2.0']               || false
      '1.2.3-beta.10' | RolloutStrategyAttributeConditional.INCLUDES       | ['>=1.2.3-beta.2']       || true
      '2.0.0-rc.1'    | RolloutStrategyAttributeConditional.INCLUDES       | ['>=1.2.3-beta.2']       || false
      // and never the string conditionals
      '1.2.3'         | RolloutStrategyAttributeConditional.STARTS_WITH    | ['1']                    || false
      '1.2.3'         | RolloutStrategyAttributeConditional.REGEX          | ['1']                    || false
  }
  def "a very long pre-release from a client does not match, and does not blow the stack"() {
    given:
      def longVersion = '1.2.3-' + 'lingling.' * 4000 + 'orm'
    expect:
      SemanticVersion.parse(longVersion) == null
      !new SemanticVersionArrayMatcher().match(longVersion, new FeatureRolloutStrategyAttribute()
        .conditional(RolloutStrategyAttributeConditional.NOT_EQUALS).values(['1.2.3']))
  }

  def "a range is parsed once and reused"() {
    expect:
      SemanticVersionArrayMatcher.cachedRange('^1.2.3-kwong') != null
      SemanticVersionArrayMatcher.cachedRange('^1.2.3-kwong').is(SemanticVersionArrayMatcher.cachedRange('^1.2.3-kwong'))
      SemanticVersionArrayMatcher.cachedRange('chago') == null
      SemanticVersionArrayMatcher.cachedRange(null) == null
  }
}
