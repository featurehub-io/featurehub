package io.featurehub.db.api

import io.featurehub.mr.model.CopyScheduledRollout
import io.featurehub.mr.model.CreateScheduledRollout
import io.featurehub.mr.model.PullScheduledRollout
import io.featurehub.mr.model.ResumeScheduledRollout
import io.featurehub.mr.model.ScheduledRollout
import io.featurehub.mr.model.ScheduledRolloutCopyPreview
import io.featurehub.mr.model.ScheduledRolloutEditors
import io.featurehub.mr.model.ScheduledRolloutImpact
import io.featurehub.mr.model.ScheduledRolloutImpactRequest
import io.featurehub.mr.model.ScheduledRolloutLinks
import io.featurehub.mr.model.ScheduledRolloutLog
import io.featurehub.mr.model.ScheduledRolloutOwnerCheck
import io.featurehub.mr.model.ScheduledRolloutPeople
import io.featurehub.mr.model.ScheduledRolloutPositions
import io.featurehub.mr.model.ScheduledRolloutPreview
import io.featurehub.mr.model.ScheduledRolloutPreviewRequest
import io.featurehub.mr.model.ScheduledRolloutRefusalCode
import io.featurehub.mr.model.ScheduledRolloutRefusalReason
import io.featurehub.mr.model.ScheduledRolloutPullPreview
import io.featurehub.mr.model.ScheduledRolloutStepBack
import io.featurehub.mr.model.ScheduledRolloutStepBackPreview
import io.featurehub.mr.model.UpdateScheduledRollout
import java.time.Instant
import java.util.UUID

/**
 * Scheduled rollouts: changes to a set of feature values in one environment, made at set times.
 *
 * Each of these is for the person whose id is [UUID] `by`. They return null when there is no such thing, or that person
 * can't see it: anyone who can see an application can see its scheduled rollouts. They throw [NotAllowed] when the
 * person can see it but can't do this, and [Refused], with every reason, when it can't be done.
 */
interface ScheduledRolloutApi {
  class NotAllowed(message: String) : RuntimeException(message)

  /** nothing was changed */
  class Refused(val reasons: List<ScheduledRolloutRefusalReason>) :
    RuntimeException(reasons.joinToString("; ") { it.message }) {
    /** whether what was sent could never be right, rather than not being possible now */
    val invalid: Boolean get() = reasons.any { it.code in neverRight }

    companion object {
      private val neverRight = setOf(ScheduledRolloutRefusalCode.INVALID, ScheduledRolloutRefusalCode.LIMIT)
    }
  }

  fun list(environmentId: UUID, includeArchived: Boolean, by: UUID): List<ScheduledRollout>?
  fun listForFeature(environmentId: UUID, key: String, includeArchived: Boolean, by: UUID): List<ScheduledRollout>?

  /** those with a problem that [by] can edit */
  fun listProblems(by: UUID): List<ScheduledRollout>
  fun get(id: UUID, by: UUID): ScheduledRollout?

  /** makes a draft: nothing runs until it is enabled */
  fun create(environmentId: UUID, rollout: CreateScheduledRollout, by: UUID): ScheduledRollout?

  /** what a copy of it in an environment of its application would have. Null if [by] can't see both */
  fun previewCopy(id: UUID, environmentId: UUID, by: UUID): ScheduledRolloutCopyPreview?

  /** makes a draft that does the same in an environment of its application, and is linked to it */
  fun copy(id: UUID, copy: CopyScheduledRollout, by: UUID): ScheduledRollout?

  /** what it was copied from, and copies of it, that [by] can see */
  fun links(id: UUID, by: UUID): ScheduledRolloutLinks?

  /** what pulling the changes from the one it was copied from would do. Null if it isn't linked to one [by] can see */
  fun previewPull(id: UUID, by: UUID): ScheduledRolloutPullPreview?

  /** makes it do what the one it was copied from does, for the points it hasn't applied */
  fun pull(id: UUID, pull: PullScheduledRollout, by: UUID): ScheduledRollout?

  /** leaves the changes until the one it was copied from, at [upstreamRevision] now, changes again */
  fun skipPull(id: UUID, upstreamRevision: Long, by: UUID): ScheduledRollout?

  /** it can't pull changes any more, whether or not [by] can see what it was copied from */
  fun unlink(id: UUID, by: UUID): ScheduledRollout?

  /** Changes what it does, other than at points already applied. One that is running has to be paused first. */
  fun update(id: UUID, rollout: UpdateScheduledRollout, by: UUID): ScheduledRollout?

  /** each feature value as it would be after each point. Nothing is saved. */
  fun preview(request: ScheduledRolloutPreviewRequest, by: UUID): ScheduledRolloutPreview?

  /** what a change someone is about to make would take out of live scheduled rollouts */
  fun impact(environmentId: UUID, request: ScheduledRolloutImpactRequest, by: UUID): ScheduledRolloutImpact?

  /**
   * Whether deleting a shared strategy would take something away from any live scheduled rollout, wherever it is. Null if
   * the application, or portfolio, has no such strategy. Whoever asks has to be able to delete it: these don't check.
   */
  fun deletingApplicationStrategyAffects(applicationId: UUID, strategyId: UUID): Boolean?
  fun deletingPortfolioStrategyAffects(portfolioId: UUID, strategyId: UUID): Boolean?

  /**
   * Schedules it, in the name of [by]: they are its enabler, whose permissions are checked at every point. It carries on
   * in their name if someone else becomes its owner.
   */
  fun enable(id: UUID, version: Long, by: UUID): ScheduledRollout?

  /** back to a draft, if nothing has been applied */
  fun disable(id: UUID, version: Long, by: UUID): ScheduledRollout?
  fun pause(id: UUID, by: UUID): ScheduledRollout?
  fun resume(id: UUID, resume: ResumeScheduledRollout, by: UUID): ScheduledRollout?

  /** applies everything left as one change */
  fun finishNow(id: UUID, version: Long, by: UUID): ScheduledRollout?

  /** applies what was skipped at the points already reached */
  fun retry(id: UUID, version: Long, by: UUID): ScheduledRollout?
  fun cancel(id: UUID, by: UUID): ScheduledRollout?
  fun archive(id: UUID, by: UUID): ScheduledRollout?

  /** [by] becomes its owner */
  fun unarchive(id: UUID, by: UUID): ScheduledRollout?

  fun transfer(id: UUID, to: UUID, by: UUID): ScheduledRollout?

  /**
   * What [to] should know before they are made its owner: the permissions they lack, and whether it is going to pause
   * because its enabler lacks one. Nothing is changed. Anyone who can see it can ask about themselves.
   */
  fun checkOwner(id: UUID, to: UUID, by: UUID): ScheduledRolloutOwnerCheck?

  /** takes over from an owner who has been archived */
  fun takeOwnership(id: UUID, by: UUID): ScheduledRollout?

  /** takes over from an enabler who has been archived or has lost a permission */
  fun takeOverEnabler(id: UUID, by: UUID): ScheduledRollout?
  fun editors(id: UUID, by: UUID): ScheduledRolloutEditors?
  fun setEditors(id: UUID, editors: List<UUID>, by: UUID): ScheduledRolloutEditors?

  /**
   * The first few people [by] can choose as its owner or an editor, whose name or email has [filter] in it. They can
   * all see its environment. [searchesEveryone] is whether [by] may search for any of those: otherwise they are the ones
   * who share a group with [by] in the application, the portfolio's admins, and its editors. Those in [without] aren't
   * among them.
   */
  fun people(
    id: UUID, filter: String?, searchesEveryone: Boolean, without: Collection<UUID>, by: UUID
  ): ScheduledRolloutPeople?

  /** the points it can be stepped back to */
  fun positions(id: UUID, by: UUID): ScheduledRolloutPositions?
  fun previewStepBack(id: UUID, toAt: Instant?, by: UUID): ScheduledRolloutStepBackPreview?

  /** undoes the changes it made after a point, in the name of [by] */
  fun stepBack(id: UUID, stepBack: ScheduledRolloutStepBack, by: UUID): ScheduledRollout?
  fun log(id: UUID, by: UUID): ScheduledRolloutLog?
}

/**
 * For tests: runs a scheduled rollout's next point without waiting for its time.
 */
interface ScheduledRolloutTickNowApi {
  /** @return false if it has nothing left to run */
  fun tickNow(id: UUID): Boolean
}
