package io.featurehub.db.scheduledrollout

import groovy.transform.CompileStatic
import io.ebean.test.LoggedSql
import io.featurehub.db.api.Opts
import io.featurehub.db.api.ScheduledRolloutApi
import io.featurehub.db.model.DbFeatureValue
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.DbScheduledRolloutStep
import io.featurehub.db.model.DbScheduledRolloutTarget
import io.featurehub.db.model.DbScheduledRolloutUpstreamHistory
import io.featurehub.db.model.query.QDbFeatureGroup
import io.featurehub.db.model.query.QDbFeatureValue
import io.featurehub.db.model.query.QDbScheduledRolloutOwnerHistory
import io.featurehub.db.model.query.QDbScheduledRolloutStep
import io.featurehub.db.model.query.QDbScheduledRolloutTarget
import io.featurehub.db.model.query.QDbScheduledRolloutUpstreamHistory
import io.featurehub.mr.model.CopyScheduledRollout
import io.featurehub.mr.model.CreateApplication
import io.featurehub.mr.model.CreateEnvironment
import io.featurehub.mr.model.Environment
import io.featurehub.mr.model.Feature
import io.featurehub.mr.model.FeatureGroupCreate
import io.featurehub.mr.model.FeatureGroupUpdateFeature
import io.featurehub.mr.model.GroupRolloutStrategy
import io.featurehub.mr.model.RoleType
import io.featurehub.mr.model.RolloutStrategy
import io.featurehub.mr.model.RolloutStrategyAttribute
import io.featurehub.mr.model.RolloutStrategyAttributeConditional
import io.featurehub.mr.model.RolloutStrategyFieldType
import io.featurehub.mr.model.RolloutStrategyInstance
import io.featurehub.mr.model.ScheduledRollout
import io.featurehub.mr.model.ScheduledRolloutCopyPreview
import io.featurehub.mr.model.ScheduledRolloutCopyTarget
import io.featurehub.mr.model.ScheduledRolloutLeftOutReason
import io.featurehub.mr.model.ScheduledRolloutMatch
import io.featurehub.mr.model.ScheduledRolloutStatus
import io.featurehub.mr.model.ScheduledRolloutTarget
import io.featurehub.mr.model.ScheduledRolloutTargetType

import java.time.OffsetDateTime

import static io.featurehub.mr.model.ScheduledRolloutTargetType.*

class ScheduledRolloutCopySpec extends ScheduledRolloutSpecification {
  Environment isaan

  def setup() {
    isaan = environmentSqlApi.create(new CreateEnvironment().name("isaan " + ranName()).description("isaan"), app1.id, superPerson)
    setRoles(ling, ALL_ROLES, isaan.id)
  }

  @CompileStatic
  DbFeatureValue there(Feature f = feature) {
    return new QDbFeatureValue().environment.id.eq(isaan.id).feature.id.eq(f.id).findOne()
  }

  @CompileStatic
  static List<DbScheduledRolloutTarget> targets(ScheduledRollout r) {
    return new QDbScheduledRolloutTarget().rollout.id.eq(r.id).findList()
  }

  @CompileStatic
  static List<DbScheduledRolloutStep> steps(ScheduledRollout r) {
    return new QDbScheduledRolloutStep().target.rollout.id.eq(r.id).orderBy().atPoint.asc().findList()
  }

  @CompileStatic
  static List<DbScheduledRolloutUpstreamHistory> links(ScheduledRollout r) {
    return new QDbScheduledRolloutUpstreamHistory().rollout.id.eq(r.id).findList()
  }

  @CompileStatic
  static List<String> ownerReasons(ScheduledRollout r) {
    return new QDbScheduledRolloutOwnerHistory().rollout.id.eq(r.id).findList().collect { it.reason }
  }

  static RolloutStrategyAttribute country(String... countries) {
    new RolloutStrategyAttribute().fieldName("country").type(RolloutStrategyFieldType.STRING)
      .conditional(RolloutStrategyAttributeConditional.EQUALS).values(countries.toList())
  }

  /** a strategy on a feature's value there */
  String inlineThere(String name, List<RolloutStrategyAttribute> rules = [], Feature f = feature) {
    def fv = there(f)
    def id = ranName().take(6)
    fv.rolloutStrategies = fv.rolloutStrategies + [new RolloutStrategy().id(id).name(name).percentage(100000).value("orm").attributes(rules)]
    fv.save()
    return id
  }

  String inlineHere(String name, List<RolloutStrategyAttribute> rules) {
    change(feature) { it.rolloutStrategies = (it.rolloutStrategies ?: []) + [
      new RolloutStrategy().name(name).percentage(200000).value("ling").attributes(rules)] }
    return fv(feature).rolloutStrategies.find { it.name == name }.id
  }

  String groupIn(UUID environmentId, String name, List<RolloutStrategyAttribute> rules = []) {
    groupApi.createGroup(app1.id, superPerson, new FeatureGroupCreate().name(name).environmentId(environmentId)
      .features([new FeatureGroupUpdateFeature().id(feature.id).value("uni")])
      .strategies([new GroupRolloutStrategy().name("isaan").percentage(200000).attributes(rules)])).id.toString()
  }

  ScheduledRolloutCopyPreview preview(ScheduledRollout r, UUID to = isaan.id, UUID by = ling.id) { api.previewCopy(r.id, to, by) }

  static ScheduledRolloutCopyTarget of(ScheduledRolloutCopyPreview p, ScheduledRolloutTargetType type) {
    p.featureValues.collectMany { it.targets }.find { it.type == type }
  }

  static ScheduledRolloutTarget of(ScheduledRollout r, ScheduledRolloutTargetType type) {
    r.featureValues.collectMany { it.targets }.find { it.type == type }
  }

  static ScheduledRolloutMatch match(ScheduledRolloutCopyTarget t, String ref) {
    new ScheduledRolloutMatch().targetId(t.targetId).strategyRef(ref)
  }

  ScheduledRollout copy(ScheduledRollout r, List<ScheduledRolloutMatch> matches = [], OffsetDateTime first = null,
                        UUID to = isaan.id, DbPerson by = ling) {
    api.copy(r.id, new CopyScheduledRollout().environmentId(to).revision(stored(r).configRevision).name(" Keep Silent ")
      .firstPointAt(first).matches(matches), by.id)
  }

  def "a copy is a linked draft of its own, owned by who made it"() {
    given:
      def orm = person("Ormkorn")
      setRoles(orm, ALL_ROLES, env1.id)
      def r = draft([values([(10): "char-siu", (25): "tofu", (70): null])])
      setRoles(ling, ALL_ROLES, isaan.id)
    when:
      def c = copy(r, [], at(100))
    then:
      c.id != r.id
      c.status == ScheduledRolloutStatus.DRAFT
      c.environmentId == isaan.id
      c.name == "Keep Silent"
      c.timeZone == "Asia/Bangkok"
      c.owner.id == ling.id
      c.canEdit
      c.points == [at(100), at(115), at(160)]
      c.featureValues*.featureValueId == [there().id]
      of(c, FV_DEFAULT).steps*.value*.set == ["char-siu", "tofu", null]
      ticks(c).isEmpty()
    and: "it remembers what each part of it came from"
      with(stored(c)) {
        copiedFrom.id == r.id
        upstream.id == r.id
        upstreamRevision == stored(r).configRevision
      }
      targets(c)*.upstreamTarget*.id == targets(r)*.id
      steps(c)*.upstreamPoint == steps(r)*.atPoint
      ownerReasons(c) == ["COPIED"]
      with(links(c)[0]) {
        linkAction == "LINKED"
        upstream.id == r.id
        byPerson.id == ling.id
      }
      c.upstream.id == r.id
      c.upstream.environmentName == env1.name
    and: "the original is as it was"
      get(r).points == [at(10), at(25), at(70)]
      get(r).upstream == null
  }

  def "each point keeps its time unless a first one is given"() {
    given:
      def r = draft([values([(10): "a", (20): "b"])])
    expect:
      copy(r).points == [at(10), at(20)]
  }

  def "one that has finished, been cancelled or been archived can be copied"() {
    given:
      def r = enabled([values([(10): "a"])])
      runAt(r, 11)
    expect:
      get(r).status == ScheduledRolloutStatus.COMPLETED
      copy(r, [], at(60)).status == ScheduledRolloutStatus.DRAFT
    when:
      api.archive(r.id, ling.id)
    then:
      copy(r, [], at(60)).points == [at(60)]
  }

  def "shared strategies are the same everywhere, and are left out where they aren't on the feature"() {
    given:
      def shared = appStrategy(feature, "ling")
      def portfolioWide = portfolioStrategy(feature, "ling")
      def r = draft([covering(feature, target(FV_APP_LINK, shared, toPercentage(10, 300000)),
        target(FV_PORTFOLIO_LINK, portfolioWide, toPercentage(10, 400000)), byDefault(toValue(20, "a")))])
    when:
      def p = preview(r)
    then:
      [FV_APP_LINK, FV_PORTFOLIO_LINK].every { of(p, it).leftOut == ScheduledRolloutLeftOutReason.NOT_THERE && !of(p, it).needsMatch }
      of(p, FV_DEFAULT).leftOut == null
    when: "it now starts at what is the first change of what is left"
      def without = copy(r, [], at(60))
    then:
      without.featureValues[0].targets*.type == [FV_DEFAULT]
      without.points == [at(60)]
    when: "the application's is attached there"
      def value = convertUtils.toFeatureValue(there())
      value.rolloutStrategyInstances = [new RolloutStrategyInstance().strategyId(shared).value("orm")]
      updateApi.onlyUpdateFeatureValueForEnvironment(value,
        new io.featurehub.db.api.PersonFeaturePermission(superPerson, ALL_ROLES), there(), true, true)
      def c = copy(r)
    then:
      of(preview(r), FV_APP_LINK).strategyRef == shared.toString()
      c.featureValues[0].targets*.type as Set == [FV_DEFAULT, FV_APP_LINK] as Set
      of(c, FV_APP_LINK).steps*.percentage*.set == [300000]
  }

  def "the caller is asked what an inline strategy is there, likeliest first"() {
    given:
      def ref = inlineHere("Kwong Pastry", [country("thailand", "hong_kong")])
      def other = inlineThere("fwend", [country("japan")])
      def sameRules = inlineThere("uni", [country("hong_kong", "thailand")])
      def sameName = inlineThere("kwong pastry", [country("japan")])
      def r = draft([covering(feature, target(FV_INLINE, ref, toPercentage(10, 300000)))])
    when:
      def t = of(preview(r), FV_INLINE)
    then:
      t.needsMatch
      t.leftOut == null
      t.strategyRef == null
      t.rules*.attributes*.values == [[["thailand", "hong_kong"]]]
      t.candidates*.strategyRef == [sameName, sameRules, other]
      t.candidates*.sameName == [true, false, false]
      t.candidates*.sameRules == [false, true, false]
    when: "both the same comes before either"
      def both = inlineThere("KWONG PASTRY", [country("thailand", "hong_kong")])
    then:
      of(preview(r), FV_INLINE).candidates[0].strategyRef == both
    when:
      def c = copy(r, [match(t, sameRules)])
    then:
      of(c, FV_INLINE).strategyRef == sameRules
      of(c, FV_INLINE).strategyName == "uni"
      targets(c)[0].upstreamTarget.id == t.targetId
  }

  def "a feature group is matched too"() {
    given:
      def here = groupIn(env1.id, "Always Wonder " + ranName(), [country("thailand")])
      def r = draft([covering(feature, target(FG_VALUE, here, toValue(10, "a")))])
    expect: "it isn't in one there"
      of(preview(r), FG_VALUE).leftOut == ScheduledRolloutLeftOutReason.NOT_THERE
    when:
      def group = groupIn(isaan.id, "uni " + ranName(), [country("thailand")])
      def t = of(preview(r), FG_VALUE)
    then:
      t.candidates*.strategyRef == [group]
      t.candidates*.sameRules == [true]
      of(copy(r, [match(t, group)]), FG_VALUE).strategyRef == group
  }

  def "a feature group sent in upper case is linked too"() {
    given:
      def here = groupIn(env1.id, "Always Wonder " + ranName())
      def r = draft([covering(feature, target(FG_VALUE, here, toValue(10, "a")))])
      def group = groupIn(isaan.id, "uni " + ranName())
    when:
      def c = copy(r, [match(of(preview(r), FG_VALUE), group.toUpperCase())])
    then:
      of(c, FG_VALUE).strategyRef == group
      targets(c)*.upstreamTarget*.id == targets(r)*.id
  }

  /** gives a feature group these strategies, whether or not they are ones that are published */
  @CompileStatic
  static void setStrategies(String groupId, List<GroupRolloutStrategy> strategies) {
    def group = new QDbFeatureGroup().id.eq(UUID.fromString(groupId)).findOne()
    group.strategies = strategies
    group.save()
  }

  def "a feature group is for whoever the strategy that is published is"() {
    given:
      def here = groupIn(env1.id, "Always Wonder " + ranName())
      def group = groupIn(isaan.id, "uni " + ranName())
      def strategy = { String id, String forCountry -> new GroupRolloutStrategy().id(id).name(forCountry).percentage(200000).attributes([country(forCountry)]) }
      setStrategies(here, [strategy(null, "laos"), strategy("orm1", "thailand")])
      setStrategies(group, [strategy("ling", "thailand"), strategy("uni1", "vietnam")])
      def r = draft([covering(feature, target(FG_VALUE, here, toValue(10, "a")))])
    when:
      def t = of(preview(r), FG_VALUE)
    then:
      t.candidates*.sameRules == [true]
      t.candidates[0].rules*.attributes*.values == [[["thailand"]]]
      t.rules*.attributes*.values == [[["thailand"]]]
    when: "what isn't published is the same, but what is differs"
      setStrategies(group, [strategy("ling", "vietnam"), strategy("uni1", "thailand")])
    then:
      of(preview(r), FG_VALUE).candidates*.sameRules == [false]
  }

  def "a feature group that publishes nothing can be chosen, but isn't for the same people as another"() {
    given:
      def here = groupIn(env1.id, "Always Wonder " + ranName())
      def group = groupIn(isaan.id, "uni " + ranName())
      [here, group].each { setStrategies(it, []) }
      def r = draft([covering(feature, target(FG_VALUE, here, toValue(10, "a")))])
    when:
      def t = of(preview(r), FG_VALUE)
    then: "it is the only one there, and may be given a strategy before it is due"
      t.leftOut == null
      t.candidates*.strategyRef == [group.toString()]
      t.candidates*.sameRules == [false]
      t.candidates[0].rules == []
    when:
      def c = copy(r, [new ScheduledRolloutMatch().targetId(t.targetId).strategyRef(group.toString())])
    then:
      of(c, FG_VALUE).strategyRef == group.toString()
      api.previewPull(c.id, ling.id).featureValues[0].targets*.leftOut == [null]
  }

  def "listing copies asks once whether each original's environment can be seen"() {
    given:
      def r = draft([values([(10): "a"])])
      def access = {
        LoggedSql.start()
        def listed = api.list(isaan.id, false, ling.id)
        [listed*.upstream*.id, LoggedSql.stop().count { it.contains("fh_acl") }]
      }
      copy(r)
      def (one, forOne) = access()
      api.unlink(api.list(isaan.id, false, ling.id)[0].id, ling.id)
      def forUnlinked = access()[1]
    when:
      3.times { copy(r) }
      def (four, forFour) = access()
    then: "whether they can edit each of the three more is asked, and nothing more about the original's environment"
      one == [r.id]
      four.findAll() == [r.id] * 3
      forFour == forOne + 3
      forOne > forUnlinked
    and: "someone who can't see that is still told nothing of it"
      def orm = person("Ormkorn", [] as Set)
      setRoles(orm, ALL_ROLES, isaan.id)
      api.list(isaan.id, false, orm.id)*.upstream.findAll()*.id == [null] * 3
  }

  def "nothing that needs a match is matched or left out without the caller saying so"() {
    given:
      def ref = inlineHere("uni", [])
      def theirs = inlineThere("uni")
      def r = draft([covering(feature, target(FV_INLINE, ref, toPercentage(10, 300000)), byDefault(toValue(20, "a")))])
      def t = of(preview(r), FV_INLINE)
    expect:
      refusal { copy(r) } == ["MATCH_NEEDED"]
      refusal { copy(r, [match(t, "chago")]) } == ["TARGET_MISSING"]
      refusal { copy(r, [match(t, theirs), match(t, null)]) } == ["INVALID"]
      refusal { copy(r, [match(t, theirs), match(of(preview(r), FV_DEFAULT), theirs)]) } == ["INVALID"]
      api.list(isaan.id, true, ling.id) == []
    and: "they can leave it out"
      copy(r, [match(t, null)]).featureValues[0].targets*.type == [FV_DEFAULT]
  }

  def "in its own environment everything is what it was, with nothing to ask"() {
    given:
      def ref = inlineHere("uni", [country("thailand")])
      def r = draft([covering(feature, target(FV_INLINE, ref, toPercentage(10, 300000)), byDefault(toValue(20, "a"))).unlock(true).relockAtEnd(true)])
    when:
      def p = preview(r, env1.id)
      def c = copy(r, [], null, env1.id)
    then:
      p.featureValues[0].targets.every { !it.needsMatch && it.leftOut == null }
      of(c, FV_INLINE).strategyRef == ref
      c.featureValues[0].unlock
      c.featureValues[0].relockAtEnd
    when: "its strategy goes"
      change(feature) { it.rolloutStrategies = [] }
    then:
      of(preview(r, env1.id), FV_INLINE).leftOut == ScheduledRolloutLeftOutReason.NOT_THERE
      copy(r, [], null, env1.id).featureValues[0].targets*.type == [FV_DEFAULT]
  }

  def "in another environment nothing is unlocked without being asked to be"() {
    given:
      def r = draft([values([(10): "a"]).unlock(true).relockAtEnd(true)])
      def fv = there()
      fv.locked = true
      fv.save()
    expect:
      preview(r).featureValues[0].locked
      !copy(r).featureValues[0].unlock
  }

  def "an archived feature is left out, and there has to be something left"() {
    given:
      def tofu = newFeature()
      def r = draft([values([(10): "a"], tofu), values([(20): "b"])])
      def alone = draft([values([(10): "a"], tofu)])
      applicationSqlApi.deleteApplicationFeature(app1.id, tofu.key)
    expect:
      preview(r).featureValues.find { it.featureId == tofu.id }.targets*.leftOut == [ScheduledRolloutLeftOutReason.FEATURE_ARCHIVED]
      copy(r).featureValues*.featureId == [feature.id]
      refusal { copy(alone) } == ["NOTHING_TO_DO"]
  }

  def "its editors come with it only when one of those who look after it copies it"() {
    given:
      def orm = person("Ormkorn")
      def kornaphat = person("Kornaphat")
      def sirilak = person("Sirilak")
      def fiona = person("Fiona")
      def r = draft([values([(10): "a"])])
      api.setEditors(r.id, [orm.id, kornaphat.id, sirilak.id], ling.id)
    and: "Kornaphat can't see where it is going, and Sirilak has gone"
      [orm, sirilak, fiona].each { p ->
        groupIt(p)
      }
      organisations.disabledPeople.add(sirilak.id)
    expect:
      preview(r).editors*.name == ["Ormkorn"]
      api.editors(copy(r).id, ling.id).editors*.name == ["Ormkorn"]
    and: "one an editor makes is theirs, and who owned the original isn't given it"
      api.editors(copy(r, [], null, isaan.id, orm).id, orm.id).editors == []
    and: "someone else gets none"
      preview(r, isaan.id, fiona.id).editors == []
      api.editors(copy(r, [], null, isaan.id, fiona).id, fiona.id).editors == []
  }

  /** gives them access to both environments */
  private void groupIt(DbPerson p) {
    def group = groupSqlApi.createGroup(portfolio.id, new io.featurehub.mr.model.CreateGroup().name("kwong " + ranName()), superPerson)
    groupSqlApi.addPersonsToGroup(group.id, [p.id], superuser, Opts.empty())
    groupSqlApi.updateGroup(group.id, new io.featurehub.mr.model.UpdateGroup().version(groupSqlApi.getGroup(group.id, Opts.empty(), superPerson).version)
      .environmentRoles([new io.featurehub.mr.model.EnvironmentGroupRole().environmentId(isaan.id).roles([RoleType.READ, RoleType.CHANGE_VALUE])]),
      app1.id, false, true, superuser, Opts.empty())
  }

  def "both environments have to be seen, and be in one application"() {
    given:
      def onlyHere = person("Juad")
      def onlyThere = person("Chago", [] as Set)
      setRoles(onlyThere, ALL_ROLES, isaan.id)
      def r = draft([values([(10): "a"])])
      def app2 = applicationSqlApi.createApplication(portfolio.id, new CreateApplication().name("omu " + ranName()).description("omu&co"), superPerson)
      def elsewhere = environmentSqlApi.create(new CreateEnvironment().name("omu").description("omu"), app2.id, superPerson)
    expect:
      preview(r, isaan.id, onlyHere.id) == null
      copy(r, [], null, isaan.id, onlyHere) == null
      preview(r, isaan.id, onlyThere.id) == null
      copy(r, [], null, isaan.id, onlyThere) == null
      preview(r, elsewhere.id, superuser) == null
      copy(r, [], null, elsewhere.id, superPersonDb()) == null
    when: "someone who can only see the copy is told nothing about the original"
      def c = copy(r)
      def seen = api.get(c.id, onlyThere.id)
    then:
      seen.upstream != null
      [seen.upstream.id, seen.upstream.name, seen.upstream.environmentId, seen.upstream.environmentName] == [null] * 4
  }

  private DbPerson superPersonDb() { convertUtils.byPerson(superuser) }

  def "it is refused if what the original does has changed since it was looked at"() {
    given:
      def r = draft([values([(10): "a"])])
      def looked = preview(r).revision
      update(r, [values([(10): "b"])])
    expect:
      refusal {
        api.copy(r.id, new CopyScheduledRollout().environmentId(isaan.id).revision(looked).name("uni"), ling.id)
      } == ["VERSION"]
      preview(r).revision == looked + 1
  }

  def "what has been copied can still be taken out of the original, and the copy keeps it"() {
    given:
      def tofu = newFeature()
      def r = draft([values([(10): "a"]), values([(20): "b"], tofu)])
      def c = copy(r)
    when:
      update(r, [values([(10): "a"])])
    then:
      get(r).featureValues*.featureId == [feature.id]
      get(c).featureValues*.featureId as Set == [feature.id, tofu.id] as Set
      targets(c).collect { it.upstreamTarget?.id } as Set == [targets(r)[0].id, null] as Set
  }

  def "the points of a copy stay linked while it is edited, for as long as it is clear which is which"() {
    given:
      def r = draft([values([(10): "a", (20): "b"])])
      def original = steps(r)*.atPoint
      def c = copy(r)
      def mine = { Map<Integer, Object> v ->
        new io.featurehub.mr.model.ScheduledRolloutFeatureValueConfig().featureValueId(there().id).targets([
          new io.featurehub.mr.model.ScheduledRolloutTargetConfig().id(of(get(c), FV_DEFAULT).id).type(FV_DEFAULT)
            .steps(v.collect { minutes, value -> toValue(minutes, value) })])
      }
    when: "each is moved"
      update(c, [mine([(40): "a", (90): "b"])])
    then:
      steps(c)*.upstreamPoint == original
      targets(c)*.upstreamTarget*.id == targets(r)*.id
    when: "one is added"
      update(c, [mine([(40): "a", (60): "uni", (90): "b"])])
    then:
      steps(c)*.upstreamPoint == [original[0], null, original[1]]
  }
}
