package org.scholarchain.rag.runtime

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Paths}

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.rag.context.SemanticRetriever
import org.scholarchain.rag.llm.*
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.Tables

/** Phase 9 repair 01 (rag-engineer): one feature test per repaired finding, written before the fix
  * against the public API (the end-to-end workflow over the vendored Phase 7 sample, the verifier,
  * the template set and the audit store), so each failed before the repair and passes after it.
  *
  * Source of the expected values: the vendored Phase 7 sample (`fixtures/p7-wo-02b`, run
  * `run-9e35908d2405e70f02d7e11b7fb56137`): `neptune/Researcher` (the two "Ying Liu" nodes, K.
  * Sakallah), `neptune/AFFILIATED_WITH` (Carnegie Mellon University `ror:05x2bcf33`: 1982-2024,
  * 1996-2026, 2018-2018), `jsonl/bridges` (every 1996-2009 bridgeScore is 0).
  */
class Repair01Spec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(600, "s")

  private val bryant = "orcid:0000-0001-5024-6613"
  private val seshia = "orcid:0000-0001-6190-8707"
  private val sakallah = "orcid:0000-0002-5819-9089"
  private val yingLiu =
    Vector("scid-v1:15a56ba15e31b6db44e9bc4129da99f7", "scid-v1:e44d1132b3f49a0824d1a7158418500c")
  private val pathQuestion =
    "How are Randal E. Bryant and Sanjit A. Seshia connected between 1996 and 2009?"

  private def sample() = RuntimeFixtures.sample(withSemantic = false)

  private def facts(o: RagOutcome): Vector[(String, EvidenceFact)] =
    o.bundle.toVector
      .flatMap(_.graphEvidence)
      .flatMap(i => EvidenceFact.decode(i).map(i.evidenceId -> _))

  private def ranking(o: RagOutcome): Option[RankingFact] =
    facts(o).collectFirst { case (_, r: RankingFact) => r }

  /** The local model's claims plus `extra`, built from the synthesis input. */
  private def withExtra(extra: SynthesisInput => Vector[ClaimDraft]): ScriptedModel =
    ScriptedModel.synthesis { r =>
      val in = Contracts.parse[SynthesisInput](r.inputJson).toOption.get
      val good =
        Contracts.parse[SynthesisOutput](ScriptedModel.Local(r).toOption.get).toOption.get.claims
      Right(ScholarPickler.write(SynthesisOutput(good ++ extra(in))))
    }

  private def idOf(in: SynthesisInput)(p: EvidenceFact => Boolean): String =
    in.graphEvidence.find(v => p(v.fact)).get.evidenceId

  private def identityOf(in: SynthesisInput, rid: String): String =
    idOf(in) { case f: IdentityFact => f.researcherId == rid; case _ => false }

  private def pathOf(in: SynthesisInput): String =
    idOf(in) { case _: PathFact => true; case _ => false }

  private def who(rid: String, n: String) =
    ClaimAssertion(AssertionKind.IDENTITY, researcherId = Some(rid), value = Some(n))

  private def extraStatuses(o: RagOutcome, n: Int): Vector[(String, VerificationStatus)] =
    o.claims.takeRight(n).map(c => (c.draft.text, c.status))

  // ---- P9-F01 ------------------------------------------------------------------------------------

  test(
    "P9-F01: claim text is bound to its verified assertions: a false relation, a superlative, an invented ID, a number word or an unasserted name is not VERIFIED"
  ) {
    val texts = Vector(
      "Randal E. Bryant and Sanjit A. Seshia have never collaborated.",
      "Randal E. Bryant is the strongest bridge between collaboration communities.",
      "Randal E. Bryant is in community comm-v1:00000000000000000000000000000000.",
      "Randal E. Bryant has two hundred distinct coauthors.",
      "Randal E. Bryant is researcher orcid:0000-0001-6190-8707.",
      "Randal E. Bryant mentors Sanjit A. Seshia."
    )
    val o = sample().ask(
      pathQuestion,
      withExtra(in =>
        texts.map(t =>
          ClaimDraft(
            t,
            Vector(pathOf(in), identityOf(in, bryant)),
            Vector(who(bryant, "Randal E. Bryant"))
          )
        )
      )
    )
    assert(!o.abstained, o.abstentionReason.toString)
    val got = extraStatuses(o, texts.size)
    got.foreach((t, s) =>
      assert(
        !Set(VerificationStatus.VERIFIED, VerificationStatus.PARTIALLY_SUPPORTED)(s),
        s"$s: $t"
      )
    )
    texts.foreach(t => assert(!o.response.answer.summary.contains(t), t))
    // controls: every claim the local rules write is still VERIFIED (not weakened)
    val local = o.claims.dropRight(texts.size)
    assert(local.nonEmpty)
    local.foreach(c =>
      assertEquals(c.status, VerificationStatus.VERIFIED, c.draft.text + c.reasons)
    )
  }

  // ---- P9-F06 / O1 -------------------------------------------------------------------------------

  test(
    "P9-F06: a claim with no assertion, or a descriptive claim that states a graph relation, is removed; a descriptive semantic claim stays PARTIALLY_SUPPORTED"
  ) {
    val text = "Randal E. Bryant and Sanjit A. Seshia have never collaborated."
    val o = RuntimeFixtures
      .sample()
      .ask(
        pathQuestion,
        withExtra { in =>
          val sem = in.semanticContext.toVector.flatMap(_.hits).map(_.evidenceId).take(1)
          Vector(
            ClaimDraft(text, Vector(pathOf(in)), Vector.empty),
            ClaimDraft(text, sem, Vector(ClaimAssertion(AssertionKind.DESCRIPTION))),
            ClaimDraft(
              "Randal E. Bryant is the most connected researcher.",
              sem,
              Vector(ClaimAssertion(AssertionKind.DESCRIPTION))
            )
          )
        }
      )
    val got = extraStatuses(o, 3).map(_._2)
    got.foreach(s =>
      assert(Set(VerificationStatus.UNSUPPORTED, VerificationStatus.CONFLICTING)(s), got.toString)
    )
    assert(!o.response.answer.summary.contains(text), o.response.answer.summary)
    val descriptive = o.claims
      .filter(_.draft.assertions.map(_.kind) == Vector(AssertionKind.DESCRIPTION))
      .dropRight(2)
    assert(descriptive.nonEmpty, "the local descriptive semantic claim")
    descriptive.foreach(c =>
      assertEquals(c.status, VerificationStatus.PARTIALLY_SUPPORTED, c.reasons.toString)
    )
  }

  // ---- P9-F02 ------------------------------------------------------------------------------------

  test(
    "P9-F02: a name the planner cannot read (lower case, unquoted 'Family, Given', all capitals, surname only) is resolved or abstains; it never becomes a global ranking"
  ) {
    Vector("ying liu", "Liu, Ying", "YING LIU", "Liu").foreach { f =>
      val o = sample().ask(s"How many distinct coauthors does $f have between 2010 and 2029?")
      assert(o.abstained, s"$f: answered ${o.response.answer.summary.take(200)}")
      assertEquals(ranking(o), None, f)
      assert(o.response.answer.researchers.isEmpty, f)
      val text = (o.response.answer.summary +: o.response.claims.map(_.text)).mkString(" ")
      if (f != "Liu") yingLiu.foreach(id => assert(text.contains(id), s"$f: $id not named"))
    }
    // control: a ranking question that names nobody still answers
    val r = sample().ask("Who has the most distinct coauthors between 2010 and 2029?")
    assert(!r.abstained, r.abstentionReason.toString)
    assert(ranking(r).isDefined)
  }

  // ---- P9-F08 ------------------------------------------------------------------------------------

  private def industrySample() = {
    val s = sample()
    val topic = "topic-v1:" + Hashing.hash32("repair01-f08", "industry-4.0").take(32)
    s.graph.addNode(
      topic,
      "Topic",
      "label" -> GraphValue.GString("Industry 4.0 Design"),
      "normalizedLabel" -> GraphValue.GString("industry 4 0 design"),
      "runId" -> GraphValue.GString(RuntimeFixtures.Run)
    )
    s.graph.addRel(
      "ge-v1:" + Hashing.hash32("repair01-f08-edge", topic).take(32),
      "doi:10.1145/775832.775945",
      topic,
      "HAS_TOPIC"
    )
    s
  }

  private val industryQuestion =
    "Who has the most distinct coauthors on \"Industry 4.0 Design\" between 1996 and 2009?"

  test(
    "P9-F08: numbers inside the echoed topic filter are backed by the filter; another number added to the ranking claim is not"
  ) {
    val o = industrySample().ask(industryQuestion)
    val claim = o.claims.find(_.draft.assertions.exists(_.kind == AssertionKind.CANDIDATE_COUNT))
    assert(claim.isDefined, o.abstentionReason.toString)
    assertEquals(claim.get.status, VerificationStatus.VERIFIED, claim.get.reasons.mkString("; "))
    // a model that appends an unbacked number next to the filter is caught
    val smuggle = ScriptedModel.synthesis { r =>
      val out = Contracts.parse[SynthesisOutput](ScriptedModel.Local(r).toOption.get).toOption.get
      Right(ScholarPickler.write(SynthesisOutput(out.claims.map { c =>
        if (c.assertions.exists(_.kind == AssertionKind.CANDIDATE_COUNT))
          c.copy(text = c.text.replace("industry 4 0 design'", "industry 4 0 design' 77"))
        else c
      })))
    }
    val bad = industrySample().ask(industryQuestion, smuggle)
    val badClaim =
      bad.claims.find(_.draft.assertions.exists(_.kind == AssertionKind.CANDIDATE_COUNT)).get
    assert(badClaim.draft.text.contains(" 77"), badClaim.draft.text)
    assertEquals(badClaim.status, VerificationStatus.UNSUPPORTED)
  }

  // ---- P9-F12 ------------------------------------------------------------------------------------

  test(
    "P9-F12: a ranking of maxRankingResults (20) researchers gets a valid synthesis output and is stated"
  ) {
    val o = RuntimeFixtures
      .sample()
      .ask("Who are the top 20 researchers by number of distinct coauthors between 2010 and 2029?")
    assert(!o.abstained, o.abstentionReason.toString)
    val r = ranking(o).get
    assertEquals(r.entries.size, 20)
    o.claims.foreach(c => assert(c.draft.assertions.size <= SynthesisOutput.MaxAssertionsPerClaim))
    val rankIds = facts(o).collect { case (id, _: RankingFact) => id }.toSet
    val stated = o.claims.filter(c =>
      c.status == VerificationStatus.VERIFIED && c.draft.evidenceIds.exists(rankIds)
    )
    r.entries.foreach(e =>
      assert(
        stated.exists(
          _.draft.assertions.exists(a =>
            a.kind == AssertionKind.RANK && a.researcherId.contains(e.researcherId)
          )
        ),
        e.toString
      )
    )
  }

  test(
    "P9-F12: the output budget holds a 20-entry bridge ranking with its metric and bridge claims"
  ) {
    val o = RuntimeFixtures
      .sample()
      .ask(
        "Who are the top 20 strongest bridges between collaboration communities between 1996 and 2009?"
      )
    assert(!o.abstained, o.abstentionReason.toString)
    assertEquals(ranking(o).get.entries.size, 20)
  }

  // ---- P9-F03 ------------------------------------------------------------------------------------

  test("QuestionCoverage: the benchmark wording of ordinary questions leaves no unread word") {
    Vector(
      "Who has the most distinct coauthors between 2010 and 2029?",
      "Which researchers have the broadest collaboration networks between 1996 and 2009?",
      "Who are the top 5 researchers by number of distinct coauthors from 1960 to 1995?",
      "Which researchers published papers with the largest author teams between 2010 and 2029?",
      "What is the largest team size of Yao-Wen Chang between 2010 and 2029, and which paper produced it?",
      "Which collaboration community does R.K. Brayton belong to between 1996 and 2009?",
      "Show the evidence that Randal E. Bryant worked with Sanjit A. Seshia between 1996 and 2009.",
      "How did the collaboration breadth of Yao-Wen Chang change over time?"
    ).foreach { q =>
      val o = sample().ask(q)
      assertEquals(o.plan.map(QuestionCoverage.unread(q, _)), Some(Vector.empty[String]), q)
    }
    val p = sample()
      .ask("How many distinct coauthors does Liu, Ying have between 2010 and 2029?")
      .plan
      .get
    assertEquals(
      QuestionCoverage.probes(
        QuestionCoverage
          .unread("How many distinct coauthors does Liu, Ying have between 2010 and 2029?", p)
      ),
      Vector("Liu, Ying")
    )
  }

  test(
    "P9-F03: a lower-case topic is applied as a filter; words the planner did not read never yield an unfiltered ranking presented as filtered"
  ) {
    val o = sample().ask(
      "Which researchers have the broadest collaboration networks in low power high performance VLSI design between 2010 and 2029?"
    )
    assert(!o.abstained, o.abstentionReason.toString)
    val r = ranking(o).get
    assert(
      r.filters.exists(_.contains("low power high performance vlsi design")),
      r.filters.toString
    )
    assert(o.plan.get.operations.contains(QueryOperation.TOPIC_FILTER))
    val all =
      ranking(sample().ask("Who has the most distinct coauthors between 2010 and 2029?")).get
    assert(r.candidateCount < all.candidateCount, s"${r.candidateCount} vs ${all.candidateCount}")
    // words that no rule reads: the ranking is not presented as filtered (a gap note says so)
    val u = sample().ask(
      "Who has the most distinct coauthors among zebra wranglers between 2010 and 2029?"
    )
    if (!u.abstained) {
      assert(ranking(u).forall(_.filters.isEmpty))
      assert(u.gaps.exists(_.contains("not read")), u.gaps.toString)
      assert(u.response.answer.summary.contains("not read"), u.response.answer.summary)
    }
  }

  // ---- P9-F04 ------------------------------------------------------------------------------------

  test("P9-F04: 'connected component' selects COMPONENT_LOOKUP only, not SHORTEST_PATH") {
    val o = sample().ask(
      "Which connected component is Randal E. Bryant in between 1996 and 2009, and how large is it?"
    )
    val ops = o.plan.get.operations
    assert(ops.contains(QueryOperation.COMPONENT_LOOKUP), ops.toString)
    assert(!ops.contains(QueryOperation.SHORTEST_PATH), ops.toString)
    assert(!o.abstained, o.abstentionReason.toString)
    assert(facts(o).exists {
      case (_, c: ComponentFact) => c.researcherId == bryant; case _ => false
    })
    // "connected" alone still asks for a path
    assert(sample().ask(pathQuestion).plan.get.operations.contains(QueryOperation.SHORTEST_PATH))
  }

  // ---- P9-F05 ------------------------------------------------------------------------------------

  test(
    "P9-F05: an institution filter counts an affiliation only when its years overlap the window; an affiliation without years is excluded with a gap note"
  ) {
    val q =
      "Which researchers affiliated with Carnegie Mellon University have the most distinct coauthors between 1996 and 2009?"
    val o = sample().ask(q)
    assert(!o.abstained, o.abstentionReason.toString)
    val r = ranking(o).get
    assert(!r.entries.exists(_.researcherId == sakallah), r.entries.toString)
    assertEquals(r.candidateCount, 2)
    // an affiliation with no years: not counted, and the answer says so
    val s = sample()
    s.graph.addRel(
      "ge-v1:" + Hashing.hash32("repair01-f05", "no-years").take(32),
      seshia,
      "ror:05x2bcf33",
      "AFFILIATED_WITH",
      "runId" -> GraphValue.GString(RuntimeFixtures.Run)
    )
    val n = s.ask(q)
    val nr = ranking(n).get
    assert(!nr.entries.exists(_.researcherId == seshia), nr.entries.toString)
    assert(n.gaps.exists(_.contains("no affiliation years")), n.gaps.toString)
  }

  // ---- P9-F14 ------------------------------------------------------------------------------------

  test("P9-F14: a ranking whose listed values tie states the tie instead of implying an order") {
    val o = sample().ask(
      "Who are the strongest bridges between collaboration communities between 1996 and 2009?"
    )
    assert(!o.abstained, o.abstentionReason.toString)
    val r = ranking(o).get
    assertEquals(r.metric, "BRIDGE_SCORE")
    assertEquals(r.entries.map(_.value).distinct, Vector(0.0))
    val claim =
      o.claims.find(_.draft.assertions.exists(_.kind == AssertionKind.CANDIDATE_COUNT)).get
    assertEquals(claim.status, VerificationStatus.VERIFIED, claim.reasons.toString)
    assert(claim.draft.text.contains("tied at 0"), claim.draft.text)
    assert(
      "(?i)\\btie".r.findFirstIn(o.response.answer.summary).isDefined,
      o.response.answer.summary
    )
    // a false tie statement conflicts with the ranking fact
    val liar = ScriptedModel.synthesis { req =>
      val out = Contracts.parse[SynthesisOutput](ScriptedModel.Local(req).toOption.get).toOption.get
      Right(ScholarPickler.write(SynthesisOutput(out.claims.map { c =>
        if (c.assertions.exists(_.kind == AssertionKind.CANDIDATE_COUNT))
          c.copy(text = c.text.replace("tied at 0", "tied at 1"))
        else c
      })))
    }
    val bad = sample().ask(
      "Who are the strongest bridges between collaboration communities between 1996 and 2009?",
      liar
    )
    val badClaim =
      bad.claims.find(_.draft.assertions.exists(_.kind == AssertionKind.CANDIDATE_COUNT)).get
    assert(!badClaim.kept, badClaim.status.toString)
  }

  // ---- P9-F15 (LOW) -------------------------------------------------------------------------------

  test("P9-F15: a context budget that fits no evidence item abstains without a synthesis call") {
    val base = RuntimeFixtures.config()
    val tight = base.copy(retrieval = base.retrieval.copy(contextTokenBudget = 1000))
    val st = RagSettings.from(tight).toOption.get
    val s = RuntimeFixtures.sample(withSemantic = false)
    val m = ScriptedModel.synthesis(ScriptedModel.Local)
    val o = s
      .copy(settings = st)
      .ask(
        "Who are the top 10 researchers by number of distinct coauthors between 2010 and 2029?",
        m
      )
    assert(o.abstained, o.response.answer.summary)
    assert(o.abstentionReason.exists(_.contains("context budget")), o.abstentionReason.toString)
    assert(!m.requests.exists(_.task == ModelTask.SYNTHESIZE_ANSWER))
  }

  // ---- D1 ----------------------------------------------------------------------------------------

  test("D1: every graph template returns the run of what it reads, and the audit records it") {
    GraphTemplates.all.foreach(t => assert(t.text.contains("AS runId"), t.name))
    val o = sample().ask("Who has the most distinct coauthors between 2010 and 2029?")
    assert(!o.abstained)
    assert(
      o.audit.graphElementRunIds.contains(RuntimeFixtures.Run),
      o.audit.graphElementRunIds.toString
    )
  }

  // ---- D2 ----------------------------------------------------------------------------------------

  test(
    "D2: the audit schema title states what the record holds (the cleaned question in the plan)"
  ) {
    val root = Iterator
      .iterate(Paths.get(sys.props("user.dir")).toAbsolutePath)(_.getParent)
      .takeWhile(_ != null)
      .find(p => Files.exists(p.resolve("build.sbt")) && Files.isDirectory(p.resolve("prompts")))
      .get
    val s = ujson.read(
      new String(
        Files.readAllBytes(
          root.resolve(s"prompts/schemas/${RagVersions.QueryAuditSchema}.schema.json")
        ),
        StandardCharsets.UTF_8
      )
    )
    val title = s("title").str
    assert(!title.contains("no question"), title)
    assert(title.contains("cleaned question"), title)
    val o = sample().ask("How many distinct coauthors does Ying Liu have between 2010 and 2029?")
    assert(o.audit.plan.exists(_.question.contains("Ying Liu")))
  }

  // ---- O4 ----------------------------------------------------------------------------------------

  test("O4: a failed bundle write still persists the audit record, with the failure recorded") {
    val s = sample()
    val bundleTable = s.settings.tables.of(Tables.EvidenceBundle).toOption.get
    val failing = new KeyValueStore {
      def put(t: String, i: Item, c: PutCondition) =
        if (t == bundleTable) Left(StorageError.Transient("put", "injected bundle write fault"))
        else s.store.put(t, i, c)
      def get(t: String, k: ItemKey) = s.store.get(t, k)
      def batchGet(t: String, ks: Vector[ItemKey]) = s.store.batchGet(t, ks)
      def batchPut(t: String, is: Vector[Item]) = s.store.batchPut(t, is)
      def query(
          t: String,
          p: (String, AttributeValue),
          sp: Option[String],
          l: Int,
          sa: Option[ItemKey]
      ) =
        s.store.query(t, p, sp, l, sa)
    }
    val o = new CollaborationWorkflow(
      RagPorts(s.graph, failing, new LocalLanguageModel, None),
      s.settings
    )
      .answer(RagRequest("session-o4", pathQuestion))
    assert(o.auditStored.isLeft, "the outcome reports the failed bundle write")
    val audits = s.store.items(Tables.QuerySession)
    assertEquals(audits.size, 1)
    val stored = QueryAudit.read(audits.head.string(Tables.Record).get).toOption.get
    assert(stored.storeFaults.exists(_.contains("evidence bundle")), stored.storeFaults.toString)
  }

  // ---- deprecated API ----------------------------------------------------------------------------

  test("the deprecated SemanticRetriever.retrieve(query, indexIds, topK, filter) is removed") {
    assert(!classOf[SemanticRetriever].getMethods.exists(_.getName == "retrieve"))
  }
}
