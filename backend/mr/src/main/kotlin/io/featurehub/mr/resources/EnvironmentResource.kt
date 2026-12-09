package io.featurehub.mr.resources

import io.featurehub.db.api.ApplicationApi
import io.featurehub.db.api.EnvironmentApi
import io.featurehub.db.api.FillOpts
import io.featurehub.db.api.OptimisticLockingException
import io.featurehub.db.api.Opts
import io.featurehub.encryption.WebhookEncryptionFeature
import io.featurehub.mr.api.EnvironmentServiceDelegate
import io.featurehub.mr.auth.AuthManagerService
import io.featurehub.mr.model.CreateEnvironment
import io.featurehub.mr.model.Environment
import io.featurehub.mr.model.UpdateEnvironmentV2
import io.featurehub.mr.utils.ApplicationUtils
import jakarta.inject.Inject
import jakarta.ws.rs.BadRequestException
import jakarta.ws.rs.ForbiddenException
import jakarta.ws.rs.NotFoundException
import jakarta.ws.rs.WebApplicationException
import jakarta.ws.rs.core.Response
import jakarta.ws.rs.core.SecurityContext
import org.slf4j.LoggerFactory
import java.util.*

class EnvironmentResource @Inject constructor(
  private val authManager: AuthManagerService,
  private val environmentApi: EnvironmentApi,
  private val applicationApi: ApplicationApi,
  private val applicationUtils: ApplicationUtils
) : EnvironmentServiceDelegate {

  @Deprecated("Deprecated in Java", ReplaceWith("createEnvironmentOnApplication(id, environment, securityContext)"))
  override fun createEnvironment(
    id: UUID,
    environment: CreateEnvironment,
    securityContext: SecurityContext?
  ): Environment {
    return createEnvironmentOnApplication(id, environment, securityContext)
  }

  override fun createEnvironmentOnApplication(
    id: UUID,
    environment: CreateEnvironment,
    securityContext: SecurityContext?
  ): Environment {
    val current = authManager.from(securityContext)
    var hasPermission = authManager.isOrgAdmin(current)
    if (!hasPermission) {
      val application = applicationApi.getApplication(id, Opts.empty()) ?: throw NotFoundException()
      hasPermission = authManager.isPortfolioAdmin(application.portfolioId, current, null)
    }
    if (hasPermission) {
      return try {
        environmentApi.create(environment, id, current) ?: throw NotFoundException()
      } catch (e: EnvironmentApi.DuplicateEnvironmentException) {
        throw WebApplicationException(Response.Status.CONFLICT)
      } catch (e: EnvironmentApi.InvalidEnvironmentChangeException) {
        throw BadRequestException()
      }
    }
    throw ForbiddenException()
  }

  override fun deleteEnvironment(
    eid: UUID,
    holder: EnvironmentServiceDelegate.DeleteEnvironmentHolder,
    securityContext: SecurityContext
  ): Boolean {
    val current = authManager.who(securityContext)
    return if (authManager.isOrgAdmin(current) ||
      authManager.isPortfolioAdminOfEnvironment(eid, current)
    ) {
      environmentApi.delete(eid)
    } else false
  }

  override fun environmentOrdering(
    id: UUID, environments: List<Environment>,
    securityContext: SecurityContext
  ): List<Environment> {
    val perm = applicationUtils.check(securityContext, id)
    return environmentApi.setOrdering(perm.app, environments) ?: throw BadRequestException()
  }

  override fun findEnvironments(
    id: UUID,
    holder: EnvironmentServiceDelegate.FindEnvironmentsHolder,
    securityContext: SecurityContext
  ): List<Environment> {
    val current = authManager.from(securityContext)
    var options = Opts().add(FillOpts.Acls, holder.includeAcls)
      .add(FillOpts.Features, holder.includeFeatures)
      .add(FillOpts.Details, holder.includeDetails)

    // the group permissions of each environment are only for those who administer the application's portfolio
    if (options.contains(FillOpts.Acls) && !authManager.isOrgAdmin(current)) {
      val portfolioId = applicationApi.getApplication(id, Opts.empty())?.portfolioId
      if (portfolioId == null || !authManager.isPortfolioAdmin(portfolioId, current, null)) {
        options = options.minus(*adminOnlyOptions)
      }
    }

    return environmentApi.search(id, holder.filter, holder.order, options, current)
  }

  override fun getEnvironment(
    eid: UUID,
    holder: EnvironmentServiceDelegate.GetEnvironmentHolder,
    securityContext: SecurityContext
  ): Environment {
    val current = authManager.from(securityContext)
    val options = Opts()
      .add(FillOpts.Acls, holder.includeAcls)
      .add(FillOpts.Features, holder.includeFeatures)
      .add(FillOpts.ServiceAccounts, holder.includeServiceAccounts)
      .add(FillOpts.SdkURL, holder.includeSdkUrl)
      .add(FillOpts.Details, holder.includeDetails)

    if (WebhookEncryptionFeature.isWebhookDecryptionEnabled) {
      options.add(FillOpts.DecryptWebhookDetails, holder.decryptWebhookDetails)
    }

    val found = environmentApi[eid, optionsFor(current, eid, options), current]
    if (found == null) {
      log.warn("User had no access to environment `{}` or it didn't exist.", eid)
      throw ForbiddenException()
    }
    return found
  }

  @Deprecated("Deprecated in Java")
  override fun updateEnvironment(
    eid: UUID, environment: Environment, holder: EnvironmentServiceDelegate.UpdateEnvironmentHolder,
    securityContext: SecurityContext
  ): Environment {
    val current = authManager.from(securityContext)

    // the environment changed is the one in the path, so that is the one they must be allowed to change: a body
    // naming another environment would otherwise authorise one and change the other
    if (environment.id != null && environment.id != eid) {
      throw BadRequestException("The environment in the body is not the one in the path")
    }

    if (authManager.isOrgAdmin(current) ||
      authManager.isPortfolioAdminOfEnvironment(eid, current)
    ) {
      val update = try {
        environmentApi.update(
          eid, environment, Opts().add(
            FillOpts.Acls,
            holder.includeAcls
          ).add(FillOpts.Features, holder.includeFeatures).add(FillOpts.Details, holder.includeDetails)
        ) ?: throw NotFoundException()
      } catch (e: OptimisticLockingException) {
        throw WebApplicationException(422)
      } catch (e: EnvironmentApi.DuplicateEnvironmentException) {
        throw WebApplicationException(Response.Status.CONFLICT)
      } catch (e: EnvironmentApi.InvalidEnvironmentChangeException) {
        throw BadRequestException()
      }

      return update
    }
    throw ForbiddenException()
  }

  override fun updateEnvironmentOnApplication(
    id: UUID,
    environment: UpdateEnvironmentV2,
    holder: EnvironmentServiceDelegate.UpdateEnvironmentOnApplicationHolder,
    securityContext: SecurityContext?
  ): Environment {
    val person = authManager.who(securityContext)
    if (authManager.isOrgAdmin(person) || authManager.isPortfolioAdminOfEnvironment(environment.id, person)
    ) {
      return try {
        environmentApi.update(
          id, environment, Opts().add(FillOpts.Details, holder.includeDetails)
        ) ?: throw NotFoundException()
      } catch (e: OptimisticLockingException) {
        throw WebApplicationException(422)
      } catch (e: EnvironmentApi.DuplicateEnvironmentException) {
        throw WebApplicationException(Response.Status.CONFLICT)
      } catch (e: EnvironmentApi.InvalidEnvironmentChangeException) {
        throw BadRequestException()
      }
    }
    throw ForbiddenException()
  }

  /**
   * Anyone in a group of the portfolio can read an environment, but its service accounts (with their API keys and SDK
   * URLs), decrypted webhook secrets and group permissions are only for those who administer it.
   */
  private fun optionsFor(current: io.featurehub.mr.model.Person, eid: UUID, options: Opts): Opts {
    if (adminOnlyOptions.none { options.contains(it) }) {
      return options
    }

    if (authManager.isOrgAdmin(current) || authManager.isPortfolioAdminOfEnvironment(eid, current)) {
      return options
    }

    return options.minus(*adminOnlyOptions)
  }

  companion object {
    private val log = LoggerFactory.getLogger(EnvironmentResource::class.java)

    private val adminOnlyOptions = arrayOf(
      FillOpts.Acls, FillOpts.ServiceAccounts, FillOpts.SdkURL, FillOpts.DecryptWebhookDetails
    )
  }
}
