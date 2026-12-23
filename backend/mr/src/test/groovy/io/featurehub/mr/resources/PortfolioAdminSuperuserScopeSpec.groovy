package io.featurehub.mr.resources

import io.featurehub.db.api.AuthenticationApi
import io.featurehub.db.api.GroupApi
import io.featurehub.db.api.PersonApi
import io.featurehub.db.password.PasswordPolicy
import io.featurehub.db.api.ServiceAccountApi
import io.featurehub.mr.api.PersonServiceDelegate
import io.featurehub.db.api.tokens.AccessTokenKind
import io.featurehub.mr.auth.AuthHolder
import io.featurehub.mr.auth.AuthManagerService
import io.featurehub.mr.auth.SessionToken
import io.featurehub.mr.model.CreatePersonDetails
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
  // in a group of portfolio B (e.g. an admin SDK service account in B's admin group), and in groups of both
  Person inOtherPortfolio = new Person().id(new PersonId().id(UUID.randomUUID())).email("chago@omu.example")
  Person inBoth = new Person().id(new PersonId().id(UUID.randomUUID())).email("tofu@omu.example")
  UUID portfolioA = UUID.randomUUID()
  UUID portfolioB = UUID.randomUUID()

  def setup() {
    personApi = Mock()
    authManager = Mock()
    authenticationApi = Mock()
    ctx = Mock()

    personResource = new PersonResource(personApi, Mock(GroupApi), Mock(ServiceAccountApi), authManager)
    authResource = new AuthResource(authenticationApi, authManager, personApi, Mock(AuthenticationRepository),
      Mock(AuthProviderCollection), new PasswordPolicy(8, 40, true, true, true, false))

    authManager.isAnyAdmin(_ as UUID) >> true
    authManager.isAnyAdmin(_ as Person) >> true
    authManager.isOrgAdmin(superuser) >> true
    authManager.isOrgAdmin(superuser.id.id) >> true
    authManager.isOrgAdmin(portfolioAdmin) >> false
    authManager.isOrgAdmin(portfolioAdmin.id.id) >> false
    authManager.isOrgAdmin(someone.id.id) >> false
    personApi.get(superuser.email, _) >> superuser
    personApi.get(someone.email, _) >> someone
    personApi.get(inOtherPortfolio.email, _) >> inOtherPortfolio
    personApi.get(inBoth.email, _) >> inBoth

    // the portfolio admin administers portfolio A only
    authManager.isPortfolioAdmin(portfolioA, portfolioAdmin.id.id) >> true
    authManager.isOrgAdmin(inOtherPortfolio.id.id) >> false
    authManager.isOrgAdmin(inBoth.id.id) >> false
    personApi.groupPortfolioIds(someone.id.id) >> ([portfolioA] as Set)
    personApi.groupPortfolioIds(inOtherPortfolio.id.id) >> ([portfolioB] as Set)
    personApi.groupPortfolioIds(inBoth.id.id) >> ([portfolioA, portfolioB] as Set)
  }

  private void callerIs(Person caller) {
    authManager.from(ctx) >> caller
  }

  def "a portfolio admin cannot reset a superuser's password"() {
    given:
      callerIs(portfolioAdmin)
    when:
      authResource.resetPassword(superuser.id.id, new PasswordReset().password("Tofu-and-Char-siu1"), ctx)
    then:
      thrown(ForbiddenException)
      0 * authenticationApi.resetPassword(*_)
  }

  def "a portfolio admin can still reset an ordinary person's password"() {
    given:
      callerIs(portfolioAdmin)
    when:
      def result = authResource.resetPassword(someone.id.id, new PasswordReset().password("Tofu-and-Char-siu1"), ctx)
    then:
      1 * authenticationApi.resetPassword(someone.id.id, "Tofu-and-Char-siu1", portfolioAdmin.id.id, false) >> someone
      result == someone
  }

  def "a superuser can reset another superuser's password"() {
    given:
      def other = new Person().id(new PersonId().id(UUID.randomUUID()))
      authManager.isOrgAdmin(other.id.id) >> true
      callerIs(superuser)
    when:
      authResource.resetPassword(other.id.id, new PasswordReset().password("Always-Wonder1"), ctx)
    then:
      1 * authenticationApi.resetPassword(other.id.id, "Always-Wonder1", superuser.id.id, false) >> other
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
      result.personId == someone.id.id
  }

  def "an unknown or deactivated person is not found, and nothing is renewed"() {
    given:
      callerIs(this."$callerName" as Person)
    when:
      authResource.resetExpiredToken("char-siu@isaan.example", ctx)
    then:
      thrown(NotFoundException)
      0 * authenticationApi.resetExpiredRegistrationToken(_)
    where:
      callerName << ['superuser', 'portfolioAdmin']
  }

  def "someone who is not an admin is refused before anything is looked up"() {
    given:
      def fwend = new Person().id(new PersonId().id(UUID.randomUUID())).email("fwend@isaan.example")
      callerIs(fwend)
    when:
      authResource.resetExpiredToken("char-siu@isaan.example", ctx)
    then:
      1 * authManager.isAnyAdmin(fwend) >> false
      thrown(ForbiddenException)
      0 * personApi.get(_ as String, _)
      0 * authenticationApi.resetExpiredRegistrationToken(_)
  }

  def "replacing the registration token of someone who has no token to replace is not found"() {
    given:
      callerIs(superuser)
      authenticationApi.resetExpiredRegistrationToken(email) >> null
    when:
      authResource.resetExpiredToken(email, ctx)
    then:
      thrown(NotFoundException)
    where:
      email << ["juad@isaan.example"]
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

  def "a portfolio admin cannot manage someone in a group of a portfolio they don't administer (#targetName)"() {
    given:
      callerIs(portfolioAdmin)
      Person target = this."$targetName"
    when:
      personResource.resetSecurityToken(target.id.id, ctx)
    then:
      thrown(ForbiddenException)
    when:
      authResource.resetPassword(target.id.id, new PasswordReset().password("keep-silent"), ctx)
    then:
      thrown(ForbiddenException)
    when:
      authResource.resetExpiredToken(target.email, ctx)
    then:
      thrown(ForbiddenException)
    when:
      personResource.updatePersonV2(target.id.id, new UpdatePerson().email("padmin@isaan.example"), ctx)
    then:
      thrown(ForbiddenException)
    when:
      personResource.updatePerson(target.id.id, new Person().email("padmin@isaan.example"),
        new PersonServiceDelegate.UpdatePersonHolder(), ctx)
    then:
      thrown(ForbiddenException)
      0 * personApi.resetServicePersonToken(_)
      0 * authenticationApi.resetPassword(*_)
      0 * authenticationApi.resetExpiredRegistrationToken(_)
      0 * personApi.updateV2(*_)
      0 * personApi.update(*_)
    where:
      targetName << ['inOtherPortfolio', 'inBoth']
  }

  def "a portfolio admin can still see someone in another portfolio's group"() {
    given:
      callerIs(portfolioAdmin)
    when:
      def found = personResource.getPerson(inOtherPortfolio.id.id.toString(), new PersonServiceDelegate.GetPersonHolder(), ctx)
    then:
      1 * personApi.get(inOtherPortfolio.id.id, _) >> inOtherPortfolio
      found == inOtherPortfolio
  }

  def "an admin of every portfolio the person is in can manage them"() {
    given:
      callerIs(portfolioAdmin)
      authManager.isPortfolioAdmin(portfolioB, portfolioAdmin.id.id) >> true
    when:
      def result = personResource.resetSecurityToken(inBoth.id.id, ctx)
    then:
      1 * personApi.resetServicePersonToken(inBoth.id.id) >> new CreatedServicePerson(inBoth, "char-siu")
      result.token == "char-siu"
  }

  def "a portfolio admin can manage someone in no group at all"() {
    given:
      callerIs(portfolioAdmin)
      def newcomer = new Person().id(new PersonId().id(UUID.randomUUID()))
      personApi.groupPortfolioIds(newcomer.id.id) >> ([] as Set)
    when:
      personResource.updatePersonV2(newcomer.id.id, new UpdatePerson().name("Uni"), ctx)
    then:
      1 * personApi.updateV2(newcomer.id.id, _, portfolioAdmin.id.id) >> newcomer.id.id
  }

  def "a portfolio admin's people search only includes registration tokens of people they may manage"() {
    given: "pending people in the caller's portfolio, in another portfolio, and in both"
      def tokens = [new PersonApi.PersonToken("abu-chicken", someone.id.id),
                    new PersonApi.PersonToken("kwong-pastry", inOtherPortfolio.id.id),
                    new PersonApi.PersonToken("chago", inBoth.id.id)]
      personApi.superuserIds() >> ([superuser.id.id] as Set)
      personApi.search(*_) >> new PersonApi.PersonPagination(3, [], [], tokens, [inBoth.id.id])
    when: "a portfolio admin searches"
      callerIs(portfolioAdmin)
      def result = personResource.findPeople(new PersonServiceDelegate.FindPeopleHolder(), ctx)
    then:
      result.outstandingRegistrations*.token == ["abu-chicken"]
  }

  def "a superuser's people search includes every outstanding registration token"() {
    given:
      def tokens = [new PersonApi.PersonToken("abu-chicken", someone.id.id),
                    new PersonApi.PersonToken("kwong-pastry", inOtherPortfolio.id.id)]
      personApi.search(*_) >> new PersonApi.PersonPagination(2, [], [], tokens, [inOtherPortfolio.id.id])
    when:
      callerIs(superuser)
      def result = personResource.findPeople(new PersonServiceDelegate.FindPeopleHolder(), ctx)
    then:
      result.outstandingRegistrations*.token == ["abu-chicken", "kwong-pastry"]
      result.outstandingRegistrations*.expired == [false, true]
  }

  private void callerUsesToken(Person caller) {
    callerIs(caller)
    ctx.getUserPrincipal() >> new AuthHolder(new SessionToken.Builder().person(caller)
      .sessionToken('fhp_lingling').kind(AccessTokenKind.PERSONAL).build())
  }

  def "a superuser's people search through a token never includes registration tokens"() {
    given:
      def tokens = [new PersonApi.PersonToken("abu-chicken", someone.id.id)]
      personApi.search(*_) >> new PersonApi.PersonPagination(1, [], [], tokens, [])
    when:
      callerUsesToken(superuser)
      def result = personResource.findPeople(new PersonServiceDelegate.FindPeopleHolder(), ctx)
    then:
      result.outstandingRegistrations.isEmpty()
  }

  def "a superuser can't create a person through a token, as the new person comes with a registration token"() {
    given:
      callerUsesToken(superuser)
    when:
      personResource.createPerson(new CreatePersonDetails().email("kornaphat@omuandco.example").personType(type),
        new PersonServiceDelegate.CreatePersonHolder(), ctx)
    then:
      thrown(ForbiddenException)
      0 * personApi.create(*_)
      0 * personApi.createServicePerson(*_)
    where:
      type << [PersonType.PERSON, PersonType.SERVICEACCOUNT]
  }
}
