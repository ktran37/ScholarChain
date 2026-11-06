package org.scholarchain.core

import munit.FunSuite

import ViolationCode.*

/** The MatchCandidate contract: ID, ordering, canonical factory, validation negatives, and read and
  * write through `Contracts`. The wire golden is in `ContractWireSpec`.
  */
class MatchCandidateSpec extends FunSuite with TestSupport {
  import Fixtures.*

  private val Kind = MatchCandidateKind.RESEARCHER_MENTION
  private val W2 = "doi:10.1234/example"

  private def jsonOf(c: MatchCandidate): ujson.Value = ujson.read(ScholarPickler.write(c))

  private def readCodes(js: ujson.Value): Set[ViolationCode] =
    codesOf(Contracts.read[MatchCandidate](ujson.write(js)))

  private def writeCodes(c: MatchCandidate): Set[ViolationCode] =
    codesOf(Contracts.write(c))

  private def rejects(c: MatchCandidate, code: ViolationCode, path: String): Unit = {
    val vs = Validator.candidateValidator.validate(c)
    assert(
      vs.exists(v => v.code == code && v.path.contains(path)),
      s"expected $code at '$path', got: ${vs.mkString("; ")}"
    )
    assert(Contracts.write(c).isLeft)
  }

  // ---- stable ID ------------------------------------------------------------------------------

  test("match candidate ID is a golden hash, deterministic, and independent of argument order") {
    val id = ok(StableIds.matchCandidateId(Kind, M1, M0, "NAME_INITIALS"))
    assertEquals(id, MatchCandidateId)
    assertEquals(ok(StableIds.matchCandidateId(Kind, M0, M1, "NAME_INITIALS")), id)
    assertEquals(ok(StableIds.matchCandidateId(Kind, M1, M0, "NAME_INITIALS")), id)
    assert(IdFormat.isMatchCandidateId(id))
  }

  test("match candidate ID for works is a golden hash (independently computed)") {
    // doi:... sorts after dblp:..., so the canonical order is (W, W2).
    assertEquals(
      ok(StableIds.matchCandidateId(MatchCandidateKind.WORK, W2, W, "DOI_EXACT")),
      "mc-v1:73c8f46adc8b2e3db44d5ead8f9f6e69"
    )
  }

  test("match candidate ID depends on kind and block type") {
    val base = ok(StableIds.matchCandidateId(MatchCandidateKind.WORK, W, W2, "DOI_EXACT"))
    assertNotEquals(
      ok(StableIds.matchCandidateId(MatchCandidateKind.WORK, W, W2, "TITLE_YEAR")),
      base
    )
    assertNotEquals(
      ok(StableIds.matchCandidateId(Kind, M0, M1, "DOI_EXACT")),
      ok(StableIds.matchCandidateId(Kind, M0, M1, "TITLE_YEAR"))
    )
  }

  test("match candidate ID rejects bad IDs of the kind, a self pair, and a bad block type") {
    assertEquals(codeOf(StableIds.matchCandidateId(Kind, W, M0, "X")), MALFORMED_ID)
    assertEquals(
      codeOf(StableIds.matchCandidateId(MatchCandidateKind.WORK, M0, M1, "X")),
      MALFORMED_ID
    )
    assertEquals(codeOf(StableIds.matchCandidateId(Kind, M0, M0, "X")), INVALID_PAIR_ORDER)
    assertEquals(codeOf(StableIds.matchCandidateId(Kind, M0, M1, "bad type")), MALFORMED_ID)
    assertEquals(codeOf(StableIds.matchCandidateId(Kind, M0, M1, null)), MALFORMED_ID)
    assertEquals(codeOf(StableIds.matchCandidateId(null, M0, M1, "X")), MALFORMED_ID)
    assertEquals(codeOf(StableIds.matchCandidateId(Kind, null, M1, "X")), MALFORMED_ID)
  }

  test("a match candidate ID is not a work, researcher, or mention ID") {
    assert(!IdFormat.isWorkId(MatchCandidateId))
    assert(!IdFormat.isResearcherId(MatchCandidateId))
    assert(!IdFormat.isMentionId(MatchCandidateId))
    assert(!IdFormat.isMatchCandidateId(M0))
    assert(!IdFormat.isMatchCandidateId(null))
  }

  // ---- canonical ------------------------------------------------------------------------------

  test("canonical orders the pair and computes the ID for both argument orders") {
    def build(x: String, y: String) =
      ok(
        MatchCandidate.canonical(
          Kind,
          x,
          y,
          matchCandidate.blockKey,
          matchCandidate.blockType,
          matchCandidate.blockSize,
          matchCandidate.features,
          matchCandidate.featureVersion,
          matchCandidate.provenance
        )
      )
    assertEquals(build(M0, M1), matchCandidate)
    assertEquals(build(M1, M0), matchCandidate)
  }

  test("canonical returns a Left for a self pair and malformed IDs instead of throwing") {
    def build(kind: MatchCandidateKind, x: String, y: String) =
      MatchCandidate.canonical(
        kind,
        x,
        y,
        "k",
        "NAME_INITIALS",
        2,
        Map.empty,
        "f-v1",
        derivedProv(SchemaVersions.MatchCandidate)
      )
    assertEquals(codeOf(build(Kind, M0, M0)), INVALID_PAIR_ORDER)
    assertEquals(codeOf(build(Kind, "x", M0)), MALFORMED_ID)
    assertEquals(codeOf(build(MatchCandidateKind.WORK, M0, M1)), MALFORMED_ID)
  }

  // ---- constructor ----------------------------------------------------------------------------

  test("the constructor throws on a reversed pair and a self pair") {
    val rev = intercept[ContractViolationException](
      matchCandidate.copy(leftId = M0, rightId = M1)
    )
    assertEquals(rev.violations.map(_.code), Vector(INVALID_PAIR_ORDER))
    val self = intercept[ContractViolationException](matchCandidate.copy(rightId = M1))
    assertEquals(self.violations.map(_.code), Vector(INVALID_PAIR_ORDER))
  }

  // ---- read and write -------------------------------------------------------------------------

  test("round trip through Contracts keeps the record") {
    val json = okAll(Contracts.write(matchCandidate))
    assertEquals(okAll(Contracts.read[MatchCandidate](json)), matchCandidate)
  }

  test("a WORK candidate round trips") {
    val c = ok(
      MatchCandidate.canonical(
        MatchCandidateKind.WORK,
        W2,
        W,
        "10.1234/example",
        "DOI_EXACT",
        2,
        Map.empty,
        "features-v1",
        derivedProv(SchemaVersions.MatchCandidate, "blocking/2")
      )
    )
    assertEquals(c.leftId, W)
    assertEquals(okAll(Contracts.read[MatchCandidate](okAll(Contracts.write(c)))), c)
  }

  test("a reversed pair in JSON is rejected on read with INVALID_PAIR_ORDER") {
    val js = jsonOf(matchCandidate)
    js("leftId") = M0
    js("rightId") = M1
    assertEquals(readCodes(js), Set(INVALID_PAIR_ORDER))
  }

  test("a self pair in JSON is rejected on read") {
    val js = jsonOf(matchCandidate)
    js("rightId") = M1
    assertEquals(readCodes(js), Set(INVALID_PAIR_ORDER))
  }

  test("a null reference field in JSON is rejected on read, never a throw") {
    Vector(
      "candidateId",
      "kind",
      "leftId",
      "rightId",
      "blockKey",
      "blockType",
      "features",
      "featureVersion",
      "provenance"
    ).foreach { f =>
      val js = jsonOf(matchCandidate)
      js(f) = ujson.Null
      assert(Contracts.read[MatchCandidate](ujson.write(js)).isLeft, s"null $f was accepted")
    }
    val js = jsonOf(matchCandidate)
    js("leftId") = ujson.Null
    assertEquals(readCodes(js), Set(MISSING_FIELD))
    val p = jsonOf(matchCandidate)
    p("provenance") = ujson.Null
    assertEquals(readCodes(p), Set(MISSING_PROVENANCE))
  }

  test("a null blockSize is refused on read") {
    val js = jsonOf(matchCandidate)
    js("blockSize") = ujson.Null
    assert(Contracts.read[MatchCandidate](ujson.write(js)).isLeft)
  }

  test("an unknown kind is rejected on read") {
    val js = jsonOf(matchCandidate)
    js("kind") = "PERSON"
    assertEquals(readCodes(js), Set(UNKNOWN_ENUM_VALUE))
  }

  test("null reference fields on a built record are rejected on write, never a throw") {
    assertEquals(writeCodes(matchCandidate.copy(blockKey = null)), Set(MISSING_FIELD))
    assertEquals(writeCodes(matchCandidate.copy(kind = null)), Set(MISSING_FIELD))
    assertEquals(writeCodes(matchCandidate.copy(leftId = null)), Set(MISSING_FIELD))
    assertEquals(writeCodes(matchCandidate.copy(features = null)), Set(MISSING_FIELD))
    assertEquals(writeCodes(matchCandidate.copy(provenance = null)), Set(MISSING_PROVENANCE))
  }

  // ---- validation negatives -------------------------------------------------------------------

  test("the fixture is valid") {
    assertEquals(Validator.candidateValidator.validate(matchCandidate), Vector.empty[Violation])
  }

  test("a malformed candidateId, or one that is not the hash of the fields, is rejected") {
    rejects(matchCandidate.copy(candidateId = "mc"), MALFORMED_ID, "candidateId")
    rejects(
      matchCandidate.copy(candidateId = "mc-v1:00000000000000000000000000000000"),
      MALFORMED_ID,
      "candidateId"
    )
    rejects(matchCandidate.copy(blockType = "TITLE_YEAR"), MALFORMED_ID, "candidateId")
  }

  test("an ID that is not of the declared kind is rejected") {
    rejects(matchCandidate.copy(kind = MatchCandidateKind.WORK), MALFORMED_ID, "leftId")
    rejects(matchCandidate.copy(leftId = "a"), MALFORMED_ID, "leftId")
    rejects(matchCandidate.copy(rightId = W), MALFORMED_ID, "rightId")
  }

  test("a block size below 2 is rejected") {
    rejects(matchCandidate.copy(blockSize = 1), INVALID_VALUE, "blockSize")
    rejects(matchCandidate.copy(blockSize = 0), INVALID_VALUE, "blockSize")
    rejects(matchCandidate.copy(blockSize = -3), INVALID_VALUE, "blockSize")
  }

  test("an empty, blank, or oversized blockKey is rejected") {
    rejects(matchCandidate.copy(blockKey = ""), INVALID_VALUE, "blockKey")
    rejects(matchCandidate.copy(blockKey = "  "), INVALID_VALUE, "blockKey")
    rejects(matchCandidate.copy(blockKey = "k" * 513), INVALID_VALUE, "blockKey")
    assertEquals(
      Validator.candidateValidator.validate(matchCandidate.copy(blockKey = "k" * 512)),
      Vector.empty[Violation]
    )
  }

  test("an empty or out-of-charset blockType is rejected") {
    Vector("", "name_initials", "NAME INITIALS", "1X", "X-Y", "A" * 65).foreach { t =>
      rejects(matchCandidate.copy(blockType = t), INVALID_VALUE, "blockType")
    }
    Vector("DOI_EXACT", "TITLE_YEAR", "A", "A" * 64).foreach(t =>
      assert(MatchCandidate.isValidBlockType(t), t)
    )
  }

  test("a non-finite feature, or a blank feature name, is rejected") {
    rejects(
      matchCandidate.copy(features = Map("a" -> Double.NaN)),
      INVALID_VALUE,
      "features.a"
    )
    rejects(
      matchCandidate.copy(features = Map("a" -> Double.PositiveInfinity)),
      INVALID_VALUE,
      "features.a"
    )
    rejects(
      matchCandidate.copy(features = Map("a" -> Double.NegativeInfinity)),
      INVALID_VALUE,
      "features.a"
    )
    rejects(matchCandidate.copy(features = Map(" " -> 1.0)), INVALID_VALUE, "features")
  }

  test("an empty feature map is valid, and a blank featureVersion is rejected") {
    assertEquals(
      Validator.candidateValidator.validate(matchCandidate.copy(features = Map.empty)),
      Vector.empty[Violation]
    )
    rejects(matchCandidate.copy(featureVersion = ""), INVALID_VALUE, "featureVersion")
  }

  test("provenance must name match-candidate-v1") {
    rejects(
      matchCandidate.copy(provenance = derivedProv(SchemaVersions.MatchDecision)),
      UNSUPPORTED_SCHEMA_VERSION,
      "provenance.schemaVersion"
    )
  }

  test("a feature value is written deterministically: keys ascending") {
    val c = matchCandidate.copy(features = Map("z" -> 1.0, "a" -> 0.25))
    assert(okAll(Contracts.write(c)).contains("\"features\":{\"a\":0.25,\"z\":1}"))
  }
}
