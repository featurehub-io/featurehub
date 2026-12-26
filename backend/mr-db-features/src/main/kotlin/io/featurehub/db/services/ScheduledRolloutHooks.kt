package io.featurehub.db.services

import io.ebean.DB
import io.featurehub.db.model.DbApplicationFeature
import io.featurehub.db.model.DbEnvironment
import io.featurehub.db.model.DbFeatureValue
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.DbScheduledRollout
import io.featurehub.db.model.DbScheduledRolloutTarget
import io.featurehub.db.model.query.QDbFeatureGroupFeature
import io.featurehub.db.model.query.QDbScheduledRollout
import io.featurehub.db.model.query.QDbScheduledRolloutFeatureValue
import io.featurehub.db.model.query.QDbScheduledRolloutTarget
import io.featurehub.db.model.query.QDbScheduledRolloutUnlock
import io.featurehub.mr.model.ScheduledRolloutArchiveReason
import io.featurehub.mr.model.ScheduledRolloutPauseReason
import io.featurehub.mr.model.ScheduledRolloutProblemCode
import io.featurehub.mr.model.ScheduledRolloutStatus
import io.featurehub.mr.model.ScheduledRolloutTargetState
import io.featurehub.mr.model.ScheduledRolloutTargetType
import java.time.Instant
import java.util.UUID

/**
 * Keeps scheduled rollouts right when something they depend on changes. Each is called in the transaction that makes the
 * change, after it is made. The change is never refused: what it takes away is taken out of the scheduled rollout, and
 * the people looking after it are told.
 */
object ScheduledRolloutHooks {
  /**
   * @param madeBy the scheduled rollout that is saving it, if one is: it has itself locked, and looks after its own
   * targets
   */
  fun featureValueSaved(fv: DbFeatureValue, madeBy: UUID? = null) {
    QDbScheduledRolloutFeatureValue().select(QDbScheduledRolloutFeatureValue.Alias.rollout.id)
      .featureValue.id.eq(fv.id).live.isTrue.findList()
      .map { it.rollout.id }.filter { it != madeBy }.sorted().forEach { id ->
        val targets = targetsOf(id).filter { it.featureValue.id == fv.id && !isThere(it, fv) }
        if (targets.isNotEmpty()) orphan(id, targets.map { it.id }.toSet(), fv.whoUpdated)
      }

    if (fv.isLocked) lockedAgain(fv, madeBy)
  }

  /** a scheduled rollout that has ended, and couldn't lock the feature value again, has nothing left to say about it */
  private fun lockedAgain(fv: DbFeatureValue, madeBy: UUID?) {
    QDbScheduledRolloutUnlock().select(QDbScheduledRolloutUnlock.Alias.rollout.id)
      .featureValue.id.eq(fv.id).unlockedAt.isNotNull.relockAtEnd.isTrue
      .rollout.problems.contains(ScheduledRolloutProblemCode.RELOCK_FAILED.name)
      .findList().map { it.rollout.id }.filter { it != madeBy }.sorted().forEach { id ->
        val rollout = ScheduledRollouts.lock(id) ?: return@forEach
        ScheduledRollouts.clear(rollout, Instant.now()) {
          it.code == ScheduledRolloutProblemCode.RELOCK_FAILED && it.featureValueId == fv.id
        }
        rollout.save()
        QDbScheduledRolloutUnlock().rollout.id.eq(id).featureValue.id.eq(fv.id).findOne()?.let {
          it.unlockedAt = null
          it.save()
        }
      }
  }

  /** a feature group was changed or deleted */
  fun featureGroupChanged(groupId: UUID, by: DbPerson?) = DB.getDefault().execute {
    QDbScheduledRolloutTarget().targetType.eq(ScheduledRolloutTargetType.FG_VALUE).strategyRef.eq(groupId.toString())
      .state.eq(ScheduledRolloutTargetState.OK).whenRemoved.isNull.findList()
      .filter { ScheduledRollouts.isLive(it.rollout) && !isThere(it, it.featureValue) }
      .groupBy { it.rollout.id }.toSortedMap().forEach { (id, targets) ->
        orphan(id, targets.map { it.id }.toSet(), by)
      }
  }

  private fun targetsOf(rolloutId: UUID): List<DbScheduledRolloutTarget> =
    QDbScheduledRolloutTarget().rollout.id.eq(rolloutId).state.eq(ScheduledRolloutTargetState.OK).whenRemoved.isNull
      .findList()

  /** whether what a target changes is still on the feature value */
  fun isThere(target: DbScheduledRolloutTarget, fv: DbFeatureValue): Boolean =
    isThere(target.targetType, target.strategyRef, fv)

  fun isThere(type: ScheduledRolloutTargetType, ref: String?, fv: DbFeatureValue): Boolean = when (type) {
    ScheduledRolloutTargetType.FV_DEFAULT -> true
    ScheduledRolloutTargetType.FV_INLINE -> ref != null && fv.rolloutStrategies.any { it.id == ref }
    ScheduledRolloutTargetType.FV_APP_LINK -> fv.sharedRolloutStrategies.any { it.rolloutStrategy.id.toString() == ref }
    ScheduledRolloutTargetType.FV_PORTFOLIO_LINK ->
      fv.sharedPortfolioRolloutStrategies.any { it.rolloutStrategy.id.toString() == ref }
    ScheduledRolloutTargetType.FG_VALUE -> asId(ref)?.let { groupId ->
      QDbFeatureGroupFeature().key.group.eq(groupId).key.feature.eq(fv.feature.id)
        .group.environment.id.eq(fv.environment.id).group.whenArchived.isNull.exists()
    } ?: false
  }

  private fun asId(ref: String?): UUID? = try {
    ref?.let { UUID.fromString(it) }
  } catch (e: IllegalArgumentException) {
    null
  }

  private fun orphan(rolloutId: UUID, targetIds: Set<UUID>, by: DbPerson?) {
    val rollout = ScheduledRollouts.lock(rolloutId) ?: return
    val now = Instant.now()
    if (!ScheduledRollouts.isLive(rollout)) return
    orphan(rollout, targetsOf(rolloutId).filter { it.id in targetIds }, by, now)
    rollout.save()
  }

  /** marks targets as gone. The [rollout] is locked, and the caller saves it. */
  fun orphan(rollout: DbScheduledRollout, targets: List<DbScheduledRolloutTarget>, by: DbPerson?, now: Instant) {
    targets.forEach { target ->
      target.state = ScheduledRolloutTargetState.ORPHANED
      target.save()
      ScheduledRollouts.raise(rollout, ScheduledRolloutProblemCode.TARGET_ORPHANED, now, target.featureValue.id,
        target.id, target.strategyName)
    }

    // nothing is left for it to do. One being stepped back is left to finish that
    if (targets.isNotEmpty() && rollout.status != ScheduledRolloutStatus.STEPPING_BACK && targetsOf(rollout.id).isEmpty()) {
      ScheduledRollouts.cancel(rollout, by, now)
      rollout.save()
    }
  }

  fun featureArchived(feature: DbApplicationFeature) {
    QDbScheduledRolloutFeatureValue().featureValue.feature.id.eq(feature.id).live.isTrue.findList()
      .map { Pair(it.rollout.id, it.featureValue.id) }.sortedBy { it.first }.forEach { (id, fvId) ->
        val rollout = ScheduledRollouts.lock(id) ?: return@forEach
        val now = Instant.now()
        ScheduledRollouts.pause(rollout, ScheduledRolloutPauseReason.FEATURE_ARCHIVED, now)
        ScheduledRollouts.raise(rollout, ScheduledRolloutProblemCode.FEATURE_ARCHIVED, now, fvId, detail = feature.name)
        rollout.save()
      }
  }

  /** Its values aren't served any more, so none are locked again. */
  fun environmentArchived(environment: DbEnvironment) {
    val reason = if (environment.parentApplication.whenArchived != null)
      ScheduledRolloutArchiveReason.APPLICATION_ARCHIVED else ScheduledRolloutArchiveReason.ENVIRONMENT_ARCHIVED

    ids(QDbScheduledRollout().environment.id.eq(environment.id).archivedAt.isNull).forEach { id ->
      val rollout = ScheduledRollouts.lock(id) ?: return@forEach
      val now = Instant.now()
      if (ScheduledRollouts.isLive(rollout)) ScheduledRollouts.cancel(rollout, null, now)
      ScheduledRollouts.archive(rollout, reason, now)
      rollout.save()
    }
  }

  /**
   * An organisation has stopped being active. Nobody is left to lock anything again for, or to tell. Its scheduled
   * rollouts stay cancelled if it is ever active again.
   */
  fun organisationArchived(organisationId: UUID) {
    ids(QDbScheduledRollout().organizationId.eq(organisationId).archivedAt.isNull
      .status.notIn(ScheduledRolloutStatus.DRAFT, ScheduledRolloutStatus.COMPLETED, ScheduledRolloutStatus.CANCELLED)).forEach { id ->
      val rollout = ScheduledRollouts.lock(id) ?: return@forEach
      if (!ScheduledRollouts.isLive(rollout)) return@forEach
      ScheduledRollouts.cancel(rollout, null, Instant.now())
      rollout.save()
    }
  }

  /**
   * The changes are made in the enabler's name, so they stop without them. An owner only looks after it: it carries on,
   * and someone is asked to take it over.
   */
  fun personArchived(person: DbPerson) {
    ids(QDbScheduledRollout().archivedAt.isNull.or().owner.id.eq(person.id).enabledBy.id.eq(person.id).endOr()).forEach { id ->
      val rollout = ScheduledRollouts.lock(id) ?: return@forEach
      if (!ScheduledRollouts.isLive(rollout)) return@forEach
      val now = Instant.now()
      if (rollout.owner.id == person.id) {
        ScheduledRollouts.raise(rollout, ScheduledRolloutProblemCode.OWNER_ARCHIVED, now, detail = person.name)
      }
      if (rollout.enabledBy?.id == person.id) {
        ScheduledRollouts.pause(rollout, ScheduledRolloutPauseReason.ENABLER_ARCHIVED, now)
        ScheduledRollouts.raise(rollout, ScheduledRolloutProblemCode.ENABLER_ARCHIVED, now, detail = person.name)
      }
      rollout.save()
    }
  }

  private fun ids(query: QDbScheduledRollout): List<UUID> = query.findIds<UUID>().sorted()
}
