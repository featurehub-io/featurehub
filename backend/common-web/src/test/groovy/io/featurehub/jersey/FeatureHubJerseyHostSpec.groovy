package io.featurehub.jersey

import io.prometheus.client.CollectorRegistry
import jakarta.ws.rs.GET
import jakarta.ws.rs.Path
import jakarta.ws.rs.container.AsyncResponse
import jakarta.ws.rs.container.Suspended
import org.glassfish.jersey.server.ManagedAsync
import org.glassfish.jersey.server.ResourceConfig
import spock.lang.Specification
import spock.util.concurrent.PollingConditions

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
    def h = new FeatureHubJerseyHost(new ResourceConfig(resource))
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

  def "requests run on virtual threads and the gauge counts those in progress"() {
    given: "a host serving a resource that holds each request until it is released"
      port = freePort()
      BlockingResource.entered = new CountDownLatch(3)
      BlockingResource.release = new CountDownLatch(1)
      BlockingResource.virtual.clear()
      host = makeHost(BlockingResource).start(port)
      def client = HttpClient.newHttpClient()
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
    when: "they are released"
      BlockingResource.release.countDown()
    then: "they all complete and the gauge goes back to zero"
      responses.every { it.get(10, TimeUnit.SECONDS).statusCode() == 200 && it.get().body() == "char-siu" }
      conditions.eventually {
        assert workerThreads(port) == 0.0d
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
}
