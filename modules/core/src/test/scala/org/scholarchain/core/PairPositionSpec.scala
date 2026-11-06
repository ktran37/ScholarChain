package org.scholarchain.core

class PairPositionSpec extends munit.FunSuite {
  import Fixtures.*

  test("canonical ordering carries each author's one-based position with their ID") {
    val forward =
      CoauthorPairCandidate.canonical(A, B, W, Some(2024), 5, 4, 2, pairCandidate.provenance)
    val reverse =
      CoauthorPairCandidate.canonical(B, A, W, Some(2024), 5, 2, 4, pairCandidate.provenance)
    assertEquals(forward, reverse)
    val pair = forward.toOption.get
    assertEquals(pair.authorPositionA, 4)
    assertEquals(pair.authorPositionB, 2)
    assertEquals(
      Contracts.read[CoauthorPairCandidate](Contracts.write(pair).toOption.get),
      Right(pair)
    )
  }

  test("positions must be distinct and within the original team's one-based range") {
    Vector((0, 2), (-1, 2), (1, 0), (1, -1), (3, 2), (1, 3), (1, 1)).foreach { (a, b) =>
      val pair = pairCandidate.copy(authorPositionA = a, authorPositionB = b)
      assert(Contracts.write(pair).isLeft, s"accepted positions $a/$b")
      assert(Contracts.read[CoauthorPairCandidate](ScholarPickler.write(pair)).isLeft)
      assert(
        CoauthorPairCandidate.canonical(A, B, W, None, 2, a, b, pairCandidate.provenance).isLeft
      )
    }
  }

  test("v2 requires both positions and refuses v1 provenance") {
    val json = ujson.read(Contracts.write(pairCandidate).toOption.get)
    Vector("authorPositionA", "authorPositionB").foreach { field =>
      val missing = ujson.read(ujson.write(json))
      missing.obj.remove(field)
      assert(Contracts.read[CoauthorPairCandidate](ujson.write(missing)).isLeft)
      val nulled = ujson.read(ujson.write(json))
      nulled(field) = ujson.Null
      assert(Contracts.read[CoauthorPairCandidate](ujson.write(nulled)).isLeft)
    }
    json("provenance")("schemaVersion") = "coauthor-pair-candidate-v1"
    assert(
      Contracts
        .read[CoauthorPairCandidate](ujson.write(json))
        .left
        .toOption
        .get
        .exists(
          _.code == ViolationCode.UNSUPPORTED_SCHEMA_VERSION
        )
    )
    assertEquals(SchemaVersions.CoauthorPairCandidate.current, "coauthor-pair-candidate-v2")
  }
}
