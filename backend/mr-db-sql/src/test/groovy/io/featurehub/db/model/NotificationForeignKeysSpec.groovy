package io.featurehub.db.model

import jakarta.persistence.JoinColumn
import org.w3c.dom.Element
import spock.lang.Specification

import javax.xml.parsers.DocumentBuilderFactory

/**
 * The foreign keys an entity names must be the ones its migration made, or the next generated migration drops and
 * adds them again.
 */
class NotificationForeignKeysSpec extends Specification {
  def "the notification read state names its foreign keys as the 1.45 migration does"() {
    given:
      def doc = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        .parse(new File('../mr-db-ebean/src/main/resources/dbmigration/model/1.45__notifications.model.xml'))
      def tables = doc.getElementsByTagName('createTable')
      def table = (0..<tables.length).collect { tables.item(it) as Element }.find { it.getAttribute('name') == 'fh_notification_read' }
      def columns = table.getElementsByTagName('column')
      def migrated = (0..<columns.length).collect { columns.item(it) as Element }
        .findAll { it.getAttribute('foreignKeyName') }
        .collectEntries { [it.getAttribute('name'), it.getAttribute('foreignKeyName')] }
    expect:
      migrated.size() == 2
      ['notification', 'person'].collectEntries { field ->
        def join = DbNotificationRead.getDeclaredField(field).getAnnotation(JoinColumn)
        [join.name(), join.foreignKey().name()]
      } == migrated
  }
}
