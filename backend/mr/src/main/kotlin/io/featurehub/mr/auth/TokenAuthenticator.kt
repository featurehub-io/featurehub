package io.featurehub.mr.auth

import cd.connect.app.config.ConfigKey
import cd.connect.app.config.DeclaredConfigResolver
import io.featurehub.db.api.McpScopes
import io.featurehub.db.api.McpSessionCheck
import io.featurehub.db.api.PersonalAccessTokenApi
import io.featurehub.db.api.ScimTokenApi
import io.featurehub.db.api.tokens.AccessTokenFormat
import io.featurehub.db.api.tokens.AccessTokenKind
import io.featurehub.db.api.tokens.TokenScopes
import io.featurehub.mr.api.AllowedDuringPasswordReset
import io.featurehub.mr.api.McpEndpoint
import io.featurehub.mr.api.ReadScope
import io.featurehub.mr.api.ScimEndpoint
import io.featurehub.mr.api.SessionOnly
import io.featurehub.mr.api.TokenScope
import io.featurehub.mr.scim.ScimErrors
import jakarta.inject.Inject
import jakarta.persistence.PersistenceException
import jakarta.ws.rs.WebApplicationException
import jakarta.ws.rs.core.HttpHeaders
import jakarta.ws.rs.core.MediaType
import jakarta.ws.rs.core.Response
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.lang.reflect.Method
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * What [TokenAuthenticator] decided about a request.
 */
sealed class TokenDecision {
  /** the request may go ahead as this session or token */
  class Accepted(val token: SessionToken) : TokenDecision()

  /** the request must stop with this response */
  class Rejected(val response: Response) : TokenDecision()
}

/**
 * Whether a kind of caller may reach a kind of endpoint at all, such as an API that can be turned off for an
 * organisation. It is asked before the token is looked up, so it must answer from settings it already has (cached),
 * never from the database: that keeps a switched-off endpoint cheap to refuse, even under load.
 */
fun interface EndpointGate {
  /**
   * @param kind the kind of token presented, or null for an interactive session (or no token)
   * @param organisationId the organisation the request is for, when the endpoint knows it without the token
   * @return null to go on, or the response that ends the request (such as 404 for an endpoint that is turned off)
   */
  fun check(kind: AccessTokenKind?, organisationId: UUID?): Response?
}

/**
 * The one place that decides whether a bearer token may call an operation, so every request listener that
 * authenticates the admin API applies the same rules. A listener finds the operation and its own context (such as an
 * organisation in the path), then asks this.
 *
 * - A token without one of our prefixes is an interactive session, checked as it always was. If it isn't one, and is
 *   [LEGACY_TOKEN_LENGTH] letters and digits, it may be a legacy token: an admin service account's token from before
 *   those were personal access tokens. That is looked up as one, and held to every rule below but the format,
 *   starting with the endpoint's gate, which is asked again, as for a personal access token.
 * - A personal access token (`fhp_`) must be well formed, active, turned on for its organisation, and its owner must
 *   not have to reset their password and must be in a group of the organisation. Then its scope must allow the
 *   operation: never one marked [SessionOnly]; a read (a GET, or one marked [ReadScope]) with any scope; anything
 *   else needs `full`, or every scope the operation's [TokenScope] names. A token holding a scope the organisation no
 *   longer allows is suspended (401).
 * - A SCIM endpoint (marked [ScimEndpoint]) takes only a SCIM token (`fhs_`), and only while SCIM is turned on:
 *   while it is off every call gets 404, as if SCIM didn't exist, before anything is looked up. Its answers are SCIM
 *   errors, as an identity provider expects.
 * - An MCP access token (`fhm_`) is accepted only by the MCP endpoint (marked [McpEndpoint]), which accepts nothing
 *   else. Its session must be live, within today's `mcp.session.max-ttl`, for a person who may still use FeatureHub,
 *   in a group the organisation lets connect, and with a client the organisation still allows. The HTTP method says
 *   nothing about an MCP message, so no scope rule is applied here: each tool checks the session's scope itself.
 * - Any other kind of token is refused here: those belong to other endpoints.
 *
 * A token that is bad or unknown gets 401. A good token that may not do this gets 403, so a tool can tell the two
 * apart.
 *
 * What can be decided without looking the token up is decided first, so a refused request costs little: the
 * endpoint's [EndpointGate], then the token's form, then (when the endpoint knows its organisation) whether personal
 * access tokens are turned on and not blocked there, then the token's own request limit. The block list is in memory;
 * the on/off switch is read from the database on a cache miss, then cached for the cache period (requests that miss
 * at the same moment each read it, as a miss isn't shared). A block found this way is answered 403 before the
 * lookup, so it tells any well-formed token that the organisation is blocked, as the 401 for tokens being turned off
 * tells it they are off; neither says anything about the token.
 *
 * The organisation's request limit is charged last, once the token is known to be one of its own, so made up tokens
 * can't use up a real organisation's limit. That means an organisation over its limit still costs a lookup for each
 * of its requests; only the per-token limit sheds that work. An endpoint that knows its organisation only accepts that
 * organisation's tokens: one from another organisation is refused as unknown (401).
 */
class TokenAuthenticator @Inject constructor(
  private val authRepository: AuthenticationRepository,
  private val personalAccessTokenApi: PersonalAccessTokenApi,
  private val scimTokenApi: ScimTokenApi,
) {
  private class OperationRules(op: Method) {
    val allowedDuringPasswordReset = op.isAnnotationPresent(AllowedDuringPasswordReset::class.java)
    val sessionOnly = op.isAnnotationPresent(SessionOnly::class.java)
    val readScope = op.isAnnotationPresent(ReadScope::class.java)
    val scimEndpoint = op.isAnnotationPresent(ScimEndpoint::class.java)
    val mcpEndpoint = op.isAnnotationPresent(McpEndpoint::class.java)
    /** the scopes a token needs for this operation if it changes something: none listed means only full will do */
    val tokenScopes: Set<String> = op.getAnnotation(TokenScope::class.java)?.value?.map { it.lowercase() }?.toSet()
      ?: setOf()
  }

  private val rules = ConcurrentHashMap<Method, OperationRules>()

  /**
   * Organisations whose personal access tokens the operator has blocked (comma separated ids), to stop one
   * organisation's runaway automation without going through its admins or the admin app. Answered with 403.
   */
  @ConfigKey("pat.blocked-organisations")
  var blockedOrganisationsConfig: String? = ""

  /** the most requests one personal access token may make a minute, on each server; 0 or less for no limit */
  @ConfigKey("pat.rate-limit.per-token-per-minute")
  var perTokenPerMinute: Int? = 1200

  /** the most personal access token requests one organisation may make a minute, on each server; 0 or less for none */
  @ConfigKey("pat.rate-limit.per-organisation-per-minute")
  var perOrganisationPerMinute: Int? = 6000

  /** the most requests one SCIM token may make a minute, on each server; 0 or less for no limit */
  @ConfigKey("scim.rate-limit.per-token-per-minute")
  var perScimTokenPerMinute: Int? = 1200

  /**
   * The most requests one MCP access token may make a minute, on each server; 0 or less for no limit. Counted by token,
   * before the session is looked up, so a flood never reaches the database. A refreshed token starts a new count, so
   * around a refresh, while the previous token is still accepted, a session can make up to twice this.
   */
  @ConfigKey("mcp.rate-limit.per-token-per-minute")
  var perMcpTokenPerMinute: Int? = 600

  private val blockedOrganisations: Set<UUID>
  internal val perScimToken: RateLimiter
  internal val perToken: RateLimiter
  internal val perMcpToken: RateLimiter
  internal val perOrganisation: RateLimiter

  init {
    DeclaredConfigResolver.resolve(this)
    blockedOrganisations = (blockedOrganisationsConfig ?: "").split(",").map { it.trim() }.filter { it.isNotEmpty() }
      .mapNotNull {
        try {
          UUID.fromString(it)
        } catch (e: IllegalArgumentException) {
          log.error("pat.blocked-organisations: `{}` is not an organisation id, ignored", it)
          null
        }
      }.toSet()
    perToken = RateLimiter(perTokenPerMinute ?: 0)
    perScimToken = RateLimiter(perScimTokenPerMinute ?: 0)
    perMcpToken = RateLimiter(perMcpTokenPerMinute ?: 0)
    perOrganisation = RateLimiter(perOrganisationPerMinute ?: 0)
  }

  companion object {
    private val log: Logger = LoggerFactory.getLogger(TokenAuthenticator::class.java)
    private val readMethods = setOf("GET", "HEAD")

    fun unauthorized(message: String = "Please login."): Response =
      Response.status(Response.Status.UNAUTHORIZED).type(MediaType.TEXT_PLAIN_TYPE).entity(message).build()

    private fun turnedOff(): Response = unauthorized("personal access tokens are turned off for this organisation")

    /** how many seconds a client is asked to wait when a token can't be checked */
    const val retryAfterSeconds = 5

    /**
     * The length of an admin service account's token from before those were personal access tokens. Sessions are
     * shorter, so only an unprefixed token of this length that isn't a session costs a second lookup.
     */
    const val LEGACY_TOKEN_LENGTH = 48

    private fun mayBeLegacy(token: String): Boolean =
      token.length == LEGACY_TOKEN_LENGTH && token.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' }

    fun unavailable(): Response =
      Response.status(Response.Status.SERVICE_UNAVAILABLE).type(MediaType.TEXT_PLAIN_TYPE)
        .header(HttpHeaders.RETRY_AFTER, retryAfterSeconds)
        .entity("authentication is unavailable, please try again shortly").build()

    fun tooManyRequests(retryAfterSeconds: Long, message: String): Response =
      Response.status(Response.Status.TOO_MANY_REQUESTS).type(MediaType.TEXT_PLAIN_TYPE)
        .header(HttpHeaders.RETRY_AFTER, retryAfterSeconds).entity(message).build()

    fun forbidden(message: String): Response =
      Response.status(Response.Status.FORBIDDEN).type(MediaType.TEXT_PLAIN_TYPE).entity(message).build()
  }

  /**
   * @param bearerToken the token from the Authorization header, without "Bearer "
   * @param operation the resource method the request matched
   * @param httpMethod the request's HTTP method
   * @param ipAddress where the request came from, if known, recorded as a token's last use
   * @param enforcePasswordReset whether someone who must reset their password is held to the operations that allow it
   * @param organisationId the organisation the request is for, when the endpoint knows it without the token (from
   * its path): a personal access token is then refused before it is looked up if the organisation has them off
   * @param gate the endpoint's own check of whether this kind of caller may reach it, made before anything else
   */
  @JvmOverloads
  fun authenticate(
    bearerToken: String?,
    operation: Method,
    httpMethod: String,
    ipAddress: String?,
    enforcePasswordReset: Boolean = true,
    organisationId: UUID? = null,
    gate: EndpointGate? = null,
  ): TokenDecision {
    val kind = if (bearerToken.isNullOrBlank()) null else AccessTokenKind.of(bearerToken)
    val rules = rules.computeIfAbsent(operation) { OperationRules(it) }

    // SCIM endpoints take SCIM tokens and nothing else; they are refused everywhere else, as below
    if (rules.scimEndpoint) {
      return scim(bearerToken, kind, ipAddress, organisationId)
    }

    gate?.check(kind, organisationId)?.let { return TokenDecision.Rejected(it) }

    if (bearerToken.isNullOrBlank()) {
      return TokenDecision.Rejected(unauthorized())
    }

    // the MCP endpoint takes MCP access tokens and nothing else; they are refused everywhere else, as below
    if (rules.mcpEndpoint) {
      return try {
        if (kind == AccessTokenKind.MCP) mcpSession(bearerToken, ipAddress, organisationId)
          else TokenDecision.Rejected(unauthorized())
      } catch (e: WebApplicationException) {
        throw e
      } catch (e: PersistenceException) {
        log.error("authentication: could not check an MCP token, answering 503", e)
        TokenDecision.Rejected(unavailable())
      }
    }

    // the MCP endpoint takes MCP access tokens and nothing else; they are refused everywhere else, as below
    if (rules.mcpEndpoint) {
      return try {
        if (kind == AccessTokenKind.MCP) mcpSession(bearerToken, ipAddress, organisationId)
          else TokenDecision.Rejected(unauthorized())
      } catch (e: WebApplicationException) {
        throw e
      } catch (e: PersistenceException) {
        log.error("authentication: could not check an MCP token, answering 503", e)
        TokenDecision.Rejected(unavailable())
      }
    }

    return try {
      when (kind) {
        null -> session(bearerToken, rules, enforcePasswordReset, httpMethod, ipAddress, organisationId, gate)
        AccessTokenKind.PERSONAL ->
          personalAccessToken(bearerToken, rules, httpMethod, ipAddress, organisationId, legacy = false)
        else -> TokenDecision.Rejected(unauthorized())
      }
    } catch (e: WebApplicationException) {
      throw e
    } catch (e: PersistenceException) {
      // the database failed (Ebean wraps SQL and connection pool failures in this), so we can't tell whether the
      // token is good. That is never a 401 or 403, which tell a client its token is bad and it should log in again or
      // give up: a 503 with Retry-After says try again shortly. Anything else is a bug, and stays a 500, as retrying
      // won't help
      log.error("authentication: could not check a token, answering 503", e)
      TokenDecision.Rejected(unavailable())
    }
  }

  /**
   * @param organisationId the organisation whose SCIM endpoint was called, when its path names it: a token only works
   * for its own organisation, as personal access tokens do
   */
  private fun scim(token: String?, kind: AccessTokenKind?, ipAddress: String?, organisationId: UUID?): TokenDecision {
    return try {
      // turned off, SCIM isn't there: the same 404 whatever is sent, and no token is looked up
      if (!scimTokenApi.isEnabled()) {
        return TokenDecision.Rejected(ScimErrors.response(404, "SCIM is not turned on"))
      }

      if (token.isNullOrBlank() || kind != AccessTokenKind.SCIM ||
        !AccessTokenFormat.isWellFormed(token, AccessTokenKind.SCIM)) {
        return TokenDecision.Rejected(ScimErrors.response(401, "a SCIM token is needed"))
      }

      // keyed by the hash, so the map holds no token values
      val wait = perScimToken.acquire(AccessTokenFormat.hash(token))
      if (wait > 0) {
        return TokenDecision.Rejected(ScimErrors.response(429, "this token has made too many requests",
          retryAfterSeconds = wait))
      }

      val found = scimTokenApi.findActive(token, ipAddress)
        ?.takeIf { organisationId == null || it.organisationId == organisationId }
        ?: return TokenDecision.Rejected(ScimErrors.response(401, "this SCIM token is unknown, revoked or expired"))

      TokenDecision.Accepted(
        SessionToken.Builder()
          .kind(AccessTokenKind.SCIM)
          .tokenId(found.id)
          .tokenName(found.name)
          .expiresAt(found.whenExpires)
          .organisationId(found.organisationId)
          .build()
      )
    } catch (e: PersistenceException) {
      // as for every other token: a database failure is never a 401, which an identity provider takes as a dead token
      log.error("authentication: could not check a SCIM token, answering 503", e)
      TokenDecision.Rejected(ScimErrors.response(503, "authentication is unavailable, please try again shortly",
        retryAfterSeconds = retryAfterSeconds.toLong()))
    }
  }

  private fun session(
    token: String, rules: OperationRules, enforcePasswordReset: Boolean, httpMethod: String, ipAddress: String?,
    organisationId: UUID?, gate: EndpointGate?,
  ): TokenDecision {
    val session = authRepository.get(token)
      ?: return if (mayBeLegacy(token)) {
        // the gate was asked about a session, which this isn't: a legacy token is a personal access token, so an
        // endpoint that turns those away must turn this away too
        gate?.check(AccessTokenKind.PERSONAL, organisationId)?.let { return TokenDecision.Rejected(it) }
        personalAccessToken(token, rules, httpMethod, ipAddress, organisationId, legacy = true)
      } else {
        TokenDecision.Rejected(unauthorized())
      }

    if (enforcePasswordReset && !rules.allowedDuringPasswordReset && session.person.passwordRequiresReset == true) {
      log.warn("Rejecting valid session for {} as their password requires reset", session.person.email)
      return TokenDecision.Rejected(unauthorized())
    }

    return TokenDecision.Accepted(session)
  }

  /**
   * the organisation's on/off switch (cached, read from the database on a miss) and the operator's block list (in
   * memory). Neither charges anything.
   */
  private fun organisationSwitches(organisationId: UUID?): Response? {
    if (!personalAccessTokenApi.isEnabled(organisationId)) {
      return turnedOff()
    }

    if (organisationId != null && blockedOrganisations.contains(organisationId)) {
      return forbidden("personal access tokens are blocked for this organisation, please contact support")
    }

    return null
  }

  private fun personalAccessToken(
    token: String,
    rules: OperationRules,
    httpMethod: String,
    ipAddress: String?,
    organisationId: UUID?,
    legacy: Boolean,
  ): TokenDecision {
    // a mistyped or made up token never reaches the database. A legacy token has no checksum: its length was checked
    if (!legacy && !AccessTokenFormat.isWellFormed(token, AccessTokenKind.PERSONAL)) {
      return TokenDecision.Rejected(unauthorized())
    }

    // nor does any token while they are turned off or blocked, when we know the organisation already: that is what
    // someone stopping a leaked token or a runaway client needs. The block list is in memory and the switch cached
    // (only the switches: the organisation's request limit is charged once the token is known to be one of its own,
    // so made up tokens can't use up a real organisation's limit)
    if (organisationId != null) {
      organisationSwitches(organisationId)?.let { return TokenDecision.Rejected(it) }
    }

    // a token making too many requests is slowed before it costs a lookup. Keyed by the hash, so the map holds no
    // token values
    val wait = perToken.acquire(AccessTokenFormat.hash(token))
    if (wait > 0) {
      return TokenDecision.Rejected(tooManyRequests(wait, "this token has made too many requests"))
    }

    val pat = (if (legacy) authRepository.getLegacyPersonalAccessToken(token, ipAddress)
      else authRepository.getPersonalAccessToken(token, ipAddress))
      ?: return TokenDecision.Rejected(unauthorized())

    // a token belongs to one organisation: on another organisation's endpoint it is as good as unknown
    if (organisationId != null && pat.organisationId != organisationId) {
      return TokenDecision.Rejected(unauthorized())
    }

    if (organisationId == null) {
      organisationSwitches(pat.organisationId)?.let { return TokenDecision.Rejected(it) }
    }

    // a token holding a scope the organisation has since taken away is suspended, not revoked: it works again if
    // the scope is allowed again, and its owner can replace it with a narrower one
    val held = pat.scopes ?: setOf(TokenScopes.READ)
    val disallowed = TokenScopes.disallowed(held, personalAccessTokenApi.allowedScopes(pat.organisationId))
    if (disallowed.isNotEmpty()) {
      return TokenDecision.Rejected(unauthorized(
        "this token has scopes this organisation doesn't allow: ${TokenScopes.ordered(disallowed).joinToString(" ")}"))
    }

    // a token must not get round a forced password reset, not even on the operations that allow it
    if (pat.person.passwordRequiresReset == true) {
      return TokenDecision.Rejected(unauthorized("your password must be reset before this token can be used"))
    }

    if (!pat.ownerInAnyGroup) {
      return TokenDecision.Rejected(forbidden("you are not in any group of this organisation"))
    }

    if (rules.sessionOnly) {
      return TokenDecision.Rejected(forbidden("this operation needs an interactive login, not a token"))
    }

    val isRead = rules.readScope || readMethods.contains(httpMethod.uppercase())
    if (!isRead && TokenScopes.FULL !in held) {
      // full allows anything; otherwise every scope the operation names, and an operation that names none is full only
      val needed = rules.tokenScopes.ifEmpty { setOf(TokenScopes.FULL) }
      val missing = needed - held
      if (missing.isNotEmpty()) {
        val names = TokenScopes.ordered(missing).ifEmpty { missing.sorted() }.joinToString(" and ") { "`$it`" }
        return TokenDecision.Rejected(forbidden("this token can't make this change: it needs the $names scope"))
      }
    }

    // last, so only requests that will run count against the organisation, once each, and a token already slowed
    // by its own limit (above) doesn't use up its organisation's as well
    pat.organisationId?.let { org ->
      val wait = perOrganisation.acquire(org.toString())
      if (wait > 0) {
        return TokenDecision.Rejected(tooManyRequests(wait, "this organisation's tokens have made too many requests"))
      }
    }

    return TokenDecision.Accepted(pat)
  }

  private fun mcpSession(token: String, ipAddress: String?, organisationId: UUID?): TokenDecision {
    if (!AccessTokenFormat.isWellFormed(token, AccessTokenKind.MCP)) {
      return TokenDecision.Rejected(unauthorized())
    }

    val wait = perMcpToken.acquire(AccessTokenFormat.hash(token))
    if (wait > 0) {
      return TokenDecision.Rejected(tooManyRequests(wait, "this connection's token has made too many requests"))
    }

    // the organisation goes with it, so a session of another one is turned away before its use is recorded
    return when (val check = authRepository.checkMcpSession(token, ipAddress, organisationId)) {
      is McpSessionCheck.Unknown -> TokenDecision.Rejected(unauthorized())
      // every refusal is a 401: the client starts a new login, and the person is told why there
      is McpSessionCheck.Refused -> TokenDecision.Rejected(unauthorized(check.message))
      is McpSessionCheck.Active -> {
        val active = check.session
        // a session belongs to one organisation: anywhere else it is as good as unknown
        if (organisationId != null && active.organisationId != organisationId) {
          return TokenDecision.Rejected(unauthorized())
        }

        TokenDecision.Accepted(SessionToken.Builder()
          .person(active.person)
          .sessionToken(token)
          .kind(AccessTokenKind.MCP)
          .scopes(McpScopes.expand(active.scope))
          .tokenId(active.id)
          .tokenName(active.client.clientName)
          .organisationId(active.organisationId)
          .ownerInAnyGroup(true)
          .mcpSession(active)
          .build())
      }
    }
  }
}
