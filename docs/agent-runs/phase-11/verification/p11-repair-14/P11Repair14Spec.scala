package org.scholarchain.services

import scala.collection.mutable

import munit.FunSuite

import org.scholarchain.services.TestKit.*
import org.scholarchain.services.ports.{FixtureLoader, MemoryKeyValueStore}
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.{TableNames, Tables}

/** Phase 11 repair 14 (storage-engineer P11-REPAIR-11 finding): every item the fixture loader
  * writes carries the `schemaVersion` of the record it stores (the line's
  * `provenance.schemaVersion`), the way the storage loader labels its items, never the table's
  * current writer version (`researcher-resolution-v2` since P11-REPAIR-10, while the vendored Phase
  * 7 lines are `researcher-resolution-v1`).
  */
class P11Repair14Spec extends FunSuite {

  private def names: TableNames =
    TableNames
      .of(config.dynamoDb.get.physicalByLogicalId ++ ServiceComposition.DefaultRuntimeTables)
      .toOption
      .get

  /** A store that records every put (physical table, item) and delegates to `inner`. */
  final class RecordingStore(inner: KeyValueStore) extends KeyValueStore {
    val puts: mutable.ArrayBuffer[(String, Item)] = mutable.ArrayBuffer.empty
    def put(table: String, item: Item, condition: PutCondition) = {
      puts += table -> item; inner.put(table, item, condition)
    }
    def get(table: String, key: ItemKey) = inner.get(table, key)
    def batchGet(table: String, keys: Vector[ItemKey]) = inner.batchGet(table, keys)
    def batchPut(table: String, items: Vector[Item]) = inner.batchPut(table, items)
    def query(
        table: String,
        partition: (String, AttributeValue),
        sortPrefix: Option[String],
        limit: Int,
        startAfter: Option[ItemKey]
    ) = inner.query(table, partition, sortPrefix, limit, startAfter)
  }

  private def loadedItems(): (Vector[(String, Item)], Int) = {
    val n = names
    val store = new RecordingStore(new MemoryKeyValueStore(n))
    val load = FixtureLoader.load(store, n).fold(e => fail(e), identity)
    val registry = n.of(Tables.ArtifactRegistry).toOption.get
    (store.puts.toVector.filterNot(_._1 == registry), load.items)
  }

  test(
    "R14-1: every fixture item's schemaVersion is its record's provenance.schemaVersion (researcher-resolution items say v1)"
  ) {
    val (items, count) = loadedItems()
    assertEquals(items.size, count)
    assert(items.nonEmpty)
    items.foreach { (table, item) =>
      val record = item.string(Tables.Record).get
      val own = ujson.read(record)("provenance")("schemaVersion").str
      assertEquals(item.string(Tables.SchemaVersionAttr), Some(own), s"$table $record")
    }
    val resolutionTable = names.of(Tables.loaderTable("researcher-resolution").get).toOption.get
    val resolution = items.filter(_._1 == resolutionTable).map(_._2)
    assertEquals(resolution.size, 205)
    assertEquals(
      resolution.flatMap(_.string(Tables.SchemaVersionAttr)).distinct,
      Vector("researcher-resolution-v1")
    )
    assertEquals(FixtureLoader.RuleVersion, "services-fixture-load/2")
  }

  private val resolution = Tables.loaderTable("researcher-resolution").get

  private def line(provenance: String): ujson.Value =
    ujson.read(s"""{"researcherId":"openalex:A1","provenance":$provenance}""")

  test("R14-2: the line's own version wins, v1 and v2 alike, whatever the table's writer version") {
    assertEquals(resolution.recordSchemaVersion, Some("researcher-resolution-v2"))
    assertEquals(
      FixtureLoader
        .itemSchemaVersion(resolution, line("""{"schemaVersion":"researcher-resolution-v1"}""")),
      Right("researcher-resolution-v1")
    )
    assertEquals(
      FixtureLoader
        .itemSchemaVersion(resolution, line("""{"schemaVersion":"researcher-resolution-v2"}""")),
      Right("researcher-resolution-v2")
    )
  }

  test("R14-3: fallback to the table's current version only when provenance has no schemaVersion") {
    assertEquals(
      FixtureLoader.itemSchemaVersion(resolution, line("""{"runId":"run-x"}""")),
      resolution.recordSchemaVersion.toRight("none")
    )
  }

  test(
    "R14-4: fail closed: an unreadable, blank or non-string version, or no provenance, is refused"
  ) {
    val unreadable =
      FixtureLoader.itemSchemaVersion(
        resolution,
        line("""{"schemaVersion":"researcher-resolution-v9"}""")
      )
    assert(unreadable.left.exists(_.contains("researcher-resolution-v9")), unreadable)
    assert(
      FixtureLoader.itemSchemaVersion(resolution, line("""{"schemaVersion":"bridge-v1"}""")).isLeft
    )
    assert(FixtureLoader.itemSchemaVersion(resolution, line("""{"schemaVersion":" "}""")).isLeft)
    assert(FixtureLoader.itemSchemaVersion(resolution, line("""{"schemaVersion":1}""")).isLeft)
    assert(FixtureLoader.itemSchemaVersion(resolution, line("null")).isLeft)
    assert(FixtureLoader.itemSchemaVersion(resolution, ujson.read("""{"a":1}""")).isLeft)
  }
}
