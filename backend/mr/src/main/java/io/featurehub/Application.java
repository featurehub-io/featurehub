package io.featurehub;

import static io.featurehub.rest.Info.APPLICATION_NAME_PROPERTY;

import io.featurehub.events.CloudEventConfigDiscoveryService;
import io.featurehub.health.MetricsHealthRegistration;
import io.featurehub.jersey.FeatureHubJerseyHost;
import io.featurehub.lifecycle.ApplicationLifecycleManager;
import io.featurehub.lifecycle.LifecycleStatus;
import io.featurehub.lifecycle.TelemetryFeature;
import io.featurehub.mr.ManagementRepositoryFeature;
import io.featurehub.mr.dacha2.Dacha2Feature;
import io.featurehub.mr.events.dacha2.CacheApi;
import io.featurehub.mr.utils.ConfigurationUtils;
import io.featurehub.web.security.saml.SamlEnvironmentalFeature;
import jakarta.inject.Singleton;
import org.glassfish.jersey.server.ResourceConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class Application {
  private static final Logger log = LoggerFactory.getLogger(Application.class);

  public static void main(String[] args) {
    System.setProperty("user.timezone", "UTC");
    System.setProperty(APPLICATION_NAME_PROPERTY, "management-repository");
    CloudEventConfigDiscoveryService.Companion.addTags("mr");
    CloudEventConfigDiscoveryService.Companion.addTags(ConfigurationUtils.Companion.getDacha1Enabled() ? "mr-dacha1" : "mr-dacha2");

    try {
      new Application().run();
    } catch (Exception e) {
      log.error("failed", e);
      // force any running Jersey context's to terminate
      ApplicationLifecycleManager.Companion.updateStatus(LifecycleStatus.TERMINATING);
      System.exit(-1);
    }
  }

  private void run() throws Exception {
    // register our resources, try and tag them as singleton as they are instantiated faster
    ResourceConfig config = new ResourceConfig(
      ManagementRepositoryFeature.class,
      SamlEnvironmentalFeature.class,
      TelemetryFeature.class
      );

    // MR's Dacha2 API (what a standalone Dacha2 calls to fill its cache) hands out environments and server-side keys.
    // With keys configured it is on the main port and every call needs a key; otherwise it is only on the internal
    // monitoring port, below.
    final boolean dacha2ApiOnMainPort = Dacha2Feature.dacha2ApiKeysExist();
    if (dacha2ApiOnMainPort) {
      config.register(Dacha2Feature.class);
    }

    // without a separate monitoring port, registerMetrics hands the callback the main (public) port's config
    final boolean dacha2ApiOnInternalPort =
      MetricsHealthRegistration.Companion.hasExternalMonitoringPort() && !dacha2ApiOnMainPort;

    MetricsHealthRegistration.Companion.registerMetrics(config, (resourceConfig, locator, binder) -> {
      if (dacha2ApiOnInternalPort) {
        if (locator != null) {
          // the internal port has its own Jersey context, so give it MR's cache for the Dacha2 API
          final CacheApi cacheApi = locator.getService(CacheApi.class);
          if (cacheApi == null) {
            throw new IllegalStateException("MR's CacheApi is not available, so the Dacha2 API cannot be served");
          }
          binder.bind(cacheApi).to(CacheApi.class).in(Singleton.class);
        }

        if (resourceConfig != null) {
          resourceConfig.register(Dacha2Feature.class);
        }
      }

      return resourceConfig;
    });

    if (!dacha2ApiOnInternalPort && !dacha2ApiOnMainPort) {
      log.warn("The Dacha2 API is not available: it is only served on the internal monitoring port (monitor.port), "
        + "or on the main port if mr.dacha2.api-keys is set. Standalone Dacha2 instances will not be able to fill their cache.");
    }

    new FeatureHubJerseyHost(config).start();

    log.info("MR Launched - (HTTP/2 payloads enabled!)");

    Thread.currentThread().join();
  }
}
