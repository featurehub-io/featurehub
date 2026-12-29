package io.featurehub.web.security.oauth.providers

import groovy.json.JsonOutput
import io.featurehub.web.security.oauth.OAuth2LoginException
import io.featurehub.web.security.oauth.SsoFailureReason
import kotlin.jvm.functions.Function1
import spock.lang.Specification

import java.util.concurrent.Callable
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

class KeycloakOAuthEndpointsSpec extends Specification {
  Map<String, String> settings
  Map<String, MetadataAnswer> answers
  List<String> fetched
  GenericOAuthEndpointsSpec.MovingClock clock

  /** the fetches left to do in the background, for a test to run when it says so */
  List<Runnable> background

  def setup() {
    settings = [
      "oauth2.providers.keycloak.url"  : "https://sso.ormkorn.example.com/",
      "oauth2.providers.keycloak.realm": "omu",
    ]
    answers = [:]
    fetched = []
    clock = new GenericOAuthEndpointsSpec.MovingClock()
    background = []
  }

  private KeycloakOAuthEndpoints endpoints() {
    def e = new KeycloakOAuthEndpoints({ String k -> settings[k] } as Function1<String, String>,
      { String url ->
        fetched.add(url)
        answers[url] ?: new MetadataAnswer(404, "not found")
      } as Function1<String, MetadataAnswer>, clock, { Runnable fetch -> background.add(fetch) } as Executor)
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
      fetched == ["https://sso.ormkorn.example.com/realms/omu/.well-known/openid-configuration"]
  }

  def "the root of a host Keycloak may share isn't asked, as Keycloak only serves a realm's metadata under it"() {
    given:
      answers["https://sso.ormkorn.example.com/auth/realms/omu/.well-known/openid-configuration"] =
        realm("https://sso.ormkorn.example.com/auth/realms/omu")
    when:
      endpoints().tokenEndpoint()
    then:
      fetched == ["https://sso.ormkorn.example.com/realms/omu/.well-known/openid-configuration",
                  "https://sso.ormkorn.example.com/auth/realms/omu/.well-known/openid-configuration"]
      !fetched.any { it.contains("oauth-authorization-server") }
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

  def "a realm set by its issuer that isn't there stops the server, naming the settings"() {
    given:
      settings = ["oauth2.providers.keycloak.issuer": "https://sso.ormkorn.example.com/realms/omu"]
    when:
      endpoints()
    then:
      def refused = thrown(IllegalStateException)
      refused.message.startsWith("OAuth2 oauth2-keycloak is misconfigured: there is no authorisation server metadata at")
      refused.message.contains("https://sso.ormkorn.example.com/realms/omu/.well-known/openid-configuration (HTTP 404)")
      refused.message.contains("oauth2.providers.keycloak.realm is the realm's name")
  }

  def "a Keycloak whose metadata can't be used signs in at the URLs FeatureHub always used"() {
    given: "such as one behind a proxy that only lets its sign-in URLs through"
      answers["https://sso.ormkorn.example.com/realms/omu/.well-known/openid-configuration"] = answer
      answers["https://sso.ormkorn.example.com/auth/realms/omu/.well-known/openid-configuration"] = answer
    when:
      def e = endpoints()
    then:
      e.authorizationEndpoint() == "https://sso.ormkorn.example.com/auth/realms/omu/protocol/openid-connect/auth"
      e.tokenEndpoint() == "https://sso.ormkorn.example.com/auth/realms/omu/protocol/openid-connect/token"
      e.secretInHeader() == null
    where:
      answer << [new MetadataAnswer(403, "no"), new MetadataAnswer(404, ""), new MetadataAnswer(200, "<html>Fwend</html>"),
                 new MetadataAnswer(200, "{}")]
  }

  def "a realm with a character a URL can't hold is encoded in the metadata and sign-in URLs"() {
    given:
      settings["oauth2.providers.keycloak.realm"] = realm
      def base = "https://sso.ormkorn.example.com/auth/realms/$encoded"
    when: "Keycloak's metadata isn't there"
      def e = endpoints()
    then: "it was asked for at a URL, and the ones FeatureHub always used are used"
      fetched == ["https://sso.ormkorn.example.com/realms/$encoded/.well-known/openid-configuration",
                  "$base/.well-known/openid-configuration"]
      fetched.every { URI.create(it) }
      e.authorizationEndpoint() == "$base/protocol/openid-connect/auth"
      e.tokenEndpoint() == "$base/protocol/openid-connect/token"
      URI.create(e.authorizationEndpoint()).path == "/auth/realms/$named/protocol/openid-connect/auth"
    where:
      realm                | encoded                                                                  | named
      "kwong pastry"       | "kwong%20pastry"                                                         | "kwong pastry"
      "omu|co^fwend"       | "omu%7Cco%5Efwend"                                                       | "omu|co^fwend"
      "{tofu}"             | "%7Btofu%7D"                                                             | "{tofu}"
      "juad?uni#chago"     | "juad%3Funi%23chago"                                                     | "juad?uni#chago"
      "100%tofu"           | "100%25tofu"                                                             | "100%tofu"
      "อร"                 | "%E0%B8%AD%E0%B8%A3"                                                     | "อร"
  }

  def "a realm that is already legal in a URL is used as it is set, encoded or not"() {
    given:
      settings["oauth2.providers.keycloak.realm"] = realm
    expect:
      endpoints().tokenEndpoint() == "https://sso.ormkorn.example.com/auth/realms/$realm/protocol/openid-connect/token"
      fetched.first() == "https://sso.ormkorn.example.com/realms/$realm/.well-known/openid-configuration"
    where:
      realm << ["omu", "Kohn-Kaen_1.0~a", "omu&co", "kwong%20pastry", "kwong+pastry", "ling@orm:uni"]
  }

  def "a realm whose name has a space is found by its metadata"() {
    given:
      settings["oauth2.providers.keycloak.realm"] = "kwong pastry"
      answers["https://sso.ormkorn.example.com/realms/kwong%20pastry/.well-known/openid-configuration"] =
        realm("https://sso.ormkorn.example.com/realms/kwong%20pastry")
    expect:
      endpoints().tokenEndpoint() == "https://sso.ormkorn.example.com/realms/kwong%20pastry/protocol/openid-connect/token"
  }

  def "one whose metadata couldn't be found at first uses it once it can be"() {
    given: "a gateway that answers 404 while Keycloak starts"
      def e = endpoints()
      e.tokenEndpoint()
      def tries = fetched.size()
      answers["https://sso.ormkorn.example.com/realms/omu/.well-known/openid-configuration"] =
        realm("https://sso.ormkorn.example.com/realms/omu")
    expect: "not looked for again straight away"
      e.tokenEndpoint() == "https://sso.ormkorn.example.com/auth/realms/omu/protocol/openid-connect/token"
      fetched.size() == tries
    when:
      clock.now = clock.now.plus(OAuthEndpoints.retryInterval)
      e.tokenEndpoint()
      background.remove(0).run()
    then:
      e.tokenEndpoint() == "https://sso.ormkorn.example.com/realms/omu/protocol/openid-connect/token"
  }

  def "one place that can't be reached doesn't stop the next being tried"() {
    given: "another application answering for the first"
      answers["https://sso.ormkorn.example.com/realms/omu/.well-known/openid-configuration"] = answer
      answers["https://sso.ormkorn.example.com/auth/realms/omu/.well-known/openid-configuration"] =
        realm("https://sso.ormkorn.example.com/auth/realms/omu")
    expect:
      endpoints().tokenEndpoint() == "https://sso.ormkorn.example.com/auth/realms/omu/protocol/openid-connect/token"
    where:
      answer << [new MetadataAnswer(503, "starting"), new MetadataAnswer(502, ""), new MetadataAnswer(429, "")]
  }

  def "a Keycloak whose metadata can't be fetched signs in at the URLs FeatureHub always used, until it can be"() {
    given: "a proxy that answers 503 for the metadata, though it lets the sign-in URLs through"
      [
        "https://sso.ormkorn.example.com/realms/omu/.well-known/openid-configuration",
        "https://sso.ormkorn.example.com/auth/realms/omu/.well-known/openid-configuration"
      ].each { answers[it] = new MetadataAnswer(503, "starting") }
      def e = endpoints()
    expect: "the server starts, and signs in as it did before it read the metadata"
      e.authorizationEndpoint() == "https://sso.ormkorn.example.com/auth/realms/omu/protocol/openid-connect/auth"
      e.tokenEndpoint() == "https://sso.ormkorn.example.com/auth/realms/omu/protocol/openid-connect/token"
    when: "the metadata can be fetched, and it is time to look again"
      answers["https://sso.ormkorn.example.com/realms/omu/.well-known/openid-configuration"] =
        realm("https://sso.ormkorn.example.com/realms/omu")
      clock.now = clock.now.plus(OAuthEndpoints.retryInterval)
      e.tokenEndpoint()
      background.remove(0).run()
    then:
      e.tokenEndpoint() == "https://sso.ormkorn.example.com/realms/omu/protocol/openid-connect/token"
      background.empty
  }

  def "no sign-in waits for the metadata while there are other URLs to use, and one fetch at a time looks for it"() {
    given: "a proxy that drops requests for the metadata"
      def usual = "https://sso.ormkorn.example.com/auth/realms/omu/protocol/openid-connect"
      def e = endpoints()
      fetched.clear()
      clock.now = clock.now.plus(OAuthEndpoints.retryInterval)
    when: "people sign in once it is time to look again"
      def used = [e.authorizationEndpoint(), e.tokenEndpoint(), e.authorizationEndpoint()]
    then: "they are sent on at once, with one fetch left to the background"
      used == ["$usual/auth", "$usual/token", "$usual/auth"]
      e.secretInHeader() == null
      fetched.empty
      background.size() == 1
    when: "it is still going when the next would be due"
      clock.now = clock.now.plus(OAuthEndpoints.retryInterval)
      e.tokenEndpoint()
    then:
      background.size() == 1
    when: "it ends, having found nothing"
      background.remove(0).run()
    then: "the next waits its turn, counted from then"
      fetched.size() == 2
      e.tokenEndpoint() == "$usual/token"
      background.empty
    when:
      clock.now = clock.now.plus(OAuthEndpoints.retryInterval)
      e.tokenEndpoint()
    then:
      background.size() == 1
  }

  def "many people signing in at the same moment leave one fetch to the background"() {
    given:
      background = new CopyOnWriteArrayList<>()
      def e = endpoints()
      clock.now = clock.now.plus(OAuthEndpoints.retryInterval)
      def people = 16
      def together = new CyclicBarrier(people)
      def pool = Executors.newFixedThreadPool(people)
    when:
      def used = pool.invokeAll((1..people).collect { { -> together.await(); e.tokenEndpoint() } as Callable<String> })*.get()
    then:
      used.every { it == "https://sso.ormkorn.example.com/auth/realms/omu/protocol/openid-connect/token" }
      background.size() == 1
    cleanup:
      pool.shutdownNow()
  }

  def "a fetch that can't be given to the background doesn't stop anyone signing in, or the next one"() {
    given:
      def full = true
      def e = new KeycloakOAuthEndpoints({ String k -> settings[k] } as Function1<String, String>,
        { String url -> new MetadataAnswer(503, "") } as Function1<String, MetadataAnswer>, clock,
        { Runnable fetch ->
          if (full) throw new RejectedExecutionException("full")
          background.add(fetch)
        } as Executor)
      e.load()
      clock.now = clock.now.plus(OAuthEndpoints.retryInterval)
    expect:
      e.tokenEndpoint() == "https://sso.ormkorn.example.com/auth/realms/omu/protocol/openid-connect/token"
    when:
      full = false
      e.tokenEndpoint()
    then:
      background.size() == 1
  }

  def "a Keycloak with its issuer set that can't be reached isn't signed in to at other URLs"() {
    given:
      settings["oauth2.providers.keycloak.issuer"] = "https://sso.ormkorn.example.com/realms/omu"
      answers["https://sso.ormkorn.example.com/realms/omu/.well-known/openid-configuration"] =
        new MetadataAnswer(503, "starting")
      def e = endpoints()
    when:
      e.tokenEndpoint()
    then:
      def refused = thrown(OAuth2LoginException)
      refused.reason == SsoFailureReason.UNREACHABLE
  }

  def "endpoints that are neither Keycloak's url nor its issuer aren't used"() {
    given:
      answers["https://sso.ormkorn.example.com/realms/omu/.well-known/openid-configuration"] = new MetadataAnswer(200,
        JsonOutput.toJson([issuer: "https://login.ormkorn.example.com/realms/omu",
                           authorization_endpoint: authorization, token_endpoint: token]))
    when:
      def e = endpoints()
    then: "but the ones it always used"
      e.authorizationEndpoint() == "https://sso.ormkorn.example.com/auth/realms/omu/protocol/openid-connect/auth"
      e.tokenEndpoint() == "https://sso.ormkorn.example.com/auth/realms/omu/protocol/openid-connect/token"
    where:
      authorization                              | token
      "https://login.ormkorn.example.com/auth"   | "https://fiona.example.com/token"
      "https://fiona.example.com/auth"           | "https://login.ormkorn.example.com/token"
      "https://login.ormkorn.example.com/auth"   | "http://login.ormkorn.example.com/token"
      "https://login.ormkorn.example.com/auth"   | "https://login.ormkorn.example.com:8443/token"
      "https://login.ormkorn.example.com/auth"   | "https://login.ormkorn.example.com.fiona.example.com/token"
  }

  def "a token endpoint at Keycloak's url and a sign-in page at its public hostname are both its own"() {
    given:
      settings["oauth2.providers.keycloak.url"] = "http://keycloak:80"
      answers["http://keycloak:80/realms/omu/.well-known/openid-configuration"] = new MetadataAnswer(200,
        JsonOutput.toJson([issuer: "https://login.ormkorn.example.com/realms/omu",
                           authorization_endpoint: "https://LOGIN.ormkorn.example.com:443/realms/omu/auth",
                           token_endpoint: "http://keycloak/realms/omu/token"]))
    when:
      def e = endpoints()
    then:
      e.authorizationEndpoint() == "https://LOGIN.ormkorn.example.com:443/realms/omu/auth"
      e.tokenEndpoint() == "http://keycloak/realms/omu/token"
  }

  def "a url that is http, as an internal one often is, still works"() {
    given:
      settings["oauth2.providers.keycloak.url"] = "http://fh_keycloak:8080"
      answers["http://fh_keycloak:8080/realms/omu/.well-known/openid-configuration"] = realm("http://fh_keycloak:8080/realms/omu")
    expect:
      endpoints().tokenEndpoint() == "http://fh_keycloak:8080/realms/omu/protocol/openid-connect/token"
  }

  def "wrong metadata at a metadata url stops the server, though url and realm are still set"() {
    given:
      settings["oauth2.providers.keycloak.metadata-url"] = "https://sso.ormkorn.example.com/omu.json"
      answers["https://sso.ormkorn.example.com/omu.json"] = new MetadataAnswer(200, "{}")
    when:
      endpoints()
    then:
      def e = thrown(IllegalStateException)
      e.message.contains("has no issuer")
  }

  def "a metadata url is used as it is"() {
    given:
      settings = ["oauth2.providers.keycloak.metadata-url": "https://sso.ormkorn.example.com/omu.json"]
      answers["https://sso.ormkorn.example.com/omu.json"] = realm("https://sso.ormkorn.example.com/realms/omu")
    expect:
      endpoints().tokenEndpoint() == "https://sso.ormkorn.example.com/realms/omu/protocol/openid-connect/token"
      fetched == ["https://sso.ormkorn.example.com/omu.json"]
  }
}
