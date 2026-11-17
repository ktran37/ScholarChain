package org.scholarchain.spark.jobs

import java.util.Locale

import org.apache.spark.rdd.RDD
import org.apache.spark.storage.StorageLevel
import org.scholarchain.core.*
import org.scholarchain.spark.*

/** One template's rendering: the facts it states and the text. */
final case class Rendered(facts: Vector[SummaryFact], sources: Vector[String], text: String)

/** The four versioned, deterministic, fact-only templates of job 10. A template is a pure function
  * of computed values and source fields; it calls no model, and every value it states is a
  * `SummaryFact` (key, type, value, origin field), so Phase 8 can re-render or check the text.
  * Changing any wording is a new template version.
  */
object SummaryTemplates {

  val ResearcherProfile: (String, Int) = ("researcher-profile", 1)
  val Community: (String, Int) = ("community", 1)
  val CollaborationPath: (String, Int) = ("collaboration-path", 1)
  val PaperOrTopic: (String, Int) = ("paper-or-topic", 1)

  /** A DECIMAL fact: four decimal places, `.` as the separator. */
  def decimal(d: Double): String = String.format(Locale.ROOT, "%.4f", java.lang.Double.valueOf(d))

  private final class Builder {
    private val facts = Vector.newBuilder[SummaryFact]
    def add(key: String, t: FactValueType, value: String, origin: String): String = {
      facts += SummaryFact(key, t, value, origin)
      value
    }
    def result: Vector[SummaryFact] = facts.result().sortBy(_.key)
  }

  /** `researcher-profile/1`: "Researcher {displayName} ({status}[, flagged merge {reason}]) in
    * window {window}: {P} publications, {C} distinct coauthors, weighted degree {W}, {A} average
    * coauthors per paper, at most {M} coauthors on one paper[, component of {size} researchers][,
    * coreness {k}]."
    *
    * The optional clause `, flagged merge CLUSTER_CONTAINS_REJECTED_PAIR` (P11-REPAIR-12, contract
    * P11-REPAIR-10 E) is rendered exactly when the researcher's `ResearcherResolution` is a flagged
    * merge (`isFlaggedMerge`), with the fact `mergeUncertainty` (origin
    * `ResearcherResolution.rejectedPairDecisionIds`), so a flagged merge is never a bare
    * "(LINKED)". It is an optional clause like the component and coreness clauses: the text of
    * every researcher that is not a flagged merge is unchanged, so the template version stays 1.
    *
    * @param mergeUncertainty
    *   `ResearcherResolution.uncertaintyReasons` of the researcher (empty: not flagged, or not
    *   assessed)
    */
  def researcherProfile(
      s: CollaborationStatsRecord,
      displayName: String,
      m: Option[ResearcherMetrics],
      mergeUncertainty: Vector[LinkUncertaintyReason] = Vector.empty
  ): Rendered = {
    val b = Builder()
    val name =
      b.add("displayName", FactValueType.TEXT, displayName, "CanonicalResearcher.displayName")
    val plainStatus = b.add(
      "resolutionStatus",
      FactValueType.TEXT,
      s.status.toString,
      "ResearcherResolution.status"
    )
    val status =
      if (mergeUncertainty.isEmpty) plainStatus
      else {
        val reasons = b.add(
          "mergeUncertainty",
          FactValueType.TEXT,
          mergeUncertainty.map(_.toString).distinct.mkString(", "),
          "ResearcherResolution.rejectedPairDecisionIds"
        )
        s"$plainStatus, flagged merge $reasons"
      }
    val w = b.add("window", FactValueType.WINDOW, s.window.label, "CollaborationStatsRecord.window")
    val p = b.add(
      "publicationCount",
      FactValueType.INTEGER,
      s.publicationCount.toString,
      "CollaborationStatsRecord.publicationCount"
    )
    val c = b.add(
      "distinctCoauthorCount",
      FactValueType.INTEGER,
      s.distinctCoauthorCount.toString,
      "CollaborationStatsRecord.distinctCoauthorCount"
    )
    val wd = b.add(
      "weightedDegree",
      FactValueType.INTEGER,
      s.weightedDegree.toString,
      "CollaborationStatsRecord.weightedDegree"
    )
    val a = b.add(
      "averageCoauthorsPerPaper",
      FactValueType.DECIMAL,
      decimal(s.averageCoauthorsPerPaper),
      "CollaborationStatsRecord.averageCoauthorsPerPaper"
    )
    val mx = b.add(
      "maximumCoauthorsOnOnePaper",
      FactValueType.INTEGER,
      s.maximumCoauthorsOnOnePaper.toString,
      "CollaborationStatsRecord.maximumCoauthorsOnOnePaper"
    )
    b.add(
      "researcherId",
      FactValueType.IDENTIFIER,
      s.researcherId,
      "CollaborationStatsRecord.researcherId"
    )
    val component = m.map(x =>
      b.add(
        "componentSize",
        FactValueType.INTEGER,
        x.componentSize.toString,
        "ResearcherMetrics.componentSize"
      )
    )
    val core = m
      .flatMap(_.coreness)
      .map(k => b.add("coreness", FactValueType.INTEGER, k.toString, "ResearcherMetrics.coreness"))
    val text =
      s"Researcher $name ($status) in window $w: $p publications, $c distinct coauthors, weighted degree $wd, " +
        s"$a average coauthors per paper, at most $mx coauthors on one paper" +
        component.map(x => s", component of $x researchers").getOrElse("") +
        core.map(k => s", coreness $k").getOrElse("") + "."
    val sources = (Vector(s.researcherId) ++ m.map(_.componentId).toVector ++ m
      .flatMap(_.communityId)
      .toVector).distinct.sorted
    Rendered(b.result, sources, text)
  }

  /** `community/1`: "Community of {size} researchers in window {window}, found by {algorithm}
    * (converged {true|false} after {n} rounds): {internal} internal coauthor edges and {cross}
    * edges to other communities; smallest member {anchorName}."
    */
  def community(c: CommunityRecord, anchorName: String): Rendered = {
    val b = Builder()
    val size = b.add(
      "communitySize",
      FactValueType.INTEGER,
      c.communitySize.toString,
      "CommunityRecord.communitySize"
    )
    val w = b.add("window", FactValueType.WINDOW, c.window.label, "CommunityRecord.window")
    val alg =
      b.add("algorithm", FactValueType.TEXT, c.algorithm.name, "CommunityRecord.algorithm.name")
    val conv = b.add(
      "converged",
      FactValueType.TEXT,
      c.algorithm.converged.getOrElse(false).toString,
      "CommunityRecord.algorithm.converged"
    )
    val it = b.add(
      "iterations",
      FactValueType.INTEGER,
      c.algorithm.iterationsRun.getOrElse(0).toString,
      "CommunityRecord.algorithm.iterationsRun"
    )
    val internal = b.add(
      "internalEdgeCount",
      FactValueType.INTEGER,
      c.internalEdgeCount.toString,
      "CommunityRecord.internalEdgeCount"
    )
    val cross = b.add(
      "crossCommunityEdgeCount",
      FactValueType.INTEGER,
      c.crossCommunityEdgeCount.toString,
      "CommunityRecord.crossCommunityEdgeCount"
    )
    val anchor =
      b.add("anchorName", FactValueType.TEXT, anchorName, "CanonicalResearcher.displayName")
    b.add(
      "anchorResearcherId",
      FactValueType.IDENTIFIER,
      c.anchorResearcherId,
      "CommunityRecord.anchorResearcherId"
    )
    b.add("communityId", FactValueType.IDENTIFIER, c.communityId, "CommunityRecord.communityId")
    val text =
      s"Community of $size researchers in window $w, found by $alg (converged $conv after $it rounds): " +
        s"$internal internal coauthor edges and $cross edges to other communities; smallest member $anchor."
    Rendered(b.result, Vector(c.anchorResearcherId, c.communityId).sorted, text)
  }

  /** `collaboration-path/1`: "Collaboration path in window {window} from {source} to {target}:
    * {status}, bound {bound} hops[, distance {d}]. [Hop {i}: {from} to {to}, {n} joint
    * publications, {first} to {last}.]" A researcher with no node in the window is named by its ID.
    */
  def collaborationPath(p: PathEvidence, names: Map[String, String]): Rendered = {
    val b = Builder()
    def nameOf(id: String) = names.getOrElse(id, id)
    val w = b.add("window", FactValueType.WINDOW, p.window.label, "PathEvidence.window")
    val status = b.add("status", FactValueType.TEXT, p.status.toString, "PathEvidence.status")
    val bound =
      b.add("depthBound", FactValueType.INTEGER, p.depthBound.toString, "PathEvidence.depthBound")
    b.add(
      "sourceResearcherId",
      FactValueType.IDENTIFIER,
      p.sourceResearcherId,
      "PathEvidence.sourceResearcherId"
    )
    b.add(
      "targetResearcherId",
      FactValueType.IDENTIFIER,
      p.targetResearcherId,
      "PathEvidence.targetResearcherId"
    )
    val src = names
      .get(p.sourceResearcherId)
      .map(n => b.add("sourceName", FactValueType.TEXT, n, "CanonicalResearcher.displayName"))
      .getOrElse(p.sourceResearcherId)
    val tgt = names
      .get(p.targetResearcherId)
      .map(n => b.add("targetName", FactValueType.TEXT, n, "CanonicalResearcher.displayName"))
      .getOrElse(p.targetResearcherId)
    val dist = p.distance.map(d =>
      b.add("distance", FactValueType.INTEGER, d.toString, "PathEvidence.distance")
    )
    val hops = p.hops.zipWithIndex.map { (h, i) =>
      val n = i + 1
      val to = names
        .get(h.toResearcherId)
        .map(x => b.add(s"hop$n.toName", FactValueType.TEXT, x, "CanonicalResearcher.displayName"))
        .getOrElse(h.toResearcherId)
      val jp = b.add(
        s"hop$n.jointPublicationCount",
        FactValueType.INTEGER,
        h.jointPublicationCount.toString,
        "PathHop.jointPublicationCount"
      )
      val fy = b.add(
        s"hop$n.firstYear",
        FactValueType.YEAR,
        h.firstCollaborationYear.toString,
        "PathHop.firstCollaborationYear"
      )
      val ly = b.add(
        s"hop$n.lastYear",
        FactValueType.YEAR,
        h.lastCollaborationYear.toString,
        "PathHop.lastCollaborationYear"
      )
      s" Hop $n: ${nameOf(h.fromResearcherId)} to $to, $jp joint publications, $fy to $ly."
    }
    val text = s"Collaboration path in window $w from $src to $tgt: $status, bound $bound hops" +
      dist.map(d => s", distance $d").getOrElse("") + "." + hops.mkString
    val sources =
      (Vector(p.sourceResearcherId, p.targetResearcherId) ++ p.hops.map(_.edgeId) ++ p.hops.map(
        _.toResearcherId
      )).distinct.sorted
    Rendered(b.result, sources, text)
  }

  /** `paper-or-topic/1` (works only; topics are not summarized in this version): "Work \"{title}\"[
    * ({year})], {n} authors[, venue {venue}], source {source}."
    */
  def paper(w: WorkRecord, venue: Option[Venue]): Rendered = {
    val b = Builder()
    val title = b.add("title", FactValueType.TEXT, w.title, "WorkRecord.title")
    val year = w.year.map(y => b.add("year", FactValueType.YEAR, y.toString, "WorkRecord.year"))
    val n =
      b.add("authorCount", FactValueType.INTEGER, w.authors.size.toString, "WorkRecord.authors")
    val v = venue.map(x => b.add("venueName", FactValueType.TEXT, x.name, "Venue.name"))
    val src = b.add("source", FactValueType.TEXT, w.source.id, "WorkRecord.source")
    b.add("workId", FactValueType.IDENTIFIER, w.workId, "WorkRecord.workId")
    val text = s"Work \"$title\"" + year.map(y => s" ($y)").getOrElse("") + s", $n authors" +
      v.map(x => s", venue $x").getOrElse("") + s", source $src."
    Rendered(b.result, (Vector(w.workId) ++ venue.map(_.venueId).toVector).sorted, text)
  }
}

/** Job 10: semantic-context preparation. Builds core `SemanticSummary` records of the four kinds
  * from computed tables and source fields only (no LLM, no invented metric):
  *   - RESEARCHER_PROFILE per researcher and window (`CollaborationStatsRecord`, the researcher's
  *     display name, and the job 4 to 8 values in `ResearcherMetrics` when present);
  *   - COMMUNITY per community (`CommunityRecord` and its anchor's display name);
  *   - COLLABORATION_PATH per benchmark path query (`PathEvidence` and display names);
  *   - PAPER_OR_TOPIC per representative work (`WorkRecord` and its venue).
  * A rendered record that fails the core validator (for example a value not stated as a whole
  * token) is an `INTEGRITY/SUMMARY_INVALID` drop, never published.
  */
object SemanticSummariesJob {

  val Job = "semantic-summaries"

  final case class Output(summaries: RDD[SemanticSummary], dropped: RDD[DropRecord])

  def run(
      ctx: RunContext,
      tables: CanonicalTables,
      stats: RDD[CollaborationStatsRecord],
      a: GraphAnalyticsResult,
      ledger: Ledger
  ): Output = {
    val part = ctx.partitioner
    val policy = ctx.graphPolicyVersion
    val names = tables.researchers
      .map(r => (r.researcherId, r.displayName))
      .persist(StorageLevel.MEMORY_AND_DISK)
    def build(
        kind: SummaryKind,
        template: (String, Int),
        window: Option[TimeWindow],
        subjects: Vector[String],
        r: Rendered
    ): Either[DropRecord, SemanticSummary] = {
      val id = StableIds.semanticSummaryId(kind, template._1, template._2, policy, window, subjects)
      val key = s"$kind|${subjects.mkString(",")}|${window.map(_.label).getOrElse("-")}"
      id match {
        case Left(v) =>
          Left(
            ctx.drops.integrity(
              Job,
              "SUMMARY_INVALID",
              "semantic-summary",
              key,
              Drops.describe(Vector(v)),
              "computed tables"
            )
          )
        case Right(sid) =>
          val prov = ctx
            .derivedProvenance(
              SchemaVersions.SemanticSummary,
              sid,
              "computed tables",
              s"${SparkVersions.GraphAnalyticsRule}+${template._1}/${template._2}"
            )
            .copy(textHash = Some(Hashing.textHash(r.text)))
          val s = SemanticSummary(
            sid,
            kind,
            template._1,
            template._2,
            policy,
            window,
            subjects,
            r.facts,
            r.sources,
            r.text,
            prov
          )
          SemanticSummary.validator.validate(s) match {
            case vs if vs.nonEmpty =>
              Left(
                ctx.drops.integrity(
                  Job,
                  "SUMMARY_INVALID",
                  "semantic-summary",
                  key,
                  Drops.describe(vs),
                  "computed tables"
                )
              )
            case _ => Right(s)
          }
      }
    }

    // researcher profiles (shuffle: (researcher, window) for metrics; researcher for the name)
    val metricsByKey =
      a.metrics.map(m => ((m.researcherId, s"${m.windowStartYear}-${m.windowEndYear}"), m))
    // the flagged-merge reasons of each researcher (P11-REPAIR-12; empty unless isFlaggedMerge)
    val profileNames = names
      .leftOuterJoin(tables.resolutions.map(x => (x.researcherId, x.uncertaintyReasons)), part)
      .mapValues((name, reasons) => (name, reasons.getOrElse(Vector.empty)))
    val profiles = stats
      .map(s => ((s.researcherId, s.window.label), s))
      .leftOuterJoin(metricsByKey, part)
      .map { case ((r, _), (s, m)) => (r, (s, m)) }
      .join(profileNames, part)
      .map { case (_, ((s, m), (name, reasons))) =>
        build(
          SummaryKind.RESEARCHER_PROFILE,
          SummaryTemplates.ResearcherProfile,
          Some(s.window),
          Vector(s.researcherId),
          SummaryTemplates.researcherProfile(s, name, m, reasons)
        )
      }
    // communities (shuffle: anchor researcher)
    val communities = a.communities.records
      .map(c => (c.anchorResearcherId, c))
      .join(names, part)
      .map { case (_, (c, name)) =>
        build(
          SummaryKind.COMMUNITY,
          SummaryTemplates.Community,
          Some(c.window),
          Vector(c.communityId),
          SummaryTemplates.community(c, name)
        )
      }
    // paths (shuffle: researcher, then path ID; bounded by the benchmark queries)
    val pathNames = a.paths.evidence
      .flatMap(p =>
        (Vector(p.sourceResearcherId, p.targetResearcherId) ++ p.hops.map(
          _.toResearcherId
        )).distinct.map(r => (r, p.pathId))
      )
      .leftOuterJoin(names, part)
      .flatMap { case (r, (pid, n)) => n.map(x => (pid, (r, x))) }
      .groupByKey(part)
      .mapValues(_.toMap)
    val paths = a.paths.evidence
      .map(p => (p.pathId, p))
      .leftOuterJoin(pathNames, part)
      .map { case (_, (p, ns)) =>
        build(
          SummaryKind.COLLABORATION_PATH,
          SummaryTemplates.CollaborationPath,
          Some(p.window),
          Vector(p.pathId),
          SummaryTemplates.collaborationPath(p, ns.getOrElse(Map.empty))
        )
      }
    // papers (shuffle: work ID, then venue ID)
    val included = tables.workResolution.filter(_.included).map(r => (r.workId, ()))
    val papers = tables.works
      .map(w => (w.workId, w))
      .join(included, part)
      .map { case (_, (w, _)) => (w.venueId.getOrElse("\u0000" + w.workId), w) }
      .leftOuterJoin(tables.venues.map(v => (v.venueId, v)), part)
      .map { case (_, (w, v)) =>
        build(
          SummaryKind.PAPER_OR_TOPIC,
          SummaryTemplates.PaperOrTopic,
          None,
          Vector(w.workId),
          SummaryTemplates.paper(w, v)
        )
      }
    val all =
      profiles.union(communities).union(paths).union(papers).persist(StorageLevel.MEMORY_AND_DISK)
    val summaries = all.flatMap(_.toOption)
    val dropped = all.flatMap(_.left.toOption)
    ledger.input(Job, ledger.count(Job, all, "summaries rendered"))
    ledger
      .countByKey(Job, summaries.map(s => s"summaries/${s.kind}"), "summaries per kind")
      .foreach((k, n) => ledger.counter(Job, k, n))
    ledger.output(
      Job,
      ledger.counterValue(Job, "summaries/RESEARCHER_PROFILE") + ledger.counterValue(
        Job,
        "summaries/COMMUNITY"
      ) + ledger.counterValue(Job, "summaries/COLLABORATION_PATH") + ledger.counterValue(
        Job,
        "summaries/PAPER_OR_TOPIC"
      )
    )
    ledger.drops(Job, dropped, "summaries dropped by reason")
    ledger.invariant(
      Job,
      "every summary passes the semantic-summary validator",
      dropped.map(_.recordKey)
    )
    Output(summaries, dropped)
  }
}
