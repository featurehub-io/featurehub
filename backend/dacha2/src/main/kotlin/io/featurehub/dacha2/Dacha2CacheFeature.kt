package io.featurehub.dacha2

import io.featurehub.dacha.api.DachaApiKeyService
import io.featurehub.dacha.caching.FastlyPublisher
import io.featurehub.dacha2.Dacha2Utility.Companion.usingGuavaCache
import io.featurehub.dacha2.resource.DachaApiKeyResource
import io.featurehub.dacha2.resource.DachaEnvironmentResource
import io.featurehub.enricher.EnrichmentProcessingFeature
import io.featurehub.enricher.FeatureEnrichmentCache
import io.featurehub.lifecycle.LifecycleListeners
import io.featurehub.utils.FallbackPropertyConfig
import jakarta.inject.Singleton
import jakarta.ws.rs.core.Feature
import jakarta.ws.rs.core.FeatureContext
import org.glassfish.jersey.internal.inject.AbstractBinder

/**
 * The Dacha2 cache itself: the cache, the API Edge calls to get environments and service accounts from it, and the
 * listeners that keep it up to date. Not to be confused with MR's API that Dacha2 calls to fill it (MRDacha2ApiFeature).
 */
class Dacha2CacheFeature : Feature {
  // depends on OpenTelemetry,
  override fun configure(context: FeatureContext): Boolean {
    context.register(DachaApiKeyResource::class.java)
    context.register(DachaEnvironmentResource::class.java)
    context.register(EnrichmentProcessingFeature::class.java)


    context.register(object: AbstractBinder() {
      override fun configure() {
        val streamingDisconnectBehaviour = FallbackPropertyConfig.getConfig("dacha2.streaming.disconnect-behaviour", "on-reconnect")

        if (streamingDisconnectBehaviour == "on-reconnect") {

          if (usingGuavaCache) {
            bind(Dacha2DumpOnReconnectCache::class.java).to(Dacha2Cache::class.java).to(
              FeatureEnrichmentCache::class.java).`in`(Singleton::class.java)
          } else {
            bind(Dacha2NewDumpOnReconnectCache::class.java).to(Dacha2Cache::class.java).to(
              FeatureEnrichmentCache::class.java).`in`(Singleton::class.java)
          }
        } else if (streamingDisconnectBehaviour == "use-passthrough") {
          bind(Dacha2DelegatingCache::class.java).to(Dacha2Cache::class.java).to(
            FeatureEnrichmentCache::class.java).`in`(Singleton::class.java)
        } else {
          // if this is turned off, we assume straight cache usage and that the environment is tolerant of NATs pod
          // movement
          if (usingGuavaCache) {
            bind(Dacha2CacheImpl::class.java).to(Dacha2Cache::class.java).to(
              FeatureEnrichmentCache::class.java).`in`(Singleton::class.java)
          } else {
            bind(Dacha2NewCacheImpl::class.java).to(Dacha2Cache::class.java).to(
              FeatureEnrichmentCache::class.java).`in`(Singleton::class.java)
          }
        }

        if (FastlyPublisher.fastlyEnabled()) {
          bind(FastlyPublisher::class.java).to(Dacha2CacheListener::class.java).`in`(Singleton::class.java)
        }
        bind(FeatureValuesFactoryImpl::class.java).to(FeatureValuesFactory::class.java).`in`(Singleton::class.java)
        bind(DachaApiKeyResource::class.java).to(DachaApiKeyService::class.java).`in`(Singleton::class.java)
      }
    })

    LifecycleListeners.starter(Dacha2CloudEventListenerImpl::class.java, context)
    LifecycleListeners.starter(io.featurehub.dacha2.client.Dacha2RedisRecovery::class.java, context)

    return true
  }
}
