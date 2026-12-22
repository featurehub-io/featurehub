package io.featurehub.jersey.config

import io.featurehub.jersey.FeatureHubJerseyHost
import jakarta.ws.rs.Consumes
import jakarta.ws.rs.PUT
import jakarta.ws.rs.Path
import jakarta.ws.rs.core.MediaType
import org.glassfish.jersey.jackson.internal.jackson.jaxrs.json.JacksonJaxbJsonProvider
import org.glassfish.jersey.server.ResourceConfig
import spock.lang.Specification

import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

class LocalExceptionMapperSpec extends Specification {
  static class Pastry {
    public String name
    public Integer count
  }

  @Path("/kwong-pastry")
  static class PastryResource {
    @PUT
    @Consumes(MediaType.APPLICATION_JSON)
    String bake(Pastry pastry) {
      if (pastry?.name == 'burnt') throw new IllegalStateException('the oven failed')
      return pastry?.name
    }
  }

  FeatureHubJerseyHost host
  int port

  def setup() {
    port = new ServerSocket(0).withCloseable { it.localPort }
    def config = new ResourceConfig(PastryResource)
      .register(new JacksonJaxbJsonProvider(JacksonObjectProvider.mapper, JacksonJaxbJsonProvider.DEFAULT_ANNOTATIONS))
      .register(LocalExceptionMapper)
    host = new FeatureHubJerseyHost(config)
    host.gracePeriod = 1
    host.start(port)
  }

  def cleanup() {
    host?.stop()
  }

  int put(String body) {
    // the address the server listens on: "localhost" can be ::1, where another test's server may have the same port
    def request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:${port}/kwong-pastry"))
      .header('Content-Type', 'application/json')
      .PUT(HttpRequest.BodyPublishers.ofString(body)).build()
    return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.discarding()).statusCode()
  }

  def "a body that is #what is a #status"() {
    expect:
      put(body) == status
    where:
      what                             | body                                || status
      'fine'                           | '{"name": "char-siu", "count": 2}'  || 200
      'not JSON'                       | '{"name": "char-siu", '             || 400
      'JSON of the wrong shape'        | '{"name": "tofu", "count": "many"}' || 400
      'a list where an object belongs' | '["juad"]'                          || 400
      'fine, but the resource fails'   | '{"name": "burnt"}'                 || 500
  }
}
