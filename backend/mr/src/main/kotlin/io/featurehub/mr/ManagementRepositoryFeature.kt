package io.featurehub.mr

import io.featurehub.app.db.utils.CommonDbFeature
import io.featurehub.db.scheduledrollout.ScheduledRolloutPollerFeature
import io.featurehub.db.services.PersonalAccessTokenFeature
import io.featurehub.mr.api.ScimServiceDelegate
import io.featurehub.mr.api.ScimServiceDelegator
import io.featurehub.mr.scim.ScimAdminResource
import io.featurehub.mr.scim.ScimGroupResource
import io.featurehub.mr.scim.ScimResource
import io.featurehub.db.utils.ApiToSqlApiBinder
import io.featurehub.db.utils.ComplexUpdateMigrations
import io.featurehub.encryption.WebhookEncryptionFeature
import io.featurehub.lifecycle.WebBaggageSource
import io.featurehub.messaging.InternalDeliveryFeature
import io.featurehub.mr.api.*
import io.featurehub.web.security.saml.SamlRequestStore
import io.featurehub.mr.resources.EnvironmentPolicyResource
import io.featurehub.mr.resources.FeatureFilterResource
import io.featurehub.mr.auth.*
import io.featurehub.mr.events.EventingFeature
import io.featurehub.mr.fhos.DachaPublisherConfigSource
import io.featurehub.mr.mcp.FeatureHubMcpTools
import io.featurehub.mr.mcp.McpChallengeFilter
import io.featurehub.mr.mcp.McpDiscoveryResource
import io.featurehub.mr.mcp.McpResource
import io.featurehub.mr.mcp.oauth.McpAuthorisationFlow
import io.featurehub.mr.mcp.oauth.McpAuthorisationResource
import io.featurehub.mr.mcp.oauth.McpClientMetadataDocuments
import io.featurehub.mr.mcp.oauth.McpClientRegistrations
import io.featurehub.mr.mcp.oauth.McpLoginContinuation
import io.featurehub.mr.resources.*
import io.featurehub.mr.resources.oauth2.OAuth2MRAdapter
import io.featurehub.mr.resources.oauth2.SsoPersonResolver
import io.featurehub.mr.utils.ApplicationUtils
import io.featurehub.mr.utils.PortfolioFeaturePermissionUtils
import io.featurehub.mr.utils.PortfolioAuthUtils
import io.featurehub.mr.utils.PortfolioAuthUtilsImpl
import io.featurehub.mr.utils.PortfolioUtils
import io.featurehub.mr.utils.PortfolioUtilsImpl
import io.featurehub.mr.webhook.ManagementRepositoryWebhookFeature
import io.featurehub.rest.CacheControlFilter
import io.featurehub.rest.CorsFilter
import io.featurehub.systemcfg.KnownSystemConfigSource
import io.featurehub.web.security.oauth.*
import io.featurehub.web.security.oauth.OAuth2Feature.Companion.oauth2ProvidersExist
import io.featurehub.web.security.saml.SamlEnvironmentalFeature
import io.featurehub.web.security.saml.SamlEnvironmentalFeature.Companion.samlProvidersExist
import jakarta.inject.Singleton
import jakarta.ws.rs.core.Feature
import jakarta.ws.rs.core.FeatureContext
import org.glassfish.jersey.internal.inject.AbstractBinder

class ManagementRepositoryFeature : Feature {
  override fun configure(context: FeatureContext): Boolean {
    listOf( //ValidationFeature.class,
      SystemConfigServiceDelegator::class.java,
      TrackEventsServiceDelegator::class.java,
      ApplicationServiceDelegator::class.java,
      FeatureHistoryServiceDelegator::class.java,
      WebhookServiceDelegator::class.java,
      AuthServiceDelegator::class.java,
      EnvironmentFeatureServiceDelegator::class.java,
      EnvironmentServiceDelegator::class.java,
      Environment2ServiceDelegator::class.java,
      FeatureServiceDelegator::class.java,
      GroupServiceDelegator::class.java,
      PersonServiceDelegator::class.java,
      PortfolioServiceDelegator::class.java,
      ServiceAccountServiceDelegator::class.java,
      SetupServiceDelegator::class.java,
      UserStateServiceDelegator::class.java,
      ApplicationRolloutStrategyServiceDelegator::class.java,
      PortfolioRolloutStrategyServiceDelegator::class.java,
      FeatureGroupServiceDelegator::class.java,
      FeatureFilterServiceDelegator::class.java,
      EnvironmentPolicyServiceDelegator::class.java,
      PersonalAccessTokenServiceDelegator::class.java,
      ScimServiceDelegator::class.java,
      ScimResource::class.java,
      ScimGroupResource::class.java,
      McpSessionServiceDelegator::class.java,
      McpResource::class.java,
      McpDiscoveryResource::class.java,
      McpAuthorisationResource::class.java,
      McpChallengeFilter::class.java,
      NotificationServiceDelegator::class.java,
      SearchServiceDelegator::class.java,
      ScheduledRolloutServiceDelegator::class.java,
      CopyStrategiesServiceDelegator::class.java,
      CorsFilter::class.java,
      CacheControlFilter::class.java,
      AdminUiLevelFilter::class.java,
      TokenValueNoStoreFilter::class.java,  //      ConstraintExceptionHandler.class,
      AuthApplicationEventListener::class.java,
      OAuth2Feature::class.java,
      SamlEnvironmentalFeature::class.java,
      AuthProvidersFeature::class.java,
      WebhookEncryptionFeature::class.java
    ).forEach { componentClass: Class<out Any?>? -> context.register(componentClass) }

    context.register(CacheServiceDelegator::class.java)
    if (ScheduledRolloutTickNowResource.enabled) context.register(ScheduledRolloutTickNowResource::class.java)

    // MR's Dacha2 API (MRDacha2ApiFeature) is deliberately not registered here: this feature is shared with
    // party-server, whose Dacha2 reads MR in-process and must not have the API mounted on any port. Standalone MR
    // mounts it itself (see io.featurehub.Application).

    context.register(CommonDbFeature::class.java)
    context.register(ApiToSqlApiBinder::class.java)
    context.register(PersonalAccessTokenFeature::class.java)
    context.register(ScheduledRolloutPollerFeature::class.java)
    context.register(ComplexUpdateMigrations())
    context.register(EventingFeature::class.java)
    context.register(ManagementRepositoryWebhookFeature::class.java)
    context.register(InternalDeliveryFeature::class.java)

    context.register(object : AbstractBinder() {
      override fun configure() {

        if (oauth2ProvidersExist() || samlProvidersExist()) {
          bind(AuthProviders::class.java).to(AuthProviderCollection::class.java).`in`(Singleton::class.java)
        } else {
          bind(NoAuthProviders::class.java).to(AuthProviderCollection::class.java).`in`(Singleton::class.java)
        }

        // FHOS config, do not configure in SaaS.
        bind(DachaPublisherConfigSource::class.java).to(KnownSystemConfigSource::class.java).`in`(Singleton::class.java)

        bind(BaggageSourceAuth::class.java).to(WebBaggageSource::class.java).`in`(Singleton::class.java)
        bind(OAuth2MRAdapter::class.java).to(SSOCompletionListener::class.java).to(SsoPersonResolver::class.java)
          .`in`(Singleton::class.java)
        bind(DatabaseAuthRepository::class.java).to(AuthenticationRepository::class.java).`in`(
          Singleton::class.java
        )
        bind(PortfolioAuthUtilsImpl::class.java).to(PortfolioAuthUtils::class.java).`in`(Singleton::class.java)
        bind(PortfolioUtilsImpl::class.java).to(PortfolioUtils::class.java).`in`(Singleton::class.java)
        bind(AuthManager::class.java).to(AuthManagerService::class.java).`in`(Singleton::class.java)
        bind(TokenAuthenticator::class.java).to(TokenAuthenticator::class.java).`in`(Singleton::class.java)
        // above the in-memory store SAML binds, so every MR shares the SAML requests and used assertions
        bind(DatabaseSamlRequestStore::class.java).to(SamlRequestStore::class.java).`in`(Singleton::class.java)
          .ranked(10)
        bind(PersonalAccessTokenResource::class.java).to(PersonalAccessTokenServiceDelegate::class.java).`in`(
          Singleton::class.java
        )
        bind(ScimAdminResource::class.java).to(ScimServiceDelegate::class.java).`in`(Singleton::class.java)
        bind(McpSessionResource::class.java).to(McpSessionServiceDelegate::class.java).`in`(Singleton::class.java)
        bind(FeatureHubMcpTools::class.java).to(FeatureHubMcpTools::class.java).`in`(Singleton::class.java)
        bind(McpClientRegistrations::class.java).to(McpClientRegistrations::class.java).`in`(Singleton::class.java)
        bind(McpClientMetadataDocuments::class.java).to(McpClientMetadataDocuments::class.java).`in`(Singleton::class.java)
        bind(McpAuthorisationFlow::class.java).to(McpAuthorisationFlow::class.java).`in`(Singleton::class.java)
        // SSO logins started from the MCP login page come back to it (the security modules bind a no-op at rank 0)
        bind(McpLoginContinuation::class.java).to(SsoLoginContinuation::class.java).`in`(Singleton::class.java)
          .ranked(10)
        bind(ScheduledRolloutResource::class.java).to(ScheduledRolloutServiceDelegate::class.java).`in`(Singleton::class.java)
        bind(CopyStrategiesResource::class.java).to(CopyStrategiesServiceDelegate::class.java).`in`(Singleton::class.java)
        bind(NotificationResource::class.java).to(NotificationServiceDelegate::class.java).`in`(Singleton::class.java)
        bind(SearchResource::class.java).to(SearchServiceDelegate::class.java).`in`(Singleton::class.java)
        bind(ApplicationResource::class.java).to(ApplicationServiceDelegate::class.java).`in`(
          Singleton::class.java
        )
        bind(FeatureGroupResource::class.java).to(FeatureGroupServiceDelegate::class.java).`in`(
          Singleton::class.java
        )
        bind(FeatureFilterResource::class.java).to(FeatureFilterServiceDelegate::class.java).`in`(
          Singleton::class.java
        )
        bind(EnvironmentPolicyResource::class.java).to(EnvironmentPolicyServiceDelegate::class.java).`in`(
          Singleton::class.java
        )
        bind(PortfolioFeaturePermissionUtils::class.java).to(PortfolioFeaturePermissionUtils::class.java).`in`(
          Singleton::class.java
        )
        bind(CacheResource::class.java).to(CacheServiceDelegate::class.java).`in`(Singleton::class.java)
        bind(SystemConfigResource::class.java).to(SystemConfigServiceDelegate::class.java).`in`(Singleton::class.java)
        bind(TrackEventResource::class.java).to(TrackEventsServiceDelegate::class.java).`in`(Singleton::class.java)
        bind(AuthResource::class.java).to(AuthServiceDelegate::class.java).`in`(Singleton::class.java)
        bind(WebhookResource::class.java).to(WebhookServiceDelegate::class.java).`in`(Singleton::class.java)
        bind(EnvironmentFeatureResource::class.java).to(
          EnvironmentFeatureServiceDelegate::class.java
        ).`in`(Singleton::class.java)
        bind(UserStateResource::class.java).to(UserStateServiceDelegate::class.java).`in`(
          Singleton::class.java
        )
        bind(EnvironmentResource::class.java).to(EnvironmentServiceDelegate::class.java).`in`(
          Singleton::class.java
        )
        bind(Environment2Resource::class.java).to(Environment2ServiceDelegate::class.java).`in`(
          Singleton::class.java
        )
        bind(FeatureHistoryResource::class.java).to(FeatureHistoryServiceDelegate::class.java).`in`(Singleton::class.java)
        bind(FeatureResource::class.java).to(FeatureServiceDelegate::class.java).`in`(Singleton::class.java)
        bind(GroupResource::class.java).to(GroupServiceDelegate::class.java).`in`(Singleton::class.java)
        bind(PersonResource::class.java).to(PersonServiceDelegate::class.java).`in`(Singleton::class.java)
        bind(PortfolioResource::class.java).to(PortfolioServiceDelegate::class.java).`in`(
          Singleton::class.java
        )
        bind(ApplicationRolloutStrategyResource::class.java).to(ApplicationRolloutStrategyServiceDelegate::class.java).`in`(
          Singleton::class.java
        )
        bind(PortfolioRolloutStrategyResource::class.java).to(PortfolioRolloutStrategyServiceDelegate::class.java).`in`(
          Singleton::class.java
        )
        // ranked below the one a host may bind
        bind(NoApiKeysScreenConfig::class.java).to(ApiKeysScreenConfig::class.java).`in`(Singleton::class.java).ranked(-1)
        bind(ServiceAccountResource::class.java).to(ServiceAccountServiceDelegate::class.java).`in`(
          Singleton::class.java
        )
        bind(SetupResource::class.java).to(SetupServiceDelegate::class.java).`in`(Singleton::class.java)
        bind(ApplicationUtils::class.java).to(ApplicationUtils::class.java).`in`(Singleton::class.java)
        bind(BlankProviderCollection::class.java).to(SSOProviderCollection::class.java).`in`(
          Singleton::class.java
        )
      }
    })
    return true
  }
}
