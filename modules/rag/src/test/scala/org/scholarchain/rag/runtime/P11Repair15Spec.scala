package org.scholarchain.rag.runtime

import java.util.concurrent.ConcurrentLinkedQueue

import scala.jdk.CollectionConverters.*

import munit.FunSuite

import org.scholarchain.rag.context.{DocumentFault, SemanticDocuments}
import org.scholarchain.rag.llm.{
  LanguageModel,
  LocalLanguageModel,
  ModelError,
  ModelRequest,
  ModelResponse
}
import org.scholarchain.storage.api.*

/** Phase 11 repair 15 (P11-R08-3d-2, LOW): the text of a storage error behind a semantic hit never
  * reaches a `RejectedHit.detail`, and so never the synthesis input sent to the language model.
  * `SemanticDocuments.get` turns every object-store failure (and an invalid object key) into a
  * `DocumentFault.Unavailable` with one of the fixed texts in
  * `SemanticDocuments.StorageFaultTexts`. Inputs: rag's vendored Phase 7 sample with its semantic
  * fixtures (`RuntimeFixtures`) and an `ObjectStore` that fails every `get` with a synthetic
  * provider text (a marker, an account number and an ARN; not a credential).
  */
class P11Repair15Spec extends FunSuite {

  private val Marker = "P11R15DETAILq7Z"
  private val ProviderText =
    s"AccessDenied $Marker arn:aws:sts::123456789012:assumed-role/p11-reader/i-0abc request 51f2"
  private val Forbidden = Vector(Marker, "123456789012", "arn:aws")

  /** Every shape of storage error a live adapter could return, each carrying the provider text. */
  private val errors: Vector[StorageError] = Vector(
    StorageError.Transient("s3:GetObject", ProviderText),
    StorageError.Invalid(ProviderText),
    StorageError.NotFound(ProviderText),
    StorageError.LimitExceeded(ProviderText, ProviderText),
    StorageError.ConditionFailed(ProviderText, ProviderText)
  )

  /** Every `get` fails with `err`; everything else is delegated. */
  final class FailingObjects(inner: ObjectStore, err: StorageError) extends ObjectStore {
    def putIfAbsent(k: ObjectKey, b: Array[Byte], m: ObjectMeta) = inner.putIfAbsent(k, b, m)
    def get(k: ObjectKey): Either[StorageError, StoredObject] = Left(err)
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

  private def leaks(text: String): Vector[String] = Forbidden.filter(text.contains)

  private val Question =
    "How many distinct coauthors does Randal E. Bryant have between 1996 and 2009?"

  test("SemanticDocuments.get: a storage error becomes a fixed text, never the store's message") {
    val (ports, _) = RuntimeFixtures.sharedSemantic
    val ref = "s3://bucket/semantic-context/doc.json"
    for (e <- errors) {
      val got = SemanticDocuments.get(new FailingObjects(ports.objects, e), ref)
      got match {
        case Left(f @ DocumentFault.Unavailable(detail)) =>
          assertEquals(f.reason, "DOCUMENT_UNAVAILABLE")
          assertEquals(leaks(detail), Vector.empty, s"${e.getClass.getSimpleName}: $detail")
          assert(SemanticDocuments.StorageFaultTexts.contains(detail), detail)
        case other => fail(s"${e.getClass.getSimpleName}: $other")
      }
    }
    // a broken port that returns Left(null) still gives a fixed text
    val nul = SemanticDocuments.get(new FailingObjects(ports.objects, null), ref)
    assert(
      nul.left.exists(f => SemanticDocuments.StorageFaultTexts.contains(f.detail)),
      nul.toString
    )
  }

  test("SemanticDocuments.get: an invalid object key is a fixed text, never the key") {
    val (ports, _) = RuntimeFixtures.sharedSemantic
    val got = SemanticDocuments.get(ports.objects, s"s3://bucket/a/../$Marker.json")
    assert(got.left.exists(_.isInstanceOf[DocumentFault.Unavailable]), got.toString)
    assertEquals(got.left.toOption.map(f => leaks(f.detail)), Some(Vector.empty), got.toString)
    assert(got.left.exists(f => SemanticDocuments.StorageFaultTexts.contains(f.detail)))
  }

  test(
    "P11-R08-3d-2: a rejected hit's storage error text is in no model request; the hit is still rejected as DOCUMENT_UNAVAILABLE"
  ) {
    for (e <- errors) {
      val base = RuntimeFixtures.sample()
      val (ports, _) = RuntimeFixtures.sharedSemantic
      val s = base.copy(semantic = Some(ports.copy(objects = new FailingObjects(ports.objects, e))))
      val model = new RecordingModel
      val o = s.ask(Question, model)
      val name = e.getClass.getSimpleName
      val rejected = o.semanticContext.toVector.flatMap(_.rejected)
      assert(rejected.exists(_.reason == "DOCUMENT_UNAVAILABLE"), s"$name: $rejected")
      val reqs = model.requests.asScala.toVector
      assert(reqs.nonEmpty, s"$name: the model was never called")
      val leaked = reqs.filter(r => leaks(r.inputJson).nonEmpty || leaks(r.systemPrompt).nonEmpty)
      assertEquals(
        leaked.map(_.task),
        Vector.empty,
        s"$name: model requests carry the storage error text"
      )
      assert(
        rejected.forall(r => SemanticDocuments.StorageFaultTexts.contains(r.detail)),
        s"$name: ${rejected.map(_.detail)}"
      )
    }
  }
}
