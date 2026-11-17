package org.scholarchain.rag.embedding

import munit.FunSuite

import org.scholarchain.core.{Hashing, IdFormat, StableIds}
import org.scholarchain.storage.api.EmbeddingDocument

/** P8-WO-02 item 3: the chunking policy for permitted abstracts or longer text, on fixtures (the
  * Phase 7 data has no abstracts).
  */
class ChunkingSpec extends FunSuite {

  private val permitted = TextLicense(TextPermission.EMBEDDING_PERMITTED, Some("cc-by"), "fixture")
  private val work = "dblp:conf/fixture/abstract"
  private val version = "snapshot-2026-11-05"
  private val docType = "paper-abstract"

  /** A deterministic abstract of `n` sentences of different lengths. */
  private def abstractText(n: Int): String =
    (1 to n)
      .map(i => s"Sentence $i studies graph learning" + " with message passing" * (i % 7) + ".")
      .mkString(" ")

  private def chunks(
      text: String,
      license: TextLicense = permitted,
      p: ChunkingPolicy = ChunkingPolicy.V2
  ) =
    Chunker.chunk(work, version, docType, text, license, p)

  test(
    "policy chunking-v2 (the default since Phase 11 repair 01): 2000 characters, 200 overlap, 500 minimum, 64 chunks, valid"
  ) {
    assertEquals(ChunkingPolicy.V2, ChunkingPolicy("chunking-v2", 2000, 200, 500, 64))
    assertEquals(ChunkingPolicy.problems(ChunkingPolicy.V2), Vector.empty)
    assert(ChunkingPolicy.V2.maxChars <= EmbeddingDocument.MaxTextLength)
    assert(
      ChunkingPolicy.V2.maxChars * 4 <= 8192,
      "within Titan V2's 8,192 tokens at 4 tokens/char"
    )
  }

  test("policy problems: bad bounds are refused") {
    val v2 = ChunkingPolicy.V2
    assert(ChunkingPolicy.problems(v2.copy(maxChars = 9000)).nonEmpty)
    assert(ChunkingPolicy.problems(v2.copy(minChars = 200)).nonEmpty)
    assert(ChunkingPolicy.problems(v2.copy(minChars = 2500)).nonEmpty)
    assert(ChunkingPolicy.problems(v2.copy(overlapChars = -1)).nonEmpty)
    assert(ChunkingPolicy.problems(v2.copy(maxChunks = 0)).nonEmpty)
    assert(ChunkingPolicy.problems(v2.copy(version = " ")).nonEmpty)
    assert(chunks(abstractText(3), p = v2.copy(minChars = 100)).isLeft)
  }

  test("no license permission: nothing is chunked, for METADATA_ONLY, UNKNOWN or no record") {
    val text = abstractText(40)
    Vector(
      TextLicense(TextPermission.METADATA_ONLY, Some("publisher"), "fixture"),
      TextLicense(TextPermission.UNKNOWN, None, "fixture"),
      null
    ).foreach { l =>
      assert(
        chunks(text, l).left.exists(_.isInstanceOf[ChunkRefusal.NotPermitted]),
        String.valueOf(l)
      )
    }
  }

  test("a short text is one chunk with ordinal 0 and a stable chunk ID") {
    val text = "  A short   abstract.\nOn two lines. "
    val got = chunks(text).toOption.get
    assertEquals(got.size, 1)
    val c = got.head
    assertEquals(c.text, "A short abstract. On two lines.")
    assertEquals((c.ordinal, c.start, c.end), (0, 0, c.text.length))
    assertEquals(c.textHash, Hashing.textHash(c.text))
    assertEquals(
      c.chunkId,
      StableIds.chunkId(work, version, docType, Some(0), c.textHash).toOption.get
    )
    assert(IdFormat.isChunkId(c.chunkId))
    assertEquals((c.policyVersion, c.licenseId), ("chunking-v2", Some("cc-by")))
  }

  test("a long text: bounded chunks, sentence ends, overlap, full coverage, stable IDs") {
    val text = abstractText(120)
    val norm = Chunker.normalize(text)
    assert(norm.length > 3 * ChunkingPolicy.V2.maxChars)
    val got = chunks(text).toOption.get
    assert(got.size >= 4, got.size.toString)
    assertEquals(got.map(_.ordinal), got.indices.toVector)
    got.foreach { c =>
      assert(c.text.nonEmpty && c.text.length <= ChunkingPolicy.V2.maxChars, c.text.length.toString)
      assertEquals(norm.substring(c.start, c.end), c.text)
      assert(IdFormat.isChunkId(c.chunkId))
    }
    got
      .dropRight(1)
      .foreach(c => assert(c.text.endsWith("."), s"chunk ${c.ordinal} ends mid-sentence"))
    got.dropRight(1).foreach(c => assert(c.text.length >= ChunkingPolicy.V2.minChars))
    assertEquals(got.head.start, 0)
    assertEquals(got.last.end, norm.length)
    got.sliding(2).foreach { pair =>
      val (a, b) = (pair(0), pair(1))
      assert(b.start < a.end, "consecutive chunks overlap")
      assert(a.end - b.start <= ChunkingPolicy.V2.overlapChars, "overlap at most 200")
      assert(b.start == 0 || norm.charAt(b.start - 1) == ' ', "a chunk starts at a word")
    }
    assertEquals(got.map(_.chunkId).distinct.size, got.size)
    assertEquals(chunks(text), Right(got), "deterministic")
    val changed = chunks(text.replace("Sentence 100 ", "Phrase 100 ")).toOption.get
    assertEquals(changed.head.chunkId, got.head.chunkId, "unchanged text keeps its chunk ID")
    assertNotEquals(changed.map(_.chunkId), got.map(_.chunkId), "changed text gets a new chunk ID")
  }

  test(
    "text without sentence ends or spaces is cut at a space, else at maxChars, never in a pair"
  ) {
    val words = ("lorem " * 1000).trim
    val ws = chunks(words).toOption.get
    ws.foreach(c => assert(!c.text.startsWith(" ") && !c.text.endsWith(" ")))
    val solid = "😀" * 1500 // 3000 UTF-16 characters, all surrogate pairs
    val sc = chunks(solid).toOption.get
    sc.foreach { c =>
      assert(c.text.length <= ChunkingPolicy.V2.maxChars)
      assert(!Character.isLowSurrogate(c.text.head) && !Character.isHighSurrogate(c.text.last))
    }
  }

  test("too many chunks are refused, never truncated; blank text is refused") {
    val huge = abstractText(4000)
    assert(chunks(huge).left.exists(_.isInstanceOf[ChunkRefusal.InvalidInput]))
    assert(chunks("   ").left.exists(_.isInstanceOf[ChunkRefusal.InvalidInput]))
    assert(chunks(null).isLeft)
  }
}
