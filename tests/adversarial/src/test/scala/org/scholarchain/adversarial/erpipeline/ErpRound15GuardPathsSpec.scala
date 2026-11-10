package org.scholarchain.adversarial.erpipeline

import org.scholarchain.entityresolution.run.ResolveOutput
import org.scholarchain.hadoop.adversarial.AdvSuite

/** P5-WO-12 Part B (2): every path by which a guarded pair could still be ACCEPTED without an exact
  * researcher identifier (RI-D3, RI-D5, score, DBLP homonym suffix, single-token and name-exact
  * pairs), the cluster consequences (a guarded UNRESOLVED pair is never a cluster edge, a guarded
  * identifier-ACCEPT may join a cluster, cannot-link and conflict interaction), and the structural
  * rules RI-D1 and RI-D4 (OPEN QUESTION FOR THE HUMAN, pinned below).
  */
class ErpRound15GuardPathsSpec extends AdvSuite {
  import ErpKit.*
  import Erp15Kit.*

  private val mixedA =
    "\u0410lice Zimmerman" // Cyrillic A + Latin: MIXED_ALPHABETIC_SCRIPT with itself
  private val latin = "Victor N. Kravets"

  private def outcomeCount(o: ResolveOutput, k: String): Long =
    counters(o)(k).num.toLong

  /** memberId -> canonicalId from the researcher links file. */
  private def canon(o: ResolveOutput): Map[String, (String, String)] = {
    val f = o.files
      .collectFirst {
        case (k, v) if k.contains("canonical-links") && k.contains("RESEARCHER") => v
      }
      .getOrElse(fail("no researcher canonical-links file: " + o.files.keys))
    f.linesIterator
      .filter(_.nonEmpty)
      .map(ujson.read(_))
      .map(j => j("memberId").str -> (j("canonicalId").str, j("linkStatus").str))
      .toMap
  }

  private def sameCluster(o: ResolveOutput, d: ujson.Value): Boolean = {
    val c = canon(o)
    c(d("leftId").str)._1 == c(d("rightId").str)._1
  }

  // ---- RI-D3: same DOI, same position, compatible names ---------------------------------------------

  private def sameWorkPair(nameA: String, nameB: String, idx: Int, srcB: String = "OPENALEX") = {
    val doi = s"10.7000/sw$idx"
    (
      m("DBLP", s"conf/sw/A$idx", 2, nameA, doi, authorCount = 4),
      m(srcB, s"W88000$idx", 2, nameB, doi, authorCount = 4)
    )
  }

  private val d3Cases: Seq[(String, String, String)] = Seq(
    ("mixed Cyrillic+Latin, identical on both sides", mixedA, mixedA),
    ("digits only, identical on both sides", "12 34", "12 34"),
    ("symbols only, identical on both sides", "★ ☆", "★ ☆"),
    ("Han+Latin vs Latin, same surname", "Wang 王伟", "Wang"),
    ("Latin vs Han, same work and position", "Wei Wang", "王伟")
  )

  for (((label, x, y), i) <- d3Cases.zipWithIndex; swap <- Seq(false, true)) {
    test(s"RI-D3 conditions + guarded ($label, ${
        if (swap) "swapped" else "given"
      } order): never ACCEPTED, withheld rule recorded or held by score") {
      val (a0, b0) = sameWorkPair(if (swap) y else x, if (swap) x else y, 10 + i)
      val out = resolve(rline(a0, b0))
      val d = decisionFor(out, rid(a0, b0))
      assertEquals(outcome(d), "UNRESOLVED", d("reasonCodes").toString)
      assertEquals(out.counters(R).accepted, 0L)
      assertEquals(out.counters(R).rejected, 0L)
      // A guarded decision names the withheld outcome; an in-band score has none
      if (guardFired(d)) assert(d.toString.contains("guard.withheld="), d("rulesFired").toString)
      assert(conserved(out.counters(R)))
    }
  }

  test(
    "RI-D3 withheld: the identical mixed-script same-work pair records guard.withheld=ACCEPTED(RI-D3)"
  ) {
    val (a, b) = sameWorkPair(mixedA, mixedA, 30)
    val d = decide(a, b)
    assertEquals(outcome(d), "UNRESOLVED")
    assert(d.toString.contains("guard.withheld=ACCEPTED(RI-D3)"), d("rulesFired").toString)
    assert(d.toString.contains("GUARD_MIXED_ALPHABETIC_SCRIPT"), d("reasonCodes").toString)
  }

  test(
    "RI-D3 control: the same pair with plain Latin names is ACCEPTED by RI-D3 (the rule still works unguarded)"
  ) {
    val (a, b) = sameWorkPair("Alice Zimmerman", "Alice Zimmerman", 31)
    val d = decide(a, b)
    assertEquals(outcome(d), "ACCEPTED", d("reasonCodes").toString)
    assert(d.toString.contains("RI-D3"), d("rulesFired").toString)
  }

  // ---- RI-D5: exact name + shared coauthors on different works -----------------------------------------

  test(
    "RI-D5 conditions + guarded: identical mixed-script / digit names with shared coauthors are held, not ACCEPTED"
  ) {
    for ((nm, i) <- Seq(mixedA, "12 34", "\u0410nna Karenina").zipWithIndex) {
      val (a, b) = hi(nm, nm, 40 + i)
      val out = resolve(rline(a, b))
      val d = decisionFor(out, rid(a, b))
      assertEquals(outcome(d), "UNRESOLVED", s"$nm ${d("reasonCodes")}")
      assert(d.toString.contains("guard.withheld=ACCEPTED(RI-D5)"), s"$nm ${d("rulesFired")}")
      assertEquals(outcomeCount(out, "crossScriptGuardWithheldAccept"), 1L, nm)
      assertEquals(out.counters(R).accepted, 0L)
    }
  }

  test("RI-D5 control: the same shape with plain Latin identical names is ACCEPTED by RI-D5") {
    val (a, b) = hi("Alice Zimmerman", "Alice Zimmerman", 50)
    val d = decide(a, b)
    assertEquals(outcome(d), "ACCEPTED")
    assert(d.toString.contains("RI-D5"), d("rulesFired").toString)
  }

  // ---- score ACCEPT -----------------------------------------------------------------------------------

  test(
    "score ACCEPT withheld: a cross-script pair whose other features agree is UNRESOLVED, counter and shadow say why"
  ) {
    val (a, b) = hi("Wei Wang 王伟", "Wei Wang", 60)
    val out = resolve(rline(a, b))
    val d = decisionFor(out, rid(a, b))
    assertEquals(outcome(d), "UNRESOLVED", d("reasonCodes").toString)
    assert(d.toString.contains("guard.withheld=ACCEPTED(score)"), d("rulesFired").toString)
    assertEquals(outcomeCount(out, "crossScriptGuardWithheldAccept"), 1L)
    assertEquals(outcomeCount(out, "crossScriptGuarded"), 1L)
    assertEquals(out.counters(R).accepted, 0L)
  }

  // ---- DBLP homonym suffix ----------------------------------------------------------------------------

  private def dblpPair(nameA: String, nameB: String, idx: Int) = {
    def one(rec: String, name: String, k: Int) =
      m(
        "DBLP",
        rec,
        1,
        name,
        s"10.6000/d$idx$k",
        coauthors = Seq("1. P One", "2. P Two", "3. P Three"),
        title = "Quantum chromodynamics on a lattice",
        year = 1990,
        venue = Some("Phys Rev D"),
        affiliations = Seq("Dept of Physics, Univ A")
      )
    (one(s"journals/d/A$idx", nameA, 1), one(s"journals/d/B$idx", nameB, 2))
  }

  test(
    "DBLP: the SAME homonym suffix on cross-script names is not identity evidence (UNRESOLVED, never ACCEPTED)"
  ) {
    for ((x, y) <- Seq(("Wei Wang 0001", "王伟 0001"), ("王伟 0001", "Wei Wang 0001"))) {
      val (a, b) = dblpPair(x, y, 70)
      val d = decide(a, b)
      assertEquals(outcome(d), "UNRESOLVED", s"$x | $y ${d("reasonCodes")}")
    }
  }

  test("DBLP: a suffix on one side only is not identity evidence either (UNRESOLVED)") {
    for ((x, y) <- Seq(("Wei Wang 0001", "王伟"), ("王伟", "Wei Wang 0001"))) {
      val (a, b) = dblpPair(x, y, 71)
      assertEquals(outcome(decide(a, b)), "UNRESOLVED", s"$x | $y")
    }
  }

  test(
    "DBLP: identical guarded names with the same suffix and shared coauthors are held by the guard, not ACCEPTED by RI-D5"
  ) {
    val (a, b) = dblpPair(mixedA + " 0001", mixedA + " 0001", 72)
    val d = decide(a, b)
    assertEquals(outcome(d), "UNRESOLVED", d("reasonCodes").toString)
  }

  // ---- single-token names and name-exact pairs -------------------------------------------------------------

  test(
    "single-token names: Latin vs Greek/Han/Cyrillic, with and without a shared work and position, are never ACCEPTED"
  ) {
    val cases = Seq(("Plato", "Πλάτων"), ("Plato", "柏拉图"), ("Plato", "Платон"), ("★", "★"))
    for (((x, y), i) <- cases.zipWithIndex; same <- Seq(false, true)) {
      val (a, b) = if (same) sameWorkPair(x, y, 80 + i) else hi(x, y, 80 + i)
      val out = resolve(rline(a, b))
      assertEquals(out.counters(R).accepted, 0L, s"$x | $y same=$same")
      assertEquals(out.counters(R).rejected, 0L, s"$x | $y same=$same")
      val d = decisionFor(out, rid(a, b))
      assertEquals(outcome(d), "UNRESOLVED", s"$x | $y same=$same ${d("reasonCodes")}")
    }
  }

  test(
    "name-exact path: byte-identical guarded names (UNKNOWN_SCRIPT) with shared coauthors on different works are held"
  ) {
    for (nm <- Seq("1234", "12 34", "★☆", "😀😀")) {
      val (a, b) = hi(nm, nm, 90)
      val d = decide(a, b)
      assertEquals(outcome(d), "UNRESOLVED", s"$nm ${d("reasonCodes")}")
    }
  }

  // ---- clusters ---------------------------------------------------------------------------------------

  test("a guarded UNRESOLVED pair never becomes a cluster edge: two different clusters") {
    val (a, b) = low("山田 太郎", latin, 100)
    val out = resolve(rline(a, b))
    val d = decisionFor(out, rid(a, b))
    assertEquals(outcome(d), "UNRESOLVED")
    assert(!sameCluster(out, d), "UNRESOLVED guarded pair ended in one cluster")
    assert(canon(out).values.forall(_._2 != "LINKED"), canon(out).toString)
  }

  test("a guarded ORCID-ACCEPT pair may join a cluster (LINKED, one canonical id)") {
    val (a, b) = low("山田 太郎", latin, 101, Some(O1), Some(O1))
    val out = resolve(rline(a, b))
    val d = decisionFor(out, rid(a, b))
    assertEquals(outcome(d), "ACCEPTED")
    assert(d.toString.contains("EXACT_ID_AGREE"), d("reasonCodes").toString)
    assert(sameCluster(out, d))
    assert(canon(out).values.forall(_._2 == "LINKED"), canon(out).toString)
    // an identifier-accepted pair is not a held pair: it is not counted as guarded
    assertEquals(outcomeCount(out, "crossScriptGuarded"), 0L)
    assertEquals(outcomeCount(out, "crossScriptGuardWithheldAccept"), 0L)
  }

  test(
    "bridge (characterization): a guarded UNRESOLVED pair stays UNRESOLVED even when a third mention links both through other accepted pairs"
  ) {
    // A (Han, ORCID O1) -- B (Latin, ORCID O1): ACCEPT by ORCID (guarded pair, identifier agrees)
    // B -- C (Latin, no id, all other features equal): ACCEPT by score (same script, not guarded)
    // A -- C (Han vs Latin, no id): guarded -> UNRESOLVED, and it is NOT an edge
    val co = Seq("1. P One", "2. P Two", "3. P Three")
    def one(src: String, rec: String, name: String, doi: String, orcid: Option[String]) =
      m(
        src,
        rec,
        1,
        name,
        doi,
        orcid,
        coauthors = co,
        title = "Quantum chromodynamics on a lattice",
        year = 1990,
        venue = Some("Phys Rev D"),
        affiliations = Seq("Dept of Physics, Univ A")
      )
    val a = one("DBLP", "journals/br/A", "山田 太郎", "10.3000/br1", Some(O1))
    val b = one("OPENALEX", "W9300001", "Taro Yamada", "10.3000/br2", Some(O1))
    val c = one("CROSSREF", "10.3000/br3", "Taro Yamada", "10.3000/br3", None)
    val out = resolve(queue(Seq((a, b), (b, c), (a, c))))
    assertEquals(decisionFor(out, rid(a, b))("outcome").str, "ACCEPTED")
    assertEquals(decisionFor(out, rid(a, c))("outcome").str, "UNRESOLVED")
    // PINNED OBSERVATION (not a requirement, reported to the orchestrator): the guard is pairwise.
    // A and C are joined in ONE cluster transitively through B although the A-C pair itself is
    // UNRESOLVED; the clusterer has no 'guarded' cannot-link. If the human wants guarded pairs kept
    // apart transitively, this test flips and the owner (entity-resolution-engineer) changes the clusterer.
    assertEquals(canon(out).values.map(_._1).toSet.size, 1, "bridge cluster outcome changed")
    assert(conserved(out.counters(R)), out.counters(R).toString)
  }

  test(
    "cannot-link: a guarded ORCID-ACCEPT never merges across a hard cannot-link (RI-D1 same record, other position)"
  ) {
    // A (Han, record R pos 1, ORCID O1) -- B (Latin, other record, ORCID O1): ACCEPT by ORCID.
    // C is position 2 of record R (a different person by authorship), Latin, no id.
    // B -- C: same-script, all other features equal -> ACCEPT by score would join C to A's cluster,
    // but A -- C is RI-D1 REJECTED (hard cannot-link): the clusterer must refuse the merge.
    val co = Seq("1. P One", "2. P Two", "3. P Three")
    def one(src: String, rec: String, pos: Int, name: String, doi: String, orcid: Option[String]) =
      m(
        src,
        rec,
        pos,
        name,
        doi,
        orcid,
        coauthors = co,
        title = "Quantum chromodynamics on a lattice",
        year = 1990,
        venue = Some("Phys Rev D"),
        affiliations = Seq("Dept of Physics, Univ A")
      )
    val a = one("DBLP", "journals/cl/R", 1, "山田 太郎", "10.3100/cl1", Some(O1))
    val c = one("DBLP", "journals/cl/R", 2, "Taro Yamada", "10.3100/cl1", None)
    val b = one("OPENALEX", "W9400001", 2, "Taro Yamada", "10.3100/cl2", Some(O1))
    val out = resolve(queue(Seq((a, b), (b, c), (a, c))))
    assertEquals(decisionFor(out, rid(a, b))("outcome").str, "ACCEPTED")
    assertEquals(decisionFor(out, rid(a, c))("outcome").str, "REJECTED")
    // A and B joined by the ORCID; C must not share a cluster with A, and so not with B either
    assert(sameCluster(out, decisionFor(out, rid(a, b))), "ORCID-accepted pair not clustered")
    assert(!sameCluster(out, decisionFor(out, rid(a, c))), "cannot-link crossed (A-C)")
    assert(!sameCluster(out, decisionFor(out, rid(b, c))), "C merged into A's cluster via B")
    assertEquals(
      decisionFor(out, rid(b, c))("outcome").str,
      "ACCEPTED",
      "fixture: B-C must accept so the clusterer is what refuses"
    )
    assertEquals(outcomeCount(out, "clusterMergesRefusedCannotLink"), 1L)
    assert(conserved(out.counters(R)), out.counters(R).toString)
  }

  test(
    "conflict: a guarded pair with two different valid ORCIDs is CONFLICT (not UNRESOLVED), never clustered"
  ) {
    val (a, b) = low("山田 太郎", latin, 103, Some(O1), Some(O2))
    val out = resolve(rline(a, b))
    val d = decisionFor(out, rid(a, b))
    assertEquals(outcome(d), "CONFLICT", d("reasonCodes").toString)
    assertEquals(d("path").str, "EXACT_IDENTIFIER")
    assert(!sameCluster(out, d))
    assertEquals(out.counters(R).conflict, 1L)
  }

  // ---- OPEN QUESTION FOR THE HUMAN: RI-D1 / RI-D4 still REJECT guarded pairs --------------------------------

  // The human's instruction says a guarded pair stays UNRESOLVED unless a validated exact identifier
  // agrees. entity-resolution-engineer chose (ResearcherRules.StructuralRules) to keep RI-D1 (distinct
  // positions of one source record) and RI-D4 (different DBLP homonym suffixes) as REJECTED even for a
  // guarded pair, because they do not rest on the names. The tests below PIN THE CURRENT BEHAVIOUR.
  // They are NOT a statement that the behaviour is right: they await a human decision. If the human
  // decides that guarded pairs must stay UNRESOLVED here, these two tests flip and the owner
  // (entity-resolution-engineer) changes `StructuralRules`.

  test(
    "AWAITING HUMAN DECISION (pins current behaviour): RI-D1 REJECTS a guarded pair (distinct positions of one record)"
  ) {
    val a = m("DBLP", "journals/s/R1", 1, "山田 太郎", "10.3200/s1")
    val b = m("DBLP", "journals/s/R1", 2, latin, "10.3200/s1")
    val out = resolve(rline(a, b))
    val d = decisionFor(out, rid(a, b))
    assertEquals(outcome(d), "REJECTED", d("reasonCodes").toString)
    assert(d.toString.contains("RI-D1"), d("rulesFired").toString)
    assert(!guardFired(d))
    assertEquals(outcomeCount(out, "crossScriptGuarded"), 0L)
  }

  test(
    "AWAITING HUMAN DECISION (pins current behaviour): RI-D4 REJECTS a guarded pair (different DBLP homonym suffixes)"
  ) {
    val (a, b) = dblpPair("Wei Wang 0001", "王伟 0002", 110)
    val out = resolve(rline(a, b))
    val d = decisionFor(out, rid(a, b))
    assertEquals(outcome(d), "REJECTED", d("reasonCodes").toString)
    assert(d.toString.contains("RI-D4"), d("rulesFired").toString)
    assertEquals(outcomeCount(out, "crossScriptGuarded"), 0L)
  }

  test(
    "AWAITING HUMAN DECISION (pins current behaviour): the RI-D1 rejection of a guarded pair is a hard cannot-link in the clusterer"
  ) {
    val a = m("DBLP", "journals/s/R2", 1, "山田 太郎", "10.3200/s2")
    val b = m("DBLP", "journals/s/R2", 2, latin, "10.3200/s2")
    val out = resolve(rline(a, b))
    val d = decisionFor(out, rid(a, b))
    assert(!sameCluster(out, d))
  }
}
