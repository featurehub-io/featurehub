package io.featurehub.db.services

import cd.connect.app.config.ConfigKey
import cd.connect.app.config.DeclaredConfigResolver
import io.ebean.PersistenceContextScope
import io.ebean.annotation.Transactional
import io.featurehub.db.api.ActiveMcpSession
import io.featurehub.db.api.IssuedMcpTokens
import io.featurehub.db.api.McpAccessGroup
import io.featurehub.db.api.McpAccessGroupDetail
import io.featurehub.db.api.McpAccessMode
import io.featurehub.db.api.McpClientInfo
import io.featurehub.db.api.McpEndReason
import io.featurehub.db.api.McpPolicy
import io.featurehub.db.api.McpRefreshResult
import io.featurehub.db.api.McpScopes
import io.featurehub.db.api.McpSessionApi
import io.featurehub.db.api.McpSessionCheck
import io.featurehub.db.api.McpSessionSummary
import io.featurehub.db.api.NewMcpSession
import io.featurehub.db.api.tokens.AccessTokenFormat
import io.featurehub.db.api.tokens.AccessTokenKind
import io.featurehub.db.model.DbGroup
import io.featurehub.db.model.DbMcpAccessGroup
import io.featurehub.db.model.DbMcpRetiredRefresh
import io.featurehub.db.model.DbMcpSession
import io.featurehub.db.model.DbOrganization
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.query.QDbGroup
import io.featurehub.db.model.query.QDbGroupMember
import io.featurehub.db.model.query.QDbMcpAccessGroup
import io.featurehub.db.model.query.QDbMcpAuthCode
import io.featurehub.db.model.query.QDbMcpPendingRequest
import io.featurehub.db.model.query.QDbMcpRetiredRefresh
import io.featurehub.db.model.query.QDbOrganization
import io.featurehub.db.model.query.QDbMcpSession
import io.featurehub.db.model.query.QDbPerson
import io.featurehub.db.model.query.QDbSystemConfig
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.PersonId
import io.featurehub.mr.model.PersonType
import io.featurehub.systemcfg.McpConfig
import jakarta.inject.Inject
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * MCP sessions, kept in the database so every server can check every call. See [McpSessionApi].
 *
 * Every check reads the organisation's settings from a short cache (forgotten on this server when they change, and
 * at most [policyCacheSeconds] old on any other), and the person's groups from the database, so taking someone out
 * of a group stops their assistant on its next call.
 */
open class McpSessionSqlApi @Inject constructor(
  private val conversions: Conversions,
) : McpSessionApi {
  /** how long an organisation's MCP settings are cached on each server */
  @ConfigKey("mcp.policy-cache-seconds")
  var policyCacheSeconds: Long? = 30

  /** how often (at most) a session's last use is written */
  @ConfigKey("mcp.last-used-update-seconds")
  var lastUsedUpdateSeconds: Long? = 60

  var clock: Clock = Clock.systemUTC()

  private data class PolicyAt(val policy: McpPolicy, val until: Instant)

  private val policyCache = ConcurrentHashMap<UUID, PolicyAt>()
  private val policyGeneration = AtomicLong()

  init {
    DeclaredConfigResolver.resolve(this)
  }

  companion object {
    private val log: Logger = LoggerFactory.getLogger(McpSessionSqlApi::class.java)

    /** an access token still works this long after a refresh replaced it, for calls already on their way */
    val previousAccessGrace: Duration = Duration.ofSeconds(60)

    /**
     * a refresh token presented again within this long after it was used lost a race with its own client. After
     * that, someone else has it.
     */
    val refreshReuseGrace: Duration = Duration.ofSeconds(10)

    /** the most rows one clean-up statement deletes, as ids go in an IN list, which Oracle limits to 1000 */
    const val MAX_DELETE_BATCH = 1000
  }

  override fun organisationHere(): UUID = conversions.organizationId()

  override fun policy(organisationId: UUID): McpPolicy {
    val now = clock.instant()
    policyCache[organisationId]?.let { if (it.until.isAfter(now)) return it.policy }

    val generation = policyGeneration.get()
    val stored = QDbSystemConfig()
      .id.orgId.eq(organisationId)
      .id.key.startsWith(McpConfig.prefix)
      .findList()
      .associate { it.id.key to it.value }
    val policy = McpConfig.policyFrom(stored)

    val fresh = PolicyAt(policy, now.plusSeconds(policyCacheSeconds ?: 30))
    policyCache[organisationId] = fresh
    if (policyGeneration.get() != generation) {
      // forgotten while it was being read: what was read may be from before the change
      policyCache.remove(organisationId, fresh)
    }
    return policy
  }

  override fun forgetPolicy() {
    policyGeneration.incrementAndGet()
    policyCache.clear()
  }

  override fun scopeCeiling(personId: UUID, organisationId: UUID, policy: McpPolicy): String? {
    // someone in no group can see and do nothing in FeatureHub, so their assistant can't either
    val inAnyGroup = QDbGroupMember()
      .person.id.eq(personId)
      .group.owningOrganization.id.eq(organisationId)
      .group.whenArchived.isNull
      .exists()
    if (!inAnyGroup) return null

    return when (policy.access) {
      McpAccessMode.NONE -> null
      McpAccessMode.EVERYONE -> McpScopes.FULL
      McpAccessMode.GROUPS -> {
        val memberOf = QDbGroupMember()
          .select(QDbGroupMember.Alias.group.id)
          .person.id.eq(personId)
          .group.whenArchived.isNull
          .group.owningOrganization.id.eq(organisationId)
          .findList()
          .map { it.group.id }
        if (memberOf.isEmpty()) return null

        QDbMcpAccessGroup()
          .organization.id.eq(organisationId)
          .group.id.`in`(memberOf)
          .findList()
          .map { McpScopes.parse(it.maxScope) }
          .reduceOrNull { a, b -> McpScopes.max(a, b) }
      }
    }
  }

  /** today's limit on the session: the shorter of what it was given and what the organisation allows now */
  private fun hardExpiry(session: DbMcpSession, policy: McpPolicy): Instant {
    val byPolicy = session.whenCreated.plus(policy.maxSessionTtl)
    return if (byPolicy.isBefore(session.hardExpiresAt)) byPolicy else session.hardExpiresAt
  }

  private fun person(person: DbPerson): Person =
    Person()
      .id(PersonId().id(person.id))
      .email(person.email)
      .name(person.name)
      .personType(person.personType)
      .passwordRequiresReset(person.isPasswordRequiresReset)

  private fun client(session: DbMcpSession): McpClientInfo =
    McpClientInfo(session.clientId, session.clientName, session.clientIdentifier, session.redirectHost,
      session.isRedirectVerified)

  /**
   * Whether the session may be used now, by its person, under today's settings: null when it may, with the scope it
   * may use, else why not.
   */
  private sealed class Allowed {
    class Yes(val scope: String) : Allowed()
    class No(val reason: McpEndReason, val message: String) : Allowed()
  }

  private fun allowed(session: DbMcpSession, policy: McpPolicy, now: Instant): Allowed {
    if (session.whenRevoked != null) {
      // why it ended: a lower maximum session length, the person being disabled, a refresh token used again
      val reason = endReason(session.revokeReason)
      return Allowed.No(reason, endedMessage(reason))
    }

    if (!hardExpiry(session, policy).isAfter(now)) {
      return Allowed.No(McpEndReason.EXPIRED, "this connection has expired, please connect again")
    }

    val owner = session.person
    if (owner.whenArchived != null || owner.personType != PersonType.PERSON) {
      return Allowed.No(McpEndReason.USER_DISABLED, "this person can no longer use FeatureHub")
    }

    if (owner.isPasswordRequiresReset) {
      return Allowed.No(McpEndReason.USER_DISABLED, "your password must be reset before an assistant can connect")
    }

    if (!policy.allowsClient(client(session))) {
      return Allowed.No(McpEndReason.POLICY_DENIED, "this organisation no longer allows this assistant")
    }

    val ceiling = scopeCeiling(owner.id, session.organization.id, policy)
      ?: return Allowed.No(McpEndReason.POLICY_DENIED,
        "your organisation hasn't enabled AI assistant access for you")

    return Allowed.Yes(McpScopes.min(McpScopes.parse(session.scopes), ceiling))
  }

  // read afresh every time, never from the transaction's persistence context: a person archived or told to reset
  // their password a moment ago must be seen as such
  private fun sessionQuery(): QDbMcpSession =
    QDbMcpSession()
      .setPersistenceContextScope(PersistenceContextScope.QUERY)
      .person.fetch(
        QDbPerson.Alias.id,
        QDbPerson.Alias.email,
        QDbPerson.Alias.name,
        QDbPerson.Alias.personType,
        QDbPerson.Alias.passwordRequiresReset,
        QDbPerson.Alias.whenArchived,
      )

  override fun create(session: NewMcpSession): IssuedMcpTokens {
    val policy = policy(session.organisationId)
    if (!policy.allowsClient(session.client)) {
      throw McpSessionApi.NoAccessException("your organisation doesn't allow this assistant")
    }

    val ceiling = scopeCeiling(session.personId, session.organisationId, policy)
      ?: throw McpSessionApi.NoAccessException("your organisation hasn't enabled AI assistant access for you")

    val scope = McpScopes.min(McpScopes.parse(session.scope), ceiling)
    val accessToken = AccessTokenFormat.generate(AccessTokenKind.MCP)
    val refreshToken = AccessTokenFormat.generate(AccessTokenKind.MCP_REFRESH)

    val db = insertLocked(session.personId, session.organisationId) { person, orgEpoch, now, maxSessionTtl ->
      sessionOf(session, person, orgEpoch, now, scope, accessToken, refreshToken, policy, maxSessionTtl)
    }

    log.info("mcp: {} connected {} ({}), scope {}", session.personId, db.clientName,
      db.clientIdentifier ?: "unverified", scope)

    return IssuedMcpTokens(db.id, accessToken, refreshToken, db.accessExpiresAt, scope)
  }

  /**
   * Rotates the session's tokens with [rotation], and remembers the refresh token it replaces as [retired], together:
   * a rotation committed without its retired token would leave the client without the new pair and the old token
   * unrecognised once it is no longer the previous one.
   *
   * @return false if another refresh, or a revocation, got there first
   */
  @Transactional
  protected open fun rotate(rotation: io.ebean.UpdateQuery<DbMcpSession>, retired: DbMcpRetiredRefresh): Boolean {
    if (rotation.update() != 1) return false
    // every refresh token the session has used is remembered, so any of them used again ends it (replayedRefresh)
    retired.insert()
    return true
  }

  /**
   * Inserts the session made by [make] with the organisation's row locked, then the person's (the order a token's
   * create, and SCIM's directory group changes, take them in). A password reset or archive holds the person's lock while it ends their sessions, so a
   * session made from a login before the reset either is ended by it or is refused here. The epochs are read under the
   * same locks, so a revocation by epoch either sees this session or this session has the new epoch. So is the maximum
   * session length, from what is stored rather than the policy cache: a lower one either was applied before this
   * session was made, or is applied to it afterwards ([applyMaxSessionTtl] takes the organisation's lock as well).
   */
  @Transactional
  protected open fun insertLocked(
    personId: UUID, organisationId: UUID, make: (DbPerson, Long, Instant, Duration) -> DbMcpSession
  ): DbMcpSession {
    val orgEpoch = QDbOrganization().select(QDbOrganization.Alias.revocationEpoch).id.eq(organisationId).forUpdate()
      .findSingleAttribute<Long>() ?: 0L
    val person = QDbPerson().id.eq(personId).whenArchived.isNull.personType.eq(PersonType.PERSON).forUpdate().findOne()
      ?: throw McpSessionApi.NoAccessException("this person can no longer use FeatureHub")
    if (person.isPasswordRequiresReset) {
      throw McpSessionApi.NoAccessException("this person must choose a new password before connecting an AI assistant")
    }

    // the time once both locks are held, as waiting for either may have taken a while
    val session = make(person, orgEpoch, clock.instant(), storedMaxSessionTtl(organisationId))
    session.insert()
    return session
  }

  /** the organisation's maximum session length as stored now, not as cached */
  private fun storedMaxSessionTtl(organisationId: UUID): Duration =
    McpConfig.policyFrom(
      QDbSystemConfig().id.orgId.eq(organisationId).id.key.eq(McpConfig.cfg_max_session_ttl).findList()
        .associate { it.id.key to it.value }
    ).maxSessionTtl

  private fun sessionOf(
    session: NewMcpSession, person: DbPerson, orgEpoch: Long, now: Instant, scope: String,
    accessToken: String, refreshToken: String, policy: McpPolicy, maxSessionTtl: Duration
  ): DbMcpSession {
    val hardExpiry = now.plus(maxSessionTtl)
    val accessExpiry = earliest(now.plus(policy.accessTokenTtl), hardExpiry)

    return DbMcpSession().apply {
      id = UUID.randomUUID()
      this.person = person
      organization = DbOrganization().apply { id = session.organisationId }
      clientId = session.client.clientId.take(2000)
      clientName = session.client.clientName.take(200)
      clientIdentifier = session.client.clientIdentifier?.take(2000)
      redirectHost = session.client.redirectHost.take(255)
      isRedirectVerified = session.client.redirectVerified
      scopes = scope
      loginProvider = session.loginProvider.take(100)
      whenAuthenticated = session.whenAuthenticated
      accessTokenHash = AccessTokenFormat.hash(accessToken)
      accessExpiresAt = accessExpiry
      refreshTokenHash = AccessTokenFormat.hash(refreshToken)
      hardExpiresAt = hardExpiry
      whenCreated = now
      this.orgEpoch = orgEpoch
      memberEpoch = person.revocationEpoch
    }
  }

  private fun earliest(a: Instant, b: Instant) = if (a.isBefore(b)) a else b

  private fun endReason(reason: String?): McpEndReason =
    reason?.let { r -> McpEndReason.entries.firstOrNull { it.name == r } } ?: McpEndReason.REVOKED

  private fun endedMessage(reason: McpEndReason): String = when (reason) {
    McpEndReason.EXPIRED -> "this connection has expired, please connect again"
    McpEndReason.USER_DISABLED -> "this person can no longer use FeatureHub"
    else -> "this connection has been revoked"
  }

  override fun check(accessToken: String, ipAddress: String?): McpSessionCheck = check(accessToken, ipAddress, null)

  override fun check(accessToken: String, ipAddress: String?, organisationId: UUID?): McpSessionCheck {
    if (!AccessTokenFormat.isWellFormed(accessToken, AccessTokenKind.MCP)) return McpSessionCheck.Unknown

    val now = clock.instant()
    val hash = AccessTokenFormat.hash(accessToken)

    val session = sessionQuery()
      .or()
        .and().accessTokenHash.eq(hash).accessExpiresAt.gt(now).endAnd()
        .and().previousAccessHash.eq(hash).previousAccessUntil.gt(now).endAnd()
      .endOr()
      .findOne() ?: return McpSessionCheck.Unknown

    if (organisationId != null && session.organization.id != organisationId) return McpSessionCheck.Unknown

    val policy = policy(session.organization.id)

    return when (val allowed = allowed(session, policy, now)) {
      is Allowed.No -> McpSessionCheck.Refused(allowed.reason, allowed.message)
      is Allowed.Yes -> {
        recordUse(session, ipAddress, now)
        McpSessionCheck.Active(ActiveMcpSession(
          id = session.id,
          person = person(session.person),
          organisationId = session.organization.id,
          grantedScope = McpScopes.parse(session.scopes),
          scope = allowed.scope,
          client = client(session),
          policy = policy,
        ))
      }
    }
  }

  private fun recordUse(session: DbMcpSession, ipAddress: String?, now: Instant) {
    val interval = Duration.ofSeconds(lastUsedUpdateSeconds ?: 60)
    val lastUsed = session.whenLastUsed
    if (lastUsed != null && !lastUsed.isBefore(now.minus(interval))) return

    QDbMcpSession()
      .id.eq(session.id)
      .or()
        .whenLastUsed.isNull
        .whenLastUsed.lt(now.minus(interval))
      .endOr()
      .asUpdate()
      .set("whenLastUsed", now)
      .set("lastUsedIp", ipAddress?.take(45))
      .update()
  }

  override fun refreshClient(refreshToken: String): String? {
    if (!AccessTokenFormat.isWellFormed(refreshToken, AccessTokenKind.MCP_REFRESH)) return null
    val hash = AccessTokenFormat.hash(refreshToken)
    return QDbMcpSession().select(QDbMcpSession.Alias.clientId)
      .or().refreshTokenHash.eq(hash).previousRefreshHash.eq(hash).endOr()
      .findList().singleOrNull()?.clientId
  }

  override fun refresh(refreshToken: String): McpRefreshResult {
    if (!AccessTokenFormat.isWellFormed(refreshToken, AccessTokenKind.MCP_REFRESH)) {
      return McpRefreshResult.Ended(null)
    }

    val now = clock.instant()
    val hash = AccessTokenFormat.hash(refreshToken)

    val session = sessionQuery().refreshTokenHash.eq(hash).findOne()
      ?: return replayedRefresh(hash, now)

    val policy = policy(session.organization.id)
    val scope = when (val allowed = allowed(session, policy, now)) {
      is Allowed.No -> return McpRefreshResult.Ended(allowed.reason)
      is Allowed.Yes -> allowed.scope
    }

    val accessToken = AccessTokenFormat.generate(AccessTokenKind.MCP)
    val newRefresh = AccessTokenFormat.generate(AccessTokenKind.MCP_REFRESH)
    val accessExpiry = earliest(now.plus(policy.accessTokenTtl), hardExpiry(session, policy))

    // only one refresh of this token can win: the update is conditional on it and the rotation it read
    val rotation = QDbMcpSession()
      .id.eq(session.id)
      .refreshTokenHash.eq(hash)
      .rotation.eq(session.rotation)
      .whenRevoked.isNull
      .asUpdate()
      .set("accessTokenHash", AccessTokenFormat.hash(accessToken))
      .set("accessExpiresAt", accessExpiry)
      .set("previousAccessHash", session.accessTokenHash)
      .set("previousAccessUntil", earliest(now.plus(previousAccessGrace), session.accessExpiresAt))
      .set("refreshTokenHash", AccessTokenFormat.hash(newRefresh))
      .set("previousRefreshHash", hash)
      .set("previousRefreshUntil", now.plus(refreshReuseGrace))
      .set("rotation", session.rotation + 1)

    if (!rotate(rotation, DbMcpRetiredRefresh(hash, session.id, now))) {
      // revoked between the read and the update, or refreshed by another request meanwhile
      val ended = QDbMcpSession().setPersistenceContextScope(PersistenceContextScope.QUERY)
        .select(QDbMcpSession.Alias.whenRevoked, QDbMcpSession.Alias.revokeReason).id.eq(session.id).findOne()
      if (ended?.whenRevoked != null) return McpRefreshResult.Ended(endReason(ended.revokeReason))
      return McpRefreshResult.AlreadyRefreshed
    }

    return McpRefreshResult.Refreshed(IssuedMcpTokens(session.id, accessToken, newRefresh, accessExpiry, scope))
  }

  /**
   * A refresh token that isn't any session's current one. If it was one a moment ago, the client raced itself; later
   * than that, a copy of it is being used, so neither copy may go on: the session ends.
   */
  private fun replayedRefresh(hash: String, now: Instant): McpRefreshResult {
    // the one just replaced may be the client racing itself; any older one is a copy
    val session = QDbMcpSession().previousRefreshHash.eq(hash).findOne()
      ?: QDbMcpRetiredRefresh().select(QDbMcpRetiredRefresh.Alias.sessionId).refreshHash.eq(hash)
        .findSingleAttribute<UUID>()?.let { QDbMcpSession().id.eq(it).findOne() }
      ?: return McpRefreshResult.Ended(null)

    if (session.whenRevoked != null) return McpRefreshResult.Ended(endReason(session.revokeReason))

    val until = session.previousRefreshUntil
    if (session.previousRefreshHash == hash && until != null && until.isAfter(now)) {
      return McpRefreshResult.AlreadyRefreshed
    }

    log.warn("mcp: an old refresh token for session {} was used again, so the session is revoked", session.id)
    endSessions(QDbMcpSession().id.eq(session.id), null, McpEndReason.REFRESH_REUSED, now)
    return McpRefreshResult.Ended(McpEndReason.REFRESH_REUSED)
  }

  private fun endSessions(query: QDbMcpSession, revokedBy: UUID?, reason: McpEndReason, now: Instant): Int =
    query
      .whenRevoked.isNull
      .asUpdate()
      .set("whenRevoked", now)
      .set("whoRevoked", revokedBy)
      .set("revokeReason", reason.name)
      .update()

  private fun summary(session: DbMcpSession, policy: McpPolicy?): McpSessionSummary =
    McpSessionSummary(
      id = session.id,
      personId = session.person.id,
      personName = session.person.name,
      personEmail = session.person.email,
      client = client(session),
      scope = McpScopes.parse(session.scopes),
      loginProvider = session.loginProvider,
      whenCreated = session.whenCreated,
      whenAuthenticated = session.whenAuthenticated,
      expiresAt = if (policy == null) session.hardExpiresAt else hardExpiry(session, policy),
      whenLastUsed = session.whenLastUsed,
      whenRevoked = session.whenRevoked,
      revokeReason = session.revokeReason?.let { reason -> McpEndReason.entries.firstOrNull { it.name == reason } },
    )

  override fun sessionsFor(personId: UUID): List<McpSessionSummary> {
    // only this organisation's: a person in several sees and ends each organisation's connections in that one
    val sessions = sessionQuery().person.id.eq(personId).organization.id.eq(organisationHere())
      .orderBy().whenCreated.desc().findList()
    val policies = sessions.map { it.organization.id }.distinct().associateWith { policy(it) }
    val now = clock.instant()

    return sessions.map { summary(it, policies[it.organization.id]) }
      .sortedBy { it.whenRevoked != null || !it.expiresAt.isAfter(now) }
  }

  override fun liveSessions(organisationId: UUID): List<McpSessionSummary> {
    val policy = policy(organisationId)
    val now = clock.instant()

    return sessionQuery()
      .organization.id.eq(organisationId)
      .whenRevoked.isNull
      .hardExpiresAt.gt(now)
      .orderBy().whenCreated.desc()
      .findList()
      .map { summary(it, policy) }
      .filter { it.expiresAt.isAfter(now) }
  }

  override fun revoke(sessionId: UUID, revokedBy: UUID, ownerId: UUID?): Boolean {
    // a superuser can end any of their organisation's sessions, never another organisation's
    var query = QDbMcpSession().id.eq(sessionId).organization.id.eq(organisationHere())
    if (ownerId != null) {
      query = query.person.id.eq(ownerId)
    }
    return endSessions(query, revokedBy, McpEndReason.REVOKED, clock.instant()) > 0
  }

  override fun revokeAllFor(personId: UUID, revokedBy: UUID?, reason: McpEndReason): Int =
    endSessions(QDbMcpSession().person.id.eq(personId), revokedBy, reason, clock.instant())

  @Transactional
  override fun applyMaxSessionTtl(organisationId: UUID, maxSessionTtl: Duration): Int {
    // the organisation's lock, as a session being made holds it while it reads the limit: that session is either made
    // under the new limit, or committed before this looks for sessions to bring down
    QDbOrganization().id.eq(organisationId).forUpdate().findOne()
    val now = clock.instant()

    // past the new limit: ended, so raising the limit again never brings them back
    val ended = endSessions(
      QDbMcpSession().organization.id.eq(organisationId).whenCreated.le(now.minus(maxSessionTtl)),
      null, McpEndReason.EXPIRED, now)

    // the rest have their hard expiry brought down, so it stays down
    QDbMcpSession()
      .organization.id.eq(organisationId)
      .whenRevoked.isNull
      .hardExpiresAt.gt(now)
      .findList()
      .forEach { session ->
        val limit = session.whenCreated.plus(maxSessionTtl)
        if (limit.isBefore(session.hardExpiresAt)) {
          QDbMcpSession().id.eq(session.id).hardExpiresAt.gt(limit).asUpdate()
            .set("hardExpiresAt", limit)
            .update()
        }
      }

    if (ended > 0) {
      log.info("mcp: {} sessions in {} ended by a lower mcp.session.max-ttl ({})", ended, organisationId, maxSessionTtl)
    }
    return ended
  }

  override fun accessGroups(organisationId: UUID): List<McpAccessGroupDetail> =
    QDbMcpAccessGroup()
      .organization.id.eq(organisationId)
      .group.whenArchived.isNull
      .group.fetch()
      .findList()
      .map { access ->
        val group = access.group
        McpAccessGroupDetail(group.id, group.name, group.owningPortfolio?.id, group.owningPortfolio?.name,
          McpScopes.parse(access.maxScope))
      }
      .sortedWith(compareBy({ it.portfolioName ?: "" }, { it.groupName }))

  override fun replaceAccessGroups(
    organisationId: UUID, groups: List<McpAccessGroup>, changedBy: UUID
  ): List<McpAccessGroupDetail> {
    val wanted = groups.associate { it.groupId to McpScopes.parse(it.maxScope) }

    val known = if (wanted.isEmpty()) setOf() else QDbGroup()
      .select(QDbGroup.Alias.id)
      .id.`in`(wanted.keys)
      .owningOrganization.id.eq(organisationId)
      .whenArchived.isNull
      .findList()
      .map { it.id }
      .toSet()
    wanted.keys.firstOrNull { it !in known }?.let { throw McpSessionApi.UnknownGroupException(it) }

    replace(organisationId, wanted, changedBy)
    forgetPolicy()
    return accessGroups(organisationId)
  }

  @Transactional
  protected open fun replace(organisationId: UUID, wanted: Map<UUID, String>, changedBy: UUID) {
    // the organisation first, held to the end: two replacements at once would otherwise both find what was there
    // before either, and leave the groups of both
    QDbOrganization().id.eq(organisationId).forUpdate().findOne()
    val existing = QDbMcpAccessGroup().organization.id.eq(organisationId).findList()

    existing.filter { it.group.id !in wanted }.forEach { it.delete() }

    existing.filter { it.group.id in wanted }.forEach {
      val scope = wanted[it.group.id]!!
      if (it.maxScope != scope) {
        it.maxScope = scope
        it.update()
      }
    }

    val have = existing.map { it.group.id }.toSet()
    wanted.filterKeys { it !in have }.forEach { (groupId, scope) ->
      DbMcpAccessGroup().apply {
        id = UUID.randomUUID()
        organization = DbOrganization().apply { id = organisationId }
        group = DbGroup().apply { id = groupId }
        maxScope = scope
        whoCreated = changedBy
      }.insert()
    }
  }

  override fun deleteEndedBefore(before: Instant, limit: Int): Int {
    val batch = limit.coerceIn(1, MAX_DELETE_BATCH)

    val ids = QDbMcpSession()
      .select(QDbMcpSession.Alias.id)
      .or()
        .whenRevoked.lt(before)
        .hardExpiresAt.lt(before)
      .endOr()
      .setMaxRows(batch)
      .findList()
      .map { it.id }

    // the codes that made them, and the refresh tokens they used, go first
    if (ids.isNotEmpty()) {
      QDbMcpAuthCode().sessionId.`in`(ids).delete()
      QDbMcpRetiredRefresh().sessionId.`in`(ids).delete()
      QDbMcpSession().id.`in`(ids).delete()
    }

    return ids.size
  }

  override fun deleteExpiredSignIns(before: Instant, limit: Int): Int {
    val batch = limit.coerceIn(1, MAX_DELETE_BATCH)

    val pending = QDbMcpPendingRequest().select(QDbMcpPendingRequest.Alias.id).whenExpires.lt(before).setMaxRows(batch)
      .findList().map { it.id }
    val deletedPending = if (pending.isEmpty()) 0 else QDbMcpPendingRequest().id.`in`(pending).delete()

    // a code that got a session is kept as long as the session, so using the code again still ends it
    val codes = QDbMcpAuthCode().select(QDbMcpAuthCode.Alias.codeHash).whenExpires.lt(before)
      .or().sessionId.isNull.sessionId.eq(McpAuthorisationSqlApi.REUSED_MARK).endOr()
      .setMaxRows(batch).findList().map { it.codeHash }
    val deletedCodes = if (codes.isEmpty()) 0 else QDbMcpAuthCode().codeHash.`in`(codes).delete()

    return deletedPending + deletedCodes
  }
}
