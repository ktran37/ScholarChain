package org.scholarchain.entityresolution.review

import java.time.Instant

import TestSupport.*

class LabelFileSpec extends munit.FunSuite {
  private val now = Instant.parse("2026-11-06T12:00:00Z")
  private def entry(
      id: String,
      t: Task = Task.WORK_RESOLUTION,
      keys: Vector[String] = Vector.empty
  ) =
    QueueEntry(id, t, "A:" + id, "B:" + id, false, true, Vector.empty, keys)
  private val queue = Vector(entry("p1"), entry("p2"), entry("p3"), entry("p4"))
  private def csv(rows: String*) = (LabelFile.Header.mkString(",") +: rows).mkString("\n") + "\n"
  private def check(rows: String*) = LabelFile.validate(csv(rows*), queue, now).toOption.get

  test("a complete row is accepted") {
    val r = check("p1,MATCH,Jane Doe,2026-11-05T10:00:00Z,SINGLE_REVIEWER,ok")
    assertEquals(r.accepted.map(_.pairId), Vector("p1"))
    assertEquals(r.rejected, Vector.empty[LabelRejection])
  }
  test("blank rows are unlabelled, not accepted") {
    val r = check("p1,,,,,")
    assertEquals((r.accepted.size, r.unlabelledRows), (0, 1))
  }
  test("P5-WO-29 F4: a notes-only row is a partly filled row, rejected, not unlabelled") {
    val r = check("p1,,,,,hard")
    assertEquals((r.accepted.size, r.unlabelledRows, r.rejected.size), (0, 0, 1))
  }
  test("missing reviewer or timestamp is rejected") {
    assertEquals(check("p1,MATCH,,2026-11-05T10:00:00Z,SINGLE_REVIEWER,").rejected.size, 1)
    assertEquals(check("p1,MATCH,Jane Doe,,SINGLE_REVIEWER,").rejected.size, 1)
    assertEquals(check("p1,MATCH,Jane Doe,yesterday,SINGLE_REVIEWER,").rejected.size, 1)
    assertEquals(check("p1,MATCH,Jane Doe,2027-01-01T00:00:00Z,SINGLE_REVIEWER,").rejected.size, 1)
    assertEquals(check("p1,MATCH,Jane Doe,2026-11-05T10:00:00Z,,").rejected.size, 1)
  }
  test("unknown and duplicate pair ids are rejected") {
    val r = check(
      "zzz,MATCH,Jane Doe,2026-11-05T10:00:00Z,SINGLE_REVIEWER,",
      "p2,MATCH,Jane Doe,2026-11-05T10:00:00Z,SINGLE_REVIEWER,",
      "p2,NON_MATCH,Jane Doe,2026-11-05T10:00:00Z,SINGLE_REVIEWER,"
    )
    assertEquals(r.accepted.size, 0)
    assertEquals(r.rejected.size, 3)
  }
  test("tool suggestion values and tool or agent reviewers are never accepted") {
    assertEquals(
      check("p1,LIKELY_MATCH,Jane Doe,2026-11-05T10:00:00Z,SINGLE_REVIEWER,").accepted.size,
      0
    )
    for (who <- Seq("claude", "entity-resolution-review-tool", "agent-1", "human", "TBD"))
      assertEquals(
        check(s"p1,MATCH,$who,2026-11-05T10:00:00Z,SINGLE_REVIEWER,").accepted.size,
        0,
        who
      )
  }
  test("a header with a suggestion column is refused as a whole") {
    val bad =
      "pairId,label,reviewer,reviewedAt,adjudicationStatus,notes,agentSuggestionUnreviewed\np1,MATCH,Jane Doe,2026-11-05T10:00:00Z,SINGLE_REVIEWER,,LIKELY_MATCH\n"
    assert(LabelFile.validate(bad, queue, now).isLeft)
  }
  test("synthetic or excluded queue pairs cannot be labelled") {
    val q = Vector(entry("p1").copy(synthetic = true, countsTowardTarget = false))
    val r = LabelFile
      .validate(csv("p1,MATCH,Jane Doe,2026-11-05T10:00:00Z,SINGLE_REVIEWER,"), q, now)
      .toOption
      .get
    assertEquals(r.accepted.size, 0)
  }
  test("UNSURE is accepted as a label, assigned with its group, and excluded from metrics") {
    // superseded expectation (entity-work-grouped-split/1: UNSURE stayed out of the split); since the
    // 2026-11-06 human decision UNSURE is assigned by the same grouping and excluded only from
    // calibration and metrics (see Round7ReviewSpec)
    val r = check("p1,UNSURE,Jane Doe,2026-11-05T10:00:00Z,SINGLE_REVIEWER,hard")
    assertEquals(r.accepted.size, 1)
    assertEquals(SplitDesign.assign(r.accepted, queue).map(_.label), Vector(LabelValue.UNSURE))
  }
}

class SplitSpec extends munit.FunSuite {
  private val now = Instant.parse("2026-11-06T12:00:00Z")
  private def entry(i: Int, keys: Vector[String], t: Task = Task.WORK_RESOLUTION) =
    QueueEntry(s"p$i", t, s"A:$i", s"B:$i", false, true, Vector.empty, keys)
  private def label(e: QueueEntry, v: LabelValue = LabelValue.MATCH) =
    Label(e.pairId, e.task, v, "Jane Doe", now, "SINGLE_REVIEWER", "")

  // 60 works, each with a pair; every third pair shares an entity with the next one.
  private val queue = (0 until 60).map { i =>
    entry(
      i,
      Vector(
        s"work:doi:10.1/$i"
      ) ++ (if (i % 3 == 0) Vector(s"orcid:0000-0000-0000-$i", s"name:e$i")
            else Vector.empty) ++ (if (i % 3 == 1) Vector(s"name:e${i - 1}") else Vector.empty)
    )
  }.toVector
  private val labels = queue.map(label(_))

  test("assignment is deterministic and independent of input order") {
    val a = SplitDesign.assign(labels, queue)
    val b = SplitDesign.assign(labels.reverse, queue.reverse)
    assertEquals(a, b)
  }
  test("bucket is a documented function of seed and component key") {
    assertEquals(SplitDesign.bucket("s", "k"), SplitDesign.bucket("s", "k"))
    assert(SplitDesign.bucket("s", "k") >= 0 && SplitDesign.bucket("s", "k") < 100)
    assert((0 until 200).map(i => SplitDesign.bucket("seed", s"k$i")).toSet.size > 50)
  }
  test("entities and works are never split; both splits are used") {
    val a = SplitDesign.assign(labels, queue)
    assertEquals(SplitDesign.leakage(a, queue), Vector.empty[String])
    assert(a.exists(_.split == Split.CALIBRATION) && a.exists(_.split == Split.HELD_OUT))
    val shared = a.filter(x => x.groupKeys.contains("name:e0")).map(_.split).toSet
    assertEquals(shared.size, 1)
  }
  test("the leakage check detects a work, an entity and a duplicate pair across splits") {
    val a = SplitDesign.assign(labels, queue)
    val first = a.head
    val sameWork = first.copy(
      pairId = "px",
      split = if (first.split == Split.CALIBRATION) Split.HELD_OUT else Split.CALIBRATION
    )
    val q2 = queue :+ entry(1000, first.groupKeys)
    assert(SplitDesign.leakage(a :+ sameWork, q2).exists(_.startsWith("leak: work")))
    val entityOnly = sameWork.copy(groupKeys = first.groupKeys.filter(_.startsWith("name:")))
    val withEntity = a.find(_.groupKeys.exists(_.startsWith("name:"))).get
    val leakEntity = entityOnly.copy(
      groupKeys = withEntity.groupKeys.filter(_.startsWith("name:")),
      split = if (withEntity.split == Split.CALIBRATION) Split.HELD_OUT else Split.CALIBRATION
    )
    assert(SplitDesign.leakage(a :+ leakEntity, q2).exists(_.startsWith("leak: entity")))
    val dup = withEntity.copy(
      pairId = "pdup",
      groupKeys = Vector("work:unrelated"),
      split = if (withEntity.split == Split.CALIBRATION) Split.HELD_OUT else Split.CALIBRATION
    )
    val q3 = queue :+ QueueEntry(
      "pdup",
      withEntity.task,
      "B:" + withEntity.pairId.drop(1),
      "A:" + withEntity.pairId.drop(1),
      false,
      true,
      Vector.empty,
      Vector("work:unrelated")
    )
    assert(SplitDesign.leakage(a :+ dup, q3).exists(_.contains("duplicate pair")))
  }
  test("the frozen manifest verifies, and detects changed labels and edits") {
    val a = SplitDesign.assign(labels, queue)
    // `queue` is passed so that the per-stratum descriptive fields are the ones `verify` recomputes
    val m = SplitDesign.manifest(a, labels, "qsha", "lsha", queue = queue)
    assertEquals(SplitDesign.verify(m, labels, queue, "lsha", "qsha"), Vector.empty[String])
    assert(SplitDesign.verify(m, labels, queue, "other", "qsha").nonEmpty)
    val edited = ujson.read(ujson.write(m)); edited("assignments")(0)("split") = "HELD_OUT"
    assert(SplitDesign.verify(edited, labels, queue, "lsha", "qsha").nonEmpty)
  }
  test(
    "UNSURE pairs are assigned, listed as excluded from metrics; empty strata have zero counts"
  ) {
    val ls = labels.take(5) :+ label(queue(5), LabelValue.UNSURE)
    val a = SplitDesign.assign(ls, queue)
    assertEquals(a.size, 6)
    assertEquals(a.count(_.label == LabelValue.UNSURE), 1)
    val m = SplitDesign.manifest(a, ls, "q", "l")
    assertEquals(m("unsureExcluded").arr.map(_.str).toVector, Vector("p5"))
    assertEquals(m("countsByTaskAndSplit").arr.size, 4)
    assert(m("countsByTaskAndSplit").arr.exists(_("pairs").num.toInt == 0))
  }
  test(
    "on the committed queue the split design is feasible and keeps a work together across tasks"
  ) {
    val entries = QueueIO.read(samples.files("review-queue.jsonl")).toOption.get
    val fake = entries.map(e =>
      Label(e.pairId, e.task, LabelValue.MATCH, "Jane Doe", now, "SINGLE_REVIEWER", "")
    )
    val a = SplitDesign.assign(fake, entries)
    assertEquals(SplitDesign.leakage(a, entries), Vector.empty[String])
  }
}
