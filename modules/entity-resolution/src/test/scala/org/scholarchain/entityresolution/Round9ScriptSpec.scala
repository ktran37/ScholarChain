package org.scholarchain.entityresolution

import org.scholarchain.core.*
import org.scholarchain.entityresolution.policy.PolicyLoader
import org.scholarchain.entityresolution.resolve.*

/** P5-WO-09 round 9 (review round 7, finding 2; human decision 6): a pair whose two names are in
  * different script classes is never rejected by spelling difference alone. Scope extension beyond
  * Latin/Greek/Cyrillic (CJK, Arabic, Hebrew, Thai, Devanagari, ...) was decided as H3 option b
  * (`er-resolve/7`, see `GuardOptionBSpec`). The task WORK has no names, so the guard does not
  * apply there.
  */
class Round9ScriptSpec extends munit.FunSuite {
  import Fixtures.*

  private lazy val rpol = PolicyLoader.load(ResolutionTask.RESEARCHER_IDENTITY).toOption.get
  private lazy val rp = Pipelines.researcher(rpol, ctx)
  private val O1 = "0000-0002-1825-0097"
  private val oa = SourceType.OPENALEX

  private def res(a: model.MentionView, b: model.MentionView) =
    rp.resolve(a, b).fold(v => fail(v.toString), identity)

  // different title, year, venue, affiliation and coauthors: a low-score pair
  private def lowLeft(name: String, orcid: Option[String] = None) = mention(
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
  private def lowRight(name: String, orcid: Option[String] = None) = mention(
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

  private val latin = "Victor N. Kravets"
  private val cases: Seq[(String, String, String)] = Seq(
    ("Han spaced vs Latin", "山田 太郎", latin),
    ("Han spaceless vs Latin", "山田太郎", latin),
    ("Kana vs Latin", "やまだ たろう", latin),
    ("Katakana vs Latin", "ヤマダ タロウ", latin),
    ("Hangul vs Latin", "김 민수", latin),
    ("Arabic vs Latin", "محمد علي", latin),
    ("Hebrew vs Latin", "דוד כהן", latin),
    ("Thai vs Latin", "สมชาย ใจดี", latin),
    ("Devanagari vs Latin", "राम कुमार", latin),
    ("Han vs Cyrillic", "山田 太郎", "В. В. Кравец"),
    ("Han vs Hangul", "山田 太郎", "김 민수")
  )

  cases.foreach { case (label, a, b) =>
    test(s"cross-script low-score pair is held UNRESOLVED, not REJECTED: $label (both orders)") {
      for ((x, y) <- Seq((a, b), (b, a))) {
        val d = res(lowLeft(x), lowRight(y)).decision
        assertEquals(d.outcome, MatchOutcome.UNRESOLVED, s"$x vs $y: ${d.reasonCodes}")
        assert(
          d.reasonCodes.contains("CROSS_SCRIPT_NAME_NO_INDEPENDENT_EVIDENCE"),
          d.reasonCodes.toString
        )
        assert(d.rulesFired.contains("RI-GUARD-CROSS-SCRIPT"), d.rulesFired.toString)
        assertEquals(d.path, ResolutionPath.DETERMINISTIC_BIBLIOGRAPHIC)
        assert(d.score.exists(_ <= rpol.policy.thresholds.reject), d.score.toString)
        assertEquals(summon[Validator[ResolutionDecision]].validate(d), Vector.empty[Violation])
      }
    }
  }

  test("independent exact-identifier evidence still decides a CJK vs Latin pair (ORCID)") {
    val d = res(lowLeft("山田 太郎", Some(O1)), lowRight(latin, Some(O1))).decision
    assertEquals((d.outcome, d.path), (MatchOutcome.ACCEPTED, ResolutionPath.EXACT_IDENTIFIER))
  }

  test("control: two Latin names of one script class are not held by the cross-script guard") {
    val d = res(lowLeft("Alice Smith"), lowRight("Zed Jones")).decision
    assertEquals(d.outcome, MatchOutcome.REJECTED)
    assert(!d.reasonCodes.contains("CROSS_SCRIPT_NAME_NO_INDEPENDENT_EVIDENCE"))
  }

  test("control: two Han names (same script) are not held by the cross-script guard") {
    for ((x, y) <- Seq(("山田 太郎", "鈴木 次郎"), ("鈴木 次郎", "山田 太郎"))) {
      val d = res(lowLeft(x), lowRight(y)).decision
      assert(
        !d.reasonCodes.contains("CROSS_SCRIPT_NAME_NO_INDEPENDENT_EVIDENCE"),
        d.reasonCodes.toString
      )
      // F4: pinned outcome. Han vs Han is one non-alphabetic script and is NOT guarded (README,
      // "Cross-script guard scope"): the low score decides, on the PROBABILISTIC path.
      assertEquals(
        (d.outcome, d.path),
        (MatchOutcome.REJECTED, ResolutionPath.PROBABILISTIC),
        d.reasonCodes.toString
      )
      assert(!d.rulesFired.contains("RI-GUARD-CROSS-SCRIPT"))
    }
  }

  test(
    "F4: a mixed Han+Latin name vs a Han name differs in letter scripts and is held UNRESOLVED"
  ) {
    // intended: the letter-script sets {HAN, LATIN} and {HAN} differ, so the pair is cross-script
    for ((x, y) <- Seq(("山田 Taro", "鈴木 次郎"), ("鈴木 次郎", "山田 Taro"))) {
      val d = res(lowLeft(x), lowRight(y)).decision
      assertEquals(
        (d.outcome, d.path),
        (MatchOutcome.UNRESOLVED, ResolutionPath.DETERMINISTIC_BIBLIOGRAPHIC),
        d.reasonCodes.toString
      )
      assert(d.rulesFired.contains("RI-GUARD-CROSS-SCRIPT"), d.rulesFired.toString)
    }
  }
}
