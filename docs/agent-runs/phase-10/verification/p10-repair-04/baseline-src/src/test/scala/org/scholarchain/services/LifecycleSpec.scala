package org.scholarchain.services

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.services.TestKit.*
import org.scholarchain.services.http.Paths

/** Full query-to-evidence lifecycle with fakes: bounded fixtures in the in-memory ports, the real
  * rag workflow, real HTTP on an ephemeral localhost port. The gate item "at least one end-to-end
  * API test reaches an evidence-backed answer using bounded fixtures".
  */
class LifecycleSpec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(180, "s")

  test(
    "full query-to-evidence lifecycle: answer, bundle, every cited evidence item, explain, graph"
  ) {
    val s = running()
    try {
      // 1. the question, answered synchronously
      val r = s.query(BryantCoauthors)
      assertEquals(r.status, 200, r.body)
      val a = Contracts.read[AnswerResponse](r.body).fold(vs => fail(vs.toString), identity)
      assert(!a.answer.summary.startsWith("ABSTAINED"), a.answer.summary)
      val cited = a.claims
        .filter(_.verificationStatus == VerificationStatus.VERIFIED)
        .flatMap(_.evidenceIds)
        .distinct
      assert(cited.nonEmpty, a.claims.toString)

      // 2. the evidence bundle the answer links to
      val bundleResp = s.get(a.links.evidence)
      assertEquals(bundleResp.status, 200, bundleResp.body)
      val bundle =
        Contracts.read[EvidenceBundle](bundleResp.body).fold(vs => fail(vs.toString), identity)
      assertEquals(bundle.queryId, a.queryId)
      val inBundle = (bundle.graphEvidence ++ bundle.semanticContext).map(_.evidenceId).toSet
      assert(cited.forall(inBundle), s"$cited not in $inBundle")
      // graph facts and semantic context stay apart
      assert(bundle.graphEvidence.forall(_.evidenceType.isGraphFact))

      // semantic context (S3 Vectors fake) is present, descriptive, and never a graph fact
      assert(bundle.semanticContext.nonEmpty, "the semantic ports answered")
      assert(
        bundle.semanticContext.forall(i =>
          !i.evidenceType.isGraphFact && i.score >= 0 && i.score <= 1
        )
      )
      val semanticClaims =
        a.claims.filter(_.evidenceIds.exists(bundle.semanticContext.map(_.evidenceId).toSet))
      assert(
        semanticClaims.forall(_.verificationStatus != VerificationStatus.VERIFIED),
        semanticClaims.toString
      )

      // 3. every evidence item of the bundle, with provenance, source record, pointer and content
      (cited ++ (inBundle -- cited).toVector.sorted).foreach { id =>
        val e = s.get(s"/v1/evidence/${Paths.encode(id)}")
        assertEquals(e.status, 200, e.body)
        val item = Contracts.read[EvidenceItem](e.body).fold(vs => fail(vs.toString), identity)
        assertEquals(item.evidenceId, id)
        assertEquals(item.provenance.sourceRecordId, item.sourceRecordId)
        assert(item.provenance.runId.startsWith("run-"))
        assert(item.text.isDefined || item.textS3Uri.isDefined)
        assert(item.provenance.textHash.exists(IdFormat.isTextHash))
        assertEquals(
          item,
          (bundle.graphEvidence ++ bundle.semanticContext).find(_.evidenceId == id).get
        )
      }

      // 4. explain: plan, stages, templates, prompts, models, evidence, scores, counters, verification
      val x = s.get(a.links.explain)
      assertEquals(x.status, 200, x.body)
      val ex = x.json
      assertEquals(ex("queryId").str, a.queryId)
      assertEquals(ex("plan")("queryId").str, a.queryId)
      assert(
        ex("plan")("operations").arr.map(_.str).contains("DIRECT_COAUTHORS"),
        ex("plan").toString
      )
      assert(
        ex("stagesExecuted").arr
          .map(_.str)
          .toSet
          .subsetOf(
            Set(
              "request",
              "activeRun",
              "planner",
              "coverage",
              "resolver",
              "metrics",
              "coauthors",
              "semantic",
              "evidence",
              "synthesis",
              "verification",
              "audit",
              "components",
              "communities",
              "neighbourCommunities",
              "bridges",
              "coreness",
              "paths",
              "ranking",
              "publications"
            )
          )
      )
      assert(ex("stagesExecuted").arr.map(_.str).contains("verification"))
      assert(ex("graphTemplates").arr.nonEmpty)
      assert(
        ex("prompts").arr.forall(p =>
          p("sha256").str.nonEmpty && p.obj.keySet == Set("id", "sha256")
        )
      )
      assert(ex("models").arr.exists(_("modelId").str.startsWith("local.")))
      assertEquals(ex("evidenceIds")("bundleId").str, bundle.bundleId)
      assertEquals(
        ex("evidenceIds")("graph").arr.map(_.str).toSet,
        bundle.graphEvidence.map(_.evidenceId).toSet
      )
      assertEquals(ex("scoreComponents")("items").arr.size, inBundle.size)
      assertEquals(ex("scoreComponents")("fusionPolicy").str, "fusion-v1")
      val claimStatuses =
        ex("verification")("claims").arr.map(c => c("claimId").str -> c("status").str).toMap
      assertEquals(
        claimStatuses,
        a.claims.map(c => c.claimId -> c.verificationStatus.toString).toMap
      )
      assert(ex("counters")("graphCalls").num > 0)
      assertEquals(ex("answerHash").str, Hashing.textHash(r.body))
      // no hidden reasoning, no prompt text
      val body = x.body.toLowerCase
      Vector(
        "chain-of-thought",
        "chainofthought",
        "scratchpad",
        "\"thoughts\"",
        "\"prompttext\"",
        "you are"
      ).foreach(w => assert(!body.contains(w), s"explain shows $w"))
      assertEquals(ex("hiddenReasoning").str, "not recorded and not returned")

      // 5. the graph around the answer's researcher
      val node = s.get(s"/v1/graph/nodes/${Paths.encode(Bryant)}")
      assertEquals(node.status, 200, node.body)
      assertEquals(node.json("label").str, "Researcher")
      assertEquals(node.json("properties")("displayName").str, "Randal E. Bryant")
      val nb = s.get(
        s"/v1/graph/nodes/${Paths.encode(Bryant)}/neighbors?window=1996-2009&edgeTypes=COAUTHORED_WITH"
      )
      assertEquals(nb.status, 200, nb.body)
      val neighbourIds = nb.json("items").arr.map(_("nodeId").str).toSet
      // every coauthor the answer names is a neighbour in the graph
      val named = a.claims.flatMap(c => "orcid:[0-9X-]+".r.findAllIn(c.text)).toSet - Bryant
      assert(named.nonEmpty && named.subsetOf(neighbourIds), s"$named vs $neighbourIds")
    } finally s.close()
  }

  test("missing evidence: unknown IDs are 404, malformed IDs 400, unknown queries 404") {
    val s = running()
    try {
      assertErrorShape(
        s.get("/v1/evidence/ev-graph-path-00000000000000000000000000000000"),
        404,
        "EVIDENCE_NOT_FOUND"
      )
      assertErrorShape(s.get("/v1/evidence/not-an-id"), 400, "INVALID_ID")
      assertErrorShape(
        s.get("/v1/queries/qry-1794758291951aaaaaaaaaaaaaaaa/evidence"),
        404,
        "QUERY_NOT_FOUND"
      )
      assertErrorShape(s.get("/v1/queries/nope/evidence"), 400, "INVALID_ID")
      assertErrorShape(
        s.get("/v1/explain/qry-1794758291951aaaaaaaaaaaaaaaa"),
        404,
        "QUERY_NOT_FOUND"
      )
      assertErrorShape(s.get("/v1/jobs/job-0000000000000000"), 404, "JOB_NOT_FOUND")
      assertErrorShape(s.get("/v1/jobs/not-a-job"), 400, "INVALID_ID")
      // an abstained answer without evidence has no bundle
      val ab = s.query("Tell a joke").json
      assert(ab("answer")("summary").str.startsWith("ABSTAINED"))
      assertErrorShape(s.get(ab("links")("evidence").str), 404, "EVIDENCE_NOT_FOUND")
      assertEquals(
        s.get(ab("links")("explain").str).status,
        200,
        "an abstention is still explained"
      )
    } finally s.close()
  }

  test(
    "finding 9: GET /v1/evidence/{id} is scoped to the caller (bundle -> query -> job -> principal)"
  ) {
    val s = running()
    try {
      val a = Contracts.read[AnswerResponse](s.query(BryantCoauthors).body).toOption.get
      val id = Paths.encode(a.claims.flatMap(_.evidenceIds).head)
      assertEquals(s.get(s"/v1/evidence/$id").status, 200)
      assertErrorShape(
        s.get(s"/v1/evidence/$id", token = Some(BobToken)),
        404,
        "EVIDENCE_NOT_FOUND"
      )
      // the same question from bob finds the same evidence ID in bob's own bundle
      val b = s.post("/v1/query", ujson.Obj("question" -> BryantCoauthors), token = Some(BobToken))
      assertEquals(b.status, 200, b.body)
      assert(
        Contracts
          .read[AnswerResponse](b.body)
          .toOption
          .get
          .claims
          .flatMap(_.evidenceIds)
          .contains(a.claims.flatMap(_.evidenceIds).head)
      )
      assertEquals(s.get(s"/v1/evidence/$id", token = Some(BobToken)).status, 200)
      assertEquals(s.get(s"/v1/evidence/$id").status, 200, "alice still reads her own")
    } finally s.close()
  }
}
