package io.featurehub.jersey.config

import jakarta.ws.rs.Consumes
import jakarta.ws.rs.PUT
import jakarta.ws.rs.Path
import jakarta.ws.rs.core.MediaType
import org.glassfish.jersey.jackson.internal.jackson.jaxrs.json.JacksonJaxbJsonProvider
import org.glassfish.jersey.internal.MapPropertiesDelegate
import org.glassfish.jersey.server.ApplicationHandler
import org.glassfish.jersey.server.ContainerRequest
import org.glassfish.jersey.server.ResourceConfig
import spock.lang.Specification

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

  ApplicationHandler app

  /**
   * Requests go straight to Jersey rather than through a server on a port: a free port picked for one could be taken by
   * another test's server meanwhile in a parallel build, which would then answer instead (with a 404).
   */
  def setup() {
    app = new ApplicationHandler(new ResourceConfig(PastryResource)
      .register(new JacksonJaxbJsonProvider(JacksonObjectProvider.mapper, JacksonJaxbJsonProvider.DEFAULT_ANNOTATIONS))
      .register(LocalExceptionMapper))
  }

  int put(String body) {
    def request = new ContainerRequest(URI.create('http://localhost/'), URI.create('http://localhost/kwong-pastry'),
      'PUT', null, new MapPropertiesDelegate(), null)
    request.headers.add('Content-Type', MediaType.APPLICATION_JSON)
    request.entityStream = new ByteArrayInputStream(body.getBytes('UTF-8'))
    return app.apply(request).get().status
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
