package org.scholarchain.core

class AuthorPositionSpec extends munit.FunSuite {
  import Fixtures.*

  test("fromOrdinal and toOrdinal round trip") {
    (0 to 50).foreach { k =>
      assertEquals(AuthorPosition.fromOrdinal(k), Right(k + 1))
      assertEquals(AuthorPosition.fromOrdinal(k).flatMap(AuthorPosition.toOrdinal), Right(k))
    }
    assertEquals(AuthorPosition.toOrdinal(1), Right(0))
  }

  test("negative ordinals and positions below one are rejected") {
    Vector(-1, Int.MinValue, Int.MaxValue).foreach { k =>
      assertEquals(
        AuthorPosition.fromOrdinal(k).left.map(v => (v.code, v.path)),
        Left((ViolationCode.INVALID_VALUE, "ordinal"))
      )
    }
    Vector(0, -1, Int.MinValue).foreach { p =>
      assertEquals(
        AuthorPosition.toOrdinal(p).left.map(v => (v.code, v.path)),
        Left((ViolationCode.INVALID_VALUE, "position"))
      )
    }
  }

  test("pair positions derived from mention ordinals validate; raw ordinals do not") {
    val teamSize = 2
    assertEquals(mention1.ordinal, teamSize - 1)
    val authorship1 = authorship.copy(mentionId = M1, authorOrdinal = mention1.ordinal)
    assert(Contracts.write(mention0).isRight)
    assert(Contracts.write(mention1).isRight)
    assert(Contracts.write(authorship).isRight)
    assert(Contracts.write(authorship1).isRight)

    val p0 = AuthorPosition.fromOrdinal(mention0.ordinal).toOption.get
    val p1 = AuthorPosition.fromOrdinal(authorship1.authorOrdinal).toOption.get
    assertEquals((p0, p1), (1, teamSize))
    val good = pairCandidate.copy(authorPositionA = p0, authorPositionB = p1)
    assert(Contracts.write(good).isRight)
    assertEquals(
      Contracts.read[CoauthorPairCandidate](Contracts.write(good).toOption.get),
      Right(good)
    )

    // Off by one: ordinal 0 used as a position is outside [1, teamSize].
    val raw =
      pairCandidate.copy(authorPositionA = mention0.ordinal, authorPositionB = mention1.ordinal)
    assert(Contracts.write(raw).isLeft)
    assert(CoauthorPairCandidate.canonical(A, B, W, None, teamSize, 0, 1, raw.provenance).isLeft)

    // Position teamSize (last author, ordinal teamSize - 1) is valid; teamSize + 1 is not.
    assert(Contracts.write(good.copy(authorPositionB = teamSize)).isRight)
    assert(Contracts.write(good.copy(authorPositionB = teamSize + 1)).isLeft)
  }
}
