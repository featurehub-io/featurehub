package io.featurehub.web.security.saml

import cd.connect.app.config.ThreadLocalConfigurationSource
import jakarta.ws.rs.ProcessingException
import jakarta.ws.rs.client.Client
import jakarta.ws.rs.client.Invocation
import jakarta.ws.rs.client.WebTarget
import jakarta.ws.rs.core.Response
import kotlin.jvm.functions.Function1
import spock.lang.Specification

/** a SAML provider set in the server's config that is missing a setting, or has a wrong one, stops the server, naming it */
class SamlMisconfigurationSpec extends Specification {
  static final EnvironmentalSamlSourcesSpec samples = new EnvironmentalSamlSourcesSpec()

  Client client

  def setup() {
    client = Mock(Client)
  }

  def cleanup() {
    ThreadLocalConfigurationSource.clearContext()
  }

  private Map<String, String> complete() {
    return [
      "saml.isaan.idp.entity-id"    : "https://idp.kwong-pastry.example.com/metadata",
      "saml.isaan.idp.metadata-text": samples.testMetadataText(),
      "saml.isaan.sp.base-url"      : "https://ormkorn.example.com",
      "saml.isaan.sp.x509-cert"     : samples.testX509(),
      "saml.isaan.sp.private-key"   : samples.testPrivateKey(),
    ]
  }

  private String problemWith(Map<String, String> settings) {
    ThreadLocalConfigurationSource.createContext(settings)
    try {
      new EnvironmentalSamlServiceProviderConfig("isaan", client)
      return null
    } catch (SamlMisconfigured e) {
      return e.message
    }
  }

  def "complete settings load"() {
    expect:
      problemWith(complete()) == null
  }

  def "each setting a provider needs is named when it is missing or blank"() {
    given:
      def settings = complete()
      if (blank) settings[key] = "  " else settings.remove(key)
    expect:
      problemWith(settings) == "$key must be set, as saml.idp-providers lists isaan"
    where:
      key                         | blank
      "saml.isaan.idp.entity-id"  | false
      "saml.isaan.sp.base-url"    | true
      "saml.isaan.sp.x509-cert"   | false
      "saml.isaan.sp.private-key" | true
  }

  def "a base url that isn't a full URL is named"() {
    given:
      def settings = complete()
      settings["saml.isaan.sp.base-url"] = "ormkorn.example.com"
    expect:
      problemWith(settings).startsWith("saml.isaan.sp.base-url is `ormkorn.example.com`, which must be a full")
  }

  def "a base url whose host has an underscore, such as a Docker service's name, is a URL"() {
    given:
      def settings = complete()
      settings["saml.isaan.sp.base-url"] = "http://feature_hub:8085"
    expect:
      problemWith(settings) == null
  }

  def "a base url ending in a slash keeps the URLs its identity provider was set up with"() {
    given:
      def settings = complete()
      settings["saml.isaan.sp.base-url"] = "https://ormkorn.example.com/featurehub/"
      ThreadLocalConfigurationSource.createContext(settings)
    when:
      def saml = new EnvironmentalSamlServiceProviderConfig("isaan", client).saml2Settings()
    then:
      saml.spAssertionConsumerServiceUrl.toExternalForm() == "https://ormkorn.example.com/featurehub//saml/isaan/sso"
      saml.spEntityId == "https://ormkorn.example.com/featurehub//saml/isaan/metadata"
  }

  def "a certificate or key that isn't one is named, with what to give instead"() {
    given:
      def settings = complete()
      settings[key] = "keep-silent-not-base64!"
    expect:
      problemWith(settings).startsWith(expected)
    where:
      key                           | expected
      "saml.isaan.sp.x509-cert"     | "saml.isaan.sp.x509-cert isn't a base64 X.509 certificate"
      "saml.isaan.sp.x509-cert-new" | "saml.isaan.sp.x509-cert-new isn't a base64 X.509 certificate"
      "saml.isaan.sp.private-key"   | "saml.isaan.sp.private-key isn't a base64 PKCS#8 RSA private key"
  }

  def "a certificate and key pasted with their line breaks are read"() {
    given:
      def settings = complete()
      settings["saml.isaan.sp.x509-cert"] = samples.testX509().replaceAll(/(.{64})/, '$1\n')
      settings["saml.isaan.sp.private-key"] = samples.testPrivateKey().replaceAll(/(.{64})/, '$1\r\n')
    expect:
      problemWith(settings) == null
  }

  def "metadata that can't be read, or has nowhere to sign in, is named with where it came from"() {
    given:
      def settings = complete()
      settings["saml.isaan.idp.metadata-text"] = text
    expect:
      problemWith(settings).startsWith(expected)
    where:
      text                                  | expected
      "<html>chago</html>"                  | "SAML provider isaan: the identity provider's metadata (saml.isaan.idp.metadata-text)"
      samples.testMetadataText().replaceAll(/(?s)<md:SingleSignOnService[^>]*>/, "") | "SAML provider isaan: the identity provider's metadata (saml.isaan.idp.metadata-text) has no single sign-on"
  }

  def "a metadata file that isn't there is named"() {
    given:
      def settings = complete()
      settings.remove("saml.isaan.idp.metadata-text")
      settings["saml.isaan.idp.metadata-file"] = "/no/such/kohn-kaen.xml"
    expect:
      problemWith(settings).startsWith("saml.isaan.idp.metadata-file is `/no/such/kohn-kaen.xml`, which can't be read")
  }

  def "metadata that can't be fetched from the entity id says why, and what to set instead"() {
    given:
      def settings = complete()
      settings.remove("saml.isaan.idp.metadata-text")
      def target = Mock(WebTarget)
      def builder = Mock(Invocation.Builder)
      client.target("https://idp.kwong-pastry.example.com/metadata") >> target
      target.request() >> builder
      if (status == null) {
        builder.get() >> { throw new ProcessingException(new UnknownHostException("idp.kwong-pastry.example.com")) }
      } else {
        def response = Mock(Response)
        response.status >> status
        builder.get() >> response
      }
    when:
      ThreadLocalConfigurationSource.createContext(settings)
      new EnvironmentalSamlServiceProviderConfig("isaan", client)
    then: "only a provider that is down is worth trying again"
      def problem = thrown(SamlMisconfigured)
      problem.message.contains(expected)
      problem.message.contains("idp.metadata-file or idp.metadata-text")
      (problem instanceof SamlMetadataUnreachable) == tryAgain
    where:
      status | expected                                             | tryAgain
      404    | "answered HTTP 404"                                  | false
      403    | "answered HTTP 403"                                  | false
      408    | "answered HTTP 408"                                  | true
      429    | "answered HTTP 429"                                  | true
      503    | "answered HTTP 503"                                  | true
      null   | "UnknownHostException: idp.kwong-pastry.example.com" | true
  }

  def "the metadata response is closed whatever the identity provider answers, so its connection isn't held"() {
    given:
      def settings = complete()
      settings.remove("saml.isaan.idp.metadata-text")
      def target = Mock(WebTarget)
      def builder = Mock(Invocation.Builder)
      def response = Mock(Response)
      client.target("https://idp.kwong-pastry.example.com/metadata") >> target
      target.request() >> builder
      builder.get() >> response
      response.status >> status
      response.readEntity(String) >> "<html>keep silent, always wonder</html>"
    when:
      ThreadLocalConfigurationSource.createContext(settings)
      try {
        new EnvironmentalSamlServiceProviderConfig("isaan", client)
      } catch (SamlMisconfigured ignored) {
        // a 503 and unreadable metadata both stop this provider: only the closing matters here
      }
    then:
      (1.._) * response.close()
    where:
      status << [503, 404, 200]
  }

  def "every provider that is misconfigured is named before the server stops"() {
    given:
      ThreadLocalConfigurationSource.createContext(["saml.idp-providers": "isaan, uni"])
    when:
      new EnvironmentSamlProviders(new EnvironmentSamlSourceProviderImpl())
    then:
      def e = thrown(IllegalStateException)
      e.message.contains("saml.isaan.idp.entity-id must be set")
      e.message.contains("saml.uni.idp.entity-id must be set")
  }

  def "a provider that can't be reached is left out, and tried again, while the others work"() {
    given:
      ThreadLocalConfigurationSource.createContext(["saml.idp-providers": "isaan, uni"])
      def isaan = Mock(SamlServiceProviderConfig) { getSamlProviderName() >> "isaan" }
      def uni = Mock(SamlServiceProviderConfig) { getSamlProviderName() >> "uni" }
      def answers = [{ throw new SamlMetadataUnreachable("isaan is down") },
                     { throw new SamlMetadataUnreachable("isaan is down") },
                     { isaan }]
      def provider = Mock(EnvironmentSamlSourceProvider)
      provider.create("isaan", _) >> { answers.remove(0).call() }
      provider.create("uni", _) >> uni
    when: "the server starts"
      def loaded = new EnvironmentSamlProviders(provider)
      def sources = new EnvironmentSamlSources(loaded)
    then:
      sources.getSourceFromRegistrationId("isaan") == null
      sources.isUnreachable("isaan")
      !sources.isUnreachable("uni")
      sources.providers*.code == ["uni"]
    when: "it is still down"
      loaded.loadUnreachable()
    then:
      sources.isUnreachable("isaan")
    when: "it is back"
      loaded.loadUnreachable()
    then: "it is where its place in the settings puts it"
      sources.getSourceFromRegistrationId("isaan") == isaan
      !sources.isUnreachable("isaan")
      sources.providers*.code == ["isaan", "uni"]
  }

  def "the pages a sign-in ends on may be paths on this server"() {
    given:
      def config = ["saml.adminUiUrlSuccess": "/", "saml.adminUiUrlFailure": "/oauth2-failure"]
    when:
      SamlMisconfigured.checkFailurePages({ String k -> config[k] } as Function1<String, String>)
    then:
      noExceptionThrown()
  }

  def "the pages a sign-in ends on must be URLs"() {
    given:
      def config = ["saml.adminUiUrlSuccess": "https://ormkorn.example.com/", "saml.adminUiUrlFailure": failure]
    when:
      SamlMisconfigured.checkFailurePages({ String k -> config[k] } as Function1<String, String>)
    then:
      def e = thrown(IllegalStateException)
      e.message.contains(expected)
    where:
      failure            | expected
      null               | "saml.adminUiUrlFailure must be set"
      "omu/failure"      | "saml.adminUiUrlFailure is `omu/failure`"
  }
}
