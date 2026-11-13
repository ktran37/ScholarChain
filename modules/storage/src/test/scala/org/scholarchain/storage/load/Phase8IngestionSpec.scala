package org.scholarchain.storage.load

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Paths}

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.*
import org.scholarchain.storage.fake.*

import TestKit.*

/** P8-WO-01 item 7: bounded local ingestion over the IN-MEMORY FAKES (not AWS), at the Titan Text
  * Embeddings V2 size (1,024 dimensions, cosine), with a stand-in SHA-256 embedder (model ID
  * `test-stand-in-sha256-v1`, NOT Bedrock) and the stand-in renderer (NOT rag's templates).
  *
  * (a) the real sample (P7-WO-02b run, 368 summaries) through the full loader; (b) a SYNTHETIC run
  * of 10,000 generated summaries plus injected duplicates and invalid records, through the full
  * loader with an injected embedder failure, a resume, an idempotent reload, and a second run that
  * reuses every stored embedding. Each test asserts its counts and prints `P8-EVIDENCE` lines
  * (throughput, rejections by reason, duplicates, index counts, object counts, in-memory query
  * latency). When the environment variable `P8_EVIDENCE_DIR` is set, the synthetic input and the
  * evidence lines are also written there (P8-WO-01 uses `modules/storage/target/p8-wo-01/`).
  * Timings are wall-clock times of the in-memory fakes on the test machine; they say nothing about
  * AWS throughput or latency.
  */
class Phase8IngestionSpec extends FunSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(15, "min")

  private val TitanDimension = 1024
  private val StandInModel = "test-stand-in-sha256-v1"

  private val specs1024: Vector[VectorIndexSpec] =
    VectorIndexes.definitions(TitanDimension, DistanceMetric.COSINE).toOption.get
  private val physicalNames: Map[String, String] =
    specs1024.map(s => s.id -> VectorIndexes.physicalName(s.id, IndexNames).toOption.get).toMap

  private def settings1024: LoadSettings =
    settings().copy(
      vectorDimension = TitanDimension,
      embeddingModel = StandInModel,
      maxVectorsPerLoad = 20000
    )

  private def fakes1024(): Fakes = {
    val objects = new InMemoryObjectStore
    Fakes(
      objects,
      new InMemoryKeyValueStore(schemas),
      new RecordingGraphBulkLoader(objects),
      new InMemoryVectorIndex(specs1024.map(s => physicalNames(s.id) -> s).toMap)
    )
  }

  private def seeded1024(files: Map[String, Array[Byte]]): Fakes = {
    val f = fakes1024()
    seed(f, files, withEnrichmentSource = true)
    f
  }

  private val evidence = Vector.newBuilder[String]
  private def say(s: String): Unit = { println(s"P8-EVIDENCE $s"); evidence += s }

  private def vec(r: LoadReport) =
    entry(r, LoadTarget.S3_VECTORS, "semantic-summaries", OutputFormat.JSON_LINES)

  private def indexCounts(f: Fakes): Vector[(String, Int)] =
    specs1024.map(s => s.id -> f.vectors.vectors(physicalNames(s.id)).size)

  private def rejections(f: Fakes, rs: Vector[LoadReport]): Vector[RejectedRecord] =
    rs.flatMap(_.rejectionObjects)
      .distinct
      .filter(_.contains("/S3_VECTORS/"))
      .flatMap { uri =>
        val k = uri.stripPrefix(s"s3://${Storage.curatedBucket}/")
        text(f.objects.bytesOf(Storage.curatedBucket, k).get)
          .split("\n")
          .toVector
          .filter(_.nonEmpty)
          .map(l => Contracts.parse[RejectedRecord](l)(using RejectedRecord.rw).toOption.get)
      }

  private def ms(nanos: Long): String = f"${nanos / 1e6}%.1f"

  private def pct(xs: Vector[Long], p: Double): Long = {
    val s = xs.sorted
    s(math.min(s.size - 1, math.ceil(p * s.size).toInt - 1).max(0))
  }

  /** `n` in-memory queries per non-empty index (filter: this run), latency in microseconds. */
  private def latency(f: Fakes, runId: String, n: Int): Unit =
    specs1024.foreach { s =>
      val name = physicalNames(s.id)
      val vs = f.vectors.vectors(name)
      if (vs.nonEmpty) {
        val samples = (0 until n).toVector.map { i =>
          val q = vs((i * 37) % vs.size).data
          val t0 = System.nanoTime()
          val r = f.vectors.query(
            name,
            q,
            10,
            Some(MetadataFilter.Eq("runId", MetadataValue.Str(runId)))
          )
          val t = System.nanoTime() - t0
          assert(r.exists(_.nonEmpty), r)
          t / 1000
        }
        say(
          s"query-latency IN-MEMORY FAKE (not AWS) index=${s.id} vectors=${vs.size} topK=10 " +
            s"filter=runId samples=$n p50=${pct(samples, 0.5)}us p95=${pct(samples, 0.95)}us " +
            s"max=${samples.max}us"
        )
      }
    }

  private def objectCounts(f: Fakes, label: String): Unit = {
    val ctx = f.objects.keys(Storage.ragBucket, "semantic-context/")
    val emb = f.objects.keys(Storage.curatedBucket, "curated/embeddings/")
    def bytesOf(b: String, ks: Vector[String]) =
      ks.map(k => f.objects.bytesOf(b, k).get.length.toLong).sum
    val ledgerRows = f.tables.items(physical(Tables.RunLedger))
    say(
      s"objects $label: semantic-context=${ctx.size} (${bytesOf(Storage.ragBucket, ctx)} bytes), " +
        s"stored-embeddings=${emb.size} (${bytesOf(Storage.curatedBucket, emb)} bytes), " +
        s"vectors=${indexCounts(f).map(_._2).sum}, RunLedger rows=${ledgerRows.size} " +
        s"(vector-batch rows=${ledgerRows.count(_.string("step").exists(_.startsWith(RunLedger.VectorBatchPrefix)))})"
    )
    // Port calls made on the fakes (the request counts a live load would make, before AWS SDK
    // retries): ObjectStore put/get/head/list, KeyValueStore calls, vector PutVectors and
    // GetVectors calls with their sizes.
    val putV = f.vectors.putSizes
    val getV = f.vectors.getSizes
    say(
      s"calls $label: ObjectStore ${f.objects.calls.toVector.sorted.map((k, n) => s"$k=$n").mkString(" ")}; " +
        s"KeyValueStore ${f.tables.calls.toVector.sorted.map((k, n) => s"$k=$n").mkString(" ")}; " +
        s"PutVectors=${putV.size} (max ${if (putV.isEmpty) 0 else putV.max} per call) " +
        s"GetVectors=${getV.size} (max ${if (getV.isEmpty) 0 else getV.max} per call)"
    )
  }

  private def writeEvidence(name: String, content: String): Unit =
    sys.env.get("P8_EVIDENCE_DIR").filter(_.nonEmpty).foreach { dir =>
      val p = Paths.get(dir)
      Files.createDirectories(p)
      Files.write(p.resolve(name), content.getBytes(StandardCharsets.UTF_8))
    }

  // ---- (a) the real sample -----------------------------------------------------------------------

  test("(a) real sample, 368 summaries, 1,024 dimensions: loaded, counted, queried (in-memory)") {
    val f = seeded1024(realFiles)
    val e = new WideHashEmbedder(StandInModel, TitanDimension)
    val inputs = fullInputs.copy(embedder = Some(e), renderer = Some(new StandInRenderer(1)))
    val t0 = System.nanoTime()
    val r = new RunLoader(f.ports, settings1024, new RecordingSleeper).load(location, inputs)
    val t = System.nanoTime() - t0
    assertEquals(r.status, RunStatus.COMPLETED, r.refusal)
    val v = vec(r)
    val c = v.vectorBatches.get
    assertEquals((v.status, v.written, v.rejected), (EntryStatus.LOADED, 368L, 0L))
    // the stand-in renderer names the subject, so its 368 texts are all distinct
    assertEquals((c.planned, c.completed, c.embedded, e.calls), (8, 8, 368L, 368))
    assertEquals(
      indexCounts(f),
      Vector(
        VectorIndexes.ResearcherProfile -> 207,
        VectorIndexes.CollaborationCommunity -> 66,
        VectorIndexes.PaperAbstract -> 86,
        VectorIndexes.CollaborationPath -> 9,
        VectorIndexes.TopicInstitutionSummary -> 0
      )
    )
    say("(a) REAL SAMPLE run-9e35908d2405e70f02d7e11b7fb56137 (P7-WO-02b, 368 summaries); fakes")
    say(
      s"(a) load wall=${ms(t)} ms (whole run: graph, tables, vectors) vectors=${v.written} " +
        f"throughput=${v.written / (t / 1e9)}%.0f vectors/s batches=${c.planned}x${c.batchSize} " +
        s"embedded=${c.embedded} (calls ${c.embedCalls}) reused=${c.reused} " +
        s"duplicatesIdentical=${v.duplicatesIdentical} rejected=${v.rejected}"
    )
    say(s"(a) index counts ${indexCounts(f).map((i, n) => s"$i=$n").mkString(" ")}")
    objectCounts(f, "(a)")
    latency(f, RunId, 20)
    // a reload writes nothing
    val before = f.mutations
    val again = new RunLoader(f.ports, settings1024, new RecordingSleeper).load(location, inputs)
    assertEquals((again.status, f.mutations), (RunStatus.ALREADY_LOADED, before))
  }

  // ---- (b) the synthetic run ----------------------------------------------------------------------

  private val SyntheticCount = 10000

  private def withText(s: SemanticSummary, t: String): SemanticSummary =
    s.copy(renderedText = t, provenance = s.provenance.copy(textHash = Some(Hashing.textHash(t))))

  /** The synthetic lines: 10,000 summaries, then 20 identical repeats, 10 same-key lines with other
    * text, 5 broken JSON lines, 5 foreign records and 5 summaries with long metadata text.
    */
  private lazy val synthetic: (Vector[String], Vector[SemanticSummary]) = {
    val ss = SyntheticSummaries.summaries(SyntheticCount, RunId, Snapshot)
    val base = ss.map(SyntheticSummaries.line)
    val repeats = base.take(20)
    val otherText =
      ss.slice(20, 30).map(s => SyntheticSummaries.line(withText(s, s.renderedText + " Restated.")))
    val broken = (0 until 5).toVector.map(i => s"{\"summaryId\": \"sum-v1:broken-$i")
    val foreign = jsonl("edge-support").split("\n").toVector.take(5)
    val longSource = (0 until 5).toVector.map { k =>
      val s = SyntheticSummaries.summary(3, 100000 + k, RunId, Snapshot)
      val v = "Proceedings" + ("x" * 289)
      val facts = s.facts.map(x => if (x.key == "source") x.copy(value = v) else x)
      SyntheticSummaries.line(
        withText(s.copy(facts = facts), s.renderedText.replace("source dblp", s"source $v"))
      )
    }
    (base ++ repeats ++ otherText ++ broken ++ foreign ++ longSource, ss)
  }

  test(
    "(b) SYNTHETIC 10,000 summaries: batches, injected failure, resume, duplicates, rejections, reuse"
  ) {
    val (lines, ss) = synthetic
    assertEquals(lines.size, SyntheticCount + 45)
    val half = lines.size / 2
    val parts = Map(
      "part-00000.jsonl" -> bytes(lines.take(half).mkString("", "\n", "\n")),
      "part-00001.jsonl" -> bytes(lines.drop(half).mkString("", "\n", "\n"))
    )
    writeEvidence("synthetic-semantic-summaries.part-00000.jsonl", text(parts("part-00000.jsonl")))
    writeEvidence("synthetic-semantic-summaries.part-00001.jsonl", text(parts("part-00001.jsonl")))
    val files =
      rewrite(Map((LoadTarget.S3_VECTORS, "semantic-summaries", OutputFormat.JSON_LINES) -> parts))
    val f = seeded1024(files)
    val s = settings1024
    val renderer = new StandInRenderer(1)
    // pass 1: the embedding service is down for four texts (positions 7, 2507, 5007, 7507)
    val failingTexts =
      Vector(7, 2507, 5007, 7507).map(k => renderer.render(ss(k)).toOption.get.text).toSet
    val down = new WideHashEmbedder(StandInModel, TitanDimension) {
      override def embed(t: String): Either[EmbedError, Vector[Float]] =
        if (failingTexts.contains(t)) {
          calls += 1; Left(EmbedError.Unavailable("injected failure"))
        } else super.embed(t)
    }
    def run(e: Embedder) = {
      val t0 = System.nanoTime()
      val r = new RunLoader(f.ports, s, new RecordingSleeper)
        .load(location, fullInputs.copy(embedder = Some(e), renderer = Some(renderer)))
      (r, System.nanoTime() - t0)
    }
    val (r1, t1) = run(down)
    val v1 = vec(r1)
    val c1 = v1.vectorBatches.get
    assertEquals((r1.status, v1.status), (RunStatus.PARTIAL, EntryStatus.FAILED))
    assertEquals((c1.planned, c1.failed, c1.completed), (201, 4, 197))
    // pass 2: resume; only the four FAILED batches run, only the four failed texts are embedded
    val up = new WideHashEmbedder(StandInModel, TitanDimension)
    val (r2, t2) = run(up)
    val v2 = vec(r2)
    val c2 = v2.vectorBatches.get
    assertEquals((r2.status, v2.status), (RunStatus.COMPLETED, EntryStatus.LOADED), r2.refusal)
    assertEquals((c2.skipped, c2.completed, c2.failed, up.calls), (197, 4, 0, 4))
    // pass 3: idempotent reload, nothing written
    val before = f.mutations
    val (r3, t3) = run(up)
    assertEquals((r3.status, f.mutations, up.calls), (RunStatus.ALREADY_LOADED, before, 4))
    // the counts
    val counts = indexCounts(f)
    assertEquals(counts.map(_._2), Vector.fill(5)(2000))
    val written = v1.written + v2.written
    assertEquals(written, 10000L)
    val rej = rejections(f, Vector(r1, r2))
    val finalInput = rej
      .filterNot(x => x.reason == "EMBEDDING_FAILED")
      .map(x => (x.inputPath, x.recordNumber, x.reason))
      .distinct
    val byReason = finalInput.groupBy(_._3).view.mapValues(_.size).toMap
    assertEquals(
      byReason,
      Map("RECORD_INVALID" -> 10, "DUPLICATE_VECTOR_KEY" -> 10, "VECTOR_METADATA_INVALID" -> 5)
    )
    // the four injected EmbedError.Unavailable failures (not retried in the pass; resumed)
    val unavailable = rej.filter(_.reason == "EMBEDDING_FAILED")
    assertEquals(unavailable.size, 4)
    assert(unavailable.forall(_.detail.endsWith("injected failure")), unavailable.head.detail)
    assertEquals(v1.duplicatesIdentical, 20L)
    // batch ledger: the four retried batches show attempt 2
    val ledgerRows = f.tables
      .items(physical(Tables.RunLedger))
      .filter(_.string("step").exists(_.startsWith(RunLedger.VectorBatchPrefix)))
    assertEquals(ledgerRows.size, 201)
    val attempts =
      ledgerRows.flatMap(_.long(RunLedger.Attempts)).groupBy(identity).view.mapValues(_.size).toMap
    assertEquals(attempts, Map(1L -> 197, 2L -> 4))
    assert(ledgerRows.forall(_.string(Tables.Status).contains(RunLedger.Completed)))
    // a second run of the same texts reuses every stored embedding: no embedder call
    val again = new WideHashEmbedder(StandInModel, TitanDimension)
    val otherRun = "run-00000000000000000000000000000002"
    val allLines = {
      val b = parts("part-00000.jsonl") ++ parts("part-00001.jsonl")
      val file = DataFile(
        "part-00000.jsonl",
        ObjectKey.of(Storage.graphBucket, "synthetic/part-00000.jsonl").toOption.get,
        b,
        RunFiles.sha256(b)
      )
      lines.zipWithIndex.map((l, i) => JsonLine(file, i + 1L, l))
    }
    val ledger =
      new RunLedger(f.tables, physical(Tables.RunLedger), () => Now, s.retry, new RecordingSleeper)
    val t4s = System.nanoTime()
    val reuse = VectorBatches.ingest(
      f.objects,
      f.vectors,
      ledger,
      otherRun,
      VectorLoad.prepare(allLines, specs1024, physicalNames, s, otherRun, Some(renderer)),
      again,
      s,
      new RecordingSleeper,
      () => true
    )
    val t4 = System.nanoTime() - t4s
    assertEquals((again.calls, reuse.counters.reused, reuse.written), (0, 10000L, 10000L))

    say(
      s"(b) ${SyntheticSummaries.Label}: ${SyntheticCount} summaries + 45 injected lines = ${lines.size} lines in 2 part files; fakes"
    )
    say(
      s"(b) pass 1 wall=${ms(t1)} ms vectors=${v1.written} batches planned=${c1.planned}x${c1.batchSize} " +
        s"completed=${c1.completed} failed=${c1.failed} embedded=${c1.embedded} (calls ${c1.embedCalls}) " +
        f"throughput=${v1.written / (t1 / 1e9)}%.0f vectors/s (whole run incl. graph/table checks)"
    )
    say(
      s"(b) pass 2 (resume) wall=${ms(t2)} ms vectors=${v2.written} skipped=${c2.skipped} " +
        s"completed=${c2.completed} embedded=${c2.embedded} (calls ${c2.embedCalls}) reused=${c2.reused}"
    )
    say(s"(b) pass 3 (reload) wall=${ms(t3)} ms status=${r3.status} writes=0")
    say(
      s"(b) second run ${otherRun} over the same texts (vector phase only) wall=${ms(t4)} ms " +
        s"embedder calls=${again.calls} reused=${reuse.counters.reused} vectors=${reuse.written} " +
        f"throughput=${reuse.written / (t4 / 1e9)}%.0f vectors/s"
    )
    say(
      s"(b) rejected by reason (final, input-invalid): ${byReason.toVector.sorted.map((k, n) => s"$k=$n").mkString(" ")}"
    )
    say(
      s"(b) injected EmbedError.Unavailable rejections resolved by resume: " +
        s"EMBEDDING_FAILED=${unavailable.size} (pass 1; not retried within the pass)"
    )
    say(
      s"(b) duplicates: identical repeats folded=${v1.duplicatesIdentical}, same key other text rejected=${byReason("DUPLICATE_VECTOR_KEY")}"
    )
    say(s"(b) index counts (run ${RunId}) ${counts.map((i, n) => s"$i=$n").mkString(" ")}")
    say(
      s"(b) RunLedger vector-batch rows=${ledgerRows.size} attempts ${attempts.toVector.sorted.map((a, n) => s"$a:$n").mkString(" ")}"
    )
    objectCounts(f, "(b) after both runs")
    latency(f, RunId, 20)
    writeEvidence("p8-evidence.txt", evidence.result().mkString("", "\n", "\n"))
  }
}
