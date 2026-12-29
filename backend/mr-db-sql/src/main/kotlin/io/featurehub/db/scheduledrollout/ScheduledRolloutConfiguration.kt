package io.featurehub.db.scheduledrollout

import io.featurehub.db.api.ScheduledRolloutApi
import io.featurehub.db.model.DbEnvironment
import io.featurehub.db.model.DbFeatureValue
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.DbScheduledRollout
import io.featurehub.db.model.DbScheduledRolloutFeatureValue
import io.featurehub.db.model.DbScheduledRolloutStep
import io.featurehub.db.model.DbScheduledRolloutTarget
import io.featurehub.db.model.DbScheduledRolloutUnlock
import io.featurehub.db.model.query.QDbApplicationRolloutStrategy
import io.featurehub.db.model.query.QDbFeatureGroup
import io.featurehub.db.model.query.QDbFeatureValue
import io.featurehub.db.model.query.QDbPortfolioRolloutStrategy
import io.featurehub.db.model.query.QDbScheduledRollout
import io.featurehub.db.model.query.QDbScheduledRolloutStep
import io.featurehub.db.model.query.QDbScheduledRolloutTarget
import io.featurehub.db.services.RolloutFeatureValue
import io.featurehub.db.services.ScheduledRolloutHooks
import io.featurehub.db.services.ScheduledRolloutSteps
import io.featurehub.db.services.ScheduledRollouts
import io.featurehub.db.services.SetTo
import io.featurehub.db.services.StepChange
import io.featurehub.db.services.TargetChange
import io.featurehub.mr.model.FeatureValueType
import io.featurehub.mr.model.ScheduledRolloutFeatureValueConfig
import io.featurehub.mr.model.ScheduledRolloutKeptPoint
import io.featurehub.mr.model.ScheduledRolloutPreview
import io.featurehub.mr.model.ScheduledRolloutPreviewFeatureValue
import io.featurehub.mr.model.ScheduledRolloutPreviewPoint
import io.featurehub.mr.model.ScheduledRolloutPreviewStrategy
import io.featurehub.mr.model.ScheduledRolloutProblemCode
import io.featurehub.mr.model.ScheduledRolloutRefusalCode
import io.featurehub.mr.model.ScheduledRolloutRefusalReason
import io.featurehub.mr.model.ScheduledRolloutStatus
import io.featurehub.mr.model.ScheduledRolloutStep
import io.featurehub.mr.model.ScheduledRolloutTargetConfig
import io.featurehub.mr.model.ScheduledRolloutTargetState
import io.featurehub.mr.model.ScheduledRolloutTargetType
import jakarta.inject.Inject
import java.time.DateTimeException
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.UUID

/**
 * What parts of a scheduled rollout came from the one it was copied from.
 *
 * @param targets by feature value, kind and strategy
 * @param points the original's, by this one's
 * @param moved when each point it had already, and keeps, was, by when it is
 */
internal class UpstreamLinks(
  val targets: Map<Triple<UUID, ScheduledRolloutTargetType, String?>, DbScheduledRolloutTarget>, val points: Map<Instant, Instant>,
  val moved: Map<Instant, Instant> = mapOf()
)

/** Checks and saves what a scheduled rollout covers and what it does at each point */
class ScheduledRolloutConfiguration @Inject constructor(
  private val featureValues: ScheduledRolloutFeatureValues,
  private val settings: ScheduledRolloutSettings,
) {
  /** what was asked for, once it has been checked */
  internal class Checked(val featureValues: List<CheckedFeatureValue>)
  internal class CheckedFeatureValue(
    val fv: DbFeatureValue, val unlock: Boolean, val relockAtEnd: Boolean, val targets: List<CheckedTarget>
  )
  internal class CheckedTarget(
    val existing: DbScheduledRolloutTarget?, val type: ScheduledRolloutTargetType, val ref: String?, val steps: Map<Instant, StepChange>
  )

  private class Reasons {
    val all = mutableListOf<ScheduledRolloutRefusalReason>()
    fun add(code: ScheduledRolloutRefusalCode, message: String, fvId: UUID? = null) {
      all.add(reason(code, message, fvId))
    }
    fun invalid(message: String, fvId: UUID? = null) = add(ScheduledRolloutRefusalCode.INVALID, message, fvId)
    fun refuse() {
      if (all.isNotEmpty()) throw ScheduledRolloutApi.Refused(all.distinct())
    }
  }

  fun checkDetails(name: String?, description: String?, timeZone: String?) {
    val reasons = Reasons()
    if (name.isNullOrBlank() || name.trim().length > 120) reasons.invalid("A scheduled rollout needs a name of 1 to 120 characters")
    if ((description?.length ?: 0) > 1000) reasons.invalid("The description can be up to 1000 characters")
    if (timeZone != null && !isTimeZone(timeZone)) reasons.invalid("$timeZone is not a time zone")
    reasons.refuse()
  }

  private fun isTimeZone(zone: String) = try {
    zone.length <= 60 && ZoneId.of(zone) != null
  } catch (e: DateTimeException) {
    false
  }

  /**
   * Checks what was asked for against the environment as it is.
   *
   * @param existing what the scheduled rollout is now, when it is one that is being changed
   * @throws ScheduledRolloutApi.Refused with everything that is wrong
   */
  internal fun check(
    config: List<ScheduledRolloutFeatureValueConfig>, environment: DbEnvironment, existing: ScheduledRolloutParts?, now: Instant
  ): Checked {
    val reasons = Reasons()
    if (config.isEmpty()) reasons.invalid("A scheduled rollout has to cover at least one feature value")
    limit(reasons, "feature values", config.size, settings.maxFeatureValues ?: 50)
    limit(reasons, "targets", config.sumOf { it.targets.size }, settings.maxTargets ?: 200)
    limit(reasons, "points", config.flatMap { fv -> fv.targets.flatMap { it.steps } }.map { it.at.toInstant() }.distinct().size,
      settings.maxPoints ?: 100)
    if (config.map { it.featureValueId }.distinct().size != config.size) reasons.invalid("A feature value is there twice")
    reasons.refuse()

    val fvs = QDbFeatureValue().id.`in`(config.map { it.featureValueId }).environment.id.eq(environment.id).feature.fetch()
      .findList().associateBy { it.id }

    val checked = config.mapNotNull { requested ->
      val fv = fvs[requested.featureValueId]
      if (fv == null) {
        reasons.invalid("There is no such feature value in the environment", requested.featureValueId)
        return@mapNotNull null
      }
      if (fv.feature.whenArchived != null) {
        reasons.add(ScheduledRolloutRefusalCode.FEATURE_ARCHIVED, "The feature is archived", fv.id)
        return@mapNotNull null
      }
      if (requested.targets.isEmpty()) reasons.invalid("${fv.feature.key}: there is nothing to change", fv.id)
      if (requested.targets.map { Pair(it.type, ref(it.type, it.strategyRef)) }.distinct().size != requested.targets.size) {
        reasons.invalid("${fv.feature.key}: the same thing is there twice", fv.id)
      }
      CheckedFeatureValue(fv, requested.unlock == true, requested.unlock == true && requested.relockAtEnd == true,
        requested.targets.map { target(it, fv, existing, now, reasons) })
    }

    // what it did at points already applied is history. Leaving out a whole target or feature value stops what is to come
    reasons.refuse()
    return Checked(checked)
  }

  private fun limit(reasons: Reasons, what: String, count: Int, most: Int) {
    if (count > most) reasons.add(ScheduledRolloutRefusalCode.LIMIT, "A scheduled rollout can have up to $most $what, and this has $count")
  }

  private fun target(
    requested: ScheduledRolloutTargetConfig, fv: DbFeatureValue, existing: ScheduledRolloutParts?, now: Instant, reasons: Reasons
  ): CheckedTarget {
    val key = fv.feature.key
    val type = requested.type
    val ref = ref(type, requested.strategyRef)
    val current = existing?.targetsOf(fv.id)?.find { it.targetType == type && it.strategyRef == ref }
    if (requested.id != null && existing?.targets?.any { it.id == requested.id } == true && current?.id != requested.id) {
      reasons.invalid("$key: a target can't be made into a different one", fv.id)
    }

    // one it has already, that is gone, can stay: it does nothing
    if (current?.state != ScheduledRolloutTargetState.ORPHANED && !ScheduledRolloutHooks.isThere(type, ref, fv)) {
      reasons.add(ScheduledRolloutRefusalCode.TARGET_MISSING, "$key: ${describe(type)} $ref is not there", fv.id)
    }

    if (requested.steps.isEmpty()) reasons.invalid("$key: a target has nothing to change it to", fv.id)
    val steps = requested.steps.associate { Pair(it.at.toInstant(), change(it, type, fv, reasons)) }
    if (steps.size != requested.steps.size) reasons.invalid("$key: a target has the same point twice", fv.id)

    val position = existing?.rollout?.positionAt
    val live = existing != null && existing.rollout.status != ScheduledRolloutStatus.DRAFT
    val applied = if (position == null || current == null) mapOf()
      else existing.stepsOf(current).filter { !it.atPoint.isAfter(position) }.associate { Pair(it.atPoint, StepChange.fromJson(it.changes)) }
    val reached = steps.filterKeys { !ScheduledRolloutParts.isAfter(it, position) }
    if (applied.keys != reached.keys || applied.any { (at, change) -> !same(change, reached[at]!!, fv.feature.valueType) }) {
      reasons.add(ScheduledRolloutRefusalCode.POINT_APPLIED, "$key: a point that has been applied can't be changed", fv.id)
    }
    if (live) steps.keys.filter { ScheduledRolloutParts.isAfter(it, position) }.forEach { inFuture(it, now, reasons, fv) }

    return CheckedTarget(current, type, ref, steps)
  }

  private fun inFuture(at: Instant, now: Instant, reasons: Reasons, fv: DbFeatureValue) {
    if (at.isBefore(now.plus(NOTICE))) {
      reasons.add(ScheduledRolloutRefusalCode.POINT_IN_PAST, "${fv.feature.key}: $at isn't at least a minute from now", fv.id)
    }
  }

  private fun same(a: StepChange, b: StepChange, type: FeatureValueType): Boolean = a.percentage == b.percentage &&
    (a.value == null) == (b.value == null) && ScheduledRolloutSteps.sameValue(a.value?.set, b.value?.set, type)

  private fun change(step: ScheduledRolloutStep, type: ScheduledRolloutTargetType, fv: DbFeatureValue, reasons: Reasons): StepChange {
    val key = fv.feature.key
    val at = step.at.toInstant()
    if (at != at.truncatedTo(ChronoUnit.MINUTES)) reasons.invalid("$key: $at isn't a whole minute", fv.id)

    val percentage = step.percentage?.let { SetTo(it.set) }
    val value = step.value?.let { SetTo<Any>(it.set) }
    if (percentage == null && value == null) reasons.invalid("$key: nothing is changed at $at", fv.id)

    if (percentage != null) {
      when (type) {
        ScheduledRolloutTargetType.FV_DEFAULT, ScheduledRolloutTargetType.FG_VALUE ->
          reasons.invalid("$key: ${describe(type)} has no percentage to set", fv.id)
        ScheduledRolloutTargetType.FV_INLINE ->
          if (percentage.set == null) reasons.invalid("$key: a strategy's percentage can't be removed", fv.id)
        else -> {}
      }
      if (percentage.set != null && percentage.set !in 0..ScheduledRolloutSteps.EVERYONE) {
        reasons.invalid("$key: a percentage is from 0 to ${ScheduledRolloutSteps.EVERYONE}", fv.id)
      }
    }
    if (value != null && !ScheduledRolloutSteps.suits(value.set, fv.feature.valueType)) {
      reasons.invalid("$key: a value at $at doesn't suit a ${fv.feature.valueType} feature", fv.id)
    }

    return StepChange(percentage, value?.let { SetTo(ScheduledRolloutSteps.typed(it.set, fv.feature.valueType)) })
  }

  private fun describe(type: ScheduledRolloutTargetType) = when (type) {
    ScheduledRolloutTargetType.FV_DEFAULT -> "the default value"
    ScheduledRolloutTargetType.FV_INLINE -> "strategy"
    ScheduledRolloutTargetType.FV_APP_LINK -> "application strategy"
    ScheduledRolloutTargetType.FV_PORTFOLIO_LINK -> "portfolio strategy"
    ScheduledRolloutTargetType.FG_VALUE -> "feature group"
  }

  /**
   * Saves it, in the caller's transaction. The caller has [rollout] locked, and saves it. Feature values and targets
   * left out are taken out, but the record of what they were changed to is kept.
   *
   * @param links what came from the one it was copied from, when it is being copied or is pulling
   * changes. Otherwise what is kept stays linked
   * @param kept which point each was, if whoever is changing it said
   * @return whether a feature value taken out was unlocked, and is to be locked again
   */
  internal fun save(
    rollout: DbScheduledRollout, checked: Checked, existing: ScheduledRolloutParts?, by: DbPerson, now: Instant,
    links: UpstreamLinks? = null, kept: List<ScheduledRolloutKeptPoint>? = null
  ): Boolean {
    val linked = links ?: existing?.let { stillLinked(it, checked, kept) } ?: UpstreamLinks(mapOf(), mapOf())
    val before = existing?.let { fingerprint(it) }
    val position = rollout.positionAt
    var relock = false

    val wanted = checked.featureValues.associateBy { it.fv.id }
    existing?.featureValues?.filter { it.featureValue.id !in wanted }?.forEach { gone ->
      existing.unlocks[gone.featureValue.id]?.let {
        if (it.unlockedAt != null && it.isRelockAtEnd) relock = true else it.delete()
      }
      gone.delete()
    }

    val staying = checked.featureValues.flatMap { it.targets }.mapNotNull { it.existing?.id }.toSet()
    existing?.targets?.filter { it.id !in staying }?.forEach { target ->
      deleteSteps(target, position)
      if (existing.stepsOf(target).any { !ScheduledRolloutParts.isAfter(it.atPoint, position) }) {
        target.whenRemoved = now
        target.save()
      } else {
        // copies of it keep theirs, which now came from nothing
        QDbScheduledRolloutTarget().upstreamTarget.id.eq(target.id).asUpdate().setNull("upstreamTarget").update()
        target.delete()
      }
    }

    checked.featureValues.forEach { requested ->
      val fvId = requested.fv.id
      if (existing?.featureValues?.any { it.featureValue.id == fvId } != true) {
        DbScheduledRolloutFeatureValue().apply {
          this.rollout = rollout
          featureValue = requested.fv
          isLive = ScheduledRollouts.isLive(rollout)
          // it has nothing to do at the points already reached
          positionAt = position
        }.save()
      }
      saveUnlock(rollout, requested, existing?.unlocks?.get(fvId), by, now)
      requested.targets.forEach { saveTarget(rollout, requested.fv, it, position, linked) }
    }

    val parts = ScheduledRolloutParts(rollout)
    if (before != null && before != fingerprint(parts)) rollout.configRevision += 1
    if (existing != null) moveForCopies(rollout, existing.pointsLeft, linked.moved)
    val targets = parts.targets.map { it.id }.toSet()
    ScheduledRollouts.clear(rollout, now) {
      it.code != ScheduledRolloutProblemCode.RELOCK_FAILED &&
        ((it.featureValueId != null && it.featureValueId !in wanted) || (it.targetId != null && it.targetId !in targets))
    }
    return relock
  }

  /** the points [checked] has still to reach */
  private fun pointsLeft(existing: ScheduledRolloutParts, checked: Checked): List<Instant> =
    checked.featureValues.flatMap { fv -> fv.targets.flatMap { it.steps.keys } }
      .filter { ScheduledRolloutParts.isAfter(it, existing.rollout.positionAt) }.distinct().sorted()

  /** @throws ScheduledRolloutApi.Refused if [kept] isn't points it has still to reach, or says two are the same one */
  internal fun checkKept(kept: List<ScheduledRolloutKeptPoint>, existing: ScheduledRolloutParts, checked: Checked) {
    val reasons = Reasons()
    val after = pointsLeft(existing, checked)
    if (kept.any { it.at.toInstant() !in after || it.was.toInstant() !in existing.pointsLeft } ||
      kept.distinctBy { it.at.toInstant() }.size != kept.size || kept.distinctBy { it.was.toInstant() }.size != kept.size) {
      reasons.invalid("What is said of which points it had isn't about points still to come, or says two are the same one")
    }
    reasons.refuse()
  }

  /**
   * The points it has still to reach that it had before, as they will be: those in [kept] if that was said.
   *
   * Otherwise there are only their times to go by. If there are as many as before they are the same ones, moved, unless
   * that would make one that is just as it was into another: then one was added and another taken out. Only those with
   * the same time are then the same ones, as a wrong link would change the wrong point when changes are pulled.
   */
  private fun stillLinked(existing: ScheduledRolloutParts, checked: Checked, kept: List<ScheduledRolloutKeptPoint>?): UpstreamLinks {
    val moved = kept?.map { Pair(it.at.toInstant(), it.was.toInstant()) } ?: run {
      val before = existing.pointsLeft
      val after = pointsLeft(existing, checked)
      val inOrder = after.zip(before)
      val did = before.associateWith { does(existing, it) }
      val does = after.associateWith { does(checked, it) }
      if (after.size == before.size &&
        (inOrder.all { (at, was) -> does[at] == did[was] } || inOrder.none { (at, was) -> at != was && does[at] == did[at] })) inOrder
      else after.filter { it in before }.map { Pair(it, it) }
    }
    return UpstreamLinks(mapOf(), moved.mapNotNull { (at, was) -> existing.upstreamPoint(was)?.let { Pair(at, it) } }.toMap(), moved.toMap())
  }

  /** what is changed at a point, to compare */
  private fun does(parts: ScheduledRolloutParts, at: Instant): Set<Any> = parts.targets.flatMap { target ->
    parts.stepsOf(target).filter { it.atPoint == at }
      .map { listOf(target.featureValue.id, target.targetType, target.strategyRef, StepChange.fromJson(it.changes).toJson()) }
  }.toSet()

  private fun does(checked: Checked, at: Instant): Set<Any> = checked.featureValues.flatMap { fv ->
    fv.targets.mapNotNull { target -> target.steps[at]?.let { listOf(fv.fv.id, target.type, target.ref, it.toJson()) } }
  }.toSet()

  /**
   * Copies know which of its points theirs came from by when those are, so they have to hear when one is moved or goes,
   * whether or not they are ever to pull the change. Nothing they do changes.
   *
   * @param before the points it had still to reach
   * @param moved when those it keeps were, by when they are
   */
  private fun moveForCopies(rollout: DbScheduledRollout, before: List<Instant>, moved: Map<Instant, Instant>) {
    val now = moved.entries.associate { (at, was) -> Pair(was, at) }
    val changed = before.filter { now[it] != it }
    if (changed.isEmpty()) return
    // one that is being saved writes these again from what it read. It is locked after its original by everything
    val copies = QDbScheduledRollout().upstream.id.eq(rollout.id).findIds<UUID>().sorted().mapNotNull { ScheduledRollouts.lock(it) }
    if (copies.isEmpty()) return
    QDbScheduledRolloutStep().target.rollout.id.`in`(copies.map { it.id }).upstreamPoint.`in`(changed).findList().forEach {
      it.upstreamPoint = now[it.upstreamPoint]
      it.save()
    }
  }

  private fun saveUnlock(
    rollout: DbScheduledRollout, requested: CheckedFeatureValue, existing: DbScheduledRolloutUnlock?, by: DbPerson, now: Instant
  ) {
    if (existing == null) {
      if (!requested.unlock) return
      DbScheduledRolloutUnlock().apply {
        this.rollout = rollout
        featureValue = requested.fv
        whoDecided = by
        whenDecided = now
        isRelockAtEnd = requested.relockAtEnd
      }.save()
    } else if (!requested.unlock && existing.unlockedAt == null) {
      existing.delete()
    } else if (existing.isRelockAtEnd != requested.relockAtEnd) {
      existing.isRelockAtEnd = requested.relockAtEnd
      existing.whoDecided = by
      existing.whenDecided = now
      existing.save()
    }
  }

  private fun saveTarget(rollout: DbScheduledRollout, fv: DbFeatureValue, requested: CheckedTarget, position: Instant?, links: UpstreamLinks) {
    val source = links.targets[Triple(fv.id, requested.type, requested.ref)]
    val target = requested.existing?.also {
      deleteSteps(it, position)
      if (source != null && it.upstreamTarget?.id != source.id) {
        it.upstreamTarget = source
        it.save()
      }
    } ?: DbScheduledRolloutTarget().apply {
      this.rollout = rollout
      featureValue = fv
      targetType = requested.type
      strategyRef = requested.ref
      strategyName = nameOf(requested.type, requested.ref, fv)?.take(250)
      state = ScheduledRolloutTargetState.OK
      upstreamTarget = source
      save()
    }

    requested.steps.filterKeys { ScheduledRolloutParts.isAfter(it, position) }.forEach { (at, change) ->
      DbScheduledRolloutStep().apply {
        this.target = target
        atPoint = at
        changes = change.toJson()
        upstreamPoint = links.points[at]
      }.save()
    }
  }

  private fun deleteSteps(target: DbScheduledRolloutTarget, after: Instant?) {
    QDbScheduledRolloutStep().target.id.eq(target.id).let { if (after == null) it else it.atPoint.gt(after) }.delete()
  }

  fun nameOf(type: ScheduledRolloutTargetType, ref: String?, fv: DbFeatureValue): String? = when (type) {
    ScheduledRolloutTargetType.FV_DEFAULT -> null
    ScheduledRolloutTargetType.FV_INLINE -> fv.rolloutStrategies.find { it.id == ref }?.name
    ScheduledRolloutTargetType.FV_APP_LINK -> QDbApplicationRolloutStrategy().id.eq(UUID.fromString(ref)).findOne()?.name
    ScheduledRolloutTargetType.FV_PORTFOLIO_LINK -> QDbPortfolioRolloutStrategy().id.eq(UUID.fromString(ref)).findOne()?.name
    ScheduledRolloutTargetType.FG_VALUE -> QDbFeatureGroup().id.eq(UUID.fromString(ref)).findOne()?.name
  }

  /** what it does, and how its points are spaced, but not when it starts: a copy may run at another time */
  private fun fingerprint(parts: ScheduledRolloutParts): String {
    val first = parts.points.firstOrNull()
    return parts.targets.map { target ->
      "${target.featureValue.id} ${target.targetType} ${target.strategyRef} " +
        parts.stepsOf(target).joinToString { "${Duration.between(first, it.atPoint).toMinutes()} ${it.changes}" }
    }.sorted().joinToString("\n")
  }

  /** Why it can't run as it is: something it is to change is gone or locked, or a percentage would be too much. */
  internal fun problemsRunning(parts: ScheduledRolloutParts, fvs: Map<UUID, DbFeatureValue>): List<ScheduledRolloutRefusalReason> {
    val reasons = Reasons()
    parts.featureValues.forEach { covered ->
      val fv = fvs[covered.featureValue.id] ?: return@forEach
      val key = fv.feature.key
      if (fv.feature.whenArchived != null) {
        reasons.add(ScheduledRolloutRefusalCode.FEATURE_ARCHIVED, "The feature ${covered.featureValue.feature.name} is archived", fv.id)
        return@forEach
      }
      parts.targetsOf(fv.id).filter { it.state == ScheduledRolloutTargetState.OK && !ScheduledRolloutHooks.isThere(it, fv) }.forEach {
        reasons.add(ScheduledRolloutRefusalCode.TARGET_MISSING, "$key: ${describe(it.targetType)} ${it.strategyName} is not there", fv.id)
      }
      val changes = parts.lastPoint?.let { parts.changes(fv.id, covered.positionAt, it) } ?: listOf()
      if (changes.isEmpty()) return@forEach
      if (fv.isLocked && !parts.isStillToUnlock(fv.id)) {
        reasons.add(ScheduledRolloutRefusalCode.LOCKED, "$key is locked", fv.id)
      }
      simulate(fv, changes).forEach { (_, _, problem) -> if (problem != null) reasons.all.add(problem) }
    }
    return reasons.all
  }

  private data class AfterPoint(val at: Instant, val value: RolloutFeatureValue, val problem: ScheduledRolloutRefusalReason?)

  private fun simulate(fv: DbFeatureValue, changes: List<Pair<Instant, TargetChange>>): List<AfterPoint> {
    var current = featureValues.read(fv)
    return changes.groupBy({ it.first }, { it.second }).toSortedMap().map { (at, steps) ->
      val applied = ScheduledRolloutSteps.apply(current, fv.feature.valueType, steps)
      current = RolloutFeatureValue(applied.featureValue, applied.groupValues)
      AfterPoint(at, current, featureValues.problem(applied, fv)?.let {
        reason(ScheduledRolloutRefusalCode.PERCENTAGE_OVER_100, "${fv.feature.key} at $at: $it", fv.id)
      })
    }
  }

  internal fun preview(checked: Checked): ScheduledRolloutPreview = ScheduledRolloutPreview().featureValues(
    checked.featureValues.map { requested ->
      val fv = requested.fv
      val changes = requested.targets.flatMap { target ->
        val id = UUID.randomUUID()
        target.steps.map { (at, change) -> Pair(at, TargetChange(id, target.type, target.ref, change)) }
      }
      ScheduledRolloutPreviewFeatureValue().featureValueId(fv.id).featureKey(fv.feature.key)
        .points(simulate(fv, changes).map { after ->
          ScheduledRolloutPreviewPoint().at(after.at.atOffset(ZoneOffset.UTC))
            .value(ScheduledRolloutSteps.currentField(after.value, fv.feature.valueType, ScheduledRolloutTargetType.FV_DEFAULT,
              null, StepChange.VALUE)?.set)
            .strategies(strategies(after.value, fv)).problems(listOfNotNull(after.problem))
        })
    })

  private fun strategies(value: RolloutFeatureValue, fv: DbFeatureValue): List<ScheduledRolloutPreviewStrategy> {
    val type = fv.feature.valueType
    fun strategy(kind: ScheduledRolloutTargetType, ref: String, name: String?, percentage: Int?, v: Any?) =
      ScheduledRolloutPreviewStrategy().type(kind).strategyRef(ref).name(name).percentage(percentage)
        .value(ScheduledRolloutSteps.typed(v, type))

    return (value.featureValue.rolloutStrategies ?: listOf()).map {
      strategy(ScheduledRolloutTargetType.FV_INLINE, it.id ?: "", it.name, it.percentage, it.value)
    } + (value.featureValue.rolloutStrategyInstances ?: listOf()).map {
      strategy(ScheduledRolloutTargetType.FV_APP_LINK, it.strategyId.toString(), it.name, it.percentageOverride, it.value)
    } + (value.featureValue.portfolioStrategyInstances ?: listOf()).map {
      strategy(ScheduledRolloutTargetType.FV_PORTFOLIO_LINK, it.strategyId.toString(), it.name, it.percentageOverride, it.value)
    } + value.groupValues.map { (group, v) ->
      strategy(ScheduledRolloutTargetType.FG_VALUE, group.toString(),
        nameOf(ScheduledRolloutTargetType.FG_VALUE, group.toString(), fv), null, v)
    }
  }

  companion object {
    /** how far off a point has to be when it is saved, so there is time for every server to see it */
    val NOTICE: Duration = Duration.ofMinutes(1)

    /** as it is stored, and compared with: an id can be sent in upper case */
    internal fun ref(type: ScheduledRolloutTargetType, sent: String?): String? = when (type) {
      ScheduledRolloutTargetType.FV_DEFAULT -> null
      ScheduledRolloutTargetType.FV_INLINE -> sent
      ScheduledRolloutTargetType.FV_APP_LINK, ScheduledRolloutTargetType.FV_PORTFOLIO_LINK, ScheduledRolloutTargetType.FG_VALUE ->
        try {
          sent?.let { UUID.fromString(it).toString() }
        } catch (e: IllegalArgumentException) {
          sent // it isn't there, which is said when it is checked
        }
    }
  }
}
