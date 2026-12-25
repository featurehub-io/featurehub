package io.featurehub.web.security.saml

import cd.connect.app.config.ThreadLocalConfigurationSource
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.featurehub.health.CommonFeatureHubFeatures
import org.glassfish.jersey.server.ApplicationHandler
import org.glassfish.jersey.server.ResourceConfig
import spock.lang.Specification

/** starts an application with SAML in it, as the server does, rather than making the classes it is built from */
class SamlStartupSpec extends Specification {
  static final EnvironmentalSamlSourcesSpec samples = new EnvironmentalSamlSourcesSpec()

  HttpServer idp
  ApplicationHandler app
  volatile int status = 200

  def setup() {
    idp = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0)
    idp.createContext("/", { HttpExchange exchange ->
      def body = samples.testMetadataText().bytes
      exchange.sendResponseHeaders(status, body.length)
      exchange.responseBody.write(body)
      exchange.close()
    })
    idp.start()
  }

  def cleanup() {
    idp.stop(0)
    ThreadLocalConfigurationSource.clearContext()
  }

  private void start(Map<String, String> settings) {
    ThreadLocalConfigurationSource.createContext([
      "saml.idp-providers"      : "isaan",
      "saml.adminUiUrlSuccess"  : "https://ormkorn.example.com/",
      "saml.adminUiUrlFailure"  : "https://ormkorn.example.com/oauth2-failure",
    ] + settings)
    app = new ApplicationHandler(new ResourceConfig(CommonFeatureHubFeatures, SamlEnvironmentalFeature))
  }

  private Map<String, String> complete(String entityId) {
    return [
      "saml.isaan.idp.entity-id" : entityId,
      "saml.isaan.sp.base-url"   : "https://ormkorn.example.com",
      "saml.isaan.sp.x509-cert"  : samples.testX509(),
      "saml.isaan.sp.private-key": samples.testPrivateKey(),
    ]
  }

  private static Throwable root(Throwable e) {
    return e.cause == null || e.cause.is(e) ? e : root(e.cause)
  }

  def "a server with a misconfigured provider doesn't start"() {
    when:
      start([:])
    then:
      def e = thrown(Exception)
      root(e).message.contains("SAML is misconfigured, so FeatureHub can't start: saml.isaan.idp.entity-id must be set")
  }

  def "a server whose identity provider answers that it has no metadata there doesn't start"() {
    given:
      status = 404
    when:
      start(complete("http://127.0.0.1:${idp.address.port}/metadata"))
    then:
      def e = thrown(Exception)
      root(e).message.contains("answered HTTP 404")
  }

  def "a server whose identity provider is down starts"() {
    given:
      status = 503
    when:
      start(complete("http://127.0.0.1:${idp.address.port}/metadata"))
    then:
      noExceptionThrown()
      def sources = app.injectionManager.getInstance(SamlConfigSources)
      sources.getSourceFromRegistrationId("isaan") == null
      sources.isUnreachable("isaan")
  }

  def "a server with complete settings starts, with its provider"() {
    when:
      start(complete("http://127.0.0.1:${idp.address.port}/metadata"))
    then:
      app.injectionManager.getInstance(SamlConfigSources).getSourceFromRegistrationId("isaan").samlProviderName == "isaan"
  }
}
