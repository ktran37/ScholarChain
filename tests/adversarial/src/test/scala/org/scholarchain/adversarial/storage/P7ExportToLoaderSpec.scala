package org.scholarchain.adversarial.storage

import org.scholarchain.core.*
import org.scholarchain.spark.SparkSuite
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.*
import org.scholarchain.storage.load.*

import P7Kit.*

/** P7-WO-06 items 1 to 3: Spark export -> core file contract -> storage loader (fakes).
  *
  *   1. every staged Neptune node and edge `:ID` equals the ID Spark wrote in Parquet; AUTHORED by
  *      the meaning of review round 1 finding 8;
  *   2. every loaded COAUTHORED_WITH edge traces to exactly `jointPublicationCount` edge-support
  *      items, all Work nodes of the run;
  *   3. a reload writes nothing, and each kind of changed input is caught before any write; after a
  *      PARTIAL pass, other CSV or JSON-lines content under the SAME run ID is refused for the
  *      whole run before any write (repair 05: run-level content binding, RUN_CONTENT_CHANGED),
  *      while the legitimate resumes (a table withheld in pass 1; only Parquet bytes, Parquet
  *      hashes or absolute paths differ) complete; quoted CSV values equal Spark's Parquet values
  *      (P7-WO-06b, review round 13 findings 1 to 5).
  */
class P7ExportToLoaderSpec extends SparkSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(20, "min")

  private lazy val x: SparkExport = P7Export.get(this)
  private def run = x.run

  private def completed(f: TestKit.Fakes, r: RunFixture = run): LoadReport = {
    val rep = loaderOf(f).load(r.location, x.inputs)
    assertEquals(
      rep.status,
      RunStatus.COMPLETED,
      rep.entries
        .filterNot(_.status == EntryStatus.NOT_SELECTED)
        .map(e => (e.name, e.status, e.detail))
        .toString
    )
    rep
  }

  /** Loads `r` on fresh fakes and requires a refusal with `code` and nothing written. */
  private def refusedWith(r: RunFixture, code: RefusalCode, clue: String): LoadReport = {
    val f = x.seeded(r)
    val before = stateOf(f)
    val rep = loaderOf(f).load(r.location, x.inputs)
    assertEquals(rep.status, RunStatus.REFUSED, s"$clue: ${rep.refusal}")
    assertEquals(refusalCode(rep), Some(code.toString), s"$clue: ${rep.refusal}")
    assertEquals(stateOf(f), before, s"$clue: something was written")
    assertEquals(f.graph.requests, Vector.empty, clue)
    rep
  }

  // ---- 1. Neptune IDs equal Spark IDs ----------------------------------------------------------

  /** `(layout -> sorted (:ID, :START_ID, :END_ID))` expected from the Parquet records Spark wrote;
    * node layouts have empty endpoints.
    */
  private def expectedFromParquet(policy: String): Map[String, Vector[(String, String, String)]] = {
    def nodes(ids: Vector[String]) = ids.map(i => (i, "", "")).sorted
    Map(
      "Researcher" -> nodes(x.records[CanonicalResearcher]("researchers").map(_.researcherId)),
      "Work" -> nodes(x.records[WorkRecord]("works").map(_.workId)),
      "Venue" -> nodes(x.records[Venue]("venues").map(_.venueId)),
      "Institution" -> nodes(x.records[Institution]("institutions").map(_.institutionId)),
      "Topic" -> nodes(x.records[Topic]("topics").map(_.topicId)),
      "COAUTHORED_WITH" -> x
        .records[CoauthorEdge]("coauthor-edges")
        .map(e => (e.edgeId, e.researcherA, e.researcherB))
        .sorted,
      "PUBLISHED_IN" -> x
        .records[GraphEdge]("published-in")
        .map(e => (e.edgeId, e.fromId, e.toId))
        .sorted,
      "AFFILIATED_WITH" -> x
        .records[AffiliationEdge]("affiliation-edges")
        .map(e => (e.edgeId, e.researcherId, e.institutionId))
        .sorted,
      // HAS_TOPIC has no edge-ID field in Parquet: the ID is the core formula over the record.
      "HAS_TOPIC" -> x
        .records[WorkTopicLink]("work-topic-links")
        .map(l =>
          (
            StableIds
              .hasTopicEdgeId(l.workId, l.topicId, l.provenance.sourceDataset, policy)
              .toOption
              .get,
            l.workId,
            l.topicId
          )
        )
        .sorted,
      // AUTHORED: review round 1 finding 8. The Parquet row has no edge ID; :ID is the core formula
      // with the manifest's graph policy (checked separately below).
      "AUTHORED" -> x
        .records[AuthorshipRecord]("authored")
        .map(a =>
          (
            StableIds.authoredEdgeId(a.researcherId, a.workId, a.mentionId, policy).toOption.get,
            a.researcherId,
            a.workId
          )
        )
        .sorted
    )
  }

  private def observed(rows: Map[String, Vector[Map[String, String]]]) =
    rows.map((layout, rs) =>
      layout -> rs
        .map(r => (r(":ID"), r.getOrElse(":START_ID", ""), r.getOrElse(":END_ID", "")))
        .sorted
    )

  /** Layouts whose staged IDs differ from `expected` (empty when all equal). */
  private def idMismatches(
      got: Map[String, Vector[(String, String, String)]],
      expected: Map[String, Vector[(String, String, String)]]
  ): Set[String] =
    (got.keySet ++ expected.keySet).filter(k => got.get(k) != expected.get(k))

  test("1. every staged Neptune node and edge :ID equals the ID Spark wrote in Parquet") {
    val f = x.seeded()
    val rep = completed(f)
    val rows = stagedRows(f, run.runId)
    assertEquals(rows.keySet, NeptuneCsv.layouts.map(_.name).toSet)
    val expected = expectedFromParquet(run.policy)
    assertEquals(idMismatches(observed(rows), expected), Set.empty[String])
    // hand-derived sizes: 5 researchers (A-D and the u:Y singleton), 5 works, 3+2+3+1+2 = 11
    // positions, 2 works in a venue, 3 topic links, 3 affiliations (B-I1, B-I2, A-I1); B-C, A-B
    // twice (two windows), A-C, C-D, C-u:Y, D-u:Y
    assertEquals(
      expected.view.mapValues(_.size).toMap,
      Map(
        "Researcher" -> 5,
        "Work" -> 5,
        "Venue" -> 1,
        "Institution" -> 2,
        "Topic" -> 2,
        "AUTHORED" -> 11,
        "PUBLISHED_IN" -> 2,
        "HAS_TOPIC" -> 3,
        "AFFILIATED_WITH" -> 3,
        "COAUTHORED_WITH" -> 7
      )
    )
    // every staged byte is a Spark byte: each staged file is one of the run's part files, and the
    // staged set is exactly the Spark part files (markers left out); 2 part files per layout
    val sparkParts = NeptuneCsv.layouts
      .flatMap(l => run.csvFiles(l.name).map((n, b) => (l.name, n) -> b.toVector))
      .toMap
    val got = staged(f, run.runId).map((k, b) => (k._3, k._4) -> b.toVector).toMap
    assertEquals(got, sparkParts)
    assert(NeptuneCsv.layouts.forall(l => run.csvFiles(l.name).size == 2), "partitions.output = 2")
    assert(NeptuneCsv.layouts.forall(l => run.markerFiles(run.csvEntry(l.name)).nonEmpty))
    assert(!staged(f, run.runId).exists((k, _) => RunFiles.isMarker(k._4)))
    // what the fake Neptune holds is exactly the staged set
    assertEquals(f.graph.loaded, stagedUris(f, run.runId))
    assertEquals(rep.neptuneLoadIds.size, 2)
    // the evidence keys in DynamoDB are the Neptune IDs (both directions)
    assertEquals(
      items(f, "affiliation-edges").flatMap(_.string("edgeId")).toSet,
      rows("AFFILIATED_WITH").map(_(":ID")).toSet
    )
    assertEquals(
      items(f, "work-topic-links").flatMap(_.string("edgeId")).toSet,
      rows("HAS_TOPIC").map(_(":ID")).toSet
    )
  }

  test(
    "1. AUTHORED: (:START_ID, :END_ID, mentionId) equal the Parquet row; :ID = authoredEdgeId with the manifest graph policy"
  ) {
    val f = x.seeded()
    completed(f)
    val authored = stagedRows(f, run.runId)("AUTHORED")
    val parquet = x.records[AuthorshipRecord]("authored")
    assertEquals(
      authored.map(r => (r(":START_ID"), r(":END_ID"), r("mentionId"))).sorted,
      parquet.map(a => (a.researcherId, a.workId, a.mentionId)).sorted
    )
    assertEquals(run.policy, "coauthor-v1")
    assertEquals(run.run.graphPolicyVersion, run.policy)
    authored.foreach { r =>
      assertEquals(
        Right(r(":ID")),
        StableIds.authoredEdgeId(r(":START_ID"), r(":END_ID"), r("mentionId"), run.policy),
        r
      )
      assertEquals(r("policyVersion"), run.policy)
    }
    // one ID per mention, even where a researcher has two positions on works
    assertEquals(authored.map(_(":ID")).distinct.size, authored.size)
    // Teeth: the same rows recomputed with another policy, or with the endpoints swapped (refused
    // by core or another ID), never give the staged ID, for EVERY row, so the equality above cannot
    // hold by accident.
    authored.foreach { r =>
      assertNotEquals(
        StableIds
          .authoredEdgeId(r(":START_ID"), r(":END_ID"), r("mentionId"), "coauthor-v2")
          .toOption,
        Some(r(":ID"))
      )
      assertNotEquals(
        StableIds
          .authoredEdgeId(r(":END_ID"), r(":START_ID"), r("mentionId"), run.policy)
          .toOption,
        Some(r(":ID")),
        s"endpoints swapped: $r"
      )
    }
  }

  // Teeth of the TEST HELPER only (review round 13 NIT): `idMismatches`, which test 1 relies on,
  // reports each kind of difference. The loader-side refusals of shifted IDs are the item 3 tests.
  test(
    "1. teeth (test helper): the ID comparison reports a shifted, dropped, extra or missing ID"
  ) {
    val expected = expectedFromParquet(run.policy)
    val got = observed(run.rows("Researcher").groupBy(_ => "Researcher")) ++
      expected.removed("Researcher")
    assertEquals(idMismatches(got, expected), Set.empty[String])
    val shifted = got.updated(
      "Researcher",
      got("Researcher").updated(0, ("openalex:A5999999999", "", "")).sorted
    )
    assertEquals(idMismatches(shifted, expected), Set("Researcher"))
    assertEquals(idMismatches(got.updated("Work", got("Work").drop(1)), expected), Set("Work"))
    val extra = got("Venue") :+ (("dblp-venue:conf/extra", "", ""))
    assertEquals(idMismatches(got.updated("Venue", extra.sorted), expected), Set("Venue"))
    assertEquals(idMismatches(got - "Topic", expected), Set("Topic"))
  }

  // ---- 2. COAUTHORED_WITH traces to its works --------------------------------------------------

  test(
    "2. every loaded COAUTHORED_WITH edge has exactly jointPublicationCount edge-support items, all Work nodes"
  ) {
    val f = x.seeded()
    completed(f)
    val rows = stagedRows(f, run.runId)
    val works = rows("Work").map(_(":ID")).toSet
    val support = TestKit.physical(Tables.loaderTable("edge-support").get)
    val parquetSupport = x.records[EdgeSupportRecord]("edge-support").groupBy(_.edgeId)
    val coauthored = rows("COAUTHORED_WITH")
    assert(coauthored.exists(_("jointPublicationCount").toLong >= 2), "a multi-work edge (B-C)")
    coauthored.foreach { r =>
      val id = r(":ID")
      val count = r("jointPublicationCount").toLong
      val page = f.tables
        .query(support, "edgeId" -> AttributeValue.S(id), Some(run.runId + "#"), 1000, None)
        .fold(e => fail(e.message), identity)
      assertEquals(page.next, None)
      val recs = page.items.map(i => readJson[EdgeSupportRecord](i.string(Tables.Record).get))
      assertEquals(recs.size.toLong, count, id)
      assertEquals(recs.map(_.workId).toSet, parquetSupport(id).map(_.workId).toSet, id)
      assert(recs.forall(s => works.contains(s.workId)), s"$id: support outside the Work nodes")
      assert(
        recs.forall(s => s.researcherA == r(":START_ID") && s.researcherB == r(":END_ID")),
        id
      )
      assertEquals(recs.map(_.year).min, r("firstCollaborationYear").toInt, id)
      assertEquals(recs.map(_.year).max, r("lastCollaborationYear").toInt, id)
      assert(r("representativeWorkIds").split(",").toSet.subsetOf(recs.map(_.workId).toSet), id)
      assertEquals(r("representativeWorkIdsRef"), EdgeSupportRecord.pointer(id))
    }
    // no orphan support item
    assertEquals(
      items(f, "edge-support").flatMap(_.string("edgeId")).toSet,
      coauthored.map(_(":ID")).toSet
    )
  }

  /** The B-C edge (count 2) and its support lines. */
  private def multiWorkEdge: Map[String, String] =
    run.rows("COAUTHORED_WITH").find(_("jointPublicationCount").toLong >= 2).get

  test("2. a COAUTHORED_WITH edge missing one supporting work is refused, nothing written") {
    val id = multiWorkEdge(":ID")
    var dropped = false
    val r = run.mapJsonl("edge-support") { (_, ls) =>
      ls.filterNot { l =>
        val hit = !dropped && readJson[EdgeSupportRecord](l).edgeId == id
        if (hit) dropped = true
        hit
      }
    }
    assert(dropped)
    refusedWith(r, RefusalCode.COAUTHOR_EVIDENCE_MISMATCH, "support line removed")
  }

  test("2. a COAUTHORED_WITH count raised above its support (core-valid row) is refused") {
    val id = multiWorkEdge(":ID")
    val l = NeptuneCsv.CoauthoredWithEdges
    val col = l.columnNames.indexOf("jointPublicationCount")
    val r = run.mapCsv("COAUTHORED_WITH")((_, rows) =>
      rows.map(c => if (c.head == id) c.updated(col, (c(col).toLong + 1).toString) else c)
    )
    // the core file check accepts the row (the count is not part of the edge ID)
    r.csvFiles("COAUTHORED_WITH")
      .foreach((n, b) => assert(NeptuneCsv.validateFile(l, b, run.policy).isRight, n))
    refusedWith(r, RefusalCode.COAUTHOR_EVIDENCE_MISMATCH, "count + 1")
  }

  test("2. a supporting work that is not a Work node of the run is refused") {
    val id = multiWorkEdge(":ID")
    val ghost = StableIds.workId("doi", "10.5555/fixture.ghost").toOption.get
    var moved = false
    val r = run.mapJsonl("edge-support") { (_, ls) =>
      ls.map { line =>
        val s = readJson[EdgeSupportRecord](line)
        if (!moved && s.edgeId == id) {
          moved = true
          writeJson(s.copy(workId = ghost))
        } else line
      }
    }
    assert(moved)
    // representative work IDs may name the moved work; either evidence rule refuses
    refusedWith(r, RefusalCode.COAUTHOR_EVIDENCE_MISMATCH, "ghost work")
  }

  test("2. an edge-support item for an edge that is not in the CSV is refused") {
    val drop = multiWorkEdge(":ID")
    val l = NeptuneCsv.CoauthoredWithEdges
    // the edge is removed from the CSV, its support lines stay
    val r = run.mapCsv("COAUTHORED_WITH")((_, rows) => rows.filterNot(_.head == drop))
    assertEquals(r.rows("COAUTHORED_WITH").size, run.rows("COAUTHORED_WITH").size - 1)
    r.csvFiles("COAUTHORED_WITH")
      .foreach((n, b) => assert(NeptuneCsv.validateFile(l, b, run.policy).isRight, n))
    refusedWith(r, RefusalCode.COAUTHOR_EVIDENCE_MISMATCH, "orphan support")
  }

  // ---- 3. idempotent reload; changed inputs are caught ----------------------------------------

  test("3. a second load of the completed export writes nothing and makes no Neptune call") {
    val f = x.seeded()
    completed(f)
    val before = stateOf(f)
    val polls = f.graph.statusCalls
    val again = loaderOf(f, id = "adv-loader-2").load(run.location, x.inputs)
    assertEquals(again.status, RunStatus.ALREADY_LOADED)
    assertEquals(again.refusal, None)
    assertEquals(stateOf(f), before)
    assertEquals(f.graph.statusCalls, polls)
    assertEquals(again.activation.map(_.status), Some(ActivationStatus.ALREADY_ACTIVE))
  }

  test(
    "3. after COMPLETED, a changed load manifest for the same run is refused (RUN_MISMATCH), nothing written"
  ) {
    val f = x.seeded()
    completed(f)
    val col = NeptuneCsv.ResearcherNodes.columnNames.indexOf("identityConfidence")
    val changed = run.mapCsv("Researcher")((n, rows) =>
      if (n.endsWith("00000.csv")) rows.map(c => c.updated(col, "0.5")) else rows
    )
    changed.seed(f)
    val before = stateOf(f)
    val r = loaderOf(f).load(changed.location, x.inputs)
    assertEquals((r.status, refusalCode(r)), (RunStatus.REFUSED, Some("RUN_MISMATCH")))
    assertEquals(stateOf(f), before)
  }

  /** The first data row of the Researcher part 0, as CSV text. */
  private def firstResearcherPart: (String, Array[Byte]) = run.csvFiles("Researcher").head

  test("3. a tampered CSV byte (manifest unchanged) is refused: CONTENT_HASH_MISMATCH") {
    val (n, b) = firstResearcherPart
    val t = text(b)
    // one character of the last data row's runId cell (a hex digit) changed
    val tampered = bytes(t.take(t.length - 2) + (if (t(t.length - 2) == '1') "2" else "1") + "\n")
    assert(cellsOf(b).size > 1 && !tampered.sameElements(b))
    val r = run.replaceData(
      run.csvEntry("Researcher"),
      run.csvFiles("Researcher").map {
        case (`n`, _) => n -> tampered
        case o        => o
      },
      rehash = false
    )
    refusedWith(r, RefusalCode.CONTENT_HASH_MISMATCH, "one byte")
  }

  test("3. a changed content hash in the manifest is refused: CONTENT_HASH_MISMATCH") {
    val e = run.csvEntry("Work")
    val r = run.mapLoad(m =>
      m.copy(entries =
        m.entries.map(x => if (x == e) x.copy(contentHash = Hashing.textHash("x")) else x)
      )
    )
    refusedWith(r, RefusalCode.CONTENT_HASH_MISMATCH, "hash changed")
  }

  test("3. a shifted node :ID (hash recomputed) is refused before any write: DANGLING_ENDPOINT") {
    // researcher C has AUTHORED and COAUTHORED_WITH edges; its node gets another valid ID
    val c = x.fixture.node("C")
    val shifted = "openalex:A5999999999"
    assert(IdFormat.isResearcherId(shifted))
    val r = run.mapCsv("Researcher")((_, rows) =>
      rows.map(cs => if (cs.head == c) cs.updated(0, shifted) else cs)
    )
    assert(r.rows("Researcher").exists(_(":ID") == shifted))
    refusedWith(r, RefusalCode.DANGLING_ENDPOINT, "shifted researcher")
  }

  test(
    "3. a shifted relationship :ID (another valid coedge ID, hash recomputed) is refused: CSV_INVALID"
  ) {
    val rows = run.rows("COAUTHORED_WITH")
    val (a, b) = (rows(0)(":ID"), rows(1)(":ID"))
    val r =
      run.mapCsv("COAUTHORED_WITH")((_, cs) => cs.map(c => if (c.head == a) c.updated(0, b) else c))
    // Deterministic (review round 13 NIT: one code, not two): the per-file core check recomputes
    // coauthorEdgeId from the row's endpoints, window and policy, and runs before the cross-file
    // duplicate check, so the row carrying b's ID with a's endpoints is CSV_INVALID.
    val rep = refusedWith(r, RefusalCode.CSV_INVALID, "shifted relationship")
    assert(rep.refusal.exists(_.contains("COAUTHORED_WITH")), rep.refusal)
  }

  test("3. swapped columns (header and values, hash recomputed) are refused: CSV_INVALID") {
    val l = NeptuneCsv.ResearcherNodes
    val (i, j) = (l.columnNames.indexOf("displayName"), l.columnNames.indexOf("normalizedName"))
    def swap[A](v: Vector[A]) = v.updated(i, v(j)).updated(j, v(i))
    val r = run.mapData(run.csvEntry("Researcher"))(_.map { (n, b) =>
      val cells = cellsOf(b)
      n -> bytes(
        (swap(cells.head).mkString(",") +: cells.tail.map(c =>
          swap(c).map(NeptuneCsv.field).mkString(",")
        )).map(_ + "\n").mkString
      )
    })
    refusedWith(r, RefusalCode.CSV_INVALID, "swapped columns")
  }

  test(
    "3. a part file added: CONTENT_HASH_MISMATCH; with the hash recomputed, a repeated :ID across part files"
  ) {
    val e = run.csvEntry("Venue")
    val (n0, b0) = run.csvFiles("Venue").find((_, b) => cellsOf(b).size > 1).get
    val added =
      run.replaceData(e, run.csvFiles("Venue") :+ ("part-00002.csv" -> b0), rehash = false)
    refusedWith(added, RefusalCode.CONTENT_HASH_MISMATCH, s"extra copy of $n0")
    val rehashed = run.replaceData(e, run.csvFiles("Venue") :+ ("part-00002.csv" -> b0))
    refusedWith(rehashed, RefusalCode.DUPLICATE_ID_ACROSS_FILES, "extra copy, rehashed")
    // a file that is not a Spark part file
    val stray = run.withFile(run.folder(e) + "/notes.txt", bytes("not data"))
    refusedWith(stray, RefusalCode.UNEXPECTED_DATA_FILE, "notes.txt")
  }

  test(
    "3. _SUCCESS, .crc and _temporary leftovers are markers: the load completes and never stages them"
  ) {
    val e = run.csvEntry("Researcher")
    val d = run.folder(e)
    val (n0, b0) = run.csvFiles("Researcher").head
    // Spark's own markers are already there; add a non-empty _SUCCESS, a .crc with garbage and a
    // failed task attempt's leftover part file (with a row that is NOT in the committed output)
    val bogusRow = csvBytes(
      NeptuneCsv.ResearcherNodes,
      Vector(cellsOf(b0)(1).updated(0, "openalex:A5888888888"))
    )
    val r = run
      .withFile(s"$d/_SUCCESS", bytes("{\"committed\":true}"))
      .withFile(s"$d/.$n0.crc", Array[Byte](0, 1, 2, 3))
      .withFile(s"$d/_temporary/0/_temporary/attempt_1/part-00009.csv", bogusRow)
      .withFile(s"$d/.part-00009.csv.crc", Array[Byte](9))
    val f = x.seeded(r)
    val rep = completed(f, r)
    val er = entryOf(rep, LoadTarget.NEPTUNE, "Researcher", OutputFormat.CSV)
    assertEquals(er.dataFiles, 2)
    assert(er.markerFiles >= 4, er)
    assert(!stagedRows(f, run.runId)("Researcher").exists(_(":ID") == "openalex:A5888888888"))
    assertEquals(f.graph.loaded, stagedUris(f, run.runId))
    assert(
      f.graph.loaded.forall(u =>
        !u.contains("_temporary") && !u.contains(".crc") && !u.contains("_SUCCESS")
      )
    )
  }

  // ---- 3. same run ID, other content (repair 05: run-level content binding) ------------------
  //
  // Spark's CSV and JSON-lines output is deterministic per run ID, yet the run ID does not change
  // while the code version stays spark-analytics/1, so a re-run after a code fix can bring other
  // content under the same run ID. Since repair 05 the first pass binds the run (RunLedger step
  // `content`, PINNED) to the content hashes of its CSV and JSON-lines entries, and a later pass
  // with other text content is REFUSED (RUN_CONTENT_CHANGED) before any write to Neptune, DynamoDB,
  // S3 Vectors or S3. Before repair 05 a changed Neptune table reached the graph (D1) and a
  // DynamoDB table with added keys had them written (review round 13 finding 1: the earlier claim
  // that the DynamoDB entry rule alone protected them was wrong; that rule refuses a new hash only
  // when the step is recorded, after the items are written).

  private def contentStep(f: TestKit.Fakes): Option[Item] =
    ledger(f, run.runId, RunLedger.ContentStep)

  private def openEntries(r: LoadReport) =
    r.entries
      .filterNot(e => e.status == EntryStatus.NOT_SELECTED || e.status == EntryStatus.LOADED)
      .map(e => (e.target, e.name, e.status, e.detail))

  /** Every item of every loader table, as text, sorted. */
  private def loaderItems(f: TestKit.Fakes): Vector[String] =
    Tables.loaderTables.flatMap(t => f.tables.items(TestKit.physical(t)).map(_.toString)).sorted

  private def allVectors(f: TestKit.Fakes): Vector[VectorRecord] =
    TestKit.Specs.flatMap(s =>
      f.vectors.vectors(VectorIndexes.physicalName(s.id, TestKit.IndexNames).toOption.get)
    )

  /** What the same-run tests found after pass 2. */
  private final case class SameRun(f: TestKit.Fakes, p1: LoadReport, p2: LoadReport)

  /** Pass 1 of `first` (default: Spark's export with no embedder, so the vectors are DEFERRED and
    * the run is PARTIAL with the graph loaded) on fresh fakes, then `changed` seeded under the SAME
    * run ID and loaded by another loader with the full inputs. Requires the repair-05 behaviour
    * exactly: nothing written by pass 2 (no graph request, the graph's loaded set, the staged
    * files, every DynamoDB item, every vector and every object as pass 1 left them), REFUSED with a
    * refusal starting `RUN_CONTENT_CHANGED at RunLedger <run>/content: ` that names exactly the
    * entries `named` (in the loader's sorted order), the content step unchanged, nothing active,
    * and refused again on a third pass.
    */
  private def refusedAfterPartial(
      changed: RunFixture,
      named: Vector[String],
      first: RunFixture = run,
      firstInputs: LoadInputs = x.noEmbedder
  ): SameRun = {
    val f = x.seeded(first)
    val p1 = loaderOf(f).load(first.location, firstInputs)
    assertEquals(p1.status, RunStatus.PARTIAL, openEntries(p1).toString)
    val bound = contentStep(f)
    assertEquals(bound.flatMap(_.string(Tables.Status)), Some(RunLedger.Pinned))
    val requests = f.graph.requests
    val loaded = f.graph.loaded
    val stagedBefore = staged(f, run.runId).map((k, b) => k -> b.toVector)
    val itemsBefore = loaderItems(f)
    val vectorsBefore = allVectors(f).map(_.toString).sorted
    changed.seed(f)
    val before = stateOf(f)
    val p2 = loaderOf(f, id = "adv-loader-2").load(changed.location, x.inputs)
    val clue = s"pass 2: ${p2.status} ${p2.refusal} ${openEntries(p2)}"
    // what reached the stores first (a mutation that lets pass 2 through fails here)
    assertEquals(f.graph.requests, requests, s"a graph load was submitted; $clue")
    assertEquals(f.graph.loaded, loaded, clue)
    assertEquals(staged(f, run.runId).map((k, b) => k -> b.toVector), stagedBefore, clue)
    assertEquals(loaderItems(f), itemsBefore, s"a DynamoDB item changed; $clue")
    assertEquals(allVectors(f).map(_.toString).sorted, vectorsBefore, s"a vector changed; $clue")
    assertEquals(stateOf(f), before, s"something was written; $clue")
    // then the refusal itself
    assertEquals(p2.status, RunStatus.REFUSED, clue)
    val refusal = p2.refusal.getOrElse("")
    assert(
      refusal.startsWith(
        s"RUN_CONTENT_CHANGED at RunLedger ${run.runId}/${RunLedger.ContentStep}: "
      ),
      refusal
    )
    assert(
      refusal.contains(
        s"differs in ${named.size} CSV or JSON-lines entries (${named.mkString(", ")})"
      ),
      refusal
    )
    assert(refusal.contains("re-run Spark under a new run ID"), refusal)
    assertEquals(p2.entries, Vector.empty, "a refused run reports no entry")
    assertEquals(contentStep(f), bound)
    assertEquals(activeRun(f), None)
    val again = loaderOf(f).load(changed.location, x.inputs)
    assertEquals(refusalCode(again), Some("RUN_CONTENT_CHANGED"))
    assertEquals(stateOf(f), before)
    SameRun(f, p1, p2)
  }

  /** `r` loads on its own (fresh fakes, COMPLETED): the change is a valid Spark run, so a refusal
    * after a PARTIAL pass is the content binding's and not another check's.
    */
  private def loadsAlone(r: RunFixture): TestKit.Fakes = {
    val f = x.seeded(r)
    completed(f, r)
    f
  }

  test("3. after a PARTIAL pass, a changed table for the same run ID never reaches the graph") {
    // D1 (P7-WO-06), fixed by repair 05: the same run ID now carries other Researcher content
    // (identityConfidence 1.0 -> 0.5) with a consistent load manifest.
    val col = NeptuneCsv.ResearcherNodes.columnNames.indexOf("identityConfidence")
    val changed = run.mapCsv("Researcher")((_, rows) => rows.map(c => c.updated(col, "0.5")))
    assertNotEquals(
      changed.csvEntry("Researcher").contentHash,
      run.csvEntry("Researcher").contentHash
    )
    loadsAlone(changed)
    val s = refusedAfterPartial(changed, Vector("NEPTUNE/Researcher/CSV changed"))
    assert(
      stagedRows(s.f, run.runId)("Researcher").forall(_("identityConfidence") != "0.5"),
      "a changed Researcher row was staged"
    )
  }

  test(
    "3. after a PARTIAL pass, a changed DynamoDB table for the same run ID is not overwritten (REFUSED RUN_CONTENT_CHANGED)"
  ) {
    // the first record of each part file as other bytes (same key, same values, one more space):
    // another content hash for the entry and for those items
    val changed = run.mapJsonl("path-evidence")((_, ls) =>
      ls.zipWithIndex.map((l, i) => if (i == 0) "{ " + l.drop(1) else l)
    )
    assertNotEquals(
      changed.jsonlEntry("path-evidence").contentHash,
      run.jsonlEntry("path-evidence").contentHash
    )
    val s = refusedAfterPartial(changed, Vector("DYNAMODB/path-evidence/JSON_LINES changed"))
    assertEquals(
      entryOf(s.p1, LoadTarget.DYNAMODB, "path-evidence", OutputFormat.JSON_LINES).status,
      EntryStatus.LOADED
    )
    val stored = items(s.f, "path-evidence").flatMap(_.string(Tables.Record)).toSet
    assert(stored.nonEmpty)
    assertEquals(stored, run.jsonl("path-evidence").toSet, "the items are pass 1's records")
  }

  test(
    "3. round 13 finding 1: a same-run pass that ADDS keys to a DynamoDB table is refused; no new item written"
  ) {
    val name = "researcher-resolution"
    val (n0, b0) = run.jsonlFiles(name).find((_, b) => linesOf(b).nonEmpty).get
    val added = linesOf(b0).last
    // pass 1: the export with that record missing (consistent manifest); pass 2: Spark's export,
    // which adds that key under the same run ID
    val fewer = run.mapJsonl(name)((n, ls) => if (n == n0) ls.filterNot(_ == added) else ls)
    assertEquals(fewer.jsonl(name).size, run.jsonl(name).size - 1)
    // teeth: on its own the full export stores the added record as an item of this table
    val alone = loadsAlone(run)
    assert(items(alone, name).exists(_.string(Tables.Record).contains(added)))
    val s = refusedAfterPartial(
      run,
      Vector(s"DYNAMODB/$name/JSON_LINES changed"),
      first = fewer
    )
    assertEquals(
      entryOf(s.p1, LoadTarget.DYNAMODB, name, OutputFormat.JSON_LINES).status,
      EntryStatus.LOADED
    )
    assert(!items(s.f, name).exists(_.string(Tables.Record).contains(added)), "added key written")
    assertEquals(items(s.f, name).size, items(alone, name).size - 1)
  }

  test(
    "3. round 13 finding 1: a same-run pass that ADDS vectors after a pass that wrote vectors is refused; no vector written"
  ) {
    val name = "semantic-summaries"
    val (n0, b0) = run.jsonlFiles(name).find((_, b) => linesOf(b).nonEmpty).get
    val added = linesOf(b0).last
    val key = s"${run.runId}/${readJson[SemanticSummary](added).summaryId}"
    val fewer = run.mapJsonl(name)((n, ls) => if (n == n0) ls.filterNot(_ == added) else ls)
    val alone = loadsAlone(run)
    assert(allVectors(alone).exists(_.key == key))
    // pass 1 writes the vectors (embedder given) and is PARTIAL because AFFILIATED_WITH is
    // withheld: no enrichment source, so the enrichment is not curated
    val s = refusedAfterPartial(
      run,
      Vector(s"S3_VECTORS/$name/JSON_LINES changed"),
      first = fewer,
      firstInputs = LoadInputs(Some(TestKit.HashEmbedder), None)
    )
    assertEquals(
      entryOf(s.p1, LoadTarget.S3_VECTORS, name, OutputFormat.JSON_LINES).status,
      EntryStatus.LOADED
    )
    assertEquals(
      entryOf(s.p1, LoadTarget.NEPTUNE, "AFFILIATED_WITH", OutputFormat.CSV).status,
      EntryStatus.WITHHELD
    )
    assert(allVectors(s.f).nonEmpty)
    assert(!allVectors(s.f).exists(_.key == key), "added vector written")
    assertEquals(allVectors(s.f).size, allVectors(alone).size - 1)
  }

  test(
    "3. round 13 finding 2: COAUTHORED_WITH changed together with its edge-support evidence is refused; graph and evidence unchanged"
  ) {
    // A Spark fix that drops one supporting work of the B-C edge: the edge row (count 2 -> 1,
    // years and representative works) and its edge-support records change together, so the run is
    // self-consistent and passes every evidence check. The Neptune phase runs before DynamoDB, so
    // without the binding the graph would get the new edge while the evidence stayed old.
    val id = multiWorkEdge(":ID")
    val support = run.jsonl("edge-support").map(readJson[EdgeSupportRecord]).filter(_.edgeId == id)
    assertEquals(support.map(_.year).distinct.size, 2)
    val keep = support.minBy(_.year)
    val drop = support.maxBy(_.year)
    val l = NeptuneCsv.CoauthoredWithEdges
    def col(n: String) = l.columnNames.indexOf(n)
    val changed = run
      .mapCsv("COAUTHORED_WITH")((_, rows) =>
        rows.map(c =>
          if (c.head != id) c
          else
            c.updated(col("jointPublicationCount"), "1")
              .updated(col("firstCollaborationYear"), keep.year.toString)
              .updated(col("lastCollaborationYear"), keep.year.toString)
              .updated(col("representativeWorkIds"), keep.workId)
        )
      )
      .mapJsonl("edge-support")((_, ls) =>
        ls.filterNot { line =>
          val s = readJson[EdgeSupportRecord](line)
          s.edgeId == id && s.workId == drop.workId
        }
      )
    def countOf(rows: Vector[Map[String, String]]) =
      rows.find(_(":ID") == id).map(_("jointPublicationCount"))
    assertEquals(countOf(changed.rows("COAUTHORED_WITH")), Some("1"))
    // teeth: self-consistent; on its own it loads, the graph would hold count 1 with 1 support item
    val alone = loadsAlone(changed)
    assertEquals(countOf(stagedRows(alone, run.runId)("COAUTHORED_WITH")), Some("1"))
    assertEquals(items(alone, "edge-support").count(_.string("edgeId").contains(id)), 1)
    val s = refusedAfterPartial(
      changed,
      Vector("DYNAMODB/edge-support/JSON_LINES changed", "NEPTUNE/COAUTHORED_WITH/CSV changed")
    )
    // the graph keeps pass 1's edge, and its evidence still matches it
    assertEquals(countOf(stagedRows(s.f, run.runId)("COAUTHORED_WITH")), Some("2"))
    assertEquals(
      items(s.f, "edge-support")
        .filter(_.string("edgeId").contains(id))
        .flatMap(_.string(Tables.Record))
        .map(readJson[EdgeSupportRecord])
        .map(_.workId)
        .toSet,
      support.map(_.workId).toSet
    )
  }

  // ---- 3. legitimate resumes of the same run ID must complete (round 13 finding 3) -------------

  test(
    "3. round 13 finding 3a: AFFILIATED_WITH withheld in pass 1 (enrichment not curated) loads in pass 2: COMPLETED"
  ) {
    val f = x.seeded()
    val p1 = loaderOf(f).load(run.location, LoadInputs(Some(TestKit.HashEmbedder), None))
    assertEquals(p1.status, RunStatus.PARTIAL, openEntries(p1).toString)
    val aff = entryOf(p1, LoadTarget.NEPTUNE, "AFFILIATED_WITH", OutputFormat.CSV)
    assertEquals(aff.status, EntryStatus.WITHHELD)
    assert(aff.detail.startsWith("ENRICHMENT_NOT_CURATED"), aff.detail)
    assertEquals(
      entryOf(p1, LoadTarget.DYNAMODB, "affiliation-edges", OutputFormat.JSON_LINES).status,
      EntryStatus.WITHHELD
    )
    assert(!staged(f, run.runId).exists(_._1._3 == "AFFILIATED_WITH"))
    assertEquals(items(f, "affiliation-edges"), Vector.empty)
    assertEquals(activeRun(f), None)
    val bound = contentStep(f)
    val requests = f.graph.requests.size
    // pass 2: the same export, now with the enrichment source
    val p2 = loaderOf(f, id = "adv-loader-2").load(run.location, x.inputs)
    assertEquals(p2.status, RunStatus.COMPLETED, s"${p2.refusal} ${openEntries(p2)}")
    assertEquals(p2.refusal, None)
    assertEquals(
      entryOf(p2, LoadTarget.NEPTUNE, "AFFILIATED_WITH", OutputFormat.CSV).status,
      EntryStatus.LOADED
    )
    assertEquals(
      entryOf(p2, LoadTarget.DYNAMODB, "affiliation-edges", OutputFormat.JSON_LINES).status,
      EntryStatus.LOADED
    )
    val sparkAffiliations = x.records[AffiliationEdge]("affiliation-edges").map(_.edgeId).sorted
    assertEquals(
      stagedRows(f, run.runId)("AFFILIATED_WITH").map(_(":ID")).sorted,
      sparkAffiliations
    )
    assertEquals(
      items(f, "affiliation-edges").flatMap(_.string("edgeId")).sorted,
      sparkAffiliations
    )
    // only the relationships set that now holds AFFILIATED_WITH is submitted; nodes stay loaded
    val added = f.graph.requests.drop(requests)
    assertEquals(added.size, 1, added.toString)
    assert(added.forall(_.source.contains("/relationships/")), added.toString)
    assertEquals(f.graph.loaded, stagedUris(f, run.runId))
    assertEquals(contentStep(f), bound)
    assertEquals(activeRun(f), Some(run.runId))
  }

  /** The export as a resumed Spark attempt of the same run leaves it: identical CSV and JSON-lines
    * files; every Parquet part file with other bytes (Parquet is not byte-stable) and its content
    * hash recomputed in both manifests (an empty Parquet table has no part file and keeps its
    * hash); every load-manifest entry path under another absolute prefix (an EMR output folder
    * instead of the local one).
    */
  private lazy val resumed: RunFixture = {
    def moved(p: String) = "s3://emr-resumed-attempt/spark/" + p.substring(p.indexOf(run.runId))
    val parquet =
      run.load.entries.filter(e => e.format == OutputFormat.PARQUET && run.dataFiles(e).nonEmpty)
    assert(parquet.size >= 10, parquet.map(_.name).toString)
    val rebytes = parquet.foldLeft(run)((r, e) =>
      r.replaceData(e, r.dataFiles(e).map((n, b) => n -> (b :+ 0.toByte)), rehash = false)
    )
    val hashes = parquet.map { e =>
      (e.name, e.window) -> ContentHash
        .ofFiles(rebytes.dataFiles(e).map((n, b) => (n, RunFiles.sha256(b))))
        .fold(v => sys.error(v.message), identity)
    }.toMap
    rebytes
      .mapLoad(m =>
        m.copy(entries = m.entries.map { e =>
          val h =
            if (e.format == OutputFormat.PARQUET)
              hashes.getOrElse((e.name, e.window), e.contentHash)
            else e.contentHash
          e.copy(paths = e.paths.map(moved), contentHash = h)
        })
      )
      .mapRun(m =>
        m.copy(outputs =
          m.outputs.map(o =>
            if (o.format == OutputFormat.PARQUET)
              o.copy(contentHash = hashes.getOrElse((o.name, o.window), o.contentHash))
            else o
          )
        )
      )
  }

  test(
    "3. round 13 finding 3b: a resume where only Parquet bytes, Parquet hashes and absolute paths differ: COMPLETED, nothing reloaded"
  ) {
    val r = resumed
    val (before, after) = (run.load.entries, r.load.entries)
    assertEquals(before.size, after.size)
    before.zip(after).foreach { (b, a) =>
      assertNotEquals(a.paths, b.paths)
      if (b.format == OutputFormat.PARQUET && run.dataFiles(b).nonEmpty)
        assertNotEquals(a.contentHash, b.contentHash)
      else assertEquals(a.contentHash, b.contentHash)
    }
    val f = x.seeded()
    val p1 = loaderOf(f).load(run.location, x.noEmbedder)
    assertEquals(p1.status, RunStatus.PARTIAL)
    val bound = contentStep(f)
    val requests = f.graph.requests
    val loaded = f.graph.loaded
    val dynamo = loaderItems(f)
    r.seed(f)
    val p2 = loaderOf(f, id = "adv-loader-2").load(r.location, x.inputs)
    assertNotEquals(p2.loadManifestSha256, p1.loadManifestSha256, "another load manifest")
    assertEquals(p2.status, RunStatus.COMPLETED, s"${p2.refusal} ${openEntries(p2)}")
    assertEquals(p2.refusal, None)
    def statuses(t: String, fmt: String) =
      p2.entries.filter(e => e.target == t && e.format == fmt).map(_.status).distinct
    assertEquals(statuses("NEPTUNE", "CSV"), Vector(EntryStatus.ALREADY_LOADED))
    assertEquals(statuses("DYNAMODB", "JSON_LINES"), Vector(EntryStatus.ALREADY_LOADED))
    assertEquals(statuses("S3_VECTORS", "JSON_LINES"), Vector(EntryStatus.LOADED))
    assert(p2.entries.filter(_.format == "PARQUET").forall(_.status == EntryStatus.NOT_SELECTED))
    assertEquals(f.graph.requests, requests, "a graph load was resubmitted")
    assertEquals(f.graph.loaded, loaded)
    assertEquals(loaderItems(f), dynamo)
    assertEquals(contentStep(f), bound)
    assertEquals(
      ledger(f, run.runId, RunLedger.RunStep).flatMap(_.string(Tables.ContentHash)),
      Some(p2.loadManifestSha256)
    )
    assertEquals(activeRun(f), Some(run.runId))
  }

  // ---- 3. quoted CSV values against Spark's Parquet (round 13 finding 5) ---------------------

  /** An RFC 4180 reader written here, independent of core's `NeptuneCsv.parse`: fields split on ','
    * outside double quotes, `""` inside quotes is one '"', a record ends at '\n' outside quotes.
    */
  private def rfc4180(s: String): Vector[Vector[String]] = {
    val out = Vector.newBuilder[Vector[String]]
    var row = Vector.newBuilder[String]
    val cell = new StringBuilder
    var quoted = false
    var i = 0
    while (i < s.length) {
      val c = s(i)
      if (quoted) {
        if (c == '"' && i + 1 < s.length && s(i + 1) == '"') { cell += '"'; i += 1 }
        else if (c == '"') quoted = false
        else cell += c
      } else
        c match {
          case '"'  => quoted = true
          case ','  => row += cell.result(); cell.clear()
          case '\n' =>
            row += cell.result(); cell.clear(); out += row.result(); row = Vector.newBuilder
          case other => cell += other
        }
      i += 1
    }
    assert(!quoted && cell.isEmpty, "the text does not end with a complete record")
    out.result()
  }

  test(
    "3. round 13 finding 5: quoted CSV values (comma, double quote, edge spaces) read back equal Spark's Parquet values"
  ) {
    val f = x.seeded()
    completed(f)
    // (layout, column) -> (Parquet ID -> value) as Spark wrote the records
    val parquet: Map[(String, String), Map[String, String]] = Map(
      ("Topic", "label") -> x.records[Topic]("topics").map(t => t.topicId -> t.label).toMap,
      ("Topic", "normalizedLabel") ->
        x.records[Topic]("topics").map(t => t.topicId -> t.normalizedLabel).toMap,
      ("Institution", "name") ->
        x.records[Institution]("institutions").map(i => i.institutionId -> i.name).toMap,
      ("Institution", "normalizedName") ->
        x.records[Institution]("institutions").map(i => i.institutionId -> i.normalizedName).toMap,
      ("Venue", "name") -> x.records[Venue]("venues").map(v => v.venueId -> v.name).toMap,
      ("Researcher", "displayName") ->
        x.records[CanonicalResearcher]("researchers")
          .map(r => r.researcherId -> r.displayName)
          .toMap,
      ("Work", "title") -> x.records[WorkRecord]("works").map(w => w.workId -> w.title).toMap
    )
    // the staged bytes, read by the independent reader; core's reader agrees on every file
    val files = staged(f, run.runId)
    files.foreach { (k, b) => assertEquals(rfc4180(text(b)), cellsOf(b), k.toString) }
    val byLayout = files.groupBy(_._1._3).map { (layout, fs) =>
      val records = fs.flatMap((_, b) => rfc4180(text(b)))
      val header = NeptuneCsv.layoutFor(layout).get.columnNames
      layout -> records.filterNot(_ == records.head).map(r => header.zip(r).toMap)
    }
    parquet.foreach { case ((layout, column), expected) =>
      val got = byLayout(layout).map(r => r(":ID") -> r(column)).toMap
      assertEquals(got, expected, s"$layout.$column")
    }
    val values = parquet.values.flatMap(_.values).toSet
    assert(values.exists(_.contains(",")), "a value with a comma is compared")
    assert(values.exists(_.contains("\"")), "a value with a double quote is compared")
    assert(values.exists(v => v != v.trim), s"a value with edge spaces is compared: $values")
    // the bytes carry the quoting (so the comparison above is not over unquoted text)
    val raw = files.map((_, b) => text(b)).mkString
    assert(raw.contains("\"Topic, with a comma\""), "comma value not quoted")
    assert(raw.contains("\"Inst \"\"One\"\"\""), "double quote not doubled inside quotes")
    // teeth: splitting on every ',' (no quoting) misreads the Topic rows
    val topicLines = files.filter(_._1._3 == "Topic").flatMap((_, b) => linesOf(b).drop(1))
    val width = NeptuneCsv.TopicNodes.columnNames.size
    assert(topicLines.exists(_.split(",", -1).length != width), topicLines.toString)
  }
}
