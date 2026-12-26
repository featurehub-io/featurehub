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
  }

  override fun recordRequest(requestId: String, registrationId: String, expires: Instant) {
    removeExpired(Instant.now())
    DbSamlRequest(requestId, registrationId, expires).insert()
  }

  override fun answerRequest(requestId: String, registrationId: String, now: Instant): Boolean =
    // one conditional update, so two servers given the same response can't both accept it
    QDbSamlRequest().requestId.eq(requestId).registrationId.eq(registrationId)
      .whenAnswered.isNull.whenExpires.gt(now)
      .asUpdate().set("whenAnswered", now).update() == 1

  override fun recordAssertion(assertionId: String, expires: Instant, now: Instant): Boolean {
    removeExpired(now)
    return try {
      insertAlone(DbSamlAssertion(assertionId, expires))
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
    val requests = QDbSamlRequest().select(QDbSamlRequest.Alias.requestId).whenExpires.lt(now)
      .setMaxRows(EXPIRED_BATCH).findIds<String>()
    if (requests.isNotEmpty()) QDbSamlRequest().requestId.`in`(requests).delete()

    val assertions = QDbSamlAssertion().select(QDbSamlAssertion.Alias.assertionId).whenExpires.lt(now.minus(assertionMargin))
      .setMaxRows(EXPIRED_BATCH).findIds<String>()
    if (assertions.isNotEmpty()) QDbSamlAssertion().assertionId.`in`(assertions).delete()
  }
}
