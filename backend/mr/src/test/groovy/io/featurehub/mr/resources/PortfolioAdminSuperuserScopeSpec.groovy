package io.featurehub.mr.resources

import io.featurehub.db.api.AuthenticationApi
import io.featurehub.db.api.GroupApi
import io.featurehub.db.api.PersonApi
import io.featurehub.db.api.ServiceAccountApi
import io.featurehub.mr.api.PersonServiceDelegate
import io.featurehub.mr.auth.AuthManagerService
import io.featurehub.mr.auth.AuthenticationRepository
import io.featurehub.db.api.CreatedServicePerson
import io.featurehub.mr.model.PasswordReset
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.PersonId
import io.featurehub.mr.model.PersonType
import io.featurehub.mr.model.UpdatePerson
import io.featurehub.web.security.oauth.AuthProviderCollection
import jakarta.ws.rs.ForbiddenException
import jakarta.ws.rs.NotFoundException
import jakarta.ws.rs.core.SecurityContext
import spock.lang.Specification

/**
 * A portfolio admin (an admin of some portfolio, but not a superuser) must not be able to see or act on a superuser,
 * or they could take the superuser's account over. Superusers can still manage everyone.
 */
class PortfolioAdminSuperuserScopeSpec extends Specification {
  PersonApi personApi
  AuthManagerService authManager
  AuthenticationApi authenticationApi
  PersonResource personResource
  AuthResource authResource
  SecurityContext ctx

  Person portfolioAdmin = new Person().id(new PersonId().id(UUID.randomUUID())).email("padmin@isaan.example")
  Person superuser = new Person().id(new PersonId().id(UUID.randomUUID())).email("kornaphat@omu.example")
  Person someone = new Person().id(new PersonId().id(UUID.randomUUID())).email("juad@isaan.example")

  def setup() {
    personApi = Mock()
    authManager = Mock()
    authenticationApi = Mock()
    ctx = Mock()

    personResource = new PersonResource(personApi, Mock(GroupApi), Mock(ServiceAccountApi), authManager)
    authResource = new AuthResource(authenticationApi, authManager, personApi, Mock(AuthenticationRepository),
      Mock(AuthProviderCollection))

    authManager.isAnyAdmin(_ as UUID) >> true
    authManager.isAnyAdmin(_ as Person) >> true
    authManager.isOrgAdmin(superuser) >> true
    authManager.isOrgAdmin(superuser.id.id) >> true
    authManager.isOrgAdmin(portfolioAdmin) >> false
    authManager.isOrgAdmin(portfolioAdmin.id.id) >> false
    authManager.isOrgAdmin(someone.id.id) >> false
    personApi.get(superuser.email, _) >> superuser
    personApi.get(someone.email, _) >> someone
  }

  private void callerIs(Person caller) {
    authManager.from(ctx) >> caller
  }

  def "a portfolio admin cannot reset a superuser's password"() {
    given:
      callerIs(portfolioAdmin)
    when:
      authResource.resetPassword(superuser.id.id, new PasswordReset().password("tofu-and-char-siu"), ctx)
    then:
      thrown(ForbiddenException)
      0 * authenticationApi.resetPassword(*_)
  }

  def "a portfolio admin can still reset an ordinary person's password"() {
    given:
      callerIs(portfolioAdmin)
    when:
      def result = authResource.resetPassword(someone.id.id, new PasswordReset().password("tofu-and-char-siu"), ctx)
    then:
      1 * authenticationApi.resetPassword(someone.id.id, "tofu-and-char-siu", portfolioAdmin.id.id, false) >> someone
      result == someone
  }

  def "a superuser can reset another superuser's password"() {
    given:
      def other = new Person().id(new PersonId().id(UUID.randomUUID()))
      authManager.isOrgAdmin(other.id.id) >> true
      callerIs(superuser)
    when:
      authResource.resetPassword(other.id.id, new PasswordReset().password("always-wonder"), ctx)
    then:
      1 * authenticationApi.resetPassword(other.id.id, "always-wonder", superuser.id.id, false) >> other
  }

  def "a portfolio admin cannot replace a superuser's expired registration token"() {
    given:
      callerIs(portfolioAdmin)
    when:
      authResource.resetExpiredToken(superuser.email, ctx)
    then:
      thrown(ForbiddenException)
      0 * authenticationApi.resetExpiredRegistrationToken(_)
  }

  def "a portfolio admin can replace an ordinary person's expired registration token"() {
    given:
      callerIs(portfolioAdmin)
    when:
      def result = authResource.resetExpiredToken(someone.email, ctx)
    then:
      1 * authenticationApi.resetExpiredRegistrationToken(someone.email) >> "keep-silent"
      result.token == "keep-silent"
  }

  def "a portfolio admin cannot reset a superuser service account's token"() {
    given:
      callerIs(portfolioAdmin)
    when:
      personResource.resetSecurityToken(superuser.id.id, ctx)
    then:
      thrown(ForbiddenException)
      0 * personApi.resetServicePersonToken(_)
  }

  def "a superuser can reset a superuser service account's token"() {
    given:
      callerIs(superuser)
      def sa = new Person().id(new PersonId().id(UUID.randomUUID()))
      authManager.isOrgAdmin(sa.id.id) >> true
    when:
      def result = personResource.resetSecurityToken(sa.id.id, ctx)
    then:
      1 * personApi.resetServicePersonToken(sa.id.id) >> new CreatedServicePerson(sa, "fwend")
      result.token == "fwend"
  }

  def "a portfolio admin cannot get a superuser"() {
    given:
      callerIs(portfolioAdmin)
    when:
      personResource.getPerson(superuser.id.id.toString(), new PersonServiceDelegate.GetPersonHolder(), ctx)
    then:
      thrown(NotFoundException)
      0 * personApi.get(_ as UUID, _)
  }

  def "a portfolio admin can get an ordinary person and themselves"() {
    given:
      callerIs(portfolioAdmin)
    when:
      def other = personResource.getPerson(someone.id.id.toString(), new PersonServiceDelegate.GetPersonHolder(), ctx)
      def self = personResource.getPerson("self", new PersonServiceDelegate.GetPersonHolder(), ctx)
    then:
      1 * personApi.get(someone.id.id, _) >> someone
      1 * personApi.get(portfolioAdmin.id.id, _) >> portfolioAdmin
      other == someone
      self == portfolioAdmin
  }

  def "a portfolio admin's people search leaves out the superusers"() {
    given:
      callerIs(portfolioAdmin)
      def superusers = [superuser.id.id] as Set
    when:
      personResource.findPeople(new PersonServiceDelegate.FindPeopleHolder(), ctx)
    then:
      1 * personApi.superuserIds() >> superusers
      1 * personApi.search(_, _, _, _, _, _, _, superusers) >> new PersonApi.PersonPagination(0, [], [], [], [])
  }

  def "a superuser's people search includes everyone"() {
    given:
      callerIs(superuser)
    when:
      personResource.findPeople(new PersonServiceDelegate.FindPeopleHolder(), ctx)
    then:
      0 * personApi.superuserIds()
      1 * personApi.search(_, _, _, _, _, _, _, [] as Set) >> new PersonApi.PersonPagination(0, [], [], [], [])
  }

  def "a portfolio admin cannot update a superuser"() {
    given:
      callerIs(portfolioAdmin)
    when:
      personResource.updatePerson(superuser.id.id, new Person().email("padmin@isaan.example"),
        new PersonServiceDelegate.UpdatePersonHolder(), ctx)
    then:
      thrown(ForbiddenException)
      0 * personApi.update(*_)
    when:
      personResource.updatePersonV2(superuser.id.id, new UpdatePerson().email("padmin@isaan.example"), ctx)
    then:
      thrown(ForbiddenException)
      0 * personApi.updateV2(*_)
  }

  def "a portfolio admin can still update an ordinary person"() {
    given:
      callerIs(portfolioAdmin)
    when:
      personResource.updatePersonV2(someone.id.id, new UpdatePerson().name("Juad"), ctx)
    then:
      1 * personApi.updateV2(someone.id.id, _, portfolioAdmin.id.id) >> someone.id.id
  }
}
