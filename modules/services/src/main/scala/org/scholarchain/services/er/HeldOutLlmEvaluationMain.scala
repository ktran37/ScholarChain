package org.scholarchain.services.er

import java.nio.file.Paths
import java.time.Instant

import scala.util.Try
import scala.util.control.NonFatal

import org.scholarchain.core.ScholarPickler
import org.scholarchain.core.config.{ConfigLoader, ModelsConfig, ScholarChainConfig}
import org.scholarchain.entityresolution.adjudicate.AdjudicationConfig
import org.scholarchain.entityresolution.review.{EvaluationProvider, HeldOutLlmEvaluation}
import org.scholarchain.rag.clients.ModelCallSink
import org.scholarchain.rag.llm.{ClientDescriptor, LanguageModel}
import org.scholarchain.rag.runtime.Prompts
import org.scholarchain.services.app.LogSink
import org.scholarchain.services.batch.GatedLog
import org.scholarchain.services.deployed.{Access, DeployedRules, ProcessClients}
import org.scholarchain.services.observe.ModelUsageEvents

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
  *   1. Configuration from the `SCHOLARCHAIN_*` environment only (`ConfigLoader.fromEnvironment`,
  *      as the batch dispatcher loads it), then the deployed refusals (`DeployedRules.problems`)
  *      and this entry's own (exit 3, before any client is built or any key is read):
  *      `models.llmProvider` must be `anthropic`; `models.anthropic.modelId` must be the frozen
  *      model (`claude-haiku-5-5`); `secrets.anthropicApiKeySecretId` must be set;
  *      `models.embeddingProvider` must be `local`, so the Anthropic key is the ONLY key read (the
  *      Voyage key is never read; the Phase 15 entity-resolution task ran the same way); the call
  *      timeout derived by `ErCallTimeout` and the adapter's prompt version must equal the frozen
  *      config's. A frozen config that does not load is refused the same way.
  *   1. `HeldOutLlmEvaluation.precheck(args.drop(1))` (review A, F2): every check of the run that
  *      needs no provider (the flags, the FROZEN split, the approval record with its exact line,
  *      committed and unchanged, the claim, the out-dir, the config pin, the queue, the HELD_OUT
  *      count, the policies and a rule-only in-memory run). A Left is exit 1 with its message, with
  *      no client built and no key read; so a refused or a second run never reads the key.
  *   1. The clients: `ProcessClients.build(config, Access.Deployed, sink, withModels = true)`, the
  *      factory of the batch dispatcher (rag `ModelClients.deployed` over the storage secret
  *      reader; the key is read once from Secrets Manager into a `Redacted` inside the client and
  *      is never printed, logged or stored). A failure is exit 4.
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
  * approval-root anchor (`StratifiedSplit.ApprovalRoot.production`) refuses the run (exit 1).
  */
object HeldOutLlmEvaluationMain {

  /** `/2` (review A): `HeldOutLlmEvaluation.precheck` runs before any client is built or any key is
    * read (F2); the command line sets `bgCopyClasspath := false` (F1).
    */
  val CodeVersion: String = "services-er-held-out-llm-main/2"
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
      "(from the repository root; without the setting the approval-root anchor refuses the run)"

  /** The model clients of one run: the language model and how to close every client. */
  final case class Built(languageModel: LanguageModel, close: () => Unit)

  /** Builds the clients of `config`; every model HTTP request is recorded through `sink`. */
  type Clients = (ScholarChainConfig, ModelCallSink) => Either[String, Built]

  /** The evaluation entry (`HeldOutLlmEvaluation.run` in `main`). */
  type Evaluate = (Vector[String], EvaluationProvider) => Int

  /** The provider-free checks of the run (`HeldOutLlmEvaluation.precheck` in `main`; review A, F2).
    */
  type Precheck = Vector[String] => Either[String, Unit]

  /** The deployed clients: the batch dispatcher's factory (storage `LiveClients.deployed` for the
    * Secrets Manager reader, rag `ModelClients.deployed`). Refused while a test framework is on the
    * class path (both factories), so no test reaches AWS or Anthropic through it.
    */
  val deployedClients: Clients = (config, sink) =>
    ProcessClients.build(config, Access.Deployed, sink, withModels = true).flatMap { c =>
      c.models match {
        case Some(m) => Right(Built(m.languageModel, () => c.close()))
        case None    => c.close(); Left("model clients not built")
      }
    }

  def main(args: Array[String]): Unit =
    sys.exit(run(args.toVector, sys.env, LogSink.stderr))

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
      (try ConfigLoader.fromEnvironment(env).left.map(_.take(5).map(v => s"${v.path} ${v.code}"))
      catch { case NonFatal(_) => Left(Vector("the configuration loader failed")) }) match {
        case Left(vs) =>
          summary("CONFIG", ExitConfig, Some("configuration invalid: " + vs.mkString("; ")))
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
                  "maxRetries" -> b.maxRetries.toString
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
