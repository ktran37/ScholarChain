package org.scholarchain.services

import munit.FunSuite

import org.scholarchain.services.TestKit.*
import org.scholarchain.services.http.Paths

/** `GET /v1/graph/nodes/{nodeId}` and `.../neighbors`: bounded depth, edge types, count and time,
  * cursor pagination, and node-type handling.
  */
class GraphApiSpec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(120, "s")

  private lazy val s = running()
  override def afterAll(): Unit = s.close()

  private val bryant = Paths.encode(Bryant)

  test("a researcher node and a work node; an encoded slash stays inside the ID") {
    val r = s.get(s"/v1/graph/nodes/$bryant")
    assertEquals(r.status, 200, r.body)
    assertEquals(r.json("nodeId").str, Bryant)
    assertEquals(
      r.json("properties").obj.keySet.toSet,
      Set("displayName", "normalizedName", "identityConfidence", "resolutionPolicyVersion")
    )
    assertEquals(r.json("links")("neighbors").str, s"/v1/graph/nodes/$bryant/neighbors")
    val work = s.get(s"/v1/graph/nodes/${Paths.encode("dblp:conf/dac/1995")}")
    assertEquals(work.status, 200, work.body)
    assertEquals(work.json("label").str, "Work")
    assertEquals(work.json("properties")("year").num, 1995.0)
  }

  test("unknown, malformed and unsupported nodes") {
    assertErrorShape(
      s.get(s"/v1/graph/nodes/${Paths.encode("orcid:0000-0002-1825-0097")}"),
      404,
      "NODE_NOT_FOUND"
    )
    assertErrorShape(s.get("/v1/graph/nodes/%20"), 400, "INVALID_ID")
    assertErrorShape(
      s.get(s"/v1/graph/nodes/${Paths.encode("ror:00wmhkr98")}"),
      422,
      "UNSUPPORTED_NODE_TYPE"
    )
    assertErrorShape(
      s.get(s"/v1/graph/nodes/${Paths.encode("dblp:conf/dac/1995")}/neighbors"),
      422,
      "UNSUPPORTED_NODE_TYPE"
    )
  }

  test("unbounded exploration is rejected: depth, limit, unknown parameters, repeated parameters") {
    val base = s"/v1/graph/nodes/$bryant/neighbors"
    Vector(
      "depth=0",
      "depth=4",
      "depth=x",
      "limit=0",
      "limit=201",
      "direction=up",
      "foo=1",
      "depth=1&depth=2",
      "window=1990-1999",
      "edgeTypes=KNOWS",
      "edgeTypes="
    )
      .foreach(q => assertErrorShape(s.get(s"$base?$q"), 400, "INVALID_PARAMETER"))
    Vector("AUTHORED", "HAS_TOPIC", "PUBLISHED_IN", "COAUTHORED_WITH,AUTHORED").foreach(t =>
      assertErrorShape(s.get(s"$base?edgeTypes=$t"), 422, "UNSUPPORTED_EDGE_TYPE")
    )
  }

  test("depth-1 coauthors and affiliations; depth 2 reaches further and stays bounded") {
    val one = s.get(s"/v1/graph/nodes/$bryant/neighbors?limit=200")
    assertEquals(one.status, 200, one.body)
    val items = one.json("items").arr
    assert(items.nonEmpty)
    assert(items.forall(_("depth").num == 1))
    assert(
      items.forall(i => Set("COAUTHORED_WITH", "AFFILIATED_WITH").contains(i("edge")("type").str))
    )
    assert(items.forall(_("edge")("from").str == Bryant))
    val two =
      s.get(s"/v1/graph/nodes/$bryant/neighbors?depth=2&limit=200&edgeTypes=COAUTHORED_WITH")
    assertEquals(two.status, 200)
    assert(
      two
        .json("total")
        .num >= one.json("items").arr.count(_("edge")("type").str == "COAUTHORED_WITH")
    )
    assertEquals(two.json("bounds")("maxDepth").num, 3.0)
    val in = s.get(s"/v1/graph/nodes/$bryant/neighbors?direction=in")
    assert(
      in.json("items").arr.forall(_("edge")("type").str == "COAUTHORED_WITH"),
      "AFFILIATED_WITH only points out"
    )
  }

  test(
    "cursor pagination: pages cover every item exactly once; a cursor is valid for its query only"
  ) {
    val base = s"/v1/graph/nodes/$bryant/neighbors?depth=2&edgeTypes=COAUTHORED_WITH"
    val all = s
      .get(s"$base&limit=200")
      .json("items")
      .arr
      .toVector
      .map(i => (i("nodeId").str, i("edge")("from").str, i("depth").num))
    assert(all.size >= 2, all.toString)
    var cursor: Option[String] = None
    val seen = Vector.newBuilder[(String, String, Double)]
    var pages = 0
    var continue = true
    while (continue && pages < 100) {
      val r = s.get(s"$base&limit=1" + cursor.fold("")(c => s"&cursor=$c"))
      assertEquals(r.status, 200, r.body)
      seen ++= r
        .json("items")
        .arr
        .toVector
        .map(i => (i("nodeId").str, i("edge")("from").str, i("depth").num))
      pages += 1
      cursor = r.json("nextCursor").strOpt
      continue = cursor.isDefined
    }
    assertEquals(seen.result(), all)
    val c = s.get(s"$base&limit=1").json("nextCursor").str
    assertErrorShape(
      s.get(s"/v1/graph/nodes/$bryant/neighbors?depth=1&limit=1&cursor=$c"),
      400,
      "INVALID_CURSOR"
    )
    assertErrorShape(s.get(s"$base&limit=1&cursor=not-a-cursor"), 400, "INVALID_CURSOR")
  }

  test(
    "finding 10: a cursor offset near Int.MaxValue gives an empty last page, never a negative cursor"
  ) {
    val base = s"/v1/graph/nodes/$bryant/neighbors?window=1996-2009&limit=1"
    val first = s.get(base)
    assertEquals(first.status, 200, first.body)
    val cursor = first.json("nextCursor").str
    val decoded =
      new String(java.util.Base64.getUrlDecoder.decode(cursor), "UTF-8").split("\\|", -1)
    assertEquals(decoded(0), "v1")
    val huge = java.util.Base64.getUrlEncoder.withoutPadding
      .encodeToString(s"v1|${Int.MaxValue}|${decoded(2)}".getBytes("UTF-8"))
    val last = s.get(s"$base&cursor=$huge")
    assertEquals(last.status, 200, last.body)
    assertEquals(last.json("items").arr.size, 0)
    assertEquals(last.json("nextCursor"), ujson.Null, last.body)
    assertEquals(last.json("total").num, first.json("total").num)
  }
}
