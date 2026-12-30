package io.featurehub.db.scheduledrollout

import io.featurehub.db.model.DbEnvironment
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.DbScheduledRollout
import io.featurehub.db.services.Conversions
import io.featurehub.db.services.RolloutProblem
import io.featurehub.db.services.ScheduledRolloutSteps
import io.featurehub.db.services.ScheduledRollouts
import io.featurehub.db.services.StepChange
import io.featurehub.mr.model.AnemicPerson
import io.featurehub.mr.model.OptionalAnemicPerson
import io.featurehub.mr.model.ScheduledRollout
import io.featurehub.mr.model.ScheduledRolloutFeatureValue
import io.featurehub.mr.model.ScheduledRolloutLink
import io.featurehub.mr.model.ScheduledRolloutLinked
import io.featurehub.mr.model.ScheduledRolloutPercentageChange
import io.featurehub.mr.model.ScheduledRolloutPauseReason
import io.featurehub.mr.model.ScheduledRolloutProblem
import io.featurehub.mr.model.ScheduledRolloutProblemCode
import io.featurehub.mr.model.ScheduledRolloutStatus
import io.featurehub.mr.model.ScheduledRolloutStep
import io.featurehub.mr.model.ScheduledRolloutTarget
import io.featurehub.mr.model.ScheduledRolloutValueChange
import io.featurehub.db.model.DbScheduledRolloutTarget
import jakarta.inject.Inject
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID

/** Describes a scheduled rollout to someone who can see it */
class ScheduledRolloutConverter @Inject constructor(
  private val conversions: Conversions,
  private val permissions: ScheduledRolloutPermissions,
  private val settings: ScheduledRolloutSettings,
  private val clock: ScheduledRolloutClock,
) {
  fun utc(at: Instant?): OffsetDateTime? = at?.atOffset(ZoneOffset.UTC)

  fun person(person: DbPerson?): OptionalAnemicPerson? = person?.let {
    OptionalAnemicPerson().id(it.id).name(it.name ?: "none").email(it.email).type(it.personType)
  }

  fun anemic(person: DbPerson): AnemicPerson =
    AnemicPerson().id(person.id).name(person.name ?: "none").email(person.email).type(person.personType)

  fun toApi(rollout: DbScheduledRollout, by: UUID): ScheduledRollout = toApi(listOf(rollout), by).first()

  /** asks once whether [by] can see each of the environments that the originals of these are in */
  fun toApi(rollouts: List<DbScheduledRollout>, by: UUID): List<ScheduledRollout> {
    val seen = mutableMapOf<UUID, Boolean>()
    val administered = mutableMapOf<UUID, Boolean>()
    val active = mutableMapOf<UUID, Boolean>()
    return rollouts.map { rollout ->
      val application = rollout.environment.parentApplication.id
      toApi(rollout, by, administered.getOrPut(application) { permissions.isAdmin(application, by) },
        !ScheduledRollouts.needsOwner(rollout) ||
          active.getOrPut(rollout.owner.id) { permissions.isActive(rollout.owner, rollout.organizationId) }
      ) { environment -> seen.getOrPut(environment.id) { permissions.canView(environment, by) } }
    }
  }

  /**
   * What needs attention. Only one that is live is told when its owner goes, but anyone who can see a draft can take it
   * from an owner who has gone too. It is said of no other, even if it was told while it was live.
   */
  private fun problems(rollout: DbScheduledRollout, ownerIsActive: Boolean): List<RolloutProblem> {
    val problems = ScheduledRollouts.problems(rollout)
    if (!ScheduledRollouts.needsOwner(rollout)) return problems.filter { it.code != ScheduledRolloutProblemCode.OWNER_ARCHIVED }
    return if (ownerIsActive || problems.any { it.code == ScheduledRolloutProblemCode.OWNER_ARCHIVED })
      problems
    else problems + RolloutProblem(ScheduledRolloutProblemCode.OWNER_ARCHIVED, null, null,
      instant(rollout.owner.whenArchived ?: rollout.whenUpdated), rollout.owner.name)
  }

  private fun toApi(
    rollout: DbScheduledRollout, by: UUID, admin: Boolean, ownerIsActive: Boolean, canView: (DbEnvironment) -> Boolean
  ): ScheduledRollout {
    val parts = ScheduledRolloutParts(rollout)
    val keys = parts.featureValues.associate { Pair(it.featureValue.id, it.featureValue.feature.key) }
    return ScheduledRollout()
      .id(rollout.id)
      .version(rollout.version)
      .environmentId(rollout.environment.id)
      .applicationId(rollout.environment.parentApplication.id)
      .name(rollout.name)
      .description(rollout.description)
      .timeZone(rollout.timeZone)
      .status(rollout.status)
      // one that was stepped back and then cancelled still says so: what the step back left as it was hasn't been changed
      // since, and it can't catch up if it is resumed
      .pauseReason(rollout.pauseReason.takeIf {
        rollout.status != ScheduledRolloutStatus.CANCELLED || it == ScheduledRolloutPauseReason.STEPPED_BACK
      })
      .pausedAt(utc(rollout.pausedAt))
      .owner(person(rollout.owner))
      .createdBy(person(rollout.createdBy))
      .enabler(person(rollout.enabledBy))
      .positionAt(utc(rollout.positionAt))
      .points(parts.points.map { utc(it)!! })
      .nextPointAt(utc(parts.pointsLeft.firstOrNull()))
      .problems(problems(rollout, ownerIsActive).map { problem ->
        ScheduledRolloutProblem().code(problem.code).featureValueId(problem.featureValueId)
          .featureKey(problem.featureValueId?.let { keys[it] }).targetId(problem.targetId)
          .since(utc(problem.since)!!).detail(problem.detail)
      })
      .canEdit(permissions.canEdit(rollout, by, admin))
      .callerIsAdmin(admin)
      .upstream(rollout.upstream?.let { link(rollout, it, canView) })
      .enabledAt(utc(rollout.enabledAt))
      .completedAt(utc(rollout.completedAt))
      .cancelledAt(utc(rollout.cancelledAt))
      .archivedAt(utc(rollout.archivedAt))
      .archiveReason(rollout.archiveReason.takeIf { rollout.archivedAt != null })
      .archivesAt(utc(archivesAt(rollout, parts)))
      .whenCreated(conversions.toOff(rollout.whenCreated)!!)
      .whenUpdated(conversions.toOff(rollout.whenUpdated)!!)
      .featureValues(parts.featureValues.map { covered ->
        val fv = covered.featureValue
        val unlock = parts.unlocks[fv.id]
        ScheduledRolloutFeatureValue()
          .featureValueId(fv.id)
          .featureId(fv.feature.id)
          .featureKey(fv.feature.key)
          .positionAt(utc(covered.positionAt))
          .outstanding(parts.isOutstanding(covered))
          .unlock(unlock != null)
          .relockAtEnd(unlock?.isRelockAtEnd ?: false)
          .unlockedAt(utc(unlock?.unlockedAt))
          .targets(parts.targetsOf(fv.id).map { toApi(it, parts) })
      })
  }

  /** says nothing about an original they can't see */
  private fun link(rollout: DbScheduledRollout, original: DbScheduledRollout, canView: (DbEnvironment) -> Boolean): ScheduledRolloutLink =
    if (!canView(original.environment)) ScheduledRolloutLink()
    else ScheduledRolloutLink().id(original.id).name(original.name)
      .environmentId(original.environment.id).environmentName(original.environment.name).changesToPull(hasChanges(rollout, original))

  /** whether [original] has changed since [copy] last pulled or skipped its changes */
  internal fun hasChanges(copy: DbScheduledRollout, original: DbScheduledRollout): Boolean =
    original.configRevision > (copy.upstreamRevision ?: 0)

  /** describes either [original] or [copy], which is the [other] one to someone who can see it */
  internal fun linked(other: DbScheduledRollout, copy: DbScheduledRollout, original: DbScheduledRollout): ScheduledRolloutLinked =
    ScheduledRolloutLinked().id(other.id).name(other.name).environmentId(other.environment.id).environmentName(other.environment.name)
      .status(other.status).archived(other.archivedAt != null).owner(person(other.owner)).changesToPull(hasChanges(copy, original))
      .revision(other.configRevision).whoUpdated(person(other.whoUpdated)).whenUpdated(conversions.toOff(other.whenUpdated))

  internal fun toApi(target: DbScheduledRolloutTarget, parts: ScheduledRolloutParts): ScheduledRolloutTarget {
    val type = target.featureValue.feature.valueType
    return ScheduledRolloutTarget().id(target.id).type(target.targetType).strategyRef(target.strategyRef)
      .strategyName(target.strategyName).state(target.state)
      .steps(parts.stepsOf(target).map { step ->
        val change = StepChange.fromJson(step.changes)
        ScheduledRolloutStep().at(utc(step.atPoint)!!)
          .percentage(change.percentage?.let { ScheduledRolloutPercentageChange().set(it.set) })
          .value(change.value?.let { ScheduledRolloutValueChange().set(ScheduledRolloutSteps.typed(it.set, type)) })
      })
  }

  /** when it is archived if nobody does anything, or null if it won't be */
  internal fun archivesAt(rollout: DbScheduledRollout, parts: ScheduledRolloutParts): Instant? {
    if (rollout.archivedAt != null) return null
    val from = when (rollout.status) {
      ScheduledRolloutStatus.DRAFT -> instant(rollout.whenUpdated)
      ScheduledRolloutStatus.COMPLETED -> rollout.completedAt
      ScheduledRolloutStatus.CANCELLED -> rollout.cancelledAt
      ScheduledRolloutStatus.PAUSED -> parts.lastPoint?.takeIf { last ->
        // one stepped back has points to do again, and one waiting on a retry has none
        last.isBefore(clock.now())
      }?.let { last -> maxOf(last, rollout.pausedAt ?: last) }
      else -> null
    } ?: return null
    val days = (if (rollout.status == ScheduledRolloutStatus.DRAFT) settings.archiveDraftsAfterDays else settings.archiveAfterDays) ?: 0
    if (days <= 0) return null
    return maxOf(from, rollout.unarchivedAt ?: from).plus(Duration.ofDays(days))
  }

  private fun instant(at: LocalDateTime): Instant = at.atZone(ZoneId.systemDefault()).toInstant()
}
