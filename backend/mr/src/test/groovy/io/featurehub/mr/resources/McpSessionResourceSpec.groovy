package io.featurehub.mr.resources

import io.featurehub.db.api.McpAccessGroup
import io.featurehub.db.api.McpAccessGroupDetail
import io.featurehub.db.api.McpClientInfo
import io.featurehub.db.api.McpSessionApi
import io.featurehub.db.api.McpSessionSummary
import io.featurehub.db.api.tokens.AccessTokenKind
import io.featurehub.mr.auth.AuthHolder
import io.featurehub.mr.auth.AuthManagerService
import io.featurehub.mr.auth.SessionToken
import io.featurehub.mr.model.McpAccessGroupUpdate
import io.featurehub.mr.model.McpScope
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.PersonId
import jakarta.ws.rs.BadRequestException
import jakarta.ws.rs.ForbiddenException
import jakarta.ws.rs.NotFoundException
import jakarta.ws.rs.core.SecurityContext
import spock.lang.Specification

import java.time.Instant

class McpSessionResourceSpec extends Specification {
  AuthManagerService authManager
  McpSessionApi api
  McpSessionResource resource
  Person ling
  UUID org

  def setup() {
    authManager = Mock()
    api = Mock()
    resource = new McpSessionResource(authManager, api)
    ling = new Person().id(new PersonId().id(UUID.randomUUID())).email('ling@kwong.example')
    org = UUID.randomUUID()
    api.organisationHere() >> org
    authManager.from(_) >> ling
    authManager.who(_) >> ling.id.id
  }

  SecurityContext context(AccessTokenKind kind = null) {
    def token = new SessionToken.Builder().person(ling).sessionToken('kwong').kind(kind).build()
    def ctx = Mock(SecurityContext)
    ctx.userPrincipal >> new AuthHolder(token)
    return ctx
  }

  McpSessionSummary summary(boolean verified) {
    return new McpSessionSummary(UUID.randomUUID(), ling.id.id, 'Ling', 'ling@kwong.example',
      new McpClientInfo('https://claude.ai/c', 'Claude', verified ? 'claude.ai' : null, '127.0.0.1', verified),
      'read', 'local', Instant.now(), Instant.now(), Instant.now().plusSeconds(3600), null, null, null)
  }

  def "people list their own sessions, and an unverified client says so"() {
    when:
      def list = resource.listOwnMcpSessions(context())
    then:
      1 * api.sessionsFor(ling.id.id) >> [summary(true), summary(false)]
      list*.clientVerified == ['claude.ai', null]
      list*.redirectVerified == [true, false]
      list*.scope == [McpScope.READ, McpScope.READ]
  }

  def "only superusers list everyone's sessions and the access groups"() {
    given:
      authManager.isOrgAdmin(ling) >> false
    when:
      resource.listAllMcpSessions(context())
    then:
      thrown(ForbiddenException)
      0 * api.liveSessions(_)
    when:
      resource.getMcpAccessGroups(context())
    then:
      thrown(ForbiddenException)
  }

  def "someone who isn't a superuser may only end their own session"() {
    given:
      authManager.isOrgAdmin(ling) >> false
      def id = UUID.randomUUID()
    when:
      resource.revokeMcpSession(id, context())
    then:
      1 * api.revoke(id, ling.id.id, ling.id.id) >> false
      thrown(NotFoundException)
  }

  def "a superuser may end anyone's"() {
    given:
      authManager.isOrgAdmin(ling) >> true
      def id = UUID.randomUUID()
    when:
      resource.revokeMcpSession(id, context())
    then:
      1 * api.revoke(id, ling.id.id, null) >> true
  }

  def "access groups are changed by a superuser in an interactive session only"() {
    given:
      authManager.isOrgAdmin(ling) >> admin
      def group = UUID.randomUUID()
    when:
      resource.replaceMcpAccessGroups([new McpAccessGroupUpdate().groupId(group).maxScope(McpScope.FULL)], context(kind))
    then:
      thrown(ForbiddenException)
      0 * api.replaceAccessGroups(*_)
    where:
      admin | kind
      false | null
      true  | AccessTokenKind.PERSONAL
  }

  def "a superuser replaces the access groups"() {
    given:
      authManager.isOrgAdmin(ling) >> true
      def group = UUID.randomUUID()
    when:
      def result = resource.replaceMcpAccessGroups([new McpAccessGroupUpdate().groupId(group).maxScope(McpScope.FULL)], context())
    then:
      1 * api.replaceAccessGroups(org, [new McpAccessGroup(group, 'full')], ling.id.id) >>
        [new McpAccessGroupDetail(group, 'Omu&Co developers', null, null, 'full')]
      result[0].maxScope == McpScope.FULL
  }

  def "a group listed twice, or not in the organisation, is a bad request"() {
    given:
      authManager.isOrgAdmin(ling) >> true
      def group = UUID.randomUUID()
    when:
      resource.replaceMcpAccessGroups([new McpAccessGroupUpdate().groupId(group).maxScope(McpScope.FULL),
                                       new McpAccessGroupUpdate().groupId(group).maxScope(McpScope.READ)], context())
    then:
      thrown(BadRequestException)
    when:
      resource.replaceMcpAccessGroups([new McpAccessGroupUpdate().groupId(group).maxScope(McpScope.FULL)], context())
    then:
      1 * api.replaceAccessGroups(*_) >> { throw new McpSessionApi.UnknownGroupException(group) }
      thrown(BadRequestException)
  }
}
