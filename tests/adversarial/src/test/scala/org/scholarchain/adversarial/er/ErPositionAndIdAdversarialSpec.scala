package org.scholarchain.adversarial.er

import org.scholarchain.core.*
import org.scholarchain.hadoop.adversarial.AdvSuite

/** P5-WO-06: H3 (one-based positions vs zero-based ordinals), H4 (pair schema v1), H5 (cross-source
  * mention-ID collisions), Unicode in work-ID inputs and determinism of the stable IDs.
  */
class ErPositionAndIdAdversarialSpec extends AdvSuite {
  import ErKit.*

  // ---- H3 ----------------------------------------------------------------------------------------

  test("H3: ordinal <-> position round trip over the whole valid range and its edges") {
    Vector(0, 1, 2, 9, 1000, Int.MaxValue - 1).foreach { o =>
      val p = AuthorPosition.fromOrdinal(o).fold(v => fail(v.toString), identity)
      assertEquals(p, o + 1)
      assertEquals(AuthorPosition.toOrdinal(p), Right(o))
    }
    Vector(-1, Int.MinValue, Int.MaxValue).foreach(o =>
      assert(AuthorPosition.fromOrdinal(o).isLeft, s"$o")
    )
    Vector(0, -1, Int.MinValue).foreach(p => assert(AuthorPosition.toOrdinal(p).isLeft, s"$p"))
    assertEquals(AuthorPosition.toOrdinal(Int.MaxValue), Right(Int.MaxValue - 1))
  }

  test(
    "H3: a raw ordinal compared with a position is off by one, and the helpers never return equal numbers"
  ) {
    (0 to 50).foreach { o =>
      assertNotEquals(AuthorPosition.fromOrdinal(o).toOption.get, o)
    }
  }

  test("H3: mentionId is keyed by the ORDINAL; the position-based id differs for every author") {
    val w = work("10.1234/a")
    (0 to 20).foreach { o =>
      val byOrdinal = mention(w, o)
      val position = AuthorPosition.fromOrdinal(o).toOption.get
      assertNotEquals(
        byOrdinal,
        mention(w, position),
        s"ordinal $o collides with its own position id"
      )
    }
    assert(StableIds.mentionId(w, -1).isLeft)
  }

  // ---- H4 ----------------------------------------------------------------------------------------

  test("H4: pair schema v1 is refused for every v1/v0/undocumented schema label; v2 is current") {
    assertEquals(SchemaVersions.CoauthorPairCandidate.current, "coauthor-pair-candidate-v2")
    Vector(
      "coauthor-pair-candidate-v1",
      "coauthor-pair-candidate-v0",
      "coauthor-pair-candidate-v3",
      "COAUTHOR-PAIR-CANDIDATE-V2",
      "coauthor-pair-candidate-v2 ",
      "",
      "v1"
    ).foreach { s =>
      val expectOk = false
      assertEquals(
        SchemaVersions.CoauthorPairCandidate.supports(s),
        expectOk,
        s"schema '$s' supported"
      )
    }
    assert(SchemaVersions.CoauthorPairCandidate.supports("coauthor-pair-candidate-v2"))
  }

  test(
    "H4: a v1 pair document cannot be smuggled in by dropping positions or editing the provenance label"
  ) {
    val w = work("10.1234/a")
    val a = StableIds.orcidId("0000-0002-1825-0097").toOption.get
    val b = StableIds.orcidId("0000-0002-1694-233X").toOption.get
    val p = prov(SchemaVersions.CoauthorPairCandidate)
    val pair = CoauthorPairCandidate
      .canonical(a, b, w, Some(2024), 3, 1, 3, p)
      .fold(v => fail(v.toString), identity)
    val json = ujson.read(Contracts.write(pair).fold(v => fail(v.toString), identity))
    json("provenance")("schemaVersion") = "coauthor-pair-candidate-v1"
    assert(Contracts.read[CoauthorPairCandidate](ujson.write(json)).isLeft)
    val j2 = ujson.read(Contracts.write(pair).fold(v => fail(v.toString), identity))
    j2.obj.remove("authorPositionA")
    assert(Contracts.read[CoauthorPairCandidate](ujson.write(j2)).isLeft)
    // zero-based positions (the H3 mistake, applied to a pair) are refused
    assert(CoauthorPairCandidate.canonical(a, b, w, None, 3, 0, 2, p).isLeft)
    assert(CoauthorPairCandidate.canonical(a, b, w, None, 3, 1, 4, p).isLeft)
  }

  // ---- H5: cross-source mention-ID collisions ------------------------------------------------------

  test(
    "H5: the same ordinal in two different works never collides; case/URL spellings of a DOI do not fork"
  ) {
    val w1 = work("10.1234/a")
    val w2 = work("10.1234/b")
    assertNotEquals(mention(w1, 0), mention(w2, 0))
    assertEquals(work("https://doi.org/10.1234/A"), w1)
    assertEquals(work("DOI:10.1234/a"), w1)
    assertEquals(mention(work("https://dx.doi.org/10.1234/A"), 3), mention(w1, 3))
  }

  test(
    "H5: source-qualified work ids from different sources with the same local key are distinct"
  ) {
    val ids = Vector("dblp", "crossref", "openalex-x", "s2orc").map(ns =>
      StableIds.workId(ns, "journals/x/Y21").fold(v => fail(v.toString), identity)
    )
    assertEquals(ids.distinct.size, ids.size)
    assertEquals(ids.map(mention(_, 0)).distinct.size, ids.size)
  }

  test(
    "H5: workId separator games: namespace/value boundary and percent-encoding cannot forge another id"
  ) {
    val a = StableIds.workId("dblp", "a:b").toOption
    val b = StableIds.workId("dblp-a", "b").toOption
    assert(a.isDefined && b.isDefined && a != b)
    assert(
      StableIds.workId("dblp", "x/y").toOption != StableIds.workId("dblp", "x%2Fy").toOption,
      "encoded and literal slash must not alias"
    )
    assert(StableIds.workId("DBLP", "x").isLeft, "upper-case namespace")
    assert(StableIds.workId("dblp", "  ").isLeft)
    assert(StableIds.workId(null, "x").isLeft)
    assert(StableIds.workId("dblp", null).isLeft)
  }

  test("H5: hash32 framing: part boundaries are length-prefixed so concatenation cannot collide") {
    assertNotEquals(Hashing.hash32("t", "ab", "c"), Hashing.hash32("t", "a", "bc"))
    assertNotEquals(Hashing.hash32("t", "a", ""), Hashing.hash32("t", "a"))
    assertNotEquals(Hashing.hash32("t", "a\u0000b"), Hashing.hash32("t", "a", "b"))
    assertNotEquals(Hashing.hash32("t1", "x"), Hashing.hash32("t", "1x"))
  }

  test(
    "H5: a shared work id with the same position is NOT identity: distinct mentions stay distinct per source"
  ) {
    // two sources describe the same work (DOI) -> same work id -> same mention id per ordinal.
    // That is shared-work evidence only; the mention id by itself must not equal a researcher id.
    val m = mention(work("10.1234/a"), 0)
    assert(!IdFormat.isResearcherId(m))
    assert(ResolutionTask.RESEARCHER_IDENTITY.isValidEndpoint(m))
    assert(!ResolutionTask.RESEARCHER_IDENTITY.isValidCanonicalId(m))
    assert(!ResolutionTask.WORK.isValidEndpoint(m))
  }

  // ---- Unicode / CJK in name-bearing identifiers ---------------------------------------------------

  test(
    "Unicode: DOI case-folding is locale independent and NFC/NFD forms of a non-ASCII suffix are not silently merged"
  ) {
    val nfc = "10.1234/caf\u00e9"
    val nfd = "10.1234/cafe\u0301"
    val a = Doi.canonical(nfc)
    val b = Doi.canonical(nfd)
    assert(a.isRight && b.isRight)
    // The DOI rule only lower-cases; NFC/NFD are different strings. Exact IDs are exact: a merge of the
    // two spellings here would be an undocumented normalisation. Record the actual behaviour.
    assertNotEquals(a, b)
    val saved = java.util.Locale.getDefault
    try {
      java.util.Locale.setDefault(java.util.Locale.forLanguageTag("tr-TR"))
      assertEquals(Doi.canonical("10.1234/TITLE"), Right("10.1234/title"))
      assertEquals(
        ExactIdentifiers
          .parse(IdentifierKind.SEMANTIC_SCHOLAR_PAPER, "ABCDEF" + "0" * 34)
          .map(_.canonical),
        Right("abcdef" + "0" * 34)
      )
    } finally java.util.Locale.setDefault(saved)
  }

  test(
    "Unicode: CJK, emoji and mixed-script text in an ID source value is encoded losslessly and deterministically"
  ) {
    val vals = Vector(
      "\u5f20\u4f1f",
      "\u5f35\u5049",
      "\u30c8\u30e8\u30bf",
      "\ud55c\uae00",
      "\u0645\u062d\u0645\u062f",
      "J\u00fcrgen",
      "a\u200bb"
    )
    val ids = vals.map(v => StableIds.workId("dblp", v))
    ids.zip(vals).foreach { (r, v) =>
      if (v.contains("\u200b")) () // may be refused or encoded; must not throw
      else assert(r.isRight, s"$v refused: $r")
    }
    val good = ids.collect { case Right(x) => x }
    assertEquals(good.distinct.size, good.size, "distinct CJK values collapsed")
    assertEquals(vals.map(v => StableIds.workId("dblp", v)), ids, "non-deterministic")
    good.foreach(g => assert(IdFormat.isWorkId(g), g))
  }

  test(
    "Unicode: simplified vs traditional and NFKC-equivalent fullwidth forms are different work ids (no hidden folding)"
  ) {
    assertNotEquals(
      StableIds.workId("dblp", "\u5f20\u4f1f"),
      StableIds.workId("dblp", "\u5f35\u5049")
    )
    assertNotEquals(StableIds.workId("dblp", "ABC"), StableIds.workId("dblp", "\uff21\uff22\uff23"))
  }

  // ---- determinism / order independence -----------------------------------------------------------

  test("determinism: ids are pure functions; a shuffled batch yields the same sorted id set") {
    val ws = (1 to 40).map(i => work(s"10.1234/p$i")).toVector
    val ms = ws.flatMap(w => (0 to 3).map(mention(w, _)))
    val rnd = new scala.util.Random(42)
    val shuffled = rnd.shuffle(ws).flatMap(w => rnd.shuffle((0 to 3).toVector).map(mention(w, _)))
    assertEquals(shuffled.sorted, ms.sorted)
    val pairs1 =
      for (a <- ms.take(30); b <- ms.take(30) if a != b)
        yield decisionId(ResolutionTask.RESEARCHER_IDENTITY, a, b)
    val pairs2 =
      for (b <- ms.take(30).reverse; a <- ms.take(30).reverse if a != b)
        yield decisionId(ResolutionTask.RESEARCHER_IDENTITY, b, a)
    assertEquals(pairs1.toSet, pairs2.toSet)
    // (a,b) and (b,a) collapse: 30*29 ordered -> 435 unordered
    assertEquals(pairs1.toSet.size, 30 * 29 / 2)
  }

  test("determinism: ResolutionDecision serialisation is byte-stable across repeated writes") {
    val d = probabilistic(0.9, MatchOutcome.ACCEPTED)
    val outs = (1 to 5).map(_ => Contracts.write(d))
    assertEquals(outs.distinct.size, 1)
  }

  test(
    "overflow: a 5000-entry evidence list is rejected with EVIDENCE_LIMIT_EXCEEDED at evidence, not truncated, and a 1 MB reason code is written without throwing"
  ) {
    val d = probabilistic(0.9, MatchOutcome.ACCEPTED)
    val big = (1 to 5000).map(i => DecisionEvidence.present(s"f$i", 0.5, Vector("dblp:x"))).toVector
    val r = scala.util.Try(ResolutionDecision.validator.validate(d.copy(evidence = big)))
    assert(r.isSuccess, s"validator threw: $r")
    val limit = r.get.filter(_.code == ViolationCode.EVIDENCE_LIMIT_EXCEEDED)
    assertEquals(limit.map(_.path), Vector("evidence"), r.get.toString)
    assert(limit.head.message.contains("holds 5000 entries"), limit.head.message)
    assert(limit.head.message.contains("rejected, not truncated"), limit.head.message)
    // the record is unchanged: the 5000 entries are still there, nothing was cut to the bound
    assertEquals(big.size, 5000)
    assertEquals(d.copy(evidence = big).evidence.size, 5000)
    val long = d.copy(reasonCodes = Vector("x" * 1000000))
    assert(scala.util.Try(Contracts.write(long)).isSuccess)
  }

  test("evidence bound: exactly 64 entries validate, 65 is rejected with EVIDENCE_LIMIT_EXCEEDED") {
    val d = probabilistic(0.9, MatchOutcome.ACCEPTED)
    def ev(n: Int) =
      (1 to n).map(i => DecisionEvidence.present(s"f$i", 0.5, Vector("dblp:x"))).toVector
    assertEquals(ResolutionDecision.DefaultMaxEvidence, 64)
    val at64 = ResolutionDecision.validator.validate(d.copy(evidence = ev(64)))
    assertEquals(at64, Vector.empty[Violation], at64.toString)
    val at65 = ResolutionDecision.validator.validate(d.copy(evidence = ev(65)))
    assertEquals(at65.map(_.code), Vector(ViolationCode.EVIDENCE_LIMIT_EXCEEDED), at65.toString)
    assertEquals(at65.map(_.path), Vector("evidence"), at65.toString)
  }
}
