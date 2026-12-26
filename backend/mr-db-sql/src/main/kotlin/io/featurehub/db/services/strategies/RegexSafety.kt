package io.featurehub.db.services.strategies

import java.util.regex.Pattern
import java.util.regex.PatternSyntaxException

/**
 * Decides whether a regular expression is safe to put in a rollout strategy. Every SDK evaluates a strategy's
 * pattern against the attributes of each user it is asked about, so a pattern that takes exponential time on some
 * input (catastrophic backtracking) can stall the application that uses the SDK. A pattern is refused when:
 *
 * - it is longer than [MAX_LENGTH] characters;
 * - it doesn't compile;
 * - it counts a repetition above [MAX_COUNT], such as `a{5000}` or `(?:){1000000000}`: that is work the probes below
 *   can't measure when what is repeated reads no characters;
 * - a repeated group contains something repeated without limit, such as `(a+)+` or `(\w*)*`, or alternatives that can
 *   start with the same character, such as `(a|aa)+` or `(a|[ab])+`;
 * - a match attempt against a few probe strings built from the pattern's own characters takes more than
 *   [STEP_BUDGET] steps, which catches the rest of the common forms, such as `(a|aa)+$`.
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

  enum class Problem { TOO_LONG, INVALID, COUNT_TOO_LARGE, NESTED_REPETITION, TOO_SLOW }

  /** null when the pattern is safe, otherwise why it isn't. */
  fun check(pattern: String): Problem? {
    if (pattern.length > MAX_LENGTH) return Problem.TOO_LONG

    val compiled = try {
      Pattern.compile(pattern)
    } catch (e: PatternSyntaxException) {
      return Problem.INVALID
    }

    scan(pattern)?.let { return it }

    return if (probes(pattern).any { tooSlow(compiled, it) }) Problem.TOO_SLOW else null
  }

  /**
   * Whether a repeated group (`*`, `+`, `{n,}` or a large `{n,m}`) can match the same text in more than one way, which
   * is what makes a backtracking engine take exponential time:
   * - it contains something that is itself repeated without limit, such as `(a+)+`;
   * - or two of its alternatives can start with the same character, such as `(a|aa)+`, `(.|x)*` or `(a|[ab])+`. An
   *   alternative that starts with a group starts with whatever that group's alternatives start with.
   *
   * Escapes and character classes are read as single tokens, so `[+*]` and `\+` aren't quantifiers.
   */
  fun hasNestedRepetition(pattern: String): Boolean = scan(pattern) == Problem.NESTED_REPETITION

  /** [Problem.COUNT_TOO_LARGE] or [Problem.NESTED_REPETITION], whichever it finds first, or null */
  private fun scan(pattern: String): Problem? {
    val overlap = TokenOverlap(pattern)
    val groups = ArrayDeque<Group>()
    groups.addLast(Group(overlap))
    // what the atom just finished was, if it was a group: whether a repetition of it is ambiguous
    var lastGroupAmbiguous = false
    var i = 0

    fun token(t: String) {
      groups.last().first(t)
      lastGroupAmbiguous = false
    }

    while (i < pattern.length) {
      when (val c = pattern[i]) {
        '\\' -> {
          token(pattern.substring(i, minOf(i + 2, pattern.length)))
          i += 2
          continue
        }
        '[' -> {
          val end = endOfClass(pattern, i)
          token(pattern.substring(i, end + 1))
          i = end
        }
        '(' -> {
          groups.last().groupOpened()
          groups.addLast(Group(overlap))
          lastGroupAmbiguous = false
          i = skipGroupPrefix(pattern, i + 1)
          continue
        }
        '|' -> groups.last().alternative()
        ')' -> {
          val group = if (groups.size > 1) groups.removeLast() else Group(overlap)
          groups.last().groupClosed(group)
          if (group.repeats) groups.last().repeats = true
          lastGroupAmbiguous = group.repeats || group.alternativesOverlap()
        }
        '*', '+' -> {
          if (lastGroupAmbiguous) return Problem.NESTED_REPETITION
          groups.last().repeats = true
          lastGroupAmbiguous = false
          i = skipModifier(pattern, i + 1)
          continue
        }
        '{' -> {
          val end = pattern.indexOf('}', i)
          val bounds = if (end > i) pattern.substring(i + 1, end) else ""
          val repeats = if (end > i) repetitionIsLarge(bounds) else null
          if (repeats == null) {
            token(c.toString())
          } else {
            if (largestCount(bounds) > MAX_COUNT) return Problem.COUNT_TOO_LARGE
            if (repeats && lastGroupAmbiguous) return Problem.NESTED_REPETITION
            if (repeats) groups.last().repeats = true
            lastGroupAmbiguous = false
            i = skipModifier(pattern, end + 1)
            continue
          }
        }
        '?' -> {
          // an optional atom repeats at most once, so it doesn't change whether the atom before it is ambiguous
        }
        '^', '$' -> {}
        else -> token(c.toString())
      }
      i++
    }

    return null
  }

  /** the largest number in a quantifier's `n`, `n,` or `n,m` */
  private fun largestCount(bounds: String): Long =
    bounds.split(",").maxOf { it.toLongOrNull() ?: if (it.isEmpty()) 0L else Long.MAX_VALUE }

  /**
   * Whether two tokens can match the same character: tried against the ASCII characters, the pattern's own and a few
   * others, so `a` and `[ab]` overlap and `\d` and `[a-z]` don't. A token that can't be tried on its own (such as a
   * back reference) only overlaps a token written the same way.
   */
  private class TokenOverlap(pattern: String) {
    private val flags = if (Regex("""\(\?[a-zA-Z]*i""").containsMatchIn(pattern))
      Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE else 0
    private val samples = ((0..0x7f).map { it.toChar() } + pattern.toList() +
      listOf('\u00a0', '\u00e9', '\u00df', '\u0e2b', '\u9127', '\u2028')).distinct().map { it.toString() }
    private val matched = HashMap<String, Set<String>?>()

    private fun matches(token: String): Set<String>? = matched.getOrPut(token) {
      try {
        val p = Pattern.compile(if (token.length == 1 && token != ".") Pattern.quote(token) else token, flags)
        samples.filter { p.matcher(it).matches() }.toSet()
      } catch (e: PatternSyntaxException) {
        null
      }
    }

    fun overlap(a: String, b: String): Boolean {
      if (a == b) return true
      val inA = matches(a) ?: return false
      val inB = matches(b) ?: return false
      return inA.any { it in inB }
    }
  }

  private class Group(private val overlap: TokenOverlap) {
    var repeats = false
    /** for each alternative, the tokens it can start with; null until something is seen in it */
    private val firsts = mutableListOf<MutableSet<String>?>(null)
    /** whether the current alternative starts with a group that is still open: it starts as that group does */
    private var startsWithOpenGroup = false

    /** records [token] as how the current alternative starts, if nothing has been seen in it yet */
    fun first(token: String) {
      if (firsts.last() == null) firsts[firsts.size - 1] = mutableSetOf(token)
    }

    fun groupOpened() {
      if (firsts.last() == null) {
        firsts[firsts.size - 1] = mutableSetOf()
        startsWithOpenGroup = true
      }
    }

    fun groupClosed(group: Group) {
      if (startsWithOpenGroup) {
        firsts.last()!!.addAll(group.starts())
        startsWithOpenGroup = false
      }
    }

    /** every token an alternative of this group can start with */
    fun starts(): Set<String> = firsts.filterNotNull().flatten().toSet()

    fun alternative() {
      firsts.add(null)
      startsWithOpenGroup = false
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

  /** skips `?:`, `?=`, `?!`, `?<=`, `?<!`, `?>`, `?<name>` and inline flags after an opening bracket */
  private fun skipGroupPrefix(pattern: String, i: Int): Int {
    if (i >= pattern.length || pattern[i] != '?') return i
    var j = i + 1
    if (j < pattern.length && pattern[j] == '<' && j + 1 < pattern.length && pattern[j + 1] != '=' && pattern[j + 1] != '!') {
      val close = pattern.indexOf('>', j)
      return if (close > 0) close + 1 else pattern.length
    }
    while (j < pattern.length && pattern[j] != ':' && pattern[j] != ')' && pattern[j] != '=' && pattern[j] != '!' &&
      pattern[j] != '>' && pattern[j] != '<') j++
    if (j < pattern.length && pattern[j] == '<') j++
    return if (j < pattern.length && pattern[j] != ')') j + 1 else j
  }

  /** null when `{bounds}` isn't a quantifier (Java then reads it literally), else whether it repeats a lot. */
  private fun repetitionIsLarge(bounds: String): Boolean? {
    val parts = bounds.split(",")
    if (parts.isEmpty() || parts.size > 2 || parts[0].isEmpty() || parts[0].any { !it.isDigit() }) return null
    if (parts.size == 1) return (parts[0].toLongOrNull() ?: Long.MAX_VALUE) > 10
    if (parts[1].isEmpty()) return true // {n,} has no upper limit
    if (parts[1].any { !it.isDigit() }) return null
    return (parts[1].toLongOrNull() ?: Long.MAX_VALUE) > 10
  }

  /** a quantifier may be followed by `?` (lazy) or `+` (possessive), which doesn't make it another quantifier */
  private fun skipModifier(pattern: String, i: Int): Int =
    if (i < pattern.length && (pattern[i] == '?' || pattern[i] == '+')) i + 1 else i

  /** the index of the `]` closing the character class that starts at [start], or the end of the pattern */
  private fun endOfClass(pattern: String, start: Int): Int {
    var i = start + 1
    if (i < pattern.length && pattern[i] == '^') i++
    if (i < pattern.length && pattern[i] == ']') i++ // a leading ] is a literal
    var depth = 1
    while (i < pattern.length) {
      when (pattern[i]) {
        '\\' -> i++
        '[' -> depth++
        ']' -> if (--depth == 0) return i
      }
      i++
    }
    return pattern.length - 1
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
