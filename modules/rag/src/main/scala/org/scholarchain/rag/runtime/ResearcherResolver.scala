package org.scholarchain.rag.runtime

import org.scholarchain.core.*
import org.scholarchain.rag.safety.UntrustedText
import org.scholarchain.storage.api.GraphValue

/** The resolver's decision for one name. */
enum NameDecision {

  /** Exactly one researcher, by the policy below. */
  case RESOLVED

  /** More than one researcher may be meant, or only partial matches exist: abstain and list them.
    */
  case AMBIGUOUS

  /** No researcher in the graph matches. */
  case NOT_FOUND

  /** One researcher matches, but its stored identity is not usable (resolution status `CONFLICT` or
    * `UNRESOLVED`, no `researcher-resolution` record under the active run, or, from
    * `rag-identity-resolution/3`, a flagged merge: a `LINKED` identity whose merge spans a pair the
    * entity resolver rejected).
    */
  case IDENTITY_UNCERTAIN
}

object NameDecision {
  given rw: ScholarPickler.ReadWriter[NameDecision] =
    ScholarPickler.enumRW("NameDecision", values.toSeq)(_.toString)
}

/** One name and what it resolved to. `candidates` are ordered by match score, then ID. */
final case class NameResolution(
    queryName: String,
    decision: NameDecision,
    resolved: Option[IdentityFact],
    candidates: Vector[IdentityFact],
    candidatesTruncated: Boolean,
    reason: String
) {

  /** Identity confidence of the resolved researcher (`matchScore` times the status factor). */
  def confidence: Option[Double] = resolved.map(ResearcherResolver.confidence)
}

/** Stage 2, ResearcherResolverAgent (`rag-identity-resolution/3`; `/2`, Phase 9 repair 07, bounds
  * the query's extra given-name tokens; `/3`, Phase 11 repair 13, treats a flagged merge as an
  * uncertain identity).
  *
  * Lookup: a researcher ID (`orcid:`, `openalex:A`, `s2author:`, `scid-v1:`) is looked up by ID; a
  * name is folded with `NameFold` (the stored `normalizedName` rule) and matched by template
  * `researchers-by-name/1` (equal folded name, or the same surname). Candidates are kept only when
  * their name is `NameFold.compatible` with the query. Each candidate carries its source
  * identifiers, resolution status and policy, mention and link counts (`researcher-resolution`
  * under the active run), affiliations (`researcher-affiliations/1`), its top coauthors over every
  * window (`coauthor-context/2`) and its match score:
  *   - `ID` 1.0: looked up by canonical ID;
  *   - `EXACT` 1.0: the folded name equals the stored one;
  *   - `COMPATIBLE` 0.6: same surname, given names equal or initials of each other;
  *   - `SURNAME_ONLY` 0.3: the query is one word.
  *
  * Decision: RESOLVED only when exactly one candidate scores 1.0, the candidate list was not cut,
  * the query is not initials-only while another compatible candidate exists, and the candidate's
  * stored identity is usable: status `LINKED` or `UNLINKED` and not a flagged merge
  * (`RankEntry.resolved`). One candidate at 1.0 with an identity that is not usable is
  * IDENTITY_UNCERTAIN; none is NOT_FOUND; anything else is AMBIGUOUS. The resolver never picks one
  * of several candidates: an ambiguous name makes the workflow abstain and list the candidates.
  *
  * Flagged merge (`/3`, Phase 11 repair 13; human decision "Flag it" on P11-R1-12, then "Carry it
  * through"): a `researcher-resolution-v2` record whose `rejectedPairDecisionIds` is non-empty
  * (`ResearcherResolution.isFlaggedMerge`) keeps the status `LINKED`, but its merge spans a pair
  * the entity resolver rejected, so it is treated exactly like the other uncertain identities
  * (`ResearcherResolution.isUncertain`): IDENTITY_UNCERTAIN, the reason and the candidate line name
  * the flag and its rejected decision IDs, and the identity fact carries them
  * (`IdentityFact.mergeUncertainty`). A v1 record and an assessed, unflagged v2 record keep the
  * `/2` behaviour.
  *
  * Confidence (the bundle's `identityConfidence`): match score times 1.0 (`LINKED`), 0.9
  * (`UNLINKED`) or 0.5 (any other status, and a flagged merge). A flagged merge takes the factor of
  * the uncertain statuses because core, Spark and the entity resolver all put it in that one class
  * (`isUncertain`, `researcherIsUncertain`); no calibration exists to score it between 0.5 and 0.9,
  * and a value above 0.5 would rank a merge across a rejected pair above an `UNRESOLVED` mention.
  * The graph node's own `identityConfidence` is reported as `nodeIdentityConfidence`, not
  * multiplied in (the Phase 7 sample stores 0.0 for every node).
  */
final class ResearcherResolver(graph: BoundedGraph, store: RunScopedStore, limits: RagLimits) {

  private def usable(f: IdentityFact): Boolean =
    RankEntry.resolved(f.resolutionStatus, f.mergeUncertainty)

  def resolve(names: Vector[String], run: ActiveRun): Either[String, Vector[NameResolution]] =
    names.foldLeft[Either[String, Vector[NameResolution]]](Right(Vector.empty)) { (acc, n) =>
      acc.flatMap(done => one(n, run).map(done :+ _))
    }

  private final case class Row(
      id: String,
      displayName: String,
      normalizedName: String,
      nodeConfidence: Double,
      policy: String,
      runId: String
  )

  private def rows(rs: Vector[Map[String, GraphValue]]): Vector[Row] =
    rs.flatMap { r =>
      for {
        id <- BoundedGraph.str(r, "researcherId").filter(IdFormat.isResearcherId)
        name = UntrustedText.clean(BoundedGraph.str(r, "displayName").getOrElse(""), 200)
        norm = BoundedGraph.str(r, "normalizedName").getOrElse("")
      } yield Row(
        id,
        if (name.isEmpty) id else name,
        UntrustedText.clean(norm, 200),
        BoundedGraph.double(r, "identityConfidence").filter(d => d >= 0 && d <= 1).getOrElse(0.0),
        UntrustedText.clean(BoundedGraph.str(r, "resolutionPolicyVersion").getOrElse(""), 64),
        BoundedGraph.str(r, "runId").filter(IdFormat.isRunId).getOrElse("")
      )
    }.distinctBy(_.id)

  private def one(raw: String, run: ActiveRun): Either[String, NameResolution] = {
    val name = UntrustedText.clean(raw, 200)
    val asId = name.trim
    if (IdFormat.isResearcherId(asId))
      graph
        .run(
          GraphTemplates.ResearcherById,
          Map("researcherIds" -> BoundedGraph.strings(Vector(asId))),
          1
        )
        .flatMap(g =>
          decide(name, rows(g.rows).map(r => (r, "ID", 1.0)), false, initialsOnly = false, run)
        )
    else {
      val folded = NameFold.normalizeName(name)
      val toks = NameFold.tokens(folded)
      if (toks.isEmpty)
        Right(
          NameResolution(
            name,
            NameDecision.NOT_FOUND,
            None,
            Vector.empty,
            false,
            "the name has no letters"
          )
        )
      else {
        val limit = math.min(200, limits.maxCandidatesPerName * 5)
        graph
          .run(
            GraphTemplates.ResearchersByName,
            Map(
              "normalizedName" -> GraphValue.GString(folded),
              "surnameSuffix" -> GraphValue.GString(" " + toks.last)
            ),
            limit
          )
          .flatMap { g =>
            val scored = rows(g.rows).flatMap { r =>
              val ct = NameFold.tokens(r.normalizedName)
              if (r.normalizedName == folded && toks.size >= 2) Some((r, "EXACT", 1.0))
              else if (toks.size == 1 && ct.lastOption.contains(toks.head))
                Some((r, "SURNAME_ONLY", 0.3))
              else if (NameFold.compatible(toks, ct)) Some((r, "COMPATIBLE", 0.6))
              else None
            }
            decide(name, scored, g.truncated, NameFold.initialsOnly(toks) && toks.size >= 2, run)
          }
      }
    }
  }

  private def decide(
      name: String,
      scored: Vector[(Row, String, Double)],
      truncated: Boolean,
      initialsOnly: Boolean,
      run: ActiveRun
  ): Either[String, NameResolution] = {
    val ordered = scored.sortBy((r, _, s) => (-s, r.id))
    val cut = ordered.size > limits.maxCandidatesPerName
    val kept = ordered.take(limits.maxCandidatesPerName)
    if (kept.isEmpty)
      Right(
        NameResolution(
          name,
          NameDecision.NOT_FOUND,
          None,
          Vector.empty,
          truncated,
          "no researcher in the graph matches the name"
        )
      )
    else
      enrich(name, kept, run).map { facts =>
        val top = facts.filter(_.matchScore >= 1.0)
        val exactlyOne = top.size == 1 && !truncated && !cut && !(initialsOnly && facts.size > 1)
        def as(decision: String)(f: IdentityFact) = f.copy(decision = decision)
        if (exactlyOne && usable(top.head))
          NameResolution(
            name,
            NameDecision.RESOLVED,
            Some(as("RESOLVED")(top.head)),
            facts.map(f => if (f.researcherId == top.head.researcherId) as("RESOLVED")(f) else f),
            truncated || cut,
            "one researcher matches exactly"
          )
        else if (exactlyOne)
          NameResolution(
            name,
            NameDecision.IDENTITY_UNCERTAIN,
            None,
            facts,
            truncated || cut,
            if (top.head.mergeUncertainty.flagged)
              s"the matching researcher's identity is a flagged merge (resolution status ${top.head.resolutionStatus}; ${MergeUncertainty
                  .describe(top.head.mergeUncertainty)})"
            else s"the matching researcher has resolution status ${top.head.resolutionStatus}"
          )
        else
          NameResolution(
            name,
            NameDecision.AMBIGUOUS,
            None,
            facts,
            truncated || cut,
            if (top.size > 1) s"${top.size} researchers match the name exactly"
            else if (initialsOnly && top.size == 1)
              "the name gives only initials and other researchers match them"
            else if (truncated || cut) "too many researchers match the name"
            else "only partial name matches exist"
          )
      }
  }

  private def enrich(
      name: String,
      kept: Vector[(Row, String, Double)],
      run: ActiveRun
  ): Either[String, Vector[IdentityFact]] = {
    val ids = kept.map(_._1.id)
    for {
      resolution <- store.batchGet[ResearcherResolution]("researcher-resolution", ids, None, run)
      aff <- graph.run(
        GraphTemplates.ResearcherAffiliations,
        Map("researcherIds" -> BoundedGraph.strings(ids)),
        200
      )
      co <- graph.run(
        GraphTemplates.CoauthorContext,
        Map("researcherIds" -> BoundedGraph.strings(ids)),
        500
      )
    } yield {
      val affiliations = aff.rows
        .flatMap { r =>
          for {
            rid <- BoundedGraph.str(r, "researcherId")
            iid <- BoundedGraph.str(r, "institutionId")
          } yield rid -> AffiliationRef(
            UntrustedText.clean(iid, 128),
            UntrustedText.clean(BoundedGraph.str(r, "institutionName").getOrElse(""), 200),
            BoundedGraph.bool(r, "lastKnown"),
            BoundedGraph.long(r, "firstYear"),
            BoundedGraph.long(r, "lastYear")
          )
        }
        .groupMap(_._1)(_._2)
      val coauthors = co.rows
        .flatMap { r =>
          for {
            from <- BoundedGraph.str(r, "fromId")
            to <- BoundedGraph.str(r, "toId").filter(IdFormat.isResearcherId)
          } yield from -> CoauthorRef(
            to,
            UntrustedText.clean(BoundedGraph.str(r, "toName").getOrElse(to), 200),
            BoundedGraph.long(r, "jointPublicationCount").getOrElse(0L)
          )
        }
        .groupMap(_._1)(_._2)
      kept.map { (row, kind, score) =>
        val res = resolution.get(row.id).map(_.record)
        IdentityFact(
          queryName = name,
          researcherId = row.id,
          displayName = row.displayName,
          normalizedName = row.normalizedName,
          decision = "CANDIDATE",
          matchKind = kind,
          matchScore = score,
          resolutionStatus = res.map(_.status.toString).getOrElse("NO_RUN_SCOPED_RECORD"),
          resolutionPolicyVersion = res.map(_.resolutionPolicyVersion).getOrElse(row.policy),
          nodeIdentityConfidence = row.nodeConfidence,
          sourceIdentifiers = if (row.id.startsWith("scid-v1:")) Vector.empty else Vector(row.id),
          mentionCount = res.map(_.mentionIds.size).getOrElse(0),
          canonicalLinkIds = res.map(_.canonicalLinkIds.take(5)).getOrElse(Vector.empty),
          decisionIds = res.map(_.decisionIds.take(5)).getOrElse(Vector.empty),
          affiliations =
            affiliations.getOrElse(row.id, Vector.empty).sortBy(_.institutionId).take(3),
          topCoauthors = coauthors
            .getOrElse(row.id, Vector.empty)
            .sortBy(c => (-c.jointPublicationCount, c.researcherId))
            .take(5),
          graphRunId = row.runId,
          mergeUncertainty = MergeUncertainty.of(res)
        )
      }
    }
  }
}

object ResearcherResolver {

  /** The status factor of an identity: 1.0 LINKED, 0.9 UNLINKED, 0.5 otherwise; a flagged merge is
    * 0.5 whatever its status (`rag-identity-resolution/3`, see the class comment for why).
    */
  def statusFactor(f: IdentityFact): Double =
    if (f.mergeUncertainty != null && f.mergeUncertainty.flagged) UncertainFactor
    else
      f.resolutionStatus match {
        case "LINKED"   => 1.0
        case "UNLINKED" => 0.9
        case _          => UncertainFactor
      }

  /** The factor of every uncertain identity (UNRESOLVED, CONFLICT, no record, flagged merge). */
  val UncertainFactor: Double = 0.5

  /** `matchScore` times the status factor. */
  def confidence(f: IdentityFact): Double =
    math.max(0.0, math.min(1.0, f.matchScore * statusFactor(f)))
}
