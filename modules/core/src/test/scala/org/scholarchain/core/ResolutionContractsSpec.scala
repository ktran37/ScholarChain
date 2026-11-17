package org.scholarchain.core

import munit.FunSuite

import ViolationCode.*

/** Phase 5 contracts: exact identifiers, decision evidence, `ResolutionDecision`, `CanonicalLink`.
  * Hash literals were computed by an independent Python implementation of the documented formulas.
  */
class ResolutionContractsSpec extends FunSuite with TestSupport {
  import Fixtures.*

  private val Orcid = "0000-0002-1825-0097"
  private val DecisionId = "rd-v1:406d3ac5b79f342bbc329327c489039e"
  private val WorkDecisionId = "rd-v1:925d09f71ac8d843ab698f597a6876da"
  private val LinkId = "cl-v1:d3523304760370b2de9f7e003200684c"

  private def has(vs: Vector[Violation], code: ViolationCode, path: String): Unit =
    assert(
      vs.exists(x => x.code == code && x.path.contains(path)),
      s"expected $code at '$path', got: ${vs.mkString("; ")}"
    )

  private def valid[T](x: T)(using Validator[T]): Unit =
    assertEquals(summon[Validator[T]].validate(x), Vector.empty[Violation])

  private def bad[T: ScholarPickler.ReadWriter](x: T, code: ViolationCode, path: String)(using
      Validator[T]
  ): Unit = {
    has(summon[Validator[T]].validate(x), code, path)
    assert(Contracts.write(x).isLeft)
  }

  // ---- identifiers ----------------------------------------------------------------------------

  private def canon(kind: IdentifierKind, raw: String): String = ok(
    ExactIdentifiers.parse(kind, raw)
  ).canonical

  test("identifier kinds: namespaces are as documented") {
    import IdentifierKind.*
    import IdentifierNamespace.*
    assertEquals(
      IdentifierKind.values.map(k => k -> k.namespace).toMap,
      Map(
        DOI -> WORK,
        ARXIV -> WORK,
        ORCID -> RESEARCHER,
        OPENALEX_WORK -> WORK,
        OPENALEX_AUTHOR -> RESEARCHER,
        SEMANTIC_SCHOLAR_PAPER -> WORK,
        SEMANTIC_SCHOLAR_AUTHOR -> RESEARCHER,
        REPOSITORY_URL -> WORK
      )
    )
    assertEquals(IdentifierKind.values.map(_.scheme).distinct.length, IdentifierKind.values.length)
  }

  test("identifier: valid values, raw preserved, canonical key") {
    val doi = ok(ExactIdentifiers.parse(IdentifierKind.DOI, " HTTPS://doi.org/10.1234/ABC "))
    assertEquals(
      (doi.raw, doi.canonical, doi.qualified),
      (" HTTPS://doi.org/10.1234/ABC ", "10.1234/abc", "doi:10.1234/abc")
    )
    assertEquals(canon(IdentifierKind.ORCID, "https://orcid.org/0000-0002-1825-0097"), Orcid)
    assertEquals(canon(IdentifierKind.OPENALEX_WORK, "https://openalex.org/W123"), "W123")
    assertEquals(canon(IdentifierKind.OPENALEX_AUTHOR, "A5"), "A5")
    assertEquals(canon(IdentifierKind.SEMANTIC_SCHOLAR_AUTHOR, "1741101"), "1741101")
    assertEquals(canon(IdentifierKind.SEMANTIC_SCHOLAR_PAPER, "0" * 39 + "A"), "0" * 39 + "a")
    assertEquals(canon(IdentifierKind.ARXIV, "arXiv:2101.00001"), "2101.00001")
    assertEquals(canon(IdentifierKind.ARXIV, "hep-th/9901001"), "hep-th/9901001")
    assertEquals(canon(IdentifierKind.ARXIV, "math.GT/0309136"), "math.GT/0309136")
  }

  test("identifier: arXiv versions share a canonical and keep the version apart") {
    val v1 = ok(ExactIdentifiers.parse(IdentifierKind.ARXIV, "2101.00001v1"))
    val v2 = ok(ExactIdentifiers.parse(IdentifierKind.ARXIV, "https://arxiv.org/abs/2101.00001v2"))
    val pdf =
      ok(ExactIdentifiers.parse(IdentifierKind.ARXIV, "https://arxiv.org/pdf/2101.00001v3.pdf"))
    val none = ok(ExactIdentifiers.parse(IdentifierKind.ARXIV, "2101.00001"))
    assertEquals(Set(v1.canonical, v2.canonical, pdf.canonical, none.canonical), Set("2101.00001"))
    assertEquals(
      (v1.version, v2.version, pdf.version, none.version),
      (Some(1), Some(2), Some(3), None)
    )
    assertEquals(
      ok(ExactIdentifiers.parse(IdentifierKind.ARXIV, "hep-th/9901001v2")).version,
      Some(2)
    )
  }

  test(
    "identifier: repository URL keeps path, query, slash, .git and www; lower-cases scheme and host only"
  ) {
    val raw = "HTTPS://GitHub.com/Org/Repo.git/?Tab=A#Frag"
    val id = ok(ExactIdentifiers.parse(IdentifierKind.REPOSITORY_URL, raw))
    assertEquals(id.raw, raw)
    assertEquals(id.canonical, "https://github.com/Org/Repo.git/?Tab=A#Frag")
    val keys = Vector(
      "https://github.com/a/b",
      "https://github.com/a/b/",
      "https://github.com/a/b.git",
      "https://www.github.com/a/b",
      "http://github.com/a/b",
      "https://github.com/a/B",
      "https://github.com:8443/a/b",
      "https://github.com/a/b%2Fc"
    ).map(canon(IdentifierKind.REPOSITORY_URL, _))
    assertEquals(keys.distinct.size, keys.size, "no destructive equivalence")
    assertEquals(canon(IdentifierKind.REPOSITORY_URL, "https://github.com"), "https://github.com")
    assertEquals(
      canon(IdentifierKind.REPOSITORY_URL, "  https://gitlab.com/a/b\n"),
      "https://gitlab.com/a/b"
    )
  }

  private val invalid: Vector[(IdentifierKind, String)] = {
    import IdentifierKind.*
    Vector(
      DOI -> "",
      DOI -> "10.1/x",
      DOI -> "10.1234/a b",
      DOI -> "10.1234/ab ",
      DOI -> " 10.1234/ab",
      DOI -> "doi:doi:10.1234/x",
      DOI -> "10.1234/x%25",
      ARXIV -> "",
      ARXIV -> "2113.00001",
      ARXIV -> "2101.001",
      ARXIV -> "2101.00001v0",
      ARXIV -> "2101.00001v01",
      ARXIV -> "2101.00001v",
      ARXIV -> "abs/2101.00001",
      ARXIV -> "https://example.org/abs/2101.00001",
      ARXIV -> "hep-th/990100",
      ARXIV -> "10.48550/arXiv.2101.00001",
      ORCID -> "",
      ORCID -> "0000-0002-1825-0098",
      ORCID -> "0000000218250097",
      ORCID -> "orcid:0000-0002-1825-0097",
      ORCID -> " 0000-0002-1825-0097",
      OPENALEX_WORK -> "A123",
      OPENALEX_WORK -> "w123",
      OPENALEX_WORK -> "W",
      OPENALEX_WORK -> "W1234567890123456",
      OPENALEX_WORK -> "openalex:W123",
      OPENALEX_WORK -> "https://openalex.org/A123",
      OPENALEX_AUTHOR -> "W123",
      OPENALEX_AUTHOR -> "a123",
      OPENALEX_AUTHOR -> "A12x",
      SEMANTIC_SCHOLAR_PAPER -> "abc",
      SEMANTIC_SCHOLAR_PAPER -> "g" * 40,
      SEMANTIC_SCHOLAR_PAPER -> "0" * 41,
      SEMANTIC_SCHOLAR_PAPER -> "CorpusId:123",
      SEMANTIC_SCHOLAR_PAPER -> "DOI:10.1234/x",
      SEMANTIC_SCHOLAR_AUTHOR -> "",
      SEMANTIC_SCHOLAR_AUTHOR -> "12a",
      SEMANTIC_SCHOLAR_AUTHOR -> "1" * 16,
      SEMANTIC_SCHOLAR_AUTHOR -> "-1",
      REPOSITORY_URL -> "",
      REPOSITORY_URL -> "github.com/a/b",
      REPOSITORY_URL -> "ftp://github.com/a/b",
      REPOSITORY_URL -> "javascript:alert(1)",
      REPOSITORY_URL -> "https://",
      REPOSITORY_URL -> "https:///a",
      REPOSITORY_URL -> "https://user:pw@github.com/a/b",
      REPOSITORY_URL -> "https://user@github.com/a/b",
      REPOSITORY_URL -> "https://user:123@github.com/a",
      REPOSITORY_URL -> "https://git hub.com/a",
      REPOSITORY_URL -> "https://github.com/a b",
      REPOSITORY_URL -> "https://github.com/a b",
      REPOSITORY_URL -> "https://github.com/a​b",
      REPOSITORY_URL -> "https://github.com/a\u0000",
      REPOSITORY_URL -> "https://-bad-.com/a",
      REPOSITORY_URL -> "https://host:99999999/a",
      REPOSITORY_URL -> ("https://github.com/" + "a" * 2100)
    )
  }

  test("identifier: invalid values are MALFORMED_ID, never thrown") {
    invalid.foreach { (kind, raw) =>
      ExactIdentifiers.parse(kind, raw) match {
        case Left(v) =>
          assertEquals((v.code, v.path), (MALFORMED_ID, "identifier"), s"$kind '$raw'")
        case Right(x) => fail(s"$kind '$raw' unexpectedly parsed: $x")
      }
    }
    IdentifierKind.values.foreach(k =>
      assertEquals(codeOf(ExactIdentifiers.parse(k, null)), MALFORMED_ID)
    )
    assertEquals(codeOf(ExactIdentifiers.parse(null, "x")), MISSING_FIELD)
  }

  test("identifier: a work ID is rejected as a researcher ID and vice versa") {
    assertEquals(
      codeOf(ExactIdentifiers.parse(IdentifierKind.OPENALEX_AUTHOR, "W123")),
      MALFORMED_ID
    )
    assertEquals(codeOf(ExactIdentifiers.parse(IdentifierKind.OPENALEX_WORK, "A123")), MALFORMED_ID)
  }

  test("identifier: DOI parse equals Doi.canonical (H1 edge cases, current code)") {
    Vector("10.1234/abc ", " 10.1234/abc", "10.1234/abc ", "\u000010.1234/abc", " ").foreach {
      raw =>
        assertEquals(codeOf(Doi.canonical(raw)), MALFORMED_ID, raw)
        assertEquals(codeOf(ExactIdentifiers.parse(IdentifierKind.DOI, raw)), MALFORMED_ID, raw)
    }
    assertEquals(canon(IdentifierKind.DOI, "\t10.1234/ABC\r\n"), "10.1234/abc")
  }

  private val identifier = ok(ExactIdentifiers.parse(IdentifierKind.ORCID, Orcid))

  test(
    "ExactIdentifier: round trip, and a canonical or version that disagrees with raw is refused"
  ) {
    val ids = Vector(
      identifier,
      ok(ExactIdentifiers.parse(IdentifierKind.ARXIV, "2101.00001v2")),
      ok(ExactIdentifiers.parse(IdentifierKind.REPOSITORY_URL, "HTTPS://GitHub.com/a/b"))
    )
    ids.foreach { x =>
      valid(x)
      assertEquals(okAll(Contracts.read[ExactIdentifier](okAll(Contracts.write(x)))), x)
    }
    bad(identifier.copy(canonical = "0000-0002-1825-0098"), INCONSISTENT_RECORD, "canonical")
    bad(ids(1).copy(version = Some(3)), INCONSISTENT_RECORD, "version")
    bad(ids(1).copy(version = None), INCONSISTENT_RECORD, "version")
    bad(identifier.copy(raw = "nope"), MALFORMED_ID, "raw")
    bad(identifier.copy(raw = null), MISSING_FIELD, "$")
  }

  // ---- DecisionEvidence -----------------------------------------------------------------------

  test("DecisionEvidence: present and missing are distinct, missing is never 0") {
    val p = DecisionEvidence.present(
      "titleSimilarity",
      0.0,
      Vector("dblp:conf/x"),
      Vector(MetricEvidenceId)
    )
    val m = DecisionEvidence.missing(
      "venueMatch",
      Some("venue absent in openalex record"),
      Vector("openalex:W123")
    )
    valid(p)
    valid(m)
    assertNotEquals(p.status, m.status)
    assertEquals(m.value, None)
    Vector(p, m).foreach(e =>
      assertEquals(okAll(Contracts.read[DecisionEvidence](okAll(Contracts.write(e)))), e)
    )
    assert(okAll(Contracts.write(m)).contains("\"value\":null"))
  }

  test("DecisionEvidence: negatives") {
    val p = DecisionEvidence.present("f", 0.5)
    bad(p.copy(value = None), INCONSISTENT_RECORD, "value")
    bad(p.copy(value = Some(Double.NaN)), INVALID_VALUE, "value")
    bad(p.copy(value = Some(Double.PositiveInfinity)), INVALID_VALUE, "value")
    bad(p.copy(missingReason = Some("x")), INCONSISTENT_RECORD, "missingReason")
    val m = DecisionEvidence.missing("f")
    bad(m.copy(value = Some(0.0)), INCONSISTENT_RECORD, "value")
    bad(m.copy(evidenceIds = Vector(MetricEvidenceId)), INCONSISTENT_RECORD, "evidenceIds")
    bad(m.copy(missingReason = Some(" ")), INVALID_VALUE, "missingReason")
    bad(p.copy(feature = ""), INVALID_VALUE, "feature")
    bad(p.copy(feature = "1x"), INVALID_VALUE, "feature")
    bad(p.copy(feature = "a" * 65), INVALID_VALUE, "feature")
    bad(p.copy(sourceIds = Vector("unknown-source:1")), MALFORMED_ID, "sourceIds[0]")
    bad(p.copy(sourceIds = Vector("dblp:")), MALFORMED_ID, "sourceIds[0]")
    bad(p.copy(sourceIds = Vector("dblp:a", "dblp:a")), INVALID_VALUE, "sourceIds")
    bad(p.copy(evidenceIds = Vector("ev-x")), MALFORMED_ID, "evidenceIds[0]")
    bad(
      p.copy(evidenceIds = Vector(MetricEvidenceId, MetricEvidenceId)),
      INVALID_VALUE,
      "evidenceIds"
    )
    assertEquals(codesOf(Contracts.write(p.copy(feature = null))), Set(MISSING_FIELD))
    assertEquals(codesOf(Contracts.write(p.copy(status = null))), Set(MISSING_FIELD))
  }

  // ---- ResolutionDecision ---------------------------------------------------------------------

  private val present = DecisionEvidence.present("orcidExact", 1.0, Vector("dblp:a", "openalex:A1"))

  private val researcherDecision: ResolutionDecision = ResolutionDecision(
    decisionId = DecisionId,
    task = ResolutionTask.RESEARCHER_IDENTITY,
    candidateId = Some(MatchCandidateId),
    leftId = M1,
    rightId = M0,
    path = ResolutionPath.EXACT_IDENTIFIER,
    outcome = MatchOutcome.ACCEPTED,
    score = Some(1.0),
    evidence =
      Vector(present, DecisionEvidence.missing("affiliationCompat", Some("no affiliation"))),
    rulesFired = Vector("exact-orcid"),
    reasonCodes = Vector("EXACT_ORCID_MATCH"),
    policyVersion = "er-v1",
    featureVersion = "features-v1",
    decidedAt = "2026-08-02T00:00:00Z",
    runId = RunId,
    provenance = derivedProv(SchemaVersions.ResolutionDecision, "er/decisions/1")
  )

  private val workDecision: ResolutionDecision = researcherDecision.copy(
    decisionId = WorkDecisionId,
    task = ResolutionTask.WORK,
    candidateId = None,
    leftId = "doi:10.1234/example",
    rightId = "openalex:W123",
    evidence = Vector(DecisionEvidence.present("doiExact", 1.0)),
    rulesFired = Vector("exact-doi"),
    reasonCodes = Vector("EXACT_DOI_MATCH")
  )

  private val probabilistic: ResolutionDecision = researcherDecision.copy(
    path = ResolutionPath.PROBABILISTIC,
    outcome = MatchOutcome.UNRESOLVED,
    score = Some(0.7),
    thresholds = Some(DecisionThresholds(accept = 0.9, reject = 0.3))
  )

  private val llm: ResolutionDecision = probabilistic.copy(
    path = ResolutionPath.LLM_ADJUDICATED,
    modelVersion = Some("local-double-v1"),
    promptVersion = Some("adjudicate-v1")
  )

  test("ResolutionDecision: ids match the independent hash literals") {
    assertEquals(
      ok(StableIds.resolutionDecisionId(ResolutionTask.RESEARCHER_IDENTITY, M0, M1, "er-v1")),
      DecisionId
    )
    assertEquals(
      ok(StableIds.resolutionDecisionId(ResolutionTask.RESEARCHER_IDENTITY, M1, M0, "er-v1")),
      DecisionId
    )
    assertEquals(
      ok(
        StableIds.resolutionDecisionId(
          ResolutionTask.WORK,
          "openalex:W123",
          "doi:10.1234/example",
          "er-v1"
        )
      ),
      WorkDecisionId
    )
    assertNotEquals(
      ok(StableIds.resolutionDecisionId(ResolutionTask.RESEARCHER_IDENTITY, M0, M1, "er-v2")),
      DecisionId
    )
  }

  test("ResolutionDecision: valid decisions of every outcome and path, round trips") {
    val all = Vector(
      researcherDecision,
      workDecision,
      probabilistic,
      probabilistic.copy(outcome = MatchOutcome.ACCEPTED, score = Some(0.95)),
      probabilistic.copy(outcome = MatchOutcome.REJECTED, score = Some(0.1)),
      probabilistic.copy(outcome = MatchOutcome.ACCEPTED, score = Some(0.9)),
      probabilistic.copy(outcome = MatchOutcome.REJECTED, score = Some(0.3)),
      probabilistic.copy(outcome = MatchOutcome.CONFLICT, score = Some(0.99)),
      llm,
      llm.copy(outcome = MatchOutcome.ACCEPTED, score = Some(0.95)),
      researcherDecision
        .copy(outcome = MatchOutcome.CONFLICT, reasonCodes = Vector("ORCID_CONFLICT")),
      researcherDecision
        .copy(outcome = MatchOutcome.REJECTED, path = ResolutionPath.DETERMINISTIC_BIBLIOGRAPHIC),
      researcherDecision.copy(
        outcome = MatchOutcome.UNRESOLVED,
        evidence = Vector.empty,
        score = None
      )
    )
    all.foreach { d =>
      valid(d)
      assertEquals(okAll(Contracts.read[ResolutionDecision](okAll(Contracts.write(d)))), d)
    }
    assertEquals(MatchOutcome.values.toSet, all.map(_.outcome).toSet)
    assertEquals(ResolutionPath.values.toSet, all.map(_.path).toSet)
    assertEquals(ResolutionTask.values.toSet, all.map(_.task).toSet)
  }

  test("ResolutionDecision: writing is deterministic (byte-identical)") {
    assertEquals(Contracts.write(researcherDecision), Contracts.write(researcherDecision.copy()))
  }

  test("ResolutionDecision: ids, pair order, task endpoints") {
    bad(researcherDecision.copy(decisionId = "rd-v1:abc"), MALFORMED_ID, "decisionId")
    bad(researcherDecision.copy(decisionId = WorkDecisionId), MALFORMED_ID, "decisionId")
    bad(
      researcherDecision.copy(decisionId = "mc-v1:406d3ac5b79f342bbc329327c489039e"),
      MALFORMED_ID,
      "decisionId"
    )
    bad(researcherDecision.copy(policyVersion = "er-v2"), MALFORMED_ID, "decisionId")
    bad(researcherDecision.copy(leftId = M0, rightId = M1), INVALID_PAIR_ORDER, "leftId")
    bad(researcherDecision.copy(rightId = M1), INVALID_PAIR_ORDER, "leftId")
    bad(researcherDecision.copy(leftId = "doi:10.1234/example"), MALFORMED_ID, "leftId")
    bad(workDecision.copy(leftId = M1, rightId = M0), MALFORMED_ID, "leftId")
    bad(researcherDecision.copy(candidateId = Some("mc-v1:zz")), MALFORMED_ID, "candidateId")
    assertEquals(codeOf(ResolutionDecision.pairOrder(M0, M0)), INVALID_PAIR_ORDER)
    assertEquals(ok(ResolutionDecision.pairOrder(M0, M1)), (M1, M0))
  }

  test("ResolutionDecision: evidence rules") {
    bad(researcherDecision.copy(evidence = Vector.empty), INCONSISTENT_RECORD, "evidence")
    bad(
      researcherDecision.copy(evidence = Vector(DecisionEvidence.missing("a"))),
      INCONSISTENT_RECORD,
      "evidence"
    )
    bad(
      researcherDecision
        .copy(outcome = MatchOutcome.CONFLICT, evidence = Vector(DecisionEvidence.missing("a"))),
      INCONSISTENT_RECORD,
      "evidence"
    )
    bad(
      researcherDecision.copy(evidence = Vector(present, present)),
      INVALID_VALUE,
      "evidence"
    )
    bad(
      researcherDecision.copy(evidence = Vector(present.copy(value = None))),
      INCONSISTENT_RECORD,
      "evidence[0].value"
    )
    bad(researcherDecision.copy(score = Some(1.5)), INVALID_CONFIDENCE, "score")
    bad(researcherDecision.copy(score = Some(Double.NaN)), INVALID_VALUE, "score")
  }

  test("ResolutionDecision: probabilistic band, thresholds and path rules") {
    bad(probabilistic.copy(outcome = MatchOutcome.ACCEPTED), INCONSISTENT_RECORD, "outcome")
    bad(probabilistic.copy(outcome = MatchOutcome.REJECTED), INCONSISTENT_RECORD, "outcome")
    bad(probabilistic.copy(score = Some(0.95)), INCONSISTENT_RECORD, "outcome")
    bad(probabilistic.copy(score = Some(0.3)), INCONSISTENT_RECORD, "outcome")
    bad(probabilistic.copy(score = None), MISSING_FIELD, "score")
    bad(probabilistic.copy(thresholds = None), MISSING_FIELD, "thresholds")
    bad(
      probabilistic.copy(thresholds = Some(DecisionThresholds(0.2, 0.8))),
      INCONSISTENT_RECORD,
      "thresholds.reject"
    )
    bad(
      probabilistic.copy(thresholds = Some(DecisionThresholds(1.2, 0.8))),
      INVALID_CONFIDENCE,
      "thresholds.accept"
    )
    bad(
      probabilistic.copy(thresholds = Some(DecisionThresholds(0.9, -0.1))),
      INVALID_CONFIDENCE,
      "thresholds.reject"
    )
    bad(
      probabilistic.copy(thresholds = Some(DecisionThresholds(Double.NaN, 0.1))),
      INVALID_CONFIDENCE,
      "thresholds.accept"
    )
    bad(llm.copy(modelVersion = None), MISSING_FIELD, "modelVersion")
    bad(llm.copy(promptVersion = None), MISSING_FIELD, "promptVersion")
    bad(researcherDecision.copy(promptVersion = Some("p")), INCONSISTENT_RECORD, "promptVersion")
    bad(llm.copy(modelVersion = Some(" ")), INVALID_VALUE, "modelVersion")
  }

  test("ResolutionDecision: reasons, versions, time, run id, provenance") {
    bad(researcherDecision.copy(reasonCodes = Vector.empty), INVALID_VALUE, "reasonCodes")
    bad(researcherDecision.copy(reasonCodes = Vector(" ")), INVALID_VALUE, "reasonCodes")
    bad(researcherDecision.copy(rulesFired = Vector("")), INVALID_VALUE, "rulesFired")
    bad(researcherDecision.copy(policyVersion = ""), INVALID_VALUE, "policyVersion")
    bad(researcherDecision.copy(featureVersion = " "), INVALID_VALUE, "featureVersion")
    bad(researcherDecision.copy(decidedAt = "yesterday"), INVALID_VALUE, "decidedAt")
    bad(researcherDecision.copy(runId = "run-1"), MALFORMED_ID, "runId")
    bad(
      researcherDecision.copy(runId = "run-" + "0" * 32),
      INCONSISTENT_RECORD,
      "runId"
    )
    bad(
      researcherDecision.copy(provenance = derivedProv(SchemaVersions.MatchDecision, "x")),
      UNSUPPORTED_SCHEMA_VERSION,
      "provenance.schemaVersion"
    )
    bad(
      researcherDecision.copy(provenance = derivedProv(SchemaVersions.CanonicalLink, "x")),
      UNSUPPORTED_SCHEMA_VERSION,
      "provenance.schemaVersion"
    )
  }

  test("ResolutionDecision: nulls are reported, never thrown") {
    assertEquals(codesOf(Contracts.write(researcherDecision.copy(task = null))), Set(MISSING_FIELD))
    assertEquals(
      codesOf(Contracts.write(researcherDecision.copy(outcome = null))),
      Set(MISSING_FIELD)
    )
    assertEquals(codesOf(Contracts.write(researcherDecision.copy(path = null))), Set(MISSING_FIELD))
    assertEquals(
      codesOf(Contracts.write(researcherDecision.copy(leftId = null))),
      Set(MISSING_FIELD)
    )
    assertEquals(
      codesOf(Contracts.write(researcherDecision.copy(evidence = null))),
      Set(MISSING_FIELD)
    )
    assertEquals(
      codesOf(Contracts.write(researcherDecision.copy(evidence = Vector(null)))),
      Set(MISSING_FIELD)
    )
    assertEquals(
      codesOf(Contracts.write(researcherDecision.copy(provenance = null))),
      Set(MISSING_PROVENANCE)
    )
  }

  private def mutate(json: String)(f: ujson.Value => Unit): String = {
    val js = ujson.read(json)
    f(js)
    ujson.write(js)
  }

  test("ResolutionDecision: read negatives (malformed, unknown, null, wrong version, unordered)") {
    val json = okAll(Contracts.write(researcherDecision))
    assertEquals(codesOf(Contracts.read[ResolutionDecision]("{not json")), Set(MALFORMED_JSON))
    assertEquals(codesOf(Contracts.read[ResolutionDecision]("null")), Set(MALFORMED_JSON))
    assertEquals(codesOf(Contracts.read[ResolutionDecision]("{}")).contains(MISSING_FIELD), true)
    assertEquals(
      codesOf(Contracts.read[ResolutionDecision](mutate(json)(_("extra") = 1))),
      Set(MALFORMED_JSON)
    )
    assertEquals(
      codesOf(Contracts.read[ResolutionDecision](mutate(json)(_("task") = "PERSON"))),
      Set(UNKNOWN_ENUM_VALUE)
    )
    assertEquals(
      codesOf(Contracts.read[ResolutionDecision](mutate(json)(_("outcome") = "MAYBE"))),
      Set(UNKNOWN_ENUM_VALUE)
    )
    assertEquals(
      codesOf(Contracts.read[ResolutionDecision](mutate(json)(_("path") = "MAGIC"))),
      Set(UNKNOWN_ENUM_VALUE)
    )
    assertEquals(
      codesOf(Contracts.read[ResolutionDecision](mutate(json)(_("leftId") = ujson.Null))),
      Set(MISSING_FIELD)
    )
    assertEquals(
      codesOf(Contracts.read[ResolutionDecision](mutate(json)(_("evidence") = ujson.Null))),
      Set(MISSING_FIELD)
    )
    assertEquals(
      codesOf(
        Contracts.read[ResolutionDecision](
          mutate(json)(_("provenance")("schemaVersion") = "resolution-decision-v2")
        )
      ),
      Set(UNSUPPORTED_SCHEMA_VERSION)
    )
    assertEquals(
      codesOf(Contracts.read[ResolutionDecision](mutate(json)(_("score") = "high"))),
      Set(MALFORMED_JSON)
    )
    // unordered pair on the wire
    val swapped = mutate(json) { js =>
      val (l, r) = (js("leftId").str, js("rightId").str)
      js("leftId") = r
      js("rightId") = l
    }
    assert(codesOf(Contracts.read[ResolutionDecision](swapped)).contains(INVALID_PAIR_ORDER))
    // PRESENT with null value is not 0
    val nullValue = mutate(json)(_("evidence")(0)("value") = ujson.Null)
    assert(codesOf(Contracts.read[ResolutionDecision](nullValue)).contains(INCONSISTENT_RECORD))
    // a MISSING status cannot be smuggled in as a number
    val missingWithValue = mutate(json)(_("evidence")(1)("value") = 0.0)
    assert(
      codesOf(Contracts.read[ResolutionDecision](missingWithValue)).contains(INCONSISTENT_RECORD)
    )
    // a v1 MatchDecision is not a ResolutionDecision
    assert(Contracts.read[ResolutionDecision](okAll(Contracts.write(decision))).isLeft)
    // field order is stable: decisionId first, provenance last
    assert(
      json.startsWith("{\"decisionId\":\"" + DecisionId + "\",\"task\":\"RESEARCHER_IDENTITY\"")
    )
  }

  test("MatchDecision v1 is unchanged and still round-trips (no breaking change)") {
    assertEquals(SchemaVersions.MatchDecision.current, "match-decision-v1")
    assertEquals(okAll(Contracts.read[MatchDecision](okAll(Contracts.write(decision)))), decision)
    assertEquals(
      MatchOutcome.values.toSeq.map(_.toString),
      Seq("ACCEPTED", "REJECTED", "UNRESOLVED", "CONFLICT")
    )
  }

  // ---- CanonicalLink --------------------------------------------------------------------------

  private val link: CanonicalLink = CanonicalLink(
    linkId = LinkId,
    task = ResolutionTask.RESEARCHER_IDENTITY,
    canonicalId = B,
    memberId = M0,
    sourceQualifiedIds = Vector("dblp:conf/example/Example2024#0", "openalex:W123#0"),
    exactIdentifiers = Vector(identifier),
    decisionIds = Vector(DecisionId),
    linkStatus = LinkStatus.LINKED,
    policyVersion = "er-v1",
    provenance = derivedProv(SchemaVersions.CanonicalLink, "er/links/1")
  )

  test("CanonicalLink: id literal, valid variants and round trips") {
    assertEquals(
      ok(StableIds.canonicalLinkId(ResolutionTask.RESEARCHER_IDENTITY, B, M0, "er-v1")),
      LinkId
    )
    val variants = Vector(
      link,
      link.copy(
        linkStatus = LinkStatus.SINGLETON,
        decisionIds = Vector.empty,
        exactIdentifiers = Vector.empty
      ),
      link.copy(linkStatus = LinkStatus.UNRESOLVED, decisionIds = Vector.empty),
      link.copy(linkStatus = LinkStatus.CONFLICTED)
    )
    variants.foreach { l =>
      valid(l)
      assertEquals(okAll(Contracts.read[CanonicalLink](okAll(Contracts.write(l)))), l)
    }
    assertEquals(LinkStatus.values.toSet, variants.map(_.linkStatus).toSet)
    val workLink = link.copy(
      linkId = ok(
        StableIds
          .canonicalLinkId(ResolutionTask.WORK, "doi:10.1234/example", "openalex:W123", "er-v1")
      ),
      task = ResolutionTask.WORK,
      canonicalId = "doi:10.1234/example",
      memberId = "openalex:W123",
      sourceQualifiedIds = Vector("openalex:W123"),
      exactIdentifiers = Vector(ok(ExactIdentifiers.parse(IdentifierKind.DOI, "10.1234/example"))),
      decisionIds = Vector(WorkDecisionId)
    )
    valid(workLink)
    assertEquals(okAll(Contracts.read[CanonicalLink](okAll(Contracts.write(workLink)))), workLink)
  }

  test("CanonicalLink: negatives") {
    bad(link.copy(linkId = "cl-v1:xyz"), MALFORMED_ID, "linkId")
    bad(link.copy(linkId = DecisionId), MALFORMED_ID, "linkId")
    bad(link.copy(policyVersion = "er-v2"), MALFORMED_ID, "linkId")
    bad(link.copy(canonicalId = "doi:10.1234/example"), MALFORMED_ID, "canonicalId")
    bad(link.copy(canonicalId = M1), MALFORMED_ID, "canonicalId")
    bad(link.copy(memberId = B), MALFORMED_ID, "memberId")
    bad(link.copy(task = ResolutionTask.WORK), MALFORMED_ID, "canonicalId")
    bad(link.copy(sourceQualifiedIds = Vector.empty), INVALID_VALUE, "sourceQualifiedIds")
    bad(link.copy(sourceQualifiedIds = Vector("nope:1")), MALFORMED_ID, "sourceQualifiedIds[0]")
    bad(
      link.copy(sourceQualifiedIds = Vector("openalex:b", "dblp:a")),
      INCONSISTENT_RECORD,
      "sourceQualifiedIds"
    )
    bad(
      link.copy(sourceQualifiedIds = Vector("dblp:a", "dblp:a")),
      INCONSISTENT_RECORD,
      "sourceQualifiedIds"
    )
    bad(link.copy(decisionIds = Vector.empty), INCONSISTENT_RECORD, "decisionIds")
    bad(
      link.copy(linkStatus = LinkStatus.CONFLICTED, decisionIds = Vector.empty),
      INCONSISTENT_RECORD,
      "decisionIds"
    )
    bad(link.copy(decisionIds = Vector("rd-v1:zz")), MALFORMED_ID, "decisionIds[0]")
    bad(
      link.copy(decisionIds = Vector(WorkDecisionId, DecisionId)),
      INCONSISTENT_RECORD,
      "decisionIds"
    )
    bad(link.copy(decisionIds = Vector(DecisionId, DecisionId)), INCONSISTENT_RECORD, "decisionIds")
    bad(
      link.copy(exactIdentifiers = Vector(identifier, identifier)),
      INVALID_VALUE,
      "exactIdentifiers"
    )
    bad(
      link.copy(exactIdentifiers = Vector(identifier.copy(canonical = "bogus"))),
      INCONSISTENT_RECORD,
      "exactIdentifiers[0].canonical"
    )
    // H5: a WORK identifier is not identity evidence for a researcher link
    bad(
      link.copy(exactIdentifiers =
        Vector(ok(ExactIdentifiers.parse(IdentifierKind.DOI, "10.1234/x")))
      ),
      INCONSISTENT_RECORD,
      "exactIdentifiers[0].kind"
    )
    bad(link.copy(policyVersion = " "), INVALID_VALUE, "policyVersion")
    bad(
      link.copy(provenance = derivedProv(SchemaVersions.ResolutionDecision, "x")),
      UNSUPPORTED_SCHEMA_VERSION,
      "provenance.schemaVersion"
    )
  }

  test("CanonicalLink: at most one canonical value per authoritative kind unless CONFLICTED") {
    def id(k: IdentifierKind, raw: String) = ok(ExactIdentifiers.parse(k, raw))
    val o1 = id(IdentifierKind.ORCID, "0000-0002-1825-0097")
    val o2 = id(IdentifierKind.ORCID, "0000-0002-1694-233X")
    val two = Vector(o1, o2)
    valid(link.copy(linkStatus = LinkStatus.CONFLICTED, exactIdentifiers = two))
    for (st <- Seq(LinkStatus.LINKED, LinkStatus.SINGLETON, LinkStatus.UNRESOLVED))
      bad(
        link.copy(linkStatus = st, exactIdentifiers = two),
        INCONSISTENT_RECORD,
        "exactIdentifiers"
      )
    // same value twice is the existing duplicate rule, not this one; same kind same value fine
    valid(link.copy(exactIdentifiers = Vector(o1)))
    // different kinds fine
    val oa = id(IdentifierKind.OPENALEX_AUTHOR, "A5023888391")
    val s2 = id(IdentifierKind.SEMANTIC_SCHOLAR_AUTHOR, "1741101")
    valid(link.copy(exactIdentifiers = Vector(o1, oa, s2)))
    bad(
      link.copy(exactIdentifiers = Vector(oa, id(IdentifierKind.OPENALEX_AUTHOR, "A5023888392"))),
      INCONSISTENT_RECORD,
      "exactIdentifiers"
    )
    // works: two DOIs rejected, preprint + published allowed, two repo URLs weak and allowed
    val w = link.copy(
      linkId = ok(
        StableIds
          .canonicalLinkId(ResolutionTask.WORK, "doi:10.1234/example", "openalex:W123", "er-v1")
      ),
      task = ResolutionTask.WORK,
      canonicalId = "doi:10.1234/example",
      memberId = "openalex:W123",
      sourceQualifiedIds = Vector("openalex:W123"),
      decisionIds = Vector(WorkDecisionId)
    )
    val d1 = id(IdentifierKind.DOI, "10.1234/a")
    val d2 = id(IdentifierKind.DOI, "10.1234/b")
    val pre = id(IdentifierKind.DOI, "10.48550/arXiv.2101.00001")
    val r1 = id(IdentifierKind.REPOSITORY_URL, "https://github.com/a/b")
    val r2 = id(IdentifierKind.REPOSITORY_URL, "https://github.com/c/d")
    val wl =
      (x: Vector[ExactIdentifier], st: LinkStatus) => w.copy(exactIdentifiers = x, linkStatus = st)
    bad(wl(Vector(d1, d2), LinkStatus.LINKED), INCONSISTENT_RECORD, "exactIdentifiers")
    valid(wl(Vector(d1, d2), LinkStatus.CONFLICTED))
    valid(wl(Vector(d1, pre), LinkStatus.LINKED))
    valid(wl(Vector(r1, r2), LinkStatus.LINKED))
  }

  test("CanonicalLink: nulls and read negatives") {
    assertEquals(codesOf(Contracts.write(link.copy(task = null))), Set(MISSING_FIELD))
    assertEquals(codesOf(Contracts.write(link.copy(linkStatus = null))), Set(MISSING_FIELD))
    assertEquals(
      codesOf(Contracts.write(link.copy(exactIdentifiers = Vector(null)))),
      Set(MISSING_FIELD)
    )
    assertEquals(codesOf(Contracts.write(link.copy(provenance = null))), Set(MISSING_PROVENANCE))
    val json = okAll(Contracts.write(link))
    assertEquals(codesOf(Contracts.read[CanonicalLink]("[]")), Set(MALFORMED_JSON))
    assertEquals(
      codesOf(Contracts.read[CanonicalLink](mutate(json)(_("linkStatus") = "DONE"))),
      Set(UNKNOWN_ENUM_VALUE)
    )
    assertEquals(
      codesOf(
        Contracts.read[CanonicalLink](mutate(json)(_("exactIdentifiers")(0)("kind") = "ISBN"))
      ),
      Set(UNKNOWN_ENUM_VALUE)
    )
    assertEquals(
      codesOf(Contracts.read[CanonicalLink](mutate(json)(_("sourceQualifiedIds") = ujson.Null))),
      Set(MISSING_FIELD)
    )
    assertEquals(
      codesOf(
        Contracts.read[CanonicalLink](
          mutate(json)(_("provenance")("schemaVersion") = "canonical-link-v0")
        )
      ),
      Set(UNSUPPORTED_SCHEMA_VERSION)
    )
    val unordered = mutate(json)(_("sourceQualifiedIds") =
      ujson.Arr("openalex:W123#0", "dblp:conf/example/Example2024#0")
    )
    assert(codesOf(Contracts.read[CanonicalLink](unordered)).contains(INCONSISTENT_RECORD))
  }

  test("schema versions: new contracts are registered, unique, and `all` is unchanged") {
    assertEquals(SchemaVersions.ResolutionDecision.current, "resolution-decision-v1")
    assertEquals(SchemaVersions.CanonicalLink.current, "canonical-link-v2")
    assert(!SchemaVersions.all.exists(s => SchemaVersions.resolution.contains(s)))
    val currents = SchemaVersions.allKnown.map(_.current)
    assertEquals(currents.distinct.size, currents.size)
    assertEquals(
      researcherDecision.provenance.schemaVersion,
      SchemaVersions.ResolutionDecision.current
    )
    assertEquals(link.provenance.schemaVersion, SchemaVersions.CanonicalLink.current)
  }

  test("rd-v1 and cl-v1 are not work, researcher or node ids") {
    Vector(DecisionId, LinkId).foreach { id =>
      assert(!IdFormat.isWorkId(id), id)
      assert(!IdFormat.isResearcherId(id), id)
      assert(!IdFormat.isAnyNodeId(id), id)
    }
    assert(IdFormat.isResolutionDecisionId(DecisionId))
    assert(!IdFormat.isResolutionDecisionId(LinkId))
    assert(IdFormat.isCanonicalLinkId(LinkId))
    assert(IdFormat.isNamespacedId(DecisionId))
    assert(!IdFormat.isNamespacedId("rd-v1:short"))
  }

  test("H3: one-based pair positions convert to zero-based ordinals only via AuthorPosition") {
    assertEquals(AuthorPosition.fromOrdinal(0), Right(1))
    assert(AuthorPosition.fromOrdinal(-1).isLeft)
    assert(AuthorPosition.fromOrdinal(Int.MaxValue).isLeft)
    assertEquals(pairCandidate.authorPositionA, mention0.ordinal + 1)
  }
}
