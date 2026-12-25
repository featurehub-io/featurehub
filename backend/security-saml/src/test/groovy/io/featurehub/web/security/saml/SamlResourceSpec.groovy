package io.featurehub.web.security.saml

import io.featurehub.web.security.oauth.SSOCompletionListener
import io.featurehub.web.security.oauth.SsoLoginContinuation
import io.featurehub.web.security.oauth.VerifiedSsoLogin
import jakarta.ws.rs.core.HttpHeaders
import com.onelogin.saml2.exception.ValidationError
import jakarta.ws.rs.core.Response
import jakarta.ws.rs.core.UriInfo
import spock.lang.Specification

import java.time.Instant
import java.time.ZoneOffset
import java.time.Clock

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

  def setup() {
    samlSources = Mock(SamlConfigSources)
    listener = Mock(SSOCompletionListener)
    samlImplProvider = Mock(SamlImplementationProvider)
    providerConfig = Mock(SamlServiceProviderConfig)

    store = new InMemorySamlRequestStore()
    continuation = Mock(SsoLoginContinuation)
    resource = new SamlResource(samlSources, listener, samlImplProvider, store, continuation,
      successUrl, failureUrl)
  }

  def "a response with no SAMLResponse goes to the failure page as a configuration problem"() {
    when: "i make a request with no saml payload"
      def response = resource.receiveSamlPayload(payload, "sample", null)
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
      def response = resource.receiveSamlPayload("blah", "sample", null)
    then:
      1 * samlSources.getSourceFromRegistrationId("sample") >> null
      1 * samlSources.isUnreachable("sample") >> false
      response302(response, failureUrl + "?reason=configuration")
      0 * _
  }

  def response302(Response response, String location = failureUrl) {
    response.status == 302
    response.headers.containsKey("location")
    response.headers.get("location").get(0) == location.toURI()
  }

  def "if the setup is incomplete, expect a failure"() {
    when:
      def response = resource.receiveSamlPayload("blah", "sample", null)
    then:
      1 * samlSources.getSourceFromRegistrationId("sample") >> providerConfig
      _ * providerConfig.samlProviderName >> "sample"
      1 * listener.initialAppSetupComplete() >> false
      response302(response, failureUrl + "?reason=not-set-up")
      0 * _
  }

  def "we have an invalid payload"() {
    given: "a mock payload decode"
      def payload = Mock(FeatureHubSamlResponse)
    when:
      def response = resource.receiveSamlPayload("blah", "sample", null)
    then:
      1 * samlSources.getSourceFromRegistrationId("sample") >> providerConfig
      _ * providerConfig.samlProviderName >> "sample"
      _ * providerConfig.saml2Settings() >> null
      1 * listener.initialAppSetupComplete() >> true
      1 * payload.valid >> false
      1 * payload.inResponseTo() >> null
      1 * samlImplProvider.decodeResponse(_, "blah") >> payload
      1 * payload.validationException >> new RuntimeException("blah")
      response302(response, failureUrl + "?reason=configuration")
      0 * _
  }

  def "we have a valid payload but are missing name fields"() {
    given: "a mock payload decode"
      def payload = Mock(FeatureHubSamlResponse)
    when:
      def response = resource.receiveSamlPayload("blah", "sample", null)
    then:
      1 * samlSources.getSourceFromRegistrationId("sample") >> providerConfig
      _ * providerConfig.samlProviderName >> "sample"
      1 * providerConfig.mustMatchEmailDomains >> []
      1 * listener.initialAppSetupComplete() >> true
      1 * payload.attributes >> [:]
      1 * payload.nameId >> "fred@fred.com"
      1 * payload.valid >> true
      1 * payload.inResponseTo() >> null
      1 * payload.replayId() >> UUID.randomUUID().toString()
      1 * payload.notOnOrAfter() >> null
      1 * samlImplProvider.decodeResponse(_, "blah") >> payload
      response302(response, failureUrl + "?reason=no-identity")
      0 * _
  }

  def "email matching logic works"() {
    expect:
      resource.matchEmail("saneman@sane.example.com", ["sane.example.com"])
  }

  def "we have a valid payload and a display name so we should get a completion request"() {
    given: "a mock payload decode"
      def payload = Mock(FeatureHubSamlResponse)
    when:
      def response = resource.receiveSamlPayload("blah", "sample", null)
    then:
      1 * samlSources.getSourceFromRegistrationId("sample") >> providerConfig
      _ * providerConfig.samlProviderName >> "sample"
      1 * providerConfig.mustMatchEmailDomains >> ["fred.com"]
      1 * providerConfig.userMustExist >> false
      1 * listener.initialAppSetupComplete() >> true
      1 * payload.attributes >> ["urn:oid:2.16.840.1.113730.3.1.241":["fred"]]
      1 * payload.nameId >> "fred@fred.com"
      1 * payload.valid >> true
      1 * payload.inResponseTo() >> null
      1 * payload.replayId() >> UUID.randomUUID().toString()
      1 * payload.notOnOrAfter() >> null
      1 * samlImplProvider.decodeResponse(_, "blah") >> payload
      1 * listener.successfulCompletion("fred@fred.com",
        "fred", false, failureUrl, successUrl, 'sample') >> Response.ok().build()
      response.status == 200
      0 * _
  }

  def "we have a valid payload but an invalid email address"() {
    given: "a mock payload decode"
      def payload = Mock(FeatureHubSamlResponse)
    when:
      def response = resource.receiveSamlPayload("blah", "sample", null)
    then:
      1 * samlSources.getSourceFromRegistrationId("sample") >> providerConfig
      2 * providerConfig.mustMatchEmailDomains >> ["sausage.com"]
      // read once to record the assertion under, and once to log the refusal
      2 * providerConfig.samlProviderName >> "sausage"
      1 * listener.initialAppSetupComplete() >> true
      1 * payload.nameId >> "fred@fred.com"
      1 * payload.valid >> true
      1 * payload.inResponseTo() >> null
      1 * payload.replayId() >> UUID.randomUUID().toString()
      1 * payload.notOnOrAfter() >> null
      1 * samlImplProvider.decodeResponse(_, "blah") >> payload
      response302(response)
      0 * _
  }

  def "we have a valid payload and first/last names so we should get a completion request"() {
    given: "a mock payload decode"
      def payload = Mock(FeatureHubSamlResponse)
    when:
      def response = resource.receiveSamlPayload("blah", "sample", null)
    then:
      1 * samlSources.getSourceFromRegistrationId("sample") >> providerConfig
      _ * providerConfig.samlProviderName >> "sample"
      1 * providerConfig.mustMatchEmailDomains >> []
      1 * providerConfig.userMustExist >> false
      1 * listener.initialAppSetupComplete() >> true
      1 * payload.attributes >> ["urn:oid:2.5.4.42":["fred"], "urn:oid:2.5.4.4": ["xml"]]
      1 * payload.nameId >> "fred@fred.com"
      1 * payload.valid >> true
      1 * payload.inResponseTo() >> null
      1 * payload.replayId() >> UUID.randomUUID().toString()
      1 * payload.notOnOrAfter() >> null
      1 * samlImplProvider.decodeResponse(_, "blah") >> payload
      1 * listener.successfulCompletion("fred@fred.com", "fred xml", false, failureUrl,
        successUrl, 'sample') >> Response.ok().build()
      response.status == 200
      0 * _
  }


  def "we have a valid payload and only first name so it will fail"() {
    given: "a mock payload decode"
      def payload = Mock(FeatureHubSamlResponse)
    when:
      def response = resource.receiveSamlPayload("blah", "sample", null)
    then:
      1 * samlSources.getSourceFromRegistrationId("sample") >> providerConfig
      _ * providerConfig.samlProviderName >> "sample"
      1 * providerConfig.mustMatchEmailDomains >> []
      1 * listener.initialAppSetupComplete() >> true
      1 * payload.attributes >> ["urn:oid:2.5.4.42":["fred"]]
      1 * payload.nameId >> "fred@fred.com"
      1 * payload.valid >> true
      1 * payload.inResponseTo() >> null
      1 * payload.replayId() >> UUID.randomUUID().toString()
      1 * payload.notOnOrAfter() >> null
      1 * samlImplProvider.decodeResponse(_, "blah") >> payload
      response302(response, failureUrl + "?reason=no-identity")
      0 * _
  }

  def "an error in decoding the payload causes a redirect to failure"() {
    when:
      def response = resource.receiveSamlPayload("blah", "sample", null)
    then:
      1 * samlSources.getSourceFromRegistrationId("sample") >> providerConfig
      _ * providerConfig.samlProviderName >> "sample"
      1 * listener.initialAppSetupComplete() >> true
      1 * samlImplProvider.decodeResponse(_, "blah") >> { throw new RuntimeException("bad") }
      response302(response, failureUrl + "?reason=error")
      0 * _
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
      0 * _
  }

  /** a response that signs in Ling, through the "sample" IdP */
  FeatureHubSamlResponse lingResponse(String inResponseTo, String assertionId, Instant expires = null,
                                      boolean validForRequest = true) {
    def payload = Stub(FeatureHubSamlResponse)
    payload.inResponseTo() >> inResponseTo
    payload.replayId() >> assertionId
    payload.notOnOrAfter() >> expires
    payload.authnInstant() >> Instant.ofEpochSecond(1798000000)
    payload.isValid() >> true
    payload.isValid(_ as String) >> { String id -> validForRequest && id == inResponseTo }
    payload.validationException >> new ValidationError("InResponseTo doesn't match", ValidationError.WRONG_INRESPONSETO)
    payload.nameId >> "ling@kwong.example"
    payload.attributes >> ["urn:oid:2.16.840.1.113730.3.1.241": ["Lingling Kwong"]]
    return payload
  }

  void signsInThroughSample(FeatureHubSamlResponse payload) {
    samlSources.getSourceFromRegistrationId("sample") >> providerConfig
    providerConfig.samlProviderName >> "sample"
    providerConfig.mustMatchEmailDomains >> []
    providerConfig.userMustExist >> false
    listener.initialAppSetupComplete() >> true
    samlImplProvider.decodeResponse(_, _) >> payload
  }

  def "an unsolicited response (from the IdP's app tile) still signs in"() {
    given:
      signsInThroughSample(lingResponse(null, "assertion-orm"))
    when:
      def response = resource.receiveSamlPayload("payload", "sample", null)
    then:
      1 * listener.successfulCompletion("ling@kwong.example", "Lingling Kwong", false, failureUrl, successUrl, "sample") >> Response.ok().build()
      response.status == 200
  }

  def "a response answering a request this server sent signs in once, and not again"() {
    given:
      store.recordSent(new SamlAuthnRequest("https://idp.example", "ONELOGIN_ling"), "sample", Instant.now())
      signsInThroughSample(lingResponse("ONELOGIN_ling", "assertion-1"))
    when:
      def first = resource.receiveSamlPayload("payload", "sample", null)
    then:
      1 * listener.successfulCompletion(*_) >> Response.ok().build()
      first.status == 200
    when: "a second response answers the same request, with a different assertion"
      samlImplProvider.decodeResponse(_, _) >> lingResponse("ONELOGIN_ling", "assertion-2")
      def second = resource.receiveSamlPayload("payload", "sample", null)
    then:
      0 * listener.successfulCompletion(*_)
      response302(second, failureUrl + "?reason=expired")
  }

  def "a response answering a request this server didn't send is refused"() {
    given:
      signsInThroughSample(lingResponse("ONELOGIN_someone_else", "assertion-3"))
    when:
      def response = resource.receiveSamlPayload("payload", "sample", null)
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
      def response = resource.receiveSamlPayload("payload", "sample", null)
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
      resource.receiveSamlPayload("payload", "sample", null)
      def replay = resource.receiveSamlPayload("payload", "sample", null)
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
      resource.receiveSamlPayload("payload", "sample", null)
      resource.clock = Clock.fixed(start.plusSeconds(60), ZoneOffset.UTC)
      def replay = resource.receiveSamlPayload("payload", "sample", null)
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
      listener.initialAppSetupComplete() >> true
      samlImplProvider.createRequest(providerConfig) >> new SamlAuthnRequest("https://idp.example", "ONELOGIN_kwong")
    when: "the login starts with one spelling, and the IdP answers to the source's own"
      resource.authRedirect("Sample", null, null)
      samlImplProvider.decodeResponse(_, _) >> lingResponse("ONELOGIN_kwong", "assertion-kwong")
      def login = resource.receiveSamlPayload("payload", "sample", null)
    then:
      1 * listener.successfulCompletion(*_) >> Response.ok().build()
      login.status == 200
    when: "an unsolicited one is posted again under another spelling"
      samlImplProvider.decodeResponse(_, _) >> lingResponse(null, "assertion-isaan")
      resource.receiveSamlPayload("payload", "sample", null)
      def replay = resource.receiveSamlPayload("payload", "SAMPLE", null)
    then:
      1 * listener.successfulCompletion(*_) >> Response.ok().build()
      response302(replay, failureUrl + "?reason=expired")
  }

  def "a response with nothing to identify its assertion by is refused"() {
    given:
      signsInThroughSample(lingResponse(null, null))
    when:
      def response = resource.receiveSamlPayload("payload", "sample", null)
    then:
      0 * listener.successfulCompletion(*_)
      response302(response, failureUrl + "?reason=expired")
  }

  def "a response that isn't valid for the request it names is refused"() {
    given: "the library says it doesn't answer that request"
      store.recordSent(new SamlAuthnRequest("https://idp.example", "ONELOGIN_fiona"), "sample", Instant.now())
      signsInThroughSample(lingResponse("ONELOGIN_fiona", "assertion-fiona", null, false))
    when:
      def response = resource.receiveSamlPayload("payload", "sample", null)
    then:
      0 * listener.successfulCompletion(*_)
      response302(response, failureUrl + "?reason=expired&detail=saml-15")
  }

  def "the request a redirect sends is then accepted as answered"() {
    given:
      def config = Mock(SamlServiceProviderConfig)
      samlSources.getSourceFromRegistrationId("sample") >> config
      config.samlProviderName >> "sample"
      samlImplProvider.createRequest(config) >> new SamlAuthnRequest("https://idp.example/sso", "ONELOGIN_juad")
    when:
      resource.authRedirect("sample", null, null)
    then:
      store.answerRequest("ONELOGIN_juad", "sample", Instant.now())
      !store.answerRequest("ONELOGIN_juad", "sample", Instant.now())
  }

  def "a response to a request started for something waiting on the login carries on there"() {
    given:
      def headers = Stub(HttpHeaders)
      store.recordSent(new SamlAuthnRequest("https://idp.example", "ONELOGIN_chago"), "sample", Instant.now())
      signsInThroughSample(lingResponse("ONELOGIN_chago", "assertion-chago"))
    when:
      def response = resource.receiveSamlPayload("payload", "sample", headers)
    then:
      1 * continuation.completed("saml:ONELOGIN_chago", { VerifiedSsoLogin l ->
        l.email == "ling@kwong.example" && l.provider == "sample" && l.authenticatedAt.epochSecond == 1798000000 }, headers) >>
        Response.status(302).location(URI.create("https://kwong.example/mcp/oauth/consent")).build()
      0 * listener.successfulCompletion(*_)
      response302(response, "https://kwong.example/mcp/oauth/consent")
  }

  def "an unsolicited response never carries on anything waiting on a login"() {
    given:
      signsInThroughSample(lingResponse(null, "assertion-tofu"))
    when:
      def response = resource.receiveSamlPayload("payload", "sample", Stub(HttpHeaders))
    then:
      0 * continuation.completed(*_)
      1 * listener.successfulCompletion(*_) >> Response.ok().build()
      response.status == 200
  }

  def "a replayed response for something waiting is refused before it can carry anything on"() {
    given:
      store.recordSent(new SamlAuthnRequest("https://idp.example", "ONELOGIN_uni"), "sample", Instant.now())
      signsInThroughSample(lingResponse("ONELOGIN_uni", "assertion-uni"))
      resource.receiveSamlPayload("payload", "sample", Stub(HttpHeaders))
    when:
      def replay = resource.receiveSamlPayload("payload", "sample", Stub(HttpHeaders))
    then:
      0 * continuation.completed(*_)
      response302(replay, failureUrl + "?reason=expired")
  }

  def "a login started for something waiting tells it the request's id first, and is refused when nothing waits"() {
    given:
      def headers = Stub(HttpHeaders)
      def config = Mock(SamlServiceProviderConfig)
      samlSources.getSourceFromRegistrationId("sample") >> config
      config.samlProviderName >> "sample"
      samlImplProvider.createRequest(config) >> new SamlAuthnRequest("https://idp.example/sso", "ONELOGIN_omu")
      def base = URI.create("https://flags.kwong.example/")
      resource.uriInfo = Stub(UriInfo) { getBaseUri() >> base }
    when:
      def response = resource.authRedirect("sample", "pending-omu", headers)
    then:
      1 * continuation.starting("pending-omu", "saml:ONELOGIN_omu", headers, base) >> waits
      response302(response, waits ? "https://idp.example/sso" : failureUrl + "?reason=expired")
      store.answerRequest("ONELOGIN_omu", "sample", Instant.now()) == waits
    where:
      waits << [true, false]
  }
}
