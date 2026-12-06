package io.featurehub.party

import io.featurehub.dacha.api.DachaApiKeyService
import io.featurehub.dacha.api.DachaClientFeature
import io.featurehub.dacha.api.DachaClientServiceRegistry
import io.featurehub.edge.EdgeFeature
import io.featurehub.edge.EdgeResourceFeature
import io.featurehub.events.CloudEventConfigDiscoveryService
import io.featurehub.health.MetricsHealthRegistration.Companion.registerMetrics
import io.featurehub.jersey.FeatureHubJerseyHost
import io.featurehub.lifecycle.LifecycleListeners
import io.featurehub.lifecycle.LifecyclePriority
import io.featurehub.lifecycle.LifecycleStarted
import io.featurehub.lifecycle.TelemetryFeature
import io.featurehub.mr.ManagementRepositoryFeature
import io.featurehub.mr.dacha2.Dacha2ProxyFeature
import io.featurehub.publish.ChannelConstants
import io.featurehub.rest.CacheControlFilter
import io.featurehub.rest.CorsFilter
import io.featurehub.rest.Info.Companion.APPLICATION_NAME_PROPERTY
import io.features.webhooks.features.WebhookFeature
import jakarta.inject.Inject
import org.glassfish.jersey.server.ResourceConfig
import org.slf4j.Logger
import org.slf4j.LoggerFactory

@LifecyclePriority(priority = 2)
class PartyInjectorStarter @Inject constructor(
  private val dachaServiceRegistry: DachaClientServiceRegistry,
  private val apiKeyService: DachaApiKeyService) : LifecycleStarted {
  override fun started() {
    // make sure Edge talks internally to Dacha for the current cache
    dachaServiceRegistry.registerApiKeyService(ChannelConstants.DEFAULT_CACHE_NAME, apiKeyService )
  }
}

class Application {
  private val log = LoggerFactory.getLogger(io.featurehub.Application::class.java)

  @Throws(Exception::class)
  private fun run() {
    // register our resources, try and tag them as singleton as they are instantiated faster
    val config = ResourceConfig(
      CorsFilter::class.java,
      ManagementRepositoryFeature::class.java,
      EdgeResourceFeature::class.java,
      EdgeFeature::class.java,
      // Edge -> Dacha2 and Dacha2 -> MR are both in-process here, so neither Dacha2's own REST API
      // (Dacha2EdgeApiFeature) nor MR's REST API for Dacha2 (MRDacha2ApiFeature) is mounted on any port: Edge uses the
      // cache's DachaApiKeyService binding, and Dacha2 reads MR's cache through Dacha2ProxyFeature.
      io.featurehub.dacha2.Dacha2CacheFeature::class.java,
      DachaClientFeature::class.java,
      Dacha2ProxyFeature::class.java,
      TelemetryFeature::class.java,
      CacheControlFilter::class.java,
    )

    if (WebhookFeature.enabled) {
      config.register(WebhookFeature::class.java)
    }

    LifecycleListeners.starter(PartyInjectorStarter::class.java, config)

    registerMetrics(config)

    FeatureHubJerseyHost(config).start()
    log.info("MR Launched - (HTTP/2 payloads enabled!)")

    Thread.currentThread().join()
  }

  companion object {
    private val log: Logger = LoggerFactory.getLogger(Application::class.java)

    @JvmStatic
    fun main(args: Array<String>) {
      System.setProperty("user.timezone", "UTC")
      System.setProperty("dacha1.enabled", "false")
      System.setProperty("dacha2.enabled", "true")
      System.setProperty(APPLICATION_NAME_PROPERTY, "party-server")

      CloudEventConfigDiscoveryService.addTags("dacha2", "edge-dacha2", "mr", "mr-dacha2")

      // no NATS server in the image any more, so with no external stream configured we route events in-process
      PartyEventingMode.enableLocalEventingByDefault()

      if (!PartyEventingMode.checkAndReport()) {
        System.exit(-1)
      }

      try {
        Application().run()
      } catch (e: Exception) {
        log.error("failed", e)
        System.exit(-1)
      }
    }
  }
}
