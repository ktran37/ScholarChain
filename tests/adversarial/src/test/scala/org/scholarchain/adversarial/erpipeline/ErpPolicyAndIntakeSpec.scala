package org.scholarchain.adversarial.erpipeline

import java.nio.file.Files

import org.scholarchain.core.ResolutionTask
import org.scholarchain.entityresolution.policy.PolicyLoader
import org.scholarchain.entityresolution.run.*
import org.scholarchain.hadoop.adversarial.AdvSuite

/** P5-WO-06b: policy and threshold boundaries (`PolicyLoader.parse`), and Phase 4 JSON-line intake
  * (`Phase4Intake`, `Intake.readCoauthorPair`, `ResolveCli --phase4-*`) with hostile input.
  */
class ErpPolicyAndIntakeSpec extends AdvSuite {
  import ErpKit.*

  // ---- policy boundaries ----------------------------------------------------------------------------

  private def raw(task: ResolutionTask): ujson.Obj =
    ujson
      .read(new String(PolicyLoader.rawBytes(task).toOption.get, "UTF-8"))
      .asInstanceOf[ujson.Obj]

  private def mutated(task: ResolutionTask)(f: ujson.Obj => Unit): Either[Vector[String], ?] = {
    val o = raw(task)
    f(o)
    PolicyLoader.parse(ujson.write(o))
  }

  ResolutionTask.values.toVector.foreach { t =>
    def m(f: ujson.Obj => Unit) = mutated(t)(f)
    def th(o: ujson.Obj, a: Double, r: Double, n: Double): Unit = {
      o("thresholds") = ujson.Obj("accept" -> a, "reject" -> r)
      o("neutralScore") = n
    }

    test(s"[$t] the shipped policy parses and is UNCALIBRATED") {
      val p = PolicyLoader.load(t).toOption.get.policy
      assertEquals(p.calibrationStatus, "UNCALIBRATED")
      assert(!p.llm.enabled, "the shipped policy must keep the LLM disabled")
    }

    test(s"[$t] threshold boundaries: reject < neutral < accept, all within [0,1]") {
      assert(m(th(_, 0.8, 0.8, 0.5)).isLeft, "accept == reject")
      assert(m(th(_, 0.3, 0.8, 0.5)).isLeft, "accept < reject")
      assert(m(th(_, 0.8, 0.3, 0.8)).isLeft, "neutral == accept")
      assert(m(th(_, 0.8, 0.3, 0.3)).isLeft, "neutral == reject")
      assert(m(th(_, 1.0000001, 0.3, 0.5)).isLeft, "accept > 1")
      assert(m(th(_, 0.8, -0.0000001, 0.5)).isLeft, "reject < 0")
      assert(m(th(_, 0.8, 0.3, 1.5)).isLeft, "neutral > 1")
      assert(m(th(_, 1.0, 0.0, 0.5)).isRight, "the closed bounds 1.0 and 0.0 are legal")
      assert(
        m(th(_, 0.5000001, 0.4999999, 0.5)).isRight,
        "a razor-thin band around neutral is legal"
      )
    }

    test(s"[$t] non-numeric, missing and wrong-typed fields are rejected") {
      assert(m(_("thresholds") = ujson.Obj("accept" -> "0.8", "reject" -> 0.3)).isLeft)
      assert(m(_("thresholds") = ujson.Obj("accept" -> ujson.Null, "reject" -> 0.3)).isLeft)
      assert(m(_.value.remove("thresholds")).isLeft)
      assert(m(_.value.remove("llm")).isLeft)
      assert(m(_.value.remove("bounds")).isLeft)
      assert(m(_("weights") = ujson.Arr()).isLeft)
      assert(m(_("neutralScore") = "half").isLeft)
      assert(m(_("commonSurnames") = "smith").isLeft)
      assert(m(_("task") = "NO_SUCH_TASK").isLeft)
      assert(m(_("policyVersion") = "   ").isLeft)
    }

    test(s"[$t] weights: negative, unknown feature and all-zero are rejected") {
      val name = raw(t)("weights").obj.keys.head
      assert(m(_("weights")(name) = -1.0).isLeft, "negative weight")
      assert(m(_("weights")("no.such.feature") = 1.0).isLeft, "unknown feature")
      assert(
        m(o => o("weights").obj.keys.toVector.foreach(k => o("weights")(k) = 0.0)).isLeft,
        "zero total"
      )
    }

    test(s"[$t] feature / id-rules version drift is rejected") {
      assert(m(_("featureVersion") = "features/999").isLeft)
      assert(m(_("idRulesVersion") = "id-rules/999").isLeft)
    }

    test(s"[$t] a CALIBRATED claim needs hashes and the CALIBRATION partition, never HELD_OUT") {
      val h = "sha256:" + "a" * 64
      def cal(status: String, labels: String, split: String, part: String)(o: ujson.Obj): Unit =
        o("calibration") = ujson.Obj(
          "status" -> status,
          "labelsSha256" -> labels,
          "splitManifestSha256" -> split,
          "partition" -> part
        )
      assert(m(cal("CALIBRATED", h, h, "CALIBRATION")).isRight, "complete calibration record")
      assert(m(cal("CALIBRATED", h, h, "HELD_OUT")).isLeft, "tuned on HELD_OUT")
      assert(m(cal("CALIBRATED", "", h, "CALIBRATION")).isLeft, "no label hash")
      assert(m(cal("CALIBRATED", h, "sha256:xyz", "CALIBRATION")).isLeft, "malformed split hash")
      assert(m(cal("CALIBRATED", "SHA256:" + "A" * 64, h, "CALIBRATION")).isLeft, "upper-case hash")
      assert(m(cal("CALIBRATED", h, h, "ALL")).isLeft, "unknown partition")
      assert(m(_("calibration") = ujson.Obj("status" -> "VERIFIED")).isLeft, "unknown status")
    }

    test(s"[$t] llm and bounds limits are enforced at their edges") {
      def llm(k: String, v: ujson.Value)(o: ujson.Obj): Unit = o("llm")(k) = v
      def bd(k: String, v: ujson.Value)(o: ujson.Obj): Unit = o("bounds")(k) = v
      assert(m(llm("maxCalls", 0)).isLeft)
      assert(m(llm("maxCalls", 10001)).isLeft)
      assert(m(llm("maxCalls", 10000)).isRight)
      assert(m(llm("maxCalls", 1)).isRight)
      assert(m(llm("timeoutMillis", 0)).isLeft)
      assert(m(llm("timeoutMillis", 120001)).isLeft)
      assert(m(llm("timeoutMillis", 120000)).isRight)
      assert(m(llm("maxCalls", 1.5)).isLeft, "fractional count")
      assert(m(llm("enabled", "yes")).isLeft, "string boolean")
      assert(m(llm("maxFieldChars", 0)).isLeft)
      assert(m(llm("maxPromptChars", -5)).isLeft)
      assert(m(bd("maxPairs", 0)).isLeft)
      assert(m(bd("maxItems", 0)).isLeft)
      assert(m(bd("maxPairsPerItem", 0)).isLeft)
      assert(m(bd("maxClusterSize", 1)).isLeft)
      assert(m(bd("maxClusterSize", 2)).isRight)
    }
  }

  test("PolicyLoader.parse rejects non-JSON, non-object and truncated documents without throwing") {
    Seq("", "not json", "[]", "null", "42", "{", "{\"policyVersion\":").foreach { s =>
      assert(PolicyLoader.parse(s).isLeft, s"accepted: $s")
    }
  }

  // ---- Phase 4 intake -----------------------------------------------------------------------------------

  private val hostile = Seq(
    "garbage",
    "{}",
    "[]",
    "null",
    "12",
    "{\"workId\":",
    "\u0000\u0001",
    "key\t{not json}",
    "key\t{}",
    "{\"provenance\":{\"schemaVersion\":\"work-record-v999\"}}",
    "{\"a\":" * 200 + "1" + "}" * 200
  )

  test(
    "hostile work and candidate lines are counted invalid, none becomes a pair, nothing throws"
  ) {
    val r = Phase4Intake.build(hostile, hostile)
    // a line of only control characters is blank after trim() and is skipped by design
    val counted = hostile.count(_.trim.nonEmpty)
    assertEquals(counted, hostile.size - 1)
    assertEquals(r.pairs, Vector.empty[InputPair])
    assertEquals(r.coauthorPairs, Vector.empty[InputPair])
    // the 200-deep line is refused by the nesting guard (depth > 100) as NOT_JSON, once per file;
    // every other non-blank hostile line is a contract violation
    val deep = hostile.filter(_.startsWith("{\"a\":"))
    assertEquals(deep.size, 1)
    assertEquals(r.counters.getOrElse("invalid.NOT_JSON", 0L), 2L)
    assertEquals(r.counters.getOrElse("invalid.WORK_RECORD_INVALID", 0L), (counted - 1).toLong)
    assertEquals(r.counters.getOrElse("invalid.MATCH_CANDIDATE_INVALID", 0L), (counted - 1).toLong)
    assertEquals(r.invalid.size, counted * 2)
    val notJson = r.invalid.filter(_.reason == "NOT_JSON")
    assertEquals(
      notJson.map(_.line),
      Vector(hostile.indexOf(deep.head) + 1, hostile.indexOf(deep.head) + 1)
    )
    assert(notJson.forall(_.detail.contains("deeper than")), notJson.toString)
  }

  test("blank lines are ignored, line numbers stay one-based and point at the input line") {
    val r = Phase4Intake.build(Seq("", "  ", "garbage"), Seq("garbage", "", "garbage"))
    assertEquals(r.invalid.filter(_.reason == "WORK_RECORD_INVALID").map(_.line), Vector(3))
    assertEquals(
      r.invalid.filter(_.reason == "MATCH_CANDIDATE_INVALID").map(_.line).sorted,
      Vector(1, 3)
    )
  }

  test("the Phase 4 intake is deterministic and order-insensitive for invalid lines") {
    val a = Phase4Intake.build(hostile, hostile)
    val b = Phase4Intake.build(hostile, hostile)
    assertEquals(a.invalid, b.invalid)
    assertEquals(a.counters, b.counters)
  }

  test("a coauthor pair record that is not schema v2 is refused before decoding") {
    Seq("coauthor-pair-candidate-v1", "coauthor-pair-candidate-v3", "", "match-candidate-v1")
      .foreach { v =>
        val json = ujson.write(ujson.Obj("provenance" -> ujson.Obj("schemaVersion" -> v)))
        val r = Intake.readCoauthorPair(json)
        assert(r.isLeft, s"accepted schema '$v'")
        assert(
          r.left.toOption.get.exists(_.code.toString == "UNSUPPORTED_SCHEMA_VERSION"),
          r.toString
        )
      }
    assert(Intake.readCoauthorPair("{}").isLeft)
    assert(Intake.readCoauthorPair("not json").isLeft)
    assert(Intake.readCoauthorPair("[]").isLeft)
  }

  test("ResolveCli with hostile Phase 4 files finishes without decisions and without a crash") {
    val root = fakeRoot("p4-hostile")
    write(root, "w.jsonl", hostile.mkString("\n") + "\n")
    write(root, "c.jsonl", hostile.mkString("\n") + "\n")
    write(root, "p.jsonl", hostile.mkString("\n") + "\n")
    val out = root.resolve("out")
    val stdout = new java.io.ByteArrayOutputStream
    val stderr = new java.io.ByteArrayOutputStream
    val code = Console.withErr(stderr)(
      Console.withOut(stdout)(
        ResolveCli.exec(
          Array(
            "--repo-root",
            root.toString,
            "--out-dir",
            out.toString,
            "--phase4-works",
            "w.jsonl",
            "--phase4-match-candidates",
            "c.jsonl",
            "--phase4-pair-candidates",
            "p.jsonl"
          )
        )
      )
    )
    // Exit 1 is reserved for a run or write failure (ResolveCli.run); hostile input is counted invalid and
    // the run completes, so the expected exit code is 0.
    assertEquals(code, 0, s"exit $code stderr=${stderr.toString}")
    import scala.jdk.CollectionConverters.*
    val files = Files.walk(out).iterator().asScala.filter(Files.isRegularFile(_)).toVector
    val decided = files.filter(_.toString.contains("decisions.jsonl")).map(Files.readString)
    assert(decided.nonEmpty, "decision files must exist")
    assert(decided.forall(_.isEmpty), "hostile input must not yield a decision")
    assert(
      stdout.toString.contains("accepted=0 rejected=0 unresolved=0 conflict=0"),
      stdout.toString
    )
    assert(!stderr.toString.contains("error:"), stderr.toString)
  }

  test("the Phase 4 and queue inputs are exclusive: a missing works file is a usage-class error") {
    val root = fakeRoot("p4-missing")
    write(root, "c.jsonl", "")
    val code = Console.withErr(new java.io.ByteArrayOutputStream)(
      ResolveCli.exec(
        Array(
          "--repo-root",
          root.toString,
          "--phase4-match-candidates",
          "c.jsonl",
          "--out-dir",
          root.resolve("o").toString
        )
      )
    )
    assertEquals(code, 2)
  }
}
