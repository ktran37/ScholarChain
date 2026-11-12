package org.scholarchain.core

import ViolationCode.*

/** Kind of a fact-only semantic summary (README Phase 6 job 10). Wire value: the case name. */
enum SummaryKind {
  case RESEARCHER_PROFILE, COMMUNITY, COLLABORATION_PATH, PAPER_OR_TOPIC

  /** True if `id` may be a subject of a summary of this kind. */
  def isValidSubject(id: String): Boolean = this match {
    case RESEARCHER_PROFILE => IdFormat.isResearcherId(id)
    case COMMUNITY          => IdFormat.isCommunityId(id)
    case COLLABORATION_PATH => IdFormat.isPathEvidenceId(id)
    case PAPER_OR_TOPIC     => IdFormat.isWorkId(id) || IdFormat.isTopicId(id)
  }

  /** True for kinds whose subjects are window-scoped graph results, so `window` is required. */
  def needsWindow: Boolean = this != PAPER_OR_TOPIC

  /** True for kinds with exactly one subject. */
  def singleSubject: Boolean = this != PAPER_OR_TOPIC
}

object SummaryKind {
  given rw: ScholarPickler.ReadWriter[SummaryKind] =
    ScholarPickler.enumRW("SummaryKind", values.toSeq)(_.toString)
}

/** Type of a stated fact value. The value is always carried as a string; the type says how it must
  * parse. Wire value: the case name.
  *
  *   - `TEXT`: non-blank text copied from a source field (for example a display name or title);
  *   - `INTEGER`: a base-10 integer that fits a `Long`, no leading `+` or zeros;
  *   - `DECIMAL`: a finite decimal number;
  *   - `YEAR`: a four-digit year within `TimeWindow.MinYear..MaxYear`;
  *   - `WINDOW`: a window label `YYYY-YYYY` (`TimeWindow.label`), start not after end;
  *   - `IDENTIFIER`: a stable ID that also appears in `subjectIds` or `sourceEvidenceIds`.
  */
enum FactValueType {
  case TEXT, INTEGER, DECIMAL, YEAR, WINDOW, IDENTIFIER
}

object FactValueType {
  given rw: ScholarPickler.ReadWriter[FactValueType] =
    ScholarPickler.enumRW("FactValueType", values.toSeq)(_.toString)
}

/** One value a summary states.
  *
  * @param key
  *   fact name, `[a-z][A-Za-z0-9_.]{0,63}`; distinct and strictly ascending within a summary
  * @param origin
  *   the contract field the value was copied or computed from, for example
  *   `ResearcherMetrics.distinctCoauthorCount` or `WorkRecord.title`; never a model output
  */
final case class SummaryFact(key: String, valueType: FactValueType, value: String, origin: String)

object SummaryFact {
  given rw: ScholarPickler.ReadWriter[SummaryFact] = ScholarPickler.macroRW
}

/** The source of one fact-only semantic summary (`semantic-summary-v1`): the structured facts, the
  * deterministic template that rendered them, and the rendered text. Phase 8 can re-render the text
  * from `facts` and the template, and embeds it. There is deliberately no model, prompt, or LLM
  * field (an unknown key is rejected on read).
  *
  * Invariants:
  *   - `summaryId` equals `StableIds.semanticSummaryId(kind, templateId, templateVersion,
  *     policyVersion, window, subjectIds)`;
  *   - `subjectIds` strictly ascending, each a valid subject of `kind`
  *     (`SummaryKind.isValidSubject`); exactly one for every kind except `PAPER_OR_TOPIC`; `window`
  *     required except for `PAPER_OR_TOPIC`;
  *   - `facts` at least one, keys strictly ascending; every value parses as its `valueType`; every
  *     non-`IDENTIFIER` value appears verbatim in `renderedText` as a whole token, with no letter
  *     or digit directly before or after it (every carried value is stated; that the text states
  *     nothing beyond the facts cannot be checked here and rests on the template); every
  *     `IDENTIFIER` value is one of `subjectIds` or `sourceEvidenceIds`;
  *   - `sourceEvidenceIds` at least one, strictly ascending, each a known stable ID
  *     (`SemanticSummary.isSourceId`);
  *   - `renderedText` non-blank, at most `MaxRenderedTextLength` characters, and
  *     `provenance.textHash == Hashing.textHash(renderedText)`.
  *
  * @param templateId
  *   template name, `[a-z][a-z0-9-]{0,63}`
  * @param templateVersion
  *   template version, at least 1; a wording change is a new version
  */
final case class SemanticSummary(
    summaryId: String,
    kind: SummaryKind,
    templateId: String,
    templateVersion: Int,
    policyVersion: String,
    window: Option[TimeWindow] = None,
    subjectIds: Vector[String],
    facts: Vector[SummaryFact],
    sourceEvidenceIds: Vector[String],
    renderedText: String,
    provenance: Provenance
)

object SemanticSummary {
  given rw: ScholarPickler.ReadWriter[SemanticSummary] = ScholarPickler.macroRW

  /** Longest accepted rendered text. */
  val MaxRenderedTextLength: Int = 8192

  private val TemplateIdRe = "^[a-z][a-z0-9-]{0,63}$".r
  private val FactKeyRe = "^[a-z][A-Za-z0-9_.]{0,63}$".r
  private val IntegerRe = "^-?(?:0|[1-9][0-9]{0,18})$".r
  private val DecimalRe = "^-?(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?$".r
  private val YearRe = "^[0-9]{4}$".r
  private val WindowRe = "^([0-9]{4})-([0-9]{4})$".r

  /** True for an ID a summary may cite as its source: a node ID of any type, a coauthor or graph
    * edge ID, an evidence ID, or a component, community, or path evidence ID.
    */
  def isSourceId(id: String): Boolean =
    id != null && (IdFormat.isAnyNodeId(id) || IdFormat.isCoauthorEdgeId(id) ||
      IdFormat.isGraphEdgeId(id) || IdFormat.isEvidenceId(id) || IdFormat.isComponentId(id) ||
      IdFormat.isCommunityId(id) || IdFormat.isPathEvidenceId(id))

  private def v(code: ViolationCode, path: String, message: String) =
    Vector(Violation(code, path, message))

  private def valueOk(f: SummaryFact, known: Set[String]): Boolean = f.valueType match {
    case FactValueType.TEXT    => f.value.trim.nonEmpty
    case FactValueType.INTEGER => IntegerRe.matches(f.value) && f.value.toLongOption.isDefined
    case FactValueType.DECIMAL =>
      DecimalRe.matches(f.value) && f.value.toDoubleOption.exists(d => !d.isNaN && !d.isInfinite)
    case FactValueType.YEAR =>
      YearRe.matches(f.value) && TimeWindow.yearRange("$", f.value.toInt).isEmpty
    case FactValueType.WINDOW =>
      f.value match {
        case WindowRe(s, e) => TimeWindow.check("$", s.toInt, e.toInt).isEmpty
        case _              => false
      }
    case FactValueType.IDENTIFIER => known.contains(f.value)
  }

  /** True if `value` occurs in `text` as a whole token: no letter or digit directly before or after
    * it (so `7` is not found inside `0097`, nor `20` inside `2020`).
    */
  private[core] def statedIn(text: String, value: String): Boolean = {
    def boundary(i: Int): Boolean = i < 0 || i >= text.length || !text.charAt(i).isLetterOrDigit
    Iterator
      .iterate(text.indexOf(value))(i => if (i < 0) i else text.indexOf(value, i + 1))
      .takeWhile(_ >= 0)
      .exists(i => boundary(i - 1) && boundary(i + value.length))
  }

  private def factViolations(s: SemanticSummary): Vector[Violation] = {
    val known = (Option(s.subjectIds).getOrElse(Vector.empty) ++
      Option(s.sourceEvidenceIds).getOrElse(Vector.empty)).toSet
    val each = s.facts.zipWithIndex.flatMap { (f, i) =>
      val at = s"facts[$i]"
      if (f == null) v(MISSING_FIELD, at, "is required")
      else if (f.valueType == null || f.value == null || f.key == null || f.origin == null)
        Vector.empty // reported as MISSING_FIELD by Contracts (null scan)
      else
        (if (FactKeyRe.matches(f.key)) Vector.empty
         else v(INVALID_VALUE, s"$at.key", "must match [a-z][A-Za-z0-9_.]{0,63}")) ++
          Check.nonBlank(s"$at.origin", f.origin) ++
          (if (valueOk(f, known)) Vector.empty
           else
             v(
               INVALID_VALUE,
               s"$at.value",
               if (f.valueType == FactValueType.IDENTIFIER)
                 "an IDENTIFIER fact must be one of subjectIds or sourceEvidenceIds"
               else s"does not parse as ${f.valueType}"
             )) ++
          (if (
             f.valueType != FactValueType.IDENTIFIER && s.renderedText != null &&
             f.value.nonEmpty && !statedIn(s.renderedText, f.value)
           )
             v(
               INCONSISTENT_RECORD,
               s"$at.value",
               "does not appear in renderedText as a whole token: every stated value must be rendered"
             )
           else Vector.empty)
    }
    val keys = s.facts.filter(f => f != null && f.key != null).map(_.key)
    (if (s.facts.isEmpty) v(INVALID_VALUE, "facts", "must list at least one fact")
     else Vector.empty) ++ each ++ Check.strictlyAscending("facts", keys)
  }

  given validator: Validator[SemanticSummary] = s => {
    val kindOk = s.kind != null
    val idCheck =
      if (!IdFormat.isSemanticSummaryId(s.summaryId))
        v(MALFORMED_ID, "summaryId", "is not a valid semantic summary ID")
      else if (
        kindOk && StableIds
          .semanticSummaryId(
            s.kind,
            s.templateId,
            s.templateVersion,
            s.policyVersion,
            s.window,
            s.subjectIds
          )
          .exists(_ != s.summaryId)
      )
        v(
          MALFORMED_ID,
          "summaryId",
          "does not equal the hash of kind, template, policyVersion, window, and subjectIds"
        )
      else Vector.empty
    val subjects =
      (if (s.subjectIds.isEmpty) v(INVALID_VALUE, "subjectIds", "must list at least one subject")
       else Vector.empty) ++
        Check.strictlyAscending("subjectIds", s.subjectIds) ++
        (if (!kindOk) v(MISSING_FIELD, "kind", "is required")
         else
           Check.ids("subjectIds", s.subjectIds, s.kind.isValidSubject, s"${s.kind} subject ID") ++
             (if (s.kind.singleSubject && s.subjectIds.size > 1)
                v(INCONSISTENT_RECORD, "subjectIds", s"${s.kind} has exactly one subject")
              else Vector.empty) ++
             (if (s.kind.needsWindow && s.window.isEmpty)
                v(MISSING_FIELD, "window", s"is required for ${s.kind}")
              else Vector.empty))
    val sources =
      (if (s.sourceEvidenceIds.isEmpty)
         v(INVALID_VALUE, "sourceEvidenceIds", "must list at least one source")
       else Vector.empty) ++
        Check.ids("sourceEvidenceIds", s.sourceEvidenceIds, isSourceId, "source ID") ++
        Check.strictlyAscending("sourceEvidenceIds", s.sourceEvidenceIds)
    val text =
      Check.nonBlank("renderedText", s.renderedText) ++
        (if (s.renderedText != null && s.renderedText.length > MaxRenderedTextLength)
           v(INVALID_VALUE, "renderedText", s"must not exceed $MaxRenderedTextLength characters")
         else Vector.empty) ++
        (if (s.renderedText != null && !Percent.isWellFormed(s.renderedText))
           v(INVALID_VALUE, "renderedText", "must not contain an unpaired surrogate")
         else Vector.empty) ++
        (if (s.provenance == null) Vector.empty
         else
           s.provenance.textHash match {
             case None =>
               v(MISSING_PROVENANCE, "provenance.textHash", "is required for rendered text")
             case Some(h) if s.renderedText != null && h != Hashing.textHash(s.renderedText) =>
               v(INCONSISTENT_RECORD, "provenance.textHash", "must equal the hash of renderedText")
             case _ => Vector.empty
           })
    idCheck ++
      (if (s.templateId != null && TemplateIdRe.matches(s.templateId)) Vector.empty
       else v(INVALID_VALUE, "templateId", "must match [a-z][a-z0-9-]{0,63}")) ++
      Check.atLeast("templateVersion", s.templateVersion.toLong, 1L) ++
      Check.nonBlank("policyVersion", s.policyVersion) ++ subjects ++ factViolations(s) ++
      sources ++ text ++ Check.provenance(s.provenance, SchemaVersions.SemanticSummary)
  }
}
