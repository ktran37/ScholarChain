package org.scholarchain.spark.jobs

import org.apache.spark.rdd.RDD
import org.apache.spark.storage.StorageLevel
import org.scholarchain.core.*
import org.scholarchain.spark.*

final case class TemporalOutput(
    changes: RDD[TemporalChangeRecord],
    matches: RDD[CommunityMatchRecord],
    summaries: Vector[WindowSummaryRecord]
)

/** Job 9: temporal analysis. Jobs 3 to 8 already run per configured window (every state is keyed by
  * window); this job compares CONSECUTIVE windows in configuration order. Windows with the same
  * inclusion rule (works whose year lies in the window) are compared; overlapping windows share
  * works, so their changes are not independent (stated in the README).
  *
  * Community matching: by member overlap (Jaccard), each community of the later window gets its
  * best predecessor; nothing else links community IDs across windows.
  */
object TemporalJob {

  val Job = "temporal"

  def run(
      ctx: RunContext,
      stats: RDD[CollaborationStatsRecord],
      components: ComponentsOutput,
      communities: CommunitiesOutput,
      bridges: BridgesOutput,
      kcore: KCoreOutput,
      edgeCountByWindow: Map[String, Long],
      ledger: Ledger
  ): TemporalOutput = {
    val part = ctx.partitioner
    val windows = ctx.windows
    val idx = windows.zipWithIndex.toMap
    val policy = ctx.graphPolicyVersion
    val prov = (schema: SchemaVersion, key: String) =>
      ctx.derivedProvenance(
        schema,
        key,
        "collaboration-stats,components,communities,bridges,coreness",
        SparkVersions.GraphAnalyticsRule
      )
    val largest = components.summaries.map(s => idx(s.window) -> s.largestComponentSize).toMap
    val compMembers =
      components.memberships.map(m => ((idx(m.window), m.researcherId), m.componentSize))
    val commMembers = communities.memberships.map(m =>
      ((idx(m.window), m.researcherId), (m.communityId, m.communitySize))
    )
    val bridge = bridges.records.map(b => ((idx(b.window), b.researcherId), b))
    val core = kcore.records.map(c => ((idx(c.window), c.researcherId), c.coreness))
    val features = stats
      .map(s => ((idx(s.window), s.researcherId), s))
      .leftOuterJoin(compMembers, part)
      .leftOuterJoin(commMembers, part)
      .leftOuterJoin(bridge, part)
      .leftOuterJoin(core, part)
      .map { case ((w, r), ((((s, cs), cm), b), k)) =>
        (
          (w, r),
          WindowFeatureValues(
            s.publicationCount,
            s.distinctCoauthorCount,
            s.weightedDegree,
            s.averageCoauthorsPerPaper,
            s.maximumCoauthorsOnOnePaper,
            cs,
            cs.map(_ == largest(w)),
            cm.map(_._1),
            b.flatMap(_.participationCoefficient),
            b.map(_.crossCommunityDegree),
            k
          )
        )
      }
      .persist(StorageLevel.MEMORY_AND_DISK)

    // ---- community overlap matching between consecutive windows -------------------------------
    val consecutive = windows.indices.drop(1).map(w => (w - 1, w)).toVector
    val pairIndex = consecutive.map(p => p._2 -> p._1).toMap // to -> from
    val byResearcher = commMembers.map { case ((w, r), c) => (r, (w, c)) }
    val overlaps = byResearcher
      .join(byResearcher, part)
      .flatMap { case (_, ((wf, (cf, sf)), (wt, (ct, st)))) =>
        if (pairIndex.get(wt).contains(wf)) Some(((wf, wt, cf, ct, sf, st), 1L)) else None
      }
      .reduceByKey(part, _ + _)
    val matches = overlaps
      .map { case ((wf, wt, cf, ct, sf, st), shared) =>
        (
          (wt, ct),
          CommunityMatchRecord(
            windows(wf),
            windows(wt),
            policy,
            cf,
            ct,
            shared,
            sf,
            st,
            shared.toDouble / (sf + st - shared).toDouble,
            prov(SchemaVersions.CommunityMatchRecord, s"$cf>$ct")
          )
        )
      }
      .reduceByKey(
        part,
        (a, b) =>
          if (
            a.jaccard > b.jaccard || (a.jaccard == b.jaccard && (a.shared > b.shared || (a.shared == b.shared && a.fromCommunityId
              .compareTo(b.fromCommunityId) < 0)))
          ) a
          else b
      )
      .map(_._2)
      .persist(StorageLevel.MEMORY_AND_DISK)
    val predecessor = matches.map(m => ((idx(m.toWindow), m.toCommunityId), m.fromCommunityId))

    // ---- per-researcher changes ----------------------------------------------------------------
    val fromSide = features.flatMap { case ((w, r), f) =>
      if (w + 1 < windows.size) Some(((w, r), f)) else None
    }
    val toSide = features.flatMap { case ((w, r), f) =>
      if (w >= 1) Some(((w - 1, r), f)) else None
    }
    val joined = fromSide
      .fullOuterJoin(toSide, part)
      .map { case ((wf, r), (f, t)) =>
        ((wf + 1, t.flatMap(_.communityId).getOrElse("\u0000" + r)), (wf, r, f, t))
      }
      .leftOuterJoin(predecessor, part)
      .map { case (_, ((wf, r, f, t), pred)) =>
        def both[A, B](g: WindowFeatureValues => A)(d: (A, A) => B): Option[B] = for (
          a <- f; b <- t
        )
          yield d(g(a), g(b))
        def both2[A, B](g: WindowFeatureValues => Option[A])(d: (A, A) => B): Option[B] =
          for (a <- f; b <- t; x <- g(a); y <- g(b)) yield d(x, y)
        TemporalChangeRecord(
          r,
          windows(wf),
          windows(wf + 1),
          policy,
          f,
          t,
          both(_.distinctCoauthorCount)((a, b) => b - a),
          both(_.weightedDegree)((a, b) => b - a),
          both(_.averageCoauthorsPerPaper)((a, b) => b - a),
          both(_.maximumCoauthorsOnOnePaper)((a, b) => b - a),
          both2(_.componentSize)((a, b) => b - a),
          both2(_.participationCoefficient)((a, b) => b - a),
          both2(_.coreness)((a, b) => b - a),
          for (a <- f; b <- t; ca <- a.communityId; _ <- b.communityId) yield pred.contains(ca),
          SparkVersions.Temporal,
          prov(
            SchemaVersions.TemporalChangeRecord,
            s"$r@${windows(wf).label}>${windows(wf + 1).label}"
          )
        )
      }
      .persist(StorageLevel.MEMORY_AND_DISK)

    // ---- window summaries (aggregates per window; one row each to the driver) ------------------
    val agg = features
      .map { case ((w, _), f) =>
        (
          w,
          (
            1L,
            f.distinctCoauthorCount,
            ExactSum.of(f.averageCoauthorsPerPaper),
            f.maximumCoauthorsOnOnePaper,
            ExactSum.of(f.participationCoefficient.getOrElse(0.0)),
            if (f.participationCoefficient.isDefined) 1L else 0L,
            if (f.crossCommunityDegree.exists(_ > 0)) 1L else 0L,
            f.coreness.getOrElse(-1)
          )
        )
      }
      .reduceByKey(
        part,
        (a, b) =>
          (
            a._1 + b._1,
            a._2 + b._2,
            ExactSum.add(a._3, b._3),
            a._4 + b._4,
            ExactSum.add(a._5, b._5),
            a._6 + b._6,
            a._7 + b._7,
            math.max(a._8, b._8)
          )
      )
    val rows = ledger.takeAll(Job, agg, "per-window aggregates").toMap
    val communityCount =
      ledger.countByKey(Job, communities.records.map(_.window.label), "communities per window")
    val summaries = windows.indices.toVector.map { w =>
      val cs = components.summaries(w)
      val o = communities.outcomes(w)
      rows.get(w) match {
        case Some((n, c, a, m, pc, npc, cross, k)) =>
          WindowSummaryRecord(
            windows(w),
            policy,
            n,
            edgeCountByWindow.getOrElse(windows(w).label, 0L),
            cs.components,
            cs.singletons,
            cs.largestComponentFraction,
            communityCount.getOrElse(windows(w).label, 0L),
            o.converged,
            o.iterationsRun,
            // exact sums, one division each: the same for every partitioning (repair R2)
            Some(c.toDouble / n),
            Some(ExactSum.mean(a, n)),
            Some(m.toDouble / n),
            if (npc > 0) Some(ExactSum.mean(pc, npc)) else None,
            cross,
            if (k >= 0) Some(k) else None,
            prov(SchemaVersions.WindowSummaryRecord, s"window@${windows(w).label}")
          )
        case None =>
          WindowSummaryRecord(
            windows(w),
            policy,
            0L,
            0L,
            cs.components,
            cs.singletons,
            None,
            0L,
            o.converged,
            o.iterationsRun,
            None,
            None,
            None,
            None,
            0L,
            None,
            prov(SchemaVersions.WindowSummaryRecord, s"window@${windows(w).label}")
          )
      }
    }
    ledger
      .countByKey(
        Job,
        joined.map(c =>
          s"researchers/${c.fromWindow.label}->${c.toWindow.label}/${
              if (c.from.isDefined && c.to.isDefined) "both"
              else if (c.from.isDefined) "leftOnly"
              else "enteredOnly"
            }"
        ),
        "researchers per window pair by presence"
      )
      .foreach((k, n) => ledger.counter(Job, k, n))
    ledger
      .countByKey(
        Job,
        joined.flatMap(c =>
          c.communityContinued
            .map(x => s"communityContinued/${c.fromWindow.label}->${c.toWindow.label}/$x")
        ),
        "community continuity per window pair"
      )
      .foreach((k, n) => ledger.counter(Job, k, n))
    ledger.counter(Job, "communityMatches", ledger.count(Job, matches, "community matches"))
    TemporalOutput(joined, matches, summaries)
  }
}
