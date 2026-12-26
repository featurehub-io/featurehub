package io.featurehub.web.security.oauth

/**
 * An OAuth2 sign-in that can't carry on, already logged with what to check. [detail] is the provider's own error code
 * (such as `invalid_client`) when it sent one that is safe to show, and is passed to the failure page with the reason.
 */
class OAuth2LoginException(
  val reason: SsoFailureReason,
  val detail: String?,
  message: String,
  cause: Throwable? = null
) : RuntimeException(message, cause)
