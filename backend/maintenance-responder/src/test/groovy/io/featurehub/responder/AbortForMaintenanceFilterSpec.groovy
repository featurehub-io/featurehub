package io.featurehub.responder

import spock.lang.Specification

class AbortForMaintenanceFilterSpec extends Specification {
  def "MCP and its discovery are answered with a 503 during maintenance, as the admin API is"() {
    given:
      def prefixes = AbortForMaintenanceFilter.DEFAULT_INTERCEPT_PREFIXES.split(',') as List<String>
    when:
      def jersey = AbortForMaintenanceFilter.jerseyPrefixes(prefixes).split(',') as List<String>
    then:
      prefixes.containsAll(['mr-api', 'mcp', '.well-known'])
      jersey.containsAll(['/mcp', '/mcp/*', '/.well-known/*', '/mr-api/*'])
  }

  def "every API the Management Repository serves gets a 503 during maintenance, SCIM included"() {
    expect:
      AbortForMaintenanceFilter.interceptPrefixes.containsAll(['mr-api', 'saml', 'oauth', 'scim', 'dacha2', 'info'])
  }
}
