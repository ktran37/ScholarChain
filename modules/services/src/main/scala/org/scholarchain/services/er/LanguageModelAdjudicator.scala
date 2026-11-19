package org.scholarchain.services.er

import scala.util.control.NonFatal

import org.scholarchain.entityresolution.adjudicate.{AdjudicationConfig, Adjudicator}
import org.scholarchain.rag.llm.{
  AdjudicationRequests,
  ClientDescriptor,
  LanguageModel,
  LocalLanguageModel,
  ModelError,
  ModelRequest
}
import org.scholarchain.rag.runtime.{PromptSpec, Prompts}

/** The provenance of a model-backed adjudication (review P13B-R5-02): the entity-resolution cache
  * key and manifests (`AdjudicationCache.key`, `AdjudicationConfig.promptVersion` and
  * `modelVersion`) must name the prompt and the model actually used, not `adjudication-prompt/1`.
  *
  *   - `promptVersion` = `<rag prompt id>@sha256:<sha256 of its text>` (`Prompts.Adjudication`), so
  *     any change of the rag prompt text changes the cache key and cached verdicts made under the
  *     old text are never reused;
  *   - `modelVersion` = `languageModel.modelId` (the configured model the adapter checks every
  *     response against).
  *
  * The configuration is derived from the adapter only (`LanguageModelAdjudicator.config(base)`,
  * review P13B-R7-07), so the prompt and model it names are the ones that adapter sends to and
  * checks; a caller cannot name one prompt and send another. `modelVersion` is the model ID only:
  * the client descriptor (effort, structured outputs, API version) is outside the ER cache key,
  * which is acceptable while the cache lives for one run only. A durable cache must add a digest of
  * the descriptor to `modelVersion`.
  */
object AdjudicationProvenance {

  /** `/3` (P13B-B6-REPAIR-02, review P13B-R10-01): the adapter can carry the per-call timeout
    * derived from the model budget (`ErCallTimeout`), which then replaces the policy's
    * `timeoutMillis` and is named in `describe`; and an admission check that refuses to start a
    * model call (no request is sent) once the job is stopping or has too little time left.
    *
    * `/4` (P13B-B6-REPAIR-04, review P13B-R12-03): `promptVersion` carries one `sha256:` prefix
    * (`PromptSpec.sha256` already returns `sha256:<hex>`; `/3` wrote `@sha256:sha256:<hex>`).
    */
  val RuleVersion: String = "services-er-adjudicator/4"

  /** `<rag prompt id>@sha256:<hex>`; `PromptSpec.sha256` is already `sha256:<hex>`. */
  def promptVersion(prompt: PromptSpec): String = s"${prompt.id}@${prompt.sha256}"

  /** `base` with the given prompt and model versions and, when given, the per-call timeout; only
    * the adapter calls it.
    */
  private[er] def config(
      base: AdjudicationConfig,
      modelId: String,
      prompt: PromptSpec,
      callTimeoutMs: Option[Int] = None
  ): AdjudicationConfig =
    base.copy(
      promptVersion = promptVersion(prompt),
      modelVersion = modelId,
      timeoutMillis = callTimeoutMs.getOrElse(base.timeoutMillis)
    )
}

/** The entity-resolution `Adjudicator` port over rag's `LanguageModel` (P13B-B6 item 4; decision
  * 11: the adapter lives in `services` because rag does not depend on entity-resolution).
  *
  * One `complete` call: rag's `AdjudicationRequests.request` takes the candidate block out of the
  * entity-resolution prompt (`PromptV1.render`, untrusted data) and builds the request under the
  * versioned system prompt `prompt` (default `Prompts.Adjudication`, the one
  * `AdjudicationProvenance` names); then ONE `languageModel.complete`. The answer text goes back to
  * entity-resolution's `BoundedAdjudicator`, which validates it with `ResponseCheck` (never
  * executed) and applies the call budget, the timeout and the cache.
  *
  * Fail closed, with fixed texts only (no provider text, key, prompt or answer in an error):
  *   - a response whose `modelId` differs from the configured `languageModel.modelId` is refused
  *     (`LLM_MODEL_ID_MISMATCH`), since this path skips rag's `StructuredCall`;
  *   - a model error is `LLM_TRANSIENT`, `LLM_REFUSED` or `LLM_UNAVAILABLE`; a throw is
  *     `LLM_UNAVAILABLE`.
  *
  * Firewall (condition 3): this adapter never decides which pairs are sent; the entity-resolution
  * batch family must apply the held-out firewall before any call (see
  * `batch.EntityResolutionFamily`).
  *
  * Review P13B-R10-01 (`services-er-adjudicator/3`):
  *   - `callTimeoutMs`, when given (the live providers: `ErCallTimeout.derive`), replaces the
  *     policy's `timeoutMillis` in `config(base)`, so `BoundedAdjudicator` waits for the client's
  *     whole HTTP chain; `describe` then names it and its rule, so it reaches the ER manifest
  *     (`llm.provider`, `llm.descriptor`), the configuration digest and the ER run ID;
  *   - `admit` is asked right before each model call (on the adjudicator's own thread): a reason
  *     means the call is not started and no request is sent (`LLM_UNAVAILABLE: not started: ...`;
  *     the pair stays UNRESOLVED). The batch job refuses once its thread was interrupted
  *     (`--max-seconds` passed) or when less than one call's timeout is left.
  */
final class LanguageModelAdjudicator(
    model: LanguageModel,
    prompt: PromptSpec = Prompts.Adjudication,
    maxOutputTokens: Int = AdjudicationRequests.DefaultMaxOutputTokens,
    callTimeoutMs: Option[Int] = None,
    admit: () => Option[String] = () => None
) extends Adjudicator {

  private val configured: String =
    try model.modelId
    catch { case NonFatal(_) => null }

  private val started = new java.util.concurrent.atomic.AtomicLong(0L)
  private val notStarted = new java.util.concurrent.atomic.AtomicLong(0L)

  /** The entity-resolution configuration of THIS adapter (review P13B-R7-07): `base` with
    * `promptVersion` naming the prompt it sends and `modelVersion` the model ID it checks every
    * response against (empty when the model has none; every call then fails closed), and the
    * per-call timeout when the adapter carries one (review P13B-R10-01).
    */
  def config(base: AdjudicationConfig): AdjudicationConfig =
    AdjudicationProvenance.config(base, Option(configured).getOrElse(""), prompt, callTimeoutMs)

  /** The prompt this adapter sends. */
  def promptSpec: PromptSpec = prompt

  /** The request's output budget (`max_tokens` is the smaller of this and the client's cap). */
  def requestMaxOutputTokens: Int = maxOutputTokens

  /** The derived per-call timeout this adapter carries, if any. */
  def callTimeout: Option[Int] = callTimeoutMs

  /** Model calls started (`LanguageModel.complete` invoked). */
  def modelCallsStarted: Long = started.get

  /** Counted calls the admission check refused (no request sent). */
  def modelCallsNotStarted: Long = notStarted.get

  private def admission: Option[String] =
    try Option(admit).flatMap(a => Option(a()).flatten)
    catch { case NonFatal(_) => Some("the admission check failed") }

  /** The live client's descriptor (forwarded for the run manifest, review P13B-R6-03). */
  def clientDescriptor: Option[ClientDescriptor] =
    try model.clientDescriptor
    catch { case NonFatal(_) => Some(ClientDescriptor.Invalid) }

  /** The descriptor as the run manifest records it (review P13B-R10-04, the rag rule of
    * `CollaborationWorkflow`, review P13B-R6-03): a reported descriptor that is not valid, or a
    * client that throws, is `ClientDescriptor.Invalid`; no descriptor is `None` only for the local
    * model (`LocalLanguageModel.ModelId`). A model with any other ID (null or empty included) that
    * reports none, for example a wrapper that does not forward it, is `ClientDescriptor.Invalid`.
    */
  def recordedClient: Option[ClientDescriptor] = {
    val reported =
      (try Option(model.clientDescriptor).flatten
      catch { case NonFatal(_) => Some(ClientDescriptor.Invalid) })
        .map(d => if (ClientDescriptor.valid(d)) d else ClientDescriptor.Invalid)
    reported.orElse(
      Option.when(configured == null || configured != LocalLanguageModel.ModelId)(
        ClientDescriptor.Invalid
      )
    )
  }

  def complete(renderedPrompt: String): Either[String, String] =
    if (configured == null || configured.isEmpty) Left("LLM_UNAVAILABLE: no configured model")
    else
      AdjudicationRequests
        .request(renderedPrompt, maxOutputTokens)
        .left
        .map(why => s"LLM_INPUT_INVALID: $why")
        .flatMap { r =>
          admission match {
            case Some(why) =>
              notStarted.incrementAndGet()
              Left(s"LLM_UNAVAILABLE: not started: ${why.take(80)}")
            case None =>
              started.incrementAndGet()
              send(r)
          }
        }

  private def send(r: ModelRequest): Either[String, String] = {
    val request =
      r.copy(promptId = prompt.id, promptSha256 = prompt.sha256, systemPrompt = prompt.text)
    (try model.complete(request)
    catch { case NonFatal(_) => Left(ModelError.Unavailable("thrown")) }) match {
      case Left(_: ModelError.Transient) => Left("LLM_TRANSIENT: the model call failed")
      case Left(_: ModelError.Refused)   => Left("LLM_REFUSED: the model refused the request")
      case Left(_)                       => Left("LLM_UNAVAILABLE: the model is unavailable")
      case Right(null)                   => Left("LLM_UNAVAILABLE: no response")
      case Right(resp) if resp.modelId != configured =>
        Left("LLM_MODEL_ID_MISMATCH: the response names another model than the configured one")
      case Right(resp) => Option(resp.outputJson).toRight("LLM_UNAVAILABLE: no output")
    }
  }

  /** `MODEL:<model ID>`; with a derived per-call timeout also `;callTimeoutMs=<ms>;<rule>`, so the
    * value reaches the ER manifest and run ID (review P13B-R10-01). Without one it is unchanged.
    */
  override def describe: String =
    s"MODEL:$configured" + callTimeoutMs.fold("")(t =>
      s";callTimeoutMs=$t;${ErCallTimeout.RuleVersion}"
    )

  override def toString: String = s"LanguageModelAdjudicator($configured, ${prompt.id})"
}
