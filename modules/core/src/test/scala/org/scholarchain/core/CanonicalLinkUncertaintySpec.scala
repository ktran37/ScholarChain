package org.scholarchain.core

import munit.FunSuite

import ViolationCode.*

/** P11-REPAIR-04 Part 2 (code review finding P11-R1-12; human decision "Flag it"): a LINKED
  * `CanonicalLink` whose cluster contains a pair that a REJECTED decision separated carries a typed
  * uncertainty (`canonical-link-v2`). Clustering is unchanged; only the link records the signal.
  *
  * Fixtures are fictional and synthetic: `Fixtures.B` and `Fixtures.M0`..`M2`, decision IDs
  * computed with `StableIds.resolutionDecisionId`.
  */
class CanonicalLinkUncertaintySpec extends FunSuite with TestSupport {
  import Fixtures.*

  private val Task = ResolutionTask.RESEARCHER_IDENTITY
  private val Policy = "er-v1"
  private val M2 = "am-v1:" + "0" * 31 + "2"

  /** Accepted M0~M1 (supports the link of M0) and the REJECTED pair M0~M2 in the same cluster. */
  private val Accepted = ok(StableIds.resolutionDecisionId(Task, M0, M1, Policy))
  private val Rejected = ok(StableIds.resolutionDecisionId(Task, M0, M2, Policy))
  private val Rejected2 = ok(StableIds.resolutionDecisionId(Task, M1, M2, Policy))

  private val flag = LinkUncertainty(
    LinkUncertaintyReason.CLUSTER_CONTAINS_REJECTED_PAIR,
    Vector(Rejected, Rejected2).sorted
  )

  private val link: CanonicalLink = CanonicalLink(
    linkId = ok(StableIds.canonicalLinkId(Task, B, M0, Policy)),
    task = Task,
    canonicalId = B,
    memberId = M0,
    sourceQualifiedIds = Vector("dblp:conf/example/Example2024#0"),
    decisionIds = Vector(Accepted),
    linkStatus = LinkStatus.LINKED,
    policyVersion = Policy,
    provenance = derivedProv(SchemaVersions.CanonicalLink, "er/links/1")
  )

  private val flagged = link.copy(uncertainty = Vector(flag))

  private def valid(l: CanonicalLink): Unit =
    assertEquals(CanonicalLink.validator.validate(l), Vector.empty[Violation])

  private def bad(l: CanonicalLink, code: ViolationCode, path: String): Unit = {
    val vs = CanonicalLink.validator.validate(l)
    assert(vs.exists(v => v.code == code && v.path == path), s"expected $code at $path: $vs")
    assert(Contracts.write(l).isLeft)
  }

  private def mutate(json: String)(f: ujson.Value => Unit): String = {
    val js = ujson.read(json)
    f(js)
    ujson.write(js)
  }

  // ---- schema version ---------------------------------------------------------------------------

  test("canonical-link-v2 is current; canonical-link-v1 stays readable") {
    assertEquals(SchemaVersions.CanonicalLink.current, "canonical-link-v2")
    assertEquals(
      SchemaVersions.CanonicalLink.readable,
      Set("canonical-link-v1", "canonical-link-v2")
    )
    assertEquals(link.provenance.schemaVersion, "canonical-link-v2")
    // a Spark or load manifest may still list a table of canonical-link-v1 records
    assert(ManifestCheck.knownSchema("canonical-link-v1"))
    assert(ManifestCheck.knownSchema("canonical-link-v2"))
    assert(!ManifestCheck.knownSchema("canonical-link-v0"))
    assert(!ManifestCheck.knownSchema("canonical-link-v3"))
  }

  // ---- wire ---------------------------------------------------------------------------------------

  test("the field defaults to empty and is always written; a flagged link round-trips") {
    assertEquals(link.uncertainty, Vector.empty[LinkUncertainty])
    val written: String = okAll(Contracts.write(link))
    val plain = ujson.read(written)
    assertEquals(plain("uncertainty"), ujson.Arr())
    valid(flagged)
    val json = okAll(Contracts.write(flagged))
    assertEquals(okAll(Contracts.read[CanonicalLink](json)), flagged)
    // frozen wire form of the new field
    assertEquals(
      ujson.read(json)("uncertainty"),
      ujson.Arr(
        ujson.Obj(
          "reason" -> "CLUSTER_CONTAINS_REJECTED_PAIR",
          "decisionIds" -> ujson.Arr.from(Vector(Rejected, Rejected2).sorted.map(ujson.Str(_)))
        )
      )
    )
    // field order: the new field is last, so the v1 fields keep their order and position
    assertEquals(
      ujson.read(json).obj.keys.toVector,
      Vector(
        "linkId",
        "task",
        "canonicalId",
        "memberId",
        "sourceQualifiedIds",
        "exactIdentifiers",
        "decisionIds",
        "linkStatus",
        "policyVersion",
        "provenance",
        "uncertainty"
      )
    )
  }

  test("a positional constructor call written for canonical-link-v1 still compiles") {
    // the ten v1 parameters in order (entity-resolution, Spark and adversarial tests call it so)
    val positional = CanonicalLink(
      link.linkId,
      link.task,
      link.canonicalId,
      link.memberId,
      link.sourceQualifiedIds,
      link.exactIdentifiers,
      link.decisionIds,
      link.linkStatus,
      link.policyVersion,
      link.provenance
    )
    assertEquals(positional, link)
  }

  test("a canonical-link-v1 record without the field still reads, with empty uncertainty") {
    val v1 = mutate(okAll(Contracts.write(link))) { js =>
      js.obj.remove("uncertainty")
      js("provenance")("schemaVersion") = "canonical-link-v1"
    }
    val read = okAll(Contracts.read[CanonicalLink](v1))
    assertEquals(read.uncertainty, Vector.empty[LinkUncertainty])
    assertEquals(read.provenance.schemaVersion, "canonical-link-v1")
    // and a v2 record that omits the field reads the same way (the codec default)
    val v2 = mutate(okAll(Contracts.write(link)))(_.obj.remove("uncertainty"))
    assertEquals(okAll(Contracts.read[CanonicalLink](v2)), link)
  }

  test("wire negatives: unknown reason, null field, null entry, unknown key") {
    val json = okAll(Contracts.write(flagged))
    assertEquals(
      codesOf(
        Contracts.read[CanonicalLink](mutate(json)(_("uncertainty")(0)("reason") = "MAYBE"))
      ),
      Set(UNKNOWN_ENUM_VALUE)
    )
    assert(
      codesOf(Contracts.read[CanonicalLink](mutate(json)(_("uncertainty") = ujson.Null)))
        .contains(MISSING_FIELD)
    )
    assert(
      codesOf(Contracts.read[CanonicalLink](mutate(json)(_("uncertainty") = ujson.Arr(ujson.Null))))
        .contains(MISSING_FIELD)
    )
    assertEquals(
      codesOf(Contracts.read[CanonicalLink](mutate(json)(_("uncertainty")(0)("note") = "x"))),
      Set(MALFORMED_JSON)
    )
    assert(
      codesOf(
        Contracts.read[CanonicalLink](mutate(json)(_("uncertainty")(0).obj.remove("decisionIds")))
      ).contains(MISSING_FIELD)
    )
  }

  // ---- validation ---------------------------------------------------------------------------------

  test("uncertainty is allowed only on a LINKED link") {
    bad(
      flagged.copy(linkStatus = LinkStatus.SINGLETON, decisionIds = Vector.empty),
      INCONSISTENT_RECORD,
      "uncertainty"
    )
    bad(
      flagged.copy(linkStatus = LinkStatus.UNRESOLVED, decisionIds = Vector.empty),
      INCONSISTENT_RECORD,
      "uncertainty"
    )
    bad(flagged.copy(linkStatus = LinkStatus.CONFLICTED), INCONSISTENT_RECORD, "uncertainty")
    // each non-LINKED status is still valid without it
    valid(link.copy(linkStatus = LinkStatus.CONFLICTED))
  }

  test("reasons are distinct; each entry lists at least one decision, ascending, well formed") {
    bad(flagged.copy(uncertainty = Vector(flag, flag)), INCONSISTENT_RECORD, "uncertainty")
    bad(
      flagged.copy(uncertainty = Vector(flag.copy(decisionIds = Vector.empty))),
      INVALID_VALUE,
      "uncertainty[0].decisionIds"
    )
    bad(
      flagged.copy(uncertainty = Vector(flag.copy(decisionIds = flag.decisionIds.reverse))),
      INCONSISTENT_RECORD,
      "uncertainty[0].decisionIds"
    )
    bad(
      flagged.copy(uncertainty = Vector(flag.copy(decisionIds = Vector(Rejected, Rejected)))),
      INCONSISTENT_RECORD,
      "uncertainty[0].decisionIds"
    )
    bad(
      flagged.copy(uncertainty = Vector(flag.copy(decisionIds = Vector("rd-v1:zz")))),
      MALFORMED_ID,
      "uncertainty[0].decisionIds[0]"
    )
    bad(
      flagged.copy(uncertainty = Vector(flag.copy(reason = null))),
      MISSING_FIELD,
      "uncertainty[0].reason"
    )
  }

  test("a rejected-pair decision cannot also support the link") {
    bad(
      flagged.copy(decisionIds = Vector(Accepted, Rejected).sorted),
      INCONSISTENT_RECORD,
      "uncertainty[0].decisionIds"
    )
  }

  test("a canonical-link-v1 record cannot carry uncertainty") {
    val v1 = flagged.copy(provenance = flagged.provenance.copy(schemaVersion = "canonical-link-v1"))
    bad(v1, INCONSISTENT_RECORD, "uncertainty")
    valid(link.copy(provenance = link.provenance.copy(schemaVersion = "canonical-link-v1")))
  }

  test("the link ID does not depend on uncertainty") {
    assertEquals(flagged.linkId, link.linkId)
    assertEquals(
      ok(StableIds.canonicalLinkId(Task, B, M0, Policy)),
      flagged.linkId
    )
  }

  test("LinkUncertaintyReason wire values are the case names") {
    assertEquals(
      LinkUncertaintyReason.values.toVector.map(_.toString),
      Vector("CLUSTER_CONTAINS_REJECTED_PAIR")
    )
    LinkUncertaintyReason.values.foreach { r =>
      assertEquals(
        ScholarPickler.read[LinkUncertaintyReason](ScholarPickler.write(r)),
        r
      )
    }
  }
}
