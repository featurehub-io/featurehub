package io.featurehub.db.scheduledrollout

import io.featurehub.db.messaging.FeatureValueChangeSource
import io.featurehub.db.model.DbScheduledRollout
import io.featurehub.db.model.DbScheduledRolloutFeatureValue
import io.featurehub.db.model.DbScheduledRolloutStep
import io.featurehub.db.model.DbScheduledRolloutTarget
import io.featurehub.db.model.DbScheduledRolloutUnlock
import io.featurehub.db.model.query.QDbScheduledRolloutFeatureValue
import io.featurehub.db.model.query.QDbScheduledRolloutStep
import io.featurehub.db.model.query.QDbScheduledRolloutTarget
import io.featurehub.db.model.query.QDbScheduledRolloutUnlock
import io.featurehub.db.services.StepChange
import io.featurehub.db.services.TargetChange
import io.featurehub.mr.model.ScheduledRolloutTargetState
import java.time.Instant
import java.util.UUID

/**
 * What a scheduled rollout covers, as it was when this was made. Targets that were taken out of it are left out: they are
 * only kept for its history.
 */
internal class ScheduledRolloutParts(val rollout: DbScheduledRollout) {
  val featureValues: List<DbScheduledRolloutFeatureValue> =
    QDbScheduledRolloutFeatureValue().rollout.id.eq(rollout.id).featureValue.fetch().featureValue.feature.fetch()
      .findList().sortedBy { it.featureValue.id }
  val targets: List<DbScheduledRolloutTarget> =
    QDbScheduledRolloutTarget().rollout.id.eq(rollout.id).whenRemoved.isNull.findList()
  private val steps: Map<UUID, List<DbScheduledRolloutStep>> =
    QDbScheduledRolloutStep().target.rollout.id.eq(rollout.id).target.whenRemoved.isNull.findList()
      .groupBy({ it.target.id }, { it }).mapValues { (_, steps) -> steps.sortedBy { it.atPoint } }
  /** by feature value. One may be left for a feature value it no longer covers, until that is locked again. */
  val unlocks: Map<UUID, DbScheduledRolloutUnlock> =
    QDbScheduledRolloutUnlock().rollout.id.eq(rollout.id).findList().associateBy { it.featureValue.id }

  /** every point, in order */
  val points: List<Instant> = steps.values.flatten().map { it.atPoint }.distinct().sorted()
  val lastPoint: Instant? get() = points.lastOrNull()

  /** the points it has still to reach */
  val pointsLeft: List<Instant> get() = points.filter { isAfter(it, rollout.positionAt) }

  fun stepsOf(target: DbScheduledRolloutTarget): List<DbScheduledRolloutStep> = steps[target.id] ?: listOf()

  /** the point of the one it was copied from that a point came from */
  fun upstreamPoint(point: Instant): Instant? =
    steps.values.flatten().firstNotNullOfOrNull { step -> step.upstreamPoint.takeIf { step.atPoint == point } }

  fun targetsOf(featureValueId: UUID): List<DbScheduledRolloutTarget> =
    targets.filter { it.featureValue.id == featureValueId }

  /** the changes to a feature value after one point, up to and including another, in order */
  fun changes(featureValueId: UUID, after: Instant?, upTo: Instant): List<Pair<Instant, TargetChange>> =
    targetsOf(featureValueId).filter { it.state == ScheduledRolloutTargetState.OK }.flatMap { target ->
      stepsOf(target).filter { isAfter(it.atPoint, after) && !it.atPoint.isAfter(upTo) }
        .map { Pair(it.atPoint, TargetChange(target.id, target.targetType, target.strategyRef, StepChange.fromJson(it.changes))) }
    }.sortedBy { it.first }

  /** whether it is missing a change from a point the scheduled rollout has reached */
  fun isOutstanding(fv: DbScheduledRolloutFeatureValue): Boolean =
    rollout.positionAt?.let { changes(fv.featureValue.id, fv.positionAt, it).isNotEmpty() } ?: false

  fun outstanding(): List<DbScheduledRolloutFeatureValue> = featureValues.filter { isOutstanding(it) }

  fun isStillToUnlock(featureValueId: UUID): Boolean = unlocks[featureValueId]?.let { it.unlockedAt == null } ?: false

  /** how a change made at, or stepped back to, a point is described in history and webhooks */
  fun source(pointAt: Instant?, stepBack: Boolean) = FeatureValueChangeSource(
    rollout.id, rollout.name, stepBack, pointAt, if (pointAt == null) 0 else points.count { !it.isAfter(pointAt) }, points.size
  )

  companion object {
    /** null is before every point */
    fun isAfter(point: Instant, position: Instant?): Boolean = position == null || point.isAfter(position)
  }
}
