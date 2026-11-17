package org.scholarchain.spark.jobs

import scala.collection.immutable.TreeSet

import org.apache.spark.rdd.RDD
import org.apache.spark.storage.StorageLevel
import org.scholarchain.core.*
import org.scholarchain.spark.*

/** Running authorship aggregate of one (researcher, window). */
final case class AuthorshipAggregate(
    publications: Long,
    coauthorOccurrences: Long,
    maxCoauthors: Long,
    maxWorks: TreeSet[String],
    maxWorkCount: Long
) {
  def add(workId: String, coauthors: Long, k: Int): AuthorshipAggregate =
    merge(AuthorshipAggregate(1L, coauthors, coauthors, TreeSet(workId), 1L), k)

  def merge(o: AuthorshipAggregate, k: Int): AuthorshipAggregate = {
    val (m, works, count) =
      if (o.publications == 0) (maxCoauthors, maxWorks, maxWorkCount)
      else if (publications == 0) (o.maxCoauthors, o.maxWorks, o.maxWorkCount)
      else if (maxCoauthors > o.maxCoauthors) (maxCoauthors, maxWorks, maxWorkCount)
      else if (o.maxCoauthors > maxCoauthors) (o.maxCoauthors, o.maxWorks, o.maxWorkCount)
      else (maxCoauthors, maxWorks ++ o.maxWorks, maxWorkCount + o.maxWorkCount)
    AuthorshipAggregate(
      publications + o.publications,
      coauthorOccurrences + o.coauthorOccurrences,
      m,
      EdgeAggregate.bound(works, k),
      count
    )
  }
}

object AuthorshipAggregate {
  val Zero: AuthorshipAggregate = AuthorshipAggregate(0L, 0L, 0L, TreeSet.empty[String], 0L)
}

/** What job 3 needs of one researcher node's `ResearcherResolution` (P11-REPAIR-12): its status,
  * whether it is a flagged merge (`isFlaggedMerge`), and whether its merge uncertainty was assessed
  * in the sense of the `ResearcherUncertainty` presence rule: a non-`LINKED` node is never a merge
  * and does not affect presence (true); a `LINKED` node is assessed when
  * `mergeUncertaintyAssessed`.
  */
final case class NodeUncertainty(
    status: ResearcherResolutionStatus,
    flaggedMerge: Boolean,
    assessed: Boolean
)

object NodeUncertainty {
  def of(r: ResearcherResolution): NodeUncertainty =
    NodeUncertainty(
      r.status,
      r.isFlaggedMerge,
      r.status != ResearcherResolutionStatus.LINKED || r.mergeUncertaintyAssessed
    )
}

/** Running edge aggregate of one (researcher, window): degree and weight, split by the status of
  * the other endpoint. Since P11-REPAIR-12 a `LINKED` other endpoint that is a flagged merge counts
  * in `flagged` (not as certain), and `assessed` is true while every `LINKED` other endpoint was
  * assessed (`NodeUncertainty.assessed`). The four kinds are disjoint.
  */
final case class DegreeAggregate(
    degree: Long,
    weight: Long,
    unlinked: (Long, Long),
    unresolved: (Long, Long),
    conflict: (Long, Long),
    flagged: (Long, Long) = (0L, 0L),
    assessed: Boolean = true
) {
  def merge(o: DegreeAggregate): DegreeAggregate =
    DegreeAggregate(
      degree + o.degree,
      weight + o.weight,
      (unlinked._1 + o.unlinked._1, unlinked._2 + o.unlinked._2),
      (unresolved._1 + o.unresolved._1, unresolved._2 + o.unresolved._2),
      (conflict._1 + o.conflict._1, conflict._2 + o.conflict._2),
      (flagged._1 + o.flagged._1, flagged._2 + o.flagged._2),
      assessed && o.assessed
    )
}

object DegreeAggregate {
  val Zero: DegreeAggregate = DegreeAggregate(0L, 0L, (0L, 0L), (0L, 0L), (0L, 0L))

  def one(other: NodeUncertainty, weight: Long): DegreeAggregate = {
    val hit = (1L, weight)
    val none = (0L, 0L)
    other.status match {
      case ResearcherResolutionStatus.UNLINKED =>
        DegreeAggregate(1L, weight, hit, none, none, none, other.assessed)
      case ResearcherResolutionStatus.UNRESOLVED =>
        DegreeAggregate(1L, weight, none, hit, none, none, other.assessed)
      case ResearcherResolutionStatus.CONFLICT =>
        DegreeAggregate(1L, weight, none, none, hit, none, other.assessed)
      case ResearcherResolutionStatus.LINKED =>
        DegreeAggregate(
          1L,
          weight,
          none,
          none,
          none,
          if (other.flaggedMerge) hit else none,
          other.assessed
        )
    }
  }
}

/** Outputs of job 3. */
final case class CollaborationOutputs(
    stats: RDD[CollaborationStatsRecord],
    uncertainty: RDD[ResearcherUncertainty],
    dropped: RDD[DropRecord]
)

/** Job 3: breadth and team-size statistics per researcher and window, and the per-researcher,
  * per-window uncertainty table.
  *
  * Rows exist for every (researcher, window) with `P_r >= 1`. `C_r` and `W_r` come from the job 2
  * edges of the window, `P_r`, `T_r`, `A_r` and `M_r` from the AUTHORED rows of job 1. A work whose
  * team is above `maxTeamSize` counts in `P_r`, `T_r`, `A_r` and `M_r` but has no edges, so it adds
  * nothing to `C_r` or `W_r` (counted by job 2 as `TEAM_ABOVE_MAX_TEAM_SIZE`).
  *
  * `ResearcherMetrics` also needs `componentId` and `componentSize`, which job 4 (P6-WO-03)
  * computes; `toMetrics` assembles the final record from these statistics and a
  * `ComponentMembership` of the same researcher and window.
  *
  * `researcher-uncertainty-v2` (P11-REPAIR-12, contract P11-REPAIR-10 D): a `LINKED` coauthor that
  * is a flagged merge (`ResearcherResolution.isFlaggedMerge`) counts in
  * `flaggedLinkedCoauthorCount` and `flaggedLinkedEdgeWeight`, not as certain;
  * `researcherFlaggedMerge` is the researcher's own flag. The three fields are present together
  * exactly when the researcher's own node (if `LINKED`) and every `LINKED` coauthor in the window
  * were assessed, else all absent; the shares are `uncertainCoauthorCount / C_r` and
  * `uncertainEdgeWeight / W_r` (absent flagged fields count 0). `CollaborationStatsRecord` keeps
  * the plain status (a flagged merge stays `LINKED`).
  */
object CollaborationStatsJob {

  val Job = "collaboration-stats"

  def run(
      ctx: RunContext,
      tables: CanonicalTables,
      graph: CoauthorGraph,
      ledger: Ledger
  ): CollaborationOutputs = {
    val part = ctx.partitioner
    val k = ctx.settings.maxRepresentativeWorkIds
    val windows = ctx.windows
    val policy = ctx.graphPolicyVersion
    val statusById =
      tables.resolutions
        .map(r => (r.researcherId, NodeUncertainty.of(r)))
        .persist(StorageLevel.MEMORY_AND_DISK)

    // ---- authorship side (shuffle: researcher ID, then (researcher, window)) ----------------
    val authorship = tables.authored
      .map(a => (a.researcherId, a))
      .join(statusById, part)
      .flatMap { case (r, (a, status)) =>
        a.year.toVector.flatMap(y =>
          windows.indices
            .filter(i => windows(i).contains(y))
            .map(i => ((r, i), (status, a.workId, (a.teamSize - 1).toLong)))
        )
      }
      .aggregateByKey((Option.empty[NodeUncertainty], AuthorshipAggregate.Zero), part)(
        (acc, x) => (acc._1.orElse(Some(x._1)), acc._2.add(x._2, x._3, k)),
        (a, b) => (a._1.orElse(b._1), a._2.merge(b._2, k))
      )

    // ---- edge side (shuffle: researcher ID twice for the endpoint statuses, then (r, window)) -
    val windowIndex = windows.zipWithIndex.toMap
    val edgesWithStatus = graph.edges
      .map(e => (e.researcherA, e))
      .join(statusById, part)
      .map { case (_, (e, sa)) => (e.researcherB, (e, sa)) }
      .join(statusById, part)
      .map { case (_, ((e, sa), sb)) => (e, sa, sb) }
    val degrees = edgesWithStatus
      .flatMap { (e, sa, sb) =>
        val i = windowIndex(e.window)
        Seq(
          ((e.researcherA, i), DegreeAggregate.one(sb, e.jointPublicationCount)),
          ((e.researcherB, i), DegreeAggregate.one(sa, e.jointPublicationCount))
        )
      }
      .reduceByKey(part, _.merge(_))
      .persist(StorageLevel.MEMORY_AND_DISK)

    // ---- join (shuffle: (researcher, window); both sides already partitioned by it) ---------
    val joined = authorship
      .leftOuterJoin(degrees, part)
      .map { case ((r, i), ((status, agg), deg)) =>
        val d = deg.getOrElse(DegreeAggregate.Zero)
        val w = windows(i)
        val own = status.get
        val st = own.status
        val stats = CollaborationStatsRecord(
          r,
          w,
          policy,
          st,
          agg.publications,
          d.degree,
          agg.coauthorOccurrences,
          agg.coauthorOccurrences.toDouble / agg.publications.toDouble,
          agg.maxCoauthors,
          agg.maxWorks.toVector,
          agg.maxWorkCount,
          d.weight,
          SparkVersions.MetricVersion,
          ctx.derivedProvenance(
            SchemaVersions.CollaborationStatsRecord,
            s"$r@${w.label}",
            "authored,coauthor-edges",
            SparkVersions.CollaborationStatsRule
          )
        )
        // contract P11-REPAIR-10 D: the three v2 fields are present exactly when the researcher's
        // own node (if LINKED) and every LINKED coauthor in the window were assessed; flagged
        // LINKED coauthors then count as uncertain. The shares are the record's own numerators
        // (uncertainCoauthorCount / uncertainEdgeWeight: unlinked + unresolved + conflict +
        // flagged, absent flagged = 0, the v1 formula) over C_r and W_r.
        val assessed = own.assessed && d.assessed
        val base = ResearcherUncertainty(
          r,
          w,
          policy,
          st,
          d.degree,
          d.weight,
          d.unlinked._1,
          d.unresolved._1,
          d.conflict._1,
          d.unlinked._2,
          d.unresolved._2,
          d.conflict._2,
          None,
          None,
          SparkVersions.UncertaintyVersion,
          ctx.derivedProvenance(
            SchemaVersions.ResearcherUncertainty,
            s"$r@${w.label}",
            "authored,coauthor-edges",
            SparkVersions.CollaborationStatsRule
          ),
          if (assessed) Some(own.flaggedMerge) else None,
          if (assessed) Some(d.flagged._1) else None,
          if (assessed) Some(d.flagged._2) else None
        )
        val uncertainty = base.copy(
          uncertainCoauthorShare =
            if (d.degree > 0) Some(base.uncertainCoauthorCount.toDouble / d.degree.toDouble)
            else None,
          uncertainWeightShare =
            if (d.weight > 0) Some(base.uncertainEdgeWeight.toDouble / d.weight.toDouble)
            else None
        )
        val problems = ResearcherUncertainty.validator.validate(uncertainty)
        if (problems.isEmpty) Right((stats, uncertainty))
        else
          Left(
            ctx.drops.integrity(
              Job,
              "UNCERTAINTY_INVALID",
              "researcher-uncertainty",
              s"$r@${w.label}",
              Drops.describe(problems),
              "authored,coauthor-edges"
            )
          )
      }
      .persist(StorageLevel.MEMORY_AND_DISK)
    val stats = joined.flatMap(_.toOption.map(_._1)).persist(StorageLevel.MEMORY_AND_DISK)
    val uncertainty = joined.flatMap(_.toOption.map(_._2))
    val dropped = joined.flatMap(_.left.toOption)

    // ---- counters and invariants ------------------------------------------------------------
    ledger.input(Job, ledger.count(Job, tables.authored, "AUTHORED rows read"))
    val nStats = ledger.count(Job, stats, "statistics rows")
    ledger.output(Job, nStats)
    ledger.drops(Job, dropped, "job 3 dropped rows by reason")
    val perWindow = ledger.countByKey(Job, stats.map(_.window.label), "statistics rows per window")
    windows.foreach(w =>
      ledger.counter(Job, s"researchers/${w.label}", perWindow.getOrElse(w.label, 0L))
    )
    ledger.counter(
      Job,
      "authoredWithoutYear",
      ledger.count(
        Job,
        tables.authored.filter(_.year.isEmpty),
        "AUTHORED rows without year (in no window)"
      )
    )
    ledger.counter(
      Job,
      "authoredOutsideEveryWindow",
      ledger.count(
        Job,
        tables.authored.filter(a => a.year.exists(y => !windows.exists(_.contains(y)))),
        "AUTHORED rows with a year outside every window"
      )
    )

    ledger.invariant(
      Job,
      "every edge endpoint has a publication in the window",
      degrees.subtractByKey(authorship, part).map { case ((r, i), _) => s"$r@${windows(i).label}" }
    )
    ledger.invariant(
      Job,
      "metric relations (C<=T, M<=T, A<=M, W>=C, P>=1, all non-negative)",
      stats.filter(s => !relationsHold(s)).map(s => s"${s.researcherId}@${s.window.label}")
    )
    // Degree sums: sum of C_r is twice the edge count and sum of W_r twice the total weight, per
    // window (the edges are stored once, undirected; each endpoint counts them once).
    val edgeSums = graph.edges
      .map(e => (e.window.label, (1L, e.jointPublicationCount)))
      .reduceByKey(part, (a, b) => (a._1 + b._1, a._2 + b._2))
    val degreeSums = stats
      .map(s => (s.window.label, (s.distinctCoauthorCount, s.weightedDegree)))
      .reduceByKey(part, (a, b) => (a._1 + b._1, a._2 + b._2))
    ledger.invariant(
      Job,
      "degree sums: sum C_r = 2|E| and sum W_r = 2 sum(weight) per window",
      edgeSums
        .fullOuterJoin(degreeSums, part)
        .filter { case (_, (e, d)) =>
          val (ne, we) = e.getOrElse((0L, 0L))
          val (cd, wd) = d.getOrElse((0L, 0L))
          cd != 2 * ne || wd != 2 * we
        }
        .map(_._1)
    )
    // per window: rows with at least one uncertain coauthor (unlinked, unresolved, conflict or,
    // since P11-REPAIR-12, a flagged merge), rows with at least one flagged-merge coauthor, and
    // rows whose flagged-merge fields are absent (not assessed: a canonical-link-v1 LINKED node)
    val rowKinds =
      Vector("uncertainCoauthorRows", "flaggedCoauthorRows", "mergeUncertaintyNotAssessedRows")
    windows.foreach(w => rowKinds.foreach(k => ledger.counter(Job, s"$k/${w.label}", 0L)))
    ledger
      .countByKey(
        Job,
        uncertainty.flatMap { u =>
          val label = u.window.label
          (if (u.uncertainCoauthorCount > 0) Vector(s"uncertainCoauthorRows/$label")
           else Vector.empty) ++
            (if (u.flaggedLinkedCoauthorCount.exists(_ > 0)) Vector(s"flaggedCoauthorRows/$label")
             else Vector.empty) ++
            (if (!u.mergeUncertaintyAssessed) Vector(s"mergeUncertaintyNotAssessedRows/$label")
             else Vector.empty)
        },
        "uncertainty rows per window: with an uncertain coauthor, with a flagged-merge coauthor, not assessed"
      )
      .foreach((k, n) => ledger.counter(Job, k, n))

    CollaborationOutputs(stats, uncertainty, dropped)
  }

  /** The relations `ResearcherMetrics` requires, checked on the statistics. */
  def relationsHold(s: CollaborationStatsRecord): Boolean =
    s.publicationCount >= 1 && s.distinctCoauthorCount >= 0 && s.weightedDegree >= s.distinctCoauthorCount &&
      s.distinctCoauthorCount <= s.totalCoauthorOccurrences &&
      s.maximumCoauthorsOnOnePaper <= s.totalCoauthorOccurrences &&
      s.averageCoauthorsPerPaper <= s.maximumCoauthorsOnOnePaper + 1e-9 &&
      s.maximumTeamWorkIds.nonEmpty && s.maximumTeamWorkIds == s.maximumTeamWorkIds.distinct.sorted

  /** Assembles `ResearcherMetrics` from the statistics and the component membership of the same
    * researcher and window (job 4, P6-WO-03). A statistics row with no membership, or a record that
    * fails its validator, becomes an `INTEGRITY` row; nothing gets a placeholder component.
    */
  def toMetrics(
      ctx: RunContext,
      stats: RDD[CollaborationStatsRecord],
      components: RDD[ComponentMembership],
      extras: Option[RDD[((String, String), MetricExtras)]] = None
  ): (RDD[ResearcherMetrics], RDD[DropRecord]) = {
    val part = ctx.partitioner
    val keyed = stats
      .map(s => ((s.researcherId, s.window.label), s))
      .leftOuterJoin(components.map(c => ((c.researcherId, c.window.label), c)), part)
    val withExtras = extras match {
      case Some(x) =>
        keyed.leftOuterJoin(x, part).mapValues { case ((s, c), e) =>
          (s, c, e.getOrElse(MetricExtras.Empty))
        }
      case None => keyed.mapValues { case (s, c) => (s, c, MetricExtras.Empty) }
    }
    val out = withExtras
      .map { case ((r, label), (s, c, extra)) =>
        c match {
          case None =>
            Left(
              ctx.drops.integrity(
                Job,
                "METRICS_WITHOUT_COMPONENT",
                "researcher-metrics",
                s"$r@$label",
                "no component membership",
                "components"
              )
            )
          case Some(c) =>
            val m = ResearcherMetrics(
              r,
              s.publicationCount,
              s.distinctCoauthorCount,
              s.totalCoauthorOccurrences,
              s.averageCoauthorsPerPaper,
              s.maximumCoauthorsOnOnePaper,
              s.maximumTeamWorkIds,
              s.weightedDegree.toDouble,
              c.componentId,
              c.componentSize,
              extra.communityId,
              extra.participationCoefficient,
              extra.participationCoefficient.map(_ => SparkVersions.BridgeScore),
              extra.coreness,
              s.window.startYear,
              s.window.endYear,
              SparkVersions.MetricVersion,
              ctx.derivedProvenance(
                SchemaVersions.ResearcherMetrics,
                s"$r@$label",
                "authored,coauthor-edges,components",
                SparkVersions.CollaborationStatsRule,
                Map("maximumTeamWorkCount" -> s.maximumTeamWorkCount)
              )
            )
            Validator.metricsValidator.validate(m) match {
              case vs if vs.nonEmpty =>
                Left(
                  ctx.drops.integrity(
                    Job,
                    "METRICS_INVALID",
                    "researcher-metrics",
                    s"$r@$label",
                    Drops.describe(vs),
                    "components"
                  )
                )
              case _ => Right(m)
            }
        }
      }
    (out.flatMap(_.toOption), out.flatMap(_.left.toOption))
  }
}

/** The job 6 to 8 values a `ResearcherMetrics` row carries: its community, the participation
  * coefficient stored as `bridgeScore` (`bridgeAlgorithm` = `participation-coefficient/1`, absent
  * when the researcher has no coauthor), and its coreness.
  */
final case class MetricExtras(
    communityId: Option[String],
    participationCoefficient: Option[Double],
    coreness: Option[Int]
)

object MetricExtras {
  val Empty: MetricExtras = MetricExtras(Option.empty, Option.empty, Option.empty)
}
