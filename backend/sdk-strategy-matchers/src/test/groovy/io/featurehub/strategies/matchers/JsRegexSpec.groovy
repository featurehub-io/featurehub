package io.featurehub.strategies.matchers

import io.featurehub.strategies.regex.JsRegex
import spock.lang.Specification

import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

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

  def "whether JavaScript accepts a pattern is told apart from whether Edge can run it: #pattern"() {
    expect:
      JsRegex.isJavaScript(pattern) == accepted
      (JsRegex.compile(pattern) != null) == run
      (JsRegex.compileForTiming(pattern) != null) == accepted
    where:
      pattern                             || accepted | run
      '^(?:a|\\141)+$'                    || true     | true
      '(?<=l+i+)orm'                      || true     | false
      '(?<!a|bc+)x'                       || true     | false
      '(?<=a+?)b'                         || true     | false
      '(?<=a{2,})b'                       || true     | false
      '(?<=(\\w+))-\\1'                   || true     | false
      '(?<=(a)\\1)b'                      || true     | false
      '(?<=\\1(a))b'                      || true     | false
      '(?<=(a)(b)\\1\\2)\\2\\1'            || true     | false
      '(?<=^(a|b(c)+)$|(?=d)e)\\2'        || true     | false
      '(?<=a|bc+)x('                      || false    | false
      '(?<=a|bc+)+x'                      || false    | false
      '(?<=a|bc+)x++'                     || false    | false
      '(?i)a'                             || false    | false
      '(?>a)'                             || false    | false
      'a++'                               || false    | false
      '[b-a]'                             || false    | false
      // the newest engines only
      '(?i:a)'                            || true     | false
      '(?-i:a)'                           || true     | false
      '(?i-:a)'                           || true     | false
      '(?im-s:a)'                         || true     | false
      '(?-:a)'                            || false    | false
      '(?ii:a)'                           || false    | false
      '(?i-i:a)'                          || false    | false
      '(?x:a)'                            || false    | false
      '(?<a>x)|(?<a>y)'                   || true     | false
      '(?:(?<a>x)|(?<a>y))\\k<a>'         || true     | false
      '(?:(?<a>x)|(?<a>y))|(?<a>z)'       || true     | false
      '(?<a>x)(?<a>y)'                    || false    | false
      '(?<a>x(?<a>y))'                    || false    | false
      '(?:(?<a>x)|y)(?<a>z)'              || false    | false
      '(?:(?<a>x)|(?<a>y))(?<a>z)'        || false    | false
      '(?<a>[|]\\|)(?<a>y)'               || false    | false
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
      '^(?<\\u0061>x)\\k<a>$'         | 'xx'        || true
      '^(?<a>x)\\k<\\u0061>$'         | 'xx'        || true
      '^(?<\\u{61}b>x)\\k<a\\u{062}>$' | 'xx'       || true
      '^(?<\\ud835\\udc9c>x)\\k<\\u{1d49c}>$' | 'xx' || true
      '(?<\\u0031a>x)'                | 'x'         || false
      '(?<\\u{110000}>x)'             | 'x'         || false
      '(?<\\ud835>x)'                 | 'x'         || false
      '(?<\\u{d835}\\u{dc9c}>x)'      | 'x'         || false
      '(?<\\u61>x)'                   | 'x'         || false
      '(?<\\x61>x)'                   | 'x'         || false
      '(?<a>x)(?<\\u0061>y)'          | 'xy'        || false
      '(?<1a>orm)'                   | 'orm'       || false
      // Java's identifiers allow U+2E2F VERTICAL TILDE, JavaScript's don't
      '(?<\u2E2F>orm)'               | 'orm'       || false
      '(?<a\u2E2F>orm)'              | 'orm'       || false
      '(?<a\\u{2e2f}>orm)'          | 'orm'       || false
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
      // one unlimited repeat in a look-behind is run when nothing else in it has a | or a count that varies
      '(?<=@[a-z]+\\.)com$'   | 'ling@kwong.com' || true
      '(?<=ka+en )uni'        | 'khon kaaen uni' || true
      '(?<=k[a-z]+en )uni'    | 'khon kaen uni'  || true
      '(?<=o[a-z]+n )uni'     | 'khon kaen uni'  || false
      '(?<=h[a-z]+n )uni'     | 'khon kaen uni'  || false
      '(?<!@[a-z]+\\.)com$'   | 'ling@kwong.com' || false
      '(?<=ling |orm )kwong'  | 'orm kwong'      || true
      '(?<=l{1,4}i?)ng'       | 'lling'          || true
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
      // Java compiles these too, and gets them wrong: an unlimited repeat with a | or another count that varies
      '(?<=a|bc+)x'                 | 'bccx'
      '(?<=@[a-z]+|#)\\.com'        | 'a@foo.com'
      '(?<=z(?:a|bc+))x'            | 'zbccx'
      '(?<=[a-z]{1,3}[a-z]*)x'      | 'cx'
      '(?<=^a{1,3}b*)x'             | 'ax'
      '(?<=.*c?(?:ab)?)x'           | 'zx'
      '(?<=z(?:a{1,3}@*))x'         | 'zax'
  }

  def "a look-behind that Java gets wrong with an unlimited repeat never matches, so it can't turn on a feature JavaScript's leaves off: #pattern"() {
    expect: "JavaScript doesn't match these: Java did, until they were refused"
      !StringConditionals.found(pattern, supplied)
    where:
      pattern               | supplied
      '(?<!a|bc+)x'         | 'bccx'
      '(?<!a|[ab]+c)x'      | 'acx'
      '(?<!@[a-z]*|a)x'     | '@@cx'
      '(?<![a-z]{1,3}@*)x'  | 'bx'
      '(?<!c|.b+@)x'        | 'czbzb@x'
  }

  def "a back reference to a group a look-behind may capture differently is refused, where Java's answer was not JavaScript's: #pattern on #supplied"() {
    expect: "never matches: JavaScript's answer is the last column, and Java gave the opposite"
      JsRegex.compile(pattern) == null
      !StringConditionals.found(pattern, supplied)
    where:
      pattern                       | supplied  || javaScript
      '(?<=(\\w+))-\\1'             | 'ab-ab'   || true
      '(?<=(\\w+))-\\1'             | 'ab-b'    || false
      '(?<=(l+))i\\1'               | 'llil'    || false
      '(?<=(?<ling>l+))i\\k<ling>'  | 'llil'    || false
      '(?<=(l{1,3}))i\\1'           | 'lllil'   || false
      '(?<=(l?l))i\\1'              | 'llil'    || false
      // the group itself has one length, but where it is in the look-behind varies
      '(?<=(\\w)m*)-\\1'            | 'orm-r'   || true
      // alternatives of different lengths, with nothing repeated
      '(?<=(li|i))n\\1'             | 'linli'   || true
      // a repeated group keeps its last repetition: the first one of the text in JavaScript, which goes backwards
      '(?<=(\\w){2})m\\1'           | 'ormo'    || true
      // in a look-behind that a look-behind or look-ahead is in
      '(?<=(?<=(l+))i)n\\1'         | 'llinl'   || false
      // what a look-ahead in a look-behind refers to has been captured in one and not yet in the other
      '(?<=(l)(?=\\1))i'            | 'li'      || true
  }

  def "a back reference to a group in a look-behind of one length, or in any negative look-around, is run as JavaScript's: #pattern on #supplied is #result"() {
    expect:
      StringConditionals.found(pattern, supplied) == result
    where:
      pattern                   | supplied    || result
      '(?<=(\\w))-\\1'          | 'orm-m'     || true
      '(?<=(\\w))-\\1'          | 'orm-o'     || false
      '(?<=(l)(i))n\\2\\1'       | 'linil'     || true
      '(?<=(?<orm>o.m))-\\k<orm>' | 'orm-orm'   || true
      '(\\w)(?<=l+)-\\1'        | 'll-l'      || true
      '(?=(l+))\\1i'            | 'lli'       || true
      // what matched in a negative one is forgotten, so the back reference matches nothing
      '(?<!(l))\\1$'            | 'liing'     || true
      '(?<!(l))i\\1$'           | 'lioi'      || true
      '(?<!(l+))i\\1$'          | 'llioi'     || true
      '(?!(o))r\\1$'            | 'or'        || true
      '(?!(l))\\1i'             | 'lli'       || true
  }

  def "a value too long for Java's engine does not match, and raises no error"() {
    expect:
      !StringConditionals.found('^(l|i|n|g)*!$', 'ling' * 100_000)
  }

  // Node would take hours over these, so this is Edge's own answer
  def "a match that takes too long is given up, and does not match: #pattern"() {
    expect: "an answer in time: a match can't be interrupted, so it runs in a thread that can be left behind"
      !CompletableFuture.supplyAsync { StringConditionals.found(pattern, supplied) }.get(10, TimeUnit.SECONDS)
    where:
      pattern            | supplied
      'Q(a+)+\\1E'       | 'Q' + 'a' * 60
      '\\Q(a+)+\\1\\E'   | 'Q' + 'a' * 60
      '^(l|i|li)*\\1!$'  | 'li' * 40
  }

  def "an ordinary pattern on a long value is not given up: #pattern"() {
    expect:
      StringConditionals.found(pattern, supplied) == result
    where:
      pattern            | supplied                       || result
      '\\Q(a+)+\\E'      | 'Q' + 'a' * 2_000 + 'E'        || true
      'orm$'             | 'ling ' * 200_000 + 'orm'      || true
      'l.*orm$'          | 'ling ' * 400 + 'orm'          || true
      '^.*kwong.*orm$'   | 'kwong ' * 500 + 'orm'         || true
      '\\s+orm$'         | ' ' * 2_000 + 'ling orm'       || true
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
