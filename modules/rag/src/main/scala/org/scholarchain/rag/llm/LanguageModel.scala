package org.scholarchain.rag.llm

import java.nio.charset.StandardCharsets

import scala.util.control.NonFatal

import org.scholarchain.core.ScholarPickler

/** The two structured tasks the runtime gives a language model. */
enum ModelTask {

  /** Question to `rag-plan-output-v1` (the planner). */
  case PLAN_QUERY

  /** `rag-synthesis-input-v3` (`RagVersions.SynthesisInputSchema`) to `rag-synthesis-output-v1`
    * (answer synthesis).
    */
  case SYNTHESIZE_ANSWER
}

object ModelTask {
  given rw: ScholarPickler.ReadWriter[ModelTask] =
    ScholarPickler.enumRW("ModelTask", values.toSeq)(_.toString)
}

/** Where token counts came from. */
enum TokenCountSource {

  /** Reported by the model service. */
  case MODEL

  /** Estimated by rag (`RagVersions.TokenEstimate`), because the model reported none. */
  case ESTIMATE
}

object TokenCountSource {
  given rw: ScholarPickler.ReadWriter[TokenCountSource] =
    ScholarPickler.enumRW("TokenCountSource", values.toSeq)(_.toString)
}

/** One structured request: structured JSON in, structured JSON out (human decision 2026-11-14,
  * "Local now, live later").
  *
  * @param promptId
  *   the prompt file's version line (for example `rag-planner-prompt-v1`)
  * @param promptSha256
  *   `sha256:` of the prompt text sent
  * @param systemPrompt
  *   the versioned prompt text (the files under `prompts/`); never contains a secret or retrieved
  *   text
  * @param inputSchema
  *   the format of `inputJson` (for example `rag-planner-input-v1`)
  * @param outputSchema
  *   the format the output must have (for example `rag-plan-output-v1`)
  * @param inputJson
  *   the task input as JSON; every retrieved or user string in it is cleaned untrusted data
  * @param maxOutputTokens
  *   the output budget; an adapter passes it to the model, rag also bounds the output size
  * @param attempt
  *   1 for the first call; a retry after malformed output is 2 or 3
  * @param repairHint
  *   on a retry, the violation codes of the previous output (never its text)
  */
final case class ModelRequest(
    task: ModelTask,
    promptId: String,
    promptSha256: String,
    systemPrompt: String,
    inputSchema: String,
    outputSchema: String,
    inputJson: String,
    maxOutputTokens: Int,
    attempt: Int,
    repairHint: Option[String]
)

/** Token counts of one call. */
final case class TokenUsage(inputTokens: Int, outputTokens: Int, source: TokenCountSource)

object TokenUsage {
  given rw: ScholarPickler.ReadWriter[TokenUsage] = ScholarPickler.macroRW

  /** `ceil(utf8 bytes / 4)` (`RagVersions.TokenEstimate`). */
  def estimate(text: String): Int =
    if (text == null) 0 else (text.getBytes(StandardCharsets.UTF_8).length + 3) / 4
}

/** The model's answer to one request.
  *
  * @param modelId
  *   the exact model ID that answered; must equal the configured `models.synthesisModel`
  * @param outputJson
  *   the raw output; rag validates it before any use
  * @param usage
  *   token counts, `None` when the service reported none (rag then estimates)
  */
final case class ModelResponse(modelId: String, outputJson: String, usage: Option[TokenUsage])

/** Why a call produced no output. */
sealed trait ModelError {
  def detail: String
  def retryable: Boolean = false
}

object ModelError {

  /** Throttling, a timeout or a 5xx: retried within the attempt bound. */
  final case class Transient(detail: String) extends ModelError {
    override def retryable: Boolean = true
  }

  /** The service refused the request (content policy, input too long): not retried. */
  final case class Refused(detail: String) extends ModelError

  /** The model cannot be reached or is not permitted: not retried. */
  final case class Unavailable(detail: String) extends ModelError
}

/** The language model port. Contract: `complete` never throws (as a guard only, the caller turns a
  * non-fatal throwable into `Unavailable`); it is given one structured request and returns raw
  * output that the caller validates; it keeps no state between calls that changes later answers.
  * There is no Bedrock adapter in this build (no new library; human decision 2026-11-14); tests and
  * local runs use `LocalLanguageModel`.
  */
trait LanguageModel {
  def modelId: String
  def complete(request: ModelRequest): Either[ModelError, ModelResponse]
}

/** One attempt of a structured call, as the audit records it. */
final case class AttemptRecord(
    attempt: Int,
    outcome: String,
    inputTokens: Int,
    outputTokens: Int,
    tokenSource: TokenCountSource,
    violations: Vector[String]
)

object AttemptRecord {
  given rw: ScholarPickler.ReadWriter[AttemptRecord] = ScholarPickler.macroRW
}

/** One structured model call with all its attempts. */
final case class ModelCallRecord(
    stage: String,
    task: ModelTask,
    modelId: String,
    promptId: String,
    promptSha256: String,
    inputSchema: String,
    outputSchema: String,
    attempts: Vector[AttemptRecord],
    succeeded: Boolean
) {
  def inputTokens: Int = attempts.map(_.inputTokens).sum
  def outputTokens: Int = attempts.map(_.outputTokens).sum
}

object ModelCallRecord {
  given rw: ScholarPickler.ReadWriter[ModelCallRecord] = ScholarPickler.macroRW
}

/** Why a structured call failed after its attempts. */
final case class StructuredCallFailure(reason: String, record: ModelCallRecord)

/** The bounded structured-output policy (`maxAttempts` at most `RagLimits.HardMaxModelAttempts`):
  *   - an output that is larger than `4 * maxOutputTokens` UTF-8 bytes, not JSON, of another shape
  *     (unknown keys are refused), or that breaks a rule of `decode`, is MALFORMED and retried with
  *     a repair hint naming only the violation codes;
  *   - `ModelError.Transient` is retried; `Refused` and `Unavailable` are not;
  *   - a response from another model ID than the configured one is refused and not retried;
  *   - a thrown non-fatal exception counts as `Unavailable`.
  * Token counts are the model's when reported, else estimated from the request and output text.
  */
object StructuredCall {

  def run[T](
      stage: String,
      model: LanguageModel,
      expectedModelId: String,
      base: ModelRequest,
      maxAttempts: Int,
      decode: String => Either[Vector[String], T]
  ): Either[StructuredCallFailure, (T, ModelCallRecord)] = {
    def record(attempts: Vector[AttemptRecord], ok: Boolean) =
      ModelCallRecord(
        stage,
        base.task,
        Option(model).map(_.modelId).getOrElse("none"),
        base.promptId,
        base.promptSha256,
        base.inputSchema,
        base.outputSchema,
        attempts,
        ok
      )
    val inEstimate = TokenUsage.estimate(base.systemPrompt) + TokenUsage.estimate(base.inputJson)
    def loop(
        n: Int,
        hint: Option[String],
        done: Vector[AttemptRecord]
    ): Either[StructuredCallFailure, (T, ModelCallRecord)] =
      if (n > maxAttempts)
        Left(
          StructuredCallFailure(s"no valid output after $maxAttempts attempts", record(done, false))
        )
      else if (model == null)
        Left(StructuredCallFailure("no language model", record(done, false)))
      else if (model.modelId != expectedModelId)
        Left(
          StructuredCallFailure(
            s"model '${model.modelId}' is not the configured '$expectedModelId'",
            record(done, false)
          )
        )
      else {
        val req = base.copy(attempt = n, repairHint = hint)
        val answer =
          try model.complete(req)
          catch { case NonFatal(e) => Left(ModelError.Unavailable(e.getClass.getSimpleName)) }
        answer match {
          case Left(e) =>
            val a = AttemptRecord(
              n,
              s"ERROR_${e.getClass.getSimpleName.toUpperCase}",
              inEstimate,
              0,
              TokenCountSource.ESTIMATE,
              Vector(e.detail.take(200))
            )
            if (e.retryable) loop(n + 1, None, done :+ a)
            else
              Left(
                StructuredCallFailure(
                  s"model error: ${e.detail.take(200)}",
                  record(done :+ a, false)
                )
              )
          case Right(null) =>
            val a = AttemptRecord(
              n,
              "MALFORMED",
              inEstimate,
              0,
              TokenCountSource.ESTIMATE,
              Vector("NO_RESPONSE")
            )
            loop(n + 1, Some("NO_RESPONSE"), done :+ a)
          case Right(r) =>
            val out = Option(r.outputJson).getOrElse("")
            val usage = r.usage
              .filter(u => u.inputTokens >= 0 && u.outputTokens >= 0)
              .getOrElse(
                TokenUsage(inEstimate, TokenUsage.estimate(out), TokenCountSource.ESTIMATE)
              )
            if (r.modelId != expectedModelId) {
              val a = AttemptRecord(
                n,
                "MODEL_MISMATCH",
                usage.inputTokens,
                usage.outputTokens,
                usage.source,
                Vector(s"answered by ${r.modelId.take(128)}")
              )
              Left(
                StructuredCallFailure("the response names another model", record(done :+ a, false))
              )
            } else {
              val tooLarge =
                out.getBytes(StandardCharsets.UTF_8).length > 4L * base.maxOutputTokens
              val decoded =
                if (tooLarge) Left(Vector("OUTPUT_TOO_LARGE"))
                else
                  try decode(out)
                  catch { case NonFatal(e) => Left(Vector("DECODE_FAILED")) }
              decoded match {
                case Right(t) =>
                  val a = AttemptRecord(
                    n,
                    "VALID",
                    usage.inputTokens,
                    usage.outputTokens,
                    usage.source,
                    Vector.empty
                  )
                  Right((t, record(done :+ a, true)))
                case Left(vs) =>
                  val codes = vs.map(_.take(160)).take(8)
                  val a = AttemptRecord(
                    n,
                    "MALFORMED",
                    usage.inputTokens,
                    usage.outputTokens,
                    usage.source,
                    codes
                  )
                  loop(n + 1, Some(codes.mkString("; ")), done :+ a)
              }
            }
        }
      }
    loop(1, None, Vector.empty)
  }
}
