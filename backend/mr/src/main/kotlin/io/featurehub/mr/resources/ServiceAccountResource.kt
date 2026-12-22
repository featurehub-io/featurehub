package io.featurehub.mr.resources

import io.featurehub.db.FilterOptType
import io.featurehub.db.api.FillOpts
import io.featurehub.db.api.OptimisticLockingException
import io.featurehub.db.api.Opts
import io.featurehub.db.api.ServiceAccountApi
import io.featurehub.db.services.Conversions
import io.featurehub.mr.api.ServiceAccountServiceDelegate
import io.featurehub.mr.auth.AuthManagerService
import io.featurehub.mr.model.ApiKeysResponse
import io.featurehub.mr.model.CreateServiceAccount
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.ResetApiKeyType
import io.featurehub.mr.model.ServiceAccount
import io.featurehub.mr.model.ServiceAccountPermission
import jakarta.inject.Inject
import jakarta.ws.rs.BadRequestException
import jakarta.ws.rs.ForbiddenException
import jakarta.ws.rs.NotFoundException
import jakarta.ws.rs.WebApplicationException
import jakarta.ws.rs.core.Response
import jakarta.ws.rs.core.SecurityContext
import org.slf4j.LoggerFactory
import java.util.*

class ServiceAccountResource @Inject constructor(
  private val authManager: AuthManagerService,
  private val serviceAccountApi: ServiceAccountApi,
  private val apiKeysScreenConfig: ApiKeysScreenConfig
) : ServiceAccountServiceDelegate {
  override fun createServiceAccountInPortfolio(
    id: UUID, serviceAccount: CreateServiceAccount,
    holder: ServiceAccountServiceDelegate.CreateServiceAccountInPortfolioHolder, securityContext: SecurityContext
  ): ServiceAccount {
    val person = authManager.from(securityContext)
    if (authManager.isPortfolioAdmin(id, person) || authManager.isOrgAdmin(person)) {
      return try {
        serviceAccountApi.create(
          id,
          person,
          serviceAccount,
          Opts().add(FillOpts.Permissions, holder.includePermissions)
        )!!
      } catch (e: ServiceAccountApi.DuplicateServiceAccountException) {
        log.warn("Attempt to create duplicate service account {}", serviceAccount.name)
        throw WebApplicationException(Response.Status.CONFLICT)
      }
    }
    throw ForbiddenException()
  }

  override fun deleteServiceAccount(id: UUID, securityContext: SecurityContext?): Boolean {
    val person = authManager.from(securityContext)
    // id is the service account's id: the admin check is on the portfolio it belongs to
    val info = serviceAccountApi[id, Opts.empty()] ?: throw NotFoundException()
    if (!authManager.isPortfolioAdmin(info.portfolioId, person) && !authManager.isOrgAdmin(person)) {
      throw ForbiddenException()
    }
    if (serviceAccountApi.delete(person, id)) {
      return true
    }
    throw NotFoundException()
  }

  override fun getServiceAccount(
    id: String,
    holder: ServiceAccountServiceDelegate.GetServiceAccountHolder,
    securityContext: SecurityContext?
  ): ServiceAccount {
    val serviceAccountId = if ("self" == id) {
      val account =
        authManager.serviceAccount(securityContext) ?: throw NotFoundException("This is not a service account")
      account.id
    } else {
      Conversions.checkUuid(id) ?: throw NotFoundException("Not a valid UUID")
    }

    val info = serviceAccountApi[serviceAccountId,
      Opts()
      .add(FillOpts.Permissions, holder.includePermissions)
      .add(FillOpts.ServiceAccountFilters, holder.includeFilters)
      .add(FilterOptType.Application, holder.byApplicationId)]
      ?: throw NotFoundException()
    val person = authManager.from(securityContext)
    if (!authManager.isPortfolioAdmin(info.portfolioId, person) && !authManager.isOrgAdmin(person)) {
      throw ForbiddenException()
    }
    return info
  }

  override fun resetApiKey(
    id: UUID,
    holder: ServiceAccountServiceDelegate.ResetApiKeyHolder,
    securityContext: SecurityContext
  ): ServiceAccount {
    val person = authManager.from(securityContext)
    val info = serviceAccountApi[id, Opts.empty()] ?: throw NotFoundException()
    if (!authManager.isPortfolioAdmin(info.portfolioId, person) && !authManager.isOrgAdmin(person)) {
      throw ForbiddenException()
    }
    return serviceAccountApi.resetApiKey(
      id,
      holder.apiKeyType != ResetApiKeyType.SERVER_EVAL_ONLY,
      holder.apiKeyType != ResetApiKeyType.CLIENT_EVAL_ONLY
    ) ?: throw NotFoundException()
  }

  override fun searchServiceAccountsInPortfolio(
    id: UUID, holder: ServiceAccountServiceDelegate.SearchServiceAccountsInPortfolioHolder,
    securityContext: SecurityContext
  ): List<ServiceAccount> {
    return search(id, holder.filter, holder.applicationId, holder.includePermissions, holder.includeSdkUrls,
      authManager.from(securityContext))
  }

  override fun getApiKeysInPortfolio(
    id: UUID, holder: ServiceAccountServiceDelegate.GetApiKeysInPortfolioHolder,
    securityContext: SecurityContext
  ): ApiKeysResponse {
    val person = authManager.from(securityContext)

    return ApiKeysResponse()
      .serviceAccounts(search(id, holder.filter, holder.applicationId, holder.includePermissions, holder.includeSdkUrls, person))
      .config(apiKeysScreenConfig.config(id, holder.applicationId, person))
  }

  /** the portfolio's service accounts, by name: only its members and org admins may list them */
  private fun search(
    portfolioId: UUID, filter: String?, applicationId: UUID?, includePermissions: Boolean?, includeSdkUrls: Boolean?,
    person: Person
  ): List<ServiceAccount> {
    if (!authManager.isPortfolioGroupMember(portfolioId, person) && !authManager.isOrgAdmin(person)) {
      throw ForbiddenException()
    }

    val serviceAccounts = serviceAccountApi.search(
      portfolioId, filter, applicationId,
      person,
      Opts().add(FillOpts.ServiceAccountPermissionFilter)
        .add(FillOpts.Permissions, includePermissions)
        .add(FillOpts.SdkURL, includeSdkUrls)
    ).toMutableList()
    serviceAccounts.sortWith(Comparator.comparing { obj: ServiceAccount -> obj.name })
    return serviceAccounts
  }

  override fun updateServiceAccountOnPortfolio(
    id: UUID,
    serviceAccount: ServiceAccount,
    holder: ServiceAccountServiceDelegate.UpdateServiceAccountOnPortfolioHolder,
    securityContext: SecurityContext?
  ): ServiceAccount {
    val person = authManager.who(securityContext)

    val envIds = serviceAccount.permissions.map { obj: ServiceAccountPermission -> obj.environmentId }.toSet()

    if (envIds.size < serviceAccount.permissions.size) {
      throw BadRequestException("Duplicate environment ids were passed.")
    }

    if (authManager.isPortfolioAdmin(id, person) || authManager.isOrgAdmin(person)) {
      return try {
        serviceAccountApi.update(
          id,
          person,
          serviceAccount,
          holder.appId,
          Opts().add(FillOpts.Permissions, holder.includePermissions)
        ) ?: throw NotFoundException()
      } catch (e: OptimisticLockingException) {
        throw WebApplicationException(422)
      }
    }

    throw ForbiddenException()
  }

  @Deprecated("Deprecated in Java")
  override fun updateServiceAccount(
    serviceAccountId: UUID, serviceAccount: ServiceAccount,
    holder: ServiceAccountServiceDelegate.UpdateServiceAccountHolder, securityContext: SecurityContext
  ): ServiceAccount {
    val person = authManager.from(securityContext)

    val envIds = serviceAccount.permissions.map { obj: ServiceAccountPermission -> obj.environmentId }.toSet()

    if (envIds.size < serviceAccount.permissions.size) {
      throw BadRequestException("Duplicate environment ids were passed.")
    }

    if (serviceAccount.portfolioId == null) {
      throw BadRequestException("No portfolio id found.")
    }

    if (authManager.isPortfolioAdmin(serviceAccount.portfolioId, person) || authManager.isOrgAdmin(person)) {
      return try {
        serviceAccountApi.update(
          serviceAccountId,
          person,
          serviceAccount,
          null,
          Opts().add(FillOpts.Permissions, holder.includePermissions),
          serviceAccount.portfolioId!!
        ) ?: throw NotFoundException()
      } catch (e: OptimisticLockingException) {
        throw WebApplicationException(422)
      }
    }

    throw ForbiddenException()
  }

  companion object {
    private val log = LoggerFactory.getLogger(ServiceAccountResource::class.java)
  }
}
