package io.featurehub.edge.strategies

import io.featurehub.mr.model.RolloutStrategyAttributeConditional
import io.featurehub.mr.model.RolloutStrategyFieldType
import io.featurehub.sse.model.FeatureRolloutStrategy
import io.featurehub.sse.model.FeatureRolloutStrategyAttribute
import io.featurehub.strategies.matchers.MatcherRegistry
import io.featurehub.strategies.percentage.PercentageCalculator
import spock.lang.Specification
import spock.lang.Unroll

import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class ApplyFeatureSpec extends Specification {
  ApplyFeature applyFeature
  PercentageCalculator percentageCalculator
  Integer pc

  def setup() {
    // mocking doesn't work for "where" clauses
    pc = 21
    percentageCalculator =  {String u, String id -> pc } as PercentageCalculator
//    percentageCalculator = new PC()
    applyFeature = new ApplyFeature(percentageCalculator, new MatcherRegistry())
  }

  @Unroll
  def "if the user's percent is calculated x% and we have a rollout strategy at 20%"() {
    given: "we have rollout strategies set"
      def rollout = [
        new FeatureRolloutStrategy()
          .id("1234")
          .percentage(underPercent)
          .value("blue")
      ]
    and:
      def cac = new ClientContext(false)
      cac.attributes.put(ClientContext.USERKEY, ['mary@mary.com'])
    when: "i ask for the percentage"
      def val = applyFeature.applyFeature(rollout, "key", UUID.randomUUID().toString(), cac)
    then:
      val.matched == matched
      val.value == expected
    where:
      underPercent || expected | matched
      22      || "blue"     | true
      75      || "blue"     | true
      15      || null   | false
      20      || null   | false
  }

  @Unroll
  def "if the user's percent is calculated x% and we have no rollout strategies"() {
    given: "we have rollout strategies set"
      def rollout = new ArrayList<FeatureRolloutStrategy>()
    and:
      def cac = new ClientContext(false)
      cac.attributes.put(ClientContext.USERKEY, ['mary@mary.com'])
    when: "i ask for the percentage"
      def val = applyFeature.applyFeature(rollout, "key", UUID.randomUUID().toString(), cac)
    then:
      val.matched == matched
      val.value == expected
    where:
      percent || expected | matched
      22      || null     | false
      15      || null     | false
      20      || null     | false
  }

  @Unroll
  def "We have rollout strategies but no user key"() {
    given: "we have rollout strategies set"
      def rollout = [
        new FeatureRolloutStrategy()
          .percentage(20)
          .value("blue")
      ]
    and:
      def cac = new ClientContext(false)
    when: "i ask for the percentage"
      def val = applyFeature.applyFeature(rollout, "key", UUID.randomUUID().toString(), cac)
    then:
      val.matched == matched
      val.value == expected
    where:
      percent || expected | matched
      22      || null     | false
      15      || null     | false
      20      || null     | false
  }

  def "a null ClientAttributeConnection generates the default value"() {
    given: "we have rollout strategies set"
      def rollout = [
        new FeatureRolloutStrategy()
          .percentage(20)
          .value("blue")
      ]
    and:
      def cac = new ClientContext(false)
    and:
      pc = null
    when: "i ask for the percentage"
      def val = applyFeature.applyFeature(rollout, "key", UUID.randomUUID().toString(), cac)
    then:
      !val.matched
  }

  @Unroll
  def 'array matcher works as expected'() {
    given:
      def rollout = [
        new FeatureRolloutStrategy().value("sausage")
          .id("1234")
          .percentage(0)
          .attributes([
            new FeatureRolloutStrategyAttribute()
              .fieldName("warehouseId")
              .conditional(conditional)
              .values(val)
              .type(RolloutStrategyFieldType.STRING)
          ])
      ]
    and:
      def calc = Mock(PercentageCalculator)
      def matcherRepo = new MatcherRegistry()
      def applier = new ApplyFeature(calc, matcherRepo)
    and:
      def cac = new ClientContext(true)
      cac.attributes[ClientContext.SESSIONKEY] = ['poorple']
      List<String> values = (suppliedValues instanceof String) ? [suppliedValues.toString()] : suppliedValues.toList()
      cac.attributes['warehouseId'] = values
    when:
      def theResult = applier.applyFeature(rollout, 'feature', 'id', cac)
    then:
      theResult.matched == result
    where:
      suppliedValues     | conditional                                        | val                          || result
      'Android'          | RolloutStrategyAttributeConditional.EQUALS         | ['Android']                  || true
      'Android'          | RolloutStrategyAttributeConditional.EQUALS         | ['android']                  || false
      'Android'          | RolloutStrategyAttributeConditional.NOT_EQUALS     | ['Android']                  || false
      'Android'          | RolloutStrategyAttributeConditional.NOT_EQUALS     | ['android']                  || true
      'ios'              | RolloutStrategyAttributeConditional.INCLUDES       | ['android', 'ios', 'chrome'] || true
      'linux'            | RolloutStrategyAttributeConditional.INCLUDES       | ['android', 'ios', 'chrome'] || false
      'ios'              | RolloutStrategyAttributeConditional.EXCLUDES       | ['android', 'ios', 'chrome'] || false
      'linux'            | RolloutStrategyAttributeConditional.EXCLUDES       | ['android', 'ios', 'chrome'] || true
      'peaches'          | RolloutStrategyAttributeConditional.GREATER_EQUALS | ['peaches']                  || true
      'peaches'          | RolloutStrategyAttributeConditional.GREATER_EQUALS | ['zebras']                   || false
      'peaches'          | RolloutStrategyAttributeConditional.GREATER_EQUALS | ['cream', 'zebras']          || true
      'actapus (gold)'   | RolloutStrategyAttributeConditional.LESS_EQUALS    | ['mammal']                   || true
      'actapus (gold)'   | RolloutStrategyAttributeConditional.LESS           | ['mammal']                   || true
      'actapus (gold)'   | RolloutStrategyAttributeConditional.LESS_EQUALS    | ['aardvark']                 || false
      '1'                | RolloutStrategyAttributeConditional.LESS_EQUALS    | ['a', 'b']                   || true
      'c'                | RolloutStrategyAttributeConditional.LESS_EQUALS    | ['a', 'b']                   || false
      'a'                | RolloutStrategyAttributeConditional.LESS_EQUALS    | ['a', 'b']                   || true
      'b'                | RolloutStrategyAttributeConditional.LESS_EQUALS    | ['a', 'b']                   || true
      'actapus (gold)'   | RolloutStrategyAttributeConditional.LESS           | ['aardvark', 'aardshark']    || false
      'actapus (gold)'   | RolloutStrategyAttributeConditional.REGEX          | ['(.*)gold(.*)']              | true
      'actapus (gold)'   | RolloutStrategyAttributeConditional.REGEX          | ['(.*)purple(.*)']            | false
      ['ios', 'Android'] | RolloutStrategyAttributeConditional.EQUALS         | ['Android']                  || true
      ['ios', 'Android'] | RolloutStrategyAttributeConditional.EQUALS         | ['ios']                      || true
      ['ios', 'Android'] | RolloutStrategyAttributeConditional.EQUALS         | ['linux']                    || false
  }

  def "we have a CAC with no percentage data at all but a match via attributes"() {
    given: "we have a strategy set"
      def rollout = [
        new FeatureRolloutStrategy().value("sausage")
          .id("1234")
          .percentage(0)
          .attributes([
            new FeatureRolloutStrategyAttribute()
              .fieldName("warehouseId")
              .conditional(RolloutStrategyAttributeConditional.EQUALS)
              .values(['ponsonby'])
              .type(RolloutStrategyFieldType.STRING)
          ])
      ]
    and:
      def calc = Mock(PercentageCalculator)
      def matcherRepo = new MatcherRegistry()
      def applier = new ApplyFeature(calc, matcherRepo)

    and:
      def cac = new ClientContext(true)
      cac.attributes[ClientContext.SESSIONKEY] = ['poorple']
      cac.attributes['warehouseId'] = ['ponsonby']
    when:
      def result = applier.applyFeature(rollout, 'feature', 'id', cac)
    then:
        result.matched
      result.value == 'sausage'
  }

  ApplyFeature applierAt(String clock) {
    return new ApplyFeature(percentageCalculator, new MatcherRegistry(), Clock.fixed(Instant.parse(clock), ZoneOffset.UTC))
  }

  @Unroll
  def "now is generated in UTC for #type #conditional #values at #clock"() {
    given:
      def rollout = [new FeatureRolloutStrategy().id("orm").value("always wonder").attributes([
        new FeatureRolloutStrategyAttribute().fieldName(fieldName).type(type).conditional(conditional).values(values)
      ])]
    and:
      def cac = new ClientContext(false)
      if (supplied != null) cac.attributes[fieldName] = supplied
    when:
      def val = applierAt(clock).applyFeature(rollout, "key", "fv-id", cac)
    then:
      val.matched == matched
    where:
      fieldName | type                              | conditional                                        | values                   | supplied | clock                       || matched
      'now'     | RolloutStrategyFieldType.DATETIME | RolloutStrategyAttributeConditional.GREATER_EQUALS | ['2026-12-01T09:00:00Z'] | null     | '2026-12-01T09:00:00Z'      || true
      'now'     | RolloutStrategyFieldType.DATETIME | RolloutStrategyAttributeConditional.GREATER_EQUALS | ['2026-12-01T09:00:00Z'] | null     | '2026-12-01T08:59:59Z'      || false
      'NOW'     | RolloutStrategyFieldType.DATETIME | RolloutStrategyAttributeConditional.LESS           | ['2026-12-01T09:00:00Z'] | []       | '2026-12-01T08:59:59Z'      || true
      // milliseconds are dropped by the DATETIME matcher
      'now'     | RolloutStrategyFieldType.DATETIME | RolloutStrategyAttributeConditional.EQUALS         | ['2026-12-01T09:00:00Z'] | null     | '2026-12-01T09:00:00.750Z'  || true
      'now'     | RolloutStrategyFieldType.DATETIME | RolloutStrategyAttributeConditional.EQUALS         | ['2026-12-01T21:00:00+12:00'] | null | '2026-12-01T09:00:00Z'     || true
      // the date is the UTC date: 23:30Z on the 1st is already the 2nd in New Zealand
      'now'     | RolloutStrategyFieldType.DATE     | RolloutStrategyAttributeConditional.EQUALS         | ['2026-12-01']           | null     | '2026-12-01T23:30:00Z'      || true
      'now'     | RolloutStrategyFieldType.DATE     | RolloutStrategyAttributeConditional.GREATER        | ['2026-12-01']           | null     | '2026-12-02T00:00:00Z'      || true
      'now'     | RolloutStrategyFieldType.DATE     | RolloutStrategyAttributeConditional.GREATER        | ['2026-12-01']           | null     | '2026-12-01T23:59:59Z'      || false
      // a client supplied "now" is still used
      'now'     | RolloutStrategyFieldType.DATETIME | RolloutStrategyAttributeConditional.GREATER_EQUALS | ['2026-12-01T09:00:00Z'] | ['2030-01-01T00:00:00Z'] | '2026-11-01T00:00:00Z' || true
  }

  @Unroll
  def "a list: #type #conditional #values against #supplied is #result"() {
    given: "a strategy with one attribute"
      def rollout = [
        new FeatureRolloutStrategy().id('list').value('matched').attributes([
          new FeatureRolloutStrategyAttribute().fieldName('f').type(type).conditional(conditional).values(values)
        ])
      ]
    and: "the client supplies a list"
      def cac = new ClientContext(false)
      cac.attributes.put('f', supplied)
    when:
      def val = applyFeature.applyFeature(rollout, 'key', 'fv', cac)
    then:
      val.matched == result
    where:
      // rollout-strategies spec, algorithm.attributes_match: elements that do not convert are dropped;
      // NOT_EQUALS and EXCLUDES need every element, the others any one
      type                                      | conditional                                    | values          | supplied                         || result
      RolloutStrategyFieldType.STRING           | RolloutStrategyAttributeConditional.EXCLUDES   | ['kwong']       | ['kwong pastry', 'omu&co']       || false
      RolloutStrategyFieldType.STRING           | RolloutStrategyAttributeConditional.EXCLUDES   | ['kwong']       | ['omu&co', 'chago']              || true
      RolloutStrategyFieldType.STRING           | RolloutStrategyAttributeConditional.NOT_EQUALS | ['ling']        | ['orm', 'ling']                  || false
      RolloutStrategyFieldType.STRING           | RolloutStrategyAttributeConditional.EQUALS     | ['ling']        | ['orm', 'ling']                  || true
      RolloutStrategyFieldType.STRING           | RolloutStrategyAttributeConditional.EXCLUDES   | ['kwong']       | []                               || false
      RolloutStrategyFieldType.NUMBER           | RolloutStrategyAttributeConditional.EQUALS     | [5]             | ['tofu', '5']                    || true
      RolloutStrategyFieldType.NUMBER           | RolloutStrategyAttributeConditional.NOT_EQUALS | [5]             | ['tofu', '5']                    || false
      RolloutStrategyFieldType.NUMBER           | RolloutStrategyAttributeConditional.NOT_EQUALS | [5]             | ['tofu', '6']                    || true
      RolloutStrategyFieldType.NUMBER           | RolloutStrategyAttributeConditional.NOT_EQUALS | [5]             | ['tofu']                         || false
      RolloutStrategyFieldType.NUMBER           | RolloutStrategyAttributeConditional.EXCLUDES   | [5]             | ['6', '7']                       || false
      RolloutStrategyFieldType.SEMANTIC_VERSION | RolloutStrategyAttributeConditional.EXCLUDES   | ['^1.0.0']      | ['2.0.0', '1.5.0']               || false
      RolloutStrategyFieldType.SEMANTIC_VERSION | RolloutStrategyAttributeConditional.EXCLUDES   | ['^1.0.0']      | ['2.0.0', 'juad']                || true
      RolloutStrategyFieldType.BOOLEAN          | RolloutStrategyAttributeConditional.NOT_EQUALS | [true]          | ['false', 'true']                || false
      RolloutStrategyFieldType.BOOLEAN          | RolloutStrategyAttributeConditional.NOT_EQUALS | [true]          | ['false', 'fiona']               || true
      RolloutStrategyFieldType.BOOLEAN          | RolloutStrategyAttributeConditional.NOT_EQUALS | []              | ['false']                        || false
      RolloutStrategyFieldType.BOOLEAN          | RolloutStrategyAttributeConditional.EQUALS     | [true]          | ['TRUE']                         || true
      RolloutStrategyFieldType.BOOLEAN          | RolloutStrategyAttributeConditional.EQUALS     | [false]         | ['uni']                          || false
      // not replaced by today: the attribute was supplied
      RolloutStrategyFieldType.DATE             | RolloutStrategyAttributeConditional.EQUALS     | ['2020-06-15']  | ['char-siu']                     || false
      RolloutStrategyFieldType.DATE             | RolloutStrategyAttributeConditional.NOT_EQUALS | ['2020-06-15']  | ['char-siu', '2020-06-16']       || true
      RolloutStrategyFieldType.IP_ADDRESS       | RolloutStrategyAttributeConditional.NOT_EQUALS | ['10.0.0.0/8']  | ['192.168.1.1', '10.1.2.3']      || false
      RolloutStrategyFieldType.IP_ADDRESS       | RolloutStrategyAttributeConditional.EXCLUDES   | ['10.0.0.0/8']  | ['::1', '192.168.1.1']           || true
      RolloutStrategyFieldType.IP_ADDRESS       | RolloutStrategyAttributeConditional.EXCLUDES   | ['10.0.0.0/8']  | ['::1']                          || false
  }

  @Unroll
  def "null values are an empty list and an absent attribute never matches: #conditional #values against #supplied is #result"() {
    given:
      def rollout = [
        new FeatureRolloutStrategy().id('nulls').value('matched').attributes([
          new FeatureRolloutStrategyAttribute().fieldName('shop').type(RolloutStrategyFieldType.STRING)
            .conditional(conditional).values(values)
        ])
      ]
    and:
      def cac = new ClientContext(false)
      if (supplied != null) cac.attributes.put('shop', supplied)
    when:
      def val = applyFeature.applyFeature(rollout, 'key', 'fv', cac)
    then:
      val.matched == result
    where:
      conditional                                    | values | supplied            || result
      // rollout-strategies spec, matchers.STRING: NOT_EQUALS and EXCLUDES are true for no values
      RolloutStrategyAttributeConditional.NOT_EQUALS | null   | ['kwong pastry']    || true
      RolloutStrategyAttributeConditional.EXCLUDES   | null   | ['omu&co']          || true
      RolloutStrategyAttributeConditional.EQUALS     | null   | ['kwong pastry']    || false
      // absent: no match, whatever the values (Edge used to skip an EQUALS attribute with null values)
      RolloutStrategyAttributeConditional.EQUALS     | null   | null                || false
      RolloutStrategyAttributeConditional.NOT_EQUALS | null   | null                || false
      RolloutStrategyAttributeConditional.NOT_EQUALS | []     | []                  || false
  }

  @Unroll
  def "an empty list is now only for an attribute named now: #fieldName is #result"() {
    given:
      def rollout = [
        new FeatureRolloutStrategy().id('date').value('matched').attributes([
          new FeatureRolloutStrategyAttribute().fieldName(fieldName).type(RolloutStrategyFieldType.DATE)
            .conditional(RolloutStrategyAttributeConditional.GREATER).values(['2000-01-01'])
        ])
      ]
    and:
      def cac = new ClientContext(false)
      cac.attributes.put(fieldName, [])
    when:
      def val = applyFeature.applyFeature(rollout, 'key', 'fv', cac)
    then:
      val.matched == result
    where:
      fieldName  || result
      'now'      || true
      'NOW'      || true
      'birthday' || false
  }

  @Unroll
  def "the percentage key reads #value as #key"() {
    given:
      def keys = []
      def af = new ApplyFeature({ String k, String id -> keys << k; 0 } as PercentageCalculator, new MatcherRegistry())
      def rollout = [
        new FeatureRolloutStrategy().id('p').percentage(500000).percentageAttributes(['shop']).value('half')
      ]
    and:
      def cac = new ClientContext(false)
      if (value != null) cac.attributes.put('shop', value)
    when:
      af.applyFeature(rollout, 'key', 'fv', cac)
    then:
      keys == [key]
    where:
      // rollout-strategies spec, percentage_key_for: "<none>" unless JavaScript-truthy; a list always is
      value                       || key
      null                        || '<none>'
      ['']                        || '<none>'
      []                          || ''
      ['', '']                    || ','
      ['kwong pastry', 'omu&co']  || 'kwong pastry,omu&co'
  }

  def "a header list keeps its empty elements"() {
    when:
      def cac = ClientContext.decode(['shop=omu%26co%2C,pets=tofu%2Cchar-siu,fwend='],
        [new io.featurehub.edge.KeyParts('cache', UUID.randomUUID(), 'key')])
    then:
      cac.attributes.shop == ['omu&co', '']
      cac.attributes.pets == ['tofu', 'char-siu']
      cac.attributes.fwend == ['']
  }
}
