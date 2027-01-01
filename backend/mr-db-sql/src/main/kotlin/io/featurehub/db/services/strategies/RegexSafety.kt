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
 * - it turns on comments mode (the `x` flag, as in `(?x)`), in which whitespace and `#...` are ignored, so what it
 *   repeats can't be read reliably;
 * - it counts a repetition above [MAX_COUNT], such as `a{5000}` or `(?:){1000000000}`, or repetitions inside
 *   repetitions whose counts multiplied come to more, such as `((?:a){100}){100}`: that is work the probes below can't
 *   measure when what is repeated reads no characters;
 * - it repeats a group that can match nothing more than once, such as `(?:){1000}` or `(a?|b?)*`: each repetition can
 *   be tried without reading a character, so the probes can't measure it either;
 * - it refers back to a group that doesn't exist, such as `\141` with no groups or `\10` with fewer than ten: JavaScript
 *   and Python read those as octal characters, so the SDKs would run a different pattern from the one checked;
 * - a repeated group can match the same text in more than one way (see [hasNestedRepetition]), such as `(a+)+`,
 *   `(\w*)*`, `(a|aa)+` or `(a|[ab])+`;
 * - such a group is only repeated a few times, but its counts multiply, or follow one another, to more than
 *   [MAX_CHOICES], such as `(?:(?:ab|ab){10}){3}` or `(?:ab|ab){10}(?:ab|ab){10}`: each can double the time;
 * - any of these is true of what JavaScript and Dart read, which take an escape they don't have as the letter itself (see
 *   [asJavaScript]): `\Q(a+)+\E` is the text `(a+)+` to Java, but a `Q`, then `(a+)+`, then an `E` to them;
 * - Java and JavaScript don't agree where a character class ends or what it holds (see [classesDiffer]), such as
 *   `[^](a+)+]`: one class to Java, but any character, then `(a+)+`, then a `]` to them;
 * - a group repeated without limit, or more than 10 times, can match one repetition in more than one way, though
 *   something that must be there ends each (see [RegexAmbiguity]), such as `(?:(?:ab|ab)c)+` or `(?:a?a?c)+`;
 * - it can match the same text in two ways more than [MAX_CHOICES] times in a row, however that is written (see
 *   [RegexAmbiguity]), such as `(?:a?a?c){10}(?:a?a?c){10}`;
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
  /** the most times in one match that it may have more than one way to match the same text */
  private const val MAX_CHOICES = 10L
  private const val STEP_BUDGET = 200_000L
  private const val PROBE_LENGTH = 32
  private const val MAX_PROBE_CHARACTERS = 12
  /** stands for any character: what an alternative starts with when its first part is optional */
  private const val ANY = "\u0000ANY"

  enum class Problem { TOO_LONG, INVALID, COMMENTS_MODE, COUNT_TOO_LARGE, NESTED_REPETITION, TOO_SLOW }

  /** null when the pattern is safe, otherwise why it isn't. */
  fun check(pattern: String): Problem? {
    if (pattern.length > MAX_LENGTH) return Problem.TOO_LONG

    val compiled = try {
      Pattern.compile(pattern)
    } catch (e: PatternSyntaxException) {
      return Problem.INVALID
    }

    if (classesDiffer(pattern)) return Problem.INVALID

    problem(pattern, compiled)?.let { return it }

    val javaScript = asJavaScript(pattern)
    if (javaScript == pattern) return null
    val compiledJavaScript = try {
      Pattern.compile(javaScript)
    } catch (e: PatternSyntaxException) {
      // it can't be checked as they read it
      return Problem.INVALID
    }
    return problem(javaScript, compiledJavaScript)
  }

  private fun problem(pattern: String, compiled: Pattern): Problem? =
    scan(pattern, compiled.matcher("").groupCount())
      ?: if (probes(pattern).any { tooSlow(compiled, it) }) Problem.TOO_SLOW else null

  /**
   * Whether [pattern] has a character class that JavaScript and Dart read differently from Java, so what follows it, or
   * what it matches, isn't what was checked. They end a class at the first `]` that isn't escaped: `[]` is no character
   * and `[^]` any, where Java takes that `]` as a character of the class. They have no classes inside classes and no
   * `&&`. And `\c` is a control character to them only before a letter, where Java takes whatever is next, even a `]`.
   */
  private fun classesDiffer(pattern: String): Boolean {
    var inClass = false
    var i = 0
    while (i < pattern.length) {
      when {
        pattern[i] == '\\' -> {
          if (pattern.getOrNull(i + 1) == 'c' && pattern.getOrNull(i + 2)?.let { it in 'a'..'z' || it in 'A'..'Z' } != true) {
            return true
          }
          i++
        }
        inClass -> when {
          pattern[i] == ']' -> inClass = false
          pattern[i] == '[' || pattern.startsWith("&&", i) -> return true
        }
        pattern[i] == '[' -> {
          if (pattern.startsWith("[]", i) || pattern.startsWith("[^]", i)) return true
          inClass = true
        }
      }
      i++
    }
    return false
  }

  /** a count, as in `{n}`, `{n,}` or `{n,m}` */
  private val count = Regex("\\{\\d+(,\\d*)?}")

  /**
   * [pattern] as JavaScript and Dart read it, where that differs in what it repeats: an escaped letter that means
   * something to Java and nothing to them (`\Q`, `\E`, `\h`, `\R`, `\A`, `\p` and so on) is that letter. So is the `x`
   * of `\x{41}`, which they read as 41 of it.
   */
  private fun asJavaScript(pattern: String): String = buildString {
    var i = 0
    while (i < pattern.length) {
      val escaped = if (pattern[i] == '\\') pattern.getOrNull(i + 1) else null
      when {
        escaped == null -> append(pattern[i])
        escaped in "AEGHNPQRXZaehpz" || (escaped == 'x' && pattern.getOrNull(i + 2) == '{') -> {
          append(escaped)
          // `{` that isn't a count is a literal to them, but Java won't compile it
          if (pattern.getOrNull(i + 2) == '{' && !count.matchesAt(pattern, i + 2)) {
            append("\\{")
            i++
          }
        }
        else -> append(pattern[i]).append(escaped)
      }
      i += if (escaped == null) 1 else 2
    }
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
   * So `(\.\w+)*` and `([a-z]+\.)+` are accepted: the `.` that must be there ends what `\w+` or `[a-z]+` matches. What
   * can't be backtracked into is accepted too: a possessive repetition (`a++`) or an atomic group (`(?>...)`).
   *
   * Escapes, `\Q...\E` and character classes are read as what they match, so `[+*]`, `\+` and `\Q{5000}\E` aren't
   * quantifiers.
   */
  fun hasNestedRepetition(pattern: String): Boolean =
    scan(pattern, try { Pattern.compile(pattern).matcher("").groupCount() } catch (e: PatternSyntaxException) { 0 }) ==
      Problem.NESTED_REPETITION

  /**
   * [variable] is whether it can match a different number of times (`?`, `*`, `+`, `{1,10}`): what it repeats can then
   * go on into what follows, as `(a{1,10})+` and `(a?a)+` show, however small its largest count
   */
  private data class Quantifier(
    val unbounded: Boolean, val optional: Boolean, val possessive: Boolean, val variable: Boolean = unbounded || optional,
    /** the most times it repeats what it follows, as far as counting goes: 1 for `?`, `*` and `+` */
    val count: Long = 1,
    /** the fewest and the most times it repeats it; null for no limit */
    val least: Long = if (optional) 0 else 1,
    val most: Long? = if (unbounded) null else 1,
  ) {
    /** whether it can repeat what it follows more than once */
    val repeats: Boolean get() = unbounded || count > 1

    companion object {
      val ONCE = Quantifier(unbounded = false, optional = false, possessive = false)
    }
  }

  /**
   * a token, or a group that has been closed, with the tokens it can start with and every token in it; [product] is the
   * most its counted repetitions multiply to, [canBeEmpty] whether it can match nothing, and [choices] how many times it
   * has to choose between ways to match the same text
   */
  private class Atom(
    val starts: Set<String>, val tokens: Set<String>, val group: Group?, val part: RegexPart, val product: Long = 1,
    val canBeEmpty: Boolean = false, val choices: Long = 0,
  )

  private class TooManyChoices : RuntimeException(null, null, false, false)

  private class CountTooLarge : RuntimeException(null, null, false, false)

  /**
   * [Problem.COMMENTS_MODE], [Problem.COUNT_TOO_LARGE], [Problem.NESTED_REPETITION] or [Problem.INVALID] (a back
   * reference to one of more than [groupCount] groups), whichever it finds first
   */
  private fun scan(pattern: String, groupCount: Int): Problem? = try {
    scanFor(pattern, groupCount)
  } catch (e: CountTooLarge) {
    Problem.COUNT_TOO_LARGE
  } catch (e: TooManyChoices) {
    Problem.NESTED_REPETITION
  }

  private fun scanFor(pattern: String, groupCount: Int): Problem? {
    val overlap = TokenOverlap(pattern)
    val groups = ArrayDeque<Group>()
    // what is inside lookarounds: nothing outside one can make it match in another way
    val matchedAlone = mutableListOf<RegexPart>()
    groups.addLast(Group(overlap, GroupKind.PLAIN))
    var i = 0

    fun token(t: String) = groups.last().atom(Atom(setOf(t), setOf(t), null, RegexPart.Token(t)))

    while (i < pattern.length) {
      when (pattern[i]) {
        '\\' -> {
          if (pattern.startsWith("\\Q", i)) {
            val close = pattern.indexOf("\\E", i + 2).let { if (it < 0) pattern.length else it }
            pattern.substring(i + 2, close).forEach { token(Pattern.quote(it.toString())) }
            i = close + 2
          } else {
            val end = endOfEscape(pattern, i)
            val escape = pattern.substring(i, end)
            // a back reference must name a group that is there, with all its digits: JavaScript and Python read `\141`
            // with no groups, or `\10` with fewer than ten, as an octal character, where Java reads a back reference
            if (escape.length == 2 && escape[1] in '1'..'9') {
              val digits = pattern.substring(i + 1).takeWhile { it.isDigit() }
              if ((digits.toBigIntegerOrNull() ?: return Problem.INVALID) > groupCount.toBigInteger()) return Problem.INVALID
            }
            if (escape !in zeroWidth) token(escape)
            i = end
          }
          continue
        }
        '[' -> {
          val end = endOfClass(pattern, i)
          token(pattern.substring(i, end + 1))
          i = end
        }
        '(' -> {
          if (commentsMode(pattern, i + 1)) return Problem.COMMENTS_MODE
          groups.addLast(Group(overlap, groupKind(pattern, i + 1)))
          i = skipGroupPrefix(pattern, i + 1)
          continue
        }
        '|' -> groups.last().alternative()
        ')' -> {
          val group = if (groups.size > 1) groups.removeLast() else Group(overlap, GroupKind.PLAIN)
          group.close()
          val part = if (group.kind == GroupKind.ATOMIC) oneWay(group.part(), group.tokens, group.canBeEmpty()) else group.part()
          if (group.kind == GroupKind.LOOKAROUND) {
            groups.last().zeroWidth()
            matchedAlone.add(part)
          } else groups.last().atom(Atom(group.starts(), group.tokens, group, part, group.product, group.canBeEmpty(), group.choices))
        }
        '*', '+' -> {
          val possessive = i + 1 < pattern.length && pattern[i + 1] == '+'
          if (!groups.last().quantified(Quantifier(true, pattern[i] == '*', possessive))) return Problem.NESTED_REPETITION
          i = skipModifier(pattern, i + 1)
          continue
        }
        '?' -> {
          val possessive = i + 1 < pattern.length && pattern[i + 1] == '+'
          groups.last().quantified(Quantifier(false, true, possessive))
          i = skipModifier(pattern, i + 1)
          continue
        }
        '{' -> {
          val end = pattern.indexOf('}', i)
          val bounds = if (end > i) pattern.substring(i + 1, end) else ""
          val large = if (end > i) repetitionIsLarge(bounds) else null
          if (large == null) {
            token("{")
          } else {
            if (largestCount(bounds) > MAX_COUNT) return Problem.COUNT_TOO_LARGE
            val possessive = end + 1 < pattern.length && pattern[end + 1] == '+'
            val parts = bounds.split(",")
            val optional = parts[0].toLongOrNull() == 0L
            val variable = parts.size == 2 && (parts[1].isEmpty() || parts[0].toLongOrNull() != parts[1].toLongOrNull())
            val quantifier = Quantifier(large, optional, possessive, large || optional || variable, largestCount(bounds),
              parts[0].toLong(), if (parts.size == 2 && parts[1].isEmpty()) null else largestCount(bounds))
            if (!groups.last().quantified(quantifier)) {
              return Problem.NESTED_REPETITION
            }
            i = skipModifier(pattern, end + 1)
            continue
          }
        }
        '^', '$' -> groups.last().zeroWidth()
        else -> token(pattern[i].toString())
      }
      i++
    }
    // what the pattern ends with hasn't been looked at yet if no quantifier follows it
    groups.last().close()

    val ambiguity = RegexAmbiguity(MAX_CHOICES, overlap::overlap)
    return if (ambiguity.isAmbiguous(matchedAlone + groups.last().part())) Problem.NESTED_REPETITION else null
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
    // `.` is taken as Python reads it, matching anything but a new line (`\r` too), as it is broadest there; and with
    // `(?s)`, a new line as well
    private val flags = Pattern.UNIX_LINES or
      (if (Regex("""\(\?[a-zA-Z]*i""").containsMatchIn(pattern)) Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE else 0) or
      (if (Regex("""\(\?[a-zA-Z]*s""").containsMatchIn(pattern)) Pattern.DOTALL else 0)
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
      if (a == b || a == ANY || b == ANY) return true
      val inA = matches(a) ?: return false
      val inB = matches(b) ?: return false
      return inA.any { it in inB }
    }
  }

  /** [part], when it can't be backtracked into */
  private fun oneWay(part: RegexPart, tokens: Set<String>, canBeEmpty: Boolean): RegexPart =
    RegexPart.OneWay(part, tokens.joinToString("|", "(?:", ")")).let { if (canBeEmpty) RegexPart.Repeat(it, 0, 1) else it }

  private enum class GroupKind { PLAIN, ATOMIC, LOOKAROUND }

  /**
   * A group while it is read. For each alternative it keeps what it starts with, and what is repeated in it that
   * nothing has ended yet ([pending]): if that can match what the group starts with, repeating the group is ambiguous.
   */
  private class Group(private val overlap: TokenOverlap, val kind: GroupKind) {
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
    /** how many times the current alternative has to choose between ways to match the same text */
    private var alternativeChoices = 0L
    /** the most of those any alternative that has ended has */
    var choices = 0L
      private set
    /** for each alternative, whether it has something it must match, so it can't match nothing */
    private val required = mutableListOf(false)
    /** for each alternative, what it is made of */
    private val parts = mutableListOf(mutableListOf<RegexPart>())

    fun part(): RegexPart = parts.map { RegexPart.Sequence(it) }.let { it.singleOrNull() ?: RegexPart.Alternatives(it) }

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
      parts.add(mutableListOf())
    }

    /** whether an alternative can match nothing */
    fun canBeEmpty(): Boolean = required.any { !it }

    fun close() = endAlternative()

    private fun endAlternative() {
      commit(Quantifier.ONCE)
      pending?.let { trailing.addAll(it) }
      pending = null
      choices = maxOf(choices, alternativeChoices)
      alternativeChoices = 0
    }

    private fun commit(quantifier: Quantifier): Boolean {
      val atom = last ?: return true
      last = null
      val group = atom.group
      parts.last().add(when {
        quantifier == Quantifier.ONCE -> atom.part
        quantifier.possessive -> oneWay(
          RegexPart.Repeat(atom.part, quantifier.least, quantifier.most), atom.tokens, quantifier.optional || atom.canBeEmpty)
        else -> RegexPart.Repeat(atom.part, quantifier.least, quantifier.most)
      })
      val repeated = quantifier.unbounded && !quantifier.possessive

      if (repeated && group != null && group.ambiguousIfRepeated()) return false
      // repeating what can match nothing: each repetition can be tried without reading anything
      if (quantifier.repeats && atom.canBeEmpty) return false

      // a few choices are quick to try, but counts inside counts multiply them, and one after another adds to them
      val choosesItself = group != null &&
        (group.alternativesOverlap() || (quantifier.repeats && group.ambiguousIfRepeated()))
      val made = maxOf(atom.choices, if (choosesItself) 1 else 0) * quantifier.count
      if (alternativeChoices + made > MAX_CHOICES) throw TooManyChoices()
      // what can't be backtracked into has made its choices once it has matched
      if (!quantifier.possessive && group?.kind != GroupKind.ATOMIC) alternativeChoices += made

      val weight = atom.product * quantifier.count
      if (weight > MAX_COUNT) throw CountTooLarge()
      product = maxOf(product, weight)
      if (!quantifier.optional && !atom.canBeEmpty) required[required.size - 1] = true

      if (firsts.last() == null) firsts[firsts.size - 1] = if (quantifier.optional) setOf(ANY) else atom.starts
      tokens.addAll(atom.tokens)

      // something that must be there and that what is pending can't match ends what is pending
      val held = pending
      if (held != null && !quantifier.optional && atom.starts.none { s -> held.any { overlap.overlap(it, s) } }) {
        pending = null
      }

      val goesOn: Set<String> = when {
        quantifier.possessive || group?.kind == GroupKind.ATOMIC -> setOf()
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
      if (kind == GroupKind.ATOMIC) return false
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
  private val zeroWidth = setOf("\\b", "\\B", "\\A", "\\z", "\\Z", "\\G")

  /** the index after the escape starting at [start]: `\p{L}`, `\x41`, `\x{1F600}`, `\u0041`, `\0101`, `\cA`, `\k<n>` */
  private fun endOfEscape(pattern: String, start: Int): Int {
    val i = start + 1
    if (i >= pattern.length) return pattern.length
    fun upTo(close: Char) = pattern.indexOf(close, i).let { if (it < 0) pattern.length else it + 1 }
    fun digits(from: Int, most: Int, hex: Boolean): Int {
      var j = from
      while (j < pattern.length && j < from + most &&
        (if (hex) pattern[j].isDigit() || pattern[j].lowercaseChar() in 'a'..'f' else pattern[j] in '0'..'7')) j++
      return j
    }
    return when (pattern[i]) {
      'p', 'P' -> if (i + 1 < pattern.length && pattern[i + 1] == '{') upTo('}') else minOf(i + 2, pattern.length)
      'x' -> if (i + 1 < pattern.length && pattern[i + 1] == '{') upTo('}') else digits(i + 1, 2, true)
      'u' -> digits(i + 1, 4, true)
      '0' -> digits(i + 1, 3, false)
      'c' -> minOf(i + 2, pattern.length)
      'k' -> if (i + 1 < pattern.length && pattern[i + 1] == '<') upTo('>') else i + 1
      'N' -> if (i + 1 < pattern.length && pattern[i + 1] == '{') upTo('}') else i + 1
      else -> i + 1
    }
  }

  /** whether the group opened just before [i] turns on comments mode, as `(?x)`, `(?ix)` or `(?x:...)` do */
  private fun commentsMode(pattern: String, i: Int): Boolean {
    if (i >= pattern.length || pattern[i] != '?') return false
    var j = i + 1
    while (j < pattern.length && (pattern[j].isLetter())) j++
    if (j >= pattern.length || (pattern[j] != ':' && pattern[j] != ')' && pattern[j] != '-')) return false
    return pattern.substring(i + 1, j).contains('x')
  }

  private fun groupKind(pattern: String, i: Int): GroupKind = when {
    pattern.startsWith("?>", i) -> GroupKind.ATOMIC
    pattern.startsWith("?=", i) || pattern.startsWith("?!", i) || pattern.startsWith("?<=", i) ||
      pattern.startsWith("?<!", i) -> GroupKind.LOOKAROUND
    else -> GroupKind.PLAIN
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
