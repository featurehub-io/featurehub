package io.featurehub.web.security.saml

import com.onelogin.saml2.settings.Saml2Settings
import io.featurehub.web.security.oauth.SSOCompletionListener
import io.featurehub.web.security.oauth.SsoLoginContinuation
import io.featurehub.web.security.oauth.VerifiedSsoLogin
import jakarta.ws.rs.core.Cookie
import jakarta.ws.rs.core.HttpHeaders
import jakarta.ws.rs.core.MultivaluedHashMap
import jakarta.ws.rs.core.NewCookie
import com.onelogin.saml2.exception.ValidationError
import jakarta.ws.rs.core.Response
import jakarta.ws.rs.core.UriInfo
import spock.lang.Specification

import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class SamlResourceSpec extends Specification {
  SamlConfigSources samlSources
  SSOCompletionListener listener
  SamlImplementationProvider samlImplProvider
  SamlResource resource
  SamlServiceProviderConfig providerConfig
  SamlRequestStore store
  SsoLoginContinuation continuation
  static final String failureUrl = "http://failure"
  static final String successUrl = "http://success"
  static final PrivateKey spKey = KeyPairGenerator.getInstance("RSA").with { initialize(2048); it.generateKeyPair().private }
  static String acs = "https://flags.kwong.example/saml/sample/sso"

  /** a browser: the cookies it was given, and where its requests come from */
  class Browser {
    Map<String, String> jar = [:]

    void take(Response response) {
      response.cookies.each { name, cookie ->
        if (cookie.maxAge == 0) jar.remove(name) else jar[name] = cookie.value
      }
    }

    HttpHeaders from(String site) {
      return headers(["Sec-Fetch-Site": site], jar)
    }
  }

  /** request headers, and the cookies sent with them */
  static HttpHeaders headers(Map<String, String> values, Map<String, String> jar = [:]) {
    Map<String, Cookie> cookies = jar.collectEntries { k, v -> [k, new Cookie(k, v)] }
    return [
      getHeaderString: { String name -> values.find { it.key.equalsIgnoreCase(name) }?.value },
      getCookies     : { -> cookies },
    ] as HttpHeaders
  }

  Browser browser

  def setup() {
    samlSources = Mock(SamlConfigSources)
    listener = Mock(SSOCompletionListener)
    samlImplProvider = Mock(SamlImplementationProvider)
    providerConfig = Mock(SamlServiceProviderConfig)

    store = new InMemorySamlRequestStore()
    continuation = Mock(SsoLoginContinuation)
    resource = new SamlResource(samlSources, listener, samlImplProvider, store, continuation,
      successUrl, failureUrl)
    browser = new Browser()
  }

  static Saml2Settings settings(String acsUrl) {
    def settings = new Saml2Settings()
    settings.setSpAssertionConsumerServiceUrl(new URL(acsUrl))
    return settings
  }

  /** what every config the resource reads needs for the browser checks */
  void hasBrowserBinding(SamlServiceProviderConfig config, String acsUrl = acs) {
    config.saml2Settings() >> settings(acsUrl)
    config.spPrivateKey >> spKey
    config.signInTo >> "Kwong Pastry"
  }

  /** a post from this server's own page, as the response arrives once posted again */
  Response post(String payload, String registrationId = "sample", String confirm = null, String site = "same-origin") {
    def response = resource.receiveSamlPayload(payload, registrationId, browser.from(site), confirm)
    browser.take(response)
    return response
  }

  static String confirmToken(Response page) {
    return (page.entity.toString() =~ /name="fh_confirm" value="([^"]+)"/)[0][1]
  }

  static boolean asks(Response response) {
    response.status == 200 && response.entity.toString().contains('name="fh_confirm"')
  }

  def "a response with no SAMLResponse goes to the failure page as a configuration problem"() {
    when: "i make a request with no saml payload"
      def response = resource.receiveSamlPayload(payload, "sample", null, null)
    then:
      1 * samlSources.getSourceFromRegistrationId("sample") >> providerConfig
      _ * providerConfig.samlProviderName >> "sample"
      response302(response, failureUrl + "?reason=configuration")
      0 * _
    where:
      payload  | _
      null     | _
      ""       | _
      "     "  | _
  }

  def "a response for an unknown provider goes to the failure page as a configuration problem"() {
    when: "i make a request for an unknown provider"
      def response = resource.receiveSamlPayload("blah", "sample", null, null)
    then:
      1 * samlSources.getSourceFromRegistrationId("sample") >> null
      1 * samlSources.isUnreachable("sample") >> false
      response302(response, failureUrl + "?reason=configuration")
      0 * _
  }

  /** asserts each part itself: in a helper method only the last expression would otherwise count */
  static boolean response302(Response response, String location = failureUrl) {
    assert response.status == 302
    assert response.location == location.toURI()
    return true
  }

  def "if the setup is incomplete, expect a failure"() {
    when:
      def response = resource.receiveSamlPayload("blah", "sample", null, null)
    then:
      1 * samlSources.getSourceFromRegistrationId("sample") >> providerConfig
      _ * providerConfig.samlProviderName >> "sample"
      1 * listener.initialAppSetupComplete() >> false
      response302(response, failureUrl + "?reason=not-set-up")
      0 * _
  }

  def "the identity provider's post is posted again from this server's page, and nothing is read or used up yet"() {
    given:
      samlSources.getSourceFromRegistrationId("sample") >> providerConfig
      hasBrowserBinding(providerConfig)
      listener.initialAppSetupComplete() >> true
    when: "the IdP's page posts it, from its own site (or a browser that says nothing, from its origin)"
      def response = resource.receiveSamlPayload("PHNhbWw+", "sample", headers, null)
    then:
      0 * samlImplProvider.decodeResponse(*_)
      0 * listener.successfulCompletion(*_)
      response.status == 200
      def html = response.entity.toString()
      html.contains('<form method="post" action="https://flags.kwong.example/saml/sample/sso?fh_reposted=1">')
      html.contains('name="SAMLResponse" value="PHNhbWw+"')
      response.headers.getFirst("Content-Security-Policy").toString().contains("frame-ancestors 'none'")
      response.headers.getFirst("X-Frame-Options") == "DENY"
    where:
      headers << [
        new Browser().from("cross-site"),
        new Browser().from("same-site"),
        headers(["Origin": "https://idp.example"]),
        null,
      ]
  }

  def "a browser that doesn't send Sec-Fetch-Site is taken to post from here when its Origin is this server's"() {
    given:
      signsInThroughSample(lingResponse(null, "assertion-omu"))
      def headers = headers(["Origin": "https://FLAGS.kwong.example"])
    when:
      def response = resource.receiveSamlPayload("payload", "sample", headers, null)
    then: "it is read, and the person asked"
      asks(response)
  }

  def "a response already posted again, but still not from here, fails rather than being posted again forever"() {
    given:
      samlSources.getSourceFromRegistrationId("sample") >> providerConfig
      hasBrowserBinding(providerConfig)
      listener.initialAppSetupComplete() >> true
      resource.uriInfo = Mock(UriInfo) {
        getQueryParameters() >> new MultivaluedHashMap<String, String>(["fh_reposted": "1"])
      }
    when: "a browser with no Sec-Fetch-Site posts it with no origin that can be used"
      def response = resource.receiveSamlPayload("payload", "sample", headers, null)
    then:
      0 * samlImplProvider.decodeResponse(*_)
      0 * listener.successfulCompletion(*_)
      response302(response)
    where:
      headers << [headers(["Origin": "null"]), headers([:]), headers(["Origin": "https://idp.example"])]
  }

  def "the origin of this server's page is recognised as a browser sends it"() {
    given:
      hasBrowserBinding(providerConfig, acsUrl)
      def binding = new SamlBrowserBinding(providerConfig)
    expect:
      binding.postedFromHere(headers(["Origin": origin])) == here
    where:
      acsUrl                                          | origin                      | here
      "https://flags.kwong.example/saml/sample/sso"     | "https://flags.kwong.example" | true
      "https://flags.kwong.example:443/saml/sample/sso" | "https://flags.kwong.example" | true
      "http://feature_hub:8085/saml/sample/sso"         | "http://feature_hub:8085"     | true
      "http://feature_hub:8085/saml/sample/sso"         | "http://feature_hub:8086"     | false
      "https://flags.kwong.example/saml/sample/sso"     | "http://flags.kwong.example"  | false
      "https://flags.kwong.example/saml/sample/sso"     | "null"                        | false
  }

  def "we have an invalid payload"() {
    given: "a mock payload decode"
      def payload = Mock(FeatureHubSamlResponse)
      samlSources.getSourceFromRegistrationId("sample") >> providerConfig
      hasBrowserBinding(providerConfig)
    when:
      def response = post("blah")
    then:
      1 * listener.initialAppSetupComplete() >> true
      1 * payload.valid >> false
      1 * payload.inResponseTo() >> null
      1 * samlImplProvider.decodeResponse(_, "blah") >> payload
      1 * payload.validationException >> new RuntimeException("blah")
      response302(response, failureUrl + "?reason=configuration")
      0 * listener.successfulCompletion(*_)
  }

  def "we have a valid payload but are missing name fields"() {
    given:
      signsInThroughSample(lingResponse(null, "assertion-1", null, true, [:]))
    when:
      def response = post("blah")
    then:
      response302(response, failureUrl + "?reason=no-identity")
      0 * listener.successfulCompletion(*_)
  }

  def "email matching logic works"() {
    expect:
      resource.matchEmail("saneman@sane.example.com", ["sane.example.com"])
  }

  def "a valid payload with a display name, or first and last names, signs in once the person says yes"() {
    given:
      signsInThroughSample(lingResponse(null, "assertion-$name", null, true, attributes))
    when:
      def page = post("blah")
    then:
      asks(page)
      0 * listener.successfulCompletion(*_)
    when:
      def response = post("blah", "sample", confirmToken(page))
    then:
      1 * listener.successfulCompletion("ling@kwong.example", name, false, failureUrl, successUrl, 'sample') >>
        Response.ok().build()
      response.status == 200
    where:
      name             | attributes
      "Lingling Kwong" | ["urn:oid:2.16.840.1.113730.3.1.241": ["Lingling Kwong"]]
      "Lingling Kwong" | ["urn:oid:2.5.4.42": ["Lingling"], "urn:oid:2.5.4.4": ["Kwong"]]
  }

  def "we have a valid payload but an invalid email address"() {
    given:
      signsInThroughSample(lingResponse(null, "assertion-sausage"), acs, ["sausage.com"])
    when:
      def response = post("blah")
    then:
      response302(response)
      0 * listener.successfulCompletion(*_)
  }

  def "we have a valid payload and only first name so it will fail"() {
    given:
      signsInThroughSample(lingResponse(null, "assertion-first", null, true, ["urn:oid:2.5.4.42": ["Lingling"]]))
    when:
      def response = post("blah")
    then:
      response302(response, failureUrl + "?reason=no-identity")
      0 * listener.successfulCompletion(*_)
  }

  def "an error in decoding the payload causes a redirect to failure"() {
    given:
      samlSources.getSourceFromRegistrationId("sample") >> providerConfig
      hasBrowserBinding(providerConfig)
      listener.initialAppSetupComplete() >> true
    when:
      def response = post("blah")
    then:
      1 * samlImplProvider.decodeResponse(_, "blah") >> { throw new RuntimeException("bad") }
      response302(response, failureUrl + "?reason=error")
      0 * listener.successfulCompletion(*_)
  }

  def "when we request a redirect from a non existent provider, it goes to the failure page as a configuration problem"() {
    when:
      def response = resource.authRedirect("blah", null, null)
    then:
      1 * samlSources.getSourceFromRegistrationId("blah") >> null
      1 * samlSources.isUnreachable("blah") >> false
      response302(response, failureUrl + "?reason=configuration")
      0 * _
  }

  def "when we request a redirect from a known provider, we get a proper redirect"() {
    given:
      def config = Mock(SamlServiceProviderConfig)
    when:
      def response = resource.authRedirect("blah", null, null)
    then:
      1 * samlSources.getSourceFromRegistrationId("blah") >> config
      1 * config.samlProviderName >> "blah"
      1 * samlImplProvider.createRequest(config) >> new SamlAuthnRequest("http://trouper", "ONELOGIN_kwong")
      response302(response, "http://trouper")
      response.cookies.isEmpty()
      0 * _
  }

  /** a response that signs in Ling, through the "sample" IdP */
  FeatureHubSamlResponse lingResponse(String inResponseTo, String assertionId, Instant expires = null,
                                      boolean validForRequest = true,
                                      Map attributes = ["urn:oid:2.16.840.1.113730.3.1.241": ["Lingling Kwong"]],
                                      String email = "ling@kwong.example") {
    def payload = Stub(FeatureHubSamlResponse)
    payload.inResponseTo() >> inResponseTo
    payload.replayId() >> assertionId
    payload.notOnOrAfter() >> expires
    payload.authnInstant() >> Instant.ofEpochSecond(1798000000)
    payload.isValid() >> true
    payload.isValid(_ as String) >> { String id -> validForRequest && id == inResponseTo }
    payload.validationException >> new ValidationError("InResponseTo doesn't match", ValidationError.WRONG_INRESPONSETO)
    payload.nameId >> email
    payload.attributes >> attributes
    return payload
  }

  void signsInThroughSample(FeatureHubSamlResponse payload, String acsUrl = acs, List<String> domains = []) {
    samlSources.getSourceFromRegistrationId("sample") >> providerConfig
    providerConfig.samlProviderName >> "sample"
    providerConfig.mustMatchEmailDomains >> domains
    providerConfig.userMustExist >> false
    hasBrowserBinding(providerConfig, acsUrl)
    listener.initialAppSetupComplete() >> true
    listener.successfulCompletion(*_) >> Response.ok().build()
    samlImplProvider.decodeResponse(_, _) >> payload
  }

  /** the login started in this browser, from this server's own page: it has the request's cookie */
  void startedInThisBrowser(String requestId) {
    samlImplProvider.createRequest(providerConfig) >> new SamlAuthnRequest("https://idp.example/sso", requestId)
    browser.take(resource.authRedirect("sample", null, browser.from("same-origin")))
  }

  def "an unsolicited response (from the IdP's app tile) signs nobody in until the person presses Continue"() {
    given:
      signsInThroughSample(lingResponse(null, "assertion-orm"))
    when:
      def page = post("payload")
    then: "they are asked, as who, and to what"
      0 * listener.successfulCompletion(*_)
      asks(page)
      def html = page.entity.toString()
      html.contains("Sign in to Kwong Pastry?")
      html.contains("ling@kwong.example")
      page.headers.getFirst("Content-Security-Policy").toString().contains("frame-ancestors 'none'")
      page.headers.getFirst("Cache-Control") == "no-store"
    and: "nothing about the login is used up by asking"
      store.recordAssertion("sample:assertion-orm", Instant.now().plusSeconds(60), Instant.now())
  }

  def "Continue in the browser that was asked signs in, and remembers its person for that provider"() {
    given:
      signsInThroughSample(lingResponse(null, "assertion-orm"))
      def page = post("payload")
    when:
      def response = post("payload", "sample", confirmToken(page))
    then:
      1 * listener.successfulCompletion("ling@kwong.example", "Lingling Kwong", false, failureUrl, successUrl, "sample") >>
        Response.ok().build()
      response.status == 200
      browser.jar.keySet().any { it.startsWith("__Host-fh-saml-login-") }
      browser.jar.keySet().every { !it.startsWith("__Host-fh-saml-confirm") }
  }

  def "a cookie the sign in sets, such as its bearer token, is still sent once the SAML cookies are added"() {
    given:
      signsInThroughSample(lingResponse(null, "assertion-chago"))
      def page = post("payload")
    when:
      def response = post("payload", "sample", confirmToken(page))
    then:
      1 * listener.successfulCompletion(*_) >>
        Response.ok().cookie(new NewCookie.Builder("bearer-token").value("kornaphat").path("/").build()).build()
      response.status == 200
      response.cookies["bearer-token"]?.value == "kornaphat"
      response.cookies.keySet().any { it.startsWith("__Host-fh-saml-login-") }
      response.cookies.keySet().any { it.startsWith("__Host-fh-saml-confirm") }
  }

  def "Continue from another site, a second time, or from a browser without its cookie (another one, or once it expired) is refused"() {
    given:
      signsInThroughSample(lingResponse(null, "assertion-$why"))
      def page = post("payload")
      def token = confirmToken(page)
    when:
      if (why == "twice") {
        post("payload", "sample", token)
        post("payload")
      }
      if (why == "no cookie") browser.jar.keySet().removeIf { it.startsWith("__Host-fh-saml-confirm") }
      def response = post("payload", "sample", token, why == "another site" ? "cross-site" : "same-origin")
    then:
      (why == "twice" ? 1 : 0) * listener.successfulCompletion(*_) >> Response.ok().build()
      response302(response)
    where:
      why << ["another site", "twice", "no cookie"]
  }

  def "two questions open at once in one browser can each be continued, in either order"() {
    given: "Ling opens the tile in two tabs, and is asked in both"
      samlImplProvider.decodeResponse(providerConfig, "payload-juad") >> lingResponse(null, "assertion-juad")
      signsInThroughSample(lingResponse(null, "assertion-tofu"))
      def pages = [tofu: post("payload"), juad: post("payload-juad")]
      def payloads = [tofu: "payload", juad: "payload-juad"]
    when: "each is continued"
      def responses = order.collect { post(payloads[it], "sample", confirmToken(pages[it])) }
    then:
      2 * listener.successfulCompletion(*_) >> Response.ok().build()
      responses*.status == [200, 200]
      browser.jar.keySet().every { !it.startsWith("__Host-fh-saml-confirm") }
    where:
      order << [["tofu", "juad"], ["juad", "tofu"]]
  }

  def "a login that is refused after the person says yes isn't remembered, so they are asked again"() {
    given: "someone who may not use FeatureHub"
      listener.successfulCompletion(*_) >> Response.status(302).location(URI.create(failureUrl)).build()
      signsInThroughSample(lingResponse(null, "assertion-fiona"))
    when:
      def refused = post("payload", "sample", confirmToken(post("payload")))
    then:
      response302(refused)
      browser.jar.isEmpty()
      asks(post("payload"))
  }

  def "a login refused by what was waiting on it isn't remembered"() {
    given:
      signsInThroughSample(lingResponse("ONELOGIN_isaan", "assertion-isaan"))
      startedInThisBrowser("ONELOGIN_isaan")
      continuation.completed(*_) >> Response.status(403).entity("not for you").build()
    when:
      def response = post("payload")
    then:
      response.status == 403
      browser.jar.isEmpty()
  }

  def "Continue with a token that isn't this browser's is refused"() {
    given:
      signsInThroughSample(lingResponse(null, "assertion-fwend"))
      post("payload")
    when:
      def response = post("payload", "sample", "somebody-elses-token")
    then:
      0 * listener.successfulCompletion(*_)
      response302(response)
  }

  def "the confirm cookie lives as long as the person has to press Continue"() {
    given:
      signsInThroughSample(lingResponse(null, "assertion-keep-silent"))
    when:
      def page = resource.receiveSamlPayload("payload", "sample", browser.from("same-origin"), null)
    then:
      def cookie = page.cookies.find { it.key.startsWith("__Host-fh-saml-confirm") }.value
      cookie.maxAge == 300
      cookie.httpOnly
      cookie.secure
      cookie.path == "/"
      cookie.sameSite.name() == "LAX"
  }

  def "signing in from this server's own page asks nothing"() {
    given:
      signsInThroughSample(lingResponse("ONELOGIN_ling", "assertion-1"))
    when: "the login starts from our page, and the IdP's answer is posted again from here"
      startedInThisBrowser("ONELOGIN_ling")
      def response = post("payload")
    then:
      1 * listener.successfulCompletion(*_) >> Response.ok().build()
      response.status == 200
      browser.jar.keySet().every { !it.startsWith("__Host-fh-saml-start-") }
  }

  def "a login started by typing in, or opening a bookmark of, /saml/{id}/auth asks nothing either"() {
    given:
      signsInThroughSample(lingResponse("ONELOGIN_isaan", "assertion-isaan"))
      samlImplProvider.createRequest(providerConfig) >> new SamlAuthnRequest("https://idp.example/sso", "ONELOGIN_isaan")
    when:
      browser.take(resource.authRedirect("sample", null, browser.from("none")))
      def response = post("payload")
    then:
      1 * listener.successfulCompletion(*_) >> Response.ok().build()
      response.status == 200
  }

  def "/saml/{id}/auth opened from another site, or by a browser that doesn't say, ends at the question"() {
    given:
      signsInThroughSample(lingResponse("ONELOGIN_ormkorn", "assertion-ormkorn"))
      samlImplProvider.createRequest(providerConfig) >> new SamlAuthnRequest("https://idp.example/sso", "ONELOGIN_ormkorn")
    when:
      def start = resource.authRedirect("sample", null, browser.from(site))
      browser.take(start)
      def response = post("payload")
    then:
      response302(start, "https://idp.example/sso")
      start.cookies.isEmpty()
      0 * listener.successfulCompletion(*_)
      asks(response)
    where:
      site << ["cross-site", "same-site", null]
  }

  def "a response to a request started in another browser gets the question"() {
    given: "someone else started the login, in their own browser"
      store.recordSent(new SamlAuthnRequest("https://idp.example", "ONELOGIN_attacker"), "sample", Instant.now())
      signsInThroughSample(lingResponse("ONELOGIN_attacker", "assertion-attacker"))
    when: "and its answer arrives in this one"
      def response = post("payload")
    then:
      0 * listener.successfulCompletion(*_)
      asks(response)
    and: "the request is still unanswered, as asking used nothing up"
      store.answerRequest("ONELOGIN_attacker", "sample", Instant.now())
  }

  def "a second tile login as the same person in the same browser asks nothing"() {
    given:
      signsInThroughSample(lingResponse(null, "assertion-tile-1"))
      def page = post("payload")
    when:
      post("payload", "sample", confirmToken(page))
    then:
      1 * listener.successfulCompletion(*_) >> Response.ok().build()
    when: "the same person comes in from the tile again"
      def again = resource.receiveSamlPayload("payload-2", "sample", browser.from("same-origin"), null)
    then:
      1 * samlImplProvider.decodeResponse(_, "payload-2") >> lingResponse(null, "assertion-tile-2")
      1 * listener.successfulCompletion(*_) >> Response.ok().build()
      again.status == 200
  }

  def "a remembered login is for the person it remembers"() {
    given: "Ling said yes in this browser"
      signsInThroughSample(lingResponse(null, "assertion-ling"))
      post("payload", "sample", confirmToken(post("payload")))
      assert browser.jar.keySet().any { it.startsWith("__Host-fh-saml-login-") }
    when: "Orm's account arrives from the same provider"
      def response = resource.receiveSamlPayload("payload-orm", "sample", browser.from("same-origin"), null)
    then:
      1 * samlImplProvider.decodeResponse(_, "payload-orm") >> lingResponse(null, "assertion-orm", null, true,
        ["urn:oid:2.16.840.1.113730.3.1.241": ["Orm Kornaphat"]], "orm@kwong.example")
      0 * listener.successfulCompletion(*_)
      asks(response)
  }

  def "a remembered login is for the provider it was made for"() {
    given: "Ling said yes to the sample provider in this browser"
      signsInThroughSample(lingResponse(null, "assertion-ling"))
      post("payload", "sample", confirmToken(post("payload")))
      assert browser.jar.keySet().any { it.startsWith("__Host-fh-saml-login-") }
    and: "another provider signs Ling in too"
      def other = Mock(SamlServiceProviderConfig)
      samlSources.getSourceFromRegistrationId("omu") >> other
      other.samlProviderName >> "omu"
      other.mustMatchEmailDomains >> []
      hasBrowserBinding(other, "https://flags.kwong.example/saml/omu/sso")
    when: "Ling's account arrives through it"
      def response = resource.receiveSamlPayload("payload-omu", "omu", browser.from("same-origin"), null)
    then:
      1 * samlImplProvider.decodeResponse(other, "payload-omu") >> lingResponse(null, "assertion-omu")
      0 * listener.successfulCompletion(*_)
      asks(response)
  }

  def "a remembered login cookie that has been changed, or has expired, is not trusted"() {
    given:
      def start = Instant.parse('2026-12-25T09:00:00Z')
      resource.clock = Clock.fixed(start, ZoneOffset.UTC)
      signsInThroughSample(lingResponse(null, "assertion-ling-$change"))
      post("payload", "sample", confirmToken(post("payload")))
      def name = browser.jar.keySet().find { it.startsWith("__Host-fh-saml-login-") }
      assert name != null
    when:
      if (change == "signature") browser.jar[name] = browser.jar[name].replaceAll(/\.[^.]+$/, ".AAAA")
      if (change == "expiry") browser.jar[name] = browser.jar[name].replaceAll(/\.(\d+)\./) { all, n -> ".${(n as long) + 86400}." }
      if (change == "expired") resource.clock = Clock.fixed(start.plus(SamlBrowserBinding.rememberLifetime), ZoneOffset.UTC)
      def response = resource.receiveSamlPayload("payload-again", "sample", browser.from("same-origin"), null)
    then:
      1 * samlImplProvider.decodeResponse(_, "payload-again") >> lingResponse(null, "assertion-ling-$change-again")
      0 * listener.successfulCompletion(*_)
      asks(response)
    where:
      change << ["signature", "expiry", "expired"]
  }

  def "over plain http, signing in from our page still works, with cookies scoped to /saml/"() {
    given:
      signsInThroughSample(lingResponse("ONELOGIN_http", "assertion-http"), "http://localhost:8085/saml/sample/sso")
      samlImplProvider.createRequest(providerConfig) >> new SamlAuthnRequest("https://idp.example/sso", "ONELOGIN_http")
    when:
      def start = resource.authRedirect("sample", null, browser.from("same-origin"))
      browser.take(start)
      def response = post("payload")
    then:
      def cookie = start.cookies.values().first()
      cookie.name.startsWith("fh-saml-start-")
      !cookie.secure
      cookie.path == "/saml/"
      1 * listener.successfulCompletion(*_) >> Response.ok().build()
      response.status == 200
  }

  def "a response answering a request this server sent signs in once, and not again"() {
    given:
      signsInThroughSample(lingResponse("ONELOGIN_ling", "assertion-1"))
      startedInThisBrowser("ONELOGIN_ling")
      def jar = new HashMap(browser.jar)
    when:
      def first = post("payload")
    then:
      1 * listener.successfulCompletion(*_) >> Response.ok().build()
      first.status == 200
    when: "a second response answers the same request, with a different assertion, in a browser still holding the cookie"
      browser.jar = jar
      def second = resource.receiveSamlPayload("payload-2", "sample", browser.from("same-origin"), null)
    then:
      1 * samlImplProvider.decodeResponse(_, "payload-2") >> lingResponse("ONELOGIN_ling", "assertion-2")
      0 * listener.successfulCompletion(*_)
      response302(second, failureUrl + "?reason=expired")
  }

  def "a response answering a request this server didn't send is refused, even when confirmed"() {
    given:
      signsInThroughSample(lingResponse("ONELOGIN_someone_else", "assertion-3"))
    when:
      def response = post("payload", "sample", confirmToken(post("payload")))
    then:
      0 * listener.successfulCompletion(*_)
      response302(response, failureUrl + "?reason=expired")
  }

  def "a response answering a request sent for another IdP, or one that has expired, is refused"() {
    given:
      store.recordRequest("ONELOGIN_tofu", "other-idp", Instant.now().plusSeconds(600))
      store.recordRequest("ONELOGIN_uni", "sample", Instant.now().minusSeconds(1))
    when:
      signsInThroughSample(lingResponse(requestId, "assertion-$requestId"))
      def response = post("payload", "sample", confirmToken(post("payload")))
    then:
      0 * listener.successfulCompletion(*_)
      response302(response, failureUrl + "?reason=expired")
    where:
      requestId << ["ONELOGIN_tofu", "ONELOGIN_uni"]
  }

  def "a replayed assertion is refused, even with no request involved"() {
    given:
      signsInThroughSample(lingResponse(null, "assertion-chago"))
    when:
      post("payload", "sample", confirmToken(post("payload")))
      def replay = post("payload")
    then:
      1 * listener.successfulCompletion(*_) >> Response.ok().build()
      response302(replay, failureUrl + "?reason=expired")
  }

  def "an assertion posted again after its NotOnOrAfter, while the clock drift still lets it through, is refused"() {
    given:
      def start = Instant.parse('2026-12-23T09:00:00Z')
      resource.clock = Clock.fixed(start, ZoneOffset.UTC)
      signsInThroughSample(lingResponse(null, "assertion-juad", start.plusSeconds(5)))
    when:
      post("payload", "sample", confirmToken(post("payload")))
      resource.clock = Clock.fixed(start.plusSeconds(60), ZoneOffset.UTC)
      def replay = post("payload")
    then:
      1 * listener.successfulCompletion(*_) >> Response.ok().build()
      response302(replay, failureUrl + "?reason=expired")
  }

  def "a source found whatever the case of its name records under its own name, so a login works and a replay is refused"() {
    given: "the source is found by any spelling of its name"
      samlSources.getSourceFromRegistrationId(_) >> providerConfig
      providerConfig.samlProviderName >> "sample"
      providerConfig.mustMatchEmailDomains >> []
      providerConfig.userMustExist >> false
      hasBrowserBinding(providerConfig)
      listener.initialAppSetupComplete() >> true
      samlImplProvider.createRequest(providerConfig) >> new SamlAuthnRequest("https://idp.example", "ONELOGIN_kwong")
      samlImplProvider.decodeResponse(_, "payload") >> lingResponse("ONELOGIN_kwong", "assertion-kwong")
      samlImplProvider.decodeResponse(_, "tile") >> lingResponse(null, "assertion-isaan")
    when: "the login starts with one spelling, and the IdP answers to the source's own"
      browser.take(resource.authRedirect("Sample", null, browser.from("same-origin")))
      def login = post("payload")
    then:
      1 * listener.successfulCompletion(*_) >> Response.ok().build()
      login.status == 200
    when: "an unsolicited one is posted again under another spelling"
      post("tile")
      def replay = post("tile", "SAMPLE")
    then:
      1 * listener.successfulCompletion(*_) >> Response.ok().build()
      response302(replay, failureUrl + "?reason=expired")
  }

  def "a response with nothing to identify its assertion by is refused"() {
    given:
      signsInThroughSample(lingResponse(null, null))
    when:
      def response = post("payload", "sample", confirmToken(post("payload")))
    then:
      0 * listener.successfulCompletion(*_)
      response302(response, failureUrl + "?reason=expired")
  }

  def "a response that isn't valid for the request it names is refused"() {
    given: "the library says it doesn't answer that request"
      signsInThroughSample(lingResponse("ONELOGIN_fiona", "assertion-fiona", null, false))
      startedInThisBrowser("ONELOGIN_fiona")
    when:
      def response = post("payload")
    then:
      0 * listener.successfulCompletion(*_)
      response302(response, failureUrl + "?reason=expired&detail=saml-15")
  }

  def "the request a redirect sends is then accepted as answered"() {
    given:
      def config = Mock(SamlServiceProviderConfig)
      samlSources.getSourceFromRegistrationId("sample") >> config
      config.samlProviderName >> "sample"
      hasBrowserBinding(config)
      samlImplProvider.createRequest(config) >> new SamlAuthnRequest("https://idp.example/sso", "ONELOGIN_juad")
    when:
      resource.authRedirect("sample", null, browser.from("same-origin"))
    then:
      store.answerRequest("ONELOGIN_juad", "sample", Instant.now())
      !store.answerRequest("ONELOGIN_juad", "sample", Instant.now())
  }

  def "a response to a request started for something waiting on the login carries on there"() {
    given:
      signsInThroughSample(lingResponse("ONELOGIN_chago", "assertion-chago"))
      samlImplProvider.createRequest(providerConfig) >> new SamlAuthnRequest("https://idp.example/sso", "ONELOGIN_chago")
      continuation.starting("pending-chago", "saml:ONELOGIN_chago", _, _) >> true
    when: "the login for it was started from another site (an assistant's page), which has checked the browser"
      browser.take(resource.authRedirect("sample", "pending-chago", browser.from("cross-site")))
      def response = post("payload")
    then:
      1 * continuation.completed("saml:ONELOGIN_chago", { VerifiedSsoLogin l ->
        l.email == "ling@kwong.example" && l.provider == "sample" && l.authenticatedAt.epochSecond == 1798000000 }, _) >>
        Response.status(302).location(URI.create("https://kwong.example/mcp/oauth/consent")).build()
      0 * listener.successfulCompletion(*_)
      response302(response, "https://kwong.example/mcp/oauth/consent")
      browser.jar.keySet().any { it.startsWith("__Host-fh-saml-login-") }
  }

  def "an unsolicited response never carries on anything waiting on a login"() {
    given:
      signsInThroughSample(lingResponse(null, "assertion-tofu"))
    when:
      def response = post("payload", "sample", confirmToken(post("payload")))
    then:
      0 * continuation.completed(*_)
      1 * listener.successfulCompletion(*_) >> Response.ok().build()
      response.status == 200
  }

  def "a replayed response for something waiting is refused before it can carry anything on"() {
    given:
      signsInThroughSample(lingResponse("ONELOGIN_uni", "assertion-uni"))
      samlImplProvider.createRequest(providerConfig) >> new SamlAuthnRequest("https://idp.example/sso", "ONELOGIN_uni")
      continuation.starting(*_) >> true
      browser.take(resource.authRedirect("sample", "pending-uni", browser.from("cross-site")))
      def jar = new HashMap(browser.jar)
    when:
      post("payload")
    then:
      1 * continuation.completed(*_) >> Response.status(302).location(URI.create("https://kwong.example/mcp")).build()
    when:
      browser.jar = jar
      def replay = post("payload")
    then:
      0 * continuation.completed(*_)
      response302(replay, failureUrl + "?reason=expired")
  }

  def "a login started for something waiting tells it the request's id first, and is refused when nothing waits"() {
    given:
      def headers = browser.from("cross-site")
      def config = Mock(SamlServiceProviderConfig)
      samlSources.getSourceFromRegistrationId("sample") >> config
      config.samlProviderName >> "sample"
      hasBrowserBinding(config)
      samlImplProvider.createRequest(config) >> new SamlAuthnRequest("https://idp.example/sso", "ONELOGIN_omu")
      def base = URI.create("https://flags.kwong.example/")
      resource.uriInfo = Stub(UriInfo) { getBaseUri() >> base }
    when:
      def response = resource.authRedirect("sample", "pending-omu", headers)
    then:
      1 * continuation.starting("pending-omu", "saml:ONELOGIN_omu", headers, base) >> waits
      response302(response, waits ? "https://idp.example/sso" : failureUrl + "?reason=expired")
      store.answerRequest("ONELOGIN_omu", "sample", Instant.now()) == waits
      !response.cookies.isEmpty() == waits
    where:
      waits << [true, false]
  }
}
