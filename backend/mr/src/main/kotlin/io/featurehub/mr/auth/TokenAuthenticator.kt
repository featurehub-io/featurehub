package io.featurehub.mr.auth

import io.featurehub.db.api.PersonalAccessTokenApi
import io.featurehub.db.api.tokens.AccessTokenFormat
import io.featurehub.db.api.tokens.AccessTokenKind
import io.featurehub.mr.api.AllowedDuringPasswordReset
import io.featurehub.mr.api.ReadScope
import io.featurehub.mr.api.SessionOnly
import io.featurehub.mr.model.PersonalAccessTokenScope
import jakarta.inject.Inject
import jakarta.ws.rs.core.MediaType
import jakarta.ws.rs.core.Response
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.lang.reflect.Method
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
 * The one place that decides whether a bearer token may call an operation, so every request listener that
 * authenticates the admin API applies the same rules. A listener finds the operation and its own context (such as an
 * organisation in the path), then asks this.
 *
 * - A token without one of our prefixes is an interactive session, checked as it always was.
 * - A personal access token (`fhp_`) must be well formed, active, turned on for its organisation, and its owner must
 *   not have to reset their password and must be in a group of the organisation. Then its scope must allow the
 *   operation: never one marked [SessionOnly], and with `read` scope only a GET or one marked [ReadScope].
 * - Any other kind of token is refused here: those belong to other endpoints.
 *
 * A token that is bad or unknown gets 401. A good token that may not do this gets 403, so a tool can tell the two
 * apart.
 */
class TokenAuthenticator @Inject constructor(
  private val authRepository: AuthenticationRepository,
  private val personalAccessTokenApi: PersonalAccessTokenApi,
) {
  private class OperationRules(op: Method) {
    val allowedDuringPasswordReset = op.isAnnotationPresent(AllowedDuringPasswordReset::class.java)
    val sessionOnly = op.isAnnotationPresent(SessionOnly::class.java)
    val readScope = op.isAnnotationPresent(ReadScope::class.java)
  }

  private val rules = ConcurrentHashMap<Method, OperationRules>()

  companion object {
    private val log: Logger = LoggerFactory.getLogger(TokenAuthenticator::class.java)
    private val readMethods = setOf("GET", "HEAD")

    fun unauthorized(message: String = "Please login."): Response =
      Response.status(Response.Status.UNAUTHORIZED).type(MediaType.TEXT_PLAIN_TYPE).entity(message).build()

    fun forbidden(message: String): Response =
      Response.status(Response.Status.FORBIDDEN).type(MediaType.TEXT_PLAIN_TYPE).entity(message).build()
  }

  /**
   * @param bearerToken the token from the Authorization header, without "Bearer "
   * @param operation the resource method the request matched
   * @param httpMethod the request's HTTP method
   * @param ipAddress where the request came from, if known, recorded as a token's last use
   * @param enforcePasswordReset whether someone who must reset their password is held to the operations that allow it
   */
  fun authenticate(
    bearerToken: String?,
    operation: Method,
    httpMethod: String,
    ipAddress: String?,
    enforcePasswordReset: Boolean = true,
  ): TokenDecision {
    if (bearerToken.isNullOrBlank()) {
      return TokenDecision.Rejected(unauthorized())
    }

    val rules = rules.computeIfAbsent(operation) { OperationRules(it) }

    return when (AccessTokenKind.of(bearerToken)) {
      null -> session(bearerToken, rules, enforcePasswordReset)
      AccessTokenKind.PERSONAL -> personalAccessToken(bearerToken, rules, httpMethod, ipAddress)
      else -> TokenDecision.Rejected(unauthorized())
    }
  }

  private fun session(token: String, rules: OperationRules, enforcePasswordReset: Boolean): TokenDecision {
    val session = authRepository.get(token) ?: return TokenDecision.Rejected(unauthorized())

    if (enforcePasswordReset && !rules.allowedDuringPasswordReset && session.person.passwordRequiresReset == true) {
      log.warn("Rejecting valid session for {} as their password requires reset", session.person.email)
      return TokenDecision.Rejected(unauthorized())
    }

    return TokenDecision.Accepted(session)
  }

  private fun personalAccessToken(
    token: String,
    rules: OperationRules,
    httpMethod: String,
    ipAddress: String?
  ): TokenDecision {
    // a mistyped or made up token never reaches the database
    if (!AccessTokenFormat.isWellFormed(token, AccessTokenKind.PERSONAL)) {
      return TokenDecision.Rejected(unauthorized())
    }

    val pat = authRepository.getPersonalAccessToken(token, ipAddress)
      ?: return TokenDecision.Rejected(unauthorized())

    if (!personalAccessTokenApi.isEnabled(pat.organisationId)) {
      return TokenDecision.Rejected(unauthorized("personal access tokens are turned off for this organisation"))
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
    if (!isRead && pat.scope != PersonalAccessTokenScope.FULL) {
      return TokenDecision.Rejected(forbidden("token scope `read` does not permit this operation"))
    }

    return TokenDecision.Accepted(pat)
  }
}
