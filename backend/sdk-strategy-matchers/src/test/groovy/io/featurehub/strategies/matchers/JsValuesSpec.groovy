package io.featurehub.strategies.matchers

import spock.lang.Specification

class JsValuesSpec extends Specification {
  def "a number is written as JavaScript's String() writes it: #value -> #expected"() {
    expect:
      JsValues.toString(value) == expected
    where:
      value                    || expected
      1.0d                     || '1'
      -3.0d                    || '-3'
      2.5d                     || '2.5'
      -0.25d                   || '-0.25'
      0.0001d                  || '0.0001'
      0.000001d                || '0.000001'
      0.0000001d               || '1e-7'
      1.5e-7d                  || '1.5e-7'
      123456.789d              || '123456.789'
      1e21d                    || '1e+21'
      1.5e22d                  || '1.5e+22'
      -1.5e22d                 || '-1.5e+22'
      Double.NaN               || 'NaN'
      Double.POSITIVE_INFINITY || 'Infinity'
      new BigDecimal('2.50')   || '2.5'
      'kwong'                  || 'kwong'
  }
}
