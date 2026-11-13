package org.scholarchain.rag.embedding

import java.nio.charset.StandardCharsets
import java.text.Normalizer
import java.util.Locale

import org.scholarchain.storage.api.{EmbedError, Embedder, EmbeddingDocument}

/** A deterministic local embedder (`local.scholarchain-feature-hash-v1`) that implements the
  * storageApi `Embedder` port for tests and local runs. It is lexical, not a language model: two
  * texts are near when they share words, word pairs and word fragments.
  *
  * Feature formula (`FeatureVersion`; any change is a new version and a new model ID):
  *   1. NFKC-normalize, lower-case (`Locale.ROOT`), split on every run of characters that are not
  *      letters or digits; drop the stop words in `StopWords`;
  *   2. features: each word (weight 1.0), each pair of adjacent words (0.5), and each character
  *      3-gram of `#word#` (0.2, so `network` and `networks` share most of them);
  *   3. each feature is hashed with 64-bit FNV-1a over `kind:feature` in UTF-8; the bucket is the
  *      unsigned remainder by `dimension`, the sign is the top bit of a second mix of the hash;
  *   4. the vector is the signed sum, scaled to unit L2 length, as `Float`.
  *
  * Same text, same dimension, same vector, on every JVM: no randomness, no clock, no locale.
  * Errors: blank text, text longer than `EmbeddingDocument.MaxTextLength`, or text with no feature
  * is `EmbedError.InvalidInput`. It never throws and never returns a zero vector.
  */
final class LocalHashEmbedder private (val dimension: Int) extends Embedder {

  val modelId: String = EmbeddingModels.LocalHashId

  def embed(text: String): Either[EmbedError, Vector[Float]] =
    if (text == null || text.trim.isEmpty) Left(EmbedError.InvalidInput("text is blank"))
    else if (text.length > EmbeddingDocument.MaxTextLength)
      Left(
        EmbedError.InvalidInput(
          s"text is longer than ${EmbeddingDocument.MaxTextLength} characters"
        )
      )
    else {
      val acc = new Array[Double](dimension)
      val words = LocalHashEmbedder.words(text)
      def add(kind: String, feature: String, weight: Double): Unit = {
        val h = LocalHashEmbedder.fnv1a64(s"$kind:$feature")
        val bucket = java.lang.Long.remainderUnsigned(h, dimension.toLong).toInt
        val sign = if ((LocalHashEmbedder.mix(h) >>> 63) == 0L) 1.0 else -1.0
        acc(bucket) += sign * weight
      }
      words.foreach { w =>
        add("w", w, 1.0)
        val padded = s"#$w#"
        padded.indices.dropRight(2).foreach(i => add("c", padded.substring(i, i + 3), 0.2))
      }
      words.sliding(2).filter(_.size == 2).foreach(p => add("b", s"${p(0)} ${p(1)}", 0.5))
      val norm = math.sqrt(acc.map(x => x * x).sum)
      if (words.isEmpty || norm == 0.0 || norm.isNaN || norm.isInfinite)
        Left(EmbedError.InvalidInput("text has no word to embed"))
      else Right(acc.map(x => (x / norm).toFloat).toVector)
    }
}

object LocalHashEmbedder {

  val FeatureVersion: String = "feature-hash-v1"

  /** English function words and template boilerplate that carry no topic. */
  val StopWords: Set[String] = Set(
    "a",
    "an",
    "and",
    "are",
    "as",
    "at",
    "be",
    "between",
    "by",
    "for",
    "from",
    "in",
    "including",
    "into",
    "is",
    "of",
    "on",
    "or",
    "the",
    "to",
    "with"
  )

  /** The embedder at `dimension`, or why that dimension is refused. */
  def of(dimension: Int): Either[String, LocalHashEmbedder] =
    EmbeddingModels.localHash(dimension).map(_ => new LocalHashEmbedder(dimension))

  private val Split = "[^\\p{L}\\p{N}]+".r

  /** The words of `text` after normalization and stop-word removal. */
  def words(text: String): Vector[String] =
    Split
      .split(Normalizer.normalize(text, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT))
      .toVector
      .filter(w => w.nonEmpty && !StopWords.contains(w))

  /** 64-bit FNV-1a over the UTF-8 bytes of `s`. */
  def fnv1a64(s: String): Long = {
    var h = 0xcbf29ce484222325L
    s.getBytes(StandardCharsets.UTF_8).foreach { b =>
      h ^= (b & 0xff).toLong
      h *= 0x100000001b3L
    }
    h
  }

  /** A second, independent bit mix of a hash (SplitMix64 finalizer). */
  def mix(h: Long): Long = {
    var z = h + 0x9e3779b97f4a7c15L
    z = (z ^ (z >>> 30)) * 0xbf58476d1ce4e5b9L
    z = (z ^ (z >>> 27)) * 0x94d049bb133111ebL
    z ^ (z >>> 31)
  }

  /** Cosine distance (1 minus cosine similarity) of two equal-length vectors. */
  def cosineDistance(a: Vector[Float], b: Vector[Float]): Double = {
    var dot = 0.0
    var na = 0.0
    var nb = 0.0
    var i = 0
    while (i < a.length) {
      dot += a(i).toDouble * b(i); na += a(i).toDouble * a(i); nb += b(i).toDouble * b(i); i += 1
    }
    if (na == 0.0 || nb == 0.0) 1.0 else 1.0 - dot / math.sqrt(na * nb)
  }
}
