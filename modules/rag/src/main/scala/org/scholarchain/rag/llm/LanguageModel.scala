package org.scholarchain.rag.llm

import java.nio.charset.StandardCharsets

import scala.util.control.NonFatal

import org.scholarchain.core.ScholarPickler

/** The two structured tasks the runtime gives a language model. */
enum ModelTask {

  /** Question to `rag-plan-output-v1` (the planner). */
  case PLAN_QUERY

  /** `rag-synthesis-input-v4` (`RagVersions.SynthesisInputSchema`) to `rag-synthesis-output-v1`
    * (answer synthesis).
    */
  case SYNTHESIZE_ANSWER

  /** `er-adjudication-input-v1` to `er-adjudication-response-v1` (the entity-resolution wire format
    * `adjudication-response/1`; P13B-B5). Used only by the ER adjudicator adapter that
    * service-engineer builds over this port; the query workflow never sends it, so no query audit
    * records it.
    */
  case ADJUDICATE_MATCH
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

/** Why a call produced no output. `detail` is the adapter's diagnostic text (it may hold provider
  * text: an account ID, a role ARN, an echoed key). It stays inside `StructuredCall`: no reason,
  * attempt record, repair hint, answer or audit holds it (Phase 11 repair 01, P11-R1-01); only the
  * fixed `ModelFailure` code of its kind leaves `rag.llm`.
  */
sealed trait ModelError {
  def detail: String
  def retryable: Boolean = false
}

object ModelError {

  /** Throttling, a timeout or a 5xx: retried within the attempt bound.
    *
    * @param reattempt
    *   false when the client already knows an immediate new attempt is wrong (review P13B-R5-04):
    *   the server asked to wait (`retry-after`) and the client did not wait it out, or the client's
    *   HTTP chain had a timed-out request (a timed-out request may still be billed).
    *   `StructuredCall` then stops with `MODEL_TRANSIENT` (still retryable: a LATER call may
    *   succeed) instead of sending its next attempt at once. Default true, so every other
    *   `Transient` is unchanged.
    */
  final case class Transient(detail: String, reattempt: Boolean = true) extends ModelError {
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
  * Implementations: `LocalLanguageModel` (tests and local runs), and since P13B-B5
  * `org.scholarchain.rag.clients.AnthropicLanguageModel` (Messages API over `java.net.http`) and
  * `BedrockLanguageModel` (Bedrock `Converse`), built by `ModelClients` from the provider switch.
  */
trait LanguageModel {
  def modelId: String
  def complete(request: ModelRequest): Either[ModelError, ModelResponse]

  /** The client choices of a live client that change answers and that the configuration digest does
    * not cover (review P13B-R5-03). `None` (the default, and `LocalLanguageModel`): the query audit
    * stays `rag-query-audit-v1` and the run ID is unchanged, but only when `modelId` is
    * `LocalLanguageModel.ModelId`. For any other model ID, `None` is recorded as
    * `ClientDescriptor.Invalid` (`rag-query-audit-v2`; review P13B-R6-03), so a wrapper of a live
    * client must forward this method.
    */
  def clientDescriptor: Option[ClientDescriptor] = None
}

/** The live-client choices outside the configuration (`rag-client-descriptor/1`; review P13B-R5-03,
  * the orchestrator's proposed option). A query answered by a client that reports one is audited as
  * `rag-query-audit-v2` with this record in `client`, and the record's canonical JSON enters the
  * query run ID. It holds versions and fixed choices only: no key, URL, prompt or account value.
  *
  * @param provider
  *   `models.llmProvider` of the client (`anthropic` or `bedrock`)
  * @param apiVersion
  *   the `anthropic-version` header (Anthropic only)
  * @param effort
  *   `output_config.effort` (Anthropic only)
  * @param structuredOutputs
  *   whether `output_config.format` is sent (always false for Bedrock)
  * @param turnsRule
  *   `ModelTurns.RuleVersion` (how a request becomes the turns sent)
  * @param repairHintVersion
  *   the repair-hint text version (`ModelTurns.RepairHintVersion`)
  * @param baseUrlRule
  *   `BaseUrls.RuleVersion` when a base URL is joined (Anthropic, or Voyage embeddings)
  * @param embeddingProvider
  *   `models.embeddingProvider` when it is not `local`
  * @param embeddingModel
  *   the embedding model ID when the embedding provider is not `local`
  */
final case class ClientDescriptor(
    descriptorVersion: String,
    provider: String,
    apiVersion: Option[String],
    effort: Option[String],
    structuredOutputs: Boolean,
    turnsRule: String,
    repairHintVersion: String,
    baseUrlRule: Option[String],
    embeddingProvider: Option[String],
    embeddingModel: Option[String]
)

object ClientDescriptor {
  given rw: ScholarPickler.ReadWriter[ClientDescriptor] = ScholarPickler.macroRW

  val Version: String = "rag-client-descriptor/1"

  private val Token = "^[A-Za-z0-9._:/-]{1,128}$".r

  /** What the workflow records for a descriptor that breaks `valid` (or a client that threw): fixed
    * words, so no client text reaches the audit.
    */
  val Invalid: ClientDescriptor =
    ClientDescriptor(Version, "invalid", None, None, false, "invalid", "invalid", None, None, None)

  /** True when every text is a short token of `[A-Za-z0-9._:/-]` and the version is `Version`. */
  def valid(d: ClientDescriptor): Boolean =
    d != null && d.descriptorVersion == Version &&
      Vector(d.provider, d.turnsRule, d.repairHintVersion).forall(s =>
        s != null && Token.matches(s)
      ) &&
      Vector(d.apiVersion, d.effort, d.baseUrlRule, d.embeddingProvider, d.embeddingModel).forall(
        o => o != null && o.forall(s => s != null && Token.matches(s))
      )

  /** The canonical JSON of `d` (field order fixed), as hashed into the run ID. */
  def canonical(d: ClientDescriptor): String = ScholarPickler.write(d)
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

/** The typed reason a structured model call gave no usable output (`ModelFailure.RuleVersion`,
  * Phase 11 repair 01, P11-R1-01). It is the stable signal that tells "the model failed" apart from
  * every evidence or identity abstention: the workflow sets `RagOutcome.modelFailure` to it, and
  * the abstention reason, the answer summary, the audit's `plannerFailure` and `abstentionReason`
  * and the failing attempt's `violations` carry its name (and fixed text), never provider or model
  * text.
  *
  * @param retryable
  *   true only when the attempt bound ran out on throttling, a timeout or a 5xx (a later call may
  *   succeed); every other code needs a configuration, adapter or model change
  */
enum ModelFailure(val retryable: Boolean) {

  /** No language model port (null). No call is made. */
  case MODEL_MISSING extends ModelFailure(false)

  /** The port reports another model ID than the configured `models.synthesisModel`. No call. */
  case MODEL_NOT_CONFIGURED extends ModelFailure(false)

  /** A response names another model ID than the configured one. Not retried. */
  case MODEL_ID_MISMATCH extends ModelFailure(false)

  /** `ModelError.Unavailable`, a `Left(null)`, or a non-fatal throwable from `complete`. */
  case MODEL_UNAVAILABLE extends ModelFailure(false)

  /** `ModelError.Refused` (content policy, input too long). Not retried. */
  case MODEL_REFUSED extends ModelFailure(false)

  /** The attempt bound ran out and the last attempt was `ModelError.Transient`. */
  case MODEL_TRANSIENT extends ModelFailure(true)

  /** The attempt bound ran out and the last attempt was malformed output. */
  case MODEL_INVALID_OUTPUT extends ModelFailure(false)
}

object ModelFailure {

  /** The code set and the fixed reason texts. */
  val RuleVersion: String = "rag-model-failure/1"

  given rw: ScholarPickler.ReadWriter[ModelFailure] =
    ScholarPickler.enumRW("ModelFailure", values.toSeq)(_.toString)

  /** The fixed reason of a failure after `attempts` attempts: `model failure <CODE>: <text>`. */
  def reason(code: ModelFailure, attempts: Int): String = {
    val text = code match {
      case MODEL_MISSING        => "no language model"
      case MODEL_NOT_CONFIGURED =>
        "the language model is not the configured models.synthesisModel; it was not called"
      case MODEL_ID_MISMATCH => "the response names another model than the configured one"
      case MODEL_UNAVAILABLE => "the language model is unavailable"
      case MODEL_REFUSED     => "the language model refused the request"
      case MODEL_TRANSIENT   =>
        s"no answer after $attempts attempts (throttled, timed out or a server error)"
      case MODEL_INVALID_OUTPUT => s"no valid output after $attempts attempts"
    }
    s"model failure $code: $text"
  }
}

/** Why a structured call failed after its attempts: the typed code and the call record. `reason` is
  * the fixed text of the code (`ModelFailure.reason`); it holds no provider or model text.
  */
final case class StructuredCallFailure(code: ModelFailure, record: ModelCallRecord) {
  def reason: String = ModelFailure.reason(code, record.attempts.size)
}

/** The violation codes of a structured call. A code is what `decode` reports, as
  * `<schema path>: <RULE>` or `<RULE>`. `StructuredCall.run` passes every code through `safe` with
  * the call's `Vocabulary` (Phase 11 repair 18, P11-R2-02; the rule of repair 01, P11-R1-02, now
  * enforced by the policy itself): a code that does not have that shape is
  * `UNRECOGNIZED_VIOLATION`; a rule that is not one of the vocabulary's rule codes makes the whole
  * code `UNRECOGNIZED_VIOLATION`; and every path segment that is not one of the vocabulary's field
  * names becomes `?` (`[n]` indices of at most six digits and the root `$` stay). So the audit and
  * the repair hint hold only vocabulary names, `?`, `$`, indices and `UNRECOGNIZED_VIOLATION`, even
  * if a decoder forgets to apply `path` or writes model text into a code. The model can still
  * influence WHICH of those names and indices appear (by what it writes), never their text.
  */
object ViolationCodes {

  /** The names a call's violation codes may hold: `fields` for path segments, `rules` for the rule.
    * `of` adds `Vocabulary.BaseRules`.
    */
  final case class Vocabulary(fields: Set[String], rules: Set[String]) {
    require(fields != null && rules != null, "a vocabulary needs field names and rule codes")
  }

  object Vocabulary {

    /** Rule codes every call may report: the core `ViolationCode`s (`Contracts.parse`) and the
      * codes `StructuredCall.run` gives itself.
      */
    val BaseRules: Set[String] =
      org.scholarchain.core.ViolationCode.values.map(_.toString).toSet ++
        Set("OUTPUT_TOO_LARGE", "DECODE_FAILED", "NO_RESPONSE")

    /** `fields`, and `rules` plus `BaseRules`. */
    def of(fields: Set[String], rules: Set[String]): Vocabulary =
      Vocabulary(fields, BaseRules ++ rules)
  }

  /** A path of identifier segments, `?` segments and `[n]` indices, then an upper-case rule. */
  private val Code =
    "^(?:(?:\\$|[A-Za-z][A-Za-z0-9]{0,63}|\\?)(?:\\[[0-9]{1,6}\\])*(?:\\.(?:[A-Za-z][A-Za-z0-9]{0,63}|\\?)(?:\\[[0-9]{1,6}\\])*){0,15}: )?[A-Z][A-Z0-9_]{0,63}$".r

  private val Segment = "^([^\\[]*)((?:\\[[0-9]{1,6}\\])*)$".r

  val Unrecognized: String = "UNRECOGNIZED_VIOLATION"

  /** `raw` with every path segment outside `vocabulary.fields` replaced by `?`, when it is a code
    * whose rule is in `vocabulary.rules`; else `UNRECOGNIZED_VIOLATION`.
    */
  def safe(raw: String, vocabulary: Vocabulary): String =
    if (raw == null || vocabulary == null || !Code.matches(raw)) Unrecognized
    else {
      // the shape has at most one ": " (a path holds no space), between the path and the rule
      val at = raw.lastIndexOf(": ")
      val rule = if (at < 0) raw else raw.substring(at + 2)
      if (!vocabulary.rules.contains(rule)) Unrecognized
      else if (at < 0) rule
      else s"${path(raw.substring(0, at), vocabulary.fields)}: $rule"
    }

  /** A core `Violation` path (`claims[0].bogus`) with every segment that is not in `fields`
    * replaced by `?` (an unknown key is model text). `$` stays `$`.
    */
  def path(raw: String, fields: Set[String]): String =
    if (raw == null || raw.isEmpty || raw == "$") "$"
    else
      raw
        .split('.')
        .toVector
        .take(16)
        .map {
          case Segment(name, idx) if fields.contains(name) => name + idx
          case Segment(_, idx)                             => "?" + idx
          case _                                           => "?"
        }
        .mkString(".")
}

/** The bounded structured-output policy (`maxAttempts` at most `RagLimits.HardMaxModelAttempts`):
  *   - an output that is larger than `4 * maxOutputTokens` UTF-8 bytes, not JSON, of another shape
  *     (unknown keys are refused), or that breaks a rule of `decode`, is MALFORMED and retried with
  *     a repair hint naming only the violation codes, each checked against the call's `vocabulary`
  *     (`ViolationCodes.safe`);
  *   - `ModelError.Transient` is retried, unless it is marked `reattempt = false` (the call then
  *     ends with `MODEL_TRANSIENT` at once); `Refused` and `Unavailable` are not;
  *   - a response from another model ID than the configured one is refused and not retried;
  *   - a thrown non-fatal exception, or a `Left(null)`, counts as `Unavailable`.
  * Token counts are the model's when reported, else estimated from the request and output text.
  *
  * What leaves the call (Phase 11 repair 01): the typed `ModelFailure` of a failure, its fixed
  * reason text, and attempt records whose `outcome` is a fixed word and whose `violations` are
  * codes. `ModelError.detail`, exception text, a response's model ID and the output text never do.
  * The record's `modelId` is the configured ID when the port reports it, else
  * `UnconfiguredModelId`.
  */
object StructuredCall {

  /** The record's `modelId` when the port is missing or reports another than the configured ID. */
  val UnconfiguredModelId: String = "not-configured"

  private def errorOf(e: ModelError): (String, ModelFailure) = e match {
    case _: ModelError.Transient   => ("ERROR_TRANSIENT", ModelFailure.MODEL_TRANSIENT)
    case ModelError.Refused(_)     => ("ERROR_REFUSED", ModelFailure.MODEL_REFUSED)
    case ModelError.Unavailable(_) => ("ERROR_UNAVAILABLE", ModelFailure.MODEL_UNAVAILABLE)
  }

  def run[T](
      stage: String,
      model: LanguageModel,
      expectedModelId: String,
      base: ModelRequest,
      maxAttempts: Int,
      decode: String => Either[Vector[String], T],
      vocabulary: ViolationCodes.Vocabulary
  ): Either[StructuredCallFailure, (T, ModelCallRecord)] = {
    val portId = Option(model).flatMap(m => Option(m.modelId))
    val configured = portId.contains(expectedModelId)
    def record(attempts: Vector[AttemptRecord], ok: Boolean) =
      ModelCallRecord(
        stage,
        base.task,
        if (configured) expectedModelId else UnconfiguredModelId,
        base.promptId,
        base.promptSha256,
        base.inputSchema,
        base.outputSchema,
        attempts,
        ok
      )
    def fail(code: ModelFailure, done: Vector[AttemptRecord]) =
      Left(StructuredCallFailure(code, record(done, false)))
    val inEstimate = TokenUsage.estimate(base.systemPrompt) + TokenUsage.estimate(base.inputJson)
    def loop(
        n: Int,
        hint: Option[String],
        done: Vector[AttemptRecord]
    ): Either[StructuredCallFailure, (T, ModelCallRecord)] =
      if (n > maxAttempts)
        fail(
          if (done.lastOption.exists(_.outcome == "ERROR_TRANSIENT")) ModelFailure.MODEL_TRANSIENT
          else ModelFailure.MODEL_INVALID_OUTPUT,
          done
        )
      else if (model == null) fail(ModelFailure.MODEL_MISSING, done)
      else if (!configured) fail(ModelFailure.MODEL_NOT_CONFIGURED, done)
      else {
        val req = base.copy(attempt = n, repairHint = hint)
        val answer =
          try model.complete(req)
          catch { case NonFatal(_) => Left(null) }
        answer match {
          case Left(e) =>
            val (outcome, code) =
              if (e == null) ("ERROR_UNAVAILABLE", ModelFailure.MODEL_UNAVAILABLE) else errorOf(e)
            val a = AttemptRecord(
              n,
              outcome,
              inEstimate,
              0,
              TokenCountSource.ESTIMATE,
              Vector(code.toString)
            )
            // a Transient the client marked as not to be re-attempted now (a retry-after it did not
            // wait out, or a timed-out chain) ends the call (review P13B-R5-04)
            val now = e match {
              case t: ModelError.Transient => t.reattempt
              case _                       => true
            }
            if (code.retryable && now) loop(n + 1, None, done :+ a)
            else fail(code, done :+ a)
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
            val usage = Option(r.usage).flatten
              .filter(u => u != null && u.inputTokens >= 0 && u.outputTokens >= 0)
              .filter(_.source != null)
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
                Vector(ModelFailure.MODEL_ID_MISMATCH.toString)
              )
              fail(ModelFailure.MODEL_ID_MISMATCH, done :+ a)
            } else {
              val tooLarge =
                out.getBytes(StandardCharsets.UTF_8).length > 4L * base.maxOutputTokens
              val decoded =
                if (tooLarge) Left(Vector("OUTPUT_TOO_LARGE"))
                else
                  try decode(out)
                  catch { case NonFatal(_) => Left(Vector("DECODE_FAILED")) }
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
                  val codes =
                    Option(vs)
                      .getOrElse(Vector.empty)
                      .take(8)
                      .map(ViolationCodes.safe(_, vocabulary))
                      .distinct
                  val shown = if (codes.isEmpty) Vector("DECODE_FAILED") else codes
                  val a = AttemptRecord(
                    n,
                    "MALFORMED",
                    usage.inputTokens,
                    usage.outputTokens,
                    usage.source,
                    shown
                  )
                  loop(n + 1, Some(shown.mkString("; ")), done :+ a)
              }
            }
        }
      }
    loop(1, None, Vector.empty)
  }
}
