package io.featurehub.mr.resources

import io.featurehub.db.api.Opts
import io.featurehub.db.api.PersonApi
import io.featurehub.db.api.PersonalAccessTokenApi
import io.featurehub.db.api.tokens.AccessTokenKind
import io.featurehub.db.api.tokens.TokenScopes
import io.featurehub.mr.api.PersonalAccessTokenServiceDelegate
import io.featurehub.mr.auth.AuthHolder
import io.featurehub.mr.auth.AuthManagerService
import io.featurehub.mr.model.AccessTokenOwner
import io.featurehub.mr.model.CreatePersonalAccessToken
import io.featurehub.mr.model.CreatedPersonalAccessToken
import io.featurehub.mr.model.CurrentPersonalAccessToken
import io.featurehub.mr.model.PersonAccessTokensResult
import io.featurehub.mr.model.PersonalAccessToken
import io.featurehub.mr.model.PersonalAccessTokenAvailability
import io.featurehub.mr.model.PersonalAccessTokenScopeInfo
import jakarta.inject.Inject
import jakarta.ws.rs.BadRequestException
import jakarta.ws.rs.ForbiddenException
import jakarta.ws.rs.NotFoundException
import jakarta.ws.rs.WebApplicationException
import jakarta.ws.rs.core.MediaType
import jakarta.ws.rs.core.Response
import jakarta.ws.rs.core.SecurityContext
import java.time.ZoneOffset
import java.util.*

/**
 * Personal access tokens. Listing is an ordinary read, so a token may list tokens; creating and revoking need an
 * interactive session (the operations are marked SessionOnly, and this checks again).
 */
class PersonalAccessTokenResource @Inject constructor(
  private val authManager: AuthManagerService,
  private val personalAccessTokenApi: PersonalAccessTokenApi,
  private val personApi: PersonApi,
) : PersonalAccessTokenServiceDelegate {
  companion object {
    const val DEFAULT_PAGE_SIZE = 20
    const val MAX_PAGE_SIZE = 100
  }

  override fun listOwnAccessTokens(
    holder: PersonalAccessTokenServiceDelegate.ListOwnAccessTokensHolder,
    securityContext: SecurityContext
  ): List<PersonalAccessToken> {
    checkExpiryQuery(holder.expiresWithinDays, holder.includeExpired)

    return personalAccessTokenApi.list(
      authManager.who(securityContext), holder.expiresWithinDays, holder.includeExpired == true
    )
  }

  override fun createOwnAccessToken(
    createPersonalAccessToken: CreatePersonalAccessToken,
    securityContext: SecurityContext
  ): CreatedPersonalAccessToken {
    requireSession(securityContext)

    // the model starts with an empty list, but a client sending "scopes": null replaces it
    val scopes: List<String>? = createPersonalAccessToken.scopes
    if (scopes == null) {
      throw WebApplicationException(
        Response.status(Response.Status.BAD_REQUEST).type(MediaType.TEXT_PLAIN_TYPE)
          .entity("scopes is required: a list of scope names, such as [\"read\"]").build()
      )
    }

    val created = try {
      personalAccessTokenApi.create(
        authManager.who(securityContext),
        createPersonalAccessToken.name,
        scopes,
        createPersonalAccessToken.expiresAt?.toInstant()
      )
    } catch (e: PersonalAccessTokenApi.InvalidNameException) {
      throw failure(Response.Status.BAD_REQUEST, e)
    } catch (e: PersonalAccessTokenApi.InvalidExpiryException) {
      throw failure(Response.Status.BAD_REQUEST, e)
    } catch (e: PersonalAccessTokenApi.TokensDisabledException) {
      throw failure(Response.Status.FORBIDDEN, e)
    } catch (e: PersonalAccessTokenApi.NoGroupsException) {
      throw failure(Response.Status.FORBIDDEN, e)
    } catch (e: PersonalAccessTokenApi.PasswordResetPendingException) {
      throw failure(Response.Status.FORBIDDEN, e)
    } catch (e: PersonalAccessTokenApi.NameInUseException) {
      throw failure(Response.Status.CONFLICT, e)
    } catch (e: PersonalAccessTokenApi.TooManyTokensException) {
      throw failure(Response.Status.CONFLICT, e)
    } catch (e: PersonalAccessTokenApi.UnknownScopeException) {
      throw failure(Response.Status.BAD_REQUEST, e)
    } catch (e: PersonalAccessTokenApi.ScopeNotAllowedException) {
      throw failure(Response.Status.FORBIDDEN, e)
    }

    return created
  }

  override fun revokeOwnAccessToken(tokenId: UUID, securityContext: SecurityContext) {
    requireSession(securityContext)

    val me = authManager.who(securityContext)
    if (!personalAccessTokenApi.revoke(me, tokenId, me)) {
      throw NotFoundException()
    }
  }

  override fun listPersonAccessTokens(
    personId: UUID,
    holder: PersonalAccessTokenServiceDelegate.ListPersonAccessTokensHolder,
    securityContext: SecurityContext
  ): List<PersonalAccessToken> {
    requireSuperadmin(securityContext)
    checkExpiryQuery(holder.expiresWithinDays, holder.includeExpired)
    requirePerson(personId)

    return personalAccessTokenApi.list(personId, holder.expiresWithinDays, holder.includeExpired == true)
  }

  override fun revokePersonAccessToken(personId: UUID, tokenId: UUID, securityContext: SecurityContext) {
    requireSession(securityContext)
    requireSuperadmin(securityContext)

    if (!personalAccessTokenApi.revoke(personId, tokenId, authManager.who(securityContext))) {
      throw NotFoundException()
    }
  }

  override fun revokeAllPersonAccessTokens(personId: UUID, securityContext: SecurityContext) {
    requireSession(securityContext)
    requireSuperadmin(securityContext)
    requirePerson(personId)

    personalAccessTokenApi.revokeAll(personId, authManager.who(securityContext))
  }

  override fun listOrganisationAccessTokens(
    holder: PersonalAccessTokenServiceDelegate.ListOrganisationAccessTokensHolder,
    securityContext: SecurityContext
  ): PersonAccessTokensResult {
    requireSuperadmin(securityContext)
    checkExpiryQuery(holder.expiresWithinDays, false)

    val page = holder.page ?: 0
    val pageSize = holder.pageSize ?: DEFAULT_PAGE_SIZE
    if (page < 0 || pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
      throw BadRequestException("page must be 0 or more, and pageSize 1 to $MAX_PAGE_SIZE")
    }

    return personalAccessTokenApi.listOrganisation(holder.expiresWithinDays, page, pageSize)
  }

  override fun getCurrentAccessToken(securityContext: SecurityContext): CurrentPersonalAccessToken {
    val token = (securityContext.userPrincipal as AuthHolder).sessionToken
    val tokenId = token.tokenId
    val name = token.tokenName
    val scopes = token.scopes
    val expiresAt = token.expiresAt
    if (token.kind != AccessTokenKind.PERSONAL || tokenId == null || name == null || scopes == null ||
      expiresAt == null) {
      throw NotFoundException()
    }

    return CurrentPersonalAccessToken()
      .person(
        AccessTokenOwner()
          .id(token.person.id!!.id)
          .name(token.person.name)
          .email(token.person.email ?: "")
      )
      .tokenId(tokenId)
      .name(name)
      .scopes(TokenScopes.ordered(scopes))
      .expiresAt(expiresAt.atOffset(ZoneOffset.UTC))
  }

  override fun listAccessTokenScopes(securityContext: SecurityContext): List<PersonalAccessTokenScopeInfo> {
    val allowed = personalAccessTokenApi.allowedScopesHere()
    return TokenScopes.descriptions.map { (name, description) ->
      PersonalAccessTokenScopeInfo().name(name).description(description).allowed(name in allowed)
    }
  }

  override fun getAccessTokenAvailability(securityContext: SecurityContext): PersonalAccessTokenAvailability =
    PersonalAccessTokenAvailability()
      .enabled(personalAccessTokenApi.isEnabledHere())
      .inAnyGroup(personalAccessTokenApi.isInAnyGroup(authManager.who(securityContext)))

  /** a second line of defence: these operations are marked SessionOnly, so a token never gets this far */
  private fun requireSession(securityContext: SecurityContext) {
    if (!(securityContext.userPrincipal as AuthHolder).sessionToken.isSession) {
      throw ForbiddenException("this operation needs an interactive login, not a token")
    }
  }

  private fun requireSuperadmin(securityContext: SecurityContext) {
    if (!authManager.isOrgAdmin(authManager.from(securityContext))) {
      throw ForbiddenException("only superadmins may see or change other people's tokens")
    }
  }

  private fun requirePerson(personId: UUID) {
    personApi[personId, Opts.empty()] ?: throw NotFoundException()
  }

  private fun checkExpiryQuery(expiresWithinDays: Int?, includeExpired: Boolean?) {
    if (expiresWithinDays != null) {
      if (expiresWithinDays < 1 || expiresWithinDays > 366) {
        throw BadRequestException("expiresWithinDays must be 1 to 366")
      }
      if (includeExpired == true) {
        throw BadRequestException("expiresWithinDays can't be combined with includeExpired")
      }
    }
  }

  private fun failure(status: Response.Status, e: Exception): WebApplicationException =
    WebApplicationException(
      Response.status(status).type(MediaType.TEXT_PLAIN_TYPE).entity(e.message).build()
    )
}
