package io.featurehub.db.scheduledrollout

import groovy.transform.CompileStatic
import io.ebean.test.LoggedSql
import io.featurehub.db.api.Opts
import io.featurehub.db.api.ScheduledRolloutApi
import io.featurehub.db.model.DbAcl
import io.featurehub.db.model.DbGroupMember
import io.featurehub.db.model.DbGroupMemberKey
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.query.QDbFeatureValue
import io.featurehub.db.services.ScheduledRollouts
import io.featurehub.mr.model.CreateApplication
import io.featurehub.mr.model.CreateEnvironment
import io.featurehub.mr.model.CreateGroup
import io.featurehub.mr.model.CreatePortfolio
import io.featurehub.mr.model.CreateScheduledRollout
import io.featurehub.mr.model.EnvironmentGroupRole
import io.featurehub.mr.model.Feature
import io.featurehub.mr.model.FeatureValueType
import io.featurehub.mr.model.RoleType
import io.featurehub.mr.model.RolloutStrategyInstance
import io.featurehub.mr.model.ScheduledRollout
import io.featurehub.mr.model.ScheduledRolloutArchiveReason
import io.featurehub.mr.model.ScheduledRolloutFeatureValueConfig
import io.featurehub.mr.model.ScheduledRolloutImpact
import io.featurehub.mr.model.ScheduledRolloutImpactRequest
import io.featurehub.mr.model.ScheduledRolloutPauseReason
import io.featurehub.mr.model.ScheduledRolloutPreviewRequest
import io.featurehub.mr.model.ScheduledRolloutProblemCode
import io.featurehub.mr.model.ScheduledRolloutRefusalCode
import io.featurehub.mr.model.ScheduledRolloutStatus
import io.featurehub.mr.model.ScheduledRolloutStep
import io.featurehub.mr.model.ScheduledRolloutTargetType
import io.featurehub.mr.model.UpdateGroup
import io.featurehub.mr.model.UpdateScheduledRollout

import java.time.temporal.ChronoUnit

import static io.featurehub.mr.model.ScheduledRolloutTargetType.*

class ScheduledRolloutManageSpec extends ScheduledRolloutSpecification {
  // ---- drafts

  def "a draft keeps everything it is given, and says who made it"() {
    given:
      def ref = inline(feature, "หลิงหลิง", 100000, "char-siu")
    when:
      def r = draft([covering(feature, byDefault(toValue(10, null), toValue(20, "uni")),
        target(FV_INLINE, ref, toPercentage(10, 300000))).unlock(true).relockAtEnd(true)])
    then:
      r.status == ScheduledRolloutStatus.DRAFT
      r.name == "Always Wonder"
      r.timeZone == "Asia/Bangkok"
      r.owner.id == ling.id
      r.createdBy.id == ling.id
      r.enabler == null
      r.canEdit
      r.points == [at(10), at(20)]
      with(r.featureValues[0]) {
        featureKey == feature.key
        unlock
        relockAtEnd
        targets.find { it.type == FV_DEFAULT }.steps*.value*.set == [null, "uni"]
        targets.find { it.type == FV_DEFAULT }.steps*.percentage == [null, null]
        targets.find { it.type == FV_INLINE }.strategyName == "หลิงหลิง"
        targets.find { it.type == FV_INLINE }.steps*.percentage*.set == [300000]
        targets.find { it.type == FV_INLINE }.steps*.value == [null]
      }
      ticks(r).isEmpty()
      api.list(env1.id, false, ling.id)*.id.contains(r.id)
      api.listForFeature(env1.id, feature.key, false, ling.id)*.id == [r.id]
  }

  def "what doesn't make sense is refused: #why"() {
    given:
      def ref = inline(feature, "lingling", 100000, "char-siu")
      def number = newFeature(FeatureValueType.NUMBER)
      def bool = newFeature(FeatureValueType.BOOLEAN)
    expect:
      refusal { draft(config.rehydrate(this, this, this).call(feature, ref, number, bool)) } == codes
    where:
      why                                   | codes                       | config
      "nothing covered"                     | ["INVALID"]                 | { f, s, n, b -> [] }
      "nothing to change"                   | ["INVALID"]                 | { f, s, n, b -> [covering(f)] }
      "a target with no steps"              | ["INVALID"]                 | { f, s, n, b -> [covering(f, byDefault())] }
      "a feature value there twice"         | ["INVALID"]                 | { f, s, n, b -> [values([(10): "a"]), values([(20): "b"])] }
      "a target there twice"                | ["INVALID"]                 | { f, s, n, b -> [covering(f, byDefault(toValue(10, "a")), byDefault(toValue(20, "b")))] }
      "a point there twice"                 | ["INVALID"]                 | { f, s, n, b -> [covering(f, byDefault(toValue(10, "a"), toValue(10, "b")))] }
      "a point that isn't a whole minute"   | ["INVALID"]                 | { f, s, n, b -> [covering(f, byDefault(toValue(10, "a").at(at(10).plusSeconds(1))))] }
      "a step that changes nothing"         | ["INVALID"]                 | { f, s, n, b -> [covering(f, byDefault(new ScheduledRolloutStep().at(at(10))))] }
      "a percentage for the default value"  | ["INVALID"]                 | { f, s, n, b -> [covering(f, byDefault(toPercentage(10, 5)))] }
      "a percentage over 100%"              | ["INVALID"]                 | { f, s, n, b -> [covering(f, target(FV_INLINE, s, toPercentage(10, 1000001)))] }
      "a strategy's percentage removed"     | ["INVALID"]                 | { f, s, n, b -> [covering(f, target(FV_INLINE, s, toPercentage(10, null)))] }
      "a value of the wrong type"           | ["INVALID"]                 | { f, s, n, b -> [values([(10): "tofu"], n)] }
      "a boolean set to nothing"            | ["INVALID"]                 | { f, s, n, b -> [values([(10): null], b)] }
      "a strategy that isn't there"         | ["TARGET_MISSING"]          | { f, s, n, b -> [covering(f, target(FV_INLINE, "none", toPercentage(10, 5)))] }
      "a shared strategy not attached"      | ["TARGET_MISSING"]          | { f, s, n, b -> [covering(f, target(FV_APP_LINK, UUID.randomUUID(), toPercentage(10, 5)))] }
      "a group it isn't in"                 | ["TARGET_MISSING"]          | { f, s, n, b -> [covering(f, target(FG_VALUE, UUID.randomUUID(), toValue(10, "a")))] }
      "too many points"                     | ["LIMIT"]                   | { f, s, n, b -> [covering(f, byDefault(*(1..101).collect { toValue(it, "a") }))] }
  }

  def "a name, description and time zone are checked"() {
    expect:
      refusal {
        api.create(env1.id, new CreateScheduledRollout().name(name).description(description).timeZone(zone)
          .featureValues([values([(10): "tofu"])]), ling.id)
      } == ["INVALID"]
    where:
      name        | description   | zone
      " "         | null          | null
      "u" * 121   | null          | null
      "uni"       | "u" * 1001    | null
      "uni"       | null          | "Asia/Isaan"
  }

  def "a preview says what will be served after each point, and which would be too much"() {
    given:
      def ref = inline(feature, "lingling", 100000, "char-siu")
      inline(feature, "ormkorn", 500000, "uni")
    when:
      def preview = api.preview(new ScheduledRolloutPreviewRequest().environmentId(env1.id).featureValues([
        covering(feature, target(FV_INLINE, ref, toPercentage(10, 300000), toPercentage(20, 600000)), byDefault(toValue(20, "orm")))]), ling.id)
    then:
      with(preview.featureValues[0]) {
        points*.at == [at(10), at(20)]
        points*.value == [null, "orm"]
        points[0].strategies*.percentage == [300000, 500000]
        points[0].problems.isEmpty()
        points[1].strategies*.percentage == [600000, 500000]
        points[1].problems*.code == [ScheduledRolloutRefusalCode.PERCENTAGE_OVER_100]
      }
      fv(feature).rolloutStrategies*.percentage == [100000, 500000]
  }

  // ---- enabling

  def "enabling is refused with every reason"() {
    given: "someone with no UNLOCK, a locked value, a point in the past, and a ramp that goes over 100%"
      setRoles(ling, [RoleType.READ, RoleType.CHANGE_VALUE] as Set)
      def ref = inline(feature, "lingling", 100000, "char-siu")
      inline(feature, "ormkorn", 500000, "uni")
      def locked = newFeature(FeatureValueType.STRING, true)
      def live = newFeature()
      def other = enabled([values([(10): "a"], live)], person("Ormkorn"))
      def r = draft([covering(feature, target(FV_INLINE, ref, toPercentage(0, 200000), toPercentage(20, 600000))),
        values([(10): "tofu"], locked), values([(20): "b"], live)])
    when:
      api.enable(r.id, r.version, ling.id)
    then:
      def e = thrown(ScheduledRolloutApi.Refused)
      e.reasons*.code*.name() as Set == ["POINT_IN_PAST", "NO_PERMISSION", "PERCENTAGE_OVER_100", "LOCKED", "OVERLAP"] as Set
      !e.invalid
      e.reasons.find { it.code == ScheduledRolloutRefusalCode.LOCKED }.featureValueId == fv(locked).id
      with(e.reasons.find { it.code == ScheduledRolloutRefusalCode.OVERLAP }) {
        scheduledRolloutId == other.id
        scheduledRolloutName == "Always Wonder"
      }
      get(r).status == ScheduledRolloutStatus.DRAFT
      ticks(r).isEmpty()
  }

  def "locking again at the end needs the LOCK permission to enable"() {
    given:
      setRoles(ling, [RoleType.READ, RoleType.CHANGE_VALUE, RoleType.UNLOCK] as Set)
      feature = newFeature(FeatureValueType.STRING, true)
    expect:
      refusal { enabled([values([(10): "a"]).unlock(true).relockAtEnd(true)]) } == ["NO_PERMISSION"]
      enabled([values([(10): "a"]).unlock(true)]).status == ScheduledRolloutStatus.SCHEDULED
  }

  def "a feature value can be in many drafts, but only one that is live"() {
    given:
      def first = draft([values([(10): "a", (20): "b"])])
      def second = draft([values([(10): "c", (20): "d"])])
      first = api.enable(first.id, first.version, ling.id)
    expect:
      refusal { api.enable(second.id, second.version, ling.id) } == ["OVERLAP"]
    when: "the first is out of the way"
      switch (how) {
        case "disabled": api.disable(first.id, first.version, ling.id); break
        case "cancelled": api.cancel(first.id, ling.id); break
        case "completed": runAt(first, 10); runAt(first, 20); clock.at = start; break
      }
    then:
      api.enable(second.id, second.version, ling.id).status == ScheduledRolloutStatus.SCHEDULED
    where:
      how << ["disabled", "cancelled", "completed"]
  }

  def "of two enabled at once that cover the same feature value, one is refused"() {
    given:
      def drafts = (1..2).collect { draft([values([(10): "a"])]) }
      def results = Collections.synchronizedList([])
    when:
      drafts.collect { d -> Thread.start { results.add(refusal { api.enable(d.id, d.version, ling.id) }) } }*.join()
    then:
      results.sort { it.size() } == [[], ["OVERLAP"]]
      drafts.collect { get(it).status } as Set == [ScheduledRolloutStatus.DRAFT, ScheduledRolloutStatus.SCHEDULED] as Set
  }

  def "disabling makes it a draft again, that nobody has enabled"() {
    given:
      def r = enabled([values([(10): "a"])])
    when:
      r = api.disable(r.id, r.version, ling.id)
    then:
      r.status == ScheduledRolloutStatus.DRAFT
      r.enabler == null
      r.enabledAt == null
      ticks(r).isEmpty()
      runAt(r, 10).status == ScheduledRolloutStatus.DRAFT
      fv(feature).defaultValue == null
  }

  def "a version someone else has changed is refused"() {
    given:
      def r = draft([values([(10): "a"])])
      update(r, [values([(10): "b"])])
    expect:
      refusal { api.enable(r.id, r.version, ling.id) } == ["VERSION"]
  }

  // ---- what can be done when

  /** one in each status, with points at 10 and 20 minutes, the first already reached if it can be */
  ScheduledRollout inStatus(String status) {
    def config = [values([(10): "a", (20): "b"])]
    if (status == "DRAFT") return draft(config)
    def r = enabled(config)
    if (status == "SCHEDULED") return r
    r = runAt(r, 10)
    switch (status) {
      case "RUNNING": return r
      case "PAUSED": return api.pause(r.id, ling.id)
      case "COMPLETED": return runAt(r, 20)
      case "CANCELLED": return api.cancel(r.id, ling.id)
      case "ARCHIVED":
        api.cancel(r.id, ling.id)
        return api.archive(r.id, ling.id)
      default: // the two there is no asking for
        db.sqlUpdate("update fh_sched_rollout set status = :status where id = :id").setParameter("status", status)
          .setParameter("id", r.id).execute()
        return get(r)
    }
  }

  static final Map<String, List<String>> ALLOWED = [
    DRAFT               : ["edit", "enable"],
    SCHEDULED           : ["edit", "disable", "cancel"],
    RUNNING             : ["pause", "cancel"],
    PAUSED              : ["edit", "resume", "finish", "stepBack", "cancel"],
    STEPPING_BACK       : [],
    STEP_BACK_INCOMPLETE: ["stepBack", "cancel"],
    COMPLETED           : ["stepBack", "archive"],
    CANCELLED           : ["edit", "resume", "stepBack", "archive"],
    ARCHIVED            : ["unarchive"],
  ]
  static final List<String> ACTIONS = ["edit", "enable", "disable", "pause", "resume", "finish", "cancel", "stepBack", "archive", "unarchive"]

  def "#action when it is #status: allowed #allowed"() {
    given:
      def r = inStatus(status)
    when:
      def refused = refusal {
        switch (action) {
          case "edit": update(r, [values([(10): "a", (20): "c"])]); break
          case "enable": api.enable(r.id, r.version, ling.id); break
          case "disable": api.disable(r.id, r.version, ling.id); break
          case "pause": api.pause(r.id, ling.id); break
          case "resume": resume(r); break
          case "finish": api.finishNow(r.id, r.version, ling.id); break
          case "cancel": api.cancel(r.id, ling.id); break
          case "stepBack": stepBack(r, null); break
          case "archive": api.archive(r.id, ling.id); break
          case "unarchive": api.unarchive(r.id, ling.id); break
        }
      }
    then:
      refused == (allowed ? [] : ["STATUS"])
    where:
      [status, action] << [ALLOWED.keySet().toList(), ACTIONS].combinations()
      allowed = action in ALLOWED[status]
  }

  // ---- changing it

  def "only points still to come can be changed once it has started"() {
    given:
      def r = enabled([values([(10): "a", (20): "b", (30): "c"])])
      runAt(r, 10)
      api.pause(r.id, ling.id)
    expect:
      refusal { update(r, [values(config)]) } == codes
    where:
      config                                  | codes
      [(10): "a", (25): "b", (30): "d"]       | []
      [(10): "a"]                             | []
      [(10): "z", (20): "b", (30): "c"]       | ["POINT_APPLIED"]
      [(20): "b", (30): "c"]                  | ["POINT_APPLIED"]
      [(5): "z", (10): "a", (20): "b"]        | ["POINT_APPLIED"]
      [(10): "a", (11): "b"]                  | []
  }

  def "a point has to be at least a minute off when a live one is changed"() {
    given:
      def r = enabled([values([(10): "a", (20): "b"])])
      clock.at = start.plus(15, ChronoUnit.MINUTES).plusSeconds(1)
      runAt(r, 10)
      api.pause(r.id, ling.id)
      clock.at = start.plus(15, ChronoUnit.MINUTES).plusSeconds(1)
    expect:
      refusal { update(r, [values([(10): "a", (16): "b"])]) } == ["POINT_IN_PAST"]
      refusal { update(r, [values([(10): "a", (17): "b"])]) } == []
  }

  def "a feature value added to a live one has to be free, unlocked and allowed"() {
    given:
      def other = newFeature(FeatureValueType.STRING, locked)
      if (taken) enabled([values([(30): "z"], other)])
      def r = enabled([values([(10): "a"])])
      if (!allowed) setRoles(ling, [RoleType.READ, RoleType.CHANGE_VALUE] as Set)
    expect:
      refusal { update(r, [values([(10): "a"]), values([(20): "b"], other)]) } == codes
    where:
      locked | taken | allowed | codes
      false  | false | true    | []
      true   | false | true    | ["LOCKED"]
      false  | true  | true    | ["OVERLAP"]
      false  | false | false   | ["NO_PERMISSION"]
  }

  def "someone who couldn't make its changes themselves can't change what one that is enabled does: #who, #status"() {
    given: "what it does is done in the name of whoever enabled it, who has the permissions"
      def fwend = person("Fwend", roles as Set)
      def r = enabled([values([(10): "a", (20): "b"])])
      if (who == "owner") api.transfer(r.id, fwend.id, ling.id) else api.setEditors(r.id, [fwend.id], ling.id)
      if (status != "SCHEDULED") runAt(r, 10)
      if (status == "PAUSED") api.pause(r.id, superuser)
      if (status == "CANCELLED") api.cancel(r.id, superuser)
      def before = get(r)
    expect:
      refusal { update(r, [values([(10): "a", (20): "fwend was here"])], fwend) } == codes
      get(r).version == before.version + (codes ? 0 : 1)
    when:
      if (status != "SCHEDULED") {
        setRoles(fwend, ALL_ROLES)
        resume(r, false, fwend)
      }
      runAt(r, 10)
      runAt(r, 20)
    then:
      fv(feature).defaultValue == (codes ? "b" : "fwend was here")
    where:
      who      | roles                                                   | status      | codes
      "owner"  | [RoleType.READ]                                         | "SCHEDULED" | ["NO_PERMISSION", "NO_PERMISSION"]
      "owner"  | [RoleType.READ]                                         | "PAUSED"    | ["NO_PERMISSION", "NO_PERMISSION"]
      "owner"  | [RoleType.READ]                                         | "CANCELLED" | ["NO_PERMISSION", "NO_PERMISSION"]
      "editor" | [RoleType.READ]                                         | "SCHEDULED" | ["NO_PERMISSION", "NO_PERMISSION"]
      "editor" | [RoleType.READ, RoleType.CHANGE_VALUE]                  | "PAUSED"    | ["NO_PERMISSION"]
      "editor" | [RoleType.READ, RoleType.CHANGE_VALUE, RoleType.UNLOCK] | "PAUSED"    | []
      "editor" | [RoleType.READ, RoleType.SET_VALUE, RoleType.UNLOCK]    | "PAUSED"    | []
  }

  def "someone who couldn't make its changes themselves can't have it make them: #action, #who"() {
    given: "whoever enabled it still can, and nothing else is in the way"
      def fwend = person("Fwend", roles as Set)
      def r = enabled([values([(10): "a", (20): "b"])])
      if (who == "owner") api.transfer(r.id, fwend.id, ling.id) else api.setEditors(r.id, [fwend.id], ling.id)
      runAt(r, 10)
      if (action == "retry") {
        change(feature) { it.locked = true }
        runAt(r, 20)
        change(feature) { it.locked = false }
      } else if (action == "resume a cancelled one") {
        api.cancel(r.id, superuser)
      } else {
        api.pause(r.id, superuser)
      }
      def before = get(r)
      if (action == "catch up") clock.at = at(20).toInstant()
    when:
      def refused = refusal {
        switch (action) {
          case "finish now": api.finishNow(r.id, before.version, fwend.id); break
          case "retry": api.retry(r.id, before.version, fwend.id); break
          default: resume(r, action == "catch up", fwend)
        }
      }
      def version = get(r).version
      if (codes) runDue(r)
    then:
      refused == codes
      version == before.version || !codes
      get(r).status == before.status || !codes
      fv(feature).defaultValue == "a"
    when:
      if (!codes) {
        runDue(r)
        runAt(r, 20)
      }
    then:
      fv(feature).defaultValue == (codes ? "a" : "b")
      fv(feature).whoUpdated.id == (action == "retry" && codes ? superuser : ling.id)
    where:
      action                  | who      | roles                                                   | codes
      "resume"                | "owner"  | [RoleType.READ]                                         | ["NO_PERMISSION", "NO_PERMISSION"]
      "resume a cancelled one"| "owner"  | [RoleType.READ]                                         | ["NO_PERMISSION", "NO_PERMISSION"]
      "catch up"              | "editor" | [RoleType.READ, RoleType.UNLOCK]                        | ["NO_PERMISSION"]
      "finish now"            | "owner"  | [RoleType.READ]                                         | ["NO_PERMISSION", "NO_PERMISSION"]
      "retry"                 | "editor" | [RoleType.READ]                                         | ["NO_PERMISSION", "NO_PERMISSION"]
      "resume"                | "editor" | [RoleType.READ, RoleType.CHANGE_VALUE, RoleType.UNLOCK] | []
      "finish now"            | "editor" | [RoleType.READ, RoleType.CHANGE_VALUE, RoleType.UNLOCK] | []
      "retry"                 | "owner"  | [RoleType.READ, RoleType.CHANGE_VALUE, RoleType.UNLOCK] | []
  }

  def "nobody can hold up feature values that aren't in its environment, or that they can't change it to have"() {
    given:
      def fwend = person("Fwend", [RoleType.READ] as Set)
      def r = draft([values([(10): "a"])])
      def env = environmentSqlApi.create(new CreateEnvironment().name("uni " + ranName()).description("uni"), app1.id, superPerson)
      def elsewhere = valueIn(env.id, feature)
      def config = [values([(10): "a"]), new ScheduledRolloutFeatureValueConfig().featureValueId(elsewhere)
        .targets([byDefault(toValue(10, "b"))])]
    when: "they can see it, but not change it"
      def sql = lockedBy { update(r, [values([(10): "z"])], fwend) }
    then:
      sql.isEmpty()
    when: "its owner names one from another environment"
      sql = lockedBy { update(r, config) }
    then:
      !sql.isEmpty()
      !sql.any { it.contains(elsewhere.toString()) }
  }

  @CompileStatic
  static UUID valueIn(UUID envId, Feature f) {
    return new QDbFeatureValue().environment.id.eq(envId).feature.id.eq(f.id).findOne().id
  }

  /** the feature values that were locked, by something that is refused */
  static List<String> lockedBy(Closure refused) {
    List<String> sql
    boolean allowed = false
    LoggedSql.start()
    try {
      refused()
      allowed = true
    } catch (ScheduledRolloutApi.NotAllowed | ScheduledRolloutApi.Refused ignored) {
    } finally {
      sql = LoggedSql.stop()
    }
    assert !allowed
    return sql.findAll { it.contains("from fh_env_feature_strategy") && it.contains("for update") }
  }

  def "a point can only be brought forward for a test in its own organisation"() {
    given:
      def r = enabled([values([(10): "a"])])
      db.sqlUpdate("update fh_sched_rollout set fk_organization_id = :org where id = :id").setParameter("org", UUID.randomUUID())
        .setParameter("id", r.id).execute()
    expect:
      !api.tickNow(r.id)
      ticks(r)*.doneAt == [null]
  }

  def "a target has to say which strategy it is, even if there is one that was never given an id"() {
    given:
      inline(feature, "lingling", 100000, "char-siu")
      withoutStrategyIds(feature)
    expect:
      refusal { draft([covering(feature, target(type, null, toValue(10, "a")))]) } == ["TARGET_MISSING"]
    where:
      type << [FV_INLINE, FV_APP_LINK, FV_PORTFOLIO_LINK, FG_VALUE]
  }

  @CompileStatic
  void withoutStrategyIds(Feature f) {
    def value = fv(f)
    value.rolloutStrategies = value.rolloutStrategies.collect { it.id(null) }
    db.markAsDirty(value)
    db.save(value)
  }

  def "the id of a shared strategy or group can be sent in upper case"() {
    given:
      def shared = appStrategy(feature, "chago")
      def group = featureGroup(feature, "uni")
      def config = [covering(feature, target(FV_APP_LINK, shared.toString().toUpperCase(), toPercentage(10, 300000)),
        target(FG_VALUE, group.id.toString().toUpperCase(), toValue(10, "orm")))]
    when:
      def r = enabled(config)
      r = runAt(r, 10)
    then:
      r.status == ScheduledRolloutStatus.COMPLETED
      fv(feature).sharedRolloutStrategies*.percentageOverride == [300000]
      groupValue(group.id, feature) == "orm"
    and: "the same one twice is still the same one"
      refusal { draft([covering(feature, target(FG_VALUE, group.id, toValue(10, "a")),
        target(FG_VALUE, group.id.toString().toUpperCase(), toValue(10, "b")))]) } == ["INVALID"]
  }

  def "a draft can be changed by an editor who could never enable it"() {
    given:
      def fwend = person("Fwend", [RoleType.READ] as Set)
      def r = draft([values([(10): "a"])])
      api.setEditors(r.id, [fwend.id], ling.id)
    expect:
      refusal { update(r, [values([(10): "b"])], fwend) } == []
  }

  def "taking out a feature value that is to be locked again needs the LOCK permission"() {
    given:
      def other = newFeature(FeatureValueType.STRING, true)
      def orm = person("Ormkorn", [RoleType.READ, RoleType.CHANGE_VALUE, RoleType.UNLOCK] as Set)
      def r = enabled([values([(10): "a", (20): "b"]), values([(10): "x", (20): "y"], other).unlock(true).relockAtEnd(true)])
      api.setEditors(r.id, [orm.id], ling.id)
      runAt(r, 10)
      api.pause(r.id, ling.id)
    expect:
      refusal { update(r, [values([(10): "a", (20): "b"])], orm) } == ["NO_PERMISSION"]
      get(r).featureValues.size() == 2
      refusal { update(r, [values([(10): "a", (20): "b"])]) } == []
      fv(other).locked
  }

  def "a feature value added part way starts from where it is now"() {
    given:
      def other = newFeature()
      def r = enabled([values([(10): "a", (20): "b"])])
      runAt(r, 10)
      api.pause(r.id, ling.id)
    when:
      update(r, [values([(10): "a", (20): "b"]), values([(20): "z"], other)])
      resume(r)
      r = runAt(r, 20)
    then:
      r.status == ScheduledRolloutStatus.COMPLETED
      fv(other).defaultValue == "z"
  }

  def "a cancelled one is checked again when it is resumed"() {
    given:
      def r = enabled([values([(10): "a", (20): "b"])])
      runAt(r, 10)
      api.cancel(r.id, ling.id)
      def other = enabled([values([(30): "z"])])
    expect:
      refusal { resume(r) } == ["OVERLAP"]
    when:
      api.cancel(other.id, ling.id)
      r = resume(r)
    then:
      r.status == ScheduledRolloutStatus.RUNNING
      r.cancelledAt == null
      runAt(r, 20).status == ScheduledRolloutStatus.COMPLETED
      fv(feature).defaultValue == "b"
  }

  // ---- archiving

  def "unarchiving makes the caller its owner, and leaves it as it was"() {
    given:
      def orm = person("Ormkorn")
      def r = enabled([values([(10): "a", (20): "b"])])
      api.setEditors(r.id, [orm.id], ling.id)
      runAt(r, 10)
      api.cancel(r.id, ling.id)
      r = api.archive(r.id, ling.id)
    expect:
      r.archiveReason == ScheduledRolloutArchiveReason.USER
      !api.list(env1.id, false, ling.id)*.id.contains(r.id)
      api.list(env1.id, true, ling.id)*.id.contains(r.id)
    when:
      r = api.unarchive(r.id, orm.id)
    then:
      r.status == ScheduledRolloutStatus.CANCELLED
      r.archivedAt == null
      r.owner.id == orm.id
      r.enabler.id == ling.id
  }

  def "archiving its environment ends and archives it, and it can't be brought back"() {
    given:
      def r = enabled([values([(10): "a", (20): "b"])])
      runAt(r, 10)
      def env = env1
      env1 = environmentSqlApi.create(new CreateEnvironment().description("isaan").name("isaan " + ranName()), app1.id, superPerson)
    when:
      environmentSqlApi.delete(env.id)
      def stored = stored(r)
    then:
      stored.status == ScheduledRolloutStatus.CANCELLED
      stored.archiveReason == ScheduledRolloutArchiveReason.ENVIRONMENT_ARCHIVED
      ticks(r).findAll { it.doneAt == null }.isEmpty()
      refusal { api.unarchive(r.id, superuser) }.contains("STATUS")
  }

  // ---- who can do it

  def "someone who can see the environment can see it, but only its owner, editors and admins can change it"() {
    given:
      def orm = person("Ormkorn")
      def stranger = new DbPerson.Builder().email("juad-${ranName()}@mailinator.com".toLowerCase()).name("Juad").build()
      db.save(stranger)
      def r = draft([values([(10): "a"])])
    expect:
      !api.get(r.id, orm.id).canEdit
      api.get(r.id, superuser).canEdit
      api.get(r.id, stranger.id) == null
      api.list(env1.id, true, stranger.id) == null
      api.create(env1.id, new CreateScheduledRollout().name("uni").featureValues([values([(10): "a"])]), stranger.id) == null
    when:
      update(r, [values([(10): "b"])], orm)
    then:
      thrown(ScheduledRolloutApi.NotAllowed)
    when:
      api.setEditors(r.id, [orm.id], orm.id)
    then:
      thrown(ScheduledRolloutApi.NotAllowed)
    when:
      def editors = api.setEditors(r.id, [orm.id], ling.id)
      r = update(r, [values([(10): "b"])], orm)
    then:
      editors.editors*.name == ["Ormkorn"]
      r.canEdit
    when: "whoever enables it is who makes its changes"
      r = api.enable(r.id, r.version, orm.id)
    then:
      r.enabler.id == orm.id
      r.owner.id == ling.id
    when: "an editor can't hand it over"
      api.transfer(r.id, orm.id, orm.id)
    then:
      thrown(ScheduledRolloutApi.NotAllowed)
    when: "nor can it go to someone who can't see it"
      api.transfer(r.id, stranger.id, ling.id)
    then:
      thrown(ScheduledRolloutApi.Refused)
  }

  /** puts [person] in a group with those roles in an environment, or none */
  private UUID groupOf(Set<RoleType> roles, UUID environmentId, DbPerson... people) {
    def group = groupSqlApi.createGroup(portfolio.id, new CreateGroup().name("kwong " + ranName()), superPerson)
    groupSqlApi.addPersonsToGroup(group.id, people*.id, superuser, Opts.empty())
    groupSqlApi.updateGroup(group.id, new UpdateGroup().version(groupSqlApi.getGroup(group.id, Opts.empty(), superPerson).version)
      .environmentRoles([new EnvironmentGroupRole().environmentId(environmentId).roles(roles.toList())]), app1.id, false, true,
      superuser, Opts.empty())
    return group.id
  }

  private List<String> people(ScheduledRollout r, String filter = null, boolean everyone = false, UUID by = ling.id, List<UUID> without = []) {
    api.people(r.id, filter, everyone, without, by).people*.name
  }

  private UUID portfolioAdminGroup() {
    def existing = groupSqlApi.findPortfolioAdminGroup(portfolio.id, Opts.empty())
    return (existing ?: groupSqlApi.createGroup(portfolio.id, new CreateGroup().name("admins " + ranName()).admin(true), superPerson)).id
  }

  private DbPerson portfolioAdmin(String name) {
    def admin = person(name, [] as Set)
    groupSqlApi.addPersonsToGroup(portfolioAdminGroup(), [admin.id], superuser, Opts.empty())
    return admin
  }

  def "its owner can choose people in their own groups in the application, and the portfolio's admins"() {
    given:
      def orm = person("Ormkorn")
      def other = environmentSqlApi.create(new CreateEnvironment().name("uni " + ranName()).description("uni"), app1.id, superPerson)
      def kornaphat = person("Kornaphat")
      def fiona = person("Fiona")
      def tofu = person("Tofu", [] as Set)
      def chago = person("Chago")
      def juad = person("Juad")
      portfolioAdmin("Fwend")
      def r = draft([values([(10): "a"])])
    and: "groups with access to the environment, to only another one, and to neither"
      groupOf([RoleType.READ] as Set, env1.id, ling, orm)
      groupOf([RoleType.READ] as Set, other.id, ling, kornaphat, tofu)
      def nothing = groupOf([] as Set, env1.id, ling, chago)
      db.save(new DbAcl.Builder().environment(convertUtils.byEnvironment(env1.id)).group(convertUtils.byGroup(nothing, Opts.empty())).roles("").build())
    expect: "Tofu can't see the environment, and no group with access to the application has Chago or Fiona in it with Ling"
      people(r).containsAll(["Fwend", "Kornaphat", "Lingling Kwong", "Ormkorn"])
      !people(r).any { it in ["Tofu", "Chago", "Fiona", "Juad"] }
      people(r, " ORM ") == ["Ormkorn"]
      people(r, orm.email.toUpperCase()) == ["Ormkorn"]
      people(r, "fiona") == []
    and: "someone who can search for anyone finds everyone who can see the environment"
      people(r, "fiona", true) == ["Fiona"]
      people(r, "tofu", true) == []
    when: "an editor is known to its owner"
      api.setEditors(r.id, [fiona.id], ling.id)
    then:
      people(r, "fiona") == ["Fiona"]
    when: "someone has gone"
      organisations.disabledPeople.add(orm.id)
    then:
      people(r, "orm") == []
  }

  def "each of those it finds can be made its owner"() {
    given:
      def orm = person("Ormkorn")
      groupOf([RoleType.READ] as Set, env1.id, ling, orm)
      portfolioAdmin("Fwend")
      def r = draft([values([(10): "a"])])
    expect:
      api.people(r.id, null, false, [], ling.id).people.every { api.checkOwner(r.id, it.id, ling.id) != null }
  }

  def "only its owner and portfolio admins can look for people for it"() {
    given:
      def orm = person("Ormkorn")
      def admin = portfolioAdmin("Fwend")
      def stranger = new DbPerson.Builder().email("juad-${ranName()}@mailinator.com".toLowerCase()).name("Juad").build()
      db.save(stranger)
      def r = draft([values([(10): "a"])])
    expect:
      people(r, orm.email, true, admin.id) == ["Ormkorn"]
      api.people(r.id, null, false, [], stranger.id) == null
    when:
      api.people(r.id, null, true, [], orm.id)
    then:
      thrown(ScheduledRolloutApi.NotAllowed)
  }

  def "a superuser is one of the portfolio's admins"() {
    given:
      portfolioAdminGroup()
      def sirilak = person("Sirilak", [] as Set)
      groupSqlApi.addPersonsToGroup(convertUtils.getSuperuserGroup(Opts.empty()).id, [sirilak.id], superuser, Opts.empty())
      def r = draft([values([(10): "a"])])
    expect:
      people(r, sirilak.email) == ["Sirilak"]
    cleanup: "other specs count the superusers"
      groupSqlApi.deletePersonFromGroup(convertUtils.getSuperuserGroup(Opts.empty()).id, sirilak.id, Opts.empty())
  }

  def "a few people are found at a time, by name"() {
    given:
      def many = (1..12).collect { person("uni ${String.format('%02d', 13 - it)}") }
      groupOf([RoleType.READ] as Set, env1.id, *([ling] + many))
      def r = draft([values([(10): "a"])])
    expect:
      people(r, "uni ") == (1..10).collect { "uni ${String.format('%02d', it)}".toString() }
  }

  def "those who are left out don't count towards the few that are found"() {
    given:
      def many = (1..12).collect { person("uni ${String.format('%02d', it)}") }
      groupOf([RoleType.READ] as Set, env1.id, *([ling] + many))
      def r = draft([values([(10): "a"])])
    expect:
      people(r, "uni", false, ling.id, many.take(5)*.id) == many.drop(5)*.name
  }

  def "people are read a page at a time, and another page only when it is needed"() {
    given:
      def many = (1..60).collect { person("tofu ${String.format('%02d', it)}") }
      groupOf([RoleType.READ] as Set, env1.id, *([ling] + many))
      def r = draft([values([(10): "a"])])
      def reads = {
        LoggedSql.start()
        try {
          [people(r, "tofu"), LoggedSql.stop().findAll { it.contains("from fh_person t0") && it.contains("like") }]
        } finally {
          LoggedSql.stop()
        }
      }
    when:
      def (first, queries) = reads()
    then:
      first == many.take(10)*.name
      queries.size() == 1
      queries[0].contains("limit 50")
      // so that joining another table with a name wouldn't make it ambiguous
      queries[0].contains("order by (case when t0.name is null then lower(t0.email) else lower(t0.name) end) asc, t0.id")
    when: "none of the first page can be chosen"
      organisations.disabledPeople.addAll(many.take(55)*.id)
      def (last, more) = reads()
    then:
      last == many.drop(55)*.name
      more.size() == 2
  }

  def "someone who is renamed while the pages are read is found once"() {
    given:
      def many = (1..60).collect { person("tofu ${String.format('%02d', it)}") }
      groupOf([RoleType.READ] as Set, env1.id, *([ling] + many))
      def r = draft([values([(10): "a"])])
    and: "the first moves to the next page once the first page has been read, and the rest of that one can't be chosen"
      def moved = 0
      def move = {
        if (moved++ > 0) return
        def first = db.find(DbPerson, many[0].id)
        first.name = "tofu 99"
        db.save(first)
      }
      organisations.disabledPeople = new HashSet<UUID>(many[1..51]*.id) {
        @Override boolean contains(Object id) {
          move()
          return super.contains(id)
        }
      }
    expect:
      api.people(r.id, "tofu", false, [], ling.id).people*.id == ([many[0]] + many[52..59])*.id
      moved > 50
  }

  def "someone in several of the groups is found once, and people without a name are found by their email"() {
    given:
      def orm = person("Ormkorn")
      def noName = person("Sirilak")
      groupOf([RoleType.READ] as Set, env1.id, ling, orm, noName)
      groupOf([RoleType.READ] as Set, env1.id, ling, orm)
      noName.name = null
      noName.email = "ormx-" + noName.email
      noName.save()
      def r = draft([values([(10): "a"])])
    expect:
      api.people(r.id, "orm", false, [], ling.id).people*.id == [orm.id, noName.id]
  }

  def "access to another environment of the application isn't enough to see it"() {
    given:
      def kornaphat = person("Kornaphat")
      def other = environmentSqlApi.create(new CreateEnvironment().name("uni " + ranName()).description("uni"), app1.id, superPerson)
      def r = draft([values([(10): "a"])])
      api.setEditors(r.id, [kornaphat.id], ling.id)
    expect:
      api.get(r.id, kornaphat.id).canEdit
    when: "they can now only read another environment"
      setRoles(kornaphat, [] as Set)
      setRoles(kornaphat, [RoleType.READ] as Set, other.id)
    then:
      applicationSqlApi.personIsFeatureReader(app1.id, kornaphat.id)
      api.list(other.id, true, kornaphat.id) == []
      api.list(env1.id, true, kornaphat.id) == null
      api.listForFeature(env1.id, feature.key, true, kornaphat.id) == null
      api.get(r.id, kornaphat.id) == null
      api.log(r.id, kornaphat.id) == null
      api.pause(r.id, kornaphat.id) == null
      !permissions.canEdit(stored(r), kornaphat.id)
    when: "nor can it be given to them"
      api.transfer(r.id, kornaphat.id, ling.id)
    then:
      thrown(ScheduledRolloutApi.Refused)
  }

  def "it can only be taken from an owner who has gone, by someone who could enable it"() {
    given:
      def orm = person("Ormkorn")
      def reader = person("Fwend", [RoleType.READ] as Set)
      def r = draft([values([(10): "a"])])
    expect:
      refusal { api.takeOwnership(r.id, orm.id) } == ["STATUS"]
    when:
      organisations.disabledPeople.add(ling.id)
    then:
      refusal { api.takeOwnership(r.id, reader.id) } == ["NO_PERMISSION", "NO_PERMISSION"]
      api.takeOwnership(r.id, orm.id).owner.id == orm.id
  }

  def "a draft whose owner has gone says so to anyone who can see it, until someone takes it (archived: #archived)"() {
    given:
      def orm = person("Ormkorn")
      def r = draft([values([(10): "a"])])
      def gone = { UUID by = orm.id ->
        def one = api.get(r.id, by).problems.findAll { it.code == ScheduledRolloutProblemCode.OWNER_ARCHIVED }
        assert api.list(env1.id, true, by).find { it.id == r.id }.problems.count { it.code == ScheduledRolloutProblemCode.OWNER_ARCHIVED } == one.size()
        return one*.detail
      }
    expect:
      gone() == []
    when:
      if (archived) personSqlApi.delete(ling.email, true) else organisations.disabledPeople.add(ling.id)
    then:
      gone() == ["Lingling Kwong"]
      gone(superuser) == ["Lingling Kwong"]
    when: "whoever unarchives it is its owner, so an archived one doesn't need one"
      def old = stored(r)
      ScheduledRollouts.INSTANCE.archive(old, ScheduledRolloutArchiveReason.AUTO, clock.at)
      db.save(old)
    then:
      gone() == []
    when:
      r = api.unarchive(r.id, superuser)
      r = api.transfer(r.id, orm.id, superuser)
    then:
      gone() == []
    where:
      archived << [true, false]
  }

  def "one that is live says once that its owner has gone"() {
    given:
      def r = enabled([values([(10): "a"])])
    when:
      personSqlApi.delete(ling.email, true)
    then:
      api.get(r.id, superuser).problems*.code.count(ScheduledRolloutProblemCode.OWNER_ARCHIVED) == 1
  }

  /** the codes of the problems it says it has */
  private static List<String> codes(ScheduledRollout r) { r.problems*.code*.name() }

  def "that its owner has gone is said of one that is #status: #said (they went before: #told)"() {
    given: "it is enabled by someone who hasn't gone"
      def orm = person("Ormkorn")
      def r = draft([values([(10): "a", (20): "b"])])
      if (status != "DRAFT") r = api.enable(r.id, r.version, ling.id)
      r = api.transfer(r.id, orm.id, ling.id)
      if (told) personSqlApi.delete(orm.email, true)
    when: "its owner goes before it gets there, or afterwards"
      if (!(status in ["DRAFT", "SCHEDULED"])) runAt(r, 10)
      if (status in ["PAUSED", "STEP_BACK_INCOMPLETE"]) api.pause(r.id, superuser)
      if (status == "STEP_BACK_INCOMPLETE") {
        db.sqlUpdate("update fh_sched_rollout set status = :status where id = :id").setParameter("status", status)
          .setParameter("id", r.id).execute()
      }
      if (status == "COMPLETED") runAt(r, 20)
      if (status == "CANCELLED") api.cancel(r.id, superuser)
      if (!told) organisations.disabledPeople.add(orm.id)
      def one = get(r)
    then:
      one.status.name() == status
      codes(one) == (said ? ["OWNER_ARCHIVED"] : [])
      codes(api.list(env1.id, true, superuser).find { it.id == r.id }) == codes(one)
      api.listProblems(superuser).findAll { it.id == r.id }.collect { codes(it) } == (said ? [codes(one)] : [])
    and: "nobody is asked to look after one that nothing more will happen to"
      notices.update(r.id, clock.now())
      said || !this.told(r).any { it.startsWith("owner-archived") }
    where:
      [status, told] << [["DRAFT", "SCHEDULED", "RUNNING", "PAUSED", "STEP_BACK_INCOMPLETE", "COMPLETED", "CANCELLED"], [true, false]].combinations()
      said = !(status in ["COMPLETED", "CANCELLED"])
  }

  def "one that has ended says nothing of its owner even if that was kept on it, but still has its other problems"() {
    given:
      def r = enabled([values([(10): "a"])])
      api.cancel(r.id, ling.id)
      def old = stored(r)
      ScheduledRollouts.INSTANCE.raise(old, ScheduledRolloutProblemCode.OWNER_ARCHIVED, clock.at, null, null, "Lingling Kwong")
      db.save(old)
    expect:
      get(r).problems.isEmpty()
      !api.listProblems(superuser).any { it.id == r.id }
    when:
      old = stored(r)
      ScheduledRollouts.INSTANCE.raise(old, ScheduledRolloutProblemCode.RELOCK_FAILED, clock.at, null, null, null)
      db.save(old)
    then:
      codes(get(r)) == ["RELOCK_FAILED"]
      api.listProblems(superuser).findAll { it.id == r.id }.collect { codes(it) } == [["RELOCK_FAILED"]]
  }

  def "the scheduled rollouts with problems are those that say so themselves, and that the caller can edit"() {
    given:
      def orm = person("Ormkorn")
      def fwend = person("Fwend")
      def mine = draft([values([(10): "a"])])
      def fine = draft([values([(10): "a"])], orm)
      def seen = draft([values([(10): "a"])])
      def archived = draft([values([(10): "a"])])
      def old = stored(archived)
      ScheduledRollouts.INSTANCE.archive(old, ScheduledRolloutArchiveReason.AUTO, clock.at)
      db.save(old)
      api.setEditors(mine.id, [orm.id], ling.id)
      organisations.disabledPeople.add(ling.id)
      def ids = { UUID by -> api.listProblems(by)*.id as Set }
    expect: "an editor is told of theirs, someone who can only see them of none, and a superuser of all"
      ids(orm.id) == [mine.id] as Set
      ids(fwend.id) == [] as Set
      ids(superuser).containsAll([mine.id, seen.id])
      !ids(superuser).any { it in [fine.id, archived.id] }
    and: "each is as it says it is on its own"
      api.listProblems(orm.id) == [api.get(mine.id, orm.id)]
      api.list(env1.id, true, superuser).findAll { it.problems }*.id.every { it in ids(superuser) }
    when: "they can no longer see the environment"
      setRoles(orm, [] as Set)
    then:
      ids(orm.id) == [] as Set
  }

  def "drafts that have nothing wrong aren't read one at a time to list those with problems"() {
    given:
      def orm = person("Ormkorn")
      draft([values([(10): "a"])], orm)
      def asked = {
        def sql
        LoggedSql.start()
        try {
          api.listProblems(orm.id)
        } finally {
          sql = LoggedSql.stop()
        }
        return sql.size()
      }
      def before = asked()
    when:
      5.times { draft([values([(10): "a"])], orm) }
    then:
      asked() == before
  }

  def "it says whether the caller is an admin of its portfolio, as a superuser is"() {
    given:
      def fwend = portfolioAdmin("Fwend")
      def sirilak = person("Sirilak", [] as Set)
      // not in the portfolio's own group
      db.save(new DbGroupMember(new DbGroupMemberKey(sirilak.id, convertUtils.getSuperuserGroup(Opts.empty()).id)))
      def r = draft([values([(10): "a"])])
    expect:
      !api.get(r.id, ling.id).callerIsAdmin
      api.get(r.id, fwend.id).callerIsAdmin
      api.get(r.id, sirilak.id).callerIsAdmin
      api.list(env1.id, false, fwend.id).find { it.id == r.id }.callerIsAdmin
      api.checkOwner(r.id, ling.id, sirilak.id) != null
    cleanup: "other specs count the superusers"
      groupSqlApi.deletePersonFromGroup(convertUtils.getSuperuserGroup(Opts.empty()).id, sirilak.id, Opts.empty())
  }

  def "who is to be given it can be checked first, and nothing is changed"() {
    given:
      def fwend = person("Fwend", [RoleType.READ, RoleType.CHANGE_VALUE] as Set)
      def orm = person("Ormkorn")
      def r = enabled([values([(10): "a"])])
    when: "the enabler can make its changes, so it carries on whoever has it"
      def check = api.checkOwner(r.id, fwend.id, ling.id)
    then:
      !check.willPause
      check.enablerProblems.isEmpty()
      check.ownerProblems*.code == [ScheduledRolloutRefusalCode.NO_PERMISSION]
      check.ownerProblems*.message == ["Fwend needs the UNLOCK permission in the environment"]
      check.ownerProblems*.permission == [RoleType.UNLOCK]
      api.checkOwner(r.id, orm.id, ling.id).ownerProblems.isEmpty()
      api.get(r.id, ling.id).owner.id == ling.id
      notifications(r).isEmpty()
    when:
      setRoles(ling, [RoleType.READ, RoleType.UNLOCK] as Set)
      check = api.checkOwner(r.id, orm.id, ling.id)
    then:
      check.willPause
      check.enablerProblems*.message == ["Lingling Kwong needs the SET_VALUE permission in the environment"]
      check.enablerProblems*.permission == [RoleType.SET_VALUE]
      check.ownerProblems.isEmpty()
  }

  def "a draft won't pause, but its new owner may not be able to enable it"() {
    given:
      def fwend = person("Fwend", [RoleType.READ] as Set)
      def r = draft([values([(10): "a"])])
    when:
      def check = api.checkOwner(r.id, fwend.id, ling.id)
    then:
      !check.willPause
      check.enablerProblems.isEmpty()
      check.ownerProblems.size() == 2
  }

  def "only those who could hand it over can check someone else, but anyone who can see it can check themselves"() {
    given:
      def orm = person("Ormkorn")
      def fwend = person("Fwend", [RoleType.READ] as Set)
      def stranger = new DbPerson.Builder().email("juad-${ranName()}@mailinator.com".toLowerCase()).name("Juad").build()
      db.save(stranger)
      def r = draft([values([(10): "a"])])
    expect:
      api.checkOwner(r.id, fwend.id, fwend.id).ownerProblems.size() == 2
      api.checkOwner(r.id, fwend.id, superuser).ownerProblems.size() == 2
      api.checkOwner(r.id, stranger.id, stranger.id) == null
      refusal { api.checkOwner(r.id, stranger.id, ling.id) } == ["INVALID"]
    when:
      api.checkOwner(r.id, fwend.id, orm.id)
    then:
      thrown(ScheduledRolloutApi.NotAllowed)
  }

  def "the enabler can only be taken over from when they can't make its changes"() {
    given:
      def r = enabled([values([(10): "a", (20): "b"])])
      runAt(r, 10)
      api.pause(r.id, ling.id)
    expect:
      refusal { api.takeOverEnabler(r.id, superuser) }.contains("STATUS")
  }

  // ---- what would be lost

  def "a shared strategy's scheduled rollouts in an environment the caller can't see aren't named, or counted"() {
    given: "it is used in two environments, with one in each"
      def shared = appStrategy(feature, "chago")
      def mine = enabled([covering(feature, target(FV_APP_LINK, shared, toPercentage(10, 5)))])
      def env = env1
      env1 = environmentSqlApi.create(new CreateEnvironment().name("uni " + ranName()).description("uni"), app1.id, superPerson)
      change(feature) { it.locked = false }
      change(feature) { it.rolloutStrategyInstances = [new RolloutStrategyInstance().strategyId(shared).value("fiona")] }
      setRoles(ling, ALL_ROLES)
      def theirs = enabled([covering(feature, target(FV_APP_LINK, shared, toPercentage(10, 5)))])
      def request = new ScheduledRolloutImpactRequest().applicationStrategyId(shared)
    expect: "each says where it is, as they can have the same name"
      api.impact(env.id, request, ling.id).targets.collect { [it.scheduledRolloutId, it.environmentName, it.applicationName] } as Set ==
        [[mine.id, env.name, app1.name], [theirs.id, env1.name, app1.name]] as Set
      !api.impact(env.id, request, ling.id).others
    when:
      setRoles(ling, [] as Set)
      def told = api.impact(env.id, request, ling.id)
    then: "only that there are some"
      told.targets*.scheduledRolloutId == [mine.id]
      told == new ScheduledRolloutImpact().targets(told.targets).others(true)
      api.impact(env.id, request, superuser).targets*.scheduledRolloutId as Set == [mine.id, theirs.id] as Set
      !api.impact(env.id, request, superuser).others
    and: "and not for a strategy it doesn't use, or once it has ended"
      !api.impact(env.id, new ScheduledRolloutImpactRequest().applicationStrategyId(UUID.randomUUID()), ling.id).others
    when:
      api.cancel(theirs.id, superuser)
    then:
      !api.impact(env.id, request, ling.id).others
    cleanup:
      env1 = env
  }

  def "nothing is said of a strategy that belongs to another #owner"() {
    given:
      def shared = owner == "portfolio" ? portfolioStrategy(feature, "chago") : appStrategy(feature, "chago")
      enabled([covering(feature, target(owner == "portfolio" ? FV_PORTFOLIO_LINK : FV_APP_LINK, shared, toPercentage(10, 5)))])
      def orm = person("Ormkorn", [] as Set)
      def other = owner == "portfolio" ?
        portfolioSqlApi.createPortfolio(new CreatePortfolio().name(ranName()).description("omu&co"), Opts.empty(), superuser).id : portfolio.id
      def app = applicationSqlApi.createApplication(other, new CreateApplication().name(ranName()).description("juad"), superPerson)
      def env = environmentSqlApi.create(new CreateEnvironment().name("uni " + ranName()).description("uni"), app.id, superPerson)
      def group = groupSqlApi.createGroup(other, new CreateGroup().name(ranName()), superPerson)
      groupSqlApi.addPersonsToGroup(group.id, [orm.id], superuser, Opts.empty())
      groupSqlApi.updateGroup(group.id, new UpdateGroup().version(groupSqlApi.getGroup(group.id, Opts.empty(), superPerson).version)
        .environmentRoles([new EnvironmentGroupRole().environmentId(env.id).roles(ALL_ROLES.toList())]), app.id, false, true,
        superuser, Opts.empty())
      def request = owner == "portfolio" ? new ScheduledRolloutImpactRequest().portfolioStrategyId(shared) :
        new ScheduledRolloutImpactRequest().applicationStrategyId(shared)
    expect:
      api.impact(env.id, request, orm.id) == new ScheduledRolloutImpact().others(false)
      api.impact(env1.id, request, ling.id).targets.size() == 1
    where:
      owner << ["portfolio", "application"]
  }

  def "whether deleting a strategy of the #owner affects any that are live is said without an environment"() {
    given:
      def shared = owner == "portfolio" ? portfolioStrategy(feature, "chago") : appStrategy(feature, "chago")
      def unused = newFeature()
      def another = owner == "portfolio" ? portfolioStrategy(unused, "fiona") : appStrategy(unused, "fiona")
      def (UUID mine, UUID other) = owner == "portfolio" ?
        [portfolio.id, portfolioSqlApi.createPortfolio(new CreatePortfolio().name(ranName()).description("omu&co"), Opts.empty(), superuser).id] :
        [app1.id, applicationSqlApi.createApplication(portfolio.id, new CreateApplication().name(ranName()).description("juad"), superPerson).id]
      def affects = { UUID strategy, UUID of = mine -> owner == "portfolio" ?
        api.deletingPortfolioStrategyAffects(of, strategy) : api.deletingApplicationStrategyAffects(of, strategy) }
      def r = draft([covering(feature, target(owner == "portfolio" ? FV_PORTFOLIO_LINK : FV_APP_LINK, shared, toPercentage(10, 5)))])
    expect: "a draft does nothing yet"
      affects(shared) == false
    when:
      r = api.enable(r.id, r.version, ling.id)
    then:
      affects(shared) == true
      affects(another) == false
    and: "only where it belongs, and not as the other kind"
      affects(shared, other) == null
      affects(UUID.randomUUID()) == null
      (owner == "portfolio" ? api.deletingApplicationStrategyAffects(app1.id, shared) :
        api.deletingPortfolioStrategyAffects(portfolio.id, shared)) == null
    when: "it no longer changes the strategy"
      r = update(r, [values([(10): "a"])])
    then:
      affects(shared) == false
    when: "it does again, and then ends"
      r = update(r, [covering(feature, target(owner == "portfolio" ? FV_PORTFOLIO_LINK : FV_APP_LINK, shared, toPercentage(10, 5)))])
    then:
      affects(shared) == true
    when:
      api.cancel(r.id, ling.id)
    then:
      affects(shared) == false
    when: "it has been deleted"
      if (owner == "portfolio") portfolioStrategyApi.archiveStrategy(mine, shared, superuser)
      else appStrategyApi.archiveStrategy(mine, shared, superuser)
    then:
      affects(shared) == null
    where:
      owner << ["portfolio", "application"]
  }

  def "it says which targets a change to a feature value, strategy or group would take away"() {
    given:
      def ref = inline(feature, "lingling", 100000, "char-siu")
      def shared = appStrategy(feature, "chago")
      def group = featureGroup(feature, "uni")
      def r = enabled([covering(feature, byDefault(toValue(10, "a")), target(FV_INLINE, ref, toPercentage(10, 5)),
        target(FV_APP_LINK, shared, toPercentage(10, 5)), target(FG_VALUE, group.id, toValue(10, "z")))])
      def without = featureSqlApi.getFeatureValueForEnvironment(env1.id, feature.key, Opts.empty())
      without.rolloutStrategies = []
      def request = [
        value   : new ScheduledRolloutImpactRequest().featureValue(without),
        strategy: new ScheduledRolloutImpactRequest().applicationStrategyId(shared),
        group   : new ScheduledRolloutImpactRequest().featureGroupId(group.id),
        nothing : new ScheduledRolloutImpactRequest().featureGroupId(UUID.randomUUID())
      ][change]
    when:
      def impact = api.impact(env1.id, request, ling.id)
    then:
      impact.targets*.target*.type.containsAll(lost)
      impact.targets.every { it.scheduledRolloutId == r.id && it.featureKey == feature.key }
      impact.targets.isEmpty() == lost.isEmpty()
    where:
      change     | lost
      "value"    | [FV_INLINE]
      "strategy" | [FV_APP_LINK]
      "group"    | [FG_VALUE]
      "nothing"  | []
  }
}
