package org.scholarchain.rag.runtime

import org.scholarchain.rag.safety.UntrustedText

/** Where a gap note's numbers come from (`rag-gap-notes/1`, Phase 9 repair 07; human decision
  * 2026-11-15 "Cite evidence IDs in notes", review round 1 finding 11, P9-F10).
  */
enum GapSource {

  /** A graph fact; rendered as its evidence ID when the fact is in the bundle. */
  case Fact(fact: EvidenceFact)

  /** A field of the query plan, e.g. `constraints.yearFrom/yearTo`. */
  case Plan(item: String)

  /** A configuration value or runtime bound, e.g. `graph.windows`, `limits.maxCoauthors`. */
  case Config(item: String)

  /** A graph template the runtime ran (recorded in the audit's `graphCalls`). */
  case Graph(template: String)

  /** A loader table the runtime read under the active run. */
  case Store(table: String)

  /** A counter of the evidence bundle's `provenance.counters`. */
  case Bundle(counter: String)

  /** A workflow stage whose failure the note states (the audit's `graphCalls`, `storeFaults`). */
  case Stage(name: String)
}

/** One note of the answer's "Missing or limited evidence" (also given to the synthesis model) and
  * the sources of the numbers it states. Every note that states a number (a window, a count, a
  * bound) lists its sources; rendering appends them as ` [source: ...]`, evidence IDs first, so a
  * reader can check each number (`render`; a note with no digit is stated as it is). A note's text
  * names researchers only by the safe-text rule (`NAME (ID)` or the ID, P9-F28).
  */
final case class GapNote(text: String, sources: Vector[GapSource] = Vector.empty) {
  def withSource(s: GapSource*): GapNote = copy(sources = sources ++ s)
}

object GapNote {

  val RuleVersion: String = "rag-gap-notes/1"

  /** Longest rendered note (the `rag-synthesis-input-v4` bound of one gap, unchanged from v3). */
  val MaxChars: Int = 300

  /** Most evidence IDs a note lists (the rest are counted). */
  val MaxCitedIds: Int = 2

  /** Text a rendered note keeps at least (the sources take the rest). */
  val MinTextChars: Int = 80

  /** Text a rendered note keeps before non-evidence sources are left out. */
  val KeepTextChars: Int = 180

  /** The note as stated: its text (cut so that the sources always fit), then its sources. `idOf`
    * gives the evidence ID of a fact of the bundle (None when the fact is not in the bundle).
    */
  def render(n: GapNote, idOf: EvidenceFact => Option[String], bundleId: Option[String]): String =
    // a note that states no number keeps its text (its sources would cite nothing it states)
    if (n.sources.isEmpty || !statesNumber(n.text)) UntrustedText.clean(n.text, MaxChars)
    else cited(n, idOf, bundleId)

  private val Identifier = "[A-Za-z][A-Za-z0-9-]*:[^\\s,;)\\]]+|run-[0-9a-f]{32}|ev-[a-z0-9-]+".r

  /** The text states a number: a digit outside identifiers (researcher, edge, run, evidence IDs).
    */
  def statesNumber(text: String): Boolean =
    Identifier.replaceAllIn(Option(text).getOrElse(""), " ").exists(_.isDigit)

  private def cited(
      n: GapNote,
      idOf: EvidenceFact => Option[String],
      bundleId: Option[String]
  ): String = {
    val facts = n.sources.collect { case GapSource.Fact(f) => f }
    val ids = facts.flatMap(idOf).distinct
    val notInBundle = facts.exists(f => idOf(f).isEmpty)
    val evidence =
      (if (ids.isEmpty) Vector.empty
       else
         Vector(
           ids.take(MaxCitedIds).mkString(", ") +
             (if (ids.size > MaxCitedIds) s" and ${ids.size - MaxCitedIds} more evidence IDs"
              else "")
         )) ++ (if (notInBundle) Vector("a fact not in the evidence bundle") else Vector.empty)
    val other = n.sources.collect {
      case GapSource.Plan(i)   => s"plan $i"
      case GapSource.Config(i) => s"config $i"
      case GapSource.Graph(t)  => s"graph template $t"
      case GapSource.Store(t)  => s"table $t"
      case GapSource.Bundle(c) =>
        s"bundle ${bundleId.getOrElse("(not built)")} counter $c"
      case GapSource.Stage(s) => s"stage $s (audit graphCalls and storeFaults)"
    }
    // the text keeps up to KeepTextChars; the last non-evidence sources give way, then the text
    def cite(ps: Vector[String]) = if (ps.isEmpty) "" else ps.mkString(" [source: ", "; ", "]")
    val text = UntrustedText.clean(n.text, MaxChars)
    val keep = math.min(text.length, KeepTextChars)
    val all = (evidence ++ other).distinct
    val parts = Iterator
      .iterate(all)(_.dropRight(1))
      .find(ps => cite(ps).length <= MaxChars - keep || ps.size <= evidence.size)
      .get
    val c = cite(parts)
    UntrustedText.clean(n.text, math.max(MinTextChars, MaxChars - c.length)) + c
  }
}
