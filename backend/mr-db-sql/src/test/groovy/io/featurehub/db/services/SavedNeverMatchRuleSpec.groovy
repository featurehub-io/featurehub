package io.featurehub.db.services

import io.featurehub.db.api.Opts
import io.featurehub.db.api.PersonFeaturePermission
import io.featurehub.db.api.RolloutStrategyValidator
import io.featurehub.db.publish.CacheSourceFeatureGroupApi
import io.featurehub.db.services.strategies.RolloutStrategyValidationUtils
import io.featurehub.mr.model.ApplicationRoleType
import io.featurehub.mr.model.CreateFeature
import io.featurehub.mr.model.FeatureValue
import io.featurehub.mr.model.FeatureValueType
import io.featurehub.mr.model.RoleType
import io.featurehub.mr.model.RolloutStrategy
import io.featurehub.mr.model.RolloutStrategyAttribute
import io.featurehub.mr.model.RolloutStrategyAttributeConditional
import io.featurehub.mr.model.RolloutStrategyFieldType
import io.featurehub.mr.model.RolloutStrategyViolationType

/**
 * A feature value saved with a rule the rollout strategy specification now says never matches (one the editor
 * used to offer) can still be updated: only new or changed rules are rejected.
 */
class SavedNeverMatchRuleSpec extends Base3Spec {
  FeatureSqlApi validating

  def setup() {
    validating = new FeatureSqlApi(convertUtils, new RolloutStrategyValidationUtils(), Mock(CacheSourceFeatureGroupApi), updateFeatureApi)
  }

  PersonFeaturePermission all() {
    return new PersonFeaturePermission.Builder().person(superPerson)
      .roles(RoleType.values().toList().toSet())
      .appRoles(ApplicationRoleType.values().toList().toSet())
      .build()
  }

  RolloutStrategy rule(RolloutStrategyFieldType type, RolloutStrategyAttributeConditional conditional, List values) {
    return new RolloutStrategy().name('kwong pastry').value(true).attributes([
      new RolloutStrategyAttribute().id('ling').fieldName('ormkorn').type(type).conditional(conditional).values(values)
    ])
  }

  // saved without the check, as it was before the specification said the rule never matches
  String savedWith(RolloutStrategy... strategies) {
    def key = ranName()
    applicationSqlApi.createApplicationFeature(app1.id,
      new CreateFeature().name(key).key(key).valueType(FeatureValueType.BOOLEAN).description('chago'), superPerson, Opts.empty())
    def fv = featureSqlApi.getFeatureValueForEnvironment(env1.id, key, Opts.empty())
    featureSqlApi.updateFeatureValueForEnvironment(env1.id, key, fv.locked(false).rolloutStrategies(strategies.toList()), all())
    return key
  }

  FeatureValue current(String key) {
    return validating.getFeatureValueForEnvironment(env1.id, key, Opts.empty())
  }

  def "a feature value saved with a #type #conditional rule can still have its value and lock changed"() {
    given:
      def key = savedWith(rule(type, conditional, values))
      def fv = current(key)
    when:
      validating.updateFeatureValueForEnvironment(env1.id, key, fv.value(true).locked(true), all())
    then:
      def after = current(key)
      after.value == true
      after.locked
      after.rolloutStrategies[0].attributes[0].conditional == conditional
    where:
      type                               | conditional                                      | values
      RolloutStrategyFieldType.NUMBER    | RolloutStrategyAttributeConditional.INCLUDES     | [5]
      RolloutStrategyFieldType.NUMBER    | RolloutStrategyAttributeConditional.EXCLUDES     | [5]
      RolloutStrategyFieldType.IP_ADDRESS | RolloutStrategyAttributeConditional.EQUALS       | ['2001:db8::1']
  }

  def "a saved rule is matched within its own strategy, even when another strategy has a rule with the same id"() {
    given: "both strategies' rules have the id ling, and only the first never matches"
      def neverMatches = rule(RolloutStrategyFieldType.NUMBER, RolloutStrategyAttributeConditional.INCLUDES, [5])
      def matches = rule(RolloutStrategyFieldType.NUMBER, RolloutStrategyAttributeConditional.GREATER, [5]).name('tofu')
      def key = savedWith(neverMatches, matches)
      def fv = current(key)
    when:
      validating.updateFeatureValueForEnvironment(env1.id, key, fv.value(true), all())
    then:
      current(key).value == true
  }

  def "changing a saved rule to one that never matches is still rejected"() {
    given:
      def key = savedWith(rule(RolloutStrategyFieldType.NUMBER, RolloutStrategyAttributeConditional.EQUALS, [5]))
      def fv = current(key)
      fv.rolloutStrategies[0].attributes[0].conditional(RolloutStrategyAttributeConditional.EXCLUDES)
    when:
      validating.updateFeatureValueForEnvironment(env1.id, key, fv, all())
    then:
      def e = thrown(RolloutStrategyValidator.InvalidStrategyCombination)
      e.failure.customStrategyViolations.values().flatten()*.violation.contains(RolloutStrategyViolationType.ATTR_CONDITIONAL_NEVER_MATCHES)
  }

  def "adding an IPv6 address to a saved IPv4 rule is rejected"() {
    given:
      def key = savedWith(rule(RolloutStrategyFieldType.IP_ADDRESS, RolloutStrategyAttributeConditional.EQUALS, ['10.0.0.0/8']))
      def fv = current(key)
      fv.rolloutStrategies[0].attributes[0].values(['10.0.0.0/8', '2001:db8::1'])
    when:
      validating.updateFeatureValueForEnvironment(env1.id, key, fv, all())
    then:
      def e = thrown(RolloutStrategyValidator.InvalidStrategyCombination)
      e.failure.customStrategyViolations.values().flatten()*.violation.contains(RolloutStrategyViolationType.ATTR_VAL_NOT_CIDR)
  }

  def "a bulk update of the environment keeps a saved rule too"() {
    given:
      def key = savedWith(rule(RolloutStrategyFieldType.NUMBER, RolloutStrategyAttributeConditional.INCLUDES, [5]))
      def fv = current(key)
    when:
      validating.updateAllFeatureValuesForEnvironment(env1.id, [fv.value(true)], all(), Opts.empty())
    then:
      current(key).value == true
  }

  def "a regular expression saved before the safety check is kept while its strategy is disabled, but adding an unsafe one is refused"() {
    given: "the strategy was disabled for it at upgrade"
      def key = savedWith(rule(RolloutStrategyFieldType.STRING, RolloutStrategyAttributeConditional.REGEX, ['^(ling|lingling)+$']).disabled(true))
    when: "the value is changed and the rule left alone"
      validating.updateFeatureValueForEnvironment(env1.id, key, current(key).value(true), all())
    then:
      current(key).value == true
    when: "an unsafe pattern is added to the rule"
      def fv = current(key)
      fv.rolloutStrategies[0].attributes[0].values(['^(ling|lingling)+$', '(kwong|kwongs)+$'])
      validating.updateFeatureValueForEnvironment(env1.id, key, fv, all())
    then:
      def e = thrown(RolloutStrategyValidator.InvalidStrategyCombination)
      e.failure.customStrategyViolations.values().flatten()*.violation.contains(RolloutStrategyViolationType.ATTR_VAL_UNSAFE_REGEX)
  }
}
