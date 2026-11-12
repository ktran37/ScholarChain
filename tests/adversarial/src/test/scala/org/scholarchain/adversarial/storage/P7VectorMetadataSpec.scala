package org.scholarchain.adversarial.storage

import org.scholarchain.core.*
import org.scholarchain.spark.SparkSuite
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.*
import org.scholarchain.storage.load.*

import P7Kit.*

/** P7-WO-06 item 4: the Spark semantic summaries (S3_VECTORS JSON_LINES) through the loader into
  * the in-memory vector index: duplicate vector keys, long text refused in vector metadata, missing
  * and malformed metadata. Each changed summary stays a valid core record where the case needs it
  * (so the loader's own rule, not core, is what refuses it).
  */
class P7VectorMetadataSpec extends SparkSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(20, "min")

  private lazy val x: SparkExport = P7Export.get(this)
  private def run = x.run
  private val Summaries = "semantic-summaries"

  private def summaries: Vector[SemanticSummary] =
    run.jsonl(Summaries).map(readJson[SemanticSummary])

  private def allVectors(f: TestKit.Fakes): Vector[VectorRecord] =
    TestKit.Specs.flatMap(s =>
      f.vectors.vectors(VectorIndexes.physicalName(s.id, TestKit.IndexNames).toOption.get)
    )

  private def vectorEntry(r: LoadReport) =
    entryOf(r, LoadTarget.S3_VECTORS, Summaries, OutputFormat.JSON_LINES)

  /** The rejected-record lines the loader stored for the vector entry. */
  private def rejections(f: TestKit.Fakes, r: LoadReport): Vector[RejectedRecord] =
    r.rejectionObjects.filter(_.contains("/S3_VECTORS/")).flatMap { uri =>
      val k = uri.stripPrefix(s"s3://${TestKit.Storage.curatedBucket}/")
      linesOf(f.objects.bytesOf(TestKit.Storage.curatedBucket, k).get)
        .map(l =>
          Contracts
            .parse[RejectedRecord](l)(using RejectedRecord.rw)
            .fold(e => fail(e.toString), identity)
        )
    }

  private def load(r: RunFixture): (TestKit.Fakes, LoadReport) = {
    val f = x.seeded(r)
    (f, loaderOf(f).load(r.location, x.inputs))
  }

  /** The summary with its rendered text replaced by `text` and its `textHash` recomputed (callers
    * keep every fact stated in the new text).
    */
  private def withText(s: SemanticSummary, text: String): SemanticSummary =
    s.copy(
      renderedText = text,
      provenance = s.provenance.copy(textHash = Some(Hashing.textHash(text)))
    )

  test(
    "4. baseline: every summary becomes one vector keyed <run>/<summaryId>; metadata holds references only"
  ) {
    val (f, r) = load(run)
    assertEquals(
      r.status,
      RunStatus.COMPLETED,
      r.entries.filterNot(_.status == EntryStatus.NOT_SELECTED).toString
    )
    val ss = summaries
    val vs = allVectors(f)
    assert(ss.nonEmpty)
    assertEquals(vs.map(_.key).sorted, ss.map(s => s"${run.runId}/${s.summaryId}").sorted)
    val texts = ss.map(s => s.summaryId -> s.renderedText).toMap
    vs.foreach { v =>
      val MetadataValue.Str(id) = v.metadata("summaryId"): @unchecked
      // Not the rendered text, and not a piece of it either (review round 13 NIT: the full text
      // only was checked): no value of 24 or more characters with a space (prose, not an ID) is a
      // substring of the rendered text, so a truncated copy cannot pass.
      def prose(s: String) = s.length >= 24 && s.contains(' ') && texts(id).contains(s)
      v.metadata.foreach {
        case (k, MetadataValue.Str(s)) =>
          assert(s.getBytes("UTF-8").length <= VectorIndexes.MaxMetadataString, s"$k: $s")
          assert(s != texts(id), s"rendered text in metadata key $k")
          assert(!prose(s), s"a piece of the rendered text in metadata key $k: $s")
        case (k, MetadataValue.StrList(xs)) =>
          assert(!xs.contains(texts(id)), k)
          assert(!xs.exists(prose), s"a piece of the rendered text in metadata key $k: $xs")
        case _ => ()
      }
      val MetadataValue.Str(ref) = v.metadata("textRef"): @unchecked
      val stored = text(
        f.objects
          .bytesOf(
            TestKit.Storage.ragBucket,
            ref.stripPrefix(s"s3://${TestKit.Storage.ragBucket}/")
          )
          .get
      )
      assertEquals(readJson[SemanticSummary](stored).renderedText, texts(id))
    }
  }

  test(
    "4. duplicate vector key, identical line in the OTHER part file: folded once, nothing rejected"
  ) {
    val parts = run.jsonlFiles(Summaries)
    assertEquals(parts.size, 2, "partitions.output = 2")
    val (n0, b0) = parts.find((_, b) => linesOf(b).nonEmpty).get
    val dup = linesOf(b0).head
    val r = run.mapJsonl(Summaries)((n, ls) => if (n == n0) ls else ls :+ dup)
    val (f, rep) = load(r)
    val e = vectorEntry(rep)
    assertEquals(
      (e.status, e.rejected, e.duplicatesIdentical),
      (EntryStatus.LOADED, 0L, 1L),
      e.toString
    )
    assertEquals(allVectors(f).size, summaries.size)
    assertEquals(rep.status, RunStatus.COMPLETED)
  }

  test(
    "4. duplicate vector key with OTHER content: the later line is rejected (DUPLICATE_VECTOR_KEY), the first wins"
  ) {
    val s0 = summaries.head
    val other = withText(s0, s0.renderedText + " Restated.")
    assert(Contracts.write(other).isRight, "the changed summary is a valid core record")
    assertEquals(other.summaryId, s0.summaryId, "the summary ID does not hash the text")
    val line = writeJson(other)
    val r = run.mapJsonl(Summaries)((n, ls) =>
      if (ls.exists(_.contains(s0.summaryId))) ls :+ line else ls
    )
    val (f, rep) = load(r)
    val e = vectorEntry(rep)
    assertEquals((e.status, e.rejected), (EntryStatus.LOADED, 1L), e.toString)
    val rej = rejections(f, rep)
    assertEquals(rej.map(_.reason), Vector("DUPLICATE_VECTOR_KEY"))
    assertEquals(rej.head.recordKey, Some(s"${run.runId}/${s0.summaryId}"))
    assertEquals(rej.head.runId, run.runId)
    val v = allVectors(f).find(_.key == s"${run.runId}/${s0.summaryId}").get
    assertEquals(v.metadata("textHash"), MetadataValue.Str(s0.provenance.textHash.get))
    // an invalid input record does not keep the entry open: the run completes, and a reload
    // writes nothing more
    assertEquals(rep.status, RunStatus.COMPLETED)
    val before = stateOf(f)
    assertEquals(loaderOf(f).load(r.location, x.inputs).status, RunStatus.ALREADY_LOADED)
    assertEquals(stateOf(f), before)
  }

  /** A paper-abstract summary whose `source` fact (copied into the filterable `source` key) is
    * replaced by `value`, stated in the rendered text, so core accepts it.
    */
  private def longSource(value: String): (SemanticSummary, SemanticSummary) = {
    val s = summaries
      .find(s => s.kind == SummaryKind.PAPER_OR_TOPIC && s.facts.exists(_.key == "source"))
      .getOrElse(fail(s"no paper summary with a source fact: ${summaries.map(_.facts.map(_.key))}"))
    val facts = s.facts.map(f =>
      if (f.key == "source") f.copy(valueType = FactValueType.TEXT, value = value) else f
    )
    val changed = withText(s.copy(facts = facts), s.renderedText + " Source: " + value + ".")
    assert(Contracts.write(changed).isRight, Contracts.write(changed).left.toString)
    (s, changed)
  }

  private def longTextRefused(value: String, clue: String): Unit = {
    val (s, changed) = longSource(value)
    val r = run.mapJsonl(Summaries)((_, ls) =>
      ls.map(l =>
        if (readJson[SemanticSummary](l).summaryId == s.summaryId) writeJson(changed) else l
      )
    )
    val (f, rep) = load(r)
    val e = vectorEntry(rep)
    assertEquals(e.rejected, 1L, s"$clue: $e")
    val rej = rejections(f, rep)
    assertEquals(rej.map(_.reason), Vector("VECTOR_METADATA_INVALID"), clue)
    assert(rej.head.detail.contains("long text belongs in semantic-context"), rej.head.detail)
    assert(!allVectors(f).exists(_.key == s"${run.runId}/${s.summaryId}"), s"$clue: vector written")
    allVectors(f).foreach(v =>
      assert(
        !v.metadata.values.toVector.contains(MetadataValue.Str(value)),
        s"$clue: long text in ${v.key}"
      )
    )
  }

  test(
    "4. long text in a filterable metadata value is refused (300 ASCII bytes): no vector, text stays in S3"
  ) {
    longTextRefused("Proceedings" + ("x" * 289), "300 ASCII")
  }

  test(
    "4. long text measured in BYTES: 100 CJK characters (300 UTF-8 bytes, 100 chars) are refused too"
  ) {
    val v = "東" * 100
    assertEquals((v.length, v.getBytes("UTF-8").length), (100, 300))
    longTextRefused(v, "300 bytes in 100 chars")
  }

  test(
    "4. teeth: a source value within the bound is accepted, so the refusals above are about length"
  ) {
    val (s, changed) = longSource("Proceedings")
    val r = run.mapJsonl(Summaries)((_, ls) =>
      ls.map(l =>
        if (readJson[SemanticSummary](l).summaryId == s.summaryId) writeJson(changed) else l
      )
    )
    val (f, rep) = load(r)
    assertEquals(vectorEntry(rep).rejected, 0L, vectorEntry(rep).toString)
    val v = allVectors(f).find(_.key == s"${run.runId}/${s.summaryId}").get
    assertEquals(v.metadata("source"), MetadataValue.Str("Proceedings"))
  }

  test(
    "4. boundary: a 'source' value of exactly its declared bound in UTF-8 bytes is stored; one byte more is refused"
  ) {
    // The rule bounds each string by min(declared key bound, MaxMetadataString = 256 bytes)
    // (VectorIndexes.tooLong). 'source' is declared at fewer bytes than 256, so its boundary is
    // the declared bound, read here from the index specs (review round 13 NIT: boundary test).
    val bounds = TestKit.Specs.flatMap(_.key("source")).map(_.maxBytes).distinct
    assertEquals(bounds.size, 1, bounds.toString)
    val max = math.min(bounds.head, VectorIndexes.MaxMetadataString)
    val head = "Proceedings"
    assert(max > head.length, s"bound $max")
    val at = head + ("x" * (max - head.length))
    assertEquals(at.getBytes("UTF-8").length, max)
    val (s, changed) = longSource(at)
    val r = run.mapJsonl(Summaries)((_, ls) =>
      ls.map(l =>
        if (readJson[SemanticSummary](l).summaryId == s.summaryId) writeJson(changed) else l
      )
    )
    val (f, rep) = load(r)
    assertEquals(vectorEntry(rep).rejected, 0L, vectorEntry(rep).toString)
    val v = allVectors(f).find(_.key == s"${run.runId}/${s.summaryId}").get
    assertEquals(v.metadata("source"), MetadataValue.Str(at))
    // one byte more: refused, no vector
    longTextRefused(at + "x", s"${max + 1} ASCII bytes")
    // in two-byte characters: fewer characters than the bound, but one byte more than it
    val wide = "é" * (max / 2) + "x"
    assert(wide.length < max && wide.getBytes("UTF-8").length == max + 1)
    longTextRefused(wide, s"${max + 1} bytes in ${wide.length} chars")
  }

  test(
    "4. missing and malformed metadata: no textHash, broken JSON, a foreign record (all RECORD_INVALID)"
  ) {
    val ss = summaries
    val noHash =
      ScholarPickler.write(ss(0).copy(provenance = ss(0).provenance.copy(textHash = None)))
    val broken = "{\"summaryId\": \"sum-v1:"
    val foreign = run.jsonl("edge-support").head
    val first = run.jsonlFiles(Summaries).head._1
    val r = run.mapJsonl(Summaries)((n, ls) =>
      ls.map(l => if (readJson[SemanticSummary](l).summaryId == ss(0).summaryId) noHash else l) ++
        (if (n == first) Vector(broken, foreign) else Vector.empty)
    )
    val (f, rep) = load(r)
    val e = vectorEntry(rep)
    val rej = rejections(f, rep)
    assertEquals(
      rej.map(_.reason).sorted,
      Vector("RECORD_INVALID", "RECORD_INVALID", "RECORD_INVALID"),
      rej.toString
    )
    assertEquals(e.rejected, 3L)
    assert(rej.forall(_.inputPath.startsWith("s3://")), rej)
    assert(rej.forall(_.recordNumber >= 1), rej)
    assert(!allVectors(f).exists(_.key == s"${run.runId}/${ss(0).summaryId}"))
    assertEquals(allVectors(f).size, ss.size - 1)
    // invalid input does not keep the entry open
    assertEquals(e.status, EntryStatus.LOADED)
  }

  test(
    "4. a stored vector with the same key but missing metadata is a conflict: never replaced, run PARTIAL"
  ) {
    val s0 = summaries.head
    val key = s"${run.runId}/${s0.summaryId}"
    // what the loader would write for s0, learned from a clean load
    val (g, _) = load(run)
    val proper = allVectors(g).find(_.key == key).get
    val spec = TestKit.Specs
      .find(sp =>
        VectorIndexes
          .physicalName(sp.id, TestKit.IndexNames)
          .toOption
          .exists(p => g.vectors.vectors(p).exists(_.key == key))
      )
      .get
    val physical = VectorIndexes.physicalName(spec.id, TestKit.IndexNames).toOption.get
    val crippled = proper.copy(metadata = proper.metadata - "textRef" - "textHash")
    val f = x.seeded()
    f.vectors.seed(physical, crippled)
    val rep = loaderOf(f).load(run.location, x.inputs)
    val e = vectorEntry(rep)
    assertEquals(e.status, EntryStatus.FAILED, e.toString)
    assertEquals(rep.status, RunStatus.PARTIAL)
    assertEquals(rejections(f, rep).map(_.reason), Vector("EXISTING_VECTOR_CONFLICT"))
    assertEquals(f.vectors.vectors(physical).find(_.key == key), Some(crippled))
    assertEquals(activeRun(f), None)
  }

  test(
    "4. a live index without the declared non-filterable keys is refused before any write: INDEX_MISMATCH"
  ) {
    val f = x.seeded()
    val spec = TestKit.Specs.head
    val physical = VectorIndexes.physicalName(spec.id, TestKit.IndexNames).toOption.get
    f.vectors.describeOverride = Map(
      physical -> Some(
        VectorIndexDescription(physical, spec.dimension, spec.metric, Set("summaryId"))
      )
    )
    val before = stateOf(f)
    val rep = loaderOf(f).load(run.location, x.inputs)
    assertEquals(
      (rep.status, refusalCode(rep)),
      (RunStatus.REFUSED, Some("INDEX_MISMATCH")),
      rep.refusal
    )
    assertEquals(stateOf(f), before)
  }
}
