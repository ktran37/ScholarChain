package org.scholarchain.entityresolution.run

import scala.collection.mutable
import scala.util.Try

import org.scholarchain.core.*
import org.scholarchain.entityresolution.model.*

/** Phase 4 (Hadoop) intake adapter, `phase4-intake/1`. It turns exported Phase 4 records, read
  * through the core contracts only (no Hadoop code), into the resolver's views:
  *
  *   - `selected-works`: core `WorkRecord`, one record per work ID (REQUIRED; the endpoints of a
  *     candidate are looked up here). The `works` export holds every source's record and its
  *     mention IDs collide across sources, so a mention ID found in two different source records is
  *     refused as `AMBIGUOUS_MENTION_ID` and never guessed.
  *   - `match-candidates`: core `MatchCandidate`. `RESEARCHER_MENTION` candidates become
  *     RESEARCHER_IDENTITY pairs, `WORK` candidates WORK pairs. The pair ID is the candidate ID, so
  *     the decision's `provenance.sourceRecordId` is the candidate ID.
  *   - `pair-candidates`: core `CoauthorPairCandidate`, v2 only (v1 is refused). A coauthor pair is
  *     two DIFFERENT positions of one work, hence two different people; it is not an identity
  *     candidate. It is validated against the mentions (the provisional researcher IDs are
  *     `StableIds.identityId(mentionId)`; the one-based positions must equal ordinal + 1) and
  *     returned separately as `coauthorPairs` (distinct-people controls).
  *
  * Files are JSON lines. A line copied with `hadoop fs -text` (`key<TAB>json`) is accepted: the
  * text after the first TAB is the JSON. SequenceFile parts must be exported to text first; this
  * module has no Hadoop dependency.
  *
  * Fields the Phase 4 records do not carry, and what the adapter does about it: the venue NAME
  * (only `venueId`; the venue feature is MISSING), repository URLs (none), Semantic Scholar IDs
  * (none in the sample). The OpenAlex work ID is the `sourceRecordId` of an OpenAlex record, an
  * arXiv ID is `WorkRecord.arxivId`, an OpenAlex author ID is `externalIds("openalex")` of an
  * OpenAlex mention.
  */
object Phase4Intake {
  val Version = "phase4-intake/2"

  /** The three input files, as named in [[InvalidInput.file]]. */
  val WorksFile = "selected-works"
  val CandidatesFile = "match-candidates"
  val PairsFile = "pair-candidates"

  /** Counter definition (all intake paths): per task, `input` = valid pairs of that task + invalid
    * records attributed to that task; a record with no task is `unattributedInvalid`. A line of the
    * `pair-candidates` file is an identity input only when `--phase4-include-coauthor-pairs` asks
    * for those pairs: `asIntake` therefore reports a bad `pair-candidates` line with NO task
    * (unattributed, still listed in `invalid-input.jsonl`), and `asIntakeWithCoauthorPairs`
    * attributes it to RESEARCHER_IDENTITY, the task its pair would have run in.
    */
  final case class Result(
      pairs: Vector[InputPair],
      invalid: Vector[InvalidInput],
      coauthorPairs: Vector[InputPair],
      counters: Map[String, Long]
  ) {
    def asIntake: IntakeResult =
      IntakeResult(
        pairs,
        invalid.map(i => if (i.file == PairsFile) i.copy(task = None) else i)
      )

    /** Round 17 N3: the pairs of the two files are merged here, and their line numbers are numbered
      * per file, so the conflict and duplicate rules order by [[Intake.fileRank]] first
      * (`match-candidates` before `pair-candidates`), not by the bare line number. A candidate and
      * a coauthor pair with the same endpoints therefore always keep the candidate's id and
      * provenance, whatever the two line numbers are.
      */
    def asIntakeWithCoauthorPairs: IntakeResult = {
      Intake.resolveDuplicates(IntakeResult(pairs ++ coauthorPairs, invalid))
    }
  }

  private def jsonOf(line: String): String =
    if (line.startsWith("{")) line
    else
      line.indexOf('\t') match {
        case -1 => line
        case i  => line.substring(i + 1)
      }

  private def nonBlank(lines: Seq[String]): Vector[(String, Int)] =
    lines.zipWithIndex.collect {
      case (l, i) if l.trim.nonEmpty => (jsonOf(l.trim), i + 1)
    }.toVector

  /** The same size and nesting guard as the queue intake, so no line can crash the run. */
  private def guard(json: String): Option[(String, String)] =
    SafeJson.check(json, Intake.MaxLineChars)

  /** Two identical work lines (same record, same content; where it was read from does not count)
    * are one record, like two identical mention lines; lines that differ stay ambiguous.
    */
  private def sameContent(w: WorkRecord): WorkRecord =
    w.copy(provenance = w.provenance.copy(counters = Map.empty, outputPath = None, textHash = None))

  private def split(raw: Option[String]): Vector[String] =
    raw.toVector
      .flatMap(_.split(";").toVector)
      .map(_.replace("#TAB#", "").trim)
      .filter(_.nonEmpty)

  private def recordKey(w: WorkRecord): String = s"${w.source.id}:${w.sourceRecordId}"

  private def workKey(w: WorkRecord): String =
    w.doi.fold(s"rec:${w.source.id}:${w.sourceRecordId}")("doi:" + _)

  private def sourcePath(w: WorkRecord) = w.provenance.inputPath

  private def locator(w: WorkRecord) =
    w.provenance.counters.get("input_offset").fold("")(o => s"offset $o")

  private def mentionView(w: WorkRecord, a: AuthorMention): Either[String, MentionView] = {
    val authorId = w.source match {
      case SourceType.OPENALEX         => a.externalIds.get("openalex")
      case SourceType.SEMANTIC_SCHOLAR =>
        a.externalIds.get("s2author").orElse(a.externalIds.get("s2"))
      case _ => None
    }
    for {
      pos <- AuthorPosition.fromOrdinal(a.ordinal).left.map(_.message)
      m <- MentionView
        .build(
          w.source,
          w.sourceRecordId,
          pos,
          a.rawName,
          workKey(w),
          Some(w.authors.size),
          a.orcid,
          authorId,
          split(a.affiliationRaw),
          w.authors.filterNot(_.ordinal == a.ordinal).map(_.rawName),
          w.doi,
          Some(w.title),
          w.year,
          None,
          None,
          sourcePath(w),
          locator(w)
        )
        .left
        .map(_.message)
    } yield m
  }

  private def workView(w: WorkRecord): Either[String, WorkView] =
    WorkView
      .build(
        w.source,
        w.sourceRecordId,
        w.doi,
        w.title,
        w.year,
        None,
        w.authors.map(_.rawName),
        w.arxivId,
        Vector.empty,
        None,
        sourcePath(w),
        locator(w),
        SourceWorkIds.of(w.source, w.sourceRecordId)
      )
      .left
      .map(_.message)

  def build(
      workLines: Seq[String],
      candidateLines: Seq[String],
      pairLines: Seq[String] = Seq.empty
  ): Result = {
    val invalid = Vector.newBuilder[InvalidInput]
    val counters = mutable.TreeMap.empty[String, Long].withDefaultValue(0L)
    def bump(k: String): Unit = counters(k) = counters(k) + 1
    def bad(
        file: String,
        line: Int,
        id: Option[String],
        task: Option[ResolutionTask],
        reason: String,
        detail: String
    ) = {
      bump("invalid." + reason); invalid += InvalidInput(line, id, task, reason, detail, file)
    }

    // ---- works ----
    val works = Vector.newBuilder[WorkRecord]
    nonBlank(workLines).foreach { (l, n) =>
      guard(l) match {
        case Some((reason, detail)) => bad(WorksFile, n, None, None, reason, detail)
        case None                   =>
          Contracts.read[WorkRecord](l) match {
            case Right(w) => bump("workRecordsRead"); works += w
            case Left(vs) =>
              bad(WorksFile, n, None, None, "WORK_RECORD_INVALID", vs.take(2).mkString("; "))
          }
      }
    }
    val ws = works.result()
    // identical lines are one record: the FIRST line's record is kept (its input offset is the
    // locator), the later copies are dropped
    def uniq[A, K](xs: Vector[A])(key: A => K): Vector[A] = {
      val seen = mutable.HashSet.empty[K]
      xs.filter(x => seen.add(key(x)))
    }
    val byWorkId = ws.groupBy(_.workId).map((k, v) => k -> uniq(v)(sameContent))
    val mentions: Map[String, Vector[(WorkRecord, AuthorMention)]] =
      ws.flatMap(w => w.authors.map(a => a.mentionId -> (w, a)))
        .groupBy(_._1)
        .map((k, v) => k -> uniq(v.map(_._2))(x => (sameContent(x._1), x._2)))
    counters("mentionsIndexed") = mentions.size.toLong

    def mentionOf(id: String): Either[(String, String), MentionView] =
      mentions.get(id) match {
        case None => Left(("UNKNOWN_MENTION", s"$id is not an author of any selected work"))
        case Some(Vector((w, a))) => mentionView(w, a).left.map(e => ("INVALID_MENTION", e))
        case Some(many)           =>
          Left(
            (
              "AMBIGUOUS_MENTION_ID",
              s"$id appears in ${many.map(x => recordKey(x._1)).sorted.mkString(", ")}; use selected-works"
            )
          )
      }
    def workOf(id: String): Either[(String, String), WorkView] =
      byWorkId.get(id) match {
        case None            => Left(("UNKNOWN_WORK", s"$id is not a selected work"))
        case Some(Vector(w)) => workView(w).left.map(e => ("INVALID_WORK", e))
        case Some(many)      =>
          Left(
            (
              "AMBIGUOUS_WORK_ID",
              s"$id appears in ${many.map(recordKey).sorted.mkString(", ")}; use selected-works"
            )
          )
      }

    // ---- match candidates ----
    val parsed = Vector.newBuilder[InputPair]
    def readCandidate(l: String, n: Int): Unit =
      Contracts.read[MatchCandidate](l) match {
        case Left(vs) =>
          bad(CandidatesFile, n, None, None, "MATCH_CANDIDATE_INVALID", vs.take(2).mkString("; "))
        case Right(c) =>
          bump("matchCandidatesRead")
          val task =
            if (c.kind == MatchCandidateKind.WORK) ResolutionTask.WORK
            else ResolutionTask.RESEARCHER_IDENTITY
          val pair: Either[(String, String), (ResolvableView, ResolvableView)] = task match {
            case ResolutionTask.WORK =>
              for (x <- workOf(c.leftId); y <- workOf(c.rightId))
                yield (x: ResolvableView, y: ResolvableView)
            case ResolutionTask.RESEARCHER_IDENTITY =>
              for (x <- mentionOf(c.leftId); y <- mentionOf(c.rightId))
                yield (x: ResolvableView, y: ResolvableView)
          }
          pair match {
            case Left((reason, detail)) =>
              bad(CandidatesFile, n, Some(c.candidateId), Some(task), reason, detail)
            case Right((x, y)) =>
              if (x.id == y.id || x.ref == y.ref)
                bad(CandidatesFile, n, Some(c.candidateId), Some(task), "SELF_PAIR", x.ref)
              else {
                bump("candidatesResolved")
                parsed += InputPair(n, c.candidateId, task, x, y, CandidatesFile)
              }
          }
      }
    nonBlank(candidateLines).foreach { (l, n) =>
      guard(l) match {
        case Some((reason, detail)) => bad(CandidatesFile, n, None, None, reason, detail)
        case None                   => readCandidate(l, n)
      }
    }
    // round 16 F2: the same conflict-first duplicate rule as every other intake (resolveDuplicates)
    val deduped = Intake.resolveDuplicates(IntakeResult(parsed.result(), Vector.empty))
    val kept = deduped.pairs
    val dups = deduped.invalid
    dups.foreach(d => bump("invalid." + d.reason))

    // ---- coauthor pair candidates (v2 only) ----
    val identityToMention: Map[String, String] =
      mentions.keys.toVector.flatMap(m => StableIds.identityId(m).toOption.map(_ -> m)).toMap
    val coauthor = Vector.newBuilder[InputPair]
    def readPair(l: String, n: Int): Unit =
      Intake.readCoauthorPair(l) match {
        case Left(vs) =>
          bad(
            PairsFile,
            n,
            None,
            Some(ResolutionTask.RESEARCHER_IDENTITY),
            "COAUTHOR_PAIR_INVALID",
            vs.take(2).mkString("; ")
          )
        case Right(p) =>
          bump("coauthorPairsRead")
          val pid = "cp-" + Hashing.hash32(
            "phase4-coauthor-pair/v1",
            p.researcherA,
            p.researcherB,
            p.workId
          )
          val ends = for {
            ma <- identityToMention.get(p.researcherA).toRight(("UNKNOWN_MENTION", p.researcherA))
            mb <- identityToMention.get(p.researcherB).toRight(("UNKNOWN_MENTION", p.researcherB))
            x <- mentionOf(ma)
            y <- mentionOf(mb)
            _ <- Either.cond(
              x.position == p.authorPositionA && y.position == p.authorPositionB,
              (),
              (
                "POSITION_MISMATCH",
                s"pair positions ${p.authorPositionA}/${p.authorPositionB} differ from mention positions ${x.position}/${y.position}"
              )
            )
          } yield (x, y)
          ends match {
            case Left((reason, detail)) =>
              bad(
                PairsFile,
                n,
                Some(pid),
                Some(ResolutionTask.RESEARCHER_IDENTITY),
                reason,
                detail
              )
            case Right((x, y)) =>
              bump("coauthorPairsResolved")
              coauthor += InputPair(n, pid, ResolutionTask.RESEARCHER_IDENTITY, x, y, PairsFile)
          }
      }
    nonBlank(pairLines).foreach { (l, n) =>
      guard(l) match {
        case Some((reason, detail)) =>
          bad(PairsFile, n, None, Some(ResolutionTask.RESEARCHER_IDENTITY), reason, detail)
        case None => readPair(l, n)
      }
    }
    Result(
      kept,
      invalid.result() ++ dups,
      coauthor.result().sortBy(_.pairId),
      counters.toMap
    )
  }
}
