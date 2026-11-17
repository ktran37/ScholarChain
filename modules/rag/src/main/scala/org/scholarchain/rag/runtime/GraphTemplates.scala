package org.scholarchain.rag.runtime

import java.util.concurrent.{Callable, CancellationException, Future, LinkedBlockingQueue}
import java.util.concurrent.{Semaphore, ThreadFactory}
import java.util.concurrent.{ExecutionException, ThreadPoolExecutor, TimeUnit, TimeoutException}
import java.util.concurrent.atomic.AtomicInteger

import scala.util.control.NonFatal

import org.scholarchain.core.ScholarPickler
import org.scholarchain.rag.safety.PortFaults
import org.scholarchain.storage.api.*

/** One fixed, named, read-only openCypher template. User text never becomes query text: a template
  * is a constant, every value reaches it as a `$parameter` (`ParameterizedQuery.of` refuses string
  * literals and write clauses), and `parameters` lists the only names it accepts.
  *
  * @param maxRows
  *   the row bound: a call asks for at most `maxRows` rows (`LIMIT $limit` with `limit + 1` rows
  *   fetched to detect truncation, and `ParameterizedQuery.maxRows`)
  * @param maxListSize
  *   the largest list parameter (`IN $researcherIds` and similar)
  */
final case class GraphTemplate(
    name: String,
    text: String,
    parameters: Vector[String],
    maxRows: Int,
    maxListSize: Int,
    purpose: String
)

/** The template set `rag-graph-templates/2`. Neptune openCypher; `id(n)` is the node or edge `:ID`
  * (equal to the stable ID; storage `NeptuneCsv` loads no ID space). Graph reads do NOT filter on
  * the active run's `runId` (Phase 7 read contract: the graph serves the latest loaded run); every
  * template returns the `runId` of the element that admits each row (`runId`, plus `topicRunId` for
  * the topic edge, or the list `runIds` for an aggregate over edges), and `BoundedGraph` records
  * every such run in the audit's `graphElementRunIds`. Run-scoped evidence (edge support, metric
  * records) is read from DynamoDB under the active run.
  *
  * Versions: set `/2` (Phase 9 repair 01) replaced four templates whose text changed: D1 (they
  * returned no run): `coauthor-context/2`, `window-researchers/2`, `topic-researchers/2`; and D1
  * plus P9-F05 (affiliation years): `institution-researchers/2`. The other five keep their `/1`
  * text and name. Set `rag-graph-templates/1` is frozen and no longer served. The four replaced
  * `/1` texts are kept in the frozen record `prompts/graph-templates/rag-graph-templates-v1.md`
  * (sha256 pinned by `Repair05Spec`). That record is a reconstruction, not the verbatim bytes: the
  * `/1` texts were replaced in Phase 9 repair 01, before Phase 9 was first committed (820ee3d,
  * whose template set is already `/2`), so no commit holds the `/1` file (a Phase 9 repair 05
  * correction of this comment, D7, restated in Phase 11 repair 01, P11-R1-17); each text is the
  * `/2` text minus the additions repair 01 documented, checked by the spec.
  */
object GraphTemplates {

  val ResearcherById: GraphTemplate = GraphTemplate(
    "researcher-by-id/1",
    "MATCH (r:Researcher) WHERE id(r) IN $researcherIds " +
      "RETURN id(r) AS researcherId, r.displayName AS displayName, " +
      "r.normalizedName AS normalizedName, r.identityConfidence AS identityConfidence, " +
      "r.resolutionPolicyVersion AS resolutionPolicyVersion, r.runId AS runId " +
      "ORDER BY researcherId LIMIT $limit",
    Vector("researcherIds", "limit"),
    101,
    100,
    "researcher nodes by canonical ID"
  )

  val ResearchersByName: GraphTemplate = GraphTemplate(
    "researchers-by-name/1",
    "MATCH (r:Researcher) WHERE r.normalizedName = $normalizedName " +
      "OR r.normalizedName ENDS WITH $surnameSuffix " +
      "RETURN id(r) AS researcherId, r.displayName AS displayName, " +
      "r.normalizedName AS normalizedName, r.identityConfidence AS identityConfidence, " +
      "r.resolutionPolicyVersion AS resolutionPolicyVersion, r.runId AS runId " +
      "ORDER BY researcherId LIMIT $limit",
    Vector("normalizedName", "surnameSuffix", "limit"),
    201,
    0,
    "researcher nodes whose folded name equals the query or shares its surname"
  )

  val ResearcherAffiliations: GraphTemplate = GraphTemplate(
    "researcher-affiliations/1",
    "MATCH (r:Researcher)-[a:AFFILIATED_WITH]->(i:Institution) WHERE id(r) IN $researcherIds " +
      "RETURN id(r) AS researcherId, id(i) AS institutionId, i.name AS institutionName, " +
      "a.lastKnown AS lastKnown, a.firstYear AS firstYear, a.lastYear AS lastYear, " +
      "a.runId AS runId ORDER BY researcherId, institutionId LIMIT $limit",
    Vector("researcherIds", "limit"),
    201,
    100,
    "institutions of researchers (identity context)"
  )

  val CoauthorContext: GraphTemplate = GraphTemplate(
    "coauthor-context/2",
    "MATCH (a:Researcher)-[e:COAUTHORED_WITH]-(b:Researcher) WHERE id(a) IN $researcherIds " +
      "RETURN id(a) AS fromId, id(b) AS toId, b.displayName AS toName, " +
      "sum(e.jointPublicationCount) AS jointPublicationCount, collect(DISTINCT e.runId) AS runIds " +
      "ORDER BY fromId, jointPublicationCount DESC, toId LIMIT $limit",
    Vector("researcherIds", "limit"),
    501,
    100,
    "coauthors of researchers over every window (identity context)"
  )

  val CoauthorEdges: GraphTemplate = GraphTemplate(
    "coauthor-edges/1",
    "MATCH (a:Researcher)-[e:COAUTHORED_WITH]-(b:Researcher) WHERE id(a) IN $researcherIds " +
      "AND e.windowLabel = $windowLabel " +
      "RETURN id(a) AS fromId, id(b) AS toId, b.displayName AS toName, id(e) AS edgeId, " +
      "e.jointPublicationCount AS jointPublicationCount, " +
      "e.firstCollaborationYear AS firstYear, e.lastCollaborationYear AS lastYear, " +
      "e.runId AS runId ORDER BY fromId, jointPublicationCount DESC, toId LIMIT $limit",
    Vector("researcherIds", "windowLabel", "limit"),
    10000,
    1000,
    "COAUTHORED_WITH edges of researchers in one window (direct coauthors, path expansion)"
  )

  val WorksByIds: GraphTemplate = GraphTemplate(
    "works-by-ids/1",
    "MATCH (w:Work) WHERE id(w) IN $workIds " +
      "RETURN id(w) AS workId, w.title AS title, w.year AS year, " +
      "w.authorCount AS authorCount, w.runId AS runId ORDER BY workId LIMIT $limit",
    Vector("workIds", "limit"),
    101,
    100,
    "publication nodes by work ID"
  )

  val WindowResearchers: GraphTemplate = GraphTemplate(
    "window-researchers/2",
    "MATCH (r:Researcher)-[a:AUTHORED]->(w:Work) " +
      "WHERE a.year >= $startYear AND a.year <= $endYear " +
      "RETURN DISTINCT id(r) AS researcherId, a.runId AS runId ORDER BY researcherId LIMIT $limit",
    Vector("startYear", "endYear", "limit"),
    5001,
    0,
    "every researcher with a publication in a window (ranking candidates)"
  )

  val TopicResearchers: GraphTemplate = GraphTemplate(
    "topic-researchers/2",
    "MATCH (r:Researcher)-[a:AUTHORED]->(w:Work)-[h:HAS_TOPIC]->(t:Topic) " +
      "WHERE t.normalizedLabel CONTAINS $topic AND a.year >= $startYear AND a.year <= $endYear " +
      "RETURN DISTINCT id(r) AS researcherId, id(t) AS topicId, t.label AS topicLabel, " +
      "a.runId AS runId, h.runId AS topicRunId " +
      "ORDER BY researcherId, topicId LIMIT $limit",
    Vector("topic", "startYear", "endYear", "limit"),
    5001,
    0,
    "researchers with a publication on a topic in a window (topic filter)"
  )

  val InstitutionResearchers: GraphTemplate = GraphTemplate(
    "institution-researchers/2",
    "MATCH (r:Researcher)-[a:AFFILIATED_WITH]->(i:Institution) " +
      "WHERE i.normalizedName CONTAINS $institution " +
      "RETURN DISTINCT id(r) AS researcherId, id(i) AS institutionId, " +
      "i.name AS institutionName, a.firstYear AS firstYear, a.lastYear AS lastYear, " +
      "a.runId AS runId ORDER BY researcherId, institutionId, firstYear LIMIT $limit",
    Vector("institution", "limit"),
    5001,
    0,
    "affiliations of researchers with an institution, with their years (institution filter)"
  )

  val all: Vector[GraphTemplate] = Vector(
    ResearcherById,
    ResearchersByName,
    ResearcherAffiliations,
    CoauthorContext,
    CoauthorEdges,
    WorksByIds,
    WindowResearchers,
    TopicResearchers,
    InstitutionResearchers
  )

  def byText(text: String): Option[GraphTemplate] = all.find(_.text == text)
  def byName(name: String): Option[GraphTemplate] = all.find(_.name == name)
}

/** One template call, as the audit records it. */
final case class GraphCallRecord(
    template: String,
    rows: Int,
    truncated: Boolean,
    elapsedMs: Long,
    outcome: String
)

object GraphCallRecord {
  given rw: ScholarPickler.ReadWriter[GraphCallRecord] = ScholarPickler.macroRW
}

/** Rows of one call; `truncated` when more rows than `limit` exist. */
final case class GraphRows(rows: Vector[Map[String, GraphValue]], truncated: Boolean)

/** Why a bounded graph call gave no rows (Phase 11 repair 01, P11-R1-11). The audit records each of
  * them as the call outcome `TIMEOUT_OR_FAILURE` (the outcome word services classify on); the error
  * text of `BoundedGraph.run` starts with the code (`<template>: <CODE>: <detail>`); the detail is
  * a fixed text holding at most the timeout, the bound or an exception's class name (never its
  * message), and the audit names `rag-port-failure/1` when one was stated (Phase 11 repair 18,
  * P11-R2-03).
  */
enum GraphCallFailure {

  /** No answer within the timeout; the call is cancelled (its thread interrupted). */
  case GRAPH_TIMEOUT

  /** `GraphCallRunner.maxInFlight` calls are running (calls that ignored the interrupt after their
    * timeout still hold a thread); the call is refused at once, nothing is started.
    */
  case GRAPH_SATURATED

  /** The port threw. */
  case GRAPH_FAILED

  /** The calling thread was interrupted while it waited; the call is cancelled and the caller's
    * interrupt flag is set again.
    */
  case GRAPH_INTERRUPTED
}

/** The bounded executor of graph calls: at most `maxInFlight` calls run at once, each on one of at
  * most `maxInFlight` daemon threads (idle threads end after 30 s). A call holds its slot until its
  * body really ends, so a port that ignores the interrupt after a timeout keeps its slot, and once
  * every slot is held a new call fails fast with `GRAPH_SATURATED` instead of starting another
  * thread (P11-R1-11: the former unbounded cached pool grew one thread per stalled call).
  */
final class GraphCallRunner private[runtime] (
    val maxInFlight: Int,
    threadName: String,
    beforeStart: () => Unit
) {
  require(maxInFlight >= 1, "maxInFlight must be at least 1")

  /** A runner. `beforeStart` (tests only) runs on the worker after the executor took the task and
    * before the call's state moves to RUNNING, the window of P11-R2-05.
    */
  def this(maxInFlight: Int, threadName: String) = this(maxInFlight, threadName, () => ())

  private val slots = new Semaphore(maxInFlight)
  private val pool: ThreadPoolExecutor = {
    val p = new ThreadPoolExecutor(
      maxInFlight,
      maxInFlight,
      30L,
      TimeUnit.SECONDS,
      new LinkedBlockingQueue[Runnable](),
      new ThreadFactory {
        def newThread(r: Runnable): Thread = {
          val t = new Thread(r, threadName)
          t.setDaemon(true)
          t
        }
      }
    )
    p.allowCoreThreadTimeOut(true)
    p
  }

  /** Calls holding a slot now (running, or abandoned after a timeout and not yet ended). */
  def inFlight: Int = maxInFlight - slots.availablePermits()

  /** Threads of the executor now (never more than `maxInFlight`). */
  def threads: Int = pool.getPoolSize

  /** `body` on a bounded daemon thread, or the typed failure with a fixed detail. */
  def call[A](timeoutMs: Int)(body: => A): Either[(GraphCallFailure, String), A] =
    if (!slots.tryAcquire())
      Left((GraphCallFailure.GRAPH_SATURATED, s"$maxInFlight graph calls are in flight"))
    else {
      // one atomic state per call (Phase 11 repair 18, P11-R2-05): PENDING, then exactly one of
      // RUNNING (the worker won: the body runs and its own finally frees the slot) or ABANDONED
      // (the caller won: it frees the slot, and the body never runs). A cancel between the
      // executor's state check and the body's start can therefore no longer free the slot of a
      // body that then runs anyway.
      val state = new AtomicInteger(GraphCallRunner.Pending)
      def abandon(): Unit =
        if (state.compareAndSet(GraphCallRunner.Pending, GraphCallRunner.Abandoned))
          slots.release()
      def cancel(f: Future[A]): Unit = { f.cancel(true); abandon() }
      val task = new Callable[A] {
        def call(): A = {
          beforeStart()
          if (!state.compareAndSet(GraphCallRunner.Pending, GraphCallRunner.Running))
            throw new CancellationException("the call was abandoned before its body started")
          try body
          finally slots.release()
        }
      }
      val submitted =
        try Right(pool.submit(task))
        catch { case NonFatal(e) => abandon(); Left(e) }
      submitted match {
        case Left(e) =>
          Left((GraphCallFailure.GRAPH_FAILED, s"the query failed: ${e.getClass.getSimpleName}"))
        case Right(f) =>
          try Right(f.get(timeoutMs.toLong, TimeUnit.MILLISECONDS))
          catch {
            case _: TimeoutException =>
              cancel(f); Left((GraphCallFailure.GRAPH_TIMEOUT, s"no answer within $timeoutMs ms"))
            case e: ExecutionException =>
              val cause = Option(e.getCause).map(_.getClass.getSimpleName).getOrElse("unknown")
              Left((GraphCallFailure.GRAPH_FAILED, s"the query failed: $cause"))
            case _: InterruptedException =>
              cancel(f)
              Thread.currentThread().interrupt()
              Left((GraphCallFailure.GRAPH_INTERRUPTED, "the caller was interrupted"))
            case NonFatal(e) =>
              cancel(f)
              Left(
                (GraphCallFailure.GRAPH_FAILED, s"the query failed: ${e.getClass.getSimpleName}")
              )
          }
      }
    }
}

object GraphCallRunner {

  /** The states of one call (`GraphCallRunner.call`). */
  private val Pending = 0
  private val Running = 1
  private val Abandoned = 2
}

/** Runs templates only, with the bounds of each: list parameters at most `maxListSize`, at most
  * `limit` rows (`limit + 1` fetched to detect truncation, never more than `maxRows`), and the
  * configured timeout (`neptune.queryTimeoutMs`). The timeout is enforced on the caller's side: the
  * call runs on a bounded daemon thread (`GraphCallRunner`, by default `BoundedGraph.Shared`) and
  * is abandoned (and interrupted) when it does not answer in time, so a slow store cannot hold the
  * workflow, and a store that ignores the interrupt cannot grow threads without bound. The
  * storageApi `ParameterizedQuery` has no timeout field, so the server-side timeout is the
  * adapter's (recorded as a storage-engineer item).
  */
final class BoundedGraph(
    graph: GraphQuery,
    timeoutMs: Int,
    nanoTime: () => Long,
    runner: GraphCallRunner = BoundedGraph.Shared
) {

  private val calls = Vector.newBuilder[GraphCallRecord]
  private val runs = scala.collection.mutable.LinkedHashSet.empty[String]

  def records: Vector[GraphCallRecord] = calls.result()

  /** Every graph element run ID the calls returned (`runId`, `*RunId`, `runIds` columns). */
  def elementRunIds: Vector[String] = runs.toVector.sorted

  private def record(rows: Vector[Map[String, GraphValue]]): Unit =
    rows.foreach(_.foreach {
      case (k, GraphValue.GString(v)) if (k == "runId" || k.endsWith("RunId")) && v != null =>
        if (org.scholarchain.core.IdFormat.isRunId(v)) runs += v
      case ("runIds", GraphValue.GList(vs)) =>
        vs.foreach {
          case GraphValue.GString(v) if v != null && org.scholarchain.core.IdFormat.isRunId(v) =>
            runs += v
          case _ => ()
        }
      case _ => ()
    })

  def run(
      t: GraphTemplate,
      params: Map[String, GraphValue],
      limit: Int
  ): Either[String, GraphRows] = {
    val start = nanoTime()
    def done(rows: Int, truncated: Boolean, outcome: String): Unit =
      calls += GraphCallRecord(t.name, rows, truncated, (nanoTime() - start) / 1000000L, outcome)
    val lists = params.values.collect { case GraphValue.GList(vs) => vs.size }
    if (!GraphTemplates.all.contains(t)) {
      done(0, false, "UNKNOWN_TEMPLATE"); Left("unknown template")
    } else if (limit < 1 || limit + 1 > t.maxRows) {
      done(0, false, "LIMIT_REFUSED"); Left(s"${t.name}: limit must be within 1..${t.maxRows - 1}")
    } else if (lists.exists(_ > t.maxListSize)) {
      done(0, false, "LIST_REFUSED"); Left(s"${t.name}: a list parameter exceeds ${t.maxListSize}")
    } else if (params.keySet + "limit" != t.parameters.toSet) {
      done(0, false, "PARAMETERS_REFUSED");
      Left(s"${t.name}: parameters must be ${t.parameters.mkString(", ")}")
    } else
      ParameterizedQuery.of(
        t.text,
        params + ("limit" -> GraphValue.GLong(limit + 1L)),
        limit + 1
      ) match {
        // fixed texts only, never the port's message (rag-port-failure/1, Phase 11 repair 16)
        case Left(_) =>
          done(0, false, "QUERY_REFUSED"); Left(s"${t.name}: ${BoundedGraph.QueryRefusedText}")
        case Right(q) =>
          runner.call(timeoutMs)(graph.run(q)) match {
            case Left((code, why)) =>
              done(0, false, "TIMEOUT_OR_FAILURE"); Left(s"${t.name}: $code: $why")
            case Right(Left(e)) =>
              done(0, false, "STORE_ERROR")
              Left(s"${t.name}: ${PortFaults.text(PortFaults.Port.GRAPH, e)}")
            case Right(Right(rows)) =>
              val bounded = rows.take(limit)
              record(bounded)
              done(bounded.size, rows.size > limit, "OK")
              Right(GraphRows(bounded, rows.size > limit))
          }
      }
  }
}

object BoundedGraph {

  /** The fixed text of a template call that storageApi refused to build (`QUERY_REFUSED`). */
  val QueryRefusedText: String = "the parameterized query was refused before it was sent"

  /** Graph calls in flight in one JVM through the shared runner: twice the services' largest
    * workflow pool (64 workers, `ServiceSettings`), so the graph explorer routes have room too.
    */
  val MaxInFlight: Int = 128

  /** The runner of every `BoundedGraph` that is not given one. */
  val Shared: GraphCallRunner = new GraphCallRunner(MaxInFlight, "rag-graph-query")

  /** `body` on the shared bounded runner, or `Left("<CODE>: <detail>")`. */
  def withTimeout[A](timeoutMs: Int)(body: => A): Either[String, A] =
    Shared.call(timeoutMs)(body).left.map((code, why) => s"$code: $why")

  /** Text of a string column, when it is one. */
  def str(row: Map[String, GraphValue], k: String): Option[String] =
    row.get(k).collect { case GraphValue.GString(s) if s != null => s }

  /** A whole-number column (`GLong`, or a `GDouble` holding a whole number). */
  def long(row: Map[String, GraphValue], k: String): Option[Long] = row.get(k).collect {
    case GraphValue.GLong(n)                            => n
    case GraphValue.GDouble(d) if d.isWhole && !d.isNaN => d.toLong
  }

  def double(row: Map[String, GraphValue], k: String): Option[Double] = row.get(k).collect {
    case GraphValue.GDouble(d) if !d.isNaN && !d.isInfinite => d
    case GraphValue.GLong(n)                                => n.toDouble
  }

  def bool(row: Map[String, GraphValue], k: String): Option[Boolean] =
    row.get(k).collect { case GraphValue.GBool(b) => b }

  def strings(xs: Iterable[String]): GraphValue =
    GraphValue.GList(xs.toVector.map(GraphValue.GString(_)))
}
