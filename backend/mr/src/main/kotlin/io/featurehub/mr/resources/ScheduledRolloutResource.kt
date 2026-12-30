package io.featurehub.mr.resources

import io.featurehub.db.api.GroupApi
import io.featurehub.db.api.ScheduledRolloutApi
import io.featurehub.db.api.ScheduledRolloutTickNowApi
import io.featurehub.mr.api.ScheduledRolloutServiceDelegate
import io.featurehub.mr.api.SessionOnly
import io.featurehub.mr.auth.AuthManagerService
import io.featurehub.mr.model.CopyScheduledRollout
import io.featurehub.mr.model.CreateScheduledRollout
import io.featurehub.mr.model.PullScheduledRollout
import io.featurehub.mr.model.ResumeScheduledRollout
import io.featurehub.mr.model.ScheduledRollout
import io.featurehub.mr.model.ScheduledRolloutCopyPreview
import io.featurehub.mr.model.ScheduledRolloutCopyTo
import io.featurehub.mr.model.ScheduledRolloutEditors
import io.featurehub.mr.model.ScheduledRolloutImpact
import io.featurehub.mr.model.ScheduledRolloutImpactRequest
import io.featurehub.mr.model.ScheduledRolloutList
import io.featurehub.mr.model.ScheduledRolloutLinks
import io.featurehub.mr.model.ScheduledRolloutLog
import io.featurehub.mr.model.ScheduledRolloutOwner
import io.featurehub.mr.model.ScheduledRolloutOwnerCheck
import io.featurehub.mr.model.ScheduledRolloutPeople
import io.featurehub.mr.model.ScheduledRolloutPositions
import io.featurehub.mr.model.ScheduledRolloutPreview
import io.featurehub.mr.model.ScheduledRolloutPreviewRequest
import io.featurehub.mr.model.ScheduledRolloutRefusal
import io.featurehub.mr.model.ScheduledRolloutRefusalCode
import io.featurehub.mr.model.ScheduledRolloutRefusalReason
import io.featurehub.mr.model.ScheduledRolloutPullPreview
import io.featurehub.mr.model.ScheduledRolloutStepBack
import io.featurehub.mr.model.ScheduledRolloutStepBackPreview
import io.featurehub.mr.model.ScheduledRolloutStepBackTo
import io.featurehub.mr.model.ScheduledRolloutVersion
import io.featurehub.mr.model.ScheduledRolloutsAffected
import io.featurehub.mr.model.SkipScheduledRolloutPull
import io.featurehub.mr.model.UpdateScheduledRollout
import io.featurehub.mr.model.UpdateScheduledRolloutEditors
import io.featurehub.mr.utils.ApplicationUtils
import io.featurehub.mr.utils.PortfolioAuthUtils
import io.featurehub.utils.FallbackPropertyConfig
import jakarta.inject.Inject
import jakarta.persistence.OptimisticLockException
import jakarta.ws.rs.ForbiddenException
import jakarta.ws.rs.NotFoundException
import jakarta.ws.rs.POST
import jakarta.ws.rs.Path
import jakarta.ws.rs.PathParam
import jakarta.ws.rs.WebApplicationException
import jakarta.ws.rs.core.Context
import jakarta.ws.rs.core.MediaType
import jakarta.ws.rs.core.Response
import jakarta.ws.rs.core.SecurityContext
import java.util.UUID

/** Who may do what is for [ScheduledRolloutApi] to say: this says it in HTTP. */
class ScheduledRolloutResource @Inject constructor(
  private val authManager: AuthManagerService,
  private val api: ScheduledRolloutApi,
  private val groupApi: GroupApi,
  private val applicationUtils: ApplicationUtils,
  private val portfolioAuthUtils: PortfolioAuthUtils,
) : ScheduledRolloutServiceDelegate {
  private fun <T : Any> asked(securityContext: SecurityContext, work: (by: UUID) -> T?): T {
    val by = authManager.who(securityContext)
    return try {
      work(by) ?: throw NotFoundException()
    } catch (e: ScheduledRolloutApi.NotAllowed) {
      throw ForbiddenException(e.message)
    } catch (e: ScheduledRolloutApi.Refused) {
      throw refused(if (e.invalid) Response.Status.BAD_REQUEST else Response.Status.CONFLICT, e.reasons)
    } catch (e: OptimisticLockException) {
      throw refused(Response.Status.CONFLICT, listOf(ScheduledRolloutRefusalReason().code(ScheduledRolloutRefusalCode.VERSION)
        .message("Someone else was changing it")))
    }
  }

  private fun refused(status: Response.Status, reasons: List<ScheduledRolloutRefusalReason>) = WebApplicationException(
    Response.status(status).type(MediaType.APPLICATION_JSON).entity(ScheduledRolloutRefusal().reasons(reasons)).build())

  override fun listScheduledRollouts(
    eid: UUID, holder: ScheduledRolloutServiceDelegate.ListScheduledRolloutsHolder, securityContext: SecurityContext
  ): ScheduledRolloutList = asked(securityContext) { by ->
    api.list(eid, holder.includeArchived == true, by)?.let { ScheduledRolloutList().scheduledRollouts(it) }
  }

  override fun listScheduledRolloutsForFeature(
    eid: UUID, key: String, holder: ScheduledRolloutServiceDelegate.ListScheduledRolloutsForFeatureHolder,
    securityContext: SecurityContext
  ): ScheduledRolloutList = asked(securityContext) { by ->
    api.listForFeature(eid, key, holder.includeArchived == true, by)?.let { ScheduledRolloutList().scheduledRollouts(it) }
  }

  override fun listScheduledRolloutProblems(securityContext: SecurityContext): ScheduledRolloutList =
    asked(securityContext) { by -> ScheduledRolloutList().scheduledRollouts(api.listProblems(by)) }

  override fun createScheduledRollout(
    eid: UUID, createScheduledRollout: CreateScheduledRollout, securityContext: SecurityContext
  ): ScheduledRollout = asked(securityContext) { by -> api.create(eid, createScheduledRollout, by) }

  override fun getScheduledRollout(id: UUID, securityContext: SecurityContext): ScheduledRollout =
    asked(securityContext) { by -> api.get(id, by) }

  override fun updateScheduledRollout(
    id: UUID, updateScheduledRollout: UpdateScheduledRollout, securityContext: SecurityContext
  ): ScheduledRollout = asked(securityContext) { by -> api.update(id, updateScheduledRollout, by) }

  override fun previewScheduledRolloutCopy(
    id: UUID, scheduledRolloutCopyTo: ScheduledRolloutCopyTo, securityContext: SecurityContext
  ): ScheduledRolloutCopyPreview = asked(securityContext) { by -> api.previewCopy(id, scheduledRolloutCopyTo.environmentId, by) }

  override fun copyScheduledRollout(id: UUID, copyScheduledRollout: CopyScheduledRollout, securityContext: SecurityContext) =
    asked(securityContext) { by -> api.copy(id, copyScheduledRollout, by) }

  override fun getScheduledRolloutLinks(id: UUID, securityContext: SecurityContext): ScheduledRolloutLinks =
    asked(securityContext) { by -> api.links(id, by) }

  override fun previewScheduledRolloutPull(id: UUID, securityContext: SecurityContext): ScheduledRolloutPullPreview =
    asked(securityContext) { by -> api.previewPull(id, by) }

  override fun pullScheduledRollout(id: UUID, pullScheduledRollout: PullScheduledRollout, securityContext: SecurityContext) =
    asked(securityContext) { by -> api.pull(id, pullScheduledRollout, by) }

  override fun skipScheduledRolloutPull(id: UUID, skipScheduledRolloutPull: SkipScheduledRolloutPull, securityContext: SecurityContext) =
    asked(securityContext) { by -> api.skipPull(id, skipScheduledRolloutPull.upstreamRevision, by) }

  override fun unlinkScheduledRollout(id: UUID, securityContext: SecurityContext) =
    asked(securityContext) { by -> api.unlink(id, by) }

  override fun previewScheduledRollout(
    scheduledRolloutPreviewRequest: ScheduledRolloutPreviewRequest, securityContext: SecurityContext
  ): ScheduledRolloutPreview = asked(securityContext) { by -> api.preview(scheduledRolloutPreviewRequest, by) }

  override fun scheduledRolloutImpact(
    eid: UUID, scheduledRolloutImpactRequest: ScheduledRolloutImpactRequest, securityContext: SecurityContext
  ): ScheduledRolloutImpact = asked(securityContext) { by -> api.impact(eid, scheduledRolloutImpactRequest, by) }

  /** for whoever can delete it, whatever they can see */
  override fun applicationStrategyScheduledRollouts(
    appId: UUID, appStrategyId: UUID, securityContext: SecurityContext
  ): ScheduledRolloutsAffected {
    applicationUtils.applicationStrategyDelete(securityContext, appId)
    return affected(api.deletingApplicationStrategyAffects(appId, appStrategyId))
  }

  override fun portfolioStrategyScheduledRollouts(
    portfolioId: UUID, portfolioStrategyId: UUID, securityContext: SecurityContext
  ): ScheduledRolloutsAffected {
    portfolioAuthUtils.portfolioStrategyDelete(securityContext, portfolioId)
    return affected(api.deletingPortfolioStrategyAffects(portfolioId, portfolioStrategyId))
  }

  private fun affected(affected: Boolean?) = ScheduledRolloutsAffected().affected(affected ?: throw NotFoundException())

  override fun enableScheduledRollout(id: UUID, scheduledRolloutVersion: ScheduledRolloutVersion, securityContext: SecurityContext) =
    asked(securityContext) { by -> api.enable(id, scheduledRolloutVersion.version, by) }

  override fun disableScheduledRollout(id: UUID, scheduledRolloutVersion: ScheduledRolloutVersion, securityContext: SecurityContext) =
    asked(securityContext) { by -> api.disable(id, scheduledRolloutVersion.version, by) }

  override fun pauseScheduledRollout(id: UUID, securityContext: SecurityContext): ScheduledRollout =
    asked(securityContext) { by -> api.pause(id, by) }

  override fun resumeScheduledRollout(id: UUID, resumeScheduledRollout: ResumeScheduledRollout, securityContext: SecurityContext) =
    asked(securityContext) { by -> api.resume(id, resumeScheduledRollout, by) }

  override fun finishScheduledRolloutNow(id: UUID, scheduledRolloutVersion: ScheduledRolloutVersion, securityContext: SecurityContext) =
    asked(securityContext) { by -> api.finishNow(id, scheduledRolloutVersion.version, by) }

  override fun retryScheduledRollout(id: UUID, scheduledRolloutVersion: ScheduledRolloutVersion, securityContext: SecurityContext) =
    asked(securityContext) { by -> api.retry(id, scheduledRolloutVersion.version, by) }

  override fun cancelScheduledRollout(id: UUID, securityContext: SecurityContext): ScheduledRollout =
    asked(securityContext) { by -> api.cancel(id, by) }

  override fun archiveScheduledRollout(id: UUID, securityContext: SecurityContext): ScheduledRollout =
    asked(securityContext) { by -> api.archive(id, by) }

  override fun unarchiveScheduledRollout(id: UUID, securityContext: SecurityContext): ScheduledRollout =
    asked(securityContext) { by -> api.unarchive(id, by) }

  override fun transferScheduledRollout(id: UUID, scheduledRolloutOwner: ScheduledRolloutOwner, securityContext: SecurityContext) =
    asked(securityContext) { by -> api.transfer(id, scheduledRolloutOwner.personId, by) }

  override fun checkScheduledRolloutOwner(
    id: UUID, scheduledRolloutOwner: ScheduledRolloutOwner, securityContext: SecurityContext
  ): ScheduledRolloutOwnerCheck = asked(securityContext) { by -> api.checkOwner(id, scheduledRolloutOwner.personId, by) }

  override fun takeScheduledRolloutOwnership(id: UUID, securityContext: SecurityContext): ScheduledRollout =
    asked(securityContext) { by -> api.takeOwnership(id, by) }

  override fun takeOverScheduledRolloutEnabler(id: UUID, securityContext: SecurityContext): ScheduledRollout =
    asked(securityContext) { by -> api.takeOverEnabler(id, by) }

  override fun getScheduledRolloutEditors(id: UUID, securityContext: SecurityContext): ScheduledRolloutEditors =
    asked(securityContext) { by -> api.editors(id, by) }

  override fun findScheduledRolloutPeople(
    id: UUID, holder: ScheduledRolloutServiceDelegate.FindScheduledRolloutPeopleHolder, securityContext: SecurityContext
  ): ScheduledRolloutPeople = asked(securityContext) { by ->
    // as it is for GET /mr-api/person
    val searchesEveryone = authManager.isAnyAdmin(by) || groupApi.isGroupMemberManagerInAnyPortfolio(by)
    api.people(id, holder.filter, searchesEveryone, holder.without ?: listOf(), by)
  }

  override fun setScheduledRolloutEditors(
    id: UUID, updateScheduledRolloutEditors: UpdateScheduledRolloutEditors, securityContext: SecurityContext
  ): ScheduledRolloutEditors = asked(securityContext) { by -> api.setEditors(id, updateScheduledRolloutEditors.editors, by) }

  override fun getScheduledRolloutPositions(id: UUID, securityContext: SecurityContext): ScheduledRolloutPositions =
    asked(securityContext) { by -> api.positions(id, by) }

  override fun previewScheduledRolloutStepBack(
    id: UUID, scheduledRolloutStepBackTo: ScheduledRolloutStepBackTo, securityContext: SecurityContext
  ): ScheduledRolloutStepBackPreview =
    asked(securityContext) { by -> api.previewStepBack(id, scheduledRolloutStepBackTo.toAt?.toInstant(), by) }

  override fun stepBackScheduledRollout(id: UUID, scheduledRolloutStepBack: ScheduledRolloutStepBack, securityContext: SecurityContext) =
    asked(securityContext) { by -> api.stepBack(id, scheduledRolloutStepBack, by) }

  override fun getScheduledRolloutLog(id: UUID, securityContext: SecurityContext): ScheduledRolloutLog =
    asked(securityContext) { by -> api.log(id, by) }
}

/**
 * For tests: runs a scheduled rollout's next point now. It isn't there at all unless a server is told to have it, and
 * then only for a superuser.
 */
@Path("/mr-api/test/scheduled-rollout/{id}/tick-now")
class ScheduledRolloutTickNowResource @Inject constructor(
  private val authManager: AuthManagerService,
  private val api: ScheduledRolloutTickNowApi,
) {
  @POST
  @SessionOnly
  fun tickNow(@PathParam("id") id: UUID, @Context securityContext: SecurityContext): Response {
    if (!authManager.isOrgAdmin(authManager.from(securityContext))) throw ForbiddenException()
    return Response.status(if (api.tickNow(id)) Response.Status.NO_CONTENT else Response.Status.CONFLICT).build()
  }

  companion object {
    const val PROPERTY = "mr.scheduled-rollout.test-tick-now"
    val enabled: Boolean get() = FallbackPropertyConfig.getConfig(PROPERTY, "false") == "true"
  }
}
