package io.featurehub.web.security.oauth.providers

import com.sun.net.httpserver.HttpServer
import groovy.json.JsonOutput
import spock.lang.Specification

/** the metadata fetched over HTTP by the client the server uses, from a provider served on this machine */
class GenericOAuthDiscoveryHttpSpec extends Specification {
  HttpServer server
  String issuer
  List<String> asked = []

  def setup() {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0)
    issuer = "http://127.0.0.1:${server.address.port}/realms/kohn-kaen"
    // only OpenID Connect discovery, as Keycloak serves it
    server.createContext("/") { exchange ->
      asked.add(exchange.requestURI.path)
      def body = exchange.requestURI.path == "/realms/kohn-kaen/.well-known/openid-configuration" ?
        JsonOutput.toJson([issuer: issuer, authorization_endpoint: "$issuer/protocol/openid-connect/auth",
                           token_endpoint: "$issuer/protocol/openid-connect/token",
                           token_endpoint_auth_methods_supported: ["client_secret_basic", "client_secret_post"]]) : null
      def bytes = (body ?: "not found").bytes
      exchange.responseHeaders.add("Content-Type", body ? "application/json" : "text/plain")
      exchange.sendResponseHeaders(body ? 200 : 404, bytes.length)
      exchange.responseBody.withCloseable { it.write(bytes) }
    }
    server.start()
    System.setProperty("oauth2.providers.generic.issuer", issuer)
  }

  def cleanup() {
    server.stop(0)
    System.clearProperty("oauth2.providers.generic.issuer")
  }

  def "the endpoints are found at the issuer's OpenID Connect discovery document"() {
    when:
      def endpoints = GenericOAuthEndpoints.fromSettings()
      endpoints.load()
    then:
      endpoints.authorizationEndpoint() == "$issuer/protocol/openid-connect/auth"
      endpoints.tokenEndpoint() == "$issuer/protocol/openid-connect/token"
      endpoints.secretInHeader() == false
      asked == ["/.well-known/oauth-authorization-server/realms/kohn-kaen",
                "/realms/kohn-kaen/.well-known/openid-configuration"]
  }
}
