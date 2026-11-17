package org.scholarchain.services.ports

import java.nio.charset.StandardCharsets
import java.security.MessageDigest

import scala.util.control.NonFatal

import org.scholarchain.core.{Hashing, IdFormat, NeptuneCsv}
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.{TableNames, TableSchema, Tables}

/** One fixture file: its classpath resource, its pinned sha256, and what it seeds. */
final case class FixtureFile(path: String, sha256: String, kind: FixtureKind)

enum FixtureKind {

  /** A Neptune openCypher node layout (`:ID`, `:LABEL`, typed properties). */
  case Nodes(label: String)

  /** A Neptune openCypher relationship layout (`:ID`, `:START_ID`, `:END_ID`, `:TYPE`). */
  case Relationships(tpe: String)

  /** A Spark loader table as JSON lines (`Tables.loaderTable(entry)`). */
  case LoaderLines(entry: String)
}

/** What a load produced: the graph, the active run, and the counters (provenance). */
final case class FixtureLoad(
    graph: FixtureGraph,
    runId: String,
    sourceVersion: String,
    rowsByFile: Vector[(String, Int)],
    nodes: Int,
    relationships: Int,
    items: Int
)

/** Loads the bounded runtime fixtures (human decision D4, P10-WO-03) into a `FixtureGraph` and a
  * `KeyValueStore`. Rule version `services-fixture-load/2` (`/1` labelled every item with the
  * table's current writer version; `/2`, P11-REPAIR-14, labels it with its record's version).
  *
  * Source (`src/main/resources/fixtures/SOURCE.txt`): byte copies of the 16 graph and loader files
  * of the frozen Phase 7 Spark sample run `run-9e35908d2405e70f02d7e11b7fb56137`
  * (`snapshot-2026-11-05`, graph policy `coauthor-v1`), the same files rag's runtime tests use.
  *
  * Fail closed: a missing file, a sha256 that differs from the pinned value, a file over
  * `MaxFileBytes` or `MaxRowsPerFile`, a malformed row, or loader records of more than one run make
  * the whole load fail (the services then stay not ready). Every item is written with
  * `PutCondition.IfAbsent` the way the storage loader keys them (`runKey` = `<run>`,
  * `<run>#<window>` or `<run>#<work ID>`), with `record`, `contentHash`, `schemaVersion` and
  * `runId`; the active run pointer is written last, as the storage loader does. The item
  * `schemaVersion` is the version of the record it stores (`itemSchemaVersion`), as the storage
  * loader labels its items: the vendored Phase 7 lines are all v1 (`researcher-resolution-v1`,
  * ...), so their items say v1 even where the table's current writer version is v2.
  */
object FixtureLoader {

  val RuleVersion: String = "services-fixture-load/2"

  /** The `schemaVersion` attribute of the item that stores loader line `line` in table `t`:
    *   - the line's own `provenance.schemaVersion` when it has one; refused (`Left`, so the whole
    *     load fails closed) when it is not a non-blank string or is a version the table's core
    *     contract cannot read (`TableSchema.readsRecordVersion`);
    *   - fallback, only for a line whose `provenance` object has no `schemaVersion` key: the
    *     table's current writer version (`TableSchema.recordSchemaVersion`); refused when the table
    *     has no record contract. Every vendored fixture line carries its version, so the fallback
    *     is never taken with the shipped fixtures.
    *
    * A line with no `provenance` object at all is refused.
    */
  def itemSchemaVersion(t: TableSchema, line: ujson.Value): Either[String, String] =
    line.objOpt.flatMap(_.get("provenance")).flatMap(_.objOpt) match {
      case None    => Left(s"${t.id}: a loader line has no provenance object")
      case Some(p) =>
        p.get("schemaVersion") match {
          case None =>
            t.recordSchemaVersion
              .toRight(s"${t.id}: a line has no provenance.schemaVersion and the table no contract")
          case Some(ujson.Str(v)) if v.trim.nonEmpty =>
            Either.cond(
              t.readsRecordVersion(v),
              v,
              s"${t.id}: the record is $v, the table reads " +
                t.readableRecordVersions.mkString(" or ")
            )
          case Some(_) => Left(s"${t.id}: provenance.schemaVersion is not a non-blank string")
        }
    }
  val MaxFileBytes: Int = 1024 * 1024
  val MaxRowsPerFile: Int = 5000

  private val Base = "/fixtures/p7-wo-02b"

  val files: Vector[FixtureFile] = Vector(
    FixtureFile(
      s"$Base/neptune/Researcher/part-00000.csv",
      "df7dd9c32eb0b64f3bd9314fbeb270b6d8094e1452273b13a2fe1f89f3d73540",
      FixtureKind.Nodes("Researcher")
    ),
    FixtureFile(
      s"$Base/neptune/Work/part-00000.csv",
      "f68ffa204c1cf7c20fc76f1f7be1eda8d37d9c2c9d3d19a1930b3add2c87ebfc",
      FixtureKind.Nodes("Work")
    ),
    FixtureFile(
      s"$Base/neptune/Institution/part-00000.csv",
      "c589f4469bf830c0bd10a8457da3b90fc448f6147bbb6952f9618e67a5d0c0c0",
      FixtureKind.Nodes("Institution")
    ),
    FixtureFile(
      s"$Base/neptune/Topic/part-00000.csv",
      "5fb68ca7d20b8c873d05bbe1d5700367726712a07b95522a9d1d1d3d94d133f1",
      FixtureKind.Nodes("Topic")
    ),
    FixtureFile(
      s"$Base/neptune/COAUTHORED_WITH/part-00000.csv",
      "eb1cdc3295292ac254e62797d58633a873757d6947858fde45fdb624d59173c3",
      FixtureKind.Relationships("COAUTHORED_WITH")
    ),
    FixtureFile(
      s"$Base/neptune/AUTHORED/part-00000.csv",
      "797caa1bafebc6dd00978ffd13949f49f01abc6be02d686845bf174f79494e41",
      FixtureKind.Relationships("AUTHORED")
    ),
    FixtureFile(
      s"$Base/neptune/AFFILIATED_WITH/part-00000.csv",
      "5a6d5a1f3913fc563b12512d9b25f242d91e83b6b4c7fe59c880bea832adcb0b",
      FixtureKind.Relationships("AFFILIATED_WITH")
    ),
    FixtureFile(
      s"$Base/neptune/HAS_TOPIC/part-00000.csv",
      "914106807422667914486a74eb3a12077b8dbe202a9a16af58792590397218ec",
      FixtureKind.Relationships("HAS_TOPIC")
    ),
    FixtureFile(
      s"$Base/jsonl/researcher-metrics/part-00000.jsonl",
      "adb827565763f93580dc41a34d5ccf1602c43ed0facffe91c6cb2382600a610c",
      FixtureKind.LoaderLines("researcher-metrics")
    ),
    FixtureFile(
      s"$Base/jsonl/researcher-resolution/part-00000.jsonl",
      "fd4bfcd33dd0429c2992209336bd8e519ed44bd80c0674f46a09a60d46ce18f1",
      FixtureKind.LoaderLines("researcher-resolution")
    ),
    FixtureFile(
      s"$Base/jsonl/component-membership/part-00000.jsonl",
      "c648d43585d9d7b45bed06acaacd96f519ac952a1b5aa84f0cad07be1301d9ed",
      FixtureKind.LoaderLines("component-membership")
    ),
    FixtureFile(
      s"$Base/jsonl/community-membership/part-00000.jsonl",
      "4a93e98954d5ff8e65e6d2395b22875100d9f51a60a15a1594f77e696ea3b75a",
      FixtureKind.LoaderLines("community-membership")
    ),
    FixtureFile(
      s"$Base/jsonl/bridges/part-00000.jsonl",
      "d70fd945c5a0900f24a0fdef61b0018c38d2c1d1644c8f6d0eef0e139ff378b6",
      FixtureKind.LoaderLines("bridges")
    ),
    FixtureFile(
      s"$Base/jsonl/coreness/part-00000.jsonl",
      "bf2ba5d5541b46682286c5c7c42eb30f5577c4ecb9a989a99c4ebf5cc131c2f1",
      FixtureKind.LoaderLines("coreness")
    ),
    FixtureFile(
      s"$Base/jsonl/path-evidence/part-00000.jsonl",
      "c6a61a2577ba72b3ae238bb137d55da6deeb323612741856e6f6ee0e9d717527",
      FixtureKind.LoaderLines("path-evidence")
    ),
    FixtureFile(
      s"$Base/jsonl/edge-support/part-00000.jsonl",
      "a5b867813d0a9debd6158d78e7301204e3c477566b355576781b4c755e5b3960",
      FixtureKind.LoaderLines("edge-support")
    )
  )

  /** The bytes of one classpath resource, at most `MaxFileBytes`. */
  def resourceBytes(path: String): Either[String, Array[Byte]] =
    Option(getClass.getResourceAsStream(path)).toRight(s"fixture $path is missing").flatMap { in =>
      try {
        val bytes = in.readNBytes(MaxFileBytes + 1)
        Either.cond(
          bytes.length <= MaxFileBytes,
          bytes,
          s"fixture $path exceeds $MaxFileBytes bytes"
        )
      } finally in.close()
    }

  def sha256Hex(bytes: Array[Byte]): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).map(b => f"${b & 0xff}%02x").mkString

  private def typed(v: String, tpe: String): GraphValue =
    if (v.isEmpty) GraphValue.GNull
    else
      tpe match {
        case "Int" | "Long" => v.toLongOption.map(GraphValue.GLong(_)).getOrElse(GraphValue.GNull)
        case "Double" => v.toDoubleOption.map(GraphValue.GDouble(_)).getOrElse(GraphValue.GNull)
        case "Bool"   => GraphValue.GBool(v == "true")
        case _        => GraphValue.GString(v)
      }

  /** Rows of a Neptune CSV layout: system columns (`:ID`, ...) and typed properties. */
  private def csvRows(
      path: String,
      text: String
  ): Either[String, Vector[(Map[String, String], Map[String, GraphValue])]] =
    NeptuneCsv.parse(text).left.map(v => s"fixture $path: ${v.code}").flatMap { rows =>
      rows.headOption.toRight(s"fixture $path has no header").flatMap { header =>
        val body = rows.tail.filter(r => !(r.size == 1 && r.head.isEmpty))
        if (body.size > MaxRowsPerFile) Left(s"fixture $path exceeds $MaxRowsPerFile rows")
        else if (body.exists(_.size != header.size)) Left(s"fixture $path has a short row")
        else
          Right(body.map { r =>
            val cells = header.zip(r)
            val system = cells.filter(_._1.startsWith(":")).toMap
            val props = cells.filterNot(_._1.startsWith(":")).map { (h, v) =>
              val (n, t) = h.span(_ != ':'); n -> typed(v, t.drop(1))
            }
            (system, props.toMap)
          })
      }
    }

  private def windowLabel(o: ujson.Value): String =
    s"${o("window")("startYear").num.toInt}-${o("window")("endYear").num.toInt}"

  /** The partition and run key of one loader line, as the storage loader derives them. */
  private def loaderKey(entry: String, o: ujson.Value, run: String): (String, String) =
    entry match {
      case "researcher-metrics" =>
        (
          o("researcherId").str,
          s"$run#${o("windowStartYear").num.toInt}-${o("windowEndYear").num.toInt}"
        )
      case "researcher-resolution" => (o("researcherId").str, run)
      case "path-evidence"         => (o("pathId").str, run)
      case "edge-support"          => (o("edgeId").str, s"$run#${o("workId").str}")
      case _                       => (o("researcherId").str, s"$run#${windowLabel(o)}")
    }

  /** Loads every fixture: verifies, parses, builds the graph and writes the items to `store`. */
  def load(store: KeyValueStore, names: TableNames): Either[String, FixtureLoad] =
    try loadUnsafe(store, names)
    catch { case NonFatal(e) => Left(s"fixture load failed: ${e.getClass.getSimpleName}") }

  private def loadUnsafe(store: KeyValueStore, names: TableNames): Either[String, FixtureLoad] = {
    val nodes = Vector.newBuilder[GraphNode]
    val rels = Vector.newBuilder[GraphRel]
    val lines = Vector.newBuilder[(String, String)]
    val counts = Vector.newBuilder[(String, Int)]
    files
      .foldLeft[Either[String, Unit]](Right(())) { (acc, f) =>
        acc.flatMap { _ =>
          resourceBytes(f.path).flatMap { bytes =>
            val got = sha256Hex(bytes)
            if (got != f.sha256) Left(s"fixture ${f.path}: sha256 differs from the pinned value")
            else {
              val text = new String(bytes, StandardCharsets.UTF_8)
              f.kind match {
                case FixtureKind.Nodes(label) =>
                  csvRows(f.path, text).map { rows =>
                    rows.foreach((sy, props) => nodes += GraphNode(sy(":ID"), label, props))
                    counts += f.path -> rows.size
                  }
                case FixtureKind.Relationships(tpe) =>
                  csvRows(f.path, text).map { rows =>
                    rows.foreach((sy, props) =>
                      rels += GraphRel(sy(":ID"), sy(":START_ID"), sy(":END_ID"), tpe, props)
                    )
                    counts += f.path -> rows.size
                  }
                case FixtureKind.LoaderLines(entry) =>
                  val ls = text.split("\n").toVector.filter(_.trim.nonEmpty)
                  if (ls.size > MaxRowsPerFile)
                    Left(s"fixture ${f.path} exceeds $MaxRowsPerFile rows")
                  else {
                    ls.foreach(l => lines += entry -> l)
                    counts += f.path -> ls.size
                    Right(())
                  }
              }
            }
          }
        }
      }
      .flatMap { _ =>
        val parsed = lines.result().map((e, l) => (e, l, ujson.read(l)))
        val runs = parsed.map(_._3("provenance")("runId").str).distinct
        val versions = parsed.map(_._3("provenance")("sourceVersion").str).distinct
        (runs, versions) match {
          case (Vector(run), Vector(version)) if IdFormat.isRunId(run) && version.trim.nonEmpty =>
            val written = parsed.foldLeft[Either[String, Int]](Right(0)) {
              case (acc, (entry, l, o)) =>
                acc.flatMap { n =>
                  for {
                    t <- Tables.loaderTable(entry).toRight(s"no loader table $entry")
                    physical <- names.of(t).left.map(_.message)
                    recordVersion <- itemSchemaVersion(t, o)
                    (pk, rk) = loaderKey(entry, o, run)
                    item = Item(
                      Map(
                        t.partitionKey.name -> AttributeValue.S(pk),
                        Tables.RunKey -> AttributeValue.S(rk),
                        Tables.Record -> AttributeValue.S(l),
                        Tables.ContentHash -> AttributeValue.S(Hashing.textHash(l)),
                        Tables.SchemaVersionAttr -> AttributeValue.S(recordVersion),
                        Tables.RunIdAttr -> AttributeValue.S(run)
                      )
                    )
                    _ <- store
                      .put(physical, item, PutCondition.IfAbsent)
                      .left
                      .map(e => s"fixture item $entry $pk: ${e.message}")
                  } yield n + 1
                }
            }
            for {
              n <- written
              registry <- names.of(Tables.ArtifactRegistry).left.map(_.message)
              _ <- store
                .put(
                  registry,
                  Item(
                    Map(
                      "artifactType" -> AttributeValue.S(Tables.ActiveType),
                      "artifactId" -> AttributeValue.S(Tables.ActiveSparkRun),
                      Tables.RunIdAttr -> AttributeValue.S(run),
                      Tables.SourceVersionAttr -> AttributeValue.S(version),
                      Tables.Version -> AttributeValue.num(1)
                    )
                  ),
                  PutCondition.IfAbsent
                )
                .left
                .map(e => s"active run pointer: ${e.message}")
            } yield {
              val ns = nodes.result()
              val rs = rels.result()
              FixtureLoad(
                new FixtureGraph(ns, rs),
                run,
                version,
                counts.result(),
                ns.size,
                rs.size,
                n
              )
            }
          case _ => Left("fixture loader records must name exactly one run and one snapshot")
        }
      }
  }
}
