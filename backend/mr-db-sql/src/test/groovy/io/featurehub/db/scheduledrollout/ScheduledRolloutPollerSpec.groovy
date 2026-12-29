package io.featurehub.db.scheduledrollout

import groovy.transform.CompileStatic
import io.featurehub.db.model.DbScheduledRolloutTick
import io.featurehub.db.model.DbSystemConfig
import io.featurehub.db.model.query.QDbScheduledRolloutTick
import io.featurehub.db.model.query.QDbSystemConfig
import io.featurehub.db.services.ScheduledRollouts
import io.featurehub.mr.model.FeatureValueType
import io.featurehub.mr.model.ScheduledRollout
import io.featurehub.mr.model.ScheduledRolloutArchiveReason
import io.featurehub.mr.model.ScheduledRolloutPauseReason
import io.featurehub.mr.model.ScheduledRolloutProblemCode
import io.featurehub.mr.model.ScheduledRolloutStatus

import spock.util.concurrent.PollingConditions

import java.time.Duration
import java.time.temporal.ChronoUnit
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class ScheduledRolloutPollerSpec extends ScheduledRolloutSpecification {
  ScheduledRolloutPoller poller
  Executor straightAway = { Runnable r -> r.run() } as Executor

  def setup() {
    clearTicks() // of every other test
    poller = newPoller()
  }

  ScheduledRolloutPoller newPoller() {
    new ScheduledRolloutPoller(executor, maintenance, new ScheduledRolloutConfig(convertUtils, organisations, settings), clock, settings)
  }

  @CompileStatic
  static void clearTicks() { new QDbScheduledRolloutTick().doneAt.isNull().delete() }

  /** as if they were of another organisation */
  @CompileStatic
  static void moveTo(ScheduledRollout r, UUID organisation) {
    new QDbScheduledRolloutTick().rollout.id.eq(r.id).asUpdate().set("organizationId", organisation).update()
  }

  @CompileStatic
  static List<DbScheduledRolloutTick> done() { return new QDbScheduledRolloutTick().doneAt.isNotNull().findList() }

  List<ScheduledRollout> several(int count, int minutes) {
    (1..count).collect { enabled([values([(minutes): "a"], newFeature())]) }
  }

  def "it runs what is due, and not what isn't"() {
    given:
      def (now, later) = [enabled([values([(10): "a"])]), enabled([values([(11): "b"], newFeature())])]
      clock.at = at(10).toInstant()
    when:
      poller.poll(straightAway)
    then:
      get(now).status == ScheduledRolloutStatus.COMPLETED
      get(later).status == ScheduledRolloutStatus.SCHEDULED
  }

  def "one organisation with a lot to do doesn't hold up another"() {
    given:
      settings.maxPerOrganisation = 2
      settings.batchSize = 3
      def busy = several(5, 10)
      def other = enabled([values([(11): "a"], newFeature())])
      def otherOrganisation = UUID.randomUUID()
      moveTo(other, otherOrganisation)
      clock.at = at(11).toInstant()
    when:
      poller.poll(straightAway)
    then:
      get(other).status == ScheduledRolloutStatus.COMPLETED
      busy.count { get(it).status == ScheduledRolloutStatus.COMPLETED } == 2
    when:
      2.times { poller.poll(straightAway) }
    then:
      busy.every { get(it).status == ScheduledRolloutStatus.COMPLETED }
  }

  def "a server takes no more than it has room for, and nothing it already has"() {
    given:
      settings.batchSize = 2
      several(3, 10)
      clock.at = at(10).toInstant()
      List<Runnable> waiting = []
      def slow = { Runnable r -> waiting.add(r) } as Executor
    when:
      2.times { poller.poll(slow) }
    then:
      waiting.size() == 2
    when: "another server can run what this one hasn't started"
      settings.batchSize = 50
      newPoller().poll(straightAway)
      def before = done().size()
      waiting*.run()
    then:
      done().size() == before
  }

  def "nothing is locked again in an organisation that isn't active, until it is"() {
    given: "one that was cancelled by a server that stopped before locking what it had unlocked"
      feature = newFeature(FeatureValueType.STRING, true)
      def r = enabled([values([(10): "tofu", (20): "uni"]).unlock(true).relockAtEnd(true)])
      runAt(r, 10)
      def cancelled = stored(r)
      cancelled.status = ScheduledRolloutStatus.CANCELLED
      cancelled.relockBy = cancelled.enabledBy
      cancelled.save()
      published.clear()
      organisations.inactive.add(org.id)
    when:
      maintenance.lookAfter([org.id])
    then:
      !fv(feature).locked
      published.isEmpty()
      stored(r).relockBy != null
    when:
      organisations.inactive.clear()
      maintenance.lookAfter([org.id])
    then:
      fv(feature).locked
      published == [fv(feature).id]
      stored(r).relockBy == null
  }

  def "each point is run in its own organisation, on whichever thread it gets"() {
    given:
      def first = enabled([values([(10): "a"])])
      def second = enabled([values([(10): "b"], newFeature())])
      def ids = [(fv(feature).id): UUID.randomUUID()]
      moveTo(first, ids[fv(feature).id])
      moveTo(second, UUID.randomUUID())
      def seen = Collections.synchronizedMap([:])
      updates.before = { existing -> seen[existing.id] = organisations.current.get() }
      clock.at = at(10).toInstant()
      def oneThread = Executors.newSingleThreadExecutor()
    when:
      poller.poll(oneThread)
      def leftOver = oneThread.submit({ organisations.current.get() } as java.util.concurrent.Callable).get(20, TimeUnit.SECONDS)
    then:
      seen.size() == 2
      seen.values().toSet().size() == 2
      seen[fv(feature).id] == ids[fv(feature).id]
      leftOver == null
    cleanup:
      oneThread?.shutdown()
  }

  // ---- how often it looks

  def "the interval has to be a whole number of seconds, between the least and the most allowed"() {
    given:
      def config = new ScheduledRolloutConfig(convertUtils, organisations, settings)
      def change = new io.featurehub.mr.model.UpdatedSystemConfig().key(ScheduledRolloutConfig.cfg_poll_seconds).value(value).version(1)
    expect:
      (config.presaveUpdateCheck([change], org.id) == null) == accepted
      accepted || config.presaveUpdateCheck([change], org.id).contains("from 15 to 90")
    where:
      value | accepted
      90    | true
      91    | false
      300   | false
      15    | true
      60    | true
      60.0  | true
      null  | true
      14    | false
      0     | false
      -1    | false
      20.5  | false
      "20"  | false
      "uni" | false
      true  | false
  }

  @CompileStatic
  void save(String value) {
    new QDbSystemConfig().id.key.eq(ScheduledRolloutConfig.cfg_poll_seconds).delete()
    if (value != null) {
      def setting = new DbSystemConfig(ScheduledRolloutConfig.cfg_poll_seconds, org.id, dbSuperPerson)
      setting.value = value
      setting.save()
    }
  }

  def "a point found as late as the interval allows is never missed: grace #grace, least #floor, set to #saved"() {
    given:
      if (floor != null) System.setProperty(ScheduledRolloutConfig.FLOOR_PROPERTY, floor)
      settings = new ScheduledRolloutSettings()
      settings.missedGraceSeconds = grace
      executor = newExecutor()
      save(saved)
      def config = new ScheduledRolloutConfig(convertUtils, organisations, settings)
      def r = enabled([values([(10): "tofu"])])
    expect:
      config.pollSeconds() == used
    when: "it was looked for just before it was due"
      clock.at = start.plusSeconds(10 * 60 + used + 1)
      r = runDue(r)
    then:
      r.status == ScheduledRolloutStatus.COMPLETED
    cleanup:
      System.clearProperty(ScheduledRolloutConfig.FLOOR_PROPERTY)
      save(null)
    where:
      grace | floor | saved || used
      180   | null  | "300" || 90
      180   | null  | "60"  || 60
      10    | null  | null  || 15
      180   | "400" | null  || 400
  }

  def "looking after them doesn't hold up looking for what is due"() {
    given:
      def looking = new CountDownLatch(1)
      def go = new CountDownLatch(1)
      def slow = new ScheduledRolloutMaintenance(new TestOrganisations() {
        @Override List<UUID> organisationIds() {
          looking.countDown()
          go.await(20, TimeUnit.SECONDS)
          return []
        }
      }, permissions, stepBacks, relocker, notices, converter, clock, settings)
      System.setProperty(ScheduledRolloutConfig.FLOOR_PROPERTY, "1")
      settings = new ScheduledRolloutSettings()
      settings.poolSize = 1
      organisations.setsPollInterval = false
      def r = enabled([values([(10): "tofu"])])
      poller = new ScheduledRolloutPoller(executor, slow, new ScheduledRolloutConfig(convertUtils, organisations, settings), clock, settings)
    when:
      poller.started()
      def started = looking.await(20, TimeUnit.SECONDS)
      clock.at = at(10).toInstant()
    then:
      started
      new PollingConditions(timeout: 10).eventually { assert get(r).status == ScheduledRolloutStatus.COMPLETED }
      go.count == 1
    cleanup:
      go.countDown()
      poller.shutdown()
      System.clearProperty(ScheduledRolloutConfig.FLOOR_PROPERTY)
  }

  def "the longer of the setting and the least allowed is used"() {
    given:
      if (floor != null) System.setProperty(ScheduledRolloutConfig.FLOOR_PROPERTY, floor)
      settings = new ScheduledRolloutSettings()
      def config = new ScheduledRolloutConfig(convertUtils, organisations, settings)
      save(saved)
      organisations.setsPollInterval = organisationSets
    expect:
      config.pollSeconds() == used
    cleanup:
      System.clearProperty(ScheduledRolloutConfig.FLOOR_PROPERTY)
      save(null)
    where:
      floor  | saved | organisationSets || used
      null   | null  | true             || 15
      null   | "60"  | true             || 60
      "5"    | null  | true             || 15
      "5"    | "7"   | true             || 7
      "30"   | "20"  | true             || 30
      "30"   | null  | true             || 30
      "none" | null  | true             || 15
      "0"    | "20"  | true             || 20
      "5"    | "60"  | false            || 5
  }

  // ---- looking after them

  def "one whose last point passes while it is paused says so"() {
    given:
      def r = enabled([values([(10): "a", (20): "b"])])
      runAt(r, 10)
      api.pause(r.id, ling.id)
      clock.at = at(20).toInstant()
    when:
      maintenance.lookAfter([org.id])
      r = get(r)
    then:
      r.status == ScheduledRolloutStatus.PAUSED
      r.problems*.code == [ScheduledRolloutProblemCode.ENDED_WHILE_PAUSED]
      told(r).contains("ended-while-paused Lingling Kwong")
    when: "new points are given to it"
      r = update(r, [values([(10): "a", (30): "b"])])
    then:
      r.problems.isEmpty()
      told(r).every { !it.startsWith("ended-while-paused") }
  }

  def "an owner who goes is noticed, and so is one who comes back"() {
    given:
      def orm = person("Ormkorn")
      def r = enabled([values([(10): "a"])])
      organisations.disabledPeople.add(ling.id)
    when:
      maintenance.lookAfter([org.id])
    then:
      get(r).problems*.code == [ScheduledRolloutProblemCode.OWNER_ARCHIVED]
    when:
      organisations.disabledPeople.clear()
      maintenance.lookAfter([org.id])
    then:
      get(r).problems.isEmpty()
      told(r).isEmpty()
  }

  def "what a server that stopped hadn't got to is done: locking again, and telling people"() {
    given:
      feature = newFeature(FeatureValueType.STRING, true)
      def r = enabled([values([(10): "a"]).unlock(true).relockAtEnd(true)])
      updates.before = { existing -> if (!existing.locked) throw new Error("the server stopped") }
      clock.at = at(10).toInstant()
    when:
      runDue(r)
    then:
      thrown(Error)
      get(r).status == ScheduledRolloutStatus.COMPLETED
      !fv(feature).locked
    when:
      updates.before = { existing -> }
      maintenance.lookAfter([org.id])
    then:
      fv(feature).locked
      told(r) == ["started Lingling Kwong", "completed Lingling Kwong"] as Set
  }

  def "a notification another server has written doesn't stop the rest"() {
    given:
      def r = enabled([values([(10): "a", (20): "b"])])
      def key = "scheduled-rollout:${r.id}:started:0:PERSON:${ling.id}".toString()
      runAt(r, 10)
    expect:
      notifications(r)*.dedupeKey == [key]
    when: "it is told to write it again"
      db.sqlUpdate("update fh_sched_rollout set notice_events = 'started:0', notices_due = :now where id = :id")
        .setParameter("now", clock.at).setParameter("id", r.id).execute()
      2.times { notices.update(r.id, clock.at) }
    then:
      notifications(r).size() == 1
      stored(r).noticesDue == null
  }

  def "a finished one is archived after #days days"() {
    given:
      def r = enabled([values([(10): "a", (20): "b"])])
      runAt(r, 10)
      if (how == "COMPLETED") runAt(r, 20)
      if (how == "CANCELLED") api.cancel(r.id, ling.id)
      if (how == "PAUSED") api.pause(r.id, ling.id)
      if (how != "RUNNING") clock.at = at(20).toInstant()
    when:
      clock.at = clock.at.plus(7, ChronoUnit.DAYS).minusSeconds(how == "CANCELLED" ? 601 : 1)
      maintenance.archiveOld()
    then:
      get(r).archivedAt == null
    when:
      later(2)
      maintenance.archiveOld()
      r = get(r)
    then:
      (r.archivedAt != null) == archived
      r.archiveReason == (archived ? ScheduledRolloutArchiveReason.AUTO : null)
      stored(r).status.name() == how
    where:
      how         | archived
      "COMPLETED" | true
      "CANCELLED" | true
      "PAUSED"    | true
      "RUNNING"   | false
      days = 7
  }

  def "one archived while it was paused is locked again, and frees its feature values"() {
    given:
      feature = newFeature(FeatureValueType.STRING, true)
      def r = enabled([values([(10): "a", (20): "b"]).unlock(true).relockAtEnd(true)])
      runAt(r, 10)
      api.pause(r.id, ling.id)
      clock.at = at(20).toInstant().plus(8, ChronoUnit.DAYS)
      if (!active) organisations.inactive.add(org.id)
    when:
      maintenance.archiveOld()
    then:
      (get(r).archivedAt != null) == active
      fv(feature).locked == active
    where:
      active << [true, false]
  }

  def "a draft nobody has touched for 90 days is archived, and one unarchived gets as long again"() {
    given:
      def r = draft([values([(10): "a"])])
      clock.at = java.time.Instant.now().plus(89, ChronoUnit.DAYS)
      maintenance.archiveOld()
    expect:
      get(r).archivedAt == null
    when:
      clock.at = clock.at.plus(2, ChronoUnit.DAYS)
      maintenance.archiveOld()
    then:
      get(r).archivedAt != null
    when:
      api.unarchive(r.id, ling.id)
      clock.at = clock.at.plus(89, ChronoUnit.DAYS)
      maintenance.archiveOld()
    then:
      get(r).archivedAt == null
      get(r).status == ScheduledRolloutStatus.DRAFT
  }

  def "a period of nothing means never"() {
    given:
      settings.archiveAfterDays = 0
      def r = enabled([values([(10): "a"])])
      runAt(r, 10)
      clock.at = clock.at.plus(400, ChronoUnit.DAYS)
    when:
      maintenance.archiveOld()
    then:
      get(r).archivedAt == null
      get(r).archivesAt == null
  }

  def "the database's time is now"() {
    expect:
      Duration.between(new DatabaseClock().now(), java.time.Instant.now()).abs().seconds < 5
  }
}
