package org.scholarchain.adversarial.er

import org.scholarchain.core.*
import org.scholarchain.hadoop.adversarial.AdvSuite

/** P5-WO-06: exact-identifier parsing against hostile Unicode, namespace confusion and chain safety
  * of the core contracts. Black box: only public `core` API.
  */
class ErIdentifierAdversarialSpec extends AdvSuite {
  import ErKit.*
  import IdentifierKind.*

  private val Orcid = "0000-0002-1825-0097"

  private def parse(k: IdentifierKind, raw: String) = ExactIdentifiers.parse(k, raw)

  // ---- Unicode / invisible / homoglyph -------------------------------------------------------------

  test("zero-width, BOM, bidi and RTL controls inside or around any identifier are refused") {
    val invisibles = Vector("\u200b", "\u200d", "\ufeff", "\u202e", "\u202a", "\u2066", "\u00ad")
    val samples = Vector(
      DOI -> "10.1234/abc",
      ORCID -> Orcid,
      OPENALEX_WORK -> "W123",
      OPENALEX_AUTHOR -> "A123",
      SEMANTIC_SCHOLAR_AUTHOR -> "12345",
      SEMANTIC_SCHOLAR_PAPER -> ("a" * 40),
      ARXIV -> "2101.00001",
      REPOSITORY_URL -> "https://github.com/a/b"
    )
    for ((k, s) <- samples; z <- invisibles; v <- Vector(z + s, s + z, s.patch(3, z, 0))) {
      val r = parse(k, v)
      assert(r.isLeft, s"$k accepted ${v.map(c => f"\\u${c.toInt}%04x").mkString}: $r")
    }
  }

  test("homoglyph and compatibility characters never canonicalise into a valid ASCII identifier") {
    // Cyrillic A (U+0410), Greek Alpha, fullwidth W, Arabic-Indic digits, fullwidth digits
    Vector("\u0410123", "\u0391123").foreach(s => assert(parse(OPENALEX_AUTHOR, s).isLeft, s))
    Vector("\uff37123", "W\u0661\u0662\u0663", "W\uff11\uff12\uff13").foreach(s =>
      assert(parse(OPENALEX_WORK, s).isLeft, s)
    )
    assert(parse(ORCID, "0000-0002-1825-009\u0667").isLeft)
    assert(parse(ORCID, "\uff10\uff10\uff10\uff10-0002-1825-0097").isLeft)
    assert(parse(SEMANTIC_SCHOLAR_AUTHOR, "\u0661\u0662\u0663").isLeft)
    assert(parse(ARXIV, "\uff12\uff11\uff10\uff11.00001").isLeft)
    // Cyrillic small a (U+0430) in the hex of an S2 paper id
    assert(parse(SEMANTIC_SCHOLAR_PAPER, "\u0430" + "a" * 39).isLeft)
    // dotted/dotless I, Kelvin sign: lower-casing must not turn a non-ASCII char into an ASCII one
    assert(parse(SEMANTIC_SCHOLAR_PAPER, "\u212a" + "a" * 39).isLeft)
    assert(scala.util.Try(parse(DOI, "10.1234/\u0130")).isSuccess)
  }

  test("DOI: a fullwidth or lookalike registrant prefix is not a DOI") {
    Vector(
      "\uff11\uff10.1234/abc",
      "10\u2024 1234/abc",
      "10.1234\u2215abc",
      "10.12\u0663\u0664/abc"
    )
      .foreach(s => assert(parse(DOI, s).isLeft, s))
  }

  test("DOI: percent-decoding is applied once only; double encoding does not equal single") {
    val once = parse(DOI, "10.1234/a%2Fb").toOption.map(_.canonical)
    val twice = parse(DOI, "10.1234/a%252Fb")
    // %25 decodes to a literal percent, which the DOI rule forbids in the suffix
    assert(once.isDefined, "a single percent-encoded DOI must parse")
    assert(twice.isLeft, s"double encoding accepted: $once vs $twice")
    // an encoded control or ZWSP must be rejected after decoding, not smuggled in
    assert(parse(DOI, "10.1234/a%E2%80%8Bb").isLeft)
    assert(parse(DOI, "10.1234/a%00b").isLeft)
    assert(parse(DOI, "10.1234/a%0Ab").isLeft)
    assert(parse(DOI, "10.1234/a%ZZb").isLeft)
  }

  test("raw is preserved byte for byte and never altered by parsing") {
    val raws = Vector(
      DOI -> "  https://DOI.org/10.1234/ABC%2fdef  ",
      ORCID -> "https://orcid.org/0000-0002-1825-0097",
      ARXIV -> "https://arxiv.org/pdf/2101.00001v3.pdf",
      OPENALEX_WORK -> "HTTPS://OpenAlex.org/W5",
      REPOSITORY_URL -> "  HTTPS://GitHub.COM/Foo/Bar.git?x=1#Y  "
    )
    raws.foreach { (k, raw) =>
      val p = parse(k, raw).fold(v => fail(s"$k $v"), identity)
      assertEquals(p.raw, raw)
      assertEquals(ExactIdentifier.validator.validate(p), Vector.empty[Violation])
    }
  }

  test(
    "repository URL: destructive normalisation is not performed; lookalike hosts stay distinct"
  ) {
    val a = parse(REPOSITORY_URL, "https://github.com/a/b").toOption.get
    val b = parse(REPOSITORY_URL, "https://github.com/a/b.git").toOption.get
    val c = parse(REPOSITORY_URL, "https://github.com/a/b/").toOption.get
    val d = parse(REPOSITORY_URL, "https://github.com/A/b").toOption.get
    assertEquals(Set(a, b, c, d).map(_.canonical).size, 4)
    assert(
      parse(REPOSITORY_URL, "https://gith\u0443b.com/a/b").map(_.canonical).forall(_ != a.canonical)
    )
    assert(parse(REPOSITORY_URL, "https://user:pw@github.com/a/b").isLeft)
    assert(parse(REPOSITORY_URL, "https://github.com@evil.com/a/b").isLeft)
    assert(parse(REPOSITORY_URL, "javascript:alert(1)").isLeft)
    assert(parse(REPOSITORY_URL, "https://github.com/a b").isLeft)
    assert(parse(REPOSITORY_URL, "https://github.com/" + "a" * 3000).isLeft)
  }

  test("ORCID: check digit enforced, lower-case x canonicalised, off-by-one digit rejected") {
    assert(parse(ORCID, "0000-0002-1825-0098").isLeft)
    assert(parse(ORCID, "0000-0002-1694-233x").map(_.canonical) == Right("0000-0002-1694-233X"))
    // the documented form is hyphenated (StableIds.canonicalOrcid; Validator: "bare ORCID iD
    // NNNN-NNNN-NNNN-NNNX"), so bare digits are refused explicitly, not accepted vacuously
    assert(parse(ORCID, "0000000218250097").isLeft, "bare digits must be refused")
    assertEquals(parse(ORCID, "0000-0002-1825-0097").map(_.canonical), Right(Orcid))
    assert(parse(ORCID, "").isLeft && parse(ORCID, null).isLeft)
  }

  test("no parse throws on hostile input for any kind") {
    val hostile = Vector(
      "",
      " ",
      "\u0000",
      "\ud800",
      "\udfff",
      "a" * 100000,
      "%",
      "%%%",
      "\n\n",
      "\ud83d\udca5" * 100
    )
    for (k <- IdentifierKind.values.toSeq; s <- hostile)
      assert(scala.util.Try(parse(k, s)).isSuccess, s"$k threw on ${s.take(10)}")
  }

  // ---- work id vs researcher id --------------------------------------------------------------------

  test("a work identifier given as a researcher identifier (and back) is refused") {
    assert(parse(OPENALEX_AUTHOR, "W123").isLeft)
    assert(parse(OPENALEX_WORK, "A123").isLeft)
    assert(parse(ORCID, "10.1234/abc").isLeft)
    assert(parse(ORCID, "doi:10.1234/abc").isLeft)
    assert(parse(DOI, Orcid).isLeft)
    assert(parse(DOI, "https://orcid.org/" + Orcid).isLeft)
    assert(parse(SEMANTIC_SCHOLAR_AUTHOR, "a" * 40).isLeft)
    assert(parse(SEMANTIC_SCHOLAR_PAPER, "12345").isLeft)
    assert(parse(ARXIV, "10.48550/arXiv.2101.00001").isLeft)
  }

  test("qualified keys of different kinds never collide even when canonicals are equal digits") {
    val s2a = parse(SEMANTIC_SCHOLAR_AUTHOR, "123").toOption.get
    val oaa = parse(OPENALEX_AUTHOR, "A123").toOption.get
    assertNotEquals(s2a.qualified, oaa.qualified)
    assertEquals(IdentifierKind.values.map(_.scheme).distinct.length, IdentifierKind.values.length)
    // namespace flags: a REPOSITORY_URL is a WORK identifier
    assertEquals(REPOSITORY_URL.namespace, IdentifierNamespace.WORK)
  }

  test("CanonicalLink: a WORK identifier can never support a RESEARCHER_IDENTITY link") {
    val w = work("10.1234/a")
    val m = mention(w, 0)
    val canonical = "orcid:" + Orcid
    val linkId = StableIds
      .canonicalLinkId(ResolutionTask.RESEARCHER_IDENTITY, canonical, m, Policy)
      .toOption
      .get
    val doi = parse(DOI, "10.1234/a").toOption.get
    val repo = parse(REPOSITORY_URL, "https://github.com/a/b").toOption.get
    val orc = parse(ORCID, Orcid).toOption.get
    def link(ids: Vector[ExactIdentifier]) = CanonicalLink(
      linkId,
      ResolutionTask.RESEARCHER_IDENTITY,
      canonical,
      m,
      Vector("dblp:x"),
      ids,
      Vector(decisionId(ResolutionTask.RESEARCHER_IDENTITY, m, mention(w, 1))),
      LinkStatus.LINKED,
      Policy,
      prov(SchemaVersions.CanonicalLink)
    )
    assertEquals(violations(link(Vector(orc))), Vector.empty[Violation])
    assert(violations(link(Vector(doi))).nonEmpty, "DOI accepted as researcher proof")
    assert(violations(link(Vector(repo))).nonEmpty, "repo URL accepted as researcher proof")
    assert(violations(link(Vector(orc, doi))).nonEmpty)
    assert(violations(link(Vector(orc, orc))).nonEmpty, "duplicate identifier accepted")
  }

  test(
    "CanonicalLink: researcher canonical id may not be a work id or a mention id; WORK link may not use ORCID"
  ) {
    val w = work("10.1234/a")
    val m = mention(w, 0)
    assert(StableIds.canonicalLinkId(ResolutionTask.RESEARCHER_IDENTITY, w, m, Policy).isLeft)
    assert(StableIds.canonicalLinkId(ResolutionTask.RESEARCHER_IDENTITY, m, m, Policy).isLeft)
    assert(StableIds.canonicalLinkId(ResolutionTask.WORK, "orcid:" + Orcid, w, Policy).isLeft)
    assert(
      StableIds.canonicalLinkId(ResolutionTask.WORK, w, m, Policy).isLeft,
      "mention as work member"
    )
  }

  test(
    "CanonicalLink: LINKED/CONFLICTED without a supporting decision, and unsorted ids, are refused"
  ) {
    val w = work("10.1234/a")
    val m = mention(w, 0)
    val canonical = "orcid:" + Orcid
    val linkId = StableIds
      .canonicalLinkId(ResolutionTask.RESEARCHER_IDENTITY, canonical, m, Policy)
      .toOption
      .get
    val d1 = decisionId(ResolutionTask.RESEARCHER_IDENTITY, m, mention(w, 1))
    val d2 = decisionId(ResolutionTask.RESEARCHER_IDENTITY, m, mention(w, 2))
    val Vector(lo, hi) = Vector(d1, d2).sorted
    def link(status: LinkStatus, ds: Vector[String], src: Vector[String] = Vector("dblp:x")) =
      CanonicalLink(
        linkId,
        ResolutionTask.RESEARCHER_IDENTITY,
        canonical,
        m,
        src,
        Vector.empty,
        ds,
        status,
        Policy,
        prov(SchemaVersions.CanonicalLink)
      )
    assert(violations(link(LinkStatus.LINKED, Vector.empty)).nonEmpty)
    assert(violations(link(LinkStatus.CONFLICTED, Vector.empty)).nonEmpty)
    assert(violations(link(LinkStatus.LINKED, Vector(hi, lo))).nonEmpty, "unsorted decisionIds")
    assert(violations(link(LinkStatus.LINKED, Vector(lo, lo))).nonEmpty, "duplicate decisionIds")
    assert(violations(link(LinkStatus.SINGLETON, Vector.empty)).isEmpty)
    assert(
      violations(link(LinkStatus.LINKED, Vector(lo, hi), Vector.empty)).nonEmpty,
      "no source record"
    )
    assert(violations(link(LinkStatus.LINKED, Vector(lo, hi), Vector("nosuchsource:x"))).nonEmpty)
    assert(violations(link(LinkStatus.LINKED, Vector(lo, hi))).isEmpty)
  }

  // ---- exact-ID conflict chain: A=B, B=C but A and C differ ---------------------------------------

  test(
    "chain: the contract cannot express a CONFLICT as REJECTED/UNRESOLVED and ids stay distinct per pair"
  ) {
    val w = work("10.1234/a")
    val Vector(a, b, c) = (0 to 2).map(mention(w, _)).toVector
    val ab = decisionId(ResolutionTask.RESEARCHER_IDENTITY, a, b)
    val bc = decisionId(ResolutionTask.RESEARCHER_IDENTITY, b, c)
    val ac = decisionId(ResolutionTask.RESEARCHER_IDENTITY, a, c)
    assertEquals(Set(ab, bc, ac).size, 3)
    // an ORCID-A / ORCID-C chain must be representable as CONFLICT with PRESENT evidence
    val (l, r) = PairOrder.canonical(a, c).toOption.get
    val conflict = ResolutionDecision(
      ac,
      ResolutionTask.RESEARCHER_IDENTITY,
      None,
      l,
      r,
      ResolutionPath.EXACT_IDENTIFIER,
      MatchOutcome.CONFLICT,
      None,
      None,
      Vector(DecisionEvidence.present("orcidExact", 0.0, Vector("dblp:x", "openalex:y"))),
      Vector("CHAIN_AUTHORITATIVE_CONFLICT"),
      Vector("CHAIN_AUTHORITATIVE_CONFLICT"),
      Policy,
      "f1",
      None,
      None,
      "2026-08-02T00:00:00Z",
      RunId,
      prov(SchemaVersions.ResolutionDecision)
    )
    assertEquals(violations(conflict), Vector.empty[Violation])
    // a CONFLICT with no PRESENT evidence is refused: the conflict must say why
    assert(violations(conflict.copy(evidence = Vector.empty)).nonEmpty)
    assert(
      violations(
        conflict.copy(evidence = Vector(DecisionEvidence.missing("orcidExact", Some("n/a"))))
      ).nonEmpty
    )
  }

  // D1 (fixed by domain-engineer): different authoritative values on one link are allowed only when CONFLICTED.
  test("CanonicalLink: two different ORCIDs refused unless CONFLICTED") {
    // Contract-level gap probe (reported as a defect if it passes): one link carrying two ORCIDs.
    val w = work("10.1234/a")
    val m = mention(w, 0)
    val canonical = "orcid:" + Orcid
    val linkId = StableIds
      .canonicalLinkId(ResolutionTask.RESEARCHER_IDENTITY, canonical, m, Policy)
      .toOption
      .get
    val o2 = parse(ORCID, "0000-0002-1694-233X").toOption.get
    val l = CanonicalLink(
      linkId,
      ResolutionTask.RESEARCHER_IDENTITY,
      canonical,
      m,
      Vector("dblp:x"),
      Vector(parse(ORCID, Orcid).toOption.get, o2),
      Vector(decisionId(ResolutionTask.RESEARCHER_IDENTITY, m, mention(w, 1))),
      LinkStatus.LINKED,
      Policy,
      prov(SchemaVersions.CanonicalLink)
    )
    assert(
      violations(l).nonEmpty,
      "two distinct authoritative ORCIDs on one LINKED link validate cleanly"
    )
    Vector(LinkStatus.SINGLETON, LinkStatus.UNRESOLVED).foreach(st =>
      assert(violations(l.copy(linkStatus = st)).nonEmpty, s"$st accepted two ORCIDs")
    )
    assertEquals(violations(l.copy(linkStatus = LinkStatus.CONFLICTED)), Vector.empty[Violation])
  }
}
