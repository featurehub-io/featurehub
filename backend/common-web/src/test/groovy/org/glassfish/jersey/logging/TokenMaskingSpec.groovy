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
      text << ['fhp_short_abc and more', 'fhx_' + BODY + '_' + CHECK, 'lingling kwong', '']
  }

  def "a token next to other letters is still masked"() {
    when:
      def logged = BaseFilteringLogger.maskTokens(text)
    then:
      !logged.contains(BODY)
      logged.contains('fh_(MASKED)')
    where:
      text << [
        'xfhp_' + BODY + '_' + CHECK,
        'fhp_' + BODY + '_' + CHECK + 'x',
        '_fhp_' + BODY + '_' + CHECK,
        '{"name":"orm' + 'fhp_' + BODY + '_' + CHECK + 'sirilak"}',
      ]
  }

  def "a token cut off by the logging size limit is masked"() {
    given:
      def full = '{"name":"chago","token":"fhp_' + BODY + '_' + CHECK + '"}'
      def cut = full.substring(0, full.indexOf('fhp_') + cutAfter)
    when:
      def logged = BaseFilteringLogger.maskTokens(cut)
    then:
      !logged.contains(BODY.substring(0, 10))
      logged.endsWith('fh_(MASKED)')
      logged.contains('chago')
    where:
      cutAfter << [4, 20, 47, 48, 50, 53]
  }
}
