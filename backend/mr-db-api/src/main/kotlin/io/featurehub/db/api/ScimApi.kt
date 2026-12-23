package io.featurehub.db.api

import java.time.Instant
import java.util.UUID

/** a SCIM token as the settings page shows it: never its value */
data class ScimTokenInfo(
  val id: UUID,
  val name: String,
  val hint: String,
  val whenCreated: Instant,
  val whenExpires: Instant,
  val whenLastUsed: Instant?,
)

/** a new SCIM token, with the only copy of its value there will be */
data class CreatedScimTokenInfo(val info: ScimTokenInfo, val token: String)

/** a SCIM token that is good for a request */
data class ActiveScimToken(
  val id: UUID,
  val name: String,
  val organisationId: UUID,
  val whenExpires: Instant,
)

/** what the settings page needs about SCIM in this organisation */
data class ScimSettings @JvmOverloads constructor(
  val enabled: Boolean,
  val baseUrl: String,
  /** set when an identity provider probably can't reach [baseUrl] */
  val baseUrlWarning: String?,
  val seatCap: Int?,
  val activeSeats: Int,
  /** scim.mapping.allow-superuser */
  val allowSuperuserMapping: Boolean = false,
  /** scim.mapping.allow-portfolio-admin */
  val allowPortfolioAdminMapping: Boolean = false,
  /** scim.allow-superuser-email-change */
  val allowSuperuserEmailChange: Boolean = false,
)

/**
 * The organisation's SCIM tokens, and its SCIM settings. Tokens belong to the organisation: at most [MAX_ACTIVE] are
 * active at once, so one can be replaced without an outage.
 */
interface ScimTokenApi {
  class TooManyTokensException : RuntimeException("two SCIM tokens are already active: revoke one first")
  class InvalidNameException(message: String) : RuntimeException(message)
  class InvalidExpiryException(message: String) : RuntimeException(message)

  /** the active tokens, oldest first */
  fun list(): List<ScimTokenInfo>

  fun create(name: String, expiresAt: Instant?, createdBy: UUID): CreatedScimTokenInfo

  /** @return false when there is no such active token */
  fun revoke(tokenId: UUID, revokedBy: UUID): Boolean

  /** the token if it is active, recording its use (at most about once a minute); null otherwise */
  fun findActive(token: String, ipAddress: String?): ActiveScimToken?

  /** whether SCIM is turned on (scim.enabled). Cached, so it is cheap to ask on every request. */
  fun isEnabled(): Boolean

  /** forget the cached settings, after they change */
  fun forgetSettings()

  fun settings(): ScimSettings

  /** the SCIM address, from the site URL: from the same short cache as [isEnabled] */
  fun baseUrl(): String

  /** the seat cap (scim.seat-cap), or null for none: from the same short cache as [isEnabled] */
  fun seatCap(): Int?

  companion object {
    const val MAX_ACTIVE = 2
  }
}

/** the attributes a SCIM filter may compare: each has an index */
enum class ScimAttribute { USER_NAME, EXTERNAL_ID, DISPLAY_NAME }

/** a SCIM filter FeatureHub accepts: `eq` on an indexed attribute, joined by `and` and `or` */
sealed class ScimQuery {
  data class Eq(val attribute: ScimAttribute, val value: String) : ScimQuery()
  data class And(val parts: List<ScimQuery>) : ScimQuery()
  data class Or(val parts: List<ScimQuery>) : ScimQuery()
}

/** a person as SCIM sees them */
data class ScimPerson(
  val id: UUID,
  val email: String,
  val name: String?,
  val externalId: String?,
  val active: Boolean,
  val version: Long,
  val whenCreated: Instant?,
  val whenUpdated: Instant?,
)

/** what SCIM sets about a person */
data class ScimPersonChange(
  val email: String,
  val name: String?,
  val externalId: String?,
  val active: Boolean,
)

data class ScimPeople(val total: Int, val people: List<ScimPerson>)

/**
 * The people an identity provider manages through SCIM. Only people (`PERSON`): admin service accounts and SDK
 * service accounts are never listed, returned, changed or deleted, so an identity provider reconciling its directory
 * can't touch the organisation's automation. Deactivated (archived) people are included, as inactive, so an identity
 * provider can find them and activate them again.
 */
interface ScimUserApi {
  /** the email or external id is someone else's */
  class ConflictException(message: String) : RuntimeException(message)

  /** a value SCIM may not set, such as a service account's email */
  class InvalidException(message: String) : RuntimeException(message)

  /** an active person would take the organisation past scim.seat-cap */
  class SeatCapException(val cap: Int) : RuntimeException("the seat cap of $cap is reached")

  /** the person changed since the version the identity provider has */
  class VersionMismatchException : RuntimeException("the person has changed")

  /**
   * A change this organisation may not make: a superuser's email address while that isn't allowed
   * (scim.allow-superuser-email-change), or something about a person that other organisations share.
   */
  class NotAllowedException(message: String) : RuntimeException(message)

  /** something the change needs can't be reached just now: the identity provider should try again shortly */
  class UnavailableException @JvmOverloads constructor(
    val retryAfterSeconds: Long,
    message: String = "please try again shortly",
  ) : RuntimeException(message)

  /**
   * @param startIndex 1 based, as SCIM counts
   * @param count at most this many, after any limit applied by the caller
   */
  fun find(query: ScimQuery?, startIndex: Int, count: Int): ScimPeople

  fun get(id: UUID): ScimPerson?

  /** create someone, or activate a deactivated person with this email again */
  fun create(change: ScimPersonChange): ScimPerson

  /**
   * set everything SCIM manages about a person
   * @param expectedVersion when set, the change is refused unless the person is still at this version
   * @return null when there is no such person
   */
  fun replace(id: UUID, change: ScimPersonChange, expectedVersion: Long?): ScimPerson?

  /** deactivate the person and take them out of every group; false when there is no such person */
  fun delete(id: UUID, expectedVersion: Long?): Boolean
}
