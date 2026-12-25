package io.featurehub.db.api

import java.time.Instant
import java.util.UUID

/** an AI assistant's request to connect, waiting while the person logs in and approves it */
data class NewMcpPendingRequest @JvmOverloads constructor(
  val organisationId: UUID,
  val client: McpClientInfo,
  val redirectUri: String,
  val codeChallenge: String,
  /** what the client asked for: [McpScopes.READ] or [McpScopes.FULL] */
  val scope: String,
  val state: String?,
  val resource: String?,
  /** decided before it is kept, when the request was handed out signed first and is kept once someone signs in */
  val id: UUID = UUID.randomUUID(),
  /** null for the store's own lifetime from now */
  val whenExpires: Instant? = null,
)

data class McpPendingRequest(
  val id: UUID,
  val organisationId: UUID,
  val client: McpClientInfo,
  val redirectUri: String,
  val codeChallenge: String,
  val scope: String,
  val state: String?,
  val resource: String?,
  /** who logged in for it, once someone has */
  val personId: UUID?,
  val loginProvider: String?,
  val whenAuthenticated: Instant?,
  val whenExpires: Instant,
)

/** what an authorisation code was issued for */
data class McpCodeGrant(
  val personId: UUID,
  val organisationId: UUID,
  val client: McpClientInfo,
  val redirectUri: String,
  val codeChallenge: String,
  val resource: String?,
  val scope: String,
  val loginProvider: String,
  val whenAuthenticated: Instant,
)

sealed class McpCodeRedemption {
  /** the code is now used up */
  class Redeemed(val grant: McpCodeGrant) : McpCodeRedemption()

  /** no such code, or it expired */
  object Unknown : McpCodeRedemption()

  /** it was used before: whatever session it got should end, as the code may have been stolen */
  class Reused(val sessionId: UUID?, val personId: UUID) : McpCodeRedemption()
}

/** a key for signing what this server hands out and checks later (registered client ids, browser cookies) */
data class McpSigningKey(val keyId: String, val secret: ByteArray)

/**
 * The authorisation server's own state, kept in the database so any server can carry on any step: pending requests,
 * authorisation codes and signing keys. Codes and consent tokens are random, handed out once, and kept only as
 * hashes.
 */
interface McpAuthorisationApi {
  /** @throws jakarta.persistence.PersistenceException (a duplicate key) when a request with its id was kept before */
  fun createPending(request: NewMcpPendingRequest): McpPendingRequest

  /** a request still waiting (not expired, not finished) */
  fun pending(id: UUID): McpPendingRequest?

  /**
   * A login has started for this request: an OAuth2 state nonce or a SAML AuthnRequest ID. A request waits on one login
   * at a time; starting another replaces it.
   * @return false, changing nothing, when the request isn't live, someone has signed in for it, or it has had
   * too many logins started for it
   */
  fun loginStarted(id: UUID, oauthNonce: String?, samlRequestId: String?): Boolean

  /** the request still waiting on this login */
  fun pendingForLogin(oauthNonce: String?, samlRequestId: String?): McpPendingRequest?

  /**
   * Whether a request waited on this login, even one that has expired or finished since, or that another login has
   * replaced this one for, so a login started to connect an assistant is never taken for an ordinary one. It still
   * counts once used.
   */
  fun waitedOnLogin(oauthNonce: String?, samlRequestId: String?): Boolean = false

  /** someone has logged in for this request: it no longer waits on a login. False if someone already had, or it isn't live */
  fun authenticated(id: UUID, personId: UUID, loginProvider: String, whenAuthenticated: Instant): Boolean

  /**
   * A new token for the consent page of a request someone has logged in for, which must come back with their answer.
   * It is handed out once; a new one replaces it (the page shown again).
   */
  fun newConsentToken(id: UUID): String?

  /**
   * They approved: finish the request and issue a code, once. Null when the consent token isn't this request's, the
   * request has expired or finished, or isn't for this person.
   */
  fun approve(id: UUID, personId: UUID, consentToken: String, scope: String): String?

  /**
   * They declined, or may not connect any more: finish the request, once. False, changing nothing, when the consent
   * token isn't this request's, the request has expired or finished, or isn't for this person (or this store can't
   * decline).
   */
  fun decline(id: UUID, personId: UUID, consentToken: String): Boolean = false

  /** it can't go on, whatever anyone answers: finish it */
  fun finish(id: UUID)

  /** use a code up */
  fun redeem(code: String): McpCodeRedemption

  /**
   * What a code that is still good grants, without using it up: so a request with the wrong client, redirect or
   * verifier is refused before it spends the code. Null when it isn't good (or this store can't tell, when the checks
   * are made after [redeem] instead).
   */
  fun peek(code: String): McpCodeGrant? = null

  /**
   * The session a code got, so reusing the code can end it.
   * @return false if, while this exchange was in progress, the code was used again or its person's password was reset:
   * the session it got must be ended
   */
  fun codeGotSession(code: String, sessionId: UUID): Boolean

  /** the newest key first; one is created when there is none */
  fun signingKeys(): List<McpSigningKey>
}
