package org.scholarchain.hadoop

import scala.collection.mutable.ArrayBuffer

import org.scholarchain.core.*

/** Where pure reducer logic writes: lets `BlockLogic` stream (no output buffering in memory). */
trait Sink {
  def emit(stream: String, key: String, value: String): Unit
  def count(c: ScholarChainCounters, n: Long = 1L): Unit
  def reject(r: RejectRecord): Unit

  /** Tells the framework the task is alive during a long write (`HadoopSink`: `context.progress()`,
    * so `mapreduce.task.timeout` does not kill it). No output; the default does nothing. Called by
    * `TeamLogic` every `TeamParams.progressEvery` large-team rows (P04-LATE-01).
    */
  def progress(): Unit = ()
}

/** A `Sink` that collects an `Outcome`, for tests and small groups. */
final class CollectingSink extends Sink {
  var outcome: Outcome = Outcome.empty
  def emit(stream: String, key: String, value: String): Unit =
    outcome = outcome.emit(stream, key, value)
  def count(c: ScholarChainCounters, n: Long = 1L): Unit = outcome = outcome.count(c, n)
  def reject(r: RejectRecord): Unit = outcome = outcome.reject(r)
}

/** Run-level facts the blocking logic needs. */
final case class BlockParams(
    runId: String,
    datasetSnapshot: String,
    inputPath: String,
    maxBlockSize: Int,
    maxTeamSize: Int,
    ruleVersion: String = BlockingLogic.RuleVersion,
    maxCandidatesPerMember: Int = 0
)

/** One member of a block as shuffled (compact JSON, field names are single letters to keep the
  * shuffle small). `kind` is `M` (author mention) or `W` (work). `keys` are ALL keys of this member
  * for the block type, sorted; a pair is emitted only by the block whose key is the smallest common
  * key, so a pair that shares several keys of one type gives ONE candidate.
  */
final case class Member(
    kind: String,
    id: String,
    source: String,
    workId: String,
    name: String,
    orcid: Option[String],
    affiliation: String,
    title: String,
    year: Option[Int],
    venue: Option[String],
    doi: Option[String],
    authors: Int,
    keys: Vector[String]
) {
  def toJson: String = {
    val o = ujson.Obj(
      "k" -> kind,
      "id" -> id,
      "s" -> source,
      "w" -> workId,
      "ks" -> ujson.Arr.from(keys.map(ujson.Str(_)))
    )
    if (name.nonEmpty) o("n") = name
    orcid.foreach(o("o") = _)
    if (affiliation.nonEmpty) o("a") = affiliation
    if (title.nonEmpty) o("t") = title
    year.foreach(y => o("y") = y)
    venue.foreach(o("v") = _)
    doi.foreach(o("d") = _)
    if (kind == "W") o("c") = authors
    ujson.write(o)
  }
}

object Member {
  def parse(json: String): Either[String, Member] =
    J.parsed(json).flatMap { v =>
      (J.str(v, "k"), J.str(v, "id")) match {
        case (Some(k), Some(id)) =>
          Right(
            Member(
              k,
              id,
              J.str(v, "s").getOrElse(""),
              J.str(v, "w").getOrElse(""),
              J.str(v, "n").getOrElse(""),
              J.str(v, "o"),
              J.str(v, "a").getOrElse(""),
              J.str(v, "t").getOrElse(""),
              J.int(v, "y"),
              J.str(v, "v"),
              J.str(v, "d"),
              J.int(v, "c").getOrElse(0),
              J.arr(v, "ks").collect { case ujson.Str(s) => s }
            )
          )
        case _ => Left("block member without k/id")
      }
    }
}

/** Facts one blocking reducer saw (the pipeline reports the maximum over reducers). */
final case class BlockStats(
    blocks: Long = 0L,
    oversizedBlocks: Long = 0L,
    largestSize: Long = 0L,
    largestType: String = "",
    largestKey: String = "",
    peakBuffered: Int = 0
) {
  def merge(o: BlockStats): BlockStats = {
    // the larger block wins; equal sizes are ordered by (type, key) so the choice never depends on
    // how blocks were spread over reducers
    val oWins = o.largestSize > largestSize ||
      (o.largestSize == largestSize && o.largestSize > 0 &&
        Ordering[(String, String)].lt((o.largestType, o.largestKey), (largestType, largestKey)))
    val bigger = if (oWins) o else this
    BlockStats(
      blocks + o.blocks,
      oversizedBlocks + o.oversizedBlocks,
      bigger.largestSize,
      bigger.largestType,
      bigger.largestKey,
      math.max(peakBuffered, o.peakBuffered)
    )
  }
}

/** Blocking (Job 4): candidate generation without final decisions.
  *
  * Block types (`MatchCandidate.blockType`) and keys, all from `TextNorm.fold`ed text:
  *   - `NAME_INITIALS` (mentions): `surname|first initial` (`BlockingKeys.surnameInitial`);
  *   - `NAME_TOKEN` (mentions): sorted distinct name tokens joined by `+`, at least two tokens;
  *   - `AFFILIATION_SURNAME` (mentions): `surname|first affiliation segment` (first 100 chars);
  *   - `COAUTHOR_CONTEXT` (mentions): `surname|initial#coauthorSurname|coauthorInitial`, one key
  *     per coauthor on the work (skipped when the team is above `maxTeamSize`: counted as
  *     `OVERSIZED_TEAM_CONTEXT_SKIPPED`, and a `BLOCK_TYPE_SKIPPED` row with reason
  *     `OVERSIZED_TEAM_CONTEXT_SKIPPED`, work ID and team size goes to `block-overflow`);
  *   - `TITLE_YEAR` (works): first six folded title tokens and the year (needs 3+ tokens);
  *   - `VENUE_YEAR` (works): venue ID and year.
  *
  * Memory bound: the reducer receives the members of one block SORTED by (member id, value hash)
  * (secondary sort, see `BlockPartitioner` / `BlockGroupingComparator`) and holds at most
  * `maxBlockSize` members. A block that has more members is `OVERSIZED_BLOCK`: its members are
  * streamed out in chunks of at most `maxBlockSize` ids to the `block-overflow` stream (rows of
  * kind `BLOCK_CHUNK`) and a final `BLOCK_SUMMARY` row carries the block key, type, size, chunk
  * count and reason. No candidate is emitted for such a block and no member is dropped; the
  * overflow stream is the deferred work item for Phase 5 (for example a second-level key such as
  * surname + full given name, or a venue + year + title-token key), or a rerun with a larger
  * `maxBlockSize`.
  *
  * Bound before the reducer (P04-LATE-02, `BlockPrePassRuleVersion`): in the pipeline the
  * `block-size` pre-pass (`BlockSizeJob`, `BlockSizeLogic`) first counts the distinct members of
  * every key with this same `mapWork`, and the blocking mapper re-keys the members of each key
  * above its bound (`boundFor`) into chunk groups (`ChunkShuffleStream`; chunk `c` = distinct ranks
  * `[c * bound, (c + 1) * bound)`, the same chunks `reduce` writes). `reduceChunk` handles one
  * chunk and the chunk-0 group writes the one `BLOCK_SUMMARY` (`boundStage: "pre-pass"`), so the
  * whole oversize group never reaches one reducer. `reduce` keeps the reducer-side bound for a
  * block that was not re-keyed (no pre-pass directory, or the oversize list above its ceiling;
  * `boundStage: "reducer"`). `match-candidates` and the counters are the same either way.
  *
  * Within the bound every pair of distinct members is a candidate (once, at the smallest common
  * key), with the features documented on `features`. `blockSize` is the member count. Exception:
  * with the per-block candidate cap on (`maxCandidatesPerMember > 0`, rule
  * `blocking-candidate-cap/1`, see `CandidateCapVersion`) a block of more than `2K + 1` members
  * keeps only its hash-ring pairs.
  */
object BlockingLogic {

  /** `/2` (Phase 5, human decision 2026-11-06): the CJK name keys (`NAME_CJK_*`) and the changed
    * `MENTIONS_WITHOUT_NAME_KEY` meaning changed the output, so the rule version changed. It is
    * part of the run-id digest, so every run ID and provenance `ruleVersion` of the blocking output
    * changed with it. `FeatureVersion` is unchanged: the feature set and record shape are the same.
    */
  val RuleVersion = "hadoop-blocking/2"

  /** Per-block candidate cap (P15-WO-38, proposed in P15-WO-29): `--max-candidates-per-member K`.
    * With `K = 0` (the default) the cap is off and nothing changes: same rule version, same run ID,
    * same output. With `K > 0` the rule version of the blocking output is `CappedRuleVersion` and
    * every candidate records `max_candidates_per_member = K` in `provenance.counters`.
    *
    * Rule `blocking-candidate-cap/1` (hash ring per block): a block of `n` distinct members with
    * `n - 1 <= 2K` is not capped (every pair, exactly as with the cap off). A larger block places
    * its members on a ring ordered by
    * `(sha256(blockType \u0001 blockKey \u0001 memberId), memberId)`; a pair is kept only when the
    * two members are at most `K` ring steps apart, so every member has exactly `2K` ring neighbours
    * in that block and the block has `n * K` ring pairs. Because the smallest-common-key rule
    * (below) runs first, a ring pair whose smallest common key is another block is not emitted
    * here, so a member keeps AT MOST `2K` candidates per block and a capped block emits AT MOST
    * `n * K` pairs (on the B prefix at K = 5: 214,859 capped member-block entries x 5 = 1,074,295
    * ring pairs at most, 774,173 candidates kept in total). The ring depends only on the block's
    * member IDs, its type and key, and `K` (no randomness, no arrival or task order). The
    * smallest-common-key rule is applied first and is unchanged, so `PAIR_DEDUP_SKIPPED` does not
    * depend on `K`; a pair that the rule assigns to a capped block and that is not a ring pair
    * there is dropped (it is not moved to another block) and counted in `CAP_CANDIDATES_DROPPED`.
    *
    * Counters (only when `K > 0`): `CAP_BLOCKS_CAPPED` (blocks with `n - 1 > 2K`),
    * `CAP_MEMBERS_CAPPED` (member-block entries of those blocks: the sum of their `n`; a member in
    * several capped blocks is counted once per block, so this is not a count of distinct members),
    * `CAP_CANDIDATES_DROPPED` (pairs that the uncapped rule would have emitted and the cap did not)
    * and `CAP_CANDIDATES_KEPT` (candidate lines emitted, equal to `MATCH_CANDIDATES_EMITTED`). For
    * the same input, `CAP_CANDIDATES_KEPT + CAP_CANDIDATES_DROPPED` equals the
    * `MATCH_CANDIDATES_EMITTED` of the uncapped run.
    *
    * This is a stated deviation from "every pair within the bound is a candidate": dropped pairs
    * are not written anywhere (only counted), so recall on capped blocks is reduced by design.
    */
  val CandidateCapVersion = "blocking-candidate-cap/1"
  val CappedRuleVersion = s"$RuleVersion+$CandidateCapVersion"

  /** Largest accepted `maxCandidatesPerMember` (`2K` then covers the largest allowed block). */
  val MaxCandidatesPerMemberCeiling: Int = RunConfig.MaxBlockSizeCeiling / 2

  /** Provenance counter of each candidate of a capped run. */
  val CapProvenanceCounter = "max_candidates_per_member"

  /** The blocking rule version for a cap setting (`RuleVersion` when the cap is off). */
  def ruleVersionFor(maxCandidatesPerMember: Int): String =
    if (maxCandidatesPerMember > 0) CappedRuleVersion else RuleVersion

  /** Ring position of each member (index into `members`) under rule `blocking-candidate-cap/1`. */
  private[hadoop] def ringPositions(
      blockType: String,
      blockKey: String,
      members: Vector[Member]
  ): Array[Int] = {
    val order = members.indices.sortBy { i =>
      (Hashing.textHash(s"$blockType\u0001$blockKey\u0001${members(i).id}"), members(i).id)
    }
    val pos = new Array[Int](members.size)
    order.zipWithIndex.foreach((i, p) => pos(i) = p)
    pos
  }

  /** P04-LATE-02: rule of the `block-size` pre-pass and of the chunk re-keying it drives (see
    * `BlockSizeJob`). It is NOT part of `RuleVersion` and NOT in `PipelineDriver.RuleVersions` or
    * `ProducerVersions`: both feed the run-id digest, so a change there would change every run ID
    * and every golden although `match-candidates` is byte-identical (the P04-LATE-01 precedent,
    * `TeamLogic.RuleVersion`). It is recorded instead as the `ruleVersion` of the `block-size` job
    * (job manifest and run-manifest `jobGraph`), in every `oversize-keys` line, and as
    * `boundStage: "pre-pass"` in every `BLOCK_SUMMARY` the pre-pass drove.
    */
  val BlockPrePassRuleVersion = "hadoop-block-prepass/1"

  /** `boundStage` of a `BLOCK_SUMMARY`: where the size bound took effect. */
  val BoundStagePrePass = "pre-pass"
  val BoundStageReducer = "reducer"

  /** The size bound of a block type: `maxBlockSize`, or at most `CoarseBlockSizeCap` for the coarse
    * CJK key. Shared by the pre-pass and the reducer.
    */
  def boundFor(blockType: String, maxBlockSize: Int): Int =
    if (blockType == CjkNameKeys.First1Len) math.min(maxBlockSize, CjkNameKeys.CoarseBlockSizeCap)
    else maxBlockSize

  val FeatureVersion = "blocking-features-v1"
  val Stage = "blocking"
  val ShuffleStream = "block"

  /** P04-LATE-02: shuffle stream of the re-keyed members of an oversize block (one reduce group per
    * chunk: `blockchunk\u0001<type>\u0001<key>\u0001<chunkIndex>/<chunks>/<size>`).
    */
  val ChunkShuffleStream = "blockchunk"
  val NameInitials = "NAME_INITIALS"
  val NameToken = "NAME_TOKEN"
  val AffiliationSurname = "AFFILIATION_SURNAME"
  val CoauthorContext = "COAUTHOR_CONTEXT"
  val TitleYear = "TITLE_YEAR"
  val VenueYear = "VENUE_YEAR"

  /** Reason of the block-overflow summary row of a dropped coarse CJK block. */
  val CoarseDroppedReason = "COARSE_BLOCK_DROPPED"

  /** `reasonCode` of the block-overflow row for a work whose COAUTHOR_CONTEXT blocks were skipped.
    */
  val ContextSkippedReason = "OVERSIZED_TEAM_CONTEXT_SKIPPED"
  val MentionTypes: Vector[String] =
    Vector(NameInitials, NameToken, AffiliationSurname, CoauthorContext)
  val WorkTypes: Vector[String] = Vector(TitleYear, VenueYear)

  /** A block key must be non-blank and at most 512 chars: longer ones are cut and made unique. */
  private def capKey(k: String): String =
    if (k.length <= MatchCandidate.MaxBlockKeyLength) k
    else TextNorm.cut(k, 440) + "#" + Hashing.textHash(k).stripPrefix("sha256:").take(16)

  private def usable(k: String): Boolean = k.nonEmpty && !k.contains('\u0001')

  // ---- map side ---------------------------------------------------------------------------------

  /** One shuffle row. A key of a block that the `block-size` pre-pass found above its bound
    * (`oversize`, P04-LATE-02) goes to the CHUNK stream instead: the group key gains the member's
    * chunk tag (`<chunkIndex>/<chunks>/<size>`), so each chunk is its own reduce group, partitioned
    * on its own; the value and the member suffix are the same as on the plain key.
    */
  private def emission(
      blockType: String,
      key: String,
      m: Member,
      oversize: OversizeIndex
  ): Emission = {
    val json = m.toJson
    val h = Hashing.textHash(json).stripPrefix("sha256:").take(16)
    oversize.get(blockType, key) match {
      case None     => Emission(ShuffleStream, s"$blockType\u0001$key\u0001${m.id}\u0001$h", json)
      case Some(ob) =>
        Emission(
          ChunkShuffleStream,
          s"$blockType\u0001$key\u0001${ob.chunkTag(ob.chunkOf(m.id))}\u0001${m.id}\u0001$h",
          json
        )
    }
  }

  /** All shuffle emissions of one work (its mentions and the work itself). The block keys are the
    * same with or without `oversize`; `oversize` only re-keys the rows of oversize blocks (the
    * `block-size` pre-pass calls this with `OversizeIndex.Empty`, the blocking mapper with the
    * loaded index: one key rule for both jobs).
    */
  def mapWork(
      w: WorkRecord,
      p: BlockParams,
      oversize: OversizeIndex = OversizeIndex.Empty
  ): Outcome = {
    var out = Outcome.empty
    def add(blockType: String, key: String, m: Member): Unit = {
      out = out
        .copy(emissions = out.emissions :+ emission(blockType, key, m, oversize))
        .count(ScholarChainCounters.BLOCKING_KEYS_EMITTED)
    }
    val n = w.authors.size
    val surInit: Vector[Option[String]] =
      w.authors.map(a => BlockingKeys.surnameInitial(a.normalizedName))
    val coauthorOk = n <= p.maxTeamSize
    if (!coauthorOk) {
      // distinct from team-pair's OVERSIZED_TEAM (one work is counted by each job); an explicit row
      // in block-overflow says which work lost its COAUTHOR_CONTEXT blocks
      out = out
        .count(ScholarChainCounters.OVERSIZED_TEAM_CONTEXT_SKIPPED)
        .copy(emissions =
          out.emissions :+ Emission(
            Streams.BlockOverflow,
            w.workId,
            ujson.write(
              ujson.Obj(
                "overflowSchemaVersion" -> TeamLogic.OverflowSchema,
                "kind" -> "BLOCK_TYPE_SKIPPED",
                "reasonCode" -> ContextSkippedReason,
                "blockType" -> CoauthorContext,
                "workId" -> w.workId,
                "teamSize" -> n,
                "maxTeamSize" -> p.maxTeamSize,
                "runId" -> p.runId
              )
            )
          )
        )
    }
    w.authors.zipWithIndex.foreach { (a, i) =>
      val aff = a.affiliationRaw.map(_.split(';').head.trim).map(TextNorm.fold).getOrElse("")
      val surname = NameParts.of(a.normalizedName).surname
      def member(keys: Vector[String]) = Member(
        "M",
        a.mentionId,
        w.source.id,
        w.workId,
        a.normalizedName,
        a.orcid,
        TextNorm.cut(aff, 120),
        "",
        w.year,
        None,
        None,
        n,
        keys
      )
      val keysBefore = out.counts.get(ScholarChainCounters.BLOCKING_KEYS_EMITTED)
      val initialsKey = BlockingKeys.surnameInitial(a.normalizedName).map(capKey).filter(usable)
      val tokenKey = BlockingKeys.nameToken(a.normalizedName).map(capKey).filter(usable)
      initialsKey.foreach(k => add(NameInitials, k, member(Vector(k))))
      tokenKey.foreach(k => add(NameToken, k, member(Vector(k))))
      Option
        .when(surname.nonEmpty && aff.nonEmpty)(capKey(s"$surname|${TextNorm.cut(aff, 100)}"))
        .filter(usable)
        .foreach(k => add(AffiliationSurname, k, member(Vector(k))))
      if (coauthorOk)
        surInit(i).foreach { me =>
          val keys = surInit.zipWithIndex
            .collect { case (Some(co), j) if j != i => capKey(s"$me#$co") }
            .filter(usable)
            .distinct
            .sorted
          keys.foreach(k => add(CoauthorContext, k, member(keys)))
        }
      // H2: CJK keys from the RAW name; the Latin keys above are unchanged
      var cjkKeys = 0
      if (CjkNameKeys.hasCjk(a.rawName)) {
        val r = CjkNameKeys.keys(a.rawName)
        r.reason match {
          case Some(CjkNameKeys.NameTooLong) =>
            out = out.count(ScholarChainCounters.NAME_CJK_NAME_TOO_LONG)
          case Some(_) => out = out.count(ScholarChainCounters.NAME_CJK_INVALID_TEXT)
          case None    => ()
        }
        r.keys.filter(ck => usable(ck.key)).foreach { ck =>
          add(ck.blockType, ck.key, member(Vector(ck.key)))
          out = out.count(ScholarChainCounters.NAME_KEYS_CJK_EMITTED)
          cjkKeys += 1
        }
      }
      if (initialsKey.isEmpty && tokenKey.isEmpty && cjkKeys == 0)
        out = out.count(ScholarChainCounters.MENTIONS_WITHOUT_NAME_KEY)
      if (out.counts.get(ScholarChainCounters.BLOCKING_KEYS_EMITTED) == keysBefore)
        out = out.count(ScholarChainCounters.MENTIONS_WITHOUT_ANY_KEY)
    }
    val normTitle = w.normalizedTitle
    def workMember(keys: Vector[String]) = Member(
      "W",
      w.workId,
      w.source.id,
      w.workId,
      "",
      None,
      "",
      TextNorm.cut(normTitle, 300),
      w.year,
      w.venueId,
      w.doi,
      n,
      keys
    )
    BlockingKeys.titleYear(normTitle, w.year).map(capKey).filter(usable).foreach { k =>
      add(TitleYear, k, workMember(Vector(k)))
    }
    for { v <- w.venueId; y <- w.year } {
      val k = capKey(s"$v|$y")
      if (usable(k)) add(VenueYear, k, workMember(Vector(k)))
    }
    out
  }

  // ---- features ---------------------------------------------------------------------------------

  private def tokenJaccard(a: String, b: String): Double = {
    val ta = a.split(' ').filter(_.nonEmpty).toSet
    val tb = b.split(' ').filter(_.nonEmpty).toSet
    val u = (ta union tb).size
    if (u == 0) 0.0 else (ta intersect tb).size.toDouble / u
  }
  private def flag(b: Boolean): Double = if (b) 1.0 else 0.0

  /** Deterministic pair features, `featureVersion = blocking-features-v1`, all finite in [0, 1].
    *
    * Mention pairs: the six `name-features-v1` features of `NameFeatures.pair` plus `same_work`
    * (both mentions are on the same work), `same_source`, `orcid_match` (both have an ORCID and it
    * is equal), `orcid_conflict` (both have an ORCID and it differs) and
    * `affiliation_token_jaccard` (folded affiliation tokens, 0 if either is blank).
    *
    * Work pairs: `title_token_jaccard`, `year_equal` (both years known and equal), `venue_equal`
    * (both venue IDs known and equal), `doi_equal`, `author_count_ratio` (smaller / larger author
    * count, 0 if either is 0) and `same_source`.
    */
  def features(a: Member, b: Member): Map[String, Double] =
    if (a.kind == "M")
      NameFeatures.pair(a.name, b.name) ++ Map(
        "same_work" -> flag(a.workId == b.workId),
        "same_source" -> flag(a.source == b.source),
        "orcid_match" -> flag(a.orcid.isDefined && a.orcid == b.orcid),
        "orcid_conflict" -> flag(a.orcid.isDefined && b.orcid.isDefined && a.orcid != b.orcid),
        "affiliation_token_jaccard" -> tokenJaccard(a.affiliation, b.affiliation)
      )
    else
      Map(
        "title_token_jaccard" -> tokenJaccard(a.title, b.title),
        "year_equal" -> flag(a.year.isDefined && a.year == b.year),
        "venue_equal" -> flag(a.venue.isDefined && a.venue == b.venue),
        "doi_equal" -> flag(a.doi.isDefined && a.doi == b.doi),
        "author_count_ratio" -> (if (a.authors <= 0 || b.authors <= 0) 0.0
                                 else
                                   math.min(a.authors, b.authors).toDouble / math
                                     .max(a.authors, b.authors)),
        "same_source" -> flag(a.source == b.source)
      )

  // ---- reduce side ------------------------------------------------------------------------------

  /** `<stream>\u0001<type>\u0001<key>` of a shuffle key (drops the member suffix); for the chunk
    * stream `blockchunk\u0001<type>\u0001<key>\u0001<chunk tag>` (one group per chunk).
    */
  def groupOf(shuffleKey: String): String = {
    val parts = shuffleKey.split('\u0001')
    if (parts.length >= 4 && parts(0) == ChunkShuffleStream) parts.take(4).mkString("\u0001")
    else if (parts.length >= 3) parts.take(3).mkString("\u0001")
    else shuffleKey
  }

  private def chunkRow(
      blockType: String,
      blockKey: String,
      memberKind: String,
      chunkIndex: Int,
      ids: Iterable[String],
      runId: String
  ): String =
    ujson.write(
      ujson.Obj(
        "overflowSchemaVersion" -> TeamLogic.OverflowSchema,
        "kind" -> "BLOCK_CHUNK",
        "blockType" -> blockType,
        "blockKey" -> blockKey,
        "memberKind" -> (if (memberKind == "M") "RESEARCHER_MENTION" else "WORK"),
        "chunkIndex" -> chunkIndex,
        "memberIds" -> ujson.Arr.from(ids.map(ujson.Str(_))),
        "runId" -> runId
      )
    )

  /** The one `BLOCK_SUMMARY` row of an oversize block. The fields and their order are those of
    * `hadoop-blocking/2`; `boundStage` (P04-LATE-02) is appended last.
    */
  private def summaryRow(
      coarse: Boolean,
      blockType: String,
      blockKey: String,
      memberKind: String,
      size: Long,
      max: Int,
      chunks: Int,
      runId: String,
      boundStage: String
  ): String =
    if (coarse)
      ujson.write(
        ujson.Obj(
          "overflowSchemaVersion" -> TeamLogic.OverflowSchema,
          "kind" -> "BLOCK_SUMMARY",
          "reasonCode" -> CoarseDroppedReason,
          "blockType" -> blockType,
          "blockKey" -> blockKey,
          "memberKind" -> "RESEARCHER_MENTION",
          "size" -> ujson.Num(size.toDouble),
          "maxBlockSize" -> max,
          "chunks" -> 0,
          "candidatesEmitted" -> 0,
          "fallback" -> "none: coarse last-resort key; the WHOLE/PREFIX2/SUFFIX2 blocks stand",
          "runId" -> runId,
          "boundStage" -> boundStage
        )
      )
    else
      ujson.write(
        ujson.Obj(
          "overflowSchemaVersion" -> TeamLogic.OverflowSchema,
          "kind" -> "BLOCK_SUMMARY",
          "reasonCode" -> "BLOCK_EXCEEDS_MAX_BLOCK_SIZE",
          "blockType" -> blockType,
          "blockKey" -> blockKey,
          "memberKind" -> (if (memberKind == "M") "RESEARCHER_MENTION" else "WORK"),
          "size" -> ujson.Num(size.toDouble),
          "maxBlockSize" -> max,
          "chunks" -> chunks,
          "candidatesEmitted" -> 0,
          "fallback" -> "deferred: refine the key (second level) or rerun with a larger maxBlockSize",
          "runId" -> runId,
          "boundStage" -> boundStage
        )
      )

  /** Facts of a chunk group, for the `PREPASS_CHUNK_OVER_BOUND` counter of the Hadoop reducer. */
  final case class ChunkFacts(overBound: Long)

  /** Reduce of ONE chunk of an oversize block (P04-LATE-02; group key
    * `blockchunk\u0001<type>\u0001<key>\u0001<chunkIndex>/<chunks>/<size>`). The members arrive in
    * the same (member id, value hash) order as on the plain key, restricted to the chunk's ranks.
    * It counts `BLOCK_MEMBERS` (distinct members of the chunk), `DUPLICATE` and `CONFLICT` exactly
    * as the plain reducer does, and writes the chunk's `BLOCK_CHUNK` row (not for a coarse block,
    * which is dropped). Chunk 0 also counts `BLOCKS_SEEN` and `OVERSIZED_BLOCK` (or
    * `NAME_CJK_COARSE_BLOCKS_DROPPED`) and writes the block's one `BLOCK_SUMMARY` with the pre-pass
    * size and chunk count, `boundStage: "pre-pass"`. Memory: at most the bound of members. A chunk
    * that has more distinct members than the bound (only if the blocking input differed from the
    * pre-pass input) is written as several rows with the same `chunkIndex` and counted in
    * `overBound`; nothing is dropped.
    */
  def reduceChunk(
      groupKey: String,
      values: Iterator[String],
      p: BlockParams,
      sink: Sink
  ): (BlockStats, ChunkFacts) = {
    val parts = groupKey.split('\u0001')
    val (blockType, blockKey) = (parts(1), parts(2))
    val Array(ci, cn, sz) = parts(3).split('/')
    val (chunkIndex, chunks, size) = (ci.toInt, cn.toInt, sz.toLong)
    val coarse = blockType == CjkNameKeys.First1Len
    val max = boundFor(blockType, p.maxBlockSize)
    val buffer = ArrayBuffer.empty[String]
    var peak = 0
    var distinct = 0L
    var overBound = 0L
    var lastId = ""
    var lastRaw = ""
    var memberKind = "M"
    def flush(): Unit = {
      if (!coarse && buffer.nonEmpty) {
        sink.emit(
          Streams.BlockOverflow,
          blockKey,
          chunkRow(blockType, blockKey, memberKind, chunkIndex, buffer, p.runId)
        )
        sink.count(ScholarChainCounters.BLOCK_OVERFLOW_MEMBERS, buffer.size.toLong)
      }
      buffer.clear()
    }
    while (values.hasNext) {
      val raw = values.next()
      Member.parse(raw) match {
        case Left(why) =>
          sink.count(ScholarChainCounters.SCHEMA_FAILURE)
          sink.reject(
            RejectRecord(
              Stage,
              "derived",
              blockKey,
              p.inputPath,
              -1L,
              ReasonCode.JsonMalformed,
              why,
              p.runId
            )
          )
        case Right(m) =>
          if (m.id == lastId) {
            if (raw == lastRaw) sink.count(ScholarChainCounters.DUPLICATE)
            else sink.count(ScholarChainCounters.CONFLICT)
            lastRaw = raw
          } else {
            lastId = m.id
            lastRaw = raw
            memberKind = m.kind
            distinct += 1
            if (buffer.size >= max) { overBound += 1; flush() }
            buffer += m.id
            peak = math.max(peak, buffer.size)
          }
      }
    }
    sink.count(ScholarChainCounters.BLOCK_MEMBERS, distinct)
    flush()
    val first = chunkIndex == 0
    if (first) {
      sink.count(ScholarChainCounters.BLOCKS_SEEN)
      sink.count(
        if (coarse) ScholarChainCounters.NAME_CJK_COARSE_BLOCKS_DROPPED
        else ScholarChainCounters.OVERSIZED_BLOCK
      )
      sink.emit(
        Streams.BlockOverflow,
        blockKey,
        summaryRow(
          coarse,
          blockType,
          blockKey,
          memberKind,
          size,
          max,
          chunks,
          p.runId,
          BoundStagePrePass
        )
      )
    }
    val stats =
      if (first)
        BlockStats(1L, if (coarse) 0L else 1L, size, blockType, blockKey, peak)
      else BlockStats(0L, 0L, 0L, "", "", peak)
    (stats, ChunkFacts(overBound))
  }

  /** @param groupKey
    *   `block\u0001<type>\u0001<key>` (a longer key is cut to its first three parts)
    * @param values
    *   member JSON, sorted by member id (the job guarantees it; the logic also tolerates other
    *   orders within the bound)
    */
  def reduce(
      groupKey: String,
      values: Iterator[String],
      p: BlockParams,
      sink: Sink
  ): BlockStats = {
    val parts = groupKey.split('\u0001')
    val (blockType, blockKey) =
      if (parts.length >= 3) (parts(1), parts(2)) else ("UNKNOWN", groupKey)
    val coarse = blockType == CjkNameKeys.First1Len
    // a coarse block is dropped above CoarseBlockSizeCap members (the buffer never grows past it)
    val max = boundFor(blockType, p.maxBlockSize)
    val buffer = ArrayBuffer.empty[Member]
    var peak = 0
    var size = 0L
    var chunks = 0
    var overflowed = false
    var lastId = ""
    var lastRaw = ""
    var memberKind = "M"
    sink.count(ScholarChainCounters.BLOCKS_SEEN)

    def flushChunk(): Unit = {
      sink.emit(
        Streams.BlockOverflow,
        blockKey,
        chunkRow(blockType, blockKey, memberKind, chunks, buffer.map(_.id), p.runId)
      )
      sink.count(ScholarChainCounters.BLOCK_OVERFLOW_MEMBERS, buffer.size.toLong)
      chunks += 1
      buffer.clear()
    }

    while (values.hasNext) {
      val raw = values.next()
      Member.parse(raw) match {
        case Left(why) =>
          sink.count(ScholarChainCounters.SCHEMA_FAILURE)
          sink.reject(
            RejectRecord(
              Stage,
              "derived",
              blockKey,
              p.inputPath,
              -1L,
              ReasonCode.JsonMalformed,
              why,
              p.runId
            )
          )
        case Right(m) =>
          if (m.id == lastId) {
            // same member ID again: identical JSON is a duplicate; different JSON is a conflict
            // (the first one in (id, value hash) order is kept, so the choice is deterministic)
            if (raw == lastRaw) sink.count(ScholarChainCounters.DUPLICATE)
            else sink.count(ScholarChainCounters.CONFLICT)
            lastRaw = raw
          } else {
            lastId = m.id
            lastRaw = raw
            memberKind = m.kind
            size += 1
            if (buffer.size >= max) { // bound reached: this block is oversized
              overflowed = true
              if (coarse) buffer.clear() else flushChunk()
            }
            if (!(coarse && overflowed)) buffer += m
            peak = math.max(peak, buffer.size)
          }
      }
    }
    sink.count(ScholarChainCounters.BLOCK_MEMBERS, size)

    if (overflowed && coarse) {
      sink.count(ScholarChainCounters.NAME_CJK_COARSE_BLOCKS_DROPPED)
      sink.emit(
        Streams.BlockOverflow,
        blockKey,
        summaryRow(true, blockType, blockKey, memberKind, size, max, 0, p.runId, BoundStageReducer)
      )
    } else if (overflowed) {
      flushChunk()
      sink.count(ScholarChainCounters.OVERSIZED_BLOCK)
      sink.emit(
        Streams.BlockOverflow,
        blockKey,
        summaryRow(
          false,
          blockType,
          blockKey,
          memberKind,
          size,
          max,
          chunks,
          p.runId,
          BoundStageReducer
        )
      )
    } else if (buffer.size < 2) {
      sink.count(ScholarChainCounters.BLOCK_SINGLETON)
    } else {
      // out-of-order repeats of an ID (not adjacent; the job's sort order prevents them) are merged
      // too: equal members are DUPLICATE, different ones CONFLICT, and the kept member is the one
      // with the smallest JSON, so the result does not depend on arrival order
      val byId = buffer.toVector.groupBy(_.id).toVector.sortBy(_._1)
      val members = byId.map((_, ms) => ms.minBy(_.toJson))
      byId.foreach { (_, ms) =>
        val distinctContents = ms.distinct.size
        sink.count(ScholarChainCounters.DUPLICATE, (ms.size - distinctContents).toLong)
        if (distinctContents > 1)
          sink.count(ScholarChainCounters.CONFLICT, (distinctContents - 1).toLong)
      }
      expandPairs(blockType, blockKey, members, p, sink)
    }
    BlockStats(1L, if (overflowed && !coarse) 1L else 0L, size, blockType, blockKey, peak)
  }

  private def expandPairs(
      blockType: String,
      blockKey: String,
      members: Vector[Member],
      p: BlockParams,
      sink: Sink
  ): Unit = {
    val n = members.size
    val k = p.maxCandidatesPerMember
    val capOn = k > 0
    // capped only when the block is larger than a full ring neighbourhood (n - 1 > 2K)
    val capped = capOn && (n - 1).toLong > 2L * k
    val ring: Array[Int] = if (capped) ringPositions(blockType, blockKey, members) else Array.empty
    def onRing(i: Int, j: Int): Boolean = {
      val d = math.abs(ring(i) - ring(j))
      math.min(d, n - d) <= k
    }
    if (capped) {
      sink.count(ScholarChainCounters.CAP_BLOCKS_CAPPED)
      sink.count(ScholarChainCounters.CAP_MEMBERS_CAPPED, n.toLong)
    }
    val provCounters: Map[String, Long] =
      if (capOn) Map("block_size" -> n.toLong, CapProvenanceCounter -> k.toLong)
      else Map("block_size" -> n.toLong)
    if (n >= 2) {
      val kind =
        if (members.head.kind == "M") MatchCandidateKind.RESEARCHER_MENTION
        else MatchCandidateKind.WORK
      var i = 0
      while (i < n) {
        var j = i + 1
        while (j < n) {
          val (a, b) = (members(i), members(j))
          val common = a.keys.toSet.intersect(b.keys.toSet)
          if (common.nonEmpty && common.min != blockKey)
            sink.count(ScholarChainCounters.PAIR_DEDUP_SKIPPED)
          else if (capped && !onRing(i, j))
            sink.count(ScholarChainCounters.CAP_CANDIDATES_DROPPED)
          else {
            val prov = Provenance(
              SchemaVersions.MatchCandidate.current,
              SourceType.DERIVED,
              p.datasetSnapshot,
              blockKey,
              p.inputPath,
              p.ruleVersion,
              p.runId,
              None,
              provCounters,
              None
            )
            MatchCandidate.canonical(
              kind,
              a.id,
              b.id,
              blockKey,
              blockType,
              n,
              features(a, b),
              FeatureVersion,
              prov
            ) match {
              case Left(v)  => failed(sink, blockKey, p, Vector(v))
              case Right(c) =>
                Contracts.write(c) match {
                  case Right(j) =>
                    sink.emit(Streams.MatchCandidates, c.candidateId, j)
                    sink.count(ScholarChainCounters.MATCH_CANDIDATES_EMITTED)
                    if (capOn) sink.count(ScholarChainCounters.CAP_CANDIDATES_KEPT)
                  case Left(vs) => failed(sink, blockKey, p, vs)
                }
            }
          }
          j += 1
        }
        i += 1
      }
    }
  }

  private def failed(sink: Sink, key: String, p: BlockParams, vs: Vector[Violation]): Unit = {
    sink.count(ScholarChainCounters.SCHEMA_FAILURE)
    sink.reject(
      RejectRecord(
        Stage,
        "derived",
        key,
        p.inputPath,
        -1L,
        ReasonCode.SchemaFailure,
        RejectRecord.detailOf(vs),
        p.runId
      )
    )
  }
}
