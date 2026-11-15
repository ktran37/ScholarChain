package org.scholarchain.services.api

import org.scholarchain.services.app.*
import org.scholarchain.services.http.{ApiResponse, Paths}
import org.scholarchain.storage.api.GraphValue
import org.scholarchain.storage.api.schema.{JobState, QueryJobRecord}

/** JSON shapes of the services' own REST models (the README examples). Core records (the answer,
  * evidence items and bundles, the plan) are written by `Contracts.write` and passed through
  * unchanged.
  */
object Views {

  def nullable(o: Option[String]): ujson.Value = o.fold[ujson.Value](ujson.Null)(ujson.Str(_))

  def jobUrl(jobId: String): String = s"/v1/jobs/$jobId"

  /** `POST /v1/query`: 200 with the answer, or 202 with the job reference. */
  def query(r: QueryResult): ApiResponse = r match {
    case QueryResult.Answered(_, _, json, replayed) =>
      val base = ApiResponse.rawJson(200, json)
      if (replayed) base.withHeader("Idempotency-Replayed", "true") else base
    case QueryResult.Accepted(queryId, jobId, state, replayed) =>
      val base = ApiResponse
        .json(
          202,
          ujson.Obj(
            "queryId" -> queryId,
            "mode" -> ResponseMode.ASYNC.wire,
            "jobId" -> jobId,
            "status" -> state.toString,
            "statusUrl" -> jobUrl(jobId)
          )
        )
        .withHeader("Location", jobUrl(jobId))
      if (replayed) base.withHeader("Idempotency-Replayed", "true") else base
  }

  /** `GET /v1/jobs/{jobId}` (README shape plus `startedAt`, `finishedAt`). */
  def jobJson(j: QueryJobRecord): ujson.Value =
    ujson.Obj(
      "jobId" -> j.jobId,
      "queryId" -> j.queryId,
      "state" -> j.state.toString,
      "stage" -> nullable(j.stage),
      "createdAt" -> j.createdAt.toString,
      "updatedAt" -> j.updatedAt.toString,
      "startedAt" -> nullable(j.startedAt.map(_.toString)),
      "finishedAt" -> nullable(j.finishedAt.map(_.toString)),
      "resultUrl" -> nullable(
        Option.when(j.state == JobState.SUCCEEDED)(s"${jobUrl(j.jobId)}/result")
      ),
      "error" -> j.error.fold[ujson.Value](ujson.Null)(e =>
        ujson.Obj("code" -> e.code, "message" -> e.message)
      )
    )

  def job(j: QueryJobRecord): ApiResponse = ApiResponse.json(200, jobJson(j))

  def graphValue(v: GraphValue): ujson.Value = v match {
    case GraphValue.GString(s) => ujson.Str(s)
    case GraphValue.GLong(n)   => ujson.Num(n.toDouble)
    case GraphValue.GDouble(d) => if (d.isNaN || d.isInfinite) ujson.Null else ujson.Num(d)
    case GraphValue.GBool(b)   => ujson.Bool(b)
    case GraphValue.GList(vs)  => ujson.Arr.from(vs.map(graphValue))
    case GraphValue.GNull      => ujson.Null
  }

  def node(n: NodeView): ApiResponse =
    ApiResponse.json(
      200,
      ujson.Obj(
        "nodeId" -> n.nodeId,
        "label" -> n.label,
        "properties" -> ujson.Obj.from(n.properties.map((k, v) => k -> graphValue(v))),
        "runId" -> nullable(n.runId),
        "links" -> ujson.Obj("neighbors" -> s"/v1/graph/nodes/${Paths.encode(n.nodeId)}/neighbors")
      )
    )

  def neighbors(q: NeighborQuery, p: NeighborPage): ApiResponse = {
    def num(o: Option[Long]): ujson.Value =
      o.fold[ujson.Value](ujson.Null)(n => ujson.Num(n.toDouble))
    ApiResponse.json(
      200,
      ujson.Obj(
        "nodeId" -> q.nodeId,
        "direction" -> q.direction.toString,
        "depth" -> q.depth,
        "limit" -> q.limit,
        "edgeTypes" -> ujson.Arr.from(q.edgeTypes.map(t => ujson.Str(t.toString))),
        "window" -> nullable(q.window.map(_.label)),
        "items" -> ujson.Arr.from(
          p.items.map(n =>
            ujson.Obj(
              "nodeId" -> n.nodeId,
              "label" -> n.label,
              "displayName" -> nullable(n.displayName),
              "depth" -> n.depth,
              "edge" -> ujson.Obj(
                "type" -> n.edgeType.toString,
                "from" -> n.from,
                "to" -> n.nodeId,
                "edgeId" -> nullable(n.edgeId),
                "jointPublicationCount" -> num(n.jointPublicationCount),
                "firstYear" -> num(n.firstYear),
                "lastYear" -> num(n.lastYear),
                "runIds" -> ujson.Arr.from(n.runIds.map(ujson.Str(_)))
              )
            )
          )
        ),
        "total" -> p.total,
        "nextCursor" -> nullable(p.nextCursor),
        "truncated" -> p.truncated,
        "bounds" -> ujson.Obj(
          "maxDepth" -> NeighborQuery.MaxDepth,
          "maxLimit" -> NeighborQuery.MaxLimit
        )
      )
    )
  }
}
