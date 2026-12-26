package io.featurehub.mr.resources

import io.featurehub.db.api.ApplicationRolloutStrategyApi
import io.featurehub.db.api.FillOpts
import io.featurehub.db.api.Opts
import io.featurehub.db.api.RolloutStrategyValidator
import io.featurehub.mr.api.ApplicationRolloutStrategyServiceDelegate
import io.featurehub.mr.model.*
import io.featurehub.mr.utils.ApplicationUtils
import jakarta.annotation.security.PermitAll
import jakarta.inject.Inject
import jakarta.ws.rs.ForbiddenException
import jakarta.ws.rs.NotFoundException
import jakarta.ws.rs.WebApplicationException
import jakarta.ws.rs.core.MediaType
import jakarta.ws.rs.core.Response
import jakarta.ws.rs.core.SecurityContext
import org.slf4j.LoggerFactory
import java.util.*

class ApplicationRolloutStrategyResource @Inject constructor(
  private val applicationUtils: ApplicationUtils,
  private val applicationRolloutStrategyApi: ApplicationRolloutStrategyApi, private val validator: RolloutStrategyValidator
) : ApplicationRolloutStrategyServiceDelegate {
  override fun createApplicationStrategy(
    appId: UUID,
    createRolloutStrategy: CreateApplicationRolloutStrategy,
    holder: ApplicationRolloutStrategyServiceDelegate.CreateApplicationStrategyHolder,
    securityContext: SecurityContext
  ): ApplicationRolloutStrategy {
    val person = applicationUtils.applicationStrategyCreate(securityContext, appId)

    try {
      return applicationRolloutStrategyApi.createStrategy(
        appId, createRolloutStrategy, person,
        Opts().add(FillOpts.SimplePeople, holder.includeWhoChanged)
      ) ?: throw NotFoundException()
    } catch (e: ApplicationRolloutStrategyApi.DuplicateNameException) {
      throw WebApplicationException("Duplicate name", 409)
    } catch (e: RolloutStrategyValidator.UnsafeRegexException) {
      throw WebApplicationException(
        Response.status(422).type(MediaType.TEXT_PLAIN_TYPE).entity(e.message).build()
      )
    }
  }

  override fun deleteApplicationStrategy(
    appId: UUID,
    appStrategyId: UUID,
    holder: ApplicationRolloutStrategyServiceDelegate.DeleteApplicationStrategyHolder,
    securityContext: SecurityContext
  ) {
    val person = applicationUtils.applicationStrategyDelete(securityContext, appId)

    if (!applicationRolloutStrategyApi.archiveStrategy(appId, appStrategyId, person)) {
      throw NotFoundException()
    }
  }

  override fun getApplicationStrategy(
    appId: UUID,
    appStrategyId: UUID,
    holder: ApplicationRolloutStrategyServiceDelegate.GetApplicationStrategyHolder,
    securityContext: SecurityContext
  ): ApplicationRolloutStrategy {
    applicationUtils.applicationStrategyReadCheck(securityContext, appId)

    log.info("getApplicationStrategy: {}", holder)

    return applicationRolloutStrategyApi.getStrategy(
      appId, appStrategyId, Opts().add(
        FillOpts.SimplePeople,
        holder.includeWhoChanged
      ).add(FillOpts.Usage, holder.includeUsage)
    ) ?: throw NotFoundException()
  }

  override fun listApplicationStrategies(
    appId: UUID,
    holder: ApplicationRolloutStrategyServiceDelegate.ListApplicationStrategiesHolder,
    securityContext: SecurityContext
  ): ApplicationRolloutStrategyList {
    applicationUtils.applicationStrategyReadCheck(securityContext, appId)

    return applicationRolloutStrategyApi.listStrategies(
      appId,
      holder.page ?: 0, holder.max ?: 20, holder.filter,
      true == holder.includeArchived,
      holder.sortOrder,
      Opts().add(FillOpts.SimplePeople, holder.includeWhoChanged).add(FillOpts.Usage, holder.includeUsage)
    )
  }

  override fun updateApplicationStrategy(
    appId: UUID,
    appStrategyId: UUID,
    updateApplicationRolloutStrategy: UpdateApplicationRolloutStrategy,
    holder: ApplicationRolloutStrategyServiceDelegate.UpdateApplicationStrategyHolder,
    securityContext: SecurityContext
  ): ApplicationRolloutStrategy {
    val person = applicationUtils.applicationStrategyEdit(securityContext, appId)

    return try {
      applicationRolloutStrategyApi.updateStrategy(
        appId, appStrategyId, updateApplicationRolloutStrategy, person,
        Opts().add(FillOpts.SimplePeople, holder.includeWhoChanged)
      ) ?: throw ForbiddenException()
    } catch (e: ApplicationRolloutStrategyApi.DuplicateNameException) {
      throw WebApplicationException("Duplicate name", 409)
    } catch (e: RolloutStrategyValidator.UnsafeRegexException) {
      throw WebApplicationException(
        Response.status(422).type(MediaType.TEXT_PLAIN_TYPE).entity(e.message).build()
      )
    }
  }

  @PermitAll
  override fun validate(
    appId: UUID, req: RolloutStrategyValidationRequest,
    securityContext: SecurityContext
  ): RolloutStrategyValidationResponse {
    val validationFailure = validator.validateStrategies(null, req.customStrategies, req.sharedStrategies)
    return RolloutStrategyValidationResponse()
      .customStategyViolations(
        validationFailure.customStrategyViolations.entries
          .map { (key, value): Map.Entry<RolloutStrategy, Set<RolloutStrategyViolation>> ->
            CustomRolloutStrategyViolation().strategy(
              key
            ).violations(value.toList())
          })
      .violations(validationFailure.collectionViolationType.toList())
  }

  companion object {
    private val log = LoggerFactory.getLogger(ApplicationRolloutStrategyResource::class.java)
  }
}
