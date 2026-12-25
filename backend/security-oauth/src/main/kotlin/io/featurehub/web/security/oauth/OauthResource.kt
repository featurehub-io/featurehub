package io.featurehub.web.security.oauth

import cd.connect.app.config.ConfigKey
import cd.connect.app.config.DeclaredConfigResolver
import cd.connect.jersey.prometheus.Prometheus
import com.fasterxml.jackson.databind.ObjectMapper
import io.featurehub.web.security.oauth.OAuth2LoginException.Companion.forLog
import io.featurehub.web.security.oauth.OAuth2LoginException.Companion.safeCode
import io.featurehub.web.security.oauth.providers.OAuth2Provider
import io.featurehub.web.security.oauth.providers.OAuth2ProviderDiscovery
import io.featurehub.web.security.oauth.providers.ProviderUser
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
import java.net.URLEncoder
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

When a login fails, the browser is sent to the failure page with a `reason` (an OAuth2FailureReason) saying what kind
of problem it was, and the server logs exactly what went wrong and which setting to check.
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
      log.warn("OAuth2 sign-in asked for provider `{}`, which isn't one of oauth2.providers", forLog(provider))
      return failure(OAuth2FailureReason.CONFIGURATION)
    }

    if (waiting != null && (headers == null || !continuation.starting(waiting, loginKey(nonce), headers,
        uriInfo?.baseUri))) {
      log.warn("OAuth2 login refused: what it was started for has gone, or was started in another browser")
      return failure(OAuth2FailureReason.EXPIRED)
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
    @QueryParam("error_description") errorDescription: String?,
    @Context headers: HttpHeaders
  ): Response {
    val nonce = nonceOf(state)
    val stateCookie = nonce?.let { headers.cookies[stateCookieName(it)]?.value }
    val response = Response.fromResponse(completeLogin(code, state, error, errorDescription, stateCookie, headers))

    // the state is single use, whatever happened
    nonce?.let { response.cookie(stateCookie(it, "", 0)) }

    return response.build()
  }

  private fun completeLogin(code: String?, state: String?, error: String?, errorDescription: String?,
                            stateCookie: String?, headers: HttpHeaders): Response {
    if (error != null) {
      // anyone can send a browser here with an error, so this says only what the provider (or they) said it was
      val provider = state?.substringBefore(";")
      val reason = providerErrorReason(error)
      log.warn("OAuth2 {}: the provider sent the browser back with error `{}` ({}) instead of signing the person in.{}",
        forLog(provider ?: "unknown provider"), forLog(error), forLog(errorDescription ?: "no description"),
        if (reason == OAuth2FailureReason.CONFIGURATION)
          " This usually means the provider's settings for this client don't match FeatureHub's (its client id, " +
            "the scopes it may ask for, or the callback URL registered for it)." else "")
      return failure(reason, safeCode(error))
    }

    // not initialized!
    if (!SSOCompletionListener.initialAppSetupComplete()) {
      log.warn("OAuth2 sign-in refused: FeatureHub hasn't been set up yet")
      return failure(OAuth2FailureReason.NOT_SET_UP)
    }

    if (state == null || !stateMatchesCookie(state, stateCookie)) {
      if (state != null && stateCookie.isNullOrEmpty()) {
        log.warn("OAuth2 callback rejected: the browser didn't send back the cookie its sign-in started with. It " +
          "expired (after {} seconds), the sign-in was started in another browser, or the browser was sent to a " +
          "different host or path for {} than the one it started the sign-in on", STATE_COOKIE_MAX_AGE,
          OAuth2ConfigCheck.REDIRECT_URL)
      } else {
        log.warn("OAuth2 callback rejected: its state does not match the one this browser started the login with")
      }
      return failure(OAuth2FailureReason.EXPIRED)
    }

    // decode the ProviderUser
    val providerFromState = discovery.getProviderFromState(state)
    if (providerFromState == null) {
      log.warn("OAuth2 callback for provider `{}`, which isn't one of oauth2.providers",
        forLog(state.substringBefore(";")))
      return failure(OAuth2FailureReason.CONFIGURATION)
    }

    val authed: AuthClientResult
    val providerUser: ProviderUser
    try {
      authed = oAuth2Client.requestAccess(code, providerFromState)
        ?: return failure(OAuth2FailureReason.CONFIGURATION)
      providerUser = discoverUser(providerFromState, authed)
        ?: return failure(OAuth2FailureReason.NO_IDENTITY)
    } catch (e: OAuth2LoginException) {
      // already logged, with what to check
      return failure(e.reason, e.detail)
    } catch (e: Exception) {
      log.error("OAuth2 {}: signing in failed unexpectedly", providerFromState.providerName(), e)
      return failure(OAuth2FailureReason.ERROR)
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

  /** the person the provider says signed in, or null (logged, with what to check) when it didn't say who */
  private fun discoverUser(provider: OAuth2Provider, authed: AuthClientResult): ProviderUser? {
    val user = provider.discoverProviderUser(authed)
    if (user?.email.isNullOrBlank()) {
      log.error("OAuth2 {}: the provider signed someone in but FeatureHub couldn't find their email address (and " +
        "name) in what it sent. Check the client is allowed the email and profile scopes (openid as well, for an " +
        "ID token){}", provider.providerName(),
        if (provider.providerName() == "oauth2-generic") ", and oauth2.providers.generic.email-field, " +
          "name-fields and use-access-token match the claims the provider sends." else ".")
      return null
    }
    return user
  }

  private fun providerErrorReason(error: String): OAuth2FailureReason = when (error) {
    "unauthorized_client", "invalid_request", "invalid_scope", "unsupported_response_type", "invalid_client",
    "redirect_uri_mismatch" -> OAuth2FailureReason.CONFIGURATION
    "temporarily_unavailable", "server_error" -> OAuth2FailureReason.UNREACHABLE
    else -> OAuth2FailureReason.PROVIDER_REFUSED
  }

  private fun failure(reason: OAuth2FailureReason, detail: String? = null): Response {
    return Response.status(Response.Status.FOUND).location(URI.create(failureUrl(failureUrl!!, reason, detail))).build()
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
     * The failure page with the reason (and the provider's error code, when there is one) added. A failure page in
     * the URL's fragment (`/#oauth2-failure`) gets them in the fragment, where the Admin UI reads them.
     */
    @JvmStatic
    fun failureUrl(base: String, reason: OAuth2FailureReason, detail: String? = null): String {
      val params = "reason=" + reason.code +
        (detail?.let { "&detail=" + URLEncoder.encode(it, StandardCharsets.UTF_8) } ?: "")
      val hash = base.indexOf('#')
      if (hash >= 0) {
        val fragment = base.substring(hash + 1)
        return base + (if (fragment.contains('?')) "&" else "?") + params
      }
      return base + (if (base.contains('?')) "&" else "?") + params
    }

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
