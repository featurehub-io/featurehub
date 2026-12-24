package io.featurehub.db.services

import cd.connect.app.config.ConfigKey
import cd.connect.app.config.DeclaredConfigResolver
import io.ebean.DuplicateKeyException
import io.ebean.annotation.Transactional
import io.featurehub.db.api.ActiveScimToken
import io.featurehub.db.api.CreatedScimTokenInfo
import io.featurehub.db.api.ScimSettings
import io.featurehub.db.api.ScimTokenApi
import io.featurehub.db.api.ScimTokenInfo
import io.featurehub.db.api.tokens.AccessTokenFormat
import io.featurehub.db.api.tokens.AccessTokenKind
import io.featurehub.db.model.DbOrganization
import io.featurehub.db.model.DbScimToken
import io.featurehub.db.model.query.QDbOrganization
import io.featurehub.db.model.query.QDbScimToken
import io.featurehub.db.model.query.QDbSystemConfig
import io.featurehub.jersey.config.CacheJsonMapper
import io.featurehub.systemcfg.ScimConfig
import io.featurehub.systemcfg.SiteConfig
import jakarta.inject.Inject
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.net.URI
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * The organisation's SCIM tokens and settings. Open source has one organisation, the one [Conversions] gives.
 */
open class ScimTokenSqlApi @Inject constructor(
  private val conversions: Conversions,
) : ScimTokenApi {
  /** how long scim.enabled and scim.seat-cap are remembered, as every SCIM request asks for the first */
  @ConfigKey("scim.settings-cache-seconds")
  var settingsCacheSeconds: Long? = 30

  @ConfigKey("auth.session.last-seen-update-seconds")
  var lastUsedUpdateSeconds: Long? = 60

  var clock: Clock = Clock.systemUTC()

  private data class Cached(val enabled: Boolean, val seatCap: Int?, val baseUrl: String, val until: Instant)

  private val cached = AtomicReference<Cached?>()

  // moves on each time the settings are forgotten, so a read from before then can't put its old answer back
  private val generation = AtomicLong()

  init {
    DeclaredConfigResolver.resolve(this)
  }

  companion object {
    private val log: Logger = LoggerFactory.getLogger(ScimTokenSqlApi::class.java)
    val defaultLifetime: Duration = Duration.ofDays(365)
    // a year, and a day of slack so a date picked a year ahead in another time zone isn't refused
    val maximumLifetime: Duration = Duration.ofDays(366)
    const val MAX_NAME_LENGTH = 100
    const val DEFAULT_SITE_URL = "http://localhost:8085"
    const val SCIM_PATH = "/scim/v2"

    /**
     * Why an identity provider probably can't reach [baseUrl], or null. Okta and Entra ID call from the internet, so
     * a local address or plain http won't do.
     */
    @JvmStatic
    fun baseUrlWarning(baseUrl: String): String? {
      val uri = try {
        URI(baseUrl)
      } catch (e: Exception) {
        return "the site URL in System Config isn't a valid address, so an identity provider can't reach SCIM"
      }
      val host = uri.host?.lowercase() ?: ""
      if (host == "localhost" || host.endsWith(".localhost") || host == "127.0.0.1" || host == "[::1]" ||
        host == "::1" || host == "0.0.0.0") {
        return "the site URL in System Config is a local address, so an identity provider can't reach SCIM: set it to " +
          "the address people use to reach FeatureHub"
      }
      if (uri.scheme?.lowercase() != "https") {
        return "the site URL in System Config isn't https: identity providers such as Okta and Entra ID only call " +
          "https addresses"
      }
      return null
    }
  }

  override fun list(): List<ScimTokenInfo> =
    activeTokens(clock.instant()).organization.id.eq(conversions.organizationId())
      .orderBy().whenCreated.asc()
      .findList().map { toInfo(it) }

  override fun create(name: String, expiresAt: Instant?, createdBy: UUID): CreatedScimTokenInfo {
    val now = clock.instant()
    val trimmedName = name.trim()
    if (trimmedName.isEmpty() || trimmedName.length > MAX_NAME_LENGTH) {
      throw ScimTokenApi.InvalidNameException("a token's name must be 1 to $MAX_NAME_LENGTH characters")
    }

    val expires = expiresAt ?: now.plus(defaultLifetime)
    if (!expires.isAfter(now)) {
      throw ScimTokenApi.InvalidExpiryException("a token must expire in the future")
    }
    if (expires.isAfter(now.plus(maximumLifetime))) {
      throw ScimTokenApi.InvalidExpiryException("a token may expire at most a year from now")
    }

    val org = conversions.dbOrganization()

    // a clash of 256 bit random values won't happen, but if it ever did it should not be a 500
    for (attempt in 1..2) {
      val token = AccessTokenFormat.generate(AccessTokenKind.SCIM)
      val dbToken = try {
        createLocked(org, trimmedName, expires, token, createdBy)
      } catch (e: DuplicateKeyException) {
        if (attempt == 2) throw e
        continue
      }

      log.info("scim: token {} ({}) created by {}, expires {}", dbToken.id, trimmedName, createdBy, expires)
      return CreatedScimTokenInfo(toInfo(dbToken), token)
    }

    throw IllegalStateException("unreachable")
  }

  /**
   * Counts and saves while holding the organisation's row lock, so two creates at once can't both see one active
   * token and leave three. A revocation of the whole organisation changes its epoch under the same lock, so it either
   * sees this token or this token has the new epoch.
   */
  @Transactional(noRollbackFor = [ScimTokenApi.TooManyTokensException::class, ScimTokenApi.InvalidExpiryException::class])
  protected open fun createLocked(
    org: DbOrganization, name: String, expires: Instant, token: String, createdBy: UUID
  ): DbScimToken {
    val currentOrgEpoch = QDbOrganization().select(QDbOrganization.Alias.revocationEpoch).id.eq(org.id).forUpdate()
      .findSingleAttribute<Long>() ?: 0L

    // the time once the lock is held, as waiting for it may have taken a while
    val now = clock.instant()
    if (!expires.isAfter(now)) {
      throw ScimTokenApi.InvalidExpiryException("a token must expire in the future")
    }

    if (activeTokens(now).organization.id.eq(org.id).findCount() >= ScimTokenApi.MAX_ACTIVE) {
      throw ScimTokenApi.TooManyTokensException()
    }

    val dbToken = DbScimToken().apply {
      id = UUID.randomUUID()
      organization = org
      this.name = name
      tokenHash = AccessTokenFormat.hash(token)
      tokenHint = AccessTokenFormat.hint(token)
      whenExpires = expires
      whoCreated = createdBy
      orgEpoch = currentOrgEpoch
    }
    dbToken.save()
    return dbToken
  }

  override fun revoke(tokenId: UUID, revokedBy: UUID): Boolean {
    val now = clock.instant()
    val revoked = activeTokens(now).id.eq(tokenId).organization.id.eq(conversions.organizationId())
      .asUpdate()
      .set("whenRevoked", now)
      .set("whoRevoked", revokedBy)
      .update() > 0
    if (revoked) {
      log.info("scim: token {} revoked by {}", tokenId, revokedBy)
    }
    return revoked
  }

  override fun findActive(token: String, ipAddress: String?): ActiveScimToken? {
    val now = clock.instant()
    val found = activeTokens(now).tokenHash.eq(AccessTokenFormat.hash(token)).findOne() ?: return null

    recordUse(found, ipAddress, now)

    return ActiveScimToken(found.id, found.name, found.organization.id, found.whenExpires)
  }

  override fun isEnabled(): Boolean = current().enabled

  override fun forgetSettings() {
    generation.incrementAndGet()
    cached.set(null)
  }

  override fun settings(): ScimSettings {
    val now = current()
    val baseUrl = now.baseUrl
    // read now rather than cached: the settings page shows them, and the sync goes by them
    val (allowSuperuser, allowPortfolioAdmin) = ScimSwitches.stored(conversions.organizationId())
    return ScimSettings(
      enabled = now.enabled,
      baseUrl = baseUrl,
      baseUrlWarning = baseUrlWarning(baseUrl),
      seatCap = now.seatCap,
      activeSeats = ScimUserSqlApi.activeSeats(),
      allowSuperuserMapping = allowSuperuser,
      allowPortfolioAdminMapping = allowPortfolioAdmin,
      allowSuperuserEmailChange = ScimUserSqlApi.allowsSuperuserEmailChange(conversions.organizationId()),
    )
  }

  override fun seatCap(): Int? = current().seatCap

  override fun baseUrl(): String = current().baseUrl

  private fun current(): Cached {
    val now = clock.instant()
    cached.get()?.let { if (it.until.isAfter(now)) return it }

    val started = generation.get()
    val org = conversions.organizationId()
    val stored = QDbSystemConfig().id.orgId.eq(org).id.key.`in`(ScimConfig.cfg_enabled, ScimConfig.cfg_seat_cap)
      .findList().associate { it.id.key to it.value }

    val seatCapStored = stored[ScimConfig.cfg_seat_cap]
    val seatCap = ScimConfig.storedSeatCap(seatCapStored)
    if (seatCap == null && !seatCapStored.isNullOrBlank() && seatCapStored.trim() != "null") {
      log.warn("scim: the stored {} `{}` can't be read, so there is no cap until it is saved again",
        ScimConfig.cfg_seat_cap, seatCapStored)
    }

    val fresh = Cached(ScimConfig.storedEnabled(stored[ScimConfig.cfg_enabled]), seatCap,
      siteUrl(org).trimEnd('/') + SCIM_PATH, now.plusSeconds(settingsCacheSeconds ?: 30))
    // forgotten while this was being read: what was read may be from before the change, so it isn't kept
    if (generation.get() == started) {
      cached.set(fresh)
    }
    return fresh
  }

  private fun siteUrl(org: UUID): String {
    val stored = QDbSystemConfig().id.orgId.eq(org).id.key.eq(SiteConfig.cfg_url).findOne()?.value
    if (stored.isNullOrBlank()) return DEFAULT_SITE_URL
    return try {
      CacheJsonMapper.mapper.readValue(stored, String::class.java)?.takeIf { it.isNotBlank() } ?: DEFAULT_SITE_URL
    } catch (e: Exception) {
      stored.trim().removeSurrounding("\"").ifBlank { DEFAULT_SITE_URL }
    }
  }

  private fun activeTokens(now: Instant): QDbScimToken =
    QDbScimToken().whenRevoked.isNull.whenExpires.gt(now)

  /** as for personal access tokens: at most one conditional write a minute, which never moves the time backwards */
  private fun recordUse(token: DbScimToken, ipAddress: String?, now: Instant) {
    val interval = Duration.ofSeconds(lastUsedUpdateSeconds ?: 60)
    val lastUsed = token.whenLastUsed
    if (lastUsed != null && !lastUsed.isBefore(now.minus(interval))) return

    QDbScimToken()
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

  private fun toInfo(token: DbScimToken) =
    ScimTokenInfo(token.id, token.name, token.tokenHint, token.whenCreated, token.whenExpires, token.whenLastUsed)
}
