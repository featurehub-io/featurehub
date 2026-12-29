package io.featurehub.db.services

import io.featurehub.db.api.FeatureApi
import io.featurehub.db.api.Opts
import io.featurehub.db.api.PersonFeaturePermission
import io.featurehub.db.model.DbApplicationRolloutStrategy
import io.featurehub.db.model.DbFeatureValue
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.DbPortfolioRolloutStrategy
import io.featurehub.db.publish.CacheSourceFeatureGroupApi
import io.featurehub.db.services.strategies.RolloutStrategyValidationUtils
import io.featurehub.mr.model.ApplicationRoleType
import io.featurehub.mr.model.CreateApplicationRolloutStrategy
import io.featurehub.mr.model.CreateFeature
import io.featurehub.mr.model.CreateGroup
import io.featurehub.mr.model.CreatePortfolio
import io.featurehub.mr.model.CreatePortfolioRolloutStrategy
import io.featurehub.mr.model.EnvironmentGroupRole
import io.featurehub.mr.model.FeatureValue
import io.featurehub.mr.model.FeatureValueType
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.RoleType
import io.featurehub.mr.model.RolloutStrategy
import io.featurehub.mr.model.RolloutStrategyInstance
import io.featurehub.db.api.OptimisticLockingException
import io.featurehub.mr.model.UpdateGroup

import java.time.LocalDateTime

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

  // a new string feature's value as it starts: no value, unlocked and not retired, at its first version
  boolean asItStarted(String key) {
    def fv = stored(key)
    return fv.valueString == null && !fv.locked && !fv.retired && !fv.rolloutStrategies &&
      !fv.rolloutStrategyInstances && !fv.portfolioStrategyInstances && fv.version == 1
  }

  // without its id there is no history to compare with
  FeatureValue load(String key, String loaded) {
    return loaded == 'with history' ? stored(key) : stored(key).id(null)
  }

  void bulk(PersonFeaturePermission perms, FeatureValue... values) {
    features.updateAllFeatureValuesForEnvironment(env1.id, values.toList(), perms, Opts.empty())
  }

  RolloutStrategy strategy(String value) {
    return new RolloutStrategy().id('omu1').name('chago').percentage(1000000).value(value)
  }

  def "someone with roles #roles #appRoles cannot set a feature's first value"() {
    given:
      def key = newFeature()
    when:
      bulk(lingWith(roles, appRoles), new FeatureValue().key(key).locked(false).valueString('juad'))
    then:
      thrown(FeatureApi.NoAppropriateRole)
      asItStarted(key)
    where:
      roles           | appRoles
      []              | []
      [RoleType.READ] | []
      []              | [ApplicationRoleType.APP_STRATEGY_CREATE]
      [RoleType.READ] | [ApplicationRoleType.FEATURE_EDIT_AND_DELETE]
  }

  def "a new feature has a value in the environment before anyone sets one"() {
    when:
      def key = newFeature()
    then:
      asItStarted(key)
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
      bulk(lingsRoles(), new FeatureValue().key(key).locked(false).valueString('juad'))
    then:
      thrown(FeatureApi.NoAppropriateRole)
      asItStarted(key)
    when:
      groupSqlApi.updateGroup(group.id, new UpdateGroup().version(groupSqlApi.getGroup(group.id, Opts.empty(), superPerson).version).environmentRoles([
        new EnvironmentGroupRole().environmentId(env1.id).roles([RoleType.CHANGE_VALUE])]), app1.id, false, true, superuser, Opts.empty())
      bulk(lingsRoles(), new FeatureValue().key(key).locked(false).valueString('char-siu'))
    then:
      stored(key).valueString == 'char-siu'
  }

  def "someone who can only lock and unlock cannot set a feature's first value with #what"() {
    given:
      def key = newFeature()
      def ids = [application: sharedStrategy('application'), portfolio: sharedStrategy('portfolio')]
    when:
      bulk(lingWith([RoleType.READ, RoleType.LOCK, RoleType.UNLOCK]), change(new FeatureValue().key(key).locked(true), ids))
    then:
      thrown(FeatureApi.NoAppropriateRole)
      asItStarted(key)
    where:
      what                    | change
      'a default value'       | { FeatureValue fv, ids2 -> fv.valueString('juad') }
      'retired set'           | { FeatureValue fv, ids2 -> fv.retired(true) }
      'a strategy'            | { FeatureValue fv, ids2 -> fv.rolloutStrategies([new RolloutStrategy().id('omu1').name('chago').percentage(1000000).value('juad')]) }
      'an application strategy' | { FeatureValue fv, ids2 -> shared(fv, 'application', [instance(ids2.application, 'juad')]) }
      'a portfolio strategy'  | { FeatureValue fv, ids2 -> shared(fv, 'portfolio', [instance(ids2.portfolio, 'juad')]) }
  }

  def "the same checks apply when setting a feature's first value on its own"() {
    given:
      def key = newFeature()
    when:
      features.createFeatureValueForEnvironment(env1.id, key,
        new FeatureValue().key(key).locked(true).rolloutStrategies([strategy('juad')]), lingWith([RoleType.LOCK]))
    then:
      thrown(FeatureApi.NoAppropriateRole)
      asItStarted(key)
  }

  def "a first value sent with no version once someone has changed the value is refused as a change they haven't seen"() {
    given:
      def key = newFeature()
      bulk(everything(), stored(key).valueString('kwong'))
    when:
      features.createFeatureValueForEnvironment(env1.id, key,
        new FeatureValue().key(key).locked(false).valueString('orm'), everything())
    then:
      thrown(OptimisticLockingException)
      stored(key).valueString == 'kwong'
  }

  def "a missing value made for a change that is then refused is still published, so Edge serves what is stored"() {
    given: "a feature whose value in this environment is missing, as data from before every feature had one can be"
      def key = newFeature()
      def made = db.find(DbFeatureValue).where().eq("feature.key", key).eq("environment.id", env1.id).findOne()
      db.find(io.featurehub.db.model.DbFeatureValueVersion).where().eq("id.id", made.id).delete()
      db.find(DbFeatureValue).where().idEq(made.id).delete()
    and: "a publisher of its own, as the shared one can't count its calls"
      def publisher = Mock(io.featurehub.mr.events.common.CacheSource)
      def updates = new UpdateFeatureApiImpl(convertUtils, publisher, featureMessagingCloudEventPublisher)
      def bulkHere = new FeatureSqlApi(convertUtils, new RolloutStrategyValidationUtils(), Mock(CacheSourceFeatureGroupApi), updates)
      DbFeatureValue published = null
    when: "someone who can only lock sends it with a value"
      bulkHere.updateAllFeatureValuesForEnvironment(env1.id,
        [new FeatureValue().key(key).locked(true).valueString('juad')], lingWith([RoleType.READ, RoleType.LOCK]), Opts.empty())
    then: "the change is refused, and the value made for it is published as it is stored"
      thrown(FeatureApi.NoAppropriateRole)
      1 * publisher.publishFeatureChange({ DbFeatureValue fv -> fv.feature.key == key }) >> { args -> published = args[0] }
      asItStarted(key)
    and: "what Edge is sent, which it reads later on another thread, is not changed by the refused update"
      !published.locked
      published.defaultValue == null
  }

  def "a first value sent with no version is refused when the value was saved before every feature had one"() {
    given: "Ling saved 'kwong', locked, as the first value before the upgrade: one history entry, holding what she saved"
      def key = newFeature()
      def fv = db.find(DbFeatureValue).where().eq("feature.key", key).eq("environment.id", env1.id).findOne()
      db.update(DbFeatureValue).set("defaultValue", "kwong").set("locked", true).where().idEq(fv.id).update()
      db.update(io.featurehub.db.model.DbFeatureValueVersion).set("defaultValue", "kwong").set("locked", true)
        .where().eq("id.id", fv.id).update()
    when: "a client sends a first value with no version"
      features.createFeatureValueForEnvironment(env1.id, key,
        new FeatureValue().key(key).locked(false).valueString('orm'), everything())
    then: "it is a change they haven't seen, and what Ling saved stays, locked"
      thrown(OptimisticLockingException)
      stored(key).valueString == 'kwong'
      stored(key).locked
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
          [[RoleType.CHANGE_VALUE, RoleType.LOCK], 'changing the value while unlocking', true, { it.locked(false).value('juad') }, FeatureApi.NoAppropriateRole],
          [[RoleType.CHANGE_VALUE], 'retiring while unlocking', true, { it.locked(false).retired(true) }, FeatureApi.NoAppropriateRole],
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

  def "someone who can only lock can send a number back written another way (#sent, #loaded)"() {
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
      bulk(lingWith([RoleType.READ, RoleType.LOCK]), withNumbers(load(key, loaded).locked(true), sent))
    then:
      stored(key).locked
    when: "it is really another number"
      bulk(lingWith([RoleType.READ, RoleType.LOCK, RoleType.UNLOCK]),
        withNumbers(load(key, loaded).locked(false), new BigDecimal('5.01')))
    then:
      thrown(FeatureApi.NoAppropriateRole)
      stored(key).valueNumber == 5.0
    where:
      [sent, loaded] << [[5, new BigDecimal('5.00'), 5.0d], ['with history', 'without history']].combinations()
  }

  def "with history, a number sent back written another way isn't saved as a change, and another number is"() {
    given:
      def key = newFeature(FeatureValueType.NUMBER)
      bulk(everything(), new FeatureValue().key(key).locked(false).value(new BigDecimal('5.0')).rolloutStrategies([strategy('5.0')]))
      def before = stored(key)
    when:
      bulk(everything(), stored(key).value(5).rolloutStrategies([new RolloutStrategy().id('omu1').name('chago').percentage(1000000).value(5)]))
    then:
      stored(key).version == before.version
    when:
      bulk(everything(), stored(key).value(6))
    then:
      stored(key).version > before.version
      stored(key).valueNumber == 6
  }

  def "someone who can only lock can send back #kind strategies with no value of a boolean, read as false (#loaded)"() {
    given:
      def key = newFeature(FeatureValueType.BOOLEAN)
      bulk(everything(), shared(stored(key).locked(false), kind, [instance(sharedStrategy(kind), null)]))
      def update = load(key, loaded)
    expect:
      shared(update, kind)*.value == [false]
    when:
      bulk(lingWith([RoleType.READ, RoleType.LOCK]), update.locked(true))
    then:
      stored(key).locked
    where:
      [kind, loaded] << [['application', 'portfolio'], ['with history', 'without history']].combinations()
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

  def "with no history, a #kind strategy that was archived but is still attached is kept when it is sent back"() {
    given:
      def key = newFeature()
      def (uni, tofu) = [sharedStrategy(kind), sharedStrategy(kind)]
      bulk(everything(), shared(new FeatureValue().key(key).locked(false), kind, [instance(uni, 'uni'), instance(tofu, 'tofu')]))
    and: "archived without being detached from the values that use it, which archiving it through the API does"
      def archived = kind == 'application' ?
        db.find(DbApplicationRolloutStrategy, uni) : db.find(DbPortfolioRolloutStrategy, uni)
      archived.whenArchived = LocalDateTime.now()
      db.save(archived)
    when:
      bulk(lingWith([RoleType.READ, RoleType.CHANGE_VALUE]),
        shared(stored(key).id(null).value('orm'), kind, [instance(tofu, 'tofu'), instance(uni, 'uni')]))
      def attached = db.find(DbFeatureValue, stored(key).id)
        .with { kind == 'application' ? it.sharedRolloutStrategies : it.sharedPortfolioRolloutStrategies }
    then:
      stored(key).valueString == 'orm'
      attached.sort { it.sortOrder }.collect { [it.rolloutStrategy.id, it.value] } == [[tofu, 'tofu'], [uni, 'uni']]
    where:
      kind << ['application', 'portfolio']
  }

  def "with no history, a portfolio strategy that is archived or another portfolio's can't be newly attached"() {
    given:
      def key = newFeature()
      bulk(everything(), new FeatureValue().key(key).locked(false).valueString('tofu'))
      def (gone, uni) = [sharedStrategy('portfolio'), sharedStrategy('portfolio')]
      def archived = db.find(DbPortfolioRolloutStrategy, gone)
      archived.whenArchived = LocalDateTime.now()
      db.save(archived)
      def elsewhere = portfolioSqlApi.createPortfolio(new CreatePortfolio().name(ranName()).description('omu&co'), Opts.empty(), superuser)
      def foreign = new PortfolioRolloutStrategySqlApi(convertUtils, Mock(InternalFeatureApi))
        .createStrategy(elsewhere.id, new CreatePortfolioRolloutStrategy().name(ranName()), superPerson.id.id, Opts.empty()).id
    when:
      bulk(lingWith([RoleType.READ, RoleType.CHANGE_VALUE]),
        stored(key).id(null).portfolioStrategyInstances([instance(gone, 'chago'), instance(foreign, 'fiona'), instance(uni, 'uni')]))
    then:
      stored(key).portfolioStrategyInstances*.strategyId == [uni]
  }
}
