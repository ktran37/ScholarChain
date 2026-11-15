package org.scholarchain.adversarial.runtime

import java.nio.charset.StandardCharsets

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.rag.Fixtures
import org.scholarchain.rag.context.{SemanticContext, SemanticContextLimits, SemanticRetriever}
import org.scholarchain.rag.runtime.*
import org.scholarchain.storage.api.schema.VectorIndexes

/** P9-WO-02 gate G8 (test-engineer): run scoping end to end (Phase 7 gate condition 3, Phase 8
  * review findings 4 and 6). DynamoDB items and vectors of another run, or items that fail an
  * integrity check, never reach an answer; the semantic context stays bounded when rejections are
  * many and huge.
  */
class P9GateRunScopeSpec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(900, "s")

  private val bryant = "orcid:0000-0001-5024-6613"
  private val question =
    "How many distinct coauthors does Randal E. Bryant have between 1996 and 2009?"
  private val Other = "run-" + "0" * 31 + "7"
  private val W2 = "1996-2009"

  private lazy val bryantLine: String =
    RuntimeFixtures
      .lines("researcher-metrics")
      .find(l =>
        l.contains(s"\"researcherId\":\"$bryant\"") && l.contains("\"windowStartYear\":1996")
      )
      .get

  /** The Bryant 1996-2009 metric line with 999 distinct coauthors and the given provenance run. */
  private def forged(provenanceRun: String): String = {
    val o = ujson.read(bryantLine)
    o("distinctCoauthorCount") = 999
    o("provenance")("runId") = provenanceRun
    ujson.write(o)
  }

  private def states(o: RagOutcome, v: String): Boolean =
    (o.response.answer.summary +: o.response.claims.map(_.text)).exists(_.contains(v))

  private def stored(o: RagOutcome): Option[Long] =
    P9Kit.facts(o).collectFirst {
      case (_, m: MetricFact) if m.researcherId == bryant => m.distinctCoauthorCount
    }

  test("G8a: another run's metric item for the same researcher and window is never read") {
    val s = P9Kit.sample(withSemantic = false)
    s.store.loader("researcher-metrics", bryant, s"$Other#$W2", forged(Other), Other)
    val o = P9Kit.ask(s, question)
    assertEquals(stored(o), Some(2L))
    assert(!states(o, "999"))
  }

  test(
    "G8b: an item under the active run key whose runId attribute, record run or content hash is wrong is a fault, not a value"
  ) {
    val cases = Vector(
      (
        "runId attribute of another run",
        (s: RuntimeFixtures.Sample) =>
          s.store.loader(
            "researcher-metrics",
            bryant,
            s"${P9Oracle.Run}#$W2",
            forged(P9Oracle.Run),
            Other
          )
      ),
      (
        "record provenance of another run",
        (s: RuntimeFixtures.Sample) =>
          s.store.loader(
            "researcher-metrics",
            bryant,
            s"${P9Oracle.Run}#$W2",
            forged(Other),
            P9Oracle.Run
          )
      ),
      (
        "content hash that is not the record's",
        (s: RuntimeFixtures.Sample) =>
          s.store.loader(
            "researcher-metrics",
            bryant,
            s"${P9Oracle.Run}#$W2",
            forged(P9Oracle.Run),
            P9Oracle.Run,
            Some(Hashing.textHash(bryantLine))
          )
      )
    )
    cases.foreach { (what, tamper) =>
      val s = P9Kit.sample(withSemantic = false)
      tamper(s)
      val o = P9Kit.ask(s, question)
      assertEquals(stored(o), None, what)
      assert(!states(o, "999"), what)
      assert(
        o.graphRetrieval.storeFaults.exists(_.contains("researcher-metrics")),
        s"$what: ${o.graphRetrieval.storeFaults}"
      )
      assert(o.audit.storeFaults.nonEmpty, what)
    }
  }

  test(
    "G8c: after the active pointer moves to a run with no loaded items, no value of the old run is answered"
  ) {
    val s = P9Kit.sample()
    s.store.activate(Other, "snapshot-2099-01-01")
    val o = P9Kit.ask(s, question)
    assert(o.abstained, o.response.answer.summary)
    assertEquals(stored(o), None)
    assert(!states(o, "2 distinct coauthors"))
    assertEquals(o.semanticContext.map(_.hits.size).getOrElse(0), 0)
  }

  test(
    "G8d (Phase 8 finding 6): vectors of another run are never in the semantic context, even with identical text"
  ) {
    val other = Fixtures.realSample.map(s => s.copy(provenance = s.provenance.copy(runId = Other)))
    val (ports, load) = RuntimeFixtures.sampleSemantic(summaries = Fixtures.realSample ++ other)
    assertEquals(
      load.index.count(VectorIndexes.ResearcherProfile),
      2 * Fixtures.realSample.count(_.kind == SummaryKind.RESEARCHER_PROFILE)
    )
    val s = P9Kit.sample(withSemantic = false).copy(semantic = Some(ports))
    Vector(
      question,
      "How are Randal E. Bryant and Sanjit A. Seshia connected between 1996 and 2009?",
      "Which collaboration community does R.K. Brayton belong to between 1996 and 2009?"
    ).foreach { q =>
      val o = P9Kit.ask(s, q)
      val hits = o.semanticContext.toVector.flatMap(_.hits)
      assert(hits.nonEmpty, q)
      assert(
        hits.forall(_.vectorKey.startsWith(P9Oracle.Run + "/")),
        hits.map(_.vectorKey).toString
      )
      assertEquals(o.semanticContext.map(_.runId), Some(P9Oracle.Run))
      assert(o.bundle.get.semanticContext.forall(_.provenance.runId == P9Oracle.Run))
    }
    // control: the other run's vectors are present and are found when that run is asked for
    val retriever =
      new SemanticRetriever(ports.index, ports.objects, ports.embedder, ports.spec, id => Right(id))
    val asOther = retriever
      .retrieveInRun(
        "Researcher profile: Randal E. Bryant",
        Other,
        Vector(VectorIndexes.ResearcherProfile),
        5
      )
      .fold(e => fail(e), identity)
    assert(
      asOther.hits.nonEmpty && asOther.hits.forall(_.vectorKey.startsWith(Other + "/")),
      asOther.hits.map(_.vectorKey).toString
    )
  }

  test(
    "G8e (Phase 8 finding 4): 64 huge rejected vectors keep the semantic context and the synthesis input bounded; the answer is unaffected"
  ) {
    val (ports, load) = RuntimeFixtures.sampleSemantic()
    val index = VectorIndexes.ResearcherProfile
    val profile = Fixtures.realSample
      .find(s =>
        s.kind == SummaryKind.RESEARCHER_PROFILE && s.subjectIds == Vector(bryant) && s.window
          .exists(_.startYear == 1996)
      )
      .get
    val real =
      load.index.get(index, Vector(s"${P9Oracle.Run}/${profile.summaryId}")).toOption.get.head
    (1 to 64)
      .map(i => real.copy(key = f"${P9Oracle.Run}/r$i%03d-" + ("A" * 4000)))
      .grouped(16)
      .foreach(b => load.index.putBatch(index, b.toVector).fold(e => fail(e.message), identity))
    val s = P9Kit.sample(withSemantic = false).copy(semantic = Some(ports))
    val o = P9Kit.ask(s, question)
    val ctx = o.semanticContext.get
    val bytes = SemanticContext
      .write(ctx)
      .fold(v => fail(v.toString), identity)
      .getBytes(StandardCharsets.UTF_8)
      .length
    assert(bytes <= SemanticContextLimits.Default.maxBytes, bytes.toString)
    assert(ctx.rejected.size <= SemanticContextLimits.Default.maxRejected)
    assert(ctx.rejected.forall(_.vectorKey.length <= SemanticContext.HardMaxRejectedKeyChars))
    assert(ctx.rejected.size + ctx.omittedRejected + ctx.hits.size + ctx.omittedHits > 0)
    assertEquals(stored(o), Some(2L))
    assert(P9Kit.verified(o).exists(_.text.contains("2 distinct coauthors")))
    // OBSERVATION (storage-engineer/rag-engineer, LOW, P9-F11): vectors tied at distance 0 are ordered
    // by key, so 64 injected copies can push the researcher's real profile out of the top-k.
    val realHit = ctx.hits.exists(_.vectorKey == real.key)
    println(
      P9Kit.provenance(
        "P9GateRunScopeSpec.G8e",
        s"contextBytes=$bytes rejectedListed=${ctx.rejected.size} omittedRejected=${ctx.omittedRejected} hits=${ctx.hits.size} realProfileStillRetrieved=$realHit"
      )
    )
  }

  test(
    "G8f: a coauthor edge whose run-scoped support was removed is withheld; no FOUND path is claimed"
  ) {
    val s = P9Kit.sample(withSemantic = false)
    val edge = P9Oracle.edgeBetween(bryant, "orcid:0000-0001-6190-8707", W2).get(":ID")
    val table = s.settings.tables
      .of(org.scholarchain.storage.api.schema.Tables.loaderTable("edge-support").get)
      .toOption
      .get
    s.store.tables(table).filterInPlace((k, _) => k._1 != edge)
    // also remove the stored Spark path, so the bounded search must check support itself
    val pathTable = s.settings.tables
      .of(org.scholarchain.storage.api.schema.Tables.loaderTable("path-evidence").get)
      .toOption
      .get
    s.store.tables(pathTable).clear()
    val o =
      P9Kit.ask(s, "How are Randal E. Bryant and Sanjit A. Seshia connected between 1996 and 2009?")
    val found = P9Kit.facts(o).collect { case (_, p: PathFact) if p.status == "FOUND" => p }
    assert(found.forall(_.hops.forall(_.edgeId != edge)), found.toString)
    assert(!P9Kit.verified(o).exists(_.text.contains("1 hops")), o.response.answer.summary)
    assert(o.gaps.exists(_.contains("withheld")) || o.abstained, o.gaps.toString)
  }
}
