package org.scholarchain.entityresolution.review

import java.nio.file.{Files, Path}

import V7TestFixtures.*

/** P13B-A1 D2: the calibration firewall. No calibration or threshold-selection command exists yet
  * (every policy is UNCALIBRATED); [[CalibrationInputs]] is the shared path any future one must
  * call, and `calibration-inputs` is its command. P13B-A1 repair (review finding 3): both trust a
  * split's partitions only after the FULL verification (`StratifiedSplit.verifiedFrozen`), so a
  * manifest that merely hashes to itself is refused. TEST-ONLY fixtures only.
  */
class CalibrationFirewallSpec extends munit.FunSuite {
  // P13B-A3a: the first test of a JVM builds the shared TEST-ONLY /7 fixtures (dry runs, freezes
  // and a resolver run), which can take longer than the 30 s default
  override val munitTimeout = scala.concurrent.duration.Duration(300, "s")

  private val split = StratifiedSplit.splitOf(frozen)
  private val heldOutLabel = labels.find(l => split(l.pairId) == Split.HELD_OUT).get
  private val calLabels = labels.filter(l => split(l.pairId) == Split.CALIBRATION)

  private def verifiedOf(m: ujson.Value) =
    StratifiedSplit.verifiedFrozen(
      m,
      labels,
      queue,
      rule2,
      "l" * 64,
      "q" * 64,
      "r" * 64,
      Some(memApproval)
    )

  test(
    "CALIBRATION-only labels of a verified FROZEN split are accepted; nothing else is returned"
  ) {
    val set = CalibrationInputs.require(memVerified, calLabels).fold(e => fail(e), identity)
    assertEquals(set.labels.map(_.pairId).toSet, calLabels.map(_.pairId).toSet)
    assert(set.labels.forall(l => split(l.pairId) == Split.CALIBRATION))
    assertEquals(set.splitManifestSha256, frozen("manifestSha256").str)
  }

  test("labels that include one HELD_OUT pair are refused as a whole") {
    val r = CalibrationInputs.require(memVerified, calLabels :+ heldOutLabel)
    assert(r.left.exists(_.contains("HELD_OUT")), r.toString)
    assert(r.left.exists(_.contains(heldOutLabel.pairId)), r.toString)
  }

  test("a HELD_OUT pair id for prompt or threshold work is refused; CALIBRATION ids pass") {
    val r =
      CalibrationInputs.requirePairs(memVerified, Seq(calLabels.head.pairId, heldOutLabel.pairId))
    assert(r.left.exists(_.contains("HELD_OUT")), r.toString)
    assertEquals(
      CalibrationInputs.requirePairs(memVerified, Seq(calLabels.head.pairId)),
      Right(Vector(calLabels.head.pairId))
    )
    val unknown = CalibrationInputs.requirePairs(memVerified, Seq("pair-unknown"))
    assert(unknown.left.exists(_.contains("not in the split manifest")), unknown.toString)
  }

  test("review finding 3: a DRY_RUN, a plain tamper and a REHASHED flip never become a split") {
    assert(verifiedOf(dryRun).left.exists(_.exists(_.contains("DRY_RUN"))))
    val t = ujson.read(ujson.write(frozen))
    t("assignments").arr.foreach(r => r("split") = "CALIBRATION")
    assert(verifiedOf(t).left.exists(_.exists(_.contains("manifestSha256"))))
    // the hash is recomputed after the flip, so only the full verification can catch it
    val flipped = rehash(t)
    assert(StratifiedSplit.hashIntact(flipped))
    val r = verifiedOf(flipped)
    assert(r.left.exists(_.exists(_.contains("regenerated"))), r.toString)
    // a FROZEN manifest without its approval record does not verify either
    val noRecord =
      StratifiedSplit.verifiedFrozen(
        frozen,
        labels,
        queue,
        rule2,
        "l" * 64,
        "q" * 64,
        "r" * 64,
        None
      )
    assert(noRecord.left.exists(_.exists(_.contains("approval record"))), noRecord.toString)
  }

  // ---- command line ----------------------------------------------------------------------------

  private def calArgs(labels: Path, out: Path, manifest: Path = setup.frozen) =
    Vector("calibration-inputs") ++ verifyFlags(setup) ++ Vector(
      "--split-labels",
      setup.labels.toString,
      "--labels",
      labels.toString,
      "--split-manifest",
      manifest.toString,
      "--out",
      out.toString
    )

  private lazy val calOnly: Path = {
    val sp = StratifiedSplit.splitOf(ujson.read(read(setup.frozen)))
    val rows = fileLabelRows.filter(r => sp(r(0)) == Split.CALIBRATION)
    val in = setup.dir.resolve("cal-only-labels.csv")
    Files.writeString(in, Csv.render(LabelFile.Header +: rows))
    in
  }

  test(
    "calibration-inputs refuses labels that include HELD_OUT pairs: exit 1, message, no output"
  ) {
    val out = setup.dir.resolve("cal-refused/calibration-inputs.json")
    val (code, err) = withStderr(v7(calArgs(setup.labels, out)))
    assertEquals(code, 1, err)
    assert(err.contains("HELD_OUT pair(s)"), err)
    assert(!Files.exists(out))
  }

  test("calibration-inputs accepts CALIBRATION-only labels and writes only CALIBRATION pairs") {
    val sp = StratifiedSplit.splitOf(ujson.read(read(setup.frozen)))
    val out = setup.dir.resolve("cal-ok/calibration-inputs.json")
    assertEquals(v7(calArgs(calOnly, out)), 0)
    val j = ujson.read(read(out))
    assert(j("pairs").arr.nonEmpty)
    assert(j("pairs").arr.forall(p => sp(p("pairId").str) == Split.CALIBRATION))
    assertEquals(j("approvalRecordSha256").str, sha(read(setup.approval)))
    // an existing output file is never replaced
    val (code, _) = withStderr(v7(calArgs(calOnly, out)))
    assertEquals(code, 1)
  }

  test("calibration-inputs refuses a DRY_RUN manifest") {
    val out = setup.dir.resolve("cal-dry/calibration-inputs.json")
    val (code, err) = withStderr(v7(calArgs(setup.labels, out, setup.dryRun)))
    assertEquals(code, 1, err)
    assert(err.contains("DRY_RUN"), err)
    assert(!Files.exists(out))
  }

  test(
    "review finding 3: calibration-inputs refuses HELD_OUT rows flipped to CALIBRATION and rehashed"
  ) {
    val m = ujson.read(read(setup.frozen))
    m("assignments").arr.foreach(r => if (r("split").str == "HELD_OUT") r("split") = "CALIBRATION")
    val bad = setup.dir.resolve("cal-flipped-rehashed.json")
    Files.writeString(bad, StratifiedSplit.render(rehash(m)))
    // with the flipped split every labelled pair would look like a CALIBRATION pair
    val out = setup.dir.resolve("cal-flipped/calibration-inputs.json")
    val (code, err) = withStderr(v7(calArgs(setup.labels, out, bad)))
    assertEquals(code, 1, err)
    assert(err.contains("did not pass full verification"), err)
    assert(!Files.exists(out))
  }

  test("calibration-inputs refuses an off-path approval record") {
    val other = Files.createDirectories(setup.dir.resolve("cal-approval"))
    val rec = other.resolve(StratifiedSplit.ApprovalRecordName)
    Files.writeString(rec, read(setup.approval))
    val out = setup.dir.resolve("cal-offpath/calibration-inputs.json")
    val a = calArgs(calOnly, out).map(x => if (x == setup.approval.toString) rec.toString else x)
    val (code, err) = withStderr(v7(a))
    assertEquals(code, 1, err)
    assert(!Files.exists(out))
  }

  test("evaluate still refuses threshold tuning on HELD_OUT (--sensitivity-partition)") {
    assert(EvaluationTool.CalibrationLabels.requirePartition("HELD_OUT").isLeft)
    assert(EvaluationTool.sensitivityRefusal("HELD_OUT").contains("HELD_OUT labels are never used"))
  }
}
