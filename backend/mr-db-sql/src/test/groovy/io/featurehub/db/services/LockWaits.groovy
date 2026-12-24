package io.featurehub.db.services

import io.ebean.Database

/**
 * Races a change against the locks the caller's open transaction holds. The change runs in a thread of its own, and is
 * said to have waited only if H2 shows its session blocked by the caller's: a change that is merely slow, or that starts
 * late, doesn't count, and one that has yet to reach the lock is given time to.
 */
class LockWaits {
  /** how long the change is given to block on, or finish without, the caller's locks */
  static final long GIVE_UP_MS = 10000

  /**
   * runs [change] in another thread while [db]'s current transaction is open, then commits that transaction:
   * `waited` is whether the change was seen blocked on it, `value` or `error` what the change gave. It is blocked by any
   * lock that transaction holds, so what the change then did needs checking too.
   */
  static Map race(Database db, Closure change) {
    def holder = sessionId(db)
    // both threads write to it
    def result = Collections.synchronizedMap([waited: false] as Map<String, Object>)
    def other = Thread.start {
      try {
        result.value = change()
      } catch (Throwable t) {
        result.error = t
      }
    }
    def giveUp = System.currentTimeMillis() + GIVE_UP_MS
    while (other.isAlive() && System.currentTimeMillis() < giveUp) {
      if (blockedBy(db, holder)) {
        result.waited = true
        break
      }
      Thread.sleep(10)
    }
    db.currentTransaction()?.commitAndContinue()
    other.join(GIVE_UP_MS)
    assert !other.isAlive()
    return result
  }

  static int sessionId(Database db) {
    return db.sqlQuery('select session_id() as id').findOne().getInteger('id')
  }

  /** whether any session is waiting for a lock [holder]'s session holds */
  static boolean blockedBy(Database db, int holder) {
    return db.sqlQuery('select count(*) as waiting from information_schema.sessions where blocker_id = :holder')
      .setParameter('holder', holder).findOne().getInteger('waiting') > 0
  }
}
