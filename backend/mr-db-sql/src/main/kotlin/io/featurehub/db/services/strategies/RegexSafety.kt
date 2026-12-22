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
 * - a repeated group contains something repeated without limit, such as `(a+)+` or `(\w*)*`;
 * - a match attempt against a few probe strings built from the pattern's own characters takes more than
 *   [STEP_BUDGET] steps, which catches the rest of the common forms, such as `(a|aa)+$`.
 *
 * It can't prove a pattern safe in every engine an SDK uses, but it refuses the patterns that are known to blow up.
 */
object RegexSafety {
  const val MAX_LENGTH = 1000
  private const val STEP_BUDGET = 200_000L
  private const val PROBE_LENGTH = 32
  private const val MAX_PROBE_CHARACTERS = 12

  enum class Problem { TOO_LONG, INVALID, NESTED_REPETITION, TOO_SLOW }

  /** null when the pattern is safe, otherwise why it isn't. */
  fun check(pattern: String): Problem? {
    if (pattern.length > MAX_LENGTH) return Problem.TOO_LONG

    val compiled = try {
      Pattern.compile(pattern)
    } catch (e: PatternSyntaxException) {
      return Problem.INVALID
    }

    if (hasNestedRepetition(pattern)) return Problem.NESTED_REPETITION

    return if (probes(pattern).any { tooSlow(compiled, it) }) Problem.TOO_SLOW else null
  }

  /**
   * Whether a repeated group (`*`, `+`, `{n,}` or a large `{n,m}`) can match the same text in more than one way, which
   * is what makes a backtracking engine take exponential time:
   * - it contains something that is itself repeated without limit, such as `(a+)+`;
   * - or two of its alternatives can start with the same character, such as `(a|aa)+` or `(.|x)*`.
   *
   * Escapes and character classes are read as single tokens, so `[+*]` and `\+` aren't quantifiers.
   */
  fun hasNestedRepetition(pattern: String): Boolean {
    val groups = ArrayDeque<Group>()
    groups.addLast(Group())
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
          groups.last().first(OPEN_GROUP)
          groups.addLast(Group())
          lastGroupAmbiguous = false
          i = skipGroupPrefix(pattern, i + 1)
          continue
        }
        '|' -> groups.last().alternative()
        ')' -> {
          val group = if (groups.size > 1) groups.removeLast() else Group()
          if (group.repeats) groups.last().repeats = true
          lastGroupAmbiguous = group.repeats || group.alternativesOverlap()
        }
        '*', '+' -> {
          if (lastGroupAmbiguous) return true
          groups.last().repeats = true
          lastGroupAmbiguous = false
          i = skipModifier(pattern, i + 1)
          continue
        }
        '{' -> {
          val end = pattern.indexOf('}', i)
          val repeats = if (end > i) repetitionIsLarge(pattern.substring(i + 1, end)) else null
          if (repeats == null) {
            token(c.toString())
          } else {
            if (repeats && lastGroupAmbiguous) return true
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

    return false
  }

  private const val OPEN_GROUP = "("

  /** tokens that match nearly any character, so they overlap with whatever another alternative starts with */
  private fun isWide(token: String) =
    token == "." || token.startsWith("[^") || token in setOf("\\w", "\\W", "\\s", "\\S", "\\D", "\\X")

  private class Group {
    var repeats = false
    private val firsts = mutableListOf<String?>(null)

    /** records [token] as the first token of the current alternative, if it doesn't have one yet */
    fun first(token: String) {
      if (firsts.last() == null) firsts[firsts.size - 1] = token
    }

    fun alternative() {
      firsts.add(null)
    }

    fun alternativesOverlap(): Boolean {
      if (firsts.size < 2) return false
      // an alternative that starts with a group isn't looked into: that is rare, and refusing it would refuse
      // ordinary patterns such as ((cat)|(dog))+
      val known = firsts.filterNotNull().filter { it != OPEN_GROUP }
      if (firsts.any { it == null }) return true // an empty alternative matches alongside any other
      return known.size != known.toSet().size || (known.size > 1 && known.any { isWide(it) })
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
