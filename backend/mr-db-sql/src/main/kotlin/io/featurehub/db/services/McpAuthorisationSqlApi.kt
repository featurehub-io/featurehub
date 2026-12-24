package io.featurehub.db.services

import cd.connect.app.config.ConfigKey
import cd.connect.app.config.DeclaredConfigResolver
import io.ebean.annotation.Transactional
import io.featurehub.db.api.McpAuthorisationApi
import io.featurehub.db.api.McpClientInfo
import io.featurehub.db.api.McpCodeGrant
import io.featurehub.db.api.McpCodeRedemption
import io.featurehub.db.api.McpPendingRequest
import io.featurehub.db.api.McpSigningKey
import io.featurehub.db.api.NewMcpPendingRequest
import io.featurehub.db.api.tokens.AccessTokenFormat
import io.featurehub.db.model.DbMcpAuthCode
import io.featurehub.db.model.DbMcpPendingRequest
import io.featurehub.db.model.DbMcpSigningKey
import io.ebean.DuplicateKeyException
import io.featurehub.db.model.DbOrganization
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.query.QDbMcpAuthCode
import io.featurehub.db.model.query.QDbMcpPendingRequest
import io.featurehub.db.model.query.QDbMcpSigningKey
import java.security.SecureRandom
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.Base64
import java.util.UUID

/** See [McpAuthorisationApi]. */
open class McpAuthorisationSqlApi : McpAuthorisationApi {
  /** how long someone has to log in and approve a connection */
  @ConfigKey("mcp.authorize.pending-minutes")
  var pendingMinutes: Long? = 10

  /** how long a client has to exchange its code */
  @ConfigKey("mcp.authorize.code-seconds")
  var codeSeconds: Long? = 120

  var clock: Clock = Clock.systemUTC()

  init {
    DeclaredConfigResolver.resolve(this)
  }

  companion object {
    /** in place of a session id: the code was used again before its first exchange recorded the session it got */
    val REUSED_MARK: UUID = UUID(0L, 0L)

    /** the id of the first signing key: shown in every MAC it makes, so it is no secret */
    const val FIRST_KEY_ID = "first"

    private val random = SecureRandom()

    /**
     * What someone signed in for before now can't be approved any more: whoever signed in may not have been them (their
     * password was reset), or may no longer be allowed to. Called before their unused codes are deleted, so an approval
     * at the same moment is either refused, or has made its code by then.
     */
    fun finishSignedInAs(personId: UUID, now: Instant): Int =
      QDbMcpPendingRequest().personId.eq(personId).whenCompleted.isNull.asUpdate()
        .set("whenCompleted", now).setNull("consentTokenHash").update()

    fun randomSecret(bytes: Int = 32): String {
      val b = ByteArray(bytes)
      random.nextBytes(b)
      return Base64.getUrlEncoder().withoutPadding().encodeToString(b)
    }
  }

  private fun live(now: Instant): QDbMcpPendingRequest =
    QDbMcpPendingRequest().whenCompleted.isNull.whenExpires.gt(now)

  private fun client(p: DbMcpPendingRequest) =
    McpClientInfo(p.clientId, p.clientName, p.clientIdentifier, p.redirectHost, p.isRedirectVerified)

  private fun pendingOf(p: DbMcpPendingRequest) = McpPendingRequest(
    p.id, p.organization.id, client(p), p.redirectUri, p.codeChallenge, p.scopes, p.state, p.resource, p.personId,
    p.loginProvider, p.whenAuthenticated, p.whenExpires,
  )

  override fun createPending(request: NewMcpPendingRequest): McpPendingRequest {
    val now = clock.instant()
    val db = DbMcpPendingRequest().apply {
      id = request.id
      organization = DbOrganization().apply { id = request.organisationId }
      clientId = request.client.clientId
      clientName = request.client.clientName.take(200)
      clientIdentifier = request.client.clientIdentifier
      redirectHost = request.client.redirectHost.take(255)
      isRedirectVerified = request.client.redirectVerified
      redirectUri = request.redirectUri
      codeChallenge = request.codeChallenge
      scopes = request.scope
      state = request.state
      resource = request.resource
      whenExpires = request.whenExpires ?: now.plus(Duration.ofMinutes(pendingMinutes ?: 10))
    }
    // an insert: a request kept before (even one finished since) is a duplicate key, never replaced
    db.insert()
    return pendingOf(db)
  }

  override fun pending(id: UUID): McpPendingRequest? = live(clock.instant()).id.eq(id).findOne()?.let { pendingOf(it) }

  @Transactional
  override fun loginStarted(id: UUID, oauthNonce: String?, samlRequestId: String?): Boolean {
    val now = clock.instant()
    val pending = live(now).id.eq(id).forUpdate().findOne() ?: return false
    if (pending.loginNonce != null || pending.samlRequestId != null) rememberReplaced(pending, now)

    return live(now).id.eq(id).asUpdate()
      .set("loginNonce", oauthNonce)
      .set("samlRequestId", samlRequestId)
      .update() == 1
  }

  /**
   * The login [pending] waited on is being replaced, but may still come back. It is kept on a copy of the request that
   * has already finished, so [waitedOnLogin] knows it and nothing can be done with it. It goes when the request does.
   */
  private fun rememberReplaced(pending: DbMcpPendingRequest, now: Instant) {
    DbMcpPendingRequest().apply {
      id = UUID.randomUUID()
      organization = pending.organization
      clientId = pending.clientId
      clientName = pending.clientName
      clientIdentifier = pending.clientIdentifier
      redirectHost = pending.redirectHost
      isRedirectVerified = pending.isRedirectVerified
      redirectUri = pending.redirectUri
      codeChallenge = pending.codeChallenge
      scopes = pending.scopes
      loginNonce = pending.loginNonce
      samlRequestId = pending.samlRequestId
      whenExpires = pending.whenExpires
      whenCompleted = now
    }.insert()
  }

  override fun pendingForLogin(oauthNonce: String?, samlRequestId: String?): McpPendingRequest? {
    if (oauthNonce == null && samlRequestId == null) return null
    val query = live(clock.instant())
    if (oauthNonce != null) query.loginNonce.eq(oauthNonce) else query.samlRequestId.eq(samlRequestId)
    return query.findOne()?.let { pendingOf(it) }
  }

  override fun waitedOnLogin(oauthNonce: String?, samlRequestId: String?): Boolean {
    if (oauthNonce == null && samlRequestId == null) return false
    val query = QDbMcpPendingRequest()
    if (oauthNonce != null) query.loginNonce.eq(oauthNonce) else query.samlRequestId.eq(samlRequestId)
    return query.exists()
  }

  override fun authenticated(id: UUID, personId: UUID, loginProvider: String, whenAuthenticated: Instant): Boolean =
    // the login is used up: it can't be used to authenticate this request again. Only the first person counts: two
    // sign-ins for it in one browser can finish together, and a consent page shown to one mustn't approve for the other
    live(clock.instant()).id.eq(id).personId.isNull.asUpdate()
      .setNull("loginNonce")
      .setNull("samlRequestId")
      .setNull("consentTokenHash")
      .set("personId", personId)
      .set("loginProvider", loginProvider.take(100))
      .set("whenAuthenticated", whenAuthenticated)
      .update() == 1

  override fun newConsentToken(id: UUID): String? {
    val consentToken = randomSecret()
    val updated = live(clock.instant()).id.eq(id).personId.isNotNull.asUpdate()
      .set("consentTokenHash", AccessTokenFormat.hash(consentToken))
      .update()
    return if (updated == 1) consentToken else null
  }

  override fun approve(id: UUID, personId: UUID, consentToken: String, scope: String): String? {
    val now = clock.instant()
    val pending = live(now).id.eq(id).personId.eq(personId)
      .consentTokenHash.eq(AccessTokenFormat.hash(consentToken)).findOne() ?: return null

    val code = randomSecret()
    return if (issue(pending, code, scope, now)) code else null
  }

  /** finishing the request and issuing its code happen together, once */
  @Transactional
  protected open fun issue(pending: DbMcpPendingRequest, code: String, scope: String, now: Instant): Boolean {
    val provider = pending.loginProvider ?: return false
    val authenticatedAt = pending.whenAuthenticated ?: return false
    val finished = QDbMcpPendingRequest().id.eq(pending.id).whenCompleted.isNull.asUpdate()
      .set("whenCompleted", now).setNull("consentTokenHash").update()
    if (finished != 1) return false

    DbMcpAuthCode().apply {
      codeHash = AccessTokenFormat.hash(code)
      person = DbPerson().apply { id = pending.personId }
      organization = pending.organization
      clientId = pending.clientId
      clientName = pending.clientName
      clientIdentifier = pending.clientIdentifier
      redirectHost = pending.redirectHost
      isRedirectVerified = pending.isRedirectVerified
      redirectUri = pending.redirectUri
      codeChallenge = pending.codeChallenge
      resource = pending.resource
      scopes = scope
      loginProvider = provider
      whenAuthenticated = authenticatedAt
      whenExpires = now.plus(Duration.ofSeconds(codeSeconds ?: 120))
    }.save()
    return true
  }

  override fun finish(id: UUID) {
    QDbMcpPendingRequest().id.eq(id).whenCompleted.isNull.asUpdate()
      .set("whenCompleted", clock.instant()).setNull("consentTokenHash").update()
  }

  override fun redeem(code: String): McpCodeRedemption {
    val now = clock.instant()
    val hash = AccessTokenFormat.hash(code)
    val found = QDbMcpAuthCode().codeHash.eq(hash).findOne() ?: return McpCodeRedemption.Unknown

    if (found.whenRedeemed != null) return reused(hash, found.person.id)
    if (!found.whenExpires.isAfter(now)) return McpCodeRedemption.Unknown

    // only one of two concurrent exchanges gets it
    val won = QDbMcpAuthCode().codeHash.eq(hash).whenRedeemed.isNull.asUpdate().set("whenRedeemed", now).update() == 1
    if (!won) return reused(hash, found.person.id)

    return McpCodeRedemption.Redeemed(grant(found))
  }

  override fun peek(code: String): McpCodeGrant? =
    QDbMcpAuthCode().codeHash.eq(AccessTokenFormat.hash(code)).whenRedeemed.isNull.whenExpires.gt(clock.instant())
      .findOne()?.let { grant(it) }

  private fun grant(found: DbMcpAuthCode) = McpCodeGrant(
    found.person.id, found.organization.id,
    McpClientInfo(found.clientId, found.clientName, found.clientIdentifier, found.redirectHost,
      found.isRedirectVerified),
    found.redirectUri, found.codeChallenge, found.resource, found.scopes, found.loginProvider,
    found.whenAuthenticated,
  )

  /**
   * A code used again: the session its first use got, to be ended. If the first exchange hasn't recorded one yet, the
   * code is marked with [REUSED_MARK] instead, so that exchange ends the session it makes (codeGotSession).
   */
  private fun reused(hash: String, personId: UUID): McpCodeRedemption.Reused {
    val marked = QDbMcpAuthCode().codeHash.eq(hash).sessionId.isNull.asUpdate().set("sessionId", REUSED_MARK)
      .update() == 1
    if (marked) return McpCodeRedemption.Reused(null, personId)

    val sessionId = QDbMcpAuthCode().select(QDbMcpAuthCode.Alias.sessionId).codeHash.eq(hash)
      .findSingleAttribute<UUID>()
    return McpCodeRedemption.Reused(sessionId?.takeIf { it != REUSED_MARK }, personId)
  }

  override fun codeGotSession(code: String, sessionId: UUID): Boolean =
    QDbMcpAuthCode().codeHash.eq(AccessTokenFormat.hash(code)).sessionId.isNull.asUpdate().set("sessionId", sessionId)
      .update() == 1

  private fun keys(): List<McpSigningKey> = QDbMcpSigningKey().orderBy().whenCreated.desc().findList()
    .map { McpSigningKey(it.keyId, Base64.getUrlDecoder().decode(it.secret)) }

  override fun signingKeys(): List<McpSigningKey> = keys().ifEmpty { createFirstKey() }

  /**
   * Make the first key, when none was found. It always has the same id, so when servers race to make it only one
   * insert succeeds and every server signs with that one: with a key each, a server that had already read only its own
   * would refuse what the other signed until it next reloaded its keys.
   */
  fun createFirstKey(): List<McpSigningKey> {
    try {
      DbMcpSigningKey().apply {
        keyId = FIRST_KEY_ID
        secret = randomSecret(48)
      }.insert()
    } catch (e: DuplicateKeyException) {
      // another server made it first
    }
    return keys()
  }
}
