package org.scholarchain.storage.load

import java.time.Instant

import munit.FunSuite

import org.scholarchain.core.{Contracts, LoadTarget, OutputFormat, SemanticSummary, TimeWindow}
import org.scholarchain.core.config.*
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.*

import TestKit.*

/** One loader at a time (review round 8 finding 4), "Latest run wins" (finding 3 and the human
  * decision) through the graph high-water mark and the graph-writer lease (round 11 N1, N2), lease
  * renewal in the Neptune phase (N3), embeddings after the lease (N4), and settings from
  * `config-v1` (P7-WO-01e switch-over, review round 9 finding 2).
  */
class LoadGuardSpec extends FunSuite {

  private val ledger = physical(Tables.RunLedger)

  private def runStep(owner: String, expires: Long, version: Long = 1) = Item(
    Map(
      "runId" -> AttributeValue.S(RunId),
      "step" -> AttributeValue.S(RunLedger.RunStep),
      Tables.Status -> AttributeValue.S(RunLedger.Started),
      Tables.Version -> AttributeValue.num(version),
      Tables.ContentHash -> AttributeValue.S("sha256:" + "0" * 64),
      RunLedger.LeaseOwner -> AttributeValue.S(owner),
      RunLedger.LeaseExpiresAt -> AttributeValue.num(expires)
    )
  )

  // ---- the lease -------------------------------------------------------------------------------

  test("a run leased by another loader is refused with nothing written; after expiry it loads") {
    val f = seeded()
    f.tables.seed(ledger, runStep("other-loader", Now.getEpochSecond + 600))
    val r = loader(f).load(location, fullInputs)
    assertEquals(r.status, RunStatus.REFUSED)
    assert(r.refusal.exists(_.startsWith("LOAD_IN_PROGRESS_ELSEWHERE")), r.refusal)
    assertEquals(f.mutations, 0)
    val later = loader(f, settings(now = Now.plusSeconds(601))).load(location, fullInputs)
    assertEquals(later.status, RunStatus.COMPLETED)
  }

  test("losing the race for the run step stops the load before any write (STARTED condition)") {
    val f = seeded()
    var raced = false
    f.tables.beforePut = (t, i) =>
      if (!raced && t == ledger && i.string("step").contains(RunLedger.RunStep)) {
        raced = true
        f.tables.seed(ledger, runStep("other-loader", Now.getEpochSecond + 600))
      }
    val r = loader(f).load(location, fullInputs)
    assertEquals(r.status, RunStatus.REFUSED)
    assert(r.refusal.exists(_.startsWith("LOAD_IN_PROGRESS_ELSEWHERE")), r.refusal)
    assertEquals(f.graph.requests, Vector.empty)
    assertEquals(f.objects.mutations, 0)
    Tables.loaderTables.foreach(t => assertEquals(f.tables.items(physical(t)), Vector.empty, t.id))
  }

  test("a lease lost during the load stops every later write and never completes the run") {
    val f = seeded()
    // After the nodes load is recorded LOADED, another loader takes the run step over.
    f.tables.beforePut = (t, i) =>
      if (
        t == ledger && i.string("step").contains(RunLedger.neptuneStep("nodes")) &&
        i.string(Tables.Status).contains(RunLedger.Loaded)
      ) f.tables.seed(ledger, runStep("other-loader", Now.getEpochSecond + 900, version = 50))
    val r = loader(f).load(location, fullInputs)
    assertEquals(r.status, RunStatus.PARTIAL)
    assert(r.refusal.exists(_.startsWith("LEASE_LOST")), r.refusal)
    // Round 11 N3: the lease is renewed before every submit, so no relationships load is submitted
    // after the lease is lost; only the nodes load was.
    assertEquals(f.graph.requests.size, 1)
    assert(f.graph.requests.head.source.contains("/nodes/"), f.graph.requests)
    Tables.loaderTables.foreach(t => assertEquals(f.tables.items(physical(t)), Vector.empty, t.id))
    assertEquals(f.vectors.mutations, 0)
    assertEquals((loadRecords(f), activeItem(f)), (Vector.empty, None))
    // The other loader's run step is untouched; the graph-writer lease this run held is freed.
    assertEquals(
      ledgerItem(f, RunLedger.RunStep).flatMap(_.string(RunLedger.LeaseOwner)),
      Some("other-loader")
    )
    assertEquals(graphWriterItem(f).flatMap(_.string(Tables.LeaseOwnerAttr)), None)
  }

  test(
    "round 11 N3: both leases are renewed before every status poll; a lost lease stops polling"
  ) {
    val f = seeded()
    f.graph.initialState = GraphLoadState.IN_PROGRESS
    var polls = 0
    val spy = new GraphBulkLoader {
      def submit(q: GraphLoadRequest) = f.graph.submit(q)
      def status(id: String) = {
        polls += 1
        // Another loader takes the run step over during the first poll.
        if (polls == 1) f.tables.seed(ledger, runStep("other-loader", Now.getEpochSecond + 900, 50))
        f.graph.status(id)
      }
    }
    val s = settings().copy(statusPolls = 3, statusPollMillis = 7)
    val r =
      new RunLoader(f.ports.copy(graph = spy), s, new RecordingSleeper).load(location, fullInputs)
    assertEquals(r.status, RunStatus.PARTIAL)
    assert(r.refusal.exists(_.startsWith("LEASE_LOST")), r.refusal)
    assertEquals(polls, 1, "the second poll needs a renewal, which fails")
    assertEquals(f.graph.requests.size, 1, "no relationships submit after the lease is lost")
  }

  test("round 11 N3: a status-poll wait that is not well below the lease is refused") {
    def at(s: LoadSettings) = LoadSettings.check(s).left.map(r => (r.code, r.at))
    // P8-WO-01: a 60 s lease also bounds the embedding batch (`vectorBatchGapMillis`); one
    // summary per batch keeps that check out of the way of the status-poll check tested here.
    val base = settings().copy(leaseSeconds = 60, vectorBatchSize = 1)
    // 20,000 + 5 x 1,500 (retry waits) + 30,000 margin = 57,500 ms < 60 s.
    assertEquals(at(base.copy(statusPollMillis = 20000)).map(_ => ()), Right(()))
    assertEquals(LoadSettings.renewalGapMillis(base.copy(statusPollMillis = 20000)), 57500L)
    Vector(23000L, 600000L).foreach(ms =>
      assertEquals(
        at(base.copy(statusPollMillis = ms)),
        Left((RefusalCode.CONFIGURATION, "statusPollMillis")),
        ms
      )
    )
    assertEquals(at(settings()).map(_ => ()), Right(()), "the defaults")
  }

  // ---- embeddings after the lease (round 11 N4) -----------------------------------------------------

  test("round 11 N4: nothing is embedded before the lease is held") {
    val f = seeded()
    f.tables.seed(ledger, runStep("other-loader", Now.getEpochSecond + 600))
    val e = new CountingEmbedder
    val r = loader(f).load(location, fullInputs.copy(embedder = Some(e)))
    assertEquals(r.status, RunStatus.REFUSED)
    assertEquals(e.calls, 0)
  }

  test("round 11 N4: a vector step already COMPLETED is not embedded again") {
    val f = seeded()
    f.graph.initialState = GraphLoadState.IN_PROGRESS
    val e = new CountingEmbedder
    val inputs = fullInputs.copy(embedder = Some(e))
    val r1 = loader(f).load(location, inputs)
    assertEquals(r1.status, RunStatus.PARTIAL) // Neptune still running
    val v1 = entry(r1, LoadTarget.S3_VECTORS, "semantic-summaries", OutputFormat.JSON_LINES)
    assertEquals(v1.status, EntryStatus.LOADED)
    val first = e.calls
    // P8-WO-01: one embedder call per distinct text (368 summaries, 362 distinct texts in the
    // sample); identical text is embedded once and reused.
    val distinct = jsonl("semantic-summaries")
      .split("\n")
      .toVector
      .map(l => Contracts.read[SemanticSummary](l).toOption.get.provenance.textHash.get)
      .distinct
      .size
    assertEquals(first, distinct)
    assert(first > 0)
    val r2 = loader(f).load(location, inputs)
    val v2 = entry(r2, LoadTarget.S3_VECTORS, "semantic-summaries", OutputFormat.JSON_LINES)
    assertEquals(v2.status, EntryStatus.ALREADY_LOADED)
    assertEquals(e.calls, first, "the second pass embedded again")
  }

  // ---- "Latest run wins": the graph high-water mark (round 11 N1) -------------------------------

  private val Other = "run-00000000000000000000000000000001"

  test("round 11 N1: a run older than the graph high-water mark is refused with nothing written") {
    val f = seeded()
    seedGraphWriter(f, Other, "snapshot-2026-11-06")
    val r = loader(f).load(location, fullInputs)
    assertEquals(r.status, RunStatus.REFUSED)
    assert(r.refusal.exists(_.startsWith("RUN_NOT_NEWER_THAN_GRAPH")), r.refusal)
    assert(r.refusal.exists(_.contains("is older than run " + Other)), r.refusal)
    assertEquals(f.mutations, 0)
    assertEquals(f.graph.requests, Vector.empty)
  }

  test("round 11 N1: a run of the same snapshot as the high-water run cannot be ordered") {
    val f = seeded()
    seedGraphWriter(f, Other, Snapshot)
    val r = loader(f).load(location, fullInputs)
    assert(r.refusal.exists(_.contains("same snapshot")), r.refusal)
    assertEquals(f.mutations, 0)
  }

  test(
    "round 11 N1 scenario 2: active A (11-01), N (11-10) started writing the graph, M (11-05) is refused"
  ) {
    val f = seeded()
    seedActive(f, Other, "snapshot-2026-11-01")
    seedGraphWriter(f, "run-0000000000000000000000000000000a", "snapshot-2026-11-10")
    val r = loader(f).load(location, fullInputs)
    assertEquals(r.status, RunStatus.REFUSED)
    assert(r.refusal.exists(_.startsWith("RUN_NOT_NEWER_THAN_GRAPH")), r.refusal)
    assertEquals(f.mutations, 0)
  }

  test("a newer run, the high-water run itself, or no high-water mark loads; the mark moves") {
    Vector(Some((Other, "snapshot-2026-11-01")), Some((RunId, Snapshot)), None).foreach { a =>
      val f = seeded()
      a.foreach((r, v) => seedGraphWriter(f, r, v))
      assertEquals(loader(f).load(location, fullInputs).status, RunStatus.COMPLETED, a.toString)
      val g = graphWriterItem(f).get
      assertEquals(
        (g.string(Tables.HighWaterRunIdAttr), g.string(Tables.HighWaterSourceVersionAttr)),
        (Some(RunId), Some(Snapshot)),
        a.toString
      )
      assertEquals(g.string(Tables.LeaseOwnerAttr), None, "the graph-writer lease is released")
    }
  }

  test("a graph-writer item without its high-water mark refuses every run (fail closed)") {
    val f = seeded()
    f.tables.seed(
      physical(Tables.ArtifactRegistry),
      Item(
        Map(
          "artifactType" -> AttributeValue.S(Tables.GraphWriterType),
          "artifactId" -> AttributeValue.S(Tables.GraphWriterNeptune),
          Tables.Version -> AttributeValue.num(3),
          Tables.HighWaterRunIdAttr -> AttributeValue.S(Other)
        )
      )
    )
    val r = loader(f).load(location, fullInputs)
    assert(r.refusal.exists(_.startsWith("RUN_NOT_NEWER_THAN_GRAPH")), r.refusal)
    assertEquals(f.mutations, 0)
  }

  test("round 11 N1: the high-water mark names the run, under its lease, before any graph write") {
    val f = seeded()
    seedGraphWriter(f, Other, "snapshot-2026-11-01")
    var atSubmit = Vector.empty[Option[Item]]
    val spy = new GraphBulkLoader {
      def submit(q: GraphLoadRequest) = { atSubmit :+= graphWriterItem(f); f.graph.submit(q) }
      def status(id: String) = f.graph.status(id)
    }
    val r = new RunLoader(f.ports.copy(graph = spy), settings(), new RecordingSleeper)
      .load(location, fullInputs)
    assertEquals(r.status, RunStatus.COMPLETED)
    assertEquals(atSubmit.size, 2)
    atSubmit.foreach { i =>
      assertEquals(i.flatMap(_.string(Tables.HighWaterRunIdAttr)), Some(RunId))
      assertEquals(i.flatMap(_.string(Tables.HighWaterSourceVersionAttr)), Some(Snapshot))
      assertEquals(i.flatMap(_.string(Tables.LeaseOwnerAttr)), Some(LoaderId))
      assertEquals(i.flatMap(_.string(Tables.LeaseRunIdAttr)), Some(RunId))
    }
  }

  test("round 11 N1: losing the race for the mark to a newer run writes nothing to the graph") {
    val f = seeded()
    var raced = false
    f.tables.beforePut = (t, i) =>
      if (
        !raced && t == physical(Tables.ArtifactRegistry) &&
        i.string("artifactType").contains(Tables.GraphWriterType)
      ) {
        raced = true
        seedGraphWriter(f, "run-0000000000000000000000000000000a", "snapshot-2026-11-10")
      }
    val r = loader(f).load(location, fullInputs)
    assertEquals(r.status, RunStatus.PARTIAL)
    assert(r.refusal.exists(_.startsWith("LOAD_IN_PROGRESS_ELSEWHERE")), r.refusal)
    assertEquals(f.graph.requests, Vector.empty)
    assertEquals(f.objects.keys("test-graph", "graph/neptune-load/"), Vector.empty)
    Tables.loaderTables.foreach(t => assertEquals(f.tables.items(physical(t)), Vector.empty, t.id))
    // The run lease is released; the next pass is refused by the order check.
    assertEquals(ledgerItem(f, RunLedger.RunStep).flatMap(_.string(RunLedger.LeaseOwner)), None)
    val again = loader(f).load(location, fullInputs)
    assertEquals(again.status, RunStatus.REFUSED)
    assert(again.refusal.exists(_.startsWith("RUN_NOT_NEWER_THAN_GRAPH")), again.refusal)
  }

  // ---- one graph writer (round 11 N2) ----------------------------------------------------------

  test(
    "round 11 N2: while another loader holds the graph-writer lease, nothing reaches the graph"
  ) {
    val f = seeded()
    seedGraphWriter(
      f,
      Other,
      "snapshot-2026-11-01",
      Some(("other-loader", Other, Now.getEpochSecond + 600))
    )
    val r = loader(f).load(location, fullInputs)
    assertEquals(r.status, RunStatus.PARTIAL)
    assert(r.refusal.exists(_.startsWith("LOAD_IN_PROGRESS_ELSEWHERE")), r.refusal)
    assert(r.refusal.exists(_.contains(Tables.GraphWriterType)), r.refusal)
    assertEquals(f.graph.requests, Vector.empty)
    assertEquals(f.objects.keys("test-graph", "graph/neptune-load/"), Vector.empty)
    Tables.loaderTables.foreach(t => assertEquals(f.tables.items(physical(t)), Vector.empty, t.id))
    assertEquals(f.vectors.mutations, 0)
    // This run's lease is released PARTIAL; the other loader's graph lease and mark are untouched.
    val run = ledgerItem(f, RunLedger.RunStep).get
    assertEquals(
      (run.string(Tables.Status), run.string(RunLedger.LeaseOwner)),
      (Some(RunLedger.Partial), None)
    )
    val g = graphWriterItem(f).get
    assertEquals(
      (g.string(Tables.LeaseOwnerAttr), g.string(Tables.HighWaterRunIdAttr)),
      (Some("other-loader"), Some(Other))
    )
    // After the other lease expires, the run loads.
    val later = loader(f, settings(now = Now.plusSeconds(601))).load(location, fullInputs)
    assertEquals(later.status, RunStatus.COMPLETED)
  }

  test("round 11 N2: a graph-writer lease lost in the Neptune phase stops every later write") {
    val f = seeded()
    f.tables.beforePut = (t, i) =>
      if (
        t == ledger && i.string("step").contains(RunLedger.neptuneStep("nodes")) &&
        i.string(Tables.Status).contains(RunLedger.Loaded)
      )
        seedGraphWriter(
          f,
          RunId,
          Snapshot,
          Some(("other-loader", RunId, Now.getEpochSecond + 900)),
          version = 50
        )
    val r = loader(f).load(location, fullInputs)
    assertEquals(r.status, RunStatus.PARTIAL)
    assert(r.refusal.exists(_.startsWith("LEASE_LOST")), r.refusal)
    assert(r.refusal.exists(_.contains(Tables.GraphWriterType)), r.refusal)
    assertEquals(f.graph.requests.size, 1, "no relationships submit after the graph lease is lost")
    Tables.loaderTables.foreach(t => assertEquals(f.tables.items(physical(t)), Vector.empty, t.id))
    assertEquals(f.vectors.mutations, 0)
    assertEquals(
      graphWriterItem(f).flatMap(_.string(Tables.LeaseOwnerAttr)),
      Some("other-loader")
    )
    assertEquals(ledgerItem(f, RunLedger.RunStep).flatMap(_.string(RunLedger.LeaseOwner)), None)
  }

  test("RunOrder: snapshot dates order runs; equal or unparsable snapshots are not newer") {
    assertEquals(RunOrder.snapshotDate("snapshot-2026-11-05").map(_.toString), Some("2026-11-05"))
    assertEquals(RunOrder.snapshotDate("snapshot-2026-13-05"), None)
    assertEquals(RunOrder.snapshotDate("2026-11-05"), None)
    assert(RunOrder.mayLoad("run-b", "snapshot-2026-11-06", "run-a", "snapshot-2026-11-05").isRight)
    assert(RunOrder.mayLoad("run-b", "snapshot-2026-11-04", "run-a", "snapshot-2026-11-05").isLeft)
    assert(RunOrder.mayLoad("run-b", "snapshot-2026-11-05", "run-a", "snapshot-2026-11-05").isLeft)
    assert(RunOrder.mayLoad("run-a", "snapshot-x", "run-a", "snapshot-y").isRight, "the active run")
    assert(RunOrder.mayLoad("run-b", "v1", "run-a", "snapshot-2026-11-05").isLeft)
  }

  // ---- settings from config-v1 -------------------------------------------------------------------

  private val dyn = {
    val names = DynamoDbConfig.Tables.map((field, _) => s"cfg-$field")
    DynamoDbConfig(
      names(0),
      names(1),
      names(2),
      names(3),
      names(4),
      names(5),
      names(6),
      names(7),
      names(8),
      names(9),
      names(10),
      names(11),
      names(12),
      names(13),
      names(14),
      names(15)
    )
  }

  private val cfg = ScholarChainConfig(
    schemaVersion = "config-v1",
    application = ApplicationConfig("test", "eu-west-1", "123456789012"),
    storage = StorageConfig("c-raw", "c-curated", "c-graph", "c-rag", Some("c-reports"), None),
    neptune = NeptuneConfig(
      "neptune.example.invalid",
      8182,
      30000,
      Some("arn:aws:iam::123456789012:role/loader/c-loader")
    ),
    s3Vectors = S3VectorsConfig(
      "c-vectors",
      S3VectorsIndexes("c-r", "c-c", "c-a", "c-p", "c-t"),
      Some(1024),
      Some("cosine")
    ),
    entityResolution = EntityResolutionConfig("er-v1", 0.9, 0.2, 0.4, 0.8, 64),
    graph = GraphConfig("coauthor-v1", Vector(TimeWindow(2010, 2029))),
    bridge = BridgeConfig("sampled-brandes", 10, 10, 42L),
    retrieval = RetrievalConfig(10, 10, 1000, "fusion-v1"),
    models = ModelsConfig("c-embedding-model", "c-synthesis", "c-verification"),
    operations = OperationsConfig(1000, 3, 2),
    dynamoDb = Some(dyn)
  )

  private val clock = () => Now

  test("LoadSettings.fromConfig takes every name from config-v1, none from a literal") {
    val s = LoadSettings.fromConfig(cfg, "loader-1", clock).fold(r => fail(r.toString), identity)
    assertEquals(s.region, "eu-west-1")
    assertEquals(s.storage, cfg.storage)
    assertEquals(s.neptuneLoaderRoleArn, cfg.neptune.loaderRoleArn.get)
    assertEquals((s.vectorBucket, s.vectorIndexNames), ("c-vectors", cfg.s3Vectors.indexes))
    assertEquals((s.vectorDimension, s.vectorMetric), (1024, DistanceMetric.COSINE))
    assertEquals(s.embeddingModel, "c-embedding-model")
    assertEquals(s.loaderId, "loader-1")
    Tables.all.foreach(t =>
      assertEquals(s.tables.of(t), Right(dyn.physicalByLogicalId(t.id)), t.id)
    )
    // The reports bucket from config; logs not configured: the curated bucket.
    assertEquals(S3Layout.bucketFor(DataPrefix.Reports, s.storage), "c-reports")
    assertEquals(S3Layout.bucketFor(DataPrefix.Logs, s.storage), "c-curated")
  }

  test("each missing storage-load value of config-v1 is a CONFIGURATION refusal, never a default") {
    def at(c: ScholarChainConfig) =
      LoadSettings.fromConfig(c, "loader-1", clock).left.map(r => (r.code, r.at))
    val conf = RefusalCode.CONFIGURATION
    assertEquals(at(cfg.copy(dynamoDb = None)), Left((conf, "dynamoDb")))
    assertEquals(
      at(cfg.copy(neptune = cfg.neptune.copy(loaderRoleArn = None))),
      Left((conf, "neptune.loaderRoleArn"))
    )
    assertEquals(
      at(cfg.copy(s3Vectors = cfg.s3Vectors.copy(dimension = None))),
      Left((conf, "s3Vectors.dimension"))
    )
    assertEquals(
      at(cfg.copy(s3Vectors = cfg.s3Vectors.copy(distanceMetric = None))),
      Left((conf, "s3Vectors.distanceMetric"))
    )
    Vector("euclidean", "COSINE", "dot", "").foreach(m =>
      assertEquals(
        at(cfg.copy(s3Vectors = cfg.s3Vectors.copy(distanceMetric = Some(m)))),
        Left((conf, "s3Vectors.distanceMetric")),
        m
      )
    )
    assertEquals(
      at(cfg.copy(s3Vectors = cfg.s3Vectors.copy(dimension = Some(4097)))),
      Left((conf, "vectorDimension"))
    )
    assertEquals(
      at(cfg.copy(dynamoDb = Some(dyn.copy(coreness = dyn.bridges)))),
      Left((conf, "dynamoDb"))
    )
    assertEquals(at(cfg).map(_ => ()), Right(()))
    assertEquals(
      LoadSettings.fromConfig(cfg, " ", clock).left.map(r => (r.code, r.at)),
      Left((conf, "loaderId"))
    )
  }

  test("refusal messages never repeat the configured value") {
    val sentinelArn = "arn:aws:iam::123456789012:user/not-a-role-SENTINEL"
    val r = LoadSettings.fromConfig(
      cfg.copy(neptune = cfg.neptune.copy(loaderRoleArn = Some(sentinelArn))),
      "loader-1",
      clock
    )
    assert(r.isLeft)
    assert(!r.left.toOption.get.toString.contains("SENTINEL"), r)
    val m = LoadSettings.fromConfig(
      cfg.copy(s3Vectors = cfg.s3Vectors.copy(distanceMetric = Some("SENTINEL-metric"))),
      "loader-1",
      clock
    )
    assert(!m.left.toOption.get.toString.contains("SENTINEL"), m)
  }

  test("the loader role ARN rule is core's (round 9 finding 3)") {
    def ok(arn: String) =
      LoadSettings.check(settings().copy(neptuneLoaderRoleArn = arn)).isRight
    assert(ok("arn:aws:iam::123456789012:role/loader"))
    assert(ok("arn:aws:iam::123456789012:role/a/b/loader"))
    assert(ok("arn:aws-cn:iam::123456789012:role/loader"))
    assert(ok("arn:aws:iam::123456789012:role/" + ("p" * 600 + "/") + "loader"), "a long path")
    assert(!ok("arn:aws:iam::123456789012:role/a//b"))
    assert(!ok("arn:aws:iam::123456789012:role/x/"))
    assert(!ok("arn:aws:iam::123456789012:role/" + "n" * 65))
    assert(!ok("arn:aws:iam::123456789012:role/" + ("p/" * 1100) + "x"), "over 2048 characters")
    assert(!ok("arn:aws:iam::123456789012:user/loader"))
    assert(!ok("arn:aws:iam::12345678901:role/loader"))
  }
}
