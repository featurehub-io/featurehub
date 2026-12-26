package io.featurehub.db.services


import io.featurehub.db.services.strategies.RolloutStrategyValidationUtils
import io.featurehub.mr.model.FeatureValueType
import io.featurehub.mr.model.RolloutStrategy
import io.featurehub.mr.model.RolloutStrategyAttribute
import io.featurehub.mr.model.RolloutStrategyAttributeConditional
import io.featurehub.mr.model.RolloutStrategyCollectionViolationType
import io.featurehub.mr.model.RolloutStrategyFieldType
import io.featurehub.mr.model.RolloutStrategyViolationType
import spock.lang.Specification

class RolloutStrategyValidationUtilsSpec extends Specification {
  RolloutStrategyValidationUtils validator

  def setup() {
    validator = new RolloutStrategyValidationUtils()
  }

  def "updating all environment features in an application by a specific feature will fail if the percentage strategy is > 100%"() {
    given: "i have a feature value with strategies greater than 100%"
      def fv =
        [new RolloutStrategy().name('too high').percentage(765400),
         new RolloutStrategy().name('2high2').percentage(653400)]
    when: "i attempt to update"
      def validations = validator.validateStrategies(FeatureValueType.STRING, fv, [])
    then:
      validations.isInvalid()
      validations.customStrategyViolations.isEmpty()
      validations.collectionViolationType.contains(RolloutStrategyCollectionViolationType.PERCENTAGE_ADDS_OVER_100_PERCENT)
  }


  def "updating all environment features in an application by a specific feature will fail if we have negative percentages"() {
    given: "i have a feature value with a negative percentage"
      def fv = [new RolloutStrategy().name('neg %').percentage(-7654)]
    when: "i attempt to update"
      def validations = validator.validateStrategies(FeatureValueType.STRING, fv, [])
    then:
      validations.isInvalid()
      !validations.customStrategyViolations.isEmpty()
      validations.customStrategyViolations[fv[0]]*.violation.contains(RolloutStrategyViolationType.NEGATIVE_PERCENTAGE)
  }

  def "when we specify all attributes is ok"() {
    when: "attr has everything field"
      def validations = validator.validateStrategies(FeatureValueType.STRING,[new RolloutStrategy().name("fred").attributes([
        new RolloutStrategyAttribute().values(['x'])
          .type(RolloutStrategyFieldType.STRING)
          .conditional(RolloutStrategyAttributeConditional.LESS_EQUALS)
          .fieldName("fred")
      ])], [])
    then: "validation is successful"
      !validations.isInvalid()
  }

//  def "we specify a attr with no field"() {
//    when: "attr has no field name"
//      def id = UUID.randomUUID().toString()
//      def fv = [new RolloutStrategy().name("fred").attributes([
//        new RolloutStrategyAttribute().id(id).values(['x'])
//      ])]
//      def validations = validator.validateStrategies(FeatureValueType.STRING,fv, [])
//    then:
//      validations.isInvalid()
//      !validations.customStrategyViolations.isEmpty()
//      validations.customStrategyViolations[fv[0]].size() == 3
//      validations.customStrategyViolations[fv[0]]*.id == [id, id, id]
//      validations.customStrategyViolations[fv[0]]*.violation.contains(RolloutStrategyViolationType.ATTR_MISSING_FIELD_NAME)
//      validations.customStrategyViolations[fv[0]]*.violation.contains(RolloutStrategyViolationType.ATTR_MISSING_FIELD_TYPE)
//      validations.customStrategyViolations[fv[0]]*.violation.contains(RolloutStrategyViolationType.ATTR_MISSING_CONDITIONAL)
//  }

  private RolloutStrategyViolationType violationFromFieldType(RolloutStrategyFieldType fieldType) {
    RolloutStrategyViolationType violationType = null

    if (fieldType == RolloutStrategyFieldType.IP_ADDRESS) {
      violationType = RolloutStrategyViolationType.ATTR_VAL_NOT_CIDR
    } else if (fieldType == RolloutStrategyFieldType.SEMANTIC_VERSION) {
      violationType = RolloutStrategyViolationType.ATTR_VAL_NOT_SEMANTIC_VERSION
    } else if (fieldType == RolloutStrategyFieldType.NUMBER) {
      violationType = RolloutStrategyViolationType.ATTR_VAL_NOT_NUMBER
    } else if (fieldType == RolloutStrategyFieldType.DATE) {
      violationType = RolloutStrategyViolationType.ATTR_VAL_NOT_DATE
    } else if (fieldType == RolloutStrategyFieldType.DATETIME) {
      violationType = RolloutStrategyViolationType.ATTR_VAL_NOT_DATE_TIME
    }

    return violationType
  }

  def "we specify a value that isn't valid and this is picked up"() {
    given: "we know expected error"
      RolloutStrategyViolationType violationType = violationFromFieldType(fieldType)
    when: "attr has everything field"
      def fv = [new RolloutStrategy().name("fred").attributes([
        new RolloutStrategyAttribute()
          .type(fieldType)
          .conditional(RolloutStrategyAttributeConditional.LESS_EQUALS)
          .fieldName("fred")
          .values([value])
      ])]
      def validations = validator.validateStrategies(FeatureValueType.STRING,fv, [])
    then:
      validations.isInvalid()
      !validations.customStrategyViolations.isEmpty()
      validations.customStrategyViolations[fv[0]]*.violation.contains(violationType)
    where:
      fieldType                                 | value
      RolloutStrategyFieldType.IP_ADDRESS       | 'fred'
      RolloutStrategyFieldType.IP_ADDRESS       | '192.168.2.1/76'
      RolloutStrategyFieldType.IP_ADDRESS       | '792.168.2.1'
      RolloutStrategyFieldType.IP_ADDRESS       | '192.256.2.1'
      RolloutStrategyFieldType.IP_ADDRESS       | '192.156.256.1'
      RolloutStrategyFieldType.IP_ADDRESS       | '192.156.250.256'
      RolloutStrategyFieldType.SEMANTIC_VERSION | 'fred'
      RolloutStrategyFieldType.SEMANTIC_VERSION | '1.1.1.1.noop'
      RolloutStrategyFieldType.NUMBER           | 'fred'
      RolloutStrategyFieldType.DATE             | 'fred'
      RolloutStrategyFieldType.DATETIME         | 'fred'
      RolloutStrategyFieldType.DATETIME         | '2017-08-01'
  }

  def "we specify array fields that are not valid and they are picked up"() {
    when: "attr has everything field"
      RolloutStrategyViolationType violationType = violationFromFieldType(fieldType)

      def fv = [new RolloutStrategy().name("fred").attributes([
        new RolloutStrategyAttribute()
          .type(fieldType)
          .conditional(RolloutStrategyAttributeConditional.LESS_EQUALS)
          .fieldName("fred")
          .values(values)
      ])]

      def validations = validator.validateStrategies(FeatureValueType.STRING,fv, [])
    then:
      validations.isInvalid()
      !validations.customStrategyViolations.isEmpty()
      validations.customStrategyViolations[fv[0]]*.violation.contains(violationType)
    where:
      fieldType                                 | values
      RolloutStrategyFieldType.IP_ADDRESS       | ['fred']
      RolloutStrategyFieldType.IP_ADDRESS       | ['192.168.2.1/76']
      RolloutStrategyFieldType.IP_ADDRESS       | ['792.168.2.1']
      RolloutStrategyFieldType.IP_ADDRESS       | ['192.256.2.1']
      RolloutStrategyFieldType.IP_ADDRESS       | ['192.156.256.1']
      RolloutStrategyFieldType.IP_ADDRESS       | ['192.156.250.256']
      RolloutStrategyFieldType.SEMANTIC_VERSION | ['fred']
      RolloutStrategyFieldType.SEMANTIC_VERSION | ['1.1.1.1.noop']
      RolloutStrategyFieldType.NUMBER           | ['fred']
      RolloutStrategyFieldType.DATE             | ['fred']
      RolloutStrategyFieldType.DATETIME         | ['fred']
      RolloutStrategyFieldType.DATETIME         | ['2017-08-01']
  }

  def "we specify a bunch of valid values and they pass validation"() {
    when: "attr has everything field"
      def fv = [new RolloutStrategy().name("fred").attributes([
        new RolloutStrategyAttribute()
          .type(fieldType)
          .conditional(RolloutStrategyAttributeConditional.EQUALS)
          .fieldName("fred")
          .values([value])
      ])]
      def validations = validator.validateStrategies(FeatureValueType.STRING,fv, [])
    then:
      !validations.isInvalid()
    where:
      fieldType                                 | value
      RolloutStrategyFieldType.IP_ADDRESS       | '10.0.0.1/0'
      RolloutStrategyFieldType.IP_ADDRESS       | '192.168.0.0/16'
      RolloutStrategyFieldType.SEMANTIC_VERSION | '1.0.2'
      RolloutStrategyFieldType.SEMANTIC_VERSION | '1.2.6'
      RolloutStrategyFieldType.NUMBER           | 5
      RolloutStrategyFieldType.NUMBER           | (float)5.0
      RolloutStrategyFieldType.NUMBER           | (double)5.0
      RolloutStrategyFieldType.NUMBER           | new BigDecimal('5.0')
      RolloutStrategyFieldType.NUMBER           | new BigInteger('9')
      RolloutStrategyFieldType.DATE             | '1984-12-12'
      RolloutStrategyFieldType.DATETIME         | '1984-12-12T14:32:26+03:00'
      RolloutStrategyFieldType.DATETIME         | '1984-12-11T11:32:26Z'
  }

  def "we define a bunch of valid array values and they pass validation"() {
      when: "attr has everything field"
        def validations = validator.validateStrategies(FeatureValueType.STRING,[new RolloutStrategy().name("fred").attributes([
          new RolloutStrategyAttribute()
            .type(fieldType)
            .conditional(RolloutStrategyAttributeConditional.EQUALS)
            .fieldName("fred")
            .values(values)
        ])], [])
      then:
        !validations.isInvalid()
    where:
      fieldType                                 | values
      RolloutStrategyFieldType.IP_ADDRESS       | ['10.0.0.1', '192.168.86.39/0']
      RolloutStrategyFieldType.IP_ADDRESS       | ['192.168.0.0/16']
      RolloutStrategyFieldType.SEMANTIC_VERSION | ['1.0.2']
      RolloutStrategyFieldType.SEMANTIC_VERSION | ['1.2.6']
      RolloutStrategyFieldType.NUMBER           | [5, (float) 5.0, (double) 5.0, new BigDecimal('5.0'), new BigInteger('9')]
      RolloutStrategyFieldType.DATE             | ['1984-12-12']
      RolloutStrategyFieldType.DATETIME         | ['1984-12-12T14:32:26+03:00']
      RolloutStrategyFieldType.DATETIME         | ['1984-12-11T11:32:26Z']
  }

  private RolloutStrategy kwongStrategy(RolloutStrategyFieldType fieldType,
                                        RolloutStrategyAttributeConditional conditional, List values) {
    // a saved strategy always has an id, and a saved rule is found within its own strategy
    return new RolloutStrategy().id("orm").name("kwong pastry").attributes([
      new RolloutStrategyAttribute()
        .id("ling")
        .type(fieldType)
        .conditional(conditional)
        .fieldName("ormkorn")
        .values(values)
    ])
  }

  def "a conditional that can never match its type is rejected"() {
    given: "a strategy with a rule whose conditional never matches its type"
      def fv = [kwongStrategy(fieldType, conditional, values)]
    when: "it is validated"
      def validations = validator.validateStrategies(FeatureValueType.BOOLEAN, fv, [])
    then: "the rule is reported"
      validations.isInvalid()
      def violations = validations.customStrategyViolations[fv[0]]
      violations.find { it.violation == RolloutStrategyViolationType.ATTR_CONDITIONAL_NEVER_MATCHES }?.id == "ling"
    where:
      fieldType                                 | conditional                                         | values
      RolloutStrategyFieldType.NUMBER           | RolloutStrategyAttributeConditional.INCLUDES        | [5]
      RolloutStrategyFieldType.NUMBER           | RolloutStrategyAttributeConditional.EXCLUDES        | [5]
      RolloutStrategyFieldType.NUMBER           | RolloutStrategyAttributeConditional.STARTS_WITH     | [5]
      RolloutStrategyFieldType.NUMBER           | RolloutStrategyAttributeConditional.ENDS_WITH       | [5]
      RolloutStrategyFieldType.NUMBER           | RolloutStrategyAttributeConditional.REGEX           | [5]
      RolloutStrategyFieldType.BOOLEAN          | RolloutStrategyAttributeConditional.INCLUDES        | [true]
      RolloutStrategyFieldType.BOOLEAN          | RolloutStrategyAttributeConditional.EXCLUDES        | [true]
      RolloutStrategyFieldType.BOOLEAN          | RolloutStrategyAttributeConditional.GREATER         | [true]
      RolloutStrategyFieldType.BOOLEAN          | RolloutStrategyAttributeConditional.REGEX           | [true]
      RolloutStrategyFieldType.SEMANTIC_VERSION | RolloutStrategyAttributeConditional.STARTS_WITH     | ['1.2.3']
      RolloutStrategyFieldType.SEMANTIC_VERSION | RolloutStrategyAttributeConditional.ENDS_WITH       | ['1.2.3']
      RolloutStrategyFieldType.SEMANTIC_VERSION | RolloutStrategyAttributeConditional.REGEX           | ['1.2.3']
      RolloutStrategyFieldType.IP_ADDRESS       | RolloutStrategyAttributeConditional.GREATER         | ['10.0.0.0/8']
      RolloutStrategyFieldType.IP_ADDRESS       | RolloutStrategyAttributeConditional.LESS_EQUALS     | ['10.0.0.0/8']
      RolloutStrategyFieldType.IP_ADDRESS       | RolloutStrategyAttributeConditional.STARTS_WITH     | ['10.0.0.0/8']
      RolloutStrategyFieldType.IP_ADDRESS       | RolloutStrategyAttributeConditional.REGEX           | ['10.0.0.0/8']
  }

  def "every type accepts the conditionals that can match it"() {
    expect: "no never-matches violation for any conditional the specification lets match"
      RolloutStrategyFieldType.values().each { RolloutStrategyFieldType type ->
        RolloutStrategyAttributeConditional.values().each { RolloutStrategyAttributeConditional conditional ->
          def fv = [kwongStrategy(type, conditional, ['chago'])]
          def violations = validator.validateStrategies(FeatureValueType.STRING, fv, [])
            .customStrategyViolations[fv[0]] ?: []
          def flagged = violations.any { it.violation == RolloutStrategyViolationType.ATTR_CONDITIONAL_NEVER_MATCHES }
          assert flagged == RolloutStrategyValidationUtils.conditionalNeverMatches(type, conditional)
        }
      }
  }

  def "strings, dates and date-times can use every conditional"() {
    expect:
      [RolloutStrategyFieldType.STRING, RolloutStrategyFieldType.DATE, RolloutStrategyFieldType.DATETIME].each { type ->
        RolloutStrategyAttributeConditional.values().each { conditional ->
          assert !RolloutStrategyValidationUtils.conditionalNeverMatches(type, conditional)
        }
      }
  }

  def "booleans can only be equal or not equal"() {
    expect:
      RolloutStrategyAttributeConditional.values().findAll {
        !RolloutStrategyValidationUtils.conditionalNeverMatches(RolloutStrategyFieldType.BOOLEAN, it)
      } as Set == [RolloutStrategyAttributeConditional.EQUALS, RolloutStrategyAttributeConditional.NOT_EQUALS] as Set
  }

  def "a rule with no type or no conditional is reported as missing them, not as never matching"() {
    expect:
      !RolloutStrategyValidationUtils.conditionalNeverMatches(null, RolloutStrategyAttributeConditional.REGEX)
      !RolloutStrategyValidationUtils.conditionalNeverMatches(RolloutStrategyFieldType.NUMBER, null)
  }
  def "a rule already saved is not rejected for never matching, but a changed one is"() {
    given:
      def saved = [kwongStrategy(RolloutStrategyFieldType.NUMBER, savedConditional, [5])]
      def incoming = [kwongStrategy(RolloutStrategyFieldType.NUMBER, conditional, [5])]
    when:
      def violations = validator.validateStrategies(FeatureValueType.BOOLEAN, incoming, [], null, saved)
        .customStrategyViolations[incoming[0]] ?: []
    then:
      violations.any { it.violation == RolloutStrategyViolationType.ATTR_CONDITIONAL_NEVER_MATCHES } == rejected
    where:
      savedConditional                              | conditional                                   || rejected
      RolloutStrategyAttributeConditional.INCLUDES  | RolloutStrategyAttributeConditional.INCLUDES  || false
      RolloutStrategyAttributeConditional.EQUALS    | RolloutStrategyAttributeConditional.EXCLUDES  || true
      RolloutStrategyAttributeConditional.INCLUDES  | RolloutStrategyAttributeConditional.EXCLUDES  || true
  }

  def "a saved rule with another id does not excuse a new one"() {
    given:
      def saved = [kwongStrategy(RolloutStrategyFieldType.NUMBER, RolloutStrategyAttributeConditional.INCLUDES, [5])]
      saved[0].attributes[0].id('orm')
      def incoming = [kwongStrategy(RolloutStrategyFieldType.NUMBER, RolloutStrategyAttributeConditional.INCLUDES, [5])]
    expect:
      validator.validateStrategies(FeatureValueType.BOOLEAN, incoming, [], null, saved).isInvalid()
  }

  def "a rule with the same id saved in another strategy does not excuse a new one"() {
    given:
      def saved = [kwongStrategy(RolloutStrategyFieldType.NUMBER, RolloutStrategyAttributeConditional.INCLUDES, [5]).id('tofu')]
      def incoming = [kwongStrategy(RolloutStrategyFieldType.NUMBER, RolloutStrategyAttributeConditional.INCLUDES, [5])]
    expect:
      validator.validateStrategies(FeatureValueType.BOOLEAN, incoming, [], null, saved).isInvalid()
  }

  def "an IPv6 value never matches, so a new one is rejected: #values"() {
    given:
      def saved = [kwongStrategy(RolloutStrategyFieldType.IP_ADDRESS, RolloutStrategyAttributeConditional.EQUALS, savedValues)]
      def incoming = [kwongStrategy(RolloutStrategyFieldType.IP_ADDRESS, RolloutStrategyAttributeConditional.EQUALS, values)]
    when:
      def violations = validator.validateStrategies(FeatureValueType.BOOLEAN, incoming, [], null, saved)
        .customStrategyViolations[incoming[0]] ?: []
    then:
      violations.any { it.violation == RolloutStrategyViolationType.ATTR_VAL_NOT_CIDR } == rejected
    where:
      savedValues      | values                          || rejected
      []               | ['2001:db8::1']                 || true
      []               | ['2001:db8::/32']               || true
      []               | ['1:2:3:4:5:6:7::/0', '1:2:3:4:5:6:7:8'] || true
      []               | ['1:2:3:4:5:6:7:8/64']          || true
      []               | ['10.0.0.0/8', '192.168.0.1']   || false
      ['2001:db8::1']  | ['2001:db8::1']                 || false
      ['2001:db8::1']  | ['2001:db8::1', '::1']          || true
  }

  def "a regular expression that can take exponential time is refused: #pattern"() {
    given:
      def fv = [kwongStrategy(RolloutStrategyFieldType.STRING, RolloutStrategyAttributeConditional.REGEX, [pattern])]
    when:
      def violations = validator.validateStrategies(FeatureValueType.BOOLEAN, fv, []).customStrategyViolations[fv[0]] ?: []
    then:
      violations.find { it.violation == RolloutStrategyViolationType.ATTR_VAL_UNSAFE_REGEX }?.id == "ling"
    where:
      pattern << ['^(a+)+$', '(\\w*)*kwong', '(x+x+)+y', '(ling|lingling)+$', '(a|aa)+$', '((ab)*)+c', '([a-z]+){2,}$',
                  '(orm', 'ling' * 600, '(.|x)*y', '(|a)+b', '(?:uni|unicorn)+$',
                  // alternatives that start with a group are looked into
                  '^((ab)|(abab))+$', '^((?:ling)|(?:lingling))+$',
                  // alternatives that start differently but can match the same character
                  '^foo(a|[ab])+$', '^(\\d|[0-9a-f])+$', '^([a-c]|b)+$', '^(k|kwong)+$',
                  // matching work the probes can't see, as it reads no characters
                  '(?:){1000000000}', '(?:){1001}', 'a{0,5000}',
                  // counts inside counts multiply, and a group that can match nothing is repeated without reading
                  '^(?:(?:(?:){1000}){1000}){1000}$', '(?:(?:(?:(?:){1000}){1000}){1000}){1000}', '((?:a){100}){100}',
                  '(?:){2}', '(a?|b?)*x',
                  // with (?s) a dot matches a new line; and in Python it matches \r anyway
                  '(?s)^(.|\\n)*x$', '^(?s:.|\\n)+x$', '^(?:.|\\r)*x$',
                  // a back reference to a group that isn't there is an octal character in JavaScript and Python
                  '^(?:a|\\141)+$', '\\1ling', '(a)\\10',
                  // comments mode can hide what is repeated, so it is refused
                  '(?x)^(\\x41+#\n)+$', '(?x)^(\\x41+#)\n)+$', '(?ix)^ling$', '(?x:orm)',
                  // something repeated that nothing ends before the group starts again
                  '((a|aa))+$', '(\\.?\\w+)*$', '(a+b?)+$', '(\\w+\\w)+$', '(\\w+(\\.|))+$', '(\\w+\\b)+$',
                  // something repeated a varying number of times, however few, goes on too
                  '^([a-z0-9]{1,10}-?)+$', '(a{1,10})+$', '(@{1,10})+$', '^(\\w{1,10}\\.?)+$', '^(\\d{1,3}\\.?)+$',
                  '(a?a)+$', '^(,?,)+$',
                  // patterns are JavaScript's: \Q and \E are the letters, so what is between them is not quoted
                  '\\Q(a+)+\\E', '\\Q(a+)+\\1\\E', '\\Q{1001}\\E',
                  // nor are \A, \z, \Z and \G positions, or \p{..} and \h classes
                  '^(\\p{L}|p)+$', '^(\\h|h)+$', '^(\\x{2}|x)+$', '^(\\Z|Z)+$',
                  // [ and && mean nothing in square brackets, which end at the first ]
                  '^([a&&b]|&)+$', '^([[a]|\\[)+$', '^([^]|a)+$', '^([\\s\\S]|a)+$',
                  '^(\\u0061|a)+$', '^(\\cA|\\x01)+$', '^(\\0|\\x00)+$', '^(?<ling_1>a+)+$',
                  // what JavaScript doesn't have
                  '(?i)^admin$', '(?-x)^ling$', '(?s).', '(?P<ling>orm)', '(?>a+)+$', 'a++', '(a++)+$', '^[a-z]++(-[a-z]++)*$',
                  '[b-a]', 'a{2,1}', 'ling\\',
                  // a back reference can match nothing (inside its own group, before it, or to a group that is
                  // optional or in another alternative), so it ends nothing and what follows it can start the group
                  '(\\1(aa*)?){2,}$', '(?<ling>\\1a+)*$', '(\\1-?(?:a{2}|.{2}a*.)){2,}$', '^(?<ling>a)(\\k<ling>a*)+$',
                  '^(a)?\\1{2}$', '^(?:(a)|b)\\1{2}$', '^\\1{2}(a)$', '^(a)*\\1{2}$', '^((a)|b)+\\2{2}$', '^(a|)\\1{2}$',
                  '^(?<ling>a)?\\k<ling>{2}$', '^(a)?(b\\1{2})$',
                  // a look-behind is matched from right to left, so its reference comes before its group
                  '(?<=(a)\\1{2})x',
                  // a look-behind that Edge can't run, or gets wrong: an unlimited repeat with a | or another
                  // count that varies
                  '(?<=l+i+)orm', '(?<=a|bc+)x', '(?<!a|bc+)x', '(?<=@[a-z]+|#)\\.com', '(?<=z(?:a|bc+))x',
                  '(?<!a|[ab]+c)x', '(?<=[a-z]{1,3}[a-z]*)x', '(?<=^a{1,3}b*)x', '(?<=.*c?(?:ab)?)x',
                  // a back reference to a group in a look-behind that Edge would capture differently
                  '(?<=(\\w+))-\\1', '(?<=(?<ling>l+))i\\k<ling>', '(?<=(l{1,3}))i\\1', '(?<=(li|i))n\\1', '(?<=(\\w){2})m\\1']
  }

  def "an ordinary regular expression is accepted: #pattern"() {
    given:
      def fv = [kwongStrategy(RolloutStrategyFieldType.STRING, RolloutStrategyAttributeConditional.REGEX, [pattern])]
    expect:
      !(validator.validateStrategies(FeatureValueType.BOOLEAN, fv, []).customStrategyViolations[fv[0]] ?: [])
        .any { it.violation == RolloutStrategyViolationType.ATTR_VAL_UNSAFE_REGEX }
    where:
      pattern << ['^ling.*kwong$', '^[a-z0-9._%+-]+@omuandco\\.example$', '(chago|fiona|uni)', '^\\d{3}-\\d{4}$',
                  '[+*]+', '\\(a+\\)+', 'khon (kaen)?', '^(isaan)+$', 'a{2}b{1,3}', '^orm(korn)?\\b',
                  '^(cat|dog)+$', '((chago)|(fiona))+', '(?:juad|tofu)*', '(?<name>ling)+',
                  '^(\\d|[a-z])+$', '^([a-c]|[x-z])+$', '^((?:orm)|(?:kornaphat))+$', 'a{1000}', '^\\d{1,1000}$',
                  // what must be there between the repetitions ends what is repeated inside
                  '^\\w+(\\.\\w+)*@omuandco\\.example$', '^[a-z]+(-[a-z]+)*$', '([a-z0-9-]+\\.)+[a-z]{2,}',
                  '^(ling\\d+,)+$', '^\\x6b+(\\x2e\\x6b+)*$',
                  // counts that can vary are fine when what must follow ends them
                  '^([a-z]{2,3}-)+$', '^(\\d{1,3}\\.){3}\\d{1,3}$', '(ab?)+$', '(?:GET|POST)(?:,(?:GET|POST))*',
                  // counts inside counts that multiply to no more than the limit, and a back reference to a group
                  '((?:ab){10}){10}', '^(ling)-\\1$', '^(?:(ling|orm)-\\1,)+$',
                  // JavaScript's own: a { that starts no quantifier, [^] and [], a name with _, and unknown escapes
                  '^user-{id}$', 'a{,2000}', 'a{๒๐๐๐}', '^[^]ling$', '[]', '^(?<first_name>orm)-\\k<first_name>$', '\\-ling\\_orm',
                  '^([\\]a]|b)+$', '^(\\u0061|b)+$', '^(\\bling|\\born)+$', '(?=orm)ormkorn', '(?<!ling )orm$', '(?<=l+)orm',
                  '(?<=@[a-z]+\\.)com$', '(?<=ling |orm )kwong', '(?<=l{1,4}i?)ng',
                  '(?<=(\\w))-\\1',
                  // a back reference to a group that has always matched something by then matches that again
                  '^(a)\\1{2}$', '^(ab)\\1{2}$', '^(a)(?:\\1)+$', '^(?<ling>orm)\\k<ling>{2}$', '^(ling)(?:-\\1){2}$', '^((a))\\2{2}$',
                  '^(a)(b\\1{2})$', '^(a)+\\1{2}$', '^(?:(a)x|(b)y)(?:z\\1){2}$']
  }

  def "dates and date-times are checked too, as they match regular expressions as strings"() {
    given:
      def fv = [kwongStrategy(type, RolloutStrategyAttributeConditional.REGEX, ['^(\\d+-?)+$'])]
    expect:
      (validator.validateStrategies(FeatureValueType.BOOLEAN, fv, []).customStrategyViolations[fv[0]] ?: [])
        .any { it.violation == RolloutStrategyViolationType.ATTR_VAL_UNSAFE_REGEX }
    where:
      type << [RolloutStrategyFieldType.DATE, RolloutStrategyFieldType.DATETIME]
  }

  def "an unsafe regular expression already saved in a disabled strategy's rule is left alone, but a new one is refused"() {
    given: "the strategy was disabled when the pattern was found to be slow, and stays disabled"
      def saved = [kwongStrategy(RolloutStrategyFieldType.STRING, RolloutStrategyAttributeConditional.REGEX, savedValues).disabled(true)]
      def incoming = [kwongStrategy(RolloutStrategyFieldType.STRING, RolloutStrategyAttributeConditional.REGEX, values).disabled(true)]
    when:
      def violations = validator.validateStrategies(FeatureValueType.BOOLEAN, incoming, [], null, saved)
        .customStrategyViolations[incoming[0]] ?: []
    then:
      violations.any { it.violation == RolloutStrategyViolationType.ATTR_VAL_UNSAFE_REGEX } == rejected
    where:
      savedValues      | values                        || rejected
      ['^(a+)+$']      | ['^(a+)+$']                   || false
      ['^(a+)+$']      | ['^(a+)+$', '(x+x+)+y']       || true
      []               | ['^(a+)+$']                   || true
      // accepted before patterns were read as JavaScript's
      ['(?i)admin']    | ['(?i)admin']                 || false
      ['(?i)admin']    | ['(?i)admin', '(?i)tofu']     || true
      ['\\Q(a+)+\\E'] | ['\\Q(a+)+\\E']              || false
  }

  def "a slow pattern JavaScript accepts is turned off and not kept, although it is also refused for something else: #pattern"() {
    given:
      def rule = kwongStrategy(RolloutStrategyFieldType.STRING, RolloutStrategyAttributeConditional.REGEX, [pattern]).attributes[0]
    expect:
      RolloutStrategyValidationUtils.slowRegex(rule)
      RolloutStrategyValidationUtils.keptPatterns([pattern].toSet(), false).isEmpty()
      RolloutStrategyValidationUtils.keptPatterns([pattern].toSet(), true) == [pattern].toSet()
    where:
      pattern << [// \\141 is an a, as there is no group 141
                  '^(?:a|\\141)+$', '^(\\141+)+$', '^(a+)+\\8$', '(x)^(?:a|\\141)+$', '^(?:\\x01|\\18?)+$',
                  // Edge can't run the look-behind, but the SDKs can
                  '(?<=a|bc+)(a+)+$', '(?<=l+i+)(?:orm|ormkorn)+$', '(?<=(\\w+))-\\1(x+x+)+y', '(?<=(a+)+b|c)d',
                  // Java can't count that far
                  '^(a+)+b{99999999999}$', 'a{99999999999}',
                  // the newest JavaScript engines
                  '(?i:(a+)+)$', '^(?i:a|A)+$', '^(?s:.|\\n)+$', '^(?-i:(a+)+)$', '^(?i-:(a+)+)$', '(?<ling>a)|(?<ling>(b+)+)$']
  }

  def "a pattern that never matches, or that nothing slow is found in, is left on and kept: #pattern"() {
    given:
      def rule = kwongStrategy(RolloutStrategyFieldType.STRING, RolloutStrategyAttributeConditional.REGEX, [pattern]).attributes[0]
    expect: "it is refused when saved, but not as slow"
      RolloutStrategyValidationUtils.unsafeRegex(rule, [].toSet())
      !RolloutStrategyValidationUtils.slowRegex(rule)
      RolloutStrategyValidationUtils.keptPatterns([pattern].toSet(), false) == [pattern].toSet()
    where:
      pattern << [// JavaScript rejects these, however slow they would be
                  '(?i)^admin$', '(?i)^(a+)+$', '^(a++)+$', '(?>a+)+$', '(a+)+(orm', '(?P<ling>a+)+$', '[b-a](a+)+$', '^(a+)+$\\',
                  '(?<=a|bc+)(a+)+$)', '(?-:(a+)+)$', '(?ii:(a+)+)$', '(?<ling>a)(?<ling>(b+)+)$',
                  // and accepts these, which are quick
                  '^\\141dmin$', '\\1ling', '(a)\\10', '^\\8$', '(?<=a|bc+)x', '(?<=l+i+)orm', '(?<=(\\w+))-\\1', '(?<=a+?)b',
                  '^(?i:ling|orm)$', '(?<ling>a)|(?<ling>b)',
                  // JavaScript reads a look-behind from right to left, so the b ends this at once
                  '(?<!a*a*a*a*a*a*b)x', '(?<!(?:a*a*a*a*a*a*b|ling))x']
  }

  def "a look-behind is slow if it is read from right to left, and repeated assertions are counted: #pattern"() {
    given:
      def rule = kwongStrategy(RolloutStrategyFieldType.STRING, RolloutStrategyAttributeConditional.REGEX, [pattern]).attributes[0]
    expect:
      RolloutStrategyValidationUtils.unsafeRegex(rule, [].toSet())
      RolloutStrategyValidationUtils.slowRegex(rule)
    where:
      pattern << ['(?<=ba*a*a*a*a*a*)x', '(?<=(?:ling|ba*a*a*a*a*a*))x', '(?<=(b)a*a*a*a*a*a*)x\\1',
                  // Edge can run this one, but it is quick only from left to right
                  '(?<=ba{0,300}a{0,300}a{0,300}a{0,300}a{0,300})x',
                  '(?i:(?=(?=){1000}){100})a', '(?=(?=){1000}){100}a', '^(?=(?:(?=o){1000}o){100})orm$', '(?!(?!a){1000}){100}a']
  }

  def "a group's name is the one its escapes stand for, and what is written in a class or escaped opens no group: #pattern"() {
    given:
      def rule = kwongStrategy(RolloutStrategyFieldType.STRING, RolloutStrategyAttributeConditional.REGEX, [pattern]).attributes[0]
    expect:
      !RolloutStrategyValidationUtils.unsafeRegex(rule, [].toSet())
    where:
      pattern << ['^(?<\\u0061>orm)\\k<a>{2}$', '^(?<a>orm)\\k<\\u{61}>{2}$', '^[(?i:](a|A)+$', '^\\(?i:(a|A)+$',
                  '(?=orm){3}ormkorn']
  }

  def "an unsafe regular expression already saved is refused once its strategy is on: #why"() {
    given:
      def saved = [kwongStrategy(RolloutStrategyFieldType.STRING, RolloutStrategyAttributeConditional.REGEX, ['^(a+)+$']).disabled(savedDisabled)]
      def incoming = [kwongStrategy(RolloutStrategyFieldType.STRING, RolloutStrategyAttributeConditional.REGEX, ['^(a+)+$']).disabled(incomingDisabled)]
    when:
      def violations = validator.validateStrategies(FeatureValueType.BOOLEAN, incoming, [], null, saved)
        .customStrategyViolations[incoming[0]] ?: []
    then:
      violations*.violation.contains(RolloutStrategyViolationType.ATTR_VAL_UNSAFE_REGEX)
    where:
      savedDisabled | incomingDisabled || why
      true          | false            || 'turned on again'
      false         | false            || 'never disabled'
      null          | null             || 'never disabled, saved without the flag'
  }

  def "a regular expression on a type that never matches one is only reported as never matching"() {
    given:
      def fv = [kwongStrategy(RolloutStrategyFieldType.NUMBER, RolloutStrategyAttributeConditional.REGEX, ['^(a+)+$'])]
    when:
      def violations = validator.validateStrategies(FeatureValueType.BOOLEAN, fv, []).customStrategyViolations[fv[0]]
    then:
      violations*.violation.contains(RolloutStrategyViolationType.ATTR_CONDITIONAL_NEVER_MATCHES)
      !violations*.violation.contains(RolloutStrategyViolationType.ATTR_VAL_UNSAFE_REGEX)
  }
}
