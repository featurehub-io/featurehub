package io.featurehub.mr.resources

import io.featurehub.db.api.EnvironmentLabelApi
import io.featurehub.db.api.OptimisticLockingException
import io.featurehub.mr.api.EnvironmentLabelServiceDelegate
import io.featurehub.mr.auth.AuthManagerService
import io.featurehub.mr.model.CreateEnvironmentLabel
import io.featurehub.mr.model.EnvironmentLabel
import io.featurehub.mr.model.EnvironmentLabelHistoryResult
import io.featurehub.mr.model.EnvironmentLabelList
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.UpdateEnvironmentLabel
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
 * A portfolio's environment labels. Only portfolio admins and superusers change them or read their history; anyone
 * with access to an application in the portfolio can list them, as they are shown on its environments.
 */
class EnvironmentLabelResource @Inject constructor(
  private val authManager: AuthManagerService,
  private val environmentLabelApi: EnvironmentLabelApi,
  private val portfolioFeaturePermissionUtils: PortfolioFeaturePermissionUtils
) : EnvironmentLabelServiceDelegate {

  private fun requirePortfolioAdmin(portfolioId: UUID, securityContext: SecurityContext?): Person {
    val person = authManager.from(securityContext)
    if (authManager.isOrgAdmin(person) || authManager.isPortfolioAdmin(portfolioId, person)) {
      return person
    }
    throw ForbiddenException()
  }

  private fun validName(name: String?) {
    if (name.isNullOrBlank() || name.trim().length > 60) {
      throw BadRequestException("A label needs a name of 1 to 60 characters")
    }
  }

  override fun listEnvironmentLabels(
    id: UUID,
    holder: EnvironmentLabelServiceDelegate.ListEnvironmentLabelsHolder,
    securityContext: SecurityContext
  ): EnvironmentLabelList {
    portfolioFeaturePermissionUtils.requireFeatureReadAccessInPortfolio(id, authManager.from(securityContext))
    return EnvironmentLabelList().labels(
      environmentLabelApi.list(id, holder.includeEnvironments == true) ?: throw NotFoundException()
    )
  }

  override fun getEnvironmentLabel(
    id: UUID,
    labelId: UUID,
    holder: EnvironmentLabelServiceDelegate.GetEnvironmentLabelHolder,
    securityContext: SecurityContext
  ): EnvironmentLabel {
    portfolioFeaturePermissionUtils.requireFeatureReadAccessInPortfolio(id, authManager.from(securityContext))
    return environmentLabelApi.get(id, labelId, holder.includeEnvironments == true) ?: throw NotFoundException()
  }

  override fun createEnvironmentLabel(
    id: UUID,
    createEnvironmentLabel: CreateEnvironmentLabel,
    securityContext: SecurityContext
  ): EnvironmentLabel {
    val person = requirePortfolioAdmin(id, securityContext)
    validName(createEnvironmentLabel.name)

    return try {
      environmentLabelApi.create(id, createEnvironmentLabel, person) ?: throw NotFoundException()
    } catch (e: EnvironmentLabelApi.DuplicateLabelNameException) {
      throw WebApplicationException(Response.Status.CONFLICT)
    }
  }

  override fun updateEnvironmentLabel(
    id: UUID,
    labelId: UUID,
    updateEnvironmentLabel: UpdateEnvironmentLabel,
    securityContext: SecurityContext
  ): EnvironmentLabel {
    val person = requirePortfolioAdmin(id, securityContext)
    validName(updateEnvironmentLabel.name)

    return try {
      environmentLabelApi.update(id, labelId, updateEnvironmentLabel, person)
    } catch (e: EnvironmentLabelApi.LabelNotFoundException) {
      throw NotFoundException()
    } catch (e: EnvironmentLabelApi.DuplicateLabelNameException) {
      throw WebApplicationException(Response.Status.CONFLICT)
    } catch (e: OptimisticLockingException) {
      throw WebApplicationException(Response.Status.CONFLICT)
    }
  }

  override fun deleteEnvironmentLabel(id: UUID, labelId: UUID, version: Long, securityContext: SecurityContext) {
    val person = requirePortfolioAdmin(id, securityContext)

    try {
      environmentLabelApi.delete(id, labelId, version, person)
    } catch (e: EnvironmentLabelApi.LabelNotFoundException) {
      throw NotFoundException()
    } catch (e: OptimisticLockingException) {
      throw WebApplicationException(Response.Status.CONFLICT)
    }
  }

  override fun getEnvironmentLabelHistory(
    id: UUID,
    labelId: UUID,
    holder: EnvironmentLabelServiceDelegate.GetEnvironmentLabelHistoryHolder,
    securityContext: SecurityContext
  ): EnvironmentLabelHistoryResult {
    requirePortfolioAdmin(id, securityContext)
    return environmentLabelApi.history(id, labelId, holder.max, holder.page)
  }
}
