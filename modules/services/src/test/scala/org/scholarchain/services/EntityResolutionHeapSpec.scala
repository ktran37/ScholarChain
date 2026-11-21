package org.scholarchain.services

import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*

import munit.FunSuite

import org.scholarchain.core.{Contracts, MatchCandidate}
import org.scholarchain.entityresolution.run.Phase4Intake
import org.scholarchain.services.batch.{BatchExit, EntityResolutionJob}

/** P15-WO-05 item 3: the `entity-resolution` input limit (`EntityResolutionJob.inputLimit`,
  * `HeapPerInputByte`) against the real heap, in child JVMs with the task's flags
  * (`ErHeapProbe.TaskFlags`: serial collector, one CPU, exit on `OutOfMemoryError`). All data is
  * the probe's SYNTHETIC export (condition 3 firewall: no split manifest, label file or bundled
  * firewall artifact is read). The full sweep (256 MiB to 6144 MiB, sample and candidate-heavy
  * mixes) is in the `HeapPerInputByte` doc and its raw lines under
  * `docs/agent-runs/phase-15/verification/er-heap-sweep/` (P15-WO-05a items 1 and 2).
  */
class EntityResolutionHeapSpec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(600, "s")

  private def tempDir(tag: String): Path = Files.createTempDirectory(s"er-heap-$tag")

  private def delete(dir: Path): Unit = {
    if (Files.exists(dir))
      Files.list(dir).iterator().asScala.toVector.foreach(Files.deleteIfExists)
    Files.deleteIfExists(dir); ()
  }

  private def lines(p: Path): Vector[String] = Files.readAllLines(p).asScala.toVector

  test("fixture: the probe's synthetic export is valid Phase 4 input (no invalid line)") {
    val dir = tempDir("fixture")
    try {
      ErHeapProbe.generate(dir, 60)
      val r = Phase4Intake.build(
        lines(dir.resolve(EntityResolutionJob.WorksFile)),
        lines(dir.resolve(EntityResolutionJob.CandidatesFile)),
        lines(dir.resolve(EntityResolutionJob.PairsFile))
      )
      assertEquals(r.invalid, Vector.empty)
      assertEquals(r.pairs.size, lines(dir.resolve(EntityResolutionJob.CandidatesFile)).size)
      assertEquals(r.coauthorPairs.size, lines(dir.resolve(EntityResolutionJob.PairsFile)).size)
    } finally delete(dir)
  }

  test(
    "P15-WO-05a item 2: the candidate-heavy mix is valid Phase 4 input with blocks of 8 and 8 candidates per work; the sample mix is unchanged"
  ) {
    val heavy = tempDir("heavy")
    val sample = tempDir("sample")
    try {
      ErHeapProbe.generate(heavy, 60, ErHeapProbe.Mix.CandidateHeavy)
      ErHeapProbe.generate(sample, 60)
      val r = Phase4Intake.build(
        lines(heavy.resolve(EntityResolutionJob.WorksFile)),
        lines(heavy.resolve(EntityResolutionJob.CandidatesFile)),
        lines(heavy.resolve(EntityResolutionJob.PairsFile))
      )
      assertEquals(r.invalid, Vector.empty)
      // 8 per work once 4 earlier works exist: 8 * 60 - (4 + 3 + 2 + 1) * 2
      assertEquals(r.pairs.size, 8 * 60 - 20)
      val cs = lines(heavy.resolve(EntityResolutionJob.CandidatesFile)).map(l =>
        Contracts.read[MatchCandidate](l).fold(vs => fail(vs.toString), identity)
      )
      assert(cs.forall(_.blockSize == 8), "blocks of 8")
      assertEquals(cs.map(_.candidateId).distinct.size, cs.size, "distinct candidates")
      // the sample mix: 1.5 per work (lag 1 on every work, lag 2 on odd works), blocks of 2
      val s = lines(sample.resolve(EntityResolutionJob.CandidatesFile))
      assertEquals(s.size, 59 + 29)
      assertEquals(ErHeapProbe.Mix.Sample.candidatesPerWork, 1.5)
      assertEquals(ErHeapProbe.Mix.CandidateHeavy.candidatesPerWork, 8.0)
    } finally { delete(heavy); delete(sample) }
  }

  /** The child's summary line, or a failure with its stderr. */
  private def child(heapMb: Int, dir: Path): ujson.Value = {
    val (code, out, err) = ErHeapProbe.runChild(
      Vector(s"-Xmx${heapMb}m") ++ ErHeapProbe.TaskFlags,
      Vector("child", dir.toString, "bounded")
    )
    assertEquals(code, 0, s"child JVM exit $code (3 is OutOfMemoryError): ${err.takeRight(2000)}")
    ujson.read(out.linesIterator.toVector.last)
  }

  test(
    "P15-WO-05: at a 256 MiB heap the job takes an export near its own input limit; at 128 MiB the same export is refused cleanly"
  ) {
    val sizing = tempDir("sizing")
    val perWork =
      try ErHeapProbe.generate(sizing, 500).map(_._2).sum.toDouble / 500
      finally delete(sizing)
    // the limit a 256 MiB heap gives (the JVM reports a little less than -Xmx; 0.95 covers it)
    val limit = (256.0 * 1024 * 1024 * 0.95) / EntityResolutionJob.HeapPerInputByte
    val works = math.max(1, (0.9 * limit / perWork).toInt)
    val dir = tempDir("near-limit")
    try {
      val total = ErHeapProbe.generate(dir, works).map(_._2).sum
      val s = child(256, dir)
      assertEquals(s("exit").num.toInt, BatchExit.OK.code, s.toString)
      assertEquals(s("inputBytesRead").num.toLong, total, s.toString)
      val used = total.toDouble / s("inputLimitBytes").num
      assert(used > 0.8 && used <= 1.0, s"the export is ${used * 100} % of the limit: $s")
      // control: half the heap, half the limit; refused before the files are read, no OOM
      val small = child(128, dir)
      assertEquals(small("exit").num.toInt, BatchExit.REFUSED.code, small.toString)
      assert(small("detail").str.contains("more than the input limit of"), small.toString)
    } finally delete(dir)
  }
}
