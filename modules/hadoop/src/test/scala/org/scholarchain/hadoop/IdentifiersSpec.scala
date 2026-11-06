package org.scholarchain.hadoop

import org.scholarchain.core.*

class IdentifiersSpec extends munit.FunSuite {

  test("ROR: URL, bare, upper-case and ror: forms normalise to ror:<lower>") {
    val want = Right("ror:02mhbdp94")
    assertEquals(Ror.normalize("https://ror.org/02mhbdp94"), want)
    assertEquals(Ror.normalize("http://ror.org/02mhbdp94"), want)
    assertEquals(Ror.normalize("ror.org/02mhbdp94"), want)
    assertEquals(Ror.normalize("02mhbdp94"), want)
    assertEquals(Ror.normalize("02MHBDP94"), want)
    assertEquals(Ror.normalize("  https://ROR.org/02MHBDP94 \n"), want)
    assertEquals(Ror.normalize("ror:02mhbdp94"), want)
    assert(Ror.isCanonical("ror:02mhbdp94"))
    assert(!Ror.isCanonical("https://ror.org/02mhbdp94"))
  }

  test("ROR: checksum failures, bad shape and null are refused") {
    assert(Ror.normalize("https://ror.org/02mhbdp95").isLeft) // wrong checksum
    assert(Ror.normalize("12mhbdp94").isLeft) // must start with 0
    assert(Ror.normalize("02mhbdp9").isLeft)
    assert(Ror.normalize("").isLeft)
    assert(Ror.normalize(null).isLeft)
    assert(Ror.normalize("02mhbdp94/../x").isLeft)
  }

  test("ROR samples from the OpenAlex sample normalise to ids core accepts") {
    List("https://ror.org/03szxk541", "https://ror.org/00r59k631").foreach { raw =>
      val n = Ror.normalize(raw).fold(e => fail(e), identity)
      assert(IdFormat.isInstitutionId(n), n)
    }
  }

  test("ORCID: valid, lower-case x, URL form, invalid check digit, absent") {
    assertEquals(
      Orcid.classify(Some("0000-0002-1825-0097")),
      OrcidStatus.Valid("0000-0002-1825-0097")
    )
    assertEquals(
      Orcid.classify(Some("https://orcid.org/0000-0003-1115-899x")),
      OrcidStatus.Valid("0000-0003-1115-899X")
    )
    assertEquals(
      Orcid.classify(Some("0000-0002-1825-0098")),
      OrcidStatus.Invalid("0000-0002-1825-0098")
    )
    assertEquals(Orcid.classify(Some("not an orcid")), OrcidStatus.Invalid("not an orcid"))
    assertEquals(Orcid.classify(None), OrcidStatus.Absent)
    assertEquals(Orcid.classify(Some("   ")), OrcidStatus.Absent)
  }

  test("DOI: canonical, URL, percent limit, invalid") {
    assertEquals(
      DoiResult.of("https://doi.org/10.1109/DAC18072.2020.9218559"),
      DoiResult.Ok("10.1109/dac18072.2020.9218559")
    )
    assertEquals(DoiResult.of("10.1234/a%2Fb"), DoiResult.Ok("10.1234/a/b"))
    assertEquals(DoiResult.of("10.1234/a%2525b"), DoiResult.PercentRejected("10.1234/a%2525b"))
    assertEquals(DoiResult.of("10.1234/a%zz"), DoiResult.PercentRejected("10.1234/a%zz"))
    assert(DoiResult.of("10.SYNTHETIC/x").isInstanceOf[DoiResult.Invalid])
    assert(DoiResult.of(null).isInstanceOf[DoiResult.Invalid])
    assert(DoiResult.isDoiUrl("https://doi.org/10.1/x"))
    assert(!DoiResult.isDoiUrl("https://www.wikidata.org/entity/Q1"))
  }

  test("arXiv ids from URLs") {
    assertEquals(Arxiv.fromUrl("https://arxiv.org/abs/2101.00001"), Some("2101.00001"))
    assertEquals(
      Arxiv.fromUrl("http://www.arxiv.org/abs/hep-th/9901001v2"),
      Some("hep-th/9901001v2")
    )
    assertEquals(Arxiv.fromUrl("https://arxiv.org/abs/not-an-id"), None)
    assertEquals(Arxiv.fromUrl("https://example.org/abs/2101.00001"), None)
  }

  test("exact identifier keys of a work and a mention; conflicts by scheme") {
    val prov =
      Provenance("work-v1", SourceType.OPENALEX, "v", "W1", "p", "r", TestSupport.TestRunId)
    val m = AuthorMention(
      "am-v1:00000000000000000000000000000000",
      "openalex:W1",
      0,
      "A",
      "a",
      Some("0000-0002-1825-0097"),
      Map("openalex" -> "A1"),
      None,
      prov
    )
    val w = WorkRecord(
      "doi:10.1234/x",
      SourceType.OPENALEX,
      "W1",
      "T",
      "t",
      None,
      None,
      Some("10.1234/x"),
      Some("2101.00001"),
      Vector(m),
      None,
      prov
    )
    assertEquals(
      IdentifierKeys.forWork(w),
      Vector("arxiv:2101.00001", "doi:10.1234/x", "openalex:W1")
    )
    assertEquals(
      IdentifierKeys.forMention(m),
      Vector("openalex:A1", "orcid:0000-0002-1825-0097")
    )
    assertEquals(
      IdentifierKeys.conflictingSchemes(Seq("doi:10.1/a", "orcid:1"), Seq("doi:10.1/b", "orcid:1")),
      Vector("doi")
    )
    assertEquals(
      IdentifierKeys.conflictingSchemes(Seq("doi:10.1/a"), Seq("orcid:1")),
      Vector.empty
    )
  }
}
