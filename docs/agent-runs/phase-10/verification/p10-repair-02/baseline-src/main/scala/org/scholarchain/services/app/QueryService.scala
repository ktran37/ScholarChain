package org.scholarchain.services.app

import java.time.Instant
import java.util.concurrent.{
  CancellationException,
  ConcurrentHashMap,
  CountDownLatch,
  ExecutionException,
  ScheduledFuture,
  Semaphore,
  TimeUnit,
  TimeoutException
}
import java.util.concurrent.atomic.{AtomicBoolean, AtomicInteger, AtomicReference}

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

  /** The bounded pool that runs every port call under its deadline (finding 12). */
  val timed: TimedPool = new TimedPool(settings.timedThreads, "services-downstream")

  private def breaker(name: String, timeoutMs: Long) =
    new CircuitBreaker(
      name,
      settings.breakerFailures,
      settings.breakerOpenMs,
      trialLeaseMs = math.max(settings.breakerOpenMs, 2 * timeoutMs + 1000)
    )
  val graphBreaker: CircuitBreaker = breaker("graph", settings.graphTimeoutMs)
  val storeBreaker: CircuitBreaker = breaker("key-value", settings.kvTimeoutMs)
  val semanticBreaker: CircuitBreaker = breaker("semantic", settings.kvTimeoutMs)

  def breakers: Vector[CircuitBreaker] = Vector(graphBreaker, storeBreaker, semanticBreaker)

  private val retry = RetryPolicy(settings.readAttempts, settings.backoffMs, settings.maxBackoffMs)
  val graphGuard: Guard = Guard(graphBreaker, settings.graphTimeoutMs, retry, timed)
  val storeGuard: Guard = Guard(storeBreaker, settings.kvTimeoutMs, retry, timed)
  val semanticGuard: Guard = Guard(semanticBreaker, settings.kvTimeoutMs, retry, timed)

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

/** `(principal, evidenceId) -> bundleId` of every stored answer (in-process, bounded, most recent
  * wins per caller). The `EvidenceBundle` table is keyed by bundle only, so
  * `GET /v1/evidence/{evidenceId}` needs this index; a durable index needs a storage table
  * (recorded follow-up, not in this phase). Keyed by caller: the same evidence ID found by two
  * callers' queries is looked up in each caller's own bundle (finding 9).
  */
final class EvidenceIndex(maxEntries: Int) {
  private val map = new java.util.LinkedHashMap[(String, String), String](1024, 0.75f, true) {
    override def removeEldestEntry(e: java.util.Map.Entry[(String, String), String]): Boolean =
      this.size() > maxEntries
  }
  def put(principal: String, evidenceId: String, bundleId: String): Unit =
    synchronized(map.put((principal, evidenceId), bundleId))
  def get(principal: String, evidenceId: String): Option[String] =
    synchronized(Option(map.get((principal, evidenceId))))
  def size: Int = synchronized(map.size())
}

/** The query application service: idempotency, job records, admission, the synchronous and
  * asynchronous paths, deadlines, and the mapping of a workflow outcome to a job result. The
  * Graph-RAG work itself is `CollaborationWorkflow.answer` (rag); nothing here plans, retrieves,
  * synthesizes or verifies.
  *
  * Every admitted job reaches a terminal state (finding 2): each one, synchronous or asynchronous,
  * has a watchdog at its deadline that moves it to TIMED_OUT when the STORED record is not terminal
  * (whatever the worker did); every job write the store refuses is decided again later from the
  * stored record (`reconcile`, doubling delays up to `reconcileMaxMs`, until the job is terminal or
  * expired), never dropped and never retried blind; shutdown moves what is left to FAILED.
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

  /** Synchronous queries holding an HTTP worker now, at most `maxSyncWaits` (finding 5). */
  private val syncWaits = new Semaphore(settings.maxSyncWaits)

  /** Jobs this process admitted that are not known to be terminal, with their watchdog. */
  private val active = new ConcurrentHashMap[String, Option[ScheduledFuture[?]]]()
  private val reconciling = new AtomicInteger(0)
  private val stopping = new AtomicBoolean(false)

  def activeJobs: Int = active.size
  def reconcilingJobs: Int = reconciling.get
  def syncWaitsInUse: Int = settings.maxSyncWaits - syncWaits.availablePermits()
  def isStopping: Boolean = stopping.get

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
      out <- holdingSyncWait(cmd.mode) {
        clientKey match {
          case None    => start(cmd, principal, routeId, digest, None)
          case Some(k) => withKey(cmd, principal, routeId, digest, k, 1)
        }
      }
    } yield out

  /** A synchronous submission holds one of `maxSyncWaits` permits for its whole wait; without a
    * permit it is refused before anything is written, so synchronous waits never take every HTTP
    * worker (finding 5).
    */
  private def holdingSyncWait(mode: ResponseMode)(
      body: => Either[ApiError, QueryResult]
  ): Either[ApiError, QueryResult] =
    if (mode != ResponseMode.SYNC) body
    else if (!syncWaits.tryAcquire())
      Left(
        ApiError(
          ErrorCode.QUEUE_FULL,
          "too many synchronous queries are waiting; retry later or use asynchronous mode",
          Some(settings.retryAfterSeconds)
        )
      )
    else
      try body
      finally syncWaits.release()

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

  /** What the creation step of `start` decided. */
  private enum Created {
    case Ready(job: QueryJobRecord)
    case LostKey(key: String, round: Int)
    case Failed(error: ApiError, cancelOwnJob: Boolean)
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
    // the gate runs before any write: a full runner leaves no job or key behind. The worker waits
    // for the decision at most the async deadline, and the decision is always signalled (finding 8)
    val gate = new CountDownLatch(1)
    val admitted = new AtomicReference[Option[QueryJobRecord]](None)
    val writeFailure = new AtomicReference[Option[ApiError]](None)
    runner.trySubmit { () =>
      if (gate.await(settings.asyncDeadlineMs, TimeUnit.MILLISECONDS))
        admitted.get.foreach(job => writeFailure.set(execute(job, cmd, at)))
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
        // this request owns a stored job only when every identity field is its own
        def owns(j: QueryJobRecord): Boolean =
          j.queryId == queryId && j.principal == p.name && j.requestDigest == digest &&
            j.createdAt == at
        val cancelOwn: QueryJobRecord => Option[Move] =
          j => Option.when(!j.state.terminal && owns(j))(Move(JobState.CANCELLED))
        val created: Created =
          try {
            val c = decideCreation(cmd, p, routeId, digest, key, jobId, queryId, sessionId, at)
            c match {
              case Created.Ready(job) =>
                active.put(jobId, None)
                admitted.set(Some(job))
              case _ => slot.cancel(false)
            }
            c
          } catch {
            case scala.util.control.NonFatal(e) => slot.cancel(false); throw e
          } finally gate.countDown()
        created match {
          case Created.Failed(e, cancelOwnJob) =>
            if (cancelOwnJob) { settle(jobId, cancelOwn); () }
            Left(e)
          case Created.LostKey(k, round) =>
            // lost the race for the key: withdraw this job and decide again from the stored key
            settle(jobId, cancelOwn)
            if (round >= 3)
              Left(
                ApiError(ErrorCode.REQUEST_IN_PROGRESS, "the Idempotency-Key is contended", Some(1))
              )
            else withKey(cmd, p, routeId, digest, k, round + 1)
          case Created.Ready(_) =>
            val untilDeadline = math.max(0L, (deadline - clock.nanoTime()) / 1000000L)
            val watchdog = runner.schedule(untilDeadline)(() => deadlineReached(jobId, slot))
            if (watchdog.isDefined && active.replace(jobId, None, watchdog) == false)
              watchdog.foreach(_.cancel(false)) // the job already landed terminal
            cmd.mode match {
              case ResponseMode.ASYNC =>
                Right(QueryResult.Accepted(queryId, jobId, JobState.QUEUED, replayed = false))
              case ResponseMode.SYNC =>
                val remaining = math.max(1L, (deadline - clock.nanoTime()) / 1000000L)
                val timedOut =
                  try { slot.get(remaining, TimeUnit.MILLISECONDS); false }
                  catch {
                    case _: TimeoutException                              => true
                    case _: CancellationException | _: ExecutionException => false
                    case _: InterruptedException                          =>
                      Thread.currentThread().interrupt(); true
                  }
                if (timedOut) {
                  settle(jobId, timeOutDecide); slot.cancel(true)
                  finished(jobId, replayed = false) match {
                    case Left(e) if e.code == ErrorCode.REQUEST_IN_PROGRESS =>
                      Left(QueryService.timeoutApiError) // the TIMED_OUT write is being reconciled
                    case other => other
                  }
                } else
                  writeFailure.get match {
                    // the workflow ended but its job write was refused: the job is reconciled
                    // later; a same-key retry then replays the reconciled outcome
                    case Some(e) => Left(e)
                    case None    => finished(jobId, replayed = false)
                  }
            }
        }
    }
  }

  /** Creates the job and, with a key, the idempotency record. An ambiguous key write (it may have
    * landed) is resolved by reading the key again before anything is cancelled (finding 4).
    */
  private def decideCreation(
      cmd: QueryCommand,
      p: Principal,
      routeId: String,
      digest: String,
      key: Option[(String, Int)],
      jobId: String,
      queryId: String,
      sessionId: String,
      at: Instant
  ): Created =
    jobs.create(jobId, queryId, sessionId, p.name, routeId, digest, at) match {
      case Left(JobStore.CreateError(e, ambiguous)) => Created.Failed(e, cancelOwnJob = ambiguous)
      case Right(job)                               =>
        key match {
          case None             => Created.Ready(job)
          case Some((k, round)) =>
            val mode =
              if (cmd.mode == ResponseMode.SYNC) IdempotencyMode.SYNC else IdempotencyMode.ASYNC
            jobs.createKey(jobs.newKey(routeId, p.name, k, digest, mode, job)) match {
              case Right(true)  => Created.Ready(job)
              case Right(false) => Created.LostKey(k, round) // another request took the key first
              case Left(e)      =>
                jobs
                  .keyItem(routeId, p.name, k)
                  .map(stored =>
                    IdempotencyRecord.decide(stored, routeId, p.name, k, digest, clock.now())
                  ) match {
                  case Right(Right(IdempotencyDecision.Replay(rec)))
                      if rec.jobId.contains(job.jobId) =>
                    Created.Ready(job) // our key landed after all
                  case Right(Right(IdempotencyDecision.Absent)) =>
                    Created.Failed(e, cancelOwnJob = true)
                  case Right(Right(_)) => Created.LostKey(k, round)
                  case _               => Created.Failed(e, cancelOwnJob = true)
                }
            }
        }
    }

  private val timeoutError =
    JobError("WORKFLOW_TIMEOUT", "the workflow did not finish within its deadline")

  private val timeOutDecide: QueryJobRecord => Option[Move] =
    j => Option.when(!j.state.terminal)(Move(JobState.TIMED_OUT, error = Some(timeoutError)))

  /** The deadline of a job: decided from the STORED record, whatever the worker did (finding 2). */
  private def deadlineReached(jobId: String, slot: java.util.concurrent.Future[?]): Unit = {
    active.computeIfPresent(jobId, (_, _) => None)
    settle(jobId, timeOutDecide)
    if (!slot.isDone) slot.cancel(true)
  }

  // ---- settling job writes --------------------------------------------------------------------

  private def landed(j: QueryJobRecord): Unit =
    if (j.state.terminal) Option(active.remove(j.jobId)).flatten.foreach(_.cancel(false))

  /** One move of a job, decided from the stored record. A refused write is reconciled later. */
  private def settle(
      jobId: String,
      decide: QueryJobRecord => Option[Move],
      onLanded: QueryJobRecord => Unit = _ => ()
  ): Either[ApiError, QueryJobRecord] = {
    val r = jobs.move(jobId)(decide)
    r match {
      case Right(j)                                     => landed(j); onLanded(j)
      case Left(e) if e.code == ErrorCode.JOB_NOT_FOUND => active.remove(jobId); ()
      case Left(_) => reconcile(jobId, decide, onLanded, 1, clock.nanoTime())
    }
    r
  }

  private def reconcile(
      jobId: String,
      decide: QueryJobRecord => Option[Move],
      onLanded: QueryJobRecord => Unit,
      attempt: Int,
      since: Long
  ): Unit = {
    val delay =
      math.min(settings.reconcileMaxMs, settings.reconcileBaseMs << math.min(attempt - 1, 20))
    reconciling.incrementAndGet()
    val scheduled = runner.schedule(delay) { () =>
      try
        jobs.move(jobId)(decide) match {
          case Right(j)                                     => landed(j); onLanded(j)
          case Left(e) if e.code == ErrorCode.JOB_NOT_FOUND => active.remove(jobId); ()
          case Left(_)                                      =>
            // give up only when the job has certainly expired (its TTL bounds the horizon)
            if ((clock.nanoTime() - since) / 1000000L < settings.jobTtlSeconds * 1000L)
              reconcile(jobId, decide, onLanded, attempt + 1, since)
        }
      finally { reconciling.decrementAndGet(); () }
    }
    if (scheduled.isEmpty) reconciling.decrementAndGet()
  }

  /** The response of a finished (or failed) synchronous job. */
  private def finished(jobId: String, replayed: Boolean): Either[ApiError, QueryResult] =
    jobs.read(jobId).flatMap {
      case None => Left(ApiError(ErrorCode.INTERNAL_ERROR, "the job disappeared"))
      case Some(job) if !job.state.terminal && stopping.get =>
        Left(ApiError(ErrorCode.NOT_READY, "the service is shutting down", Some(5)))
      case Some(job) => resultOf(job, replayed)
    }

  private def resultOf(job: QueryJobRecord, replayed: Boolean): Either[ApiError, QueryResult] =
    job.state match {
      case JobState.SUCCEEDED =>
        job.result.flatMap(_.answerRecord) match {
          case Some(json) => Right(QueryResult.Answered(job.queryId, job.jobId, json, replayed))
          case None => Left(ApiError(ErrorCode.INTERNAL_ERROR, "the stored answer is missing"))
        }
      case JobState.FAILED | JobState.TIMED_OUT | JobState.CANCELLED if replayed =>
        Left(QueryService.replayedFailure(job))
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

  // ---- shutdown -------------------------------------------------------------------------------

  /** Graceful stop (finding 12): refuse new work, cancel queued workflows, give running ones up to
    * `shutdownDrainMs`, then move every job of this process still QUEUED or RUNNING to FAILED
    * (`NOT_READY`, retryable with a new key). One pass, no reconcile (the process is ending).
    */
  def shutdown(): Unit =
    if (stopping.compareAndSet(false, true)) {
      runner.drain(settings.shutdownDrainMs)
      val shutDown = Move(
        JobState.FAILED,
        error = Some(JobError("NOT_READY", "the service shut down before the query finished"))
      )
      active.keySet.forEach { jobId =>
        jobs.move(jobId)(j => Option.when(!j.state.terminal)(shutDown)).foreach(landed)
      }
    }

  // ---- the worker side ------------------------------------------------------------------------

  /** Runs one admitted job on a worker thread: QUEUED -> RUNNING, the workflow, then SUCCEEDED or
    * FAILED. Each move is decided from the stored state, so a job that the deadline already timed
    * out (or that was cancelled) is left as it is and its late result is dropped. Returns the error
    * of a terminal write the store refused (the write is reconciled later, never dropped).
    */
  private def execute(job: QueryJobRecord, cmd: QueryCommand, at: Instant): Option[ApiError] = {
    val started = jobs.move(job.jobId)(j =>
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
        val result =
          if (move.to == JobState.SUCCEEDED) {
            // the stage change is observability only: its refusal does not block the result
            jobs.move(job.jobId)(c =>
              Option.when(c.state == JobState.RUNNING && c.stage.contains(StageWorkflow))(
                Move(JobState.RUNNING, Some(StageResult))
              )
            )
            val index: QueryJobRecord => Unit = done =>
              if (done.state == JobState.SUCCEEDED)
                outcome.toOption.flatMap(_.bundle).foreach { b =>
                  (b.graphEvidence ++ b.semanticContext)
                    .foreach(i => evidence.put(job.principal, i.evidenceId, b.bundleId))
                }
            settle(job.jobId, c => Option.when(c.state == JobState.RUNNING)(move), index)
          } else settle(job.jobId, c => Option.when(!c.state.terminal)(move))
        result.left.toOption
      case Right(other) => landed(other); None // timed out or cancelled before it started
      case Left(e) if e.code == ErrorCode.JOB_NOT_FOUND => active.remove(job.jobId); None
      case Left(e)                                      =>
        // the start could not be recorded: the workflow is not run, the job fails with the error
        val failed = Move(
          JobState.FAILED,
          error = Some(JobError(e.code.toString, "the job store refused the start of the job"))
        )
        settle(job.jobId, c => Option.when(!c.state.terminal)(failed))
        Some(e)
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

  val timeoutApiError: ApiError = ApiError(
    ErrorCode.WORKFLOW_TIMEOUT,
    "the workflow did not finish within its deadline",
    Some(2)
  )

  val ReplayedFailureMessage: String =
    "the original request with this Idempotency-Key did not succeed and is not run again; " +
      "send a new Idempotency-Key to try again"

  val ReplayedCancelMessage: String =
    "the original request with this Idempotency-Key was cancelled and is not run again; " +
      "send a new Idempotency-Key to try again"

  /** A same-key replay of a FAILED, TIMED_OUT or CANCELLED job (finding 4): the original code and
    * status, `retryable: false`, no `Retry-After` (a retry with the same key can only replay this
    * again), a fixed message that asks for a new key, and `Idempotency-Replayed: true`.
    */
  def replayedFailure(job: QueryJobRecord): ApiError = {
    val base =
      if (job.state == JobState.CANCELLED) ApiError(ErrorCode.JOB_CANCELLED, ReplayedCancelMessage)
      else errorOf(job).copy(message = ReplayedFailureMessage)
    base.copy(
      retryAfterSeconds = None,
      retryableOverride = Some(false),
      headers = Vector("Idempotency-Replayed" -> "true")
    )
  }
}
