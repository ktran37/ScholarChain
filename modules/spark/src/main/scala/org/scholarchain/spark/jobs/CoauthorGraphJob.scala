package org.scholarchain.spark.jobs

import scala.collection.immutable.TreeSet

import org.apache.spark.rdd.RDD
import org.apache.spark.storage.StorageLevel
import org.scholarchain.core.*
import org.scholarchain.spark.*

/** One remapped, canonically ordered coauthor pair on one work (Spark-internal row of job 2). */
final case class RemappedPair(
    researcherA: String,
    researcherB: String,
    workId: String,
    year: Option[Int]
)

/** Running aggregate of one (pair, window) key: the number of distinct works, the first and last
  * year, and the `k` smallest work IDs (bounded memory per key).
  */
final case class EdgeAggregate(
    count: Long,
    firstYear: Int,
    lastYear: Int,
    smallest: TreeSet[String]
) {
  def add(workId: String, year: Int, k: Int): EdgeAggregate =
    EdgeAggregate(
      count + 1,
      math.min(firstYear, year),
      math.max(lastYear, year),
      EdgeAggregate.bound(smallest + workId, k)
    )
  def merge(o: EdgeAggregate, k: Int): EdgeAggregate =
    EdgeAggregate(
      count + o.count,
      math.min(firstYear, o.firstYear),
      math.max(lastYear, o.lastYear),
      EdgeAggregate.bound(smallest ++ o.smallest, k)
    )
}

object EdgeAggregate {
  val Zero: EdgeAggregate = EdgeAggregate(0L, Int.MaxValue, Int.MinValue, TreeSet.empty[String])
  def bound(s: TreeSet[String], k: Int): TreeSet[String] = if (s.size <= k) s else s.take(k)
}

/** Result of the per-work step of job 2. */
final case class WorkPairOutcome(
    pairs: Vector[RemappedPair],
    dropped: Vector[DropRecord],
    invariantKeys: Vector[String]
)

/** Outputs of job 2. */
final case class CoauthorGraph(
    edges: RDD[CoauthorEdge],
    support: RDD[EdgeSupportRecord],
    remappedPairs: RDD[RemappedPair],
    dropped: RDD[DropRecord]
)

/** Job 2: temporal weighted coauthorship graph.
  *
  *   1. Group pair candidates, positions, AUTHORED rows and the work resolution by work ID (one
  *      shuffle). Per work: check each candidate against its record, remap both endpoints through
  *      the AUTHORED rows of job 1 (that is, through ACCEPTED canonical links only), drop and count
  *      resolution self-pairs (two positions that would be ONE node under the resolver's mapping,
  *      including a mapping rejected by F1 or `NODE_ID_COLLISION`), and order the pair with
  *      `PairOrder.canonical`.
  *   2. Expand each dated pair to every configured window that contains its year (windows are
  *      inclusive at both ends and may overlap). A pair on a work without a year is counted and
  *      left out of every window.
  *   3. Aggregate per (pair, window) (one shuffle): distinct works, first and last year, and the
  *      `maxRepresentativeWorkIds` smallest work IDs. Build each edge with `CoauthorEdge.build`.
  */
object CoauthorGraphJob {

  val Job = "coauthor-graph"

  def run(
      ctx: RunContext,
      in: AnalyticsInputs,
      tables: CanonicalTables,
      ledger: Ledger
  ): CoauthorGraph = {
    val part = ctx.partitioner
    val rule = SparkVersions.CoauthorGraphRule
    val maxTeam = ctx.settings.maxTeamSize
    val k = ctx.settings.maxRepresentativeWorkIds
    val windows = ctx.windows
    val policy = ctx.graphPolicyVersion
    val pcPath = in.paths(HadoopRunInput.PairCandidates)
    val drops = ctx.drops
    val edgeInput = s"$pcPath,${in.paths("identity-links")}"

    // ---- per work (shuffle: work ID; four inputs co-partitioned) -----------------------------
    val perWork = in.pairCandidates
      .map(p => (p.workId, p))
      .cogroup(
        tables.mentions.map(m => (m.workId, m)),
        tables.authored.map(a => (a.workId, (a.authorOrdinal, a.researcherId))),
        tables.workResolution.map(r => (r.workId, r)),
        part
      )
      .flatMap { (workId, sides) =>
        val candidates = sides._1.toVector
        if (candidates.isEmpty) {
          // A work with no candidates: checked only for completeness.
          val r = sides._4.headOption
          val incomplete = r.exists(r => r.included && r.teamSize >= 2 && r.teamSize <= maxTeam)
          if (incomplete) Some(WorkPairOutcome(Vector.empty, Vector.empty, Vector(workId)))
          else None
        } else
          Some(
            perWorkPairs(
              workId,
              candidates,
              sides._2.toVector,
              sides._3.toMap,
              sides._4.headOption,
              maxTeam,
              pcPath,
              drops
            )
          )
      }
      .persist(StorageLevel.MEMORY_AND_DISK)

    val remapped = perWork.flatMap(_.pairs).persist(StorageLevel.MEMORY_AND_DISK)
    val pairDropped = perWork.flatMap(_.dropped)
    val incompleteWorks = perWork.flatMap(_.invariantKeys)

    // ---- works without a year: counted once per work, left out of every window --------------
    val noYearWorks = remapped
      .filter(_.year.isEmpty)
      .map(p => (p.workId, 1L))
      .reduceByKey(part, _ + _)
      .map((w, n) =>
        ctx.drops.policy(
          Job,
          "WORK_WITHOUT_YEAR_EXCLUDED_FROM_WINDOWS",
          "work",
          w,
          s"$n remapped pairs not in any window",
          pcPath
        )
      )

    // ---- window expansion and aggregation (shuffle: (researcherA, researcherB, window)) -----
    val windowed = remapped.flatMap { p =>
      p.year.toVector.flatMap(y =>
        windows.indices
          .filter(i => windows(i).contains(y))
          .map(i => ((p.researcherA, p.researcherB, i), (p.workId, y)))
      )
    }
    val aggregates = windowed
      .aggregateByKey(EdgeAggregate.Zero, part)(
        (agg, wy) => agg.add(wy._1, wy._2, k),
        (a, b) => a.merge(b, k)
      )
    val built = aggregates
      .map { case ((a, b, i), agg) =>
        val w = windows(i)
        val listed = agg.smallest.toVector
        val provenanceFor = (edgeId: String) =>
          ctx.derivedProvenance(
            SchemaVersions.CoauthorEdge,
            Keys.supportPointer(edgeId),
            edgeInput,
            rule,
            Map(
              "jointPublicationCount" -> agg.count,
              "representativeWorkIdsListed" -> listed.size.toLong,
              "supportSetSize" -> agg.count
            )
          )
        val edgeId = StableIds.coauthorEdgeId(a, b, w, policy)
        val edge = edgeId.flatMap(id =>
          CoauthorEdge.build(
            a,
            b,
            w,
            policy,
            agg.count,
            agg.firstYear,
            agg.lastYear,
            listed,
            provenanceFor(id)
          )
        )
        edge match {
          case Left(v) =>
            Left(
              ctx.drops.integrity(
                Job,
                "EDGE_BUILD_FAILED",
                "coauthor-edge",
                s"$a|$b|${w.label}",
                Drops.describe(Vector(v)),
                edgeInput
              )
            )
          case Right(e) =>
            Validator.coauthorEdgeValidator.validate(e) match {
              case vs if vs.nonEmpty =>
                Left(
                  ctx.drops.integrity(
                    Job,
                    "EDGE_INVALID",
                    "coauthor-edge",
                    e.edgeId,
                    Drops.describe(vs),
                    edgeInput
                  )
                )
              case _ => Right(e)
            }
        }
      }
      .persist(StorageLevel.MEMORY_AND_DISK)
    val edges = built.flatMap(_.toOption).persist(StorageLevel.MEMORY_AND_DISK)
    val edgeRejects = built.flatMap(_.left.toOption)
    val support = windowed.flatMap { case ((a, b, i), (workId, y)) =>
      StableIds
        .coauthorEdgeId(a, b, windows(i), policy)
        .toOption
        .map(id =>
          EdgeSupportRecord(
            id,
            a,
            b,
            windows(i),
            policy,
            workId,
            y,
            ctx.derivedProvenance(SchemaVersions.EdgeSupportRecord, s"$id|$workId", edgeInput, rule)
          )
        )
    }

    val dropped = in.pairCandidates.sparkContext
      .union(Seq(pairDropped, noYearWorks, edgeRejects))
      .persist(StorageLevel.MEMORY_AND_DISK)

    // ---- counters and invariants (bounded driver actions only) ------------------------------
    ledger.input(Job, ledger.count(Job, in.pairCandidates, "pair candidates read"))
    val nRemapped = ledger.count(Job, remapped, "remapped pairs")
    ledger.counter(Job, "remappedPairs", nRemapped)
    ledger.counter(
      Job,
      "remappedPairsWithoutYear",
      ledger.count(Job, remapped.filter(_.year.isEmpty), "remapped pairs without year")
    )
    ledger.counter(
      Job,
      "pairsOutsideEveryWindow",
      ledger.count(
        Job,
        remapped.filter(p => p.year.exists(y => !windows.exists(_.contains(y)))),
        "remapped pairs with a year outside every window"
      )
    )
    ledger.counter(
      Job,
      "worksWithoutYearExcluded",
      ledger.count(Job, noYearWorks, "works without year left out of windows")
    )
    val byReason = ledger.drops(Job, dropped, "job 2 dropped rows by reason")
    ledger.counter(
      Job,
      "resolutionSelfPairsDropped",
      byReason.getOrElse(s"${DropCategory.POLICY}/RESOLUTION_SELF_PAIR", 0L)
    )
    val perWindow = ledger.countByKey(Job, edges.map(_.window.label), "edges per window")
    windows.foreach(w => ledger.counter(Job, s"edges/${w.label}", perWindow.getOrElse(w.label, 0L)))
    val supportPerWindow =
      ledger.countByKey(Job, support.map(_.window.label), "support rows per window")
    windows.foreach(w =>
      ledger.counter(Job, s"supportRows/${w.label}", supportPerWindow.getOrElse(w.label, 0L))
    )
    val nEdges = ledger.count(Job, edges, "edges (all windows)")
    ledger.output(Job, nEdges)

    ledger.invariant(
      Job,
      "pair expansion complete for every representative work with 2..maxTeamSize authors",
      incompleteWorks
    )
    ledger.invariant(
      Job,
      "no self-loop",
      edges.filter(e => e.researcherA == e.researcherB).map(_.edgeId)
    )
    ledger.invariant(
      Job,
      "canonical pair order",
      edges.filter(e => !PairOrder.isCanonical(e.researcherA, e.researcherB)).map(_.edgeId)
    )
    ledger.invariant(
      Job,
      "positive weight",
      edges.filter(_.jointPublicationCount < 1).map(_.edgeId)
    )
    ledger.invariant(
      Job,
      "one edge per (pair, window)",
      edges.map(e => (e.edgeId, 1)).reduceByKey(part, _ + _).filter(_._2 > 1).map(_._1)
    )
    ledger.invariant(
      Job,
      "jointPublicationCount equals the support set size",
      edges
        .map(e => (e.edgeId, e.jointPublicationCount))
        .fullOuterJoin(support.map(s => (s.edgeId, 1L)).reduceByKey(part, _ + _), part)
        .filter { case (_, (a, b)) => a != b }
        .map(_._1)
    )
    ledger.invariant(
      Job,
      "support rows distinct per (edge, work)",
      support
        .map(s => ((s.edgeId, s.workId), 1))
        .reduceByKey(part, _ + _)
        .filter(_._2 > 1)
        .map(_._1.toString)
    )

    CoauthorGraph(edges, support, remapped, dropped)
  }

  /** The per-work step. All inputs of one work are local to one task. */
  private[jobs] def perWorkPairs(
      workId: String,
      candidates: Vector[CoauthorPairCandidate],
      mentions: Vector[MentionState],
      authoredByOrdinal: Map[Int, String],
      resolution: Option[WorkResolutionRecord],
      maxTeam: Int,
      input: String,
      drops: Drops
  ): WorkPairOutcome = {
    def drop(category: DropCategory, reason: String, p: CoauthorPairCandidate, detail: String) =
      drops.make(
        category,
        Job,
        reason,
        "pair-candidate",
        s"${p.researcherA}|${p.researcherB}|${p.workId}",
        detail,
        input
      )
    resolution match {
      case None =>
        WorkPairOutcome(
          Vector.empty,
          candidates.map(p =>
            drop(
              DropCategory.INTEGRITY,
              "PAIR_WORK_NOT_SELECTED",
              p,
              "work is not a selected work"
            )
          ),
          Vector.empty
        )
      case Some(r) if !r.included =>
        WorkPairOutcome(
          Vector.empty,
          candidates.map(p =>
            drop(
              DropCategory.POLICY,
              "MERGED_WORK_NON_REPRESENTATIVE_RECORD",
              p,
              s"represented by ${r.representativeWorkId}"
            )
          ),
          Vector.empty
        )
      case Some(r) if r.teamSize > maxTeam =>
        WorkPairOutcome(
          Vector.empty,
          candidates.map(p =>
            drop(
              DropCategory.POLICY,
              "TEAM_ABOVE_MAX_TEAM_SIZE",
              p,
              s"teamSize ${r.teamSize} > maxTeamSize $maxTeam"
            )
          ),
          Vector.empty
        )
      case Some(r) =>
        val byOrdinal = mentions.map(m => m.ordinal -> m).toMap
        val seenPositions = scala.collection.mutable.HashSet.empty[(Int, Int)]
        val seenPairs = scala.collection.mutable.HashSet.empty[(String, String)]
        val pairs = Vector.newBuilder[RemappedPair]
        val dropped = Vector.newBuilder[DropRecord]
        candidates.sortBy(p => (p.authorPositionA, p.authorPositionB, p.researcherA)).foreach { p =>
          val positions = (p.authorPositionA, p.authorPositionB)
          val ma = byOrdinal.get(p.authorPositionA - 1)
          val mb = byOrdinal.get(p.authorPositionB - 1)
          if (!seenPositions.add(positions))
            dropped += drop(
              DropCategory.POLICY,
              "DUPLICATE_PAIR_CANDIDATE",
              p,
              s"positions $positions repeated"
            )
          else if (ma.isEmpty || mb.isEmpty)
            dropped += drop(
              DropCategory.INTEGRITY,
              "PAIR_ENDPOINT_NOT_ON_WORK",
              p,
              s"positions $positions"
            )
          else if (ma.get.provisionalId != p.researcherA || mb.get.provisionalId != p.researcherB)
            dropped += drop(
              DropCategory.INTEGRITY,
              "PAIR_ENDPOINT_MISMATCH",
              p,
              "researcher IDs do not equal the provisional IDs of the positions"
            )
          else if (p.teamSize != r.teamSize || p.year != r.year)
            dropped += drop(
              DropCategory.INTEGRITY,
              "PAIR_INCONSISTENT_WITH_WORK",
              p,
              s"teamSize ${p.teamSize}/${r.teamSize} year ${p.year}/${r.year}"
            )
          else {
            // The node each position would have under the resolver's mapping: the rejected
            // canonical ID for an F1 or NODE_ID_COLLISION position, else the node used. Two
            // positions that would be one node are a self-pair created by resolution: dropped
            // and counted, even though both positions keep their singleton nodes (repair R11,
            // human decision "Drop and count it").
            def wouldBe(m: MentionState) = m.rejectedNodeId.orElse(m.rawNodeId)
            val (rawA, rawB) = (wouldBe(ma.get), wouldBe(mb.get))
            val (na, nb) = (
              authoredByOrdinal.get(p.authorPositionA - 1),
              authoredByOrdinal.get(p.authorPositionB - 1)
            )
            if (rawA.isDefined && rawA == rawB)
              dropped += drop(
                DropCategory.POLICY,
                "RESOLUTION_SELF_PAIR",
                p,
                if (ma.get.rejectedNodeId.isDefined || mb.get.rejectedNodeId.isDefined)
                  s"both positions would resolve to ${rawA.get} (mapping rejected: ${Vector(ma.get, mb.get).flatMap(_.linkIssue).distinct.sorted.mkString(",")}); both keep their singleton nodes"
                else s"both positions resolve to ${rawA.get}"
              )
            else if (na.isEmpty || nb.isEmpty) {
              val why = Vector(ma.get, mb.get)
                .flatMap(m => m.rejectReason.map(x => s"ordinal ${m.ordinal}: $x"))
              dropped += drop(
                DropCategory.INTEGRITY,
                "PAIR_ENDPOINT_NOT_AUTHORED",
                p,
                why.mkString("; ")
              )
            } else
              PairOrder.canonical(na.get, nb.get) match {
                case Left(_) =>
                  dropped += drop(
                    DropCategory.POLICY,
                    "RESOLUTION_SELF_PAIR",
                    p,
                    s"both positions resolve to ${na.get}"
                  )
                case Right((a, b)) =>
                  if (seenPairs.add((a, b))) pairs += RemappedPair(a, b, workId, r.year)
                  else dropped += drop(DropCategory.POLICY, "SAME_PAIR_TWICE_ON_WORK", p, s"$a|$b")
              }
          }
        }
        val n = r.teamSize
        val complete = seenPositions.size.toLong == n.toLong * (n - 1) / 2
        WorkPairOutcome(
          pairs.result(),
          dropped.result(),
          if (complete) Vector.empty else Vector(workId)
        )
    }
  }
}
