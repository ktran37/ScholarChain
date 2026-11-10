package org.scholarchain.adversarial.erpipeline

import org.scholarchain.hadoop.adversarial.AdvSuite

/** P5-WO-12 Part B (4): identifier handling around the guard. Only a checksum-valid ORCID, an
  * OpenAlex author id or a Semantic Scholar author id may lift the guard, a conflict wins over an
  * agreement, and a shared work DOI with an equal author position never qualifies. Cross-script
  * pairs (Han vs Latin) are used so that only an identifier can decide them.
  */
class ErpRound15GuardIdentifiersSpec extends AdvSuite {
  import ErpKit.*
  import Erp15Kit.*

  private val han = "山田 太郎"
  private val latin = "Taro Yamada"

  private def pairWith(
      idx: Int,
      orcidA: Option[String] = None,
      orcidB: Option[String] = None,
      oaA: Option[String] = None,
      oaB: Option[String] = None,
      srcA: String = "OPENALEX",
      srcB: String = "OPENALEX"
  ) = low(han, latin, idx, orcidA, orcidB, srcA, srcB, oaA, oaB)

  private def run1(p: (ujson.Obj, ujson.Obj)): ujson.Value = decide(p._1, p._2)

  private def assertAccepted(d: ujson.Value, why: String): Unit = {
    assertEquals(outcome(d), "ACCEPTED", s"$why ${d("reasonCodes")}")
    assertEquals(d("path").str, "EXACT_IDENTIFIER", why)
  }

  private def assertHeldUnresolved(d: ujson.Value, why: String): Unit = {
    assertEquals(outcome(d), "UNRESOLVED", s"$why ${d("reasonCodes")}")
    assert(guardFired(d), s"$why not guarded: ${d("rulesFired")}")
  }

  // ---- ORCID syntax ---------------------------------------------------------------------------------

  test("fixture: the generated X-check ORCID and the sample ORCIDs satisfy the checksum") {
    assert(orcidWithX.endsWith("X"), orcidWithX)
    assertEquals(orcidCheck(O1.replace("-", "").init), O1.last)
    assertEquals(orcidCheck(O2.replace("-", "").init), O2.last)
  }

  test("ORCID with an upper-case X check digit agrees across scripts (control)") {
    assertAccepted(run1(pairWith(1, Some(orcidWithX), Some(orcidWithX))), "X vs X")
  }

  test("ORCID with a lower-case x check digit agrees with the upper-case X form, both orders") {
    val lower = orcidWithX.toLowerCase
    assertAccepted(run1(pairWith(2, Some(lower), Some(orcidWithX))), "x vs X")
    assertAccepted(run1(pairWith(3, Some(orcidWithX), Some(lower))), "X vs x")
    assertAccepted(run1(pairWith(4, Some(lower), Some(lower))), "x vs x")
  }

  test("URL-form ORCIDs (https and http) agree with the bare form, both orders") {
    for (
      (u, i) <- Seq(
        "https://orcid.org/" + O1,
        "http://orcid.org/" + O1,
        "  https://orcid.org/" + O1 + "  "
      ).zipWithIndex
    ) {
      assertAccepted(run1(pairWith(10 + i, Some(u), Some(O1))), s"url '$u' vs bare")
      assertAccepted(run1(pairWith(20 + i, Some(O1), Some(u))), s"bare vs url '$u'")
    }
  }

  test(
    "a look-alike ORCID URL host or a different scheme is not an ORCID: the guarded pair stays UNRESOLVED"
  ) {
    for (
      (u, i) <- Seq(
        "https://orcid.org.evil.example/" + O1,
        "ftp://orcid.org/" + O1,
        "orcid.org/" + O1 + "/x"
      ).zipWithIndex
    )
      assertHeldUnresolved(run1(pairWith(30 + i, Some(u), Some(O1))), s"bad url '$u'")
  }

  test(
    "a checksum-invalid ORCID is never compared: identical invalid ORCIDs do not lift the guard and are not a CONFLICT"
  ) {
    val bad = O1.init + (if (O1.last == '7') '8' else '7')
    assertEquals(
      orcidCheck(bad.replace("-", "").init),
      O1.last
    ) // fixture: only the check digit is wrong
    assertHeldUnresolved(run1(pairWith(40, Some(bad), Some(bad))), "invalid vs identical invalid")
    assertHeldUnresolved(run1(pairWith(41, Some(bad), Some(O1))), "invalid vs valid")
    assertHeldUnresolved(run1(pairWith(42, Some(O1), Some(bad))), "valid vs invalid")
    val other = O2.init + (if (O2.last == '0') '1' else '0')
    assertHeldUnresolved(run1(pairWith(43, Some(bad), Some(other))), "two different invalid")
  }

  test(
    "malformed ORCID strings never lift the guard (lengths, separators, letters, two ids in one field)"
  ) {
    val junk = Seq(
      O1.replace("-", ""),
      O1 + "0",
      O1.dropRight(1),
      O1.replace('-', ' '),
      O1 + " " + O2,
      O1 + "; " + O2,
      "ORCID:" + O1,
      "0000-0002-1825-009Z",
      O1.replace('0', '\u0660') // Arabic-Indic digits
    )
    for ((j, i) <- junk.zipWithIndex)
      assertHeldUnresolved(run1(pairWith(50 + i, Some(j), Some(j))), s"junk '$j'")
  }

  test(
    "self-inconsistent ORCID field (two different valid ids in one field) cannot lift the guard or conflict"
  ) {
    val two = O1 + " " + O2
    assertHeldUnresolved(run1(pairWith(70, Some(two), Some(O1))), "two ids vs one of them")
  }

  test("two different valid ORCIDs are a CONFLICT whatever the script, both orders") {
    for ((x, y, i) <- Seq((O1, O2, 80), (O2, O1, 81))) {
      val d = run1(pairWith(i, Some(x), Some(y)))
      assertEquals(outcome(d), "CONFLICT", d("reasonCodes").toString)
      assertEquals(d("path").str, "EXACT_IDENTIFIER")
    }
  }

  // ---- OpenAlex author ids ----------------------------------------------------------------------------

  test("OpenAlex author id agreement lifts the guard (bare and URL forms, both orders)") {
    for (
      ((x, y), i) <- Seq(
        ("A5023888391", "A5023888391"),
        ("https://openalex.org/A5023888391", "A5023888391"),
        ("A5023888391", "https://openalex.org/A5023888391")
      ).zipWithIndex
    ) assertAccepted(run1(pairWith(90 + i, oaA = Some(x), oaB = Some(y))), s"$x vs $y")
  }

  test("two different OpenAlex author ids are a CONFLICT, not UNRESOLVED") {
    val d = run1(pairWith(95, oaA = Some("A5023888391"), oaB = Some("A5023888392")))
    assertEquals(outcome(d), "CONFLICT", d("reasonCodes").toString)
  }

  test(
    "a malformed OpenAlex author id (lower-case a, work id W, missing digits) does not lift the guard"
  ) {
    for ((bad, i) <- Seq("a5023888391", "W5023888391", "A", "A12x4", "5023888391").zipWithIndex)
      assertHeldUnresolved(run1(pairWith(100 + i, oaA = Some(bad), oaB = Some(bad))), s"oa '$bad'")
  }

  test(
    "an author id on a DBLP side is not an OpenAlex identifier: equal ids do not lift the guard"
  ) {
    val d = run1(
      pairWith(
        110,
        oaA = Some("A5023888391"),
        oaB = Some("A5023888391"),
        srcA = "DBLP",
        srcB = "DBLP"
      )
    )
    assertHeldUnresolved(d, "DBLP sourceAuthorId")
  }

  test(
    "a Semantic Scholar record is not an accepted queue source: the line is invalid, no decision, no accept"
  ) {
    val (a, b) = pairWith(111)
    a("source") = "SEMANTIC_SCHOLAR"
    val out = resolve(queue(Seq((a, b))))
    assertEquals(decisions(out).size, 0)
    assertEquals(out.invalid.size, 1)
    assertEquals(out.counters(R).accepted + out.counters(R).rejected, 0L)
    assert(conserved(out.counters(R)))
  }

  // ---- agreement versus conflict ---------------------------------------------------------------------------

  test(
    "ORCID agreement plus an OpenAlex author id conflict is a CONFLICT (conflict wins), both orders"
  ) {
    for (swap <- Seq(false, true)) {
      val (oa1, oa2) = if (swap) ("A5023888392", "A5023888391") else ("A5023888391", "A5023888392")
      val d = run1(pairWith(120, Some(O1), Some(O1), Some(oa1), Some(oa2)))
      assertEquals(outcome(d), "CONFLICT", d("reasonCodes").toString)
      assertNotEquals(outcome(d), "ACCEPTED")
    }
  }

  test("OpenAlex agreement plus an ORCID conflict is a CONFLICT (conflict wins)") {
    val d = run1(pairWith(121, Some(O1), Some(O2), Some("A5023888391"), Some("A5023888391")))
    assertEquals(outcome(d), "CONFLICT", d("reasonCodes").toString)
  }

  test(
    "ORCID agreement while one side's OpenAlex id is absent is ACCEPTED (absence is no conflict)"
  ) {
    assertAccepted(
      run1(pairWith(122, Some(O1), Some(O1), Some("A5023888391"), None)),
      "one-sided oa"
    )
  }

  test("an invalid ORCID on one side plus a valid OpenAlex agreement: the OpenAlex id decides") {
    val bad = O1.init + (if (O1.last == '7') '8' else '7')
    assertAccepted(
      run1(pairWith(123, Some(bad), Some(O1), Some("A5023888391"), Some("A5023888391"))),
      "oa decides"
    )
  }

  // ---- work evidence is not researcher evidence --------------------------------------------------------------

  private def sameWork(nameA: String, nameB: String, idx: Int, posB: Int = 2) = {
    val doi = s"10.7100/ws$idx"
    (
      m("DBLP", s"conf/ws/A$idx", 2, nameA, doi, authorCount = 4),
      m("OPENALEX", s"W95000$idx", posB, nameB, doi, authorCount = 4)
    )
  }

  test("a shared work DOI with an equal author position never qualifies a guarded pair") {
    val (a, b) = sameWork(han, latin, 130)
    assertEquals(a("position"), b("position"))
    assertEquals(a("work")("doi"), b("work")("doi"))
    val d = decide(a, b)
    assertEquals(outcome(d), "UNRESOLVED", d("reasonCodes").toString)
  }

  test(
    "a DOI, an arXiv id or an OpenAlex WORK id typed into the ORCID or author-id field is no researcher evidence"
  ) {
    val junk =
      Seq("10.7100/ws131", "arXiv:2101.00001", "W5023888391", "https://doi.org/10.7100/ws131")
    for ((j, i) <- junk.zipWithIndex)
      assertHeldUnresolved(
        run1(pairWith(140 + i, Some(j), Some(j), Some(j), Some(j))),
        s"work id '$j' as researcher id"
      )
  }

  test(
    "the qualifying list is exactly ORCID / OpenAlex author / Semantic Scholar author: a guarded pair with nothing else is held, even when everything else agrees"
  ) {
    val (a, b) = hi(han, latin, 150)
    val out = resolve(rline(a, b))
    val d = decisionFor(out, rid(a, b))
    assertEquals(outcome(d), "UNRESOLVED", d("reasonCodes").toString)
    assertEquals(out.counters(R).accepted, 0L)
  }

  test(
    "an ORCID-ACCEPTed guarded pair is not counted as guarded and raises no EVIDENCE_DISAGREEMENT"
  ) {
    val (a, b) = low(han, latin, 160, Some(O1), Some(O1))
    val out = resolve(rline(a, b))
    assertAccepted(decisionFor(out, rid(a, b)), "orcid accept")
    assertEquals(counters(out)("crossScriptGuarded").num.toLong, 0L)
    assert(!out.files.values.exists(_.contains("EVIDENCE_DISAGREEMENT")))
  }

  test("determinism: the identifier cases are byte-identical on a repeat run") {
    val q = queue(
      Seq(
        pairWith(170, Some(O1), Some(O1)),
        pairWith(171, Some(O1), Some(O2)),
        pairWith(172, oaA = Some("A5023888391"), oaB = Some("A5023888391")),
        pairWith(173, Some("bad"), Some("bad"))
      )
    )
    val x = resolve(q)
    val y = resolve(q)
    assertEquals(x.runId, y.runId)
    assertEquals(x.files, y.files)
  }
}
