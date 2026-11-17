package org.scholarchain.storage.load

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.*

import TestKit.*

/** P11-REPAIR-11: a loader table accepts every version its core contract can read
  * (`researcher-resolution-v1`/`-v2`, `researcher-uncertainty-v1`/`-v2` after P11-REPAIR-10) and
  * refuses any other; every line of an entry carries the entry's own version, so the item's
  * `schemaVersion` attribute names the version of the record it stores. On the real sample (v1, as
  * stored) and on the same sample rewritten as a v2 Spark run would write it.
  */
class RecordVersionSpec extends FunSuite {

  private val ResolutionV1 = "researcher-resolution-v1"
  private val ResolutionV2 = "researcher-resolution-v2"
  private val UncertaintyV1 = "researcher-uncertainty-v1"
  private val UncertaintyV2 = "researcher-uncertainty-v2"
  private val Resolution = "researcher-resolution"
  private val Uncertainty = "researcher-uncertainty"

  /** A LINKED researcher of the sample with an uncertainty window that has room for one more
    * uncertain coauthor; the v2 rewrite flags its merge and one of its LINKED coauthors.
    */
  private val Flagged = "openalex:A5007195763"
  private val RejectedPair = "rd-v1:0123456789abcdef0123456789abcdef"

  private def linesOf(name: String, files: Map[String, Array[Byte]] = realFiles) =
    jsonl(name, files).split("\n").toVector.filter(_.nonEmpty)

  private def written[T](t: T)(using ScholarPickler.ReadWriter[T], Validator[T]): String =
    Contracts.write(t).fold(vs => sys.error(vs.mkString("; ")), identity)

  private def readAs[T](text: String)(using ScholarPickler.ReadWriter[T], Validator[T]): T =
    Contracts.read[T](text).fold(vs => sys.error(vs.mkString("; ")), identity)

  /** One v1 line as a v2 Spark run writes it: assessed (`Some`) for every LINKED node, the flagged
    * researcher carrying one rejected pair; non-LINKED nodes stay `None`.
    */
  private def resolutionV2(text: String): String = {
    val r = readAs[ResearcherResolution](text)
    val ids =
      if (r.status != ResearcherResolutionStatus.LINKED) None
      else if (r.researcherId == Flagged) Some(Vector(RejectedPair))
      else Some(Vector.empty)
    written(
      r.copy(
        provenance = r.provenance.copy(schemaVersion = ResolutionV2),
        rejectedPairDecisionIds = ids
      )
    )
  }

  /** The flagged researcher's first window with room for one more uncertain coauthor. */
  private def flaggedWindow(us: Vector[ResearcherUncertainty]): ResearcherUncertainty =
    us.find(u =>
      u.researcherId == Flagged && u.uncertainCoauthorCount < u.distinctCoauthorCount &&
        u.uncertainEdgeWeight < u.weightedDegree
    ).getOrElse(sys.error(s"no window of $Flagged with room for a flagged coauthor"))

  private def share(n: Long, d: Long): Option[Double] =
    if (d == 0L) None else Some(n.toDouble / d.toDouble)

  /** The uncertainty lines as a v2 Spark run writes them: the three fields present everywhere; in
    * one window of the flagged researcher its own merge and one LINKED coauthor are flagged.
    */
  private def uncertaintyV2(lines: Vector[String]): Vector[String] = {
    val us = lines.map(readAs[ResearcherUncertainty](_))
    val target = flaggedWindow(us)
    us.map { u =>
      val own =
        Some(u.researcherId == Flagged && u.researcherStatus == ResearcherResolutionStatus.LINKED)
      val base = u.copy(
        provenance = u.provenance.copy(schemaVersion = UncertaintyV2),
        researcherFlaggedMerge = own,
        flaggedLinkedCoauthorCount = Some(0L),
        flaggedLinkedEdgeWeight = Some(0L)
      )
      val v2 =
        if (u != target) base
        else {
          val f =
            base.copy(flaggedLinkedCoauthorCount = Some(1L), flaggedLinkedEdgeWeight = Some(1L))
          f.copy(
            uncertainCoauthorShare = share(f.uncertainCoauthorCount, f.distinctCoauthorCount),
            uncertainWeightShare = share(f.uncertainEdgeWeight, f.weightedDegree)
          )
        }
      written(v2)
    }
  }

  private def part(ls: Vector[String]): Map[String, Array[Byte]] =
    Map("part-00000.jsonl" -> bytes(ls.mkString("", "\n", "\n")))

  private val v2Resolution = linesOf(Resolution).map(resolutionV2)
  private val v2Uncertainty = uncertaintyV2(linesOf(Uncertainty))

  /** Every load-manifest entry (and run-manifest output) of the two tables renamed to `to`. */
  private def relabel(
      files: Map[String, Array[Byte]],
      versions: Map[String, String]
  ): Map[String, Array[Byte]] = {
    val m = loadManifest(files)
    val entries = m.entries.map(e =>
      e.copy(schemaVersion = versions.getOrElse(e.schemaVersion, e.schemaVersion))
    )
    val withRun = withRunManifest(
      r =>
        r.copy(outputs =
          r.outputs.map(o =>
            o.copy(schemaVersion = versions.getOrElse(o.schemaVersion, o.schemaVersion))
          )
        ),
      files
    )
    withRun.updated("_load-manifest.json", bytes(written(m.copy(entries = entries))))
  }

  /** The sample as a Spark run after P11-REPAIR-10 writes it: both tables v2, lines and entries. */
  private lazy val v2Files: Map[String, Array[Byte]] =
    relabel(
      rewrite(
        Map(
          dynamoKey(Resolution) -> part(v2Resolution),
          dynamoKey(Uncertainty) -> part(v2Uncertainty)
        )
      ),
      Map(ResolutionV1 -> ResolutionV2, UncertaintyV1 -> UncertaintyV2)
    )

  private def itemsOf(f: Fakes, name: String): Vector[Item] =
    f.tables.items(physical(Tables.loaderTable(name).get))

  private def dynamoEntry(r: LoadReport, name: String) =
    entry(r, LoadTarget.DYNAMODB, name, OutputFormat.JSON_LINES)

  private def assertLoaded(r: LoadReport, f: Fakes, name: String, lines: Vector[String]): Unit = {
    val e = dynamoEntry(r, name)
    assertEquals(
      (e.status, e.written, e.rejected),
      (EntryStatus.LOADED, lines.size.toLong, 0L),
      e.detail
    )
    // The exact line is the stored record (never re-serialized).
    assertEquals(itemsOf(f, name).flatMap(_.string(Tables.Record)).toSet, lines.toSet, name)
  }

  test("a stored v1 run still loads: the v1 fixture COMPLETES, items keep their v1 version") {
    val f = seeded()
    val r = loader(f).load(location, fullInputs)
    assertEquals(r.status, RunStatus.COMPLETED, r.refusal.toString)
    assertLoaded(r, f, Resolution, linesOf(Resolution))
    assertLoaded(r, f, Uncertainty, linesOf(Uncertainty))
    assertEquals(
      itemsOf(f, Resolution).flatMap(_.string(Tables.SchemaVersionAttr)).toSet,
      Set(ResolutionV1)
    )
    assertEquals(
      itemsOf(f, Uncertainty).flatMap(_.string(Tables.SchemaVersionAttr)).toSet,
      Set(UncertaintyV1)
    )
    // A v1 record reads as "not assessed": no flagged merge is invented.
    val rs =
      itemsOf(f, Resolution).flatMap(_.string(Tables.Record)).map(readAs[ResearcherResolution](_))
    assert(rs.forall(r => !r.mergeUncertaintyAssessed && !r.isFlaggedMerge))
    val us =
      itemsOf(f, Uncertainty).flatMap(_.string(Tables.Record)).map(readAs[ResearcherUncertainty](_))
    assert(us.forall(u => !u.mergeUncertaintyAssessed))
  }

  test("a v2 run loads and COMPLETES; items carry v2 and the flagged merge is readable from them") {
    val f = seeded(v2Files)
    val r = loader(f).load(location, fullInputs)
    val notLoaded =
      r.entries.filterNot(e => Set(EntryStatus.NOT_SELECTED, EntryStatus.LOADED)(e.status))
    assertEquals(r.status, RunStatus.COMPLETED, s"${r.refusal} $notLoaded")
    assertEquals(r.refusal, None)
    assertLoaded(r, f, Resolution, v2Resolution)
    assertLoaded(r, f, Uncertainty, v2Uncertainty)
    assertEquals(dynamoEntry(r, Resolution).schemaVersion, ResolutionV2)
    assertEquals(
      itemsOf(f, Resolution).flatMap(_.string(Tables.SchemaVersionAttr)).toSet,
      Set(ResolutionV2)
    )
    assertEquals(
      itemsOf(f, Uncertainty).flatMap(_.string(Tables.SchemaVersionAttr)).toSet,
      Set(UncertaintyV2)
    )

    // What a runtime reader gets from the stored record of the flagged researcher.
    val stored = itemsOf(f, Resolution)
      .find(_.string("researcherId").contains(Flagged))
      .flatMap(_.string(Tables.Record))
      .map(readAs[ResearcherResolution](_))
      .get
    assertEquals(stored.status, ResearcherResolutionStatus.LINKED)
    assertEquals(stored.rejectedPairDecisionIds, Some(Vector(RejectedPair)))
    assert(stored.isFlaggedMerge && stored.isUncertain)
    assertEquals(
      stored.uncertaintyReasons,
      Vector(LinkUncertaintyReason.CLUSTER_CONTAINS_REJECTED_PAIR)
    )
    val others = itemsOf(f, Resolution)
      .filterNot(_.string("researcherId").contains(Flagged))
      .flatMap(_.string(Tables.Record))
      .map(readAs[ResearcherResolution](_))
    assert(
      others
        .filter(_.status == ResearcherResolutionStatus.LINKED)
        .forall(r => r.mergeUncertaintyAssessed && !r.isUncertain)
    )

    val target = flaggedWindow(linesOf(Uncertainty).map(readAs[ResearcherUncertainty](_)))
    val u = itemsOf(f, Uncertainty)
      .find(i =>
        i.string("researcherId").contains(Flagged) &&
          i.string(Tables.RunKey).contains(s"$RunId#${target.window.label}")
      )
      .flatMap(_.string(Tables.Record))
      .map(readAs[ResearcherUncertainty](_))
      .get
    assertEquals(
      (u.researcherFlaggedMerge, u.flaggedLinkedCoauthorCount, u.flaggedLinkedEdgeWeight),
      (Some(true), Some(1L), Some(1L))
    )
    assert(u.researcherIsUncertain)
    assertEquals(u.uncertainCoauthorCount, target.uncertainCoauthorCount + 1L)
  }

  /** The sample with the load-manifest version of `name`'s entries replaced textually (so a version
    * the core manifest validator refuses can be written too).
    */
  private def entryVersion(from: String, to: String): Map[String, Array[Byte]] = {
    val m = text(realFiles("_load-manifest.json"))
    val changed = m.replace(s"\"schemaVersion\":\"$from\"", s"\"schemaVersion\":\"$to\"")
    assertNotEquals(changed, m)
    realFiles.updated("_load-manifest.json", bytes(changed))
  }

  private def refusedWithNothingWritten(files: Map[String, Array[Byte]]): String = {
    val f = seeded(files)
    val r = loader(f).load(location, fullInputs)
    assertEquals(r.status, RunStatus.REFUSED, r.entries.toString)
    Tables.loaderTables.foreach(t => assertEquals(f.tables.items(physical(t)), Vector.empty, t.id))
    assertEquals(f.graph.requests, Vector.empty)
    assertEquals(activeItem(f), None)
    r.refusal.getOrElse("")
  }

  test("an entry version the table's contract cannot read is refused before any write") {
    // Another contract's readable version: the core manifest accepts it, the loader refuses it.
    Vector(
      (ResolutionV1, UncertaintyV2),
      (ResolutionV1, "researcher-metrics-v1"),
      (UncertaintyV1, ResolutionV1)
    ).foreach { (from, to) =>
      val refusal = refusedWithNothingWritten(entryVersion(from, to))
      assert(refusal.startsWith("ENTRY_SCHEMA_MISMATCH"), s"$from -> $to: $refusal")
      assert(refusal.contains(s"the entry says $to"), refusal)
    }
    // A version no reader knows (a future v3): the core manifest validator refuses it first.
    Vector((ResolutionV1, "researcher-resolution-v3"), (UncertaintyV1, "researcher-uncertainty-v3"))
      .foreach { (from, to) =>
        val refusal = refusedWithNothingWritten(entryVersion(from, to))
        assert(refusal.startsWith("MANIFEST_INVALID"), s"$from -> $to: $refusal")
        assert(refusal.contains("UNSUPPORTED_SCHEMA_VERSION"), s"$from -> $to: $refusal")
      }
  }

  // ---- line version against entry version (LoaderItems) ---------------------------------------

  private val m = loadManifest()
  private def jsonEntry(name: String) =
    m.entries.find(e => e.name == name && e.format == OutputFormat.JSON_LINES).get
  private val key = ObjectKey.of("test-graph", "x/part-00000.jsonl").toOption.get
  private def asLines(ls: Vector[String]): Vector[JsonLine] = {
    val b = bytes(ls.mkString("\n"))
    val file = DataFile("part-00000.jsonl", key, b, RunFiles.sha256(b))
    ls.zipWithIndex.map((t, i) => JsonLine(file, i + 1L, t))
  }
  private def build(name: String, version: String, ls: Vector[String]) =
    LoaderItems.build(
      Tables.loaderTable(name).get,
      jsonEntry(name).copy(schemaVersion = version),
      asLines(ls),
      RunId,
      m.graphPolicyVersion
    )

  test("a line whose version is not the entry's is a rejected record, never a mislabelled item") {
    val v1 = linesOf(Resolution).take(3)
    val v2 = v1.map(resolutionV2)
    // A v2 entry holding a v1 line, and a v1 entry holding a v2 line.
    val mixed2 = build(Resolution, ResolutionV2, Vector(v2(0), v1(1), v2(2)))
    assertEquals(mixed2.items.map(_.line.number), Vector(1L, 3L))
    assertEquals(
      mixed2.rejected.map(r => (r.line.number, r.reason)),
      Vector((2L, RejectReason.RECORD_INVALID))
    )
    assert(mixed2.rejected.head.detail.contains(ResolutionV1), mixed2.rejected.head.detail)
    assert(mixed2.rejected.head.detail.contains(ResolutionV2), mixed2.rejected.head.detail)
    val mixed1 = build(Resolution, ResolutionV1, Vector(v1(0), v2(1)))
    assertEquals(mixed1.items.map(_.line.number), Vector(1L))
    assertEquals(
      mixed1.rejected.map(r => (r.line.number, r.reason)),
      Vector((2L, RejectReason.RECORD_INVALID))
    )

    val u1 = linesOf(Uncertainty).take(2)
    val u2 = uncertaintyV2(linesOf(Uncertainty)).take(2)
    val mixedU = build(Uncertainty, UncertaintyV2, Vector(u1(0), u2(1)))
    assertEquals(mixedU.items.map(_.line.number), Vector(2L))
    assertEquals(
      mixedU.rejected.map(r => (r.line.number, r.reason)),
      Vector((1L, RejectReason.RECORD_INVALID))
    )
    // Every built item's attribute names its record's own version.
    (mixed2.items ++ mixed1.items ++ mixedU.items).foreach { i =>
      val line = i.item.string(Tables.Record).get
      assert(
        line.contains(s"\"schemaVersion\":\"${i.item.string(Tables.SchemaVersionAttr).get}\""),
        line
      )
    }
  }
}
