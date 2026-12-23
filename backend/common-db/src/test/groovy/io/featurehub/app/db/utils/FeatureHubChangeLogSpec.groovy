package io.featurehub.app.db.utils

import cd.connect.context.ConnectContext
import io.ebean.event.changelog.ChangeSet
import spock.lang.Specification

class FeatureHubChangeLogSpec extends Specification {
  def cleanup() {
    ConnectContext.clear()
  }

  def "a change a person made records who they are"() {
    given:
      ConnectContext.set("user", [id: 'b4b8bc1c-ling', email: 'lingling@kwongpastry.example'])
      def changeSet = new ChangeSet('txn-1', 1)
    when:
      new FeatureHubChangeLog().prepare(changeSet)
    then:
      changeSet.userId == 'b4b8bc1c-ling'
      changeSet.userContext == [email: 'lingling@kwongpastry.example']
  }

  def "a change an identity provider made through SCIM records the token that made it"() {
    given:
      ConnectContext.set("user", [scim: '7d1c0e55-orm'])
      def changeSet = new ChangeSet('txn-2', 1)
    when:
      new FeatureHubChangeLog().prepare(changeSet)
    then:
      changeSet.userId == null
      changeSet.userContext == [scim: '7d1c0e55-orm']
  }
}
