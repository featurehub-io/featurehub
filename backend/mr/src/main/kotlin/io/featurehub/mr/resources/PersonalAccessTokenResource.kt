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
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.PersonType
import jakarta.inject.Inject
import jakarta.ws.rs.BadRequestException
import jakarta.ws.rs.ForbiddenException
import jakarta.ws.rs.NotFoundException
import jakarta.ws.rs.WebApplicationException
import jakarta.ws.rs.core.MediaType
import jakarta.ws.rs.core.Response
import jakarta.ws.rs.core.SecurityContext
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.time.ZoneOffset
import java.util.*

/**
 * Personal access tokens. Listing is an ordinary read, so a token may list tokens; creating and revoking need an
 * interactive session (the operations are marked SessionOnly, and this checks again). Superadmins may see and revoke
 * anyone's tokens; an admin may see, create and revoke those of an admin service account they may manage (see
 * [PersonManagementRules.mayManageTokensOf]).
 */
class PersonalAccessTokenResource @Inject constructor(
  private val authManager: AuthManagerService,
  private val personalAccessTokenApi: PersonalAccessTokenApi,
  private val personApi: PersonApi,
) : PersonalAccessTokenServiceDelegate {
  companion object {
    const val DEFAULT_PAGE_SIZE = 20
    const val MAX_PAGE_SIZE = 100
    private val log: Logger = LoggerFactory.getLogger(PersonalAccessTokenResource::class.java)
  }

  private val rules = PersonManagementRules(authManager, personApi)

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
    val scopes = requireScopes(createPersonalAccessToken)

    return creating {
      personalAccessTokenApi.create(
        authManager.who(securityContext),
        createPersonalAccessToken.name,
        scopes,
        createPersonalAccessToken.expiresAt?.toInstant()
      )
    }
  }

  override fun createPersonAccessToken(
    personId: UUID,
    createPersonalAccessToken: CreatePersonalAccessToken,
    securityContext: SecurityContext
  ): CreatedPersonalAccessToken {
    requireSession(securityContext)
    val person = requireMayManageTokens(personId, securityContext)
    // a person makes their own tokens: no one else may make one that acts as them
    if (person.personType != PersonType.SERVICEACCOUNT) {
      throw ForbiddenException("only an admin service account's tokens can be created by someone else")
    }
    val scopes = requireScopes(createPersonalAccessToken)

    val created = creating {
      personalAccessTokenApi.createForAdminServiceAccount(
        personId,
        createPersonalAccessToken.name,
        scopes,
        createPersonalAccessToken.expiresAt?.toInstant()
      )
    }
    // the token isn't the creating admin's own, so record who made it
    log.info(
      "personal access token: {} created {} for admin service account {}", authManager.who(securityContext),
      created.id, personId
    )
    return created
  }

  private fun requireScopes(createPersonalAccessToken: CreatePersonalAccessToken): List<String> {
    // the model starts with an empty list, but a client sending "scopes": null replaces it
    return createPersonalAccessToken.scopes ?: throw WebApplicationException(
      Response.status(Response.Status.BAD_REQUEST).type(MediaType.TEXT_PLAIN_TYPE)
        .entity("scopes is required: a list of scope names, such as [\"read\"]").build()
    )
  }

  /** the refusals of creating a token, as the responses the API documents */
  private fun creating(create: () -> CreatedPersonalAccessToken): CreatedPersonalAccessToken {
    return try {
      create()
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
    checkExpiryQuery(holder.expiresWithinDays, holder.includeExpired)
    requireMayManageTokens(personId, securityContext)

    return personalAccessTokenApi.list(personId, holder.expiresWithinDays, holder.includeExpired == true)
  }

  override fun revokePersonAccessToken(personId: UUID, tokenId: UUID, securityContext: SecurityContext) {
    requireSession(securityContext)
    requireMayManageTokens(personId, securityContext)

    if (!personalAccessTokenApi.revoke(personId, tokenId, authManager.who(securityContext))) {
      throw NotFoundException()
    }
  }

  override fun revokeAllPersonAccessTokens(personId: UUID, securityContext: SecurityContext) {
    requireSession(securityContext)
    requireMayManageTokens(personId, securityContext)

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

  /**
   * The person whose tokens these are, if the caller may see and change them: anyone's for a superadmin, and an admin
   * service account's for an admin who may manage it. Anyone else gets a 403 whether or not the person exists.
   */
  private fun requireMayManageTokens(personId: UUID, securityContext: SecurityContext): Person {
    val caller = authManager.from(securityContext)
    val person = personApi[personId, Opts.empty()]
    if (authManager.isOrgAdmin(caller)) {
      return person ?: throw NotFoundException()
    }

    if (person == null || person.personType != PersonType.SERVICEACCOUNT || !rules.mayManageTokensOf(caller, personId)) {
      throw ForbiddenException("you may only see or change the tokens of admin service accounts you manage")
    }

    return person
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
