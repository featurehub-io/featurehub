package io.featurehub.mr.auth

import io.featurehub.db.api.SamlReplayApi
import io.featurehub.web.security.saml.SamlRequestStore
import jakarta.inject.Inject
import java.time.Instant

/** Keeps SAML requests and used assertions in the database, so every MR sees them. */
class DatabaseSamlRequestStore @Inject constructor(private val api: SamlReplayApi) : SamlRequestStore {
  override fun recordRequest(requestId: String, registrationId: String, expires: Instant) =
    api.recordRequest(requestId, registrationId, expires)

  override fun answerRequest(requestId: String, registrationId: String, now: Instant): Boolean =
    api.answerRequest(requestId, registrationId, now)

  override fun recordAssertion(assertionId: String, expires: Instant, now: Instant): Boolean =
    api.recordAssertion(assertionId, expires, now)
}
