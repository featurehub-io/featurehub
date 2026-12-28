package io.featurehub.db.scheduledrollout

import io.featurehub.db.api.ScheduledRolloutApi
import io.featurehub.db.api.ScheduledRolloutTickNowApi
import io.featurehub.lifecycle.LifecycleListeners
import io.featurehub.systemcfg.KnownSystemConfigSource
import jakarta.inject.Singleton
import jakarta.ws.rs.core.Feature
import jakarta.ws.rs.core.FeatureContext
import org.glassfish.jersey.internal.inject.AbstractBinder

/**
 * What scheduled rollouts need, for whatever changes or reads them. It runs none of their points: see
 * [ScheduledRolloutPollerFeature].
 */
class ScheduledRolloutFeature : Feature {
  override fun configure(context: FeatureContext): Boolean {
    context.register(object : AbstractBinder() {
      override fun configure() {
        // ranked below the one a host of several organisations binds
        bind(SingleOrganisation::class.java).to(ScheduledRolloutOrganisations::class.java).`in`(Singleton::class.java).ranked(-1)
        bind(DatabaseClock::class.java).to(ScheduledRolloutClock::class.java).`in`(Singleton::class.java)
        listOf(
          ScheduledRolloutSettings::class.java, ScheduledRolloutPermissions::class.java, ScheduledRolloutFeatureValues::class.java,
          ScheduledRolloutConfiguration::class.java, ScheduledRolloutConverter::class.java, ScheduledRolloutCopies::class.java,
          ScheduledRolloutPulls::class.java,
          ScheduledRolloutRelocker::class.java, ScheduledRolloutNotices::class.java, ScheduledRolloutExecutor::class.java,
          ScheduledRolloutStepBacks::class.java, ScheduledRolloutMaintenance::class.java
        ).forEach { bindAsContract(it).`in`(Singleton::class.java) }
        bind(ScheduledRolloutConfig::class.java).to(ScheduledRolloutConfig::class.java).to(KnownSystemConfigSource::class.java)
          .`in`(Singleton::class.java)
        bind(ScheduledRolloutSqlApi::class.java).to(ScheduledRolloutApi::class.java).to(ScheduledRolloutTickNowApi::class.java)
          .`in`(Singleton::class.java)
      }
    })
    return true
  }
}

/** Runs the points of scheduled rollouts. A server needs one, however many applications it has that register the database's. */
class ScheduledRolloutPollerFeature : Feature {
  override fun configure(context: FeatureContext): Boolean {
    LifecycleListeners.wrap(ScheduledRolloutPoller::class.java, context)
    return true
  }
}
