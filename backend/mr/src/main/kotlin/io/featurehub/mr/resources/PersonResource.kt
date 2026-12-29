package io.featurehub.mr.resources

import cd.connect.app.config.ConfigKey
import cd.connect.app.config.DeclaredConfigResolver
import io.featurehub.db.api.*
import io.featurehub.db.services.Conversions
import io.featurehub.mr.api.PersonServiceDelegate
import io.featurehub.mr.auth.AuthHolder
import io.featurehub.mr.auth.AuthManagerService
import io.featurehub.mr.model.*
import jakarta.inject.Inject
import jakarta.ws.rs.BadRequestException
import jakarta.ws.rs.ForbiddenException
import jakarta.ws.rs.NotFoundException
import jakarta.ws.rs.WebApplicationException
import jakarta.ws.rs.core.MediaType
import jakarta.ws.rs.core.Response
import jakarta.ws.rs.core.SecurityContext
import org.slf4j.LoggerFactory
import java.util.*
import java.util.stream.Collectors

class PersonResource @Inject constructor(
  private val personApi: PersonApi,
  private val groupApi: GroupApi,
  private val serviceAccountApi: ServiceAccountApi,
  private val authManager: AuthManagerService
) : PersonServiceDelegate {
  private val rules = PersonManagementRules(authManager, personApi)

  @ConfigKey("register.url")
  private var registrationUrl: String? = "http://localhost:register-url?token=%s"

  init {
    DeclaredConfigResolver.resolve(this)
  }

  override fun createPerson(
    createPersonDetails: CreatePersonDetails, holder: PersonServiceDelegate.CreatePersonHolder,
    securityContext: SecurityContext
  ): RegistrationUrl {
    val currentUser = authManager.from(securityContext).id?.id ?: throw BadRequestException()

    if (!authManager.isAnyAdmin(currentUser)) {
      throw ForbiddenException("Not allowed")
    }

    createPersonDetails.groupIds = if (createPersonDetails.groupIds.isNullOrEmpty()) emptyList()
      else groupApi.groupsCurrentUserCanAddUsersTo(currentUser, createPersonDetails.groupIds!!)

    // a new person comes with a registration token, and an admin service account with an access token: neither may
    // be made with a token (it is @SessionOnly, this is a second line of defence)
    if (!isSession(securityContext)) {
      throw ForbiddenException("creating a person needs an interactive login, not a token")
    }

    if (createPersonDetails.personType == PersonType.SERVICEACCOUNT) {
      return createServiceAccount(createPersonDetails, currentUser, authManager.isOrgAdmin(currentUser))
    }

    if (createPersonDetails.email == null) {
      throw BadRequestException("Email is a required parameter for creating a person.")
    }

    //create new user in the db
    return try {
      val person = personApi.create(
        createPersonDetails.email!!,
        createPersonDetails.name, currentUser
      )
      if (person?.id == null) {
        throw BadRequestException()
      }

      createPersonDetails.groupIds?.forEach { id ->
        groupApi.addPersonsToGroup(id, listOf(person.id), currentUser, Opts.empty())
      }

      //return registration url
      RegistrationUrl()
        .personId(person.id)
        .registrationUrl(
          String.format(
            registrationUrl!!,
            person.token
          )
        ) // hard code the return value, it will be ignored by the client from now on
        .token(person.token)
    } catch (_: PersonApi.DuplicatePersonException) {
      throw WebApplicationException(Response.status(Response.Status.CONFLICT).build())
    }
  }

  private fun createServiceAccount(
    createPersonDetails: CreatePersonDetails,
    currentUser: UUID,
    callerIsSuperuser: Boolean
  ): RegistrationUrl {
    if (createPersonDetails.name == null) {
      throw BadRequestException("Name is required parameter")
    }

    // its token would get whatever groups the account is put in later, maybe ones this admin doesn't administer, so
    // only a superadmin may make an account in no group (groupIds only holds the groups this caller may add it to)
    if (!callerIsSuperuser && createPersonDetails.groupIds.isNullOrEmpty()) {
      throw WebApplicationException(
        Response.status(Response.Status.BAD_REQUEST).type(MediaType.TEXT_PLAIN_TYPE)
          .entity("an admin service account must be put in at least one group of a portfolio you administer").build()
      )
    }

    val (person, token, whenTokenExpires) = adminServiceAccountToken {
      personApi.createServicePerson(createPersonDetails.name!!, currentUser)
    } ?: throw BadRequestException()
    val servicePersonId = person.id!!.id

    val joined = createPersonDetails.groupIds?.count { id ->
      groupApi.addPersonsToGroup(id, listOf(servicePersonId), currentUser, Opts.empty()) != null
    } ?: 0

    // every group it was to join was deleted after it was checked, leaving the account in no group: only a superadmin
    // may make one of those, so archive it again (which revokes its token) rather than hand the token over
    if (!callerIsSuperuser && joined == 0) {
      personApi.delete(person.email!!, true)
      throw WebApplicationException(
        Response.status(Response.Status.BAD_REQUEST).type(MediaType.TEXT_PLAIN_TYPE)
          .entity("an admin service account must be put in at least one group of a portfolio you administer").build()
      )
    }

    // return registration url
    return RegistrationUrl()
      .personId(servicePersonId)
      .token(token)
      .whenTokenExpires(whenTokenExpires)
  }

  /**
   * An admin service account's token is a personal access token, so making one can be refused as any token can:
   * tokens are turned off for the organisation, or it doesn't allow the full scope these get. Those are 403s that
   * say why, not errors.
   */
  private fun <T> adminServiceAccountToken(make: () -> T): T {
    return try {
      make()
    } catch (e: PersonalAccessTokenApi.TokensDisabledException) {
      throw tokenRefused(e)
    } catch (e: PersonalAccessTokenApi.ScopeNotAllowedException) {
      throw tokenRefused(e)
    }
  }

  private fun tokenRefused(e: Exception): WebApplicationException =
    WebApplicationException(
      Response.status(Response.Status.FORBIDDEN).type(MediaType.TEXT_PLAIN_TYPE)
        .entity("an admin service account's token is a personal access token: ${e.message}").build()
    )

  private fun peopleOpts(includeAcls: Boolean?, includeGroups: Boolean?): Opts {
    return Opts()
      .add(FillOpts.Groups, includeGroups)
      .add(FillOpts.Acls, includeAcls)
  }

  private fun getPerson(
    id: String,
    includeAcls: Boolean?,
    includeGroups: Boolean?,
    securityContext: SecurityContext
  ): Person {
    val currentUser = authManager.from(securityContext)

    val personId: UUID?
    if ("self" == id) {
      personId = currentUser.id!!.id
      log.debug("User requested their own details: {}", id)
    } else {
      personId = Conversions.checkUuid(id)
    }

    if (currentUser.id!!.id == personId || authManager.isAnyAdmin(currentUser.id!!.id)) {
      // a portfolio admin can't see superusers at all, just as they aren't in a portfolio admin's search results
      if (personId != null && currentUser.id!!.id != personId && !authManager.isOrgAdmin(currentUser) &&
        authManager.isOrgAdmin(personId)) {
        throw NotFoundException()
      }

      val person = if (personId == null) {
        personApi[id, peopleOpts(includeAcls, includeGroups)]
      } else {
        personApi[personId, peopleOpts(includeAcls, includeGroups)]
      }
      if (person == null) {
        throw NotFoundException()
      }
      if (person.personType == PersonType.SDKSERVICEACCOUNT) {
        serviceAccountApi.findServiceAccountByUserId(person.id!!.id)?.let {
          person.addAdditionalItem(PersonInfo().key("serviceAccountId").value(it.toString()))
        }
      }
      return person
    }
    throw ForbiddenException("You are not allowed the details of this person")
  }

  override fun deletePerson(
    id: UUID,
    holder: PersonServiceDelegate.DeletePersonHolder,
    securityContext: SecurityContext
  ): Boolean {
    if (authManager.isOrgAdmin(authManager.from(securityContext))) {
      val p = getPerson(id.toString(), false, false, securityContext)
      if (p.email != null) {
        return personApi.delete(p.email!!, holder.includeGroups == true)
      }
    }
    throw ForbiddenException("No permission")
  }

  override fun findPeople(
    holder: PersonServiceDelegate.FindPeopleHolder,
    securityContext: SecurityContext
  ): SearchPersonResult {
    val currentUser = authManager.from(securityContext)
    val currentUserId = currentUser.id!!.id
    val callerIsAnyAdmin = authManager.isAnyAdmin(currentUserId)

    // A group member manager who is not an admin may search, so they can find people to add to the groups they
    // manage, but only gets names and emails: no groups, no deactivated people, no last-login times and never any
    // registration tokens.
    if (!callerIsAnyAdmin && !groupApi.isGroupMemberManagerInAnyPortfolio(currentUserId)) {
      throw ForbiddenException("Not Admin")
    }
    val callerIsSuperuser = authManager.isOrgAdmin(currentUser)
    val callerIsSession = isSession(securityContext)

    val start = if (holder.startAt == null) 0 else holder.startAt
    val page = if (holder.pageSize == null) 20 else holder.pageSize

    val pp = personApi.search(
      holder.filter, holder.order, start, page,
      if (holder.personTypes == null || !callerIsAnyAdmin) setOf(PersonType.PERSON) else holder.personTypes.toSet(),
      holder.sortBy,
      Opts().add(FillOpts.Groups, callerIsAnyAdmin && holder.includeGroups == true)
        .add(FillOpts.CountGroups, callerIsAnyAdmin && holder.countGroups == true)
        .add(FillOpts.Archived, callerIsAnyAdmin && holder.includeDeactivated == true)
        .add(FillOpts.PersonLastLoggedIn, callerIsAnyAdmin && holder.includeLastLoggedIn == true),
      // portfolio admins don't get superusers back (nor so their ids, emails or outstanding registration tokens)
      if (callerIsSuperuser) emptySet() else personApi.superuserIds(),
      // a group member manager isn't told who is waiting to register or deactivated
      if (callerIsAnyAdmin) holder.status else null
    )

    val persons = if (callerIsAnyAdmin && holder.countGroups == true)
      SearchPersonResult().summarisedPeople(pp.searchPeople)
    else
      SearchPersonResult().people(pp.people)

    return persons
      .outstandingRegistrations(
        // a registration token lets whoever holds it register as (set the password of) that person and so take their
        // access, so a portfolio admin only gets the tokens of people they may manage, and a group member manager none
        pp.personsWithOutstandingTokens.stream()
          // and a token never gets them: registering with one would turn the token into an interactive login
          .filter { pt: PersonApi.PersonToken -> callerIsSession &&
            (callerIsSuperuser || (callerIsAnyAdmin && mayManage(currentUser, pt.id))) }
          .map { pt: PersonApi.PersonToken ->
          OutstandingRegistration().id(pt.id).token(pt.token)
            .expired(pp.personIdsWithExpiredTokens.contains(pt.id))
        }
          .collect(Collectors.toList()))
      .max(pp.max)
  }

  override fun getPerson(
    id: String,
    holder: PersonServiceDelegate.GetPersonHolder,
    securityContext: SecurityContext
  ): Person {
    return getPerson(id, holder.includeAcls, holder.includeGroups, securityContext)
  }

  override fun resetSecurityToken(id: UUID, securityContext: SecurityContext): AdminServiceResetTokenResponse {
    val currentUser = authManager.from(securityContext)
    if (rules.mayManageTokensOf(currentUser, id)) {
      val updatedServicePerson = adminServiceAccountToken { personApi.resetServicePersonToken(id) }
      if (updatedServicePerson != null) {
        return AdminServiceResetTokenResponse().token(updatedServicePerson.token)
          .whenTokenExpires(updatedServicePerson.whenTokenExpires)
      }
      throw NotFoundException()
    }
    throw ForbiddenException()
  }

  override fun updatePerson(
    id: UUID,
    person: Person,
    holder: PersonServiceDelegate.UpdatePersonHolder,
    securityContext: SecurityContext
  ): Person {
    val from = authManager.from(securityContext)
    if (authManager.isAnyAdmin(from) && mayManage(from, id)) {
      return try {
        personApi.update(
          id, person,
          peopleOpts(holder.includeAcls, holder.includeGroups),
          from.id!!.id
        )
      } catch (_: OptimisticLockingException) {
        throw WebApplicationException(422)
      } catch (_: IllegalArgumentException) {
        throw BadRequestException()
      } ?: throw NotFoundException()
    }
    throw ForbiddenException("Not authorised")
  }

  override fun updatePersonV2(
    id: UUID,
    updatePerson: UpdatePerson,
    securityContext: SecurityContext
  ) {
    val from = authManager.from(securityContext)

    if (authManager.isAnyAdmin(from) && mayManage(from, id)) {
      try {
        personApi.updateV2(
          id, updatePerson,
          from.id!!.id
        )
      } catch (e: OptimisticLockingException) {
        throw WebApplicationException(422)
      } catch (iae: IllegalArgumentException) {
        throw BadRequestException()
      } ?: throw NotFoundException()

      return
    }

    throw ForbiddenException("Not authorised")
  }

  /**
   * A portfolio admin can only manage someone whose access lies entirely within portfolios they administer: never a
   * superuser, and never someone in a group of another portfolio. Otherwise, by changing their details or credentials
   * (or minting a service account's token), they could take over that access. Superusers can manage anyone.
   */
  /** a login rather than a token: only a request with no session token at all (in tests) counts as one too */
  private fun isSession(securityContext: SecurityContext): Boolean =
    (securityContext.userPrincipal as? AuthHolder)?.sessionToken?.isSession != false

  private fun mayManage(caller: Person, targetId: UUID): Boolean = rules.mayManage(caller, targetId)

  companion object {
    private val log = LoggerFactory.getLogger(PersonResource::class.java)
  }
}
