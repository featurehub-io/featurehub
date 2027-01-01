package io.featurehub.db.services.strategies

import java.util.TreeMap

/** A part of a regular expression, as [RegexSafety] reads it, for [RegexAmbiguity]. */
internal sealed class RegexPart {
  /** one character, or what is taken as one */
  class Token(val text: String) : RegexPart()

  class Sequence(val parts: List<RegexPart>) : RegexPart()

  class Alternatives(val parts: List<RegexPart>) : RegexPart()

  /** [part], matched in only one way, as it can't be backtracked into, by what [text] can match */
  class OneWay(val part: RegexPart, val text: String) : RegexPart()

  /** [most] is null when there is no limit */
  class Repeat(val part: RegexPart, val least: Long, val most: Long?) : RegexPart()
}

/**
 * Looks for a repeated group that can match the same text in more than one way and be back where it started, such as
 * `(?:(?:ab|ab)c)+` or `(?:a?a?c)+`: each repetition then doubles the time a backtracking engine takes to find that what
 * follows doesn't match, whatever ends each repetition.
 *
 * Each such group is made into an automaton whose states are its tokens. Two different ways through it are then followed
 * side by side for as long as both can read the same text. If they can part and come together again, one text can be
 * matched in two ways. Unlike comparing what alternatives start with, this tells `(?:(?:GET|GROUP),)+`, which is safe,
 * from `(?:(?:ab|ab),)+`.
 *
 * A group repeated more than [MANY] times counts as repeated without limit. The rest of the pattern, with smaller counts
 * written out, is followed from start to end, to count how many times in a row it can part and come together: each time
 * doubles the ways to match as well, so `(?:a?a?c){10}(?:a?a?c){10}` has 2 to the power of 20 of them.
 *
 * [overlap] says whether two tokens can match the same character, and [maxChoices] is how many times in a row a pattern
 * may have two ways to match the same text.
 */
internal class RegexAmbiguity(private val maxChoices: Long, overlap: (String, String) -> Boolean) {
  companion object {
    private const val MANY = 10L
    /**
     * How many copies can stand for a token that is repeated a fixed number of times. All of them are used if that isn't
     * too much work, as items of 24 and of 32 characters can't be mixed up, which cutting both to 20 would hide.
     */
    private val COPIES = listOf(RegexSafety.MAX_COUNT.toLong(), 20L)
    /** what no token can match: the start and the end of the pattern */
    private const val EDGE = ""
    /** how much work to do before giving up, and taking the pattern as unsafe */
    private const val WORK = 300_000
  }

  private class TooMuchWork : RuntimeException(null, null, false, false)

  private var work = 0
  private var copies = 0L
  private val overlaps = HashMap<Pair<String, String>, Boolean>()
  private val overlap = { a: String, b: String -> overlaps.getOrPut(Pair(a, b)) { overlap(a, b) } }

  private fun spend(amount: Int = 1) {
    work += amount
    if (work > WORK) throw TooMuchWork()
  }

  /** whether any of [parts], which are matched separately, is ambiguous */
  fun isAmbiguous(parts: List<RegexPart>): Boolean {
    for (most in COPIES) {
      work = 0
      copies = most
      try {
        return parts.any { search(it, 1) || Automaton().choices(it) > maxChoices }
      } catch (e: TooMuchWork) {
        // try again with fewer copies
      }
    }
    return true
  }

  /** finds the outermost groups that are repeated many times; [times] is how often what [part] is in is repeated */
  private fun search(part: RegexPart, times: Long): Boolean = when (part) {
    is RegexPart.Token -> false
    is RegexPart.OneWay -> search(part.part, 1)
    is RegexPart.Sequence -> part.parts.any { search(it, times) }
    is RegexPart.Alternatives -> part.parts.any { search(it, times) }
    is RegexPart.Repeat -> when {
      part.part is RegexPart.Token -> false
      part.most == null || part.most * times > MANY -> Automaton().repeatedIsAmbiguous(part.part)
      else -> search(part.part, part.most * times)
    }
  }

  /**
   * part of an automaton: the states it can start and end in, and how many ways it can match nothing. Numbers of ways
   * only matter as none, one or more, so they stop at 2.
   */
  private class Piece(val first: Map<Int, Int>, val last: Map<Int, Int>, val empty: Int)

  private inner class Automaton {
    private val tokens = mutableListOf<String>()
    /** for each state, those that can come next, and in how many ways */
    private val next = mutableListOf<MutableMap<Int, Int>>()

    private val nothing = Piece(mapOf(), mapOf(), 1)

    /**
     * The most times in a row that two ways through [part] can read the same text and come together. Going back to
     * repeat a group isn't followed, as [repeatedIsAmbiguous] looks at those, so each step goes forward, or stays at a
     * token that is repeated. The pairs of states are taken in order, so that each is finished before it is used.
     */
    fun choices(part: RegexPart): Int {
      val edge = RegexPart.Token(EDGE)
      build(RegexPart.Sequence(listOf(edge, part, edge)))

      // the most choices made on the way to each state, and to each pair: pairs[b][a] is for a and b, where a < b
      val best = IntArray(tokens.size) { -1 }
      best[0] = 0
      val pairs = HashMap<Int, TreeMap<Int, Int>>()
      fun reach(a: Int, b: Int, choices: Int) {
        if (a == b) best[a] = maxOf(best[a], choices + 1)
        else if (overlap(tokens[a], tokens[b])) pairs.getOrPut(maxOf(a, b)) { TreeMap() }.merge(minOf(a, b), choices, ::maxOf)
      }
      // alternatives are followed by the same states, which needn't be gone through again for each
      val done = HashMap<Map<Int, Int>, Int>()

      for (state in tokens.indices) {
        val waiting = pairs[state]
        while (!waiting.isNullOrEmpty()) {
          val (other, choices) = waiting.pollFirstEntry()
          for (a in next[other].keys) {
            for (b in next[state].keys) {
              spend()
              if (a >= other && b >= state && (a != other || b != state)) reach(a, b, choices)
            }
          }
        }

        if (best[state] < 0 || (done[next[state]] ?: -1) >= best[state]) continue
        done[next[state]] = best[state]
        val after = next[state].entries.filter { it.key >= state }
        after.forEachIndexed { i, (a, ways) ->
          if (a != state) best[a] = maxOf(best[a], best[state] + ways - 1)
          for (j in i + 1 until after.size) {
            spend()
            reach(a, after[j].key, best[state])
          }
        }
      }
      return best.last()
    }

    fun repeatedIsAmbiguous(part: RegexPart): Boolean {
      forever(build(part))
      // the same two states one after the other in two ways, with a choice between ways to match nothing
      if (next.any { it.values.any { ways -> ways > 1 } }) return true

      // pairs of different states that two ways of matching the same text can be in
      val seen = HashSet<Pair<Int, Int>>()
      val waiting = ArrayDeque<Pair<Int, Int>>()
      // every state can be reached from every other, so any can be where the two ways part, or come together
      next.forEach { follow(it.keys.toList(), it.keys.toList(), seen, waiting, parted = false) }
      while (waiting.isNotEmpty()) {
        val (a, b) = waiting.removeFirst()
        if (follow(next[a].keys.toList(), next[b].keys.toList(), seen, waiting, parted = true)) return true
      }
      return false
    }

    /** adds the pairs of states that can be next; true if two ways that had [parted] can be in the same state again */
    private fun follow(
      afterA: List<Int>, afterB: List<Int>, seen: MutableSet<Pair<Int, Int>>, waiting: ArrayDeque<Pair<Int, Int>>,
      parted: Boolean
    ): Boolean {
      for (a in afterA) {
        for (b in afterB) {
          spend()
          if (a == b) {
            if (parted) return true
          } else if (overlap(tokens[a], tokens[b])) {
            val pair = Pair(minOf(a, b), maxOf(a, b))
            if (seen.add(pair)) waiting.addLast(pair)
          }
        }
      }
      return false
    }

    private fun build(part: RegexPart): Piece = when (part) {
      is RegexPart.Token -> state(part.text)
      is RegexPart.OneWay -> state(part.text)
      is RegexPart.Sequence -> part.parts.fold(nothing) { before, it -> then(before, build(it)) }
      is RegexPart.Alternatives -> {
        val pieces = part.parts.map { build(it) }
        Piece(union(pieces.map { it.first }), union(pieces.map { it.last }), ways(pieces.sumOf { it.empty }))
      }
      is RegexPart.Repeat -> repeat(part)
    }

    private fun state(token: String): Piece {
      spend()
      tokens.add(token)
      next.add(mutableMapOf())
      val state = mapOf(tokens.size - 1 to 1)
      return Piece(state, state, 0)
    }

    private fun repeat(repeat: RegexPart.Repeat): Piece {
      val (least, most) = repeat.least to repeat.most
      if (most == 0L) return nothing
      if (most == least && repeat.part is RegexPart.Token) return copies(repeat.part, minOf(least, copies))
      if (most == null || most > MANY) {
        val required = if (repeat.part is RegexPart.Token) minOf(least, copies) else minOf(least, 1)
        return if (required == 0L) optional(forever(build(repeat.part)))
          else then(copies(repeat.part, required - 1), forever(build(repeat.part)))
      }
      // what comes first is made first, as [choices] goes forward from state to state
      val required = copies(repeat.part, least)
      // the optional ones are inside each other, as the third is only tried after the second
      val rest = (least until most).map { build(repeat.part) }.foldRight(nothing) { it, after -> optional(then(it, after)) }
      return then(required, rest)
    }

    private fun copies(part: RegexPart, count: Long): Piece =
      (0 until count).fold(nothing) { before, _ -> then(before, build(part)) }

    private fun optional(piece: Piece) = Piece(piece.first, piece.last, ways(piece.empty + 1))

    private fun forever(piece: Piece): Piece {
      link(piece, piece)
      return piece
    }

    private fun then(a: Piece, b: Piece): Piece {
      link(a, b)
      return Piece(
        if (a.empty == 0) a.first else union(listOf(a.first, times(b.first, a.empty))),
        if (b.empty == 0) b.last else union(listOf(b.last, times(a.last, b.empty))),
        ways(a.empty * b.empty)
      )
    }

    private fun link(a: Piece, b: Piece) {
      a.last.forEach { (from, waysOut) ->
        b.first.forEach { (to, waysIn) ->
          spend()
          next[from].merge(to, ways(waysOut * waysIn)) { x, y -> ways(x + y) }
        }
      }
    }

    private fun times(states: Map<Int, Int>, by: Int) = states.mapValues { ways(it.value * by) }

    private fun union(states: List<Map<Int, Int>>): Map<Int, Int> {
      val all = HashMap<Int, Int>()
      states.forEach { some ->
        spend(some.size)
        some.forEach { (state, ways) -> all.merge(state, ways) { x, y -> ways(x + y) } }
      }
      return all
    }

    private fun ways(count: Int) = minOf(count, 2)
  }
}
