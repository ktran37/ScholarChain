package org.scholarchain.services

import java.nio.charset.StandardCharsets
import java.nio.file.Files

import scala.jdk.CollectionConverters.*

import munit.FunSuite

import org.scholarchain.core.{GraphEdgeType, TimeWindow}
import org.scholarchain.services.TestKit.*
import org.scholarchain.services.api.Routes
import org.scholarchain.services.app.*
import org.scholarchain.services.auth.Scope
import org.scholarchain.services.http.*

/** HTTP helpers, request parsing, neighbourhood parameters, the route table and the thin-route
  * rule.
  */
class UnitSpec extends FunSuite {

  test("path decoding is strict and keeps encoded slashes inside one segment") {
    assertEquals(
      Paths.segments("/v1/graph/nodes/dblp%3Aconf%2Fdac%2F1995"),
      Some(Vector("v1", "graph", "nodes", "dblp:conf/dac/1995"))
    )
    assertEquals(Paths.segments("/healthz/"), Some(Vector("healthz")))
    assertEquals(Paths.decode("%G1"), None)
    assertEquals(Paths.decode("%2"), None)
    assertEquals(Paths.decode("%C3%28"), None, "invalid UTF-8")
    assertEquals(Paths.decode("a+b"), Some("a+b"))
    assertEquals(Paths.decode("a+b", plusIsSpace = true), Some("a b"))
    assertEquals(Paths.encode("orcid:0000-0001-5024-6613"), "orcid%3A0000-0001-5024-6613")
    assertEquals(
      Paths.query(Some("a=1&a=2&b=x%20y")),
      Some(Map("a" -> Vector("1", "2"), "b" -> Vector("x y")))
    )
    assertEquals(Paths.query(Some("a=%ZZ")), None)
  }

  test("request and trace IDs: client values kept only when well formed") {
    assertEquals(Ids.requestId(Some("abc-1")), "abc-1")
    assert(Ids.requestId(Some("bad id\n")).matches("^req-[0-9a-f]{32}$"))
    assertEquals(
      Ids.traceId(Some("00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01"), None),
      "trace-0af7651916cd43dd8448eb211c80319c"
    )
    assertEquals(
      Ids.traceId(None, Some("trace-0af7651916cd43dd8448eb211c80319c")),
      "trace-0af7651916cd43dd8448eb211c80319c"
    )
    assert(
      Ids.traceId(
        Some("00-00000000000000000000000000000000-b7ad6b7169203331-01"),
        None
      ) != "trace-" + "0" * 32
    )
    assert(Ids.traceId(Some("garbage"), None).matches("^trace-[0-9a-f]{32}$"))
  }

  test("every error code has a README error-model status and the error body has the README shape") {
    val allowed = Set(400, 401, 403, 404, 405, 409, 413, 415, 422, 429, 500, 502, 503, 504)
    ErrorCode.values.foreach(c => assert(allowed(c.status), c.toString))
    val r = ApiResponse.error(ApiError(ErrorCode.QUEUE_FULL, "full", Some(3)), "trace-x", "req-y")
    assertEquals(
      new String(r.body, StandardCharsets.UTF_8),
      """{"error":"QUEUE_FULL","message":"full","traceId":"trace-x","requestId":"req-y","retryable":true}"""
    )
    assertEquals(r.headers, Vector("Retry-After" -> "3"))
  }

  test("query parsing: README request shape, defaults, nullable fields") {
    val ok = QueryCommand
      .parse(
        ujson.read(
          """{"question":"q?","constraints":{"yearFrom":null,"yearTo":2020,"topics":["a"]},"analysis":{"rankingMetric":"BRIDGE_SCORE"}}"""
        )
      )
      .toOption
      .get
    assertEquals(ok.mode, ResponseMode.SYNC)
    assertEquals(
      ok.constraints.map(c => (c.yearFrom, c.yearTo, c.topics, c.venues)),
      Some((None, Some(2020), Vector("a"), Vector.empty))
    )
    assertEquals(ok.analysis.flatMap(_.rankingMetric).map(_.toString), Some("BRIDGE_SCORE"))
    assert(
      QueryCommand.parse(ujson.read("""{"question":"q?","constraints":null}""")).isRight,
      "a null section is absent"
    )
    assert(
      QueryCommand
        .parse(ujson.read("""{"question":"q?","constraints":{"topics":["a",null]}}"""))
        .isLeft
    )
    assert(
      QueryCommand
        .parse(ujson.read("""{"question":"q?","constraints":{"yearFrom":2000.5}}"""))
        .isLeft
    )
    assert(
      QueryCommand
        .parse(ujson.read("""{"question":"q?","output":{"includeEvidence":true}}"""))
        .isLeft,
      "output fields are required"
    )
    val d1 =
      QueryCommand.parse(ujson.read("""{"question":"q?","mode":"asynchronous"}""")).toOption.get
    val d2 =
      QueryCommand.parse(ujson.read("""{"mode":"asynchronous","question":"q?"}""")).toOption.get
    assertEquals(
      d1.digest("query.v1"),
      d2.digest("query.v1"),
      "key order does not change the digest"
    )
    assertNotEquals(d1.digest("query.v1"), d1.copy(question = "q!").digest("query.v1"))
    assertNotEquals(d1.digest("query.v1"), d1.digest("other.v1"))
    assert(
      QueryCommand
        .parse(ujson.read("""{"question":"q?","mode":"synchronous"}"""))
        .toOption
        .get
        .digest("query.v1") != d1.digest("query.v1")
    )
  }

  test("query capabilities: venues, windows, path depth and limits") {
    val ws = Vector(TimeWindow(1960, 1995), TimeWindow(1996, 2009))
    def cmd(js: String) = QueryCommand.parse(ujson.read(js)).toOption.get
    assert(QueryCapabilities.check(cmd("""{"question":"q"}"""), ws, 6).isRight)
    assert(
      QueryCapabilities
        .check(cmd("""{"question":"q","constraints":{"yearFrom":2000}}"""), ws, 6)
        .isRight
    )
    assert(
      QueryCapabilities
        .check(cmd("""{"question":"q","constraints":{"yearFrom":2010}}"""), ws, 6)
        .isLeft
    )
    assert(
      QueryCapabilities
        .check(cmd("""{"question":"q","constraints":{"venues":["v"]}}"""), ws, 6)
        .isLeft
    )
  }

  test("neighbourhood parameters: defaults and bounds") {
    val ws = Vector(TimeWindow(1996, 2009))
    val d = NeighborQuery.parse("orcid:x", Map.empty, ws).toOption.get
    assertEquals(
      (d.direction, d.depth, d.limit, d.edgeTypes, d.window, d.offset),
      (
        Direction.both,
        1,
        50,
        Vector(GraphEdgeType.COAUTHORED_WITH, GraphEdgeType.AFFILIATED_WITH),
        None,
        0
      )
    )
    val c = NeighborQuery.cursor(10, d.digest)
    assertEquals(
      NeighborQuery.parse("orcid:x", Map("cursor" -> Vector(c)), ws).map(_.offset),
      Right(10)
    )
    assertEquals(
      NeighborQuery.parse("orcid:y", Map("cursor" -> Vector(c)), ws).left.map(_.code),
      Left(ErrorCode.INVALID_CURSOR)
    )
    assertEquals(
      NeighborQuery.parse("orcid:x", Map("depth" -> Vector("4")), ws).left.map(_.code),
      Left(ErrorCode.INVALID_PARAMETER)
    )
    assertEquals(
      NeighborQuery.parse("orcid:x", Map("edgeTypes" -> Vector("AUTHORED")), ws).left.map(_.code),
      Left(ErrorCode.UNSUPPORTED_EDGE_TYPE)
    )
  }

  test("route table: path-versioned API routes, each with its scope; probes open") {
    val s = running()
    try {
      val table = s.rt.router.table.map(r => (r.method, r.path, r.routeId, r.scope))
      assertEquals(
        table,
        Vector(
          ("POST", "/v1/query", "query.v1", Some(Scope.QUERY)),
          ("GET", "/v1/jobs/{jobId}", "jobs.get.v1", Some(Scope.READ)),
          ("GET", "/v1/jobs/{jobId}/result", "jobs.result.v1", Some(Scope.READ)),
          ("GET", "/v1/queries/{queryId}/evidence", "queries.evidence.v1", Some(Scope.READ)),
          ("GET", "/v1/evidence/{evidenceId}", "evidence.get.v1", Some(Scope.READ)),
          ("GET", "/v1/graph/nodes/{nodeId}", "graph.node.v1", Some(Scope.GRAPH)),
          ("GET", "/v1/graph/nodes/{nodeId}/neighbors", "graph.neighbors.v1", Some(Scope.GRAPH)),
          ("GET", "/v1/explain/{queryId}", "explain.v1", Some(Scope.AUDIT)),
          ("GET", "/healthz", "healthz", None),
          ("GET", "/readyz", "readyz", None),
          ("GET", "/metrics", "metrics", Some(Scope.METRICS))
        )
      )
      assert(table.filter(_._4.isEmpty).forall(r => r._2 == "/healthz" || r._2 == "/readyz"))
      assert(
        table.filter(_._2.startsWith("/v1")).forall(_._4.isDefined),
        "every /v1 route is authenticated"
      )
    } finally s.close()
  }

  test(
    "routes do not embed retrieval: the route and HTTP layers import no rag, port, resilience or " +
      "storage-api port code; storage-api use is limited to three record types"
  ) {
    val dirs = Vector(
      "src/main/scala/org/scholarchain/services/api",
      "src/main/scala/org/scholarchain/services/http"
    )
    val files = dirs
      .flatMap(d => Files.list(moduleFile(d)).iterator().asScala.toVector)
      .filter(_.toString.endsWith(".scala"))
    assert(files.size >= 4, files.toString)
    val forbidden = Vector(
      "org.scholarchain.rag",
      "CollaborationWorkflow",
      "GraphTemplates",
      "BoundedGraph",
      "ParameterizedQuery",
      "KeyValueStore",
      "GraphQuery",
      "VectorIndex",
      "org.scholarchain.services.ports",
      "org.scholarchain.services.resilience"
    )
    // storage-api: only these record types (JSON shapes of job state and graph values), never a
    // port trait, a table, a wildcard import or a fully qualified use
    val allowedStorage = Set("GraphValue", "JobState", "QueryJobRecord")
    val storageImport = """import org\.scholarchain\.storage\.api(?:\.schema)?\.(\{[^}]*\}|\w+)""".r
    files.foreach { f =>
      val src = new String(Files.readAllBytes(f), StandardCharsets.UTF_8)
      forbidden.foreach(w => assert(!src.contains(w), s"${f.getFileName} references $w"))
      val imported = storageImport
        .findAllMatchIn(src)
        .flatMap(_.group(1).stripPrefix("{").stripSuffix("}").split(",").map(_.trim))
        .toSet
      assert(imported.subsetOf(allowedStorage), s"${f.getFileName} imports storage-api $imported")
      val mentions = "org.scholarchain.storage".r.findAllMatchIn(src).size
      assertEquals(
        mentions,
        storageImport.findAllMatchIn(src).size,
        s"${f.getFileName}: storage-api referenced outside an allowed import"
      )
    }
    // the workflow is called from exactly one application service
    val app = Files
      .list(moduleFile("src/main/scala/org/scholarchain/services/app"))
      .iterator()
      .asScala
      .toVector
    val callers = app.filter(f =>
      new String(Files.readAllBytes(f), StandardCharsets.UTF_8).contains(".answer(")
    )
    assertEquals(callers.map(_.getFileName.toString), Vector("QueryService.scala"))
  }
}
