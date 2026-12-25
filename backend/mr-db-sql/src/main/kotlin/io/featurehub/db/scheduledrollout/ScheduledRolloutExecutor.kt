package io.featurehub.db.scheduledrollout

import io.featurehub.db.api.FeatureApi
import io.featurehub.db.api.PersonFeaturePermission
import io.featurehub.db.messaging.FeatureValueChangeSource
import io.featurehub.db.model.DbFeatureValue
import io.featurehub.db.model.DbScheduledRollout
import io.featurehub.db.model.DbScheduledRolloutLog
import io.featurehub.db.model.DbScheduledRolloutTarget
import io.featurehub.db.model.DbScheduledRolloutTick
import io.featurehub.db.model.query.QDbScheduledRollout
import io.featurehub.db.model.query.QDbScheduledRolloutLog
import io.featurehub.db.model.query.QDbScheduledRolloutTick
import io.featurehub.db.services.ScheduledRolloutHooks
import io.featurehub.db.services.ScheduledRolloutSteps
import io.featurehub.db.services.ScheduledRollouts
import io.featurehub.metrics.MetricsCollector
import io.featurehub.mr.model.ScheduledRolloutPauseReason
import io.featurehub.mr.model.ScheduledRolloutProblemCode
import io.featurehub.mr.model.ScheduledRolloutRefusalCode
import io.featurehub.mr.model.ScheduledRolloutResult
import io.featurehub.mr.model.ScheduledRolloutStatus
import io.featurehub.mr.model.ScheduledRolloutTargetType
import io.featurehub.mr.model.ScheduledRolloutTickKind
import jakarta.inject.Inject
import org.slf4j.LoggerFactory
import java.time.Instant
import java.util.UUID

/**
 * Runs a scheduled rollout's points. Each server that finds one due may try to run it: the one that claims it does. Each
 * feature value is changed in a transaction of its own, with everything recorded about the change, so a server that
 * stops part way leaves each one either changed and recorded, or not changed. Another server then does the rest.
 */
class ScheduledRolloutExecutor @Inject constructor(
  private val organisations: ScheduledRolloutOrganisations,
  private val permissions: ScheduledRolloutPermissions,
  private val featureValues: ScheduledRolloutFeatureValues,
  private val relocker: ScheduledRolloutRelocker,
  private val notices: ScheduledRolloutNotices,
  private val clock: ScheduledRolloutClock,
  private val settings: ScheduledRolloutSettings,
) {
  /** this server, as the one running a point */
  var server: String = UUID.randomUUID().toString()

  /** what this server is running, and what the scheduled rollout was when it started: if that changes, it stops */
  private class Run(
    val tickId: UUID, val rolloutId: UUID, val organisationId: UUID, val generation: Long, val runRevision: Long, val status: ScheduledRolloutStatus,
    val kind: ScheduledRolloutTickKind, val pointAt: Instant, val featureValueIds: List<UUID>,
    val permission: PersonFeaturePermission, val source: FeatureValueChangeSource
  )

  /**
   * Runs a point if it can be claimed now.
   *
   * @return false if it can't: it is being run, it has been, or an earlier one of the same scheduled rollout is first
   */
  fun run(tickId: UUID, organisationId: UUID): Boolean = organisations.within(organisationId) {
    val timer = duration.startTimer()
    try {
      val rolloutId = retryingConflicts { inTransaction { claim(tickId) } } ?: return@within false
      val run = retryingConflicts { inTransaction { start(tickId, organisationId) } }
      if (run != null) {
        // one at a time, stopping at the first that finds the scheduled rollout has changed or isn't this server's
        run.featureValueIds.all { change(run, it) }
        retryingConflicts { inTransaction { finish(run) } }
        relocker.relock(rolloutId)
      }
      notices.update(rolloutId, clock.now())
      logOutcome(tickId, organisationId)
      true
    } finally {
      timer.observeDuration()
    }
  }

  private fun logOutcome(tickId: UUID, organisationId: UUID) {
    val tick = QDbScheduledRolloutTick().id.eq(tickId).findOne() ?: return
    outcomes.labels(tick.outcome ?: "UNFINISHED").inc()
    log.info("scheduled rollout {}: organisation {}, {} for the point at {}: {}", tick.rollout.id, organisationId,
      tick.tickKind, tick.pointAt, tick.outcome)
  }

  /** @return the scheduled rollout, if this server now has the point to run */
  private fun claim(tickId: UUID): UUID? {
    val rolloutId = QDbScheduledRolloutTick().id.eq(tickId).doneAt.isNull.findOne()?.rollout?.id ?: return null
    // points of the same scheduled rollout are claimed in turn
    ScheduledRollouts.lock(rolloutId) ?: return null
    val now = clock.now()
    val tick = QDbScheduledRolloutTick().id.eq(tickId).doneAt.isNull.forUpdate().findOne() ?: return null
    tick.claimedAt?.let {
      if (it.isAfter(now.minus(settings.claimTimeout))) return null
      timeouts.inc()
    }
    if (QDbScheduledRolloutTick().rollout.id.eq(rolloutId).doneAt.isNull.id.ne(tickId).fireAt.le(tick.fireAt).findList()
        .any { inTurn.compare(it, tick) < 0 }) return null

    tick.claimedBy = server
    tick.claimedAt = now
    if (tick.firstClaimedAt == null) tick.firstClaimedAt = now
    tick.save()
    return rolloutId
  }

  /** checks it may run at all. If not, that is the end of it. */
  private fun start(tickId: UUID, organisationId: UUID): Run? {
    val rolloutId = QDbScheduledRolloutTick().id.eq(tickId).findOne()?.rollout?.id ?: return null
    val rollout = ScheduledRollouts.lock(rolloutId) ?: return null
    val tick = mine(tickId) ?: return null
    val now = clock.now()
    val parts = ScheduledRolloutParts(rollout)

    fun stop(result: ScheduledRolloutResult, message: String, pause: ScheduledRolloutPauseReason? = null,
             problem: ScheduledRolloutProblemCode? = null): Run? {
      if (pause != null) ScheduledRollouts.pause(rollout, pause, now)
      if (problem != null) ScheduledRollouts.raise(rollout, problem, now, detail = message)
      done(tick, result.name, now)
      write(tick, null, null, result, message, null, now)
      if (rollout.status == ScheduledRolloutStatus.PAUSED) raiseIfEnded(rollout, parts, now)
      rollout.save()
      return null
    }

    val runnable = rollout.archivedAt == null && rollout.generation == tick.generation && when (tick.tickKind) {
      ScheduledRolloutTickKind.POINT, ScheduledRolloutTickKind.CATCH_UP -> rollout.status in ScheduledRollouts.started
      ScheduledRolloutTickKind.FINISH_NOW -> rollout.status == ScheduledRolloutStatus.PAUSED
      ScheduledRolloutTickKind.RETRY ->
        rollout.status == ScheduledRolloutStatus.RUNNING || rollout.status == ScheduledRolloutStatus.PAUSED
    }
    if (!runnable) return stop(ScheduledRolloutResult.SKIPPED_PAUSED, "It was ${rollout.status.name.lowercase()}")

    if (!organisations.isOrganisationActive(organisationId)) {
      return stop(ScheduledRolloutResult.SKIPPED_ORGANISATION_ARCHIVED, "The organisation is archived",
        ScheduledRolloutPauseReason.ORGANISATION_ARCHIVED)
    }

    missed(tick, now)?.let { why ->
      othersDue(tick, now).forEach {
        done(it, ScheduledRolloutResult.SKIPPED_PAUSED.name, now)
        write(it, null, null, ScheduledRolloutResult.SKIPPED_PAUSED, why, null, now)
      }
      return stop(ScheduledRolloutResult.SKIPPED_PAUSED, why, ScheduledRolloutPauseReason.MISSED_TICKS,
        ScheduledRolloutProblemCode.MISSED_TICKS)
    }

    val enabler = rollout.enabledBy
    val relocks = parts.unlocks.values.any { it.isRelockAtEnd }
    val problems = if (enabler == null) listOf() else permissions.carryOnProblems(rollout, enabler, relocks)
    if (enabler == null || problems.any { it.code == ScheduledRolloutRefusalCode.ENABLER_ARCHIVED }) {
      return stop(ScheduledRolloutResult.SKIPPED_ENABLER_ARCHIVED, problems.firstOrNull()?.message ?: "Nobody has it enabled",
        ScheduledRolloutPauseReason.ENABLER_ARCHIVED, ScheduledRolloutProblemCode.ENABLER_ARCHIVED)
    }
    if (problems.isNotEmpty()) {
      return stop(ScheduledRolloutResult.SKIPPED_NO_PERMISSION, problems.joinToString("; ") { it.message },
        ScheduledRolloutPauseReason.NO_PERMISSION, ScheduledRolloutProblemCode.NO_PERMISSION)
    }

    if (rollout.status == ScheduledRolloutStatus.SCHEDULED) {
      rollout.status = ScheduledRolloutStatus.RUNNING
      rollout.save()
    }

    return Run(tickId, rolloutId, organisationId, rollout.generation, rollout.runRevision, rollout.status, tick.tickKind, tick.pointAt,
      parts.featureValues.map { it.featureValue.id }, permissions.inEnvironment(enabler, rollout.environment.id),
      parts.source(tick.pointAt, false))
  }

  /** the tick, locked, if this server still has it to run */
  private fun mine(tickId: UUID): DbScheduledRolloutTick? =
    QDbScheduledRolloutTick().id.eq(tickId).claimedBy.eq(server).doneAt.isNull.forUpdate().findOne()

  /** other points that are due and that nobody has started */
  private fun othersDue(tick: DbScheduledRolloutTick, now: Instant): List<DbScheduledRolloutTick> =
    QDbScheduledRolloutTick().rollout.id.eq(tick.rollout.id).id.ne(tick.id).doneAt.isNull.firstClaimedAt.isNull
      .tickKind.eq(ScheduledRolloutTickKind.POINT).fireAt.le(now).findList()

  /**
   * Why this counts as missed, if it does. That is judged on when it was first claimed, so one that was started in time
   * by a server that stopped is finished by another, however late that is.
   */
  private fun missed(tick: DbScheduledRolloutTick, now: Instant): String? {
    val first = tick.firstClaimedAt ?: now
    // already under way, so whoever started it found it wasn't missed
    if (QDbScheduledRolloutLog().tick.id.eq(tick.id).exists()) return null
    if (first.isAfter(tick.fireAt.plus(settings.missedGrace))) return "It started too long after its time"
    if (tick.tickKind != ScheduledRolloutTickKind.POINT) return null

    // it is meant to wait for the one before it to finish, and more may have come due while it did
    val waited = QDbScheduledRolloutTick().rollout.id.eq(tick.rollout.id).generation.eq(tick.generation).id.ne(tick.id)
      .doneAt.ge(tick.fireAt).fireAt.lt(tick.fireAt).exists()
    return if (!waited && othersDue(tick, first).isNotEmpty()) "Several points were due at once" else null
  }

  /** @return false to stop there */
  private fun change(run: Run, fvId: UUID): Boolean {
    try {
      return retryingConflicts { inTransaction { apply(run, fvId) } }
    } catch (e: Exception) {
      val why = when {
        isConflict(e) -> "Someone else was changing it"
        e is FeatureApi.NoAppropriateRole -> "The permissions to change it have gone"
        e is ChangeRefused -> e.message!!
        else -> "It could not be saved"
      }
      log.warn("scheduled rollout {}: unable to change feature value {}: {}", run.rolloutId, fvId, why, e)
      return retryingConflicts { inTransaction { failed(run, fvId, why) } }
    }
  }

  private class ChangeRefused(message: String) : RuntimeException(message)

  /** the scheduled rollout, locked, if it is still as it was when this started. @return null to stop */
  private fun stillRunning(run: Run, tick: DbScheduledRolloutTick, fvId: UUID, now: Instant): DbScheduledRollout? {
    val rollout = ScheduledRollouts.lock(run.rolloutId) ?: return null
    if (rollout.status == run.status && rollout.generation == run.generation && rollout.runRevision == run.runRevision &&
      rollout.archivedAt == null) return rollout

    dueTargets(ScheduledRolloutParts(rollout), fvId, run.pointAt).forEach {
      write(tick, fvId, it.id, ScheduledRolloutResult.SUPERSEDED, "The scheduled rollout changed while this ran", null, now)
    }
    return null
  }

  private fun dueTargets(parts: ScheduledRolloutParts, fvId: UUID, pointAt: Instant): List<DbScheduledRolloutTarget> {
    val fv = parts.featureValues.find { it.featureValue.id == fvId } ?: return listOf()
    val due = parts.changes(fvId, fv.positionAt, pointAt).map { it.second.targetId }.toSet()
    return parts.targets.filter { it.id in due }
  }

  private fun apply(run: Run, fvId: UUID): Boolean {
    val now = clock.now()
    val groups = QDbScheduledRollout().id.eq(run.rolloutId).findOne()?.let { ScheduledRolloutParts(it) }
      ?.targetsOf(fvId)?.filter { it.targetType == ScheduledRolloutTargetType.FG_VALUE }?.map { UUID.fromString(it.strategyRef) }
      ?: listOf()
    val fv = featureValues.lock(fvId, groups) ?: return true
    val rollout = ScheduledRollouts.lock(run.rolloutId) ?: return false
    // whichever server has it is the one that says what happened. This also says that this one is still going
    val tick = mine(run.tickId) ?: return false
    tick.claimedAt = now
    tick.save()
    stillRunning(run, tick, fvId, now) ?: return false
    if (!organisations.isOrganisationActive(run.organisationId)) {
      // it was when this started, and what it serves has been taken away since
      ScheduledRollouts.pause(rollout, ScheduledRolloutPauseReason.ORGANISATION_ARCHIVED, now)
      rollout.save()
      return false
    }

    val parts = ScheduledRolloutParts(rollout)
    val covered = parts.featureValues.find { it.featureValue.id == fvId } ?: return true
    val steps = parts.changes(fvId, covered.positionAt, run.pointAt).map { it.second }
    val unlocking = parts.isStillToUnlock(fvId)
    if (steps.isEmpty() && !unlocking) return true
    val targets = parts.targets.filter { target -> steps.any { it.targetId == target.id } }

    if (fv.isLocked && !unlocking) {
      targets.forEach { write(tick, fvId, it.id, ScheduledRolloutResult.SKIPPED_LOCKED, "The feature value is locked", null, now) }
      ScheduledRollouts.raise(rollout, ScheduledRolloutProblemCode.TARGET_LOCKED, now, fvId)
      rollout.save()
      return true
    }

    val applied = ScheduledRolloutSteps.apply(featureValues.read(fv), fv.feature.valueType, steps)
    featureValues.problem(applied, fv)?.let { throw ChangeRefused(it) }

    val wasLocked = fv.isLocked
    if (wasLocked) applied.featureValue.locked(false)
    if (wasLocked || applied.changes.isNotEmpty()) featureValues.save(fv, applied, run.permission, run.source)

    if (wasLocked) featureValues.recordLock(rollout, fv, tick, now, false)
    if (unlocking) {
      parts.unlocks[fvId]!!.apply { unlockedAt = now }.save()
    }
    applied.changes.forEach { featureValues.record(rollout, fv, tick, now, it) }
    targets.forEach { target ->
      val result = when {
        target.id in applied.missing -> ScheduledRolloutResult.SKIPPED_ORPHANED
        applied.changes.any { it.targetId == target.id } -> ScheduledRolloutResult.APPLIED
        else -> ScheduledRolloutResult.NO_CHANGE
      }
      write(tick, fvId, target.id, result, null, if (result == ScheduledRolloutResult.APPLIED) fv.version else null, now)
    }

    covered.positionAt = run.pointAt
    covered.save()
    if (ScheduledRolloutParts.isAfter(run.pointAt, rollout.positionAt)) rollout.positionAt = run.pointAt
    ScheduledRollouts.clear(rollout, now) {
      it.featureValueId == fvId &&
        (it.code == ScheduledRolloutProblemCode.TARGET_LOCKED || it.code == ScheduledRolloutProblemCode.CHANGE_FAILED)
    }
    if (applied.missing.isNotEmpty()) {
      ScheduledRolloutHooks.orphan(rollout, targets.filter { it.id in applied.missing }, rollout.enabledBy, now)
    }
    rollout.save()
    return true
  }

  private fun failed(run: Run, fvId: UUID, why: String): Boolean {
    val now = clock.now()
    ScheduledRollouts.lock(run.rolloutId) ?: return false
    val tick = mine(run.tickId) ?: return false
    val rollout = stillRunning(run, tick, fvId, now) ?: return false
    dueTargets(ScheduledRolloutParts(rollout), fvId, run.pointAt).forEach {
      write(tick, fvId, it.id, ScheduledRolloutResult.FAILED, why, null, now)
    }
    ScheduledRollouts.raise(rollout, ScheduledRolloutProblemCode.CHANGE_FAILED, now, fvId, detail = why)
    rollout.save()
    return true
  }

  private fun finish(run: Run) {
    val rollout = ScheduledRollouts.lock(run.rolloutId) ?: return
    val tick = mine(run.tickId) ?: return
    val now = clock.now()

    if (rollout.status != run.status || rollout.generation != run.generation || rollout.runRevision != run.runRevision ||
      rollout.archivedAt != null) {
      done(tick, ScheduledRolloutResult.SUPERSEDED.name, now)
      return
    }

    if (ScheduledRolloutParts.isAfter(run.pointAt, rollout.positionAt)) rollout.positionAt = run.pointAt
    done(tick, ScheduledRolloutResult.APPLIED.name, now)
    if (QDbScheduledRolloutTick().rollout.id.eq(rollout.id).generation.eq(run.generation).id.ne(tick.id)
        .outcome.eq(ScheduledRolloutResult.APPLIED.name).findCount() == 0) {
      ScheduledRolloutNotices.started(rollout, now)
    }

    val parts = ScheduledRolloutParts(rollout)
    if (parts.pointsLeft.isEmpty()) end(rollout, parts, now)
    rollout.save()
  }

  /** what happens once every point has been reached. The [rollout] is locked, and saved by the caller. */
  internal fun end(rollout: DbScheduledRollout, parts: ScheduledRolloutParts, now: Instant) {
    if (parts.outstanding().isEmpty()) {
      ScheduledRollouts.complete(rollout, now)
      ScheduledRolloutNotices.completed(rollout, now)
    } else if (!ScheduledRollouts.pause(rollout, ScheduledRolloutPauseReason.CHANGES_OUTSTANDING, now)) {
      rollout.pauseReason = ScheduledRolloutPauseReason.CHANGES_OUTSTANDING
      ScheduledRollouts.clear(rollout, now, ScheduledRolloutProblemCode.ENDED_WHILE_PAUSED)
    }
  }

  private fun done(tick: DbScheduledRolloutTick, outcome: String, now: Instant) {
    tick.doneAt = now
    tick.outcome = outcome
    tick.save()
  }

  /** What happened is written once. If it is run again by another server, that replaces anything but a change made. */
  private fun write(
    tick: DbScheduledRolloutTick, fvId: UUID?, targetId: UUID?, result: ScheduledRolloutResult, message: String?,
    fvVersion: Long?, now: Instant
  ) {
    val existing = QDbScheduledRolloutLog().tick.id.eq(tick.id)
      .let { if (targetId == null) it.targetId.isNull else it.targetId.eq(targetId) }.findOne()
    if (existing?.result == ScheduledRolloutResult.APPLIED || existing?.result == ScheduledRolloutResult.NO_CHANGE) return

    (existing ?: DbScheduledRolloutLog()).apply {
      this.tick = tick
      featureValueId = fvId
      this.targetId = targetId
      this.result = result
      this.message = message?.take(500)
      this.fvVersion = fvVersion
      whenLogged = now
    }.save()
  }

  companion object {
    private val log = LoggerFactory.getLogger(ScheduledRolloutExecutor::class.java)
    private val duration = MetricsCollector.histogram("mr_scheduled_rollout_point_seconds", "How long a scheduled rollout's point takes to run")
    private val timeouts = MetricsCollector.counter("mr_scheduled_rollout_claim_timeouts", "Points taken over from a server that stopped")
    private val outcomes = MetricsCollector.labelledCounter(
      "mr_scheduled_rollout_points", "Scheduled rollout points run, by outcome", "outcome")

    private val inTurn = compareBy<DbScheduledRolloutTick>({ it.fireAt }, { it.pointAt }, { it.runNo })

    /** The [rollout] is locked, and saved by the caller. One waiting on a retry has reached its last point. */
    internal fun raiseIfEnded(rollout: DbScheduledRollout, parts: ScheduledRolloutParts, now: Instant) {
      val last = parts.lastPoint ?: return
      if (rollout.status == ScheduledRolloutStatus.PAUSED && !last.isAfter(now) &&
        ScheduledRolloutParts.isAfter(last, rollout.positionAt)) {
        ScheduledRollouts.raise(rollout, ScheduledRolloutProblemCode.ENDED_WHILE_PAUSED, now)
      }
    }
  }
}
