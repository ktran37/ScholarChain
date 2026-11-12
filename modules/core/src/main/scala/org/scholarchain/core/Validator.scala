package org.scholarchain.core

import java.time.Instant
import scala.util.Try

import ViolationCode.*

/** Rules a value must satisfy beyond its shape. Returns every violation found, in field order;
  * empty means valid. Paths are relative to the value (`authors[0].ordinal`).
  *
  * The rules every contract shares:
  *   - provenance is present and complete (`MISSING_PROVENANCE`), names a supported schema version
  *     of the record's own kind (`UNSUPPORTED_SCHEMA_VERSION`), and has a well-formed run ID;
  *   - confidences, scores, and thresholds lie within [0, 1] (`INVALID_CONFIDENCE`);
  *   - every stable ID matches its format and, where the ID is a hash of other fields, equals the
  *     recomputed value (`MALFORMED_ID`);
  *   - undirected pairs are in canonical order (`INVALID_PAIR_ORDER`);
  *   - time windows have start year not after end year (`INVALID_TIME_WINDOW`).
  */
trait Validator[-T] {
  def validate(value: T): Vector[Violation]
}

/** The shared building blocks of the validators. */
private[core] object Check {

  private def one(code: ViolationCode, path: String, message: String): Vector[Violation] =
    Vector(Violation(code, path, message))

  /** Prefixes the paths of nested violations. */
  def at(prefix: String, violations: Vector[Violation]): Vector[Violation] =
    violations.map(v => v.copy(path = if (v.path == "$") prefix else s"$prefix.${v.path}"))

  def nonBlank(path: String, s: String): Vector[Violation] =
    if (s == null) one(MISSING_FIELD, path, "is required")
    else if (s.trim.isEmpty) one(INVALID_VALUE, path, "must not be blank")
    else Vector.empty

  def nonBlankOpt(path: String, o: Option[String]): Vector[Violation] =
    o.toVector.flatMap(nonBlank(path, _))

  def nonBlankAll(path: String, xs: Seq[String]): Vector[Violation] =
    xs.zipWithIndex.toVector.flatMap((x, i) => nonBlank(s"$path[$i]", x))

  def id(path: String, value: String, ok: String => Boolean, what: String): Vector[Violation] =
    if (value != null && ok(value)) Vector.empty
    else one(MALFORMED_ID, path, s"is not a valid $what")

  def idOpt(
      path: String,
      value: Option[String],
      ok: String => Boolean,
      what: String
  ): Vector[Violation] =
    value.toVector.flatMap(id(path, _, ok, what))

  def ids(
      path: String,
      values: Seq[String],
      ok: String => Boolean,
      what: String
  ): Vector[Violation] =
    values.zipWithIndex.toVector.flatMap((x, i) => id(s"$path[$i]", x, ok, what))

  def confidence(path: String, d: Double): Vector[Violation] =
    if (d.isNaN || d < 0.0 || d > 1.0)
      one(INVALID_CONFIDENCE, path, s"must be within [0, 1], got $d")
    else Vector.empty

  def finite(path: String, d: Double): Vector[Violation] =
    if (d.isNaN || d.isInfinite) one(INVALID_VALUE, path, "must be a finite number")
    else Vector.empty

  def nonNegative(path: String, d: Double): Vector[Violation] =
    if (d.isNaN || d.isInfinite || d < 0.0)
      one(INVALID_VALUE, path, s"must be finite and not negative, got $d")
    else Vector.empty

  def nonNegative(path: String, n: Long): Vector[Violation] =
    if (n < 0L) one(INVALID_VALUE, path, s"must not be negative, got $n") else Vector.empty

  def atLeast(path: String, n: Long, min: Long): Vector[Violation] =
    if (n < min) one(INVALID_VALUE, path, s"must be at least $min, got $n") else Vector.empty

  def distinct(path: String, xs: Seq[String]): Vector[Violation] =
    if (xs.distinct.size == xs.size) Vector.empty
    else one(INVALID_VALUE, path, "must not contain duplicates")

  def strictlyAscending(path: String, xs: Seq[String]): Vector[Violation] =
    if (xs.sliding(2).forall(p => p.size < 2 || p(0).compareTo(p(1)) < 0)) Vector.empty
    else one(INCONSISTENT_RECORD, path, "must be sorted ascending without duplicates")

  def year(path: String, y: Option[Int]): Vector[Violation] =
    y.toVector.flatMap(TimeWindow.yearRange(path, _))

  def keys(path: String, m: Map[String, String]): Vector[Violation] =
    m.toVector
      .sortBy(_._1)
      .flatMap((k, v) =>
        (if (k == null || k.trim.isEmpty) one(INVALID_VALUE, path, "keys must not be blank")
         else Vector.empty) ++
          (if (v == null) one(INVALID_VALUE, s"$path.$k", "value is required") else Vector.empty)
      )

  /** The provenance rules; `schema` is the schema version of the record carrying it. */
  def provenance(p: Provenance, schema: SchemaVersion): Vector[Violation] =
    if (p == null) one(MISSING_PROVENANCE, "provenance", "provenance is required")
    else {
      def required(name: String, value: String): Vector[Violation] =
        if (value == null || value.trim.isEmpty)
          one(MISSING_PROVENANCE, s"provenance.$name", "is required")
        else Vector.empty
      val version =
        if (schema.supports(p.schemaVersion)) Vector.empty
        else
          one(
            UNSUPPORTED_SCHEMA_VERSION,
            "provenance.schemaVersion",
            s"'${p.schemaVersion}' is not supported; supported: ${schema.readable.toSeq.sorted.mkString(", ")}"
          )
      val dataset =
        if (p.sourceDataset == null)
          one(MISSING_PROVENANCE, "provenance.sourceDataset", "is required")
        else Vector.empty
      val run =
        if (p.runId == null || p.runId.trim.isEmpty) required("runId", p.runId)
        else id("provenance.runId", p.runId, IdFormat.isRunId, "run ID")
      val hash = p.textHash.toVector.flatMap(h =>
        id(
          "provenance.textHash",
          h,
          IdFormat.isTextHash,
          "text hash (sha256: and 64 lowercase hex)"
        )
      )
      val output = nonBlankOpt("provenance.outputPath", p.outputPath)
      val counters =
        Option(p.counters).toVector
          .flatMap(_.toVector.sortBy(_._1))
          .flatMap((k, n) => nonNegative(s"provenance.counters.$k", n))
      version ++ dataset ++ required("sourceVersion", p.sourceVersion) ++
        required("sourceRecordId", p.sourceRecordId) ++ required("inputPath", p.inputPath) ++
        required("ruleVersion", p.ruleVersion) ++ run ++ hash ++ output ++ counters
    }

  /** The mention ID must be well formed and equal the hash of work ID and ordinal. */
  def mentionId(path: String, mentionId: String, workId: String, ordinal: Int): Vector[Violation] =
    if (!IdFormat.isMentionId(mentionId)) one(MALFORMED_ID, path, "is not a valid mention ID")
    else if (
      IdFormat.isWorkId(workId) && ordinal >= 0 && StableIds
        .mentionId(workId, ordinal) != Right(mentionId)
    )
      one(MALFORMED_ID, path, "does not equal the mention ID of workId and ordinal")
    else Vector.empty
}

object Validator {

  import Check.*

  /** The arXiv ID rule of `WorkRecord.arxivId`; also the Neptune CSV check (`NeptuneCsv`). */
  private[core] val ArxivRe =
    "^(?:[0-9]{4}\\.[0-9]{4,5}|[a-z]+(?:-[a-z]+)*(?:\\.[A-Z]{2})?/[0-9]{7})(?:v[0-9]+)?$".r

  /** The `Institution.countryCode` rule (ISO 3166-1 alpha-2, upper case); also the Neptune CSV
    * check (`NeptuneCsv`).
    */
  private[core] val CountryRe = "^[A-Z]{2}$".r
  private val Epsilon = 1e-9

  private def v(code: ViolationCode, path: String, message: String): Vector[Violation] =
    Vector(Violation(code, path, message))

  private def entries(path: String, m: Map[String, String]): Vector[Violation] =
    keys(path, m)

  /** Validates external IDs of the schemes core knows (`orcid`, `openalex`); other schemes only
    * need a non-blank value. They must be stored bare and canonical, as the ID functions produce
    * them, so exact-string blocking never splits one identifier into several keys. When the owning
    * researcher's own ID is of the same scheme, the two must agree.
    */
  private def knownExternalIds(
      externalIds: Map[String, String],
      researcherId: Option[String]
  ): Vector[Violation] =
    externalIds.toVector.sortBy(_._1).flatMap {
      case ("orcid", value) =>
        val own = researcherId.filter(_.startsWith("orcid:")).map(_.stripPrefix("orcid:"))
        if (value == null || StableIds.canonicalOrcid(value) != Right(value))
          v(MALFORMED_ID, "externalIds.orcid", "must be a bare, canonical ORCID iD")
        else if (own.exists(_ != value))
          v(INCONSISTENT_RECORD, "externalIds.orcid", "does not equal the ORCID iD of researcherId")
        else Vector.empty
      case ("openalex", value) =>
        val own = researcherId.filter(_.startsWith("openalex:")).map(_.stripPrefix("openalex:"))
        if (value == null || !IdFormat.isBareOpenAlexAuthor(value))
          v(
            MALFORMED_ID,
            "externalIds.openalex",
            "must be a bare OpenAlex author ID (A and digits)"
          )
        else if (own.exists(_ != value))
          v(
            INCONSISTENT_RECORD,
            "externalIds.openalex",
            "does not equal the OpenAlex ID of researcherId"
          )
        else Vector.empty
      case _ => Vector.empty
    }

  // ---- provenance, mention, work ---------------------------------------------------------------

  /** A provenance on its own: complete, with a schema version of any known contract. */
  given provenanceValidator: Validator[Provenance] = p =>
    Check.provenance(p, SchemaVersion("any", SchemaVersions.allKnown.flatMap(_.readable).toSet))

  given mentionValidator: Validator[AuthorMention] = m =>
    id("workId", m.workId, IdFormat.isWorkId, "work ID") ++
      mentionId("mentionId", m.mentionId, m.workId, m.ordinal) ++
      (if (m.ordinal < 0) v(INVALID_VALUE, "ordinal", "must not be negative") else Vector.empty) ++
      nonBlank("rawName", m.rawName) ++ nonBlank("normalizedName", m.normalizedName) ++
      m.orcid.toVector.flatMap(o =>
        if (StableIds.canonicalOrcid(o) == Right(o)) Vector.empty
        else
          v(
            MALFORMED_ID,
            "orcid",
            "must be a bare ORCID iD NNNN-NNNN-NNNN-NNNX with upper-case X and a valid check digit (see StableIds.canonicalOrcid)"
          )
      ) ++
      entries("externalIds", m.externalIds) ++ knownExternalIds(m.externalIds, None) ++
      nonBlankOpt("affiliationRaw", m.affiliationRaw) ++
      Check.provenance(m.provenance, SchemaVersions.AuthorMention)

  given workValidator: Validator[WorkRecord] = w => {
    val authors = w.authors.zipWithIndex.flatMap { (m, i) =>
      val path = s"authors[$i]"
      if (m == null) v(MISSING_FIELD, path, "is required")
      else
        at(path, mentionValidator.validate(m)) ++
          (if (m.workId != w.workId)
             v(INCONSISTENT_RECORD, s"$path.workId", "must equal the work's workId")
           else Vector.empty) ++
          (if (m.ordinal != i) v(INCONSISTENT_RECORD, s"$path.ordinal", s"must equal its index $i")
           else Vector.empty)
    }
    val source =
      if (w.provenance == null) Vector.empty
      else
        (if (w.provenance.sourceDataset != w.source)
           v(INCONSISTENT_RECORD, "provenance.sourceDataset", "must equal source")
         else Vector.empty) ++
          (if (w.provenance.sourceRecordId != w.sourceRecordId)
             v(INCONSISTENT_RECORD, "provenance.sourceRecordId", "must equal sourceRecordId")
           else Vector.empty)
    id("workId", w.workId, IdFormat.isWorkId, "work ID") ++
      (if (w.source == null) v(MISSING_FIELD, "source", "is required") else Vector.empty) ++
      nonBlank("sourceRecordId", w.sourceRecordId) ++ nonBlank("title", w.title) ++
      nonBlank("normalizedTitle", w.normalizedTitle) ++ year("year", w.year) ++
      idOpt("venueId", w.venueId, IdFormat.isVenueId, "venue ID") ++
      w.doi.toVector.flatMap(d =>
        if (Doi.isCanonical(d)) Vector.empty
        else v(INVALID_VALUE, "doi", "must be a canonical DOI: bare, decoded, lower-case (see Doi)")
      ) ++
      w.arxivId.toVector.flatMap(a =>
        if (ArxivRe.matches(a)) Vector.empty else v(INVALID_VALUE, "arxivId", "is not an arXiv ID")
      ) ++ authors ++ nonBlankOpt("abstractTextRef", w.abstractTextRef) ++
      Check.provenance(w.provenance, SchemaVersions.Work) ++ source ++ workIdTies(w)
  }

  /** The work ID must agree with the DOI field and the source record where they overlap. A fallback
    * `scw-v1` ID and a namespace other than `doi` or the source's own are not tied.
    */
  private def workIdTies(w: WorkRecord): Vector[Violation] =
    if (!IdFormat.isWorkId(w.workId) || w.source == null) Vector.empty
    else {
      val ns = w.workId.takeWhile(_ != ':')
      if (ns == "doi")
        w.doi match {
          case Some(d) if Doi.isCanonical(d) =>
            if (StableIds.workIdOfCanonicalDoi(d) == w.workId) Vector.empty
            else v(INCONSISTENT_RECORD, "workId", "does not equal the work ID of the doi field")
          case Some(_) => Vector.empty // the doi field is reported on its own
          case None    => v(INCONSISTENT_RECORD, "workId", "is a DOI work ID but doi is absent")
        }
      else if (ns == w.source.id && w.sourceRecordId != null)
        if (StableIds.workId(ns, w.sourceRecordId) == Right(w.workId)) Vector.empty
        else v(INCONSISTENT_RECORD, "workId", "does not equal the work ID of sourceRecordId")
      else Vector.empty
    }

  // ---- researchers, authorship, teams --------------------------------------------------------

  given researcherValidator: Validator[CanonicalResearcher] = r =>
    id("researcherId", r.researcherId, IdFormat.isResearcherId, "researcher ID") ++
      nonBlank("displayName", r.displayName) ++ nonBlank("normalizedName", r.normalizedName) ++
      entries("externalIds", r.externalIds) ++
      knownExternalIds(r.externalIds, Option(r.researcherId)) ++
      nonBlankAll("nameVariants", r.nameVariants) ++
      ids("affiliationIds", r.affiliationIds, IdFormat.isInstitutionId, "institution ID") ++
      (if (r.mentionIds.isEmpty) v(INVALID_VALUE, "mentionIds", "must list at least one mention")
       else Vector.empty) ++
      ids("mentionIds", r.mentionIds, IdFormat.isMentionId, "mention ID") ++
      distinct("mentionIds", r.mentionIds) ++ confidence(
        "identityConfidence",
        r.identityConfidence
      ) ++
      nonBlank("resolutionPolicyVersion", r.resolutionPolicyVersion) ++
      Check.provenance(r.provenance, SchemaVersions.CanonicalResearcher)

  given authorshipValidator: Validator[AuthorshipRecord] = a =>
    id("workId", a.workId, IdFormat.isWorkId, "work ID") ++
      mentionId("mentionId", a.mentionId, a.workId, a.authorOrdinal) ++
      id("researcherId", a.researcherId, IdFormat.isResearcherId, "researcher ID") ++
      (if (a.authorOrdinal < 0) v(INVALID_VALUE, "authorOrdinal", "must not be negative")
       else Vector.empty) ++
      atLeast("teamSize", a.teamSize.toLong, 1L) ++
      (if (a.teamSize >= 1 && a.authorOrdinal >= a.teamSize)
         v(INCONSISTENT_RECORD, "authorOrdinal", "must be less than teamSize")
       else Vector.empty) ++
      year("year", a.year) ++ confidence("resolutionConfidence", a.resolutionConfidence) ++
      Check.provenance(a.provenance, SchemaVersions.AuthorshipRecord)

  given teamValidator: Validator[PublicationTeam] = t =>
    id("workId", t.workId, IdFormat.isWorkId, "work ID") ++ year("year", t.year) ++
      atLeast("authorCount", t.authorCount.toLong, 1L) ++
      ids("researcherIds", t.researcherIds, IdFormat.isResearcherId, "researcher ID") ++
      strictlyAscending("researcherIds", t.researcherIds) ++
      ids("unresolvedMentionIds", t.unresolvedMentionIds, IdFormat.isMentionId, "mention ID") ++
      distinct("unresolvedMentionIds", t.unresolvedMentionIds) ++
      (if (t.authorCount >= 1 && t.researcherIds.size + t.unresolvedMentionIds.size > t.authorCount)
         v(
           INCONSISTENT_RECORD,
           "authorCount",
           "must be at least the resolved plus unresolved authors"
         )
       else Vector.empty) ++
      Check.provenance(t.provenance, SchemaVersions.PublicationTeam)

  // ---- coauthor pairs and edges --------------------------------------------------------------

  given pairCandidateValidator: Validator[CoauthorPairCandidate] = c =>
    id("researcherA", c.researcherA, IdFormat.isResearcherId, "researcher ID") ++
      id("researcherB", c.researcherB, IdFormat.isResearcherId, "researcher ID") ++
      PairOrder.check("researcherA", c.researcherA, c.researcherB) ++
      id("workId", c.workId, IdFormat.isWorkId, "work ID") ++ year("year", c.year) ++
      atLeast("teamSize", c.teamSize.toLong, 2L) ++
      CoauthorPairCandidate.positionViolations(c.authorPositionA, c.authorPositionB, c.teamSize) ++
      Check.provenance(c.provenance, SchemaVersions.CoauthorPairCandidate)

  given coauthorEdgeValidator: Validator[CoauthorEdge] = e => {
    val edgeId =
      if (!IdFormat.isCoauthorEdgeId(e.edgeId))
        v(MALFORMED_ID, "edgeId", "is not a valid coauthor edge ID")
      else if (
        e.window != null && StableIds.coauthorEdgeId(
          e.researcherA,
          e.researcherB,
          e.window,
          e.policyVersion
        ) != Right(e.edgeId)
      )
        v(MALFORMED_ID, "edgeId", "does not equal the hash of the pair, window, and policyVersion")
      else Vector.empty
    val years =
      (if (e.firstCollaborationYear > e.lastCollaborationYear)
         v(
           INVALID_TIME_WINDOW,
           "firstCollaborationYear",
           "first collaboration year exceeds the last"
         )
       else Vector.empty) ++
        TimeWindow.yearRange("firstCollaborationYear", e.firstCollaborationYear) ++
        TimeWindow.yearRange("lastCollaborationYear", e.lastCollaborationYear) ++
        (if (e.window != null && e.firstCollaborationYear < e.window.startYear)
           v(INCONSISTENT_RECORD, "firstCollaborationYear", "is before the window start")
         else Vector.empty) ++
        (if (e.window != null && e.lastCollaborationYear > e.window.endYear)
           v(INCONSISTENT_RECORD, "lastCollaborationYear", "is after the window end")
         else Vector.empty)
    val works =
      (if (e.representativeWorkIds.isEmpty)
         v(INVALID_VALUE, "representativeWorkIds", "must list at least one work")
       else Vector.empty) ++
        ids("representativeWorkIds", e.representativeWorkIds, IdFormat.isWorkId, "work ID") ++
        strictlyAscending("representativeWorkIds", e.representativeWorkIds) ++
        (if (e.representativeWorkIds.size.toLong > e.jointPublicationCount)
           v(
             INCONSISTENT_RECORD,
             "representativeWorkIds",
             "lists more works than jointPublicationCount"
           )
         else Vector.empty)
    id("researcherA", e.researcherA, IdFormat.isResearcherId, "researcher ID") ++
      id("researcherB", e.researcherB, IdFormat.isResearcherId, "researcher ID") ++
      PairOrder.check("researcherA", e.researcherA, e.researcherB) ++ edgeId ++
      nonBlank("policyVersion", e.policyVersion) ++
      atLeast("jointPublicationCount", e.jointPublicationCount, 1L) ++ years ++ works ++
      Check.provenance(e.provenance, SchemaVersions.CoauthorEdge)
  }

  // ---- metrics ---------------------------------------------------------------------------------

  given metricsValidator: Validator[ResearcherMetrics] = m => {
    val bridge =
      (m.bridgeScore, m.bridgeAlgorithm) match {
        case (Some(s), Some(a)) =>
          nonNegative("bridgeScore", s) ++ nonBlank("bridgeAlgorithm", a)
        case (Some(_), None) =>
          v(INCONSISTENT_RECORD, "bridgeScore", "needs bridgeAlgorithm to name the measure")
        case (None, Some(_)) =>
          v(INCONSISTENT_RECORD, "bridgeAlgorithm", "needs bridgeScore, or must be absent")
        case (None, None) => Vector.empty
      }
    val relations =
      (if (m.distinctCoauthorCount > m.totalCoauthorOccurrences)
         v(INCONSISTENT_RECORD, "distinctCoauthorCount", "exceeds totalCoauthorOccurrences")
       else Vector.empty) ++
        (if (m.maximumCoauthorsOnOnePaper > m.totalCoauthorOccurrences)
           v(INCONSISTENT_RECORD, "maximumCoauthorsOnOnePaper", "exceeds totalCoauthorOccurrences")
         else Vector.empty) ++
        (if (
           m.averageCoauthorsPerPaper.isFinite && m.averageCoauthorsPerPaper > m.maximumCoauthorsOnOnePaper + Epsilon
         )
           v(INCONSISTENT_RECORD, "averageCoauthorsPerPaper", "exceeds maximumCoauthorsOnOnePaper")
         else Vector.empty) ++
        (if (m.weightedDegree.isFinite && m.weightedDegree + Epsilon < m.distinctCoauthorCount)
           v(
             INCONSISTENT_RECORD,
             "weightedDegree",
             "is below distinctCoauthorCount (each coauthor weighs at least 1)"
           )
         else Vector.empty)
    id("researcherId", m.researcherId, IdFormat.isResearcherId, "researcher ID") ++
      nonNegative("publicationCount", m.publicationCount) ++
      nonNegative("distinctCoauthorCount", m.distinctCoauthorCount) ++
      nonNegative("totalCoauthorOccurrences", m.totalCoauthorOccurrences) ++
      nonNegative("averageCoauthorsPerPaper", m.averageCoauthorsPerPaper) ++
      nonNegative("maximumCoauthorsOnOnePaper", m.maximumCoauthorsOnOnePaper) ++
      ids("maximumTeamWorkIds", m.maximumTeamWorkIds, IdFormat.isWorkId, "work ID") ++
      nonNegative("weightedDegree", m.weightedDegree) ++ nonBlank("componentId", m.componentId) ++
      atLeast("componentSize", m.componentSize, 1L) ++ nonBlankOpt("communityId", m.communityId) ++
      bridge ++
      m.coreness.toVector.flatMap(c => atLeast("coreness", c.toLong, 0L)) ++
      TimeWindow.check("window", m.windowStartYear, m.windowEndYear) ++ relations ++
      nonBlank("metricVersion", m.metricVersion) ++
      Check.provenance(m.provenance, SchemaVersions.ResearcherMetrics)
  }

  // ---- venue, institution, topic -----------------------------------------------------------------

  given venueValidator: Validator[Venue] = x =>
    id("venueId", x.venueId, IdFormat.isVenueId, "venue ID") ++ nonBlank("name", x.name) ++
      nonBlank("normalizedName", x.normalizedName) ++ entries("externalIds", x.externalIds) ++
      Check.provenance(x.provenance, SchemaVersions.Venue)

  given institutionValidator: Validator[Institution] = x =>
    id("institutionId", x.institutionId, IdFormat.isInstitutionId, "institution ID") ++
      nonBlank("name", x.name) ++ nonBlank("normalizedName", x.normalizedName) ++
      x.countryCode.toVector.flatMap(c =>
        if (CountryRe.matches(c)) Vector.empty
        else v(INVALID_VALUE, "countryCode", "must be two upper-case letters (ISO 3166-1 alpha-2)")
      ) ++ entries("externalIds", x.externalIds) ++
      Check.provenance(x.provenance, SchemaVersions.Institution)

  given topicValidator: Validator[Topic] = x =>
    id("topicId", x.topicId, IdFormat.isTopicId, "topic ID") ++ nonBlank("label", x.label) ++
      nonBlank("normalizedLabel", x.normalizedLabel) ++
      idOpt("parentTopicId", x.parentTopicId, IdFormat.isTopicId, "topic ID") ++
      entries("externalIds", x.externalIds) ++ Check.provenance(x.provenance, SchemaVersions.Topic)

  // ---- match candidate and decision --------------------------------------------------------------

  given candidateValidator: Validator[MatchCandidate] = c => {
    val kindOk = c.kind != null
    def end(path: String, value: String): Vector[Violation] =
      if (!kindOk) Vector.empty
      else id(path, value, c.kind.isValidId, s"${c.kind} ID")
    val candidateId =
      if (!IdFormat.isMatchCandidateId(c.candidateId))
        v(MALFORMED_ID, "candidateId", "is not a valid match candidate ID")
      else if (
        kindOk && StableIds
          .matchCandidateId(c.kind, c.leftId, c.rightId, c.blockType)
          .exists(_ != c.candidateId)
      )
        v(
          MALFORMED_ID,
          "candidateId",
          "does not equal the hash of kind, the pair, and blockType"
        )
      else Vector.empty
    val blockKey =
      nonBlank("blockKey", c.blockKey) ++
        (if (c.blockKey != null && c.blockKey.length > MatchCandidate.MaxBlockKeyLength)
           v(
             INVALID_VALUE,
             "blockKey",
             s"must not exceed ${MatchCandidate.MaxBlockKeyLength} characters"
           )
         else Vector.empty)
    val blockType =
      if (MatchCandidate.isValidBlockType(c.blockType)) Vector.empty
      else v(INVALID_VALUE, "blockType", "must match [A-Z][A-Z0-9_]{0,63}")
    val features =
      c.features.toVector.sortBy(_._1).flatMap { (k, x) =>
        (if (k == null || k.trim.isEmpty) v(INVALID_VALUE, "features", "keys must not be blank")
         else Vector.empty) ++ finite(s"features.$k", x)
      }
    (if (kindOk) Vector.empty else v(MISSING_FIELD, "kind", "is required")) ++
      end("leftId", c.leftId) ++ end("rightId", c.rightId) ++
      (if (c.leftId != null && c.rightId != null)
         PairOrder.check("leftId", c.leftId, c.rightId)
       else Vector.empty) ++ candidateId ++ blockKey ++ blockType ++
      atLeast("blockSize", c.blockSize.toLong, 2L) ++ features ++
      nonBlank("featureVersion", c.featureVersion) ++
      Check.provenance(c.provenance, SchemaVersions.MatchCandidate)
  }

  // ---- work-topic link and author enrichment ---------------------------------------------------

  given workTopicLinkValidator: Validator[WorkTopicLink] = l =>
    id("workId", l.workId, IdFormat.isWorkId, "work ID") ++
      id("topicId", l.topicId, IdFormat.isTopicId, "topic ID") ++
      l.score.toVector.flatMap(s =>
        if (s.isNaN || s.isInfinite) v(INVALID_VALUE, "score", "must be a finite number")
        else confidence("score", s)
      ) ++
      l.rank.toVector.flatMap(r => atLeast("rank", r.toLong, 0L)) ++
      Check.provenance(l.provenance, SchemaVersions.WorkTopicLink)

  private def affiliationValidator(a: AuthorAffiliation): Vector[Violation] =
    id("institutionId", a.institutionId, IdFormat.isInstitutionId, "institution ID") ++
      a.years.zipWithIndex.flatMap((y, i) => TimeWindow.yearRange(s"years[$i]", y)) ++
      (if (a.years.sliding(2).forall(p => p.size < 2 || p(0) < p(1))) Vector.empty
       else v(INCONSISTENT_RECORD, "years", "must be strictly ascending"))

  given authorEnrichmentValidator: Validator[AuthorEnrichment] = e => {
    val sourceId =
      if (e.source == null) Vector.empty
      else if (e.source == SourceType.OPENALEX)
        id(
          "sourceAuthorId",
          e.sourceAuthorId,
          IdFormat.isBareOpenAlexAuthor,
          "bare OpenAlex author ID (A and digits)"
        )
      else nonBlank("sourceAuthorId", e.sourceAuthorId)
    val agreement =
      if (e.provenance == null) Vector.empty
      else
        (if (e.source != null && e.provenance.sourceDataset != e.source)
           v(INCONSISTENT_RECORD, "provenance.sourceDataset", "must equal source")
         else Vector.empty) ++
          (if (e.provenance.sourceRecordId != e.sourceAuthorId)
             v(INCONSISTENT_RECORD, "provenance.sourceRecordId", "must equal sourceAuthorId")
           else Vector.empty)
    val affiliations = e.affiliations.zipWithIndex.flatMap { (a, i) =>
      if (a == null) v(MISSING_FIELD, s"affiliations[$i]", "is required")
      else at(s"affiliations[$i]", affiliationValidator(a))
    }
    (if (e.source == null) v(MISSING_FIELD, "source", "is required") else Vector.empty) ++
      sourceId ++ nonBlank("displayName", e.displayName) ++
      nonBlankAll("nameAlternatives", e.nameAlternatives) ++
      e.orcid.toVector.flatMap(o =>
        if (StableIds.canonicalOrcid(o) == Right(o)) Vector.empty
        else
          v(
            MALFORMED_ID,
            "orcid",
            "must be a bare ORCID iD NNNN-NNNN-NNNN-NNNX with upper-case X and a valid check digit (see StableIds.canonicalOrcid)"
          )
      ) ++
      ids("institutionIds", e.institutionIds, IdFormat.isInstitutionId, "institution ID") ++
      distinct("institutionIds", e.institutionIds) ++
      ids("topicIds", e.topicIds, IdFormat.isTopicId, "topic ID") ++
      distinct("topicIds", e.topicIds) ++ affiliations ++
      distinct(
        "affiliations",
        e.affiliations.filter(_ != null).map(_.institutionId).filter(_ != null)
      ) ++
      e.worksCount.toVector.flatMap(n => nonNegative("worksCount", n)) ++
      e.citedByCount.toVector.flatMap(n => nonNegative("citedByCount", n)) ++
      Check.provenance(e.provenance, SchemaVersions.AuthorEnrichment) ++ agreement
  }

  /** A match-decision end: blank is a missing value, anything else must be a known node ID. */
  private def nodeEnd(path: String, value: String): Vector[Violation] =
    if (value == null || value.trim.isEmpty) nonBlank(path, value)
    else id(path, value, IdFormat.isAnyNodeId, "node ID")

  given decisionValidator: Validator[MatchDecision] = d => {
    val runConsistency =
      if (d.provenance != null && IdFormat.isRunId(d.runId) && d.provenance.runId != d.runId)
        v(INCONSISTENT_RECORD, "runId", "must equal provenance.runId")
      else Vector.empty
    nodeEnd("sourceId", d.sourceId) ++ nodeEnd("targetId", d.targetId) ++
      d.features.toVector.sortBy(_._1).flatMap((k, x) => finite(s"features.$k", x)) ++
      nonBlankAll("rulesFired", d.rulesFired) ++
      (if (d.decision == null) v(MISSING_FIELD, "decision", "is required") else Vector.empty) ++
      confidence("confidence", d.confidence) ++
      (if (d.reasonCodes.isEmpty)
         v(INVALID_VALUE, "reasonCodes", "must list at least one reason code")
       else nonBlankAll("reasonCodes", d.reasonCodes)) ++
      nonBlank("policyVersion", d.policyVersion) ++
      nonBlankOpt("modelVersion", d.modelVersion) ++ nonBlankOpt(
        "promptVersion",
        d.promptVersion
      ) ++
      (if (d.decidedAt != null && Try(Instant.parse(d.decidedAt)).isSuccess) Vector.empty
       else
         v(
           INVALID_VALUE,
           "decidedAt",
           "must be an ISO-8601 UTC instant such as 2026-08-02T00:00:00Z"
         )) ++
      id("runId", d.runId, IdFormat.isRunId, "run ID") ++ runConsistency ++
      Check.provenance(d.provenance, SchemaVersions.MatchDecision)
  }

  // ---- graph -------------------------------------------------------------------------------------

  given nodeValidator: Validator[GraphNode] = n =>
    (if (n.nodeType == null) v(MISSING_FIELD, "nodeType", "is required")
     else id("nodeId", n.nodeId, IdFormat.isNodeId(n.nodeType, _), s"${n.nodeType} node ID")) ++
      nonBlankOpt("label", n.label) ++ keys("properties", n.properties) ++
      Check.provenance(n.provenance, SchemaVersions.GraphNode)

  /** The `COAUTHORED_WITH` properties of a `GraphEdge` (`GraphModel`). `representativeWorkIdsRef`
    * is the support-set pointer, the same property name as the Neptune CSV column
    * (`NeptuneCsv.CoauthoredWithEdges`) and `EdgeSupportRecord.pointer`.
    */
  private def coauthoredProperties(props: Map[String, String]): Vector[Violation] = {
    def missing(key: String) =
      v(MISSING_FIELD, s"properties.$key", "is required for COAUTHORED_WITH")
    def number(key: String): Either[Vector[Violation], Long] =
      props.get(key) match {
        case None    => Left(missing(key))
        case Some(s) =>
          Try(s.trim.toLong).toOption.toRight(
            v(INVALID_VALUE, s"properties.$key", "must be an integer")
          )
      }
    val count = number("jointPublicationCount").fold(
      identity,
      n => atLeast("properties.jointPublicationCount", n, 1L)
    )
    val first = number("firstCollaborationYear")
    val last = number("lastCollaborationYear")
    val years =
      first.fold(
        identity,
        y => TimeWindow.yearRange("properties.firstCollaborationYear", y)
      ) ++
        last.fold(
          identity,
          y => TimeWindow.yearRange("properties.lastCollaborationYear", y)
        ) ++
        ((first, last) match {
          case (Right(f), Right(l)) if f > l =>
            v(
              INVALID_TIME_WINDOW,
              "properties.firstCollaborationYear",
              "first collaboration year exceeds the last"
            )
          case _ => Vector.empty
        })
    val works =
      (props.get("representativeWorkIds"), props.get("representativeWorkIdsRef")) match {
        case (Some(list), _) =>
          val parts = list.split(",", -1).toVector.map(_.trim)
          ids("properties.representativeWorkIds", parts, IdFormat.isWorkId, "work ID")
        case (None, Some(ref)) => nonBlank("properties.representativeWorkIdsRef", ref)
        case (None, None)      =>
          v(
            MISSING_FIELD,
            "properties.representativeWorkIds",
            "or representativeWorkIdsRef is required for COAUTHORED_WITH"
          )
      }
    count ++ years ++ works
  }

  given edgeValidator: Validator[GraphEdge] = e => {
    val undirected = e.edgeType != null && e.edgeType.undirected
    val endpointFormat: String => Boolean =
      if (undirected) IdFormat.isResearcherId else IdFormat.isAnyNodeId
    def endpoint(path: String, value: String): Vector[Violation] =
      if (value == null || value.trim.isEmpty) nonBlank(path, value)
      else id(path, value, endpointFormat, if (undirected) "researcher ID" else "node ID")
    val ordering =
      if (undirected && e.fromId != null && e.toId != null)
        PairOrder.check("fromId", e.fromId, e.toId)
      else Vector.empty
    val edgeId =
      if (!IdFormat.isGraphEdgeId(e.edgeId))
        v(MALFORMED_ID, "edgeId", "is not a valid graph edge ID")
      else if (
        e.edgeType != null && StableIds
          .graphEdgeId(e.edgeType, e.fromId, e.toId, e.policyVersion, e.sourceEvidence)
          .exists(_ != e.edgeId)
      )
        v(
          MALFORMED_ID,
          "edgeId",
          "does not equal the hash of type, endpoints, policyVersion, and sourceEvidence"
        )
      else Vector.empty
    endpoint("fromId", e.fromId) ++ endpoint("toId", e.toId) ++ ordering ++
      (if (e.edgeType == null) v(MISSING_FIELD, "edgeType", "is required") else Vector.empty) ++
      nonBlank("policyVersion", e.policyVersion) ++
      (if (e.sourceEvidence.isEmpty)
         v(INVALID_VALUE, "sourceEvidence", "must list at least one source")
       else nonBlankAll("sourceEvidence", e.sourceEvidence)) ++ edgeId ++
      keys("properties", e.properties) ++
      (if (e.edgeType == GraphEdgeType.COAUTHORED_WITH) coauthoredProperties(e.properties)
       else Vector.empty) ++
      Check.provenance(e.provenance, SchemaVersions.GraphEdge)
  }

  // ---- evidence ----------------------------------------------------------------------------------

  given evidenceValidator: Validator[EvidenceItem] = e => {
    val p = e.provenance
    val validType = e.evidenceType != null
    val textHash = if (p == null) None else p.textHash.filter(IdFormat.isTextHash)
    val idCheck =
      if (!IdFormat.isEvidenceId(e.evidenceId))
        v(MALFORMED_ID, "evidenceId", "is not a valid evidence ID")
      else if (
        validType && IdFormat.evidenceSlug(e.evidenceId).contains(e.evidenceType.slug) == false
      )
        v(MALFORMED_ID, "evidenceId", s"does not name the type ${e.evidenceType}")
      else if (
        validType && e.sourceDataset != null && textHash.exists(h =>
          StableIds
            .evidenceId(e.evidenceType, e.sourceDataset, e.sourceRecordId, e.snapshot, h) != Right(
            e.evidenceId
          )
        )
      )
        v(
          MALFORMED_ID,
          "evidenceId",
          "does not equal the hash of type, dataset, record, snapshot, and text hash"
        )
      else Vector.empty
    val agreement =
      if (p == null) Vector.empty
      else
        (if (p.sourceDataset != e.sourceDataset)
           v(INCONSISTENT_RECORD, "provenance.sourceDataset", "must equal sourceDataset")
         else Vector.empty) ++
          (if (p.sourceRecordId != e.sourceRecordId)
             v(INCONSISTENT_RECORD, "provenance.sourceRecordId", "must equal sourceRecordId")
           else Vector.empty) ++
          (if (p.sourceVersion != e.snapshot)
             v(INCONSISTENT_RECORD, "provenance.sourceVersion", "must equal snapshot")
           else Vector.empty)
    val locators =
      (if (validType && e.evidenceType == EvidenceType.TEXT_CHUNK && e.chunkId.isEmpty)
         v(MISSING_FIELD, "chunkId", "is required for TEXT_CHUNK evidence")
       else Vector.empty) ++
        (if (validType && e.evidenceType == EvidenceType.GRAPH_PATH)
           e.graphPath match {
             case None => v(MISSING_FIELD, "graphPath", "is required for GRAPH_PATH evidence")
             case Some(path) if path.size < 2 =>
               v(INVALID_VALUE, "graphPath", "needs at least two nodes")
             case _ => Vector.empty
           }
         else Vector.empty) ++
        e.graphPath.toVector.flatMap(ids("graphPath", _, IdFormat.isAnyNodeId, "node ID"))
    val content =
      (if (e.text.isEmpty && e.textS3Uri.isEmpty)
         v(MISSING_FIELD, "text", "or textS3Uri is required")
       else Vector.empty) ++
        e.text.toVector.flatMap(nonBlank("text", _)) ++
        e.textS3Uri.toVector.flatMap(u =>
          if (u.startsWith("s3://") && u.trim.length > 5) Vector.empty
          else v(INVALID_VALUE, "textS3Uri", "must be an s3:// URI")
        ) ++
        (if (p == null) Vector.empty
         else if (p.textHash.isEmpty)
           v(MISSING_PROVENANCE, "provenance.textHash", "is required for evidence")
         else
           e.text.toVector.flatMap(t =>
             if (
               p.textHash.exists(IdFormat.isTextHash) && !p.textHash.contains(Hashing.textHash(t))
             )
               v(INCONSISTENT_RECORD, "provenance.textHash", "is not the sha256 of text")
             else Vector.empty
           ))
    idCheck ++ (if (validType) Vector.empty else v(MISSING_FIELD, "evidenceType", "is required")) ++
      idOpt("workId", e.workId, IdFormat.isWorkId, "work ID") ++
      (if (e.sourceDataset == null) v(MISSING_FIELD, "sourceDataset", "is required")
       else Vector.empty) ++
      nonBlank("sourceRecordId", e.sourceRecordId) ++ nonBlank("snapshot", e.snapshot) ++
      nonBlankOpt("sourceUri", e.sourceUri) ++
      idOpt("chunkId", e.chunkId, IdFormat.isChunkId, "chunk ID") ++ locators ++
      confidence("score", e.score) ++ content ++
      Check.provenance(p, SchemaVersions.EvidenceItem) ++ agreement
  }

  given bundleValidator: Validator[EvidenceBundle] = b => {
    val all = b.graphEvidence ++ b.semanticContext
    val evidenceIds = all.map(_.evidenceId)
    val bundleId =
      if (!IdFormat.isBundleId(b.bundleId)) v(MALFORMED_ID, "bundleId", "is not a valid bundle ID")
      else if (
        IdFormat.isQueryId(b.queryId) && evidenceIds.forall(IdFormat.isEvidenceId) &&
        StableIds.bundleId(b.queryId, evidenceIds) != Right(b.bundleId)
      )
        v(MALFORMED_ID, "bundleId", "does not equal the hash of queryId and the evidence IDs")
      else Vector.empty
    def section(
        name: String,
        items: Vector[EvidenceItem],
        wantGraphFact: Boolean
    ): Vector[Violation] =
      items.zipWithIndex.flatMap { (item, i) =>
        val path = s"$name[$i]"
        if (item == null) v(MISSING_FIELD, path, "is required")
        else
          at(path, evidenceValidator.validate(item)) ++
            (if (item.evidenceType != null && item.evidenceType.isGraphFact != wantGraphFact)
               v(
                 INCONSISTENT_RECORD,
                 path,
                 if (wantGraphFact) s"${item.evidenceType} is semantic context, not a graph fact"
                 else s"${item.evidenceType} is a graph fact, not semantic context"
               )
             else Vector.empty)
      }
    val confidences = b.identityConfidence.toVector.sortBy(_._1).flatMap { (k, c) =>
      confidence(s"identityConfidence.$k", c) ++
        (if (b.researcherIds.contains(k)) Vector.empty
         else v(INCONSISTENT_RECORD, "identityConfidence", s"'$k' is not in researcherIds"))
    }
    bundleId ++ id("queryId", b.queryId, IdFormat.isQueryId, "query ID") ++
      ids("researcherIds", b.researcherIds, IdFormat.isResearcherId, "researcher ID") ++
      distinct("researcherIds", b.researcherIds) ++
      section("graphEvidence", b.graphEvidence, wantGraphFact = true) ++
      section("semanticContext", b.semanticContext, wantGraphFact = false) ++
      distinct("evidenceIds", evidenceIds) ++ confidences ++
      Check.provenance(b.provenance, SchemaVersions.EvidenceBundle)
  }

  // ---- query plan, claims, response --------------------------------------------------------------

  given planValidator: Validator[QueryPlan] = q => {
    val rankingNeeded =
      if (
        q.operations.contains(QueryOperation.RESEARCHER_RANKING) && q.analysis.rankingMetric.isEmpty
      )
        v(MISSING_FIELD, "analysis.rankingMetric", "is required for RESEARCHER_RANKING")
      else Vector.empty
    id("queryId", q.queryId, IdFormat.isQueryId, "query ID") ++ nonBlank("question", q.question) ++
      (if (q.operations.isEmpty) v(INVALID_VALUE, "operations", "must list at least one operation")
       else Vector.empty) ++
      distinct("operations", q.operations.map(_.toString)) ++
      nonBlankAll("researcherNames", q.researcherNames) ++
      TimeWindow.checkOptional("constraints", q.constraints.yearFrom, q.constraints.yearTo) ++
      nonBlankAll("constraints.topics", q.constraints.topics) ++
      nonBlankAll("constraints.institutions", q.constraints.institutions) ++
      nonBlankAll("constraints.venues", q.constraints.venues) ++ rankingNeeded ++
      atLeast("retrieval.graphLimit", q.retrieval.graphLimit.toLong, 1L) ++
      atLeast("retrieval.vectorLimit", q.retrieval.vectorLimit.toLong, 1L) ++
      atLeast("retrieval.maxPathDepth", q.retrieval.maxPathDepth.toLong, 1L) ++
      nonBlank("promptVersion", q.promptVersion) ++
      Check.provenance(q.provenance, SchemaVersions.QueryPlan)
  }

  given claimValidator: Validator[AnswerClaim] = c => {
    val needsEvidence =
      c.verificationStatus == VerificationStatus.VERIFIED ||
        c.verificationStatus == VerificationStatus.PARTIALLY_SUPPORTED
    val needsUncertainty =
      c.verificationStatus != null && c.verificationStatus != VerificationStatus.VERIFIED
    id("claimId", c.claimId, IdFormat.isClaimId, "claim ID") ++ nonBlank("text", c.text) ++
      ids("evidenceIds", c.evidenceIds, IdFormat.isEvidenceId, "evidence ID") ++
      distinct("evidenceIds", c.evidenceIds) ++
      (if (needsEvidence && c.evidenceIds.isEmpty)
         v(INVALID_VALUE, "evidenceIds", s"a ${c.verificationStatus} claim must cite evidence")
       else Vector.empty) ++
      (if (c.verificationStatus == null) v(MISSING_FIELD, "verificationStatus", "is required")
       else Vector.empty) ++
      (if (needsUncertainty && c.uncertainty.forall(_.trim.isEmpty))
         v(
           MISSING_FIELD,
           "uncertainty",
           s"a ${c.verificationStatus} claim must state its uncertainty"
         )
       else Vector.empty) ++
      Check.provenance(c.provenance, SchemaVersions.AnswerClaim)
  }

  private def researcherAnswer(r: ResearcherAnswer): Vector[Violation] =
    id("researcherId", r.researcherId, IdFormat.isResearcherId, "researcher ID") ++
      nonBlank("displayName", r.displayName) ++ nonNegative(
        "publicationCount",
        r.publicationCount
      ) ++
      nonNegative("distinctCoauthorCount", r.distinctCoauthorCount) ++
      nonNegative("weightedDegree", r.weightedDegree) ++
      nonNegative("averageCoauthorsPerPaper", r.averageCoauthorsPerPaper) ++
      nonNegative("maximumCoauthorsOnOnePaper", r.maximumCoauthorsOnOnePaper) ++
      ids("maximumTeamWorkIds", r.maximumTeamWorkIds, IdFormat.isWorkId, "work ID") ++
      nonBlank("componentId", r.componentId) ++ nonBlankOpt("communityId", r.communityId) ++
      r.bridgeMetric.toVector.flatMap(b =>
        nonBlank("bridgeMetric.name", b.name) ++ finite("bridgeMetric.value", b.value)
      ) ++
      ids("claimIds", r.claimIds, IdFormat.isClaimId, "claim ID") ++ distinct(
        "claimIds",
        r.claimIds
      )

  given responseValidator: Validator[AnswerResponse] = a => {
    val claimIds = a.claims.map(_.claimId).toSet
    val researchers = a.answer.researchers.zipWithIndex.flatMap { (r, i) =>
      val path = s"answer.researchers[$i]"
      at(path, researcherAnswer(r)) ++ r.claimIds.zipWithIndex.flatMap { (cid, j) =>
        if (claimIds.contains(cid)) Vector.empty
        else
          v(INCONSISTENT_RECORD, s"$path.claimIds[$j]", s"'$cid' is not a claim of this response")
      }
    }
    val claims =
      a.claims.zipWithIndex.flatMap((c, i) => at(s"claims[$i]", claimValidator.validate(c)))
    id("queryId", a.queryId, IdFormat.isQueryId, "query ID") ++
      (if (a.mode == AnswerResponse.SynchronousMode) Vector.empty
       else v(INVALID_VALUE, "mode", s"must be '${AnswerResponse.SynchronousMode}'")) ++
      nonBlank("answer.summary", a.answer.summary) ++ researchers ++ claims ++
      distinct("claims", a.claims.map(_.claimId)) ++
      nonBlank("links.evidence", a.links.evidence) ++ nonBlank("links.explain", a.links.explain) ++
      Check.provenance(a.provenance, SchemaVersions.AnswerResponse)
  }
}
