package org.scholarchain.entityresolution.review

import java.nio.file.Files
import java.time.Instant

import TestSupport.root

/** Queue-only partition assignment (`QueueSplit`) and its queue-only leakage check.
  *
  * The partition of a pair is a function of the queue alone: the bucket rule of
  * `entity-work-grouped-split/6` applied to the whole-queue component key. These tests show that
  * labels cannot move a pair, that the leakage check finds a planted cross-partition component, and
  * that the queue-only partition reproduces the labelled split design on the committed queue.
  */
class QueueSplitSpec extends munit.FunSuite {
  private val now = Instant.parse("2026-11-09T12:00:00Z")

  private def entry(id: Int, t: Task, keys: String*): QueueEntry =
    QueueEntry(
      ReviewPair.idOf(t, s"A:$id", s"B:$id"),
      t,
      s"A:$id",
      s"B:$id",
      false,
      true,
      Vector.empty,
      keys.toVector
    )

  // p1 and p2 share "name:x" (one component); p5 and p6 share nothing with another pair.
  private val queue: Vector[QueueEntry] = Vector(
    entry(1, Task.RESEARCHER_IDENTITY, "name:x", "orcid:1"),
    entry(2, Task.RESEARCHER_IDENTITY, "name:x"),
    entry(3, Task.WORK_RESOLUTION, "work:w3"),
    entry(4, Task.WORK_RESOLUTION, "work:w4"),
    entry(5, Task.RESEARCHER_IDENTITY, "name:y"),
    entry(6, Task.RESEARCHER_IDENTITY, "name:z")
  )

  private def lab(e: QueueEntry, v: LabelValue) =
    Label(e.pairId, e.task, v, "Jane Doe", now, "SINGLE_REVIEWER", "")

  private val labelsAllMatch: Vector[Label] = queue.map(lab(_, LabelValue.MATCH))
  private val labelsMixed: Vector[Label] = Vector(
    lab(queue(0), LabelValue.NON_MATCH),
    lab(queue(1), LabelValue.UNSURE),
    lab(queue(2), LabelValue.MATCH),
    lab(queue(4), LabelValue.NON_MATCH)
  )

  test("queue-only assignment does not change when labels change") {
    val before = QueueSplit.assign(queue)
    // two different label sets, and the labelled design run over each one
    val underAll = SplitDesign.assign(labelsAllMatch, queue)
    val underMixed = SplitDesign.assign(labelsMixed, queue)
    assertEquals(QueueSplit.assign(queue), before)
    val partOf = before.map(p => p.pairId -> (p.split, p.componentKey)).toMap
    assertEquals(underAll.map(a => a.pairId -> (a.split, a.componentKey)).toMap.size, 6)
    underAll.foreach(a => assertEquals(partOf(a.pairId), (a.split, a.componentKey), a.pairId))
    underMixed.foreach(a => assertEquals(partOf(a.pairId), (a.split, a.componentKey), a.pairId))
    // the two label sets give identical partitions for every pair they both label
    val mixedById = underMixed.map(a => a.pairId -> (a.split, a.componentKey)).toMap
    val allById = underAll.map(a => a.pairId -> (a.split, a.componentKey)).toMap
    assertEquals(mixedById.keySet.map(k => k -> allById(k)).toMap, mixedById)
  }

  test("queue-only assignment covers every queue entry once and keeps a component together") {
    val p = QueueSplit.assign(queue)
    assertEquals(p.map(_.pairId).distinct.size, queue.size)
    val byId = p.map(x => x.pairId -> x).toMap
    assertEquals(byId(queue(0).pairId).split, byId(queue(1).pairId).split)
    assertEquals(byId(queue(0).pairId).componentKey, "name:x")
    assertEquals(byId(queue(1).pairId).componentKey, "name:x")
  }

  test("the bucket rule is the split/6 rule: below 60 is CALIBRATION") {
    QueueSplit.assign(queue).foreach { x =>
      val expected =
        if (SplitDesign.bucket(SplitDesign.Seed, x.componentKey) < 60) Split.CALIBRATION
        else Split.HELD_OUT
      assertEquals(x.split, expected, x.pairId)
    }
  }

  test("clean queue-only partition has an empty leakage list") {
    assertEquals(QueueSplit.leakage(QueueSplit.assign(queue), queue), Vector.empty[String])
  }

  test("leakage check reports a planted cross-partition componentKey") {
    val p = QueueSplit.assign(queue)
    val p1 = p.find(_.pairId == queue(0).pairId).get
    val p2 = p.find(_.pairId == queue(1).pairId).get
    assertEquals(p1.split, p2.split)
    val other = if (p2.split == Split.CALIBRATION) Split.HELD_OUT else Split.CALIBRATION
    // plant: move one member of the component "name:x" to the other partition
    val planted = p.map(x => if (x.pairId == p2.pairId) x.copy(split = other) else x)
    val problems = QueueSplit.leakage(planted, queue)
    assert(problems.nonEmpty, "planted leak was not reported")
    assert(
      problems.exists(s => s.contains("name:x") && s.contains("CALIBRATION")),
      problems.mkString("; ")
    )
  }

  test("leakage check reports a pair assigned to both partitions") {
    val p = QueueSplit.assign(queue)
    val first = p.head
    val other = if (first.split == Split.CALIBRATION) Split.HELD_OUT else Split.CALIBRATION
    val planted = p :+ first.copy(split = other)
    val problems = QueueSplit.leakage(planted, queue)
    assert(problems.exists(_.contains("assigned more than once")), problems.mkString("; "))
  }

  test("leakage check reports a duplicate pair in swapped orientation") {
    val swapped = QueueEntry(
      ReviewPair.idOf(Task.RESEARCHER_IDENTITY, "B:1", "A:1"),
      Task.RESEARCHER_IDENTITY,
      "B:1",
      "A:1",
      false,
      true,
      Vector.empty,
      Vector("name:x")
    )
    val extended = queue :+ swapped
    val problems = QueueSplit.leakage(QueueSplit.assign(extended), extended)
    assert(problems.exists(_.contains("duplicate pair")), problems.mkString("; "))
  }

  // P5-WO-ADOPT-RULE2: `review-queue/` holds the adopted rule-2 queue (651 pairs); the rule-1 queue
  // (568 pairs) is kept under `review-queue-rule1/`. The equality is checked on both, with the same
  // 200 signed labels.
  Vector(
    ("the adopted rule-2 queue", "modules/entity-resolution/review-queue/review-queue.jsonl", 651),
    (
      "the frozen rule-1 queue",
      "modules/entity-resolution/review-queue-rule1/review-queue.jsonl",
      568
    )
  ).foreach { case (what, rel, expectedPairs) =>
    test(s"on $what the queue-only partition equals the labelled split design") {
      val text = Files.readString(root.resolve(rel))
      val entries = QueueIO.read(text).toOption.get
      assertEquals(entries.size, expectedPairs)
      val labelsText = Files.readString(
        root.resolve("modules/entity-resolution/review-queue/batch-labels-reviewed.csv")
      )
      val report = LabelFile.validate(labelsText, entries, now).toOption.get
      assertEquals(report.accepted.size, 200)
      val part = QueueSplit.assign(entries)
      val partOf = part.map(p => p.pairId -> (p.split, p.componentKey)).toMap
      val labelled = SplitDesign.assign(report.accepted, entries)
      assertEquals(labelled.size, 200)
      labelled.foreach(a => assertEquals(partOf(a.pairId), (a.split, a.componentKey), a.pairId))
      assertEquals(QueueSplit.leakage(part, entries), Vector.empty[String])
    }
  }

  test("queue-only partition reproduces every pair of the frozen split manifest") {
    // The frozen split manifest is not committed to the repository. It is read only when its path
    // is given in ER_FROZEN_SPLIT_MANIFEST; otherwise this test is skipped, not passed.
    // P5-WO-ADOPT-RULE2: that 200-row split was frozen over the rule-1 queue, so the cross-check
    // reads the frozen rule-1 copy under `review-queue-rule1/`, not the adopted rule-2 queue.
    val path = sys.env.get("ER_FROZEN_SPLIT_MANIFEST")
    assume(path.isDefined, "ER_FROZEN_SPLIT_MANIFEST is not set: frozen cross-check not run")
    val manifest = ujson.read(Files.readString(java.nio.file.Paths.get(path.get)))
    assertEquals(manifest("splitVersion").str, SplitDesign.Version)
    val entries = QueueIO
      .read(
        Files.readString(
          root.resolve("modules/entity-resolution/review-queue-rule1/review-queue.jsonl")
        )
      )
      .toOption
      .get
    val partOf = QueueSplit.assign(entries).map(p => p.pairId -> (p.split, p.componentKey)).toMap
    val rows = manifest("assignments").arr.toVector
    assertEquals(rows.size, 200)
    rows.foreach { r =>
      val id = r("pairId").str
      val frozen = (Split.valueOf(r("split").str), r("componentKey").str)
      assertEquals(partOf.get(id), Some(frozen), id)
    }
  }
}
