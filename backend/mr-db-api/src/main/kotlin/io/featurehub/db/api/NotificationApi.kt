package io.featurehub.db.api

import io.featurehub.mr.model.Notification
import io.featurehub.mr.model.NotificationSeverity
import java.time.Instant
import java.util.*

/**
 * Notifications the admin app shows (see the Notification model). They are written by producers, such as the job that
 * warns about tokens about to expire, and read by the people they are addressed to.
 */
interface NotificationApi {
  /** the caller's open notifications, newest first, leaving out the ones they dismissed */
  fun list(personId: UUID): List<Notification>

  /** how many of the caller's open notifications they haven't read or dismissed */
  fun unreadCount(personId: UUID): Int

  /** @return false when the notification isn't open or isn't addressed to the person */
  fun markRead(personId: UUID, notificationId: UUID): Boolean

  /** @return false when the notification isn't open or isn't addressed to the person */
  fun dismiss(personId: UUID, notificationId: UUID): Boolean

  /** resolves the open notifications about these tokens; call it where the tokens are revoked */
  fun resolveForTokens(tokenIds: Collection<UUID>)

  /** resolves the open notifications about every token of this person; call it where they are all revoked */
  fun resolveForTokensOf(personId: UUID)

  /**
   * Writes the notifications for tokens about to expire, or that have expired, and resolves those about tokens that
   * no longer need attention. Safe to run again, and on several servers at once.
   *
   * @return how many notifications were written
   */
  fun produceTokenExpiryNotifications(now: Instant): Int

  /** deletes notifications resolved before this, with their read state. @return how many */
  fun deleteResolvedBefore(before: Instant, limit: Int): Int

  /**
   * Takes or renews the lease on a job, so only one server runs it at a time.
   * @return true when this holder has the lease until `until`
   */
  fun takeLease(jobName: String, holder: String, now: Instant, until: Instant): Boolean

  /** Ends this holder's lease on a job now, so another server needn't wait for it to run out. Another's is left alone. */
  fun releaseLease(jobName: String, holder: String, now: Instant)

  /**
   * Writes a notice about [subjectId], in the caller's transaction, to the person [personId] (left out when null,
   * archived, a service account or in none of the portfolio's groups), to the admins of the portfolio [portfolioId] and to the superadmins of the
   * organisation [organizationId]. A recipient already sent the notice with this [keyPrefix] isn't sent it again.
   *
   * @return how many notices were written
   */
  fun notifyPersonAndAdmins(
    organizationId: UUID, portfolioId: UUID, personId: UUID?, code: String, severity: NotificationSeverity,
    subjectType: String, subjectId: UUID, keyPrefix: String, params: Map<String, String>
  ): Int
}
