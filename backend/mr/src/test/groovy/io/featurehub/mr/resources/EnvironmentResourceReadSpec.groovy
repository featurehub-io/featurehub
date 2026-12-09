package io.featurehub.mr.resources

import io.featurehub.db.api.ApplicationApi
import io.featurehub.db.api.EnvironmentApi
import io.featurehub.db.api.FillOpts
import io.featurehub.db.api.Opts
import io.featurehub.mr.api.EnvironmentServiceDelegate
import io.featurehub.mr.auth.AuthManagerService
import io.featurehub.mr.model.Application
import io.featurehub.mr.model.Environment
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.PersonId
import io.featurehub.mr.utils.ApplicationUtils
import jakarta.ws.rs.core.SecurityContext
import spock.lang.Specification

/**
 * Anyone in a group of the portfolio can read its environments, but the service accounts (with their API keys and SDK
 * URLs), decrypted webhook secrets and group permissions are only for those who administer the portfolio.
 */
class EnvironmentResourceReadSpec extends Specification {
  AuthManagerService authManager
  EnvironmentApi environmentApi
  ApplicationApi applicationApi
  EnvironmentResource resource
  SecurityContext ctx
  Person ling = new Person().id(new PersonId().id(UUID.randomUUID())).name("lingling kwong")
  UUID envId = UUID.randomUUID()
  UUID appId = UUID.randomUUID()
  UUID portfolioId = UUID.randomUUID()

  static final List<FillOpts> adminOnly = [FillOpts.Acls, FillOpts.ServiceAccounts, FillOpts.SdkURL]

  def setup() {
    authManager = Mock()
    environmentApi = Mock()
    applicationApi = Mock()
    ctx = Mock()
    authManager.from(ctx) >> ling
    applicationApi.getApplication(appId, _) >> new Application().id(appId).portfolioId(portfolioId)
    resource = new EnvironmentResource(authManager, environmentApi, applicationApi, new ApplicationUtils(authManager, applicationApi))
  }

  EnvironmentServiceDelegate.GetEnvironmentHolder everything() {
    return new EnvironmentServiceDelegate.GetEnvironmentHolder(includeAcls: true, includeFeatures: true,
      includeServiceAccounts: true, includeSdkUrl: true, includeDetails: true)
  }

  def "someone who does not administer the portfolio gets the environment without its service accounts, keys or group permissions"() {
    given:
      authManager.isOrgAdmin(ling) >> false
      authManager.isPortfolioAdminOfEnvironment(envId, ling) >> false
      Opts asked = null
    when:
      def result = resource.getEnvironment(envId, everything(), ctx)
    then:
      1 * environmentApi.get(envId, _, ling) >> { args -> asked = args[1]; new Environment().id(envId) }
      result.id == envId
      adminOnly.every { !asked.contains(it) }
      asked.contains(FillOpts.Features)
      asked.contains(FillOpts.Details)
  }

  def "a portfolio or org admin gets everything they ask for"() {
    given:
      authManager.isOrgAdmin(ling) >> orgAdmin
      authManager.isPortfolioAdminOfEnvironment(envId, ling) >> portfolioAdmin
      Opts asked = null
    when:
      resource.getEnvironment(envId, everything(), ctx)
    then:
      1 * environmentApi.get(envId, _, ling) >> { args -> asked = args[1]; new Environment().id(envId) }
      adminOnly.every { asked.contains(it) }
    where:
      orgAdmin | portfolioAdmin
      true     | false
      false    | true
  }

  def "asking for nothing sensitive needs no admin check"() {
    when:
      resource.getEnvironment(envId, new EnvironmentServiceDelegate.GetEnvironmentHolder(includeFeatures: true), ctx)
    then:
      0 * authManager.isPortfolioAdminOfEnvironment(*_)
      1 * environmentApi.get(envId, Opts.opts(FillOpts.Features), ling) >> new Environment().id(envId)
  }

  def "listing environments only shows group permissions to those who administer the portfolio"() {
    given:
      authManager.isOrgAdmin(ling) >> false
      authManager.isPortfolioAdmin(portfolioId, ling, null) >> portfolioAdmin
      Opts asked = null
    when:
      resource.findEnvironments(appId,
        new EnvironmentServiceDelegate.FindEnvironmentsHolder(includeAcls: true, includeDetails: true), ctx)
    then:
      1 * environmentApi.search(appId, _, _, _, ling) >> { args -> asked = args[3]; [] }
      asked.contains(FillOpts.Acls) == portfolioAdmin
      asked.contains(FillOpts.Details)
    where:
      portfolioAdmin << [false, true]
  }
}
