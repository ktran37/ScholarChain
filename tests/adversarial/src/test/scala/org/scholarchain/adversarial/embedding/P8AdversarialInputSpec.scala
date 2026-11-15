package org.scholarchain.adversarial.embedding

import scala.util.Try

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.rag.embedding.TemplateRenderer
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.*
import org.scholarchain.storage.load.*

import P8Kit.*

/** P8-WO-03 item 7: adversarial inputs through rag's renderer and embedder in storage's loader:
  * text at and over the 8,192-character bound, control and separator characters, renderer failures
  * and faults, repeated keys and cross-index keys, metadata over the S3 Vectors bounds, and
  * unusable embeddings. Each changed summary is a valid core record unless the case is about an
  * invalid one, so the rule under test (rag's or storage's), not core, decides.
  */
class P8AdversarialInputSpec extends FunSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(10, "min")

  private def textOf(s: SemanticSummary): String = TemplateRenderer.render(s).toOption.get.text

  private def keyOf(s: SemanticSummary): String = VectorLoad.vectorKey(TestKit.RunId, s.summaryId)

  /** The run with summary `s` replaced by `t` (same position). */
  private def replacing(s: SemanticSummary, t: SemanticSummary): Map[String, Array[Byte]] =
    withLines(_.map(l => if (read(l).summaryId == s.summaryId) write(t) else l))

  private def docOf(f: TestKit.Fakes, s: SemanticSummary): Option[SemanticContextDocument] =
    vectorState(f)
      .get(keyOf(s))
      .map(v => SemanticContextDocument.read(objectAt(f, str(v._1, "textRef"))).toOption.get)

  private val paper =
    summaries.find(s => s.kind == SummaryKind.PAPER_OR_TOPIC && fact(s, "venueName").nonEmpty).get
  private val researcher = summaries.find(_.kind == SummaryKind.RESEARCHER_PROFILE).get

  /** A title of exactly `n` characters: words with single spaces, no space at either end. */
  private def title(n: Int): String = {
    val word = "graph neural networks for collaboration retrieval "
    val t = (word * (n / word.length + 1)).take(n)
    if (t.endsWith(" ")) t.dropRight(1) + "x" else t
  }

  test(
    "G7a: a paper at Spark's 8,192-character bound loads with its whole title; one character over is RECORD_INVALID"
  ) {
    val sparkOverhead = withFact(paper, "title", "T").renderedText.length - 1
    val ragOverhead = textOf(withFact(paper, "title", "T")).length - 1
    val longest = title(SemanticSummary.MaxRenderedTextLength - sparkOverhead)
    val atBound = withFact(paper, "title", longest)
    assertEquals(atBound.renderedText.length, SemanticSummary.MaxRenderedTextLength)
    val f = seeded(replacing(paper, atBound))
    val r = load(f, local)
    assertEquals(r.status, RunStatus.COMPLETED, r.toString)
    val doc = docOf(f, paper).getOrElse(fail("not loaded"))
    assert(doc.document.text.contains("\"" + longest + "\""), "title truncated")
    // for this paper (title, year, one venue) rag's text is not longer than Spark's, so it fits
    assert(ragOverhead <= sparkOverhead, s"rag $ragOverhead > Spark $sparkOverhead")
    assert(doc.document.text.length <= EmbeddingDocument.MaxTextLength)
    // one more character: the Spark record itself breaks core's bound (and its text hash)
    val g = seeded(
      withLines(
        _.map(l =>
          if (read(l).summaryId == paper.summaryId) write(atBound).replace(longest, longest + "y")
          else l
        )
      )
    )
    val r2 = load(g, local)
    assertEquals(r2.status, RunStatus.COMPLETED, r2.toString)
    assertEquals(rejections(g, r2).map(_.reason), Vector("RECORD_INVALID"))
    assertEquals(docOf(g, paper), None)
    println(
      s"P8-WO-03 G7a: Spark paper overhead $sparkOverhead chars, rag paper overhead $ragOverhead chars; " +
        s"at Spark's bound the rag text is ${doc.document.text.length} chars (the two bounds coincide for this paper)"
    )
  }

  /** A topic summary (no Spark producer yet; rag's topic template reads any source template) whose
    * only stated value is `name`.
    */
  private def topicSummary(name: String): SemanticSummary = {
    val subjects = Vector("openalex:T100")
    val id = StableIds
      .semanticSummaryId(
        SummaryKind.PAPER_OR_TOPIC,
        "topic-summary",
        1,
        paper.policyVersion,
        None,
        subjects
      )
      .toOption
      .get
    SemanticSummary(
      id,
      SummaryKind.PAPER_OR_TOPIC,
      "topic-summary",
      1,
      paper.policyVersion,
      None,
      subjects,
      Vector(SummaryFact("topicName", FactValueType.TEXT, name, "Topic.displayName")),
      subjects,
      name,
      paper.provenance.copy(sourceRecordId = id, textHash = Some(Hashing.textHash(name)))
    )
  }

  test(
    "G7a2: a topic text of exactly 8,192 characters is loaded whole and embedded; one character over is RENDER_INPUT_INVALID, never truncated"
  ) {
    val overhead = textOf(topicSummary("T")).length - 1
    val at = topicSummary(title(EmbeddingDocument.MaxTextLength - overhead))
    val over = topicSummary(title(EmbeddingDocument.MaxTextLength - overhead + 1))
    assertEquals(textOf(at).length, EmbeddingDocument.MaxTextLength)
    val f = seeded(withLines(_ :+ write(at)))
    val r = load(f, local)
    assertEquals(r.status, RunStatus.COMPLETED, r.toString)
    assertEquals(counts(f).last, 1)
    assertEquals(docOf(f, at).map(_.document.text.length), Some(EmbeddingDocument.MaxTextLength))
    val g = seeded(withLines(_ :+ write(over)))
    val r2 = load(g, local)
    assertEquals(r2.status, RunStatus.COMPLETED, r2.toString)
    val rej = rejections(g, r2)
    assertEquals(rej.map(_.reason), Vector("RENDER_INPUT_INVALID"))
    assert(rej.head.detail.contains("longer than 8192"), rej.head.detail)
    assertEquals((counts(g).last, docOf(g, over)), (0, None))
  }

  private def show(t: String): String =
    t.map(c => if (c < 32 || c > 126) f"\\u${c.toInt}%04x" else c.toString).mkString

  private val NEL = 0x85.toChar
  private val LS = 0x2028.toChar
  private val PS = 0x2029.toChar
  private val RLO = 0x202e.toChar

  /** ASCII controls (C0 and DEL) and an ANSI escape sequence. */
  private val AsciiHostile =
    s"Ann${0.toChar}Lee${7.toChar}${0x1b.toChar}[31m${0x0b.toChar}Line${0x7f.toChar}End${0x0d.toChar}${0x0a.toChar}Z"

  /** A C1 control (NEL, a Unicode line terminator), line and paragraph separators, and a bidi
    * override.
    */
  private val UnicodeHostile = s"Ann${NEL}Lee${LS}Line two${PS}Para${RLO}reversed"

  private def loadedWithName(name: String): (TestKit.Fakes, String, String) = {
    val f = seeded(replacing(researcher, renamed(researcher, name)))
    val r = load(f, local)
    assertEquals(r.status, RunStatus.COMPLETED, r.toString)
    val doc = docOf(f, researcher).getOrElse(fail("not loaded"))
    val ctx = retriever(f)
      .retrieveInRun(
        doc.document.text,
        TestKit.RunId,
        Vector(VectorIndexes.ResearcherProfile),
        1,
        Some(eqStr("researcherId", researcher.subjectIds.head))
      )
      .fold(e => fail(e), identity)
    assertEquals(ctx.hits.map(_.vectorKey), Vector(keyOf(researcher)))
    (f, doc.document.text, ctx.hits.head.excerpt)
  }

  test(
    "G7b: ASCII control characters (C0, DEL, CR/LF) in a fact value never reach the embedded text, the stored document or the context excerpt"
  ) {
    val (_, text, excerpt) = loadedWithName(AsciiHostile)
    assert(!text.exists(c => c < 0x20 || c == 0x7f), show(text))
    assert(!excerpt.exists(c => c < 0x20 || c == 0x7f), show(excerpt))
    println(s"P8-WO-03 G7b: embedded text ${show(text)}")
  }

  test(
    "G7c DEFECT (rag-engineer, LOW): C1 controls (U+0085 NEL) and U+2028/U+2029 in a fact value reach the embedded text and the excerpt, against EmbeddingTemplates.clean's contract"
  ) {
    // EmbeddingTemplates: "every run of whitespace or control characters becomes one space and
    // the ends are trimmed, so a value can never inject line structure". `clean` uses
    // "[\\s\\p{Cntrl}]+"; in java.util.regex `\p{Cntrl}` is ASCII only ([\x00-\x1F\x7F]) and `\s`
    // is [ \t\n\x0B\f\r], so U+0085 NEL (a C1 control and a Unicode line terminator), U+2028 LINE
    // SEPARATOR and U+2029 PARAGRAPH SEPARATOR pass through into the embedded text, the stored
    // semantic-context document and the excerpt handed to the synthesis agent.
    val (_, text, excerpt) = loadedWithName(UnicodeHostile)
    println(
      s"P8-WO-03 G7c: embedded text ${show(text)}; excerpt ${show(excerpt)}; bidi override U+202E kept: ${text.contains(RLO)}"
    )
    val breaks = Set(NEL, LS, PS)
    assert(!text.exists(breaks.contains), s"line terminators in the embedded text: ${show(text)}")
    assert(!excerpt.exists(breaks.contains), s"line terminators in the excerpt: ${show(excerpt)}")
    assert(
      !text.exists(c => Character.getType(c) == Character.CONTROL),
      s"C1 control in: ${show(text)}"
    )
  }

  test(
    "G7d: renderer faults (RenderError.Failed, a thrown RuntimeException) are RENDER_FAILED, keep the batch FAILED, and resume to COMPLETED with rag's renderer"
  ) {
    Vector[(String, SemanticSummary => Either[RenderError, EmbeddingDocument])](
      "Failed" -> (s =>
        if (s.summaryId == researcher.summaryId) Left(RenderError.Failed("injected"))
        else TemplateRenderer.render(s)
      ),
      "throws" -> (s =>
        if (s.summaryId == researcher.summaryId) throw new IllegalStateException("injected")
        else TemplateRenderer.render(s)
      )
    ).foreach { (label, g) =>
      val f = seeded()
      val r1 = load(f, local, new CountingRenderer(g))
      assertEquals((r1.status, vecEntry(r1).status), (RunStatus.PARTIAL, EntryStatus.FAILED), label)
      assertEquals(rejections(f, r1).map(_.reason), Vector("RENDER_FAILED"), label)
      assertEquals(docOf(f, researcher), None, label)
      val r2 = load(f, local)
      assertEquals(r2.status, RunStatus.COMPLETED, s"$label ${r2.toString}")
      assertEquals(docOf(f, researcher).map(_.document.text), Some(textOf(researcher)), label)
    }
  }

  test(
    "G7e: a renderer returning a document of another summary, or with a wrong text hash, is DOCUMENT_INVALID (a renderer fault), not stored"
  ) {
    val other = summaries(1)
    Vector[(String, SemanticSummary => Either[RenderError, EmbeddingDocument])](
      "other summary" -> (s =>
        if (s.summaryId == researcher.summaryId) TemplateRenderer.render(other)
        else TemplateRenderer.render(s)
      ),
      "wrong hash" -> (s =>
        TemplateRenderer
          .render(s)
          .map(d =>
            if (s.summaryId == researcher.summaryId) d.copy(textHash = Hashing.textHash("x")) else d
          )
      )
    ).foreach { (label, g) =>
      val f = seeded()
      val r = load(f, local, new CountingRenderer(g))
      assertEquals(r.status, RunStatus.PARTIAL, label)
      assertEquals(rejections(f, r).map(_.reason), Vector("DOCUMENT_INVALID"), label)
      assertEquals(docOf(f, researcher), None, label)
    }
  }

  test(
    "G7f: a renderer throwing a checked exception, or an embedder throwing, (outside the port contracts) is RENDER_FAILED / EMBEDDING_FAILED, does not escape the load, and the next loader proceeds"
  ) {
    // P8-REPAIR-03 contract: the loader maps a non-fatal throwable of the renderer or embedder to
    // RenderError.Failed / EmbedError.Unavailable (batch FAILED, retried next pass); the run lease
    // is released as for any PARTIAL pass. The outcomes are printed and asserted below.
    val f = seeded()
    val g = new CountingRenderer(s =>
      if (s.summaryId == researcher.summaryId)
        throw new java.io.IOException("injected checked exception")
      else TemplateRenderer.render(s)
    )
    val out = Try(load(f, local, g))
    println(
      "P8-WO-03 OBSERVATION G7f: renderer throwing java.io.IOException -> " +
        out.fold(
          e => s"load threw ${e.getClass.getName}: ${e.getMessage}",
          r => s"${r.status} ${rejections(f, r).map(_.reason)}"
        )
    )
    assert(out.isSuccess, s"the renderer's exception escaped the load: ${out.failed.toOption}")
    assertEquals(out.get.status, RunStatus.PARTIAL)
    assertEquals(rejections(f, out.get).map(_.reason), Vector("RENDER_FAILED"))
    // nothing for that summary was stored
    assertEquals(docOf(f, researcher), None)
    // what the next load (rag's renderer, same loader ID) and another loader see afterwards
    val next = Try(load(f, local))
    println(
      "P8-WO-03 OBSERVATION G7f: next load by the same loader -> " +
        next.fold(
          e => s"threw ${e.getClass.getName}",
          r => s"${r.status} ${r.refusal.getOrElse("")}"
        )
    )
    assertEquals(next.toOption.map(_.status), Some(RunStatus.COMPLETED))
    assertEquals(docOf(f, researcher).map(_.document.text), Some(textOf(researcher)))
    // an embedder that throws (also outside its port contract)
    val h = seeded()
    val thrower = new Embedder {
      val modelId: String = Model
      val dimension: Int = Dimension
      def embed(t: String): Either[EmbedError, Vector[Float]] =
        if (t == TemplateRenderer.render(researcher).toOption.get.text)
          throw new IllegalStateException("injected")
        else local.embed(t)
    }
    val out2 = Try(load(h, thrower))
    println(
      "P8-WO-03 OBSERVATION G7f: embedder throwing IllegalStateException -> " +
        out2.fold(
          e => s"load threw ${e.getClass.getName}: ${e.getMessage}",
          r => s"${r.status} ${rejections(h, r).map(_.reason)}"
        )
    )
    assert(out2.isSuccess, s"the embedder's exception escaped the load: ${out2.failed.toOption}")
    assertEquals(out2.get.status, RunStatus.PARTIAL)
    assert(rejections(h, out2.get).map(_.reason).forall(_ == "EMBEDDING_FAILED"))
    assert(rejections(h, out2.get).nonEmpty)
    assertEquals(docOf(h, researcher), None)
    val other = Try(
      new RunLoader(h.ports, settings.copy(loaderId = "adv-loader-2"), new TestKit.RecordingSleeper)
        .load(TestKit.location, inputs(local))
    )
    println(
      "P8-WO-03 OBSERVATION G7f: then another loader -> " +
        other.fold(
          e => s"threw ${e.getClass.getName}",
          r => s"${r.status} ${r.refusal.getOrElse("")}"
        )
    )
    // the run lease is not left held: another loader completes the run at once
    assertEquals(other.toOption.map(_.status), Some(RunStatus.COMPLETED), other.toString)
    assert(docOf(h, researcher).nonEmpty)
  }

  test(
    "G7g: a summary of a Spark template version rag does not read is RENDER_INPUT_INVALID (input-invalid): the run COMPLETES without it"
  ) {
    val v2 = {
      val id = StableIds
        .semanticSummaryId(
          researcher.kind,
          researcher.templateId,
          2,
          researcher.policyVersion,
          researcher.window,
          researcher.subjectIds
        )
        .toOption
        .get
      researcher.copy(
        summaryId = id,
        templateVersion = 2,
        provenance = researcher.provenance.copy(sourceRecordId = id)
      )
    }
    assert(Contracts.write(v2).isRight, Contracts.write(v2).toString)
    val f = seeded(withLines(_ :+ write(v2)))
    val r = load(f, local)
    assertEquals(r.status, RunStatus.COMPLETED, r.toString)
    val rej = rejections(f, r)
    assertEquals(rej.map(_.reason), Vector("RENDER_INPUT_INVALID"))
    assert(rej.head.detail.contains("reads Spark template researcher-profile/1"), rej.head.detail)
    assertEquals(vectors(f).size, 368)
    println(
      "P8-WO-03 OBSERVATION G7g: a new Spark template version is dropped as input-invalid and the run " +
        "still COMPLETES (only the rejected-record file shows it)"
    )
  }

  test(
    "G7h: repeated and cross-index keys: an identical line is folded, a summary ID moved to another index's subject is RECORD_INVALID"
  ) {
    val f = seeded(withLines(ls => ls :+ ls.head))
    val r = load(f, local)
    assertEquals(r.status, RunStatus.COMPLETED, r.toString)
    assertEquals(
      (vecEntry(r).duplicatesIdentical, vectors(f).size, rejections(f, r).size),
      (1L, 368, 0)
    )
    // the same summary ID with a topic subject (it would route to the topic index)
    val moved = paper.copy(subjectIds = Vector("openalex:T100"))
    assert(Contracts.write(moved).isLeft)
    val raw = ujson.read(write(paper))
    raw("subjectIds") = ujson.Arr("openalex:T100")
    val g = seeded(withLines(ls => ls :+ ujson.write(raw)))
    val r2 = load(g, local)
    assertEquals(r2.status, RunStatus.COMPLETED, r2.toString)
    assertEquals(rejections(g, r2).map(_.reason), Vector("RECORD_INVALID"))
    assertEquals(counts(g).last, 0)
    // every key is in exactly one index, and every document object key names that index
    val all = vectors(g)
    assertEquals(all.map(_._2.key).distinct.size, all.size)
    all.foreach((id, v) =>
      assert(str(v.metadata, "textRef").contains(s"/semantic-context/$id/"), v.key)
    )
  }

  test(
    "G7i: identical texts of different summaries share one stored embedding and one embedder call, and keep distinct keys and documents"
  ) {
    val f = seeded()
    val e = counting()
    assertEquals(load(f, e).status, RunStatus.COMPLETED)
    val groups = summaries.groupBy(textOf).filter(_._2.size > 1)
    val distinct = summaries.map(textOf).distinct.size
    assertEquals((e.calls, cacheKeys(f).size), (distinct, distinct))
    groups.foreach { (t, ss) =>
      val docs = ss.map(s => docOf(f, s).get)
      assertEquals(docs.map(_.vectorKey).distinct.size, ss.size, t)
      assert(docs.forall(_.document.text == t))
      assertEquals(docs.map(_.summary.summaryId).toSet, ss.map(_.summaryId).toSet)
    }
    println(
      s"P8-WO-03 G7i: ${summaries.size} summaries, $distinct distinct texts; shared texts: " +
        groups.toVector.sortBy(_._1).map((t, ss) => s"'$t' x${ss.size}").mkString("; ")
    )
  }

  test(
    "G7j: metadata over the S3 Vectors bound is VECTOR_METADATA_INVALID before any embedding; at the bound it loads"
  ) {
    val over = withFact(paper, "source", "s" * 33)
    val at = withFact(paper, "source", "s" * 32)
    val f = seeded(replacing(paper, over))
    val e = counting()
    val r = load(f, e)
    assertEquals(r.status, RunStatus.COMPLETED, r.toString)
    assertEquals(rejections(f, r).map(_.reason), Vector("VECTOR_METADATA_INVALID"))
    assertEquals(docOf(f, paper), None)
    val g = seeded(replacing(paper, at))
    val r2 = load(g, local)
    assertEquals(r2.status, RunStatus.COMPLETED, r2.toString)
    assertEquals(docOf(g, paper).map(_.summary), Some(at))
    // a 64-character template ID (the longest EmbeddingDocument and the metadata bound allow)
    val longId = "e" + "x" * 63
    val h = seeded()
    val r3 = load(
      h,
      local,
      new CountingRenderer(s => TemplateRenderer.render(s).map(_.copy(templateId = longId)))
    )
    assertEquals(r3.status, RunStatus.COMPLETED, r3.toString)
    assert(vectors(h).forall((_, v) => str(v.metadata, "templateId") == longId))
  }

  test(
    "G7k: an unusable embedding (wrong length, NaN, all zero) is EMBEDDING_INVALID, never stored or cached; the resume COMPLETES"
  ) {
    val victim = textOf(researcher)
    Vector[(String, Vector[Float])](
      "short" -> Vector.fill(Dimension - 1)(0.1f),
      "nan" -> (Float.NaN +: Vector.fill(Dimension - 1)(0.1f)),
      "zero" -> Vector.fill(Dimension)(0f)
    ).foreach { (label, bad) =>
      val f = seeded()
      val inner = new Embedder {
        val modelId: String = Model
        val dimension: Int = Dimension
        def embed(t: String): Either[EmbedError, Vector[Float]] =
          if (t == victim) Right(bad) else local.embed(t)
      }
      val r1 = load(f, inner)
      assertEquals(r1.status, RunStatus.PARTIAL, label)
      assert(rejections(f, r1).map(_.reason).forall(_ == "EMBEDDING_INVALID"), label)
      assertEquals(docOf(f, researcher), None, label)
      val k = S3Layout
        .embeddingCache(TestKit.Storage, Model, Dimension, Hashing.textHash(victim))
        .toOption
        .get
      assertEquals(f.objects.bytesOf(k.bucket, k.key), None, label)
      assertEquals(load(f, local).status, RunStatus.COMPLETED, label)
      assert(docOf(f, researcher).nonEmpty, label)
    }
  }
}
