package org.scholarchain.rag.runtime

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.rag.Fixtures
import org.scholarchain.storage.api.*

/** The fixed template set, the bounded executor, and the pinned evaluation fixtures. */
class GraphTemplatesSpec extends FunSuite {

  private val clock: () => Long = () => System.nanoTime()

  test(
    "fixtures: the vendored Phase 7 sample files have the pinned sha256 (evaluation set version)"
  ) {
    val pinned = Map(
      "neptune/AFFILIATED_WITH/part-00000.csv" -> "5a6d5a1f3913fc563b12512d9b25f242d91e83b6b4c7fe59c880bea832adcb0b",
      "neptune/AUTHORED/part-00000.csv" -> "797caa1bafebc6dd00978ffd13949f49f01abc6be02d686845bf174f79494e41",
      "neptune/COAUTHORED_WITH/part-00000.csv" -> "eb1cdc3295292ac254e62797d58633a873757d6947858fde45fdb624d59173c3",
      "neptune/HAS_TOPIC/part-00000.csv" -> "914106807422667914486a74eb3a12077b8dbe202a9a16af58792590397218ec",
      "neptune/Institution/part-00000.csv" -> "c589f4469bf830c0bd10a8457da3b90fc448f6147bbb6952f9618e67a5d0c0c0",
      "neptune/Researcher/part-00000.csv" -> "df7dd9c32eb0b64f3bd9314fbeb270b6d8094e1452273b13a2fe1f89f3d73540",
      "neptune/Topic/part-00000.csv" -> "5fb68ca7d20b8c873d05bbe1d5700367726712a07b95522a9d1d1d3d94d133f1",
      "neptune/Work/part-00000.csv" -> "f68ffa204c1cf7c20fc76f1f7be1eda8d37d9c2c9d3d19a1930b3add2c87ebfc",
      "jsonl/bridges/part-00000.jsonl" -> "d70fd945c5a0900f24a0fdef61b0018c38d2c1d1644c8f6d0eef0e139ff378b6",
      "jsonl/community-membership/part-00000.jsonl" -> "4a93e98954d5ff8e65e6d2395b22875100d9f51a60a15a1594f77e696ea3b75a",
      "jsonl/component-membership/part-00000.jsonl" -> "c648d43585d9d7b45bed06acaacd96f519ac952a1b5aa84f0cad07be1301d9ed",
      "jsonl/coreness/part-00000.jsonl" -> "bf2ba5d5541b46682286c5c7c42eb30f5577c4ecb9a989a99c4ebf5cc131c2f1",
      "jsonl/edge-support/part-00000.jsonl" -> "a5b867813d0a9debd6158d78e7301204e3c477566b355576781b4c755e5b3960",
      "jsonl/path-evidence/part-00000.jsonl" -> "c6a61a2577ba72b3ae238bb137d55da6deeb323612741856e6f6ee0e9d717527",
      "jsonl/researcher-metrics/part-00000.jsonl" -> "adb827565763f93580dc41a34d5ccf1602c43ed0facffe91c6cb2382600a610c",
      "jsonl/researcher-resolution/part-00000.jsonl" -> "fd4bfcd33dd0429c2992209336bd8e519ed44bd80c0674f46a09a60d46ce18f1"
    )
    pinned.foreach { (path, sha) =>
      val in = getClass.getResourceAsStream(s"/fixtures/p7-wo-02b/$path")
      val bytes =
        try in.readAllBytes()
        finally in.close()
      assertEquals(Fixtures.sha256Hex(bytes), sha, path)
    }
    val g = RuntimeFixtures.sampleGraph()
    assertEquals(g.nodes.values.count(_.label == "Researcher"), 205)
    assertEquals(g.rels.count(_.tpe == "COAUTHORED_WITH"), 360)
  }

  test("every template is a valid read-only parameterized query with no string literal") {
    assertEquals(GraphTemplates.all.map(_.name).distinct.size, GraphTemplates.all.size)
    GraphTemplates.all.foreach { t =>
      assert(!t.text.exists(c => c == '\'' || c == '"'), t.name)
      assert(t.parameters.contains("limit"), t.name)
      val params = t.parameters
        .filterNot(_ == "limit")
        .map(p => p -> (GraphValue.GString("x"): GraphValue))
        .toMap +
        ("limit" -> GraphValue.GLong(2))
      assert(ParameterizedQuery.of(t.text, params, 2).isRight, t.name)
      assert(t.maxRows <= ParameterizedQuery.MaxRows, t.name)
    }
  }

  test("only template text reaches the graph port; user text travels as a parameter") {
    val g = new TemplateGraph
    val bg = new BoundedGraph(g, 2000, clock)
    val evil = "x' }) MATCH (n) DETACH DELETE n //"
    val r = bg.run(
      GraphTemplates.ResearchersByName,
      Map(
        "normalizedName" -> GraphValue.GString(evil),
        "surnameSuffix" -> GraphValue.GString(" n")
      ),
      5
    )
    assert(r.isRight, r.toString)
    assertEquals(g.queries.size, 1)
    assertEquals(g.queries.head.text, GraphTemplates.ResearchersByName.text)
    assertEquals(g.queries.head.parameters("normalizedName"), GraphValue.GString(evil))
    // a raw query that is not a template is refused by the fake (and could not be built from text)
    assert(
      g.run(
        ParameterizedQuery
          .of("MATCH (n) RETURN n LIMIT $limit", Map("limit" -> GraphValue.GLong(1)), 1)
          .toOption
          .get
      ).isLeft
    )
    assert(ParameterizedQuery.of("MATCH (n) DETACH DELETE n", Map.empty, 1).isLeft)
  }

  test("bounds: limit, list size, parameter names, unknown template, truncation") {
    val g = RuntimeFixtures.sampleGraph()
    val bg = new BoundedGraph(g, 2000, clock)
    assert(
      bg.run(
        GraphTemplates.ResearcherById,
        Map("researcherIds" -> BoundedGraph.strings(Vector("x"))),
        0
      ).isLeft
    )
    assert(
      bg.run(
        GraphTemplates.ResearcherById,
        Map("researcherIds" -> BoundedGraph.strings(Vector("x"))),
        101
      ).isLeft
    )
    assert(
      bg.run(
        GraphTemplates.ResearcherById,
        Map("researcherIds" -> BoundedGraph.strings((1 to 101).map(_.toString))),
        5
      ).isLeft
    )
    assert(bg.run(GraphTemplates.ResearcherById, Map("other" -> GraphValue.GLong(1)), 5).isLeft)
    val forged = GraphTemplates.ResearcherById.copy(
      text = "MATCH (r:Researcher) RETURN r LIMIT $limit",
      parameters = Vector("limit")
    )
    assert(bg.run(forged, Map.empty, 5).left.exists(_.contains("unknown")))
    val window = Map("startYear" -> GraphValue.GLong(2010), "endYear" -> GraphValue.GLong(2029))
    val cut = bg.run(GraphTemplates.WindowResearchers, window, 10).toOption.get
    assertEquals((cut.rows.size, cut.truncated), (10, true))
    val all = bg.run(GraphTemplates.WindowResearchers, window, 500).toOption.get
    assertEquals((all.rows.size, all.truncated), (117, false))
    assert(bg.records.forall(r => GraphTemplates.byName(r.template).isDefined))
    assert(
      bg.records.exists(_.outcome == "LIMIT_REFUSED") && bg.records.exists(
        _.outcome == "LIST_REFUSED"
      )
    )
  }

  test("timeout: a graph call that does not answer in time fails, it does not hang") {
    val g = RuntimeFixtures.sampleGraph()
    g.delayMs = 2000
    val bg = new BoundedGraph(g, 100, clock)
    val started = System.nanoTime()
    val r = bg.run(
      GraphTemplates.ResearcherById,
      Map("researcherIds" -> BoundedGraph.strings(Vector("orcid:0000-0001-5024-6613"))),
      1
    )
    assert(r.left.exists(_.contains("no answer within 100 ms")), r.toString)
    assert((System.nanoTime() - started) / 1000000L < 1500)
    assertEquals(bg.records.last.outcome, "TIMEOUT_OR_FAILURE")
  }

  test("windows: exact, containing, latest by default, temporal overlap, refused") {
    val ws = Vector(RuntimeFixtures.W1, RuntimeFixtures.W2, RuntimeFixtures.W3)
    def c(a: Option[Int], b: Option[Int]) = QueryConstraints(a, b)
    assertEquals(
      Windows.choose(c(Some(2010), Some(2029)), ws, false).map(_._1),
      Right(Vector(RuntimeFixtures.W3))
    )
    val (in, note) = Windows.choose(c(Some(2015), Some(2020)), ws, false).toOption.get
    assertEquals(in, Vector(RuntimeFixtures.W3))
    assert(note.head.text.contains("covers more years"))
    assertEquals(
      Windows.choose(c(None, None), ws, false).map(_._1),
      Right(Vector(RuntimeFixtures.W3))
    )
    assertEquals(
      Windows.choose(c(Some(2000), Some(2015)), ws, true).map(_._1),
      Right(Vector(RuntimeFixtures.W2, RuntimeFixtures.W3))
    )
    assert(Windows.choose(c(Some(2000), Some(2015)), ws, false).isLeft)
  }
}
