package io.featurehub.db.services

import io.featurehub.db.api.FeatureApi
import io.featurehub.db.api.Opts
import io.featurehub.db.api.PersonFeaturePermission
import io.featurehub.db.model.DbPerson
import io.featurehub.db.publish.CacheSourceFeatureGroupApi
import io.featurehub.db.services.strategies.RolloutStrategyValidationUtils
import io.featurehub.mr.model.ApplicationRoleType
import io.featurehub.mr.model.CreateApplicationRolloutStrategy
import io.featurehub.mr.model.CreateFeature
import io.featurehub.mr.model.CreateGroup
import io.featurehub.mr.model.CreatePortfolioRolloutStrategy
import io.featurehub.mr.model.EnvironmentGroupRole
import io.featurehub.mr.model.FeatureValue
import io.featurehub.mr.model.FeatureValueType
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.RoleType
import io.featurehub.mr.model.RolloutStrategy
import io.featurehub.mr.model.RolloutStrategyInstance
import io.featurehub.mr.model.UpdateGroup

/**
 * Updating all of an environment's features at once is held to the same roles as updating them one at a time.
 */
class BulkFeatureUpdateRolesSpec extends Base3Spec {
  FeatureSqlApi features
  Person ling

  def setup() {
    features = new FeatureSqlApi(convertUtils, new RolloutStrategyValidationUtils(), Mock(CacheSourceFeatureGroupApi), updateFeatureApi)

    def dbLing = new DbPerson.Builder().email("ling-${ranName()}@omu.co".toLowerCase()).name('Lingling Kwong').build()
    db.save(dbLing)
    ling = convertUtils.toPerson(dbLing)
  }

  PersonFeaturePermission lingWith(List<RoleType> roles, List<ApplicationRoleType> appRoles = []) {
    return new PersonFeaturePermission.Builder().person(ling).roles(roles.toSet()).appRoles(appRoles.toSet()).build()
  }

  PersonFeaturePermission everything() {
    return new PersonFeaturePermission.Builder().person(superPerson)
      .roles(RoleType.values().toList().toSet()).appRoles(ApplicationRoleType.values().toList().toSet()).build()
  }

  String newFeature(FeatureValueType type = FeatureValueType.STRING) {
    def key = ranName()
    applicationSqlApi.createApplicationFeature(app1.id,
      new CreateFeature().name(key).key(key).valueType(type).description('kwong pastry'), superPerson, Opts.empty())
    return key
  }

  String featureWithValue(boolean locked = false) {
    def key = newFeature()
    features.createFeatureValueForEnvironment(env1.id, key,
      new FeatureValue().key(key).locked(locked).valueString('tofu').rolloutStrategies([strategy('uni')]), everything())
    return key
  }

  FeatureValue stored(String key) {
    return features.getFeatureValueForEnvironment(env1.id, key, Opts.empty())
  }

  void bulk(PersonFeaturePermission perms, FeatureValue... values) {
    features.updateAllFeatureValuesForEnvironment(env1.id, values.toList(), perms, Opts.empty())
  }

  RolloutStrategy strategy(String value) {
    return new RolloutStrategy().id('omu1').name('chago').percentage(1000000).value(value)
  }

  def "someone with roles #roles #appRoles cannot create a value"() {
    given:
      def key = newFeature()
    when:
      bulk(lingWith(roles, appRoles), new FeatureValue().key(key).locked(false))
    then:
      thrown(FeatureApi.NoAppropriateRole)
      stored(key) == null
    where:
      roles           | appRoles
      []              | []
      [RoleType.READ] | []
      []              | [ApplicationRoleType.APP_STRATEGY_CREATE]
      [RoleType.READ] | [ApplicationRoleType.FEATURE_EDIT_AND_DELETE]
  }

  def "someone with only #roles is refused outright, even when nothing is changed"() {
    given:
      def key = featureWithValue()
      def before = stored(key)
    when:
      bulk(lingWith(roles), *(sendsTheValue ? [before] : []))
    then:
      thrown(FeatureApi.NoAppropriateRole)
      stored(key).version == before.version
    where:
      roles           | sendsTheValue
      []              | true
      [RoleType.READ] | true
      []              | false
  }

  def "someone in no group of the environment is refused, and once their group can change values is not"() {
    given: "ling belongs to a group with no roles in the environment"
      def key = newFeature()
      def group = groupSqlApi.createGroup(portfolio.id, new CreateGroup().name(ranName()), superPerson)
      groupSqlApi.addPersonsToGroup(group.id, [ling.id.id], superuser, Opts.empty())
      def lingsRoles = {
        def r = environmentSqlApi.personRoles(ling, env1.id)
        new PersonFeaturePermission.Builder().person(ling).roles(r.environmentRoles).appRoles(r.applicationRoles).build()
      }
    when:
      bulk(lingsRoles(), new FeatureValue().key(key).locked(false))
    then:
      thrown(FeatureApi.NoAppropriateRole)
      stored(key) == null
    when:
      groupSqlApi.updateGroup(group.id, new UpdateGroup().version(groupSqlApi.getGroup(group.id, Opts.empty(), superPerson).version).environmentRoles([
        new EnvironmentGroupRole().environmentId(env1.id).roles([RoleType.CHANGE_VALUE])]), app1.id, false, true, superuser, Opts.empty())
      bulk(lingsRoles(), new FeatureValue().key(key).locked(false).valueString('char-siu'))
    then:
      stored(key).valueString == 'char-siu'
  }

  def "someone who can only lock and unlock cannot create a value with #what"() {
    given:
      def key = newFeature()
    when:
      bulk(lingWith([RoleType.READ, RoleType.LOCK, RoleType.UNLOCK]), change(new FeatureValue().key(key).locked(true)))
    then:
      thrown(FeatureApi.NoAppropriateRole)
      stored(key) == null
    where:
      what                    | change
      'a default value'       | { FeatureValue fv -> fv.valueString('juad') }
      'retired set'           | { FeatureValue fv -> fv.retired(true) }
      'a strategy'            | { FeatureValue fv -> fv.rolloutStrategies([new RolloutStrategy().id('omu1').name('chago').percentage(1000000).value('juad')]) }
      'an application strategy' | { FeatureValue fv -> fv.rolloutStrategyInstances([new RolloutStrategyInstance().strategyId(UUID.randomUUID())]) }
      'a portfolio strategy'  | { FeatureValue fv -> fv.portfolioStrategyInstances([new RolloutStrategyInstance().strategyId(UUID.randomUUID())]) }
  }

  def "the same create checks apply when creating a single value"() {
    given:
      def key = newFeature()
    when:
      features.createFeatureValueForEnvironment(env1.id, key,
        new FeatureValue().key(key).locked(true).rolloutStrategies([strategy('juad')]), lingWith([RoleType.LOCK]))
    then:
      thrown(FeatureApi.NoAppropriateRole)
      stored(key) == null
  }

  def "someone who can only lock can create a locked value with nothing else set"() {
    given:
      def key = newFeature()
    when:
      bulk(lingWith([RoleType.READ, RoleType.LOCK]),
        new FeatureValue().key(key).locked(true).retired(false).rolloutStrategies([]).rolloutStrategyInstances([]).portfolioStrategyInstances([]))
    then:
      stored(key).locked
  }

  def "someone who can change values can create one with a value, a strategy and retired"() {
    given:
      def key = newFeature()
    when:
      bulk(lingWith([RoleType.READ, RoleType.CHANGE_VALUE]),
        new FeatureValue().key(key).locked(false).valueString('fiona').retired(true).rolloutStrategies([strategy('uni')]))
    then:
      with(stored(key)) {
        valueString == 'fiona'
        retired
        rolloutStrategies*.value == ['uni']
      }
  }

  def "with #roles, #what on an existing value is refused (#loaded)"() {
    given:
      def key = featureWithValue(locked)
      def before = stored(key)
      def update = change(stored(key))
      // without its id there is no history to compare with
      if (loaded == 'without history') update.id(null)
    when:
      bulk(lingWith(roles), update)
    then:
      thrown(refusal)
      with(stored(key)) {
        version == before.version
        valueString == 'tofu'
        rolloutStrategies*.value == ['uni']
        it.locked == before.locked
        retired == before.retired
      }
    where:
      [scenario, loaded] << [
        [
          [[RoleType.LOCK, RoleType.UNLOCK], 'changing the value', false, { it.value('juad') }, FeatureApi.NoAppropriateRole],
          [[RoleType.LOCK, RoleType.UNLOCK], 'retiring', false, { it.retired(true) }, FeatureApi.NoAppropriateRole],
          [[RoleType.LOCK, RoleType.UNLOCK], 'changing a strategy', false, { it.rolloutStrategies[0].value('juad'); it }, FeatureApi.NoAppropriateRole],
          [[RoleType.LOCK, RoleType.UNLOCK], 'removing a strategy', false, { it.rolloutStrategies([]) }, FeatureApi.NoAppropriateRole],
          [[RoleType.LOCK, RoleType.UNLOCK], 'changing the value while unlocking', true, { it.locked(false).value('juad') }, FeatureApi.NoAppropriateRole],
          [[RoleType.CHANGE_VALUE], 'locking', false, { it.locked(true) }, FeatureApi.NoAppropriateRole],
          [[RoleType.CHANGE_VALUE, RoleType.LOCK], 'unlocking', true, { it.locked(false) }, FeatureApi.NoAppropriateRole],
          [[RoleType.CHANGE_VALUE], 'changing a locked value', true, { it.value('juad') }, FeatureApi.LockedException],
        ],
        ['with history', 'without history']
      ].combinations()
      roles = scenario[0]
      what = scenario[1]
      locked = scenario[2]
      change = scenario[3]
      refusal = scenario[4]
  }

  def "someone who can only lock and unlock can do that, sending the rest back as it was (#loaded)"() {
    given:
      def key = featureWithValue()
      def send = { boolean locked ->
        def fv = stored(key).locked(locked)
        if (loaded == 'without history') fv.id(null)
        bulk(lingWith([RoleType.READ, RoleType.LOCK, RoleType.UNLOCK]), fv)
      }
    when:
      send(true)
    then:
      stored(key).locked
    when:
      send(false)
    then:
      with(stored(key)) {
        !locked
        valueString == 'tofu'
        rolloutStrategies*.value == ['uni']
      }
    where:
      loaded << ['with history', 'without history']
  }

  def "someone who can change values changes several at once (#loaded)"() {
    given:
      def keys = [featureWithValue(), featureWithValue()]
      def updates = keys.collect { stored(it).value('orm').retired(true).rolloutStrategies([strategy('juad')]) }
      if (loaded == 'without history') updates.each { it.id(null) }
    when:
      bulk(lingWith([RoleType.READ, RoleType.CHANGE_VALUE]), *updates)
    then:
      keys.every { stored(it).valueString == 'orm' && stored(it).retired && stored(it).rolloutStrategies*.value == ['juad'] }
    where:
      loaded << ['with history', 'without history']
  }

  def "a boolean with no history can be locked by someone who can only lock"() {
    given:
      def key = newFeature(FeatureValueType.BOOLEAN)
      bulk(everything(), stored(key).locked(false))
    when:
      bulk(lingWith([RoleType.READ, RoleType.LOCK]), stored(key).id(null).locked(true))
    then:
      stored(key).locked
  }

  // a shared strategy of the application or the portfolio
  UUID sharedStrategy(String kind) {
    if (kind == 'application') {
      return new ApplicationRolloutStrategySqlApi(convertUtils, Mock(InternalFeatureApi))
        .createStrategy(app1.id, new CreateApplicationRolloutStrategy().name(ranName()), superPerson.id.id, Opts.empty()).id
    }
    return new PortfolioRolloutStrategySqlApi(convertUtils, Mock(InternalFeatureApi))
      .createStrategy(portfolio.id, new CreatePortfolioRolloutStrategy().name(ranName()), superPerson.id.id, Opts.empty()).id
  }

  static FeatureValue shared(FeatureValue fv, String kind, List<RolloutStrategyInstance> strategies) {
    return kind == 'application' ? fv.rolloutStrategyInstances(strategies) : fv.portfolioStrategyInstances(strategies)
  }

  static List<RolloutStrategyInstance> shared(FeatureValue fv, String kind) {
    return kind == 'application' ? fv.rolloutStrategyInstances : fv.portfolioStrategyInstances
  }

  static RolloutStrategyInstance instance(UUID id, Object value) {
    return new RolloutStrategyInstance().strategyId(id).value(value)
  }

  def "with no history, someone who can only lock can send a number back written another way (#sent)"() {
    given: "5.0 in the value and in every kind of strategy"
      def key = newFeature(FeatureValueType.NUMBER)
      def ids = [application: sharedStrategy('application'), portfolio: sharedStrategy('portfolio')]
      def withNumbers = { FeatureValue fv, Object number ->
        fv.value(number).rolloutStrategies([new RolloutStrategy().id('omu1').name('chago').percentage(1000000).value(number)])
        ids.each { kind, id -> shared(fv, kind, [instance(id, number)]) }
        return fv
      }
      bulk(everything(), withNumbers(new FeatureValue().key(key).locked(false), new BigDecimal('5.0')))
    when:
      bulk(lingWith([RoleType.READ, RoleType.LOCK]), withNumbers(stored(key).id(null).locked(true), sent))
    then:
      stored(key).locked
    when: "it is really another number"
      bulk(lingWith([RoleType.READ, RoleType.LOCK, RoleType.UNLOCK]),
        withNumbers(stored(key).id(null).locked(false), new BigDecimal('5.01')))
    then:
      thrown(FeatureApi.NoAppropriateRole)
      stored(key).valueNumber == 5.0
    where:
      sent << [5, new BigDecimal('5.00'), 5.0d]
  }

  def "with no history, someone who can only lock can send back #kind strategies with no value of a boolean, read as false"() {
    given:
      def key = newFeature(FeatureValueType.BOOLEAN)
      bulk(everything(), shared(stored(key).locked(false), kind, [instance(sharedStrategy(kind), null)]))
      def loaded = stored(key)
    expect:
      shared(loaded, kind)*.value == [false]
    when:
      bulk(lingWith([RoleType.READ, RoleType.LOCK]), loaded.id(null).locked(true))
    then:
      stored(key).locked
    where:
      kind << ['application', 'portfolio']
  }

  def "with no history, someone who can only lock can't #what #kind strategies"() {
    given:
      def key = newFeature()
      def id = sharedStrategy(kind)
      bulk(everything(), shared(new FeatureValue().key(key).locked(false), kind, [instance(id, 'uni')]))
      def update = stored(key).id(null).locked(true)
    when:
      bulk(lingWith([RoleType.READ, RoleType.LOCK]), shared(update, kind, change(id)))
    then:
      thrown(FeatureApi.NoAppropriateRole)
      shared(stored(key), kind)*.value == ['uni']
      !stored(key).locked
    where:
      [kind, scenario] << [['application', 'portfolio'], [
        ['change the value of', { UUID strategy -> [instance(strategy, 'juad')] }],
        ['change the percentage of', { UUID strategy -> [instance(strategy, 'uni').percentageOverride(20)] }],
        ['remove', { UUID strategy -> [] }],
      ]].combinations()
      what = scenario[0]
      change = scenario[1]
  }

  def "with no history, someone who can change values can change, add, reorder and remove #kind strategies"() {
    given:
      def key = newFeature()
      def (uni, tofu, fiona) = [sharedStrategy(kind), sharedStrategy(kind), sharedStrategy(kind)]
      bulk(everything(), shared(new FeatureValue().key(key).locked(false), kind, [instance(uni, 'uni'), instance(tofu, 'tofu')]))
      def save = { List<RolloutStrategyInstance> strategies ->
        bulk(lingWith([RoleType.READ, RoleType.CHANGE_VALUE]), shared(stored(key).id(null), kind, strategies))
        shared(stored(key), kind).collect { [it.strategyId, it.value, it.percentageOverride] }
      }
    expect:
      save([instance(fiona, 'fiona').percentageOverride(10), instance(uni, 'orm').percentageOverride(20), instance(tofu, 'tofu')]) ==
        [[fiona, 'fiona', 10], [uni, 'orm', 20], [tofu, 'tofu', null]]
      save([instance(tofu, 'tofu')]) == [[tofu, 'tofu', null]]
      save([]) == []
    where:
      kind << ['application', 'portfolio']
  }
}
