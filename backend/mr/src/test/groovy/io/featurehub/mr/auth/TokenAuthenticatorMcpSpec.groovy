package io.featurehub.mr.auth

import io.featurehub.db.api.ActiveMcpSession
import io.featurehub.db.api.McpClientInfo
import io.featurehub.db.api.McpEndReason
import io.featurehub.db.api.McpPolicy
import io.featurehub.db.api.McpScopes
import io.featurehub.db.api.McpSessionCheck
import io.featurehub.db.api.PersonalAccessTokenApi
import io.featurehub.db.api.ScimTokenApi
import io.featurehub.db.api.tokens.AccessTokenFormat
import io.featurehub.db.api.tokens.AccessTokenKind
import io.featurehub.db.api.tokens.TokenScopes
import io.featurehub.mr.api.McpEndpoint
import io.featurehub.mr.api.PersonalAccessTokenServiceDelegator
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.PersonId
import jakarta.persistence.PersistenceException
import spock.lang.Specification
import cd.connect.app.config.ThreadLocalConfigurationSource

import java.lang.reflect.Method

/**
 * MCP access tokens are accepted by the MCP endpoint, and only there; the MCP endpoint accepts nothing else.
 */
class TokenAuthenticatorMcpSpec extends Specification {
  static class McpLike {
    @McpEndpoint
    void message(jakarta.ws.rs.core.SecurityContext context) {}
  }

  static Method mcp = McpLike.methods.find { it.name == 'message' }
  static Method listTokens = PersonalAccessTokenServiceDelegator.methods.find { it.name == 'listOwnAccessTokens' }

  AuthenticationRepository repository
  TokenAuthenticator authenticator
  String token
  UUID orgId

  def setup() {
    repository = Mock()
    def patApi = Mock(PersonalAccessTokenApi)
    patApi.allowedScopes(_) >> TokenScopes.INSTANCE.known
    patApi.isEnabled(_) >> true
    authenticator = new TokenAuthenticator(repository, patApi, Mock(ScimTokenApi))
    token = AccessTokenFormat.INSTANCE.generate(AccessTokenKind.MCP)
    orgId = UUID.randomUUID()
  }

  ActiveMcpSession active(String scope = McpScopes.READ, UUID org = orgId) {
    return new ActiveMcpSession(UUID.randomUUID(),
      new Person().id(new PersonId().id(UUID.randomUUID())).email('orm@kornaphat.example'),
      org, McpScopes.FULL, scope,
      new McpClientInfo('https://claude.ai/oauth/mcp-client', 'Claude', 'claude.ai', 'claude.ai', true),
      McpPolicy.@Companion.DEFAULT)
  }

  int status(TokenDecision decision) {
    return decision instanceof TokenDecision.Rejected ? decision.response.status : 200
  }

  def "a live MCP session may call the MCP endpoint, whatever the HTTP method, with the scope it may use now"() {
    given:
      def session = active(McpScopes.READ)
    when:
      def decision = authenticator.authenticate(token, mcp, 'POST', '10.0.0.2')
    then:
      1 * repository.checkMcpSession(token, '10.0.0.2', _) >> new McpSessionCheck.Active(session)
      decision instanceof TokenDecision.Accepted
      with((decision as TokenDecision.Accepted).token) {
        kind == AccessTokenKind.MCP
        scopes == ['read'] as Set
        tokenId == session.id
        organisationId == orgId
        mcpSession == session
      }
  }

  def "a refused MCP session gets 401 with the reason, so the client logs in again and the person is told why"() {
    when:
      def decision = authenticator.authenticate(token, mcp, 'POST', null)
    then:
      1 * repository.checkMcpSession(token, _, _) >> new McpSessionCheck.Refused(McpEndReason.POLICY_DENIED, 'not for you, Ling')
      status(decision) == 401
      (decision as TokenDecision.Rejected).response.entity == 'not for you, Ling'
  }

  def "an unknown MCP token gets 401"() {
    when:
      def decision = authenticator.authenticate(token, mcp, 'POST', null)
    then:
      1 * repository.checkMcpSession(token, _, _) >> McpSessionCheck.Unknown.INSTANCE
      status(decision) == 401
  }

  def "a malformed MCP token is refused without a lookup"() {
    when:
      def decision = authenticator.authenticate('fhm_kwong_pastry', mcp, 'POST', null)
    then:
      0 * repository._
      status(decision) == 401
  }

  def "the MCP endpoint takes nothing but MCP access tokens"() {
    when:
      def decision = authenticator.authenticate(other, mcp, 'POST', null)
    then:
      0 * repository._
      status(decision) == 401
    where:
      other << ['ormkorn-session', AccessTokenFormat.INSTANCE.generate(AccessTokenKind.PERSONAL),
                AccessTokenFormat.INSTANCE.generate(AccessTokenKind.MCP_REFRESH), '', null]
  }

  def "an MCP access token is refused everywhere but the MCP endpoint"() {
    when:
      def decision = authenticator.authenticate(token, listTokens, 'GET', null)
    then:
      0 * repository.checkMcpSession(_, _, _)
      0 * repository.checkMcpSession(_, _)
      0 * repository.getPersonalAccessToken(_, _)
      status(decision) == 401
  }

  def "an MCP session of another organisation is unknown on this organisation's endpoint"() {
    when:
      def decision = authenticator.authenticate(token, mcp, 'POST', null, true, orgId)
    then:
      1 * repository.checkMcpSession(token, _, _) >> new McpSessionCheck.Active(active(McpScopes.FULL, UUID.randomUUID()))
      status(decision) == 401
  }

  def "the organisation goes to the session check, so another organisation's session is turned away before its use is recorded"() {
    when:
      def decision = authenticator.authenticate(token, mcp, 'POST', null, true, orgId)
    then:
      1 * repository.checkMcpSession(token, _, orgId) >> McpSessionCheck.Unknown.INSTANCE
      0 * repository.checkMcpSession(_, _)
      status(decision) == 401
  }

  def "a database failure while checking is a 503, never a 401"() {
    when:
      def decision = authenticator.authenticate(token, mcp, 'POST', null)
    then:
      1 * repository.checkMcpSession(token, _, _) >> { throw new PersistenceException('chago is down') }
      status(decision) == 503
  }

  def "a token making too many calls is slowed before its session is looked up"() {
    given:
      ThreadLocalConfigurationSource.createContext(['mcp.rate-limit.per-token-per-minute': '2'])
      def patApi = Mock(PersonalAccessTokenApi)
      authenticator = new TokenAuthenticator(repository, patApi, Mock(ScimTokenApi))
      ThreadLocalConfigurationSource.clearContext()
      repository.checkMcpSession(token, _, _) >> new McpSessionCheck.Active(active())
    when:
      def results = (1..3).collect { status(authenticator.authenticate(token, mcp, 'POST', null)) }
    then:
      results == [200, 200, 429]
  }
}
