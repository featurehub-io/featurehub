package io.featurehub.db.scheduledrollout

import groovy.json.JsonSlurper
import groovy.transform.CompileStatic
import io.featurehub.db.api.Opts
import io.featurehub.db.api.ScheduledRolloutApi
import io.featurehub.db.model.DbFeatureValue
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.DbScheduledRolloutTarget
import io.featurehub.db.model.DbScheduledRolloutUpstreamHistory
import io.featurehub.db.model.query.QDbFeatureValue
import io.featurehub.db.model.query.QDbScheduledRolloutTarget
import io.featurehub.db.model.query.QDbScheduledRolloutUpstreamHistory
import io.featurehub.db.services.Conversions
import io.featurehub.mr.model.CopyScheduledRollout
import io.featurehub.mr.model.CreateEnvironment
import io.featurehub.mr.model.Environment
import io.featurehub.mr.model.Feature
import io.featurehub.mr.model.PullScheduledRollout
import io.featurehub.mr.model.ResumeScheduledRollout
import io.featurehub.mr.model.RoleType
import io.featurehub.mr.model.RolloutStrategy
import io.featurehub.mr.model.ScheduledRollout
import io.featurehub.mr.model.ScheduledRolloutFeatureValueConfig
import io.featurehub.mr.model.ScheduledRolloutKeptPoint
import io.featurehub.mr.model.ScheduledRolloutLeftOutReason
import io.featurehub.mr.model.ScheduledRolloutMatch
import io.featurehub.mr.model.ScheduledRolloutPauseReason
import io.featurehub.mr.model.ScheduledRolloutPullChange
import io.featurehub.mr.model.ScheduledRolloutPullPreview
import io.featurehub.mr.model.ScheduledRolloutPullStep
import io.featurehub.mr.model.ScheduledRolloutPullTarget
import io.featurehub.mr.model.ScheduledRolloutPullTime
import io.featurehub.mr.model.ScheduledRolloutPullUnlock
import io.featurehub.mr.model.ScheduledRolloutStatus
import io.featurehub.mr.model.ScheduledRolloutTarget
import io.featurehub.mr.model.ScheduledRolloutTargetType
import io.featurehub.mr.model.UpdateScheduledRollout

import static io.featurehub.mr.model.ScheduledRolloutPullPointState.*
import static io.featurehub.mr.model.ScheduledRolloutTargetType.*

class ScheduledRolloutPullSpec extends ScheduledRolloutSpecification {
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
  static List<DbScheduledRolloutUpstreamHistory> links(ScheduledRollout r) {
    return new QDbScheduledRolloutUpstreamHistory().rollout.id.eq(r.id).orderBy().whenDone.asc().findList()
  }

  @CompileStatic
  static List<DbScheduledRolloutTarget> targets(ScheduledRollout r) {
    return new QDbScheduledRolloutTarget().rollout.id.eq(r.id).findList()
  }

  String strategyThere(String name) {
    def fv = there()
    // a longer one is taken for one that has never been saved, and is given another
    def id = ranName().take(4)
    fv.rolloutStrategies = fv.rolloutStrategies + [new RolloutStrategy().id(id).name(name).percentage(100000).value("orm").attributes([])]
    fv.save()
    return id
  }

  ScheduledRollout copy(ScheduledRollout r, int first, UUID to = isaan.id, List<ScheduledRolloutMatch> matches = []) {
    api.copy(r.id, new CopyScheduledRollout().environmentId(to).revision(stored(r).configRevision).name("Keep Silent")
      .firstPointAt(at(first)).matches(matches), ling.id)
  }

  ScheduledRollout enable(ScheduledRollout r) { api.enable(r.id, get(r).version, ling.id) }

  /** changes the copy itself */
  ScheduledRollout edit(ScheduledRollout c, Map<Integer, Object> v) {
    update(c, [new ScheduledRolloutFeatureValueConfig().featureValueId(there().id).targets([byDefault(*v.collect { m, value -> toValue(m, value) })])])
  }

  ScheduledRolloutPullPreview look(ScheduledRollout c, UUID by = ling.id) { api.previewPull(c.id, by) }

  ScheduledRollout pull(ScheduledRollout c, Closure how = {}) {
    def p = look(c)
    pullAs(c, p, how)
  }

  /** pulls what was looked at as [p] */
  ScheduledRollout pullAs(ScheduledRollout c, ScheduledRolloutPullPreview p, Closure how = {}) {
    def pull = new PullScheduledRollout().version(p.version).upstreamRevision(p.upstreamRevision).previewedAt(p.previewedAt)
    how(pull)
    api.pull(c.id, pull, ling.id)
  }

  static ScheduledRolloutTarget of(ScheduledRollout r, ScheduledRolloutTargetType type, Feature f = null) {
    r.featureValues.findAll { f == null || it.featureId == f.id }.collectMany { it.targets }.find { it.type == type }
  }

  static ScheduledRolloutPullTarget of(ScheduledRolloutPullPreview p, ScheduledRolloutTargetType type, Feature f = null) {
    p.featureValues.findAll { f == null || it.featureId == f.id }.collectMany { it.targets }.find { it.type == type }
  }

  /** the values of the default, by minutes after the start */
  Map<Integer, Object> does(ScheduledRollout r, Feature f = null) {
    (of(get(r), FV_DEFAULT, f)?.steps ?: []).collectEntries { [(minutes(it.at)): it.value.set] }
  }

  Integer minutes(java.time.OffsetDateTime t) { t == null ? null : (int) java.time.Duration.between(start, t.toInstant()).toMinutes() }

  List points(ScheduledRolloutPullPreview p) { p.points.collect { [it.state, minutes(it.upstreamAt), minutes(it.at), minutes(it.spacedAt)] } }

  static List steps(ScheduledRolloutPullTarget t) {
    def shown = { ScheduledRolloutPullStep s, String which -> s[which]?.with { it.value?.set ?: it.percentage?.set } }
    t.steps.collect { [it.point, shown(it, "before"), shown(it, "after"), shown(it, "notPulled")] }
  }

  def "a copy says when its original has changed in a way that matters"() {
    given:
      def r = draft([values([(10): "a", (20): "b"])])
      def c = copy(r, 100)
    expect:
      !get(c).upstream.changesToPull
    when: "every point is moved, and it is renamed"
      api.update(r.id, new UpdateScheduledRollout().name("Chago").timeZone("UTC").version(get(r).version)
        .featureValues([values([(40): "a", (50): "b"])]), ling.id)
    then:
      !get(c).upstream.changesToPull
      !api.links(c.id, ling.id).upstream.changesToPull
    when:
      update(r, [values([(40): "a", (50): "c"])])
    then:
      get(c).upstream.changesToPull
      with(api.links(c.id, ling.id).upstream) {
        changesToPull
        id == r.id
        environmentName == env1.name
        status == ScheduledRolloutStatus.DRAFT
        it.owner.id == ling.id
        whoUpdated.id == ling.id
        whenUpdated != null
        revision == stored(r).configRevision
      }
    and: "so does the original, of its copies"
      api.links(r.id, ling.id).upstream == null
      api.links(r.id, ling.id).copies.collect { [it.id, it.environmentName, it.changesToPull] } == [[c.id, isaan.name, true]]
  }

  def "pulling makes it do what the original does, at its own times, and changes nothing else"() {
    given:
      def tofu = newFeature()
      def r = draft([values([(10): "a", (20): "b"])])
      def c = copy(r, 100)
      api.setEditors(c.id, [], ling.id)
      edit(c, [(100): "a", (103): "b"])
      update(r, [values([(10): "a", (20): "c", (25): "d"]), values([(20): "e"], tofu)])
    when:
      def p = look(c)
    then:
      points(p) == [[KEPT, 10, 100, 100], [KEPT, 20, 103, 110], [NEW, 25, 108, 115]]
      steps(of(p, FV_DEFAULT, feature)) == [[0, "a", "a", null], [1, "b", "c", null], [2, null, "d", null]]
      steps(of(p, FV_DEFAULT, tofu)) == [[1, null, "e", null]]
      of(p, FV_DEFAULT, feature).change == ScheduledRolloutPullChange.KEPT
      of(p, FV_DEFAULT, tofu).change == ScheduledRolloutPullChange.NEW
      p.featureValues.collectEntries { [it.featureId, it.covered] } == [(feature.id): true, (tofu.id): false]
      does(c) == [100: "a", 103: "b"]
    when:
      def before = stored(c)
      pull(c)
      def after = get(c)
    then:
      does(c, feature) == [100: "a", 103: "c", 108: "d"]
      does(c, tofu) == [103: "e"]
      [after.name, after.timeZone, after.owner.id, after.status] == ["Keep Silent", "Asia/Bangkok", ling.id, ScheduledRolloutStatus.DRAFT]
      !after.upstream.changesToPull
      stored(c).upstreamRevision == stored(r).configRevision
      stored(c).configRevision == before.configRevision + 1
    and: "it is remembered"
      links(c)*.linkAction == ["LINKED", "PULLED"]
      with(new JsonSlurper().parseText(links(c)[1].summary)) {
        added*.featureKey == [tofu.key]
        removed == []
        leftOut == []
      }
    when: "it is all linked, so the next change finds the same points"
      update(r, [values([(10): "a", (20): "c", (25): "f"]), values([(20): "e"], tofu)])
    then:
      points(look(c))*.first() == [KEPT] * 3
      steps(of(look(c), FV_DEFAULT, feature))[2] == [2, "d", "f", null]
  }

  def "what the original doesn't have any more goes, and so does what only the copy has"() {
    given:
      def tofu = newFeature()
      def r = draft([values([(10): "a", (20): "b"]), values([(20): "x"], tofu)])
      def c = copy(r, 100)
      edit(c, [(100): "a", (105): "uni", (110): "b"])
    and: "which takes Tofu out of the copy, so it comes back"
      update(r, [values([(20): "b"]), values([(20): "x"], tofu)])
    when:
      def p = look(c)
    then:
      points(p) == [[REMOVED, null, 100, 100], [REMOVED, null, 105, 105], [KEPT, 20, 110, 110]]
      steps(of(p, FV_DEFAULT, feature)) == [[0, "a", null, null], [1, "uni", null, null], [2, "b", "b", null]]
    when:
      pull(c)
    then:
      does(c, feature) == [110: "b"]
      does(c, tofu) == [110: "x"]
    when:
      update(r, [values([(20): "b"])])
    then:
      with(of(look(c), FV_DEFAULT, tofu)) {
        change == ScheduledRolloutPullChange.REMOVED
        upstreamTargetId == null
        steps(it) == [[0, "x", null, null]]
      }
    when:
      pull(c)
    then:
      get(c).featureValues*.featureId == [feature.id]
      new JsonSlurper().parseText(links(c).last().summary).removed*.featureKey == [tofu.key]
  }

  def "a new point goes between two of the copy's when those are closer together"() {
    given:
      def r = draft([values([(10): "a", (50): "c"])])
      def c = copy(r, 100)
      edit(c, [(100): "a", (110): "c"])
      update(r, [values([(0): "z", (10): "a", (30): "b", (50): "c", (55): "d"])])
    expect:
      points(look(c)) == [[NEW, 0, 90, 90], [KEPT, 10, 100, 100], [NEW, 30, 105, 120], [KEPT, 50, 110, 140], [NEW, 55, 115, 145]]
    when:
      pull(c)
    then:
      does(c) == [90: "z", 100: "a", 105: "b", 110: "c", 115: "d"]
  }

  def "the caller can choose when each point still to come is"() {
    given:
      def r = draft([values([(10): "a", (20): "b"])])
      def c = copy(r, 100)
      update(r, [values([(10): "a", (20): "b", (30): "c"])])
      def time = { int theirs, int mine -> new ScheduledRolloutPullTime().upstreamAt(at(theirs)).at(at(mine)) }
    expect:
      refusal { pull(c) { it.times([time(20, 100)]) } } == ["INVALID"]
      refusal { pull(c) { it.times([time(21, 150)]) } } == ["INVALID"]
      refusal { pull(c) { it.times([time(20, 150), time(20, 151)]) } } == ["INVALID"]
      get(c).upstream.changesToPull
    when:
      pull(c) { it.times([time(20, 150), time(30, 160)]) }
    then:
      does(c) == [100: "a", 150: "b", 160: "c"]
    when: "they are still the same points"
      update(r, [values([(10): "a", (20): "x", (30): "y"])])
    then:
      points(look(c)) == [[KEPT, 10, 100, 100], [KEPT, 20, 150, 110], [KEPT, 30, 160, 120]]
  }

  def "a point that has been applied stays as it is, and says what can't be pulled"() {
    given:
      def r = draft([values([(10): "a", (20): "b", (30): "c"])])
      def c = enable(copy(r, 100))
      runAt(c, 100)
      api.pause(c.id, ling.id)
      runAt(r, 101)
      update(r, [values([(5): "y", (10): "z", (20): "x", (30): "c"])])
    when:
      def p = look(c)
    then:
      points(p) == [[TOO_LATE, 5, null, null], [APPLIED, 10, 100, 100], [KEPT, 20, 110, 110], [KEPT, 30, 120, 120]]
      steps(of(p, FV_DEFAULT)) == [[0, null, null, "y"], [1, "a", "a", "z"], [2, "b", "x", null], [3, "c", "c", null]]
    and:
      refusal { pull(c) { it.times([new ScheduledRolloutPullTime().upstreamAt(at(10)).at(at(150))]) } } == ["INVALID"]
    when:
      pull(c)
    then:
      does(c) == [100: "a", 110: "x", 120: "c"]
      get(c).status == ScheduledRolloutStatus.PAUSED
      there().defaultValue == "a"
    when: "it carries on with what was pulled"
      resume(c)
      runAt(c, 110)
    then:
      there().defaultValue == "x"
  }

  def "what would only be done at points already applied isn't pulled"() {
    given:
      def tofu = newFeature()
      def r = draft([values([(10): "a", (20): "b"])])
      def c = enable(copy(r, 100))
      runAt(c, 100)
      api.pause(c.id, ling.id)
      update(r, [values([(10): "a", (20): "b"]), values([(10): "x"], tofu)])
    expect:
      with(of(look(c), FV_DEFAULT, tofu)) {
        leftOut == ScheduledRolloutLeftOutReason.ALREADY_APPLIED
        change == ScheduledRolloutPullChange.NEW
        steps(it) == [[0, null, null, "x"]]
      }
    when:
      pull(c)
    then:
      get(c).featureValues*.featureId == [feature.id]
      with(new JsonSlurper().parseText(links(c).last().summary)) { leftOut*.reason == ["ALREADY_APPLIED"] }
  }

  def "what has been done stays, with nothing more to do or gone from the original"() {
    given:
      def tofu = newFeature()
      def r = draft([values([(10): "a", (20): "b"]), values([(10): "x"], tofu)])
      def c = enable(copy(r, 100))
      runAt(c, 100)
      api.pause(c.id, ling.id)
      update(r, [values([(10): "a", (20): "c"]), values([(10): "x"], tofu)])
    expect:
      with(of(look(c), FV_DEFAULT, tofu)) {
        change == ScheduledRolloutPullChange.KEPT
        it.leftOut == null
        steps(it) == [[0, "x", "x", null]]
      }
    when:
      pull(c)
    then:
      does(c, feature) == [100: "a", 110: "c"]
      does(c, tofu) == [100: "x"]
    when:
      update(r, [values([(20): "y"], tofu)])
    then:
      with(of(look(c), FV_DEFAULT, feature)) {
        change == ScheduledRolloutPullChange.REMOVED
        steps(it) == [[0, "a", "a", null], [1, "c", null, null]]
      }
  }

  def "a new strategy isn't asked about if all it does is at points already applied"() {
    given:
      strategyThere("Uni")
      def r = draft([values([(10): "a", (20): "b"])])
      def c = enable(copy(r, 100))
      runAt(c, 100)
      api.pause(c.id, ling.id)
      def ref = inline(feature, "Uni", 50000, "ling")
      update(r, [covering(feature, byDefault(toValue(10, "a"), toValue(20, "b")), target(FV_INLINE, ref, toPercentage(10, 200000)))])
    expect:
      with(of(look(c), FV_INLINE)) {
        !it.needsMatch
        it.leftOut == ScheduledRolloutLeftOutReason.ALREADY_APPLIED
      }
  }

  def "a new strategy matched to one the copy was given itself keeps what that has done"() {
    given:
      def mine = strategyThere("Uni")
      def r = draft([values([(10): "a", (20): "b"])])
      def c = enable(copy(r, 100))
      update(c, [new ScheduledRolloutFeatureValueConfig().featureValueId(there().id).targets([byDefault(toValue(100, "a"), toValue(110, "b")),
        target(FV_INLINE, mine, toPercentage(100, 300000), toPercentage(110, 400000))])])
      runAt(c, 100)
      api.pause(c.id, ling.id)
      def ref = inline(feature, "Uni", 50000, "ling")
      update(r, [covering(feature, byDefault(toValue(10, "a"), toValue(20, "b")), target(FV_INLINE, ref, toPercentage(20, 900000)))])
      def asked = of(look(c), FV_INLINE)
    when:
      pull(c) { it.matches([new ScheduledRolloutMatch().targetId(asked.upstreamTargetId).strategyRef(mine)]) }
    then:
      of(get(c), FV_INLINE).steps.collect { [minutes(it.at), it.percentage.set] } == [[100, 300000], [110, 900000]]
  }

  def "two points can't be put together, whatever each is for"() {
    given:
      def tofu = newFeature()
      def r = draft([values([(10): "a"]), values([(20): "x"], tofu)])
      def c = copy(r, 100)
      update(r, [values([(10): "b"]), values([(20): "y"], tofu)])
    expect:
      refusal { pull(c) { it.times([new ScheduledRolloutPullTime().upstreamAt(at(20)).at(at(100))]) } } == ["INVALID"]
  }

  def "a copy that is archived isn't listed"() {
    given:
      def r = draft([values([(10): "a"])])
      def (kept, archived) = [copy(r, 100), copy(r, 200)]
      enable(archived)
      api.cancel(archived.id, ling.id)
      api.archive(archived.id, ling.id)
    expect:
      api.links(r.id, ling.id).copies*.id == [kept.id]
  }

  def "an overdue point needs a new time before a paused one can pull"() {
    given:
      def r = draft([values([(10): "a", (20): "b"])])
      def c = enable(copy(r, 100))
      runAt(c, 100)
      api.pause(c.id, ling.id)
      clock.at = start.plusSeconds(130 * 60)
      update(r, [values([(10): "a", (20): "c"])])
    expect:
      refusal { pull(c) } == ["POINT_IN_PAST"]
      pull(c) { it.times([new ScheduledRolloutPullTime().upstreamAt(at(20)).at(at(150))]) }.points == [at(100), at(150)]
  }

  def "only strategies that are new have to be matched"() {
    given:
      def ref = inline(feature, "Kwong Pastry", 50000, "ling")
      def mine = strategyThere("Kwong Pastry")
      def theirs = strategyThere("chago")
      def r = draft([covering(feature, target(FV_INLINE, ref, toPercentage(10, 200000)))])
      def source = r.featureValues[0].targets[0].id
      def c = copy(r, 100, isaan.id, [new ScheduledRolloutMatch().targetId(source).strategyRef(mine)])
      def other = inline(feature, "Uni", 50000, "ling")
      update(r, [covering(feature, target(FV_INLINE, ref, toPercentage(10, 300000)), target(FV_INLINE, other, toPercentage(10, 250000)))])
    when:
      def t = look(c).featureValues[0].targets
      def known = t.find { it.upstreamTargetId == source }
      def asked = t.find { it.upstreamTargetId != source }
      def match = { String to -> [new ScheduledRolloutMatch().targetId(asked.upstreamTargetId).strategyRef(to)] }
    then:
      [known.needsMatch, known.strategyRef, known.strategyName] == [false, mine, "Kwong Pastry"]
      steps(known) == [[0, 200000, 300000, null]]
      asked.needsMatch
      asked.strategyName == "Uni"
      asked.candidates*.strategyRef == [theirs]
      steps(asked) == [[0, null, 250000, null]]
      refusal { pull(c) } == ["MATCH_NEEDED"]
      refusal { pull(c) { it.matches([new ScheduledRolloutMatch().targetId(source).strategyRef(theirs)]) } } as Set == ["INVALID", "MATCH_NEEDED"] as Set
    when: "it is left out"
      pull(c) { it.matches(match(null)) }
    then:
      get(c).featureValues[0].targets*.strategyRef == [mine]
      new JsonSlurper().parseText(links(c).last().summary).leftOut*.reason == ["CHOSEN"]
      !get(c).upstream.changesToPull
    when: "it is asked about again the next time"
      update(r, [covering(feature, target(FV_INLINE, ref, toPercentage(10, 350000)), target(FV_INLINE, other, toPercentage(10, 250000)))])
      pull(c) { it.matches(match(theirs)) }
    then:
      get(c).featureValues[0].targets.collectEntries { [it.strategyRef, it.steps*.percentage*.set] } == [(mine): [350000], (theirs): [250000]]
    when:
      update(r, [covering(feature, target(FV_INLINE, ref, toPercentage(10, 350000)), target(FV_INLINE, other, toPercentage(10, 260000)))])
    then: "and not once it has it"
      look(c).featureValues[0].targets.every { !it.needsMatch }
  }

  def "something the copy was given itself becomes the original's, and keeps what it has done"() {
    given:
      def tofu = newFeature()
      def r = draft([values([(10): "a", (20): "b"])])
      def c = enable(copy(r, 100))
      def own = new ScheduledRolloutFeatureValueConfig().featureValueId(there(tofu).id).targets([byDefault(toValue(100, "mine"), toValue(110, "m2"))])
      update(c, [new ScheduledRolloutFeatureValueConfig().featureValueId(there().id).targets([byDefault(toValue(100, "a"), toValue(110, "b"))]), own])
      runAt(c, 100)
      api.pause(c.id, ling.id)
      update(r, [values([(10): "a", (20): "b"]), values([(10): "x", (20): "y"], tofu)])
    expect:
      with(of(look(c), FV_DEFAULT, tofu)) {
        change == ScheduledRolloutPullChange.KEPT
        steps(it) == [[0, "mine", "mine", "x"], [1, "m2", "y", null]]
      }
      look(c).featureValues.find { it.featureId == tofu.id }.targets.size() == 1
    when:
      pull(c)
    then:
      does(c, tofu) == [100: "mine", 110: "y"]
      targets(c).every { it.upstreamTarget != null }
  }

  def "a strategy that is gone from the copy's environment stays as it was"() {
    given:
      def ref = inline(feature, "Uni", 50000, "ling")
      def r = draft([covering(feature, target(FV_INLINE, ref, toPercentage(10, 200000)), byDefault(toValue(20, "a")))])
      def mine = strategyThere("Uni")
      def source = of(r, FV_INLINE).id
      def c = enable(copy(r, 100, isaan.id, [new ScheduledRolloutMatch().targetId(source).strategyRef(mine)]))
      update(r, [covering(feature, target(FV_INLINE, ref, toPercentage(10, 200000)), byDefault(toValue(20, "b")))])
    when: "it goes without anyone noticing"
      def fv = there()
      fv.rolloutStrategies = []
      fv.save()
    then:
      with(of(look(c), FV_INLINE)) {
        leftOut == ScheduledRolloutLeftOutReason.NOT_THERE
        change == ScheduledRolloutPullChange.REMOVED
      }
    when: "it is known to be gone"
      def t = targets(c).find { it.targetType == FV_INLINE }
      t.state = io.featurehub.mr.model.ScheduledRolloutTargetState.ORPHANED
      t.save()
    then:
      of(look(c), FV_INLINE).change == ScheduledRolloutPullChange.KEPT
      of(pull(c), FV_INLINE).strategyRef == mine
  }

  def "an archived feature goes from the copy"() {
    given:
      def tofu = newFeature()
      def r = draft([values([(10): "a"]), values([(20): "x"], tofu)])
      def c = copy(r, 100)
      update(r, [values([(10): "a"]), values([(20): "x", (30): "y"], tofu)])
      applicationSqlApi.deleteApplicationFeature(app1.id, tofu.key)
    expect: "and so do the points that were only for it"
      points(look(c)) == [[KEPT, 10, 100, 100], [REMOVED, null, 110, 110]]
      with(of(look(c), FV_DEFAULT, tofu)) {
        leftOut == ScheduledRolloutLeftOutReason.FEATURE_ARCHIVED
        change == ScheduledRolloutPullChange.REMOVED
      }
      pull(c).featureValues*.featureId == [feature.id]
  }

  def "its choices of what to unlock are kept, and it is asked about what it adds"() {
    given:
      def tofu = newFeature()
      [there(), there(tofu)].each { it.locked = true; it.save() }
      def r = draft([values([(10): "a"])])
      def c = copy(r, 100)
      update(c, [new ScheduledRolloutFeatureValueConfig().featureValueId(there().id).unlock(true).relockAtEnd(true)
        .targets([byDefault(toValue(100, "a"))])])
      enable(c)
      update(r, [values([(10): "b"]).unlock(false), values([(10): "x"], tofu)])
      def unlock = { Feature f -> new ScheduledRolloutPullUnlock().featureValueId(there(f).id).relockAtEnd(false) }
    expect:
      look(c).featureValues*.locked == [true, true]
      refusal { pull(c) } == ["LOCKED"]
      refusal { pull(c) { it.unlock([unlock(feature)]) } } == ["INVALID"]
    when:
      def pulled = pull(c) { it.unlock([unlock(tofu)]) }
    then:
      pulled.featureValues.collectEntries { [it.featureId, [it.unlock, it.relockAtEnd]] } == [(feature.id): [true, true], (tofu.id): [true, false]]
      ticks(c).size() == 1
  }

  def "it is refused while it is running, or if either has changed since it was looked at"() {
    given:
      def r = draft([values([(10): "a", (20): "b"])])
      def c = enable(copy(r, 100))
      update(r, [values([(10): "a", (20): "c"])])
      def p = look(c)
      def wanted = new PullScheduledRollout().version(p.version).upstreamRevision(p.upstreamRevision)
    when: "the original changes"
      update(r, [values([(10): "a", (20): "d"])])
    then:
      refusal { api.pull(c.id, wanted, ling.id) } == ["VERSION"]
      refusal { api.skipPull(c.id, p.upstreamRevision, ling.id) } == ["VERSION"]
    when: "the copy does"
      def again = look(c)
      runAt(c, 100)
    then:
      refusal { api.pull(c.id, new PullScheduledRollout().version(again.version).upstreamRevision(again.upstreamRevision), ling.id) } == ["VERSION"]
      refusal { pull(c) } == ["STATUS"]
      does(c) == [100: "a", 110: "b"]
  }

  def "a running one is paused and pulled to together, and stays paused"() {
    given:
      def r = draft([values([(10): "a", (20): "b"])])
      def c = enable(copy(r, 100))
      runAt(c, 100)
      update(r, [values([(10): "a", (20): "c"])])
    when:
      def pulled = pull(c) { it.pause(true) }
    then:
      pulled.status == ScheduledRolloutStatus.PAUSED
      pulled.pauseReason == ScheduledRolloutPauseReason.USER
      does(c) == [100: "a", 110: "c"]
      links(c)*.linkAction == ["LINKED", "PULLED"]
    when: "asked to pause one that is paused already"
      update(r, [values([(10): "a", (20): "d"])])
    then:
      pull(c) { it.pause(true) }.status == ScheduledRolloutStatus.PAUSED
      does(c) == [100: "a", 110: "d"]
    when: "asked to pause one that hasn't started"
      api.cancel(c.id, ling.id)
      def c2 = enable(copy(r, 200))
      update(r, [values([(10): "a", (20): "e"])])
    then:
      pull(c2) { it.pause(true) }.status == ScheduledRolloutStatus.SCHEDULED
      does(c2) == [200: "a", 210: "e"]
  }

  def "a running one isn't paused if it can't be pulled to"() {
    given:
      def r = draft([values([(10): "a", (20): "b"])])
      def c = enable(copy(r, 100))
      runAt(c, 100)
      update(r, [values([(10): "a", (20): "c"])])
      def p = look(c)
      def reviewed = { new PullScheduledRollout().version(p.version).upstreamRevision(p.upstreamRevision).pause(true) }
    expect: "a time before a point that has been applied"
      refusal { api.pull(c.id, reviewed().times([new ScheduledRolloutPullTime().upstreamAt(at(20)).at(at(-5))]), ling.id) } == ["POINT_APPLIED"]
      get(c).status == ScheduledRolloutStatus.RUNNING
      get(c).version == p.version
    when: "someone else changes it after it was looked at, and has it carry on"
      api.pause(c.id, ling.id)
      edit(c, [(100): "a", (115): "tofu"])
      api.resume(c.id, new ResumeScheduledRollout().version(get(c).version), ling.id)
    then:
      refusal { api.pull(c.id, reviewed(), ling.id) } == ["VERSION"]
      get(c).status == ScheduledRolloutStatus.RUNNING
      does(c) == [100: "a", 115: "tofu"]
  }

  def "changes that are skipped aren't mentioned again until there are more, which bring them too"() {
    given:
      def r = draft([values([(10): "a", (20): "b"])])
      def c = copy(r, 100)
      update(r, [values([(10): "a", (20): "c"])])
      def was = stored(c).configRevision
    when:
      def skipped = api.skipPull(c.id, stored(r).configRevision, ling.id)
    then:
      !skipped.upstream.changesToPull
      does(c) == [100: "a", 110: "b"]
      stored(c).configRevision == was
      links(c)*.linkAction == ["LINKED", "SKIPPED"]
      refusal { api.skipPull(c.id, stored(r).configRevision, ling.id) } == ["NOTHING_TO_DO"]
    when:
      update(r, [values([(10): "z", (20): "c"])])
    then:
      get(c).upstream.changesToPull
    when:
      pull(c)
    then:
      does(c) == [100: "z", 110: "c"]
  }

  def "once unlinked it can't pull, and its own copies stay linked to it"() {
    given:
      def r = draft([values([(10): "a"])])
      def c = copy(r, 100)
      def ofCopy = copy(c, 200, env1.id)
    when:
      def unlinked = api.unlink(c.id, ling.id)
    then:
      unlinked.upstream == null
      stored(c).copiedFrom.id == r.id
      look(c) == null
      api.pull(c.id, new PullScheduledRollout().version(1).upstreamRevision(1), ling.id) == null
      links(c)*.linkAction == ["LINKED", "SEVERED"]
      api.links(r.id, ling.id).copies == []
      api.links(c.id, ling.id).copies*.id == [ofCopy.id]
      refusal { api.unlink(c.id, ling.id) } == ["NOTHING_TO_DO"]
  }

  def "one that is unlinked while it is being pulled to says so"() {
    given:
      def r = draft([values([(10): "a"])])
      def c = copy(r, 100)
      update(r, [values([(10): "b"])])
      def pull = new PullScheduledRollout().version(look(c).version).upstreamRevision(stored(r).configRevision)
      def looks = 0
      def unlinksSecondTime = [organizationId: {
        if (++looks == 2) api.unlink(c.id, ling.id)
        convertUtils.organizationId()
      }] as Conversions
      def slow = new ScheduledRolloutSqlApi(unlinksSecondTime, permissions, configuration, converter, executor, stepBacks, relocker,
        notices, clock, copies, pulls)
    when:
      doing(slow, c, pull, ling.id)
    then: "it is looked at again as when either has changed, and finds that it isn't linked"
      def e = thrown(ScheduledRolloutApi.Refused)
      e.reasons*.code*.name() == ["VERSION"]
      e.reasons*.message == ["It isn't linked to the original any more"]
    where:
      doing << [{ on, which, how, by -> on.pull(which.id, how, by) }, { on, which, how, by -> on.skipPull(which.id, how.upstreamRevision, by) }]
  }

  def "a change goes down a chain one pull at a time"() {
    given:
      def r = draft([values([(10): "a", (20): "b"])])
      def b = copy(r, 100)
      def c = copy(b, 200, env1.id)
      update(r, [values([(10): "a", (20): "x"])])
    expect:
      get(b).upstream.changesToPull
      !get(c).upstream.changesToPull
    when: "it is given other times as it is pulled"
      pull(b) { it.times([10, 20].collect { new ScheduledRolloutPullTime().upstreamAt(at(it)).at(at(it + 300)) }) }
    then:
      get(c).upstream.changesToPull
      points(look(c)) == [[KEPT, 310, 200, 200], [KEPT, 320, 210, 210]]
    when:
      pull(c)
    then:
      does(c) == [200: "a", 210: "x"]
  }

  def "copies know their points however the original's are moved"() {
    given:
      def r = draft([values([(10): "a", (20): "b", (30): "c"])])
      def c = copy(r, 100)
    when: "each to where the next was"
      update(r, [values([(20): "a", (30): "b", (40): "x"])])
    then:
      points(look(c)) == [[KEPT, 20, 100, 100], [KEPT, 30, 110, 110], [KEPT, 40, 120, 120]]
    when: "one goes, and another takes its time later"
      update(r, [values([(20): "a", (40): "x"])])
      update(r, [values([(20): "a", (30): "new", (40): "x"])])
    then:
      points(look(c)) == [[KEPT, 20, 100, 100], [REMOVED, null, 110, 110], [NEW, 30, 110, 110], [KEPT, 40, 120, 120]]
  }

  /** changes when the default is what, saying which point each was */
  ScheduledRollout edit(ScheduledRollout r, DbFeatureValue fv, Map<Integer, Object> v, Map<Integer, Integer> was) {
    api.update(r.id, new UpdateScheduledRollout().name(r.name).timeZone("UTC").version(get(r).version)
      .points(was.collect { new ScheduledRolloutKeptPoint().at(at(it.key)).was(at(it.value)) })
      .featureValues([new ScheduledRolloutFeatureValueConfig().featureValueId(fv.id)
        .targets([byDefault(*v.collect { m, value -> toValue(m, value) })])]), ling.id)
  }

  def "a point that hasn't changed stays the same one when another is added and one goes"() {
    given:
      def r = draft([values([(10): "a", (20): "b"])])
      def c = copy(r, 40)
      edit(c, [(40): "a", (90): "b"])
    when: "the copy is changed, by a client that doesn't say which is which"
      edit(c, [(20): "new", (40): "a"])
    then: "what is left can't be told apart, so it isn't linked wrongly"
      points(look(c)) == [[REMOVED, null, 20, 20], [KEPT, 10, 40, 40], [NEW, 20, 50, 50]]
    when: "the original is"
      def c2 = copy(r, 100)
      update(r, [values([(5): "new", (10): "a"])])
    then:
      points(look(c2)) == [[NEW, 5, 95, 95], [KEPT, 10, 100, 100], [REMOVED, null, 110, 110]]
  }

  def "points are the same ones when each is moved, though they do the same thing"() {
    given:
      def r = draft([values([(10): "a", (20): "a", (30): "b"])])
      def c = copy(r, 100)
    when:
      update(r, [values([(20): "a", (30): "a", (40): "b"])])
    then:
      points(look(c)) == [[KEPT, 20, 100, 100], [KEPT, 30, 110, 110], [KEPT, 40, 120, 120]]
  }

  def "whoever changes it can say which point is which"() {
    given:
      def r = draft([values([(10): "a", (20): "b"])])
      def c = copy(r, 40)
    when: "the first goes, the second is moved to before where it was, and there is a new one"
      edit(c, there(), [(35): "b", (60): "new"], [(35): 50])
    then:
      points(look(c)) == [[NEW, 10, 25, 25], [KEPT, 20, 35, 35], [REMOVED, null, 60, 60]]
    when: "the original's change places"
      def c2 = copy(r, 100)
      edit(r, fv(feature), [(5): "b", (30): "a"], [(5): 20, (30): 10])
    then:
      points(look(c2)).collect { it.take(3) } == [[KEPT, 30, 100], [KEPT, 5, 110]]
    when: "none of them are the ones it had"
      def c3 = copy(r, 200)
      edit(r, fv(feature), [(5): "b", (30): "a"], [:])
    then:
      points(look(c3))*.first() as Set == [NEW, REMOVED] as Set
  }

  def "what is said of the points has to be so"() {
    given:
      def r = draft([values([(10): "a", (20): "b"])])
    expect:
      refusal { edit(r, fv(feature), [(10): "a", (30): "b"], was) } == ["INVALID"]
      does(r) == [10: "a", 20: "b"]
    where:
      was << [[(10): 11], [(20): 20], [(10): 10, (30): 10]]
  }

  def "one that has been applied can't be said to be another"() {
    given:
      def r = enable(draft([values([(10): "a", (20): "b"])]))
      runAt(r, 10)
      api.pause(r.id, ling.id)
    expect:
      refusal { edit(r, fv(feature), [(10): "a", (30): "b"], [(30): 10]) } == ["INVALID"]
      edit(r, fv(feature), [(10): "a", (30): "b"], [(30): 20]).points == [at(10), at(30)]
  }

  def "a new point is suggested for when it can still be"() {
    given: "a copy with points of its own before its first linked one"
      def r = draft([values([(10): "a", (60): "b"])])
      def c = enable(copy(r, 100))
      edit(c, [(80): "own", (95): "own2", (100): "a", (150): "b"])
      runAt(c, 80)
      runAt(c, 95)
      api.pause(c.id, ling.id)
      // they can be run before they are due
      clock.at = start
      update(r, [values([(0): "x", (5): "y", (10): "a", (60): "b"])])
    when:
      def p = look(c)
      def (x, y) = p.points.findAll { it.state == NEW }.collect { minutes(it.at) }
    then: "in order, after what has been applied and before the one it comes before"
      p.points*.state == [APPLIED, APPLIED, NEW, NEW, KEPT, KEPT]
      x > 95
      y > x
      y < 100
    when:
      pull(c)
    then: "and is taken"
      does(c) == [80: "own", 95: "own2", (x): "x", (y): "y", 100: "a", 150: "b"]
  }

  def "a new point isn't suggested for a time that has gone by"() {
    given:
      def r = draft([values([(10): "a", (60): "c"])])
      def c = enable(copy(r, 100))
      runAt(c, 100)
      api.pause(c.id, ling.id)
      clock.at = start.plusSeconds(130 * 60 + 20)
      update(r, [values([(10): "a", (20): "b", (60): "c"])])
    when:
      def p = look(c)
      def b = minutes(p.points.find { it.state == NEW }.at)
    then:
      b > 131
      b < 150
      p.points.collect { minutes(it.spacedAt) } == [100, b, b + 40]
    when:
      pull(c)
    then:
      does(c) == [100: "a", (b): "b", 150: "c"]
  }

  def "a new point is an hour off when what is to follow it is overdue too"() {
    given:
      def r = draft([values([(10): "a", (60): "d"])])
      def c = enable(copy(r, 100))
      runAt(c, 100)
      api.pause(c.id, ling.id)
      clock.at = start.plusSeconds(200 * 60)
      update(r, [values([(10): "a", (20): "b", (30): "c", (60): "d", (70): "e"])])
    when:
      def p = look(c)
      def new_ = p.points.findAll { it.state == NEW }.collect { minutes(it.at) }
    then:
      new_.every { it > 201 }
      new_.toSet().size() == 3
    when: "the overdue one is given a time, as it has to be"
      pull(c) { it.times([new ScheduledRolloutPullTime().upstreamAt(at(60)).at(at(400))]) }
    then:
      does(c).values() as Set == ["a", "b", "c", "d", "e"] as Set
  }

  /** a copy that has applied its first point, whose next is due at 150, and whose original has a new one between them */
  ScheduledRollout pausedWithNew(int now) {
    def r = draft([values([(10): "a", (60): "c"])])
    def c = enable(copy(r, 100))
    runAt(c, 100)
    api.pause(c.id, ling.id)
    clock.at = start.plusSeconds(now * 60 + 20)
    update(r, [values([(10): "a", (20): "b", (30): "bb", (60): "c"])])
    c
  }

  def "new points are when they were looked at, however long that was ago"() {
    given:
      def c = pausedWithNew(now)
      def p = look(c)
      def (b, bb) = p.points.findAll { it.state == NEW }.collect { minutes(it.at) }
      clock.at = clock.at.plusSeconds(later * 60)
    when: "the one after them is moved to just after the first, which is when it might be now"
      pullAs(c, p) { if (move) it.times([new ScheduledRolloutPullTime().upstreamAt(at(60)).at(at(bb + move))]) }
    then:
      does(c) == [100: "a", (b): "b", (bb): "bb", (move ? bb + move : 150): "c"]
    where:
      now | later | move
      130 | 3     | 0    // halfway to the next
      200 | 5     | 2    // an hour off, as the next is overdue
      200 | 5     | 5
      105 | 3     | 0    // as far from the first as in the original
  }

  def "it has to be known when new points were looked at, if when they are depends on it"() {
    given:
      def c = pausedWithNew(130)
      def p = look(c)
      def time = { int theirs, int mine -> new ScheduledRolloutPullTime().upstreamAt(at(theirs)).at(at(mine)) }
    expect: "even if it is only known of the first, as the second is that far after it"
      refusal { pullAs(c, p) { it.previewedAt(null) } } == ["INVALID"]
      refusal { pullAs(c, p) { it.previewedAt(null).times([time(20, 140)]) } } == ["INVALID"]
      refusal { pullAs(c, p) { it.previewedAt(at(135)) } } == ["INVALID"]
    when:
      pullAs(c, p) { it.previewedAt(null).times([time(20, 140), time(30, 145)]) }
    then:
      does(c) == [100: "a", 140: "b", 145: "bb", 150: "c"]
  }

  def "it doesn't have to be known when it was looked at, if that makes no difference"() {
    given:
      def c = pausedWithNew(105)
    when:
      pullAs(c, look(c)) { it.previewedAt(null) }
    then:
      does(c) == [100: "a", 110: "b", 120: "bb", 150: "c"]
  }

  def "times that have gone by since they were looked at are refused"() {
    given:
      def c = pausedWithNew(130)
      def p = look(c)
      clock.at = start.plusSeconds(149 * 60)
    expect:
      refusal { pullAs(c, p) }.toSet() == ["POINT_IN_PAST"].toSet()
  }

  def "a draft's new points can be whenever they are, as it isn't enabled"() {
    given:
      def r = draft([values([(10): "a"])])
      def c = copy(r, 20)
      clock.at = start.plusSeconds(500 * 60)
      update(r, [values([(5): "z", (10): "a"])])
    expect:
      points(look(c)) == [[NEW, 5, 15, 15], [KEPT, 10, 20, 20]]
  }

  def "only those who look after it can pull, skip or unlink, and only from what they can see"() {
    given:
      def r = draft([values([(10): "a"])])
      def c = copy(r, 100)
      update(r, [values([(10): "b"])])
      def fiona = person("Fiona")
      setRoles(fiona, ALL_ROLES, isaan.id)
      def orm = person("Ormkorn", [] as Set)
      setRoles(orm, ALL_ROLES, isaan.id)
      api.setEditors(c.id, [orm.id], ling.id)
      def wanted = new PullScheduledRollout().version(get(c).version).upstreamRevision(stored(r).configRevision)
    when:
      [{ look(c, fiona.id) }, { api.pull(c.id, wanted, fiona.id) }, { api.skipPull(c.id, wanted.upstreamRevision, fiona.id) },
       { api.unlink(c.id, fiona.id) }].each { Closure tried ->
        try {
          tried()
          assert false
        } catch (ScheduledRolloutApi.NotAllowed ignored) {
        }
      }
    then:
      get(c).upstream.changesToPull
    and: "Ormkorn can't see the original, so is told nothing of it and can only unlink it"
      look(c, orm.id) == null
      api.pull(c.id, wanted, orm.id) == null
      api.skipPull(c.id, wanted.upstreamRevision, orm.id) == null
      with(api.links(c.id, orm.id).upstream) { [it.id, it.name, it.environmentName, it.status, it.changesToPull, it.owner, it.revision, it.whoUpdated] == [null] * 8 }
      api.get(c.id, orm.id).upstream.changesToPull == null
      api.unlink(c.id, orm.id).upstream == null
    and: "copies someone can't see aren't there"
      def again = copy(r, 100)
      api.links(r.id, ling.id).copies*.id == [again.id]
      api.links(r.id, person("Juad").id).copies == []
      api.links(r.id, UUID.randomUUID()) == null
  }

  def "there has to be something left to pull"() {
    given:
      def tofu = newFeature()
      def r = draft([values([(10): "a"])])
      def c = copy(r, 100)
      update(r, [values([(10): "a"], tofu)])
      applicationSqlApi.deleteApplicationFeature(app1.id, tofu.key)
    expect:
      refusal { pull(c) } == ["NOTHING_TO_DO"]
      does(c) == [100: "a"]
  }
}
