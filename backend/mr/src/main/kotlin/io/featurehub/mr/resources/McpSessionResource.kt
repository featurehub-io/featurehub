package io.featurehub.mr.resources

import io.featurehub.db.api.McpAccessGroupDetail
import io.featurehub.db.api.McpSessionApi
import io.featurehub.db.api.McpSessionSummary
import io.featurehub.mr.api.McpSessionServiceDelegate
import io.featurehub.mr.auth.AuthHolder
import io.featurehub.mr.auth.AuthManagerService
import io.featurehub.mr.model.McpAccessGroup
import io.featurehub.mr.model.McpAccessGroupUpdate
import io.featurehub.mr.model.McpEndReason
import io.featurehub.mr.model.McpScope
import io.featurehub.mr.model.McpSession
import jakarta.inject.Inject
import jakarta.ws.rs.BadRequestException
import jakarta.ws.rs.ForbiddenException
import jakarta.ws.rs.NotFoundException
import jakarta.ws.rs.core.SecurityContext
import java.time.ZoneOffset
import java.util.UUID

/**
 * People's AI assistant connections. Anyone may list and end their own; superusers may list and end any, and choose
 * the groups that may connect (from an interactive session only).
 */
class McpSessionResource @Inject constructor(
  private val authManager: AuthManagerService,
  private val mcpSessionApi: McpSessionApi,
) : McpSessionServiceDelegate {
  override fun listOwnMcpSessions(securityContext: SecurityContext): List<McpSession> =
    mcpSessionApi.sessionsFor(authManager.who(securityContext)).map { toApi(it) }

  override fun listAllMcpSessions(securityContext: SecurityContext): List<McpSession> {
    requireSuperuser(securityContext)
    return mcpSessionApi.liveSessions(mcpSessionApi.organisationHere()).map { toApi(it) }
  }

  override fun revokeMcpSession(sessionId: UUID, securityContext: SecurityContext) {
    val who = authManager.from(securityContext)
    val owner = if (authManager.isOrgAdmin(who)) null else who.id!!.id

    if (!mcpSessionApi.revoke(sessionId, who.id!!.id, owner)) {
      throw NotFoundException()
    }
  }

  override fun getMcpAccessGroups(securityContext: SecurityContext): List<McpAccessGroup> {
    requireSuperuser(securityContext)
    return mcpSessionApi.accessGroups(mcpSessionApi.organisationHere()).map { toApi(it) }
  }

  override fun replaceMcpAccessGroups(
    mcpAccessGroupUpdate: List<McpAccessGroupUpdate>,
    securityContext: SecurityContext
  ): List<McpAccessGroup> {
    if (!(securityContext.userPrincipal as AuthHolder).sessionToken.isSession) {
      throw ForbiddenException("this operation needs an interactive login, not a token")
    }
    requireSuperuser(securityContext)

    val groups = mcpAccessGroupUpdate.map {
      val scope = it.maxScope ?: throw BadRequestException("every group needs a maxScope of read or full")
      io.featurehub.db.api.McpAccessGroup(it.groupId, scope.value)
    }
    if (groups.map { it.groupId }.toSet().size != groups.size) {
      throw BadRequestException("a group is listed more than once")
    }

    return try {
      mcpSessionApi.replaceAccessGroups(mcpSessionApi.organisationHere(), groups, authManager.who(securityContext))
        .map { toApi(it) }
    } catch (e: McpSessionApi.UnknownGroupException) {
      throw BadRequestException(e.message)
    }
  }

  private fun requireSuperuser(securityContext: SecurityContext) {
    if (!authManager.isOrgAdmin(authManager.from(securityContext))) {
      throw ForbiddenException("only superusers may see or change everyone's AI assistant connections")
    }
  }

  private fun toApi(group: McpAccessGroupDetail): McpAccessGroup =
    McpAccessGroup()
      .groupId(group.groupId)
      .groupName(group.groupName)
      .portfolioId(group.portfolioId)
      .portfolioName(group.portfolioName)
      .maxScope(McpScope.fromValue(group.maxScope)!!)

  private fun toApi(session: McpSessionSummary): McpSession =
    McpSession()
      .id(session.id)
      .personId(session.personId)
      .personName(session.personName)
      .personEmail(session.personEmail)
      .clientName(session.client.clientName)
      .clientVerified(session.client.clientIdentifier)
      .redirectHost(session.client.redirectHost)
      .redirectVerified(session.client.redirectVerified)
      .scope(McpScope.fromValue(session.scope)!!)
      .loginProvider(session.loginProvider)
      .whenCreated(session.whenCreated.atOffset(ZoneOffset.UTC))
      .expiresAt(session.expiresAt.atOffset(ZoneOffset.UTC))
      .whenLastUsed(session.whenLastUsed?.atOffset(ZoneOffset.UTC))
      .whenRevoked(session.whenRevoked?.atOffset(ZoneOffset.UTC))
      .revokeReason(session.revokeReason?.let { McpEndReason.fromValue(it.name)!! })
}
