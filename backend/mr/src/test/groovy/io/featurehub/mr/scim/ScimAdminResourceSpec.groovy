package io.featurehub.mr.scim

import io.featurehub.db.api.CreatedScimTokenInfo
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
  ScimAdminResource resource
  UUID superuser = UUID.randomUUID()

  def setup() {
    authManager = Mock()
    tokens = Mock()
    resource = new ScimAdminResource(authManager, tokens)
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
      tokens.settings() >> new ScimSettings(true, 'https://flags.omuandco.example/scim/v2', null, null, 4)
      tokens.list() >> [info(), info(Instant.parse('2026-12-20T00:00:00Z'))]
    when:
      def config = resource.getScimConfig(context(true))
    then:
      config.enabled
      config.baseUrl == 'https://flags.omuandco.example/scim/v2'
      config.baseUrlWarning == null
      config.seatCap == null
      config.activeSeats == 4
      !config.allowSuperuserEmailChange
      config.tokens*.whenLastUsed == [null, Instant.parse('2026-12-20T00:00:00Z').atOffset(ZoneOffset.UTC)]
  }

  def "the settings say whether SCIM may change a superuser's email address"() {
    given:
      tokens.settings() >> new ScimSettings(true, 'https://flags.omuandco.example/scim/v2', null, null, 4, true)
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
}
