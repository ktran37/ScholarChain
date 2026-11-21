package org.scholarchain.services.batch

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.Instant
import java.time.temporal.ChronoUnit

import scala.util.Try
import scala.util.control.NonFatal

import org.scholarchain.core.{Hashing, ResolutionTask, ScholarPickler}
import org.scholarchain.core.config.ScholarChainConfig
import org.scholarchain.entityresolution.adjudicate.{
  BoundedAdjudicator,
  InMemoryAdjudicationCache,
  PromptV1
}
import org.scholarchain.entityresolution.review.AdjudicationFirewall
import org.scholarchain.entityresolution.run.{InMemoryRun, ResolveEntry, ResolveSource}
import org.scholarchain.rag.llm.{ClientDescriptor, LanguageModel}
import org.scholarchain.services.app.LogSink
import org.scholarchain.services.deployed.DeployedRules
import org.scholarchain.services.er.{
  AdjudicationProvenance,
  ErCallTimeout,
  LanguageModelAdjudicator
}
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.{DataPrefix, S3Layout}

/** `entity-resolution`: the ER resolution and adjudication job (P13B-B6 item 3 and 4,
  * P13B-B6-ER-01) behind the production held-out firewall (professor condition 3; human decision
  * H1: no held-out evaluation in Phase 13b).
  *
  * Arguments: `--snapshot <snapshot>` and `--run-id <Hadoop run ID>` (required; the run ID is a
  * `run-<32 hex>` ID), `--max-pairs <1..10000>` (default 100: the adjudication call budget, capped
  * by the shipped task policies' `llm.maxCalls`), `--max-seconds <1..86400>` (default 3600;
  * enforced by `BatchMain`), and (P15-WO-05) `--max-input-bytes <1..MaxInputBytesCeiling>`
  * (optional: it can only LOWER the input limit, see [[EntityResolutionJob.inputLimit]]).
  *
  * Steps, in order:
  *   1. `AdjudicationFirewall.load()` (the bundled, sha-pinned artifact) through `refusal`, before
  *      any client is built or any input is read: a `Left` (missing or tampered artifact) is
  *      REFUSED, exit 6. The job never reads the split manifest, a label file or a list of HELD_OUT
  *      pairs; it uses the firewall's `refuses` gate only.
  *   2. Input through `ObjectStore` (s3:GetObject, s3:HeadObject read as GetObject): the Phase 4
  *      JSON-lines export of the Hadoop run (`hadoop-jsonl-export`, manifest `jsonl-export-v1`) in
  *      the folder `curated/hadoop/<snapshot>/<run-id>/phase4-jsonl/` of `curatedBucket`
  *      (`S3Layout.curatedHadoopTable`, table `phase4-jsonl`): `export-manifest.json`,
  *      `selected-works.jsonl`, `match-candidates.jsonl` and, when the manifest lists it,
  *      `pair-candidates.jsonl` (coauthor pairs are validated, not resolved: the CLI default). The
  *      files read together (manifest included) are at most the input limit (P15-WO-05,
  *      [[EntityResolutionJob.inputLimit]]: the JVM's maximum heap divided by the measured
  *      `HeapPerInputByte`, lowered by `--max-input-bytes`); every data file is sized by HEAD
  *      before any of them is read, so an export over the limit is refused before its bytes are in
  *      memory. The manifest's `inputRunId` must be `--run-id`, its `datasetSnapshot` `--snapshot`,
  *      and every file read must match the manifest's sha256 and line count. Anything else is
  *      REFUSED with nothing written.
  *   3. `BoundedAdjudicator.firewalled(adapter.config(ResolveEntry.adjudicationConfig(...)),
  *      adapter, cache, firewall)` over the B5 `LanguageModel` (`LanguageModelAdjudicator`, which
  *      keeps the R5-02 prompt and model provenance and refuses a response from another model). The
  *      call budget is `min(policy llm.maxCalls, --max-pairs)`; the cache lives for this run only.
  *      Review P13B-R10-01: with a live provider (`anthropic`, `bedrock`) the per-call timeout is
  *      `ErCallTimeout.derive(models)` (435000 ms at the deployed 120000 ms and 2 retries), not the
  *      policy's 10000 ms, so the client's whole HTTP chain fits and no billed call is abandoned on
  *      the normal path; `--max-seconds` must be at least `minMaxSeconds` (exit 2 otherwise, before
  *      anything is built); and no model call is started once the job was interrupted or when less
  *      than one call's timeout plus `ErCallTimeout.ReserveMs` is left (`LLM_UNAVAILABLE: not
  *      started`, no request sent; review P13B-R11-01), so every started call can end, its
  *      `model_call` lines pass the dispatcher's `GatedLog`, and the reserve remains for resolving
  *      and uploading, before the deadline. The local provider keeps the policy value.
  *   4. `ResolveEntry.runInMemory(..., llmPolicyOverride = true)` (the shipped policies say
  *      `llm.enabled=false`; the override is recorded in the ER manifest). Whole-run policy (ER1
  *      assumption 2): a pair the firewall refuses is skipped for adjudication
  *      (`HELD_OUT_FIREWALL`), recorded in `adjudication/adjudications.jsonl` and the manifest, and
  *      stays UNRESOLVED; the run continues. `admit` is not called, because no pair ID set is given
  *      to this job.
  *   5. Upload of `InMemoryRun.files` to `curated/entity-resolution/<snapshot>/<ER run ID>/`
  *      (`S3Layout.curatedEntityResolution`) with create-only puts (`putIfAbsent`: an identical
  *      object is `Unchanged`, other bytes under an existing key are refused and never
  *      overwritten). `manifest.json` is written last, so a folder without it is incomplete. The ER
  *      run ID is derived by the resolver from the input digest and the configuration (decision
  *      time, adjudicator, firewall descriptor included).
  *
  * Exit: 0 every file uploaded; 3 the task policies do not load; 4 no language model; 5 an upload
  * or input read failed transiently (nothing more is written; the manifest is not written); 6
  * refused (firewall, input, resolver, or an existing key with other bytes).
  *
  * Never reads DynamoDB or S3 Vectors, never calls `VectorIndex.describe`, never lists, never sends
  * to or receives from a queue.
  */
class EntityResolutionJob(
    firewall: () => Either[String, AdjudicationFirewall],
    clock: () => Instant = () => Instant.now(),
    nanos: () => Long = () => System.nanoTime(),
    maxHeapBytes: () => Long = () => Runtime.getRuntime.maxMemory
) extends BatchFamily {
  import EntityResolutionJob.*

  val name = "entity-resolution"
  private val Token = "^[A-Za-z0-9][A-Za-z0-9._:-]{0,127}$".r
  val args: Vector[ArgSpec] = Vector(
    ArgSpec("--snapshot", required = true, pattern = Some(Token)),
    ArgSpec("--run-id", required = true, pattern = Some(Token)),
    ArgSpec("--max-pairs", required = false, range = Some((1L, 10000L)), default = Some("100")),
    BatchArgs.MaxSeconds,
    ArgSpec("--max-input-bytes", required = false, range = Some((1L, MaxInputBytesCeiling)))
  )
  def needsModels: Boolean = true

  def configProblems(config: ScholarChainConfig): Vector[String] = Vector.empty

  /** Review P13B-R7-03: adjudication needs a live language model. */
  override def deployedProblems(config: ScholarChainConfig): Vector[String] =
    DeployedRules.llmProviderProblems(config)

  /** Review P13B-R10-01: with a live provider, `--max-seconds` must hold one adjudication call at
    * its derived timeout plus `ErCallTimeout.ReserveMs`; otherwise exit 2 before anything is built
    * or called.
    */
  override def argumentProblems(
      config: ScholarChainConfig,
      args: Map[String, String]
  ): Vector[String] =
    if (!ErCallTimeout.live(config.models)) Vector.empty
    else
      ErCallTimeout.derive(config.models) match {
        case Left(why) => Vector(why)
        case Right(b)  =>
          val maxSeconds = args.get("--max-seconds").flatMap(_.toLongOption).getOrElse(3600L)
          Option
            .when(maxSeconds < b.minMaxSeconds)(
              s"--max-seconds must be at least ${b.minMaxSeconds} for this model budget: one " +
                s"adjudication call may take up to ${b.callTimeoutMs} ms (${b.requestsPerCall} " +
                s"HTTP requests of up to ${b.requestTimeoutMs} ms, ${ErCallTimeout.RuleVersion}) " +
                s"plus ${ErCallTimeout.ReserveMs} ms for the rest of the run"
            )
            .toVector
      }

  /** The derived per-call budget for a live provider; `None` for the local provider. */
  private def callBudget(config: ScholarChainConfig): Option[ErCallTimeout.Budget] =
    Option
      .when(ErCallTimeout.live(config.models))(ErCallTimeout.derive(config.models).toOption)
      .flatten

  /** The firewall, or a fixed reason; a loader that throws or returns null is a `Left`. */
  private def loadFirewall(): Either[String, AdjudicationFirewall] =
    try
      Option(firewall).map(_()) match {
        case None | Some(null) | Some(Right(null)) => Left("no firewall")
        case Some(other)                           => other
      }
    catch {
      case NonFatal(e) => Left(s"the firewall loader failed (${e.getClass.getSimpleName})")
    }

  /** Step 1: before any client is built or any input is read (`BatchMain.run`). */
  override def refusal: Option[String] = loadFirewall().left.toOption.map(refusedText)

  def staticProvenance(
      config: Option[ScholarChainConfig],
      args: Map[String, String]
  ): Vector[(String, String)] = {
    val snapshot = args.getOrElse("--snapshot", "")
    val runId = args.getOrElse("--run-id", "")
    Vector(
      "snapshot" -> snapshot,
      "runId" -> runId,
      "inputPath" -> config
        .flatMap(c => inputFolder(c, snapshot, runId).toOption)
        .fold(BatchMain.Unresolved)(_.uri),
      "outputPath" -> config
        .flatMap(c => outputRootUri(c, snapshot))
        .fold(BatchMain.Unresolved)(_ + "<er-run-id>/"),
      "ruleVersion" -> AdjudicationProvenance.RuleVersion,
      "jobVersion" -> Version,
      "resolverVersion" -> ResolveEntry.Version
    ) ++ callTimeoutProvenance(config)
  }

  /** The per-call timeout and its rule (review P13B-R10-01): the derived value for a live provider,
    * `policy` for the local provider (the task policies' `timeoutMillis`), `unresolved` without a
    * configuration.
    */
  private def callTimeoutProvenance(config: Option[ScholarChainConfig]): Vector[(String, String)] =
    config match {
      case None =>
        Vector(
          "adjudicationCallTimeoutMs" -> BatchMain.Unresolved,
          "adjudicationCallTimeoutRule" -> BatchMain.Unresolved
        )
      case Some(c) =>
        callBudget(c) match {
          case Some(b) =>
            Vector(
              "adjudicationCallTimeoutMs" -> b.callTimeoutMs.toString,
              "adjudicationCallTimeoutRule" -> ErCallTimeout.RuleVersion
            )
          case None =>
            Vector(
              "adjudicationCallTimeoutMs" -> "policy",
              "adjudicationCallTimeoutRule" -> "policy llm.timeoutMillis (local provider)"
            )
        }
    }

  def run(
      config: ScholarChainConfig,
      args: Map[String, String],
      ports: BatchPorts,
      log: LogSink,
      progress: BatchProgress
  ): FamilyResult = {
    // the job's deadline, from the dispatcher's --max-seconds bound (taken at the start of the run)
    val maxSeconds = args.get("--max-seconds").flatMap(_.toLongOption).getOrElse(3600L)
    val deadlineNanos = nanos() + maxSeconds * 1000000000L
    val snapshot = args("--snapshot")
    val inputRun = args("--run-id")
    val maxPairs = args("--max-pairs").toInt
    loadFirewall() match {
      case Left(why) =>
        FamilyResult(BatchExit.REFUSED, Vector.empty, Vector.empty, Some(refusedText(why)))
      case Right(fw) =>
        ports.languageModel match {
          case None =>
            FamilyResult(
              BatchExit.DEPENDENCY,
              Vector.empty,
              Vector.empty,
              Some("no language model was built for the entity-resolution job")
            )
          case Some(lm) =>
            val limit = inputLimit(
              (try maxHeapBytes()
              catch { case NonFatal(_) => 0L }),
              args.get("--max-input-bytes").flatMap(_.toLongOption)
            )
            readInput(config, ports.objects, snapshot, inputRun, limit) match {
              case Left((exit, why, counters)) =>
                FamilyResult(exit, Vector.empty, counters, Some(why))
              case Right(in) =>
                resolve(config, snapshot, maxPairs, deadlineNanos, fw, lm, in, ports, progress)
            }
        }
    }
  }

  private def resolve(
      config: ScholarChainConfig,
      snapshot: String,
      maxPairs: Int,
      deadlineNanos: Long,
      fw: AdjudicationFirewall,
      lm: LanguageModel,
      in: Input,
      ports: BatchPorts,
      progress: BatchProgress
  ): FamilyResult =
    ResolveEntry.policyLlm match {
      case Left(_) =>
        FamilyResult(
          BatchExit.CONFIG,
          in.provenance,
          in.counters,
          Some("the entity-resolution task policies did not load")
        )
      case Right(llm) =>
        // review P13B-R10-01: a live provider's per-call timeout is derived from the model budget
        // (argumentProblems already refused a --max-seconds that cannot hold one such call)
        val callBudgetOf = callBudget(config)
        val jobThread = Thread.currentThread()
        val stopping = new java.util.concurrent.atomic.AtomicBoolean(false)
        // asked on the adjudicator's thread right before each model call: no call is started once
        // the job was interrupted (--max-seconds passed), nor when less than one call's timeout
        // plus the reserve for resolving and uploading is left (review P13B-R11-01), so every
        // started call can end, be logged, and leave time for the manifest, before the deadline
        def admit(): Option[String] =
          if (stopping.get || jobThread.isInterrupted) {
            stopping.set(true); Some("the job is stopping (--max-seconds)")
          } else
            callBudgetOf.flatMap { b =>
              val leftMs = (deadlineNanos - nanos()) / 1000000L
              val needMs = b.callTimeoutMs.toLong + ErCallTimeout.ReserveMs
              Option.when(leftMs < needMs)(
                s"$leftMs ms of job time left, one call may take ${b.callTimeoutMs} ms plus " +
                  s"${ErCallTimeout.ReserveMs} ms reserved for the rest of the run"
              )
            }
        val adapter = new LanguageModelAdjudicator(
          lm,
          callTimeoutMs = callBudgetOf.map(_.callTimeoutMs),
          admit = () => admit()
        )
        val base = ResolveEntry.adjudicationConfig(llm, modelVersion = "", PromptV1.Version)
        val budget = math.max(1, math.min(base.maxCalls, maxPairs))
        val cfg = adapter.config(base.copy(maxCalls = budget))
        val adj = BoundedAdjudicator.firewalled(cfg, adapter, new InMemoryAdjudicationCache, fw)
        // the live counters, read by the dispatcher if the run times out (review P13B-R7-04)
        progress.report(() =>
          Vector(
            "adjudicationProviderCalls" -> adj.callCount.toDouble,
            "adjudicationModelCallsStarted" -> adapter.modelCallsStarted.toDouble,
            "adjudicationCallsNotStarted" -> adapter.modelCallsNotStarted.toDouble
          )
        )
        val decidedAt = clock().truncatedTo(ChronoUnit.SECONDS).toString
        val runProvenance = in.provenance ++ Vector(
          "decidedAt" -> decidedAt,
          "llmPolicyOverride" -> "true",
          "adjudicator" -> adj.describe,
          "modelVersion" -> cfg.modelVersion,
          "promptVersion" -> cfg.promptVersion,
          "llmClient" -> clientText(adapter),
          "firewall" -> fw.descriptor,
          "firewallSplitVersion" -> fw.splitVersion
        ) ++ callTimeoutProvenance(Some(config))
        // the worst case of this run's model use (for the cost ledger and the gate record):
        // every counted call sends at most requestsPerCall HTTP requests, each with at most
        // the smaller of the adapter's request budget and models.maxOutputTokens output tokens
        val requestsPerCall = callBudgetOf.fold(1)(_.requestsPerCall)
        val outputPerRequest =
          math.max(1, math.min(adapter.requestMaxOutputTokens, config.models.maxOutputTokens))
        val budgetCounters = Vector(
          "maxPairs" -> maxPairs.toDouble,
          "adjudicationCallBudget" -> budget.toDouble,
          "adjudicationCallTimeoutMs" -> cfg.timeoutMillis.toDouble,
          "adjudicationRequestsPerCall" -> requestsPerCall.toDouble,
          "adjudicationMaxOutputTokensPerRequest" -> outputPerRequest.toDouble,
          "adjudicationWorstCaseRequests" -> (budget.toLong * requestsPerCall).toDouble,
          "adjudicationWorstCaseOutputTokens" ->
            (budget.toLong * requestsPerCall * outputPerRequest).toDouble,
          "firewallPairs" -> fw.pairCount.toDouble,
          "firewallHeldOutPairs" -> fw.heldOutCount.toDouble
        )
        def adjCounters: Vector[(String, Double)] = {
          val counts = adj.counts
          Vector(
            "adjudicationProviderCalls" -> adj.callCount.toDouble,
            "adjudicationModelCallsStarted" -> adapter.modelCallsStarted.toDouble,
            "adjudicationCallsNotStarted" -> adapter.modelCallsNotStarted.toDouble,
            "pairsSkippedHeldOutFirewall" ->
              counts.getOrElse(BoundedAdjudicator.HeldOutFirewallCode, 0L).toDouble
          ) ++ counts.toVector.sorted.map((k, v) => s"llm.$k" -> v.toDouble)
        }
        try {
          val result = ResolveEntry.runInMemory(
            ResolveSource.Phase4(
              in.works,
              in.candidates,
              in.pairs,
              includeCoauthorPairs = false,
              in.name
            ),
            decidedAt,
            Some(adj),
            llmPolicyOverride = true
          )
          result match {
            case Left(why) =>
              FamilyResult(
                BatchExit.REFUSED,
                runProvenance,
                in.counters ++ budgetCounters ++ adjCounters,
                Some(s"the resolver refused the run: ${why.take(300)}")
              )
            case Right(r) =>
              val (exit, outFolder, upload, detail) = uploadRun(config, snapshot, r, in, ports)
              FamilyResult(
                exit,
                runProvenance ++ Vector(
                  "erRunId" -> r.runId,
                  "erManifestSha256" -> r.manifestSha256,
                  "outputPath" -> outFolder
                ),
                in.counters ++ budgetCounters ++ adjCounters ++ outputCounters(r) ++ upload,
                detail
              )
          }
        } finally adj.close()
    }

  private def outputCounters(r: InMemoryRun): Vector[(String, Double)] = {
    val o = r.output
    Vector(
      "decisions" -> o.decisions.size.toDouble,
      "canonicalLinks" -> o.links.size.toDouble,
      "reviewItems" -> o.reviewItems.size.toDouble,
      "invalidInputs" -> o.invalid.size.toDouble,
      "overflowPairs" -> o.overflow.size.toDouble,
      "unattributedInvalid" -> o.unattributedInvalid.toDouble
    ) ++ ResolutionTask.values.toVector.flatMap { t =>
      o.counters.get(t).toVector.flatMap { c =>
        Vector(
          "input" -> c.input,
          "accepted" -> c.accepted,
          "rejected" -> c.rejected,
          "unresolved" -> c.unresolved,
          "conflict" -> c.conflict,
          "overflow" -> c.overflow,
          "invalid" -> c.invalid
        ).map((k, v) => s"$t.$k" -> v.toDouble)
      }
    }
  }

  /** Step 5: create-only puts, `manifest.json` last; stops at the first failure. */
  private def uploadRun(
      config: ScholarChainConfig,
      snapshot: String,
      r: InMemoryRun,
      in: Input,
      ports: BatchPorts
  ): (BatchExit, String, Vector[(String, Double)], Option[String]) = {
    val folder = S3Layout
      .curatedEntityResolutionRun(config.storage, snapshot, r.runId)
      .fold(_ => BatchMain.Unresolved, _.uri)
    val ordered =
      r.files.filterNot(_.path == ManifestFile) ++ r.files.filter(_.path == ManifestFile)
    var created = 0L
    var unchanged = 0L
    var bytes = 0L
    def counters(failures: Long) = Vector(
      "outputFiles" -> r.files.size.toDouble,
      "objectsCreated" -> created.toDouble,
      "objectsUnchanged" -> unchanged.toDouble,
      "outputBytesWritten" -> bytes.toDouble,
      "uploadFailures" -> failures.toDouble
    )
    val failure: Option[(BatchExit, String)] = ordered.iterator
      .map { f =>
        // a run past --max-seconds (the dispatcher interrupts this thread) writes nothing more
        if (Thread.currentThread().isInterrupted)
          Left((BatchExit.INCOMPLETE, s"interrupted before ${f.path}"))
        else
          S3Layout
            .curatedEntityResolution(config.storage, snapshot, r.runId, f.path)
            .left
            .map(_ => (BatchExit.REFUSED, s"output refused: ${f.path} is not a valid key"))
            .flatMap { key =>
              val meta = ObjectMeta(
                sha256 = sha256Text(f.bytes),
                length = f.bytes.length.toLong,
                sourceRef = Some(in.folder),
                runId = Some(r.runId),
                schemaVersion = None
              )
              (try ports.objects.putIfAbsent(key, f.bytes, meta)
              catch {
                case NonFatal(e) =>
                  Left(StorageError.Transient("putIfAbsent", e.getClass.getSimpleName))
              }) match {
                case Right(PutOutcome.Created) =>
                  created += 1; bytes += f.bytes.length; Right(())
                case Right(PutOutcome.Unchanged)           => unchanged += 1; Right(())
                case Left(_: StorageError.ConditionFailed) =>
                  Left(
                    (
                      BatchExit.REFUSED,
                      s"output refused: ${f.path} exists with other bytes (nothing overwritten)"
                    )
                  )
                case Left(_: StorageError.Transient) =>
                  Left((BatchExit.INCOMPLETE, s"upload failed transiently at ${f.path}"))
                case Left(e) =>
                  Left(
                    (
                      BatchExit.INCOMPLETE,
                      s"upload failed at ${f.path} (${e.getClass.getSimpleName})"
                    )
                  )
              }
            }
      }
      .collectFirst { case Left(x) => x }
    failure match {
      case None              => (BatchExit.OK, folder, counters(0), None)
      case Some((exit, why)) =>
        (exit, folder, counters(1), Some(s"$why; manifest.json not written by this run"))
    }
  }

  /** Step 2 (P15-WO-05): the manifest (HEAD, then GET), then a HEAD of every data file the job
    * reads (refused when one is not listed or missing, or when the sized files together exceed
    * `limit.bytes`), and only then the reads, in order, each checked against the running total, the
    * manifest's sha256 and its line count. Each file's bytes are decoded and dropped before the
    * next file is read, so nothing past the limit is read into memory.
    */
  private def readInput(
      config: ScholarChainConfig,
      objects: ObjectStore,
      snapshot: String,
      inputRun: String,
      limit: InputLimit
  ): Either[(BatchExit, String, Vector[(String, Double)]), Input] = {
    type Failure = (BatchExit, String, Vector[(String, Double)])
    var inputBytes = 0L
    var sized = 0L
    def counters =
      Vector("inputBytesRead" -> inputBytes.toDouble, "inputBytesSized" -> sized.toDouble) ++
        limit.counters
    def refused(why: String): Failure = (BatchExit.REFUSED, s"input refused: $why", counters)
    def over(file: String): Failure =
      refused(
        s"the export files read come to more than the input limit of ${limit.bytes} bytes " +
          s"(reached at $file; ${limit.rule})"
      )
    def storage(file: String)(e: StorageError): Failure = e match {
      case _: StorageError.NotFound  => refused(s"$file is missing")
      case _: StorageError.Transient =>
        (BatchExit.INCOMPLETE, s"input read failed transiently at $file", counters)
      case other => refused(s"$file could not be read (${other.getClass.getSimpleName})")
    }
    def keyOf(folder: ObjectKey, file: String): Either[Failure, ObjectKey] =
      ObjectKey.of(folder.bucket, folder.key + file).left.map(_ => refused(s"$file is not a key"))
    // HEAD: the object's length joins the sized total; over the limit is refused here, before any
    // data file is read
    def size(key: ObjectKey, file: String): Either[Failure, Unit] =
      (try objects.head(key)
      catch {
        case NonFatal(e) => Left(StorageError.Transient("head", e.getClass.getSimpleName))
      }) match {
        case Left(e)        => Left(storage(file)(e))
        case Right(None)    => Left(refused(s"$file is missing"))
        case Right(Some(m)) =>
          sized += math.max(0L, m.length)
          Either.cond(sized <= limit.bytes, (), over(file))
      }
    // GET: a body that takes the read total over the limit is refused (the object may have grown
    // after its HEAD)
    def get(key: ObjectKey, file: String): Either[Failure, Array[Byte]] =
      (try objects.get(key)
      catch {
        case NonFatal(e) => Left(StorageError.Transient("get", e.getClass.getSimpleName))
      }) match {
        case Left(e)                                               => Left(storage(file)(e))
        case Right(o) if inputBytes + o.bytes.length > limit.bytes => Left(over(file))
        case Right(o) => inputBytes += o.bytes.length; Right(o.bytes)
      }
    def text(key: ObjectKey, file: String, sha: String, lines: Long): Either[Failure, String] =
      get(key, file).flatMap { b =>
        if (hex(b) != sha) Left(refused(s"$file does not match the export manifest sha256"))
        else if (b.count(_ == '\n'.toByte).toLong != lines)
          Left(refused(s"$file does not have the line count of the export manifest"))
        else Right(new String(b, StandardCharsets.UTF_8))
      }
    def each[A, B](xs: Vector[A])(f: A => Either[Failure, B]): Either[Failure, Vector[B]] =
      xs.foldLeft[Either[Failure, Vector[B]]](Right(Vector.empty))((acc, x) =>
        acc.flatMap(bs => f(x).map(bs :+ _))
      )
    for {
      folder <- inputFolder(config, snapshot, inputRun).left.map(_ =>
        (BatchExit.CONFIG, "the input folder is not a valid key (--snapshot, --run-id)", counters)
      )
      manifestKey <- keyOf(folder, ExportManifestFile)
      _ <- size(manifestKey, ExportManifestFile)
      manifestBytes <- get(manifestKey, ExportManifestFile)
      manifest <- parseManifest(manifestBytes, snapshot, inputRun).left.map(refused)
      wanted = Vector(WorksFile, CandidatesFile) ++
        Option.when(manifest.files.contains(PairsFile))(PairsFile)
      listed <- each(wanted)(f =>
        manifest.files
          .get(f)
          .map((sha, lines) => (f, sha, lines))
          .toRight(refused(s"the export manifest does not list $f"))
      )
      keyed <- each(listed)((f, sha, lines) => keyOf(folder, f).map(k => (f, k, sha, lines)))
      _ <- each(keyed)((f, k, _, _) => size(k, f))
      texts <- each(keyed)((f, k, sha, lines) => text(k, f, sha, lines))
    } yield {
      val works = texts(0)
      val candidates = texts(1)
      val pairs = texts.lift(2)
      val uri = (f: String) => s"${folder.uri}$f"
      Input(
        folder = folder.uri,
        works = works,
        candidates = candidates,
        pairs = pairs,
        name =
          s"phase4:${uri(WorksFile)};${uri(CandidatesFile)};${pairs.fold("-")(_ => uri(PairsFile))}",
        provenance = Vector(
          "sourceDataset" -> s"hadoop phase-4 JSON-lines export (${manifest.exportVersion})",
          "sourceVersion" -> manifest.datasetSnapshot,
          "inputRunId" -> manifest.inputRunId,
          "inputRunManifestSha256" -> manifest.inputRunManifestSha256,
          "exportManifestSha256" -> sha256Text(manifestBytes),
          "inputPath" -> folder.uri,
          "inputLimitRule" -> limit.rule
        ),
        counters = Vector(
          "inputBytesRead" -> inputBytes.toDouble,
          "inputBytesSized" -> sized.toDouble,
          "inputWorkLines" -> manifest.files(WorksFile)._2.toDouble,
          "inputCandidateLines" -> manifest.files(CandidatesFile)._2.toDouble,
          "inputPairLines" -> pairs.fold(0.0)(_ => manifest.files(PairsFile)._2.toDouble)
        ) ++ limit.counters
      )
    }
  }
}

/** The task's `entity-resolution` family: the bundled production firewall and the wall clock. */
object EntityResolutionFamily extends EntityResolutionJob(() => AdjudicationFirewall.load())

object EntityResolutionJob {

  /** `/2` (P13B-B6-REPAIR-02): the live per-call timeout derived from the model budget
    * (`ErCallTimeout`), the `--max-seconds` check against it, the admission check (no call started
    * once the job is stopping or too little time is left), the worst-case request and output-token
    * counters, and `llmClient` = `invalid` for a non-local model without a descriptor (R10-04).
    *
    * `/3` (P13B-B6-REPAIR-03, review P13B-R11-01): the admission check starts a model call only
    * when at least one call's derived timeout plus `ErCallTimeout.ReserveMs` of job time is left,
    * so a call started near the end still leaves the reserve for resolving and uploading
    * (`manifest.json` is written before the deadline).
    *
    * `/4` (P15-WO-05): the fixed 64 MiB per-object input cap is replaced by one limit on the files
    * read together, derived from the JVM's maximum heap (`inputLimit`, `LimitRuleVersion`) and
    * checked by HEAD before any data file is read. Matching, thresholds, adjudication, the firewall
    * and the call budget are unchanged.
    */
  val Version: String = "services-er-job/4"

  /** The run manifest's `llmClient` (review P13B-R10-04): `none` only for the local model without a
    * descriptor; `invalid` for `ClientDescriptor.Invalid` (a descriptor that is not valid, a client
    * that throws, or a non-local model that reports none); otherwise the descriptor's JSON.
    */
  private[batch] def clientText(adapter: LanguageModelAdjudicator): String =
    Try(adapter.recordedClient).toOption.flatten match {
      case None                                     => "none"
      case Some(d) if d == ClientDescriptor.Invalid => "invalid"
      case Some(d) => Try(ScholarPickler.write(d)).getOrElse("invalid")
    }

  /** The folder table of the Phase 4 JSON-lines export under `curated/hadoop/<snapshot>/<run>/`. */
  val InputTable: String = "phase4-jsonl"
  val ExportManifestFile: String = "export-manifest.json"
  val ExportManifestSchema: String = "jsonl-export-v1"
  val WorksFile: String = "selected-works.jsonl"
  val CandidatesFile: String = "match-candidates.jsonl"
  val PairsFile: String = "pair-candidates.jsonl"
  val ManifestFile: String = "manifest.json"

  /** The heap the in-memory resolver path needs per byte of input read (P15-WO-05), with margin.
    * `ResolveEntry.runInMemory` (entity-resolution) takes the three files as whole strings and
    * parses every line into core records before it resolves, so the job's peak heap grows with the
    * input. Measured by `ErHeapProbe` (services tests) on synthetic Phase 4 exports shaped like the
    * 2026-11-20 sample export, in a child JVM with the task's flags (`-Xmx1536m`, 75 % of the 2048
    * MiB task, `-XX:+UseSerialGC`, one CPU); the measurement and the margin are in the P15-WO-05
    * report. `EntityResolutionHeapSpec` re-checks the rule at a smaller heap.
    *
    * Measured 2026-11-20 (P15-WO-05a item 1; raw `ErHeapProbe sweep` lines filed under
    * `docs/agent-runs/phase-15/verification/er-heap-sweep/`), sample mix, the largest size that
    * resolved and the smallest that ended in `OutOfMemoryError` at each heap, as heap bytes per
    * input byte (max heap / input bytes):
    *   - `-Xmx256m` (max heap 259,522,560): 36,167,551 resolved, 40,189,465 OOM: 6.46 to 7.18;
    *   - `-Xmx768m` (778,502,144): 120,740,817 resolved, 128,807,678 OOM: 6.04 to 6.45;
    *   - `-Xmx1536m` (1,556,938,752; the 2 GB task): 241,744,089 resolved, 253,844,711 OOM: 6.13 to
    *     6.44;
    *   - `-Xmx6144m` (6,227,755,008; the 8 GB task, P15-WO-09): every size up to 1,065,320,323
    *     resolved (5.85; no OOM point measured), the ER policy's `maxPairs` (100,000 per task)
    *     capping the decisions above about 66,700 works.
    *
    * The need per byte rises at small heaps (a fixed overhead) and falls once the decision cap is
    * reached; the need measured is at most 7.18 (at 256 MiB), so 8 keeps at least an 11 % margin at
    * every heap measured (24 % at 1536 MiB). (The P15-WO-05 text said 5.5 to 6.4: that came from
    * the 30,000 / 35,000-work pair at 1536 MiB only.) 8 gives 194.6 MB on the 2 GB task and 778.5
    * MB on the 8 GB task.
    *
    * Mix assumption (P15-WO-05a item 2). The sample mix is the 2026-11-20 sample export's shape:
    * 1.5 researcher-mention candidates per work, blocks of 2, about 20 % of the input bytes in
    * `match-candidates.jsonl`. The need grows with the decisions more than with the bytes (an
    * estimate from the two 1536 MiB brackets: about 25 KB of heap per adjudicated candidate plus
    * 1.7 per input byte). The `candidate-heavy` probe mix (8 candidates per work, blocks of 8, 57 %
    * of the bytes in candidates) needs 13.0 to 17.3 per byte at 1536 MiB (89,809,764 resolved,
    * 119,764,250 OOM): on the 2 GB task the limit does NOT protect such an export, which ends in
    * `OutOfMemoryError` (exit 3) below the limit instead of the refusal. On the 8 GB task the
    * decision cap bounds that cost: 780,024,063 bytes (just over the 778.5 MB limit) and
    * 870,067,727 bytes of the heavy mix resolved at `-Xmx6144m`. Not measured: `WORK` candidates (a
    * second task with its own 100,000 cap; by the estimate both tasks at their caps with an input
    * at the limit need about the whole 6.2 GB heap), a raised `maxPairs`, real (not synthetic)
    * data. The probe abstains at once and counts and drops the job's puts (the output bytes are
    * built in memory first, so they are in the measured peak).
    */
  val HeapPerInputByte: Long = 8L

  /** The absolute ceiling of the input limit: an object is read into one byte array, whose length
    * is at most `Int.MaxValue` less a few header words.
    */
  val MaxInputBytesCeiling: Long = Int.MaxValue.toLong - 8L

  /** The input limit in force (P15-WO-05): `maxHeapBytes / HeapPerInputByte`, at most
    * `MaxInputBytesCeiling`, lowered (never raised) by `--max-input-bytes`. A heap the JVM does not
    * report (0 or less) gives limit 0, so every input is refused, never guessed.
    */
  final case class InputLimit(bytes: Long, maxHeapBytes: Long, argument: Option[Long]) {
    def rule: String =
      s"$LimitRuleVersion: max heap $maxHeapBytes bytes / $HeapPerInputByte" +
        argument.fold("")(a => s", lowered by --max-input-bytes $a")
    def counters: Vector[(String, Double)] = Vector(
      "inputLimitBytes" -> bytes.toDouble,
      "inputLimitMaxHeapBytes" -> maxHeapBytes.toDouble
    )
  }

  val LimitRuleVersion: String = "services-er-input-limit/1"

  def inputLimit(maxHeapBytes: Long, argument: Option[Long]): InputLimit = {
    val fromHeap =
      if (maxHeapBytes <= 0L) 0L
      else math.min(MaxInputBytesCeiling, maxHeapBytes / HeapPerInputByte)
    InputLimit(argument.fold(fromHeap)(a => math.min(a, fromHeap)), maxHeapBytes, argument)
  }

  /** The IAM actions the job needs (for infra-engineer's entity-resolution task role), with their
    * resources. Nothing else: no DynamoDB, no S3 Vectors (no `GetIndex`), no SQS, no Neptune.
    */
  val IamActions: Vector[(String, String)] = Vector(
    "s3:GetObject" -> ("curatedBucket curated/hadoop/* (the export: GetObject and HeadObject) and " +
      "curated/entity-resolution/* (the storage adapter reads the stored sha256 after a 412 on a " +
      "create-only put)"),
    "s3:PutObject" -> "curatedBucket curated/entity-resolution/* (create-only, If-None-Match: *)",
    "s3:ListBucket" -> ("curatedBucket, prefixes curated/hadoop/* and curated/entity-resolution/* " +
      "(the job never lists; without it S3 answers 403 instead of 404 for a missing input key)"),
    "secretsmanager:GetSecretValue" ->
      "the Anthropic key (secrets.anthropicApiKeySecretId) only, read once when the clients are built",
    "bedrock:InvokeModel" -> "only when models.llmProvider is bedrock: the configured model ID"
  )

  def refusedText(why: String): String =
    "refused: the entity-resolution held-out firewall did not load, so no pair may be adjudicated " +
      s"(${Option(why).getOrElse("").take(300)})"

  /** `curated/hadoop/<snapshot>/<run-id>/phase4-jsonl/` in `curatedBucket`. */
  def inputFolder(
      config: ScholarChainConfig,
      snapshot: String,
      runId: String
  ): Either[StorageError, ObjectKey] =
    S3Layout.curatedHadoopTable(config.storage, snapshot, runId, InputTable)

  /** `s3://<curatedBucket>/curated/entity-resolution/<snapshot>/`, the parent of every ER run. */
  def outputRootUri(config: ScholarChainConfig, snapshot: String): Option[String] =
    S3Layout
      .segment(snapshot)
      .toOption
      .map(s =>
        s"s3://${S3Layout.bucketFor(DataPrefix.Curated, config.storage)}/curated/entity-resolution/$s/"
      )

  private[batch] final case class ExportManifest(
      exportVersion: String,
      inputRunId: String,
      inputRunManifestSha256: String,
      datasetSnapshot: String,
      files: Map[String, (String, Long)]
  )

  private[batch] final case class Input(
      folder: String,
      works: String,
      candidates: String,
      pairs: Option[String],
      name: String,
      provenance: Vector[(String, String)],
      counters: Vector[(String, Double)]
  )

  private val Hex64 = "^[0-9a-f]{64}$".r

  /** The export manifest (`jsonl-export-v1`, `Phase4JsonlExport`), checked against the arguments.
    * Messages are fixed texts (no value from the file).
    */
  private[batch] def parseManifest(
      bytes: Array[Byte],
      snapshot: String,
      inputRun: String
  ): Either[String, ExportManifest] =
    Try(ujson.read(new String(bytes, StandardCharsets.UTF_8))).toOption.flatMap(_.objOpt) match {
      case None    => Left("the export manifest is not a JSON object")
      case Some(o) =>
        def str(k: String) = o.get(k).flatMap(_.strOpt)
        val files = o
          .get("files")
          .flatMap(_.arrOpt)
          .map(_.toVector.flatMap { f =>
            for {
              fo <- f.objOpt
              name <- fo.get("file").flatMap(_.strOpt)
              sha <- fo.get("sha256").flatMap(_.strOpt).filter(Hex64.matches)
              lines <- fo.get("lines").flatMap(_.numOpt).filter(n => n >= 0 && n.isWhole)
            } yield name -> (sha, lines.toLong)
          })
        if (!str("exportManifestSchemaVersion").contains(ExportManifestSchema))
          Left(s"the export manifest is not $ExportManifestSchema")
        else if (!str("inputRunId").contains(inputRun))
          Left("the export manifest's inputRunId is not --run-id")
        else if (!str("datasetSnapshot").contains(snapshot))
          Left("the export manifest's datasetSnapshot is not --snapshot")
        else
          files match {
            case None => Left("the export manifest has no files list")
            case Some(fs) if fs.map(_._1).distinct.size != fs.size =>
              Left("the export manifest lists a file twice")
            case Some(fs) =>
              Right(
                ExportManifest(
                  str("exportVersion").getOrElse("unknown"),
                  inputRun,
                  str("inputRunManifestSha256").getOrElse("unknown"),
                  snapshot,
                  fs.toMap
                )
              )
          }
    }

  private def hex(b: Array[Byte]): String =
    Hashing.hex(MessageDigest.getInstance("SHA-256").digest(b))

  /** `sha256:` and the hex sha256 of the bytes (the `ObjectMeta.sha256` form). */
  private def sha256Text(b: Array[Byte]): String = "sha256:" + hex(b)
}
