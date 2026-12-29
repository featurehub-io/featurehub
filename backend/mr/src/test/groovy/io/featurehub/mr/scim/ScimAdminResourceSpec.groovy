package io.featurehub.mr.scim

import io.featurehub.db.api.CreatedScimTokenInfo
import io.featurehub.db.api.DirectoryGroupInfo
import io.featurehub.db.api.DirectoryGroupPage
import io.featurehub.db.api.MappedGroup
import io.featurehub.db.api.ScimGroupApi
import io.featurehub.mr.api.ScimServiceDelegate
import io.featurehub.mr.model.DirectoryGroupMappings
import io.featurehub.db.api.ScimSettings
import io.featurehub.db.api.ScimTokenApi
import io.featurehub.db.api.ScimTokenInfo
import io.featurehub.db.api.tokens.AccessTokenKind
import io.featurehub.mr.auth.AuthHolder
import io.featurehub.mr.auth.AuthManagerService
import io.featurehub.mr.auth.SessionToken
import io.featurehub.mr.model.CreateScimToken
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.PersonId
import jakarta.validation.Validation
import jakarta.ws.rs.ForbiddenException
import jakarta.ws.rs.NotFoundException
import jakarta.ws.rs.WebApplicationException
import jakarta.ws.rs.core.SecurityContext
import spock.lang.Specification

import java.time.Instant
import java.time.ZoneOffset

class ScimAdminResourceSpec extends Specification {
  AuthManagerService authManager
  ScimTokenApi tokens
  ScimGroupApi groups
  ScimAdminResource resource
  UUID superuser = UUID.randomUUID()

  def setup() {
    authManager = Mock()
    tokens = Mock()
    groups = Mock()
    resource = new ScimAdminResource(authManager, tokens, groups)
    authManager.who(_) >> superuser
  }

  SecurityContext context(boolean isSuperuser, AccessTokenKind kind = null) {
    def person = new Person().id(new PersonId().id(superuser)).email('kornaphat@omuandco.example')
    def token = new SessionToken.Builder().person(person).sessionToken('juad-session').kind(kind).build()
    def holder = new AuthHolder(token)
    authManager.from(holder) >> person
    authManager.isOrgAdmin(person) >> isSuperuser
    return holder
  }

  static ScimTokenInfo info(Instant lastUsed = null) {
    return new ScimTokenInfo(UUID.randomUUID(), 'okta', 'fhs_ab…yz', Instant.parse('2026-12-01T00:00:00Z'),
      Instant.parse('2027-12-01T00:00:00Z'), lastUsed)
  }

  def "a request to create a token needs only its name: the expiry is optional"() {
    given:
      def validator = Validation.buildDefaultValidatorFactory().validator
    expect:
      validator.validate(new CreateScimToken().name('Entra ID')).isEmpty()
      !validator.validate(new CreateScimToken()).isEmpty()
  }

  def "only a superuser may see SCIM's settings and tokens"() {
    when:
      resource.getScimConfig(context(false))
    then:
      thrown(ForbiddenException)
      0 * tokens._
  }

  def "the settings leave out what isn't set"() {
    given:
      tokens.settings() >> new ScimSettings(true, 'https://flags.omuandco.example/scim/v2', null, null, 4, true, false)
      tokens.list() >> [info(), info(Instant.parse('2026-12-20T00:00:00Z'))]
    when:
      def config = resource.getScimConfig(context(true))
    then:
      config.enabled
      config.baseUrl == 'https://flags.omuandco.example/scim/v2'
      config.baseUrlWarning == null
      config.seatCap == null
      config.activeSeats == 4
      config.allowSuperuserMapping
      !config.allowPortfolioAdminMapping
      !config.allowSuperuserEmailChange
      config.tokens*.whenLastUsed == [null, Instant.parse('2026-12-20T00:00:00Z').atOffset(ZoneOffset.UTC)]
  }

  def "the settings say whether SCIM may change a superuser's email address"() {
    given:
      tokens.settings() >> new ScimSettings(true, 'https://flags.omuandco.example/scim/v2', null, null, 4, false, false, true)
      tokens.list() >> []
    expect:
      resource.getScimConfig(context(true)).allowSuperuserEmailChange
  }

  def "creating or revoking a token needs a superuser, signed in rather than using a token"() {
    when:
      resource.createScimToken(new CreateScimToken().name('okta'), context(superuserFlag, kind))
    then:
      thrown(ForbiddenException)
    when:
      resource.revokeScimToken(UUID.randomUUID(), context(superuserFlag, kind))
    then:
      thrown(ForbiddenException)
      0 * tokens.create(*_)
      0 * tokens.revoke(*_)
    where:
      superuserFlag | kind
      false         | null
      true          | AccessTokenKind.PERSONAL
  }

  def "a new token is returned once, with who created it recorded"() {
    given:
      def created = info()
    when:
      def answer = resource.createScimToken(new CreateScimToken().name('okta'), context(true))
    then:
      1 * tokens.create('okta', null, superuser) >> new CreatedScimTokenInfo(created, 'fhs_secret')
      answer.token == 'fhs_secret'
      answer.id == created.id
      answer.whenExpires == created.whenExpires.atOffset(ZoneOffset.UTC)
  }

  def "a token the API refuses is a 400 or 409"() {
    given:
      tokens.create(*_) >> { throw problem }
    when:
      resource.createScimToken(new CreateScimToken().name('okta'), context(true))
    then:
      def e = thrown(WebApplicationException)
      e.response.status == status
    where:
      problem                                         || status
      new ScimTokenApi.TooManyTokensException()       || 409
      new ScimTokenApi.InvalidNameException('x')       || 400
      new ScimTokenApi.InvalidExpiryException('x')     || 400
  }

  def "revoking a token that isn't active is 404"() {
    given:
      def id = UUID.randomUUID()
    when:
      resource.revokeScimToken(id, context(true))
    then:
      1 * tokens.revoke(id, superuser) >> false
      thrown(NotFoundException)
  }

  // ---- directory groups

  static DirectoryGroupInfo bakersInfo(UUID id = UUID.randomUUID()) {
    return new DirectoryGroupInfo(id, 'Kwong Pastry Bakers', null, 3,
      [new MappedGroup(UUID.randomUUID(), 'bakers', UUID.randomUUID(), 'Kwong Pastry'),
       new MappedGroup(UUID.randomUUID(), 'superusers', null, null)], 7)
  }

  def "only a superuser may see or change directory groups and their mappings"() {
    given:
      def holder = new ScimServiceDelegate.ListDirectoryGroupsHolder()
    when:
      resource.listDirectoryGroups(holder, context(false))
    then:
      thrown(ForbiddenException)
    when:
      resource.setDirectoryGroupMappings(UUID.randomUUID(), new DirectoryGroupMappings().groupIds([]).version(0), context(false))
    then:
      thrown(ForbiddenException)
    when:
      resource.removeDirectoryGroupMapping(UUID.randomUUID(), UUID.randomUUID(), context(false))
    then:
      thrown(ForbiddenException)
      0 * groups._
  }

  def "directory groups are listed a page at a time, with their mappings"() {
    given:
      def holder = new ScimServiceDelegate.ListDirectoryGroupsHolder()
      holder.filter = 'bake'
      holder.page = 2
    when:
      def page = resource.listDirectoryGroups(holder, context(true))
    then:
      1 * groups.directoryGroups('bake', 20, 2) >> new DirectoryGroupPage(41, [bakersInfo()])
      page.total == 41
      page.groups[0].memberCount == 3
      page.groups[0].mappedGroups*.portfolioName == ['Kwong Pastry', null]
      page.groups[0].mappingsVersion == 7
  }

  def "setting mappings: who set them is recorded, and a refusal is a 400, 403 or 409"() {
    given:
      def id = UUID.randomUUID()
      def group = UUID.randomUUID()
      // the version the list was made from is passed on
      groups.setMappings(id, [group] as Set, superuser, 7) >> { throw problem }
    when:
      resource.setDirectoryGroupMappings(id, new DirectoryGroupMappings().groupIds([group]).version(7), context(true))
    then:
      def e = thrown(jakarta.ws.rs.WebApplicationException)
      e.response.status == status
    where:
      problem                                                                         || status
      new ScimGroupApi.UnknownGroupException([UUID.randomUUID()])                     || 400
      new ScimGroupApi.MappingNotAllowedException('scim.mapping.allow-superuser', 'x') || 403
      new ScimGroupApi.MappingsChangedException()                                     || 409
  }

  def "setting mappings on a directory group that doesn't exist is 404, and so is removing a mapping that doesn't"() {
    when:
      resource.setDirectoryGroupMappings(UUID.randomUUID(), new DirectoryGroupMappings().groupIds([]).version(0), context(true))
    then:
      1 * groups.setMappings(_, [] as Set, superuser, 0) >> null
      thrown(NotFoundException)
    when:
      resource.removeDirectoryGroupMapping(UUID.randomUUID(), UUID.randomUUID(), context(true))
    then:
      1 * groups.removeMapping(_, _, superuser) >> false
      thrown(NotFoundException)
  }
}
