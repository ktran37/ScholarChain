package org.scholarchain.entityresolution.review

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, Paths}

import scala.collection.mutable
import scala.jdk.CollectionConverters.*
import scala.util.Using

import org.scholarchain.core.{MatchOutcome, ResolutionPath, ResolutionTask}
import org.scholarchain.entityresolution.adjudicate.*
import org.scholarchain.entityresolution.policy.PolicyLoader
import org.scholarchain.entityresolution.run.*

import V7TestFixtures.{full, idsIn, read, sha, withStderr}

/** P16-WO-01b (Phase 16 D2b): the evaluation-only LLM path of the single held-out run.
  *
  * Data used: the TEST-ONLY frozen `/7` split [[V7TestFixtures.full]] (TEST-ONLY synthetic labels
  * on the committed review queue, frozen against a TEST-ONLY approval root under `java.io.tmpdir`),
  * the committed review queue, and the bundled firewall artifact and evaluation config. The only
  * adjudicators are local test doubles defined here: no model is called, nothing leaves the JVM, no
  * credential is read. Every evaluation approval record written here is a TEST-ONLY fixture in a
  * temporary root, never the human's record. No real held-out metric is computed: the split is the
  * TEST-ONLY one, not the frozen human split.
  */
class HeldOutLlmEvaluationSpec extends munit.FunSuite {
  override val munitTimeout = scala.concurrent.duration.Duration(300, "s")

  // ---- test doubles ----------------------------------------------------------------------------

  /** The candidate block of a rendered prompt (the ER `PromptV1` layout). */
  private def block(prompt: String): ujson.Value = {
    val open = s"<${PromptV1.Delimiter}>\n"
    val close = s"\n</${PromptV1.Delimiter}>"
    val i = prompt.indexOf(open)
    val j = prompt.lastIndexOf(close)
    ujson.read(prompt.substring(i + open.length, j))
  }

  private def answer(verdict: String, o: ujson.Value): String =
    ujson.write(
      ujson.Obj(
        "schema" -> PromptV1.ResponseSchema,
        "verdict" -> verdict,
        "leftId" -> o("leftId").str,
        "rightId" -> o("rightId").str,
        "evidence" -> (if (verdict == "abstain") ujson.Arr()
                       else ujson.Arr(o("allowedEvidence").arr.head)),
        "rationale" -> "test double"
      )
    )

  /** A local double: records the endpoint IDs of every prompt; answers by call number (accept,
    * abstain, malformed answer, reject, provider failure, then again), so every outcome kind
    * occurs. It is not a model and demonstrates nothing about one.
    */
  final class RecordingDouble extends Adjudicator {
    val seen = mutable.ArrayBuffer.empty[(String, String, String)]
    def calls: Int = seen.size
    def complete(prompt: String): Either[String, String] = {
      val o = block(prompt)
      seen += ((o("task").str, o("leftId").str, o("rightId").str))
      seen.size % 5 match {
        case 1 => Right(answer("accept", o))
        case 2 => Right(answer("abstain", o))
        case 3 => Right("not json")
        case 4 => Right(answer("reject", o))
        case _ => Left("fixture provider failure")
      }
    }
    override def describe: String = "TEST_DOUBLE:recording"
  }

  // ---- fixtures --------------------------------------------------------------------------------

  private lazy val queueText = read(full.queue)
  private lazy val heldOutIds = idsIn(full, Split.HELD_OUT)
  private lazy val calibrationIds = idsIn(full, Split.CALIBRATION)
  private lazy val splitOf: Map[String, Split] =
    heldOutIds.map(_ -> Split.HELD_OUT).toMap ++ calibrationIds.map(_ -> Split.CALIBRATION)

  /** Endpoint key -> pair ID of every queue pair (the resolver intake of the committed queue). */
  private lazy val pairOfKey: Map[String, String] =
    Intake
      .readQueue(queueText)
      .pairs
      .map(p => FirewallArtifact.endpointKey(p.task, p.left.id, p.right.id) -> p.pairId)
      .toMap

  private val TestModel = "test-double-model/1"
  private val TestPrompt = "test-adjudication-prompt@sha256:" + "a" * 64
  private val TestTimeout = 5000

  /** A TEST-ONLY config: the bundled config with the TEST-ONLY split and queue values. */
  private def testConfig(edit: ujson.Obj => Unit = _ => ()): HeldOutLlmEvaluation.FrozenConfig = {
    val base = HeldOutLlmEvaluation.FrozenConfig.bundledText.fold(e => fail(e), identity)
    val o = ujson.read(base).obj
    o("status") = HeldOutLlmEvaluation.SyntheticStatus
    o("split")("manifestFileSha256") = sha(read(full.frozen))
    o("split")("heldOutPairs") = heldOutIds.size
    o("queue")("sha256") = sha(queueText)
    o("firewallArtifactSha256") = HeldOutLlmEvaluation.SyntheticStatus
    o("model")("modelId") = TestModel
    o("prompt")("promptVersion") = TestPrompt
    o("adjudication")("timeoutMillis") = TestTimeout
    o("adjudication")("maxCalls") = heldOutIds.size
    edit(o)
    HeldOutLlmEvaluation.FrozenConfig
      .syntheticFromText(ujson.write(o, indent = 2) + "\n")
      .fold(e => fail(e), identity)
  }

  private def provider(a: Adjudicator) = EvaluationProvider(a, TestModel, TestPrompt, TestTimeout)

  /** A fresh TEST-ONLY root holding a copy of the split approval record (same bytes, so the frozen
    * split verifies) and, when given, a TEST-ONLY evaluation approval record at `recordPath`.
    */
  private def freshRoot(
      evalRecord: Option[String],
      recordPath: String = HeldOutLlmEvaluation.ApprovalRecordPath
  ): Path = {
    val r = Files.createTempDirectory("er-held-out-llm-root")
    val split = r.resolve(StratifiedSplit.ApprovalRecordPath)
    Files.createDirectories(split.getParent)
    Files.copy(full.approval, split)
    evalRecord.foreach { t =>
      val p = r.resolve(recordPath)
      Files.createDirectories(p.getParent)
      Files.writeString(p, t, StandardCharsets.UTF_8)
    }
    r
  }

  private def recordText(configSha: String): String =
    s"TEST-ONLY evaluation approval fixture; not a human record.\n${HeldOutLlmEvaluation.ApprovalLinePrefix} $configSha\n"

  private def args(root: Path, out: Path, extra: (String, String)*): Vector[String] =
    Vector(
      "--queue" -> full.queue.toString,
      "--labels" -> full.labels.toString,
      "--rule2-labels" -> full.rule2.toString,
      "--split-manifest" -> full.frozen.toString,
      "--approval-record" -> root.resolve(StratifiedSplit.ApprovalRecordPath).toString,
      "--evaluation-approval-record" -> root
        .resolve(HeldOutLlmEvaluation.ApprovalRecordPath)
        .toString,
      "--out-dir" -> out.toString
    ).++(extra).flatMap((k, v) => Vector(k, v))

  private val tracked: HeldOutLlmEvaluation.TrackedCheck = (_, _) => Right(())
  private val untracked: HeldOutLlmEvaluation.TrackedCheck =
    (_, rel) => Left(s"$rel is not tracked (TEST-ONLY check)")

  private def runLlm(
      root: Path,
      out: Path,
      p: EvaluationProvider,
      cfg: HeldOutLlmEvaluation.FrozenConfig,
      check: HeldOutLlmEvaluation.TrackedCheck = tracked,
      a: Vector[String] = Vector.empty,
      claimTracked: HeldOutLlmEvaluation.ClaimTrackedCheck = (_, _) => Right(false)
  ): (Int, String) =
    withStderr(
      SplitV7Cli.runHeldOutLlmForTests(
        if (a.nonEmpty) a else args(root, out),
        p,
        TestSupport.AllowTestOnly,
        root,
        cfg,
        check,
        claimTracked = claimTracked
      )
    )

  private def precheck(
      root: Path,
      out: Path,
      cfg: HeldOutLlmEvaluation.FrozenConfig,
      check: HeldOutLlmEvaluation.TrackedCheck = tracked,
      claimTracked: HeldOutLlmEvaluation.ClaimTrackedCheck = (_, _) => Right(false)
  ): Either[String, Unit] =
    SplitV7Cli.precheckHeldOutLlmForTests(
      args(root, out),
      TestSupport.AllowTestOnly,
      root,
      cfg,
      check,
      claimTracked
    )

  private def listing(dir: Path): Vector[String] =
    if (!Files.exists(dir)) Vector.empty
    else
      Using.resource(Files.walk(dir))(
        _.iterator.asScala
          .filter(Files.isRegularFile(_))
          .map(p => dir.relativize(p).toString.replace('\\', '/'))
          .toVector
          .sorted
      )

  private def claimOf(root: Path, cfg: HeldOutLlmEvaluation.FrozenConfig): Path =
    root.resolve(cfg.claimPath)

  /** One successful TEST-ONLY run, shared by the tests that read its outputs. */
  private lazy val good
      : (Path, Path, RecordingDouble, HeldOutLlmEvaluation.FrozenConfig, String) = {
    val cfg = testConfig()
    val root = freshRoot(Some(recordText(cfg.sha256)))
    val out = Files.createTempDirectory("er-held-out-llm-out").resolve("report")
    val d = new RecordingDouble
    val (code, err) = runLlm(root, out, provider(d), cfg)
    assertEquals(code, 0, err)
    (root, out, d, cfg, err)
  }
  private lazy val goodReport: ujson.Value =
    ujson.read(read(good._2.resolve(SplitV7Cli.ReportFile)))

  // ---- the frozen config -----------------------------------------------------------------------

  test("the bundled config is pinned by sha256 and freezes model, prompt, bounds and thresholds") {
    val c = HeldOutLlmEvaluation.FrozenConfig.bundled.fold(e => fail(e), identity)
    assertEquals(c.sha256, HeldOutLlmEvaluation.PinnedConfigSha256)
    assert(!c.synthetic)
    assertEquals(c.modelId, "claude-haiku-5-5")
    assertEquals(
      c.promptVersion,
      "rag-er-adjudication-prompt-v1@sha256:0c72e55b62a45b9d9fc5d03a4936516f33315c4b7ec23e0b18fee9db00703978"
    )
    assertEquals(c.erPromptVersion, PromptV1.Version)
    assertEquals(c.heldOutPairs, 114)
    assertEquals(c.maxCalls, 114)
    assertEquals(c.timeoutMillis, 435000)
    assertEquals(c.splitManifestFileSha256, FirewallArtifact.FrozenManifestFileSha256)
    assertEquals(c.firewallArtifactSha256, AdjudicationFirewall.PinnedArtifactSha256)
    val fw = ujson.read(
      new String(AdjudicationFirewall.resourceBytes.fold(e => fail(e), identity), "UTF-8")
    )
    assertEquals(c.queuePath, fw("queue")("path").str)
    assertEquals(c.queueSha256, fw("queue")("sha256").str)
    assertEquals(
      c.approvalRecordPath,
      "docs/agent-runs/phase-16/human-gate-experiment-p16-er-held-out.md"
    )
    ResolutionTask.values.foreach { t =>
      val lp = PolicyLoader.load(t).fold(e => fail(e), identity)
      val pin = c.policies(t)
      assertEquals(pin.hash, lp.hash, t.toString)
      assertEquals(pin.resource, lp.resource, t.toString)
      assertEquals(pin.accept, lp.policy.thresholds.accept, t.toString)
      assertEquals(pin.reject, lp.policy.thresholds.reject, t.toString)
    }
    val a = c.adjudicationConfig
    assertEquals(
      (a.enabled, a.maxCalls, a.modelVersion, a.promptVersion, a.timeoutMillis),
      (true, 114, c.modelId, c.promptVersion, 435000)
    )
  }

  test("the synthetic config constructor refuses the bundled (non-synthetic) config") {
    val text = HeldOutLlmEvaluation.FrozenConfig.bundledText.fold(e => fail(e), identity)
    assert(HeldOutLlmEvaluation.FrozenConfig.syntheticFromText(text).isLeft)
    val o = ujson.read(text).obj
    o("status") = HeldOutLlmEvaluation.SyntheticStatus
    // still names the frozen split manifest
    assert(
      HeldOutLlmEvaluation.FrozenConfig
        .syntheticFromText(ujson.write(o))
        .left
        .exists(_.contains("frozen"))
    )
    // an unknown field is refused
    val cfg = testConfig()
    val o2 = ujson.read(cfg.text).obj
    o2("extra") = 1
    assert(HeldOutLlmEvaluation.FrozenConfig.syntheticFromText(ujson.write(o2)).isLeft)
  }

  // ---- the evaluation-only gate ----------------------------------------------------------------

  test("the evaluation gate admits HELD_OUT gold pairs only, and is marked evaluation-only") {
    val g = HeldOutLlmEvaluation.gateOf(queueText, splitOf).fold(e => fail(e), identity)
    assert(g.evaluationOnly)
    assertEquals(g.refusalCode, HeldOutLlmEvaluation.GateCode)
    assertEquals(g.heldOutPairs, heldOutIds.size)
    val pairs = Intake.readQueue(queueText).pairs
    val held = pairs.filter(p => heldOutIds.contains(p.pairId))
    val cal = pairs.filter(p => calibrationIds.contains(p.pairId))
    assert(held.nonEmpty && cal.nonEmpty)
    held.foreach { p =>
      assert(!g.refuses(p.task, p.left.id, p.right.id))
      assert(!g.refuses(p.task, p.right.id, p.left.id))
    }
    cal.foreach(p => assert(g.refuses(p.task, p.left.id, p.right.id)))
    val h = held.head
    assert(g.refuses(h.task, h.left.id, "am-v1:" + "7" * 32), "one shared endpoint is not the pair")
    assert(g.refuses(null, h.left.id, h.right.id))
    assert(g.refuses(h.task, null, h.right.id))
    assert(g.descriptor.contains("EVALUATION-ONLY"), g.descriptor)
  }

  test("on the real queue the gate of the firewall's partitions holds the 114 HELD_OUT pairs") {
    // partitions from the bundled firewall artifact (pair IDs and partitions only, no label read)
    val fw = AdjudicationFirewall.load().fold(e => fail(e), identity)
    val art = ujson.read(
      new String(AdjudicationFirewall.resourceBytes.fold(e => fail(e), identity), "UTF-8")
    )
    val parts: Map[String, Split] =
      art("pairs").arr.map(p => p("pairId").str -> Split.valueOf(p("partition").str)).toMap
    val gold = read(TestSupport.root.resolve(art("queue")("path").str))
    assertEquals(sha(gold), art("queue")("sha256").str)
    val g = HeldOutLlmEvaluation.gateOf(gold, parts).fold(e => fail(e), identity)
    assertEquals(g.heldOutPairs, 114)
    assertEquals(HeldOutLlmEvaluation.firewallAgrees(gold, parts, fw), Right(()))
    // the gate is the exact complement of the firewall on the gold pairs
    Intake.readQueue(gold).pairs.foreach { p =>
      assertEquals(
        g.refuses(p.task, p.left.id, p.right.id),
        !fw.refuses(p.task, p.left.id, p.right.id)
      )
    }
    // a split that relabels one HELD_OUT pair as CALIBRATION does not agree with the firewall
    val one = parts.collectFirst { case (id, Split.HELD_OUT) => id }.get
    assert(
      HeldOutLlmEvaluation.firewallAgrees(gold, parts.updated(one, Split.CALIBRATION), fw).isLeft
    )
  }

  // ---- the production firewall stays in force (fail before: the gate kind did not exist) -------

  test(
    "an adjudicator behind the evaluation gate is not 'firewalled' and the production entry refuses it"
  ) {
    val g = HeldOutLlmEvaluation.gateOf(queueText, splitOf).fold(e => fail(e), identity)
    val d = new RecordingDouble
    val cfg = ResolveEntry.adjudicationConfig(Vector.empty, "test-double/eval-gate")
    val a = BoundedAdjudicator.firewalled(cfg, d, new InMemoryAdjudicationCache, g)
    assert(!a.firewalled, "an evaluation-only gate must not count as the held-out firewall")
    assertEquals(
      ResolveEntry.runInMemory(
        ResolveSource.Queue(queueText, "q.jsonl"),
        ResolveCli.DefaultDecidedAt,
        Some(a),
        llmPolicyOverride = true
      ),
      Left(ResolveEntry.UnfirewalledRefusal)
    )
    assertEquals(d.calls, 0)
    a.close()
  }

  test(
    "the production firewalled path makes 0 provider calls on HELD_OUT gold pairs (real split)"
  ) {
    val fw = AdjudicationFirewall.load().fold(e => fail(e), identity)
    val gold = read(
      TestSupport.root.resolve(HeldOutLlmEvaluation.FrozenConfig.bundled.toOption.get.queuePath)
    )
    val d = new RecordingDouble
    val cfg = ResolveEntry.adjudicationConfig(Vector.empty, "test-double/firewall")
    val a = BoundedAdjudicator.firewalled(cfg, d, new InMemoryAdjudicationCache, fw)
    assert(a.firewalled)
    val run = ResolveEntry
      .runInMemory(ResolveSource.Queue(gold, "q.jsonl"), ResolveCli.DefaultDecidedAt, Some(a), true)
      .fold(e => fail(e), identity)
    a.close()
    d.seen.foreach { (t, l, r) =>
      assert(!fw.refuses(ResolutionTask.valueOf(t), l, r), "a HELD_OUT pair reached the provider")
    }
    val m = ujson.read(run.output.manifestJson)
    assert(
      m("llm")("counts")("HELD_OUT_FIREWALL").num.toInt > 0,
      "vacuous: no HELD_OUT pair met the gate"
    )
  }

  test("no calibration or review command takes a provider; ReviewCli refuses the LLM command") {
    assert(!SplitV7Cli.Commands.contains(HeldOutLlmEvaluation.Command))
    val out = Files.createTempDirectory("er-held-out-llm-reviewcli")
    val (code, err) =
      withStderr(TestSupport.cli(Vector(HeldOutLlmEvaluation.Command, "--out-dir", out.toString)))
    assertEquals(code, 1, err)
    assert(err.contains(HeldOutLlmEvaluation.NoProviderRefusal), err)
    assertEquals(listing(out), Vector.empty[String])
    // only the evaluation entry and the LLM command build an adjudicator in the review package
    val dir = TestSupport.root.resolve(
      "modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/review"
    )
    val users = Using.resource(Files.list(dir))(
      _.iterator.asScala
        .filter(p => Files.readString(p).contains("BoundedAdjudicator"))
        .map(_.getFileName.toString)
        .toVector
        .sorted
    )
    assertEquals(users, Vector("HeldOutLlmEvaluation.scala", "SplitV7Cli.scala"))
    val gateUsers = Using.resource(Files.list(dir))(
      _.iterator.asScala
        .filter(p => Files.readString(p).contains("gateOf("))
        .map(_.getFileName.toString)
        .toVector
        .sorted
    )
    assertEquals(gateUsers, Vector("HeldOutLlmEvaluation.scala", "SplitV7Cli.scala"))
  }

  // ---- refusals before any provider call -------------------------------------------------------

  private def refused(
      root: Path,
      cfg: HeldOutLlmEvaluation.FrozenConfig,
      p: RecordingDouble => EvaluationProvider = provider,
      check: HeldOutLlmEvaluation.TrackedCheck = tracked
  ): String = {
    val out = Files.createTempDirectory("er-held-out-llm-refused").resolve("report")
    val d = new RecordingDouble
    val (code, err) = runLlm(root, out, p(d), cfg, check)
    assertEquals(code, 1, err)
    assertEquals(d.calls, 0, "a refused run must make no provider call")
    assertEquals(listing(out), Vector.empty[String], "a refused run writes no report")
    assert(!Files.exists(claimOf(root, cfg)), "a refused run must not consume the single run")
    err
  }

  test("refused without the evaluation approval record") {
    val cfg = testConfig()
    val err = refused(freshRoot(None), cfg)
    assert(err.contains("does not exist"), err)
  }

  test("refused when the record does not approve this config sha256, or approves another one") {
    val cfg = testConfig()
    assert(refused(freshRoot(Some("no approval line\n")), cfg).contains("approval line"))
    val other = "b" * 64
    assert(refused(freshRoot(Some(recordText(other))), cfg).contains(other))
    val both = recordText(cfg.sha256) + s"${HeldOutLlmEvaluation.ApprovalLinePrefix} $other\n"
    assert(refused(freshRoot(Some(both)), cfg).contains(other))
  }

  test("refused when the record is not tracked (or differs from HEAD)") {
    val cfg = testConfig()
    val err = refused(freshRoot(Some(recordText(cfg.sha256))), cfg, check = untracked)
    assert(err.contains("not tracked"), err)
  }

  test("refused when the record is not at the canonical path") {
    val cfg = testConfig()
    val root = freshRoot(Some(recordText(cfg.sha256)), "docs/agent-runs/phase-16/other.md")
    val out = Files.createTempDirectory("er-held-out-llm-path").resolve("report")
    val d = new RecordingDouble
    val a = args(root, out).updated(
      args(root, out).indexOf("--evaluation-approval-record") + 1,
      root.resolve("docs/agent-runs/phase-16/other.md").toString
    )
    val (code, err) = runLlm(root, out, provider(d), cfg, a = a)
    assertEquals(code, 1, err)
    assert(err.contains("canonical"), err)
    assertEquals(d.calls, 0)
  }

  test("refused when the provider is not the frozen model, prompt or timeout") {
    val cfg = testConfig()
    val root = freshRoot(Some(recordText(cfg.sha256)))
    assert(
      refused(root, cfg, d => EvaluationProvider(d, "other-model", TestPrompt, TestTimeout))
        .contains("model")
    )
    assert(
      refused(root, cfg, d => EvaluationProvider(d, TestModel, "other@x", TestTimeout))
        .contains("prompt")
    )
    assert(
      refused(root, cfg, d => EvaluationProvider(d, TestModel, TestPrompt, 1)).contains("timeout")
    )
    assert(
      refused(root, cfg, _ => EvaluationProvider(null, TestModel, TestPrompt, TestTimeout)).nonEmpty
    )
  }

  test("refused when the split, queue or held-out count is not the one the config freezes") {
    val r1 = testConfig(o => o("split")("manifestFileSha256") = "c" * 64)
    assert(refused(freshRoot(Some(recordText(r1.sha256))), r1).contains("split manifest"))
    val r2 = testConfig(o => o("queue")("sha256") = "d" * 64)
    assert(refused(freshRoot(Some(recordText(r2.sha256))), r2).contains("queue"))
    val r3 = testConfig(o => o("split")("heldOutPairs") = 1)
    assert(refused(freshRoot(Some(recordText(r3.sha256))), r3).contains("HELD_OUT"))
    val r4 = testConfig(o => o("adjudication")("maxCalls") = heldOutIds.size + 1)
    assert(refused(freshRoot(Some(recordText(r4.sha256))), r4).contains("maxCalls"))
  }

  test("refused when a policy is not the one the config freezes") {
    val cfg = testConfig(o => o("policies")("WORK")("accept") = 0.81)
    assert(refused(freshRoot(Some(recordText(cfg.sha256))), cfg).contains("policy"))
  }

  // ---- the single run --------------------------------------------------------------------------

  test(
    "the run sends only HELD_OUT pairs that the rules left UNRESOLVED, within the frozen bound"
  ) {
    val (root, out, d, cfg, _) = good
    assert(d.calls > 0, "vacuous: no HELD_OUT pair reached the model stage")
    assert(d.calls <= cfg.maxCalls)
    d.seen.foreach { (t, l, r) =>
      val id = pairOfKey(FirewallArtifact.endpointKey(ResolutionTask.valueOf(t), l, r))
      assert(heldOutIds.contains(id), s"a non-HELD_OUT pair was sent: $id")
    }
    assert(Files.isRegularFile(claimOf(root, cfg)))
    val names = listing(out)
    assert(names.contains(SplitV7Cli.ReportFile), names.toString)
    assert(names.contains(SplitV7Cli.ReportMarkdown), names.toString)
    val runId = goodReport("inputs")("runId").str
    assert(names.contains(s"run/$runId/manifest.json"), names.toString)
    assert(names.contains(s"run/$runId/adjudication/adjudications.jsonl"), names.toString)
    // every UNRESOLVED rule decision of a CALIBRATION pair is skipped by the gate, never sent
    val adj = read(out.resolve(s"run/$runId/adjudication/adjudications.jsonl")).linesIterator
      .filter(_.nonEmpty)
      .map(ujson.read(_))
      .toVector
    assert(adj.exists(_.obj.get("code").exists(_.str == HeldOutLlmEvaluation.GateCode)))
  }

  test("the report is /3, records the frozen inputs, and has an LLM row with its own outcomes") {
    val (root, _, d, cfg, _) = good
    val r = goodReport
    assertEquals(r("tool").str, HeldOutReport.PathsVersion)
    assertEquals(r("reportSchemaVersion").str, HeldOutReport.PathsSchemaVersion)
    val e = r("inputs")("llmEvaluation")
    assertEquals(e("tool").str, HeldOutLlmEvaluation.Version)
    assertEquals(e("configSha256").str, cfg.sha256)
    assertEquals(e("modelId").str, TestModel)
    assertEquals(e("promptVersion").str, TestPrompt)
    assertEquals(e("maxCalls").num.toInt, cfg.maxCalls)
    assertEquals(e("providerCalls").num.toInt, d.calls)
    assertEquals(e("evaluationApprovalRecordPath").str, HeldOutLlmEvaluation.ApprovalRecordPath)
    assertEquals(
      e("evaluationApprovalRecordSha256").str,
      sha(read(root.resolve(HeldOutLlmEvaluation.ApprovalRecordPath)))
    )
    assertEquals(e("claimSha256").str, sha(read(claimOf(root, cfg))))
    assert(e("synthetic").bool)
    // byPath: every path, per partition and task; the LLM row counts its own outcomes
    val held = r("byPath")("HELD_OUT")
    val outcomes =
      Task.values.toVector.map(t => held(t.toString)("LLM_ADJUDICATED")("adjudicationOutcomes"))
    def sum(k: String) = outcomes.map(o => o(k)("total").num.toInt).sum
    // the double was asked about every sent pair; pairs with an UNSURE or DISPUTED label are counted
    // apart and never scored
    val excluded = outcomes.map(_("sentExcludedUnsureOrDisputed").num.toInt).sum
    assertEquals(sum("sent") + excluded, d.calls)
    val kinds = Vector("accept", "reject", "abstain", "failedClosed")
    assertEquals(kinds.map(sum).sum, sum("sent"))
    kinds.foreach(k => assert(sum(k) > 0, s"no $k outcome: the double cycles through every kind"))
    // the decided LLM verdicts are the LLM_ADJUDICATED cell's decisions
    val llmCells = Task.values.toVector.map(t => held(t.toString)("LLM_ADJUDICATED"))
    assertEquals(
      llmCells.map(_("pairsWithDecision").num.toInt).sum,
      sum("accept") + sum("reject")
    )
    ResolutionPath.values.foreach(pa =>
      assert(held("RESEARCHER_IDENTITY").obj.contains(pa.toString))
    )
    assert(read(good._2.resolve(SplitV7Cli.ReportMarkdown)).contains("## Metrics by matching path"))
  }

  test("a second run is refused before any provider call (the claim)") {
    val (root, _, _, cfg, _) = good
    val out2 = Files.createTempDirectory("er-held-out-llm-second").resolve("report")
    val d = new RecordingDouble
    val (code, err) = runLlm(root, out2, provider(d), cfg)
    assertEquals(code, 1, err)
    assert(err.contains("already"), err)
    assertEquals(d.calls, 0)
    assertEquals(listing(out2), Vector.empty[String])
  }

  test("a pre-existing claim refuses the first run too") {
    val cfg = testConfig()
    val root = freshRoot(Some(recordText(cfg.sha256)))
    Files.createDirectories(claimOf(root, cfg).getParent)
    Files.writeString(claimOf(root, cfg), "{}\n")
    val out = Files.createTempDirectory("er-held-out-llm-claimed").resolve("report")
    val d = new RecordingDouble
    val (code, err) = runLlm(root, out, provider(d), cfg)
    assertEquals(code, 1, err)
    assert(err.contains("already"), err)
    assertEquals(d.calls, 0)
  }

  test("the frozen call bound holds: maxCalls 1 sends exactly one pair") {
    val cfg = testConfig(o => o("adjudication")("maxCalls") = 1)
    val root = freshRoot(Some(recordText(cfg.sha256)))
    val out = Files.createTempDirectory("er-held-out-llm-bound").resolve("report")
    val d = new RecordingDouble
    val (code, err) = runLlm(root, out, provider(d), cfg)
    assertEquals(code, 0, err)
    assertEquals(d.calls, 1)
    val r = ujson.read(read(out.resolve(SplitV7Cli.ReportFile)))
    val counts = r("inputs")("llmEvaluation")("adjudicationCounts")
    // the unbounded run sent more than one pair, so the bounded one records the exhausted budget
    assert(good._3.calls > 1, "vacuous: the fixture has a single eligible pair")
    assert(counts("LLM_CALL_BUDGET_EXHAUSTED").num.toInt >= 1, counts.toString)
    assertEquals(r("inputs")("llmEvaluation")("providerCalls").num.toInt, 1)
  }

  // ---- the report format ------------------------------------------------------------------------

  test("heldOutErrors lists every HELD_OUT false match, false non-match and missed match") {
    // from the shared TEST-ONLY run: recount the errors from the report's own HELD_OUT confusion
    val r = goodReport
    val errs = r("heldOutErrors")
    def listed(k: String) = errs(k).arr.toVector
    def cells(k: String) =
      Task.values.toVector
        .map(t => r("results")("HELD_OUT")(t.toString)("confusion")(k).num.toInt)
        .sum
    assertEquals(listed("falseMatches").size, cells("fp"))
    assertEquals(listed("falseNonMatches").size, cells("fn"))
    assertEquals(listed("missedMatches").size, cells("unresolvedMatch") + cells("conflictMatch"))
    assert(listed("falseMatches").size + listed("falseNonMatches").size > 0, "vacuous: no error")
    val all = listed("falseMatches") ++ listed("falseNonMatches") ++ listed("missedMatches")
    all.foreach { e =>
      assert(heldOutIds.contains(e("pairId").str), "only HELD_OUT pairs are listed")
      Vector("task", "gold", "outcome", "path", "decisionId", "evidence", "rulesFired", "leakFree")
        .foreach(k => assert(e.obj.contains(k), s"missing $k"))
      assert(e("evidence").arr.forall(x => x.obj.contains("feature") && x.obj.contains("status")))
    }
    listed("falseMatches").foreach(e =>
      assertEquals((e("gold").str, e("outcome").str), ("NON_MATCH", "ACCEPTED"))
    )
    listed("falseNonMatches").foreach(e =>
      assertEquals((e("gold").str, e("outcome").str), ("MATCH", "REJECTED"))
    )
    assertEquals(all.map(_("pairId").str).distinct.size, all.size)
    assert(read(good._2.resolve(SplitV7Cli.ReportMarkdown)).contains("## HELD_OUT errors"))
  }

  test("buildWithPaths: byPath cells and LLM outcomes from rows; build (/2) is unchanged") {
    import HeldOutReport.Row
    val rows = Vector(
      Row(
        "p1",
        Task.RESEARCHER_IDENTITY,
        Split.HELD_OUT,
        LabelValue.MATCH,
        Some(MatchOutcome.ACCEPTED),
        true,
        path = Some(ResolutionPath.LLM_ADJUDICATED),
        llm = Some("accept")
      ),
      Row(
        "p2",
        Task.RESEARCHER_IDENTITY,
        Split.HELD_OUT,
        LabelValue.NON_MATCH,
        Some(MatchOutcome.UNRESOLVED),
        true,
        path = Some(ResolutionPath.PROBABILISTIC),
        llm = Some("abstain")
      ),
      Row(
        "p3",
        Task.RESEARCHER_IDENTITY,
        Split.HELD_OUT,
        LabelValue.MATCH,
        Some(MatchOutcome.UNRESOLVED),
        true,
        path = Some(ResolutionPath.PROBABILISTIC),
        llm = Some("FAILED_CLOSED:LLM_MALFORMED")
      ),
      Row(
        "p4",
        Task.RESEARCHER_IDENTITY,
        Split.HELD_OUT,
        LabelValue.MATCH,
        Some(MatchOutcome.ACCEPTED),
        true,
        path = Some(ResolutionPath.DETERMINISTIC_BIBLIOGRAPHIC)
      ),
      Row(
        "p5",
        Task.RESEARCHER_IDENTITY,
        Split.HELD_OUT,
        LabelValue.NON_MATCH,
        Some(MatchOutcome.UNRESOLVED),
        true,
        path = Some(ResolutionPath.PROBABILISTIC),
        llm = Some("SKIPPED:LLM_CALL_BUDGET_EXHAUSTED")
      )
    )
    val in = ujson.Obj("x" -> "y")
    val v2 = HeldOutReport.build(rows, None, in)
    assertEquals(v2("tool").str, HeldOutReport.Version)
    assert(!v2.obj.contains("byPath"))
    val v3 = HeldOutReport.buildWithPaths(rows, None, in)
    assertEquals(v3("tool").str, HeldOutReport.PathsVersion)
    val ri = v3("byPath")("HELD_OUT")("RESEARCHER_IDENTITY")
    assertEquals(ri("LLM_ADJUDICATED")("confusion")("tp").num.toInt, 1)
    assertEquals(ri("DETERMINISTIC_BIBLIOGRAPHIC")("confusion")("tp").num.toInt, 1)
    assertEquals(ri("PROBABILISTIC")("confusion")("unresolvedMatch").num.toInt, 1)
    val o = ri("LLM_ADJUDICATED")("adjudicationOutcomes")
    assertEquals(o("sent")("total").num.toInt, 3)
    assertEquals(o("accept")("MATCH").num.toInt, 1)
    assertEquals(o("abstain")("NON_MATCH").num.toInt, 1)
    assertEquals(o("failedClosed")("MATCH").num.toInt, 1)
    assertEquals(o("failedClosed")("byCode")("LLM_MALFORMED").num.toInt, 1)
    assertEquals(o("skipped")("byCode")("LLM_CALL_BUDGET_EXHAUSTED").num.toInt, 1)
    // the shared sections are those of /2
    assertEquals(v3("results"), v2("results"))
    assertEquals(v3("limitations"), v2("limitations"))
    assert(HeldOutReport.markdown(v3).contains("## LLM adjudication outcomes"))
    assert(!HeldOutReport.markdown(v2).contains("## Metrics by matching path"))
  }

  // ---- the production git check -----------------------------------------------------------------

  private def git(dir: Path, a: String*): Int = {
    val pb = new ProcessBuilder((Vector("git", "-C", dir.toString) ++ a).asJava)
    pb.redirectErrorStream(true)
    pb.redirectOutput(ProcessBuilder.Redirect.DISCARD)
    val p = pb.start()
    p.waitFor()
  }

  private def gitAvailable: Boolean =
    scala.util.Try(git(Paths.get("."), "--version") == 0).getOrElse(false)

  test("gitTracked: a committed unmodified file passes; untracked or modified is refused") {
    assume(gitAvailable, "git is not on the PATH")
    val r = Files.createTempDirectory("er-held-out-llm-git")
    assertEquals(git(r, "init", "-q"), 0)
    val rel = "docs/record.md"
    Files.createDirectories(r.resolve("docs"))
    Files.writeString(r.resolve(rel), "TEST-ONLY\n")
    val check = HeldOutLlmEvaluation.gitTracked
    assert(check(r, rel).left.exists(_.contains("not tracked")), check(r, rel).toString)
    assertEquals(git(r, "add", rel), 0)
    assertEquals(
      git(
        r,
        "-c",
        "user.name=test",
        "-c",
        "user.email=test@example.invalid",
        "-c",
        "commit.gpgsign=false",
        "commit",
        "-q",
        "-m",
        "TEST-ONLY"
      ),
      0
    )
    assertEquals(check(r, rel), Right(()))
    Files.writeString(r.resolve(rel), "TEST-ONLY changed\n")
    assert(check(r, rel).left.exists(_.contains("HEAD")), check(r, rel).toString)
  }

  // ---- repair round 1 (P16-WO-01b review A) ----------------------------------------------------

  private def commit(r: Path): Int =
    git(
      r,
      "-c",
      "user.name=test",
      "-c",
      "user.email=test@example.invalid",
      "-c",
      "commit.gpgsign=false",
      "commit",
      "-q",
      "-m",
      "TEST-ONLY"
    )

  test("F6: a staged but uncommitted record is refused (not in HEAD)") {
    assume(gitAvailable, "git is not on the PATH")
    val r = Files.createTempDirectory("er-held-out-llm-git-staged")
    assertEquals(git(r, "init", "-q"), 0)
    Files.writeString(r.resolve("other.md"), "TEST-ONLY\n")
    assertEquals(git(r, "add", "other.md"), 0)
    assertEquals(commit(r), 0)
    val rel = "docs/record.md"
    Files.createDirectories(r.resolve("docs"))
    Files.writeString(r.resolve(rel), "TEST-ONLY\n")
    assertEquals(git(r, "add", rel), 0)
    val res = HeldOutLlmEvaluation.gitTracked(r, rel)
    assert(res.left.exists(_.contains("not committed")), res.toString)
    // the claim probe: an untracked path is false, a committed one true
    assertEquals(HeldOutLlmEvaluation.gitClaimTracked(r, "docs/none.json"), Right(false))
    assertEquals(HeldOutLlmEvaluation.gitClaimTracked(r, "other.md"), Right(true))
  }

  test(
    "F2: precheck passes every pre-claim check without a provider, and refuses what the run refuses"
  ) {
    val cfg = testConfig()
    val root = freshRoot(Some(recordText(cfg.sha256)))
    val out = Files.createTempDirectory("er-held-out-llm-pre").resolve("report")
    assertEquals(precheck(root, out, cfg), Right(()))
    assertEquals(listing(out), Vector.empty[String], "precheck writes nothing")
    assert(!Files.exists(claimOf(root, cfg)), "precheck never claims")
    // each refusal of the run is a precheck refusal, before any client exists
    assert(precheck(freshRoot(None), out, cfg).left.exists(_.contains("does not exist")))
    assert(precheck(freshRoot(Some(recordText("b" * 64))), out, cfg).isLeft)
    assert(precheck(root, out, cfg, check = untracked).left.exists(_.contains("not tracked")))
    val r3 = testConfig(o => o("split")("heldOutPairs") = 1)
    assert(
      precheck(freshRoot(Some(recordText(r3.sha256))), out, r3).left.exists(_.contains("HELD_OUT"))
    )
    val rp = testConfig(o => o("policies")("WORK")("accept") = 0.81)
    assert(
      precheck(freshRoot(Some(recordText(rp.sha256))), out, rp).left.exists(_.contains("policy"))
    )
    // an existing claim and an occupied out-dir
    val claimed = freshRoot(Some(recordText(cfg.sha256)))
    Files.createDirectories(claimOf(claimed, cfg).getParent)
    Files.writeString(claimOf(claimed, cfg), "{}\n")
    assert(precheck(claimed, out, cfg).left.exists(_.contains("already")))
    val busy = Files.createTempDirectory("er-held-out-llm-busy")
    Files.writeString(busy.resolve(SplitV7Cli.ReportFile), "{}")
    assert(precheck(root, busy, cfg).left.exists(_.contains("--out-dir")))
    // usage: a missing flag
    assert(
      SplitV7Cli
        .precheckHeldOutLlmForTests(
          Vector("--queue", "x"),
          TestSupport.AllowTestOnly,
          root,
          cfg,
          tracked,
          (_, _) => Right(false)
        )
        .left
        .exists(_.contains("missing"))
    )
    // the production precheck exists and refuses without the human's record (no provider, no key)
    assert(HeldOutLlmEvaluation.precheck(Vector.empty).isLeft)
  }

  test("F4: a claim path tracked in HEAD refuses the run before any call") {
    val cfg = testConfig()
    val root = freshRoot(Some(recordText(cfg.sha256)))
    val out = Files.createTempDirectory("er-held-out-llm-claim-tracked").resolve("report")
    val d = new RecordingDouble
    val (code, err) =
      runLlm(root, out, provider(d), cfg, claimTracked = (_, rel) => Right(rel == cfg.claimPath))
    assertEquals(code, 1, err)
    assert(err.contains("tracked"), err)
    assertEquals(d.calls, 0)
    assert(!Files.exists(claimOf(root, cfg)))
    // a probe that fails refuses too (fail closed)
    val (c2, e2) = runLlm(root, out, provider(d), cfg, claimTracked = (_, _) => Left("git failed"))
    assertEquals(c2, 1, e2)
    assertEquals(d.calls, 0)
  }

  test("F4: plain evaluate-held-out refuses while the claim exists") {
    val (root, _, _, cfg, _) = good
    assertEquals(cfg.claimPath, HeldOutLlmEvaluation.ClaimPath)
    val out = Files.createTempDirectory("er-held-out-llm-plain").resolve("report")
    val a = V7TestFixtures
      .heldOutArgs(full, V7TestFixtures.runDir, out)
      .map(x =>
        if (x == full.approval.toString) root.resolve(StratifiedSplit.ApprovalRecordPath).toString
        else x
      )
    val (code, err) = withStderr(V7TestFixtures.v7(a, root))
    assertEquals(code, 1, err)
    assert(err.contains("claim"), err)
    assertEquals(listing(out), Vector.empty[String])
  }

  test("F3: a failure after the claim keeps the run files and the claim, labelled as failed") {
    val cfg = testConfig()
    val root = freshRoot(Some(recordText(cfg.sha256)))
    val out = Files.createTempDirectory("er-held-out-llm-fail").resolve("report")
    // a double that, during the run, puts a file where the report goes: the report write fails
    final class Saboteur extends Adjudicator {
      val inner = new RecordingDouble
      def complete(prompt: String): Either[String, String] = {
        if (!Files.exists(out.resolve(SplitV7Cli.ReportFile))) {
          Files.createDirectories(out)
          Files.writeString(out.resolve(SplitV7Cli.ReportFile), "{}")
        }
        inner.complete(prompt)
      }
      override def describe: String = "TEST_DOUBLE:saboteur"
    }
    val d = new Saboteur
    val (code, err) = runLlm(root, out, provider(d), cfg)
    assertEquals(code, 1, err)
    assert(d.inner.calls > 0)
    assert(err.contains("after the claim"), err)
    assert(Files.isRegularFile(claimOf(root, cfg)), "the claim stays")
    val names = listing(out)
    val adjFile =
      names.find(n => n.startsWith("run/") && n.endsWith("adjudication/adjudications.jsonl"))
    assert(adjFile.nonEmpty, s"the paid verdicts were lost: $names")
    assert(names.exists(n => n.startsWith("run/") && n.contains("/decisions/")), names.toString)
    val verdicts = read(out.resolve(adjFile.get)).linesIterator
      .filter(_.nonEmpty)
      .map(ujson.read(_))
      .count(a => a("result").str != "SKIPPED")
    assertEquals(verdicts, d.inner.calls)
    // labelled as failed, in the out-dir and beside the claim
    val f = ujson.read(read(out.resolve(HeldOutLlmEvaluation.FailureFile)))
    assertEquals(f("status").str, "FAILED")
    assertEquals(f("providerCalls").num.toInt, d.inner.calls)
    assert(f("runFilesWritten").bool)
    assertEquals(f("claimSha256").str, sha(read(claimOf(root, cfg))))
    val beside = root.resolve(HeldOutLlmEvaluation.failedClaimPath(cfg.claimPath))
    assertEquals(ujson.read(read(beside))("status").str, "FAILED")
    // N2: no absolute path (root, out-dir, home) in stderr or in the failure records
    val absolutes = Vector(
      root.toString,
      root.toRealPath().toString,
      out.toAbsolutePath.toString,
      out.getParent.toRealPath().toString,
      System.getProperty("user.home")
    )
    for (text <- Vector(err, read(out.resolve(HeldOutLlmEvaluation.FailureFile)), read(beside)))
      absolutes.foreach(a => assert(!text.contains(a), s"an absolute path ($a) is in: $text"))
    assert(err.contains(s"--out-dir/${HeldOutLlmEvaluation.FailureFile}"), err)
    assert(err.contains(HeldOutLlmEvaluation.failedClaimPath(cfg.claimPath)), err)
    // and a later attempt is still refused by the claim
    val d2 = new RecordingDouble
    val (c2, e2) = runLlm(
      root,
      Files.createTempDirectory("er-held-out-llm-fail2").resolve("r"),
      provider(d2),
      cfg
    )
    assertEquals(c2, 1, e2)
    assertEquals(d2.calls, 0)
  }

  test("F6: the report records sent + sentExcludedUnsureOrDisputed == providerCalls") {
    val e = goodReport("inputs")("llmEvaluation")
    val c = goodReport("llmConsistency")
    assertEquals(c("providerCalls").num.toInt, e("providerCalls").num.toInt)
    assertEquals(c("sentPlusExcluded").num.toInt, good._3.calls)
    assert(c("consistent").bool)
    // a mismatch is reported, not hidden
    val bad = HeldOutLlmEvaluation.consistency(goodReport, good._3.calls + 1)
    assert(!bad("consistent").bool)
  }

  // ---- repair round 2 (review A re-review) -----------------------------------------------------

  test("N1: a committed claim removed from the index (git rm) is still tracked in HEAD") {
    assume(gitAvailable, "git is not on the PATH")
    val r = Files.createTempDirectory("er-held-out-llm-git-rm")
    assertEquals(git(r, "init", "-q"), 0)
    val rel = "docs/claim.json"
    Files.createDirectories(r.resolve("docs"))
    Files.writeString(r.resolve(rel), "{}\n")
    assertEquals(git(r, "add", rel), 0)
    assertEquals(commit(r), 0)
    assertEquals(HeldOutLlmEvaluation.gitClaimTracked(r, rel), Right(true))
    // a staged deletion: gone from the index and the working tree, still in HEAD
    assertEquals(git(r, "rm", "-q", rel), 0)
    assert(!Files.exists(r.resolve(rel)))
    assertEquals(HeldOutLlmEvaluation.gitClaimTracked(r, rel), Right(true))
    // removed from the index only (the file stays, untracked)
    val rel2 = "docs/claim2.json"
    Files.createDirectories(r.resolve("docs")) // git rm removed the emptied directory
    Files.writeString(r.resolve(rel2), "{}\n")
    assertEquals(git(r, "add", rel2), 0)
    assertEquals(commit(r), 0)
    assertEquals(git(r, "rm", "-q", "--cached", rel2), 0)
    assertEquals(HeldOutLlmEvaluation.gitClaimTracked(r, rel2), Right(true))
    // never committed: not tracked
    assertEquals(HeldOutLlmEvaluation.gitClaimTracked(r, "docs/never.json"), Right(false))
  }

  test("N1: plain evaluate-held-out refuses when the claim path is tracked in HEAD (file absent)") {
    val root = freshRoot(None)
    val out = Files.createTempDirectory("er-held-out-llm-plain-head").resolve("report")
    val a = V7TestFixtures
      .heldOutArgs(full, V7TestFixtures.runDir, out)
      .map(x =>
        if (x == full.approval.toString) root.resolve(StratifiedSplit.ApprovalRecordPath).toString
        else x
      )
    val (code, err) = withStderr(
      SplitV7Cli.runForTests(
        a.head,
        a.drop(1),
        TestSupport.AllowTestOnly,
        root,
        claimTracked = (_, rel) => Right(rel == HeldOutLlmEvaluation.ClaimPath)
      )
    )
    assertEquals(code, 1, err)
    assert(err.contains("tracked"), err)
    assertEquals(listing(out), Vector.empty[String])
    // a probe that fails refuses too (fail closed)
    val (c2, e2) = withStderr(
      SplitV7Cli.runForTests(
        a.head,
        a.drop(1),
        TestSupport.AllowTestOnly,
        root,
        claimTracked = (_, _) => Left("git failed")
      )
    )
    assertEquals(c2, 1, e2)
    // and without a claim the same command runs (the probe is the only difference)
    val (c3, e3) =
      withStderr(SplitV7Cli.runForTests(a.head, a.drop(1), TestSupport.AllowTestOnly, root))
    assertEquals(c3, 0, e3)
  }
}
