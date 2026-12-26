package io.featurehub.db.api

import java.time.Instant

/** The SAML requests this server sent and the assertions it accepted, shared by every server through the database. */
interface SamlReplayApi {
  fun recordRequest(requestId: String, registrationId: String, expires: Instant)

  /** @return true only the first time, for a request sent for that registration that hasn't expired */
  fun answerRequest(requestId: String, registrationId: String, now: Instant): Boolean

  /** @return false when the assertion was already recorded: a replay */
  fun recordAssertion(assertionId: String, expires: Instant, now: Instant): Boolean
}
