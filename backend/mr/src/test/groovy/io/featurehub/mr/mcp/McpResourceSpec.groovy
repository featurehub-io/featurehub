package io.featurehub.mr.mcp

import io.featurehub.db.api.ActiveMcpSession
import io.featurehub.db.api.McpScopes
import io.featurehub.mr.api.ApplicationServiceDelegate
import io.featurehub.mr.api.EnvironmentFeatureServiceDelegate
import io.featurehub.mr.api.EnvironmentServiceDelegate
import io.featurehub.mr.api.FeatureHistoryServiceDelegate
import io.featurehub.mr.api.FeatureServiceDelegate
import io.featurehub.mr.api.PortfolioServiceDelegate
import io.featurehub.mr.auth.AuthHolder
import io.featurehub.mr.auth.SessionToken
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.PersonId
import jakarta.ws.rs.container.ContainerRequestContext
import jakarta.ws.rs.container.ContainerResponseContext
import jakarta.ws.rs.core.HttpHeaders
import jakarta.ws.rs.core.MultivaluedHashMap
import jakarta.ws.rs.core.UriInfo
import spock.lang.Specification

/**
 * What the MCP endpoint checks before a message reaches the dispatcher: the browser's origin, the protocol version,
 * the size, and that the token is an MCP connection's; and the challenge that tells a client how to log in.
 */
class McpResourceSpec extends Specification {
  McpResource resource
  UriInfo uriInfo = Stub() { getBaseUri() >> new URI('https://kwong.example.com/') }

  def setup() {
    resource = new McpResource(new FeatureHubMcpTools(Mock(PortfolioServiceDelegate), Mock(ApplicationServiceDelegate),
      Mock(EnvironmentServiceDelegate), Mock(FeatureServiceDelegate), Mock(EnvironmentFeatureServiceDelegate),
      Mock(FeatureHistoryServiceDelegate)))
  }

  HttpHeaders headers(Map<String, String> values) {
    return Stub(HttpHeaders) { getHeaderString(_) >> { String name -> values[name] } }
  }

  AuthHolder mcpConnection() {
    def person = new Person().id(new PersonId().id(UUID.randomUUID())).email('orm@kornaphat.example')
    def session = new ActiveMcpSession(UUID.randomUUID(), person, UUID.randomUUID(), McpScopes.FULL, McpScopes.FULL,
      McpTestSupport.claude, McpTestSupport.policy())
    return new AuthHolder(new SessionToken.Builder().person(person).mcpSession(session).build())
  }

  AuthHolder personalAccessToken() {
    def person = new Person().id(new PersonId().id(UUID.randomUUID())).email('ling@kwong.example')
    return new AuthHolder(new SessionToken.Builder().person(person).build())
  }

  InputStream body(String text) {
    return new ByteArrayInputStream(text.bytes)
  }

  static String notification = '{"jsonrpc":"2.0","method":"notifications/initialized"}'

  def "a page on another site is refused, and this server's own origin isn't"() {
    expect:
      resource.message(body(notification), mcpConnection(), headers(Origin: origin), uriInfo).status == status
    where:
      origin                         | status
      'https://lingorm.example.com'  | 403
      'https://kwong.example.com'    | 202
  }

  def "a protocol version this server doesn't speak is refused"() {
    expect:
      resource.message(body(notification), mcpConnection(), headers('MCP-Protocol-Version': '2024-01-01'), uriInfo).status == 400
      resource.message(body(notification), mcpConnection(), headers('MCP-Protocol-Version': '2025-06-18'), uriInfo).status == 202
  }

  def "a message too large is refused before it is read as JSON"() {
    given:
      def large = '{"jsonrpc":"2.0","method":"ping","id":1,"pad":"' + ('x' * McpResource.MAX_BODY_BYTES) + '"}'
    expect:
      resource.message(body(large), mcpConnection(), headers([:]), uriInfo).status == 413
  }

  def "a notification is accepted with nothing to answer"() {
    expect:
      resource.message(body(notification), mcpConnection(), headers([:]), uriInfo).status == 202
  }

  def "a token that isn't an MCP connection's gets a 401"() {
    expect:
      resource.message(body(notification), personalAccessToken(), headers([:]), uriInfo).status == 401
  }

  def "a 401 from the endpoint says where to find out how to log in, and names no scope, so the client asks for what it may have"() {
    given:
      def responseHeaders = new MultivaluedHashMap<String, Object>()
      def request = Stub(ContainerRequestContext) {
        getUriInfo() >> Stub(UriInfo) { getPath() >> path; getBaseUri() >> new URI('https://kwong.example.com/') }
        getHeaderString(_) >> null
      }
      def response = Stub(ContainerResponseContext) { getStatus() >> 401; getHeaders() >> responseHeaders }
    when:
      new McpChallengeFilter().filter(request, response)
    then:
      def challenge = responseHeaders.getFirst(HttpHeaders.WWW_AUTHENTICATE) as String
      if (path == 'mcp') {
        assert challenge == 'Bearer resource_metadata="https://kwong.example.com/.well-known/oauth-protected-resource/mcp"'
      } else {
        assert challenge == null
      }
    where:
      path << ['mcp', 'mr-api/person/self']
  }
}
