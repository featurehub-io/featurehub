package io.featurehub.db.services

import io.ebean.DuplicateKeyException
import io.ebean.annotation.Transactional
import io.ebean.annotation.TxType
import io.featurehub.db.api.SamlReplayApi
import io.featurehub.db.model.DbSamlAssertion
import io.featurehub.db.model.DbSamlRequest
import io.featurehub.db.model.query.QDbSamlAssertion
import io.featurehub.db.model.query.QDbSamlRequest
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant

open class SamlReplaySqlApi : SamlReplayApi {
  companion object {
    private val log: Logger = LoggerFactory.getLogger(SamlReplaySqlApi::class.java)

    /** expired rows removed by each record, so the tables stay small without a job */
    const val EXPIRED_BATCH = 100

    /**
     * how long an assertion is kept past its expiry: rows are removed by the clock of whichever server records next,
     * and one whose clock is ahead mustn't forget an assertion another server would still accept
     */
    val assertionMargin: Duration = Duration.ofMinutes(5)

    /**
     * how long a request is kept past its expiry, for the same reason: a server whose clock is ahead mustn't remove a
     * request another server would still accept. It is still answered only before it expires
     */
    val requestMargin: Duration = assertionMargin

    /** the lengths of fh_saml_request.registration_id and fh_saml_assertion.assertion_id */
    const val REGISTRATION_ID_LENGTH = 100
    const val ASSERTION_ID_LENGTH = 400

    /**
     * A value as it is kept in a column of [length]: as it is if it fits, otherwise as its SHA-256. A provider's name
     * has no length limit, and an assertion's id is the provider's choice, so neither may fail a login for its length.
     */
    @JvmStatic
    fun keyOf(value: String, length: Int): String {
      if (value.length <= length) return value

      val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
      return "sha256:" + digest.joinToString("") { "%02x".format(it) }
    }
  }

  override fun recordRequest(requestId: String, registrationId: String, expires: Instant) {
    removeExpired(Instant.now())
    DbSamlRequest(requestId, keyOf(registrationId, REGISTRATION_ID_LENGTH), expires).insert()
  }

  override fun answerRequest(requestId: String, registrationId: String, now: Instant): Boolean =
    // one conditional update, so two servers given the same response can't both accept it
    QDbSamlRequest().requestId.eq(requestId).registrationId.eq(keyOf(registrationId, REGISTRATION_ID_LENGTH))
      .whenAnswered.isNull.whenExpires.gt(now)
      .asUpdate().set("whenAnswered", now).update() == 1

  override fun recordAssertion(assertionId: String, expires: Instant, now: Instant): Boolean {
    removeExpired(now)
    return try {
      insertAlone(DbSamlAssertion(keyOf(assertionId, ASSERTION_ID_LENGTH), expires))
      true
    } catch (e: DuplicateKeyException) {
      false
    }
  }

  /** in its own transaction: on PostgreSQL a duplicate key aborts the whole transaction it is in */
  @Transactional(type = TxType.REQUIRES_NEW)
  protected open fun insertAlone(assertion: DbSamlAssertion) {
    assertion.insert()
  }

  /** housekeeping: it must never decide whether a login succeeds, so a failure is logged and the next record tries again */
  private fun removeExpired(now: Instant) {
    try {
      deleteExpired(now)
    } catch (e: Exception) {
      log.warn("unable to remove expired SAML requests and assertions, the next login will try again", e)
    }
  }

  /** in its own transaction, so a failure (a deadlock between two servers) doesn't spoil the one the login is in */
  @Transactional(type = TxType.REQUIRES_NEW)
  protected open fun deleteExpired(now: Instant) {
    val requests = QDbSamlRequest().select(QDbSamlRequest.Alias.requestId).whenExpires.lt(now.minus(requestMargin))
      .setMaxRows(EXPIRED_BATCH).findIds<String>()
    if (requests.isNotEmpty()) QDbSamlRequest().requestId.`in`(requests).delete()

    val assertions = QDbSamlAssertion().select(QDbSamlAssertion.Alias.assertionId).whenExpires.lt(now.minus(assertionMargin))
      .setMaxRows(EXPIRED_BATCH).findIds<String>()
    if (assertions.isNotEmpty()) QDbSamlAssertion().assertionId.`in`(assertions).delete()
  }
}
