package io.featurehub.db.scheduledrollout

import io.featurehub.db.model.DbFeatureValue
import io.featurehub.db.model.DbScheduledRolloutTarget
import io.featurehub.db.model.query.QDbFeatureValue
import io.featurehub.db.services.ScheduledRolloutHooks
import io.featurehub.mr.model.PullScheduledRollout
import io.featurehub.mr.model.ScheduledRolloutFeatureValueConfig
import io.featurehub.mr.model.ScheduledRolloutLeftOutReason
import io.featurehub.mr.model.ScheduledRolloutMatchCandidate
import io.featurehub.mr.model.ScheduledRolloutMatchRules
import io.featurehub.mr.model.ScheduledRolloutPullChange
import io.featurehub.mr.model.ScheduledRolloutPullFeatureValue
import io.featurehub.mr.model.ScheduledRolloutPullPoint
import io.featurehub.mr.model.ScheduledRolloutPullPointState
import io.featurehub.mr.model.ScheduledRolloutPullPreview
import io.featurehub.mr.model.ScheduledRolloutPullStep
import io.featurehub.mr.model.ScheduledRolloutPullTarget
import io.featurehub.mr.model.ScheduledRolloutRefusalCode
import io.featurehub.mr.model.ScheduledRolloutRefusalReason
import io.featurehub.mr.model.ScheduledRolloutStatus
import io.featurehub.mr.model.ScheduledRolloutStep
import io.featurehub.mr.model.ScheduledRolloutTargetConfig
import io.featurehub.mr.model.ScheduledRolloutTargetState
import io.featurehub.mr.model.ScheduledRolloutTargetType
import jakarta.inject.Inject
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

/** Works out what a copy is once it has the changes made to its original since */
class ScheduledRolloutPulls @Inject constructor(
  private val copies: ScheduledRolloutCopies,
  private val converter: ScheduledRolloutConverter,
  private val clock: ScheduledRolloutClock,
) {
  /**
   * When each of the original's points is in the copy.
   *
   * @param previewedAt when it is looked at, or was, so that what is pulled is what was looked at
   */
  private class Points(val copy: ScheduledRolloutParts, original: ScheduledRolloutParts, previewedAt: Instant) {
    private val theirs = original.points
    private val position = copy.rollout.positionAt

    /** those the copy has, by the original's */
    val mine: Map<Instant, Instant> = copy.points.mapNotNull { at -> copy.upstreamPoint(at)?.let { Pair(it, at) } }.toMap()
      .filterKeys { it in theirs }
    private val lastApplied = theirs.lastOrNull { isApplied(it) }

    fun isApplied(point: Instant): Boolean = mine[point]?.let { !ScheduledRolloutParts.isAfter(it, position) } ?: false

    /** a new one that comes before one that has been applied: what it does would have been changed since */
    fun isTooLate(point: Instant): Boolean = point !in mine && lastApplied != null && point.isBefore(lastApplied)

    fun isToCome(point: Instant): Boolean = !isApplied(point) && !isTooLate(point)

    private val soonest = previewedAt.plus(ScheduledRolloutConfiguration.NOTICE)

    /** what a new one has to be after: a draft's can be whenever they like, but one that is enabled has to have time to be seen */
    private val earliest: Instant? = if (copy.rollout.status == ScheduledRolloutStatus.DRAFT) null else
      listOfNotNull(position, soonest).max()

    /** the new ones that would be at another time if it were looked at then */
    val dependsOnWhen = mutableSetOf<Instant>()

    /** the copy keeps its own times, and a new one is as far from the one before it as it is in the original */
    val at: Map<Instant, Instant> = mutableMapOf<Instant, Instant>().also { at ->
      theirs.filterNot { isTooLate(it) }.forEach { point -> at[point] = mine[point] ?: timeOfNew(point, at) }
    }

    /** where it would be, or if it is too late for that, as soon as it can be before the next one */
    private fun timeOfNew(point: Instant, known: Map<Instant, Instant>): Instant {
      val spaced = spacedNew(point, known)
      if (theirs.lastOrNull { it.isBefore(point) && it in known } in dependsOnWhen) dependsOnWhen.add(point)
      if (earliest == null || spaced.isAfter(earliest)) return spaced
      if (earliest == soonest) dependsOnWhen.add(point)
      val from = earliest.truncatedTo(ChronoUnit.MINUTES).plus(Duration.ofMinutes(1))
      val next = theirs.firstOrNull { it.isAfter(point) && it in mine }?.let { mine[it]!! }
      val halfway = next?.let { from.plus(Duration.ofMinutes(Duration.between(from, it).toMinutes() / 2)) }
      if (halfway != null && halfway.isBefore(next) && !halfway.isBefore(from)) return halfway
      // the next one is overdue, so that has to be moved as well
      var at = from.plus(Duration.ofHours(1))
      while (at in known.values || at in mine.values) at = at.plus(Duration.ofMinutes(1))
      return at
    }

    private fun spacedNew(point: Instant, known: Map<Instant, Instant>): Instant {
      val before = theirs.lastOrNull { it.isBefore(point) && it in known }
      val after = theirs.firstOrNull { it.isAfter(point) && it in mine }
      if (before == null) {
        return if (after != null) mine[after]!!.minus(Duration.between(point, after))
        else copy.pointsLeft.firstOrNull() ?: if (position == null) point else position
      }
      val spaced = known[before]!!.plus(Duration.between(before, point))
      if (after == null || spaced.isBefore(mine[after]!!)) return spaced
      // the copy's are closer together, so it goes as far between them as it is there
      val gap = Duration.between(known[before]!!, mine[after]!!).toMinutes()
      val minutes = gap * Duration.between(before, point).toMinutes() / Duration.between(before, after).toMinutes()
      return known[before]!!.plus(Duration.ofMinutes(minutes.coerceAtLeast(1)))
    }

    /** the first still to come stays where it is, and the rest are as far apart as they are in the original */
    val spaced: Map<Instant, Instant> = theirs.filter { isToCome(it) }.let { left ->
      left.associateWith { at[left.first()]!!.plus(Duration.between(left.first(), it)) }
    }
  }

  /** one of the original's targets, and the copy's that came from it or is the same thing */
  private class Pulled(
    val source: DbScheduledRolloutTarget, val fv: DbFeatureValue?, val current: DbScheduledRolloutTarget?,
    val strategyRef: String?, val leftOut: ScheduledRolloutLeftOutReason?, val needsMatch: Boolean,
    val candidates: List<ScheduledRolloutMatchCandidate>, val rules: List<ScheduledRolloutMatchRules>
  )

  private fun pulled(copy: ScheduledRolloutParts, original: ScheduledRolloutParts, points: Points): List<Pulled> {
    val linked = copy.targets.mapNotNull { target -> target.upstreamTarget?.let { Pair(it.id, target) } }.toMap()
    val relevant = copies.relevant(original, copy.rollout.environment)

    fun kept(target: ScheduledRolloutCopies.Relevant): DbScheduledRolloutTarget? = linked[target.source.id]?.takeIf {
      target.fv != null && target.leftOut != ScheduledRolloutLeftOutReason.FEATURE_ARCHIVED &&
        (it.state == ScheduledRolloutTargetState.ORPHANED || ScheduledRolloutHooks.isThere(it, target.fv))
    }
    val taken = relevant.mapNotNull { kept(it) }.map { thing(it.featureValue.id, it.targetType, it.strategyRef) }.toSet()

    return relevant.map { target ->
      val source = target.source
      val kept = kept(target)
      val left = original.stepsOf(source).any { points.isToCome(it.atPoint) }
      fun has(current: DbScheduledRolloutTarget?) = left || (current != null && applied(copy, current).isNotEmpty())
      fun leaveOut(why: ScheduledRolloutLeftOutReason, current: DbScheduledRolloutTarget? = null) =
        Pulled(source, target.fv, current, null, why, false, listOf(), listOf())

      if (kept != null) {
        return@map if (has(kept)) Pulled(source, target.fv, kept, kept.strategyRef, null, false, listOf(), listOf())
        else leaveOut(ScheduledRolloutLeftOutReason.ALREADY_APPLIED, kept)
      }
      if (target.leftOut != null) return@map leaveOut(target.leftOut, linked[source.id])
      if (target.needsMatch) {
        val free = target.candidates.filter { thing(target.fv!!.id, source.targetType, it.strategyRef) !in taken }
        return@map when {
          free.isEmpty() -> leaveOut(ScheduledRolloutLeftOutReason.NOT_THERE)
          !left -> leaveOut(ScheduledRolloutLeftOutReason.ALREADY_APPLIED)
          else -> Pulled(source, target.fv, null, null, null, true, free, target.rules)
        }
      }
      // they may have added it themselves
      val own = own(copy, target.fv!!, source.targetType, target.strategyRef)
      if (has(own)) Pulled(source, target.fv, own, target.strategyRef, null, false, listOf(), listOf())
      else leaveOut(ScheduledRolloutLeftOutReason.ALREADY_APPLIED, own)
    }
  }

  private fun thing(featureValueId: UUID, type: ScheduledRolloutTargetType, ref: String?) = Triple(featureValueId, type, ref)

  private fun own(copy: ScheduledRolloutParts, fv: DbFeatureValue, type: ScheduledRolloutTargetType, ref: String?) =
    copy.targetsOf(fv.id).find { it.targetType == type && it.strategyRef == ref }

  /** what a target has done, which stays */
  private fun applied(copy: ScheduledRolloutParts, target: DbScheduledRolloutTarget): List<ScheduledRolloutStep> =
    converter.toApi(target, copy).steps.filter { !ScheduledRolloutParts.isAfter(it.at.toInstant(), copy.rollout.positionAt) }

  // ---- looking

  private class Row(val point: ScheduledRolloutPullPoint, val theirs: Instant?, val mine: Instant?)

  internal fun preview(copy: ScheduledRolloutParts, original: ScheduledRolloutParts): ScheduledRolloutPullPreview {
    // no more exactly than any caller can send back
    val now = clock.now().truncatedTo(ChronoUnit.SECONDS)
    val points = Points(copy, original, now)
    val pulled = pulled(copy, original, points)
    val used = pulled.filter { it.leftOut == null }.flatMap { original.stepsOf(it.source) }.map { it.atPoint }.toSet()
    val rows = rows(copy, original, points, used)

    val kept = pulled.mapNotNull { it.current?.id }.toSet()
    val targets = pulled.map { Pair(it.fv ?: it.source.featureValue, describe(it, copy, original, rows, points)) } +
      copy.targets.filter { it.id !in kept }.map { Pair(it.featureValue, removed(it, copy, rows)) }

    return ScheduledRolloutPullPreview().version(copy.rollout.version).upstreamRevision(original.rollout.configRevision)
      .previewedAt(converter.utc(now)!!)
      .points(rows.map { it.point })
      .featureValues(targets.groupBy { (fv, _) -> fv.feature.id }.values.map { of ->
        val feature = of.first().first.feature
        val fv = of.map { it.first }.find { it.environment.id == copy.rollout.environment.id }
        ScheduledRolloutPullFeatureValue().featureId(feature.id).featureKey(feature.key).featureName(feature.name)
          .featureValueId(fv?.id).locked(fv?.isLocked == true)
          .covered(copy.featureValues.any { it.featureValue.id == fv?.id })
          .targets(of.map { it.second })
      })
  }

  private fun rows(copy: ScheduledRolloutParts, original: ScheduledRolloutParts, points: Points, used: Set<Instant>): List<Row> {
    val mine = points.mine.entries.associate { (theirs, at) -> Pair(at, theirs) }
    fun row(state: ScheduledRolloutPullPointState, theirs: Instant?, at: Instant?, isMine: Boolean, spaced: Instant? = at) = Row(
      ScheduledRolloutPullPoint().state(state).upstreamAt(converter.utc(theirs)).at(converter.utc(at)).spacedAt(converter.utc(spaced)),
      theirs, at.takeIf { isMine })

    val own = copy.points.mapNotNull { at ->
      val theirs = mine[at]
      if (!ScheduledRolloutParts.isAfter(at, copy.rollout.positionAt)) row(ScheduledRolloutPullPointState.APPLIED, theirs, at, true)
      else if (theirs == null || theirs !in used) row(ScheduledRolloutPullPointState.REMOVED, null, at, true)
      else row(ScheduledRolloutPullPointState.KEPT, theirs, at, true, points.spaced[theirs])
    }
    val new = original.points.filter { it !in points.mine && it in used }
    return new.filter { points.isTooLate(it) }.map { row(ScheduledRolloutPullPointState.TOO_LATE, it, null, false) } +
      (own + new.filterNot { points.isTooLate(it) }
        .map { row(ScheduledRolloutPullPointState.NEW, it, points.at[it], false, points.spaced[it]) }).sortedBy { it.point.at }
  }

  private fun describe(
    target: Pulled, copy: ScheduledRolloutParts, original: ScheduledRolloutParts, rows: List<Row>, points: Points
  ): ScheduledRolloutPullTarget {
    val theirs = converter.toApi(target.source, original).steps.associateBy { it.at.toInstant() }
    val now = target.current?.let { current -> converter.toApi(current, copy).steps.associateBy { it.at.toInstant() } } ?: mapOf()
    val steps = rows.mapIndexedNotNull { index, row ->
      val before = row.mine?.let { now[it] }
      val wanted = row.theirs?.let { theirs[it] }
      val stays = row.theirs == null || !points.isToCome(row.theirs)
      val isApplied = row.point.state == ScheduledRolloutPullPointState.APPLIED
      val after = if (isApplied) before else if (target.leftOut != null || stays) null else wanted?.at(row.point.at!!)
      // what it has done already is only worth saying if it differs
      val notPulled = wanted?.takeIf { stays && target.fv != null && !(before != null && does(before) == does(it)) }
      if (before == null && after == null && notPulled == null) null
      else ScheduledRolloutPullStep().point(index).before(before).after(after).notPulled(notPulled)
    }
    return ScheduledRolloutPullTarget().targetId(target.current?.id).upstreamTargetId(target.source.id).type(target.source.targetType)
      .strategyRef(target.strategyRef).strategyName(target.current?.strategyName ?: target.source.strategyName)
      .change(when {
        target.current == null -> ScheduledRolloutPullChange.NEW
        target.leftOut != null -> ScheduledRolloutPullChange.REMOVED
        else -> ScheduledRolloutPullChange.KEPT
      })
      .leftOut(target.leftOut).needsMatch(target.needsMatch).candidates(target.candidates).rules(target.rules).steps(steps)
  }

  private fun does(step: ScheduledRolloutStep) = Pair(step.percentage, step.value)

  /** something only the copy has. What it has done stays done */
  private fun removed(target: DbScheduledRolloutTarget, copy: ScheduledRolloutParts, rows: List<Row>): ScheduledRolloutPullTarget {
    val now = converter.toApi(target, copy).steps.associateBy { it.at.toInstant() }
    return ScheduledRolloutPullTarget().targetId(target.id).type(target.targetType).strategyRef(target.strategyRef)
      .strategyName(target.strategyName).change(ScheduledRolloutPullChange.REMOVED).needsMatch(false).candidates(listOf()).rules(listOf())
      .steps(rows.mapIndexedNotNull { index, row ->
        row.mine?.let { now[it] }?.let { before ->
          ScheduledRolloutPullStep().point(index).before(before)
            .after(before.takeIf { row.point.state == ScheduledRolloutPullPointState.APPLIED })
        }
      })
  }

  // ---- pulling

  /**
   * What the copy is asked to do, for [ScheduledRolloutConfiguration] to check as it does any other edit.
   *
   * @param summary what was left out, and where points went, for its history
   */
  internal class Config(
    val config: List<ScheduledRolloutFeatureValueConfig>, val links: UpstreamLinks, val reasons: List<ScheduledRolloutRefusalReason>,
    val summary: Map<String, Any>
  )

  internal fun config(copy: ScheduledRolloutParts, original: ScheduledRolloutParts, pull: PullScheduledRollout): Config {
    val now = clock.now()
    val previewedAt = pull.previewedAt?.toInstant()
    val points = Points(copy, original, previewedAt ?: now)
    val pulled = pulled(copy, original, points)
    val reasons = mutableListOf<ScheduledRolloutRefusalReason>()
    fun invalid(message: String, fvId: UUID? = null) = reasons.add(reason(ScheduledRolloutRefusalCode.INVALID, message, fvId))
    // another server's clock can be a little ahead
    if (previewedAt?.isAfter(now.plus(ScheduledRolloutConfiguration.NOTICE)) == true) invalid("It can't have been previewed at $previewedAt")

    val matched = copies.matched(pulled.filter { it.leftOut == null }.map {
      ScheduledRolloutCopies.Matchable(it, it.source, it.fv!!, it.strategyRef, it.needsMatch)
    }, copy.rollout.environment, pull.matches ?: listOf(), reasons)

    val asked = (pull.times ?: listOf()).associate { Pair(it.upstreamAt.toInstant(), it.at.toInstant()) }
    if (asked.size != (pull.times ?: listOf()).size || asked.keys.any { it !in points.spaced }) {
      invalid("There is a time for something that isn't a point still to come, or two for one point")
    }
    fun timeOf(point: Instant) = asked[point] ?: points.at[point]!!

    val used = mutableSetOf<Instant>()
    val config = matched.groupBy { (target, _) -> target.fv!!.id }.map { (fvId, targets) ->
      val covered = ScheduledRolloutFeatureValueConfig().featureValueId(fvId).targets(targets.map { (target, ref) ->
        val current = target.current ?: own(copy, target.fv!!, target.source.targetType, ref)
        val toCome = converter.toApi(target.source, original).steps.filter { points.isToCome(it.at.toInstant()) }
        used.addAll(toCome.map { it.at.toInstant() })
        ScheduledRolloutTargetConfig().type(target.source.targetType).strategyRef(ref)
          .steps((current?.let { applied(copy, it) } ?: listOf()) + toCome.map { it.at(converter.utc(timeOf(it.at.toInstant()))!!) })
      })
      val unlock = copy.unlocks[fvId]
      if (unlock == null) covered else covered.unlock(true).relockAtEnd(unlock.isRelockAtEnd)
    }
    if (previewedAt == null && used.any { it !in asked && it in points.dependsOnWhen }) {
      invalid("When new points are depends on when it was previewed: say when that was, or when they are")
    }
    if (used.map { timeOf(it) }.distinct().size != used.size) invalid("Two points are at the same time")

    val had = copy.featureValues.map { it.featureValue.id }.toSet()
    pull.unlock?.forEach { unlock ->
      val adding = config.find { it.featureValueId == unlock.featureValueId && it.featureValueId !in had }
      if (adding == null) invalid("Only what is being added can be unlocked", unlock.featureValueId)
      else adding.unlock(true).relockAtEnd(unlock.relockAtEnd)
    }

    val sources = pulled.associateBy { it.source.id }
    val links = UpstreamLinks(
      matched.associate { (target, ref) -> Triple(target.fv!!.id, target.source.targetType, ref) to target.source },
      used.associateBy { timeOf(it) },
      used.filter { it in points.mine }.associate { Pair(timeOf(it), points.mine[it]!!) })
    val summary = mapOf(
      "leftOut" to (sources.keys - matched.map { it.first.source.id }.toSet()).map { sources[it]!! }.map {
        mapOf("featureKey" to it.source.featureValue.feature.key, "type" to it.source.targetType, "strategyName" to it.source.strategyName,
          "reason" to (it.leftOut?.name ?: "CHOSEN"))
      },
      "removed" to copy.targets.filter { target -> matched.none { (pulled, ref) ->
        pulled.fv!!.id == target.featureValue.id && pulled.source.targetType == target.targetType && ref == target.strategyRef
      } }.map { mapOf("featureKey" to it.featureValue.feature.key, "type" to it.targetType, "strategyName" to it.strategyName) },
      "added" to matched.filter { (target, ref) -> target.current == null && own(copy, target.fv!!, target.source.targetType, ref) == null }
        .map { (target, _) -> mapOf("featureKey" to target.source.featureValue.feature.key, "type" to target.source.targetType,
          "strategyName" to target.source.strategyName) },
    )
    return Config(config, links, reasons, summary)
  }

  /** the feature values it could come to cover, to lock */
  internal fun featureValues(copy: ScheduledRolloutParts, original: ScheduledRolloutParts): List<UUID> {
    val features = original.featureValues.map { it.featureValue.feature.id }
    return if (features.isEmpty()) listOf() else
      QDbFeatureValue().environment.id.eq(copy.rollout.environment.id).feature.id.`in`(features).findIds()
  }
}
