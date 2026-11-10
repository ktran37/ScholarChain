package org.scholarchain.adversarial.erpipeline

import java.util.concurrent.atomic.AtomicInteger

import org.scholarchain.entityresolution.adjudicate.*
import org.scholarchain.entityresolution.review.Task
import org.scholarchain.entityresolution.run.*
import org.scholarchain.hadoop.adversarial.AdvSuite

/** P5-WO-06g (1): cross-script pairs INSIDE the unresolved band (`er-resolve/6`) never reach the
  * LLM stage; same-script in-band pairs still do. Public API only (`Resolver.run`), TEST-ONLY
  * synthetic in-memory data, no labels. The pairs share one work (same DOI, title, venue,
  * affiliation, coauthors) so only the name differs; the fixture test below checks that each pair
  * really is PROBABILISTIC UNRESOLVED with a score strictly inside the band.
  */
class ErpRound11CrossScriptBandSpec extends AdvSuite {
  import ErpKit.*

  private def reasons(d: ujson.Value): Set[String] = d("reasonCodes").arr.map(_.str).toSet

  private def side(
      source: String,
      rec: String,
      pos: Int,
      name: String,
      idx: Int
  ): ujson.Obj = {
    val m = mentionSide(
      source,
      rec,
      pos,
      name,
      s"doi:10.1000/band$idx",
      Some(s"10.1000/band$idx"),
      coauthors = Seq("1. P One", "2. P Two", "3. P Three"),
      title = "Quantum chromodynamics on a lattice",
      year = 1990
    )
    m("affiliations") = ujson.Arr("Dept of Physics, Univ A")
    m("work")("venue") = "Phys Rev D"
    m
  }

  private def pairOf(nameA: String, nameB: String, idx: Int): (ujson.Obj, ujson.Obj) =
    (side("DBLP", s"conf/b/A$idx", 1, nameA, idx), side("OPENALEX", s"W66000$idx", 1, nameB, idx))

  private val scripts: Seq[(String, String, String)] = Seq(
    ("Han", "山田 太郎", "Taro Yamada"),
    ("Kana", "やまだ たろう", "Taro Yamada"),
    ("Hangul", "김 민수", "Minsu Kim"),
    ("Arabic", "محمد علي", "Muhammad Ali"),
    ("Hebrew", "דוד כהן", "David Cohen"),
    ("Cyrillic", "Иван Петров", "Ivan Petrov"),
    ("Greek", "Νικόλαος Παπαδόπουλος", "Nikolaos Papadopoulos"),
    ("Thai", "สมชาย ใจด\u0E35", "Somchai Jaidee"),
    ("Devanagari", "राम क\u0941मार", "Ram Kumar")
  )

  private def cfg =
    AdjudicationConfig(true, 10000, 120, 6000, 2000, "adv-double/1", PromptV1.Version, "-")

  private final class Counting(inner: Adjudicator, val n: AtomicInteger = new AtomicInteger(0))
      extends Adjudicator {
    def complete(prompt: String): Either[String, String] = {
      n.incrementAndGet(); inner.complete(prompt)
    }
    override def describe: String = "ADV_COUNTING:" + inner.describe
  }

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

  private val doubles: Seq[(String, () => Adjudicator)] = Seq(
    "double:threshold" -> (() => Doubles.byName("double:threshold").toOption.flatten.get),
    "always-reject" -> (() => new AlwaysReject)
  )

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

  private def rc(o: ResolveOutput) = ujson.read(o.manifestJson)("counters")("RESEARCHER_IDENTITY")

  private def l(a: ujson.Obj, b: ujson.Obj) = line(Task.RESEARCHER_IDENTITY, a, b)

  // ---- fixture sanity -----------------------------------------------------------------------------

  for (((label, nonLatin, latin), i) <- scripts.zipWithIndex) {
    test(
      s"fixture: $label vs Latin is PROBABILISTIC UNRESOLVED, score inside (0.30, 0.80), not guarded"
    ) {
      val (a, b) = pairOf(nonLatin, latin, 100 + i)
      val out = resolve(l(a, b))
      val d = decisionFor(out, pairIdOf(Task.RESEARCHER_IDENTITY, a, b))
      assertEquals(d("outcome").str, "UNRESOLVED", reasons(d).toString)
      assertEquals(d("path").str, "PROBABILISTIC")
      val s = d("score").num
      assert(s > 0.30 && s < 0.80, s.toString)
      assert(!d.toString.contains("RI-GUARD-CROSS-SCRIPT"), d.toString)
      assertEquals(rc(out)("crossScriptInBand").num.toLong, 1L)
      assertEquals(rc(out)("crossScriptGuarded").num.toLong, 0L)
    }
  }

  // ---- (1) the LLM stage is never reached -----------------------------------------------------------

  for ((dn, mk) <- doubles; (((label, nonLatin, latin)), i) <- scripts.zipWithIndex) {
    test(s"in-band $label vs Latin with $dn: 0 provider calls, UNRESOLVED PROBABILISTIC, SKIPPED") {
      val (a, b) = pairOf(nonLatin, latin, 200 + i)
      val (out, calls) = runWith(l(a, b), mk())
      val d = decisionFor(out, pairIdOf(Task.RESEARCHER_IDENTITY, a, b))
      assertEquals(calls.get(), 0, "provider must get 0 calls for a cross-script pair")
      assertEquals(d("outcome").str, "UNRESOLVED")
      assertEquals(d("path").str, "PROBABILISTIC")
      assert(!d.toString.contains("LLM_ADJUDICATED"), d.toString)
      val recs = adjRecords(out)
      assertEquals(recs.size, 1, recs.map(ujson.write(_)).mkString("\n"))
      assertEquals(recs.head("result").str, "SKIPPED")
      assertEquals(recs.head("code").str, "CROSS_SCRIPT_GUARD_NO_LLM")
      val c = rc(out)
      assertEquals(c("crossScriptInBand").num.toLong, 1L)
      assertEquals(c("crossScriptInBandSkippedLlm").num.toLong, 1L)
      assertEquals(c("crossScriptGuarded").num.toLong, 0L)
      assertEquals(c("crossScriptGuardSkippedLlm").num.toLong, 0L)
      assert(conserved(out.counters(R)), out.counters(R).toString)
      assertEquals(out.counters(R).rejected, 0L)
      assertEquals(out.counters(R).unresolved, 1L)
    }
  }

  // ---- mixed queue: in-band cross-script, guarded, and same-script controls -------------------------------

  private val latinGuard = "Victor N. Kravets"

  /** Low-score guarded pair (different work, name, year, venue, affiliations). */
  private def guardedPair(idx: Int): (ujson.Obj, ujson.Obj) = {
    val a = mentionSide(
      "DBLP",
      s"conf/g/A$idx",
      1,
      "山田 太郎",
      s"doi:10.5555/ga$idx",
      Some(s"10.5555/ga$idx"),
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
      latinGuard,
      s"doi:10.5555/gb$idx",
      Some(s"10.5555/gb$idx"),
      title = "Graph neural networks for logistics",
      year = 2022,
      coauthors = Seq("1. Q One", "2. Q Two", "3. Q Three")
    )
    b("affiliations") = ujson.Arr("Institute of Logistics, B")
    b("work")("venue") = "ICML"
    (a, b)
  }

  /** Same-script in-band control pair: same work, Latin vs Latin. */
  private def control(idx: Int): (ujson.Obj, ujson.Obj) =
    pairOf("Taro Yamada", "T. Yamada", 400 + idx)

  private def mixed: (String, Seq[String], Seq[String], Seq[String]) = {
    val inband = scripts.take(5).zipWithIndex.map { case ((_, n, lt), i) => pairOf(n, lt, 300 + i) }
    val guarded = (0 until 2).map(guardedPair)
    val ctl = (0 until 3).map(control)
    val text = (inband ++ guarded ++ ctl).map(l(_, _)).mkString("\n") + "\n"
    def ids(ps: Seq[(ujson.Obj, ujson.Obj)]) =
      ps.map((a, b) => pairIdOf(Task.RESEARCHER_IDENTITY, a, b))
    (text, ids(inband), ids(guarded), ids(ctl))
  }

  test("fixture: the same-script control pairs are PROBABILISTIC UNRESOLVED (in band)") {
    val (text, _, _, ctl) = mixed
    val out = resolve(text)
    ctl.foreach { id =>
      val d = decisionFor(out, id)
      assertEquals(d("outcome").str, "UNRESOLVED", reasons(d).toString)
      assertEquals(d("path").str, "PROBABILISTIC")
    }
  }

  for ((dn, mk) <- doubles) {
    test(s"mixed queue with $dn: only same-script controls reach the provider; counters conserve") {
      val (text, inband, guarded, ctl) = mixed
      val (out, calls) = runWith(text, mk())
      assertEquals(
        calls.get(),
        ctl.size,
        "exactly the same-script in-band pairs reach the provider"
      )
      inband.foreach { id =>
        val d = decisionFor(out, id)
        assertEquals(d("outcome").str, "UNRESOLVED", id)
        assertEquals(d("path").str, "PROBABILISTIC", id)
      }
      guarded.foreach(id => assertEquals(decisionFor(out, id)("outcome").str, "UNRESOLVED", id))
      val recs = adjRecords(out)
      assertEquals(
        recs.count(_.obj.get("code").exists(_.str == "CROSS_SCRIPT_GUARD_NO_LLM")),
        inband.size + guarded.size
      )
      val c = rc(out)
      assertEquals(c("crossScriptInBand").num.toLong, inband.size.toLong)
      assertEquals(c("crossScriptInBandSkippedLlm").num.toLong, inband.size.toLong)
      assertEquals(c("crossScriptGuarded").num.toLong, guarded.size.toLong)
      assertEquals(c("crossScriptGuardSkippedLlm").num.toLong, guarded.size.toLong)
      assertEquals(out.counters(R).input, (inband.size + guarded.size + ctl.size).toLong)
      assert(conserved(out.counters(R)), out.counters(R).toString)
      assertEquals(out.invalid, Vector.empty[InvalidInput])
    }
  }

  test(
    "the control pairs are decided by the adjudicator only (an always-reject double rejects them)"
  ) {
    val (text, _, _, ctl) = mixed
    val (out, _) = runWith(text, new AlwaysReject)
    ctl.foreach { id =>
      val d = decisionFor(out, id)
      assertEquals(d("path").str, "LLM_ADJUDICATED", d.toString)
    }
  }

  test("mixed queue is deterministic across two runs (files, manifest, run id)") {
    val (text, _, _, _) = mixed
    val (x, _) = runWith(text, Doubles.byName("double:threshold").toOption.flatten.get)
    val (y, _) = runWith(text, Doubles.byName("double:threshold").toOption.flatten.get)
    assertEquals(x.runId, y.runId)
    assertEquals(x.files, y.files)
    assertEquals(x.manifestJson, y.manifestJson)
  }

  test("without an adjudicator the in-band count is recorded and nothing is skipped") {
    val (text, inband, _, _) = mixed
    val out = resolve(text)
    val c = rc(out)
    assertEquals(c("crossScriptInBand").num.toLong, inband.size.toLong)
    assertEquals(c("crossScriptInBandSkippedLlm").num.toLong, 0L)
    assertEquals(adjRecords(out), Vector.empty[ujson.Value])
  }

  test("an ORCID-decided cross-script pair is not counted as in-band") {
    val o = "0000-0002-1825-0097"
    val (a, b) = pairOf("山田 太郎", "Taro Yamada", 500)
    a("rawOrcid") = o
    b("rawOrcid") = o
    val (out, calls) = runWith(l(a, b), new AlwaysReject)
    assertEquals(
      decisionFor(out, pairIdOf(Task.RESEARCHER_IDENTITY, a, b))("outcome").str,
      "ACCEPTED"
    )
    assertEquals(calls.get(), 0)
    assertEquals(rc(out)("crossScriptInBand").num.toLong, 0L)
  }
}
