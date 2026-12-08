package io.featurehub.mr.resources

import io.featurehub.db.api.EnvironmentApi
import io.featurehub.db.api.FeatureHistoryApi
import io.featurehub.mr.api.FeatureHistoryServiceDelegate
import io.featurehub.mr.auth.AuthManagerService
import io.featurehub.mr.model.FeatureHistoryList
import io.featurehub.mr.model.FeatureHistoryOrder
import jakarta.inject.Inject
import jakarta.ws.rs.NotFoundException
import jakarta.ws.rs.core.SecurityContext
import java.util.*

class FeatureHistoryResource @Inject constructor(private val authManager: AuthManagerService,
                                                 private val featureHistoryApi: FeatureHistoryApi,
                                                 private val environmentApi: EnvironmentApi) : FeatureHistoryServiceDelegate {
  override fun listFeatureHistory(
    appId: UUID,
    holder: FeatureHistoryServiceDelegate.ListFeatureHistoryHolder,
    ctx: SecurityContext
  ): FeatureHistoryList {
    val person = authManager.from(ctx)
    val environmentUserHasAccessTo = environmentApi.getEnvironmentsUserCanAccess(appId, person.id!!.id) ?: throw NotFoundException()

    // an empty list from getEnvironmentsUserCanAccess means every environment (a superuser or portfolio admin), and
    // listHistory reads an empty list the same way
    var envs = environmentUserHasAccessTo
    // if they asked for particular environments
    if (holder.environmentIds?.isNotEmpty() == true) {
      if (environmentUserHasAccessTo.isNotEmpty()) {
        // limited environments they can see
        envs = holder.environmentIds.filter { environmentUserHasAccessTo.contains(it) }

        // none of the ones they asked for: this must not become "every environment"
        if (envs.isEmpty()) {
          return FeatureHistoryList().max(0).items(listOf())
        }
      } else { // else they can see any environments as they are a superuser
        envs = holder.environmentIds
      }
    }

    return featureHistoryApi.listHistory(appId, envs, holder.versions ?: listOf(),
      holder.featureKeys ?: listOf(), holder.featureIds ?: listOf(),
      holder.max, holder.startAt,  holder.order == FeatureHistoryOrder.DESC)
  }
}
