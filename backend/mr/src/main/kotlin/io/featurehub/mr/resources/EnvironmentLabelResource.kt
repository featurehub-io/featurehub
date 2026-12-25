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
 * A portfolio's environment labels. Only portfolio admins and superusers change them, read their history or see which
 * environments have them; anyone with access to an application in the portfolio can list them, as they are shown on
 * its environments.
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

  /**
   * Anyone with access to an application in the portfolio may read its labels, but which environments have them only
   * a portfolio admin or superuser may: they are the portfolio's every application and environment, which others may
   * not be able to see. Who last changed a label is likewise only theirs to see, as its history is.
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

  private fun forReader(label: EnvironmentLabel, admin: Boolean): EnvironmentLabel =
    if (admin) label else label.whoUpdated(null)

  private fun validName(name: String?) {
    if (name.isNullOrBlank() || name.trim().length > 60) {
      throw BadRequestException("A label needs a name of 1 to 60 characters")
    }
  }

  private fun validDescription(description: String?) {
    if (description != null && description.trim().length > 300) {
      throw BadRequestException("A label's description can be up to 300 characters")
    }
  }

  override fun listEnvironmentLabels(
    id: UUID,
    holder: EnvironmentLabelServiceDelegate.ListEnvironmentLabelsHolder,
    securityContext: SecurityContext
  ): EnvironmentLabelList {
    val admin = requireReader(id, holder.includeEnvironments == true, securityContext)
    return EnvironmentLabelList().labels(
      (environmentLabelApi.list(id, holder.includeEnvironments == true) ?: throw NotFoundException())
        .map { forReader(it, admin) }
    )
  }

  override fun getEnvironmentLabel(
    id: UUID,
    labelId: UUID,
    holder: EnvironmentLabelServiceDelegate.GetEnvironmentLabelHolder,
    securityContext: SecurityContext
  ): EnvironmentLabel {
    val admin = requireReader(id, holder.includeEnvironments == true, securityContext)
    return forReader(
      environmentLabelApi.get(id, labelId, holder.includeEnvironments == true) ?: throw NotFoundException(), admin)
  }

  override fun createEnvironmentLabel(
    id: UUID,
    createEnvironmentLabel: CreateEnvironmentLabel,
    securityContext: SecurityContext
  ): EnvironmentLabel {
    val person = requirePortfolioAdmin(id, securityContext)
    validName(createEnvironmentLabel.name)
    validDescription(createEnvironmentLabel.description)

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
    validDescription(updateEnvironmentLabel.description)

    return try {
      environmentLabelApi.update(id, labelId, updateEnvironmentLabel, person)
    } catch (e: EnvironmentLabelApi.LabelNotFoundException) {
      throw NotFoundException()
    } catch (e: EnvironmentLabelApi.DuplicateLabelNameException) {
      throw WebApplicationException(Response.Status.CONFLICT)
    } catch (e: OptimisticLockingException) {
      throw WebApplicationException(Response.Status.CONFLICT)
    } catch (e: EnvironmentLabelApi.ProductionLabelMustBeShownAsProductionException) {
      throw BadRequestException("The portfolio's production label is always shown as production: an environment " +
        "that isn't a production one simply doesn't have it")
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
    } catch (e: EnvironmentLabelApi.ProductionLabelCantBeRemovedException) {
      throw BadRequestException("The portfolio's production label is kept for compatibility and can't be removed: " +
        "an environment that isn't a production one simply doesn't have it")
    }
  }

  override fun getEnvironmentLabelHistory(
    id: UUID,
    labelId: UUID,
    holder: EnvironmentLabelServiceDelegate.GetEnvironmentLabelHistoryHolder,
    securityContext: SecurityContext
  ): EnvironmentLabelHistoryResult {
    requirePortfolioAdmin(id, securityContext)
    return environmentLabelApi.history(id, labelId, holder.max, holder.page) ?: throw NotFoundException()
  }
}
