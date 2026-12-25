package io.featurehub.db.scheduledrollout

import io.featurehub.db.api.FeatureApi
import io.featurehub.db.model.DbScheduledRollout
import io.featurehub.db.model.query.QDbScheduledRollout
import io.featurehub.db.model.query.QDbScheduledRolloutFeatureValue
import io.featurehub.db.model.query.QDbScheduledRolloutUnlock
import io.featurehub.db.services.ScheduledRollouts
import io.featurehub.db.services.StepsApplied
import io.featurehub.mr.model.ScheduledRolloutProblemCode
import io.featurehub.mr.model.ScheduledRolloutStatus
import jakarta.inject.Inject
import org.slf4j.LoggerFactory
import java.util.UUID

/**
 * Locks feature values again once a scheduled rollout that unlocked them has ended, or no longer covers them. What ended
 * it has already happened, and stands whether or not this works: a feature value that can't be locked is a problem of
 * its own. The scheduled rollout says who it is to be done as until it has been, so it isn't lost if this server stops.
 */
class ScheduledRolloutRelocker @Inject constructor(
  private val permissions: ScheduledRolloutPermissions,
  private val featureValues: ScheduledRolloutFeatureValues,
  private val clock: ScheduledRolloutClock,
) {
  fun relock(rolloutId: UUID) {
    try {
      relockAll(rolloutId)
    } catch (e: Exception) {
      log.error("scheduled rollout {}: unable to lock its feature values again, it will be tried again", rolloutId, e)
    }
  }

  private fun relockAll(rolloutId: UUID) {
    val rollout = QDbScheduledRollout().id.eq(rolloutId).relockBy.isNotNull.findOne() ?: return
    toLock(rollout).forEach { fvId ->
      try {
        retryingConflicts { relock(rolloutId, fvId) }
      } catch (e: Exception) {
        val why = if (e is FeatureApi.NoAppropriateRole) "The LOCK permission is needed" else "It could not be saved"
        log.warn("scheduled rollout {}: unable to lock feature value {} again: {}", rolloutId, fvId, why, e)
        inTransaction {
          ScheduledRollouts.lock(rolloutId)?.let {
            ScheduledRollouts.raise(it, ScheduledRolloutProblemCode.RELOCK_FAILED, clock.now(), fvId, detail = why)
            it.save()
          }
        }
      }
    }

    // whatever is left failed, and has a problem saying so. This gives it no version: nothing about it has changed
    QDbScheduledRollout().id.eq(rolloutId).relockBy.id.eq(rollout.relockBy!!.id).asUpdate().setNull("relockBy").update()
  }

  private fun toLock(rollout: DbScheduledRollout): List<UUID> {
    val unlocked = QDbScheduledRolloutUnlock().rollout.id.eq(rollout.id).unlockedAt.isNotNull.relockAtEnd.isTrue.findList()
      .map { it.featureValue.id }.sorted()
    return if (hasEnded(rollout)) unlocked else unlocked.filterNot { covers(rollout.id, it) }
  }

  private fun hasEnded(rollout: DbScheduledRollout) = rollout.archivedAt != null ||
    rollout.status == ScheduledRolloutStatus.COMPLETED || rollout.status == ScheduledRolloutStatus.CANCELLED

  private fun covers(rolloutId: UUID, featureValueId: UUID) =
    QDbScheduledRolloutFeatureValue().rollout.id.eq(rolloutId).featureValue.id.eq(featureValueId).exists()

  private fun relock(rolloutId: UUID, featureValueId: UUID) = inTransaction {
    val fv = featureValues.lock(featureValueId, listOf()) ?: return@inTransaction
    val rollout = ScheduledRollouts.lock(rolloutId) ?: return@inTransaction
    val by = rollout.relockBy ?: return@inTransaction
    // it may have been resumed, or cover this again, since
    if (!hasEnded(rollout) && covers(rolloutId, featureValueId)) return@inTransaction
    val unlock = QDbScheduledRolloutUnlock().rollout.id.eq(rolloutId).featureValue.id.eq(featureValueId).findOne()
    if (unlock?.unlockedAt == null) return@inTransaction

    val now = clock.now()
    if (!fv.isLocked && fv.feature.whenArchived == null) {
      val current = featureValues.read(fv)
      val parts = ScheduledRolloutParts(rollout)
      featureValues.save(fv, StepsApplied(current.featureValue.locked(true), current.groupValues, listOf(), setOf()),
        permissions.inEnvironment(by, fv.environment.id), parts.source(rollout.positionAt, false))
      featureValues.recordLock(rollout, fv, null, now, true)
    }

    if (covers(rolloutId, featureValueId)) {
      unlock.unlockedAt = null
      unlock.save()
    } else {
      unlock.delete()
    }
    ScheduledRollouts.clear(rollout, now) {
      it.code == ScheduledRolloutProblemCode.RELOCK_FAILED && it.featureValueId == featureValueId
    }
    rollout.save()
  }

  companion object {
    private val log = LoggerFactory.getLogger(ScheduledRolloutRelocker::class.java)
  }
}
