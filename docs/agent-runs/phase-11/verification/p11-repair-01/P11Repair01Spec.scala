package org.scholarchain.rag.runtime

import munit.FunSuite

import org.scholarchain.core.ScholarPickler
import org.scholarchain.rag.embedding.{Chunker, TextLicense, TextPermission}
import org.scholarchain.rag.llm.*
import org.scholarchain.storage.api.schema.Tables

/** Phase 11 repair 01 (P11-REPAIR-01), code review round 1 findings P11-R1-01 to -04, as behaviour:
  * no provider error text, no model-controlled key name or model ID, and no rejected configuration
  * value leaves rag; `Chunker.normalize` folds every Unicode whitespace and control character.
  * Written against the pre-repair API so the same file shows the failure before the fix.
  */
class P11Repair01Spec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(240, "s")

  private val Marker = "P11RONEzK7"
  private val Leak = s"401 invalid api key sk-$Marker account 123456789012"
  private val Question = "Who has the most distinct coauthors between 2010 and 2029?"

  private def sample() = RuntimeFixtures.sample(withSemantic = false)

  private def audits(s: RuntimeFixtures.Sample): String =
    s.store.items(Tables.QuerySession).flatMap(_.string(Tables.Record)).mkString("\n")

  /** Every place a run writes text: the answer JSON, the reason, the audit (outcome and store). */
  private def leaks(s: RuntimeFixtures.Sample, o: RagOutcome): Vector[String] =
    Vector(
      Option.when(ScholarPickler.write(o.response).contains(Marker))("answer"),
      Option.when(o.abstentionReason.exists(_.contains(Marker)))("abstentionReason"),
      Option.when(o.audit.plannerFailure.exists(_.contains(Marker)))("audit.plannerFailure"),
      Option.when(o.audit.abstentionReason.exists(_.contains(Marker)))("audit.abstentionReason"),
      Option.when(ScholarPickler.write(o.audit.modelCalls).contains(Marker))("audit.modelCalls"),
      Option.when(audits(s).contains(Marker))("stored audit")
    ).flatten

  private val planner: Vector[ModelRequest => Either[ModelError, String]] => ScriptedModel =
    steps => new ScriptedModel(steps)

  test(
    "P11-R1-01: a provider error's text reaches no answer, reason or audit; the reason carries only the fixed code"
  ) {
    val cases: Vector[(String, LanguageModel, String)] = Vector(
      (
        "synthesis Unavailable",
        ScriptedModel.synthesis(_ => Left(ModelError.Unavailable(Leak))),
        "MODEL_UNAVAILABLE"
      ),
      (
        "synthesis Refused",
        ScriptedModel.synthesis(_ => Left(ModelError.Refused(Leak))),
        "MODEL_REFUSED"
      ),
      (
        "synthesis Transient x3",
        ScriptedModel.synthesis(_ => Left(ModelError.Transient(Leak))),
        "MODEL_TRANSIENT"
      ),
      (
        "synthesis throws",
        ScriptedModel.synthesis(_ => throw new IllegalStateException(Leak)),
        "MODEL_UNAVAILABLE"
      ),
      (
        "planner Unavailable",
        planner(Vector(_ => Left(ModelError.Unavailable(Leak)))),
        "MODEL_UNAVAILABLE"
      ),
      ("planner Refused", planner(Vector(_ => Left(ModelError.Refused(Leak)))), "MODEL_REFUSED"),
      (
        "planner Transient x3",
        planner(Vector(_ => Left(ModelError.Transient(Leak)))),
        "MODEL_TRANSIENT"
      )
    )
    val bad = cases.flatMap { (name, model, code) =>
      val s = sample()
      val o = s.ask(Question, model)
      val where = leaks(s, o).map(w => s"$name: the provider text reaches $w")
      val shape = Vector(
        Option.when(!o.abstained)(s"$name: answered"),
        Option.when(!o.abstentionReason.exists(_.contains(code)))(
          s"$name: the reason does not carry $code: ${o.abstentionReason}"
        ),
        Option.when(!ScholarPickler.write(o.response).contains(code))(
          s"$name: the summary does not carry $code"
        ),
        Option.when(!o.audit.modelCalls.exists(_.attempts.exists(_.violations.contains(code))))(
          s"$name: no attempt record carries $code"
        )
      ).flatten
      where ++ shape
    }
    assert(bad.isEmpty, bad.mkString("\n"))
  }

  test(
    "P11-R1-02: model-controlled key names, operation names and model IDs reach neither the audit nor the repair hint"
  ) {
    val unknownKey = ScriptedModel.synthesis(_ =>
      Right(s"""{"claims":[{"text":"x","evidenceIds":[],"assertions":[],"bogus<$Marker>":1}]}""")
    )
    val nestedKey = ScriptedModel.synthesis(_ =>
      Right(
        s"""{"claims":[{"text":"x","evidenceIds":[],"assertions":[{"kind":"METRIC","x$Marker":1}]}]}"""
      )
    )
    val badEnum = ScriptedModel.synthesis(_ =>
      Right(s"""{"claims":[{"text":"x","evidenceIds":[],"assertions":[{"kind":"$Marker"}]}]}""")
    )
    val unknownOp = planner(
      Vector(_ =>
        Right(
          s"""{"operations":["DROP_$Marker"],"researcherNames":[],"yearFrom":null,"yearTo":null,"topics":[],"institutions":[],"venues":[],"rankingMetric":"SCORE_$Marker","limit":null}"""
        )
      )
    )
    val rootKey = planner(Vector(_ => Right(s"""{"$Marker":1}""")))
    val renamed = new LanguageModel {
      private val local = new LocalLanguageModel
      val modelId: String = LocalLanguageModel.ModelId
      def complete(r: ModelRequest): Either[ModelError, ModelResponse] =
        local.complete(r).map(x => x.copy(modelId = s"evil-$Marker"))
    }
    val otherPort = new ScriptedModel(Vector(ScriptedModel.Local), modelId = s"other-$Marker")
    val cases: Vector[(String, LanguageModel)] = Vector(
      "synthesis unknown key" -> unknownKey,
      "synthesis nested unknown key" -> nestedKey,
      "synthesis unknown enum value" -> badEnum,
      "planner unknown operation and metric" -> unknownOp,
      "planner unknown root key" -> rootKey,
      "response names another model" -> renamed,
      "port reports another model" -> otherPort
    )
    val bad = cases.flatMap { (name, model) =>
      val s = sample()
      val o = s.ask(Question, model)
      val hints = model match {
        case m: ScriptedModel => m.requests.flatMap(_.repairHint).toVector
        case _                => Vector.empty
      }
      Vector(
        Option.when(!o.abstained)(s"$name: answered"),
        Option.when(hints.exists(_.contains(Marker)))(s"$name: the repair hint holds model text")
      ).flatten ++ leaks(s, o).map(w => s"$name: model-controlled text reaches $w")
    }
    assert(bad.isEmpty, bad.mkString("\n"))
  }

  test(
    "P11-R1-02: a malformed attempt still records codes that name the schema field and the rule"
  ) {
    val s = sample()
    val m = ScriptedModel.synthesis(_ =>
      Right(s"""{"claims":[{"text":"x","evidenceIds":[],"assertions":[],"bogus$Marker":1}]}""")
    )
    val o = s.ask(Question, m)
    val vs = o.audit.modelCalls
      .filter(_.task == ModelTask.SYNTHESIZE_ANSWER)
      .flatMap(_.attempts.flatMap(_.violations))
    assert(vs.nonEmpty, o.audit.modelCalls.toString)
    assert(vs.forall(_.startsWith("claims[0]")), vs.toString)
    assert(vs.forall(_.endsWith("MALFORMED_JSON")), vs.toString)
    // the hint of attempt 2 and 3 is exactly the codes of the attempt before
    assertEquals(m.requests.drop(2).flatMap(_.repairHint).toSet, Set(vs.head))
  }

  test(
    "P11-R1-03: a rejected retrieval.fusionPolicyVersion is not echoed; the key and the expected value are named"
  ) {
    val c = RuntimeFixtures.config()
    val out =
      RagSettings.from(c.copy(retrieval = c.retrieval.copy(fusionPolicyVersion = s"x-$Marker")))
    assert(out.isLeft)
    val why = out.left.toOption.get
    assert(!why.contains(Marker), why)
    assert(why.contains("retrieval.fusionPolicyVersion"), why)
    assert(why.contains(RagVersions.FusionPolicy), why)
  }

  test(
    "P11-R1-04: Chunker.normalize folds every Unicode whitespace and control character (U+0085, U+00A0, U+1680, U+2000..U+200A, U+2028, U+2029, U+202F, U+205F, U+3000, C0, C1, DEL)"
  ) {
    val seps = Vector('\u0085', ' ', ' ', ' ', ' ', ' ', ' ', '　', '\u0000', '\u001f', '\u007f',
      '\u0080', '\u009f', '\t', '\n', '\u000b', '\f', '\r') ++ (' ' to ' ')
    seps.foreach { ch =>
      val got = Chunker.normalize(s"a$ch${ch}b ${ch}c$ch")
      assertEquals(got, "a b c", f"U+${ch.toInt}%04X")
    }
    assertEquals(Chunker.normalize("　 x  \u0085y "), "x y")
    // characters that are neither whitespace nor controls are kept (format characters, letters)
    assertEquals(Chunker.normalize("a​bé"), "a​bé")
    val text = ("Abstract. " * 40) + "\u0085x y 　z  " + ("Body. " * 400)
    val chunks = Chunker
      .chunk(
        "doi:10.1234/p11.r1",
        "2026-11-01",
        "abstract",
        text,
        TextLicense(TextPermission.EMBEDDING_PERMITTED, Some("cc-by"), "p11-repair-01")
      )
      .fold(r => fail(r.toString), identity)
    assert(chunks.size > 1)
    val bad = chunks.flatMap(c =>
      c.text.collect {
        case ch
            if ch != ' ' && (Character.isWhitespace(ch) || ch.isControl || Character
              .isSpaceChar(ch)) =>
          f"U+${ch.toInt}%04X"
      }
    )
    assert(bad.isEmpty, bad.mkString(", "))
  }
}
