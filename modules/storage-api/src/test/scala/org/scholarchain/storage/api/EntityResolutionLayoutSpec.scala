package org.scholarchain.storage.api

import munit.FunSuite

import org.scholarchain.core.config.StorageConfig
import org.scholarchain.storage.api.schema.S3Layout

/** P13B-B4 (Phase 12 follow-up): the `curated/entity-resolution/` prefix the Phase 12
  * entity-resolution task role reads and writes (`infra/terraform/modules/runtime/main.tf`, every
  * key under `curated/entity-resolution/` in the curated bucket).
  */
class EntityResolutionLayoutSpec extends FunSuite {

  private val storage = StorageConfig("t-raw", "t-curated", "t-graph", "t-rag")
  private val run = "run-0123456789abcdef0123456789abcdef"

  test("the run folder is curated/entity-resolution/<snapshot>/<run>/ in the curated bucket") {
    assertEquals(
      S3Layout.curatedEntityResolutionRun(storage, "snapshot-2026-11-05", run).map(_.uri),
      Right(s"s3://t-curated/curated/entity-resolution/snapshot-2026-11-05/$run/")
    )
  }

  test("a file under it keeps its relative path, segment-encoded") {
    assertEquals(
      S3Layout
        .curatedEntityResolution(storage, "snapshot-2026-11-05", run, "decisions/part 0:a.jsonl")
        .map(_.uri),
      Right(
        s"s3://t-curated/curated/entity-resolution/snapshot-2026-11-05/$run/decisions/part%200%3Aa.jsonl"
      )
    )
  }

  test("every key is under the IAM prefix curated/entity-resolution/") {
    val k = S3Layout.curatedEntityResolution(storage, "s", run, "x.json").toOption.get
    assertEquals(k.bucket, storage.curatedBucket)
    assert(k.key.startsWith("curated/entity-resolution/"), k.key)
  }

  test("a run that is not a run ID, an empty path or a '..' segment is refused") {
    assert(S3Layout.curatedEntityResolutionRun(storage, "s", "not-a-run").isLeft)
    assert(S3Layout.curatedEntityResolution(storage, "s", run, "").isLeft)
    assert(S3Layout.curatedEntityResolution(storage, "s", run, "a/../b").isLeft)
    assert(S3Layout.curatedEntityResolution(storage, "..", run, "a").isLeft)
  }
}
