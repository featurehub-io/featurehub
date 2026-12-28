package io.featurehub.db.services

import groovy.transform.CompileStatic
import io.featurehub.db.api.CopyStrategiesApi
import io.featurehub.db.api.Opts
import io.featurehub.db.api.PersonFeaturePermission
import io.featurehub.db.messaging.FeatureMessagingParameter
import io.featurehub.db.messaging.FeatureMessagingPublisher
import io.featurehub.db.model.DbFeatureGroup
import io.featurehub.db.model.DbFeatureValue
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.query.QDbFeatureGroup
import io.featurehub.db.model.query.QDbFeatureGroupFeature
import io.featurehub.db.model.query.QDbFeatureValue
import io.featurehub.db.model.query.QDbFeatureValueVersion
import io.featurehub.db.publish.CacheSourceFeatureGroupSqlApi
import io.featurehub.db.services.strategies.RolloutStrategyValidationUtils
import io.featurehub.mr.events.common.CacheSource
import io.featurehub.mr.model.CopiedStrategies
import io.featurehub.mr.model.CopyStrategies
import io.featurehub.mr.model.CopyStrategiesFeature
import io.featurehub.mr.model.CopyStrategiesGroup
import io.featurehub.mr.model.CopyStrategiesGroupFeature
import io.featurehub.mr.model.CopyStrategiesRefusalCode
import io.featurehub.mr.model.CopyStrategy
import io.featurehub.mr.model.CopyStrategyType
import io.featurehub.mr.model.CreateApplicationRolloutStrategy
import io.featurehub.mr.model.CreateEnvironment
import io.featurehub.mr.model.CreateFeature
import io.featurehub.mr.model.CreateGroup
import io.featurehub.mr.model.CreatePortfolioRolloutStrategy
import io.featurehub.mr.model.Environment
import io.featurehub.mr.model.EnvironmentGroupRole
import io.featurehub.mr.model.Feature
import io.featurehub.mr.model.FeatureGroup
import io.featurehub.mr.model.FeatureGroupCreate
import io.featurehub.mr.model.FeatureGroupUpdateFeature
import io.featurehub.mr.model.FeatureValue
import io.featurehub.mr.model.FeatureValueType
import io.featurehub.mr.model.GroupRolloutStrategy
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.RoleType
import io.featurehub.mr.model.RolloutStrategy
import io.featurehub.mr.model.RolloutStrategyAttribute
import io.featurehub.mr.model.RolloutStrategyAttributeConditional
import io.featurehub.mr.model.RolloutStrategyFieldType
import io.featurehub.mr.model.RolloutStrategyInstance
import io.featurehub.mr.model.UpdateGroup
import kotlin.Unit

class CopyStrategiesSpec extends Base3Spec {
  CopyStrategiesSqlApi api
  FeatureSqlApi features
  FeatureGroupSqlApi groups
  PersonFeaturePermission perms
  /** where strategies are copied to; they come from env1 */
  Environment production

  // what was told to Edge and to webhooks, once it was committed
  List<String> published
  List<FeatureMessagingParameter> sent

  def setup() {
    published = []
    sent = []
    CacheSource publishes = Mock()
    publishes.publishFeatureChange(_ as DbFeatureValue) >> { DbFeatureValue fv ->
      AfterCommit.INSTANCE.run {
        published.add(fv.feature.key)
        return Unit.INSTANCE
      }
    }
    FeatureMessagingPublisher webhooks = Mock()
    webhooks.publish(_, _) >> { FeatureMessagingParameter param, UUID orgId -> sent.add(param) }

    def groupStrategies = new CacheSourceFeatureGroupSqlApi()
    def validator = new RolloutStrategyValidationUtils()
    features = new FeatureSqlApi(convertUtils, validator, groupStrategies, updateFeatureApi)
    groups = new FeatureGroupSqlApi(convertUtils, cacheSource, internalFeatureApi, archiveStrategy, groupStrategies,
      featureMessagingCloudEventPublisher)
    api = new CopyStrategiesSqlApi(convertUtils, environmentSqlApi, new UpdateFeatureApiImpl(convertUtils, publishes, webhooks),
      validator, groupStrategies)
    perms = new PersonFeaturePermission(superPerson, RoleType.values().toList().toSet())
    if (!convertUtils.isPersonMemberOfPortfolioAdminGroup(portfolio.id, superPerson.id.id)) {
      def admins = groupSqlApi.createGroup(portfolio.id, new CreateGroup().name("admins " + ranName()).admin(true), superPerson)
      groupSqlApi.systemAddPersonsToGroup(admins.id, [superPerson.id.id], Opts.empty())
    }
    production = environmentSqlApi.create(new CreateEnvironment().name("production " + ranName()).description("isaan"), app1.id, superPerson)
  }

  Feature newFeature(FeatureValueType type = FeatureValueType.STRING) {
    def key = "kwong_" + ranName()
    def feature = applicationSqlApi.createApplicationFeature(app1.id,
      new CreateFeature().name(key).key(key).description("kwong pastry").valueType(type), superPerson, Opts.empty())
      .find { it.key == key }
    [env1, production].each { env -> change(env, feature) { it.locked(false) } }
    return feature
  }

  FeatureValue value(Environment env, Feature f) {
    return features.getFeatureValueForEnvironment(env.id, f.key, Opts.empty())
  }

  FeatureValue change(Environment env, Feature f, Closure how) {
    def fv = value(env, f)
    how(fv)
    return features.updateFeatureValueForEnvironment(env.id, f.key, fv, perms)
  }

  static RolloutStrategyAttribute isaan() {
    return new RolloutStrategyAttribute().conditional(RolloutStrategyAttributeConditional.EQUALS).fieldName("city")
      .values(["khon kaen"]).type(RolloutStrategyFieldType.STRING)
  }

  RolloutStrategy inline(Environment env, Feature f, String name, Object gives, Integer percentage = null, List attributes = []) {
    change(env, f) { FeatureValue fv ->
      fv.rolloutStrategies = (fv.rolloutStrategies ?: []) +
        [new RolloutStrategy().name(name).value(gives).percentage(percentage).attributes(attributes)]
    }
    return value(env, f).rolloutStrategies.find { it.name == name }
  }

  UUID applicationStrategy(Feature f, Object value, Integer override = null) {
    def id = new ApplicationRolloutStrategySqlApi(convertUtils, internalFeatureApi).createStrategy(app1.id,
      new CreateApplicationRolloutStrategy().name("omu " + ranName()).percentage(100000).disabled(false).attributes([]),
      superPerson.id.id, Opts.empty()).id
    change(env1, f) { it.rolloutStrategyInstances = [new RolloutStrategyInstance().strategyId(id).value(value).percentageOverride(override)] }
    return id
  }

  UUID portfolioStrategy(Feature f, Object value) {
    def id = new PortfolioRolloutStrategySqlApi(convertUtils, internalFeatureApi).createStrategy(portfolio.id,
      new CreatePortfolioRolloutStrategy().name("fwend " + ranName()).percentage(100000).disabled(false).attributes([]),
      superPerson.id.id, Opts.empty()).id
    change(env1, f) { it.portfolioStrategyInstances = [new RolloutStrategyInstance().strategyId(id).value(value)] }
    return id
  }

  FeatureGroup group(Map<Feature, Object> values, List attributes = [isaan()]) {
    return groups.createGroup(app1.id, superPerson, new FeatureGroupCreate().name("tofu " + ranName()).description("char-siu")
      .environmentId(env1.id).strategies([new GroupRolloutStrategy().name("uni").attributes(attributes)])
      .features(values.collect { f, v -> new FeatureGroupUpdateFeature().id(f.id).value(v) }))
  }

  /** a feature as it is in both environments now */
  CopyStrategiesFeature of(Feature f, List<CopyStrategy> strategies = []) {
    return new CopyStrategiesFeature().featureId(f.id).fromVersion(value(env1, f).version)
      .version(value(production, f).version).strategies(strategies)
  }

  static CopyStrategy own(RolloutStrategy s, Object value, Integer percentage = null) {
    return new CopyStrategy().type(CopyStrategyType.FEATURE).strategyId(s.id).value(value).percentage(percentage)
  }

  static CopyStrategiesGroup of(FeatureGroup g, Map<Feature, Object> values) {
    return new CopyStrategiesGroup().featureGroupId(g.id).version(g.version)
      .features(values.collect { f, v -> new CopyStrategiesGroupFeature().featureId(f.id).value(v) })
  }

  CopiedStrategies copy(List<CopyStrategiesFeature> what, List<CopyStrategiesGroup> whatGroups = [], Person by = superPerson) {
    return api.copy(production.id, new CopyStrategies().fromEnvironmentId(env1.id).features(what).groups(whatGroups), by.id.id)
  }

  List<CopyStrategiesRefusalCode> refused(List<CopyStrategiesFeature> what, List<CopyStrategiesGroup> whatGroups = []) {
    try {
      copy(what, whatGroups)
      return []
    } catch (CopyStrategiesApi.Refused e) {
      return e.reasons*.code
    }
  }

  /** someone with these roles in the environments */
  Person someone(List<RoleType> inEnv1, List<RoleType> inProduction) {
    def person = new DbPerson.Builder().email("orm-${ranName()}@omu.co".toLowerCase()).name("Orm Kornnaphat").build()
    db.save(person)
    def made = groupSqlApi.createGroup(portfolio.id, new CreateGroup().name("ormkorn " + ranName()), superPerson)
    def acls = [[env1, inEnv1], [production, inProduction]].findAll { it[1] }
      .collect { env, roles -> new EnvironmentGroupRole().environmentId(env.id).groupId(made.id).roles(roles) }
    groupSqlApi.updateGroup(made.id, new UpdateGroup().version(groupSqlApi.getGroup(made.id, Opts.empty(), superPerson).version).environmentRoles(acls), null, false, true, superPerson.id.id, Opts.empty())
    groupSqlApi.systemAddPersonsToGroup(made.id, [person.id], Opts.empty())
    return convertUtils.toPerson(person)
  }

  @CompileStatic
  int historySize(Environment env, Feature f) {
    return new QDbFeatureValueVersion().featureValue.environment.id.eq(env.id).feature.id.eq(f.id).findCount()
  }

  @CompileStatic
  static List<DbFeatureGroup> groupsIn(UUID envId) {
    return new QDbFeatureGroup().environment.id.eq(envId).whenArchived.isNull().findList()
  }

  @CompileStatic
  static Map<UUID, String> groupValues(UUID groupId) {
    return new QDbFeatureGroupFeature().key.group.eq(groupId).findList().collectEntries { [(it.key.feature): it.value] }
  }

  def "every kind of strategy is copied with the values and percentages chosen, as one version of the feature"() {
    given:
      def f = newFeature()
      def s = inline(env1, f, "ling", "tofu", 500000, [isaan()])
      def app = applicationStrategy(f, "uni", 300000)
      def port = portfolioStrategy(f, "chago")
      def before = value(production, f)
      def historyBefore = historySize(production, f)
      def source = value(env1, f)
    when:
      def copied = copy([of(f, [
        own(s, "juad", 0),
        new CopyStrategy().type(CopyStrategyType.APPLICATION).strategyId(app.toString()).value("fiona"),
        new CopyStrategy().type(CopyStrategyType.PORTFOLIO).strategyId(port.toString()).value("always wonder").percentage(250000)
      ])])
      def after = value(production, f)
    then: "the rules are the same, and it is a strategy of its own"
      after.rolloutStrategies.size() == 1
      with(after.rolloutStrategies[0]) {
        name == "ling"
        value == "juad"
        percentage == 0
        id != s.id
        attributes.size() == 1
        attributes[0].id != s.attributes[0].id
        attributes[0].fieldName == "city"
        attributes[0].values == ["khon kaen"]
      }
    and: "an attached one is attached, with the percentage from where it came from if none was chosen"
      after.rolloutStrategyInstances.collect { [it.strategyId, it.value, it.percentageOverride] } == [[app, "fiona", 300000]]
      after.portfolioStrategyInstances.collect { [it.strategyId, it.value, it.percentageOverride] } == [[port, "always wonder", 250000]]
    and: "the rest of the value is as it was"
      after.value == before.value
      after.locked == before.locked
    and: "it was one change"
      after.version == before.version + 1
      historySize(production, f) == historyBefore + 1
      copied.features.collect { [it.featureId, it.version] } == [[f.id, after.version]]
      copied.groups == []
      published == [f.key]
      sent.size() == 1
      sent[0].strategyUpdates.updated*.type == ["added"]
      sent[0].applicationStrategyUpdates.updated*.type == ["added"]
      sent[0].portfolioStrategyUpdates.updated*.type == ["added"]
    and: "nothing changed where it came from"
      value(env1, f) == source
  }

  def "strategies are added after the ones there, in their own order whatever order they are sent in"() {
    given:
      def f = newFeature()
      def first = inline(env1, f, "ling", "tofu", 100000)
      def second = inline(env1, f, "orm", "uni", 100000)
      inline(production, f, "chago", "juad", 100000)
    when:
      copy([of(f, [own(second, "uni"), own(first, "tofu").name("ling (from Dev)")])])
    then:
      value(production, f).rolloutStrategies.collect { [it.name, it.value] } ==
        [["chago", "juad"], ["ling (from Dev)", "tofu"], ["orm", "uni"]]
  }

  def "one that is already there has only its value and percentage set"() {
    given:
      def f = newFeature(FeatureValueType.BOOLEAN)
      def source = inline(env1, f, "ling", true, 1000000)
      def there = inline(production, f, "ling", false, 200000)
      def app = applicationStrategy(f, true)
      change(production, f) { it.rolloutStrategyInstances = [new RolloutStrategyInstance().strategyId(app).value(false).percentageOverride(50000)] }
    when: "it keeps its percentage when none is chosen"
      copy([of(f, [own(source, true, 400000).targetStrategyId(there.id),
        new CopyStrategy().type(CopyStrategyType.APPLICATION).strategyId(app.toString()).value(true)])])
      def after = value(production, f)
    then:
      after.rolloutStrategies.collect { [it.id, it.value, it.percentage] } == [[there.id, true, 400000]]
      after.rolloutStrategyInstances.collect { [it.strategyId, it.value.toString(), it.percentageOverride] } == [[app, "true", 50000]]
    when: "it is copied again"
      published.clear()
      sent.clear()
      def again = copy([of(f, [own(source, true, 400000).targetStrategyId(there.id)])])
    then: "there is nothing to change"
      again.features == []
      value(production, f).version == after.version
      published == []
      sent == []
  }

  def "a feature group is copied with its features' values, and each feature has one new version for everything"() {
    given:
      def f1 = newFeature(FeatureValueType.BOOLEAN)
      def f2 = newFeature()
      def s = inline(env1, f1, "ling", true, 100000)
      def g = group([(f1): true, (f2): "tofu"])
      def before = [f1, f2].collect { value(production, it).version }
      def source = groupsIn(env1.id).find { it.id == g.id }
    when:
      def copied = copy([of(f1, [own(s, true)]), of(f2)], [of(g, [(f1): false, (f2): "uni"]).name("tofu (from Dev)")])
      def made = groupsIn(production.id)
    then:
      made.size() == 1
      copied.groups.collect { [it.fromFeatureGroupId, it.featureGroupId, it.name] } == [[g.id, made[0].id, "tofu (from Dev)"]]
      made[0].name == "tofu (from Dev)"
      made[0].description == "char-siu"
      made[0].strategies.size() == 1
      made[0].strategies[0].name == "uni"
      made[0].strategies[0].id != source.strategies[0].id
      made[0].strategies[0].attributes[0].values == ["khon kaen"]
      groupValues(made[0].id) == [(f1.id): "false", (f2.id): "uni"]
    and: "one version and one webhook each, which has what the group gives it"
      [f1, f2].collect { value(production, it).version } == before.collect { it + 1 }
      copied.features*.featureId as Set == [f1.id, f2.id] as Set
      published as Set == [f1.key, f2.key] as Set
      published.size() == 2
      sent.size() == 2
      sent.every { it.featureGroupStrategyUpdates.updated*.type == ["added"] }
      sent.find { it.featureValue.feature.key == f1.key }.strategyUpdates.updated*.type == ["added"]
  }

  def "a feature group is only copied whole"() {
    given:
      def f1 = newFeature()
      def f2 = newFeature()
      def other = newFeature()
      def g = group([(f1): "tofu", (f2): "uni"])
    expect: "one of its features isn't copied, or has no value, or there is one it doesn't have"
      refused([of(f1)], [of(g, [(f1): "tofu", (f2): "uni"])]) == [CopyStrategiesRefusalCode.GROUP_INCOMPLETE]
      refused([of(f1), of(f2)], [of(g, [(f1): "tofu"])]) == [CopyStrategiesRefusalCode.GROUP_INCOMPLETE]
      refused([of(f1), of(f2), of(other)], [of(g, [(f1): "tofu", (f2): "uni", (other): "juad"])]) == [CopyStrategiesRefusalCode.GROUP_INCOMPLETE]
      groupsIn(production.id) == []
    when: "one of its features is archived"
      applicationSqlApi.deleteApplicationFeature(app1.id, f2.key)
      copy([of(f1)], [of(g, [(f1): "tofu"])])
    then: "it is copied without it"
      groupsIn(production.id).size() == 1
  }

  def "nothing is copied if any of it is locked, and every locked feature is named"() {
    given:
      def (f1, f2, f3) = [newFeature(), newFeature(), newFeature()]
      def strategies = [f1, f2, f3].collect { inline(env1, it, "ling", "tofu", 100000) }
      [f2, f3].each { f -> change(production, f) { it.locked(true) } }
      def before = [f1, f2, f3].collect { value(production, it) }
      def what = [f1, f2, f3].withIndex().collect { f, i -> of(f, [own(strategies[i], "uni")]) }
    when:
      copy(what)
    then:
      def e = thrown(CopyStrategiesApi.Refused)
      e.reasons.collect { [it.code, it.featureId] } == [f2, f3].collect { [CopyStrategiesRefusalCode.LOCKED, it.id] }
      !e.invalid
      [f1, f2, f3].collect { value(production, it) } == before
      published == []
      sent == []
    when: "they are unlocked for the copy"
      copy([what[0], what[1].unlock(true), what[2].unlock(true)])
    then: "they are copied to, and are still locked"
      [f1, f2, f3].collect { value(production, it).rolloutStrategies*.value } == [["uni"], ["uni"], ["uni"]]
      [f1, f2, f3].collect { value(production, it).locked } == [false, true, true]
  }

  def "a group isn't copied while one of its features is locked, unless it is unlocked for the copy"() {
    given:
      def (f1, f2) = [newFeature(), newFeature()]
      def g = group([(f1): "tofu", (f2): "uni"])
      change(production, f2) { it.locked(true) }
      def values = [(f1): "tofu", (f2): "uni"]
    expect:
      refused([of(f1), of(f2)], [of(g, values)]) == [CopyStrategiesRefusalCode.LOCKED]
      groupsIn(production.id) == []
    when:
      copy([of(f1), of(f2).unlock(true)], [of(g, values)])
    then:
      groupsIn(production.id).size() == 1
      value(production, f2).locked
      value(production, f2).version == value(production, f1).version + 1 // for having been locked
  }

  def "it is refused if anything has changed since it was chosen, in either environment"() {
    given:
      def f = newFeature()
      def s = inline(env1, f, "ling", "tofu", 100000)
      def g = group([(f): "tofu"])
      def chosen = of(f, [own(s, "tofu")])
      def chosenGroup = of(g, [(f): "tofu"])
    when:
      change(changed == "from" ? env1 : production, f) { it.value("juad") }
    then:
      refused([chosen]) == [CopyStrategiesRefusalCode.CHANGED]
      value(production, f).rolloutStrategies == []
    when: "only the group has"
      def stale = of(g, [(f): "tofu"]).version(g.version - 1)
    then:
      refused([of(f)], [stale]) == [CopyStrategiesRefusalCode.CHANGED]
      groupsIn(production.id) == []
    where:
      changed << ["from", "to"]
  }

  def "a failure while saving undoes everything saved before it"() {
    given: "someone saves the second feature's value between it being read and saved"
      def (f1, f2) = [newFeature(), newFeature()]
      def g = group([(f1): "tofu", (f2): "uni"])
      def before = [f1, f2].collect { value(production, it) }
      def real = new UpdateFeatureApiImpl(convertUtils, cacheSource, featureMessagingCloudEventPublisher)
      def saves = 0
      UpdateFeatureApi failing = Mock()
      failing.updateFeatureValueInCallersTransaction(*_) >> { args ->
        if (++saves == 2) throw new io.featurehub.db.api.OptimisticLockingException()
        return real.updateFeatureValueInCallersTransaction(*args)
      }
      api = new CopyStrategiesSqlApi(convertUtils, environmentSqlApi, failing, new RolloutStrategyValidationUtils(),
        new CacheSourceFeatureGroupSqlApi())
    expect:
      refused([of(f1), of(f2)], [of(g, [(f1): "tofu", (f2): "uni"])]) == [CopyStrategiesRefusalCode.CHANGED]
      saves == 2
      groupsIn(production.id) == []
      [f1, f2].collect { value(production, it) } == before
  }

  def "percentages that would add up to more than everyone are refused"() {
    given:
      def f = newFeature()
      def s = inline(env1, f, "ling", "tofu", 600000)
      inline(production, f, "orm", "uni", 500000)
    expect:
      refused([of(f, [own(s, "tofu")])]) == [CopyStrategiesRefusalCode.PERCENTAGE_OVER_100]
      refused([of(f, [own(s, "tofu", 500000)])]) == []
  }

  def "what was sent is checked: #why"() {
    given:
      def f = newFeature(FeatureValueType.NUMBER)
      def s = inline(env1, f, "ling", 5, 100000)
      def app = applicationStrategy(f, 6)
      def shared = new CopyStrategy().type(CopyStrategyType.APPLICATION).strategyId(app.toString()).value(6)
    expect:
      refused(what(this, f, s, shared)) == [code]
    where:
      why                              | code                                        | what
      "no features"                    | CopyStrategiesRefusalCode.INVALID           | { spec, x, o, a -> [] }
      "the wrong type of value"        | CopyStrategiesRefusalCode.INVALID           | { spec, x, o, a -> [spec.of(x, [own(o, "tofu")])] }
      "a feature twice"                | CopyStrategiesRefusalCode.INVALID           | { spec, x, o, a -> [spec.of(x), spec.of(x)] }
      "a strategy twice"               | CopyStrategiesRefusalCode.INVALID           | { spec, x, o, a -> [spec.of(x, [own(o, 1), own(o, 2)])] }
      "a percentage over 100"          | CopyStrategiesRefusalCode.INVALID           | { spec, x, o, a -> [spec.of(x, [own(o, 1, 1000001)])] }
      "a name for a shared strategy"   | CopyStrategiesRefusalCode.INVALID           | { spec, x, o, a -> [spec.of(x, [a.name("orm")])] }
      "a strategy that isn't there"    | CopyStrategiesRefusalCode.MISSING           | { spec, x, o, a -> [spec.of(x, [own(o, 1).strategyId("nope")])] }
      "one to change that isn't there" | CopyStrategiesRefusalCode.MISSING           | { spec, x, o, a -> [spec.of(x, [own(o, 1).targetStrategyId("nope")])] }
      "a feature that isn't there"     | CopyStrategiesRefusalCode.MISSING           | { spec, x, o, a -> [spec.of(x).featureId(UUID.randomUUID())] }
  }

  def "an environment's strategies can't be copied to itself"() {
    given:
      def f = newFeature()
    when:
      api.copy(env1.id, new CopyStrategies().fromEnvironmentId(env1.id).features([of(f)]), superPerson.id.id)
    then:
      def e = thrown(CopyStrategiesApi.Refused)
      e.reasons*.code == [CopyStrategiesRefusalCode.INVALID]
  }

  def "a regular expression that is too slow isn't copied, though the one it was saved in is left alone"() {
    given:
      def f = newFeature()
      def g = group([(f): "tofu"])
      saveSlowRegex(g.id)
    expect:
      refused([of(f)], [of(g, [(f): "tofu"]).version(groupsIn(env1.id).find { it.id == g.id }.version)]) ==
        [CopyStrategiesRefusalCode.UNSAFE_REGEX]
  }

  @CompileStatic
  static void saveSlowRegex(UUID groupId) {
    def group = new QDbFeatureGroup().id.eq(groupId).findOne()
    group.strategies = [new GroupRolloutStrategy().id("!1").name("juad").attributes([
      new RolloutStrategyAttribute().id("1").conditional(RolloutStrategyAttributeConditional.REGEX).fieldName("city")
        .values(["(a+)+b"] as List<Object>).type(RolloutStrategyFieldType.STRING)])]
    group.save()
  }

  def "someone with #inEnv1 where it is and #inProduction where it is going: #outcome"() {
    given:
      def f = newFeature()
      def s = inline(env1, f, "ling", "tofu", 100000)
      change(production, f) { it.locked(locked) }
      def orm = someone(inEnv1, inProduction)
    when:
      def result
      try {
        result = copy([of(f, [own(s, "tofu")]).unlock(true)], [], orm) == null ? "not found" : "copied"
      } catch (CopyStrategiesApi.NotAllowed ignored) {
        result = "not allowed"
      }
    then:
      result == outcome
      value(production, f).rolloutStrategies.size() == (outcome == "copied" ? 1 : 0)
    where:
      inEnv1          | inProduction                                              | locked || outcome
      [RoleType.READ] | [RoleType.CHANGE_VALUE]                                   | false  || "copied"
      [RoleType.READ] | [RoleType.SET_VALUE]                                      | false  || "copied"
      [RoleType.READ] | [RoleType.RETIRE]                                         | false  || "not allowed"
      [RoleType.READ] | [RoleType.SET_VALUE, RoleType.UNLOCK, RoleType.LOCK]      | true   || "copied"
      [RoleType.READ] | [RoleType.READ, RoleType.LOCK, RoleType.UNLOCK]           | false  || "not allowed"
      []              | [RoleType.CHANGE_VALUE]                                   | false  || "not found"
      [RoleType.READ] | []                                                        | false  || "not found"
      [RoleType.READ] | [RoleType.CHANGE_VALUE]                                   | true   || "not allowed"
      [RoleType.READ] | [RoleType.CHANGE_VALUE, RoleType.UNLOCK]                  | true   || "not allowed"
      [RoleType.READ] | [RoleType.CHANGE_VALUE, RoleType.UNLOCK, RoleType.LOCK]   | true   || "copied"
  }

  def "the environments must be in the same application"() {
    given:
      def f = newFeature()
      def other = applicationSqlApi.createApplication(portfolio.id,
        new io.featurehub.mr.model.CreateApplication().name("omu " + ranName()).description("omu"), superPerson)
      def elsewhere = environmentSqlApi.create(new CreateEnvironment().name("dev " + ranName()).description("dev"), other.id, superPerson)
    expect:
      api.copy(production.id, new CopyStrategies().fromEnvironmentId(elsewhere.id).features([of(f)]), superPerson.id.id) == null
      api.copy(UUID.randomUUID(), new CopyStrategies().fromEnvironmentId(env1.id).features([of(f)]), superPerson.id.id) == null
  }
}
