package io.featurehub.publish

import io.featurehub.events.EventingConnection
import io.nats.client.ConnectionListener
import spock.lang.Specification

/**
 * Only losing the NATS connection is a disconnect. Dacha2 drops its whole cache when the connection comes back after
 * one, so informational events (a server discovered, a server about to go away) must not count as disconnects.
 */
class NATSConnectionSourceSpec extends Specification {
  def "NATS connection events map to connection changes only when the connection changes"() {
    expect:
      NATSConnectionSource.statusFor(event) == expected
    where:
      event                                         || expected
      ConnectionListener.Events.CONNECTED           || EventingConnection.ConnectionStatus.CONNECTED
      ConnectionListener.Events.RECONNECTED         || EventingConnection.ConnectionStatus.CONNECTED
      ConnectionListener.Events.RESUBSCRIBED        || EventingConnection.ConnectionStatus.CONNECTED
      ConnectionListener.Events.DISCONNECTED        || EventingConnection.ConnectionStatus.DISCONNECTED
      ConnectionListener.Events.CLOSED              || EventingConnection.ConnectionStatus.DISCONNECTED
      ConnectionListener.Events.DISCOVERED_SERVERS  || null
      ConnectionListener.Events.LAME_DUCK           || null
      null                                          || null
  }

  def "every other NATS event leaves the connection as it is"() {
    given:
      def changes = [ConnectionListener.Events.CONNECTED, ConnectionListener.Events.RECONNECTED,
                     ConnectionListener.Events.RESUBSCRIBED, ConnectionListener.Events.DISCONNECTED,
                     ConnectionListener.Events.CLOSED]
    expect:
      ConnectionListener.Events.values().findAll { !(it in changes) }.every { NATSConnectionSource.statusFor(it) == null }
  }
}
