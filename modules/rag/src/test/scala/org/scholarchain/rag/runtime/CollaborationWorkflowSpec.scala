package org.scholarchain.rag.runtime

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.rag.Fixtures
import org.scholarchain.rag.llm.*
import org.scholarchain.storage.api.schema.Tables

/** End to end on the vendored Phase 7 sample (graph, DynamoDB items, vectors) with the local model:
  * question to AnswerResponse and audit record.
  */
class CollaborationWorkflowSpec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(240, "s")

  private val bryant = "orcid:0000-0001-5024-6613"
  private val seshia = "orcid:0000-0001-6190-8707"

  private lazy val metrics: Vector[ujson.Value] =
    RuntimeFixtures.lines("researcher-metrics").map(ujson.read(_))

  private def metric(id: String, start: Int) =
    metrics.find(m => m("researcherId").str == id && m("windowStartYear").num.toInt == start).get

  private def facts(o: RagOutcome): Vector[EvidenceFact] =
    o.bundle.toVector.flatMap(_.graphEvidence).flatMap(EvidenceFact.decode)

  /** The checks every answered (not abstained) outcome must pass. */
  private def wellFormed(o: RagOutcome): Unit = {
    assert(Contracts.write(o.response).isRight, Contracts.write(o.response).left.toString)
    val b = o.bundle.get
    assert(Contracts.write(b).isRight)
    val ids = (b.graphEvidence ++ b.semanticContext).map(_.evidenceId).toSet
    o.response.claims.foreach { c =>
      assert(c.evidenceIds.forall(ids.contains), c.toString)
      if (
        c.verificationStatus == VerificationStatus.VERIFIED || c.verificationStatus == VerificationStatus.PARTIALLY_SUPPORTED
      )
        assert(c.evidenceIds.nonEmpty, c.toString)
    }
    // every number and path claim stated in the answer carries evidence IDs (gate)
    o.claims.filter(_.kept).foreach { v =>
      if (ClaimVerifier.numbers(v.draft.text).nonEmpty)
        assert(
          v.existingEvidenceIds.exists(id => b.graphEvidence.exists(_.evidenceId == id)),
          v.toString
        )
    }
    assert(
      b.graphEvidence.forall(_.evidenceType.isGraphFact) && b.semanticContext.forall(
        !_.evidenceType.isGraphFact
      )
    )
    assertEquals(o.audit.answerHash, Hashing.textHash(Contracts.write(o.response).toOption.get))
    assertEquals(o.auditStored, Right(()))
  }

  private def onlyTemplates(s: RuntimeFixtures.Sample): Unit =
    s.graph.queries.foreach(q => assert(GraphTemplates.byText(q.text).isDefined, q.text))

  test("ranking by distinct coauthors (C_r) over every researcher of 2010-2029") {
    val s = RuntimeFixtures.sample()
    val o = s.ask("Who has the most distinct coauthors between 2010 and 2029?")
    assert(!o.abstained, o.abstentionReason.toString)
    wellFormed(o)
    onlyTemplates(s)
    val expected = metrics
      .filter(_("windowStartYear").num.toInt == 2010)
      .sortBy(m => (-m("distinctCoauthorCount").num, m("researcherId").str))
      .take(10)
    val ranking = facts(o).collect { case r: RankingFact => r }.head
    assertEquals(
      (ranking.metric, ranking.window, ranking.candidateCount, ranking.complete),
      ("DISTINCT_COAUTHOR_COUNT", "2010-2029", 117, true)
    )
    assertEquals(ranking.entries.map(_.researcherId), expected.map(_("researcherId").str))
    assertEquals(ranking.entries.map(_.value), expected.map(_("distinctCoauthorCount").num))
    assertEquals(
      o.response.answer.researchers.map(_.researcherId),
      expected.map(_("researcherId").str)
    )
    o.response.answer.researchers.foreach { r =>
      val m = metric(r.researcherId, 2010)
      assertEquals(
        (r.distinctCoauthorCount, r.publicationCount, r.weightedDegree),
        (
          m("distinctCoauthorCount").num.toLong,
          m("publicationCount").num.toLong,
          m("weightedDegree").num
        )
      )
      assert(r.claimIds.nonEmpty)
    }
    val graphClaims =
      o.claims.filterNot(_.draft.assertions.exists(_.kind == AssertionKind.DESCRIPTION))
    assert(
      graphClaims.nonEmpty && graphClaims.forall(_.status == VerificationStatus.VERIFIED),
      o.claims.map(c => (c.status, c.reasons)).toString
    )
    assert(o.response.answer.summary.contains("Collaboration breadth"))
  }

  test("strongest repeated collaboration ranks by the weighted degree, not by distinct coauthors") {
    val o = RuntimeFixtures
      .sample()
      .ask("Which researchers have the strongest repeated collaboration between 1996 and 2009?")
    wellFormed(o)
    val r = facts(o).collect { case r: RankingFact => r }.head
    assertEquals(r.metric, "WEIGHTED_DEGREE")
    val expected = metrics
      .filter(_("windowStartYear").num.toInt == 1996)
      .sortBy(m => (-m("weightedDegree").num, m("researcherId").str))
      .take(10)
    assertEquals(r.entries.map(_.researcherId), expected.map(_("researcherId").str))
  }

  test("a named researcher's stored metrics, with metric version and run, verified") {
    val o = RuntimeFixtures
      .sample()
      .ask("How many distinct coauthors does Randal E. Bryant have between 1996 and 2009?")
    assert(!o.abstained, o.abstentionReason.toString)
    wellFormed(o)
    val m = facts(o).collect { case m: MetricFact => m }.head
    val stored = metric(bryant, 1996)
    assertEquals(
      (m.researcherId, m.window, m.distinctCoauthorCount),
      (bryant, "1996-2009", stored("distinctCoauthorCount").num.toLong)
    )
    assertEquals((m.metricVersion, m.runId), ("collaboration-metrics/1", RuntimeFixtures.Run))
    assert(
      facts(o).collect { case r: RankingFact => r }.isEmpty,
      "a named researcher is not ranked globally"
    )
    val c = o.claims.find(_.draft.assertions.exists(_.kind == AssertionKind.METRIC)).get
    assertEquals(c.status, VerificationStatus.VERIFIED)
    assert(
      c.draft.text.contains(s"${stored("distinctCoauthorCount").num.toLong} distinct coauthors"),
      c.draft.text
    )
    assertEquals(o.response.answer.researchers.map(_.researcherId), Vector(bryant))
    assert(o.audit.metricVersions.contains("collaboration-metrics/1"))
    assertEquals(o.audit.graphRunId, Some(RuntimeFixtures.Run))
    assertEquals(o.audit.resolvedResearcherIds, Vector(bryant))
  }

  test("shortest path: the stored Spark path evidence of the active run, every hop with support") {
    val o = RuntimeFixtures
      .sample()
      .ask(
        "What is the shortest coauthorship path between Randal E. Bryant and Sanjit A. Seshia between 1996 and 2009?"
      )
    wellFormed(o)
    val p = facts(o).collect { case p: PathFact => p }.head
    assertEquals(
      (p.origin, p.status, p.distance, p.hops.size),
      ("path-evidence", "FOUND", Some(1), 1)
    )
    assertEquals(p.hops.head.supportingWorkIds, Vector("doi:10.1145/775832.775945"))
    val c = o.claims.find(_.draft.assertions.exists(_.kind == AssertionKind.PATH_LENGTH)).get
    assertEquals(c.status, VerificationStatus.VERIFIED, c.toString)
    assert(
      o.bundle.get.graphEvidence.exists(i =>
        i.evidenceType == EvidenceType.GRAPH_PATH && i.graphPath.contains(Vector(bryant, seshia))
      )
    )
  }

  test(
    "shortest path without stored evidence: bounded template search with run-scoped hop support"
  ) {
    val s = RuntimeFixtures.sample()
    val o = s.ask(
      "What is the shortest path between Randal E. Bryant and Shuvendu K. Lahiri between 1996 and 2009?"
    )
    assert(!o.abstained, o.abstentionReason.toString)
    wellFormed(o)
    onlyTemplates(s)
    val p = facts(o).collect { case p: PathFact => p }.head
    assertEquals((p.origin, p.status, p.distance), ("graph-search", "FOUND", Some(1)))
    assert(p.hops.head.supportingWorkIds.nonEmpty)
    assert(
      o.claims
        .filter(_.kept)
        .forall(c =>
          c.status == VerificationStatus.VERIFIED || c.draft.assertions
            .exists(_.kind == AssertionKind.DESCRIPTION)
        )
    )
  }

  /** The stage directly, for identities the resolver would not accept (UNRESOLVED endpoints). */
  private def stagePath(a: String, b: String, depth: Int = 6): StageOutput = {
    val s = RuntimeFixtures.sample(withSemantic = false)
    val run = ActiveRun(RuntimeFixtures.Run, RuntimeFixtures.Snapshot)
    val stages = new GraphStages(
      new BoundedGraph(s.graph, 2000, () => System.nanoTime()),
      new RunScopedStore(s.store, s.settings.tables),
      s.settings,
      run
    )
    def id(x: String) = IdentityFact(
      x,
      x,
      x,
      x,
      "RESOLVED",
      "ID",
      1.0,
      "LINKED",
      "p",
      0.0,
      Vector.empty,
      0,
      Vector.empty,
      Vector.empty,
      Vector.empty,
      Vector.empty,
      RuntimeFixtures.Run
    )
    stages.path(id(a), id(b), RuntimeFixtures.W2, depth).fold(e => fail(e), identity)
  }

  test(
    "path stage: a stored two-hop path is used; the bounded search finds an unstored two-hop path"
  ) {
    val stored = stagePath(
      "scid-v1:b97f9f0688f221648795ef94939213ee",
      "scid-v1:f0ba2cb1f5a1e6d04e571384d6ce9d43"
    )
    val sp = stored.facts.collect { case p: PathFact => p }.head
    assertEquals(
      (sp.origin, sp.distance, sp.hops.map(_.toId).head),
      ("path-evidence", Some(2), "openalex:A5071709691")
    )
    val found = stagePath(
      "scid-v1:08509124b503d9d95ec0ac0436a989a4",
      "scid-v1:7f178bd0cc80ce71c49b0d129cfef58a"
    )
    val p = found.facts.collect { case p: PathFact => p }.head
    assertEquals((p.origin, p.status, p.distance), ("graph-search", "FOUND", Some(2)))
    assertEquals(p.hops.head.fromId, "scid-v1:08509124b503d9d95ec0ac0436a989a4")
    assertEquals(p.hops.last.toId, "scid-v1:7f178bd0cc80ce71c49b0d129cfef58a")
    assertEquals(p.hops(0).toId, p.hops(1).fromId)
    assert(p.hops.forall(_.supportingWorkIds.nonEmpty))
    // depth bound 1: no path within one hop (the search does not go further)
    val shallow = stagePath(
      "scid-v1:08509124b503d9d95ec0ac0436a989a4",
      "scid-v1:7f178bd0cc80ce71c49b0d129cfef58a",
      depth = 1
    )
    assertEquals(
      shallow.facts.collect { case p: PathFact => (p.status, p.depthBound) },
      Vector(("NO_PATH", 1))
    )
  }

  test("path search bound: a truncated expansion is BEYOND_SEARCH_BOUND, never NO_PATH") {
    val s = RuntimeFixtures.sample(limits = RagLimits(maxFrontierRows = 10), withSemantic = false)
    val run = ActiveRun(RuntimeFixtures.Run, RuntimeFixtures.Snapshot)
    val stages = new GraphStages(
      new BoundedGraph(s.graph, 2000, () => System.nanoTime()),
      new RunScopedStore(s.store, s.settings.tables),
      s.settings,
      run
    )
    // the researcher with the most coauthors in 2010-2029
    val hub = s.graph.rels
      .filter(r =>
        r.tpe == "COAUTHORED_WITH" && r.props
          .get("windowLabel")
          .contains(org.scholarchain.storage.api.GraphValue.GString("2010-2029"))
      )
      .flatMap(r => Vector(r.from, r.to))
      .groupBy(identity)
      .maxBy((k, v) => (v.size, k))
      ._1
    def id(x: String) = IdentityFact(
      x,
      x,
      x,
      x,
      "RESOLVED",
      "ID",
      1.0,
      "LINKED",
      "p",
      0.0,
      Vector.empty,
      0,
      Vector.empty,
      Vector.empty,
      Vector.empty,
      Vector.empty,
      RuntimeFixtures.Run
    )
    val out =
      stages.path(id(hub), id("orcid:0000-0002-1825-0097"), RuntimeFixtures.W3, 6).toOption.get
    assertEquals(out.facts.collect { case p: PathFact => p.status }, Vector("BEYOND_SEARCH_BOUND"))
    assert(out.gaps.exists(_.text.contains("no conclusion")))
  }

  test("no path: the stored NO_PATH result is stated with its depth bound") {
    val o = RuntimeFixtures
      .sample()
      .ask(
        "Is there a path between openalex:A5104065501 and orcid:0000-0002-0564-5719 between 1996 and 2009?"
      )
    wellFormed(o)
    val c = o.claims.find(_.draft.assertions.exists(_.kind == AssertionKind.NO_PATH)).get
    assertEquals(c.status, VerificationStatus.VERIFIED)
    assert(c.draft.text.contains("within 6 hops"))
  }

  test(
    "direct coauthors: each edge with its supporting works from edge-support under the active run"
  ) {
    val o = RuntimeFixtures
      .sample()
      .ask("Who are the coauthors of Randal E. Bryant between 1996 and 2009?")
    wellFormed(o)
    val edges = facts(o).collect { case e: CoauthorEdgeFact => e }
    assert(edges.nonEmpty)
    val support = RuntimeFixtures.lines("edge-support").map(ujson.read(_))
    edges.foreach { e =>
      val works = support.filter(_("edgeId").str == e.edgeId).map(_("workId").str).sorted
      assertEquals(e.supportingWorkIds, works.take(10))
      assertEquals(e.jointPublicationCount, works.size.toLong)
    }
    assert(
      o.claims
        .filter(_.draft.assertions.exists(_.kind == AssertionKind.COAUTHOR))
        .forall(_.status == VerificationStatus.VERIFIED)
    )
  }

  test("a graph edge without run-scoped support is withheld (fail closed)") {
    val s = RuntimeFixtures.sample()
    val physical = s.settings.tables.of(Tables.loaderTable("edge-support").get).toOption.get
    s.store.tables(physical).clear()
    val o = s.ask("Who are the coauthors of Randal E. Bryant between 1996 and 2009?")
    assert(facts(o).collect { case e: CoauthorEdgeFact => e }.isEmpty)
    assert(
      o.gaps.exists(_.contains("no edge-support record under the active run")),
      o.gaps.toString
    )
  }

  test(
    "communities and bridges: membership, sizes, neighbouring communities, degree apart from bridge importance"
  ) {
    val o = RuntimeFixtures
      .sample()
      .ask("Compare the communities of Randal E. Bryant and Sanjit A. Seshia between 1996 and 2009")
    wellFormed(o)
    val fs = facts(o)
    assertEquals(fs.collect { case c: CommunityFact => c.researcherId }.toSet, Set(bryant, seshia))
    assertEquals(fs.collect { case b: BridgeFact => b.researcherId }.toSet, Set(bryant, seshia))
    assert(fs.exists(_.isInstanceOf[NeighborCommunitiesFact]))
    val bridgeClaim = o.claims.find(_.draft.assertions.exists(_.kind == AssertionKind.BRIDGE)).get
    assertEquals(bridgeClaim.status, VerificationStatus.VERIFIED, bridgeClaim.toString)
    assert(
      bridgeClaim.draft.text.contains("collaboration breadth") && bridgeClaim.draft.text.contains(
        "bridge importance"
      )
    )
    assert(o.response.answer.summary.contains("not the same as a high direct degree"))
  }

  test("bridge ranking uses the stored bridge measure and reports the bridge records") {
    val o = RuntimeFixtures
      .sample()
      .ask(
        "Which researchers are the strongest bridges between collaboration communities between 2010 and 2029?"
      )
    wellFormed(o)
    val r = facts(o).collect { case r: RankingFact => r }.head
    assertEquals(r.metric, "BRIDGE_SCORE")
    assert(facts(o).collect { case b: BridgeFact => b }.nonEmpty)
  }

  test("temporal comparison: stored metrics of every configured window that has a record") {
    val o = RuntimeFixtures
      .sample()
      .ask("How did the collaboration of Randal E. Bryant change over time?")
    wellFormed(o)
    val windows = facts(o).collect { case m: MetricFact => m.window }.toSet
    val stored = metrics
      .filter(_("researcherId").str == bryant)
      .map(m => s"${m("windowStartYear").num.toInt}-${m("windowEndYear").num.toInt}")
      .toSet
    assertEquals(windows, stored)
  }

  test(
    "an ambiguous name abstains, lists every candidate as a verified claim, and fetches no metric"
  ) {
    val s = RuntimeFixtures.sample()
    val o = s.ask("Who are the coauthors of Ying Liu?")
    assert(o.abstained)
    assert(o.response.answer.summary.startsWith("ABSTAINED:"), o.response.answer.summary)
    assert(o.abstentionReason.exists(_.contains("AMBIGUOUS")))
    assertEquals(o.response.claims.size, 2)
    assert(o.response.claims.forall(_.verificationStatus == VerificationStatus.VERIFIED))
    assertEquals(o.response.answer.researchers, Vector.empty)
    assert(facts(o).forall(_.isInstanceOf[IdentityFact]))
    assert(!s.graph.queries.exists(_.text == GraphTemplates.CoauthorEdges.text))
    assert(Contracts.write(o.response).isRight)
    assertEquals(o.audit.identities.head.decision, NameDecision.AMBIGUOUS)
    assertEquals(o.audit.identities.head.candidateIds.size, 2)
  }

  test("an uncertain identity and a missing active run abstain; the audit is still stored") {
    val u = RuntimeFixtures.sample().ask("Who are the coauthors of T. Elkind?")
    assert(u.abstained && u.abstentionReason.exists(_.contains("IDENTITY_UNCERTAIN")))
    val s = RuntimeFixtures.sample(activate = false)
    val o = s.ask("Who has the most distinct coauthors between 2010 and 2029?")
    assert(o.abstained && o.abstentionReason.exists(_.contains("no active run")))
    assertEquals(o.audit.modelCalls, Vector.empty)
    assertEquals(o.auditStored, Right(()))
    assertEquals(s.store.items(Tables.QuerySession).size, 1)
    assert(Contracts.write(o.response).isRight)
  }

  test(
    "audit: the QuerySession item holds the plan, IDs, versions, tokens, latency, verification and hash"
  ) {
    val s = RuntimeFixtures.sample()
    val o = s.ask("How many distinct coauthors does Randal E. Bryant have between 1996 and 2009?")
    val item = s.store.items(Tables.QuerySession).head
    assertEquals(item.string("sessionId"), Some("session-1"))
    assertEquals(item.string("queryId"), Some(o.queryId))
    assertEquals(item.string("schemaVersion"), Some("rag-query-audit-v1"))
    val stored = QueryAudit.read(item.string("record").get).fold(vs => fail(vs.mkString), identity)
    assertEquals(item.string("contentHash"), Some(Hashing.textHash(item.string("record").get)))
    assert(item.long("expiresAt").exists(_ > 1_790_000_000L))
    assertEquals(stored.plan.map(_.operations), Some(Vector(QueryOperation.RESEARCHER_RANKING)))
    assertEquals(stored.resolvedResearcherIds, Vector(bryant))
    assertEquals(stored.graphEvidenceIds, o.bundle.get.graphEvidence.map(_.evidenceId))
    assertEquals(
      stored.prompts.map(_.id),
      Vector("rag-planner-prompt-v1", "rag-synthesis-prompt-v7")
    )
    assertEquals(stored.modelCalls.map(_.modelId).distinct, Vector(LocalLanguageModel.ModelId))
    assert(stored.inputTokens > 0 && stored.outputTokens > 0)
    assert(
      stored.stageLatencyMs.keySet.contains("planner") && stored.stageLatencyMs.keySet.contains(
        "verification"
      )
    )
    assertEquals(
      stored.verificationCounts.get("VERIFIED"),
      Some(o.claims.count(_.status == VerificationStatus.VERIFIED).toLong)
    )
    assert(
      stored.schemaVersions.contains("rag-semantic-context-v2") && stored.schemaVersions.contains(
        "evidence-bundle-v1"
      )
    )
    assert(
      s.store.items(Tables.EvidenceBundle).exists(_.string("bundleId") == o.bundle.map(_.bundleId))
    )
    // the audit holds no claim text, only hashes (the question appears only in the persisted plan)
    o.claims.foreach(c => assert(!item.string("record").get.contains(c.draft.text), c.draft.text))
    assertEquals(stored.claims.map(_.textHash), o.claims.map(c => Hashing.textHash(c.draft.text)))
    assertEquals(
      stored.questionHash,
      Hashing.textHash(
        "How many distinct coauthors does Randal E. Bryant have between 1996 and 2009?"
      )
    )
  }

  test("graph retrieval and semantic retrieval are reported separately and never share evidence") {
    val o =
      RuntimeFixtures.sample().ask("What does Randal E. Bryant work on between 1996 and 2009?")
    wellFormed(o)
    assert(
      o.graphRetrieval.evidenceIds.nonEmpty && o.semanticRetrieval.evidenceIds.nonEmpty,
      o.semanticRetrieval.toString
    )
    assertEquals(
      o.graphRetrieval.evidenceIds.toSet.intersect(o.semanticRetrieval.evidenceIds.toSet),
      Set.empty[String]
    )
    assert(o.semanticRetrieval.indexes.contains("researcher-profile-v1"))
    val descriptive =
      o.claims.filter(_.draft.assertions.exists(_.kind == AssertionKind.DESCRIPTION))
    assert(
      descriptive.nonEmpty && descriptive.forall(_.status == VerificationStatus.PARTIALLY_SUPPORTED)
    )
    assert(o.semanticContext.forall(_.runId == RuntimeFixtures.Run))
  }

  test("the same question on the same data gives the same answer (deterministic)") {
    val a =
      RuntimeFixtures.sample().ask("Who has the most distinct coauthors between 2010 and 2029?")
    val b =
      RuntimeFixtures.sample().ask("Who has the most distinct coauthors between 2010 and 2029?")
    assertEquals(Contracts.write(a.response), Contracts.write(b.response))
    assertEquals(a.bundle.map(_.bundleId), b.bundle.map(_.bundleId))
  }

  test("malformed synthesis output: bounded retry, then the answer abstains") {
    val bad = RuntimeFixtures
      .sample()
      .ask(
        "How many distinct coauthors does Randal E. Bryant have between 1996 and 2009?",
        ScriptedModel.synthesis(_ => Right("{not json"))
      )
    assert(bad.abstained && bad.abstentionReason.exists(_.contains("synthesis")))
    val call = bad.audit.modelCalls.find(_.task == ModelTask.SYNTHESIZE_ANSWER).get
    assertEquals(call.attempts.map(_.outcome), Vector("MALFORMED", "MALFORMED", "MALFORMED"))
    val recovered = RuntimeFixtures
      .sample()
      .ask(
        "How many distinct coauthors does Randal E. Bryant have between 1996 and 2009?",
        ScriptedModel.synthesis(_ => Right("{}"), ScriptedModel.Local)
      )
    assert(!recovered.abstained, recovered.abstentionReason.toString)
    assertEquals(
      recovered.audit.modelCalls
        .find(_.task == ModelTask.SYNTHESIZE_ANSWER)
        .get
        .attempts
        .map(_.outcome),
      Vector("MALFORMED", "VALID")
    )
  }

  test(
    "questions outside the allowlist, invalid sessions and over-long questions abstain before any store call"
  ) {
    val s = RuntimeFixtures.sample()
    assert(s.ask("Tell a joke").abstained)
    val w = s.workflow()
    assert(
      w.answer(RagRequest("bad session id!", "Who has the most distinct coauthors?")).abstained
    )
    assert(w.answer(RagRequest("s", "x" * 5000)).abstained)
    assert(w.answer(RagRequest("s", "   ")).abstained)
    assert(s.ask("What is the shortest path between Randal E. Bryant and Ying Liu?").abstained)
  }

  test("query IDs are valid and time-sortable within a session") {
    val a = CollaborationWorkflow.queryId("s", "q", java.time.Instant.ofEpochMilli(1000))
    val b = CollaborationWorkflow.queryId("s", "q", java.time.Instant.ofEpochMilli(2000))
    assert(IdFormat.isQueryId(a) && IdFormat.isQueryId(b))
    assert(a < b)
  }
}
