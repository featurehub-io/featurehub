package io.featurehub.web.security.oauth

import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Why a sign-in with an identity provider (OAuth2 or SAML) failed, as the Admin UI's failure page is told it (the
 * `reason` it is sent with). It says only what kind of problem it was and who can fix it: what exactly is wrong is in
 * the server's log. A person who signed in but may not use FeatureHub is sent to the failure page without one.
 */
enum class SsoFailureReason(val code: String) {
  /** the identity provider didn't sign the person in (they cancelled, or it refused them) */
  PROVIDER_REFUSED("provider-refused"),

  /** FeatureHub's settings don't match the provider's: an administrator has to fix them */
  CONFIGURATION("configuration"),

  /** the provider refused the sign-in's code: it took too long, was used twice, or the callback URL doesn't match */
  CODE_REFUSED("code-refused"),

  /** FeatureHub couldn't reach the provider, or the provider had a problem of its own */
  UNREACHABLE("unreachable"),

  /** the provider signed the person in, but didn't give FeatureHub their email address (or name) */
  NO_IDENTITY("no-identity"),

  /** the sign-in expired, was already used, or was finished in another browser than the one it started in */
  EXPIRED("expired"),

  /** FeatureHub hasn't been set up yet */
  NOT_SET_UP("not-set-up"),

  /** something unexpected went wrong in FeatureHub */
  ERROR("error"),
}

object SsoFailure {
  private val errorCode = Regex("^[A-Za-z0-9_.\\-]{1,64}$")

  /**
   * The failure page with the reason (and the provider's error code, when there is one) added. A failure page in the
   * URL's fragment (`/#oauth2-failure`) gets them in the fragment, where the Admin UI reads them.
   */
  @JvmStatic
  fun url(base: String, reason: SsoFailureReason, detail: String? = null): String {
    val params = "reason=" + reason.code +
      (safeCode(detail)?.let { "&detail=" + URLEncoder.encode(it, StandardCharsets.UTF_8) } ?: "")
    val hash = base.indexOf('#')
    if (hash >= 0) {
      val fragment = base.substring(hash + 1)
      return base + (if (fragment.contains('?')) "&" else "?") + params
    }
    return base + (if (base.contains('?')) "&" else "?") + params
  }

  /** a provider's error code (letters, digits and _ . -), or null for anything that isn't one */
  @JvmStatic
  fun safeCode(code: String?): String? = code?.takeIf { errorCode.matches(it) }

  /** text a browser or a provider sent, made safe to write to a log line: one line, and not too long */
  @JvmStatic
  fun forLog(text: String?, max: Int = 300): String? {
    if (text == null) return null
    val oneLine = text.map { if (it.isISOControl()) ' ' else it }.joinToString("").trim()
    return if (oneLine.length > max) oneLine.take(max) + "..." else oneLine
  }
}
