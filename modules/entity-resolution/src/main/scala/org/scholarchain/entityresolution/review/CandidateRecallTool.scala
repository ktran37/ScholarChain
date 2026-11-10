package org.scholarchain.entityresolution.review

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, Paths}
import java.time.Instant

import scala.util.Try

import org.scholarchain.core.*
import org.scholarchain.entityresolution.model.SafeJson

/** Candidate-generation recall against REAL Phase 4 `match-candidates` output (F8). Candidate
  * generation (did blocking bring the two records together?) is measured here, apart from the
  * classification metrics of `EvaluationTool`.
  *
  * Inputs: the queue, the label file and the frozen split (as for `evaluate`), the Phase 4 `works`
  * export (JSON lines of core `WorkRecord`: the WINNERS (selected-works) export, not the all-source
  * stream; used only as a crosswalk from a queue reference `SOURCE:recordId#position` to the Phase
  * 4 mention or work ID) and the Phase 4 `match-candidates` export (JSON lines of core
  * `MatchCandidate`). A line copied with `hadoop fs -text` (`key<TAB>json`) is accepted.
  *
  * Optional `--all-source-works FILE` (P5-WO-30): the ALL-SOURCE `works` stream, meant to be the
  * stream of the same Phase 4 run (every source's `WorkRecord`, JSON lines, read through
  * `Contracts.read` like the winners). The tool checks only that every winners record appears in it
  * with the same workId and author mention IDs; it cannot verify that the file came from the same
  * run. When it is given it is the endpoint lookup, and `--works` is only checked: every winners
  * record (source, sourceRecordId, workId and author mention IDs) must appear in the all-source
  * stream, else the command is REFUSED. Without it the winners export is the lookup (the default,
  * unchanged). The scoring input is always `--match-candidates`. The report names the lookup as
  * `lookupSource` (`winners` or `allSource`) and the file as `inputs.allSourceWorks` (null when not
  * given).
  *
  * For every labelled MATCH pair (per task and partition):
  *   - `endpointNotInWorks`: the number of PAIRS with at least one side that has no record in the
  *     lookup (no verdict); `endpointNotInWorksByReason` counts the missing SIDES by reason
  *     (`refUnparseable`, `recordNotInLookup`, `noPosition`, `positionOutOfRange`) and
  *     `endpointNotInWorksPairs` lists the pairs (capped at `MissedCap`);
  *   - `goldMatchPairsNotInQueue`: labelled MATCH pairs with no queue entry. They are counted in
  *     `goldMatchPairs` and in no other count (the denominator guard, review fix D);
  *   - `collapsedSameId`: both sides map to ONE Phase 4 ID (the same work ID or mention ID). A work
  *     ID of a `doi` source is `doi:` plus the percent-encoded canonical DOI (`StableIds.workId`),
  *     so two records with one DOI share a work ID. Phase 4 blocking groups members by ID and
  *     proposes pairs only between DISTINCT IDs, so blocking recall is not defined for a pair with
  *     one ID on both sides: it is reported apart, not counted as recalled or missed;
  *   - `evaluated`: two different IDs; `recalled` when a `MatchCandidate` has both IDs (any block
  *     type), else `missed`.
  *   - `recalledByBlockType` (in the `results` sections) counts BLOCK-TYPE MEMBERSHIPS among the
  *     recalled pairs, not pairs: for each recalled pair, each distinct block type of its
  *     `MatchCandidate`s counts once. One pair can count under several block types, so the values
  *     do not sum to `recalled` and are not a pair count.
  * Recall = recalled / evaluated, null when `evaluated` is 0.
  *
  * With the optional `--run-dir DIR` (a ResolveCli run) the report adds `policyCalibration` and
  * `heldOutValid`: the run's policy status and calibration binding compared with these labels and
  * this split (`PolicyBinding`), plus `status` and `invalidReasons`; the run must have been made
  * from THIS queue (its manifest `input.sha256`), as `evaluate` requires, else the command is
  * REFUSED (exit 1). Without `--run-dir` the report is written under the ordinary name with
  * `status = UNBOUND` (and no `heldOutValid`): it can never pass the gate. This tool's version is
  * `er-candidate-recall/5` (`Version`). As for `evaluate`, a binding that is not valid is REFUSED
  * by default (exit 1, reasons on stderr, nothing written; an unreadable input path, including
  * --run-dir, is exit 2); `--allow-invalid-held-out` writes `candidate-recall-report.INVALID.json`
  * instead (never the ordinary name), with `status = INVALID` and the reasons on the report and on
  * every result section, and exits 3.
  */
object CandidateRecallTool {
  val Version = "er-candidate-recall/5"
  val StatusUnbound = "UNBOUND"

  /** Longest list of missed gold pair ids in a section; `missedPairIdsTruncated` says when it cut.
    */
  val MissedCap = 100
  val ReportFile = "candidate-recall-report.json"
  val InvalidReportFile = "candidate-recall-report.INVALID.json"

  private val ValueFlags = Set(
    "--queue",
    "--labels",
    "--split-manifest",
    "--works",
    "--all-source-works",
    "--match-candidates",
    "--out-dir",
    "--run-dir"
  )
  private val BoolFlags = Set("--allow-invalid-held-out")

  private def jsonOf(line: String): String =
    if (line.startsWith("{")) line
    else line.indexOf('\t') match { case -1 => line; case i => line.substring(i + 1) }

  private def lines(text: String) =
    text.linesIterator.map(_.trim).filter(_.nonEmpty).map(jsonOf).toVector

  /** A WORK reference is `SOURCE:recordId`; a researcher reference is `SOURCE:recordId#position`.
    * Round 14 F5: only a researcher reference has a position. A WORK record id may legitimately end
    * with `#digits`, so a WORK reference is never split.
    */
  private def parseRef(
      task: Task,
      ref: String
  ): Option[(SourceType, String, Option[Int])] = {
    val i = ref.indexOf(':')
    if (i <= 0) None
    else
      Try(SourceType.valueOf(ref.substring(0, i))).toOption.map { s =>
        val rest = ref.substring(i + 1)
        task match {
          case Task.WORK_RESOLUTION     => (s, rest, None)
          case Task.RESEARCHER_IDENTITY =>
            val h = rest.lastIndexOf('#')
            val pos = if (h >= 0) rest.substring(h + 1) else ""
            // round 15 F2: a suffix that does not fit an Int is not a position (no exception); the
            // whole reference is then looked up as a record id and counted as not in the works
            val position = if (pos.nonEmpty && pos.forall(_.isDigit)) pos.toIntOption else None
            position match {
              case Some(p) => (s, rest.substring(0, h), Some(p))
              case None    => (s, rest, None)
            }
        }
      }
  }

  private def ratio(n: Int, d: Int): ujson.Obj =
    ujson.Obj(
      "value" -> (if (d == 0) ujson.Null else ujson.Num(math.round(n.toDouble / d * 1e6) / 1e6)),
      "numerator" -> ujson.Num(n.toDouble),
      "denominator" -> ujson.Num(d.toDouble)
    )

  def measure(
      gold: Vector[Assignment],
      entries: Map[String, QueueEntry],
      workLines: Vector[String],
      candidateLines: Vector[String],
      allSourceLines: Option[Vector[String]] = None
  ): Either[String, ujson.Obj] = {
    def readAll[T](ls: Vector[String], what: String)(using
        rw: ScholarPickler.ReadWriter[T],
        v: Validator[T]
    ): Either[String, Vector[T]] =
      ls.zipWithIndex.foldLeft[Either[String, Vector[T]]](Right(Vector.empty)) {
        case (acc, (l, i)) =>
          acc.flatMap(a =>
            SafeJson
              .check(jsonOf(l.trim))
              .toLeft(())
              .left
              .map(r => s"$what line ${i + 1}: ${r._2}")
              .flatMap(_ =>
                Contracts
                  .read[T](jsonOf(l.trim))
                  .left
                  .map(vs => s"$what line ${i + 1}: ${vs.take(2).mkString("; ")}")
                  .map(a :+ _)
              )
          )
      }
    for {
      works <- readAll[WorkRecord](workLines, "works")
      _ <- sameRecordSameWork(works)
      all <- allSourceLines match {
        case None     => Right(None)
        case Some(ls) =>
          readAll[WorkRecord](ls, "all-source works").flatMap(a =>
            sameRecordSameWork(a).map(_ => Some(a))
          )
      }
      _ <- all match {
        case None    => Right(())
        case Some(a) => winnersInAllSource(works, a)
      }
      cands <- readAll[MatchCandidate](candidateLines, "match-candidates")
    } yield {
      // the endpoint lookup: the all-source stream when given, else the winners export
      val lookup = all.getOrElse(works)
      val byRecord = lookup.groupBy(w => (w.source, w.sourceRecordId))
      val pairIndex: Map[(String, String), Vector[String]] =
        cands
          .groupBy(c => (c.leftId, c.rightId))
          .map((k, v) => k -> v.map(_.blockType).distinct.sorted)
      // a side is either its Phase 4 ID or the reason it has none (see the header for the reasons)
      def endpoint(task: Task, ref: String): Either[String, String] =
        parseRef(task, ref) match {
          case None                  => Left("refUnparseable")
          case Some((src, rec, pos)) =>
            // every record of one (source, sourceRecordId) has one workId and one author list (refused
            // by `sameRecordSameWork` otherwise), so the first one is the same as any other
            byRecord.get((src, rec)).flatMap(_.headOption) match {
              case None    => Left("recordNotInLookup")
              case Some(w) =>
                task match {
                  case Task.WORK_RESOLUTION     => Right(w.workId)
                  case Task.RESEARCHER_IDENTITY =>
                    pos match {
                      case None    => Left("noPosition")
                      case Some(p) =>
                        w.authors.find(_.ordinal == p - 1) match {
                          case Some(m) => Right(m.mentionId)
                          case None    => Left("positionOutOfRange")
                        }
                    }
                }
            }
        }
      def side(r: Either[String, String]): String = r.fold(identity, _ => "ok")
      val sections =
        for (sp <- Vector(Split.CALIBRATION, Split.HELD_OUT); t <- Task.values.toVector) yield {
          val g = gold.filter(a => a.split == sp && a.task == t && a.label == LabelValue.MATCH)
          val rs = g.flatMap { a =>
            entries.get(a.pairId).map { e =>
              (a.pairId, endpoint(t, e.refA), endpoint(t, e.refB))
            }
          }
          val missing = rs.filter(r => r._2.isLeft || r._3.isLeft)
          val reasonCounts = missing
            .flatMap(r => List(r._2, r._3).flatMap(_.left.toOption))
            .groupBy(identity)
            .toVector
            .sortBy(_._1)
            .map((k, v) => k -> (ujson.Num(v.size.toDouble): ujson.Value))
          val both = rs.collect { case (id, Right(x), Right(y)) => (id, x, y) }
          val collapsed = both.filter(r => r._2 == r._3)
          val evaluated = both.filter(r => r._2 != r._3)
          val hits = evaluated.map { (id, x, y) =>
            val k = if (x < y) (x, y) else (y, x)
            (id, pairIndex.getOrElse(k, Vector.empty))
          }
          val recalled = hits.filter(_._2.nonEmpty)
          // review fix D: a labelled MATCH pair with no queue entry was silently dropped by `flatMap`
          // above; it is counted here so the denominator is never reduced without a trace
          val notInQueue = g.count(a => !entries.contains(a.pairId))
          (sp.toString, t.toString) -> ujson.Obj(
            "goldMatchPairs" -> ujson.Num(g.size.toDouble),
            "goldMatchPairsNotInQueue" -> ujson.Num(notInQueue.toDouble),
            "endpointNotInWorks" -> ujson.Num(missing.size.toDouble),
            "endpointNotInWorksByReason" -> ujson.Obj.from(reasonCounts),
            "endpointNotInWorksPairs" -> ujson.Arr.from(
              missing
                .sortBy(_._1)
                .take(MissedCap)
                .map(r =>
                  ujson.Obj(
                    "pairId" -> ujson.Str(r._1),
                    "endpointA" -> ujson.Str(side(r._2)),
                    "endpointB" -> ujson.Str(side(r._3))
                  )
                )
            ),
            "collapsedSameId" -> ujson.Num(collapsed.size.toDouble),
            "evaluated" -> ujson.Num(evaluated.size.toDouble),
            "recalled" -> ujson.Num(recalled.size.toDouble),
            "candidateGenerationRecall" -> ratio(recalled.size, evaluated.size),
            "recalledByBlockType" -> ujson.Obj.from(
              recalled
                .flatMap(_._2)
                .groupBy(identity)
                .toVector
                .sortBy(_._1)
                .map((k, v) => k -> (ujson.Num(v.size.toDouble): ujson.Value))
            ),
            "missedPairIds" -> ujson.Arr.from(
              hits.filter(_._2.isEmpty).map(_._1).sorted.take(MissedCap).map(ujson.Str(_))
            ),
            "missedPairIdsTotal" -> ujson.Num(hits.count(_._2.isEmpty).toDouble),
            "missedPairIdsTruncated" -> ujson.Bool(hits.count(_._2.isEmpty) > MissedCap)
          )
        }
      ujson.Obj(
        "reportSchemaVersion" -> "candidate-recall-report-v1",
        "tool" -> Version,
        "definition" -> "labelled MATCH pairs whose two Phase 4 IDs appear together in a MatchCandidate; collapsed pairs (one Phase 4 ID for both sides) are reported apart",
        "worksRecords" -> ujson.Num(works.size.toDouble),
        "lookupSource" -> ujson.Str(if (all.isDefined) "allSource" else "winners"),
        "allSourceRecords" -> all.fold[ujson.Value](ujson.Null)(a => ujson.Num(a.size.toDouble)),
        "matchCandidates" -> ujson.Num(cands.size.toDouble),
        "results" -> ujson.Obj.from(
          sections
            .groupBy(_._1._1)
            .toVector
            .sortBy(_._1)
            .map((sp, v) =>
              sp -> (ujson.Obj
                .from(v.sortBy(_._1._2).map(x => x._1._2 -> (x._2: ujson.Value))): ujson.Value)
            )
        )
      )
    }
  }

  def exec(args: Vector[String]): Int = run(args, LabelFile.reviewerProblem)

  private[review] def run(args: Vector[String], reviewerCheck: String => Option[String]): Int =
    CliArgs.parse(args, ValueFlags, BoolFlags) match {
      case Left(e)  => System.err.println(s"candidate-recall: usage error: $e"); 2
      case Right(o) => runParsed(o, reviewerCheck)
    }

  private def runParsed(o: Map[String, String], reviewerCheck: String => Option[String]): Int = {
    val need = Vector(
      "--queue",
      "--labels",
      "--split-manifest",
      "--works",
      "--match-candidates",
      "--out-dir"
    )
    val missing = need.filterNot(o.contains)
    if (missing.nonEmpty) {
      System.err.println(s"candidate-recall: missing ${missing.mkString(", ")}"); 2
    } else if (Try(Paths.get(o("--out-dir"))).isFailure) {
      System.err.println("candidate-recall: --out-dir is not a valid path"); 2
    } else if (EvaluateCli.insideReviewQueue(Paths.get(o("--out-dir")))) {
      System.err.println("candidate-recall: refusing to write inside a review-queue directory"); 1
    } else {
      def read(k: String) = Try(
        Files.readString(Paths.get(o(k)), StandardCharsets.UTF_8)
      ).toEither.left.map(e => s"${o(k)}: ${e.getMessage}")
      val allowInvalid = o.contains("--allow-invalid-held-out")
      // input phase: an unreadable input path is a usage/input error (exit 2)
      val inputs = for {
        q <- read("--queue")
        l <- read("--labels")
        s <- read("--split-manifest")
        w <- read("--works")
        m <- read("--match-candidates")
        allSource <- o.get("--all-source-works") match {
          case None    => Right(None)
          case Some(_) => read("--all-source-works").map(Some(_))
        }
        rm <- o.get("--run-dir") match {
          case None      => Right(None)
          case Some(dir) =>
            Try(
              Files.readString(Paths.get(dir).resolve("manifest.json"), StandardCharsets.UTF_8)
            ).toEither.left.map(e => s"$dir: ${e.getMessage}").map(Some(_))
        }
      } yield (q, l, s, w, m, allSource, rm)
      inputs match {
        case Left(e) => System.err.println(s"candidate-recall: cannot read input: $e"); 2
        case Right((q, l, s, w, m, allSource, runManifestText)) =>
          finish(o, allowInvalid, reviewerCheck, q, l, s, w, m, allSource, runManifestText)
      }
    }
  }

  /** P5-WO-29 F9: one (source, sourceRecordId) must name one work. With two different workIds the
    * endpoint lookup would depend on file order, so the works export is refused. Identical repeated
    * lines are allowed.
    */
  private[review] def sameRecordSameWork(works: Vector[WorkRecord]): Either[String, Unit] = {
    val conflicting = works
      .groupBy(w => (w.source.toString, w.sourceRecordId))
      .collect { case (k, ws) if ws.map(_.workId).distinct.size > 1 => k }
      .toVector
      .sorted
    // P5-WO-29 review round 12 F3: one work (source, sourceRecordId, workId) must carry one author
    // list; otherwise the researcher endpoint of a mention would depend on file order
    val authorConflicts = works
      .groupBy(w => (w.source.toString, w.sourceRecordId, w.workId))
      .collect { case (k, ws) if ws.map(_.authors).distinct.size > 1 => k }
      .toVector
      .sorted
    if (conflicting.nonEmpty)
      Left(
        "works export refused: sourceRecordId " + conflicting
          .take(5)
          .map((src, rec) => s"$src:$rec")
          .mkString(", ") +
          " appears with different workIds (the endpoint lookup would depend on file order)"
      )
    else if (authorConflicts.nonEmpty)
      Left(
        "works export refused: workId " + authorConflicts
          .take(5)
          .map((src, rec, id) => s"$id ($src:$rec)")
          .mkString(", ") +
          " appears with different author lists (the endpoint lookup would depend on file order)"
      )
    else Right(())
  }

  /** P5-WO-30: with `--all-source-works`, every winners record must be in the all-source stream
    * with the same workId and the same author mention IDs; otherwise the winners export is not a
    * subset of the run's records and the lookup would not be the one the winners were chosen from.
    * Refused.
    */
  private[review] def winnersInAllSource(
      works: Vector[WorkRecord],
      all: Vector[WorkRecord]
  ): Either[String, Unit] = {
    val index = all.groupBy(w => (w.source, w.sourceRecordId)).map((k, v) => k -> v.head)
    val missing = works.filterNot { w =>
      index
        .get((w.source, w.sourceRecordId))
        .exists(a =>
          a.workId == w.workId && a.authors.map(_.mentionId) == w.authors.map(_.mentionId)
        )
    }
    if (missing.isEmpty) Right(())
    else
      Left(
        s"works export refused: ${missing.size} record(s) are not in the all-source stream with the same workId and author mentions (first: " +
          missing.take(3).map(w => s"${w.source}:${w.sourceRecordId}").mkString(", ") + ")"
      )
  }

  /** Input provenance of a report: the path as given on the command line and the `sha256:` hash of
    * the exact text read. `runManifest` is null when no `--run-dir` was given (UNBOUND report).
    */
  private[review] def provenance(
      o: Map[String, String],
      q: String,
      l: String,
      s: String,
      w: String,
      m: String,
      allSource: Option[String],
      runManifestText: Option[String]
  ): ujson.Obj = {
    def file(path: String, text: String): ujson.Obj =
      ujson.Obj("path" -> ujson.Str(path), "sha256" -> ujson.Str(Hashing.textHash(text)))
    ujson.Obj(
      "queue" -> file(o("--queue"), q),
      "labels" -> file(o("--labels"), l),
      "splitManifest" -> file(o("--split-manifest"), s),
      "works" -> file(o("--works"), w),
      "allSourceWorks" -> allSource.fold[ujson.Value](ujson.Null)(t =>
        file(o("--all-source-works"), t)
      ),
      "matchCandidates" -> file(o("--match-candidates"), m),
      "runManifest" -> runManifestText.fold[ujson.Value](ujson.Null) { t =>
        file(o("--run-dir") + "/manifest.json", t)
      }
    )
  }

  private def finish(
      o: Map[String, String],
      allowInvalid: Boolean,
      reviewerCheck: String => Option[String],
      q: String,
      l: String,
      s: String,
      w: String,
      m: String,
      allSource: Option[String],
      runManifestText: Option[String]
  ): Int = {
    val r = for {
      in <- EvaluationTool.prepareLabelsOnly(q, l, s, Instant.now(), reviewerCheck)
      rep0 <- measure(
        in.assignments,
        in.queue.map(e => e.pairId -> e).toMap,
        lines(w),
        lines(m),
        allSource.map(a => lines(a))
      )
      bound <- runManifestText match {
        case None =>
          // no run: nothing binds the report to a policy calibration, so it is UNBOUND and can
          // never pass the gate (`passesGate` needs status VALID and heldOutValid true)
          rep0("status") = StatusUnbound
          rep0("statusNote") =
            "UNBOUND: no --run-dir was given, so the policy calibration binding was not checked; this report never satisfies a gate"
          Right((rep0, Vector.empty[String]))
        case Some(text) =>
          EvaluationTool
            .runManifestShape(text)
            .flatMap { rm =>
              val runInput = rm.obj("input").obj("sha256").str.stripPrefix("sha256:")
              Either.cond(
                runInput == Hashing.textHash(q).stripPrefix("sha256:"),
                rm,
                s"run was made from a different queue (run input sha256 $runInput, queue ${Hashing.textHash(q)})"
              )
            }
            .map { rm =>
              val b = PolicyBinding.assess(
                rm,
                in.labelsSha256,
                in.splitManifestSha256,
                ResolutionTask.values.toVector.map(_.toString)
              )
              val reasons = b.perTask.toVector
                .sortBy(_._1)
                .flatMap((t, a) => a.invalidReason.map(x => s"$t: $x"))
              rep0("policyCalibration") = b.json
              rep0("heldOutValid") = ujson.Bool(reasons.isEmpty)
              rep0("status") =
                if (reasons.isEmpty) EvaluationTool.StatusValid
                else EvaluationTool.StatusInvalid
              rep0("invalidReasons") = ujson.Arr.from(reasons.map(ujson.Str(_)))
              if (reasons.nonEmpty) EvaluationTool.markAllObjects(rep0("results"), reasons)
              (rep0, reasons)
            }
      }
      (rep, reasons) = bound
      // P5-WO-29 F2: every report, UNBOUND or run-bound, names the sha256 and path of each input
      _ = rep.update("inputs", provenance(o, q, l, s, w, m, allSource, runManifestText))
      // P5-WO-29 review round 12 item 7: the path the report is written to (not an input of verify)
      _ = rep.update(
        "reportPath",
        ujson.Str(
          Paths
            .get(o("--out-dir"))
            .resolve(if (reasons.isEmpty) ReportFile else InvalidReportFile)
            .toString
        )
      )
      out <- Try(Paths.get(o("--out-dir"))).toEither.left.map(_ => "--out-dir is not a valid path")
      body = ujson.write(rep, indent = 2) + "\n"
      written <-
        if (reasons.nonEmpty && !allowInvalid) Right(false)
        else
          Try {
            Files.createDirectories(out)
            val f = out.resolve(if (reasons.isEmpty) ReportFile else InvalidReportFile)
            if (Files.exists(f) && Files.readString(f) != body)
              throw new IllegalStateException("refusing to overwrite a different existing report")
            Files.writeString(f, body, StandardCharsets.UTF_8)
            true
          }.toEither.left.map(_.getMessage)
    } yield (out, reasons, written)
    r match {
      case Left(e)                    => System.err.println(s"candidate-recall: $e"); 1
      case Right((_, reasons, false)) =>
        System.err.println(
          "candidate-recall: REFUSED: the HELD_OUT binding is INVALID, nothing was written. Reasons:"
        )
        reasons.foreach(x => System.err.println(s"candidate-recall:   - $x"))
        System.err.println(
          "candidate-recall: pass --allow-invalid-held-out to write an INVALID-marked diagnostic (exit 3)"
        )
        1
      case Right((out, reasons, true)) if reasons.nonEmpty =>
        reasons.foreach(x => System.err.println(s"candidate-recall: WARNING INVALID $x"))
        println(s"candidate-recall INVALID diagnostic written to $out")
        EvaluationTool.InvalidDiagnosticExit
      case Right((out, _, _)) => println(s"candidate-recall written to $out"); 0
    }
  }
}
