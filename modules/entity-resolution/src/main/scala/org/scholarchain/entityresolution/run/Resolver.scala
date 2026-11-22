package org.scholarchain.entityresolution.run

import scala.collection.mutable

import org.scholarchain.core.*
import org.scholarchain.entityresolution.adjudicate.*
import org.scholarchain.entityresolution.blocking.CjkNameKeys
import org.scholarchain.entityresolution.cluster.*
import org.scholarchain.entityresolution.features.FeatureDefs
import org.scholarchain.entityresolution.ids.IdRules
import org.scholarchain.entityresolution.model.*
import org.scholarchain.entityresolution.norm.Normalizer
import org.scholarchain.entityresolution.policy.{LoadedPolicy, PolicyLoader}
import org.scholarchain.entityresolution.resolve.*

final case class ResolveInput(
    queueText: String,
    inputPath: String,
    inputDigest: String,
    decidedAt: String,
    adjudicator: Option[BoundedAdjudicator],
    overrideMaxPairs: Option[Int] = None,
    llmPolicyOverride: Boolean = false,
    intake: Option[IntakeResult] = None
)

final case class TaskCounters(
    input: Long,
    accepted: Long,
    rejected: Long,
    unresolved: Long,
    conflict: Long,
    overflow: Long,
    invalid: Long,
    clusterMergesRefusedSize: Long,
    chainConflictsConverted: Long,
    byPathOutcome: Map[String, Long],
    clusterMergesRefusedCannotLink: Long = 0L,
    crossScriptGuarded: Long = 0L,
    crossScriptGuardSkippedLlm: Long = 0L,
    crossScriptInBand: Long = 0L,
    crossScriptInBandSkippedLlm: Long = 0L,
    crossScriptGuardWithheldAccept: Long = 0L,
    clustersWithRejectedPair: Long = 0L,
    linksFlaggedRejectedPair: Long = 0L,
    rejectedDecisionsInCluster: Long = 0L
)

final case class ReviewItem(decisionId: String, json: String)

final case class OverflowRecord(task: ResolutionTask, pairId: String, reason: String)

final case class ResolveOutput(
    runId: String,
    decisions: Vector[ResolutionDecision],
    links: Vector[CanonicalLink],
    counters: Map[ResolutionTask, TaskCounters],
    unattributedInvalid: Long,
    invalid: Vector[InvalidInput],
    overflow: Vector[OverflowRecord],
    reviewItems: Vector[ReviewItem],
    files: Map[String, String],
    manifestJson: String
)

/** End-to-end resolution of a candidate-pair file: intake, bounded pair expansion, the two
  * pipelines, optional LLM adjudication of the UNRESOLVED band, conflict-safe clustering, canonical
  * links, human review items, counters and the manifest. Pure: the same input gives byte-identical
  * files.
  *
  * Invariant per task (asserted): input = accepted + rejected + unresolved + conflict + overflow +
  * invalid. `invalid` also counts a valid-looking pair whose decision could not be built (reason
  * DECISION_BUILD_FAILED), so no input line is ever dropped.
  */
object Resolver {

  /** Round 14 F1: the decision of a valid LLM verdict. When the decision cannot be built, the pair
    * stays `unresolved` (UNRESOLVED) and the failure is recorded through `record` as a
    * `DECISION_BUILD_FAILED` adjudication record (the verdict itself is already recorded), so it is
    * never silent.
    */
  private[entityresolution] def adoptVerdict(
      built: Either[Vector[Violation], ResolutionDecision],
      unresolved: ResolutionDecision,
      verdict: String,
      record: (String, Seq[(String, ujson.Value)]) => Unit
  ): ResolutionDecision =
    built match {
      case Right(nd) => nd
      case Left(vs)  =>
        record(
          "DECISION_BUILD_FAILED",
          Seq(
            "verdict" -> ujson.Str(verdict),
            "violationCodes" -> ujson.Arr.from(vs.take(3).map(x => ujson.Str(x.code.toString))),
            "detail" -> ujson.Str(vs.take(3).map(_.message).mkString("; "))
          )
        )
        unresolved
    }

  /** `er-resolve/10` (P11-REPAIR-07, finding P11-R1-12, human decision "Flag it"): every LINKED
    * link of a cluster that contains a REJECTED decision between two of its members carries
    * `LinkUncertainty(CLUSTER_CONTAINS_REJECTED_PAIR, <those decision IDs>)`, and those IDs leave
    * the link's `decisionIds` (a rejected pair does not support the link). Clustering and every
    * decision outcome are unchanged from `er-resolve/9`; the link bytes and the manifest counters
    * differ, so the run ID and `ruleVersion` differ too.
    */
  val CodeVersion = "er-resolve/10"
  val ManifestSchema = "resolution-manifest-v2"
  val ReviewSchema = "resolution-review-v1"

  private def decisionPath(t: ResolutionTask, o: MatchOutcome) =
    s"decisions/task=$t/outcome=$o/decisions.jsonl"
  private def linkPath(t: ResolutionTask) = s"links/task=$t/canonical-links.jsonl"

  private def n(x: Long): ujson.Value = ujson.Num(x.toDouble)

  // P15-WO-43: chunked, so an output text past 715,827,882 chars does not overflow (same hash)
  private def sha(s: String) = LargeText.textHash(s)

  private def lines(xs: Seq[String]): String = if (xs.isEmpty) "" else xs.mkString("", "\n", "\n")

  private def viewFields(v: ResolvableView): Map[String, String] = v match {
    case m: MentionView =>
      Map(
        "source" -> m.source.id,
        "name" -> m.rawName,
        "position" -> m.position.toString,
        "affiliations" -> m.affiliations.mkString("; "),
        "coauthors" -> m.coauthors.mkString("; "),
        "title" -> m.title.getOrElse(""),
        "year" -> m.year.fold("")(_.toString),
        "venue" -> m.venue.getOrElse(""),
        "ids" -> m.ids.valid.map(_.qualified).mkString(" ")
      ).filter(_._2.nonEmpty)
    case w: WorkView =>
      Map(
        "source" -> w.source.id,
        "title" -> w.title,
        "year" -> w.year.fold("")(_.toString),
        "venue" -> w.venue.getOrElse(""),
        "authors" -> w.authors.mkString("; "),
        "ids" -> w.ids.valid.map(_.qualified).mkString(" ")
      ).filter(_._2.nonEmpty)
  }

  private def idRaws(v: ResolvableView): Vector[String] =
    v.ids.valid.map(_.raw) ++ v.ids.invalid.map(_.raw)

  private def summary(v: ResolvableView): ujson.Obj =
    ujson.Obj(
      "id" -> v.id,
      "ref" -> v.ref,
      "sourcePath" -> v.sourcePath,
      "locator" -> v.locator,
      "fields" -> ujson.Obj.from(
        viewFields(v).toVector.sortBy(_._1).map((k, x) => k -> (ujson.Str(x): ujson.Value))
      ),
      "rawIdentifiers" -> ujson.Arr.from(idRaws(v).map(ujson.Str(_)))
    )

  private final case class TaskRun(
      decisions: Vector[ResolutionDecision],
      results: Map[String, PairResult],
      views: Map[String, ResolvableView],
      pairIdOf: Map[String, String],
      overflow: Vector[OverflowRecord],
      buildFailures: Vector[InvalidInput],
      adjudications: Vector[ujson.Obj],
      crossScriptGuarded: Long = 0L,
      crossScriptGuardSkippedLlm: Long = 0L,
      crossScriptInBand: Long = 0L,
      crossScriptInBandSkippedLlm: Long = 0L,
      crossScriptGuardWithheldAccept: Long = 0L
  )

  private def runPairs[V <: ResolvableView](
      task: ResolutionTask,
      pairs: Vector[InputPair],
      pipe: PairPipeline[V],
      lp: LoadedPolicy,
      maxPairsOverride: Option[Int],
      adj: Option[BoundedAdjudicator]
  ): TaskRun = {
    val b = lp.policy.bounds
    val maxPairs = maxPairsOverride.getOrElse(b.maxPairs)
    val ordered = pairs.sortBy { p =>
      val ids = List(p.left.id, p.right.id).sorted
      (ids(0), ids(1), p.pairId)
    }
    val seen = mutable.HashSet.empty[String]
    val perItem = mutable.HashMap.empty[String, Int]
    var processed = 0
    val overflow = Vector.newBuilder[OverflowRecord]
    val failures = Vector.newBuilder[InvalidInput]
    val results = mutable.LinkedHashMap.empty[String, PairResult]
    val views = mutable.HashMap.empty[String, ResolvableView]
    val pairIdOf = mutable.HashMap.empty[String, String]
    // `Intake.dedupe` already removes a same-endpoint pair under another pairId; this guard keeps
    // a caller-supplied `ResolveInput.intake` that still holds one from overwriting the first
    // result (results are keyed by decisionId, which has the endpoints and no pairId).
    val endpoints = mutable.HashSet.empty[(String, String)]
    ordered.foreach { p =>
      val ids = Vector(p.left.id, p.right.id)
      val newItems = ids.count(!seen.contains(_))
      val reason =
        if (processed >= maxPairs) Some("PAIR_LIMIT")
        else if (seen.size + newItems > b.maxItems) Some("ITEM_LIMIT")
        else if (ids.exists(i => perItem.getOrElse(i, 0) >= b.maxPairsPerItem))
          Some("PER_ITEM_LIMIT")
        else None
      if (!endpoints.add((ids.min, ids.max)))
        failures += InvalidInput(
          p.line,
          Some(p.pairId),
          Some(task),
          "DUPLICATE_PAIR",
          "same endpoints as an earlier pair id"
        )
      else
        reason match {
          case Some(r) => overflow += OverflowRecord(task, p.pairId, r)
          case None    =>
            pipe.resolve(p.left.asInstanceOf[V], p.right.asInstanceOf[V], Some(p.pairId)) match {
              case Right(res) =>
                processed += 1
                ids.foreach { i =>
                  seen += i; perItem.update(i, perItem.getOrElse(i, 0) + 1)
                }
                views(p.left.id) = p.left
                views(p.right.id) = p.right
                results(res.decision.decisionId) = res
                pairIdOf(res.decision.decisionId) = p.pairId
              case Left(vs) =>
                failures += InvalidInput(
                  p.line,
                  Some(p.pairId),
                  Some(task),
                  "DECISION_BUILD_FAILED",
                  vs.take(3).mkString("; ")
                )
            }
        }
    }
    // LLM stage: UNRESOLVED only, in decision order, never an authoritative conflict.
    val adjRecords = Vector.newBuilder[ujson.Obj]
    var guardedN = 0L
    var guardSkipped = 0L
    var inBandN = 0L
    var inBandSkipped = 0L
    var withheldAccept = 0L
    val finals =
      results.values.toVector.sortBy(r => (r.decision.leftId, r.decision.rightId)).map { r =>
        val d = r.decision
        if (r.crossScriptGuarded) guardedN += 1
        if (r.crossScriptInBand) inBandN += 1
        if (r.crossScriptGuarded && r.shadowOutcome.contains(MatchOutcome.ACCEPTED))
          withheldAccept += 1
        (adj, d.outcome) match {
          // a guarded pair that no identifier decided (held by RI-GUARD-CROSS-SCRIPT, or UNRESOLVED
          // inside the band) is not a candidate for a model verdict: a verdict would be an ACCEPT
          // or REJECT by score on a transliteration-uncertain pair, and a model verdict is never
          // independent evidence (human decision H3, option b). The cases below are exhaustive for
          // the guarded UNRESOLVED decisions, so the model cannot change one.
          case (Some(_), MatchOutcome.UNRESOLVED) if r.crossScriptGuarded || r.crossScriptInBand =>
            if (r.crossScriptGuarded) guardSkipped += 1 else inBandSkipped += 1
            adjRecords += ujson.Obj(
              "decisionId" -> d.decisionId,
              "result" -> "SKIPPED",
              "code" -> "CROSS_SCRIPT_GUARD_NO_LLM"
            )
            d
          case (Some(a), MatchOutcome.UNRESOLVED) =>
            val cand = AdjudicationCandidate(
              task,
              d.leftId,
              d.rightId,
              viewFields(views(d.leftId)),
              viewFields(views(d.rightId)),
              d.evidence.filter(_.status == FeatureStatus.PRESENT).map(_.feature),
              d.score.getOrElse(lp.policy.neutralScore),
              lp.policy.version
            )
            val out = a.adjudicate(cand, r.idComparison)
            def rec(kind: String, extra: Seq[(String, ujson.Value)]) =
              adjRecords += ujson.Obj.from(
                Seq[(String, ujson.Value)]("decisionId" -> d.decisionId, "result" -> kind) ++ extra
              )
            out match {
              case AdjudicationOutcome.Decided(v, fromCache, key) =>
                rec(
                  v.verdict.wire,
                  Seq(
                    "cacheKey" -> key,
                    "fromCache" -> ujson.Bool(fromCache),
                    "evidence" -> ujson.Arr.from(v.evidence.map(ujson.Str(_))),
                    "rationaleUntrusted" -> v.rationale
                  )
                )
                v.verdict match {
                  case Verdict.ABSTAIN => d
                  case vd              =>
                    val o =
                      if (vd == Verdict.ACCEPT) MatchOutcome.ACCEPTED else MatchOutcome.REJECTED
                    // round 14 F1: a verdict whose decision cannot be built is recorded (see adoptVerdict)
                    Resolver.adoptVerdict(
                      pipe.builder.build(
                        d.leftId,
                        d.rightId,
                        ResolutionPath.LLM_ADJUDICATED,
                        o,
                        None,
                        d.evidence,
                        Vector(s"llm=${a.describe}", s"llm.cacheKey=$key"),
                        Vector(if (o == MatchOutcome.ACCEPTED) "LLM_ACCEPT" else "LLM_REJECT"),
                        d.provenance.sourceRecordId,
                        Some(a.config.modelVersion),
                        Some(a.config.promptVersion)
                      ),
                      d,
                      v.verdict.wire,
                      rec
                    )
                }
              case AdjudicationOutcome.FailedClosed(code, detail) =>
                rec("FAILED_CLOSED", Seq("code" -> code, "detail" -> detail))
                d
              case AdjudicationOutcome.Skipped(code) =>
                rec("SKIPPED", Seq("code" -> code))
                d
            }
          case _ => d
        }
      }
    TaskRun(
      finals,
      results.toMap,
      views.toMap,
      pairIdOf.toMap,
      overflow.result(),
      failures.result(),
      adjRecords.result(),
      guardedN,
      guardSkipped,
      inBandN,
      inBandSkipped,
      withheldAccept
    )
  }

  /** How a canonical ID was chosen. */
  enum CanonicalBasis { case EXTERNAL_ID, MIN_MEMBER_ID }

  /** Canonical ID of a cluster, with its basis.
    *
    * STABILITY POLICY (F9). Canonical IDs are RUN-SCOPED unless they rest on an external ID:
    *   - `EXTERNAL_ID` (researcher: a single ORCID, OpenAlex or Semantic Scholar author id shared
    *     by the members; work: a single DOI or OpenAlex work id): the canonical ID is a function of
    *     that identifier only, so adding or removing members does not change it (while the
    *     identifier stays the only one of its kind in the cluster).
    *   - `MIN_MEMBER_ID` (no usable external id): the canonical ID is derived from the smallest
    *     member ID, so it changes when a member that sorts lower joins the cluster, and every
    *     `cl-v1` link ID of the cluster changes with it. Such IDs must not be persisted or cited
    *     across runs without a crosswalk from member ID to canonical ID; the member ID (mention or
    *     source-record work ID) is the stable key. The link provenance counter
    *     `canonicalBasisExternalId` is 1 for EXTERNAL_ID and 0 for MIN_MEMBER_ID.
    */
  def canonicalIdFor(
      task: ResolutionTask,
      members: Vector[ResolvableView],
      withholdExternal: Boolean = false
  ): (String, CanonicalBasis) = {
    def single(kind: IdentifierKind): Option[String] = {
      val s = members.flatMap(_.ids.canonicals(kind)).distinct
      if (s.size == 1) Some(s.head) else None
    }
    val minId = members.map(_.id).min
    task match {
      case ResolutionTask.RESEARCHER_IDENTITY =>
        val ext =
          if (withholdExternal) None
          else
            Vector(
              single(IdentifierKind.ORCID).map("orcid:" + _),
              single(IdentifierKind.OPENALEX_AUTHOR).map("openalex:" + _),
              single(IdentifierKind.SEMANTIC_SCHOLAR_AUTHOR).map("s2author:" + _)
            ).flatten.find(IdFormat.isResearcherId)
        ext.fold((StableIds.identityId(minId).toOption.get, CanonicalBasis.MIN_MEMBER_ID))(e =>
          (e, CanonicalBasis.EXTERNAL_ID)
        )
      case ResolutionTask.WORK =>
        val ext = (if (withholdExternal) None else single(IdentifierKind.DOI))
          .flatMap(StableIds.workId("doi", _).toOption)
          .orElse(
            if (withholdExternal) None
            else
              single(IdentifierKind.OPENALEX_WORK).flatMap(StableIds.workId("openalex", _).toOption)
          )
        ext.fold((minId, CanonicalBasis.MIN_MEMBER_ID))(e => (e, CanonicalBasis.EXTERNAL_ID))
    }
  }

  private val HardRejectRules = Set("RI-D1", "RI-D2", "RI-D4")

  /** P11-R1-12 (`er-resolve/10`): the REJECTED decisions whose two endpoints ended in the same
    * cluster, by cluster root; each list is distinct and ascending. The clusterer is not changed: a
    * cluster is formed transitively through ACCEPTED decisions and is not split by such a decision.
    *
    * Which REJECTED decisions can be inside a cluster (by code reading of `Pipelines` and the
    * cannot-links built in `assemble`): a hard rule (RI-D1, RI-D2, RI-D4, on the
    * DETERMINISTIC_BIBLIOGRAPHIC path) is a `CannotLink`, and RI-D1 is also a same-record refusal,
    * so the clusterer never puts its pair in one cluster. What remains is a PROBABILISTIC rejection
    * (score at or below the reject threshold, either task), an LLM_ADJUDICATED rejection (verdict
    * REJECT, either task) and, for the WORK task, a WK-D2 rejection (unrelated titles, on the
    * DETERMINISTIC_BIBLIOGRAPHIC path; not in `HardRejectRules`). EXACT_IDENTIFIER never rejects
    * (an identifier disagreement is CONFLICT), and a guarded cross-script pair is UNRESOLVED.
    */
  private[entityresolution] def rejectedInCluster(
      clusterOf: Map[String, String],
      decisions: Vector[ResolutionDecision]
  ): Map[String, Vector[String]] =
    decisions
      .filter(d => d.outcome == MatchOutcome.REJECTED)
      .flatMap(d =>
        for {
          l <- clusterOf.get(d.leftId)
          r <- clusterOf.get(d.rightId)
          if l == r
        } yield l -> d.decisionId
      )
      .groupBy(_._1)
      .map((root, xs) => root -> xs.map(_._2).distinct.sorted)

  private def recordKeyOf(v: ResolvableView): Option[String] = v match {
    case m: MentionView => Some(m.source.id + "|" + m.sourceRecordId)
    case _              => None
  }

  def run(in: ResolveInput): Either[String, ResolveOutput] =
    for {
      rp <- PolicyLoader.load(ResolutionTask.RESEARCHER_IDENTITY)
      wp <- PolicyLoader.load(ResolutionTask.WORK)
      out <- runWith(in, Map(ResolutionTask.RESEARCHER_IDENTITY -> rp, ResolutionTask.WORK -> wp))
    } yield out

  private def runWith(
      in: ResolveInput,
      pols: Map[ResolutionTask, LoadedPolicy]
  ): Either[String, ResolveOutput] = {
    val adjDesc = in.adjudicator.fold("none")(a =>
      a.describe + "/" + a.config.modelVersion + "/" + a.config.promptVersion
    )
    val configDigest = Hashing.hash32(
      "resolve-config/v1",
      pols(ResolutionTask.RESEARCHER_IDENTITY).hash,
      pols(ResolutionTask.WORK).hash,
      IdRules.Version,
      FeatureDefs.Version,
      Normalizer.Version,
      adjDesc,
      in.overrideMaxPairs.fold("-")(_.toString),
      in.decidedAt,
      "canonical-id-policy/2",
      if (in.llmPolicyOverride) "llm-policy-override" else "-"
    )
    // Round 15 F8: the run id is derived from `in.inputDigest`, which the CALLER supplies; this method
    // does not re-hash the input. The production caller, run/ResolveCli.scala `resolve`, computes it
    // from the bytes it read (queue: the text hash of the file; Phase 4: the text hashes of the three
    // exports, the Phase 4 intake version and the coauthor flag). Test callers pass fixed digests.
    for {
      runId <- StableIds
        .runId("entity-resolution-resolve", CodeVersion, in.inputDigest, configDigest, 1)
        .left
        .map(_.toString)
      ctx = RunContext(runId, in.decidedAt, in.inputPath, in.inputDigest.take(23))
      // a caller-supplied intake gets the same endpoint check as the queue reader (idempotent)
      intake = Intake.refuseConflictingEndpoints(
        in.intake.getOrElse(Intake.readQueue(in.queueText))
      )
      outputs <- assemble(in, pols, ctx, intake, configDigest, adjDesc)
    } yield outputs
  }

  private def assemble(
      in: ResolveInput,
      pols: Map[ResolutionTask, LoadedPolicy],
      ctx: RunContext,
      intake: IntakeResult,
      configDigest: String,
      adjDesc: String
  ): Either[String, ResolveOutput] = {
    val runs: Map[ResolutionTask, TaskRun] = ResolutionTask.values.toVector.map { t =>
      val ps = intake.pairs.filter(_.task == t)
      t -> (t match {
        case ResolutionTask.RESEARCHER_IDENTITY =>
          runPairs(
            t,
            ps,
            Pipelines.researcher(pols(t), ctx),
            pols(t),
            in.overrideMaxPairs,
            in.adjudicator
          )
        case ResolutionTask.WORK =>
          runPairs(
            t,
            ps,
            Pipelines.work(pols(t), ctx),
            pols(t),
            in.overrideMaxPairs,
            in.adjudicator
          )
      })
    }.toMap

    val finalDecisions = mutable.ArrayBuffer.empty[ResolutionDecision]
    val links = mutable.ArrayBuffer.empty[CanonicalLink]
    val reviews = mutable.TreeMap
      .empty[(String, String), (ResolutionTask, ResolutionDecision, mutable.LinkedHashSet[String])]
    val counters = mutable.LinkedHashMap.empty[ResolutionTask, TaskCounters]
    val errors = Vector.newBuilder[String]
    val collisionWithheld = mutable.LinkedHashMap.empty[ResolutionTask, Long]
    val collisionViolations = mutable.LinkedHashMap.empty[ResolutionTask, Long]

    def review(t: ResolutionTask, d: ResolutionDecision, reason: String): Unit = {
      val k = (t.toString, d.decisionId)
      val e = reviews.getOrElseUpdate(k, (t, d, mutable.LinkedHashSet.empty[String]))
      e._3 += reason
      if (e._2 != d) reviews(k) = (t, d, e._3)
    }

    for (t <- ResolutionTask.values.toVector) {
      val tr = runs(t)
      val lp = pols(t)
      val builder = new DecisionBuilder(t, lp, ctx)
      val byId = mutable.LinkedHashMap.from(tr.decisions.map(d => d.decisionId -> d))
      val items = tr.views.values.toVector
        .sortBy(_.id)
        .map(v => ClusterItem(v.id, v.ids, recordKeyOf(v)))
      val edges = tr.decisions.filter(_.outcome == MatchOutcome.ACCEPTED).map { d =>
        AcceptedEdge(
          d.leftId,
          d.rightId,
          d.decisionId,
          EdgePriority.of(d.path),
          d.score.getOrElse(if (d.path == ResolutionPath.LLM_ADJUDICATED) 0.0 else 1.0)
        )
      }
      val rejected =
        tr.decisions.filter(_.outcome == MatchOutcome.REJECTED).map(d => (d.leftId, d.rightId))
      // Hard cannot-links: REJECTED by a deterministic hard rule (RI-D1, RI-D2, RI-D4).
      val cannotLinks = tr.decisions
        .filter(d =>
          d.outcome == MatchOutcome.REJECTED && d.path == ResolutionPath.DETERMINISTIC_BIBLIOGRAPHIC
        )
        .flatMap(d =>
          d.rulesFired.find(HardRejectRules.contains).map(r => CannotLink(d.leftId, d.rightId, r))
        )
      val cr =
        Clusterer.build(items, edges, lp.policy.bounds.maxClusterSize, rejected, cannotLinks)
      var converted = 0L
      cr.conflicts.foreach { c =>
        val old = byId(c.edge.decisionId)
        builder.build(
          old.leftId,
          old.rightId,
          old.path, // F10: the originating path is kept; the origin is also in chain-conflict.from
          MatchOutcome.CONFLICT,
          old.score,
          old.evidence,
          Vector(
            s"chain-conflict.reason=${c.reason}",
            s"chain-conflict.kinds=${c.kinds.mkString(",")}",
            s"chain-conflict.from=${old.path}/${old.outcome}"
          ),
          Vector("CHAIN_AUTHORITATIVE_CONFLICT"),
          old.provenance.sourceRecordId,
          old.modelVersion,
          old.promptVersion
        ) match {
          case Right(nd) =>
            byId(old.decisionId) = nd
            converted += 1
            review(t, nd, "CHAIN_AUTHORITATIVE_CONFLICT")
          case Left(vs) => errors += s"chain conflict rebuild failed: ${vs.take(2)}"
        }
      }
      cr.sizeRefused.foreach(e => review(t, byId(e.decisionId), "CLUSTER_SIZE_LIMIT"))
      cr.cannotLinkRefused.foreach { r =>
        val d = byId(r.edge.decisionId)
        review(t, d, "CLUSTER_CANNOT_LINK")
        // R3-4: the kind of cannot-link that fired (a rule id such as RI-D2, or SAME_RECORD)
        r.reasons.foreach { k =>
          val kind = if (k == "SAME_SOURCE_RECORD_DIFFERENT_POSITIONS") "SAME_RECORD" else k
          review(t, d, s"CLUSTER_CANNOT_LINK:$kind")
        }
      }
      // R3-5 (N3): one work, two positions, in different source records, inside one cluster.
      // A review item only; the merge is not refused (positions are not comparable across sources).
      if (t == ResolutionTask.RESEARCHER_IDENTITY) {
        cr.members.values.foreach { ms =>
          val mentions = ms.flatMap(id => tr.views.get(id)).collect { case m: MentionView => m }
          val flagged = mentions
            .groupBy(_.workKey)
            .values
            .flatMap { g =>
              for {
                a <- g
                b <- g
                if a.id < b.id && a.position != b.position && !a.sameSourceRecord(b)
              } yield Vector(a.id, b.id)
            }
            .flatten
            .toSet
          if (flagged.nonEmpty)
            byId.values
              .filter(d =>
                d.outcome == MatchOutcome.ACCEPTED &&
                  (flagged.contains(d.leftId) || flagged.contains(d.rightId)) &&
                  ms.contains(d.leftId) && ms.contains(d.rightId)
              )
              .foreach(d => review(t, d, "CLUSTER_SAME_WORK_MULTI_POSITION"))
        }
      }
      val byPair = byId.values.map(d => (d.leftId, d.rightId) -> d).toMap
      cr.negativeEdgesInCluster.foreach(p =>
        byPair.get(p).foreach(d => review(t, d, "CLUSTER_NEGATIVE_EDGE"))
      )
      byId.values.foreach { d =>
        if (d.outcome == MatchOutcome.UNRESOLVED) review(t, d, "UNRESOLVED")
        if (d.outcome == MatchOutcome.CONFLICT) review(t, d, "AUTHORITATIVE_CONFLICT")
        if (d.path == ResolutionPath.LLM_ADJUDICATED) review(t, d, "LLM_ADJUDICATED_UNVERIFIED")
        tr.results
          .get(d.decisionId)
          .filter(_.disagreement)
          .foreach(_ => review(t, d, "EVIDENCE_DISAGREEMENT"))
      }
      val decs = byId.values.toVector.sortBy(d => (d.leftId, d.rightId))
      finalDecisions ++= decs

      // canonical links, one per endpoint
      val touching = mutable.HashMap.empty[String, mutable.TreeSet[String]]
      decs.foreach { d =>
        touching.getOrElseUpdate(d.leftId, mutable.TreeSet.empty) += d.decisionId
        touching.getOrElseUpdate(d.rightId, mutable.TreeSet.empty) += d.decisionId
      }
      val decById = decs.map(d => d.decisionId -> d).toMap // R4-2: indexed once
      val canonicalRaw = cr.members.map { (root, ms) =>
        root -> canonicalIdFor(t, ms.map(tr.views))
      }
      // N1: one canonical ID must map to one cluster. Clusters kept apart (cannot-link, size
      // refusal) can share one external identifier; their external basis is withheld and the
      // cluster-unique smallest-member-ID basis is used for each of them instead.
      val collidingIds = canonicalRaw.toVector
        .filter(_._2._2 == CanonicalBasis.EXTERNAL_ID)
        .groupBy(_._2._1)
        .filter(_._2.size > 1)
        .keySet
      val canonicalOfCluster = canonicalRaw.map { (root, cb) =>
        if (cb._2 == CanonicalBasis.EXTERNAL_ID && collidingIds.contains(cb._1))
          root -> (canonicalIdFor(t, cr.members(root).map(tr.views), withholdExternal = true), true)
        else root -> (cb, false)
      }
      collisionWithheld(t) = canonicalOfCluster.values.count(_._2).toLong
      val clustersPerCanonical =
        canonicalOfCluster.toVector.groupBy(_._2._1._1).view.mapValues(_.size)
      collisionViolations(t) = clustersPerCanonical.count(_._2 > 1).toLong
      // P11-R1-12: clusters that hold a REJECTED pair; their LINKED links are flagged as uncertain
      val rejectedByCluster = rejectedInCluster(cr.clusterOf, decs)
      var linksFlagged = 0L
      tr.views.values.toVector.sortBy(_.id).foreach { v =>
        val root = cr.clusterOf(v.id)
        val size = cr.members(root).size
        val mine = touching.getOrElse(v.id, mutable.TreeSet.empty[String])
        val mineDecs = mine.toVector.flatMap(decById.get)
        val status =
          if (size > 1) LinkStatus.LINKED
          else if (mineDecs.exists(_.outcome == MatchOutcome.CONFLICT)) LinkStatus.CONFLICTED
          else if (mineDecs.exists(_.outcome == MatchOutcome.UNRESOLVED)) LinkStatus.UNRESOLVED
          else LinkStatus.SINGLETON
        val ((canonical, basis), withheld) = canonicalOfCluster(root)
        val exact = v.ids.valid.groupBy(_.qualified).toVector.sortBy(_._1).map(_._2.head)
        // only a LINKED link is flagged (a cluster with a rejected pair has two or more members, so
        // every one of its links is LINKED); the rejected IDs move from decisionIds to the flag
        val flagIds =
          if (status == LinkStatus.LINKED) rejectedByCluster.getOrElse(root, Vector.empty)
          else Vector.empty
        val uncertainty =
          if (flagIds.isEmpty) Vector.empty[LinkUncertainty]
          else
            Vector(LinkUncertainty(LinkUncertaintyReason.CLUSTER_CONTAINS_REJECTED_PAIR, flagIds))
        val flagSet = flagIds.toSet
        StableIds.canonicalLinkId(t, canonical, v.id, lp.policy.version) match {
          case Left(viol) => errors += s"link id for ${v.id}: $viol"
          case Right(lid) =>
            val link = CanonicalLink(
              lid,
              t,
              canonical,
              v.id,
              Vector(v.sourceQualified),
              exact,
              mine.toVector.filterNot(flagSet.contains),
              status,
              lp.policy.version,
              Provenance(
                SchemaVersions.CanonicalLink.current,
                SourceType.DERIVED,
                ctx.sourceVersion,
                v.sourceQualified,
                ctx.inputPath,
                DecisionBuilder.ruleVersionOf(lp.policy),
                ctx.runId,
                Some(linkPath(t)),
                Map(
                  "clusterSize" -> size.toLong,
                  "canonicalBasisExternalId" -> (if (basis == CanonicalBasis.EXTERNAL_ID) 1L
                                                 else 0L),
                  "canonicalBasisWithheldCollision" -> (if (withheld) 1L else 0L)
                ),
                None
              ),
              uncertainty
            )
            val vs = summon[Validator[CanonicalLink]].validate(link)
            if (vs.isEmpty) {
              links += link
              if (uncertainty.nonEmpty) linksFlagged += 1
            } else errors += s"link ${v.id} invalid: ${vs.take(2)}"
        }
      }
      // every member of a flagged cluster has a LINKED link, so the flagged links are exactly the
      // members of the flagged clusters
      val flaggedMembers = rejectedByCluster.keys.toVector.map(cr.members(_).size.toLong).sum
      if (linksFlagged != flaggedMembers)
        errors += s"link uncertainty invariant broken for $t: $linksFlagged flagged links, $flaggedMembers members of flagged clusters"

      val intakeInvalid = intake.invalid.count(_.task.contains(t)).toLong
      val inputN = intake.pairs.count(_.task == t).toLong + intakeInvalid
      def cnt(o: MatchOutcome) = decs.count(_.outcome == o).toLong
      counters(t) = TaskCounters(
        inputN,
        cnt(MatchOutcome.ACCEPTED),
        cnt(MatchOutcome.REJECTED),
        cnt(MatchOutcome.UNRESOLVED),
        cnt(MatchOutcome.CONFLICT),
        tr.overflow.size.toLong,
        intakeInvalid + tr.buildFailures.size,
        cr.counters("clusterMergesRefusedSize"),
        converted,
        decs
          .groupBy(d => s"${d.path}/${d.outcome}")
          .map((k, v) => k -> v.size.toLong)
          .toSeq
          .sortBy(_._1)
          .toMap,
        cr.counters("clusterMergesRefusedCannotLink"),
        tr.crossScriptGuarded,
        tr.crossScriptGuardSkippedLlm,
        tr.crossScriptInBand,
        tr.crossScriptInBandSkippedLlm,
        tr.crossScriptGuardWithheldAccept,
        rejectedByCluster.size.toLong,
        linksFlagged,
        rejectedByCluster.values.map(_.size.toLong).sum
      )
    }
    val errs = errors.result()
    if (errs.nonEmpty) Left(errs.mkString("; "))
    else {
      val unattributed = intake.invalid.count(_.task.isEmpty).toLong
      val invariantBroken = counters.collect {
        case (t, c)
            if c.accepted + c.rejected + c.unresolved + c.conflict + c.overflow + c.invalid != c.input =>
          t
      }
      val canonicalBroken = collisionViolations.collect { case (t, v) if v > 0 => t }
      if (invariantBroken.nonEmpty)
        Left(s"input disposition invariant broken for ${invariantBroken.mkString(",")}")
      else if (canonicalBroken.nonEmpty)
        Left(s"canonical id uniqueness invariant broken for ${canonicalBroken.mkString(",")}")
      else
        render(
          in,
          pols,
          ctx,
          intake,
          configDigest,
          adjDesc,
          runs,
          finalDecisions.toVector,
          links.toVector,
          counters.toMap,
          unattributed,
          reviews.values.toVector,
          collisionWithheld.toMap,
          collisionViolations.toMap
        )
    }
  }

  private def render(
      in: ResolveInput,
      pols: Map[ResolutionTask, LoadedPolicy],
      ctx: RunContext,
      intake: IntakeResult,
      configDigest: String,
      adjDesc: String,
      runs: Map[ResolutionTask, TaskRun],
      decisions0: Vector[ResolutionDecision],
      links: Vector[CanonicalLink],
      counters: Map[ResolutionTask, TaskCounters],
      unattributed: Long,
      reviews: Vector[(ResolutionTask, ResolutionDecision, mutable.LinkedHashSet[String])],
      collisionWithheld: Map[ResolutionTask, Long],
      collisionViolations: Map[ResolutionTask, Long]
  ): Either[String, ResolveOutput] = {
    val decisions = decisions0.map { d =>
      d.copy(provenance = d.provenance.copy(outputPath = Some(decisionPath(d.task, d.outcome))))
    }
    val files = mutable.LinkedHashMap.empty[String, String]
    val problems = Vector.newBuilder[String]
    def ser[T](x: T)(using rw: ScholarPickler.ReadWriter[T], v: Validator[T]): String =
      Contracts.write(x) match {
        case Right(s) => s
        case Left(vs) => problems += vs.take(2).toString; ""
      }
    for (t <- ResolutionTask.values.toVector; o <- MatchOutcome.values.toVector)
      files(decisionPath(t, o)) = lines(
        decisions
          .filter(d => d.task == t && d.outcome == o)
          .sortBy(d => (d.leftId, d.rightId))
          .map(ser(_))
      )
    for (t <- ResolutionTask.values.toVector)
      files(linkPath(t)) = lines(links.filter(_.task == t).sortBy(_.memberId).map(ser(_)))

    val items = reviews.sortBy(r => (r._1.toString, r._2.decisionId)).map { (t, d, reasons) =>
      val tr = runs(t)
      val res = tr.results.get(d.decisionId)
      val json = ujson.Obj(
        "schemaVersion" -> ReviewSchema,
        "reviewItemId" -> ("rv-" + Hashing
          .hash32("resolution-review/v1", t.toString, d.decisionId)),
        "task" -> t.toString,
        "decisionId" -> d.decisionId,
        "pairId" -> tr.pairIdOf.getOrElse(d.decisionId, ""),
        "outcome" -> d.outcome.toString,
        "path" -> d.path.toString,
        "score" -> d.score.fold[ujson.Value](ujson.Null)(ujson.Num(_)),
        "reasons" -> ujson.Arr.from(reasons.toVector.sorted.map(ujson.Str(_))),
        "shadowOutcome" -> res
          .flatMap(_.shadowOutcome)
          .fold[ujson.Value](ujson.Null)(o => ujson.Str(o.toString)),
        "rulesFired" -> ujson.Arr.from(d.rulesFired.map(ujson.Str(_))),
        "left" -> summary(tr.views(d.leftId)),
        "right" -> summary(tr.views(d.rightId)),
        "state" -> "UNREVIEWED",
        "label" -> "",
        "reviewer" -> "",
        "reviewedAt" -> "",
        "adjudicationStatus" -> ""
      )
      ReviewItem(d.decisionId, ujson.write(json))
    }
    files("review/resolution-review-queue.jsonl") = lines(items.map(_.json))
    val invalidAll = intake.invalid ++ runs.values.flatMap(_.buildFailures)
    files("invalid/invalid-input.jsonl") = lines(
      invalidAll
        .sortBy(i => (i.file, i.line, i.pairId.getOrElse("")))
        .map(i =>
          ujson.write(
            ujson.Obj(
              "file" -> i.file,
              "line" -> n(i.line.toLong),
              "pairId" -> i.pairId.fold[ujson.Value](ujson.Null)(ujson.Str(_)),
              "task" -> i.task.fold[ujson.Value](ujson.Null)(t => ujson.Str(t.toString)),
              "reason" -> i.reason,
              "detail" -> i.detail.take(300)
            )
          )
        )
    )
    val overflowAll = ResolutionTask.values.toVector.flatMap(runs(_).overflow)
    files("overflow/overflow-input.jsonl") = lines(
      overflowAll.map(o =>
        ujson.write(
          ujson.Obj("task" -> o.task.toString, "pairId" -> o.pairId, "reason" -> o.reason)
        )
      )
    )
    files("adjudication/adjudications.jsonl") = lines(
      ResolutionTask.values.toVector.flatMap(runs(_).adjudications).map(ujson.write(_))
    )
    val ps = problems.result()
    if (ps.nonEmpty) Left("contract write failed: " + ps.take(3).mkString("; "))
    else {
      def counterJson(c: TaskCounters) = ujson.Obj(
        "input" -> n(c.input),
        "accepted" -> n(c.accepted),
        "rejected" -> n(c.rejected),
        "unresolved" -> n(c.unresolved),
        "conflict" -> n(c.conflict),
        "overflow" -> n(c.overflow),
        "invalid" -> n(c.invalid),
        "clusterMergesRefusedSize" -> n(c.clusterMergesRefusedSize),
        "clusterMergesRefusedCannotLink" -> n(c.clusterMergesRefusedCannotLink),
        "chainConflictsConverted" -> n(c.chainConflictsConverted),
        "crossScriptGuarded" -> n(c.crossScriptGuarded),
        "crossScriptGuardSkippedLlm" -> n(c.crossScriptGuardSkippedLlm),
        "crossScriptInBand" -> n(c.crossScriptInBand),
        "crossScriptInBandSkippedLlm" -> n(c.crossScriptInBandSkippedLlm),
        "crossScriptGuardWithheldAccept" -> n(c.crossScriptGuardWithheldAccept),
        "clustersWithRejectedPair" -> n(c.clustersWithRejectedPair),
        "linksFlaggedRejectedPair" -> n(c.linksFlaggedRejectedPair),
        "rejectedDecisionsInCluster" -> n(c.rejectedDecisionsInCluster),
        "byPathOutcome" -> ujson.Obj.from(
          c.byPathOutcome.toVector
            .sortBy(_._1)
            .map((k, v) => k -> (ujson.Num(v.toDouble): ujson.Value))
        )
      )
      val llmCounts = in.adjudicator.fold(Map.empty[String, Long])(_.counts)
      val manifest = ujson.Obj(
        "manifestSchemaVersion" -> ManifestSchema,
        "tool" -> CodeVersion,
        "runId" -> ctx.runId,
        "decidedAt" -> ctx.decidedAt,
        "command" -> "sbt \"entityResolution/runMain org.scholarchain.entityresolution.run.ResolveCli\"",
        "input" -> ujson.Obj(
          "path" -> ctx.inputPath,
          "sha256" -> in.inputDigest,
          // round 16 F3: sourceVersion on every derived decision and link is NOT a dataset version. It
          // is the first 23 characters of the input sha256 (`sha256:` and 16 hex digits), kept as a
          // truncated input label. This manifest does not record the Phase 4 intake version or the
          // review-queue schema as a versions entry: that is a known gap, not fixed here.
          "sourceVersionDefinition" -> "first 23 characters of input.sha256 (a truncated hash, not a dataset version)",
          "lines" -> n((intake.pairs.size + intake.invalid.size).toLong),
          "linesDefinition" -> "valid pairs + invalid records after intake (an invalid record is one input line, or one duplicate or conflicting pair). It is not a count of file lines: blank lines are skipped; for Phase 4 input it spans selected-works, match-candidates and, with --phase4-include-coauthor-pairs, pair-candidates, whose line numbers are separate (invalid-input.jsonl names the file of every record)"
        ),
        "intake" -> ujson.Obj(
          "validPairs" -> n(intake.pairs.size.toLong),
          "invalidRecords" -> n(intake.invalid.size.toLong),
          // round 14 F2: run-level records (DUPLICATE_PAIR, DECISION_BUILD_FAILED) are counted here,
          // not in invalidRecords; invalidRecordsIncludingRunFailures is the sum of both
          "invalidRecordsIncludingRunFailures" -> n(
            (intake.invalid.size + runs.values.map(_.buildFailures.size).sum).toLong
          ),
          "runFailuresByReason" -> ujson.Obj.from(
            runs.values.toVector
              .flatMap(_.buildFailures)
              .groupBy(_.reason)
              .toVector
              .sortBy(_._1)
              .map((k, v) => k -> (ujson.Num(v.size.toDouble): ujson.Value))
          ),
          "invalidByReason" -> ujson.Obj.from(
            intake.invalid
              .groupBy(_.reason)
              .toVector
              .sortBy(_._1)
              .map((k, v) => k -> (ujson.Num(v.size.toDouble): ujson.Value))
          ),
          "conflictingEndpointLines" -> n(
            intake.invalid.count(_.reason == "CONFLICTING_ENDPOINT").toLong
          ),
          "invalidRecordsDefinition" -> "intake-level invalid records only (malformed or conflicting input lines, and intake DUPLICATE_PAIR from the coauthor-pair dedupe); run-level DUPLICATE_PAIR and DECISION_BUILD_FAILED records are in runFailuresByReason and in invalidRecordsIncludingRunFailures, and are counted in the per-task invalid counter",
          "counterDefinition" -> "per task: input = valid pairs of that task + invalid records attributed to that task (an invalid record names its task when its line does); records with no task are counted under UNATTRIBUTED"
        ),
        "idRulesVersion" -> IdRules.Version,
        "featureVersion" -> FeatureDefs.Version,
        "normVersion" -> Normalizer.Version,
        "cjkKeyPolicyVersion" -> CjkNameKeys.Version,
        "configDigest" -> configDigest,
        "policies" -> ujson.Obj.from(ResolutionTask.values.toVector.map { t =>
          t.toString -> (ujson.Obj(
            "version" -> pols(t).policy.version,
            "hash" -> pols(t).hash,
            "resource" -> pols(t).resource,
            "status" -> pols(t).policy.calibrationStatus,
            "calibration" -> ujson.Obj.from(
              Seq[(String, ujson.Value)]("status" -> pols(t).policy.calibrationStatus) ++
                pols(t).policy.calibrationPartition
                  .map(v => "partition" -> (ujson.Str(v): ujson.Value)) ++
                pols(t).policy.calibrationLabelsSha256
                  .map(v => "labelsSha256" -> (ujson.Str(v): ujson.Value)) ++
                pols(t).policy.calibrationSplitManifestSha256
                  .map(v => "splitManifestSha256" -> (ujson.Str(v): ujson.Value))
            ),
            "llm" -> ujson.Obj(
              "enabled" -> pols(t).policy.llm.enabled,
              "maxCalls" -> pols(t).policy.llm.maxCalls,
              "maxFieldChars" -> pols(t).policy.llm.maxFieldChars,
              "maxPromptChars" -> pols(t).policy.llm.maxPromptChars,
              "timeoutMillis" -> pols(t).policy.llm.timeoutMillis
            ),
            "thresholds" -> ujson.Obj(
              "accept" -> pols(t).policy.thresholds.accept,
              "reject" -> pols(t).policy.thresholds.reject
            )
          ): ujson.Value)
        }),
        "policyStatus" -> ujson.Obj.from(
          ResolutionTask.values.toVector.map(t =>
            t.toString -> (ujson.Str(pols(t).policy.calibrationStatus): ujson.Value)
          )
        ),
        "llm" -> ujson.Obj(
          "provider" -> in.adjudicator.fold("none")(_.describe),
          "descriptor" -> adjDesc,
          "enabled" -> in.adjudicator.isDefined,
          // round 14 F1: verdicts whose decision could not be built (the pair stays UNRESOLVED)
          "decisionBuildFailedByTask" -> ujson.Obj.from(
            ResolutionTask.values.toVector.map(t =>
              t.toString -> (ujson.Num(
                runs(t).adjudications
                  .count(a => a("result").str == "DECISION_BUILD_FAILED")
                  .toDouble
              ): ujson.Value)
            )
          ),
          "policyEnabled" -> ujson.Obj.from(ResolutionTask.values.toVector.map { t =>
            t.toString -> (ujson.Bool(pols(t).policy.llm.enabled): ujson.Value)
          }),
          "policyOverride" -> in.llmPolicyOverride,
          "realModelMetrics" -> AdjudicationConfig.RealModelMetrics,
          "notice" -> Doubles.Notice,
          "counts" -> ujson.Obj.from(
            llmCounts.toVector.sortBy(_._1).map((k, v) => k -> (ujson.Num(v.toDouble): ujson.Value))
          )
        ),
        "labelsRead" -> false,
        "counters" -> ujson.Obj.from(
          ResolutionTask.values.toVector.map(t =>
            t.toString -> (counterJson(counters(t)): ujson.Value)
          ) :+
            ("UNATTRIBUTED" -> (ujson.Obj("invalid" -> n(unattributed)): ujson.Value))
        ),
        "invariants" -> ujson.Obj.from(ResolutionTask.values.toVector.map { t =>
          val c = counters(t)
          t.toString -> (ujson.Obj(
            "input" -> n(c.input),
            "sumOfDispositions" -> n(
              c.accepted + c.rejected + c.unresolved + c.conflict + c.overflow + c.invalid
            ),
            "holds" -> (c.accepted + c.rejected + c.unresolved + c.conflict + c.overflow + c.invalid == c.input)
          ): ujson.Value)
        }),
        "canonicalIdUniqueness" -> ujson.Obj.from(ResolutionTask.values.toVector.map { t =>
          val v = collisionViolations.getOrElse(t, 0L)
          t.toString -> (ujson.Obj(
            "invariant" -> "one canonical ID maps to one cluster",
            "violations" -> n(v),
            "externalBasisWithheldClusters" -> n(collisionWithheld.getOrElse(t, 0L)),
            "holds" -> (v == 0L)
          ): ujson.Value)
        }),
        "outputs" -> ujson.Arr.from(files.toVector.sortBy(_._1).map { (p, c) =>
          ujson.Obj(
            "path" -> p,
            "sha256" -> sha(c),
            "lines" -> n(c.linesIterator.count(_.nonEmpty).toLong)
          )
        }),
        // P11-R1-12 (er-resolve/10, human decision "Flag it"): the flag and its counters
        "linkUncertainty" -> ujson.Obj(
          "reason" -> LinkUncertaintyReason.CLUSTER_CONTAINS_REJECTED_PAIR.toString,
          "linkSchema" -> SchemaVersions.CanonicalLink.current,
          "definition" -> ("a cluster is formed transitively through ACCEPTED decisions and is not split by a REJECTED decision between two of its members; " +
            "every LINKED link of such a cluster carries one uncertainty entry with reason CLUSTER_CONTAINS_REJECTED_PAIR listing the IDs of those REJECTED decisions " +
            "(distinct, ascending), and those IDs are not in the link's decisionIds. Hard-rule rejections (RI-D1, RI-D2, RI-D4) are cannot-links and never share a cluster; " +
            "the flag comes from score rejections, model-verdict (LLM stage) rejections and WORK WK-D2 rejections. Clustering and decision outcomes are unchanged; " +
            "the pair is still a CLUSTER_NEGATIVE_EDGE review item"),
          "counters" -> "per task in counters: clustersWithRejectedPair, linksFlaggedRejectedPair (= members of those clusters), rejectedDecisionsInCluster"
        ),
        "canonicalIdPolicy" -> ujson.Str(
          "canonical IDs rest on a single external identifier when the cluster has one (stable under added members) " +
            "and otherwise on the smallest member ID (run-scoped: changes when a lower-sorting member joins). " +
            "Persist member IDs, not canonical IDs, across runs; link provenance counter canonicalBasisExternalId says which. " +
            "When clusters kept apart by a cannot-link or size refusal share one external identifier, the external basis is withheld " +
            "for each of them (canonicalBasisWithheldCollision=1) and the cluster-unique smallest-member-ID basis is used, so one canonical ID maps to one cluster."
        ),
        "knownLimits" -> ujson.Arr.from(
          (CjkNameKeys.Limits ++ Vector(
            "thresholds are UNCALIBRATED initial defaults; no precision, recall, F1 or other accuracy is established or claimed",
            "different DOIs of one work (for example proceedings and journal versions) are reported as CONFLICT",
            "names are parsed Western-style except CJK; spaceless CJK names are compared as whole strings",
            s"cross-script guard ($CodeVersion): applies to RESEARCHER_IDENTITY pairs in ALL scripts. A pair is guarded when the sets of letter scripts of its two cleaned names differ (Latin, Greek, Cyrillic, Han, Kana, Hangul, Arabic, Hebrew, Thai, Devanagari and every other script; Common and Inherited letters are not scripts), when both names are alphabetic and one holds several scripts, or when a name has no classifiable script (digits, symbols, emoji, only Common letters); a mixed-script name such as Han+Latin differs from a Han-only or a Latin-only name. Two names in one and the same script set (Han vs Han, Han+Latin vs Han+Latin) are not guarded and are scored as before. A guarded pair is never ACCEPTED or REJECTED by a name, a score, or a rule that rests on the shared work or the author position (RI-D3 and RI-D5 are withheld): it stays UNRESOLVED (rule RI-GUARD-CROSS-SCRIPT, reason CROSS_SCRIPT_NAME_NO_INDEPENDENT_EVIDENCE, withheld outcome in the shadow outcome) and a score inside the unresolved band stays UNRESOLVED on the PROBABILISTIC path. Only an exact researcher identifier decides it: an agreement of a checksum-valid ORCID, an OpenAlex author id or a Semantic Scholar author id, with no authoritative identifier conflict (a conflict, for example two different valid ORCIDs, is CONFLICT and takes precedence). A shared work DOI, an equal author position and a model verdict are not researcher identity evidence. The structural rules RI-D1 (distinct positions of one source record) and RI-D4 (different DBLP homonym suffixes) do not rest on names and still reject. No guarded pair, held or inside the unresolved band, is ever sent to the LLM stage, whatever the adjudicator (counters crossScriptGuarded, crossScriptInBand, crossScriptGuardWithheldAccept and the skip counters). The guard does not apply to the WORK task: work titles and author lists are not script-guarded, and a work pair is decided by work identifiers, WK-D1, WK-D2 and the score. The guard is a safety rule, not a measured one: no accuracy of the guard, of any rule or of any threshold is established",
            "the cannot-link between two positions is keyed on the source record only: the same work, different positions, in different source records can join through a cross-work bridge (review round 2 N3); review the clusters before use",
            "metrics of the evaluation tool are pairwise decision metrics, not cluster metrics"
          )).map(ujson.Str(_))
        )
      )
      files("manifest.json") = ujson.write(manifest, indent = 2) + "\n"
      Right(
        ResolveOutput(
          ctx.runId,
          decisions,
          links,
          counters,
          unattributed,
          invalidAll,
          overflowAll,
          items,
          files.toMap,
          files("manifest.json")
        )
      )
    }
  }
}
