package io.featurehub.web.security.oauth

import cd.connect.app.config.ConfigKey
import cd.connect.app.config.DeclaredConfigResolver
import cd.connect.jersey.prometheus.Prometheus
import io.featurehub.web.security.oauth.providers.OAuth2ProviderDiscovery
import jakarta.inject.Inject
import jakarta.ws.rs.CookieParam
import jakarta.ws.rs.GET
import jakarta.ws.rs.Path
import jakarta.ws.rs.PathParam
import jakarta.ws.rs.QueryParam
import jakarta.ws.rs.core.NewCookie
import jakarta.ws.rs.core.Response
import org.slf4j.LoggerFactory
import java.net.URI
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.*

/*
The browser asks for /oauth/login/{provider}, which creates a random state, stores it in a short-lived HttpOnly
cookie and redirects to the provider:

https://YOUR_DOMAIN/authorize?
    response_type=code&
    client_id=YOUR_CLIENT_ID&
    redirect_uri=https://YOUR_APP/oauth/auth&
    scope=SCOPE&
    state=PROVIDER;STATE

The provider sends the browser back to /oauth/auth with the code and the state. The code is only exchanged if the
state matches the cookie, so a code (and therefore an account) can't be pushed into someone else's browser.
 */
@Path("/oauth")
class OauthResource @Inject constructor(
  protected val oAuth2Client: OAuth2Client,
  protected val discovery: OAuth2ProviderDiscovery,
  protected val SSOCompletionListener: SSOCompletionListener
) {
  // where we redirect the user on successful login (with cookie for code)
  @ConfigKey("oauth2.adminUiUrlSuccess")
  protected var successUrl: String? = null

  @ConfigKey("oauth2.adminUiUrlFailure")
  protected var failureUrl: String? = null

  @ConfigKey("auth.userMustBeCreatedFirst")
  protected var userMustBeCreatedFirst: Boolean? = false

  // the callback the provider sends the browser to (.../oauth/auth). The state cookie is scoped to its directory.
  @ConfigKey("oauth2.redirectUrl")
  protected var redirectUrl: String? = null

  @Path("/login/{provider}")
  @Prometheus(name = "oauth2_login", help = "OAuth2 login start API")
  @GET
  fun login(@PathParam("provider") provider: String): Response {
    val nonce = newNonce()

    val authorizationUrl = discovery.authorizationUrl(provider, "$provider;$nonce")
    if (authorizationUrl == null) {
      log.warn("OAuth2 login requested for unknown provider {}", provider)
      return failure()
    }

    return Response.status(Response.Status.FOUND)
      .location(URI.create(authorizationUrl))
      .cookie(stateCookie(nonce, STATE_COOKIE_MAX_AGE))
      .header("Cache-Control", "no-store")
      .build()
  }

  @Path("/auth")
  @Prometheus(name = "oauth2_token", help = "OAuth2 token API")
  @GET
  fun token(
    @QueryParam("code") code: String?,
    @QueryParam("state") state: String?,
    @QueryParam("error") error: String?,
    @CookieParam(STATE_COOKIE) stateCookie: String?
  ): Response {
    return Response.fromResponse(completeLogin(code, state, error, stateCookie))
      .cookie(stateCookie("", 0)) // the state is single use, whatever happened
      .build()
  }

  private fun completeLogin(code: String?, state: String?, error: String?, stateCookie: String?): Response {
    if (error != null) {
      return failure()
    }

    // not initialized!
    if (!SSOCompletionListener.initialAppSetupComplete()) {
      return failure()
    }

    if (state == null || !stateMatchesCookie(state, stateCookie)) {
      log.warn("OAuth2 callback rejected: its state does not match the one this browser started the login with")
      return failure()
    }

    // decode the ProviderUser
    val providerFromState = discovery.getProviderFromState(state)
      ?: return failure()
    val authed = oAuth2Client.requestAccess(code, providerFromState)
      ?: return failure()
    val providerUser = providerFromState.discoverProviderUser(authed)
      ?: return failure()
    if (providerUser.email == null) {
      log.error("Provider is returning a null email address in token")

      return failure()
    }
    return SSOCompletionListener.successfulCompletion(
        providerUser.email!!,
        providerUser.name,
        userMustBeCreatedFirst!!,
        failureUrl!!,
        successUrl!!,
        providerFromState.providerName()
    )
  }

  private fun stateMatchesCookie(state: String, stateCookie: String?): Boolean {
    val semi = state.indexOf(";")
    if (semi < 0 || stateCookie.isNullOrEmpty()) return false

    return MessageDigest.isEqual(
      state.substring(semi + 1).toByteArray(StandardCharsets.UTF_8),
      stateCookie.toByteArray(StandardCharsets.UTF_8)
    )
  }

  private fun stateCookie(value: String, maxAge: Int): NewCookie {
    return NewCookie.Builder(STATE_COOKIE)
      .value(value)
      .path(stateCookiePath())
      .maxAge(maxAge)
      .httpOnly(true)
      .secure(SsoCookies.secure(redirectUrl))
      .sameSite(NewCookie.SameSite.LAX) // sent on the provider's top-level GET back to us, never on cross-site requests
      .build()
  }

  private fun stateCookiePath(): String {
    return try {
      URI.create(redirectUrl!!).resolve(".").rawPath.ifEmpty { "/" }
    } catch (e: Exception) {
      "/"
    }
  }

  private fun failure(): Response {
    return Response.status(Response.Status.FOUND).location(URI.create(failureUrl!!)).build()
  }

  companion object {
    private val log = LoggerFactory.getLogger(OauthResource::class.java)
    const val STATE_COOKIE = "fh-oauth-state"
    // long enough to log in at the provider, including multi-factor steps
    const val STATE_COOKIE_MAX_AGE = 600
    private val random = SecureRandom()

    private fun newNonce(): String {
      val bytes = ByteArray(32)
      random.nextBytes(bytes)
      return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }
  }

  init {
    DeclaredConfigResolver.resolve(this)
  }
}
