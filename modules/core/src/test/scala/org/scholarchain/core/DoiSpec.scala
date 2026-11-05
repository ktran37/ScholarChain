package org.scholarchain.core

import munit.FunSuite

import ViolationCode.*

/** The one DOI canonicalizer: strip a doi.org URL prefix, percent-decode once, lower-case with
  * `Locale.ROOT`, and require the shape `10.<4-9 digits>/<non-blank suffix without whitespace>`.
  */
class DoiSpec extends FunSuite with TestSupport {

  test("canonical form is the bare, decoded, lower-case DOI") {
    assertEquals(ok(Doi.canonical("10.1234/EXAMPLE")), "10.1234/example")
    assertEquals(ok(Doi.canonical("10.1002/%28SICI%29")), "10.1002/(sici)")
    assertEquals(ok(Doi.canonical("https://doi.org/10.1234/Ex")), "10.1234/ex")
    assertEquals(ok(Doi.canonical("http://doi.org/10.1234/Ex")), "10.1234/ex")
    assertEquals(ok(Doi.canonical("https://dx.doi.org/10.1234/Ex")), "10.1234/ex")
    assertEquals(ok(Doi.canonical("http://dx.doi.org/10.1234/Ex")), "10.1234/ex")
    assertEquals(ok(Doi.canonical(" \tHTTPS://DX.DOI.ORG/10.1234/Ex\n")), "10.1234/ex")
  }

  test("decoding happens once, and a DOI that still contains % afterwards is rejected") {
    assertEquals(ok(Doi.canonical("10.1234/a%2Cb")), "10.1234/a,b")
    assertEquals(codeOf(Doi.canonical("10.1234/a%25b")), MALFORMED_ID)
    assertEquals(codeOf(Doi.canonical("10.1234/%2541")), MALFORMED_ID)
  }

  test("registrant length boundaries: 4 and 9 digits accepted, 3 and 10 rejected") {
    assertEquals(ok(Doi.canonical("10.1234/x")), "10.1234/x")
    assertEquals(ok(Doi.canonical("10.123456789/x")), "10.123456789/x")
    assertEquals(codeOf(Doi.canonical("10.123/x")), MALFORMED_ID)
    assertEquals(codeOf(Doi.canonical("10.1234567890/x")), MALFORMED_ID)
  }

  test("other malformed DOIs are rejected") {
    Seq(
      "",
      " ",
      "x",
      "10.1234",
      "10.1234/",
      "11.1234/x",
      "10.1234/a b",
      "10.1234/a%20b",
      "10.1234/%zz",
      "10.1234/%f",
      "10.1234/%ff",
      "10.1234/a%25b",
      "https://example.org/10.1234/x",
      // The `doi:` prefix is stripped once, and only that prefix.
      "doi:",
      "DOI:",
      "doi:doi:10.1234/x",
      "doi:https://doi.org/10.1234/x",
      "doi: 10.1234/x",
      "doi:11.1234/x",
      "doi:10.1234/",
      "doi:10.1234/a%25b"
    ).foreach(d => assertEquals(codeOf(Doi.canonical(d)), MALFORMED_ID, d))
    assertEquals(codeOf(Doi.canonical(null)), MALFORMED_ID)
  }

  // Real OpenAlex form: datasets/samples/openalex/openalex-works-sample.jsonl line 1,
  // locations[0].id (and primary_location.id) is the string below.
  private val RealDoi = "10.1145/337292.337434"

  test("a leading doi: prefix, in any case and after trimming, is stripped (decision D1)") {
    Seq(
      "doi:10.1145/337292.337434",
      "DOI:10.1145/337292.337434",
      "Doi:10.1145/337292.337434",
      "  doi:10.1145/337292.337434\n",
      "doi:10.1145/337292.337434".toUpperCase
    ).foreach(raw => assertEquals(ok(Doi.canonical(raw)), RealDoi, raw))
    assertEquals(ok(Doi.canonical("doi:10.1002/%28SICI%291097")), "10.1002/(sici)1097")
  }

  test("every accepted spelling of one DOI canonicalizes to the same bare DOI") {
    val spellings = Seq(
      RealDoi,
      s"doi:$RealDoi",
      s"DOI:$RealDoi",
      s"https://doi.org/$RealDoi",
      s"http://dx.doi.org/$RealDoi",
      RealDoi.toUpperCase
    )
    assertEquals(spellings.map(s => ok(Doi.canonical(s))).distinct, Seq(RealDoi))
  }

  test("isCanonical accepts only the canonical form") {
    assert(Doi.isCanonical("10.1234/example"))
    assert(Doi.isCanonical("10.1002/(sici)1097"))
    assert(!Doi.isCanonical("10.1234/EXAMPLE"))
    assert(!Doi.isCanonical("https://doi.org/10.1234/example"))
    assert(!Doi.isCanonical("10.1002/%28sici%29"))
    assert(!Doi.isCanonical("doi:10.1234/example"))
    assert(!Doi.isCanonical("DOI:10.1234/example"))
    assert(!Doi.isCanonical(""))
    assert(!Doi.isCanonical(null))
  }

  test("canonicalization is idempotent") {
    val once = ok(Doi.canonical("HTTPS://doi.org/10.1002/%28SICI%29X"))
    assertEquals(Doi.canonical(once), Right(once))
  }
}
