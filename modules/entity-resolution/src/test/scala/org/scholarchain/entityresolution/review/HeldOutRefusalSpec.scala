package org.scholarchain.entityresolution.review

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}

import TestSupport.root
import V7TestFixtures.{
  fabricatedRun,
  files,
  full,
  fullOutput,
  fullVerified,
  heldOut,
  labelsBinding,
  libEvaluate,
  reportOf,
  runDir,
  splitBinding
}

/** P5-WO-09 round 15, item 3, migrated in P13B-A3a (human decision D-C (b)) onto the `/7` path. An
  * invalid HELD_OUT binding is REFUSED by `evaluate-held-out` (exit 1, the reasons on stderr,
  * nothing written; that command has no diagnostic mode), and at library level
  * `EvaluationTool.evaluate` returns only `*.INVALID.*` artifacts, every one of which carries
  * `status = INVALID` and the reasons. The `--allow-invalid-held-out` diagnostic (exit 3) went with
  * the retired `evaluate` command. All label files are TEST-ONLY synthetic fixtures in temporary
  * directories; nothing is written under `review-queue/`.
  */
class HeldOutRefusalSpec extends munit.FunSuite {
  // P13B-A3a: the first test of a JVM builds the shared TEST-ONLY /7 fixtures (dry runs, freezes
  // and a resolver run), which can take longer than the 30 s default
  override val munitTimeout = scala.concurrent.duration.Duration(300, "s")

  private val batchPath = root.resolve("modules/entity-resolution/review-queue/batch-manifest.json")

  private def read(p: Path) = Files.readString(p, StandardCharsets.UTF_8)

  private lazy val goodLabelsSha = labelsBinding(full)
  private lazy val goodSplitSha = splitBinding(full)
  private val other = "sha256:" + "b" * 64

  private def fabricated(
      name: String,
      status: String,
      labelsSha: Option[String],
      splitSha: Option[String],
      partition: String = "CALIBRATION",
      hash: Option[String] = None
  ): Path =
    fabricatedRun(runDir, full.dir.resolve(name), status, labelsSha, splitSha, partition, hash)

  private lazy val badSplitRunDir: Path =
    fabricated("hor-run-bad-split", "CALIBRATED", Some(goodLabelsSha), Some(other))

  // ---- default: refuse ----------------------------------------------------------------------

  test(
    "default: a HELD_OUT binding mismatch is refused (nonzero exit, reason on stderr, no files)"
  ) {
    val out = full.dir.resolve("hor-refused")
    val (code, err) = heldOut(full, badSplitRunDir, out)
    assertEquals(code, 1, err)
    assert(err.contains("HELD_OUT binding INVALID"), err)
    assert(err.contains("splitManifestSha256"), err)
    // review round 3 finding 3: the refusal advises no flag (there is no diagnostic flag)
    assert(!err.contains("--allow-invalid-held-out"), err)
    assertEquals(files(out), Vector.empty[String], "no artifact of any name may be written")
  }

  test("default: every invalid-binding variant is refused and writes nothing") {
    val variants = Seq(
      "labels" -> (() => fabricated("hor-v-labels", "CALIBRATED", Some(other), Some(goodSplitSha))),
      "unrecorded" -> (() => fabricated("hor-v-none", "CALIBRATED", None, None)),
      "partition" -> (() =>
        fabricated(
          "hor-v-part",
          "CALIBRATED",
          Some(goodLabelsSha),
          Some(goodSplitSha),
          partition = "HELD_OUT"
        )
      ),
      "policy-hash" -> (() =>
        fabricated("hor-v-hash", "UNCALIBRATED", None, None, hash = Some("sha256:" + "c" * 64))
      )
    )
    for ((name, mk) <- variants) {
      val run = mk()
      val out = full.dir.resolve(s"hor-refused-$name")
      val (code, err) = heldOut(full, run, out)
      assertEquals(code, 1, s"$name: $err")
      assertEquals(files(out), Vector.empty[String], name)
      // the library returns only the INVALID-named artifacts for the same run
      val o = libEvaluate(full, fullVerified, run).fold(e => fail(e), identity)
      assert(!o.valid, name)
      assertEquals(
        o.files.keySet,
        Set(EvaluationTool.InvalidReportFile, EvaluationTool.InvalidPredictionsFile),
        name
      )
    }
  }

  test("a valid binding still passes: exit 0, report, status VALID") {
    val out = full.dir.resolve("hor-valid")
    val (code, err) = heldOut(full, runDir, out)
    assertEquals(code, 0, err)
    assertEquals(files(out), Vector(SplitV7Cli.ReportFile, SplitV7Cli.ReportMarkdown))
    val r = reportOf(fullOutput)
    assertEquals(r("heldOutValid").bool, true)
    assertEquals(r("status").str, "VALID")
    assertEquals(r("invalidReasons").arr.size, 0)
    assert(fullOutput.valid)
  }

  // ---- INVALID marking (library) --------------------------------------------------------------

  /** Keys the marker adds to a container object; they are not child nodes. */
  private val MetaKeys = Set("status", "invalidReasons")

  private def jsonNodes(v: ujson.Value): Iterator[ujson.Value] = v match {
    case o: ujson.Obj => Iterator(o) ++ o.value.valuesIterator.flatMap(jsonNodes)
    case a: ujson.Arr => Iterator(a) ++ a.value.iterator.flatMap(jsonNodes)
    case other        => Iterator(other)
  }

  test("an invalid binding: INVALID everywhere, never the valid names (library)") {
    val o = libEvaluate(full, fullVerified, badSplitRunDir).fold(e => fail(e), identity)
    assert(!o.valid)
    assert(o.invalidReasons.exists(_.contains("splitManifestSha256")), o.invalidReasons.toString)
    val names = o.files.keySet.toVector.sorted
    assert(!names.contains(EvaluationTool.ReportFile), names.toString)
    assert(!names.contains(EvaluationTool.PredictionsFile), names.toString)
    assertEquals(names, Vector("evaluation-report.INVALID.json", "predictions.INVALID.jsonl"))

    val r = ujson.read(o.files("evaluation-report.INVALID.json"))
    assertEquals(r("status").str, "INVALID")
    assertEquals(r("heldOutValid").bool, false)
    assert(r("invalidReasons").arr.nonEmpty)
    assert(
      r("invalidReasons").arr.exists(_.str.contains("splitManifestSha256")),
      r("invalidReasons").toString
    )
    assert(!r("results").obj.contains("CALIBRATION"), r("results").obj.keys.toString)
    for (sp <- Seq("HELD_OUT"); t <- Seq("RESEARCHER_IDENTITY", "WORK")) {
      val sec = r("results")(sp)(t)
      assertEquals(sec("status").str, "INVALID", s"$sp/$t")
      assert(sec("invalidReasons").arr.nonEmpty, s"$sp/$t")
      // every metrics block inside the section carries the marker: overall, each byPath stratum,
      // the guard breakouts and the error lists
      assertEquals(sec("overall")("status").str, "INVALID")
      // the by-path containers are marked themselves (P5-WO-26, B3); their strata are the objects
      for (k <- Seq("byPath", "byPathExcludingCrossScriptGuard")) {
        assertEquals(sec(k)("status").str, "INVALID", k)
        for ((_, st) <- sec(k).obj.filterNot(e => MetaKeys.contains(e._1)))
          assertEquals(st("status").str, "INVALID")
      }
      assertEquals(sec("candidateGeneration")("status").str, "INVALID", s"$sp/$t")
      assertEquals(sec("crossScriptGuardHeld")("status").str, "INVALID")
      for (k <- Seq("falsePositives", "falseNegatives", "abstainOrConflictMisses"))
        assertEquals(sec(k)("status").str, "INVALID", k)
    }
    // every stratum-like node (it has a `confusion`) in the report is marked
    val unmarked = jsonNodes(r).collect {
      case o: ujson.Obj if o.value.contains("confusion") && !o.value.contains("status") => o
    }.size
    assertEquals(unmarked, 0)
    // B3: EVERY JSON object under `results` and under the sensitivity subtree is marked
    for (k <- Seq("results", "calibrationThresholdSensitivity")) {
      val bare = jsonNodes(r(k)).collect {
        case o: ujson.Obj
            if !o.value.get("status").exists(_.strOpt.contains("INVALID")) ||
              !o.value.contains("invalidReasons") =>
          o
      }.size
      assertEquals(bare, 0, s"$k holds objects without status = INVALID")
    }
    // the sensitivity table is withheld; its marker object is marked INVALID too
    assert(r("calibrationThresholdSensitivity")("withheld").bool)
    assert(!EvaluationTool.passesGate(r))

    val lines = o.files("predictions.INVALID.jsonl").linesIterator.filter(_.nonEmpty).toVector
    assert(lines.size > 2)
    for (l <- lines) {
      val j = ujson.read(l)
      assertEquals(j("status").str, "INVALID", l.take(160))
      assert(j("invalidReasons").arr.nonEmpty, l.take(160))
    }
    assertEquals(ujson.read(lines.head)("kind").str, "header")
  }

  test("a VALID binding gives the ordinary, VALID artifacts (library)") {
    assertEquals(
      fullOutput.files.keySet,
      Set(EvaluationTool.ReportFile, EvaluationTool.PredictionsFile)
    )
    assertEquals(reportOf(fullOutput)("status").str, "VALID")
    assert(EvaluationTool.passesGate(reportOf(fullOutput)))
  }

  // P13B-A3a: the former "a later valid run is not blocked by an earlier diagnostic" has no
  // diagnostic writer left; the /7 rule is that a refusal writes nothing, so a later valid run into
  // the same directory writes exactly the ordinary report
  test("a refused run leaves the directory empty; a later valid run into it writes the report") {
    val out = full.dir.resolve("hor-refused-then-valid")
    assertEquals(heldOut(full, badSplitRunDir, out)._1, 1)
    assertEquals(files(out), Vector.empty[String])
    assertEquals(heldOut(full, runDir, out)._1, 0)
    assertEquals(files(out), Vector(SplitV7Cli.ReportFile, SplitV7Cli.ReportMarkdown))
  }

  test("evaluate-held-out has no diagnostic flag: --allow-invalid-held-out is a usage error") {
    val out = full.dir.resolve("hor-no-diagnostic")
    val args =
      V7TestFixtures.heldOutArgs(full, badSplitRunDir, out) :+ "--allow-invalid-held-out"
    val (code, err) = V7TestFixtures.withStderr(V7TestFixtures.v7(args, full.approvalRoot))
    assertEquals(code, 2, err)
    assert(err.contains("usage error"), err)
    assertEquals(files(out), Vector.empty[String])
  }

  // ---- batch binding -------------------------------------------------------------------------

  test("a supplied batch manifest for a split that was not frozen with one is invalid, not valid") {
    // a /7 manifest records no batchManifestSha256, so a supplied batch can never be bound
    assert(!ujson.read(read(full.frozen)).obj.contains("batchManifestSha256"))
    val o = libEvaluate(full, fullVerified, runDir, batch = Some(read(batchPath)))
      .fold(e => fail(e), identity)
    assert(!o.valid)
    assertEquals(
      o.files.keySet,
      Set(EvaluationTool.InvalidReportFile, EvaluationTool.InvalidPredictionsFile)
    )
    val r = reportOf(o)
    assert(r("invalidReasons").arr.exists(_.str.contains("batch")), r("invalidReasons").toString)
  }

  // ---- candidate-recall (library) ---------------------------------------------------------------

  test("candidate-recall applies the same binding: an invalid one is INVALID on every object") {
    val d = root.resolve("modules/entity-resolution/src/test/resources/phase4-sample")
    val in = EvaluationTool
      .prepareLabelsOnly(
        read(full.queue),
        read(full.labels),
        fullVerified,
        java.time.Instant.now(),
        TestSupport.AllowTestOnly
      )
      .fold(e => fail(e), identity)
    val (j, reasons) = CandidateRecallTool
      .report(
        in,
        read(full.queue),
        read(d.resolve("selected-works.jsonl")),
        read(d.resolve("match-candidates.jsonl")),
        None,
        Some(read(badSplitRunDir.resolve("manifest.json"))),
        ujson.Obj()
      )
      .fold(e => fail(e), identity)
    assert(reasons.nonEmpty)
    assertEquals(j("status").str, "INVALID")
    assert(j("invalidReasons").arr.nonEmpty)
    assert(!EvaluationTool.passesGate(j))
    for (
      (_, sp) <- j("results").obj.filterNot(e => MetaKeys.contains(e._1));
      (_, sec) <- sp.obj.filterNot(e => MetaKeys.contains(e._1))
    ) assertEquals(sec("status").str, "INVALID")
    // B3: the partition containers and every object below them are marked too
    val bare = jsonNodes(j("results")).collect {
      case o: ujson.Obj if !o.value.get("status").exists(_.strOpt.contains("INVALID")) => o
    }.size
    assertEquals(bare, 0)
  }
}
