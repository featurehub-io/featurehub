package org.glassfish.jersey.logging

import spock.lang.Specification

class TokenMaskingSpec extends Specification {
  static final String BODY = 'A' * 43
  static final String CHECK = 'b1C2d3'

  def "a FeatureHub token in a logged body is masked"() {
    given:
      def json = """{"name":"kwong pastry","token":"${prefix}_${BODY}_${CHECK}","hint":"${prefix}_…${CHECK.substring(2)}"}"""
    when:
      def logged = BaseFilteringLogger.maskTokens(json.toString())
    then:
      !logged.contains(BODY)
      logged.contains('"token":"fh_(MASKED)"')
      logged.contains('kwong pastry')
    where:
      prefix << ['fhp', 'fhm', 'fhmr', 'fhs']
  }

  def "text that only looks a little like a token is left alone"() {
    expect:
      BaseFilteringLogger.maskTokens(text) == text
    where:
      text << ['fhp_short_abc', 'fhx_' + BODY + '_' + CHECK, 'lingling kwong', '']
  }
}
