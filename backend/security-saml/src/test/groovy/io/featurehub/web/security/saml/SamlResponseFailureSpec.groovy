package io.featurehub.web.security.saml

import cd.connect.app.config.ThreadLocalConfigurationSource
import com.onelogin.saml2.exception.ValidationError
import com.onelogin.saml2.settings.Saml2Settings
import io.featurehub.web.security.oauth.SSOCompletionListener
import io.featurehub.web.security.oauth.SsoLoginContinuation
import jakarta.ws.rs.core.HttpHeaders
import jakarta.ws.rs.core.Response
import org.apache.logging.log4j.Level
import org.apache.logging.log4j.LogManager
import org.apache.logging.log4j.core.LogEvent
import org.apache.logging.log4j.core.LoggerContext
import org.apache.logging.log4j.core.appender.AbstractAppender
import org.apache.logging.log4j.core.config.Property
import spock.lang.Specification

import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList

/** what the failure page is told, and what is logged, when a SAML response is refused */
class SamlResponseFailureSpec extends Specification {
  static class Capture extends AbstractAppender {
    final List<LogEvent> events = new CopyOnWriteArrayList<>()

    Capture() {
      super("saml-failure-capture", null, null, true, Property.EMPTY_ARRAY)
      start()
    }

    @Override
    void append(LogEvent event) {
      events.add(event.toImmutable())
    }

    String text() { events.collect { it.message.formattedMessage }.join("\n") }

    /**
     * true once something logged contains [expected]. The test log configuration makes io.featurehub an AsyncLogger,
     * so events arrive on another thread, and on a loaded machine after the response is returned.
     */
    boolean logged(String expected) {
      def deadline = System.currentTimeMillis() + 5000
      while (!text().contains(expected) && System.currentTimeMillis() < deadline) {
        Thread.sleep(10)
      }
      return text().contains(expected)
    }
  }

  static final String failureUrl = "https://ormkorn.example.com/oauth2-failure"

  Capture capture
  SamlConfigSources sources
  SSOCompletionListener listener
  SamlImplementationProvider decoder
  SamlServiceProviderConfig provider
  SamlResource resource

  /** a post from this server's own page, as a response arrives once the browser has posted it again */
  HttpHeaders fromHere() {
    def headers = Stub(HttpHeaders)
    headers.getHeaderString(SamlBrowserBinding.SEC_FETCH_SITE) >> "same-origin"
    return headers
  }

  def setup() {
    capture = new Capture()
    def ctx = (LoggerContext) LogManager.getContext(false)
    ctx.configuration.getLoggerConfig("io.featurehub.web.security.saml").addAppender(capture, Level.ALL, null)
    ctx.updateLoggers()

    sources = Mock()
    listener = Mock()
    decoder = Mock()
    provider = Mock()

    def settings = new Saml2Settings()
    settings.spAssertionConsumerServiceUrl = new URL("https://ormkorn.example.com/saml/isaan/sso")
    settings.spEntityId = "https://ormkorn.example.com/saml/isaan/metadata"
    provider.saml2Settings() >> settings
    provider.samlProviderName >> "isaan"
    provider.mustMatchEmailDomains >> []
    sources.getSourceFromRegistrationId("isaan") >> provider
    listener.initialAppSetupComplete() >> true

    resource = new SamlResource(sources, listener, decoder, new InMemorySamlRequestStore(),
      Mock(SsoLoginContinuation), "https://ormkorn.example.com/", failureUrl)
  }

  def cleanup() {
    def ctx = (LoggerContext) LogManager.getContext(false)
    ctx.configuration.getLoggerConfig("io.featurehub.web.security.saml").removeAppender(capture.name)
    ctx.updateLoggers()
    ThreadLocalConfigurationSource.clearContext()
  }

  private FeatureHubSamlResponse response(Map args) {
    def payload = Stub(FeatureHubSamlResponse)
    payload.isValid() >> (args.valid ?: false)
    payload.inResponseTo() >> null
    payload.validationException >> args.error
    payload.replayId() >> (args.replayId ?: UUID.randomUUID().toString())
    payload.nameId >> args.nameId
    payload.attributes >> (args.attributes ?: [:])
    payload.notOnOrAfter() >> null
    payload.authnInstant() >> null
    return payload
  }

  private static String location(Response r) {
    assert r.status == 302
    return r.location.toString()
  }

  def "each kind of refused response tells the failure page what kind of problem it was, and logs what to check"() {
    given:
      decoder.decodeResponse(provider, "char-siu") >> response(error: new ValidationError("the library says no", code))
    when:
      def r = resource.receiveSamlPayload("char-siu", "isaan", fromHere(), null)
    then:
      0 * listener.successfulCompletion(*_)
      location(r) == failureUrl + "?reason=" + reason + "&detail=saml-" + code
      capture.logged("SAML isaan: the response was refused (the library says no)")
      capture.logged(hint)
    where:
      code                                       | reason             | hint
      ValidationError.STATUS_CODE_IS_NOT_SUCCESS | "provider-refused" | "isn't assigned to the FeatureHub application"
      ValidationError.INVALID_SIGNATURE          | "configuration"    | "saml.isaan.idp.metadata-file"
      ValidationError.NO_SIGNED_MESSAGE          | "configuration"    | "sign the response"
      ValidationError.WRONG_DESTINATION          | "configuration"    | "`https://ormkorn.example.com/saml/isaan/sso`"
      ValidationError.WRONG_SUBJECTCONFIRMATION  | "configuration"    | "saml.isaan.sp.base-url"
      ValidationError.WRONG_AUDIENCE             | "configuration"    | "`https://ormkorn.example.com/saml/isaan/metadata`"
      ValidationError.WRONG_ISSUER               | "configuration"    | "saml.isaan.idp.entity-id"
      ValidationError.ASSERTION_EXPIRED          | "expired"          | "this server's clock"
      ValidationError.WRONG_INRESPONSETO         | "expired"          | "another sign-in request"
      ValidationError.NO_ENCRYPTED_ASSERTION     | "configuration"    | "saml.isaan.sp.x509-cert"
  }

  /** the library finds a response with no NameID valid, and only throws when it is asked for */
  static class NoNameId implements FeatureHubSamlResponse {
    int code

    boolean isValid() { true }
    boolean isValid(String requestId) { true }
    String getNameId() { throw new ValidationError("no NameID in the assertion", code) }
    Map<String, List<String>> getAttributes() { [:] }
    Exception getValidationException() { null }
    String inResponseTo() { null }
    String replayId() { "pastry-1" }
    Instant notOnOrAfter() { null }
    Instant authnInstant() { null }
  }

  def "a valid response with no NameID says the provider didn't say who signed in"() {
    given:
      decoder.decodeResponse(provider, "char-siu") >> new NoNameId(code: code)
    when:
      def r = resource.receiveSamlPayload("char-siu", "isaan", fromHere(), null)
    then:
      0 * listener.successfulCompletion(*_)
      location(r) == failureUrl + "?reason=no-identity&detail=saml-" + code
      capture.logged("set the identity provider to send the person's email address as the NameID")
    where:
      code << [ValidationError.NO_NAMEID, ValidationError.EMPTY_NAMEID]
  }

  def "a response that isn't XML, which the library refuses while it is read, says to check the provider's settings"() {
    given: "the library itself"
      def real = new SamlResource(sources, listener, new SamlResponseProviderImpl(), new InMemorySamlRequestStore(),
        Mock(SsoLoginContinuation), "https://ormkorn.example.com/", failureUrl)
    when:
      def r = real.receiveSamlPayload("char-siu".bytes.encodeBase64().toString(), "isaan", fromHere(), null)
    then:
      location(r) == failureUrl + "?reason=configuration&detail=saml-" + ValidationError.INVALID_XML_FORMAT
      capture.logged("ACS URL `https://ormkorn.example.com/saml/isaan/sso`")
  }

  def "a NameID that isn't an email address says the provider didn't say who signed in"() {
    given:
      decoder.decodeResponse(provider, "char-siu") >> response(valid: true, nameId: "Kornaphat")
    when:
      def r = resource.receiveSamlPayload("char-siu", "isaan", fromHere(), null)
    then:
      0 * listener.successfulCompletion(*_)
      location(r) == failureUrl + "?reason=no-identity"
      capture.logged("emailAddress format")
  }

  def "a response without a name logs the attribute names it has, not their values"() {
    given:
      decoder.decodeResponse(provider, "char-siu") >> response(valid: true, nameId: "ling@example.com",
        attributes: ["urn:oid:2.5.4.42": ["Lingling"], "department": ["Kwong Pastry"]])
    when:
      def r = resource.receiveSamlPayload("char-siu", "isaan", fromHere(), null)
    then:
      location(r) == failureUrl + "?reason=no-identity"
      capture.logged("[department, urn:oid:2.5.4.42]")
      !capture.text().contains("Kwong Pastry")
  }

  def "a response without a name still goes to saml.misconfigured-url when that is set"() {
    given:
      ThreadLocalConfigurationSource.createContext(["saml.misconfigured-url": "https://docs.example.com/saml"])
      decoder.decodeResponse(provider, "char-siu") >> response(valid: true, nameId: "ling@example.com")
    expect:
      location(resource.receiveSamlPayload("char-siu", "isaan", fromHere(), null)) == "https://docs.example.com/saml"
  }

  def "an unknown provider in the assertion consumer URL logs what that URL must be"() {
    when:
      def r = resource.receiveSamlPayload("char-siu", "Isaan", fromHere(), null)
    then:
      location(r) == failureUrl + "?reason=configuration"
      capture.logged("<sp.base-url>/saml/<provider>/sso")
  }

  def "a provider whose metadata couldn't be fetched yet is unreachable, not unknown"() {
    given:
      sources.isUnreachable("uni") >> true
    expect:
      location(resource.authRedirect("uni", null, null)) == failureUrl + "?reason=unreachable"
      location(resource.receiveSamlPayload("char-siu", "uni", fromHere(), null)) == failureUrl + "?reason=unreachable"
      capture.logged("SAML uni: sign-in refused, as the identity provider's metadata couldn't be fetched yet")
  }

  def "a sign-in request that can't be made is a configuration problem rather than an error page"() {
    given:
      decoder.createRequest(provider) >> { throw new RuntimeException("no SSO url") }
    expect:
      location(resource.authRedirect("isaan", null, null)) == failureUrl + "?reason=configuration"
      capture.logged("single sign-on URL")
  }
}
