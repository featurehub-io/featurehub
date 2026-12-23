package io.featurehub.mr

import io.featurehub.rest.CorsFilter
import jakarta.ws.rs.DELETE
import jakarta.ws.rs.GET
import jakarta.ws.rs.PUT
import jakarta.ws.rs.Path
import jakarta.ws.rs.core.FeatureContext
import org.glassfish.grizzly.http.server.HttpServer
import org.glassfish.jersey.grizzly2.httpserver.GrizzlyHttpServerFactory
import org.glassfish.jersey.server.ResourceConfig
import spock.lang.Specification

import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

class AdminUiLevelFilterSpec extends Specification {
  static int saves

  @Path("/mr-api/kwong-pastry")
  static class PastryResource {
    @GET
    String read() { return "tofu" }

    @PUT
    String save() { saves++; return "saved" }

    @DELETE
    String remove() { saves++; return "removed" }
  }

  @Path("/isaan/{company}/mr-api/kwong-pastry")
  static class PrefixedPastryResource {
    @PUT
    String save() { saves++; return "saved" }
  }

  @Path("/features")
  static class EdgeResource {
    @PUT
    String save() { saves++; return "saved" }
  }

  HttpServer server

  def setup() {
    saves = 0
    start(new AdminUiLevelFilter(3))
  }

  void start(Object filter) {
    def config = new ResourceConfig(PastryResource, PrefixedPastryResource, EdgeResource).register(CorsFilter)
    server = GrizzlyHttpServerFactory.createHttpServer(URI.create("http://127.0.0.1:0/"),
      filter instanceof Class ? config.register((Class) filter) : config.register(filter))
  }

  def cleanup() {
    server?.shutdownNow()
  }

  HttpResponse<String> send(String method, String path, String baggage, Map<String, String> headers = [:]) {
    def request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:${server.listeners[0].port}${path}"))
      .method(method, HttpRequest.BodyPublishers.noBody())
    if (baggage != null) request.header("baggage", baggage)
    headers.each { k, v -> request.header(k, v) }
    return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString())
  }

  static Optional<String> minimum(HttpResponse<String> response) {
    return response.headers().firstValue("x-fh-admin-ui-minimum")
  }

  def "a page that is too old can't save, and is told the level it needs (#method)"() {
    when:
      def response = send(method, "/mr-api/kwong-pastry", "x-fh-reqid=ling, X-FH-Admin-UI=2")
    then:
      response.statusCode() == 412
      minimum(response).get() == "3"
      saves == 0
    where:
      method << ["PUT", "DELETE"]
  }

  def "a page that is too old can still read, and is told the level it needs"() {
    when:
      def response = send("GET", "/mr-api/kwong-pastry", "x-fh-admin-ui=2")
    then:
      response.statusCode() == 200
      response.body() == "tofu"
      minimum(response).get() == "3"
  }

  def "a save with baggage '#baggage' goes ahead"() {
    when:
      def response = send("PUT", "/mr-api/kwong-pastry", baggage)
    then:
      response.statusCode() == 200
      minimum(response).get() == "3"
      saves == 1
    where:
      baggage << [null, "x-fh-reqid=chago", "x-fh-admin-ui=3", "x-fh-admin-ui=10", "x-fh-admin-ui=", "x-fh-admin-ui=fiona",
                  "nonsense,,=", "not-x-fh-admin-ui=1"]
  }

  def "a Management API served under a longer path is covered too"() {
    when:
      def tooOld = send("PUT", "/isaan/omu/mr-api/kwong-pastry", "x-fh-admin-ui=2")
      def current = send("PUT", "/isaan/omu/mr-api/kwong-pastry", "x-fh-admin-ui=3")
    then:
      tooOld.statusCode() == 412
      minimum(tooOld).get() == "3"
      current.statusCode() == 200
      saves == 1
  }

  def "the Edge API served by the same server is left alone"() {
    when:
      def response = send("PUT", "/features", "x-fh-admin-ui=1")
    then:
      response.statusCode() == 200
      minimum(response).empty
      saves == 1
  }

  def "an Admin UI on another origin can read the level"() {
    when:
      def response = send("GET", "/mr-api/kwong-pastry", null, ["Origin": "https://omu.co"])
    then:
      response.headers().firstValue("access-control-expose-headers").get().split(",").contains("x-fh-admin-ui-minimum")
  }

  def "registered as the Management Repository does, it uses this server's minimum"() {
    given:
      server.shutdownNow()
      start(AdminUiLevelFilter)
    expect:
      minimum(send("GET", "/mr-api/kwong-pastry", null)).get() == "${AdminUiLevelFilter.MINIMUM_LEVEL}"
      send("PUT", "/mr-api/kwong-pastry", "x-fh-admin-ui=${AdminUiLevelFilter.MINIMUM_LEVEL - 1}").statusCode() == 412
      send("PUT", "/mr-api/kwong-pastry", "x-fh-admin-ui=${AdminUiLevelFilter.MINIMUM_LEVEL}").statusCode() == 200
  }

  def "the Management Repository includes it"() {
    given:
      def registered = []
      def context = Mock(FeatureContext)
      context.register(_ as Class) >> { args -> registered << args[0]; context }
      context.register(_ as Object) >> { args -> context }
    when:
      new ManagementRepositoryFeature().configure(context)
    then:
      registered.contains(AdminUiLevelFilter)
  }

  def "the Admin UI built with this server is one it accepts, so that reloading helps"() {
    given:
      def source = new File("../../admin-frontend/open_admin_app/lib/api/admin_ui_level.dart").text
    expect:
      (source =~ /const adminUiLevel = (\d+);/)[0][1].toInteger() >= AdminUiLevelFilter.MINIMUM_LEVEL
  }
}
