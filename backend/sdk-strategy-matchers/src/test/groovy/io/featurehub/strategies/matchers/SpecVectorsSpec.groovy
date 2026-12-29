package io.featurehub.strategies.matchers

import com.fasterxml.jackson.databind.ObjectMapper
import io.featurehub.mr.model.RolloutStrategyAttributeConditional
import io.featurehub.mr.model.RolloutStrategyFieldType
import io.featurehub.sse.model.FeatureRolloutStrategyAttribute
import spock.lang.Shared
import spock.lang.Specification

import java.time.Instant

/**
 * The vectors of the rollout-strategies spec (featurehub-sdk-docs, specs/rollout-strategies.yaml, matchers) that its
 * golden fixture doesn't cover. spec_vectors.json is copied from the YAML: update it when the spec changes.
 */
class SpecVectorsSpec extends Specification {
  /**
   * matchers.regex lets an SDK whose characters aren't UTF-16 units differ in these, if it documents it. Java's engine
   * reads a surrogate pair as one character, so Edge does.
   */
  static final Map<String, Boolean> CODE_POINT_PATTERNS = ['^.$': true, '^..$': false, '^[🍍]$': true]

  @Shared Map vectors = new ObjectMapper().readValue(SpecVectorsSpec.getResourceAsStream('/spec_vectors.json'), Map)
  @Shared MatcherRegistry registry = new MatcherRegistry()

  private boolean match(String type, String conditional, List values, Object supplied) {
    def attr = new FeatureRolloutStrategyAttribute()
      .fieldName('f')
      .type(RolloutStrategyFieldType.fromValue(type))
      .conditional(RolloutStrategyAttributeConditional.fromValue(conditional))
      .values(values)
    // as ApplyFeature: an element that doesn't convert is dropped, and never matches
    def matcher = registry.findMatcher(attr)
    def text = JsValues.toString(supplied)
    return matcher.converts(text) && matcher.match(text, attr)
  }

  def "regex_vectors: #vector.pattern on #vector.supplied is #vector.result"() {
    given:
      def expected = vector.supplied == '🍍' ? CODE_POINT_PATTERNS[vector.pattern as String] : vector.result
    expect:
      match('STRING', 'REGEX', [vector.pattern], vector.supplied) == expected
    where:
      vector << vectors.regex_vectors
  }

  def "unicode_vectors: #vector"() {
    expect:
      match('STRING', vector.conditional, vector.values, vector.supplied) == vector.result
    where:
      vector << vectors.unicode_vectors
  }

  def "mixed_regex_vectors, in both orders: #vector"() {
    expect:
      match('STRING', 'REGEX', vector.values, vector.supplied) == vector.result
      match('STRING', 'REGEX', vector.values.reverse(), vector.supplied) == vector.result
    where:
      vector << vectors.mixed_regex_vectors
  }

  def "mixed_ip_vectors, as listed: #vector"() {
    expect:
      match('IP_ADDRESS', vector.conditional, vector.values, vector.supplied) == vector.result
    where:
      vector << vectors.mixed_ip_vectors
  }

  def "mixed_ip_vectors, reversed: #vector"() {
    expect:
      match('IP_ADDRESS', vector.conditional, vector.values.reverse(), vector.supplied) == vector.result
    where:
      vector << vectors.mixed_ip_vectors
  }

  def "an invalid block makes NOT_EQUALS and EXCLUDES not match, when a valid one contains the address too"() {
    expect:
      ['NOT_EQUALS', 'EXCLUDES'].every { conditional ->
        [['2001:db8::/32', '10.0.0.0/8'], ['10.0.0.0/8', '2001:db8::/32']].every {
          !match('IP_ADDRESS', conditional, it, '10.1.1.1')
        }
      }
  }

  def "invalid_date_vectors: #value is not a date-time, so nothing matches it"() {
    expect:
      SuppliedDateTime.parse(value) == null
      ['DATE', 'DATETIME'].every { type ->
        ['EQUALS', 'NOT_EQUALS', 'EXCLUDES', 'GREATER'].every { !match(type, it, ['2020-01-01'], value) }
      }
    where:
      value << vectors.invalid_date_vectors.not_date_times
  }

  def "invalid_date_vectors: #value is a date-time"() {
    expect:
      SuppliedDateTime.parse(value) != null
      ['DATE', 'DATETIME'].every { match(it, 'NOT_EQUALS', ['2001-01-01'], value) }
    where:
      value << vectors.invalid_date_vectors.date_times
  }

  def "an offset is applied in the right direction, up to 23:59: #value"() {
    expect:
      SuppliedDateTime.parse(value) == Instant.parse(instant)
    where:
      value                       || instant
      '2021-05-05T10:00:00+23:59' || '2021-05-04T10:01:00Z'
      '2021-05-05T10:00:00-23:59' || '2021-05-06T09:59:00Z'
      '2021-05-05T10:00:00+1830'  || '2021-05-04T15:30:00Z'
      '2021-05-05T10:00:00+07:00' || '2021-05-05T03:00:00Z'
      '2021-05-05T10:00:00-00:00' || '2021-05-05T10:00:00Z'
  }

  def "utc_vectors, whatever the server's time zone: #vector"() {
    given:
      def zone = TimeZone.getDefault()
      TimeZone.setDefault(TimeZone.getTimeZone('Asia/Bangkok'))
    when:
      def result = match(vector.type, vector.conditional, vector.values, vector.supplied)
    then:
      result == vector.result
    cleanup:
      TimeZone.setDefault(zone)
    where:
      vector << vectors.utc_vectors
  }
}
