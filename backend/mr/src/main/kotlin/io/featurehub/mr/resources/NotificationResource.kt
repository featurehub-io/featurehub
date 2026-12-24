package io.featurehub.mr.resources

import io.featurehub.db.api.NotificationApi
import io.featurehub.mr.api.NotificationServiceDelegate
import io.featurehub.mr.auth.AuthManagerService
import io.featurehub.mr.model.Notification
import io.featurehub.mr.model.NotificationCount
import jakarta.inject.Inject
import jakarta.ws.rs.NotFoundException
import jakarta.ws.rs.core.SecurityContext
import java.util.*

/**
 * The caller's notifications. Reads are ordinary reads, so a token may call them within its scope; marking one read or
 * dismissed only changes the caller's own read state.
 */
class NotificationResource @Inject constructor(
  private val authManager: AuthManagerService,
  private val notificationApi: NotificationApi,
) : NotificationServiceDelegate {
  override fun listNotifications(securityContext: SecurityContext): List<Notification> =
    notificationApi.list(authManager.who(securityContext))

  override fun countNotifications(securityContext: SecurityContext): NotificationCount =
    NotificationCount().unread(notificationApi.unreadCount(authManager.who(securityContext)))

  override fun markNotificationRead(notificationId: UUID, securityContext: SecurityContext) {
    if (!notificationApi.markRead(authManager.who(securityContext), notificationId)) throw NotFoundException()
  }

  override fun dismissNotification(notificationId: UUID, securityContext: SecurityContext) {
    if (!notificationApi.dismiss(authManager.who(securityContext), notificationId)) throw NotFoundException()
  }
}
