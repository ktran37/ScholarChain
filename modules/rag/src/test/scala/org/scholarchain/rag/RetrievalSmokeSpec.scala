package org.scholarchain.rag

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.rag.Fixtures.*
import org.scholarchain.rag.TestLoad.fact
import org.scholarchain.rag.context.SemanticRetriever
import org.scholarchain.rag.embedding.*
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.VectorIndexes.*

/** P8-WO-02 item 6: retrieval smoke tests with known expected neighbours. Summaries are rendered by
  * rag's templates, embedded by the local embedder (1024 dimensions) into the in-memory
  * `VectorIndex` fake, and queried with metadata filters (researcher, window, document type).
  *
  * Evaluation sets (fixed): the hand-made fixture below (`smoke-fixture-v1`), and the vendored
  * Phase 7 sample (`fixtures/p7-wo-02b/semantic-summaries/part-00000.jsonl`, sha256 pinned here).
  */
class RetrievalSmokeSpec extends FunSuite {

  private val embedder = LocalHashEmbedder.of(1024).toOption.get
  private val w0919 = TimeWindow(2010, 2019)
  private val w2029 = TimeWindow(2020, 2029)
  private val w1029 = TimeWindow(2010, 2029)

  // ---- smoke-fixture-v1 ------------------------------------------------------------------------
  private val aliceEarly = researcher(
    "Alice Moreau",
    w0919,
    topics = Seq("Graph neural networks", "Representation learning"),
    venues = Seq("NeurIPS")
  )
  private val aliceLate = researcher(
    "Alice Moreau",
    w2029,
    topics = Seq("Large language models", "Retrieval augmented generation")
  )
  private val bao =
    researcher(
      "Bao Tran",
      w1029,
      topics = Seq("Query optimization", "Database systems"),
      venues = Seq("SIGMOD")
    )
  private val chen =
    researcher(
      "Chen Wei",
      w1029,
      topics = Seq("Graph neural networks", "Molecular property prediction")
    )
  private val dana =
    researcher(
      "Dana Kowalski",
      w1029,
      topics = Seq("Radiation-induced soft errors", "GPU reliability")
    )
  private val elif =
    researcher("Elif Sahin", w1029, topics = Seq("Database systems", "Transaction processing"))
  private val gnnCommunity =
    community("gnn", "Alice Moreau", w1029, Seq("Chen Wei"), Seq("Graph neural networks"))
  private val dbCommunity =
    community(
      "db",
      "Bao Tran",
      w1029,
      Seq("Elif Sahin"),
      Seq("Database systems", "Query optimization")
    )
  private val relCommunity =
    community("rel", "Dana Kowalski", w1029, Nil, Seq("GPU reliability", "Soft errors"))
  private val aliceBao = path("alice-bao", "Alice Moreau", "Bao Tran", w1029)
  private val chenElif = path("chen-elif", "Chen Wei", "Elif Sahin", w1029, via = Some("Bao Tran"))
  private val danaAlice = path("dana-alice", "Dana Kowalski", "Alice Moreau", w1029, via = None)
  private val molecules =
    paper(
      "mp",
      "Message passing on molecular graphs",
      Some(2021),
      Some("NeurIPS"),
      Seq("Graph neural networks")
    )
  private val joins =
    paper("jo", "Cost-based join ordering for query optimization", Some(2015), Some("SIGMOD"))
  private val softErrors = paper("se", "Soft errors in GPU caches", Some(2018), Some("DSN"))
  private val gnnTopic =
    topic("gnn", Seq("Graph neural networks", "Geometric deep learning"), Seq("Example University"))
  private val qoTopic =
    topic("qo", Seq("Query optimization", "Database systems"), Seq("Institute of Data"))
  private val relTopic = topic("rel", Seq("Hardware reliability", "Soft errors"))

  private val smokeFixture = Vector(
    aliceEarly,
    aliceLate,
    bao,
    chen,
    dana,
    elif,
    gnnCommunity,
    dbCommunity,
    relCommunity,
    aliceBao,
    chenElif,
    danaAlice,
    molecules,
    joins,
    softErrors,
    gnnTopic,
    qoTopic,
    relTopic
  )

  private lazy val smoke: TestLoad = {
    val l = new TestLoad(embedder, TemplateRenderer)
    assertEquals(l.load(smokeFixture), smokeFixture.size)
    l
  }

  private def ids(r: Vector[(VectorMatch, SemanticSummary)]) = r.map(_._2.summaryId)
  private def eq(k: String, v: String) = MetadataFilter.Eq(k, MetadataValue.Str(v))
  private def num(k: String, v: Int) = MetadataFilter.Eq(k, MetadataValue.Num(v.toDouble))

  test("smoke fixture: index counts per index") {
    assertEquals(
      Vector(
        ResearcherProfile,
        CollaborationCommunity,
        CollaborationPath,
        PaperAbstract,
        TopicInstitutionSummary
      )
        .map(smoke.index.count),
      Vector(6, 3, 3, 3, 3)
    )
  }

  test("researcher neighbours by topic: graph neural networks -> Alice (2010-2019), Chen") {
    val top = smoke.nearest(ResearcherProfile, "graph neural networks", 2)
    assertEquals(ids(top).toSet, Set(aliceEarly.summaryId, chen.summaryId))
    val db = smoke.nearest(ResearcherProfile, "database systems and transaction processing", 2)
    assertEquals(ids(db), Vector(elif.summaryId, bao.summaryId))
    val rel = smoke.nearest(ResearcherProfile, "soft errors GPU reliability", 1)
    assertEquals(ids(rel), Vector(dana.summaryId))
  }

  test("researcher filter: only that researcher's profiles; the later window ranks first") {
    val f = Some(eq("researcherId", researcherId("Alice Moreau")))
    val got = smoke.nearest(ResearcherProfile, "large language models", 10, f)
    assertEquals(ids(got), Vector(aliceLate.summaryId, aliceEarly.summaryId))
  }

  test("window filter: windowStart >= 2020 and windowEnd <= 2019 pick one Alice profile each") {
    val late = smoke.nearest(
      ResearcherProfile,
      "Alice Moreau",
      10,
      Some(MetadataFilter.Gte("windowStart", 2020))
    )
    assertEquals(ids(late), Vector(aliceLate.summaryId))
    val early = smoke.nearest(
      ResearcherProfile,
      "Alice Moreau",
      10,
      Some(MetadataFilter.Lte("windowEnd", 2019))
    )
    assertEquals(ids(early), Vector(aliceEarly.summaryId))
    val exact = smoke.nearest(
      ResearcherProfile,
      "Alice Moreau",
      10,
      Some(MetadataFilter.And(Vector(num("windowStart", 2010), num("windowEnd", 2029))))
    )
    assert(!ids(exact).contains(aliceEarly.summaryId) && !ids(exact).contains(aliceLate.summaryId))
  }

  test("document type filter: the index's own type matches all; another type matches none") {
    assertEquals(
      smoke
        .nearest(
          ResearcherProfile,
          "anything here",
          10,
          Some(eq("documentType", "researcher-profile"))
        )
        .size,
      6
    )
    assertEquals(
      smoke
        .nearest(ResearcherProfile, "anything here", 10, Some(eq("documentType", "paper-abstract")))
        .size,
      0
    )
    assertEquals(
      smoke
        .nearest(PaperAbstract, "anything here", 10, Some(eq("documentType", "paper-abstract")))
        .size,
      3
    )
  }

  test("community neighbours: by topic and by member researcher") {
    assertEquals(
      ids(smoke.nearest(CollaborationCommunity, "graph neural networks community", 1)),
      Vector(gnnCommunity.summaryId)
    )
    assertEquals(
      ids(smoke.nearest(CollaborationCommunity, "query optimization", 1)),
      Vector(dbCommunity.summaryId)
    )
    val anchored = smoke.nearest(
      CollaborationCommunity,
      "community",
      10,
      Some(eq("researcherId", researcherId("Bao Tran")))
    )
    assertEquals(ids(anchored), Vector(dbCommunity.summaryId))
  }

  test("path neighbours: by endpoint names, and filtered by a researcher on the path") {
    assertEquals(
      ids(smoke.nearest(CollaborationPath, "collaboration between Chen Wei and Elif Sahin", 1)),
      Vector(chenElif.summaryId)
    )
    assertEquals(
      ids(smoke.nearest(CollaborationPath, "Alice Moreau Bao Tran", 1)),
      Vector(aliceBao.summaryId)
    )
    val withDana = smoke.nearest(
      CollaborationPath,
      "collaboration",
      10,
      Some(eq("researcherIds", researcherId("Dana Kowalski")))
    )
    assertEquals(ids(withDana), Vector(danaAlice.summaryId))
  }

  test("paper and topic neighbours, with a year filter") {
    assertEquals(
      ids(smoke.nearest(PaperAbstract, "join ordering in query optimization", 1)),
      Vector(joins.summaryId)
    )
    assertEquals(
      ids(smoke.nearest(PaperAbstract, "GPU soft errors", 1)),
      Vector(softErrors.summaryId)
    )
    val recent =
      smoke.nearest(PaperAbstract, "query optimization", 10, Some(MetadataFilter.Gte("year", 2020)))
    assertEquals(ids(recent), Vector(molecules.summaryId))
    assertEquals(
      ids(smoke.nearest(TopicInstitutionSummary, "geometric deep learning on graphs", 1)),
      Vector(gnnTopic.summaryId)
    )
    assertEquals(
      ids(smoke.nearest(TopicInstitutionSummary, "soft errors in hardware", 1)),
      Vector(relTopic.summaryId)
    )
    assertEquals(
      ids(smoke.nearest(TopicInstitutionSummary, "Institute of Data", 1)),
      Vector(qoTopic.summaryId)
    )
  }

  test("retriever over all five indexes: GNN subjects first, every hit admitted, same model only") {
    val spec = EmbeddingModels.localHash(1024).toOption.get
    val r = new SemanticRetriever(smoke.index, smoke.objects, embedder, spec, id => Right(id))
    val c =
      r.retrieveInRun("graph neural networks", Fixtures.Run, all, 3).fold(e => fail(e), identity)
    assertEquals(c.rejected, Vector.empty)
    val gnnIds = Set(aliceEarly, chen, gnnCommunity, molecules, gnnTopic).map(_.summaryId)
    assert(
      c.hits.take(4).forall(h => gnnIds.contains(h.summaryId)),
      c.hits.map(_.excerpt).mkString("\n")
    )
    val other = new SemanticRetriever(
      smoke.index,
      smoke.objects,
      LocalHashEmbedder.of(512).toOption.get,
      spec,
      id => Right(id)
    )
    assert(
      other.retrieveInRun("x y", Fixtures.Run, all, 3).isLeft,
      "an embedder that is not the spec's is refused"
    )
  }

  private val all = Vector(
    ResearcherProfile,
    CollaborationCommunity,
    PaperAbstract,
    CollaborationPath,
    TopicInstitutionSummary
  )

  // ---- the real Phase 7 sample -----------------------------------------------------------------
  private lazy val real: TestLoad = {
    val l = new TestLoad(embedder, TemplateRenderer)
    l.load(Fixtures.realSample)
    l
  }

  test("real sample: the evaluation set is the vendored file with the pinned sha256") {
    assertEquals(
      Fixtures.sha256Hex(Fixtures.realSampleBytes),
      "5b474b7f6efb90d98c1664910a801f6a192ebbb3f1db5f8a38be8d8825fdcd06"
    )
    assertEquals(Fixtures.realSample.size, 368)
  }

  test("real sample: index counts 207 / 66 / 86 / 9 / 0") {
    assertEquals(all.map(real.index.count), Vector(207, 66, 86, 9, 0))
  }

  /** recall@k of `queries` (query, filter, expected predicate on a summary in the top k); each miss
    * is printed with the top 2.
    */
  private def recallAt(
      k: Int,
      index: String,
      queries: Vector[(String, Option[MetadataFilter], SemanticSummary => Boolean)]
  ): (Int, Int) = {
    val misses = queries.filterNot { (q, f, ok) =>
      real.nearest(index, q, k, f).exists(x => ok(x._2))
    }
    misses.foreach { (q, f, _) =>
      val top = real.nearest(index, q, 2, f).map(x => s"${x._1.distance} ${x._2.summaryId}")
      println(s"SMOKE miss@$k in $index: query=[$q] top=${top.mkString(" | ")}")
    }
    (queries.size - misses.size, queries.size)
  }

  // Paper baselines on the fixed sample (observed in P8-WO-02; a lower value is a regression).
  private val PaperExactAt1 = 78
  private val PaperSameTitleAt1 = 85
  private val PaperExactAt3 = 86

  private def recallAt1(
      index: String,
      queries: Vector[(String, Option[MetadataFilter], SemanticSummary => Boolean)]
  ): (Int, Int) = recallAt(1, index, queries)

  private def report(name: String, r: (Int, Int), k: Int = 1): Unit =
    println(f"SMOKE $name recall@$k = ${r._1}/${r._2} (${r._1.toDouble / r._2}%.4f)")

  // P8-REPAIR-02 (P8-WO-03 observation, TestLoad drift): the mirror writes the metadata keys that
  // storage's VectorLoad.metadata writes, so rag tests can filter on componentId, source and
  // venueId. Expected sets are computed from the summaries, not from TestLoad.
  test("smoke fixture: componentId and source filters (keys storage writes) are exact") {
    val comp = aliceEarly.sourceEvidenceIds.find(IdFormat.isComponentId).get
    assertEquals(
      ids(smoke.nearest(ResearcherProfile, "researcher", 10, Some(eq("componentId", comp)))),
      Vector(aliceEarly.summaryId)
    )
    assertEquals(
      ids(smoke.nearest(PaperAbstract, "paper", 10, Some(eq("source", "dblp")))).toSet,
      Set(molecules, joins, softErrors).map(_.summaryId)
    )
    assertEquals(
      ids(
        smoke.nearest(TopicInstitutionSummary, "topic", 10, Some(eq("source", "openalex")))
      ).toSet,
      Set(gnnTopic, qoTopic, relTopic).map(_.summaryId)
    )
    assertEquals(
      smoke.nearest(PaperAbstract, "paper", 10, Some(eq("source", "openalex"))),
      Vector()
    )
  }

  test("real sample: componentId, source and venueId filters (keys storage writes) are exact") {
    def exact(index: String, key: String, groups: Map[String, Vector[String]]): Int = {
      groups.foreach { (value, expected) =>
        val got = real.nearest(index, "summary", 1000, Some(eq(key, value)))
        assertEquals(ids(got).toSet, expected.toSet, s"$key=$value")
      }
      groups.values.map(_.size).sum
    }
    val profiles = Fixtures.realSample.filter(_.kind == SummaryKind.RESEARCHER_PROFILE)
    val papers = Fixtures.realSample.filter(s =>
      s.kind == SummaryKind.PAPER_OR_TOPIC && s.subjectIds.forall(IdFormat.isWorkId)
    )
    def by(xs: Vector[SemanticSummary], f: SemanticSummary => Option[String]) =
      xs.flatMap(s => f(s).map(_ -> s.summaryId)).groupMap(_._1)(_._2)
    val comps = exact(
      ResearcherProfile,
      "componentId",
      by(profiles, _.sourceEvidenceIds.find(IdFormat.isComponentId))
    )
    val sources =
      exact(PaperAbstract, "source", by(papers, s => s.facts.find(_.key == "source").map(_.value)))
    val venues =
      exact(PaperAbstract, "venueId", by(papers, _.sourceEvidenceIds.find(IdFormat.isVenueId)))
    // the counts P8-WO-03 measured against storage's real loader (G4e / TestLoad observation)
    assertEquals((comps, sources, venues), (207, 86, 68))
    println(s"SMOKE metadata filters: componentId=$comps source=$sources venueId=$venues vectors")
  }

  test("real sample: researcher by display name, recall@1 = 1.0") {
    val names = Fixtures.realSample
      .filter(_.kind == SummaryKind.RESEARCHER_PROFILE)
      .map(fact(_, "displayName"))
      .distinct
    val r = recallAt1(
      ResearcherProfile,
      names.map(n => (s"Researcher profile: $n.", None, s => fact(s, "displayName") == n))
    )
    report("researcher-name", r)
    assertEquals(r._1, r._2)
  }

  test("real sample: researcher by name with a window filter finds that window's profile") {
    val profiles = Fixtures.realSample.filter(_.kind == SummaryKind.RESEARCHER_PROFILE)
    val r = recallAt1(
      ResearcherProfile,
      profiles.map { p =>
        val w = p.window.get
        val f =
          MetadataFilter.And(Vector(num("windowStart", w.startYear), num("windowEnd", w.endYear)))
        (
          s"Researcher profile: ${fact(p, "displayName")}.",
          Some(f),
          s => fact(s, "displayName") == fact(p, "displayName") && s.window == p.window
        )
      }
    )
    report("researcher-name+window", r)
    assertEquals(r._1, r._2)
  }

  test("real sample: paper by title, community by anchor and window, path by endpoints") {
    // The sample holds several papers twice, once from crossref and once from openalex (works the
    // pipeline did not merge), with the same title up to case (for example "Symbolic timing
    // verification of timing diagrams using Presburger formulas") or a short form ("Interval
    // scheduling" and "Interval Scheduling: Fine-Grained Code Scheduling for Embedded Systems").
    // Their texts are near-identical, so the other record can rank first. Observed: recall@1 of
    // the exact summary 78/86, of the same paper (title up to case, and year) 85/86, and recall@3
    // of the exact summary 86/86. These are baselines: a lower value is a regression.
    val papers = Fixtures.realSample.filter(_.kind == SummaryKind.PAPER_OR_TOPIC)
    val titleQueries = papers.map(p =>
      (
        s"Representative paper: \"${fact(p, "title")}\".",
        None,
        (s: SemanticSummary) => s.summaryId == p.summaryId
      )
    )
    def norm(s: SemanticSummary) =
      (fact(s, "title").toLowerCase(java.util.Locale.ROOT).trim, fact(s, "year"))
    val samePaperQueries = papers.map(p =>
      (
        s"Representative paper: \"${fact(p, "title")}\".",
        None,
        (s: SemanticSummary) => norm(s) == norm(p)
      )
    )
    val pr1 = recallAt(1, PaperAbstract, titleQueries)
    report("paper-title(exact summary)", pr1)
    val pn1 = recallAt(1, PaperAbstract, samePaperQueries)
    report("paper-title(same title and year)", pn1)
    val pr3 = recallAt(3, PaperAbstract, titleQueries)
    report("paper-title(exact summary)", pr3, 3)
    assert(pr1._1 >= PaperExactAt1, pr1.toString)
    assert(pn1._1 >= PaperSameTitleAt1, pn1.toString)
    assert(pr3._1 >= PaperExactAt3, pr3.toString)
    val comms = Fixtures.realSample.filter(_.kind == SummaryKind.COMMUNITY)
    val cr = recallAt1(
      CollaborationCommunity,
      comms.map { c =>
        val w = c.window.get
        (
          s"Collaboration community including ${fact(c, "anchorName")}.",
          Some(
            MetadataFilter.And(Vector(num("windowStart", w.startYear), num("windowEnd", w.endYear)))
          ),
          s => fact(s, "anchorName") == fact(c, "anchorName") && s.window == c.window
        )
      }
    )
    report("community-anchor+window", cr)
    assertEquals(cr._1, cr._2)
    val paths = Fixtures.realSample.filter(_.kind == SummaryKind.COLLABORATION_PATH)
    val ptr = recallAt1(
      CollaborationPath,
      paths.map { p =>
        val text = EmbeddingTemplates.render(p).toOption.get.document.text
        (text, None, s => s.summaryId == p.summaryId)
      }
    )
    report("path-own-text", ptr)
    assertEquals(ptr._1, ptr._2)
  }
}
