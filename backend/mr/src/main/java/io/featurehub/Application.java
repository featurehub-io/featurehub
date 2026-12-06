package io.featurehub;

import static io.featurehub.rest.Info.APPLICATION_NAME_PROPERTY;

import io.featurehub.events.CloudEventConfigDiscoveryService;
import io.featurehub.health.MetricsHealthRegistration;
import java.util.List;
import io.featurehub.jersey.FeatureHubJerseyHost;
import io.featurehub.lifecycle.ApplicationLifecycleManager;
import io.featurehub.lifecycle.LifecycleStatus;
import io.featurehub.lifecycle.TelemetryFeature;
import io.featurehub.mr.ManagementRepositoryFeature;
import io.featurehub.mr.dacha2.MRDacha2ApiFeature;
import io.featurehub.mr.events.common.CacheSource;
import io.featurehub.mr.events.redis.RedisFullSync;
import io.featurehub.mr.maintenance.MaintenanceCachePublisher;
import io.featurehub.mr.maintenance.MaintenancePublishResource;
import io.featurehub.mr.maintenance.MaintenancePublisher;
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
    final boolean dacha2ApiOnMainPort = MRDacha2ApiFeature.dacha2ApiKeysExist();
    if (dacha2ApiOnMainPort) {
      config.register(MRDacha2ApiFeature.class);
    }

    // the maintenance publish-all endpoint is ONLY ever registered on the separate (internal) monitoring port, never on
    // the main port, as it is not authenticated. It is only reachable from inside the cluster (e.g. kubectl port-forward).
    final boolean maintenanceEndpoint = MetricsHealthRegistration.Companion.hasExternalMonitoringPort();

    // only MR's monitoring port routes /maintenance/* - no other application serves it
    final List<String> monitorPrefixes = maintenanceEndpoint ? List.of("/maintenance/*") : List.of();

    MetricsHealthRegistration.Companion.registerMetrics(config, monitorPrefixes, (resourceConfig, locator, binder) -> {
      // only on a separate monitoring port: without one, resourceConfig is the main (public) port
      final boolean dacha2ApiOnInternalPort = maintenanceEndpoint && !dacha2ApiOnMainPort;

      if (locator != null) {
        if (dacha2ApiOnInternalPort) {
          // the internal port has its own Jersey context, so give it MR's cache for the Dacha2 API
          final CacheApi cacheApi = locator.getService(CacheApi.class);
          if (cacheApi == null) {
            throw new IllegalStateException("MR's CacheApi is not available, so the Dacha2 API cannot be served");
          }
          binder.bind(cacheApi).to(CacheApi.class).in(Singleton.class);
        }

        if (maintenanceEndpoint) {
          // either may be missing (cache publishing disabled, redis not configured)
          binder.bind(new MaintenancePublisher(locator.getService(CacheSource.class), locator.getService(RedisFullSync.class)))
            .to(MaintenanceCachePublisher.class);
        }
      }

      if (resourceConfig != null) {
        if (dacha2ApiOnInternalPort) {
          resourceConfig.register(MRDacha2ApiFeature.class);
        }

        if (maintenanceEndpoint) {
          resourceConfig.register(MaintenancePublishResource.class);
        }
      }

      return resourceConfig;
    });

    if (!maintenanceEndpoint && !dacha2ApiOnMainPort) {
      log.warn("The Dacha2 API is not available: it is only served on the internal monitoring port (monitor.port), "
        + "or on the main port if mr.dacha2.api-keys is set. Standalone Dacha2 instances will not be able to fill their cache.");
    }

    new FeatureHubJerseyHost(config).start();

    log.info("MR Launched - (HTTP/2 payloads enabled!)");

    Thread.currentThread().join();
  }
}
