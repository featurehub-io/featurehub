package io.featurehub.db.scheduledrollout

import groovy.transform.CompileStatic
import io.featurehub.db.api.FillOpts
import io.featurehub.db.api.Opts
import io.featurehub.db.api.PersonFeaturePermission
import io.featurehub.db.api.ScheduledRolloutApi
import io.featurehub.db.messaging.FeatureMessagingParameter
import io.featurehub.db.messaging.FeatureMessagingPublisher
import io.featurehub.db.model.DbFeatureValue
import io.featurehub.db.model.DbFeatureValueVersion
import io.featurehub.db.model.DbNotification
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.DbScheduledRollout
import io.featurehub.db.model.DbScheduledRolloutChange
import io.featurehub.db.model.DbScheduledRolloutLog
import io.featurehub.db.model.DbScheduledRolloutTick
import io.featurehub.db.model.query.QDbFeatureGroupFeature
import io.featurehub.db.model.query.QDbFeatureValue
import io.featurehub.db.model.query.QDbFeatureValueVersion
import io.featurehub.db.model.query.QDbNotification
import io.featurehub.db.model.query.QDbScheduledRollout
import io.featurehub.db.model.query.QDbScheduledRolloutChange
import io.featurehub.db.model.query.QDbScheduledRolloutLog
import io.featurehub.db.model.query.QDbScheduledRolloutTick
import io.featurehub.db.publish.CacheSourceFeatureGroupSqlApi
import io.featurehub.db.services.AfterCommit
import io.featurehub.db.services.ApplicationRolloutStrategySqlApi
import io.featurehub.db.services.Base3Spec
import io.featurehub.db.services.FeatureGroupSqlApi
import io.featurehub.db.services.InternalFeatureSqlApi
import io.featurehub.db.services.PersonSqlApi
import io.featurehub.db.services.PortfolioRolloutStrategySqlApi
import io.featurehub.db.services.UpdateFeatureApi
import io.featurehub.db.services.UpdateFeatureApiImpl
import io.featurehub.jersey.config.CacheJsonMapper
import io.featurehub.mr.events.common.CacheSource
import io.featurehub.mr.model.CreateApplicationRolloutStrategy
import io.featurehub.mr.model.CreateFeature
import io.featurehub.mr.model.CreateGroup
import io.featurehub.mr.model.CreatePortfolioRolloutStrategy
import io.featurehub.mr.model.CreateScheduledRollout
import io.featurehub.mr.model.EnvironmentGroupRole
import io.featurehub.mr.model.Feature
import io.featurehub.mr.model.FeatureGroup
import io.featurehub.mr.model.FeatureGroupCreate
import io.featurehub.mr.model.FeatureGroupUpdateFeature
import io.featurehub.mr.model.FeatureValue
import io.featurehub.mr.model.FeatureValueType
import io.featurehub.mr.model.GroupRolloutStrategy
import io.featurehub.mr.model.ResumeScheduledRollout
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.RoleType
import io.featurehub.mr.model.RolloutStrategy
import io.featurehub.mr.model.RolloutStrategyInstance
import io.featurehub.mr.model.ScheduledRollout
import io.featurehub.mr.model.ScheduledRolloutFeatureValueConfig
import io.featurehub.mr.model.ScheduledRolloutPercentageChange
import io.featurehub.mr.model.ScheduledRolloutStep
import io.featurehub.mr.model.ScheduledRolloutStepBack
import io.featurehub.mr.model.ScheduledRolloutStepBackItem
import io.featurehub.mr.model.ScheduledRolloutStepBackOverwrite
import io.featurehub.mr.model.ScheduledRolloutTargetConfig
import io.featurehub.mr.model.ScheduledRolloutTargetType
import io.featurehub.mr.model.ScheduledRolloutValueChange
import io.featurehub.mr.model.UpdateGroup
import io.featurehub.mr.model.UpdateScheduledRollout
import kotlin.Unit
import org.apache.commons.lang3.RandomStringUtils

import java.lang.reflect.InvocationHandler
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

/** Somewhere to run scheduled rollouts, at whatever time a test says it is */
abstract class ScheduledRolloutSpecification extends Base3Spec {
  static class TestClock implements ScheduledRolloutClock {
    Instant at
    @Override Instant now() { at }
  }

  /** a host of several organisations, that says what it is told to about them */
  static class TestOrganisations implements ScheduledRolloutOrganisations {
    Set<UUID> inactive = []
    Set<UUID> disabledPeople = []
    boolean setsPollInterval = true
    List<UUID> organisations = []
    final ThreadLocal<UUID> current = new ThreadLocal<>()

    @Override <T> T within(UUID organisationId, kotlin.jvm.functions.Function0<? extends T> work) {
      def before = current.get()
      current.set(organisationId)
      try {
        return work.invoke()
      } finally {
        current.set(before)
      }
    }
    @Override boolean isOrganisationActive(UUID organisationId) { !(organisationId in inactive) }
    @Override boolean isPersonActive(DbPerson person, UUID organisationId) { !(person.id in disabledPeople) }
    @Override List<UUID> organisationIds() { organisations }
    @Override boolean getOrganisationSetsPollInterval() { setsPollInterval }
  }

  /** lets a test do something just before, or just after, a change is saved in its transaction */
  static class WatchedUpdates implements InvocationHandler {
    UpdateFeatureApi updates
    Closure before = { DbFeatureValue fv -> }
    Closure after = { DbFeatureValue fv -> }

    UpdateFeatureApi watched() {
      Proxy.newProxyInstance(UpdateFeatureApi.classLoader, [UpdateFeatureApi] as Class[], this) as UpdateFeatureApi
    }

    @Override
    Object invoke(Object proxy, Method method, Object[] args) {
      def changing = method.name == "updateFeatureValueInCallersTransaction"
      try {
        if (changing) before(args[2])
        def result = method.invoke(updates, args)
        if (changing) after(args[2])
        return result
      } catch (InvocationTargetException e) {
        throw e.cause
      }
    }
  }

  static final Set<RoleType> ALL_ROLES = [RoleType.READ, RoleType.CHANGE_VALUE, RoleType.UNLOCK, RoleType.LOCK] as Set<RoleType>

  Instant start
  TestClock clock
  TestOrganisations organisations
  ScheduledRolloutSettings settings
  ScheduledRolloutPermissions permissions
  ScheduledRolloutFeatureValues featureValues
  ScheduledRolloutConfiguration configuration
  ScheduledRolloutConverter converter
  ScheduledRolloutCopies copies
  ScheduledRolloutPulls pulls
  ScheduledRolloutRelocker relocker
  ScheduledRolloutNotices notices
  ScheduledRolloutExecutor executor
  ScheduledRolloutStepBacks stepBacks
  ScheduledRolloutMaintenance maintenance
  ScheduledRolloutSqlApi api

  CacheSource publishes
  FeatureMessagingPublisher webhooks
  UpdateFeatureApiImpl updateApi
  WatchedUpdates updates
  /** does something once a feature value's change has committed */
  Closure afterPublish = { UUID fvId -> }
  FeatureGroupSqlApi groupApi
  ApplicationRolloutStrategySqlApi appStrategyApi
  PortfolioRolloutStrategySqlApi portfolioStrategyApi
  PersonSqlApi personSqlApi
  /** the feature values sent to Edge, and the webhooks sent */
  List<UUID> published
  List<FeatureMessagingParameter> sent

  DbPerson ling
  Feature feature

  def setup() {
    published = Collections.synchronizedList([])
    sent = Collections.synchronizedList([])
    publishes = Mock()
    publishes.publishFeatureChange(_ as DbFeatureValue) >> { DbFeatureValue fv ->
      AfterCommit.INSTANCE.run {
        published.add(fv.id)
        afterPublish(fv.id)
        return Unit.INSTANCE
      }
    }
    webhooks = Mock()
    webhooks.publish(_, _) >> { FeatureMessagingParameter param, UUID orgId -> sent.add(param) }

    start = Instant.now().truncatedTo(ChronoUnit.MINUTES).plus(1, ChronoUnit.DAYS)
    clock = new TestClock(at: start)
    organisations = new TestOrganisations(organisations: [org.id])
    settings = new ScheduledRolloutSettings()
    updateApi = new UpdateFeatureApiImpl(convertUtils, publishes, webhooks)
    updates = new WatchedUpdates(updates: updateApi)
    def internalApi = new InternalFeatureSqlApi(convertUtils, publishes, webhooks)
    groupApi = new FeatureGroupSqlApi(convertUtils, publishes, internalApi, archiveStrategy, new CacheSourceFeatureGroupSqlApi(), webhooks)
    appStrategyApi = new ApplicationRolloutStrategySqlApi(convertUtils, internalApi)
    portfolioStrategyApi = new PortfolioRolloutStrategySqlApi(convertUtils, internalApi)
    personSqlApi = new PersonSqlApi(db, convertUtils, archiveStrategy, groupSqlApi)

    permissions = new ScheduledRolloutPermissions(convertUtils, environmentSqlApi, organisations)
    featureValues = new ScheduledRolloutFeatureValues(convertUtils, updates.watched())
    configuration = new ScheduledRolloutConfiguration(featureValues, settings)
    converter = new ScheduledRolloutConverter(convertUtils, permissions, settings, clock)
    copies = new ScheduledRolloutCopies(permissions, converter)
    pulls = new ScheduledRolloutPulls(copies, converter, clock)
    relocker = new ScheduledRolloutRelocker(permissions, featureValues, clock)
    notices = new ScheduledRolloutNotices(permissions, organisations)
    executor = newExecutor()
    stepBacks = new ScheduledRolloutStepBacks(permissions, featureValues, converter, clock)
    maintenance = new ScheduledRolloutMaintenance(organisations, permissions, stepBacks, relocker, notices, converter, clock, settings)
    api = new ScheduledRolloutSqlApi(convertUtils, permissions, configuration, converter, executor, stepBacks, relocker, notices, clock, copies, pulls)

    ling = person("Lingling Kwong")
    feature = newFeature()
  }

  /** another server */
  ScheduledRolloutExecutor newExecutor() {
    new ScheduledRolloutExecutor(organisations, permissions, featureValues, relocker, notices, clock, settings)
  }

  // ---- people

  private Map<UUID, UUID> groups = [:]

  DbPerson person(String name, Set<RoleType> roles = ALL_ROLES) {
    // digits, as people are searched for by email too, and random letters can have what is searched for in them
    def email = "${name.toLowerCase().replace(' ', '')}-${RandomStringUtils.secure().nextNumeric(10)}@mailinator.com".toString()
    def person = new DbPerson.Builder().email(email).name(name).build()
    db.save(person)
    def group = groupSqlApi.createGroup(portfolio.id, new CreateGroup().name(ranName()), superPerson)
    groupSqlApi.addPersonsToGroup(group.id, [person.id], superuser, Opts.empty())
    groups[person.id] = group.id
    setRoles(person, roles)
    return person
  }

  void setRoles(DbPerson person, Set<RoleType> roles, UUID environmentId = env1.id) {
    def group = groups[person.id]
    groupSqlApi.updateGroup(group, new UpdateGroup().version(groupSqlApi.getGroup(group, Opts.empty(), superPerson).version)
      .environmentRoles([new EnvironmentGroupRole().environmentId(environmentId).roles(roles.toList())]), app1.id, false, true,
      superuser, Opts.empty())
  }

  // ---- features

  Feature newFeature(FeatureValueType type = FeatureValueType.STRING, boolean locked = false) {
    def key = "kwong_" + ranName()
    def f = applicationSqlApi.createApplicationFeature(app1.id,
      new CreateFeature().name(key).description("kwong pastry").key(key).valueType(type), superPerson, Opts.empty()).find { it.key == key }
    if (fv(f).locked != locked) change(f) { it.locked(locked) }
    return f
  }

  /** changes a feature value as someone using the Admin UI does */
  void change(Feature f, Person by = superPerson, Closure how) {
    def existing = fv(f)
    // a copy, as one that comes from a browser is
    def mapper = CacheJsonMapper.mapper
    def value = mapper.readValue(mapper.writeValueAsString(
      convertUtils.toFeatureValue(existing, Opts.opts(FillOpts.RolloutStrategies))), FeatureValue)
    how(value)
    updateApi.onlyUpdateFeatureValueForEnvironment(value,
      new PersonFeaturePermission(by, ALL_ROLES), existing, true, true)
  }

  /** gives a feature a strategy, and says what its id is */
  String inline(Feature f, String name, Integer percentage, Object value) {
    change(f) { FeatureValue v ->
      v.rolloutStrategies = (v.rolloutStrategies ?: []) + [new RolloutStrategy().name(name).percentage(percentage).value(value)]
    }
    return fv(f).rolloutStrategies.find { it.name == name }.id
  }

  UUID appStrategy(Feature f, Object value, Integer override = null) {
    def strategy = appStrategyApi.createStrategy(app1.id,
      new CreateApplicationRolloutStrategy().name("isaan " + ranName()).percentage(100000).disabled(false).attributes([]), superuser, Opts.empty())
    change(f) { FeatureValue v ->
      v.rolloutStrategyInstances = (v.rolloutStrategyInstances ?: []) +
        [new RolloutStrategyInstance().strategyId(strategy.id).value(value).percentageOverride(override)]
    }
    return strategy.id
  }

  UUID portfolioStrategy(Feature f, Object value, Integer override = null) {
    def strategy = portfolioStrategyApi.createStrategy(portfolio.id,
      new CreatePortfolioRolloutStrategy().name("uni " + ranName()).percentage(100000).disabled(false).attributes([]), superuser, Opts.empty())
    change(f) { FeatureValue v ->
      v.portfolioStrategyInstances = (v.portfolioStrategyInstances ?: []) +
        [new RolloutStrategyInstance().strategyId(strategy.id).value(value).percentageOverride(override)]
    }
    return strategy.id
  }

  FeatureGroup featureGroup(Feature f, Object value) {
    groupApi.createGroup(app1.id, superPerson, new FeatureGroupCreate().name("fwend " + ranName()).environmentId(env1.id)
      .features([new FeatureGroupUpdateFeature().id(f.id).value(value)])
      .strategies([new GroupRolloutStrategy().name("isaan").percentage(200000)]))
  }

  @CompileStatic
  DbFeatureValue fv(Feature f) {
    return new QDbFeatureValue().environment.id.eq(env1.id).feature.id.eq(f.id).findOne()
  }

  @CompileStatic
  List<DbFeatureValueVersion> history(Feature f) {
    return new QDbFeatureValueVersion().id.id.eq(fv(f).id).orderBy().id.version.asc().findList()
  }

  @CompileStatic
  static void setGroupValue(UUID groupId, Feature f, String value) {
    def member = new QDbFeatureGroupFeature().key.group.eq(groupId).key.feature.eq(f.id).findOne()
    member.value = value
    member.save()
  }

  @CompileStatic
  static String groupValue(UUID groupId, Feature f) {
    return new QDbFeatureGroupFeature().key.group.eq(groupId).key.feature.eq(f.id).findOne().value
  }

  // ---- scheduled rollouts

  OffsetDateTime at(int minutes) { start.plus(minutes, ChronoUnit.MINUTES).atOffset(ZoneOffset.UTC) }

  ScheduledRolloutStep toPercentage(int minutes, Integer percentage) {
    new ScheduledRolloutStep().at(at(minutes)).percentage(new ScheduledRolloutPercentageChange().set(percentage))
  }

  ScheduledRolloutStep toValue(int minutes, Object value) {
    new ScheduledRolloutStep().at(at(minutes)).value(new ScheduledRolloutValueChange().set(value))
  }

  static ScheduledRolloutTargetConfig target(ScheduledRolloutTargetType type, Object ref, ScheduledRolloutStep... steps) {
    new ScheduledRolloutTargetConfig().type(type).strategyRef(ref?.toString()).steps(steps.toList())
  }

  static ScheduledRolloutTargetConfig byDefault(ScheduledRolloutStep... steps) {
    target(ScheduledRolloutTargetType.FV_DEFAULT, null, steps)
  }

  ScheduledRolloutFeatureValueConfig covering(Feature f, ScheduledRolloutTargetConfig... targets) {
    new ScheduledRolloutFeatureValueConfig().featureValueId(fv(f).id).targets(targets.toList())
  }

  /** the default value of [feature], at each of these minutes */
  ScheduledRolloutFeatureValueConfig values(Map<Integer, Object> values, Feature f = feature) {
    covering(f, byDefault(*values.collect { minutes, value -> toValue(minutes, value) }))
  }

  ScheduledRollout draft(List<ScheduledRolloutFeatureValueConfig> config, DbPerson by = ling) {
    api.create(env1.id, new CreateScheduledRollout().name("Always Wonder").timeZone("Asia/Bangkok").featureValues(config), by.id)
  }

  ScheduledRollout enabled(List<ScheduledRolloutFeatureValueConfig> config, DbPerson by = ling) {
    def draft = draft(config, by)
    api.enable(draft.id, draft.version, by.id)
  }

  ScheduledRollout get(ScheduledRollout r) { api.get(r.id, superuser) }

  ScheduledRollout update(ScheduledRollout r, List<ScheduledRolloutFeatureValueConfig> config, DbPerson by = ling) {
    api.update(r.id, new UpdateScheduledRollout().name(r.name).timeZone(r.timeZone).version(get(r).version).featureValues(config), by.id)
  }

  ScheduledRollout resume(ScheduledRollout r, boolean catchUp = false, DbPerson by = ling) {
    api.resume(r.id, new ResumeScheduledRollout().version(get(r).version).catchUp(catchUp), by.id)
  }

  ScheduledRollout stepBack(ScheduledRollout r, Integer minutes, DbPerson by = ling, List<UUID> unlock = [], List<ScheduledRolloutStepBackItem> overwrite = []) {
    api.stepBack(r.id, new ScheduledRolloutStepBack().version(get(r).version).toAt(minutes == null ? null : at(minutes))
      .unlock(unlock).overwriteConflicts(overwrite.collect { new ScheduledRolloutStepBackOverwrite().targetId(it.targetId).field(it.field) }), by.id)
  }

  /** what is due for a scheduled rollout that many minutes after the start, run in turn */
  ScheduledRollout runAt(ScheduledRollout r, int minutes, ScheduledRolloutExecutor with = executor) {
    clock.at = start.plus(minutes, ChronoUnit.MINUTES)
    return runDue(r, with)
  }

  ScheduledRollout runDue(ScheduledRollout r, ScheduledRolloutExecutor with = executor) {
    due(r.id, clock.at).each { with.run(it.id, it.organizationId) }
    return get(r)
  }

  void later(int seconds) { clock.at = clock.at.plus(Duration.ofSeconds(seconds)) }

  @CompileStatic
  static List<DbScheduledRolloutTick> due(UUID rolloutId, Instant now) {
    return new QDbScheduledRolloutTick().rollout.id.eq(rolloutId).doneAt.isNull().fireAt.le(now).orderBy().fireAt.asc().pointAt.asc().findList()
  }

  @CompileStatic
  static List<DbScheduledRolloutTick> ticks(ScheduledRollout r) {
    return new QDbScheduledRolloutTick().rollout.id.eq(r.id).orderBy().fireAt.asc().runNo.asc().findList()
  }

  @CompileStatic
  static DbScheduledRollout stored(ScheduledRollout r) { return new QDbScheduledRollout().id.eq(r.id).findOne() }

  @CompileStatic
  static List<DbScheduledRolloutChange> changes(ScheduledRollout r) {
    return new QDbScheduledRolloutChange().rollout.id.eq(r.id).orderBy().changeNo.asc().findList()
  }

  @CompileStatic
  static List<DbScheduledRolloutLog> logs(ScheduledRollout r) {
    return new QDbScheduledRolloutLog().tick.rollout.id.eq(r.id).orderBy().whenLogged.asc().findList()
  }

  @CompileStatic
  static List<DbNotification> notifications(ScheduledRollout r) {
    return new QDbNotification().subjectId.eq(r.id).findList()
  }

  /** open ones, as code and who they are for */
  static Set<String> told(ScheduledRollout r) {
    notifications(r).findAll { it.whenResolved == null }
      .collect { "${it.code - 'scheduled-rollout.'} ${it.person?.name ?: it.audience}".toString() } as Set
  }

  /** the codes something is refused for */
  static List<String> refusal(Closure what) {
    try {
      what()
      return []
    } catch (ScheduledRolloutApi.Refused e) {
      return e.reasons*.code*.name()
    }
  }
}
