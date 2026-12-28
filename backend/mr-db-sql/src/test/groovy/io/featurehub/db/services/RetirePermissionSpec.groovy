package io.featurehub.db.services

import io.featurehub.db.api.FeatureApi
import io.featurehub.db.api.FillOpts
import io.featurehub.db.api.Opts
import io.featurehub.db.api.PersonFeaturePermission
import io.featurehub.db.messaging.FeatureMessagingParameter
import io.featurehub.db.messaging.FeatureMessagingPublisher
import io.featurehub.db.model.DbAcl
import io.featurehub.db.model.DbFeatureValue
import io.featurehub.db.model.DbFeatureValueVersion
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.DbServiceAccountEnvironment
import io.featurehub.db.publish.CacheSourceFeatureGroupApi
import io.featurehub.db.services.strategies.RolloutStrategyValidationUtils
import io.featurehub.mr.events.common.CacheSource
import io.featurehub.mr.model.ApplicationRoleType
import io.featurehub.mr.model.CreateApplicationRolloutStrategy
import io.featurehub.mr.model.CreateEnvironment
import io.featurehub.mr.model.CreateEnvironmentPolicy
import io.featurehub.mr.model.CreateFeature
import io.featurehub.mr.model.CreateGroup
import io.featurehub.mr.model.CreatePortfolioRolloutStrategy
import io.featurehub.mr.model.CreateServiceAccount
import io.featurehub.mr.model.EnvironmentGroupRole
import io.featurehub.mr.model.FeatureValue
import io.featurehub.mr.model.FeatureValueType
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.RoleType
import io.featurehub.mr.model.RolloutStrategy
import io.featurehub.mr.model.RolloutStrategyInstance
import io.featurehub.mr.model.ServiceAccount
import io.featurehub.mr.model.ServiceAccountPermission
import io.featurehub.mr.model.UpdateGroup

/**
 * CHANGE_VALUE allows setting values and retiring, SET_VALUE only the first, and RETIRE only the second. An update that
 * doesn't say whether the value is retired leaves that as it is.
 */
class RetirePermissionSpec extends Base3Spec {
  static final HISTORY = ['with history', 'without history']
  static final CHANGE = [RoleType.CHANGE_VALUE]
  static final SET = [RoleType.SET_VALUE]
  static final RETIRE = [RoleType.RETIRE]
  static final BOTH = [RoleType.SET_VALUE, RoleType.RETIRE]

  FeatureSqlApi features
  List<FeatureMessagingParameter> messages
  Person ling

  def setup() {
    messages = []
    def publisher = Stub(FeatureMessagingPublisher) {
      publish(_, _) >> { args -> messages.add(args[0] as FeatureMessagingParameter) }
    }
    features = new FeatureSqlApi(convertUtils, new RolloutStrategyValidationUtils(), Mock(CacheSourceFeatureGroupApi),
      new UpdateFeatureApiImpl(convertUtils, Mock(CacheSource), publisher))

    def dbLing = new DbPerson.Builder().email("ling-${ranName()}@omu.co".toLowerCase()).name('Lingling Kwong').build()
    db.save(dbLing)
    ling = convertUtils.toPerson(dbLing)
  }

  PersonFeaturePermission lingWith(List<RoleType> roles) {
    return new PersonFeaturePermission(ling, ([RoleType.READ] + roles) as Set<RoleType>)
  }

  PersonFeaturePermission everything() {
    return new PersonFeaturePermission.Builder().person(superPerson)
      .roles(RoleType.values().toList().toSet()).appRoles(ApplicationRoleType.values().toList().toSet()).build()
  }

  /** a string feature with a value and one of each kind of strategy */
  String feature(Map start = [:]) {
    def key = newFeature()
    def app = new ApplicationRolloutStrategySqlApi(convertUtils, Mock(InternalFeatureApi))
      .createStrategy(app1.id, new CreateApplicationRolloutStrategy().name(ranName()), superPerson.id.id, Opts.empty()).id
    def shared = new PortfolioRolloutStrategySqlApi(convertUtils, Mock(InternalFeatureApi))
      .createStrategy(portfolio.id, new CreatePortfolioRolloutStrategy().name(ranName()), superPerson.id.id, Opts.empty()).id
    save(everything(), stored(key).value('tofu').locked(start.locked == true).retired(start.retired == true)
      .rolloutStrategies([new RolloutStrategy().id('omu1').name('chago').percentage(1000000).value('uni')])
      .rolloutStrategyInstances([new RolloutStrategyInstance().strategyId(app).value('uni')])
      .portfolioStrategyInstances([new RolloutStrategyInstance().strategyId(shared).value('uni')]))
    messages.clear()
    return key
  }

  String newFeature(UUID appId = app1.id) {
    def key = ranName()
    applicationSqlApi.createApplicationFeature(appId,
      new CreateFeature().name(key).key(key).valueType(FeatureValueType.STRING).description('kwong pastry'), superPerson, Opts.empty())
    return key
  }

  FeatureValue stored(String key, UUID envId = env1.id) {
    return features.getFeatureValueForEnvironment(envId, key, Opts.empty())
  }

  /** the value as it was read. Without its id, there is no history to compare it with */
  FeatureValue read(String key, String loaded = 'with history') {
    return loaded == 'with history' ? stored(key) : stored(key).id(null)
  }

  FeatureValue save(PersonFeaturePermission person, FeatureValue fv, UUID envId = env1.id) {
    return features.updateFeatureValueForEnvironment(envId, fv.key, fv, person)
  }

  static final CHANGES = [
    'the value'               : { FeatureValue fv -> fv.value('juad') },
    'its own strategy'        : { FeatureValue fv -> fv.rolloutStrategies[0].value('juad'); fv },
    'an application strategy' : { FeatureValue fv -> fv.rolloutStrategyInstances[0].value('juad'); fv },
    'a portfolio strategy'    : { FeatureValue fv -> fv.portfolioStrategyInstances[0].value('juad'); fv },
  ]

  static List served(FeatureValue fv) {
    return [fv.value, fv.rolloutStrategies[0].value, fv.rolloutStrategyInstances[0].value, fv.portfolioStrategyInstances[0].value]
  }

  def "with #roles, changing #what is #outcome (#loaded)"() {
    given:
      def key = feature()
    when:
      def refused = refusal { save(lingWith(roles), CHANGES[what](read(key, loaded))) }
    then:
      refused == (outcome == 'refused' ? FeatureApi.NoAppropriateRole : null)
      served(stored(key)).count('juad') == (outcome == 'refused' ? 0 : 1)
      !stored(key).retired
    where:
      [who, what, loaded] << [[[CHANGE, 'saved'], [SET, 'saved'], [BOTH, 'saved'], [RETIRE, 'refused']],
                              CHANGES.keySet().toList(), HISTORY].combinations()
      roles = who[0]
      outcome = who[1]
  }

  def "with #roles, changing retired from #was is #outcome, sending the rest back as it was read (#loaded)"() {
    given:
      def key = feature(retired: was)
    when:
      def refused = refusal { save(lingWith(roles), read(key, loaded).retired(!was)) }
    then:
      refused == (outcome == 'refused' ? FeatureApi.NoAppropriateRole : null)
      stored(key).retired == (outcome == 'refused' ? was : !was)
      served(stored(key)) == ['tofu', 'uni', 'uni', 'uni']
    where:
      [who, was, loaded] << [[[CHANGE, 'saved'], [SET, 'refused'], [BOTH, 'saved'], [RETIRE, 'saved'],
                              [[RoleType.LOCK, RoleType.UNLOCK], 'refused']], [true, false], HISTORY].combinations()
      roles = who[0]
      outcome = who[1]
  }

  def "with #roles, doing both at once is #outcome, and neither half is saved if it is refused (#loaded)"() {
    given:
      def key = feature()
    when:
      def refused = refusal { save(lingWith(roles), read(key, loaded).retired(true).value('juad')) }
    then:
      refused == (outcome == 'refused' ? FeatureApi.NoAppropriateRole : null)
      with(stored(key)) {
        retired == (outcome == 'saved')
        value == (outcome == 'saved' ? 'juad' : 'tofu')
      }
    where:
      [who, loaded] << [[[CHANGE, 'saved'], [BOTH, 'saved'], [SET, 'refused'], [RETIRE, 'refused']], HISTORY].combinations()
      roles = who[0]
      outcome = who[1]
  }

  def "with #roles, #what on a locked value is refused, and allowed when it is unlocked in the same update (#loaded)"() {
    given:
      def key = feature(locked: true)
      def change = what == 'retiring' ? { FeatureValue fv -> fv.retired(true) } : CHANGES['the value']
    expect:
      refusal { save(lingWith(roles), change(read(key, loaded))) } == FeatureApi.LockedException
      refusal { save(lingWith(roles), change(read(key, loaded)).locked(false)) } == FeatureApi.NoAppropriateRole
      refusal { save(lingWith(roles + RoleType.UNLOCK), change(read(key, loaded)).locked(false)) } == null
      stored(key).retired == (what == 'retiring')
      stored(key).value == (what == 'retiring' ? 'tofu' : 'juad')
    where:
      [who, loaded] << [[[SET, 'setting'], [RETIRE, 'retiring']], HISTORY].combinations()
      roles = who[0]
      what = who[1]
  }

  def "an update that leaves retired out needs only SET_VALUE, keeps it #was, and reports no change to it (#loaded)"() {
    given:
      def key = feature(retired: was)
    when:
      def saved = save(lingWith(SET), read(key, loaded).retired(null).value('juad'))
    then:
      saved.retired == was
      stored(key).retired == was
      stored(key).value == 'juad'
      messages.size() == 1
      !messages[0].retiredUpdate.hasChanged
    where:
      [was, loaded] << [[true, false], HISTORY].combinations()
  }

  def "a change to retired from #was is reported with what it was (#loaded)"() {
    given:
      def key = feature(retired: was)
    when:
      save(lingWith(RETIRE), read(key, loaded).retired(!was))
    then:
      messages.size() == 1
      with(messages[0].retiredUpdate) {
        hasChanged
        updated == !was
        previous == was
      }
    where:
      [was, loaded] << [[true, false], HISTORY].combinations()
  }

  def "sending back a retired value with no history as it was read reports no change to retired"() {
    given:
      def key = feature(retired: true)
    when:
      save(lingWith(SET), read(key, 'without history').value('juad'))
    then:
      messages.size() == 1
      !messages[0].retiredUpdate.hasChanged
  }

  def "the first change, with #roles, to a #start value that starts locked #lock and retired #retire: #outcome"() {
    given: "an environment whose policy says how values start"
      def policy = new EnvironmentPolicySqlApi(convertUtils).create(portfolio.id, new CreateEnvironmentPolicy()
        .name("policy " + ranName()).lockDefault(lock).retireDefault(retire), superPerson)
      def envId = environmentSqlApi.create(new CreateEnvironment().name("isaan " + ranName()).description("isaan")
        .policyId(policy.id), app1.id, superPerson).id
      def key = newFeature()
    and:
      if (start == 'missing') {
        def made = db.find(DbFeatureValue).where().eq("feature.key", key).eq("environment.id", envId).findOne()
        db.find(DbFeatureValueVersion).where().eq("id.id", made.id).delete()
        db.find(DbFeatureValue).where().idEq(made.id).delete()
      }
    when:
      def refused = refusal { save(lingWith(roles), change(new FeatureValue().key(key).locked(lock)), envId) }
    then:
      refused == outcome
      with(stored(key, envId)) {
        locked == lock
        retired == isRetired
        value == (sets && outcome == null ? 'juad' : null)
      }
    where:
      [scenario, start] << [[
        // roles, starts locked, starts retired, the change, does it set a value, outcome, retired afterwards
        [SET, false, false, { it.value('juad') }, true, null, false],
        [SET, false, true, { it.value('juad') }, true, null, true],
        [SET, false, true, { it.value('juad').retired(false) }, true, FeatureApi.NoAppropriateRole, true],
        [SET, true, false, { it.value('juad') }, true, FeatureApi.LockedException, false],
        [RETIRE, false, false, { it.retired(true) }, false, null, true],
        [RETIRE, false, true, { it.retired(false) }, false, null, false],
        [RETIRE, false, false, { it.value('juad') }, true, FeatureApi.NoAppropriateRole, false],
        [RETIRE, true, false, { it.retired(true) }, false, FeatureApi.LockedException, false],
        [CHANGE, false, true, { it.value('juad').retired(false) }, true, null, false],
        [BOTH, false, true, { it.value('juad').retired(false) }, true, null, false],
      ], ['new', 'missing']].combinations()
      (roles, lock, retire, change, sets, outcome, isRetired) = scenario
  }

  def "the same is asked of every feature when an environment's are updated together"() {
    given:
      def keys = [feature(), feature(retired: true)]
      def all = { List<RoleType> roles, Closure change ->
        refusal { features.updateAllFeatureValuesForEnvironment(env1.id, keys.collect { change(stored(it)) }, lingWith(roles), Opts.empty()) }
      }
    expect:
      all(RETIRE) { it.value('juad') } == FeatureApi.NoAppropriateRole
      all(SET) { it.retired(!it.retired) } == FeatureApi.NoAppropriateRole
      all(SET) { it.retired(null).value('juad') } == null
      keys.collect { stored(it).value } == ['juad', 'juad']
      keys.collect { stored(it).retired } == [false, true]
      all(RETIRE) { it.retired(!it.retired) } == null
      keys.collect { stored(it).retired } == [true, false]
  }

  def "saving a feature across environments asks each environment's own roles"() {
    given: "ling may set values in one, and retire in the other"
      def other = environmentSqlApi.create(new CreateEnvironment().name("khon kaen " + ranName()).description("x"), app1.id, superPerson).id
      def key = feature()
      def group = groupSqlApi.createGroup(portfolio.id, new CreateGroup().name(ranName()), superPerson)
      groupSqlApi.addPersonsToGroup(group.id, [ling.id.id], superuser, Opts.empty())
      groupSqlApi.updateGroup(group.id, new UpdateGroup().version(groupSqlApi.getGroup(group.id, Opts.empty(), superPerson).version)
        .environmentRoles([new EnvironmentGroupRole().environmentId(env1.id).roles(SET),
                           new EnvironmentGroupRole().environmentId(other).roles(RETIRE)]),
        app1.id, false, true, superuser, Opts.empty())
      def across = { FeatureValue here, FeatureValue there ->
        refusal {
          features.updateAllFeatureValuesByApplicationForKey(app1.id, key,
            [here.environmentId(env1.id), there.environmentId(other)], ling, Opts.empty())
        }
      }
    expect:
      across(stored(key).retired(true), stored(key, other)) == FeatureApi.NoAppropriateRole
      across(stored(key), stored(key, other).value('juad')) == FeatureApi.NoAppropriateRole
      across(stored(key).value('juad'), stored(key, other).retired(true)) == null
      stored(key).value == 'juad'
      !stored(key).retired
      stored(key, other).retired
      stored(key, other).value == null
  }

  def "a feature with no value yet is answered as not retired"() {
    expect:
      convertUtils.toFeatureValue(db.find(io.featurehub.db.model.DbApplicationFeature).where().eq("key", newFeature()).findOne(),
        null, Opts.empty()).retired == false
  }

  def "a group and a service account keep #roles as they were given"() {
    given:
      def group = groupSqlApi.createGroup(portfolio.id, new CreateGroup().name(ranName()), superPerson)
      groupSqlApi.updateGroup(group.id, new UpdateGroup().version(group.version)
        .environmentRoles([new EnvironmentGroupRole().environmentId(env1.id).roles(roles)]), app1.id, false, true, superuser, Opts.empty())
      groupSqlApi.addPersonsToGroup(group.id, [ling.id.id], superuser, Opts.empty())
      def account = account(roles)
    expect:
      groupSqlApi.getGroup(group.id, Opts.opts(FillOpts.Acls), superPerson).environmentRoles
        .find { it.environmentId == env1.id }.roles.toSet() == ([RoleType.READ] + roles).toSet()
      environmentSqlApi.personRoles(ling, env1.id).environmentRoles == ([RoleType.READ] + roles).toSet()
      db.find(DbServiceAccountEnvironment).where().eq("serviceAccount.id", account.id).findOne().permissions
        .split(',').toList().containsAll(roles*.value)
    where:
      roles << [SET, RETIRE, BOTH]
  }

  static final NO_READ = [SET, RETIRE, BOTH, CHANGE, [RoleType.LOCK], [RoleType.EXTENDED_DATA]]

  def "a service account given #roles without READ is stored with it, when it is created and when it is updated"() {
    given:
      def created = account(roles)
      def updated = account([RoleType.UNLOCK])
      def added = account([])
      def give = { ServiceAccount sa ->
        serviceAccounts().update(sa.id, superPerson, new ServiceAccount().id(sa.id).version(sa.version).name(sa.name)
          .permissions([new ServiceAccountPermission().environmentId(env1.id).permissions(roles)]), app1.id, Opts.empty(), portfolio.id)
      }
    when:
      give(updated)
      db.find(DbServiceAccountEnvironment).where().eq("serviceAccount.id", added.id).delete()
      give(added)
    then:
      [created, updated, added].collect { storedFor(it) } == [([RoleType.READ] + roles)*.value.toSet()] * 3
    where:
      roles << NO_READ
  }

  def "a service account given no roles is not given READ"() {
    expect:
      storedFor(account([])) == [] as Set
  }

  def "a group given #roles without READ is stored with it, when they are added and when they are updated"() {
    given:
      def group = groupSqlApi.createGroup(portfolio.id, new CreateGroup().name(ranName()), superPerson)
      def give = { List<RoleType> given ->
        groupSqlApi.updateGroup(group.id, new UpdateGroup().version(groupSqlApi.getGroup(group.id, Opts.empty(), superPerson).version)
          .environmentRoles([new EnvironmentGroupRole().environmentId(env1.id).roles(given)]), app1.id, false, true, superuser, Opts.empty())
        def acl = db.find(DbAcl).where().eq("group.id", group.id).eq("environment.id", env1.id).findOne()
        return acl == null ? null : acl.roles.split(',').toList().toSet()
      }
      def expected = ([RoleType.READ] + roles)*.name().toSet()
    expect:
      give(roles) == expected
      give([RoleType.UNLOCK]) == ['READ', 'UNLOCK'] as Set
      give(roles) == expected
      give([]) == null
    where:
      roles << NO_READ
  }

  Set<String> storedFor(ServiceAccount sa) {
    return db.find(DbServiceAccountEnvironment).where().eq("serviceAccount.id", sa.id).findOne().permissions
      .split(',').findAll { it }.toSet()
  }

  ServiceAccountSqlApi serviceAccounts() {
    return new ServiceAccountSqlApi(convertUtils, Mock(CacheSource), archiveStrategy,
      new PersonSqlApi(db, convertUtils, archiveStrategy, Mock(InternalGroupSqlApi)))
  }

  def account(List<RoleType> roles) {
    return serviceAccounts().create(portfolio.id, superPerson, new CreateServiceAccount().name(ranName()).description("orm")
      .permissions([new ServiceAccountPermission().environmentId(env1.id).permissions(roles)]), Opts.empty())
  }

  def "someone with #held #sees the API keys of a service account that has #has"() {
    given:
      def env = new DbServiceAccountEnvironment.Builder()
        .environment(db.find(io.featurehub.db.model.DbEnvironment, env1.id))
        .serviceAccount(new io.featurehub.db.model.DbServiceAccount(dbSuperPerson, dbSuperPerson, 'chago', null, 'server', 'client*', null))
        .permissions(has*.value.join(',')).build()
    when:
      def permission = convertUtils.toServiceAccountPermission(env, ([RoleType.READ] + held).toSet(), true, Opts.opts(FillOpts.SdkURL, FillOpts.ServiceAccountPermissionFilter))
    then:
      (permission.sdkUrlClientEval != null) == (sees == 'sees')
      (permission.sdkUrlServerEval != null) == (sees == 'sees')
    where:
      held   | has    || sees
      CHANGE | CHANGE || 'sees'
      CHANGE | SET    || 'sees'
      CHANGE | RETIRE || 'sees'
      CHANGE | BOTH   || 'sees'
      BOTH   | CHANGE || 'sees'
      BOTH   | SET    || 'sees'
      SET    | SET    || 'sees'
      SET    | CHANGE || 'does not see'
      SET    | RETIRE || 'does not see'
      SET    | BOTH   || 'does not see'
      RETIRE | RETIRE || 'sees'
      RETIRE | CHANGE || 'does not see'
      RETIRE | SET    || 'does not see'
      CHANGE | [RoleType.LOCK] || 'does not see'
  }

  /** the class of what [action] is refused with, or null if it isn't */
  static Class refusal(Closure action) {
    try {
      action()
      return null
    } catch (FeatureApi.NoAppropriateRole | FeatureApi.LockedException e) {
      return e.class
    }
  }
}
