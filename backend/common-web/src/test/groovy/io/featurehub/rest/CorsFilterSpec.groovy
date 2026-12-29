package io.featurehub.rest

import jakarta.ws.rs.container.ContainerRequestContext
import jakarta.ws.rs.container.ContainerResponseContext
import jakarta.ws.rs.core.MultivaluedHashMap
import jakarta.ws.rs.core.MultivaluedMap
import jakarta.ws.rs.core.Response
import spock.lang.Specification

class CorsFilterSpec extends Specification {
  CorsFilter filter
  ContainerResponseContext response
  ContainerRequestContext request
  MultivaluedMap<String, Object> headers

  def setup() {
    response = Mock(ContainerResponseContext)
    request = Mock(ContainerRequestContext)
    headers = new MultivaluedHashMap<String, Object>()
    response.headers >> headers

    filter = new CorsFilter()
  }

  def "when i request an OPTIONS request, the filter catches it and returns ok"() {
    when:
      filter.filter(request)
    then:
      1 * request.getHeaderString("Origin") >> "origin"
      1 * request.getMethod() >> "OPTIONS"
      1 * request.abortWith({ Response r -> r.status == 200 })
      0 * _
  }

  def "when it is not an options request, the filter ignores it"() {
    when:
      filter.filter(request)
    then:
      1 * request.getHeaderString("Origin") >> null
      0 * _
  }

  def "every non-preflight response gets the same CORS headers, with or without an Origin header"() {
    given:
      request.getHeaderString("Origin") >> origin
      request.getMethod() >> method
    when:
      filter.filter(request, response)
    then:
      headers.get("Access-Control-Allow-Origin") == ["*"]
      (headers.getFirst("Access-Control-Expose-Headers") as String).split(",") as Set == expose
    and: "no preflight-only headers"
      !headers.containsKey("Access-Control-Allow-Methods")
      !headers.containsKey("Access-Control-Allow-Headers")
      !headers.containsKey("Access-Control-Max-Age")
      !headers.containsKey("Access-Control-Allow-Credentials")
    where:
      origin                         | method
      null                           | "GET"
      "https://ormkorn.example.com"  | "GET"
      "https://lingling.example.com" | "POST"
      null                           | "OPTIONS"
  }

  def "the headers don't depend on which origin asked, so a cached response suits every browser"() {
    given:
      def withOrigin = new MultivaluedHashMap<String, Object>()
      def request2 = Mock(ContainerRequestContext)
      def response2 = Mock(ContainerResponseContext)
      request.getHeaderString("Origin") >> null
      request.getMethod() >> "GET"
      request2.getHeaderString("Origin") >> "https://kwong-pastry.example.com"
      request2.getMethod() >> "GET"
      response2.headers >> withOrigin
    when:
      filter.filter(request, response)
      filter.filter(request2, response2)
    then:
      headers == withOrigin
  }

  def "a preflight request gets the full set of headers, without Allow-Credentials"() {
    given:
      request.getHeaderString("Origin") >> "https://ormkorn.example.com"
      request.getMethod() >> "OPTIONS"
    when:
      filter.filter(request, response)
    then:
      headers.get("Access-Control-Allow-Origin") == ["*"]
      (headers.getFirst("Access-Control-Expose-Headers") as String).split(",") as Set == expose
      headers.get("Access-Control-Max-Age") == ["86400"]
      headers.get("Access-Control-Allow-Methods") == ["GET, POST, PUT, DELETE, OPTIONS, HEAD"]
      headers.getFirst("Access-Control-Allow-Headers").toString().contains("etag")
      !headers.containsKey("Access-Control-Allow-Credentials")
  }

  def "headers are never duplicated if the response already has them"() {
    given:
      request.getHeaderString("Origin") >> "https://ormkorn.example.com"
      request.getMethod() >> "GET"
      headers.add("Access-Control-Allow-Origin", "*")
    when:
      filter.filter(request, response)
    then:
      headers.get("Access-Control-Allow-Origin") == ["*"]
  }

  static Set<String> expose = ["etag", "cache-control", "retry-after", "x-fh-admin-ui-minimum", "www-authenticate", "mcp-session-id"] as Set

  def "a browser MCP client on an allowed origin can send MCP's headers and read the login challenge"() {
    given:
      request.getHeaderString("Origin") >> "https://kwong.example.com"
      request.getMethod() >> "OPTIONS"
    when:
      filter.filter(request, response)
    then:
      def allowed = (headers.getFirst("Access-Control-Allow-Headers") as String).split(",") as Set
      allowed.containsAll(["mcp-protocol-version", "mcp-session-id", "authorization"])
      ((headers.getFirst("Access-Control-Expose-Headers") as String).split(",") as Set).contains("www-authenticate")
  }
}
