package org.scholarchain.hadoop

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, Paths}
import java.security.MessageDigest

import scala.jdk.CollectionConverters.*

import org.apache.hadoop.conf.Configuration
import org.apache.hadoop.fs.{Path => HPath}
import org.apache.hadoop.io.{SequenceFile, Text}
import org.scholarchain.core.*

/** Local, deterministic JSON-lines export of the Phase 4 output of ONE pipeline run, for consumers
  * that cannot read SequenceFiles (the entity-resolution `Phase4Intake` reads JSON lines, bare or
  * `key<TAB>json`; this export writes BARE JSON lines, one core-contract object per line).
  *
  * Input: a run directory `<outputRoot>/<snapshot>/<runId>` that has `_SUCCESS` and a
  * `_run-manifest.json` (`run-manifest-v1`) whose `runId` equals the directory name. Read: the
  * export streams `selected-works` (`WorkRecord`), `match-candidates` (`MatchCandidate`),
  * `pair-candidates` (`CoauthorPairCandidate` v2) and `works` (`WorkRecord`), all
  * `SequenceFile<Text, Text>`. Every value is parsed through `Contracts.read`; one invalid value
  * fails the export (nothing is skipped).
  *
  * `works` is the ALL-SOURCE stream: it holds one record per (source, work ID), so both sides of a
  * cross-source work (for example a DBLP and an OpenAlex record for the same DOI) are present.
  * `selected-works` keeps only the one winner per work ID, so a consumer that needs an endpoint
  * lookup covering every source (entity-resolution candidate-recall measurement) reads
  * `works.jsonl` and not `selected-works.jsonl`. Two lines of `works.jsonl` may therefore share a
  * `workId`; they are ordered by the SequenceFile key, then by the JSON text.
  *
  * Output directory (must not exist or be empty; nothing pre-existing is ever overwritten or
  * deleted; if a write fails, only the files and directories this run created are removed, or, if
  * that fails, their path is reported): `selected-works.jsonl`, `match-candidates.jsonl`,
  * `pair-candidates.jsonl`, `works.jsonl` and `export-manifest.json` (`jsonl-export-v1`, written
  * last). Lines are sorted by the SequenceFile key (`String.compareTo`, i.e. UTF-16 code unit
  * order), then by the JSON text; a line is the stored value unchanged. No clock, no host, no
  * random value: the same run directory gives the same bytes.
  *
  * No cluster and no new library: the Hadoop client classes already on the classpath only.
  */
object Phase4JsonlExport {

  /** Bumped to /2 when `works.jsonl` was added (the output SET changed). The manifest SCHEMA stays
    * `jsonl-export-v1`: no field was added, removed or redefined, and the change is additive for a
    * consumer that reads the three older files or iterates `files` by name.
    */
  val Version = "hadoop-jsonl-export/2"
  val ManifestSchema = "jsonl-export-v1"
  val ManifestName = "export-manifest.json"

  /** Output file name -> (run export stream, core schema read for validation). */
  final case class Spec(file: String, stream: String, contract: String)
  val Specs: Vector[Spec] = Vector(
    Spec("selected-works.jsonl", Streams.SelectedWorks, "WorkRecord"),
    Spec("match-candidates.jsonl", Streams.MatchCandidates, "MatchCandidate"),
    Spec("pair-candidates.jsonl", Streams.PairCandidates, "CoauthorPairCandidate"),
    // Appended last on purpose: the three files above keep their bytes and their manifest order.
    Spec("works.jsonl", Streams.Works, "WorkRecord")
  )

  final case class FileInfo(file: String, lines: Int, sha256: String)
  final case class ExportResult(
      runId: String,
      files: Vector[FileInfo],
      manifestPath: Path
  )

  private def sha256(bytes: Array[Byte]): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).map("%02x".format(_)).mkString

  private def validate(contract: String, json: String): Either[String, Unit] = {
    def msg(vs: Vector[Violation]): String = vs.take(2).mkString("; ")
    contract match {
      case "WorkRecord"     => Contracts.read[WorkRecord](json).left.map(msg).map(_ => ())
      case "MatchCandidate" => Contracts.read[MatchCandidate](json).left.map(msg).map(_ => ())
      case "CoauthorPairCandidate" =>
        Contracts.read[CoauthorPairCandidate](json).left.map(msg).map(_ => ())
      case other => Left(s"unknown contract $other")
    }
  }

  /** Lists a directory and closes the underlying stream (no change to which paths are returned). */
  private def listAll(dir: Path): Vector[Path] =
    scala.util.Using.resource(Files.list(dir))(_.iterator().asScala.toVector)

  private def partFiles(dir: Path): Vector[Path] =
    listAll(dir)
      .filter(p =>
        Files.isRegularFile(p) && {
          val n = p.getFileName.toString
          !n.startsWith("_") && !n.startsWith(".")
        }
      )
      .sortBy(_.getFileName.toString)

  private def readRows(conf: Configuration, f: Path): Vector[(String, String)] = {
    val r = new SequenceFile.Reader(conf, SequenceFile.Reader.file(new HPath(f.toUri)))
    try {
      val k = new Text
      val v = new Text
      val rows = Vector.newBuilder[(String, String)]
      while (r.next(k, v)) rows += ((k.toString, v.toString))
      rows.result()
    } finally r.close()
  }

  /** Total: any I/O failure (unreadable input, bad output path) becomes a `Left`, never an
    * exception.
    */
  def exportRun(runDir: Path, outDir: Path): Either[String, ExportResult] =
    exportRun(runDir, outDir, (p, b) => { Files.write(p, b); () })

  /** As above with an injectable file writer (tests use it to fail part-way) and an injectable spec
    * list (tests use it to reproduce the earlier three-file output set and compare bytes).
    */
  private[hadoop] def exportRun(
      runDir: Path,
      outDir: Path,
      writer: (Path, Array[Byte]) => Unit,
      specs: Vector[Spec] = Specs
  ): Either[String, ExportResult] =
    try exportRunUnchecked(runDir, outDir, writer, specs)
    catch {
      case scala.util.control.NonFatal(e) =>
        Left(s"cannot read or write (${e.getClass.getSimpleName}): ${e.getMessage}")
    }

  /** `outDir` must be absent or an empty directory, and its nearest existing ancestor a directory.
    */
  private def checkOutput(outDir: Path): Option[String] = {
    val abs = outDir.toAbsolutePath.normalize
    if (Files.exists(abs) && !Files.isDirectory(abs))
      Some(s"output path $outDir exists and is not a directory (never overwritten)")
    else {
      val ancestor = Iterator.iterate(abs)(_.getParent).takeWhile(_ != null).find(Files.exists(_))
      if (ancestor.exists(a => !Files.isDirectory(a)))
        Some(s"output path $outDir has a parent that is not a directory: ${ancestor.get}")
      else None
    }
  }

  private def exportRunUnchecked(
      runDir: Path,
      outDir: Path,
      writer: (Path, Array[Byte]) => Unit,
      specs: Vector[Spec]
  ): Either[String, ExportResult] = {
    val success = runDir.resolve("_SUCCESS")
    val manifestFile = runDir.resolve("_run-manifest.json")
    if (!Files.isDirectory(runDir)) Left(s"not a directory: $runDir")
    else if (checkOutput(outDir).isDefined) Left(checkOutput(outDir).get)
    else if (!Files.isRegularFile(success))
      Left(s"$runDir is not a complete Phase 4 run: no _SUCCESS (refusing to export a partial run)")
    else if (!Files.isRegularFile(manifestFile))
      Left(s"$runDir is not a Phase 4 run directory: no _run-manifest.json")
    else {
      val manifestBytes = Files.readAllBytes(manifestFile)
      val parsed =
        try Right(ujson.read(new String(manifestBytes, StandardCharsets.UTF_8)))
        catch {
          case scala.util.control.NonFatal(e) =>
            Left(s"_run-manifest.json is not JSON: ${e.getMessage}")
        }
      parsed.flatMap { m =>
        val schema = m.obj.get("manifestSchemaVersion").flatMap(_.strOpt)
        val runId = m.obj.get("runId").flatMap(_.strOpt)
        val dirName = runDir.getFileName.toString
        if (!schema.contains(PipelineDriver.ManifestSchema))
          Left(
            s"$runDir: foreign manifest (manifestSchemaVersion ${schema.getOrElse("absent")}, expected ${PipelineDriver.ManifestSchema})"
          )
        else if (!runId.contains(dirName))
          Left(
            s"$runDir: manifest runId ${runId.getOrElse("absent")} does not match the directory name $dirName"
          )
        else if (Files.exists(outDir) && listAll(outDir).nonEmpty)
          Left(s"output directory $outDir exists and is not empty (never overwritten)")
        else exportChecked(runDir, outDir, m, runId.get, sha256(manifestBytes), writer, specs)
      }
    }
  }

  /** Removes only what this run created: the output files it attempted to write (the directory was
    * empty or absent, so they cannot be pre-existing) and the directories it created, deepest
    * first, each with a non-recursive delete that fails on a non-empty directory. Any leftover (a
    * failed delete, or a file that appeared meanwhile) is reported by path and left alone. Returns
    * the sentence for the error message.
    */
  private def cleanup(files: Vector[Path], createdDirs: Vector[Path], outDir: Path): String = {
    val left = Vector.newBuilder[Path]
    files.foreach { f =>
      try Files.deleteIfExists(f)
      catch { case scala.util.control.NonFatal(_) => left += f }
    }
    createdDirs.foreach { d => // deepest first (parents come later in the list)
      try Files.deleteIfExists(d)
      catch { case scala.util.control.NonFatal(_) => left += d }
    }
    val remaining = left.result()
    if (remaining.isEmpty) "partial output created by this run was removed"
    else
      s"PARTIAL OUTPUT REMAINS at $outDir (could not remove: ${remaining.mkString(", ")}); remove it by hand before re-running"
  }

  private def exportChecked(
      runDir: Path,
      outDir: Path,
      m: ujson.Value,
      runId: String,
      manifestSha: String,
      writer: (Path, Array[Byte]) => Unit,
      specs: Vector[Spec]
  ): Either[String, ExportResult] = {
    val conf = new Configuration()
    conf.set("fs.defaultFS", "file:///")
    // Read and validate everything first; write only when every stream is valid.
    val loaded: Either[String, Vector[(Spec, Vector[String])]] =
      specs.foldLeft[Either[String, Vector[(Spec, Vector[String])]]](Right(Vector.empty)) {
        case (acc, spec) =>
          acc.flatMap { done =>
            val dir = runDir.resolve(spec.stream)
            if (!Files.isDirectory(dir))
              Left(s"$runDir: missing export stream directory ${spec.stream}")
            else {
              val parts = partFiles(dir)
              if (parts.isEmpty) Left(s"$dir: no part files")
              else {
                val rows =
                  try Right(parts.flatMap(readRows(conf, _)))
                  catch {
                    case scala.util.control.NonFatal(e) =>
                      Left(s"$dir: not a readable SequenceFile<Text,Text>: ${e.getMessage}")
                  }
                rows.flatMap { rs =>
                  val sorted = rs.sortBy((k, v) => (k, v))
                  val bad = sorted.view
                    .map((k, v) => validate(spec.contract, v).left.map(e => s"key $k: $e"))
                    .collectFirst { case Left(e) => e }
                  bad match {
                    case Some(e) => Left(s"${spec.stream}: invalid ${spec.contract} ($e)")
                    case None    =>
                      val badLine = sorted.find((_, v) => v.contains('\n') || v.contains('\r'))
                      badLine.fold[Either[String, Vector[(Spec, Vector[String])]]](
                        Right(done :+ (spec -> sorted.map(_._2)))
                      )(b => Left(s"${spec.stream}: value of key ${b._1} contains a line break"))
                  }
                }
              }
            }
          }
      }
    loaded.flatMap { all =>
      // Cleanup bookkeeping: outDir was absent or empty at entry, so every path below it that
      // exists after a failure was created by this run. Only those are ever removed.
      val absOut = outDir.toAbsolutePath.normalize
      val createdDirs: Vector[Path] =
        Iterator.iterate(absOut)(_.getParent).takeWhile(p => p != null && !Files.exists(p)).toVector
      val targets = Vector.newBuilder[Path]
      try {
        Files.createDirectories(outDir)
        val infos = all.map { (spec, lines) =>
          val bytes = lines.map(_ + "\n").mkString.getBytes(StandardCharsets.UTF_8)
          val target = outDir.resolve(spec.file)
          targets += target
          writer(target, bytes)
          FileInfo(spec.file, lines.size, sha256(bytes))
        }
        val rv = m.obj.get("ruleVersions").getOrElse(ujson.Obj())
        val manifest = ujson.Obj(
          "exportManifestSchemaVersion" -> ManifestSchema,
          "exportVersion" -> Version,
          "inputRunId" -> runId,
          "inputRunDirectory" -> runDir.toAbsolutePath.normalize.toString,
          "inputRunManifestSha256" -> manifestSha,
          "datasetSnapshot" -> m.obj.get("datasetSnapshot").getOrElse(ujson.Null),
          "pipelineExecutor" -> m.obj.get("executor").getOrElse(ujson.Null),
          "ruleVersions" -> rv,
          "blockingRuleVersion" -> rv.obj.get("blocking").getOrElse(ujson.Null),
          "featureVersion" -> BlockingLogic.FeatureVersion,
          "sort" -> "SequenceFile key (String.compareTo), then JSON text",
          "files" -> ujson.Arr.from(all.zip(infos).map { case ((spec, _), i) =>
            ujson.Obj(
              "file" -> i.file,
              "sourceStream" -> spec.stream,
              "contract" -> spec.contract,
              "lines" -> i.lines,
              "sha256" -> i.sha256
            )
          })
        )
        val mp = outDir.resolve(ManifestName)
        targets += mp
        writer(mp, (ujson.write(manifest, indent = 2) + "\n").getBytes(StandardCharsets.UTF_8))
        Right(ExportResult(runId, infos, mp))
      } catch {
        case scala.util.control.NonFatal(e) =>
          Left(s"write failed: ${e.getMessage}; ${cleanup(targets.result(), createdDirs, absOut)}")
      }
    }
  }

  private val Usage =
    "usage: Phase4JsonlExport --run-dir <outputRoot>/<snapshot>/<runId> --output <new or empty dir>"

  /** Strict parser: exactly `--run-dir <v>` and `--output <v>`, each once. An unknown flag (also
    * the `--output=...` form), a stray argument, a flag without a value (last, or followed by
    * another `--` flag) and a repeated flag are usage errors; nothing is defaulted or ignored.
    */
  def parseArgs(args: Seq[String]): Either[String, (String, String)] = {
    val valueFlags = Set("--run-dir", "--output")
    @scala.annotation.tailrec
    def go(i: Int, acc: Map[String, String]): Either[String, Map[String, String]] =
      if (i >= args.length) Right(acc)
      else {
        val a = args(i)
        if (valueFlags.contains(a)) {
          if (acc.contains(a)) Left(s"$a given more than once")
          else if (i + 1 >= args.length || args(i + 1).startsWith("--")) Left(s"$a needs a value")
          else go(i + 2, acc.updated(a, args(i + 1)))
        } else if (a.startsWith("--")) Left(s"unknown argument '$a'")
        else Left(s"unexpected argument '$a'")
      }
    go(0, Map.empty).flatMap { m =>
      (m.get("--run-dir"), m.get("--output")) match {
        case (Some(r), Some(o)) => Right((r, o))
        case (None, _)          => Left("missing --run-dir")
        case (_, None)          => Left("missing --output")
      }
    }
  }

  def main(args: Array[String]): Unit =
    parseArgs(args.toSeq) match {
      case Left(why) =>
        System.err.println(s"usage error: $why")
        System.err.println(Usage)
        sys.exit(2)
      case Right((run, out)) =>
        val outcome = (try Right((Paths.get(run), Paths.get(out)))
        catch {
          case scala.util.control.NonFatal(e) => Left(s"invalid path argument: ${e.getMessage}")
        }).flatMap((rp, op) => exportRun(rp, op))
        outcome match {
          case Right(r) =>
            r.files.foreach(f => println(s"${f.file} lines=${f.lines} sha256=${f.sha256}"))
            println(s"export manifest: ${r.manifestPath} (input run ${r.runId})")
            sys.exit(0)
          case Left(why) =>
            System.err.println(s"export failed: $why")
            sys.exit(2)
        }
    }
}
