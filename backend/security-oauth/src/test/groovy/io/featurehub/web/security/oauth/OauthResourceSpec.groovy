package io.featurehub.web.security.oauth

import io.featurehub.web.security.oauth.providers.OAuth2Provider
import io.featurehub.web.security.oauth.providers.OAuth2ProviderDiscovery
import io.featurehub.web.security.oauth.providers.ProviderUser
import jakarta.ws.rs.core.NewCookie
import jakarta.ws.rs.core.Response
import spock.lang.Specification

class OauthResourceSpec extends Specification {
  OAuth2Client client
  OAuth2ProviderDiscovery discovery
  SSOCompletionListener completion
  OAuth2Provider provider
  OauthResource resource
  def props = [:]

  def setup() {
    sp("oauth2.adminUiUrlSuccess", "https://kwong-pastry.example.com/")
    sp("oauth2.adminUiUrlFailure", "https://kwong-pastry.example.com/oauth2-failure")
    sp("oauth2.redirectUrl", "https://kwong-pastry.example.com/featurehub/oauth/auth")

    client = Mock()
    discovery = Mock()
    completion = Mock()
    provider = Mock()
    resource = new OauthResource(client, discovery, completion)
  }

  def cleanup() {
    props.keySet().each { System.clearProperty(it) }
  }

  private void sp(String key, String value) {
    props[key] = value
    System.setProperty(key, value)
  }

  private static NewCookie stateCookie(Response response) {
    return response.cookies[OauthResource.STATE_COOKIE]
  }

  def "starting a login sets an HttpOnly state cookie and redirects to the provider with the same state"() {
    given:
      String sentState
    when:
      def response = resource.login("oauth2-orm")
    then:
      1 * discovery.authorizationUrl("oauth2-orm", _) >> { String p, String s ->
        sentState = s
        "https://idp.example.com/authorize?client_id=ling&state=" + URLEncoder.encode(s, "UTF-8")
      }
    and:
      response.status == 302
      response.location.toString().startsWith("https://idp.example.com/authorize?client_id=ling&state=")
      sentState.startsWith("oauth2-orm;")
    and: "the cookie holds the random part of the state and is locked down"
      def cookie = stateCookie(response)
      cookie.value == sentState.substring("oauth2-orm;".length())
      cookie.value.length() >= 40
      cookie.httpOnly
      cookie.secure
      cookie.sameSite == NewCookie.SameSite.LAX
      cookie.path == "/featurehub/oauth/"
      cookie.maxAge == OauthResource.STATE_COOKIE_MAX_AGE
  }

  def "each login gets a different state"() {
    given:
      def states = []
      discovery.authorizationUrl("oauth2-orm", _) >> { String p, String s -> states << s; "https://idp.example.com/authorize?x=1" }
    when:
      resource.login("oauth2-orm")
      resource.login("oauth2-orm")
    then:
      states.size() == 2
      states[0] != states[1]
  }

  def "starting a login for an unknown provider goes to the failure page without a cookie"() {
    when:
      def response = resource.login("oauth2-chago")
    then:
      1 * discovery.authorizationUrl("oauth2-chago", _) >> null
      response.status == 302
      response.location.toString() == "https://kwong-pastry.example.com/oauth2-failure"
      stateCookie(response) == null
  }

  def "a callback whose state matches this browser's cookie completes the login and clears the cookie"() {
    given:
      def authed = new AuthClientResult()
      def success = Response.status(302).location(URI.create("https://kwong-pastry.example.com/"))
        .cookie(new NewCookie.Builder("bearer-token").value("tofu").build()).build()
    when:
      def response = resource.token("code-from-idp", "oauth2-orm;nonce-sethratanapong", null, "nonce-sethratanapong")
    then:
      1 * completion.initialAppSetupComplete() >> true
      1 * discovery.getProviderFromState("oauth2-orm;nonce-sethratanapong") >> provider
      1 * client.requestAccess("code-from-idp", provider) >> authed
      1 * provider.discoverProviderUser(authed) >> new ProviderUser("orm@example.com", "Kornaphat Sethratanapong")
      _ * provider.providerName() >> "oauth2-orm"
      1 * completion.successfulCompletion("orm@example.com", "Kornaphat Sethratanapong", false,
        "https://kwong-pastry.example.com/oauth2-failure", "https://kwong-pastry.example.com/", "oauth2-orm") >> success
    and: "the listener's response is kept, including its cookie"
      response.status == 302
      response.location.toString() == "https://kwong-pastry.example.com/"
      response.cookies["bearer-token"].value == "tofu"
    and: "the state cookie is expired"
      stateCookie(response).maxAge == 0
      stateCookie(response).value == ""
  }

  def "a callback is refused without exchanging the code when the state is not the one this browser started"() {
    when:
      def response = resource.token("attackers-code", state, null, cookie)
    then:
      1 * completion.initialAppSetupComplete() >> true
      0 * discovery.getProviderFromState(_)
      0 * client.requestAccess(_, _)
      0 * completion.successfulCompletion(_, _, _, _, _, _)
    and:
      response.status == 302
      response.location.toString() == "https://kwong-pastry.example.com/oauth2-failure"
      stateCookie(response).maxAge == 0
    where:
      state                       | cookie
      "oauth2-orm;nonce-ling"     | null
      "oauth2-orm;nonce-ling"     | ""
      "oauth2-orm;nonce-ling"     | "nonce-orm"
      "oauth2-orm;"               | "nonce-orm"
      "oauth2-orm"                | "oauth2-orm"
      null                        | "nonce-ling"
  }

  def "a provider error goes to the failure page and clears the cookie"() {
    when:
      def response = resource.token(null, "oauth2-orm;nonce-ling", "access_denied", "nonce-ling")
    then:
      0 * client.requestAccess(_, _)
      response.location.toString() == "https://kwong-pastry.example.com/oauth2-failure"
      stateCookie(response).maxAge == 0
  }

  def "the state cookie is not Secure when the callback is plain http, unless configured"() {
    given:
      sp("oauth2.redirectUrl", "http://localhost:8085/oauth/auth")
      if (httpsOnly != null) sp("oauth2.cookie.https-only", httpsOnly)
      def localResource = new OauthResource(client, discovery, completion)
      discovery.authorizationUrl(_, _) >> "http://localhost:8180/authorize?x=1"
    when:
      def cookie = stateCookie(localResource.login("oauth2-orm"))
    then:
      cookie.secure == secure
      cookie.path == "/oauth/"
    where:
      httpsOnly | secure
      null      | false
      "true"    | true
      "false"   | false
  }
}
