package org.scholarchain.entityresolution.review

import java.io.{ByteArrayOutputStream, PrintStream}
import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}

import scala.util.Try

import TestSupport.root
import V7TestFixtures.{copyDir, heldOut, rehash, runDir, setup, setupVerified, withStderr}

/** P5-WO-17 (review round 11, module items 1 to 4). P13B-A3a (human decision D-C (b)): the `/6`
  * `check-split` and `SplitDesign.verify` parts stay (history verification); the evaluation parts
  * run on the `/7` path (`evaluate-held-out`, and the candidate-recall LIBRARY for the run-manifest
  * rule of the retired `candidate-recall` command). TEST-ONLY synthetic labels in temporary
  * directories.
  */
class Wo17ReviewSpec extends munit.FunSuite {
  // P13B-A3a: the first test of a JVM builds the shared TEST-ONLY /7 fixtures (dry runs, freezes
  // and a resolver run), which can take longer than the 30 s default
  override val munitTimeout = scala.concurrent.duration.Duration(300, "s")

  private val queuePath = root.resolve("modules/entity-resolution/review-queue/review-queue.jsonl")
  private lazy val queueText = Files.readString(queuePath)
  private lazy val queue = QueueIO.read(queueText).toOption.get
  private def read(p: Path) = Files.readString(p, StandardCharsets.UTF_8)
  private def sha(t: String) = SourceRecords.sha256(t.getBytes(StandardCharsets.UTF_8))

  private lazy val dir = Files.createTempDirectory("er-wo17")
  private lazy val labelsText = TestOnlySyntheticLabels.csv(queue)
  private lazy val labels: Path = {
    val p = dir.resolve("TEST-ONLY-labels.csv")
    Files.writeString(p, labelsText)
    p
  }
  private lazy val accepted: Vector[Label] =
    LabelFile
      .validateWith(labelsText, queue, java.time.Instant.now(), TestSupport.AllowTestOnly)
      .fold(e => fail(e), _.accepted)
  private lazy val split: Path = {
    val p = dir.resolve("TEST-ONLY-split.json")
    assertEquals(
      TestSupport.cli(
        Vector(
          "freeze-split",
          "--queue",
          queuePath.toString,
          "--labels",
          labels.toString,
          "--out",
          p.toString
        )
      ),
      0
    )
    p
  }

  private val works = root.resolve("modules/entity-resolution/src/test/resources/phase4-sample")

  /** A fully self-consistent manifest: assignments RECOMPUTED for (seed, pct) and re-hashed. */
  private def consistent(name: String, seed: String, pct: Int): Path = {
    val m = SplitDesign.manifest(
      SplitDesign.assign(accepted, queue, seed, pct),
      accepted,
      sha(queueText),
      sha(labelsText),
      seed,
      pct,
      queue
    )
    val p = dir.resolve(name)
    Files.writeString(p, ujson.write(m, indent = 2) + "\n")
    p
  }

  private def written(d: Path): Boolean = Files.exists(d) && Files.list(d).iterator.hasNext

  // ---- item 1 -----------------------------------------------------------------------------------

  test("1: a self-consistent re-hashed split with another seed or percent is refused everywhere") {
    val frozen = ujson.read(read(split))
    assertEquals(frozen("seed").str, SplitDesign.Seed)
    assertEquals(frozen("calibrationPercent").num.toInt, SplitDesign.CalibrationPercent)
    val cases = Seq(
      ("seed", "another-seed/v9", SplitDesign.CalibrationPercent),
      ("pct50", SplitDesign.Seed, 50),
      ("pct0", SplitDesign.Seed, 0),
      ("pct100", SplitDesign.Seed, 100),
      ("pct101", SplitDesign.Seed, 101),
      ("pctm1", SplitDesign.Seed, -1)
    )
    for ((n, seed, pct) <- cases) {
      val p = consistent(s"w17-$n.json", seed, pct)
      // check-split lists its problems on stdout and exits 1; nothing goes to stderr
      val stdout = new ByteArrayOutputStream()
      val (c, err) = withStderr(
        scala.Console.withOut(new PrintStream(stdout, true, "UTF-8"))(
          TestSupport.cli(
            Vector(
              "check-split",
              "--queue",
              queuePath.toString,
              "--labels",
              labels.toString,
              "--manifest",
              p.toString
            )
          )
        )
      )
      assertEquals(c, 1, n)
      assertEquals(err, "", n)
      val printed = stdout.toString("UTF-8")
      assert(printed.contains("seed") || printed.contains("calibrationPercent"), s"$n: $printed")
      val problems = SplitDesign.verify(
        ujson.read(read(p)),
        accepted,
        queue,
        sha(labelsText),
        sha(queueText)
      )
      assert(problems.exists(x => x.contains("seed") || x.contains("calibrationPercent")), n)
      // the retired commands refuse it outright (D-C (b)), writing nothing
      val eo = dir.resolve(s"w17-eval-$n")
      val e = withStderr(
        TestSupport.evalCli(
          Vector("--split-manifest", p.toString, "--out-dir", eo.toString)
        )
      )
      assertEquals(e._1, 1, n)
      assert(e._2.contains("pre-/7 history split"), e._2)
      assert(!written(eo), s"$n evaluate wrote output")
      val co = dir.resolve(s"w17-cr-$n")
      assertEquals(
        withStderr(
          TestSupport.cli(
            Vector("candidate-recall", "--split-manifest", p.toString, "--out-dir", co.toString)
          )
        )._1,
        1,
        n
      )
      assert(!written(co), s"$n candidate-recall wrote output")
    }
    // the frozen 60/40 split itself still passes check-split
    val ok = consistent("w17-ok.json", SplitDesign.Seed, SplitDesign.CalibrationPercent)
    assertEquals(
      SplitDesign.verify(ujson.read(read(ok)), accepted, queue, sha(labelsText), sha(queueText)),
      Vector.empty[String]
    )
  }

  test("1 (/7): a self-consistent re-hashed FROZEN /7 split with another seed or algorithm") {
    for (
      (n, f) <- Seq[(String, ujson.Obj => Unit)](
        "seed" -> (o => o("seed") = "another-seed/v9"),
        "algorithm" -> (o => o("algorithm") = "another-algorithm/1")
      )
    ) {
      val m = ujson.read(read(setup.frozen)).asInstanceOf[ujson.Obj]
      f(m)
      val p = dir.resolve(s"w17-v7-$n.json")
      Files.writeString(p, StratifiedSplit.render(rehash(m)))
      val out = dir.resolve(s"w17-v7-eval-$n")
      val (c, err) = heldOut(setup.copy(frozen = p), runDir, out)
      assertEquals(c, 1, s"$n: $err")
      assert(err.contains(n), s"$n: $err")
      assert(!written(out), s"$n wrote output")
    }
  }

  // ---- item 2 -----------------------------------------------------------------------------------

  private def badRun(name: String, manifest: Option[String]): Path = {
    val bad = dir.resolve(name)
    copyDir(runDir, bad)
    manifest.foreach(t => Files.writeString(bad.resolve("manifest.json"), t))
    bad
  }

  private lazy val labelsInputs = EvaluationTool
    .prepareLabelsOnly(
      read(setup.queue),
      read(setup.labels),
      setupVerified,
      java.time.Instant.now(),
      TestSupport.AllowTestOnly
    )
    .fold(e => fail(e), identity)

  test("2: a truncated, non-JSON or wrong-typed run manifest is a clean refusal, nothing written") {
    val good = read(runDir.resolve("manifest.json"))
    def mut(f: ujson.Obj => Unit): String = {
      val m = ujson.read(good).asInstanceOf[ujson.Obj]
      f(m); ujson.write(m)
    }
    val variants = Seq[(String, String)](
      "truncated" -> good.take(good.length / 2),
      "nonjson" -> "this is not json",
      "empty" -> "",
      "array" -> "[]",
      "runId-num" -> mut(_("runId") = 5),
      "no-runId" -> mut(m => { m.value.remove("runId"); () }),
      "input-str" -> mut(_("input") = "x"),
      "input-sha-num" -> mut(_("input") = ujson.Obj("sha256" -> 7)),
      "no-input" -> mut(m => { m.value.remove("input"); () }),
      "labelsRead-str" -> mut(_("labelsRead") = "yes"),
      "policies-str" -> mut(_("policies") = "x"),
      "policy-hash-num" -> mut(m => m("policies").obj.values.foreach(_("hash") = 3))
    )
    for ((n, text) <- variants) {
      val bad = badRun(s"w17-run-$n", Some(text))
      val eo = dir.resolve(s"w17-run-eval-$n")
      val r = Try(heldOut(setup, bad, eo))
      assert(r.isSuccess, s"evaluate-held-out $n threw ${r.failed.toOption}")
      assertEquals(r.get._1, 1, s"evaluate-held-out $n: ${r.get._2}")
      assert(r.get._2.nonEmpty, s"evaluate-held-out $n printed no message")
      assert(!written(eo), s"evaluate-held-out $n wrote output")
      // round 16 F6: no skip. Every bad run is refused by the candidate-recall library too: the
      // shape by runManifestShape (Left), a wrong policy record by the binding (INVALID reasons)
      val c = Try(
        CandidateRecallTool.report(
          labelsInputs,
          read(setup.queue),
          read(works.resolve("selected-works.jsonl")),
          read(works.resolve("match-candidates.jsonl")),
          None,
          Some(text),
          ujson.Obj()
        )
      )
      assert(c.isSuccess, s"candidate-recall report $n threw ${c.failed.toOption}")
      assert(c.get.fold(_ => true, _._2.nonEmpty), s"candidate-recall report $n accepted: ${c.get}")
    }
  }

  // ---- item 3 -----------------------------------------------------------------------------------

  test("3: passesGate requires heldOutValid to be PRESENT and the JSON boolean true") {
    def g(s: String) = EvaluationTool.passesGate(ujson.read(s))
    assert(g("""{"status":"VALID","heldOutValid":true,"invalidReasons":[]}"""))
    assert(g("""{"status":"VALID","heldOutValid":true}"""))
    assert(!g("""{"status":"VALID"}"""))
    assert(!g("""{"status":"VALID","invalidReasons":[]}"""))
    assert(!g("""{"status":"VALID","heldOutValid":null}"""))
  }

  // ---- item 4 -----------------------------------------------------------------------------------

  // P13B-A3a: the candidate-recall half (its input reads) went with the retired command
  test(
    "4: an unreadable --queue/--labels/--rule2-labels/--split-manifest/--run-dir is exit 2; refusal stays 1"
  ) {
    val out = dir.resolve("w17-unread")
    val nope = dir.resolve("does-not-exist")
    for (
      (flag, s) <- Seq(
        "--queue" -> setup.copy(queue = nope),
        "--labels" -> setup.copy(labels = nope),
        "--rule2-labels" -> setup.copy(rule2 = nope),
        "--split-manifest" -> setup.copy(frozen = nope)
      )
    ) {
      val (c, err) = heldOut(s, runDir, out)
      assertEquals(c, 2, s"evaluate-held-out $flag: $err")
      assert(err.nonEmpty)
    }
    val (c2, e2) = heldOut(setup, nope, out)
    assertEquals(c2, 2, s"evaluate-held-out --run-dir: $e2")
    assert(!written(out))
    // refusal by validation or binding stays 1: label file that no longer matches the split
    val other = dir.resolve("w17-other-labels.csv")
    Files.writeString(other, read(setup.labels).replace("MATCH", "NON_MATCH"))
    val (c3, e3) = heldOut(setup.copy(labels = other), runDir, out)
    assertEquals(c3, 1, e3)
    assert(!written(out))
  }
}
