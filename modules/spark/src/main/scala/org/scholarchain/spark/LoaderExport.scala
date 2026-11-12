package org.scholarchain.spark

import org.apache.hadoop.fs.{FileSystem, Path}
import org.apache.spark.{HashPartitioner, SerializableWritable}
import org.apache.spark.rdd.RDD
import org.apache.spark.sql.SparkSession
import org.apache.spark.sql.types.StructType
import org.scholarchain.core.*
import org.scholarchain.spark.jobs.LoaderEdges

/** One loader-ready table of job 13: a Neptune openCypher CSV file set or a JSON-lines file set.
  *
  * @param spec
  *   name (`neptune/<layout>` or `jsonl/<table>`), format (`CSV` or `JSON_LINES`), schema version
  *   (`neptune-opencypher-csv-v1`, or the record's own version) and the rendered lines (`json`: CSV
  *   data records or `Contracts.write` JSON lines; kept for the lineage file)
  * @param keyed
  *   (partition and sort key, line): the CSV `:ID`, or the JSON line itself
  * @param layout
  *   the Neptune CSV layout (CSV only)
  * @param expectedKeys
  *   CSV only: the key of every source record (see `keyColumns`), compared with the keys read back
  *   from the written files
  * @param keyColumns
  *   CSV only: the columns whose values, joined with `|`, form a record's key
  * @param source
  *   the Parquet table whose records the lines render
  */
final case class LoaderTable(
    spec: TableSpec,
    keyed: RDD[(String, String)],
    layout: Option[NeptuneCsvLayout],
    expectedKeys: Option[RDD[String]],
    keyColumns: Vector[String],
    source: String
)

/** Job 13 (Phase 7, P7-WO-02): loader-ready files next to the Parquet tables.
  *
  *   - One Neptune openCypher CSV file set per NEPTUNE load target (all 10 `NeptuneCsv.layouts`),
  *     at `<run>/neptune/<layout>/part-NNNNN.csv`. Every row is rendered by the core `NeptuneCsv`
  *     row function of its layout (nothing is formatted here); the first line of every part file is
  *     the layout's `headerLine`. Each written part file is checked on an executor with the core
  *     file check `NeptuneCsv.validateFile(layout, bytes, graph policy)` (strict UTF-8, header,
  *     values, cross-field rules, `:ID` unique within the file); any violation fails the run before
  *     `_SUCCESS`. Rows are partitioned by `:ID` (`HashPartitioner(partitions.output)`), so two
  *     rows with one `:ID` would land in one file and fail the check, which makes `:ID` unique
  *     across the part files of a layout too.
  *   - One JSON-lines file set per DYNAMODB and S3_VECTORS load target, at
  *     `<run>/jsonl/<table>/part-NNNNN.jsonl`: the `Contracts.write` lines of the Parquet table,
  *     one record per line.
  *
  * The paths are disjoint from every Parquet table (`<run>/<table>`), as the core load-manifest
  * path rule requires. Part files are written with `saveAsTextFile` (Hadoop output committer, no
  * overwrite: an existing path fails) and renamed to their suffix inside this run's new directory;
  * within a part file rows are sorted by their key, so the bytes are a function of the records.
  */
object LoaderExport {

  val Job = "loader-export"

  val NeptuneRoot = "neptune"
  val JsonLinesRoot = "jsonl"
  val CsvSuffix = ".csv"
  val JsonLinesSuffix = ".jsonl"

  def csvName(layout: String): String = s"$NeptuneRoot/$layout"
  def jsonLinesName(table: String): String = s"$JsonLinesRoot/$table"

  /** True for the name of a job 13 table (`neptune/...` or `jsonl/...`). */
  def isLoaderName(name: String): Boolean =
    name.startsWith(s"$NeptuneRoot/") || name.startsWith(s"$JsonLinesRoot/")

  private def fail(name: String)(vs: Vector[Violation]): Nothing =
    throw new IllegalStateException(s"$name: record not renderable: ${Drops.describe(vs)}")

  private def csv[T](
      layout: NeptuneCsvLayout,
      rdd: RDD[T],
      render: T => Either[Vector[Violation], String],
      key: T => String,
      keyColumns: Vector[String],
      source: String
  ): LoaderTable = {
    val name = layout.name
    val rows = rdd.map(x => render(x).fold(fail(name), identity))
    LoaderTable(
      TableSpec(
        csvName(name),
        NeptuneCsv.LayoutVersion.current,
        StructType(Nil),
        Vector.empty,
        Vector.empty,
        rows,
        OutputFormat.CSV
      ),
      // :ID is the first field and is never quoted (IDs hold no comma, quote or space)
      rows.map(r => (r.takeWhile(_ != ','), r)),
      Some(layout),
      Some(rdd.map(key)),
      keyColumns,
      source
    )
  }

  private val Edge = Vector(":ID", ":START_ID", ":END_ID")

  /** The Neptune CSV table of one NEPTUNE target (`layout` is the target name). */
  def csvTable(e: EndToEnd, x: LoaderEdges, layout: String, source: String): LoaderTable = {
    val r = e.pipeline
    val t = r.tables
    val policy = r.ctx.graphPolicyVersion
    val node = Vector(":ID")
    import NeptuneCsv.*
    layout match {
      case ResearcherNodes.name =>
        csv(ResearcherNodes, t.researchers, researcherRow, _.researcherId, node, source)
      case WorkNodes.name        => csv(WorkNodes, t.works, workRow, _.workId, node, source)
      case VenueNodes.name       => csv(VenueNodes, t.venues, venueRow, _.venueId, node, source)
      case InstitutionNodes.name =>
        csv(InstitutionNodes, t.institutions, institutionRow, _.institutionId, node, source)
      case TopicNodes.name    => csv(TopicNodes, t.topics, topicRow, _.topicId, node, source)
      case AuthoredEdges.name =>
        csv(
          AuthoredEdges,
          t.authored,
          a => authoredRow(a, policy),
          a =>
            Vector(
              StableIds
                .authoredEdgeId(a.researcherId, a.workId, a.mentionId, policy)
                .fold(v => s"<no ID: ${v.message}>", identity),
              a.researcherId,
              a.workId,
              a.mentionId
            ).mkString("|"),
          Edge :+ "mentionId",
          source
        )
      case PublishedInEdges.name =>
        csv(
          PublishedInEdges,
          RunOutputs.publishedIn(e),
          publishedInRow,
          g => s"${g.edgeId}|${g.fromId}|${g.toId}",
          Edge,
          source
        )
      case CoauthoredWithEdges.name =>
        csv(
          CoauthoredWithEdges,
          r.graph.edges,
          coauthoredWithRow,
          c => s"${c.edgeId}|${c.researcherA}|${c.researcherB}",
          Edge,
          source
        )
      case HasTopicEdges.name =>
        csv(
          HasTopicEdges,
          x.workTopicLinks,
          l => hasTopicRow(l, policy),
          l =>
            Vector(
              StableIds
                .hasTopicEdgeId(l.workId, l.topicId, l.provenance.sourceDataset, policy)
                .fold(v => s"<no ID: ${v.message}>", identity),
              l.workId,
              l.topicId
            ).mkString("|"),
          Edge,
          source
        )
      case AffiliatedWithEdges.name =>
        csv(
          AffiliatedWithEdges,
          x.affiliationEdges,
          affiliatedWithRow,
          a => s"${a.edgeId}|${a.researcherId}|${a.institutionId}",
          Edge,
          source
        )
      case other =>
        throw new IllegalArgumentException(s"no Neptune CSV layout for NEPTUNE target $other")
    }
  }

  /** The JSON-lines table of one Parquet table: the same `Contracts.write` lines. */
  def jsonLinesTable(parquet: TableSpec): LoaderTable =
    LoaderTable(
      TableSpec(
        jsonLinesName(parquet.name),
        parquet.schemaVersion,
        StructType(Nil),
        Vector.empty,
        Vector.empty,
        parquet.json,
        OutputFormat.JSON_LINES
      ),
      parquet.json.map(l => (l, l)),
      None,
      None,
      Vector.empty,
      parquet.name
    )

  /** Every job 13 table, in `RunOutputs.Targets` order: a CSV table per NEPTUNE target and a
    * JSON-lines table per distinct DYNAMODB or S3_VECTORS table.
    */
  def tables(e: EndToEnd, x: LoaderEdges, parquet: Vector[TableSpec]): Vector[LoaderTable] = {
    val byName = parquet.map(s => s.name -> s).toMap
    val csvs = RunOutputs.Targets.collect { case (LoadTarget.NEPTUNE, layout, table) =>
      csvTable(e, x, layout, table)
    }
    val jsonl = RunOutputs.Targets
      .collect { case (LoadTarget.DYNAMODB | LoadTarget.S3_VECTORS, _, table) =>
        table
      }
      .distinct
      .map(table =>
        jsonLinesTable(
          byName.getOrElse(
            table,
            throw new IllegalArgumentException(s"no Parquet table $table for its JSON-lines copy")
          )
        )
      )
    csvs ++ jsonl
  }

  // ---- writing --------------------------------------------------------------------------------

  private val PartName = "^part-(\\d{5})$".r

  /** Renames `part-NNNNN` (as `saveAsTextFile` names them) to `part-NNNNN<suffix>`. */
  def renameParts(fs: FileSystem, dir: Path, suffix: String): Unit =
    fs.listStatus(dir).foreach { s =>
      s.getPath.getName match {
        case PartName(n) if s.isFile =>
          val target = new Path(dir, s"part-$n$suffix")
          if (fs.exists(target)) throw new IllegalStateException(s"$target exists; not overwriting")
          if (!fs.rename(s.getPath, target))
            throw new IllegalStateException(s"rename of ${s.getPath} failed")
        case _ => ()
      }
    }

  /** Writes the lines of one table: `files` part files, rows hash-partitioned and sorted by key,
    * `header` first in every part file when given.
    */
  private def writeLines(
      t: LoaderTable,
      path: String,
      files: Int,
      header: Option[String]
  ): Unit = {
    val sorted = t.keyed.repartitionAndSortWithinPartitions(new HashPartitioner(files)).values
    val lines = header match {
      case Some(h) => sorted.mapPartitions(it => Iterator.single(h) ++ it)
      case None    => sorted
    }
    lines.saveAsTextFile(path)
  }

  private def contentHash(hashed: Vector[(String, String)]): String =
    if (hashed.isEmpty) Hashing.textHash("")
    else ContentHash.ofFiles(hashed).fold(v => throw new IllegalStateException(v.message), identity)

  /** Every data record of the CSV files, with the header record of its own file, parsed by the core
    * RFC 4180 parser after strict UTF-8 decoding (`NeptuneCsv.decodeUtf8`). One task per file.
    */
  def csvRecords(
      spark: SparkSession,
      files: Vector[String]
  ): RDD[(Vector[String], Vector[String])] = {
    val conf = new SerializableWritable(spark.sparkContext.hadoopConfiguration)
    spark.sparkContext
      .parallelize(files, math.max(1, files.size))
      .flatMap { f =>
        val bytes = readBytes(conf.value, f)
        val text = NeptuneCsv
          .decodeUtf8(bytes)
          .fold(v => throw new IllegalStateException(s"$f: ${v.message}"), identity)
        NeptuneCsv
          .parse(text)
          .fold(
            v => throw new IllegalStateException(s"$f: ${v.path} ${v.message}"),
            identity
          ) match {
          case header +: rows => rows.map(r => (header, r))
          case _              => Vector.empty
        }
      }
  }

  private def readBytes(conf: org.apache.hadoop.conf.Configuration, file: String): Array[Byte] = {
    val p = new Path(file)
    val in = p.getFileSystem(conf).open(p)
    try in.readAllBytes()
    finally in.close()
  }

  /** The core file check of every written part file, on the executors: (file, record count or the
    * first violations).
    */
  def checkFiles(
      spark: SparkSession,
      layout: NeptuneCsvLayout,
      files: Vector[String],
      graphPolicyVersion: String
  ): RDD[(String, Either[String, Long])] = {
    val conf = new SerializableWritable(spark.sparkContext.hadoopConfiguration)
    val name = layout.name
    spark.sparkContext
      .parallelize(files, math.max(1, files.size))
      .map { f =>
        val l = NeptuneCsv.layoutFor(name).get
        (
          f,
          NeptuneCsv
            .validateFile(l, readBytes(conf.value, f), graphPolicyVersion)
            .left
            .map(Drops.describe)
        )
      }
  }

  /** Writes one table and checks it. A CSV part file failing the core file check fails the run. */
  def write(
      spark: SparkSession,
      t: LoaderTable,
      root: String,
      files: Int,
      ledger: Ledger,
      graphPolicyVersion: String,
      parquetDigest: Option[String]
  ): WrittenTable = {
    val name = t.spec.name
    val path = s"${root.stripSuffix("/")}/$name"
    val sc = spark.sparkContext
    val part = new HashPartitioner(math.max(1, files))
    t.layout match {
      case Some(layout) =>
        writeLines(t, path, files, Some(layout.headerLine))
        val fs = new Path(path).getFileSystem(sc.hadoopConfiguration)
        renameParts(fs, new Path(path), CsvSuffix)
        val listed = ParquetExport.dataFiles(fs, new Path(path))
        val hashed = listed.map((rel, p) => (rel, ParquetExport.sha256(fs, p)))
        val checks = checkFiles(spark, layout, listed.map(_._2.toString), graphPolicyVersion)
          .persist()
        val failing = checks.filter(_._2.isLeft)
        val nFailing =
          ledger.count(Job, failing, s"$name part files failing NeptuneCsv.validateFile")
        val sample =
          if (nFailing == 0) Vector.empty
          else
            ledger
              .takeOrdered(
                Job,
                failing.map((f, r) => s"${new Path(f).getName}: ${r.left.getOrElse("")}"),
                math.min(InvariantFailure.MaxSampleKeys, ledger.driverRowLimit),
                s"$name failing part files (sample)"
              )
        ledger.invariantValue(
          Job,
          s"Neptune CSV $name: every part file passes NeptuneCsv.validateFile",
          nFailing,
          sample
        )
        if (nFailing > 0)
          throw new IllegalStateException(
            s"Neptune CSV $name: $nFailing part file(s) fail NeptuneCsv.validateFile: ${sample.mkString("; ")}"
          )
        val checked = ledger.reduceOne(
          Job,
          checks.map(_._2.getOrElse(0L)),
          0L,
          s"$name records counted by the file check"
        )(_ + _)
        checks.unpersist(blocking = false)
        val rendered = ledger.count(Job, t.keyed, s"$name rows rendered")
        ledger.invariantValue(
          Job,
          s"Neptune CSV $name: records counted by the file check equal the rows rendered",
          if (checked == rendered) 0L else 1L,
          Vector(s"checked=$checked rendered=$rendered")
        )
        // the keys read back from the files equal the keys of the source records
        val idx = t.keyColumns.map(c => layout.columnNames.indexOf(c))
        val back = csvRecords(spark, listed.map(_._2.toString))
          .map((_, cells) => (idx.map(cells).mkString("|"), 1L))
          .reduceByKey(part, _ + _)
        val expected = t.expectedKeys.get.map(k => (k, 1L)).reduceByKey(part, _ + _)
        ledger.invariant(
          Job,
          s"Neptune CSV $name: keys (${t.keyColumns.mkString(", ")}) equal those of the ${t.source} records",
          back
            .fullOuterJoin(expected, part)
            .flatMap { case (k, (a, b)) => if (a == b) None else Some(k) }
        )
        val digest = RecordDigest.of(
          Job,
          ledger,
          ParquetExport.readJson(spark, path, Vector.empty),
          s"record digest of $name read back"
        )
        WrittenTable(t.spec, path, checked, hashed, contentHash(hashed), digest)
      case None =>
        writeLines(t, path, files, None)
        val fs = new Path(path).getFileSystem(sc.hadoopConfiguration)
        renameParts(fs, new Path(path), JsonLinesSuffix)
        val listed = ParquetExport.dataFiles(fs, new Path(path))
        val hashed = listed.map((rel, p) => (rel, ParquetExport.sha256(fs, p)))
        val back = ParquetExport.readJson(spark, path, Vector.empty)
        val count = if (listed.isEmpty) 0L else ledger.count(Job, back, s"lines written to $name")
        val digest = RecordDigest.of(Job, ledger, back, s"record digest of $name read back")
        ledger.invariantValue(
          Job,
          s"JSON-lines $name holds exactly the records of the Parquet table ${t.source}",
          if (parquetDigest.contains(digest)) 0L else 1L,
          Vector(s"jsonl=$digest parquet=${parquetDigest.getOrElse("-")}")
        )
        WrittenTable(t.spec, path, count, hashed, contentHash(hashed), digest)
    }
  }

  /** Writes every job 13 table after the Parquet tables (`parquet`, for the record digests), then
    * checks that every COAUTHORED_WITH row's `representativeWorkIdsRef` is
    * `EdgeSupportRecord.pointer(:ID)` and that the `edge-support` table holds every (`:ID`,
    * representative work) of the CSV file set.
    */
  def writeAll(
      spark: SparkSession,
      e: EndToEnd,
      tables: Vector[LoaderTable],
      parquet: Vector[WrittenTable],
      root: String,
      ledger: Ledger
  ): Vector[WrittenTable] = {
    val ctx = e.pipeline.ctx
    val digests = parquet.map(w => w.spec.name -> w.recordDigest).toMap
    val written = tables.map(t =>
      write(
        spark,
        t,
        root,
        ctx.settings.partitions.output,
        ledger,
        ctx.graphPolicyVersion,
        digests.get(t.source)
      )
    )
    written.foreach(w => ledger.counter(Job, s"rows/${w.spec.name}", w.recordCount))
    ledger.output(Job, written.map(_.recordCount).sum)
    written
      .find(_.spec.name == csvName(NeptuneCsv.CoauthoredWithEdges.name))
      .foreach(w => coauthorSupport(spark, e, w, ledger))
    written
  }

  private def coauthorSupport(
      spark: SparkSession,
      e: EndToEnd,
      w: WrittenTable,
      ledger: Ledger
  ): Unit = {
    val part = e.pipeline.ctx.partitioner
    val cols = NeptuneCsv.CoauthoredWithEdges.columnNames
    val (id, works, ref) =
      (
        cols.indexOf(":ID"),
        cols.indexOf("representativeWorkIds"),
        cols.indexOf("representativeWorkIdsRef")
      )
    val fs = new Path(w.path).getFileSystem(spark.sparkContext.hadoopConfiguration)
    val rows = csvRecords(spark, ParquetExport.dataFiles(fs, new Path(w.path)).map(_._2.toString))
      .map((_, c) => (c(id), c(works).split(",").toVector, c(ref)))
    val badRef = rows.flatMap((i, _, r) => if (r == EdgeSupportRecord.pointer(i)) None else Some(i))
    val support =
      e.pipeline.graph.support.map(s => ((s.edgeId, s.workId), ())).distinct(part.numPartitions)
    val missing = rows
      .flatMap((i, ws, _) => ws.map(x => ((i, x), ())))
      .subtractByKey(support, part)
      .map(_._1._1)
    ledger.invariant(
      Job,
      "Neptune CSV COAUTHORED_WITH: representativeWorkIdsRef is edge-support/<:ID> and edge-support holds every representative work",
      badRef.union(missing).distinct(part.numPartitions)
    )
  }
}
