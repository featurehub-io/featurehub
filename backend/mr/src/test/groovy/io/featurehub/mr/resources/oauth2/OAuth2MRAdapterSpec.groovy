package io.featurehub.mr.resources.oauth2

import io.featurehub.db.api.*
import io.featurehub.mr.auth.AuthenticationRepository
import io.featurehub.mr.model.CreateGroup
import io.featurehub.mr.model.Group
import io.featurehub.mr.model.Organization
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.PersonId
import io.featurehub.mr.model.Portfolio
import io.featurehub.mr.model.UpdatePerson
import io.featurehub.mr.utils.PortfolioUtils
import org.apache.commons.lang3.RandomStringUtils
import spock.lang.Specification

class OAuth2MRAdapterSpec extends Specification {
  PersonApi personApi
  AuthenticationApi authenticationApi
  PortfolioApi portfolioApi
  GroupApi groupApi
  AuthenticationRepository authenticationRepository
  PortfolioUtils portfolioUtils
  OrganizationApi orgApi
  OAuth2MRAdapter adapter
  Person person
  String email
  String uname
  String apiToken

  def setup() {
    personApi = Mock()
    authenticationRepository = Mock()
    authenticationApi = Mock()
    portfolioUtils = Mock()
    portfolioApi = Mock()
    groupApi = Mock()
    orgApi = Mock()

    adapter = new OAuth2MRAdapter(personApi, authenticationApi, portfolioApi, groupApi, authenticationRepository, portfolioUtils, orgApi)

    email = RandomStringUtils.randomAlphabetic(10) + "@example.com"
    uname = RandomStringUtils.randomAlphabetic(20)
    person = new Person().id(new PersonId(id: UUID.randomUUID()))
    apiToken = "1234"
  }

  def "a user tries to login but the creation-first policy is on and they don't exist"() {
    when:
      def response = adapter.successfulCompletion(email, "me", true, "http://failure", "http://success", "provider")
    then: "we check if we have the person"
      1 * personApi.get(email, _) >> null
    and: "no other mocks called"
      0 * _
    and:
      response.status == 302
      response.location?.toString() == "http://failure"
  }

  def "a login creates a new user by default"() {
    when:
      def response = adapter.successfulCompletion(email, "me", false, "http://failure", "http://success", "provider")
    then: "we check if we have the person"
      1 * personApi.get(email, _) >> null
    and: "we aren't the 1st person"
      1 * personApi.noUsersExist() >> false
    and: "creating their person object is ok"
      1 * personApi.create(email, "me", null)
    and: "they can register the person"
      1 * authenticationApi.register("me", email, null, null) >> person
    and: "we stash their session"
      1 * authenticationRepository.put(person) >> apiToken
    and: "no other mocks called"
      0 * _
    and: "the result is as expected"
      response.getHeaderString("location") == "http://success"
      response.status == 302
      response.getCookies()["bearer-token"] != null
  }

  def "the first person to log in is made a superuser, and an admin of the portfolio made at setup"() {
    given:
      def org = new Organization().id(UUID.randomUUID()).name("Omu & Co")
      def portfolio = new Portfolio().id(UUID.randomUUID()).name("Kwong Pastry")
      def admins = new Group().id(UUID.randomUUID())
    when:
      def response = adapter.successfulCompletion(email, "Lingling Kwong", false, "http://failure", "http://success", "provider")
    then:
      1 * personApi.get(email, _) >> null
      1 * personApi.noUsersExist() >> true
      1 * personApi.create(email, "Lingling Kwong", null)
      1 * authenticationApi.register("Lingling Kwong", email, null, null) >> person
      1 * orgApi.get() >> org
      1 * groupApi.createOrgAdminGroup(org.id, _, person) >> admins
      1 * groupApi.systemAddPersonsToGroup(admins.id, [person.id.id], _)
      1 * portfolioApi.findPortfolios(null, _, _, person.id.id) >> [portfolio]
      1 * portfolioUtils.formatPortfolioAdminGroupName("Kwong Pastry") >> "Kwong Pastry Administrators"
      1 * groupApi.createGroup(portfolio.id, { CreateGroup g -> g.admin && g.name == "Kwong Pastry Administrators" }, person)
      1 * authenticationRepository.put(person) >> apiToken
      0 * _
      response.getHeaderString("location") == "http://success"
  }

  def "a user who already exists logs in"() {
    given:
      person.version(15)
    when:
      def response = adapter.successfulCompletion(email, uname, false, "http://failure", "http://success", "provider")
    then: "we check if we have the person"
      1 * personApi.get(email, _) >> person
    and: "it tries to update the user's name"
      1 * personApi.updateV2(person.id.id, { UpdatePerson up ->
        up.version == person.version
        up.name == uname
      }, person.id.id)
    and: "it acks we have authenticated"
      1 * authenticationApi.updateLastAuthenticated(person.id.id)
    and: "we stash their session"
      1 * authenticationRepository.put(person) >> apiToken
    and: "no other mocks called"
      0 * _
    and: "the result is as expected"
      response.getHeaderString("location") == "http://success"
      response.status == 302
      response.getCookies()["bearer-token"] != null
  }

  def "an existing user requiring a password reset has it cleared and password scrambled when password login is enabled"() {
    given:
      person.version(15).passwordRequiresReset(true)
    when:
      def response = adapter.successfulCompletion(email, uname, false, "http://failure", "http://success", "provider")
    then:
      1 * personApi.get(email, _) >> person
      1 * personApi.updateV2(person.id.id, _, person.id.id)
      1 * authenticationApi.updateLastAuthenticated(person.id.id)
      1 * authenticationApi.clearPasswordResetAfterSsoLogin(person.id.id, true) >> true
      1 * authenticationRepository.put({ Person p -> !p.passwordRequiresReset }) >> apiToken
      0 * _
      response.getHeaderString("location") == "http://success"
  }

  def "an existing user requiring a password reset has it cleared without scrambling when password login is disabled"() {
    given:
      person.version(15).passwordRequiresReset(true)
      adapter.passwordLoginDisabled = true
    when:
      def response = adapter.successfulCompletion(email, uname, false, "http://failure", "http://success", "provider")
    then:
      1 * personApi.get(email, _) >> person
      1 * personApi.updateV2(person.id.id, _, person.id.id)
      1 * authenticationApi.updateLastAuthenticated(person.id.id)
      1 * authenticationApi.clearPasswordResetAfterSsoLogin(person.id.id, false) >> true
      1 * authenticationRepository.put({ Person p -> !p.passwordRequiresReset }) >> apiToken
      0 * _
      response.getHeaderString("location") == "http://success"
  }

  def "the session cookie is SameSite=Lax and Secure when the admin app is served over https"() {
    given:
      person.version(15)
      personApi.get(email, _) >> person
      authenticationRepository.put(person) >> apiToken
    when:
      def response = adapter.successfulCompletion(email, uname, false, "https://kwong-pastry.example.com/oauth2-failure", successUrl, "provider")
    then:
      def cookie = response.getCookies()["bearer-token"]
      cookie.value == apiToken
      cookie.sameSite == jakarta.ws.rs.core.NewCookie.SameSite.LAX
      cookie.secure == secure
      !cookie.httpOnly // the admin app reads it
    where:
      successUrl                          | secure
      "https://kwong-pastry.example.com/" | true
      "http://localhost:8085/"            | false
  }
}
