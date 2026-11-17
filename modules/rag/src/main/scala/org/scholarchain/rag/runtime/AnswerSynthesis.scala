package org.scholarchain.rag.runtime

import org.scholarchain.core.*
import org.scholarchain.rag.context.SemanticContext
import org.scholarchain.rag.llm.*
import org.scholarchain.rag.safety.UntrustedText

/** What one assertion of a claim states (`rag-synthesis-output-v1`). See `ClaimVerifier` for the
  * fields each kind needs and the fact it is checked against.
  */
enum AssertionKind {
  case IDENTITY, METRIC, RANK, CANDIDATE_COUNT, COAUTHOR, PATH_LENGTH, PATH_HOP, NO_PATH
  case COMPONENT, COMPONENT_SIZE, COMMUNITY, COMMUNITY_SIZE, NEIGHBOR_COMMUNITY, BRIDGE, CORENESS
  case PUBLICATION, DESCRIPTION
}

object AssertionKind {
  given rw: ScholarPickler.ReadWriter[AssertionKind] =
    ScholarPickler.enumRW("AssertionKind", values.toSeq)(_.toString)
}

/** One value a claim states, copied from a cited fact. */
final case class ClaimAssertion(
    kind: AssertionKind,
    researcherId: Option[String] = None,
    otherResearcherId: Option[String] = None,
    metric: Option[String] = None,
    window: Option[String] = None,
    value: Option[String] = None,
    yearRange: Option[String] = None,
    workId: Option[String] = None
)

object ClaimAssertion {
  given rw: ScholarPickler.ReadWriter[ClaimAssertion] = ScholarPickler.macroRW
}

/** One claim as the model writes it. */
final case class ClaimDraft(
    text: String,
    evidenceIds: Vector[String],
    assertions: Vector[ClaimAssertion]
)

object ClaimDraft {
  given rw: ScholarPickler.ReadWriter[ClaimDraft] = ScholarPickler.macroRW
}

/** The synthesis model's output (`rag-synthesis-output-v1`): claims only. There is no free summary,
  * no reasoning field and no unknown key; the answer summary is assembled from verified claims.
  */
final case class SynthesisOutput(claims: Vector[ClaimDraft])

object SynthesisOutput {
  given rw: ScholarPickler.ReadWriter[SynthesisOutput] = ScholarPickler.macroRW

  val MaxTextChars: Int = 1000
  val MaxEvidencePerClaim: Int = 24
  val MaxAssertionsPerClaim: Int = 48

  /** Format rules (not truth: `ClaimVerifier` decides that). */
  def violations(o: SynthesisOutput, maxClaims: Int): Vector[String] =
    if (o.claims == null) Vector("claims: MISSING")
    else
      (if (o.claims.size > maxClaims) Vector("claims: TOO_MANY") else Vector.empty) ++
        o.claims.zipWithIndex.flatMap { (c, i) =>
          val at = s"claims[$i]"
          if (c == null || c.text == null || c.evidenceIds == null || c.assertions == null)
            Vector(s"$at: NULL")
          else
            (if (c.text.trim.isEmpty || c.text.length > MaxTextChars) Vector(s"$at.text: INVALID")
             else Vector.empty) ++
              (if (c.evidenceIds.size > MaxEvidencePerClaim) Vector(s"$at.evidenceIds: TOO_MANY")
               else Vector.empty) ++
              c.evidenceIds.zipWithIndex.collect {
                case (e, j) if e == null || !IdFormat.isEvidenceId(e) =>
                  s"$at.evidenceIds[$j]: MALFORMED_ID"
              } ++
              (if (c.assertions.size > MaxAssertionsPerClaim) Vector(s"$at.assertions: TOO_MANY")
               else Vector.empty) ++
              c.assertions.zipWithIndex.collect { case (null, j) => s"$at.assertions[$j]: NULL" }
        }

  /** The field names of `rag-synthesis-output-v1` (output, claim, assertion): the only path
    * segments a violation code may name. Any other key is model text and becomes `?` (P11-R1-02).
    */
  val FieldNames: Set[String] =
    (SynthesisOutput(Vector.empty).productElementNames ++
      ClaimDraft("", Vector.empty, Vector.empty).productElementNames ++
      ClaimAssertion(AssertionKind.IDENTITY).productElementNames).toSet

  /** `FieldNames` and every rule code of `violations`; a code outside it is rewritten by
    * `StructuredCall.run` (Phase 11 repair 18, P11-R2-02).
    */
  val ViolationVocabulary: ViolationCodes.Vocabulary =
    ViolationCodes.Vocabulary.of(FieldNames, Set("MISSING", "TOO_MANY", "NULL", "INVALID"))

  /** The output, or violation codes `<schema path>: <CODE>` (never model text). */
  def decode(json: String, maxClaims: Int): Either[Vector[String], SynthesisOutput] =
    Contracts.parse[SynthesisOutput](json) match {
      case Left(vs) =>
        Left(vs.take(4).map(v => s"${ViolationCodes.path(v.path, FieldNames)}: ${v.code}"))
      case Right(o) =>
        violations(o, maxClaims) match {
          case vs if vs.nonEmpty => Left(vs.take(8))
          case _                 => Right(o)
        }
    }
}

/** One graph fact as the synthesis model sees it. */
final case class EvidenceView(evidenceId: String, evidenceType: EvidenceType, fact: EvidenceFact)

object EvidenceView {
  given rw: ScholarPickler.ReadWriter[EvidenceView] = ScholarPickler.macroRW
}

/** The synthesis model's input (`rag-synthesis-input-v4`; `-v1` frozen in repair 05, `-v2` in
  * repair 07, `-v3` in Phase 11 repair 13; `RagVersions.frozenSchemas`). Graph facts and semantic
  * context are separate fields; every dataset string in them is cleaned untrusted text.
  */
final case class SynthesisInput(
    schemaVersion: String,
    question: String,
    operations: Vector[QueryOperation],
    rankingMetric: Option[CollaborationMetric],
    windows: Vector[String],
    graphEvidence: Vector[EvidenceView],
    semanticContext: Option[SemanticContext],
    gaps: Vector[String],
    omittedFromPrompt: Int,
    maxClaims: Int
)

object SynthesisInput {
  given rw: ScholarPickler.ReadWriter[SynthesisInput] = ScholarPickler.macroRW
}

/** Stage 8, AnswerSynthesisAgent: the bounded synthesis input, one structured call, the validated
  * claim drafts.
  *
  * Context budget (`retrieval.contextTokenBudget`, estimated tokens of prompt plus input): when the
  * input is over budget, semantic hits are dropped from the end first, then graph facts from the
  * end (the bundle orders them by importance); every dropped item is counted in `omittedFromPrompt`
  * and stays in the bundle.
  */
object AnswerSynthesis {

  val MaxGaps: Int = 20

  def input(
      plan: QueryPlan,
      windows: Vector[TimeWindow],
      bundle: EvidenceBundle,
      semantic: Option[SemanticContext],
      gaps: Vector[String],
      settings: RagSettings
  ): SynthesisInput = {
    val views = bundle.graphEvidence.flatMap(i =>
      EvidenceFact.decode(i).map(EvidenceView(i.evidenceId, i.evidenceType, _))
    )
    val base = SynthesisInput(
      RagVersions.SynthesisInputSchema,
      UntrustedText.clean(plan.question, settings.limits.maxQuestionChars),
      plan.operations,
      plan.analysis.rankingMetric,
      windows.map(_.label),
      views,
      semantic,
      gaps.distinct.take(MaxGaps).map(UntrustedText.clean(_, 300)),
      0,
      settings.limits.maxClaims
    )
    val budget = settings.contextTokenBudget - TokenUsage.estimate(Prompts.Synthesis.text)
    def size(x: SynthesisInput) = TokenUsage.estimate(ScholarPickler.write(x))
    Iterator
      .iterate(base) { x =>
        x.semanticContext match {
          case Some(c) if c.hits.nonEmpty =>
            x.copy(
              semanticContext =
                Some(c.copy(hits = c.hits.dropRight(1), omittedHits = c.omittedHits + 1)),
              omittedFromPrompt = x.omittedFromPrompt + 1
            )
          case _ if x.graphEvidence.nonEmpty =>
            x.copy(
              graphEvidence = x.graphEvidence.dropRight(1),
              omittedFromPrompt = x.omittedFromPrompt + 1
            )
          case _ => x
        }
      }
      .find(x =>
        size(x) <= budget || (x.graphEvidence.isEmpty && x.semanticContext.forall(_.hits.isEmpty))
      )
      .get
  }

  def request(in: SynthesisInput, settings: RagSettings): ModelRequest =
    ModelRequest(
      ModelTask.SYNTHESIZE_ANSWER,
      Prompts.Synthesis.id,
      Prompts.Synthesis.sha256,
      Prompts.Synthesis.text,
      RagVersions.SynthesisInputSchema,
      RagVersions.SynthesisOutputSchema,
      ScholarPickler.write(in),
      settings.limits.synthesisOutputTokens,
      1,
      None
    )

  def run(
      in: SynthesisInput,
      model: LanguageModel,
      settings: RagSettings
  ): Either[StructuredCallFailure, (SynthesisOutput, ModelCallRecord)] =
    StructuredCall.run(
      "synthesis",
      model,
      settings.synthesisModel,
      request(in, settings),
      settings.limits.maxModelAttempts,
      SynthesisOutput.decode(_, settings.limits.maxClaims),
      SynthesisOutput.ViolationVocabulary
    )
}
