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

/** Running edge aggregate of one (researcher, window): degree and weight, split by the status of
  * the other endpoint.
  */
final case class DegreeAggregate(
    degree: Long,
    weight: Long,
    unlinked: (Long, Long),
    unresolved: (Long, Long),
    conflict: (Long, Long)
) {
  def merge(o: DegreeAggregate): DegreeAggregate =
    DegreeAggregate(
      degree + o.degree,
      weight + o.weight,
      (unlinked._1 + o.unlinked._1, unlinked._2 + o.unlinked._2),
      (unresolved._1 + o.unresolved._1, unresolved._2 + o.unresolved._2),
      (conflict._1 + o.conflict._1, conflict._2 + o.conflict._2)
    )
}

object DegreeAggregate {
  val Zero: DegreeAggregate = DegreeAggregate(0L, 0L, (0L, 0L), (0L, 0L), (0L, 0L))

  def one(otherStatus: ResearcherResolutionStatus, weight: Long): DegreeAggregate = {
    val hit = (1L, weight)
    otherStatus match {
      case ResearcherResolutionStatus.UNLINKED =>
        DegreeAggregate(1L, weight, hit, (0L, 0L), (0L, 0L))
      case ResearcherResolutionStatus.UNRESOLVED =>
        DegreeAggregate(1L, weight, (0L, 0L), hit, (0L, 0L))
      case ResearcherResolutionStatus.CONFLICT =>
        DegreeAggregate(1L, weight, (0L, 0L), (0L, 0L), hit)
      case ResearcherResolutionStatus.LINKED =>
        DegreeAggregate(1L, weight, (0L, 0L), (0L, 0L), (0L, 0L))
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
      tables.resolutions.map(r => (r.researcherId, r.status)).persist(StorageLevel.MEMORY_AND_DISK)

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
      .aggregateByKey((Option.empty[ResearcherResolutionStatus], AuthorshipAggregate.Zero), part)(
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
        val st = status.get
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
        val uncertainCount = d.unlinked._1 + d.unresolved._1 + d.conflict._1
        val uncertainWeight = d.unlinked._2 + d.unresolved._2 + d.conflict._2
        val uncertainty = ResearcherUncertainty(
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
          if (d.degree > 0) Some(uncertainCount.toDouble / d.degree.toDouble) else None,
          if (d.weight > 0) Some(uncertainWeight.toDouble / d.weight.toDouble) else None,
          SparkVersions.UncertaintyVersion,
          ctx.derivedProvenance(
            SchemaVersions.ResearcherUncertainty,
            s"$r@${w.label}",
            "authored,coauthor-edges",
            SparkVersions.CollaborationStatsRule
          )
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
    windows.foreach { w =>
      val label = w.label
      ledger.counter(Job, s"uncertainCoauthorRows/$label", 0L)
    }
    val uncertainRows = ledger.countByKey(
      Job,
      uncertainty
        .filter(u =>
          u.unlinkedCoauthorCount + u.unresolvedCoauthorCount + u.conflictCoauthorCount > 0
        )
        .map(_.window.label),
      "rows with at least one uncertain coauthor, per window"
    )
    uncertainRows.foreach((label, n) => ledger.counter(Job, s"uncertainCoauthorRows/$label", n))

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
