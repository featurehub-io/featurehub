package io.featurehub.web.security.oauth

import cd.connect.app.config.ConfigKey
import cd.connect.app.config.DeclaredConfigResolver
import io.featurehub.utils.FallbackPropertyConfig
import io.featurehub.web.security.oauth.providers.*
import io.featurehub.web.security.oauth.providers.GithubProvider.Companion.PROVIDER_NAME
import jakarta.inject.Singleton
import jakarta.ws.rs.core.Feature
import jakarta.ws.rs.core.FeatureContext
import org.glassfish.jersey.internal.inject.AbstractBinder
import org.slf4j.LoggerFactory
import java.util.function.Consumer

class OAuth2Feature : Feature {
  // a comma separated list of valid providers
  @ConfigKey("oauth2.providers")
  protected var validProviderSources: List<String> = ArrayList()

  override fun configure(context: FeatureContext): Boolean {
    if (!oauth2ProvidersExist()) return false

    if (!validProviderSources.isEmpty()) {
      // stops the server, naming each setting that is missing or wrong, before anyone tries to sign in
      OAuth2ConfigCheck.check(validProviderSources)

      val providers: MutableList<Class<out OAuth2Provider>> = ArrayList()
      if (validProviderSources.contains(GoogleProvider.Companion.PROVIDER_NAME)) {
        providers.add(GoogleProvider::class.java)
      }
      if (validProviderSources.contains(AzureProvider.Companion.PROVIDER_NAME)) {
        providers.add(AzureProvider::class.java)
      }
      if (validProviderSources.contains(KeycloakProvider.Companion.PROVIDER_NAME)) {
        providers.add(KeycloakProvider::class.java)
      }
      if (validProviderSources.contains(PROVIDER_NAME)) {
        providers.add(GithubProvider::class.java)
      }
      if (validProviderSources.contains(GenericOAuthProvider.Companion.PROVIDER_NAME)) {
        providers.add(GenericOAuthProvider::class.java)
      }
      if (providers.isEmpty()) {
        throw RuntimeException("oauth2.providers list is not empty and contains unsupported oauth2 providers.")
      }
      // the providers' endpoints, fetched from their authorisation servers' metadata now where they use it
      val genericEndpoints = if (providers.contains(GenericOAuthProvider::class.java))
        GenericOAuthEndpoints.fromSettings().also { it.load() } else null
      val keycloakEndpoints = if (providers.contains(KeycloakProvider::class.java))
        KeycloakOAuthEndpoints.fromSettings().also { it.load() } else null

      context.register(OauthResource::class.java)
      context.register(object : AbstractBinder() {
        override fun configure() {
          genericEndpoints?.let { bind(it).to(GenericOAuthEndpoints::class.java) }
          keycloakEndpoints?.let { bind(it).to(KeycloakOAuthEndpoints::class.java) }

          // bind all the providers
          providers.forEach(Consumer { p: Class<out OAuth2Provider>? ->
            bind(p).to(
              OAuth2Provider::class.java
            ).`in`(Singleton::class.java)
          })

          // the class that allows discovery of the providers
          bind(OAuth2ProviderManager::class.java).to(OAuth2ProviderDiscovery::class.java).to(
            SSOProviderCollection::class.java
          ).`in`(Singleton::class.java)

          // nothing waits on a login unless the server binds its own (ranked higher)
          bind(NoLoginContinuation::class.java).to(SsoLoginContinuation::class.java).`in`(Singleton::class.java)
            .ranked(0)

          // now the outbound http request to validate authorization flow
          bind(OAuth2JerseyClient::class.java).to(OAuth2Client::class.java).`in`(Singleton::class.java)
        }
      })
    }

    return true
  }

  companion object {
    private val log = LoggerFactory.getLogger(OAuth2Feature::class.java)

    fun oauth2ProvidersExist(): Boolean {
      return FallbackPropertyConfig.getConfig("oauth2.providers") != null
    }
  }

  init {
    DeclaredConfigResolver.resolve(this)

    // ensure we don't have any spaces in our config
    validProviderSources = validProviderSources.map { it.trim() }.filter { it.isNotEmpty() }
  }
}
