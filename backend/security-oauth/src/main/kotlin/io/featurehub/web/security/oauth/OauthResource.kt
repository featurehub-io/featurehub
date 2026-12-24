package io.featurehub.web.security.oauth

import cd.connect.app.config.ConfigKey
import cd.connect.app.config.DeclaredConfigResolver
import cd.connect.jersey.prometheus.Prometheus
import com.fasterxml.jackson.databind.ObjectMapper
import io.featurehub.web.security.oauth.providers.OAuth2ProviderDiscovery
import jakarta.inject.Inject
import jakarta.ws.rs.GET
import jakarta.ws.rs.Path
import jakarta.ws.rs.PathParam
import jakarta.ws.rs.QueryParam
import jakarta.ws.rs.core.Context
import jakarta.ws.rs.core.Cookie
import jakarta.ws.rs.core.HttpHeaders
import jakarta.ws.rs.core.NewCookie
import jakarta.ws.rs.core.Response
import jakarta.ws.rs.core.UriInfo
import org.slf4j.LoggerFactory
import java.net.URI
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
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

Each login has its own cookie, named after its state, so two logins at once (two tabs, or a provider clicked twice)
don't overwrite each other. Over https the cookie name starts with __Host-, so the browser only accepts it from this
host over https: a sibling subdomain, or someone injecting into a plain http response, can't plant a state of their
own.
 */
@Path("/oauth")
class OauthResource @Inject constructor(
  protected val oAuth2Client: OAuth2Client,
  protected val discovery: OAuth2ProviderDiscovery,
  protected val SSOCompletionListener: SSOCompletionListener,
  protected val continuation: SsoLoginContinuation,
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

  /** the request's URIs (a proxy, from Jersey), so what a login carries on can name this server */
  @field:Context
  var uriInfo: UriInfo? = null

  @Path("/login/{provider}")
  @Prometheus(name = "oauth2_login", help = "OAuth2 login start API")
  @GET
  fun login(
    @PathParam("provider") provider: String,
    @QueryParam(SsoLoginContinuation.WAITING_PARAMETER) waiting: String?,
    @Context headers: HttpHeaders?,
  ): Response {
    val nonce = newNonce()

    // a login something is waiting on asks the provider to authenticate the person again
    val authorizationUrl = discovery.authorizationUrl(provider, "$provider;$nonce", waiting != null)
    if (authorizationUrl == null) {
      log.warn("OAuth2 login requested for unknown provider {}", provider)
      return failure()
    }

    if (waiting != null && (headers == null || !continuation.starting(waiting, loginKey(nonce), headers,
        uriInfo?.baseUri))) {
      log.warn("OAuth2 login refused: what it was started for has gone, or was started in another browser")
      return failure()
    }

    return Response.status(Response.Status.FOUND)
      .location(URI.create(authorizationUrl))
      .cookie(stateCookie(nonce, nonce, STATE_COOKIE_MAX_AGE))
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
    @Context headers: HttpHeaders
  ): Response {
    val nonce = nonceOf(state)
    val stateCookie = nonce?.let { headers.cookies[stateCookieName(it)]?.value }
    val response = Response.fromResponse(completeLogin(code, state, error, stateCookie, headers))

    // the state is single use, whatever happened
    nonce?.let { response.cookie(stateCookie(it, "", 0)) }

    return response.build()
  }

  private fun completeLogin(code: String?, state: String?, error: String?, stateCookie: String?,
                            headers: HttpHeaders): Response {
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

    // the state has been matched to this browser's cookie, so only this browser can carry on what was waiting on it
    continuation.completed(loginKey(nonceOf(state)!!), VerifiedSsoLogin(providerUser.email!!, providerUser.name,
      providerFromState.providerName(), userMustBeCreatedFirst!!, authTime(authed.idToken), uriInfo?.baseUri),
      headers)?.let {
      return it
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
    val nonce = nonceOf(state)
    if (nonce == null || stateCookie.isNullOrEmpty()) return false

    return MessageDigest.isEqual(
      nonce.toByteArray(StandardCharsets.UTF_8),
      stateCookie.toByteArray(StandardCharsets.UTF_8)
    )
  }

  /** the random part of a state (provider;nonce), if it has one we could have issued */
  private fun nonceOf(state: String?): String? {
    val nonce = state?.substringAfter(";", "") ?: return null
    return if (nonce.isNotEmpty() && nonce.all { it.isLetterOrDigit() || it == '-' || it == '_' }) nonce else null
  }

  /** one cookie per login, named after its state, and __Host- prefixed whenever the cookie is Secure */
  fun stateCookieName(nonce: String): String {
    val name = STATE_COOKIE + "-" + nonce.take(STATE_COOKIE_NAME_CHARS)
    return if (secureCookie()) HOST_PREFIX + name else name
  }

  private fun secureCookie() = SsoCookies.secure(redirectUrl)

  private fun stateCookie(nonce: String, value: String, maxAge: Int): NewCookie {
    return NewCookie.Builder(stateCookieName(nonce))
      .value(value)
      // a __Host- cookie must have path / (and no domain); otherwise scope it to the callback's directory
      .path(if (secureCookie()) "/" else stateCookiePath())
      .maxAge(maxAge)
      .httpOnly(true)
      .secure(secureCookie())
      .sameSite(NewCookie.SameSite.LAX) // sent on the provider's top-level GET back to us, never on cross-site requests
      .build()
  }

  private fun stateCookiePath(): String {
    return try {
      URI.create(redirectUrl!!.trim().trimEnd('/')).resolve(".").rawPath.ifEmpty { "/" }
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
    const val HOST_PREFIX = "__Host-"
    // enough of the state to tell two logins in one browser apart
    const val STATE_COOKIE_NAME_CHARS = 16
    // long enough to log in at the provider, including multi-factor steps
    const val STATE_COOKIE_MAX_AGE = 600
    private val random = SecureRandom()

    fun loginKey(nonce: String) = "oauth:$nonce"

    /**
     * When the person authenticated, from the ID token's auth_time, if it has one. The ID token came straight from the
     * provider's token endpoint over TLS, so its claims can be read without checking its signature (OIDC Core 3.1.3.7).
     */
    @JvmStatic
    fun authTime(idToken: String?): Instant? {
      val payload = idToken?.split('.')?.takeIf { it.size == 3 }?.get(1) ?: return null
      return try {
        val claims = mapper.readTree(Base64.getUrlDecoder().decode(payload.trimEnd('=')))
        claims.get("auth_time")?.takeIf { it.canConvertToLong() }?.let { Instant.ofEpochSecond(it.asLong()) }
      } catch (e: Exception) {
        null
      }
    }

    private val mapper = ObjectMapper()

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
