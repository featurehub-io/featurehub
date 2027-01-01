package io.featurehub.db.services.strategies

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
 * A group repeated more than [MANY] times counts as repeated without limit. [overlap] says whether two tokens can match
 * the same character.
 */
internal class RegexAmbiguity(overlap: (String, String) -> Boolean) {
  companion object {
    private const val MANY = 10L
    /** how many copies stand for a token that is repeated a large, fixed number of times */
    private const val COPIES = 20L
    /** how much work to do before giving up, and taking the pattern as unsafe */
    private const val WORK = 300_000
  }

  private class TooMuchWork : RuntimeException(null, null, false, false)

  private var work = 0
  private val overlaps = HashMap<Pair<String, String>, Boolean>()
  private val overlap = { a: String, b: String -> overlaps.getOrPut(Pair(a, b)) { overlap(a, b) } }

  private fun spend(amount: Int = 1) {
    work += amount
    if (work > WORK) throw TooMuchWork()
  }

  fun isAmbiguous(part: RegexPart): Boolean = try {
    search(part, 1)
  } catch (e: TooMuchWork) {
    true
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
      if (most == least && repeat.part is RegexPart.Token) return copies(repeat.part, minOf(least, COPIES))
      if (most == null || most > MANY) {
        val required = if (repeat.part is RegexPart.Token) minOf(least, COPIES) else minOf(least, 1)
        return if (required == 0L) optional(forever(build(repeat.part)))
          else then(copies(repeat.part, required - 1), forever(build(repeat.part)))
      }
      // the optional ones are inside each other, as the third is only tried after the second
      var rest = nothing
      for (i in least until most) rest = optional(then(build(repeat.part), rest))
      return then(copies(repeat.part, least), rest)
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
