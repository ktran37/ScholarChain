package org.scholarchain.entityresolution

import java.util.concurrent.atomic.AtomicInteger

import org.scholarchain.core.*
import org.scholarchain.entityresolution.adjudicate.*
import org.scholarchain.entityresolution.features.ResearcherFeatures
import org.scholarchain.entityresolution.model.MentionView
import org.scholarchain.entityresolution.norm.NameParser
import org.scholarchain.entityresolution.policy.PolicyLoader
import org.scholarchain.entityresolution.resolve.*
import org.scholarchain.entityresolution.run.*

/** P5-WO-09 round 10 (review round 8 findings F1, F2, F3, F10, F11). A pair held by
  * RI-GUARD-CROSS-SCRIPT never reaches the LLM stage (F1); the audit shadow applies the same guard
  * (F2); script sets are computed on the cleaned name (F3); the manifest does not name H3 (F10);
  * initials count code points (F11). Whether a model verdict may ever count as independent evidence
  * for a guarded pair is a human decision (H3).
  */
class Round10Spec extends munit.FunSuite {
  import Fixtures.*

  private lazy val rpol = PolicyLoader.load(ResolutionTask.RESEARCHER_IDENTITY).toOption.get
  private lazy val rp = Pipelines.researcher(rpol, ctx)
  private val O1 = "0000-0002-1825-0097"
  private val oa = SourceType.OPENALEX

  private def res(a: MentionView, b: MentionView) =
    rp.resolve(a, b).fold(v => fail(v.toString), identity)

  private def left(name: String, orcid: Option[String] = None) = mention(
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
  private def right(name: String, orcid: Option[String] = None) = mention(
    source = oa,
    recordId = "W1",
    name = name,
    orcid = orcid,
    workKey = "doi:10.1000/b",
    doi = Some("10.1000/b"),
    year = Some(2022),
    title = Some("Graph neural networks for logistics"),
    venue = Some("ICML"),
    affiliations = Vector("Institute of Logistics, B"),
    coauthors = Vector("q1", "q2", "q3")
  )

  private def adjudicatorWith(
      calls: AtomicInteger,
      rejectAtOrBelow: Double = 0.4
  ): BoundedAdjudicator = {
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
    val double = new ThresholdDouble(0.7, rejectAtOrBelow)
    val counting = new Adjudicator {
      def complete(prompt: String): Either[String, String] = {
        calls.incrementAndGet()
        double.complete(prompt)
      }
      override def describe: String = double.describe
    }
    new BoundedAdjudicator(cfg, counting, new InMemoryAdjudicationCache)
  }

  private def runPairs(pairs: Vector[(String, MentionView, MentionView)], adj: BoundedAdjudicator) =
    Resolver
      .run(
        ResolveInput(
          "",
          "fixtures/in.jsonl",
          "sha256:" + "a" * 64,
          "2026-11-06T00:00:00Z",
          Some(adj),
          llmPolicyOverride = true,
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

  // ---- F1 -------------------------------------------------------------------------------------

  test("F1: a guarded cross-script pair stays UNRESOLVED and never reaches the LLM double") {
    val calls = new AtomicInteger(0)
    val adj = adjudicatorWith(calls)
    val out = runPairs(Vector(("pair-guarded", left("山田 太郎"), right("Victor N. Kravets"))), adj)
    val d = out.decisions.head
    assertEquals(d.outcome, MatchOutcome.UNRESOLVED)
    assertEquals(d.path, ResolutionPath.DETERMINISTIC_BIBLIOGRAPHIC)
    assert(d.rulesFired.contains("RI-GUARD-CROSS-SCRIPT"), d.rulesFired.toString)
    assert(d.score.exists(_ <= 0.4), d.score.toString) // the double would REJECT on this score
    assertEquals(calls.get(), 0, "the double must get 0 calls for a guarded pair")
    assert(!out.decisions.exists(_.path == ResolutionPath.LLM_ADJUDICATED))
    val c = ujson.read(out.manifestJson)("counters")("RESEARCHER_IDENTITY")
    assertEquals(c("crossScriptGuarded").num.toLong, 1L)
    assertEquals(c("crossScriptGuardSkippedLlm").num.toLong, 1L)
    val adjLines = out.files("adjudication/adjudications.jsonl").linesIterator.toVector
    assertEquals(adjLines.size, 1)
    val rec = ujson.read(adjLines.head)
    assertEquals(rec("result").str, "SKIPPED")
    assertEquals(rec("code").str, "CROSS_SCRIPT_GUARD_NO_LLM")
  }

  test("F1: without an adjudicator the guarded count is recorded and nothing is skipped") {
    val out = Resolver
      .run(
        ResolveInput(
          "",
          "fixtures/in.jsonl",
          "sha256:" + "a" * 64,
          "2026-11-06T00:00:00Z",
          None,
          intake = Some(
            IntakeResult(
              Vector(
                InputPair(
                  1,
                  "pair-guarded",
                  ResolutionTask.RESEARCHER_IDENTITY,
                  left("山田 太郎"),
                  right("Victor N. Kravets")
                )
              ),
              Vector.empty
            )
          )
        )
      )
      .fold(e => fail(e), identity)
    val c = ujson.read(out.manifestJson)("counters")("RESEARCHER_IDENTITY")
    assertEquals(c("crossScriptGuarded").num.toLong, 1L)
    assertEquals(c("crossScriptGuardSkippedLlm").num.toLong, 0L)
  }

  // ---- F2 -------------------------------------------------------------------------------------

  test("F2: an ORCID-accepted CJK vs Latin pair with a low masked score raises no disagreement") {
    val r = res(left("山田 太郎", Some(O1)), right("Victor N. Kravets", Some(O1)))
    assertEquals(
      (r.decision.outcome, r.decision.path),
      (MatchOutcome.ACCEPTED, ResolutionPath.EXACT_IDENTIFIER)
    )
    assertEquals(r.disagreement, false, s"shadow=${r.shadowOutcome}")
    assertEquals(r.shadowOutcome, Some(MatchOutcome.UNRESOLVED))
  }

  test("F2 control: an ORCID-accepted same-script pair with a low masked score still disagrees") {
    val r = res(left("Alice Smith", Some(O1)), right("Zed Jones", Some(O1)))
    assertEquals(r.decision.outcome, MatchOutcome.ACCEPTED)
    assertEquals(r.shadowOutcome, Some(MatchOutcome.REJECTED))
    assertEquals(r.disagreement, true)
  }

  // ---- F3 -------------------------------------------------------------------------------------

  test(
    "F3: letter scripts are computed on the cleaned name (mathematical alphanumerics are Latin)"
  ) {
    val fancy = "𝐀𝐥𝐢𝐜𝐞 Smith"
    val a = left(fancy)
    val b = right("Zed Jones")
    assertEquals(ResearcherRules.crossScript(a, b), false)
    assertEquals(ResearcherRules.crossScript(b, a), false)
    val d = res(a, b).decision
    assert(
      !d.reasonCodes.contains("CROSS_SCRIPT_NAME_NO_INDEPENDENT_EVIDENCE"),
      d.reasonCodes.toString
    )
    assert(!d.rulesFired.contains("RI-GUARD-CROSS-SCRIPT"), d.rulesFired.toString)
    assertEquals(d.outcome, MatchOutcome.REJECTED)
  }

  test("F3: letterScripts(clean) of a fullwidth Latin name is LATIN only") {
    assertEquals(
      ResearcherRules.letterScripts("Ａｌｉｃｅ Smith"),
      Set(java.lang.Character.UnicodeScript.LATIN)
    )
  }

  // ---- F10 ------------------------------------------------------------------------------------

  test("F10: the manifest knownLimits do not name the pending human confirmation H3") {
    val out = runPairs(
      Vector(("pair-guarded", left("山田 太郎"), right("Victor N. Kravets"))),
      adjudicatorWith(new AtomicInteger(0))
    )
    val limits = ujson.read(out.manifestJson)("knownLimits").arr.map(_.str)
    assert(limits.exists(_.contains("cross-script guard")), limits.toString)
    assert(!limits.exists(_.toLowerCase.contains("pending")), limits.toString)
    assert(!limits.exists(_.contains("H3")), limits.toString)
  }

  // ---- F11 ------------------------------------------------------------------------------------

  test("F11: a one-code-point CJK given name (astral Han) is an initial, as in NameParser") {
    def parsed(s: String) = NameParser.parse(s).toOption.get
    val astral = parsed("山田 𠮷")
    val bmp = parsed("山田 郎")
    assert(astral.givenIsInitialOnly)
    assert(bmp.givenIsInitialOnly)
    assertEquals(ResearcherFeatures.initialsAgreement(astral, astral), Some(0.5))
    assertEquals(
      ResearcherFeatures.initialsAgreement(astral, astral),
      ResearcherFeatures.initialsAgreement(bmp, bmp)
    )
    // two different astral characters share a high surrogate: not a matching initial
    val other = parsed("山田 𠮸")
    assertEquals(ResearcherFeatures.initialsAgreement(astral, other), Some(0.0))
  }
}
