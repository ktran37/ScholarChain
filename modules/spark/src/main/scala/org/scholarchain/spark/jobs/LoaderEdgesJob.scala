package org.scholarchain.spark.jobs

import org.apache.spark.rdd.RDD
import org.apache.spark.storage.StorageLevel
import org.scholarchain.core.*
import org.scholarchain.spark.*

/** Outputs of job 12.
  *
  * @param workTopicLinks
  *   the exported HAS_TOPIC source records (`work-topic-links`): Hadoop `WorkTopicLink` records
  *   whose work and topic are exported nodes, one per HAS_TOPIC `:ID`; unchanged, except that a
  *   link on a non-representative record of a merged work carries the representative's work ID
  * @param affiliationEdges
  *   the AFFILIATED_WITH edges (`affiliation-edges`, core `AffiliationEdge`)
  * @param dropped
  *   every record job 12 did not carry into those two tables, with the reason
  *   (`loader-drop-records`)
  * @param paths
  *   the export directories read (`work-topic-links`, `enrichment`)
  */
final case class LoaderEdges(
    workTopicLinks: RDD[WorkTopicLink],
    affiliationEdges: RDD[AffiliationEdge],
    dropped: RDD[DropRecord],
    paths: Map[String, String]
)

/** A graph-backed mention mapping (job 12, Spark-internal): a position that job 1 mapped to a
  * LINKED researcher node through an accepted RESEARCHER_IDENTITY link, and whose AUTHORED row
  * points to that node.
  *
  * @param linkId
  *   `MentionState.linkId`, the canonical link the mapping used
  * @param decisionIds
  *   `MentionState.decisionIds`, the ACCEPTED decisions of the run backing that link, sorted
  */
final case class GraphMapping(
    mentionId: String,
    workId: String,
    researcherId: String,
    linkId: String,
    decisionIds: Vector[String]
)

/** One way an enrichment author reaches a researcher (job 12, Spark-internal): by canonical ID
  * (`mapping` empty) or by a graph-backed mention mapping.
  */
final case class JoinCandidate(researcherId: String, mapping: Option[GraphMapping])

/** The join of one enrichment author (job 12, Spark-internal): its one researcher, the basis its
  * edges record, the mapping named for `MENTION_MAPPING`, and the rules that reached the researcher
  * (`canonical`, `mentionMapping`, joined with `+`; counter labels only).
  */
final case class AuthorJoin(
    researcherId: String,
    basis: ResearcherJoin,
    mapping: Option[GraphMapping],
    rules: String
)

/** One institution reference of one asserting record (job 12, Spark-internal). `join` is the join
  * basis of the researcher (`AUTHOR_ENRICHMENT` only).
  */
final case class AffiliationRef(
    researcherId: String,
    basis: AffiliationBasis,
    source: Option[SourceType],
    sourceAuthorId: Option[String],
    inHistory: Boolean,
    years: Vector[Int],
    lastKnown: Boolean,
    sourceRef: String,
    join: Option[AuthorJoin]
)

/** Job 12 (Phase 7, P7-WO-02, repair 02 step B): the HAS_TOPIC and AFFILIATED_WITH relationship
  * tables.
  *
  * HAS_TOPIC (Work -> Topic), from the Hadoop `work-topic-links` export (core `WorkTopicLink`):
  *   - a link whose work is not an exported Work node (a row of the `works` table) is dropped,
  *     `POLICY/HAS_TOPIC_WORK_NOT_EXPORTED`; a link whose topic is not an exported Topic node,
  *     `INTEGRITY/HAS_TOPIC_TOPIC_NOT_EXPORTED`;
  *   - a link whose source dataset is `derived` is dropped, `INTEGRITY/HAS_TOPIC_SOURCE_DERIVED` (a
  *     source link is never Spark-derived; review P7-WO-01b round 3 finding 2);
  *   - a link on a non-representative record of a merged work moves to the representative work
  *     (`WorkResolutionRecord.representativeWorkId`; review P7-WO-02 round 4 finding 9), because
  *     only the representative has AUTHORED edges. Only `workId` changes: the source dataset and
  *     the whole Hadoop provenance (its `sourceRecordId` names the original record) are kept, never
  *     `derived`;
  *   - links are de-duplicated by their HAS_TOPIC `:ID` (`StableIds.hasTopicEdgeId` of work, topic,
  *     source dataset and the run's graph policy): a link that was not moved is kept before a moved
  *     one, then the smallest canonical JSON; every other copy is dropped,
  *     `INTEGRITY/DUPLICATE_WORK_TOPIC_LINK` (the detail names the original work of a moved copy).
  *
  * AFFILIATED_WITH (Researcher -> Institution), basis `AUTHOR_ENRICHMENT`, from the Hadoop
  * `enrichment` export (core `AuthorEnrichment`, key `(source, sourceAuthorId)`). Join rule (human
  * decision of 2026-11-12, "Graph-backed only"; only identity decisions that already exist, no new
  * merge, no new match rule). An enrichment author `(s, a)` joins researcher `R` when:
  *   1. R's canonical ID is that source author ID: `AffiliationEdge.canonicalResearcherId(s, a) ==
  *      R` (`openalex:<a>`, OpenAlex only) and R is an exported researcher node; or
  *   2. a mention-to-researcher mapping that job 1 put in the graph carries that author ID: a
  *      position of a Work record of the graph (the `works` table) with `externalIds(s.id) == a`
  *      whose job 1 state (`CanonicalTables.mentions`) passes `graphMapping`: an accepted node,
  *      status LINKED, no reject reason, no link issue (so job 1's four link checks, its F1 rule
  *      and its node-ID collision rule all held), a link whose decisions in the state are exactly
  *      its ACCEPTED decisions of the run (`AcceptedLinks.perLink`, recomputed here), an AUTHORED
  *      row of that mention and work to that node, and the node is a LINKED researcher.
  *
  * Positions that job 1 did not map (non-representative records of merged works, singletons, F1 or
  * collision rejects, positions without their AUTHORED row) and links on records that are not Work
  * nodes are never used. An author with no such researcher is dropped,
  * `POLICY/ENRICHMENT_AUTHOR_UNMATCHED`; one with more than one,
  * `POLICY/ENRICHMENT_AUTHOR_AMBIGUOUS` (`chooseJoin`). Repeated enrichment keys: the smallest
  * canonical JSON is kept, `INTEGRITY/DUPLICATE_ENRICHMENT_KEY` for the others.
  *
  * Join basis (human decision "Yes, record it"; core `AffiliationEdge.researcherJoin` and the
  * `join*` fields): `CANONICAL_ID` when rule 1 reaches the researcher (it takes precedence; no
  * mention, link or decision named); otherwise `MENTION_MAPPING` with the mapping of the smallest
  * mention ID: `joinMentionId`, `joinLinkId`, `joinDecisionIds`.
  *
  * Institution endpoint: every institution of `affiliations[].institutionId` and `institutionIds`.
  * It must be an exported Institution node ID; else, where an exported institution lists it in
  * `externalIds` (`<ns>:<value>` with `externalIds(ns) == value`), that institution. No mapping
  * drops `POLICY/AFFILIATION_INSTITUTION_UNMATCHED`; more than one,
  * `POLICY/AFFILIATION_INSTITUTION_AMBIGUOUS`. When two references of one enrichment resolve to one
  * institution they give one edge: the flags are or-ed and the years united (sorted).
  *
  * Basis `RESEARCHER_RECORD`: one edge per distinct ID of `CanonicalResearcher.affiliationIds` (job
  * 1 writes none today, so this gives 0 rows), with the same institution rule and no join basis.
  */
object LoaderEdgesJob {

  val Job = "loader-edges"

  val WorkTopicLinks = "work-topic-links"
  val Enrichment = "enrichment"

  // Why a graph position carrying an enrichment author ID gives no graph-backed mapping
  // (`graphMapping`; counter labels `authorMentions/<reason>`).
  /** Job 1 accepted no node for the position (for example a non-representative merged record). */
  val NoGraphNode = "NO_GRAPH_NODE"

  /** Job 1 gave the position a reject reason. */
  val PositionRejected = "POSITION_REJECTED"

  /** The position is not LINKED: a singleton (no link, UNRESOLVED, CONFLICTED, SINGLETON). */
  val NotLinked = "NOT_LINKED"

  /** Job 1 did not use the position's link (F1, node-ID collision, a failed link check). */
  val LinkNotUsed = "LINK_NOT_USED"

  /** The state names no canonical link. */
  val NoLink = "NO_LINK"

  /** The state's decisions are not exactly the link's ACCEPTED decisions of the run (none, or other
    * outcomes copied from a non-LINKED link).
    */
  val DecisionsNotAccepted = "DECISIONS_NOT_ACCEPTED"

  /** The mention has no AUTHORED row of its work to the node. */
  val NoAuthoredRow = "NO_AUTHORED_ROW"

  /** The node is not an exported LINKED researcher. */
  val TargetNotLinked = "TARGET_NOT_LINKED"

  /** Counter label of a position that gives a mapping. */
  val Mapped = "MAPPED"

  private def json[T](t: T)(using ScholarPickler.ReadWriter[T], Validator[T]): String =
    Contracts.write(t).fold(vs => t.toString, identity)

  /** The key of one enrichment author, `<source id>/<sourceAuthorId>`. */
  def authorKey(source: SourceType, sourceAuthorId: String): String =
    s"${source.id}/$sourceAuthorId"

  /** The graph-backed mapping of one position, from its job 1 state `m`, the researcher IDs of the
    * AUTHORED rows of that mention and work (`authoredTo`), the ACCEPTED decisions of the run
    * behind `m.linkId` (`AcceptedLinks.perLink`; `None` when it has none) and the resolution status
    * of `m.nodeId` (`None` when it is not an exported researcher). `Left` names the first check
    * that fails. A non-LINKED position keeps its link ID, its link's decisions (any outcome) and an
    * AUTHORED row to its provisional singleton in job 1, so the status and the ACCEPTED-decision
    * checks are both needed (review round 5 finding 1).
    */
  def graphMapping(
      m: MentionState,
      authoredTo: Vector[String],
      accepted: Option[Vector[String]],
      targetStatus: Option[ResearcherResolutionStatus]
  ): Either[String, GraphMapping] =
    m.nodeId match {
      case None       => Left(NoGraphNode)
      case Some(node) =>
        if (m.rejectReason.isDefined) Left(PositionRejected)
        else if (!m.status.contains(ResearcherResolutionStatus.LINKED)) Left(NotLinked)
        else if (m.linkIssue.isDefined) Left(LinkNotUsed)
        else
          m.linkId match {
            case None       => Left(NoLink)
            case Some(link) =>
              val decisions = m.decisionIds.distinct.sorted
              if (decisions.isEmpty || !accepted.contains(decisions)) Left(DecisionsNotAccepted)
              else if (authoredTo != Vector(node)) Left(NoAuthoredRow)
              else if (!targetStatus.contains(ResearcherResolutionStatus.LINKED))
                Left(TargetNotLinked)
              else Right(GraphMapping(m.mentionId, m.workId, node, link, decisions))
          }
    }

  /** The join of one enrichment author from all its candidates: `Left((drop reason, detail))` when
    * they name no researcher or more than one; otherwise the researcher with `CANONICAL_ID` when a
    * canonical candidate is among them (precedence), else `MENTION_MAPPING` with the mapping of the
    * smallest mention ID.
    */
  def chooseJoin(cs: Vector[JoinCandidate]): Either[(String, String), AuthorJoin] =
    cs.map(_.researcherId).distinct.sorted match {
      case Vector() =>
        Left(
          (
            "ENRICHMENT_AUTHOR_UNMATCHED",
            "no exported researcher has this canonical ID, and no graph mention mapping (a job 1 " +
              "LINKED position with its AUTHORED row) carries this author ID"
          )
        )
      case Vector(id) =>
        val canonical = cs.exists(_.mapping.isEmpty)
        val mappings = cs.flatMap(_.mapping)
        val rules =
          (Vector("canonical").filter(_ => canonical) ++
            Vector("mentionMapping").filter(_ => mappings.nonEmpty)).mkString("+")
        if (canonical) Right(AuthorJoin(id, ResearcherJoin.CANONICAL_ID, None, rules))
        else
          Right(
            AuthorJoin(id, ResearcherJoin.MENTION_MAPPING, Some(mappings.minBy(_.mentionId)), rules)
          )
      case ids =>
        Left(
          ("ENRICHMENT_AUTHOR_AMBIGUOUS", s"maps to ${ids.size} researchers: ${ids.mkString(", ")}")
        )
    }

  val MentionMappingInvariant =
    "AFFILIATED_WITH MENTION_MAPPING: joinMentionId has an AUTHORED row from the researcher, job 1 mapped it LINKED through joinLinkId, joinDecisionIds are that link's ACCEPTED decisions, and that Work position carries externalIds(source) == sourceAuthorId"

  /** The author positions of the graph's Work records (the `works` table, selected records only),
    * keyed as rule 2 keys them: mention ID -> (work ID, the position's `externalIds`).
    */
  def authorPositions(works: RDD[WorkRecord]): RDD[(String, (String, Map[String, String]))] =
    works.flatMap(w => w.authors.map(a => (a.mentionId, (w.workId, a.externalIds))))

  /** The violations of `MentionMappingInvariant` among the `MENTION_MAPPING` edges `edges`: key
    * `<edgeId>|mapping` when `joinMentionId` has no AUTHORED row from the edge's researcher (the
    * CSV `:START_ID`) or job 1's state of that mention is not LINKED to that researcher through
    * `joinLinkId` (shuffle: mention ID); `<edgeId>|decisions` when `joinDecisionIds` are not
    * exactly the ACCEPTED decisions of the run behind `joinLinkId` (`accepted`,
    * `AcceptedLinks.perLink`; shuffle: link ID); `<edgeId>|authorId` when no Work position named by
    * `joinMentionId` carries the edge's author ID: the position `(joinMentionId, m.workId)` of
    * `positions` (`authorPositions`) for a job 1 state `m` of that mention LINKED to the edge's
    * researcher through `joinLinkId` must have `externalIds(source.id) == sourceAuthorId` (shuffle:
    * mention ID; P7-WO-02b, human decision "Spark checks it"). An edge without such a state, or
    * without `source` or `sourceAuthorId`, names no position, so it fails this side too.
    */
  def mentionMappingViolations(
      edges: RDD[AffiliationEdge],
      mentions: RDD[MentionState],
      authored: RDD[AuthorshipRecord],
      accepted: RDD[(String, Vector[String])],
      positions: RDD[(String, (String, Map[String, String]))],
      part: org.apache.spark.HashPartitioner
  ): RDD[String] = {
    def linkedTo(x: AffiliationEdge, m: MentionState): Boolean =
      m.nodeId.contains(x.researcherId) && m.linkId == x.joinLinkId &&
        m.status.contains(ResearcherResolutionStatus.LINKED)
    val byMention = edges.map(x => (x.joinMentionId.getOrElse(""), x))
    val notInGraph = byMention
      .cogroup(
        mentions.map(m => (m.mentionId, m)),
        authored.map(a => (a.mentionId, a.researcherId)),
        part
      )
      .flatMap { case (_, (xs, ms, as)) =>
        xs.filterNot(x => as.exists(_ == x.researcherId) && ms.exists(m => linkedTo(x, m)))
          .map(x => s"${x.edgeId}|mapping")
      }
    val notAccepted = edges
      .map(x => (x.joinLinkId.getOrElse(""), x))
      .leftOuterJoin(accepted, part)
      .flatMap { case (_, (x, ds)) =>
        if (ds.contains(x.joinDecisionIds)) None else Some(s"${x.edgeId}|decisions")
      }
    val notCarried = byMention
      .cogroup(mentions.map(m => (m.mentionId, m)), positions, part)
      .flatMap { case (_, (xs, ms, ps)) =>
        xs.filterNot { x =>
          val carried = for {
            s <- x.source
            a <- x.sourceAuthorId
          } yield (ids: Map[String, String]) => ids.get(s.id).contains(a)
          carried.exists(has =>
            ms.exists(m => linkedTo(x, m) && ps.exists((w, ids) => w == m.workId && has(ids)))
          )
        }.map(x => s"${x.edgeId}|authorId")
      }
    notInGraph.union(notAccepted).union(notCarried)
  }

  def run(r: PipelineResult, hadoop: HadoopRunInput): LoaderEdges = {
    val ctx = r.ctx
    val ledger = r.ledger
    val in = r.inputs
    val t = r.tables
    val sc = in.selectedWorks.sparkContext
    val part = ctx.partitioner
    val rule = SparkVersions.LoaderEdgesRule
    val policy = ctx.graphPolicyVersion
    val drops = ctx.drops
    val linksPath = hadoop.exportDir(WorkTopicLinks)
    val enrichmentPath = hadoop.exportDir(Enrichment)
    val swPath = in.paths(HadoopRunInput.SelectedWorks)
    val apPath = in.paths(HadoopRunInput.AuthorPapers)
    val ilPath = in.paths("identity-links")
    val decisionsPath = in.paths("decisions")
    val institutionsPath = in.paths(HadoopRunInput.Institutions)
    def lines(stream: String) =
      Inputs.jsonRecords(
        sc,
        Inputs.partFiles(sc, hadoop.exportDir(stream)),
        hadoop.format,
        ctx.settings.partitions.graph
      )
    val linksRead = Parsed.split(
      Inputs.parse(
        drops,
        Job,
        WorkTopicLinks,
        linksPath,
        lines(WorkTopicLinks),
        s => Contracts.read[WorkTopicLink](s)
      )
    )
    val enrichmentRead = Parsed.split(
      Inputs.parse(
        drops,
        Job,
        Enrichment,
        enrichmentPath,
        lines(Enrichment),
        s => Contracts.read[AuthorEnrichment](s)
      )
    )

    // ---- HAS_TOPIC ------------------------------------------------------------------------------
    val links = linksRead.records.persist(StorageLevel.MEMORY_AND_DISK)
    val derivedSource = links
      .filter(_.provenance.sourceDataset == SourceType.DERIVED)
      .map(l =>
        drops.integrity(
          Job,
          "HAS_TOPIC_SOURCE_DERIVED",
          "work-topic-link",
          s"${l.workId}|${l.topicId}",
          "a work-topic link must carry its source dataset, not derived",
          linksPath
        )
      )
    // endpoint check and representative work (shuffle: work ID), then topic check (topic ID)
    val byWork = links
      .filter(_.provenance.sourceDataset != SourceType.DERIVED)
      .map(l => (l.workId, l))
      .leftOuterJoin(t.workResolution.map(w => (w.workId, w.representativeWorkId)), part)
    val workMissing = byWork.flatMap { case (_, (l, rep)) =>
      if (rep.isEmpty)
        Some(
          drops.policy(
            Job,
            "HAS_TOPIC_WORK_NOT_EXPORTED",
            "work-topic-link",
            s"${l.workId}|${l.topicId}",
            s"work ${l.workId} is not an exported Work node (not a selected work of the run)",
            linksPath
          )
        )
      else None
    }
    // (original work ID, the link on its representative work)
    val byTopic = byWork
      .flatMap { case (_, (l, rep)) => rep.map(w => (l.topicId, (l.workId, l.copy(workId = w)))) }
      .leftOuterJoin(t.topics.map(x => (x.topicId, ())), part)
    val topicMissing = byTopic.flatMap { case (_, ((original, l), ok)) =>
      if (ok.isEmpty)
        Some(
          drops.integrity(
            Job,
            "HAS_TOPIC_TOPIC_NOT_EXPORTED",
            "work-topic-link",
            s"$original|${l.topicId}",
            s"topic ${l.topicId} is not an exported Topic node",
            linksPath
          )
        )
      else None
    }
    // de-duplication by HAS_TOPIC :ID (shuffle: edge ID); value ((moved, JSON), link, original)
    val withIds = byTopic
      .flatMap { case (_, ((original, l), ok)) =>
        if (ok.isEmpty) None
        else
          Some(
            StableIds
              .hasTopicEdgeId(l.workId, l.topicId, l.provenance.sourceDataset, policy)
              .fold(
                v =>
                  Left(
                    drops.integrity(
                      Job,
                      "HAS_TOPIC_ID_INVALID",
                      "work-topic-link",
                      s"$original|${l.topicId}",
                      s"${v.path}: ${v.message}",
                      linksPath
                    )
                  ),
                id => Right((id, ((original != l.workId, json(l)), l, original)))
              )
          )
      }
      .persist(StorageLevel.MEMORY_AND_DISK)
    val idFailures = withIds.flatMap(_.left.toOption)
    val byEdge = withIds
      .flatMap(_.toOption)
      .groupByKey(part)
      .persist(StorageLevel.MEMORY_AND_DISK)
    // (link, moved)
    val exportedTagged = byEdge
      .map((_, xs) => xs.minBy(_._1))
      .map((key, l, _) => (l, key._1))
      .persist(StorageLevel.MEMORY_AND_DISK)
    val exportedLinks = exportedTagged.map(_._1).persist(StorageLevel.MEMORY_AND_DISK)
    // (drop row, moved)
    val duplicateTagged = byEdge
      .flatMap { (id, xs) =>
        val sorted = xs.toVector.sortBy(_._1)
        val same = sorted.map(_._1._2).distinct.size == 1
        sorted.tail.map { (key, l, original) =>
          val moved =
            if (key._1) s"; this copy moved from $original to the representative work ${l.workId}"
            else ""
          (
            drops.integrity(
              Job,
              "DUPLICATE_WORK_TOPIC_LINK",
              "work-topic-link",
              s"$original|${l.topicId}|${l.provenance.sourceDataset.id}",
              s"${sorted.size} links share HAS_TOPIC :ID $id (" +
                (if (same) "identical copies"
                 else
                   "differing content; a link on its own work, then the smallest JSON, is kept") +
                s")$moved",
              linksPath
            ),
            key._1
          )
        }
      }
      .persist(StorageLevel.MEMORY_AND_DISK)
    val duplicateLinks = duplicateTagged.map(_._1)

    // ---- AFFILIATED_WITH: enrichment authors ---------------------------------------------------
    // one record per (source, sourceAuthorId) (shuffle: author key)
    val enrichmentGrouped = enrichmentRead.records
      .map(e => (authorKey(e.source, e.sourceAuthorId), (json(e), e)))
      .groupByKey(part)
      .persist(StorageLevel.MEMORY_AND_DISK)
    val enrichments = enrichmentGrouped
      .map((k, xs) => (k, xs.minBy(_._1)._2))
      .persist(StorageLevel.MEMORY_AND_DISK)
    val duplicateEnrichments = enrichmentGrouped.flatMap { (k, xs) =>
      val sorted = xs.toVector.sortBy(_._1)
      sorted.tail.map(_ =>
        drops.integrity(
          Job,
          "DUPLICATE_ENRICHMENT_KEY",
          "author-enrichment",
          k,
          s"${sorted.size} enrichment records share the key; the smallest JSON is kept",
          enrichmentPath
        )
      )
    }
    val researcherNodes = t.researchers.map(x => (x.researcherId, ()))

    // rule 1: the canonical ID is the source author ID (shuffle: researcher ID)
    val viaCanonical = enrichments
      .flatMap((k, e) =>
        AffiliationEdge.canonicalResearcherId(e.source, e.sourceAuthorId).map(id => (id, k))
      )
      .join(researcherNodes, part)
      .map { case (id, (k, _)) => (k, JoinCandidate(id, None)) }

    // rule 2: graph positions carrying an enrichment author ID (shuffle: author key), their job 1
    // state and AUTHORED rows (shuffle: mention ID), the ACCEPTED decisions of their link (link ID;
    // job 1's own definition, recomputed here) and the target node's status (researcher ID)
    val acceptedByLink = AcceptedLinks.perLink(in.identityLinks, in.decisions, part)
    val carried = t.works
      .flatMap(w =>
        w.authors.flatMap(a =>
          a.externalIds.toVector.map((ns, v) => (s"$ns/$v", (a.mentionId, w.workId)))
        )
      )
      .join(enrichments.mapValues(_ => ()), part)
      .map { case (k, ((mention, work), _)) => (mention, (k, work)) }
    val mentionOutcomes = carried
      .cogroup(
        t.mentions.map(m => (m.mentionId, m)),
        t.authored.map(a => (a.mentionId, (a.workId, a.researcherId))),
        part
      )
      .flatMap { case (mention, (ks, ms, as)) =>
        ks.map { (k, work) =>
          val m = ms.find(_.workId == work)
          val authoredTo = as.filter(_._1 == work).map(_._2).toVector.sorted
          // "\u0000..." is never a link or researcher ID; it spreads the keys
          (m.flatMap(_.linkId).getOrElse("\u0000" + mention), (k, mention, m, authoredTo))
        }
      }
      .leftOuterJoin(acceptedByLink, part)
      .map { case (_, ((k, mention, m, authoredTo), accepted)) =>
        (m.flatMap(_.nodeId).getOrElse("\u0000" + mention), (k, m, authoredTo, accepted))
      }
      .leftOuterJoin(t.resolutions.map(x => (x.researcherId, x.status)), part)
      .map { case (_, ((k, m, authoredTo, accepted), status)) =>
        (
          k,
          m.fold[Either[String, GraphMapping]](Left(NoGraphNode))(
            graphMapping(_, authoredTo, accepted, status)
          )
        )
      }
      .persist(StorageLevel.MEMORY_AND_DISK)
    val viaMentions = mentionOutcomes.flatMap((k, o) =>
      o.toOption.map(g => (k, JoinCandidate(g.researcherId, Some(g))))
    )
    // candidates per author (shuffle: author key)
    val authorOutcome = enrichments
      .leftOuterJoin(viaCanonical.union(viaMentions).groupByKey(part), part)
      .map { case (k, (e, cs)) => (k, e, chooseJoin(cs.map(_.toVector).getOrElse(Vector.empty))) }
      .persist(StorageLevel.MEMORY_AND_DISK)
    val authorDrops = authorOutcome.flatMap((k, _, o) =>
      o.left.toOption.map((reason, detail) =>
        drops.policy(Job, reason, "author-enrichment", k, detail, enrichmentPath)
      )
    )
    val joined = authorOutcome
      .flatMap((_, e, o) => o.toOption.map(j => (e, j)))
      .persist(StorageLevel.MEMORY_AND_DISK)

    // ---- institution endpoints (shuffles: institution reference, then edge key) ----------------
    val enrichmentRefs = joined.flatMap { (e, j) =>
      val history = e.affiliations.map(a => a.institutionId -> a.years).toMap
      (e.affiliations.map(_.institutionId) ++ e.institutionIds).distinct.map(i =>
        (
          i,
          AffiliationRef(
            j.researcherId,
            AffiliationBasis.AUTHOR_ENRICHMENT,
            Some(e.source),
            Some(e.sourceAuthorId),
            history.contains(i),
            history.getOrElse(i, Vector.empty),
            e.institutionIds.contains(i),
            enrichmentPath,
            Some(j)
          )
        )
      )
    }
    val researcherRefs = t.researchers.flatMap(x =>
      x.affiliationIds.distinct.map(i =>
        (
          i,
          AffiliationRef(
            x.researcherId,
            AffiliationBasis.RESEARCHER_RECORD,
            None,
            None,
            false,
            Vector.empty,
            false,
            ilPath,
            None
          )
        )
      )
    )
    val refs = enrichmentRefs.union(researcherRefs).persist(StorageLevel.MEMORY_AND_DISK)
    val institutionIds = t.institutions.map(i => (i.institutionId, i.institutionId))
    val external = t.institutions
      .flatMap(i => i.externalIds.toVector.map((ns, v) => (s"$ns:$v", i.institutionId)))
      .distinct(part.numPartitions)
      .groupByKey(part)
      .mapValues(_.toVector.distinct.sorted)
    val resolved = refs
      .leftOuterJoin(institutionIds, part)
      .map { case (i, (ref, direct)) => (i, (ref, direct)) }
      .leftOuterJoin(external, part)
      .map { case (i, ((ref, direct), ext)) =>
        val target: Either[(String, String), (String, String)] = direct match {
          case Some(id) => Right((id, "direct"))
          case None     =>
            ext.getOrElse(Vector.empty) match {
              case Vector(id) => Right((id, "externalId"))
              case Vector()   =>
                Left(("AFFILIATION_INSTITUTION_UNMATCHED", "no exported institution"))
              case ids =>
                Left(
                  (
                    "AFFILIATION_INSTITUTION_AMBIGUOUS",
                    s"${ids.size} exported institutions list it: ${ids.mkString(", ")}"
                  )
                )
            }
        }
        (i, ref, target)
      }
      .persist(StorageLevel.MEMORY_AND_DISK)
    def pointerOf(ref: AffiliationRef): String =
      AffiliationEdge
        .sourceEvidenceKey(ref.basis, ref.researcherId, ref.source, ref.sourceAuthorId)
        .getOrElse(s"researcher/${ref.researcherId}")
    val institutionDrops = resolved.flatMap { (i, ref, target) =>
      target.left.toOption.map((reason, detail) =>
        drops.policy(
          Job,
          reason,
          "affiliation",
          s"${pointerOf(ref)}|$i",
          s"institution $i of ${ref.researcherId}: $detail",
          s"${ref.sourceRef},$institutionsPath"
        )
      )
    }
    // what an AUTHOR_ENRICHMENT edge rests on: the enrichment, job 1's mappings (selected works,
    // author papers, identity links, decisions) and the institutions
    val inputPath = s"$enrichmentPath,$swPath,$apPath,$ilPath,$decisionsPath,$institutionsPath"
    val built = resolved
      .flatMap { (_, ref, target) =>
        target.toOption.map((id, _) => ((ref.researcherId, id, pointerOf(ref)), ref))
      }
      .reduceByKey(
        part,
        // one pointer is one asserting record, so both sides carry the same join
        (a, b) =>
          a.copy(
            inHistory = a.inHistory || b.inHistory,
            years = (a.years ++ b.years).distinct.sorted,
            lastKnown = a.lastKnown || b.lastKnown
          )
      )
      .map { case ((rid, inst, pointer), ref) =>
        val mapping = ref.join.flatMap(_.mapping)
        val edge = StableIds.affiliatedWithEdgeId(rid, inst, pointer, policy).map { id =>
          AffiliationEdge(
            id,
            rid,
            inst,
            ref.basis,
            ref.source,
            ref.sourceAuthorId,
            ref.inHistory,
            ref.lastKnown,
            ref.years,
            policy,
            ctx.derivedProvenance(
              SchemaVersions.AffiliationEdge,
              pointer,
              if (ref.basis == AffiliationBasis.AUTHOR_ENRICHMENT) inputPath
              else s"$ilPath,$institutionsPath",
              rule
            ),
            researcherJoin = ref.join.map(_.basis.wire),
            joinMentionId = mapping.map(_.mentionId),
            joinLinkId = mapping.map(_.linkId),
            joinDecisionIds = mapping.map(_.decisionIds).getOrElse(Vector.empty)
          )
        }
        edge match {
          case Right(x) if AffiliationEdge.validator.validate(x).isEmpty => Right(x)
          case Right(x)                                                  =>
            Left(
              drops.integrity(
                Job,
                "AFFILIATION_EDGE_INVALID",
                "affiliation",
                s"$pointer|$inst",
                Drops.describe(AffiliationEdge.validator.validate(x)),
                inputPath
              )
            )
          case Left(v) =>
            Left(
              drops.integrity(
                Job,
                "AFFILIATION_EDGE_INVALID",
                "affiliation",
                s"$pointer|$inst",
                s"${v.path}: ${v.message}",
                inputPath
              )
            )
        }
      }
      .persist(StorageLevel.MEMORY_AND_DISK)
    val affiliationEdges = built.flatMap(_.toOption).persist(StorageLevel.MEMORY_AND_DISK)
    val invalidEdges = built.flatMap(_.left.toOption)

    val dropped = sc
      .union(
        Seq(
          linksRead.rejects,
          enrichmentRead.rejects,
          derivedSource,
          workMissing,
          topicMissing,
          idFailures,
          duplicateLinks,
          duplicateEnrichments,
          authorDrops,
          institutionDrops,
          invalidEdges
        )
      )
      .persist(StorageLevel.MEMORY_AND_DISK)

    // ---- counters and invariants (bounded driver actions) -------------------------------------
    val nLinks = ledger.count(Job, links, "work-topic links read")
    val nEnrichment = ledger.count(Job, enrichmentRead.records, "author enrichments read")
    val nRejected =
      ledger.count(Job, linksRead.rejects.union(enrichmentRead.rejects), "input lines rejected")
    ledger.counter(Job, s"records/$WorkTopicLinks", nLinks)
    ledger.counter(Job, s"records/$Enrichment", nEnrichment)
    ledger.input(Job, nLinks + nEnrichment + nRejected)
    val nExportedLinks = ledger.count(Job, exportedLinks, "HAS_TOPIC links exported")
    ledger.counter(Job, "hasTopic", nExportedLinks)
    ledger.counter(
      Job,
      "hasTopic/moved",
      ledger.count(
        Job,
        withIds.flatMap(_.toOption).filter(_._2._1._1),
        "links moved to the representative work of a merged work"
      )
    )
    ledger.counter(
      Job,
      "hasTopic/movedExported",
      ledger.count(Job, exportedTagged.filter(_._2), "moved links exported")
    )
    ledger.counter(
      Job,
      "hasTopic/movedDuplicates",
      ledger.count(Job, duplicateTagged.filter(_._2), "moved links dropped as duplicates")
    )
    ledger.counter(
      Job,
      "enrichmentAuthors",
      ledger.count(Job, enrichments, "distinct enrichment authors")
    )
    ledger.counter(
      Job,
      "authorMentions",
      ledger.count(Job, mentionOutcomes, "graph positions carrying an enrichment author ID")
    )
    ledger
      .countByKey(
        Job,
        mentionOutcomes.map((_, o) => s"authorMentions/${o.fold(identity, _ => Mapped)}"),
        "graph positions carrying an enrichment author ID, by mapping outcome"
      )
      .foreach((k, n) => ledger.counter(Job, k, n))
    ledger
      .countByKey(
        Job,
        joined.map((_, j) => s"authorsJoined/${j.rules}"),
        "joined enrichment authors by the rules that reach their researcher"
      )
      .foreach((k, n) => ledger.counter(Job, k, n))
    ledger
      .countByKey(
        Job,
        joined.map((_, j) => s"authorsJoined/basis/${j.basis.wire}"),
        "joined enrichment authors by recorded join basis"
      )
      .foreach((k, n) => ledger.counter(Job, k, n))
    ledger.counter(
      Job,
      "authorsJoined",
      ledger.count(Job, joined, "enrichment authors joined to exactly one researcher")
    )
    ledger.counter(
      Job,
      "institutionReferences",
      ledger.count(Job, refs, "institution references of joined authors and researcher records")
    )
    ledger
      .countByKey(
        Job,
        resolved.map((_, _, target) =>
          target.fold((reason, _) => s"institutions/$reason", (_, how) => s"institutions/$how")
        ),
        "institution references by outcome"
      )
      .foreach((k, n) => ledger.counter(Job, k, n))
    val nEdges = ledger.count(Job, affiliationEdges, "AFFILIATED_WITH edges")
    ledger.counter(Job, "affiliatedWith", nEdges)
    ledger
      .countByKey(
        Job,
        affiliationEdges.map(x => s"affiliatedWith/${x.basis}"),
        "AFFILIATED_WITH edges by basis"
      )
      .foreach((k, n) => ledger.counter(Job, k, n))
    ledger
      .countByKey(
        Job,
        affiliationEdges.map(x => s"affiliatedWith/join/${x.researcherJoin.getOrElse("NONE")}"),
        "AFFILIATED_WITH edges by join basis"
      )
      .foreach((k, n) => ledger.counter(Job, k, n))
    ledger.output(Job, nExportedLinks + nEdges)
    ledger.drops(Job, dropped, "job 12 dropped rows by reason")
    ledger.invariant(
      Job,
      "one exported work-topic link per HAS_TOPIC :ID",
      exportedLinks
        .flatMap(l =>
          StableIds.hasTopicEdgeId(l.workId, l.topicId, l.provenance.sourceDataset, policy).toOption
        )
        .map((_, 1L))
        .reduceByKey(part, _ + _)
        .filter(_._2 > 1)
        .map(_._1)
    )
    ledger.invariant(
      Job,
      "HAS_TOPIC work is the representative record of its work",
      exportedLinks
        .map(l => (l.workId, s"${l.workId}|${l.topicId}"))
        .leftOuterJoin(t.workResolution.map(w => (w.workId, w.included)), part)
        .flatMap { case (_, (k, included)) => if (included.contains(true)) None else Some(k) }
    )
    ledger.invariant(
      Job,
      "one AFFILIATED_WITH edge per edge ID",
      affiliationEdges
        .map(x => (x.edgeId, 1L))
        .reduceByKey(part, _ + _)
        .filter(_._2 > 1)
        .map(_._1)
    )
    ledger.invariant(
      Job,
      "AFFILIATED_WITH points to an exported researcher and institution",
      affiliationEdges
        .map(x => (x.researcherId, x.edgeId))
        .leftOuterJoin(researcherNodes, part)
        .flatMap { case (_, (id, ok)) => if (ok.isEmpty) Some(id) else None }
        .union(
          affiliationEdges
            .map(x => (x.institutionId, x.edgeId))
            .leftOuterJoin(t.institutions.map(i => (i.institutionId, ())), part)
            .flatMap { case (_, (id, ok)) => if (ok.isEmpty) Some(id) else None }
        )
    )
    ledger.invariant(
      Job,
      "AFFILIATED_WITH AUTHOR_ENRICHMENT edge records its join basis",
      affiliationEdges
        .filter(x => x.basis == AffiliationBasis.AUTHOR_ENRICHMENT && x.join.isEmpty)
        .map(_.edgeId)
    )
    // Cross-check of every MENTION_MAPPING edge against the graph (review round 5 finding 3):
    // joinMentionId has an AUTHORED row from the edge's researcher (the CSV :START_ID) and job 1
    // mapped that mention, LINKED, to that researcher through joinLinkId (shuffle: mention ID);
    // joinDecisionIds are exactly the ACCEPTED decisions of the run behind joinLinkId (shuffle:
    // link ID); and that mention's Work position (the works table, keyed by mention and work as
    // rule 2 keys it) carries externalIds(source) == sourceAuthorId (shuffle: mention ID;
    // P7-WO-02b). One violation key per failing edge and side.
    val mappingEdges = affiliationEdges
      .filter(_.join.contains(ResearcherJoin.MENTION_MAPPING))
      .persist(StorageLevel.MEMORY_AND_DISK)
    ledger.counter(
      Job,
      "affiliatedWith/mentionMappingChecked",
      ledger.count(Job, mappingEdges, "MENTION_MAPPING edges cross-checked against job 1")
    )
    ledger.invariant(
      Job,
      MentionMappingInvariant,
      mentionMappingViolations(
        mappingEdges,
        t.mentions,
        t.authored,
        acceptedByLink,
        authorPositions(t.works),
        part
      )
    )
    LoaderEdges(
      exportedLinks,
      affiliationEdges,
      dropped,
      Map(WorkTopicLinks -> linksPath, Enrichment -> enrichmentPath)
    )
  }
}
