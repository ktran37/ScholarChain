package org.scholarchain.services

import java.nio.file.Files

import munit.FunSuite

import org.scholarchain.services.TestKit.*
import org.scholarchain.services.http.Paths

/** P10-LATE-01a: the service role switch over a real bound runtime. Every runtime here is composed
  * by `Startup.compose` from a local-mode environment (the process entry path), with
  * `SCHOLARCHAIN_SERVICES_ROLE` set or unset, and served on an ephemeral localhost port.
  *
  * A route the role does not serve must answer exactly as an unknown route does (404
  * `ROUTE_NOT_FOUND`, the same message and error-body keys, route ID `unmatched` in the request
  * log), so no route-table detail (for example a 405 with an `Allow` header) leaks.
  */
class ServiceRoleWireSpec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(180, "s")

  private lazy val tokenFile = {
    val f = Files.createTempFile("p10-late-01a-token", ".txt")
    f.toFile.deleteOnExit()
    // a test fixture token (fake value; TestKit), never a real credential
    Files.writeString(f, AliceToken + "\n")
    f
  }

  private def localEnv(role: Option[String]): Map[String, String] =
    Map(
      "SCHOLARCHAIN_SERVICES_MODE" -> "local",
      "SCHOLARCHAIN_API_TOKEN_FILE" -> tokenFile.toString
    ) ++ role.map("SCHOLARCHAIN_SERVICES_ROLE" -> _)

  private def runningAs(role: Option[String]): Running = {
    val log = new CapturingLog
    Startup.compose(localEnv(role), log) match {
      case Left(why)            => fail(s"composition refused for role $role: $why")
      case Right((rt, _, _, _)) => new Running(rt, log)
    }
  }

  private lazy val all = runningAs(None)
  private lazy val api = runningAs(Some("api"))
  private lazy val graph = runningAs(Some("graph"))

  override def afterAll(): Unit = Vector(all, api, graph).foreach(_.close())

  private val node = s"/v1/graph/nodes/${Paths.encode(Bryant)}"
  private val neighbors = s"$node/neighbors"
  private val unknown = "/v1/no-such-route"

  private def withoutIds(v: ujson.Value): ujson.Value = v match {
    case o: ujson.Obj =>
      ujson.Obj.from(o.value.filterNot((k, _) => k == "traceId" || k == "requestId"))
    case other => other
  }

  /** `r` answers exactly as an unknown route on the same runtime. */
  private def assertLikeUnknown(s: Running, r: Resp, what: String): Unit = {
    val u = s.get(unknown)
    assertErrorShape(u, 404, "ROUTE_NOT_FOUND")
    assertErrorShape(r, 404, "ROUTE_NOT_FOUND")
    assertEquals(withoutIds(r.json), withoutIds(u.json), what)
    assertEquals(r.header("allow"), None, what)
    assertEquals(r.headers.keySet, u.headers.keySet, what)
  }

  /** A valid synchronous query (200 in role all). */
  private def postQuery(s: Running): Resp = s.query(BryantMetrics)

  test("role all (unset): the graph node and the query both answer") {
    assertEquals(all.get(node).status, 200, all.get(node).body)
    assertEquals(all.get(neighbors).status, 200)
    assertEquals(postQuery(all).status, 200)
  }

  test("role graph: the graph routes answer as in role all; POST /v1/query is an unknown route") {
    val g = graph.get(node)
    assertEquals(g.status, 200, g.body)
    assertEquals(withoutIds(g.json), withoutIds(all.get(node).json))
    val gn = graph.get(neighbors)
    assertEquals(gn.status, 200, gn.body)
    assertEquals(withoutIds(gn.json), withoutIds(all.get(neighbors).json))
    assertLikeUnknown(graph, postQuery(graph), "POST /v1/query in role graph")
    // a known path with another method is a 405 with Allow in role all; in role graph it is unknown
    assertEquals(all.get("/v1/query").status, 405)
    assertLikeUnknown(graph, graph.get("/v1/query"), "GET /v1/query in role graph")
    assertLikeUnknown(graph, graph.get("/v1/jobs/j-1"), "GET /v1/jobs in role graph")
    assertLikeUnknown(graph, graph.get("/v1/explain/q-1"), "GET /v1/explain in role graph")
    assert(
      graph.log.all.exists(l =>
        l.contains("\"event\":\"http_request\"") && l.contains("\"method\":\"POST\"") &&
          l.contains("\"route\":\"unmatched\"")
      ),
      graph.log.all.mkString("\n")
    )
  }

  test("role api: POST /v1/query answers as in role all; the graph routes are unknown routes") {
    val q = postQuery(api)
    assertEquals(q.status, 200, q.body)
    assertEquals(q.json("mode").str, "synchronous")
    assertLikeUnknown(api, api.get(node), "GET graph node in role api")
    assertLikeUnknown(api, api.get(neighbors), "GET graph neighbors in role api")
    assertLikeUnknown(api, api.send("POST", node), "POST graph node in role api")
    assert(
      api.log.all.exists(l =>
        l.contains("\"event\":\"http_request\"") && l.contains("\"method\":\"GET\"") &&
          l.contains("\"route\":\"unmatched\"")
      ),
      api.log.all.mkString("\n")
    )
  }

  test("/healthz and /readyz answer in every role; /metrics stays authenticated in every role") {
    Vector("all" -> all, "api" -> api, "graph" -> graph).foreach { (name, s) =>
      val h = s.get("/healthz", token = None)
      assertEquals(h.status, 200, s"$name: ${h.body}")
      assertEquals(h.json("status").str, "UP")
      val r = s.get("/readyz", token = None)
      assertEquals(r.status, 200, s"$name: ${r.body}")
      assertEquals(r.json("status").str, "READY", name)
      assertEquals(s.send("HEAD", "/healthz", token = None).status, 200, name)
      assertErrorShape(s.get("/metrics", token = None), 401, "UNAUTHENTICATED")
      assertEquals(s.get("/metrics").status, 200, name)
    }
  }

  test("authentication is unchanged in every role: no token on a served /v1 route is a 401") {
    assertErrorShape(graph.get(node, token = None), 401, "UNAUTHENTICATED")
    assertErrorShape(api.get("/v1/jobs/j-1", token = None), 401, "UNAUTHENTICATED")
    assertErrorShape(graph.get(node, token = Some(WrongToken)), 401, "UNAUTHENTICATED")
  }
}
