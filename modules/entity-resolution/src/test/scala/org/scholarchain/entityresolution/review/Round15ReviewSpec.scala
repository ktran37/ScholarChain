package org.scholarchain.entityresolution.review

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import java.time.Instant

import org.scholarchain.entityresolution.run.ResolveCli

import TestSupport.root
import V7TestFixtures.{
  full,
  fullOutput,
  fullVerified,
  heldOut,
  libEvaluate,
  rehash,
  reportOf,
  runDir,
  withStderr
}

/** P5-WO-09 round 15, items 3 and 4 (module tests): the gate predicate, strict command lines,
  * `freeze-split` against the batch's queue hash, wrong-typed fields of a re-hashed split manifest,
  * and a supplied batch manifest that binds another queue. P13B-A3a (human decision D-C (b)): the
  * evaluation side runs on the `/7` path (`evaluate-held-out`, and the library where the retired
  * `evaluate` command had the rule); the `/6` `freeze-split` tests stay (history). TEST-ONLY
  * synthetic labels in temporary directories.
  */
class Round15ReviewSpec extends munit.FunSuite {
  // P13B-A3a: the first test of a JVM builds the shared TEST-ONLY /7 fixtures (dry runs, freezes
  // and a resolver run), which can take longer than the 30 s default
  override val munitTimeout = scala.concurrent.duration.Duration(300, "s")

  // P5-WO-ADOPT-RULE2: the batch manifest binds the rule-1 queue it was frozen from, which is kept
  // byte for byte under review-queue-rule1/. The /6 freeze-split batch tests run on that queue.
  private val queuePath =
    root.resolve("modules/entity-resolution/review-queue-rule1/review-queue.jsonl")
  private val batchPath = root.resolve("modules/entity-resolution/review-queue/batch-manifest.json")
  private lazy val queueText = Files.readString(queuePath)
  private lazy val queue = QueueIO.read(queueText).toOption.get

  private def read(p: Path) = Files.readString(p, StandardCharsets.UTF_8)
  private def sha(text: String) = SourceRecords.sha256(text.getBytes(StandardCharsets.UTF_8))

  private lazy val dir = Files.createTempDirectory("er-r15")
  private lazy val labels: Path = {
    val p = dir.resolve("TEST-ONLY-labels.csv")
    Files.writeString(p, TestOnlySyntheticLabels.csv(queue))
    p
  }

  // ---- the gate predicate ---------------------------------------------------------------------

  test("passesGate: VALID passes; INVALID, missing status, heldOutValid=false and reasons fail") {
    val valid = ujson.read("""{"status":"VALID","heldOutValid":true,"invalidReasons":[]}""")
    assert(EvaluationTool.passesGate(valid))
    val noRunDir = ujson.read("""{"status":"VALID"}""")
    assert(!EvaluationTool.passesGate(noRunDir)) // P5-WO-17: absent heldOutValid fails closed
    for (
      bad <- Seq(
        """{"status":"INVALID","heldOutValid":false,"invalidReasons":["x"]}""",
        """{"status":"INVALID"}""",
        """{"heldOutValid":true}""",
        """{}""",
        """{"status":"VALID","heldOutValid":false}""",
        """{"status":"VALID","heldOutValid":true,"invalidReasons":["x"]}""",
        """{"status":"valid"}""",
        """{"status":true}""",
        """[]""",
        """"VALID""""
      )
    ) assert(!EvaluationTool.passesGate(ujson.read(bad)), bad)
  }

  test("passesGate on real output: the valid report passes, an INVALID one never does") {
    assert(EvaluationTool.passesGate(reportOf(fullOutput)))
    // a policy hash that is not the bundled one makes the binding invalid
    val bad = full.dir.resolve("r15-gate-run")
    V7TestFixtures.copyDir(runDir, bad)
    val m = ujson.read(read(bad.resolve("manifest.json")))
    for ((_, p) <- m("policies").obj) p("hash") = "sha256:" + "d" * 64
    Files.writeString(bad.resolve("manifest.json"), ujson.write(m, indent = 2) + "\n")
    val o = libEvaluate(full, fullVerified, bad).fold(e => fail(e), identity)
    val r = ujson.read(o.files(EvaluationTool.InvalidReportFile))
    assert(!EvaluationTool.passesGate(r))
    assert(r("invalidReasons").arr.exists(_.str.contains("bundled")), r("invalidReasons").toString)
    assertEquals(r("policyCalibration")("WORK")("policyHashMatchesBundled").bool, false)
    // the /7 command refuses the same run, writing nothing
    val out = full.dir.resolve("r15-gate-bad")
    val (code, err) = heldOut(full, bad, out)
    assertEquals(code, 1, err)
    assert(err.contains("bundled"), err)
    assert(!Files.exists(out))
  }

  // ---- strict command lines ---------------------------------------------------------------------

  test("a valueless flag is a usage error (exit 2) in every command line, and writes nothing") {
    val q = queuePath.toString
    val out = dir.resolve("never")
    // evaluate-held-out (the /7 evaluation command; the retired evaluate exits 1 for every call,
    // SplitV7CliSpec "every invocation of the retired commands is exit 1")
    val heldOutCases: Seq[(String, Vector[String])] = Seq(
      "evaluate-held-out last flag" -> Vector("evaluate-held-out", "--queue", q, "--labels"),
      "evaluate-held-out flag followed by flag" -> Vector(
        "evaluate-held-out",
        "--queue",
        "--labels",
        labels.toString
      ),
      "evaluate-held-out unknown" -> Vector("evaluate-held-out", "--queue", q, "--frobnicate", "1"),
      "evaluate-held-out positional" -> Vector("evaluate-held-out", "stray")
    )
    for ((name, a) <- heldOutCases) {
      val (code, err) = withStderr(TestSupport.cli(a))
      assertEquals(code, 2, s"$name: $err")
      assert(err.contains("usage error"), s"$name: $err")
    }
    val review: Seq[(String, Vector[String])] = Seq(
      "freeze-split valueless --labels" -> Vector(
        "freeze-split",
        "--queue",
        q,
        "--labels",
        "--out",
        out.toString
      ),
      "freeze-split valueless --out at end" -> Vector(
        "freeze-split",
        "--queue",
        q,
        "--labels",
        labels.toString,
        "--out"
      ),
      "freeze-split valueless --batch-manifest" -> Vector(
        "freeze-split",
        "--queue",
        q,
        "--labels",
        labels.toString,
        "--out",
        out.toString,
        "--batch-manifest"
      ),
      "validate-labels valueless" -> Vector("validate-labels", "--queue", q, "--labels"),
      "check-split valueless" -> Vector(
        "check-split",
        "--queue",
        q,
        "--labels",
        labels.toString,
        "--manifest"
      ),
      "freeze-batch valueless --size" -> Vector(
        "freeze-batch",
        "--queue",
        q,
        "--out-dir",
        out.toString,
        "--size"
      ),
      "queue valueless --out-dir" -> Vector("queue", "--out-dir"),
      "unknown flag" -> Vector("freeze-split", "--bogus", "1"),
      "freeze-split-v7 valueless" -> Vector("freeze-split-v7", "--queue", q, "--labels"),
      "check-split-v7 valueless" -> Vector("check-split-v7", "--queue")
    )
    for ((name, a) <- review) {
      val (code, err) = withStderr(TestSupport.cli(a))
      assertEquals(code, 2, s"$name: $err")
      assert(err.contains("usage error") || err.contains("needs a value"), s"$name: $err")
    }
    assert(!Files.exists(out), "no output directory or file may be created by a rejected command")
    val resolve = Seq(
      Array("--queue", "--out-dir", out.toString),
      Array("--repo-root"),
      Array("--decided-at", "--adjudicator", "none")
    )
    for (a <- resolve) {
      val (code, err) = withStderr(ResolveCli.exec(a))
      assertEquals(code, 2, a.toList.toString)
      assert(err.contains("needs a value"), err)
    }
    assert(!Files.exists(out))
  }

  // P13B-A3a: no /7 command has a boolean flag (the only one, --allow-invalid-held-out, went with
  // the retired evaluate); the shared parser keeps the rule for the commands that still have one
  // (queue, freeze-batch)
  test("a boolean flag takes no value and does not swallow the next flag") {
    assertEquals(
      CliArgs.parse(Vector("--flag", "--value", "x"), Set("--value"), Set("--flag")),
      Right(Map("--flag" -> "true", "--value" -> "x"))
    )
    assertEquals(
      CliArgs.parse(Vector("--value", "x", "--flag"), Set("--value"), Set("--flag")),
      Right(Map("--flag" -> "true", "--value" -> "x"))
    )
    assert(CliArgs.parse(Vector("--flag", "y"), Set.empty, Set("--flag")).isLeft)
  }

  // ---- freeze-split against the batch's queue -------------------------------------------------

  test("freeze-split refuses a batch manifest that binds another queue; the matching one is fine") {
    val j = ujson.read(read(batchPath))
    assertEquals(
      j("queueSha256").str,
      sha(queueText),
      "fixture: the committed batch binds the queue"
    )
    j("queueSha256") = "sha256:" + "e" * 64
    val wrong = dir.resolve("batch-other-queue.json")
    Files.writeString(wrong, ujson.write(j, indent = 2) + "\n")
    val out = dir.resolve("split-wrong-batch.json")
    val (code, err) = withStderr(
      TestSupport.cli(
        Vector(
          "freeze-split",
          "--queue",
          queuePath.toString,
          "--labels",
          labels.toString,
          "--batch-manifest",
          wrong.toString,
          "--out",
          out.toString
        )
      )
    )
    assertEquals(code, 2, err)
    assert(err.contains("binds queue sha256"), err)
    assert(!Files.exists(out), "nothing may be written")
    val ok = dir.resolve("split-right-batch.json")
    assertEquals(
      TestSupport.cli(
        Vector(
          "freeze-split",
          "--queue",
          queuePath.toString,
          "--labels",
          labels.toString,
          "--batch-manifest",
          batchPath.toString,
          "--out",
          ok.toString
        )
      ),
      0
    )
  }

  // ---- wrong-typed fields of a re-hashed split manifest -------------------------------------------

  /** The frozen /7 manifest of [[full]] with `f` applied and the manifest hash recomputed, so only
    * the wrong value (not the hash) can be the problem.
    */
  private def rehashed(name: String)(f: ujson.Obj => Unit): Path = {
    val m = ujson.read(read(full.frozen)).asInstanceOf[ujson.Obj]
    f(m)
    val p = full.dir.resolve(name)
    Files.writeString(p, StratifiedSplit.render(rehash(m)))
    p
  }

  test(
    "a non-string batchManifestSha256 / splitVersion / task in a re-hashed /7 split is a clean refusal"
  ) {
    val cases: Seq[(String, ujson.Obj => Unit, String)] = Seq(
      ("batch-number", o => o("batchManifestSha256") = 5, "batchManifestSha256"),
      ("batch-null", o => o("batchManifestSha256") = ujson.Null, "batchManifestSha256"),
      ("version-number", o => o("splitVersion") = 3, "splitVersion"),
      ("version-missing", o => { o.value.remove("splitVersion"); () }, "splitVersion"),
      (
        "task-bogus",
        o => o("assignments").arr.head.obj("task") = "NO_SUCH_TASK",
        "unreadable"
      )
    )
    for ((name, f, needle) <- cases) {
      val p = rehashed(s"r15-split-$name.json")(f)
      val out = full.dir.resolve(s"r15-out-$name")
      val (code, err) = heldOut(full.copy(frozen = p), runDir, out)
      assertEquals(code, 1, s"$name: $err")
      assert(err.contains(needle), s"$name: $err")
      assert(!Files.exists(out), name)
      // the library cannot be given such a manifest: it takes only a VerifiedSplit
      assert(
        StratifiedSplit.structureProblems(ujson.read(read(p))).nonEmpty || name.startsWith("batch")
      )
    }
  }

  // ---- a supplied batch manifest that binds another queue ------------------------------------------

  test(
    "suppliedBatchQueueMatchesQueue=false makes the binding INVALID; the report names it (library)"
  ) {
    val j = ujson.read(read(batchPath))
    j("queueSha256") = "sha256:" + "e" * 64
    val wrongText = ujson.write(j, indent = 2) + "\n"
    // THE queue rule (one implementation)
    val b = BatchBinding.parse(wrongText).fold(e => fail(e), identity)
    val ps = BatchBinding.problems(b, Some(b.sha256), sha(read(full.queue)))
    assert(ps.exists(_.contains("binds queue sha256")), ps.toString)
    // the report of a split that records this batch (possible only with a tool that did not
    // compare the queue): a /7 manifest records no batch, so the recorded field is put on the
    // library Inputs directly to reach the report's batch section
    val in = EvaluationTool
      .prepare(
        read(full.queue),
        read(full.labels),
        fullVerified,
        V7TestFixtures.runFilesOf(runDir),
        Instant.now(),
        TestSupport.AllowTestOnly,
        Some(wrongText)
      )
      .fold(e => fail(e), identity)
    val m = ujson.read(ujson.write(in.splitManifest))
    m("batchManifestSha256") = b.sha256
    val o = EvaluationTool.evaluate(in.copy(splitManifest = m))
    assert(!o.valid)
    val r = ujson.read(o.files(EvaluationTool.InvalidReportFile))
    assertEquals(r("batchBinding")("suppliedBatchQueueMatchesQueue").bool, false)
    assertEquals(r("batchBinding")("suppliedBatchManifestMatches").bool, true)
    assert(r("invalidReasons").arr.exists(_.str.contains("binds queue sha256")))
  }
}
