package org.scholarchain.services

import munit.FunSuite

import org.scholarchain.services.TestKit.*
import org.scholarchain.services.api.{Routes, ServiceRole}

/** P10-LATE-01a: `SCHOLARCHAIN_SERVICES_ROLE` parsing, the route table per role, the refusal of an
  * unknown role before any binding, and the `started` log line carrying the role.
  */
class ServiceRoleSpec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(120, "s")

  private val Today: Vector[String] = Vector(
    "query.v1",
    "jobs.get.v1",
    "jobs.result.v1",
    "queries.evidence.v1",
    "evidence.get.v1",
    "graph.node.v1",
    "graph.neighbors.v1",
    "explain.v1",
    "healthz",
    "readyz",
    "metrics"
  )
  private val GraphIds = Set("graph.node.v1", "graph.neighbors.v1")
  private val Operational = Set("healthz", "readyz", "metrics")

  test("Startup.role: unset and empty are all; all, api, graph parse; anything else is refused") {
    assertEquals(Startup.role(Map.empty), Right(ServiceRole.all))
    assertEquals(Startup.role(Map("SCHOLARCHAIN_SERVICES_ROLE" -> "")), Right(ServiceRole.all))
    assertEquals(Startup.role(Map("SCHOLARCHAIN_SERVICES_ROLE" -> "all")), Right(ServiceRole.all))
    assertEquals(Startup.role(Map("SCHOLARCHAIN_SERVICES_ROLE" -> "api")), Right(ServiceRole.api))
    assertEquals(
      Startup.role(Map("SCHOLARCHAIN_SERVICES_ROLE" -> "graph")),
      Right(ServiceRole.graph)
    )
    val refused = Vector("GRAPH", "Api", " api", "graph ", "query", "vector", "all,graph", "worker")
    refused.foreach { v =>
      assertEquals(
        Startup.role(Map("SCHOLARCHAIN_SERVICES_ROLE" -> v)),
        Left(Startup.RoleRefusal),
        v
      )
    }
    assertEquals(Startup.RoleRefusal, "SCHOLARCHAIN_SERVICES_ROLE must be all, api or graph")
  }

  test("Startup.compose refuses an unknown role with the fixed reason before binding") {
    val log = new CapturingLog
    // the role is checked before the configuration, the token source and the bind port: a bad
    // port and a missing token file are not reported, the role is
    val env = Map(
      "SCHOLARCHAIN_SERVICES_MODE" -> "local",
      "SCHOLARCHAIN_SERVICES_ROLE" -> "vector",
      "SCHOLARCHAIN_SERVICES_PORT" -> "not-a-port"
    )
    assertEquals(Startup.compose(env, log).left.toOption, Some(Startup.RoleRefusal))
    // the reason carries no value of the variable
    assert(!Startup.RoleRefusal.contains("vector"))
    // in deployed mode too (no clients are built for a refused role)
    assertEquals(
      Startup.compose(Map("SCHOLARCHAIN_SERVICES_ROLE" -> "x"), log).left.toOption,
      Some(Startup.RoleRefusal)
    )
    // an invalid mode is still reported first, as before
    assertEquals(
      Startup
        .compose(Map("SCHOLARCHAIN_SERVICES_MODE" -> "x", "SCHOLARCHAIN_SERVICES_ROLE" -> "x"), log)
        .left
        .toOption,
      Some("SCHOLARCHAIN_SERVICES_MODE must be local or deployed")
    )
    assertEquals(log.all, Vector.empty, "nothing was composed or logged")
  }

  test("the route table of role all equals today's table, by route ID and order") {
    val s = running()
    try {
      assertEquals(s.rt.role, ServiceRole.all)
      assertEquals(s.rt.router.table.map(_.routeId), Today)
      assertEquals(
        Routes.forRole(ServiceRole.all, s.rt.services).map(_.routeId),
        Routes.all(s.rt.services).map(_.routeId)
      )
    } finally s.close()
  }

  test("role api: today's table minus the two graph routes; role graph: graph plus operational") {
    val base = running()
    try {
      val svc = base.rt.services
      assertEquals(
        Routes.forRole(ServiceRole.api, svc).map(_.routeId),
        Today.filterNot(GraphIds)
      )
      assertEquals(
        Routes.forRole(ServiceRole.graph, svc).map(_.routeId).toSet,
        GraphIds ++ Operational
      )
      assertEquals(Routes.forRole(ServiceRole.graph, svc).map(_.routeId).size, 5)
      // methods, paths and scopes are today's for every route a role keeps
      val today = Routes.all(svc).map(r => r.routeId -> (r.method, r.path, r.scope)).toMap
      ServiceRole.values.foreach { role =>
        Routes
          .forRole(role, svc)
          .foreach(r => assertEquals((r.method, r.path, r.scope), today(r.routeId), s"$role"))
      }
    } finally base.close()
    // the composed router of each role serves exactly that table
    Vector(ServiceRole.api, ServiceRole.graph).foreach { role =>
      val log = new CapturingLog
      val rt = ServiceComposition
        .build(RuntimeInputs(config, settings, tokens, log = log, role = role))
        .fold(e => fail(e), identity)
      try {
        assertEquals(rt.role, role)
        assertEquals(
          rt.router.table.map(_.routeId),
          Routes.forRole(role, rt.services).map(_.routeId)
        )
      } finally rt.stop()
    }
  }

  test("the started log line carries the role") {
    Vector(ServiceRole.all, ServiceRole.api, ServiceRole.graph).foreach { role =>
      val line = ujson.read(Startup.startedLine(8080, Some(8081), role))
      assertEquals(line("event").str, "started")
      assertEquals(line("port").num, 8080.0)
      assertEquals(line("probePort").num, 8081.0)
      assertEquals(line("role").str, role.toString)
      assertEquals(line.obj.keySet.toSet, Set("event", "port", "probePort", "role"))
    }
    assertEquals(
      ujson.read(Startup.startedLine(0, None, ServiceRole.graph))("probePort"),
      ujson.Null
    )
  }
}
