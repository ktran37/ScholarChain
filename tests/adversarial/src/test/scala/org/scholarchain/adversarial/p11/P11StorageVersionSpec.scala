package org.scholarchain.adversarial.p11

import java.nio.charset.StandardCharsets.UTF_8

import org.scholarchain.core.*
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.Tables
import org.scholarchain.storage.load.{TestKit as Sto, *}

/** P11-REPAIR-08 (test-engineer), task 3e (storage half): storage-engineer's P11-REPAIR-11 per-line
  * version check re-tested through the WHOLE `RunLoader` (the module's `RecordVersionSpec` calls
  * `LoaderItems.build` directly for the mixed-version case). Hostile `provenance.schemaVersion`
  * values are written into single lines of the real Phase 7 sample's `researcher-resolution` table
  * (run-9e35908d..., entry `researcher-resolution-v1`): a case variant, a padded value, a future
  * v3, another contract's version, the other readable version of the same contract, a missing and a
  * null version, and a v1 line carrying a field only v2 defines. None may become an item, none may
  * be stored under a label it does not carry, and every other line loads unchanged.
  */
class P11StorageVersionSpec extends munit.FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(180, "s")

  private val Resolution = "researcher-resolution"
  private val V1 = "researcher-resolution-v1"

  private def linesOf(files: Map[String, Array[Byte]] = Sto.realFiles): Vector[String] =
    Sto.jsonl(Resolution, files).split("\n").toVector.filter(_.nonEmpty)

  private def setVersion(line: String, v: Option[ujson.Value]): String = {
    val j = ujson.read(line)
    v match {
      case None    => j("provenance").obj.remove("schemaVersion")
      case Some(x) => j("provenance")("schemaVersion") = x
    }
    ujson.write(j)
  }

  test(
    "P11-R08-3e-1: through the whole RunLoader, a researcher-resolution line with a hostile schemaVersion (case, padding, v3, another contract, v2 in a v1 entry, missing, null, a v2-only field) is rejected; every other line is stored exactly, labelled v1"
  ) {
    val good = linesOf()
    assert(good.size >= 20, good.size.toString)
    val hostile: Vector[(String, String => String)] = Vector(
      "case variant" -> (l => setVersion(l, Some(ujson.Str("Researcher-Resolution-v1")))),
      "padded" -> (l => setVersion(l, Some(ujson.Str(" researcher-resolution-v1")))),
      "future v3" -> (l => setVersion(l, Some(ujson.Str("researcher-resolution-v3")))),
      "another contract" -> (l => setVersion(l, Some(ujson.Str("researcher-uncertainty-v1")))),
      "v2 in a v1 entry" -> (l => setVersion(l, Some(ujson.Str("researcher-resolution-v2")))),
      "missing" -> (l => setVersion(l, None)),
      "null" -> (l => setVersion(l, Some(ujson.Null))),
      "v1 with a v2-only field" -> { l =>
        val j = ujson.read(l)
        j("rejectedPairDecisionIds") = ujson.Arr()
        ujson.write(j)
      }
    )
    // one hostile change per line (distinct researchers, so no duplicate key is involved)
    val changed = good.zipWithIndex.map { (l, i) =>
      if (i < hostile.size) hostile(i)._2(l) else l
    }
    val expectedStored = good.drop(hostile.size).toSet
    val files = Sto.rewrite(
      Map(
        Sto.dynamoKey(Resolution) -> Map(
          "part-00000.jsonl" -> changed.mkString("", "\n", "\n").getBytes(UTF_8)
        )
      )
    )
    val f = Sto.seeded(files)
    val r = Sto.loader(f).load(Sto.location, Sto.fullInputs)
    val e = Sto.entry(r, LoadTarget.DYNAMODB, Resolution, OutputFormat.JSON_LINES)
    val items = f.tables.items(Sto.physical(Tables.loaderTable(Resolution).get))
    val stored = items.flatMap(_.string(Tables.Record)).toSet
    val labels = items.flatMap(_.string(Tables.SchemaVersionAttr)).toSet
    println(
      s"P11 PROVENANCE 3e-1: run=${r.status} entry=${e.status} records=${e.records} written=${e.written} " +
        s"rejected=${e.rejected} items=${items.size} labels=$labels input=storage fixture p7-wo-02b ${Sto.RunId}"
    )
    // no hostile line became an item, under any label
    val leaked = hostile.zipWithIndex.collect {
      case ((name, _), i) if stored.contains(changed(i)) => name
    }
    assertEquals(leaked, Vector.empty[String], "hostile lines stored as items")
    assertEquals(stored, expectedStored)
    assertEquals(labels, Set(V1))
    assertEquals(e.rejected, hostile.size.toLong, e.detail)
    assertEquals(e.written, (good.size - hostile.size).toLong, e.detail)
    // every stored record reads as v1 and "not assessed": no flagged merge is invented
    val rs = stored.toVector.map(t => Contracts.read[ResearcherResolution](t).toOption.get)
    assert(rs.forall(x => !x.mergeUncertaintyAssessed && !x.isFlaggedMerge))
    // a second pass on the same content writes nothing new and does not change the items
    val before = f.tables.items(Sto.physical(Tables.loaderTable(Resolution).get))
    Sto.loader(f).load(Sto.location, Sto.fullInputs)
    assertEquals(f.tables.items(Sto.physical(Tables.loaderTable(Resolution).get)), before)
  }
}
