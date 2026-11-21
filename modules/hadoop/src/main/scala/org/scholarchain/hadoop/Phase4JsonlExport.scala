package org.scholarchain.hadoop

import java.io.{BufferedOutputStream, OutputStream}
import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, Paths}
import java.security.MessageDigest

import org.apache.hadoop.conf.Configuration
import org.apache.hadoop.fs.{ChecksumFileSystem, FileStatus, FileSystem, Path => HPath}
import org.apache.hadoop.io.{SequenceFile, Text}
import org.scholarchain.core.*

/** Deterministic JSON-lines export of the Phase 4 output of ONE pipeline run, for consumers that
  * cannot read SequenceFiles (the entity-resolution `Phase4Intake` reads JSON lines, bare or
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
  * deleted; every file is created with `create(path, overwrite = false)`; if a write fails, the
  * export TRIES to remove only the files and directories this run created, and every one it cannot
  * remove, and every entry it did not create, is reported by path as `PARTIAL OUTPUT REMAINS`; see
  * the object-store note below): `selected-works.jsonl`, `match-candidates.jsonl`,
  * `pair-candidates.jsonl`, `works.jsonl` and `export-manifest.json` (`jsonl-export-v1`, written
  * last). Lines are sorted by the SequenceFile key (`String.compareTo`, i.e. UTF-16 code unit
  * order), then by the JSON text; a line is the stored value unchanged. No clock, no host, no
  * random value: the same run directory gives the same bytes.
  *
  * File access goes through the Hadoop `FileSystem` API (P15-WO-01), so the run directory and the
  * output may be local paths or `s3://` (EMRFS on EMR); `PipelineDriver --export-jsonl-root` runs
  * this export in the same step as the pipeline. A local path is accessed through the RAW local
  * file system (no `.crc` side files are written, so the output holds exactly the five files),
  * while SequenceFile parts are read through the configuration's file system (checksums verified as
  * before). On an object store (`s3`, `s3a`, `s3n`) there are no directories: nothing is created
  * with `mkdirs` and no directory is removed; after a failed write only the files this run created
  * are deleted, where the store allows it. On EMR it does not: the instance role may not delete
  * `*.jsonl` or `export-manifest.json` (`emr_delete` in `infra/terraform/modules/workflow`), so the
  * partial objects STAY, the message says `PARTIAL OUTPUT REMAINS at <dir> (could not remove:
  * ...)`, a re-run of the same attempt is refused, and recovery is a new `--attempt` or a human
  * cleanup (module README).
  *
  * MEMORY (P15-WO-01a). The export does not hold a stream, a file or the run in memory. Pass 1, per
  * stream in file order: the parts are read and sorted by `ExternalRowSort` (a bounded sort buffer,
  * default `ExternalRowSort.DefaultBudgetBytes`, spilled as compressed run files to a private
  * temporary directory, then merged); the merged rows are validated in sorted order and the file's
  * line count and sha256 computed. Pass 2 writes each file by streaming the merged rows again, then
  * the manifest. `verifyExportFs` runs pass 1 and compares each existing file by a streamed sha256.
  * The order is the same total order as before (key, then value, by `String.compareTo`), so the
  * bytes are the same. The temporary directory is created under `SpillDirKey` (default
  * `java.io.tmpdir`) and deleted when the export ends, also on failure; every removal is attempted
  * and whatever remains is reported as `TEMPORARY FILES REMAIN` (P15-WO-01b).
  *
  * No cluster and no new library: the Hadoop client classes already on the classpath only.
  */
object Phase4JsonlExport {

  /** Bumped to /2 when `works.jsonl` was added (the output SET changed). The manifest SCHEMA stays
    * `jsonl-export-v1`: no field was added, removed or redefined, and the change is additive for a
    * consumer that reads the three older files or iterates `files` by name. P15-WO-01 (FileSystem
    * API, driver option) changed neither the file set nor the bytes, so the version stays /2.
    */
  val Version = "hadoop-jsonl-export/2"
  val ManifestSchema = "jsonl-export-v1"
  val ManifestName = "export-manifest.json"

  /** The curated table the export is written to (`curated/hadoop/<snapshot>/<run>/phase4-jsonl/`,
    * the entity-resolution batch job's `InputTable`).
    */
  val TableName = "phase4-jsonl"

  /** Configuration key: the sort buffer per stream, in estimated heap bytes (positive). */
  val SortBufferKey = "scholarchain.jsonl-export.sort-buffer-bytes"

  /** Configuration key: the local directory that receives the private temporary spill directory. */
  val SpillDirKey = "scholarchain.jsonl-export.spill-dir"

  /** Sort and spill settings of one export (not part of the output; the bytes do not depend on
    * them).
    */
  private[hadoop] final case class SortOptions(
      budgetBytes: Long = ExternalRowSort.DefaultBudgetBytes,
      spillDir: Path = Paths.get(System.getProperty("java.io.tmpdir")),
      maxFanIn: Int = ExternalRowSort.DefaultMaxFanIn
  )

  private[hadoop] object SortOptions {
    def from(conf: Configuration): SortOptions = {
      val budget = conf.getLong(SortBufferKey, ExternalRowSort.DefaultBudgetBytes)
      if (budget <= 0) throw new IllegalArgumentException(s"$SortBufferKey must be positive")
      val dir = Option(conf.getTrimmed(SpillDirKey)).filter(_.nonEmpty)
      SortOptions(budget, dir.map(Paths.get(_)).getOrElse(SortOptions().spillDir))
    }
  }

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

  /** Test seam (P15-WO-01b): wraps the pass-2 (write) row iterator of each file, so a test can make
    * pass 2 differ from pass 1. Every production entry point uses `NoTap` (the iterator itself).
    */
  private[hadoop] type Pass2Tap = (Spec, ExternalRowSort.RowIterator) => ExternalRowSort.RowIterator
  private[hadoop] val NoTap: Pass2Tap = (_, it) => it

  /** `manifestPath`: the written (or verified) `export-manifest.json`, as a local path or a URI. */
  final case class ExportResult(
      runId: String,
      files: Vector[FileInfo],
      manifestPath: String
  )

  private def hex(digest: Array[Byte]): String = digest.map("%02x".format(_)).mkString

  private def sha256(bytes: Array[Byte]): String =
    hex(MessageDigest.getInstance("SHA-256").digest(bytes))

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

  // ---- file-system access -----------------------------------------------------------------------

  /** One file system as the export uses it. A `ChecksumFileSystem` (the local file system) is
    * replaced by its raw file system, so no `.crc` side file is ever created next to an output.
    * `readConf` reads the SequenceFile parts (through the configured file system of the path).
    */
  private[hadoop] final class Store private (val fs: FileSystem, val readConf: Configuration) {

    /** Object stores have no real directories: no `mkdirs`, no directory removal. */
    val realDirectories: Boolean =
      !Set("s3", "s3a", "s3n").contains(Option(fs.getUri.getScheme).getOrElse("").toLowerCase)

    def qualify(p: HPath): HPath = fs.makeQualified(p)

    def status(p: HPath): Option[FileStatus] =
      try Some(fs.getFileStatus(p))
      catch { case _: java.io.FileNotFoundException => None }

    def exists(p: HPath): Boolean = status(p).isDefined
    def isDirectory(p: HPath): Boolean = status(p).exists(_.isDirectory)
    def isFile(p: HPath): Boolean = status(p).exists(_.isFile)
    def list(dir: HPath): Vector[FileStatus] = fs.listStatus(dir).toVector

    def readAll(p: HPath): Array[Byte] = {
      val in = fs.open(p)
      try in.readAllBytes()
      finally in.close()
    }

    /** sha256 of a file, read as a stream (the file is never held in memory). */
    def digest(p: HPath): String = {
      val md = MessageDigest.getInstance("SHA-256")
      val in = fs.open(p)
      try {
        val buf = new Array[Byte](64 * 1024)
        var n = in.read(buf)
        while (n >= 0) {
          md.update(buf, 0, n)
          n = in.read(buf)
        }
      } finally in.close()
      hex(md.digest())
    }

    /** Create-only open: an existing file is never overwritten (`overwrite = false`). */
    def createNew(p: HPath): OutputStream = fs.create(p, false)

    def mkdirs(p: HPath): Unit =
      if (!fs.mkdirs(p)) throw new java.io.IOException(s"cannot create directory ${show(p)}")

    /** Non-recursive delete: a non-empty directory is refused (an exception), never emptied. */
    def deleteIfExists(p: HPath): Unit =
      if (exists(p) && !fs.delete(p, false))
        throw new java.io.IOException(s"cannot remove ${show(p)}")
  }

  private[hadoop] object Store {
    def forPath(conf: Configuration, p: HPath): Store = {
      val fs = p.getFileSystem(conf) match {
        case c: ChecksumFileSystem => c.getRawFileSystem
        case other                 => other
      }
      new Store(fs, conf)
    }
  }

  /** A local path as the local absolute path (as `Path.toAbsolutePath.normalize` gives it); any
    * other scheme as the URI.
    */
  private[hadoop] def show(p: HPath): String =
    if (Option(p.toUri.getScheme).contains("file")) Paths.get(p.toUri).toString else p.toString

  private def localConf(): Configuration = {
    val conf = new Configuration()
    conf.set("fs.defaultFS", "file:///")
    conf
  }

  private def localPath(p: Path): HPath =
    new HPath("file", null, p.toAbsolutePath.normalize.toString)

  // ---- entry points -----------------------------------------------------------------------------

  /** Local entry (the command line). Total: any I/O failure (unreadable input, bad output path)
    * becomes a `Left`, never an exception.
    */
  def exportRun(runDir: Path, outDir: Path): Either[String, ExportResult] =
    guarded {
      val conf = localConf()
      val (in, out, r, o) = stores(conf, localPath(runDir), localPath(outDir))
      exportWith(in, out, r, o, out.createNew, Specs, SortOptions(), NoTap)
    }

  /** As above with an injectable create-only file opener (tests use it to fail part-way or to
    * simulate a racing writer), an injectable spec list (tests use it to reproduce the earlier
    * three-file output set and compare bytes), sort settings (tests force spills with a tiny
    * buffer) and a pass-2 tap (tests make the write pass differ from the validation pass).
    */
  private[hadoop] def exportRun(
      runDir: Path,
      outDir: Path,
      open: Path => OutputStream,
      specs: Vector[Spec] = Specs,
      opts: SortOptions = SortOptions(),
      tap: Pass2Tap = NoTap
  ): Either[String, ExportResult] =
    guarded {
      val conf = localConf()
      val (in, out, r, o) = stores(conf, localPath(runDir), localPath(outDir))
      exportWith(in, out, r, o, p => open(Paths.get(p.toUri)), specs, opts, tap)
    }

  /** Hadoop `FileSystem` entry (P15-WO-01): `runDir` and `outDir` are paths or URIs of any file
    * system the configuration knows (`s3://` through EMRFS on EMR, local paths otherwise; the two
    * may be on different file systems or buckets). Same checks, same bytes as `exportRun`. Sort
    * settings from `SortBufferKey` and `SpillDirKey` (defaults when unset).
    */
  def exportRunFs(
      conf: Configuration,
      runDir: String,
      outDir: String
  ): Either[String, ExportResult] =
    guarded {
      val (in, out, r, o) = stores(conf, new HPath(runDir), new HPath(outDir))
      exportWith(in, out, r, o, out.createNew, Specs, SortOptions.from(conf), NoTap)
    }

  /** Checks an existing, non-empty `outDir` against what `exportRunFs` would write for `runDir`:
    * the run checks of the export, then exactly the five files, each with the bytes the export
    * would write now (so also the manifest), compared by a streamed sha256 of each existing file
    * (no file is held in memory). Writes nothing. Used by the driver when a complete run is re-run
    * with its export already present.
    */
  def verifyExportFs(
      conf: Configuration,
      runDir: String,
      outDir: String
  ): Either[String, ExportResult] =
    guarded {
      val (in, out, r, o) = stores(conf, new HPath(runDir), new HPath(outDir))
      checkRun(in, r).flatMap { (m, runId, manifestSha) =>
        withPrepared(in, r, Specs, SortOptions.from(conf)) { prepared =>
          val infos = prepared.map(_.info)
          val manifest = manifestBytes(r, m, runId, manifestSha, Specs, infos)
          val expected = infos.map(i => i.file -> i.sha256) :+ (ManifestName -> sha256(manifest))
          val names = expected.map(_._1)
          val present =
            if (out.isDirectory(o)) out.list(o).map(_.getPath.getName).sorted else Vector.empty
          if (present != names.sorted)
            Left(
              s"${show(o)} holds ${present.mkString(", ")}; expected exactly ${names.sorted.mkString(", ")}"
            )
          else
            expected
              .collectFirst {
                case (name, sha) if out.digest(new HPath(o, name)) != sha =>
                  s"${show(o)}/$name differs from the export of ${show(r)}"
              }
              .toLeft(ExportResult(runId, infos, show(new HPath(o, ManifestName))))
        }
      }
    }

  /** `None` when `outDir` may receive an export (absent, or an empty directory under directory
    * ancestors); otherwise why not. Writes nothing.
    */
  def targetProblem(conf: Configuration, outDir: String): Option[String] =
    guarded {
      val p = new HPath(outDir)
      val out = Store.forPath(conf, p)
      val o = out.qualify(p)
      Right(checkOutput(out, o).orElse(nonEmpty(out, o)))
    }.fold(Some(_), identity)

  /** True when `outDir` is a directory with at least one entry (false on any I/O failure; the
    * export then reports the failure itself).
    */
  def isNonEmptyDirectory(conf: Configuration, outDir: String): Boolean =
    guarded {
      val p = new HPath(outDir)
      val out = Store.forPath(conf, p)
      val o = out.qualify(p)
      Right(out.isDirectory(o) && out.list(o).nonEmpty)
    }.getOrElse(false)

  private def guarded[A](body: => Either[String, A]): Either[String, A] =
    try body
    catch {
      case scala.util.control.NonFatal(e) =>
        Left(s"cannot read or write (${e.getClass.getSimpleName}): ${e.getMessage}")
    }

  private def stores(conf: Configuration, runDir: HPath, outDir: HPath) = {
    val in = Store.forPath(conf, runDir)
    val out = Store.forPath(conf, outDir)
    (in, out, in.qualify(runDir), out.qualify(outDir))
  }

  // ---- checks -----------------------------------------------------------------------------------

  /** `outDir` must be absent or a directory, and (on a file system with real directories) its
    * nearest existing ancestor a directory. On an object store the ancestors are not probed: they
    * are key prefixes, not directories, and probing them would need read and list rights above the
    * export prefix (on EMR the instance role may list keys under `curated/hadoop/` only).
    */
  private def checkOutput(out: Store, outDir: HPath): Option[String] =
    if (out.exists(outDir) && !out.isDirectory(outDir))
      Some(s"output path ${show(outDir)} exists and is not a directory (never overwritten)")
    else if (!out.realDirectories) None
    else {
      val ancestor =
        Iterator.iterate(outDir)(_.getParent).takeWhile(_ != null).find(out.exists(_))
      if (ancestor.exists(a => !out.isDirectory(a)))
        Some(
          s"output path ${show(outDir)} has a parent that is not a directory: ${show(ancestor.get)}"
        )
      else None
    }

  private def nonEmpty(out: Store, outDir: HPath): Option[String] =
    Option.when(out.exists(outDir) && out.list(outDir).nonEmpty)(
      s"output directory ${show(outDir)} exists and is not empty (never overwritten)"
    )

  /** The run checks: `_SUCCESS`, `_run-manifest.json` of this schema, `runId` = directory name.
    * Returns the parsed manifest, the run ID and the manifest's sha256.
    */
  private def checkRun(
      in: Store,
      runDir: HPath
  ): Either[String, (ujson.Value, String, String)] = {
    val rd = show(runDir)
    if (!in.isDirectory(runDir)) Left(s"not a directory: $rd")
    else if (!in.isFile(new HPath(runDir, "_SUCCESS")))
      Left(s"$rd is not a complete Phase 4 run: no _SUCCESS (refusing to export a partial run)")
    else if (!in.isFile(new HPath(runDir, "_run-manifest.json")))
      Left(s"$rd is not a Phase 4 run directory: no _run-manifest.json")
    else parseRunManifest(in, runDir)
  }

  private def parseRunManifest(
      in: Store,
      runDir: HPath
  ): Either[String, (ujson.Value, String, String)] = {
    val rd = show(runDir)
    val manifestBytes = in.readAll(new HPath(runDir, "_run-manifest.json"))
    val parsed =
      try Right(ujson.read(new String(manifestBytes, StandardCharsets.UTF_8)))
      catch {
        case scala.util.control.NonFatal(e) =>
          Left(s"_run-manifest.json is not JSON: ${e.getMessage}")
      }
    parsed.flatMap { m =>
      val schema = m.obj.get("manifestSchemaVersion").flatMap(_.strOpt)
      val runId = m.obj.get("runId").flatMap(_.strOpt)
      val dirName = runDir.getName
      if (!schema.contains(PipelineDriver.ManifestSchema))
        Left(
          s"$rd: foreign manifest (manifestSchemaVersion ${schema.getOrElse("absent")}, expected ${PipelineDriver.ManifestSchema})"
        )
      else if (!runId.contains(dirName))
        Left(
          s"$rd: manifest runId ${runId.getOrElse("absent")} does not match the directory name $dirName"
        )
      else Right((m, runId.get, sha256(manifestBytes)))
    }
  }

  /** The checks in their original order (P5): run directory, output path, `_SUCCESS`, manifest,
    * output emptiness; then read and validate everything (pass 1); then write (pass 2).
    */
  private def exportWith(
      in: Store,
      out: Store,
      runDir: HPath,
      outDir: HPath,
      open: HPath => OutputStream,
      specs: Vector[Spec],
      opts: SortOptions,
      tap: Pass2Tap
  ): Either[String, ExportResult] =
    if (!in.isDirectory(runDir)) Left(s"not a directory: ${show(runDir)}")
    else
      checkOutput(out, outDir).toLeft(()).flatMap { _ =>
        checkRun(in, runDir).flatMap { (m, runId, manifestSha) =>
          nonEmpty(out, outDir).toLeft(()).flatMap { _ =>
            withPrepared(in, runDir, specs, opts) { prepared =>
              write(out, runDir, outDir, m, runId, manifestSha, prepared, open, tap)
            }
          }
        }
      }

  // ---- pass 1: read, sort (bounded), validate, digest ------------------------------------------

  /** One stream after pass 1: its rows sorted (on local disk, readable again) and its `FileInfo`.
    */
  private final class Prepared(val spec: Spec, val rows: ExternalRowSort, val info: FileInfo)

  /** A failure to read a SequenceFile part (as opposed to a failure of the local sort spill). */
  private final class ReadFailure(cause: Throwable) extends Exception(cause)

  private def readRows(conf: Configuration, f: HPath, sink: (String, String) => Unit): Unit = {
    val r =
      try new SequenceFile.Reader(conf, SequenceFile.Reader.file(f))
      catch { case scala.util.control.NonFatal(e) => throw new ReadFailure(e) }
    var failed = false
    try {
      val k = new Text
      val v = new Text
      def more(): Boolean =
        try r.next(k, v)
        catch { case scala.util.control.NonFatal(e) => throw new ReadFailure(e) }
      while (more()) sink(k.toString, v.toString)
    } catch {
      case t: Throwable =>
        failed = true
        throw t
    } finally
      try r.close()
      catch {
        case scala.util.control.NonFatal(e) if !failed => throw new ReadFailure(e)
        case scala.util.control.NonFatal(_)            => ()
      }
  }

  /** Pass 1 over every stream, in spec order, inside a private temporary directory that is deleted
    * (with every run file) when `body` returns or fails. Nothing is written to the output here.
    *
    * Removal attempts every run file of every stream, then the directory (P15-WO-01b). Whatever
    * cannot be removed is reported by path as `TEMPORARY FILES REMAIN: ...`: appended to the
    * message of a `Left`; on stderr for a `Right` (the export itself is complete and is not turned
    * into a failure) and when pass 1 or `body` throws (the exception is rethrown unchanged).
    */
  private def withPrepared[A](
      in: Store,
      runDir: HPath,
      specs: Vector[Spec],
      opts: SortOptions
  )(body: Vector[Prepared] => Either[String, A]): Either[String, A] = {
    val tmp = Files.createTempDirectory(opts.spillDir, "phase4-jsonl-export-")
    val sorters = scala.collection.mutable.ArrayBuffer.empty[ExternalRowSort]
    def removeTemp(): Option[String] = {
      val files = sorters.toVector.flatMap(_.release())
      val dirLeft =
        try { Files.deleteIfExists(tmp); false }
        catch { case scala.util.control.NonFatal(_) => true }
      val left = (files ++ Option.when(dirLeft)(tmp)).map(_.toString)
      Option.when(left.nonEmpty)(
        s"TEMPORARY FILES REMAIN: could not remove ${left.mkString(", ")} (remove by hand)"
      )
    }
    def warn(note: String): Unit =
      try Console.err.println(s"jsonl export: $note")
      catch { case scala.util.control.NonFatal(_) => () }
    val result =
      try {
        val prepared =
          specs.foldLeft[Either[String, Vector[Prepared]]](Right(Vector.empty)) { (acc, spec) =>
            acc.flatMap { done =>
              val sorter = new ExternalRowSort(tmp, opts.budgetBytes, opts.maxFanIn)
              sorters += sorter
              prepareStream(in, runDir, spec, sorter).map(info =>
                done :+ new Prepared(spec, sorter, info)
              )
            }
          }
        prepared.flatMap(body)
      } catch {
        case t: Throwable =>
          try removeTemp().foreach(warn)
          catch { case scala.util.control.NonFatal(_) => () }
          throw t
      }
    removeTemp() match {
      case None       => result
      case Some(note) =>
        result match {
          case Left(why) => Left(s"$why; $note")
          case right     => warn(note); right
        }
    }
  }

  /** Reads every part of one stream into `sorter`, then scans the sorted rows once: the first
    * invalid value in sorted order fails the stream (as before), else the first value with a line
    * break; otherwise the line count and sha256 of the file the export will write.
    */
  private def prepareStream(
      in: Store,
      runDir: HPath,
      spec: Spec,
      sorter: ExternalRowSort
  ): Either[String, FileInfo] = {
    val dir = new HPath(runDir, spec.stream)
    if (!in.isDirectory(dir))
      Left(s"${show(runDir)}: missing export stream directory ${spec.stream}")
    else {
      val parts = in
        .list(dir)
        .filter(st =>
          st.isFile && {
            val n = st.getPath.getName
            !n.startsWith("_") && !n.startsWith(".")
          }
        )
        .map(_.getPath)
        .sortBy(_.getName)
      if (parts.isEmpty) Left(s"${show(dir)}: no part files")
      else {
        val read =
          try {
            parts.foreach(readRows(in.readConf, _, sorter.add))
            Right(())
          } catch {
            case e: ReadFailure =>
              Left(
                s"${show(dir)}: not a readable SequenceFile<Text,Text>: ${e.getCause.getMessage}"
              )
          }
        read.flatMap { _ =>
          sorter.finish()
          scan(spec, sorter)
        }
      }
    }
  }

  private val Newline = '\n'.toByte

  private def scan(spec: Spec, sorter: ExternalRowSort): Either[String, FileInfo] = {
    val md = MessageDigest.getInstance("SHA-256")
    var lines = 0
    var bad: Option[String] = None
    var lineBreak: Option[String] = None
    val it = sorter.rows()
    try
      while (bad.isEmpty && it.hasNext) {
        val (k, v) = it.next()
        validate(spec.contract, v) match {
          case Left(e)  => bad = Some(s"key $k: $e")
          case Right(_) => ()
        }
        if (lineBreak.isEmpty && (v.contains('\n') || v.contains('\r'))) lineBreak = Some(k)
        md.update(v.getBytes(StandardCharsets.UTF_8))
        md.update(Newline)
        lines += 1
      }
    finally it.close()
    bad match {
      case Some(e) => Left(s"${spec.stream}: invalid ${spec.contract} ($e)")
      case None    =>
        lineBreak.fold[Either[String, FileInfo]](
          Right(FileInfo(spec.file, lines, hex(md.digest())))
        )(k => Left(s"${spec.stream}: value of key $k contains a line break"))
    }
  }

  private def manifestBytes(
      runDir: HPath,
      m: ujson.Value,
      runId: String,
      manifestSha: String,
      specs: Vector[Spec],
      infos: Vector[FileInfo]
  ): Array[Byte] = {
    val rv = m.obj.get("ruleVersions").getOrElse(ujson.Obj())
    val manifest = ujson.Obj(
      "exportManifestSchemaVersion" -> ManifestSchema,
      "exportVersion" -> Version,
      "inputRunId" -> runId,
      "inputRunDirectory" -> show(runDir),
      "inputRunManifestSha256" -> manifestSha,
      "datasetSnapshot" -> m.obj.get("datasetSnapshot").getOrElse(ujson.Null),
      "pipelineExecutor" -> m.obj.get("executor").getOrElse(ujson.Null),
      "ruleVersions" -> rv,
      "blockingRuleVersion" -> rv.obj.get("blocking").getOrElse(ujson.Null),
      "featureVersion" -> BlockingLogic.FeatureVersion,
      "sort" -> "SequenceFile key (String.compareTo), then JSON text",
      "files" -> ujson.Arr.from(specs.zip(infos).map { (spec, i) =>
        ujson.Obj(
          "file" -> i.file,
          "sourceStream" -> spec.stream,
          "contract" -> spec.contract,
          "lines" -> i.lines,
          "sha256" -> i.sha256
        )
      })
    )
    (ujson.write(manifest, indent = 2) + "\n").getBytes(StandardCharsets.UTF_8)
  }

  // ---- pass 2: write ----------------------------------------------------------------------------

  /** Streams the sorted rows of `p` into `os` as `<value>\n` lines (UTF-8) and closes `os`. The
    * bytes equal the earlier whole-file `lines.map(_ + "\n").mkString.getBytes(UTF_8)`: every line
    * boundary is a `\n`, never half of a surrogate pair, so encoding line by line gives the same
    * bytes as encoding the concatenation. The line count and sha256 must equal pass 1.
    */
  private def streamTo(os: OutputStream, p: Prepared, tap: Pass2Tap): Unit = {
    val md = MessageDigest.getInstance("SHA-256")
    var lines = 0
    val buf = new BufferedOutputStream(os, 64 * 1024)
    val it = tap(p.spec, p.rows.rows())
    try
      while (it.hasNext) {
        val b = it.next()._2.getBytes(StandardCharsets.UTF_8)
        buf.write(b)
        buf.write(Newline)
        md.update(b)
        md.update(Newline)
        lines += 1
      }
    finally {
      it.close()
      buf.close()
    }
    val sha = hex(md.digest())
    if (lines != p.info.lines || sha != p.info.sha256)
      throw new java.io.IOException(
        s"${p.spec.file}: the write pass differs from the validation pass ($lines lines, $sha)"
      )
  }

  /** Removes only what this run created: the output files whose create-only open RETURNED (a file
    * whose create failed, for example because another writer created it first, is never touched)
    * and the directories it created, deepest first, each with a non-recursive delete that fails on
    * a non-empty directory. A failed delete (on S3 the EMR role may not delete `*.jsonl` or
    * `export-manifest.json`) and any entry of the output directory this run did not create are
    * reported by path and left alone. Returns the sentence for the error message.
    */
  private def cleanup(
      out: Store,
      files: Vector[HPath],
      createdDirs: Vector[HPath],
      outDir: HPath
  ): String = {
    val left = Vector.newBuilder[HPath]
    (files ++ createdDirs).foreach { p => // directories deepest first (parents come later)
      try out.deleteIfExists(p)
      catch { case scala.util.control.NonFatal(_) => left += p }
    }
    val remaining = left.result()
    val ours = files.map(_.getName).toSet
    val foreign =
      try
        if (out.isDirectory(outDir))
          out.list(outDir).map(_.getPath.getName).filterNot(ours).sorted
        else Vector.empty
      catch { case scala.util.control.NonFatal(_) => Vector.empty }
    if (remaining.isEmpty && foreign.isEmpty) "partial output created by this run was removed"
    else {
      val parts =
        Option.when(remaining.nonEmpty)(
          s"could not remove: ${remaining.map(show).mkString(", ")}"
        ) ++ Option.when(foreign.nonEmpty)(
          s"not created by this run, left alone: ${foreign.mkString(", ")}"
        )
      s"PARTIAL OUTPUT REMAINS at ${show(outDir)} (${parts.mkString("; ")}); a re-run into this folder is refused; remove it by hand before re-running"
    }
  }

  private def write(
      out: Store,
      runDir: HPath,
      outDir: HPath,
      m: ujson.Value,
      runId: String,
      manifestSha: String,
      prepared: Vector[Prepared],
      open: HPath => OutputStream,
      tap: Pass2Tap
  ): Either[String, ExportResult] = {
    // Cleanup bookkeeping: outDir was absent or empty at entry. A file is registered for cleanup
    // only after its create-only open returned, so only files this run created are ever removed
    // (P15-WO-01 review finding 4). An object store has no directories to create or remove.
    val createdDirs: Vector[HPath] =
      if (!out.realDirectories) Vector.empty
      else
        Iterator.iterate(outDir)(_.getParent).takeWhile(p => p != null && !out.exists(p)).toVector
    val targets = Vector.newBuilder[HPath]
    try {
      if (out.realDirectories) out.mkdirs(outDir)
      prepared.foreach { p =>
        val target = new HPath(outDir, p.spec.file)
        val os = open(target)
        targets += target
        streamTo(os, p, tap)
      }
      val infos = prepared.map(_.info)
      val mp = new HPath(outDir, ManifestName)
      val os = open(mp)
      targets += mp
      try os.write(manifestBytes(runDir, m, runId, manifestSha, prepared.map(_.spec), infos))
      finally os.close()
      Right(ExportResult(runId, infos, show(mp)))
    } catch {
      case scala.util.control.NonFatal(e) =>
        Left(
          s"write failed: ${e.getMessage}; ${cleanup(out, targets.result(), createdDirs, outDir)}"
        )
    }
  }

  // ---- command line -----------------------------------------------------------------------------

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
