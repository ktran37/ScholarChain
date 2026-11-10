package org.scholarchain.entityresolution.review

import java.time.Instant

// P5-WO-29 F1: the split components are computed over the WHOLE queue (every entry, every group key,
// both tasks), not over the labelled pairs only. An unlabelled pair that shares keys with two labelled
// pairs must therefore put them in one component: same split, same component key.
class SplitBridgeSpec extends munit.FunSuite {
  private val now = Instant.parse("2026-11-06T12:00:00Z")
  private def entry(id: String, keys: Vector[String], t: Task = Task.WORK_RESOLUTION) =
    QueueEntry(id, t, "A:" + id, "B:" + id, false, true, Vector.empty, keys)
  private def label(e: QueueEntry, v: LabelValue = LabelValue.MATCH) =
    Label(e.pairId, e.task, v, "Jane Doe", now, "SINGLE_REVIEWER", "")

  // p1 and p2 share no key with each other; the unlabelled bridge p3 carries both of their keys.
  private val p1 = entry("p1", Vector("work:w1"))
  private val p2 = entry("p2", Vector("work:w2"))
  private val bridge = entry("p3", Vector("work:w1", "work:w2"), Task.RESEARCHER_IDENTITY)
  private val queue = Vector(p1, p2, bridge)
  private val labels = Vector(label(p1), label(p2))

  test("two labelled pairs linked only through an unlabelled bridge share a component key") {
    val a = SplitDesign.assign(labels, queue).map(x => x.pairId -> x).toMap
    assertEquals(a("p1").componentKey, "work:w1")
    assertEquals(a("p2").componentKey, "work:w1")
  }

  test("the bridged labelled pairs get the same split") {
    val a = SplitDesign.assign(labels, queue).map(x => x.pairId -> x).toMap
    assertEquals(a("p1").split, a("p2").split)
  }

  test("check-split passes on a manifest whose labelled pairs are bridged") {
    val a = SplitDesign.assign(labels, queue)
    val m = SplitDesign.manifest(a, labels, "qsha", "lsha", queue = queue)
    assertEquals(SplitDesign.verify(m, labels, queue, "lsha", "qsha"), Vector.empty[String])
  }

  test("the leakage check runs on queue-level components and flags a bridged pair split apart") {
    // a hand-made assignment that puts the bridged pairs in different splits: no shared key is
    // visible among the labelled assignments, so only a queue-level component check can see it
    val apart = Vector(
      Assignment(
        "p1",
        Task.WORK_RESOLUTION,
        Split.CALIBRATION,
        "work:w1",
        p1.groupKeys,
        LabelValue.MATCH
      ),
      Assignment(
        "p2",
        Task.WORK_RESOLUTION,
        Split.HELD_OUT,
        "work:w1",
        p2.groupKeys,
        LabelValue.MATCH
      )
    )
    assert(SplitDesign.leakage(apart, queue).nonEmpty)
  }
}
