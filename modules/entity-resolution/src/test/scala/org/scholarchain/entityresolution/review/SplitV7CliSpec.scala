package org.scholarchain.entityresolution.review

import java.nio.file.{Files, Path}

import V7TestFixtures.*

/** P13B-A1 D1, D2 and D4 through the command line: the dry run, its verification, the freeze step,
  * and the refusal of a DRY_RUN manifest by every held-out metric command. Every label file is a
  * TEST-ONLY synthetic fixture in a temporary directory; nothing is written under the repository.
  */
class SplitV7CliSpec extends munit.FunSuite {
  // P13B-A3a: the first test of a JVM builds the shared TEST-ONLY /7 fixtures (dry runs, freezes
  // and a resolver run), which can take longer than the 30 s default
  override val munitTimeout = scala.concurrent.duration.Duration(300, "s")

  private def s = setup

  test("dry-run-split-v7 writes a DRY_RUN manifest and a Markdown report beside it") {
    val m = ujson.read(read(s.dryRun))
    assertEquals(m("status").str, "DRY_RUN")
    assertEquals(m("splitVersion").str, StratifiedSplit.Version)
    assertEquals(m("inputs")("labels")("sha256").str, sha(read(s.labels)))
    assertEquals(m("inputs")("rule2Labels")("sha256").str, sha(read(s.rule2)))
    assertEquals(m("inputs")("queue")("sha256").str, sha(read(queuePath)))
    assertEquals(
      m("inputs")("queue")("path").str,
      "modules/entity-resolution/review-queue/review-queue.jsonl"
    )
    m("strata").arr.foreach(x => assert(x("withinTolerance").bool, x.toString))
    val md = read(s.dryRunReport)
    for (
      h <- Seq(
        "## Strata",
        "## Per task and partition",
        "## Shared entities and works",
        "## Leak-free subset",
        "## Trade-off"
      )
    )
      assert(md.contains(h), h)
    assert(md.contains(m("manifestSha256").str))
    assert(md.contains("The giant component had to be divided"))
    assert(!md.toLowerCase.contains("precision"), "the dry-run report carries no metric")
  }

  test("the same command into another directory gives byte-identical files") {
    val other = Files.createTempDirectory("er-v7-again").resolve("split-manifest-v7-dry-run.json")
    assertEquals(
      TestSupport.cli(Vector("dry-run-split-v7") ++ args(s, "--out" -> other.toString)),
      0
    )
    assertEquals(read(other), read(s.dryRun))
    assertEquals(read(other.resolveSibling("split-manifest-v7-dry-run.md")), read(s.dryRunReport))
    // an identical rerun into the same place is accepted; a different existing file is not
    assertEquals(
      TestSupport.cli(Vector("dry-run-split-v7") ++ args(s, "--out" -> other.toString)),
      0
    )
    Files.writeString(other, "{}")
    val (code, err) =
      withStderr(TestSupport.cli(Vector("dry-run-split-v7") ++ args(s, "--out" -> other.toString)))
    assertEquals(code, 1, err)
    assertEquals(read(other), "{}")
  }

  test("check-split-v7 verifies the dry run and refuses a re-hashed tamper") {
    assertEquals(
      TestSupport.cli(Vector("check-split-v7") ++ args(s, "--manifest" -> s.dryRun.toString)),
      0
    )
    val m = ujson.read(read(s.dryRun))
    m("sharedGroupKeys") = ujson.Arr()
    m("sharedGroupKeyCount") = 0
    val bad = s.dir.resolve("tampered-dry-run.json")
    Files.writeString(bad, StratifiedSplit.render(rehash(m)))
    val (code, err) =
      withStderr(TestSupport.cli(Vector("check-split-v7") ++ args(s, "--manifest" -> bad.toString)))
    assertEquals(code, 1, err)
    if (ujson.read(read(s.dryRun))("sharedGroupKeyCount").num > 0)
      assert(err.contains("sharedGroupKeys differs"), err)
  }

  // ---- DRY_RUN refusals (D1, D2) -------------------------------------------------------------

  private def nothingWritten(out: Path) = assertEquals(files(out), Vector.empty[String])

  test("evaluate refuses a DRY_RUN manifest, names the missing approval, writes nothing") {
    val out = s.dir.resolve("eval-dry")
    val (code, err) = withStderr(
      TestSupport.evalCli(
        Vector(
          "--queue",
          queuePath.toString,
          "--labels",
          s.labels.toString,
          "--split-manifest",
          s.dryRun.toString,
          "--run-dir",
          runDir.toString,
          "--out-dir",
          out.toString
        )
      )
    )
    assertEquals(code, 1, err)
    assert(err.contains("DRY_RUN"), err)
    assert(err.contains(StratifiedSplit.ApprovalRecordName), err)
    nothingWritten(out)
  }

  test("candidate-recall (held-out candidate recall) refuses a DRY_RUN manifest") {
    val d = TestSupport.root.resolve("modules/entity-resolution/src/test/resources/phase4-sample")
    val out = s.dir.resolve("cr-dry")
    val (code, err) = withStderr(
      TestSupport.cli(
        Vector(
          "candidate-recall",
          "--queue",
          queuePath.toString,
          "--labels",
          s.labels.toString,
          "--split-manifest",
          s.dryRun.toString,
          "--works",
          d.resolve("selected-works.jsonl").toString,
          "--match-candidates",
          d.resolve("match-candidates.jsonl").toString,
          "--out-dir",
          out.toString
        )
      )
    )
    assertNotEquals(code, 0)
    assert(err.contains("DRY_RUN") && err.contains(StratifiedSplit.ApprovalRecordName), err)
    nothingWritten(out)
  }

  private def heldOutArgs(manifest: Path, out: Path, extra: (String, String)*) =
    Vector("evaluate-held-out") ++ args(
      s,
      (Seq(
        "--split-manifest" -> manifest.toString,
        "--approval-record" -> s.approval.toString,
        "--run-dir" -> runDir.toString,
        "--out-dir" -> out.toString
      ) ++ extra)*
    )

  test("evaluate-held-out is the separate, explicitly named command, and refuses a DRY_RUN") {
    val out = s.dir.resolve("heldout-dry")
    val (code, err) = withStderr(v7(heldOutArgs(s.dryRun, out)))
    assertEquals(code, 1, err)
    assert(err.contains("DRY_RUN") && err.contains(StratifiedSplit.ApprovalRecordName), err)
    nothingWritten(out)
  }

  test("evaluate (retired, P13B-A3a) refuses a FROZEN /7 manifest and names evaluate-held-out") {
    val out = s.dir.resolve("eval-frozen")
    val (code, err) = withStderr(
      TestSupport.evalCli(
        Vector(
          "--queue",
          queuePath.toString,
          "--labels",
          s.labels.toString,
          "--split-manifest",
          s.frozen.toString,
          "--run-dir",
          runDir.toString,
          "--out-dir",
          out.toString
        )
      )
    )
    assertEquals(code, 1, err)
    assert(err.contains("evaluate-held-out"), err)
    nothingWritten(out)
  }

  // ---- freeze ----------------------------------------------------------------------------------

  private def freezeArgs(approval: Path, out: Path, dry: Path = s.dryRun) =
    Vector("freeze-split-v7") ++ args(
      s,
      "--dry-run-manifest" -> dry.toString,
      "--approval-record" -> approval.toString,
      "--out" -> out.toString
    )

  private def dryHash: String = ujson.read(read(s.dryRun))("manifestSha256").str

  test("freeze-split-v7 requires the canonical approval record to exist") {
    val (root, rec) = approvalRoot(approvalText(dryHash))
    Files.delete(rec)
    val out = s.dir.resolve("freeze-missing/split.json")
    val (c1, e1) = withStderr(v7(freezeArgs(rec, out), root))
    assertEquals(c1, 1, e1)
    assert(e1.contains("does not exist"), e1)
    assert(!Files.exists(out))
  }

  test("review finding 1: an off-path record with the right name is refused (freeze)") {
    val (root, _) = approvalRoot(approvalText(dryHash))
    val off = Files.createDirectories(root.resolve("modules/entity-resolution/target/x"))
    val rec = off.resolve(StratifiedSplit.ApprovalRecordName)
    Files.writeString(rec, approvalText(dryHash))
    val out = s.dir.resolve("freeze-offpath/split.json")
    val (c1, e1) = withStderr(v7(freezeArgs(rec, out), root))
    assertEquals(c1, 1, e1)
    assert(e1.contains("not at the canonical path"), e1)
    // outside the root, and a wrong file name, are refused as well
    val (c2, e2) = withStderr(v7(freezeArgs(s.dir.resolve("approval-er-split-v7.md"), out), root))
    assertEquals(c2, 1, e2)
    assert(e2.contains("outside the repository root"), e2)
    assert(!Files.exists(out))
  }

  test("review finding 1: a symbolic link to the record, or on its path, is refused (freeze)") {
    val out = s.dir.resolve("freeze-link/split.json")
    // the record itself is a link to a file with the right text
    val (root, rec) = approvalRoot("")
    Files.delete(rec)
    val target = root.resolve("elsewhere.md")
    Files.writeString(target, approvalText(dryHash))
    Files.createSymbolicLink(rec, target)
    val (c1, e1) = withStderr(v7(freezeArgs(rec, out), root))
    assertEquals(c1, 1, e1)
    assert(e1.contains("symbolic link"), e1)
    // a directory on the path is a link
    val (root2, rec2) = approvalRoot(approvalText(dryHash))
    val phase = rec2.getParent
    val real = root2.resolve("real-phase-dir")
    Files.move(phase, real)
    Files.createSymbolicLink(phase, real)
    val (c2, e2) = withStderr(v7(freezeArgs(rec2, out), root2))
    assertEquals(c2, 1, e2)
    assert(e2.contains("symbolic link"), e2)
    assert(!Files.exists(out))
  }

  test("review finding 1: a record that does not approve the dry-run manifestSha256 is refused") {
    val (root, rec) = approvalRoot("TEST-ONLY: I approve the split.\n")
    val out = s.dir.resolve("freeze-nohash/split.json")
    val (c1, e1) = withStderr(v7(freezeArgs(rec, out), root))
    assertEquals(c1, 1, e1)
    assert(e1.contains("does not approve the dry-run manifestSha256"), e1)
    assert(!Files.exists(out))
  }

  test("review finding 5: freeze refuses dry-run bytes that are not the rendered regenerated run") {
    val (root, rec) = approvalRoot(approvalText(dryHash))
    val compact = s.dir.resolve("compact-dry-run.json")
    Files.writeString(compact, ujson.write(ujson.read(read(s.dryRun))))
    // the fields are equal, so the field-by-field check passes; the bytes are not
    assertEquals(
      TestSupport.cli(Vector("check-split-v7") ++ args(s, "--manifest" -> compact.toString)),
      0
    )
    val out = s.dir.resolve("freeze-compact/split.json")
    val (c1, e1) = withStderr(v7(freezeArgs(rec, out, compact), root))
    assertEquals(c1, 1, e1)
    assert(e1.contains("not byte-identical"), e1)
    assert(!Files.exists(out))
  }

  private def checkFrozen(manifest: Path, approval: Path, root: Path) =
    withStderr(
      v7(
        Vector("check-split-v7") ++ args(
          s,
          "--manifest" -> manifest.toString,
          "--approval-record" -> approval.toString
        ),
        root
      )
    )

  test("the frozen manifest records the canonical record, its sha256 and the approved hash") {
    val f = ujson.read(read(s.frozen))
    assertEquals(f("status").str, "FROZEN")
    assertEquals(f("freeze")("approvalRecordPath").str, StratifiedSplit.ApprovalRecordPath)
    assertEquals(f("freeze")("approvalRecordSha256").str, sha(read(s.approval)))
    assertEquals(f("freeze")("dryRunManifestSha256").str, sha(read(s.dryRun)))
    assertEquals(f("freeze")("approvedManifestSha256").str, dryHash)
    // P13B-A3a (review round 2 finding 2) and P13B-A3c (human decision H2): the anchor kind and
    // the relative code location; no absolute root path
    assert(!f("freeze").obj.contains("repositoryRoot"), f("freeze").toString)
    assertEquals(
      f("freeze")("codeLocationRelativeToRoot").str,
      StratifiedSplit.ApprovalRoot.TestCodeLocation
    )
    assert(!read(s.frozen).contains(s.approvalRoot.toRealPath().toString))
    assertEquals(
      f("freeze")("repositoryRootAnchor").str,
      StratifiedSplit.ApprovalRoot.TestAnchor
    )
    assertEquals(f("assignments"), ujson.read(read(s.dryRun))("assignments"))
    assertEquals(checkFrozen(s.frozen, s.approval, s.approvalRoot)._1, 0)
    // a FROZEN manifest is not verified without its record
    val (c0, e0) = withStderr(
      v7(Vector("check-split-v7") ++ args(s, "--manifest" -> s.frozen.toString))
    )
    assertEquals(c0, 1, e0)
    assert(e0.contains("verified only with its human approval record"), e0)
    // another root whose canonical record has other bytes is not the record of the freeze
    val (root2, rec2) = approvalRoot(approvalText(dryHash) + "TEST-ONLY other record\n")
    val (c1, e1) = checkFrozen(s.frozen, rec2, root2)
    assertEquals(c1, 1, e1)
    assert(e1.contains("not the one the split was frozen with"), e1)
  }

  test("review finding 1: a record edited after the freeze is refused by check-split-v7") {
    val (root, rec) = approvalRoot(approvalText(dryHash))
    val out = s.dir.resolve("freeze-edited/split.json")
    assertEquals(v7(freezeArgs(rec, out), root), 0)
    assertEquals(checkFrozen(out, rec, root)._1, 0)
    // the hash text is still there; only the bytes changed
    Files.writeString(rec, approvalText(dryHash) + "edited later\n")
    val (c1, e1) = checkFrozen(out, rec, root)
    assertEquals(c1, 1, e1)
    assert(e1.contains("edited after the freeze"), e1)
  }

  test("review finding 1: a forged FROZEN manifest (status edited, freeze added, rehashed)") {
    // the forger edits the deterministic dry run by hand and names a same-named file it can write
    val (root, _) = approvalRoot(approvalText(dryHash))
    val offDir = Files.createDirectories(root.resolve("modules/entity-resolution/target/x"))
    val off = offDir.resolve(StratifiedSplit.ApprovalRecordName)
    Files.writeString(off, "")
    val m = ujson.read(read(s.dryRun))
    m("status") = "FROZEN"
    m("freeze") = ujson.Obj(
      "approvalRecordPath" -> StratifiedSplit.ApprovalRecordPath,
      "approvalRecordSha256" -> sha(""),
      "dryRunManifestSha256" -> sha(read(s.dryRun)),
      "approvedManifestSha256" -> dryHash,
      "rule" -> "forged"
    )
    val forged = s.dir.resolve("forged-frozen.json")
    Files.writeString(forged, StratifiedSplit.render(rehash(m)))
    val (c1, e1) = checkFrozen(forged, off, root)
    assertEquals(c1, 1, e1)
    assert(e1.contains("not at the canonical path"), e1)
    // the same forgery made with the tool's own freeze text, bound to an empty canonical record
    val (root2, rec2) = approvalRoot("")
    val forged2 = s.dir.resolve("forged-frozen-2.json")
    Files.writeString(
      forged2,
      StratifiedSplit.render(
        StratifiedSplit.frozenFromDryRun(
          ujson.read(read(s.dryRun)).obj,
          sha(read(s.dryRun)),
          StratifiedSplit.ApprovalRecordPath,
          sha(""),
          testRoot(root2).codeLocation,
          StratifiedSplit.ApprovalRoot.TestAnchor
        )
      )
    )
    val (c2, e2) = checkFrozen(forged2, rec2, root2)
    assertEquals(c2, 1, e2)
    assert(e2.contains("does not approve the dry-run manifestSha256"), e2)
    // and evaluate-held-out refuses both, writing nothing
    val out = s.dir.resolve("heldout-forged")
    for ((f, r, rt) <- Seq((forged, off, root), (forged2, rec2, root2))) {
      val a = heldOutArgs(f, out).map(x => if (x == s.approval.toString) r.toString else x)
      val (c, e) = withStderr(v7(a, rt))
      assertEquals(c, 1, e)
      nothingWritten(out)
    }
  }

  test("freeze-split-v7 refuses a tampered dry run and a non-DRY_RUN input") {
    val m = ujson.read(read(s.dryRun))
    m("assignments").arr.head("split") =
      if (m("assignments").arr.head("split").str == "HELD_OUT") "CALIBRATION" else "HELD_OUT"
    val bad = s.dir.resolve("tampered-for-freeze.json")
    Files.writeString(bad, StratifiedSplit.render(rehash(m)))
    val out = s.dir.resolve("freeze-tampered/split.json")
    val (c1, _) = withStderr(v7(freezeArgs(s.approval, out, bad)))
    assertEquals(c1, 1)
    val (c2, e2) = withStderr(v7(freezeArgs(s.approval, out, s.frozen)))
    assertEquals(c2, 1)
    assert(e2.contains("not a DRY_RUN"), e2)
    assert(!Files.exists(out))
  }

  // ---- evaluate-held-out on a FROZEN TEST-ONLY split (D4) -----------------------------------

  test("evaluate-held-out on a FROZEN split writes the report (TEST-ONLY labels)") {
    val out = s.dir.resolve("heldout-frozen")
    val (code, err) = withStderr(v7(heldOutArgs(s.frozen, out)))
    assertEquals(code, 0, err)
    assertEquals(files(out), Vector(SplitV7Cli.ReportFile, SplitV7Cli.ReportMarkdown))
    val r = ujson.read(read(out.resolve(SplitV7Cli.ReportFile)))
    for (sp <- Seq("CALIBRATION", "HELD_OUT"); t <- Seq("RESEARCHER_IDENTITY", "WORK_RESOLUTION")) {
      val c = r("results")(sp)(t)
      for (k <- Seq("tp", "fp", "tn", "fn")) assert(c("confusion").obj.contains(k))
      assert(c("precision").obj.contains("wilson95"))
    }
    assert(r("leakFreeHeldOut").obj.contains("RESEARCHER_IDENTITY"))
    assert(r("beforeAndAfterCorrections").isNull)
    assert(r("historicalNote").str.contains("entity-work-grouped-split/6"))
    assertEquals(r("inputs")("splitStatus").str, "FROZEN")
    assertEquals(r("inputs")("approvalRecordPath").str, StratifiedSplit.ApprovalRecordPath)
    // P13B-A3a (review round 2 finding 2) and P13B-A3c (human decision H2): the report names the
    // anchor kind and the relative code location, never the absolute root
    assert(!r("inputs").obj.contains("repositoryRoot"), r("inputs").toString)
    assertEquals(
      r("inputs")("codeLocationRelativeToRoot").str,
      StratifiedSplit.ApprovalRoot.TestCodeLocation
    )
    assertEquals(
      r("inputs")("repositoryRootAnchor").str,
      StratifiedSplit.ApprovalRoot.TestAnchor
    )
    // the reviewer statement is derived from the labels (one TEST-ONLY reviewer value)
    assert(r("limitations").str.contains("labelled by one reviewer"), r("limitations").str)
    val md = read(out.resolve(SplitV7Cli.ReportMarkdown))
    assert(md.contains("## Limitations") && md.contains("## History"), md.take(400))
    assert(md.contains("repositoryRootAnchor"), md.take(800))
    assert(md.contains("codeLocationRelativeToRoot"), md.take(800))
    assert(!md.contains(s.approvalRoot.toRealPath().toString), md.take(800))
  }

  test("evaluate-held-out refuses a wrong approval record and an unbound correction") {
    val out = s.dir.resolve("heldout-wrong-approval")
    // a same-named record outside the canonical path
    val otherDir = Files.createDirectories(s.dir.resolve("approval-2"))
    val other = otherDir.resolve(StratifiedSplit.ApprovalRecordName)
    Files.writeString(other, approvalText(dryHash))
    val a = heldOutArgs(s.frozen, out).map(x => if (x == s.approval.toString) other.toString else x)
    val (c1, e1) = withStderr(v7(a))
    assertEquals(c1, 1, e1)
    nothingWritten(out)
    // an UNBOUND correction: both flags given, and the provenance does not bind the corrected file
    // (it names hashes of nothing this command reads)
    val prov = s.dir.resolve("unbound.provenance.json")
    Files.writeString(
      prov,
      ujson.write(
        ujson.Obj(
          "schema" -> LabelCorrections.ProvenanceSchema,
          "splitManifest" -> ujson.Obj("sha256" -> ("0" * 64)),
          "originalLabelsSha256" -> ("0" * 64),
          "inputLabels" -> ujson.Obj("sha256" -> ("0" * 64)),
          "corrections" -> ujson.Obj("path" -> "none.csv", "sha256" -> ("0" * 64)),
          "output" -> ujson.Obj("sha256" -> sha(read(s.labels))),
          "previousProvenance" -> ujson.Null
        )
      )
    )
    val (c2, e2) = withStderr(
      v7(
        heldOutArgs(
          s.frozen,
          out,
          "--corrected-labels" -> s.labels.toString,
          "--corrections-provenance" -> prov.toString
        )
      )
    )
    assertEquals(c2, 1, e2)
    assert(e2.contains("does not bind this frozen split manifest"), e2)
    nothingWritten(out)
    // one of the two flags alone is a usage error
    val (c3, e3) =
      withStderr(v7(heldOutArgs(s.frozen, out, "--corrected-labels" -> s.labels.toString)))
    assertEquals(c3, 2, e3)
    nothingWritten(out)
  }

  // ---- P13B-A3a, human decision D-C (b): the old commands refuse pre-/7 manifests outright ------

  /** A TEST-ONLY `/6` (history) split of the committed queue, frozen by `freeze-split`. */
  private lazy val v6: (Path, Path) = {
    val dir = Files.createTempDirectory("er-v6-history")
    val q = QueueIO.read(read(queuePath)).fold(e => fail(e.mkString("; ")), identity)
    val labels = dir.resolve("TEST-ONLY-labels.csv")
    Files.writeString(labels, TestOnlySyntheticLabels.csv(q))
    val split = dir.resolve("TEST-ONLY-split-v6.json")
    val code = TestSupport.cli(
      Vector(
        "freeze-split",
        "--queue",
        queuePath.toString,
        "--labels",
        labels.toString,
        "--out",
        split.toString
      )
    )
    assertEquals(code, 0)
    (labels, split)
  }

  test("D-C (b): evaluate and candidate-recall refuse a /6 manifest outright, writing nothing") {
    val (labels, split) = v6
    assertEquals(ujson.read(read(split))("splitVersion").str, SplitDesign.Version)
    assert(SplitDesign.Version.endsWith("/6"))
    val d = TestSupport.root.resolve("modules/entity-resolution/src/test/resources/phase4-sample")
    val out = s.dir.resolve("old-commands-v6")
    def evalArgs(extra: String*) = Vector(
      "--queue",
      queuePath.toString,
      "--labels",
      labels.toString,
      "--split-manifest",
      split.toString,
      "--run-dir",
      runDir.toString,
      "--out-dir",
      out.toString
    ) ++ extra
    def crArgs(extra: String*) = Vector(
      "candidate-recall",
      "--queue",
      queuePath.toString,
      "--labels",
      labels.toString,
      "--split-manifest",
      split.toString,
      "--works",
      d.resolve("selected-works.jsonl").toString,
      "--match-candidates",
      d.resolve("match-candidates.jsonl").toString,
      "--run-dir",
      runDir.toString,
      "--out-dir",
      out.toString
    ) ++ extra
    def refusedV6(cmd: String, err: String): Unit = {
      assert(err.contains(s"$cmd is retired"), err)
      assert(err.contains("pre-/7 history split"), err)
      assert(err.contains("evaluate-held-out"), err)
      assert(err.contains("committed Phase 5 reports"), err)
    }
    val runs: Seq[(String, String, () => Int)] = Seq(
      ("evaluate", "test entry", () => TestSupport.evalCli(evalArgs())),
      ("evaluate", "production", () => EvaluateCli.exec(evalArgs())),
      ("evaluate", "via ReviewCli", () => ReviewCli.exec("evaluate" +: evalArgs())),
      (
        "evaluate",
        "old diagnostic flag",
        () => TestSupport.evalCli(evalArgs("--allow-invalid-held-out"))
      ),
      (
        "evaluate",
        "old tuning flag",
        () => TestSupport.evalCli(evalArgs("--sensitivity-partition", "CALIBRATION"))
      ),
      ("candidate-recall", "test entry", () => TestSupport.cli(crArgs())),
      ("candidate-recall", "production", () => ReviewCli.exec(crArgs())),
      (
        "candidate-recall",
        "old diagnostic flag",
        () => TestSupport.cli(crArgs("--allow-invalid-held-out"))
      )
    )
    for ((cmd, how, f) <- runs) {
      val (code, err) = withStderr(f())
      assertEquals(code, 1, s"$cmd $how: $err")
      refusedV6(cmd, err)
      assert(!Files.exists(out), s"$cmd $how created the output directory")
    }
    // the /6 split itself stays verifiable as history (check-split)
    assertEquals(
      TestSupport.cli(
        Vector(
          "check-split",
          "--queue",
          queuePath.toString,
          "--labels",
          labels.toString,
          "--manifest",
          split.toString
        )
      ),
      0
    )
    // and evaluate-held-out reads only a FROZEN /7 manifest
    val (c, e) = withStderr(v7(heldOutArgs(split, out)))
    assertEquals(c, 1, e)
    assert(e.contains("reads only a FROZEN"), e)
    nothingWritten(out)
  }

  test("D-C (b): every invocation of the retired commands is exit 1, even a usage error") {
    for (
      (cmd, a) <- Seq(
        "evaluate" -> Vector("evaluate"),
        "evaluate" -> Vector("evaluate", "--queue"),
        "evaluate" -> Vector("evaluate", "--frobnicate", "1", "stray"),
        "candidate-recall" -> Vector("candidate-recall", "--queue", "x", "--labels"),
        "evaluate" -> Vector("evaluate", "--split-manifest", s.dir.resolve("none.json").toString)
      )
    ) {
      val (code, err) = withStderr(TestSupport.cli(a))
      assertEquals(code, 1, s"${a.mkString(" ")}: $err")
      assert(err.contains(s"$cmd is retired"), err)
      assert(err.contains("no readable --split-manifest"), err)
    }
  }

  // ---- P13B-A3a, review round 2 finding 2: the anchored production root ------------------------

  test("the production entry resolves the record against the anchored repository root only") {
    val prodRoot = TestSupport.root.toRealPath().toString
    // a TEST-ONLY record in a temporary root is outside the repository for the production entry
    val (c1, e1) = withStderr(
      SplitV7Cli.run(
        "check-split-v7",
        args(s, "--manifest" -> s.frozen.toString, "--approval-record" -> s.approval.toString),
        TestSupport.AllowTestOnly
      )
    )
    assertEquals(c1, 1, e1)
    assert(e1.contains("outside the repository root"), e1)
    // P13B-A3c (human decision H2): the refusal names no absolute root path (that the production
    // root is the repository is shown in StratifiedSplitSpec)
    assert(!e1.contains(prodRoot), e1)
    // a fake root inside the repository (only build.sbt and a same-named record at the canonical
    // path below it): the production entry resolves the record against the REAL root, so the fake
    // record is off the canonical path; the TEST-ONLY entry refuses the fake root itself
    val fake = TestSupport.root.resolve("modules/entity-resolution/target/p13b-a3a-fake-root")
    val rec = fake.resolve(StratifiedSplit.ApprovalRecordPath)
    try {
      Files.createDirectories(rec.getParent)
      Files.writeString(fake.resolve("build.sbt"), "// TEST-ONLY fake root\n")
      Files.writeString(rec, approvalText(dryHash))
      val out = s.dir.resolve("freeze-fake-root/split.json")
      val (c2, e2) = withStderr(
        SplitV7Cli.run(
          "freeze-split-v7",
          freezeArgs(rec, out).drop(1),
          TestSupport.AllowTestOnly
        )
      )
      assertEquals(c2, 1, e2)
      assert(e2.contains("not at the canonical path"), e2)
      val (c3, e3) = withStderr(v7(freezeArgs(rec, out), fake))
      assertEquals(c3, 1, e3)
      assert(e3.contains("TEST-ONLY approval root"), e3)
      assert(!Files.exists(out))
      // anchored from inside the fake root, the first build.sbt is the fake one: refused
      val a = StratifiedSplit.ApprovalRoot.anchor(fake.resolve("docs"))
      assert(a.left.exists(_.contains("not the repository root")), a.toString)
    } finally {
      Files.deleteIfExists(rec)
      Files.deleteIfExists(fake.resolve("build.sbt"))
      var p = rec.getParent
      while (p != null && p.startsWith(fake)) { Files.deleteIfExists(p); p = p.getParent }
    }
  }

  test("a manifest frozen against a TEST-ONLY root records that anchor and the code location") {
    // the in-repository production check would refuse it: the anchors differ
    val f = ujson.read(read(s.frozen))
    assertEquals(f("freeze")("repositoryRootAnchor").str, StratifiedSplit.ApprovalRoot.TestAnchor)
    assert(f("freeze")("rule").str.contains(StratifiedSplit.ApprovalLinePrefix))
    val (code, err) = checkFrozen(s.frozen, s.approval, s.approvalRoot)
    assertEquals(code, 0, err)
  }
}
