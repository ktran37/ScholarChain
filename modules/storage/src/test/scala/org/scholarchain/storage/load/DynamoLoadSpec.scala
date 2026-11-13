package org.scholarchain.storage.load

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.*

import TestKit.*

/** DynamoDB loader items: keys, size limits, duplicates, conditional writes, batching, retries. */
class DynamoLoadSpec extends FunSuite {

  private val m = loadManifest()
  private def entryOf(name: String) =
    m.entries.find(e => e.name == name && e.format == OutputFormat.JSON_LINES).get
  private val key = ObjectKey.of("test-graph", "x/part-00000.jsonl").toOption.get

  private def lines(name: String, take: Int = Int.MaxValue): Vector[JsonLine] = {
    val ls = jsonl(name).split("\n").toVector.take(take)
    val b = bytes(ls.mkString("\n"))
    val file = DataFile("part-00000.jsonl", key, b, RunFiles.sha256(b))
    ls.zipWithIndex.map((t, i) => JsonLine(file, i + 1L, t))
  }

  private def build(name: String, ls: Vector[JsonLine]) =
    LoaderItems.build(Tables.loaderTable(name).get, entryOf(name), ls, RunId, m.graphPolicyVersion)

  test("loader keys are derived from the core record, through Contracts.read") {
    val metrics = build("researcher-metrics", lines("researcher-metrics", 1)).items.head
    assertEquals(metrics.partition, "openalex:A5000726329")
    assertEquals(metrics.runKey, s"$RunId#1960-1995")
    val support = build("edge-support", lines("edge-support", 1)).items.head
    assertEquals(support.partition, "coedge-v1:00467860242130491f5959d3a5878423")
    assertEquals(support.runKey, s"$RunId#doi:10.1109/dac18072.2020.9218559")
    val aff = build("affiliation-edges", lines("affiliation-edges", 1)).items.head
    assertEquals(aff.partition, "ge-v1:090e51e5e089f9d719405b76c6c2236b")
    assertEquals(aff.item.string(Tables.Record), Some(lines("affiliation-edges", 1).head.text))
    assertEquals(
      aff.item.string(Tables.ContentHash),
      Some(Hashing.textHash(lines("affiliation-edges", 1).head.text))
    )
  }

  test("work-topic-links key is core StableIds.hasTopicEdgeId with the run's graph policy") {
    val l = lines("work-topic-links", 1).head
    val link = Contracts.read[WorkTopicLink](l.text).toOption.get
    val expected = StableIds
      .hasTopicEdgeId(link.workId, link.topicId, link.provenance.sourceDataset, "coauthor-v1")
      .toOption
      .get
    assertEquals(build("work-topic-links", Vector(l)).items.head.partition, expected)
    val (_, csv) = csvLines(neptune("HAS_TOPIC"))
    assert(csv.exists(_.startsWith(expected + ",")))
  }

  test("an invalid line is a rejected record; the rest of the entry still builds") {
    val ls = lines("coreness", 3)
    val broken = ls.updated(
      1,
      ls(1).copy(text = ls(1).text.replace("\"coreness\":", "\"coreness\":null,\"x\":"))
    )
    val b = build("coreness", broken)
    assertEquals(b.items.size, 2)
    assertEquals(
      b.rejected.map(r => (r.line.number, r.reason)),
      Vector((2L, RejectReason.RECORD_INVALID))
    )
  }

  test("duplicate keys: identical lines fold, different lines reject the later one") {
    val ls = lines("path-evidence", 2)
    val same = build("path-evidence", ls :+ ls.head.copy(number = 3))
    assertEquals((same.items.size, same.identical, same.rejected.size), (2, 1L, 0))
    val other = ls.head.copy(
      number = 3,
      text = ls.head.text
        .replace("\"inputPath\":\"coauthor-edges\"", "\"inputPath\":\"coauthor-edges-copy\"")
    )
    assertNotEquals(other.text, ls.head.text)
    val diff = build("path-evidence", ls :+ other)
    assertEquals(diff.items.size, 2)
    assertEquals(
      diff.rejected.map(r => (r.line.number, r.reason)),
      Vector((3L, RejectReason.DUPLICATE_KEY_CONFLICT))
    )
  }

  test("an item above 400 KB is rejected, never truncated") {
    val l = lines("researcher-resolution", 1).head
    val r = Contracts.read[ResearcherResolution](l.text).toOption.get
    val big = r.copy(provenance = r.provenance.copy(inputPath = "p" * (401 * 1024)))
    val json = Contracts.write(big).toOption.get
    val b = build("researcher-resolution", Vector(l.copy(text = json)))
    assertEquals(b.rejected.map(_.reason), Vector(RejectReason.ITEM_TOO_LARGE))
    assertEquals(b.items, Vector.empty)
  }

  private val table = Tables.loaderTable("coreness").get
  private val name = physical(table)
  private def items(n: Int) = build("coreness", lines("coreness", n)).items

  test("writes go in batches of at most 25 after a BatchGetItem of at most 100 keys") {
    val f = fakes()
    val all = items(207)
    val w = TableWriter.write(f.tables, name, table, all, RetryPolicy.Default, new RecordingSleeper)
    assertEquals((w.written, w.unchanged, w.rejected.size), (207L, 0L, 0))
    assert(f.tables.batchPutSizes.forall(_ <= 25), f.tables.batchPutSizes)
    assertEquals(f.tables.batchPutSizes.sum, 207)
    assertEquals(f.tables.batchGetSizes, Vector(100, 100, 7))
  }

  test("idempotent: a second write of the same items issues reads only and changes nothing") {
    val f = fakes()
    TableWriter.write(f.tables, name, table, items(30), RetryPolicy.Default, new RecordingSleeper)
    val before = f.tables.mutations
    val again =
      TableWriter.write(f.tables, name, table, items(30), RetryPolicy.Default, new RecordingSleeper)
    assertEquals((again.written, again.unchanged), (0L, 30L))
    assertEquals(f.tables.mutations, before)
    assertEquals(f.tables.calls.getOrElse("batchPut", 0), 2)
  }

  test("an existing item with other content is a rejected item and is never overwritten") {
    val f = fakes()
    val first = items(2)
    TableWriter.write(f.tables, name, table, first, RetryPolicy.Default, new RecordingSleeper)
    val changed = first.head.copy(item =
      Item(first.head.item.attributes.updated(Tables.ContentHash, AttributeValue.S("sha256:other")))
    )
    val w = TableWriter.write(
      f.tables,
      name,
      table,
      Vector(changed, first(1)),
      RetryPolicy.Default,
      new RecordingSleeper
    )
    assertEquals(w.rejected.map(_._2), Vector(RejectReason.EXISTING_ITEM_CONFLICT))
    assertEquals(w.unchanged, 1L)
    assertEquals(
      f.tables.items(name).flatMap(_.string(Tables.ContentHash)).toSet,
      first.map(_.contentHash).toSet
    )
  }

  test(
    "unprocessed items are retried with backoff; still unprocessed after the last attempt is rejected"
  ) {
    val f = fakes()
    f.tables.unprocessedNext(2)
    val s = new RecordingSleeper
    val w = TableWriter.write(f.tables, name, table, items(3), RetryPolicy.Default, s)
    assertEquals((w.written, w.rejected.size), (3L, 0))
    assertEquals(s.slept, Vector(100L, 200L))
    assertEquals(w.retries, 2)
    val g = fakes()
    g.tables.unprocessedNext(10)
    val p = RetryPolicy.of(3, 10, 20).toOption.get
    val w2 = TableWriter.write(g.tables, name, table, items(5), p, new RecordingSleeper)
    assertEquals(w2.written, 3L)
    assertEquals(w2.rejected.map(_._2).distinct, Vector(RejectReason.UNPROCESSED_AFTER_RETRIES))
    assertEquals(w2.rejected.size, 2)
  }

  test("transient errors are retried; a permanent error rejects the batch as WRITE_FAILED") {
    val f = fakes()
    f.tables.transientNext("batchGet", 2)
    f.tables.transientNext("batchPut", 1)
    val w =
      TableWriter.write(f.tables, name, table, items(4), RetryPolicy.Default, new RecordingSleeper)
    assertEquals(w.written, 4L)
    assertEquals(w.retries, 3)
    val g = fakes()
    g.tables.failTable(name)
    val w2 =
      TableWriter.write(g.tables, name, table, items(4), RetryPolicy.Default, new RecordingSleeper)
    assertEquals(w2.rejected.map(_._2).distinct, Vector(RejectReason.WRITE_FAILED))
    assertEquals(g.tables.mutations, 0)
  }

  test(
    "a run with a failed table is PARTIAL, records the rejections, and a later load resumes it"
  ) {
    val f = fakes()
    seed(f)
    f.tables.failTable(name)
    val r1 = loader(f).load(location, LoadInputs(embedder = Some(HashEmbedder)))
    assertEquals(r1.status, RunStatus.PARTIAL)
    val c1 = entry(r1, LoadTarget.DYNAMODB, "coreness", OutputFormat.JSON_LINES)
    assertEquals(c1.status, EntryStatus.FAILED)
    assertEquals(c1.rejected, 207L)
    val rej = r1.rejectionObjects.find(_.contains("/coreness.")).get
    val stored = text(f.objects.bytesOf("test-curated", rej.stripPrefix("s3://test-curated/")).get)
      .split("\n")
      .toVector
    assertEquals(stored.size, 207)
    val one = Contracts.parse[RejectedRecord](stored.head)(using RejectedRecord.rw).toOption.get
    assertEquals(
      (one.runId, one.reason, one.sourceVersion, one.ruleVersion, one.outputPath),
      (RunId, "WRITE_FAILED", Snapshot, LoaderRuleVersion, name)
    )
    assert(one.inputPath.endsWith("jsonl/coreness/part-00000.jsonl"), one.inputPath)
    // The other tables are complete; only coreness is written by the resumed load.
    val g = new org.scholarchain.storage.fake.InMemoryKeyValueStore(
      Tables.all.map(t => physical(t) -> t).toMap
    )
    val healed = f.copy(tables = g)
    f.tables
      .items(physical(Tables.RunLedger))
      .foreach(i => g.put(physical(Tables.RunLedger), i, PutCondition.IfAbsent))
    Tables.loaderTables
      .filterNot(_ == table)
      .foreach(t =>
        f.tables.items(physical(t)).grouped(25).foreach(b => g.batchPut(physical(t), b))
      )
    val before = g.mutations
    val r2 = loader(healed).load(location, LoadInputs(embedder = Some(HashEmbedder)))
    assertEquals(
      entry(r2, LoadTarget.DYNAMODB, "coreness", OutputFormat.JSON_LINES).status,
      EntryStatus.LOADED
    )
    assertEquals(
      entry(r2, LoadTarget.DYNAMODB, "bridges", OutputFormat.JSON_LINES).status,
      EntryStatus.ALREADY_LOADED
    )
    assertEquals(g.items(name).size, 207)
    // The coreness items, its ledger step, and the run lease: acquire, a renewal before the
    // Neptune phase (both sets already LOADED, nothing submitted) and before coreness, the release;
    // and the graph-writer item (round 11 N2): taken (it is absent in this store) and released.
    assertEquals(g.mutations - before, 207 + 5 + 2)
    assertEquals(healed.graph.requests.size, 2, "no Neptune load submitted again")
  }

  // ---- review round 8 finding 5: only invalid input may be rejected in a LOADED entry ----------

  test("an existing item with other content keeps the entry FAILED and the run PARTIAL") {
    val f = seeded()
    val first = items(1).head
    f.tables.seed(
      name,
      Item(first.item.attributes.updated(Tables.ContentHash, AttributeValue.S("sha256:other")))
    )
    val r = loader(f).load(location, fullInputs)
    val c = entry(r, LoadTarget.DYNAMODB, "coreness", OutputFormat.JSON_LINES)
    assertEquals((c.status, c.written, c.rejected), (EntryStatus.FAILED, 206L, 1L))
    assertEquals(r.status, RunStatus.PARTIAL)
    assertEquals((loadRecords(f), activeItem(f)), (Vector.empty, None))
    assertEquals(
      ledgerItem(f, RunLedger.entryStep("DYNAMODB", "coreness", "JSON_LINES"))
        .flatMap(_.string(Tables.Status)),
      Some(RunLedger.Failed)
    )
    val rej = r.rejectionObjects.find(_.contains("/coreness.")).get
    val stored = text(f.objects.bytesOf("test-curated", rej.stripPrefix("s3://test-curated/")).get)
    assert(stored.contains("\"reason\":\"EXISTING_ITEM_CONFLICT\""), stored)
    // The conflicting item is never overwritten.
    assertEquals(
      f.tables
        .items(name)
        .find(_.string("researcherId") == first.item.string("researcherId"))
        .flatMap(_.string(Tables.ContentHash)),
      Some("sha256:other")
    )
  }

  test(
    "a plainly invalid input line is rejected and the entry is still LOADED; the run completes"
  ) {
    val ls = jsonl("coreness").split("\n").toVector
    val broken = ls.updated(1, ls(1).replace("\"coreness\":", "\"coreness\":null,\"x\":"))
    val files =
      rewrite(
        Map(
          dynamoKey("coreness") -> Map("part-00000.jsonl" -> bytes(broken.mkString("", "\n", "\n")))
        )
      )
    val f = seeded(files)
    val r = loader(f).load(location, fullInputs)
    val c = entry(r, LoadTarget.DYNAMODB, "coreness", OutputFormat.JSON_LINES)
    assertEquals((c.status, c.written, c.rejected), (EntryStatus.LOADED, 206L, 1L))
    assertEquals(r.status, RunStatus.COMPLETED)
    assertEquals(
      RejectReason.values.filter(_.inputInvalid).map(_.toString).toSet,
      Set(
        "RECORD_INVALID",
        "KEY_INVALID",
        "ITEM_TOO_LARGE",
        "DUPLICATE_KEY_CONFLICT",
        "VECTOR_METADATA_INVALID",
        "DUPLICATE_VECTOR_KEY",
        "NO_INDEX_FOR_SUMMARY",
        "EMBEDDING_INPUT_INVALID",
        // P8-WO-01: the renderer port's InvalidInput (the only new input-invalid reason).
        "RENDER_INPUT_INVALID"
      )
    )
  }

  // ---- review round 8 findings 9 and 10: BatchGetItem partial answers and read errors ----------

  test("a BatchGetItem answer above 16 MB comes back partly as UnprocessedKeys and is retried") {
    val f = fakes()
    val big = items(60).map(li =>
      li.copy(item = Item(li.item.attributes + ("pad" -> AttributeValue.S("p" * (390 * 1024)))))
    )
    val w1 =
      TableWriter.write(f.tables, name, table, big, RetryPolicy.Default, new RecordingSleeper)
    assertEquals((w1.written, w1.rejected.size), (60L, 0))
    f.tables.batchGetSizes = Vector.empty
    val s = new RecordingSleeper
    val w2 = TableWriter.write(f.tables, name, table, big, RetryPolicy.Default, s)
    assertEquals((w2.unchanged, w2.written, w2.rejected.size), (60L, 0L, 0))
    // 60 items of about 390 KB (23 MB): the first call answers what fits in 16 MB, the retry the
    // rest.
    val sizes = f.tables.batchGetSizes
    assertEquals(sizes.size, 2, sizes)
    assertEquals(sizes.head, 60)
    val fits = 60 - sizes(1)
    assert(fits > 0 && fits < 60, sizes)
    assert(fits.toLong * big.map(_.item.sizeBytes).min <= ServiceLimits.DynamoBatchGetBytes, sizes)
    assertEquals(s.slept, Vector(100L))
  }

  test("unanswered keys after the last attempt are UNPROCESSED_AFTER_RETRIES, never written") {
    val f = fakes()
    f.tables.unprocessedGetNext(10)
    val p = RetryPolicy.of(2, 10, 20).toOption.get
    val w = TableWriter.write(f.tables, name, table, items(5), p, new RecordingSleeper)
    assertEquals(w.written, 2L)
    assertEquals(w.rejected.map(_._2).distinct, Vector(RejectReason.UNPROCESSED_AFTER_RETRIES))
    assertEquals(w.rejected.size, 3)
  }

  test("a permanent BatchGetItem error is READ_FAILED with its message, not 'unprocessed'") {
    val f = fakes()
    f.tables.permanentNext("batchGet", 1)
    val w =
      TableWriter.write(f.tables, name, table, items(4), RetryPolicy.Default, new RecordingSleeper)
    assertEquals(w.rejected.map(_._2).distinct, Vector(RejectReason.READ_FAILED))
    assert(w.rejected.forall(_._3.contains("AccessDeniedException")), w.rejected)
    assertEquals(w.written, 0L)
    assertEquals(f.tables.calls.getOrElse("batchGet", 0), 1, "a permanent error is not retried")
  }

  test("25 items of almost 400 KB stay within the 16 MB BatchWriteItem request limit") {
    // 25 x 400 KB = 10 MB, so valid batches never reach the 16 MB limit the fake enforces.
    val f = fakes()
    val huge = items(25).map(li =>
      li.copy(item = Item(li.item.attributes + ("pad" -> AttributeValue.S("p" * (399 * 1024)))))
    )
    assert(huge.forall(_.item.sizeBytes <= ServiceLimits.DynamoItemBytes))
    assert(huge.map(_.item.sizeBytes).sum < ServiceLimits.DynamoBatchWriteBytes)
    assert(f.tables.batchPut(name, huge.map(_.item)).isRight)
  }
}
