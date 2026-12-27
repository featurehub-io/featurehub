package io.featurehub.mr.resources

import io.featurehub.db.api.EnvironmentPolicyApi
import io.featurehub.db.api.OptimisticLockingException
import io.featurehub.mr.api.EnvironmentPolicyServiceDelegate
import io.featurehub.mr.auth.AuthManagerService
import io.featurehub.mr.model.CreateEnvironmentPolicy
import io.featurehub.mr.model.EnvironmentPolicy
import io.featurehub.mr.model.EnvironmentPolicyHistoryResult
import io.featurehub.mr.model.EnvironmentPolicyList
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.UpdateEnvironmentPolicy
import io.featurehub.mr.utils.PortfolioFeaturePermissionUtils
import jakarta.inject.Inject
import jakarta.ws.rs.BadRequestException
import jakarta.ws.rs.ForbiddenException
import jakarta.ws.rs.NotFoundException
import jakarta.ws.rs.WebApplicationException
import jakarta.ws.rs.core.Response
import jakarta.ws.rs.core.SecurityContext
import java.util.UUID

/**
 * A portfolio's environment policies. Only portfolio admins and superusers change them, read their history or see which
 * environments have them; anyone with access to an application in the portfolio can list them, as they are shown on
 * its environments.
 */
class EnvironmentPolicyResource @Inject constructor(
  private val authManager: AuthManagerService,
  private val environmentPolicyApi: EnvironmentPolicyApi,
  private val portfolioFeaturePermissionUtils: PortfolioFeaturePermissionUtils
) : EnvironmentPolicyServiceDelegate {

  private fun requirePortfolioAdmin(portfolioId: UUID, securityContext: SecurityContext?): Person {
    val person = authManager.from(securityContext)
    if (authManager.isOrgAdmin(person) || authManager.isPortfolioAdmin(portfolioId, person)) {
      return person
    }
    throw ForbiddenException()
  }

  /**
   * Anyone with access to an application in the portfolio may read its policies, but which environments have them only
   * a portfolio admin or superuser may: they are the portfolio's every application and environment, which others may
   * not be able to see. Who last changed a policy is likewise only theirs to see, as its history is.
   *
   * @return whether they are a portfolio admin or superuser
   */
  private fun requireReader(portfolioId: UUID, includeEnvironments: Boolean, securityContext: SecurityContext?): Boolean {
    val person = authManager.from(securityContext)
    if (authManager.isOrgAdmin(person) || authManager.isPortfolioAdmin(portfolioId, person)) {
      return true
    }
    if (includeEnvironments) {
      throw ForbiddenException()
    }
    portfolioFeaturePermissionUtils.requireFeatureReadAccessInPortfolio(portfolioId, person)
    return false
  }

  private fun forReader(policy: EnvironmentPolicy, admin: Boolean): EnvironmentPolicy =
    if (admin) policy else policy.whoUpdated(null)

  private fun validName(name: String?) {
    if (name.isNullOrBlank() || name.trim().length > 60) {
      throw BadRequestException("A policy needs a name of 1 to 60 characters")
    }
  }

  private fun validDescription(description: String?) {
    if (description != null && description.trim().length > 300) {
      throw BadRequestException("A policy's description can be up to 300 characters")
    }
  }

  override fun listEnvironmentPolicies(
    id: UUID,
    holder: EnvironmentPolicyServiceDelegate.ListEnvironmentPoliciesHolder,
    securityContext: SecurityContext
  ): EnvironmentPolicyList {
    val admin = requireReader(id, holder.includeEnvironments == true, securityContext)
    return EnvironmentPolicyList().policies(
      (environmentPolicyApi.list(id, holder.includeEnvironments == true) ?: throw NotFoundException())
        .map { forReader(it, admin) }
    )
  }

  override fun getEnvironmentPolicy(
    id: UUID,
    policyId: UUID,
    holder: EnvironmentPolicyServiceDelegate.GetEnvironmentPolicyHolder,
    securityContext: SecurityContext
  ): EnvironmentPolicy {
    val admin = requireReader(id, holder.includeEnvironments == true, securityContext)
    return forReader(
      environmentPolicyApi.get(id, policyId, holder.includeEnvironments == true) ?: throw NotFoundException(), admin)
  }

  override fun createEnvironmentPolicy(
    id: UUID,
    createEnvironmentPolicy: CreateEnvironmentPolicy,
    securityContext: SecurityContext
  ): EnvironmentPolicy {
    val person = requirePortfolioAdmin(id, securityContext)
    validName(createEnvironmentPolicy.name)
    validDescription(createEnvironmentPolicy.description)

    return try {
      environmentPolicyApi.create(id, createEnvironmentPolicy, person) ?: throw NotFoundException()
    } catch (e: EnvironmentPolicyApi.DuplicatePolicyNameException) {
      throw WebApplicationException(Response.Status.CONFLICT)
    }
  }

  override fun updateEnvironmentPolicy(
    id: UUID,
    policyId: UUID,
    updateEnvironmentPolicy: UpdateEnvironmentPolicy,
    securityContext: SecurityContext
  ): EnvironmentPolicy {
    val person = requirePortfolioAdmin(id, securityContext)
    validName(updateEnvironmentPolicy.name)
    validDescription(updateEnvironmentPolicy.description)

    return try {
      environmentPolicyApi.update(id, policyId, updateEnvironmentPolicy, person)
    } catch (e: EnvironmentPolicyApi.PolicyNotFoundException) {
      throw NotFoundException()
    } catch (e: EnvironmentPolicyApi.DuplicatePolicyNameException) {
      throw WebApplicationException(Response.Status.CONFLICT)
    } catch (e: OptimisticLockingException) {
      throw WebApplicationException(Response.Status.CONFLICT)
    }
  }

  override fun deleteEnvironmentPolicy(
    id: UUID,
    policyId: UUID,
    version: Long,
    holder: EnvironmentPolicyServiceDelegate.DeleteEnvironmentPolicyHolder,
    securityContext: SecurityContext
  ) {
    val person = requirePortfolioAdmin(id, securityContext)

    try {
      environmentPolicyApi.delete(id, policyId, version, holder.replacementId, person)
    } catch (e: EnvironmentPolicyApi.PolicyNotFoundException) {
      throw NotFoundException()
    } catch (e: OptimisticLockingException) {
      throw WebApplicationException(Response.Status.CONFLICT)
    } catch (e: EnvironmentPolicyApi.PolicyNotInPortfolioException) {
      throw BadRequestException("The replacement must be another of the portfolio's policies")
    } catch (e: EnvironmentPolicyApi.ProductionPolicyCantBeRemovedException) {
      throw BadRequestException("The portfolio's original production policy can't be removed: an environment created " +
        "or set as a production one gets it")
    }
  }

  override fun getEnvironmentPolicyHistory(
    id: UUID,
    policyId: UUID,
    holder: EnvironmentPolicyServiceDelegate.GetEnvironmentPolicyHistoryHolder,
    securityContext: SecurityContext
  ): EnvironmentPolicyHistoryResult {
    requirePortfolioAdmin(id, securityContext)
    return environmentPolicyApi.history(id, policyId, holder.max, holder.page) ?: throw NotFoundException()
  }
}
