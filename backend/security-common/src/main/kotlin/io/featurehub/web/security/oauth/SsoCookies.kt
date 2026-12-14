package io.featurehub.web.security.oauth

import io.featurehub.utils.FallbackPropertyConfig

/**
 * Shared rules for the cookies set during single sign-on.
 */
object SsoCookies {
  const val HTTPS_ONLY_CONFIG = "oauth2.cookie.https-only"

  /**
   * Whether the browser reaches [url] over https.
   */
  @JvmStatic
  fun isHttps(url: String?): Boolean = url?.trim()?.startsWith("https:", ignoreCase = true) == true

  /**
   * Whether a cookie should be marked Secure. `oauth2.cookie.https-only`, when set, always wins. When it isn't set,
   * the cookie is Secure whenever the page it belongs to ([url]) is served over https, so https installs get Secure
   * cookies without configuring anything and plain-http local installs keep working.
   */
  @JvmStatic
  fun secure(url: String?): Boolean {
    val configured = FallbackPropertyConfig.getConfig(HTTPS_ONLY_CONFIG)?.trim()

    return if (configured.isNullOrEmpty()) isHttps(url) else configured.toBoolean()
  }
}
