package io.featurehub.jersey

import cd.connect.app.config.ThreadLocalConfigurationSource
import com.sun.management.HotSpotDiagnosticMXBean
import groovy.json.JsonSlurper
import io.featurehub.lifecycle.ApplicationLifecycleManager
import io.featurehub.lifecycle.LifecycleListeners
import io.featurehub.lifecycle.LifecycleStatus
import io.featurehub.lifecycle.LifecycleShutdown
import io.featurehub.lifecycle.LifecycleStarted
import io.prometheus.client.CollectorRegistry
import jakarta.ws.rs.GET
import jakarta.ws.rs.Path
import jakarta.ws.rs.container.AsyncResponse
import jakarta.ws.rs.container.Suspended
import org.glassfish.jersey.server.ManagedAsync
import org.glassfish.jersey.server.ResourceConfig
import spock.lang.Specification
import spock.util.concurrent.PollingConditions

import java.lang.management.ManagementFactory
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class FeatureHubJerseyHostSpec extends Specification {
  @Path("/info/kwong-pastry")
  static class BlockingResource {
    static CountDownLatch entered
    static CountDownLatch release
    static List<Boolean> virtual = new CopyOnWriteArrayList<>()

    @GET
    String bake() {
      virtual.add(Thread.currentThread().isVirtual())
      entered.countDown()
      release.await(20, TimeUnit.SECONDS)
      return "char-siu"
    }
  }

  @Path("/info/isaan")
  static class ManagedAsyncResource {
    @GET
    @ManagedAsync
    void thread(@Suspended AsyncResponse response) {
      response.resume("${Thread.currentThread().isVirtual()} ${Thread.currentThread().name}".toString())
    }
  }

  @Path("/.well-known/{rest: .+}")
  static class WellKnownResource {
    @GET
    String where(@jakarta.ws.rs.core.Context jakarta.ws.rs.core.UriInfo uriInfo) {
      return "${uriInfo.baseUri.rawPath} ${uriInfo.path}".toString()
    }
  }

  static class CharSiuOven implements LifecycleStarted, LifecycleShutdown {
    static List<CharSiuOven> created = new CopyOnWriteArrayList<>()
    static List<String> events = new CopyOnWriteArrayList<>()

    CharSiuOven() { created.add(this) }

    void started() { events.add("started") }

    void shutdown() { events.add("shutdown") }
  }

  @Path("/info/char-siu")
  static class SlowRoastResource {
    static CountDownLatch entered

    @GET
    String roast() {
      entered.countDown()
      Thread.sleep(500)
      CharSiuOven.events.add("served")
      return "char-siu"
    }
  }

  FeatureHubJerseyHost host
  int port

  def cleanup() {
    host?.stop()
    host?.stop() // stopping twice does nothing
    if (host) {
      // the gauge forgets the listener once it has stopped
      assert workerThreads(port) == null
    }
  }

  // the clients keep their connections open, and stopping waits up to the grace period for them
  static FeatureHubJerseyHost makeHost(Class<?> resource) {
    makeHost(new ResourceConfig(resource))
  }

  static FeatureHubJerseyHost makeHost(ResourceConfig config) {
    def h = new FeatureHubJerseyHost(config)
    h.gracePeriod = 1
    return h
  }

  static int freePort() {
    new ServerSocket(0).withCloseable { it.localPort }
  }

  static Double workerThreads(int port) {
    CollectorRegistry.defaultRegistry.getSampleValue("grizzly_worker_threads",
      ["port"] as String[], [port.toString()] as String[])
  }

  /** What each of Grizzly's worker threads is doing. They are virtual, so only a thread dump lists them. */
  static String workerStacks() {
    def file = File.createTempFile("grizzly-workers", ".json")
    file.delete()
    try {
      ManagementFactory.getPlatformMXBean(HotSpotDiagnosticMXBean)
        .dumpThreads(file.path, HotSpotDiagnosticMXBean.ThreadDumpFormat.JSON)
      def dump = new JsonSlurper().parse(file)
      return dump.threadDump.threadContainers.collectMany { it.threads }
        .findAll { it.name?.startsWith("grizzly-http-server") }
        .collect { "${it.name}\n  ${it.stack.join('\n  ')}" }
        .join("\n")
    } finally {
      file.delete()
    }
  }

  def "requests run on virtual threads and the gauge counts those in progress"() {
    given: "a host serving a resource that holds each request until it is released"
      port = freePort()
      BlockingResource.entered = new CountDownLatch(3)
      BlockingResource.release = new CountDownLatch(1)
      BlockingResource.virtual.clear()
      host = makeHost(BlockingResource).start(port)
      // HTTP/1.1, so the only tasks on the worker pool are these requests: over cleartext the client's default,
      // HTTP/2, upgrades the connection, and Grizzly's HTTP/2 filter runs work of its own on the pool
      def client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build()
      def request = HttpRequest.newBuilder(URI.create("http://localhost:${port}/info/kwong-pastry")).GET().build()
      def conditions = new PollingConditions(timeout: 10)
    when: "three requests are in progress"
      List<CompletableFuture<HttpResponse<String>>> responses = (1..3).collect {
        client.sendAsync(request, HttpResponse.BodyHandlers.ofString())
      }
    then: "each runs on its own virtual thread and the gauge counts all three"
      BlockingResource.entered.await(10, TimeUnit.SECONDS)
      BlockingResource.virtual == [true, true, true]
      workerThreads(port) == 3.0d
      workerStacks().findAll("BlockingResource.bake").size() == 3
    when: "they are released"
      BlockingResource.release.countDown()
    then: "they all complete and the gauge goes back to zero"
      responses.every { it.get(10, TimeUnit.SECONDS).statusCode() == 200 && it.get().body() == "char-siu" }
      conditions.eventually {
        assert workerThreads(port) == 0.0d : "still running on the worker pool:\n${workerStacks()}"
      }
  }

  def "managed async resources run on virtual threads"() {
    given:
      port = freePort()
      host = makeHost(ManagedAsyncResource).start(port)
      def request = HttpRequest.newBuilder(URI.create("http://localhost:${port}/info/isaan")).GET().build()
    when:
      def response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString())
    then:
      response.statusCode() == 200
      response.body().startsWith("true fh-jersey-managed-async-")
  }

  def "http/2 still works: a cleartext connection is upgraded to it"() {
    given:
      port = freePort()
      host = makeHost(ManagedAsyncResource).start(port)
      def client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_2).build()
      def request = HttpRequest.newBuilder(URI.create("http://localhost:${port}/info/isaan")).GET().build()
    when:
      def response = client.send(request, HttpResponse.BodyHandlers.ofString())
    then:
      response.statusCode() == 200
      response.version() == HttpClient.Version.HTTP_2
      response.body().startsWith("true ")
  }

  def "stopping lets the request in progress finish, then shuts down the lifecycle listeners once"() {
    given: "a host with a listener that was started"
      port = freePort()
      CharSiuOven.created.clear()
      CharSiuOven.events.clear()
      SlowRoastResource.entered = new CountDownLatch(1)
      def config = new ResourceConfig(SlowRoastResource)
      LifecycleListeners.@Companion.wrap(CharSiuOven, config)
      host = new FeatureHubJerseyHost(config)
      host.gracePeriod = 5
      host.start(port)
      def request = HttpRequest.newBuilder(URI.create("http://localhost:${port}/info/char-siu")).GET().build()
    when: "it is stopped, twice, with a request in progress"
      def response = HttpClient.newHttpClient().sendAsync(request, HttpResponse.BodyHandlers.ofString())
      assert SlowRoastResource.entered.await(10, TimeUnit.SECONDS)
      host.stop()
      host.stop()
    then:
      response.get(10, TimeUnit.SECONDS).body() == "char-siu"
      CharSiuOven.events == ["started", "served", "shutdown"]
      CharSiuOven.created.size() == 1
  }

  def "terminating the application stops the host, and the status ends as TERMINATED"() {
    given: "a started host whose Jersey application reports its lifecycle"
      def original = ApplicationLifecycleManager.@Companion.getStatus()
      port = freePort()
      CharSiuOven.created.clear()
      CharSiuOven.events.clear()
      def config = new ResourceConfig(ManagedAsyncResource).register(ApplicationLifecycleListener)
      LifecycleListeners.@Companion.wrap(CharSiuOven, config)
      host = makeHost(config)
      host.start(port)
    when: "the application terminates, as the JVM shutdown hook does"
      ApplicationLifecycleManager.@Companion.updateStatus(LifecycleStatus.TERMINATING)
    then: "the listener shut down, and the TERMINATED that Jersey reported while stopping is kept"
      CharSiuOven.events == ["started", "shutdown"]
      ApplicationLifecycleManager.@Companion.getStatus() == LifecycleStatus.TERMINATED
    cleanup:
      ApplicationLifecycleManager.@Companion.updateStatus(original)
  }

  def "under a context path, the root still reaches the server, where RFC 8414 puts an issuer's metadata"() {
    given: "a host served under /ling"
      port = freePort()
      ThreadLocalConfigurationSource.createContext(["featurehub.url-path": "/ling/"])
      host = makeHost(WellKnownResource).start(port)
      def client = HttpClient.newHttpClient()
    when: "the issuer https://host/ling/mcp/oauth's metadata is asked for at the root, and under /ling"
      def atRoot = client.send(HttpRequest.newBuilder(
        URI.create("http://localhost:${port}/.well-known/oauth-authorization-server/ling/mcp/oauth")).GET().build(),
        HttpResponse.BodyHandlers.ofString())
      def underPath = client.send(HttpRequest.newBuilder(
        URI.create("http://localhost:${port}/ling/.well-known/oauth-protected-resource/mcp")).GET().build(),
        HttpResponse.BodyHandlers.ofString())
    then: "both reach the server, each with the base it came in on"
      atRoot.statusCode() == 200
      atRoot.body() == "/ .well-known/oauth-authorization-server/ling/mcp/oauth"
      underPath.statusCode() == 200
      underPath.body() == "/ling/ .well-known/oauth-protected-resource/mcp"
    cleanup:
      ThreadLocalConfigurationSource.clearContext()
  }
}
