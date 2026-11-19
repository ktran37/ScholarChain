package org.scholarchain.rag.embedding

import munit.FunSuite

import org.scholarchain.core.config.{ModelsConfig, S3VectorsConfig, S3VectorsIndexes}
import org.scholarchain.storage.api.{DistanceMetric, EmbedError, Embedder, EmbeddingDocument}

/** P8-WO-02 item 4: the embedding model registry, the configuration binding and the deterministic
  * local embedder.
  */
class EmbeddingModelsSpec extends FunSuite {

  private val indexes = S3VectorsIndexes("r", "c", "a", "p", "t")
  private def vectors(d: Option[Int], m: Option[String] = Some("cosine")) =
    S3VectorsConfig("vb", indexes, d, m)
  private def models(id: String) = ModelsConfig(id, "synthesis-model", "verification-model")

  private val local1024 = LocalHashEmbedder.of(1024).toOption.get

  test("registry: the configured target is Titan Text Embeddings V2, 1024, cosine, L2") {
    val t = EmbeddingModels.ConfiguredTarget
    assertEquals(t.modelId, "amazon.titan-embed-text-v2:0")
    assertEquals((t.provider, t.dimension, t.metric), ("bedrock", 1024, DistanceMetric.COSINE))
    assertEquals(t.normalization, Normalization.L2_UNIT)
    assertEquals(t.version, "titan-embed-text-v2:0/1024/cosine/l2-unit/1")
    assertEquals(t.maxInputChars, EmbeddingDocument.MaxTextLength)
    assert(!t.implemented, "no Bedrock client in this build")
    assertEquals(EmbeddingModels.RegistryVersion, "embedding-model-registry/2")
  }

  test("registry /2: voyage-4-lite at 256, 512, 1024 and 2048 only, cosine, provider voyage") {
    Vector(256, 512, 1024, 2048).foreach { d =>
      val s =
        EmbeddingModels.resolve(EmbeddingModels.VoyageLiteId, Some(d), Some("cosine")).toOption.get
      assertEquals(
        (s.provider, s.dimension, s.metric, s.implemented),
        ("voyage", d, DistanceMetric.COSINE, true)
      )
      assertEquals(s.version, s"voyage-4-lite/$d/cosine/l2-unit/1")
    }
    Vector(128, 300, 768, 4096).foreach(d =>
      assert(
        EmbeddingModels.resolve(EmbeddingModels.VoyageLiteId, Some(d), Some("cosine")).isLeft,
        d.toString
      )
    )
  }

  test(
    "embedderFor (local provider) refuses voyage-4-lite; the provider switch needs the Voyage client"
  ) {
    val v = models(EmbeddingModels.VoyageLiteId)
    assert(
      EmbeddingModels
        .embedderFor(v, vectors(Some(256)))
        .left
        .exists(_.contains("embeddingProvider"))
    )
    val voyage = v.copy(embeddingProvider = ModelsConfig.Voyage)
    assert(
      EmbeddingModels.embedderFor(voyage, vectors(Some(256))).left.exists(_.contains("Voyage"))
    )
    val fake = new Embedder {
      val modelId = EmbeddingModels.VoyageLiteId
      val dimension = 256
      def embed(text: String) = Right(Vector.fill(256)(1f))
    }
    assertEquals(
      EmbeddingModels.embedderFor(voyage, vectors(Some(256)), _ => Right(fake)).map(_.modelId),
      Right(EmbeddingModels.VoyageLiteId)
    )
    // the effective dimension (default 256) must equal the index dimension
    assert(EmbeddingModels.embedderFor(voyage, vectors(Some(1024)), _ => Right(fake)).isLeft)
    // a client of another dimension is refused by the binding check
    val wrong = voyage.copy(embeddingDimension = Some(1024))
    assert(EmbeddingModels.embedderFor(wrong, vectors(Some(1024)), _ => Right(fake)).isLeft)
  }

  test(
    "review P13B-R2-05 (d): the local embedder is sized from s3Vectors.dimension, never effectiveEmbeddingDimension"
  ) {
    val cfg = models(EmbeddingModels.LocalHashId).copy(embeddingDimension = Some(256))
    assertEquals(cfg.effectiveEmbeddingDimension, 256)
    assertEquals(
      EmbeddingModels.embedderFor(cfg, vectors(Some(1024))).map(_.dimension),
      Right(1024)
    )
    assertEquals(
      EmbeddingModels
        .embedderFor(cfg, vectors(Some(1024)), _ => Left("not called"))
        .map(_.dimension),
      Right(1024)
    )
  }

  test("registry: the local model ID can never be mistaken for a Titan or Bedrock ID") {
    val l = EmbeddingModels.localHash(1024).toOption.get
    assertEquals(l.modelId, "local.scholarchain-feature-hash-v1")
    assertNotEquals(l.modelId, EmbeddingModels.TitanTextV2Id)
    assert(l.modelId.startsWith("local.") && !l.modelId.startsWith("amazon."))
    assertEquals(l.version, "feature-hash-v1/1024/cosine/l2-unit/1")
    assertEquals(local1024.modelId, l.modelId)
    assert(l.implemented)
  }

  test("resolve: model, dimension and metric must match one entry; nothing is defaulted") {
    val titan = EmbeddingModels.TitanTextV2Id
    assertEquals(
      EmbeddingModels.resolve(titan, Some(1024), Some("cosine")),
      Right(EmbeddingModels.TitanTextV2)
    )
    assert(EmbeddingModels.resolve(titan, Some(512), Some("cosine")).isLeft)
    assert(EmbeddingModels.resolve(titan, None, Some("cosine")).isLeft)
    assert(EmbeddingModels.resolve(titan, Some(1024), None).isLeft)
    assert(EmbeddingModels.resolve(titan, Some(1024), Some("euclidean")).isLeft)
    assert(EmbeddingModels.resolve(titan, Some(1024), Some("COSINE")).isLeft)
    assert(EmbeddingModels.resolve("amazon.titan-embed-text-v1", Some(1024), Some("cosine")).isLeft)
    assert(EmbeddingModels.resolve(EmbeddingModels.LocalHashId, Some(4), Some("cosine")).isLeft)
    assertEquals(
      EmbeddingModels
        .resolve(EmbeddingModels.LocalHashId, Some(256), Some("cosine"))
        .map(_.dimension),
      Right(256)
    )
  }

  test("embedderFor: Titan is refused (no Titan client); the local model gets its dimension") {
    val titan =
      EmbeddingModels.embedderFor(models(EmbeddingModels.TitanTextV2Id), vectors(Some(1024)))
    assert(titan.left.exists(_.contains("no client")), titan)
    val local =
      EmbeddingModels.embedderFor(models(EmbeddingModels.LocalHashId), vectors(Some(1024)))
    assertEquals(
      local.map(e => (e.modelId, e.dimension)),
      Right((EmbeddingModels.LocalHashId, 1024))
    )
  }

  test("bind refuses an embedder that is not the configured model or dimension") {
    val titanCfg = models(EmbeddingModels.TitanTextV2Id)
    val bound = EmbeddingModels.bind(titanCfg, vectors(Some(1024)), local1024)
    assert(bound.left.exists(_.contains("differs from configured")), bound)
    val localCfg = models(EmbeddingModels.LocalHashId)
    val local512 = LocalHashEmbedder.of(512).toOption.get
    assert(
      EmbeddingModels
        .bind(localCfg, vectors(Some(1024)), local512)
        .left
        .exists(_.contains("dimension"))
    )
    assert(EmbeddingModels.bind(localCfg, vectors(Some(1024)), null).isLeft)
    val impostor = new Embedder {
      val modelId = EmbeddingModels.TitanTextV2Id
      val dimension = 1024
      def embed(text: String) = local1024.embed(text)
    }
    // A Titan-labelled embedder passes bind (the IDs agree) only because it claims the ID; the
    // registry never builds one, and embedderFor refuses the Titan entry.
    assert(EmbeddingModels.bind(titanCfg, vectors(Some(1024)), impostor).isRight)
    assertEquals(
      EmbeddingModels.bind(localCfg, vectors(Some(1024)), local1024).map(_.dimension),
      Right(1024)
    )
  }

  test("local embedder: FNV-1a 64 test vectors") {
    assertEquals(LocalHashEmbedder.fnv1a64(""), 0xcbf29ce484222325L)
    assertEquals(LocalHashEmbedder.fnv1a64("a"), 0xaf63dc4c8601ec8cL)
    assertEquals(LocalHashEmbedder.fnv1a64("foobar"), 0x85944171f73967e8L)
  }

  test("local embedder: deterministic, configured dimension, finite, unit length, not zero") {
    val text = "Researcher profile: Alice Moreau. Topics: Graph neural networks."
    val a = local1024.embed(text).toOption.get
    val b = LocalHashEmbedder.of(1024).toOption.get.embed(text).toOption.get
    assertEquals(a, b)
    assertEquals(a.size, 1024)
    assert(a.forall(x => !x.isNaN && !x.isInfinite))
    assert(a.exists(_ != 0f))
    assertEqualsDouble(math.sqrt(a.map(x => x.toDouble * x).sum), 1.0, 1e-5)
    assertEquals(LocalHashEmbedder.of(64).toOption.get.embed(text).map(_.size), Right(64))
    // Pinned digest of the vector: a change of the feature formula needs a new FeatureVersion.
    val digest = org.scholarchain.core.Hashing.textHash(a.map(x => f"$x%.6f").mkString(","))
    assertEquals(digest, LocalVectorDigest)
  }

  private val LocalVectorDigest =
    "sha256:f0da365ee9734f21d3db3a3d1dd47ab812471836c33b6d56826a73b6b3afa515"

  test("local embedder: refuses blank, over-long and wordless text as input") {
    def invalid(r: Either[EmbedError, Vector[Float]]) =
      r.left.exists(_.isInstanceOf[EmbedError.InvalidInput])
    assert(invalid(local1024.embed("")))
    assert(invalid(local1024.embed("   ")))
    assert(invalid(local1024.embed(null)))
    assert(invalid(local1024.embed("... ;;; ---")))
    assert(invalid(local1024.embed("the and of")))
    assert(invalid(local1024.embed("x" * (EmbeddingDocument.MaxTextLength + 1))))
    assert(LocalHashEmbedder.of(4).isLeft && LocalHashEmbedder.of(5000).isLeft)
  }

  test("local embedder: lexical neighbours are nearer than unrelated text") {
    def v(t: String) = local1024.embed(t).toOption.get
    val gnn = v("Graph neural networks for molecules")
    val near = v("neural networks on graphs")
    val far = v("database query optimization and transaction processing")
    val d = LocalHashEmbedder.cosineDistance
    assert(d(gnn, near) < d(gnn, far), s"${d(gnn, near)} vs ${d(gnn, far)}")
    assertEqualsDouble(d(gnn, gnn), 0.0, 1e-6)
    // Case, accents in NFKC form, and punctuation do not change the words.
    assertEquals(v("Graph, NEURAL networks!"), v("graph neural networks"))
  }
}
