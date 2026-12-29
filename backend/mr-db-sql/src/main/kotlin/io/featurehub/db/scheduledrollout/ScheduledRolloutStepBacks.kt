package io.featurehub.db.scheduledrollout

import io.featurehub.db.api.FeatureApi
import io.featurehub.db.api.PersonFeaturePermission
import io.featurehub.db.api.ScheduledRolloutApi.Refused
import io.featurehub.db.model.DbFeatureValue
import io.featurehub.db.model.DbFeatureValueVersion
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.DbScheduledRollout
import io.featurehub.db.model.DbScheduledRolloutChange
import io.featurehub.db.model.DbScheduledRolloutLog
import io.featurehub.db.model.DbScheduledRolloutStepBack
import io.featurehub.db.model.DbScheduledRolloutTarget
import io.featurehub.db.model.query.QDbFeatureValueVersion
import io.featurehub.db.model.query.QDbScheduledRollout
import io.featurehub.db.model.query.QDbScheduledRolloutChange
import io.featurehub.db.model.query.QDbScheduledRolloutLog
import io.featurehub.db.model.query.QDbScheduledRolloutStepBack
import io.featurehub.db.model.query.QDbScheduledRolloutTarget
import io.featurehub.db.model.query.QDbScheduledRolloutTick
import io.featurehub.db.services.RolloutFeatureValue
import io.featurehub.db.services.ScheduledRolloutSteps
import io.featurehub.db.services.ScheduledRollouts
import io.featurehub.db.services.SetTo
import io.featurehub.db.services.StepChange
import io.featurehub.db.services.TargetChange
import io.featurehub.mr.model.FeatureValueType
import io.featurehub.mr.model.ScheduledRolloutPauseReason
import io.featurehub.mr.model.ScheduledRolloutPosition
import io.featurehub.mr.model.ScheduledRolloutPositions
import io.featurehub.mr.model.ScheduledRolloutProblemCode
import io.featurehub.mr.model.ScheduledRolloutProducedVersion
import io.featurehub.mr.model.ScheduledRolloutRefusalCode
import io.featurehub.mr.model.ScheduledRolloutRefusalReason
import io.featurehub.mr.model.ScheduledRolloutResult
import io.featurehub.mr.model.ScheduledRolloutStatus
import io.featurehub.mr.model.ScheduledRolloutStepBack
import io.featurehub.mr.model.ScheduledRolloutStepBackFeatureValue
import io.featurehub.mr.model.ScheduledRolloutStepBackItem
import io.featurehub.mr.model.ScheduledRolloutStepBackPreview
import io.featurehub.mr.model.ScheduledRolloutTargetType
import jakarta.inject.Inject
import org.slf4j.LoggerFactory
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

/**
 * Undoes what a scheduled rollout did after a point, newest first, in the name of the person asking and straight away.
 * Only its own changes are undone, and only where nobody has changed them since, unless that is asked for.
 */
class ScheduledRolloutStepBacks @Inject constructor(
  private val permissions: ScheduledRolloutPermissions,
  private val featureValues: ScheduledRolloutFeatureValues,
  private val converter: ScheduledRolloutConverter,
  private val clock: ScheduledRolloutClock,
) {
  private val server = UUID.randomUUID().toString()

  /** a field of a target, as is asked to be overwritten */
  private data class Part(val targetId: UUID, val field: String)

  /** a field of a target, and what becomes of it */
  private class Item(
    val target: DbScheduledRolloutTarget, val field: String, val current: Any?, val set: Any?, val overwritten: Any?,
    val becomes: Any?, val result: ScheduledRolloutResult, val firstVersion: Long?
  )

  private class Plan(
    val current: RolloutFeatureValue, val items: List<Item>, val steps: List<TargetChange>, val lockedAfter: Boolean,
    val needsUnlock: Boolean, val undone: List<DbScheduledRolloutChange>, val unlockedAt: SetTo<Instant>?, val locksUndone: Boolean
  )

  fun positions(rollout: DbScheduledRollout): ScheduledRolloutPositions = ScheduledRolloutPositions().positions(
    points(rollout).filter { (at, _) -> at != rollout.positionAt || leftToUndo(rollout, at) }.map { (at, ticks) ->
      ScheduledRolloutPosition().at(at.atOffset(ZoneOffset.UTC)).versions(
        QDbScheduledRolloutLog().tick.id.`in`(ticks).fvVersion.isNotNull.findList()
          .distinctBy { Pair(it.featureValueId, it.fvVersion) }.sortedBy { it.fvVersion }
          .map { ScheduledRolloutProducedVersion().featureValueId(it.featureValueId!!).version(it.fvVersion!!) })
    })

  /**
   * The points that it stopped at, newest first and starting with where it is now, with what ran at each. Those that
   * were caught up on are left out, as no version was ever as they would have left it.
   */
  private fun points(rollout: DbScheduledRollout): List<Pair<Instant, List<UUID>>> {
    val position = rollout.positionAt ?: return listOf()
    val ran = setOf(ScheduledRolloutResult.APPLIED.name, ScheduledRolloutResult.SUPERSEDED.name)
    val applied = QDbScheduledRolloutLog().tick.rollout.id.eq(rollout.id).tick.undoneAt.isNull
      .result.`in`(ScheduledRolloutResult.APPLIED, ScheduledRolloutResult.NO_CHANGE).findList().map { it.tick!!.id }.toSet()
    return QDbScheduledRolloutTick().rollout.id.eq(rollout.id).undoneAt.isNull.doneAt.isNotNull.pointAt.le(position).findList()
      .filter { it.outcome in ran && it.id in applied }.groupBy({ it.pointAt }, { it.id }).toList().sortedByDescending { it.first }
  }

  /**
   * Whether anything it changed after [toAt] is still to be undone, though it has been stepped back to there. That is so
   * of a feature that was archived then, and has been restored since.
   */
  private fun leftToUndo(rollout: DbScheduledRollout, toAt: Instant?): Boolean {
    val covered = ScheduledRolloutParts(rollout).featureValues.map { it.featureValue }.filter { it.feature.whenArchived == null }.map { it.id }
    if (covered.isEmpty()) return false
    return QDbScheduledRolloutChange().rollout.id.eq(rollout.id).featureValue.id.`in`(covered).undoneAt.isNull
      .tick.fetch().findList().any {
        // the lock is only as it was before once it is back at the start
        if (it.phase == "STEP") ScheduledRolloutParts.isAfter(it.tick!!.pointAt, toAt) else toAt == null
      }
  }

  /** One that didn't finish can be done again, even if there turns out to be nothing left but to say that it has. */
  private fun didNotFinish(rollout: DbScheduledRollout, toAt: Instant?): Boolean =
    rollout.status == ScheduledRolloutStatus.STEP_BACK_INCOMPLETE &&
      QDbScheduledRolloutStepBack().rollout.id.eq(rollout.id).orderBy().whenStarted.desc().setMaxRows(1).findOne()
        ?.let { it.toAt == toAt } ?: false

  // ---- what it would do

  fun preview(rollout: DbScheduledRollout, toAt: Instant?, by: DbPerson): ScheduledRolloutStepBackPreview {
    check(rollout, toAt)
    val parts = ScheduledRolloutParts(rollout)
    val cancelled = rollout.cancelledAt != null
    return ScheduledRolloutStepBackPreview().version(rollout.version).featureValues(parts.featureValues.mapNotNull { covered ->
      val fv = covered.featureValue
      val plan = plan(rollout, parts, fv, toAt, cancelled) { false }
      val lockChanges = fv.isLocked != plan.lockedAfter
      if (plan.items.isEmpty() && !lockChanges) return@mapNotNull null

      val type = fv.feature.valueType
      ScheduledRolloutStepBackFeatureValue().featureValueId(fv.id).featureKey(fv.feature.key).needsUnlock(plan.needsUnlock)
        .needsUnlockToOverwrite(plan(rollout, parts, fv, toAt, cancelled) { true }.needsUnlock)
        .items(plan.items.map {
          fun shown(value: Any?) = if (it.field == StepChange.VALUE) ScheduledRolloutSteps.typed(value, type) else value
          val changed = if (it.result == ScheduledRolloutResult.UNDO_CONFLICT) lastChanged(rollout, fv, it) else null
          ScheduledRolloutStepBackItem().targetId(it.target.id).type(it.target.targetType).strategyName(it.target.strategyName)
            .field(it.field).current(shown(it.current)).set(shown(it.set))
            .to(shown(it.becomes)).result(it.result)
            .toIfOverwritten(if (it.result == ScheduledRolloutResult.UNDO_CONFLICT) shown(it.overwritten) else null)
            .changedBy(converter.person(changed?.whoUpdated)).changedAt(changed?.whenCreated?.atOffset(ZoneOffset.UTC))
        } + (if (fv.feature.whenArchived != null) listOf() else listOf(
          ScheduledRolloutStepBackItem().field("lock").current(fv.isLocked).set(fv.isLocked).to(plan.lockedAfter)
            .result(if (lockChanges) ScheduledRolloutResult.UNDONE else ScheduledRolloutResult.NO_CHANGE))))
    })
  }

  /**
   * The last version in which something other than the scheduled rollout changed [item], since it first did. A group's
   * value isn't one of the feature value's own, so none of its versions say.
   */
  private fun lastChanged(rollout: DbScheduledRollout, fv: DbFeatureValue, item: Item): DbFeatureValueVersion? {
    val since = item.firstVersion
    if (since == null || item.target.targetType == ScheduledRolloutTargetType.FG_VALUE) return null
    val type = fv.feature.valueType
    return QDbFeatureValueVersion().id.id.eq(fv.id).id.version.ge(since).orderBy().id.version.asc().findList()
      .zipWithNext().lastOrNull { (before, after) ->
        after.rolloutId != rollout.id && !same(item.field, fieldIn(before, item), fieldIn(after, item), type)
      }?.second
  }

  /** what an item was in a version, or null if its strategy wasn't there */
  private fun fieldIn(version: DbFeatureValueVersion, item: Item): Any? {
    val ref = item.target.strategyRef
    val percentage = item.field == StepChange.PERCENTAGE
    return when (item.target.targetType) {
      ScheduledRolloutTargetType.FV_DEFAULT -> version.defaultValue
      ScheduledRolloutTargetType.FV_INLINE -> version.rolloutStrategies.find { it.id == ref }
        ?.let { if (percentage) it.percentage else it.value }
      ScheduledRolloutTargetType.FV_APP_LINK -> version.sharedRolloutStrategies.find { it.strategyId.toString() == ref }
        ?.let { if (percentage) it.getpOride() else it.value }
      ScheduledRolloutTargetType.FV_PORTFOLIO_LINK -> version.sharedPortfolioRolloutStrategies.find { it.strategyId.toString() == ref }
        ?.let { if (percentage) it.getpOride() else it.value }
      else -> null
    }
  }

  private fun check(rollout: DbScheduledRollout, toAt: Instant?) {
    val status = rollout.status
    val problem = when {
      rollout.archivedAt != null -> reason(ScheduledRolloutRefusalCode.STATUS, "It is archived")
      status != ScheduledRolloutStatus.PAUSED && status != ScheduledRolloutStatus.COMPLETED &&
        status != ScheduledRolloutStatus.CANCELLED && status != ScheduledRolloutStatus.STEP_BACK_INCOMPLETE ->
        reason(ScheduledRolloutRefusalCode.STATUS, "It is ${status.name.lowercase().replace('_', ' ')}")
      toAt == rollout.positionAt && !leftToUndo(rollout, toAt) && !didNotFinish(rollout, toAt) ->
        reason(ScheduledRolloutRefusalCode.NOTHING_TO_DO,
          if (toAt == null) "There is nothing it changed left to undo" else "It is already there, with nothing left to undo")
      toAt != null && points(rollout).none { it.first == toAt } ->
        reason(ScheduledRolloutRefusalCode.INVALID, "$toAt isn't an earlier point that it can be stepped back to")
      // whoever is running it could make one more change after this had undone the others
      ScheduledRolloutTicks.isRunning(rollout.id) ->
        reason(ScheduledRolloutRefusalCode.STATUS, "A point is still being applied. Try again shortly")
      ScheduledRolloutParts(rollout).featureValues.all { it.featureValue.feature.whenArchived != null } ->
        reason(ScheduledRolloutRefusalCode.FEATURE_ARCHIVED, "Every feature it changes is archived")
      else -> null
    }
    if (problem != null) throw Refused(listOf(problem))
  }

  private fun plan(
    rollout: DbScheduledRollout, parts: ScheduledRolloutParts, fv: DbFeatureValue, toAt: Instant?, cancelled: Boolean, overwrite: (Part) -> Boolean
  ): Plan {
    val type = fv.feature.valueType
    val current = featureValues.read(fv)
    val records = QDbScheduledRolloutChange().rollout.id.eq(rollout.id).featureValue.id.eq(fv.id).undoneAt.isNull
      .tick.fetch().orderBy().changeNo.desc().findList()
    val steps = records.filter { it.phase == "STEP" && it.tick != null && ScheduledRolloutParts.isAfter(it.tick!!.pointAt, toAt) }
    val targets = QDbScheduledRolloutTarget().rollout.id.eq(rollout.id).featureValue.id.eq(fv.id).findList().associateBy { it.id }

    if (fv.feature.whenArchived != null) {
      // nothing changes an archived feature. What was done to it is still to be undone, if it is ever brought back
      return Plan(current, steps.groupBy { Pair(it.targetId, it.field) }.mapNotNull { (key, changes) ->
        val target = targets[key.first] ?: return@mapNotNull null
        val now = ScheduledRolloutSteps.currentField(current, type, target.targetType, target.strategyRef, key.second!!)?.set
        Item(target, key.second!!, now, ScheduledRolloutSteps.fromSetJson(changes.first().afterV),
          ScheduledRolloutSteps.fromSetJson(changes.last().beforeV), now, ScheduledRolloutResult.SKIPPED_FEATURE_ARCHIVED, changes.last().fvVersion)
      }, listOf(), fv.isLocked, needsUnlock = false, undone = listOf(), unlockedAt = null, locksUndone = false)
    }

    val items = steps.groupBy { Pair(it.targetId, it.field) }.mapNotNull { (key, changes) ->
      val target = targets[key.first] ?: return@mapNotNull null
      item(target, key.second!!, changes, current, type, overwrite(Part(target.id, key.second!!)))
    }
    val changing = items.filter { it.result != ScheduledRolloutResult.SKIPPED_ORPHANED && !same(it.field, it.becomes, it.current, type) }
      .map {
        TargetChange(it.target.id, it.target.targetType, it.target.strategyRef,
          if (it.field == StepChange.PERCENTAGE) StepChange(percentage = SetTo(it.becomes as Int?)) else StepChange(value = SetTo(it.becomes)))
      }

    // what it did to the lock, if anything
    val locks = records.filter { it.changeKind == "LOCK" }
    val unlockedIt = locks.any { it.phase == "UNLOCK" }
    val relockedIt = locks.firstOrNull()?.phase == "RELOCK"
    val locked = fv.isLocked
    val lockedAfter = when {
      toAt == null && unlockedIt -> true
      // one that has completed has points to do again, but one that is cancelled is still finished
      relockedIt && locked && !cancelled -> false
      else -> locked
    }
    return Plan(current, items, ScheduledRolloutSteps.merge(changing), lockedAfter,
      needsUnlock = locked && !relockedIt && changing.isNotEmpty(),
      undone = steps + (if (toAt == null) locks else if (locked && !lockedAfter) locks.filter { it.phase == "RELOCK" } else listOf()),
      unlockedAt = if (toAt == null) SetTo(null) else if (locked && !lockedAfter) SetTo(clock.now()) else null,
      locksUndone = locked != lockedAfter)
  }

  /** @param changes what it did to one field of one target, newest first */
  private fun item(
    target: DbScheduledRolloutTarget, field: String, changes: List<DbScheduledRolloutChange>, current: RolloutFeatureValue,
    type: FeatureValueType, overwrite: Boolean
  ): Item {
    val set = ScheduledRolloutSteps.fromSetJson(changes.first().afterV)
    val first = ScheduledRolloutSteps.fromSetJson(changes.last().beforeV)
    val since = changes.last().fvVersion
    val now = ScheduledRolloutSteps.currentField(current, type, target.targetType, target.strategyRef, field)
      ?: return Item(target, field, null, set, first, null, ScheduledRolloutResult.SKIPPED_ORPHANED, since)

    var value = now.set
    changes.forEach { change ->
      val before = ScheduledRolloutSteps.fromSetJson(change.beforeV)
      if (same(field, value, ScheduledRolloutSteps.fromSetJson(change.afterV), type)) {
        value = before
      } else if (!same(field, value, before, type)) {
        // someone has changed it since
        return if (overwrite) Item(target, field, now.set, set, first, first, ScheduledRolloutResult.UNDO_OVERWRITTEN, since)
          else Item(target, field, now.set, set, first, value, ScheduledRolloutResult.UNDO_CONFLICT, since)
      }
    }
    return Item(target, field, now.set, set, first, value, ScheduledRolloutResult.UNDONE, since)
  }

  private fun same(field: String, a: Any?, b: Any?, type: FeatureValueType) =
    if (field == StepChange.PERCENTAGE) a == b else ScheduledRolloutSteps.sameValue(a, b, type)

  // ---- doing it

  private class Run(
    val id: UUID, val rolloutId: UUID, val toAt: Instant?, val cancelled: Boolean, val by: DbPerson,
    val permission: PersonFeaturePermission, val featureValueIds: List<UUID>, val unlock: Set<UUID>, val overwrite: Set<Part>
  )

  fun run(rolloutId: UUID, request: ScheduledRolloutStepBack, by: DbPerson) {
    val run = retryingConflicts { inTransaction { start(rolloutId, request, by) } }
    val failures = mutableMapOf<UUID, String>()

    for (fvId in run.featureValueIds) {
      try {
        if (!retryingConflicts { inTransaction { undo(run, fvId) } }) return
      } catch (e: Exception) {
        val why = when (e) {
          is NeedsUnlock -> "It is locked"
          is FeatureApi.NoAppropriateRole -> "You don't have the permissions to change it"
          else -> if (isConflict(e)) "Someone else was changing it" else "It could not be saved"
        }
        log.warn("scheduled rollout {}: unable to step back feature value {}: {}", rolloutId, fvId, why, e)
        failures[fvId] = why
        if (!retryingConflicts { inTransaction { failed(run, fvId, why) } }) return
      }
    }

    retryingConflicts { inTransaction { finish(run, failures) } }
  }

  private class NeedsUnlock : RuntimeException("it is locked")

  private fun start(rolloutId: UUID, request: ScheduledRolloutStepBack, by: DbPerson): Run {
    val rollout = ScheduledRollouts.lock(rolloutId)!!
    if (rollout.version != request.version) {
      throw Refused(listOf(reason(ScheduledRolloutRefusalCode.VERSION, "It has changed since version ${request.version}")))
    }
    val toAt = request.toAt?.toInstant()
    check(rollout, toAt)

    val now = clock.now()
    val cancelled = rollout.cancelledAt != null
    val permission = permissions.inEnvironment(by, rollout.environment.id)
    val lacking = lacking(rollout, request, cancelled, by, permission)
    // before anything changes: one that had completed would otherwise be left half way, and stop others being enabled
    if (lacking.isNotEmpty()) throw Refused(lacking)

    val stepBack = DbScheduledRolloutStepBack().apply {
      this.rollout = rollout
      who = by
      whenStarted = now
      fromAt = rollout.positionAt
      this.toAt = toAt
      claimedBy = server
      heartbeatAt = now
      statusBefore = rollout.status
      overwriteConflicts = request.overwriteConflicts?.takeIf { it.isNotEmpty() }?.let { ScheduledRolloutSteps.setJson(it.map { part -> mapOf("targetId" to part.targetId, "field" to part.field) }) }
      save()
    }

    rollout.whoUpdated = by
    rollout.status = ScheduledRolloutStatus.STEPPING_BACK
    rollout.pauseReason = ScheduledRolloutPauseReason.STEPPED_BACK
    rollout.completedAt = null
    // it isn't finished any more, unless it was cancelled
    if (!cancelled) rollout.relockBy = null
    rollout.runRevision += 1
    ScheduledRollouts.clear(rollout, now, ScheduledRolloutProblemCode.STEP_BACK_INCOMPLETE)
    ScheduledRollouts.deleteTicksToCome(rollout)
    ScheduledRollouts.updateLive(rollout)
    rollout.save()

    return Run(stepBack.id, rolloutId, toAt, cancelled, by, permission,
      ScheduledRolloutParts(rollout).featureValues.map { it.featureValue.id }, (request.unlock ?: listOf()).toSet(),
      overwrites(request))
  }

  /**
   * What someone lacks to do it. The permissions to unlock and lock are only needed for a value that is locked, or will
   * be. One that they haven't said to unlock is left as it is, so needs neither.
   */
  private fun lacking(
    rollout: DbScheduledRollout, request: ScheduledRolloutStepBack, cancelled: Boolean, by: DbPerson, permission: PersonFeaturePermission
  ): List<ScheduledRolloutRefusalReason> {
    val parts = ScheduledRolloutParts(rollout)
    val overwrite = overwrites(request)
    var unlocks = false
    var locks = false
    parts.featureValues.map { it.featureValue }.forEach { fv ->
      val plan = plan(rollout, parts, fv, request.toAt?.toInstant(), cancelled, overwrite::contains)
      if (plan.needsUnlock && fv.id !in (request.unlock ?: listOf())) return@forEach
      if (plan.steps.isEmpty() && !plan.locksUndone) return@forEach
      if (fv.isLocked) unlocks = true
      if (plan.lockedAfter) locks = true
    }
    return permissions.lacking(by, permission, unlocks, locks)
  }

  private fun overwrites(request: ScheduledRolloutStepBack): Set<Part> =
    (request.overwriteConflicts ?: listOf()).map { Part(it.targetId, it.field) }.toSet()

  /** the step back, locked, if it is still this server's to do */
  private fun mine(run: Run, now: Instant): DbScheduledRolloutStepBack? =
    QDbScheduledRolloutStepBack().id.eq(run.id).claimedBy.eq(server).whenFinished.isNull.forUpdate().findOne()?.also {
      it.heartbeatAt = now
      it.save()
    }

  private fun undo(run: Run, fvId: UUID): Boolean {
    val now = clock.now()
    val groups = QDbScheduledRolloutTarget().rollout.id.eq(run.rolloutId).featureValue.id.eq(fvId)
      .targetType.eq(ScheduledRolloutTargetType.FG_VALUE).findList().map { UUID.fromString(it.strategyRef) }.distinct()
    val fv = featureValues.lock(fvId, groups) ?: return true
    val rollout = ScheduledRollouts.lock(run.rolloutId) ?: return false
    if (rollout.status != ScheduledRolloutStatus.STEPPING_BACK) return false
    val stepBack = mine(run, now) ?: return false

    val parts = ScheduledRolloutParts(rollout)
    val covered = parts.featureValues.find { it.featureValue.id == fvId } ?: return true
    val plan = plan(rollout, parts, fv, run.toAt, run.cancelled, run.overwrite::contains)
    if (plan.needsUnlock && fvId !in run.unlock) throw NeedsUnlock()
    if (fv.feature.whenArchived != null) {
      write(stepBack, fvId, ScheduledRolloutResult.SKIPPED_FEATURE_ARCHIVED, "The feature is archived", null, now)
      return true
    }

    val applied = ScheduledRolloutSteps.apply(plan.current, fv.feature.valueType, plan.steps)
    if (plan.locksUndone || applied.changes.isNotEmpty()) {
      val staysLocked = fv.isLocked && plan.lockedAfter
      applied.featureValue.locked(plan.lockedAfter)
      featureValues.save(fv, applied, run.permission, parts.source(run.toAt, true), throughLock = staysLocked)
      if (plan.locksUndone) write(stepBack, fvId, ScheduledRolloutResult.UNDONE, if (plan.lockedAfter) "lock: locked" else "lock: unlocked", fv.version, now)
    }
    plan.items.forEach { write(stepBack, fvId, it.result, describe(it), if (applied.changes.isEmpty()) null else fv.version, now) }

    plan.undone.forEach {
      it.undoneAt = now
      it.undoneBy = run.by
      it.save()
    }
    plan.unlockedAt?.let { unlockedAt ->
      parts.unlocks[fvId]?.apply { this.unlockedAt = unlockedAt.set }?.save()
    }
    covered.positionAt = lastApplied(rollout.id, fvId, run.toAt)
    covered.save()
    return true
  }

  private fun describe(item: Item): String =
    listOfNotNull(item.target.strategyName ?: "default", item.field).joinToString(" ")

  /** the last point applied to a feature value, up to one it is being stepped back to */
  private fun lastApplied(rolloutId: UUID, fvId: UUID, toAt: Instant?): Instant? {
    if (toAt == null) return null
    return QDbScheduledRolloutLog().tick.rollout.id.eq(rolloutId).tick.undoneAt.isNull.tick.pointAt.le(toAt)
      .featureValueId.eq(fvId)
      .result.`in`(ScheduledRolloutResult.APPLIED, ScheduledRolloutResult.NO_CHANGE, ScheduledRolloutResult.SKIPPED_ORPHANED)
      .tick.fetch().findList().maxOfOrNull { it.tick!!.pointAt }
  }

  private fun failed(run: Run, fvId: UUID, why: String): Boolean {
    val rollout = ScheduledRollouts.lock(run.rolloutId) ?: return false
    if (rollout.status != ScheduledRolloutStatus.STEPPING_BACK) return false
    val now = clock.now()
    write(mine(run, now) ?: return false, fvId, ScheduledRolloutResult.FAILED, why, null, now)
    return true
  }

  private fun finish(run: Run, failures: Map<UUID, String>) {
    val rollout = ScheduledRollouts.lock(run.rolloutId) ?: return
    if (rollout.status != ScheduledRolloutStatus.STEPPING_BACK) return
    val now = clock.now()
    val stepBack = mine(run, now) ?: return

    if (failures.isNotEmpty()) {
      val keys = ScheduledRolloutParts(rollout).featureValues.associate { Pair(it.featureValue.id, it.featureValue.feature.key) }
      incomplete(rollout, stepBack, failures.map { (fvId, why) -> "${keys[fvId]}: $why" }.joinToString("; "), now)
      return
    }

    stepBack.whenFinished = now
    stepBack.outcome = "COMPLETE"
    stepBack.save()

    QDbScheduledRolloutTick().rollout.id.eq(rollout.id).undoneAt.isNull.doneAt.isNotNull
      .let { if (run.toAt == null) it else it.pointAt.gt(run.toAt) }.asUpdate().set("undoneAt", now).update()
    rollout.positionAt = run.toAt
    rollout.generation += 1
    rollout.runRevision += 1
    if (run.cancelled) {
      rollout.status = ScheduledRolloutStatus.CANCELLED
    } else {
      rollout.status = ScheduledRolloutStatus.PAUSED
      rollout.pausedAt = now
    }

    val parts = ScheduledRolloutParts(rollout)
    val outstanding = parts.outstanding().map { it.featureValue.id }
    ScheduledRollouts.clear(rollout, now) {
      it.code == ScheduledRolloutProblemCode.MISSED_TICKS || it.code == ScheduledRolloutProblemCode.ENDED_WHILE_PAUSED ||
        ((it.code == ScheduledRolloutProblemCode.TARGET_LOCKED || it.code == ScheduledRolloutProblemCode.CHANGE_FAILED) &&
          it.featureValueId !in outstanding)
    }
    rollout.save()
    log.info("scheduled rollout {}: stepped back from {} to {} by {}", rollout.id, stepBack.fromAt, run.toAt, run.by.id)
  }

  private fun end(stepBack: DbScheduledRolloutStepBack, now: Instant) {
    stepBack.whenFinished = now
    stepBack.outcome = INCOMPLETE
    stepBack.save()
  }

  private fun incomplete(rollout: DbScheduledRollout, stepBack: DbScheduledRolloutStepBack, detail: String, now: Instant) {
    end(stepBack, now)
    rollout.status = ScheduledRolloutStatus.STEP_BACK_INCOMPLETE
    rollout.runRevision += 1
    ScheduledRollouts.raise(rollout, ScheduledRolloutProblemCode.STEP_BACK_INCOMPLETE, now, detail = detail)
    rollout.save()
  }

  /**
   * Ends a step back whose server stopped. It isn't finished for them, as it is done with the permissions of whoever
   * asked: someone has to ask again.
   */
  fun endIfStopped(stepBackId: UUID, notHeardFromSince: Instant) = inTransaction {
    val rolloutId = QDbScheduledRolloutStepBack().id.eq(stepBackId).findOne()?.rollout?.id ?: return@inTransaction
    val rollout = ScheduledRollouts.lock(rolloutId) ?: return@inTransaction
    val stepBack = QDbScheduledRolloutStepBack().id.eq(stepBackId).whenFinished.isNull.heartbeatAt.lt(notHeardFromSince)
      .forUpdate().findOne() ?: return@inTransaction
    if (rollout.status == ScheduledRolloutStatus.STEPPING_BACK && rollout.archivedAt == null) {
      incomplete(rollout, stepBack, "The server doing it stopped", clock.now())
    } else {
      // something else ended the scheduled rollout while it was being done, such as its environment being archived
      end(stepBack, clock.now())
    }
  }

  private fun write(
    stepBack: DbScheduledRolloutStepBack, fvId: UUID, result: ScheduledRolloutResult, message: String, fvVersion: Long?, now: Instant
  ) {
    DbScheduledRolloutLog().apply {
      this.stepBack = stepBack
      featureValueId = fvId
      this.result = result
      this.message = message.take(500)
      this.fvVersion = fvVersion
      whenLogged = now
    }.save()
  }

  companion object {
    private val log = LoggerFactory.getLogger(ScheduledRolloutStepBacks::class.java)

    /** the outcome of one that ended without undoing everything */
    internal const val INCOMPLETE = "INCOMPLETE"
  }
}
