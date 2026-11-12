package org.scholarchain.core

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, Paths}
import java.security.MessageDigest

import scala.jdk.CollectionConverters.*
import scala.util.Using

/** Test-scope, read-only command (repair 02 step C; review P7-WO-01c round 5 finding 2 (f)): checks
  * one AFFILIATED_WITH Neptune CSV part file with `NeptuneCsv.validateFile` under the run's graph
  * policy (`graphPolicyVersion` of the run's `_load-manifest.json`) and prints, for provenance, the
  * file's sha256, the manifest's run ID, the record count, the rows per `basis` and per
  * `researcherJoin`, and the number of AUTHOR_ENRICHMENT rows with no join basis.
  *
  * It also prints the `contentHash` of the manifest's AFFILIATED_WITH load entry (target NEPTUNE,
  * format CSV) next to the file sha256, and whether the two correspond (review round 7 NIT 4). They
  * are different digests:
  *   - `FILE_SHA256` is the SHA-256 of the bytes of this one part file;
  *   - the entry `contentHash` is `ContentHash.ofFiles` over `<relative name>\t<sha256:file hash>`
  *     of every data file under the entry's path (names starting with `_` or `.` left out), so it
  *     covers the whole table, not one file.
  *
  * They correspond when this file is one of the entry's data files with the same sha256 and the
  * `contentHash` recomputed from those data files equals the manifest value. The tool reports the
  * correspondence; it does not fail on it (the file may be a copy outside the run).
  *
  * Usage (absolute paths): `core/Test/runMain org.scholarchain.core.AffiliatedWithFileReport
  * <part.csv> <_load-manifest.json>`. Fails (non-zero exit) when the file is refused or any
  * AUTHOR_ENRICHMENT row has no `researcherJoin`. It writes nothing.
  */
object AffiliatedWithFileReport {

  /** The tie between one part file and the load entry of its table.
    *
    * @param entryContentHash
    *   the manifest load entry's `contentHash`
    * @param relativeName
    *   the part file's name below the entry path; `None` when the file is not under it
    * @param fileSha256
    *   `sha256:` and the hex SHA-256 of the part file's bytes
    * @param dataFiles
    *   `(relative name, sha256:hash)` of every data file under the entry path, as listed now
    * @param recomputed
    *   `ContentHash.ofFiles(dataFiles)`, or why it could not be computed
    */
  final case class HashTie(
      entryContentHash: String,
      relativeName: Option[String],
      fileSha256: String,
      dataFiles: Vector[(String, String)],
      recomputed: Either[String, String]
  ) {

    /** The part file is one of the entry's data files, with the same bytes. */
    def fileInEntry: Boolean = relativeName.exists(n => dataFiles.contains((n, fileSha256)))

    /** The entry's `contentHash` is recomputed from its data files. */
    def entryHashMatches: Boolean = recomputed == Right(entryContentHash)

    def corresponds: Boolean = fileInEntry && entryHashMatches

    def lines: Vector[String] = Vector(
      s"ENTRY_CONTENT_HASH $entryContentHash",
      "HASH_COVERAGE FILE_SHA256 covers the bytes of this one part file; ENTRY_CONTENT_HASH is " +
        "ContentHash.ofFiles over <relative name>\\t<file sha256> of every data file under the " +
        "entry path (names starting with _ or . left out)",
      s"ENTRY_DATA_FILES ${dataFiles.size}",
      s"FILE_IN_ENTRY ${relativeName.getOrElse("<not under the entry path>")} $fileInEntry",
      s"ENTRY_CONTENT_HASH_RECOMPUTED ${recomputed.fold(why => s"<none: $why>", identity)}",
      s"HASHES_CORRESPOND $corresponds"
    )
  }

  /** `sha256:` and the hex SHA-256 of `bytes`. */
  def sha256(bytes: Array[Byte]): String =
    "sha256:" + Hashing.hex(MessageDigest.getInstance("SHA-256").digest(bytes))

  /** The data files below `dir`, as the producer lists them: recursive, `/`-separated relative
    * names, every name starting with `_` or `.` (and anything below it) left out, sorted by name.
    */
  def dataFiles(dir: Path): Vector[(String, Path)] = {
    def walk(d: Path, prefix: String): Vector[(String, Path)] =
      Using.resource(Files.list(d))(_.iterator.asScala.toVector).flatMap { p =>
        val name = p.getFileName.toString
        if (name.startsWith("_") || name.startsWith(".")) Vector.empty
        else if (Files.isDirectory(p)) walk(p, s"$prefix$name/")
        else Vector((s"$prefix$name", p))
      }
    walk(dir, "").sortBy(_._1)
  }

  /** The tie of the part file `part` (with sha256 `fileSha256`) to the load entry `entry` (JSON),
    * listing the entry's data files from the local filesystem.
    */
  def tie(entry: ujson.Value, part: Path, fileSha256: String): HashTie = {
    val contentHash = entry("contentHash").str
    val paths = entry("paths").arr.toVector.map(_.str)
    def local(p: String): Path = Paths.get(p.stripPrefix("file:")).toAbsolutePath.normalize
    paths match {
      case Vector(p) if !p.contains("://") && Files.isDirectory(local(p)) =>
        val dir = local(p)
        val file = part.toAbsolutePath.normalize
        val rel =
          if (file.startsWith(dir) && file != dir)
            Some(dir.relativize(file).iterator.asScala.map(_.toString).mkString("/"))
          else None
        val files = dataFiles(dir).map((n, f) => (n, sha256(Files.readAllBytes(f))))
        HashTie(
          contentHash,
          rel,
          fileSha256,
          files,
          ContentHash.ofFiles(files).left.map(v => s"${v.path} ${v.message}")
        )
      case Vector(p) =>
        HashTie(contentHash, None, fileSha256, Vector.empty, Left(s"'$p' is not a local directory"))
      case ps =>
        HashTie(
          contentHash,
          None,
          fileSha256,
          Vector.empty,
          Left(s"the entry has ${ps.size} paths; recomputing supports exactly one")
        )
    }
  }

  /** The manifest's AFFILIATED_WITH load entry: target NEPTUNE, format CSV. */
  def csvEntry(manifest: ujson.Value): Either[String, ujson.Value] =
    manifest("entries").arr.toVector.filter(e =>
      e("target").str == LoadTarget.NEPTUNE.toString &&
        e("format").str == OutputFormat.CSV.toString &&
        e("name").str == NeptuneCsv.AffiliatedWithEdges.name
    ) match {
      case Vector(e) => Right(e)
      case es        => Left(s"expected one NEPTUNE CSV AFFILIATED_WITH entry, found ${es.size}")
    }

  def main(args: Array[String]): Unit = {
    require(args.length == 2, "usage: AffiliatedWithFileReport <part.csv> <_load-manifest.json>")
    val bytes = Files.readAllBytes(Paths.get(args(0)))
    val manifest = ujson.read(Files.readAllBytes(Paths.get(args(1))))
    val policy = manifest("graphPolicyVersion").str
    val sha = MessageDigest.getInstance("SHA-256").digest(bytes).map(b => f"$b%02x").mkString
    val layout = NeptuneCsv.AffiliatedWithEdges
    val result = NeptuneCsv.validateFile(layout, bytes, policy)
    val rows = NeptuneCsv
      .parse(new String(bytes, StandardCharsets.UTF_8))
      .fold(v => throw new IllegalStateException(v.toString), identity)
      .drop(1)
    def col(name: String): Int = layout.columnNames.indexOf(name)
    def counts(name: String): String =
      rows
        .groupBy(r => Option(r(col(name))).filter(_.nonEmpty).getOrElse("<empty>"))
        .toVector
        .sortBy(_._1)
        .map((k, rs) => s"$k=${rs.size}")
        .mkString(" ")
    val unjoined = rows.count(r =>
      r(col("basis")) == AffiliationBasis.AUTHOR_ENRICHMENT.toString && r(
        col("researcherJoin")
      ).isEmpty
    )
    println(s"FILE ${args(0)}")
    println(s"FILE_SHA256 $sha")
    println(s"MANIFEST ${args(1)} runId=${manifest("runId").str} graphPolicyVersion=$policy")
    csvEntry(manifest) match {
      case Right(entry) =>
        println(
          s"ENTRY ${LoadTarget.NEPTUNE} ${OutputFormat.CSV} ${layout.name} " +
            s"paths=${entry("paths").arr.map(_.str).mkString(",")} " +
            s"recordCount=${entry("recordCount").num.toLong}"
        )
        tie(entry, Paths.get(args(0)), s"sha256:$sha").lines.foreach(println)
      case Left(why) =>
        println(s"ENTRY <none: $why>")
        println("HASHES_CORRESPOND false")
    }
    val firstLine = new String(bytes, StandardCharsets.UTF_8).linesIterator.nextOption()
    println(s"HEADER_EQUALS_LAYOUT ${firstLine.contains(layout.headerLine)}")
    println(s"VALIDATE_FILE $result")
    println(s"ROWS ${rows.size}")
    println(s"RUN_IDS ${counts("runId")}")
    println(s"BASIS ${counts("basis")}")
    println(s"RESEARCHER_JOIN ${counts("researcherJoin")}")
    println(s"AUTHOR_ENRICHMENT_WITHOUT_BASIS $unjoined")
    if (result.isLeft || unjoined != 0)
      throw new IllegalStateException(s"refused: $result, $unjoined edges without a basis")
  }
}
