package io.featurehub.web.security.oauth

/**
 * Why an OAuth2 sign-in failed, as the Admin UI's failure page is told it (the `reason` it is sent with). It says only
 * what kind of problem it was and who can fix it: what exactly is wrong is in the server's log.
 */
enum class OAuth2FailureReason(val code: String) {
  /** the identity provider didn't sign the person in (they cancelled, or it refused them) */
  PROVIDER_REFUSED("provider-refused"),

  /** FeatureHub's OAuth2 settings don't match the provider's: an administrator has to fix them */
  CONFIGURATION("configuration"),

  /** the provider refused the sign-in's code: it took too long, was used twice, or the callback URL doesn't match */
  CODE_REFUSED("code-refused"),

  /** FeatureHub couldn't reach the provider, or the provider had a problem of its own */
  UNREACHABLE("unreachable"),

  /** the provider signed the person in, but didn't give FeatureHub their email address (or name) */
  NO_IDENTITY("no-identity"),

  /** the sign-in expired, or was finished in another browser than the one it started in */
  EXPIRED("expired"),

  /** FeatureHub hasn't been set up yet */
  NOT_SET_UP("not-set-up"),

  /** something unexpected went wrong in FeatureHub */
  ERROR("error"),
}

/**
 * A sign-in that can't carry on. [detail] is the provider's own error code (such as `invalid_client`) when it sent
 * one that is safe to show, and is passed to the failure page with the reason.
 */
class OAuth2LoginException(
  val reason: OAuth2FailureReason,
  val detail: String?,
  message: String,
  cause: Throwable? = null
) : RuntimeException(message, cause) {
  companion object {
    private val errorCode = Regex("^[A-Za-z0-9_.\\-]{1,64}$")

    /** an OAuth2 error code (RFC 6749 uses letters and underscores), or null for anything that isn't one */
    fun safeCode(code: String?): String? = code?.takeIf { errorCode.matches(it) }

    /** text a browser or a provider sent, made safe to write to a log line: one line, and not too long */
    fun forLog(text: String?, max: Int = 300): String? {
      if (text == null) return null
      val oneLine = text.map { if (it.isISOControl()) ' ' else it }.joinToString("").trim()
      return if (oneLine.length > max) oneLine.take(max) + "..." else oneLine
    }
  }
}
