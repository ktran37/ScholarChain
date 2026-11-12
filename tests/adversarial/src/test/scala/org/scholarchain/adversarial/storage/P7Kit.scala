package org.scholarchain.adversarial.storage

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path, Paths}
import java.time.Instant

import scala.jdk.CollectionConverters.*

import org.scholarchain.core.*
import org.scholarchain.spark.{
  AnalyticsRunner,
  HadoopRunInput,
  InputFixture,
  ParquetExport,
  ResolutionRunInput,
  SparkSuite
}
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.*
import org.scholarchain.storage.load.*

/** P7-WO-06 (test-engineer): shared kit of the Phase 7 cross-module adversarial specs.
  *
  * The path under test is Spark export -> core file contract -> storage loader. The Spark side is a
  * real `AnalyticsRunner.execute` run (the `LocalRun` code path, jobs 1 to 13) on a hand-checkable
  * `InputFixture`, with `partitions.output = 2` so every loader table has two part files and
  * Spark's own `_SUCCESS` and `.crc` markers. The storage side is the storage module's `RunLoader`
  * over its in-memory fakes (`org.scholarchain.storage.fake.*`, through `TestKit.fakes()`), with
  * the test configuration of `TestKit` (test-* names, no production name).
  *
  * A second run is the real Spark sample run vendored by storage-engineer
  * (`modules/storage/src/test/resources/fixtures/p7-wo-02b/`, run-9e35908d..., snapshot 2026-11-05,
  * provenance in its SOURCE.txt), read through `TestKit.realFiles`.
  *
  * Every changed input below is a change of TEST inputs (files or manifests in memory); no
  * production file is touched.
  */
object P7Kit {

  /** The snapshot the fixture's Hadoop run is filed under (orderable, later than the real sample's
    * 2026-11-05).
    */
  val FixtureSnapshot: String = "snapshot-2026-11-10"

  val V1 = "dblp-venue:conf/fixture"
  val T100 = "openalex:T100"
  val T200 = "openalex:T200"
  val I1 = "ror:000063q30"
  val I2 = "ror:0023y2x32"

  /** The fixture (hand-derived expectations in the specs):
    *   - works x1 (2001, venue V1; A, B, C), x2 (2002, V1; B, C), x3 (2003; C, D, u:Y), x4 (2004;
    *     D), x5 (2012; A, B). Windows of the sample config: 1960-1995, 1996-2009, 2010-2029; so B-C
    *     has jointPublicationCount 2 in 1996-2009, and A-B has one edge in each of 1996-2009 and
    *     2010-2029 (two edge IDs for one pair);
    *   - B's x1 position (ordinal 1) carries OpenAlex author A5000000001: B's enrichment joins by
    *     MENTION_MAPPING through that mention; A's own OpenAlex ID joins by CANONICAL_ID;
    *     A5000000009 joins nobody. B's x2 position (ordinal 0) is LINKED to B but carries no author
    *     ID (the sibling mention of the Work-position check);
    *   - three HAS_TOPIC links; topic and institution names that need CSV quoting.
    */
  def fixture: InputFixture = {
    val f = InputFixture()
      .venue(V1, "Fixture Conference")
      .workWithVenue("x1", 2001, V1, "A", "B", "C")
      .workWithVenue("x2", 2002, V1, "B", "C")
      .work("x3", 2003, "C", "D", "u:Y")
      .work("x4", 2004, "D")
      .work("x5", 2012, "A", "B")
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
    f.topicLink(f.workId("x1"), T100, Some(0.9), Some(0))
      .topicLink(f.workId("x2"), T200, None, None)
      .topicLink(f.workId("x3"), T100, Some(1.0e-4), Some(1))
  }

  // ---- bytes and records ---------------------------------------------------------------------

  def text(b: Array[Byte]): String = new String(b, UTF_8)
  def bytes(s: String): Array[Byte] = s.getBytes(UTF_8)

  def readJson[T](s: String)(using ScholarPickler.ReadWriter[T], Validator[T]): T =
    Contracts.read[T](s).fold(vs => sys.error(s"does not read: ${vs.mkString("; ")}\n$s"), identity)

  def writeJson[T](t: T)(using ScholarPickler.ReadWriter[T], Validator[T]): String =
    Contracts.write(t).fold(vs => sys.error(s"does not write: ${vs.mkString("; ")}"), identity)

  /** Every regular file under `root`, relative path (with '/') to bytes. */
  def filesUnder(root: Path): Map[String, Array[Byte]] =
    Files
      .walk(root)
      .iterator()
      .asScala
      .filter(Files.isRegularFile(_))
      .map(p => root.relativize(p).toString.replace('\\', '/') -> Files.readAllBytes(p))
      .toMap

  /** Data records of a CSV text, as column name -> value maps; the header must be the layout's. */
  def csvRows(layout: NeptuneCsvLayout, b: Array[Byte]): Vector[Map[String, String]] = {
    val recs = NeptuneCsv.parse(text(b)).fold(v => sys.error(v.toString), identity)
    require(recs.head == layout.header, s"${layout.name}: header ${recs.head}")
    recs.tail.map(r => layout.columnNames.zip(r).toMap)
  }

  /** A CSV text from a header and cell rows, rendered with core's quoting rule. */
  def csvBytes(layout: NeptuneCsvLayout, rows: Vector[Vector[String]]): Array[Byte] =
    bytes(
      (layout.headerLine +: rows.map(_.map(NeptuneCsv.field).mkString(","))).map(_ + "\n").mkString
    )

  def cellsOf(b: Array[Byte]): Vector[Vector[String]] =
    NeptuneCsv.parse(text(b)).fold(v => sys.error(v.toString), identity)

  def linesOf(b: Array[Byte]): Vector[String] = text(b).split("\n").toVector.filter(_.nonEmpty)
  def jsonlBytes(lines: Vector[String]): Array[Byte] = bytes(lines.map(_ + "\n").mkString)

  // ---- storage side ----------------------------------------------------------------------------

  val GraphBucket: String = TestKit.Storage.graphBucket

  def loaderOf(
      f: TestKit.Fakes,
      id: String = "adv-loader-1",
      now: Instant = TestKit.Now,
      ports: Option[LoadPorts] = None
  ): RunLoader =
    new RunLoader(
      ports.getOrElse(f.ports),
      TestKit.settings(now = now).copy(loaderId = id),
      new TestKit.RecordingSleeper
    )

  /** Staged Neptune files of a run: (kind, set tag, layout, file) -> bytes, sorted. */
  def staged(
      f: TestKit.Fakes,
      runId: String
  ): Vector[((String, String, String, String), Array[Byte])] =
    f.objects
      .keys(GraphBucket, s"graph/neptune-load/$runId/")
      .sorted
      .map { k =>
        val s = k.split("/").toVector // graph, neptune-load, run, kind, tag, layout, file
        ((s(3), s(4), s(5), s(6)), f.objects.bytesOf(GraphBucket, k).get)
      }

  /** Staged rows per layout (all staged sets of the run). */
  def stagedRows(f: TestKit.Fakes, runId: String): Map[String, Vector[Map[String, String]]] =
    staged(f, runId)
      .groupBy(_._1._3)
      .map((layout, fs) =>
        layout -> fs.flatMap((_, b) => csvRows(NeptuneCsv.layoutFor(layout).get, b))
      )

  def stagedUris(f: TestKit.Fakes, runId: String): Set[String] =
    f.objects
      .keys(GraphBucket, s"graph/neptune-load/$runId/")
      .map(k => s"s3://$GraphBucket/$k")
      .toSet

  def items(f: TestKit.Fakes, logical: String): Vector[Item] =
    f.tables.items(TestKit.physical(Tables.loaderTable(logical).get))

  def registry(f: TestKit.Fakes): Vector[Item] =
    f.tables.items(TestKit.physical(Tables.ArtifactRegistry))

  def activeRun(f: TestKit.Fakes): Option[String] =
    TestKit.activeItem(f).flatMap(_.string(Tables.RunIdAttr))

  def highWater(f: TestKit.Fakes): Option[String] =
    TestKit.graphWriterItem(f).flatMap(_.string(Tables.HighWaterRunIdAttr))

  def ledger(f: TestKit.Fakes, runId: String, step: String): Option[Item] =
    f.tables
      .items(TestKit.physical(Tables.RunLedger))
      .find(i => i.string("runId").contains(runId) && i.string("step").contains(step))

  def ledgerStatus(f: TestKit.Fakes, runId: String, step: String): Option[String] =
    ledger(f, runId, step).flatMap(_.string(Tables.Status))

  def entryOf(r: LoadReport, t: LoadTarget, n: String, fmt: OutputFormat): EntryReport =
    r.entries
      .find(e => e.target == t.toString && e.name == n && e.format == fmt.toString)
      .getOrElse(sys.error(s"no entry $t $n $fmt in ${r.entries.map(_.name)}"))

  def refusalCode(r: LoadReport): Option[String] = r.refusal.map(_.takeWhile(_ != ' '))

  /** A deep copy of everything the fakes hold that a load could change, for "nothing written". */
  def stateOf(f: TestKit.Fakes): (Int, Int, Int, Int, Vector[String], Int) =
    (
      f.objects.mutations,
      f.tables.mutations,
      f.graph.requests.size,
      f.vectors.mutations,
      Tables.all.flatMap(t => f.tables.items(TestKit.physical(t)).map(_.toString)).sorted,
      f.objects.keys(GraphBucket, "").size
    )
}

/** One Spark run's folder as files, with helpers to change TEST inputs and keep the load manifest
  * consistent (so the deeper checks are reachable), and its location in the test bucket layout.
  */
final case class RunFixture(runId: String, snapshot: String, files: Map[String, Array[Byte]]) {
  import P7Kit.*

  val LoadName: String = ManifestReader.LoadManifestName

  lazy val load: LoadManifest = readJson[LoadManifest](text(files(LoadName)))

  def runRel: String =
    RunFiles
      .relativeToRun(load.sparkRunManifestPath, runId, "run")
      .fold(r => sys.error(r.toString), identity)

  lazy val run: SparkRunManifest = readJson[SparkRunManifest](text(files(runRel)))

  def policy: String = load.graphPolicyVersion

  def location: RunLocation =
    RunLocation(
      S3Layout.sparkRun(TestKit.Storage, snapshot, runId).fold(e => sys.error(e.message), identity),
      runId,
      snapshot
    )

  def entry(t: LoadTarget, n: String, fmt: OutputFormat): LoadEntry =
    load.entries
      .find(e => e.target == t && e.name == n && e.format == fmt)
      .getOrElse(sys.error(s"no entry $t $n $fmt"))

  def csvEntry(layout: String): LoadEntry = entry(LoadTarget.NEPTUNE, layout, OutputFormat.CSV)
  def jsonlEntry(name: String): LoadEntry =
    load.entries
      .find(e => e.name == name && e.format == OutputFormat.JSON_LINES && e.target != LoadTarget.S3)
      .getOrElse(sys.error(s"no JSON_LINES entry $name"))

  def folder(e: LoadEntry): String =
    RunFiles.relativeToRun(e.paths.head, runId, "entry").fold(r => sys.error(r.toString), identity)

  /** Data files (no markers) of an entry: name below its folder -> bytes, sorted by name. */
  def dataFiles(e: LoadEntry): Vector[(String, Array[Byte])] = {
    val d = folder(e) + "/"
    files.toVector
      .collect {
        case (k, b) if k.startsWith(d) && !RunFiles.isMarker(k.stripPrefix(d)) =>
          (k.stripPrefix(d), b)
      }
      .sortBy(_._1)
  }

  def markerFiles(e: LoadEntry): Vector[String] = {
    val d = folder(e) + "/"
    files.keys.toVector.filter(k => k.startsWith(d) && RunFiles.isMarker(k.stripPrefix(d))).sorted
  }

  def csvFiles(layout: String): Vector[(String, Array[Byte])] = dataFiles(csvEntry(layout))
  def jsonlFiles(name: String): Vector[(String, Array[Byte])] = dataFiles(jsonlEntry(name))

  /** All CSV rows of a layout (every part file). */
  def rows(layout: String): Vector[Map[String, String]] =
    csvFiles(layout).flatMap((_, b) => csvRows(NeptuneCsv.layoutFor(layout).get, b))

  def jsonl(name: String): Vector[String] = jsonlFiles(name).flatMap((_, b) => linesOf(b))

  private def rowsIn(e: LoadEntry, b: Array[Byte]): Long =
    if (e.format == OutputFormat.CSV) cellsOf(b).size - 1L else linesOf(b).size.toLong

  /** The entry's data files replaced by `parts` (markers kept as they are). With `rehash`, the load
    * manifest gets the content hash and record count of the new files (`ContentHash.ofFiles`, as
    * Spark computes it), so the change reaches the checks behind the hash check.
    */
  def replaceData(
      e: LoadEntry,
      parts: Vector[(String, Array[Byte])],
      rehash: Boolean = true
  ): RunFixture = {
    val d = folder(e) + "/"
    val kept = files.filterNot((k, _) => k.startsWith(d) && !RunFiles.isMarker(k.stripPrefix(d)))
    val next = copy(files = kept ++ parts.map((n, b) => (d + n) -> b))
    if (!rehash) next
    else {
      val hash =
        if (parts.isEmpty) Hashing.textHash("")
        else
          ContentHash
            .ofFiles(parts.map((n, b) => (n, RunFiles.sha256(b))))
            .fold(v => sys.error(v.message), identity)
      val count = parts.map((_, b) => rowsIn(e, b)).sum
      next.mapLoad(m =>
        m.copy(entries =
          m.entries.map(x => if (x == e) x.copy(contentHash = hash, recordCount = count) else x)
        )
      )
    }
  }

  /** Every data file of the entry mapped by `f` (name and bytes), then `replaceData`. */
  def mapData(e: LoadEntry, rehash: Boolean = true)(
      f: Vector[(String, Array[Byte])] => Vector[(String, Array[Byte])]
  ): RunFixture = replaceData(e, f(dataFiles(e)), rehash)

  /** CSV cell rows of a layout's part files mapped by `f` (per part file, header excluded). */
  def mapCsv(layout: String, rehash: Boolean = true)(
      f: (String, Vector[Vector[String]]) => Vector[Vector[String]]
  ): RunFixture = {
    val l = NeptuneCsv.layoutFor(layout).get
    mapData(csvEntry(layout), rehash)(_.map((n, b) => n -> csvBytes(l, f(n, cellsOf(b).tail))))
  }

  /** JSON lines of an entry's part files mapped by `f` (per part file). */
  def mapJsonl(name: String, rehash: Boolean = true)(
      f: (String, Vector[String]) => Vector[String]
  ): RunFixture =
    mapData(jsonlEntry(name), rehash)(_.map((n, b) => n -> jsonlBytes(f(n, linesOf(b)))))

  def mapLoad(f: LoadManifest => LoadManifest): RunFixture =
    copy(files = files.updated(LoadName, bytes(writeJson(f(load)))))

  def mapRun(f: SparkRunManifest => SparkRunManifest): RunFixture =
    copy(files = files.updated(runRel, bytes(writeJson(f(run)))))

  def withFile(rel: String, b: Array[Byte]): RunFixture = copy(files = files.updated(rel, b))

  /** The same run filed under another snapshot (load manifest provenance and location). */
  def relabel(newSnapshot: String): RunFixture =
    mapLoad(m => m.copy(provenance = m.provenance.copy(sourceVersion = newSnapshot)))
      .copy(snapshot = newSnapshot)

  /** Puts every file of the run folder into the fake object store, under the run location. */
  def seed(f: TestKit.Fakes): Unit = {
    val root = location.root
    files.foreach((rel, b) => f.objects.seed(root.bucket, root.key + rel, b))
  }
}

/** A Hadoop enrichment export as the loader's `enrichmentSource` sees it. */
final case class EnrichmentSource(folder: ObjectKey, files: Map[String, Array[Byte]]) {
  def seed(f: TestKit.Fakes): Unit =
    files.foreach((n, b) => f.objects.seed(folder.bucket, folder.key + n, b))
}

/** The Spark export of the P7 fixture, with the Parquet records Spark wrote for the same run. */
final case class SparkExport(
    run: RunFixture,
    enrichment: EnrichmentSource,
    hadoop: HadoopRunInput,
    resolution: ResolutionRunInput,
    parquet: Map[String, Vector[String]],
    fixture: InputFixture
) {
  def inputs: LoadInputs = LoadInputs(Some(TestKit.HashEmbedder), Some(enrichment.folder))
  def noEmbedder: LoadInputs = LoadInputs(None, Some(enrichment.folder))

  /** Fresh fakes holding the run folder (with Spark's own markers) and the enrichment export. */
  def seeded(r: RunFixture = run): TestKit.Fakes = {
    val f = TestKit.fakes()
    r.seed(f)
    enrichment.seed(f)
    f
  }

  def records[T](table: String)(using ScholarPickler.ReadWriter[T], Validator[T]): Vector[T] =
    parquet.getOrElse(table, sys.error(s"no Parquet table $table")).map(P7Kit.readJson[T])
}

/** The real sample run (storage fixture) as a `RunFixture`, and its enrichment source. */
object RealSample {
  def run: RunFixture = RunFixture(TestKit.RunId, TestKit.Snapshot, TestKit.realFiles)
  def enrichment: EnrichmentSource =
    EnrichmentSource(TestKit.enrichmentSource, TestKit.enrichmentFiles)
  def inputs: LoadInputs = LoadInputs(Some(TestKit.HashEmbedder), Some(TestKit.enrichmentSource))
}

/** Runs the Spark export of `P7Kit.fixture` once per test JVM and caches it as bytes (the bytes do
  * not depend on the Spark session that produced them).
  */
object P7Export {

  /** Parquet tables read back for the ID comparisons. */
  val ParquetTables: Vector[String] = Vector(
    "researchers",
    "works",
    "venues",
    "institutions",
    "topics",
    "authored",
    "published-in",
    "coauthor-edges",
    "edge-support",
    "affiliation-edges",
    "work-topic-links",
    "semantic-summaries"
  )

  private var cached: Option[SparkExport] = None

  def get(s: SparkSuite): SparkExport = synchronized {
    cached.getOrElse {
      val e = build(s)
      cached = Some(e)
      e
    }
  }

  private def sparkConfig(s: SparkSuite, f: InputFixture, dir: Path): Path = {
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
         |      { sourceId = "${f.node("A")}", targetId = "${f.node("D")}" }
         |    ]
         |  }
         |  partitions { graph = 4, output = 2, shuffle = 4 }
         |  checkpointDir = "${s.tempDir("p7wo06-checkpoints")}"
         |  maxRepresentativeWorkIds = 20
         |  maxTeamSize = 100
         |  driverRowLimit = 1000
         |}
         |""".stripMargin,
      UTF_8
    )
    p
  }

  private def build(s: SparkSuite): SparkExport = {
    val f = P7Kit.fixture
    val (h, r) = f.write(s.tempDir("p7wo06-input"))
    // File the Hadoop run under an orderable snapshot (the fixture writes snapshot-fixture).
    val hm = Paths.get(h.runDir, "_run-manifest.json")
    val js = ujson.read(Files.readString(hm, UTF_8))
    js("datasetSnapshot") = P7Kit.FixtureSnapshot
    Files.writeString(hm, ujson.write(js), UTF_8)
    val dir = s.tempDir("p7wo06-run")
    val runDir = AnalyticsRunner
      .execute(
        s.spark,
        Map(
          "--hadoop-run-dir" -> h.runDir,
          "--hadoop-format" -> "jsonl",
          "--resolution-run-dir" -> r.runDir,
          "--config" -> Paths
            .get(getClass.getResource("/config/local-sample-application.conf").toURI)
            .toString,
          "--spark-config" -> sparkConfig(s, f, dir).toString,
          "--output-root" -> dir.resolve("out").toString
        )
      )
      .fold(why => throw new IllegalStateException(s"Spark run failed: $why"), identity)
    val runId = Paths.get(runDir).getFileName.toString
    val run = RunFixture(runId, P7Kit.FixtureSnapshot, P7Kit.filesUnder(Paths.get(runDir)))
    val parquet = ParquetTables.map { t =>
      val outs = run.run.outputs.filter(o => o.name == t && o.format == OutputFormat.PARQUET)
      require(outs.nonEmpty, s"no PARQUET output $t")
      t -> outs.flatMap(o =>
        ParquetExport.readJson(s.spark, o.path, o.partitionColumns).collect().toVector
      )
    }.toMap
    val hadoopRun = Paths.get(h.runDir).getFileName.toString
    val src = ObjectKey
      .of(
        TestKit.Storage.rawBucket,
        s"emr-output/hadoop/${P7Kit.FixtureSnapshot}/$hadoopRun/enrichment/"
      )
      .fold(e => sys.error(e.message), identity)
    val enrichment = EnrichmentSource(src, P7Kit.filesUnder(Paths.get(h.runDir, "enrichment")))
    SparkExport(run, enrichment, h, r, parquet, f)
  }
}
