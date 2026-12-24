package io.featurehub.web.security.oauth

import jakarta.ws.rs.core.HttpHeaders
import jakarta.ws.rs.core.Response
import java.net.URI
import java.time.Instant

/** a login an identity provider has confirmed */
data class VerifiedSsoLogin @JvmOverloads constructor(
  val email: String,
  val name: String?,
  /** the provider's code (an OAuth2 provider's name, or a SAML registration id) */
  val provider: String,
  val userMustExist: Boolean,
  /** when the person actually authenticated at the provider, when it says (OIDC auth_time, SAML AuthnInstant) */
  val authenticatedAt: Instant?,
  /** the base URI of the server the login came back to, so what carries on can name it */
  val serverBase: URI? = null,
)

/**
 * Something waiting on a login, such as an AI assistant being connected: the login was started for it, and once the
 * provider has confirmed who signed in, it carries on there instead of signing in to the admin app.
 *
 * A login is identified by a key the login resource creates: `oauth:<state nonce>` (already matched to the browser's
 * state cookie) or `saml:<AuthnRequest ID>` (the response's InResponseTo, already matched to a request this server
 * sent). An unsolicited SAML response has no key, so it can never carry on anything.
 */
interface SsoLoginContinuation {
  /**
   * A login is starting for [waiting]. Returns false when there is nothing (any more) to wait for it, or this browser
   * didn't start it, which refuses the login.
   */
  fun starting(waiting: String, loginKey: String, headers: HttpHeaders): Boolean

  /** as above, given the base URI of the server the login starts at, when known: it says whether the browser used https */
  fun starting(waiting: String, loginKey: String, headers: HttpHeaders, serverBase: URI?): Boolean =
    starting(waiting, loginKey, headers)

  /**
   * The login with this key has been confirmed. Returns the response that carries on what was waiting on it, or null
   * when nothing was, so it is an ordinary login.
   */
  fun completed(loginKey: String, login: VerifiedSsoLogin, headers: HttpHeaders): Response?

  companion object {
    /** the query parameter that says a login is for something waiting on it */
    const val WAITING_PARAMETER = "continue"
  }
}

/** nothing ever waits on a login: what a server that doesn't use [SsoLoginContinuation] binds */
class NoLoginContinuation : SsoLoginContinuation {
  override fun starting(waiting: String, loginKey: String, headers: HttpHeaders) = false
  override fun completed(loginKey: String, login: VerifiedSsoLogin, headers: HttpHeaders): Response? = null
}
