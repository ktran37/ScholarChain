package org.scholarchain.entityresolution

import java.util.concurrent.atomic.AtomicInteger

import org.scholarchain.core.*
import org.scholarchain.entityresolution.adjudicate.*
import org.scholarchain.entityresolution.model.MentionView
import org.scholarchain.entityresolution.policy.PolicyLoader
import org.scholarchain.entityresolution.resolve.*
import org.scholarchain.entityresolution.run.*

/** P5-WO-09 round 11, R9-2: no cross-script pair that no identifier or deterministic rule decided
  * goes to the LLM stage, whether the score is at or below reject (guarded) or inside the
  * unresolved band. A model verdict never counts as independent evidence for such a pair (H3
  * decided, option b, `er-resolve/7`).
  */
class Round11Spec extends munit.FunSuite {
  import Fixtures.*

  private def han(orcid: Option[String] = None) = mention(
    name = "山田 太郎",
    orcid = orcid,
    workKey = "doi:10.1000/a",
    doi = Some("10.1000/a"),
    year = Some(1990),
    title = Some("Quantum chromodynamics on a lattice"),
    venue = Some("Phys Rev D"),
    affiliations = Vector("Dept of Physics, Univ A"),
    coauthors = Vector("p1", "p2", "p3")
  )
  private def latin(name: String, orcid: Option[String] = None): MentionView = mention(
    source = SourceType.OPENALEX,
    recordId = "W1",
    name = name,
    orcid = orcid,
    workKey = "doi:10.1000/a",
    doi = Some("10.1000/a"),
    year = Some(1990),
    title = Some("Quantum chromodynamics on a lattice"),
    venue = Some("Phys Rev D"),
    affiliations = Vector("Dept of Physics, Univ A"),
    coauthors = Vector("p1", "p2", "p3")
  )

  private def adjudicatorWith(calls: AtomicInteger): BoundedAdjudicator = {
    val cfg = AdjudicationConfig(
      true,
      10000,
      120,
      6000,
      2000,
      "test-double/threshold-1",
      PromptV1.Version,
      "-"
    )
    val double = new ThresholdDouble(0.7, 0.4)
    val counting = new Adjudicator {
      def complete(prompt: String): Either[String, String] = {
        calls.incrementAndGet()
        double.complete(prompt)
      }
      override def describe: String = double.describe
    }
    new BoundedAdjudicator(cfg, counting, new InMemoryAdjudicationCache)
  }

  private def runWith(
      pairs: Vector[(String, MentionView, MentionView)],
      adj: Option[BoundedAdjudicator]
  ) =
    Resolver
      .run(
        ResolveInput(
          "",
          "fixtures/in.jsonl",
          "sha256:" + "a" * 64,
          "2026-11-06T00:00:00Z",
          adj,
          llmPolicyOverride = adj.isDefined,
          intake = Some(
            IntakeResult(
              pairs.zipWithIndex.map { case ((pid, l, r), i) =>
                InputPair(i + 1, pid, ResolutionTask.RESEARCHER_IDENTITY, l, r)
              },
              Vector.empty
            )
          )
        )
      )
      .fold(e => fail(e), identity)

  private lazy val rp =
    Pipelines.researcher(PolicyLoader.load(ResolutionTask.RESEARCHER_IDENTITY).toOption.get, ctx)

  private val inBandPair = ("pair-inband", han(), latin("Taro Yamada"))

  test("R9-2 fixture: the cross-script pair has a score strictly inside the band") {
    val r = rp.resolve(inBandPair._2, inBandPair._3).toOption.get
    val th = rp.policy.policy.thresholds
    val s = r.decision.score.get
    assert(s > th.reject && s < th.accept, s.toString)
    assert(s <= 0.4, s"the double would REJECT on this score: $s")
    assertEquals(r.decision.outcome, MatchOutcome.UNRESOLVED)
    assertEquals(r.decision.path, ResolutionPath.PROBABILISTIC)
    assertEquals(r.crossScriptGuarded, false)
  }

  test("R9-2: an in-band cross-script pair is not sent to the double and stays UNRESOLVED") {
    val calls = new AtomicInteger(0)
    val out = runWith(Vector(inBandPair), Some(adjudicatorWith(calls)))
    val d = out.decisions.head
    assertEquals(calls.get(), 0, "the double must get 0 calls for a cross-script pair")
    assertEquals(d.outcome, MatchOutcome.UNRESOLVED)
    assertEquals(d.path, ResolutionPath.PROBABILISTIC)
    assert(!out.decisions.exists(_.path == ResolutionPath.LLM_ADJUDICATED))
    val c = ujson.read(out.manifestJson)("counters")("RESEARCHER_IDENTITY")
    assertEquals(c("crossScriptGuarded").num.toLong, 0L)
    assertEquals(c("crossScriptInBand").num.toLong, 1L)
    assertEquals(c("crossScriptInBandSkippedLlm").num.toLong, 1L)
    val rec = ujson.read(out.files("adjudication/adjudications.jsonl").linesIterator.next())
    assertEquals(rec("result").str, "SKIPPED")
    assertEquals(rec("code").str, "CROSS_SCRIPT_GUARD_NO_LLM")
  }

  test("R9-2: without an adjudicator the in-band count is recorded and nothing is skipped") {
    val out = runWith(Vector(inBandPair), None)
    val c = ujson.read(out.manifestJson)("counters")("RESEARCHER_IDENTITY")
    assertEquals(c("crossScriptInBand").num.toLong, 1L)
    assertEquals(c("crossScriptInBandSkippedLlm").num.toLong, 0L)
  }

  test("R9-2 control: an in-band SAME-script pair is still offered to the double") {
    val calls = new AtomicInteger(0)
    val a = mention(
      name = "Taro Yamada",
      workKey = "doi:10.1000/a",
      doi = Some("10.1000/a"),
      year = Some(1990),
      title = Some("Quantum chromodynamics on a lattice"),
      venue = Some("Phys Rev D"),
      affiliations = Vector("Dept of Physics, Univ A"),
      coauthors = Vector("p1", "p2", "p3")
    )
    val b = latin("T. Yamada")
    val res = rp.resolve(a, b).toOption.get
    assertEquals(res.decision.outcome, MatchOutcome.UNRESOLVED, res.decision.score.toString)
    assertEquals(res.decision.path, ResolutionPath.PROBABILISTIC)
    val out = runWith(Vector(("pair-same-script", a, b)), Some(adjudicatorWith(calls)))
    assert(calls.get() >= 1, "same-script in-band pair must still reach the adjudicator")
    val c = ujson.read(out.manifestJson)("counters")("RESEARCHER_IDENTITY")
    assertEquals(c("crossScriptInBand").num.toLong, 0L)
    assertEquals(c("crossScriptInBandSkippedLlm").num.toLong, 0L)
  }

  test("R9-2: the knownLimits wording covers the in-band case") {
    val out = runWith(Vector(inBandPair), None)
    val limits = ujson.read(out.manifestJson)("knownLimits").arr.map(_.str)
    val g = limits.find(_.startsWith("cross-script guard")).get
    assert(g.contains("inside the unresolved band"), g)
    assert(g.contains(Resolver.CodeVersion), g)
  }

  test("R9-6: knownLimits derives the tool version from CodeVersion") {
    val out = runWith(Vector(inBandPair), None)
    val limits = ujson.read(out.manifestJson)("knownLimits").arr.map(_.str)
    val g = limits.find(_.startsWith("cross-script guard")).get
    assert(g.startsWith(s"cross-script guard (${Resolver.CodeVersion})"), g)
  }
}
