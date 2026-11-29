package org.scholarchain.hadoop

import scala.collection.immutable.TreeMap

import org.scholarchain.core.*

/** Pre-resolution researcher identity (Phase 4 has no resolved researchers).
  *
  * Core validators require every researcher field of `AuthorshipRecord`, `PublicationTeam` and
  * `CoauthorPairCandidate` to be a researcher ID (`orcid:`, `openalex:A`, `s2author:` or
  * `scid-v1:<hash32>`); a mention ID (`am-v1:`) is not accepted. The provisional ID of a mention is
  * therefore `StableIds.identityId(mentionId)` = `scid-v1:` plus the hash of the mention ID: the
  * identity cluster of exactly that one mention (the singleton cluster whose anchor key is the
  * mention ID, which is the anchor rule of the `identityId` scaladoc for a one-member cluster).
  *
  * It makes NO identity claim: two mentions of one real person get two different provisional IDs,
  * `resolutionConfidence` of every `AuthorshipRecord` is 0.0 (no resolution was performed), and an
  * ORCID or OpenAlex author ID is deliberately NOT promoted to a researcher ID here (that is
  * identity policy, Phase 5). The mapping mention -> provisional ID is a pure function, so Phase 5
  * can re-map every team, authorship and pair by joining on the mention ID.
  */
object ProvisionalIdentity {
  val Policy = "singleton-mention/v1"
  val Confidence = 0.0

  def researcherId(mentionId: String): Either[Violation, String] = StableIds.identityId(mentionId)
}

/** Run-level facts the pure team logic needs. */
final case class TeamParams(
    runId: String,
    datasetSnapshot: String,
    inputPath: String,
    maxTeamSize: Int,
    ruleVersion: String = TeamLogic.RuleVersion,
    largeTeamMemberCeiling: Int = TeamLogic.LargeTeamMemberCeiling,
    progressEvery: Long = TeamLogic.ProgressEvery
)

/** Largest values seen by one reducer (the pipeline reports the maximum over reducers). */
final case class TeamStats(
    maxTeamSize: Int = 0,
    maxPairExpansion: Long = 0L,
    maxEmittedPairs: Long = 0L,
    works: Long = 0L
) {
  def merge(o: TeamStats): TeamStats =
    TeamStats(
      math.max(maxTeamSize, o.maxTeamSize),
      math.max(maxPairExpansion, o.maxPairExpansion),
      math.max(maxEmittedPairs, o.maxEmittedPairs),
      works + o.works
    )
}

/** The pure reduce-side logic of `TeamPairJob`: all source records of ONE work ID.
  *
  * Source selection: the same work ID can arrive from several sources (the same DOI in DBLP,
  * OpenAlex and Crossref). A mention ID depends only on (work ID, ordinal), so teams of different
  * sources for one work ID cannot both be kept. The record with the most authors wins (the ORCID
  * work-summary has one author, a Crossref or DBLP record the full list), ties broken by the source
  * ID and then by the content hash, so the choice is independent of arrival order, also above
  * `MaxTracked` distinct contents (the tracked set is the 64 smallest by that rank). Every other
  * distinct record is listed in a `conflicts` line (rule `team-source-selection`) and counted
  * `CROSS_SOURCE_WORK`; identical records are counted `DUPLICATE`. This is a pipeline choice for
  * team shape, not an identity or match decision.
  *
  * The winner is also written, unchanged, to `selected-works` (key = work ID): the single
  * representation per work ID that the blocking job reads, so that one mention ID never stands for
  * two different name spellings inside a block.
  *
  * Outputs for the winner with `n >= 1` authors: one `author-papers` row per author, one `teams`
  * row, and (for `2 <= n <= maxTeamSize`) the `n*(n-1)/2` `pair-candidates` rows. `n > maxTeamSize`
  * (distinct members): the team and author-papers ARE written, NO row goes to `pair-candidates`,
  * `OVERSIZED_TEAM` is counted and an explicit `team-overflow` line is written (team size,
  * `wouldEmitPairs`, `maxTeamSize`, `pairsEmitted: 0` for `pair-candidates`). The team's full
  * `n*(n-1)/2` pair set (P04-LATE-01) goes to the separate stream `large-team-pairs`: the same
  * `CoauthorPairCandidate` record, key (`researcherA|researcherB|workId`) and provenance as
  * `pair-candidates`, in the same canonical sorted order, counted `LARGE_TEAM_PAIRS_EMITTED`. The
  * overflow line says where they are: `largeTeamPairsStream`, `largeTeamPairsEmitted`,
  * `largeTeamPairsSkipped`, `largeTeamMemberCeiling`. Those rows are streamed to a `Sink`
  * (`PairExpansion.foreachPair`), never materialised, so memory is bounded by the member list.
  * Remaining bound: a team above `TeamParams.largeTeamMemberCeiling` (default
  * `LargeTeamMemberCeiling`, 10,000) gets the overflow line with `largeTeamPairsSkipped: true` and
  * no pairs, counted `LARGE_TEAM_PAIRS_SKIPPED`. `pair-candidates` stays the pairs of teams within
  * `maxTeamSize`, which is what the export and Spark read. `n == 0`: nothing is written,
  * `EMPTY_TEAM` is counted.
  */
object TeamLogic {

  /** Rule version of `team-pair`, written into every record's provenance and into the run ID.
    * P04-LATE-01 left it unchanged ON PURPOSE: the run ID is derived from the rule versions and
    * every `pair-candidates` record carries `ruleVersion` and `runId`, so a bump would change every
    * `pair-candidates` byte, which that change had to keep identical. The large-team behaviour is
    * named by `LargeTeamRuleVersion` in the `team-overflow` record instead.
    */
  val RuleVersion = "hadoop-team-pair/2"

  /** The rule that writes `large-team-pairs` (P04-LATE-01); field `largeTeamRuleVersion` of every
    * `team-overflow` TEAM record, so a record shows which behaviour produced it.
    */
  val LargeTeamRuleVersion = "hadoop-large-team-pairs/1"

  /** Large-team rows between two `Sink.progress()` calls (keeps a long reduce call alive). */
  val ProgressEvery = 100000L
  val OverflowSchema = "overflow-v1"
  val stage = "team-pair"
  private val MaxTracked = GroupResolver.MaxDistinct

  /** Hard ceiling of the large-team path (distinct members). A team above `maxTeamSize` and at most
    * this size has all its pairs streamed to `large-team-pairs`; a larger team gets only the
    * `team-overflow` record (`largeTeamPairsSkipped: true`) and `LARGE_TEAM_PAIRS_SKIPPED`. The
    * bound is NOT a memory bound (the pairs are streamed; memory is the member list): it limits the
    * output of ONE work, which one reducer writes in one `reduce` call. 10,000 members are
    * 49,995,000 rows, several GB of gzip SequenceFile from one record. It is a code constant, not a
    * `RunConfig` field, so the run ID and every existing output stay unchanged.
    */
  val LargeTeamMemberCeiling = 10000

  /** `resolve` that collects the large-team pairs into the returned `Outcome` (tests and small
    * teams). The job uses the four-argument form with a streaming `Sink`.
    */
  def resolve(workId: String, values: Iterator[String], p: TeamParams): (Outcome, TeamStats) = {
    val sink = new CollectingSink
    val (o, s) = resolve(workId, values, p, sink)
    (o ++ sink.outcome, s)
  }

  private final case class Cand(work: WorkRecord, raw: String, count: Long)

  private def rank(h: String, c: Cand): (Int, String, String) =
    (-c.work.authors.size, c.work.source.id, h)

  /** All source records of ONE work ID. Every output except the `large-team-pairs` rows is returned
    * in the `Outcome`; those rows (and any reject they cause) are written to `largePairs` as they
    * are produced, so they are never held in memory.
    */
  def resolve(
      workId: String,
      values: Iterator[String],
      p: TeamParams,
      largePairs: Sink
  ): (Outcome, TeamStats) = {
    var out = Outcome.empty
    // Ordered by the selection rank; the tracked set is the MaxTracked SMALLEST keys seen, so the
    // winner, the listed losers and `untracked` are the same for every arrival order.
    var byKey = TreeMap.empty[(Int, String, String), Cand]
    var seen = 0L
    var valid = 0L
    while (values.hasNext) {
      val raw = values.next()
      seen += 1
      Contracts.read[WorkRecord](raw) match {
        case Left(vs) => out = out ++ fail(p, workId, vs)
        case Right(w) =>
          valid += 1
          val h = GroupResolver.contentHash(raw).getOrElse("")
          val cand = Cand(w, raw, 1L)
          val key = rank(h, cand)
          byKey.get(key) match {
            case Some(c) =>
              byKey = byKey.updated(
                key,
                c.copy(count = c.count + 1, raw = if (raw < c.raw) raw else c.raw)
              )
            case None =>
              if (byKey.size < MaxTracked) byKey = byKey.updated(key, cand)
              else if (Ordering[(Int, String, String)].lt(key, byKey.lastKey))
                byKey = byKey.removed(byKey.lastKey).updated(key, cand)
          }
      }
    }
    val untracked = valid - byKey.values.map(_.count).sum
    if (byKey.isEmpty) (out, TeamStats())
    else {
      val ranked = byKey.toVector.map((k, c) => (k._3, c)) // already in rank order
      val (winnerHash, winner) = ranked.head
      out = out.count(ScholarChainCounters.DUPLICATE, byKey.values.map(_.count - 1).sum)
      if (ranked.size > 1 || untracked > 0) {
        out = out
          .count(ScholarChainCounters.CROSS_SOURCE_WORK)
          .emit(
            Streams.Conflicts,
            workId,
            ujson.write(
              ujson.Obj(
                "conflictSchemaVersion" -> "conflict-v1",
                "stream" -> Streams.Teams,
                "source" -> "multi",
                "id" -> workId,
                "rule" -> "team-source-selection: max authors, then source id, then content hash",
                "winnerSource" -> winner.work.source.id,
                "winnerAuthors" -> winner.work.authors.size,
                "winnerContentHash" -> winnerHash,
                "losers" -> ujson.Arr.from(ranked.tail.map { (h, c) =>
                  ujson.Obj(
                    "contentHash" -> h,
                    "source" -> c.work.source.id,
                    "authors" -> c.work.authors.size,
                    "count" -> ujson.Num(c.count.toDouble)
                  )
                }),
                "untrackedContents" -> ujson.Num(untracked.toDouble),
                "valuesSeen" -> ujson.Num(seen.toDouble),
                "runId" -> p.runId
              )
            )
          )
      }
      // the one representation of this work ID that the blocking job reads
      out = out
        .emit(Streams.SelectedWorks, workId, winner.raw)
        .count(ScholarChainCounters.SELECTED_WORKS_EMITTED)
      val (o, stats) = team(workId, winner.work, p, largePairs)
      (out ++ o, stats)
    }
  }

  private def prov(p: TeamParams, schema: SchemaVersion, recordId: String, c: Map[String, Long]) =
    Provenance(
      schema.current,
      SourceType.DERIVED,
      p.datasetSnapshot,
      recordId,
      p.inputPath,
      p.ruleVersion,
      p.runId,
      None,
      c,
      None
    )

  private def fail(p: TeamParams, workId: String, vs: Vector[Violation]): Outcome =
    Outcome.empty
      .count(ScholarChainCounters.SCHEMA_FAILURE)
      .reject(
        RejectRecord(
          stage,
          "derived",
          workId,
          p.inputPath,
          -1L,
          ReasonCode.SchemaFailure,
          RejectRecord.detailOf(vs),
          p.runId
        )
      )

  /** Team, authorships and pairs of one chosen work; large-team pairs are collected in the outcome.
    */
  def team(workId: String, w: WorkRecord, p: TeamParams): (Outcome, TeamStats) = {
    val sink = new CollectingSink
    val (o, s) = team(workId, w, p, sink)
    (o ++ sink.outcome, s)
  }

  /** Team, authorships and pairs of one chosen work; large-team pairs go to `largePairs`. */
  def team(workId: String, w: WorkRecord, p: TeamParams, largePairs: Sink): (Outcome, TeamStats) = {
    val n = w.authors.size
    if (n == 0) (Outcome.empty.count(ScholarChainCounters.EMPTY_TEAM), TeamStats(works = 1L))
    else {
      // The one-based position comes from AuthorPosition.fromOrdinal inside the same Either flow
      // as the researcher ID, so a Left becomes a SCHEMA_FAILURE reject via `fail`. A Left is
      // unreachable for a mention that passed WorkRecord validation (ordinal >= 0), so no test
      // can drive it through `team`; it is handled rather than thrown.
      val ids = w.authors.map(m =>
        for {
          r <- ProvisionalIdentity.researcherId(m.mentionId)
          pos <- AuthorPosition.fromOrdinal(m.ordinal)
        } yield (m, r, pos)
      )
      ids.collectFirst { case Left(v) => v } match {
        case Some(v) => (fail(p, workId, Vector(v)), TeamStats(works = 1L))
        case None    =>
          val members = ids.collect { case Right(x) => x }
          val rids = members.map(_._2)
          val positions = members.map { (_, rid, pos) => rid -> pos }.toMap
          var out = Outcome.empty
          members.foreach { (m, rid, _) =>
            val a = AuthorshipRecord(
              m.mentionId,
              workId,
              rid,
              m.ordinal,
              n,
              w.year,
              ProvisionalIdentity.Confidence,
              prov(
                p,
                SchemaVersions.AuthorshipRecord,
                m.mentionId,
                Map("team_size" -> n.toLong, "ordinal" -> m.ordinal.toLong)
              )
            )
            out = Contracts.write(a) match {
              case Right(j) =>
                out
                  .emit(Streams.AuthorPapers, s"${m.mentionId}|$workId", j)
                  .count(ScholarChainCounters.AUTHOR_PAPERS_EMITTED)
              case Left(vs) => out ++ fail(p, workId, vs)
            }
          }
          val sortedIds = rids.distinct.sorted
          val exp = PairExpansion.expand(rids, p.maxTeamSize)
          val team = PublicationTeam(
            workId,
            w.year,
            n,
            sortedIds,
            Vector.empty,
            prov(
              p,
              SchemaVersions.PublicationTeam,
              workId,
              Map("authors" -> n.toLong, "provisional_researcher_ids" -> sortedIds.size.toLong)
            )
          )
          out = Contracts.write(team) match {
            case Right(j) =>
              out.emit(Streams.Teams, workId, j).count(ScholarChainCounters.TEAMS_EMITTED)
            case Left(vs) => out ++ fail(p, workId, vs)
          }
          // repeated provisional IDs (not possible with distinct mention IDs, kept for safety)
          out = out.count(ScholarChainCounters.DUPLICATE, exp.duplicatesRemoved.toLong)
          val wouldEmit = PairExpansion.pairCount(exp.distinctMembers.toLong)
          exp.overflow match {
            case Some(ov) =>
              val skipped = ov.teamSize > p.largeTeamMemberCeiling
              val largeEmitted =
                if (skipped) 0L
                else largeTeamPairs(workId, w, n, rids, positions, p, largePairs)
              out = out
                .count(ScholarChainCounters.OVERSIZED_TEAM)
                .count(ScholarChainCounters.LARGE_TEAM_PAIRS_EMITTED, largeEmitted)
                .count(ScholarChainCounters.LARGE_TEAM_PAIRS_SKIPPED, if (skipped) 1L else 0L)
                .emit(
                  Streams.TeamOverflow,
                  workId,
                  ujson.write(
                    ujson.Obj(
                      "overflowSchemaVersion" -> OverflowSchema,
                      "kind" -> "TEAM",
                      "reasonCode" -> ReasonCode.OversizedTeam,
                      "workId" -> workId,
                      "teamSize" -> ov.teamSize,
                      "wouldEmitPairs" -> ujson.Num(ov.wouldEmitPairs.toDouble),
                      "maxTeamSize" -> ov.maxTeamSize,
                      "teamEmitted" -> true,
                      "pairsEmitted" -> 0,
                      "largeTeamPairsStream" -> Streams.LargeTeamPairs,
                      "largeTeamPairsEmitted" -> ujson.Num(largeEmitted.toDouble),
                      "largeTeamPairsSkipped" -> skipped,
                      "largeTeamMemberCeiling" -> p.largeTeamMemberCeiling,
                      "largeTeamRuleVersion" -> LargeTeamRuleVersion,
                      "runId" -> p.runId
                    )
                  )
                )
            case None =>
              if (n >= 2) {
                var emitted = 0L
                val pairProv =
                  prov(
                    p,
                    SchemaVersions.CoauthorPairCandidate,
                    workId,
                    Map("team_size" -> n.toLong)
                  )
                exp.pairs.foreach { (x, y) =>
                  CoauthorPairCandidate.canonical(
                    x,
                    y,
                    workId,
                    w.year,
                    n,
                    positions(x),
                    positions(y),
                    pairProv
                  ) match {
                    case Left(v)  => out = out ++ fail(p, workId, Vector(v))
                    case Right(c) =>
                      Contracts.write(c) match {
                        case Right(j) =>
                          out = out.emit(
                            Streams.PairCandidates,
                            s"${c.researcherA}|${c.researcherB}|$workId",
                            j
                          )
                          emitted += 1
                        case Left(vs) => out = out ++ fail(p, workId, vs)
                      }
                  }
                }
                out = out.count(ScholarChainCounters.EMITTED_PAIRS, emitted)
              }
          }
          (out, TeamStats(n, wouldEmit, out.counts.get(ScholarChainCounters.EMITTED_PAIRS), 1L))
      }
    }
  }

  /** Streams the `n*(n-1)/2` pairs of a team above `maxTeamSize` to `sink` (stream
    * `large-team-pairs`), one row at a time, in `PairExpansion` canonical order. The record, key
    * and provenance are those of `pair-candidates`. Returns the number of rows written. Every
    * `p.progressEvery` rows `sink.progress()` is called (no output; keeps the task alive). A core
    * `Left` (unreachable for distinct, validated researcher IDs) is counted `SCHEMA_FAILURE` and
    * written to `rejects` through the sink, never dropped.
    */
  private def largeTeamPairs(
      workId: String,
      w: WorkRecord,
      n: Int,
      rids: Vector[String],
      positions: Map[String, Int],
      p: TeamParams,
      sink: Sink
  ): Long = {
    var emitted = 0L
    val pairProv =
      prov(p, SchemaVersions.CoauthorPairCandidate, workId, Map("team_size" -> n.toLong))
    def failed(vs: Vector[Violation]): Unit = {
      sink.count(ScholarChainCounters.SCHEMA_FAILURE)
      fail(p, workId, vs).rejects.foreach(sink.reject)
    }
    PairExpansion.foreachPair(rids) { (x, y) =>
      CoauthorPairCandidate.canonical(
        x,
        y,
        workId,
        w.year,
        n,
        positions(x),
        positions(y),
        pairProv
      ) match {
        case Left(v)  => failed(Vector(v))
        case Right(c) =>
          Contracts.write(c) match {
            case Right(j) =>
              sink.emit(Streams.LargeTeamPairs, s"${c.researcherA}|${c.researcherB}|$workId", j)
              emitted += 1
              if (p.progressEvery > 0 && emitted % p.progressEvery == 0) sink.progress()
            case Left(vs) => failed(vs)
          }
      }
    }
    emitted
  }
}
