package io.featurehub.mr.mcp.oauth

import io.featurehub.mr.mcp.McpUrls
import cd.connect.app.config.ConfigKey
import cd.connect.app.config.DeclaredConfigResolver
import io.featurehub.db.api.McpAuthorisationApi
import io.featurehub.db.api.McpClientInfo
import io.featurehub.db.api.McpPendingRequest
import io.featurehub.db.api.McpScopes
import io.featurehub.db.api.McpSessionApi
import io.featurehub.db.api.OrganizationApi
import io.featurehub.db.api.PersonApi
import io.featurehub.db.api.Opts
import io.featurehub.db.api.NewMcpPendingRequest
import io.featurehub.jersey.config.CacheJsonMapper
import io.featurehub.mr.resources.oauth2.SsoPersonResolver
import io.featurehub.web.security.oauth.AuthProviderCollection
import io.featurehub.web.security.oauth.AuthProviderSource
import io.featurehub.web.security.oauth.SsoLoginContinuation
import io.featurehub.web.security.oauth.VerifiedSsoLogin
import jakarta.inject.Inject
import jakarta.persistence.PersistenceException
import jakarta.ws.rs.core.HttpHeaders
import jakarta.ws.rs.core.NewCookie
import jakarta.ws.rs.core.Response
import jakarta.ws.rs.core.UriBuilder
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.net.URI
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.Base64
import java.util.UUID

/**
 * The steps of connecting an AI assistant that both this server's own pages and a returning SSO login take: binding a
 * request to the browser that started it, the login page, the consent page, and sending the code (or a refusal) back
 * to the client.
 */
class McpAuthorisationFlow @Inject constructor(
  val api: McpAuthorisationApi,
  val sessions: McpSessionApi,
  val registrations: McpClientRegistrations,
  private val providers: AuthProviderCollection,
  private val personApi: PersonApi,
  private val organizationApi: OrganizationApi,
) {
  @ConfigKey("auth.disable-login")
  var passwordLoginDisabled: Boolean? = false

  /** how long someone has to log in and approve a connection (as the store's own setting of the same name) */
  @ConfigKey("mcp.authorize.pending-minutes")
  var pendingMinutes: Long? = 10

  /** how recently someone must have authenticated at their identity provider, when it says */
  @ConfigKey("mcp.authorize.fresh-login-minutes")
  var freshLoginMinutes: Long? = 5

  var clock: Clock = Clock.systemUTC()

  init {
    DeclaredConfigResolver.resolve(this)
  }

  companion object {
    private val log: Logger = LoggerFactory.getLogger(McpAuthorisationFlow::class.java)
    const val COOKIE = "fh-mcp-"
    const val HOST_PREFIX = "__Host-"
    const val LOCAL_PROVIDER = "local"

    private const val TICKET = "ticket:"
    private val mapper = CacheJsonMapper.mapper
    private val encoder = Base64.getUrlEncoder().withoutPadding()
    private val decoder = Base64.getUrlDecoder()

    private val providerNames = mapOf("oauth2-google" to "Google", "oauth2-azure" to "Microsoft",
      "oauth2-github" to "GitHub", "oauth2-keycloak" to "Keycloak")
  }

  val passwordLogin: Boolean get() = passwordLoginDisabled != true

  // the browser that started a request is the only one that may finish it: it holds a cookie only this server can make

  private fun cookieName(id: UUID, secure: Boolean) = (if (secure) HOST_PREFIX else "") + COOKIE + id.toString().take(8)

  /** how long a request can be finished, and so how long its cookie lasts */
  private fun pendingTime(): Duration = Duration.ofMinutes(pendingMinutes ?: 10)

  private fun cookieValue(id: UUID) = "pending:$id"

  /**
   * Over https the cookie is `SameSite=None`, so it comes back with an identity provider's cross-site SAML POST, and
   * `__Host-` prefixed. Over http (local use) it is `Lax`, which a SAML login can't carry.
   */
  fun bindCookie(id: UUID, secure: Boolean): NewCookie =
    NewCookie.Builder(cookieName(id, secure)).value(registrations.mac(cookieValue(id))).path("/")
      .maxAge(pendingTime().seconds.toInt()).httpOnly(true).secure(secure)
      .sameSite(if (secure) NewCookie.SameSite.NONE else NewCookie.SameSite.LAX).build()

  fun clearCookies(id: UUID, headers: HttpHeaders): List<NewCookie> = listOf(true, false)
    .filter { headers.cookies.containsKey(cookieName(id, it)) }
    .map {
      NewCookie.Builder(cookieName(id, it)).value("").path("/").maxAge(0).httpOnly(true).secure(it)
        .sameSite(if (it) NewCookie.SameSite.NONE else NewCookie.SameSite.LAX).build()
    }

  /**
   * Whether the browser used https, as [bindCookie] was told: a proxy that ends TLS says so in X-Forwarded-Proto. When
   * the server's own address isn't known ([base] is null) and no proxy says, it is taken to be https, the stricter one.
   */
  fun secure(base: URI?, headers: HttpHeaders): Boolean =
    McpUrls.base(base ?: URI("https://localhost/")) { headers.getHeaderString(it) }.startsWith("https:")

  /**
   * Whether this browser holds the request's cookie. Over https only the `__Host-` one counts: another subdomain, or
   * plain http, could have set the other.
   */
  fun bound(id: UUID, headers: HttpHeaders, secure: Boolean): Boolean =
    headers.cookies[cookieName(id, secure)]?.value?.let { registrations.macMatches(cookieValue(id), it) } == true

  fun requestId(value: String?): UUID? = try {
    value?.let { UUID.fromString(it) }
  } catch (e: IllegalArgumentException) {
    null
  }

  /*
   * A request to connect is handed out signed, in the login page, and only kept once someone signs in for it (or starts
   * signing in with SSO): asking to connect, which anyone can do, writes nothing. The cookie binds the ticket's id to
   * the browser, as it does a kept request's. Its id is the kept request's id, so a ticket is kept at most once.
   */

  /** a new request, to be kept when someone signs in for it */
  fun newRequest(request: NewMcpPendingRequest): NewMcpPendingRequest =
    request.copy(id = UUID.randomUUID(), whenExpires = clock.instant().plus(pendingTime()))

  fun ticket(request: NewMcpPendingRequest): String {
    val c = request.client
    val payload = encoder.encodeToString(mapper.writeValueAsBytes(mapOf(
      "i" to request.id.toString(), "o" to request.organisationId.toString(), "e" to request.whenExpires!!.epochSecond,
      "ci" to c.clientId, "cn" to c.clientName, "cv" to c.clientIdentifier, "rh" to c.redirectHost,
      "rv" to c.redirectVerified, "r" to request.redirectUri, "cc" to request.codeChallenge, "sc" to request.scope,
      "st" to request.state, "re" to request.resource,
    )))
    return payload + "." + registrations.mac(TICKET + payload)
  }

  /** the request a ticket this server signed carries, or null when it isn't one, or has expired */
  fun fromTicket(ticket: String?): NewMcpPendingRequest? {
    if (ticket == null) return null
    val payload = ticket.substringBefore('.')
    val mac = ticket.substringAfter('.', "")
    if (mac.isEmpty() || !registrations.macMatches(TICKET + payload, mac)) return null
    return try {
      val n = mapper.readTree(decoder.decode(payload))
      fun text(key: String): String? = n.get(key)?.takeIf { !it.isNull }?.asText()
      val expires = Instant.ofEpochSecond(n.get("e").asLong())
      if (!expires.isAfter(clock.instant())) return null
      NewMcpPendingRequest(UUID.fromString(text("o")),
        McpClientInfo(text("ci")!!, text("cn")!!, text("cv"), text("rh")!!, n.get("rv").asBoolean()),
        text("r")!!, text("cc")!!, text("sc")!!, text("st"), text("re"), UUID.fromString(text("i")), expires)
    } catch (e: Exception) {
      null
    }
  }

  /**
   * The kept request for a ticket, keeping it now if it isn't yet. Null if nobody may sign in for it any more: it has
   * finished, someone has already signed in for it, or it expired.
   */
  fun keep(request: NewMcpPendingRequest): McpPendingRequest? {
    val kept = api.pending(request.id) ?: try {
      api.createPending(request)
    } catch (e: PersistenceException) {
      // kept before: by a sign-in at the same moment (still waiting), or one long finished (not live any more)
      api.pending(request.id)
    }
    return kept?.takeIf { it.personId == null }
  }

  /** a way of signing in the login page offers */
  fun loginSource(code: String?): AuthProviderSource? =
    providers.providers.firstOrNull { it.code == code && it.authInfo.exposeOnLoginPage }

  /** the client's redirect URI with the result added (RFC 6749 4.1.2, with RFC 9207's iss) */
  fun redirect(redirectUri: String, state: String?, issuer: String?, params: Map<String, String?>): URI {
    val builder = UriBuilder.fromUri(redirectUri)
    val values = params.filterValues { it != null }.toMutableMap()
    state?.let { values["state"] = it }
    issuer?.let { values["iss"] = it }
    // as template values, so they are encoded once and never read as templates themselves
    values.keys.forEach { builder.queryParam(it, "{$it}") }
    return builder.buildFromMap(values)
  }

  fun redirect(pending: McpPendingRequest, issuer: String?, params: Map<String, String?>): URI =
    redirect(pending.redirectUri, pending.state, issuer, params)

  /** send an error back to the client (RFC 6749 4.1.2.1) */
  fun refuse(redirectUri: String, state: String?, issuer: String?, error: String, description: String,
             cookies: List<NewCookie> = listOf()): Response =
    Response.seeOther(redirect(redirectUri, state, issuer, mapOf("error" to error, "error_description" to description)))
      .header("Cache-Control", "no-store")
      .apply { cookies.forEach { cookie(it) } }
      .build()

  fun refuse(pending: McpPendingRequest, issuer: String?, error: String, description: String,
             cookies: List<NewCookie> = listOf()): Response {
    api.finish(pending.id)
    return refuse(pending.redirectUri, pending.state, issuer, error, description, cookies)
  }

  /** the login page for a request not kept yet: every way of signing in posts its [ticket] back here */
  fun loginPage(here: String, ticket: String, request: NewMcpPendingRequest, error: String?,
                cookies: List<NewCookie> = listOf()): Response {
    // a provider is only offered if it can carry on a login afterwards; the URL itself is only asked for once chosen
    val options = providers.providers.filter { it.authInfo.exposeOnLoginPage }.mapNotNull { source ->
      source.continuingLoginUrl(request.id.toString())?.let {
        McpPages.LoginOption(source.authInfo.icon?.buttonText?.takeIf { t -> t.isNotBlank() }
          ?: providerNames[source.code] ?: source.code, "${here}sso", source.code)
      }
    }
    return McpPages.login(here, ticket, request.client.clientName, request.client.redirectHost,
      request.client.redirectVerified, options, passwordLogin, error, cookies, request.redirectUri)
  }

  /** someone has logged in for [pending]: show them what they are approving. [issuer] goes on a refusal, as iss */
  fun loggedIn(here: String, pending: McpPendingRequest, personId: UUID, provider: String, at: Instant,
               issuer: String?): Response {
    if (!api.authenticated(pending.id, personId, provider, at)) {
      return McpPages.error(400, "This request has expired", "It took too long, or has already been used.")
    }
    return consentPage(here, pending, personId, issuer)
  }

  fun consentPage(here: String, pending: McpPendingRequest, personId: UUID, issuer: String?): Response {
    val policy = sessions.policy(pending.organisationId)
    val ceiling = if (policy.allowsClient(pending.client)) {
      sessions.scopeCeiling(personId, pending.organisationId, policy)
    } else null
    if (ceiling == null) {
      log.info("mcp: {} may not connect {}", personId, pending.client.clientName)
      return refuse(pending, issuer, "access_denied", "your organisation doesn't let you connect this AI assistant")
    }

    val token = api.newConsentToken(pending.id)
      ?: return McpPages.error(400, "This request has expired", "It took too long, or has already been used.")
    val person = personApi.get(personId, Opts.empty())
    val organisation = try {
      organizationApi.get()?.name
    } catch (e: Exception) {
      null
    }
    return McpPages.consent(here, pending.id.toString(), token, person?.name ?: person?.email ?: "you", organisation,
      pending.client.clientName, pending.client.redirectHost, pending.client.redirectVerified,
      ceiling == McpScopes.FULL, pending.scope == McpScopes.FULL, policy.maxSessionTtl, listOf(),
      pending.redirectUri)
  }

  fun freshEnough(at: Instant?): Boolean =
    at == null || !at.isBefore(clock.instant().minus(Duration.ofMinutes(freshLoginMinutes ?: 5)))
}

/** carries an SSO login started from the MCP login page on to the consent page */
class McpLoginContinuation @Inject constructor(
  private val flow: McpAuthorisationFlow,
  private val adapter: SsoPersonResolver,
) : SsoLoginContinuation {
  companion object {
    private val log: Logger = LoggerFactory.getLogger(McpLoginContinuation::class.java)
    private const val OAUTH = "oauth:"
    private const val SAML = "saml:"
  }

  override fun starting(waiting: String, loginKey: String, headers: HttpHeaders): Boolean =
    starting(waiting, loginKey, headers, null)

  override fun starting(waiting: String, loginKey: String, headers: HttpHeaders, serverBase: URI?): Boolean {
    val id = flow.requestId(waiting) ?: return false
    val pending = flow.api.pending(id) ?: return false
    if (pending.personId != null || !flow.bound(id, headers, flow.secure(serverBase, headers))) return false
    return flow.api.loginStarted(id, loginKey.removePrefix(OAUTH).takeIf { loginKey.startsWith(OAUTH) },
      loginKey.removePrefix(SAML).takeIf { loginKey.startsWith(SAML) })
  }

  override fun completed(loginKey: String, login: VerifiedSsoLogin, headers: HttpHeaders): Response? {
    val oauth = loginKey.startsWith(OAUTH)
    val nonce = loginKey.removePrefix(OAUTH).takeIf { oauth }
    val samlRequestId = loginKey.removePrefix(SAML).takeIf { loginKey.startsWith(SAML) }
    val pending = flow.api.pendingForLogin(nonce, samlRequestId)
    if (pending == null) {
      // a login started for a request that expired or finished since, or started signing in again, is still not an
      // ordinary one
      return if (flow.api.waitedOnLogin(nonce, samlRequestId)) {
        McpPages.error(403, "This request has expired",
          "Connecting the AI assistant took too long, or you started signing in for it again. Please start connecting " +
            "it again from the assistant.")
      } else null
    }

    // from here on it is never an ordinary login, whatever goes wrong
    if (!flow.bound(pending.id, headers, flow.secure(login.serverBase, headers))) {
      log.warn("mcp: a login for a connection request came back to a browser that didn't start it")
      return McpPages.error(403, "This sign-in can't be used",
        "It was started in another browser, or that browser's cookie has expired.")
    }
    if (!flow.freshEnough(login.authenticatedAt)) {
      return McpPages.error(403, "Please sign in again",
        "Your identity provider used an earlier sign-in. Connecting an AI assistant needs you to sign in now.")
    }
    val person = adapter.personFor(login.email, login.name, login.userMustExist)
      ?: return McpPages.error(403, "You can't sign in", "This account can't sign in to FeatureHub.")

    // this page is at .../oauth/auth or .../saml/{id}/sso: the MCP pages are relative to it
    val here = if (oauth) "../mcp/oauth/" else "../../mcp/oauth/"
    val issuer = login.serverBase?.let { McpUrls.issuer(McpUrls.base(it) { name -> headers.getHeaderString(name) }) }
    return flow.loggedIn(here, pending, person.id!!.id, login.provider, login.authenticatedAt ?: flow.clock.instant(),
      issuer)
  }
}
