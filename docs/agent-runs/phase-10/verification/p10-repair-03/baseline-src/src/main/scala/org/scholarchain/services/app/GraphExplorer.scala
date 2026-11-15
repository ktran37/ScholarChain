package org.scholarchain.services.app

import java.nio.charset.StandardCharsets
import java.util.Base64

import scala.util.Try

import org.scholarchain.core.{GraphEdgeType, Hashing, IdFormat, TimeWindow}
import org.scholarchain.rag.runtime.{BoundedGraph, GraphRows, GraphTemplate, GraphTemplates}
import org.scholarchain.services.http.{ApiError, ErrorCode}
import org.scholarchain.services.resilience.{DownstreamMonitor, Timed, TimedPool}
import org.scholarchain.storage.api.{GraphQuery, GraphValue}

enum Direction {
  case in, out, both
}

/** A validated neighbourhood request. Every dimension is bounded: `depth` 1..3, `limit` 1..200,
  * edge types from the README list (only those this deployment serves), and the whole exploration
  * runs under `explorerTimeoutMs`, `explorerMaxCalls` template calls and `explorerMaxVisited`
  * nodes.
  */
final case class NeighborQuery(
    nodeId: String,
    direction: Direction,
    depth: Int,
    limit: Int,
    edgeTypes: Vector[GraphEdgeType],
    window: Option[TimeWindow],
    offset: Int
) {

  /** Digest of every parameter except the cursor: a cursor is valid only for the same query. */
  def digest: String =
    Hashing.hash32(
      "services-neighbors-cursor/1",
      nodeId,
      direction.toString,
      depth.toString,
      limit.toString,
      edgeTypes.map(_.toString).mkString(","),
      window.map(_.label).getOrElse("")
    )
}

object NeighborQuery {

  val MaxDepth: Int = 3
  val MaxLimit: Int = 200
  val DefaultLimit: Int = 50

  /** The README edge-type list; of these the deployment serves COAUTHORED_WITH and AFFILIATED_WITH
    * (the rag template set has no AUTHORED, HAS_TOPIC or PUBLISHED_IN neighbourhood template).
    */
  val Listed: Vector[GraphEdgeType] = Vector(
    GraphEdgeType.COAUTHORED_WITH,
    GraphEdgeType.AUTHORED,
    GraphEdgeType.HAS_TOPIC,
    GraphEdgeType.AFFILIATED_WITH,
    GraphEdgeType.PUBLISHED_IN
  )
  val Served: Set[GraphEdgeType] = Set(GraphEdgeType.COAUTHORED_WITH, GraphEdgeType.AFFILIATED_WITH)

  private def invalid(msg: String) = Left(ApiError(ErrorCode.INVALID_PARAMETER, msg))

  private def intParam(
      v: Option[String],
      name: String,
      lo: Int,
      hi: Int,
      default: Int
  ): Either[ApiError, Int] =
    v match {
      case None    => Right(default)
      case Some(s) =>
        s.toIntOption.filter(n => n >= lo && n <= hi) match {
          case Some(n) => Right(n)
          case None    => invalid(s"$name must be a whole number within $lo..$hi")
        }
    }

  def cursor(offset: Int, digest: String): String =
    Base64.getUrlEncoder.withoutPadding.encodeToString(
      s"v1|$offset|$digest".getBytes(StandardCharsets.UTF_8)
    )

  private def offsetOf(c: String, digest: String): Either[ApiError, Int] = {
    val bad = Left(ApiError(ErrorCode.INVALID_CURSOR, "the cursor is not valid for this query"))
    if (c.length > 200) bad
    else
      Try(new String(Base64.getUrlDecoder.decode(c), StandardCharsets.UTF_8)).toOption match {
        case Some(s) =>
          s.split("\\|", -1).toVector match {
            case Vector("v1", o, d) if d == digest =>
              o.toIntOption.filter(_ >= 0).toRight(bad.value)
            case _ => bad
          }
        case None => bad
      }
  }

  /** Parses the path variable and the query parameters; each parameter at most once. */
  def parse(
      nodeId: String,
      params: Map[String, Vector[String]],
      windows: Vector[TimeWindow]
  ): Either[ApiError, NeighborQuery] = {
    val known = Set("direction", "depth", "limit", "edgeTypes", "window", "cursor")
    def one(k: String): Either[ApiError, Option[String]] =
      params.get(k) match {
        case None            => Right(None)
        case Some(Vector(v)) => Right(Some(v))
        case Some(_)         => invalid(s"$k must be given at most once")
      }
    for {
      _ <- params.keys
        .find(k => !known(k))
        .fold[Either[ApiError, Unit]](Right(()))(k =>
          invalid(s"unknown parameter '${k.take(40).filter(_.isLetterOrDigit)}'")
        )
      direction <- one("direction").flatMap {
        case None    => Right(Direction.both)
        case Some(d) =>
          Direction.values
            .find(_.toString == d)
            .toRight(ApiError(ErrorCode.INVALID_PARAMETER, "direction must be in, out or both"))
      }
      depth <- one("depth").flatMap(intParam(_, "depth", 1, MaxDepth, 1))
      limit <- one("limit").flatMap(intParam(_, "limit", 1, MaxLimit, DefaultLimit))
      edgeTypes <- one("edgeTypes").flatMap {
        case None    => Right(Vector(GraphEdgeType.COAUTHORED_WITH, GraphEdgeType.AFFILIATED_WITH))
        case Some(s) =>
          val names = s.split(",", -1).toVector.map(_.trim)
          names.find(n => !Listed.exists(_.toString == n)) match {
            case Some(_) =>
              invalid(s"edgeTypes must be a comma-separated subset of ${Listed.mkString(",")}")
            case None =>
              val ts = names.distinct.map(n => GraphEdgeType.valueOf(n))
              ts.find(t => !Served(t)) match {
                case Some(t) =>
                  Left(
                    ApiError(
                      ErrorCode.UNSUPPORTED_EDGE_TYPE,
                      s"edge type $t is not served by this deployment"
                    )
                  )
                case None => Right(ts)
              }
          }
      }
      window <- one("window").flatMap {
        case None    => Right(None)
        case Some(w) =>
          windows.find(_.label == w) match {
            case Some(x) => Right(Some(x))
            case None    => invalid(s"window must be one of ${windows.map(_.label).mkString(", ")}")
          }
      }
      partial = NeighborQuery(nodeId, direction, depth, limit, edgeTypes, window, 0)
      offset <- one("cursor").flatMap {
        case None    => Right(0)
        case Some(c) => offsetOf(c, partial.digest)
      }
    } yield partial.copy(offset = offset)
  }
}

/** One neighbour found by an exploration. */
final case class Neighbor(
    nodeId: String,
    label: String,
    displayName: Option[String],
    depth: Int,
    edgeType: GraphEdgeType,
    from: String,
    edgeId: Option[String],
    jointPublicationCount: Option[Long],
    firstYear: Option[Long],
    lastYear: Option[Long],
    runIds: Vector[String]
)

/** A page of neighbours. */
final case class NeighborPage(
    items: Vector[Neighbor],
    total: Int,
    nextCursor: Option[String],
    truncated: Boolean
)

/** One graph node as `GET /v1/graph/nodes/{nodeId}` returns it. */
final case class NodeView(
    nodeId: String,
    label: String,
    properties: Vector[(String, GraphValue)],
    runId: Option[String]
)

/** Graph exploration through rag's fixed, parameterized template set only (`GraphTemplates`, run by
  * rag's `BoundedGraph` with its row, list and timeout bounds). No query text is built here. A
  * neighbourhood is a bounded breadth-first walk over COAUTHORED_WITH (every direction: the
  * relationship is undirected) plus AFFILIATED_WITH (out of researchers), with each hop's frontier
  * sent in batches of at most the template's list bound.
  */
final class GraphExplorer(
    graph: () => (GraphQuery, DownstreamMonitor),
    settings: ServiceSettings,
    queryTimeoutMs: Int,
    timed: TimedPool = Timed.shared
) {

  private def bounded(): (BoundedGraph, DownstreamMonitor) = {
    val (g, m) = graph()
    (new BoundedGraph(g, queryTimeoutMs, () => System.nanoTime()), m)
  }

  private def nodeKind(id: String): Either[ApiError, String] =
    if (IdFormat.isResearcherId(id)) Right("Researcher")
    else if (
      IdFormat.isInstitutionId(id) || IdFormat.isTopicId(id) || IdFormat.isVenueId(id) ||
      IdFormat.isMentionId(id) || IdFormat.isChunkId(id) || IdFormat.isSnapshotId(id)
    )
      Left(
        ApiError(ErrorCode.UNSUPPORTED_NODE_TYPE, "this node type is not served by this deployment")
      )
    else if (IdFormat.isWorkId(id)) Right("Work")
    else Left(ApiError(ErrorCode.INVALID_ID, "the node ID is not valid"))

  private def failure(why: String, m: DownstreamMonitor): ApiError =
    if (m.refusedOpen.get > 0)
      ApiError(ErrorCode.DOWNSTREAM_UNAVAILABLE, "the graph is temporarily unavailable", Some(5))
    else if (m.timeouts.get > 0 || why.contains("no answer within"))
      ApiError(ErrorCode.DOWNSTREAM_TIMEOUT, "the graph did not answer in time", Some(2))
    else if (m.rejected.get > 0 && m.failures.get == 0)
      // the bounded downstream pool refused the call; the graph was never asked (LOW 5)
      ApiError(ErrorCode.SERVER_BUSY, "the service was too busy to reach the graph", Some(1))
    else ApiError(ErrorCode.DOWNSTREAM_FAILURE, "the graph query failed", Some(2))

  private def call(
      bg: BoundedGraph,
      m: DownstreamMonitor,
      t: GraphTemplate,
      ps: Map[String, GraphValue],
      limit: Int
  ): Either[ApiError, GraphRows] =
    bg.run(t, ps, limit).left.map(why => failure(why, m))

  private def withDeadline[A](body: => Either[ApiError, A]): Either[ApiError, A] =
    timed.call(settings.explorerTimeoutMs)(body) match {
      case Right(r)                  => r
      case Left(Timed.Failure.Threw) =>
        Left(ApiError(ErrorCode.INTERNAL_ERROR, "the graph exploration failed"))
      case Left(Timed.Failure.Rejected) =>
        Left(ApiError(ErrorCode.SERVER_BUSY, "the graph exploration capacity is in use", Some(1)))
      case Left(_) =>
        Left(
          ApiError(
            ErrorCode.DOWNSTREAM_TIMEOUT,
            "the graph exploration did not finish in time",
            Some(2)
          )
        )
    }

  def node(nodeId: String): Either[ApiError, NodeView] =
    nodeKind(nodeId).flatMap { kind =>
      withDeadline {
        val (bg, m) = bounded()
        val ids = BoundedGraph.strings(Vector(nodeId))
        val rows =
          if (kind == "Researcher")
            call(bg, m, GraphTemplates.ResearcherById, Map("researcherIds" -> ids), 1)
          else call(bg, m, GraphTemplates.WorksByIds, Map("workIds" -> ids), 1)
        rows
          .flatMap(_.rows.headOption.toRight(ApiError(ErrorCode.NODE_NOT_FOUND, "no such node")))
          .map { row =>
            val keys =
              if (kind == "Researcher")
                Vector(
                  "displayName",
                  "normalizedName",
                  "identityConfidence",
                  "resolutionPolicyVersion"
                )
              else Vector("title", "year", "authorCount")
            NodeView(
              nodeId,
              kind,
              keys.map(k => k -> row.getOrElse(k, GraphValue.GNull)),
              BoundedGraph.str(row, "runId")
            )
          }
      }
    }

  private val Batch: Int = 100

  def neighbors(q: NeighborQuery): Either[ApiError, NeighborPage] =
    nodeKind(q.nodeId).flatMap {
      case "Researcher" => withDeadline(explore(q))
      case _            =>
        Left(
          ApiError(
            ErrorCode.UNSUPPORTED_NODE_TYPE,
            "neighbourhoods are served for researcher nodes only"
          )
        )
    }

  private def explore(q: NeighborQuery): Either[ApiError, NeighborPage] = {
    val (bg, m) = bounded()
    // the start node must exist
    call(
      bg,
      m,
      GraphTemplates.ResearcherById,
      Map("researcherIds" -> BoundedGraph.strings(Vector(q.nodeId))),
      1
    )
      .flatMap(r =>
        if (r.rows.isEmpty) Left(ApiError(ErrorCode.NODE_NOT_FOUND, "no such node")) else Right(())
      )
      .flatMap { _ =>
        val coauthors = q.edgeTypes.contains(GraphEdgeType.COAUTHORED_WITH)
        val affiliations =
          q.edgeTypes.contains(GraphEdgeType.AFFILIATED_WITH) && q.direction != Direction.in
        val found = Vector.newBuilder[Neighbor]
        var visited = Set(q.nodeId)
        var frontier = Vector(q.nodeId)
        var calls = 1
        var truncated = false
        def budget(): Boolean = {
          if (calls >= settings.explorerMaxCalls) { truncated = true; false }
          else { calls += 1; true }
        }
        var err: Option[ApiError] = None
        var d = 1
        while (d <= q.depth && frontier.nonEmpty && err.isEmpty) {
          val next = Vector.newBuilder[String]
          frontier.grouped(Batch).foreach { batch =>
            if (err.isEmpty && coauthors && budget()) {
              val ids = BoundedGraph.strings(batch)
              val res = q.window match {
                case Some(w) =>
                  call(
                    bg,
                    m,
                    GraphTemplates.CoauthorEdges,
                    Map("researcherIds" -> ids, "windowLabel" -> GraphValue.GString(w.label)),
                    GraphTemplates.CoauthorEdges.maxRows - 1
                  )
                case None =>
                  call(
                    bg,
                    m,
                    GraphTemplates.CoauthorContext,
                    Map("researcherIds" -> ids),
                    GraphTemplates.CoauthorContext.maxRows - 1
                  )
              }
              res match {
                case Left(e)     => err = Some(e)
                case Right(rows) =>
                  truncated = truncated || rows.truncated
                  rows.rows.foreach { r =>
                    val to = BoundedGraph.str(r, "toId").getOrElse("")
                    val from = BoundedGraph.str(r, "fromId").getOrElse("")
                    val runIds = BoundedGraph.str(r, "runId").toVector ++ (r.get("runIds") match {
                      case Some(GraphValue.GList(vs)) =>
                        vs.collect { case GraphValue.GString(s) => s }
                      case _ => Vector.empty
                    })
                    found += Neighbor(
                      to,
                      "Researcher",
                      BoundedGraph.str(r, "toName"),
                      d,
                      GraphEdgeType.COAUTHORED_WITH,
                      from,
                      BoundedGraph.str(r, "edgeId"),
                      BoundedGraph.long(r, "jointPublicationCount"),
                      BoundedGraph.long(r, "firstYear"),
                      BoundedGraph.long(r, "lastYear"),
                      runIds.distinct
                    )
                    if (!visited(to)) {
                      if (visited.size >= settings.explorerMaxVisited) truncated = true
                      else { visited += to; next += to }
                    }
                  }
              }
            }
            if (err.isEmpty && affiliations && d == 1 && budget()) {
              call(
                bg,
                m,
                GraphTemplates.ResearcherAffiliations,
                Map("researcherIds" -> BoundedGraph.strings(batch)),
                GraphTemplates.ResearcherAffiliations.maxRows - 1
              ) match {
                case Left(e)     => err = Some(e)
                case Right(rows) =>
                  truncated = truncated || rows.truncated
                  rows.rows.foreach { r =>
                    found += Neighbor(
                      BoundedGraph.str(r, "institutionId").getOrElse(""),
                      "Institution",
                      BoundedGraph.str(r, "institutionName"),
                      d,
                      GraphEdgeType.AFFILIATED_WITH,
                      BoundedGraph.str(r, "researcherId").getOrElse(""),
                      None,
                      None,
                      BoundedGraph.long(r, "firstYear"),
                      BoundedGraph.long(r, "lastYear"),
                      BoundedGraph.str(r, "runId").toVector
                    )
                  }
              }
            }
          }
          frontier = next.result()
          d += 1
        }
        if (q.depth >= d && frontier.nonEmpty) truncated = true
        err.toLeft {
          // deterministic order: depth, edge type, source, heaviest first, target
          val all = found
            .result()
            .filter(n => n.nodeId.nonEmpty && n.nodeId != q.nodeId)
            .distinctBy(n => (n.depth, n.edgeType, n.from, n.nodeId, n.edgeId))
            .sortBy(n =>
              (
                n.depth,
                n.edgeType.ordinal,
                n.from,
                -n.jointPublicationCount.getOrElse(0L),
                n.nodeId,
                n.edgeId.getOrElse("")
              )
            )
          // offset capped at the total, end computed in Long: no overflow (finding 10)
          val from = math.min(q.offset, all.size)
          val end = math.min(all.size.toLong, from.toLong + q.limit).toInt
          val page = all.slice(from, end)
          val next = Option.when(end < all.size)(NeighborQuery.cursor(end, q.digest))
          NeighborPage(page, all.size, next, truncated)
        }
      }
  }
}
