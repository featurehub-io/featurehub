package io.featurehub.web.security.oauth.providers

import jakarta.ws.rs.client.Invocation
import jakarta.ws.rs.core.Form
import spock.lang.Specification

class GroovyOAuthProviderSpec extends Specification {
  def data = []

  def sp(String key, String val) {
    System.setProperty(key, val)
    data.add(key)
  }

  def cleanup() {
    data.each { System.clearProperty(it) }
    data.clear()
  }
  def clearProperties() {

  }
  def "i can configure and augment the request"() {
    given:
      sp("oauth2.providers.generic.secret", "client-secret")
      sp("oauth2.providers.generic.auth-url", "http://blah.com?name=value")
      sp("oauth2.providers.generic.id", "client-secret")
      sp("oauth2.providers.generic.secret-in-header", "true")
      sp("oauth2.providers.generic.scope", "scope+more+scope")
      sp("oauth2.providers.generic.name-fields", "name")
      sp("oauth2.providers.generic.token-url", "http://token.com?name=value")
      sp("oauth2.providers.generic.email-field", "email")
      sp("oauth2.providers.generic.icon.url", "http://icon.com")
      sp("oauth2.providers.generic.icon.background-color", "black")
      sp("oauth2.providers.generic.icon.text", "icon-text")
      sp("oauth2.redirectUrl", "redirect-url")
      sp("oauth2.providers.generic.token-header-pairs", "fred=flintstone,child=bambam")
      sp("oauth2.providers.generic.token-form-pairs", "wilma=boss,betty=rubble")
    and:
      def req = Mock(Invocation.Builder)
      def form = new Form()
      def gen = new GenericOAuthProvider()
    when:
      gen.enhanceTokenRequest(req, form)
    then:
      1 * req.header('fred', 'flintstone')
      1 * req.header('child', 'bambam')
      form.asMap()['wilma'] == ['boss']
      form.asMap()['betty'] == ['rubble']

      gen.requestTokenUrl() == "http://token.com?name=value"
  }

  private GenericOAuthEndpoints discovered(Map doc) {
    def e = new GenericOAuthEndpoints(
      { String k -> k == "oauth2.providers.generic.issuer" ? "https://idp.example.com" : null } as kotlin.jvm.functions.Function1,
      { String url -> new MetadataAnswer(200, groovy.json.JsonOutput.toJson([issuer: "https://idp.example.com",
        authorization_endpoint: "https://idp.example.com/authorize", token_endpoint: "https://idp.example.com/token"] + doc)) }
        as kotlin.jvm.functions.Function1,
      java.time.Clock.systemUTC())
    e.load()
    return e
  }

  private void genericSettings() {
    sp("oauth2.providers.generic.id", "lingling")
    sp("oauth2.providers.generic.secret", "keep-silent")
    sp("oauth2.redirectUrl", "https://ormkorn.example.com/oauth/auth")
    sp("oauth2.providers.generic.icon.url", "https://ormkorn.example.com/icon.png")
    sp("oauth2.providers.generic.icon.background-color", "0xFFF44336")
    sp("oauth2.providers.generic.icon.text", "Sign in with Omu&Co")
  }

  def "with discovery the sign-in goes to the discovered endpoint, asking for openid unless the scope is set"() {
    given:
      genericSettings()
      if (scope) sp("oauth2.providers.generic.scope", scope)
    when:
      def gen = new GenericOAuthProvider(discovered([:]))
    then:
      gen.requestAuthorizationUrl().startsWith("https://idp.example.com/authorize?client_id=lingling&response_type=code")
      gen.requestAuthorizationUrl().contains("&scope=" + URLEncoder.encode(expected, "UTF-8") + "&")
      gen.requestTokenUrl() == "https://idp.example.com/token"
    where:
      scope         | expected
      null          | "openid profile email"
      "email tofu"  | "email tofu"
  }

  def "with discovery the secret goes in the header only when the provider takes it nowhere else, unless set"() {
    given:
      genericSettings()
      if (setting != null) sp("oauth2.providers.generic.secret-in-header", setting)
    expect:
      new GenericOAuthProvider(discovered([token_endpoint_auth_methods_supported: methods])).isSecretInHeader() == expected
    where:
      methods                                       | setting | expected
      ["client_secret_basic"]                       | null    | true
      ["client_secret_basic"]                       | "false" | false
      ["client_secret_post", "client_secret_basic"] | null    | false
      ["client_secret_post"]                        | "true"  | true
  }

  def "without discovery the scope and the secret are as before"() {
    given:
      genericSettings()
      sp("oauth2.providers.generic.auth-url", "https://ormkorn.example.com/auth")
      sp("oauth2.providers.generic.token-url", "https://ormkorn.example.com/token")
    when:
      def gen = new GenericOAuthProvider()
    then:
      gen.requestAuthorizationUrl().contains("&scope=profile+email&")
      !gen.isSecretInHeader()
  }

  def "a public client with discovery sends no Authorization header, as it has no secret to put in it"() {
    given:
      genericSettings()
      sp("oauth2.providers.generic.secret", "")
    expect:
      !new GenericOAuthProvider(discovered([token_endpoint_auth_methods_supported: ["none", "client_secret_basic"]])).isSecretInHeader()
  }

  def "a scope the provider doesn't list is warned about, once, even when its metadata is only fetched later"() {
    given:
      genericSettings()
      def capture = new LogCapture("io.featurehub.web.security.oauth")
      def clock = new GenericOAuthEndpointsSpec.MovingClock()
      def down = true
      def e = new GenericOAuthEndpoints(
        { String k -> k == "oauth2.providers.generic.issuer" ? "https://idp.example.com" : null } as kotlin.jvm.functions.Function1,
        { String url -> down ? new MetadataAnswer(503, "down") :
          new MetadataAnswer(200, groovy.json.JsonOutput.toJson([issuer: "https://idp.example.com",
            authorization_endpoint: "https://idp.example.com/authorize", token_endpoint: "https://idp.example.com/token",
            scopes_supported: ["openid", "email"]])) } as kotlin.jvm.functions.Function1, clock)
      e.load()
      def gen = new GenericOAuthProvider(e)
    when: "the provider is back when people sign in"
      down = false
      clock.now = clock.now.plus(GenericOAuthEndpoints.retryInterval)
      gen.requestAuthorizationUrl()
      gen.requestAuthorizationUrl()
    then:
      capture.logged("doesn't list the scopes [profile]")
      capture.count("doesn't list the scopes") == 1
    cleanup:
      capture?.stop()
  }
}
