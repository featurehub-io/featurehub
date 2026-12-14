package io.featurehub.edge.client

import org.glassfish.grizzly.CloseListener
import org.glassfish.grizzly.CloseType
import org.glassfish.grizzly.Connection
import org.glassfish.grizzly.IOEvent
import org.glassfish.grizzly.filterchain.FilterChainContext
import org.glassfish.grizzly.http.Protocol
import org.glassfish.grizzly.http.server.Request
import org.glassfish.jersey.internal.inject.InjectionManager
import spock.lang.Specification

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class ClientDisconnectWatcherSpec extends Specification {
  InjectionManager injectionManager
  Request request
  FilterChainContext context
  Connection connection
  ClientConnection client
  GrizzlyClientDisconnectWatcher watcher

  def setup() {
    injectionManager = Mock()
    request = Mock()
    context = Mock()
    connection = Mock()
    client = Mock()
    watcher = new GrizzlyClientDisconnectWatcher(injectionManager)

    injectionManager.getInstance(Request) >> request
    request.getContext() >> context
    context.getConnection() >> connection
  }

  def "an HTTP/1.1 client going away closes our side of the connection"() {
    given:
      request.getProtocol() >> Protocol.HTTP_1_1
      CloseListener listener = null
      def closed = new CountDownLatch(1)
    when:
      watcher.watch(client)
    then: "reading is turned back on so Grizzly sees the client close"
      1 * connection.addCloseListener(_ as CloseListener) >> { args -> listener = args[0] }
      1 * connection.enableIOEvent(IOEvent.READ)
    when: "the client disconnects"
      listener.onClosed(connection, CloseType.REMOTELY)
      closed.await(5, TimeUnit.SECONDS)
    then:
      1 * client.close(false) >> { closed.countDown() }
  }

  def "on HTTP/2 the shared connection is watched but its reading is left alone"() {
    given:
      request.getProtocol() >> Protocol.HTTP_2_0
    when:
      watcher.watch(client)
    then:
      1 * connection.addCloseListener(_ as CloseListener)
      0 * connection.enableIOEvent(_)
  }

  def "once our side closes, the listener is removed so a reused connection does not hold the client"() {
    given:
      request.getProtocol() >> Protocol.HTTP_1_1
      EjectHandler eject = null
      CloseListener listener = null
      connection.addCloseListener(_ as CloseListener) >> { args -> listener = args[0] }
    when:
      watcher.watch(client)
    then:
      1 * client.registerEjection(_) >> { args -> eject = args[0]; UUID.randomUUID() }
    when:
      eject.eject(client)
    then:
      1 * connection.removeCloseListener({ it.is(listener) })
  }

  def "when not running in Grizzly nothing is watched"() {
    given:
      def notGrizzly = Mock(InjectionManager) {
        getInstance(Request) >> { throw new IllegalStateException("no grizzly here, only tofu") }
      }
    when:
      new GrizzlyClientDisconnectWatcher(notGrizzly).watch(client)
    then:
      0 * client.registerEjection(_)
      noExceptionThrown()
  }

  def "a client that has already closed has its listener added and then removed, not left on the connection"() {
    given: "the client closed before we started watching (e.g. a fast unknown-key answer)"
      request.getProtocol() >> Protocol.HTTP_1_1
      CloseListener listener = null
    when:
      watcher.watch(client)
    then: "the listener is added first"
      1 * connection.addCloseListener(_ as CloseListener) >> { args -> listener = args[0] }
    then: "registering for ejection ejects straight away"
      1 * client.registerEjection(_) >> { args -> args[0].eject(client); UUID.randomUUID() }
    then: "which removes the listener that was added"
      1 * connection.removeCloseListener({ it.is(listener) })
  }
}
