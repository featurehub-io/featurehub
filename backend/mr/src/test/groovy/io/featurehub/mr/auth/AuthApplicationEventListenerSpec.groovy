package io.featurehub.mr.auth

import io.featurehub.db.api.ActiveScimToken
import io.featurehub.db.api.PersonalAccessTokenApi
import io.featurehub.db.api.ScimTokenApi
import io.featurehub.db.api.tokens.AccessTokenFormat
import io.featurehub.db.api.tokens.AccessTokenKind
import io.featurehub.mr.api.ScimEndpoint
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

  @Path("/scim/v2/Users")
  static class DirectoryResource {
    @POST
    @ScimEndpoint
    String create(@Context SecurityContext securityContext, String user) {
      return user
    }
  }

  AuthenticationRepository repository
  ScimTokenApi scimApi
  AuthApplicationEventListener listener
  ResourceMethod bake = Resource.from(PastryResource).resourceMethods.first()
  ResourceMethod createUser = Resource.from(DirectoryResource).resourceMethods.first()

  def setup() {
    repository = Mock()
    scimApi = Mock()
    listener = new AuthApplicationEventListener(new TokenAuthenticator(repository, Mock(PersonalAccessTokenApi), scimApi))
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

  RequestEvent event(RequestEvent.Type type, ContainerRequest request, ResourceMethod method = bake) {
    ExtendedUriInfo uriInfo = Stub() {
      getPath() >> "kwong-pastry"
      getMatchedResourceMethod() >> method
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

  def "an identity provider's SCIM token, which has no person, is accepted and logged by its token id"() {
    given:
      def token = AccessTokenFormat.INSTANCE.generate(AccessTokenKind.SCIM)
      def tokenId = UUID.randomUUID()
      scimApi.isEnabled() >> true
      scimApi.findActive(token, _) >> new ActiveScimToken(tokenId, 'okta', UUID.randomUUID(), java.time.Instant.now().plusSeconds(60))
      def request = request(token)
      def perRequest = listener.onRequest(event(RequestEvent.Type.START, request, createUser))
    when:
      perRequest.onEvent(event(RequestEvent.Type.REQUEST_MATCHED, request, createUser))
    then:
      request.abortResponse == null
      (request.securityContext as AuthHolder).sessionToken.tokenId == tokenId
      (request.securityContext as AuthHolder).person == null
      (request.securityContext as AuthHolder).name == 'scim'
      ConnectContext.get('user')?.contains(tokenId.toString())
  }
}
