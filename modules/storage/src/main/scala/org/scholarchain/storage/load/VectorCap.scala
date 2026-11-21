package org.scholarchain.storage.load

import scala.collection.mutable

import org.scholarchain.core.Hashing

/** The opt-in total vector cap of a run (P15-WO-15, `storage-loader/12`; `LoadSettings.vectorCap`).
  *
  * Rule `vector-cap-v1`, applied to the prepared lines of the vector entry (`VectorLoad.prepare`)
  * BEFORE the batch plan:
  *   - order: manifest order, the order the batch plan also uses (part files sorted by name, lines
  *     in file order; `RunFiles`);
  *   - a vector candidate is a distinct summary line (by exact line text) that is not rejected as
  *     plainly invalid input: a line prepared `Ready`, or rejected for a reason that is not invalid
  *     input (a renderer fault, which the next load retries). An identical repeat of an earlier
  *     line is not a candidate of its own; it is kept or withheld with that line (a `Folded` repeat
  *     of a ready line follows it);
  *   - the subset is the first n candidates; every later candidate, with its repeats, is withheld;
  *   - a line rejected as invalid input is never a vector and is kept, so it is reported as
  *     rejected as without a cap.
  *
  * The subset depends only on the run's lines and the renderer's input-invalid verdicts: never on
  * the batch size, the per-pass budget, timing, retries or which pass runs, so every pass and every
  * resume of a run loads the same subset. A renderer fault that clears on a later pass does not
  * move it either (such a line is a candidate whether it renders or not).
  */
object VectorCap {

  /** Version of the selection rule, recorded in `VectorCapCounters.rule` and the binding. */
  val RuleVersion: String = "vector-cap-v1"

  /** `RejectedRecord.reason` of a withheld line (not a `RejectReason`: nothing was rejected). */
  val WithheldReason: String = "WITHHELD_BY_CAP"

  /** One withheld summary line: its outcome as prepared, the vector key it would have had (when
    * known), and whether it repeats an earlier withheld line.
    */
  final case class Withheld(line: JsonLine, key: Option[String], repeat: Boolean)

  /** The cap applied to the prepared lines.
    *
    * @param kept
    *   the lines the vector entry loads (the selected candidates with their repeats, and every
    *   input-invalid rejection), in manifest order; the batch plan is made of these
    * @param withheld
    *   every other line, in manifest order
    * @param candidates
    *   vector candidates of the entry
    * @param selected
    *   min(cap, candidates)
    */
  final case class Selection(
      cap: Int,
      kept: Vector[(JsonLine, LineOutcome)],
      withheld: Vector[Withheld],
      candidates: Long,
      selected: Long
  ) {

    /** Candidates withheld (`candidates - selected`). */
    def vectorsWithheld: Long = candidates - selected

    /** Lines withheld (the withheld candidates and their repeats). */
    def linesWithheld: Long = withheld.size.toLong
  }

  private def keyOf(o: LineOutcome): Option[String] = o match {
    case LineOutcome.Ready(u)    => Some(u.vectorKey)
    case LineOutcome.Rejected(r) => r.key
    case LineOutcome.Folded(_)   => None
  }

  /** Applies cap `cap` (at least 1) to `prepared` (see the object comment). */
  def select(prepared: Vector[(JsonLine, LineOutcome)], cap: Int): Selection = {
    require(cap >= 1, "a vector cap is at least 1")
    // the decision for each candidate text: kept (true) or withheld (false), with its vector key
    val decided = mutable.HashMap.empty[String, (Boolean, Option[String])]
    val kept = Vector.newBuilder[(JsonLine, LineOutcome)]
    val withheld = Vector.newBuilder[Withheld]
    var candidates, selected = 0L
    prepared.foreach { case p @ (line, outcome) =>
      outcome match {
        case LineOutcome.Rejected(r) if r.reason.inputInvalid => kept += p
        case _                                                =>
          decided.get(line.text) match {
            case Some((true, _))  => kept += p
            case Some((false, k)) => withheld += Withheld(line, keyOf(outcome).orElse(k), true)
            case None             =>
              candidates += 1
              val take = selected < cap
              decided.update(line.text, (take, keyOf(outcome)))
              if (take) { selected += 1; kept += p }
              else withheld += Withheld(line, keyOf(outcome), false)
          }
      }
    }
    Selection(cap, kept.result(), withheld.result(), candidates, selected)
  }

  /** The RunLedger `vector-cap` binding hash of cap `n` (rule version and cap). */
  def bindingHash(n: Int): String = Hashing.textHash(s"$RuleVersion\n$n")

  /** The readable binding: what the `vector-cap` step's detail and the refusals name. */
  def describe(n: Int): String =
    s"vector cap $n ($RuleVersion: the first $n vector candidates in manifest order)"
}
