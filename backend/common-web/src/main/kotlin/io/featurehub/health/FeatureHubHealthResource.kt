package io.featurehub.health

import io.featurehub.lifecycle.ApplicationLifecycleManager
import jakarta.inject.Inject
import jakarta.inject.Singleton
import jakarta.ws.rs.GET
import jakarta.ws.rs.Path
import jakarta.ws.rs.core.Response
import org.glassfish.hk2.api.ServiceLocator
import org.slf4j.Logger
import org.slf4j.LoggerFactory

/**
 * Liveness says only whether the process is alive: it has started or is starting, and is not shutting down. It must
 * not depend on anything outside the process (the database, the messaging layer), or an outage there would have every
 * pod restarted at once, all then starting against whatever is recovering. Readiness checks every health source.
 */
@Singleton
@Path("/health")
class FeatureHubHealthResource
  @Inject constructor(private val serviceLocator: ServiceLocator) {
  private val log: Logger = LoggerFactory.getLogger(FeatureHubHealthResource::class.java)

  private val healthSources: List<HealthSource> by lazy {
    serviceLocator.getAllServices(HealthSource::class.java).toList()
  }

  private fun allHealthy(): Boolean {
    var healthy = true

    for (hs in healthSources) {
      if (!hs.healthy) {
        log.error("Health source {} is failing", hs.sourceName)
        healthy = false
      }
    }

    return healthy
  }

  @GET
  @Path("/liveness")
  fun liveness(): Response {
    return if (ApplicationLifecycleManager.isAlive()) Response.ok().build() else Response.serverError().build()
  }

  @GET
  @Path("/readiness")
  fun readyness(): Response {
    return if (allHealthy()) Response.ok().build() else Response.serverError().build()
  }

  @GET
  @Path("/readyness")
  fun readyness2(): Response {
    return readyness()
  }
}
