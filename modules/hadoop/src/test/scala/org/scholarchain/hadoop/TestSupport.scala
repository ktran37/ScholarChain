package org.scholarchain.hadoop

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, Paths}

import org.scholarchain.core.SourceType

/** Test helpers. The repository root is found from the location of the compiled classes (walking up
  * to the directory that holds `datasets/dataset-manifest.yaml`), so no test depends on the working
  * directory.
  */
object TestSupport {

  lazy val repoRoot: Path = {
    val here = Paths.get(getClass.getProtectionDomain.getCodeSource.getLocation.toURI)
    LazyList
      .iterate(here)(_.getParent)
      .takeWhile(_ != null)
      .find(p => Files.isRegularFile(p.resolve("datasets/dataset-manifest.yaml")))
      .getOrElse(throw new IllegalStateException(s"repository root not found above $here"))
  }

  def dataset(rel: String): Path = repoRoot.resolve("datasets").resolve(rel)

  val dtdPath: Path = dataset("schemas/dblp/dblp-2023-06-28.dtd")
  val dblpSample: Path = dataset("samples/dblp/dblp-2026-11-01-sample.xml")

  lazy val entities: Map[String, String] =
    DblpEntityTable.load(dtdPath.toString).fold(e => throw new IllegalStateException(e), identity)

  val TestRunId: String = org.scholarchain.core.StableIds
    .runId("test-job", "test-code", "input-digest", "config-digest", 1)
    .fold(v => throw new IllegalStateException(v.toString), identity)

  def ctx(
      source: SourceType,
      rule: String = "test-rule/1",
      path: String = "/test/input"
  ): Ctx = Ctx(TestRunId, source, "test-version", path, rule, "test-stage")

  def utf8(s: String): Array[Byte] = s.getBytes(StandardCharsets.UTF_8)

  def tempDir(prefix: String): Path = Files.createTempDirectory(prefix)

  def readLines(p: Path): Vector[String] =
    new String(Files.readAllBytes(p), StandardCharsets.UTF_8).linesIterator.toVector

  /** Every complete record of an in-memory file, using the scanner on the whole range. */
  def scanAll(bytes: Array[Byte], names: Set[String], max: Int = 1 << 20): Vector[ScanResult] = {
    val sc = new XmlRecordScanner(new java.io.ByteArrayInputStream(bytes), 0L, names, max)
    Iterator.continually(sc.next(Long.MaxValue)).takeWhile(_ != ScanResult.EndOfSplit).toVector
  }
}
