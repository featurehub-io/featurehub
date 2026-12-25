package io.featurehub.web.security.oauth.providers

import groovy.json.JsonOutput
import kotlin.jvm.functions.Function1
import spock.lang.Specification

class KeycloakOAuthEndpointsSpec extends Specification {
  Map<String, String> settings
  Map<String, MetadataAnswer> answers
  List<String> fetched

  def setup() {
    settings = [
      "oauth2.providers.keycloak.url"  : "https://sso.ormkorn.example.com/",
      "oauth2.providers.keycloak.realm": "omu",
    ]
    answers = [:]
    fetched = []
  }

  private KeycloakOAuthEndpoints endpoints() {
    def e = new KeycloakOAuthEndpoints({ String k -> settings[k] } as Function1<String, String>,
      { String url ->
        fetched.add(url)
        answers[url] ?: new MetadataAnswer(404, "not found")
      } as Function1<String, MetadataAnswer>)
    e.load()
    return e
  }

  private static MetadataAnswer realm(String issuer) {
    new MetadataAnswer(200, JsonOutput.toJson([issuer: issuer,
      authorization_endpoint: "$issuer/protocol/openid-connect/auth",
      token_endpoint: "$issuer/protocol/openid-connect/token"]))
  }

  def "a Keycloak without /auth is found at its realm's OpenID Connect metadata"() {
    given:
      answers["https://sso.ormkorn.example.com/realms/omu/.well-known/openid-configuration"] =
        realm("https://sso.ormkorn.example.com/realms/omu")
    when:
      def e = endpoints()
    then:
      e.authorizationEndpoint() == "https://sso.ormkorn.example.com/realms/omu/protocol/openid-connect/auth"
      e.tokenEndpoint() == "https://sso.ormkorn.example.com/realms/omu/protocol/openid-connect/token"
      fetched == ["https://sso.ormkorn.example.com/.well-known/oauth-authorization-server/realms/omu",
                  "https://sso.ormkorn.example.com/realms/omu/.well-known/openid-configuration"]
  }

  def "a Keycloak serving under /auth is found there next"() {
    given:
      answers["https://sso.ormkorn.example.com/auth/realms/omu/.well-known/openid-configuration"] =
        realm("https://sso.ormkorn.example.com/auth/realms/omu")
    when:
      def e = endpoints()
    then:
      e.tokenEndpoint() == "https://sso.ormkorn.example.com/auth/realms/omu/protocol/openid-connect/token"
      fetched.last() == "https://sso.ormkorn.example.com/auth/realms/omu/.well-known/openid-configuration"
  }

  def "a Keycloak with another public hostname than its url is used, with a warning rather than refused"() {
    given:
      answers["https://sso.ormkorn.example.com/realms/omu/.well-known/openid-configuration"] =
        realm("https://login.ormkorn.example.com/realms/omu")
    expect:
      endpoints().tokenEndpoint() == "https://login.ormkorn.example.com/realms/omu/protocol/openid-connect/token"
  }

  def "an issuer that is set is looked up as it is, and must be the one its metadata names"() {
    given:
      settings = ["oauth2.providers.keycloak.issuer": "https://login.ormkorn.example.com/realms/omu"]
      answers["https://login.ormkorn.example.com/realms/omu/.well-known/openid-configuration"] = realm(named)
    when:
      def e = endpoints()
    then:
      def refused = thrown(IllegalStateException)
      refused.message.contains("is for issuer `$named`, not oauth2.providers.keycloak.issuer")
    where:
      named << ["https://sso.ormkorn.example.com/realms/omu"]
  }

  def "a realm that isn't there stops the server, naming the url and realm settings"() {
    when:
      endpoints()
    then:
      def refused = thrown(IllegalStateException)
      refused.message.startsWith("OAuth2 oauth2-keycloak is misconfigured: there is no authorisation server metadata at")
      refused.message.contains("https://sso.ormkorn.example.com/auth/realms/omu/.well-known/openid-configuration (HTTP 404)")
      refused.message.contains("oauth2.providers.keycloak.realm is the realm's name")
  }
}
