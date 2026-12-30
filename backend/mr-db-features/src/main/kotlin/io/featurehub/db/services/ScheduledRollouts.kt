package io.featurehub.db.services

import com.fasterxml.jackson.databind.node.JsonNodeFactory
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.DbScheduledRollout
import io.featurehub.db.model.query.QDbScheduledRollout
import io.featurehub.db.model.query.QDbScheduledRolloutFeatureValue
import io.featurehub.db.model.query.QDbScheduledRolloutTick
import io.featurehub.mr.model.ScheduledRolloutArchiveReason
import io.featurehub.mr.model.ScheduledRolloutPauseReason
import io.featurehub.mr.model.ScheduledRolloutProblemCode
import io.featurehub.mr.model.ScheduledRolloutStatus
import org.slf4j.LoggerFactory
import java.time.Instant
import java.util.UUID

/** Something about a scheduled rollout that needs attention, since [since] */
data class RolloutProblem(
  val code: ScheduledRolloutProblemCode, val featureValueId: UUID?, val targetId: UUID?, val since: Instant,
  val detail: String?
)

/**
 * What can happen to a scheduled rollout from anywhere: someone using it, a run of it, or a change to something it
 * depends on. The caller has a transaction open, has locked the scheduled rollout with [lock], and saves it afterwards.
 *
 * Everything that locks more than one of these takes them in this order: feature groups, feature values, the scheduled
 * rollout.
 */
object ScheduledRollouts {
  private val log = LoggerFactory.getLogger(ScheduledRollouts::class.java)

  /** a problem that is still there after its scheduled rollout has ended */
  private val lasting = setOf(ScheduledRolloutProblemCode.RELOCK_FAILED)

  /** live and running: a run can apply something */
  val started = setOf(ScheduledRolloutStatus.SCHEDULED, ScheduledRolloutStatus.RUNNING)

  /** It has to be read by this first in the transaction, so that what is locked is what is used. */
  fun lock(id: UUID): DbScheduledRollout? = QDbScheduledRollout().id.eq(id).forUpdate().findOne()

  /** A cancelled one that is stepped back stays cancelled, while a completed one has points to do again. */
  fun isLive(rollout: DbScheduledRollout): Boolean = rollout.archivedAt == null && when (rollout.status) {
    ScheduledRolloutStatus.DRAFT, ScheduledRolloutStatus.COMPLETED, ScheduledRolloutStatus.CANCELLED -> false
    ScheduledRolloutStatus.STEPPING_BACK, ScheduledRolloutStatus.STEP_BACK_INCOMPLETE -> rollout.cancelledAt == null
    else -> true
  }

  /** Whether someone has to look after it: a draft or a live one, as nothing more will happen to the others. */
  fun needsOwner(rollout: DbScheduledRollout): Boolean =
    isLive(rollout) || (rollout.archivedAt == null && rollout.status == ScheduledRolloutStatus.DRAFT)

  /** keeps the feature values it covers in step with whether it is live, which is what stops two overlapping */
  fun updateLive(rollout: DbScheduledRollout) {
    val live = isLive(rollout)
    QDbScheduledRolloutFeatureValue().rollout.id.eq(rollout.id).live.eq(!live).findList().forEach {
      it.isLive = live
      it.save()
    }
  }

  // ---- problems

  fun problems(rollout: DbScheduledRollout): List<RolloutProblem> {
    val json = rollout.problems ?: return listOf()
    return ScheduledRolloutSteps.mapper.readTree(json).mapNotNull { node ->
      try {
        RolloutProblem(
          ScheduledRolloutProblemCode.valueOf(node.get("code").asText()),
          node.get("fvId")?.let { UUID.fromString(it.asText()) },
          node.get("targetId")?.let { UUID.fromString(it.asText()) },
          Instant.ofEpochMilli(node.get("since").asLong()),
          node.get("detail")?.asText()
        )
      } catch (e: IllegalArgumentException) {
        log.warn("scheduled rollout {}: unknown problem {}", rollout.id, node)
        null
      }
    }
  }

  private fun setProblems(rollout: DbScheduledRollout, problems: List<RolloutProblem>, now: Instant) {
    val nodes = JsonNodeFactory.instance.arrayNode()
    problems.forEach { problem ->
      nodes.addObject().apply {
        put("code", problem.code.name)
        problem.featureValueId?.let { put("fvId", it.toString()) }
        problem.targetId?.let { put("targetId", it.toString()) }
        put("since", problem.since.toEpochMilli())
        problem.detail?.let { put("detail", it.take(500)) }
      }
    }
    rollout.problems = if (problems.isEmpty()) null else nodes.toString()
    rollout.noticesDue = now
  }

  /** one already there stays as it is, so that it is only told about once */
  fun raise(
    rollout: DbScheduledRollout, code: ScheduledRolloutProblemCode, now: Instant, featureValueId: UUID? = null,
    targetId: UUID? = null, detail: String? = null
  ) {
    val problems = problems(rollout)
    if (problems.any { it.code == code && it.featureValueId == featureValueId && it.targetId == targetId }) return
    log.info("scheduled rollout {}: {} {} {}", rollout.id, code, featureValueId ?: "", detail ?: "")
    setProblems(rollout, problems + RolloutProblem(code, featureValueId, targetId, now, detail), now)
  }

  fun clear(rollout: DbScheduledRollout, now: Instant, which: (RolloutProblem) -> Boolean) {
    val problems = problems(rollout)
    val left = problems.filterNot(which)
    if (left.size != problems.size) setProblems(rollout, left, now)
  }

  fun clear(rollout: DbScheduledRollout, now: Instant, vararg codes: ScheduledRolloutProblemCode) =
    clear(rollout, now) { it.code in codes }

  // ---- what it is doing

  /** Stops it if it could run. One already paused keeps the reason it has. */
  fun pause(rollout: DbScheduledRollout, reason: ScheduledRolloutPauseReason, now: Instant): Boolean {
    if (rollout.status !in started) return false
    rollout.status = ScheduledRolloutStatus.PAUSED
    rollout.pauseReason = reason
    rollout.pausedAt = now
    rollout.runRevision += 1
    log.info("scheduled rollout {}: paused, {}", rollout.id, reason)
    return true
  }

  /**
   * Deletes the runs that haven't started. One that has is left for whoever is running it, which finds that what it is
   * running has changed, and stops.
   */
  fun deleteTicksToCome(rollout: DbScheduledRollout) {
    QDbScheduledRolloutTick().rollout.id.eq(rollout.id).doneAt.isNull.firstClaimedAt.isNull.delete()
  }

  /** @param by whose name to lock its feature values again in, where that was chosen */
  fun cancel(rollout: DbScheduledRollout, by: DbPerson?, now: Instant) {
    rollout.status = ScheduledRolloutStatus.CANCELLED
    rollout.cancelledAt = now
    // one that was stepped back mustn't catch up on what was undone when it is resumed
    if (rollout.pauseReason != ScheduledRolloutPauseReason.STEPPED_BACK) rollout.pauseReason = null
    rollout.pausedAt = null
    rollout.runRevision += 1
    rollout.relockBy = by
    clear(rollout, now) { it.code !in lasting }
    deleteTicksToCome(rollout)
    updateLive(rollout)
    log.info("scheduled rollout {}: cancelled by {}", rollout.id, by?.id)
  }

  /** Its feature values are locked again in its enabler's name, where that was chosen. */
  fun complete(rollout: DbScheduledRollout, now: Instant) {
    rollout.status = ScheduledRolloutStatus.COMPLETED
    rollout.completedAt = now
    rollout.relockBy = rollout.enabledBy
    rollout.pauseReason = null
    rollout.pausedAt = null
    rollout.runRevision += 1
    clear(rollout, now) { it.code !in lasting }
    deleteTicksToCome(rollout)
    updateLive(rollout)
    log.info("scheduled rollout {}: completed", rollout.id)
  }

  fun archive(rollout: DbScheduledRollout, reason: ScheduledRolloutArchiveReason, now: Instant) {
    rollout.statusWhenArchived = rollout.status
    rollout.archivedAt = now
    rollout.archiveReason = reason
    rollout.runRevision += 1
    rollout.noticesDue = now
    deleteTicksToCome(rollout)
    updateLive(rollout)
    log.info("scheduled rollout {}: archived, {}", rollout.id, reason)
  }
}
