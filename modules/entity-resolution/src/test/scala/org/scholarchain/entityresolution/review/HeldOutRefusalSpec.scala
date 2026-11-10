package org.scholarchain.entityresolution.review

import java.io.{ByteArrayOutputStream, PrintStream}
import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*
import scala.util.Using

import org.scholarchain.entityresolution.run.ResolveCli

import TestSupport.root

/** P5-WO-09 round 15, item 3: `evaluate` refuses by default when the HELD_OUT binding is not valid,
  * and only `--allow-invalid-held-out` produces output, every artifact of which carries
  * `status = INVALID` and the reasons. All label files are TEST-ONLY synthetic fixtures in
  * temporary directories; nothing is written under `review-queue/`.
  */
class HeldOutRefusalSpec extends munit.FunSuite {

  // P5-WO-ADOPT-RULE2: the batch manifest binds the rule-1 queue it was frozen from, which is kept
  // byte for byte under review-queue-rule1/ (review-queue/ holds the adopted rule-2 queue, to which
  // no batch is bound). On the adopted queue the batch test below would also be refused for the
  // queue mismatch, which would hide the reason it checks, so this spec runs on the rule-1 queue.
  private val queuePath =
    root.resolve("modules/entity-resolution/review-queue-rule1/review-queue.jsonl")
  private val batchPath = root.resolve("modules/entity-resolution/review-queue/batch-manifest.json")
  private lazy val queueText = Files.readString(queuePath)
  private lazy val queue = QueueIO.read(queueText).toOption.get

  private def read(p: Path) = Files.readString(p, StandardCharsets.UTF_8)
  private def sha(text: String) = SourceRecords.sha256(text.getBytes(StandardCharsets.UTF_8))

  private final case class Setup(dir: Path, labels: Path, split: Path, run: Path)

  private lazy val s0: Setup = {
    val dir = Files.createTempDirectory("er-heldout")
    val labels = dir.resolve("TEST-ONLY-labels.csv")
    Files.writeString(labels, TestOnlySyntheticLabels.csv(queue))
    val split = dir.resolve("TEST-ONLY-split.json")
    assertEquals(
      TestSupport.cli(
        Vector(
          "freeze-split",
          "--queue",
          queuePath.toString,
          "--labels",
          labels.toString,
          "--out",
          split.toString
        )
      ),
      0
    )
    val runOut = dir.resolve("run-out")
    assertEquals(
      ResolveCli.exec(
        Array(
          "--repo-root",
          root.toString,
          "--queue",
          root.relativize(queuePath).toString,
          "--out-dir",
          runOut.toString
        )
      ),
      0
    )
    val run = Using.resource(Files.list(runOut))(
      _.iterator.asScala.filter(_.getFileName.toString.startsWith("run-")).next()
    )
    Setup(dir, labels, split, run)
  }

  private def copyDir(from: Path, to: Path): Unit =
    Using.resource(Files.walk(from)) { st =>
      st.iterator.asScala.foreach { p =>
        val t = to.resolve(from.relativize(p).toString)
        if (Files.isDirectory(p)) Files.createDirectories(t)
        else Files.copy(p, t)
      }
    }

  private lazy val goodLabelsSha = "sha256:" + sha(read(s0.labels))
  private lazy val goodSplitSha = "sha256:" + ujson.read(read(s0.split))("manifestSha256").str
  private val other = "sha256:" + "b" * 64

  /** A copy of the run directory whose manifest claims the given policy binding. */
  private def fabricatedRun(
      name: String,
      status: String,
      labelsSha: Option[String],
      splitSha: Option[String],
      partition: String = "CALIBRATION",
      hash: Option[String] = None
  ): Path = {
    val to = s0.dir.resolve(name)
    copyDir(s0.run, to)
    val m = ujson.read(read(to.resolve("manifest.json")))
    for ((_, p) <- m("policies").obj) {
      val cal = ujson.Obj("status" -> status, "partition" -> partition)
      labelsSha.foreach(h => cal("labelsSha256") = h)
      splitSha.foreach(h => cal("splitManifestSha256") = h)
      p("calibration") = cal
      p("status") = status
      hash.foreach(h => p("hash") = h)
    }
    Files.writeString(to.resolve("manifest.json"), ujson.write(m, indent = 2) + "\n")
    to
  }

  private def evalArgs(run: Path, out: Path, extra: Vector[String] = Vector.empty) =
    Vector(
      "--queue",
      queuePath.toString,
      "--labels",
      s0.labels.toString,
      "--split-manifest",
      s0.split.toString,
      "--run-dir",
      run.toString,
      "--out-dir",
      out.toString
    ) ++ extra

  /** Runs `f` and returns its result with everything written to `System.err`. */
  private def withStderr[T](f: => T): (T, String) = {
    val old = System.err
    val buf = new ByteArrayOutputStream()
    System.setErr(new PrintStream(buf, true, "UTF-8"))
    try {
      val r = f
      (r, buf.toString("UTF-8"))
    } finally System.setErr(old)
  }

  private def files(out: Path): Vector[String] =
    if (!Files.exists(out)) Vector.empty
    else
      Using.resource(Files.list(out))(
        _.iterator.asScala.map(_.getFileName.toString).toVector.sorted
      )

  private lazy val badSplitRunDir: Path =
    fabricatedRun("run-bad-split", "CALIBRATED", Some(goodLabelsSha), Some(other))
  private def badSplitRun(): Path = badSplitRunDir

  // ---- default: refuse ----------------------------------------------------------------------

  test(
    "default: a HELD_OUT binding mismatch is refused (nonzero exit, reason on stderr, no files)"
  ) {
    val run = badSplitRun()
    val out = s0.dir.resolve("refused")
    val (code, err) = withStderr(TestSupport.evalCli(evalArgs(run, out)))
    assertNotEquals(code, 0)
    assertEquals(code, 1)
    assert(err.contains("splitManifestSha256"), err)
    assert(err.contains("--allow-invalid-held-out"), err)
    assertEquals(files(out), Vector.empty[String], "no artifact of any name may be written")
  }

  test("default: every invalid-binding variant is refused and writes nothing") {
    val variants = Seq(
      "labels" -> (() => fabricatedRun("v-labels", "CALIBRATED", Some(other), Some(goodSplitSha))),
      "unrecorded" -> (() => fabricatedRun("v-none", "CALIBRATED", None, None)),
      "partition" -> (() =>
        fabricatedRun(
          "v-part",
          "CALIBRATED",
          Some(goodLabelsSha),
          Some(goodSplitSha),
          partition = "HELD_OUT"
        )
      ),
      "policy-hash" -> (() =>
        fabricatedRun("v-hash", "UNCALIBRATED", None, None, hash = Some("sha256:" + "c" * 64))
      )
    )
    for ((name, mk) <- variants) {
      val out = s0.dir.resolve(s"refused-$name")
      val (code, err) = withStderr(TestSupport.evalCli(evalArgs(mk(), out)))
      assertEquals(code, 1, s"$name: $err")
      assertEquals(files(out), Vector.empty[String], name)
    }
  }

  test("a valid binding still passes: exit 0, report and predictions, status VALID") {
    val out = s0.dir.resolve("valid")
    assertEquals(TestSupport.evalCli(evalArgs(s0.run, out)), 0)
    assertEquals(files(out), Vector("evaluation-report.json", "predictions.jsonl"))
    val r = ujson.read(read(out.resolve("evaluation-report.json")))
    assertEquals(r("heldOutValid").bool, true)
    assertEquals(r("status").str, "VALID")
    assertEquals(r("invalidReasons").arr.size, 0)
  }

  // ---- --allow-invalid-held-out ------------------------------------------------------------

  /** Keys the marker adds to a container object; they are not child nodes. */
  private val MetaKeys = Set("status", "invalidReasons")

  private def jsonNodes(v: ujson.Value): Iterator[ujson.Value] = v match {
    case o: ujson.Obj => Iterator(o) ++ o.value.valuesIterator.flatMap(jsonNodes)
    case a: ujson.Arr => Iterator(a) ++ a.value.iterator.flatMap(jsonNodes)
    case other        => Iterator(other)
  }

  test("--allow-invalid-held-out: distinct exit code, INVALID everywhere, never the valid names") {
    val run = badSplitRun()
    val out = s0.dir.resolve("diagnostic")
    val (code, err) =
      withStderr(TestSupport.evalCli(evalArgs(run, out, Vector("--allow-invalid-held-out"))))
    assertEquals(code, 3, err)
    assert(err.contains("INVALID"), err)
    val names = files(out)
    assert(!names.contains("evaluation-report.json"), names.toString)
    assert(!names.contains("predictions.jsonl"), names.toString)
    assertEquals(names, Vector("evaluation-report.INVALID.json", "predictions.INVALID.jsonl"))

    val r = ujson.read(read(out.resolve("evaluation-report.INVALID.json")))
    assertEquals(r("status").str, "INVALID")
    assertEquals(r("heldOutValid").bool, false)
    assert(r("invalidReasons").arr.nonEmpty)
    assert(
      r("invalidReasons").arr.exists(_.str.contains("splitManifestSha256")),
      r("invalidReasons").toString
    )
    for (sp <- Seq("CALIBRATION", "HELD_OUT"); t <- Seq("RESEARCHER_IDENTITY", "WORK")) {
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
    // B3: EVERY JSON object under `results` and under the sensitivity subtree is marked, whatever
    // keys it has (candidateGeneration, by-path containers, sensitivity task nodes and rows)
    for (k <- Seq("results", "calibrationThresholdSensitivity")) {
      val bare = jsonNodes(r(k)).collect {
        case o: ujson.Obj
            if !o.value.get("status").exists(_.strOpt.contains("INVALID")) ||
              !o.value.contains("invalidReasons") =>
          o
      }.size
      assertEquals(bare, 0, s"$k holds objects without status = INVALID")
    }
    assert(r("calibrationThresholdSensitivity")("RESEARCHER_IDENTITY")("rows").arr.nonEmpty)

    val lines =
      read(out.resolve("predictions.INVALID.jsonl")).linesIterator.filter(_.nonEmpty).toVector
    assert(lines.size > 2)
    for (l <- lines) {
      val j = ujson.read(l)
      assertEquals(j("status").str, "INVALID", l.take(160))
      assert(j("invalidReasons").arr.nonEmpty, l.take(160))
    }
    assertEquals(ujson.read(lines.head)("kind").str, "header")
  }

  test("--allow-invalid-held-out on a VALID binding writes the ordinary, VALID files (exit 0)") {
    val out = s0.dir.resolve("allow-but-valid")
    assertEquals(TestSupport.evalCli(evalArgs(s0.run, out, Vector("--allow-invalid-held-out"))), 0)
    assertEquals(files(out), Vector("evaluation-report.json", "predictions.jsonl"))
    assertEquals(ujson.read(read(out.resolve("evaluation-report.json")))("status").str, "VALID")
  }

  test("a later valid run into the same directory is not blocked by an earlier diagnostic") {
    val out = s0.dir.resolve("diag-then-valid")
    val (c1, _) = withStderr(
      TestSupport.evalCli(evalArgs(badSplitRun(), out, Vector("--allow-invalid-held-out")))
    )
    assertEquals(c1, 3)
    assertEquals(TestSupport.evalCli(evalArgs(s0.run, out)), 0)
    assertEquals(
      files(out).sorted,
      Vector(
        "evaluation-report.INVALID.json",
        "evaluation-report.json",
        "predictions.INVALID.jsonl",
        "predictions.jsonl"
      )
    )
  }

  // ---- batch binding -------------------------------------------------------------------------

  test("a supplied batch manifest for a split that was not frozen with one is invalid, not valid") {
    val out = s0.dir.resolve("unbound-batch")
    val args = evalArgs(s0.run, out, Vector("--batch-manifest", batchPath.toString))
    val (code, err) = withStderr(TestSupport.evalCli(args))
    assertEquals(code, 1, err)
    assertEquals(files(out), Vector.empty[String])
    val out2 = s0.dir.resolve("unbound-batch-diag")
    val (code2, _) = withStderr(
      TestSupport.evalCli(
        evalArgs(
          s0.run,
          out2,
          Vector("--batch-manifest", batchPath.toString, "--allow-invalid-held-out")
        )
      )
    )
    assertEquals(code2, 3)
    val r = ujson.read(read(out2.resolve("evaluation-report.INVALID.json")))
    assert(r("invalidReasons").arr.exists(_.str.contains("batch")), r("invalidReasons").toString)
  }

  // ---- candidate-recall -------------------------------------------------------------------------

  test("candidate-recall applies the same default refusal and the same diagnostic flag") {
    val d = root.resolve("modules/entity-resolution/src/test/resources/phase4-sample")
    def args(run: Path, out: Path, extra: Vector[String] = Vector.empty) = Vector(
      "candidate-recall",
      "--queue",
      queuePath.toString,
      "--labels",
      s0.labels.toString,
      "--split-manifest",
      s0.split.toString,
      "--works",
      d.resolve("selected-works.jsonl").toString,
      "--match-candidates",
      d.resolve("match-candidates.jsonl").toString,
      "--run-dir",
      run.toString,
      "--out-dir",
      out.toString
    ) ++ extra
    val bad = badSplitRun()
    val out = s0.dir.resolve("cr-refused")
    val (code, err) = withStderr(TestSupport.cli(args(bad, out)))
    assertEquals(code, 1, err)
    assertEquals(files(out), Vector.empty[String])
    val out2 = s0.dir.resolve("cr-diag")
    val (code2, _) =
      withStderr(TestSupport.cli(args(bad, out2, Vector("--allow-invalid-held-out"))))
    assertEquals(code2, 3)
    assertEquals(files(out2), Vector("candidate-recall-report.INVALID.json"))
    val j = ujson.read(read(out2.resolve("candidate-recall-report.INVALID.json")))
    assertEquals(j("status").str, "INVALID")
    assert(j("invalidReasons").arr.nonEmpty)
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
