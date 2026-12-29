package io.featurehub.web.security.oauth.providers

import com.sun.net.httpserver.HttpServer
import groovy.json.JsonOutput
import spock.lang.Specification

/** a realm's metadata fetched over HTTP by the client the server uses, from a Keycloak served on this machine */
class KeycloakDiscoveryHttpSpec extends Specification {
  HttpServer server
  String url
  List<String> asked = []

  def setup() {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0)
    url = "http://127.0.0.1:${server.address.port}"
    server.createContext("/") { exchange ->
      asked.add(exchange.requestURI.rawPath)
      def issuer = "$url/realms/kwong%20pastry"
      def bytes = JsonOutput.toJson([issuer: issuer, authorization_endpoint: "$issuer/protocol/openid-connect/auth",
                                     token_endpoint: "$issuer/protocol/openid-connect/token"]).bytes
      exchange.responseHeaders.add("Content-Type", "application/json")
      exchange.sendResponseHeaders(200, bytes.length)
      exchange.responseBody.withCloseable { it.write(bytes) }
    }
    server.start()
    System.setProperty("oauth2.providers.keycloak.url", url)
  }

  def cleanup() {
    server.stop(0)
    System.clearProperty("oauth2.providers.keycloak.url")
    System.clearProperty("oauth2.providers.keycloak.realm")
  }

  def "a realm whose name has a space is asked for encoded once, whether or not the setting already was"() {
    given:
      System.setProperty("oauth2.providers.keycloak.realm", realm)
    when:
      def endpoints = KeycloakOAuthEndpoints.fromSettings()
      endpoints.load()
    then:
      asked == ["/realms/kwong%20pastry/.well-known/openid-configuration"]
      endpoints.tokenEndpoint() == "$url/realms/kwong%20pastry/protocol/openid-connect/token"
    where:
      realm << ["kwong pastry", "kwong%20pastry"]
  }
}
