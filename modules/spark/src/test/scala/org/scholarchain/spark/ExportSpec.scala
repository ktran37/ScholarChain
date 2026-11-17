package org.scholarchain.spark

import java.nio.file.{Files, Path, Paths}

import scala.jdk.CollectionConverters.*

import org.apache.spark.sql.types.StructType
import org.scholarchain.core.*
import org.scholarchain.core.config.ResearcherPair
import org.scholarchain.spark.jobs.*

/** P6-WO-04: resolver member keys, explicit Parquet schemas and round trips, semantic summaries,
  * the run and load manifests, and the end-to-end runner (twice, compared).
  */
class ExportSpec extends SparkSuite {

  // the end-to-end test runs the whole pipeline twice (31-34 s locally, over the 30 s default)
  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(300, "s")

  private val W1 = TimeWindow(2000, 2005)

  test(
    "a record ID that normalization changes still matches its resolver link (no wrong UNLINKED)"
  ) {
    // o1: OpenAlex record with an https://openalex.org/ prefix; o2: with surrounding whitespace
    val f = InputFixture()
      .openalexWork("o1", 2001, "https://openalex.org/W4400000001", "A", "B")
      .openalexWork("o2", 2002, " W4400000002 ", "A", "C")
      .work("w3", 2003, "A", "D")
    // the old formula (mentionId over "<source>:<raw record ID>") finds no member for o1
    assert(StableIds.mentionId("openalex:https://openalex.org/W4400000001", 0).isLeft)
    val o1 = StableIds.workId("openalex", "https://openalex.org/W4400000001").toOption.get
    assertEquals(o1, "openalex:W4400000001")
    val r = runFixture(f)
    val status = statusOf(r)
    // A is one LINKED node over all three records; no OpenAlex position became an UNLINKED singleton
    assertEquals(status.get(f.node("A")), Some(ResearcherResolutionStatus.LINKED))
    assertEquals(statsTable(r, f, W1)("A")._1, 3L)
    assertEquals(r.ledger.counterValue(CanonicalTablesJob.Job, "nodes/UNLINKED"), 0L)
    assertEquals(r.ledger.counterValue(CanonicalTablesJob.Job, "positionsWithoutResolverKey"), 0L)
    assertEquals(failures(r), Vector.empty[InvariantFailure])
  }

  test("explicit schemas: field names and order equal the JSON written by Contracts.write") {
    def keys(json: String): Vector[String] = ujson.read(json).obj.keys.toVector
    val f = InputFixture().work("w1", 2001, "A", "B")
    val r = runFixture(f)
    val work = r.tables.works.collect().head
    assertEquals(
      SparkSchema.structOf[WorkRecord].fieldNames.toVector,
      keys(Contracts.write(work).toOption.get)
    )
    val edge = r.graph.edges.collect().head
    assertEquals(
      SparkSchema.structOf[CoauthorEdge].fieldNames.toVector,
      keys(Contracts.write(edge).toOption.get)
    )
    val authors = SparkSchema.structOf[WorkRecord]("authors").dataType.toString
    assert(authors.contains("mentionId") && authors.contains("provenance"), authors)
  }

  private def triangle() = InputFixture()
    .work("w1", 2001, "A", "B", "C")
    .work("w2", 2003, "A", "B")
    .work("w3", 2002, "C", "D")

  private def endToEnd(f: InputFixture, pairs: Vector[ResearcherPair]): EndToEnd = {
    val (r, a) = runAll(f, s = settings(pairs = pairs), bridge = bridgeConfig(sampleSize = 4))
    val s = SemanticSummariesJob.run(r.ctx, r.tables, r.collaboration.stats, a, r.ledger)
    EndToEnd(
      r,
      a,
      s,
      Vector(("config-v1", "fixture.conf", "fixture")),
      bridgeConfig(sampleSize = 4)
    )
  }

  test("Parquet round trip: every exported table reads back into the same core records") {
    val f = triangle()
    val e = endToEnd(f, Vector(ResearcherPair(f.node("A"), f.node("D"))))
    val root = tempDir("export").resolve("run").toString
    val specs = RunOutputs.tables(e)
    val ledger = e.pipeline.ledger
    // table -> (records written, records read back equal)
    val result = specs.map { s =>
      val w = ParquetExport.write(spark, s, root, 2, ledger)
      val back = ParquetExport.readJson(spark, w.path, s.partitionColumns).collect().toVector
      val original = s.json.collect().toVector
      // compare as parsed JSON trees (the read-back key order follows the schema, values are equal)
      s.name -> (
        w.recordCount,
        back.map(ujson.read(_)).toSet == original
          .map(ujson.read(_))
          .toSet && back.size == original.size
      )
    }.toMap
    assert(result.values.forall(_._2), result.filter(!_._2._2))
    assertEquals(result("researchers")._1, 4L)
    assertEquals(result("coauthor-edges")._1, 4L)
    assertEquals(result("researcher-metrics")._1, 4L)
    assertEquals(result("semantic-summaries")._1, 4L + 1L + 2L + 3L)
    // every read-back line is a valid core record of its contract
    val edgesBack = ParquetExport
      .readJson(spark, s"$root/coauthor-edges", Vector(ParquetExport.WindowLabel))
      .collect()
    assert(edgesBack.forall(j => Contracts.read[CoauthorEdge](j).isRight))
    val summariesBack = ParquetExport
      .readJson(
        spark,
        s"$root/semantic-summaries",
        Vector("summary_kind", ParquetExport.WindowLabel)
      )
      .collect()
    assert(summariesBack.forall(j => Contracts.read[SemanticSummary](j).isRight))
    // window-scoped tables are partitioned by window_label
    assert(Files.exists(Paths.get(root, "coauthor-edges", "window_label=2000-2005")))
    assert(
      Files.exists(
        Paths.get(root, "semantic-summaries", "summary_kind=PAPER_OR_TOPIC", "window_label=none")
      )
    )
    // deterministic part names, no Spark job UUID
    val names = Files
      .walk(Paths.get(root, "coauthor-edges"))
      .iterator()
      .asScala
      .map(_.getFileName.toString)
      .filter(_.startsWith("part-"))
      .toVector
    assert(names.nonEmpty && names.forall(_.matches("part-\\d{5}[.-]c\\d{3}\\..*")), names)
  }

  test(
    "semantic summaries: fact-only, deterministic templates, every value stated (expected text)"
  ) {
    val f = triangle()
    val e = endToEnd(f, Vector(ResearcherPair(f.node("A"), f.node("D"))))
    val all = e.summaries.summaries.collect().toVector
    // kind -> count: 4 profiles, 1 community, 2 path queries (A->D in 2 windows), 3 works
    assertEquals(
      all.groupMapReduce(_.kind)(_ => 1)(_ + _),
      Map(
        SummaryKind.RESEARCHER_PROFILE -> 4,
        SummaryKind.COMMUNITY -> 1,
        SummaryKind.COLLABORATION_PATH -> 2,
        SummaryKind.PAPER_OR_TOPIC -> 3
      )
    )
    val a = all
      .find(s => s.kind == SummaryKind.RESEARCHER_PROFILE && s.subjectIds == Vector(f.node("A")))
      .get
    assertEquals(
      a.renderedText,
      "Researcher Person A (LINKED) in window 2000-2005: 2 publications, 2 distinct coauthors, weighted degree 3, 1.5000 average coauthors per paper, at most 2 coauthors on one paper, component of 4 researchers, coreness 2."
    )
    assertEquals((a.templateId, a.templateVersion), ("researcher-profile", 1))
    val path = all.find(s => s.kind == SummaryKind.COLLABORATION_PATH && s.window.contains(W1)).get
    assertEquals(
      path.renderedText,
      "Collaboration path in window 2000-2005 from Person A to Person D: FOUND, bound 4 hops, distance 2. Hop 1: Person A to Person C, 1 joint publications, 2001 to 2001. Hop 2: Person C to Person D, 1 joint publications, 2002 to 2002."
    )
    val paper = all
      .find(s => s.kind == SummaryKind.PAPER_OR_TOPIC && s.subjectIds == Vector(f.workId("w1")))
      .get
    assertEquals(paper.renderedText, "Work \"Fixture work w1\" (2001), 3 authors, source crossref.")
    // every record passes the core validator (values stated as whole tokens, IDs, text hash)
    assert(all.forall(s => SemanticSummary.validator.validate(s).isEmpty))
    assertEquals(e.summaries.dropped.count(), 0L)
    // deterministic: the same inputs render the same IDs and texts
    val again = endToEnd(f, Vector(ResearcherPair(f.node("A"), f.node("D")))).summaries.summaries
      .map(s => (s.summaryId, s.renderedText))
      .collect()
      .toSet
    assertEquals(again, all.map(s => (s.summaryId, s.renderedText)).toSet)
  }

  private val Resources = Paths.get(getClass.getResource("/fixtures/real-minimized").toURI)
  private def config(name: String) =
    Paths.get(getClass.getResource(s"/config/$name").toURI).toString

  private def runEndToEnd(root: Path): String = {
    val args = Map(
      "--hadoop-run-dir" -> Resources
        .resolve("hadoop/snapshot-2026-11-05/run-b0a79192d40ed5333bdd078e11be8650")
        .toString,
      "--hadoop-format" -> "jsonl",
      "--resolution-run-dir" -> Resources
        .resolve("resolve/run-0109b636da94fba846cb97d3dc893c64")
        .toString,
      "--config" -> config("local-sample-application.conf"),
      "--spark-config" -> config("local-sample-spark-analytics.conf"),
      "--output-root" -> root.toString
    )
    AnalyticsRunner.execute(spark, args).fold(why => fail(why), identity)
  }

  test(
    "end to end on the minimized real copy: run manifest, load manifest, hashes, and a double run"
  ) {
    val dirA = runEndToEnd(tempDir("e2e-a"))
    val dirB = runEndToEnd(tempDir("e2e-b"))
    val runId = Paths.get(dirA).getFileName.toString
    assertEquals(Paths.get(dirB).getFileName.toString, runId)
    assert(Files.exists(Paths.get(dirA, "_SUCCESS")))
    def read(dir: String, name: String) = Files.readString(Paths.get(dir, name))
    val manifest = Contracts
      .read[SparkRunManifest](read(dirA, RunOutputs.RunManifestName))
      .fold(vs => fail(vs.toString), identity)
    assertEquals((manifest.runId, manifest.provenance.runId), (runId, runId))
    assertEquals(manifest.invariantFailures, Vector.empty[InvariantFailure])
    assertEquals(
      manifest.invariantsChecked.size,
      26 + 29 + 3 + 6 + 3 + 3 * 10 + 1 + 12
    ) // 25 from jobs 1 to 9 (P11-REPAIR-12: job 1 "non-LINKED node carries no merge
    // assessment"), 1 from job 10, 1 round trip per Phase 6 Parquet table (29), 1 per
    // pass-through table (3); P7-WO-02: 6 from job 12 (3, plus repair 02 step B: HAS_TOPIC on the
    // representative work, join basis recorded, MENTION_MAPPING cross-check), 1 round trip per new
    // Parquet table (3), 3 per Neptune CSV layout (10), 1 COAUTHORED_WITH support check, 1 per
    // JSON-lines table (12)
    assertEquals(
      manifest.disclosures.resolutionRates.map(_.task).toSet,
      Set(ResolutionTask.RESEARCHER_IDENTITY, ResolutionTask.WORK)
    )
    assert(manifest.knownLimitations.exists(_.contains("ACM and an IEEE DOI")))
    assert(manifest.algorithms.nonEmpty && manifest.driverActions.nonEmpty)
    assertEquals(manifest.seeds.keySet, Set("sampling.distanceSeed", "bridge.randomSeed"))
    val load = Contracts
      .read[LoadManifest](read(dirA, RunOutputs.LoadManifestName))
      .fold(vs => fail(vs.toString), identity)
    assertEquals(load.entries.map(_.target).toSet, LoadTarget.values.toSet)
    assertEquals(
      load.entries.find(_.name == "COAUTHORED_WITH").get.partitionColumns,
      Vector(ParquetExport.WindowLabel)
    )
    // content hashes recompute from the files
    val fs = new org.apache.hadoop.fs.Path(dirA).getFileSystem(sc.hadoopConfiguration)
    manifest.outputs.foreach { o =>
      val files = ParquetExport
        .dataFiles(fs, new org.apache.hadoop.fs.Path(o.path))
        .map((n, p) => (n, ParquetExport.sha256(fs, p)))
      val expected =
        if (files.isEmpty) Hashing.textHash("") else ContentHash.ofFiles(files).toOption.get
      assertEquals(o.contentHash, expected, o.name)
    }
    // double run: every table has the same content hash and record count; manifests differ only by the output root
    val manifestB =
      Contracts.read[SparkRunManifest](read(dirB, RunOutputs.RunManifestName)).toOption.get
    assertEquals(
      manifestB.outputs.map(o => (o.name, o.recordCount, o.contentHash)),
      manifest.outputs.map(o => (o.name, o.recordCount, o.contentHash))
    )
    val rootA = Paths.get(dirA).getParent.toString
    val rootB = Paths.get(dirB).getParent.toString
    assertEquals(
      read(dirB, RunOutputs.RunManifestName).replace(rootB, "<root>"),
      read(dirA, RunOutputs.RunManifestName).replace(rootA, "<root>")
    )
    assertEquals(
      read(dirB, RunOutputs.LoadManifestName).replace(rootB, "<root>"),
      read(dirA, RunOutputs.LoadManifestName).replace(rootA, "<root>")
    )
    val digestsA = ujson
      .read(read(dirA, "_table-digests.json"))("tables")
      .obj
      .map((k, v) => k -> v("recordDigest").str)
      .toMap
    val digestsB = ujson
      .read(read(dirB, "_table-digests.json"))("tables")
      .obj
      .map((k, v) => k -> v("recordDigest").str)
      .toMap
    assertEquals(digestsB, digestsA)
    assertEquals(digestsA.size, manifest.outputs.size)
    // shuffle metrics sidecar: complete, with a group per pipeline job
    val metrics = ujson.read(read(dirA, "_spark-metrics.json"))
    assertEquals(metrics("complete").bool, true)
    val groups = metrics("groups").arr.map(_("group").str).toSet
    assert(
      Set("canonical-tables", "coauthor-graph", "components", "communities", "export").subsetOf(
        groups
      ),
      groups
    )
    // a second run into an existing run directory is refused
    val again = AnalyticsRunner.execute(
      spark,
      Map(
        "--hadoop-run-dir" -> Resources
          .resolve("hadoop/snapshot-2026-11-05/run-b0a79192d40ed5333bdd078e11be8650")
          .toString,
        "--hadoop-format" -> "jsonl",
        "--resolution-run-dir" -> Resources
          .resolve("resolve/run-0109b636da94fba846cb97d3dc893c64")
          .toString,
        "--config" -> config("local-sample-application.conf"),
        "--spark-config" -> config("local-sample-spark-analytics.conf"),
        "--output-root" -> rootA
      )
    )
    assert(again.left.exists(_.contains("exists")), again)
  }

  test("the cluster entry point takes the same flags without --master") {
    val ok = Seq(
      "--hadoop-run-dir",
      "h",
      "--hadoop-format",
      "jsonl",
      "--resolution-run-dir",
      "r",
      "--config",
      "c",
      "--spark-config",
      "s",
      "--output-root",
      "o"
    )
    assert(AnalyticsRunner.parseArgs(ok).isRight)
    assert(AnalyticsRunner.parseArgs(ok ++ Seq("--attempt", "2")).isRight)
    assert(AnalyticsRunner.parseArgs(ok ++ Seq("--master", "local[2]")).isLeft)
    assert(LocalRun.parseArgs(ok ++ Seq("--master", "local[2]")).isRight)
  }
}
