package org.scholarchain.spark

import java.security.MessageDigest

import scala.compiletime.{constValueTuple, summonAll}
import scala.deriving.Mirror

import org.apache.hadoop.conf.Configuration
import org.apache.hadoop.fs.{FileSystem, Path}
import org.apache.spark.rdd.RDD
import org.apache.spark.sql.{Column, DataFrame, Encoders, SaveMode, SparkSession}
import org.apache.spark.sql.functions.{col, concat_ws, lit, struct, to_json}
import org.apache.spark.sql.types.*
import org.scholarchain.core.*

/** The Spark SQL type of a core contract field. Instances are explicit: primitives, `Option`,
  * `Vector`, `Map[String, V]`, every enum used by an exported contract (as its wire string), and
  * every nested record (`SparkType.product`, derived one level deep from the case class fields, in
  * declaration order, so the field names and order equal the JSON written by `Contracts.write`).
  *
  * Mapping: `String` to `StringType`; `Int` to `IntegerType`; `Long` to `LongType`; `Double` to
  * `DoubleType`; `Boolean` to `BooleanType`; an enum to `StringType`; `Option[A]` to the type of
  * `A`, nullable; `Vector[A]` to `ArrayType`; `Map[String, V]` to `MapType(StringType, V)`; a
  * record to a `StructType`. Nothing is inferred from data.
  */
trait SparkType[T] {
  def dataType: DataType
  def nullable: Boolean = false
}

object SparkType {

  def of[T](t: DataType, isNullable: Boolean = false): SparkType[T] = new SparkType[T] {
    val dataType: DataType = t
    override val nullable: Boolean = isNullable
  }

  given SparkType[String] = of(StringType)
  given SparkType[Int] = of(IntegerType)
  given SparkType[Long] = of(LongType)
  given SparkType[Double] = of(DoubleType)
  given SparkType[Boolean] = of(BooleanType)
  given option[A](using a: SparkType[A]): SparkType[Option[A]] = of(a.dataType, true)
  given vector[A](using a: SparkType[A]): SparkType[Vector[A]] = of(
    ArrayType(a.dataType, a.nullable)
  )
  given map[V](using v: SparkType[V]): SparkType[Map[String, V]] = of(
    MapType(StringType, v.dataType, v.nullable)
  )

  // enums of exported contracts: their wire value is a string
  given SparkType[SourceType] = of(StringType)
  given SparkType[LinkStatus] = of(StringType)
  given SparkType[GraphEdgeType] = of(StringType)
  given SparkType[ResearcherResolutionStatus] = of(StringType)
  given SparkType[PathStatus] = of(StringType)
  given SparkType[SummaryKind] = of(StringType)
  given SparkType[FactValueType] = of(StringType)
  given SparkType[DropCategory] = of(StringType)
  given SparkType[AffiliationBasis] = of(StringType)

  /** A record: one level, the fields' instances summoned by implicit search (no deep inlining). */
  inline def product[T](using m: Mirror.ProductOf[T]): SparkType[T] = of(struct[T])

  inline def struct[T](using m: Mirror.ProductOf[T]): StructType = {
    val labels = constValueTuple[m.MirroredElemLabels].toList.asInstanceOf[List[String]]
    val types =
      summonAll[Tuple.Map[m.MirroredElemTypes, SparkType]].toList.asInstanceOf[List[SparkType[?]]]
    StructType(labels.zip(types).map((name, t) => StructField(name, t.dataType, t.nullable)))
  }

  // nested records of exported contracts
  given SparkType[TimeWindow] = product[TimeWindow]
  given SparkType[Provenance] = product[Provenance]
  given SparkType[AuthorMention] = product[AuthorMention]
  given SparkType[AlgorithmParameters] = product[AlgorithmParameters]
  given SparkType[PathHop] = product[PathHop]
  given SparkType[SummaryFact] = product[SummaryFact]
  given SparkType[WindowFeatureValues] = product[WindowFeatureValues]
}

/** The explicit schema of an exported contract (see `SparkType`). */
object SparkSchema {
  inline def structOf[T](using m: Mirror.ProductOf[T]): StructType = SparkType.struct[T]
}

/** One exported table: its name, core contract, partition columns and the canonical JSON of each
  * record (written by `Contracts.write`, so every record is validated on the way out).
  */
final case class TableSpec(
    name: String,
    schemaVersion: String,
    schema: StructType,
    partitionColumns: Vector[String],
    partitionValues: Vector[Column],
    json: RDD[String],
    format: OutputFormat = OutputFormat.PARQUET
)

/** The result of writing one table. */
final case class WrittenTable(
    spec: TableSpec,
    path: String,
    recordCount: Long,
    files: Vector[(String, String)],
    contentHash: String,
    recordDigest: String
)

/** Job 11: partitioned Parquet export through explicit schemas.
  *
  * Each record goes core record, then `Contracts.write` (canonical JSON), then a Spark row through
  * `spark.read.schema(<derived schema>).option("mode", "FAILFAST").json(...)`, so a record that
  * does not match its schema fails the run instead of becoming a null. Partition columns are added
  * as derived string columns (`window_label` = `TimeWindow.label`, for example). Rows are
  * repartitioned by the partition columns (or hash of the JSON for an unpartitioned table) into
  * `partitions.output` tasks and sorted inside each task by the partition columns and the canonical
  * JSON, then written with `SaveMode.ErrorIfExists` (nothing is overwritten).
  *
  * Determinism: Spark names part files with a per-write job UUID. After a successful write every
  * `part-NNNNN-<uuid>[.-]cNNN.<ext>` file (Spark uses `.` before `cNNN` in partitioned and `-` in
  * unpartitioned writes) is renamed to `part-NNNNN[.-]cNNN.<ext>` (inside this run's own new output
  * directory, before `_SUCCESS` of the run), so the same inputs and configuration give the same
  * relative file names and the same `ContentHash.ofFiles`.
  */
object ParquetExport {

  val Job = "export"

  val WindowLabel = "window_label"
  val WindowPair = "window_pair"
  val Kind = "summary_kind"

  def windowLabel(c: String): Column =
    concat_ws("-", col(s"$c.startYear").cast(StringType), col(s"$c.endYear").cast(StringType))

  def write(
      spark: SparkSession,
      spec: TableSpec,
      root: String,
      files: Int,
      ledger: Ledger
  ): WrittenTable = {
    val path = s"${root.stripSuffix("/")}/${spec.name}"
    val ds = spark.createDataset(spec.json)(Encoders.STRING)
    val rows = spark.read.schema(spec.schema).option("mode", "FAILFAST").json(ds)
    val sortKey = "_canonical_json"
    val withKeys = spec.partitionColumns
      .zip(spec.partitionValues)
      .foldLeft(
        rows.withColumn(
          sortKey,
          to_json(
            struct(spec.schema.fieldNames.map(col).toIndexedSeq*),
            Map("ignoreNullFields" -> "false")
          )
        )
      ) { case (df, (name, value)) =>
        df.withColumn(name, value)
      }
    val partitioned =
      if (spec.partitionColumns.isEmpty) withKeys.repartition(files, col(sortKey))
      else withKeys.repartition(files, spec.partitionColumns.map(col)*)
    val sorted = partitioned
      .sortWithinPartitions((spec.partitionColumns :+ sortKey).map(col)*)
      .drop(sortKey)
    val writer = sorted.write.mode(SaveMode.ErrorIfExists)
    (if (spec.partitionColumns.isEmpty) writer else writer.partitionBy(spec.partitionColumns*))
      .parquet(path)
    val fs = new Path(path).getFileSystem(spark.sparkContext.hadoopConfiguration)
    renameParts(fs, new Path(path))
    val listed = dataFiles(fs, new Path(path))
    val recordCount =
      if (listed.isEmpty) 0L
      else ledger.count(Job, spark.read.parquet(path).rdd, s"rows read back from ${spec.name}")
    val hashed = listed.map((rel, p) => (rel, sha256(fs, p)))
    // An empty table has no data file; its content hash is the hash of the empty string.
    val content =
      if (hashed.isEmpty) Hashing.textHash("")
      else
        ContentHash.ofFiles(hashed).fold(v => throw new IllegalStateException(v.message), identity)
    // The records read back from Parquet must be exactly the records written.
    val written =
      RecordDigest.of(Job, ledger, spec.json, s"record digest of ${spec.name} before writing")
    val readBack = RecordDigest.of(
      Job,
      ledger,
      readJson(spark, path, spec.partitionColumns),
      s"record digest of ${spec.name} read back"
    )
    ledger.invariantValue(
      Job,
      s"Parquet round trip preserves every record of ${spec.name}",
      if (written == readBack) 0L else 1L,
      Vector(spec.name)
    )
    WrittenTable(spec, path, recordCount, hashed, content, readBack)
  }

  private val PartName =
    "^part-(\\d+)-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}([.-]c[0-9]+\\..*)$".r

  /** Renames Spark's UUID part names to deterministic names, recursively. */
  def renameParts(fs: FileSystem, dir: Path): Unit =
    fs.listStatus(dir).foreach { s =>
      val name = s.getPath.getName
      if (s.isDirectory) renameParts(fs, s.getPath)
      else
        name match {
          case PartName(n, ext) =>
            val target = new Path(s.getPath.getParent, s"part-$n$ext")
            if (fs.exists(target))
              throw new IllegalStateException(s"$target exists; not overwriting")
            if (!fs.rename(s.getPath, target))
              throw new IllegalStateException(s"rename of ${s.getPath} failed")
          case _ => ()
        }
    }

  /** Data files below `dir` as (relative `/`-separated name, path), names starting with `_` or `.`
    * left out (`ContentHash` rule), sorted.
    */
  def dataFiles(fs: FileSystem, dir: Path): Vector[(String, Path)] = {
    def walk(d: Path, prefix: String): Vector[(String, Path)] =
      fs.listStatus(d).toVector.flatMap { s =>
        val name = s.getPath.getName
        if (name.startsWith("_") || name.startsWith(".")) Vector.empty
        else if (s.isDirectory) walk(s.getPath, s"$prefix$name/")
        else Vector((s"$prefix$name", s.getPath))
      }
    walk(dir, "").sortBy(_._1)
  }

  def sha256(fs: FileSystem, p: Path): String = {
    val md = MessageDigest.getInstance("SHA-256")
    val in = fs.open(p)
    try {
      val buf = new Array[Byte](1 << 16)
      var n = in.read(buf)
      while (n >= 0) {
        if (n > 0) md.update(buf, 0, n)
        n = in.read(buf)
      }
    } finally in.close()
    "sha256:" + Hashing.hex(md.digest())
  }

  /** Reads any written table back as JSON, one record per element: a Parquet table as canonical
    * JSON with the partition columns dropped; a JSON-lines table (pass-through, loader export) line
    * by line, unchanged; a Neptune CSV table (every data file `*.csv`) as one JSON object per data
    * record, header cell to value, the header record of each part file left out
    * (`LoaderExport.csvRecords`). (Round-trip tests, and any consumer that wants core records:
    * `Contracts.read` each line of a Parquet or JSON-lines table).
    */
  def readJson(spark: SparkSession, path: String, partitionColumns: Vector[String]): RDD[String] = {
    val fs = new Path(path).getFileSystem(spark.sparkContext.hadoopConfiguration)
    val files = dataFiles(fs, new Path(path))
    if (files.isEmpty) return spark.sparkContext.emptyRDD[String]
    if (files.forall(_._1.endsWith(LoaderExport.CsvSuffix)))
      return LoaderExport
        .csvRecords(spark, files.map(_._2.toString))
        .map((header, cells) => ujson.write(ujson.Obj.from(header.zip(cells.map(ujson.Str(_))))))
    // A JSON-lines table (the pass-through tables): its lines are the records, returned unchanged.
    if (!files.forall(_._1.endsWith(".parquet")))
      return spark.sparkContext
        .textFile(files.map(_._2.toString).mkString(","), 1)
        .filter(_.trim.nonEmpty)
    val df: DataFrame = spark.read.parquet(path).drop(partitionColumns*)
    df.select(
      to_json(struct(df.columns.map(col).toIndexedSeq*), Map("ignoreNullFields" -> "false"))
    ).rdd
      .map(_.getString(0))
  }

  // ---- table constructors --------------------------------------------------------------------

  /** `write` must be a non-capturing `Contracts.write[T]` (eta-expanded at the call site), so the
    * task closure carries no codec instance.
    */
  inline def table[T](
      name: String,
      schemaVersion: SchemaVersion,
      rdd: RDD[T],
      partitionColumns: Vector[(String, Column)],
      write: T => Either[Vector[Violation], String]
  )(using m: Mirror.ProductOf[T]): TableSpec =
    TableSpec(
      name,
      schemaVersion.current,
      SparkSchema.structOf[T],
      partitionColumns.map(_._1),
      partitionColumns.map(_._2),
      rdd.map(x =>
        write(x).fold(
          vs => throw new IllegalStateException(s"$name: invalid record: ${Drops.describe(vs)}"),
          identity
        )
      )
    )

  /** Partition by the record's `window` field. */
  def byWindow(field: String = "window"): Vector[(String, Column)] = Vector(
    WindowLabel -> windowLabel(field)
  )

  /** Partition by a window pair `<from>_<to>`. */
  def byWindowPair: Vector[(String, Column)] =
    Vector(WindowPair -> concat_ws("_", windowLabel("fromWindow"), windowLabel("toWindow")))

  /** Partition semantic summaries by kind and window (`none` for an unwindowed kind). */
  def byKindAndWindow: Vector[(String, Column)] = {
    import org.apache.spark.sql.functions.{coalesce, when}
    Vector(
      Kind -> col("kind"),
      WindowLabel -> coalesce(when(col("window").isNotNull, windowLabel("window")), lit("none"))
    )
  }
}

/** Order-independent digest of a table's records (a multiset hash), computed on the executors.
  *
  * Each record is canonicalised (parsed and re-rendered with keys sorted at every level), hashed
  * with SHA-256, and the first 16 bytes are added as two 64-bit words, wrapping. The digest is
  * `msum-v1:<count>:<32 hex>`. It equals for the same multiset of records whatever the order,
  * partitioning, file layout or Parquet footer, so it compares two runs in different JVMs (whose
  * Parquet footers can differ in the order of the column encodings) and checks that a table read
  * back from Parquet holds exactly the records written. It is a checksum, not a cryptographic
  * commitment.
  */
object RecordDigest {

  def canonical(v: ujson.Value): ujson.Value = v match {
    case o: ujson.Obj =>
      ujson.Obj.from(o.value.toVector.sortBy(_._1).map((k, x) => k -> canonical(x)))
    case a: ujson.Arr => ujson.Arr.from(a.value.map(canonical))
    case other        => other
  }

  def words(line: String): (Long, Long) = {
    val d = MessageDigest
      .getInstance("SHA-256")
      .digest(ujson.write(canonical(ujson.read(line))).getBytes("UTF-8"))
    (java.nio.ByteBuffer.wrap(d, 0, 8).getLong, java.nio.ByteBuffer.wrap(d, 8, 8).getLong)
  }

  def of(job: String, ledger: Ledger, lines: RDD[String], purpose: String): String = {
    val (n, a, b) = ledger.reduceOne(
      job,
      lines.map(l => { val (x, y) = words(l); (1L, x, y) }),
      (0L, 0L, 0L),
      purpose
    )((p, q) => (p._1 + q._1, p._2 + q._2, p._3 + q._3))
    f"msum-v1:$n:$a%016x$b%016x"
  }
}

/** One source file of a pass-through table: its partition directory (`task=<TASK>`), the file, and
  * which lines to keep: `None` keeps the whole file (every byte, blank lines included); `Some(p)`
  * keeps the non-blank lines that satisfy `p` (a non-capturing predicate on the original JSON line,
  * terminator removed).
  */
final case class PassThroughSource(
    partitionDir: String,
    file: String,
    keep: Option[String => Boolean]
)

/** The result of copying one pass-through source file (one executor task per file).
  *
  * @param sourceSha256
  *   sha256 of the whole source file's bytes
  * @param keptSha256
  *   sha256 of the concatenated raw bytes of the kept lines, each with its own terminator
  * @param keptAll
  *   whether every line was kept (then `keptSha256 == sourceSha256` and the copy is the file)
  */
final case class PassThroughCopy(
    partitionDir: String,
    source: String,
    target: String,
    sourceSha256: String,
    keptSha256: String,
    sourceLines: Long,
    keptRecords: Long,
    keptAll: Boolean
)

/** Pass-through tables (prompt.md Identity rules: "Conflict and unresolved records pass through to
  * separate outputs, unchanged"). Repair R8 (review round 2 finding 2): the copy is BYTE-LEVEL. One
  * executor task per source file streams the file through the Hadoop `FileSystem` API, splits it at
  * `\n` keeping each line's own terminator (`\n` or `\r\n`, or none on a last line), and writes
  * every kept line's raw bytes, in source order, to `<table>/task=<TASK>/part-00000`. Nothing is
  * decoded into a record and re-encoded; the predicate only reads the line (without its terminator)
  * to decide whether to keep it.
  *   - A keep-all table (UNRESOLVED and CONFLICT decisions) is the source file itself, blank lines
  *     and terminators included, so its file sha256 equals the resolver file's sha256.
  *   - A filtered table (non-LINKED links) holds the kept lines byte for byte; blank lines are not
  *     records and are not kept.
  *
  * Invariant (`check`): per file, the sha256 of the written file (read back) equals the sha256 of
  * the kept source bytes (computed while copying); a keep-all copy's sha256 also equals the source
  * file's sha256 read again on the driver; and the NUMBER of non-blank lines read back equals the
  * number of kept records (a count check). The end-to-end byte test in `RepairR8Spec` compares the
  * written bytes with the source bytes directly.
  */
object PassThrough {

  /** @param schemaVersion
    *   the schema version of the records the table copies (the caller decides it from the records,
    *   not from the reader's current version: a byte copy keeps the source's version)
    */
  def spec(
      spark: SparkSession,
      name: String,
      schemaVersion: String,
      sources: Vector[PassThroughSource]
  ): (TableSpec, Vector[PassThroughSource]) = {
    val sc = spark.sparkContext
    val lines = sources.map(s => kept(spark, s)).foldLeft(sc.emptyRDD[String])(_ union _)
    (
      TableSpec(
        name,
        schemaVersion,
        StructType(Nil),
        Vector("task"),
        Vector.empty,
        lines,
        OutputFormat.JSON_LINES
      ),
      sources
    )
  }

  /** The kept records as text (lineage and preflight only; the copy itself is `copyFile`). */
  def kept(spark: SparkSession, s: PassThroughSource): RDD[String] = {
    val keep = s.keep
    spark.sparkContext.textFile(s.file, 1).filter(l => l.trim.nonEmpty && keep.forall(_(l)))
  }

  /** The line without its terminator (`\n`, `\r\n`), decoded as UTF-8. */
  private def text(bytes: Array[Byte], n: Int): String = {
    var end = n
    if (end > 0 && bytes(end - 1) == '\n') end -= 1
    if (end > 0 && bytes(end - 1) == '\r') end -= 1
    new String(bytes, 0, end, java.nio.charset.StandardCharsets.UTF_8)
  }

  /** Copies the kept lines of `source` to `target`, raw bytes, on the calling (executor) thread.
    *
    * Repair P15-WO-26: the source and the target each use the `FileSystem` of their OWN path
    * (`path.getFileSystem(conf)`). The source is in the curated bucket and the target in the graph
    * bucket; S3A binds one `FileSystem` instance to one bucket and rejects a path of another bucket
    * ("Wrong FS"), which EMRFS tolerated.
    */
  def copyFile(
      conf: Configuration,
      partitionDir: String,
      source: String,
      target: String,
      keep: Option[String => Boolean]
  ): PassThroughCopy = {
    val all = MessageDigest.getInstance("SHA-256")
    val kept = MessageDigest.getInstance("SHA-256")
    val (src, dst) = (new Path(source), new Path(target))
    val in = new java.io.BufferedInputStream(src.getFileSystem(conf).open(src), 1 << 16)
    val out = dst.getFileSystem(conf).create(dst, false)
    var lines = 0L
    var records = 0L
    var keptAll = true
    val line = new java.io.ByteArrayOutputStream(1 << 12)
    def flush(): Unit =
      if (line.size > 0) {
        val bytes = line.toByteArray
        val t = text(bytes, bytes.length)
        lines += 1
        all.update(bytes)
        val blank = t.trim.isEmpty
        if (keep.isEmpty || (!blank && keep.get(t))) {
          out.write(bytes)
          kept.update(bytes)
          if (!blank) records += 1
        } else keptAll = false
        line.reset()
      }
    try {
      var b = in.read()
      while (b >= 0) {
        line.write(b)
        if (b == '\n') flush()
        b = in.read()
      }
      flush()
    } finally {
      in.close()
      out.close()
    }
    def hex(md: MessageDigest) = "sha256:" + Hashing.hex(md.digest())
    PassThroughCopy(partitionDir, source, target, hex(all), hex(kept), lines, records, keptAll)
  }

  def write(
      spark: SparkSession,
      spec: TableSpec,
      sources: Vector[PassThroughSource],
      root: String,
      ledger: Ledger
  ): WrittenTable = {
    val sc = spark.sparkContext
    val path = s"${root.stripSuffix("/")}/${spec.name}"
    val conf = new org.apache.spark.SerializableWritable(sc.hadoopConfiguration)
    val jobs =
      sources.map(s => (s.partitionDir, s.file, s"$path/${s.partitionDir}/part-00000", s.keep))
    // one task per source file; the result rows are one per source file (bounded)
    val copies = ledger
      .takeOrdered(
        ParquetExport.Job,
        sc.parallelize(jobs, math.max(1, jobs.size)).map { (dir, source, target, keep) =>
          copyFile(conf.value, dir, source, target, keep)
        },
        jobs.size,
        s"byte-level copy of the ${spec.name} source files (one row per source file)"
      )(using Ordering.by((c: PassThroughCopy) => (c.partitionDir, c.source)))
    val fs = new Path(path).getFileSystem(sc.hadoopConfiguration)
    val listed = ParquetExport.dataFiles(fs, new Path(path))
    val hashed = listed.map((rel, p) => (rel, ParquetExport.sha256(fs, p)))
    val content =
      if (hashed.isEmpty) Hashing.textHash("")
      else
        ContentHash.ofFiles(hashed).fold(v => throw new IllegalStateException(v.message), identity)
    // a keep-all source is re-read on the driver, independently of the copy's own stream
    val sourceSha = copies
      .filter(_.keptAll)
      .map(c =>
        c.source -> ParquetExport
          .sha256(new Path(c.source).getFileSystem(sc.hadoopConfiguration), new Path(c.source))
      )
      .toMap
    val back = sc
      .textFile(listed.map(_._2.toString).mkString(","), 1)
      .filter(_.trim.nonEmpty)
    val count =
      if (listed.isEmpty) 0L
      else ledger.count(ParquetExport.Job, back, s"lines written to ${spec.name}")
    copies.foreach { c =>
      ledger.counter(
        ParquetExport.Job,
        s"passThrough/${spec.name}/${c.partitionDir}/sourceLines",
        c.sourceLines
      )
      ledger.counter(
        ParquetExport.Job,
        s"passThrough/${spec.name}/${c.partitionDir}/keptRecords",
        c.keptRecords
      )
    }
    val digest =
      if (listed.isEmpty)
        RecordDigest.of(
          ParquetExport.Job,
          ledger,
          sc.emptyRDD[String],
          s"record digest of ${spec.name}"
        )
      else
        RecordDigest.of(
          ParquetExport.Job,
          ledger,
          back,
          s"record digest of ${spec.name} written lines"
        )
    val (violations, keys) = check(path, copies, hashed, sourceSha, count)
    ledger.invariantValue(
      ParquetExport.Job,
      s"pass-through ${spec.name} files are byte copies of the kept source lines (sha256)",
      violations,
      keys
    )
    WrittenTable(spec, path, count, hashed, content, digest)
  }

  /** The pass-through invariant (used by `write`; tested directly). One violation per copy whose
    * written file's sha256 (`hashed`, read back from the output) differs from the sha256 of its
    * kept source bytes, or, for a keep-all copy, from the source file's sha256 read again on the
    * driver (`sourceSha`, a second, independent read). One more when the number of non-blank lines
    * read back (`linesReadBack`) differs from the number of kept records: that part is a COUNT
    * check, not a record-by-record comparison (record fidelity is the byte comparison).
    *
    * @return
    *   (violations, keys of the mismatching files relative to `path`)
    */
  def check(
      path: String,
      copies: Vector[PassThroughCopy],
      hashed: Vector[(String, String)],
      sourceSha: Map[String, String],
      linesReadBack: Long
  ): (Long, Vector[String]) = {
    val byRel = hashed.toMap
    val rel = (c: PassThroughCopy) => c.target.stripPrefix(s"${path.stripSuffix("/")}/")
    val mismatched = copies.filter { c =>
      val written = byRel.get(rel(c))
      !written.contains(c.keptSha256) ||
      (c.keptAll && (c.keptSha256 != c.sourceSha256 || !sourceSha
        .get(c.source)
        .forall(written.contains)))
    }
    val records = copies.map(_.keptRecords).sum
    (mismatched.size.toLong + (if (linesReadBack == records) 0L else 1L), mismatched.map(rel))
  }
}
