package org.scholarchain.storage.api

import munit.FunSuite

import org.scholarchain.core.{SchemaVersion, SchemaVersions}
import org.scholarchain.storage.api.schema.*

/** P11-REPAIR-11: every Spark loader table takes its record contract from core `SchemaVersions` (no
  * version literal to drift), reads every version that contract can read, and nothing else.
  */
class LoaderVersionsSpec extends FunSuite {

  /** The core contract of each loader table (README Phase 7 DynamoDB). */
  private val expected: Map[String, SchemaVersion] = Map(
    "researcher-metrics" -> SchemaVersions.ResearcherMetrics,
    "researcher-resolution" -> SchemaVersions.ResearcherResolution,
    "researcher-uncertainty" -> SchemaVersions.ResearcherUncertainty,
    "component-membership" -> SchemaVersions.ComponentMembership,
    "community-membership" -> SchemaVersions.CommunityMembership,
    "bridges" -> SchemaVersions.BridgeRecord,
    "coreness" -> SchemaVersions.CorenessRecord,
    "path-evidence" -> SchemaVersions.PathEvidence,
    "edge-support" -> SchemaVersions.EdgeSupportRecord,
    "affiliation-edges" -> SchemaVersions.AffiliationEdge,
    "work-topic-links" -> SchemaVersions.WorkTopicLink
  )

  test("every loader table's record contract is the core SchemaVersions object") {
    assertEquals(Tables.loaderTables.map(_.id).toSet, expected.keySet)
    Tables.loaderTables.foreach { t =>
      assert(t.recordContract.exists(_ eq expected(t.id)), t.id)
      assertEquals(t.recordSchemaVersion, Some(expected(t.id).current), t.id)
      assertEquals(t.readableRecordVersions, expected(t.id).readable.toVector.sorted, t.id)
    }
    // Control, query runtime and evidence lookup tables hold no loader record.
    (Tables.control ++ Tables.queryRuntime :+ Tables.EvidenceLookup).foreach { t =>
      assertEquals(t.recordContract, None, t.id)
      assertEquals(t.recordSchemaVersion, None, t.id)
      assert(!t.readsRecordVersion(SchemaVersions.ResearcherResolution.current), t.id)
    }
  }

  test("researcher-resolution and researcher-uncertainty read v1 and v2, write v2, refuse others") {
    val res = Tables.loaderTable("researcher-resolution").get
    val unc = Tables.loaderTable("researcher-uncertainty").get
    assertEquals(res.recordSchemaVersion, Some("researcher-resolution-v2"))
    assertEquals(unc.recordSchemaVersion, Some("researcher-uncertainty-v2"))
    assertEquals(
      res.readableRecordVersions,
      Vector("researcher-resolution-v1", "researcher-resolution-v2")
    )
    assertEquals(
      unc.readableRecordVersions,
      Vector("researcher-uncertainty-v1", "researcher-uncertainty-v2")
    )
    Vector("researcher-resolution-v1", "researcher-resolution-v2").foreach(v =>
      assert(res.readsRecordVersion(v), v)
    )
    Vector("researcher-uncertainty-v1", "researcher-uncertainty-v2").foreach(v =>
      assert(unc.readsRecordVersion(v), v)
    )
    Vector(
      "researcher-resolution-v3",
      "researcher-resolution-v0",
      "Researcher-Resolution-v1",
      " researcher-resolution-v1",
      "researcher-uncertainty-v2",
      "",
      null
    ).foreach(v => assert(!res.readsRecordVersion(v), String.valueOf(v)))
    Vector("researcher-uncertainty-v3", "researcher-resolution-v2", "", null)
      .foreach(v => assert(!unc.readsRecordVersion(v), String.valueOf(v)))
  }

  test("a loader table reads exactly the versions its core contract reads") {
    Tables.loaderTables.foreach { t =>
      val c = expected(t.id)
      c.readable.foreach(v => assert(t.readsRecordVersion(v), s"${t.id} $v"))
      SchemaVersions.allKnown
        .flatMap(_.readable)
        .filterNot(c.readable)
        .foreach(v => assert(!t.readsRecordVersion(v), s"${t.id} must not read $v"))
    }
  }
}
