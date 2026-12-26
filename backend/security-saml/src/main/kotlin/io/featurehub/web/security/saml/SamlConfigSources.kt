package io.featurehub.web.security.saml

interface SamlConfigSources {
  fun getSourceFromRegistrationId(registrationId: String): SamlServiceProviderConfig?

  /** true for a provider this has, but can't use yet, as its identity provider's metadata couldn't be fetched */
  fun isUnreachable(registrationId: String): Boolean = false
}
