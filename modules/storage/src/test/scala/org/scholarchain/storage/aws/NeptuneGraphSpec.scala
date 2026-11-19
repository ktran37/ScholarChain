package org.scholarchain.storage.aws

import munit.FunSuite

import org.scholarchain.storage.api.*

/** P13B-B4: the Neptune data API adapters (`GraphQuery` over openCypher, `GraphBulkLoader` over the
  * bulk loader) against a local stub (REST-JSON, SigV4 `neptune-db`).
  */
class NeptuneGraphSpec extends FunSuite {

  private def withStub(
      handler: StubRequest => StubResponse
  )(test: (StubServer, LiveClients) => Unit): Unit = {
    val server = new StubServer(handler)
    try StubKit.withClients(server)(c => test(server, c))
    finally server.close()
  }

  private def ok(js: String) = StubResponse.restJson(200, js)

  private val request = GraphLoadRequest(
    "s3://t-graph/graph/neptune-load/run-x/nodes/0123456789abcdef/",
    "opencypher",
    "arn:aws:iam::000000000000:role/t-loader",
    "eu-west-1",
    LoadMode.NEW,
    failOnError = true,
    LoadParallelism.MEDIUM,
    updateSingleCardinalityProperties = false,
    userProvidedEdgeIds = true,
    queueRequest = true,
    dependencies = Vector("load-0001")
  )

  test("openCypher: POST /opencypher with the query and its parameters as JSON; rows parsed") {
    withStub(_ =>
      ok(
        """{"results":[{"id":"r1","n":3,"score":0.5,"ok":true,"names":["a","b"],"missing":null}]}"""
      )
    ) { (server, c) =>
      val q = ParameterizedQuery
        .of(
          "MATCH (r:Researcher {id: $id}) RETURN r.id AS id LIMIT $n",
          Map("id" -> GraphValue.GString("r1"), "n" -> GraphValue.GLong(3)),
          10
        )
        .toOption
        .get
      val rows = c.graph.run(q).toOption.get
      assertEquals(
        rows,
        Vector(
          Map(
            "id" -> GraphValue.GString("r1"),
            "n" -> GraphValue.GLong(3),
            "score" -> GraphValue.GDouble(0.5),
            "ok" -> GraphValue.GBool(true),
            "names" -> GraphValue.GList(Vector(GraphValue.GString("a"), GraphValue.GString("b"))),
            "missing" -> GraphValue.GNull
          )
        )
      )
      val r = server.requests.head
      assertEquals((r.method, r.path), ("POST", "/opencypher"))
      assertEquals(r.signedService, Some("neptune-db"))
      val sent = r.text
      assert(sent.contains("MATCH (r:Researcher"), sent)
      val params = ujson.read(r.json("parameters").str)
      assertEquals(params("id").str, "r1")
      assertEquals(params("n").num, 3.0)
    }
  }

  test("openCypher: at most maxRows rows; a node or map value is Invalid, never flattened") {
    withStub(_ => ok("""{"results":[{"x":1},{"x":2},{"x":3}]}""")) { (_, c) =>
      val q = ParameterizedQuery.of("MATCH (n) RETURN n.x AS x", Map.empty, 2).toOption.get
      assertEquals(c.graph.run(q).map(_.size), Right(2))
    }
    withStub(_ => ok("""{"results":[{"n":{"~id":"1","~labels":["Researcher"]}}]}""")) { (_, c) =>
      val q = ParameterizedQuery.of("MATCH (n) RETURN n", Map.empty, 2).toOption.get
      assert(c.graph.run(q).left.exists(_.isInstanceOf[StorageError.Invalid]))
    }
  }

  test("StartLoaderJob: POST /loader with every request field; the load ID is returned") {
    withStub(_ => ok("""{"status":"200 OK","payload":{"loadId":"load-0002"}}""")) { (server, c) =>
      assertEquals(c.bulkLoader.submit(request), Right("load-0002"))
      val r = server.requests.head
      assertEquals((r.method, r.path), ("POST", "/loader"))
      val b = r.json
      assertEquals(b("source").str, request.source)
      assertEquals(b("format").str, "opencypher")
      assertEquals(b("iamRoleArn").str, request.iamRoleArn)
      assertEquals(b("region").str, "eu-west-1")
      assertEquals(b("mode").str, "NEW")
      assertEquals(b("parallelism").str, "MEDIUM")
      assertEquals(b("dependencies").arr.map(_.str).toVector, Vector("load-0001"))
      assertEquals(server.requests.size, 1, "never retried by the SDK")
    }
  }

  test(
    "StartLoaderJob: a 5xx or a timeout is Transient (unknown outcome) and is sent exactly once"
  ) {
    withStub(_ => StubResponse.restJsonError(500, "InternalFailureException")) { (server, c) =>
      assertEquals(c.bulkLoader.submit(request).left.map(_.retryable), Left(true))
      assertEquals(server.requests.size, 1)
    }
    withStub(_ => ok("""{"status":"200 OK","payload":{}}""")) { (_, c) =>
      assertEquals(
        c.bulkLoader.submit(request).left.map(_.retryable),
        Left(true),
        "no load ID: unknown outcome"
      )
    }
  }

  test("GetLoaderJobStatus: GET /loader/<id>; status mapping; records, source and errors parsed") {
    var status = "LOAD_COMPLETED"
    withStub(_ =>
      ok(
        s"""{"status":"200 OK","payload":{"feedCount":[{"LOAD_COMPLETED":1}],"overallStatus":{"fullUri":"s3://t-graph/x/","runNumber":1,"retryNumber":0,"status":"$status","totalTimeSpent":3,"startTime":1,"totalRecords":42,"totalDuplicates":0,"parsingErrors":0,"datatypeMismatchErrors":0,"insertErrors":0},"failedFeeds":[{"status":"LOAD_FAILED"}]}}"""
      )
    ) { (server, c) =>
      assertEquals(
        c.bulkLoader.status("load-0002"),
        Right(
          GraphLoadStatus(
            "load-0002",
            GraphLoadState.COMPLETED,
            42L,
            Vector.empty,
            Some("s3://t-graph/x/")
          )
        )
      )
      assertEquals(
        (server.requests.head.method, server.requests.head.path),
        ("GET", "/loader/load-0002")
      )
      val expected = Vector(
        "LOAD_NOT_STARTED" -> GraphLoadState.QUEUED,
        "LOAD_IN_QUEUE" -> GraphLoadState.QUEUED,
        "LOAD_IN_PROGRESS" -> GraphLoadState.IN_PROGRESS,
        "LOAD_FAILED" -> GraphLoadState.FAILED,
        "LOAD_DATA_DEADLOCK" -> GraphLoadState.FAILED,
        "LOAD_CANCELLED_BY_USER" -> GraphLoadState.FAILED,
        "SOMETHING_NEW" -> GraphLoadState.FAILED
      )
      expected.foreach { (st, state) =>
        status = st
        assertEquals(c.bulkLoader.status("load-0002").map(_.state), Right(state), st)
      }
      status = "LOAD_FAILED"
      assertEquals(c.bulkLoader.status("load-0002").map(_.errors), Right(Vector("LOAD_FAILED")))
    }
  }

  test(
    "ListLoaderJobs: GET /loader?limit=<n>&includeQueuedLoads=true; order kept; limit checked first"
  ) {
    withStub(_ =>
      ok("""{"status":"200 OK","payload":{"loadIds":["load-0003","load-0002","load-0001"]}}""")
    ) { (server, c) =>
      assertEquals(
        c.bulkLoader.listLoads(100),
        Right(Vector("load-0003", "load-0002", "load-0001"))
      )
      val r = server.requests.head
      assertEquals((r.method, r.path), ("GET", "/loader"))
      assertEquals(
        (r.query.get("limit"), r.query.get("includeQueuedLoads")),
        (Some("100"), Some("true"))
      )
      server.clear()
      assert(c.bulkLoader.listLoads(0).isLeft)
      assert(c.bulkLoader.listLoads(101).isLeft)
      assertEquals(server.requests.size, 0)
    }
  }

  test("error mapping: 404 NotFound, 400 Invalid, 429 and 5xx Transient") {
    Vector(
      StubResponse.restJsonError(404, "LoadNotFoundException") -> "NotFound",
      StubResponse.restJsonError(400, "BadRequestException") -> "Invalid",
      StubResponse.restJsonError(400, "MalformedQueryException") -> "Invalid",
      StubResponse.restJsonError(429, "TooManyRequestsException") -> "Transient",
      StubResponse.restJsonError(400, "ThrottlingException") -> "Transient",
      StubResponse.restJsonError(500, "InternalFailureException") -> "Transient",
      StubResponse.restJsonError(503, "ServiceUnavailable") -> "Transient"
    ).foreach { (resp, expected) =>
      withStub(_ => resp) { (_, c) =>
        val e = c.bulkLoader.status("load-0001").swap.toOption.get
        assertEquals(e.getClass.getSimpleName, expected, s"HTTP ${resp.status}")
        assertEquals(e.retryable, expected == "Transient")
      }
    }
  }
}
