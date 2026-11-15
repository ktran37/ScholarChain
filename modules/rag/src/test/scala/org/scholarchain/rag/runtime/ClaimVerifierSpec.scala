package org.scholarchain.rag.runtime

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.rag.Fixtures

/** Stage 9: every number, identity, path hop and window is checked against the bundle. */
class ClaimVerifierSpec extends FunSuite {

  import AssertionKind.*
  import VerificationStatus.*

  private val run = ActiveRun(Fixtures.Run, Fixtures.Snapshot)
  private val a = Fixtures.researcherId("Alice Moreau")
  private val b = Fixtures.researcherId("Bao Tran")
  private val c = Fixtures.researcherId("Chen Wei")
  private val w = "2010-2029"

  private val ident = IdentityFact(
    "Alice Moreau",
    a,
    "Alice Moreau",
    "alice moreau",
    "RESOLVED",
    "EXACT",
    1.0,
    "LINKED",
    "researcher-identity-policy/2",
    0.0,
    Vector.empty,
    3,
    Vector.empty,
    Vector.empty,
    Vector.empty,
    Vector.empty,
    Fixtures.Run
  )
  private val metric = MetricFact(
    a,
    w,
    12,
    8,
    20,
    4.6153,
    9,
    Vector("dblp:conf/fixture/big"),
    11.0,
    Fixtures.componentId("x"),
    30,
    Some(Fixtures.communityId("x")),
    Some(0.25),
    Some("participation-coefficient/1"),
    Some(3),
    "collaboration-metrics/1",
    "researcher-metrics",
    s"${Fixtures.Run}#$w",
    Hashing.textHash("r"),
    Fixtures.Run
  )
  private val path = PathFact(
    a,
    b,
    w,
    6,
    "FOUND",
    Some(2),
    Vector(
      HopRef(
        "coedge-v1:" + "1" * 32,
        a,
        c,
        "Chen Wei",
        3,
        2019,
        2021,
        Vector("dblp:conf/fixture/p1"),
        "LINKED"
      ),
      HopRef(
        "coedge-v1:" + "2" * 32,
        c,
        b,
        "Bao Tran",
        2,
        2020,
        2022,
        Vector("dblp:conf/fixture/p2"),
        "LINKED"
      )
    ),
    "graph-search",
    None,
    Fixtures.Run
  )
  private val noPath = PathFact(
    a,
    c,
    "1996-2009",
    6,
    "NO_PATH",
    None,
    Vector.empty,
    "graph-search",
    None,
    Fixtures.Run
  )

  private def item(f: EvidenceFact) =
    EvidenceFact.item(f, Fixtures.Snapshot, Fixtures.Run).fold(vs => fail(vs.mkString), identity)

  private val semanticHash = Hashing.textHash("profile text")
  private val semantic = {
    val sid = "sum-v1:" + "3" * 32
    val id = StableIds
      .evidenceId(
        EvidenceType.PROFILE_SUMMARY,
        SourceType.DERIVED,
        sid,
        Fixtures.Snapshot,
        semanticHash
      )
      .toOption
      .get
    EvidenceItem(
      id,
      EvidenceType.PROFILE_SUMMARY,
      None,
      SourceType.DERIVED,
      sid,
      Fixtures.Snapshot,
      score = 0.9,
      textS3Uri = Some("s3://t-rag/x.json"),
      provenance = Provenance(
        "evidence-v1",
        SourceType.DERIVED,
        Fixtures.Snapshot,
        sid,
        "s3vectors:x",
        "r",
        Fixtures.Run,
        textHash = Some(semanticHash)
      )
    )
  }

  private val items = Vector(ident, metric, path, noPath).map(item)
  private val Vector(idI, metricI, pathI, noPathI) = items.map(_.evidenceId)
  private val bundle = EvidenceBundle(
    StableIds.bundleId("qry-test0001", (items :+ semantic).map(_.evidenceId)).toOption.get,
    "qry-test0001",
    Vector(a, b, c),
    Some(TimeWindow(2010, 2029)),
    items,
    Vector(semantic),
    Map.empty,
    Provenance(
      "evidence-bundle-v1",
      SourceType.DERIVED,
      Fixtures.Snapshot,
      "qry-test0001",
      "q",
      "r",
      Fixtures.Run
    )
  )

  private def m(metric: String, v: String, window: String = w) =
    ClaimAssertion(
      METRIC,
      researcherId = Some(a),
      metric = Some(metric),
      window = Some(window),
      value = Some(v)
    )

  /** The researcher-ID key of a statement (rag-claim-render/2). */
  private def key(names: (String, String)*): String =
    names.map((n, id) => s"$n ($id)").mkString(" [researcher IDs: ", ", ", "]")

  private def verify(text: String, ids: Vector[String], as: ClaimAssertion*) =
    ClaimVerifier.verify(bundle, Vector(ClaimDraft(text, ids, as.toVector))).head

  test("the bundle is a valid core evidence bundle and the facts read back from it") {
    assert(Contracts.write(bundle).isRight, Contracts.write(bundle).left.toString)
    assertEquals(
      bundle.graphEvidence.flatMap(EvidenceFact.decode),
      Vector(ident, metric, path, noPath)
    )
    assertEquals(EvidenceFact.decode(semantic), None)
  }

  test("a claim whose every value matches a cited fact is VERIFIED") {
    val v = verify(
      s"In $w, Alice Moreau has 8 distinct coauthors and 12 publications${key("Alice Moreau" -> a)}.",
      Vector(metricI, idI),
      ClaimAssertion(IDENTITY, researcherId = Some(a), value = Some("Alice Moreau")),
      m("DISTINCT_COAUTHOR_COUNT", "8"),
      m("PUBLICATION_COUNT", "12")
    )
    assertEquals(v.status, VERIFIED, v.toString)
    assert(v.kept)
  }

  test("a number in the text that no assertion carries makes the claim UNSUPPORTED") {
    val v = verify(
      s"In $w, Alice Moreau has 8 distinct coauthors and 99 papers.",
      Vector(metricI),
      m("DISTINCT_COAUTHOR_COUNT", "8")
    )
    assertEquals(v.status, UNSUPPORTED)
    assertEquals(v.uncoveredNumbers, Vector("99"))
    assert(!v.kept)
    val years = verify(
      "Alice Moreau has 8 distinct coauthors in 1999-2005.",
      Vector(metricI),
      m("DISTINCT_COAUTHOR_COUNT", "8")
    )
    assertEquals(years.status, UNSUPPORTED)
    assertEquals(years.uncoveredNumbers, Vector("1999", "2005"))
  }

  test("a value that differs from the stored one is CONFLICTING") {
    assertEquals(
      verify(
        s"In $w Alice has 9 distinct coauthors.",
        Vector(metricI),
        m("DISTINCT_COAUTHOR_COUNT", "9")
      ).status,
      CONFLICTING
    )
    assertEquals(
      verify(
        "x",
        Vector(idI),
        ClaimAssertion(IDENTITY, researcherId = Some(a), value = Some("Alice Smith"))
      ).status,
      CONFLICTING
    )
  }

  test(
    "numbers verify only in the canonical form of the stored value (rag-claim-verifier/4, P9-F25)"
  ) {
    // equal at the precision it is written in, but not the stored value's canonical form
    val rounded = verify(
      s"In $w, $a has 4.6 average coauthors per paper.",
      Vector(metricI),
      m("AVERAGE_COAUTHORS_PER_PAPER", "4.6")
    )
    assertEquals(rounded.status, UNSUPPORTED)
    assertEquals(rounded.checks.map(_.outcome), Vector("UNVERIFIED"))
    assert(rounded.checks.head.reason.contains("canonical form"), rounded.checks.toString)
    assertEquals(
      verify(
        s"In $w, $a has 4.6153 average coauthors per paper.",
        Vector(metricI),
        m("AVERAGE_COAUTHORS_PER_PAPER", "4.6153")
      ).status,
      VERIFIED
    )
    assertEquals(
      verify(
        "has 4.7 average coauthors per paper",
        Vector(metricI),
        m("AVERAGE_COAUTHORS_PER_PAPER", "4.7")
      ).status,
      CONFLICTING
    )
    assertEquals(
      verify(
        "has 5 average coauthors per paper",
        Vector(metricI),
        m("AVERAGE_COAUTHORS_PER_PAPER", "5")
      ).status,
      CONFLICTING
    )
    assertEquals(
      verify(
        s"In $w, $a has 11 weighted degree (joint publications summed over coauthors).",
        Vector(metricI),
        m("WEIGHTED_DEGREE", "11")
      ).status,
      VERIFIED
    )
  }

  test("citations: none in the bundle is UNSUPPORTED; some missing is PARTIALLY_SUPPORTED") {
    val ghost = "ev-metric-record-" + "f" * 32
    assertEquals(
      verify("Alice has 8 coauthors", Vector(ghost), m("DISTINCT_COAUTHOR_COUNT", "8")).status,
      UNSUPPORTED
    )
    assertEquals(
      verify("Alice has 8 coauthors", Vector.empty, m("DISTINCT_COAUTHOR_COUNT", "8")).status,
      UNSUPPORTED
    )
    val p = verify(
      s"In $w, $a has 8 distinct coauthors.",
      Vector(metricI, ghost),
      m("DISTINCT_COAUTHOR_COUNT", "8")
    )
    assertEquals(p.status, PARTIALLY_SUPPORTED)
    assertEquals(p.missingEvidenceIds, Vector(ghost))
  }

  test(
    "vector similarity is never evidence: a metric citing only semantic context is UNSUPPORTED"
  ) {
    val v = verify(
      "Alice has 8 distinct coauthors",
      Vector(semantic.evidenceId),
      m("DISTINCT_COAUTHOR_COUNT", "8")
    )
    assertEquals(v.status, UNSUPPORTED)
    assertEquals(v.checks.map(_.outcome), Vector("SEMANTIC_ONLY"))
    val d = verify(
      ClaimRender.contextLabel(Vector(semantic.evidenceId)),
      Vector(semantic.evidenceId),
      ClaimAssertion(DESCRIPTION)
    )
    assertEquals(d.status, PARTIALLY_SUPPORTED, d.reasons.toString)
    assert(d.reasons.exists(_.contains("descriptive")))
  }

  test("a metric of another window is not verified by this window's record") {
    val v = verify(
      "Alice has 8 distinct coauthors in 1996-2009.",
      Vector(metricI),
      m("DISTINCT_COAUTHOR_COUNT", "8", "1996-2009")
    )
    assertEquals(v.status, UNSUPPORTED)
    // the point of the test: the window decides, not the text (review round 1 finding 9)
    assertEquals(v.checks.map(_.outcome), Vector("UNVERIFIED"))
  }

  test("paths: length and hops verify; a no-path claim against a found path conflicts") {
    val ok = verify(
      s"In $w, Alice Moreau and Bao Tran are connected by a coauthorship path of 2 hops: Alice Moreau to Chen Wei (3 joint publications, 2019-2021); Chen Wei to Bao Tran (2 joint publications, 2020-2022)${key("Alice Moreau" -> a, "Bao Tran" -> b, "Chen Wei" -> c)}.",
      Vector(pathI, idI),
      ClaimAssertion(IDENTITY, Some(a), value = Some("Alice Moreau")),
      ClaimAssertion(IDENTITY, Some(b), value = Some("Bao Tran")),
      ClaimAssertion(IDENTITY, Some(c), value = Some("Chen Wei")),
      ClaimAssertion(PATH_LENGTH, Some(a), Some(b), window = Some(w), value = Some("2")),
      ClaimAssertion(
        PATH_HOP,
        Some(a),
        Some(c),
        window = Some(w),
        value = Some("3"),
        yearRange = Some("2019-2021")
      ),
      ClaimAssertion(
        PATH_HOP,
        Some(c),
        Some(b),
        window = Some(w),
        value = Some("2"),
        yearRange = Some("2020-2022")
      )
    )
    assertEquals(ok.status, VERIFIED, ok.toString)
    assertEquals(
      verify(
        "x",
        Vector(pathI),
        ClaimAssertion(NO_PATH, Some(a), Some(b), window = Some(w), value = Some("6"))
      ).status,
      CONFLICTING
    )
    assertEquals(
      verify(
        "x",
        Vector(pathI),
        ClaimAssertion(PATH_HOP, Some(a), Some(b), window = Some(w), value = Some("1"))
      ).status,
      UNSUPPORTED
    )
    // the point: a hop the cited path does not hold is UNVERIFIED (review round 1 finding 9)
    assertEquals(
      verify(
        "x",
        Vector(pathI),
        ClaimAssertion(PATH_HOP, Some(a), Some(b), window = Some(w), value = Some("1"))
      ).checks.map(_.outcome),
      Vector("UNVERIFIED")
    )
    assertEquals(
      verify(
        s"In 1996-2009, no coauthorship path connects $c and $a within 6 hops.",
        Vector(noPathI),
        ClaimAssertion(NO_PATH, Some(c), Some(a), window = Some("1996-2009"), value = Some("6"))
      ).status,
      VERIFIED
    )
    assertEquals(
      verify(
        "x",
        Vector(pathI),
        ClaimAssertion(
          PATH_HOP,
          Some(a),
          Some(c),
          window = Some(w),
          value = Some("3"),
          yearRange = Some("2018-2021")
        )
      ).status,
      CONFLICTING
    )
  }

  test("digits inside identifiers are not numbers of the claim") {
    assertEquals(
      ClaimVerifier.numbers(
        "orcid:0000-0001-5024-6613 is in comp-v1:9f06ab12 and doi:10.1145/309847.310045"
      ),
      Vector.empty
    )
    assertEquals(
      ClaimVerifier.numbers("In 2010-2029, 1. Alice (8); 4.6 average"),
      Vector("2010", "2029", "1", "8", "4.6")
    )
  }

  // ---- claim-text binding (repair 01; from rag-claim-verifier/3 by rag-claim-render/1) ---------

  private val who = ClaimAssertion(IDENTITY, researcherId = Some(a), value = Some("Alice Moreau"))

  test(
    "P9-F01: words, names, identifiers and number words the verified assertions do not license make the claim UNSUPPORTED"
  ) {
    val ok = verify(
      s"In $w, Alice Moreau has 8 distinct coauthors${key("Alice Moreau" -> a)}.",
      Vector(metricI, idI),
      who,
      m("DISTINCT_COAUTHOR_COUNT", "8")
    )
    assertEquals(ok.status, VERIFIED, ok.reasons.toString)
    Vector(
      s"In $w, Alice Moreau has 8 distinct coauthors and never collaborated with Bao Tran.",
      s"In $w, Alice Moreau has 8 distinct coauthors, the most of all researchers.",
      s"In $w, Alice Moreau has 8 distinct coauthors in comm-v1:${"0" * 32}.",
      s"In $w, Alice Moreau has eight distinct coauthors.",
      s"In $w, Alice Moreau has 8 distinct coauthors and Chen Wei has 8 distinct coauthors.",
      s"In $w, Alice Moreau has 8 publications."
    ).foreach { t =>
      val v = verify(t, Vector(metricI, idI), who, m("DISTINCT_COAUTHOR_COUNT", "8"))
      assertEquals(v.status, UNSUPPORTED, t)
      assert(
        v.reasons.exists(r => r.contains("not bound") || r.contains("numbers not backed")),
        v.reasons.toString
      )
    }
    // an IDENTITY assertion licenses its name and ID only, not relation words
    assertEquals(
      verify("Alice Moreau is the strongest bridge.", Vector(idI, pathI), who).status,
      UNSUPPORTED
    )
    assertEquals(
      verify(s"Alice Moreau is researcher $a (resolution LINKED).", Vector(idI), who).status,
      VERIFIED
    )
  }

  test(
    "P9-F06, P9-F24: a claim with no assertion is removed; a descriptive claim cites semantic context and its text is the context label"
  ) {
    assertEquals(
      verify("Alice Moreau and Bao Tran have never collaborated.", Vector(pathI)).status,
      UNSUPPORTED
    )
    assertEquals(
      verify(
        "Alice works on graph neural networks.",
        Vector(pathI),
        ClaimAssertion(DESCRIPTION)
      ).status,
      UNSUPPORTED
    )
    Vector(
      "Alice Moreau and Bao Tran have never collaborated.",
      "Alice Moreau is the most connected researcher in her community.",
      "Alice Moreau has many coauthors.",
      s"Alice Moreau is $a.",
      "Alice Moreau wrote 3 papers on graphs."
    ).foreach(t =>
      assertEquals(
        verify(t, Vector(semantic.evidenceId), ClaimAssertion(DESCRIPTION)).status,
        UNSUPPORTED,
        t
      )
    )
    // free descriptive text is removed whatever its words (rag-claim-render/2, P9-F24); the context
    // label of the cited hits is the one admissible text
    assertEquals(
      verify(
        "Alice works on graph neural networks.",
        Vector(semantic.evidenceId),
        ClaimAssertion(DESCRIPTION)
      ).status,
      UNSUPPORTED
    )
    assertEquals(
      verify(
        ClaimRender.contextLabel(Vector(semantic.evidenceId)),
        Vector(semantic.evidenceId),
        ClaimAssertion(DESCRIPTION)
      ).status,
      PARTIALLY_SUPPORTED
    )
    assertEquals(
      verify(
        ClaimRender.contextLabel(Vector(semantic.evidenceId, pathI)),
        Vector(semantic.evidenceId, pathI),
        ClaimAssertion(DESCRIPTION)
      ).status,
      UNSUPPORTED
    )
    // a claim that mixes graph assertions with a DESCRIPTION is removed (rag-claim-verifier/3;
    // under /2 it was PARTIALLY_SUPPORTED with free descriptive words); descriptive text is its own
    // claim
    val mixed = verify(
      s"In $w, Alice Moreau has 8 distinct coauthors and studies graph neural networks.",
      Vector(metricI, idI, semantic.evidenceId),
      who,
      m("DISTINCT_COAUTHOR_COUNT", "8"),
      ClaimAssertion(DESCRIPTION)
    )
    assertEquals(mixed.status, UNSUPPORTED, mixed.reasons.toString)
    assert(mixed.reasons.exists(_.contains("DESCRIPTION")), mixed.reasons.toString)
    assertEquals(
      verify(
        s"In $w, Alice Moreau has 8 distinct coauthors, more than anyone.",
        Vector(metricI, idI, semantic.evidenceId),
        who,
        m("DISTINCT_COAUTHOR_COUNT", "8"),
        ClaimAssertion(DESCRIPTION)
      ).status,
      UNSUPPORTED
    )
  }

  test(
    "P9-F08: numbers inside a cited ranking's filter string are backed by the filter; other numbers are not"
  ) {
    val r = RankingFact(
      "DISTINCT_COAUTHOR_COUNT",
      w,
      Vector("topic contains 'industry 4 0 design'"),
      1,
      true,
      Vector(RankEntry(1, a, "Alice Moreau", 8.0, "LINKED")),
      Fixtures.Run
    )
    val ri = item(r)
    val b2 = bundle.copy(graphEvidence = bundle.graphEvidence :+ ri)
    def ranked(t: String) = ClaimVerifier
      .verify(
        b2,
        Vector(
          ClaimDraft(
            t,
            Vector(ri.evidenceId),
            Vector(
              ClaimAssertion(
                CANDIDATE_COUNT,
                metric = Some("DISTINCT_COAUTHOR_COUNT"),
                window = Some(w),
                value = Some("1")
              ),
              ClaimAssertion(
                RANK,
                Some(a),
                metric = Some("DISTINCT_COAUTHOR_COUNT"),
                window = Some(w),
                value = Some("1")
              ),
              ClaimAssertion(
                METRIC,
                Some(a),
                metric = Some("DISTINCT_COAUTHOR_COUNT"),
                window = Some(w),
                value = Some("8")
              ),
              who
            )
          )
        )
      )
      .head
    val t =
      s"Ranked by distinct coauthors in $w over all 1 candidate researchers (topic contains 'industry 4 0 design'): 1. Alice Moreau ($a) (8)."
    assertEquals(ranked(t).status, VERIFIED, ranked(t).reasons.toString)
    assertEquals(ranked(t.replace("design')", "design') 4")).status, UNSUPPORTED)
    assertEquals(
      ranked(t.replace("'industry 4 0 design'", "'industry 4 0 design' and 7")).status,
      UNSUPPORTED
    )
  }

  test("P9-F14: a tie statement must match the cited ranking fact") {
    val r = RankingFact(
      "BRIDGE_SCORE",
      w,
      Vector.empty,
      3,
      true,
      Vector(
        RankEntry(1, a, "Alice Moreau", 0.0, "LINKED"),
        RankEntry(2, b, "Bao Tran", 0.0, "LINKED"),
        RankEntry(3, c, "Chen Wei", 0.5, "LINKED")
      ),
      Fixtures.Run
    )
    val ri = item(r)
    val b2 = bundle.copy(graphEvidence = bundle.graphEvidence :+ ri)
    def entry(rid: String, rank: String, v: String, n: String) = Vector(
      ClaimAssertion(
        RANK,
        Some(rid),
        metric = Some("BRIDGE_SCORE"),
        window = Some(w),
        value = Some(rank)
      ),
      ClaimAssertion(
        METRIC,
        Some(rid),
        metric = Some("BRIDGE_SCORE"),
        window = Some(w),
        value = Some(v)
      ),
      ClaimAssertion(IDENTITY, Some(rid), value = Some(n))
    )
    val cc = ClaimAssertion(
      CANDIDATE_COUNT,
      metric = Some("BRIDGE_SCORE"),
      window = Some(w),
      value = Some("3")
    )
    def ranked(t: String, scope: Boolean = false) = ClaimVerifier
      .verify(
        b2,
        Vector(
          ClaimDraft(
            t,
            Vector(ri.evidenceId),
            (if (scope) Vector(cc) else Vector.empty) ++
              entry(a, "1", "0", "Alice Moreau") ++ entry(b, "2", "0", "Bao Tran")
          )
        )
      )
      .head
    val ok = ranked(
      s"Ranked by bridge score in $w over all 3 candidate researchers: positions 1 to 2 (tied at 0, listed by researcher ID): Alice Moreau ($a), Bao Tran ($b).",
      scope = true
    )
    assertEquals(ok.status, VERIFIED, ok.reasons.toString)
    // the '(continued)' form alone states no scope: not admissible (rag-claim-render/2, P9-F22)
    val alone = ranked(
      s"Ranked by bridge score in $w (continued): positions 1 to 2 (tied at 0, listed by researcher ID): Alice Moreau ($a), Bao Tran ($b)."
    )
    assertEquals(alone.status, UNSUPPORTED, alone.reasons.toString)
    assert(alone.reasons.exists(_.contains("(continued)")), alone.reasons.toString)
    assertEquals(
      ranked(
        s"Ranked by bridge score in $w (continued): positions 1 to 2 (tied at 0.5): Alice Moreau, Bao Tran."
      ).status,
      CONFLICTING
    )
    assertEquals(
      ranked(
        s"Ranked by bridge score in $w (continued): 1. Alice Moreau (0); 2. Bao Tran (0), tied."
      ).status,
      CONFLICTING
    )
  }
}
