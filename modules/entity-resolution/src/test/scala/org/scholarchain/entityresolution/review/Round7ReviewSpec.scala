package org.scholarchain.entityresolution.review

import java.nio.file.Files
import java.time.Instant

import scala.jdk.CollectionConverters.*

import TestSupport.root

/** Human decisions of 2026-11-06, items 4 and 5: UNSURE handling and reporting, reviewers list. */
class Round7ReviewSpec extends munit.FunSuite {

  private def entry(id: String, task: Task, cats: Vector[String], keys: Vector[String]) =
    QueueEntry(id, task, "A:" + id, "B:" + id, false, true, cats, keys)
  private def label(id: String, task: Task, v: LabelValue) =
    Label(id, task, v, "Jane Doe", Instant.parse("2026-11-05T10:00:00Z"), "SINGLE_REVIEWER", "")

  private val R = Task.RESEARCHER_IDENTITY
  private val W = Task.WORK_RESOLUTION

  // pairs p1 (MATCH) and p2 (UNSURE) share a work key, so they form one component; p3 stands alone
  private val queue = Vector(
    entry("p1", R, Vector("HARD_NEGATIVE"), Vector("work:doi:10.1/a")),
    entry("p2", R, Vector("CJK"), Vector("work:doi:10.1/a", "name:x y")),
    entry("p3", W, Vector("CROSS_SOURCE_DUPLICATE"), Vector("work:doi:10.1/z"))
  )
  private val labels = Vector(
    label("p1", R, LabelValue.MATCH),
    label("p2", R, LabelValue.UNSURE),
    label("p3", W, LabelValue.NON_MATCH)
  )

  test("item 4: UNSURE pairs are assigned by the same grouping, so they never leak") {
    val a = SplitDesign.assign(labels, queue)
    assertEquals(a.map(_.pairId), Vector("p1", "p2", "p3"))
    assertEquals(a.find(_.pairId == "p2").get.label, LabelValue.UNSURE)
    assertEquals(a.find(_.pairId == "p1").get.split, a.find(_.pairId == "p2").get.split)
    assertEquals(
      a.find(_.pairId == "p1").get.componentKey,
      a.find(_.pairId == "p2").get.componentKey
    )
    assertEquals(SplitDesign.leakage(a, queue), Vector.empty[String])
  }

  test(
    "item 4: the frozen manifest reports reviewed, decisive and UNSURE apart, with zero strata"
  ) {
    val a = SplitDesign.assign(labels, queue)
    val m = SplitDesign.manifest(a, labels, "q", "l", queue = queue)
    val tasks = m("countsByTaskAndSplit").arr
    val totalReviewed = tasks.map(_("reviewed").num.toInt).sum
    val totalDecisive = tasks.map(_("decisive").num.toInt).sum
    val totalUnsure = tasks.map(_("UNSURE").num.toInt).sum
    assertEquals((totalReviewed, totalDecisive, totalUnsure), (3, 2, 1))
    tasks.foreach(t =>
      assertEquals(t("reviewed").num.toInt, t("decisive").num.toInt + t("UNSURE").num.toInt)
    )
    // every task x stratum x split row exists, zero strata included
    val strata = m("countsByTaskStratumSplit").arr
    assertEquals(
      strata.size,
      Task.values.length * (BatchDesign.Strata.size + 1) * Split.values.length
    )
    assert(strata.exists(r => r("reviewed").num.toInt == 0))
    val cov = m("labelCoverage").arr
    assertEquals(cov.size, Task.values.length * (BatchDesign.Strata.size + 1))
    val cjk = cov.find(r => r("task").str == "RESEARCHER_IDENTITY" && r("stratum").str == "CJK").get
    assertEquals(cjk("population").num.toInt, 1)
    assertEquals(cjk("reviewed")("numerator").num.toInt, 1)
    assertEquals(cjk("decisive")("numerator").num.toInt, 0)
    assertEquals(cjk("unsure")("numerator").num.toInt, 1)
    val empty = cov.find(r => r("task").str == "WORK_RESOLUTION" && r("stratum").str == "CJK").get
    assertEquals(empty("population").num.toInt, 0)
    assert(empty("reviewed")("value").isNull) // null with denominators, not 0
    assertEquals(empty("reviewed")("denominator").num.toInt, 0)
    assertEquals(m("unsurePolicy").str.contains("excluded from calibration and metrics"), true)
  }

  test("item 4: verify still passes with UNSURE assignments and fails on a changed UNSURE label") {
    val a = SplitDesign.assign(labels, queue)
    val m = SplitDesign.manifest(a, labels, "q", "l", queue = queue)
    assertEquals(SplitDesign.verify(m, labels, queue, "l", "q"), Vector.empty[String])
    val changed = labels.map(l => if (l.pairId == "p2") l.copy(value = LabelValue.MATCH) else l)
    assert(SplitDesign.verify(m, changed, queue, "l", "q").nonEmpty)
  }
}

class Round7EvaluationSpec extends munit.FunSuite {
  private val queuePath = root.resolve("modules/entity-resolution/review-queue/review-queue.jsonl")
  private lazy val queueText = Files.readString(queuePath)
  private lazy val queue = QueueIO.read(queueText).toOption.get

  test(
    "item 4/5: evaluate-side inputs separate UNSURE, and the report lists reviewers and coverage"
  ) {
    val dir = Files.createTempDirectory("er-r7eval")
    val labels = dir.resolve("TEST-ONLY-labels.csv")
    val csv = TestOnlySyntheticLabels.csv(queue)
    Files.writeString(labels, csv)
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
    val m = ujson.read(Files.readString(split))
    val unsure = Csv.parse(csv).toOption.get.tail.count(_(1) == "UNSURE")
    assert(unsure > 0)
    assertEquals(m("assignments").arr.count(_("label").str == "UNSURE"), unsure)
    assertEquals(m("countsByTaskAndSplit").arr.map(_("UNSURE").num.toInt).sum, unsure)
    // a run to evaluate
    val runOut = dir.resolve("run-out")
    assertEquals(
      org.scholarchain.entityresolution.run.ResolveCli.exec(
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
    val runDir =
      Files.list(runOut).iterator.asScala.find(_.getFileName.toString.startsWith("run-")).get
    val out = dir.resolve("eval")
    assertEquals(
      TestSupport.evalCli(
        Vector(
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
        )
      ),
      0
    )
    val rep = ujson.read(Files.readString(out.resolve("evaluation-report.json")))
    // reviewers: distinct values with pair counts
    val reviewers = rep("reviewers").arr
    assertEquals(
      reviewers.map(_("reviewer").str).toVector,
      Vector(TestOnlySyntheticLabels.Reviewer)
    )
    assertEquals(reviewers.head("pairs").num.toInt, Csv.parse(csv).toOption.get.tail.size)
    // label counts: reviewed = decisive + UNSURE, per task and partition
    val lc = rep("labelCounts")
    assertEquals(lc("totalReviewed").num.toInt, lc("decisive").num.toInt + lc("unsure").num.toInt)
    assertEquals(lc("unsure").num.toInt, unsure)
    lc("perTaskPartition").arr.foreach(r =>
      assertEquals(r("reviewed").num.toInt, r("decisive").num.toInt + r("unsure").num.toInt)
    )
    assert(rep("labelCoverage").arr.nonEmpty)
    // UNSURE pairs are not in any metric stratum: n of overall = decisive with a decision
    for (sp <- Seq("CALIBRATION", "HELD_OUT"); t <- Seq("RESEARCHER_IDENTITY", "WORK")) {
      val sec = rep("results")(sp)(t)
      val decisive = lc("perTaskPartition").arr
        .find(r => r("task").str == t && r("partition").str == sp)
        .get("decisive")
        .num
        .toInt
      assertEquals(sec("labelledPairs").num.toInt, decisive, s"$sp/$t")
    }
    // the predictions file holds no UNSURE row
    val preds = Files
      .readString(out.resolve("predictions.jsonl"))
      .linesIterator
      .drop(1)
      .map(ujson.read(_))
      .toVector
    assert(preds.forall(_("label").str != "UNSURE"))
  }
}
