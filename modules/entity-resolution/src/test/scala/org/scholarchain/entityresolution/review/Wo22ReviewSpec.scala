package org.scholarchain.entityresolution.review

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}

import scala.util.Try

import TestSupport.root
import V7TestFixtures.{copyDir, heldOut, runDir, setup, setupVerified}

/** P5-WO-22 (shared labelsRead check; missing manifest and directory-as-file are exit 2), migrated
  * in P13B-A3a (human decision D-C (b)) onto the `/7` path: `evaluate-held-out` for the command
  * rules, the candidate-recall LIBRARY (`CandidateRecallTool.report`) for the run-manifest rule of
  * the retired `candidate-recall` command. TEST-ONLY synthetic labels in temporary directories.
  */
class Wo22ReviewSpec extends munit.FunSuite {
  // P13B-A3a: the first test of a JVM builds the shared TEST-ONLY /7 fixtures (dry runs, freezes
  // and a resolver run), which can take longer than the 30 s default
  override val munitTimeout = scala.concurrent.duration.Duration(300, "s")

  private def read(p: Path) = Files.readString(p, StandardCharsets.UTF_8)

  private lazy val dir = Files.createTempDirectory("er-wo22")
  private val works = root.resolve("modules/entity-resolution/src/test/resources/phase4-sample")

  private def written(d: Path): Boolean = Files.exists(d) && Files.list(d).iterator.hasNext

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

  /** The candidate-recall library report with the run manifest `text`. */
  private def crReport(text: String) =
    CandidateRecallTool.report(
      labelsInputs,
      read(setup.queue),
      read(works.resolve("selected-works.jsonl")),
      read(works.resolve("match-candidates.jsonl")),
      None,
      Some(text),
      ujson.Obj()
    )

  test("labelsRead that is not absent or boolean false is refused by BOTH paths, nothing written") {
    val good = ujson.read(read(runDir.resolve("manifest.json"))).asInstanceOf[ujson.Obj]
    def withLR(v: ujson.Value): String = {
      val m = ujson.read(ujson.write(good)).asInstanceOf[ujson.Obj]
      m("labelsRead") = v; ujson.write(m)
    }
    val variants = Seq[(String, ujson.Value)](
      "str" -> ujson.Str("yes"),
      "str-false" -> ujson.Str("false"),
      "true" -> ujson.True,
      "num" -> ujson.Num(0),
      "null" -> ujson.Null,
      "arr" -> ujson.Arr()
    )
    for ((n, v) <- variants) {
      val bad = badRun(s"w22-run-$n", Some(withLR(v)))
      val eo = dir.resolve(s"w22-eval-$n")
      val (code, err) = heldOut(setup, bad, eo)
      assertEquals(code, 1, s"evaluate-held-out $n: $err")
      assert(err.contains("labelsRead"), s"evaluate-held-out $n message: $err")
      assert(!written(eo), s"evaluate-held-out $n wrote")
      val c = crReport(withLR(v))
      assert(c.left.exists(_.contains("labelsRead")), s"candidate-recall report $n: $c")
    }
    // boolean false and an absent key are still accepted by both
    val absent = {
      val m = ujson.read(ujson.write(good)).asInstanceOf[ujson.Obj]
      m.value.remove("labelsRead"); ujson.write(m)
    }
    for ((n, t) <- Seq("false" -> withLR(ujson.False), "absent" -> absent)) {
      val bad = badRun(s"w22-ok-$n", Some(t))
      val eo = dir.resolve(s"w22-ok-eval-$n")
      // round 16 F7: the labelsRead value does not refuse a valid run; the exit code is exact
      val (code, err) = heldOut(setup, bad, eo)
      assertEquals(code, 0, s"evaluate-held-out $n: $err")
      assert(written(eo), s"evaluate-held-out $n wrote nothing")
      val c = crReport(t)
      assert(c.exists(_._2.isEmpty), s"candidate-recall report $n: $c")
    }
  }

  test("runManifestShape itself refuses a non-false labelsRead") {
    val ok =
      """{"runId":"r","manifestSchemaVersion":"resolution-manifest-v2","input":{"sha256":"x"}}"""
    assert(EvaluationTool.runManifestShape(ok).isRight)
    assert(
      EvaluationTool
        .runManifestShape(
          """{"runId":"r","manifestSchemaVersion":"resolution-manifest-v2","input":{"sha256":"x"},"labelsRead":false}"""
        )
        .isRight
    )
    for (v <- Seq("true", "\"no\"", "0", "null"))
      assert(
        EvaluationTool
          .runManifestShape(
            s"""{"runId":"r","manifestSchemaVersion":"resolution-manifest-v2","input":{"sha256":"x"},"labelsRead":$v}"""
          )
          .isLeft,
        v
      )
  }

  // P13B-A3a: the candidate-recall half (its --run-dir read) went with the retired command
  test("a --run-dir without manifest.json is exit 2 in evaluate-held-out, nothing written") {
    val bad = badRun("w22-no-manifest", None)
    Files.delete(bad.resolve("manifest.json"))
    val eo = dir.resolve("w22-nm-eval")
    val (code, err) = heldOut(setup, bad, eo)
    assertEquals(code, 2, err)
    assert(err.contains("manifest.json"), err)
    assert(!written(eo))
  }

  test("a directory passed as a file input flag, or a file as --run-dir, is exit 2") {
    val d = dir.resolve("w22-a-directory")
    Files.createDirectories(d)
    val out = dir.resolve("w22-dir-out")
    for (
      (flag, s) <- Seq(
        "--queue" -> setup.copy(queue = d),
        "--labels" -> setup.copy(labels = d),
        "--rule2-labels" -> setup.copy(rule2 = d),
        "--split-manifest" -> setup.copy(frozen = d)
      )
    ) {
      val r = Try(heldOut(s, runDir, out))
      assert(r.isSuccess, s"evaluate-held-out $flag threw ${r.failed.toOption}")
      assertEquals(r.get._1, 2, s"evaluate-held-out $flag: ${r.get._2}")
    }
    assertEquals(heldOut(setup, setup.labels, out)._1, 2, "evaluate-held-out --run-dir is a file")
    assert(!written(out))
  }
}
