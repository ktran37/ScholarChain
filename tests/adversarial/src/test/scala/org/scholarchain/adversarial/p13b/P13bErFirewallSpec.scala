package org.scholarchain.adversarial.p13b

import java.security.MessageDigest

import org.scholarchain.adversarial.p13b.P13bKit.*
import org.scholarchain.core.{Hashing, ResolutionTask}
import org.scholarchain.entityresolution.adjudicate.*
import org.scholarchain.entityresolution.ids.{IdComparison, IdVerdict}
import org.scholarchain.entityresolution.review.{AdjudicationFirewall, FirewallQuery}
import org.scholarchain.rag.runtime.Prompts
import org.scholarchain.services.TestKit.CapturingLog
import org.scholarchain.services.batch.{
  BatchExit,
  BatchMain,
  EmbeddingFamily,
  EntityResolutionJob,
  LoaderFamily
}
import org.scholarchain.services.deployed.{Access, ProcessClients}
import org.scholarchain.services.er.{AdjudicationProvenance, LanguageModelAdjudicator}
import org.scholarchain.services.observe.ModelUsageEvents
import org.scholarchain.storage.api.{ObjectKey, ObjectMeta}
import org.scholarchain.storage.aws.LiveClients

/** P13B-B8 items 5, 8 and 9 (condition 3, review findings P13B-R5-02 and P13B-R9-06, Amendment 1).
  *
  * Condition 3 firewall: every pair, work and firewall entry here is SYNTHETIC
  * (`P13bKit.ErFixture`). The split manifest, the label files and the bundled firewall artifact are
  * never read by this spec; every firewall is `AdjudicationFirewall.synthetic` (its own internal
  * check against the bundled artifact is the entity-resolution module's design; nothing of it is
  * read or printed).
  *
  * Item 9 (R9-06, Amendment 1: no edit under `modules/`, not even reversible): the cross-module
  * test is the PRODUCTION entity-resolution batch path, `BatchMain.run` with `EntityResolutionJob`
  * (only its firewall source is synthetic) over the live ports built by `BatchMain.livePorts` with
  * `Access.Stub`: the storage `LiveClients` S3 client against a stateful S3 stub and the rag
  * Anthropic client (`ModelClients`, live provider `anthropic`) against an Anthropic stub, all on
  * 127.0.0.1 under the loopback guard. A firewalled run over synthetic pairs marked HELD_OUT must
  * make 0 provider HTTP requests, and no request may carry a HELD_OUT pair's endpoint IDs.
  */
class P13bErFirewallSpec extends munit.FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(180, "s")

  override def beforeAll(): Unit = LoopbackGuard.install()
  override def afterAll(): Unit = LoopbackGuard.uninstall()

  override def afterEach(context: AfterEach): Unit =
    try assertEquals(LoopbackGuard.refused, Vector.empty, "a non-loopback connection was attempted")
    finally LoopbackGuard.clear()

  import ErFixture.*

  private def ok[A](e: Either[?, A]): A = e.fold(x => fail(s"fixture: $x"), identity)

  private def sha(b: Array[Byte]) =
    "sha256:" + Hashing.hex(MessageDigest.getInstance("SHA-256").digest(b))

  /** Seeds the synthetic Phase 4 export into the S3 stub through the live S3 client. */
  private def seed(w: World): Unit = {
    val clients = LiveClients.stubbed(w.config).fold(e => fail(e.message), identity)
    try {
      val folder = ok(EntityResolutionJob.inputFolder(w.config, Snapshot, HadoopRun))
      (files :+ ("export-manifest.json" -> exportManifest)).foreach { (name, text) =>
        val b = utf8(text)
        ok(
          clients.objects.putIfAbsent(
            ok(ObjectKey.of(folder.bucket, folder.key + name)),
            b,
            ObjectMeta(sha(b), b.length.toLong)
          )
        )
      }
    } finally clients.close()
  }

  private val MaxSeconds = "600" // Amendment 1: at least 495 for any live-provider ER run

  /** One production-path ER run (BatchMain -> EntityResolutionJob -> livePorts, Access.Stub). */
  private def runJob(w: World, fw: AdjudicationFirewall): (BatchExit, ujson.Value, CapturingLog) = {
    val log = new CapturingLog
    val exit = BatchMain.run(
      Vector(
        "entity-resolution",
        "--snapshot",
        Snapshot,
        "--run-id",
        HadoopRun,
        "--max-seconds",
        MaxSeconds
      ),
      w.batchEnv,
      log,
      Access.Stub,
      familySet = Vector(LoaderFamily, EmbeddingFamily, new EntityResolutionJob(() => Right(fw)))
    )
    val summaries = log.all
      .flatMap(l => scala.util.Try(ujson.read(l)).toOption)
      .filter(_.objOpt.exists(_.get("event").exists(_.strOpt.contains("batch_run"))))
    assertEquals(summaries.size, 1, log.all.mkString("\n"))
    assertEquals(log.all.last, ujson.write(summaries.head), "the summary is the last line")
    (exit, summaries.head, log)
  }

  private def counter(s: ujson.Value, k: String): Double =
    s("counters").obj.get(k).map(_.num).getOrElse(fail(s"counter $k missing: $s"))

  private def modelCalls(log: CapturingLog): Vector[ujson.Value] =
    log.all
      .flatMap(l => scala.util.Try(ujson.read(l)).toOption)
      .filter(_.objOpt.exists(_.get("event").exists(_.strOpt.contains("model_call"))))

  /** The (leftId, rightId) of every adjudication request the Anthropic stub received. */
  private def askedPairs(w: World): Vector[(String, String)] =
    w.anthropicRequests.map { r =>
      val user = r.json("messages").arr.last("content").arr.head("text").str
      val in = ujson.read(user)
      (in("leftId").str, in("rightId").str)
    }

  private def sameIds(a: (String, String), l: String, r: String) =
    (a._1 == l && a._2 == r) || (a._1 == r && a._2 == l)

  // ---- item 5: the firewall refuses a HELD_OUT pair --------------------------------------------

  test("item 5: the firewall refuses a HELD_OUT pair by pair ID and by endpoints, counts only") {
    val (task, l, r, key) = pairs.head
    val fw = heldOut(Vector(key))
    assert(fw.synthetic && fw.descriptor.contains("TEST-ONLY"), fw.descriptor)
    assertEquals(fw.heldOutCount, 1)
    // rule 2: the endpoints, in either orientation, under any pair ID
    assert(fw.refuses(task, l, r))
    assert(fw.refuses(task, r, l))
    pairs.tail.foreach((t, a, b, _) => assert(!fw.refuses(t, a, b), s"$a $b"))
    // rule 1: the HELD_OUT pair ID; CALIBRATION and unknown IDs are admitted
    val refused = fw.admit(Seq(fakePairId(100)))
    assert(refused.isLeft, refused.toString)
    assert(!refused.left.toOption.get.contains(fakePairId(100)), "the refusal names no pair ID")
    assertEquals(fw.admit(Seq(fakePairId(2))), Right(Vector(fakePairId(2))))
    assertEquals(fw.admit(Seq("pair-" + "0" * 32)), Right(Vector("pair-" + "0" * 32)))
    // rules 1 and 2 together: a production pair ID that is not the gold ID, same endpoints
    val q = fw.admitPairs(Seq(FirewallQuery("mc-v1:" + "1" * 32, task, r, l)))
    assert(q.isLeft, q.toString)
    assert(!q.left.toOption.get.contains(l) && !q.left.toOption.get.contains(r), q.toString)
    // the bounded adjudicator behind it never renders, reads the cache or calls the provider
    val calls = new java.util.concurrent.atomic.AtomicInteger(0)
    val provider = new Adjudicator {
      def complete(p: String) = { calls.incrementAndGet(); Left("no") }
    }
    val cache = new InMemoryAdjudicationCache
    val cfg = AdjudicationConfig.disabled.copy(enabled = true, maxCalls = 10)
    val adj = BoundedAdjudicator.firewalled(cfg, provider, cache, fw)
    try {
      val c = AdjudicationCandidate(
        task,
        l,
        r,
        Map("name" -> "Alma Example"),
        Map("name" -> "A. Example"),
        Vector("nameSimilarity"),
        0.6
      )
      assertEquals(
        adj.adjudicate(c, IdComparison(IdVerdict.NONE, Vector.empty, Vector.empty, Vector.empty)),
        AdjudicationOutcome.Skipped("HELD_OUT_FIREWALL")
      )
      assertEquals(calls.get, 0)
      assertEquals(cache.size, 0)
      assertEquals(adj.counts.get("HELD_OUT_FIREWALL"), Some(1L))
    } finally adj.close()
  }

  // ---- item 9: the production-path ER job, firewalled ------------------------------------------

  private lazy val baseline: (Int, Vector[(String, String)]) = {
    val w = new World()
    try {
      seed(w)
      val (exit, s, log) = runJob(w, openFirewall)
      assertEquals(exit, BatchExit.OK, s.toString)
      val n = w.anthropicRequests.size
      assert(n > 0, "no synthetic pair reached the provider: the HELD_OUT tests would be vacuous")
      assertEquals(counter(s, "adjudicationProviderCalls"), n.toDouble, s.toString)
      assertEquals(counter(s, "pairsSkippedHeldOutFirewall"), 0.0)
      assertEquals(modelCalls(log).size, n, "one model_call line per provider HTTP request")
      assert(w.anthropicRequests.forall(_.header("x-api-key").contains(AnthropicKey)))
      // the ER output landed in the S3 stub, manifest.json included
      val erRun = s("provenance")("erRunId").str
      val out = w.s3Keys(s"curated/entity-resolution/$Snapshot/$erRun/")
      assert(out.exists(_.endsWith("/manifest.json")), out.toString)
      assertEquals(counter(s, "objectsCreated"), out.size.toDouble)
      assert(s("provenance")("firewall").str.contains("TEST-ONLY"), s.toString)
      assert(w.hostsSeen.forall(_.startsWith("127.0.0.1:")), w.hostsSeen.toString)
      StubValues.foreach(v => assert(!log.all.exists(_.contains(v)), "a stub value leaked"))
      println(
        s"[P13B-B8] item 9 baseline (open synthetic firewall): exit 0, $n Anthropic requests, ${out.size} objects written"
      )
      (n, askedPairs(w))
    } finally w.close()
  }

  test("item 9 baseline: the open-firewall production-path run calls the provider (non-vacuous)") {
    val (n, asked) = baseline
    assert(n > 0)
    assertEquals(asked.size, n)
  }

  test("item 9 (R9-06): every synthetic pair HELD_OUT -> 0 provider HTTP requests, all skipped") {
    val (n, _) = baseline
    val w = new World()
    try {
      seed(w)
      val (exit, s, log) = runJob(w, heldOut(pairs.map(_._4)))
      assertEquals(exit, BatchExit.OK, s.toString)
      assertEquals(w.anthropicRequests.size, 0, "a HELD_OUT pair reached the provider")
      assertEquals(modelCalls(log).size, 0)
      assertEquals(counter(s, "adjudicationProviderCalls"), 0.0)
      assertEquals(counter(s, "pairsSkippedHeldOutFirewall"), n.toDouble, s.toString)
      assertEquals(counter(s, "llm.HELD_OUT_FIREWALL"), n.toDouble, s.toString)
      // the skips are recorded in the uploaded adjudication records
      val erRun = s("provenance")("erRunId").str
      val adjudications = w
        .s3Keys(s"curated/entity-resolution/$Snapshot/$erRun/")
        .filter(_.endsWith("adjudications.jsonl"))
      assertEquals(adjudications.size, 1, w.s3Keys("curated/entity-resolution/").toString)
      val text = w.s3Text(adjudications.head)
      assertEquals("HELD_OUT_FIREWALL".r.findAllIn(text).size, n, text.take(400))
      println(
        s"[P13B-B8] item 9: all HELD_OUT -> exit 0, 0 Anthropic requests, $n pairs skipped HELD_OUT_FIREWALL"
      )
    } finally w.close()
  }

  test(
    "item 9 (R9-06): one adjudicated pair HELD_OUT -> its endpoint IDs never reach the provider"
  ) {
    val (n, asked) = baseline
    val target = pairs
      .find((_, l, r, _) => asked.exists(sameIds(_, l, r)))
      .getOrElse(fail("no adjudicated pair"))
    val (_, l, r, key) = target
    val w = new World()
    try {
      seed(w)
      val (exit, s, _) = runJob(w, heldOut(Vector(key)))
      assertEquals(exit, BatchExit.OK, s.toString)
      assertEquals(w.anthropicRequests.size, n - 1, s.toString)
      assertEquals(counter(s, "pairsSkippedHeldOutFirewall"), 1.0)
      assert(!askedPairs(w).exists(sameIds(_, l, r)), "the HELD_OUT pair was sent")
      assert(
        !w.anthropicRequests.exists(q => q.text.contains(l) && q.text.contains(r)),
        "the HELD_OUT pair's IDs were sent"
      )
    } finally w.close()
  }

  // ---- item 8 (R5-02): the rag adjudication prompt text is in the ER cache key -------------------

  test(
    "item 8 (R5-02): a changed rag adjudication prompt text changes the ER cache key; no reuse"
  ) {
    val w = new World(requestTimeoutMs = 20000)
    val log = new CapturingLog
    try {
      val clients = ProcessClients
        .build(w.config, Access.Stub, ModelUsageEvents.sink(log.line), withModels = true)
        .fold(e => fail(e), identity)
      try {
        val lm = clients.models.get.languageModel
        val changed = Prompts.Adjudication.copy(text =
          Prompts.Adjudication.text + "\nSynthetic P13B wording change."
        )
        val a = new LanguageModelAdjudicator(lm)
        val b = new LanguageModelAdjudicator(lm, changed)
        val base = AdjudicationConfig.disabled.copy(
          enabled = true,
          maxCalls = 10,
          timeoutMillis = 30000,
          policyVersion = "p13b-synthetic-policy"
        )
        val cfgA = a.config(base)
        val cfgB = b.config(base)
        val (task, l, r, _) = pairs.head
        val c = AdjudicationCandidate(
          task,
          l,
          r,
          Map("name" -> "Alma Example"),
          Map("name" -> "A. Example"),
          Vector("nameSimilarity"),
          0.6
        )
        val idc = IdComparison(IdVerdict.NONE, Vector.empty, Vector.empty, Vector.empty)

        // the key: changed text -> changed key; same text -> same key; the only difference is the
        // derived promptVersion (with the old fixed `adjudication-prompt/1` the keys are equal,
        // which is the defect R5-02 named)
        assertNotEquals(AdjudicationCache.key(c, cfgA), AdjudicationCache.key(c, cfgB))
        assertEquals(
          AdjudicationCache.key(c, cfgA),
          AdjudicationCache.key(c, new LanguageModelAdjudicator(lm).config(base))
        )
        assertEquals(
          AdjudicationCache.key(c, cfgA.copy(promptVersion = PromptV1.Version)),
          AdjudicationCache.key(c, cfgB.copy(promptVersion = PromptV1.Version))
        )
        assertEquals(cfgA.modelVersion, HaikuId)

        // no reuse across prompt texts: a verdict cached under A is reused under A, not under B
        val cache = new InMemoryAdjudicationCache
        def decided(cfg: AdjudicationConfig, p: Adjudicator) = {
          val adj = new BoundedAdjudicator(cfg, p, cache)
          try adj.adjudicate(c, idc)
          finally adj.close()
        }
        decided(cfgA, a) match {
          case AdjudicationOutcome.Decided(_, fromCache, _) => assert(!fromCache)
          case other                                        => fail(other.toString)
        }
        assertEquals(w.anthropicRequests.size, 1)
        decided(cfgA, a) match {
          case AdjudicationOutcome.Decided(_, fromCache, _) =>
            assert(fromCache, "same prompt: cached")
          case other => fail(other.toString)
        }
        assertEquals(w.anthropicRequests.size, 1)
        decided(cfgB, b) match {
          case AdjudicationOutcome.Decided(_, fromCache, _) =>
            assert(!fromCache, "a changed prompt reused a verdict")
          case other => fail(other.toString)
        }
        assertEquals(w.anthropicRequests.size, 2)

        // on the wire: the system prompt each request carried is the one its key names
        val systems = w.anthropicRequests.map(_.json("system").str)
        assertEquals(systems(0), Prompts.Adjudication.text)
        assertEquals(systems(1), changed.text)
        // P13B-B8-REPAIR-01 item 3 (after B6-REPAIR-04, review P13B-R12-03): the promptVersion is
        // exactly `<rag prompt id>@sha256:<64 hex of the wire system prompt>`, with ONE prefix
        // (`Hashing.textHash` already returns `sha256:<hex>`; the `/3` adapter wrote
        // `...@sha256:sha256:<hex>`, which `endsWith` alone did not reject)
        val oneSha = ("^" + java.util.regex.Pattern.quote(Prompts.Adjudication.id) +
          "@sha256:[0-9a-f]{64}$").r
        for ((cfg, system) <- Vector(cfgA -> systems(0), cfgB -> systems(1))) {
          val v = cfg.promptVersion
          assertEquals(v, s"${Prompts.Adjudication.id}@${Hashing.textHash(system)}")
          assert(oneSha.matches(v), s"not <id>@sha256:<64 hex>: $v")
          assertEquals("sha256:".r.findAllIn(v).size, 1, s"more than one sha256: prefix: $v")
          assert(!v.contains("sha256:sha256:"), v)
        }
        // the old double-prefixed form is what the check rejects (non-vacuous)
        val doubled = s"${Prompts.Adjudication.id}@sha256:${Hashing.textHash(systems(0))}"
        assert(!oneSha.matches(doubled), doubled)
        assertNotEquals(cfgA.promptVersion, doubled)
        assertEquals(AdjudicationProvenance.RuleVersion, "services-er-adjudicator/4")
        println(s"[P13B-B8] item 8: promptVersion A=${cfgA.promptVersion}")
        StubValues.foreach(v => assert(!log.all.exists(_.contains(v))))
      } finally clients.close()
    } finally w.close()
  }
}
