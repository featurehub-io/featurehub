package io.featurehub.db.scheduledrollout

import io.featurehub.db.model.DbEnvironment
import io.featurehub.db.model.DbFeatureValue
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.DbScheduledRollout
import io.featurehub.db.model.DbScheduledRolloutTarget
import io.featurehub.db.model.query.QDbFeatureGroup
import io.featurehub.db.model.query.QDbFeatureGroupFeature
import io.featurehub.db.model.query.QDbFeatureValue
import io.featurehub.db.model.query.QDbScheduledRolloutEditor
import io.featurehub.db.services.ScheduledRolloutHooks
import io.featurehub.mr.model.RolloutStrategyAttribute
import io.featurehub.mr.model.ScheduledRolloutCopyFeatureValue
import io.featurehub.mr.model.ScheduledRolloutCopyPreview
import io.featurehub.mr.model.ScheduledRolloutCopyTarget
import io.featurehub.mr.model.ScheduledRolloutFeatureValueConfig
import io.featurehub.mr.model.ScheduledRolloutLeftOutReason
import io.featurehub.mr.model.ScheduledRolloutMatch
import io.featurehub.mr.model.ScheduledRolloutMatchCandidate
import io.featurehub.mr.model.ScheduledRolloutMatchRules
import io.featurehub.mr.model.ScheduledRolloutRefusalCode
import io.featurehub.mr.model.ScheduledRolloutRefusalReason
import io.featurehub.mr.model.ScheduledRolloutTargetConfig
import io.featurehub.mr.model.ScheduledRolloutTargetType
import jakarta.inject.Inject
import java.time.Duration
import java.time.Instant
import java.util.UUID

/** Works out what a scheduled rollout is in another environment, or again in its own */
class ScheduledRolloutCopies @Inject constructor(
  private val permissions: ScheduledRolloutPermissions,
  private val converter: ScheduledRolloutConverter,
) {
  /** one of the original's targets, and what it can be where it is copied to */
  internal class Relevant(
    val source: DbScheduledRolloutTarget, val fv: DbFeatureValue?, val leftOut: ScheduledRolloutLeftOutReason?,
    val strategyRef: String?, val needsMatch: Boolean, val candidates: List<ScheduledRolloutMatchCandidate>,
    val rules: List<ScheduledRolloutMatchRules>
  )

  internal fun relevant(parts: ScheduledRolloutParts, to: DbEnvironment): List<Relevant> {
    val sameEnvironment = parts.rollout.environment.id == to.id
    val features = parts.featureValues.map { it.featureValue.feature.id }
    val there = if (features.isEmpty()) mapOf() else
      QDbFeatureValue().environment.id.eq(to.id).feature.id.`in`(features).feature.fetch().findList().associateBy { it.feature.id }

    return parts.featureValues.flatMap { covered -> parts.targetsOf(covered.featureValue.id) }.map { target ->
      val type = target.targetType
      val fv = there[target.featureValue.feature.id]
      fun leaveOut(why: ScheduledRolloutLeftOutReason) = Relevant(target, fv, why, null, false, listOf(), listOf())

      when {
        target.featureValue.feature.whenArchived != null -> leaveOut(ScheduledRolloutLeftOutReason.FEATURE_ARCHIVED)
        fv == null -> leaveOut(ScheduledRolloutLeftOutReason.NOT_THERE)
        sameEnvironment || type !in ownInEachEnvironment ->
          if (ScheduledRolloutHooks.isThere(target, fv)) Relevant(target, fv, null, target.strategyRef, false, listOf(), listOf())
          else leaveOut(ScheduledRolloutLeftOutReason.NOT_THERE)
        else -> {
          // the original's may be gone, and then nothing is known of it but its name
          val original = choices(type, target.featureValue).find { it.ref == target.strategyRef }
          val candidates = choices(type, fv).map { candidate(it, target.strategyName, original) }
            .sortedWith(compareBy({ !it.sameName }, { !it.sameRules }, { it.name.lowercase() }))
          if (candidates.isEmpty()) leaveOut(ScheduledRolloutLeftOutReason.NOT_THERE)
          else Relevant(target, fv, null, null, true, candidates, original?.let { rules(it) } ?: listOf())
        }
      }
    }
  }

  private class Choice(val ref: String, val name: String, val rules: List<List<RolloutStrategyAttribute>>)

  /** the inline strategies on a feature value, or the feature groups its feature is in there */
  private fun choices(type: ScheduledRolloutTargetType, fv: DbFeatureValue): List<Choice> = when (type) {
    ScheduledRolloutTargetType.FV_INLINE -> fv.rolloutStrategies.mapNotNull { strategy ->
      strategy.id?.let { Choice(it, strategy.name ?: "", listOf(strategy.attributes ?: listOf())) }
    }
    ScheduledRolloutTargetType.FG_VALUE -> {
      val ids = QDbFeatureGroupFeature().key.feature.eq(fv.feature.id).group.environment.id.eq(fv.environment.id)
        .group.whenArchived.isNull.findList().map { it.key.group }
      if (ids.isEmpty()) listOf() else QDbFeatureGroup().id.`in`(ids).findList().map { group ->
        // it can store more, but only the first with an id is published
        val published = group.strategies?.firstOrNull { it.id != null }
        Choice(group.id.toString(), group.name, listOfNotNull(published?.let { it.attributes ?: listOf() }))
      }
    }
    else -> listOf()
  }

  private fun rules(choice: Choice) = choice.rules.map { ScheduledRolloutMatchRules().attributes(it) }

  private fun candidate(choice: Choice, name: String?, original: Choice?) = ScheduledRolloutMatchCandidate()
    .strategyRef(choice.ref).name(choice.name).sameName(choice.name.equals(name, ignoreCase = true))
    // one that publishes nothing yet isn't for anyone, so there is nothing to be the same
    .sameRules(original != null && choice.rules.isNotEmpty() && comparable(choice.rules) == comparable(original.rules))
    .rules(rules(choice))

  /** the ids of rules, and the order they and their values are in, make no difference to who they are for */
  private fun comparable(rules: List<List<RolloutStrategyAttribute>>) = rules.map { attributes ->
    attributes.map { listOf(it.fieldName, it.type, it.conditional, it.values?.map { v -> v.toString() }?.toSet() ?: setOf<String>()) }.toSet()
  }

  internal fun preview(parts: ScheduledRolloutParts, to: DbEnvironment, by: UUID): ScheduledRolloutCopyPreview =
    ScheduledRolloutCopyPreview().revision(parts.rollout.configRevision)
      .points(parts.points.map { converter.utc(it)!! })
      .editors(editors(parts.rollout, to, by).map { converter.anemic(it) })
      .featureValues(relevant(parts, to).groupBy { it.source.featureValue.feature.id }.values.map { targets ->
        val feature = targets.first().source.featureValue.feature
        val fv = targets.first().fv
        ScheduledRolloutCopyFeatureValue().featureId(feature.id).featureKey(feature.key).featureName(feature.name)
          .featureValueId(fv?.id).locked(fv?.isLocked == true)
          .targets(targets.map { describe(it, parts) })
      })

  private fun describe(target: Relevant, parts: ScheduledRolloutParts) = ScheduledRolloutCopyTarget()
    .targetId(target.source.id).type(target.source.targetType).strategyName(target.source.strategyName)
    .strategyRef(target.strategyRef).needsMatch(target.needsMatch).candidates(target.candidates).rules(target.rules)
    .leftOut(target.leftOut).steps(converter.toApi(target.source, parts).steps)

  /** who could edit [rollout] and could edit a copy of it that [by] makes, who will own that */
  internal fun editors(rollout: DbScheduledRollout, to: DbEnvironment, by: UUID): List<DbPerson> {
    val editors = QDbScheduledRolloutEditor().rollout.id.eq(rollout.id).person.fetch().findList().map { it.person }
    if (rollout.owner.id != by && editors.none { it.id == by }) return listOf()
    return editors.filter { it.id != by && permissions.isActive(it, rollout.organizationId) && permissions.canView(to, it.id) }
      .sortedBy { (it.name ?: it.email).lowercase() }
  }

  /**
   * What the copy is asked to do, for [ScheduledRolloutConfiguration] to check as it does any other.
   *
   * @param matches what each target that needs one is there
   * @param firstPointAt when what is copied starts, or null for each point to keep its time
   * @return that, how much later it all is, and what is wrong with the matches
   */
  internal fun config(
    parts: ScheduledRolloutParts, to: DbEnvironment, matches: List<ScheduledRolloutMatch>, firstPointAt: Instant?
  ): Copied {
    val reasons = mutableListOf<ScheduledRolloutRefusalReason>()
    val relevant = relevant(parts, to)
    val kept = matched(relevant.filter { it.leftOut == null }.map { Matchable(it, it.source, it.fv!!, it.strategyRef, it.needsMatch) },
      to, matches, reasons)

    val sameEnvironment = parts.rollout.environment.id == to.id
    val first = kept.flatMap { (target, _) -> parts.stepsOf(target.source) }.minOfOrNull { it.atPoint }
    val move = if (firstPointAt == null || first == null) Duration.ZERO else Duration.between(first, firstPointAt)
    val config = kept.groupBy { (target, _) -> target.fv!!.id }.map { (fvId, targets) ->
      val covered = ScheduledRolloutFeatureValueConfig().featureValueId(fvId).targets(targets.map { (target, ref) ->
        ScheduledRolloutTargetConfig().type(target.source.targetType).strategyRef(ref)
          .steps(converter.toApi(target.source, parts).steps.onEach { it.at(it.at.plus(move)) })
      })
      // whether to unlock something is for each environment to decide
      val unlock = parts.unlocks[targets.first().first.source.featureValue.id].takeIf { sameEnvironment }
      if (unlock == null) covered else covered.unlock(true).relockAtEnd(unlock.isRelockAtEnd)
    }
    return Copied(config, UpstreamLinks(
      kept.associate { (target, ref) -> Triple(target.fv!!.id, target.source.targetType, ref) to target.source },
      parts.points.associateBy { it.plus(move) }
    ), reasons)
  }

  /** something that is [ref] in another environment, or that the caller has to say what it is there */
  internal class Matchable<T>(
    val target: T, val source: DbScheduledRolloutTarget, val fv: DbFeatureValue, val ref: String?, val needsMatch: Boolean
  )

  /** what is to be there, and what each is there. Those the caller leaves out aren't in it, and what is wrong is added to [reasons] */
  internal fun <T> matched(
    targets: List<Matchable<T>>, to: DbEnvironment, matches: List<ScheduledRolloutMatch>, reasons: MutableList<ScheduledRolloutRefusalReason>
  ): List<Pair<T, String?>> {
    val needed = targets.filter { it.needsMatch }.map { it.source.id }.toSet()
    if (matches.any { it.targetId !in needed } || matches.distinctBy { it.targetId }.size != matches.size) {
      reasons.add(reason(ScheduledRolloutRefusalCode.INVALID, "There is a match for something that doesn't need one, or two for one thing"))
    }
    val answers = matches.associateBy { it.targetId }

    return targets.mapNotNull { target ->
      if (!target.needsMatch) return@mapNotNull Pair(target.target, target.ref)
      val answer = answers[target.source.id]
      if (answer == null) {
        reasons.add(reason(ScheduledRolloutRefusalCode.MATCH_NEEDED,
          "${target.source.featureValue.feature.key}: say what ${target.source.strategyName} is in ${to.name}, or leave it out", target.fv.id))
      }
      // whether it is there is checked with the rest
      answer?.strategyRef?.let { Pair(target.target, ScheduledRolloutConfiguration.ref(target.source.targetType, it)) }
    }
  }

  internal class Copied(
    val config: List<ScheduledRolloutFeatureValueConfig>, val links: UpstreamLinks, val reasons: List<ScheduledRolloutRefusalReason>
  )

  private companion object {
    /** the rest are the default value, and what an application or portfolio shares */
    val ownInEachEnvironment = setOf(ScheduledRolloutTargetType.FV_INLINE, ScheduledRolloutTargetType.FG_VALUE)
  }
}
