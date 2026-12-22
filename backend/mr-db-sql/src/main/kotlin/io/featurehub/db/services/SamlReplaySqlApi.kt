package io.featurehub.db.services

import io.ebean.DuplicateKeyException
import io.ebean.annotation.Transactional
import io.ebean.annotation.TxType
import io.featurehub.db.api.SamlReplayApi
import io.featurehub.db.model.DbSamlAssertion
import io.featurehub.db.model.DbSamlRequest
import io.featurehub.db.model.query.QDbSamlAssertion
import io.featurehub.db.model.query.QDbSamlRequest
import java.time.Instant

open class SamlReplaySqlApi : SamlReplayApi {
  companion object {
    /** expired rows removed by each record, so the tables stay small without a job */
    const val EXPIRED_BATCH = 100
  }

  override fun recordRequest(requestId: String, registrationId: String, expires: Instant) {
    deleteExpired(Instant.now())
    DbSamlRequest(requestId, registrationId, expires).insert()
  }

  override fun answerRequest(requestId: String, registrationId: String, now: Instant): Boolean =
    // one conditional update, so two servers given the same response can't both accept it
    QDbSamlRequest().requestId.eq(requestId).registrationId.eq(registrationId)
      .whenAnswered.isNull.whenExpires.gt(now)
      .asUpdate().set("whenAnswered", now).update() == 1

  override fun recordAssertion(assertionId: String, expires: Instant, now: Instant): Boolean {
    deleteExpired(now)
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

  private fun deleteExpired(now: Instant) {
    val requests = QDbSamlRequest().select(QDbSamlRequest.Alias.requestId).whenExpires.lt(now)
      .setMaxRows(EXPIRED_BATCH).findIds<String>()
    if (requests.isNotEmpty()) QDbSamlRequest().requestId.`in`(requests).delete()

    val assertions = QDbSamlAssertion().select(QDbSamlAssertion.Alias.assertionId).whenExpires.lt(now)
      .setMaxRows(EXPIRED_BATCH).findIds<String>()
    if (assertions.isNotEmpty()) QDbSamlAssertion().assertionId.`in`(assertions).delete()
  }
}
