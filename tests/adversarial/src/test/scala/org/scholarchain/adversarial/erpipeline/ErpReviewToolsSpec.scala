package org.scholarchain.adversarial.erpipeline

import java.nio.file.{Files, Path}
import java.time.Instant

import org.scholarchain.entityresolution.review.*
import org.scholarchain.hadoop.adversarial.AdvSuite

/** P5-WO-06b: the human-review tooling from the outside. Everything is TEST-ONLY synthetic and
  * lives in temp directories or memory; nothing is written to `modules/entity-resolution/
  * review-queue/` or `golden/`, and no fixture is a human label: the CLI paths are only driven to
  * REJECT (a TEST-ONLY reviewer can never be accepted by a production validator), and the split and
  * batch tools are driven with in-memory `Label` values that never pass through a CLI.
  */
class ErpReviewToolsSpec extends AdvSuite with ErpV7Asserts {
  // P13B-A3b: two tests build a TEST-ONLY frozen /7 split (dry run, freeze, verification)
  override val munitTimeout = scala.concurrent.duration.Duration(300, "s")
  import ErpKit.*

  /** P13B-A3b: a TEST-ONLY frozen /7 split of a two-pair queue (no resolver run), for the
    * `evaluate-held-out` guards that refuse before any run is read.
    */
  private lazy val small: ErpV7Kit.Fx =
    ErpV7Kit.build("rev-small", Seq(qline(1), qline(2)).mkString("\n") + "\n", withRun = false)

  // ---- helpers ----------------------------------------------------------------------------------------

  private def refA(i: Int) = s"DBLP:advq-$i#1"
  private def refB(i: Int) = s"OPENALEX:W${9000000 + i}#1"

  private def qline(
      i: Int,
      task: Task = Task.RESEARCHER_IDENTITY,
      synthetic: Boolean = false,
      categories: Seq[String] = Seq("HARD_NEGATIVE"),
      keys: Seq[String] = Nil
  ): String = {
    val a = refA(i)
    val b = refB(i)
    val pairId = ReviewPair.idOf(task, a, b)
    // a committed queue never has empty groupKeys (QueueIO refuses it): default to one key per pair
    val groupKeys =
      if (keys.nonEmpty) keys
      else Seq((if (task == Task.WORK_RESOLUTION) "work" else "researcher") + ":" + pairId)
    ujson.write(
      ujson.Obj(
        "schemaVersion" -> "review-queue-v1",
        "pairId" -> pairId,
        "task" -> task.toString,
        "state" -> "UNREVIEWED",
        "synthetic" -> synthetic,
        "countsTowardTarget" -> !synthetic,
        "categories" -> ujson.Arr.from(categories.map(c => ujson.Str(c): ujson.Value)),
        "groupKeys" -> ujson.Arr.from(groupKeys.map(c => ujson.Str(c): ujson.Value)),
        "sideA" -> ujson.Obj("ref" -> a, "rawName" -> s"Synthetic Person $i"),
        "sideB" -> ujson.Obj("ref" -> b, "rawName" -> s"S. Person $i"),
        "evidence" -> ujson.Arr(s"TEST-ONLY synthetic evidence $i"),
        "label" -> "",
        "reviewer" -> "",
        "reviewedAt" -> "",
        "adjudicationStatus" -> ""
      )
    )
  }

  private def pid(i: Int, task: Task = Task.RESEARCHER_IDENTITY) =
    ReviewPair.idOf(task, refA(i), refB(i))

  private val Header = "pairId,label,reviewer,reviewedAt,adjudicationStatus,notes"
  private val Past = "2026-11-01T10:00:00Z"

  private def csv(rows: String*): String = (Header +: rows).mkString("\n") + "\n"

  private def queueFile(dir: Path, lines: Seq[String]): Path =
    write(dir, "queue/q.jsonl", lines.mkString("\n") + "\n")

  // ---- reviewer identity -------------------------------------------------------------------------------

  private val rejectedReviewers = Seq(
    "TEST-ONLY",
    "TEST ONLY reviewer",
    "test_only",
    "TEST-ONLY synthetic reviewer",
    "synthetic",
    "fixture-reviewer",
    "claude",
    "Claude Sonnet 5.5",
    "claude3",
    "gpt4o",
    "agent-7",
    "test-engineer",
    "Entity Resolution Engineer",
    "entity-resolution-engineer",
    "code reviewer",
    "ENTITY-RESOLUTION-REVIEW-TOOL",
    "orchestrator",
    "TBD",
    "unknown",
    "Human",
    "reviewer",
    "N/A",
    "  ",
    "---",
    "mock user",
    "dummy"
  )

  rejectedReviewers.foreach { r =>
    test(s"reviewerProblem refuses '${r.trim}'") {
      assert(LabelFile.reviewerProblem(r).isDefined, s"accepted reviewer '$r'")
    }
  }

  test("reviewerProblem does not refuse ordinary human names (no false positives)") {
    Seq(
      "Maria Okonkwo-Lindqvist",
      "Dr. Imogen Hartley",
      "山田 太郎",
      "Søren O'Neil",
      "Na Li",
      "J. R. Tooley",
      // D3 (2026-11-07, narrow, human-accepted): "Auto" is no longer a whole-value refusal
      "auto"
    )
      .foreach(n => assertEquals(LabelFile.reviewerProblem(n), None, n))
  }

  test("a fixture reviewer is refused by every production validator entry point") {
    val dir = tmp("rev-all")
    val q = queueFile(dir, Seq(qline(1), qline(2)))
    val labels = write(
      dir,
      "labels.csv",
      csv(
        s"${pid(1)},MATCH,TEST-ONLY,$Past,SINGLE_REVIEWER,",
        s"${pid(2)},NON_MATCH,TEST-ONLY,$Past,SINGLE_REVIEWER,"
      )
    )
    val runDir = Files.createDirectories(dir.resolve("run"))
    // P5-WO-23: --run-dir without manifest.json is now exit 2 before labels are read; give it one.
    write(runDir, "manifest.json", "{}")
    // a GENUINE frozen split of the same queue, built by the module's TEST-ONLY helper and entry
    // point (production CLIs refuse its reviewer), so the refusal below is caused by the reviewer
    // name in `labels` and by nothing else (not by a malformed manifest or a missing input)
    val entries = QueueIO.read(Files.readString(q)).fold(e => sys.error(e.mkString("; ")), identity)
    val goodLabels = write(dir, "good-labels.csv", TestOnlySyntheticLabels.csv(entries))
    val split = dir.resolve("split.json")
    val (gs, gsOut) = captured(
      TestSupport.cli(
        Vector(
          "freeze-split",
          "--queue",
          q.toString,
          "--labels",
          goodLabels.toString,
          "--out",
          split.toString
        )
      )
    )
    assertEquals(gs, 0, gsOut)
    assert(Files.exists(split), "the control split was not frozen")
    val frozen = dir.resolve("frozen.json")
    val evalOut = dir.resolve("eval-out")

    val (v, vOut) = captured(
      ReviewCli.exec(Vector("validate-labels", "--queue", q.toString, "--labels", labels.toString))
    )
    // exit 1 exactly: a usage error (exit 2) must not satisfy this case
    assertEquals(v, 1, vOut)
    assert(vOut.contains("accepted=0 rejected=2"), vOut)

    val (fs, fsOut) = captured(
      ReviewCli.exec(
        Vector(
          "freeze-split",
          "--queue",
          q.toString,
          "--labels",
          labels.toString,
          "--out",
          frozen.toString
        )
      )
    )
    // N4: the exact refusal exit code, the refusal message (which pins WHICH refusal fired), and
    // the absence of output, each asserted separately. No disjunction, so "nothing happened at all"
    // cannot satisfy the case.
    assertEquals(fs, 2, fsOut)
    assert(fsOut.contains("freeze-split: label file has 2 rejected rows"), fsOut)
    assert(!Files.exists(frozen), "a split must not be frozen over rejected labels")

    // control: the same valid manifest verifies against the human labels
    val (csOk, csOkOut) = captured(
      TestSupport.cli(
        Vector(
          "check-split",
          "--queue",
          q.toString,
          "--labels",
          goodLabels.toString,
          "--manifest",
          split.toString
        )
      )
    )
    assertEquals(csOk, 0, csOkOut)
    val (cs, csOut) = captured(
      ReviewCli.exec(
        Vector(
          "check-split",
          "--queue",
          q.toString,
          "--labels",
          labels.toString,
          "--manifest",
          split.toString
        )
      )
    )
    assertEquals(cs, 2, csOut)
    assert(csOut.contains("check-split: label file has 2 rejected rows"), csOut)

    // P13B-A3b (human decision D-C (b)): `evaluate` and `candidate-recall` are RETIRED. Through the
    // production dispatcher both refuse this call, like every call, with exit 1 and write nothing
    // (their retirement message, not a label refusal: they read no label any more).
    val evalArgs = Vector(
      "--queue",
      q.toString,
      "--labels",
      labels.toString,
      "--split-manifest",
      split.toString,
      "--run-dir",
      runDir.toString,
      "--out-dir",
      evalOut.toString
    )
    assertRetired("evaluate", ErpV7Kit.retiredProd("evaluate", evalArgs), Some(evalOut))
    val recallOut = dir.resolve("recall-out")
    val recallArgs = Vector(
      "--queue",
      q.toString,
      "--labels",
      labels.toString,
      "--split-manifest",
      split.toString,
      "--works",
      phase4.resolve("selected-works.jsonl").toString,
      "--match-candidates",
      phase4.resolve("match-candidates.jsonl").toString,
      "--out-dir",
      recallOut.toString
    )
    assertRetired(
      "candidate-recall",
      ErpV7Kit.retiredProd("candidate-recall", recallArgs),
      Some(recallOut)
    )

    // The evaluation entry point now is `evaluate-held-out`. Over a GENUINE TEST-ONLY frozen /7
    // split of the same queue (built by the module's TEST-ONLY helper, frozen against a TEST-ONLY
    // approval root), the PRODUCTION entry refuses the fixture reviewer in `labels`: exit 1
    // exactly, the label refusal with its row count, and no output path.
    val fx = small
    assertEquals(fx.queueText, Files.readString(q), "fixture: the /7 split is of the same queue")
    val heldOutOut = dir.resolve("held-out-out")
    val (eh, ehOut) = captured(
      ReviewCli.exec(
        Vector(
          "evaluate-held-out",
          "--queue",
          fx.queue.toString,
          "--labels",
          labels.toString,
          "--rule2-labels",
          fx.s.rule2.toString,
          "--split-manifest",
          fx.frozen.toString,
          "--approval-record",
          fx.s.approval.toString,
          "--run-dir",
          runDir.toString,
          "--out-dir",
          heldOutOut.toString
        )
      )
    )
    assertEquals(eh, 1, ehOut)
    assert(ehOut.contains("evaluate-held-out: --labels: 2 rejected row(s)"), ehOut)
    assert(!Files.exists(heldOutOut), s"evaluate-held-out wrote $heldOutOut despite refusing")
    // control: with the TEST-ONLY labels the split was made from (TEST-ONLY entry), the same
    // command gets past the label check and stops later, at the placeholder run directory.
    // P13B-A3d (round 5a finding 4): this control changes TWO things at once (the entry point,
    // production -> TEST-ONLY, and the label file), so on its own it does not isolate the cause.
    // What identifies the refusal above as the label refusal is its pinned text
    // ("--labels: 2 rejected row(s)") together with the absence of "rejected row" here.
    val ctlOut = dir.resolve("held-out-control")
    val (ck, ckOut) = ErpV7Kit.eho(fx, runDir, ctlOut)
    assertEquals(ck, 1, ckOut)
    assert(!ckOut.contains("rejected row"), ckOut)
    assert(ckOut.contains("run manifest.json is not a readable run manifest"), ckOut)
    assert(!Files.exists(ctlOut), s"evaluate-held-out wrote $ctlOut despite refusing")
  }

  test(
    "evaluate-held-out refuses to write inside a review-queue directory (the retired evaluate refuses too); nothing is created"
  ) {
    // P13B-A3b: the review-queue output guard is proved on evaluate-held-out, over a GENUINE
    // TEST-ONLY frozen /7 split (the guard runs before any input or run is read)
    val dir = tmp("rev-eval-guard")
    val runDir =
      dir.resolve("run") // deliberately NOT created: the guard must fire before it is read
    val target = dir.resolve("review-queue").resolve("eval")
    val (code, out) = ErpV7Kit.eho(small, runDir, target)
    // N4: exit 1 exactly (the review-queue guard), NOT merely non-zero: the same command line with
    // a missing option exits 2 and must not satisfy this case. The refusal message pins which
    // refusal fired, and the output path must not exist.
    assertEquals(code, 1, out)
    assert(
      out.contains("evaluate-held-out: refusing to write inside a review-queue directory"),
      out
    )
    assert(
      !Files.exists(target),
      s"evaluate-held-out created $target inside a review-queue directory"
    )
    // the guard refuses before anything is created, so not even the review-queue parent appears
    assert(
      !Files.exists(dir.resolve("review-queue")),
      "evaluate-held-out created the review-queue parent"
    )
    // control: the same command with an out-dir outside any review-queue directory gets past the
    // guard and stops at the missing run directory (input error, exit 2), so exit 1 above was the
    // guard
    val outside = dir.resolve("not-a-queue-dir").resolve("eval")
    val (c2, o2) = ErpV7Kit.eho(small, runDir, outside)
    assertEquals(c2, 2, o2)
    assert(!o2.contains("review-queue"), o2)
    assert(!Files.exists(outside), s"evaluate-held-out created $outside")
    // the retired `evaluate` refuses the review-queue target like every call: exit 1, nothing made
    val q = queueFile(dir, Seq(qline(1)))
    val labels = write(dir, "labels.csv", csv(s"${pid(1)},,,,,"))
    val split = write(dir, "split.json", "{}")
    assertRetired(
      "evaluate",
      captured(
        EvaluateCli.exec(
          Vector(
            "--queue",
            q.toString,
            "--labels",
            labels.toString,
            "--split-manifest",
            split.toString,
            "--run-dir",
            runDir.toString,
            "--out-dir",
            target.toString
          )
        )
      ),
      Some(dir.resolve("review-queue"))
    )
  }

  test(
    "evaluate-held-out with a missing option is a usage error (exit 2) and writes nothing; the retired evaluate is exit 1"
  ) {
    val dir = tmp("rev-eval-usage")
    val out = dir.resolve("usage-out")
    val (code, msg) = captured(
      ReviewCli.exec(Vector("evaluate-held-out", "--queue", "x", "--out-dir", out.toString))
    )
    // N4: exit 2 exactly (usage), the usage message, and the absence of the named --out-dir
    assertEquals(code, 2, msg)
    assert(msg.contains("evaluate-held-out: missing"), msg)
    assert(!Files.exists(out), s"a usage error created $out")
    // P13B-A3b: the retired `evaluate` parses no flag, so the same incomplete line is its ordinary
    // refusal (exit 1), never a usage error, and writes nothing either
    assertRetired(
      "evaluate",
      captured(EvaluateCli.exec(Vector("--queue", "x", "--out-dir", out.toString))),
      Some(out)
    )
  }

  // ---- label file validation (rejections only) ----------------------------------------------------------

  private val human = "Dr. Imogen Hartley"

  private val phase4 =
    TestSupport.root.resolve("modules/entity-resolution/src/test/resources/phase4-sample")

  private def validateRows(rows: String*): (Int, String) = {
    val dir = tmp("lab")
    val q = queueFile(dir, Seq(qline(1), qline(2, synthetic = true), qline(3)))
    val l = write(dir, "labels.csv", csv(rows*))
    captured(
      ReviewCli.exec(Vector("validate-labels", "--queue", q.toString, "--labels", l.toString))
    )
  }

  private val badRows = Seq(
    "future date" -> s"${pid(1)},MATCH,$human,2999-01-01T00:00:00Z,SINGLE_REVIEWER,",
    "date without time zone" -> s"${pid(1)},MATCH,$human,2026-11-01 10:00,SINGLE_REVIEWER,",
    "lower-case label" -> s"${pid(1)},match,$human,$Past,SINGLE_REVIEWER,",
    "label MAYBE" -> s"${pid(1)},MAYBE,$human,$Past,SINGLE_REVIEWER,",
    "tool suggestion vocabulary" -> s"${pid(1)},LIKELY_MATCH,$human,$Past,SINGLE_REVIEWER,",
    "unknown adjudication status" -> s"${pid(1)},MATCH,$human,$Past,CONSENSUS,",
    "label without reviewer" -> s"${pid(1)},MATCH,,$Past,SINGLE_REVIEWER,",
    "label without time" -> s"${pid(1)},MATCH,$human,,SINGLE_REVIEWER,",
    "partly filled row" -> s"${pid(1)},,$human,,,",
    "unknown pair id" -> s"pair-does-not-exist,MATCH,$human,$Past,SINGLE_REVIEWER,",
    "synthetic (excluded) pair" -> s"${pid(2)},MATCH,$human,$Past,SINGLE_REVIEWER,",
    "too few fields" -> s"${pid(1)},MATCH,$human",
    "too many fields" -> s"${pid(1)},MATCH,$human,$Past,SINGLE_REVIEWER,notes,extra"
  )

  badRows.foreach { case (name, row) =>
    test(s"validate-labels rejects: $name (nothing is accepted)") {
      val (code, out) = validateRows(row)
      assertEquals(code, 1, out)
      assert(out.contains("accepted=0"), out)
    }
  }

  test(
    "validate-labels refuses a whole file with a wrong header, extra column, no header or bad CSV"
  ) {
    def run(text: String): (Int, String) = {
      val dir = tmp("hdr")
      val q = queueFile(dir, Seq(qline(1)))
      val l = write(dir, "labels.csv", text)
      captured(
        ReviewCli.exec(Vector("validate-labels", "--queue", q.toString, "--labels", l.toString))
      )
    }
    Seq(
      "" -> "empty file",
      "pairId,label\n" -> "short header",
      "pairId,label,reviewer,reviewedAt,adjudicationStatus,notes,suggestion\n" -> "extra suggestion column",
      "label,pairId,reviewer,reviewedAt,adjudicationStatus,notes\n" -> "reordered header",
      (Header + "\n" + pid(1) + ",\"unterminated\n") -> "unterminated quote"
    ).foreach { case (text, why) =>
      val (code, out) = run(text)
      assertEquals(code, 2, s"$why: $out")
    }
  }

  test("a pair that appears twice in the label file is rejected for both rows") {
    val (code, out) = validateRows(
      s"${pid(1)},MATCH,TEST-ONLY,$Past,SINGLE_REVIEWER,",
      s"${pid(1)},NON_MATCH,TEST-ONLY,$Past,SINGLE_REVIEWER,"
    )
    assertEquals(code, 1)
    assert(out.contains("accepted=0 rejected=2"), out)
  }

  test("an unlabelled template (blank rows) is accepted as zero labels, not as labels") {
    val (code, out) = validateRows(s"${pid(1)},,,,,", s"${pid(3)},,,,,")
    assertEquals(code, 0, out)
    assert(out.contains("accepted=0 rejected=0 unlabelledRows=2"), out)
  }

  test("a queue line that carries a label, or is not canonical, refuses the whole queue") {
    val dir = tmp("badq")
    val tainted = ujson.read(qline(1)).asInstanceOf[ujson.Obj]
    tainted("label") = "MATCH"
    val wrongId = ujson.read(qline(2)).asInstanceOf[ujson.Obj]
    wrongId("pairId") = "pair-forged"
    val l = write(dir, "labels.csv", csv(s"${pid(1)},,,,,"))
    Seq(
      ujson.write(tainted),
      ujson.write(wrongId),
      "not json",
      """{"schemaVersion":"review-queue-v9"}"""
    )
      .foreach { bad =>
        val q = queueFile(dir, Seq(bad))
        val (code, out) = captured(
          ReviewCli.exec(Vector("validate-labels", "--queue", q.toString, "--labels", l.toString))
        )
        assertEquals(code, 2, out)
      }
  }

  // ---- queue label guard and batch freezing -------------------------------------------------------------

  test(
    "QueueGuard sees filled label cells (any case, ';' separators) and fails closed on unreadable files"
  ) {
    val dir = tmp("guard")
    write(dir, "labels-template.csv", csv(s"${pid(1)},,,,,"))
    assertEquals(QueueGuard.filledLabelFiles(dir), Vector.empty[String])
    write(dir, "my-LABELS.CSV", "PAIRID,LABEL\npair-synthetic-test-1,MATCH\n")
    assertEquals(QueueGuard.filledLabelFiles(dir), Vector("my-LABELS.CSV"))
    Files.delete(dir.resolve("my-LABELS.CSV"))
    write(dir, "semi-label.csv", "pairId;label\npair-synthetic-test-1;NON_MATCH\n")
    assertEquals(QueueGuard.filledLabelFiles(dir), Vector("semi-label.csv"))
    Files.delete(dir.resolve("semi-label.csv"))
    Files.write(
      dir.resolve("broken-label.csv"),
      Array[Byte](0xff.toByte, 0xfe.toByte, 0x41, 0xc3.toByte)
    )
    assertEquals(QueueGuard.filledLabelFiles(dir).size, 1)
    assertEquals(QueueGuard.filledLabelFiles(dir.resolve("absent")), Vector.empty[String])
  }

  private def batchQueue(n: Int): Seq[String] =
    (1 to n).map { i =>
      val cats = i % 5 match {
        case 0 => Seq("CJK")
        case 1 => Seq("HARD_NEGATIVE")
        case 2 => Seq("COMMON_NAME")
        case 3 => Seq("CROSS_SOURCE_DUPLICATE", "EXACT_ID_AGREEMENT")
        case _ => Seq("AMBIGUITY")
      }
      qline(i, categories = cats, keys = Seq(s"work:synthetic-$i"))
    }

  test("freeze-batch is deterministic: same queue and size give byte-identical files") {
    val d1 = tmp("fb1")
    val d2 = tmp("fb2")
    val q = queueFile(tmp("fbq"), batchQueue(60))
    val a1 = Vector("freeze-batch", "--queue", q.toString, "--size", "20")
    assertEquals(captured(ReviewCli.exec(a1 ++ Vector("--out-dir", d1.toString)))._1, 0)
    assertEquals(captured(ReviewCli.exec(a1 ++ Vector("--out-dir", d2.toString)))._1, 0)
    Seq("batch-manifest.json", "batch-labeling-sheet.csv", "batch-labels-template.csv").foreach {
      f =>
        assertEquals(Files.readString(d1.resolve(f)), Files.readString(d2.resolve(f)), f)
    }
    // the second run into the same directory is a no-op success
    assertEquals(captured(ReviewCli.exec(a1 ++ Vector("--out-dir", d1.toString)))._1, 0)
  }

  test("a frozen batch is never replaced by a different one without --force-regenerate") {
    val d = tmp("fb-frozen")
    val q = queueFile(tmp("fbq2"), batchQueue(60))
    def go(size: String, extra: String*) =
      captured(
        ReviewCli.exec(
          Vector(
            "freeze-batch",
            "--queue",
            q.toString,
            "--size",
            size,
            "--out-dir",
            d.toString
          ) ++ extra
        )
      )._1
    assertEquals(go("20"), 0)
    val before = Files.readString(d.resolve("batch-manifest.json"))
    assertEquals(go("25"), 1)
    assertEquals(Files.readString(d.resolve("batch-manifest.json")), before)
  }

  test("once a label cell is filled beside the batch, even --force-regenerate cannot replace it") {
    val d = tmp("fb-labels")
    val q = queueFile(tmp("fbq3"), batchQueue(60))
    def go(size: String, extra: String*) =
      captured(
        ReviewCli.exec(
          Vector(
            "freeze-batch",
            "--queue",
            q.toString,
            "--size",
            size,
            "--out-dir",
            d.toString
          ) ++ extra
        )
      )._1
    assertEquals(go("20"), 0)
    write(d, "my-labels.csv", "pairId,label\npair-synthetic-test-1,UNSURE\n")
    val before = Files.readString(d.resolve("batch-manifest.json"))
    assertEquals(go("25", "--force-regenerate"), 1)
    assertEquals(Files.readString(d.resolve("batch-manifest.json")), before)
  }

  test("freeze-batch rejects bad sizes and a missing queue as usage errors") {
    val d = tmp("fb-usage")
    val q = queueFile(tmp("fbq4"), batchQueue(10))
    Seq("0", "-3", "abc", "1.5").foreach { s =>
      val (code, out) = captured(
        ReviewCli.exec(
          Vector("freeze-batch", "--queue", q.toString, "--size", s, "--out-dir", d.toString)
        )
      )
      assertEquals(code, 2, s"size $s: $out")
    }
    assertEquals(captured(ReviewCli.exec(Vector("freeze-batch", "--out-dir", d.toString)))._1, 2)
    assertEquals(captured(ReviewCli.exec(Vector("no-such-command")))._1, 2)
    assertEquals(captured(ReviewCli.exec(Vector.empty))._1, 2)
  }

  test(
    "freeze-batch reports a queue line without 'evidence' as exit 2 with a message and writes nothing"
  ) {
    val d = tmp("fb-noevidence")
    val l = ujson.read(qline(1, categories = Seq("CJK"))).asInstanceOf[ujson.Obj]
    l.value.remove("evidence")
    val q = queueFile(tmp("fbq5"), Seq(ujson.write(l)))
    val (code, out) = captured(
      ReviewCli.exec(
        Vector("freeze-batch", "--queue", q.toString, "--size", "5", "--out-dir", d.toString)
      )
    )
    assertEquals(code, 2, out)
    assert(out.contains("evidence"), out)
    assertEquals(outputFiles(d), Vector.empty[String])
  }

  private def outputFiles(d: Path): Vector[String] =
    if (!Files.exists(d)) Vector.empty
    else {
      val s = Files.list(d)
      try s.toArray.map(_.toString).toVector.sorted
      finally s.close()
    }

  private def freezeBatchOver(lines: Seq[String], tag: String): (Int, String, Vector[String]) = {
    val d = tmp(s"fb-bad-$tag")
    val q = queueFile(tmp(s"fbq-bad-$tag"), lines)
    val (code, out) = captured(
      ReviewCli.exec(
        Vector("freeze-batch", "--queue", q.toString, "--size", "5", "--out-dir", d.toString)
      )
    )
    (code, out, outputFiles(d))
  }

  Seq("pairId", "sideA", "sideB").foreach { k =>
    test(s"freeze-batch on a queue line missing '$k' exits 2 naming the key and writes nothing") {
      val l = ujson.read(qline(1, categories = Seq("CJK"))).asInstanceOf[ujson.Obj]
      l.value.remove(k)
      val (code, out, files) = freezeBatchOver(Seq(ujson.write(l)), k)
      assertEquals(code, 2, out)
      assertEquals(files, Vector.empty[String], out)
    }
  }

  test("freeze-batch on a good line plus a line missing several keys exits 2 and writes nothing") {
    val bad = ujson.read(qline(2)).asInstanceOf[ujson.Obj]
    Seq("evidence", "sideA", "sideB").foreach(bad.value.remove)
    val (code, out, files) = freezeBatchOver(Seq(qline(1), ujson.write(bad)), "multi")
    assertEquals(code, 2, out)
    assertEquals(files, Vector.empty[String], out)
  }

  Seq(
    "a JSON array" -> "[1,2,3]",
    "a JSON string" -> "\"pair\"",
    "a JSON number" -> "42",
    "JSON null" -> "null",
    "not JSON" -> "{not json",
    "an empty object" -> "{}"
  ).foreach { case (name, line) =>
    test(s"freeze-batch on a queue line that is $name exits 2 without throwing or writing") {
      val (code, out, files) = freezeBatchOver(Seq(qline(1), line), name.filter(_.isLetter))
      // exit 2: a malformed --queue is the documented freeze-batch exit 2 (entity-resolution README,
      // freeze-batch row: "usage; unreadable or malformed --queue"); freeze-batch returns 2 on Left
      assertEquals(code, 2, out)
      assertEquals(files, Vector.empty[String], out)
    }
  }

  // Repaired (P5-WO-06d): a wrongly typed queue key exits 2 naming line and key; nothing is written.
  test(
    "freeze-batch on an 'evidence' that is not an array exits 2 naming the key, writes nothing"
  ) {
    val l = ujson.read(qline(1, categories = Seq("CJK"))).asInstanceOf[ujson.Obj]
    l("evidence") = "just a string"
    val (code, out, files) = freezeBatchOver(Seq(ujson.write(l)), "evstr")
    assertEquals(code, 2, out)
    assert(out.contains("queue line 1") && out.contains("evidence"), out)
    assertEquals(files, Vector.empty[String], out)
  }

  test("freeze-batch on an evidence array holding a nested array exits 2 naming the key") {
    val l = ujson.read(qline(1, categories = Seq("CJK"))).asInstanceOf[ujson.Obj]
    l("evidence") = ujson.Arr("ok", ujson.Arr("nested"))
    val (code, out, files) = freezeBatchOver(Seq(qline(2), ujson.write(l)), "evnest")
    assertEquals(code, 2, out)
    assert(out.contains("queue line 2") && out.contains("evidence"), out)
    assertEquals(files, Vector.empty[String], out)
  }

  test("freeze-batch on an evidence array holding a number or null exits 2, writes nothing") {
    Seq[ujson.Value](ujson.Arr("ok", 7), ujson.Arr(ujson.Null)).zipWithIndex.foreach { (ev, i) =>
      val l = ujson.read(qline(1, categories = Seq("CJK"))).asInstanceOf[ujson.Obj]
      l("evidence") = ev
      val (code, out, files) = freezeBatchOver(Seq(ujson.write(l)), s"evmix$i")
      assertEquals(code, 2, out)
      assert(out.contains("evidence"), out)
      assertEquals(files, Vector.empty[String], out)
    }
  }

  test("BatchDesign.select ignores queue order, never picks synthetic pairs, never duplicates") {
    def entry(i: Int, syn: Boolean = false, cats: Seq[String] = Seq("HARD_NEGATIVE")) =
      QueueEntry(
        pid(i),
        Task.RESEARCHER_IDENTITY,
        refA(i),
        refB(i),
        syn,
        !syn,
        cats.toVector,
        Vector(s"work:w${i % 7}")
      )
    val q = (1 to 80)
      .map(i =>
        entry(i, syn = i % 9 == 0, cats = if (i % 4 == 0) Seq("CJK") else Seq("HARD_NEGATIVE"))
      )
      .toVector
    val a = BatchDesign.select(q, 30)
    val b = BatchDesign.select(q.reverse, 30)
    assertEquals(a.picks.map(_.entry.pairId).toSet, b.picks.map(_.entry.pairId).toSet)
    assertEquals(a.picks.map(_.entry.pairId).distinct.size, a.picks.size)
    assert(a.picks.forall(p => !p.entry.synthetic && p.entry.countsTowardTarget))
    assertEquals(
      a.picks.size,
      30
    ) // 80 pairs, 8 synthetic (i % 9 == 0) leave 72 eligible: the cap binds
    assertEquals(BatchDesign.select(Vector.empty, 10).picks, Vector.empty)
  }

  // ---- split freezing and leakage -----------------------------------------------------------------------

  private def entry(i: Int, task: Task, keys: Seq[String]) =
    QueueEntry(
      pid(i, task),
      task,
      refA(i),
      refB(i),
      false,
      true,
      Vector("HARD_NEGATIVE"),
      keys.toVector
    )

  private def label(i: Int, task: Task, v: LabelValue) =
    Label(
      pid(i, task),
      task,
      v,
      "synthetic-fixture-NOT-A-HUMAN",
      Instant.parse(Past),
      "SINGLE_REVIEWER",
      ""
    )

  private val RI = Task.RESEARCHER_IDENTITY
  private val WR = Task.WORK_RESOLUTION

  test("a chain of pairs linked by shared keys is one component and never straddles the split") {
    val q = (1 to 40)
      .map(i => entry(i, RI, Seq(s"work:chain-${i / 2}", s"work:chain-${(i + 1) / 2}")))
      .toVector
    val ls = q.map(e =>
      Label(e.pairId, RI, LabelValue.NON_MATCH, "x", Instant.parse(Past), "SINGLE_REVIEWER", "")
    )
    val a = SplitDesign.assign(ls, q)
    assertEquals(a.map(_.split).distinct.size, 1, "one connected chain, one split")
    assertEquals(SplitDesign.leakage(a, q), Vector.empty[String])
  }

  test("work and researcher pairs that share a work key are grouped across tasks") {
    val q = Vector(
      entry(1, RI, Seq("work:shared")),
      entry(2, WR, Seq("work:shared")),
      entry(3, RI, Seq("work:other"))
    )
    val ls = Vector(
      label(1, RI, LabelValue.MATCH),
      label(2, WR, LabelValue.NON_MATCH),
      label(3, RI, LabelValue.MATCH)
    )
    val a = SplitDesign.assign(ls, q).map(x => x.pairId -> x.split).toMap
    assertEquals(a(pid(1, RI)), a(pid(2, WR)))
  }

  test("an UNSURE pair is grouped with its component: it can never put an entity in both splits") {
    val q = (1 to 30).map(i => entry(i, RI, Seq(s"orcid:0000-0000-0000-00${10 + i % 5}"))).toVector
    val ls = q.zipWithIndex.map((e, i) =>
      Label(
        e.pairId,
        RI,
        if (i % 3 == 0) LabelValue.UNSURE else LabelValue.MATCH,
        "x",
        Instant.parse(Past),
        "SINGLE_REVIEWER",
        ""
      )
    )
    val a = SplitDesign.assign(ls, q)
    assertEquals(SplitDesign.leakage(a, q), Vector.empty[String])
    assert(a.exists(_.label == LabelValue.UNSURE))
  }

  test("assignment is deterministic, independent of label order, and the percent extremes hold") {
    val q = (1 to 200).map(i => entry(i, RI, Seq(s"work:iso-$i"))).toVector
    val ls = q.map(e =>
      Label(e.pairId, RI, LabelValue.NON_MATCH, "x", Instant.parse(Past), "SINGLE_REVIEWER", "")
    )
    val a = SplitDesign.assign(ls, q)
    assertEquals(SplitDesign.assign(ls.reverse, q), a)
    assertEquals(SplitDesign.assign(ls, q.reverse), a)
    assert(SplitDesign.assign(ls, q, calibrationPercent = 0).forall(_.split == Split.HELD_OUT))
    assert(SplitDesign.assign(ls, q, calibrationPercent = 100).forall(_.split == Split.CALIBRATION))
    val cal = a.count(_.split == Split.CALIBRATION)
    // frozen reference value of the SHA-256 bucket function for these 200 ids (target 60 %)
    assertEquals(cal, 112, s"60% target over 200 independent pairs gave $cal")
    // P13B-A3b (review round 3 finding 2): 112 is the module's own output, so it is also checked
    // against an independent computation of the documented rule (Split.scala: bucket = first 8
    // bytes of SHA-256(seed NUL componentKey), unsigned, mod 100; CALIBRATION when bucket < 60; the
    // component key of a one-key pair is that key), written here without calling SplitDesign
    def indepBucket(seed: String, key: String): Int = {
      val d = java.security.MessageDigest
        .getInstance("SHA-256")
        .digest((seed + "\u0000" + key).getBytes(java.nio.charset.StandardCharsets.UTF_8))
      java.lang.Long.remainderUnsigned(java.nio.ByteBuffer.wrap(d, 0, 8).getLong, 100L).toInt
    }
    val indepCal = q.count(e => indepBucket("scholarchain-er-split-seed/v1", e.groupKeys.head) < 60)
    assertEquals(indepCal, cal, "independent bucket count differs from the module's assignment")
    a.foreach { x =>
      val key = q.find(_.pairId == x.pairId).get.groupKeys.head
      assertEquals(x.componentKey, key, x.pairId)
      assertEquals(
        x.split == Split.CALIBRATION,
        indepBucket("scholarchain-er-split-seed/v1", key) < 60,
        x.pairId
      )
    }
    (0 until 3000).foreach { i =>
      val b = SplitDesign.bucket("seed", s"key-$i")
      assert(b >= 0 && b < 100, s"bucket $b out of range")
    }
  }

  test("labels for pairs that are not in the queue are dropped, not assigned") {
    val q = Vector(entry(1, RI, Seq("work:a")))
    val ls = Vector(label(1, RI, LabelValue.MATCH), label(2, RI, LabelValue.MATCH))
    assertEquals(SplitDesign.assign(ls, q).map(_.pairId), Vector(pid(1, RI)))
  }

  test(
    "the leakage detector finds a shared work key, an entity key and a swapped duplicate in both splits"
  ) {
    val q = Vector(
      entry(1, RI, Seq("work:W", "orcid:O")),
      entry(2, RI, Seq("work:W")),
      entry(3, RI, Seq("orcid:O")),
      QueueEntry(
        "pair-dup-swapped",
        RI,
        refB(1),
        refA(1),
        false,
        true,
        Vector.empty,
        Vector("work:Z")
      )
    )
    def asg(id: String, sp: Split, keys: Seq[String]) =
      Assignment(id, RI, sp, "c", keys.toVector, LabelValue.MATCH)
    val leaked = Vector(
      asg(q(0).pairId, Split.CALIBRATION, q(0).groupKeys),
      asg(q(1).pairId, Split.HELD_OUT, q(1).groupKeys),
      asg(q(2).pairId, Split.HELD_OUT, q(2).groupKeys),
      asg(q(3).pairId, Split.HELD_OUT, q(3).groupKeys)
    )
    val problems = SplitDesign.leakage(leaked, q)
    assert(problems.exists(_.contains("work key 'work:W'")), problems.toString)
    assert(problems.exists(_.contains("orcid:O")), problems.toString)
    assert(problems.exists(_.contains("duplicate pair")), problems.toString)
    val twice =
      Vector(asg(q(0).pairId, Split.CALIBRATION, Nil), asg(q(0).pairId, Split.HELD_OUT, Nil))
    assert(SplitDesign.leakage(twice, q).exists(_.contains("more than once")))
  }

  test(
    "a frozen split manifest detects tampering with assignments, labels, queue and its own hash"
  ) {
    val q = (1 to 20).map(i => entry(i, RI, Seq(s"work:m-$i"))).toVector
    val ls = q.zipWithIndex.map((e, i) =>
      Label(
        e.pairId,
        RI,
        if (i % 4 == 0) LabelValue.UNSURE else LabelValue.NON_MATCH,
        "x",
        Instant.parse(Past),
        "SINGLE_REVIEWER",
        ""
      )
    )
    val a = SplitDesign.assign(ls, q)
    val m = SplitDesign.manifest(a, ls, "sha256:q", "sha256:l", queue = q)
    assertEquals(SplitDesign.verify(m, ls, q, "sha256:l", "sha256:q"), Vector.empty[String])

    // counts: UNSURE is reviewed, not decisive
    assertEquals(m("reviewedPairs").num.toInt, 20)
    assertEquals(m("decisivePairs").num.toInt, 15)
    assertEquals(m("unsureExcluded").arr.size, 5)

    def copy = ujson.read(ujson.write(m)).asInstanceOf[ujson.Obj]
    val flipped = copy
    val row = flipped("assignments").arr.head
    row("split") = if (row("split").str == "CALIBRATION") "HELD_OUT" else "CALIBRATION"
    assert(
      SplitDesign.verify(flipped, ls, q, "sha256:l", "sha256:q").nonEmpty,
      "flipped split not detected"
    )

    val relabelled = copy
    relabelled("assignments").arr.head("label") = "MATCH"
    assert(
      SplitDesign.verify(relabelled, ls, q, "sha256:l", "sha256:q").nonEmpty,
      "relabel not detected"
    )

    assert(
      SplitDesign
        .verify(m, ls, q, "sha256:CHANGED", "sha256:q")
        .exists(_.contains("label file changed"))
    )
    assert(
      SplitDesign.verify(m, ls, q, "sha256:l", "sha256:CHANGED").exists(_.contains("queue changed"))
    )

    val rehashless = copy
    rehashless("manifestSha256") = "sha256:" + "0" * 64
    assert(
      SplitDesign
        .verify(rehashless, ls, q, "sha256:l", "sha256:q")
        .exists(_.contains("manifestSha256"))
    )

    val reseeded = copy
    reseeded("seed") = "a-different-seed"
    assert(SplitDesign.verify(reseeded, ls, q, "sha256:l", "sha256:q").nonEmpty)
  }

  test("a held-out sensitivity run is refused; only CALIBRATION may be used for tuning") {
    Seq("HELD_OUT", "held_out", "ALL", "", "calibration").foreach { p =>
      assert(EvaluationTool.CalibrationLabels.requirePartition(p).isLeft, s"accepted '$p'")
    }
    assert(EvaluationTool.CalibrationLabels.requirePartition("CALIBRATION").isRight)
  }

  test("CalibrationLabels.from excludes UNSURE assignments by itself (defence in depth)") {
    val unsure = Assignment("p-u", RI, Split.CALIBRATION, "c", Vector.empty, LabelValue.UNSURE)
    val match1 = Assignment("p-m", RI, Split.CALIBRATION, "c", Vector.empty, LabelValue.MATCH)
    val gold = EvaluationTool.CalibrationLabels.from(Vector(unsure, match1)).gold
    assert(!gold.contains("p-u"), s"UNSURE turned into a gold label: ${gold.get("p-u")}")
  }

  // ---- reviewer-name evasion (documented rule: names of tools/agents/test fixtures are refused) -------

  test("a zero-width character inside a tool name does not evade the reviewer check") {
    assert(LabelFile.reviewerProblem("cl\u200baude").isDefined)
  }

  test("a Cyrillic homoglyph of a tool name does not evade the reviewer check") {
    assert(LabelFile.reviewerProblem("\u0441laude").isDefined)
  }

  test("TESTONLY (no separator) is refused like TEST-ONLY") {
    assert(LabelFile.reviewerProblem("TESTONLY").isDefined)
  }

  // ---- probes against the repair, from the outside ---------------------------------------------------

  test("ordinary human names in many scripts, hyphenated and with particles, stay accepted") {
    Seq(
      "\u0414\u043c\u0438\u0442\u0440\u0438\u0439 \u0418\u0432\u0430\u043d\u043e\u0432",
      "\u0393\u03b9\u03ce\u03c1\u03b3\u03bf\u03c2 \u03a0\u03b1\u03c0\u03b1\u03b4\u03cc\u03c0\u03bf\u03c5\u03bb\u03bf\u03c2",
      "\u674e \u5c0f\u9f8d",
      "\u738b\u5fd7\u5f3a",
      "\ud55c \uc9c0\ubbfc",
      "Jean-Pierre Dupont-Martin",
      "Anne-Marie O'Brien",
      "Ana Mar\u00eda de la Cruz",
      "Claudette Moreau",
      "Alberto Testa",
      "Joan Mistry",
      "Gupta",
      "Sonnenschein",
      "Llewellyn Davies",
      "Bernard Opuszynski",
      "Hanna Kowalska-Tester"
    ).foreach(n => assertEquals(LabelFile.reviewerProblem(n), None, n))
  }

  test("fullwidth, soft-hyphen, mixed-case and digit-suffixed tool names are refused") {
    Seq(
      "\uff43\uff4c\uff41\uff55\uff44\uff45",
      "\uff27\uff30\uff34\uff0d\uff14",
      "cl\u00adaude",
      "TEST\u00adONLY",
      "te\u200dst-on\u200cly",
      "\u202eclaude",
      "ClAuDe",
      "cLaUdE sOnNeT",
      "claude-3",
      "claude_3.5",
      "Claude-3-opus",
      "gpt",
      "GPT-4",
      "gpt 4o",
      "llm",
      "LLM judge",
      "\u03b1gent-7",
      "\u03a4EST-ONLY",
      "te\u0455t-only"
    ).foreach(n => assert(LabelFile.reviewerProblem(n).isDefined, s"accepted reviewer '$n'"))
  }

  // refused today (the mark splits the token)
  Seq("claude\u0301", "TEST\u0301-ONLY").foreach { n =>
    test(
      s"a trailing or separator-adjacent combining mark is refused: U+0301 at ${n.indexOf('\u0301')}"
    ) {
      assert(LabelFile.reviewerProblem(n).isDefined, s"accepted reviewer '$n'")
    }
  }

  // Repaired (P5-WO-06d): a combining mark on a letter inside a tool name no longer hides it.
  Seq("cla\u0301ude", "c\u0301laude", "g\u0301pt").foreach { n =>
    test(
      s"a combining mark on a letter inside a tool name is refused: $n".replace('\u0301', '^')
    ) {
      assert(LabelFile.reviewerProblem(n).isDefined, s"accepted reviewer '$n'")
    }
  }

  test("a tool name split by a combining mark AND a zero-width character is refused") {
    Seq(
      "cla\u0301\u200bude",
      "cl\u200bau\u0301de",
      "c\u0301\u200dl\u00adaude",
      "te\u0301st\u200b-only",
      "\u202eg\u0301\u200cpt"
    ).foreach(n => assert(LabelFile.reviewerProblem(n).isDefined, s"accepted reviewer '$n'"))
  }

  test("NFD and NFKD decomposed Hangul, kana and accented human names remain accepted") {
    import java.text.Normalizer
    Seq(
      "\ud55c \uc9c0\ubbfc",
      "\u30ac\u30d6\u30ea\u30a8\u30eb \u7530\u4e2d",
      "\u304c\u304f",
      "Ren\u00e9e Fran\u00e7ois",
      "Jos\u00e9 N\u00fa\u00f1ez"
    )
      .foreach { n =>
        Seq(Normalizer.Form.NFD, Normalizer.Form.NFKD).foreach { f =>
          val d = Normalizer.normalize(n, f)
          assertEquals(LabelFile.reviewerProblem(d), None, s"refused decomposed '$n' ($f)")
        }
      }
  }
}
