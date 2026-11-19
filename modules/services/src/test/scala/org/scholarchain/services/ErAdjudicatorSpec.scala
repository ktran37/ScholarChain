package org.scholarchain.services

import munit.FunSuite

import org.scholarchain.core.ResolutionTask
import org.scholarchain.entityresolution.adjudicate.*
import org.scholarchain.entityresolution.ids.{IdComparison, IdVerdict}
import org.scholarchain.rag.llm.*
import org.scholarchain.rag.runtime.{PromptSpec, Prompts}
import org.scholarchain.services.er.{AdjudicationProvenance, LanguageModelAdjudicator}

/** P13B-B6 item 4 and review P13B-R5-02: the entity-resolution `Adjudicator` over rag's
  * `LanguageModel`. Synthetic pairs only: no split manifest, label file or HELD_OUT pair is read.
  */
class ErAdjudicatorSpec extends FunSuite {

  private val L = "am-v1:" + "1" * 32
  private val R = "am-v1:" + "2" * 32

  private val candidate = AdjudicationCandidate(
    ResolutionTask.RESEARCHER_IDENTITY,
    L,
    R,
    Map("name" -> "Synthetic Person A", "affiliation" -> "Example Institute"),
    Map("name" -> "Synthetic Person A.", "affiliation" -> "Example Institute"),
    Vector("nameSimilarity", "affiliationMatch"),
    0.55
  )
  private val noIds = IdComparison(IdVerdict.NONE, Vector.empty, Vector.empty, Vector.empty)

  private val base =
    AdjudicationConfig.disabled.copy(enabled = true, maxCalls = 5, policyVersion = "test")

  private def answer(verdict: String = "accept") =
    ujson.write(
      ujson.Obj(
        "schema" -> "adjudication-response/1",
        "verdict" -> verdict,
        "leftId" -> L,
        "rightId" -> R,
        "evidence" -> ujson.Arr("nameSimilarity"),
        "rationale" -> "synthetic: the names and affiliations agree"
      )
    )

  /** A model that records its requests and answers as `respondAs`. */
  final class Recording(
      val modelId: String = "claude-haiku-5-5",
      respondAs: String = "claude-haiku-5-5",
      out: Either[ModelError, String] = Right("")
  ) extends LanguageModel {
    @volatile var requests: Vector[ModelRequest] = Vector.empty
    def complete(r: ModelRequest): Either[ModelError, ModelResponse] = synchronized {
      requests :+= r
      out.map(o => ModelResponse(respondAs, if (o.isEmpty) answer() else o, None))
    }
  }

  private def run(
      model: LanguageModel,
      cache: AdjudicationCache = new InMemoryAdjudicationCache
  ) = {
    val adapter = new LanguageModelAdjudicator(model)
    val b = new BoundedAdjudicator(adapter.config(base), adapter, cache)
    try b.adjudicate(candidate, noIds)
    finally b.close()
  }

  private def cfgOf(m: LanguageModel, prompt: PromptSpec = Prompts.Adjudication) =
    new LanguageModelAdjudicator(m, prompt).config(base)

  test(
    "one adjudication: the rag prompt and the candidate block go to the model; the answer is checked"
  ) {
    val m = new Recording()
    run(m) match {
      case AdjudicationOutcome.Decided(v, false, _) => assertEquals(v.verdict, Verdict.ACCEPT)
      case other                                    => fail(other.toString)
    }
    val r = m.requests.head
    assertEquals(r.task, ModelTask.ADJUDICATE_MATCH)
    assertEquals(
      (r.promptId, r.promptSha256),
      (Prompts.Adjudication.id, Prompts.Adjudication.sha256)
    )
    assertEquals(r.systemPrompt, Prompts.Adjudication.text)
    assertEquals(r.inputJson, PromptV1.canonicalInput(candidate, cfgOf(m)))
  }

  test("R5-02: provenance names the rag prompt and its sha256, and the configured model") {
    val m = new Recording()
    val cfg = cfgOf(m)
    assertEquals(
      cfg.promptVersion,
      s"${Prompts.Adjudication.id}@${Prompts.Adjudication.sha256}"
    )
    assertEquals(cfg.modelVersion, "claude-haiku-5-5")
    assertNotEquals(cfg.promptVersion, PromptV1.Version)
  }

  test("R12-03: the prompt version carries exactly one sha256: prefix") {
    val m = new Recording()
    val other = PromptSpec(
      Prompts.Adjudication.id,
      Prompts.Adjudication.file,
      Prompts.Adjudication.text + "\nAnother rule."
    )
    for (p <- Vector(Prompts.Adjudication, other)) {
      val v = new LanguageModelAdjudicator(m, p).config(base).promptVersion
      // `PromptSpec.sha256` is already `sha256:<hex>`
      assert(p.sha256.startsWith("sha256:"), p.sha256)
      assertEquals(v, s"${p.id}@${p.sha256}")
      assertEquals("sha256:".r.findAllMatchIn(v).size, 1, v)
      assert(!v.contains("sha256:sha256:"), v)
      assert(v.matches(s"\\Q${p.id}\\E@sha256:[0-9a-f]{64}"), v)
    }
    assertEquals(AdjudicationProvenance.RuleVersion, "services-er-adjudicator/4")
  }

  test("R5-02: a change of the rag prompt text changes the ER cache key") {
    val m = new Recording()
    val changed = PromptSpec(
      Prompts.Adjudication.id,
      Prompts.Adjudication.file,
      Prompts.Adjudication.text + "\nOne more rule."
    )
    val k1 = AdjudicationCache.key(candidate, cfgOf(m))
    val k2 = AdjudicationCache.key(candidate, cfgOf(m, changed))
    assertNotEquals(k1, k2)
    // and a verdict cached under the old prompt is not reused under the new one
    val cache = new InMemoryAdjudicationCache
    run(m, cache)
    val adapter = new LanguageModelAdjudicator(m, changed)
    val b = new BoundedAdjudicator(adapter.config(base), adapter, cache)
    try
      b.adjudicate(candidate, noIds) match {
        case AdjudicationOutcome.Decided(_, fromCache, _) => assert(!fromCache)
        case other                                        => fail(other.toString)
      }
    finally b.close()
    assertEquals(
      m.requests.last.promptSha256,
      changed.sha256,
      "the prompt sent is the prompt named"
    )
  }

  test("R7-07: the config comes from the adapter; the prompt it names is the prompt it sends") {
    val m = new Recording()
    val other = PromptSpec(
      Prompts.Adjudication.id,
      Prompts.Adjudication.file,
      Prompts.Adjudication.text + "\nA different rule."
    )
    for (p <- Vector(Prompts.Adjudication, other)) {
      val adapter = new LanguageModelAdjudicator(m, p)
      val cfg = adapter.config(base)
      assertEquals(adapter.promptSpec, p)
      assertEquals(cfg.promptVersion, AdjudicationProvenance.promptVersion(p))
      assertEquals(cfg.modelVersion, m.modelId)
      // the rest of `base` is kept
      assertEquals(
        cfg.copy(promptVersion = "", modelVersion = ""),
        base.copy(promptVersion = "", modelVersion = "")
      )
      val b = new BoundedAdjudicator(cfg, adapter, new InMemoryAdjudicationCache)
      try b.adjudicate(candidate, noIds)
      finally b.close()
      val sent = m.requests.last
      assertEquals(s"${sent.promptId}@${sent.promptSha256}", cfg.promptVersion)
      assertEquals(sent.systemPrompt, p.text)
    }
    // a model without an ID: the config names none, and the call fails closed
    val noId = new LanguageModel {
      val modelId: String = null
      def complete(r: ModelRequest) = fail("never called")
    }
    assertEquals(new LanguageModelAdjudicator(noId).config(base).modelVersion, "")
  }

  test("R5-02: a response naming another model is refused (fail closed, not cached)") {
    val m = new Recording(respondAs = "claude-other-model")
    val cache = new InMemoryAdjudicationCache
    run(m, cache) match {
      case AdjudicationOutcome.FailedClosed(_, detail) =>
        assert(detail.contains("LLM_MODEL_ID_MISMATCH"), detail)
      case other => fail(other.toString)
    }
    assertEquals(cache.size, 0)
  }

  test("model errors fail closed with fixed texts; no provider detail passes") {
    val leak = "provider text arn:aws:iam::000000000000:role/x sk-ant-TEST"
    for (
      e <- Vector(
        ModelError.Transient(leak),
        ModelError.Refused(leak),
        ModelError.Unavailable(leak)
      )
    ) {
      run(new Recording(out = Left(e))) match {
        case AdjudicationOutcome.FailedClosed(code, detail) =>
          assertEquals(code, "LLM_UNAVAILABLE");
          assert(!detail.contains("arn:") && !detail.contains("sk-ant"), detail)
        case other => fail(other.toString)
      }
    }
    val throwing = new LanguageModel {
      val modelId = "claude-haiku-5-5"
      def complete(r: ModelRequest) = throw new RuntimeException(leak)
    }
    run(throwing) match {
      case AdjudicationOutcome.FailedClosed(_, detail) => assert(!detail.contains("arn:"), detail)
      case other                                       => fail(other.toString)
    }
  }

  test("an authoritative identifier conflict is never sent to the model") {
    val m = new Recording()
    val adapter = new LanguageModelAdjudicator(m)
    val b = new BoundedAdjudicator(adapter.config(base), adapter, new InMemoryAdjudicationCache)
    try
      assertEquals(
        b.adjudicate(candidate, noIds.copy(verdict = IdVerdict.CONFLICT)),
        AdjudicationOutcome.Skipped("AUTHORITATIVE_CONFLICT")
      )
    finally b.close()
    assert(m.requests.isEmpty)
  }

  test(
    "R10-01: a derived per-call timeout replaces the policy timeout and is named in describe; without one nothing changes"
  ) {
    val m = new Recording()
    val plain = new LanguageModelAdjudicator(m)
    assertEquals(plain.config(base).timeoutMillis, base.timeoutMillis)
    assertEquals(plain.describe, "MODEL:claude-haiku-5-5")
    val derived = new LanguageModelAdjudicator(m, callTimeoutMs = Some(435000))
    val cfg = derived.config(base)
    assertEquals(cfg.timeoutMillis, 435000)
    assertEquals(cfg.copy(timeoutMillis = base.timeoutMillis), plain.config(base))
    assertEquals(
      derived.describe,
      "MODEL:claude-haiku-5-5;callTimeoutMs=435000;services-er-call-timeout/1"
    )
    assertEquals(AdjudicationProvenance.RuleVersion, "services-er-adjudicator/4")
  }

  test("R10-01: the admission check refuses a call before any request; the counters show it") {
    val m = new Recording()
    @volatile var refuse: Option[String] = None
    val adapter = new LanguageModelAdjudicator(m, admit = () => refuse)
    val b = new BoundedAdjudicator(adapter.config(base), adapter, new InMemoryAdjudicationCache)
    try {
      assert(b.adjudicate(candidate, noIds).isInstanceOf[AdjudicationOutcome.Decided])
      refuse = Some("synthetic: the job is stopping")
      val other = candidate.copy(rightId = "am-v1:" + "3" * 32)
      b.adjudicate(other, noIds) match {
        case AdjudicationOutcome.FailedClosed(code, detail) =>
          assertEquals(code, "LLM_UNAVAILABLE")
          assert(detail.contains("not started"), detail)
        case o => fail(o.toString)
      }
    } finally b.close()
    assertEquals(m.requests.size, 1, "the refused call sent nothing")
    assertEquals(adapter.modelCallsStarted, 1L)
    assertEquals(adapter.modelCallsNotStarted, 1L)
    // a throwing check refuses too (fail closed)
    val t = new LanguageModelAdjudicator(m, admit = () => throw new IllegalStateException("x"))
    assert(
      t.complete(PromptV1.render(candidate, t.config(base))).left.exists(_.contains("not started"))
    )
    assertEquals(m.requests.size, 1)
  }

  test("R10-04: recordedClient is Invalid for a non-local model without a descriptor") {
    assertEquals(
      new LanguageModelAdjudicator(new Recording()).recordedClient,
      Some(ClientDescriptor.Invalid)
    )
    assertEquals(
      new LanguageModelAdjudicator(
        new Recording(modelId = LocalLanguageModel.ModelId)
      ).recordedClient,
      None
    )
    val noId = new LanguageModel {
      def modelId: String = null
      def complete(r: ModelRequest) = Left(ModelError.Unavailable("x"))
    }
    assertEquals(new LanguageModelAdjudicator(noId).recordedClient, Some(ClientDescriptor.Invalid))
  }
}
