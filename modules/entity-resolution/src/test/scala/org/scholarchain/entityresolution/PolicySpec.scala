package org.scholarchain.entityresolution

import org.scholarchain.core.{Hashing, ResolutionTask}
import org.scholarchain.entityresolution.policy.*

class PolicySpec extends munit.FunSuite {

  private def load(t: ResolutionTask) = PolicyLoader.load(t).fold(e => fail(e.toString), identity)

  test("both tasks have a versioned policy, marked UNCALIBRATED, with a content hash") {
    for (t <- ResolutionTask.values) {
      val lp = load(t)
      assert(lp.policy.version.nonEmpty)
      assertEquals(lp.policy.calibrationStatus, "UNCALIBRATED")
      assert(lp.hash.matches("sha256:[0-9a-f]{64}"), lp.hash)
      assertEquals(lp.policy.featureVersion, "features/1")
      assertEquals(lp.policy.idRulesVersion, "id-rules/2")
      assertEquals(lp.policy.task, t)
    }
    assert(
      load(ResolutionTask.WORK).policy.version != load(
        ResolutionTask.RESEARCHER_IDENTITY
      ).policy.version
    )
  }

  test("the hash is the sha256 of the policy file bytes (reproducible)") {
    val lp = load(ResolutionTask.WORK)
    val bytes = PolicyLoader.rawBytes(ResolutionTask.WORK).toOption.get
    assertEquals(lp.hash, Hashing.textHash(new String(bytes, "UTF-8")))
  }

  test("thresholds satisfy reject < neutral < accept and the unresolved band is non-empty") {
    for (t <- ResolutionTask.values) {
      val p = load(t).policy
      assert(p.thresholds.reject < p.neutralScore && p.neutralScore < p.thresholds.accept)
    }
  }

  test("weights are non-negative, finite, name only defined features, and have positive total") {
    val rp = load(ResolutionTask.RESEARCHER_IDENTITY).policy
    assert(rp.weights.keySet.subsetOf(features.FeatureDefs.ResearcherFeatures.toSet))
    val wp = load(ResolutionTask.WORK).policy
    assert(wp.weights.keySet.subsetOf(features.FeatureDefs.WorkFeatures.toSet))
    for (p <- Seq(rp, wp)) {
      assert(p.weights.values.forall(w => w >= 0 && !w.isNaN && !w.isInfinite))
      assert(p.weights.values.sum > 0)
    }
  }

  test("LLM adjudication is disabled by default in both policies and bounded") {
    for (t <- ResolutionTask.values) {
      val l = load(t).policy.llm
      assert(!l.enabled)
      assert(l.maxCalls > 0 && l.maxCalls <= 10000)
      assert(l.timeoutMillis > 0 && l.timeoutMillis <= 120000)
      assert(l.maxFieldChars > 0 && l.maxPromptChars > 0)
    }
  }

  test("bounds are present and positive") {
    for (t <- ResolutionTask.values) {
      val b = load(t).policy.bounds
      assert(b.maxPairs > 0 && b.maxItems > 0 && b.maxPairsPerItem > 0 && b.maxClusterSize > 1)
    }
  }

  private val good =
    """{"policyVersion":"p/1","featureVersion":"features/1","idRulesVersion":"id-rules/2",
      |"task":"WORK","calibration":{"status":"UNCALIBRATED","note":"n"},
      |"thresholds":{"accept":0.8,"reject":0.3},"neutralScore":0.5,
      |"weights":{"title.similarity":1.0},"params":{},"sourceReliability":{"dblp":0.9},
      |"reliabilityShrink":0.0,
      |"bounds":{"maxPairs":10,"maxItems":10,"maxPairsPerItem":5,"maxClusterSize":5},
      |"llm":{"enabled":false,"maxCalls":1,"maxFieldChars":10,"maxPromptChars":100,"timeoutMillis":10}}""".stripMargin

  test("a valid minimal policy parses") {
    assert(PolicyLoader.parse(good).isRight, PolicyLoader.parse(good).toString)
  }

  test("invalid policies are rejected with reasons") {
    def bad(from: String, to: String) = PolicyLoader.parse(good.replace(from, to))
    assert(bad("\"accept\":0.8", "\"accept\":0.2").isLeft, "accept below reject")
    assert(bad("\"neutralScore\":0.5", "\"neutralScore\":0.9").isLeft, "neutral outside band")
    assert(bad("\"title.similarity\":1.0", "\"bogus.feature\":1.0").isLeft, "unknown feature")
    assert(bad("\"title.similarity\":1.0", "\"title.similarity\":-1.0").isLeft, "negative weight")
    assert(
      bad("\"UNCALIBRATED\"", "\"CALIBRATED\"").isLeft,
      "CALIBRATED needs partition provenance"
    )
    assert(bad("\"UNCALIBRATED\"", "\"MAYBE\"").isLeft)
    assert(bad("\"maxPairs\":10", "\"maxPairs\":0").isLeft)
    assert(bad("\"enabled\":false", "\"enabled\":\"x\"").isLeft)
    assert(PolicyLoader.parse("not json").isLeft)
    assert(PolicyLoader.parse("{}").isLeft)
    assert(bad("\"idRulesVersion\":\"id-rules/2\"", "\"idRulesVersion\":\"id-rules/9\"").isLeft)
  }

  test("a CALIBRATED policy must name the calibration partition and labels provenance") {
    val cal = good.replace(
      "\"status\":\"UNCALIBRATED\",\"note\":\"n\"",
      "\"status\":\"CALIBRATED\",\"note\":\"n\",\"labelsSha256\":\"sha256:" + "a" * 64 + "\",\"splitManifestSha256\":\"sha256:" + "b" * 64 + "\",\"partition\":\"CALIBRATION\""
    )
    assert(PolicyLoader.parse(cal).isRight, PolicyLoader.parse(cal).toString)
    assert(PolicyLoader.parse(cal.replace("\"CALIBRATION\"", "\"HELD_OUT\"")).isLeft)
  }
}
