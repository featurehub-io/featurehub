package io.featurehub.db.scheduledrollout

import groovy.transform.CompileStatic
import io.featurehub.db.api.FeatureGroupApi
import io.featurehub.db.api.OptimisticLockingException
import io.featurehub.db.api.Opts
import io.featurehub.db.model.DbFeatureValue
import io.featurehub.db.model.DbNotificationRead
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.query.QDbNotification
import io.featurehub.db.model.query.QDbNotificationRead
import io.featurehub.mr.model.CreateGroup
import io.featurehub.mr.model.Feature
import io.featurehub.db.services.NotificationSqlApi
import io.featurehub.db.services.ScheduledRolloutHooks
import io.featurehub.mr.model.FeatureGroupUpdate
import io.featurehub.mr.model.FeatureValue
import io.featurehub.mr.model.FeatureValueType
import io.featurehub.mr.model.Notification
import io.featurehub.mr.model.NotificationAudience
import io.featurehub.mr.model.RoleType
import io.featurehub.mr.model.ScheduledRollout
import io.featurehub.mr.model.ScheduledRolloutPauseReason
import io.featurehub.mr.model.ScheduledRolloutProblemCode
import io.featurehub.mr.model.ScheduledRolloutResult
import io.featurehub.mr.model.ScheduledRolloutStatus
import io.featurehub.mr.model.ScheduledRolloutTargetState
import spock.lang.Unroll

import java.time.Duration
import java.time.Instant

import static io.featurehub.mr.model.ScheduledRolloutTargetType.*

class ScheduledRolloutRunSpec extends ScheduledRolloutSpecification {
  def "each kind of target is changed at its point, as one version, by whoever enabled it"() {
    given:
      def ref = inline(feature, "lingling", 100000, "char-siu")
      def shared = appStrategy(feature, "chago", 100000)
      def portfolioShared = portfolioStrategy(feature, "fiona")
      def group = featureGroup(feature, "uni")
      def before = fv(feature).version
      sent.clear()
      published.clear()
    when:
      def r = enabled([covering(feature,
        byDefault(toValue(10, "orm")),
        target(FV_INLINE, ref, toPercentage(10, 300000), toPercentage(20, 600000)),
        target(FV_APP_LINK, shared, toPercentage(10, 400000), toValue(20, "juad")),
        target(FV_PORTFOLIO_LINK, portfolioShared, toPercentage(10, 500000)),
        target(FG_VALUE, group.id, toValue(10, "tofu")))])
    then: "nothing happens until the first point"
      r.status == ScheduledRolloutStatus.SCHEDULED
      fv(feature).version == before
      runAt(r, 9).status == ScheduledRolloutStatus.SCHEDULED
      fv(feature).version == before
    when:
      r = runAt(r, 10)
    then:
      r.status == ScheduledRolloutStatus.RUNNING
      r.positionAt == at(10)
      r.nextPointAt == at(20)
      r.problems.isEmpty()
      with(fv(feature)) {
        version == before + 1
        defaultValue == "orm"
        whoUpdated.id == ling.id
        rolloutStrategies*.percentage == [300000]
        rolloutStrategies*.value == ["char-siu"]
        sharedRolloutStrategies*.percentageOverride == [400000]
        sharedPortfolioRolloutStrategies*.percentageOverride == [500000]
      }
      groupValue(group.id, feature) == "tofu"
      published == [fv(feature).id]
      sent.size() == 1
      with(sent[0].source) {
        id == r.id
        name == "Always Wonder"
        !stepBack
        pointAt == at(10).toInstant()
        step == 1
        of == 2
      }
    and: "its history says what made the version"
      with(history(feature).last()) {
        rolloutId == r.id
        rolloutPointAt == at(10).toInstant()
        !rolloutStepBack
      }
      changes(r).size() == 5
      changes(r)*.changeNo == [1L, 2L, 3L, 4L, 5L]
      logs(r)*.result as Set == [ScheduledRolloutResult.APPLIED] as Set
    when:
      r = runAt(r, 20)
    then:
      r.status == ScheduledRolloutStatus.COMPLETED
      r.completedAt == at(20)
      fv(feature).rolloutStrategies*.percentage == [600000]
      fv(feature).sharedRolloutStrategies*.value == ["juad"]
      fv(feature).version == before + 2
      sent.size() == 2
  }

  def "what a person changes in between is kept, except for the fields it sets"() {
    given:
      def ref = inline(feature, "lingling", 100000, "char-siu")
      def r = enabled([covering(feature, target(FV_INLINE, ref, toPercentage(10, 300000), toPercentage(20, 600000)))])
      runAt(r, 10)
    when:
      change(feature) { FeatureValue v ->
        v.value = "fwend"
        v.rolloutStrategies[0].percentage = 350000
        v.rolloutStrategies[0].value = "tofu"
      }
      runAt(r, 20)
    then:
      with(fv(feature)) {
        defaultValue == "fwend"
        rolloutStrategies*.percentage == [600000]
        rolloutStrategies*.value == ["tofu"]
      }
  }

  def "null is set where it is asked for"() {
    given:
      change(feature) { it.value = "tofu" }
      def r = enabled([values([(10): null])])
    when:
      runAt(r, 10)
    then:
      fv(feature).defaultValue == null
      changes(r)*.afterV == ['{"set":null}']
  }

  def "nothing is saved, published or sent where it is already as it should be"() {
    given:
      change(feature) { it.value = "tofu" }
      def r = enabled([values([(10): "tofu"])])
      def before = fv(feature).version
      sent.clear()
      published.clear()
    when:
      r = runAt(r, 10)
    then:
      r.status == ScheduledRolloutStatus.COMPLETED
      fv(feature).version == before
      logs(r)*.result == [ScheduledRolloutResult.NO_CHANGE]
      changes(r).isEmpty()
      sent.isEmpty()
      published.isEmpty()
  }

  def "it is unlocked at the first point, and locked again at the end only if that was chosen"() {
    given:
      feature = newFeature(FeatureValueType.STRING, true)
      def config = values([(10): "tofu", (20): "uni"]).unlock(true).relockAtEnd(relock)
      def r = enabled([config])
    expect:
      fv(feature).locked
    when:
      runAt(r, 10)
    then:
      !fv(feature).locked
      fv(feature).defaultValue == "tofu"
      changes(r)*.phase == ["UNLOCK", "STEP"]
    when:
      r = runAt(r, 20)
    then:
      r.status == ScheduledRolloutStatus.COMPLETED
      fv(feature).defaultValue == "uni"
      fv(feature).locked == relock
      stored(r).relockBy == null
    where:
      relock << [true, false]
  }

  def "one that someone locks is left out until it is unlocked, and then gets everything it missed"() {
    given:
      def other = newFeature()
      def group = featureGroup(feature, "chago")
      def r = enabled([
        covering(feature, byDefault(toValue(10, "tofu"), toValue(20, "uni")), target(FG_VALUE, group.id, toValue(20, "fiona"))),
        values([(10): "a", (20): "b", (30): "c"], other)])
      runAt(r, 10)
      change(feature) { it.locked = true }
    when:
      r = runAt(r, 20)
    then: "the other carries on"
      r.status == ScheduledRolloutStatus.RUNNING
      fv(feature).defaultValue == "tofu"
      groupValue(group.id, feature) == "chago"
      fv(other).defaultValue == "b"
      r.problems*.code == [ScheduledRolloutProblemCode.TARGET_LOCKED]
      r.problems[0].featureValueId == fv(feature).id
      r.featureValues.find { it.featureKey == feature.key }.outstanding
      told(r).containsAll(["target-locked Lingling Kwong", "target-locked PORTFOLIO_ADMIN", "target-locked SUPERADMIN"])
    when:
      change(feature) { it.locked = false }
      r = runAt(r, 30)
    then:
      fv(feature).defaultValue == "uni"
      groupValue(group.id, feature) == "fiona"
      r.status == ScheduledRolloutStatus.COMPLETED
      r.problems.isEmpty()
      told(r).every { !it.startsWith("target-locked") }
  }

  def "one still locked at the last point pauses it, and it completes once that is tried again"() {
    given:
      def r = enabled([values([(10): "tofu", (20): "uni"])])
      runAt(r, 10)
      change(feature) { it.locked = true }
    when:
      r = runAt(r, 20)
    then:
      r.status == ScheduledRolloutStatus.PAUSED
      r.pauseReason == ScheduledRolloutPauseReason.CHANGES_OUTSTANDING
    when: "it is still locked"
      def refused = refusal { api.retry(r.id, r.version, ling.id) }
    then:
      refused == ["LOCKED"]
    when:
      change(feature) { it.locked = false }
      api.retry(r.id, r.version, ling.id)
      r = runDue(r)
    then:
      fv(feature).defaultValue == "uni"
      r.status == ScheduledRolloutStatus.COMPLETED
      r.problems.isEmpty()
  }

  def "a strategy that has gone is reported and left out, and with nothing left it is cancelled"() {
    given:
      def ref = inline(feature, "lingling", 100000, "char-siu")
      def r = enabled([covering(feature, target(FV_INLINE, ref, toPercentage(10, 300000), toPercentage(20, 600000)),
        *(more ? [byDefault(toValue(20, "orm"))] : []))])
      runAt(r, 10)
    when: "a person takes the strategy off"
      change(feature) { it.rolloutStrategies = [] }
      r = get(r)
    then:
      r.status == (more ? ScheduledRolloutStatus.RUNNING : ScheduledRolloutStatus.CANCELLED)
      r.featureValues[0].targets.find { it.type == FV_INLINE }.state == ScheduledRolloutTargetState.ORPHANED
      r.problems*.code == (more ? [ScheduledRolloutProblemCode.TARGET_ORPHANED] : [])
    when:
      r = runAt(r, 20)
    then:
      r.status == (more ? ScheduledRolloutStatus.COMPLETED : ScheduledRolloutStatus.CANCELLED)
      fv(feature).defaultValue == (more ? "orm" : null)
    where:
      more << [true, false]
  }

  def "leaving or deleting a feature group takes its target out"() {
    given:
      def group = featureGroup(feature, "uni")
      def r = enabled([covering(feature, target(FG_VALUE, group.id, toValue(10, "tofu")), byDefault(toValue(10, "orm")))])
    when:
      groupApi.deleteGroup(app1.id, superPerson, group.id)
      r = get(r)
    then:
      r.problems*.code == [ScheduledRolloutProblemCode.TARGET_ORPHANED]
      r.featureValues[0].targets.find { it.type == FG_VALUE }.state == ScheduledRolloutTargetState.ORPHANED
      runAt(r, 10).status == ScheduledRolloutStatus.COMPLETED
      fv(feature).defaultValue == "orm"
  }

  def "a ramp someone's edit takes over 100% fails, and is tried again later"() {
    given:
      def ref = inline(feature, "lingling", 100000, "char-siu")
      def r = enabled([covering(feature, target(FV_INLINE, ref, toPercentage(10, 600000), toPercentage(20, 700000)))])
      inline(feature, "ormkorn", 500000, "uni")
      def before = fv(feature).version
    when:
      r = runAt(r, 10)
    then:
      r.status == ScheduledRolloutStatus.RUNNING
      r.problems*.code == [ScheduledRolloutProblemCode.CHANGE_FAILED]
      logs(r)*.result == [ScheduledRolloutResult.FAILED]
      fv(feature).version == before
    when:
      change(feature) { it.rolloutStrategies = it.rolloutStrategies.findAll { it.id == ref } }
      r = runAt(r, 20)
    then:
      r.status == ScheduledRolloutStatus.COMPLETED
      fv(feature).rolloutStrategies*.percentage == [700000]
  }

  // ---- running it

  def "a point is only ever run by one server"() {
    given:
      def r = enabled([values([(10): "tofu"])])
      clock.at = at(10).toInstant()
      def tick = due(r.id, clock.at)[0]
      def other = newExecutor()
      def before = fv(feature).version
    expect:
      executor.run(tick.id, org.id)
      !other.run(tick.id, org.id)
      !executor.run(tick.id, org.id)
      fv(feature).version == before + 1
  }

  def "servers trying at once make each change once"() {
    given:
      def r = enabled([values([(10): "tofu"])])
      clock.at = at(10).toInstant()
      def tick = due(r.id, clock.at)[0]
      def before = fv(feature).version
      def ran = Collections.synchronizedList([])
    when:
      def threads = (1..4).collect { newExecutor() }.collect { server -> Thread.start { ran.add(server.run(tick.id, org.id)) } }
      threads*.join()
    then:
      ran.count(true) == 1
      ran.size() == 4
      fv(feature).version == before + 1
      changes(r).size() == 1
  }

  /** the features, in the order their values are changed */
  List<Feature> inOrder(Feature... features) { features.toList().sort { fv(it).id } }

  /** starts running what is due, on a server that stops as it changes this feature */
  void stopsAt(ScheduledRollout r, Feature f, ScheduledRolloutExecutor server = executor) {
    def fvId = fv(f).id
    updates.before = { DbFeatureValue existing -> if (existing.id == fvId) throw new Error("the server stopped") }
    try {
      runDue(r, server)
      assert false, "it should have stopped"
    } catch (Error e) {
      assert e.message == "the server stopped"
    } finally {
      updates.before = { DbFeatureValue existing -> }
    }
  }

  def "what a server that stopped had left is done by another, once, however late that is"() {
    given:
      def (first, second) = inOrder(feature, newFeature())
      def r = enabled([values([(10): "tofu", (20): "chago"], first), values([(10): "uni", (20): "fiona"], second)])
      def before = fv(first).version
      clock.at = at(10).toInstant()
      stopsAt(r, second)
    expect: "one was changed, and the other wasn't at all"
      fv(first).defaultValue == "tofu"
      fv(second).defaultValue == null
      changes(r)*.featureValue*.id == [fv(first).id]
    when: "the first server might still be going"
      def other = newExecutor()
      later(59)
      runDue(r, other)
    then:
      fv(second).defaultValue == null
    when: "the next point is due as well, but waits its turn"
      clock.at = at(20).toInstant()
      def next = due(r.id, clock.at).last()
      def early = other.run(next.id, org.id)
    then:
      !early
    when: "the one that stopped is finished first, and then the next is applied rather than missed"
      r = runDue(r, other)
    then:
      r.status == ScheduledRolloutStatus.COMPLETED
      r.problems.isEmpty()
      fv(first).version == before + 2
      fv(first).defaultValue == "chago"
      fv(second).defaultValue == "fiona"
      changes(r).size() == 4
  }

  def "a slow server that has lost its claim changes nothing more"() {
    given:
      def (first, second) = inOrder(feature, newFeature())
      def r = enabled([values([(10): "tofu"], first), values([(10): "uni"], second)])
      clock.at = at(10).toInstant()
      def other = newExecutor()
      def before = fv(second).version
    and: "another server takes over once the first change is made"
      afterPublish = { UUID fvId ->
        if (fvId == fv(first).id) {
          afterPublish = { UUID id -> }
          later(61)
          runDue(r, other)
        }
      }
    when:
      r = runDue(r)
    then:
      r.status == ScheduledRolloutStatus.COMPLETED
      fv(second).version == before + 1
      changes(r).size() == 2
      logs(r).size() == 2
  }

  def "pausing it between two feature values stops the rest"() {
    given:
      def (first, second) = inOrder(feature, newFeature())
      def r = enabled([values([(10): "tofu", (20): "chago"], first), values([(10): "uni", (20): "fiona"], second)])
      afterPublish = { UUID fvId -> if (fvId == fv(first).id) api.pause(r.id, ling.id) }
    when:
      r = runAt(r, 10)
      afterPublish = { UUID fvId -> }
    then:
      r.status == ScheduledRolloutStatus.PAUSED
      r.pauseReason == ScheduledRolloutPauseReason.USER
      fv(first).defaultValue == "tofu"
      fv(second).defaultValue == null
      ticks(r)[0].outcome == "SUPERSEDED"
      logs(r)*.result as Set == [ScheduledRolloutResult.APPLIED, ScheduledRolloutResult.SUPERSEDED] as Set
    when: "it is resumed, the next point gives the other what it missed"
      resume(r)
      r = runAt(r, 20)
    then:
      r.status == ScheduledRolloutStatus.COMPLETED
      fv(second).defaultValue == "fiona"
  }

  def "a change that can't be saved is tried three times if someone was in the way, and the rest carry on"() {
    given:
      def (first, second) = inOrder(feature, newFeature())
      def r = enabled([values([(10): "tofu", (20): "chago"], first), values([(10): "uni", (20): "fiona"], second)])
      def tried = 0
      updates.before = { DbFeatureValue existing ->
        if (existing.id == fv(first).id && ++tried <= failures) throw new OptimisticLockingException()
      }
    when:
      r = runAt(r, 10)
    then:
      tried == 3
      fv(first).defaultValue == (failures == 3 ? null : "tofu")
      fv(second).defaultValue == "uni"
      r.status == ScheduledRolloutStatus.RUNNING
      r.problems*.code == (failures == 3 ? [ScheduledRolloutProblemCode.CHANGE_FAILED] : [])
    where:
      failures << [2, 3]
  }

  def "nothing is left of a change that fails after the value is saved"() {
    given: "the change is recorded after the value is saved"
      def r = enabled([values([(10): "tofu"])])
      def before = history(feature).size()
      sent.clear()
      published.clear()
      updates.after = { DbFeatureValue existing -> throw new IllegalStateException("it stopped there") }
    when:
      r = runAt(r, 10)
    then:
      r.problems*.code == [ScheduledRolloutProblemCode.CHANGE_FAILED]
      fv(feature).defaultValue == null
      history(feature).size() == before
      changes(r).isEmpty()
      logs(r)*.result == [ScheduledRolloutResult.FAILED]
      sent.isEmpty()
      published.isEmpty()
  }

  def "someone changing the same feature value and group at the same time doesn't stop either"() {
    given:
      def group = featureGroup(feature, "uni")
      def r = enabled([covering(feature, byDefault(*(1..5).collect { toValue(it * 10, "orm $it".toString()) }),
        target(FG_VALUE, group.id, *(1..5).collect { toValue(it * 10, "tofu $it".toString()) }))])
      def failed = Collections.synchronizedList([])
    when:
      (1..5).each { point ->
        clock.at = at(point * 10).toInstant()
        [
          { runDue(r) },
          { change(feature) { it.retired = !it.retired } },
          {
            def now = groupApi.getGroup(app1.id, group.id)
            groupApi.updateGroup(app1.id, superPerson, new FeatureGroupUpdate().id(group.id).version(now.version).description("point $point"))
          }
        ].collect { work ->
          Thread.start {
            try {
              work()
            } catch (OptimisticLockingException | FeatureGroupApi.OptimisticLockingException ignored) {
              // the person is told someone else got there first
            } catch (Throwable e) {
              failed.add(e)
            }
          }
        }*.join()
      }
      r = get(r)
    then:
      failed.isEmpty()
      r.status == ScheduledRolloutStatus.COMPLETED
      r.problems.isEmpty()
      fv(feature).defaultValue == "orm 5"
      groupValue(group.id, feature) == "tofu 5"
  }

  // ---- missed

  def "points due at once are each applied, in turn, if they are all in time"() {
    given:
      def r = enabled([values([(10): "tofu", (11): "chago", (12): "uni", (60): "fiona"])])
      def before = fv(feature).version
      clock.at = start.plusSeconds(13 * 60)
    when: "the latest is tried first"
      def waiting = due(r.id, clock.at)
      def outOfTurn = executor.run(waiting.last().id, org.id)
      r = runDue(r)
    then:
      waiting*.pointAt == [at(10), at(11), at(12)]*.toInstant()
      !outOfTurn
      r.status == ScheduledRolloutStatus.RUNNING
      r.problems.isEmpty()
      r.positionAt == at(12)
      fv(feature).version == before + 3
      changes(r)*.afterV.collect { it.contains("tofu") ? "tofu" : it.contains("chago") ? "chago" : "uni" } == ["tofu", "chago", "uni"]
  }

  def "a point that starts too late pauses it, and neither it nor what is due after it changes anything"() {
    given:
      def r = enabled([values([(10): "tofu", (12): "chago", (60): "uni"])])
    when:
      if (alreadyRun) runAt(r, 10)
      def before = fv(feature).version
      clock.at = start.plusSeconds(seconds)
      r = runDue(r)
    then:
      r.status == ScheduledRolloutStatus.PAUSED
      r.pauseReason == ScheduledRolloutPauseReason.MISSED_TICKS
      r.problems*.code == [ScheduledRolloutProblemCode.MISSED_TICKS]
      fv(feature).version == before
    when: "resuming needs catching up, which applies them as one"
      def refused = refusal { resume(r) }
    then:
      refused == ["NEEDS_CATCH_UP"]
    when:
      resume(r, true)
      r = runDue(r)
    then:
      r.status == ScheduledRolloutStatus.RUNNING
      r.problems.isEmpty()
      fv(feature).version == before + 1
      fv(feature).defaultValue == "chago"
      r.positionAt == at(12)
    where:
      alreadyRun | seconds
      false      | 13 * 60 + 1    // the first is over three minutes late, and the second is in time
      true       | 12 * 60 + 181  // over three minutes late
  }

  def "one that is a little late is still applied"() {
    given:
      def r = enabled([values([(10): "tofu"])])
      clock.at = start.plusSeconds(10 * 60 + 180)
    expect:
      runDue(r).status == ScheduledRolloutStatus.COMPLETED
  }

  def "finishing now applies everything that is left as one version, and completes it"() {
    given:
      def r = enabled([values([(10): "tofu", (20): "chago", (30): "uni"])])
      runAt(r, 10)
      r = api.pause(r.id, ling.id)
      def before = fv(feature).version
    when:
      api.finishNow(r.id, r.version, ling.id)
      r = runDue(r)
    then:
      r.status == ScheduledRolloutStatus.COMPLETED
      r.positionAt == at(30)
      fv(feature).version == before + 1
      fv(feature).defaultValue == "uni"
      ticks(r).every { it.doneAt != null }
  }

  // ---- whose name it is in

  def "a permission that has gone since pauses it before anything is changed"() {
    given:
      def r = enabled([values([(10): "tofu"])])
      setRoles(ling, roles as Set)
    when:
      r = runAt(r, 10)
    then:
      r.status == ScheduledRolloutStatus.PAUSED
      r.pauseReason == ScheduledRolloutPauseReason.NO_PERMISSION
      r.problems*.code == [ScheduledRolloutProblemCode.NO_PERMISSION, ScheduledRolloutProblemCode.ENDED_WHILE_PAUSED]
      r.problems[0].detail.contains(missing)
      fv(feature).defaultValue == null
    when: "someone who can takes over"
      def orm = person("Ormkorn")
      groupSqlApi.addPersonsToGroup(portfolioAdmins(), [orm.id], superuser, Opts.empty())
      r = api.takeOverEnabler(r.id, orm.id)
    then:
      r.enabler.id == orm.id
      r.status == ScheduledRolloutStatus.PAUSED
      r.problems*.code == [ScheduledRolloutProblemCode.ENDED_WHILE_PAUSED]
    when:
      resume(r, true, orm)
      r = runDue(r)
    then:
      r.status == ScheduledRolloutStatus.COMPLETED
      fv(feature).whoUpdated.id == orm.id
    where:
      roles                                   | missing
      [RoleType.READ, RoleType.UNLOCK]        | "SET_VALUE"
      [RoleType.RETIRE, RoleType.UNLOCK]      | "SET_VALUE"
      [RoleType.READ, RoleType.CHANGE_VALUE]  | "UNLOCK"
  }

  UUID portfolioAdmins() {
    groupSqlApi.getPortfolioAdminGroup(portfolio.id) ?: groupSqlApi.createGroup(portfolio.id,
      new CreateGroup().name("admins " + ranName()).admin(true), superPerson).id
  }

  def "whoever enabled it needn't be able to edit it any more for its changes to be made in their name"() {
    given:
      def orm = person("Ormkorn")
      def r
      if (how == "handed over") {
        r = enabled([values([(10): "tofu", (20): "uni"])])
        api.transfer(r.id, orm.id, ling.id)
      } else {
        r = draft([values([(10): "tofu", (20): "uni"])], orm)
        api.setEditors(r.id, [ling.id], orm.id)
        api.enable(r.id, get(r).version, ling.id)
        api.setEditors(r.id, [], orm.id)
      }
    when:
      r = runAt(r, 10)
    then:
      !api.get(r.id, ling.id).canEdit
      r.status == ScheduledRolloutStatus.RUNNING
      r.problems.isEmpty()
      fv(feature).defaultValue == "tofu"
      fv(feature).whoUpdated.id == ling.id
    when: "the new owner can pause it and carry on with it, still in ling's name"
      api.pause(r.id, orm.id)
      resume(get(r), false, orm)
      r = runAt(r, 20)
    then:
      r.status == ScheduledRolloutStatus.COMPLETED
      r.enabler.id == ling.id
      fv(feature).defaultValue == "uni"
      fv(feature).whoUpdated.id == ling.id
    where:
      how << ["handed over", "no longer an editor"]
  }

  def "one that was handed over still pauses if whoever enabled it loses a permission"() {
    given:
      def orm = person("Ormkorn")
      def r = enabled([values([(10): "tofu"])])
      api.transfer(r.id, orm.id, ling.id)
      setRoles(ling, [RoleType.READ, RoleType.CHANGE_VALUE] as Set)
    when:
      r = runAt(r, 10)
    then:
      r.pauseReason == ScheduledRolloutPauseReason.NO_PERMISSION
      r.problems[0].detail == "Lingling Kwong needs the UNLOCK permission in the environment"
      fv(feature).defaultValue == null
  }

  def "a new owner without the permissions it needs is told so, and until they have them or it is someone else's"() {
    given:
      def fwend = person("Fwend", [RoleType.READ, RoleType.CHANGE_VALUE] as Set)
      def orm = person("Ormkorn")
      def r = enabled([values([(10): "a", (20): "b", (30): "c"])])
    when:
      api.transfer(r.id, fwend.id, ling.id)
      def notice = notifications(r).find { it.code == "scheduled-rollout.owner-permissions" }
    then:
      told(r) == ["owner-permissions Fwend"] as Set
      notice.params.detail == "Fwend needs the UNLOCK permission in the environment"
      notice.params.willPause == "false"
    when: "it carries on"
      r = runAt(r, 10)
    then:
      r.status == ScheduledRolloutStatus.RUNNING
      told(r).contains("owner-permissions Fwend")
    when:
      if (how == "given it") setRoles(fwend, ALL_ROLES) else api.transfer(r.id, orm.id, fwend.id)
      runAt(r, 20)
    then:
      !told(r).any { it.startsWith("owner-permissions") }
    where:
      how << ["given it", "someone else's"]
  }

  def "a new owner is told that it is going to pause, as whoever enabled it can't make its changes"() {
    given:
      def orm = person("Ormkorn")
      def r = enabled([values([(10): "tofu"])])
      setRoles(ling, [RoleType.READ, RoleType.CHANGE_VALUE] as Set)
    when:
      api.transfer(r.id, orm.id, ling.id)
      def notice = notifications(r).find { it.code == "scheduled-rollout.owner-permissions" }
    then:
      notice.person.id == orm.id
      notice.params.willPause == "true"
      notice.params.detail == "Lingling Kwong needs the UNLOCK permission in the environment"
    when: "once it has, that is what they are told"
      runAt(r, 10)
    then:
      told(r).contains("no-permission Ormkorn")
      !told(r).any { it.startsWith("owner-permissions") }
  }

  def "a new owner is told again if whoever enabled it then can't make its changes, and what they are told is kept right"() {
    given:
      def fwend = person("Fwend", [RoleType.READ, RoleType.CHANGE_VALUE] as Set)
      def r = enabled([values([(10): "a", (20): "b"])])
      api.transfer(r.id, fwend.id, ling.id)
      def open = { notifications(r).findAll { it.code == "scheduled-rollout.owner-permissions" && it.whenResolved == null } }
      def first = open()
    when: "they lack something else as well"
      setRoles(fwend, [RoleType.READ] as Set)
      notices.update(r.id, clock.now())
    then:
      open()*.id == first*.id
      open()*.params*.detail == ["Fwend needs the SET_VALUE permission in the environment; " +
        "Fwend needs the UNLOCK permission in the environment"]
    when:
      setRoles(ling, [RoleType.READ, RoleType.CHANGE_VALUE] as Set)
      notices.update(r.id, clock.now())
    then: "that it is going to pause is news, to someone who has read the first"
      open().size() == 1
      open()*.id != first*.id
      open()[0].params.willPause == "true"
      open()[0].params.detail.contains("Lingling Kwong needs the UNLOCK permission")
    when:
      setRoles(ling, ALL_ROLES)
      notices.update(r.id, clock.now())
    then:
      open()*.id == first*.id
      open()[0].params.willPause == "false"
  }

  def "nobody is warned about a draft, or an owner who has what it needs"() {
    given:
      def fwend = person("Fwend", [RoleType.READ] as Set)
      def orm = person("Ormkorn")
      def draft = draft([values([(10): "a"])])
      def live = enabled([values([(10): "a"])])
    when:
      api.transfer(draft.id, fwend.id, ling.id)
      api.transfer(live.id, orm.id, ling.id)
    then:
      told(draft).isEmpty()
      told(live).isEmpty()
  }

  def "an enabler who is archived pauses it, but an owner who is doesn't"() {
    given:
      def orm = person("Ormkorn")
      def r = enabled([values([(10): "tofu", (20): "uni"])])
      runAt(r, 10)
      if (transferred) api.transfer(r.id, orm.id, ling.id)
    when:
      personSqlApi.delete(transferred ? orm.email : ling.email, true)
      r = get(r)
    then:
      r.status == (transferred ? ScheduledRolloutStatus.RUNNING : ScheduledRolloutStatus.PAUSED)
      r.problems*.code as Set == (transferred ? ["OWNER_ARCHIVED"] : ["OWNER_ARCHIVED", "ENABLER_ARCHIVED"])
        .collect { ScheduledRolloutProblemCode.valueOf(it) } as Set
    when:
      r = runAt(r, 20)
    then:
      fv(feature).defaultValue == (transferred ? "uni" : "tofu")
      r.status == (transferred ? ScheduledRolloutStatus.COMPLETED : ScheduledRolloutStatus.PAUSED)
    where:
      transferred << [true, false]
  }

  def "nothing is changed in the name of an enabler who isn't active in the organisation"() {
    given:
      def r = enabled([values([(10): "tofu"])])
      organisations.disabledPeople.add(ling.id)
      sent.clear()
    when:
      r = runAt(r, 10)
    then:
      r.status == ScheduledRolloutStatus.PAUSED
      r.pauseReason == ScheduledRolloutPauseReason.ENABLER_ARCHIVED
      fv(feature).defaultValue == null
      sent.isEmpty()
  }

  /** unlocked by its first point and to be locked again at the end, which nothing that isn't active may be */
  ScheduledRollout underWay() {
    feature = newFeature(FeatureValueType.STRING, true)
    def r = enabled([values([(10): "tofu", (20): "uni"]).unlock(true).relockAtEnd(true)])
    r = runAt(r, 10)
    assert !fv(feature).locked
    sent.clear()
    published.clear()
    return r
  }

  void quietlyCancelled(ScheduledRollout r, Set<String> before) {
    r = get(r)
    assert r.status == ScheduledRolloutStatus.CANCELLED
    assert stored(r).cancelledAt != null
    assert stored(r).relockBy == null
    assert ticks(r).every { it.doneAt != null }
    assert fv(feature).defaultValue == "tofu"
    assert !fv(feature).locked
    assert sent.isEmpty()
    assert published.isEmpty()
    assert notifications(r)*.dedupeKey as Set == before
  }

  def "a point that finds its organisation isn't active cancels it, and nobody is told"() {
    given:
      def r = underWay()
      def before = notifications(r)*.dedupeKey as Set
      organisations.inactive.add(org.id)
    when:
      r = runAt(r, 20)
      maintenance.lookAfter([org.id])
      maintenance.archiveOld()
    then:
      logs(r).last().result == ScheduledRolloutResult.SKIPPED_ORGANISATION_ARCHIVED
      quietlyCancelled(r, before)
    when: "it is active again"
      organisations.inactive.clear()
      runAt(r, 21)
      maintenance.lookAfter([org.id])
    then:
      quietlyCancelled(r, before)
  }

  def "an organisation that stops being active has its live ones cancelled there and then: #state"() {
    given:
      def r = underWay()
      if (state == "paused") api.pause(r.id, ling.id)
      if (state == "with a problem") {
        change(feature) { it.locked(true) }
        runAt(r, 20)
        change(feature) { it.locked(false) }
        sent.clear()
        published.clear()
      }
      def asDraft = draft([values([(30): "chago"], newFeature())])
      def before = notifications(r)*.dedupeKey as Set
      organisations.inactive.add(org.id)
      sent.clear()
      published.clear()
    when:
      ScheduledRolloutHooks.INSTANCE.organisationArchived(org.id)
      maintenance.lookAfter([org.id])
      runAt(r, 20)
    then:
      quietlyCancelled(r, before)
      get(asDraft).status == ScheduledRolloutStatus.DRAFT
    and: "what they had been told needed doing doesn't any more"
      told(r).every { it.startsWith("started") }
    where:
      state << ["running", "paused", "with a problem"]
  }

  def "an organisation that stops being active part way through a point has nothing more changed"() {
    given:
      def (first, second) = [feature, newFeature()].sort { fv(it).id }
      def r = enabled([values([(10): "a"], first), values([(10): "x"], second)])
      afterPublish = { UUID fvId -> organisations.inactive.add(org.id) }
      sent.clear()
    when:
      r = runAt(r, 10)
    then:
      r.status == ScheduledRolloutStatus.CANCELLED
      fv(first).defaultValue == "a"
      fv(second).defaultValue == null
      sent.size() == 1
      notifications(r).isEmpty()
  }

  def "a change stands if it can't be locked again straight away"() {
    given:
      def locked = newFeature(FeatureValueType.STRING, true)
      def r = enabled([values([(10): "a", (20): "b"], locked).unlock(true).relockAtEnd(true)])
      runAt(r, 10)
      def failing = new ScheduledRolloutRelocker(permissions, featureValues, Mock(ScheduledRolloutClock) {
        now() >> { throw new IllegalStateException("the database has gone") }
      })
      def flaky = new ScheduledRolloutSqlApi(convertUtils, permissions, configuration, converter, executor, stepBacks, failing, notices, clock, copies, pulls)
    when:
      r = flaky.cancel(r.id, ling.id)
    then:
      r.status == ScheduledRolloutStatus.CANCELLED
      !fv(locked).locked
    when:
      maintenance.lookAfter([org.id])
    then:
      fv(locked).locked
  }

  def "archiving the feature pauses it"() {
    given:
      def r = enabled([values([(10): "tofu"])])
    when:
      archiveStrategy.archiveApplicationFeature(fv(feature).feature)
      r = get(r)
    then:
      r.status == ScheduledRolloutStatus.PAUSED
      r.pauseReason == ScheduledRolloutPauseReason.FEATURE_ARCHIVED
    when: "that is noticed"
      maintenance.lookAfter([org.id])
    then:
      told(r).contains("feature-archived Lingling Kwong")
      ticks(r).isEmpty() || runAt(r, 10).status == ScheduledRolloutStatus.PAUSED
  }

  // ---- locking again

  def "locking again when it is cancelled, by whoever cancelled it"() {
    given:
      feature = newFeature(FeatureValueType.STRING, true)
      def orm = person("Ormkorn", roles as Set)
      def r = enabled([values([(10): "tofu", (20): "uni"]).unlock(true).relockAtEnd(true)])
      api.setEditors(r.id, [orm.id], ling.id)
      runAt(r, 10)
    when:
      r = api.cancel(r.id, orm.id)
    then: "it is cancelled either way"
      r.status == ScheduledRolloutStatus.CANCELLED
      fv(feature).locked == locked
      r.problems*.code == (locked ? [] : [ScheduledRolloutProblemCode.RELOCK_FAILED])
    when: "someone locks it themselves"
      change(feature) { it.locked = true }
    then:
      get(r).problems.isEmpty()
    where:
      roles                                                   | locked
      [RoleType.READ, RoleType.LOCK]                          | true
      [RoleType.READ, RoleType.CHANGE_VALUE, RoleType.UNLOCK] | false
  }

  def "a feature value taken out of it is locked again"() {
    given:
      feature = newFeature(FeatureValueType.STRING, true)
      def other = newFeature()
      def r = enabled([values([(10): "tofu", (20): "uni"]).unlock(true).relockAtEnd(true), values([(20): "fwend"], other)])
      runAt(r, 10)
      api.pause(r.id, ling.id)
    when:
      r = update(r, [values([(20): "fwend"], other)])
    then:
      fv(feature).locked
      fv(feature).defaultValue == "tofu"
      r.featureValues*.featureKey == [other.key]
    when:
      resume(r)
      r = runAt(r, 20)
    then:
      r.status == ScheduledRolloutStatus.COMPLETED
      fv(feature).defaultValue == "tofu"
      fv(other).defaultValue == "fwend"
  }

  // ---- telling people

  def "people are told when it starts and completes, once each"() {
    given:
      def orm = person("Ormkorn")
      def r = enabled([values([(10): "tofu", (20): "uni"])])
      if (transferred) api.transfer(r.id, orm.id, ling.id)
    when:
      runAt(r, 10)
    then:
      told(r) == who.collect { "started $it".toString() } as Set
    when:
      runAt(r, 20)
      notices.update(r.id, clock.at)
    then:
      told(r) == who.collectMany { ["started $it".toString(), "completed $it".toString()] } as Set
      notifications(r).size() == who.size() * 2
    where:
      transferred | who
      false       | ["Lingling Kwong"]
      true        | ["Lingling Kwong", "Ormkorn"]
  }

  def "an editor or enabler who has lost access to the environment isn't told of its problems, and everyone else is"() {
    given:
      def orm = person("Ormkorn")
      def fwend = person("Fwend")
      def r = enabled([values([(10): "a", (20): "b", (30): "c"])])
      api.setEditors(r.id, [orm.id, fwend.id], ling.id)
      runAt(r, 10)
    when:
      setRoles(orm, [] as Set)
      change(feature) { it.locked = true }
      runAt(r, 20)
    then:
      told(r) == ["target-locked Lingling Kwong", "target-locked Fwend", "target-locked PORTFOLIO_ADMIN",
        "target-locked SUPERADMIN", "started Lingling Kwong"] as Set
    when: "whoever has it enabled does too, so it can't carry on"
      setRoles(ling, [] as Set)
      runAt(r, 30)
    then:
      get(r).pauseReason == ScheduledRolloutPauseReason.NO_PERMISSION
      told(r).findAll { it.startsWith("no-permission") } == ["no-permission Fwend", "no-permission PORTFOLIO_ADMIN",
        "no-permission SUPERADMIN"] as Set
      told(r).findAll { it.contains("Lingling") } == ["started Lingling Kwong"] as Set
  }

  // someone can be told of the same thing as themselves and as an admin

  NotificationSqlApi getNotificationApi() { new NotificationSqlApi(convertUtils) }

  /** what they are shown of the scheduled rollout's locked features */
  List<Notification> shown(ScheduledRollout r, DbPerson person) {
    notificationApi.list(person.id).findAll { it.subjectId == r.id && it.code == "scheduled-rollout.target-locked" }
  }

  /** whether the bell's count is of what the list shows */
  boolean counted(DbPerson... people) {
    people.every { p -> notificationApi.unreadCount(p.id) == notificationApi.list(p.id).count { !it.read } }
  }

  UUID adminGroup(boolean superadmin) {
    superadmin ? groupSqlApi.findOrganizationAdminGroup(org.id, Opts.empty()).id :
      (groupSqlApi.getPortfolioAdminGroup(portfolio.id) ?:
        groupSqlApi.createGroup(portfolio.id, new CreateGroup().name(ranName()).admin(true), superPerson).id)
  }

  Set<UUID> superusersMade = []

  // the superusers' group is shared with the other specs, which count who is in it
  def cleanup() {
    superusersMade.each { groupSqlApi.deletePersonFromGroup(adminGroup(true), it, Opts.empty()) }
  }

  void makeAdmin(DbPerson person, boolean superadmin) {
    if (superadmin) superusersMade.add(person.id)
    groupSqlApi.systemAddPersonsToGroup(adminGroup(superadmin), [person.id], Opts.empty())
  }

  void noLongerAdmin(DbPerson person, boolean superadmin) {
    groupSqlApi.deletePersonFromGroup(adminGroup(superadmin), person.id, Opts.empty())
  }

  static NotificationAudience adminAudience(boolean superadmin) {
    superadmin ? NotificationAudience.SUPERADMIN : NotificationAudience.PORTFOLIO_ADMIN
  }

  /** one that ling owns and has enabled, which has a problem: its feature is locked */
  ScheduledRollout withLockedFeature() {
    def r = enabled([values([(10): "tofu", (20): "uni", (30): "fiona", (40): "chago"])])
    runAt(r, 10)
    change(feature) { it.locked = true }
    runAt(r, 20)
    return r
  }

  @Unroll
  def "someone who owns one and is #what is shown each problem once, and one they dismissed stays gone when they no longer are"() {
    given:
      def r = withLockedFeature()
    expect:
      shown(r, ling)*.audience == [NotificationAudience.PERSON]
    when:
      makeAdmin(ling, superadmin)
    then:
      shown(r, ling)*.audience == [adminAudience(superadmin)]
      counted(ling)
    when: "it is dismissed"
      notificationApi.dismiss(ling.id, shown(r, ling)[0].id)
    then: "the other isn't left"
      shown(r, ling).isEmpty()
      counted(ling)
    when:
      noLongerAdmin(ling, superadmin)
    then: "nor does it come back"
      shown(r, ling).isEmpty()
      counted(ling)
    where:
      what                        | superadmin
      "a superuser"               | true
      "an admin of its portfolio" | false
  }

  @Unroll
  def "someone who owns one and is #what is shown their own when they no longer are, read if they marked everything read: #markAllRead"() {
    given:
      def r = withLockedFeature()
      makeAdmin(ling, superadmin)
    when:
      if (markAllRead) notificationApi.list(ling.id).each { notificationApi.markRead(ling.id, it.id) }
    then:
      shown(r, ling)*.read == [markAllRead]
      !markAllRead || notificationApi.unreadCount(ling.id) == 0
      counted(ling)
    when:
      noLongerAdmin(ling, superadmin)
    then:
      shown(r, ling)*.audience == [NotificationAudience.PERSON]
      shown(r, ling)*.read == [markAllRead]
      !markAllRead || notificationApi.unreadCount(ling.id) == 0
      counted(ling)
    where:
      what                        | superadmin | markAllRead
      "a superuser"               | true       | true
      "a superuser"               | true       | false
      "an admin of its portfolio" | false      | true
      "an admin of its portfolio" | false      | false
  }

  @Unroll
  def "what someone read or dismissed as its owner is so when they become #what"() {
    given:
      def r = withLockedFeature()
    when:
      notificationApi.markRead(ling.id, shown(r, ling)[0].id)
      makeAdmin(ling, superadmin)
    then:
      shown(r, ling)*.audience == [adminAudience(superadmin)]
      shown(r, ling)*.read == [true]
      counted(ling)
    when:
      noLongerAdmin(ling, superadmin)
      notificationApi.dismiss(ling.id, shown(r, ling)[0].id)
      makeAdmin(ling, superadmin)
    then:
      shown(r, ling).isEmpty()
      counted(ling)
    where:
      what                        | superadmin
      "a superuser"               | true
      "an admin of its portfolio" | false
  }

  def "what an admin of its portfolio dismissed stays gone when they become a superuser"() {
    given:
      def orm = person("Ormkorn")
      makeAdmin(orm, false)
      def r = withLockedFeature()
    when:
      notificationApi.dismiss(orm.id, shown(r, orm)[0].id)
      makeAdmin(orm, true)
    then:
      shown(r, orm).isEmpty()
      counted(orm)
  }

  @Unroll
  def "what one of two people who are #what reads and dismisses is as it was for the other, and for an editor"() {
    given:
      def orm = person("Ormkorn")
      def fwend = person("Fwend")
      [ling, orm].each { makeAdmin(it, superadmin) }
      def r = enabled([values([(10): "tofu", (20): "uni", (30): "fiona"])])
      api.setEditors(r.id, [orm.id, fwend.id], ling.id)
      runAt(r, 10)
      change(feature) { it.locked = true }
      runAt(r, 20)
    when:
      notificationApi.markRead(orm.id, shown(r, orm)[0].id)
    then:
      shown(r, orm)*.read == [true]
      [ling, fwend].every { shown(r, it)*.read == [false] }
      counted(ling, orm, fwend)
    when:
      notificationApi.dismiss(orm.id, shown(r, orm)[0].id)
    then:
      shown(r, orm).isEmpty()
      [ling, fwend].every { shown(r, it)*.read == [false] }
      counted(ling, orm, fwend)
    when: "nor is it once they are told only as themselves"
      [ling, orm].each { noLongerAdmin(it, superadmin) }
    then:
      shown(r, orm).isEmpty()
      [ling, fwend].every { shown(r, it)*.read == [false] }
      counted(ling, orm, fwend)
    where:
      what                         | superadmin
      "superusers"                 | true
      "admins of its portfolio"    | false
  }

  @Unroll
  def "a problem that was dismissed by someone who is #what, is cleared and comes back is new to them"() {
    given:
      makeAdmin(ling, superadmin)
      def r = withLockedFeature()
      def dismissed = shown(r, ling)[0].id
      notificationApi.dismiss(ling.id, dismissed)
    when:
      change(feature) { it.locked = false }
      runAt(r, 30)
      change(feature) { it.locked = true }
      runAt(r, 40)
    then:
      shown(r, ling)*.audience == [adminAudience(superadmin)]
      shown(r, ling)*.read == [false]
      shown(r, ling)[0].id != dismissed
      counted(ling)
    when:
      noLongerAdmin(ling, superadmin)
    then:
      shown(r, ling)*.audience == [NotificationAudience.PERSON]
      shown(r, ling)*.read == [false]
      counted(ling)
    where:
      what                        | superadmin
      "a superuser"               | true
      "an admin of its portfolio" | false
  }

  /** deletes what is resolved, as the job does once it was resolved long enough ago */
  void deleteResolved() { notificationApi.deleteResolvedBefore(Instant.now().plus(Duration.ofDays(3650)), 1000) }

  @CompileStatic
  static List<DbNotificationRead> readsOf(DbPerson person, ScheduledRollout r) {
    return new QDbNotificationRead().id.personId.eq(person.id).notification.subjectId.eq(r.id).findList()
  }

  @CompileStatic
  static void resolveNow(List<UUID> ids) {
    new QDbNotification().id.in(ids).asUpdate().set("whenResolved", Instant.now()).update()
  }

  /** orm is told as its editor, did something to that, and is then an admin and no longer an editor: theirs is resolved */
  ScheduledRollout resolvedForEditors(DbPerson orm, boolean superadmin, Closure did) {
    def fwend = person("Fwend")
    def r = enabled([values([(10): "tofu", (20): "uni", (30): "fiona", (40): "chago"])])
    api.setEditors(r.id, [orm.id, fwend.id], ling.id)
    runAt(r, 10)
    change(feature) { it.locked = true }
    runAt(r, 20)
    did(r)
    makeAdmin(orm, superadmin)
    api.setEditors(r.id, [fwend.id], ling.id)
    runAt(r, 21)
    return r
  }

  @Unroll
  def "what someone #did is still so for #what once their own notification is deleted, while the problem is there"() {
    given:
      def orm = person("Ormkorn")
      def r = resolvedForEditors(orm, superadmin) {
        def own = shown(it, orm)[0].id
        dismissed ? notificationApi.dismiss(orm.id, own) : notificationApi.markRead(orm.id, own)
      }
      makeAdmin(ling, superadmin)
    expect: "their own is resolved, and the admins' is not"
      notifications(r).find { it.person?.id == orm.id }.whenResolved != null
      shown(r, orm)*.audience == (dismissed ? [] : [adminAudience(superadmin)])
    when: "their own is deleted, and the job runs again"
      2.times { deleteResolved() }
    then:
      !notifications(r).any { it.person?.id == orm.id }
      shown(r, orm)*.read == (dismissed ? [] : [true])
      counted(orm)
    and: "it is as it was for everyone else"
      shown(r, ling)*.read == [false]
      readsOf(ling, r).isEmpty()
      counted(ling)
    when: "the problem is gone, and so in time are its notifications"
      change(feature) { it.locked = false }
      runAt(r, 30)
      deleteResolved()
    then: "nothing is kept of what they did"
      readsOf(orm, r).isEmpty()
    when: "it comes back"
      change(feature) { it.locked = true }
      runAt(r, 40)
    then: "it is new to them"
      shown(r, orm)*.read == [false]
      counted(orm)
    where:
      what                        | superadmin | did         | dismissed
      "a superuser"               | true       | "dismissed" | true
      "a superuser"               | true       | "read"      | false
      "an admin of its portfolio" | false      | "dismissed" | true
      "an admin of its portfolio" | false      | "read"      | false
  }

  def "someone who did something to both keeps it all, and it moves on when the one it is kept with goes"() {
    given: "orm read their own, and dismissed the admins'"
      def orm = person("Ormkorn")
      def r = resolvedForEditors(orm, true) { notificationApi.markRead(orm.id, shown(it, orm)[0].id) }
      notificationApi.dismiss(orm.id, shown(r, orm)[0].id)
    when:
      deleteResolved()
    then:
      readsOf(orm, r).size() >= 1
      readsOf(orm, r).any { it.whenRead && it.whenDismissed }
      shown(r, orm).isEmpty()
    when: "each that it is kept with is resolved and deleted in turn, while another is open"
      def keptWith = readsOf(orm, r)*.id*.notificationId
      resolveNow(keptWith)
      deleteResolved()
    then: "it is with another"
      readsOf(orm, r).size() == 1
      !keptWith.contains(readsOf(orm, r)[0].id.notificationId)
      readsOf(orm, r)[0].whenDismissed != null
    when: "they are told as another kind of admin"
      noLongerAdmin(orm, true)
      makeAdmin(orm, false)
    then:
      shown(r, orm).isEmpty()
      counted(orm)
  }

  def "a problem that is cleared and comes back is told again, and moves with its owner"() {
    given:
      def orm = person("Ormkorn")
      def r = enabled([values([(10): "a", (20): "b", (30): "c", (40): "d"])])
      runAt(r, 10)
      change(feature) { it.locked = true }
      runAt(r, 20)
      def first = notifications(r).findAll { it.code == "scheduled-rollout.target-locked" }
    when:
      change(feature) { it.locked = false }
      runAt(r, 30)
      change(feature) { it.locked = true }
      runAt(r, 40)
      def all = notifications(r).findAll { it.code == "scheduled-rollout.target-locked" }
    then:
      first.size() == 3
      all.size() == 6
      all.count { it.whenResolved == null } == 3
    when:
      api.transfer(r.id, orm.id, ling.id)
    then: "ling still has it enabled"
      told(r).containsAll(["target-locked Lingling Kwong", "target-locked Ormkorn"])
  }
}
