package io.featurehub.mr.dacha2

import io.featurehub.dacha2.api.Dacha2ServiceClient
import io.featurehub.mr.dacha2.rest.Dacha2ProxyClient
import io.featurehub.mr.dacha2.rest.Dacha2Resource
import io.featurehub.utils.FallbackPropertyConfig
import jakarta.inject.Singleton
import jakarta.ws.rs.core.Feature
import jakarta.ws.rs.core.FeatureContext
import org.glassfish.jersey.internal.inject.AbstractBinder

/**
 * MR's REST API that Dacha2 calls to fill its cache (not the Dacha2 cache itself, which is Dacha2CacheFeature). It hands out whole environments and service accounts (including
 * server-side keys), so it is only ever mounted on MR's internal port, unless `mr.dacha2.api-keys` is set, in which
 * case it is mounted on the public port instead and every request must carry one of those keys.
 */
class MRDacha2ApiFeature : Feature {
  override fun configure(context: FeatureContext): Boolean {
    context.register(Dacha2Resource::class.java)

    return true
  }

  companion object {
    /**
     * The keys that protect the API, ignoring blank entries, so `mr.dacha2.api-keys=` doesn't count as protected.
     */
    @JvmStatic
    fun configuredApiKeys(): List<String> =
      FallbackPropertyConfig.getConfig("mr.dacha2.api-keys")
        ?.split(",")
        ?.map { it.trim() }
        ?.filter { it.isNotEmpty() }
        ?: emptyList()

    /*
     * Only if the dacha2 API keys exist can we mount this API on the public interface
     */
    @JvmStatic
    fun dacha2ApiKeysExist(): Boolean = configuredApiKeys().isNotEmpty()
  }
}

/**
 * For party-server, where Dacha2 runs in the same process as MR: Dacha2 reads MR's cache directly through this, so no
 * REST API needs to be mounted at all.
 */
class Dacha2ProxyFeature : Feature {
  override fun configure(context: FeatureContext): Boolean {
    context.register(object: AbstractBinder() {
      override fun configure() {
        bind(Dacha2ProxyClient::class.java)
          .to(Dacha2ServiceClient::class.java).`in`(
          Singleton::class.java)
      }
    })

    return true
  }
}
