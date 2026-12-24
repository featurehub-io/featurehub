package io.featurehub.strategies.matchers

import spock.lang.Specification

/**
 * JavaScript's patterns beyond the spec's regex_vectors (SpecVectorsSpec). Unless a comment says otherwise, every result
 * here is what new RegExp(pattern).test(supplied) gives in Node, with an invalid pattern as false.
 */
class JsRegexSpec extends Specification {
  def "a back reference to a group that took no part matches nothing: #pattern on #supplied is #result"() {
    expect:
      StringConditionals.found(pattern, supplied) == result
    where:
      pattern                   | supplied   || result
      '^(ling)?\\1orm$'         | 'orm'      || true
      '^(ling)?\\1orm$'         | 'linglingorm' || true
      '^(ling)?\\1orm$'         | 'lingorm'  || false
      '^(?:(l)|(o))\\1\\2$'     | 'll'       || true
      '^(?:(l)|(o))\\1\\2$'     | 'oo'       || true
      '^(?:(l)|(o))\\1\\2$'     | 'lo'       || false
      '^(l|o)\\1$'              | 'oo'       || true
      '^(l|o)\\1$'              | 'ol'       || false
      '^\\1(orm)$'              | 'orm'      || true
      '^(o\\1rm)$'              | 'orm'      || true
      '^(o)(r)(m)\\3\\1$'       | 'ormmo'    || true
      '^(o)\\11$'               | 'o\t'      || true // \11 with one group is octal
      '^(o)\\1{2}1$'            | 'ooo1'     || true
      '^\\8$'                   | '8'        || true
  }

  def "a group's name can have what JavaScript's can: #pattern on #supplied is #result"() {
    expect:
      StringConditionals.found(pattern, supplied) == result
    where:
      pattern                        | supplied    || result
      '^(?<first_name>orm)$'         | 'orm'       || true
      '^(?<$f>orm)\\k<$f>$'          | 'ormorm'    || true
      '^(?<ชื่อ>หลิง)\\k<ชื่อ>$'         | 'หลิงหลิง'    || true
      '^(?<a>o)?\\k<a>rm$'           | 'rm'        || true
      '(?<1a>orm)'                   | 'orm'       || false
      '(?<>orm)'                     | 'orm'       || false
      '(?<a>orm)\\k<b>'              | 'ormorm'    || false
      '(?<a>orm)\\k'                 | 'ormk'      || false
      '(?<a>orm)[\\k]'               | 'ormk'      || false
  }

  def "only JavaScript's digits and escapes count: #pattern on #supplied is #result"() {
    expect:
      StringConditionals.found(pattern, supplied) == result
    where:
      pattern           | supplied    || result
      '^a{๒}$'          | 'a{๒}'      || true
      '^a{๒}$'          | 'aa'        || false
      '^(o)\\1๒$'       | 'oo๒'       || true
      '^\\x๔๑$'         | 'x๔๑'       || true
      '^[\\c1]$'        | '\u0011'    || true
      '^\\c1$'          | '\\c1'      || true
      '^\\cA$'          | '\u0001'    || true
      '^\\101$'         | 'A'         || true
      '^\\Qorm\\E$'     | 'QormE'     || true
      '^[[:alpha:]]$'   | 'a]'        || true
      '^[^\\D๒]$'       | '2'         || true
      '^[^\\D๒]$'       | 'o'         || false
      '^[^\\W\\d]$'     | 'o'         || true
      '^[^\\W\\d]$'     | '2'         || false
      '^orm$'           | 'orm\n'     || false
      '^a{2,1}$'        | 'aa'        || false
      '^a{1$'           | 'a{1'       || true
      '^a??$'           | 'a'         || true
      'a???'            | 'a'         || false
      '(?>orm)'         | 'orm'       || false
      '(orm'            | 'orm'       || false
      'orm)'            | 'orm'       || false
      '*'               | '*'         || false
      '^*'              | '*'         || false
      'orm\\'           | 'orm\\'     || false
      '[orm'            | 'orm'       || false
      '[m-o'            | 'orm'       || false
      ''                | 'orm'       || true
      '(?=o)*orm'       | 'orm'       || true
      '(?<=ling )orm$'  | 'ling orm'  || true
      '(?<!ling )orm$'  | 'ling orm'  || false
      '(?<=l+)orm'      | 'llorm'     || true
      '(?<=^l+ing )orm' | 'lling orm' || true
      '(?<!l+ )orm'     | 'll orm'    || false
      '(?<=l{1,4}(?=o+))orm$' | 'lorm' || true
  }

  def "a look-behind Java can't run never matches, where JavaScript's would: #pattern"() {
    expect:
      !StringConditionals.found(pattern, supplied)
    where:
      pattern              | supplied
      '(?<=l+i+)orm'       | 'liorm'
      '(?<=(?:li)+)orm'    | 'liorm'
      '(?<=l+?)orm'        | 'lorm'
      '(?<=l{2,})orm'      | 'llorm'
      '(l)(?<=\\1)orm'     | 'lorm'
      '(?<!.*l/*?)$'       | 'orm' // Java compiles this one, and gets it wrong
  }

  def "a value too long for Java's engine does not match, and raises no error"() {
    expect:
      !StringConditionals.found('^(l|i|n|g)*!$', 'ling' * 100_000)
  }

  def "a pattern is compiled once and reused, one that never matches included"() {
    expect:
      StringConditionals.cachedPattern('^kwong pastry$').is(StringConditionals.cachedPattern('^kwong pastry$'))
      StringConditionals.cachedPattern('a++') == null
      StringConditionals.cachedPattern('a++') == null
  }

  def "the pattern cache stays usable past its limit"() {
    when:
      (0..StringConditionals.PATTERN_CACHE_LIMIT + 10).each { StringConditionals.cachedPattern("^tofu$it\$") }
    then:
      StringConditionals.found('^tofu7$', 'tofu7')
      !StringConditionals.found('^tofu7$', 'tofu8')
  }
}
