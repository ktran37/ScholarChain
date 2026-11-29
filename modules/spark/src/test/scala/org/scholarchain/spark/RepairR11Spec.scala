package org.scholarchain.spark

import java.nio.file.{Files, Path, Paths}

import org.scholarchain.core.*

/** Repair R11 (code review round 3, finding 1): the identity-uncertainty disclosure and the
  * unmerged-identities limitation state both directions of the bias and this run's F1 counts.
  */
class RepairR11Spec extends SparkSuite {

  // both finding-1 tests run the whole production pipeline, each near 10 s: maximum 10.087 s
  // (docs/agent-runs/phase-17/verification/p17-late/spark-test-reports/), about a third of the
  // 30 s default; Phase 17 attempt 1 slowed tests 5 to 8 times (RepairR2Spec failed at 75.8 s)
  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(300, "s")

  private def config(name: String) =
    Paths.get(getClass.getResource(s"/config/$name").toURI).toString

  private def execute(h: HadoopRunInput, r: ResolutionRunInput, out: Path): SparkRunManifest = {
    val dir = AnalyticsRunner
      .execute(
        spark,
        Map(
          "--hadoop-run-dir" -> h.runDir,
          "--hadoop-format" -> "jsonl",
          "--resolution-run-dir" -> r.runDir,
          "--config" -> config("local-sample-application.conf"),
          "--spark-config" -> config("local-sample-spark-analytics.conf"),
          "--output-root" -> out.toString
        )
      )
      .fold(why => fail(why), identity)
    Contracts
      .read[SparkRunManifest](Files.readString(Paths.get(dir, RunOutputs.RunManifestName)))
      .fold(vs => fail(vs.toString), identity)
  }

  test(
    "finding 1: both statements name the overcount for coauthors of unmerged nodes and this run's F1 counts"
  ) {
    // s1 2001: A B A (F1: two A positions; their mutual pair is a dropped self-pair); s2 2002: A C
    val f = InputFixture().work("s1", 2001, "A", "B", "A").work("s2", 2002, "A", "C")
    val (h, r) = f.write(tempDir("r11-1"))
    val m = execute(h, r, tempDir("r11-1-out"))
    val inherited = m.disclosures.inheritedUncertainty
    val limitation = m.knownLimitations(1)
    val counts =
      "2 position(s) had their identity mapping rejected because it put two positions of one record on one researcher (F1, INTEGRITY/SAME_RECORD_POSITIONS_ONE_RESEARCHER) and 0 because their canonical ID equals a singleton's node ID (INTEGRITY/NODE_ID_COLLISION)"
    val dropped =
      "1 mutual pair(s) between positions that would be one researcher were dropped and counted as POLICY/RESOLUTION_SELF_PAIR"
    // statement -> fragments it must hold
    Vector(
      inherited -> Vector(
        "in BOTH directions",
        "can be split or understated",
        "OVERSTATES the coauthor's C_r and W_r",
        counts,
        dropped
      ),
      limitation -> Vector(
        "can understate C_r and W_r of one person and OVERSTATE C_r and W_r of that person's coauthors",
        counts,
        dropped
      )
    ).foreach((text, fragments) =>
      fragments.foreach(x => assert(text.contains(x), s"missing '$x' in: $text"))
    )
    assert(limitation.startsWith("Unmerged identities:"), limitation)
  }

  test("finding 1: a run without rejected mappings states zero counts, not literals") {
    val f = InputFixture().work("w1", 2001, "A", "B")
    val (h, r) = f.write(tempDir("r11-1b"))
    val m = execute(h, r, tempDir("r11-1b-out"))
    Vector(m.disclosures.inheritedUncertainty, m.knownLimitations(1)).foreach { text =>
      assert(text.contains("Rejected mappings: 0 position(s)"), text)
      assert(text.contains("and 0 mutual pair(s)"), text)
    }
  }

  test("finding 4: T_r and M_r are described as coauthors per paper (team size - 1)") {
    val (_, r) = InputFixture().work("w1", 2001, "A", "B").write(tempDir("r11-4"))
    val ms = RunOutputs.metricSupport(spark, r).map(m => m.metric -> m.statement).toMap
    assert(
      ms("totalCoauthorOccurrences").contains("T_r sums the coauthors per paper (team size - 1)")
    )
    assert(
      ms("maximumCoauthorsOnOnePaper").contains(
        "M_r maximises the coauthors per paper (team size - 1)"
      )
    )
    assert(ms.values.forall(!_.contains("team sizes")), ms)
  }
}
