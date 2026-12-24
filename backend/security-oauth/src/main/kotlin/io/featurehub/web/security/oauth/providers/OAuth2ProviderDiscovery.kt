package io.featurehub.web.security.oauth.providers

import io.featurehub.web.security.oauth.SSOProviderCollection

interface OAuth2ProviderDiscovery : SSOProviderCollection {
  fun getProvider(id: String?): OAuth2Provider?
  fun getProviderFromState(state: String): OAuth2Provider?

  /**
   * The provider's authorization URL carrying [state], or null if there is no such provider.
   */
  fun authorizationUrl(provider: String, state: String): String? = authorizationUrl(provider, state, false)

  /** with [freshLogin], the provider is asked to authenticate the person again (prompt=login, max_age=0) */
  fun authorizationUrl(provider: String, state: String, freshLogin: Boolean): String?
}
