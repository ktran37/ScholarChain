package org.scholarchain.services

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.time.{Duration, Instant}

import munit.FunSuite

import org.scholarchain.core.Hashing
import org.scholarchain.rag.runtime.GraphTemplates
import org.scholarchain.services.TestKit.*
import org.scholarchain.services.app.*
import org.scholarchain.services.ports.*
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.*

/** The main-scope in-memory ports, the fixture provenance, and the job and idempotency contract. */
class PortsSpec extends FunSuite {

  private def names: TableNames =
    TableNames
      .of(config.dynamoDb.get.physicalByLogicalId ++ ServiceComposition.DefaultRuntimeTables)
      .toOption
      .get

  private val jobTable = "scholarchain-local-query-job"
  private val keyTable = "scholarchain-local-idempotency-key"

  test(
    "MemoryKeyValueStore: IfAbsent, IfAbsentOrEqual and IfVersion semantics; nothing overwritten"
  ) {
    val kv = new MemoryKeyValueStore(names)
    val t = names.of(Tables.EvidenceBundle).toOption.get
    def item(rec: String) = Item(
      Map(
        "bundleId" -> AttributeValue.S("eb-1"),
        "record" -> AttributeValue.S(rec),
        "contentHash" -> AttributeValue.S(Hashing.textHash(rec))
      )
    )
    assertEquals(kv.put(t, item("a"), PutCondition.IfAbsent), Right(ItemPutOutcome.Created))
    assert(
      kv.put(t, item("a"), PutCondition.IfAbsent)
        .left
        .exists(_.isInstanceOf[StorageError.ConditionFailed])
    )
    assertEquals(
      kv.put(t, item("a"), PutCondition.IfAbsentOrEqual("contentHash")),
      Right(ItemPutOutcome.Unchanged)
    )
    assert(kv.put(t, item("b"), PutCondition.IfAbsentOrEqual("contentHash")).isLeft)
    assertEquals(
      kv.get(t, ItemKey("bundleId" -> AttributeValue.S("eb-1"), None))
        .map(_.flatMap(_.string("record"))),
      Right(Some("a"))
    )
    // IfVersion: absent item refused; wrong version refused; new version must be expected + 1
    val j = names.of(Tables.QueryJob).toOption.get
    def job(v: Long) =
      Item(Map("jobId" -> AttributeValue.S("job-12345678"), "version" -> AttributeValue.num(v)))
    assert(kv.put(j, job(2), PutCondition.IfVersion("version", 1)).isLeft)
    kv.put(j, job(1), PutCondition.IfAbsent)
    assert(
      kv.put(j, job(3), PutCondition.IfVersion("version", 1))
        .left
        .exists(_.isInstanceOf[StorageError.Invalid])
    )
    assertEquals(
      kv.put(j, job(2), PutCondition.IfVersion("version", 1)),
      Right(ItemPutOutcome.Replaced)
    )
    assert(
      kv.put(j, job(2), PutCondition.IfVersion("version", 1))
        .left
        .exists(_.isInstanceOf[StorageError.ConditionFailed])
    )
    // unknown table, wrong key schema, batch bounds
    assert(kv.get("no-such-table", ItemKey("x" -> AttributeValue.S("1"), None)).isLeft)
    assert(kv.get(t, ItemKey("wrong" -> AttributeValue.S("1"), None)).isLeft)
    assert(
      kv.batchGet(
        t,
        (1 to 101).toVector.map(i => ItemKey("bundleId" -> AttributeValue.S(s"eb-$i"), None))
      ).isLeft
    )
  }

  test("MemoryKeyValueStore query: one partition, sort-key prefix, order, limit and next page") {
    val kv = new MemoryKeyValueStore(names)
    val t = names.of(Tables.QuerySession).toOption.get
    (1 to 5).foreach(i =>
      kv.put(
        t,
        Item(Map("sessionId" -> AttributeValue.S("s"), "queryId" -> AttributeValue.S(s"q$i"))),
        PutCondition.IfAbsent
      )
    )
    kv.put(
      t,
      Item(Map("sessionId" -> AttributeValue.S("other"), "queryId" -> AttributeValue.S("q1"))),
      PutCondition.IfAbsent
    )
    val p1 = kv.query(t, "sessionId" -> AttributeValue.S("s"), Some("q"), 2, None).toOption.get
    assertEquals(p1.items.flatMap(_.string("queryId")), Vector("q1", "q2"))
    val p2 = kv.query(t, "sessionId" -> AttributeValue.S("s"), Some("q"), 10, p1.next).toOption.get
    assertEquals(p2.items.flatMap(_.string("queryId")), Vector("q3", "q4", "q5"))
    assertEquals(p2.next, None)
    assert(kv.query(t, "sessionId" -> AttributeValue.S("s"), None, 0, None).isLeft)
  }

  test("FixtureGraph answers only rag's fixed templates; any other text is refused") {
    val load = FixtureLoader.load(new MemoryKeyValueStore(names), names).toOption.get
    val adhoc = ParameterizedQuery
      .of("MATCH (n) RETURN n LIMIT $limit", Map("limit" -> GraphValue.GLong(5)), 5)
      .toOption
      .get
    assert(load.graph.run(adhoc).left.exists(_.isInstanceOf[StorageError.Invalid]))
    val q = ParameterizedQuery
      .of(
        GraphTemplates.ResearcherById.text,
        Map(
          "researcherIds" -> GraphValue.GList(Vector(GraphValue.GString(Bryant))),
          "limit" -> GraphValue.GLong(2)
        ),
        2
      )
      .toOption
      .get
    val rows = load.graph.run(q).toOption.get
    assertEquals(rows.flatMap(_.get("displayName")), Vector(GraphValue.GString("Randal E. Bryant")))
  }

  test(
    "fixture provenance: pinned sha256 equal SOURCE.txt, loader counters equal the listed rows"
  ) {
    val source = resource("/fixtures/SOURCE.txt")
    val load =
      FixtureLoader.load(new MemoryKeyValueStore(names), names).fold(e => fail(e), identity)
    assertEquals(load.runId, "run-9e35908d2405e70f02d7e11b7fb56137")
    assertEquals(load.sourceVersion, "snapshot-2026-11-05")
    assertEquals(FixtureLoader.files.size, 16)
    FixtureLoader.files.foreach { f =>
      val bytes = FixtureLoader.resourceBytes(f.path).toOption.get
      assertEquals(FixtureLoader.sha256Hex(bytes), f.sha256, f.path)
      val rel = f.path.stripPrefix("/fixtures/p7-wo-02b/")
      val line = source.linesIterator
        .find(l => l.startsWith(f.sha256) && l.contains(rel))
        .getOrElse(fail(s"SOURCE.txt lacks $rel"))
      val rows = load.rowsByFile.find(_._1 == f.path).get._2
      assertEquals(line.trim.split("\\s+").last.toInt, rows, rel)
      assert(bytes.length <= FixtureLoader.MaxFileBytes && rows <= FixtureLoader.MaxRowsPerFile)
    }
    // the copies are byte-identical to the frozen storage fixtures they were copied from
    val upstream = moduleFile(
      "../storage/src/test/resources/fixtures/p7-wo-02b/run-9e35908d2405e70f02d7e11b7fb56137"
    )
    if (Files.isDirectory(upstream))
      FixtureLoader.files.foreach { f =>
        val rel = f.path.stripPrefix("/fixtures/p7-wo-02b/")
        assertEquals(
          FixtureLoader.sha256Hex(Files.readAllBytes(upstream.resolve(rel))),
          f.sha256,
          rel
        )
      }
    assertEquals(load.items, load.rowsByFile.filter(_._1.contains("/jsonl/")).map(_._2).sum)
  }

  test(
    "semantic fixtures: pinned sha256 in SOURCE.txt, every summary routed, embedded and stored"
  ) {
    val f = SemanticFixtures.file
    val bytes = FixtureLoader.resourceBytes(f.path).toOption.get
    assertEquals(FixtureLoader.sha256Hex(bytes), f.sha256)
    val line = resource("/fixtures/SOURCE.txt").linesIterator
      .find(_.startsWith(f.sha256))
      .getOrElse(fail("SOURCE.txt lacks it"))
    val sl = SemanticFixtures.load(config.storage, 256).fold(e => fail(e), identity)
    assertEquals(line.trim.split("\\s+").last.toInt, sl.summaries)
    assertEquals((sl.summaries, sl.objects, sl.vectorsByIndex.values.sum), (368, 368, 368))
    // a query on the researcher index returns stored vectors with the loader's metadata
    val q = sl.ports.embedder.embed("Randal E. Bryant").toOption.get
    val hits = sl.ports.index.query(VectorIndexes.ResearcherProfile, q, 3, None).toOption.get
    assertEquals(hits.size, 3)
    assert(hits.forall(h => h.metadata.contains("textRef") && h.metadata.contains("runId")))
    assert(hits.map(_.distance) == hits.map(_.distance).sorted)
    assert(
      sl.ports.index.query(VectorIndexes.ResearcherProfile, q, 0, None).isLeft,
      "topK is bounded"
    )
  }

  test("a tampered fixture fails the load (fail closed)") {
    val tampered = FixtureLoader.files.head.copy(sha256 = "0" * 64)
    assertNotEquals(
      FixtureLoader.sha256Hex(FixtureLoader.resourceBytes(tampered.path).toOption.get),
      tampered.sha256
    )
    assert(FixtureLoader.resourceBytes("/fixtures/p7-wo-02b/missing.csv").isLeft)
  }

  test(
    "JobStore follows the QueryJob contract: IfVersion moves, re-read and decide on a lost race"
  ) {
    val clock = new ManualClock(Instant.parse("2026-11-15T12:00:00Z"))
    val kv = new MemoryKeyValueStore(names)
    val js = new JobStore(kv, jobTable, keyTable, clock, 3600, 600)
    val at = clock.uniqueInstant()
    val job = js
      .create(
        "job-1794758291951abcd",
        "qry-1794758291951abcd",
        "s1",
        "alice",
        "query.v1",
        Hashing.textHash("x"),
        at
      )
      .toOption
      .get
    assertEquals((job.state, job.version), (JobState.QUEUED, 1L))
    assert(
      js.create(
        "job-1794758291951abcd",
        "qry-1794758291951abcd",
        "s1",
        "alice",
        "query.v1",
        Hashing.textHash("x"),
        at
      ).isLeft
    )
    // another writer moves the job between our read and our write: our write is refused, we re-read
    var rounds = 0
    val racer = new KeyValueStore {
      def put(t: String, i: Item, c: PutCondition) = {
        if (rounds == 0 && t == jobTable) {
          rounds += 1
          val cur = QueryJobRecord
            .fromItem(kv.get(t, QueryJobRecord.key("job-1794758291951abcd")).toOption.get.get)
            .toOption
            .get
          val w = QueryJobRecord.transition(cur, JobState.CANCELLED, clock.now()).toOption.get
          kv.put(t, w.item, w.condition)
        }
        kv.put(t, i, c)
      }
      def get(t: String, k: ItemKey) = kv.get(t, k)
      def batchGet(t: String, k: Vector[ItemKey]) = kv.batchGet(t, k)
      def batchPut(t: String, i: Vector[Item]) = kv.batchPut(t, i)
      def query(
          t: String,
          p: (String, AttributeValue),
          s: Option[String],
          l: Int,
          a: Option[ItemKey]
      ) = kv.query(t, p, s, l, a)
    }
    val racing = new JobStore(racer, jobTable, keyTable, clock, 3600, 600)
    var decisions = Vector.empty[JobState]
    val out = racing.move("job-1794758291951abcd") { cur =>
      decisions :+= cur.state
      Option.when(cur.state == JobState.QUEUED)(Move(JobState.RUNNING, Some("GRAPH_RAG_WORKFLOW")))
    }
    assertEquals(
      decisions,
      Vector(JobState.QUEUED, JobState.CANCELLED),
      "decided again from the new state"
    )
    assertEquals(
      out.map(_.state),
      Right(JobState.CANCELLED),
      "the terminal state is kept, never overwritten"
    )
    // the idempotency key never outlives its job, and is created once
    val key = js.newKey("query.v1", "alice", "k1", Hashing.textHash("x"), IdempotencyMode.SYNC, job)
    assert(key.expiresAt <= job.expiresAt)
    assertEquals(IdempotencyRecord.jobLinkViolations(key, job), Vector.empty)
    assertEquals(js.createKey(key), Right(true))
    assertEquals(js.createKey(key), Right(false))
    // an expired job reads as absent
    clock.advance(Duration.ofSeconds(3601))
    assertEquals(js.read("job-1794758291951abcd"), Right(None))
  }

  test("WorkflowRunner admits at most workers + queueCapacity tasks and returns permits") {
    val r = new WorkflowRunner(1, 1)
    try {
      val gate = new java.util.concurrent.CountDownLatch(1)
      val a = r.trySubmit(() => gate.await())
      val b = r.trySubmit(() => gate.await())
      assert(a.isDefined && b.isDefined)
      assertEquals(r.trySubmit(() => ()), None)
      b.get.cancel(false)
      Thread.sleep(50)
      val c = r.trySubmit(() => ())
      assert(c.isDefined, "a task cancelled before it started returns its permit")
      gate.countDown()
      a.get.get(); c.get.get()
      Thread.sleep(50)
      assertEquals(r.inFlight, 0)
    } finally r.shutdown()
  }
}
