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
    return features.getFeatureValueForEnvironment(env1.id, key)
  }

  void bulk(PersonFeaturePermission perms, FeatureValue... values) {
    features.updateAllFeatureValuesForEnvironment(env1.id, values.toList(), perms)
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

  def "someone with roles #roles #appRoles cannot create a value by sending #what"() {
    given: "a feature with no value yet, as any but a boolean is at first"
      def key = newFeature()
    when:
      bulk(lingWith(roles, appRoles), change(new FeatureValue().key(key).locked(false)))
    then:
      thrown(FeatureApi.NoAppropriateRole)
      stored(key) == null
    where:
      [who, sending] << [
        [[[], []], [[RoleType.READ], []], [[], [ApplicationRoleType.FEATURE_EDIT_AND_DELETE]]],
        [
          ['a strategy', { FeatureValue fv -> fv.rolloutStrategies([new RolloutStrategy().id('omu1').name('chago').percentage(1000000).value('juad')]) }],
          ['an application strategy', { FeatureValue fv -> fv.rolloutStrategyInstances([new RolloutStrategyInstance().strategyId(UUID.randomUUID())]) }],
          ['retired', { FeatureValue fv -> fv.retired(true) }],
        ]
      ].combinations()
      roles = who[0]
      appRoles = who[1]
      what = sending[0]
      change = sending[1]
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
      groupSqlApi.addPersonsToGroup(group.id, [ling.id.id], Opts.empty())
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
        new EnvironmentGroupRole().environmentId(env1.id).roles([RoleType.CHANGE_VALUE])]), app1.id, false, true, Opts.empty())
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
        new FeatureValue().key(key).locked(true).retired(false).rolloutStrategies([]).rolloutStrategyInstances([]))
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
          [[RoleType.LOCK, RoleType.UNLOCK], 'changing the value', false, { it.valueString('juad') }, FeatureApi.NoAppropriateRole],
          [[RoleType.LOCK, RoleType.UNLOCK], 'retiring', false, { it.retired(true) }, FeatureApi.NoAppropriateRole],
          [[RoleType.LOCK, RoleType.UNLOCK], 'changing a strategy', false, { it.rolloutStrategies[0].value('juad'); it }, FeatureApi.NoAppropriateRole],
          [[RoleType.LOCK, RoleType.UNLOCK], 'removing a strategy', false, { it.rolloutStrategies([]) }, FeatureApi.NoAppropriateRole],
          [[RoleType.LOCK, RoleType.UNLOCK], 'changing the value while unlocking', true, { it.locked(false).valueString('juad') }, FeatureApi.NoAppropriateRole],
          [[RoleType.CHANGE_VALUE], 'locking', false, { it.locked(true) }, FeatureApi.NoAppropriateRole],
          [[RoleType.CHANGE_VALUE, RoleType.LOCK], 'unlocking', true, { it.locked(false) }, FeatureApi.NoAppropriateRole],
          [[RoleType.CHANGE_VALUE, RoleType.LOCK], 'changing the value while unlocking', true, { it.locked(false).valueString('juad') }, FeatureApi.NoAppropriateRole],
          [[RoleType.CHANGE_VALUE], 'retiring while unlocking', true, { it.locked(false).retired(true) }, FeatureApi.NoAppropriateRole],
          [[RoleType.CHANGE_VALUE], 'changing a locked value', true, { it.valueString('juad') }, FeatureApi.LockedException],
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
      def updates = keys.collect { stored(it).valueString('orm').retired(true).rolloutStrategies([strategy('juad')]) }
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

  UUID applicationStrategy() {
    return new ApplicationRolloutStrategySqlApi(convertUtils, Mock(InternalFeatureApi))
      .createStrategy(app1.id, new CreateApplicationRolloutStrategy().name(ranName()), superPerson.id.id, Opts.empty()).id
  }

  static RolloutStrategyInstance instance(UUID id, Object value) {
    return new RolloutStrategyInstance().strategyId(id).value(value)
  }

  def "with no history, someone who can only lock can send a number back written another way (#sent)"() {
    given: "5.0 in the value and in both kinds of strategy"
      def key = newFeature(FeatureValueType.NUMBER)
      def id = applicationStrategy()
      def withNumbers = { FeatureValue fv, Object number ->
        fv.valueNumber(number as BigDecimal).rolloutStrategyInstances([instance(id, number)])
          .rolloutStrategies([new RolloutStrategy().id('omu1').name('chago').percentage(1000000).value(number)])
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

  def "with no history, someone who can only lock can send back a boolean's application strategy that has no value"() {
    given:
      def key = newFeature(FeatureValueType.BOOLEAN)
      bulk(everything(), stored(key).locked(false).rolloutStrategyInstances([instance(applicationStrategy(), null)]))
      def loaded = stored(key)
    when:
      bulk(lingWith([RoleType.READ, RoleType.LOCK]), loaded.id(null).locked(true))
    then:
      stored(key).locked
  }

  def "with no history, someone who can only lock can't #what application strategies"() {
    given:
      def key = newFeature()
      def id = applicationStrategy()
      bulk(everything(), new FeatureValue().key(key).locked(false).rolloutStrategyInstances([instance(id, 'uni')]))
      def update = stored(key).id(null).locked(true)
    when:
      bulk(lingWith([RoleType.READ, RoleType.LOCK]), update.rolloutStrategyInstances(change(id)))
    then:
      thrown(FeatureApi.NoAppropriateRole)
      stored(key).rolloutStrategyInstances*.value == ['uni']
      !stored(key).locked
    where:
      what                  | change
      'change the value of' | { UUID strategy -> [instance(strategy, 'juad')] }
      'remove'              | { UUID strategy -> [] }
  }

  def "with no history, someone who can change values can change, add, reorder and remove application strategies"() {
    given:
      def key = newFeature()
      def (uni, tofu, fiona) = [applicationStrategy(), applicationStrategy(), applicationStrategy()]
      bulk(everything(), new FeatureValue().key(key).locked(false)
        .rolloutStrategyInstances([instance(uni, 'uni'), instance(tofu, 'tofu')]))
      def save = { List<RolloutStrategyInstance> strategies ->
        bulk(lingWith([RoleType.READ, RoleType.CHANGE_VALUE]), stored(key).id(null).rolloutStrategyInstances(strategies))
        stored(key).rolloutStrategyInstances.collect { [it.strategyId, it.value] }.toSet()
      }
    expect:
      save([instance(fiona, 'fiona'), instance(uni, 'orm'), instance(tofu, 'tofu')]) ==
        [[fiona, 'fiona'], [uni, 'orm'], [tofu, 'tofu']].toSet()
      save([instance(tofu, 'tofu')]) == [[tofu, 'tofu']].toSet()
      save([]).empty
  }
}
