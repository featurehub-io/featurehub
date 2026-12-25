package io.featurehub.mr.mcp.oauth

import com.fasterxml.jackson.databind.JsonNode
import io.featurehub.db.api.AuthenticationApi
import io.featurehub.db.api.McpAccessMode
import io.featurehub.db.api.McpClientPolicy
import io.featurehub.db.api.McpCodeGrant
import io.featurehub.db.api.McpCodeRedemption
import io.featurehub.db.api.McpRefreshResult
import io.featurehub.db.api.McpScopes
import io.featurehub.db.api.McpSessionApi
import io.featurehub.db.api.NewMcpPendingRequest
import io.featurehub.db.api.NewMcpSession
import io.featurehub.jersey.config.CacheJsonMapper
import io.featurehub.mr.mcp.McpUrls
import jakarta.inject.Inject
import jakarta.persistence.PersistenceException
import jakarta.ws.rs.Consumes
import jakarta.ws.rs.FormParam
import jakarta.ws.rs.GET
import jakarta.ws.rs.POST
import jakarta.ws.rs.Path
import jakarta.ws.rs.QueryParam
import jakarta.ws.rs.core.Context
import jakarta.ws.rs.core.HttpHeaders
import jakarta.ws.rs.core.MediaType
import jakarta.ws.rs.core.Response
import jakarta.ws.rs.core.UriInfo
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.io.InputStream
import java.net.URI
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.Clock
import java.time.Duration
import java.util.Base64

/**
 * The OAuth 2.1 authorisation server AI assistants connect through (the MCP authorization spec): public clients only,
 * PKCE with S256 always, codes single use, and the person always sees and approves what they are connecting.
 * Clients register (RFC 7591, nothing stored) or are identified by a client ID metadata document.
 */
@Path("/mcp/oauth")
class McpAuthorisationResource @Inject constructor(
  private val flow: McpAuthorisationFlow,
  private val documents: McpClientMetadataDocuments,
  private val sessions: McpSessionApi,
  private val authenticationApi: AuthenticationApi,
) {
  companion object {
    private val log: Logger = LoggerFactory.getLogger(McpAuthorisationResource::class.java)
    private val mapper = CacheJsonMapper.mapper
    private val challengePattern = Regex("^[A-Za-z0-9_-]{43}$")
    private val verifierPattern = Regex("^[A-Za-z0-9._~-]{43,128}$")
    const val MAX_STATE = 1000
    const val MAX_REGISTRATION_BYTES = 16 * 1024

    @JvmStatic
    fun s256(verifier: String): String = Base64.getUrlEncoder().withoutPadding()
      .encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(StandardCharsets.US_ASCII)))

    private fun sameResource(a: String, b: String) = a.trimEnd('/') == b.trimEnd('/')
  }

  var clock: Clock = Clock.systemUTC()

  private fun findClient(clientId: String): McpClient? =
    if (documents.isMetadataUrl(clientId)) documents.find(clientId) else flow.registrations.registered(clientId)

  @GET
  @Path("/authorize")
  fun authorize(
    @QueryParam("response_type") responseType: String?,
    @QueryParam("client_id") clientId: String?,
    @QueryParam("redirect_uri") redirectUri: String?,
    @QueryParam("code_challenge") codeChallenge: String?,
    @QueryParam("code_challenge_method") codeChallengeMethod: String?,
    @QueryParam("scope") scope: String?,
    @QueryParam("state") state: String?,
    @QueryParam("resource") resource: String?,
    @Context uriInfo: UriInfo,
    @Context headers: HttpHeaders,
  ): Response {
    val base = McpUrls.base(uriInfo, headers)
    val organisationId = sessions.organisationHere()
    val policy = sessions.policy(organisationId)

    // until the client and its redirect URI are known good, nothing is sent back to it: the person sees why
    if (clientId.isNullOrBlank()) return McpPages.error(400, "This assistant didn't say who it is", "client_id is missing.")
    // before anything is fetched for the client: with MCP turned off, nothing is looked up or fetched for anyone
    if (policy.access == McpAccessMode.NONE) {
      return McpPages.error(403, "AI assistants can't connect", "This FeatureHub doesn't allow AI assistants to connect.")
    }
    // an assistant receiving access on the person's own computer or through an app's link can't be verified, so its
    // metadata document doesn't matter to whether it may connect: only whether local assistants are allowed, or its
    // link's scheme is trusted, does (decided from a redirect URI that is good, so any string that isn't https can't
    // stand in for one)
    val unverified = McpRedirects.unverifiedClient(clientId, redirectUri)
    if (documents.isMetadataUrl(clientId) && policy.clientPolicy == McpClientPolicy.ALLOWLIST &&
      clientId !in policy.allowedClients && !(unverified != null && policy.allowsClient(unverified))) {
      // checked before fetching anything for it
      return McpPages.error(403, "This assistant isn't allowed", "Your organisation only allows certain AI assistants.")
    }
    val client = try {
      findClient(clientId)
    } catch (e: McpClientUnavailable) {
      return McpPages.error(503, "Please try again shortly", "FeatureHub couldn't check this AI assistant just now.")
    } ?: return McpPages.error(400, "FeatureHub doesn't know this assistant",
      "Its client id isn't one FeatureHub registered or can look up. Try connecting it again.")

    if (redirectUri.isNullOrBlank() || !McpRedirects.allowed(client.redirectUris, redirectUri)) {
      return McpPages.error(400, "This request can't be used", "The assistant's redirect URI isn't one it registered.")
    }

    val info = client.info(redirectUri)
    val pending = flow.newRequest(NewMcpPendingRequest(organisationId, info, redirectUri, codeChallenge ?: "",
      McpScopes.requested(scope), state, resource))

    // nor is anything sent back before someone has signed in: anyone can register a redirect URI, so redirecting to
    // one for a request no-one has signed in to would make this an open redirector
    if (state != null && state.length > MAX_STATE) {
      return McpPages.error(400, "This request can't be used", "Its state is too long.")
    }
    if (responseType != "code") {
      return McpPages.error(400, "This request can't be used", "The assistant must ask for an authorization code.")
    }
    if (codeChallengeMethod != "S256" || codeChallenge == null || !challengePattern.matches(codeChallenge)) {
      return McpPages.error(400, "This request can't be used", "The assistant must use PKCE with S256.")
    }
    if (resource != null && !sameResource(resource, McpUrls.resource(base))) {
      return McpPages.error(400, "This request can't be used",
        "It asks for a resource that isn't this server's (${McpUrls.resource(base)}).")
    }
    if (!policy.allowsClient(info)) {
      return McpPages.error(403, "This assistant isn't allowed", "Your organisation only allows certain AI assistants.")
    }

    // nothing is kept until someone signs in for it: the request goes out signed in the page, and comes back with the
    // sign-in. The page is at .../mcp/oauth/authorize, so its forms post next to it
    return flow.loginPage("", flow.ticket(pending), pending, null,
      listOf(flow.bindCookie(pending.id, flow.secure(uriInfo.baseUri, headers))))
  }

  private fun boundPending(request: String?, uriInfo: UriInfo, headers: HttpHeaders) =
    flow.requestId(request)?.let { id ->
      flow.api.pending(id)?.takeIf { flow.bound(id, headers, flow.secure(uriInfo.baseUri, headers)) }
    }

  /** a request from a login page ([ticket]), when this is the browser it was given to */
  private fun boundTicket(ticket: String?, uriInfo: UriInfo, headers: HttpHeaders) =
    flow.fromTicket(ticket)?.takeIf { flow.bound(it.id, headers, flow.secure(uriInfo.baseUri, headers)) }

  private fun expired() = McpPages.error(400, "This request has expired",
    "It took too long, has already been used, or was started in another browser.")

  /** start signing in with an identity provider: the request is kept now, so the login can carry it on */
  @POST
  @Path("/sso")
  @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
  fun sso(
    @FormParam("request") request: String?,
    @FormParam("provider") provider: String?,
    @Context uriInfo: UriInfo,
    @Context headers: HttpHeaders,
  ): Response {
    if (!sameSite(headers)) return McpPages.error(403, "This request can't be used", "It came from another site.")
    val ticketed = boundTicket(request, uriInfo, headers) ?: return expired()
    val source = flow.loginSource(provider)
      ?: return McpPages.error(400, "Sign in another way", "That way of signing in isn't available.")
    val pending = flow.keep(ticketed) ?: return expired()
    val url = source.continuingLoginUrl(pending.id.toString())
      ?: return McpPages.error(400, "Sign in another way", "That way of signing in isn't available.")
    return Response.seeOther(URI.create(url)).header("Cache-Control", "no-store").build()
  }

  @POST
  @Path("/login")
  @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
  fun login(
    @FormParam("request") request: String?,
    @FormParam("email") email: String?,
    @FormParam("password") password: String?,
    @Context uriInfo: UriInfo,
    @Context headers: HttpHeaders,
  ): Response {
    if (!flow.passwordLogin) return McpPages.error(403, "Sign in another way", "Password sign-in is turned off.")
    if (!sameSite(headers)) return McpPages.error(403, "This request can't be used", "It came from another site.")
    val ticketed = boundTicket(request, uriInfo, headers) ?: return expired()

    val signedIn = if (email.isNullOrBlank() || password.isNullOrBlank()) null else
      authenticationApi.loginWithFingerprint(email.trim(), password)
    val person = signedIn?.person
    // the request is still only in the page: a wrong password keeps nothing
    if (person == null) return flow.loginPage("", request!!, ticketed, "That email and password didn't match.")
    // a temporary password, which whoever reset it knows, never connects an assistant: they choose their own first
    if (person.passwordRequiresReset == true) {
      return McpPages.error(403, "Choose a new password first",
        "Your password was reset. Sign in to FeatureHub and choose a new password, then connect your AI assistant again.")
    }

    val pending = flow.keep(ticketed) ?: return expired()
    val response = flow.loggedIn("", pending, person.id!!.id, McpAuthorisationFlow.LOCAL_PROVIDER, clock.instant(),
      McpUrls.issuer(McpUrls.base(uriInfo, headers)))

    // a reset finishes the requests someone has signed in for, which this only now is. One since the password was
    // checked above missed it, so check their password is still the one that matched: from here on a reset finds
    // the request. Without hashing it again, or counting as a second sign-in
    if (!authenticationApi.passwordUnchanged(person.id!!.id, signedIn.fingerprint)) {
      flow.api.finish(pending.id)
      return McpPages.error(403, "Your password has changed",
        "It was changed while you were signing in. Please start connecting your AI assistant again.")
    }
    return response
  }

  /** a browser that says where a form came from must say it came from here */
  private fun sameSite(headers: HttpHeaders): Boolean =
    headers.getHeaderString("Sec-Fetch-Site").let { it == null || it == "same-origin" }

  @POST
  @Path("/consent")
  @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
  fun consent(
    @FormParam("request") request: String?,
    @FormParam("consent") consentToken: String?,
    @FormParam("scope") scope: String?,
    @FormParam("decision") decision: String?,
    @Context uriInfo: UriInfo,
    @Context headers: HttpHeaders,
  ): Response {
    if (!sameSite(headers)) return McpPages.error(403, "This approval can't be used", "It came from another site.")
    val pending = boundPending(request, uriInfo, headers)
      ?: return McpPages.error(400, "This request has expired", "It took too long, or was started in another browser.")
    val personId = pending.personId
      ?: return McpPages.error(400, "This request can't be used", "Nobody has signed in for it.")
    val issuer = McpUrls.issuer(McpUrls.base(uriInfo, headers))
    val cookies = flow.clearCookies(pending.id, headers)

    // either answer needs the token from the page this person was shown, so nothing else can finish the request
    fun declined(why: String): Response =
      if (consentToken != null && flow.api.decline(pending.id, personId, consentToken)) {
        flow.refuse(pending.redirectUri, pending.state, issuer, "access_denied", why, cookies)
      } else McpPages.error(400, "This answer can't be used", "The page has expired, or was already answered.")

    if (decision != "approve") return declined("the request was declined")

    // what they may do is checked again now, as it may have changed while the page was open
    val policy = sessions.policy(pending.organisationId)
    val ceiling = if (policy.allowsClient(pending.client)) {
      sessions.scopeCeiling(personId, pending.organisationId, policy)
    } else null
    ceiling ?: return declined("your organisation doesn't let you connect this AI assistant")

    val granted = McpScopes.min(McpScopes.min(McpScopes.parse(scope), pending.scope), ceiling)
    val code = consentToken?.let { flow.api.approve(pending.id, personId, it, granted) }
      ?: return McpPages.error(400, "This approval can't be used", "It has expired, or was already given.")

    log.info("mcp: {} approved {} ({}) with scope {}", personId, pending.client.clientName,
      pending.client.clientIdentifier ?: "unverified", granted)
    return Response.seeOther(flow.redirect(pending, issuer, mapOf("code" to code)))
      .header("Cache-Control", "no-store")
      .apply { cookies.forEach { cookie(it) } }
      .build()
  }

  private fun json(status: Int, body: Any): Response = Response.status(status).type(MediaType.APPLICATION_JSON_TYPE)
    .header("Cache-Control", "no-store").header("Pragma", "no-cache").entity(mapper.writeValueAsString(body)).build()

  private fun oauthError(error: String, description: String, status: Int = 400): Response =
    json(status, mapOf("error" to error, "error_description" to description))

  @POST
  @Path("/token")
  @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
  fun token(
    @FormParam("grant_type") grantType: String?,
    @FormParam("code") code: String?,
    @FormParam("redirect_uri") redirectUri: String?,
    @FormParam("client_id") clientId: String?,
    @FormParam("code_verifier") codeVerifier: String?,
    @FormParam("refresh_token") refreshToken: String?,
    @FormParam("resource") resource: String?,
    @Context uriInfo: UriInfo,
    @Context headers: HttpHeaders,
  ): Response = try {
    when (grantType) {
      "authorization_code" -> exchangeCode(code, redirectUri, clientId, codeVerifier, resource,
        McpUrls.resource(McpUrls.base(uriInfo, headers)))
      "refresh_token" -> refresh(refreshToken, clientId)
      else -> oauthError("unsupported_grant_type", "use authorization_code or refresh_token")
    }
  } catch (e: PersistenceException) {
    log.error("mcp: token request failed", e)
    Response.status(503).header("Retry-After", "5").type(MediaType.APPLICATION_JSON_TYPE)
      .entity(mapper.writeValueAsString(mapOf("error" to "temporarily_unavailable"))).build()
  }

  private fun exchangeCode(code: String?, redirectUri: String?, clientId: String?, verifier: String?,
                           resource: String?, ourResource: String): Response {
    if (code.isNullOrBlank() || redirectUri.isNullOrBlank() || clientId.isNullOrBlank()) {
      return oauthError("invalid_request", "code, redirect_uri and client_id are required")
    }
    if (verifier == null || !verifierPattern.matches(verifier)) {
      return oauthError("invalid_request", "a code_verifier of 43 to 128 characters is required")
    }

    fun refusal(grant: McpCodeGrant): Response? {
      if (grant.client.clientId != clientId) return oauthError("invalid_grant", "this code was issued to another client")
      if (grant.redirectUri != redirectUri) return oauthError("invalid_grant", "redirect_uri doesn't match")
      if (!MessageDigest.isEqual(s256(verifier).toByteArray(), grant.codeChallenge.toByteArray())) {
        return oauthError("invalid_grant", "the code_verifier doesn't match")
      }
      if (resource != null && !sameResource(resource, grant.resource ?: ourResource)) {
        return oauthError("invalid_target", "this code is for ${grant.resource ?: ourResource}")
      }
      return null
    }

    // checked before the code is used up, so a request that gets it wrong doesn't spend the client's code
    flow.api.peek(code)?.let { grant -> refusal(grant)?.let { return it } }

    val grant = when (val redeemed = flow.api.redeem(code)) {
      is McpCodeRedemption.Redeemed -> redeemed.grant
      is McpCodeRedemption.Reused -> {
        // a code used twice may have been stolen: whatever the first use got ends
        redeemed.sessionId?.let { sessions.revoke(it, redeemed.personId, null) }
        log.warn("mcp: an authorisation code was used again; its session (if any) is revoked")
        return oauthError("invalid_grant", "this code has already been used")
      }
      McpCodeRedemption.Unknown -> return oauthError("invalid_grant", "this code isn't valid or has expired")
    }
    refusal(grant)?.let { return it }

    val tokens = try {
      sessions.create(NewMcpSession(grant.personId, grant.organisationId, grant.client, grant.scope,
        grant.loginProvider, grant.whenAuthenticated))
    } catch (e: McpSessionApi.NoAccessException) {
      return oauthError("invalid_grant", e.message ?: "this person may not connect an AI assistant")
    }
    if (!flow.api.codeGotSession(code, tokens.sessionId)) {
      // the code was used again while this exchange was in progress (neither use keeps what it got), or its person's
      // password was reset
      sessions.revoke(tokens.sessionId, grant.personId, null)
      log.warn("mcp: an authorisation code was used again, or its person's password reset, during its exchange; the " +
        "session it got is revoked")
      return oauthError("invalid_grant", "this code can't be used any more")
    }

    return json(200, tokenResponse(tokens.accessToken, tokens.refreshToken, tokens.accessExpiresAt, tokens.scope))
  }

  private fun tokenResponse(access: String, refresh: String, expires: java.time.Instant, scope: String) = mapOf(
    "access_token" to access,
    "token_type" to "Bearer",
    "expires_in" to Duration.between(clock.instant(), expires).seconds.coerceAtLeast(0),
    "refresh_token" to refresh,
    "scope" to McpScopes.oauth(scope),
  )

  private fun refresh(refreshToken: String?, clientId: String?): Response {
    if (refreshToken.isNullOrBlank()) return oauthError("invalid_request", "refresh_token is required")
    // a refresh token is only good for the client it was issued to, and a public client must say who it is (OAuth 2.1
    // 4.3.1), or leaving client_id out would skip the check
    if (clientId.isNullOrBlank()) return oauthError("invalid_request", "client_id is required")
    sessions.refreshClient(refreshToken)?.let { issuedTo ->
      if (issuedTo != clientId) return oauthError("invalid_grant", "this refresh token was issued to another client")
    }
    return when (val result = sessions.refresh(refreshToken)) {
      is McpRefreshResult.Refreshed -> result.tokens.let {
        json(200, tokenResponse(it.accessToken, it.refreshToken, it.accessExpiresAt, it.scope))
      }
      is McpRefreshResult.Ended -> oauthError("invalid_grant",
        "this connection has ended" + (result.reason?.let { " (${it.name.lowercase()})" } ?: "") + ": connect again")
      McpRefreshResult.AlreadyRefreshed -> oauthError("invalid_grant", "this refresh token was just used")
    }
  }

  @POST
  @Path("/register")
  fun register(body: InputStream): Response {
    val bytes = body.readNBytes(MAX_REGISTRATION_BYTES + 1)
    if (bytes.size > MAX_REGISTRATION_BYTES) return oauthError("invalid_client_metadata", "the registration is too large")
    val doc: JsonNode = try {
      mapper.readTree(bytes)
    } catch (e: Exception) {
      null
    }?.takeIf { it.isObject } ?: return oauthError("invalid_client_metadata", "the registration must be a JSON object")

    doc.get("token_endpoint_auth_method")?.let {
      if (it.asText() != "none") return oauthError("invalid_client_metadata", "only public clients are supported (none)")
    }
    doc.get("grant_types")?.let { types ->
      if (!types.isArray || types.any { it.asText() !in setOf("authorization_code", "refresh_token") }) {
        return oauthError("invalid_client_metadata", "grant_types may only be authorization_code and refresh_token")
      }
    }
    doc.get("response_types")?.let { types ->
      if (!types.isArray || types.any { it.asText() != "code" }) {
        return oauthError("invalid_client_metadata", "response_types may only be code")
      }
    }
    val redirects = doc.get("redirect_uris")?.takeIf { it.isArray && it.all(JsonNode::isTextual) }
      ?: return oauthError("invalid_redirect_uri", "redirect_uris must be a list of URIs")
    val name = doc.get("client_name")?.takeIf { it.isTextual }?.asText()

    val client = try {
      flow.registrations.register(name, redirects.map { it.asText() })
    } catch (e: IllegalArgumentException) {
      return oauthError(if (e.message?.contains("redirect") == true) "invalid_redirect_uri" else "invalid_client_metadata",
        e.message ?: "the registration isn't valid")
    }

    return json(201, mapOf(
      "client_id" to client.clientId,
      "client_id_issued_at" to clock.instant().epochSecond,
      "client_name" to client.name,
      "redirect_uris" to client.redirectUris,
      "grant_types" to listOf("authorization_code", "refresh_token"),
      "response_types" to listOf("code"),
      "token_endpoint_auth_method" to "none",
    ))
  }
}
