package org.scholarchain.entityresolution.review

import java.nio.file.Files

import scala.jdk.CollectionConverters.*

import TestSupport.root

class BatchSpec extends munit.FunSuite {
  private val queuePath = root.resolve("modules/entity-resolution/review-queue/review-queue.jsonl")
  private lazy val queueText = Files.readString(queuePath)
  private lazy val queue = QueueIO.read(queueText).toOption.get
  private lazy val sel = BatchDesign.select(queue)

  test("the batch has at least 200 distinct pairs and covers both tasks") {
    assertEquals(sel.picks.size, 200)
    assertEquals(sel.picks.map(_.entry.pairId).distinct.size, 200)
    assertEquals(sel.picks.map(_.entry.task).toSet, Task.values.toSet)
    assert(sel.picks.forall(p => !p.entry.synthetic && p.entry.countsTowardTarget))
  }

  test("every non-empty non-trivial stratum of each task is represented (min 5 or all)") {
    for (((t, s), pop) <- sel.population if s != BatchDesign.TrivialStratum) {
      val got = sel.picks.count(p => p.entry.task == t && p.stratum == s)
      assert(got >= math.min(pop, BatchDesign.MinPerStratum), s"$t/$s: $got of $pop")
    }
  }

  test("trivial same-work pairs appear only as a small documented control sample") {
    val control = sel.picks.filter(_.control)
    assert(control.forall(_.stratum == BatchDesign.TrivialStratum))
    for (t <- Task.values) assert(control.count(_.entry.task == t) <= BatchDesign.ControlPerTask)
    assert(sel.picks.filter(_.stratum == BatchDesign.TrivialStratum).forall(_.control))
    assert(control.size <= 2 * BatchDesign.ControlPerTask)
  }

  test("the batch is spread over independent components, not the largest one") {
    val comps = sel.picks.groupBy(_.component).view.mapValues(_.size).toMap
    assert(comps.size >= 20, comps.size.toString)
    val whole = Components.of(queue.map(e => e.pairId -> e.groupKeys))
    val queueComps = whole.values.toSet.size
    // most queue components are represented
    assert(comps.size.toDouble / queueComps >= 0.8, s"${comps.size} of $queueComps")
  }

  test("selection is deterministic, independent of queue order, and reads no labels") {
    val again = BatchDesign.select(queue.reverse)
    assertEquals(again.picks.map(_.entry.pairId), sel.picks.map(_.entry.pairId))
    val other = BatchDesign.select(queue, seed = "another-seed")
    assertNotEquals(other.picks.map(_.entry.pairId).toSet, sel.picks.map(_.entry.pairId).toSet)
    // the selection function's inputs are queue entries, a size and a seed only
    val src = Files.readString(
      root.resolve(
        "modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/review/Batch.scala"
      )
    )
    assert(!src.contains("LabelFile.validate") && !src.contains("LabelValue"))
  }

  test("a smaller queue yields all eligible pairs and reports the shortfall") {
    val small = queue.take(30)
    val s = BatchDesign.select(small)
    assertEquals(s.picks.size, small.count(e => !e.synthetic && e.countsTowardTarget))
    assert(s.shortfalls.exists(_.contains("only")))
  }

  test("the manifest reports per-task and per-stratum counts, components and the effective size") {
    val m = BatchDesign.manifest(sel, "queuesha")
    assertEquals(m("selectedPairs").num.toInt, 200)
    assertEquals(m("distinctPairs").num.toInt, 200)
    assertEquals(
      m("effectiveIndependentSampleSize")("value").num.toInt,
      m("componentsCovered").num.toInt
    )
    assertEquals(m("perTask").arr.map(_("selected").num.toInt).sum, 200)
    assertEquals(m("perStratum").arr.size, 2 * (BatchDesign.Strata.size + 1))
    assert(
      m("shortfalls").arr.exists(_.str.contains("CJK")),
      "CJK has no pair in the queue and must be reported"
    )
    // hash
    val body = ujson.Obj.from(m.value.toSeq.filterNot(_._1 == "manifestSha256"))
    assertEquals(m("manifestSha256").str, org.scholarchain.core.Hashing.textHash(ujson.write(body)))
  }

  test(
    "freeze-batch writes the three files, is repeatable, never overwrites, and holds only the batch"
  ) {
    val dir = Files.createTempDirectory("er-batch")
    val args = Vector("freeze-batch", "--queue", queuePath.toString, "--out-dir", dir.toString)
    assertEquals(ReviewCli.exec(args), 0)
    val names = Files.list(dir).iterator.asScala.map(_.getFileName.toString).toSet
    assertEquals(
      names,
      Set("batch-manifest.json", "batch-labeling-sheet.csv", "batch-labels-template.csv")
    )
    val first = names.map(n => n -> Files.readString(dir.resolve(n))).toMap
    assertEquals(ReviewCli.exec(args), 0)
    assertEquals(names.map(n => n -> Files.readString(dir.resolve(n))).toMap, first)
    // sheet and template contain exactly the batch pair ids
    val ids = ujson.read(first("batch-manifest.json"))("pairs").arr.map(_("pairId").str).toSet
    val sheetIds = Csv.parse(first("batch-labeling-sheet.csv")).toOption.get.tail.map(_.head).toSet
    val tmplIds = Csv.parse(first("batch-labels-template.csv")).toOption.get.tail.map(_.head).toSet
    assertEquals(sheetIds, ids)
    assertEquals(tmplIds, ids)
    assert(
      Csv
        .parse(first("batch-labels-template.csv"))
        .toOption
        .get
        .tail
        .forall(_.tail.forall(_.isEmpty))
    )
    // the template passes the label validator as "unlabelled"
    val rep = LabelFile
      .validate(first("batch-labels-template.csv"), queue, java.time.Instant.now())
      .toOption
      .get
    assertEquals((rep.accepted.size, rep.rejected.size), (0, 0))
    // frozen: a different queue (smaller) does not overwrite
    val q2 = dir.resolve("q2.jsonl")
    Files.writeString(q2, queueText.linesIterator.take(80).mkString("\n") + "\n")
    assertEquals(
      ReviewCli.exec(Vector("freeze-batch", "--queue", q2.toString, "--out-dir", dir.toString)),
      1
    )
    assertEquals(Files.readString(dir.resolve("batch-manifest.json")), first("batch-manifest.json"))
  }
}
