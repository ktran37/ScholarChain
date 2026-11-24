package org.scholarchain.services.er

import java.nio.file.Paths
import java.time.Instant

import scala.util.Try
import scala.util.control.NonFatal

import org.scholarchain.core.ScholarPickler
import org.scholarchain.core.config.{
  AnthropicModelConfig,
  AwsEndpointsConfig,
  ConfigSchema,
  ConfigValidator,
  ModelsConfig,
  ScholarChainConfig,
  SecretsConfig
}
import org.scholarchain.entityresolution.adjudicate.AdjudicationConfig
import org.scholarchain.entityresolution.review.{EvaluationProvider, HeldOutLlmEvaluation}
import org.scholarchain.rag.clients.{ClientAccess, ModelCallSink, ModelClients}
import org.scholarchain.rag.llm.{ClientDescriptor, LanguageModel}
import org.scholarchain.rag.runtime.Prompts
import org.scholarchain.services.ServiceComposition
import org.scholarchain.services.app.LogSink
import org.scholarchain.services.batch.GatedLog
import org.scholarchain.services.deployed.DeployedRules
import org.scholarchain.services.observe.ModelUsageEvents
import org.scholarchain.storage.api.{Redacted, SecretError, SecretReader}
import org.scholarchain.storage.aws.LiveClients

/** The services composition of the evaluation-only held-out LLM run (P16-WO-01d; Phase 16 decision
  * D2b, human, chat 2026-11-23: "Accept, with D2b"). entity-resolution cannot reach the real model
  * client (it depends on `core` only), so this entry builds it and hands it to
  * `HeldOutLlmEvaluation.run`, which owns every evaluation rule (the frozen config, the split
  * check, the human record, the once-only claim, the HELD_OUT-only gate, the call cap and the
  * report).
  *
  * `main(args)`:
  *   1. `args(0)` must be exactly `evaluate-held-out-llm` (`HeldOutLlmEvaluation.Command`);
  *      otherwise exit 2 (usage) with nothing read or built.
  *   1. Configuration from the MINIMAL `SCHOLARCHAIN_*` environment of [[MinimalEnv]] only (round
  *      2: Phase 16 deploys the Anthropic key store only): the fixed model values, the Region and
  *      the key ID; any other `SCHOLARCHAIN_*` variable that is set is refused. Then the deployed
  *      refusals (`DeployedRules.problems`) and this entry's own (exit 3, before the precheck,
  *      before any client is built and before any key is read): `models.llmProvider` must be
  *      `anthropic`; `models.anthropic.modelId` must be the frozen model (`claude-haiku-5-5`);
  *      `secrets.anthropicApiKeySecretId` must be set; `models.embeddingProvider` must be `local`,
  *      so the Anthropic key is the ONLY key read (the Voyage key is never read; the Phase 15
  *      entity-resolution task ran the same way); the call timeout derived by `ErCallTimeout` and
  *      the adapter's prompt version must equal the frozen config's. A frozen config that does not
  *      load is refused the same way.
  *   1. `HeldOutLlmEvaluation.precheck(args.drop(1))` (review A, F2): every check of the run that
  *      needs no provider (the flags, the FROZEN split, the approval record with its exact line,
  *      committed and unchanged, the claim, the out-dir, the config pin, the queue, the HELD_OUT
  *      count, the policies and a rule-only in-memory run). A Left is exit 1 with its message, with
  *      no client built and no key read; so a refused or a second run never reads the key.
  *   1. The clients ([[modelClients]], round 2): a Secrets Manager key reader in the Region and rag
  *      `ModelClients.build(..., ClientAccess.Deployed, ...)` over it, narrowed to the one key ID
  *      ([[OnlyAnthropicKey]]). No storage client (S3, DynamoDB, S3 Vectors, Neptune, SQS) is
  *      built. The key is read once into a `Redacted` inside the client and is never printed,
  *      logged or stored. A failure is exit 4. The reader is storage's reader-only factory
  *      `LiveClients.secretReader(region)` ([[deployedReaders]], round 3).
  *   1. `LanguageModelAdjudicator(languageModel, callTimeoutMs = Some(derived))` with no admission
  *      check; `EvaluationProvider(adapter, c.modelVersion, c.promptVersion, c.timeoutMillis)` with
  *      `c = adapter.config(AdjudicationConfig.disabled)`; then `HeldOutLlmEvaluation.run(args
  *      .drop(1), provider)`, whose exit code (0 written, 1 refused, 2 usage or input) is this
  *      process's exit code. A throw is exit 8.
  *   1. Every model HTTP request is one `model_call` line (`model-call-log-v2`) on standard error,
  *      through a `GatedLog` as in the batch dispatcher; the clients are closed, the gate is
  *      closed, and the LAST line on standard error is one `held_out_llm_evaluation_run` summary
  *      ([[SummarySchema]]) with provenance (code and rule versions, the frozen config sha256, the
  *      model, prompt and timeout, the input and output flags) and counters. Then `sys.exit`.
  *
  * `EntityResolutionJob` (the firewalled batch path) is not changed and not used here.
  *
  * Command line (review A, F1), from the repository root, exactly as one line:
  * {{{
  * sbt -batch "set ThisBuild / bgCopyClasspath := false" "services/runMain org.scholarchain.services.er.HeldOutLlmEvaluationMain evaluate-held-out-llm --queue F --labels F --rule2-labels F --split-manifest F --approval-record F --evaluation-approval-record F --out-dir D"
  * }}}
  * The setting is required: by default sbt's `runMain` copies the class path under
  * `target/bg-jobs/`, so the code location is outside `modules/entity-resolution/` and the
  * approval-root anchor (`StratifiedSplit.ApprovalRoot.production`) refuses the run (exit 1). The
  * environment is exactly the [[MinimalEnv]] list (plus the AWS profile variables of the SDK
  * default credentials chain, which are not `SCHOLARCHAIN_*`).
  */
object HeldOutLlmEvaluationMain {

  /** `/2` (review A): `HeldOutLlmEvaluation.precheck` runs before any client is built or any key is
    * read (F2); the command line sets `bgCopyClasspath := false` (F1). `/3` (round 2): the minimal
    * environment ([[MinimalEnv]]) and the model client over a key reader only, no storage client.
    * `/4` (round 3): the key reader is storage's `LiveClients.secretReader` (P16-WO-01e).
    */
  val CodeVersion: String = "services-er-held-out-llm-main/4"
  val SummarySchema: String = "held-out-llm-evaluation-run-summary-v1"
  val SummaryEvent: String = "held_out_llm_evaluation_run"

  /** The evaluation's provider-free precheck refused (`HeldOutLlmEvaluation.precheck`). */
  val ExitRefused: Int = 1
  val ExitUsage: Int = 2
  val ExitConfig: Int = 3
  val ExitDependency: Int = 4
  val ExitInternal: Int = 8

  /** The flags whose values are recorded in the summary (paths only; an absolute path is recorded
    * as `<absolute>`, so no local directory name is printed).
    */
  val RecordedFlags: Vector[String] = Vector(
    "--queue",
    "--labels",
    "--rule2-labels",
    "--split-manifest",
    "--approval-record",
    "--evaluation-approval-record",
    "--corrected-labels",
    "--corrections-provenance",
    "--out-dir"
  )

  /** The setting the sbt command line must start with (review A, F1; see the object comment). */
  val SbtSetting: String = "set ThisBuild / bgCopyClasspath := false"

  def usage: String =
    s"usage: sbt -batch \"$SbtSetting\" \"services/runMain " +
      s"org.scholarchain.services.er.HeldOutLlmEvaluationMain ${HeldOutLlmEvaluation.Command} " +
      "--queue F --labels F --rule2-labels F --split-manifest F --approval-record F " +
      "--evaluation-approval-record F --out-dir D [--corrected-labels F --corrections-provenance F]\" " +
      "(from the repository root; without the setting the approval-root anchor refuses the run); " +
      s"environment, exactly: ${MinimalEnv.describe}; no other SCHOLARCHAIN_* variable may be set"

  /** The model clients of one run: the language model and how to close every client. */
  final case class Built(languageModel: LanguageModel, close: () => Unit)

  /** Builds the clients of `config`; every model HTTP request is recorded through `sink`. */
  type Clients = (ScholarChainConfig, ModelCallSink) => Either[String, Built]

  /** The evaluation entry (`HeldOutLlmEvaluation.run` in `main`). */
  type Evaluate = (Vector[String], EvaluationProvider) => Int

  /** The provider-free checks of the run (`HeldOutLlmEvaluation.precheck` in `main`; review A, F2).
    */
  type Precheck = Vector[String] => Either[String, Unit]

  /** An open key reader and how to close it. */
  final case class OpenReader(reader: SecretReader, close: () => Unit)

  /** Opens a Secrets Manager key reader in the given Region (and nothing else). */
  type Readers = String => Either[String, OpenReader]

  /** Text of a reader that refuses every ID except `allowed` (never sent to the underlying reader).
    */
  val OtherIdRefused: String = "OtherSecretIdRefused"

  /** `underlying` narrowed to the one Anthropic key ID: any other ID is refused without a read. */
  final class OnlyAnthropicKey(allowed: String, underlying: SecretReader) extends SecretReader {
    private val count = new java.util.concurrent.atomic.AtomicLong(0L)

    /** Reads sent to the underlying reader. */
    def reads: Long = count.get

    def read(secretId: String): Either[SecretError, Redacted] =
      if (secretId == null || secretId != allowed) Left(SecretError.Failed(OtherIdRefused, false))
      else { count.incrementAndGet(); underlying.read(secretId) }
  }

  /** The production key reader (round 3): storage's reader-only factory `LiveClients.secretReader`
    * (P16-WO-01e), which builds ONE Secrets Manager client in the Region (no S3, DynamoDB, S3
    * Vectors, Neptune or SQS client; no endpoint override; no call when built), refuses a malformed
    * Region and refuses while a test framework is on the class path. The SDK client stays in
    * `modules/storage` (the Secrets Manager SDK is approved there only). Its refusal text (a
    * `StorageError` message, no value) is exit 4; the reader is closed with the clients.
    */
  val deployedReaders: Readers = region =>
    LiveClients
      .secretReader(region)
      .left
      .map(e => s"no Secrets Manager reader: ${e.message}")
      .map(r => OpenReader(r, () => r.close()))

  /** The language-model client over `readers`: rag `ModelClients.build(config, reader, access,
    * sink)` (the deployed factory under `ClientAccess.Deployed`), with the reader narrowed to
    * `secrets.anthropicApiKeySecretId` ([[OnlyAnthropicKey]]). With `models.embeddingProvider =
    * local` it reads the Anthropic key once and nothing else, and builds no storage client. The
    * reader is closed with the clients, or at once when the model clients are not built.
    */
  def modelClients(readers: Readers, access: ClientAccess = ClientAccess.Deployed): Clients =
    (config, sink) =>
      config.secrets.anthropicApiKeySecretId match {
        case None     => Left("secrets.anthropicApiKeySecretId is not set")
        case Some(id) =>
          readers(config.application.region).flatMap { open =>
            ModelClients.build(config, new OnlyAnthropicKey(id, open.reader), access, sink) match {
              case Right(m) =>
                Right(
                  Built(
                    m.languageModel,
                    () => {
                      try m.close()
                      finally open.close()
                    }
                  )
                )
              case Left(why) =>
                try open.close()
                catch { case NonFatal(_) => () }
                Left(s"model clients not built: $why")
            }
          }
      }

  /** The deployed clients: [[modelClients]] over [[deployedReaders]] (`ClientAccess.Deployed`,
    * refused while a test framework is on the class path). No storage client.
    */
  val deployedClients: Clients = modelClients(deployedReaders)

  def main(args: Array[String]): Unit =
    sys.exit(run(args.toVector, sys.env, LogSink.stderr))

  // ---- the minimal environment (round 2) ----------------------------------------------------------

  /** The ONLY environment this entry reads (P16-WO-01d round 2: Phase 16 deploys the Anthropic key
    * store only, so no storage, queue or endpoint value exists). Each name is
    * `ConfigSchema.envName` of its config-v1 field; every value is fixed except the key ID:
    *
    * {{{
    * SCHOLARCHAIN_MODELS_LLM_PROVIDER=anthropic
    * SCHOLARCHAIN_MODELS_ANTHROPIC_MODEL_ID=claude-haiku-5-5
    * SCHOLARCHAIN_MODELS_SYNTHESIS_MODEL=claude-haiku-5-5
    * SCHOLARCHAIN_MODELS_VERIFICATION_MODEL=claude-haiku-5-5
    * SCHOLARCHAIN_MODELS_REQUEST_TIMEOUT_MS=120000
    * SCHOLARCHAIN_MODELS_MAX_RETRIES=2
    * SCHOLARCHAIN_MODELS_MAX_OUTPUT_TOKENS=16000
    * SCHOLARCHAIN_APPLICATION_REGION=us-east-1
    * SCHOLARCHAIN_SECRETS_ANTHROPIC_API_KEY_SECRET_ID=<the secret name, e.g. scholarchain-course/anthropic, or its ARN>
    * SCHOLARCHAIN_MODELS_EMBEDDING_PROVIDER=local     (optional; unset means local)
    * }}}
    *
    * Every other `SCHOLARCHAIN_*` variable that is set refuses the run (exit 3, names only), so a
    * full-stack environment cannot silently differ. The values are the Phase 15 entity-resolution
    * task's (`infra/terraform/modules/runtime/main.tf` `task_model_limits`: 16000 tokens, 120000
    * ms; retries the default 2; Region us-east-1); 120000 ms and 2 retries derive the frozen 435000
    * ms. The rest of the configuration is the bundled `services-local.conf` (its storage values are
    * never used: no storage client is built), with no endpoint override.
    */
  object MinimalEnv {
    private def name(path: String*): String = ConfigSchema.envName(path.toVector)

    val LlmProvider: String = name("models", "llmProvider")
    val AnthropicModelId: String = name("models", "anthropic", "modelId")
    val SynthesisModel: String = name("models", "synthesisModel")
    val VerificationModel: String = name("models", "verificationModel")
    val RequestTimeoutMs: String = name("models", "requestTimeoutMs")
    val MaxRetries: String = name("models", "maxRetries")
    val MaxOutputTokens: String = name("models", "maxOutputTokens")
    val Region: String = name("application", "region")
    val AnthropicKeyId: String = name("secrets", "anthropicApiKeySecretId")
    val EmbeddingProvider: String = name("models", "embeddingProvider")

    val Model: String = "claude-haiku-5-5"

    /** The required variables with their fixed values. */
    val Fixed: Vector[(String, String)] = Vector(
      LlmProvider -> ModelsConfig.Anthropic,
      AnthropicModelId -> Model,
      SynthesisModel -> Model,
      VerificationModel -> Model,
      RequestTimeoutMs -> "120000",
      MaxRetries -> "2",
      MaxOutputTokens -> "16000",
      Region -> "us-east-1"
    )

    /** Every variable this entry reads (the required ones, the key ID, the optional embedder). */
    val Names: Vector[String] = Fixed.map(_._1) ++ Vector(AnthropicKeyId, EmbeddingProvider)

    /** The list as `NAME=value` lines (the usage text and the run report print it). */
    def describe: String =
      (Fixed.map((k, v) => s"$k=$v") ++ Vector(
        s"$AnthropicKeyId=<secret name or ARN>",
        s"$EmbeddingProvider=local (optional)"
      )).mkString(" ")

    private val SecretName = "^[A-Za-z0-9/_+=.@-]{1,512}$".r
    private val SecretArn =
      "^arn:aws:secretsmanager:([a-z]{2}(?:-[a-z]+)+-[0-9]):[0-9]{12}:secret:[A-Za-z0-9/_+=.@-]{1,512}$".r

    /** The problems of `env` (fixed texts that name variables, never values). */
    def problems(env: Map[String, String]): Vector[String] = {
      val foreign = env.keys
        .filter(k => k.startsWith(ConfigSchema.EnvPrefix) && !Names.contains(k))
        .toVector
        .sorted
      val fixed = Fixed.flatMap { (k, v) =>
        env.get(k) match {
          case None              => Some(s"$k is required (=$v)")
          case Some(x) if x != v => Some(s"$k must be $v")
          case Some(_)           => None
        }
      }
      val key = env.get(AnthropicKeyId).map(_.trim) match {
        case None | Some("") =>
          Some(s"$AnthropicKeyId is required (the Anthropic key is read only from it)")
        case Some(id) =>
          id match {
            case SecretArn(r) if env.get(Region).contains(r) => None
            case SecretArn(_)                                =>
              Some(s"$AnthropicKeyId names a secret in another Region than $Region")
            case _ if id.startsWith("arn:") =>
              Some(s"$AnthropicKeyId is not a Secrets Manager secret ARN")
            case SecretName() => None
            case _            => Some(s"$AnthropicKeyId is not a secret name or ARN")
          }
      }
      val embedding = env.get(EmbeddingProvider) match {
        case None | Some(ModelsConfig.Local) => None
        case Some(_)                         =>
          Some(s"$EmbeddingProvider must be local (or unset): only the Anthropic key is read")
      }
      Option
        .when(foreign.nonEmpty)(
          s"set but not read by this entry (unset them; storage, queue and endpoint values do not apply): ${foreign.mkString(", ")}"
        )
        .toVector ++ fixed ++ key ++ embedding
    }

    /** The configuration of `env`: `base` with the models, the key ID and the Region of `env`, no
      * endpoint override and no other secret reference; or the problems.
      */
    def compose(
        env: Map[String, String],
        base: Either[String, ScholarChainConfig]
    ): Either[Vector[String], ScholarChainConfig] = {
      val ps = problems(env)
      if (ps.nonEmpty) Left(ps)
      else
        base.left.map(e => Vector(s"the base configuration does not load: $e")).flatMap { b =>
          val c = b.copy(
            application = b.application.copy(region = env(Region)),
            awsEndpoints = AwsEndpointsConfig(),
            secrets = SecretsConfig(anthropicApiKeySecretId = Some(env(AnthropicKeyId).trim)),
            models = b.models.copy(
              llmProvider = ModelsConfig.Anthropic,
              embeddingProvider = ModelsConfig.Local,
              synthesisModel = Model,
              verificationModel = Model,
              requestTimeoutMs = env(RequestTimeoutMs).toInt,
              maxRetries = env(MaxRetries).toInt,
              maxOutputTokens = env(MaxOutputTokens).toInt,
              anthropic = AnthropicModelConfig(Model, AnthropicModelConfig.DefaultBaseUrl)
            )
          )
          val vs = ConfigValidator.validate(c)
          Either.cond(vs.isEmpty, c, vs.take(5).map(v => s"${v.path} ${v.code}"))
        }
    }
  }

  /** The refusals of `config` before any client is built (fixed texts that name keys, never
    * values).
    */
  def configProblems(
      config: ScholarChainConfig,
      frozen: HeldOutLlmEvaluation.FrozenConfig
  ): Vector[String] = {
    val m = config.models
    val budget = ErCallTimeout.derive(m)
    DeployedRules.problems(config) ++
      Option
        .when(m.llmProvider != ModelsConfig.Anthropic)(
          "models.llmProvider must be anthropic for the held-out LLM evaluation"
        )
        .toVector ++
      Option
        .when(m.anthropic.modelId != frozen.modelId)(
          s"models.anthropic.modelId must be the frozen model ${frozen.modelId}"
        )
        .toVector ++
      Option
        .when(m.synthesisModel != frozen.modelId || m.verificationModel != frozen.modelId)(
          s"models.synthesisModel and models.verificationModel must be the frozen model ${frozen.modelId}"
        )
        .toVector ++
      Option
        .when(config.secrets.anthropicApiKeySecretId.forall(_.trim.isEmpty))(
          "secrets.anthropicApiKeySecretId is required (the Anthropic key is read only from it)"
        )
        .toVector ++
      Option
        .when(m.embeddingProvider != ModelsConfig.Local)(
          "models.embeddingProvider must be local: this entry reads the Anthropic key only"
        )
        .toVector ++
      (budget match {
        case Left(why)                                           => Vector(why)
        case Right(b) if b.callTimeoutMs != frozen.timeoutMillis =>
          Vector(
            s"the derived adjudication call timeout ${b.callTimeoutMs} ms is not the frozen " +
              s"${frozen.timeoutMillis} ms (models.requestTimeoutMs, models.maxRetries)"
          )
        case Right(_) => Vector.empty
      }) ++
      Option
        .when(AdjudicationProvenance.promptVersion(Prompts.Adjudication) != frozen.promptVersion)(
          s"the adjudication prompt is not the frozen ${frozen.promptVersion}"
        )
        .toVector
  }

  /** A flag value as recorded: relative paths as given, absolute ones as `<absolute>`. */
  private def recordedValue(v: String): String =
    if (Try(Paths.get(v).isAbsolute).getOrElse(true)) "<absolute>" else v

  private def flagValues(args: Vector[String]): Vector[(String, String)] =
    args
      .sliding(2)
      .collect { case Vector(k, v) if RecordedFlags.contains(k) => k -> recordedValue(v) }
      .toVector
      .distinctBy(_._1)

  /** Runs the entry; returns the exit code. `clients`, `evaluate` and `precheck` are seams for
    * tests (doubles only); `main` uses [[deployedClients]], `HeldOutLlmEvaluation.run` and
    * `HeldOutLlmEvaluation.precheck`.
    */
  def run(
      args: Vector[String],
      env: Map[String, String],
      log: LogSink,
      clients: Clients = deployedClients,
      evaluate: Evaluate = HeldOutLlmEvaluation.run,
      now: () => Instant = () => Instant.now(),
      precheck: Precheck = HeldOutLlmEvaluation.precheck
  ): Int = {
    val started = now()
    val gate = new GatedLog(log)
    val modelCallLines = new java.util.concurrent.atomic.AtomicLong(0L)
    var provenance = Vector.empty[(String, String)]
    var counters = Vector.empty[(String, Double)]

    def summary(outcome: String, code: Int, detail: Option[String]): Int = {
      gate.close()
      val end = now()
      try
        log.line(
          ujson.write(
            ujson.Obj(
              "event" -> SummaryEvent,
              "schemaVersion" -> SummarySchema,
              "codeVersion" -> CodeVersion,
              "command" -> HeldOutLlmEvaluation.Command,
              "outcome" -> outcome,
              "exitCode" -> code,
              "startedAt" -> started.toString,
              "finishedAt" -> end.toString,
              "durationMs" -> (end.toEpochMilli - started.toEpochMilli).toDouble,
              "provenance" -> ujson.Obj.from(
                (Vector("codeVersion" -> CodeVersion) ++ provenance)
                  .distinctBy(_._1)
                  .map((k, v) => k -> ujson.Str(v))
              ),
              "counters" -> ujson.Obj.from(
                (counters :+ ("modelCallLogLines" -> modelCallLines.get.toDouble))
                  .map((k, v) => k -> ujson.Num(v))
              ),
              "detail" -> detail.fold[ujson.Value](ujson.Null)(ujson.Str(_))
            )
          )
        )
      catch { case NonFatal(_) => () }
      code
    }

    if (args.headOption.forall(_ != HeldOutLlmEvaluation.Command))
      summary(
        "USAGE",
        ExitUsage,
        Some(s"the first argument must be ${HeldOutLlmEvaluation.Command}; $usage")
      )
    else {
      provenance = Vector(
        "evaluationTool" -> HeldOutLlmEvaluation.Version,
        "pinnedConfigSha256" -> HeldOutLlmEvaluation.PinnedConfigSha256,
        "adjudicatorRule" -> AdjudicationProvenance.RuleVersion,
        "callTimeoutRule" -> ErCallTimeout.RuleVersion,
        "deployedRules" -> DeployedRules.RuleVersion
      ) ++ flagValues(args.drop(1))
      val frozen =
        try HeldOutLlmEvaluation.FrozenConfig.bundled
        catch {
          case NonFatal(e) => Left(s"frozen config unreadable (${e.getClass.getSimpleName})")
        }
      (try MinimalEnv.compose(env, ServiceComposition.localConfig(Map.empty))
      catch { case NonFatal(_) => Left(Vector("the configuration could not be composed")) }) match {
        case Left(vs) =>
          summary("CONFIG", ExitConfig, Some("configuration refused: " + vs.mkString("; ")))
        case Right(config) =>
          frozen match {
            case Left(why) => summary("CONFIG", ExitConfig, Some(why))
            case Right(f)  =>
              val problems =
                try configProblems(config, f)
                catch { case NonFatal(_) => Vector("the configuration check failed") }
              if (problems.nonEmpty) summary("CONFIG", ExitConfig, Some(problems.mkString("; ")))
              else {
                // configProblems checked that the budget derives and equals the frozen timeout
                val b = ErCallTimeout.derive(config.models).toOption.get
                provenance ++= Vector(
                  "configSha256" -> f.sha256,
                  "configVersion" -> f.configVersion,
                  "llmProvider" -> config.models.llmProvider,
                  "modelId" -> config.models.anthropic.modelId,
                  "adjudicationCallTimeoutMs" -> b.callTimeoutMs.toString,
                  "requestTimeoutMs" -> b.requestTimeoutMs.toString,
                  "maxRetries" -> b.maxRetries.toString,
                  "maxOutputTokens" -> config.models.maxOutputTokens.toString,
                  "region" -> config.application.region,
                  "environment" -> "MinimalEnv (no storage, queue or endpoint value)",
                  "baseConfiguration" -> "services-local.conf (storage values unused)"
                )
                // review A, F2: every check of the run that needs no provider, BEFORE any client
                // is built or any key is read; a refused or a second run reads no key
                val pre =
                  try precheck(args.drop(1))
                  catch {
                    case NonFatal(e) => Left(s"the precheck failed (${e.getClass.getSimpleName})")
                  }
                pre match {
                  case Left(why) => summary("PRECHECK_REFUSED", ExitRefused, Some(why))
                  case Right(_)  =>
                    val sink = ModelUsageEvents.sink { line =>
                      if (line.contains("\"model_call\"")) modelCallLines.incrementAndGet()
                      gate.line(line)
                    }
                    (try clients(config, sink)
                    catch {
                      case NonFatal(e) => Left(s"clients not built (${e.getClass.getSimpleName})")
                    }) match {
                      case Left(why)    => summary("DEPENDENCY", ExitDependency, Some(why))
                      case Right(built) =>
                        val adapter = new LanguageModelAdjudicator(
                          built.languageModel,
                          callTimeoutMs = Some(b.callTimeoutMs)
                        )
                        val c = adapter.config(AdjudicationConfig.disabled)
                        provenance ++= Vector(
                          "adjudicator" -> adapter.describe,
                          "promptVersion" -> c.promptVersion,
                          "llmClient" -> (Try(adapter.recordedClient).toOption.flatten match {
                            case None                                     => "none"
                            case Some(d) if d == ClientDescriptor.Invalid => "invalid"
                            case Some(d) => Try(ScholarPickler.write(d)).getOrElse("invalid")
                          })
                        )
                        val result =
                          try
                            Right(
                              evaluate(
                                args.drop(1),
                                EvaluationProvider(
                                  adapter,
                                  c.modelVersion,
                                  c.promptVersion,
                                  c.timeoutMillis
                                )
                              )
                            )
                          catch { case NonFatal(e) => Left(e.getClass.getSimpleName) }
                          finally
                            try built.close()
                            catch { case NonFatal(_) => () }
                        counters = Vector(
                          "modelCallsStarted" -> adapter.modelCallsStarted.toDouble,
                          "modelCallsNotStarted" -> adapter.modelCallsNotStarted.toDouble
                        )
                        result match {
                          case Left(cls) =>
                            summary("INTERNAL", ExitInternal, Some(s"the evaluation threw $cls"))
                          case Right(0)    => summary("OK", 0, None)
                          case Right(code) =>
                            summary(
                              "EVALUATION_EXIT",
                              code,
                              Some(
                                s"${HeldOutLlmEvaluation.Command} exited $code (its messages are above)"
                              )
                            )
                        }
                    }
                }
              }
          }
      }
    }
  }
}
