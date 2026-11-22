package org.scholarchain.storage.load

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.storage.api.*

import TestKit.*

/** P15-WO-41: the per-file read limit `LoadSettings.maxFileBytes` is 1 GiB (1,073,741,824 bytes) by
  * default and at most, instead of the fixed 256 MiB (268,435,456 bytes) before. Spark writes each
  * loader table as one part file, and Experiment B's semantic-summary JSON-lines file is estimated
  * at about 259 to 286 MB, so the old limit would refuse it FILE_TOO_LARGE.
  *
  * The size the limit is checked against is the `head` length of each file, so these tests report a
  * large `head` length for one small real file (`ReportedLength`) instead of building a file of
  * hundreds of megabytes; the bytes read, hashed and loaded stay the real sample's.
  *
  * Provenance: input the real sample run `TestKit.realFiles` (run `TestKit.RunId`, snapshot
  * `TestKit.Snapshot`) and the Hadoop export `TestKit.enrichmentFiles`; rule `LoaderRuleVersion`;
  * output in-memory fakes only; counters are the asserted statuses, refusal codes and mutations.
  */
class FileSizeLimitSpec extends FunSuite {

  private val OldLimit = 268435456L
  private val NewLimit = 1073741824L

  /** An `ObjectStore` that reports `length` as the `head` length of every key `hit` selects and
    * delegates everything else (and the bytes of those keys) to `inner`.
    */
  private final class ReportedLength(inner: ObjectStore, hit: ObjectKey => Boolean, length: Long)
      extends ObjectStore {
    def putIfAbsent(
        key: ObjectKey,
        bytes: Array[Byte],
        meta: ObjectMeta
    ): Either[StorageError, PutOutcome] = inner.putIfAbsent(key, bytes, meta)
    def get(key: ObjectKey): Either[StorageError, StoredObject] = inner.get(key)
    def head(key: ObjectKey): Either[StorageError, Option[ObjectMeta]] =
      inner.head(key).map(_.map(m => if (hit(key)) m.copy(length = length) else m))
    def list(
        bucket: String,
        prefix: String,
        maxKeys: Int,
        continuation: Option[String]
    ): Either[StorageError, ListPage] = inner.list(bucket, prefix, maxKeys, continuation)
  }

  /** The folder key of the run's S3_VECTORS JSON-lines entry (the semantic summaries). */
  private val summariesFolder: String = {
    val e = loadManifest().entries
      .find(e => e.target == LoadTarget.S3_VECTORS && e.format == OutputFormat.JSON_LINES)
      .get
    location.root.key + folderOf(e) + "/"
  }

  private def isSummaryPart(k: ObjectKey): Boolean =
    k.bucket == location.root.bucket && k.key.startsWith(summariesFolder) &&
      RunFiles.isPart(k.key.stripPrefix(summariesFolder))

  /** The real sample loaded with default settings while the summary part file reports `length`. */
  private def loadWithSummaryOf(length: Long): (LoadReport, Fakes) = {
    val f = seeded()
    val ports = f.ports.copy(objects = new ReportedLength(f.objects, isSummaryPart, length))
    (new RunLoader(ports, settings(), new RecordingSleeper).load(location, fullInputs), f)
  }

  test("P15-WO-41: the sample's semantic-summary JSON-lines entry is one part file") {
    val f = seeded()
    val parts = f.objects
      .keys(location.root.bucket, summariesFolder)
      .filter(k => RunFiles.isPart(k.stripPrefix(summariesFolder)))
    assertEquals(parts.size, 1, parts)
  }

  test("P15-WO-41: the default maxFileBytes is 1 GiB and check accepts it") {
    assertEquals(settings().maxFileBytes, NewLimit)
    assertEquals(LoadSettings.check(settings()).map(_.maxFileBytes), Right(NewLimit))
  }

  test("P15-WO-41: check refuses a maxFileBytes above 1 GiB or below 1 (CONFIGURATION)") {
    Vector(NewLimit + 1, Int.MaxValue.toLong, 0L, -1L).foreach { n =>
      val r = LoadSettings.check(settings().copy(maxFileBytes = n))
      assertEquals(
        r.left.map(x => (x.code, x.at)),
        Left((RefusalCode.CONFIGURATION, "maxFileBytes"))
      )
    }
    assertEquals(
      LoadSettings.check(settings().copy(maxFileBytes = 1L)).map(_.maxFileBytes),
      Right(1L)
    )
  }

  test("P15-WO-41: a run data file just above the old 256 MiB limit is loaded") {
    val (r, _) = loadWithSummaryOf(OldLimit + 1)
    assertEquals(r.refusal, None, r.toString)
    assertEquals(r.status, RunStatus.COMPLETED)
  }

  test("P15-WO-41: a run data file of exactly 1 GiB is loaded (the limit is inclusive)") {
    val (r, _) = loadWithSummaryOf(NewLimit)
    assertEquals(r.refusal, None, r.toString)
    assertEquals(r.status, RunStatus.COMPLETED)
  }

  test("P15-WO-41: a run data file above 1 GiB is still refused FILE_TOO_LARGE before any write") {
    val (r, f) = loadWithSummaryOf(NewLimit + 1)
    assertEquals(r.status, RunStatus.REFUSED, r.toString)
    assert(r.refusal.exists(_.startsWith("FILE_TOO_LARGE")), r.refusal)
    assert(
      r.refusal.exists(_.contains(s"has ${NewLimit + 1} bytes, more than $NewLimit")),
      r.refusal
    )
    assertEquals(f.mutations, 0, "a refused run writes nothing")
  }

  private def keepEnrichmentOf(length: Long) = {
    val f = seeded()
    val run = Contracts.read[SparkRunManifest](text(realFiles("_run-manifest.json"))).toOption.get
    val input = run.inputs.find(_.name == CuratedEnrichment.InputName).get
    val store = new ReportedLength(
      f.objects,
      k => k.bucket == enrichmentSource.bucket && k.key.startsWith(enrichmentSource.key),
      length
    )
    val kept =
      CuratedEnrichment.keep(
        store,
        Some(enrichmentSource),
        Snapshot,
        input,
        settings(),
        new RecordingSleeper
      )
    (kept, f)
  }

  test("P15-WO-41: an enrichment export file just above the old 256 MiB limit is curated") {
    val (kept, f) = keepEnrichmentOf(OldLimit + 1)
    assertEquals(kept.map(_.written), Right(2L), kept)
    assertEquals(f.objects.keys("test-curated", "curated/").size, 2)
  }

  test("P15-WO-41: an enrichment export file above 1 GiB is still refused FILE_TOO_LARGE") {
    val (kept, f) = keepEnrichmentOf(NewLimit + 1)
    assertEquals(kept.left.map(_.code), Left(RefusalCode.FILE_TOO_LARGE))
    assert(kept.left.exists(_.detail.contains(s"more than $NewLimit")), kept)
    assertEquals(f.objects.mutations, 0)
  }
}
