package io.featurehub.edge.client

import org.glassfish.grizzly.CloseListener
import org.glassfish.grizzly.http.server.HttpHandler
import org.glassfish.grizzly.http.server.HttpServer
import org.glassfish.grizzly.http.server.Request
import org.glassfish.grizzly.http.server.Response
import org.glassfish.jersey.internal.inject.InjectionManager
import spock.lang.Specification

import java.nio.charset.StandardCharsets
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Runs the watcher against a real Grizzly server and real sockets, rather than mocks, to show that turning reading back
 * on for a suspended response is what lets us notice the client going away.
 */
class ClientDisconnectWatcherGrizzlySpec extends Specification {
  HttpServer server
  int port
  // set by the handler for each request: what the test wants done with it once the response is suspended
  Closure<Void> onSuspended
  CountDownLatch suspended

  def setup() {
    suspended = new CountDownLatch(1)
    port = new ServerSocket(0).withCloseable { it.localPort }
    server = HttpServer.createSimpleServer(null, "localhost", port)
    server.serverConfiguration.addHttpHandler(new HttpHandler() {
      @Override
      void service(Request request, Response response) throws Exception {
        response.suspend()
        response.setContentType("text/event-stream")
        response.writer.write("event: ack\ndata: \"kwong\"\n\n")
        response.flush()
        onSuspended.call(request)
        suspended.countDown()
      }
    }, "/features")
    server.start()
  }

  def cleanup() {
    server?.shutdownNow()
  }

  private Socket openStream(String extraRequest = null) {
    def socket = new Socket("localhost", port)
    def request = "GET /features HTTP/1.1\r\nHost: localhost\r\nAccept: text/event-stream\r\n\r\n" + (extraRequest ?: "")
    socket.outputStream.write(request.getBytes(StandardCharsets.US_ASCII))
    socket.outputStream.flush()
    assert suspended.await(5, TimeUnit.SECONDS)
    return socket
  }

  private GrizzlyClientDisconnectWatcher watcherFor(Request request) {
    def injectionManager = Stub(InjectionManager) {
      getInstance(Request) >> request
    }
    return new GrizzlyClientDisconnectWatcher(injectionManager, Executors.newSingleThreadExecutor())
  }

  def "a real client closing its socket closes our side of the connection"() {
    given: "a client connection that tells us when it is closed"
      def closed = new CountDownLatch(1)
      def client = Mock(ClientConnection) {
        close(false) >> { closed.countDown() }
        registerEjection(_) >> UUID.randomUUID()
      }
    and: "the watcher watches each suspended response"
      onSuspended = { Request request -> watcherFor(request).watch(client) }
    when: "an SSE client connects and then goes away"
      def socket = openStream()
      socket.close()
    then: "we notice straight away"
      closed.await(5, TimeUnit.SECONDS)
  }

  def "without reading turned back on, Grizzly does not notice the client closing (why the watcher is needed)"() {
    given: "a plain close listener on the connection, as before this change"
      def noticed = new CountDownLatch(1)
      onSuspended = { Request request ->
        request.context.connection.addCloseListener({ c, t -> noticed.countDown() } as CloseListener)
      }
    when: "an SSE client connects and then goes away"
      def socket = openStream()
      socket.close()
    then: "nothing notices for as long as we wait"
      !noticed.await(2, TimeUnit.SECONDS)
  }

  def "a client that pipelines another request behind the stream does not get it served on the suspended connection"() {
    given: "a client connection that tells us when it is closed"
      def closed = new CountDownLatch(1)
      def client = Mock(ClientConnection) {
        close(false) >> { closed.countDown() }
        registerEjection(_) >> UUID.randomUUID()
      }
    and: "every request is watched"
      def requests = new java.util.concurrent.atomic.AtomicInteger()
      onSuspended = { Request request ->
        requests.incrementAndGet()
        watcherFor(request).watch(client)
      }
    when: "the client sends a second request on the same connection straight after the first"
      def socket = openStream("GET /features HTTP/1.1\r\nHost: localhost\r\n\r\n")
      socket.soTimeout = 2000
      def received = new ByteArrayOutputStream()
      def buffer = new byte[4096]
      try {
        int read
        while ((read = socket.inputStream.read(buffer)) > 0) {
          received.write(buffer, 0, read)
        }
      } catch (SocketTimeoutException ignored) {
      }
      socket.close()
    then: "only the first response is ever started, so the second is not interleaved into the stream"
      received.toString(StandardCharsets.US_ASCII.name()).count("HTTP/1.1 200") == 1
      requests.get() == 1
    and: "the client leaving is still noticed"
      closed.await(5, TimeUnit.SECONDS)
  }
}
