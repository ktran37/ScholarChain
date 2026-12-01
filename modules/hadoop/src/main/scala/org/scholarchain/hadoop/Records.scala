package org.scholarchain.hadoop

import org.scholarchain.core.*

/** Logical stream names. Streams in `Streams.Shuffled` pass through the reducer (duplicate and
  * conflict detection); the others are written map-side. Stream names are also the output
  * sub-directory names.
  */
object Streams {
  val Works = "works"
  val Mentions = "mentions"
  val Venues = "venues"
  val Topics = "topics"
  val Institutions = "institutions"
  val Conflicts = "conflicts"
  val Rejects = "rejects"
  val InvalidOrcid = "invalid-orcid-evidence"
  val IdentifierEvidence = "identifier-evidence"
  // Stage B streams.
  val Enrichment = "enrichment"
  val WorkTopicLinks = "work-topic-links"
  val Teams = "teams"
  val AuthorPapers = "author-papers"
  val PairCandidates = "pair-candidates"
  val LargeTeamPairs = "large-team-pairs"
  val TeamOverflow = "team-overflow"
  val MatchCandidates = "match-candidates"
  val BlockOverflow = "block-overflow"
  val IdentifierLinks = "identifier-links"
  val Stats = "stats"
  val SelectedWorks = "selected-works"

  /** P04-LATE-02: side output of the `block-size` pre-pass (oversize block keys, sizes and chunk
    * boundaries). Read by the blocking job; not exported.
    */
  val OversizeKeys = "oversize-keys"

  /** Entity streams grouped by id in the reducer. */
  val Shuffled: Set[String] =
    Set(Works, Venues, Topics, Institutions, Enrichment, WorkTopicLinks)

  /** Hadoop `MultipleOutputs` names must be alphanumeric: name -> output sub-directory. */
  val NamedOutputs: Map[String, String] = Map(
    "works" -> Works,
    "mentions" -> Mentions,
    "venues" -> Venues,
    "topics" -> Topics,
    "institutions" -> Institutions,
    "conflicts" -> Conflicts,
    "rejects" -> Rejects,
    "invalidorcid" -> InvalidOrcid,
    "identifierevidence" -> IdentifierEvidence,
    "enrichment" -> Enrichment,
    "worktopiclinks" -> WorkTopicLinks,
    "teams" -> Teams,
    "authorpapers" -> AuthorPapers,
    "paircandidates" -> PairCandidates,
    "largeteampairs" -> LargeTeamPairs,
    "teamoverflow" -> TeamOverflow,
    "matchcandidates" -> MatchCandidates,
    "blockoverflow" -> BlockOverflow,
    "identifierlinks" -> IdentifierLinks,
    "stats" -> Stats,
    "selectedworks" -> SelectedWorks,
    "oversizekeys" -> OversizeKeys
  )

  /** Streams written as JSON text lines (readable); the rest are SequenceFile(Text, Text). */
  val TextStreams: Set[String] = Set(
    Conflicts,
    Rejects,
    InvalidOrcid,
    IdentifierEvidence,
    TeamOverflow,
    BlockOverflow,
    Stats,
    OversizeKeys
  )

  def namedOutput(stream: String): String =
    NamedOutputs
      .collectFirst { case (n, s) if s == stream => n }
      .getOrElse(
        throw new IllegalArgumentException(s"unknown stream $stream")
      )

  /** Composite shuffle key: `<stream>\u0001<id>`. */
  def shuffleKey(stream: String, id: String): String = s"$stream\u0001$id"
  def splitShuffleKey(key: String): (String, String) = {
    val i = key.indexOf('\u0001')
    (key.substring(0, i), key.substring(i + 1))
  }
}

/** What a mapper knows about the record it is reading: provenance inputs and reject context. */
final case class Ctx(
    runId: String,
    source: SourceType,
    sourceVersion: String,
    inputPath: String,
    ruleVersion: String,
    stage: String
) {
  def prov(
      schema: SchemaVersion,
      recordId: String,
      counters: Map[String, Long] = Map.empty,
      textHash: Option[String] = None
  ): Provenance =
    Provenance(
      schema.current,
      source,
      sourceVersion,
      recordId,
      inputPath,
      ruleVersion,
      runId,
      None,
      counters,
      textHash
    )

  def reject(key: String, offset: Long, code: String, detail: String): RejectRecord =
    RejectRecord(stage, source.id, key, inputPath, offset, code, detail, runId)

  def evidence(
      kind: String,
      key: String,
      raw: String,
      normalized: String,
      detail: String
  ): EvidenceLine =
    EvidenceLine(kind, source.id, key, raw, normalized, detail, inputPath, runId)
}

/** An author as read from a source, before normalisation. */
final case class MentionIn(
    rawName: String,
    orcidRaw: Option[String] = None,
    externalIds: Map[String, String] = Map.empty,
    affiliationRaw: Option[String] = None
)

/** A work as read from a source. `fallbackNamespace` names the work ID namespace used when there is
  * no usable DOI (`dblp`, `openalex`, `crossref`, `orcid-work`); the work ID is then
  * `StableIds.workId(fallbackNamespace, sourceRecordId)`.
  */
final case class WorkIn(
    sourceRecordId: String,
    fallbackNamespace: String,
    title: String,
    year: Option[Int],
    venueId: Option[String],
    doiRaw: Option[String],
    arxivId: Option[String],
    authors: Vector[MentionIn]
)

/** Builds a validated `WorkRecord` from a `WorkIn`, with identifier handling and evidence. */
object WorkAssembler {

  private def sequence[A](xs: Vector[Either[Outcome, A]]): Either[Outcome, Vector[A]] =
    xs.foldLeft[Either[Outcome, Vector[A]]](Right(Vector.empty)) {
      case (Right(acc), Right(a)) => Right(acc :+ a)
      case (Right(_), Left(o))    => Left(o)
      case (l @ Left(_), _)       => l
    }

  /** The work, its evidence lines and counters. On failure: a reject and no work. The `works`
    * emission has key `workId` and value the validated JSON; mentions are inside it and are
    * extracted later by the reducer.
    */
  def assemble(ctx: Ctx, in: WorkIn, offset: Long, bytes: Long): Outcome = {
    val title = in.title.trim
    if (title.isEmpty)
      Outcome.empty.reject(
        ctx.reject(in.sourceRecordId, offset, ReasonCode.MissingTitle, "title is blank")
      )
    else {
      var out = Outcome.empty
      val doi: Option[String] = in.doiRaw.flatMap { raw =>
        DoiResult.of(raw) match {
          case DoiResult.Ok(c)              => Some(c)
          case DoiResult.PercentRejected(r) =>
            out = out
              .count(ScholarChainCounters.DOI_PERCENT_REJECTED)
              .count(ScholarChainCounters.EVIDENCE_EMITTED)
              .emit(
                Streams.IdentifierEvidence,
                in.sourceRecordId,
                ctx
                  .evidence(
                    EvidenceLine.DoiPercent,
                    in.sourceRecordId,
                    r,
                    "",
                    "DOI has a literal '%'; ScholarChain limit, fell back to another identifier"
                  )
                  .toJson
              )
            None
          case DoiResult.Invalid(r, why) =>
            out = out
              .count(ScholarChainCounters.DOI_INVALID)
              .count(ScholarChainCounters.EVIDENCE_EMITTED)
              .emit(
                Streams.IdentifierEvidence,
                in.sourceRecordId,
                ctx.evidence(EvidenceLine.DoiInvalid, in.sourceRecordId, r, "", why).toJson
              )
            None
        }
      }
      val year = in.year.filter(y => y >= TimeWindow.MinYear && y <= TimeWindow.MaxYear)
      if (in.year.isDefined && year.isEmpty) out = out.count(ScholarChainCounters.YEAR_INVALID)

      val workIdE: Either[Violation, String] =
        doi.fold(StableIds.workId(in.fallbackNamespace, in.sourceRecordId))(d =>
          StableIds.workId("doi", d)
        )
      workIdE match {
        case Left(v) =>
          out.reject(ctx.reject(in.sourceRecordId, offset, ReasonCode.BadId, v.toString))
        case Right(workId) =>
          val mentionsE = sequence(in.authors.zipWithIndex.map { (m, i) =>
            mention(ctx, in, workId, m, i, offset)
          })
          mentionsE match {
            case Left(rejected) => out ++ rejected
            case Right(built)   =>
              val mentions = built.map(_._1)
              out = built.foldLeft(out)((acc, b) => acc ++ b._2)
              val counters = Map("authors" -> mentions.size.toLong) ++
                (if (offset >= 0) Map("input_offset" -> offset) else Map.empty) ++
                (if (bytes >= 0) Map("input_bytes" -> bytes) else Map.empty)
              val work = WorkRecord(
                workId,
                ctx.source,
                in.sourceRecordId,
                title,
                TextNorm.normalizeTitle(title),
                year,
                in.venueId,
                doi,
                in.arxivId,
                mentions,
                None,
                ctx.prov(
                  SchemaVersions.Work,
                  in.sourceRecordId,
                  counters,
                  Some(Hashing.textHash(title))
                )
              )
              Contracts.write(work) match {
                case Left(vs) =>
                  out
                    .count(ScholarChainCounters.SCHEMA_FAILURE)
                    .reject(
                      ctx.reject(
                        in.sourceRecordId,
                        offset,
                        ReasonCode.SchemaFailure,
                        RejectRecord.detailOf(vs)
                      )
                    )
                case Right(json) =>
                  out
                    .emit(Streams.Works, workId, json)
                    .count(ScholarChainCounters.ACCEPTED) // WORKS_EMITTED is counted by the reducer
              }
          }
      }
    }
  }

  private def mention(
      ctx: Ctx,
      in: WorkIn,
      workId: String,
      m: MentionIn,
      ordinal: Int,
      offset: Long
  ): Either[Outcome, (AuthorMention, Outcome)] = {
    val raw = m.rawName.trim
    val normalized = TextNorm.normalizeName(raw)
    if (raw.isEmpty || normalized.isEmpty)
      Left(
        Outcome.empty.reject(
          ctx.reject(
            in.sourceRecordId,
            offset,
            ReasonCode.BlankAuthorName,
            s"author at ordinal $ordinal has no usable name"
          )
        )
      )
    else
      StableIds.mentionId(workId, ordinal) match {
        case Left(v) =>
          Left(
            Outcome.empty.reject(
              ctx.reject(in.sourceRecordId, offset, ReasonCode.BadId, v.toString)
            )
          )
        case Right(mid) =>
          val (orcid, ev) = Orcid.classify(m.orcidRaw) match {
            case OrcidStatus.Valid(c)   => (Some(c), Outcome.empty)
            case OrcidStatus.Absent     => (None, Outcome.empty)
            case OrcidStatus.Invalid(r) =>
              (
                None,
                Outcome.empty
                  .count(ScholarChainCounters.ORCID_INVALID)
                  .count(ScholarChainCounters.EVIDENCE_EMITTED)
                  .emit(
                    Streams.InvalidOrcid,
                    mid,
                    ctx
                      .evidence(
                        EvidenceLine.InvalidOrcid,
                        in.sourceRecordId,
                        r,
                        "",
                        s"invalid ORCID on author ordinal $ordinal (mention $mid); never trusted"
                      )
                      .toJson
                  )
              )
          }
          val mention = AuthorMention(
            mid,
            workId,
            ordinal,
            raw,
            normalized,
            orcid,
            m.externalIds,
            m.affiliationRaw.map(_.trim).filter(_.nonEmpty),
            ctx.prov(
              SchemaVersions.AuthorMention,
              in.sourceRecordId,
              Map("ordinal" -> ordinal.toLong)
            )
          )
          Right((mention, ev))
      }
  }
}
