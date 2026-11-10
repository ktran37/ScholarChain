package org.scholarchain.core

import munit.FunSuite

import ViolationCode.*

/** The evidence bound of `ResolutionDecision` (P5-WO-31, human decision F11). An oversized evidence
  * list is rejected with `EVIDENCE_LIMIT_EXCEEDED`; it is never truncated.
  */
class EvidenceLimitSpec extends FunSuite with TestSupport {
  import Fixtures.*

  private val DecisionId = "rd-v1:406d3ac5b79f342bbc329327c489039e"

  /** A valid ACCEPTED researcher decision whose evidence holds `n` distinct PRESENT features. */
  private def decisionWith(n: Int): ResolutionDecision = ResolutionDecision(
    decisionId = DecisionId,
    task = ResolutionTask.RESEARCHER_IDENTITY,
    candidateId = Some(MatchCandidateId),
    leftId = M1,
    rightId = M0,
    path = ResolutionPath.EXACT_IDENTIFIER,
    outcome = MatchOutcome.ACCEPTED,
    score = Some(1.0),
    evidence = Vector.tabulate(n)(i => DecisionEvidence.present(s"feature$i", 1.0)),
    rulesFired = Vector("exact-orcid"),
    reasonCodes = Vector("EXACT_ORCID_MATCH"),
    policyVersion = "er-v1",
    featureVersion = "features-v1",
    decidedAt = "2026-08-02T00:00:00Z",
    runId = RunId,
    provenance = derivedProv(SchemaVersions.ResolutionDecision, "er/decisions/1")
  )

  private def validate(d: ResolutionDecision): Vector[Violation] =
    ResolutionDecision.validator.validate(d)

  private def boundOf(n: Int): Either[Violation, Validator[ResolutionDecision]] =
    ResolutionDecision.evidenceLimitValidator(n)

  private def validatorOf(n: Int): Validator[ResolutionDecision] = ok(boundOf(n))

  test("evidence bound: the documented default is 64") {
    assertEquals(ResolutionDecision.DefaultMaxEvidence, 64)
  }

  test(
    "evidence bound: a decision with exactly the default bound of evidence entries is accepted"
  ) {
    val d = decisionWith(ResolutionDecision.DefaultMaxEvidence)
    assertEquals(validate(d), Vector.empty[Violation])
    assert(Contracts.write(d).isRight)
  }

  test(
    "evidence bound: one entry above the default bound is rejected with EVIDENCE_LIMIT_EXCEEDED and no other violation"
  ) {
    val d = decisionWith(ResolutionDecision.DefaultMaxEvidence + 1)
    val vs = validate(d)
    assertEquals(vs.map(_.code).distinct, Vector(EVIDENCE_LIMIT_EXCEEDED))
    assertEquals(vs.map(_.path), Vector("evidence"))
    assert(vs.head.message.contains("64"), vs.head.message)
    assertEquals(codesOf(Contracts.write(d)), Set(EVIDENCE_LIMIT_EXCEEDED))
  }

  test("evidence bound: an oversized list is never truncated, written, or read back") {
    val d = decisionWith(ResolutionDecision.DefaultMaxEvidence + 1)
    // the record is unchanged: nothing removes entries before the check
    assertEquals(d.evidence.size, ResolutionDecision.DefaultMaxEvidence + 1)
    // the wire form is produced without validators; the read path through Contracts still rejects
    val json = ScholarPickler.write(d)
    assertEquals(
      codesOf(Contracts.read[ResolutionDecision](json)),
      Set(EVIDENCE_LIMIT_EXCEEDED)
    )
  }

  test("evidence bound: a configured bound changes the bound, in both directions") {
    val three = validatorOf(3)
    assertEquals(three.validate(decisionWith(3)), Vector.empty[Violation])
    assertEquals(
      three.validate(decisionWith(4)).map(_.code).distinct,
      Vector(EVIDENCE_LIMIT_EXCEEDED)
    )

    val hundred = validatorOf(100)
    assertEquals(hundred.validate(decisionWith(65)), Vector.empty[Violation])
    assertEquals(hundred.validate(decisionWith(100)), Vector.empty[Violation])
    assertEquals(
      hundred.validate(decisionWith(101)).map(_.code).distinct,
      Vector(EVIDENCE_LIMIT_EXCEEDED)
    )
  }

  test("evidence bound: a configured bound of 1 accepts one entry and rejects two") {
    assertEquals(validatorOf(1).validate(decisionWith(1)), Vector.empty[Violation])
    assertEquals(
      validatorOf(1).validate(decisionWith(2)).map(_.code).distinct,
      Vector(EVIDENCE_LIMIT_EXCEEDED)
    )
  }

  test("evidence bound: a zero or negative bound is refused as invalid configuration") {
    Seq(0, -1, Int.MinValue).foreach { n =>
      boundOf(n) match {
        case Left(v) =>
          assertEquals(v.code, INVALID_VALUE)
          assertEquals(v.path, "maxEvidence")
        case Right(_) => fail(s"a bound of $n must be refused")
      }
    }
  }

  test("evidence bound: a null evidence list is reported as null, not as a limit") {
    val codes = codesOf(Contracts.write(decisionWith(1).copy(evidence = null)))
    assert(!codes.contains(EVIDENCE_LIMIT_EXCEEDED), codes.toString)
  }
}
