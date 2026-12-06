package io.featurehub.party

import io.featurehub.dacha.api.DachaApiKeyService
import io.featurehub.dacha.api.DachaClientFeature
import io.featurehub.dacha.api.DachaClientServiceRegistry
import io.featurehub.edge.EdgeFeature
import io.featurehub.edge.EdgeResourceFeature
import io.featurehub.events.CloudEventConfigDiscoveryService
import io.featurehub.health.MetricsHealthRegistration.Companion.hasExternalMonitoringPort
import io.featurehub.health.MetricsHealthRegistration.Companion.registerMetrics
import io.featurehub.jersey.FeatureHubJerseyHost
import io.featurehub.lifecycle.LifecycleListeners
import io.featurehub.lifecycle.LifecyclePriority
import io.featurehub.lifecycle.LifecycleStarted
import io.featurehub.lifecycle.TelemetryFeature
import io.featurehub.mr.ManagementRepositoryFeature
import io.featurehub.mr.dacha2.MRDacha2ApiFeature
import io.featurehub.mr.dacha2.Dacha2ProxyFeature
import io.featurehub.mr.events.dacha2.CacheApi
import io.featurehub.publish.ChannelConstants
import io.featurehub.rest.CacheControlFilter
import io.featurehub.rest.CorsFilter
import io.featurehub.rest.Info.Companion.APPLICATION_NAME_PROPERTY
import io.features.webhooks.features.WebhookFeature
import jakarta.inject.Inject
import jakarta.inject.Singleton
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
      io.featurehub.dacha2.Dacha2CacheFeature::class.java,
      DachaClientFeature::class.java,
      // dacha2 reads MR's cache in-process. The MR REST API for dacha2 hands out environments and server-side keys,
      // so it is never on the main port unprotected: it is on the internal monitoring port below, or on the main port
      // only when mr.dacha2.api-keys is set (ManagementRepositoryFeature), and then every call needs a key.
      Dacha2ProxyFeature::class.java,
      TelemetryFeature::class.java,
      CacheControlFilter::class.java,
    )

    if (WebhookFeature.enabled) {
      config.register(WebhookFeature::class.java)
    }

    LifecycleListeners.starter(PartyInjectorStarter::class.java, config)

    registerMetrics(config) { resourceConfig, locator, binder ->
      // the internal monitoring port (monitor.port) gets its own Jersey context, so give it MR's cache
      if (locator != null) {
        binder?.bind(locator.getService(CacheApi::class.java))?.to(CacheApi::class.java)?.`in`(Singleton::class.java)
      }

      // only on a separate monitoring port: without one, resourceConfig is the main (public) port. With keys
      // configured it is on the main port instead, and every call needs a key
      if (resourceConfig != null && hasExternalMonitoringPort() && !MRDacha2ApiFeature.dacha2ApiKeysExist()) {
        resourceConfig.register(MRDacha2ApiFeature::class.java)
      }

      resourceConfig
    }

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
