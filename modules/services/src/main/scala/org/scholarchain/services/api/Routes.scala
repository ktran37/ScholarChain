package org.scholarchain.services.api

import org.scholarchain.services.app.*
import org.scholarchain.services.auth.Scope
import org.scholarchain.services.http.*

/** The application services the routes call. Routes see only these interfaces: they parse, check
  * authentication (in `Router`), validate, call one service method and map the result to a status.
  * No route reaches a storage port, a graph template or the rag workflow directly.
  */
final case class Services(
    queries: QueryService,
    jobs: JobsService,
    evidence: EvidenceService,
    graph: GraphExplorer,
    explain: ExplainService,
    operations: Operations,
    windows: Vector[org.scholarchain.core.TimeWindow],
    ready: () => Boolean
)

/** The process role (`SCHOLARCHAIN_SERVICES_ROLE`, P10-LATE-01a): which routes one process serves.
  * The same image runs as two ECS services; the load balancer sends the `/v1/graph/...` paths to
  * the `graph` service and every other path to the `api` service.
  *   - `all`: every route (the default; local mode).
  *   - `api`: every route except `graph.node.v1` and `graph.neighbors.v1`.
  *   - `graph`: `graph.node.v1`, `graph.neighbors.v1` and the operational routes `healthz`,
  *     `readyz` and `metrics`.
  */
enum ServiceRole {
  case all, api, graph
}

/** The route table of the REST surface (path-based versioning: every API route is under `/v1`). */
object Routes {

  val QueryRoute: String = "query.v1"

  /** The probes, which also answer `HEAD` like `GET`, without a body (R3-1). */
  val HeadAsGet: Set[String] = Set("healthz", "readyz")

  private def notReady = ApiError.hinted(ErrorCode.NOT_READY, "the service is not ready")

  /** A `/v1` handler runs only when the runtime data is loaded. */
  private def v1(s: Services)(h: (ApiRequest, RouteContext) => Either[ApiError, ApiResponse]) =
    (req: ApiRequest, ctx: RouteContext) => if (!s.ready()) Left(notReady) else h(req, ctx)

  private def jsonContent(req: ApiRequest): Either[ApiError, Unit] =
    req.header("content-type").map(_.toLowerCase.trim) match {
      case Some(ct) if ct == "application/json" || ct.startsWith("application/json;") => Right(())
      case _                                                                          =>
        Left(
          ApiError(ErrorCode.UNSUPPORTED_MEDIA_TYPE, "the request body must be application/json")
        )
    }

  private def noQuery(req: ApiRequest): Either[ApiError, Unit] =
    if (req.query.isEmpty) Right(())
    else Left(ApiError(ErrorCode.INVALID_PARAMETER, "this route takes no query parameters"))

  /** The route IDs of the graph retrieval service (role `graph`; removed in role `api`). */
  val GraphRoutes: Set[String] = Set("graph.node.v1", "graph.neighbors.v1")

  /** The operational routes every role serves. */
  val OperationalRoutes: Set[String] = Set("healthz", "readyz", "metrics")

  /** The routes of a role, a subset of `all` in the same order. A route left out is simply absent
    * from the router, so it answers exactly as an unknown route (404 `ROUTE_NOT_FOUND`).
    */
  def forRole(role: ServiceRole, s: Services): Vector[Route] = {
    val table = all(s)
    role match {
      case ServiceRole.all   => table
      case ServiceRole.api   => table.filterNot(r => GraphRoutes(r.routeId))
      case ServiceRole.graph =>
        table.filter(r => GraphRoutes(r.routeId) || OperationalRoutes(r.routeId))
    }
  }

  def all(s: Services): Vector[Route] = Vector(
    Route(
      "POST",
      Route.pattern("/v1/query"),
      QueryRoute,
      Some(Scope.QUERY),
      v1(s) { (req, ctx) =>
        for {
          _ <- noQuery(req)
          _ <- jsonContent(req)
          key <- req.headerCount("idempotency-key") match {
            case 0 => Right(None)
            case 1 => Right(req.header("idempotency-key"))
            case _ =>
              Left(ApiError(ErrorCode.INVALID_IDEMPOTENCY_KEY, "send at most one Idempotency-Key"))
          }
          body <- QueryCommand.json(req.body)
          cmd <- QueryCommand.parse(body)
          out <- s.queries.submit(cmd, ctx.principal, ctx.routeId, key)
        } yield Views.query(out)
      }
    ),
    Route(
      "GET",
      Route.pattern("/v1/jobs/{jobId}"),
      "jobs.get.v1",
      Some(Scope.READ),
      v1(s)((req, ctx) =>
        noQuery(req).flatMap(_ => s.jobs.get(ctx.params("jobId"), ctx.principal)).map(Views.job)
      )
    ),
    Route(
      "GET",
      Route.pattern("/v1/jobs/{jobId}/result"),
      "jobs.result.v1",
      Some(Scope.READ),
      v1(s)((req, ctx) =>
        noQuery(req)
          .flatMap(_ => s.jobs.result(ctx.params("jobId"), ctx.principal))
          .map(ApiResponse.rawJson(200, _))
      )
    ),
    Route(
      "GET",
      Route.pattern("/v1/queries/{queryId}/evidence"),
      "queries.evidence.v1",
      Some(Scope.READ),
      v1(s)((req, ctx) =>
        noQuery(req)
          .flatMap(_ => s.evidence.ofQuery(ctx.params("queryId"), ctx.principal))
          .map(ApiResponse.rawJson(200, _))
      )
    ),
    Route(
      "GET",
      Route.pattern("/v1/evidence/{evidenceId}"),
      "evidence.get.v1",
      Some(Scope.READ),
      v1(s)((req, ctx) =>
        noQuery(req)
          .flatMap(_ => s.evidence.item(ctx.params("evidenceId"), ctx.principal))
          .map(ApiResponse.rawJson(200, _))
      )
    ),
    Route(
      "GET",
      Route.pattern("/v1/graph/nodes/{nodeId}"),
      "graph.node.v1",
      Some(Scope.GRAPH),
      v1(s)((req, ctx) =>
        noQuery(req).flatMap(_ => s.graph.node(ctx.params("nodeId"))).map(Views.node)
      )
    ),
    Route(
      "GET",
      Route.pattern("/v1/graph/nodes/{nodeId}/neighbors"),
      "graph.neighbors.v1",
      Some(Scope.GRAPH),
      v1(s) { (req, ctx) =>
        for {
          q <- NeighborQuery.parse(ctx.params("nodeId"), req.query, s.windows)
          page <- s.graph.neighbors(q)
        } yield Views.neighbors(q, page)
      }
    ),
    Route(
      "GET",
      Route.pattern("/v1/explain/{queryId}"),
      "explain.v1",
      Some(Scope.AUDIT),
      v1(s)((req, ctx) =>
        noQuery(req)
          .flatMap(_ => s.explain.explain(ctx.params("queryId"), ctx.principal))
          .map(ApiResponse.json(200, _))
      )
    ),
    Route(
      "GET",
      Route.pattern("/healthz"),
      "healthz",
      None,
      (_, _) => Right(ApiResponse.json(200, ujson.Obj("status" -> "UP")))
    ),
    Route(
      "GET",
      Route.pattern("/readyz"),
      "readyz",
      None,
      (req, _) => {
        // READY and DEGRADED (only optional checks fail: the semantic or model breaker) are 200;
        // NOT_READY (a required check fails) is 503 (Phase 11 repair 03, P11-R1-09)
        val checks = s.operations.readiness
        val verdict = Readiness.of(checks)
        val body = ujson.Obj(
          "status" -> verdict.toString,
          "checks" -> ujson.Arr.from(
            checks.map(c => ujson.Obj("name" -> c.name, "ok" -> c.ok, "required" -> c.required))
          )
        )
        // a 503 probe answer carries the trace and request IDs like every error body (finding 11)
        if (verdict == Readiness.NOT_READY) {
          body("traceId") = req.traceId; body("requestId") = req.requestId
        }
        Right(ApiResponse.json(verdict.status, body))
      }
    ),
    Route(
      "GET",
      Route.pattern("/metrics"),
      "metrics",
      Some(Scope.METRICS),
      (_, _) =>
        Right(
          ApiResponse.text(200, s.operations.prometheus, "text/plain; version=0.0.4; charset=utf-8")
        )
    )
  )
}
