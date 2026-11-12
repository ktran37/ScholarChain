package org.scholarchain.spark

import java.nio.file.Paths

import org.scholarchain.core.*

/** Jobs 1 to 3 end to end through the file reader on the committed minimized copy of the real
  * regenerated inputs (`src/test/resources/fixtures/real-minimized/`, provenance in its
  * `SOURCE.txt`): 9 selected works of Hadoop run `run-b0a79192d40ed5333bdd078e11be8650` and the
  * links and decisions of resolver run `run-0109b636da94fba846cb97d3dc893c64` that cite them.
  *
  * Expected values were computed independently of the Spark code, by a Python reading of the same
  * JSON lines (identity mapping by the resolver member key, singletons by the provisional ID,
  * windows from `config/local-sample-application.conf`).
  */
class RealMinimizedSpec extends SparkSuite {

  private val Root = Paths.get(getClass.getResource("/fixtures/real-minimized").toURI)
  private val HadoopDir =
    Root.resolve("hadoop/snapshot-2026-11-05/run-b0a79192d40ed5333bdd078e11be8650")
  private val ResolutionDir = Root.resolve("resolve/run-0109b636da94fba846cb97d3dc893c64")
  private val Windows = Vector(
    TimeWindow(1960, 1999),
    TimeWindow(2000, 2009),
    TimeWindow(2010, 2019),
    TimeWindow(2020, 2029)
  )

  private lazy val result = Pipeline.run(
    sc,
    HadoopRunInput(HadoopDir.toString, PartFormat.JsonLines),
    ResolutionRunInput(ResolutionDir.toString),
    graphConfig(Windows),
    settings(),
    1
  )

  test("run IDs and identity policy come from the input run directories") {
    assertEquals(result.ctx.hadoopRunId, "run-b0a79192d40ed5333bdd078e11be8650")
    assertEquals(result.ctx.resolutionRunId, "run-0109b636da94fba846cb97d3dc893c64")
    assertEquals(result.ctx.identityPolicyVersion, "researcher-identity-policy/2")
    assert(IdFormat.isRunId(result.ctx.sparkRunId))
  }

  test("nodes by resolution status, AUTHORED rows and positions (expected-value table)") {
    val job1 = jobs.CanonicalTablesJob.Job
    val l = result.ledger
    // counter -> expected
    val expected = Map(
      "works" -> 9L,
      "positions" -> 25L,
      "positionsWithoutResolverKey" -> 1L, // the synthetic ORCID record
      "authored" -> 25L,
      "researchers" -> 19L,
      "nodes/LINKED" -> 9L,
      "nodes/UNRESOLVED" -> 7L,
      "nodes/UNLINKED" -> 3L,
      "positions/LINKED" -> 15L,
      "positions/UNRESOLVED" -> 7L,
      "positions/UNLINKED" -> 3L,
      "worksWithoutYear" -> 0L
    )
    assertEquals(expected.map((k, _) => k -> l.counterValue(job1, k)), expected)
  }

  test("edges per window, IEEE/ACM DOI twins as weight 2, and statistics rows per window") {
    val job2 = jobs.CoauthorGraphJob.Job
    val job3 = jobs.CollaborationStatsJob.Job
    val l = result.ledger
    // window -> (edges, statistics rows)
    val expected = Map(
      "1960-1999" -> (20L, 13L),
      "2000-2009" -> (10L, 5L),
      "2010-2019" -> (0L, 1L),
      "2020-2029" -> (0L, 0L)
    )
    assertEquals(
      Windows
        .map(w =>
          w.label -> (
            l.counterValue(job2, s"edges/${w.label}"),
            l.counterValue(job3, s"researchers/${w.label}")
          )
        )
        .toMap,
      expected
    )
    assertEquals(l.counterValue(job2, "resolutionSelfPairsDropped"), 0L)
    val heavy = result.graph.edges.filter(_.jointPublicationCount > 1).collect().toVector
    assertEquals(heavy.size, 7)
    val twins = Set(
      Vector("doi:10.1109/dac.1999.782107", "doi:10.1145/309847.310045"),
      Vector("doi:10.1109/dac.1998.724517", "doi:10.1145/277044.277174")
    )
    assert(
      heavy.forall(e => e.jointPublicationCount == 2L && twins(e.representativeWorkIds)),
      heavy
    )
  }

  test("one researcher's statistics (expected-value table)") {
    val s = result.collaboration.stats
      .filter(x => x.researcherId == "orcid:0000-0002-5819-9089")
      .collect()
      .map(x =>
        x.window.label -> (
          x.publicationCount,
          x.distinctCoauthorCount,
          x.totalCoauthorOccurrences,
          x.averageCoauthorsPerPaper,
          x.maximumCoauthorsOnOnePaper,
          x.weightedDegree,
          x.maximumTeamWorkIds,
          x.status
        )
      )
      .toMap
    // window -> (P, C, T, A, M, W, max-team works, status)
    assertEquals(
      s,
      Map(
        "1960-1999" -> (
          2L,
          5L,
          8L,
          4.0,
          4L,
          8L,
          Vector("doi:10.1109/dac.1999.782107", "doi:10.1145/309847.310045"),
          ResearcherResolutionStatus.LINKED
        )
      )
    )
  }

  test("no integrity rejection and no invariant failure on the real subset") {
    assertEquals(
      result.inputs.rejects.count() + result.tables.dropped.count() + result.graph.dropped.count(),
      0L
    )
    assertEquals(result.ledger.invariantFailures, Vector.empty[InvariantFailure])
    assert(result.ledger.invariantsChecked.size >= 16)
    assert(result.ledger.driverActions.forall(a => a.maxRows <= result.ctx.settings.driverRowLimit))
  }
}
