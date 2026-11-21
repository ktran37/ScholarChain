package org.scholarchain.core

import munit.FunSuite

import ViolationCode.*

/** P15-WO-11: the partition key `lookupKey` of the shared `EvidenceLookup` table (design
  * `docs/agent-runs/phase-15/work-orders/P15-WO-EV-shared-evidence-lookup.md`). The writer and the
  * reader both call `StableIds.evidenceLookupKey`, so they cannot disagree.
  *
  * The golden values were computed with an independent Python implementation of the documented
  * formula (`Hashing.hash32`; the same script reproduces the frozen bundle ID golden of
  * `StableIdsSpec`), not with this module.
  */
class EvidenceLookupKeySpec extends FunSuite with TestSupport {

  private val Ev = "ev-text-chunk-23dd6d0f322777cd66536531914f0de2"
  private val Ev2 = "ev-text-chunk-00000000000000000000000000000001"

  private def key(principal: String, evidenceId: String): String =
    ok(StableIds.evidenceLookupKey(principal, evidenceId))

  test("lookup key = el- + hash32(evidence-lookup/v1, principal, evidenceId) (golden)") {
    assertEquals(key("course-client", Ev), "el-7cf5cac5e7ff209f62d2ab975e42e8ff")
    assertEquals(key("other-client", Ev), "el-741129de57a5242a52cb82ba2853432e")
    assertEquals(
      key("course-client", Ev),
      "el-" + Hashing.hash32("evidence-lookup/v1", "course-client", Ev)
    )
  }

  test("lookup key is deterministic") {
    val first = key("course-client", Ev)
    (1 to 5).foreach(_ => assertEquals(key("course-client", Ev), first))
  }

  test("distinct principals give distinct keys for one evidence ID") {
    val principals = Vector("course-client", "other-client", "a", "A", "svc:reader", "user@x")
    val keys = principals.map(key(_, Ev))
    assertEquals(keys.distinct.size, principals.size, keys.mkString(", "))
  }

  test("distinct evidence IDs give distinct keys for one principal") {
    assertNotEquals(key("course-client", Ev), key("course-client", Ev2))
  }

  test("the principal and the evidence ID are not interchangeable parts") {
    // hash32 length-prefixes each part; the order of the parts is fixed.
    assertNotEquals(key("ab", Ev), key("a", Ev))
    assertNotEquals(
      Hashing.hash32("evidence-lookup/v1", "course-client", Ev),
      Hashing.hash32("evidence-lookup/v1", Ev, "course-client")
    )
  }

  test("format: el- and 32 lowercase hex; accepted by IdFormat, not another ID kind") {
    val k = key("course-client", Ev)
    assert(k.matches("^el-[0-9a-f]{32}$"), k)
    assert(IdFormat.isEvidenceLookupKey(k), k)
    assert(!IdFormat.isBundleId(k), k)
    assert(!IdFormat.isEvidenceId(k), k)
    assert(!IdFormat.isRunId(k), k)
  }

  test("IdFormat.isEvidenceLookupKey rejects every other shape") {
    val good = "el-7cf5cac5e7ff209f62d2ab975e42e8ff"
    Seq(
      null,
      "",
      "el-",
      good.dropRight(1),
      good + "0",
      good.toUpperCase,
      "el-7CF5cac5e7ff209f62d2ab975e42e8ff",
      "eb-7cf5cac5e7ff209f62d2ab975e42e8ff",
      "el_7cf5cac5e7ff209f62d2ab975e42e8ff",
      " " + good,
      "el-7cf5cac5e7ff209f62d2ab975e42e8fg"
    ).foreach(s => assert(!IdFormat.isEvidenceLookupKey(s), String.valueOf(s)))
    assert(IdFormat.isEvidenceLookupKey(good))
  }

  test("a blank, padded, oversized, or null principal is MALFORMED_ID at principal") {
    Seq(null, "", "   ", " course-client", "course-client ", "a" * 513).foreach { p =>
      val v = StableIds.evidenceLookupKey(p, Ev).left.getOrElse(fail(s"accepted '$p'"))
      assertEquals((v.code, v.path), (MALFORMED_ID, "principal"), String.valueOf(p))
    }
    assert(StableIds.evidenceLookupKey("a" * 512, Ev).isRight)
  }

  test("an evidence ID that is not an ev- ID is MALFORMED_ID at evidenceId") {
    Seq(
      null,
      "",
      "eb-2c55b730dd937e278c81953cc1c3781e",
      "ev-text-chunk-23DD6D0F322777CD66536531914F0DE2",
      " " + Ev
    ).foreach { e =>
      val v = StableIds.evidenceLookupKey("course-client", e).left.getOrElse(fail(s"accepted '$e'"))
      assertEquals((v.code, v.path), (MALFORMED_ID, "evidenceId"), String.valueOf(e))
    }
  }

  test("a rejected principal or evidence ID is never echoed in the violation") {
    val sentinel = "SENTINEL-WO11"
    val v1 = StableIds.evidenceLookupKey(s" $sentinel", Ev).left.toOption.get
    val v2 = StableIds.evidenceLookupKey("course-client", sentinel).left.toOption.get
    Seq(v1, v2).foreach(v => assert(!v.toString.contains(sentinel), v.toString))
  }
}
