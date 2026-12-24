package io.featurehub.mr.scim

import io.featurehub.db.api.DirectoryGroupInfo
import io.featurehub.db.api.ScimGroupApi
import io.featurehub.db.api.ScimTokenApi
import io.featurehub.mr.model.DirectoryGroup
import io.featurehub.mr.model.DirectoryGroupMappings
import io.featurehub.mr.model.DirectoryGroups
import io.featurehub.mr.model.MappedGroup
import java.util.UUID
import io.featurehub.db.api.ScimTokenInfo
import io.featurehub.mr.api.ScimServiceDelegate
import io.featurehub.mr.auth.AuthHolder
import io.featurehub.mr.auth.AuthManagerService
import io.featurehub.mr.model.CreateScimToken
import io.featurehub.mr.model.CreatedScimToken
import io.featurehub.mr.model.ScimConfig
import io.featurehub.mr.model.ScimToken
import jakarta.inject.Inject
import jakarta.ws.rs.ForbiddenException
import jakarta.ws.rs.NotFoundException
import jakarta.ws.rs.WebApplicationException
import jakarta.ws.rs.core.MediaType
import jakarta.ws.rs.core.Response
import jakarta.ws.rs.core.SecurityContext
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset

/**
 * Superusers manage the organisation's SCIM tokens and see the SCIM address and seats here. Creating and revoking a
 * token needs an interactive login: no token may make or end another.
 */
class ScimAdminResource @Inject constructor(
  private val authManager: AuthManagerService,
  private val scimTokenApi: ScimTokenApi,
  private val scimGroupApi: ScimGroupApi,
) : ScimServiceDelegate {

  override fun getScimConfig(securityContext: SecurityContext): ScimConfig {
    requireSuperuser(securityContext)
    val settings = scimTokenApi.settings()
    val config = ScimConfig()
      .enabled(settings.enabled)
      .baseUrl(settings.baseUrl)
      .activeSeats(settings.activeSeats)
      .allowSuperuserEmailChange(settings.allowSuperuserEmailChange)
      .tokens(scimTokenApi.list().map { toApi(it) })
      .allowSuperuserMapping(settings.allowSuperuserMapping)
      .allowPortfolioAdminMapping(settings.allowPortfolioAdminMapping)
    settings.baseUrlWarning?.let { config.baseUrlWarning(it) }
    settings.seatCap?.let { config.seatCap(it) }
    return config
  }

  override fun createScimToken(createScimToken: CreateScimToken, securityContext: SecurityContext): CreatedScimToken {
    requireSuperuser(securityContext)
    requireSession(securityContext)

    val created = try {
      scimTokenApi.create(createScimToken.name, createScimToken.expiresAt?.toInstant(),
        authManager.who(securityContext))
    } catch (e: ScimTokenApi.InvalidNameException) {
      throw failure(Response.Status.BAD_REQUEST, e)
    } catch (e: ScimTokenApi.InvalidExpiryException) {
      throw failure(Response.Status.BAD_REQUEST, e)
    } catch (e: ScimTokenApi.TooManyTokensException) {
      throw failure(Response.Status.CONFLICT, e)
    }

    val info = created.info
    return CreatedScimToken()
      .id(info.id)
      .name(info.name)
      .hint(info.hint)
      .whenCreated(offset(info.whenCreated))
      .whenExpires(offset(info.whenExpires))
      .token(created.token)
  }

  override fun revokeScimToken(tokenId: UUID, securityContext: SecurityContext) {
    requireSuperuser(securityContext)
    requireSession(securityContext)

    if (!scimTokenApi.revoke(tokenId, authManager.who(securityContext))) {
      throw NotFoundException("no active SCIM token has this id")
    }
  }

  override fun listDirectoryGroups(
    holder: ScimServiceDelegate.ListDirectoryGroupsHolder,
    securityContext: SecurityContext
  ): DirectoryGroups {
    requireSuperuser(securityContext)
    val page = scimGroupApi.directoryGroups(holder.filter, holder.max ?: 20, holder.page ?: 0)
    return DirectoryGroups().total(page.total).groups(page.groups.map { toApi(it) })
  }

  override fun setDirectoryGroupMappings(
    directoryGroupId: UUID,
    directoryGroupMappings: DirectoryGroupMappings,
    securityContext: SecurityContext
  ): DirectoryGroup {
    requireSuperuser(securityContext)
    val updated = try {
      scimGroupApi.setMappings(directoryGroupId, directoryGroupMappings.groupIds.toSet(),
        authManager.who(securityContext), directoryGroupMappings.version)
    } catch (e: ScimGroupApi.UnknownGroupException) {
      throw failure(Response.Status.BAD_REQUEST, e)
    } catch (e: ScimGroupApi.MappingNotAllowedException) {
      throw failure(Response.Status.FORBIDDEN, e)
    } catch (e: ScimGroupApi.MappingsChangedException) {
      throw failure(Response.Status.CONFLICT, e)
    } ?: throw NotFoundException("no such directory group")
    return toApi(updated)
  }

  override fun removeDirectoryGroupMapping(directoryGroupId: UUID, groupId: UUID, securityContext: SecurityContext) {
    requireSuperuser(securityContext)
    if (!scimGroupApi.removeMapping(directoryGroupId, groupId, authManager.who(securityContext))) {
      throw NotFoundException("no such mapping")
    }
  }

  private fun toApi(info: DirectoryGroupInfo): DirectoryGroup {
    val group = DirectoryGroup()
      .id(info.id)
      .displayName(info.displayName)
      .memberCount(info.memberCount)
      .mappingsVersion(info.mappingsVersion)
      .mappedGroups(info.mappedGroups.map { mapped ->
        val m = MappedGroup().groupId(mapped.groupId).groupName(mapped.groupName)
        mapped.portfolioId?.let { m.portfolioId(it) }
        mapped.portfolioName?.let { m.portfolioName(it) }
        m
      })
    info.externalId?.let { group.externalId(it) }
    return group
  }

  private fun requireSuperuser(securityContext: SecurityContext) {
    if (!authManager.isOrgAdmin(authManager.from(securityContext))) {
      throw ForbiddenException("only superusers may manage SCIM")
    }
  }

  private fun requireSession(securityContext: SecurityContext) {
    if (!(securityContext.userPrincipal as AuthHolder).sessionToken.isSession) {
      throw ForbiddenException("this operation needs an interactive login, not a token")
    }
  }

  private fun toApi(info: ScimTokenInfo): ScimToken {
    val token = ScimToken()
      .id(info.id)
      .name(info.name)
      .hint(info.hint)
      .whenCreated(offset(info.whenCreated))
      .whenExpires(offset(info.whenExpires))
    info.whenLastUsed?.let { token.whenLastUsed(offset(it)) }
    return token
  }

  private fun offset(instant: Instant): OffsetDateTime = instant.atOffset(ZoneOffset.UTC)

  private fun failure(status: Response.Status, e: Exception): WebApplicationException =
    WebApplicationException(Response.status(status).type(MediaType.TEXT_PLAIN_TYPE).entity(e.message).build())
}
