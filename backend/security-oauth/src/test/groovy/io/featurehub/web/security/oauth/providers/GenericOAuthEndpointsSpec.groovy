package io.featurehub.web.security.oauth.providers

import groovy.json.JsonOutput
import io.featurehub.web.security.oauth.OAuth2LoginException
import io.featurehub.web.security.oauth.SsoFailureReason
import kotlin.jvm.functions.Function1
import spock.lang.Specification

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class GenericOAuthEndpointsSpec extends Specification {
  static class MovingClock extends Clock {
    volatile Instant now = Instant.parse("2026-12-25T00:00:00Z")

    ZoneId getZone() { ZoneOffset.UTC }

    Clock withZone(ZoneId zone) { this }

    Instant instant() { now }
  }

  static final String issuer = "https://idp.kwong-pastry.example.com/isaan"
  static final String rfc8414 = "https://idp.kwong-pastry.example.com/.well-known/oauth-authorization-server/isaan"
  static final String oidc = "https://idp.kwong-pastry.example.com/isaan/.well-known/openid-configuration"

  Map<String, String> settings
  Map<String, Object> answers
  List<String> fetched
  MovingClock clock

  def setup() {
    settings = ["oauth2.providers.generic.issuer": issuer]
    answers = [:]
    fetched = []
    clock = new MovingClock()
  }

  private GenericOAuthEndpoints endpoints() {
    return new GenericOAuthEndpoints(
      { String k -> settings[k] } as Function1<String, String>,
      { String url ->
        fetched.add(url)
        def answer = answers[url]
        if (answer instanceof Exception) throw answer
        return answer ?: new MetadataAnswer(404, "not found")
      } as Function1<String, MetadataAnswer>,
      clock)
  }

  private static MetadataAnswer metadata(Map extra = [:]) {
    def doc = [
      issuer                : issuer,
      authorization_endpoint: "https://idp.kwong-pastry.example.com/isaan/authorize",
      token_endpoint        : "https://idp.kwong-pastry.example.com/isaan/token",
      response_types_supported: ["code", "code id_token"],
    ] + extra
    return new MetadataAnswer(200, JsonOutput.toJson(doc.findAll { it.value != null }))
  }

  def "the metadata is looked for where RFC 8414 puts it, then where OpenID Connect does"() {
    expect:
      endpoints().candidates() == [rfc8414, oidc]
  }

  def "an issuer with no path has its metadata at the host's well-known paths"() {
    given:
      settings["oauth2.providers.generic.issuer"] = "https://ormkorn.example.com/"
    expect:
      endpoints().candidates() == ["https://ormkorn.example.com/.well-known/oauth-authorization-server",
                                   "https://ormkorn.example.com/.well-known/openid-configuration"]
  }

  def "the endpoints come from the RFC 8414 metadata"() {
    given:
      answers[rfc8414] = metadata()
      def e = endpoints()
    when:
      e.load()
    then:
      e.authorizationEndpoint() == "https://idp.kwong-pastry.example.com/isaan/authorize"
      e.tokenEndpoint() == "https://idp.kwong-pastry.example.com/isaan/token"
      fetched == [rfc8414]
  }

  def "a provider with only OpenID Connect discovery is found there"() {
    given:
      answers[oidc] = metadata()
      def e = endpoints()
    when:
      e.load()
    then:
      e.tokenEndpoint() == "https://idp.kwong-pastry.example.com/isaan/token"
      fetched == [rfc8414, oidc]
  }

  def "a metadata url is fetched as it is, and its issuer accepted"() {
    given:
      settings = ["oauth2.providers.generic.metadata-url": "https://ormkorn.example.com/meta.json"]
      answers["https://ormkorn.example.com/meta.json"] = metadata()
      def e = endpoints()
    when:
      e.load()
    then:
      e.authorizationEndpoint() == "https://idp.kwong-pastry.example.com/isaan/authorize"
      fetched == ["https://ormkorn.example.com/meta.json"]
  }

  def "auth-url and token-url, when set, are used instead of what the metadata says"() {
    given:
      settings["oauth2.providers.generic.token-url"] = "https://proxy.example.com/token"
      answers[rfc8414] = metadata()
      def e = endpoints()
    when:
      e.load()
    then:
      e.tokenEndpoint() == "https://proxy.example.com/token"
      e.authorizationEndpoint() == "https://idp.kwong-pastry.example.com/isaan/authorize"
  }

  def "metadata that is wrong stops the server, saying what is wrong"() {
    given:
      answers[rfc8414] = answer
    when:
      endpoints().load()
    then:
      def e = thrown(IllegalStateException)
      e.message.startsWith("OAuth2 oauth2-generic is misconfigured:")
      e.message.contains(expected)
    where:
      answer                                                          | expected
      metadata(issuer: "https://other.example.com")                  | "is for issuer `https://other.example.com`, not oauth2.providers.generic.issuer"
      metadata(issuer: null)                                          | "has no issuer"
      metadata(token_endpoint: null)                                  | "has no token_endpoint"
      metadata(response_types_supported: ["token"])                   | "doesn't support the authorization code flow"
      metadata(grant_types_supported: ["client_credentials"])         | "doesn't allow the authorization_code grant"
  }

  def "an issuer with no metadata at either place names both"() {
    when:
      endpoints().load()
    then:
      def e = thrown(IllegalStateException)
      e.message.contains("$rfc8414 (HTTP 404) or $oidc (HTTP 404)")
      e.message.contains("oauth2.providers.generic.metadata-url")
  }

  def "whatever the first place answers when it has no metadata, the second is tried"() {
    given: "such as AWS Cognito, which answers 400 to a path it doesn't know"
      answers[rfc8414] = first
      answers[oidc] = metadata()
      def e = endpoints()
    when:
      e.load()
    then:
      e.tokenEndpoint() == "https://idp.kwong-pastry.example.com/isaan/token"
      fetched == [rfc8414, oidc]
    where:
      first << [new MetadataAnswer(400, '{"message":"BadRequest"}'), new MetadataAnswer(401, ""), new MetadataAnswer(403, ""),
                new MetadataAnswer(302, ""), new MetadataAnswer(200, "<html>Fwend</html>"), new MetadataAnswer(200, "")]
  }

  def "when neither place has metadata, what each answered is named"() {
    given:
      answers[rfc8414] = new MetadataAnswer(400, "")
      answers[oidc] = new MetadataAnswer(200, "<html>Fwend</html>")
    when:
      endpoints().load()
    then:
      def e = thrown(IllegalStateException)
      e.message.contains("$rfc8414 (HTTP 400) or $oidc (HTTP 200, but not a JSON object)")
  }

  def "with both endpoints set, metadata missed at startup is still fetched, for how to send the secret"() {
    given:
      settings["oauth2.providers.generic.auth-url"] = "https://proxy.example.com/auth"
      settings["oauth2.providers.generic.token-url"] = "https://proxy.example.com/token"
      answers[rfc8414] = new MetadataAnswer(503, "down")
      def e = endpoints()
      e.load()
    expect: "not known yet, and signing in carries on without it"
      e.secretInHeader() == null
      e.tokenEndpoint() == "https://proxy.example.com/token"
      fetched == [rfc8414, oidc]
    when: "someone signs in once the retry interval has passed and the provider is back"
      clock.now = clock.now.plus(OAuthEndpoints.retryInterval)
      answers[rfc8414] = metadata(token_endpoint_auth_methods_supported: ["client_secret_basic"])
    then:
      e.secretInHeader()
      e.secretInHeader()
      fetched == [rfc8414, oidc, rfc8414]
  }

  def "how to send the secret isn't looked for when no metadata is used"() {
    given:
      settings = ["oauth2.providers.generic.auth-url" : "https://ormkorn.example.com/auth",
                  "oauth2.providers.generic.token-url": "https://ormkorn.example.com/token"]
    expect:
      endpoints().secretInHeader() == null
      fetched.empty
  }

  def "a credential in the metadata url isn't in what is wrong with it"() {
    given:
      settings = ["oauth2.providers.generic.metadata-url": "https://ormkorn.example.com/meta.json?key=tofu-key"]
    when:
      endpoints().load()
    then:
      def e = thrown(IllegalStateException)
      e.message.contains("https://ormkorn.example.com/meta.json (HTTP 404)")
      !e.message.contains("tofu-key")
  }

  def "how the secret is sent follows the token endpoint's auth methods, when it says"() {
    given:
      answers[rfc8414] = metadata(token_endpoint_auth_methods_supported: methods)
      def e = endpoints()
    when:
      e.load()
    then:
      e.secretInHeader() == inHeader
    where:
      methods                                        | inHeader
      ["client_secret_basic"]                        | true
      ["client_secret_basic", "client_secret_post"]  | false
      ["private_key_jwt"]                            | null
      // RFC 8414 takes no list to mean client_secret_basic: the form is kept, as identity.adoc says
      null                                           | null
  }

  def "a provider that can't be reached at startup doesn't stop the server, and is fetched again when someone signs in"() {
    given:
      answers[rfc8414] = failure
      def e = endpoints()
    when: "the server starts"
      e.load()
    then:
      noExceptionThrown()
    when: "someone signs in straight away"
      e.authorizationEndpoint()
    then: "it isn't fetched again yet, and signing in fails as unreachable"
      def refused = thrown(OAuth2LoginException)
      refused.reason == SsoFailureReason.UNREACHABLE
      fetched == [rfc8414, oidc]
    when: "someone signs in once the retry interval has passed and the provider is back"
      clock.now = clock.now.plus(OAuthEndpoints.retryInterval)
      answers[rfc8414] = metadata()
    then:
      e.tokenEndpoint() == "https://idp.kwong-pastry.example.com/isaan/token"
      fetched == [rfc8414, oidc, rfc8414]
    where:
      failure << [new ProcessingExceptionStandIn(new UnknownHostException("idp.kwong-pastry.example.com")),
                  new MetadataAnswer(503, "down")]
  }

  def "metadata found to be wrong only after startup is a configuration problem, not unreachable"() {
    given:
      answers[rfc8414] = new MetadataAnswer(502, "down")
      def e = endpoints()
      e.load()
      clock.now = clock.now.plus(Duration.ofMinutes(1))
      answers[rfc8414] = metadata(issuer: "https://other.example.com")
    when:
      e.tokenEndpoint()
    then:
      def refused = thrown(OAuth2LoginException)
      refused.reason == SsoFailureReason.CONFIGURATION
  }

  def "without an issuer or metadata url nothing is fetched, and the settings are the endpoints"() {
    given:
      settings = ["oauth2.providers.generic.auth-url" : "https://ormkorn.example.com/auth",
                  "oauth2.providers.generic.token-url": "https://ormkorn.example.com/token"]
      def e = endpoints()
    when:
      e.load()
    then:
      !e.discovers
      e.authorizationEndpoint() == "https://ormkorn.example.com/auth"
      e.tokenEndpoint() == "https://ormkorn.example.com/token"
      fetched.empty
  }

  /** what a JAX-RS client throws when it can't connect */
  static class ProcessingExceptionStandIn extends RuntimeException {
    ProcessingExceptionStandIn(Throwable cause) { super(cause) }
  }

  def "endpoints in the metadata must be https URLs, as the client secret goes to one of them"() {
    given:
      answers[rfc8414] = metadata([(field): url])
    when:
      endpoints().load()
    then:
      def e = thrown(IllegalStateException)
      e.message.contains(expected)
    where:
      field                    | url                            | expected
      "token_endpoint"         | "http://fiona.example.com/tok" | "token_endpoint is http"
      "authorization_endpoint" | "http://fiona.example.com/a"   | "authorization_endpoint is http"
      "token_endpoint"         | "ftp://fiona.example.com/tok"  | "token_endpoint is `ftp://fiona.example.com/tok`, which must be a full http:// or https:// URL"
      "authorization_endpoint" | "/isaan/authorize"             | "authorization_endpoint is `/isaan/authorize`, which must be a full"
  }

  def "http endpoints are used when that is allowed, or they are on this machine"() {
    given:
      if (allowed) settings["oauth2.providers.generic.allow-insecure-metadata"] = "true"
      answers[rfc8414] = metadata(token_endpoint: url)
      def e = endpoints()
    when:
      e.load()
    then:
      e.tokenEndpoint() == url
    where:
      url                             | allowed
      "http://fh_idp:8080/token"      | true
      "http://localhost:8080/token"   | false
  }

  def "an endpoint in the metadata that a setting replaces isn't checked"() {
    given:
      settings["oauth2.providers.generic.token-url"] = "https://proxy.example.com/token"
      answers[rfc8414] = metadata(token_endpoint: "http://fh_idp:8080/token")
      def e = endpoints()
    when:
      e.load()
    then:
      e.tokenEndpoint() == "https://proxy.example.com/token"
  }

  def "a place that can't be reached doesn't stop the next being tried"() {
    given: "the root of the issuer's host served by another application, which is down"
      answers[rfc8414] = failure
      answers[oidc] = metadata()
      def e = endpoints()
    when:
      e.load()
    then:
      e.tokenEndpoint() == "https://idp.kwong-pastry.example.com/isaan/token"
      fetched == [rfc8414, oidc]
    where:
      failure << [new ProcessingExceptionStandIn(new UnknownHostException("idp.kwong-pastry.example.com")),
                  new MetadataAnswer(502, "bad gateway")]
  }

  def "a provider that says it is asked too often, or timed out, is unreachable rather than without metadata"() {
    given:
      answers[rfc8414] = new MetadataAnswer(status, "slow down")
      def e = endpoints()
    when: "the server starts"
      e.load()
    then:
      noExceptionThrown()
    when:
      e.tokenEndpoint()
    then:
      def refused = thrown(OAuth2LoginException)
      refused.reason == SsoFailureReason.UNREACHABLE
    where:
      status << [408, 429]
  }

  def "people who sign in during a slow fetch of the metadata wait for it, rather than each fetching it again"() {
    given: "a provider that was down at startup, and takes longer than the retry interval to say it still is"
      def fetching = new CountDownLatch(1)
      def answer = new CountDownLatch(1)
      def fetches = new AtomicInteger()
      def e = new GenericOAuthEndpoints({ String k -> settings[k] } as Function1<String, String>,
        { String url ->
          if (url == rfc8414 && fetches.incrementAndGet() > 1) {
            fetching.countDown()
            answer.await(10, TimeUnit.SECONDS)
          }
          return new MetadataAnswer(503, "down")
        } as Function1<String, MetadataAnswer>, clock)
      e.load()
      clock.now = clock.now.plus(OAuthEndpoints.retryInterval)
      def signIn = { Thread.start { try { e.tokenEndpoint() } catch (OAuth2LoginException ignored) { } } }
    when: "one person signs in, and two more long after, while it is still being fetched"
      def people = [signIn()]
      fetching.await(10, TimeUnit.SECONDS)
      clock.now = clock.now.plus(OAuthEndpoints.retryInterval.multipliedBy(2))
      people.addAll([signIn(), signIn()])
      def deadline = System.currentTimeMillis() + 10000
      while (people.count { it.state == Thread.State.BLOCKED } < 2 && System.currentTimeMillis() < deadline) Thread.sleep(5)
      answer.countDown()
      people*.join(10000)
    then: "it was fetched once at startup, and once for them all (counted where it is looked for first)"
      fetches.get() == 2
  }
}
