package org.scholarchain.rag.runtime

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.rag.Fixtures
import org.scholarchain.rag.llm.*
import org.scholarchain.rag.safety.SafeText
import org.scholarchain.storage.api.*

/** Phase 9 repair 09 (rag-engineer): test-engineer's repair 08 defects P9-F32 (R08-5, MEDIUM: an
  * unread name that coverage never probes) and P9-F31 (R08-4, LOW: same-script look-alikes in the
  * safe-name rule).
  *
  * Written before the fix against the public API, so each defect test failed before the repair
  * (logged in `modules/rag/target/p9-repair-09/rag-repair09spec-before.log`) and passes after it.
  * What is true (which researchers carry a surname) is read from the vendored Phase 7 sample files
  * (`RuntimeFixtures.researcherNames`), never from rag's output. The source is ASCII only; other
  * characters are built from code points.
  */
class Repair09Spec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(600, "s")

  private def ch(cp: Int): String = new String(Character.toChars(cp))
  private def cps(xs: Int*): String = xs.map(ch).mkString

  private val bryant = "orcid:0000-0001-5024-6613"
  private val lahiri = "orcid:0000-0002-4446-4777"

  private def sample(limits: RagLimits = RagLimits()) =
    RuntimeFixtures.sample(limits = limits, withSemantic = false)

  private def rename(rid: String, to: String)(s: RuntimeFixtures.Sample): RuntimeFixtures.Sample = {
    val node = s.graph.nodes(rid)
    s.graph.nodes(rid) =
      node.copy(props = node.props.updated("displayName", GraphValue.GString(to)))
    s
  }

  /** A researcher node with no stored resolution record (planted, not part of the sample). */
  private def plant(name: String)(s: RuntimeFixtures.Sample): RuntimeFixtures.Sample = {
    s.graph.addNode(
      "scid-v1:" + Fixtures.hex(s"repair09:$name"),
      "Researcher",
      "displayName" -> GraphValue.GString(name),
      "normalizedName" -> GraphValue.GString(NameFold.normalizeName(name)),
      "identityConfidence" -> GraphValue.GDouble(0.0),
      "resolutionPolicyVersion" -> GraphValue.GString("researcher-identity-policy/2"),
      "runId" -> GraphValue.GString(RuntimeFixtures.Run)
    )
    s
  }

  private def facts(o: RagOutcome): Vector[(String, EvidenceFact)] =
    o.bundle.toVector
      .flatMap(_.graphEvidence)
      .flatMap(i => EvidenceFact.decode(i).map(i.evidenceId -> _))

  private def kept(o: RagOutcome): Vector[AnswerClaim] =
    o.response.claims.filter(c =>
      c.verificationStatus == VerificationStatus.VERIFIED ||
        c.verificationStatus == VerificationStatus.PARTIALLY_SUPPORTED
    )

  /** A ranking over the whole window (no filter) that a kept claim cites. */
  private def globalRanking(o: RagOutcome): Boolean =
    !o.abstained && facts(o).exists {
      case (id, r: RankingFact) => r.filters.isEmpty && kept(o).exists(_.evidenceIds.contains(id))
      case _                    => false
    }

  /** Sample researchers whose stored surname (last folded token) is `w` (the oracle). */
  private def bySurname(w: String): Vector[String] =
    RuntimeFixtures.researcherNames.toVector.collect {
      case (id, (_, norm)) if NameFold.tokens(norm).lastOption.contains(w.toLowerCase) => id
    }.sorted

  private def problem(q: String, o: RagOutcome): Option[String] =
    Option.when(!o.abstained || globalRanking(o) || o.gaps.contains(QuestionCoverage.UnreadNote))(
      s"'$q': abstained=${o.abstained} globalRanking=${globalRanking(o)} unreadNote=${o.gaps
          .contains(QuestionCoverage.UnreadNote)} reason=${o.abstentionReason.getOrElse("-").take(200)}"
    )

  // ---- P9-F32 (R08-5): every unread run is checked against the graph, or the question abstains --

  test(
    "P9-F32 (R08-5): an unread researcher name in lower case, in a run of more than 4 words, as a word of a run that is no name, or after four other runs is checked against the graph: the question abstains and never becomes the window-wide ranking"
  ) {
    assert(bySurname("park").size >= 2, "the sample has Park researchers")
    assert(bySurname("newton").nonEmpty, "the sample has a Newton")
    Vector("zorblax", "quintor", "vexmar", "plimbo", "chanwoo").foreach(w =>
      assertEquals(bySurname(w), Vector.empty[String], w)
    )
    val qs = Vector(
      "Which coauthors of park have the most publications between 2010 and 2029?",
      "Which coauthors of newton have the most publications between 1996 and 2009?",
      "Which coauthors of Professor Doctor Sir Chanwoo Park have the most publications between 2010 and 2029?",
      "Zorblax and Quintor and Vexmar and Plimbo: which coauthors of Park have the most publications between 2010 and 2029?",
      // 'Family Given' in lower case without a comma: as a name the run matches nobody, its word
      // 'park' is a surname of the graph
      "Which coauthors of park chanwoo have the most publications between 2010 and 2029?"
    )
    val bad = qs.flatMap(q => problem(q, sample().ask(q)))
    // planted researchers: lower-case alternatives that are surnames
    val s = plant("Mary Taylor")(plant("John Smith")(sample()))
    val q = "Who has more distinct coauthors, smith or taylor?"
    assertEquals(bad ++ problem(q, s.ask(q)), Vector.empty[String])
  }

  test(
    "P9-F32: the coverage check is bounded; unread runs beyond its lookup bound are not checked, so the question abstains with a fixed reason that names no unread word"
  ) {
    val ws = Vector("Zorblax", "Quintor", "Vexmar", "Plimbo", "Krandor", "Wopple", "Fizzbin")
    ws.foreach(w => assertEquals(bySurname(w), Vector.empty[String], w))
    val q =
      ws.mkString(
        " and "
      ) + " and Gorp and Snerk: who has the most distinct coauthors between 2010 and 2029?"
    val o = sample().ask(q)
    assert(o.abstained, o.response.answer.summary)
    assert(!globalRanking(o))
    val reason = o.abstentionReason.getOrElse("")
    assert(reason.contains("were not all checked against the graph"), reason)
    (ws ++ Vector("Gorp", "Snerk")).foreach(w => assert(!reason.contains(w), reason))
    assert(!o.gaps.contains(QuestionCoverage.UnreadNote), o.gaps.toString)
  }

  test(
    "P9-F32 controls: words that were checked and match no researcher keep the human's decisions (ordinary words with a note, places stay places, alternatives abstain, a place that is a name is a name)"
  ) {
    Vector("zebra", "wranglers", "smith", "taylor", "baker", "hong", "kong").foreach(w =>
      assertEquals(bySurname(w), Vector.empty[String], w)
    )
    // every unread word was checked: the note that they match no researcher is true
    val z = sample().ask(
      "Who has the most distinct coauthors among zebra wranglers between 2010 and 2029?"
    )
    assert(globalRanking(z), z.abstentionReason.toString)
    assert(z.gaps.contains(QuestionCoverage.UnreadNote), z.gaps.toString)
    // "Only exempt non-researchers": listed common words that match no researcher
    val st = sample().ask("Who has more distinct coauthors, Smith and Taylor?")
    assert(globalRanking(st), st.abstentionReason.toString)
    Vector("Smith", "Taylor").foreach(w =>
      assert(st.gaps.contains(QuestionCoverage.commonWordNote(w)), st.gaps.toString)
    )
    val baker = sample().ask("Who has the most distinct coauthors between 2010 and 2029, Baker?")
    assert(globalRanking(baker), baker.abstentionReason.toString)
    assert(baker.gaps.contains(QuestionCoverage.commonWordNote("Baker")), baker.gaps.toString)
    // alternatives the question asks about abstain when no researcher matches them
    val alt = sample().ask("Who has more distinct coauthors, Smith or Taylor?")
    assert(alt.abstained && !globalRanking(alt))
    // a checked place stays a place
    val hk =
      sample().ask("Who has the most distinct coauthors in Hong Kong between 2010 and 2029?")
    assert(!hk.abstained, hk.abstentionReason.toString)
    assert(hk.gaps.contains(QuestionCoverage.placeNote("Hong Kong")), hk.gaps.toString)
    // a place phrase that is a researcher name is a name
    val jp = sample().ask(
      "Who has the most distinct coauthors in Junghwan Park between 2010 and 2029?"
    )
    assert(jp.abstained, jp.response.answer.summary)
  }

  // ---- P9-F31 (R08-4): an allowlist of letters for safe names --------------------------------

  private val latinAlpha = ch(0x0251)
  private val smallCapsAnd = cps(0x1d00, 0x0274, 0x1d05)

  private val unsafeNames: Vector[(String, String)] = Vector(
    "LATIN SMALL LETTER ALPHA in 'and'" -> s"Shuvendu K. Lahiri ${latinAlpha}nd Sanjit A. Seshia",
    "Latin small capitals 'AND'" -> s"Shuvendu K. Lahiri $smallCapsAnd Sanjit A. Seshia",
    "LATIN SMALL LETTER IOTA in 'is'" -> s"Shuvendu K. Lahiri ${ch(0x0269)}s",
    "LATIN SMALL LETTER SCRIPT G" -> s"Shuvendu K. Lahiri ${ch(0x0261)}",
    "Cherokee 'iS'" -> cps(0x13a5, 0x13da),
    "Lisu-only AND" -> cps(0xa4ee, 0xa4e0, 0xa4d3),
    "o with stroke spelling 'of'" -> s"Shuvendu K. Lahiri ${ch(0x00f8)}f Sanjit A. Seshia",
    "Cyrillic Shha in 'the' (outside the basic Cyrillic letters)" -> cps(0x0442, 0x04bb, 0x0435),
    "Greek lunate sigma (outside the Greek alphabet)" -> cps(0x03f2, 0x03b1, 0x03c4)
  )

  test(
    "P9-F31 (R08-4): a letter is safe only when its NFKD base is a basic Latin letter, a letter of the closed Latin set, a letter of the Greek or basic Cyrillic alphabet, or a letter of an allowed script; a same-script look-alike makes the name unsafe and the ID is written"
  ) {
    val written = unsafeNames.filter((_, n) => SafeText.name(n).isDefined).map(_._1)
    assertEquals(written, Vector.empty[String])
    // end to end: the local model's coauthor claim writes Lahiri's ID, not the stored name
    Vector(unsafeNames(0), unsafeNames(1)).foreach { (label, n) =>
      val o = rename(lahiri, n)(sample()).ask(
        "Who are the coauthors of Randal E. Bryant between 1996 and 2009?"
      )
      val c = o.claims
        .find(
          _.draft.assertions
            .exists(a => a.kind == AssertionKind.COAUTHOR && a.otherResearcherId.contains(lahiri))
        )
        .flatMap(v => o.response.claims.find(_.claimId == v.claimId))
      assert(c.isDefined, label)
      assert(!c.get.text.contains(n), s"$label: ${c.get.text}")
      assert(c.get.text.contains(lahiri), s"$label: ${c.get.text}")
      assert(c.get.text.contains(bryant), s"$label: ${c.get.text}")
    }
  }

  test(
    "P9-F31 controls: real names of the allowed letters stay safe (accented Latin, the closed Latin set, Greek, Cyrillic, Han, Hangul, kana, Arabic, Hebrew, Devanagari, Thai)"
  ) {
    val safe = Vector(
      "Randal E. Bryant",
      "Shuvendu K. Lahiri",
      "Jean-Pierre O'Neil",
      cps(0x4a, 0x6f, 0x73, 0xe9, 0x20, 0x47, 0x61, 0x72, 0x63, 0xed, 0x61),
      cps(0x53, 0xf8, 0x72, 0x65, 0x6e, 0x20, 0x4b, 0x69, 0x65, 0x72, 0x6b, 0x65, 0x67, 0x61, 0x61,
        0x72, 0x64),
      cps(0x141, 0x75, 0x6b, 0x61, 0x73, 0x7a, 0x20, 0x4b, 0x61, 0x69, 0x73, 0x65, 0x72),
      cps(0x110, 0x6f, 0x72, 0x111, 0x65, 0x20, 0x4e, 0x6f, 0x76, 0x61, 0x6b),
      cps(0xde, 0xf3, 0x72, 0xf0, 0x75, 0x72, 0x20, 0xc1, 0x72, 0x6e, 0x61, 0x73, 0x6f, 0x6e),
      cps(0x48, 0x61, 0x6e, 0x73, 0x20, 0x57, 0x65, 0x69, 0xdf),
      cps(0x49, 0x15f, 0x131, 0x6b, 0x20, 0x59, 0x131, 0x6c, 0x6d, 0x61, 0x7a),
      cps(0x18f, 0x6c, 0x69, 0x20, 0x18f, 0x6c, 0x69, 0x79, 0x65, 0x76),
      cps(0x4e, 0x67, 0x75, 0x79, 0x1ec5, 0x6e, 0x20, 0x56, 0x103, 0x6e, 0x20, 0x41, 0x6e, 0x68),
      cps(0x391, 0x3bb, 0x3ad, 0x3be, 0x3b1, 0x3bd, 0x3b4, 0x3c1, 0x3bf, 0x3c2, 0x20, 0x3a0, 0x3b1,
        0x3c0, 0x3b1, 0x3b4, 0x3cc, 0x3c0, 0x3bf, 0x3c5, 0x3bb, 0x3bf, 0x3c2),
      cps(0x418, 0x432, 0x430, 0x43d, 0x20, 0x41f, 0x435, 0x442, 0x440, 0x43e, 0x432),
      cps(0x490, 0x430, 0x43d, 0x43d, 0x430, 0x20, 0x407, 0x436, 0x430, 0x43a),
      cps(0x738b, 0x5c0f, 0x660e),
      cps(0xae40, 0xcca0, 0xc218),
      cps(0x3084, 0x307e, 0x3060, 0x20, 0x305f, 0x308d, 0x3046),
      cps(0x30b9, 0x30fc, 0x30d1, 0x30fc),
      cps(0x645, 0x62d, 0x645, 0x62f, 0x20, 0x639, 0x644, 0x64a),
      cps(0x5d3, 0x5d5, 0x5d3, 0x20, 0x5dc, 0x5d5, 0x5d9),
      cps(0x930, 0x93e, 0x92e, 0x20, 0x936, 0x930, 0x94d, 0x92e, 0x93e),
      cps(0xe2a, 0xe21, 0xe0a, 0xe32, 0xe22)
    )
    assertEquals(safe.filter(n => SafeText.name(n).isEmpty), Vector.empty[String])
    // the earlier rules still hold: another script's look-alike, mixed scripts, invisible marks
    Vector(
      s"Shuvendu K. Lahiri ${ch(0x0430)}nd Sanjit A. Seshia",
      s"Shuvendu K. Lahiri a${ch(0x034f)}nd Sanjit A. Seshia",
      s"Shuvendu K. Lahiri w${ch(0x0585)}rd",
      "Shuvendu K. Lahiri and Sanjit A. Seshia"
    ).foreach(n => assertEquals(SafeText.name(n), None, n))
  }

  // ---- scope addition 1: the same allowlist covers stored titles (P9-F31) -----------------------

  private val smallCapsCoauthored =
    cps(0x1d04, 0x1d0f, 0x1d00, 0x1d1c, 0x1d1b, 0x029c, 0x1d0f, 0x0280, 0x1d07, 0x1d05)

  test(
    "P9-F31 scope addition: stored titles follow the letter allowlist; a small-capitals 'coauthored', Latin iota, script g or Cherokee look-alikes make the title unsafe and the work ID is written"
  ) {
    val unsafe = Vector(
      "small capitals 'coauthored'" -> s"Bryant $smallCapsCoauthored with Seshia",
      "Latin iota in 'is'" -> s"The method ${ch(0x0269)}s fast",
      "script g" -> s"Lo${ch(0x0261)}ic synthesis",
      "Cherokee only" -> cps(0x13a5, 0x13da, 0x0020, 0x13a2, 0x13ac)
    )
    assertEquals(unsafe.filter((_, t) => SafeText.title(t).isDefined).map(_._1), Vector.empty)
    // controls: ordinary titles stay readable
    Vector(
      "Interval scheduling",
      "Logic synthesis for VLSI design: a survey",
      cps(0xdc, 0x62, 0x65, 0x72, 0x20, 0x64, 0x69, 0x65, 0x20, 0x5a, 0x65, 0x72, 0x6c, 0x65, 0x67,
        0x75, 0x6e, 0x67),
      cps(0x738b, 0x5c0f, 0x660e)
    ).foreach(t => assertEquals(SafeText.title(t), Some(t), t))
    // end to end: the team-size answer writes the work ID with the fixed phrase, not the title
    val hostile = unsafe.head._2
    val s = sample()
    s.graph.nodes.toVector.filter(_._2.label == "Work").foreach { (id, n) =>
      s.graph.nodes(id) = n.copy(props = n.props.updated("title", GraphValue.GString(hostile)))
    }
    val o = s.ask("What is the largest team size of Randal E. Bryant between 1996 and 2009?")
    assert(!o.abstained, o.abstentionReason.toString)
    val pubs = kept(o).filter(_.text.startsWith("Publication "))
    assert(pubs.nonEmpty, kept(o).map(_.text).toString)
    pubs.foreach { c =>
      assert(!c.text.contains(hostile), c.text)
      assert(c.text.contains(ClaimRender.TitleUnsafe), c.text)
    }
    assert(!ScholarPickler.write(o.response).contains(smallCapsCoauthored))
  }

  // ---- scope addition 2: the incomplete-neighbours gap note cites its actual cause (R08-8) ------

  private val QCommunities =
    "Compare the communities of Randal E. Bryant and Sanjit A. Seshia between 1996 and 2009"

  /** `n` new coauthors of Bryant in 1996-2009; with `communities`, each in its own new community
    * (run-scoped records stored as the loader does), else with no stored community.
    */
  private def coauthorsFor(n: Int, communities: Boolean)(s: RuntimeFixtures.Sample): Unit = {
    val template = RuntimeFixtures
      .lines("community-membership")
      .map(ujson.read(_))
      .find(j => j("window")("startYear").num.toInt == 1996)
      .get
    (1 to n).foreach { i =>
      val name = s"Planted Neighbour$i"
      plant(name)(s)
      val id = "scid-v1:" + Fixtures.hex(s"repair09:$name")
      s.graph.addRel(
        "coedge-v1:" + Fixtures.hex(s"repair09:edge$i"),
        bryant,
        id,
        "COAUTHORED_WITH",
        "jointPublicationCount" -> GraphValue.GLong(1),
        "firstCollaborationYear" -> GraphValue.GLong(2000),
        "lastCollaborationYear" -> GraphValue.GLong(2000),
        "windowLabel" -> GraphValue.GString("1996-2009"),
        "runId" -> GraphValue.GString(RuntimeFixtures.Run)
      )
      if (communities) {
        val rec = ujson.read(ujson.write(template))
        rec("researcherId") = id
        rec("communityId") = "comm-v1:" + Fixtures.hex(s"repair09:comm$i")
        rec("communitySize") = 1
        rec("provenance")("sourceRecordId") = s"$id@1996-2009"
        s.store.loader(
          "community-membership",
          id,
          s"${RuntimeFixtures.Run}#1996-2009",
          ujson.write(rec),
          RuntimeFixtures.Run
        )
      }
    }
  }

  /** The gap note on Bryant's neighbouring communities and the fact's evidence ID. */
  private def neighbourNote(o: RagOutcome): (String, String) = {
    val (id, _) = facts(o).collect {
      case (id, f: NeighborCommunitiesFact) if f.researcherId == bryant => (id, f)
    }.head
    val notes = o.gaps.filter(g => g.contains(id) && g.contains("neighbouring communities"))
    assertEquals(notes.size, 1, o.gaps.toString)
    (id, notes.head)
  }

  test(
    "R08-8 scope addition: the incomplete-neighbours gap note cites the fact's evidence ID and its actual cause: the community bound, the missing memberships, or limits.maxCoauthors only when the coauthor list was cut"
  ) {
    val twelve = sample(); coauthorsFor(12, communities = true)(twelve)
    val (_, n12) = neighbourNote(twelve.ask(QCommunities))
    assert(n12.contains("more communities than listed"), n12)
    assert(n12.contains("GraphStages.MaxNeighbourCommunities"), n12)
    assert(!n12.contains("limits.maxCoauthors"), n12)
    val three = sample(); coauthorsFor(3, communities = false)(three)
    val (_, n3) = neighbourNote(three.ask(QCommunities))
    assert(n3.contains("3 coauthors have no stored community"), n3)
    assert(n3.contains("table community-membership"), n3)
    assert(!n3.contains("limits.maxCoauthors"), n3)
    // control: a cut coauthor list cites the bound that cut it
    val (_, cut) = neighbourNote(sample(RagLimits(maxCoauthors = 1)).ask(QCommunities))
    assert(cut.contains("strongest coauthors were read"), cut)
    assert(cut.contains("limits.maxCoauthors"), cut)
  }

  // ---- versions ---------------------------------------------------------------------------------

  // repair 11 moved coverage to `/5` and the workflow to `/6` (`Repair11Spec` pins them)
  // P11 repair 13 moved the prompt to v7 (`P11Repair13Spec`; v6 frozen, `PromptFilesSpec`)
  test("repair 09 versions: rag-safe-text/2, prompt v7 (v6 frozen)") {
    assertEquals(RagVersions.SafeText, "rag-safe-text/2")
    assertEquals(Prompts.Synthesis.id, "rag-synthesis-prompt-v8") // P14-WO-04 (v7 frozen)
  }
}
