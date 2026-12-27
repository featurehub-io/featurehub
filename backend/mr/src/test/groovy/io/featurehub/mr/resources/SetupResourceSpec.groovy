package io.featurehub.mr.resources

import io.featurehub.db.api.AuthenticationApi
import io.featurehub.db.api.GroupApi
import io.featurehub.db.api.OrganizationApi
import io.featurehub.db.api.PersonApi
import io.featurehub.db.api.PortfolioApi
import io.featurehub.db.api.SetupApi
import io.featurehub.mr.auth.AuthenticationRepository
import io.featurehub.mr.model.CreatePortfolio
import io.featurehub.mr.model.Organization
import io.featurehub.mr.model.Portfolio
import io.featurehub.mr.model.SetupSiteAdmin
import io.featurehub.mr.utils.PortfolioUtilsImpl
import io.featurehub.web.security.oauth.AuthProviderCollection
import io.featurehub.web.security.oauth.AuthProviderSource
import jakarta.ws.rs.BadRequestException
import spock.lang.Specification

/**
 * Setting up a site that signs in only through SSO (no email address in the setup request) creates the organisation
 * and portfolio but no person: the first person to sign in becomes the admin. Once the organisation exists setup can
 * never be run again, so nothing may fail after it is created.
 */
class SetupResourceSpec extends Specification {
  OrganizationApi organizationApi
  PortfolioApi portfolioApi
  GroupApi groupApi
  AuthProviderCollection providers
  SetupResource resource

  def setup() {
    organizationApi = Mock(OrganizationApi)
    portfolioApi = Mock(PortfolioApi)
    groupApi = Mock(GroupApi)
    providers = Mock(AuthProviderCollection)
    resource = new SetupResource(Mock(SetupApi), Mock(AuthenticationApi), organizationApi, portfolioApi, groupApi,
      Mock(AuthenticationRepository), Mock(PersonApi), new PortfolioUtilsImpl(), providers)
  }

  AuthProviderSource provider(String code, String redirect) {
    def source = Mock(AuthProviderSource)
    source.code >> code
    source.redirectUrl >> redirect
    return source
  }

  SetupSiteAdmin ssoSetup(String authProvider = null) {
    return new SetupSiteAdmin().organizationName("kwong pastry").portfolio("omu&co").authProvider(authProvider)
  }

  def "an SSO-only setup creates the organisation and portfolio, with no person, and sends them to sign in"() {
    given: "one SSO provider is configured"
      providers.codes >> ["oauth2-lingling"]
      providers.find("oauth2-lingling") >> provider("oauth2-lingling", "https://sso.example/ling")
    when:
      def result = resource.setupSiteAdmin(ssoSetup())
    then:
      1 * organizationApi.hasOrganisation() >> false
      1 * organizationApi.save({ Organization o -> o.name == "kwong pastry" }) >> new Organization().id(UUID.randomUUID())
      1 * portfolioApi.createPortfolio({ CreatePortfolio p -> p.name == "omu&co" }, _, null) >>
        new Portfolio().id(UUID.randomUUID()).name("omu&co")
    and: "the first person to sign in creates the admin groups"
      0 * groupApi._
    and:
      result.redirectUrl == "https://sso.example/ling"
      result.accessToken == null
  }

  def "an SSO setup naming a provider that does not exist creates nothing, so setup can be tried again"() {
    given:
      providers.find("orm-provider") >> null
    when:
      resource.setupSiteAdmin(ssoSetup("orm-provider"))
    then:
      1 * organizationApi.hasOrganisation() >> false
      thrown(BadRequestException)
      0 * organizationApi.save(_)
      0 * portfolioApi._
      0 * groupApi._
  }

  def "AI assistants are only offered where system config is on, as that is the only way to let anyone connect"() {
    expect:
      resource.capabilityInfo(true)["mcp"] == "true"
      resource.capabilityInfo(false)["mcp"] == "false"
      resource.capabilityInfo(false)["system.config"] == "false"
      resource.capabilityInfo(true).keySet().containsAll(["personal-access-tokens", "trackingId", "webhook.features"])
      resource.capabilityInfo(true)["scheduled-rollouts"] == "true"
      resource.capabilityInfo(true)["copy-strategies"] == "true"
  }
}
