package io.featurehub.db.scheduledrollout

import io.featurehub.db.api.OptimisticLockingException
import jakarta.persistence.OptimisticLockException
import java.sql.SQLException

private const val TRIES = 3

/** Tries [work], which is a whole transaction, again if someone else's change got in its way. */
internal fun <T> retryingConflicts(work: () -> T): T {
  for (attempt in 1 until TRIES) {
    try {
      return work()
    } catch (e: Exception) {
      if (!isConflict(e)) throw e
    }
  }
  return work()
}

/** whether it could work if it were tried again: something else changed the same thing first, or was changing it */
internal fun isConflict(e: Throwable): Boolean = generateSequence(e) { it.cause.takeIf { cause -> cause !== it } }.take(20).any {
  it is OptimisticLockingException || it is OptimisticLockException || it is io.ebean.AcquireLockException ||
    (it is SQLException && (it.sqlState in setOf("40001", "40P01", "55P03", "HYT00") || it.errorCode == ORACLE_DEADLOCK))
}

private const val ORACLE_DEADLOCK = 60
