package org.scholarchain.core

import munit.FunSuite

import ViolationCode.*

/** WorkTopicLink and AuthorEnrichment: validation negatives, round trips, null safety. The wire
  * goldens are in `ContractWireSpec`.
  */
class NewContractsSpec extends FunSuite with TestSupport {
  import Fixtures.*

  private def hasViolation[T](vs: Vector[Violation], code: ViolationCode, path: String): Unit =
    assert(
      vs.exists(v => v.code == code && v.path.contains(path)),
      s"expected $code at '$path', got: ${vs.mkString("; ")}"
    )

  private def link(l: WorkTopicLink, code: ViolationCode, path: String): Unit = {
    hasViolation(Validator.workTopicLinkValidator.validate(l), code, path)
    assert(Contracts.write(l).isLeft)
  }

  private def author(e: AuthorEnrichment, code: ViolationCode, path: String): Unit = {
    hasViolation(Validator.authorEnrichmentValidator.validate(e), code, path)
    assert(Contracts.write(e).isLeft)
  }

  private def valid[T](v: T)(using Validator[T]): Unit =
    assertEquals(summon[Validator[T]].validate(v), Vector.empty[Violation])

  // ---- WorkTopicLink --------------------------------------------------------------------------

  test("WorkTopicLink: fixture valid, optional fields absent valid, round trip") {
    valid(workTopicLink)
    valid(workTopicLink.copy(score = None, rank = None))
    val json = okAll(Contracts.write(workTopicLink))
    assertEquals(okAll(Contracts.read[WorkTopicLink](json)), workTopicLink)
    val bare = workTopicLink.copy(score = None, rank = None)
    assertEquals(okAll(Contracts.read[WorkTopicLink](okAll(Contracts.write(bare)))), bare)
  }

  test("WorkTopicLink: score bounds are inclusive [0, 1]") {
    valid(workTopicLink.copy(score = Some(0.0)))
    valid(workTopicLink.copy(score = Some(1.0)))
    Vector(-0.0001, 1.0001, Double.NaN, Double.PositiveInfinity, Double.NegativeInfinity)
      .foreach { s =>
        val code = if (s.isNaN || s.isInfinite) INVALID_VALUE else INVALID_CONFIDENCE
        link(workTopicLink.copy(score = Some(s)), code, "score")
      }
  }

  test("WorkTopicLink: negative rank rejected, zero accepted") {
    valid(workTopicLink.copy(rank = Some(0)))
    link(workTopicLink.copy(rank = Some(-1)), INVALID_VALUE, "rank")
  }

  test("WorkTopicLink: ids must be a work id and a topic id") {
    link(workTopicLink.copy(workId = "W123"), MALFORMED_ID, "workId")
    link(workTopicLink.copy(workId = A), MALFORMED_ID, "workId")
    link(workTopicLink.copy(topicId = "T789"), MALFORMED_ID, "topicId")
    link(workTopicLink.copy(topicId = "openalex:I456"), MALFORMED_ID, "topicId")
    link(workTopicLink.copy(topicId = "openalex:W123"), MALFORMED_ID, "topicId")
    valid(workTopicLink.copy(topicId = "openalex:subfields/1708"))
  }

  test("WorkTopicLink: provenance must name work-topic-link-v1") {
    link(
      workTopicLink.copy(provenance = openAlexProv(SchemaVersions.Topic, "W123")),
      UNSUPPORTED_SCHEMA_VERSION,
      "provenance.schemaVersion"
    )
  }

  test("WorkTopicLink: nulls are reported, never thrown") {
    assertEquals(codesOf(Contracts.write(workTopicLink.copy(workId = null))), Set(MISSING_FIELD))
    assertEquals(
      codesOf(Contracts.write(workTopicLink.copy(provenance = null))),
      Set(MISSING_PROVENANCE)
    )
    val js = ujson.read(ScholarPickler.write(workTopicLink))
    js("topicId") = ujson.Null
    assertEquals(codesOf(Contracts.read[WorkTopicLink](ujson.write(js))), Set(MISSING_FIELD))
    val js2 = ujson.read(ScholarPickler.write(workTopicLink))
    js2("unknown") = 1
    assertEquals(codesOf(Contracts.read[WorkTopicLink](ujson.write(js2))), Set(MALFORMED_JSON))
  }

  // ---- AuthorEnrichment -----------------------------------------------------------------------

  test("AuthorEnrichment: fixture valid, minimal record valid, round trips") {
    valid(authorEnrichment)
    val minimal = AuthorEnrichment(
      SourceType.OPENALEX,
      "A1",
      "Name",
      provenance = openAlexProv(SchemaVersions.AuthorEnrichment, "A1")
    )
    valid(minimal)
    Vector(authorEnrichment, minimal).foreach { e =>
      assertEquals(okAll(Contracts.read[AuthorEnrichment](okAll(Contracts.write(e)))), e)
    }
  }

  test("AuthorEnrichment: OpenAlex author id must be bare A<digits>") {
    Vector("openalex:A123", "https://openalex.org/A123", "W123", "A", "a1", "").foreach { s =>
      author(
        authorEnrichment.copy(
          sourceAuthorId = s,
          provenance = openAlexProv(SchemaVersions.AuthorEnrichment, s)
        ),
        MALFORMED_ID,
        "sourceAuthorId"
      )
    }
  }

  test("AuthorEnrichment: another source only needs a non-blank author id") {
    val e = authorEnrichment.copy(
      source = SourceType.SEMANTIC_SCHOLAR,
      sourceAuthorId = "1741101",
      provenance = authorEnrichment.provenance
        .copy(sourceDataset = SourceType.SEMANTIC_SCHOLAR, sourceRecordId = "1741101")
    )
    valid(e)
    author(e.copy(sourceAuthorId = " "), INVALID_VALUE, "sourceAuthorId")
  }

  test("AuthorEnrichment: provenance must agree with source and author id") {
    author(
      authorEnrichment.copy(provenance =
        authorEnrichment.provenance.copy(sourceDataset = SourceType.DBLP)
      ),
      INCONSISTENT_RECORD,
      "provenance.sourceDataset"
    )
    author(
      authorEnrichment.copy(provenance = authorEnrichment.provenance.copy(sourceRecordId = "A999")),
      INCONSISTENT_RECORD,
      "provenance.sourceRecordId"
    )
    author(
      authorEnrichment.copy(provenance = openAlexProv(SchemaVersions.MatchDecision, "A123")),
      UNSUPPORTED_SCHEMA_VERSION,
      "provenance.schemaVersion"
    )
  }

  test("AuthorEnrichment: displayName and alternatives must not be blank") {
    author(authorEnrichment.copy(displayName = " "), INVALID_VALUE, "displayName")
    author(
      authorEnrichment.copy(nameAlternatives = Vector("ok", "")),
      INVALID_VALUE,
      "nameAlternatives[1]"
    )
  }

  test("AuthorEnrichment: orcid must be bare, canonical, with a valid check digit") {
    Vector(
      "https://orcid.org/0000-0002-1825-0097",
      "0000-0002-1825-0098",
      "0000-0002-1825-009x",
      ""
    ).foreach(o => author(authorEnrichment.copy(orcid = Some(o)), MALFORMED_ID, "orcid"))
    valid(authorEnrichment.copy(orcid = None))
  }

  test("AuthorEnrichment: institution and topic ids use the entity id formats and are distinct") {
    valid(authorEnrichment.copy(institutionIds = Vector("openalex:I456", "ror:02mhbdp94")))
    author(
      authorEnrichment.copy(institutionIds = Vector("I456")),
      MALFORMED_ID,
      "institutionIds[0]"
    )
    author(
      authorEnrichment.copy(institutionIds = Vector("https://ror.org/02mhbdp94")),
      MALFORMED_ID,
      "institutionIds[0]"
    )
    author(
      authorEnrichment.copy(institutionIds = Vector("ror:02mhbdp95")),
      MALFORMED_ID,
      "institutionIds[0]"
    )
    author(
      authorEnrichment.copy(institutionIds = Vector("openalex:T1")),
      MALFORMED_ID,
      "institutionIds[0]"
    )
    author(
      authorEnrichment.copy(institutionIds = Vector("openalex:I456", "openalex:I456")),
      INVALID_VALUE,
      "institutionIds"
    )
    author(authorEnrichment.copy(topicIds = Vector("openalex:I456")), MALFORMED_ID, "topicIds[0]")
    author(
      authorEnrichment.copy(topicIds = Vector("openalex:T789", "openalex:T789")),
      INVALID_VALUE,
      "topicIds"
    )
  }

  test("AuthorEnrichment: affiliations need valid institutions, ascending years, one entry each") {
    author(
      authorEnrichment.copy(affiliations = Vector(AuthorAffiliation("bad", Vector(2018)))),
      MALFORMED_ID,
      "affiliations[0].institutionId"
    )
    author(
      authorEnrichment.copy(affiliations =
        Vector(AuthorAffiliation("openalex:I456", Vector(2019, 2018)))
      ),
      INCONSISTENT_RECORD,
      "affiliations[0].years"
    )
    author(
      authorEnrichment.copy(affiliations =
        Vector(AuthorAffiliation("openalex:I456", Vector(2018, 2018)))
      ),
      INCONSISTENT_RECORD,
      "affiliations[0].years"
    )
    author(
      authorEnrichment.copy(affiliations = Vector(AuthorAffiliation("openalex:I456", Vector(99)))),
      INVALID_TIME_WINDOW,
      "affiliations[0].years[0]"
    )
    author(
      authorEnrichment.copy(affiliations =
        Vector(AuthorAffiliation("openalex:I456"), AuthorAffiliation("openalex:I456"))
      ),
      INVALID_VALUE,
      "affiliations"
    )
    valid(authorEnrichment.copy(affiliations = Vector(AuthorAffiliation("openalex:I456"))))
  }

  test("AuthorEnrichment: counts must not be negative") {
    author(authorEnrichment.copy(worksCount = Some(-1L)), INVALID_VALUE, "worksCount")
    author(authorEnrichment.copy(citedByCount = Some(-1L)), INVALID_VALUE, "citedByCount")
    valid(authorEnrichment.copy(worksCount = Some(0L), citedByCount = Some(0L)))
  }

  test("AuthorEnrichment: nulls are reported, never thrown") {
    assertEquals(codesOf(Contracts.write(authorEnrichment.copy(source = null))), Set(MISSING_FIELD))
    assertEquals(
      codesOf(Contracts.write(authorEnrichment.copy(nameAlternatives = null))),
      Set(MISSING_FIELD)
    )
    assertEquals(
      codesOf(Contracts.write(authorEnrichment.copy(affiliations = Vector(null)))),
      Set(MISSING_FIELD)
    )
    assertEquals(
      codesOf(Contracts.write(authorEnrichment.copy(provenance = null))),
      Set(MISSING_PROVENANCE)
    )
    Vector("displayName", "institutionIds", "affiliations", "source").foreach { f =>
      val js = ujson.read(ScholarPickler.write(authorEnrichment))
      js(f) = ujson.Null
      assert(Contracts.read[AuthorEnrichment](ujson.write(js)).isLeft, s"null $f accepted")
    }
    val js = ujson.read(ScholarPickler.write(authorEnrichment))
    js("worksCount") = ujson.Null
    assertEquals(okAll(Contracts.read[AuthorEnrichment](ujson.write(js))).worksCount, None)
  }
}
