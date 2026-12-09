package io.featurehub.mr.resources

import io.featurehub.db.api.ApplicationApi
import io.featurehub.db.api.EnvironmentApi
import io.featurehub.db.api.FillOpts
import io.featurehub.db.api.Opts
import io.featurehub.encryption.WebhookEncryptionFeature
import io.featurehub.mr.api.EnvironmentServiceDelegate
import io.featurehub.mr.auth.AuthManagerService
import io.featurehub.mr.model.Environment
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.PersonId
import io.featurehub.mr.utils.ApplicationUtils
import jakarta.ws.rs.core.SecurityContext
import spock.lang.Specification

/**
 * Anyone in a group of the portfolio can read its environments, service accounts and API keys included, but only those
 * who can edit the webhooks (org and portfolio admins) get the webhook details decrypted.
 */
class EnvironmentResourceReadSpec extends Specification {
  AuthManagerService authManager
  EnvironmentApi environmentApi
  EnvironmentResource resource
  SecurityContext ctx
  Person ling = new Person().id(new PersonId().id(UUID.randomUUID())).name("lingling kwong")
  UUID envId = UUID.randomUUID()

  def setup() {
    System.setProperty(WebhookEncryptionFeature.webhookDecryptionEnabled, "true")
    authManager = Mock()
    environmentApi = Mock()
    ctx = Mock()
    authManager.from(ctx) >> ling
    def applicationApi = Mock(ApplicationApi)
    resource = new EnvironmentResource(authManager, environmentApi, applicationApi, new ApplicationUtils(authManager, applicationApi))
  }

  def cleanup() {
    System.clearProperty(WebhookEncryptionFeature.webhookDecryptionEnabled)
  }

  EnvironmentServiceDelegate.GetEnvironmentHolder everything() {
    return new EnvironmentServiceDelegate.GetEnvironmentHolder(includeAcls: true, includeFeatures: true,
      includeServiceAccounts: true, includeSdkUrl: true, includeDetails: true, decryptWebhookDetails: true)
  }

  def "someone who does not administer the portfolio gets the service accounts and keys, but not decrypted webhook details"() {
    given:
      authManager.isOrgAdmin(ling) >> false
      authManager.isPortfolioAdminOfEnvironment(envId, ling) >> false
      Opts asked = null
    when:
      def result = resource.getEnvironment(envId, everything(), ctx)
    then:
      1 * environmentApi.get(envId, _, ling) >> { args -> asked = args[1]; new Environment().id(envId) }
      result.id == envId
      !asked.contains(FillOpts.DecryptWebhookDetails)
      [FillOpts.ServiceAccounts, FillOpts.SdkURL, FillOpts.Acls, FillOpts.Features, FillOpts.Details].every { asked.contains(it) }
  }

  def "a portfolio or org admin gets the webhook details decrypted"() {
    given:
      authManager.isOrgAdmin(ling) >> orgAdmin
      authManager.isPortfolioAdminOfEnvironment(envId, ling) >> portfolioAdmin
      Opts asked = null
    when:
      resource.getEnvironment(envId, everything(), ctx)
    then:
      1 * environmentApi.get(envId, _, ling) >> { args -> asked = args[1]; new Environment().id(envId) }
      asked.contains(FillOpts.DecryptWebhookDetails)
      asked.contains(FillOpts.ServiceAccounts)
    where:
      orgAdmin | portfolioAdmin
      true     | false
      false    | true
  }

  def "with decryption switched off, nobody gets the webhook details decrypted"() {
    given:
      System.setProperty(WebhookEncryptionFeature.webhookDecryptionEnabled, "false")
      authManager.isOrgAdmin(ling) >> true
      Opts asked = null
    when:
      resource.getEnvironment(envId, everything(), ctx)
    then:
      1 * environmentApi.get(envId, _, ling) >> { args -> asked = args[1]; new Environment().id(envId) }
      !asked.contains(FillOpts.DecryptWebhookDetails)
  }

  def "not asking for decrypted details needs no admin check"() {
    when:
      resource.getEnvironment(envId, new EnvironmentServiceDelegate.GetEnvironmentHolder(includeServiceAccounts: true), ctx)
    then:
      0 * authManager.isOrgAdmin(_)
      0 * authManager.isPortfolioAdminOfEnvironment(*_)
      1 * environmentApi.get(envId, Opts.opts(FillOpts.ServiceAccounts), ling) >> new Environment().id(envId)
  }
}
