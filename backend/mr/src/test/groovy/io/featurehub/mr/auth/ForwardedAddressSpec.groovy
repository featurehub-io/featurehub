package io.featurehub.mr.auth

import spock.lang.Specification

class ForwardedAddressSpec extends Specification {
  def "the first forwarded address is kept only when it is an IP address"() {
    expect:
      AuthApplicationEventListener.firstForwardedAddress(header) == address
    where:
      header                                     || address
      null                                       || null
      ''                                         || null
      ','                                        || null
      ' , 10.0.0.1'                              || null
      '203.0.113.7'                              || '203.0.113.7'
      ' 203.0.113.7 , 10.0.0.1'                  || '203.0.113.7'
      '2001:db8::1, 10.0.0.1'                    || '2001:db8::1'
      'khon-kaen.example'                        || null
      'หลิงหลิง'                                  || null
      '1' * 46                                   || null
      'dead'                                     || null
      '..'                                       || null
      '999.999.999.999'                          || null
      '::ffff:192.0.2.1'                         || '::ffff:192.0.2.1'
  }
}
