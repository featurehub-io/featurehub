package io.featurehub.web.security.oauth

import io.featurehub.web.security.oauth.providers.OAuth2Provider
import io.featurehub.web.security.oauth.providers.LogCapture
import io.featurehub.web.security.oauth.providers.OAuth2ProviderDiscovery
import io.featurehub.web.security.oauth.providers.ProviderUser
import jakarta.ws.rs.core.Cookie
import jakarta.ws.rs.core.HttpHeaders
import jakarta.ws.rs.core.NewCookie
import jakarta.ws.rs.core.Response
import jakarta.ws.rs.core.UriInfo
import spock.lang.Specification

class OauthResourceSpec extends Specification {
  OAuth2Client client
  OAuth2ProviderDiscovery discovery
  SSOCompletionListener completion
  OAuth2Provider provider
  OauthResource resource
  SsoLoginContinuation continuation
  def props = [:]

  def setup() {
    sp("oauth2.adminUiUrlSuccess", "https://kwong-pastry.example.com/")
    sp("oauth2.adminUiUrlFailure", "https://kwong-pastry.example.com/oauth2-failure")
    sp("oauth2.redirectUrl", "https://kwong-pastry.example.com/featurehub/oauth/auth")

    client = Mock()
    discovery = Mock()
    completion = Mock()
    provider = Mock()
    continuation = Mock()
    resource = new OauthResource(client, discovery, completion, continuation)
  }

  def cleanup() {
    props.keySet().each { System.clearProperty(it) }
  }

  private void sp(String key, String value) {
    props[key] = value
    System.setProperty(key, value)
  }

  private static NewCookie stateCookie(Response response) {
    def cookies = response.cookies.values().findAll { it.name.contains(OauthResource.STATE_COOKIE) }
    assert cookies.size() <= 1
    return cookies ? cookies[0] : null
  }

  /** the browser's cookies on the callback: the state cookie for this nonce (as the login named it) holding value */
  private HttpHeaders browserWith(String nonce, String value, OauthResource r = resource) {
    def headers = Mock(HttpHeaders)
    def cookies = [:]
    if (nonce != null && value != null) {
      def name = r.stateCookieName(nonce)
      cookies[name] = new Cookie.Builder(name).value(value).build()
    }
    headers.getCookies() >> cookies
    return headers
  }

  def "starting a login sets an HttpOnly state cookie and redirects to the provider with the same state"() {
    given:
      String sentState
    when:
      def response = resource.login("oauth2-orm", null, null)
    then:
      1 * discovery.authorizationUrl("oauth2-orm", _, false) >> { String p, String s, boolean f ->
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
      cookie.maxAge == OauthResource.STATE_COOKIE_MAX_AGE
    and: "over https it is a __Host- cookie, which browsers only accept from this host over https, so path /"
      cookie.name == "__Host-fh-oauth-state-" + cookie.value.substring(0, 16)
      cookie.path == "/"
  }

  def "two logins in one browser each have their own state cookie, so the first still completes"() {
    given:
      def states = []
      discovery.authorizationUrl("oauth2-orm", _, false) >> { String p, String s, boolean f -> states << s; "https://idp.example.com/authorize?x=1" }
    when:
      def first = stateCookie(resource.login("oauth2-orm", null, null))
      def second = stateCookie(resource.login("oauth2-orm", null, null))
    then:
      first.name != second.name
    when: "the first tab's callback arrives, with both cookies in the browser"
      def headers = Mock(HttpHeaders)
      headers.getCookies() >> [(first.name): new Cookie.Builder(first.name).value(first.value).build(),
                               (second.name): new Cookie.Builder(second.name).value(second.value).build()]
      resource.token("code-from-idp", states[0], null, null, headers)
    then:
      1 * completion.initialAppSetupComplete() >> true
      1 * discovery.getProviderFromState(states[0]) >> null // stop here: the state was accepted
  }

  def "each login gets a different state"() {
    given:
      def states = []
      discovery.authorizationUrl("oauth2-orm", _, false) >> { String p, String s, boolean f -> states << s; "https://idp.example.com/authorize?x=1" }
    when:
      resource.login("oauth2-orm", null, null)
      resource.login("oauth2-orm", null, null)
    then:
      states.size() == 2
      states[0] != states[1]
  }

  def "starting a login for an unknown provider goes to the failure page, as a configuration problem, without a cookie"() {
    when:
      def response = resource.login("oauth2-chago", null, null)
    then:
      1 * discovery.authorizationUrl("oauth2-chago", _, false) >> null
      response.status == 302
      response.location.toString() == "https://kwong-pastry.example.com/oauth2-failure?reason=configuration"
      stateCookie(response) == null
  }

  def "a callback whose state matches this browser's cookie completes the login and clears the cookie"() {
    given:
      def authed = new AuthClientResult()
      def success = Response.status(302).location(URI.create("https://kwong-pastry.example.com/"))
        .cookie(new NewCookie.Builder("bearer-token").value("tofu").build()).build()
    when:
      def response = resource.token("code-from-idp", "oauth2-orm;nonce-sethratanapong", null, null,
        browserWith("nonce-sethratanapong", "nonce-sethratanapong"))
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
      stateCookie(response).name == resource.stateCookieName("nonce-sethratanapong")
      stateCookie(response).maxAge == 0
      stateCookie(response).value == ""
  }

  def "a callback is refused as expired without exchanging the code when the state is not the one this browser started"() {
    when:
      def response = resource.token("attackers-code", state, null, null, browserWith(cookieFor, cookie))
    then:
      1 * completion.initialAppSetupComplete() >> true
      0 * discovery.getProviderFromState(_)
      0 * client.requestAccess(_, _)
      0 * completion.successfulCompletion(_, _, _, _, _, _)
    and:
      response.status == 302
      response.location.toString() == "https://kwong-pastry.example.com/oauth2-failure?reason=expired"
      stateCookie(response) == null || stateCookie(response).maxAge == 0
    where:
      state                       | cookieFor     | cookie
      "oauth2-orm;nonce-ling"     | null          | null
      "oauth2-orm;nonce-ling"     | "nonce-ling"  | ""
      "oauth2-orm;nonce-ling"     | "nonce-ling"  | "nonce-orm"
      "oauth2-orm;nonce-ling"     | "nonce-orm"   | "nonce-ling" // another login's cookie
      "oauth2-orm;"               | "nonce-orm"   | "nonce-orm"
      "oauth2-orm"                | "oauth2-orm"  | "oauth2-orm"
      null                        | "nonce-ling"  | "nonce-ling"
  }

  def "a refused callback logs why: a missing cookie only when the state could be one this server started"() {
    given:
      def logs = new LogCapture(OauthResource.name)
    when:
      def response = resource.token("chago-code", state, null, null, browserWith(null, null))
    then:
      1 * completion.initialAppSetupComplete() >> true
      response.location.toString() == "https://kwong-pastry.example.com/oauth2-failure?reason=expired"
      logs.logged(expected)
      logs.count("didn't send back the cookie") == (missingCookie ? 1 : 0)
    cleanup:
      logs.stop()
    where:
      state                      | missingCookie | expected
      "oauth2-orm;nonce-ling"    | true          | "the browser didn't send back the cookie its sign-in started with"
      "oauth2-orm"               | false         | "its state isn't one this server started a sign-in with"
      "oauth2-orm;"              | false         | "its state isn't one this server started a sign-in with"
      "oauth2-orm;nonce ling!"   | false         | "its state isn't one this server started a sign-in with"
  }

  def "over plain http the cookie has no __Host- prefix, so a __Host- cookie is not what is checked"() {
    given:
      sp("oauth2.redirectUrl", "http://localhost:8085/oauth/auth")
      def localResource = new OauthResource(client, discovery, completion, continuation)
    expect:
      localResource.stateCookieName("nonce-ling-kwong-pastry") == "fh-oauth-state-nonce-ling-kwong"
      resource.stateCookieName("nonce-ling-kwong-pastry") == "__Host-fh-oauth-state-nonce-ling-kwong"
  }

  def "a provider error goes to the failure page, saying the provider refused and with its error code, and clears the cookie"() {
    when:
      def response = resource.token(null, "oauth2-orm;nonce-ling", "access_denied", "Ling cancelled", browserWith("nonce-ling", "nonce-ling"))
    then:
      0 * client.requestAccess(_, _)
      response.location.toString() == "https://kwong-pastry.example.com/oauth2-failure?reason=provider-refused&detail=access_denied"
      stateCookie(response).maxAge == 0
  }

  def "the state cookie is not Secure when the callback is plain http, unless configured"() {
    given:
      sp("oauth2.redirectUrl", "http://localhost:8085/oauth/auth")
      if (httpsOnly != null) sp("oauth2.cookie.https-only", httpsOnly)
      def localResource = new OauthResource(client, discovery, completion, continuation)
      discovery.authorizationUrl(_, _, _) >> "http://localhost:8180/authorize?x=1"
    when:
      def cookie = stateCookie(localResource.login("oauth2-orm", null, null))
    then:
      cookie.secure == secure
      cookie.path == path
      cookie.name.startsWith("__Host-") == secure
    where:
      httpsOnly | secure | path
      null      | false  | "/oauth/"
      "true"    | true   | "/"
      "false"   | false  | "/oauth/"
  }

  def "a trailing slash on the callback url doesn't change where the state cookie is scoped"() {
    given:
      sp("oauth2.redirectUrl", "http://localhost:8085/oauth/auth/")
      def localResource = new OauthResource(client, discovery, completion, continuation)
      discovery.authorizationUrl(_, _, _) >> "http://localhost:8180/authorize?x=1"
    expect:
      stateCookie(localResource.login("oauth2-orm", null, null)).path == "/oauth/"
  }

  def "a login started for something waiting on it asks for a fresh login and tells it the login's key"() {
    given:
      def headers = browserWith(null, null)
      def base = URI.create("https://flags.kwong.example/")
      resource.uriInfo = Stub(UriInfo) { getBaseUri() >> base }
      String sentState
    when:
      def response = resource.login("oauth2-orm", "pending-tofu", headers)
    then:
      1 * discovery.authorizationUrl("oauth2-orm", _, true) >> { String p, String s, boolean f ->
        sentState = s
        "https://idp.example.com/authorize?x=1"
      }
      1 * continuation.starting("pending-tofu", { it == "oauth:" + sentState.substring("oauth2-orm;".length()) }, headers, base) >> true
    and:
      response.status == 302
      response.location.toString() == "https://idp.example.com/authorize?x=1"
      stateCookie(response).value == sentState.substring("oauth2-orm;".length())
  }

  def "a login for something that isn't waiting (or not in this browser) is refused"() {
    given:
      discovery.authorizationUrl("oauth2-orm", _, true) >> "https://idp.example.com/authorize?x=1"
      continuation.starting(_, _, _, _) >> false
    when:
      def response = resource.login("oauth2-orm", "pending-juad", browserWith(null, null))
    then:
      response.location.toString() == "https://kwong-pastry.example.com/oauth2-failure?reason=expired"
      stateCookie(response) == null
  }

  def "a confirmed login that something was waiting on carries on there instead of signing in"() {
    given:
      def authed = new AuthClientResult()
      authed.idToken = "x." + Base64.urlEncoder.withoutPadding().encodeToString('{"auth_time":1798000000}'.bytes) + ".sig"
      def carryOn = Response.status(302).location(URI.create("https://kwong-pastry.example.com/mcp/oauth/consent")).build()
      def headers = browserWith("nonce-chago", "nonce-chago")
    when:
      def response = resource.token("code-from-idp", "oauth2-orm;nonce-chago", null, null, headers)
    then:
      1 * completion.initialAppSetupComplete() >> true
      1 * discovery.getProviderFromState("oauth2-orm;nonce-chago") >> provider
      1 * client.requestAccess("code-from-idp", provider) >> authed
      1 * provider.discoverProviderUser(authed) >> new ProviderUser("orm@example.com", "Orm")
      _ * provider.providerName() >> "oauth2-orm"
      1 * continuation.completed("oauth:nonce-chago", { VerifiedSsoLogin l ->
        l.email == "orm@example.com" && l.provider == "oauth2-orm" && l.authenticatedAt.epochSecond == 1798000000 }, headers) >> carryOn
      0 * completion.successfulCompletion(_, _, _, _, _, _)
    and:
      response.location.toString() == "https://kwong-pastry.example.com/mcp/oauth/consent"
      stateCookie(response).maxAge == 0
  }

  def "an ordinary login has nothing waiting on it and signs in as before"() {
    given:
      def authed = new AuthClientResult()
      def success = Response.status(302).location(URI.create("https://kwong-pastry.example.com/")).build()
    when:
      def response = resource.token("code-from-idp", "oauth2-orm;nonce-fiona", null, null, browserWith("nonce-fiona", "nonce-fiona"))
    then:
      1 * completion.initialAppSetupComplete() >> true
      1 * discovery.getProviderFromState(_) >> provider
      1 * client.requestAccess(_, _) >> authed
      1 * provider.discoverProviderUser(authed) >> new ProviderUser("fiona@example.com", "Fiona")
      _ * provider.providerName() >> "oauth2-orm"
      1 * continuation.completed("oauth:nonce-fiona", _, _) >> null
      1 * completion.successfulCompletion("fiona@example.com", "Fiona", false, _, _, "oauth2-orm") >> success
    and:
      response.location.toString() == "https://kwong-pastry.example.com/"
  }

  def "a provider error that means FeatureHub's settings are wrong says so"() {
    when:
      def response = resource.token(null, "oauth2-orm;nonce-ling", error, null, browserWith("nonce-ling", "nonce-ling"))
    then:
      response.location.toString() == "https://kwong-pastry.example.com/oauth2-failure?reason=" + reason +
        "&detail=" + error
    where:
      error                     | reason
      "unauthorized_client"     | "configuration"
      "invalid_scope"           | "configuration"
      "invalid_request"         | "configuration"
      "temporarily_unavailable" | "unreachable"
      "login_required"          | "provider-refused"
  }

  def "a provider error code that isn't one is not passed on to the failure page"() {
    when:
      def response = resource.token(null, "oauth2-orm;nonce-ling", "<b>kwong pastry</b>", null,
        browserWith("nonce-ling", "nonce-ling"))
    then:
      response.location.toString() == "https://kwong-pastry.example.com/oauth2-failure?reason=provider-refused"
  }

  def "a callback before FeatureHub is set up says it isn't set up"() {
    when:
      def response = resource.token("code-from-idp", "oauth2-orm;nonce-ling", null, null,
        browserWith("nonce-ling", "nonce-ling"))
    then:
      1 * completion.initialAppSetupComplete() >> false
      0 * client.requestAccess(_, _)
      response.location.toString() == "https://kwong-pastry.example.com/oauth2-failure?reason=not-set-up"
  }

  def "a callback for a provider that isn't configured is a configuration problem"() {
    when:
      def response = resource.token("code-from-idp", "oauth2-isaan;nonce-ling", null, null,
        browserWith("nonce-ling", "nonce-ling"))
    then:
      1 * completion.initialAppSetupComplete() >> true
      1 * discovery.getProviderFromState("oauth2-isaan;nonce-ling") >> null
      0 * client.requestAccess(_, _)
      response.location.toString() == "https://kwong-pastry.example.com/oauth2-failure?reason=configuration"
  }

  def "when the token endpoint refuses the code, the failure page is told why and no one is signed in"() {
    when:
      def response = resource.token("code-from-idp", "oauth2-orm;nonce-ling", null, null,
        browserWith("nonce-ling", "nonce-ling"))
    then:
      1 * completion.initialAppSetupComplete() >> true
      1 * discovery.getProviderFromState(_) >> provider
      1 * client.requestAccess("code-from-idp", provider) >> {
        throw new OAuth2LoginException(reason, detail, "refused", null)
      }
      0 * provider.discoverProviderUser(_)
      0 * completion.successfulCompletion(_, _, _, _, _, _)
      response.location.toString() == "https://kwong-pastry.example.com/oauth2-failure?" + query
      stateCookie(response).maxAge == 0
    where:
      reason                                | detail           | query
      SsoFailureReason.CONFIGURATION     | "invalid_client" | "reason=configuration&detail=invalid_client"
      SsoFailureReason.CODE_REFUSED      | "invalid_grant"  | "reason=code-refused&detail=invalid_grant"
      SsoFailureReason.UNREACHABLE       | null             | "reason=unreachable"
  }

  def "something unexpected going wrong while signing in goes to the failure page rather than an error"() {
    when:
      def response = resource.token("code-from-idp", "oauth2-orm;nonce-ling", null, null,
        browserWith("nonce-ling", "nonce-ling"))
    then:
      1 * completion.initialAppSetupComplete() >> true
      1 * discovery.getProviderFromState(_) >> provider
      _ * provider.providerName() >> "oauth2-orm"
      1 * client.requestAccess(_, _) >> new AuthClientResult()
      1 * provider.discoverProviderUser(_) >> { throw new NullPointerException("tofu") }
      0 * completion.successfulCompletion(_, _, _, _, _, _)
      response.location.toString() == "https://kwong-pastry.example.com/oauth2-failure?reason=error"
  }

  def "a provider that doesn't say who signed in is reported as not giving their details"() {
    when:
      def response = resource.token("code-from-idp", "oauth2-orm;nonce-ling", null, null,
        browserWith("nonce-ling", "nonce-ling"))
    then:
      1 * completion.initialAppSetupComplete() >> true
      1 * discovery.getProviderFromState(_) >> provider
      _ * provider.providerName() >> "oauth2-orm"
      1 * client.requestAccess(_, _) >> new AuthClientResult()
      1 * provider.discoverProviderUser(_) >> user
      0 * completion.successfulCompletion(_, _, _, _, _, _)
      response.location.toString() == "https://kwong-pastry.example.com/oauth2-failure?reason=no-identity"
    where:
      user << [null, new ProviderUser(null, "Ling Ling Kwong"), new ProviderUser(" ", "Ling Ling Kwong")]
  }

  def "a sign-in whose provider's endpoints aren't known yet goes to the failure page, saying it can't be reached"() {
    when:
      def response = resource.login("oauth2-generic", null, null)
    then:
      1 * discovery.authorizationUrl("oauth2-generic", _, false) >> {
        throw new OAuth2LoginException(SsoFailureReason.UNREACHABLE, null, "not fetched", null)
      }
      response.location.toString() == "https://kwong-pastry.example.com/oauth2-failure?reason=unreachable"
      stateCookie(response) == null
  }

  def "the reason is added to the failure page whether it is a path, has a query, or is in the fragment"() {
    expect:
      SsoFailure.url(base, SsoFailureReason.EXPIRED, detail) == expected
    where:
      base                                          | detail       | expected
      "https://ormkorn.example.com/oauth2-failure"  | null         | "https://ormkorn.example.com/oauth2-failure?reason=expired"
      "https://ormkorn.example.com/f?uni=1"         | null         | "https://ormkorn.example.com/f?uni=1&reason=expired"
      "http://localhost:8085/#oauth2-failure"       | null         | "http://localhost:8085/#oauth2-failure?reason=expired"
      "http://localhost:8085/#oauth2-failure?a=b"   | "x_y"        | "http://localhost:8085/#oauth2-failure?a=b&reason=expired&detail=x_y"
  }

  def "auth_time is read from an ID token when it has one"() {
    expect:
      OauthResource.authTime(token) == expected
    where:
      token                                                                                         || expected
      null                                                                                          || null
      "not-a-jwt"                                                                                   || null
      "a." + Base64.urlEncoder.encodeToString('{"auth_time":1798000000}'.bytes) + ".c"              || java.time.Instant.ofEpochSecond(1798000000)
      "a." + Base64.urlEncoder.withoutPadding().encodeToString('{"sub":"kwong"}'.bytes) + ".c"      || null
      "a." + Base64.urlEncoder.withoutPadding().encodeToString('{"auth_time":"soon"}'.bytes) + ".c" || null
      "a.!!!.c"                                                                                     || null
  }
}
