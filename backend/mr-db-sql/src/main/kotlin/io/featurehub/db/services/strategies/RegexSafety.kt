package io.featurehub.db.services.strategies

import io.featurehub.strategies.regex.JsRegex
import java.util.regex.Pattern

/**
 * Decides whether a regular expression is safe to put in a rollout strategy. Every SDK evaluates a strategy's
 * pattern against the attributes of each user it is asked about, so a pattern that takes exponential time on some
 * input (catastrophic backtracking) can stall the application that uses the SDK. A strategy's pattern is JavaScript's,
 * with no flags (rollout-strategies.yaml, matchers.regex), so it is read as one: `\Q(a+)+\E` is a `Q`, a nested
 * repetition and an `E`, not quoted text. A pattern is refused when:
 *
 * - it is longer than [MAX_LENGTH] characters;
 * - JavaScript rejects it, as it does inline flags (`(?i)`), possessive repetitions (`a++`) and atomic groups
 *   (`(?>...)`): it would never match;
 * - only JavaScript can run it: it has a look-behind that Edge can't run, or something only the newest engines accept
 *   (`(?i:a)`), which never match in Edge ([JsRegex]). It is looked at for the slow forms all the same, as the SDKs run it;
 * - it counts a repetition above [MAX_COUNT], such as `a{5000}` or `(?:){1000000000}`, or repetitions inside
 *   repetitions whose counts multiplied come to more, such as `((?:a){100}){100}` or `(?=(?=a){100}){100}`: that is work the probes below can't
 *   measure when what is repeated reads no characters;
 * - it repeats a group that can match nothing more than once, such as `(?:){1000}` or `(a?|b?)*`: each repetition can
 *   be tried without reading a character, so the probes can't measure it either;
 * - it refers back to a group that doesn't exist, such as `\141` with no groups or `\10` with fewer than ten: JavaScript
 *   reads those as octal characters, but it is more likely a mistake, and older SDKs read it differently
 *   ([Problem.UNSUPPORTED], unless it is slow as well);
 * - a repeated group can match the same text in more than one way (see [hasNestedRepetition]), such as `(a+)+`,
 *   `(\w*)*`, `(a|aa)+` or `(a|[ab])+`;
 * - a match attempt against a few probe strings built from the pattern's own characters takes more than
 *   [STEP_BUDGET] steps, which catches the rest of the common forms.
 *
 * This is a heuristic. It refuses the forms that are known to blow up, but it can't prove a pattern safe in every
 * engine an SDK uses, and some slow patterns get past it.
 */
object RegexSafety {
  const val MAX_LENGTH = 1000
  /** the largest count a repetition may have, as in `{n}`, `{n,}` or `{n,m}` */
  const val MAX_COUNT = 1000
  private const val STEP_BUDGET = 200_000L
  private const val PROBE_LENGTH = 32
  private const val MAX_PROBE_CHARACTERS = 12
  /** stands for any character: what an alternative starts with when its first part is optional */
  private const val ANY = "\u0000ANY"

  enum class Problem {
    TOO_LONG, COUNT_TOO_LARGE, NESTED_REPETITION, TOO_SLOW,
    /** JavaScript rejects it, so it never matches */
    INVALID,
    /**
     * JavaScript accepts it, so an SDK can run it, and nothing slow was found in it, but it is refused: Edge can't run
     * it, or it refers to a group that isn't there
     */
    UNSUPPORTED
  }

  /**
   * Whether [problem] is about what running the pattern could cost. [Problem.INVALID] isn't: a pattern that isn't a
   * JavaScript regular expression never matches, in Edge or in the SDKs, so it costs nothing to run. Nor is
   * [Problem.UNSUPPORTED], which is only given to a pattern that was looked at for the slow forms and has none.
   */
  fun costly(problem: Problem?): Boolean =
    problem != null && problem != Problem.INVALID && problem != Problem.UNSUPPORTED

  /** null when the pattern is safe, otherwise why it isn't. */
  fun check(pattern: String): Problem? {
    if (pattern.length > MAX_LENGTH) return Problem.TOO_LONG

    if (!JsRegex.isJavaScript(pattern)) return Problem.INVALID

    // what is slow about it comes first: a pattern refused for something else as well can still be slow in the SDKs
    val scanned = scan(pattern)
    if (costly(scanned)) return scanned

    val edges = JsRegex.compile(pattern)
    // the SDKs read a look-behind from right to left, and Edge from left to right, so it has to be quick both ways
    val sdks = if (edges == null || "(?<=" in pattern || "(?<!" in pattern) JsRegex.compileForTiming(pattern) else edges
    // one that can't be timed is taken as slow
    if (sdks == null) return Problem.TOO_SLOW
    if (setOfNotNull(edges, sdks).any { timed -> probes(pattern).any { tooSlow(timed, it) } }) return Problem.TOO_SLOW

    return scanned ?: if (edges == null) Problem.UNSUPPORTED else null
  }

  /**
   * Whether a repeated group (`*`, `+`, `{n,}` or a large `{n,m}`) can match the same text in more than one way, which
   * is what makes a backtracking engine take exponential time:
   * - two of its alternatives can start with the same character, such as `(a|aa)+`, `(.|x)*` or `(a|[ab])+`. An
   *   alternative that starts with a group starts with whatever that group's alternatives start with. Only the first
   *   character is compared, so `(ab|ac)+` and `(GET|POST|PUT)+` are refused too, although the next one tells them
   *   apart;
   * - or something repeated inside it can go on into the next repetition, such as `(a+)+`, `(\w+\w)+` or `(a+b?)+`:
   *   nothing that must be there, and that it can't match, ends it before the group starts again. Anything that can
   *   match a varying number of times counts, however few: `(a{1,10})+`, `(a?a)+` and `^(\d{1,3}\.?)+$` too.
   *
   * So `(\.\w+)*` and `([a-z]+\.)+` are accepted: the `.` that must be there ends what `\w+` or `[a-z]+` matches.
   *
   * Escapes and character classes are read as what they match, so `[+*]` and `\+` aren't quantifiers.
   */
  fun hasNestedRepetition(pattern: String): Boolean = scan(pattern) == Problem.NESTED_REPETITION

  /**
   * [variable] is whether it can match a different number of times (`?`, `*`, `+`, `{1,10}`): what it repeats can then
   * go on into what follows, as `(a{1,10})+` and `(a?a)+` show, however small its largest count
   */
  private data class Quantifier(
    val unbounded: Boolean, val optional: Boolean, val variable: Boolean = unbounded || optional,
    /** the most times it repeats what it follows, as far as counting goes: 1 for `?`, `*` and `+` */
    val count: Long = 1,
  ) {
    /** whether it can repeat what it follows more than once */
    val repeats: Boolean get() = unbounded || count > 1

    companion object {
      val ONCE = Quantifier(unbounded = false, optional = false)
    }
  }

  /**
   * a token, or a group that has been closed, with the tokens it can start with and every token in it; [product] is the
   * most its counted repetitions multiply to, [canBeEmpty] whether it can match nothing, and [captured] the capturing
   * groups that always take part when it matches, and match something
   */
  private class Atom(
    val starts: Set<String>, val tokens: Set<String>, val group: Group?, val product: Long = 1,
    val canBeEmpty: Boolean = false, val captured: Set<Int> = setOf(),
    /** a look-ahead or look-behind: it matches no character, but repeating it is work that is counted */
    val assertion: Boolean = false,
  )

  /**
   * a back reference: it matches what its group did, which can be anything, and nothing if the group took no part
   * (it is optional, in another alternative, after the reference or around it) or matched nothing
   */
  private val REFERENCE = Atom(setOf(ANY), setOf(ANY), null, canBeEmpty = true)

  /** a back reference to a group that has always matched something by then: it matches that again, so not nothing */
  private val FILLED_REFERENCE = Atom(setOf(ANY), setOf(ANY), null)

  private class CountTooLarge : RuntimeException(null, null, false, false)

  /**
   * [Problem.COUNT_TOO_LARGE] or [Problem.NESTED_REPETITION], whichever it finds first, otherwise
   * [Problem.UNSUPPORTED] if it has a back reference to a group that isn't there
   */
  private fun scan(pattern: String): Problem? = try {
    scanFor(pattern)
  } catch (e: CountTooLarge) {
    Problem.COUNT_TOO_LARGE
  }

  private fun scanFor(pattern: String): Problem? {
    val groupCount = groupCount(pattern)
    var missingGroup = false
    val overlap = TokenOverlap(pattern)
    val groups = ArrayDeque<Group>()
    groups.addLast(Group(overlap, false))
    var captures = 0
    val names = mutableMapOf<String, Int>()
    var i = 0

    // A look-behind is matched from right to left, so what is before a reference in it is matched after it
    fun reference(number: Int?) {
      groups.last().commitPending()
      val filled = number != null && groups.none { it.lookbehind } && groups.any { it.captured(number) }
      groups.last().atom(if (filled) FILLED_REFERENCE else REFERENCE)
    }

    fun token(t: String) = groups.last().atom(Atom(setOf(t), setOf(t), null))

    while (i < pattern.length) {
      when (pattern[i]) {
        '\\' -> {
          var end = endOfEscape(pattern, i)
          var octal = false
          // a back reference must name a group that is there, with all its digits: `\141` with no groups, or `\10` with
          // fewer than ten, is an octal character. It is refused, but still read as that, to see if it is slow too
          if (i + 1 < pattern.length && pattern[i + 1] in '1'..'9') {
            val digits = pattern.substring(i + 1).takeWhile { it in '0'..'9' }
            octal = digits.toBigInteger() > groupCount.toBigInteger()
            end = if (octal) endOfOctal(pattern, i + 1) else i + 1 + digits.length
          }
          val escape = pattern.substring(i, end)
          if (octal) {
            missingGroup = true
            token(escape)
          } else if (isReference(escape)) {
            reference(if (escape[1] == 'k') names[JsRegex.groupName(escape.substring(3, escape.length - 1))] else escape.substring(1).toIntOrNull())
          } else if (escape !in zeroWidth) {
            token(escape)
          }
          i = end
          continue
        }
        '[' -> {
          val end = endOfClass(pattern, i)
          token(pattern.substring(i, end + 1))
          i = end
        }
        '(' -> {
          val number = if (!pattern.startsWith("(?", i) || namedGroup(pattern, i)) ++captures else null
          if (number != null && namedGroup(pattern, i)) {
            JsRegex.groupName(pattern.substring(i + 3, pattern.indexOf('>', i)))?.let { names[it] = number }
          }
          groups.addLast(Group(overlap, lookarounds.any { pattern.startsWith(it, i) },
            pattern.startsWith("(?<=", i) || pattern.startsWith("(?<!", i), number))
          i = skipGroupPrefix(pattern, i + 1)
          continue
        }
        '|' -> groups.last().alternative()
        ')' -> {
          val group = if (groups.size > 1) groups.removeLast() else Group(overlap, false)
          group.close()
          if (group.lookaround) groups.last().atom(Atom(setOf(), setOf(), null, group.product, assertion = true))
          else groups.last().atom(
            Atom(group.starts(), group.tokens, group, group.product, group.canBeEmpty(), group.alwaysCaptured()))
        }
        '*', '+' -> {
          if (!groups.last().quantified(Quantifier(true, pattern[i] == '*'))) return Problem.NESTED_REPETITION
          i = skipLazy(pattern, i + 1)
          continue
        }
        '?' -> {
          groups.last().quantified(Quantifier(false, true))
          i = skipLazy(pattern, i + 1)
          continue
        }
        '{' -> {
          val counts = COUNTS.matchAt(pattern, i)
          if (counts == null) {
            token("{")
          } else {
            val least = counts.groupValues[1].toLongOrNull() ?: Long.MAX_VALUE
            // {n} is n times, and {n,} has no upper limit
            val exact = counts.groupValues[2].isEmpty()
            val noLimit = counts.groupValues[2] == ","
            val most = if (exact || noLimit) least else counts.groupValues[2].substring(1).toLongOrNull() ?: Long.MAX_VALUE
            if (most > MAX_COUNT) return Problem.COUNT_TOO_LARGE
            val large = noLimit || most > 10
            val quantifier = Quantifier(large, least == 0L, large || least == 0L || least != most, most)
            if (!groups.last().quantified(quantifier)) return Problem.NESTED_REPETITION
            i = skipLazy(pattern, counts.range.last + 1)
            continue
          }
        }
        '^', '$' -> groups.last().zeroWidth()
        else -> token(pattern[i].toString())
      }
      i++
    }

    return if (missingGroup) Problem.UNSUPPORTED else null
  }

  private fun isReference(escape: String) = escape.length > 1 && (escape[1] in '1'..'9' || escape.startsWith("\\k<"))

  /** `{n}`, `{n,}` or `{n,m}`: any other `{` is itself */
  private val COUNTS = Regex("\\{([0-9]+)(,[0-9]*)?}")

  /** how many capturing groups the pattern has */
  private fun groupCount(pattern: String): Int {
    var count = 0
    var i = 0
    while (i < pattern.length) {
      when (pattern[i]) {
        '\\' -> i++
        '[' -> i = endOfClass(pattern, i)
        '(' -> if (!pattern.startsWith("(?", i) || namedGroup(pattern, i)) count++
      }
      i++
    }
    return count
  }

  private fun namedGroup(pattern: String, i: Int): Boolean =
    pattern.startsWith("(?<", i) && lookarounds.none { pattern.startsWith(it, i) }

  /**
   * Whether two tokens can match the same character: tried against the ASCII characters, the pattern's own and a few
   * others, so `a` and `[ab]` overlap and `\d` and `[a-z]` don't. A token that can't be tried on its own only overlaps a
   * token written the same way.
   */
  private class TokenOverlap(pattern: String) {
    // which of these a group turns on, taken as on for the whole pattern: (?i:a|A) and (?s:.|\n) overlap
    private val modifiers = modifiers(pattern)
    private val samples = ((0..0x7f).map { it.toChar() } + pattern.toList() +
      listOf('\u00a0', '\u00e9', '\u00df', '\u0e2b', '\u9127', '\u2028')).distinct().map { it.toString() }
    private val anyButNewLine = Pattern.compile("[^\\n]")
    private val matched = HashMap<String, Set<String>?>()

    private fun matches(token: String): Set<String>? = matched.getOrPut(token) {
      // `.` is taken as Python reads it, matching anything but a new line (`\r` too), as it is broadest there
      if (token == "." && 's' in modifiers) return@getOrPut samples.toSet()
      val p = (if (token == ".") anyButNewLine else JsRegex.compile(token)) ?: return@getOrPut null
      val same = samples.filter { p.matcher(it).matches() }.toSet()
      if ('i' in modifiers) same + same.map { it.lowercase() } + same.map { it.uppercase() } else same
    }

    fun overlap(a: String, b: String): Boolean {
      if (a == b || a == ANY || b == ANY) return true
      val inA = matches(a) ?: return false
      val inB = matches(b) ?: return false
      return inA.any { it in inB }
    }
  }

  /**
   * A group while it is read. For each alternative it keeps what it starts with, and what is repeated in it that
   * nothing has ended yet ([pending]): if that can match what the group starts with, repeating the group is ambiguous.
   */
  private class Group(
    private val overlap: TokenOverlap, val lookaround: Boolean, val lookbehind: Boolean = false,
    /** its number, if it captures */
    private val number: Int? = null,
  ) {
    /** for each alternative, the tokens it can start with; null until something is seen in it */
    private val firsts = mutableListOf<Set<String>?>(null)
    /** every token in the group */
    val tokens = mutableSetOf<String>()
    /** what the group's alternatives end with that is repeated and not ended by anything */
    private val trailing = mutableSetOf<String>()
    /** what is repeated in the current alternative and not yet ended by something it can't match */
    private var pending: Set<String>? = null
    /** the last atom, waiting to find out whether a quantifier follows it */
    private var last: Atom? = null
    /** the most the counted repetitions in it multiply to */
    var product = 1L
      private set
    /** for each alternative, whether it has something it must match, so it can't match nothing */
    private val required = mutableListOf(false)
    /** for each alternative, the capturing groups seen in it so far that always take part and match something */
    private val capturedIn = mutableListOf(mutableSetOf<Int>())

    /**
     * whether the capturing group [number] has always matched something by this point of the current alternative. The
     * atom still waiting for a quantifier counts: this is asked of a group with another open inside it, which nothing
     * can quantify now, or after [commitPending]
     */
    fun captured(number: Int): Boolean = number in capturedIn.last() || last?.captured?.contains(number) == true

    /**
     * the capturing groups that always take part when this group matches, and match something: those every
     * alternative has, and this one if it captures and can't match nothing
     */
    fun alwaysCaptured(): Set<Int> {
      val inEvery = capturedIn.reduce { a, b -> a.intersect(b).toMutableSet() }
      return if (number != null && !canBeEmpty()) inEvery + number else inEvery
    }

    /** the atom waiting for a quantifier is taken without one */
    fun commitPending() {
      commit(Quantifier.ONCE)
    }

    fun atom(atom: Atom) {
      commit(Quantifier.ONCE)
      last = atom
    }

    /** a zero width assertion: it ends the atom before it, but matches no character */
    fun zeroWidth() = commit(Quantifier.ONCE)

    /** false when repeating the atom the quantifier follows is ambiguous */
    fun quantified(quantifier: Quantifier): Boolean = commit(quantifier)

    fun alternative() {
      endAlternative()
      firsts.add(null)
      required.add(false)
      capturedIn.add(mutableSetOf())
    }

    /** whether an alternative can match nothing */
    fun canBeEmpty(): Boolean = required.any { !it }

    fun close() = endAlternative()

    private fun endAlternative() {
      commit(Quantifier.ONCE)
      pending?.let { trailing.addAll(it) }
      pending = null
    }

    private fun commit(quantifier: Quantifier): Boolean {
      val atom = last ?: return true
      last = null
      val group = atom.group

      val weight = atom.product * quantifier.count
      if (atom.assertion) {
        if (weight > MAX_COUNT) throw CountTooLarge()
        product = maxOf(product, weight)
        return true
      }

      if (quantifier.unbounded && group != null && group.ambiguousIfRepeated()) return false
      // repeating what can match nothing: each repetition can be tried without reading anything
      if (quantifier.repeats && atom.canBeEmpty) return false

      if (weight > MAX_COUNT) throw CountTooLarge()
      product = maxOf(product, weight)
      if (!quantifier.optional && !atom.canBeEmpty) required[required.size - 1] = true
      if (!quantifier.optional) capturedIn.last().addAll(atom.captured)

      if (firsts.last() == null) firsts[firsts.size - 1] = if (quantifier.optional) setOf(ANY) else atom.starts
      tokens.addAll(atom.tokens)

      // something that must be there and that what is pending can't match ends what is pending
      val held = pending
      if (held != null && !quantifier.optional && atom.starts.none { s -> held.any { overlap.overlap(it, s) } }) {
        pending = null
      }

      val goesOn: Set<String> = when {
        quantifier.variable -> atom.tokens
        group == null -> setOf()
        group.alternativesOverlap() -> group.tokens
        else -> group.trailing
      }
      if (goesOn.isNotEmpty()) pending = (pending ?: setOf()) + goesOn

      return true
    }

    /** every token an alternative of this group can start with, [ANY] if one can match nothing */
    fun starts(): Set<String> = firsts.flatMap { it ?: setOf(ANY) }.toSet()

    fun ambiguousIfRepeated(): Boolean {
      if (alternativesOverlap()) return true
      val starts = starts()
      return trailing.any { t -> starts.any { s -> overlap.overlap(t, s) } }
    }

    fun alternativesOverlap(): Boolean {
      if (firsts.size < 2) return false
      if (firsts.any { it == null }) return true // an empty alternative matches alongside any other
      val starts = firsts.map { it!! }
      return starts.indices.any { i ->
        (i + 1 until starts.size).any { j -> starts[i].any { a -> starts[j].any { b -> overlap.overlap(a, b) } } }
      }
    }
  }

  /** escapes that match a position rather than a character */
  private val zeroWidth = setOf("\\b", "\\B")

  /** what opens a group that matches a position rather than characters */
  private val lookarounds = listOf("(?=", "(?!", "(?<=", "(?<!")

  /** the index after the escape starting at [start]: `\x41`, `\u0041`, `\012`, `\cA`, `\k<n>` or one character */
  private fun endOfEscape(pattern: String, start: Int): Int {
    val i = start + 1
    if (i >= pattern.length) return pattern.length
    fun hex(count: Int): Int {
      val digits = pattern.substring(i + 1).take(count)
      return if (digits.length == count && digits.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) i + 1 + count
      else i + 1
    }
    return when (pattern[i]) {
      'x' -> hex(2)
      'u' -> hex(4)
      '0' -> i + 1 + pattern.substring(i + 1).take(2).takeWhile { it in '0'..'7' }.length
      // without a letter after it, the backslash is itself, and the c is read next
      'c' -> if (i + 1 < pattern.length && (pattern[i + 1] in 'a'..'z' || pattern[i + 1] in 'A'..'Z')) i + 2 else i
      'k' -> if (pattern.startsWith("<", i + 1) && namedGroups(pattern)) pattern.indexOf('>', i) + 1 else i + 1
      else -> i + 1
    }
  }

  /** the index after the octal character whose first digit is at [start]: up to three digits, at most `\377` */
  private fun endOfOctal(pattern: String, start: Int): Int {
    var end = start
    var value = 0
    while (end < pattern.length && end < start + 3 && pattern[end] in '0'..'7' && value * 8 + (pattern[end] - '0') <= 0xff) {
      value = value * 8 + (pattern[end++] - '0')
    }
    return maxOf(end, start + 1) // \8 and \9 are the digits
  }

  /** `\k` is a reference only in a pattern with a named group; otherwise it is a `k` */
  private fun namedGroups(pattern: String): Boolean {
    var i = 0
    while (i < pattern.length) {
      when (pattern[i]) {
        '\\' -> i++
        '[' -> i = endOfClass(pattern, i)
        '(' -> if (namedGroup(pattern, i)) return true
      }
      i++
    }
    return false
  }

  /** `(?i:` and the like, with the letters turned on: only the newest JavaScript engines accept them */
  private val MODIFIERS = Regex("\\(\\?([ims]*)(?:-[ims]*)?:")

  /** the letters that `(?i:` and the like turn on anywhere in the pattern */
  private fun modifiers(pattern: String): Set<Char> {
    val on = mutableSetOf<Char>()
    var i = 0
    while (i < pattern.length) {
      when (pattern[i]) {
        '\\' -> i++
        '[' -> i = endOfClass(pattern, i)
        '(' -> MODIFIERS.matchAt(pattern, i)?.let { on.addAll(it.groupValues[1].toList()) }
      }
      i++
    }
    return on
  }

  /** skips `?:`, `?i:`, `?=`, `?!`, `?<=`, `?<!` and `?<name>` after an opening bracket */
  private fun skipGroupPrefix(pattern: String, i: Int): Int = when {
    MODIFIERS.matchesAt(pattern, i - 1) -> pattern.indexOf(':', i) + 1
    namedGroup(pattern, i - 1) -> pattern.indexOf('>', i) + 1
    pattern.startsWith("?<", i) -> i + 3
    pattern.startsWith("?", i) -> i + 2
    else -> i
  }

  /** a quantifier may be followed by `?`, which makes it lazy and isn't another quantifier */
  private fun skipLazy(pattern: String, i: Int): Int = if (i < pattern.length && pattern[i] == '?') i + 1 else i

  /** the index of the `]` closing the character class that starts at [start]: the first that isn't escaped */
  private fun endOfClass(pattern: String, start: Int): Int {
    var i = start + 1
    while (i < pattern.length && pattern[i] != ']') i += if (pattern[i] == '\\') 2 else 1
    return minOf(i, pattern.length - 1)
  }

  /**
   * Strings that make a backtracking pattern work hard: a long run of one character the pattern can match, then a
   * character that makes the match fail at the end.
   */
  private fun probes(pattern: String): List<String> {
    val characters = (pattern.filter { it.isLetterOrDigit() || it == ' ' || it == '-' || it == '.' || it == '_' }
      .toSet() + setOf('a', '0', ' ')).take(MAX_PROBE_CHARACTERS)

    return characters.flatMap { c ->
      val run = c.toString().repeat(PROBE_LENGTH)
      listOf("$run!", "$run\u0000")
    }
  }

  private fun tooSlow(pattern: Pattern, input: String): Boolean {
    return try {
      pattern.matcher(CountingCharSequence(input, STEP_BUDGET)).find()
      false
    } catch (e: StepBudgetExceeded) {
      true
    } catch (e: StackOverflowError) {
      true
    }
  }

  private class StepBudgetExceeded : RuntimeException(null, null, false, false)

  /** A string that gives up once it has been read more than [budget] times: the regex engine reads it at every step. */
  private class CountingCharSequence(private val text: String, private val budget: Long) : CharSequence {
    private var reads = 0L

    override val length: Int get() = text.length

    override fun get(index: Int): Char {
      if (++reads > budget) throw StepBudgetExceeded()
      return text[index]
    }

    override fun subSequence(startIndex: Int, endIndex: Int): CharSequence =
      CountingCharSequence(text.substring(startIndex, endIndex), budget - reads)

    override fun toString(): String = text
  }
}
