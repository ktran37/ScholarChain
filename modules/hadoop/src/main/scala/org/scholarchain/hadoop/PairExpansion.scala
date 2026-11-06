package org.scholarchain.hadoop

import org.scholarchain.core.PairOrder

/** Unordered pair expansion of a publication team.
  *
  * For `n` distinct ids it yields exactly `n * (n - 1) / 2` pairs, each in the core canonical order
  * (`PairOrder.canonical`: smaller id first, UTF-16 order), sorted ascending by (first, second), so
  * output order is deterministic. Duplicate ids in the input are removed first and reported in
  * `Expansion.duplicatesRemoved` (a person listed twice on a work is one team member, never a self
  * pair); `TeamLogic` adds that number to the `DUPLICATE` counter.
  *
  * Memory: `expand` materialises all pairs of one team. The bound is `maxTeamSize`, which
  * `RunConfig.problems` limits to `RunConfig.MaxTeamSizeCeiling`; pairs are not streamed.
  *
  * Bound policy (`maxTeamSize`, see `RunConfig`): a team with more than `maxTeamSize` distinct
  * members is NOT expanded and NOT silently dropped. `expand` returns an `Overflow` carrying the
  * team size and the number of pairs that would have been emitted; the caller counts
  * `OVERSIZED_TEAM` and writes an explicit overflow record. Capped (partial) pairs are NOT emitted:
  * a partial set of pairs would give a wrong, biased coauthor count with no marker on the pair, so
  * the whole team is routed to the overflow output for a later, explicit decision.
  */
object PairExpansion {

  /** `n * (n - 1) / 2`, computed in `Long` so a very large `n` cannot overflow `Int`. */
  def pairCount(n: Long): Long = if (n < 2) 0L else n * (n - 1) / 2

  final case class Overflow(teamSize: Int, wouldEmitPairs: Long, maxTeamSize: Int)

  final case class Expansion(
      pairs: Vector[(String, String)],
      overflow: Option[Overflow],
      distinctMembers: Int,
      duplicatesRemoved: Int
  )

  def expand(ids: Seq[String], maxTeamSize: Int): Expansion = {
    val distinct = ids.distinct.sorted
    val n = distinct.size
    val dups = ids.size - n
    if (n > maxTeamSize)
      Expansion(Vector.empty, Some(Overflow(n, pairCount(n), maxTeamSize)), n, dups)
    else {
      val out = Vector.newBuilder[(String, String)]
      var i = 0
      while (i < n) {
        var j = i + 1
        while (j < n) {
          // distinct ids: canonical never fails; the fold keeps the code total without a throw
          PairOrder.canonical(distinct(i), distinct(j)).foreach(out += _)
          j += 1
        }
        i += 1
      }
      Expansion(out.result(), None, n, dups)
    }
  }
}
