package io.featurehub.db.services

import cd.connect.app.config.ConfigKey
import cd.connect.app.config.DeclaredConfigResolver
import io.ebean.DuplicateKeyException
import io.ebean.annotation.Transactional
import io.featurehub.db.api.ActivePersonalAccessToken
import io.featurehub.db.api.PersonalAccessTokenApi
import io.featurehub.db.api.tokens.AccessTokenFormat
import io.featurehub.db.api.tokens.AccessTokenKind
import io.featurehub.db.api.tokens.TokenScopes
import io.featurehub.db.model.DbOrganization
import io.featurehub.db.model.DbPersonalAccessToken
import io.featurehub.db.model.query.QDbGroupMember
import io.featurehub.db.model.query.QDbLogin
import io.featurehub.db.model.query.QDbOrganization
import io.featurehub.db.model.query.QDbPerson
import io.featurehub.db.model.query.QDbPersonalAccessToken
import io.featurehub.db.model.query.QDbSystemConfig
import io.featurehub.mr.model.AccessTokenOwner
import io.featurehub.mr.model.CreatedPersonalAccessToken
import io.featurehub.mr.model.PaginationResult
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.PersonAccessTokens
import io.featurehub.mr.model.PersonAccessTokensResult
import io.featurehub.mr.model.PersonId
import io.featurehub.mr.model.PersonType
import io.featurehub.mr.model.PersonalAccessToken
import io.featurehub.systemcfg.PersonalAccessTokenConfig
import jakarta.inject.Inject
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.*
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

open class PersonalAccessTokenSqlApi @Inject constructor(
  private val conversions: Conversions,
) : PersonalAccessTokenApi {
  @ConfigKey("mr.pat.max-per-person")
  var maxPerPerson: Int? = 20

  /** how long the organisation's on/off switch is remembered, as every token request asks for it */
  @ConfigKey("mr.pat.enabled-cache-seconds")
  var enabledCacheSeconds: Long? = 30

  // a token's last use is only written when it is older than this, so a busy client doesn't write on every request
  @ConfigKey("auth.session.last-seen-update-seconds")
  var lastUsedUpdateSeconds: Long? = 60

  var clock: Clock = Clock.systemUTC()

  private data class EnabledAt(val enabled: Boolean, val until: Instant)

  private val enabledCache = ConcurrentHashMap<UUID, EnabledAt>()

  private data class AllowedAt(val allowed: Set<String>, val until: Instant)

  private val allowedCache = ConcurrentHashMap<UUID, AllowedAt>()
  // moves on each time the cache is forgotten, so a lookup that read the switch before then can't put its old answer
  // back in the cache after it was cleared
  private val enabledGeneration = AtomicLong()

  init {
    DeclaredConfigResolver.resolve(this)
  }

  companion object {
    private val log: Logger = LoggerFactory.getLogger(PersonalAccessTokenSqlApi::class.java)
    val defaultLifetime: Duration = Duration.ofDays(30)
    // a year, and a day of slack so a date picked a year ahead in another time zone isn't refused
    val maximumLifetime: Duration = Duration.ofDays(366)
    const val MAX_NAME_LENGTH = 100
    /** the most ids in one delete's IN list: Oracle allows 1000 */
    const val MAX_DELETE_BATCH = 1000
    private val ownerTypes = listOf(PersonType.PERSON, PersonType.SERVICEACCOUNT)
    /** how long the token from creating or resetting an admin service account lasts, and a migrated token */
    val adminServiceAccountLifetime: Duration = Duration.ofDays(365)
    const val MIGRATED_TOKEN_NAME = "Migrated token"
  }

  override fun create(
    personId: UUID,
    name: String,
    scopes: Collection<String>,
    expiresAt: Instant?
  ): CreatedPersonalAccessToken = createToken(personId, name, scopes, expiresAt, requireGroup = true)

  override fun createForAdminServiceAccount(personId: UUID, name: String): CreatedPersonalAccessToken =
    createToken(
      personId, name, listOf(TokenScopes.READ, TokenScopes.FULL), clock.instant().plus(adminServiceAccountLifetime),
      requireGroup = false, ownerType = PersonType.SERVICEACCOUNT
    )

  override fun createForAdminServiceAccount(
    personId: UUID, name: String, scopes: Collection<String>, expiresAt: Instant?
  ): CreatedPersonalAccessToken =
    createToken(personId, name, scopes, expiresAt, requireGroup = false, ownerType = PersonType.SERVICEACCOUNT)

  /**
   * @param requireGroup whether the owner must already be in a group of the organisation
   * @param ownerType only an owner of this type, or of either type a token may belong to when null
   */
  private fun createToken(
    personId: UUID,
    name: String,
    scopes: Collection<String>,
    expiresAt: Instant?,
    requireGroup: Boolean,
    ownerType: PersonType? = null,
  ): CreatedPersonalAccessToken {
    val now = clock.instant()

    val unknown = TokenScopes.unknownRequested(scopes)
    if (unknown.isNotEmpty()) {
      throw PersonalAccessTokenApi.UnknownScopeException(unknown)
    }
    val stored = TokenScopes.format(scopes)
    val trimmedName = name.trim()
    if (trimmedName.isEmpty() || trimmedName.length > MAX_NAME_LENGTH) {
      throw PersonalAccessTokenApi.InvalidNameException("a token's name must be 1 to $MAX_NAME_LENGTH characters")
    }

    val expires = expiresAt ?: now.plus(defaultLifetime)
    if (!expires.isAfter(now)) {
      throw PersonalAccessTokenApi.InvalidExpiryException("a token must expire in the future")
    }
    if (expires.isAfter(now.plus(maximumLifetime))) {
      throw PersonalAccessTokenApi.InvalidExpiryException("a token may expire at most a year from now")
    }

    val org = conversions.dbOrganization()
    if (!isEnabled(org.id)) {
      throw PersonalAccessTokenApi.TokensDisabledException()
    }

    val disallowed = TokenScopes.disallowed(TokenScopes.parse(stored), allowedScopes(org.id))
    if (disallowed.isNotEmpty()) {
      throw PersonalAccessTokenApi.ScopeNotAllowedException(disallowed)
    }

    // a clash of 256 bit random values won't happen, but if it ever did it should not be a 500
    for (attempt in 1..2) {
      val token = AccessTokenFormat.generate(AccessTokenKind.PERSONAL)
      val dbToken = try {
        createLocked(personId, org, trimmedName, stored, expires, token, requireGroup, ownerType)
      } catch (e: DuplicateKeyException) {
        if (attempt == 2) throw e
        continue
      }

      log.info(
        "personal access token: created {} ({}) for {}, scopes `{}`, expires {}", dbToken.id, trimmedName,
        personId, stored, expires
      )

      val created = toApi(dbToken)
      return CreatedPersonalAccessToken()
        .id(created.id)
        .name(created.name)
        .hint(created.hint)
        .scopes(created.scopes)
        .whenCreated(created.whenCreated)
        .whenExpires(created.whenExpires)
        .legacy(false)
        .token(token)
    }

    throw IllegalStateException("unreachable")
  }

  /**
   * Checks the owner and saves the token while holding the organisation's row lock, then the owner's: the order
   * everything that takes both uses (SCIM's directory group changes hold the organisation's row while they lock the
   * people they change). Archiving a person updates that row
   * before it revokes their tokens, so an archive either waits for this token and revokes it, or finishes first and
   * this finds the owner archived. An admin's password reset is ordered the same way, so this finds the reset pending
   * rather than saving a token the reset missed. Two creates for one owner wait for each other, so neither can get past the name
   * and number checks on a stale list. The checks throw before anything is written, so there's nothing to roll back
   * (and a surrounding transaction carries on).
   */
  @Transactional(
    noRollbackFor = [
      PersonalAccessTokenApi.NoGroupsException::class, PersonalAccessTokenApi.NameInUseException::class,
      PersonalAccessTokenApi.TooManyTokensException::class, PersonalAccessTokenApi.InvalidExpiryException::class,
      PersonalAccessTokenApi.PasswordResetPendingException::class
    ]
  )
  protected fun createLocked(
    personId: UUID, org: DbOrganization, name: String, storedScopes: String, expires: Instant,
    token: String, requireGroup: Boolean, ownerType: PersonType?
  ): DbPersonalAccessToken {
    // read with the organisation's row locked: a revocation of the whole organisation changes the epoch under that
    // lock, so it either sees this token or this token has the new epoch. The organisation is locked first, then the
    // owner, so anything else that takes both must take them in that order too
    val currentOrgEpoch = QDbOrganization().select(QDbOrganization.Alias.revocationEpoch).id.eq(org.id).forUpdate()
      .findSingleAttribute<Long>() ?: 0L

    val person = QDbPerson().id.eq(personId).whenArchived.isNull
      .personType.`in`(if (ownerType == null) ownerTypes else listOf(ownerType)).forUpdate().findOne()
      ?: throw PersonalAccessTokenApi.NoGroupsException()

    // an admin's password reset holds this lock while it revokes the person's tokens, so a create whose session was
    // checked before the reset committed is refused here rather than leaving a token that survives the reset
    if (person.isPasswordRequiresReset) {
      throw PersonalAccessTokenApi.PasswordResetPendingException()
    }

    // the time once both locks are held, as waiting for either may have taken a while
    val now = clock.instant()
    if (!expires.isAfter(now)) {
      throw PersonalAccessTokenApi.InvalidExpiryException("a token must expire in the future")
    }

    if (requireGroup && !inAnyGroup(personId, org.id)) {
      throw PersonalAccessTokenApi.NoGroupsException()
    }

    val active = activeTokens(now).person.id.eq(personId).organization.id.eq(org.id).findList()
    if (active.any { it.name.equals(name, ignoreCase = true) }) {
      throw PersonalAccessTokenApi.NameInUseException()
    }
    val max = maxPerPerson ?: 20
    if (active.size >= max) {
      throw PersonalAccessTokenApi.TooManyTokensException(max)
    }

    val dbToken = DbPersonalAccessToken().apply {
      id = UUID.randomUUID()
      this.person = person
      organization = org
      this.name = name
      tokenHash = AccessTokenFormat.hash(token)
      tokenHint = AccessTokenFormat.hint(token)
      scopes = storedScopes
      whenExpires = expires
      orgEpoch = currentOrgEpoch
      memberEpoch = person.revocationEpoch
    }
    dbToken.save()
    return dbToken
  }

  override fun list(personId: UUID, expiresWithinDays: Int?, includeExpired: Boolean): List<PersonalAccessToken> {
    val now = clock.instant()
    var query = if (includeExpired) QDbPersonalAccessToken() else activeTokens(now)
    query = query.person.id.eq(personId).organization.id.eq(conversions.organizationId())
    expiresWithinDays?.let { query = query.whenExpires.le(now.plus(Duration.ofDays(it.toLong()))) }

    return query.orderBy().whenExpires.asc().findList().map { toApi(it) }
  }

  override fun listOrganisation(expiresWithinDays: Int?, page: Int, pageSize: Int): PersonAccessTokensResult {
    val now = clock.instant()
    var query = activeTokens(now).organization.id.eq(conversions.organizationId())
    expiresWithinDays?.let { query = query.whenExpires.le(now.plus(Duration.ofDays(it.toLong()))) }

    // grouped here rather than in SQL: each person has at most a few dozen active tokens
    val byPerson = query.person.fetch().orderBy().whenExpires.asc().findList()
      .groupBy { it.person.id }
      .values
      .sortedBy { it.first().person.email }

    // as a Long: a large page number times the page size would otherwise wrap round to an early page
    val offset = page.toLong() * pageSize
    val onPage = if (offset >= byPerson.size) emptyList() else byPerson.drop(offset.toInt()).take(pageSize)
    val people = onPage.map { tokens ->
      val owner = tokens.first().person
      PersonAccessTokens()
        .person(AccessTokenOwner().id(owner.id).name(owner.name).email(owner.email))
        .tokens(tokens.map { toApi(it) })
    }

    return PersonAccessTokensResult()
      .people(people)
      .pagination(PaginationResult().total(byPerson.size).page(page).pageSize(pageSize))
  }

  /** in one transaction with resolving its notifications, so a token is never left revoked with them open */
  @Transactional
  override fun revoke(personId: UUID, tokenId: UUID, whoRevoked: UUID?): Boolean {
    val token = QDbPersonalAccessToken().id.eq(tokenId).person.id.eq(personId)
      .organization.id.eq(conversions.organizationId()).findOne() ?: return false

    if (token.whenRevoked == null) {
      QDbPersonalAccessToken().id.eq(tokenId).whenRevoked.isNull.asUpdate()
        .set("whenRevoked", clock.instant())
        .set("whoRevoked", whoRevoked)
        .update()
      NotificationSqlApi.resolveTokenNotifications(listOf(tokenId), clock.instant())
      log.info("personal access token: {} ({}) of {} revoked by {}", tokenId, token.name, personId, whoRevoked)
    }

    return true
  }

  override fun now(): Instant = clock.instant()

  /**
   * In one transaction with resolving the notifications about the tokens it revokes, so none is left revoked with them
   * open. Only those tokens' notifications: one about a token that had already expired stays, as nothing replaced it.
   */
  @Transactional
  override fun revokeAll(personId: UUID, whoRevoked: UUID?): Int {
    // only the active ones: an expired token keeps its history as it was
    val now = clock.instant()
    val ids = QDbPersonalAccessToken().select(QDbPersonalAccessToken.Alias.id)
      .person.id.eq(personId).organization.id.eq(conversions.organizationId())
      .whenRevoked.isNull.whenExpires.gt(now).forUpdate().findIds<UUID>()

    val count = ids.chunked(MAX_DELETE_BATCH).sumOf { batch ->
      QDbPersonalAccessToken().id.`in`(batch).whenRevoked.isNull.asUpdate()
        .set("whenRevoked", now)
        .set("whoRevoked", whoRevoked)
        .update()
    }

    if (count > 0) {
      NotificationSqlApi.resolveTokenNotifications(ids, now)
      log.info("personal access token: all {} active tokens of {} revoked by {}", count, personId, whoRevoked)
    }

    return count
  }

  override fun deleteEndedBefore(before: Instant, limit: Int): Int {
    // not every database can limit a delete, so the ids are found first
    val ids = QDbPersonalAccessToken()
      .select(QDbPersonalAccessToken.Alias.id)
      .or()
        .whenRevoked.lt(before)
        .whenExpires.lt(before)
      .endOr()
      .setMaxRows(limit.coerceIn(1, MAX_DELETE_BATCH))
      .findIds<UUID>()

    if (ids.isEmpty()) return 0

    val count = QDbPersonalAccessToken().id.`in`(ids).delete()

    if (count > 0) {
      log.info("personal access token: deleted {} tokens that expired or were revoked before {}", count, before)
    }

    return count
  }

  override fun findActive(token: String, ipAddress: String?): ActivePersonalAccessToken? =
    findActive(token, ipAddress, legacyOnly = false)

  override fun findActiveLegacy(token: String, ipAddress: String?): ActivePersonalAccessToken? =
    findActive(token, ipAddress, legacyOnly = true)

  private fun findActive(token: String, ipAddress: String?, legacyOnly: Boolean): ActivePersonalAccessToken? {
    val now = clock.instant()

    var query = activeTokens(now).tokenHash.eq(AccessTokenFormat.hash(token))
    if (legacyOnly) {
      query = query.legacy.isTrue
    }

    val found = query
      .person.fetch(
        QDbPerson.Alias.id,
        QDbPerson.Alias.email,
        QDbPerson.Alias.name,
        QDbPerson.Alias.personType,
        QDbPerson.Alias.passwordRequiresReset,
      )
      .findOne() ?: return null

    recordUse(found, ipAddress, now)

    val owner = found.person
    val orgId = found.organization.id

    return ActivePersonalAccessToken(
      id = found.id,
      name = found.name,
      scopes = TokenScopes.parse(found.scopes),
      person = Person()
        .id(PersonId().id(owner.id))
        .email(owner.email)
        .name(owner.name)
        .personType(owner.personType)
        .passwordRequiresReset(owner.isPasswordRequiresReset),
      organisationId = orgId,
      whenExpires = found.whenExpires,
      // read with the token (DbPersonalAccessToken.ownerInAnyGroup), not by a second query
      ownerInAnyGroup = found.isOwnerInAnyGroup,
    )
  }

  override fun isEnabled(organisationId: UUID?): Boolean {
    if (organisationId == null) return true

    val now = clock.instant()
    enabledCache[organisationId]?.let { if (it.until.isAfter(now)) return it.enabled }

    val generation = enabledGeneration.get()
    val stored = QDbSystemConfig().id.key.eq(PersonalAccessTokenConfig.cfg_enabled).id.orgId.eq(organisationId)
      .findOne()?.value
    val enabled = PersonalAccessTokenConfig.storedValueIsOn(stored)

    val fresh = EnabledAt(enabled, now.plusSeconds(enabledCacheSeconds ?: 30))
    enabledCache[organisationId] = fresh
    if (enabledGeneration.get() != generation) {
      // forgotten while this was being read: what was read may be from before the change, so it isn't kept
      enabledCache.remove(organisationId, fresh)
    }
    return enabled
  }

  override fun isEnabledHere(): Boolean = isEnabled(conversions.organizationId())

  override fun isInAnyGroup(personId: UUID): Boolean = inAnyGroup(personId, conversions.organizationId())

  override fun allowedScopes(organisationId: UUID?): Set<String> {
    if (organisationId == null) return TokenScopes.known

    val now = clock.instant()
    allowedCache[organisationId]?.let { if (it.until.isAfter(now)) return it.allowed }

    val generation = enabledGeneration.get()
    val stored = QDbSystemConfig().id.key.eq(PersonalAccessTokenConfig.cfg_allowed_scopes).id.orgId.eq(organisationId)
      .findOne()?.value
    val allowed = PersonalAccessTokenConfig.storedAllowedScopes(stored)

    val fresh = AllowedAt(allowed, now.plusSeconds(enabledCacheSeconds ?: 30))
    allowedCache[organisationId] = fresh
    if (enabledGeneration.get() != generation) {
      allowedCache.remove(organisationId, fresh)
    }
    return allowed
  }

  override fun allowedScopesHere(): Set<String> = allowedScopes(conversions.organizationId())

  override fun forgetEnabled() {
    enabledGeneration.incrementAndGet()
    enabledCache.clear()
    allowedCache.clear()
  }

  @Transactional
  override fun migrateAdminServiceAccountLogins(): Int {
    // the accounts with a token still in the session table, in id order, so two servers starting together lock them
    // in the same order
    val ownerIds = QDbLogin().person.personType.eq(PersonType.SERVICEACCOUNT)
      .person.fetch(QDbPerson.Alias.id).findList().map { it.person.id }.toSortedSet()
    if (ownerIds.isEmpty()) return 0

    // open source has one organisation, and there are no tokens without one
    val org = conversions.dbOrganization()
    var migrated = 0

    // the organisation's row before any account's, the order a create or reset of an account's token takes them in:
    // inserting a token also needs the organisation's row (its foreign key), so the other way round could deadlock
    QDbOrganization().select(QDbOrganization.Alias.id).id.eq(org.id).forUpdate().findOne()

    ownerIds.forEach { ownerId ->
      // a reset of this account takes this lock before it touches its tokens, so it either finishes first (and the
      // rows read below are its own, or gone), or waits for this transaction and then revokes what it moved
      val owner = QDbPerson().id.eq(ownerId).forUpdate().findOne() ?: return@forEach
      val rows = QDbLogin().person.id.eq(ownerId).findList()
      if (rows.isEmpty()) return@forEach

      // read once the lock is held, as waiting for it may take a while
      val now = clock.instant()
      val expires = now.plus(adminServiceAccountLifetime)

      // an archived account's tokens no longer work: they are dropped, not moved
      if (owner.whenArchived == null) {
        val toMove = rows.filter { login ->
          val moved = QDbPersonalAccessToken().tokenHash.eq(AccessTokenFormat.hash(login.token)).exists()
          if (moved) {
            log.warn("personal access token: a token of admin service account {} was already moved", owner.id)
          }
          !moved
        }

        // a token here that isn't moved yet, on an account that already has tokens, was given by a server from
        // before tokens were moved (during a rolling upgrade, or after a rollback), and only a reset of the account
        // could give it one. A reset replaces every token the account has, so the ones it has here are revoked too,
        // as a reset on this version would
        if (toMove.isNotEmpty()) {
          revokeAll(owner.id, null)
        }

        val namesInUse = activeTokens(now).person.id.eq(owner.id).organization.id.eq(org.id)
          .findList().map { it.name.lowercase() }.toMutableSet()

        // an account can have several (a race between two resets can leave two), and active names must differ:
        // the most recently used is "Migrated token", then "Migrated token (2)" and so on
        var next = 1
        toMove.sortedByDescending { it.lastSeen ?: Instant.EPOCH }.forEach { login ->
          var name: String
          do {
            name = if (next == 1) MIGRATED_TOKEN_NAME else "$MIGRATED_TOKEN_NAME ($next)"
            next++
          } while (name.lowercase() in namesInUse)
          namesInUse.add(name.lowercase())

          DbPersonalAccessToken().apply {
            id = UUID.randomUUID()
            person = owner
            organization = org
            this.name = name
            tokenHash = AccessTokenFormat.hash(login.token)
            tokenHint = AccessTokenFormat.hint(login.token)
            scopes = TokenScopes.format(listOf(TokenScopes.READ, TokenScopes.FULL))
            isLegacy = true
            whenExpires = expires
            whenLastUsed = login.lastSeen
            orgEpoch = org.revocationEpoch
            memberEpoch = owner.revocationEpoch
          }.save()
          migrated++
        }
      }

      QDbLogin().token.`in`(rows.map { it.token }).delete()
    }

    if (migrated > 0) {
      log.info("personal access token: moved {} admin service account tokens to legacy personal access tokens, " +
        "each expiring a year from now", migrated)
    }

    return migrated
  }

  private fun inAnyGroup(personId: UUID, organisationId: UUID): Boolean =
    QDbGroupMember()
      .person.id.eq(personId)
      .group.owningOrganization.id.eq(organisationId)
      .group.whenArchived.isNull
      .exists()

  private fun activeTokens(now: Instant): QDbPersonalAccessToken =
    QDbPersonalAccessToken()
      .whenRevoked.isNull
      .whenExpires.gt(now)
      .person.whenArchived.isNull
      .person.personType.`in`(ownerTypes)

  /**
   * Records the token's last use only when the stored time is more than the update interval old. The update is itself
   * conditional, so of several instances that see the same stale value only the first writes, and the time never
   * moves backwards.
   */
  private fun recordUse(token: DbPersonalAccessToken, ipAddress: String?, now: Instant) {
    val interval = Duration.ofSeconds(lastUsedUpdateSeconds ?: 60)
    val lastUsed = token.whenLastUsed
    if (lastUsed != null && !lastUsed.isBefore(now.minus(interval))) return

    QDbPersonalAccessToken()
      .id.eq(token.id)
      .or()
        .whenLastUsed.isNull
        .whenLastUsed.lt(now.minus(interval))
      .endOr()
      .asUpdate()
      .set("whenLastUsed", now)
      .set("lastUsedIp", ipAddress?.take(45))
      .update()
  }

  private fun toOffset(instant: Instant?): OffsetDateTime? = instant?.atOffset(ZoneOffset.UTC)

  private fun toApi(token: DbPersonalAccessToken): PersonalAccessToken {
    val now = clock.instant()
    val active = token.whenRevoked == null && token.whenExpires.isAfter(now)

    return PersonalAccessToken()
      .id(token.id)
      .name(token.name)
      .hint(token.tokenHint)
      .scopes(TokenScopes.ordered(TokenScopes.parse(token.scopes)))
      .whenCreated((token.whenCreated ?: clock.instant()).atOffset(ZoneOffset.UTC))
      .whenExpires(token.whenExpires.atOffset(ZoneOffset.UTC))
      .whenLastUsed(toOffset(token.whenLastUsed))
      .lastUsedIp(token.lastUsedIp)
      .whenRevoked(toOffset(token.whenRevoked))
      .daysUntilExpiry(if (active) Duration.between(now, token.whenExpires).toDays().toInt() else null)
      .legacy(token.isLegacy)
  }
}
