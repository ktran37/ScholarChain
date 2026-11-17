package org.scholarchain.adversarial.p11

import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger

import scala.jdk.CollectionConverters.*

import org.scholarchain.core.ScholarPickler
import org.scholarchain.rag.llm.{
  LanguageModel,
  LocalLanguageModel,
  ModelError,
  ModelRequest,
  ModelResponse
}
import org.scholarchain.rag.runtime.RuntimeFixtures
import org.scholarchain.services.TestKit as Svc
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.Tables

/** P11-REPAIR-08 (test-engineer), task 3d: the redaction probe rag-engineer flagged in
  * P11-REPAIR-01 but did not verify. `SemanticDocuments.get` turns an object-store error into
  * `DocumentFault.Unavailable(e.message)` and `SemanticContextBuilder` (around line 184) copies
  * `f.detail` into `RejectedHit.detail` of the semantic context. With a live S3 adapter that
  * message is the provider's error text (an AccessDenied names the account and the role ARN). This
  * suite injects such text through the `ObjectStore` port of the semantic ports and searches every
  * sink: the answer, the persisted audit, the stored evidence, the log, every HTTP response, and
  * (separately) the prompt sent to the language model. Inputs: rag's vendored Phase 7 sample with
  * its semantic fixtures (`RuntimeFixtures`), and the services local runtime (`Svc`). The marker is
  * synthetic text, not a credential.
  */
class P11SemanticDetailSpec extends munit.FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(240, "s")

  private val Marker = "P11S3DETAILk4W"
  private val ProviderText =
    s"AccessDenied $Marker arn:aws:sts::123456789012:assumed-role/p11-reader/i-0abc request 51f2"
  private val Forbidden = Vector(Marker, "123456789012", "arn:aws")

  /** The two shapes a live S3 adapter could give a denied read: a retryable error, and a permanent
    * one (an AccessDenied is not retryable).
    */
  private val Transient: () => StorageError = () =>
    StorageError.Transient("s3:GetObject", ProviderText)
  private val Permanent: () => StorageError = () => StorageError.Invalid(ProviderText)

  /** Every `get` fails with the provider text; everything else is delegated. */
  final class DeniedObjects(inner: ObjectStore, err: () => StorageError = Transient)
      extends ObjectStore {
    val gets = new AtomicInteger(0)
    def putIfAbsent(k: ObjectKey, b: Array[Byte], m: ObjectMeta) = inner.putIfAbsent(k, b, m)
    def get(k: ObjectKey): Either[StorageError, StoredObject] = {
      gets.incrementAndGet(); Left(err())
    }
    def head(k: ObjectKey) = inner.head(k)
    def list(b: String, p: String, n: Int, c: Option[String]) = inner.list(b, p, n, c)
  }

  /** The local model, recording every request it is sent. */
  final class RecordingModel extends LanguageModel {
    private val local = new LocalLanguageModel
    val modelId: String = local.modelId
    val requests = new ConcurrentLinkedQueue[ModelRequest]()
    def complete(r: ModelRequest): Either[ModelError, ModelResponse] = {
      requests.add(r); local.complete(r)
    }
  }

  private def found(where: String, text: String): Vector[String] =
    Forbidden.filter(text.contains).map(f => s"$where holds '$f'")

  private def ragRun(
      err: () => StorageError = Transient
  ): (
      RuntimeFixtures.Sample,
      DeniedObjects,
      RecordingModel,
      org.scholarchain.rag.runtime.RagOutcome
  ) = {
    val base = RuntimeFixtures.sample()
    val (ports, _) = RuntimeFixtures.sharedSemantic
    val denied = new DeniedObjects(ports.objects, err)
    val s = base.copy(semantic = Some(ports.copy(objects = denied)))
    val model = new RecordingModel
    val o = s.ask(Svc.BryantMetrics, model)
    (s, denied, model, o)
  }

  test(
    "P11-R08-3d-1: a storage error text behind a semantic hit never reaches the rag answer, the persisted audit or the evidence bundle; the hit is rejected as DOCUMENT_UNAVAILABLE"
  ) {
    for (err <- Vector(Transient, Permanent)) {
      val (s, denied, _, o) = ragRun(err)
      assert(denied.gets.get > 0, "no semantic document was fetched, so nothing was probed")
      // the fault is where the code says it is: a rejected hit (in memory only)
      val rejected = o.semanticContext.toVector.flatMap(_.rejected)
      assert(rejected.exists(_.reason == "DOCUMENT_UNAVAILABLE"), rejected.toString)
      val inMemory = rejected.exists(_.detail.contains(Marker))
      println(
        s"P11 PROVENANCE 3d-1: gets=${denied.gets.get} rejected=${rejected.size} " +
          s"reasons=${rejected.map(_.reason).distinct} detailHoldsProviderText=$inMemory " +
          s"abstained=${o.abstained}"
      )
      val audits = s.store.items(Tables.QuerySession).flatMap(_.string(Tables.Record))
      assertEquals(audits.size, 1)
      val bad =
        found("answer", ScholarPickler.write(o.response)) ++
          found("audit", audits.mkString) ++
          found("evidence bundle", o.bundle.map(b => ScholarPickler.write(b)).getOrElse("")) ++
          found("gap notes", o.gaps.mkString) ++
          found("abstention reason", o.abstentionReason.getOrElse("")) ++
          found("semantic retrieval report", o.semanticRetrieval.toString)
      assert(bad.isEmpty, bad.mkString("\n"))
    }
  }

  /** The requests in `reqs` whose system prompt, input or repair hint holds a forbidden string. */
  private def leakingRequests(reqs: Vector[ModelRequest]): Vector[ModelRequest] =
    reqs.filter(r =>
      Forbidden.exists(f =>
        r.inputJson.contains(f) || r.systemPrompt.contains(f) || r.repairHint.exists(_.contains(f))
      )
    )

  private def excerpt(r: ModelRequest): String = {
    val at = Forbidden.map(r.inputJson.indexOf).filter(_ >= 0).minOption.getOrElse(0)
    r.inputJson.substring(math.max(0, at - 160), math.min(r.inputJson.length, at + 80))
  }

  test(
    "P11-R08-3d-2 (rag-engineer P11-REPAIR-15 guard; was DEFECT, LOW; review P11-R2-04): the storage error text of a rejected semantic hit, retryable or permanent, through rag and through the REST service, is in no language-model request"
  ) {
    // Through the REST service: its semantic ObjectStore is wrapped by the services guard, which
    // rewrites retryable errors to fixed text and passes permanent ones through to rag.
    def viaServices(err: () => StorageError): (Int, Vector[ModelRequest]) = {
      val svcModel = new RecordingModel
      val log = new Svc.CapturingLog
      val denied = new java.util.concurrent.atomic.AtomicReference[DeniedObjects]()
      val svc = Svc.start(
        org.scholarchain.services.RuntimeInputs(
          Svc.config,
          Svc.settings,
          Svc.tokens,
          log = log,
          model = svcModel,
          loadSemantic = (c, d) =>
            org.scholarchain.services.ports.SemanticFixtures
              .load(c, d)
              .map { sl =>
                val o = new DeniedObjects(sl.ports.objects, err); denied.set(o)
                sl.copy(ports = sl.ports.copy(objects = o))
              }
        ),
        log
      )
      try {
        val r = svc.query(Svc.BryantMetrics)
        assertEquals(r.status, 200, r.body.take(300))
        (denied.get.gets.get, svcModel.requests.asScala.toVector)
      } finally svc.close()
    }
    def viaRag(err: () => StorageError): (Int, Vector[ModelRequest]) = {
      val (_, denied, model, _) = ragRun(err)
      (denied.gets.get, model.requests.asScala.toVector)
    }
    val paths: Vector[(String, (Int, Vector[ModelRequest]))] = Vector(
      "rag transient" -> viaRag(Transient),
      "rag permanent" -> viaRag(Permanent),
      "services transient" -> viaServices(Transient),
      "services permanent" -> viaServices(Permanent)
    )
    println(
      "P11 PROVENANCE 3d-2: " + paths
        .map { case (name, (gets, reqs)) =>
          s"$name gets=$gets requests=${reqs.size} leakingRequests=${leakingRequests(reqs).size}"
        }
        .mkString("; ")
    )
    val bad = paths.flatMap { case (name, (gets, reqs)) =>
      val leaked = leakingRequests(reqs)
      Vector(
        Option.when(gets <= 0)(s"$name: no semantic document was fetched, so nothing was probed"),
        Option.when(reqs.isEmpty)(s"$name: the model was never called"),
        Option.when(leaked.nonEmpty)(
          s"$name: ${leaked.size} of ${reqs.size} model requests (${leaked.map(_.task).distinct}) " +
            s"carry the storage error text: ...${excerpt(leaked.head)}..."
        )
      ).flatten
    }
    assert(bad.isEmpty, bad.mkString("\n"))
  }

  test(
    "P11-R08-3d-3: through the REST service, a storage error text (retryable or permanent) behind a semantic hit is in no response, job, explain, evidence route, store item or log line"
  ) {
    for (err <- Vector(Transient, Permanent)) {
      val log = new Svc.CapturingLog
      val in = org.scholarchain.services.RuntimeInputs(
        Svc.config,
        Svc.settings,
        Svc.tokens,
        log = log,
        loadSemantic = (c, d) =>
          org.scholarchain.services.ports.SemanticFixtures
            .load(c, d)
            .map(sl =>
              sl.copy(ports = sl.ports.copy(objects = new DeniedObjects(sl.ports.objects, err)))
            )
      )
      val s = Svc.start(in, log)
      try {
        val r = s.query(Svc.BryantMetrics)
        assertEquals(r.status, 200, r.body.take(300))
        val queryId = r.json("queryId").str
        val explain = s.get(s"/v1/explain/$queryId")
        val evidence = s.get(s"/v1/queries/$queryId/evidence")
        val evidenceIds =
          "ev-[a-z-]+-[0-9a-f]{32}".r.findAllIn(evidence.body).toVector.distinct
        val each = evidenceIds.take(20).map(id => s.get(s"/v1/evidence/$id"))
        val tables = Vector(
          "scholarchain-local-query-job",
          "scholarchain-local-idempotency-key",
          "scholarchain-local-query-session",
          "scholarchain-local-evidence-bundle"
        )
        val bad =
          found("query response", r.body) ++
            found("explain", explain.body) ++
            found("evidence list", evidence.body) ++
            each.flatMap(e => found("evidence item", e.body)) ++
            tables.flatMap(t => s.rt.store.items(t).flatMap(i => found(s"store $t", i.toString))) ++
            log.all.flatMap(l => found("log", l)) ++
            found("metrics", s.get("/metrics").body)
        println(
          s"P11 PROVENANCE 3d-3 ${err().getClass.getSimpleName}: query=${r.status} explain=${explain.status} evidence=${evidence.status} " +
            s"evidenceItems=${each.size} logLines=${log.all.size}"
        )
        assert(evidenceIds.nonEmpty, evidence.body.take(300))
        assert(each.forall(_.status == 200), each.map(_.status).toString)
        assert(bad.isEmpty, bad.mkString("\n"))
      } finally s.close()
    }
  }
}
