package org.scholarchain.services.http

import org.scholarchain.services.auth.{Authenticator, Principal, Scope}

/** One path segment of a route pattern. */
enum Seg {
  case Lit(text: String)
  case Var(name: String)
}

/** What a handler receives besides the request: path variables and the authenticated caller. */
final case class RouteContext(routeId: String, params: Map[String, String], principal: Principal)

/** One route: method, path pattern, a stable route ID (metrics label and idempotency scope), the
  * scope it requires (`None`: open, no authentication) and its handler.
  */
final case class Route(
    method: String,
    pattern: Vector[Seg],
    routeId: String,
    scope: Option[Scope],
    handler: (ApiRequest, RouteContext) => Either[ApiError, ApiResponse]
) {
  def path: String = pattern
    .map {
      case Seg.Lit(t) => t
      case Seg.Var(n) => s"{$n}"
    }
    .mkString("/", "/", "")

  def matchPath(segments: Vector[String]): Option[Map[String, String]] =
    if (segments.size != pattern.size) None
    else
      pattern.zip(segments).foldLeft[Option[Map[String, String]]](Some(Map.empty)) {
        case (acc, (Seg.Lit(t), s)) => acc.filter(_ => t == s)
        case (acc, (Seg.Var(n), s)) => acc.filter(_ => s.nonEmpty).map(_ + (n -> s))
      }
}

object Route {

  /** A pattern from text such as `/v1/jobs/{jobId}/result`. */
  def pattern(path: String): Vector[Seg] =
    path.split("/").toVector.filter(_.nonEmpty).map { s =>
      if (s.startsWith("{") && s.endsWith("}")) Seg.Var(s.drop(1).dropRight(1)) else Seg.Lit(s)
    }
}

/** The outcome of dispatching one request: the route ID that answered (for metrics and logs, or
  * `unmatched`), the caller when authenticated, and the response or typed error.
  */
final case class Dispatch(
    routeId: String,
    principal: Option[Principal],
    result: Either[ApiError, ApiResponse]
)

/** Path matching, method check, authentication and authorization; nothing else. Unknown path: 404
  * `ROUTE_NOT_FOUND`; known path with another method: 405 with `Allow`; a protected route without a
  * valid bearer token: 401; with a token that lacks the route's scope: 403.
  *
  * `headAsGet`: route IDs of `GET` routes that also answer `HEAD` with the same handler (the host
  * sends the status and headers without a body); their `Allow` lists `HEAD` too. The composition
  * uses it for `/healthz` and `/readyz` (P10-repair-03, R3-1).
  */
final class Router(
    routes: Vector[Route],
    auth: Authenticator,
    headAsGet: Set[String] = Set.empty
) {

  def table: Vector[Route] = routes

  private def answers(r: Route, method: String): Boolean =
    r.method == method || (method == "HEAD" && r.method == "GET" && headAsGet(r.routeId))

  def dispatch(req: ApiRequest): Dispatch = {
    val matching = routes.flatMap(r => r.matchPath(req.segments).map(r -> _))
    matching.find(m => answers(m._1, req.method)) match {
      case None if matching.isEmpty =>
        Dispatch("unmatched", None, Left(ApiError(ErrorCode.ROUTE_NOT_FOUND, "no such route")))
      case None =>
        val allow = matching
          .flatMap(m =>
            Vector(m._1.method) ++ Option.when(m._1.method == "GET" && headAsGet(m._1.routeId))(
              "HEAD"
            )
          )
          .distinct
          .sorted
          .mkString(", ")
        Dispatch(
          matching.head._1.routeId,
          None,
          Left(
            ApiError(
              ErrorCode.METHOD_NOT_ALLOWED,
              "the method is not allowed on this route",
              headers = Vector("Allow" -> allow)
            )
          )
        )
      case Some((route, params)) =>
        route.scope match {
          case None =>
            Dispatch(
              route.routeId,
              None,
              route.handler(req, RouteContext(route.routeId, params, Principal.Anonymous))
            )
          case Some(scope) =>
            auth.authenticate(req.header("authorization"), req.headerCount("authorization")) match {
              case Left(e)                               => Dispatch(route.routeId, None, Left(e))
              case Right(p) if !p.scopes.contains(scope) =>
                Dispatch(
                  route.routeId,
                  Some(p),
                  Left(ApiError(ErrorCode.FORBIDDEN, s"the caller lacks the scope ${scope.wire}"))
                )
              case Right(p) =>
                Dispatch(
                  route.routeId,
                  Some(p),
                  route.handler(req, RouteContext(route.routeId, params, p))
                )
            }
        }
    }
  }
}
