package io.featurehub.db.scheduledrollout

import io.featurehub.db.api.ScheduledRolloutApi
import io.featurehub.db.api.ScheduledRolloutApi.NotAllowed
import io.featurehub.db.api.ScheduledRolloutApi.Refused
import io.featurehub.db.api.ScheduledRolloutTickNowApi
import io.featurehub.db.model.DbApplication
import io.featurehub.db.model.DbEnvironment
import io.featurehub.db.model.DbFeatureValue
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.DbScheduledRollout
import io.featurehub.db.model.DbScheduledRolloutEditor
import io.featurehub.db.model.DbScheduledRolloutLog
import io.featurehub.db.model.DbScheduledRolloutOwnerHistory
import io.featurehub.db.model.DbScheduledRolloutUpstreamHistory
import io.featurehub.db.model.query.QDbApplicationRolloutStrategy
import io.featurehub.db.model.query.QDbFeatureValue
import io.featurehub.db.model.query.QDbPerson
import io.featurehub.db.model.query.QDbPortfolioRolloutStrategy
import io.featurehub.db.model.query.QDbScheduledRollout
import io.featurehub.db.model.query.QDbScheduledRolloutEditor
import io.featurehub.db.model.query.QDbScheduledRolloutFeatureValue
import io.featurehub.db.model.query.QDbScheduledRolloutLog
import io.featurehub.db.model.query.QDbScheduledRolloutStepBack
import io.featurehub.db.model.query.QDbScheduledRolloutTarget
import io.featurehub.db.model.query.QDbScheduledRolloutTick
import io.featurehub.db.services.Conversions
import io.featurehub.db.services.ScheduledRollouts
import io.featurehub.jersey.config.CacheJsonMapper
import io.featurehub.mr.model.CopyScheduledRollout
import io.featurehub.mr.model.CreateScheduledRollout
import io.featurehub.mr.model.PullScheduledRollout
import io.featurehub.mr.model.ResumeScheduledRollout
import io.featurehub.mr.model.ScheduledRollout
import io.featurehub.mr.model.ScheduledRolloutArchiveReason
import io.featurehub.mr.model.ScheduledRolloutCopyPreview
import io.featurehub.mr.model.ScheduledRolloutEditors
import io.featurehub.mr.model.ScheduledRolloutFeatureValueConfig
import io.featurehub.mr.model.ScheduledRolloutImpact
import io.featurehub.mr.model.ScheduledRolloutImpactRequest
import io.featurehub.mr.model.ScheduledRolloutImpactTarget
import io.featurehub.mr.model.ScheduledRolloutLinked
import io.featurehub.mr.model.ScheduledRolloutKeptPoint
import io.featurehub.mr.model.ScheduledRolloutLinks
import io.featurehub.mr.model.ScheduledRolloutLog
import io.featurehub.mr.model.ScheduledRolloutLogEntry
import io.featurehub.mr.model.ScheduledRolloutLogResult
import io.featurehub.mr.model.ScheduledRolloutOwnerCheck
import io.featurehub.mr.model.ScheduledRolloutPauseReason
import io.featurehub.mr.model.ScheduledRolloutPeople
import io.featurehub.mr.model.ScheduledRolloutPositions
import io.featurehub.mr.model.ScheduledRolloutPreview
import io.featurehub.mr.model.ScheduledRolloutPreviewRequest
import io.featurehub.mr.model.ScheduledRolloutProblemCode
import io.featurehub.mr.model.ScheduledRolloutPullPreview
import io.featurehub.mr.model.ScheduledRolloutRefusalCode
import io.featurehub.mr.model.ScheduledRolloutRefusalReason
import io.featurehub.mr.model.ScheduledRolloutStatus
import io.featurehub.mr.model.ScheduledRolloutStepBack
import io.featurehub.mr.model.ScheduledRolloutStepBackPreview
import io.featurehub.mr.model.ScheduledRolloutTargetState
import io.featurehub.mr.model.ScheduledRolloutTargetType
import io.featurehub.mr.model.ScheduledRolloutTickKind
import io.featurehub.mr.model.UpdateScheduledRollout
import jakarta.inject.Inject
import java.time.Instant
import java.util.UUID

class ScheduledRolloutSqlApi @Inject constructor(
  private val conversions: Conversions,
  private val permissions: ScheduledRolloutPermissions,
  private val configuration: ScheduledRolloutConfiguration,
  private val converter: ScheduledRolloutConverter,
  private val executor: ScheduledRolloutExecutor,
  private val stepBacks: ScheduledRolloutStepBacks,
  private val relocker: ScheduledRolloutRelocker,
  private val notices: ScheduledRolloutNotices,
  private val clock: ScheduledRolloutClock,
  private val copies: ScheduledRolloutCopies,
  private val pulls: ScheduledRolloutPulls,
) : ScheduledRolloutApi, ScheduledRolloutTickNowApi {

  // ---- reading

  private fun environment(id: UUID, by: UUID): DbEnvironment? = conversions.byEnvironment(id)?.takeIf {
    it.whenArchived == null && it.parentApplication.whenArchived == null && permissions.canView(it, by)
  }

  private fun find(id: UUID, by: UUID): DbScheduledRollout? = QDbScheduledRollout().id.eq(id)
    .organizationId.eq(conversions.organizationId()).findOne()
    ?.takeIf { permissions.canView(it.environment, by) }

  private fun person(id: UUID): DbPerson = QDbPerson().id.eq(id).findOne() ?: throw NotAllowed("There is no such person")

  override fun get(id: UUID, by: UUID): ScheduledRollout? = find(id, by)?.let { converter.toApi(it, by) }

  override fun list(environmentId: UUID, includeArchived: Boolean, by: UUID): List<ScheduledRollout>? {
    environment(environmentId, by) ?: return null
    return listed(QDbScheduledRollout().environment.id.eq(environmentId), includeArchived, by)
  }

  override fun listForFeature(environmentId: UUID, key: String, includeArchived: Boolean, by: UUID): List<ScheduledRollout>? {
    environment(environmentId, by) ?: return null
    val fv = QDbFeatureValue().environment.id.eq(environmentId).feature.key.eq(key).feature.whenArchived.isNull.findOne()
      ?: return null
    val ids = QDbScheduledRolloutFeatureValue().featureValue.id.eq(fv.id).findList().map { it.rollout.id }
    return if (ids.isEmpty()) listOf() else listed(QDbScheduledRollout().id.`in`(ids), includeArchived, by)
  }

  private fun listed(query: QDbScheduledRollout, includeArchived: Boolean, by: UUID): List<ScheduledRollout> =
    converter.toApi((if (includeArchived) query else query.archivedAt.isNull).orderBy().whenCreated.desc().findList(), by)

  override fun listProblems(by: UUID): List<ScheduledRollout> {
    val organisationId = conversions.organizationId()
    // a draft isn't told when its owner goes, nor is a live one until it is next looked after
    val gone = QDbPerson().id.`in`(QDbScheduledRollout().select(QDbScheduledRollout.Alias.owner.id)
      .organizationId.eq(organisationId).archivedAt.isNull.status.notIn(ended).query()).findList()
      .filter { !permissions.isActive(it, organisationId) }.map { it.id }
    val query = QDbScheduledRollout().organizationId.eq(organisationId).archivedAt.isNull
    val found = (if (gone.isEmpty()) query.problems.isNotNull else query.or().problems.isNotNull
      .and().status.notIn(ended).owner.id.`in`(gone).endAnd().endOr()).orderBy().whenCreated.desc().findList()
    // one that has ended can have been told that its owner went, which is no longer a problem
    return converter.toApi(found.filter { permissions.canEdit(it, by) }, by).filter { it.problems.isNotEmpty() }
  }

  override fun preview(request: ScheduledRolloutPreviewRequest, by: UUID): ScheduledRolloutPreview? {
    val environment = environment(request.environmentId, by) ?: return null
    return configuration.preview(configuration.check(request.featureValues, environment, null, clock.now()))
  }

  override fun impact(environmentId: UUID, request: ScheduledRolloutImpactRequest, by: UUID): ScheduledRolloutImpact? {
    val environment = environment(environmentId, by) ?: return null
    val proposed = request.featureValue

    fun losing(type: ScheduledRolloutTargetType, ref: String?, fvId: UUID, featureId: UUID): Boolean = when (type) {
      ScheduledRolloutTargetType.FV_DEFAULT -> false
      ScheduledRolloutTargetType.FV_INLINE ->
        proposed?.id == fvId && proposed.rolloutStrategies?.none { it.id == ref } ?: false
      ScheduledRolloutTargetType.FV_APP_LINK -> request.applicationStrategyId?.toString() == ref ||
        (proposed?.id == fvId && proposed.rolloutStrategyInstances?.none { it.strategyId?.toString() == ref } ?: false)
      ScheduledRolloutTargetType.FV_PORTFOLIO_LINK -> request.portfolioStrategyId?.toString() == ref ||
        (proposed?.id == fvId && proposed.portfolioStrategyInstances?.none { it.strategyId?.toString() == ref } ?: false)
      ScheduledRolloutTargetType.FG_VALUE -> request.featureGroupId?.toString() == ref &&
        request.featureIdsLeavingGroup?.contains(featureId) ?: true
    }

    fun lost(parts: ScheduledRolloutParts) = parts.targets.filter {
      it.state == ScheduledRolloutTargetState.OK &&
        losing(it.targetType, it.strategyRef, it.featureValue.id, it.featureValue.feature.id)
    }

    // a shared strategy is attached in other environments too, all of which deleting it takes it from. Only the ones
    // they can see are named, and they are only told whether there are any others
    val shared = request.applicationStrategyId != null || request.portfolioStrategyId != null
    val (visible, hidden) = QDbScheduledRolloutFeatureValue().live.isTrue.rollout.organizationId.eq(environment.parentApplication.portfolio.organization.id)
      .let { if (shared) it else it.rollout.environment.id.eq(environmentId) }.findList().map { it.rollout }.distinctBy { it.id }
      .partition { it.environment.id == environmentId || permissions.canView(it.environment, by) }
    // a strategy is only used where it belongs, so nothing is said of one that belongs to another application or portfolio
    fun shares(application: DbApplication) = if (request.applicationStrategyId != null) application.id == environment.parentApplication.id
      else application.portfolio.id == environment.parentApplication.portfolio.id

    return ScheduledRolloutImpact().others(hidden.any {
      shares(it.environment.parentApplication) && lost(ScheduledRolloutParts(it)).isNotEmpty()
    }).targets(visible.flatMap { rollout ->
      val parts = ScheduledRolloutParts(rollout)
      lost(parts).map {
        ScheduledRolloutImpactTarget().scheduledRolloutId(rollout.id).scheduledRolloutName(rollout.name)
          .environmentName(rollout.environment.name).applicationName(rollout.environment.parentApplication.name)
          .featureValueId(it.featureValue.id).featureKey(it.featureValue.feature.key).target(converter.toApi(it, parts))
      }
    })
  }

  override fun deletingApplicationStrategyAffects(applicationId: UUID, strategyId: UUID): Boolean? =
    if (QDbApplicationRolloutStrategy().id.eq(strategyId).application.id.eq(applicationId).whenArchived.isNull.exists())
      changed(ScheduledRolloutTargetType.FV_APP_LINK, strategyId) else null

  override fun deletingPortfolioStrategyAffects(portfolioId: UUID, strategyId: UUID): Boolean? =
    if (QDbPortfolioRolloutStrategy().id.eq(strategyId).portfolio.id.eq(portfolioId).whenArchived.isNull.exists())
      changed(ScheduledRolloutTargetType.FV_PORTFOLIO_LINK, strategyId) else null

  /** whether any live scheduled rollout changes that strategy */
  private fun changed(type: ScheduledRolloutTargetType, strategyId: UUID): Boolean =
    QDbScheduledRolloutTarget().targetType.eq(type).strategyRef.eq(strategyId.toString())
      .state.eq(ScheduledRolloutTargetState.OK).whenRemoved.isNull
      .rollout.organizationId.eq(conversions.organizationId())
      .rollout.id.`in`(QDbScheduledRolloutFeatureValue().select(QDbScheduledRolloutFeatureValue.Alias.rollout.id).live.isTrue.query())
      .exists()

  override fun log(id: UUID, by: UUID): ScheduledRolloutLog? {
    find(id, by) ?: return null
    val byTick = QDbScheduledRolloutLog().tick.rollout.id.eq(id).findList().groupBy { it.tick!!.id }
    val byStepBack = QDbScheduledRolloutLog().stepBack.rollout.id.eq(id).findList().groupBy { it.stepBack!!.id }

    val ticks = QDbScheduledRolloutTick().rollout.id.eq(id).firstClaimedAt.isNotNull.findList().map { tick ->
      Pair(tick.firstClaimedAt!!, ScheduledRolloutLogEntry().id(tick.id).stepBack(false).kind(tick.tickKind)
        .pointAt(converter.utc(tick.pointAt)).whenDone(converter.utc(tick.doneAt)).undoneAt(converter.utc(tick.undoneAt))
        .results(results(byTick[tick.id])))
    }
    val back = QDbScheduledRolloutStepBack().rollout.id.eq(id).who.fetch().findList().map { stepBack ->
      Pair(stepBack.whenStarted, ScheduledRolloutLogEntry().id(stepBack.id).stepBack(true)
        .pointAt(converter.utc(stepBack.toAt)).fromAt(converter.utc(stepBack.fromAt)).who(converter.person(stepBack.who))
        .whenDone(converter.utc(stepBack.whenFinished)).incomplete(stepBack.outcome == ScheduledRolloutStepBacks.INCOMPLETE)
        .results(results(byStepBack[stepBack.id])))
    }
    return ScheduledRolloutLog().entries((back + ticks).sortedByDescending { it.first }.map { it.second })
  }

  private fun results(rows: List<DbScheduledRolloutLog>?): List<ScheduledRolloutLogResult> =
    (rows ?: listOf()).sortedBy { it.whenLogged }.map {
      ScheduledRolloutLogResult().featureValueId(it.featureValueId).targetId(it.targetId).result(it.result)
        .message(it.message).version(it.fvVersion)
    }

  override fun positions(id: UUID, by: UUID): ScheduledRolloutPositions? = find(id, by)?.let { stepBacks.positions(it) }

  override fun previewStepBack(id: UUID, toAt: Instant?, by: UUID): ScheduledRolloutStepBackPreview? {
    val rollout = find(id, by) ?: return null
    requireEditor(rollout, by)
    return stepBacks.preview(rollout, toAt, person(by))
  }

  override fun stepBack(id: UUID, stepBack: ScheduledRolloutStepBack, by: UUID): ScheduledRollout? {
    val rollout = find(id, by) ?: return null
    requireEditor(rollout, by)
    stepBacks.run(rollout.id, stepBack, person(by))
    return after(rollout.id, by)
  }

  // ---- changing

  private fun requireEditor(rollout: DbScheduledRollout, by: UUID) {
    if (!permissions.canEdit(rollout, by)) throw NotAllowed("Only its owner, its editors and portfolio admins can do that")
  }

  /** what is left to do once a change has committed. It stands whether or not this works, and is tried again if not. */
  private fun after(id: UUID, by: UUID): ScheduledRollout {
    relocker.relock(id)
    notices.update(id, clock.now())
    return converter.toApi(QDbScheduledRollout().id.eq(id).findOne()!!, by)
  }

  private inner class Change(
    val rollout: DbScheduledRollout, val by: DbPerson, val now: Instant, val fvs: Map<UUID, DbFeatureValue>
  ) {
    val reasons = mutableListOf<ScheduledRolloutRefusalReason>()
    var parts = ScheduledRolloutParts(rollout)

    fun refuse(code: ScheduledRolloutRefusalCode, message: String) {
      reasons.add(reason(code, message))
    }

    fun check() {
      if (reasons.isNotEmpty()) throw Refused(reasons.distinct())
    }

    fun requireStatus(vararg allowed: ScheduledRolloutStatus) {
      if (rollout.archivedAt != null) refuse(ScheduledRolloutRefusalCode.STATUS, "It is archived")
      else if (rollout.status !in allowed) refuse(ScheduledRolloutRefusalCode.STATUS, "It is ${rollout.status.name.lowercase().replace('_', ' ')}")
      check()
    }

    fun requireVersion(version: Long) {
      if (rollout.version != version) refuse(ScheduledRolloutRefusalCode.VERSION, "It has changed since version $version")
      check()
    }

    fun relocks() = parts.unlocks.values.any { it.isRelockAtEnd }

    fun checkOverlap() = reasons.addAll(overlaps(rollout.id, fvs.keys))

    /** whether its changes can still be made in its enabler's name */
    fun checkEnabler() {
      val enabler = rollout.enabledBy
      if (enabler == null) refuse(ScheduledRolloutRefusalCode.ENABLER_ARCHIVED, "Nobody has it enabled")
      else reasons.addAll(permissions.carryOnProblems(rollout, enabler, relocks()))
    }

    /**
     * Whether the caller could make its changes themselves. They are made in its enabler's name, so nobody can have it
     * make one that they couldn't.
     */
    fun checkCaller(relocking: Boolean = false) = reasons.addAll(permissions.targetProblems(rollout, by, relocks() || relocking))

    fun checkCanRun() = reasons.addAll(configuration.problemsRunning(parts, fvs))

    fun history(role: String, from: DbPerson?, to: DbPerson?, why: String) = recordOwner(rollout, role, from, to, by, why, now)

    fun clear(vararg codes: ScheduledRolloutProblemCode) = ScheduledRollouts.clear(rollout, now, *codes)
  }

  /**
   * Makes a change to a scheduled rollout.
   *
   * @param lockFeatureValues for what depends on the feature values it covers staying as they are. They are locked before
   * it is, as everything does, and anyone else who wants to cover one of them waits for this
   * @param adding feature values it may not cover yet, to lock as well if they are in its environment
   * @param lockFirst the one it was copied from, if that has to stay as it is. An original is always locked before its copies
   */
  private fun change(
    id: UUID, by: UUID, editorsOnly: Boolean = true, lockFeatureValues: Boolean = false, adding: Collection<UUID> = listOf(),
    lockFirst: UUID? = null, work: Change.() -> Unit
  ): ScheduledRollout? {
    val existing = find(id, by) ?: return null
    // before anything is locked for them, and again once it is
    if (editorsOnly) requireEditor(existing, by)
    val found = retryingConflicts {
      inTransaction {
        val fvs = if (!lockFeatureValues) mapOf() else {
          val ids = QDbScheduledRolloutFeatureValue().rollout.id.eq(id).findList().map { it.featureValue.id }
          val added = if (adding.isEmpty()) listOf() else
            QDbFeatureValue().environment.id.eq(existing.environment.id).id.`in`(adding).findIds<UUID>()
          (ids + added).distinct().sorted().mapNotNull { QDbFeatureValue().id.eq(it).forUpdate().findOne() }.associateBy { it.id }
        }
        lockFirst?.let { ScheduledRollouts.lock(it) }
        val rollout = ScheduledRollouts.lock(id) ?: return@inTransaction false
        val caller = person(by)
        if (editorsOnly) requireEditor(rollout, by)
        val change = Change(rollout, caller, clock.now(), fvs)
        if (lockFeatureValues && change.parts.featureValues.any { it.featureValue.id !in fvs }) {
          // it was changed to cover something else before it was locked
          throw jakarta.persistence.OptimisticLockException("it now covers other feature values")
        }
        change.work()
        change.check()
        rollout.whoUpdated = caller
        rollout.save()
        true
      }
    }
    return if (found) after(id, by) else null
  }

  private fun recordOwner(
    rollout: DbScheduledRollout, role: String, from: DbPerson?, to: DbPerson?, by: DbPerson, why: String, now: Instant
  ) {
    DbScheduledRolloutOwnerHistory().apply {
      this.rollout = rollout
      roleType = role
      fromPerson = from
      toPerson = to
      byPerson = by
      reason = why
      whenChanged = now
    }.save()
  }

  /** the live scheduled rollouts that have any of these feature values, which are locked */
  private fun overlaps(rolloutId: UUID, fvIds: Collection<UUID>): List<ScheduledRolloutRefusalReason> {
    if (fvIds.isEmpty()) return listOf()
    return QDbScheduledRolloutFeatureValue().live.isTrue.featureValue.id.`in`(fvIds).rollout.id.ne(rolloutId)
      .rollout.fetch().featureValue.feature.fetch().findList().map {
        reason(ScheduledRolloutRefusalCode.OVERLAP, "${it.featureValue.feature.key} is already in scheduled rollout ${it.rollout.name}",
          it.featureValue.id).scheduledRolloutId(it.rollout.id).scheduledRolloutName(it.rollout.name)
      }
  }

  override fun create(environmentId: UUID, rollout: CreateScheduledRollout, by: UUID): ScheduledRollout? {
    val environment = environment(environmentId, by) ?: return null
    configuration.checkDetails(rollout.name, rollout.description, rollout.timeZone)
    val now = clock.now()
    val creator = person(by)
    val id = inTransaction {
      val checked = configuration.check(rollout.featureValues, environment, null, now)
      val created = newDraft(environment, rollout.name, rollout.description, rollout.timeZone, creator).apply { save() }
      configuration.save(created, checked, null, creator, now)
      recordOwner(created, OWNER, null, creator, creator, "CREATED", now)
      created.id
    }
    return after(id, by)
  }

  private fun newDraft(
    environment: DbEnvironment, name: String, description: String?, timeZone: String?, creator: DbPerson
  ) = DbScheduledRollout().apply {
    this.environment = environment
    organizationId = environment.parentApplication.portfolio.organization.id
    this.name = name.trim()
    this.description = description
    this.timeZone = timeZone ?: "UTC"
    status = ScheduledRolloutStatus.DRAFT
    owner = creator
    createdBy = creator
    whoUpdated = creator
  }

  /** somewhere [rollout] can be copied to: [by] can see it, and it is in the same application */
  private fun copyTo(rollout: DbScheduledRollout, environmentId: UUID, by: UUID): DbEnvironment? =
    environment(environmentId, by)?.takeIf { it.parentApplication.id == rollout.environment.parentApplication.id }

  override fun previewCopy(id: UUID, environmentId: UUID, by: UUID): ScheduledRolloutCopyPreview? {
    val rollout = find(id, by) ?: return null
    val to = copyTo(rollout, environmentId, by) ?: return null
    return copies.preview(ScheduledRolloutParts(rollout), to, by)
  }

  override fun copy(id: UUID, copy: CopyScheduledRollout, by: UUID): ScheduledRollout? {
    val to = find(id, by)?.let { copyTo(it, copy.environmentId, by) } ?: return null
    configuration.checkDetails(copy.name, copy.description, copy.timeZone)
    val creator = person(by)
    val now = clock.now()
    val created = retryingConflicts {
      inTransaction {
        // so that what is copied is one version of it
        val original = ScheduledRollouts.lock(id) ?: return@inTransaction null
        if (original.configRevision != copy.revision) {
          throw Refused(listOf(reason(ScheduledRolloutRefusalCode.VERSION, "What it does has changed since revision ${copy.revision}")))
        }
        val copied = copies.config(ScheduledRolloutParts(original), to, copy.matches ?: listOf(), copy.firstPointAt?.toInstant())
        if (copied.reasons.isNotEmpty()) throw Refused(copied.reasons)
        if (copied.config.isEmpty()) {
          throw Refused(listOf(reason(ScheduledRolloutRefusalCode.NOTHING_TO_DO, "Nothing in it can be copied to ${to.name}")))
        }

        val checked = configuration.check(copied.config, to, null, now)
        val draft = newDraft(to, copy.name, copy.description, copy.timeZone ?: original.timeZone, creator).apply {
          copiedFrom = original
          upstream = original
          upstreamRevision = original.configRevision
          save()
        }
        configuration.save(draft, checked, null, creator, now, copied.links)
        copies.editors(original, to, by).forEach { addEditor(draft, it, creator, now) }
        recordOwner(draft, OWNER, null, creator, creator, "COPIED", now)
        recordLink(draft, original, "LINKED", creator, now)
        draft.id
      }
    } ?: return null
    return after(created, by)
  }

  private fun recordLink(
    copy: DbScheduledRollout, original: DbScheduledRollout, action: String, by: DbPerson, now: Instant, what: Map<String, Any>? = null
  ) {
    DbScheduledRolloutUpstreamHistory().apply {
      rollout = copy
      upstream = original
      linkAction = action
      upstreamRevision = original.configRevision
      byPerson = by
      whenDone = now
      summary = what?.let { CacheJsonMapper.mapper.writeValueAsString(it) }
    }.save()
  }

  // ---- pulling changes from what it was copied from

  override fun links(id: UUID, by: UUID): ScheduledRolloutLinks? {
    val rollout = find(id, by) ?: return null
    return ScheduledRolloutLinks()
      .upstream(rollout.upstream?.let { original ->
        if (permissions.canView(original.environment, by)) converter.linked(original, rollout, original) else ScheduledRolloutLinked()
      })
      .copies(QDbScheduledRollout().upstream.id.eq(id).archivedAt.isNull.orderBy().whenCreated.asc().findList()
        .filter { permissions.canView(it.environment, by) }.map { converter.linked(it, it, rollout) })
  }

  /** what [rollout] can pull changes from: [by] can see it */
  private fun original(rollout: DbScheduledRollout, by: UUID): DbScheduledRollout? =
    rollout.upstream?.takeIf { permissions.canView(it.environment, by) }

  override fun previewPull(id: UUID, by: UUID): ScheduledRolloutPullPreview? {
    val rollout = find(id, by) ?: return null
    requireEditor(rollout, by)
    val original = original(rollout, by) ?: return null
    return pulls.preview(ScheduledRolloutParts(rollout), ScheduledRolloutParts(original))
  }

  /** to the caller it has changed, as it was linked when they looked at it */
  private fun Change.requireLinked(id: UUID) {
    if (rollout.upstream?.id != id) refuse(ScheduledRolloutRefusalCode.VERSION, "It isn't linked to the original any more")
    check()
  }

  /** the original, which is locked, if it is as the caller last saw it */
  private fun Change.requireOriginal(id: UUID, revision: Long): DbScheduledRollout {
    requireLinked(id)
    val original = ScheduledRollouts.lock(id)!!
    if (original.configRevision != revision) {
      refuse(ScheduledRolloutRefusalCode.VERSION, "What the original does has changed since revision $revision")
    }
    check()
    return original
  }

  override fun pull(id: UUID, pull: PullScheduledRollout, by: UUID): ScheduledRollout? {
    val copy = find(id, by) ?: return null
    val from = original(copy, by) ?: return null
    val adding = pulls.featureValues(ScheduledRolloutParts(copy), ScheduledRolloutParts(from))
    return change(id, by, lockFeatureValues = true, adding = adding, lockFirst = from.id) {
      // unlinking it changes its version too, which says less
      requireLinked(from.id)
      requireVersion(pull.version)
      if (pull.pause == true && rollout.status == ScheduledRolloutStatus.RUNNING) {
        // with the pull, so that nothing can change it in between, and it isn't left paused if it is refused
        ScheduledRollouts.pause(rollout, ScheduledRolloutPauseReason.USER, now)
      }
      requireStatus(*EDITABLE)
      val original = requireOriginal(from.id, pull.upstreamRevision)
      val pulled = pulls.config(parts, ScheduledRolloutParts(original), pull)
      reasons.addAll(pulled.reasons)
      if (pulled.reasons.isEmpty() && pulled.config.isEmpty()) {
        refuse(ScheduledRolloutRefusalCode.NOTHING_TO_DO, "Nothing in the original can be pulled to ${rollout.environment.name}")
      }
      check()

      configure(pulled.config, pulled.links)
      rollout.upstreamRevision = original.configRevision
      recordLink(rollout, original, "PULLED", this.by, now, pulled.summary)
    }
  }

  override fun skipPull(id: UUID, upstreamRevision: Long, by: UUID): ScheduledRollout? {
    val from = find(id, by)?.let { original(it, by) } ?: return null
    return change(id, by, lockFirst = from.id) {
      if (rollout.archivedAt != null) refuse(ScheduledRolloutRefusalCode.STATUS, "It is archived")
      val original = requireOriginal(from.id, upstreamRevision)
      if (!converter.hasChanges(rollout, original)) refuse(ScheduledRolloutRefusalCode.NOTHING_TO_DO, "There are no changes to skip")
      check()
      rollout.upstreamRevision = original.configRevision
      recordLink(rollout, original, "SKIPPED", this.by, now)
    }
  }

  override fun unlink(id: UUID, by: UUID): ScheduledRollout? = change(id, by) {
    if (rollout.archivedAt != null) refuse(ScheduledRolloutRefusalCode.STATUS, "It is archived")
    val original = rollout.upstream
    if (original == null) refuse(ScheduledRolloutRefusalCode.NOTHING_TO_DO, "It isn't linked to another scheduled rollout")
    check()
    rollout.upstream = null
    rollout.upstreamRevision = null
    recordLink(rollout, original!!, "SEVERED", this.by, now)
  }

  override fun update(id: UUID, rollout: UpdateScheduledRollout, by: UUID): ScheduledRollout? {
    configuration.checkDetails(rollout.name, rollout.description, rollout.timeZone)
    return change(id, by, lockFeatureValues = true, adding = rollout.featureValues.map { it.featureValueId }) {
      requireVersion(rollout.version)
      requireStatus(*EDITABLE)
      configure(rollout.featureValues, kept = rollout.points) {
        name = rollout.name.trim()
        description = rollout.description
        timeZone = rollout.timeZone ?: "UTC"
      }
    }
  }

  /** has it do something else, from here on */
  private fun Change.configure(
    config: List<ScheduledRolloutFeatureValueConfig>, links: UpstreamLinks? = null, kept: List<ScheduledRolloutKeptPoint>? = null,
    details: DbScheduledRollout.() -> Unit = {}
  ) {
    val before = parts
    val checked = configuration.check(config, rollout.environment, before, now)
    kept?.let { configuration.checkKept(it, before, checked) }
    rollout.details()
    val relocking = configuration.save(rollout, checked, before, by, now, links, kept)
    if (relocking) rollout.relockBy = by
    parts = ScheduledRolloutParts(rollout)
    rollout.runRevision += 1

    if (rollout.status != ScheduledRolloutStatus.DRAFT) {
      checkCaller(relocking)
      checkCanRun()
    }
    if (ScheduledRollouts.isLive(rollout)) {
      reasons.addAll(overlaps(rollout.id, parts.featureValues.map { it.featureValue.id }))
      val covered = before.featureValues.map { it.featureValue.id }.toSet()
      val relocked = before.unlocks.values.filter { it.isRelockAtEnd }.map { it.featureValue.id }.toSet()
      // one that is paused for a lost permission can still be changed to need less
      if (parts.featureValues.any { it.featureValue.id !in covered } ||
        parts.unlocks.values.any { it.isRelockAtEnd && it.featureValue.id !in relocked }) checkEnabler()
      clear(ScheduledRolloutProblemCode.ENDED_WHILE_PAUSED)
      ScheduledRolloutTicks.rewrite(rollout, parts, now)
    }
  }

  override fun enable(id: UUID, version: Long, by: UUID): ScheduledRollout? = change(id, by, lockFeatureValues = true) {
    requireVersion(version)
    requireStatus(ScheduledRolloutStatus.DRAFT)

    parts.points.filter { it.isBefore(now.plus(ScheduledRolloutConfiguration.NOTICE)) }.forEach {
      refuse(ScheduledRolloutRefusalCode.POINT_IN_PAST, "$it isn't at least a minute from now")
    }
    reasons.addAll(permissions.enablerProblems(rollout, this.by, relocks()))
    checkCanRun()
    checkOverlap()
    check()

    rollout.status = ScheduledRolloutStatus.SCHEDULED
    rollout.enabledAt = now
    rollout.enabledBy = this.by
    rollout.runRevision += 1
    ScheduledRollouts.updateLive(rollout)
    ScheduledRolloutTicks.rewrite(rollout, parts, now)
    history(ENABLER, null, this.by, "ENABLED")
  }

  override fun disable(id: UUID, version: Long, by: UUID): ScheduledRollout? = change(id, by) {
    requireVersion(version)
    requireStatus(ScheduledRolloutStatus.SCHEDULED)
    if (rollout.positionAt != null) refuse(ScheduledRolloutRefusalCode.STATUS, "It has already changed something")
    check()

    QDbScheduledRolloutLog().tick.rollout.id.eq(id).delete()
    QDbScheduledRolloutTick().rollout.id.eq(id).delete()
    history(ENABLER, rollout.enabledBy, null, "DISABLED")
    rollout.status = ScheduledRolloutStatus.DRAFT
    rollout.enabledAt = null
    rollout.enabledBy = null
    rollout.runRevision += 1
    ScheduledRollouts.clear(rollout, now) { true }
    ScheduledRollouts.updateLive(rollout)
  }

  override fun pause(id: UUID, by: UUID): ScheduledRollout? = change(id, by) {
    requireStatus(ScheduledRolloutStatus.RUNNING)
    ScheduledRollouts.pause(rollout, ScheduledRolloutPauseReason.USER, now)
  }

  /** what has to be so for someone to have its changes carry on being made */
  private fun Change.checkCanCarryOn() {
    checkCaller()
    checkEnabler()
    checkCanRun()
    // it could only overlap if it was cancelled, or was completed and has been stepped back
    checkOverlap()
  }

  override fun resume(id: UUID, resume: ResumeScheduledRollout, by: UUID): ScheduledRollout? =
    change(id, by, lockFeatureValues = true) {
      requireVersion(resume.version)
      requireStatus(ScheduledRolloutStatus.PAUSED, ScheduledRolloutStatus.CANCELLED)
      checkCanCarryOn()

      val overdue = parts.pointsLeft.filter { !it.isAfter(now) }
      if (overdue.isNotEmpty()) {
        if (rollout.pauseReason == ScheduledRolloutPauseReason.STEPPED_BACK) {
          refuse(ScheduledRolloutRefusalCode.POINT_IN_PAST,
            "It was stepped back, so catching up would make the same changes again. Change the points that have passed first")
        } else if (resume.catchUp != true) {
          refuse(ScheduledRolloutRefusalCode.NEEDS_CATCH_UP, "${overdue.size} points have passed. Catch up, or change them first")
        }
      }
      val nothingLeft = parts.pointsLeft.isEmpty()
      if (nothingLeft && parts.outstanding().isNotEmpty()) {
        refuse(ScheduledRolloutRefusalCode.NOTHING_TO_DO, "There are no more points. Retry what was skipped")
      }
      check()

      rollout.status = if (rollout.positionAt == null) ScheduledRolloutStatus.SCHEDULED else ScheduledRolloutStatus.RUNNING
      rollout.pauseReason = null
      rollout.pausedAt = null
      rollout.cancelledAt = null
      rollout.relockBy = null
      rollout.runRevision += 1
      clear(ScheduledRolloutProblemCode.MISSED_TICKS, ScheduledRolloutProblemCode.ENDED_WHILE_PAUSED,
        ScheduledRolloutProblemCode.NO_PERMISSION, ScheduledRolloutProblemCode.ENABLER_ARCHIVED,
        ScheduledRolloutProblemCode.FEATURE_ARCHIVED, ScheduledRolloutProblemCode.RELOCK_FAILED)
      ScheduledRollouts.updateLive(rollout)
      if (nothingLeft) {
        executor.end(rollout, parts, now)
      } else {
        ScheduledRolloutTicks.rewrite(rollout, parts, now)
        overdue.lastOrNull()?.let { ScheduledRolloutTicks.add(rollout, it, now, ScheduledRolloutTickKind.CATCH_UP) }
      }
    }

  override fun finishNow(id: UUID, version: Long, by: UUID): ScheduledRollout? = change(id, by, lockFeatureValues = true) {
    requireVersion(version)
    requireStatus(ScheduledRolloutStatus.PAUSED)
    checkCanCarryOn()
    val last = parts.lastPoint
    if (last == null || parts.pointsLeft.isEmpty()) {
      refuse(ScheduledRolloutRefusalCode.NOTHING_TO_DO, "There are no more points")
    }
    if (ScheduledRolloutTicks.isRunning(id)) refuse(ScheduledRolloutRefusalCode.STATUS, "A point is still being applied. Try again shortly")
    check()

    ScheduledRollouts.deleteTicksToCome(rollout)
    rollout.runRevision += 1
    clear(ScheduledRolloutProblemCode.MISSED_TICKS, ScheduledRolloutProblemCode.NO_PERMISSION,
      ScheduledRolloutProblemCode.ENABLER_ARCHIVED, ScheduledRolloutProblemCode.FEATURE_ARCHIVED)
    ScheduledRolloutTicks.add(rollout, last!!, now, ScheduledRolloutTickKind.FINISH_NOW)
  }

  override fun retry(id: UUID, version: Long, by: UUID): ScheduledRollout? = change(id, by, lockFeatureValues = true) {
    requireVersion(version)
    requireStatus(ScheduledRolloutStatus.RUNNING, ScheduledRolloutStatus.PAUSED)
    val behind = parts.outstanding().map { it.featureValue.id }
    if (behind.isEmpty()) refuse(ScheduledRolloutRefusalCode.NOTHING_TO_DO, "Nothing was skipped")
    checkCaller()
    checkEnabler()
    // the others aren't changed by this
    reasons.addAll(configuration.problemsRunning(parts, fvs.filterKeys { it in behind }))
    checkOverlap()
    if (ScheduledRolloutTicks.isRunning(id)) refuse(ScheduledRolloutRefusalCode.STATUS, "A point is still being applied. Try again shortly")
    check()

    ScheduledRolloutTicks.add(rollout, rollout.positionAt!!, now, ScheduledRolloutTickKind.RETRY)
  }

  override fun cancel(id: UUID, by: UUID): ScheduledRollout? = change(id, by) {
    requireStatus(ScheduledRolloutStatus.SCHEDULED, ScheduledRolloutStatus.RUNNING, ScheduledRolloutStatus.PAUSED,
      ScheduledRolloutStatus.STEP_BACK_INCOMPLETE)
    ScheduledRollouts.cancel(rollout, this.by, now)
  }

  override fun archive(id: UUID, by: UUID): ScheduledRollout? = change(id, by) {
    requireStatus(ScheduledRolloutStatus.COMPLETED, ScheduledRolloutStatus.CANCELLED)
    ScheduledRollouts.archive(rollout, ScheduledRolloutArchiveReason.USER, now)
  }

  override fun unarchive(id: UUID, by: UUID): ScheduledRollout? = change(id, by, lockFeatureValues = true) {
    if (rollout.archivedAt == null) refuse(ScheduledRolloutRefusalCode.STATUS, "It isn't archived")
    if (rollout.environment.whenArchived != null || rollout.environment.parentApplication.whenArchived != null) {
      refuse(ScheduledRolloutRefusalCode.STATUS, "Its application or environment is archived")
    }
    reasons.addAll(permissions.targetProblems(rollout, this.by, relocks()))

    rollout.archivedAt = null
    rollout.archiveReason = null
    rollout.unarchivedAt = now
    if (ScheduledRollouts.isLive(rollout)) checkOverlap()
    check()
    ScheduledRollouts.updateLive(rollout)
    rollout.noticesDue = now
    changeOwner(this.by, "UNARCHIVED")
  }

  // ---- who looks after it

  private fun Change.changeOwner(to: DbPerson, why: String) {
    clear(ScheduledRolloutProblemCode.OWNER_ARCHIVED)
    rollout.noticesDue = now
    if (rollout.owner.id == to.id) return
    history(OWNER, rollout.owner, to, why)
    rollout.owner = to
  }

  override fun transfer(id: UUID, to: UUID, by: UUID): ScheduledRollout? = change(id, by, editorsOnly = false) {
    requireOwner(rollout, by)
    changeOwner(viewer(rollout, to), ScheduledRolloutNotices.TRANSFER)
  }

  private fun requireOwner(rollout: DbScheduledRollout, by: UUID) {
    if (rollout.owner.id != by && !permissions.isAdmin(rollout.environment.parentApplication.id, by)) {
      throw NotAllowed("Only its owner and portfolio admins can do that")
    }
  }

  override fun checkOwner(id: UUID, to: UUID, by: UUID): ScheduledRolloutOwnerCheck? {
    val rollout = find(id, by) ?: return null
    if (to != by) requireOwner(rollout, by)
    return permissions.checkOwner(rollout, viewer(rollout, to))
  }

  private fun viewer(rollout: DbScheduledRollout, id: UUID): DbPerson = QDbPerson().id.eq(id).findOne()?.takeIf {
    permissions.isActive(it, rollout.organizationId) && permissions.canView(rollout.environment, id)
  } ?: throw Refused(listOf(reason(ScheduledRolloutRefusalCode.INVALID, "$id is not someone who can see the environment")))

  override fun takeOwnership(id: UUID, by: UUID): ScheduledRollout? = change(id, by, editorsOnly = false) {
    if (permissions.isActive(rollout.owner, rollout.organizationId)) {
      refuse(ScheduledRolloutRefusalCode.STATUS, "Its owner is still active")
    }
    reasons.addAll(permissions.targetProblems(rollout, this.by, relocks()))
    check()
    changeOwner(this.by, "TAKEOVER_ARCHIVED_OWNER")
  }

  override fun takeOverEnabler(id: UUID, by: UUID): ScheduledRollout? = change(id, by) {
    requireStatus(ScheduledRolloutStatus.PAUSED)
    if (rollout.pauseReason != ScheduledRolloutPauseReason.ENABLER_ARCHIVED &&
      rollout.pauseReason != ScheduledRolloutPauseReason.NO_PERMISSION) {
      refuse(ScheduledRolloutRefusalCode.STATUS, "Whoever enabled it can still make its changes")
    }
    reasons.addAll(permissions.enablerProblems(rollout, this.by, relocks()))
    check()

    history(ENABLER, rollout.enabledBy, this.by, "TAKEOVER_ENABLER")
    rollout.enabledBy = this.by
    rollout.pauseReason = ScheduledRolloutPauseReason.USER
    rollout.runRevision += 1
    rollout.noticesDue = now
    clear(ScheduledRolloutProblemCode.ENABLER_ARCHIVED, ScheduledRolloutProblemCode.NO_PERMISSION)
  }

  override fun editors(id: UUID, by: UUID): ScheduledRolloutEditors? {
    find(id, by) ?: return null
    return ScheduledRolloutEditors().editors(QDbScheduledRolloutEditor().rollout.id.eq(id).person.fetch().findList()
      .map { converter.anemic(it.person) }.sortedBy { it.name })
  }

  private fun addEditor(rollout: DbScheduledRollout, editor: DbPerson, by: DbPerson, now: Instant) {
    DbScheduledRolloutEditor().apply {
      this.rollout = rollout
      person = editor
      addedBy = by
      whenAdded = now
    }.save()
  }

  override fun setEditors(id: UUID, editors: List<UUID>, by: UUID): ScheduledRolloutEditors? {
    change(id, by, editorsOnly = false) {
      if (rollout.owner.id != by) throw NotAllowed("Only its owner can say who its editors are")
      val current = QDbScheduledRolloutEditor().rollout.id.eq(id).findList()
      current.filter { it.person.id !in editors }.forEach { it.delete() }
      (editors.toSet() - current.map { it.person.id }.toSet()).forEach { personId ->
        addEditor(rollout, viewer(rollout, personId), this.by, now)
      }
      rollout.noticesDue = now
    } ?: return null
    return editors(id, by)
  }

  override fun people(
    id: UUID, filter: String?, searchesEveryone: Boolean, without: Collection<UUID>, by: UUID
  ): ScheduledRolloutPeople? {
    val rollout = find(id, by) ?: return null
    requireOwner(rollout, by)
    return ScheduledRolloutPeople().people(
      permissions.choosable(rollout, filter?.trim() ?: "", searchesEveryone, without, by).take(MOST_PEOPLE)
        .map { converter.anemic(it) }.toList())
  }

  // ---- for tests

  override fun tickNow(id: UUID): Boolean {
    val rollout = QDbScheduledRollout().id.eq(id).organizationId.eq(conversions.organizationId()).findOne() ?: return false
    val next = QDbScheduledRolloutTick().rollout.id.eq(id).doneAt.isNull.orderBy().fireAt.asc().setMaxRows(1).findOne()
      ?: return false
    QDbScheduledRolloutTick().id.eq(next.id).asUpdate().set("fireAt", clock.now()).update()
    return executor.run(next.id, rollout.organizationId)
  }

  companion object {
    private const val MOST_PEOPLE = 10
    private const val OWNER = ScheduledRolloutNotices.OWNER
    private const val ENABLER = "ENABLER"

    private val ended = setOf(ScheduledRolloutStatus.COMPLETED, ScheduledRolloutStatus.CANCELLED)

    /** when what it does can be changed */
    private val EDITABLE = arrayOf(ScheduledRolloutStatus.DRAFT, ScheduledRolloutStatus.SCHEDULED, ScheduledRolloutStatus.PAUSED,
      ScheduledRolloutStatus.CANCELLED)
  }
}
