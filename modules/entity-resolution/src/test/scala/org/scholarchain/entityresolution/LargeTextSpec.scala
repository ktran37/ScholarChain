package org.scholarchain.entityresolution

import java.nio.charset.StandardCharsets

import org.scholarchain.core.Hashing
import org.scholarchain.entityresolution.run.LargeText

/** P15-WO-43. `LargeText` gives the same hash and bytes as the whole-text JDK calls, for every
  * chunk size, including chunk boundaries next to surrogate pairs and unpaired surrogates. Small
  * chunk sizes put a boundary at every position, so this exercises the boundary rule without a
  * large fixture.
  */
class LargeTextSpec extends munit.FunSuite {

  private val hi = '\uD83D'
  private val lo = '\uDE00'
  private val texts: Vector[String] = Vector(
    "",
    "a",
    "plain ascii line\n",
    "Erdős Gödel Łukasiewicz 李 王\n",
    s"$hi$lo", // one pair (U+1F600)
    s"x$hi${lo}y$hi${lo}z",
    s"$hi", // unpaired high at the end
    s"$lo", // unpaired low
    s"a$hi" + "b", // unpaired high in the middle
    s"$hi$hi$lo", // unpaired high, then a pair
    s"$hi$hi$hi$lo$lo", // highs, a pair, an unpaired low
    s"$lo$hi$lo$hi",
    "ÿĀ߿ࠀ￿" // the 1/2/3-byte edges
  )

  test("textHash and utf8Bytes equal the whole-text calls for every chunk size") {
    for (t <- texts; chunk <- 1 to 7) {
      assertEquals(LargeText.textHash(t, chunk), Hashing.textHash(t), s"chunk $chunk: $t")
      assert(
        LargeText.utf8Bytes(t, chunk).sameElements(t.getBytes(StandardCharsets.UTF_8)),
        s"chunk $chunk: $t"
      )
      assertEquals(LargeText.utf8Length(t, chunk), t.getBytes(StandardCharsets.UTF_8).length.toLong)
    }
  }

  test("random texts with surrogates and non-Latin-1 chars: identical for several chunk sizes") {
    val rnd = new scala.util.Random(43L)
    val alphabet = Vector('a', '\n', 'é', 'ő', '李', hi, lo)
    for (_ <- 1 to 300) {
      val t = Vector.fill(rnd.nextInt(64))(alphabet(rnd.nextInt(alphabet.size))).mkString
      for (chunk <- Seq(1, 2, 3, 5, 8, 13, 64, LargeText.ChunkChars)) {
        assertEquals(LargeText.textHash(t, chunk), Hashing.textHash(t))
        assert(LargeText.utf8Bytes(t, chunk).sameElements(t.getBytes(StandardCharsets.UTF_8)))
      }
    }
  }

  test("a chunk never ends just after a high surrogate unless the text ends there") {
    val t = s"ab$hi${lo}cd$hi$hi${lo}e$hi"
    for (chunk <- 1 to 6) {
      var i = 0
      while (i < t.length) {
        val e = LargeText.chunkEnd(t, i, chunk)
        assert(e > i)
        assert(e == t.length || !Character.isHighSurrogate(t.charAt(e - 1)), s"chunk $chunk at $i")
        i = e
      }
    }
  }

  test("a text whose UTF-8 bytes exceed the array limit is refused by name, not a wrapped size") {
    // the limit is a parameter so the condition is reached without a 2 GB text
    val t = "Erdős" * 3 // 18 bytes
    assertEquals(LargeText.utf8Bytes(t, 4, maxBytes = 18L).length, 18)
    val e = intercept[LargeText.TooLarge](LargeText.utf8Bytes(t, 4, maxBytes = 17L))
    assert(e.getMessage.contains("needs 18 UTF-8 bytes, more than the 17 bytes"), e.getMessage)
    // the fast path (text within one chunk) is bounded the same way
    intercept[LargeText.TooLarge](LargeText.utf8Bytes(t, LargeText.ChunkChars, maxBytes = 17L))
    assertEquals(LargeText.MaxArrayBytes, 2147483639L)
  }

  test("chunk size must be positive") {
    intercept[IllegalArgumentException](LargeText.textHash("x", 0))
  }
}
