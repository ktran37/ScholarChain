package org.scholarchain.core

import java.util.Locale

import ViolationCode.*

/** Stable identifier functions. Each is pure and deterministic: the result depends only on the
  * arguments, never on a clock, a random source, or process state. Each returns a `Violation` (code
  * `MALFORMED_ID`, or `INVALID_PAIR_ORDER` for a self pair) instead of throwing, so jobs can count
  * rejects. Hashed IDs use `Hashing.hash32` with the tag shown.
  *
  * {{{
  * work          <ns>:<percent-encoded source ID>        (doi values lower-cased)
  *               fallback  scw-v1:hash32("work-fallback/v1", normalizedTitle, year|"-", firstAuthorKey)
  * researcher    orcid:<validated iD> | openalex:A<n> | s2author:<n>      (validated external ID)
  *               scid-v1:hash32("scid/v1", anchorKey)                      (ScholarChain identity)
  * mention       am-v1:hash32("mention/v1", workId, ordinal)
  * coauthor edge coedge-v1:hash32("coauthor-edge/v1", a, b, window.label, policyVersion)
  *               with (a, b) the canonical order of the two researcher IDs
  * match candidate  mc-v1:hash32("match-candidate/v1", kind, a, b, blockType)
  *               with (a, b) the canonical order of the two mention or work IDs
  * resolution decision  rd-v1:hash32("resolution-decision/v1", task, a, b, policyVersion)
  *               with (a, b) the canonical order of the two endpoint IDs
  * canonical link  cl-v1:hash32("canonical-link/v1", task, canonicalId, memberId, policyVersion)
  * component     comp-v1:hash32("component/v1", window.label, policyVersion, anchor)
  *               anchor = the smallest member researcher ID in `PairOrder` order
  * community     comm-v1:hash32("community/v1", window.label, policyVersion, algorithm, anchor)
  *               anchor = the smallest member researcher ID in `PairOrder` order
  * path evidence path-v1:hash32("path-evidence/v1", source, target, window.label, policyVersion,
  *               depthBound)                    (ordered query: source first, NOT canonicalised)
  * summary       sum-v1:hash32("semantic-summary/v1", kind, templateId, templateVersion,
  *               policyVersion, window.label|"-", n, s1..sn)  (sorted, de-duplicated subject IDs)
  * graph edge    ge-v1:hash32("graph-edge/v1", edgeType, from, to, policyVersion, n, e1..en)
  *               undirected types use the canonical endpoint order; e1..en are the sorted,
  *               de-duplicated source-evidence keys
  * AUTHORED edge graph edge ID of (AUTHORED, researcherId, workId, policyVersion, [mentionId])
  * PUBLISHED_IN edge  graph edge ID of (PUBLISHED_IN, workId, venueId, policyVersion, [workId])
  * HAS_TOPIC edge     graph edge ID of (HAS_TOPIC, workId, topicId, policyVersion, [workId, source id])
  * AFFILIATED_WITH edge  graph edge ID of (AFFILIATED_WITH, researcherId, institutionId,
  *               policyVersion, [source-evidence pointer])   (see AffiliationEdge.sourceEvidenceKey)
  * evidence      ev-<type slug>-hash32("evidence/v1", type, dataset id, sourceRecordId, snapshot, textHash)
  * chunk/profile chunk-v1:hash32("chunk/v1", entityId, sourceVersion, documentType, ordinal|"-", textHash)
  * bundle        eb-hash32("bundle/v1", queryId, n, e1..en)             (sorted, de-duplicated evidence IDs)
  * evidence lookup key  el-hash32("evidence-lookup/v1", principal, evidenceId)
  *               (the `lookupKey` of the `EvidenceLookup` table; principal hashed exactly as given)
  * run           run-hash32("run/v1", jobName, codeVersion, inputDigest, configDigest, attempt)
  * venue/institution/topic fallback  <kind>-v1:hash32("synthetic-entity/v1", kind, normalizedName)
  * snapshot      snapshot:<dataset id>@<percent-encoded version>
  * }}}
  *
  * A run ID names the run manifest key (job, code, inputs, configuration, attempt); it carries no
  * timestamp. A second run of the same key is a new `attempt`.
  */
object StableIds {

  private val MaxPart = 512
  private val NamespaceOk = "^[a-z][a-z0-9-]{0,31}$".r
  private val OpenAlexUrl = "(?i)^https?://openalex\\.org/".r

  private def bad[A](path: String, msg: String): Either[Violation, A] =
    Left(Violation(MALFORMED_ID, path, msg))

  private def nonBlank(path: String, s: String): Either[Violation, String] =
    if (s == null || s.trim.isEmpty) bad(path, "must not be blank")
    else if (s.length > MaxPart) bad(path, s"must not exceed $MaxPart characters")
    else if (!Percent.isWellFormed(s)) bad(path, "must not contain an unpaired surrogate")
    else Right(s)

  private def allOf(checks: Either[Violation, Any]*): Either[Violation, Unit] =
    checks.collectFirst { case Left(v) => v }.toLeft(())

  // ---- work and researcher IDs -----------------------------------------------------------------

  /** Work ID: `namespace` plus the authoritative source ID.
    *   - `doi`: the source ID goes through `Doi.canonical` (a `doi.org` or `dx.doi.org` URL prefix,
    *     or a leading `doi:` scheme in any case, is stripped once; then percent-decoded once and
    *     lower-cased), so every spelling of a DOI gives one ID;
    *   - `openalex`: an `https://openalex.org/` or `http://openalex.org/` prefix is stripped;
    *   - any other namespace: the trimmed source ID.
    * The value is then percent-encoded for the ID alphabet.
    */
  def workId(namespace: String, sourceId: String): Either[Violation, String] =
    for {
      ns <- Either.cond(
        namespace != null && NamespaceOk.matches(namespace),
        namespace,
        Violation(MALFORMED_ID, "namespace", "must match [a-z][a-z0-9-]{0,31}")
      )
      raw <- nonBlank("sourceId", sourceId)
      value <- ns match {
        case "doi"      => Doi.canonical(raw).left.map(_.copy(path = "sourceId"))
        case "openalex" => Right(OpenAlexUrl.replaceFirstIn(raw.trim, ""))
        case _          => Right(raw.trim)
      }
      id = s"$ns:${Percent.encode(value)}"
      checked <- Either.cond(
        IdFormat.isWorkId(id),
        id,
        Violation(MALFORMED_ID, "workId", s"'$id' is not a valid work ID")
      )
    } yield checked

  /** The work ID of an already canonical DOI (no URL stripping or decoding). */
  private[core] def workIdOfCanonicalDoi(doi: String): String = "doi:" + Percent.encode(doi)

  /** Work ID for a work with no authoritative source ID. */
  def workIdFromTitle(
      normalizedTitle: String,
      year: Option[Int],
      firstAuthorKey: String
  ): Either[Violation, String] =
    for {
      title <- nonBlank("normalizedTitle", normalizedTitle)
      author <- nonBlank("firstAuthorKey", firstAuthorKey)
    } yield "scw-v1:" + Hashing.hash32(
      "work-fallback/v1",
      title,
      year.fold("-")(_.toString),
      author
    )

  /** The canonical form of an ORCID iD: bare `NNNN-NNNN-NNNN-NNNX` with an upper-case `X` and a
    * valid check digit (ISO 7064 mod 11-2). Accepts surrounding whitespace, a lower-case `x`, and
    * the `https://orcid.org/` or `http://orcid.org/` prefix; all of them give the same result. This
    * is the one function that normalises an ORCID iD, and the form every record stores.
    */
  def canonicalOrcid(orcid: String): Either[Violation, String] = {
    val bare = Option(orcid).map(
      _.trim
        .stripPrefix("https://orcid.org/")
        .stripPrefix("http://orcid.org/")
        .toUpperCase(Locale.ROOT)
    )
    bare match {
      case Some(id) if IdFormat.isResearcherId("orcid:" + id) => Right(id)
      case _ => bad("orcid", "not a valid ORCID iD (NNNN-NNNN-NNNN-NNNX with a valid check digit)")
    }
  }

  /** `orcid:` plus the canonical ORCID iD (see `canonicalOrcid`). */
  def orcidId(orcid: String): Either[Violation, String] = canonicalOrcid(orcid).map("orcid:" + _)

  /** `openalex:` plus an OpenAlex author ID (`A` and digits). */
  def openAlexResearcherId(authorId: String): Either[Violation, String] = {
    val bare = Option(authorId).map(a => OpenAlexUrl.replaceFirstIn(a.trim, ""))
    bare.map("openalex:" + _) match {
      case Some(id) if IdFormat.isResearcherId(id) => Right(id)
      case _ => bad("authorId", "not an OpenAlex author ID (A followed by digits)")
    }
  }

  /** `openalex:` plus an OpenAlex topic ID (`T<digits>`) or a topic hierarchy level
    * (`subfields/<digits>`, `fields/<digits>`, `domains/<digits>`), with an `openalex.org` URL
    * prefix stripped. Concepts, keywords and publishers are not topic IDs (see `IdFormat`).
    */
  def openAlexTopicId(raw: String): Either[Violation, String] = {
    val bare = Option(raw).map(r => OpenAlexUrl.replaceFirstIn(r.trim, ""))
    bare.map("openalex:" + _) match {
      case Some(id) if IdFormat.isTopicId(id) => Right(id)
      case _                                  =>
        bad("topic", "not an OpenAlex topic ID (T<digits>, subfields/<n>, fields/<n>, domains/<n>)")
    }
  }

  /** `s2author:` plus a Semantic Scholar author ID (digits). */
  def semanticScholarResearcherId(authorId: String): Either[Violation, String] = {
    val id = "s2author:" + Option(authorId).map(_.trim).getOrElse("")
    if (IdFormat.isResearcherId(id)) Right(id)
    else bad("authorId", "not a Semantic Scholar author ID (digits)")
  }

  /** Versioned ScholarChain identity ID, for a researcher with no validated external identifier.
    * `anchorKey` must be chosen deterministically by the entity-resolution policy (for example the
    * smallest mention ID in the cluster).
    */
  def identityId(anchorKey: String): Either[Violation, String] =
    nonBlank("anchorKey", anchorKey).map(k => "scid-v1:" + Hashing.hash32("scid/v1", k))

  def mentionId(workId: String, ordinal: Int): Either[Violation, String] =
    for {
      _ <- Either.cond(
        IdFormat.isWorkId(workId),
        (),
        Violation(MALFORMED_ID, "workId", "not a valid work ID")
      )
      _ <- Either.cond(
        ordinal >= 0,
        (),
        Violation(MALFORMED_ID, "ordinal", "must not be negative")
      )
    } yield "am-v1:" + Hashing.hash32("mention/v1", workId, ordinal.toString)

  /** The author-mention ID the entity resolver gives one position of one SOURCE RECORD: the
    * `memberId` of a `RESEARCHER_IDENTITY` `CanonicalLink` (and a decision endpoint).
    *
    * {{{
    * resolverMemberMentionId(source, sourceRecordId, position)
    *   = mentionId( workId(source.id, sourceRecordId), position - 1 )
    * }}}
    *
    * `position` is ONE-BASED (`AuthorPosition`; the resolver's `MentionIds.mentionId` takes a
    * position and converts it with `AuthorPosition.toOrdinal`). For an `AuthorMention` pass
    * `AuthorPosition.fromOrdinal(ordinal)`. The work ID is built by `workId` with the source's
    * dataset id as the namespace, so the record ID is normalized exactly as the resolver does it
    * (trimmed; for `openalex` an `openalex.org` URL prefix stripped; for `doi` the DOI made
    * canonical; percent-encoded). It is therefore NOT `mentionId("<source>:<raw record id>", ...)`
    * whenever that normalization changes the record ID, and it is not the Phase 4 mention ID
    * `mentionId(<Phase 4 work ID>, ordinal)`, whose work ID comes from the DOI or other
    * authoritative ID. A source whose dataset id is a reserved namespace (`orcid`) gives
    * `MALFORMED_ID`, as in the resolver. Mirrors entity-resolution `MentionIds.mentionId`
    * (`model/Views.scala`); a change there is a contract change here.
    */
  def resolverMemberMentionId(
      source: SourceType,
      sourceRecordId: String,
      position: Int
  ): Either[Violation, String] =
    for {
      s <- Either.cond(source != null, source, Violation(MALFORMED_ID, "source", "is required"))
      ordinal <- AuthorPosition.toOrdinal(position).left.map(_.copy(code = MALFORMED_ID))
      wid <- workId(s.id, sourceRecordId)
      id <- mentionId(wid, ordinal)
    } yield id

  // ---- edge IDs --------------------------------------------------------------------------------

  /** Coauthor edge ID. The two researcher IDs may be given in either order; the hash uses the
    * canonical order, so one logical pair has one ID per window and policy version.
    */
  def coauthorEdgeId(
      x: String,
      y: String,
      window: TimeWindow,
      policyVersion: String
  ): Either[Violation, String] =
    for {
      _ <- allOf(
        Either.cond(
          IdFormat.isResearcherId(x),
          (),
          Violation(MALFORMED_ID, "researcherA", "not a valid researcher ID")
        ),
        Either.cond(
          IdFormat.isResearcherId(y),
          (),
          Violation(MALFORMED_ID, "researcherB", "not a valid researcher ID")
        )
      )
      policy <- nonBlank("policyVersion", policyVersion)
      pair <- PairOrder.canonical(x, y)
    } yield "coedge-v1:" + Hashing.hash32(
      "coauthor-edge/v1",
      pair._1,
      pair._2,
      window.label,
      policy
    )

  /** Match candidate ID: `mc-v1:hash32("match-candidate/v1", kind, a, b, blockType)` with `(a, b)`
    * the canonical order of the two IDs. The IDs may be given in either order; each must be a valid
    * ID of `kind` (mention ID for `RESEARCHER_MENTION`, work ID for `WORK`). `blockType` must be a
    * valid block type (`MatchCandidate.isValidBlockType`). One logical pair has one ID per block
    * type; the same pair found by two block types has two candidates.
    */
  def matchCandidateId(
      kind: MatchCandidateKind,
      x: String,
      y: String,
      blockType: String
  ): Either[Violation, String] =
    for {
      k <- Either.cond(
        kind != null,
        kind,
        Violation(MALFORMED_ID, "kind", "is required")
      )
      _ <- allOf(
        Either.cond(
          k.isValidId(x),
          (),
          Violation(MALFORMED_ID, "leftId", s"not a valid ${k} ID")
        ),
        Either.cond(
          k.isValidId(y),
          (),
          Violation(MALFORMED_ID, "rightId", s"not a valid ${k} ID")
        ),
        Either.cond(
          MatchCandidate.isValidBlockType(blockType),
          (),
          Violation(MALFORMED_ID, "blockType", "not a valid block type")
        )
      )
      pair <- PairOrder.canonical(x, y)
    } yield "mc-v1:" + Hashing.hash32("match-candidate/v1", k.toString, pair._1, pair._2, blockType)

  /** Resolution decision ID: `rd-v1:hash32("resolution-decision/v1", task, a, b, policyVersion)`
    * with `(a, b)` the canonical order of the two endpoint IDs. Each must be a valid endpoint of
    * `task` (`ResolutionTask.isValidEndpoint`). One logical pair has one decision ID per task and
    * policy version.
    */
  def resolutionDecisionId(
      task: ResolutionTask,
      x: String,
      y: String,
      policyVersion: String
  ): Either[Violation, String] =
    for {
      t <- Either.cond(task != null, task, Violation(MALFORMED_ID, "task", "is required"))
      _ <- allOf(
        Either.cond(
          t.isValidEndpoint(x),
          (),
          Violation(MALFORMED_ID, "leftId", s"not a valid $t endpoint ID")
        ),
        Either.cond(
          t.isValidEndpoint(y),
          (),
          Violation(MALFORMED_ID, "rightId", s"not a valid $t endpoint ID")
        )
      )
      policy <- nonBlank("policyVersion", policyVersion)
      pair <- PairOrder.canonical(x, y)
    } yield "rd-v1:" + Hashing.hash32(
      "resolution-decision/v1",
      t.toString,
      pair._1,
      pair._2,
      policy
    )

  /** Canonical link ID: `cl-v1:hash32("canonical-link/v1", task, canonicalId, memberId,
    * policyVersion)`. The canonical ID must be a canonical entity ID of `task` and the member a
    * mention ID (`RESEARCHER_IDENTITY`) or work ID (`WORK`).
    */
  def canonicalLinkId(
      task: ResolutionTask,
      canonicalId: String,
      memberId: String,
      policyVersion: String
  ): Either[Violation, String] =
    for {
      t <- Either.cond(task != null, task, Violation(MALFORMED_ID, "task", "is required"))
      _ <- allOf(
        Either.cond(
          t.isValidCanonicalId(canonicalId),
          (),
          Violation(MALFORMED_ID, "canonicalId", s"not a valid $t canonical ID")
        ),
        Either.cond(
          t match {
            case ResolutionTask.RESEARCHER_IDENTITY => IdFormat.isMentionId(memberId)
            case ResolutionTask.WORK                => IdFormat.isWorkId(memberId)
          },
          (),
          Violation(MALFORMED_ID, "memberId", s"not a valid $t member ID")
        )
      )
      policy <- nonBlank("policyVersion", policyVersion)
    } yield "cl-v1:" + Hashing.hash32(
      "canonical-link/v1",
      t.toString,
      canonicalId,
      memberId,
      policy
    )

  /** Graph edge ID. `sourceEvidence` keys (work IDs, evidence IDs, or other pointers) are sorted
    * and de-duplicated before hashing.
    */
  def graphEdgeId(
      edgeType: GraphEdgeType,
      fromId: String,
      toId: String,
      policyVersion: String,
      sourceEvidence: Seq[String]
  ): Either[Violation, String] =
    for {
      from <- nonBlank("fromId", fromId)
      to <- nonBlank("toId", toId)
      policy <- nonBlank("policyVersion", policyVersion)
      evidence = sourceEvidence.distinct.sorted
      _ <- evidence.map(nonBlank("sourceEvidence", _)).collectFirst { case Left(v) => v }.toLeft(())
      ends <- if (edgeType.undirected) PairOrder.canonical(from, to) else Right((from, to))
    } yield {
      val head = Seq(edgeType.toString, ends._1, ends._2, policy, evidence.size.toString)
      "ge-v1:" + Hashing.hash32("graph-edge/v1", (head ++ evidence)*)
    }

  /** AUTHORED relationship ID (the Neptune CSV `:ID` of an AUTHORED row, `NeptuneCsv`):
    * `graphEdgeId(AUTHORED, researcherId, workId, policyVersion, Seq(mentionId))`. The mention is
    * the source evidence, so each `AuthorshipRecord` (keyed by mention) has its own ID, also when
    * two mentions of one work resolve to one researcher. `policyVersion` is the run's graph policy
    * (`LoadManifest.graphPolicyVersion`).
    */
  def authoredEdgeId(
      researcherId: String,
      workId: String,
      mentionId: String,
      policyVersion: String
  ): Either[Violation, String] =
    for {
      _ <- allOf(
        researcher("researcherId", researcherId),
        Either.cond(
          IdFormat.isWorkId(workId),
          (),
          Violation(MALFORMED_ID, "workId", "not a valid work ID")
        ),
        Either.cond(
          IdFormat.isMentionId(mentionId),
          (),
          Violation(MALFORMED_ID, "mentionId", "not a valid mention ID")
        )
      )
      id <- graphEdgeId(GraphEdgeType.AUTHORED, researcherId, workId, policyVersion, Seq(mentionId))
    } yield id

  /** PUBLISHED_IN relationship ID, as Spark builds the `published-in` `GraphEdge`:
    * `graphEdgeId(PUBLISHED_IN, workId, venueId, policyVersion, Seq(workId))`.
    */
  def publishedInEdgeId(
      workId: String,
      venueId: String,
      policyVersion: String
  ): Either[Violation, String] =
    for {
      _ <- allOf(
        Either.cond(
          IdFormat.isWorkId(workId),
          (),
          Violation(MALFORMED_ID, "workId", "not a valid work ID")
        ),
        Either.cond(
          IdFormat.isVenueId(venueId),
          (),
          Violation(MALFORMED_ID, "venueId", "not a valid venue ID")
        )
      )
      id <- graphEdgeId(GraphEdgeType.PUBLISHED_IN, workId, venueId, policyVersion, Seq(workId))
    } yield id

  /** HAS_TOPIC relationship ID of one `WorkTopicLink` (the Neptune CSV `:ID` of a HAS_TOPIC row):
    * `graphEdgeId(HAS_TOPIC, workId, topicId, policyVersion, Seq(workId, source.id))`. As for
    * PUBLISHED_IN the work is the source evidence; the link's source dataset (`source.id`, the
    * `provenance.sourceDataset` of the link) is the second key, because a `WorkTopicLink` is keyed
    * by `(workId, topicId, sourceDataset)`: two sources asserting one work-topic pair are two
    * relationships with their own score and rank. A source ID never contains `:` and a work ID
    * always does, so the two keys cannot collide. `policyVersion` is the run's graph policy
    * (`LoadManifest.graphPolicyVersion`).
    */
  def hasTopicEdgeId(
      workId: String,
      topicId: String,
      source: SourceType,
      policyVersion: String
  ): Either[Violation, String] =
    for {
      _ <- allOf(
        Either.cond(
          IdFormat.isWorkId(workId),
          (),
          Violation(MALFORMED_ID, "workId", "not a valid work ID")
        ),
        Either.cond(
          IdFormat.isTopicId(topicId),
          (),
          Violation(MALFORMED_ID, "topicId", "not a valid topic ID")
        ),
        Either.cond(source != null, (), Violation(MALFORMED_ID, "source", "is required"))
      )
      id <- graphEdgeId(
        GraphEdgeType.HAS_TOPIC,
        workId,
        topicId,
        policyVersion,
        Seq(workId, source.id)
      )
    } yield id

  /** AFFILIATED_WITH relationship ID of one `AffiliationEdge` (the Neptune CSV `:ID` of an
    * AFFILIATED_WITH row): `graphEdgeId(AFFILIATED_WITH, researcherId, institutionId,
    * policyVersion, Seq(sourceEvidence))`, with `sourceEvidence` the pointer to the one record that
    * asserts the affiliation (`AffiliationEdge.sourceEvidenceKey`). So one researcher and one
    * institution have one relationship per asserting record, as AUTHORED has one per mention.
    */
  def affiliatedWithEdgeId(
      researcherId: String,
      institutionId: String,
      sourceEvidence: String,
      policyVersion: String
  ): Either[Violation, String] =
    for {
      _ <- allOf(
        researcher("researcherId", researcherId),
        Either.cond(
          IdFormat.isInstitutionId(institutionId),
          (),
          Violation(MALFORMED_ID, "institutionId", "not a valid institution ID")
        )
      )
      id <- graphEdgeId(
        GraphEdgeType.AFFILIATED_WITH,
        researcherId,
        institutionId,
        policyVersion,
        Seq(sourceEvidence)
      )
    } yield id

  // ---- Phase 6 analytics IDs -------------------------------------------------------------------

  private def windowLabel(window: TimeWindow): Either[Violation, String] =
    Option(window).map(_.label).toRight(Violation(MALFORMED_ID, "window", "is required"))

  private def researcher(path: String, id: String): Either[Violation, String] =
    Either.cond(
      IdFormat.isResearcherId(id),
      id,
      Violation(MALFORMED_ID, path, "not a valid researcher ID")
    )

  /** Connected-component ID: `comp-v1:hash32("component/v1", window.label, policyVersion,
    * anchorResearcherId)`. The anchor must be the smallest member researcher ID in `PairOrder`
    * order (what min-label propagation converges to), so one component of one window graph has one
    * ID whatever the partitioning. The window is part of the hash: a component ID never repeats
    * across windows, so component IDs of two windows are not comparable unless matched explicitly.
    */
  def componentId(
      window: TimeWindow,
      policyVersion: String,
      anchorResearcherId: String
  ): Either[Violation, String] =
    for {
      w <- windowLabel(window)
      policy <- nonBlank("policyVersion", policyVersion)
      anchor <- researcher("anchorResearcherId", anchorResearcherId)
    } yield "comp-v1:" + Hashing.hash32("component/v1", w, policy, anchor)

  /** Community ID: `comm-v1:hash32("community/v1", window.label, policyVersion, algorithm,
    * anchorResearcherId)`, with the anchor the smallest member researcher ID in `PairOrder` order
    * (not the propagated label, which depends on the tie-break). `algorithm` names the community
    * algorithm and its version (for example `label-propagation/1`). Community IDs of two windows
    * are never equal, so they are not comparable unless matched by member overlap.
    */
  def communityId(
      window: TimeWindow,
      policyVersion: String,
      algorithm: String,
      anchorResearcherId: String
  ): Either[Violation, String] =
    for {
      w <- windowLabel(window)
      policy <- nonBlank("policyVersion", policyVersion)
      alg <- nonBlank("algorithm", algorithm)
      anchor <- researcher("anchorResearcherId", anchorResearcherId)
    } yield "comm-v1:" + Hashing.hash32("community/v1", w, policy, alg, anchor)

  /** Path-evidence ID of one bounded path query: `path-v1:hash32("path-evidence/v1", source,
    * target, window.label, policyVersion, depthBound)`. The query is ordered (the hops run from
    * source to target), so `(a, b)` and `(b, a)` are two IDs. A self query is `INVALID_PAIR_ORDER`;
    * a depth bound below 1 is `MALFORMED_ID`.
    */
  def pathEvidenceId(
      sourceResearcherId: String,
      targetResearcherId: String,
      window: TimeWindow,
      policyVersion: String,
      depthBound: Int
  ): Either[Violation, String] =
    for {
      _ <- allOf(
        researcher("sourceResearcherId", sourceResearcherId),
        researcher("targetResearcherId", targetResearcherId)
      )
      _ <- PairOrder.canonical(sourceResearcherId, targetResearcherId)
      w <- windowLabel(window)
      policy <- nonBlank("policyVersion", policyVersion)
      _ <- Either.cond(
        depthBound >= 1,
        (),
        Violation(MALFORMED_ID, "depthBound", "must be at least 1")
      )
    } yield "path-v1:" + Hashing.hash32(
      "path-evidence/v1",
      sourceResearcherId,
      targetResearcherId,
      w,
      policy,
      depthBound.toString
    )

  /** Semantic-summary ID: `sum-v1:hash32("semantic-summary/v1", kind, templateId, templateVersion,
    * policyVersion, window.label|"-", n, s1..sn)` with `s1..sn` the sorted, de-duplicated subject
    * IDs. The rendered text is NOT hashed, so re-rendering the same facts with the same template
    * version keeps the ID; the text hash is in `provenance.textHash`.
    */
  def semanticSummaryId(
      kind: SummaryKind,
      templateId: String,
      templateVersion: Int,
      policyVersion: String,
      window: Option[TimeWindow],
      subjectIds: Seq[String]
  ): Either[Violation, String] =
    for {
      k <- Either.cond(kind != null, kind, Violation(MALFORMED_ID, "kind", "is required"))
      template <- nonBlank("templateId", templateId)
      _ <- Either.cond(
        templateVersion >= 1,
        (),
        Violation(MALFORMED_ID, "templateVersion", "must be at least 1")
      )
      policy <- nonBlank("policyVersion", policyVersion)
      w <- window match {
        case None    => Right("-")
        case Some(x) => windowLabel(x)
      }
      subjects <- Option(subjectIds)
        .map(_.distinct.sorted)
        .filter(_.nonEmpty)
        .toRight(Violation(MALFORMED_ID, "subjectIds", "must list at least one subject"))
      _ <- subjects.map(nonBlank("subjectIds", _)).collectFirst { case Left(v) => v }.toLeft(())
    } yield {
      val head = Seq(k.toString, template, templateVersion.toString, policy, w)
      "sum-v1:" + Hashing.hash32(
        "semantic-summary/v1",
        (head ++ Seq(subjects.size.toString) ++ subjects)*
      )
    }

  // ---- evidence, chunk, bundle, run, entity, snapshot IDs --------------------------------------

  def evidenceId(
      evidenceType: EvidenceType,
      sourceDataset: SourceType,
      sourceRecordId: String,
      snapshot: String,
      textHash: String
  ): Either[Violation, String] =
    for {
      record <- nonBlank("sourceRecordId", sourceRecordId)
      snap <- nonBlank("snapshot", snapshot)
      hash <- Either.cond(
        IdFormat.isTextHash(textHash),
        textHash,
        Violation(
          MALFORMED_ID,
          "textHash",
          "must be sha256: followed by 64 lowercase hex characters"
        )
      )
    } yield s"ev-${evidenceType.slug}-" + Hashing.hash32(
      "evidence/v1",
      evidenceType.toString,
      sourceDataset.id,
      record,
      snap,
      hash
    )

  /** Chunk or profile ID. */
  def chunkId(
      entityId: String,
      sourceVersion: String,
      documentType: String,
      ordinal: Option[Int],
      textHash: String
  ): Either[Violation, String] =
    for {
      entity <- nonBlank("entityId", entityId)
      version <- nonBlank("sourceVersion", sourceVersion)
      docType <- nonBlank("documentType", documentType)
      _ <- Either.cond(
        ordinal.forall(_ >= 0),
        (),
        Violation(MALFORMED_ID, "ordinal", "must not be negative")
      )
      hash <- Either.cond(
        IdFormat.isTextHash(textHash),
        textHash,
        Violation(
          MALFORMED_ID,
          "textHash",
          "must be sha256: followed by 64 lowercase hex characters"
        )
      )
    } yield "chunk-v1:" + Hashing.hash32(
      "chunk/v1",
      entity,
      version,
      docType,
      ordinal.fold("-")(_.toString),
      hash
    )

  def bundleId(queryId: String, evidenceIds: Seq[String]): Either[Violation, String] =
    for {
      _ <- Either.cond(
        IdFormat.isQueryId(queryId),
        (),
        Violation(MALFORMED_ID, "queryId", "not a valid query ID")
      )
      ids = evidenceIds.distinct.sorted
      _ <- ids
        .find(!IdFormat.isEvidenceId(_))
        .map(e => Violation(MALFORMED_ID, "evidenceIds", s"'$e' is not a valid evidence ID"))
        .toLeft(())
    } yield "eb-" + Hashing.hash32("bundle/v1", (Seq(queryId, ids.size.toString) ++ ids)*)

  /** The partition key `lookupKey` of the shared `EvidenceLookup` DynamoDB table (P15-WO-11; design
    * `docs/agent-runs/phase-15/work-orders/P15-WO-EV-shared-evidence-lookup.md`): `el-` +
    * `hash32("evidence-lookup/v1", principal, evidenceId)`. The writer and the reader of the table
    * both call this one function, so they cannot compute different keys.
    *
    *   - `principal` is the caller's principal name, hashed exactly as given: no trimming and no
    *     case folding, so `alice` and `Alice` are two callers. A blank value, a value with leading
    *     or trailing whitespace, a value over 512 characters, or one with an unpaired surrogate is
    *     `MALFORMED_ID` at `principal`.
    *   - `evidenceId` must be an evidence ID (`IdFormat.isEvidenceId`); otherwise `MALFORMED_ID` at
    *     `evidenceId`.
    *
    * Neither rejected value is echoed in the violation. The key is one-way: it carries no readable
    * principal or evidence ID, and the result passes `IdFormat.isEvidenceLookupKey`.
    */
  def evidenceLookupKey(principal: String, evidenceId: String): Either[Violation, String] =
    for {
      p <- nonBlank("principal", principal)
      _ <- Either.cond(
        p == p.trim,
        (),
        Violation(MALFORMED_ID, "principal", "must not have leading or trailing whitespace")
      )
      _ <- Either.cond(
        IdFormat.isEvidenceId(evidenceId),
        (),
        Violation(MALFORMED_ID, "evidenceId", "not a valid evidence ID")
      )
    } yield "el-" + Hashing.hash32("evidence-lookup/v1", p, evidenceId)

  /** Run ID for a run manifest key. `attempt` starts at 1 and distinguishes reruns of the same job,
    * code, inputs, and configuration.
    */
  def runId(
      jobName: String,
      codeVersion: String,
      inputDigest: String,
      configDigest: String,
      attempt: Int
  ): Either[Violation, String] =
    for {
      job <- nonBlank("jobName", jobName)
      code <- nonBlank("codeVersion", codeVersion)
      input <- nonBlank("inputDigest", inputDigest)
      config <- nonBlank("configDigest", configDigest)
      _ <- Either.cond(attempt >= 1, (), Violation(MALFORMED_ID, "attempt", "must be at least 1"))
    } yield "run-" + Hashing.hash32("run/v1", job, code, input, config, attempt.toString)

  /** ID for a venue, institution, or topic that has no external identifier. */
  def syntheticEntityId(kind: GraphNodeType, normalizedName: String): Either[Violation, String] =
    for {
      _ <- Either.cond(
        kind == GraphNodeType.Venue || kind == GraphNodeType.Institution || kind == GraphNodeType.Topic,
        (),
        Violation(MALFORMED_ID, "kind", "must be Venue, Institution, or Topic")
      )
      name <- nonBlank("normalizedName", normalizedName)
      k = kind.toString.toLowerCase(Locale.ROOT)
    } yield s"$k-v1:" + Hashing.hash32("synthetic-entity/v1", k, name)

  /** Node ID for a dataset snapshot: `snapshot:<dataset id>@<version>`. */
  def snapshotId(dataset: SourceType, version: String): Either[Violation, String] =
    nonBlank("version", version).flatMap { v =>
      val id = s"snapshot:${dataset.id}@${Percent.encode(v.trim)}"
      Either.cond(
        IdFormat.isSnapshotId(id),
        id,
        Violation(MALFORMED_ID, "version", "not usable in a snapshot ID")
      )
    }
}
