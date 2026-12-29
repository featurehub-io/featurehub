package io.featurehub.db.scheduledrollout

import io.featurehub.db.model.DbScheduledRollout
import io.featurehub.db.model.DbScheduledRolloutTick
import io.featurehub.db.model.query.QDbScheduledRolloutTick
import io.featurehub.db.services.ScheduledRollouts
import io.featurehub.mr.model.ScheduledRolloutTickKind
import java.time.Instant
import java.util.UUID

/** The points waiting to be run. The caller has the scheduled rollout locked. */
internal object ScheduledRolloutTicks {
  /** replaces what is waiting with the points still to come */
  fun rewrite(rollout: DbScheduledRollout, parts: ScheduledRolloutParts, now: Instant) {
    ScheduledRollouts.deleteTicksToCome(rollout)
    parts.pointsLeft.filter { it.isAfter(now) }.forEach { add(rollout, it, it, ScheduledRolloutTickKind.POINT) }
  }

  /** whether something asked for has yet to be done, or a point is part way through being applied */
  fun isRunning(rolloutId: UUID): Boolean = QDbScheduledRolloutTick().rollout.id.eq(rolloutId).doneAt.isNull
    .or().firstClaimedAt.isNotNull.tickKind.ne(ScheduledRolloutTickKind.POINT).endOr().exists()

  fun add(rollout: DbScheduledRollout, point: Instant, fireAt: Instant, kind: ScheduledRolloutTickKind) {
    val latest = QDbScheduledRolloutTick().rollout.id.eq(rollout.id).generation.eq(rollout.generation).pointAt.eq(point)
      .orderBy().runNo.desc().setMaxRows(1).findOne()
    DbScheduledRolloutTick().apply {
      this.rollout = rollout
      organizationId = rollout.organizationId
      pointAt = point
      generation = rollout.generation
      this.fireAt = fireAt
      tickKind = kind
      // 0 is the point itself, at its own time
      runNo = (latest?.runNo ?: if (kind == ScheduledRolloutTickKind.POINT) -1 else 0) + 1
    }.save()
  }
}
