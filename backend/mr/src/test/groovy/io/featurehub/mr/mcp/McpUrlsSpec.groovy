package io.featurehub.mr.mcp

import spock.lang.Specification

class McpUrlsSpec extends Specification {
  def "the base URL is the one the client called, through a proxy when there is one"() {
    expect:
      McpUrls.INSTANCE.base(new URI(base)) { String name -> headers[name] } == expected
    where:
      base                          | headers                                                                    || expected
      'http://localhost:8085/'      | [:]                                                                        || 'http://localhost:8085'
      'http://localhost:8085/'      | ['Host': 'flags.kwong.example']                                            || 'http://flags.kwong.example'
      'http://10.0.0.4:8085/fh/'    | ['X-Forwarded-Proto': 'https', 'X-Forwarded-Host': 'isaan.example']        || 'https://isaan.example/fh'
      'http://10.0.0.4:8085/'       | ['X-Forwarded-Proto': 'https, http', 'X-Forwarded-Host': 'a.example, b']   || 'https://a.example'
      'http://10.0.0.4:8085/'       | ['X-Forwarded-Proto': 'gopher', 'X-Forwarded-Host': 'x.example/evil"']     || 'http://10.0.0.4:8085'
      'http://10.0.0.4:8085/'       | ['Host': '[::1]:8085']                                                     || 'http://[::1]:8085'
  }

  def "only this server's own origin passes"() {
    expect:
      McpUrls.INSTANCE.sameOrigin(origin, 'https://flags.kwong.example/fh') == same
    where:
      origin                                 || same
      'https://flags.kwong.example'          || true
      'https://flags.kwong.example:443'      || true
      'http://flags.kwong.example'           || false
      'https://flags.kwong.example.evil.com' || false
      'null'                                 || false
  }

  def "a scheme written in capitals is the same scheme, and keeps its default port"() {
    expect:
      McpUrls.INSTANCE.allowedOrigin('https://flags.kwong.example', 'https://ignored.example', ['HTTPS://flags.kwong.example'])
      McpUrls.INSTANCE.sameOrigin('HTTPS://flags.kwong.example', 'https://flags.kwong.example:443')
      !McpUrls.INSTANCE.sameOrigin('HTTPS://flags.kwong.example', 'http://flags.kwong.example')
  }

  def "listed origins are the only ones that pass, so a rebound host naming itself doesn't"() {
    given:
      def allowed = McpUrls.INSTANCE.origins(' https://flags.kwong.example , https://flags.omuandco.example:8443,')
    expect:
      McpUrls.INSTANCE.allowedOrigin(origin, base, allowed) == passes
      McpUrls.INSTANCE.allowedOrigin(origin, base, []) == sameAsBase
    where:
      origin                                 | base                                || passes | sameAsBase
      'https://flags.kwong.example'          | 'https://flags.kwong.example'       || true   | true
      'https://flags.omuandco.example:8443'  | 'https://flags.kwong.example'       || true   | false
      'http://rebound.example:8085'          | 'http://rebound.example:8085'       || false  | true
      'https://flags.omuandco.example'       | 'https://flags.kwong.example'       || false  | false
  }

  def "the protected resource metadata, built from the request's headers, is never kept by a shared cache"() {
    given:
      def headers = Mock(jakarta.ws.rs.core.HttpHeaders)
      def uriInfo = Mock(jakarta.ws.rs.core.UriInfo)
      uriInfo.baseUri >> new URI('http://localhost:8085/')
    when:
      def response = new McpDiscoveryResource().protectedResource(headers, uriInfo)
    then:
      response.getHeaderString('Cache-Control').split(',')*.trim().contains('private')
  }
}
