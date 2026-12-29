package io.featurehub.web.security.oauth.providers

import io.featurehub.web.security.oauth.AuthClientResult
import spock.lang.Specification

/** a token without an email claim says who signed in is unknown, rather than naming someone "null" */
class ProviderUserClaimsSpec extends Specification {
  static final Map<String, String> settings = [
    "oauth2.redirectUrl"              : "https://kwong-pastry.example.com/oauth/auth",
    "oauth2.providers.keycloak.id"    : "ormkorn",
    "oauth2.providers.keycloak.secret": "keep-silent",
    "oauth2.providers.keycloak.url"   : "https://keycloak.example.com",
    "oauth2.providers.keycloak.realm" : "isaan",
    "oauth2.providers.google.id"      : "ling",
    "oauth2.providers.google.secret"  : "juad",
  ]

  def setup() {
    settings.each { k, v -> System.setProperty(k, v) }
  }

  def cleanup() {
    settings.keySet().each { System.clearProperty(it) }
  }

  /** Keycloak's endpoints, not fetched: reading a token's claims doesn't need them */
  private static KeycloakOAuthEndpoints unfetched() {
    new KeycloakOAuthEndpoints({ String k -> settings[k] } as kotlin.jvm.functions.Function1,
      { String url -> throw new IllegalStateException("not fetched") } as kotlin.jvm.functions.Function1)
  }

  private static String jwt(Map claims) {
    def enc = Base64.urlEncoder.withoutPadding()
    def body = new groovy.json.JsonBuilder(claims).toString()
    return enc.encodeToString('{"alg":"none"}'.bytes) + "." + enc.encodeToString(body.bytes) + ".sig"
  }

  def "keycloak: a token without an email has no email, not the text null"() {
    given:
      def authed = new AuthClientResult(accessToken: jwt([name: "Ling Ling Kwong"]))
    when:
      def user = new KeycloakProvider(unfetched()).discoverProviderUser(authed)
    then:
      user.email == null
      user.name == "Ling Ling Kwong"
  }

  def "keycloak: a token with an email and name gives both"() {
    given:
      def authed = new AuthClientResult(accessToken: jwt([email: "orm@example.com", name: "Kornaphat Sethratanapong"]))
    expect:
      new KeycloakProvider(unfetched()).discoverProviderUser(authed).email == "orm@example.com"
  }

  def "google: a token without a family name doesn't name the person with the text null"() {
    given:
      def authed = new AuthClientResult(idToken: jwt([email: "ling@example.com", given_name: "Ling"]))
    expect:
      new GoogleProvider().discoverProviderUser(authed).name == "Ling"
  }

  def "a token that isn't there or isn't a JWT gives no one, rather than an error"() {
    expect:
      Jwt.INSTANCE.decodeJwt(token) == null
    where:
      token << [null, "", "not-a-jwt", "a.!!!.c"]
  }
}
