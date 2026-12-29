package io.featurehub.db.services

import io.ebean.DB
import io.ebean.Transaction
import io.ebean.TransactionCallbackAdapter

/**
 * Runs something once the change it is about is committed, and not at all if it isn't.
 */
object AfterCommit {
  /**
   * Runs [task] on this thread when the current transaction commits, and never if it rolls back. With no transaction
   * open there is nothing to wait for, so it is run now.
   *
   * It waits for whatever transaction is open on this thread, so only use it for something changed in that one.
   */
  fun run(task: () -> Unit) {
    // declared nullable: ebean marks it non-null, but it returns null when there is no current transaction
    val txn: Transaction? = DB.currentTransaction()

    if (txn != null && txn.isActive) {
      txn.register(object : TransactionCallbackAdapter() {
        override fun postCommit() = task()
      })
    } else {
      task()
    }
  }
}
