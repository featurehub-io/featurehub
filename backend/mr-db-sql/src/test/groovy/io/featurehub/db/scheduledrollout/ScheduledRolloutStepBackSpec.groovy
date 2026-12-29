package io.featurehub.db.scheduledrollout

import io.featurehub.db.api.ScheduledRolloutApi
import io.featurehub.db.services.FeatureHistorySqlApi
import io.featurehub.db.model.DbApplicationFeature
import io.featurehub.db.model.DbFeatureValue
import io.featurehub.db.model.DbScheduledRolloutStepBack
import io.featurehub.db.services.ScheduledRolloutHooks
import io.featurehub.mr.model.FeatureValueType
import io.featurehub.mr.model.RoleType
import io.featurehub.mr.model.ScheduledRollout
import io.featurehub.mr.model.ScheduledRolloutPauseReason
import io.featurehub.mr.model.ScheduledRolloutProblemCode
import io.featurehub.mr.model.ScheduledRolloutResult
import io.featurehub.mr.model.ScheduledRolloutStatus

import spock.lang.Unroll

import static io.featurehub.mr.model.ScheduledRolloutTargetType.*

class ScheduledRolloutStepBackSpec extends ScheduledRolloutSpecification {
  def "every kind of change is put back, as one version, by whoever asked"() {
    given:
      change(feature) { it.value = "tofu" }
      def ref = inline(feature, "lingling", 100000, "char-siu")
      def shared = appStrategy(feature, "chago", 100000)
      def portfolioShared = portfolioStrategy(feature, "fiona")
      def group = featureGroup(feature, "uni")
      def orm = person("Ormkorn")
      def r = enabled([covering(feature,
        byDefault(toValue(10, "a"), toValue(20, "b"), toValue(30, "c")),
        target(FV_INLINE, ref, toPercentage(10, 300000), toPercentage(20, 600000)),
        target(FV_APP_LINK, shared, toPercentage(20, 400000), toValue(30, "juad")),
        target(FV_PORTFOLIO_LINK, portfolioShared, toPercentage(20, 500000)),
        target(FG_VALUE, group.id, toValue(20, "orm"), toValue(30, "kornaphat")))])
      api.setEditors(r.id, [orm.id], ling.id)
      [10, 20, 30].each { runAt(r, it) }
      def before = fv(feature).version
      sent.clear()
    when:
      r = stepBack(r, to, orm)
    then:
      r.status == ScheduledRolloutStatus.PAUSED
      r.pauseReason == ScheduledRolloutPauseReason.STEPPED_BACK
      r.positionAt == (to == null ? null : at(to))
      r.enabler.id == ling.id
      stored(r).whoUpdated.id == orm.id
      r.problems.isEmpty()
      with(fv(feature)) {
        version == before + 1
        whoUpdated.id == orm.id
        defaultValue == value
        rolloutStrategies*.percentage == [inlinePercentage]
        sharedRolloutStrategies*.percentageOverride == [appPercentage]
        sharedRolloutStrategies*.value == ["chago"]
        sharedPortfolioRolloutStrategies*.percentageOverride == [portfolioPercentage]
      }
      groupValue(group.id, feature) == groupV
      sent.size() == 1
      sent[0].source.stepBack
      sent[0].source.pointAt == (to == null ? null : at(to).toInstant())
      history(feature).last().rolloutStepBack
      changes(r).findAll { it.undoneAt == null }.every { to != null && !it.tick.pointAt.isAfter(at(to).toInstant()) }
      changes(r).findAll { it.undoneAt != null }.every { it.undoneBy.id == orm.id }
    where:
      to   | value  | inlinePercentage | appPercentage | portfolioPercentage | groupV
      20   | "b"    | 600000           | 400000        | 500000              | "orm"
      10   | "a"    | 300000           | 100000        | null                | "uni"
      null | "tofu" | 100000           | 100000        | null                | "uni"
  }

  def "the feature's history says which scheduled rollout made each version"() {
    given:
      def r = enabled([values([(10): "a", (20): "b"])])
      runAt(r, 10)
      runAt(r, 20)
      stepBack(r, 10)
      stepBack(r, null)
      change(feature) { it.value = "kwong pastry" }
    when:
      def made = new FeatureHistorySqlApi().listHistory(app1.id, [env1.id], [], [], [feature.id], 5, null, true)
        .items[0].history*.scheduledRollout
    then:
      made[0] == null
      made.drop(1)*.id.unique() == [r.id]
      made.drop(1)*.name.unique() == [r.name]
      made.drop(1).collect { [it.pointAt, it.stepBack] } == [[null, true], [at(10), true], [at(20), false], [at(10), false]]
  }

  def "it can go on from there once the points that have passed are changed, and be stepped back again"() {
    given:
      def r = enabled([values([(10): "a", (20): "b", (30): "c"])])
      runAt(r, 10)
      runAt(r, 20)
      api.pause(r.id, ling.id)
    when:
      r = stepBack(r, 10)
    then:
      fv(feature).defaultValue == "a"
      refusal { resume(r, true) } == ["POINT_IN_PAST"]
      api.positions(r.id, ling.id).positions.isEmpty()
    when:
      update(r, [values([(10): "a", (25): "x", (35): "y"])])
      r = resume(r)
    then:
      r.status == ScheduledRolloutStatus.RUNNING
    when:
      runAt(r, 25)
      r = runAt(r, 35)
    then:
      r.status == ScheduledRolloutStatus.COMPLETED
      fv(feature).defaultValue == "y"
      api.positions(r.id, ling.id).positions*.at == [at(25), at(10)]
    when: "what was undone before isn't undone again"
      r = stepBack(r, null)
    then:
      fv(feature).defaultValue == null
      r.positionAt == null
  }

  def "the places it can go back to say the versions it made there"() {
    given:
      def r = enabled([values([(10): "a", (20): "b", (30): "c"])])
      runAt(r, 10)
      def first = fv(feature).version
      runAt(r, 20)
      def second = fv(feature).version
      runAt(r, 30)
    when:
      def positions = api.positions(r.id, ling.id).positions
    then:
      positions*.at == [at(20), at(10)]
      positions*.versions*.version == [[second], [first]]
      positions*.versions*.featureValueId.flatten() as Set == [fv(feature).id] as Set
  }

  def "a change someone has made since is left alone, unless overwriting it was asked for"() {
    given:
      def ref = inline(feature, "lingling", 100000, "char-siu")
      def r = enabled([covering(feature, target(FV_INLINE, ref, toPercentage(10, 300000), toPercentage(20, 600000)),
        byDefault(toValue(20, "b")))])
      runAt(r, 10)
      runAt(r, 20)
      change(feature) { it.rolloutStrategies[0].percentage = 700000 }
    when:
      def preview = api.previewStepBack(r.id, at(10).toInstant(), ling.id)
    then:
      with(preview.featureValues[0]) {
        featureKey == feature.key
        !needsUnlock
        with(items.find { it.field == "percentage" }) {
          result == ScheduledRolloutResult.UNDO_CONFLICT
          current == 700000
          set == 600000
          to == 700000
          toIfOverwritten == 300000
          changedBy.id == superuser
          changedAt != null
        }
        with(items.find { it.field == "value" }) {
          result == ScheduledRolloutResult.UNDONE
          current == "b"
          to == null
          toIfOverwritten == null
          changedBy == null
          changedAt == null
        }
        with(items.last()) {
          field == "lock"
          result == ScheduledRolloutResult.NO_CHANGE
          current == false
          to == false
        }
      }
      preview.version == get(r).version
    when:
      r = stepBack(r, 10, ling, [], overwrite ? preview.featureValues[0].items.findAll { it.field == "percentage" } : [])
    then:
      r.status == ScheduledRolloutStatus.PAUSED
      fv(feature).defaultValue == null
      fv(feature).rolloutStrategies*.percentage == [percentage]
      api.log(r.id, ling.id).entries[0].stepBack
      !api.log(r.id, ling.id).entries[0].incomplete
      api.log(r.id, ling.id).entries[0].results*.result as Set == [ScheduledRolloutResult.UNDONE, conflict] as Set
    where:
      overwrite | percentage | conflict
      false     | 700000     | ScheduledRolloutResult.UNDO_CONFLICT
      true      | 300000     | ScheduledRolloutResult.UNDO_OVERWRITTEN
  }

  def "each change someone has made is overwritten or kept on its own, and says who made it last"() {
    given:
      def ref = inline(feature, "lingling", 100000, "char-siu")
      def shared = appStrategy(feature, "chago", 100000)
      def group = featureGroup(feature, "uni")
      def r = enabled([covering(feature, byDefault(toValue(10, "a"), toValue(20, "b")),
        target(FV_INLINE, ref, toPercentage(10, 300000), toPercentage(20, 600000)),
        target(FV_APP_LINK, shared, toPercentage(10, 200000), toPercentage(20, 400000)),
        target(FG_VALUE, group.id, toValue(10, "orm"), toValue(20, "kornaphat")))])
      def orm = person("Ormkorn")
      runAt(r, 10)
      runAt(r, 20)
      change(feature, convertUtils.toPerson(orm)) { it.value = "tofu" }
      change(feature) { it.rolloutStrategies[0].percentage = 700000 }
      change(feature) { it.rolloutStrategyInstances[0].percentageOverride = 800000 }
      setGroupValue(group.id, feature, "fwend")
    when:
      def items = api.previewStepBack(r.id, at(10).toInstant(), ling.id).featureValues[0].items
      def by = items.findAll { it.result == ScheduledRolloutResult.UNDO_CONFLICT }.collectEntries { [it.type, it.changedBy?.id] }
    then: "a feature group's value has no history to say who"
      by == [(FV_DEFAULT): orm.id, (FV_INLINE): superuser, (FV_APP_LINK): superuser, (FG_VALUE): null]
    when:
      r = stepBack(r, 10, ling, [], items.findAll { it.type == FV_INLINE })
    then:
      r.status == ScheduledRolloutStatus.PAUSED
      fv(feature).defaultValue == "tofu"
      fv(feature).rolloutStrategies*.percentage == [300000]
      fv(feature).sharedRolloutStrategies*.percentageOverride == [800000]
      groupValue(group.id, feature) == "fwend"
  }

  def "a change someone made between two points is where it stops"() {
    given:
      def r = enabled([values([(10): "a", (20): "b"])])
      runAt(r, 10)
      change(feature) { it.value = "fwend" }
      runAt(r, 20)
    when: "undoing b gives fwend, which isn't what the first point set"
      stepBack(r, null)
    then:
      fv(feature).defaultValue == "fwend"
  }

  def "a strategy someone has taken off isn't brought back"() {
    given:
      def ref = inline(feature, "lingling", 100000, "char-siu")
      def r = enabled([covering(feature, target(FV_INLINE, ref, toPercentage(10, 300000)), byDefault(toValue(10, "a"), toValue(20, "b")))])
      runAt(r, 10)
      change(feature) { it.rolloutStrategies = [] }
      api.pause(r.id, ling.id)
    when:
      r = stepBack(r, null)
    then:
      fv(feature).rolloutStrategies.isEmpty()
      fv(feature).defaultValue == null
      api.log(r.id, ling.id).entries[0].results*.result.contains(ScheduledRolloutResult.SKIPPED_ORPHANED)
  }

  def "locks: unlocked by it, relocked #relock, ended as #how, stepped back to #to"() {
    given:
      feature = newFeature(FeatureValueType.STRING, true)
      def r = enabled([values([(10): "a", (20): "b"]).unlock(true).relockAtEnd(relock)])
      runAt(r, 10)
      if (how == "COMPLETED") runAt(r, 20)
      if (how == "PAUSED") api.pause(r.id, ling.id)
      if (how == "CANCELLED") api.cancel(r.id, ling.id)
      def before = fv(feature).version
    expect:
      fv(feature).locked == (relock && how != "PAUSED")
    when:
      r = stepBack(r, to)
    then:
      r.status == (how == "CANCELLED" ? ScheduledRolloutStatus.CANCELLED : ScheduledRolloutStatus.PAUSED)
      fv(feature).locked == locked
      fv(feature).version == before + 1
      fv(feature).defaultValue == (to == null ? null : "a")
    where:
      relock | how         | to   || locked
      true   | "COMPLETED" | 10   || false
      false  | "COMPLETED" | 10   || false
      true   | "COMPLETED" | null || true
      false  | "COMPLETED" | null || true
      true   | "PAUSED"    | null || true
      true   | "CANCELLED" | null || true
      false  | "CANCELLED" | null || true
  }

  def "stepped back to the start and resumed, it is unlocked again"() {
    given:
      feature = newFeature(FeatureValueType.STRING, true)
      def r = enabled([values([(10): "a", (20): "b"]).unlock(true).relockAtEnd(true)])
      runAt(r, 10)
      api.pause(r.id, ling.id)
      stepBack(r, null)
    when:
      update(r, [values([(12): "a", (20): "b"]).unlock(true).relockAtEnd(true)])
      r = resume(r)
    then:
      r.status == ScheduledRolloutStatus.SCHEDULED
      fv(feature).locked
    when:
      r = runAt(r, 12)
    then:
      !fv(feature).locked
      fv(feature).defaultValue == "a"
    when:
      runAt(r, 20)
    then:
      fv(feature).locked
      fv(feature).defaultValue == "b"
  }

  def "one that someone else locked has to be unlocked for it, and is locked again after"() {
    given:
      def (first, second) = [feature, newFeature()].sort { fv(it).id }
      def r = enabled([values([(10): "a", (20): "b"], first), values([(10): "x", (20): "y"], second)])
      runAt(r, 10)
      runAt(r, 20)
      change(second) { it.locked = true }
    expect:
      api.previewStepBack(r.id, at(10).toInstant(), ling.id).featureValues.collectEntries { [it.featureKey, it.needsUnlock] } ==
        [(first.key): false, (second.key): true]
    when: "it isn't said to unlock it"
      r = stepBack(r, 10)
    then:
      r.status == ScheduledRolloutStatus.STEP_BACK_INCOMPLETE
      r.problems*.code == [ScheduledRolloutProblemCode.STEP_BACK_INCOMPLETE]
      r.problems[0].detail.contains(second.key)
      api.log(r.id, ling.id).entries[0].with { it.whenDone != null && it.incomplete }
      fv(first).defaultValue == "a"
      fv(second).defaultValue == "y"
    when: "it is run again"
      def before = fv(first).version
      r = stepBack(r, 10, ling, [fv(second).id])
    then:
      r.status == ScheduledRolloutStatus.PAUSED
      r.problems.isEmpty()
      fv(first).version == before
      fv(second).defaultValue == "x"
      fv(second).locked
  }

  def "one that someone changed and locked only has to be unlocked to overwrite their change"() {
    given:
      def r = enabled([values([(10): "a", (20): "b"])])
      runAt(r, 10)
      runAt(r, 20)
      change(feature) { it.value = "kwong pastry"; it.locked = locked }
    expect:
      with(api.previewStepBack(r.id, at(10).toInstant(), ling.id).featureValues[0]) {
        items*.result == [ScheduledRolloutResult.UNDO_CONFLICT, ScheduledRolloutResult.NO_CHANGE]
        !needsUnlock
        needsUnlockToOverwrite == locked
      }
    where:
      locked << [true, false]
  }

  def "the preview of a change someone made between two points is what is then set"() {
    given:
      def r = enabled([values([(10): "a", (20): "b"])])
      runAt(r, 10)
      change(feature) { it.value = "fwend" }
      runAt(r, 20)
    when:
      def item = api.previewStepBack(r.id, null, ling.id).featureValues[0].items[0]
    then:
      item.result == ScheduledRolloutResult.UNDO_CONFLICT
      item.current == "b"
      item.to == "fwend"
      item.toIfOverwritten == null
      item.changedBy.id == superuser
    when:
      stepBack(r, null)
    then:
      fv(feature).defaultValue == "fwend"
  }

  @Unroll
  def "someone who can't undo what it did is refused before anything changes: #roles, locked #locked, unlock asked for #unlock"() {
    given:
      def orm = person("Ormkorn", ([RoleType.READ] + roles) as Set)
      def r = enabled([values([(10): "a"])])
      api.setEditors(r.id, [orm.id], ling.id)
      runAt(r, 10)
      if (locked) change(feature) { it.locked = true }
      def before = get(r)
    expect:
      refusal { stepBack(r, null, orm, unlock ? [fv(feature).id] : []) } == missing.collect { "NO_PERMISSION" }
      fv(feature).defaultValue == (after == "a" ? "a" : null)
    and:
      missing.isEmpty() || (get(r).version == before.version && get(r).status == ScheduledRolloutStatus.COMPLETED)
    where: "a value nobody has locked doesn't need the permission to unlock one, and one that is stays locked"
      roles                                                   | locked | unlock | missing                    | after
      [RoleType.LOCK]                                         | false  | false  | ["SET_VALUE"]              | "a"
      [RoleType.LOCK]                                         | true   | true   | ["SET_VALUE", "UNLOCK"]    | "a"
      [RoleType.CHANGE_VALUE]                                 | false  | false  | []                         | null
      [RoleType.SET_VALUE]                                    | false  | false  | []                         | null
      [RoleType.RETIRE]                                       | false  | false  | ["SET_VALUE"]              | "a"
      [RoleType.CHANGE_VALUE]                                 | true   | true   | ["UNLOCK", "LOCK"]         | "a"
      [RoleType.CHANGE_VALUE, RoleType.UNLOCK]                | true   | true   | ["LOCK"]                   | "a"
      [RoleType.CHANGE_VALUE, RoleType.UNLOCK, RoleType.LOCK] | true   | true   | []                         | null
  }

  def "a cancelled one stays cancelled, and can be resumed without doing again what was undone"() {
    given:
      def r = enabled([values([(10): "a", (20): "b", (30): "c"])])
      runAt(r, 10)
      runAt(r, 20)
      api.cancel(r.id, ling.id)
    when:
      r = stepBack(r, 10)
    then:
      r.status == ScheduledRolloutStatus.CANCELLED
      r.pauseReason == ScheduledRolloutPauseReason.STEPPED_BACK
      r.positionAt == at(10)
      fv(feature).defaultValue == "a"
      refusal { resume(r, true) } == ["POINT_IN_PAST"]
  }

  def "one that is #first and then cancelled says it was stepped back only if it was"() {
    given:
      def r = enabled([values([(10): "a", (20): "b", (30): "c"])])
      runAt(r, 10)
      runAt(r, 20)
      api.pause(r.id, ling.id)
      if (first == "stepped back") stepBack(r, 10)
    when:
      api.cancel(r.id, ling.id)
    then:
      get(r).status == ScheduledRolloutStatus.CANCELLED
      get(r).pauseReason == reason
    where:
      first          | reason
      "stepped back" | ScheduledRolloutPauseReason.STEPPED_BACK
      "paused"       | null
  }

  def "a completed one can be stepped back while another covers its feature value, but not resumed"() {
    given:
      def r = enabled([values([(10): "a", (20): "b"])])
      runAt(r, 10)
      runAt(r, 20)
      def other = enabled([values([(60): "z"])])
    when:
      r = stepBack(r, 10)
      update(r, [values([(10): "a"])])
    then:
      def e = thrown(io.featurehub.db.api.ScheduledRolloutApi.Refused)
      e.reasons*.code*.name() == ["OVERLAP"]
      fv(feature).defaultValue == "a"
    and:
      refusal { resume(r) }.contains("OVERLAP")
    when:
      api.cancel(other.id, ling.id)
      update(r, [values([(10): "a", (40): "b"])])
    then:
      resume(r).status == ScheduledRolloutStatus.RUNNING
  }

  def "a change that was skipped before the point it goes back to is still to be made"() {
    given:
      def other = newFeature()
      def r = enabled([values([(10): "a", (20): "b", (30): "c"]), values([(10): "x", (20): "y", (30): "z"], other)])
      runAt(r, 10)
      change(feature) { it.locked = true }
      runAt(r, 20)
      change(feature) { it.locked = false }
      runAt(r, 30)
    when:
      r = stepBack(r, 20)
    then:
      fv(feature).defaultValue == "a"
      fv(other).defaultValue == "y"
      r.featureValues.find { it.featureKey == feature.key }.outstanding
      r.featureValues.find { it.featureKey == feature.key }.positionAt == at(10)
      !r.featureValues.find { it.featureKey == other.key }.outstanding
    when:
      api.retry(r.id, r.version, ling.id)
      runDue(r)
    then:
      fv(feature).defaultValue == "b"
  }

  def "one whose server stopped part way can be done again"() {
    given:
      def (first, second) = [feature, newFeature()].sort { fv(it).id }
      def r = enabled([values([(10): "a"], first), values([(10): "x"], second)])
      runAt(r, 10)
      def secondId = fv(second).id
      updates.before = { DbFeatureValue existing -> if (existing.id == secondId) throw new Error("the server stopped") }
    when:
      stepBack(r, null)
    then:
      thrown(Error)
      get(r).status == ScheduledRolloutStatus.STEPPING_BACK
      fv(first).defaultValue == null
      api.log(r.id, ling.id).entries[0].with { it.stepBack && it.whenDone == null && !it.incomplete }
    when: "it might still be going"
      updates.before = { DbFeatureValue existing -> }
      maintenance.lookAfter([org.id])
    then:
      get(r).status == ScheduledRolloutStatus.STEPPING_BACK
    when:
      later(61)
      maintenance.lookAfter([org.id])
      r = get(r)
    then:
      r.status == ScheduledRolloutStatus.STEP_BACK_INCOMPLETE
      r.problems*.code == [ScheduledRolloutProblemCode.STEP_BACK_INCOMPLETE]
      told(r).contains("step-back-incomplete Lingling Kwong")
      api.log(r.id, ling.id).entries[0].with { it.whenDone != null && it.incomplete }
    when:
      r = stepBack(r, null)
    then:
      r.status == ScheduledRolloutStatus.PAUSED
      fv(second).defaultValue == null
      told(r).every { !it.startsWith("step-back-incomplete") }
  }

  def "a server that is only slow stops once another has said it stopped"() {
    given:
      def (first, second) = [feature, newFeature()].sort { fv(it).id }
      def r = enabled([values([(10): "a"], first), values([(10): "x"], second)])
      runAt(r, 10)
      afterPublish = { UUID fvId ->
        if (fvId == fv(first).id) {
          later(61)
          maintenance.lookAfter([org.id])
        }
      }
    when:
      r = stepBack(r, null)
      afterPublish = { UUID fvId -> }
    then:
      r.status == ScheduledRolloutStatus.STEP_BACK_INCOMPLETE
      fv(first).defaultValue == null
      fv(second).defaultValue == "x"
  }

  def "a feature archived since is left as it is, and the others are stepped back: #how"() {
    given:
      def other = newFeature()
      def r = enabled([values([(10): "a", (20): "b"]), values([(10): "x", (20): "y"], other)])
      runAt(r, 10)
      if (how == "cancelled") api.cancel(r.id, ling.id) else runAt(r, 20)
      archiveStrategy.archiveApplicationFeature(fv(other).feature)
      def (archivedId, version, value) = [fv(other).id, fv(other).version, fv(other).defaultValue]
      sent.clear()
      published.clear()
    when:
      def preview = api.previewStepBack(r.id, null, ling.id)
    then:
      preview.featureValues.find { it.featureValueId == archivedId }.items*.result.unique() == [ScheduledRolloutResult.SKIPPED_FEATURE_ARCHIVED]
      !preview.featureValues.find { it.featureValueId == archivedId }.needsUnlock
    when:
      r = stepBack(r, null)
    then:
      r.status == (how == "cancelled" ? ScheduledRolloutStatus.CANCELLED : ScheduledRolloutStatus.PAUSED)
      fv(feature).defaultValue == null
      with(fv(other)) {
        it.version == version
        defaultValue == value
      }
      !published.contains(archivedId)
      sent.size() == 1
      changes(r).findAll { it.featureValue.id == archivedId }.every { it.undoneAt == null }
      api.log(r.id, ling.id).entries[0].results.findAll { it.featureValueId == archivedId }*.result == [ScheduledRolloutResult.SKIPPED_FEATURE_ARCHIVED]
    where:
      how << ["completed", "cancelled"]
  }

  /** as restoring one does, which isn't something the API has yet */
  void restore(DbFeatureValue value, String key) {
    def f = db.find(DbApplicationFeature).where().idEq(value.feature.id).findOne()
    f.whenArchived = null
    f.key = key
    f.save()
  }

  def "a feature that was archived is stepped back once it is restored, and the others aren't changed again: to #to, #how"() {
    given:
      def other = newFeature(FeatureValueType.STRING, true)
      def r = enabled([values([(10): "a", (20): "b"]), values([(10): "x", (20): "y"], other).unlock(true).relockAtEnd(false)])
      runAt(r, 10)
      runAt(r, 20)
      if (how == "archived when stepped back") archiveStrategy.archiveApplicationFeature(fv(other).feature)
      r = stepBack(r, to)
      def before = fv(feature).version
      sent.clear()
    when: "it is still archived, or was never"
      def refused = [refusal { stepBack(r, to) }, refusal { api.previewStepBack(r.id, to == null ? null : at(to).toInstant(), ling.id) }]
    then:
      refused == [["NOTHING_TO_DO"]] * 2
      api.positions(r.id, ling.id).positions*.at.every { it != r.positionAt }
    when:
      if (how == "archived when stepped back") {
        restore(fv(other), other.key)
        assert to == null || api.positions(r.id, ling.id).positions[0].at.toInstant() == at(to).toInstant()
        def preview = api.previewStepBack(r.id, to == null ? null : at(to).toInstant(), ling.id)
        assert preview.featureValues*.featureValueId == [fv(other).id]
        r = stepBack(r, to)
        assert sent*.featureValue*.id == [fv(other).id]
      }
    then:
      r.status == ScheduledRolloutStatus.PAUSED
      r.positionAt == (to == null ? null : at(to))
      fv(feature).version == before
      fv(feature).defaultValue == (to == null ? null : "a")
      fv(other).defaultValue == (to == null ? null : "x")
      fv(other).locked == (to == null)
    and: "that was all there was"
      refusal { stepBack(r, to) } == ["NOTHING_TO_DO"]
      api.positions(r.id, ling.id).positions*.at.every { it != r.positionAt }
    when: "it goes on from there"
      r = update(r, [values(to == null ? [(30): "c"] : [(10): "a", (30): "c"]), values(to == null ? [(30): "z"] : [(10): "x", (30): "z"], other).unlock(true)])
      resume(r)
      r = runAt(r, 30)
    then:
      r.status == ScheduledRolloutStatus.COMPLETED
      fv(feature).defaultValue == "c"
      fv(other).defaultValue == "z"
    where:
      to   | how
      10   | "archived when stepped back"
      null | "archived when stepped back"
      10   | "never archived"
      null | "never archived"
  }

  def "it can't be stepped back to where it is when it hasn't been before: #how"() {
    given:
      feature = newFeature(FeatureValueType.STRING, true)
      def r = enabled([values([(10): "a", (20): "b"]).unlock(true).relockAtEnd(true)])
      runAt(r, 10)
      if (how == "completed") runAt(r, 20) else api.cancel(r.id, ling.id)
      def at = get(r).positionAt
    expect: "locking it again at the end isn't something it did after that point"
      fv(feature).locked
      refusal { api.previewStepBack(r.id, at.toInstant(), ling.id) } == ["NOTHING_TO_DO"]
      !api.positions(r.id, ling.id).positions*.at.contains(at)
    where:
      how << ["completed", "cancelled"]
  }

  def "a step back whose server stopped doesn't bring back one that was cancelled for its organisation since"() {
    given:
      def r = enabled([values([(10): "a", (20): "b"])])
      runAt(r, 10)
      r = api.pause(r.id, ling.id)
      def stopped = stored(r)
      stopped.status = ScheduledRolloutStatus.STEPPING_BACK
      stopped.save()
      def stepBack = new DbScheduledRolloutStepBack(rollout: stopped, who: ling, whenStarted: clock.at, claimedBy: "another server",
        heartbeatAt: clock.at, statusBefore: ScheduledRolloutStatus.PAUSED)
      stepBack.save()
      ScheduledRolloutHooks.INSTANCE.organisationArchived(org.id)
      later(300)
    when:
      maintenance.lookAfter([org.id])
    then:
      get(r).status == ScheduledRolloutStatus.CANCELLED
      get(r).problems.isEmpty()
      db.find(DbScheduledRolloutStepBack).where().idEq(stepBack.id).findOne().whenFinished != null
  }

  def "there is nothing to step back if every feature it covers is archived"() {
    given:
      def r = enabled([values([(10): "a"])])
      runAt(r, 10)
      archiveStrategy.archiveApplicationFeature(fv(feature).feature)
    expect:
      refusal { api.previewStepBack(r.id, null, ling.id) } == ["FEATURE_ARCHIVED"]
      refusal { stepBack(r, null) } == ["FEATURE_ARCHIVED"]
      fv(feature).defaultValue == "a"
  }

  def "it waits for a point that is still being applied"() {
    given:
      def (first, second) = [feature, newFeature()].sort { fv(it).id }
      def r = enabled([values([(10): "a", (20): "b"], first), values([(10): "x", (20): "y"], second)])
      runAt(r, 10)
      def refused = []
      afterPublish = { UUID fvId ->
        if (fvId == fv(first).id) {
          afterPublish = { UUID id -> }
          Thread.start {
            api.pause(r.id, ling.id)
            [{ api.previewStepBack(r.id, null, ling.id) }, { stepBack(r, null) }].each { work ->
              try {
                work()
                refused.add("nothing")
              } catch (ScheduledRolloutApi.Refused e) {
                refused.addAll(e.reasons*.message)
              }
            }
          }.join()
        }
      }
    when:
      r = runAt(r, 20)
    then: "it had changed one of them when it was paused"
      refused == ["A point is still being applied. Try again shortly"] * 2
      fv(first).defaultValue == "b"
      fv(second).defaultValue == "x"
    when: "that has stopped"
      r = stepBack(r, null)
    then:
      fv(first).defaultValue == null
      fv(second).defaultValue == null
      ticks(r).findAll { it.doneAt != null }.every { it.undoneAt != null }
      api.positions(r.id, ling.id).positions.isEmpty()
  }

  def "a step back whose server stopped is only ended by its own organisation"() {
    given:
      def r = enabled([values([(10): "a"])])
      runAt(r, 10)
      updates.before = { DbFeatureValue existing -> throw new Error("the server stopped") }
      try { stepBack(r, null) } catch (Error ignored) { }
      later(61)
    when:
      maintenance.lookAfter([UUID.randomUUID()])
    then:
      get(r).status == ScheduledRolloutStatus.STEPPING_BACK
    when:
      maintenance.lookAfter([org.id])
    then:
      get(r).status == ScheduledRolloutStatus.STEP_BACK_INCOMPLETE
  }

  def "a step back to somewhere it wasn't is refused"() {
    given:
      def r = enabled([values([(10): "a", (20): "b"])])
      runAt(r, 10)
      api.pause(r.id, ling.id)
    expect:
      refusal { stepBack(r, to) } == [code]
    where:
      to | code
      10 | "NOTHING_TO_DO"    // it is there already
      15 | "INVALID"
      20 | "INVALID"
  }
}
