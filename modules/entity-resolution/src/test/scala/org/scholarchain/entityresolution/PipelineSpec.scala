package org.scholarchain.entityresolution

import org.scholarchain.core.*
import org.scholarchain.entityresolution.policy.PolicyLoader
import org.scholarchain.entityresolution.resolve.*

class PipelineSpec extends munit.FunSuite {
  import Fixtures.*

  private lazy val rpol = PolicyLoader.load(ResolutionTask.RESEARCHER_IDENTITY).toOption.get
  private lazy val wpol = PolicyLoader.load(ResolutionTask.WORK).toOption.get
  private lazy val rp = Pipelines.researcher(rpol, ctx)
  private lazy val wp = Pipelines.work(wpol, ctx)

  private val O1 = "0000-0002-1825-0097"
  private val O2 = "0000-0001-5109-3700"

  private def res(a: model.MentionView, b: model.MentionView) =
    rp.resolve(a, b).fold(v => fail(v.toString), identity)
  private def wres(a: model.WorkView, b: model.WorkView) =
    wp.resolve(a, b).fold(v => fail(v.toString), identity)

  private def validated(d: ResolutionDecision): Unit = {
    val vs = summon[Validator[ResolutionDecision]].validate(d)
    assertEquals(vs, Vector.empty[Violation])
    assert(Contracts.write(d).isRight)
  }

  private val oa = SourceType.OPENALEX

  // ---- researcher identity ------------------------------------------------------------------

  test("equal ORCID: ACCEPTED on the EXACT_IDENTIFIER path with the id as evidence") {
    val r = res(
      mention(orcid = Some(O1), name = "Alice Example"),
      mention(source = oa, recordId = "W1", orcid = Some(O1), name = "Alice B. Example")
    )
    val d = r.decision
    validated(d)
    assertEquals((d.outcome, d.path), (MatchOutcome.ACCEPTED, ResolutionPath.EXACT_IDENTIFIER))
    assert(d.rulesFired.exists(_.startsWith("id-rules/2:")))
    assert(d.evidence.exists(e => e.feature == "external.ids" && e.status == FeatureStatus.PRESENT))
    assertEquals(d.policyVersion, rpol.policy.version)
  }

  test("different ORCIDs: CONFLICT even for an identical name and shared position") {
    val r = res(
      mention(orcid = Some(O1)),
      mention(source = oa, recordId = "W1", orcid = Some(O2))
    )
    validated(r.decision)
    assertEquals(r.decision.outcome, MatchOutcome.CONFLICT)
    assertEquals(r.decision.path, ResolutionPath.EXACT_IDENTIFIER)
    assertEquals(r.decision.score, None)
  }

  test(
    "a DOI shared by two mentions is NOT proof: same work + same position + different names is not accepted"
  ) {
    val r = res(
      mention(name = "Alice Example"),
      mention(source = oa, recordId = "W1", name = "Zed Quux")
    )
    validated(r.decision)
    assertNotEquals(r.decision.outcome, MatchOutcome.ACCEPTED)
    assertEquals(r.decision.outcome, MatchOutcome.REJECTED)
  }

  test(
    "same work, same position, compatible names, no ID: DETERMINISTIC_BIBLIOGRAPHIC accept with rule recorded"
  ) {
    val r = res(
      mention(name = "Alice Beth Example"),
      mention(source = oa, recordId = "W1", name = "Alice B. Example")
    )
    validated(r.decision)
    assertEquals(
      (r.decision.outcome, r.decision.path),
      (MatchOutcome.ACCEPTED, ResolutionPath.DETERMINISTIC_BIBLIOGRAPHIC)
    )
    assert(r.decision.rulesFired.exists(_.contains("RI-D3")))
  }

  test(
    "same work, same position but the name only shares a surname: not deterministically accepted"
  ) {
    val r = res(
      mention(name = "Alice Example"),
      mention(source = oa, recordId = "W1", name = "Bob Example")
    )
    validated(r.decision)
    assertNotEquals(r.decision.outcome, MatchOutcome.ACCEPTED)
  }

  test("two positions of one source record are different people") {
    val r = res(
      mention(position = 1, name = "Alice Example"),
      mention(position = 2, name = "Alice Example")
    )
    validated(r.decision)
    assertEquals(r.decision.outcome, MatchOutcome.REJECTED)
    assert(r.decision.rulesFired.exists(_.contains("RI-D1")))
  }

  test("different DBLP homonym suffixes reject; one-sided suffix does not") {
    val a = mention(recordId = "a", workKey = "doi:10.1/a", name = "Wei Wang 0001")
    val b = mention(recordId = "b", workKey = "doi:10.1/b", name = "Wei Wang 0002")
    assertEquals(res(a, b).decision.outcome, MatchOutcome.REJECTED)
    val c = mention(source = oa, recordId = "W9", workKey = "doi:10.1/c", name = "Wei Wang")
    assertNotEquals(res(a, c).decision.outcome, MatchOutcome.REJECTED)
  }

  test("surname mismatch rejects on the deterministic path") {
    val r = res(
      mention(recordId = "a", workKey = "doi:10.1/a", name = "Alice Example"),
      mention(recordId = "b", workKey = "doi:10.1/b", name = "Alice Quux")
    )
    validated(r.decision)
    assertEquals(
      (r.decision.outcome, r.decision.path),
      (MatchOutcome.REJECTED, ResolutionPath.DETERMINISTIC_BIBLIOGRAPHIC)
    )
  }

  test(
    "cross-work, same full name, no other evidence: UNRESOLVED (common names are not merged on name alone)"
  ) {
    val r = res(
      mention(recordId = "a", workKey = "doi:10.1/a", name = "Wei Wang"),
      mention(recordId = "b", workKey = "doi:10.1/b", name = "Wei Wang")
    )
    validated(r.decision)
    assertEquals(r.decision.outcome, MatchOutcome.UNRESOLVED)
    assert(r.decision.score.isDefined && r.decision.thresholds.isDefined)
  }

  test(
    "cross-work with enough independent coauthor evidence and an exact name: accepted deterministically"
  ) {
    val co = Vector("Bob Other", "Carol Third", "Dan Fourth")
    val r = res(
      mention(recordId = "a", workKey = "doi:10.1/a", name = "Alice Example", coauthors = co),
      mention(recordId = "b", workKey = "doi:10.1/b", name = "Alice Example", coauthors = co)
    )
    validated(r.decision)
    assertEquals(r.decision.outcome, MatchOutcome.ACCEPTED)
    assert(r.decision.rulesFired.exists(_.contains("RI-D5")))
  }

  test("a common surname needs more shared coauthors than the default") {
    val co = Vector("Bob Other", "Carol Third")
    val r = res(
      mention(recordId = "a", workKey = "doi:10.1/a", name = "Wei Wang", coauthors = co),
      mention(recordId = "b", workKey = "doi:10.1/b", name = "Wei Wang", coauthors = co)
    )
    assertNotEquals(r.decision.outcome, MatchOutcome.ACCEPTED)
  }

  test("probabilistic decisions carry score, thresholds, features and stay inside the band") {
    val r = res(
      mention(
        recordId = "a",
        workKey = "doi:10.1/a",
        name = "Alice Beth Example",
        affiliations = Vector("MIT")
      ),
      mention(
        recordId = "b",
        workKey = "doi:10.1/b",
        name = "Alice Example",
        affiliations = Vector("MIT")
      )
    )
    validated(r.decision)
    assertEquals(r.decision.path, ResolutionPath.PROBABILISTIC)
    val t = r.decision.thresholds.get
    assertEquals(t, rpol.policy.thresholds)
    assert(r.decision.score.get >= 0 && r.decision.score.get <= 1)
    assertEquals(
      r.decision.evidence.map(_.feature).toSet,
      features.FeatureDefs.ResearcherFeatures.toSet
    )
  }

  test(
    "missing evidence on both sides is the baseline; present evidence on both sides moves the score"
  ) {
    val perfect = mention(recordId = "a", workKey = "doi:10.1/a", name = "Alice Example")
    val other = mention(recordId = "b", workKey = "doi:10.1/b", name = "Alice Example")
    val s = res(perfect, other).decision.score.get
    val neutral = rpol.policy.neutralScore
    assert(s > neutral && s < rpol.policy.thresholds.accept)
    // round 16 F4: start from the state where the data is PRESENT on both sides (the affiliation and
    // citation features are PRESENT only then), check that it is present, then remove it: the score
    // must return to the value of the missing state
    val withData = res(
      perfect.copy(affiliations = Vector("Present University"), citedWorkIds = Some(Vector("W-1"))),
      other.copy(affiliations = Vector("Present University"), citedWorkIds = Some(Vector("W-1")))
    )
    val withoutData = res(
      perfect.copy(affiliations = Vector.empty, citedWorkIds = None),
      other.copy(affiliations = Vector.empty, citedWorkIds = None)
    )
    def present(r: PairResult) = r.decision.evidence.count(_.status == FeatureStatus.PRESENT)
    assert(
      present(withData) > present(withoutData),
      s"${present(withData)} vs ${present(withoutData)}"
    )
    // round 17 N2: the missing state is the baseline, and the present state is a different
    // computation: it can fail if present evidence were ignored
    assertEquals(withoutData.decision.score.get, s)
    assertNotEquals(withData.decision.score.get, s)
  }

  test("pair order is canonical and the result does not depend on argument order") {
    val a = mention(recordId = "a", workKey = "doi:10.1/a", name = "Alice Example")
    val b = mention(recordId = "b", workKey = "doi:10.1/b", name = "Alice Examplf")
    val x = res(a, b).decision
    val y = res(b, a).decision
    assertEquals(x, y)
    assert(x.leftId < x.rightId)
  }

  test("a self pair is refused") {
    val a = mention()
    assert(rp.resolve(a, a).isLeft)
  }

  test("same inputs, same bytes (determinism)") {
    val a = mention(recordId = "a", workKey = "doi:10.1/a", name = "Alice Example")
    val b = mention(recordId = "b", workKey = "doi:10.1/b", name = "A. Example")
    assertEquals(Contracts.write(res(a, b).decision), Contracts.write(res(a, b).decision))
  }

  test("decision id is the core resolution decision id of task, pair and policy version") {
    val a = mention(recordId = "a", workKey = "doi:10.1/a")
    val b = mention(recordId = "b", workKey = "doi:10.1/b", name = "Zed Quux")
    val d = res(a, b).decision
    assertEquals(
      StableIds.resolutionDecisionId(
        ResolutionTask.RESEARCHER_IDENTITY,
        a.mentionId,
        b.mentionId,
        rpol.policy.version
      ),
      Right(d.decisionId)
    )
  }

  test("source-qualified mention ids differ across sources for one work and position (H5)") {
    val a = mention(source = SourceType.DBLP, recordId = "journals/x/A1")
    val b = mention(source = SourceType.OPENALEX, recordId = "W1")
    assertNotEquals(a.mentionId, b.mentionId)
    assert(IdFormat.isMentionId(a.mentionId))
  }

  test(
    "exact-ID accept disagreeing with a very low score is flagged as a disagreement, not changed"
  ) {
    val r = res(
      mention(orcid = Some(O1), name = "Alice Example"),
      mention(source = oa, recordId = "W1", orcid = Some(O1), name = "Zed Quux")
    )
    assertEquals(r.decision.outcome, MatchOutcome.ACCEPTED)
    assertEquals(r.shadowOutcome, Some(MatchOutcome.REJECTED))
    assert(r.disagreement)
  }

  // ---- work resolution ----------------------------------------------------------------------

  test("work: same DOI is an exact-ID accept; the work id is never researcher evidence") {
    val r = wres(
      work(doi = Some("10.1000/abc")),
      work(
        source = SourceType.CROSSREF,
        recordId = "10.1000/abc",
        doi = Some("https://doi.org/10.1000/ABC")
      )
    )
    validated(r.decision)
    assertEquals(
      (r.decision.outcome, r.decision.path),
      (MatchOutcome.ACCEPTED, ResolutionPath.EXACT_IDENTIFIER)
    )
    assertEquals(r.decision.task, ResolutionTask.WORK)
  }

  test("work: different DOIs are a CONFLICT even with identical titles") {
    val r = wres(
      work(doi = Some("10.1000/abc")),
      work(source = SourceType.CROSSREF, recordId = "10.1000/abd", doi = Some("10.1000/abd"))
    )
    validated(r.decision)
    assertEquals(r.decision.outcome, MatchOutcome.CONFLICT)
  }

  test("work: no ids, equal title, near year, same first author: deterministic accept") {
    val r = wres(
      work(recordId = "a", doi = None),
      work(
        source = SourceType.OPENALEX,
        recordId = "W5",
        title = "A Study of Widgets.",
        year = Some(2021)
      )
    )
    validated(r.decision)
    assertEquals(
      (r.decision.outcome, r.decision.path),
      (MatchOutcome.ACCEPTED, ResolutionPath.DETERMINISTIC_BIBLIOGRAPHIC)
    )
    assert(r.decision.rulesFired.exists(_.contains("WK-D1")))
  }

  test("work: unrelated titles reject deterministically") {
    val r = wres(
      work(recordId = "a"),
      work(
        source = SourceType.OPENALEX,
        recordId = "W5",
        title = "Quantum chromodynamics on a lattice"
      )
    )
    validated(r.decision)
    assertEquals(r.decision.outcome, MatchOutcome.REJECTED)
  }

  test("work: similar title with different first author is not deterministically accepted") {
    val r = wres(
      work(recordId = "a", authors = Vector("Alice Example")),
      work(source = SourceType.OPENALEX, recordId = "W5", authors = Vector("Zed Quux"))
    )
    validated(r.decision)
    assertNotEquals(r.decision.path, ResolutionPath.DETERMINISTIC_BIBLIOGRAPHIC)
    assertNotEquals(r.decision.outcome, MatchOutcome.ACCEPTED)
  }

  test("work: a shared repository URL alone does not accept") {
    val r = wres(
      work(
        recordId = "a",
        title = "Alpha study of things",
        repo = Vector("https://github.com/o/r")
      ),
      work(
        source = SourceType.OPENALEX,
        recordId = "W5",
        title = "Entirely different subject matter",
        year = Some(2010),
        authors = Vector("Zed Quux"),
        repo = Vector("https://github.com/o/r")
      )
    )
    assertNotEquals(r.decision.outcome, MatchOutcome.ACCEPTED)
  }

  test("work decisions use the WORK policy and work ids as endpoints") {
    val a = work(recordId = "a")
    val b = work(source = SourceType.OPENALEX, recordId = "W5")
    val d = wres(a, b).decision
    assertEquals(d.policyVersion, wpol.policy.version)
    assert(IdFormat.isWorkId(d.leftId) && IdFormat.isWorkId(d.rightId))
  }
}
