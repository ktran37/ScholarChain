package org.scholarchain.core

import java.nio.charset.StandardCharsets.UTF_8

import munit.FunSuite

import ViolationCode.*

/** P7-WO-01: the Neptune openCypher CSV layout contract (`neptune-opencypher-csv-v1`), the AUTHORED
  * and PUBLISHED_IN edge IDs, and the load-manifest rules for CSV and JSON-lines entries.
  *
  * The `ge-v1` literals were computed by an independent Python implementation of `Hashing.hash32`
  * (the same script reproduces `Fixtures.CoauthorEdgeId`).
  */
class NeptuneCsvSpec extends FunSuite with TestSupport {
  import Fixtures.*
  import AnalyticsFixtures.{EdgeBC, HashA, Policy, W2}
  import NeptuneCsv.*

  private val AuthoredId = "ge-v1:cc7a0ed6853ca224a1fbc2db714de4b2"
  private val PublishedInId = "ge-v1:56e3bfedca5442b944f2745b7f113eb0"
  private val VenueId = "dblp-venue:conf/example"
  private val Hex = "0123456789abcdef0123456789abcdef"

  private val publishedIn: GraphEdge = GraphEdge(
    edgeId = PublishedInId,
    fromId = W,
    edgeType = GraphEdgeType.PUBLISHED_IN,
    toId = VenueId,
    policyVersion = Policy,
    sourceEvidence = Vector(W),
    provenance = derivedProv(SchemaVersions.GraphEdge, "published-in/1")
  )

  private def has(vs: Vector[Violation], code: ViolationCode, path: String): Unit =
    assert(
      vs.exists(x => x.code == code && x.path == path),
      s"expected $code at '$path', got: ${vs.mkString("; ")}"
    )

  private def left[A](result: Either[Vector[Violation], A], code: ViolationCode, path: String) =
    result match {
      case Left(vs) => has(vs, code, path)
      case Right(a) => fail(s"expected $code at '$path', got: $a")
    }

  private def file(layout: NeptuneCsvLayout, rows: String*): String =
    (layout.headerLine +: rows).map(_ + LineTerminator).mkString

  // ---- layouts and headers -----------------------------------------------------------------------

  test("header order of every layout is fixed") {
    val expected = Vector(
      ":ID,:LABEL,displayName:String,normalizedName:String,identityConfidence:Double," +
        "resolutionPolicyVersion:String,runId:String",
      ":ID,:LABEL,title:String,normalizedTitle:String,year:Int,source:String," +
        "sourceRecordId:String,venueId:String,doi:String,arxivId:String,abstractTextRef:String," +
        "authorCount:Int,runId:String",
      ":ID,:LABEL,name:String,normalizedName:String,runId:String",
      ":ID,:LABEL,name:String,normalizedName:String,countryCode:String,runId:String",
      ":ID,:LABEL,label:String,normalizedLabel:String,parentTopicId:String,runId:String",
      ":ID,:START_ID,:END_ID,:TYPE,mentionId:String,authorOrdinal:Int,teamSize:Int,year:Int," +
        "resolutionConfidence:Double,policyVersion:String,runId:String",
      ":ID,:START_ID,:END_ID,:TYPE,policyVersion:String,sourceEvidence:String,runId:String",
      ":ID,:START_ID,:END_ID,:TYPE,jointPublicationCount:Long,firstCollaborationYear:Int," +
        "lastCollaborationYear:Int,windowStartYear:Int,windowEndYear:Int,windowLabel:String," +
        "policyVersion:String,representativeWorkIds:String,representativeWorkIdsRef:String," +
        "runId:String",
      ":ID,:START_ID,:END_ID,:TYPE,score:Double,rank:Int,source:String,policyVersion:String," +
        "runId:String",
      ":ID,:START_ID,:END_ID,:TYPE,basis:String,source:String,sourceAuthorId:String," +
        "researcherJoin:String,joinMentionId:String,joinLinkId:String,joinDecisionIds:String," +
        "inAffiliationHistory:Bool,lastKnown:Bool,firstYear:Int,lastYear:Int,years:String," +
        "sourceEvidence:String,policyVersion:String,runId:String"
    )
    assertEquals(layouts.map(_.headerLine), expected)
  }

  test("layouts cover the implemented labels and types, named as the graph enums and entries") {
    assertEquals(
      layouts.map(_.name),
      Vector(
        "Researcher",
        "Work",
        "Venue",
        "Institution",
        "Topic",
        "AUTHORED",
        "PUBLISHED_IN",
        "COAUTHORED_WITH",
        "HAS_TOPIC",
        "AFFILIATED_WITH"
      )
    )
    layouts.foreach { l =>
      l.kind match {
        case NeptuneCsvKind.NODE =>
          assert(GraphNodeType.values.exists(_.toString == l.name), l.name)
        case NeptuneCsvKind.RELATIONSHIP =>
          assert(GraphEdgeType.values.exists(_.toString == l.name), l.name)
      }
      assertEquals(layoutFor(l.name), Some(l))
    }
    assertEquals(layoutFor("researchers"), None)
    // Not loaded in Phase 7 (human decision 2026-11-12): no layout.
    Vector("RESOLVES_TO", "DERIVED_FROM", "SUPPORTED_BY").foreach(n =>
      assertEquals(layoutFor(n), None)
    )
    assertEquals(
      layouts.map(_.recordSchemaVersion),
      Vector(
        "researcher-v1",
        "work-v1",
        "venue-v1",
        "institution-v1",
        "topic-v1",
        "authorship-v1",
        "graph-edge-v1",
        "coauthor-edge-v1",
        "work-topic-link-v1",
        "affiliation-edge-v1"
      )
    )
    assertEquals(LayoutVersion.current, "neptune-opencypher-csv-v1")
  }

  test("header names have no space, comma, CR, LF or quote; property names are distinct") {
    val wires = NeptuneCsvType.values.map(_.wire).toSet
    assertEquals(wires, Set("String", "Int", "Long", "Double", "Bool"))
    layouts.foreach { l =>
      l.header.foreach { h =>
        assert(!h.exists(c => c == ' ' || c == ',' || c == '\r' || c == '\n' || c == '"'), h)
      }
      assertEquals(l.header.take(l.systemColumns.size), l.systemColumns)
      l.properties.foreach { p =>
        assert(isPropertyName(p.name), p.name)
        assert(wires.contains(p.tpe.wire))
        assertEquals(p.header, s"${p.name}:${p.tpe.wire}")
      }
      assertEquals(l.properties.map(_.name).distinct.size, l.properties.size)
      assert(l.properties.exists(_.name == "runId"), s"${l.name} carries no runId")
    }
    assert(!isPropertyName("has space") && !isPropertyName("a,b") && !isPropertyName("1x"))
    assert(!isPropertyName("a:b") && !isPropertyName("") && !isPropertyName(null))
  }

  // ---- rows from the existing records ------------------------------------------------------------

  test("node rows render from the core records with :ID equal to the StableIds value") {
    assertEquals(
      researcherRow(researcher),
      Right(s"$A,Researcher,Example Author One,example author one,0.97,er-v1,$RunId")
    )
    assertEquals(
      workRow(work),
      Right(
        s"$W,Work,An Example Paper on Distributed Systems,an example paper on distributed systems," +
          s"2024,dblp,conf/example/Example2024,$VenueId,10.1234/example,,,2,$RunId"
      )
    )
    assertEquals(
      venueRow(venue),
      Right(s"$VenueId,Venue,Example Conference,example conference,$RunId")
    )
    assertEquals(
      institutionRow(institution),
      Right(s"openalex:I456,Institution,Example University,example university,CH,$RunId")
    )
    assertEquals(
      topicRow(topic),
      Right(s"openalex:T789,Topic,Distributed Systems,distributed systems,,$RunId")
    )
    def id(row: Either[Vector[Violation], String]) = okAll(row).takeWhile(_ != ',')
    assertEquals(id(researcherRow(researcher)), ok(StableIds.openAlexResearcherId("A123")))
    assertEquals(id(workRow(work)), ok(StableIds.workId("dblp", "conf/example/Example2024")))
    assertEquals(id(institutionRow(institution)), institution.institutionId)
    assertEquals(id(topicRow(topic)), ok(StableIds.openAlexTopicId("T789")))
    val synthetic = ok(StableIds.syntheticEntityId(GraphNodeType.Venue, "example conference"))
    assertEquals(id(venueRow(venue.copy(venueId = synthetic))), synthetic)
    val orcidResearcher = researcher.copy(researcherId = B, externalIds = Map.empty)
    assertEquals(id(researcherRow(orcidResearcher)), ok(StableIds.orcidId("0000-0002-1825-0097")))
  }

  test("COAUTHORED_WITH row: coauthor edge ID, counts, years, window, evidence pointer") {
    val row = okAll(coauthoredWithRow(coauthorEdge))
    assertEquals(
      row,
      s"$CoauthorEdgeId,$A,$B,COAUTHORED_WITH,1,2024,2024,2015,2026,2015-2026,coauthor-v1,$W," +
        s"edge-support/$CoauthorEdgeId,$RunId"
    )
    val fields = okAll(parse(row).left.map(Vector(_))).head
    assertEquals(fields(0), ok(StableIds.coauthorEdgeId(B, A, Window, "coauthor-v1")))
    assertEquals(fields(12), EdgeSupportRecord.pointer(coauthorEdge.edgeId))
    // Two representative works: comma-joined in sorted order, so the field is quoted.
    val two = coauthorEdge.copy(
      jointPublicationCount = 2L,
      firstCollaborationYear = 2020,
      representativeWorkIds = Vector(W2, W)
    )
    val twoRow = okAll(coauthoredWithRow(two))
    assert(twoRow.contains("\"" + W2 + "," + W + "\""), twoRow)
    assertEquals(okAll(parse(twoRow).left.map(Vector(_))).head(11), s"$W2,$W")
  }

  test("AUTHORED and PUBLISHED_IN rows use the documented ge-v1 relationship IDs") {
    assertEquals(ok(StableIds.authoredEdgeId(A, W, M0, Policy)), AuthoredId)
    assertEquals(
      ok(StableIds.graphEdgeId(GraphEdgeType.AUTHORED, A, W, Policy, Seq(M0))),
      AuthoredId
    )
    assertEquals(
      authoredRow(authorship, Policy),
      Right(s"$AuthoredId,$A,$W,AUTHORED,$M0,0,2,2024,0.97,coauthor-v1,$RunId")
    )
    assertEquals(ok(StableIds.publishedInEdgeId(W, VenueId, Policy)), PublishedInId)
    assertEquals(
      publishedInRow(publishedIn),
      Right(s"$PublishedInId,$W,$VenueId,PUBLISHED_IN,coauthor-v1,$W,$RunId")
    )
    // A second mention of the same researcher on the same work is a second relationship.
    val other = ok(StableIds.authoredEdgeId(A, W, M1, Policy))
    assertNotEquals(other, AuthoredId)
    assertEquals(codeOf(StableIds.authoredEdgeId(A, W, "x", Policy)), MALFORMED_ID)
    assertEquals(codeOf(StableIds.authoredEdgeId(W, W, M0, Policy)), MALFORMED_ID)
    assertEquals(codeOf(StableIds.publishedInEdgeId(W, A, Policy)), MALFORMED_ID)
    assertEquals(codeOf(StableIds.publishedInEdgeId(W, VenueId, " ")), MALFORMED_ID)
  }

  test("RFC 4180 quoting: commas, quotes, CR, LF and non-ASCII round-trip through parse") {
    val name = "Example \"Quoted\", Venue\nSecond line\r\nThird – Zürich 東京 😀"
    val row = okAll(venueRow(venue.copy(name = name)))
    assertEquals(
      row,
      VenueId + ",Venue," + "\"Example \"\"Quoted\"\", Venue\nSecond line\r\nThird – Zürich 東京 😀\"," +
        s"example conference,$RunId"
    )
    assertEquals(
      parse(row),
      Right(Vector(Vector(VenueId, "Venue", name, venue.normalizedName, RunId)))
    )
    // Non-ASCII alone is not quoted, and the UTF-8 bytes decode to the same text.
    val label = "Théorie des graphes – 图论 😀"
    val topicLine = okAll(topicRow(topic.copy(label = label)))
    assert(topicLine.contains(s",$label,"), topicLine)
    val bytes = topicLine.getBytes(UTF_8)
    assert(bytes.length > topicLine.length)
    assertEquals(new String(bytes, UTF_8), topicLine)
    assertEquals(field("plain"), "plain")
    assertEquals(field("a,b"), "\"a,b\"")
    assertEquals(field("say \"x\""), "\"say \"\"x\"\"\"")
    assertEquals(field("cr\ronly"), "\"cr\ronly\"")
    assertEquals(field(""), "")
  }

  test("empty optional values are empty fields; required values are never empty") {
    val bare = work.copy(year = None, venueId = None, doi = None)
    val withoutDoi = bare.copy(workId = W) // dblp work ID needs no DOI
    val fields = okAll(parse(okAll(workRow(withoutDoi))).left.map(Vector(_))).head
    assertEquals(fields.size, WorkNodes.header.size)
    assertEquals(fields(4), "") // year
    assertEquals(fields(7), "") // venueId
    assertEquals(fields(8), "") // doi
    assertEquals(fields(9), "") // arxivId
    assertEquals(fields(10), "") // abstractTextRef
    assertEquals(okAll(institutionRow(institution.copy(countryCode = None))).split(",", -1)(4), "")
    val noYear = okAll(authoredRow(authorship.copy(year = None), Policy))
    assertEquals(noYear.split(",", -1)(7), "")
    val withRef = okAll(workRow(work.copy(abstractTextRef = Some("s3://example-curated/a/1.txt"))))
    assertEquals(withRef.split(",", -1)(10), "s3://example-curated/a/1.txt")
  }

  // ---- negative rows -----------------------------------------------------------------------------

  test("a blank, null, or malformed ID is refused, not rendered") {
    left(venueRow(venue.copy(venueId = "")), MALFORMED_ID, "venueId")
    left(venueRow(venue.copy(venueId = null)), MISSING_FIELD, "venueId")
    left(researcherRow(researcher.copy(researcherId = " ")), MALFORMED_ID, "researcherId")
    left(topicRow(topic.copy(topicId = "openalex:C1")), MALFORMED_ID, "topicId")
    left(coauthoredWithRow(coauthorEdge.copy(edgeId = EdgeBC)), MALFORMED_ID, "edgeId")
    left(coauthoredWithRow(coauthorEdge.copy(edgeId = "")), MALFORMED_ID, "edgeId")
    left(authoredRow(authorship, " "), MALFORMED_ID, "graphPolicyVersion")
    left(authoredRow(authorship.copy(mentionId = M1), Policy), MALFORMED_ID, "mentionId")
    left(publishedInRow(publishedIn.copy(edgeId = AuthoredId)), MALFORMED_ID, "edgeId")
    left(venueRow(venue.copy(provenance = null)), MISSING_PROVENANCE, "provenance")
  }

  test("PUBLISHED_IN refuses another edge type, wrong endpoints, and properties it would drop") {
    left(publishedInRow(edge), INVALID_VALUE, "edgeType")
    val toResearcher = publishedIn.copy(
      toId = A,
      edgeId = ok(StableIds.graphEdgeId(GraphEdgeType.PUBLISHED_IN, W, A, Policy, Seq(W)))
    )
    left(publishedInRow(toResearcher), MALFORMED_ID, "toId")
    left(
      publishedInRow(publishedIn.copy(properties = Map("note" -> "x"))),
      INVALID_VALUE,
      "properties"
    )
    val comma = "edge-support/a,b"
    val withComma = publishedIn.copy(
      sourceEvidence = Vector(comma),
      edgeId = ok(StableIds.graphEdgeId(GraphEdgeType.PUBLISHED_IN, W, VenueId, Policy, Seq(comma)))
    )
    left(publishedInRow(withComma), INVALID_VALUE, "sourceEvidence[0]")
  }

  test("text with an unpaired surrogate is refused (it has no UTF-8 encoding)") {
    val lone = "Bad " + 0xd800.toChar
    left(venueRow(venue.copy(name = lone)), INVALID_VALUE, "row.name")
    left(researcherRow(researcher.copy(displayName = lone)), INVALID_VALUE, "row.displayName")
  }

  // ---- header check ------------------------------------------------------------------------------

  test("checkHeader accepts the exact header and refuses every other one") {
    val l = ResearcherNodes
    val h = l.headerLine
    assertEquals(checkHeader(l, h), Right(()))
    assertEquals(checkHeader(l, h + "\r"), Right(()))
    assertEquals(checkHeader("Researcher", h), Right(()))
    left(checkHeader(l, ":LABEL,:ID" + h.drop(":ID,:LABEL".length)), INVALID_VALUE, "header[0]")
    left(checkHeader(l, h.stripSuffix(",runId:String")), INVALID_VALUE, "header[6]")
    left(checkHeader(l, h + ",extra:String"), INVALID_VALUE, "header[7]")
    left(
      checkHeader(l, h.replace("identityConfidence:Double", "identityConfidence:Float")),
      INVALID_VALUE,
      "header[4]"
    )
    left(checkHeader(l, h.replace(",:LABEL", ", :LABEL")), INVALID_VALUE, "header[1]")
    left(
      checkHeader(l, l.header.map(c => "\"" + c + "\"").mkString(",")),
      INVALID_VALUE,
      "header[0]"
    )
    left(checkHeader(l, 0xfeff.toChar.toString + h), INVALID_VALUE, "header")
    left(checkHeader(l, ""), INVALID_VALUE, "header[0]")
    left(checkHeader(l, null), MISSING_FIELD, "header")
    left(checkHeader(CoauthoredWithEdges, h), INVALID_VALUE, "header[1]")
    left(checkHeader("researchers", h), INVALID_VALUE, "name")
  }

  // ---- parser and file check ---------------------------------------------------------------------

  test("parse: LF and CRLF records, doubled quotes, empty fields, optional final terminator") {
    assertEquals(
      parse("a,\"b\"\"c\"\r\nd,\n,\"\""),
      Right(Vector(Vector("a", "b\"c"), Vector("d", ""), Vector("", "")))
    )
    assertEquals(parse(""), Right(Vector.empty))
    assertEquals(parse("x\n"), Right(Vector(Vector("x"))))
    assertEquals(parse("\"multi\nline\",y"), Right(Vector(Vector("multi\nline", "y"))))
  }

  test("parse refuses malformed CSV") {
    def bad(text: String, path: String): Unit = parse(text) match {
      case Left(v)  => assertEquals((v.code, v.path), (INVALID_VALUE, path), v.toString)
      case Right(r) => fail(s"accepted $text as $r")
    }
    bad("ok\nab\"c", "record[1]")
    bad("\"unclosed", "record[0]")
    bad("\"a\"b,c", "record[0]")
    bad("a\rb", "record[0]")
    bad(0xfeff.toChar.toString + "a", "text")
    assertEquals(parse(null).left.map(_.code), Left(MISSING_FIELD))
  }

  test("validateFile accepts files of rendered rows and counts the data records") {
    assertEquals(
      validateFile(
        ResearcherNodes,
        file(ResearcherNodes, okAll(researcherRow(researcher))),
        Policy
      ),
      Right(1L)
    )
    val special = okAll(venueRow(venue.copy(name = "A, \"B\"\nC – Zürich")))
    val other = okAll(venueRow(venue.copy(venueId = "dblp-venue:conf/other")))
    assertEquals(
      validateFile(VenueNodes, file(VenueNodes, okAll(venueRow(venue)), other), Policy),
      Right(2L)
    )
    assertEquals(validateFile(VenueNodes, file(VenueNodes, special), Policy), Right(1L))
    val files = Vector(
      WorkNodes -> okAll(workRow(work)),
      InstitutionNodes -> okAll(institutionRow(institution.copy(countryCode = None))),
      TopicNodes -> okAll(topicRow(topic)),
      AuthoredEdges -> okAll(authoredRow(authorship, Policy)),
      PublishedInEdges -> okAll(publishedInRow(publishedIn)),
      CoauthoredWithEdges -> okAll(coauthoredWithRow(coauthorEdge))
    )
    files.foreach((l, row) =>
      assertEquals(validateFile(l, file(l, row), Policy), Right(1L), l.name)
    )
    assertEquals(validateFile(VenueNodes, VenueNodes.headerLine, Policy), Right(0L))
    val crlf = VenueNodes.headerLine + "\r\n" + okAll(venueRow(venue)) + "\r\n"
    assertEquals(validateFile(VenueNodes, crlf, Policy), Right(1L))
    // Two representative works (a quoted field) and two source-evidence keys pass the row rules.
    val two = coauthorEdge.copy(
      jointPublicationCount = 2L,
      firstCollaborationYear = 2020,
      representativeWorkIds = Vector(W2, W)
    )
    val l = CoauthoredWithEdges
    assertEquals(validateFile(l, file(l, okAll(coauthoredWithRow(two))), Policy), Right(1L))
    val twoKeys = publishedIn.copy(
      sourceEvidence = Vector(W, W2),
      edgeId = ok(StableIds.graphEdgeId(GraphEdgeType.PUBLISHED_IN, W, VenueId, Policy, Seq(W, W2)))
    )
    val p = PublishedInEdges
    assertEquals(validateFile(p, file(p, okAll(publishedInRow(twoKeys))), Policy), Right(1L))
    left(validateFile(VenueNodes, crlf, " "), INVALID_VALUE, "graphPolicyVersion")
  }

  private def cellsOf(row: String): Vector[String] = okAll(parse(row).left.map(Vector(_))).head
  private def joined(cells: Vector[String]): String = cells.map(field).mkString(",")

  test("validateFile refuses bad headers and bad records") {
    val l = CoauthoredWithEdges
    val row = okAll(coauthoredWithRow(coauthorEdge))
    val cells = cellsOf(row)
    def withCell(i: Int, value: String) = joined(cells.updated(i, value))
    left(validateFile(l, "", Policy), MISSING_FIELD, "header")
    left(validateFile(l, file(ResearcherNodes, row), Policy), INVALID_VALUE, "header[1]")
    left(validateFile(l, file(l, "a,b"), Policy), INCONSISTENT_RECORD, "record[1]")
    left(validateFile(l, file(l, row, withCell(0, "")), Policy), MALFORMED_ID, "record[2].:ID")
    left(validateFile(l, file(l, withCell(0, AuthoredId)), Policy), MALFORMED_ID, "record[1].:ID")
    left(validateFile(l, file(l, withCell(1, W)), Policy), MALFORMED_ID, "record[1].:START_ID")
    left(
      validateFile(l, file(l, withCell(3, "AUTHORED")), Policy),
      INVALID_VALUE,
      "record[1].:TYPE"
    )
    left(
      validateFile(l, file(l, withCell(4, "x")), Policy),
      INVALID_VALUE,
      "record[1].jointPublicationCount"
    )
    left(
      validateFile(l, file(l, withCell(5, "2024.0")), Policy),
      INVALID_VALUE,
      "record[1].firstCollaborationYear"
    )
    left(
      validateFile(l, file(l, withCell(12, "")), Policy),
      MISSING_FIELD,
      "record[1].representativeWorkIdsRef"
    )
    left(validateFile(l, file(l, ""), Policy), INCONSISTENT_RECORD, "record[1]")
    val researcherCells = cellsOf(okAll(researcherRow(researcher)))
    val r = ResearcherNodes
    left(
      validateFile(r, file(r, joined(researcherCells.updated(4, "NaN"))), Policy),
      INVALID_VALUE,
      "record[1].identityConfidence"
    )
    left(
      validateFile(r, file(r, joined(researcherCells.updated(1, "Work"))), Policy),
      INVALID_VALUE,
      "record[1].:LABEL"
    )
    left(
      validateFile(r, file(r, joined(researcherCells.updated(0, W))), Policy),
      MALFORMED_ID,
      "record[1].:ID"
    )
  }

  // ---- cross-field row rules (code review P7-WO-01 finding 1) ------------------------------------

  test("COAUTHORED_WITH rows: :ID recomputed, pair order, window, years, works, pointer, policy") {
    val l = CoauthoredWithEdges
    val cells = cellsOf(okAll(coauthoredWithRow(coauthorEdge)))
    def check(cs: Vector[String], policy: String = Policy) =
      validateFile(l, file(l, joined(cs)), policy)
    def bad(cs: Vector[String], code: ViolationCode, column: String) =
      left(check(cs), code, s"record[1].$column")
    assertEquals(check(cells), Right(1L))
    // A valid coedge-v1 ID of another window (pointer kept consistent with it) is refused.
    val otherId = ok(StableIds.coauthorEdgeId(A, B, TimeWindow(2016, 2026), Policy))
    bad(
      cells.updated(0, otherId).updated(12, EdgeSupportRecord.pointer(otherId)),
      MALFORMED_ID,
      ":ID"
    )
    // Another policy in the row: the ID no longer matches, and the run policy differs.
    bad(cells.updated(10, "coauthor-v2"), MALFORMED_ID, ":ID")
    bad(cells.updated(10, "coauthor-v2"), INCONSISTENT_RECORD, "policyVersion")
    // A row consistent under another policy is refused only for the run-policy mismatch.
    val v2Id = ok(StableIds.coauthorEdgeId(A, B, Window, "coauthor-v2"))
    val v2 = cells
      .updated(0, v2Id)
      .updated(10, "coauthor-v2")
      .updated(12, EdgeSupportRecord.pointer(v2Id))
    assertEquals(check(v2, "coauthor-v2"), Right(1L))
    bad(v2, INCONSISTENT_RECORD, "policyVersion")
    // Reversed pair and self-loop.
    bad(cells.updated(1, cells(2)).updated(2, cells(1)), INVALID_PAIR_ORDER, ":START_ID")
    bad(cells.updated(2, cells(1)), INVALID_PAIR_ORDER, ":START_ID")
    // Support pointer: any other non-empty value is refused.
    bad(
      cells.updated(12, EdgeSupportRecord.pointer(EdgeBC)),
      INCONSISTENT_RECORD,
      "representativeWorkIdsRef"
    )
    bad(
      cells.updated(12, "s3://example-graph/pointers/1"),
      INCONSISTENT_RECORD,
      "representativeWorkIdsRef"
    )
    // Window label and window years.
    bad(cells.updated(9, "2015-2025"), INCONSISTENT_RECORD, "windowLabel")
    bad(cells.updated(7, "2027"), INVALID_TIME_WINDOW, "windowStartYear")
    bad(cells.updated(8, "99999"), INVALID_TIME_WINDOW, "windowEndYear")
    // Collaboration years: first after last, and outside the window.
    bad(cells.updated(5, "2025"), INVALID_TIME_WINDOW, "firstCollaborationYear")
    bad(cells.updated(5, "2010"), INCONSISTENT_RECORD, "firstCollaborationYear")
    // Representative works: not a work ID, unsorted, more than the joint count; count at least 1.
    bad(cells.updated(11, A), MALFORMED_ID, "representativeWorkIds[0]")
    bad(cells.updated(4, "2").updated(11, s"$W,$W2"), INCONSISTENT_RECORD, "representativeWorkIds")
    bad(cells.updated(11, s"$W2,$W"), INCONSISTENT_RECORD, "representativeWorkIds")
    bad(cells.updated(4, "0"), INVALID_VALUE, "jointPublicationCount")
  }

  test("AUTHORED rows: :ID recomputed with the run's graph policy, mention bound to the work") {
    val l = AuthoredEdges
    val cells = cellsOf(okAll(authoredRow(authorship, Policy)))
    def check(cs: Vector[String], policy: String = Policy) =
      validateFile(l, file(l, joined(cs)), policy)
    def bad(cs: Vector[String], code: ViolationCode, column: String, policy: String = Policy) =
      left(check(cs, policy), code, s"record[1].$column")
    assertEquals(check(cells), Right(1L))
    // A valid ge-v1 ID of another mention, or of another policy, is refused.
    bad(cells.updated(0, ok(StableIds.authoredEdgeId(A, W, M1, Policy))), MALFORMED_ID, ":ID")
    bad(
      cells.updated(0, ok(StableIds.authoredEdgeId(A, W, M0, "coauthor-v2"))),
      MALFORMED_ID,
      ":ID"
    )
    bad(cells.updated(0, PublishedInId), MALFORMED_ID, ":ID")
    // The file check takes the graph policy: a row of another policy is refused.
    val v2 = cells
      .updated(0, ok(StableIds.authoredEdgeId(A, W, M0, "coauthor-v2")))
      .updated(9, "coauthor-v2")
    bad(v2, INCONSISTENT_RECORD, "policyVersion")
    assertEquals(check(v2, "coauthor-v2"), Right(1L))
    bad(cells, INCONSISTENT_RECORD, "policyVersion", "coauthor-v2")
    // The mention must be the mention ID of (:END_ID, authorOrdinal).
    bad(cells.updated(4, M1), MALFORMED_ID, "mentionId")
    bad(cells.updated(5, "1"), MALFORMED_ID, "mentionId")
    bad(cells.updated(4, A), MALFORMED_ID, "mentionId")
    // Positions: ordinal below teamSize, teamSize at least 1.
    bad(cells.updated(4, M1).updated(5, "1").updated(6, "1"), INCONSISTENT_RECORD, "authorOrdinal")
    bad(cells.updated(6, "0"), INVALID_VALUE, "teamSize")
    bad(cells.updated(5, "-1"), INVALID_VALUE, "authorOrdinal")
    // Endpoints (finding 12): a researcher starts the edge, a work ends it.
    bad(cells.updated(1, W), MALFORMED_ID, ":START_ID")
    bad(cells.updated(2, A), MALFORMED_ID, ":END_ID")
    bad(cells.updated(2, VenueId), MALFORMED_ID, ":END_ID")
  }

  test("PUBLISHED_IN rows: :ID recomputed from endpoints, policy and sorted source evidence") {
    val l = PublishedInEdges
    val cells = cellsOf(okAll(publishedInRow(publishedIn)))
    def check(cs: Vector[String], policy: String = Policy) =
      validateFile(l, file(l, joined(cs)), policy)
    def bad(cs: Vector[String], code: ViolationCode, column: String) =
      left(check(cs), code, s"record[1].$column")
    assertEquals(check(cells), Right(1L))
    bad(cells.updated(0, AuthoredId), MALFORMED_ID, ":ID")
    bad(cells.updated(5, W2), MALFORMED_ID, ":ID")
    bad(cells.updated(2, "dblp-venue:conf/other"), MALFORMED_ID, ":ID")
    bad(cells.updated(4, "coauthor-v2"), MALFORMED_ID, ":ID")
    bad(cells.updated(4, "coauthor-v2"), INCONSISTENT_RECORD, "policyVersion")
    bad(cells.updated(5, s"$W,$W2"), INCONSISTENT_RECORD, "sourceEvidence")
    bad(cells.updated(5, s"$W,"), INVALID_VALUE, "sourceEvidence[1]")
    // Endpoints (finding 12): a work starts the edge, a venue ends it.
    bad(cells.updated(1, VenueId), MALFORMED_ID, ":START_ID")
    bad(cells.updated(1, A), MALFORMED_ID, ":START_ID")
    bad(cells.updated(2, W), MALFORMED_ID, ":END_ID")
  }

  // ---- whitespace, blanks, numbers, duplicates, bytes (findings 2, 4, 5, 9, 10, 12) -------------

  test("a value with leading or trailing whitespace is quoted, and refused unquoted") {
    assertEquals(field(" lead"), "\" lead\"")
    assertEquals(field("trail "), "\"trail \"")
    assertEquals(field("\ttab"), "\"\ttab\"")
    assertEquals(field("nbsp" + 0x00a0.toChar), "\"nbsp" + 0x00a0.toChar + "\"")
    assertEquals(field("inner space"), "inner space")
    assert(!needsQuotes("a b") && needsQuotes(" ") && !needsQuotes(""))
    val padded = venue.copy(name = " Padded Venue ")
    val row = okAll(venueRow(padded))
    assert(row.contains(",\" Padded Venue \","), row)
    assertEquals(cellsOf(row)(2), " Padded Venue ")
    assertEquals(validateFile(VenueNodes, file(VenueNodes, row), Policy), Right(1L))
    val bare = row.replace("\" Padded Venue \"", " Padded Venue ")
    left(validateFile(VenueNodes, file(VenueNodes, bare), Policy), INVALID_VALUE, "record[1].name")
    val tab = row.replace("\" Padded Venue \"", "Padded Venue\t")
    left(validateFile(VenueNodes, file(VenueNodes, tab), Policy), INVALID_VALUE, "record[1].name")
  }

  test("a blank value is refused: MISSING_FIELD when required, INVALID_VALUE when optional") {
    val r = ResearcherNodes
    val cells = cellsOf(okAll(researcherRow(researcher)))
    left(
      validateFile(r, file(r, joined(cells.updated(2, "   "))), Policy),
      MISSING_FIELD,
      "record[1].displayName"
    )
    val w = WorkNodes
    val workCells = cellsOf(okAll(workRow(work)))
    left(
      validateFile(w, file(w, joined(workCells.updated(8, " "))), Policy),
      INVALID_VALUE,
      "record[1].doi"
    )
    assertEquals(validateFile(w, file(w, joined(workCells.updated(8, ""))), Policy), Right(1L))
  }

  test("numbers: exponent and negative-zero doubles accepted; Int and Long overflow refused") {
    val r = ResearcherNodes
    val small = okAll(researcherRow(researcher.copy(identityConfidence = 1.0e-4)))
    assertEquals(cellsOf(small)(4), "1.0E-4")
    assertEquals(validateFile(r, file(r, small), Policy), Right(1L))
    val negZero = okAll(researcherRow(researcher.copy(identityConfidence = -0.0)))
    assertEquals(cellsOf(negZero)(4), "-0.0")
    assertEquals(validateFile(r, file(r, negZero), Policy), Right(1L))
    val a = AuthoredEdges
    val authored = cellsOf(okAll(authoredRow(authorship, Policy)))
    assertEquals(validateFile(a, file(a, joined(authored.updated(8, "1.0E-4"))), Policy), Right(1L))
    assertEquals(validateFile(a, file(a, joined(authored.updated(8, "-0.0"))), Policy), Right(1L))
    left(
      validateFile(a, file(a, joined(authored.updated(6, "2147483648"))), Policy),
      INVALID_VALUE,
      "record[1].teamSize"
    )
    val c = CoauthoredWithEdges
    val coauthored = cellsOf(okAll(coauthoredWithRow(coauthorEdge)))
    left(
      validateFile(c, file(c, joined(coauthored.updated(5, "2147483648"))), Policy),
      INVALID_VALUE,
      "record[1].firstCollaborationYear"
    )
    left(
      validateFile(c, file(c, joined(coauthored.updated(4, "9223372036854775808"))), Policy),
      INVALID_VALUE,
      "record[1].jointPublicationCount"
    )
  }

  test("a repeated :ID within one file is refused at the later record") {
    val r = ResearcherNodes
    val row = okAll(researcherRow(researcher))
    val renamed = okAll(researcherRow(researcher.copy(displayName = "Other Spelling")))
    left(validateFile(r, file(r, row, renamed), Policy), INVALID_VALUE, "record[2].:ID")
    val c = CoauthoredWithEdges
    val edge = okAll(coauthoredWithRow(coauthorEdge))
    val other = okAll(
      coauthoredWithRow(
        coauthorEdge.copy(provenance = derivedProv(SchemaVersions.CoauthorEdge, "x"))
      )
    )
    left(validateFile(c, file(c, edge, other), Policy), INVALID_VALUE, "record[2].:ID")
    left(validateFile(c, file(c, edge, edge, edge), Policy), INVALID_VALUE, "record[2].:ID")
  }

  test("checkHeader and validateFile agree on every header, including quoted names") {
    val l = ResearcherNodes
    val h = l.headerLine
    val quotedAll = l.header.map(c => "\"" + c + "\"").mkString(",")
    val quotedOne = l.header.updated(3, "\"" + l.header(3) + "\"").mkString(",")
    val headers = Vector(
      h,
      quotedAll,
      quotedOne,
      ":LABEL,:ID" + h.drop(":ID,:LABEL".length),
      h + ",extra:String",
      h.replace(",:LABEL", ", :LABEL"),
      h.stripSuffix(",runId:String")
    )
    def paths(x: Either[Vector[Violation], ?]) = x.left.map(_.map(v => (v.code, v.path)))
    headers.foreach { line =>
      assertEquals(
        paths(validateFile(l, line + LineTerminator, Policy)),
        paths(checkHeader(l, line)).map(_ => 0L),
        line
      )
    }
    left(checkHeader(l, quotedOne), INVALID_VALUE, "header[3]")
    left(validateFile(l, quotedOne + LineTerminator, Policy), INVALID_VALUE, "header[3]")
    left(checkHeader(l, h + "\n" + h), INVALID_VALUE, "header")
    left(checkHeader(l, "\":ID"), INVALID_VALUE, "header")
  }

  test("validateFile on bytes decodes UTF-8 strictly instead of replacing bad bytes") {
    val v = VenueNodes
    val good = file(v, okAll(venueRow(venue.copy(name = "Zürich 東京 😀 Venue"))))
    assertEquals(validateFile(v, good.getBytes(UTF_8), Policy), Right(1L))
    val prefix = (v.headerLine + LineTerminator + VenueId + ",Venue,").getBytes(UTF_8)
    val rest = (",example conference," + RunId + LineTerminator).getBytes(UTF_8)
    def withName(name: Array[Byte]): Array[Byte] = prefix ++ name ++ rest
    assertEquals(validateFile(v, withName("Name".getBytes(UTF_8)), Policy), Right(1L))
    val offset = prefix.length + 1
    val n = 'N'.toByte
    val invalid = Vector(
      Array[Byte](n, 0xff.toByte, 'x'.toByte), // not a UTF-8 byte
      Array[Byte](n, 0xc0.toByte, 0xaf.toByte), // overlong '/'
      Array[Byte](n, 0xed.toByte, 0xa0.toByte, 0x80.toByte), // encoded surrogate U+D800
      Array[Byte](n, 0x80.toByte) // lone continuation byte
    )
    invalid.foreach { name =>
      val bytes = withName(name)
      validateFile(v, bytes, Policy) match {
        case Left(Vector(x)) =>
          assertEquals((x.code, x.path), (INVALID_VALUE, "bytes"))
          assert(x.message.contains(s"byte offset $offset"), x.message)
        case other => fail(s"expected one bytes violation, got $other")
      }
      // A replacing decoder hides the defect: the decoded text passes the text check.
      assertEquals(validateFile(v, new String(bytes, UTF_8), Policy), Right(1L))
    }
    // A sequence cut off at the end of the input.
    val truncated = good.getBytes(UTF_8) ++ Array[Byte](0xe2.toByte, 0x82.toByte)
    left(validateFile(v, truncated, Policy), INVALID_VALUE, "bytes")
    // A UTF-8 byte order mark decodes to U+FEFF and is refused by the text rules.
    val bom = Array[Byte](0xef.toByte, 0xbb.toByte, 0xbf.toByte) ++ good.getBytes(UTF_8)
    left(validateFile(v, bom, Policy), INVALID_VALUE, "text")
    left(validateFile(v, null: Array[Byte], Policy), MISSING_FIELD, "bytes")
    assertEquals(decodeUtf8(Array.emptyByteArray), Right(""))
  }

  test("authoredRow and authoredEdgeIdOf report each failure at the argument it concerns") {
    left(authoredRow(authorship, " "), MALFORMED_ID, "graphPolicyVersion")
    def pathOf(a: AuthorshipRecord, policy: String) = authoredEdgeIdOf(a, policy) match {
      case Left(v)   => v.path
      case Right(id) => fail(s"expected a violation, got $id")
    }
    assertEquals(pathOf(authorship, " "), "graphPolicyVersion")
    assertEquals(pathOf(authorship.copy(researcherId = W), Policy), "researcherId")
    assertEquals(pathOf(authorship.copy(workId = A), Policy), "workId")
    assertEquals(pathOf(authorship.copy(mentionId = "x"), Policy), "mentionId")
    assertEquals(authoredEdgeIdOf(authorship, Policy), Right(AuthoredId))
  }

  // ---- ID spaces ---------------------------------------------------------------------------------

  test("no ID spaces are needed: node IDs of the five labels are disjoint by format") {
    val labels = Vector(
      GraphNodeType.Researcher,
      GraphNodeType.Work,
      GraphNodeType.Venue,
      GraphNodeType.Institution,
      GraphNodeType.Topic
    )
    val samples: Map[GraphNodeType, Vector[String]] = Map(
      GraphNodeType.Researcher -> Vector(A, B, "s2author:1741101", s"scid-v1:$Hex"),
      GraphNodeType.Work -> Vector(W, "doi:10.1234/example", "openalex:W42", s"scw-v1:$Hex"),
      GraphNodeType.Venue -> Vector(VenueId, "openalex:S1", s"venue-v1:$Hex"),
      GraphNodeType.Institution -> Vector("openalex:I456", "ror:02mhbdp94", s"institution-v1:$Hex"),
      GraphNodeType.Topic -> Vector(
        "openalex:T789",
        "openalex:subfields/1702",
        s"topic-v1:$Hex",
        "acm-topic:x"
      )
    )
    samples.foreach { (label, ids) =>
      ids.foreach { id =>
        assertEquals(labels.filter(IdFormat.isNodeId(_, id)), Vector(label), id)
      }
    }
    assert(layouts.forall(l => !l.headerLine.contains("(")), "a header uses an ID space")
  }

  // ---- schema version ----------------------------------------------------------------------------

  test("the CSV layout version is a file layout: outside all and allKnown, refused in provenance") {
    val v = SchemaVersions.NeptuneOpenCypherCsv
    assertEquals(v.current, "neptune-opencypher-csv-v1")
    assertEquals(SchemaVersions.fileLayouts, Vector(v))
    assert(!SchemaVersions.all.contains(v) && !SchemaVersions.allKnown.contains(v))
    assertEquals(SchemaVersions.all.size, 23)
    assert(!SchemaVersions.allKnown.exists(_.current == v.current))
    has(
      summon[Validator[Provenance]].validate(derivedProv(v)),
      UNSUPPORTED_SCHEMA_VERSION,
      "provenance.schemaVersion"
    )
    left(
      venueRow(venue.copy(provenance = derivedProv(v))),
      UNSUPPORTED_SCHEMA_VERSION,
      "provenance.schemaVersion"
    )
  }

  // ---- load manifest and run manifest ------------------------------------------------------------

  private val base = AnalyticsFixtures.loadManifest

  private def csv(name: String, window: Option[TimeWindow] = None): LoadEntry =
    LoadEntry(
      target = LoadTarget.NEPTUNE,
      name = name,
      format = OutputFormat.CSV,
      paths = Vector(s"out/neptune-csv/$name"),
      window = window,
      recordCount = 3L,
      contentHash = HashA,
      schemaVersion = SchemaVersions.NeptuneOpenCypherCsv.current
    )

  private def jsonLines(target: LoadTarget, name: String, schema: SchemaVersion): LoadEntry =
    LoadEntry(
      target = target,
      name = name,
      format = OutputFormat.JSON_LINES,
      paths = Vector(s"out/jsonl/$name"),
      window = Some(Window),
      recordCount = 3L,
      contentHash = HashA,
      schemaVersion = schema.current
    )

  private val loaderReady: LoadManifest = base.copy(entries =
    base.entries ++ layouts
      .filter(_.name != "COAUTHORED_WITH")
      .map(l => csv(l.name)) ++ Vector(
      csv("COAUTHORED_WITH", Some(Window)), // same key as the PARQUET entry except the format
      jsonLines(LoadTarget.DYNAMODB, "researcher-metrics", SchemaVersions.ResearcherMetrics),
      jsonLines(LoadTarget.S3_VECTORS, "researcher-profile-v1", SchemaVersions.SemanticSummary),
      csv("neptune-csv/researchers").copy(target = LoadTarget.S3)
    )
  )

  private def badManifest(m: LoadManifest, code: ViolationCode, path: String): Unit = {
    has(summon[Validator[LoadManifest]].validate(m), code, path)
    assert(Contracts.write(m).isLeft)
  }

  test("LoadManifest: CSV NEPTUNE and JSON_LINES entries validate next to PARQUET and round-trip") {
    assertEquals(summon[Validator[LoadManifest]].validate(base), Vector.empty[Violation])
    assertEquals(summon[Validator[LoadManifest]].validate(loaderReady), Vector.empty[Violation])
    val json = okAll(Contracts.write(loaderReady))
    assertEquals(Contracts.read[LoadManifest](json), Right(loaderReady))
    assert(json.contains("\"format\":\"CSV\"") && json.contains("\"format\":\"JSON_LINES\""))
  }

  test("LoadManifest: CSV and the CSV layout version go together; NEPTUNE CSV names a layout") {
    val n = loaderReady.entries.size
    def withEntry(e: LoadEntry) = loaderReady.copy(entries = loaderReady.entries :+ e)
    badManifest(
      withEntry(csv("Researcher", Some(Window)).copy(schemaVersion = "researcher-v1")),
      INCONSISTENT_RECORD,
      s"entries[$n].schemaVersion"
    )
    badManifest(
      withEntry(csv("Researcher", Some(Window)).copy(format = OutputFormat.PARQUET)),
      INCONSISTENT_RECORD,
      s"entries[$n].format"
    )
    badManifest(
      withEntry(
        jsonLines(LoadTarget.DYNAMODB, "bridges", SchemaVersions.BridgeRecord)
          .copy(schemaVersion = SchemaVersions.NeptuneOpenCypherCsv.current)
      ),
      INCONSISTENT_RECORD,
      s"entries[$n].format"
    )
    badManifest(withEntry(csv("researchers")), INVALID_VALUE, s"entries[$n].name")
    badManifest(withEntry(csv("RESOLVES_TO")), INVALID_VALUE, s"entries[$n].name")
    badManifest(withEntry(csv("Researcher")), INVALID_VALUE, "entries")
  }

  test("LoadManifest: entries holding other files never share or nest paths (finding 6)") {
    val n = loaderReady.entries.size
    def withEntry(e: LoadEntry) = loaderReady.copy(entries = loaderReady.entries :+ e)
    val parquet = base.entries.head
    assertEquals((parquet.target, parquet.name), (LoadTarget.NEPTUNE, "COAUTHORED_WITH"))
    val parquetPath = parquet.paths.head
    Vector(parquetPath, parquetPath + "/", parquetPath + "/part-0.csv", "out/COAUTHORED_WITH")
      .foreach { p =>
        badManifest(
          withEntry(csv("COAUTHORED_WITH").copy(paths = Vector(p))),
          INVALID_VALUE,
          s"entries[$n].paths[0]"
        )
      }
    badManifest(
      withEntry(csv("COAUTHORED_WITH").copy(paths = Vector("out/neptune-csv/x", parquetPath))),
      INVALID_VALUE,
      s"entries[$n].paths[1]"
    )
    // The same files listed for another target (Phase 6: NEPTUNE and S3) may share the path.
    val s3Copy = parquet.copy(target = LoadTarget.S3, name = "coauthor-edges")
    assertEquals(
      summon[Validator[LoadManifest]].validate(withEntry(s3Copy)),
      Vector.empty[Violation]
    )
    badManifest(
      withEntry(s3Copy.copy(contentHash = AnalyticsFixtures.HashB)),
      INVALID_VALUE,
      s"entries[$n].paths[0]"
    )
    // A sibling whose name only starts with the same characters does not overlap.
    assertEquals(
      summon[Validator[LoadManifest]].validate(
        withEntry(csv("COAUTHORED_WITH").copy(paths = Vector(parquetPath + "0")))
      ),
      Vector.empty[Violation]
    )
  }

  test("SparkRunManifest: one table may be listed in two formats; CSV needs the layout version") {
    val m = AnalyticsFixtures.runManifest
    val parquet = m.outputs.head
    val csvOut = parquet.copy(
      path = "out/neptune-csv/COAUTHORED_WITH/window=2015-2026",
      format = OutputFormat.CSV,
      schemaVersion = SchemaVersions.NeptuneOpenCypherCsv.current
    )
    val both = m.copy(outputs = Vector(parquet, csvOut))
    assertEquals(summon[Validator[SparkRunManifest]].validate(both), Vector.empty[Violation])
    assertEquals(Contracts.read[SparkRunManifest](okAll(Contracts.write(both))), Right(both))
    // Distinct-path rule (finding 6): the CSV output may not share or nest the PARQUET path.
    Vector(
      parquet.path,
      parquet.path + "/",
      parquet.path + "/csv",
      parquet.path.stripSuffix("/window=2015-2026")
    ).foreach { p =>
      has(
        summon[Validator[SparkRunManifest]].validate(
          m.copy(outputs = Vector(parquet, csvOut.copy(path = p)))
        ),
        INVALID_VALUE,
        "outputs[1].path"
      )
    }
    val sibling = csvOut.copy(path = parquet.path + "0")
    assertEquals(
      summon[Validator[SparkRunManifest]].validate(m.copy(outputs = Vector(parquet, sibling))),
      Vector.empty[Violation]
    )
    has(
      summon[Validator[SparkRunManifest]].validate(
        m.copy(outputs = Vector(parquet, csvOut.copy(schemaVersion = parquet.schemaVersion)))
      ),
      INCONSISTENT_RECORD,
      "outputs[1].schemaVersion"
    )
    has(
      summon[Validator[SparkRunManifest]].validate(m.copy(outputs = Vector(parquet, parquet))),
      INVALID_VALUE,
      "outputs"
    )
  }
}
