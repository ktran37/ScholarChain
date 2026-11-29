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
  * Two entry points share one loop, so they give the same pairs in the same order:
  *   - `expand` (normal teams, at most `maxTeamSize` distinct members) materialises the pairs of
  *     one team in a `Vector`. Its memory bound is `maxTeamSize`, which `RunConfig.problems` limits
  *     to `RunConfig.MaxTeamSizeCeiling`.
  *   - `foreachPair` (any size; used for teams above `maxTeamSize`, P04-LATE-01) streams the pairs
  *     to a callback one at a time and returns only their number. It holds the sorted distinct
  *     member list (`n` ids) and nothing per pair, so memory is bounded by the member list, not by
  *     the `n * (n - 1) / 2` pair count.
  *
  * Bound policy (`maxTeamSize`, see `RunConfig`): for a team with more than `maxTeamSize` distinct
  * members `expand` returns NO pairs and an `Overflow` carrying the team size and the number of
  * pairs of the team; it never returns a partial set (a partial set would give a wrong, biased
  * coauthor count with no marker on the pair). The caller (`TeamLogic`) counts `OVERSIZED_TEAM`,
  * writes an explicit `team-overflow` record and streams the team's full pair set through
  * `foreachPair` into the separate `large-team-pairs` stream, so `pair-candidates` keeps exactly
  * the pairs of teams within the bound.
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
    val distinct = ids.distinct.sorted.toVector
    val n = distinct.size
    val dups = ids.size - n
    if (n > maxTeamSize)
      Expansion(Vector.empty, Some(Overflow(n, pairCount(n), maxTeamSize)), n, dups)
    else {
      val out = Vector.newBuilder[(String, String)]
      foreachSorted(distinct)((a, b) => out += ((a, b)))
      Expansion(out.result(), None, n, dups)
    }
  }

  /** Streams every canonical pair of the distinct ids in `ids` to `f`, in the same order as
    * `expand`, without building a pair collection. Duplicates are removed first (no self pair).
    * Returns the number of pairs passed to `f` (`pairCount` of the distinct members).
    */
  def foreachPair(ids: Seq[String])(f: (String, String) => Unit): Long =
    foreachSorted(ids.distinct.sorted.toVector)(f)

  /** The one pair loop: `distinct` is sorted and duplicate-free. */
  private def foreachSorted(distinct: Vector[String])(f: (String, String) => Unit): Long = {
    val n = distinct.size
    var emitted = 0L
    var i = 0
    while (i < n) {
      var j = i + 1
      while (j < n) {
        // distinct ids: canonical never fails; the fold keeps the code total without a throw
        PairOrder.canonical(distinct(i), distinct(j)).foreach { (a, b) =>
          f(a, b)
          emitted += 1
        }
        j += 1
      }
      i += 1
    }
    emitted
  }
}
