package org.scholarchain.entityresolution.review

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*
import scala.util.Using

/** P5-WO-26 (B8, B9): all-or-nothing writes with an injected failure, and the run-directory reader
  * (needed files only, size cap, no symbolic links). These use two `private[review]` seams, so they
  * cannot run against the code before the change.
  */
class Round12FilesSpec extends munit.FunSuite {

  private def read(p: Path) = Files.readString(p, StandardCharsets.UTF_8)

  private def names(dir: Path): Vector[String] =
    Using.resource(Files.list(dir))(_.iterator.asScala.map(_.getFileName.toString).toVector.sorted)

  test("B8: a failure between two moves restores the directory and leaves no temp file") {
    val dir = Files.createTempDirectory("er-r12-atomic")
    Files.writeString(dir.resolve("a.txt"), "old-a")
    Files.writeString(dir.resolve("c.txt"), "old-c")
    val files = Map("a.txt" -> "new-a", "b.txt" -> "new-b", "c.txt" -> "new-c")
    val e = intercept[RuntimeException](
      AtomicFiles.writeAll(
        dir,
        files,
        n => if (n == "c.txt") throw new RuntimeException("injected") else ()
      )
    )
    assertEquals(e.getMessage, "injected")
    assertEquals(names(dir), Vector("a.txt", "c.txt"))
    assertEquals(read(dir.resolve("a.txt")), "old-a")
    assertEquals(read(dir.resolve("c.txt")), "old-c")
  }

  test("B8: without a failure every file is replaced or created and no temp file is left") {
    val dir = Files.createTempDirectory("er-r12-atomic-ok")
    Files.writeString(dir.resolve("a.txt"), "old-a")
    AtomicFiles.writeAll(dir, Map("a.txt" -> "new-a", "b.txt" -> "new-b"))
    assertEquals(names(dir), Vector("a.txt", "b.txt"))
    assertEquals((read(dir.resolve("a.txt")), read(dir.resolve("b.txt"))), ("new-a", "new-b"))
  }

  test("B8: a move onto a non-empty directory fails and the earlier moves are undone") {
    val dir = Files.createTempDirectory("er-r12-atomic-dir")
    Files.writeString(dir.resolve("a.txt"), "old-a")
    Files.createDirectories(dir.resolve("z.txt"))
    Files.writeString(dir.resolve("z.txt").resolve("keep"), "x")
    intercept[java.io.IOException](
      AtomicFiles.writeAll(dir, Map("a.txt" -> "new-a", "z.txt" -> "new-z"))
    )
    assertEquals(read(dir.resolve("a.txt")), "old-a")
    assertEquals(names(dir), Vector("a.txt", "z.txt"))
  }

  test("B9: runFiles reads only the needed files, caps the total and does not follow links") {
    val dir = Files.createTempDirectory("er-r12-run")
    Files.writeString(dir.resolve("manifest.json"), "{}")
    Files.createDirectories(dir.resolve("decisions/task=X/outcome=Y"))
    Files.writeString(dir.resolve("decisions/task=X/outcome=Y/decisions.jsonl"), "{}\n")
    Files.createDirectories(dir.resolve("other"))
    Files.write(dir.resolve("other/blob.bin"), Array.fill[Byte](10000)(0xff.toByte))
    val ok = EvaluateCli.runFiles(dir).toOption.get
    assertEquals(ok.keySet, Set("manifest.json", "decisions/task=X/outcome=Y/decisions.jsonl"))
    // the cap counts the needed files only (5 bytes), not the 10000-byte blob
    assert(EvaluateCli.runFiles(dir, maxBytes = 10).isRight)
    val over = EvaluateCli.runFiles(dir, maxBytes = 4)
    assert(over.left.exists(_.contains("cap")), over.toString)
    // a symlinked decisions file is not read
    val real = Files.createTempFile("er-r12-real", ".jsonl")
    Files.writeString(real, "{}\n")
    Files.delete(dir.resolve("decisions/task=X/outcome=Y/decisions.jsonl"))
    Files.createSymbolicLink(dir.resolve("decisions/task=X/outcome=Y/decisions.jsonl"), real)
    assertEquals(EvaluateCli.runFiles(dir).toOption.get.keySet, Set("manifest.json"))
    assertEquals(EvaluateCli.MaxRunBytes, 256L * 1024 * 1024)
  }
}
