package org.scholarchain.rag.runtime

import org.scholarchain.core.ScholarPickler
import org.scholarchain.rag.llm.*

/** One attempt of a failed structured call, as the failure log records it: its number, its fixed
  * outcome word and its violation codes (the `ViolationCodes` vocabulary of the call's stage).
  */
final case class FailedAttemptLog(attempt: Int, outcome: String, violations: Vector[String])

object FailedAttemptLog {
  given rw: ScholarPickler.ReadWriter[FailedAttemptLog] = ScholarPickler.macroRW
}

/** One failed structured call of a query: stage, task, versioned prompt and output format IDs, and
  * every attempt.
  */
final case class FailedCallLog(
    stage: String,
    task: String,
    promptId: String,
    outputSchema: String,
    attempts: Vector[FailedAttemptLog]
)

object FailedCallLog {
  given rw: ScholarPickler.ReadWriter[FailedCallLog] = ScholarPickler.macroRW
}

/** The service-log record of a query whose model call failed (`rag-model-failure-log-v1`, schema
  * file `prompts/schemas/rag-model-failure-log-v1.schema.json`; P14-WO-02). Before it, a live
  * `MODEL_INVALID_OUTPUT` left only the per-request `model_call` lines (outcome `OK`, HTTP 200), so
  * the rule a reply broke could not be named from the log.
  *
  * What it holds: fixed words, IDs of rag's own versions, numbers, and the violation codes of each
  * attempt. Never the model's output, the question, a prompt, provider text or an exception
  * message. The attempt records are already safe (`StructuredCall.run` passes each code through
  * `ViolationCodes.safe`); `of` applies the same rule again with the stage's vocabulary, and checks
  * every other string against a fixed shape, so a code a future decoder writes wrongly is
  * `UNRECOGNIZED_VIOLATION` here too and an unexpected word becomes `OTHER` or `?`.
  */
final case class ModelFailureLog(
    schemaVersion: String,
    event: String,
    queryId: String,
    modelFailure: String,
    failureRule: String,
    calls: Vector[FailedCallLog]
)

object ModelFailureLog {
  given rw: ScholarPickler.ReadWriter[ModelFailureLog] = ScholarPickler.macroRW

  val SchemaVersion: String = "rag-model-failure-log-v1"
  val Event: String = "model_failure"

  /** The outcome words `StructuredCall.run` writes; any other word is logged as `Other`. */
  val Outcomes: Vector[String] = Vector(
    "VALID",
    "MALFORMED",
    "MODEL_MISMATCH",
    "ERROR_TRANSIENT",
    "ERROR_REFUSED",
    "ERROR_UNAVAILABLE"
  )
  val Other: String = "OTHER"

  /** Most calls, attempts per call and codes per attempt logged. */
  val MaxCalls: Int = 4
  val MaxCodes: Int = 8

  private val IdShape = "^[A-Za-z0-9._:-]{1,128}$"
  private val NameShape = "^[a-z][a-z0-9-]{0,63}$"

  private def shaped(s: String, shape: String): String =
    if (s != null && s.matches(shape)) s else "?"

  /** The vocabulary of a stage's codes: the decoder's, plus the `ModelFailure` names an error
    * attempt records.
    */
  def vocabulary(stage: String): ViolationCodes.Vocabulary = {
    val base = stage match {
      case "planner"   => PlanDraft.ViolationVocabulary
      case "synthesis" => SynthesisOutput.ViolationVocabulary
      case _           => ViolationCodes.Vocabulary.of(Set.empty, Set.empty)
    }
    base.copy(rules = base.rules ++ ModelFailure.values.map(_.toString))
  }

  private def call(r: ModelCallRecord): FailedCallLog = {
    val stage = shaped(r.stage, NameShape)
    val vocab = vocabulary(stage)
    FailedCallLog(
      stage,
      Option(r.task).map(_.toString).getOrElse("?"),
      shaped(r.promptId, NameShape),
      shaped(r.outputSchema, NameShape),
      Option(r.attempts)
        .getOrElse(Vector.empty)
        .filter(_ != null)
        .take(RagLimits.HardMaxModelAttempts)
        .map(a =>
          FailedAttemptLog(
            a.attempt,
            if (Outcomes.contains(a.outcome)) a.outcome else Other,
            Option(a.violations)
              .getOrElse(Vector.empty)
              .take(MaxCodes)
              .map(ViolationCodes.safe(_, vocab))
              .distinct
          )
        )
    )
  }

  /** The record of `o` when its model call failed (`RagOutcome.modelFailure`), else `None`. */
  def of(o: RagOutcome): Option[ModelFailureLog] =
    Option(o).flatMap(x => Option(x.modelFailure).flatten.map(f => (x, f))).map { (x, f) =>
      ModelFailureLog(
        SchemaVersion,
        Event,
        shaped(x.queryId, IdShape),
        f.toString,
        ModelFailure.RuleVersion,
        Option(x.audit)
          .map(_.modelCalls)
          .getOrElse(Vector.empty)
          .filter(c => c != null && !c.succeeded)
          .take(MaxCalls)
          .map(call)
      )
    }

  /** `of(o)` as one JSON line, for the service log. */
  def line(o: RagOutcome): Option[String] = of(o).map(ScholarPickler.write(_))
}
