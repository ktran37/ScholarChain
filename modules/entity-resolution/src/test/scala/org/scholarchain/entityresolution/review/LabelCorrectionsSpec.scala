package org.scholarchain.entityresolution.review

import java.nio.file.{Files, Path}
import java.time.LocalDate

import V7TestFixtures.*

/** P13B-A1 D3: label-correction tooling. Every log and label file here is a TEST-ONLY fixture in a
  * temporary directory; the real log is human-written under docs/agent-runs.
  */
class LabelCorrectionsSpec extends munit.FunSuite {
  // P13B-A3a: the first test of a JVM builds the shared TEST-ONLY /7 fixtures (dry runs, freezes
  // and a resolver run), which can take longer than the 30 s default
  override val munitTimeout = scala.concurrent.duration.Duration(300, "s")

  private val today = LocalDate.parse("2026-11-17")
  private val split = StratifiedSplit.splitOf(frozen)
  private val current = labels.map(l => l.pairId -> l.value.toString).toMap
  private val cal =
    labels.find(l => split(l.pairId) == Split.CALIBRATION && l.value == LabelValue.MATCH).get
  private val held =
    labels.find(l => split(l.pairId) == Split.HELD_OUT && l.value == LabelValue.MATCH).get

  private def log(rows: Vector[String]*): String =
    Csv.render(LabelCorrections.Header +: rows.toVector)

  private def row(
      l: Label,
      newLabel: String = "NON_MATCH",
      just: String = "DBLP homonym page lists two different people",
      evidence: String = "https://dblp.org/pid/TEST-ONLY",
      date: String = "2026-11-16",
      reviewer: String = Reviewer,
      sp: String = ""
  ) = Vector(
    l.pairId,
    l.value.toString,
    newLabel,
    just,
    evidence,
    date,
    reviewer,
    if (sp.isEmpty) split(l.pairId).toString else sp
  )

  private def check(text: String) =
    LabelCorrections.validate(text, current, split, today, TestSupport.AllowTestOnly)

  private def refusedWith(text: String, fragment: String): Unit = {
    val r = check(text)
    assert(r.left.exists(_.exists(_.contains(fragment))), s"expected '$fragment' in $r")
  }

  test("a valid CALIBRATION and a valid HELD_OUT row are accepted") {
    val r = check(log(row(cal), row(held)))
    assertEquals(r.map(_.map(_.pairId)), Right(Vector(cal.pairId, held.pairId)))
  }

  test("every row rule refuses: pairId, oldLabel, newLabel, justification, date, reviewer, split") {
    refusedWith(log(row(cal).updated(0, "pair-unknown")), "not in the label file")
    refusedWith(log(row(cal).updated(1, "NON_MATCH")), "not the current label")
    refusedWith(log(row(cal, newLabel = "MATCH")), "newLabel equals oldLabel")
    refusedWith(log(row(cal, newLabel = "LIKELY_MATCH")), "newLabel must be one of")
    refusedWith(log(row(cal, just = "")), "justification is missing")
    refusedWith(log(row(cal, date = "2026/11/16")), "ISO-8601 date")
    refusedWith(log(row(cal, date = "2026-11-16T10:00:00Z")), "ISO-8601 date")
    refusedWith(log(row(cal, date = "2026-12-01")), "in the future")
    refusedWith(log(row(cal, reviewer = "")), "reviewer")
    refusedWith(log(row(cal, reviewer = "Claude")), "reviewer")
    refusedWith(log(row(cal, sp = "HELD_OUT")), "is not the pair's split")
    refusedWith(log(row(cal, sp = "TRAIN")), "split must be")
    refusedWith(log(row(cal), row(cal)), "more than once")
    refusedWith(log(), "no correction rows")
    refusedWith("pairId,label\n", "header")
  }

  test("HELD_OUT independence: empty evidence is refused") {
    refusedWith(log(row(held, evidence = "")), "needs evidence")
    // a CALIBRATION row needs no evidence
    assert(check(log(row(cal, evidence = ""))).isRight)
  }

  test("HELD_OUT independence: each prediction word is refused, in any case, in either field") {
    for (w <- LabelCorrections.PredictionWords) {
      refusedWith(log(row(held, just = s"see the ${w}x output")), w)
      refusedWith(log(row(held, evidence = s"${w.toUpperCase} log")), w)
    }
    // the example words of the work order are all caught
    for (
      w <- Seq(
        "prediction",
        "predicted",
        "model",
        "resolver",
        "score",
        "LLM",
        "adjudication",
        "adjudicator"
      )
    )
      refusedWith(log(row(held, just = s"the $w said so")), "may not refer to a prediction")
    // the same words are not refused on a CALIBRATION row (the rule is for HELD_OUT)
    assert(check(log(row(cal, just = "the model was wrong"))).isRight)
  }

  test("review finding 7: each added model, product and score word is refused on a HELD_OUT row") {
    val added = Seq(
      "claude",
      "anthropic",
      "openai",
      "chatgpt",
      "copilot",
      "gemini",
      "gpt",
      "llama",
      "mistral",
      "grok",
      "deepseek",
      "qwen",
      "sonnet",
      "opus",
      "haiku",
      "voyage",
      "bedrock",
      "titan",
      "embedding",
      "similarity",
      "confidence"
    )
    for (w <- added) {
      assert(LabelCorrections.PredictionWords.contains(w), w)
      refusedWith(log(row(held, just = s"checked with ${w.capitalize} first")), w)
      refusedWith(log(row(held, evidence = s"https://example.org/${w.toUpperCase}-notes")), w)
    }
    // the reused list is LabelFile.ModelFamilies minus its generic words, which would refuse
    // ordinary evidence text as substrings (bot in both, script in manuscript)
    assert(LabelFile.ModelFamilies.contains("haiku"))
    for (generic <- Seq("bot", "script", "tool", "fixture"))
      assert(!LabelCorrections.PredictionWords.contains(generic), generic)
    assert(check(log(row(held, just = "both pages cite the same manuscript"))).isRight)
    assert(LabelCorrections.IndependenceRule.contains("haiku"))
  }

  // ---- command line ----------------------------------------------------------------------------

  private lazy val frozenPath = setup.frozen
  private lazy val fileSplit = StratifiedSplit.splitOf(ujson.read(read(frozenPath)))
  private lazy val fileCal =
    fileLabelRows.find(r => fileSplit(r(0)) == Split.CALIBRATION && r(1) == "MATCH").get
  private lazy val fileHeld =
    fileLabelRows.find(r => fileSplit(r(0)) == Split.HELD_OUT && r(1) == "MATCH").get

  private def fileRow(r: Vector[String], newLabel: String = "NON_MATCH") =
    Vector(
      r(0),
      r(1),
      newLabel,
      "ORCID records of the two sides differ",
      "https://orcid.org/TEST-ONLY",
      "2026-11-16",
      Reviewer,
      fileSplit(r(0)).toString
    )

  private def applyArgs(
      labels: Path,
      corr: Path,
      out: Path,
      extra: String*
  ): Vector[String] = applyArgsWith(frozenPath, labels, corr, out, extra*)

  private def applyArgsWith(
      manifest: Path,
      labels: Path,
      corr: Path,
      out: Path,
      extra: String*
  ): Vector[String] =
    Vector("apply-corrections") ++ verifyFlags(setup) ++ Vector(
      "--labels",
      labels.toString,
      "--corrections",
      corr.toString,
      "--split-manifest",
      manifest.toString,
      "--out",
      out.toString
    ) ++ extra

  private lazy val corrDir = Files.createDirectories(setup.dir.resolve("corrections"))
  private lazy val corrLog: Path = {
    val p = corrDir.resolve("TEST-ONLY-label-corrections.csv")
    Files.writeString(p, log(fileRow(fileCal), fileRow(fileHeld)))
    p
  }
  private lazy val v2: Path = {
    val out = corrDir.resolve("labels-v2.csv")
    val code = v7(applyArgs(setup.labels, corrLog, out))
    assertEquals(code, 0)
    out
  }

  test("apply-corrections writes a NEW labels file and a provenance manifest") {
    assert(Files.exists(v2))
    val prov = ujson.read(read(corrDir.resolve("labels-v2.provenance.json")))
    assertEquals(prov("inputLabels")("sha256").str, sha(read(setup.labels)))
    assertEquals(prov("corrections")("sha256").str, sha(read(corrLog)))
    assertEquals(prov("splitManifest")("sha256").str, sha(read(frozenPath)))
    assertEquals(prov("output")("sha256").str, sha(read(v2)))
    assertEquals(prov("originalLabelsSha256").str, sha(read(setup.labels)))
    assertEquals(prov("rowsApplied").num.toInt, 2)
    assertEquals(prov("perSplit")("CALIBRATION").num.toInt, 1)
    assertEquals(prov("perSplit")("HELD_OUT").num.toInt, 1)
    assert(prov("heldOutIndependenceRule").str.contains("text rule"))
    // the new file is a valid label file with the two labels changed and nothing else moved
    val rep = LabelFile
      .validateWith(read(v2), realQueue, java.time.Instant.now(), TestSupport.AllowTestOnly)
      .toOption
      .get
    assertEquals(rep.rejected, Vector.empty)
    val after = rep.accepted.map(l => l.pairId -> l.value.toString).toMap
    val before = fileLabelRows.map(r => r(0) -> r(1)).toMap
    assertEquals(after.keySet, before.keySet)
    assertEquals(
      after.toVector.filter((k, v) => before(k) != v).map(_._1).sorted,
      Vector(fileCal(0), fileHeld(0)).sorted
    )
    // the input labels file is untouched
    assertEquals(read(setup.labels), Csv.render(LabelFile.Header +: fileLabelRows))
  }

  test("apply-corrections never writes over its input or an existing file") {
    assert(Files.exists(v2))
    val (c1, e1) = withStderr(v7(applyArgs(setup.labels, corrLog, v2)))
    assertEquals(c1, 1, e1)
    val inPlace = corrDir.resolve("in-place.csv")
    Files.writeString(inPlace, read(setup.labels))
    val (c2, e2) = withStderr(v7(applyArgs(inPlace, corrLog, inPlace)))
    assertEquals(c2, 1, e2)
    assertEquals(read(inPlace), read(setup.labels))
  }

  test("apply-corrections refuses a DRY_RUN manifest and labels the split was not made from") {
    val out = corrDir.resolve("from-dry.csv")
    val a = applyArgs(setup.labels, corrLog, out).map(x =>
      if (x == frozenPath.toString) setup.dryRun.toString else x
    )
    val (c1, e1) = withStderr(v7(a))
    assertEquals(c1, 1, e1)
    assert(e1.contains("DRY_RUN"), e1)
    // the corrected file without its provenance cannot be corrected again
    val log2 = corrDir.resolve("second-log.csv")
    val r = fileLabelRows.filter(x => fileSplit(x(0)) == Split.CALIBRATION && x(1) == "MATCH")(1)
    Files.writeString(log2, log(fileRow(r)))
    val (c2, e2) = withStderr(
      v7(applyArgs(v2, log2, corrDir.resolve("v3.csv"), "--split-labels", setup.labels.toString))
    )
    assertEquals(c2, 1, e2)
    assert(e2.contains("--previous-provenance"), e2)
    assert(!Files.exists(corrDir.resolve("v3.csv")))
    // with the provenance of the previous correction the chain is accepted (it is replayed)
    val (c3, e3) = withStderr(
      v7(
        applyArgs(
          v2,
          log2,
          corrDir.resolve("v3.csv"),
          "--split-labels",
          setup.labels.toString,
          "--previous-provenance",
          corrDir.resolve("labels-v2.provenance.json").toString
        )
      )
    )
    assertEquals(c3, 0, e3)
    val p3 = ujson.read(read(corrDir.resolve("v3.provenance.json")))
    assertEquals(p3("originalLabelsSha256").str, sha(read(setup.labels)))
  }

  test("a corrected file that holds HELD_OUT pairs is refused by the calibration firewall") {
    val out = corrDir.resolve("cal/calibration-inputs.json")
    val (code, err) = withStderr(
      v7(
        Vector("calibration-inputs") ++ verifyFlags(setup) ++ Vector(
          "--split-labels",
          setup.labels.toString,
          "--labels",
          v2.toString,
          "--split-manifest",
          frozenPath.toString,
          "--out",
          out.toString
        )
      )
    )
    assertEquals(code, 1, err)
    assert(!Files.exists(out))
  }

  test(
    "evaluate-held-out binds the corrected file by its provenance and reports before and after"
  ) {
    val out = corrDir.resolve("heldout-corrected")
    val a = Vector("evaluate-held-out") ++ args(
      setup,
      "--split-manifest" -> frozenPath.toString,
      "--approval-record" -> setup.approval.toString,
      "--run-dir" -> runDir.toString,
      "--out-dir" -> out.toString,
      "--corrected-labels" -> v2.toString,
      "--corrections-provenance" -> corrDir.resolve("labels-v2.provenance.json").toString
    )
    val (code, err) = withStderr(v7(a))
    assertEquals(code, 0, err)
    val r = ujson.read(read(out.resolve(SplitV7Cli.ReportFile)))
    val ba = r("beforeAndAfterCorrections")
    assertEquals(ba("correctionsApplied").num.toInt, 2)
    assertEquals(ba("changedPairs").arr.map(_("pairId").str).toSet, Set(fileCal(0), fileHeld(0)))
    // the split of a corrected pair is the frozen one
    ba("changedPairs").arr.foreach(c =>
      assertEquals(c("split").str, fileSplit(c("pairId").str).toString)
    )
    assert(
      read(out.resolve(SplitV7Cli.ReportMarkdown)).contains("## Before and after label corrections")
    )
    // a provenance that does not bind the corrected file is refused
    val wrong = corrDir.resolve("heldout-unbound")
    val b = a.map(x => if (x == v2.toString) setup.labels.toString else x)
    val (c2, _) =
      withStderr(v7(b.map(x => if (x == out.toString) wrong.toString else x)))
    assertEquals(c2, 1)
    assertEquals(files(wrong), Vector.empty[String])
  }

  private def heldOutWith(corrected: Path, prov: Path, out: Path) =
    Vector("evaluate-held-out") ++ args(
      setup,
      "--split-manifest" -> frozenPath.toString,
      "--approval-record" -> setup.approval.toString,
      "--run-dir" -> runDir.toString,
      "--out-dir" -> out.toString,
      "--corrected-labels" -> corrected.toString,
      "--corrections-provenance" -> prov.toString
    )

  test("review finding 4: a hand-edited labels file with a forged provenance is refused") {
    // hand-edit one HELD_OUT label of the original file, with no correction log row at all
    val edited = corrDir.resolve("hand-edited.csv")
    Files.writeString(
      edited,
      Csv.render(
        LabelFile.Header +: fileLabelRows.map(r =>
          if (r(0) == fileHeld(0)) r.updated(1, "NON_MATCH") else r
        )
      )
    )
    def forged(corrections: ujson.Value) = ujson.Obj(
      "schema" -> LabelCorrections.ProvenanceSchema,
      "inputLabels" -> ujson
        .Obj("path" -> setup.labels.toString, "sha256" -> sha(read(setup.labels))),
      "corrections" -> corrections,
      "splitManifest" -> ujson
        .Obj("path" -> frozenPath.toString, "sha256" -> sha(read(frozenPath))),
      "previousProvenance" -> ujson.Null,
      "originalLabelsSha256" -> sha(read(setup.labels)),
      "output" -> ujson.Obj("path" -> edited.toString, "sha256" -> sha(read(edited)))
    )
    // (a) the three hashes the old check read all match, and the log is a real, valid one: the
    // replay gives labels-v2, not the hand-edited file
    val p1 = corrDir.resolve("forged-1.provenance.json")
    Files.writeString(
      p1,
      ujson.write(forged(ujson.Obj("path" -> corrLog.toString, "sha256" -> sha(read(corrLog)))))
    )
    val out = corrDir.resolve("heldout-forged")
    val (c1, e1) = withStderr(v7(heldOutWith(edited, p1, out)))
    assertEquals(c1, 1, e1)
    assert(e1.contains("not the recorded output.sha256"), e1)
    nothingWritten(out)
    // (b) a forged log that claims the HELD_OUT pair is CALIBRATION (no independence rule)
    val fakeLog = corrDir.resolve("forged-log.csv")
    Files.writeString(fakeLog, log(fileRow(fileHeld).updated(7, "CALIBRATION")))
    val p2 = corrDir.resolve("forged-2.provenance.json")
    Files.writeString(
      p2,
      ujson.write(forged(ujson.Obj("path" -> fakeLog.toString, "sha256" -> sha(read(fakeLog)))))
    )
    val (c2, e2) = withStderr(v7(heldOutWith(edited, p2, out)))
    assertEquals(c2, 1, e2)
    assert(e2.contains("does not validate on replay"), e2)
    nothingWritten(out)
    // (c) no correction log at all
    val p3 = corrDir.resolve("forged-3.provenance.json")
    Files.writeString(p3, ujson.write(forged(ujson.Null)))
    val (c3, e3) = withStderr(v7(heldOutWith(edited, p3, out)))
    assertEquals(c3, 1, e3)
    nothingWritten(out)
    // (d) a log edited after it was applied
    val logCopy = corrDir.resolve("log-copy.csv")
    Files.writeString(logCopy, read(corrLog))
    val p4 = corrDir.resolve("forged-4.provenance.json")
    Files.writeString(
      p4,
      ujson.write(forged(ujson.Obj("path" -> logCopy.toString, "sha256" -> sha(read(logCopy)))))
    )
    Files.writeString(logCopy, read(corrLog) + "\n")
    val (c4, e4) = withStderr(v7(heldOutWith(edited, p4, out)))
    assertEquals(c4, 1, e4)
    assert(e4.contains("changed"), e4)
    nothingWritten(out)
  }

  test("review finding 4: the replayed two-step chain is accepted; a forged middle link is not") {
    // v3 from the chain test above (labels-v2 -> v3); make sure it exists
    val v3 = corrDir.resolve("chain-v3.csv")
    val log3 = corrDir.resolve("chain-log-3.csv")
    val r = fileLabelRows.filter(x => fileSplit(x(0)) == Split.CALIBRATION && x(1) == "MATCH")(2)
    Files.writeString(log3, log(fileRow(r)))
    val prov2 = corrDir.resolve("labels-v2.provenance.json")
    assertEquals(
      v7(
        applyArgs(
          v2,
          log3,
          v3,
          "--split-labels",
          setup.labels.toString,
          "--previous-provenance",
          prov2.toString
        )
      ),
      0
    )
    val prov3 = corrDir.resolve("chain-v3.provenance.json")
    val out = corrDir.resolve("heldout-chain")
    val (c1, e1) = withStderr(v7(heldOutWith(v3, prov3, out)))
    assertEquals(c1, 0, e1)
    // a copy of the middle provenance whose recorded sha256 no longer matches is refused
    val p = ujson.read(read(prov3))
    val tamperedMiddle = corrDir.resolve("middle-copy.provenance.json")
    Files.writeString(tamperedMiddle, read(prov2) + " ")
    p("previousProvenance") =
      ujson.Obj("path" -> tamperedMiddle.toString, "sha256" -> sha(read(prov2)))
    val forged3 = corrDir.resolve("chain-v3-forged.provenance.json")
    Files.writeString(forged3, ujson.write(p))
    val out2 = corrDir.resolve("heldout-chain-forged")
    val (c2, e2) = withStderr(v7(heldOutWith(v3, forged3, out2)))
    assertEquals(c2, 1, e2)
    assert(e2.contains("previousProvenance"), e2)
    nothingWritten(out2)
  }

  test("review finding 3: apply-corrections refuses a flipped and rehashed split manifest") {
    // the HELD_OUT pair is relabelled CALIBRATION in a rehashed copy, so a correction that claims
    // CALIBRATION (and skips the independence rule) would match it
    val m = ujson.read(read(frozenPath))
    m("assignments").arr.foreach(r =>
      if (r("pairId").str == fileHeld(0)) r("split") = "CALIBRATION"
    )
    val bad = corrDir.resolve("flipped-rehashed-split.json")
    Files.writeString(bad, StratifiedSplit.render(rehash(m)))
    val fakeLog = corrDir.resolve("claims-calibration.csv")
    Files.writeString(
      fakeLog,
      log(fileRow(fileHeld).updated(7, "CALIBRATION").updated(3, "the model said so"))
    )
    val out = corrDir.resolve("from-flipped.csv")
    val (c1, e1) = withStderr(v7(applyArgsWith(bad, setup.labels, fakeLog, out)))
    assertEquals(c1, 1, e1)
    assert(e1.contains("did not pass full verification"), e1)
    assert(!Files.exists(out))
  }

  private def nothingWritten(dir: Path) = assertEquals(files(dir), Vector.empty[String])
}
