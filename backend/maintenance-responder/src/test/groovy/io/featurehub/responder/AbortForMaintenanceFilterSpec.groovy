package io.featurehub.responder

import spock.lang.Specification

class AbortForMaintenanceFilterSpec extends Specification {
  def "every API the Management Repository serves gets a 503 during maintenance, SCIM included"() {
    expect:
      AbortForMaintenanceFilter.interceptPrefixes.containsAll(['mr-api', 'saml', 'oauth', 'scim', 'dacha2', 'info'])
  }
}
