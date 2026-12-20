package io.featurehub.mr.auth

import io.featurehub.db.api.PersonalAccessTokenApi
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.PersonId
import jakarta.ws.rs.POST
import jakarta.ws.rs.Path
import jakarta.ws.rs.core.Context
import jakarta.ws.rs.core.HttpHeaders
import jakarta.ws.rs.core.SecurityContext
import org.glassfish.jersey.internal.MapPropertiesDelegate
import org.glassfish.jersey.server.ContainerRequest
import org.glassfish.jersey.server.ExtendedUriInfo
import org.glassfish.jersey.server.model.Resource
import org.glassfish.jersey.server.model.ResourceMethod
import org.glassfish.jersey.server.monitoring.RequestEvent
import cd.connect.context.ConnectContext
import org.slf4j.MDC
import spock.lang.Specification

class AuthApplicationEventListenerSpec extends Specification {
  @Path("/kwong-pastry")
  static class PastryResource {
    @POST
    String bake(@Context SecurityContext securityContext, String recipe) {
      return recipe
    }
  }

  AuthenticationRepository repository
  AuthApplicationEventListener listener
  ResourceMethod bake = Resource.from(PastryResource).resourceMethods.first()

  def setup() {
    repository = Mock()
    listener = new AuthApplicationEventListener(new TokenAuthenticator(repository, Mock(PersonalAccessTokenApi)))
    listener.addUserToLoggingContext = true
  }

  def cleanup() {
    MDC.clear()
  }

  ContainerRequest request(String bearer, InputStream body = null) {
    def request = new ContainerRequest(URI.create("http://mr:8085/"), URI.create("http://mr:8085/kwong-pastry"),
      "POST", null, new MapPropertiesDelegate(), null)
    if (bearer) {
      request.header(HttpHeaders.AUTHORIZATION, "Bearer ${bearer}")
    }
    if (body) {
      request.setEntityStream(body)
    }
    return request
  }

  RequestEvent event(RequestEvent.Type type, ContainerRequest request) {
    ExtendedUriInfo uriInfo = Stub() {
      getPath() >> "kwong-pastry"
      getMatchedResourceMethod() >> bake
    }
    RequestEvent event = Stub() {
      getType() >> type
      getUriInfo() >> uriInfo
      getContainerRequest() >> request
    }
    return event
  }

  SessionToken session() {
    def person = new Person().id(new PersonId().id(UUID.randomUUID())).email('lingling@kwongpastry.example')
    return new SessionToken.Builder().person(person).sessionToken('ormkorn-session').build()
  }

  def "the logging user is cleared when the request finishes, so the next request on the thread isn't logged as them"() {
    given:
      repository.get('ormkorn-session') >> session()
      def request = request('ormkorn-session')
      def perRequest = listener.onRequest(event(RequestEvent.Type.START, request))
    when: "the request is matched and authenticated"
      perRequest.onEvent(event(RequestEvent.Type.REQUEST_MATCHED, request))
      def duringRequest = ConnectContext.get('user')
    and: "it finishes"
      perRequest.onEvent(event(RequestEvent.Type.FINISHED, request))
    then:
      duringRequest?.contains('lingling@kwongpastry.example')
      ConnectContext.get('user') == null
  }

  // Jersey reads the body only after REQUEST_MATCHED, when it calls the resource method. These events are made by
  // hand, so this shows that authCheck itself never reads the body; that Jersey refuses before reading it rests on
  // Jersey firing REQUEST_MATCHED first, which this doesn't test.
  def "a request with a bad token is refused when it is matched, and authenticating it never reads its body"() {
    given:
      repository.get(_) >> null
      def read = false
      def body = new InputStream() {
        @Override
        int read() throws IOException {
          read = true
          return -1
        }
      }
      def request = request('not-a-session', body)
      def perRequest = listener.onRequest(event(RequestEvent.Type.START, request))
    when:
      perRequest.onEvent(event(RequestEvent.Type.REQUEST_MATCHED, request))
    then:
      request.abortResponse?.status == 401
      !read
  }
}
