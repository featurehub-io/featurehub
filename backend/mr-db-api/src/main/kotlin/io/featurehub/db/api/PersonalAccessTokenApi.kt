package io.featurehub.db.api

import io.featurehub.mr.model.CreatedPersonalAccessToken
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.PersonAccessTokensResult
import io.featurehub.mr.model.PersonalAccessToken
import java.time.Instant
import java.util.*

/**
 * A personal access token that is active: not revoked, not expired, and its owner is not archived. Carries only what
 * deciding on a request needs.
 */
data class ActivePersonalAccessToken(
  val id: UUID,
  val name: String,
  /** the scopes it holds that this version knows, always including read (see TokenScopes) */
  val scopes: Set<String>,
  /** only the id, email, name, person type and whether the password must be reset are filled in */
  val person: Person,
  /** the organisation the token was created in */
  val organisationId: UUID?,
  val whenExpires: Instant,
  /** whether the owner is in at least one group of the token's organisation. Someone in no group can do nothing. */
  val ownerInAnyGroup: Boolean,
)

interface PersonalAccessTokenApi {
  class InvalidExpiryException(message: String) : RuntimeException(message)
  class InvalidNameException(message: String) : RuntimeException(message)
  class NameInUseException : RuntimeException("an active token with this name already exists")
  class TooManyTokensException(max: Int) : RuntimeException("no more than $max active tokens are allowed")
  class NoGroupsException : RuntimeException("you are not in any group of this organisation, so a token could do nothing")
  class TokensDisabledException : RuntimeException("personal access tokens are turned off for this organisation")
  class UnknownScopeException(scopes: Set<String>) : RuntimeException("unknown scopes: ${scopes.sorted().joinToString(" ")}")
  class ScopeNotAllowedException(scopes: Set<String>) :
    RuntimeException("this organisation doesn't allow tokens with these scopes: ${scopes.sorted().joinToString(" ")}")
  class PasswordResetPendingException :
    RuntimeException("your password has been reset, so a token can't be created until you choose a new one")

  /**
   * Creates a token for [personId] in the current organisation and returns it with its value, the only time the value
   * is ever available.
   *
   * @param expiresAt defaults to a month from now, and may be at most a year from now
   */
  @Throws(
    InvalidExpiryException::class, InvalidNameException::class, NameInUseException::class,
    TooManyTokensException::class, NoGroupsException::class, TokensDisabledException::class,
    UnknownScopeException::class, ScopeNotAllowedException::class, PasswordResetPendingException::class
  )
  fun create(personId: UUID, name: String, scopes: Collection<String>, expiresAt: Instant?): CreatedPersonalAccessToken

  /**
   * Creates the token that creating or resetting an admin service account hands back: `full` scope, expiring a year
   * from now, the nearest the token rules come to the never-expiring token such an account used to have. Unlike
   * [create], the account may be in no group yet (it is created before it joins any): the token is refused until it
   * joins one.
   */
  @Throws(
    NameInUseException::class, TooManyTokensException::class, TokensDisabledException::class,
    ScopeNotAllowedException::class, NoGroupsException::class
  )
  fun createForAdminServiceAccount(personId: UUID, name: String): CreatedPersonalAccessToken =
    throw UnsupportedOperationException("admin service account tokens are not supported here")

  /**
   * Creates a token for the admin service account [personId], on behalf of an admin who may manage it: the token rules
   * of [create] (scopes, expiry, name), except that the account may be in no group yet, as with
   * [createForAdminServiceAccount]. Refused with [NoGroupsException] if [personId] isn't an active admin service account.
   *
   * @param expiresAt defaults to a month from now, and may be at most a year from now
   */
  @Throws(
    InvalidExpiryException::class, InvalidNameException::class, NameInUseException::class,
    TooManyTokensException::class, NoGroupsException::class, TokensDisabledException::class,
    UnknownScopeException::class, ScopeNotAllowedException::class
  )
  fun createForAdminServiceAccount(
    personId: UUID, name: String, scopes: Collection<String>, expiresAt: Instant?
  ): CreatedPersonalAccessToken =
    throw UnsupportedOperationException("admin service account tokens are not supported here")

  /**
   * A person's tokens in the current organisation, soonest to expire first.
   *
   * @param expiresWithinDays only active tokens that expire within this many days
   * @param includeExpired also expired and revoked tokens
   */
  fun list(personId: UUID, expiresWithinDays: Int?, includeExpired: Boolean): List<PersonalAccessToken>

  /** the people of the current organisation with active tokens (matching [expiresWithinDays]), by email */
  fun listOrganisation(expiresWithinDays: Int?, page: Int, pageSize: Int): PersonAccessTokensResult

  /**
   * Revokes one of [personId]'s tokens. Revoking a token that is already revoked changes nothing.
   *
   * @return false if the token isn't [personId]'s in the current organisation
   */
  fun revoke(personId: UUID, tokenId: UUID, whoRevoked: UUID?): Boolean

  /** revokes every active token of [personId] in the current organisation. Returns how many were revoked. */
  fun revokeAll(personId: UUID, whoRevoked: UUID?): Int

  /** the time tokens are revoked at now, so what is done alongside a revocation is stamped with the same clock */
  fun now(): Instant = Instant.now()

  /**
   * The active token this value belongs to, or null. Expects a value that has already passed the format check. Also
   * records that the token was used (at most once a minute, see `auth.session.last-seen-update-seconds`).
   */
  fun findActive(token: String, ipAddress: String?): ActivePersonalAccessToken?

  /**
   * The active legacy token this value belongs to, or null: a token an admin service account had before its tokens
   * became personal access tokens, moved by [migrateAdminServiceAccountLogins]. Such a token has no prefix or
   * checksum, so only its length tells it apart from a session. Records its use as [findActive] does.
   */
  fun findActiveLegacy(token: String, ipAddress: String?): ActivePersonalAccessToken? = null

  /**
   * Moves every admin service account token still kept as a login session into a legacy personal access token, so
   * existing automation keeps working, and deletes the sessions. The migration that asks for it runs it first, and
   * then it runs on every start, to move what a server from before the move added since (during a rolling upgrade,
   * or after a rollback): such a token comes from resetting the account, so the account's other tokens are revoked,
   * as a reset does. Each account is locked while it is moved, as a reset locks it. Joins the caller's transaction.
   *
   * @return how many tokens were moved
   */
  fun migrateAdminServiceAccountLogins(): Int = 0

  /** whether personal access tokens are turned on for [organisationId]. Cached briefly, as every token request asks. */
  fun isEnabled(organisationId: UUID?): Boolean

  /** [isEnabled] for the current organisation */
  fun isEnabledHere(): Boolean

  /**
   * The scopes [organisationId]'s members' tokens may hold (always including read). Every scope when the organisation
   * hasn't chosen. Cached briefly, like the switch.
   */
  fun allowedScopes(organisationId: UUID?): Set<String>

  /** [allowedScopes] for the current organisation */
  fun allowedScopesHere(): Set<String>

  /** forgets the cached organisation switches and allowed scopes, so a change made on this server applies straight away */
  fun forgetEnabled() {}

  /** whether [personId] is in at least one group of the current organisation */
  fun isInAnyGroup(personId: UUID): Boolean

  /**
   * Deletes the tokens, in every organisation, that expired or were revoked before [before]. Until then they stay
   * listed, as the record of who revoked what and when.
   *
   * At most [limit] are deleted in one call (and one statement), so a large backlog doesn't hold a long lock or fill
   * the transaction log: call again while it returns [limit]. A [limit] above 1000 is lowered to 1000, which keeps the
   * delete's IN list within every database's limit, so call again while it returns min([limit], 1000).
   *
   * @return how many were deleted
   */
  fun deleteEndedBefore(before: Instant, limit: Int): Int
}
