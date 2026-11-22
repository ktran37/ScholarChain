package org.scholarchain.services.batch

import java.time.Instant
import java.util.UUID
import java.util.concurrent.{Callable, Executors, TimeUnit, TimeoutException}
import java.util.concurrent.atomic.AtomicLong

import scala.util.control.NonFatal

import org.scholarchain.core.config.{ConfigLoader, ScholarChainConfig}
import org.scholarchain.rag.embedding.{BatchEmbedder, TemplateRenderer}
import org.scholarchain.rag.llm.LanguageModel
import org.scholarchain.rag.worker.{EmbeddingWorker, EmbeddingWorkerLimits, EmbeddingWorkerReport}
import org.scholarchain.services.app.LogSink
import org.scholarchain.services.deployed.{Access, DeployedRules, ProcessClients}
import org.scholarchain.services.observe.{LoggedVectorIndex, ModelUsageEvents, VectorCallEvent}
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.{S3Layout, VectorIndexes}
import org.scholarchain.storage.load.*

/** The exit codes of `BatchMain` (one per failure class; the summary line repeats the class). */
enum BatchExit(val code: Int) {

  /** The run finished and reported success. */
  case OK extends BatchExit(0)

  /** Usage: no or unknown family, a `-` in the family position, unknown, repeated, missing or
    * out-of-range arguments, more than `BatchMain.MaxArgs` arguments, or an argument the loaded
    * configuration rules out (`BatchFamily.argumentProblems`: an `entity-resolution`
    * `--max-seconds` below `ErCallTimeout.Budget.minMaxSeconds`). Nothing was read or built.
    */
  case USAGE extends BatchExit(2)

  /** Configuration: the `SCHOLARCHAIN_*` environment does not load, a deployed refusal
    * (`DeployedRules`), or a value the family needs is not configured. No client was built.
    */
  case CONFIG extends BatchExit(3)

  /** A dependency could not be built (for example a key not readable from Secrets Manager). */
  case DEPENDENCY extends BatchExit(4)

  /** The run ended incomplete or with failed items (loader PARTIAL, worker failures); a later run
    * resumes or retries them.
    */
  case INCOMPLETE extends BatchExit(5)

  /** The run was refused by a safety rule: the loader refused the run (nothing written); the
    * entity-resolution held-out firewall did not load (checked before any client is built or any
    * input is read); the entity-resolution input is missing, too large or does not match its export
    * manifest, or the resolver refused it (nothing written); or an output key already holds other
    * bytes (nothing overwritten).
    */
  case REFUSED extends BatchExit(6)

  /** `--max-seconds` passed before the run finished (the process exits; leases and visibility
    * timeouts let a later run resume).
    */
  case TIMEOUT extends BatchExit(7)

  /** An unexpected failure inside the run (no stack trace is printed). */
  case INTERNAL extends BatchExit(8)
}

/** The ports a batch family runs over (live in the task; in-memory or stubbed in tests).
  * `languageModel` is the configured language model (rag `ModelClients.languageModel`) when the
  * family needs the model clients; the `entity-resolution` job adjudicates through it.
  */
final case class BatchPorts(
    objects: ObjectStore,
    keyValues: KeyValueStore,
    vectors: VectorIndex,
    bulkLoader: GraphBulkLoader,
    queue: MessageQueue,
    documentEmbedder: Option[Embedder & BatchEmbedder],
    close: () => Unit = () => (),
    languageModel: Option[LanguageModel] = None
)

/** What a family run reports for the summary line. */
final case class FamilyResult(
    exit: BatchExit,
    provenance: Vector[(String, String)],
    counters: Vector[(String, Double)],
    detail: Option[String] = None
)

/** One argument of a family: `--name <value>`. */
final case class ArgSpec(
    name: String,
    required: Boolean,
    pattern: Option[scala.util.matching.Regex] = None,
    range: Option[(Long, Long)] = None,
    default: Option[String] = None
)

/** One batch family behind the dispatcher. */
trait BatchFamily {
  def name: String
  def args: Vector[ArgSpec]

  /** Configuration needs checked before any client is built (fixed texts naming keys). */
  def configProblems(config: ScholarChainConfig): Vector[String]

  /** What the family needs beyond `DeployedRules.problems` under `Access.Deployed` (review
    * P13B-R7-03: the live providers), checked before any client is built; exit 3 otherwise.
    */
  def deployedProblems(config: ScholarChainConfig): Vector[String] = Vector.empty

  /** Argument values that the configuration rules out (P13B-B6-REPAIR-02: an `entity-resolution`
    * `--max-seconds` shorter than one adjudication call's derived timeout), checked after the
    * configuration problems and before the safety refusal; exit 2 with nothing built or called.
    */
  def argumentProblems(config: ScholarChainConfig, args: Map[String, String]): Vector[String] =
    Vector.empty

  /** Whether the family needs the model clients (and so a model key). */
  def needsModels: Boolean

  /** A safety refusal that applies before any client is built (fixed text), if any. */
  def refusal: Option[String] = None

  /** The provenance known before the run starts (review P13B-R7-04): the family's arguments
    * (`--snapshot`, `--run-id` where it has them), its input path, output target and rule version.
    * Every summary after the arguments parsed carries it, whatever the outcome (TIMEOUT and
    * INTERNAL included); a value the configuration would give is `unresolved` without one. Values
    * are identifiers, paths and versions only, never a secret.
    */
  def staticProvenance(
      config: Option[ScholarChainConfig],
      args: Map[String, String]
  ): Vector[(String, String)]

  /** Runs the family. `progress` takes the port counters (`BatchProgress.counting`) and the
    * family's own live counters (`BatchProgress.report`), read by the dispatcher if the run times
    * out or fails.
    */
  def run(
      config: ScholarChainConfig,
      args: Map[String, String],
      ports: BatchPorts,
      log: LogSink,
      progress: BatchProgress
  ): FamilyResult
}

/** The live counters of one batch run (review P13B-R7-04), readable from the dispatcher thread
  * while the family thread runs:
  *   - port counters, counted by the wrappers of `BatchProgress.counting` on every SUCCESSFUL
  *     side-effecting port call: `portObjectsCreated` (S3 objects created), `portItemsWritten`
  *     (DynamoDB items created or replaced, batch writes less unprocessed items), `portVectorsPut`
  *     (vectors in accepted S3 Vectors puts), `portNeptuneLoadsSubmitted` (accepted bulk-load
  *     jobs), `portNeptuneSubmitsUnknown` (submits that failed transiently, so the job may exist),
  *     `portMessagesReceived`, `portMessagesDeleted`, `portMessagesSent`;
  *   - the family's own counters, when it can give them while running (`report`; the embedding
  *     worker's report counters; the storage `RunLoader` reports only at its end, so a loader that
  *     times out has the port counters only).
  */
final class BatchProgress {
  private val ports = new java.util.concurrent.ConcurrentHashMap[String, AtomicLong]()
  private val family =
    new java.util.concurrent.atomic.AtomicReference[() => Vector[(String, Double)]](() =>
      Vector.empty
    )

  def add(counter: String, n: Long = 1L): Unit =
    if (n != 0L) { ports.computeIfAbsent(counter, _ => new AtomicLong).addAndGet(n); () }

  /** Registers the family's live counters (the latest registration wins). */
  def report(counters: () => Vector[(String, Double)]): Unit = family.set(counters)

  /** The port counters (sorted by name), every name of `BatchProgress.PortCounters` present. */
  def portCounters: Vector[(String, Double)] =
    BatchProgress.PortCounters.map(k => k -> Option(ports.get(k)).fold(0.0)(_.get.toDouble))

  /** The family's live counters now; empty when it gives none or they cannot be read. */
  def familyCounters: Vector[(String, Double)] =
    try
      Option(family.get).fold(Vector.empty[(String, Double)])(f =>
        Option(f()).getOrElse(Vector.empty)
      )
    catch { case NonFatal(_) => Vector.empty }
}

object BatchProgress {

  val PortCounters: Vector[String] = Vector(
    "portItemsWritten",
    "portMessagesDeleted",
    "portMessagesReceived",
    "portMessagesSent",
    "portNeptuneLoadsSubmitted",
    "portNeptuneSubmitsUnknown",
    "portObjectsCreated",
    "portVectorsPut"
  )

  /** `p` with every side-effecting port call counted into `progress` (successes only); every call
    * passes through unchanged, `GraphBulkLoader.listLoads` included.
    */
  def counting(p: BatchPorts, progress: BatchProgress): BatchPorts = {
    val objects = new ObjectStore {
      def putIfAbsent(key: ObjectKey, bytes: Array[Byte], meta: ObjectMeta) = {
        val r = p.objects.putIfAbsent(key, bytes, meta)
        if (r == Right(PutOutcome.Created)) progress.add("portObjectsCreated")
        r
      }
      def get(key: ObjectKey) = p.objects.get(key)
      def head(key: ObjectKey) = p.objects.head(key)
      def list(bucket: String, prefix: String, maxKeys: Int, continuation: Option[String]) =
        p.objects.list(bucket, prefix, maxKeys, continuation)
    }
    val keyValues = new KeyValueStore {
      def put(table: String, item: Item, condition: PutCondition) = {
        val r = p.keyValues.put(table, item, condition)
        r match {
          case Right(ItemPutOutcome.Created | ItemPutOutcome.Replaced) =>
            progress.add("portItemsWritten")
          case _ => ()
        }
        r
      }
      def get(table: String, key: ItemKey) = p.keyValues.get(table, key)
      def batchGet(table: String, keys: Vector[ItemKey]) = p.keyValues.batchGet(table, keys)
      def batchPut(table: String, items: Vector[Item]) = {
        val r = p.keyValues.batchPut(table, items)
        r.foreach(b =>
          progress.add(
            "portItemsWritten",
            math.max(0, Option(items).fold(0)(_.size) - Option(b).fold(0)(_.unprocessed.size))
          )
        )
        r
      }
      def query(
          table: String,
          partition: (String, AttributeValue),
          sortPrefix: Option[String],
          limit: Int,
          startAfter: Option[ItemKey]
      ) = p.keyValues.query(table, partition, sortPrefix, limit, startAfter)
    }
    val vectors = new VectorIndex {
      def describe(index: String) = p.vectors.describe(index)
      def putBatch(index: String, vs: Vector[VectorRecord]) = {
        val r = p.vectors.putBatch(index, vs)
        if (r.isRight) progress.add("portVectorsPut", Option(vs).fold(0)(_.size).toLong)
        r
      }
      def get(index: String, keys: Vector[String]) = p.vectors.get(index, keys)
      def query(
          index: String,
          embedding: Vector[Float],
          topK: Int,
          filter: Option[MetadataFilter]
      ) = p.vectors.query(index, embedding, topK, filter)
    }
    val bulkLoader = new GraphBulkLoader {
      def submit(request: GraphLoadRequest) = {
        val r = p.bulkLoader.submit(request)
        r match {
          case Right(_)                        => progress.add("portNeptuneLoadsSubmitted")
          case Left(_: StorageError.Transient) => progress.add("portNeptuneSubmitsUnknown")
          case _                               => ()
        }
        r
      }
      def status(loadId: String) = p.bulkLoader.status(loadId)
      override def listLoads(limit: Int) = p.bulkLoader.listLoads(limit)
    }
    val queue = new MessageQueue {
      def send(queueUrl: String, message: OutgoingMessage) = {
        val r = p.queue.send(queueUrl, message)
        if (r.isRight) progress.add("portMessagesSent")
        r
      }
      def receive(queueUrl: String, maxMessages: Int, waitSeconds: Int, visibility: Int) = {
        val r = p.queue.receive(queueUrl, maxMessages, waitSeconds, visibility)
        r.foreach(ms => progress.add("portMessagesReceived", Option(ms).fold(0)(_.size).toLong))
        r
      }
      def delete(queueUrl: String, receiptHandle: String) = {
        val r = p.queue.delete(queueUrl, receiptHandle)
        if (r.isRight) progress.add("portMessagesDeleted")
        r
      }
      def changeVisibility(queueUrl: String, receiptHandle: String, timeoutSeconds: Int) =
        p.queue.changeVisibility(queueUrl, receiptHandle, timeoutSeconds)
    }
    p.copy(
      objects = objects,
      keyValues = keyValues,
      vectors = vectors,
      bulkLoader = bulkLoader,
      queue = queue
    )
  }
}

/** A log sink that can be closed (review P13B-R7-04): the family's lines (`model_call`,
  * `vector_call`, the loader's `neptune_load_failed`) pass while it is open; once `close` returns,
  * nothing more passes, so the dispatcher's summary written after it is the last line. A line being
  * written when `close` is called finishes first.
  */
final class GatedLog(underlying: LogSink) extends LogSink {
  private var open = true
  private var dropped = 0L

  def line(json: String): Unit = synchronized {
    if (open) underlying.line(json) else dropped += 1
  }

  def close(): Unit = synchronized { open = false }

  /** Lines refused after `close` (never in a summary: the summary is written after `close`). */
  def droppedLines: Long = synchronized(dropped)
}

/** The batch dispatcher (P13B-B6 item 3, review P13B-R1-06; decision 11: `services` is the
  * composition root). The batch image's ENTRYPOINT runs this fixed class with `-cp`, and the ECS
  * container `command` is `[<family>, <args>...]` (at most `MaxArgs` arguments after the family;
  * the batch-task state machine allows 64 command elements).
  *
  *   - `command[0]` is the family: exactly `loader`, `embedding` or `entity-resolution` (the
  *     Terraform families). Anything else, and any first argument starting with `-` (so a JVM
  *     option can never be injected through the command), exits 2 with usage.
  *   - Configuration comes from the `SCHOLARCHAIN_*` environment only (`ConfigLoader
  *     .fromEnvironment`), checked against `DeployedRules.problems` (no endpoint override, default
  *     model base URLs, no localhost queue URL). No family reads or requires
  *     `secrets.apiTokenSecretId`; batch tasks do not receive it (P13B-B7).
  *   - Run time is bounded by `--max-seconds` and item counts by the family's own arguments.
  *   - Under `Access.Deployed` each family's provider needs apply as well (review P13B-R7-03,
  *     `BatchFamily.deployedProblems`): `loader` and `embedding` need `models.embeddingProvider =
  *     voyage`, `entity-resolution` needs `models.llmProvider` anthropic or bedrock; exit 3.
  *   - The last line on standard error is ONE `batch_run` JSON summary (`batch-run-summary-v1`):
  *     family, exit class and code, start and end time, provenance (source dataset and version,
  *     input path, code and rule version, output path) and counters. Model calls are `model_call`
  *     lines and vector calls `vector_call` lines on the same log, as are the loader's
  *     `neptune_load_failed` lines (P15-WO-49, `LoaderFamily.loadEvents`).
  *   - Review P13B-R7-04: once the arguments parse, every outcome (TIMEOUT 7 and INTERNAL 8
  *     included) carries the family's static provenance (`BatchFamily.staticProvenance`), and every
  *     run that started carries a counter snapshot (`BatchProgress`: the port counters and the
  *     family's live counters). On a timeout or a failure the family thread is interrupted and
  *     awaited for at most `StopWaitMs` (counter `familyThreadStopped` 1 or 0); the run's log lines
  *     pass through a `GatedLog` that is closed before the summary is written, so the summary is
  *     the last line even when the thread outlives the wait (its later lines are dropped; the
  *     process exits right after the summary).
  */
object BatchMain {

  /** `/2` (P13B-B6-REPAIR-01): static provenance and a counter snapshot on every outcome, the
    * summary written after the family thread stopped or a bounded wait, the deployed provider
    * checks of the families. `/3` (P13B-B6-REPAIR-02): the families' argument checks against the
    * configuration (`BatchFamily.argumentProblems`, exit 2).
    */
  val CodeVersion: String = "services-batch-main/3"
  val SummarySchema: String = "batch-run-summary-v1"
  val MaxArgs: Int = 63

  /** A provenance value that needs the configuration when the configuration did not load. */
  val Unresolved: String = "unresolved"

  val families: Vector[BatchFamily] =
    Vector(LoaderFamily, EmbeddingFamily, EntityResolutionFamily)

  def usage: String =
    "usage: BatchMain <family> [--name value ...]; families: " +
      families
        .map(f =>
          s"${f.name} " + f.args
            .map(a => if (a.required) s"${a.name} <v>" else s"[${a.name} <v>]")
            .mkString(" ")
        )
        .mkString(" | ")

  def main(args: Array[String]): Unit =
    sys.exit(run(args.toVector, sys.env, LogSink.stderr, Access.Deployed).code)

  /** Parses `args` against `specs`: `--name value` pairs, each at most once. */
  def parse(specs: Vector[ArgSpec], args: Vector[String]): Either[String, Map[String, String]] = {
    val byName = specs.map(s => s.name -> s).toMap
    def go(rest: Vector[String], acc: Map[String, String]): Either[String, Map[String, String]] =
      if (rest.isEmpty) Right(acc)
      else {
        val n = rest.head
        val tail = rest.tail
        byName.get(n) match {
          case None                       => Left("unknown argument")
          case Some(_) if acc.contains(n) => Left(s"$n is given more than once")
          case Some(_) if tail.isEmpty    => Left(s"$n needs a value")
          case Some(s)                    =>
            val v = tail.head
            if (v == null || v.startsWith("--")) Left(s"$n needs a value")
            else if (s.pattern.exists(p => !p.matches(v))) Left(s"$n has an invalid value")
            else if (s.range.exists((lo, hi) => v.toLongOption.forall(x => x < lo || x > hi)))
              Left(s"$n must be an integer within ${s.range.get._1}..${s.range.get._2}")
            else go(tail.tail, acc.updated(n, v))
        }
      }
    go(args, Map.empty).flatMap { got =>
      specs.find(s => s.required && !got.contains(s.name)) match {
        case Some(s) => Left(s"${s.name} is required")
        case None    => Right(specs.flatMap(s => s.default.map(s.name -> _)).toMap ++ got)
      }
    }
  }

  /** The default ports: the live storage clients and (when the family needs them) the model
    * clients; vector calls are logged.
    */
  def livePorts(
      config: ScholarChainConfig,
      family: BatchFamily,
      access: Access,
      log: LogSink
  ): Either[String, BatchPorts] =
    ProcessClients
      .build(config, access, ModelUsageEvents.sink(log.line), family.needsModels)
      .map { c =>
        BatchPorts(
          c.storage.objects,
          c.storage.keyValues,
          new LoggedVectorIndex(
            c.storage.vectors,
            log.line,
            VectorCallEvent.logicalOf(config.s3Vectors.indexes)
          ),
          c.storage.bulkLoader,
          c.storage.queue,
          c.models.map(_.documentEmbedder),
          () => c.close(),
          c.models.map(_.languageModel)
        )
      }

  /** Runs one batch command and returns its exit class; always writes the summary line. */
  /** How long the dispatcher waits for the family thread to stop after `--max-seconds` or a failure
    * (review P13B-R7-04) before it writes the summary anyway. A run therefore ends within
    * `--max-seconds` plus this bound (plus closing the clients).
    */
  val StopWaitMs: Long = 10000L

  /** The summary's provenance: `family` first, then the family's static provenance, then what the
    * run reported (a reported key replaces the static value of the same key).
    */
  def mergedProvenance(
      family: String,
      static: Vector[(String, String)],
      reported: Vector[(String, String)]
  ): Vector[(String, String)] = {
    val keys = reported.map(_._1).toSet
    (Vector("family" -> family) ++ static.filterNot(kv => keys(kv._1)) ++ reported)
      .distinctBy(_._1)
  }

  /** The family names of the allowlist (the Terraform families). */
  val FamilyNames: Vector[String] = Vector("loader", "embedding", "entity-resolution")

  /** Runs one batch command. `familySet` is `families` in the task (`main`); tests pass the same
    * three families with test seams (for example `EntityResolutionJob` over a synthetic firewall).
    * A set whose names are not exactly `FamilyNames` runs nothing (exit 8).
    *
    * `gatedPorts` (test seam, never set by `main`; P13B-B6-REPAIR-02) builds the ports with the
    * run's `GatedLog`, as `livePorts` does, so a test client's `model_call` lines pass through the
    * same gate as in the task. It wins over `ports` when both are given.
    */
  def run(
      args: Vector[String],
      env: Map[String, String],
      log: LogSink,
      access: Access,
      ports: (ScholarChainConfig, BatchFamily) => Either[String, BatchPorts] = null,
      now: () => Instant = () => Instant.now(),
      stopWaitMs: Long = StopWaitMs,
      familySet: Vector[BatchFamily] = families,
      gatedPorts: (ScholarChainConfig, BatchFamily, LogSink) => Either[String, BatchPorts] = null
  ): BatchExit = {
    val started = now()
    def summary(
        family: String,
        r: FamilyResult,
        static: Vector[(String, String)] = Vector.empty
    ): BatchExit = {
      val end = now()
      try
        log.line(
          ujson.write(
            ujson.Obj(
              "event" -> "batch_run",
              "schemaVersion" -> SummarySchema,
              "codeVersion" -> CodeVersion,
              "family" -> family,
              "outcome" -> r.exit.toString,
              "exitCode" -> r.exit.code,
              "startedAt" -> started.toString,
              "finishedAt" -> end.toString,
              "durationMs" -> (end.toEpochMilli - started.toEpochMilli).toDouble,
              "provenance" -> ujson.Obj.from(
                mergedProvenance(family, static, r.provenance).map((k, v) => k -> ujson.Str(v))
              ),
              "counters" -> ujson.Obj.from(r.counters.map((k, v) => k -> ujson.Num(v))),
              "detail" -> r.detail.fold[ujson.Value](ujson.Null)(ujson.Str(_))
            )
          )
        )
      catch { case NonFatal(_) => () }
      r.exit
    }
    def fail(
        family: String,
        exit: BatchExit,
        detail: String,
        static: Vector[(String, String)] = Vector.empty
    ) =
      summary(family, FamilyResult(exit, Vector.empty, Vector.empty, Some(detail)), static)
    def staticOf(family: BatchFamily, config: Option[ScholarChainConfig], a: Map[String, String]) =
      try family.staticProvenance(config, a)
      catch { case NonFatal(_) => Vector.empty }

    val known = Option(familySet).filter(_.forall(_ != null)).map(_.map(_.name))
    args.headOption match {
      case _ if !known.contains(FamilyNames) =>
        fail("none", BatchExit.INTERNAL, "the family set is not the allowlist")
      case None                         => fail("none", BatchExit.USAGE, s"no family; $usage")
      case Some(f) if f.startsWith("-") =>
        fail("none", BatchExit.USAGE, s"the first argument must be a family, not an option; $usage")
      case Some(f) =>
        familySet.find(_.name == f) match {
          case None => fail("unknown", BatchExit.USAGE, s"unknown family; $usage")
          case Some(family) if args.size - 1 > MaxArgs =>
            fail(family.name, BatchExit.USAGE, s"at most $MaxArgs arguments follow the family")
          case Some(family) =>
            parse(family.args, args.tail) match {
              case Left(why)     => fail(family.name, BatchExit.USAGE, s"$why; $usage")
              case Right(parsed) =>
                ConfigLoader.fromEnvironment(env) match {
                  case Left(vs) =>
                    fail(
                      family.name,
                      BatchExit.CONFIG,
                      "configuration invalid: " +
                        vs.take(5).map(v => s"${v.path} ${v.code}").mkString("; "),
                      staticOf(family, None, parsed)
                    )
                  case Right(config) =>
                    val static = staticOf(family, Some(config), parsed)
                    // review P13B-R7-03: the family's live providers under Access.Deployed
                    val problems =
                      (if (access == Access.Deployed)
                         DeployedRules.problems(config) ++ family.deployedProblems(config)
                       else Vector.empty) ++ family.configProblems(config)
                    lazy val argProblems =
                      try family.argumentProblems(config, parsed)
                      catch {
                        case NonFatal(_) => Vector("the family's argument check failed")
                      }
                    if (problems.nonEmpty)
                      fail(family.name, BatchExit.CONFIG, problems.mkString("; "), static)
                    else if (argProblems.nonEmpty)
                      fail(family.name, BatchExit.USAGE, argProblems.mkString("; "), static)
                    else
                      (try family.refusal
                      catch {
                        case NonFatal(_) => Some("refused: the family's safety check failed")
                      }) match {
                        // refused before any client is built or any input is read
                        case Some(why) => fail(family.name, BatchExit.REFUSED, why, static)
                        case None      =>
                          summary(
                            family.name,
                            execute(
                              config,
                              family,
                              parsed,
                              access,
                              log,
                              ports,
                              gatedPorts,
                              stopWaitMs
                            ),
                            static
                          )
                      }
                }
            }
        }
    }
  }

  /** Waits at most `waitMs` for the family thread to stop; true when it stopped. The caller has
    * already interrupted it once (`fut.cancel(true)`); this sends no second interrupt (`shutdown`,
    * not `shutdownNow`; review P15-WO-04 finding 3), so a run that is releasing its leases after
    * the first interrupt gets the whole window. A thread still running after the window is
    * interrupted again by the caller's `finally` (`shutdownNow`), after the window.
    */
  private[services] def stopFamily(
      pool: java.util.concurrent.ExecutorService,
      waitMs: Long
  ): Boolean = {
    pool.shutdown()
    try pool.awaitTermination(math.max(0L, waitMs), TimeUnit.MILLISECONDS)
    catch {
      case _: InterruptedException =>
        Thread.currentThread().interrupt(); pool.isTerminated
    }
  }

  private def execute(
      config: ScholarChainConfig,
      family: BatchFamily,
      parsed: Map[String, String],
      access: Access,
      log: LogSink,
      ports: (ScholarChainConfig, BatchFamily) => Either[String, BatchPorts],
      gatedPorts: (ScholarChainConfig, BatchFamily, LogSink) => Either[String, BatchPorts],
      stopWaitMs: Long
  ): FamilyResult = {
    // every line of the run (model_call, vector_call) goes through the gate, which is closed
    // before the summary is written, so the summary is the last line (review P13B-R7-04)
    val gate = new GatedLog(log)
    val build: (ScholarChainConfig, BatchFamily) => Either[String, BatchPorts] =
      Option(gatedPorts)
        .map(g => (c: ScholarChainConfig, f: BatchFamily) => g(c, f, gate))
        .orElse(Option(ports))
        .getOrElse((c: ScholarChainConfig, f: BatchFamily) => livePorts(c, f, access, gate))
    val maxSeconds = parsed.get("--max-seconds").flatMap(_.toLongOption).getOrElse(3600L)
    val result = (try build(config, family)
    catch { case NonFatal(e) => Left(s"ports not built (${e.getClass.getSimpleName})") }) match {
      case Left(why)    => FamilyResult(BatchExit.DEPENDENCY, Vector.empty, Vector.empty, Some(why))
      case Right(built) =>
        val progress = new BatchProgress
        val p = BatchProgress.counting(built, progress)
        val pool = Executors.newSingleThreadExecutor { r =>
          val t = new Thread(r, s"batch-${family.name}")
          t.setDaemon(true)
          t
        }
        // the counter snapshot of a run that did not finish: taken after the family thread
        // stopped or the bounded wait ended, so it holds what the run did up to then
        def unfinished(exit: BatchExit, detail: String, extra: Vector[(String, Double)]) = {
          val stopped = stopFamily(pool, stopWaitMs)
          FamilyResult(
            exit,
            Vector.empty,
            extra ++ Vector("familyThreadStopped" -> (if (stopped) 1.0 else 0.0)) ++
              progress.portCounters ++ progress.familyCounters,
            Some(
              if (stopped) detail
              else s"$detail; the run thread had not stopped after ${stopWaitMs} ms"
            )
          )
        }
        try {
          val fut = pool.submit(new Callable[FamilyResult] {
            def call(): FamilyResult = family.run(config, parsed, p, gate, progress)
          })
          try {
            val r = fut.get(maxSeconds, TimeUnit.SECONDS)
            r.copy(counters = r.counters ++ progress.portCounters)
          } catch {
            case _: TimeoutException =>
              fut.cancel(true)
              unfinished(
                BatchExit.TIMEOUT,
                "--max-seconds passed before the run finished",
                Vector("maxSeconds" -> maxSeconds.toDouble)
              )
            case _: InterruptedException =>
              fut.cancel(true)
              unfinished(BatchExit.INTERNAL, "the dispatcher was interrupted", Vector.empty)
            case NonFatal(e) =>
              fut.cancel(true)
              unfinished(
                BatchExit.INTERNAL,
                s"the run failed (${Option(e.getCause).getOrElse(e).getClass.getSimpleName})",
                Vector.empty
              )
          }
        } finally {
          pool.shutdownNow()
          try p.close()
          catch { case NonFatal(_) => () }
        }
    }
    gate.close()
    result
  }

}

/** Arguments shared by the families (kept apart from `BatchMain` so object initialisation never
  * sees them unset).
  */
object BatchArgs {
  val MaxSeconds: ArgSpec =
    ArgSpec("--max-seconds", required = false, range = Some((1L, 86400L)), default = Some("3600"))
}

/** `loader`: the storage `RunLoader` over the live ports (S3, DynamoDB, Neptune bulk loader, S3
  * Vectors) for one Spark run; the document embedder (Voyage under
  * `models.embeddingProvider = voyage`) embeds the semantic summaries, rendered by rag's
  * `TemplateRenderer`.
  *
  * Arguments: `--snapshot <snapshot>` and `--run-id <spark run ID>` (required: the run folder
  * `graph/spark/<snapshot>/<run>/`, `S3Layout.sparkRun`), `--max-vectors <1..100000>` (default
  * 10000: the PER-PASS budget `LoadSettings.maxVectorsPerLoad`, the summaries embedded in this
  * pass; the rest are DEFERRED to the next pass and the run is PARTIAL; not a total),
  * `--vector-cap <1..100000>` (optional, no default; P15-WO-18, wiring of P15-WO-15: the run's
  * opt-in TOTAL vector cap `LoadSettings.vectorCap`, rule `vector-cap-v1` of `storage-loader/12`:
  * the first n vector candidates in manifest order are loaded and every other summary is withheld,
  * so the vector entry can COMPLETE; every pass of a run must give the same cap; without the flag
  * the load is unchanged) and `--max-seconds <1..86400>` (default 3600). The `batch_run` counters
  * carry `vectorsWithheldByCap` always (0 without a cap) and `vectorCap` (the pass's cap) only when
  * the flag is given; "no cap" is never reported as 0. Exit: COMPLETED 0, PARTIAL 5, REFUSED 6.
  */
object LoaderFamily extends BatchFamily {
  val name = "loader"
  private val Token = "^[A-Za-z0-9][A-Za-z0-9._:-]{0,127}$".r
  val args: Vector[ArgSpec] = Vector(
    ArgSpec("--snapshot", required = true, pattern = Some(Token)),
    ArgSpec("--run-id", required = true, pattern = Some(Token)),
    ArgSpec(
      "--max-vectors",
      required = false,
      range = Some((1L, 100000L)),
      default = Some("10000")
    ),
    ArgSpec("--vector-cap", required = false, range = Some((1L, 100000L))),
    BatchArgs.MaxSeconds
  )
  def needsModels: Boolean = true

  /** The load settings of one pass (P15-WO-18): the configuration's, with the per-pass budget from
    * `--max-vectors` and the run's total cap from `--vector-cap` (`None` when the flag is absent),
    * checked by `LoadSettings.check`.
    */
  def settingsOf(
      config: ScholarChainConfig,
      args: Map[String, String],
      loaderId: String
  ): Either[String, LoadSettings] =
    for {
      s0 <- LoadSettings.fromConfig(config, loaderId, () => Instant.now()).left.map(_.toString)
      settings = s0.copy(
        maxVectorsPerLoad = args("--max-vectors").toInt,
        vectorCap = args.get("--vector-cap").map(_.toInt)
      )
      _ <- LoadSettings.check(settings).left.map(_.toString)
    } yield settings

  /** The `batch_run` counters of a load report (P15-WO-18 adds the cap counters):
    * `vectorsWithheldByCap` always (`LoadReport.vectorsWithheldByCap`, 0 without a cap) and
    * `vectorCap` only when the pass has a cap (`cap`, the pass's `LoadSettings.vectorCap`; absent,
    * never 0, without one).
    */
  def countersOf(report: LoadReport, cap: Option[Int]): Vector[(String, Double)] = {
    val byStatus = report.entries.groupBy(_.status.toString).map((k, v) => k -> v.size)
    Vector(
      "entries" -> report.entries.size.toDouble,
      "neptuneLoads" -> report.neptuneLoadIds.size.toDouble,
      "rejectionObjects" -> report.rejectionObjects.size.toDouble,
      "attempt" -> report.attempt.toDouble,
      "vectorsWithheldByCap" -> report.vectorsWithheldByCap.toDouble
    ) ++ cap.map(n => "vectorCap" -> n.toDouble).toVector ++
      byStatus.toVector.sorted.map((k, n) => s"entries$k" -> n.toDouble)
  }

  /** The loader's inputs (P15-WO-05, wiring of P15-WO-04): the document embedder with its
    * `embedAll` sent through rag's `BatchEmbedder.embedBatch` (`Embedder.batching`; Voyage
    * `VoyageEmbedder.embedBatch` under `models.embeddingProvider = voyage`), so the loader embeds
    * the summaries in bounded requests of many texts instead of one request per text; the summaries
    * are rendered by rag's `TemplateRenderer`.
    */
  def loadInputs(ports: BatchPorts): LoadInputs =
    LoadInputs(
      embedder = ports.documentEmbedder.map(e => Embedder.batching(e, e.embedBatch)),
      renderer = Some(TemplateRenderer)
    )

  def configProblems(config: ScholarChainConfig): Vector[String] =
    Option.when(config.dynamoDb.isEmpty)("the loader needs the dynamoDb section").toVector ++
      Option
        .when(config.neptune.loaderRoleArn.isEmpty)("the loader needs neptune.loaderRoleArn")
        .toVector

  /** Review P13B-R7-03: the summaries are embedded by Voyage, never by the local hash embedder. */
  override def deployedProblems(config: ScholarChainConfig): Vector[String] =
    DeployedRules.embeddingProviderProblems(config)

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
        .flatMap(c => S3Layout.sparkRun(c.storage, snapshot, runId).toOption)
        .fold(BatchMain.Unresolved)(_.uri),
      "outputPath" -> s"neptune, dynamodb and s3vectors for run $runId",
      "ruleVersion" -> LoaderRuleVersion
    )
  }

  /** The loader's structured log lines (storage `LoadEvents`, P15-WO-48: `neptune_load_failed`) on
    * the run's log (P15-WO-49, review P15-WO-48 finding 2). The dispatcher passes its `GatedLog`,
    * so a line the loader writes after the gate is closed (a thread that outlived `StopWaitMs`) is
    * dropped and counted, and the `batch_run` summary stays the last line; before, the line went to
    * standard error directly (`LoadEvents.stderr`, the storage default).
    */
  def loadEvents(log: LogSink): LoadEvents = (json: String) => log.line(json)

  def run(
      config: ScholarChainConfig,
      args: Map[String, String],
      ports: BatchPorts,
      log: LogSink,
      progress: BatchProgress
  ): FamilyResult = {
    val loaderId = s"batch-loader-${UUID.randomUUID()}"
    val runId = args("--run-id")
    val snapshot = args("--snapshot")
    (for {
      settings <- settingsOf(config, args, loaderId)
      root <- S3Layout.sparkRun(config.storage, snapshot, runId).left.map(_.message)
    } yield (settings, root)) match {
      case Left(why) =>
        FamilyResult(BatchExit.CONFIG, Vector.empty, Vector.empty, Some(why.take(300)))
      case Right((settings, root)) =>
        val report = new RunLoader(
          LoadPorts(ports.objects, ports.keyValues, ports.bulkLoader, ports.vectors),
          settings,
          Sleeper.real,
          loadEvents(log)
        ).load(
          RunLocation(root, runId, snapshot),
          loadInputs(ports)
        )
        val exit = report.status match {
          case RunStatus.COMPLETED => BatchExit.OK
          case RunStatus.PARTIAL   => BatchExit.INCOMPLETE
          case _                   => BatchExit.REFUSED
        }
        FamilyResult(
          exit,
          Vector(
            "sourceDataset" -> report.sourceDataset,
            "sourceVersion" -> report.sourceVersion,
            "inputPath" -> Option(report.inputPath).filter(_.nonEmpty).getOrElse(root.uri),
            "loadManifestSha256" -> report.loadManifestSha256,
            "runManifestSha256" -> report.runManifestSha256,
            "ruleVersion" -> report.ruleVersion,
            "outputPath" -> s"neptune, dynamodb and s3vectors for run ${report.runId}",
            "runId" -> report.runId,
            "status" -> report.status.toString
          ),
          countersOf(report, settings.vectorCap),
          report.refusal.map(_.take(300))
        )
    }
  }
}

/** `embedding`: the SQS embedding worker (rag `EmbeddingWorker`, `embedding-job-v1` messages) over
  * the live queue, S3 Vectors and the document embedder. It runs ONLY as the embedding-worker ECS
  * service (P13B-B7: only the worker role may receive from the queue), at concurrency 1 (review
  * P13B-R5-09: look-up-then-write is not atomic). It never sends to a queue and never calls
  * `VectorIndex.describe` (only `get` and `putBatch`).
  *
  * Arguments: `--max-receives <1..100000>` and `--max-messages <1..1000000>` (required),
  * `--wait-seconds <0..20>` (default 20), `--visibility-timeout-seconds <30..43200>` (default 300),
  * `--max-seconds <1..86400>` (default 3600). Exit: every message handled 0, any failure 5.
  */
object EmbeddingFamily extends BatchFamily {
  val name = "embedding"
  val args: Vector[ArgSpec] = Vector(
    ArgSpec("--max-receives", required = true, range = Some((1L, 100000L))),
    ArgSpec("--max-messages", required = true, range = Some((1L, 1000000L))),
    ArgSpec("--wait-seconds", required = false, range = Some((0L, 20L)), default = Some("20")),
    ArgSpec(
      "--visibility-timeout-seconds",
      required = false,
      range = Some((30L, 43200L)),
      default = Some("300")
    ),
    BatchArgs.MaxSeconds
  )
  def needsModels: Boolean = true

  def configProblems(config: ScholarChainConfig): Vector[String] =
    Option
      .when(config.queues.embeddingQueueUrl.isEmpty)("the worker needs queues.embeddingQueueUrl")
      .toVector ++
      Option
        .when(config.queues.embeddingDlqUrl.isEmpty)("the worker needs queues.embeddingDlqUrl")
        .toVector

  /** Review P13B-R7-03: the worker writes live index vectors, so it embeds with Voyage only. */
  override def deployedProblems(config: ScholarChainConfig): Vector[String] =
    DeployedRules.embeddingProviderProblems(config)

  private def queueName(url: Option[String]): String =
    url.map(u => "sqs:" + u.split('/').lastOption.getOrElse("")).getOrElse(BatchMain.Unresolved)

  /** No `--snapshot` or `--run-id`: each `embedding-job-v1` message names its own run. */
  def staticProvenance(
      config: Option[ScholarChainConfig],
      args: Map[String, String]
  ): Vector[(String, String)] =
    Vector(
      "sourceDataset" -> "embedding-job-v1 messages",
      "sourceVersion" -> config.fold(BatchMain.Unresolved)(_.models.embeddingModel),
      "inputPath" -> queueName(config.flatMap(_.queues.embeddingQueueUrl)),
      "deadLetterQueue" -> queueName(config.flatMap(_.queues.embeddingDlqUrl)),
      "outputPath" -> config.fold(BatchMain.Unresolved)(c =>
        "s3vectors:" + VectorIndexes.ids.sorted
          .flatMap(id => VectorIndexes.physicalName(id, c.s3Vectors.indexes).toOption)
          .mkString(",")
      ),
      "ruleVersion" -> EmbeddingWorker.CodeVersion
    )

  /** The worker report's counters (the summary of a finished run and the live snapshot). */
  def countersOf(r: EmbeddingWorkerReport): Vector[(String, Double)] =
    Vector(
      "receives" -> r.receives,
      "receiveErrors" -> r.receiveErrors,
      "received" -> r.received,
      "written" -> r.written,
      "alreadyStored" -> r.alreadyStored,
      "invalid" -> r.invalid,
      "conflicts" -> r.conflicts,
      "embedFailed" -> r.embedFailed,
      "embedRefused" -> r.embedRefused,
      "writeFailed" -> r.writeFailed,
      "deleteFailed" -> r.deleteFailed,
      "embedRequests" -> r.embedRequests,
      "workerErrors" -> r.workerErrors
    ).map((k, v) => k -> v.toDouble)

  def run(
      config: ScholarChainConfig,
      args: Map[String, String],
      ports: BatchPorts,
      log: LogSink,
      progress: BatchProgress
  ): FamilyResult = {
    val limits = EmbeddingWorkerLimits(
      maxReceives = args("--max-receives").toInt,
      maxMessages = args("--max-messages").toInt,
      waitSeconds = args("--wait-seconds").toInt,
      visibilityTimeoutSeconds = args("--visibility-timeout-seconds").toInt,
      concurrency = 1
    )
    ports.documentEmbedder
      .toRight("no document embedder")
      .flatMap(e => EmbeddingWorker.create(config, ports.queue, ports.vectors, e, limits)) match {
      case Left(why)     => FamilyResult(BatchExit.CONFIG, Vector.empty, Vector.empty, Some(why))
      case Right(worker) =>
        // the live counters, read by the dispatcher if the run times out (review P13B-R7-04)
        progress.report(() => countersOf(worker.report))
        val r = worker.run()
        FamilyResult(
          if (r.ok) BatchExit.OK else BatchExit.INCOMPLETE,
          Vector(
            "sourceDataset" -> "embedding-job-v1 messages",
            "sourceVersion" -> r.embeddingModel,
            "inputPath" -> s"sqs:${r.queueName}",
            "deadLetterQueue" -> s"sqs:${r.deadLetterQueueName}",
            "ruleVersion" -> r.codeVersion,
            "outputPath" -> s"s3vectors:${r.indexes.mkString(",")}",
            "stoppedBy" -> r.stoppedBy
          ),
          countersOf(r)
        )
    }
  }
}

// `entity-resolution`: `EntityResolutionJob` / `EntityResolutionFamily` (EntityResolutionJob.scala).
