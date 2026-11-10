package org.scholarchain.adversarial.erpipeline

import java.util.concurrent.atomic.AtomicInteger

import org.scholarchain.entityresolution.adjudicate.*
import org.scholarchain.entityresolution.review.Task
import org.scholarchain.entityresolution.run.*
import org.scholarchain.hadoop.adversarial.AdvSuite

/** P5-WO-06f: outside-in probes of the cross-script guard (`er-resolve/5`): guarded decisions skip
  * the LLM stage, the audit shadow applies the guard, Han-vs-Han is scored, and script detection
  * resists evasion. Public API only (`Resolver.run`, `ResolveCli.exec`), TEST-ONLY synthetic temp
  * data, no labels. The fixtures are built independently of the module's tests.
  */
class ErpCrossScriptGuardSpec extends AdvSuite {
  import ErpKit.*

  private def reasons(d: ujson.Value): Set[String] = d("reasonCodes").arr.map(_.str).toSet

  private def silently[T](body: => T): T =
    Console.withErr(new java.io.ByteArrayOutputStream)(
      Console.withOut(new java.io.ByteArrayOutputStream)(body)
    )

  // ---- fixtures ---------------------------------------------------------------------------------------

  /** Low-score pair: different title, year, DOI, venue, affiliations and coauthors. */
  private def low(
      nameA: String,
      nameB: String,
      idx: Int,
      orcidA: Option[String] = None,
      orcidB: Option[String] = None
  ): (ujson.Obj, ujson.Obj) = {
    val a = mentionSide(
      "DBLP",
      s"conf/g/A$idx",
      1,
      nameA,
      s"doi:10.5555/ga$idx",
      Some(s"10.5555/ga$idx"),
      orcid = orcidA,
      title = "Quantum chromodynamics on a lattice",
      year = 1990,
      coauthors = Seq("1. P One", "2. P Two", "3. P Three")
    )
    a("affiliations") = ujson.Arr("Dept of Physics, Univ A")
    a("work")("venue") = "Phys Rev D"
    val b = mentionSide(
      "OPENALEX",
      s"W77000$idx",
      1,
      nameB,
      s"doi:10.5555/gb$idx",
      Some(s"10.5555/gb$idx"),
      orcid = orcidB,
      title = "Graph neural networks for logistics",
      year = 2022,
      coauthors = Seq("1. Q One", "2. Q Two", "3. Q Three")
    )
    b("affiliations") = ujson.Arr("Institute of Logistics, B")
    b("work")("venue") = "ICML"
    (a, b)
  }

  /** Mid-score, non-guarded pair (same script, different DOIs): UNRESOLVED and offered to an
    * adjudicator.
    */
  private def mid(idx: Int): (ujson.Obj, ujson.Obj) =
    (
      mentionSide(
        "DBLP",
        s"conf/m/$idx",
        1,
        "Wei Chen",
        s"doi:10.9999/ma$idx",
        Some(s"10.9999/ma$idx")
      ),
      mentionSide(
        "OPENALEX",
        s"W88000$idx",
        3,
        "W. Chen",
        s"doi:10.9999/mb$idx",
        Some(s"10.9999/mb$idx")
      )
    )

  private val latin = "Victor N. Kravets"
  private val guardedNames: Seq[(String, String, String)] = Seq(
    ("Han", "山田 太郎", latin),
    ("Kana", "やまだ たろう", latin),
    ("Hangul", "김 민수", latin),
    ("Arabic", "محمد علي", latin),
    ("Hebrew", "דוד כהן", latin),
    ("Thai", "สมชาย ใจด\u0E35", latin),
    ("Devanagari", "राम क\u0941मार", latin),
    ("Cyrillic", "В. В. Кравец", latin),
    ("Greek", "Νικόλαος Παπαδόπουλος", latin)
  )

  private def cfg =
    AdjudicationConfig(true, 10000, 120, 6000, 2000, "adv-double/1", PromptV1.Version, "-")

  /** Wraps any double and counts every call that reaches the provider. */
  private final class Counting(inner: Adjudicator, val n: AtomicInteger = new AtomicInteger(0))
      extends Adjudicator {
    def complete(prompt: String): Either[String, String] = {
      n.incrementAndGet(); inner.complete(prompt)
    }
    override def describe: String = "ADV_COUNTING:" + inner.describe
  }

  /** Always answers `reject` (with the first allowed evidence name), whatever the score. */
  private final class AlwaysReject extends Adjudicator {
    def complete(prompt: String): Either[String, String] = {
      val open = s"<${PromptV1.Delimiter}>\n"
      val close = s"\n</${PromptV1.Delimiter}>"
      val i = prompt.indexOf(open)
      val j = prompt.lastIndexOf(close)
      if (i < 0 || j <= i) Left("no candidate block")
      else {
        val o = ujson.read(prompt.substring(i + open.length, j))
        Right(
          ujson.write(
            ujson.Obj(
              "schema" -> PromptV1.ResponseSchema,
              "verdict" -> "reject",
              "leftId" -> o("leftId").str,
              "rightId" -> o("rightId").str,
              "evidence" -> ujson.Arr.from(o("allowedEvidence").arr.take(1)),
              "rationale" -> "adv double: always reject"
            )
          )
        )
      }
    }
    override def describe: String = "ADV_DOUBLE:always-reject"
  }

  private def runWith(text: String, inner: Adjudicator): (ResolveOutput, AtomicInteger) = {
    val c = new Counting(inner)
    val adj = new BoundedAdjudicator(cfg, c, new InMemoryAdjudicationCache)
    try {
      val out = Resolver
        .run(
          ResolveInput(
            text,
            "synthetic/queue.jsonl",
            "sha256:" + "0" * 64,
            "2026-11-06T00:00:00Z",
            Some(adj),
            llmPolicyOverride = true
          )
        )
        .fold(e => sys.error("resolve failed: " + e), identity)
      (out, c.n)
    } finally adj.close()
  }

  private def adjRecords(o: ResolveOutput): Vector[ujson.Value] =
    o.files("adjudication/adjudications.jsonl")
      .linesIterator
      .filter(_.nonEmpty)
      .map(ujson.read(_))
      .toVector

  private def rCounters(o: ResolveOutput) =
    ujson.read(o.manifestJson)("counters")("RESEARCHER_IDENTITY")

  // ---- (1) guarded pairs never reach an adjudicator ----------------------------------------------------

  private val doubles: Seq[(String, () => Adjudicator)] = Seq(
    "double:threshold" -> (() => Doubles.byName("double:threshold").toOption.flatten.get),
    "always-reject" -> (() => new AlwaysReject)
  )

  for ((dn, mk) <- doubles; (label, n1, n2) <- guardedNames) {
    test(
      s"guarded pair ($label vs Latin) with $dn stays UNRESOLVED, 0 provider calls, SKIPPED record"
    ) {
      val (a, b) = low(n1, n2, 1)
      val (out, calls) = runWith(line(Task.RESEARCHER_IDENTITY, a, b), mk())
      val d = decisionFor(out, pairIdOf(Task.RESEARCHER_IDENTITY, a, b))
      assertEquals(d("outcome").str, "UNRESOLVED", reasons(d).toString)
      assert(d.toString.contains("RI-GUARD-CROSS-SCRIPT"), d.toString)
      assert(!d.toString.contains("LLM_ADJUDICATED"), d.toString)
      assertEquals(calls.get(), 0, "provider must get 0 calls for a guarded pair")
      val recs = adjRecords(out)
      assertEquals(recs.size, 1)
      assertEquals(recs.head("result").str, "SKIPPED")
      assertEquals(recs.head("code").str, "CROSS_SCRIPT_GUARD_NO_LLM")
      val c = rCounters(out)
      assertEquals(c("crossScriptGuarded").num.toLong, 1L)
      assertEquals(c("crossScriptGuardSkippedLlm").num.toLong, 1L)
      assert(conserved(out.counters(R)), out.counters(R).toString)
      assertEquals(out.counters(R).rejected, 0L)
      assertEquals(out.counters(R).unresolved, 1L)
    }
  }

  test(
    "guarded pair through ResolveCli with double:threshold + override: UNRESOLVED, SKIPPED, counters"
  ) {
    val root = fakeRoot("g-cli")
    val (a, b) = low("山田 太郎", latin, 2)
    write(root, "q.jsonl", line(Task.RESEARCHER_IDENTITY, a, b) + "\n")
    val out = root.resolve("o")
    val code = silently(
      ResolveCli.exec(
        Array(
          "--repo-root",
          root.toString,
          "--queue",
          "q.jsonl",
          "--out-dir",
          out.toString,
          "--adjudicator",
          "double:threshold",
          "--llm-policy-override"
        )
      )
    )
    assertEquals(code, 0)
    import scala.jdk.CollectionConverters.*
    val files = java.nio.file.Files
      .walk(out)
      .iterator()
      .asScala
      .filter(java.nio.file.Files.isRegularFile(_))
      .toVector
      .map(p => out.relativize(p).toString -> java.nio.file.Files.readString(p))
      .toMap
    assert(
      files.forall((k, v) => !k.contains("outcome=REJECTED") || v.trim.isEmpty),
      "guarded pair rejected via ResolveCli"
    )
    assert(files.forall((k, v) => !k.contains("outcome=ACCEPTED") || v.trim.isEmpty))
    val adjText = files.collectFirst { case (k, v) if k.endsWith("adjudications.jsonl") => v }.get
    assert(adjText.contains("CROSS_SCRIPT_GUARD_NO_LLM"), adjText)
    val m = ujson.read(files.collectFirst { case (k, v) if k.endsWith("manifest.json") => v }.get)
    val c = m("counters")("RESEARCHER_IDENTITY")
    assertEquals(c("crossScriptGuarded").num.toLong, 1L)
    assertEquals(c("crossScriptGuardSkippedLlm").num.toLong, 1L)
  }

  // ---- (2) mixed queue ---------------------------------------------------------------------------------

  private def mixedGuardedQueue: (String, Seq[String]) = {
    val guarded =
      guardedNames.zipWithIndex.take(4).map { case ((_, n1, n2), i) => low(n1, n2, 10 + i) }
    val plain = (1 to 3).map(mid)
    val lines =
      guarded.map((a, b) => line(Task.RESEARCHER_IDENTITY, a, b)) ++
        plain.map((a, b) => line(Task.RESEARCHER_IDENTITY, a, b))
    (lines.mkString("\n") + "\n", guarded.map((a, b) => pairIdOf(Task.RESEARCHER_IDENTITY, a, b)))
  }

  test(
    "mixed queue: non-guarded UNRESOLVED pairs reach the adjudicator, guarded ones do not; counters conserve"
  ) {
    val (text, guardedIds) = mixedGuardedQueue
    val (out, calls) = runWith(text, Doubles.byName("double:threshold").toOption.flatten.get)
    guardedIds.foreach { id =>
      val d = decisionFor(out, id)
      assertEquals(d("outcome").str, "UNRESOLVED", id)
      assert(d.toString.contains("RI-GUARD-CROSS-SCRIPT"), d.toString)
    }
    assertEquals(calls.get(), 3, "exactly the 3 non-guarded UNRESOLVED pairs reach the provider")
    val recs = adjRecords(out)
    assertEquals(recs.count(r => r.obj.get("code").exists(_.str == "CROSS_SCRIPT_GUARD_NO_LLM")), 4)
    assertEquals(recs.size, 7, recs.map(ujson.write(_)).mkString("\n"))
    val c = rCounters(out)
    assertEquals(c("crossScriptGuarded").num.toLong, 4L)
    assertEquals(c("crossScriptGuardSkippedLlm").num.toLong, 4L)
    assertEquals(out.counters(R).input, 7L)
    assert(conserved(out.counters(R)), out.counters(R).toString)
    assertEquals(out.invalid, Vector.empty[InvalidInput])
  }

  test("mixed queue with an always-reject double: only non-guarded pairs can be LLM_ADJUDICATED") {
    val (text, guardedIds) = mixedGuardedQueue
    val (out, calls) = runWith(text, new AlwaysReject)
    assertEquals(calls.get(), 3)
    guardedIds.foreach(id => assertEquals(decisionFor(out, id)("outcome").str, "UNRESOLVED", id))
    assert(conserved(out.counters(R)), out.counters(R).toString)
    assertEquals(rCounters(out)("crossScriptGuardSkippedLlm").num.toLong, 4L)
  }

  test("mixed queue is deterministic across two runs (files, manifest, run id)") {
    val (text, _) = mixedGuardedQueue
    val (x, _) = runWith(text, Doubles.byName("double:threshold").toOption.flatten.get)
    val (y, _) = runWith(text, Doubles.byName("double:threshold").toOption.flatten.get)
    assertEquals(x.runId, y.runId)
    assertEquals(x.files, y.files)
    assertEquals(x.manifestJson, y.manifestJson)
  }

  test("without an adjudicator guarded pairs are counted but nothing is skipped") {
    val (text, _) = mixedGuardedQueue
    val out = resolve(text)
    val c = rCounters(out)
    assertEquals(c("crossScriptGuarded").num.toLong, 4L)
    assertEquals(c("crossScriptGuardSkippedLlm").num.toLong, 0L)
  }

  // ---- (3) ORCID-accepted CJK vs Latin: no audit disagreement ------------------------------------------

  test(
    "ORCID-accepted CJK vs Latin low-score pair is ACCEPTED and raises no EVIDENCE_DISAGREEMENT"
  ) {
    val o = "0000-0002-1825-0097"
    val (a, b) = low("山田 太郎", latin, 3, Some(o), Some(o))
    val out = resolve(line(Task.RESEARCHER_IDENTITY, a, b))
    val d = decisionFor(out, pairIdOf(Task.RESEARCHER_IDENTITY, a, b))
    assertEquals(d("outcome").str, "ACCEPTED", reasons(d).toString)
    val everything = out.files.values.mkString("\n")
    assert(
      !everything.contains("EVIDENCE_DISAGREEMENT"),
      "spurious EVIDENCE_DISAGREEMENT in outputs"
    )
  }

  test("control: ORCID-accepted same-script low-score pair still raises EVIDENCE_DISAGREEMENT") {
    val o = "0000-0002-1825-0097"
    val (a, b) = low("Alice Smith", "Zed Jones", 4, Some(o), Some(o))
    val out = resolve(line(Task.RESEARCHER_IDENTITY, a, b))
    val d = decisionFor(out, pairIdOf(Task.RESEARCHER_IDENTITY, a, b))
    assertEquals(d("outcome").str, "ACCEPTED", reasons(d).toString)
    assert(
      out.files.values.exists(_.contains("EVIDENCE_DISAGREEMENT")),
      "control lost the disagreement flag"
    )
  }

  // ---- (4) Han vs Han is scored; Han+Latin vs Han is held ----------------------------------------------

  for ((x, y) <- Seq(("山田 太郎", "鈴木 次郎"), ("鈴木 次郎", "山田 太郎"))) {
    test(s"Han vs Han low-score pair is scored: REJECTED, not guarded ($x / $y)") {
      val (a, b) = low(x, y, 5)
      val out = resolve(line(Task.RESEARCHER_IDENTITY, a, b))
      val d = decisionFor(out, pairIdOf(Task.RESEARCHER_IDENTITY, a, b))
      assertEquals(d("outcome").str, "REJECTED", reasons(d).toString)
      assert(!d.toString.contains("RI-GUARD-CROSS-SCRIPT"), d.toString)
      assert(!reasons(d).contains("CROSS_SCRIPT_NAME_NO_INDEPENDENT_EVIDENCE"))
      assertEquals(rCounters(out)("crossScriptGuarded").num.toLong, 0L)
    }
  }

  for ((x, y) <- Seq(("山田 Taro", "鈴木 次郎"), ("鈴木 次郎", "山田 Taro"))) {
    test(s"mixed Han+Latin vs Han is held UNRESOLVED ($x / $y)") {
      val (a, b) = low(x, y, 6)
      val out = resolve(line(Task.RESEARCHER_IDENTITY, a, b))
      val d = decisionFor(out, pairIdOf(Task.RESEARCHER_IDENTITY, a, b))
      assertEquals(d("outcome").str, "UNRESOLVED", reasons(d).toString)
      assert(d.toString.contains("RI-GUARD-CROSS-SCRIPT"), d.toString)
      assertEquals(rCounters(out)("crossScriptGuarded").num.toLong, 1L)
    }
  }

  // ---- (5) evasion probes for script detection ---------------------------------------------------------

  private def guardedOf(nameA: String, nameB: String, idx: Int): Boolean = {
    val (a, b) = low(nameA, nameB, idx)
    val out = resolve(line(Task.RESEARCHER_IDENTITY, a, b))
    val d = decisionFor(out, pairIdOf(Task.RESEARCHER_IDENTITY, a, b))
    d.toString.contains("RI-GUARD-CROSS-SCRIPT")
  }

  private val latinVariants = Seq(
    "fullwidth Latin" -> "\uFF21\uFF4C\uFF49\uFF43\uFF45 \uFF33\uFF4D\uFF49\uFF54\uFF48",
    "mathematical bold Latin" -> "\uD835\uDC00\uD835\uDC25\uD835\uDC22\uD835\uDC1C\uD835\uDC1E \uD835\uDC12\uD835\uDC26\uD835\uDC22\uD835\uDC2D\uD835\uDC21",
    "circled/compat Latin" -> "\u24B6lice Smith"
  )

  for ((label, fancy) <- latinVariants) {
    test(s"evasion: $label vs ordinary Latin is NOT cross-script (both orders)") {
      assert(!guardedOf(fancy, "Zed Jones", 20), s"$label falsely held (script first)")
      assert(!guardedOf("Zed Jones", fancy, 21), s"$label falsely held (script second)")
    }
    test(s"evasion: $label vs Han is still cross-script") {
      assert(guardedOf(fancy, "山田 太郎", 22), s"$label vs Han not held")
    }
  }

  private val zw =
    Seq(
      "zero width space" -> "\u200B",
      "zero width joiner" -> "\u200D",
      "word joiner" -> "\u2060",
      "BOM" -> "\uFEFF"
    )

  for ((label, z) <- zw) {
    test(s"evasion: $label inside a Latin name does not create a false cross-script hold") {
      assert(!guardedOf(s"Ali${z}ce Smith", "Zed Jones", 30), s"$label inside Latin falsely held")
      assert(!guardedOf("Zed Jones", s"Ali${z}ce Smith", 31))
    }
    test(s"evasion: $label inside a Han name does not hide a real cross-script hold") {
      assert(guardedOf(s"山${z}田 太郎", latin, 32), s"$label inside Han hid the hold")
      assert(guardedOf(latin, s"山${z}田 太郎", 33))
    }
    test(s"evasion: $label inside a Latin name does not hide a real cross-script hold") {
      assert(guardedOf(s"Vic${z}tor N. Kravets", "山田 太郎", 34), s"$label inside Latin hid the hold")
    }
    test(s"evasion: $label inside Han names does not create a hold for Han vs Han") {
      assert(!guardedOf(s"山${z}田 太郎", "鈴木 次郎", 35), s"$label inside Han falsely held Han vs Han")
    }
  }
}
