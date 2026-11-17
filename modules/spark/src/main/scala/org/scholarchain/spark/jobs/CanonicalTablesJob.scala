package org.scholarchain.spark.jobs

import org.apache.spark.rdd.RDD
import org.apache.spark.storage.StorageLevel
import org.scholarchain.core.*
import org.scholarchain.spark.*

/** One author position of one selected work and what resolution made of it (Spark-internal row).
  *
  * @param provisionalId
  *   the Hadoop pre-resolution researcher ID `StableIds.identityId(mentionId)`, as in
  *   `author-papers` and `pair-candidates`
  * @param resolverMemberId
  *   the resolver's member ID of this position (`Keys.resolverMentionId`)
  * @param rawNodeId
  *   the researcher node the canonical link gives, before the integrity checks (used to recognise a
  *   resolution self-pair)
  * @param nodeId
  *   the accepted researcher node: present only when the mapping passed every check and the
  *   position has its `AUTHORED` row
  * @param status
  *   resolution status of the position (the node's status when it is accepted)
  * @param rejectReason
  *   why the position has no node, when it has none
  * @param linkIssue
  *   why the position's identity link was not used although the position keeps its node (repair
  *   R3): `MULTIPLE_IDENTITY_LINKS`, `LINK_SOURCE_REF_MISMATCH`, `LINK_POLICY_MISMATCH` or
  *   `LINKED_WITHOUT_ACCEPTED_DECISION`; since repair R8 also the rejected MAPPINGS
  *   `SAME_RECORD_POSITIONS_ONE_RESEARCHER` (F1) and `NODE_ID_COLLISION`. The position stays its
  *   provisional singleton, labelled UNLINKED, and an INTEGRITY drop row names the issue
  * @param rejectedNodeId
  *   for a rejected mapping (F1 or node-ID collision), the canonical researcher ID the link would
  *   have given (repair R8); recorded in the INTEGRITY row, never used as a node
  * @param linkUncertaintyAssessed
  *   (P11-REPAIR-12) `CanonicalLink.uncertaintyAssessed` of the LINKED identity link this position
  *   is merged through (`canonical-link-v2`); false for every other position, including every
  *   demotion (`MentionState.unlinked`)
  * @param linkRejectedPairDecisionIds
  *   (P11-REPAIR-12) `CanonicalLink.rejectedPairDecisionIds` of that link: the REJECTED decisions
  *   of its `CLUSTER_CONTAINS_REJECTED_PAIR` entries (empty when not flagged, and for every
  *   position that is not merged through a LINKED link: a demoted position carries no flag)
  */
final case class MentionState(
    mentionId: String,
    workId: String,
    ordinal: Int,
    teamSize: Int,
    year: Option[Int],
    provisionalId: String,
    resolverMemberId: Option[String],
    rawNodeId: Option[String],
    nodeId: Option[String],
    status: Option[ResearcherResolutionStatus],
    linkId: Option[String],
    decisionIds: Vector[String],
    rejectReason: Option[String],
    rawName: String,
    normalizedName: String,
    linkIssue: Option[String] = None,
    rejectedNodeId: Option[String] = None,
    linkUncertaintyAssessed: Boolean = false,
    linkRejectedPairDecisionIds: Vector[String] = Vector.empty
) {

  /** This position with the merge uncertainty of the LINKED link it is merged through. */
  def withLink(l: CanonicalLink): MentionState =
    copy(
      linkUncertaintyAssessed = l.uncertaintyAssessed,
      linkRejectedPairDecisionIds = l.rejectedPairDecisionIds
    )
}

object MentionState {
  given rw: ScholarPickler.ReadWriter[MentionState] = ScholarPickler.macroRW

  /** The position as its provisional singleton (UNLINKED), with the link issue recorded. A demoted
    * position carries no merge flag.
    */
  def unlinked(m: MentionState, linkId: Option[String], issue: String): MentionState =
    m.copy(
      rawNodeId = Some(m.provisionalId),
      status = Some(ResearcherResolutionStatus.UNLINKED),
      linkId = linkId,
      decisionIds = Vector.empty,
      linkIssue = Some(issue),
      linkUncertaintyAssessed = false,
      linkRejectedPairDecisionIds = Vector.empty
    )

  /** `ResearcherResolution.rejectedPairDecisionIds` of a LINKED node from its positions: the rule
    * of `ResearcherResolution.rejectedPairDecisionIdsOf` over the positions' links (each position
    * of a LINKED node is merged through exactly one link, the one in `linkId`), applied to the two
    * values each position keeps:
    *   - some link flagged: `Some(union of the REJECTED decision IDs, distinct, ascending)`;
    *   - no flag and every link assessed (`canonical-link-v2`): `Some(empty)`;
    *   - otherwise (no position, or a `canonical-link-v1` link): `None`, not assessed.
    *
    * Never call it for a non-LINKED node: that node carries `None`.
    */
  def mergeUncertaintyOf(ms: Iterable[MentionState]): Option[Vector[String]] = {
    val xs = ms.iterator.toVector
    val flagged = xs.flatMap(_.linkRejectedPairDecisionIds).distinct.sorted
    if (flagged.nonEmpty) Some(flagged)
    else if (xs.nonEmpty && xs.forall(_.linkUncertaintyAssessed)) Some(Vector.empty)
    else None
  }
}

/** One mention ID's result in the AUTHORED step of job 1 (Spark-internal). */
final case class AuthoredOutcome(
    dropped: Vector[DropRecord],
    state: Option[MentionState],
    authorship: Option[AuthorshipRecord]
)

/** Outputs of job 1. Every `AUTHORED` row points to an existing researcher and work row. */
final case class CanonicalTables(
    works: RDD[WorkRecord],
    workResolution: RDD[WorkResolutionRecord],
    researchers: RDD[CanonicalResearcher],
    resolutions: RDD[ResearcherResolution],
    authored: RDD[AuthorshipRecord],
    mentions: RDD[MentionState],
    venues: RDD[Venue],
    topics: RDD[Topic],
    institutions: RDD[Institution],
    publishedIn: RDD[(String, String)],
    dropped: RDD[DropRecord]
)

/** Job 1: canonical researcher and authorship builder.
  *
  * Identity rules (Phase 6 work order, not negotiable):
  *   - a position maps to a canonical researcher ONLY through a `LINKED` `RESEARCHER_IDENTITY`
  *     canonical link that is backed by at least one ACCEPTED decision of the run; nothing is
  *     re-clustered or re-decided;
  *   - every other position stays the singleton node `StableIds.identityId(mentionId)` (the Hadoop
  *     provisional ID), labelled `UNLINKED`, `UNRESOLVED` or `CONFLICT`;
  *   - two positions of one record that would map to one researcher: the MAPPING is rejected (human
  *     decision F1), never consolidated. Since repair R8 each such position keeps its provisional
  *     singleton (UNLINKED) with its `AUTHORED` row and its pairs with OTHER positions, and each is
  *     an `INTEGRITY` row `SAME_RECORD_POSITIONS_ONE_RESEARCHER`. The mutual pairs of one group are
  *     resolution self-pairs, dropped and counted by job 2 (`POLICY/RESOLUTION_SELF_PAIR`, repair
  *     R11). A LINKED canonical ID equal to a singleton's node ID is rejected the same way
  *     (`NODE_ID_COLLISION`; a pair of a rejected position with that singleton on one record is a
  *     resolution self-pair too);
  *   - one record per work ID comes from `selected-works`; the all-source `works` stream is only
  *     checked by the key (work ID, source, source record ID).
  */
object CanonicalTablesJob {

  val Job = "canonical-tables"

  def run(ctx: RunContext, in: AnalyticsInputs, ledger: Ledger): CanonicalTables = {
    val part = ctx.partitioner
    val rule = SparkVersions.CanonicalTablesRule
    val swPath = in.paths(HadoopRunInput.SelectedWorks)
    val apPath = in.paths(HadoopRunInput.AuthorPapers)
    val ilPath = in.paths("identity-links")
    val wlPath = in.paths("work-links")
    val authoredInput = s"$apPath,$ilPath"
    val identityPolicy = ctx.identityPolicyVersion

    // ---- works: one record per work ID (shuffle: work ID) -----------------------------------
    val swGrouped = in.selectedWorks.map(w => (w.workId, w)).groupByKey(part)
    val works = swGrouped
      .flatMap((_, ws) => if (ws.size == 1) ws.headOption else None)
      .persist(StorageLevel.MEMORY_AND_DISK)
    val duplicateWorks = swGrouped.flatMap { (id, ws) =>
      if (ws.size > 1)
        ws.map(w =>
          ctx.drops.integrity(
            Job,
            "DUPLICATE_SELECTED_WORK_ID",
            "work",
            id,
            s"${ws.size} selected-works records share the work ID; all are rejected",
            swPath
          )
        )
      else Nil
    }

    // Endpoint check against the all-source stream, keyed by (work ID, source, source record ID).
    val allSourceKeys =
      in.allSourceWorks
        .map(w => ((w.workId, w.source.id, w.sourceRecordId), ()))
        .distinct(part.numPartitions)
    val selectedNotInAllSource = works
      .map(w => ((w.workId, w.source.id, w.sourceRecordId), ()))
      .subtractByKey(allSourceKeys, part)
      .map((k, _) => k._1)

    // ---- accepted decisions and the links they back (shuffle: decision ID, then link ID) ------
    // One definition, shared with job 12 (`AcceptedLinks.perLink`).
    def acceptedPerLink(links: RDD[CanonicalLink]): RDD[(String, Vector[String])] =
      AcceptedLinks.perLink(links, in.decisions, part)

    // ---- work identity (shuffle: resolver member key, then canonical work ID) ----------------
    val workLinksByMember = in.workLinks
      .map(l => (l.linkId, l))
      .leftOuterJoin(acceptedPerLink(in.workLinks), part)
      .map { case (_, (l, ds)) => (l.memberId, (l, ds.getOrElse(Vector.empty))) }
      .groupByKey(part)
    val workPre = works
      .map(w => (Keys.resolverWorkMemberId(w).getOrElse("\u0000" + w.workId), w))
      .leftOuterJoin(workLinksByMember, part)
      .map { case (_, (w, links)) =>
        val ls = links.map(_.toVector).getOrElse(Vector.empty)
        val (canonical, link, reject) =
          if (ls.size > 1)
            (
              w.workId,
              None,
              Some(
                ctx.drops.integrity(
                  Job,
                  "MULTIPLE_WORK_LINKS",
                  "work",
                  w.workId,
                  s"${ls.size} WORK links for one record",
                  wlPath
                )
              )
            )
          else
            ls.headOption match {
              case Some((l, ds)) if l.linkStatus == LinkStatus.LINKED && ds.isEmpty =>
                (
                  w.workId,
                  Some(l),
                  Some(
                    ctx.drops.integrity(
                      Job,
                      "LINKED_WITHOUT_ACCEPTED_DECISION",
                      "work-link",
                      l.linkId,
                      "LINKED WORK link has no ACCEPTED decision in the run; the record keeps its own work ID",
                      wlPath
                    )
                  )
                )
              case Some((l, _)) if l.linkStatus == LinkStatus.LINKED =>
                (l.canonicalId, Some(l), None)
              case Some((l, _)) => (w.workId, Some(l), None)
              case None         => (w.workId, None, None)
            }
        (w, canonical, link, reject)
      }
      .persist(StorageLevel.MEMORY_AND_DISK)
    val workLinkRejects = workPre.flatMap(_._4)
    val workResolution = workPre
      .map { case (w, canonical, link, _) => (canonical, (w, link)) }
      .groupByKey(part)
      .flatMap { (canonical, members) =>
        val ms = members.toVector
        val rep = ms.map(_._1).sortBy(w => (-w.authors.size, w.workId)).head
        ms.map { (w, link) =>
          WorkResolutionRecord(
            w.workId,
            w.source,
            w.sourceRecordId,
            w.year,
            w.authors.size,
            canonical,
            link.map(_.linkId),
            link.map(_.linkStatus),
            w.workId == rep.workId,
            rep.workId,
            ctx.derivedProvenance(SchemaVersions.WorkResolutionRecord, w.workId, wlPath, rule)
          )
        }
      }
      .persist(StorageLevel.MEMORY_AND_DISK)
    val excludedRecords = workResolution
      .filter(!_.included)
      .map(r =>
        ctx.drops.policy(
          Job,
          "MERGED_WORK_NON_REPRESENTATIVE_RECORD",
          "work",
          r.workId,
          s"canonical work ${r.canonicalWorkId} is represented by ${r.representativeWorkId}",
          wlPath
        )
      )

    // ---- positions of every selected record (shuffle: work ID) ------------------------------
    val positions = works
      .map(w => (w.workId, w))
      .join(workResolution.map(r => (r.workId, r.included)), part)
      .flatMap { case (_, (w, included)) =>
        w.authors.map { a =>
          val provisional = StableIds.identityId(a.mentionId).toOption.getOrElse("")
          (
            MentionState(
              a.mentionId,
              w.workId,
              a.ordinal,
              w.authors.size,
              w.year,
              provisional,
              Keys.resolverMentionId(w, a.ordinal),
              None,
              None,
              None,
              None,
              Vector.empty,
              if (included) None else Some("MERGED_WORK_NON_REPRESENTATIVE_RECORD"),
              a.rawName,
              a.normalizedName
            ),
            Keys.sourceQualifiedRef(w, a.ordinal)
          )
        }
      }

    // ---- identity links per resolver member (shuffle: link ID, then member ID) ---------------
    val identityByMember = in.identityLinks
      .map(l => (l.linkId, l))
      .leftOuterJoin(acceptedPerLink(in.identityLinks), part)
      .map { case (_, (l, ds)) => (l.memberId, (l, ds.getOrElse(Vector.empty))) }
      .groupByKey(part)

    val withKey = positions.map { (m, ref) =>
      (m.resolverMemberId.getOrElse("\u0000" + m.mentionId), (m, ref))
    }
    val mapped = withKey
      .leftOuterJoin(identityByMember, part)
      .map { case (_, ((m, ref), links)) =>
        val ls = links.map(_.toVector).getOrElse(Vector.empty)
        if (m.rejectReason.isDefined) m
        else if (ls.size > 1) MentionState.unlinked(m, None, "MULTIPLE_IDENTITY_LINKS")
        else
          ls.headOption match {
            case None =>
              m.copy(
                rawNodeId = Some(m.provisionalId),
                status = Some(ResearcherResolutionStatus.UNLINKED)
              )
            case Some((l, _)) if !l.sourceQualifiedIds.contains(ref) =>
              MentionState.unlinked(m, Some(l.linkId), "LINK_SOURCE_REF_MISMATCH")
            case Some((l, _)) if l.policyVersion != identityPolicy =>
              MentionState.unlinked(m, Some(l.linkId), "LINK_POLICY_MISMATCH")
            case Some((l, ds)) if l.linkStatus == LinkStatus.LINKED =>
              if (ds.isEmpty)
                MentionState.unlinked(m, Some(l.linkId), "LINKED_WITHOUT_ACCEPTED_DECISION")
              else
                m.copy(
                  rawNodeId = Some(l.canonicalId),
                  status = Some(ResearcherResolutionStatus.LINKED),
                  linkId = Some(l.linkId),
                  decisionIds = ds
                ).withLink(l)
            case Some((l, _)) =>
              m.copy(
                rawNodeId = Some(m.provisionalId),
                status = Some(ResearcherResolutionStatus.fromLinkStatus(Some(l.linkStatus))),
                linkId = Some(l.linkId),
                decisionIds = l.decisionIds.distinct.sorted
              )
          }
      }
      .persist(StorageLevel.MEMORY_AND_DISK)

    // ---- F1: two positions of one record on one researcher (shuffle: (work ID, node ID)) ------
    // The mapping is rejected; each position keeps its provisional singleton (repair R8).
    def linked(m: MentionState) =
      m.rejectReason.isEmpty && m.status.contains(ResearcherResolutionStatus.LINKED)
    val f1Keys = mapped
      .filter(linked)
      .map(m => ((m.workId, m.rawNodeId.get), 1L))
      .reduceByKey(part, _ + _)
      .filter(_._2 > 1)
      .map((k, _) => (k, ()))
    // The mutual pairs of one F1 group are resolution self-pairs: job 2 drops and counts them
    // (POLICY/RESOLUTION_SELF_PAIR, human decision on review round 3 finding 2, option (b)).
    val f1Checked = mapped
      .map(m => ((m.workId, m.rawNodeId.getOrElse("")), m))
      .leftOuterJoin(f1Keys, part)
      .map { case (_, (m, f1)) =>
        if (f1.isDefined && linked(m))
          MentionState
            .unlinked(m, m.linkId, "SAME_RECORD_POSITIONS_ONE_RESEARCHER")
            .copy(rejectedNodeId = m.rawNodeId)
        else m
      }
      .persist(StorageLevel.MEMORY_AND_DISK)
    // ---- a LINKED canonical ID equal to a singleton node ID (shuffle: node ID) ----------------
    // Singletons after F1 (an F1 position's own provisional ID is a singleton node now).
    val singletonIds = f1Checked
      .filter(m => m.rejectReason.isEmpty && !m.status.contains(ResearcherResolutionStatus.LINKED))
      .map(m => (m.provisionalId, ()))
    val collidingLinked = f1Checked
      .filter(linked)
      .map(m => (m.rawNodeId.get, ()))
      .distinct(part.numPartitions)
      .join(singletonIds, part)
      .map((id, _) => (id, ()))
    val checked = f1Checked
      .map(m =>
        (
          if (m.status.contains(ResearcherResolutionStatus.LINKED)) m.rawNodeId.getOrElse("")
          else "\u0000" + m.mentionId, // never equal to a researcher ID; spreads the keys
          m
        )
      )
      .leftOuterJoin(collidingLinked, part)
      .map { case (_, (m, collision)) =>
        if (collision.isDefined && linked(m))
          MentionState
            .unlinked(m, m.linkId, "NODE_ID_COLLISION")
            .copy(rejectedNodeId = m.rawNodeId)
        else m
      }

    // ---- AUTHORED rows (shuffle: mention ID) ------------------------------------------------
    val authoredOutcome = in.authorPapers
      .map(a => (a.mentionId, a))
      .cogroup(checked.map(m => (m.mentionId, m)), part)
      .flatMap { (mentionId, sides) =>
        val (aps, ms) = (sides._1.toVector, sides._2.toVector)
        ms.headOption match {
          case None =>
            Vector(
              AuthoredOutcome(
                aps.map(a =>
                  ctx.drops.integrity(
                    Job,
                    "AUTHORSHIP_NOT_IN_SELECTED_WORKS",
                    "authorship",
                    s"$mentionId|${a.workId}",
                    "author-papers row has no position on a selected work",
                    apPath
                  )
                ),
                None,
                None
              )
            )
          case Some(m) =>
            val problem: Option[String] =
              if (aps.isEmpty) Some("POSITION_WITHOUT_AUTHORSHIP")
              else if (aps.size > 1) Some("DUPLICATE_AUTHORSHIP")
              else {
                val a = aps.head
                if (
                  a.workId != m.workId || a.authorOrdinal != m.ordinal || a.teamSize != m.teamSize ||
                  a.year != m.year || a.researcherId != m.provisionalId
                ) Some("AUTHORSHIP_INCONSISTENT_WITH_WORK")
                else None
              }
            val finalState = (m.rejectReason, problem) match {
              case (Some(_), _)    => m
              case (None, Some(p)) => m.copy(rejectReason = Some(p))
              case (None, None)    => m.copy(nodeId = m.rawNodeId)
            }
            val authorship =
              finalState.nodeId.map(node =>
                AuthorshipRecord(
                  m.mentionId,
                  m.workId,
                  node,
                  m.ordinal,
                  m.teamSize,
                  m.year,
                  0.0,
                  ctx.derivedProvenance(
                    SchemaVersions.AuthorshipRecord,
                    m.mentionId,
                    authoredInput,
                    rule
                  )
                )
              )
            Vector(AuthoredOutcome(Vector.empty, Some(finalState), authorship))
        }
      }
      .persist(StorageLevel.MEMORY_AND_DISK)
    val authorshipDangling = authoredOutcome.flatMap(_.dropped)
    val states = authoredOutcome.flatMap(_.state)
    val authoredRaw = authoredOutcome.flatMap(_.authorship)

    val authorshipReasons =
      Set(
        "POSITION_WITHOUT_AUTHORSHIP",
        "DUPLICATE_AUTHORSHIP",
        "AUTHORSHIP_INCONSISTENT_WITH_WORK"
      )
    val mentionRejects = states.flatMap { m =>
      // a link the run could not use: the position keeps its singleton node (repair R3)
      m.linkIssue.toVector.map(issue =>
        ctx.drops.integrity(
          Job,
          issue,
          "identity-link",
          m.mentionId,
          s"work ${m.workId} ordinal ${m.ordinal} link ${m.linkId.getOrElse("-")}" +
            m.rejectedNodeId.fold("")(id => s"; mapping to $id rejected") +
            "; the position is kept as its UNLINKED singleton node",
          ilPath
        )
      ) ++ m.rejectReason.map { reason =>
        if (reason == "MERGED_WORK_NON_REPRESENTATIVE_RECORD")
          ctx.drops.policy(Job, reason, "position", m.mentionId, s"work ${m.workId}", wlPath)
        else
          ctx.drops.integrity(
            Job,
            reason,
            "position",
            m.mentionId,
            s"work ${m.workId} ordinal ${m.ordinal} link ${m.linkId.getOrElse("-")}",
            if (authorshipReasons.contains(reason)) apPath else ilPath
          )
      }
    }

    // ---- researcher nodes (shuffle: researcher ID) ------------------------------------------
    val nodeGroups = states
      .filter(_.nodeId.isDefined)
      .map(m => (m.nodeId.get, m))
      .groupByKey(part)
    val nodeOutcome = nodeGroups
      .map { (id, group) =>
        val ms = group.toVector.sortBy(_.mentionId)
        val status = ms.head.status.get
        val names = ms.groupBy(_.normalizedName).toVector.sortBy((n, xs) => (-xs.size, n))
        val normalized = names.head._1
        val display = ms.filter(_.normalizedName == normalized).map(_.rawName).min
        val external = id.split(":", 2) match {
          case Array("orcid", v)    => Map("orcid" -> v)
          case Array("openalex", v) => Map("openalex" -> v)
          case Array("s2author", v) => Map("s2author" -> v)
          case _                    => Map.empty[String, String]
        }
        val prov = (schema: SchemaVersion) =>
          ctx.derivedProvenance(schema, id, ilPath, rule, Map("mentions" -> ms.size.toLong))
        val researcher = CanonicalResearcher(
          id,
          display,
          normalized,
          external,
          ms.map(_.rawName).distinct.sorted,
          Vector.empty,
          ms.map(_.mentionId),
          0.0,
          identityPolicy,
          prov(SchemaVersions.CanonicalResearcher)
        )
        // contract P11-REPAIR-10 C: None for a non-LINKED node (never a merge); for a LINKED node
        // the rule of ResearcherResolution.rejectedPairDecisionIdsOf over its positions' links
        val resolution = ResearcherResolution(
          id,
          status,
          ms.map(_.mentionId),
          ms.flatMap(_.linkId).distinct.sorted,
          ms.flatMap(_.decisionIds).distinct.sorted,
          identityPolicy,
          prov(SchemaVersions.ResearcherResolution),
          if (status == ResearcherResolutionStatus.LINKED) MentionState.mergeUncertaintyOf(ms)
          else None
        )
        val problems =
          (if (ms.exists(_.status != ms.head.status)) Vector("mixed statuses") else Vector.empty) ++
            Validator.researcherValidator
              .validate(researcher)
              .map(v => s"researcher ${v.path}: ${v.message}") ++
            ResearcherResolution.validator
              .validate(resolution)
              .map(v => s"resolution ${v.path}: ${v.message}")
        if (problems.isEmpty) Right((researcher, resolution))
        else
          Left(
            ctx.drops.integrity(
              Job,
              "RESEARCHER_INVALID",
              "researcher",
              id,
              problems.take(3).mkString("; "),
              ilPath
            )
          )
      }
      .persist(StorageLevel.MEMORY_AND_DISK)
    val researchers = nodeOutcome.flatMap(_.toOption.map(_._1))
    val resolutions = nodeOutcome.flatMap(_.toOption.map(_._2))
    val researcherRejects = nodeOutcome.flatMap(_.left.toOption)

    // ---- every AUTHORED row must point to an existing researcher and work -------------------
    val authoredByResearcher = authoredRaw
      .map(a => (a.researcherId, a))
      .leftOuterJoin(researchers.map(r => (r.researcherId, ())), part)
    val authoredKnownResearcher = authoredByResearcher.flatMap { case (_, (a, r)) =>
      if (r.isDefined) Some(a) else None
    }
    val danglingResearcher = authoredByResearcher.flatMap { case (_, (a, r)) =>
      if (r.isEmpty)
        Some(
          ctx.drops.integrity(
            Job,
            "AUTHORED_DANGLING_RESEARCHER",
            "authorship",
            s"${a.mentionId}|${a.workId}",
            a.researcherId,
            authoredInput
          )
        )
      else None
    }
    val authoredByWork = authoredKnownResearcher
      .map(a => (a.workId, a))
      .leftOuterJoin(works.map(w => (w.workId, ())), part)
    val authored = authoredByWork
      .flatMap { case (_, (a, w)) => if (w.isDefined) Some(a) else None }
      .persist(StorageLevel.MEMORY_AND_DISK)
    val danglingWork = authoredByWork.flatMap { case (_, (a, w)) =>
      if (w.isEmpty)
        Some(
          ctx.drops.integrity(
            Job,
            "AUTHORED_DANGLING_WORK",
            "authorship",
            s"${a.mentionId}|${a.workId}",
            a.workId,
            authoredInput
          )
        )
      else None
    }

    // ---- venues, topics, institutions: one record per ID (shuffle: entity ID) ---------------
    def dedupe[T: scala.reflect.ClassTag](
        rows: RDD[T],
        key: T => String,
        json: T => String
    ): (RDD[T], RDD[(String, Int, Int)]) = {
      val grouped = rows.map(t => (key(t), (json(t), t))).groupByKey(part)
      val kept = grouped.map((_, xs) => xs.minBy(_._1)._2)
      val stats = grouped.map((k, xs) => (k, xs.size, xs.map(_._1).toVector.distinct.size))
      (kept, stats)
    }
    val (venues, venueStats) =
      dedupe(in.venues, _.venueId, v => Contracts.write(v).getOrElse(v.toString))
    val (topics, topicStats) =
      dedupe(in.topics, _.topicId, t => Contracts.write(t).getOrElse(t.toString))
    val (institutions, institutionStats) =
      dedupe(in.institutions, _.institutionId, i => Contracts.write(i).getOrElse(i.toString))

    val venueRefs = works
      .flatMap(w => w.venueId.map(v => (v, w.workId)))
      .leftOuterJoin(venues.map(v => (v.venueId, ())), part)
    val publishedIn = venueRefs.flatMap { case (v, (w, ok)) =>
      if (ok.isDefined) Some((w, v)) else None
    }
    val danglingVenue = venueRefs.flatMap { case (v, (w, ok)) =>
      if (ok.isEmpty)
        Some(ctx.drops.integrity(Job, "DANGLING_VENUE_REFERENCE", "published-in", w, v, swPath))
      else None
    }
    val danglingParentTopic = topics
      .flatMap(t => t.parentTopicId.map(p => (p, t.topicId)))
      .leftOuterJoin(topics.map(t => (t.topicId, ())), part)
      .flatMap { case (_, (t, ok)) => if (ok.isEmpty) Some(t) else None }

    val dropped = in.rejects.sparkContext
      .union(
        Seq(
          duplicateWorks,
          workLinkRejects,
          excludedRecords,
          authorshipDangling,
          mentionRejects,
          researcherRejects,
          danglingResearcher,
          danglingWork,
          danglingVenue
        )
      )
      .persist(StorageLevel.MEMORY_AND_DISK)

    // ---- counters and invariants (bounded driver actions only) ------------------------------
    // Input of job 1 = every record it reads (the counts are taken once, by read-inputs).
    ledger.input(
      Job,
      Seq(
        "selected-works",
        "works",
        "author-papers",
        "venues",
        "topics",
        "institutions",
        "identity-links",
        "work-links",
        "decisions"
      )
        .map(s => ledger.counterValue(AnalyticsInputs.Job, s"records/$s"))
        .sum
    )
    ledger.counter(
      Job,
      "authorPapersRead",
      ledger.count(Job, in.authorPapers, "author-papers rows read")
    )
    ledger.counter(
      Job,
      "identityLinksRead",
      ledger.count(Job, in.identityLinks, "identity links read")
    )
    ledger.counter(
      Job,
      "identityLinksOnSelectedPositions",
      ledger.count(
        Job,
        states.flatMap(_.linkId).distinct(part.numPartitions),
        "distinct identity links on selected positions"
      )
    )
    ledger.counter(Job, "workLinksRead", ledger.count(Job, in.workLinks, "work links read"))
    ledger.counter(
      Job,
      "allSourceWorkRecordsRead",
      ledger.count(Job, in.allSourceWorks, "all-source works records read")
    )
    ledger.counter(
      Job,
      "workIdsInSeveralSourceRecords",
      ledger.count(
        Job,
        in.allSourceWorks.map(w => (w.workId, 1L)).reduceByKey(part, _ + _).filter(_._2 > 1),
        "work IDs carried by more than one all-source record (count only)"
      )
    )
    val nWorks = ledger.count(Job, works, "works table rows")
    ledger.counter(Job, "works", nWorks)
    ledger.counter(
      Job,
      "worksWithoutYear",
      ledger.count(Job, works.filter(_.year.isEmpty), "works without year")
    )
    ledger.counter(
      Job,
      "representativeWorksWithoutYear",
      ledger.count(
        Job,
        workResolution.filter(r => r.included && r.year.isEmpty),
        "representative works without year"
      )
    )
    // dated, but in no configured window: left out of every windowed output (repair R3)
    val windowsForCount = ctx.windows
    ledger.counter(
      Job,
      "worksOutsideEveryWindow",
      ledger.count(
        Job,
        workResolution.filter(r =>
          r.included && r.year.exists(y => !windowsForCount.exists(_.contains(y)))
        ),
        "representative works with a year outside every window"
      )
    )
    ledger.counter(
      Job,
      "worksMergedAway",
      ledger.count(
        Job,
        workResolution.filter(!_.included),
        "non-representative records of merged works"
      )
    )
    ledger
      .countByKey(
        Job,
        workResolution.map(r => s"workLink/${r.workLinkStatus.map(_.toString).getOrElse("NONE")}"),
        "work link status counts"
      )
      .foreach((k, n) => ledger.counter(Job, k, n))
    ledger.counter(Job, "positions", ledger.count(Job, states, "positions on selected works"))
    ledger.counter(
      Job,
      "positionsWithoutResolverKey",
      ledger.count(
        Job,
        states.filter(_.resolverMemberId.isEmpty),
        "positions whose record key is not a work ID"
      )
    )
    val nResearchers = ledger.count(Job, researchers, "researcher nodes")
    ledger.counter(Job, "researchers", nResearchers)
    ledger
      .countByKey(
        Job,
        resolutions.map(r => s"nodes/${r.status}"),
        "researcher nodes by resolution status"
      )
      .foreach((k, n) => ledger.counter(Job, k, n))
    ledger
      .countByKey(
        Job,
        states.filter(_.nodeId.isDefined).map(m => s"positions/${m.status.get}"),
        "accepted positions by resolution status"
      )
      .foreach((k, n) => ledger.counter(Job, k, n))
    // Flagged merges (P11-REPAIR-12, contract P11-REPAIR-10 E): LINKED nodes, and the positions on
    // them, whose merge spans a REJECTED pair (CLUSTER_CONTAINS_REJECTED_PAIR), and those not
    // assessed (canonical-link-v1 links). Both are subsets of nodes/LINKED and positions/LINKED;
    // a position counts by its node's record (`ResearcherResolution.isFlaggedMerge`).
    val flaggedKey = s"LINKED/${LinkUncertaintyReason.CLUSTER_CONTAINS_REJECTED_PAIR}"
    val notAssessedKey = "LINKED/mergeUncertaintyNotAssessed"
    Seq(flaggedKey, notAssessedKey).foreach { k =>
      ledger.counter(Job, s"nodes/$k", 0L)
      ledger.counter(Job, s"positions/$k", 0L)
    }
    ledger
      .countByKey(
        Job,
        resolutions
          .filter(_.status == ResearcherResolutionStatus.LINKED)
          .flatMap { r =>
            val key =
              if (r.isFlaggedMerge) Some(flaggedKey)
              else if (!r.mergeUncertaintyAssessed) Some(notAssessedKey)
              else None
            key.toVector.flatMap(k => Vector(s"nodes/$k") ++ r.mentionIds.map(_ => s"positions/$k"))
          },
        "LINKED nodes and their positions: flagged merges and merges not assessed"
      )
      .foreach((k, n) => ledger.counter(Job, k, n))
    val nAuthored = ledger.count(Job, authored, "AUTHORED rows")
    ledger.counter(Job, "authored", nAuthored)
    ledger.counter(Job, "venues", ledger.count(Job, venues, "venue rows"))
    ledger.counter(Job, "topics", ledger.count(Job, topics, "topic rows"))
    ledger.counter(Job, "institutions", ledger.count(Job, institutions, "institution rows"))
    ledger.counter(Job, "publishedIn", ledger.count(Job, publishedIn, "PUBLISHED_IN references"))
    for (
      (name, stats) <- Seq(
        "venue" -> venueStats,
        "topic" -> topicStats,
        "institution" -> institutionStats
      )
    ) {
      ledger.counter(
        Job,
        s"${name}IdsWithIdenticalCopies",
        ledger.count(
          Job,
          stats.filter(s => s._2 > 1 && s._3 == 1),
          s"$name IDs repeated with identical content"
        )
      )
      ledger.counter(
        Job,
        s"${name}IdsWithDifferingCopies",
        ledger.count(
          Job,
          stats.filter(_._3 > 1),
          s"$name IDs repeated with different content (smallest JSON kept)"
        )
      )
    }
    ledger.output(Job, nResearchers + nWorks + nAuthored)
    ledger.drops(Job, dropped, "job 1 dropped rows by reason")
    ledger.invariant(
      Job,
      "selected work present in all-source works (workId, source, sourceRecordId)",
      selectedNotInAllSource
    )
    ledger.invariant(
      Job,
      "AUTHORED points to an existing researcher",
      danglingResearcher.map(_.recordKey)
    )
    ledger.invariant(Job, "AUTHORED points to an existing work", danglingWork.map(_.recordKey))
    ledger.invariant(
      Job,
      "one AUTHORED row per (researcher, work)",
      authored
        .map(a => ((a.researcherId, a.workId), 1))
        .reduceByKey(part, _ + _)
        .filter(_._2 > 1)
        .map(_._1.toString)
    )
    ledger.invariant(
      Job,
      "non-LINKED node is the provisional singleton of one position",
      resolutions
        .filter(r => r.status != ResearcherResolutionStatus.LINKED)
        .filter(r =>
          r.mentionIds.size != 1 || StableIds.identityId(r.mentionIds.head) != Right(r.researcherId)
        )
        .map(_.researcherId)
    )
    ledger.invariant(
      Job,
      "non-LINKED node carries no merge assessment (rejectedPairDecisionIds absent)",
      resolutions
        .filter(r =>
          r.status != ResearcherResolutionStatus.LINKED && r.rejectedPairDecisionIds.isDefined
        )
        .map(_.researcherId)
    )
    ledger.invariant(Job, "topic parent exists", danglingParentTopic)

    CanonicalTables(
      works,
      workResolution,
      researchers,
      resolutions,
      authored,
      states,
      venues,
      topics,
      institutions,
      publishedIn,
      dropped
    )
  }
}
