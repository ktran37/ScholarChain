package org.scholarchain.storage.load

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.*

import TestKit.*

/** Loads the real Spark sample run (P7-WO-02b, run-9e35908d..., vendored under
  * `src/test/resources/fixtures/p7-wo-02b/`, provenance in SOURCE.txt) through the in-memory fakes.
  */
class RealSampleSpec extends FunSuite {

  private val manifest = loadManifest()

  test("real sample: every loader-ready entry is selected by target and format, and validates") {
    val f = seeded()
    val r = loader(f).load(location, fullInputs)
    assertEquals(r.refusal, None, r.toString)
    // 79 entries: 10 NEPTUNE CSV, 11 DYNAMODB JSON_LINES, 1 S3_VECTORS JSON_LINES are loader-ready.
    assertEquals(r.entries.size, 79)
    val selected = r.entries.filterNot(_.status == EntryStatus.NOT_SELECTED)
    assertEquals(selected.size, 22)
    assert(selected.forall(e => e.format == "CSV" || e.format == "JSON_LINES"), selected)
    assert(r.entries.filter(_.format == "PARQUET").forall(_.status == EntryStatus.NOT_SELECTED))
    // Only part files are read: every selected entry has 1 data file and 3 markers left out
    // (_SUCCESS, ._SUCCESS.crc, .part-00000.<ext>.crc).
    selected.foreach { e =>
      assertEquals(e.dataFiles, 1, e.name)
      assertEquals(e.markerFiles, 3, e.name)
    }
  }

  test(
    "real sample: every entry loads, AFFILIATED_WITH (50 rows) included, and the run completes"
  ) {
    val f = seeded()
    val r = loader(f).load(location, fullInputs)
    assertEquals(
      r.status,
      RunStatus.COMPLETED,
      r.entries.filter(_.status != EntryStatus.NOT_SELECTED).toString
    )
    assertEquals(r.refusal, None)
    val aff = entry(r, LoadTarget.NEPTUNE, "AFFILIATED_WITH", OutputFormat.CSV)
    assertEquals(aff.status, EntryStatus.LOADED, aff.detail)
    assertEquals(aff.records, 50L)
    val edges = entry(r, LoadTarget.DYNAMODB, "affiliation-edges", OutputFormat.JSON_LINES)
    assertEquals((edges.status, edges.written), (EntryStatus.LOADED, 50L))
    manifest.entries
      .filter(_.format == OutputFormat.CSV)
      .foreach(e =>
        assertEquals(entry(r, e.target, e.name, e.format).status, EntryStatus.LOADED, e.name)
      )
    val dynamo = manifest.entries.filter(e =>
      e.target == LoadTarget.DYNAMODB && e.format == OutputFormat.JSON_LINES
    )
    assertEquals(dynamo.size, 11)
    dynamo.foreach { e =>
      val er = entry(r, e.target, e.name, e.format)
      assertEquals(er.status, EntryStatus.LOADED, e.name)
      assertEquals(er.written, e.recordCount, e.name)
      assertEquals(er.rejected, 0L, e.name)
      val t = Tables.loaderTable(e.name).get
      assertEquals(f.tables.items(physical(t)).size.toLong, e.recordCount, e.name)
    }
    val v = entry(r, LoadTarget.S3_VECTORS, "semantic-summaries", OutputFormat.JSON_LINES)
    assertEquals((v.status, v.written, v.rejected), (EntryStatus.LOADED, 368L, 0L))
    assertEquals(r.rejectionObjects, Vector.empty)
    // Every staged file is in the graph (the fake's Neptune COMPLETED both loads).
    val staged = f.objects.keys("test-graph", s"graph/neptune-load/$RunId/")
    assertEquals(staged.size, 10) // 5 node + 5 relationship layouts
    assertEquals(f.graph.loaded, staged.map(k => s"s3://test-graph/$k").toSet)
    // The ledger: both Neptune steps LOADED, the run COMPLETED with the lease released.
    Vector("nodes", "relationships").foreach(k =>
      assertEquals(
        ledgerItem(f, RunLedger.neptuneStep(k)).flatMap(_.string(Tables.Status)),
        Some(RunLedger.Loaded),
        k
      )
    )
    val run = ledgerItem(f, RunLedger.RunStep).get
    assertEquals(run.string(Tables.Status), Some(RunLedger.Completed))
    assertEquals(run.string(RunLedger.LeaseOwner), None)
  }

  test(
    "finding 7: a registry write that fails leaves the run PARTIAL, never COMPLETED; it resumes"
  ) {
    val f = seeded()
    val registry = physical(Tables.ArtifactRegistry)
    // Only the spark-run-load record write fails (after its retries); the graph-writer item, in
    // the same table, still works.
    val flaky = new FlakyTables(f.tables)
    var down = true
    flaky.failBefore = (op, t, i) =>
      down && op == "put" && t == registry &&
        i.exists(_.string("artifactType").contains(Tables.SparkRunLoadType))
    val l = new RunLoader(f.ports.copy(tables = flaky), settings(), new RecordingSleeper)
    val r = l.load(location, fullInputs)
    assertEquals(r.status, RunStatus.PARTIAL)
    assert(r.refusal.exists(_.startsWith("report not stored")), r.refusal)
    assertEquals(
      ledgerItem(f, RunLedger.RunStep).flatMap(_.string(Tables.Status)),
      Some(RunLedger.Partial)
    )
    assertEquals((loadRecords(f), activeItem(f)), (Vector.empty, None))
    // The registry is reachable again: the next load registers and completes.
    down = false
    val again = l.load(location, fullInputs)
    assertEquals(again.status, RunStatus.COMPLETED)
    assertEquals(loadRecords(f).flatMap(_.string("artifactId")), Vector(RunId))
  }

  test(
    "finding 7 and round 11 N6: a COMPLETED run whose registration check fails is UNREGISTERED"
  ) {
    val f = seeded()
    assertEquals(loader(f).load(location, fullInputs).status, RunStatus.COMPLETED)
    // The same ledger and objects, but no registry record and no pointer (as a load recorded
    // before repair 03 could have left it).
    val g = new org.scholarchain.storage.fake.InMemoryKeyValueStore(schemas)
    f.tables.items(physical(Tables.RunLedger)).foreach(i => g.seed(physical(Tables.RunLedger), i))
    val r = loader(f.copy(tables = g)).load(location, fullInputs)
    // Not ALREADY_LOADED: a caller cannot mistake it for a registered run, and it is never
    // activated.
    assertEquals(r.status, RunStatus.UNREGISTERED)
    assert(r.refusal.exists(_.contains("registration check failed")), r.refusal)
    assertEquals(r.activation, None)
    assertEquals(g.items(physical(Tables.ArtifactRegistry)), Vector.empty)
    assertEquals(g.mutations, 0)
  }

  test("real sample: the report and its registry record are stored, then the run is COMPLETED") {
    val f = seeded()
    val r = loader(f).load(location, fullInputs)
    assertEquals(r.status, RunStatus.COMPLETED)
    val registry = loadRecords(f)
    assertEquals(registry.flatMap(_.string("artifactId")), Vector(RunId))
    val rec = registry.head
    assertEquals(rec.string(Tables.SourceVersionAttr), Some(Snapshot))
    val ref = rec.string("reportRef").get
    assert(ref.startsWith(s"s3://test-curated/reports/load-reports/$RunId/load-report."), ref)
    val stored = Contracts.parse[LoadReport](
      text(f.objects.bytesOf("test-curated", ref.stripPrefix("s3://test-curated/")).get)
    )(using LoadReport.rw)
    // The stored report is written before activation, so it carries no activation outcome.
    val storedForm = r.copy(activation = None)
    assertEquals(stored, Right(storedForm))
    assertEquals(
      rec.string("reportSha256"),
      Some(RunFiles.sha256(bytes(ScholarPickler.write(storedForm))))
    )
    // The report's attempt is the version the run step was completed with.
    assertEquals(ledgerItem(f, RunLedger.RunStep).flatMap(_.long(Tables.Version)), Some(r.attempt))
  }

  test(
    "real sample: Neptune requests are NEW loads of set folders that hold only the validated part files"
  ) {
    val f = seeded()
    val r = loader(f).load(location, fullInputs)
    assertEquals(f.graph.requests.size, 2)
    assertEquals(r.neptuneLoadIds, Vector("load-0001", "load-0002"))
    val Vector(nodes, rels) = f.graph.requests
    assert(nodes.source.matches(s"s3://test-graph/graph/neptune-load/$RunId/nodes/[0-9a-f]{16}/"))
    assert(
      rels.source.matches(s"s3://test-graph/graph/neptune-load/$RunId/relationships/[0-9a-f]{16}/")
    )
    // The nodes load COMPLETED before the relationships load was submitted: no dependency needed.
    assertEquals(rels.dependencies, Vector.empty)
    assertEquals(nodes.dependencies, Vector.empty)
    Vector(nodes, rels).foreach { q =>
      assertEquals(q.format, "opencypher")
      assertEquals(q.mode, LoadMode.NEW)
      assertEquals(q.failOnError, true)
      assertEquals(q.parallelism, LoadParallelism.MEDIUM)
      assertEquals(q.userProvidedEdgeIds, true)
      assertEquals(q.updateSingleCardinalityProperties, true)
      assertEquals(q.queueRequest, true)
      assertEquals(q.iamRoleArn, RoleArn)
      assert(!q.source.contains("graph/spark/"), "never the bare Spark directory")
    }
    assertEquals(f.graph.filesOf("load-0002").size, 5)
    assert(f.graph.filesOf("load-0002").exists(_.contains("/AFFILIATED_WITH/part-00000.csv")))
    // Staged bytes are the Spark bytes.
    val researcher = f.objects
      .keys("test-graph", s"graph/neptune-load/$RunId/nodes/")
      .find(_.endsWith("/Researcher/part-00000.csv"))
      .get
    assertEquals(text(f.objects.bytesOf("test-graph", researcher).get), neptune("Researcher"))
  }

  test(
    "real sample: Neptune IDs equal the DynamoDB keys Spark wrote (HAS_TOPIC, AFFILIATED_WITH)"
  ) {
    val f = seeded()
    loader(f).load(location, fullInputs)
    Vector("HAS_TOPIC" -> ("work-topic-links", 120), "AFFILIATED_WITH" -> ("affiliation-edges", 50))
      .foreach { case (layout, (table, n)) =>
        val (_, rows) = csvLines(neptune(layout))
        val csvIds = rows.map(_.takeWhile(_ != ',')).toSet
        val keys = f.tables
          .items(physical(Tables.loaderTable(table).get))
          .flatMap(_.string("edgeId"))
          .toSet
        assertEquals(csvIds.size, n, layout)
        assertEquals(keys, csvIds, layout)
      }
  }

  test("real sample: every COAUTHORED_WITH edge traces to its edge-support works in DynamoDB") {
    val f = seeded()
    loader(f).load(location, fullInputs)
    val support = physical(Tables.loaderTable("edge-support").get)
    val (header, rows) = csvLines(neptune("COAUTHORED_WITH"))
    val cols = header.split(",").toVector
    assertEquals(rows.size, 360)
    rows.foreach { row =>
      val cells = NeptuneCsv.parse(row).toOption.get.head
      val id = cells(0)
      val count = cells(cols.indexOf("jointPublicationCount:Long")).toLong
      val page = f.tables
        .query(support, "edgeId" -> AttributeValue.S(id), Some(RunId + "#"), 1000, None)
        .toOption
        .get
      assertEquals(page.items.size.toLong, count, id)
      assertEquals(
        cells(cols.indexOf("representativeWorkIdsRef:String")),
        EdgeSupportRecord.pointer(id)
      )
    }
  }

  test("real sample: vectors keep references only; the summary text is in semantic-context/") {
    val f = seeded()
    loader(f).load(location, fullInputs)
    val counts = Specs
      .map(s =>
        s.id -> f.vectors.vectors(VectorIndexes.physicalName(s.id, IndexNames).toOption.get).size
      )
      .toMap
    assertEquals(
      counts,
      Map(
        VectorIndexes.ResearcherProfile -> 207,
        VectorIndexes.CollaborationCommunity -> 66,
        VectorIndexes.PaperAbstract -> 86,
        VectorIndexes.CollaborationPath -> 9,
        VectorIndexes.TopicInstitutionSummary -> 0
      )
    )
    val texts = f.objects.keys("test-rag", "semantic-context/")
    assertEquals(texts.size, 368)
    val all = Specs.flatMap(s =>
      f.vectors.vectors(VectorIndexes.physicalName(s.id, IndexNames).toOption.get)
    )
    all.foreach { v =>
      v.metadata.values.foreach {
        case MetadataValue.Str(s) => assert(s.length <= VectorIndexes.MaxMetadataString, s)
        case _                    => ()
      }
      assertEquals(v.metadata("embeddingModel"), MetadataValue.Str(EmbeddingModel))
      val MetadataValue.Str(ref) = v.metadata("textRef"): @unchecked
      val key = ref.stripPrefix("s3://test-rag/")
      val stored = text(f.objects.bytesOf("test-rag", key).get)
      val s = Contracts.read[SemanticSummary](stored).toOption.get
      assertEquals(v.metadata("textHash"), MetadataValue.Str(Hashing.textHash(s.renderedText)))
      assert(!v.metadata.values.toVector.contains(MetadataValue.Str(s.renderedText)))
    }
  }

  test("idempotent reload: a second load of the completed sample writes nothing") {
    val f = seeded()
    val first = loader(f).load(location, fullInputs)
    assertEquals(first.status, RunStatus.COMPLETED)
    val before = f.mutations
    val polls = f.graph.statusCalls
    val second = loader(f).load(location, fullInputs)
    assertEquals(f.mutations, before, "the second load wrote something")
    assertEquals(second.status, RunStatus.ALREADY_LOADED)
    assertEquals(second.refusal, None, "the report and registry record were found")
    assertEquals(f.graph.requests.size, 2)
    assertEquals(f.graph.statusCalls, polls)
  }

  test("curated prefix keeps the Hadoop enrichment export; its content hash equals the run input") {
    val f = seeded()
    val run = Contracts.read[SparkRunManifest](text(realFiles("_run-manifest.json"))).toOption.get
    val input = run.inputs.find(_.name == CuratedEnrichment.InputName).get
    val kept = CuratedEnrichment.keep(
      f.objects,
      Some(enrichmentSource),
      Snapshot,
      input,
      settings(),
      new RecordingSleeper
    )
    val c = kept.fold(r => fail(r.toString), identity)
    assertEquals(
      c.contentHash,
      "sha256:38221ffe0b72f9e1227559a787b230791c8e505bb4a15f388aa2473c6ea89ffa"
    )
    assertEquals(c.files, 2)
    assertEquals(c.written, 2L)
    assertEquals(
      c.folder.uri,
      s"s3://test-curated/curated/hadoop/$Snapshot/$HadoopRunId/enrichment/"
    )
    // Only data files were copied, never the .crc markers.
    assertEquals(f.objects.keys("test-curated", "curated/").size, 2)
    // Again: nothing new.
    val again = CuratedEnrichment.keep(
      f.objects,
      Some(enrichmentSource),
      Snapshot,
      input,
      settings(),
      new RecordingSleeper
    )
    assertEquals(again.map(_.written), Right(0L))
    // Every AFFILIATED_WITH AUTHOR_ENRICHMENT pointer resolves to that folder.
    val (header, rows) = csvLines(neptune("AFFILIATED_WITH"))
    val col = header.split(",").indexOf("sourceEvidence:String")
    rows.foreach { row =>
      val cells = NeptuneCsv.parse(row).toOption.get.head
      val ref = CuratedEnrichment.resolve(cells(col), Snapshot, input, settings())
      assertEquals(ref.map(_.folder), Right(c.folder), cells(col))
    }
  }

  test("round 11: an enrichment export file above maxFileBytes is refused before it is read") {
    val f = fakes()
    seed(f, withEnrichmentSource = true)
    val run = Contracts.read[SparkRunManifest](text(realFiles("_run-manifest.json"))).toOption.get
    val input = run.inputs.find(_.name == CuratedEnrichment.InputName).get
    val sizes = enrichmentFiles.toVector.sortBy(_._1).map(_._2.length)
    assertEquals(sizes, Vector(2717, 4748))
    val small = settings().copy(maxFileBytes = 3000)
    val kept =
      CuratedEnrichment.keep(
        f.objects,
        Some(enrichmentSource),
        Snapshot,
        input,
        small,
        new RecordingSleeper
      )
    assertEquals(kept.left.map(_.code), Left(RefusalCode.FILE_TOO_LARGE))
    assert(kept.left.exists(_.detail.contains("4748 bytes")), kept)
    // Only the first (small) file was read; nothing was copied.
    assertEquals(f.objects.calls.getOrElse("get", 0), 1)
    assertEquals(f.objects.keys("test-curated", "curated/"), Vector.empty)
    assertEquals(f.objects.mutations, 0)
  }

  test("a wrong enrichment source is refused before any byte reaches the curated prefix") {
    val f = fakes()
    seed(f)
    val run = Contracts.read[SparkRunManifest](text(realFiles("_run-manifest.json"))).toOption.get
    val input = run.inputs.find(_.name == CuratedEnrichment.InputName).get
    // The source holds one of the two parts and one foreign file.
    val (n0, b0) = enrichmentFiles.toVector.sortBy(_._1).head
    f.objects.seed(enrichmentSource.bucket, enrichmentSource.key + n0, b0)
    f.objects.seed(enrichmentSource.bucket, enrichmentSource.key + "part-r-99999", bytes("other"))
    val kept = CuratedEnrichment.keep(
      f.objects,
      Some(enrichmentSource),
      Snapshot,
      input,
      settings(),
      new RecordingSleeper
    )
    assertEquals(kept.left.map(_.code), Left(RefusalCode.ENRICHMENT_NOT_CURATED))
    assert(kept.left.exists(_.detail.contains("source export hashes to")), kept)
    assertEquals(f.objects.keys("test-curated", "curated/"), Vector.empty)
    assertEquals(f.objects.mutations, 0)
  }

  test(
    "round 10: a run whose manifest lacks Spark's Work-position check withholds AFFILIATED_WITH only"
  ) {
    val older = withoutWorkPositionCheck()
    val r0 = Contracts.read[SparkRunManifest](text(older("_run-manifest.json"))).toOption.get
    // Exactly the text the earlier (repair-02) run manifest recorded.
    assert(
      r0.invariantsChecked.exists(
        _.invariant == "AFFILIATED_WITH MENTION_MAPPING: joinMentionId has an AUTHORED row from " +
          "the researcher, job 1 mapped it LINKED through joinLinkId, and joinDecisionIds are " +
          "that link's ACCEPTED decisions"
      )
    )
    assertEquals(r0.invariantFailures, Vector.empty)
    val f = seeded(older)
    val r = loader(f).load(location, fullInputs)
    assertEquals(r.status, RunStatus.PARTIAL)
    val aff = entry(r, LoadTarget.NEPTUNE, "AFFILIATED_WITH", OutputFormat.CSV)
    assertEquals(aff.status, EntryStatus.WITHHELD)
    assert(aff.detail.startsWith("WORK_POSITION_CHECK_MISSING"), aff.detail)
    assertEquals(
      entry(r, LoadTarget.DYNAMODB, "affiliation-edges", OutputFormat.JSON_LINES).status,
      EntryStatus.WITHHELD
    )
    assertEquals(
      f.tables.items(physical(Tables.loaderTable("affiliation-edges").get)),
      Vector.empty
    )
    assert(
      !f.objects.keys("test-graph", "graph/neptune-load/").exists(_.contains("AFFILIATED_WITH"))
    )
    assertEquals(
      entry(r, LoadTarget.NEPTUNE, "AUTHORED", OutputFormat.CSV).status,
      EntryStatus.LOADED
    )
    // With the check recorded (the real P7-WO-02b manifest), the same load completes.
    val g = seeded()
    assertEquals(loader(g).load(location, fullInputs).status, RunStatus.COMPLETED)
  }

  test("the Work-position phrase is the one Spark records (mirrored constant)") {
    val run = Contracts.read[SparkRunManifest](text(realFiles("_run-manifest.json"))).toOption.get
    val hits = run.invariantsChecked.filter(
      _.invariant.contains(NeptuneLoad.SparkWorkPositionInvariantPhrase)
    )
    assertEquals(hits.map(_.job), Vector(NeptuneLoad.SparkWorkPositionInvariantJob))
    assertEquals(hits.map(_.violations), Vector(0L))
  }

  test("AFFILIATED_WITH is withheld when the enrichment export is not in the curated prefix") {
    // No source given and no curated copy: withheld, nothing of it written.
    val f = fakes()
    seed(f)
    val r = loader(f).load(location, LoadInputs(embedder = Some(HashEmbedder)))
    val aff = entry(r, LoadTarget.NEPTUNE, "AFFILIATED_WITH", OutputFormat.CSV)
    assertEquals(aff.status, EntryStatus.WITHHELD)
    assert(aff.detail.startsWith("ENRICHMENT_NOT_CURATED"), aff.detail)
    assertEquals(r.status, RunStatus.PARTIAL)
    assertEquals(
      f.tables.items(physical(Tables.loaderTable("affiliation-edges").get)),
      Vector.empty
    )
    // A curated copy that is already there (and verifies) is enough.
    val g = fakes()
    seed(g)
    val folder = s"curated/hadoop/$Snapshot/$HadoopRunId/enrichment/"
    enrichmentFiles.foreach((n, b) => g.objects.seed("test-curated", folder + n, b))
    val ok = loader(g).load(location, LoadInputs(embedder = Some(HashEmbedder)))
    assertEquals(ok.status, RunStatus.COMPLETED)
    // A curated copy with a missing part does not verify.
    val h = fakes()
    seed(h)
    enrichmentFiles.take(1).foreach((n, b) => h.objects.seed("test-curated", folder + n, b))
    val bad = loader(h).load(location, LoadInputs(embedder = Some(HashEmbedder)))
    assert(
      entry(bad, LoadTarget.NEPTUNE, "AFFILIATED_WITH", OutputFormat.CSV).detail
        .contains("hashes to"),
      bad.entries.toString
    )
  }

  test(
    "the AUTHORED re-check still runs: a MENTION_MAPPING row's mention must be its researcher's"
  ) {
    val m = loadManifest()
    val f = seeded()
    def table(name: String) = {
      val e = m.entries.find(x => x.name == name && x.format == OutputFormat.CSV).get
      val files = RunFiles
        .tableFiles(f.objects, location.root, RunId, e, name, settings(), new RecordingSleeper)
        .toOption
        .get
      NeptuneLoad
        .validateTable(e, files, m.graphPolicyVersion, name)
        .fold(r => fail(r.toString), identity)
    }
    val aff = table("AFFILIATED_WITH")
    val authored = table("AUTHORED")
    assertEquals(NeptuneLoad.affiliationCheck(aff, Some(authored)), Right(AffiliationCheck(27, 23)))
    assertEquals(
      NeptuneLoad.affiliationCheck(aff, None).left.map(_.code),
      Left(RefusalCode.MENTION_MAPPING_UNSUPPORTED)
    )
  }

  test("without an embedder the vectors are DEFERRED, not loaded and not an error") {
    val f = seeded()
    val r = loader(f).load(location, LoadInputs(enrichmentSource = Some(enrichmentSource)))
    assertEquals(
      entry(r, LoadTarget.S3_VECTORS, "semantic-summaries", OutputFormat.JSON_LINES).status,
      EntryStatus.DEFERRED
    )
    assertEquals(f.vectors.mutations, 0)
    assertEquals(r.status, RunStatus.PARTIAL)
    assertEquals((loadRecords(f), activeItem(f), r.activation), (Vector.empty, None, None))
  }
}
