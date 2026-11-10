package org.scholarchain.entityresolution.run

import scala.collection.mutable
import scala.util.Try
import scala.util.control.NonFatal

import org.scholarchain.core.*
import org.scholarchain.entityresolution.model.*

/** Fixed per-run values stamped on every record. `decidedAt` is a logical timestamp (a run
  * parameter, not the clock), so a replay is byte-identical.
  */
final case class RunContext(
    runId: String,
    decidedAt: String,
    inputPath: String,
    sourceVersion: String
)

final case class InputPair(
    line: Int,
    pairId: String,
    task: ResolutionTask,
    left: ResolvableView,
    right: ResolvableView,
    file: String = Intake.QueueFile
)

/** @param line
  *   the one-based line number WITHIN `file` (blank lines are numbered but not read)
  * @param task
  *   the task the line names, when it names a known one
  * @param file
  *   the input the line belongs to: `queue` for a review-queue file, `selected-works`,
  *   `match-candidates` or `pair-candidates` for Phase 4 (the line numbers of the three files are
  *   NOT comparable, so a record is identified by `file` and `line`); empty when a caller built the
  *   record without one
  */
final case class InvalidInput(
    line: Int,
    pairId: Option[String],
    task: Option[ResolutionTask],
    reason: String,
    detail: String,
    file: String = ""
)

final case class IntakeResult(pairs: Vector[InputPair], invalid: Vector[InvalidInput])

/** Reads candidate pairs (the committed review-queue JSONL, `review-queue-v1`) into views.
  *
  * Only identity-neutral SOURCE facts are read: the task, the two sides' source, record id,
  * position, name, identifiers, affiliations, coauthors and work facts. The categories, features,
  * evidence text, group keys, agent suggestions and every label/reviewer field of a queue line are
  * never read, so neither a human label nor a generation hint can reach the matching code.
  *
  * H3: positions are ONE-BASED; the ordinal is `position - 1` through core `AuthorPosition`; a
  * queue ordinal that disagrees is refused. H4: a `coauthor-pair-candidate-v1` record is refused.
  * H5: each side keeps its own source, record id and mention id; two sources' mentions of one work
  * and position are two endpoints.
  *
  * P5-WO-26: a line is never allowed to abort the run. Every per-line failure, including a line
  * that is too large (over [[MaxLineChars]]), nested deeper than `SafeJson.MaxDepth` or not JSON,
  * becomes an [[InvalidInput]] record. A coauthor prefix such as `99999999999.` is compared as a
  * number only when it fits an Int. An `ordinal` that is present and is not an integer is refused
  * (`INVALID_ORDINAL`), a `work.workKey` that disagrees with the canonical work DOI is refused
  * (`WORK_KEY_DOI_MISMATCH`: the key is not re-derived, so a queue is never silently read with a
  * key other than the one it was written with), and two lines that name one endpoint id with
  * different content are refused after the first (`CONFLICTING_ENDPOINT`, see
  * [[refuseConflictingEndpoints]]).
  */
object Intake {
  val QueueSchema = "review-queue-v1"

  /** Longest accepted queue line, in characters (the committed queue's longest line is 7434). */
  val MaxLineChars = 1024 * 1024

  /** Marker of [[InvalidInput.file]] for the review-queue input. */
  val QueueFile = "queue"
  def checkPairSchemaVersion(version: String): Either[Violation, Unit] =
    if (SchemaVersions.CoauthorPairCandidate.supports(version)) Right(())
    else
      Left(
        Violation(
          ViolationCode.UNSUPPORTED_SCHEMA_VERSION,
          "provenance.schemaVersion",
          s"'$version' is not supported; supported: ${SchemaVersions.CoauthorPairCandidate.readable.toSeq.sorted.mkString(", ")}"
        )
      )

  /** A coauthor pair candidate through the core contract; v1 and anything else unsupported is
    * refused before decoding.
    */
  def readCoauthorPair(json: String): Either[Vector[Violation], CoauthorPairCandidate] =
    Try(SafeJson.parse(json)).toOption.flatMap(v =>
      Try(v("provenance")("schemaVersion").str).toOption
    ) match {
      case Some(version) =>
        checkPairSchemaVersion(version).left
          .map(Vector(_))
          .flatMap(_ => Contracts.read[CoauthorPairCandidate](json))
      case None =>
        Left(
          Vector(
            Violation(ViolationCode.MISSING_PROVENANCE, "provenance.schemaVersion", "is required")
          )
        )
    }

  private def str(v: ujson.Value, k: String): Option[String] =
    Try(v(k)).toOption.collect { case ujson.Str(s) if s.trim.nonEmpty => s }

  private def int(v: ujson.Value, k: String): Option[Int] =
    Try(v(k)).toOption.collect { case ujson.Num(d) if d == d.toInt.toDouble => d.toInt }

  /** `ordinal`: absent or JSON null is "not given" (the position decides); anything else must be an
    * integral number, or the line is refused.
    */
  private def ordinal(side: ujson.Value): Either[(String, String), Option[Int]] =
    side match {
      case o: ujson.Obj =>
        o.value.get("ordinal") match {
          case None | Some(ujson.Null)                                 => Right(None)
          case Some(ujson.Num(d)) if d == d.toInt.toDouble && !d.isNaN => Right(Some(d.toInt))
          case Some(other)                                             =>
            Left(
              ("INVALID_ORDINAL", s"ordinal must be an integer, found ${other.render().take(40)}")
            )
        }
      case _ => Right(None)
    }

  private def strings(v: ujson.Value, k: String): Vector[String] =
    Try(v(k).arr.toVector).getOrElse(Vector.empty).collect {
      case ujson.Str(s) if s.trim.nonEmpty => s
    }

  private def source(s: String): Option[SourceType] = s match {
    case "DBLP"     => Some(SourceType.DBLP)
    case "CROSSREF" => Some(SourceType.CROSSREF)
    case "OPENALEX" => Some(SourceType.OPENALEX)
    case _          => None
  }

  private val CoauthorPrefix = "^([0-9]+)\\.\\s+(.*)$".r

  private def mentionSide(side: ujson.Value): Either[(String, String), MentionView] =
    for {
      src <- str(side, "source").flatMap(source).toRight(("UNKNOWN_SOURCE", "source"))
      rec <- str(side, "sourceRecordId").toRight(("MISSING_RECORD_ID", "sourceRecordId"))
      pos <- Try(side("position")).toOption match {
        case Some(ujson.Num(d)) if d == d.toInt.toDouble && d.toInt >= 1 => Right(d.toInt)
        case Some(ujson.Num(_))                                          =>
          Left(("INVALID_POSITION", "position must be an integer >= 1 (one-based)"))
        case _ => Left(("MISSING_POSITION", "position"))
      }
      ord <- ordinal(side)
      _ <- ord match {
        case Some(o) if MentionIds.ordinalOfPosition(pos) != Right(o) =>
          Left(("POSITION_ORDINAL_MISMATCH", s"ordinal $o is not position $pos minus 1"))
        case _ => Right(())
      }
      name <- str(side, "rawName").toRight(("INVALID_NAME", "rawName is blank"))
      work = Try(side("work")).getOrElse(ujson.Obj())
      workKey <- str(work, "workKey").toRight(("MISSING_WORK_KEY", "work.workKey"))
      orcid = str(side, "rawOrcid").orElse(str(side, "orcid"))
      coauthors = strings(side, "coauthors").flatMap {
        // a prefix that does not fit an Int cannot be a position: the string is kept as a name
        case CoauthorPrefix(n, nm) => if (n.toIntOption.contains(pos)) None else Some(nm)
        case other                 => Some(other)
      }
      m <- MentionView
        .build(
          src,
          rec,
          pos,
          name,
          workKey,
          int(work, "authorCount"),
          orcid,
          str(side, "sourceAuthorId"),
          strings(side, "affiliations"),
          coauthors,
          str(work, "doi"),
          str(work, "title"),
          int(work, "year"),
          str(work, "venue"),
          None,
          str(side, "sourcePath").getOrElse(""),
          str(side, "locator").getOrElse("")
        )
        .left
        .map(v => (if (v.path == "name") "INVALID_NAME" else "INVALID_MENTION", v.message))
      _ <- m.workIds.canonicals(IdentifierKind.DOI).toVector.sorted.headOption match {
        case Some(doi) if workKey != "doi:" + doi =>
          Left(
            (
              "WORK_KEY_DOI_MISMATCH",
              s"work.workKey '$workKey' is not 'doi:$doi', the key of the work DOI"
            )
          )
        case _ => Right(())
      }
    } yield m

  /** Work identifiers beyond the DOI that a queue side may carry: optional keys `arxiv`, `repoUrls`
    * (array) and `s2PaperId` are read when present; the OpenAlex work ID of an OpenAlex record is
    * its own `sourceRecordId` (`SourceWorkIds`). The committed review queue carries none of the
    * optional keys.
    */
  private def workSide(side: ujson.Value): Either[(String, String), WorkView] =
    for {
      src <- str(side, "source").flatMap(source).toRight(("UNKNOWN_SOURCE", "source"))
      rec <- str(side, "sourceRecordId").toRight(("MISSING_RECORD_ID", "sourceRecordId"))
      w <- WorkView
        .build(
          src,
          rec,
          str(side, "doiRaw").orElse(str(side, "doi")),
          str(side, "title").getOrElse(""),
          int(side, "year"),
          str(side, "venue"),
          strings(side, "authors"),
          str(side, "arxiv"),
          strings(side, "repoUrls"),
          None,
          str(side, "sourcePath").getOrElse(""),
          str(side, "locator").getOrElse(""),
          SourceWorkIds.of(src, rec) ++
            str(side, "s2PaperId").toVector.map(IdentifierKind.SEMANTIC_SCHOLAR_PAPER -> _)
        )
        .left
        .map(v => ("INVALID_WORK", v.message))
    } yield w

  def readQueue(text: String): IntakeResult = {
    val invalid = Vector.newBuilder[InvalidInput]
    val parsed = Vector.newBuilder[InputPair]
    text.linesIterator.zipWithIndex.filter(_._1.trim.nonEmpty).foreach { case (raw, idx) =>
      val line = idx + 1
      def bad(pairId: Option[String], task: Option[ResolutionTask], reason: String, detail: String)
          : Unit =
        invalid += InvalidInput(line, pairId, task, reason, detail, QueueFile)
      try
        SafeJson.check(raw, MaxLineChars) match {
          case Some((reason, detail)) => bad(None, None, reason, detail)
          case None                   => readLine(raw, line, bad, parsed)
        }
      catch {
        // no line may abort the run: whatever went wrong is a record of that line
        case NonFatal(e) =>
          bad(None, None, "INVALID_LINE", s"${e.getClass.getSimpleName}: ${e.getMessage}".take(200))
      }
    }
    resolveDuplicates(IntakeResult(parsed.result(), invalid.result()))
  }

  private def readLine(
      raw: String,
      line: Int,
      bad: (Option[String], Option[ResolutionTask], String, String) => Unit,
      parsed: mutable.Builder[InputPair, Vector[InputPair]]
  ): Unit =
    Try(ujson.read(raw)).toOption match {
      case Some(o: ujson.Obj) =>
        val pairId = str(o, "pairId")
        val task = str(o, "task").flatMap {
          case "RESEARCHER_IDENTITY"      => Some(ResolutionTask.RESEARCHER_IDENTITY)
          case "WORK_RESOLUTION" | "WORK" => Some(ResolutionTask.WORK)
          case _                          => None
        }
        val version = str(o, "schemaVersion")
        if (!version.contains(QueueSchema))
          bad(
            pairId,
            task,
            "UNSUPPORTED_SCHEMA_VERSION",
            s"schemaVersion '${version.getOrElse("")}' is not $QueueSchema"
          )
        else if (pairId.isEmpty) bad(None, task, "MISSING_PAIR_ID", "pairId")
        else if (task.isEmpty) bad(pairId, None, "UNKNOWN_TASK", str(o, "task").getOrElse(""))
        else {
          val sides = (
            Try(o("sideA")).toOption.filter(_.isInstanceOf[ujson.Obj]),
            Try(o("sideB")).toOption.filter(_.isInstanceOf[ujson.Obj])
          )
          sides match {
            case (Some(a), Some(b)) =>
              val t = task.get
              val pair: Either[(String, String), (ResolvableView, ResolvableView)] = t match {
                case ResolutionTask.RESEARCHER_IDENTITY =>
                  for (x <- mentionSide(a); y <- mentionSide(b))
                    yield (x: ResolvableView, y: ResolvableView)
                case ResolutionTask.WORK =>
                  for (x <- workSide(a); y <- workSide(b))
                    yield (x: ResolvableView, y: ResolvableView)
              }
              pair match {
                case Left((reason, detail)) => bad(pairId, task, reason, detail)
                case Right((x, y))          =>
                  if (x.id == y.id || x.ref == y.ref) bad(pairId, task, "SELF_PAIR", x.ref)
                  else parsed += InputPair(line, pairId.get, t, x, y)
              }
            case _ => bad(pairId, task, "MISSING_SIDE", "sideA and sideB are required objects")
          }
        }
      case _ => bad(None, None, "NOT_JSON", "line is not a JSON object")
    }

  /** The part of a view a decision depends on: the view without where it was read from. */
  private def contentOf(v: ResolvableView): ResolvableView = v match {
    case m: MentionView => m.copy(sourcePath = "", locator = "")
    case w: WorkView    => w.copy(sourcePath = "", locator = "")
  }

  /** Two lines that name the SAME endpoint id (one mention id, one source-record work id) with
    * different content (names, identifiers, affiliations, coauthors, work facts) leave the
    * clusterer with one of the two views, silently. Deterministic rule: the pairs are taken in
    * (line, pair id) order, an endpoint's first occurrence fixes its content, and a later pair with
    * an endpoint whose content differs is refused whole with reason `CONFLICTING_ENDPOINT` (an
    * endpoint of a refused pair fixes nothing). Where the content was read from (`sourcePath`,
    * `locator`) does not count. Each refused line is one [[InvalidInput]], so the count of refusals
    * is the count of those records.
    */
  def refuseConflictingEndpoints(in: IntakeResult): IntakeResult = {
    val first = mutable.HashMap.empty[String, (ResolvableView, Int)]
    val kept = Vector.newBuilder[InputPair]
    val refused = Vector.newBuilder[InvalidInput]
    in.pairs.sortBy(p => (fileRank(p.file), p.line, p.pairId)).foreach { p =>
      val clash = Vector(p.left, p.right).collectFirst {
        case v if first.get(v.id).exists(f => f._1 != contentOf(v)) => (v, first(v.id)._2)
      }
      clash match {
        case Some((v, at)) =>
          refused += InvalidInput(
            p.line,
            Some(p.pairId),
            Some(p.task),
            "CONFLICTING_ENDPOINT",
            s"endpoint ${v.id} (${v.ref}) differs in content from its first occurrence at line $at",
            p.file
          )
        case None =>
          Vector(p.left, p.right).foreach(v => first.getOrElseUpdate(v.id, (contentOf(v), p.line)))
          kept += p
      }
    }
    val r = refused.result()
    if (r.isEmpty) in
    else
      IntakeResult(
        kept.result(),
        (in.invalid ++ r).sortBy(i => (i.line, i.pairId.getOrElse("")))
      )
  }

  /** Round 17 N3: the order of records that come from different input files. Line numbers are per
    * file, so the conflict and duplicate rules order by (file rank, line, pair id). The rank is
    * fixed and documented: the review queue (0), the Phase 4 match candidates (1), the Phase 4
    * coauthor pair candidates (2); any other file name ranks after them (3), by name.
    */
  def fileRank(file: String): (Int, String) =
    if (file == QueueFile) (0, "")
    else if (file == Phase4Intake.CandidatesFile) (1, "")
    else if (file == Phase4Intake.PairsFile) (2, "")
    else (3, file)

  /** The duplicate rule in the order the conflict rule needs (round 15 F1). The first occurrence in
    * (line, pair id) order fixes an endpoint's content; a later pair whose endpoint content differs
    * is refused as CONFLICTING_ENDPOINT by [[refuseConflictingEndpoints]] before any duplicate is
    * dropped; only then are the remaining pairs with the same endpoints collapsed (DUPLICATE_PAIR,
    * the first occurrence is kept). Every caller that builds an intake uses this order.
    */
  def resolveDuplicates(in: IntakeResult): IntakeResult = {
    val conflictFree = refuseConflictingEndpoints(in)
    val (kept, dups) = dedupe(conflictFree.pairs)
    IntakeResult(
      kept,
      (conflictFree.invalid ++ dups).sortBy(i => (i.file, i.line, i.pairId.getOrElse("")))
    )
  }

  /** Duplicates (same task and endpoints, either orientation): keep the FIRST occurrence in (line,
    * pair id) order (round 15 F1; it was the smallest pair id). Call [[resolveDuplicates]], which
    * runs the conflict check first.
    */
  def dedupe(pairs: Vector[InputPair]): (Vector[InputPair], Vector[InvalidInput]) = {
    // round 14 F3: a dropped pair names the kept pair it duplicates (its id, file and line), so the
    // provenance of a dropped id survives across classes (pairs file and coauthor pairs)
    val keptBy = mutable.HashMap.empty[(ResolutionTask, String, String), InputPair]
    val kept = Vector.newBuilder[InputPair]
    val dups = Vector.newBuilder[InvalidInput]
    pairs.sortBy(p => (fileRank(p.file), p.line, p.pairId)).foreach { p =>
      val k = (p.task, List(p.left.id, p.right.id).min, List(p.left.id, p.right.id).max)
      keptBy.get(k) match {
        case None =>
          keptBy(k) = p
          kept += p
        case Some(q) =>
          dups += InvalidInput(
            p.line,
            Some(p.pairId),
            Some(p.task),
            "DUPLICATE_PAIR",
            s"same endpoints as kept pair ${q.pairId} (${q.file}, line ${q.line})",
            p.file
          )
      }
    }
    (kept.result(), dups.result())
  }
}
