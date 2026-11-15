package org.scholarchain.services.app

import java.time.Instant
import java.util.concurrent.{CancellationException, ExecutionException, TimeUnit, TimeoutException}

import scala.util.control.NonFatal

import org.scholarchain.core.*
import org.scholarchain.rag.llm.LanguageModel
import org.scholarchain.rag.runtime.*
import org.scholarchain.services.auth.Principal
import org.scholarchain.services.http.{ApiError, ErrorCode}
import org.scholarchain.services.resilience.*
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.*

/** The shared runtime: the base ports, the breakers around them, the model and the rag settings.
  * Every request gets its own guarded view of the ports (`guarded`), with its own monitor.
  */
final class QueryRuntime(
    val graph: GraphQuery,
    val store: KeyValueStore,
    val model: LanguageModel,
    val semantic: () => Option[SemanticPorts],
    val rag: RagSettings,
    val settings: ServiceSettings,
    val clock: ServiceClock
) {
  val graphBreaker = new CircuitBreaker("graph", settings.breakerFailures, settings.breakerOpenMs)
  val storeBreaker =
    new CircuitBreaker("key-value", settings.breakerFailures, settings.breakerOpenMs)
  val semanticBreaker =
    new CircuitBreaker("semantic", settings.breakerFailures, settings.breakerOpenMs)

  def breakers: Vector[CircuitBreaker] = Vector(graphBreaker, storeBreaker, semanticBreaker)

  private val retry = RetryPolicy(settings.readAttempts, settings.backoffMs, settings.maxBackoffMs)
  val graphGuard: Guard = Guard(graphBreaker, settings.graphTimeoutMs, retry)
  val storeGuard: Guard = Guard(storeBreaker, settings.kvTimeoutMs, retry)
  val semanticGuard: Guard = Guard(semanticBreaker, settings.kvTimeoutMs, retry)

  def guardedGraph(m: DownstreamMonitor): GraphQuery = new GuardedGraph(graph, graphGuard, m)
  def guardedStore(m: DownstreamMonitor): KeyValueStore = new GuardedStore(store, storeGuard, m)

  /** The semantic ports (S3 Vectors and the semantic-context objects) under their own guard. */
  def guardedSemantic(m: DownstreamMonitor): Option[SemanticPorts] =
    semantic().map(p =>
      p.copy(
        index = new GuardedVectorIndex(p.index, semanticGuard, m),
        objects = new GuardedObjectStore(p.objects, semanticGuard, m)
      )
    )

  def ragPorts(m: DownstreamMonitor): RagPorts =
    RagPorts(guardedGraph(m), guardedStore(m), model, guardedSemantic(m))
}

/** The outcome of `POST /v1/query` for the route to render. */
enum QueryResult {

  /** A finished answer: the `AnswerResponse` JSON exactly as stored in the job. */
  case Answered(queryId: String, jobId: String, answerJson: String, replayed: Boolean)

  /** An accepted asynchronous query. */
  case Accepted(queryId: String, jobId: String, state: JobState, replayed: Boolean)
}

/** `evidenceId -> bundleId` of every stored answer (in-process, bounded, most recent wins). The
  * `EvidenceBundle` table is keyed by bundle only, so `GET /v1/evidence/{evidenceId}` needs this
  * index; a durable index needs a storage table (recorded follow-up, not in this phase).
  */
final class EvidenceIndex(maxEntries: Int) {
  private val map = new java.util.LinkedHashMap[String, String](1024, 0.75f, true) {
    override def removeEldestEntry(e: java.util.Map.Entry[String, String]): Boolean =
      this.size() > maxEntries
  }
  def put(evidenceId: String, bundleId: String): Unit = synchronized(map.put(evidenceId, bundleId))
  def get(evidenceId: String): Option[String] = synchronized(Option(map.get(evidenceId)))
  def size: Int = synchronized(map.size())
}

/** The query application service: idempotency, job records, admission, the synchronous and
  * asynchronous paths, deadlines, and the mapping of a workflow outcome to a job result. The
  * Graph-RAG work itself is `CollaborationWorkflow.answer` (rag); nothing here plans, retrieves,
  * synthesizes or verifies.
  */
final class QueryService(
    runtime: QueryRuntime,
    jobs: JobStore,
    runner: WorkflowRunner,
    evidence: EvidenceIndex
) {

  private val settings = runtime.settings
  private val clock = runtime.clock

  /** Job stage tokens (shape `[A-Z][A-Z0-9_]{0,63}`). */
  val StageWorkflow: String = "GRAPH_RAG_WORKFLOW"
  val StageResult: String = "RESULT_STORE"

  /** The job ID of a query: `job-` and the query ID's body (one job per query, found from either).
    */
  def jobIdOf(queryId: String): Option[String] =
    Option.when(IdFormat.isQueryId(queryId))("job-" + queryId.drop(4))

  def defaultSession(p: Principal): String =
    "api-" + Hashing.hash32("services-session/1", p.name).take(16)

  def submit(
      cmd: QueryCommand,
      principal: Principal,
      routeId: String,
      clientKey: Option[String]
  ): Either[ApiError, QueryResult] =
    for {
      _ <- QueryCapabilities.check(cmd, runtime.rag.windows, RagLimits.HardMaxPathDepth)
      _ <- clientKey match {
        case Some(k) if !IdempotencyRecord.isClientKey(k) =>
          Left(
            ApiError(
              ErrorCode.INVALID_IDEMPOTENCY_KEY,
              "the Idempotency-Key must be 1 to 255 of [A-Za-z0-9._~:+/=-]"
            )
          )
        case _ => Right(())
      }
      digest = cmd.digest(routeId)
      out <- clientKey match {
        case None    => start(cmd, principal, routeId, digest, None)
        case Some(k) => withKey(cmd, principal, routeId, digest, k, 1)
      }
    } yield out

  private def withKey(
      cmd: QueryCommand,
      p: Principal,
      routeId: String,
      digest: String,
      key: String,
      round: Int
  ): Either[ApiError, QueryResult] =
    jobs.keyItem(routeId, p.name, key).flatMap { stored =>
      IdempotencyRecord.decide(stored, routeId, p.name, key, digest, clock.now()) match {
        case Left(_) =>
          Left(ApiError(ErrorCode.INTERNAL_ERROR, "a stored idempotency record is malformed"))
        case Right(IdempotencyDecision.Replay(rec)) => replay(rec, p)
        case Right(IdempotencyDecision.Conflict(_)) =>
          Left(
            ApiError(
              ErrorCode.IDEMPOTENCY_CONFLICT,
              "the Idempotency-Key was already used for a different request"
            )
          )
        case Right(IdempotencyDecision.ExpiredNotPurged(_)) =>
          Left(
            ApiError(
              ErrorCode.IDEMPOTENCY_KEY_EXPIRED,
              "the Idempotency-Key has expired and cannot be reused yet; send a new key"
            )
          )
        case Right(IdempotencyDecision.Absent) =>
          start(cmd, p, routeId, digest, Some(key -> round))
      }
    }

  /** Admits, creates the job (and the idempotency record), then runs or enqueues the workflow. */
  private def start(
      cmd: QueryCommand,
      p: Principal,
      routeId: String,
      digest: String,
      key: Option[(String, Int)]
  ): Either[ApiError, QueryResult] = {
    val at = clock.uniqueInstant()
    val sessionId = cmd.sessionId.getOrElse(defaultSession(p))
    val queryId = CollaborationWorkflow.queryId(sessionId, cmd.question, at)
    val jobId = jobIdOf(queryId).get
    val deadline = clock.nanoTime() + (if (cmd.mode == ResponseMode.SYNC) settings.syncDeadlineMs
                                       else settings.asyncDeadlineMs) * 1000000L
    // the gate runs before any write: a full runner leaves no job or key behind
    val gate = new java.util.concurrent.CountDownLatch(1)
    var admitted: Option[QueryJobRecord] = None
    runner.trySubmit { () =>
      gate.await()
      admitted.foreach(job => execute(job, cmd, at))
    } match {
      case None =>
        Left(
          ApiError(
            ErrorCode.QUEUE_FULL,
            "the query queue is full; retry later",
            Some(settings.retryAfterSeconds)
          )
        )
      case Some(slot) =>
        val created = for {
          job <- jobs.create(jobId, queryId, sessionId, p.name, routeId, digest, at)
          linked <- key match {
            case None             => Right(None)
            case Some((k, round)) =>
              val mode =
                if (cmd.mode == ResponseMode.SYNC) IdempotencyMode.SYNC else IdempotencyMode.ASYNC
              jobs.createKey(jobs.newKey(routeId, p.name, k, digest, mode, job)).map {
                case true  => None
                case false => Some((k, round)) // another request took the key first
              }
          }
        } yield (job, linked)
        created match {
          case Left(e) =>
            slot.cancel(false); gate.countDown()
            jobs.move(jobId)(j => Option.when(!j.state.terminal)(Move(JobState.CANCELLED)))
            Left(e)
          case Right((job, Some((k, round)))) =>
            // lost the race for the key: withdraw this job and decide again from the stored key
            slot.cancel(false); gate.countDown()
            jobs.move(jobId)(j => Option.when(!j.state.terminal)(Move(JobState.CANCELLED)))
            if (round >= 3)
              Left(
                ApiError(ErrorCode.REQUEST_IN_PROGRESS, "the Idempotency-Key is contended", Some(1))
              )
            else withKey(cmd, p, routeId, digest, k, round + 1)
          case Right((job, None)) =>
            admitted = Some(job)
            gate.countDown()
            cmd.mode match {
              case ResponseMode.ASYNC =>
                runner.schedule(settings.asyncDeadlineMs) { () =>
                  if (!slot.isDone) {
                    timeOut(jobId); slot.cancel(true)
                  }
                }
                Right(QueryResult.Accepted(queryId, jobId, JobState.QUEUED, replayed = false))
              case ResponseMode.SYNC =>
                val remaining = math.max(1L, (deadline - clock.nanoTime()) / 1000000L)
                try slot.get(remaining, TimeUnit.MILLISECONDS)
                catch {
                  case _: TimeoutException =>
                    timeOut(jobId); slot.cancel(true)
                  case _: CancellationException | _: ExecutionException => ()
                  case _: InterruptedException                          =>
                    Thread.currentThread().interrupt(); timeOut(jobId); slot.cancel(true)
                }
                finished(jobId, replayed = false)
            }
        }
    }
  }

  private val timeoutError =
    JobError("WORKFLOW_TIMEOUT", "the workflow did not finish within its deadline")

  private def timeOut(jobId: String): Unit =
    jobs.move(jobId)(j =>
      Option.when(!j.state.terminal)(Move(JobState.TIMED_OUT, error = Some(timeoutError)))
    )

  /** The response of a finished (or failed) synchronous job. */
  private def finished(jobId: String, replayed: Boolean): Either[ApiError, QueryResult] =
    jobs.read(jobId).flatMap {
      case None      => Left(ApiError(ErrorCode.INTERNAL_ERROR, "the job disappeared"))
      case Some(job) => resultOf(job, replayed)
    }

  private def resultOf(job: QueryJobRecord, replayed: Boolean): Either[ApiError, QueryResult] =
    job.state match {
      case JobState.SUCCEEDED =>
        job.result.flatMap(_.answerRecord) match {
          case Some(json) => Right(QueryResult.Answered(job.queryId, job.jobId, json, replayed))
          case None => Left(ApiError(ErrorCode.INTERNAL_ERROR, "the stored answer is missing"))
        }
      case JobState.FAILED | JobState.TIMED_OUT => Left(QueryService.errorOf(job))
      case JobState.CANCELLED => Left(ApiError(ErrorCode.JOB_CANCELLED, "the query was cancelled"))
      case _                  =>
        Left(
          ApiError(ErrorCode.REQUEST_IN_PROGRESS, "the original request is still running", Some(1))
        )
    }

  /** The original outcome of a repeated request; never starts a second workflow. */
  private def replay(rec: IdempotencyRecord, p: Principal): Either[ApiError, QueryResult] =
    rec.jobId match {
      case None => Left(ApiError(ErrorCode.INTERNAL_ERROR, "the idempotency record names no job"))
      case Some(jobId) =>
        jobs.read(jobId).flatMap {
          case None =>
            Left(ApiError(ErrorCode.INTERNAL_ERROR, "the job of the idempotency record is missing"))
          case Some(job)
              if IdempotencyRecord
                .jobLinkViolations(rec, job)
                .nonEmpty || job.principal != p.name =>
            Left(
              ApiError(ErrorCode.INTERNAL_ERROR, "the idempotency record does not match its job")
            )
          case Some(job) =>
            rec.mode match {
              case IdempotencyMode.ASYNC =>
                Right(QueryResult.Accepted(job.queryId, job.jobId, job.state, replayed = true))
              case IdempotencyMode.SYNC => resultOf(job, replayed = true)
            }
        }
    }

  // ---- the worker side ------------------------------------------------------------------------

  /** Runs one admitted job on a worker thread: QUEUED -> RUNNING, the workflow, then SUCCEEDED or
    * FAILED. Each move is decided from the stored state, so a job that the deadline already timed
    * out (or that was cancelled) is left as it is and its late result is dropped.
    */
  private def execute(job: QueryJobRecord, cmd: QueryCommand, at: Instant): Unit = {
    def guardedMove(m: QueryJobRecord => Option[Move]) = jobs.move(job.jobId)(m)
    val started = guardedMove(j =>
      Option.when(j.state == JobState.QUEUED)(Move(JobState.RUNNING, Some(StageWorkflow)))
    )
    started match {
      case Right(j)
          if j.state == JobState.RUNNING && j.stage.contains(StageWorkflow) && j.version == 2 =>
        val monitor = new DownstreamMonitor
        val outcome =
          try Right(runWorkflow(cmd, j, at, monitor))
          catch { case NonFatal(_) => Left(()) }
        val move: Move = outcome match {
          case Left(_) =>
            Move(
              JobState.FAILED,
              error = Some(JobError("INTERNAL_ERROR", "the workflow failed unexpectedly"))
            )
          case Right(o) => classify(o, j, monitor)
        }
        if (move.to == JobState.SUCCEEDED) {
          guardedMove(c =>
            Option.when(c.state == JobState.RUNNING && c.stage.contains(StageWorkflow))(
              Move(JobState.RUNNING, Some(StageResult))
            )
          )
          guardedMove(c =>
            Option.when(c.state == JobState.RUNNING && c.stage.contains(StageResult))(move)
          ) match {
            case Right(done) if done.state == JobState.SUCCEEDED =>
              outcome.toOption.flatMap(_.bundle).foreach { b =>
                (b.graphEvidence ++ b.semanticContext)
                  .foreach(i => evidence.put(i.evidenceId, b.bundleId))
              }
            case _ => ()
          }
        } else guardedMove(c => Option.when(!c.state.terminal)(move))
      case _ => () // timed out or cancelled before it started
    }
  }

  private def runWorkflow(
      cmd: QueryCommand,
      job: QueryJobRecord,
      at: Instant,
      monitor: DownstreamMonitor
  ): RagOutcome =
    new CollaborationWorkflow(
      runtime.ragPorts(monitor),
      runtime.rag,
      () => at,
      () => clock.nanoTime()
    ).answer(
      RagRequest(
        job.sessionId,
        cmd.question,
        cmd.constraints,
        cmd.analysis,
        cmd.retrieval,
        cmd.output
      )
    )

  /** The job result of a workflow outcome. An abstention caused by a failing downstream port
    * (breaker refusal, port timeout, transient store or graph failure, or a graph template call
    * that failed or timed out) is a FAILED job with a typed error, not an answer; so is an answer
    * whose evidence bundle or audit record could not be stored (its links would be dead).
    */
  private def classify(o: RagOutcome, job: QueryJobRecord, m: DownstreamMonitor): Move = {
    val graphTimeouts = o.audit.graphCalls.count(_.outcome == "TIMEOUT_OR_FAILURE")
    val graphErrors = o.audit.graphCalls.count(_.outcome == "STORE_ERROR")
    val troubled = m.troubled || graphTimeouts > 0 || graphErrors > 0
    def failed(code: String, msg: String) = Move(JobState.FAILED, error = Some(JobError(code, msg)))
    if (o.queryId != job.queryId) failed("INTERNAL_ERROR", "the workflow returned another query")
    else if ((o.abstained && troubled) || o.auditStored.isLeft) {
      if (m.refusedOpen.get > 0)
        failed("DOWNSTREAM_UNAVAILABLE", "a downstream store is temporarily unavailable")
      else if (m.timeouts.get > 0 || graphTimeouts > 0)
        failed("DOWNSTREAM_TIMEOUT", "a downstream store did not answer in time")
      else failed("DOWNSTREAM_FAILURE", "a downstream store failed")
    } else
      Contracts.write(o.response) match {
        case Left(_) => failed("INTERNAL_ERROR", "the answer did not pass the answer contract")
        case Right(json) if json.getBytes("UTF-8").length > QueryJobRecord.MaxAnswerRecordBytes =>
          failed("INTERNAL_ERROR", "the answer exceeds the stored result bound")
        case Right(json) =>
          Move(
            JobState.SUCCEEDED,
            result = Some(JobResult(Hashing.textHash(json), o.bundle.map(_.bundleId), Some(json)))
          )
      }
  }
}

object QueryService {

  /** The typed error of a FAILED or TIMED_OUT job (its stored code, else `INTERNAL_ERROR`). */
  def errorOf(job: QueryJobRecord): ApiError = {
    val code =
      job.error.flatMap(e => ErrorCode.fromName(e.code)).getOrElse(ErrorCode.INTERNAL_ERROR)
    val msg = job.error.map(_.message).getOrElse("the query failed")
    ApiError(code, msg, Option.when(code.retryable)(2))
  }
}
