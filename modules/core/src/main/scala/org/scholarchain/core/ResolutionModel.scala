package org.scholarchain.core

import java.time.Instant
import scala.util.Try

import ViolationCode.*

/** The two separate entity-resolution tasks (Phase 5). They have separate decisions, links and
  * metrics. Wire value: the case name.
  */
enum ResolutionTask {

  /** Are two author mentions (or two researcher IDs) one person? Endpoints are mention IDs
    * (`am-v1:...`) or researcher IDs.
    */
  case RESEARCHER_IDENTITY

  /** Are two work records one work? Endpoints are work IDs. */
  case WORK

  /** True if `id` may be a decision endpoint of this task. */
  def isValidEndpoint(id: String): Boolean = this match {
    case RESEARCHER_IDENTITY => IdFormat.isMentionId(id) || IdFormat.isResearcherId(id)
    case WORK                => IdFormat.isWorkId(id)
  }

  /** True if `id` may be the canonical entity of a link of this task. */
  def isValidCanonicalId(id: String): Boolean = this match {
    case RESEARCHER_IDENTITY => IdFormat.isResearcherId(id)
    case WORK                => IdFormat.isWorkId(id)
  }

  /** The identifier namespace whose exact identifiers can be evidence for this task. */
  def namespace: IdentifierNamespace = this match {
    case RESEARCHER_IDENTITY => IdentifierNamespace.RESEARCHER
    case WORK                => IdentifierNamespace.WORK
  }
}

/** Which kind of rule produced a decision, for per-path metrics. Wire value: the case name. */
enum ResolutionPath {
  case EXACT_IDENTIFIER, DETERMINISTIC_BIBLIOGRAPHIC, PROBABILISTIC, LLM_ADJUDICATED
}

/** Whether a feature had a value. A `MISSING` feature is never 0 and never agreement. Wire value:
  * the case name.
  */
enum FeatureStatus {
  case PRESENT, MISSING
}

/** State of a canonical link. Wire value: the case name.
  *
  *   - `LINKED`: the member was merged into the canonical entity by at least one accepted decision;
  *   - `SINGLETON`: the member is its own canonical entity (no accepted merge);
  *   - `UNRESOLVED`: the member's decisions are unresolved; it is kept, not dropped or merged;
  *   - `CONFLICTED`: an authoritative identifier conflict keeps the member out of the merge.
  */
enum LinkStatus {
  case LINKED, SINGLETON, UNRESOLVED, CONFLICTED
}

/** Why a `LINKED` canonical link is uncertain (`canonical-link-v2`). Wire value: the case name. New
  * reasons are appended at the end; the declaration order is the required order of
  * `CanonicalLink.uncertainty`.
  */
enum LinkUncertaintyReason {

  /** The link's cluster (every member linked to the same `canonicalId` in the same task under the
    * same policy version) contains two members whose pair has a `REJECTED` `ResolutionDecision`
    * (Phase 11 human decision on finding P11-R1-12: for example a probabilistic score at or below
    * the reject threshold). The cluster was formed transitively through `ACCEPTED` decisions and is
    * NOT split; the flag records that the merge spans a rejected pair.
    */
  case CLUSTER_CONTAINS_REJECTED_PAIR
}

object LinkUncertaintyReason {
  given rw: ScholarPickler.ReadWriter[LinkUncertaintyReason] =
    ScholarPickler.enumRW("LinkUncertaintyReason", values.toSeq)(_.toString)
}

/** One uncertainty of a `LINKED` canonical link and the decisions behind it (evidence).
  *
  * @param decisionIds
  *   for `CLUSTER_CONTAINS_REJECTED_PAIR`: the `ResolutionDecision` IDs of the `REJECTED` decisions
  *   between two members of the link's cluster; at least one, strictly ascending. They do not
  *   support the link, so none of them is in `CanonicalLink.decisionIds`.
  */
final case class LinkUncertainty(reason: LinkUncertaintyReason, decisionIds: Vector[String])

object LinkUncertainty {
  given rw: ScholarPickler.ReadWriter[LinkUncertainty] = ScholarPickler.macroRW

  given validator: Validator[LinkUncertainty] = u =>
    (if (u.reason == null) Vector(Violation(MISSING_FIELD, "reason", "is required"))
     else Vector.empty) ++
      (if (u.decisionIds.isEmpty)
         Vector(Violation(INVALID_VALUE, "decisionIds", "must list at least one decision"))
       else Vector.empty) ++
      Check.ids("decisionIds", u.decisionIds, IdFormat.isResolutionDecisionId, "decision ID") ++
      Check.strictlyAscending("decisionIds", u.decisionIds)
}

object ResolutionTask {
  given rw: ScholarPickler.ReadWriter[ResolutionTask] =
    ScholarPickler.enumRW("ResolutionTask", values.toSeq)(_.toString)
}

object ResolutionPath {
  given rw: ScholarPickler.ReadWriter[ResolutionPath] =
    ScholarPickler.enumRW("ResolutionPath", values.toSeq)(_.toString)
}

object FeatureStatus {
  given rw: ScholarPickler.ReadWriter[FeatureStatus] =
    ScholarPickler.enumRW("FeatureStatus", values.toSeq)(_.toString)
}

object LinkStatus {
  given rw: ScholarPickler.ReadWriter[LinkStatus] =
    ScholarPickler.enumRW("LinkStatus", values.toSeq)(_.toString)
}

/** One feature of a decision with explicit presence. `PRESENT` requires a finite `value` and no
  * `missingReason`; `MISSING` requires `value == None` (a missing feature is never recorded as 0).
  *
  * @param feature
  *   feature name, `[A-Za-z][A-Za-z0-9_.-]{0,63}`; distinct within a decision
  * @param sourceIds
  *   source-qualified record IDs the value was computed from (`<source id>:<record id>`)
  * @param evidenceIds
  *   evidence IDs (`IdFormat.isEvidenceId`) that support the value
  */
final case class DecisionEvidence(
    feature: String,
    status: FeatureStatus,
    value: Option[Double] = None,
    missingReason: Option[String] = None,
    sourceIds: Vector[String] = Vector.empty,
    evidenceIds: Vector[String] = Vector.empty
)

object DecisionEvidence {
  given rw: ScholarPickler.ReadWriter[DecisionEvidence] = ScholarPickler.macroRW

  private val NameRe = "^[A-Za-z][A-Za-z0-9_.-]{0,63}$".r

  def present(
      feature: String,
      value: Double,
      sourceIds: Vector[String] = Vector.empty,
      evidenceIds: Vector[String] = Vector.empty
  ): DecisionEvidence =
    DecisionEvidence(feature, FeatureStatus.PRESENT, Some(value), None, sourceIds, evidenceIds)

  def missing(
      feature: String,
      reason: Option[String] = None,
      sourceIds: Vector[String] = Vector.empty
  ): DecisionEvidence =
    DecisionEvidence(feature, FeatureStatus.MISSING, None, reason, sourceIds, Vector.empty)

  /** True for `<source id>:<non-blank record id>` where the source id is a `SourceType.id`. */
  private[core] def isSourceQualified(s: String): Boolean =
    s != null && {
      val i = s.indexOf(':')
      i > 0 && SourceType.values.exists(_.id == s.substring(0, i)) &&
      s.substring(i + 1).trim.nonEmpty
    }

  given validator: Validator[DecisionEvidence] = e => {
    def v(code: ViolationCode, path: String, message: String) =
      Vector(Violation(code, path, message))
    val name =
      if (e.feature != null && NameRe.matches(e.feature)) Vector.empty
      else v(INVALID_VALUE, "feature", "must match [A-Za-z][A-Za-z0-9_.-]{0,63}")
    val shape =
      if (e.status == null) v(MISSING_FIELD, "status", "is required")
      else if (e.status == FeatureStatus.PRESENT)
        e.value match {
          case None    => v(INCONSISTENT_RECORD, "value", "is required when status is PRESENT")
          case Some(x) => Check.finite("value", x)
        }
      else
        (if (e.value.isDefined)
           v(INCONSISTENT_RECORD, "value", "must be absent when status is MISSING")
         else Vector.empty) ++
          (if (e.evidenceIds.nonEmpty)
             v(INCONSISTENT_RECORD, "evidenceIds", "must be empty when status is MISSING")
           else Vector.empty)
    val reason =
      (if (e.status == FeatureStatus.PRESENT && e.missingReason.isDefined)
         v(INCONSISTENT_RECORD, "missingReason", "must be absent when status is PRESENT")
       else Vector.empty) ++ Check.nonBlankOpt("missingReason", e.missingReason)
    val sources = e.sourceIds.zipWithIndex.flatMap { (s, i) =>
      if (isSourceQualified(s)) Vector.empty
      else v(MALFORMED_ID, s"sourceIds[$i]", "must be '<source id>:<record id>'")
    }
    name ++ shape ++ reason ++ sources ++ Check.distinct("sourceIds", e.sourceIds) ++
      Check.ids("evidenceIds", e.evidenceIds, IdFormat.isEvidenceId, "evidence ID") ++
      Check.distinct("evidenceIds", e.evidenceIds)
  }
}

/** Accept and reject thresholds of a probabilistic score: `score >= accept` accepts,
  * `score <= reject` rejects, anything strictly between is unresolved. Both are within [0, 1] and
  * `reject <= accept`.
  */
final case class DecisionThresholds(accept: Double, reject: Double)

object DecisionThresholds {
  given rw: ScholarPickler.ReadWriter[DecisionThresholds] = ScholarPickler.macroRW

  given validator: Validator[DecisionThresholds] = t =>
    Check.confidence("accept", t.accept) ++ Check.confidence("reject", t.reject) ++
      (if (!t.accept.isNaN && !t.reject.isNaN && t.reject > t.accept)
         Vector(Violation(INCONSISTENT_RECORD, "reject", "must not exceed accept"))
       else Vector.empty)
}

/** One entity-resolution decision for one pair in one task (`resolution-decision-v1`). It
  * supersedes `MatchDecision` (`match-decision-v1`, kept unchanged and still readable) for Phase 5:
  * it adds the task, the decision path, explicit thresholds, and evidence with explicit missing
  * values.
  *
  * `decisionId` must equal `StableIds.resolutionDecisionId(task, leftId, rightId, policyVersion)`.
  * `leftId` sorts strictly before `rightId` (`PairOrder`); the validator reports a reversed pair
  * (this record's constructor does not throw). Use `ResolutionDecision.pairOrder` to order two IDs.
  * `CONFLICT` is a distinct outcome: an authoritative identifier conflict is never `REJECTED` nor
  * `UNRESOLVED`, and a conflict is never overridden by a score.
  *
  * Invariants checked by the validator:
  *   - `evidence` holds at most the evidence bound (`DefaultMaxEvidence` with the default
  *     `validator`, or the configured `entityResolution.maxEvidencePerDecision` through
  *     `evidenceLimitValidator`); a longer list is rejected with `EVIDENCE_LIMIT_EXCEEDED` and is
  *     never truncated;
  *   - `ACCEPTED`, `REJECTED` and `CONFLICT` need at least one `PRESENT` evidence entry;
  *   - `PROBABILISTIC` needs `score` and `thresholds`, and an outcome inside the band the score
  *     implies (`CONFLICT` is allowed at any score);
  *   - `LLM_ADJUDICATED` needs `modelVersion` and `promptVersion`; other paths must not have a
  *     `promptVersion`;
  *   - evidence feature names are distinct.
  *
  * @param candidateId
  *   the `MatchCandidate` this decision resolves, when there is one
  * @param score
  *   the final score within [0, 1], when the path computes one
  */
final case class ResolutionDecision(
    decisionId: String,
    task: ResolutionTask,
    candidateId: Option[String] = None,
    leftId: String,
    rightId: String,
    path: ResolutionPath,
    outcome: MatchOutcome,
    score: Option[Double] = None,
    thresholds: Option[DecisionThresholds] = None,
    evidence: Vector[DecisionEvidence] = Vector.empty,
    rulesFired: Vector[String] = Vector.empty,
    reasonCodes: Vector[String],
    policyVersion: String,
    featureVersion: String,
    modelVersion: Option[String] = None,
    promptVersion: Option[String] = None,
    decidedAt: String,
    runId: String,
    provenance: Provenance
)

object ResolutionDecision {
  given rw: ScholarPickler.ReadWriter[ResolutionDecision] = ScholarPickler.macroRW

  /** The evidence bound of the default `validator`: at most 64 entries per decision. The reason:
    * the largest feature set in `features/1` is 12 (researcher task), so 64 leaves headroom for new
    * features while keeping one decision record's evidence bounded. A deployment sets its own bound
    * in `entityResolution.maxEvidencePerDecision` and applies it with `evidenceLimitValidator`.
    */
  val DefaultMaxEvidence: Int = 64

  /** The two IDs in canonical order; a self pair is `INVALID_PAIR_ORDER`. */
  def pairOrder(x: String, y: String): Either[Violation, (String, String)] =
    PairOrder.canonical(x, y)

  /** The validator with the evidence bound `maxEvidence`. A bound below 1 is refused with
    * `INVALID_VALUE`, so an invalid configured bound never becomes a validator.
    */
  def evidenceLimitValidator(maxEvidence: Int): Either[Violation, Validator[ResolutionDecision]] =
    if (maxEvidence >= 1) Right(rules(maxEvidence))
    else
      Left(
        Violation(INVALID_VALUE, "maxEvidence", s"must be at least 1, got $maxEvidence")
      )

  given validator: Validator[ResolutionDecision] = rules(DefaultMaxEvidence)

  private def rules(maxEvidence: Int): Validator[ResolutionDecision] = d => {
    def v(code: ViolationCode, path: String, message: String) =
      Vector(Violation(code, path, message))
    val taskOk = d.task != null
    val endpoints =
      if (!taskOk) v(MISSING_FIELD, "task", "is required")
      else
        Check.id("leftId", d.leftId, d.task.isValidEndpoint, s"${d.task} endpoint ID") ++
          Check.id("rightId", d.rightId, d.task.isValidEndpoint, s"${d.task} endpoint ID")
    val order =
      if (d.leftId != null && d.rightId != null) PairOrder.check("leftId", d.leftId, d.rightId)
      else Vector.empty
    val idCheck =
      if (!IdFormat.isResolutionDecisionId(d.decisionId))
        v(MALFORMED_ID, "decisionId", "is not a valid resolution decision ID")
      else if (
        taskOk && StableIds
          .resolutionDecisionId(d.task, d.leftId, d.rightId, d.policyVersion)
          .exists(_ != d.decisionId)
      )
        v(
          MALFORMED_ID,
          "decisionId",
          "does not equal the hash of task, the pair, and policyVersion"
        )
      else Vector.empty
    val score = d.score.toVector.flatMap(s =>
      if (s.isNaN || s.isInfinite) v(INVALID_VALUE, "score", "must be a finite number")
      else Check.confidence("score", s)
    )
    val thresholds = d.thresholds.toVector.flatMap { t =>
      if (t == null) v(MISSING_FIELD, "thresholds", "must not be null")
      else Check.at("thresholds", DecisionThresholds.validator.validate(t))
    }
    val evidence = d.evidence.zipWithIndex.flatMap { (e, i) =>
      if (e == null) v(MISSING_FIELD, s"evidence[$i]", "is required")
      else Check.at(s"evidence[$i]", DecisionEvidence.validator.validate(e))
    }
    val evidenceLimit =
      if (d.evidence != null && d.evidence.size > maxEvidence)
        v(
          EVIDENCE_LIMIT_EXCEEDED,
          "evidence",
          s"holds ${d.evidence.size} entries; at most $maxEvidence are allowed (rejected, not truncated)"
        )
      else Vector.empty
    val features = d.evidence.filter(_ != null).map(_.feature)
    val present = d.evidence.exists(e => e != null && e.status == FeatureStatus.PRESENT)
    val needsEvidence =
      if (d.outcome != null && d.outcome != MatchOutcome.UNRESOLVED && !present)
        v(
          INCONSISTENT_RECORD,
          "evidence",
          s"${d.outcome} needs at least one PRESENT evidence entry"
        )
      else Vector.empty
    val band =
      if (d.path == ResolutionPath.PROBABILISTIC) {
        (d.score, d.thresholds) match {
          case (Some(s), Some(t)) if !s.isNaN && t != null && !t.accept.isNaN && !t.reject.isNaN =>
            d.outcome match {
              case MatchOutcome.ACCEPTED if s < t.accept =>
                v(INCONSISTENT_RECORD, "outcome", "ACCEPTED needs score >= thresholds.accept")
              case MatchOutcome.REJECTED if s > t.reject =>
                v(INCONSISTENT_RECORD, "outcome", "REJECTED needs score <= thresholds.reject")
              case MatchOutcome.UNRESOLVED if s >= t.accept || s <= t.reject =>
                v(
                  INCONSISTENT_RECORD,
                  "outcome",
                  "UNRESOLVED needs thresholds.reject < score < thresholds.accept"
                )
              case _ => Vector.empty
            }
          case (None, _) => v(MISSING_FIELD, "score", "is required for PROBABILISTIC")
          case (_, None) => v(MISSING_FIELD, "thresholds", "is required for PROBABILISTIC")
          case _         => Vector.empty
        }
      } else Vector.empty
    val llm =
      if (d.path == ResolutionPath.LLM_ADJUDICATED)
        (if (d.modelVersion.isEmpty)
           v(MISSING_FIELD, "modelVersion", "is required for LLM_ADJUDICATED")
         else Vector.empty) ++
          (if (d.promptVersion.isEmpty)
             v(MISSING_FIELD, "promptVersion", "is required for LLM_ADJUDICATED")
           else Vector.empty)
      else if (d.promptVersion.isDefined)
        v(INCONSISTENT_RECORD, "promptVersion", "is only allowed for LLM_ADJUDICATED")
      else Vector.empty
    val runConsistency =
      if (d.provenance != null && IdFormat.isRunId(d.runId) && d.provenance.runId != d.runId)
        v(INCONSISTENT_RECORD, "runId", "must equal provenance.runId")
      else Vector.empty
    endpoints ++ order ++ idCheck ++
      (if (d.path == null) v(MISSING_FIELD, "path", "is required") else Vector.empty) ++
      (if (d.outcome == null) v(MISSING_FIELD, "outcome", "is required") else Vector.empty) ++
      Check.idOpt(
        "candidateId",
        d.candidateId,
        IdFormat.isMatchCandidateId,
        "match candidate ID"
      ) ++
      score ++ thresholds ++ evidence ++ evidenceLimit ++
      (if (features.distinct.size == features.size) Vector.empty
       else v(INVALID_VALUE, "evidence", "feature names must be distinct")) ++
      needsEvidence ++ band ++ llm ++ Check.nonBlankAll("rulesFired", d.rulesFired) ++
      (if (d.reasonCodes.isEmpty)
         v(INVALID_VALUE, "reasonCodes", "must list at least one reason code")
       else Check.nonBlankAll("reasonCodes", d.reasonCodes)) ++
      Check.nonBlank("policyVersion", d.policyVersion) ++
      Check.nonBlank("featureVersion", d.featureVersion) ++
      Check.nonBlankOpt("modelVersion", d.modelVersion) ++
      Check.nonBlankOpt("promptVersion", d.promptVersion) ++
      (if (d.decidedAt != null && Try(Instant.parse(d.decidedAt)).isSuccess) Vector.empty
       else
         v(
           INVALID_VALUE,
           "decidedAt",
           "must be an ISO-8601 UTC instant such as 2026-08-02T00:00:00Z"
         )) ++
      Check.id("runId", d.runId, IdFormat.isRunId, "run ID") ++ runConsistency ++
      Check.provenance(d.provenance, SchemaVersions.ResolutionDecision)
  }
}

/** One auditable canonical link for Phase 6 (`canonical-link-v2`; `canonical-link-v1` stays
  * readable): a member (author mention or work) belongs to a canonical entity under one policy
  * version. There is one link per `(task, canonicalId, memberId, policyVersion)`; `linkId` is
  * `StableIds.canonicalLinkId(task, canonicalId, memberId, policyVersion)` and does not depend on
  * `uncertainty`.
  *
  * `canonical-link-v2` (Phase 11, P11-REPAIR-04) adds `uncertainty`. A `canonical-link-v1` record
  * has no such field and reads with `uncertainty` empty, which for v1 means NOT ASSESSED (v1
  * writers did not check clusters for rejected pairs); in a v2 record an empty list means assessed
  * and certain. A v1 record that carries an uncertainty is refused.
  *
  * @param canonicalId
  *   `RESEARCHER_IDENTITY`: a researcher ID (validated external ID or `scid-v1`); `WORK`: a work ID
  * @param memberId
  *   `RESEARCHER_IDENTITY`: a mention ID; `WORK`: a work ID
  * @param sourceQualifiedIds
  *   source records of the member as `<source id>:<record id>`, strictly ascending, at least one
  * @param exactIdentifiers
  *   exact identifiers behind the link, raw values preserved; each must belong to the task's
  *   namespace (a WORK identifier never appears on a RESEARCHER_IDENTITY link). A LINKED, SINGLETON
  *   or UNRESOLVED link carries at most one distinct canonical value per authoritative kind (every
  *   kind except REPOSITORY_URL), except that DOI may have one `10.48550/arXiv.*` DOI plus one
  *   other DOI; only a CONFLICTED link may list disagreeing values
  * @param decisionIds
  *   `ResolutionDecision` IDs supporting the link, strictly ascending; at least one for `LINKED`
  *   and `CONFLICTED`
  * @param uncertainty
  *   (v2; the LAST parameter, so existing positional constructor calls still compile) why this link
  *   is uncertain although the member is merged; default empty. Allowed only on a `LINKED` link and
  *   only in a `canonical-link-v2` record; reasons distinct and in `LinkUncertaintyReason`
  *   declaration order; each entry valid (`LinkUncertainty`); no listed decision may also be in
  *   `decisionIds`. Every link of a flagged cluster carries the same entry.
  */
final case class CanonicalLink(
    linkId: String,
    task: ResolutionTask,
    canonicalId: String,
    memberId: String,
    sourceQualifiedIds: Vector[String],
    exactIdentifiers: Vector[ExactIdentifier] = Vector.empty,
    decisionIds: Vector[String] = Vector.empty,
    linkStatus: LinkStatus,
    policyVersion: String,
    provenance: Provenance,
    uncertainty: Vector[LinkUncertainty] = Vector.empty
) {

  /** True when this record's schema version assessed `uncertainty` (`canonical-link-v2` or later),
    * so an empty list means certain; false for a `canonical-link-v1` record (not assessed) or a
    * record without a provenance version. Not serialized.
    */
  def uncertaintyAssessed: Boolean =
    provenance != null && provenance.schemaVersion != null &&
      SchemaVersions.CanonicalLink.supports(provenance.schemaVersion) &&
      !CanonicalLink.BeforeUncertainty.contains(provenance.schemaVersion)

  /** The `REJECTED` decision IDs of the `CLUSTER_CONTAINS_REJECTED_PAIR` entries, distinct and
    * ascending (empty when the link is not flagged). Not serialized.
    */
  def rejectedPairDecisionIds: Vector[String] =
    uncertainty
      .filter(u => u != null && u.reason == LinkUncertaintyReason.CLUSTER_CONTAINS_REJECTED_PAIR)
      .flatMap(u => Option(u.decisionIds).getOrElse(Vector.empty))
      .filter(_ != null)
      .distinct
      .sorted
}

object CanonicalLink {
  given rw: ScholarPickler.ReadWriter[CanonicalLink] = ScholarPickler.macroRW

  /** Registrant space of arXiv-minted DOIs (lower case); mirrors entity-resolution `IdRules`. */
  private val PreprintDoiPrefix = "10.48550/arxiv."

  /** Readable versions written before `uncertainty` existed (`canonical-link-v2`); a record of one
    * of these versions must not carry an uncertainty.
    */
  private[core] val BeforeUncertainty = Set("canonical-link-v1")

  private def uncertaintyRules(l: CanonicalLink): Vector[Violation] = {
    def v(code: ViolationCode, path: String, message: String) =
      Vector(Violation(code, path, message))
    val us = l.uncertainty
    if (us.isEmpty) Vector.empty
    else {
      val entries = us.zipWithIndex.flatMap { (u, i) =>
        val path = s"uncertainty[$i]"
        if (u == null) v(MISSING_FIELD, path, "is required")
        else
          Check.at(path, LinkUncertainty.validator.validate(u)) ++ {
            val supporting = u.decisionIds.filter(l.decisionIds.contains)
            if (supporting.isEmpty) Vector.empty
            else
              v(
                INCONSISTENT_RECORD,
                s"$path.decisionIds",
                "must not list a decision that is also in decisionIds (a rejected pair does not support the link)"
              )
          }
      }
      val status =
        if (l.linkStatus == null || l.linkStatus == LinkStatus.LINKED) Vector.empty
        else
          v(
            INCONSISTENT_RECORD,
            "uncertainty",
            s"is only allowed on a LINKED link, not ${l.linkStatus}"
          )
      val ordinals = us.filter(u => u != null && u.reason != null).map(_.reason.ordinal)
      val order =
        if (ordinals.sliding(2).forall(p => p.size < 2 || p(0) < p(1))) Vector.empty
        else
          v(
            INCONSISTENT_RECORD,
            "uncertainty",
            "reasons must be distinct and in LinkUncertaintyReason declaration order"
          )
      val version =
        if (l.provenance != null && BeforeUncertainty.contains(l.provenance.schemaVersion))
          v(
            INCONSISTENT_RECORD,
            "uncertainty",
            s"is a canonical-link-v2 field; a ${l.provenance.schemaVersion} record must not carry it"
          )
        else Vector.empty
      entries ++ status ++ order ++ version
    }
  }

  given validator: Validator[CanonicalLink] = l => {
    def v(code: ViolationCode, path: String, message: String) =
      Vector(Violation(code, path, message))
    val taskOk = l.task != null
    val ids =
      if (!taskOk) v(MISSING_FIELD, "task", "is required")
      else
        Check.id(
          "canonicalId",
          l.canonicalId,
          l.task.isValidCanonicalId,
          s"${l.task} canonical ID"
        ) ++
          Check.id(
            "memberId",
            l.memberId,
            id =>
              l.task match {
                case ResolutionTask.RESEARCHER_IDENTITY => IdFormat.isMentionId(id)
                case ResolutionTask.WORK                => IdFormat.isWorkId(id)
              },
            s"${l.task} member ID"
          )
    val linkId =
      if (!IdFormat.isCanonicalLinkId(l.linkId))
        v(MALFORMED_ID, "linkId", "is not a valid canonical link ID")
      else if (
        taskOk && StableIds
          .canonicalLinkId(l.task, l.canonicalId, l.memberId, l.policyVersion)
          .exists(_ != l.linkId)
      )
        v(
          MALFORMED_ID,
          "linkId",
          "does not equal the hash of task, canonicalId, memberId, and policyVersion"
        )
      else Vector.empty
    val sources =
      (if (l.sourceQualifiedIds.isEmpty)
         v(INVALID_VALUE, "sourceQualifiedIds", "must list at least one source record")
       else Vector.empty) ++
        l.sourceQualifiedIds.zipWithIndex.flatMap { (s, i) =>
          if (DecisionEvidence.isSourceQualified(s)) Vector.empty
          else v(MALFORMED_ID, s"sourceQualifiedIds[$i]", "must be '<source id>:<record id>'")
        } ++ Check.strictlyAscending("sourceQualifiedIds", l.sourceQualifiedIds)
    val exact = l.exactIdentifiers.zipWithIndex.flatMap { (x, i) =>
      val path = s"exactIdentifiers[$i]"
      if (x == null) v(MISSING_FIELD, path, "is required")
      else
        Check.at(path, ExactIdentifier.validator.validate(x)) ++
          (if (taskOk && x.kind != null && x.kind.namespace != l.task.namespace)
             v(
               INCONSISTENT_RECORD,
               s"$path.kind",
               s"${x.kind} is a ${x.kind.namespace} identifier and cannot support a ${l.task} link"
             )
           else Vector.empty)
    }
    val authoritativeConflict =
      if (l.linkStatus == null || l.linkStatus == LinkStatus.CONFLICTED) Vector.empty
      else
        l.exactIdentifiers
          .filter(x => x != null && x.kind != null && x.canonical != null)
          .filter(_.kind != IdentifierKind.REPOSITORY_URL)
          .groupBy(_.kind)
          .toVector
          .sortBy(_._1.ordinal)
          .flatMap { (kind, xs) =>
            val canon = xs.map(_.canonical).distinct
            // Exception (entity-resolution id-rules/1): a preprint DOI (10.48550/arxiv.) may sit next
            // to one published DOI; every other kind carries at most one canonical value.
            val tooMany =
              if (kind == IdentifierKind.DOI) {
                val (pre, pub) = canon.partition(_.toLowerCase.startsWith(PreprintDoiPrefix))
                pre.size > 1 || pub.size > 1
              } else canon.size > 1
            if (tooMany)
              v(
                INCONSISTENT_RECORD,
                "exactIdentifiers",
                s"${l.linkStatus} link carries different $kind values (${canon.mkString(", ")}); only a CONFLICTED link may"
              )
            else Vector.empty
          }
    val exactKeys = l.exactIdentifiers.filter(x => x != null && x.kind != null).map(_.qualified)
    val decisions =
      Check.ids("decisionIds", l.decisionIds, IdFormat.isResolutionDecisionId, "decision ID") ++
        Check.strictlyAscending("decisionIds", l.decisionIds) ++
        (if (
           l.linkStatus != null && (l.linkStatus == LinkStatus.LINKED ||
             l.linkStatus == LinkStatus.CONFLICTED) && l.decisionIds.isEmpty
         )
           v(INCONSISTENT_RECORD, "decisionIds", s"${l.linkStatus} needs at least one decision")
         else Vector.empty)
    ids ++ linkId ++ sources ++ exact ++
      (if (exactKeys.distinct.size == exactKeys.size) Vector.empty
       else v(INVALID_VALUE, "exactIdentifiers", "must not contain the same identifier twice")) ++
      authoritativeConflict ++ decisions ++ uncertaintyRules(l) ++
      (if (l.linkStatus == null) v(MISSING_FIELD, "linkStatus", "is required") else Vector.empty) ++
      Check.nonBlank("policyVersion", l.policyVersion) ++
      Check.provenance(l.provenance, SchemaVersions.CanonicalLink)
  }
}
