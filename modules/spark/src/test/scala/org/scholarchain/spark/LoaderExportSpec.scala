package org.scholarchain.spark

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path, Paths}

import scala.jdk.CollectionConverters.*

import org.scholarchain.core.*
import org.scholarchain.spark.jobs.*

/** P7-WO-02: job 13, the loader-ready Neptune openCypher CSV and JSON-lines files, end to end
  * through `AnalyticsRunner.execute` (the `LocalRun` code path) on one fixture, run twice into two
  * output roots with `partitions.output = 2` (so tables have several part files).
  */
class LoaderExportSpec extends SparkSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(20, "min")

  private val V1 = "dblp-venue:conf/fixture"
  private val T100 = "openalex:T100"
  private val T200 = "openalex:T200"
  private val I1 = "ror:000063q30"
  private val I2 = "ror:0023y2x32"

  private lazy val fixture = InputFixture()
    .venue(V1, "Fixture Conference")
    .workWithVenue("x1", 2001, V1, "A", "B", "C")
    .workWithVenue("x2", 2002, V1, "B", "C")
    .work("x3", 2003, "C", "D", "u:Y")
    .work("x4", 2004, "D")
    .topic(T100, "Topic, with a comma")
    .topic(T200, " Topic with edge spaces ")
    .institution(I1, "Inst \"One\"", "openalex" -> "I4210087012")
    .institution(I2, "Inst Two")
    .mentionExternalId("x1", 1, "openalex", "A5000000001")
    .enrichment("A5000000001", "Person B", Vector(I1 -> Vector(2001, 2002)), Vector(I2))
    .enrichment(
      InputFixture.personId("A").stripPrefix("openalex:"),
      "Person A",
      Vector("openalex:I4210087012" -> Vector(2001)),
      Vector.empty
    )
    .enrichment("A5000000009", "Nobody", Vector(I1 -> Vector(2001)), Vector.empty)

  private lazy val withLinks = {
    val f = fixture
    f.topicLink(f.workId("x1"), T100, Some(0.9), Some(0))
      .topicLink(f.workId("x2"), T200, None, None)
      .topicLink(f.workId("x3"), T100, Some(1.0e-4), Some(1))
  }

  private lazy val inputs = withLinks.write(tempDir("loader-export-input"))

  private def sparkConfig(dir: Path): Path = {
    val p = dir.resolve("spark-analytics.conf")
    Files.writeString(
      p,
      s"""schemaVersion = spark-analytics-config-v1
         |sparkAnalytics {
         |  iterations { components = 30, labelPropagation = 20, kCore = 50, bfs = 8 }
         |  sampling { distanceSampleSize = 4, distanceSeed = 7 }
         |  paths {
         |    depthBound = 6
         |    benchmarkPairs = [
         |      { sourceId = "${fixture.node("A")}", targetId = "${fixture.node("D")}" }
         |    ]
         |  }
         |  partitions { graph = 4, output = 2, shuffle = 4 }
         |  checkpointDir = "${tempDir("loader-export-checkpoints")}"
         |  maxRepresentativeWorkIds = 20
         |  maxTeamSize = 100
         |  driverRowLimit = 1000
         |}
         |""".stripMargin,
      UTF_8
    )
    p
  }

  private def runOnce(name: String): String = {
    val (h, r) = inputs
    val dir = tempDir(name)
    AnalyticsRunner
      .execute(
        spark,
        Map(
          "--hadoop-run-dir" -> h.runDir,
          "--hadoop-format" -> "jsonl",
          "--resolution-run-dir" -> r.runDir,
          "--config" -> Paths
            .get(getClass.getResource("/config/local-sample-application.conf").toURI)
            .toString,
          "--spark-config" -> sparkConfig(dir).toString,
          "--output-root" -> dir.resolve("out").toString
        )
      )
      .fold(why => fail(why), identity)
  }

  private lazy val runs: (String, String) = (runOnce("loader-export-a"), runOnce("loader-export-b"))
  private def dirA = runs._1

  private def text(dir: String, name: String) = Files.readString(Paths.get(dir, name), UTF_8)
  private def manifest(dir: String): SparkRunManifest =
    Contracts
      .read[SparkRunManifest](text(dir, RunOutputs.RunManifestName))
      .fold(vs => fail(vs.toString), identity)
  private def load(dir: String): LoadManifest =
    Contracts
      .read[LoadManifest](text(dir, RunOutputs.LoadManifestName))
      .fold(vs => fail(vs.toString), identity)
  private def digests(dir: String): Map[String, (String, String)] =
    ujson
      .read(text(dir, "_table-digests.json"))("tables")
      .obj
      .map((k, v) => k -> (v("recordDigest").str, v("contentHash").str))
      .toMap

  private def records[T](dir: String, table: String)(using
      ScholarPickler.ReadWriter[T],
      Validator[T]
  ): Vector[T] = {
    val o = manifest(dir).outputs.find(_.name == table).getOrElse(fail(s"no table $table"))
    ParquetExport
      .readJson(spark, o.path, o.partitionColumns)
      .collect()
      .toVector
      .map(l => Contracts.read[T](l).fold(vs => fail(s"$table: $vs"), identity))
  }

  private def csvFiles(dir: String, layout: String): Vector[Path] =
    Files
      .list(Paths.get(dir, "neptune", layout))
      .iterator()
      .asScala
      .filter(_.getFileName.toString.matches("part-\\d{5}\\.csv"))
      .toVector
      .sortBy(_.toString)

  /** Data records of one layout as column name -> value maps (test-side parse with the core
    * parser).
    */
  private def csvRows(dir: String, layout: NeptuneCsvLayout): Vector[Map[String, String]] =
    csvFiles(dir, layout.name).flatMap { f =>
      val recs = NeptuneCsv.parse(Files.readString(f, UTF_8)).fold(v => fail(v.toString), identity)
      assertEquals(recs.head, layout.header, f.toString)
      recs.tail.map(r => layout.columnNames.zip(r).toMap)
    }

  private val newParquet = Vector(
    LoaderEdgesJob.WorkTopicLinks,
    RunOutputs.AffiliationEdgesTable,
    RunOutputs.LoaderDropsTable
  )

  test("double run: same run ID, equal record digests and content hashes for every new table") {
    val (a, b) = runs
    assertEquals(Paths.get(b).getFileName, Paths.get(a).getFileName)
    val (da, db) = (digests(a), digests(b))
    val loader = NeptuneCsv.layouts.map(l => LoaderExport.csvName(l.name)) ++
      RunOutputs.Targets
        .collect { case (LoadTarget.DYNAMODB | LoadTarget.S3_VECTORS, _, t) => t }
        .distinct
        .map(LoaderExport.jsonLinesName)
    assertEquals(loader.size, 10 + 12)
    (loader ++ newParquet).foreach { t =>
      assert(da.contains(t), s"no digest for $t")
      assertEquals(db(t)._1, da(t)._1, s"record digest of $t")
    }
    // text files are byte-equal across runs (Parquet content hashes may differ between JVMs)
    loader.foreach(t => assertEquals(db(t)._2, da(t)._2, s"content hash of $t"))
    // every table, old and new, has the same record digest in both runs
    assertEquals(db.view.mapValues(_._1).toMap, da.view.mapValues(_._1).toMap)
    // the new tables are not empty on this fixture
    val m = manifest(a)
    def count(name: String) = m.outputs.find(_.name == name).map(_.recordCount).getOrElse(-1L)
    assertEquals(count(LoaderEdgesJob.WorkTopicLinks), 3L)
    assertEquals(count("neptune/HAS_TOPIC"), 3L)
    assertEquals(count("jsonl/work-topic-links"), 3L)
    assertEquals(count(RunOutputs.AffiliationEdgesTable), 3L) // B-I1, B-I2, A-I1
    assertEquals(count("neptune/AFFILIATED_WITH"), 3L)
    assertEquals(count("jsonl/affiliation-edges"), 3L)
  }

  test("every CSV part file starts with the layout header and passes the core file check") {
    val m = manifest(dirA)
    val policy = load(dirA).graphPolicyVersion
    val counts = NeptuneCsv.layouts.map { layout =>
      val files = csvFiles(dirA, layout.name)
      assertEquals(files.size, 2, layout.name) // partitions.output = 2, a header in each
      val n = files.map { f =>
        val bytes = Files.readAllBytes(f)
        assert(new String(bytes, UTF_8).startsWith(layout.headerLine + "\n"), f.toString)
        NeptuneCsv.validateFile(layout, bytes, policy).fold(vs => fail(s"$f: $vs"), identity)
      }.sum
      assertEquals(
        n,
        m.outputs.find(_.name == LoaderExport.csvName(layout.name)).get.recordCount,
        layout.name
      )
      layout.name -> n
    }.toMap
    // counts per layout (hand-derived): 4 people A-D plus the u:Y singleton; 4 works; 1 venue;
    // 2 institutions; 2 topics; 3 + 2 + 3 + 1 = 9 positions; 2 works with a venue; 3 topic links;
    // 3 affiliations
    assertEquals(counts("Researcher"), 5L)
    assertEquals(counts("Work"), 4L)
    assertEquals(counts("Venue"), 1L)
    assertEquals(counts("Institution"), 2L)
    assertEquals(counts("Topic"), 2L)
    assertEquals(counts("AUTHORED"), 9L)
    assertEquals(counts("PUBLISHED_IN"), 2L)
    assertEquals(counts("HAS_TOPIC"), 3L)
    assertEquals(counts("AFFILIATED_WITH"), 3L)
    assert(counts("COAUTHORED_WITH") > 0L)
  }

  test(
    "node and edge IDs in the CSV equal the Parquet IDs; PUBLISHED_IN IDs equal the Phase 6 formula"
  ) {
    val policy = load(dirA).graphPolicyVersion
    import NeptuneCsv.*
    def ids(l: NeptuneCsvLayout) = csvRows(dirA, l).map(_(":ID")).sorted
    assertEquals(
      ids(ResearcherNodes),
      records[CanonicalResearcher](dirA, "researchers").map(_.researcherId).sorted
    )
    assertEquals(ids(WorkNodes), records[WorkRecord](dirA, "works").map(_.workId).sorted)
    assertEquals(ids(VenueNodes), records[Venue](dirA, "venues").map(_.venueId).sorted)
    assertEquals(
      ids(InstitutionNodes),
      records[Institution](dirA, "institutions").map(_.institutionId).sorted
    )
    assertEquals(ids(TopicNodes), records[Topic](dirA, "topics").map(_.topicId).sorted)
    def ends(l: NeptuneCsvLayout) =
      csvRows(dirA, l).map(r => (r(":ID"), r(":START_ID"), r(":END_ID"))).sorted
    assertEquals(
      ends(CoauthoredWithEdges),
      records[CoauthorEdge](dirA, "coauthor-edges")
        .map(e => (e.edgeId, e.researcherA, e.researcherB))
        .sorted
    )
    val published = records[GraphEdge](dirA, "published-in")
    assertEquals(ends(PublishedInEdges), published.map(e => (e.edgeId, e.fromId, e.toId)).sorted)
    // the Phase 6 inline formula gives the same IDs (review round 1 finding 7: IDs unchanged)
    published.foreach(e =>
      assertEquals(
        Right(e.edgeId),
        StableIds.graphEdgeId(
          GraphEdgeType.PUBLISHED_IN,
          e.fromId,
          e.toId,
          policy,
          Vector(e.fromId)
        )
      )
    )
    val affiliations = records[AffiliationEdge](dirA, RunOutputs.AffiliationEdgesTable)
    assertEquals(
      ends(AffiliatedWithEdges),
      affiliations.map(e => (e.edgeId, e.researcherId, e.institutionId)).sorted
    )
    assertEquals(
      csvRows(dirA, AffiliatedWithEdges).map(r => (r(":ID"), r("sourceEvidence"))).sorted,
      affiliations.map(e => (e.edgeId, e.sourceEvidence.get)).sorted
    )
    // the join basis (repair 02 step B) reaches the CSV unchanged: A by CANONICAL_ID, B by the
    // mapping of its x1 mention (hand-derived from the fixture)
    def joinCols(r: Map[String, String]) =
      Vector("researcherJoin", "joinMentionId", "joinLinkId", "joinDecisionIds")
        .map(c => r.getOrElse(c, ""))
    assertEquals(
      csvRows(dirA, AffiliatedWithEdges).map(r => r(":ID") +: joinCols(r)).sortBy(_.head),
      affiliations
        .map(e =>
          Vector(
            e.edgeId,
            e.researcherJoin.getOrElse(""),
            e.joinMentionId.getOrElse(""),
            e.joinLinkId.getOrElse(""),
            e.joinDecisionIds.mkString(",")
          )
        )
        .sortBy(_.head)
    )
    assertEquals(
      affiliations.map(e => (e.researcherId, e.researcherJoin, e.joinMentionId)).toSet,
      Set(
        (fixture.node("A"), Some("CANONICAL_ID"), None),
        (
          fixture.node("B"),
          Some("MENTION_MAPPING"),
          StableIds.mentionId(fixture.workId("x1"), 1).toOption
        )
      )
    )
    // the quoting cases of this fixture survive: comma, edge spaces, inner quotes
    assertEquals(
      csvRows(dirA, TopicNodes).map(_("label")).toSet,
      Set("Topic, with a comma", " Topic with edge spaces ")
    )
    assertEquals(
      csvRows(dirA, InstitutionNodes).map(_("name")).toSet,
      Set("Inst \"One\"", "Inst Two")
    )
  }

  test(
    "AUTHORED: :ID is authoredEdgeId with the manifest policy; (:START_ID, :END_ID, mentionId) equal the Parquet rows"
  ) {
    val policy = load(dirA).graphPolicyVersion
    val rows = csvRows(dirA, NeptuneCsv.AuthoredEdges)
    rows.foreach(r =>
      assertEquals(
        Right(r(":ID")),
        StableIds.authoredEdgeId(r(":START_ID"), r(":END_ID"), r("mentionId"), policy),
        r
      )
    )
    assertEquals(rows.map(_(":ID")).distinct.size, rows.size)
    assertEquals(
      rows.map(r => (r(":START_ID"), r(":END_ID"), r("mentionId"))).sorted,
      records[AuthorshipRecord](dirA, "authored")
        .map(a => (a.researcherId, a.workId, a.mentionId))
        .sorted
    )
  }

  test("COAUTHORED_WITH: every representativeWorkIdsRef resolves to edge-support rows") {
    val support =
      records[EdgeSupportRecord](dirA, "edge-support").map(s => (s.edgeId, s.workId)).toSet
    val rows = csvRows(dirA, NeptuneCsv.CoauthoredWithEdges)
    assert(rows.nonEmpty)
    rows.foreach { r =>
      val id = r(":ID")
      assertEquals(r("representativeWorkIdsRef"), EdgeSupportRecord.pointer(id))
      val works = r("representativeWorkIds").split(",").toVector
      assert(works.nonEmpty && works.forall(w => support((id, w))), r)
    }
  }

  test(
    "JSON-lines: a copy of the Parquet records for every DYNAMODB and S3_VECTORS entry; evidence tables keyed by edge ID"
  ) {
    val lm = load(dirA)
    val m = manifest(dirA)
    val targets = lm.entries.filter(e =>
      (e.target == LoadTarget.DYNAMODB || e.target == LoadTarget.S3_VECTORS) &&
        e.format == OutputFormat.PARQUET
    )
    assertEquals(targets.size, 12)
    targets.foreach { p =>
      val j = lm.entries
        .find(e => e.target == p.target && e.name == p.name && e.format == OutputFormat.JSON_LINES)
        .getOrElse(fail(s"no JSON_LINES entry for ${p.target} ${p.name}"))
      assertEquals(j.schemaVersion, p.schemaVersion)
      assertEquals(j.paths, Vector(s"$dirA/jsonl/${p.name}"))
      val parquet =
        ParquetExport.readJson(spark, p.paths.head, p.partitionColumns).collect().toVector
      val lines = Files
        .list(Paths.get(j.paths.head))
        .iterator()
        .asScala
        .filter(_.getFileName.toString.endsWith(".jsonl"))
        .toVector
        .flatMap(f => Files.readAllLines(f, UTF_8).asScala.filter(_.nonEmpty))
      assertEquals(lines.map(ujson.read(_)).toSet, parquet.map(ujson.read(_)).toSet, p.name)
      assertEquals(lines.size.toLong, j.recordCount, p.name)
      assertEquals(lines.size, parquet.size, p.name)
    }
    // the evidence records behind AFFILIATED_WITH and HAS_TOPIC resolve by edge ID
    val affiliationKeys =
      records[AffiliationEdge](dirA, LoaderExport.jsonLinesName(RunOutputs.AffiliationEdgesTable))
        .map(_.edgeId)
    assertEquals(affiliationKeys.distinct.size, affiliationKeys.size)
    assertEquals(
      affiliationKeys.toSet,
      csvRows(dirA, NeptuneCsv.AffiliatedWithEdges).map(_(":ID")).toSet
    )
    val topicKeys =
      records[WorkTopicLink](dirA, LoaderExport.jsonLinesName(LoaderEdgesJob.WorkTopicLinks)).map(
        l =>
          StableIds
            .hasTopicEdgeId(l.workId, l.topicId, l.provenance.sourceDataset, lm.graphPolicyVersion)
            .toOption
            .get
      )
    assertEquals(topicKeys.toSet, csvRows(dirA, NeptuneCsv.HasTopicEdges).map(_(":ID")).toSet)
    assert(m.invariantFailures.isEmpty, m.invariantFailures)
  }

  test(
    "load manifest: Phase 6 PARQUET entries kept; CSV and JSON-lines entries at disjoint paths with hashes"
  ) {
    val lm = load(dirA)
    val m = manifest(dirA)
    // (target, format) -> entries
    assertEquals(
      lm.entries.groupMapReduce(e => (e.target, e.format))(_ => 1)(_ + _),
      Map(
        (LoadTarget.NEPTUNE, OutputFormat.PARQUET) -> 10,
        (LoadTarget.NEPTUNE, OutputFormat.CSV) -> 10,
        (LoadTarget.DYNAMODB, OutputFormat.PARQUET) -> 11,
        (LoadTarget.DYNAMODB, OutputFormat.JSON_LINES) -> 11,
        (LoadTarget.S3_VECTORS, OutputFormat.PARQUET) -> 1,
        (LoadTarget.S3_VECTORS, OutputFormat.JSON_LINES) -> 1,
        (LoadTarget.S3, OutputFormat.PARQUET) -> 32,
        (LoadTarget.S3, OutputFormat.JSON_LINES) -> 3
      )
    )
    val csv = lm.entries.filter(_.format == OutputFormat.CSV)
    assertEquals(csv.map(_.name).toSet, NeptuneCsv.layouts.map(_.name).toSet)
    val fs = new org.apache.hadoop.fs.Path(dirA).getFileSystem(sc.hadoopConfiguration)
    csv.foreach { e =>
      assertEquals(e.schemaVersion, NeptuneCsv.LayoutVersion.current)
      assertEquals(e.paths, Vector(s"$dirA/neptune/${e.name}"))
      assertEquals(e.partitionColumns, Vector.empty[String])
      val parquet = lm.entries
        .find(p => p.target == e.target && p.name == e.name && p.format == OutputFormat.PARQUET)
        .get
      assert(
        !e.paths.head.startsWith(parquet.paths.head + "/") && e.paths.head != parquet.paths.head
      )
    }
    (csv ++ lm.entries
      .filter(_.format == OutputFormat.JSON_LINES)
      .filter(_.target != LoadTarget.S3)).foreach { e =>
      val files = ParquetExport
        .dataFiles(fs, new org.apache.hadoop.fs.Path(e.paths.head))
        .map((n, p) => (n, ParquetExport.sha256(fs, p)))
      assertEquals(e.contentHash, ContentHash.ofFiles(files).toOption.get, e.name)
    }
    // the run manifest lists the same files; the new invariants are checked and hold
    val names = m.invariantsChecked.map(_.invariant)
    NeptuneCsv.layouts.foreach(l =>
      assert(
        names.contains(
          s"Neptune CSV ${LoaderExport.csvName(l.name)}: every part file passes NeptuneCsv.validateFile"
        ),
        l.name
      )
    )
    assert(names.exists(_.startsWith("Neptune CSV COAUTHORED_WITH: representativeWorkIdsRef")))
    assertEquals(m.invariantFailures, Vector.empty[InvariantFailure])
    assert(
      m.inputs.exists(_.name == "hadoop-enrichment") && m.inputs.exists(
        _.name == "hadoop-work-topic-links"
      )
    )
    assertEquals(m.ruleVersions.get("loaderExport"), Some(SparkVersions.LoaderExportRule))
  }

  test("readJson reads a CSV table as one object per data record, without the part-file headers") {
    val m = manifest(dirA)
    val o = m.outputs.find(_.name == "neptune/Researcher").get
    val back = ParquetExport.readJson(spark, o.path, o.partitionColumns).collect().toVector
    assertEquals(back.size.toLong, o.recordCount)
    assert(back.forall(j => ujson.read(j).obj.contains(":ID") && !j.contains("\":ID\":\":ID\"")))
  }

  test("a CSV part file that fails the core file check fails the write (two rows with one :ID)") {
    def venue(name: String) =
      Venue(
        V1,
        name,
        name.toLowerCase,
        Map.empty,
        InputFixture.prov(SchemaVersions.Venue, SourceType.DBLP, V1)
      )
    val rows = Vector(venue("Alpha"), venue("Beta")).map(v => NeptuneCsv.venueRow(v).toOption.get)
    // Precondition: with 3 part files the two rows would go to DIFFERENT files if they were keyed
    // by their text. Keyed by :ID (as LoaderExport does) they share a file, so the per-file check
    // sees the repeated :ID; without that, each file alone would pass.
    val files = 3
    val p = new org.apache.spark.HashPartitioner(files)
    assertNotEquals(p.getPartition(rows(0)), p.getPartition(rows(1)))
    assert(
      rows.forall(r =>
        NeptuneCsv
          .validateFile(
            NeptuneCsv.VenueNodes,
            NeptuneCsv.VenueNodes.headerLine + "\n" + r + "\n",
            "coauthor-v1"
          )
          .isRight
      )
    )
    val rdd = sc.parallelize(rows, 2)
    val t = LoaderTable(
      TableSpec(
        "neptune/Venue",
        NeptuneCsv.LayoutVersion.current,
        org.apache.spark.sql.types.StructType(Nil),
        Vector.empty,
        Vector.empty,
        rdd,
        OutputFormat.CSV
      ),
      rdd.map(r => (r.takeWhile(_ != ','), r)),
      Some(NeptuneCsv.VenueNodes),
      Some(sc.parallelize(Vector(V1, V1))),
      Vector(":ID"),
      "venues"
    )
    val e = intercept[IllegalStateException](
      LoaderExport.write(
        spark,
        t,
        tempDir("bad-csv").resolve("run").toString,
        files,
        new Ledger(1000),
        "coauthor-v1",
        None
      )
    )
    assert(e.getMessage.contains("fail NeptuneCsv.validateFile"), e.getMessage)
    assert(e.getMessage.contains("repeats the :ID"), e.getMessage)
  }
}
