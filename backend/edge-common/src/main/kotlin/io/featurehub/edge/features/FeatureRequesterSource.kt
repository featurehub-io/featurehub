package io.featurehub.edge.features

import io.featurehub.dacha.api.DachaApiKeyService
import io.featurehub.dacha.model.DachaKeyDetailsResponse
import io.featurehub.edge.KeyParts
import jakarta.ws.rs.WebApplicationException
import java.util.concurrent.RejectedExecutionException
import org.slf4j.Logger
import org.slf4j.LoggerFactory

class FeatureRequesterSource(private val api: DachaApiKeyService, override val key: KeyParts, private val executor: EdgeConcurrentRequestPool, private val submitter: DachaFeatureRequestSubmitter) :
  FeatureRequester {
  private val log: Logger = LoggerFactory.getLogger(FeatureRequesterSource::class.java)

  // the notifiers waiting on this request; null once the request has completed. Only touched while holding the lock,
  // so a notifier is either in here when the request completes (and is notified) or arrives afterwards and is
  // notified straight away - it can never be added and then dropped.
  private var waiting: MutableList<FeatureRequestCompleteNotifier>? = ArrayList()
  private val lock = Any()

  /** the notifiers still waiting for this request to complete */
  val notifyListener: Collection<FeatureRequestCompleteNotifier>
    get() = synchronized(lock) { waiting?.toList() ?: listOf() }

  @Volatile
  override var details: DachaKeyDetailsResponse? = null
  @Volatile
  override var failure: Exception? = null

  override fun add(notifier: FeatureRequestCompleteNotifier) {
    var startRequest = false
    var alreadyComplete = false

    synchronized(lock) {
      val pending = waiting

      if (pending == null) {
        // a caller that picked this requester up just before the orchestrator dropped it, its result is already here
        alreadyComplete = true
      } else {
        pending.add(notifier)
        // if we are the first one, trigger it off
        startRequest = pending.size == 1
      }
    }

    if (alreadyComplete) {
      notify(notifier)
    } else if (startRequest) {
      try {
        executor.execute { requestDetails() }
      } catch (e: RejectedExecutionException) {
        // the pool refused the task (e.g. shutting down), so nothing will ever complete us: fail the waiters now
        // rather than leave them, and everyone arriving after them, waiting on a request that never runs
        log.warn("unable to schedule request for environment {}", key.environmentId, e)
        failure = e
        complete()
      }
    }
  }

  private fun requestDetails() {
    try {
      details = api.getApiKeyDetails(key.environmentId, key.serviceKey, true)

      if (details != null)
        copyKeyDetails(key, details!!)
    } catch (e : Throwable) {
      if (e is Exception) {
        failure = e
      }

      if (e is WebApplicationException) {
        log.trace("failed to request details for environment {}", key.environmentId, e)
      } else {
        log.warn("Failed to get request details for environment {} for more serious reason", key.environmentId, e)
      }
    } finally {
      complete()
    }
  }

  private fun complete() {
    val toNotify = synchronized(lock) {
      val pending = waiting ?: listOf()
      waiting = null
      pending
    }

    try {
      submitter.requestForKeyComplete(this)

      log.debug("concentrated {} requests", toNotify.size)
    } finally {
      // whatever happens above, the waiters have been taken out of the list and must be told
      toNotify.forEach { notify(it) }
    }
  }

  // one notifier failing must not stop the rest being told
  private fun notify(notifier: FeatureRequestCompleteNotifier) {
    try {
      notifier.complete(this)
    } catch (e: Exception) {
      log.error("failed to complete feature request for environment {}", key.environmentId, e)
    }
  }

  private fun copyKeyDetails(key: KeyParts, details: DachaKeyDetailsResponse) {
    key.organisationId = details.organizationId
    key.portfolioId = details.portfolioId
    key.applicationId = details.applicationId
    key.serviceKeyId = details.serviceKeyId
  }
}
