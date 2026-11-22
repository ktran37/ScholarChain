package org.scholarchain.storage.load

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, Paths}
import java.security.MessageDigest
import java.time.Instant

import scala.jdk.CollectionConverters.*

import org.scholarchain.core.*
import org.scholarchain.core.config.{S3VectorsIndexes, StorageConfig}
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.*
import org.scholarchain.storage.fake.*

/** Test configuration, fakes and the real sample run. Names here are TEST values passed in the way
  * the composition root passes configured ones; no production name is a literal anywhere.
  */
object TestKit {

  val Storage: StorageConfig = StorageConfig("test-raw", "test-curated", "test-graph", "test-rag")
  val VectorBucket: String = "test-vectors"
  val IndexNames: S3VectorsIndexes =
    S3VectorsIndexes(
      "test-researchers",
      "test-communities",
      "test-abstracts",
      "test-paths",
      "test-topics"
    )
  val Dimension: Int = 8
  val RoleArn: String = "arn:aws:iam::123456789012:role/test-neptune-loader"
  val EmbeddingModel: String = "test-embedding-model-v1"
  val LoaderId: String = "test-loader-1"
  val Now: Instant = Instant.parse("2026-11-12T00:00:00Z")

  val Names: TableNames =
    TableNames
      .of(Tables.all.map(t => t.id -> s"test-${t.id}").toMap)
      .fold(e => sys.error(e.message), identity)

  def physical(t: TableSchema): String = Names.of(t).fold(e => sys.error(e.message), identity)

  def settings(retry: RetryPolicy = RetryPolicy.Default, now: Instant = Now): LoadSettings =
    LoadSettings(
      storage = Storage,
      region = "us-east-1",
      neptuneLoaderRoleArn = RoleArn,
      tables = Names,
      vectorBucket = VectorBucket,
      vectorIndexNames = IndexNames,
      vectorDimension = Dimension,
      vectorMetric = DistanceMetric.COSINE,
      embeddingModel = EmbeddingModel,
      loaderId = LoaderId,
      clock = () => now,
      retry = retry
    )

  val Specs: Vector[VectorIndexSpec] =
    VectorIndexes
      .definitions(Dimension, DistanceMetric.COSINE)
      .fold(e => sys.error(e.message), identity)

  final class RecordingSleeper extends Sleeper {
    var slept: Vector[Long] = Vector.empty
    def sleep(millis: Long): Unit = slept :+= millis
  }

  /** A deterministic stand-in for Phase 8 embeddings: 8 values from the text's SHA-256. NOT a real
    * embedding; only for storage contract tests.
    */
  final class HashEmbedderOf(val modelId: String) extends Embedder {
    val dimension: Int = Dimension
    def embed(text: String): Either[EmbedError, Vector[Float]] = {
      val d = MessageDigest
        .getInstance("SHA-256")
        .digest((modelId + "\u0000" + text).getBytes(StandardCharsets.UTF_8))
      Right(Vector.tabulate(Dimension)(i => (d(i).toFloat + 129f) / 256f))
    }
  }

  /** The stand-in embedder of the configured model. */
  val HashEmbedder: Embedder = new HashEmbedderOf(EmbeddingModel)

  /** A deterministic stand-in embedder of any dimension (SHA-256 in counter mode over the model,
    * the text and the block number), counting its calls. NOT a real embedding; only for storage
    * tests (the P8-WO-01 synthetic run uses it at the Titan Text Embeddings V2 size, 1,024).
    */
  class WideHashEmbedder(val modelId: String, val dimension: Int) extends Embedder {
    var calls: Int = 0
    def embed(text: String): Either[EmbedError, Vector[Float]] = {
      calls += 1
      val md = MessageDigest.getInstance("SHA-256")
      val seed = (modelId + "\u0000" + text).getBytes(StandardCharsets.UTF_8)
      val out = new Array[Float](dimension)
      var block = 0
      var i = 0
      while (i < dimension) {
        md.reset(); md.update(seed); md.update(BigInt(block).toByteArray)
        val d = md.digest()
        var j = 0
        while (j < d.length && i < dimension) {
          out(i) = (d(j).toFloat + 129f) / 256f; i += 1; j += 1
        }
        block += 1
      }
      Right(out.toVector)
    }
  }

  /** A test-only stand-in for rag-engineer's `DocumentRenderer`: a fixed, versioned template that
    * states the summary's facts in key order (`stand-in-template/1`). NOT rag's templates; it
    * exists so storage tests exercise the renderer port and the `semantic-context-v1` document.
    */
  final class StandInRenderer(val templateVersion: Int = 1) extends DocumentRenderer {
    var calls: Int = 0
    def render(s: SemanticSummary): Either[RenderError, EmbeddingDocument] = {
      calls += 1
      val stated = s.facts.map(f => s"${f.key}: ${f.value}").mkString("; ")
      Right(
        EmbeddingDocument.of(
          s.summaryId,
          "stand-in-template",
          templateVersion,
          s"${s.kind} ${s.subjectIds.mkString(",")} (stand-in template v$templateVersion). $stated."
        )
      )
    }
  }

  final case class Fakes(
      objects: InMemoryObjectStore,
      tables: InMemoryKeyValueStore,
      graph: RecordingGraphBulkLoader,
      vectors: InMemoryVectorIndex
  ) {
    def ports: LoadPorts = LoadPorts(objects, tables, graph, vectors)
    def mutations: Int =
      objects.mutations + tables.mutations + graph.requests.size + vectors.mutations
  }

  def schemas: Map[String, TableSchema] = Tables.all.map(t => physical(t) -> t).toMap

  def fakes(): Fakes = {
    val indexes =
      Specs.map(s => VectorIndexes.physicalName(s.id, IndexNames).toOption.get -> s).toMap
    val objects = new InMemoryObjectStore
    Fakes(
      objects,
      new InMemoryKeyValueStore(schemas),
      new RecordingGraphBulkLoader(objects),
      new InMemoryVectorIndex(indexes)
    )
  }

  // ---- the real sample run -------------------------------------------------------------------

  val RunId: String = "run-9e35908d2405e70f02d7e11b7fb56137"
  val Snapshot: String = "snapshot-2026-11-05"
  val HadoopRunId: String = "run-b0a79192d40ed5333bdd078e11be8650"

  private def resource(path: String): Path = Paths.get(getClass.getResource(path).toURI)

  /** Every fixture file of the real run: relative path to bytes (manifests, part files, _SUCCESS).
    */
  lazy val realFiles: Map[String, Array[Byte]] = {
    val root = resource(s"/fixtures/p7-wo-02b/$RunId")
    Files
      .walk(root)
      .iterator()
      .asScala
      .filter(Files.isRegularFile(_))
      .map { p =>
        root.relativize(p).toString.replace('\\', '/') -> Files.readAllBytes(p)
      }
      .toMap
  }

  /** The Hadoop enrichment export (2 SequenceFile parts). */
  lazy val enrichmentFiles: Map[String, Array[Byte]] = {
    val root = resource(s"/fixtures/hadoop/$Snapshot/$HadoopRunId/enrichment")
    Files
      .list(root)
      .iterator()
      .asScala
      .map(p => p.getFileName.toString -> Files.readAllBytes(p))
      .toMap
  }

  val location: RunLocation = {
    val root = S3Layout.sparkRun(Storage, Snapshot, RunId).fold(e => sys.error(e.message), identity)
    RunLocation(root, RunId, Snapshot)
  }

  /** Where the tests put the Hadoop export before it is curated (an EMR output folder). */
  val enrichmentSource: ObjectKey =
    ObjectKey
      .of(Storage.rawBucket, s"emr-output/hadoop/$Snapshot/$HadoopRunId/enrichment/")
      .toOption
      .get

  def text(b: Array[Byte]): String = new String(b, StandardCharsets.UTF_8)
  def bytes(s: String): Array[Byte] = s.getBytes(StandardCharsets.UTF_8)

  def loadManifest(files: Map[String, Array[Byte]] = realFiles): LoadManifest =
    Contracts
      .read[LoadManifest](text(files("_load-manifest.json")))
      .fold(vs => sys.error(vs.mkString("; ")), identity)

  /** Seeds `files` under the run folder and adds Spark's hidden `.crc` markers next to every part
    * file and `_SUCCESS` (the resource copy leaves hidden files out).
    */
  def seed(
      f: Fakes,
      files: Map[String, Array[Byte]] = realFiles,
      withEnrichmentSource: Boolean = false
  ): Unit = {
    files.foreach { (rel, b) =>
      f.objects.seed(location.root.bucket, location.root.key + rel, b)
      val slash = rel.lastIndexOf('/')
      if (slash > 0) {
        val (dir, name) = (rel.substring(0, slash + 1), rel.substring(slash + 1))
        f.objects.seed(
          location.root.bucket,
          location.root.key + dir + "." + name + ".crc",
          Array[Byte](1, 2, 3, 4, 5, 6, 7, 8)
        )
      }
    }
    if (withEnrichmentSource)
      enrichmentFiles.foreach { (n, b) =>
        f.objects.seed(enrichmentSource.bucket, enrichmentSource.key + n, b)
        f.objects.seed(
          enrichmentSource.bucket,
          enrichmentSource.key + "." + n + ".crc",
          Array[Byte](1)
        )
      }
  }

  /** The folder (relative to the run) of an entry. */
  def folderOf(e: LoadEntry): String = RunFiles.relativeToRun(e.paths.head, RunId, "t").toOption.get

  private def rows(e: LoadEntry, b: Array[Byte]): Long =
    if (e.format == OutputFormat.CSV)
      NeptuneCsv.parse(text(b)).fold(v => sys.error(v.toString), _.size - 1L)
    else text(b).split("\n", -1).count(_.nonEmpty).toLong

  /** Replaces the data files of the entries named in `changes` (relative part name to new bytes; an
    * absent name is removed) and rewrites the load manifest with the recomputed content hash and
    * record count of every changed entry, so the deeper checks are reachable. Every other file is
    * unchanged.
    */
  def rewrite(
      changes: Map[(LoadTarget, String, OutputFormat), Map[String, Array[Byte]]],
      base: Map[String, Array[Byte]] = realFiles
  ): Map[String, Array[Byte]] = {
    val m = loadManifest(base)
    val updatedFiles = changes.foldLeft(base) { case (acc, ((t, n, fmt), parts)) =>
      val e = m.entries.find(x => x.target == t && x.name == n && x.format == fmt).get
      val dir = folderOf(e) + "/"
      acc.filterNot((k, _) => k.startsWith(dir) && !k.endsWith("_SUCCESS")) ++ parts.map((p, b) =>
        (dir + p) -> b
      )
    }
    val entries = m.entries.map { e =>
      changes.get((e.target, e.name, e.format)) match {
        case None        => e
        case Some(parts) =>
          val hashed = parts.toVector.map((p, b) => (p, RunFiles.sha256(b)))
          val h =
            if (hashed.isEmpty) Hashing.textHash("") else ContentHash.ofFiles(hashed).toOption.get
          e.copy(contentHash = h, recordCount = parts.values.map(rows(e, _)).sum)
      }
    }
    val json =
      Contracts.write(m.copy(entries = entries)).fold(vs => sys.error(vs.mkString("; ")), identity)
    updatedFiles.updated("_load-manifest.json", bytes(json))
  }

  def entryFile(
      target: LoadTarget,
      name: String,
      format: OutputFormat,
      files: Map[String, Array[Byte]] = realFiles
  ): String = {
    val e = loadManifest(files).entries
      .find(x => x.target == target && x.name == name && x.format == format)
      .get
    val dir = folderOf(e) + "/"
    text(files.collectFirst {
      case (k, b) if k.startsWith(dir) && !k.endsWith("_SUCCESS") => b
    }.get)
  }

  def neptune(name: String, files: Map[String, Array[Byte]] = realFiles): String =
    entryFile(LoadTarget.NEPTUNE, name, OutputFormat.CSV, files)

  def jsonl(name: String, files: Map[String, Array[Byte]] = realFiles): String = {
    val e = loadManifest(files).entries
      .find(x => x.name == name && x.format == OutputFormat.JSON_LINES)
      .get
    entryFile(e.target, name, OutputFormat.JSON_LINES, files)
  }

  def csvKey(name: String): (LoadTarget, String, OutputFormat) =
    (LoadTarget.NEPTUNE, name, OutputFormat.CSV)
  def dynamoKey(name: String): (LoadTarget, String, OutputFormat) =
    (LoadTarget.DYNAMODB, name, OutputFormat.JSON_LINES)

  /** Header and data lines of a CSV text with no quoted line breaks (true for the sample). */
  def csvLines(s: String): (String, Vector[String]) = {
    val ls = s.split("\n").toVector
    (ls.head, ls.tail)
  }

  def csvText(header: String, rows: Vector[String]): Array[Byte] = bytes(
    (header +: rows).mkString("", "\n", "\n")
  )

  /** A loader over the fakes. Its log lines (P15-WO-48 `neptune_load_failed`) are dropped unless
    * `events` is given; `NeptuneFailureSpec` records them.
    */
  def loader(
      f: Fakes,
      s: LoadSettings = settings(),
      sleeper: Sleeper = new RecordingSleeper,
      events: LoadEvents = LoadEvents.none
  ): RunLoader =
    new RunLoader(f.ports, s, sleeper, events)

  /** Everything the real sample needs to complete: the embedder and the Hadoop export to curate. */
  val fullInputs: LoadInputs =
    LoadInputs(embedder = Some(HashEmbedder), enrichmentSource = Some(enrichmentSource))

  /** A fresh set of fakes seeded with `files` and the enrichment source. */
  def seeded(files: Map[String, Array[Byte]] = realFiles): Fakes = {
    val f = fakes()
    seed(f, files, withEnrichmentSource = true)
    f
  }

  /** The run manifest of `files`, changed by `change`, written back (valid core JSON). */
  def withRunManifest(
      change: SparkRunManifest => SparkRunManifest,
      files: Map[String, Array[Byte]] = realFiles
  ): Map[String, Array[Byte]] = {
    val run = Contracts
      .read[SparkRunManifest](text(files("_run-manifest.json")))
      .fold(vs => sys.error(vs.mkString("; ")), identity)
    val json = Contracts.write(change(run)).fold(vs => sys.error(vs.mkString("; ")), identity)
    files.updated("_run-manifest.json", bytes(json))
  }

  /** The sample as an older Spark run left it (the repair-02 run): the same run ID and rules, no
    * invariant failure, but the loader-edges MENTION_MAPPING invariant without the Work-position
    * author-ID check (the text the P7-WO-02 r2 manifest recorded).
    */
  def withoutWorkPositionCheck(
      files: Map[String, Array[Byte]] = realFiles
  ): Map[String, Array[Byte]] =
    withRunManifest(
      r =>
        r.copy(invariantsChecked =
          r.invariantsChecked.map(c =>
            c.copy(invariant =
              c.invariant.replace(
                "joinDecisionIds are that link's ACCEPTED decisions, and that Work position carries " +
                  "externalIds(source) == sourceAuthorId",
                "and joinDecisionIds are that link's ACCEPTED decisions"
              )
            )
          )
        ),
      files
    )

  /** Seeds the ArtifactRegistry active-run pointer (as an earlier activation would have left it).
    */
  def seedActive(f: Fakes, runId: String, sourceVersion: String, version: Long = 1): Unit =
    f.tables.seed(
      physical(Tables.ArtifactRegistry),
      Item(
        Map(
          "artifactType" -> AttributeValue.S(Tables.ActiveType),
          "artifactId" -> AttributeValue.S(Tables.ActiveSparkRun),
          Tables.RunIdAttr -> AttributeValue.S(runId),
          Tables.SourceVersionAttr -> AttributeValue.S(sourceVersion),
          Tables.Version -> AttributeValue.num(version)
        )
      )
    )

  /** Seeds the graph-writer item: the high-water mark and, when `lease` is given, a lease
    * `(owner, run, expires epoch second)`.
    */
  def seedGraphWriter(
      f: Fakes,
      highWaterRunId: String,
      highWaterSourceVersion: String,
      lease: Option[(String, String, Long)] = None,
      version: Long = 1
  ): Unit =
    f.tables.seed(
      physical(Tables.ArtifactRegistry),
      Item(
        Map(
          "artifactType" -> AttributeValue.S(Tables.GraphWriterType),
          "artifactId" -> AttributeValue.S(Tables.GraphWriterNeptune),
          Tables.Version -> AttributeValue.num(version),
          Tables.HighWaterRunIdAttr -> AttributeValue.S(highWaterRunId),
          Tables.HighWaterSourceVersionAttr -> AttributeValue.S(highWaterSourceVersion)
        ) ++ lease.toVector.flatMap((o, r, x) =>
          Vector(
            Tables.LeaseOwnerAttr -> AttributeValue.S(o),
            Tables.LeaseRunIdAttr -> AttributeValue.S(r),
            Tables.LeaseExpiresAtAttr -> AttributeValue.num(x)
          )
        )
      )
    )

  private def registryItem(f: Fakes, tpe: String, id: String): Option[Item] =
    f.tables
      .items(physical(Tables.ArtifactRegistry))
      .find(i => i.string("artifactType").contains(tpe) && i.string("artifactId").contains(id))

  /** The `spark-run-load` records (one per registered run). */
  def loadRecords(f: Fakes): Vector[Item] =
    f.tables
      .items(physical(Tables.ArtifactRegistry))
      .filter(_.string("artifactType").contains(Tables.SparkRunLoadType))

  /** The active-run pointer, when written. */
  def activeItem(f: Fakes): Option[Item] = registryItem(f, Tables.ActiveType, Tables.ActiveSparkRun)

  /** The graph-writer item, when written. */
  def graphWriterItem(f: Fakes): Option[Item] =
    registryItem(f, Tables.GraphWriterType, Tables.GraphWriterNeptune)

  /** A `KeyValueStore` that wraps another and fails some calls with a transient error before they
    * reach it (`failBefore`), or applies the call and then reports a transient error as if the
    * response were lost (`loseResponse`). Both predicates see the operation, the table and, for a
    * put, the item.
    */
  final class FlakyTables(inner: KeyValueStore) extends KeyValueStore {
    var failBefore: (String, String, Option[Item]) => Boolean = (_, _, _) => false
    var loseResponse: (String, String, Option[Item]) => Boolean = (_, _, _) => false
    var failed: Int = 0
    private def transient[A](op: String): Either[StorageError, A] = {
      failed += 1; Left(StorageError.Transient(op, "503"))
    }

    def put(
        table: String,
        item: Item,
        condition: PutCondition
    ): Either[StorageError, ItemPutOutcome] =
      if (failBefore("put", table, Some(item))) transient("put")
      else {
        val r = inner.put(table, item, condition)
        if (r.isRight && loseResponse("put", table, Some(item))) transient("put") else r
      }
    def get(table: String, key: ItemKey): Either[StorageError, Option[Item]] =
      if (failBefore("get", table, None)) transient("get") else inner.get(table, key)
    def batchGet(table: String, keys: Vector[ItemKey]): Either[StorageError, BatchGetResult] =
      inner.batchGet(table, keys)
    def batchPut(table: String, items: Vector[Item]): Either[StorageError, BatchPutResult] =
      inner.batchPut(table, items)
    def query(
        table: String,
        partition: (String, AttributeValue),
        sortPrefix: Option[String],
        limit: Int,
        startAfter: Option[ItemKey]
    ): Either[StorageError, QueryPage] =
      inner.query(table, partition, sortPrefix, limit, startAfter)
  }

  /** An embedder that counts its calls (round 11 N4). */
  final class CountingEmbedder extends Embedder {
    var calls: Int = 0
    val modelId: String = EmbeddingModel
    val dimension: Int = Dimension
    def embed(text: String): Either[EmbedError, Vector[Float]] = {
      calls += 1
      HashEmbedder.embed(text)
    }
  }

  /** The RunLedger item of one step of the sample run, when present. */
  def ledgerItem(f: Fakes, step: String): Option[Item] =
    f.tables
      .items(physical(Tables.RunLedger))
      .find(i => i.string("runId").contains(RunId) && i.string("step").contains(step))

  def entry(r: LoadReport, target: LoadTarget, name: String, format: OutputFormat): EntryReport =
    r.entries
      .find(e => e.target == target.toString && e.name == name && e.format == format.toString)
      .get
}
