package io.featurehub.db.services

import io.ebean.Database
import io.ebean.annotation.Transactional
import io.featurehub.db.api.*
import io.featurehub.db.model.DbLogin
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.query.QDbLogin
import io.featurehub.db.model.query.QDbPerson
import io.featurehub.db.api.McpEndReason
import io.featurehub.db.model.query.QDbMcpSession
import io.featurehub.db.model.query.QDbPersonalAccessToken
import io.featurehub.db.password.PasswordSalter
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.PersonId
import io.featurehub.mr.model.PersonType
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.slf4j.LoggerFactory
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.time.LocalDateTime
import java.util.*

/**
 * Salting should be at the layer above this one as otherwise it would need to be re-implemented for
 * every database layer.
 */
@Singleton
class AuthenticationSqlApi @Inject constructor(private val convertUtils: Conversions) :
  AuthenticationApi, SessionApi {
  private val passwordSalter = PasswordSalter()

  // writes a session's last seen time at most once a minute, rather than on every request
  var lastSeenUpdater = SessionLastSeenUpdater()
  override fun login(email: String, password: String): Person? = loginWithFingerprint(email, password)?.person

  override fun loginWithFingerprint(email: String, password: String): PasswordLogin? {
    // locked, so that a login while their password is being reset (or they are being archived) waits for that, and is
    // checked against what it leaves. From the main database: outside a transaction this would go to the read replica
    // when there is one, and a replica refuses to lock anything
    return QDbPerson().email
      .eq(email.trim().lowercase(Locale.ROOT)).personType.eq(PersonType.PERSON).whenArchived.isNull()
      .usingMaster().forUpdate().findOne()?.let { p: DbPerson ->
        // the form of the password that matched: an old hash was made from it trimmed, so it may not be what was typed
        val matched = passwordSalter.matchingPassword(password, p.password, p.passwordAlgorithm)
        if (matched != null) {
          updateLastAuthenticated(p, Instant.now())

          // update the password algorithm for their password if it is "old" now we know their password
          if (p.passwordAlgorithm != DbPerson.DEFAULT_PASSWORD_ALGORITHM) {
            log.info(
              "password: password for {} using old algorithm {}, replacing with {}", email,
              p.passwordAlgorithm, DbPerson.DEFAULT_PASSWORD_ALGORITHM
            )
            p.password = passwordSalter.saltAnyPassword(matched, DbPerson.DEFAULT_PASSWORD_ALGORITHM)
            p.passwordAlgorithm = DbPerson.DEFAULT_PASSWORD_ALGORITHM
            updateUser(p)
          }
          PasswordLogin(convertUtils
            .toPerson(p, Opts.opts(FillOpts.Groups, FillOpts.Acls))!!
            .passwordRequiresReset(p.isPasswordRequiresReset), fingerprint(p))
        } else {
          null
        }
      }
  }

  override fun passwordUnchanged(personId: UUID, fingerprint: String): Boolean {
    // locked and from the main database, as login reads them
    val p = QDbPerson().id.eq(personId).personType.eq(PersonType.PERSON).whenArchived.isNull()
      .usingMaster().forUpdate().findOne() ?: return false
    return !p.isPasswordRequiresReset && fingerprint(p) == fingerprint
  }

  /**
   * Changes whenever the stored password does, including an old algorithm's hash being replaced (which login does
   * before taking it). A digest, so neither the password nor its hash leaves this class.
   */
  private fun fingerprint(p: DbPerson): String =
    MessageDigest.getInstance("SHA-256").digest("${p.passwordAlgorithm}:${p.password}".toByteArray(Charsets.UTF_8))
      .joinToString("") { "%02x".format(it) }

  /**
   * Only this column, without the person's version: saving the whole person made two logins at the same time (two
   * tabs, a script) conflict on its version, and the one that lost failed with a 500.
   */
  fun updateLastAuthenticated(p: DbPerson, whenLastAuthenticated: Instant?) {
    QDbPerson().id.eq(p.id)
      .asUpdate()
      .set("whenLastAuthenticated", whenLastAuthenticated)
      .update()
    p.whenLastAuthenticated = whenLastAuthenticated
  }

  override fun register(name: String?, email: String, password: String?, opts: Opts?): Person? {
    return QDbPerson().email
      .eq(email.trim().lowercase(Locale.ROOT))
      .findOne()?.let { person: DbPerson ->
        if (person.token == null) {
          return@let null
        }

        // its ok password is null
        val saltedPassword = passwordSalter.saltAnyPassword(password, DbPerson.DEFAULT_PASSWORD_ALGORITHM)
        if (saltedPassword == null && password != null) {
          return@let null
        }
        person.name = name
        person.password = saltedPassword
        person.passwordAlgorithm = DbPerson.DEFAULT_PASSWORD_ALGORITHM
        person.token = null
        person.tokenExpiry = null
        person.whenLastAuthenticated = Instant.now()
        updateUser(person)

        convertUtils.toPerson(person, opts ?: Opts.opts(FillOpts.Groups, FillOpts.Acls))
      }
  }

  /**
   * Someone else (an admin) gives this person a temporary password they must replace. That is how a compromised
   * account is stopped, so it also ends the person's login sessions and revokes their active personal access tokens,
   * in the same transaction (recording who revoked the tokens): refusing them only while the reset is pending isn't
   * enough, as they would work again once the person chose a new password.
   */
  @Transactional
  override fun resetPassword(id: UUID, password: String, changedBy: UUID, reactivate: Boolean): Person? {
    // both, in id order, before either is read: saving the person locks the admin too (who changed them), and a change to
    // a directory group they are both in locks them in that order
    ScimMembership.lockPeople(listOf(id, changedBy))
    val whoChanged = convertUtils.byPerson(changedBy) ?: return null
    val person = convertUtils.byPerson(id) ?: return null
    if (person.id != whoChanged.id && person.personType == PersonType.PERSON) {
      return passwordSalter
        .saltPassword(password, DbPerson.DEFAULT_PASSWORD_ALGORITHM)
        .map { saltedPassword: String? ->
          person.password = saltedPassword
          person.isPasswordRequiresReset = true
          person.passwordAlgorithm = DbPerson.DEFAULT_PASSWORD_ALGORITHM
          person.whoChanged = whoChanged
          person.whenLastAuthenticated = Instant.now()
          if (reactivate) {
            person.whenArchived = null
          }
          updateUser(person)

          // only the active ones, in every organisation (the password isn't per organisation): an expired token
          // keeps its history as it was, as with revokeAll
          val now = Instant.now()
          val active = QDbPersonalAccessToken().select(QDbPersonalAccessToken.Alias.id)
            .person.id.eq(person.id).whenRevoked.isNull.whenExpires.gt(now).forUpdate().findIds<UUID>()
          val revoked = active.chunked(NotificationSqlApi.MAX_BATCH).sumOf { batch ->
            QDbPersonalAccessToken().id.`in`(batch).whenRevoked.isNull
              .asUpdate()
              .set("whenRevoked", now)
              .set("whoRevoked", whoChanged.id)
              .update()
          }
          if (revoked > 0) {
            // only the notices about the tokens revoked here: one about a token that had already expired stays, as
            // revokeAll leaves it
            NotificationSqlApi.resolveTokenNotifications(active, now)
            log.info("personal access token: {} active tokens of {} revoked by {} resetting their password",
              revoked, id, whoChanged.id)
          }

          // an approval page opened with the old password can't approve anything, and a code from it can't be exchanged
          // for a connection, even once the new password is chosen
          McpAuthorisationSqlApi.endSignInsOf(person.id, now)
          // an AI assistant connected with the old password must be connected again with the new one
          val mcpSessions = QDbMcpSession().person.id.eq(person.id).whenRevoked.isNull.asUpdate()
            .set("whenRevoked", now)
            .set("whoRevoked", whoChanged.id)
            .set("revokeReason", McpEndReason.USER_DISABLED.name)
            .update()
          if (mcpSessions > 0) {
            log.info("{} AI assistant connections of {} ended by {} resetting their password", mcpSessions, id,
              whoChanged.id)
          }

          // as archiving a person does: a stolen session must not come back once the new password is set
          val sessions = QDbLogin().person.id.eq(person.id).delete()
          if (sessions > 0) {
            log.info("{} login sessions of {} ended by {} resetting their password", sessions, id, whoChanged.id)
          }

          log.debug("reset user {} password", id)
          convertUtils.toPerson(person)
        }
        .orElse(null)
    }
    return null
  }

  @Transactional
  private fun updateUser(person: DbPerson) {
    person.save()
  }

  override fun replaceTemporaryPassword(pId: UUID, password: String): Person? {
    val person = convertUtils.byPerson(pId) ?: return null
    return if (person.isPasswordRequiresReset && person.personType == PersonType.PERSON) {
      passwordSalter
        .saltPassword(password, DbPerson.DEFAULT_PASSWORD_ALGORITHM)
        .map { saltedPassword: String? ->
          person.password = saltedPassword
          person.passwordAlgorithm = DbPerson.DEFAULT_PASSWORD_ALGORITHM
          person.isPasswordRequiresReset = false
          person.whoChanged = null
          updateUser(person)
          convertUtils.toPerson(person, Opts.empty())
        }
        .orElse(null)
    } else null
  }

  override fun changePassword(id: UUID, oldPassword: String, newPassword: String): Person? {
    val person = convertUtils.byPerson(id) ?: return null
    return if (person.personType == PersonType.PERSON && person.password != null && passwordSalter.validatePassword(
        oldPassword, person.password, person.passwordAlgorithm
      )
    ) {
      passwordSalter
        .saltPassword(newPassword, DbPerson.DEFAULT_PASSWORD_ALGORITHM)
        .map { saltedPassword: String? ->
          person.password = saltedPassword
          person.passwordAlgorithm = DbPerson.DEFAULT_PASSWORD_ALGORITHM
          person.isPasswordRequiresReset = false
          person.whoChanged = null
          updateUser(person)
          convertUtils.toPerson(person, Opts.empty())
        }
        .orElse(null)
    } else null
  }

  override fun getPersonByToken(token: String): Person? {
    return convertUtils.toPerson(QDbPerson().token.eq(token).findOne(), Opts.empty())
  }

  override fun findSession(token: String): DBLoginSession? {
    // only a person has sessions. An admin service account's tokens are personal access tokens: one still kept here
    // (from before they were) must not be accepted as a session, as that would skip every rule a token is held to
    // (a legacy token is looked up as a token instead, see TokenAuthenticator)
    // severely limit the data for person
    return QDbLogin().token
      .eq(token)
      .person.personType.eq(PersonType.PERSON)
      .person
      .fetch(
        QDbPerson.Alias.id,
        QDbPerson.Alias.passwordRequiresReset,
        QDbPerson.Alias.email,
        QDbPerson.Alias.personType
      )
      .findOne()?.let { login ->
      val lastSeen = login.lastSeen
      lastSeenUpdater.seen(token, lastSeen)
      return DBLoginSession(
        Person()
          .passwordRequiresReset(login.person.isPasswordRequiresReset)
          .email(login.person.email)
          .personType(login.person.personType)
          .id(PersonId().id(login.person.id)),
        token,
        lastSeen
      )
    }
  }

  override fun createSession(session: DBLoginSession): DBLoginSession? {
    Conversions.nonNullPerson(session.person)

    // we cannot create sessions for non-persons
    if (session.person.personType != PersonType.PERSON) {
      return null
    }
    val login = DbLogin.Builder()
      .lastSeen(session.lastSeen)
      .token(session.token)
      .person(convertUtils.byPerson(session.person))
      .build()
    if (login.person != null) {
      login.save()
      return session
    }
    return null
  }

  override fun invalidateSession(sessionToken: String) {
    QDbLogin().token.eq(sessionToken).delete()
  }

  override fun resetExpiredRegistrationToken(email: String): String? {
    val person = QDbPerson().email.eq(email.trim().lowercase(Locale.ROOT)).personType.eq(PersonType.PERSON).findOne()
    if (person != null && person.token != null) {
      person.token = UUID.randomUUID().toString()
      person.tokenExpiry = LocalDateTime.now().plusDays(7)
      person.save()
      return person.token
    }
    return null
  }

  override fun updateLastAuthenticated(id: UUID) {
    val person = QDbPerson().id.eq(id).findOne()
    if (person != null) {
      updateLastAuthenticated(person, Instant.now())
    }
  }

  override fun clearPasswordResetAfterSsoLogin(id: UUID, scramblePassword: Boolean): Boolean {
    val person = QDbPerson().id.eq(id).personType.eq(PersonType.PERSON).findOne() ?: return false
    if (!person.isPasswordRequiresReset) {
      return false
    }

    person.isPasswordRequiresReset = false
    person.whoChanged = null
    if (scramblePassword) {
      person.password = passwordSalter.saltAnyPassword(randomPassword(), DbPerson.DEFAULT_PASSWORD_ALGORITHM)
      person.passwordAlgorithm = DbPerson.DEFAULT_PASSWORD_ALGORITHM
    }
    updateUser(person)
    log.info("sso: cleared password reset for {} (password scrambled: {})", id, scramblePassword)
    return true
  }

  private fun randomPassword(): String {
    val bytes = ByteArray(48)
    secureRandom.nextBytes(bytes)
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
  }

  companion object {
    private val log = LoggerFactory.getLogger(AuthenticationSqlApi::class.java)
    private val secureRandom = SecureRandom()
  }
}
