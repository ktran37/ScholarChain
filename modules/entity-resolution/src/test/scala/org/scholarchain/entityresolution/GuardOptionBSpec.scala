package org.scholarchain.entityresolution

import java.util.concurrent.atomic.AtomicInteger

import org.scholarchain.core.*
import org.scholarchain.entityresolution.adjudicate.*
import org.scholarchain.entityresolution.model.MentionView
import org.scholarchain.entityresolution.policy.{LoadedPolicy, PolicyLoader}
import org.scholarchain.entityresolution.resolve.*
import org.scholarchain.entityresolution.run.*

/** P5-WO-09 round 15 (human decision H3, option b): the cross-script safety guard covers ALL
  * supported scripts, including mixed-script and unknown-script names. A guarded pair stays
  * UNRESOLVED unless a validated exact researcher identifier (ORCID, OpenAlex author id, Semantic
  * Scholar author id) agrees and no authoritative identifier conflicts. A score never accepts a
  * guarded pair, a shared work DOI and an equal author position are not identity evidence (RI-D3
  * never accepts a guarded pair), and an LLM verdict never counts. Only the public pipeline and
  * resolver API is used here.
  */
class GuardOptionBSpec extends munit.FunSuite {
  import Fixtures.*

  private val O1 = "0000-0002-1825-0097"
  private val O2 = "0000-0001-5109-3700"

  private lazy val base = PolicyLoader.load(ResolutionTask.RESEARCHER_IDENTITY).toOption.get

  /** The shipped policy with low thresholds: a cross-script pair whose OTHER features agree reaches
    * the accept level by score alone, which is what the guard must not allow.
    */
  private lazy val lowPolicy: LoadedPolicy =
    LoadedPolicy(
      base.policy.copy(thresholds = DecisionThresholds(0.55, 0.2)),
      base.hash,
      base.resource
    )
  private lazy val lowPipe = Pipelines.researcher(lowPolicy, ctx)
  private lazy val defPipe = Pipelines.researcher(base, ctx)

  /** Two DIFFERENT works whose title, year, venue, affiliation and coauthors are equal: the name is
    * the only feature that differs, so the score depends on the name alone.
    */
  private def side(
      isRight: Boolean,
      name: String,
      orcid: Option[String] = None,
      authorId: Option[String] = None,
      sameWork: Boolean = false,
      n: Int = 1
  ): MentionView = {
    val wk = if (sameWork || !isRight) "doi:10.1000/a" else "doi:10.1000/b"
    mention(
      source = if (isRight) SourceType.OPENALEX else SourceType.DBLP,
      recordId = if (isRight) s"W$n" else s"journals/x/A$n",
      name = name,
      orcid = orcid,
      authorId = authorId,
      workKey = wk,
      doi = Some(wk.stripPrefix("doi:")),
      title = Some("Quantum chromodynamics on a lattice"),
      year = Some(1990),
      venue = Some("Phys Rev D"),
      affiliations = Vector("Dept of Physics, Univ A"),
      coauthors = Vector("p1", "p2", "p3")
    )
  }
  private def l(
      name: String,
      orcid: Option[String] = None,
      authorId: Option[String] = None,
      n: Int = 1
  ) = side(false, name, orcid, authorId, n = n)
  private def r(
      name: String,
      orcid: Option[String] = None,
      authorId: Option[String] = None,
      n: Int = 1
  ) = side(true, name, orcid, authorId, n = n)

  /** Held by the guard: UNRESOLVED, flagged as guarded (decision-time reject/accept withheld) or as
    * in-band (a score strictly inside the band is UNRESOLVED on the PROBABILISTIC path).
    */
  private def assertHeld(pr: PairResult, clue: String = ""): Unit = {
    assertEquals(pr.decision.outcome, MatchOutcome.UNRESOLVED, s"$clue ${pr.decision.reasonCodes}")
    assert(
      pr.crossScriptGuarded || pr.crossScriptInBand,
      s"$clue not flagged: ${pr.decision.rulesFired}"
    )
    if (pr.crossScriptGuarded) {
      assert(
        pr.decision.rulesFired.contains("RI-GUARD-CROSS-SCRIPT"),
        pr.decision.rulesFired.toString
      )
      assertEquals(pr.decision.path, ResolutionPath.DETERMINISTIC_BIBLIOGRAPHIC)
    } else assertEquals(pr.decision.path, ResolutionPath.PROBABILISTIC)
    assertEquals(
      summon[Validator[ResolutionDecision]].validate(pr.decision),
      Vector.empty[Violation]
    )
    assertEquals(pr.disagreement, false)
  }

  private def res(p: PairPipeline[MentionView], a: MentionView, b: MentionView) =
    p.resolve(a, b).fold(v => fail(v.toString), identity)

  private val latin = "Victor N. Kravets"

  private val scriptCases: Seq[(String, String)] = Seq(
    "Han spaced" -> "山田 太郎",
    "Han spaceless" -> "山田太郎",
    "Kana (hiragana)" -> "やまだ たろう",
    "Katakana" -> "ヤマダ タロウ",
    "Hangul" -> "김 민수",
    "Arabic" -> "محمد علي",
    "Hebrew" -> "דוד כהן",
    "Thai" -> "สมชาย ใจดี",
    "Devanagari" -> "राम कुमार",
    "Cyrillic" -> "Виктор Кравец"
  )

  // ---- high-scoring cross-script pairs ------------------------------------------------------

  scriptCases.foreach { (label, other) =>
    // round 16 F5: the name states what the assertion checks (the held outcome), not the score level
    test(
      s"a cross-script pair with Latin-equal features is held, not decided by score: $label vs Latin"
    ) {
      for ((x, y) <- Seq((other, latin), (latin, other))) {
        // fixture sanity: the same features with a Latin name on both sides reach the accept level
        assertHeld(res(lowPipe, l(x), r(y)), s"$x vs $y")
      }
    }
  }

  test("fixture: the other features of the matrix pairs reach the accept level of the low policy") {
    val d = res(lowPipe, l("Victor Kravets"), r("Victor Kravets")).decision
    assert(d.score.exists(_ >= 0.55), d.score.toString)
    // the cross-script pairs score below that (their name feature is ~0), so the matrix above
    // exercises the guard through the low-reject and in-band branches; the next tests use pairs
    // whose NAME agrees (mixed-script names) and reach the accept level of the DEFAULT policy
  }

  // ---- mixed-script names: score at or above the DEFAULT accept level ------------------------

  private val mixedCases: Seq[(String, String, String)] = Seq(
    ("Han+Latin vs Latin", "Wei Wang 王伟", "Wei Wang"),
    ("Han+Latin vs Han", "Wei Wang 王伟", "王伟"),
    ("Han+Latin vs Han+Kana", "Wei Wang 王伟", "王伟 ウェイ"),
    ("Kana+Latin vs Latin", "Alice Smith アリス", "Alice Smith"),
    ("Greek+Latin (homoglyph) vs Latin", "Αlice Smith", "Alice Smith"),
    ("Cyrillic+Latin (homoglyph) vs Latin", "Аlice Smith", "Alice Smith")
  )

  mixedCases.foreach { (label, a, b) =>
    test(s"mixed-script names are guarded, whatever the score: $label (both orders)") {
      for ((x, y) <- Seq((a, b), (b, a))) {
        assertHeld(res(defPipe, l(x), r(y)), s"$x vs $y")
      }
    }
  }

  test("a mixed-script pair that scores at or above accept was a score-only ACCEPT before") {
    val pr = res(defPipe, l("Wei Wang 王伟"), r("Wei Wang"))
    val th = base.policy.thresholds
    assert(pr.decision.score.exists(_ >= th.accept), pr.decision.score.toString)
    assertHeld(pr)
    assertEquals(pr.shadowOutcome, Some(MatchOutcome.ACCEPTED))
  }

  test("control: two identical mixed Han+Latin names are not different-script (scored)") {
    val d = res(defPipe, l("Wei Wang 王伟"), r("Wei Wang 王伟")).decision
    assert(!d.rulesFired.contains("RI-GUARD-CROSS-SCRIPT"), d.rulesFired.toString)
    assertEquals(d.outcome, MatchOutcome.ACCEPTED)
    assertEquals(d.path, ResolutionPath.PROBABILISTIC)
  }

  // ---- unknown-script names ------------------------------------------------------------------

  private val unknownCases: Seq[(String, String)] = Seq(
    "digits" -> "12345",
    "symbols" -> "★☆",
    "digits and punctuation" -> "1234-5678 .",
    "emoji" -> "😀😀"
  )

  unknownCases.foreach { (label, name) =>
    test(s"a name with no classifiable script is guarded: $label (vs Latin and vs itself)") {
      for ((x, y) <- Seq((name, "Alice Smith"), ("Alice Smith", name), (name, name))) {
        assertHeld(res(defPipe, l(x), r(y)), s"$x vs $y")
      }
    }
  }

  // ---- exact identifiers still decide ----------------------------------------------------------

  test("a valid ORCID agreement still ACCEPTS across scripts (EXACT_IDENTIFIER)") {
    for (
      (a, b) <- Seq(
        ("山田 太郎", latin),
        ("Wei Wang 王伟", "Wei Wang"),
        ("12345", "Alice Smith"),
        ("محمد علي", "Виктор Кравец")
      )
    ) {
      val d = res(defPipe, l(a, Some(O1)), r(b, Some(O1))).decision
      assertEquals((d.outcome, d.path), (MatchOutcome.ACCEPTED, ResolutionPath.EXACT_IDENTIFIER))
    }
  }

  test("an OpenAlex author id agreement (already implemented exact rule) ACCEPTS across scripts") {
    val a = mention(
      source = SourceType.OPENALEX,
      recordId = "W7",
      name = "山田 太郎",
      authorId = Some("A5023888391"),
      workKey = "doi:10.1000/a",
      doi = Some("10.1000/a")
    )
    val b = mention(
      source = SourceType.OPENALEX,
      recordId = "W8",
      name = latin,
      authorId = Some("A5023888391"),
      workKey = "doi:10.1000/b",
      doi = Some("10.1000/b")
    )
    val d = res(defPipe, a, b).decision
    assertEquals((d.outcome, d.path), (MatchOutcome.ACCEPTED, ResolutionPath.EXACT_IDENTIFIER))
  }

  test("an ORCID that fails its checksum is not an identifier: the guarded pair stays UNRESOLVED") {
    val bad = "0000-0002-1825-0098"
    assertHeld(res(defPipe, l("山田 太郎", Some(bad)), r(latin, Some(bad))))
  }

  test("two different valid ORCIDs are a CONFLICT across scripts, never UNRESOLVED") {
    val pr = res(defPipe, l("山田 太郎", Some(O1)), r(latin, Some(O2)))
    assertEquals(
      (pr.decision.outcome, pr.decision.path),
      (MatchOutcome.CONFLICT, ResolutionPath.EXACT_IDENTIFIER)
    )
    assertEquals(pr.disagreement, false)
  }

  test("a conflict beats an agreement of another kind across scripts") {
    val a = mention(
      source = SourceType.OPENALEX,
      recordId = "W7",
      name = "山田 太郎",
      orcid = Some(O1),
      authorId = Some("A1"),
      workKey = "doi:10.1000/a",
      doi = Some("10.1000/a")
    )
    val b = mention(
      source = SourceType.OPENALEX,
      recordId = "W8",
      name = latin,
      orcid = Some(O2),
      authorId = Some("A1"),
      workKey = "doi:10.1000/b",
      doi = Some("10.1000/b")
    )
    assertEquals(res(defPipe, a, b).decision.outcome, MatchOutcome.CONFLICT)
  }

  // ---- RI-D3: a shared DOI and an equal position are not researcher identity --------------------

  private def sameWorkSamePosition(x: String, y: String) = (
    mention(source = SourceType.DBLP, recordId = "journals/x/A1", position = 1, name = x),
    mention(source = SourceType.OPENALEX, recordId = "W1", position = 1, name = y)
  )

  test("control: RI-D3 still accepts a same-script pair (same DOI, same position, same surname)") {
    val (a, b) = sameWorkSamePosition("Wei Wang", "Wei Wang")
    val d = res(defPipe, a, b).decision
    assertEquals(
      (d.outcome, d.path),
      (MatchOutcome.ACCEPTED, ResolutionPath.DETERMINISTIC_BIBLIOGRAPHIC)
    )
    assert(d.rulesFired.contains("RI-D3"), d.rulesFired.toString)
  }

  test("RI-D3 does not accept a guarded pair: same DOI and position, no ORCID, stays UNRESOLVED") {
    for (
      (x, y) <- Seq(
        ("Wei Wang 王伟", "Wei Wang"),
        ("Wei Wang", "Wei Wang 王伟"),
        ("Alice Smith アリス", "Alice Smith")
      )
    ) {
      val (a, b) = sameWorkSamePosition(x, y)
      val pr = res(defPipe, a, b)
      assertHeld(pr, s"$x vs $y")
      assert(pr.crossScriptGuarded, "a withheld RI-D3 ACCEPT is a guarded decision")
      assert(!pr.decision.rulesFired.contains("RI-D3"), pr.decision.rulesFired.toString)
    }
  }

  test("RI-D3 pair with a valid ORCID agreement across scripts is accepted by the ORCID") {
    val a = mention(
      source = SourceType.DBLP,
      recordId = "journals/x/A1",
      name = "Wei Wang 王伟",
      orcid = Some(O1)
    )
    val b =
      mention(source = SourceType.OPENALEX, recordId = "W1", name = "Wei Wang", orcid = Some(O1))
    val d = res(defPipe, a, b).decision
    assertEquals((d.outcome, d.path), (MatchOutcome.ACCEPTED, ResolutionPath.EXACT_IDENTIFIER))
  }

  // ---- hard structural rules are not name evidence ----------------------------------------------

  test("RI-D1 (one source record, two positions) still REJECTS across scripts: not a name rule") {
    val a =
      mention(source = SourceType.DBLP, recordId = "journals/x/A1", position = 1, name = "山田 太郎")
    val b =
      mention(source = SourceType.DBLP, recordId = "journals/x/A1", position = 2, name = latin)
    val d = res(defPipe, a, b).decision
    assertEquals((d.outcome, d.rulesFired.contains("RI-D1")), (MatchOutcome.REJECTED, true))
  }

  // ---- same-script behaviour unchanged ----------------------------------------------------------

  test("same-script behaviour is unchanged: Latin low score REJECTS, Han vs Han is scored") {
    val d1 = res(defPipe, l("Alice Smith"), r("Zed Jones")).decision
    assertEquals(d1.outcome, MatchOutcome.REJECTED)
    assert(!d1.rulesFired.contains("RI-GUARD-CROSS-SCRIPT"))
    for ((x, y) <- Seq(("山田 太郎", "鈴木 次郎"), ("鈴木 次郎", "山田 太郎"))) {
      val d = res(defPipe, l(x), r(y)).decision
      assert(!d.rulesFired.contains("RI-GUARD-CROSS-SCRIPT"), d.rulesFired.toString)
      assertEquals(d.path, ResolutionPath.PROBABILISTIC)
    }
    val d3 = res(defPipe, l("山田 太郎"), r("山田 太郎")).decision
    assert(!d3.rulesFired.contains("RI-GUARD-CROSS-SCRIPT"), d3.rulesFired.toString)
    assertEquals(d3.outcome, MatchOutcome.ACCEPTED)
  }

  test("a Katakana name with the prolonged sound mark is one script (Common is not a script)") {
    val d = res(defPipe, l("ヴィクター ヤマダー"), r("ヴィクター ヤマダ")).decision
    assert(!d.rulesFired.contains("RI-GUARD-CROSS-SCRIPT"), d.rulesFired.toString)
  }

  // ---- determinism and symmetry -----------------------------------------------------------------

  test("determinism and symmetry: a guarded decision does not depend on call order or repetition") {
    val cases = scriptCases.map(_._2).map(n => (n, latin)) ++ mixedCases.map(c => (c._2, c._3)) ++
      unknownCases.map(c => (c._2, "Alice Smith"))
    for ((x, y) <- cases) {
      val a = res(lowPipe, l(x), r(y))
      val b = res(lowPipe, l(x), r(y))
      val c = res(lowPipe, r(y), l(x))
      assertEquals(a.decision, b.decision)
      assertEquals(a.decision.outcome, c.decision.outcome)
      assertEquals(a.decision.rulesFired, c.decision.rulesFired)
      assertEquals(a.decision.decisionId, c.decision.decisionId)
    }
  }

  // ---- the LLM stage never changes a guarded pair -----------------------------------------------

  private def adjudicator(calls: AtomicInteger, accept: Boolean): BoundedAdjudicator = {
    val cfg =
      AdjudicationConfig(true, 10000, 120, 6000, 2000, "test-double/x", PromptV1.Version, "-")
    // accept level 0.0 accepts every pair that has evidence; reject level 2.0 rejects every one
    val double =
      if (accept) new ThresholdDouble(0.0, -1.0) else new ThresholdDouble(2.0, 1.0)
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
              pairs.zipWithIndex.map { case ((pid, a, b), i) =>
                InputPair(i + 1, pid, ResolutionTask.RESEARCHER_IDENTITY, a, b)
              },
              Vector.empty
            )
          )
        )
      )
      .fold(e => fail(e), identity)

  for (accept <- Seq(true, false))
    test(s"an LLM ${if (accept) "ACCEPT" else "REJECT"} double cannot decide any guarded pair") {
      val calls = new AtomicInteger(0)
      val guardedPairs: Vector[(String, MentionView, MentionView)] =
        (scriptCases.map(_._2).map(n => (n, latin)) ++ mixedCases.map(c => (c._2, c._3)) ++
          unknownCases.map(c => (c._2, "Alice Smith"))).zipWithIndex.toVector.map {
          case ((x, y), i) =>
            (s"pair-g$i", l(x, n = i + 1), r(y, n = i + 1))
        }
      val out = runPairs(guardedPairs, adjudicator(calls, accept))
      assertEquals(calls.get(), 0, "the model must get 0 calls for a guarded pair")
      assert(
        out.decisions.forall(_.outcome == MatchOutcome.UNRESOLVED),
        out.decisions.map(_.outcome).toString
      )
      assert(!out.decisions.exists(_.path == ResolutionPath.LLM_ADJUDICATED))
      assert(
        out.decisions.forall(d =>
          d.rulesFired.contains("RI-GUARD-CROSS-SCRIPT") || d.path == ResolutionPath.PROBABILISTIC
        )
      )
      val c = ujson.read(out.manifestJson)("counters")("RESEARCHER_IDENTITY")
      assertEquals(
        c("crossScriptGuarded").num.toLong + c("crossScriptInBand").num.toLong,
        guardedPairs.size.toLong
      )
    }

  test(
    "control: the same double does decide a same-script in-band pair, so the guard is what stops it"
  ) {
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
    val b = r("T. Yamada")
    val out = runPairs(Vector(("pair-same", a, b)), adjudicator(calls, accept = false))
    assert(calls.get() >= 1)
    assertEquals(out.decisions.head.path, ResolutionPath.LLM_ADJUDICATED)
    assertEquals(out.decisions.head.outcome, MatchOutcome.REJECTED)
  }

  test("an ORCID-agreeing guarded pair is accepted by the identifier and the model is not asked") {
    val calls = new AtomicInteger(0)
    val out = runPairs(
      Vector(("pair-orcid", l("山田 太郎", Some(O1)), r(latin, Some(O1)))),
      adjudicator(calls, accept = false)
    )
    assertEquals(calls.get(), 0)
    assertEquals(out.decisions.head.outcome, MatchOutcome.ACCEPTED)
    assertEquals(out.decisions.head.path, ResolutionPath.EXACT_IDENTIFIER)
  }

  // ---- work records -----------------------------------------------------------------------------

  test("WORK task: the name guard does not apply (work titles and author lists are not guarded)") {
    val wp = PolicyLoader.load(ResolutionTask.WORK).toOption.get
    val pipe = Pipelines.work(wp, ctx)
    val a = work(
      source = SourceType.DBLP,
      recordId = "journals/x/W1",
      title = "深層学習の研究",
      authors = Vector("山田 太郎")
    )
    val b = work(
      source = SourceType.OPENALEX,
      recordId = "W2",
      title = "A study of widgets",
      authors = Vector("Alice Example")
    )
    val d = pipe.resolve(a, b).fold(v => fail(v.toString), identity).decision
    assert(!d.rulesFired.contains("RI-GUARD-CROSS-SCRIPT"), d.rulesFired.toString)
  }

  // ---- the guard table (input class -> guard class) -------------------------------------------

  test("scriptGuard classifies by the sets of classifiable letter scripts") {
    import ScriptGuard.*
    def g(a: String, b: String): Option[ScriptGuard] =
      ResearcherRules.scriptGuard(l(a), r(b))
    val table: Seq[(String, String, Option[ScriptGuard])] = Seq(
      ("Alice Smith", "Zed Jones", None),
      ("山田 太郎", "鈴木 次郎", None),
      ("Wei Wang 王伟", "Li Si 李四", None),
      ("Alice Smith", "山田 太郎", Some(DIFFERENT_SCRIPT_SETS)),
      ("Alice Smith", "Виктор Кравец", Some(DIFFERENT_SCRIPT_SETS)),
      ("山田 太郎", "やまだ たろう", Some(DIFFERENT_SCRIPT_SETS)),
      ("山田 太郎", "김 민수", Some(DIFFERENT_SCRIPT_SETS)),
      ("山田 Taro", "鈴木 次郎", Some(DIFFERENT_SCRIPT_SETS)),
      ("Wei Wang 王伟", "Wei Wang", Some(DIFFERENT_SCRIPT_SETS)),
      ("Αlice Smith", "Alice Smith", Some(DIFFERENT_SCRIPT_SETS)),
      ("Аlice Smith", "Аlice Smith", Some(MIXED_ALPHABETIC_SCRIPT)),
      ("12345", "Alice Smith", Some(UNKNOWN_SCRIPT)),
      ("Alice Smith", "★☆", Some(UNKNOWN_SCRIPT)),
      ("12345", "12345", Some(UNKNOWN_SCRIPT)),
      ("ー", "山田 太郎", Some(UNKNOWN_SCRIPT))
    )
    for ((a, b, want) <- table) {
      assertEquals(g(a, b), want, s"$a vs $b")
      assertEquals(g(b, a), want, s"$b vs $a (symmetric)")
    }
  }

  test("effectiveScripts drops Common, Inherited and Unknown; letterScripts keeps them") {
    import java.lang.Character.UnicodeScript.*
    assertEquals(ResearcherRules.effectiveScripts("ヤマダー"), Set(KATAKANA))
    assert(ResearcherRules.letterScripts("ヤマダー").contains(COMMON))
    assertEquals(ResearcherRules.effectiveScripts("Wei Wang 王伟"), Set(LATIN, HAN))
    assertEquals(
      ResearcherRules.effectiveScripts("12345 ★"),
      Set.empty[java.lang.Character.UnicodeScript]
    )
  }

  test("counters: a withheld ACCEPT is counted apart from the withheld REJECT") {
    val out = runPairs(
      Vector(
        ("pair-hi", l("Wei Wang 王伟", n = 1), r("Wei Wang", n = 1)),
        ("pair-lo", l("山田 太郎", n = 2), r("Zed Jones", n = 2))
      ),
      adjudicator(new AtomicInteger(0), accept = true)
    )
    val c = ujson.read(out.manifestJson)("counters")("RESEARCHER_IDENTITY")
    assertEquals(c("crossScriptGuardWithheldAccept").num.toLong, 1L)
    assert(c("crossScriptGuarded").num.toLong >= 1L)
    assert(c("unresolved").num.toLong == 2L, c.toString)
  }

  test("the persisted knownLimits state the scope, the qualifying identifiers and no accuracy") {
    val out = runPairs(
      Vector(("pair-x", l("山田 太郎"), r(latin))),
      adjudicator(new AtomicInteger(0), accept = true)
    )
    val limits = ujson.read(out.manifestJson)("knownLimits").arr.map(_.str)
    val g = limits.find(_.startsWith("cross-script guard")).get
    for (
      needle <- Seq(
        "ALL scripts",
        "mixed-script",
        "no classifiable script",
        "checksum-valid ORCID",
        "OpenAlex author id",
        "Semantic Scholar author id",
        "RI-D3",
        "model verdict",
        "does not apply to the WORK task",
        "no accuracy"
      )
    ) assert(g.contains(needle), s"missing '$needle' in: $g")
    assert(!limits.exists(_.contains("H3")), limits.toString)
    assert(!limits.exists(_.toLowerCase.contains("pending")), limits.toString)
    assert(limits.exists(_.contains("no precision, recall, F1 or other accuracy")), limits.toString)
    // round 15 human decision 1 changed decision outcomes (er-resolve/9); P11-REPAIR-07 changed the
    // link bytes (uncertainty CLUSTER_CONTAINS_REJECTED_PAIR, P11-R1-12): the code version is er-resolve/10
    assertEquals(Resolver.CodeVersion, "er-resolve/10")
  }
}
