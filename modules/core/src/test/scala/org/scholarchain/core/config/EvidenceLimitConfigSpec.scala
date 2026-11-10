package org.scholarchain.core.config

import munit.FunSuite
import org.scholarchain.core.{ResolutionDecision, ScholarPickler, TestSupport, Violation}
import org.scholarchain.core.ViolationCode.*

import ConfigFixtures.*

/** The configuration path of the decision evidence bound
  * (`entityResolution.maxEvidencePerDecision`, P5-WO-31, human decision F11). The field is required
  * like every other bound; a zero or negative value is refused as `INVALID_VALUE`.
  */
class EvidenceLimitConfigSpec extends FunSuite with TestSupport {

  private val Path = "entityResolution.maxEvidencePerDecision"

  private def resolve(
      tree: ujson.Value,
      env: Map[String, String] = Map.empty
  ): Either[Vector[Violation], ScholarChainConfig] =
    ConfigResolver.resolve(Vector(ConfigLayer("test", tree)), env)

  private def violationsOf(
      result: Either[Vector[Violation], ScholarChainConfig]
  ): Vector[Violation] =
    result match {
      case Left(vs) => vs
      case Right(c) => fail(s"expected violations, got a configuration: $c")
    }

  private def withBound(value: ujson.Value): ujson.Value = {
    val t = sampleTree
    t("entityResolution")("maxEvidencePerDecision") = value
    t
  }

  test("evidence bound: the field is required and has its environment name") {
    val spec = ConfigSchema.spec(Vector("entityResolution", "maxEvidencePerDecision"))
    assert(spec.exists(_.required), "maxEvidencePerDecision must be required")
    assertEquals(
      ConfigSchema.envName(Vector("entityResolution", "maxEvidencePerDecision")),
      "SCHOLARCHAIN_ENTITY_RESOLUTION_MAX_EVIDENCE_PER_DECISION"
    )
  }

  test("evidence bound: the sample document carries the documented default") {
    assertEquals(
      sample.entityResolution.maxEvidencePerDecision,
      ResolutionDecision.DefaultMaxEvidence
    )
  }

  test("evidence bound: a missing bound is MISSING_FIELD, not a silent default") {
    val t = sampleTree
    t("entityResolution").obj.remove("maxEvidencePerDecision")
    val vs = violationsOf(resolve(t))
    assert(
      vs.exists(v => v.code == MISSING_FIELD && v.path == Path),
      vs.mkString("; ")
    )
  }

  test("evidence bound: a document value reaches the typed configuration") {
    val c = okAll(resolve(withBound(ujson.Num(3))))
    assertEquals(c.entityResolution.maxEvidencePerDecision, 3)
    assert(
      ResolutionDecision.evidenceLimitValidator(c.entityResolution.maxEvidencePerDecision).isRight
    )
  }

  test("evidence bound: the environment overrides the document value") {
    val c =
      resolve(sampleTree, Map("SCHOLARCHAIN_ENTITY_RESOLUTION_MAX_EVIDENCE_PER_DECISION" -> "7"))
    assertEquals(c.map(_.entityResolution.maxEvidencePerDecision), Right(7))
  }

  test("evidence bound: zero and negative values are refused as INVALID_VALUE at the field path") {
    Seq(ujson.Num(0), ujson.Num(-1), ujson.Num(-64)).foreach { value =>
      val vs = violationsOf(resolve(withBound(value)))
      assert(
        vs.exists(v => v.code == INVALID_VALUE && v.path == Path),
        vs.mkString("; ")
      )
    }
  }

  test("evidence bound: a zero or negative value from the environment is refused the same way") {
    Seq("0", "-1").foreach { raw =>
      val vs = violationsOf(
        resolve(
          sampleTree,
          Map("SCHOLARCHAIN_ENTITY_RESOLUTION_MAX_EVIDENCE_PER_DECISION" -> raw)
        )
      )
      assert(vs.exists(v => v.code == INVALID_VALUE && v.path == Path), vs.mkString("; "))
    }
  }

  test("evidence bound: the typed entity-resolution configuration round-trips with the bound") {
    val er = sample.entityResolution.copy(maxEvidencePerDecision = 12)
    val json = ScholarPickler.write(er)
    assertEquals(ScholarPickler.read[EntityResolutionConfig](json), er)
    assertEquals(ujson.read(json)("maxEvidencePerDecision").num.toInt, 12)
  }
}
