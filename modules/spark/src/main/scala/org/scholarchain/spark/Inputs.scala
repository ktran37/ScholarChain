package org.scholarchain.spark

import java.nio.charset.StandardCharsets

import scala.reflect.ClassTag

import org.apache.hadoop.fs.{FileSystem, Path}
import org.apache.hadoop.io.Text
import org.apache.spark.SparkContext
import org.apache.spark.rdd.RDD
import org.scholarchain.core.*

/** How the part files of one Hadoop export are stored. */
enum PartFormat {

  /** `SequenceFile<Text, Text>`, value = one JSON record (the Hadoop run directory). */
  case SequenceFile

  /** Text, one JSON record per line (local fixtures and minimized copies). */
  case JsonLines
}

object PartFormat {
  def parse(s: String): Either[String, PartFormat] = s match {
    case "sequencefile" => Right(SequenceFile)
    case "jsonl"        => Right(JsonLines)
    case other          => Left(s"unknown part format '$other' (sequencefile or jsonl)")
  }
}

/** Raised for an input that cannot be read at all (missing directory, no `_SUCCESS`, no part file,
  * a foreign manifest). A record-level problem is never an exception: it becomes a core
  * `DropRecord`.
  */
final class InputException(message: String) extends RuntimeException(message)

/** The shared input reader. Every record is read through `Contracts.read`; a `Left` becomes a
  * `SCHEMA_INVALID` integrity row, never a silent drop. Only file metadata (directory listings and
  * the two small run manifests) is read on the driver.
  */
object Inputs {

  /** The data files of one directory: every regular file whose name does not start with `_` or `.`,
    * sorted by name. At least one is required.
    */
  def partFiles(sc: SparkContext, dir: String): Vector[String] = {
    val path = new Path(dir)
    val fs = path.getFileSystem(sc.hadoopConfiguration)
    if (!fs.exists(path) || !fs.getFileStatus(path).isDirectory)
      throw new InputException(s"$dir: not a directory")
    val files = fs
      .listStatus(path)
      .toVector
      .filter(_.isFile)
      .map(_.getPath)
      .filterNot(p => p.getName.startsWith("_") || p.getName.startsWith("."))
      .map(_.toString)
      .sorted
    if (files.isEmpty) throw new InputException(s"$dir: no part files")
    files
  }

  /** The JSON text of every record of the part files, one element per record. A `Text` is copied to
    * a `String` at once (Hadoop reuses the object).
    */
  def jsonRecords(
      sc: SparkContext,
      files: Vector[String],
      format: PartFormat,
      minPartitions: Int
  ): RDD[String] = format match {
    case PartFormat.SequenceFile =>
      sc.sequenceFile(files.mkString(","), classOf[Text], classOf[Text], minPartitions)
        .map((_, v) => v.toString)
    case PartFormat.JsonLines =>
      sc.textFile(files.mkString(","), minPartitions).filter(_.trim.nonEmpty)
  }

  /** Parses each JSON record with `read` (a non-capturing `Contracts.read[T]` lambda). */
  def parse[T: ClassTag](
      drops: Drops,
      job: String,
      stream: String,
      inputPath: String,
      lines: RDD[String],
      read: String => Either[Vector[Violation], T]
  ): RDD[Either[DropRecord, T]] =
    lines.map { json =>
      read(json) match {
        case Right(t) => Right(t)
        case Left(vs) =>
          Left(
            drops.integrity(
              job,
              "SCHEMA_INVALID",
              stream,
              Hashing.textHash(json),
              Drops.describe(vs),
              inputPath
            )
          )
      }
    }

  def readText(sc: SparkContext, file: String): Option[String] = {
    val path = new Path(file)
    val fs: FileSystem = path.getFileSystem(sc.hadoopConfiguration)
    if (!fs.exists(path)) None
    else {
      val in = fs.open(path)
      try Some(new String(in.readAllBytes(), StandardCharsets.UTF_8))
      finally in.close()
    }
  }

  def exists(sc: SparkContext, file: String): Boolean = {
    val path = new Path(file)
    path.getFileSystem(sc.hadoopConfiguration).exists(path)
  }
}

/** Records read from the inputs, with every parse failure kept as a dropped row. */
final case class Parsed[T](records: RDD[T], rejects: RDD[DropRecord])

object Parsed {
  def split[T: ClassTag](rdd: RDD[Either[DropRecord, T]]): Parsed[T] =
    Parsed(rdd.flatMap(_.toOption), rdd.flatMap(_.left.toOption))
}

/** A finished Hadoop run directory `<outputRoot>/<snapshot>/<runId>/` (modules/hadoop/README.md,
  * "Run layout" and "How Spark should consume it"). It must have `_SUCCESS` and a
  * `_run-manifest.json` whose `runId` equals the directory name. Exports are read from
  * `<run>/<export>/part-*`.
  */
final case class HadoopRunInput(runDir: String, format: PartFormat) {
  def exportDir(stream: String): String = s"${runDir.stripSuffix("/")}/$stream"
}

object HadoopRunInput {

  /** The export streams Spark reads. `works` is the all-source stream and is used only for an
    * endpoint check keyed by (work ID, source, source record ID), never as a map by work ID.
    */
  val SelectedWorks = "selected-works"
  val Works = "works"
  val AuthorPapers = "author-papers"
  val PairCandidates = "pair-candidates"
  val Venues = "venues"
  val Topics = "topics"
  val Institutions = "institutions"

  /** Checks the run directory and returns (runId, datasetSnapshot, manifest sha256). */
  def check(sc: SparkContext, in: HadoopRunInput): (String, String, String) = {
    val dir = in.runDir.stripSuffix("/")
    if (!Inputs.exists(sc, s"$dir/_SUCCESS"))
      throw new InputException(s"$dir: no _SUCCESS (the Hadoop run is not complete)")
    val text = Inputs
      .readText(sc, s"$dir/_run-manifest.json")
      .getOrElse(throw new InputException(s"$dir: no _run-manifest.json"))
    val manifest = ujson.read(text)
    val runId = manifest.obj.get("runId").map(_.str).getOrElse("")
    val snapshot = manifest.obj.get("datasetSnapshot").map(_.str).getOrElse("")
    val name = new Path(dir).getName
    if (runId != name)
      throw new InputException(s"$dir: manifest runId '$runId' does not match the directory name")
    if (!IdFormat.isRunId(runId)) throw new InputException(s"$dir: '$runId' is not a run ID")
    if (snapshot.trim.isEmpty) throw new InputException(s"$dir: manifest has no datasetSnapshot")
    (runId, snapshot, Hashing.textHash(text))
  }
}

/** An entity-resolution run directory `run-<runId>/` (docs/entity-resolution.md section 9):
  * `decisions/task=T/outcome=O/decisions.jsonl`, `links/task=T/canonical-links.jsonl`,
  * `manifest.json`.
  */
final case class ResolutionRunInput(runDir: String) {
  private def dir = runDir.stripSuffix("/")
  def linksFile(task: ResolutionTask): String = s"$dir/links/task=$task/canonical-links.jsonl"
  def decisionFiles(task: ResolutionTask): Vector[String] =
    MatchOutcome.values.toVector.map(o => s"$dir/decisions/task=$task/outcome=$o/decisions.jsonl")
}

object ResolutionRunInput {

  /** Checks the run directory and returns (runId, manifest sha256). */
  def check(sc: SparkContext, in: ResolutionRunInput): (String, String) = {
    val dir = in.runDir.stripSuffix("/")
    val text = Inputs
      .readText(sc, s"$dir/manifest.json")
      .getOrElse(throw new InputException(s"$dir: no manifest.json"))
    val runId = ujson.read(text).obj.get("runId").map(_.str).getOrElse("")
    if (runId != new Path(dir).getName)
      throw new InputException(s"$dir: manifest runId '$runId' does not match the directory name")
    if (!IdFormat.isRunId(runId)) throw new InputException(s"$dir: '$runId' is not a run ID")
    for (task <- ResolutionTask.values) {
      if (!Inputs.exists(sc, in.linksFile(task)))
        throw new InputException(s"$dir: missing ${in.linksFile(task)}")
      in.decisionFiles(task).foreach { f =>
        if (!Inputs.exists(sc, f)) throw new InputException(s"$dir: missing $f")
      }
    }
    (runId, Hashing.textHash(text))
  }
}

/** Every input of jobs 1 to 3, parsed. `rejects` holds every record that failed its contract. */
final case class AnalyticsInputs(
    selectedWorks: RDD[WorkRecord],
    allSourceWorks: RDD[WorkRecord],
    authorPapers: RDD[AuthorshipRecord],
    pairCandidates: RDD[CoauthorPairCandidate],
    venues: RDD[Venue],
    topics: RDD[Topic],
    institutions: RDD[Institution],
    identityLinks: RDD[CanonicalLink],
    workLinks: RDD[CanonicalLink],
    decisions: RDD[ResolutionDecision],
    rejects: RDD[DropRecord],
    paths: Map[String, String]
)

object AnalyticsInputs {

  val Job = "read-inputs"

  /** Reads every input. Record-level failures are rows in `rejects`; a run-level problem (missing
    * directory, incomplete run) is an `InputException`.
    */
  def read(
      sc: SparkContext,
      hadoop: HadoopRunInput,
      resolution: ResolutionRunInput,
      minPartitions: Int,
      drops: Drops
  ): AnalyticsInputs = {
    def files(stream: String) = Inputs.partFiles(sc, hadoop.exportDir(stream))
    def lines(stream: String) = Inputs.jsonRecords(sc, files(stream), hadoop.format, minPartitions)
    def text(paths: Vector[String]) = sc.textFile(paths.mkString(","), minPartitions)
    val paths = Map(
      HadoopRunInput.SelectedWorks -> hadoop.exportDir(HadoopRunInput.SelectedWorks),
      HadoopRunInput.Works -> hadoop.exportDir(HadoopRunInput.Works),
      HadoopRunInput.AuthorPapers -> hadoop.exportDir(HadoopRunInput.AuthorPapers),
      HadoopRunInput.PairCandidates -> hadoop.exportDir(HadoopRunInput.PairCandidates),
      HadoopRunInput.Venues -> hadoop.exportDir(HadoopRunInput.Venues),
      HadoopRunInput.Topics -> hadoop.exportDir(HadoopRunInput.Topics),
      HadoopRunInput.Institutions -> hadoop.exportDir(HadoopRunInput.Institutions),
      "identity-links" -> resolution.linksFile(ResolutionTask.RESEARCHER_IDENTITY),
      "work-links" -> resolution.linksFile(ResolutionTask.WORK),
      "decisions" -> s"${resolution.runDir.stripSuffix("/")}/decisions"
    )
    val sw = Parsed.split(
      Inputs.parse(
        drops,
        Job,
        HadoopRunInput.SelectedWorks,
        paths(HadoopRunInput.SelectedWorks),
        lines(HadoopRunInput.SelectedWorks),
        s => Contracts.read[WorkRecord](s)
      )
    )
    val all = Parsed.split(
      Inputs.parse(
        drops,
        Job,
        HadoopRunInput.Works,
        paths(HadoopRunInput.Works),
        lines(HadoopRunInput.Works),
        s => Contracts.read[WorkRecord](s)
      )
    )
    val ap = Parsed.split(
      Inputs.parse(
        drops,
        Job,
        HadoopRunInput.AuthorPapers,
        paths(HadoopRunInput.AuthorPapers),
        lines(HadoopRunInput.AuthorPapers),
        s => Contracts.read[AuthorshipRecord](s)
      )
    )
    val pc = Parsed.split(
      Inputs.parse(
        drops,
        Job,
        HadoopRunInput.PairCandidates,
        paths(HadoopRunInput.PairCandidates),
        lines(HadoopRunInput.PairCandidates),
        s => Contracts.read[CoauthorPairCandidate](s)
      )
    )
    val ve = Parsed.split(
      Inputs.parse(
        drops,
        Job,
        HadoopRunInput.Venues,
        paths(HadoopRunInput.Venues),
        lines(HadoopRunInput.Venues),
        s => Contracts.read[Venue](s)
      )
    )
    val to = Parsed.split(
      Inputs.parse(
        drops,
        Job,
        HadoopRunInput.Topics,
        paths(HadoopRunInput.Topics),
        lines(HadoopRunInput.Topics),
        s => Contracts.read[Topic](s)
      )
    )
    val in = Parsed.split(
      Inputs.parse(
        drops,
        Job,
        HadoopRunInput.Institutions,
        paths(HadoopRunInput.Institutions),
        lines(HadoopRunInput.Institutions),
        s => Contracts.read[Institution](s)
      )
    )
    val il = Parsed.split(
      Inputs.parse(
        drops,
        Job,
        "identity-links",
        paths("identity-links"),
        text(Vector(resolution.linksFile(ResolutionTask.RESEARCHER_IDENTITY))),
        s => Contracts.read[CanonicalLink](s)
      )
    )
    val wl = Parsed.split(
      Inputs.parse(
        drops,
        Job,
        "work-links",
        paths("work-links"),
        text(Vector(resolution.linksFile(ResolutionTask.WORK))),
        s => Contracts.read[CanonicalLink](s)
      )
    )
    val de = Parsed.split(
      Inputs.parse(
        drops,
        Job,
        "decisions",
        paths("decisions"),
        text(ResolutionTask.values.toVector.flatMap(resolution.decisionFiles)),
        s => Contracts.read[ResolutionDecision](s)
      )
    )
    // A link file of one task must hold links of that task only.
    val identity = il.records.filter(_.task == ResolutionTask.RESEARCHER_IDENTITY)
    val work = wl.records.filter(_.task == ResolutionTask.WORK)
    val wrongTask =
      il.records
        .filter(_.task != ResolutionTask.RESEARCHER_IDENTITY)
        .map(l => (l, paths("identity-links")))
        .union(wl.records.filter(_.task != ResolutionTask.WORK).map(l => (l, paths("work-links"))))
        .map((l, p) =>
          drops
            .integrity(Job, "LINK_TASK_MISMATCH", "canonical-link", l.linkId, s"task ${l.task}", p)
        )
    AnalyticsInputs(
      sw.records,
      all.records,
      ap.records,
      pc.records,
      ve.records,
      to.records,
      in.records,
      identity,
      work,
      de.records,
      sc.union(
        Seq(
          sw.rejects,
          all.rejects,
          ap.rejects,
          pc.rejects,
          ve.rejects,
          to.rejects,
          in.rejects,
          il.rejects,
          wl.rejects,
          de.rejects,
          wrongTask
        )
      ),
      paths
    )
  }
}
