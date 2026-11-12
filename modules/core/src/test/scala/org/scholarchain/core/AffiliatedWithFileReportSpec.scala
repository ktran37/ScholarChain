package org.scholarchain.core

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.util.Comparator

import munit.FunSuite

/** Review round 7 NIT 4 (P7-WO-01f): `AffiliatedWithFileReport` prints the manifest load-entry
  * `contentHash` of AFFILIATED_WITH next to the part file's sha256 and states whether they
  * correspond. The two digests cover different things (one file's bytes; every data file of the
  * table under `ContentHash.ofFiles`), so the tie is recomputed, never assumed.
  */
class AffiliatedWithFileReportSpec extends FunSuite {
  import AffiliatedWithFileReport.*

  private val tmp = FunFixture[Path](
    setup = _ => Files.createTempDirectory("p7-wo-01f-report-"),
    teardown =
      d => Files.walk(d).sorted(Comparator.reverseOrder[Path]()).forEach(p => Files.delete(p))
  )

  private def write(p: Path, text: String): Path = {
    Files.createDirectories(p.getParent)
    Files.write(p, text.getBytes(UTF_8))
  }

  private def shaOf(p: Path): String = sha256(Files.readAllBytes(p))

  private def entry(
      dir: Path,
      contentHash: String,
      format: String = "CSV",
      name: String = "AFFILIATED_WITH"
  ): ujson.Obj =
    ujson.Obj(
      "target" -> "NEPTUNE",
      "name" -> name,
      "format" -> format,
      "paths" -> ujson.Arr(dir.toString),
      "recordCount" -> 2,
      "contentHash" -> contentHash
    )

  /** An entry directory with one part file and the markers Spark leaves next to it. */
  private def onePart(d: Path): (Path, Path) = {
    val dir = d.resolve("run-x/neptune/AFFILIATED_WITH")
    val part = write(dir.resolve("part-00000.csv"), "header\nrow-a\n")
    write(dir.resolve("_SUCCESS"), "")
    write(dir.resolve(".part-00000.csv.crc"), "crc")
    (dir, part)
  }

  tmp.test("one part file: the entry hash is ContentHash.ofFiles of it, and they correspond") { d =>
    val (dir, part) = onePart(d)
    val fileSha = shaOf(part)
    val expected = ContentHash.ofFiles(Vector("part-00000.csv" -> fileSha)).toOption.get
    val t = tie(entry(dir, expected), part, fileSha)
    assertEquals(t.dataFiles, Vector("part-00000.csv" -> fileSha)) // markers left out
    assertEquals(t.relativeName, Some("part-00000.csv"))
    assertEquals(t.recomputed, Right(expected))
    assert(t.fileInEntry && t.entryHashMatches && t.corresponds)
    // Different digests even for a one-file table: they are not compared for equality.
    assertNotEquals(fileSha, expected)
    assertEquals(
      t.lines.filter(l => l.startsWith("ENTRY_CONTENT_HASH ") || l.startsWith("HASHES_")),
      Vector(s"ENTRY_CONTENT_HASH $expected", "HASHES_CORRESPOND true")
    )
    assert(t.lines.contains(s"ENTRY_CONTENT_HASH_RECOMPUTED $expected"), t.lines.mkString("\n"))
    assert(t.lines.contains("FILE_IN_ENTRY part-00000.csv true"), t.lines.mkString("\n"))
    assert(t.lines.contains("ENTRY_DATA_FILES 1"), t.lines.mkString("\n"))
    val coverage = t.lines.find(_.startsWith("HASH_COVERAGE ")).get
    assert(coverage.contains("this one part file"), coverage)
    assert(coverage.contains("every data file"), coverage)
  }

  tmp.test("two part files: the entry hash covers both, and each part corresponds") { d =>
    val (dir, part0) = onePart(d)
    val part1 = write(dir.resolve("sub/part-00001.csv"), "header\nrow-b\n")
    val files = Vector("part-00000.csv" -> shaOf(part0), "sub/part-00001.csv" -> shaOf(part1))
    val expected = ContentHash.ofFiles(files).toOption.get
    Vector(part0, part1).foreach { p =>
      val t = tie(entry(dir, expected), p, shaOf(p))
      assertEquals(t.dataFiles, files)
      assert(t.corresponds, t.lines.mkString("\n"))
    }
    val nested = tie(entry(dir, expected), part1, shaOf(part1))
    assertEquals(nested.relativeName, Some("sub/part-00001.csv"))
    // The one-file hash of either part is not the entry hash.
    assertNotEquals(ContentHash.ofFiles(Vector(files.head)).toOption.get, expected)
  }

  tmp.test("a manifest hash that does not match the files does not correspond") { d =>
    val (dir, part) = onePart(d)
    val wrong = Hashing.textHash("another table")
    val t = tie(entry(dir, wrong), part, shaOf(part))
    assert(t.fileInEntry)
    assert(!t.entryHashMatches)
    assert(!t.corresponds)
    assert(t.lines.contains("HASHES_CORRESPOND false"), t.lines.mkString("\n"))
  }

  tmp.test("a part file outside the entry path, or with other bytes, does not correspond") { d =>
    val (dir, part) = onePart(d)
    val expected = ContentHash.ofFiles(Vector("part-00000.csv" -> shaOf(part))).toOption.get
    val copy = write(d.resolve("elsewhere/part-00000.csv"), "header\nrow-a\n")
    val outside = tie(entry(dir, expected), copy, shaOf(copy))
    assertEquals(outside.relativeName, None)
    assert(outside.entryHashMatches && !outside.corresponds)
    assert(
      outside.lines.contains("FILE_IN_ENTRY <not under the entry path> false"),
      outside.lines.mkString("\n")
    )
    // The file's bytes were changed after the entry was hashed (the caller passes its own sha).
    val stale = tie(entry(dir, expected), part, sha256("other bytes".getBytes(UTF_8)))
    assert(!stale.fileInEntry && !stale.corresponds)
  }

  tmp.test("an entry with no local directory or several paths is reported, not recomputed") { d =>
    val (_, part) = onePart(d)
    val remote = entry(d, "sha256:" + "0" * 64)
    remote("paths") = ujson.Arr("s3://example-bucket/run-x/neptune/AFFILIATED_WITH")
    val r = tie(remote, part, shaOf(part))
    assert(r.recomputed.isLeft && !r.corresponds)
    assert(
      r.lines.exists(_.startsWith("ENTRY_CONTENT_HASH_RECOMPUTED <none: ")),
      r.lines.mkString("\n")
    )
    val two = entry(d, "sha256:" + "0" * 64)
    two("paths") = ujson.Arr(d.resolve("a").toString, d.resolve("b").toString)
    assertEquals(
      tie(two, part, shaOf(part)).recomputed,
      Left("the entry has 2 paths; recomputing supports exactly one")
    )
  }

  tmp.test("csvEntry picks the NEPTUNE CSV AFFILIATED_WITH entry, not its PARQUET twin") { d =>
    val csv = entry(d.resolve("csv"), "sha256:" + "1" * 64)
    val parquet = entry(d.resolve("parquet"), "sha256:" + "2" * 64, format = "PARQUET")
    val other = entry(d.resolve("t"), "sha256:" + "3" * 64, name = "HAS_TOPIC")
    assertEquals(csvEntry(ujson.Obj("entries" -> ujson.Arr(parquet, other, csv))), Right(csv))
    assertEquals(
      csvEntry(ujson.Obj("entries" -> ujson.Arr(parquet, other))),
      Left("expected one NEPTUNE CSV AFFILIATED_WITH entry, found 0")
    )
  }
}
