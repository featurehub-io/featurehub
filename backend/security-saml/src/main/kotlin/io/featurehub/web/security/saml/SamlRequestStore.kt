package io.featurehub.web.security.saml

import io.featurehub.utils.FallbackPropertyConfig
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/**
 * Remembers the SAML AuthnRequests this server sent and the assertions it has accepted, so a response can be bound to
 * a request and an assertion can't be replayed. Where there are several servers, it must be shared between them (MR
 * keeps it in its database), as the IdP may post the response to a different server than the one that sent the request.
 */
interface SamlRequestStore {
  companion object {
    /** how long the IdP has to answer an AuthnRequest this server sent (`saml.request-ttl-minutes`, default 10) */
    fun requestTtl(): Duration = Duration.ofMinutes(
      (FallbackPropertyConfig.getConfig("saml.request-ttl-minutes", "10").toLongOrNull() ?: 10L).coerceAtLeast(1)
    )
  }

  /** records a request just sent, so its response is accepted */
  fun recordSent(request: SamlAuthnRequest, registrationId: String, now: Instant = Instant.now()) {
    recordRequest(request.id, registrationId, now.plus(requestTtl()))
  }

  /** records an AuthnRequest this server sent, answerable until `expires` */
  fun recordRequest(requestId: String, registrationId: String, expires: Instant)

  /**
   * Marks the request answered.
   * @return true only the first time, and only for a request this server sent for that registration that hasn't expired
   */
  fun answerRequest(requestId: String, registrationId: String, now: Instant): Boolean

  /**
   * Records an assertion as used until `expires`.
   * @return false when it has been seen before: a replay
   */
  fun recordAssertion(assertionId: String, expires: Instant, now: Instant): Boolean
}

/**
 * Keeps the requests and assertions in memory: correct for a single server only. MR binds a database-backed store
 * with a higher rank, so this is used only where nothing else is bound.
 */
class InMemorySamlRequestStore : SamlRequestStore {
  private data class Request(val registrationId: String, val expires: Instant, var answered: Boolean = false)

  private val requests = ConcurrentHashMap<String, Request>()
  private val assertions = ConcurrentHashMap<String, Instant>()

  override fun recordRequest(requestId: String, registrationId: String, expires: Instant) {
    forgetExpired(expires.minusSeconds(1).coerceAtMost(Instant.now()))
    requests[requestId] = Request(registrationId, expires)
  }

  override fun answerRequest(requestId: String, registrationId: String, now: Instant): Boolean {
    var answered = false
    requests.computeIfPresent(requestId) { _, request ->
      if (!request.answered && request.registrationId == registrationId && request.expires.isAfter(now)) {
        request.answered = true
        answered = true
      }
      request
    }
    return answered
  }

  override fun recordAssertion(assertionId: String, expires: Instant, now: Instant): Boolean {
    forgetExpired(now)
    return assertions.putIfAbsent(assertionId, expires) == null
  }

  private fun forgetExpired(now: Instant) {
    requests.entries.removeIf { it.value.expires.isBefore(now) }
    assertions.entries.removeIf { it.value.isBefore(now) }
  }
}
