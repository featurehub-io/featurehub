package io.featurehub.mr.resources

import io.featurehub.db.api.NotificationApi
import io.featurehub.mr.auth.AuthManagerService
import io.featurehub.mr.model.Notification
import jakarta.ws.rs.NotFoundException
import jakarta.ws.rs.core.SecurityContext
import spock.lang.Specification

class NotificationResourceSpec extends Specification {
  AuthManagerService authManager
  NotificationApi api
  NotificationResource resource
  SecurityContext sc
  UUID ling = UUID.randomUUID()

  def setup() {
    authManager = Mock()
    api = Mock()
    sc = Mock()
    authManager.who(sc) >> ling
    resource = new NotificationResource(authManager, api)
  }

  def "the list and the count are the caller's own"() {
    given:
      def mine = new Notification().id(UUID.randomUUID()).code('token.expiring')
    when:
      def list = resource.listNotifications(sc)
      def count = resource.countNotifications(sc)
    then:
      1 * api.list(ling) >> [mine]
      1 * api.unreadCount(ling) >> 3
      list == [mine]
      count.unread == 3
  }

  def "marking a notification the caller can't see is a 404"() {
    given:
      def id = UUID.randomUUID()
    when:
      resource.markNotificationRead(id, sc)
    then:
      1 * api.markRead(ling, id) >> false
      thrown(NotFoundException)
    when:
      resource.dismissNotification(id, sc)
    then:
      1 * api.dismiss(ling, id) >> false
      thrown(NotFoundException)
  }

  def "marking one the caller can see changes only their read state"() {
    given:
      def id = UUID.randomUUID()
    when:
      resource.markNotificationRead(id, sc)
      resource.dismissNotification(id, sc)
    then:
      1 * api.markRead(ling, id) >> true
      1 * api.dismiss(ling, id) >> true
  }
}
