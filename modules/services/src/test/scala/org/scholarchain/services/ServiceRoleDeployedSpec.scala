package org.scholarchain.services

import munit.FunSuite

import org.scholarchain.core.ScholarPickler
import org.scholarchain.core.config.*
import org.scholarchain.services.DeployedStubs.*
import org.scholarchain.services.TestKit.*
import org.scholarchain.services.api.{Routes, ServiceRole}
import org.scholarchain.services.deployed.*
import org.scholarchain.services.http.Paths

/** P10-LATE-01a, review condition C1 (finding F1): the role reaches the router on the deployed
  * composition path, both through `DeployedComposition.compose` and through `Startup.compose` in
  * deployed mode. Local stubs only (`DeployedStubs.World`, 127.0.0.1; no AWS, Anthropic or Voyage
  * call). Without the role argument on either path the default `all` would apply and both ECS
  * services would serve every route; these tests fail then.
  */
class ServiceRoleDeployedSpec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(180, "s")

  private val GraphIds = Set("graph.node.v1", "graph.neighbors.v1")
  private val Operational = Set("healthz", "readyz", "metrics")
  private val node = s"/v1/graph/nodes/${Paths.encode(Bryant)}"
  private val bearer = Some(ApiToken)

  private def at(tree: ujson.Value, path: Vector[String]): Option[ujson.Value] =
    path.foldLeft(Option(tree))((n, k) => n.flatMap(_.objOpt).flatMap(_.get(k)))

  private def render(kind: FieldKind, v: ujson.Value): String = (kind, v) match {
    case (FieldKind.Windows, ujson.Arr(ws)) =>
      ws.map(w => s"${w("startYear").num.toInt}-${w("endYear").num.toInt}").mkString(",")
    case (FieldKind.ResearcherPairs, ujson.Arr(ps)) =>
      ps.map(p => s"${p("sourceId").str}|${p("targetId").str}").mkString(",")
    case (_, ujson.Str(s)) => s
    case (_, ujson.Num(n)) => if (n.isWhole) n.toLong.toString else n.toString
    case (_, other)        => ujson.write(other)
  }

  /** The deployed-mode `SCHOLARCHAIN_*` environment of a configuration (as in
    * `DeployedCompositionSpec`).
    */
  private def envOf(c: ScholarChainConfig): Map[String, String] = {
    val tree = ujson.read(ScholarPickler.write(c))
    ConfigSchema.fields
      .filter(_.envOverridable)
      .flatMap(f =>
        at(tree, f.path).filter(_ != ujson.Null).map(v => f.envName -> render(f.kind, v))
      )
      .toMap + ("SCHOLARCHAIN_SERVICES_MODE" -> "deployed") + ("SCHOLARCHAIN_SERVICES_PORT" -> "0")
  }

  /** The route table and the wire behaviour of a deployed runtime in `role`. */
  private def assertServes(rt: ServiceRuntime, log: CapturingLog, role: ServiceRole): Unit = {
    assert(rt.isLive)
    assertEquals(rt.role, role)
    val ids = rt.router.table.map(_.routeId)
    assertEquals(ids, Routes.forRole(role, rt.services).map(_.routeId), s"$role")
    role match {
      case ServiceRole.graph => assertEquals(ids.toSet, GraphIds ++ Operational)
      case ServiceRole.api   =>
        assert(!ids.exists(GraphIds), ids.toString)
        assert(ids.contains("query.v1"), ids.toString)
      case ServiceRole.all => assertEquals(ids, Routes.all(rt.services).map(_.routeId))
    }
    val s = new Running(rt, log)
    try {
      assertEquals(s.get("/healthz", token = None).status, 200, s"$role")
      val g = s.get(node, token = bearer)
      val q = s.post("/v1/query", ujson.Obj("question" -> BryantMetrics), token = bearer)
      role match {
        case ServiceRole.graph =>
          assertEquals(g.status, 200, g.body)
          assertErrorShape(q, 404, "ROUTE_NOT_FOUND")
        case ServiceRole.api =>
          assertErrorShape(g, 404, "ROUTE_NOT_FOUND")
          assertEquals(q.status, 200, q.body)
        case ServiceRole.all =>
          assertEquals(g.status, 200, g.body)
          assertEquals(q.status, 200, q.body)
      }
    } finally s.close()
  }

  test("DeployedComposition.compose (Access.Stub) serves the role's routes: api, graph, all") {
    val w = new World()
    try
      Vector(ServiceRole.api, ServiceRole.graph, ServiceRole.all).foreach { role =>
        val log = new CapturingLog
        val rt = DeployedComposition
          .compose(w.config, Access.Stub, log, role = role)
          .fold(e => fail(s"$role: $e"), identity)
        try assertServes(rt, log, role)
        finally rt.stop()
      }
    finally w.close()
  }

  test("Startup.compose in deployed mode passes SCHOLARCHAIN_SERVICES_ROLE to the composition") {
    val w = new World()
    try
      Vector("api" -> ServiceRole.api, "graph" -> ServiceRole.graph).foreach { (value, role) =>
        val log = new CapturingLog
        val env = envOf(w.config) + ("SCHOLARCHAIN_SERVICES_ROLE" -> value)
        Startup.compose(env, log, Access.Stub) match {
          case Left(why)            => fail(s"$value: $why")
          case Right((rt, _, _, _)) =>
            try assertServes(rt, log, role)
            finally rt.stop()
        }
      }
    finally w.close()
  }
}
