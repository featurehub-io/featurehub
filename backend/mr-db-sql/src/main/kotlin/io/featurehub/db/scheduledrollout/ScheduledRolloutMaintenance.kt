package io.featurehub.db.scheduledrollout

import io.featurehub.db.model.DbScheduledRollout
import io.featurehub.db.model.query.QDbScheduledRollout
import io.featurehub.db.model.query.QDbScheduledRolloutStepBack
import io.featurehub.db.services.ScheduledRollouts
import io.featurehub.metrics.MetricsCollector
import io.featurehub.mr.model.ScheduledRolloutArchiveReason
import io.featurehub.mr.model.ScheduledRolloutPauseReason
import io.featurehub.mr.model.ScheduledRolloutProblemCode
import io.featurehub.mr.model.ScheduledRolloutStatus
import jakarta.inject.Inject
import org.slf4j.LoggerFactory
import java.util.UUID

/**
 * Looks after scheduled rollouts between points: finishes what a server that stopped left undone, notices what nothing
 * else says has happened, and archives those that nobody needs. Every server does it, and it doesn't matter if two do at once.
 */
class ScheduledRolloutMaintenance @Inject constructor(
  private val organisations: ScheduledRolloutOrganisations,
  private val permissions: ScheduledRolloutPermissions,
  private val stepBacks: ScheduledRolloutStepBacks,
  private val relocker: ScheduledRolloutRelocker,
  private val notices: ScheduledRolloutNotices,
  private val converter: ScheduledRolloutConverter,
  private val clock: ScheduledRolloutClock,
  private val settings: ScheduledRolloutSettings,
) {
  /** @param organisationIds those that have enabled any */
  fun lookAfter(organisationIds: Collection<UUID>) {
    val paused = mutableMapOf<ScheduledRolloutPauseReason, Int>()
    organisationIds.forEach { organisationId ->
      each(organisationId) {
        QDbScheduledRolloutStepBack().rollout.organizationId.eq(organisationId).whenFinished.isNull.heartbeatAt.lt(clock.now().minus(settings.claimTimeout))
          .findIds<UUID>().forEach { stepBacks.endIfStopped(it, clock.now().minus(settings.claimTimeout)) }

        of(organisationId).archivedAt.isNull.status.notIn(ScheduledRolloutStatus.DRAFT, ScheduledRolloutStatus.COMPLETED,
          ScheduledRolloutStatus.CANCELLED).findList().forEach { rollout ->
          if (rollout.status == ScheduledRolloutStatus.PAUSED) rollout.pauseReason?.let { paused.merge(it, 1, Int::plus) }
          notice(rollout.id)
        }

        // anything whose own transaction committed, but whose server stopped before the rest was done. One just changed is
        // still being seen to. Locking a value again publishes it, which an organisation that isn't active has to wait for
        if (organisations.isOrganisationActive(organisationId)) {
          of(organisationId).relockBy.isNotNull.findIds<UUID>().forEach { relocker.relock(it) }
        }
        of(organisationId).noticesDue.isNotNull.findIds<UUID>().forEach { notices.update(it, clock.now()) }
      }
    }
    ScheduledRolloutPauseReason.entries.forEach { pausedGauge.labels(it.name).set((paused[it] ?: 0).toDouble()) }
  }

  private fun of(organisationId: UUID) = QDbScheduledRollout().organizationId.eq(organisationId)

  private fun each(organisationId: UUID, work: () -> Unit) {
    try {
      organisations.within(organisationId, work)
    } catch (e: Exception) {
      // the others still need looking after
      log.error("unable to look after the scheduled rollouts of organisation {}", organisationId, e)
    }
  }

  /** what comes about without anything being changed: its end passing while it is paused, or its owner going */
  private fun notice(rolloutId: UUID) = inTransaction {
    val rollout = ScheduledRollouts.lock(rolloutId) ?: return@inTransaction
    if (!ScheduledRollouts.isLive(rollout)) return@inTransaction
    val now = clock.now()
    val before = rollout.problems
    ScheduledRolloutExecutor.raiseIfEnded(rollout, ScheduledRolloutParts(rollout), now)
    if (permissions.isActive(rollout.owner, rollout.organizationId)) {
      ScheduledRollouts.clear(rollout, now, ScheduledRolloutProblemCode.OWNER_ARCHIVED)
    } else {
      ScheduledRollouts.raise(rollout, ScheduledRolloutProblemCode.OWNER_ARCHIVED, now, detail = rollout.owner.name)
    }
    if (before != rollout.problems) rollout.save()
  }

  /** An organisation that isn't active is left as it is: locking values again would publish them. */
  fun archiveOld() {
    organisations.organisationIds().forEach { organisationId ->
      each(organisationId) {
        if (organisations.isOrganisationActive(organisationId)) {
          of(organisationId).archivedAt.isNull.status.`in`(ScheduledRolloutStatus.DRAFT, ScheduledRolloutStatus.COMPLETED,
            ScheduledRolloutStatus.CANCELLED, ScheduledRolloutStatus.PAUSED).findList().filter { isOld(it) }
            .forEach { archive(it.id) }
        }
      }
    }
  }

  private fun isOld(rollout: DbScheduledRollout): Boolean =
    converter.archivesAt(rollout, ScheduledRolloutParts(rollout))?.let { !it.isAfter(clock.now()) } ?: false

  private fun archive(rolloutId: UUID) {
    inTransaction {
      val rollout = ScheduledRollouts.lock(rolloutId) ?: return@inTransaction
      if (rollout.archivedAt != null || !isOld(rollout)) return@inTransaction
      if (ScheduledRollouts.isLive(rollout)) rollout.relockBy = rollout.enabledBy
      ScheduledRollouts.archive(rollout, ScheduledRolloutArchiveReason.AUTO, clock.now())
      rollout.save()
    }
    relocker.relock(rolloutId)
    notices.update(rolloutId, clock.now())
  }

  companion object {
    private val log = LoggerFactory.getLogger(ScheduledRolloutMaintenance::class.java)
    private val pausedGauge = MetricsCollector.labelledGauge(
      "mr_scheduled_rollouts_paused", "Scheduled rollouts that are paused, by reason", "reason")
  }
}
