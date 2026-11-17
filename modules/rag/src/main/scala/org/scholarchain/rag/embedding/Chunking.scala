package org.scholarchain.rag.embedding

import java.text.Normalizer

import org.scholarchain.core.{Hashing, StableIds}
import org.scholarchain.storage.api.EmbeddingDocument

/** What the license of a longer text (an abstract, full text) allows. */
enum TextPermission {

  /** The license allows storing the text and embedding it (for example CC BY or CC0). */
  case EMBEDDING_PERMITTED

  /** Only bibliographic metadata may be used; the text itself may not be stored or embedded. */
  case METADATA_ONLY

  /** No license record: treated as not permitted (fail closed). */
  case UNKNOWN
}

/** The license record attached to one longer text.
  *
  * @param licenseId
  *   the license as the source states it (for example `cc-by`), kept for provenance
  * @param source
  *   where the license was read (dataset and field), kept for provenance
  */
final case class TextLicense(
    permission: TextPermission,
    licenseId: Option[String],
    source: String
)

/** Chunking parameters, in UTF-16 characters of the normalized text.
  *
  * @param maxChars
  *   longest chunk
  * @param overlapChars
  *   characters a chunk repeats from the end of the previous chunk (snapped forward to a word
  *   start)
  * @param minChars
  *   shortest chunk cut at a sentence or word boundary; a boundary closer to the chunk start is
  *   ignored
  * @param maxChunks
  *   most chunks one text may give; a longer text is refused, never cut short silently
  */
final case class ChunkingPolicy(
    version: String,
    maxChars: Int,
    overlapChars: Int,
    minChars: Int,
    maxChunks: Int
)

object ChunkingPolicy {

  /** `chunking-v2`: chunks of at most 2,000 characters, 200 characters of overlap, a boundary
    * search that keeps every chunk at least 500 characters long (except the last), at most 64
    * chunks (about 115,000 characters of text), on text normalized by `Chunker.normalize` with
    * Unicode whitespace and control classes.
    *
    * Why 2,000: it is within `EmbeddingDocument.MaxTextLength` (8,192 characters, the loader's
    * bound) with room for a title prefix, and within the Titan Text Embeddings V2 input limit of
    * 8,192 tokens even at 4 tokens per character, so a chunk is never cut by the model. A chunk of
    * this size stays specific enough to rank one passage of an abstract.
    *
    * Versions: `chunking-v1` (Phase 8) had the same bounds, but its normalization used the ASCII
    * classes (`[\s\p{Cntrl}]` without `UNICODE_CHARACTER_CLASS`), so U+0085, U+00A0, U+2028,
    * U+2029, U+3000 and the other Unicode spaces stayed in the chunk text, against the documented
    * step 2. Phase 11 repair 01 (P11-R1-04) fixed the normalization, which changes chunk text,
    * `textHash` and `chunkId` for such input, so the policy is `chunking-v2`. `chunking-v1` is
    * retired, not served: no chunk was ever stored under it (no runtime or pipeline caller of
    * `Chunker`, and the Phase 7 sample has no abstracts).
    */
  val V2: ChunkingPolicy = ChunkingPolicy("chunking-v2", 2000, 200, 500, 64)

  /** The policy `Chunker.chunk` uses by default. */
  val Current: ChunkingPolicy = V2

  /** Problems of a policy; empty when it can be used. The rules guarantee progress: every chunk
    * advances the start by at least `minChars - overlapChars` characters.
    */
  def problems(p: ChunkingPolicy): Vector[String] =
    Vector(
      Option.when(p.version == null || p.version.trim.isEmpty)("version is required"),
      Option.when(p.maxChars < 1 || p.maxChars > EmbeddingDocument.MaxTextLength)(
        s"maxChars must be within 1..${EmbeddingDocument.MaxTextLength}"
      ),
      Option.when(p.overlapChars < 0)("overlapChars must not be negative"),
      Option.when(p.minChars <= p.overlapChars)("minChars must exceed overlapChars"),
      Option.when(p.minChars > p.maxChars)("minChars must not exceed maxChars"),
      Option.when(p.maxChunks < 1)("maxChunks must be at least 1")
    ).flatten
}

/** One chunk of a longer text.
  *
  * @param chunkId
  *   `StableIds.chunkId(entityId, sourceVersion, documentType, Some(ordinal), textHash)`: the same
  *   text of the same entity version always gives the same IDs, and other text gives other IDs
  * @param start
  *   offset of the chunk in the normalized text (inclusive)
  * @param end
  *   offset of the chunk end in the normalized text (exclusive)
  */
final case class TextChunk(
    chunkId: String,
    entityId: String,
    ordinal: Int,
    start: Int,
    end: Int,
    text: String,
    textHash: String,
    policyVersion: String,
    licenseId: Option[String]
)

/** Why a text was not chunked. */
enum ChunkRefusal {

  /** The license does not allow embedding: nothing is chunked, stored or embedded; the entity is
    * represented by its metadata template only (`embed-representative-paper`).
    */
  case NotPermitted(detail: String)

  /** The input or the policy is unusable (blank text, too many chunks, bad IDs). */
  case InvalidInput(detail: String)
}

/** The chunking policy for permitted abstracts or other longer text (P8-WO-02 item 3).
  *
  * Steps:
  *   1. License first: only `EMBEDDING_PERMITTED` text is chunked. `METADATA_ONLY` and `UNKNOWN`
  *      are refused (`NotPermitted`) before the text is read further, so unlicensed text never
  *      reaches a chunk, an S3 object or an embedder.
  *   2. Normalize: Unicode NFC, then every run of whitespace or control characters becomes one
  *      space, trimmed. Whitespace is Unicode `White_Space` (including U+0085, U+00A0, U+1680,
  *      U+2000 to U+200A, U+2028, U+2029, U+202F, U+205F, U+3000) and a control is general category
  *      `Cc` (C0, DEL, C1); format characters such as U+200B are kept. Offsets refer to this
  *      normalized text.
  *   3. Cut: a text of at most `maxChars` is one chunk (ordinal 0). Otherwise each chunk ends at
  *      the last sentence end (`.`, `!` or `?` followed by a space) within `maxChars` that is at
  *      least `minChars` from its start; failing that at the last space; failing that at `maxChars`
  *      (never between the two halves of a surrogate pair). The next chunk starts `overlapChars`
  *      before that end, moved forward to the next word start.
  *   4. IDs: ordinal from 0; `chunkId` from the entity, its source version, the document type, the
  *      ordinal and the chunk's text hash.
  *
  * Pure and deterministic. The current data has no abstracts (`WorkRecord.abstractTextRef` is empty
  * in the Phase 7 sample); the policy is tested on fixtures.
  */
object Chunker {

  // (?U) is UNICODE_CHARACTER_CLASS: \s is White_Space and \p{Cntrl} is Cc (step 2; P11-R1-04)
  private val Space = "(?U)[\\s\\p{Cntrl}]+".r

  def normalize(text: String): String =
    Space.replaceAllIn(Normalizer.normalize(text, Normalizer.Form.NFC), " ").trim

  def chunk(
      entityId: String,
      sourceVersion: String,
      documentType: String,
      text: String,
      license: TextLicense,
      policy: ChunkingPolicy = ChunkingPolicy.Current
  ): Either[ChunkRefusal, Vector[TextChunk]] =
    if (license == null || license.permission != TextPermission.EMBEDDING_PERMITTED)
      Left(
        ChunkRefusal.NotPermitted(
          s"license permission is ${Option(license).map(_.permission.toString).getOrElse("absent")}"
        )
      )
    else if (ChunkingPolicy.problems(policy).nonEmpty)
      Left(ChunkRefusal.InvalidInput(ChunkingPolicy.problems(policy).mkString("; ")))
    else if (text == null || normalize(text).isEmpty)
      Left(ChunkRefusal.InvalidInput("text is blank"))
    else {
      val t = normalize(text)
      val spans = cut(t, policy)
      if (spans.size > policy.maxChunks)
        Left(
          ChunkRefusal.InvalidInput(
            s"text gives ${spans.size} chunks, more than ${policy.maxChunks}"
          )
        )
      else {
        val built = spans.zipWithIndex.map { case ((s, e), i) =>
          val piece = t.substring(s, e)
          val hash = Hashing.textHash(piece)
          StableIds
            .chunkId(entityId, sourceVersion, documentType, Some(i), hash)
            .map(id =>
              TextChunk(id, entityId, i, s, e, piece, hash, policy.version, license.licenseId)
            )
        }
        built.collectFirst { case Left(v) => v } match {
          case Some(v) => Left(ChunkRefusal.InvalidInput(s"${v.path}: ${v.message}"))
          case None    => Right(built.collect { case Right(c) => c })
        }
      }
    }

  /** The (start, end) spans of `t` under `p`. Every span is non-empty and at most `maxChars`. */
  def cut(t: String, p: ChunkingPolicy): Vector[(Int, Int)] = {
    val n = t.length
    val out = Vector.newBuilder[(Int, Int)]
    var start = 0
    var done = false
    while (!done) {
      if (n - start <= p.maxChars) { out += ((start, n)); done = true }
      else {
        val limit = start + p.maxChars
        val floor = start + p.minChars
        val sentence = (limit - 1 to floor by -1).find { i =>
          i + 1 < n && ".!?".indexOf(t.charAt(i).toInt) >= 0 && t.charAt(i + 1) == ' '
        }
        val space = (limit to floor by -1).find(i => t.charAt(i) == ' ')
        val end = sentence.map(_ + 1).orElse(space).getOrElse {
          if (Character.isHighSurrogate(t.charAt(limit - 1))) limit - 1 else limit
        }
        out += ((start, end))
        val back = end - p.overlapChars
        val snapped = (back until end).find(i => i > 0 && t.charAt(i - 1) == ' ').getOrElse(back)
        val next = if (Character.isLowSurrogate(t.charAt(snapped))) snapped + 1 else snapped
        start = math.max(next, start + 1)
      }
    }
    out.result().map((s, e) => trimSpan(t, s, e))
  }

  /** The span without leading or trailing spaces (the normalized text has single spaces only). */
  private def trimSpan(t: String, s: Int, e: Int): (Int, Int) = {
    val s1 = if (t.charAt(s) == ' ') s + 1 else s
    val e1 = if (e - 1 > s1 && t.charAt(e - 1) == ' ') e - 1 else e
    (s1, e1)
  }
}
