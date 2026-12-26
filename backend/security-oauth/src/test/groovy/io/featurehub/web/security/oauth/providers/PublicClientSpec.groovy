package io.featurehub.web.security.oauth.providers

import cd.connect.app.config.ThreadLocalConfigurationSource
import spock.lang.Specification

/** a client its provider doesn't give a secret (a public client), with the setting left out or blank */
class PublicClientSpec extends Specification {
  def cleanup() {
    ThreadLocalConfigurationSource.clearContext()
  }

  def "the generic provider and keycloak work without a secret"() {
    given:
      def settings = [
        "oauth2.redirectUrl"                           : "https://kwong-pastry.example.com/oauth/auth",
        "oauth2.providers.generic.id"                  : "fwend",
        "oauth2.providers.generic.auth-url"            : "https://idp.example.com/authorize",
        "oauth2.providers.generic.token-url"           : "https://idp.example.com/token",
        "oauth2.providers.generic.icon.url"            : "https://kwong-pastry.example.com/icon.png",
        "oauth2.providers.generic.icon.background-color": "0xFFF44336",
        "oauth2.providers.generic.icon.text"           : "Kwong Pastry",
        "oauth2.providers.keycloak.id"                 : "abu-chicken-kwong",
        "oauth2.providers.keycloak.url"                : "https://sso.example.com",
        "oauth2.providers.keycloak.realm"              : "omu",
      ]
      if (blank) {
        settings["oauth2.providers.generic.secret"] = ""
        settings["oauth2.providers.keycloak.secret"] = ""
      }
      ThreadLocalConfigurationSource.createContext(settings)
    expect:
      new GenericOAuthProvider().clientSecret == ""
      new KeycloakProvider().clientSecret == ""
    where:
      blank << [true, false]
  }
}
