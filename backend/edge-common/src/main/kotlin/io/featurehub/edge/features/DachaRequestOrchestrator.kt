package io.featurehub.edge.features

import io.featurehub.dacha.api.DachaClientServiceRegistry
import io.featurehub.edge.FeatureTransformer
import io.featurehub.edge.KeyParts
import io.featurehub.edge.strategies.ClientContext
import io.featurehub.sse.model.FeatureEnvironmentCollection
import io.featurehub.utils.FallbackPropertyConfig
import io.prometheus.client.Gauge
import jakarta.inject.Inject
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

open class DachaRequestOrchestrator @Inject constructor(
  private val featureTransformer: FeatureTransformer, private val dachaApi: DachaClientServiceRegistry,
  private val executor: EdgeConcurrentRequestPool
) : DachaFeatureRequestSubmitter {
  private val getMap = ConcurrentHashMap<KeyParts, FeatureRequester>()

  // a safety net: the most a request thread will wait for Dacha to answer before giving up. Dacha clients have their
  // own timeouts, so this only matters if a completion is lost, and then it stops the thread being blocked forever.
  // open so tests can shorten it without setting a system property that other specs would see
  protected open val maxWaitMs: Long = configuredMaxWaitMs()

  companion object {
    val inflightGauge = Gauge.build("edge_get_inflight_requests", "Inflight GET request Counter").register()
    private val log: Logger = LoggerFactory.getLogger(DachaRequestOrchestrator::class.java)
    private const val DEFAULT_MAX_WAIT_MS = 30000L

    // a bad value falls back to the default rather than stopping Edge starting
    private fun configuredMaxWaitMs(): Long {
      val configured = FallbackPropertyConfig.getConfig("edge.dacha.max-wait-ms", DEFAULT_MAX_WAIT_MS.toString())
      val parsed = configured.trim().toLongOrNull()
      if (parsed == null || parsed <= 0) {
        log.error("edge.dacha.max-wait-ms is `{}`, which is not a positive number of milliseconds - using {}",
          configured, DEFAULT_MAX_WAIT_MS)
        return DEFAULT_MAX_WAIT_MS
      }
      return parsed
    }
  }

  override fun request(
    keys: List<KeyParts>,
    context: ClientContext,
    etags: EtagStructureHolder
  ): List<FeatureRequestResponse> {

    // we need at least one for it to work
    if (keys.isEmpty()) {
      return arrayListOf();
    }

    inflightGauge.inc()

    val future = CompletableFuture<List<FeatureRequestResponse>>()

    // get an existing or create a new one for each of the sdk urls
    val getters = keys
      .map { key ->
        getMap.computeIfAbsent(key) { createInflightRequest(key) }
      }.toList()

    // now create a collector for the requests to notify
    val action = getRequestCollector(getters, context, future, etags)

    // and tell them to go get the data or add us to their list
    getters.forEach { getter -> getter.add(action) }

    try {
      // the responses arrive in the order Dacha answered, but the etag we send back lists each environment's tag in
      // the order of the keys (ETagSplitter.splitTag matches them up by position), so put them back in key order
      return future.get(maxWaitMs, TimeUnit.MILLISECONDS).sortedBy { keys.indexOf(it.key) }
    } catch (e: TimeoutException) {
      // warn, not error: during a Dacha outage every request ends up here
      log.warn("gave up waiting {}ms for Dacha to respond for environments {}", maxWaitMs, keys.map { it.environmentId })
      return giveUp(future, keys, getters)
    } catch (e: InterruptedException) {
      Thread.currentThread().interrupt()
      log.debug("interrupted waiting for Dacha to respond for environments {}", keys.map { it.environmentId })
      return giveUp(future, keys, getters)
    } catch (e: Exception) {
      log.warn("failed waiting for Dacha to respond for environments {}", keys.map { it.environmentId }, e)
      return giveUp(future, keys, getters)
    } finally {
      inflightGauge.dec()
    }
  }

  // one response per key so callers can always rely on the list matching the keys they asked for; GET turns this
  // into a 503 and SSE drops the client after a short random delay so it reconnects
  private fun notReady(keys: List<KeyParts>): List<FeatureRequestResponse> =
    keys.map { key ->
      FeatureRequestResponse(FeatureEnvironmentCollection().id(key.environmentId),
        FeatureRequestSuccess.DACHA_NOT_READY, key, "", null, false)
    }

  protected open fun createInflightRequest(key: KeyParts): FeatureRequester =
    FeatureRequesterSource(dachaApi.getApiKeyService(key.cacheName), key, executor, this)

  protected open fun getRequestCollector(
    getters: List<FeatureRequester>,
    context: ClientContext,
    future: CompletableFuture<List<FeatureRequestResponse>>,
    etags: EtagStructureHolder
  ): FeatureRequestCompleteNotifier = FeatureRequestCollection(getters.size, featureTransformer, context, future, etags)


  private fun giveUp(
    future: CompletableFuture<List<FeatureRequestResponse>>, keys: List<KeyParts>, getters: List<FeatureRequester>
  ): List<FeatureRequestResponse> {
    // nobody is waiting on it any more, so a late answer has nowhere to go
    future.cancel(false)
    forget(keys, getters)
    return notReady(keys)
  }

  // a requester we gave up on may never complete, so stop handing it to new callers or they would all wait out the
  // timeout too; the next caller for the key starts a fresh request
  private fun forget(keys: List<KeyParts>, getters: List<FeatureRequester>) {
    keys.zip(getters).forEach { (key, getter) -> getMap.remove(key, getter) }
  }

  override fun requestForKeyComplete(requester: FeatureRequester) {
    // only if it is still the current one: a requester that finishes after being forgotten mustn't drop its successor
    getMap.remove(requester.key, requester)
  }
}
