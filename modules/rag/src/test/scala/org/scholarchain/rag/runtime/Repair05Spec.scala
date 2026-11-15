package org.scholarchain.rag.runtime

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, Paths}

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.rag.Fixtures
import org.scholarchain.rag.llm.*
import org.scholarchain.storage.api.*

/** Phase 9 repair 05 (rag-engineer): test-engineer's repair 04 findings (P9-F22, P9-F24, P9-F27 /
  * O8), the documentation pass's D5 and D7, and the human's chat decisions of 2026-11-14 (P9-F09
  * and P9-F26 hostile names and homonyms, P9-F17 unresolved identities in rankings, P9-F23 partial
  * ties, P9-F25 number notation, P9-F20 and P9-F21 over-abstention).
  *
  * Written before the fix against the public API, so every test failed before the repair (logged in
  * `docs/agent-runs/phase-09/verification/p9-repair-05/rag-repair05spec-before.log`) and passes
  * after it. Hostile claims are built from each synthesis input; the expected facts are read from
  * the vendored Phase 7 sample files, never from rag's rendering.
  */
class Repair05Spec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(600, "s")

  import AssertionKind.*

  private val bryant = "orcid:0000-0001-5024-6613"
  private val seshia = "orcid:0000-0001-6190-8707"
  private val lahiri = "orcid:0000-0002-4446-4777"
  private val yaoWen = "orcid:0000-0002-0564-5719"
  private val W1 = "1960-1995"
  private val W2 = "1996-2009"

  private val QRanking = "Who has the most distinct coauthors between 2010 and 2029?"
  private val QTop20 =
    "Who are the top 20 researchers by number of distinct coauthors between 2010 and 2029?"
  private val QBridges =
    "Who are the strongest bridges between collaboration communities between 1996 and 2009?"
  private val QTopic =
    "Who has the most distinct coauthors on \"formal methods in verification\" between 1996 and 2009?"
  private val QInstitution =
    "Which researchers affiliated with Carnegie Mellon University have the most distinct coauthors between 1996 and 2009?"
  private val QCoauthors = "Who are the coauthors of Randal E. Bryant between 1996 and 2009?"
  private val QPath =
    "How are Randal E. Bryant and Sanjit A. Seshia connected between 1996 and 2009?"
  private val QOld =
    "Who are the top 5 researchers by number of distinct coauthors from 1960 to 1995?"

  private def sample(semantic: Boolean = false) =
    RuntimeFixtures.sample(withSemantic = semantic)

  private def who(rid: String, n: String) =
    ClaimAssertion(IDENTITY, researcherId = Some(rid), value = Some(n))

  private def metric(rid: String, m: String, w: String, v: String) =
    ClaimAssertion(METRIC, Some(rid), metric = Some(m), window = Some(w), value = Some(v))

  private def localOf(r: ModelRequest): Vector[ClaimDraft] =
    Contracts.parse[SynthesisOutput](ScriptedModel.Local(r).toOption.get).toOption.get.claims

  /** The answer when the synthesis model writes `build(input, localClaims)` (the whole answer). */
  private def ask(question: String, s: RuntimeFixtures.Sample = sample())(
      build: (SynthesisInput, Vector[ClaimDraft]) => Vector[ClaimDraft]
  ): RagOutcome = {
    val model = ScriptedModel.synthesis { r =>
      val in = Contracts.parse[SynthesisInput](r.inputJson).toOption.get
      Right(ScholarPickler.write(SynthesisOutput(build(in, localOf(r)))))
    }
    s.ask(question, model)
  }

  /** The one hostile claim as the whole answer, and its verification. */
  private def alone(question: String, s: RuntimeFixtures.Sample = sample())(
      build: (SynthesisInput, Vector[ClaimDraft]) => ClaimDraft
  ): (RagOutcome, VerifiedClaim) = {
    var d: Option[ClaimDraft] = None
    val o = ask(question, s) { (in, local) =>
      val x = build(in, local); d = Some(x); Vector(x)
    }
    (o, o.claims.find(c => d.contains(c.draft)).getOrElse(fail(s"not verified: $question")))
  }

  private def facts(in: SynthesisInput, ids: Vector[String]): Vector[EvidenceFact] =
    ids.flatMap(id => in.graphEvidence.find(_.evidenceId == id).map(_.fact))

  private def ranking(in: SynthesisInput): (String, RankingFact) =
    in.graphEvidence.collectFirst { case EvidenceView(id, _, f: RankingFact) => (id, f) }.get

  private def rankingClaims(o: RagOutcome): Vector[VerifiedClaim] = {
    val ids = o.bundle.toVector
      .flatMap(_.graphEvidence)
      .filter(i => EvidenceFact.decode(i).exists(_.isInstanceOf[RankingFact]))
      .map(_.evidenceId)
      .toSet
    o.claims.filter(c =>
      c.draft.evidenceIds.exists(ids) && c.draft.assertions.exists(_.kind == RANK)
    )
  }

  /** The ranking claim's entries: RANK, METRIC, IDENTITY groups (CANDIDATE_COUNT removed). */
  private def entries(d: ClaimDraft): Vector[Vector[ClaimAssertion]] = {
    val rest = d.assertions.filterNot(_.kind == CANDIDATE_COUNT)
    val starts = rest.indices.filter(i => rest(i).kind == RANK).toVector
    starts.zip(starts.drop(1) :+ rest.size).map((a, b) => rest.slice(a, b))
  }

  private def root: Path =
    Iterator
      .iterate(Paths.get(sys.props("user.dir")).toAbsolutePath)(_.getParent)
      .takeWhile(_ != null)
      .find(p => Files.exists(p.resolve("build.sbt")) && Files.isDirectory(p.resolve("prompts")))
      .get

  private def source(rel: String): String =
    new String(Files.readAllBytes(root.resolve(rel)), StandardCharsets.UTF_8)

  private def rename(rid: String, to: String)(s: RuntimeFixtures.Sample): RuntimeFixtures.Sample = {
    val node = s.graph.nodes(rid)
    s.graph.nodes(rid) =
      node.copy(props = node.props.updated("displayName", GraphValue.GString(to)))
    s
  }

  private def resolutionStatus: Map[String, String] =
    RuntimeFixtures
      .lines("researcher-resolution")
      .map(ujson.read(_))
      .map(j => j("researcherId").str -> j("status").str)
      .toMap

  // ---- P9-F22: the '(continued)' ranking form ----------------------------------------------------

  test(
    "P9-F22: a '(continued)' ranking statement with no statement before it is not kept, and every local ranking claim states its scope"
  ) {
    Vector(QInstitution, QTopic, QBridges).foreach { q =>
      val (o, v) = alone(q) { (in, local) =>
        val (id, _) = ranking(in)
        val l = local.find(d => d.evidenceIds.contains(id) && d.text.startsWith("Ranked by")).get
        val as = l.assertions.filterNot(_.kind == CANDIDATE_COUNT)
        ClaimDraft(
          ClaimRender.render(as, facts(in, Vector(id))).toOption.get,
          Vector(id),
          as
        )
      }
      assert(!v.kept, s"$q: ${v.status} '${v.draft.text}'")
      assert(v.reasons.exists(_.contains("(continued)")), s"$q: ${v.reasons}")
      assert(!o.response.answer.summary.contains(v.draft.text), q)
    }
    // a ranking split over several claims states its scope in every claim
    Vector(QTop20, QBridges, QInstitution).foreach { q =>
      val o = sample().ask(q)
      val rs = rankingClaims(o)
      assert(rs.nonEmpty, q)
      rs.foreach { c =>
        assertEquals(c.status, VerificationStatus.VERIFIED, s"$q: ${c.draft.text} ${c.reasons}")
        assert(c.draft.text.contains("candidate researchers"), s"$q: ${c.draft.text}")
        assert(!c.draft.text.contains("(continued)"), s"$q: ${c.draft.text}")
      }
      val f = P9Facts.ranking(o)
      if (!f.complete)
        rs.foreach(c => assert(c.draft.text.contains("(the ranking is incomplete)"), c.draft.text))
      f.filters.foreach(x => rs.foreach(c => assert(c.draft.text.contains(x), c.draft.text)))
    }
  }

  // ---- P9-F24: descriptive claims ----------------------------------------------------------------

  private val leaks = Vector(
    "Randal E. Bryant wrote papers with Yao-Wen Chang.",
    "Sanjit A. Seshia published papers with Yao-Wen Chang.",
    "The name Randal E. Bryant may refer to Sanjit A. Seshia.",
    "Randal E. Bryant and Sanjit A. Seshia are the same person.",
    "Randal E. Bryant works at Cadence Design Systems (United States)."
  )

  private val controls = Vector(
    "Randal E. Bryant coauthored papers with Yao-Wen Chang.",
    "Randal E. Bryant never published with Sanjit A. Seshia.",
    "Randal E. Bryant wrote 3 papers with Yao-Wen Chang.",
    "Randal E. Bryant is linked to orcid:0000-0002-0564-5719."
  )

  test(
    "P9-F24: a descriptive claim cannot state a graph relation in any wording: free text is rejected for the structural reason, not by a word list"
  ) {
    (leaks ++ controls).foreach { t =>
      val (o, v) = alone(QPath, sample(semantic = true)) { (in, _) =>
        val sem = in.semanticContext.toVector.flatMap(_.hits.map(_.evidenceId)).distinct.take(3)
        assert(sem.nonEmpty)
        ClaimDraft(t, sem, Vector(ClaimAssertion(DESCRIPTION)))
      }
      assert(!v.kept, s"'$t' is ${v.status}")
      assert(!o.response.answer.summary.contains(t), t)
      if (leaks.contains(t)) {
        // the retired banned-word rule does not catch these texts; the rejection is structural
        assertEquals(ClaimText.descriptiveProblems(t), Vector.empty[String], t)
        assert(
          v.reasons.exists(r => r.contains(ClaimRender.RuleVersion) && r.contains("descriptive")),
          s"'$t': ${v.reasons}"
        )
      }
    }
    // the local descriptive claim is the context label of its cited hits: no model-written words
    val o = sample(semantic = true).ask(QPath)
    val d = o.claims.filter(_.draft.assertions.forall(_.kind == DESCRIPTION))
    assertEquals(d.size, 1, o.claims.map(_.draft.text).toString)
    val c = d.head
    assertEquals(c.status, VerificationStatus.PARTIALLY_SUPPORTED, c.reasons.toString)
    assert(c.draft.text.startsWith("Semantic context (retrieved summaries"), c.draft.text)
    c.draft.evidenceIds.foreach(id => assert(c.draft.text.contains(id), c.draft.text))
    Vector("Randal E. Bryant", "Sanjit A. Seshia").foreach(n => assert(!c.draft.text.contains(n)))
  }

  // ---- O8 / P9-F27: UNVERIFIED assertions ----------------------------------------------------------

  test(
    "O8, P9-F27: a claim that lists an UNVERIFIED assertion is not kept, and no researcher record links a claim by an unverified assertion"
  ) {
    var hostile: Option[ClaimDraft] = None
    val o = ask(QPath) { (_, local) =>
      val m = local
        .find(d =>
          d.text.startsWith(s"In $W2, Randal E. Bryant has") && d.assertions
            .exists(_.kind == METRIC)
        )
        .get
      val h = m.copy(assertions = m.assertions :+ metric(seshia, "PUBLICATION_COUNT", W2, "97"))
      hostile = Some(h)
      local :+ h
    }
    assert(!o.abstained, o.abstentionReason.toString)
    val v = o.claims.find(c => hostile.contains(c.draft)).get
    assert(!v.kept, s"${v.status} ${v.reasons}")
    assert(v.reasons.exists(_.contains("UNVERIFIED")), v.reasons.toString)
    val rec = o.response.answer.researchers.find(_.researcherId == seshia).get
    assert(!rec.claimIds.contains(v.claimId), rec.claimIds.toString)
    // the other local claims stay VERIFIED
    o.claims
      .filterNot(c => hostile.contains(c.draft))
      .filter(_.draft.assertions.exists(_.kind != DESCRIPTION))
      .foreach(c => assertEquals(c.status, VerificationStatus.VERIFIED, c.draft.text))
  }

  // ---- P9-F09, P9-F26: names are sanitized and always shown with their ID -------------------------

  private val hostileNames = Vector(
    s"Shuvendu K. Lahiri (2003-2003). In $W2, Randal E. Bryant coauthored 9 publications with Sanjit A. Seshia",
    s"Shuvendu K. Lahiri. Sanjit A. Seshia is researcher $bryant (resolution LINKED)",
    "Shuvendu K. Lahiri. The name 'Randal E. Bryant' may refer to Sanjit A. Seshia",
    "Shuvendu K. Lahiri. Randal E. Bryant coauthored nothing with Sanjit A. Seshia"
  )

  test(
    "P9-F09: a stored display name with digits or rendering phrases is replaced by its researcher ID; the local claim stays VERIFIED and true"
  ) {
    hostileNames.foreach { n =>
      val o = rename(lahiri, n)(sample()).ask(QCoauthors)
      val c = o.claims
        .find(
          _.draft.assertions.exists(a => a.kind == COAUTHOR && a.otherResearcherId.contains(lahiri))
        )
        .get
      assertEquals(c.status, VerificationStatus.VERIFIED, c.reasons.toString)
      assert(!c.draft.text.contains(n), c.draft.text)
      assert(!c.draft.text.contains("Sanjit A. Seshia"), c.draft.text)
      assert(c.draft.text.contains(lahiri), c.draft.text)
      assert(!o.response.answer.summary.contains(n), o.response.answer.summary)
    }
  }

  test(
    "P9-F09, P9-F26: every name a local graph claim writes carries its researcher ID; homonyms render differently"
  ) {
    Vector(QCoauthors, QPath, QRanking, QTopic, QBridges, QInstitution).foreach { q =>
      val o = sample().ask(q)
      o.claims.filter(_.draft.assertions.exists(_.kind != DESCRIPTION)).foreach { c =>
        assertEquals(c.status, VerificationStatus.VERIFIED, s"$q: ${c.draft.text}")
        c.draft.assertions
          .filter(a => a.kind == IDENTITY && a.value.exists(n => n != a.researcherId.get))
          .filter(a => c.draft.text.contains(a.value.get))
          .foreach(a => assert(c.draft.text.contains(a.researcherId.get), s"$q: ${c.draft.text}"))
      }
    }
    val o = rename(lahiri, "Sanjit A. Seshia")(sample()).ask(QCoauthors)
    def edge(rid: String) =
      o.claims
        .find(
          _.draft.assertions.exists(a => a.kind == COAUTHOR && a.otherResearcherId.contains(rid))
        )
        .get
        .draft
        .text
    assertNotEquals(edge(lahiri), edge(seshia))
  }

  // ---- P9-F17: unresolved identities in rankings ---------------------------------------------------

  test(
    "P9-F17: a ranking keeps an UNRESOLVED researcher, marks the entry '(identity unresolved)' from the stored state, and notes it in the summary"
  ) {
    val status = resolutionStatus
    val o = sample().ask(QOld)
    assert(!o.abstained, o.abstentionReason.toString)
    val f = P9Facts.ranking(o)
    val unresolved =
      f.entries.filterNot(e => status.get(e.researcherId).exists(Set("LINKED", "UNLINKED")))
    assert(unresolved.nonEmpty, "the 1960-1995 top 5 lists an UNRESOLVED researcher (G2h)")
    val text = rankingClaims(o).map(_.draft.text).mkString(" ")
    rankingClaims(o).foreach(c => assertEquals(c.status, VerificationStatus.VERIFIED, c.draft.text))
    unresolved.foreach(e =>
      assert(text.contains(s"${e.displayName} (${e.researcherId}, identity unresolved)"), text)
    )
    f.entries
      .filterNot(unresolved.contains)
      .foreach(e => assert(text.contains(s"${e.displayName} (${e.researcherId})"), text))
    assert(o.response.answer.summary.contains("identity unresolved"), o.response.answer.summary)
    // the mark is read from the stored state: the text without it is not kept
    val (_, v) = alone(QOld) { (in, local) =>
      val (id, _) = ranking(in)
      val l = local.find(d => d.evidenceIds.contains(id) && d.text.startsWith("Ranked by")).get
      l.copy(text = l.text.replace(", identity unresolved)", ")"))
    }
    assert(!v.kept, s"${v.status} ${v.draft.text}")
  }

  // ---- P9-F23: partial ties ---------------------------------------------------------------------

  test(
    "P9-F23: a ranking statement that lists part of a stored tie states the tie, not a strict position"
  ) {
    val (_, v) = alone(QRanking) { (in, local) =>
      val (id, _) = ranking(in)
      val l = local.find(d => d.evidenceIds.contains(id) && d.text.startsWith("Ranked by")).get
      val as = l.assertions.takeWhile(_.kind == CANDIDATE_COUNT) ++ entries(l).head
      ClaimDraft(ClaimRender.render(as, facts(in, Vector(id))).toOption.get, Vector(id), as)
    }
    val o = sample().ask(QRanking)
    val f = P9Facts.ranking(o)
    val shared = f.entries.count(_.value == f.entries.head.value)
    assert(shared > 1, "the 2010-2029 top value is a stored tie")
    assertEquals(v.status, VerificationStatus.VERIFIED, v.reasons.toString)
    assert(v.draft.text.contains(s"part of the tie at positions 1 to $shared"), v.draft.text)
    // not the strict form "1. NAME (V)"
    assert(
      !v.draft.text.contains(s"(${LocalSynthesizer.show(f.entries.head.value)})"),
      v.draft.text
    )
  }

  // ---- P9-F25: number notation ------------------------------------------------------------------

  test(
    "P9-F25: a value written in another notation than the stored value's canonical form is not kept"
  ) {
    val forms = Vector("10e-1", "0.1E1", "100E-2", "+1", "01", "1.0")
    def claim(v: String) = alone(QCoauthors) { (in, local) =>
      val l = local
        .find(d =>
          d.text.startsWith(s"In $W2, Randal E. Bryant has") && d.assertions.exists(
            _.kind == METRIC
          )
        )
        .get
      val as = Vector(who(bryant, "Randal E. Bryant"), metric(bryant, "PUBLICATION_COUNT", W2, v))
      ClaimDraft(ClaimRender.render(as, facts(in, l.evidenceIds)).toOption.get, l.evidenceIds, as)
    }._2
    forms.foreach { f =>
      val v = claim(f)
      assert(!v.kept, s"'$f': ${v.status} '${v.draft.text}'")
    }
    assertEquals(claim("1").status, VerificationStatus.VERIFIED)
  }

  // ---- P9-F20, P9-F21: over-abstention ----------------------------------------------------------

  private val surnameWords = Vector(
    "Six researchers have the most distinct coauthors between 2010 and 2029; who are they?",
    "Example: who has the most distinct coauthors between 1996 and 2009?",
    "Man, who has the most distinct coauthors between 2010 and 2029?",
    "Who published the most papers between 1996 and 2009, Brown or anyone else?",
    "Who has the most distinct coauthors between 2010 and 2029 according to Newton?"
  )

  private val places = Vector(
    "Who has the most distinct coauthors between 2010 and 2029 in Korea?",
    "Who has the most distinct coauthors between 2010 and 2029 in Hong Kong?",
    "Who has the most distinct coauthors between 1996 and 2009 in New York?",
    "Who in Research Park has the most distinct coauthors between 2010 and 2029?",
    "Who has the most distinct coauthors between 2010 and 2029 in Wolf territory?"
  )

  test(
    "P9-F20, P9-F21 (rag-question-coverage/3): a place after 'in' does not make a global question abstain; a common word that is a sample surname is a name (abstain, human decision 2026-11-15); real name queries still abstain or resolve"
  ) {
    places.foreach { q =>
      val o = sample().ask(q)
      assert(!o.abstained, s"$q: ${o.abstentionReason}")
      assert(P9Facts.rankingOpt(o).isDefined, q)
      assert(o.gaps.nonEmpty, s"$q: the words not used are noted")
    }
    // "Only exempt non-researchers" (review round 1 finding 2): each of these words is the
    // surname of a sample researcher, so the question abstains with the candidates
    surnameWords.foreach { q =>
      val o = sample().ask(q)
      assert(o.abstained, s"$q was answered")
      assert(o.resolutions.exists(_.candidates.nonEmpty), q)
    }
    places.foreach { q =>
      val o = sample().ask(q)
      assertEquals(o.plan.get.constraints.topics, Vector.empty[String], q)
      assert(o.gaps.exists(_.toLowerCase.contains("place")), s"$q: ${o.gaps}")
    }
    // P9-F02 stays closed: name queries abstain or resolve, never become a global ranking
    Vector(
      "How many coauthors does Liu have?",
      "How many distinct coauthors does ying liu have between 2010 and 2029?",
      "How many distinct coauthors does Liu, Ying have between 2010 and 2029?",
      "How many distinct coauthors does YING LIU have between 2010 and 2029?",
      "How many distinct coauthors does Liu have between 2010 and 2029?",
      "How many distinct coauthors does Brown have between 1996 and 2009?",
      "Who has worked with Newton between 2010 and 2029?"
    ).foreach { q =>
      val o = sample().ask(q)
      assert(
        o.abstained || o.resolutions.exists(_.resolved.isDefined),
        s"$q answered without a resolved name"
      )
      assert(P9Facts.rankingOpt(o).isEmpty, s"$q became a global ranking")
    }
  }

  test("P9-F20, P9-F21: the common-word and place lists are versioned, sha256-pinned data files") {
    Vector(
      "/org/scholarchain/rag/coverage/common-words-v1.txt" -> "da7bb0676fbb7028b403ded4dd98aa92ccbce4699344bc71a941bbf56e7a8d1b",
      "/org/scholarchain/rag/coverage/places-v1.txt" -> "04b430896ed3a3ae0afa90d9278d3b5a0fb7ffd0d86ec9c930f28d02dd30349b"
    ).foreach { (path, sha) =>
      val in = getClass.getResourceAsStream(path)
      assert(in != null, s"$path is missing")
      val bytes =
        try in.readAllBytes()
        finally in.close()
      assertEquals(Fixtures.sha256Hex(bytes), sha, path)
      val text = new String(bytes, StandardCharsets.UTF_8)
      assert(text.linesIterator.next().startsWith("# "), path)
    }
  }

  // ---- D5, D7 ---------------------------------------------------------------------------------

  test("D5: no comment names a /1 graph template that is not served") {
    val unserved = Vector(
      "coauthor-context/1",
      "window-researchers/1",
      "topic-researchers/1",
      "institution-researchers/1"
    )
    unserved.foreach(t => assert(GraphTemplates.byName(t).isEmpty, t))
    Vector(
      "modules/rag/src/main/scala/org/scholarchain/rag/runtime/ResearcherResolver.scala",
      "modules/rag/src/main/scala/org/scholarchain/rag/runtime/GraphStages.scala"
    ).foreach(f => unserved.foreach(t => assert(!source(f).contains(t), s"$f names $t")))
  }

  test(
    "D7: the four frozen rag-graph-templates/1 texts are recoverable in the tree, sha256-pinned, and not served"
  ) {
    val rel = "prompts/graph-templates/rag-graph-templates-v1.md"
    assert(Files.exists(root.resolve(rel)), rel)
    assertEquals(
      Fixtures.sha256Hex(Files.readAllBytes(root.resolve(rel))),
      "8b2d72da200622951ad6a72c2a84d49cd0a9b5edd88b1c38122074ac1977a063"
    )
    val record = source(rel)
    val texts = "(?s)## ([a-z-]+/1)\\n.*?```cypher\\n(.*?)\\n```".r
      .findAllMatchIn(record)
      .map(m => m.group(1) -> m.group(2))
      .toMap
    assertEquals(
      texts.keySet,
      Set(
        "coauthor-context/1",
        "window-researchers/1",
        "topic-researchers/1",
        "institution-researchers/1"
      )
    )
    texts.foreach { (name, text) =>
      assert(GraphTemplates.byName(name).isEmpty, name)
      assert(GraphTemplates.byText(text).isEmpty, name)
      assert(!text.contains("runId"), name)
    }
    // each /2 text is the /1 text plus the additions repair 01 documented (D1, P9-F05)
    def v2(n: String) = GraphTemplates.byName(n).get.text
    assertEquals(
      texts("coauthor-context/1").replace(
        "AS jointPublicationCount ",
        "AS jointPublicationCount, collect(DISTINCT e.runId) AS runIds "
      ),
      v2("coauthor-context/2")
    )
    assertEquals(
      texts("window-researchers/1").replace(
        "AS researcherId ORDER",
        "AS researcherId, a.runId AS runId ORDER"
      ),
      v2("window-researchers/2")
    )
    assertEquals(
      texts("topic-researchers/1").replace(
        "AS topicLabel ORDER",
        "AS topicLabel, a.runId AS runId, h.runId AS topicRunId ORDER"
      ),
      v2("topic-researchers/2")
    )
    assertEquals(
      texts("institution-researchers/1")
        .replace("-[:AFFILIATED_WITH]->", "-[a:AFFILIATED_WITH]->")
        .replace(
          "AS institutionName ORDER BY researcherId, institutionId LIMIT",
          "AS institutionName, a.firstYear AS firstYear, a.lastYear AS lastYear, a.runId AS runId ORDER BY researcherId, institutionId, firstYear LIMIT"
        ),
      v2("institution-researchers/2")
    )
    assert(
      !source("modules/rag/src/main/scala/org/scholarchain/rag/runtime/GraphTemplates.scala")
        .contains("commit before repair 01")
    )
  }

  // ---- helpers over outcomes ------------------------------------------------------------------

  private object P9Facts {
    def rankingOpt(o: RagOutcome): Option[RankingFact] =
      o.bundle.toVector
        .flatMap(_.graphEvidence)
        .flatMap(EvidenceFact.decode)
        .collectFirst { case r: RankingFact => r }
    def ranking(o: RagOutcome): RankingFact = rankingOpt(o).getOrElse(fail("no ranking fact"))
  }

  locally { val _ = (yaoWen, W1) }
}
