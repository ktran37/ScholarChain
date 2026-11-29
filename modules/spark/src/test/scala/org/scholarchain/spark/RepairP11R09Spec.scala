package org.scholarchain.spark

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path, Paths}

import scala.jdk.CollectionConverters.*

import org.scholarchain.core.*

/** Phase 11 repair work order P11-REPAIR-09 (after the `canonical-link-v2` bump, P11-REPAIR-04).
  *
  *   - Task 1: the pass-through table `resolution-non-linked-links` copies resolver link lines byte
  *     for byte, so its schema-version label must be the version of the records it copies (a v1
  *     resolver run gives a `canonical-link-v1` table), not `SchemaVersions.CanonicalLink.current`.
  *     A copy that would mix versions is refused before anything is written.
  *   - Task 3 (characterization): what jobs 1 to 3 make of a LINKED link that carries a
  *     `CLUSTER_CONTAINS_REJECTED_PAIR` uncertainty: the merge and the status LINKED are kept.
  *     Since P11-REPAIR-12 Spark also reports the node as a flagged merge (`RepairP11R12Spec`).
  */
class RepairP11R09Spec extends SparkSuite {

  // three task-1 tests run the whole production pipeline, each near 10 s: maximum 9.891 s
  // (docs/agent-runs/phase-17/verification/p17-late/spark-test-reports/), about a third of the
  // 30 s default; Phase 17 attempt 1 slowed tests 5 to 8 times (RepairR2Spec failed at 75.8 s)
  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(300, "s")

  private val V1 = "canonical-link-v1"
  private val V2 = "canonical-link-v2"
  private val Table = "resolution-non-linked-links"

  private val Real = Paths.get(getClass.getResource("/fixtures/real-minimized").toURI)
  private val RealHadoop =
    Real.resolve("hadoop/snapshot-2026-11-05/run-b0a79192d40ed5333bdd078e11be8650")
  private val RealResolve = Real.resolve("resolve/run-0109b636da94fba846cb97d3dc893c64")

  private def config(name: String) =
    Paths.get(getClass.getResource(s"/config/$name").toURI).toString

  private def execute(hadoop: Path, resolve: Path, out: Path): String =
    AnalyticsRunner
      .execute(
        spark,
        Map(
          "--hadoop-run-dir" -> hadoop.toString,
          "--hadoop-format" -> "jsonl",
          "--resolution-run-dir" -> resolve.toString,
          "--config" -> config("local-sample-application.conf"),
          "--spark-config" -> config("local-sample-spark-analytics.conf"),
          "--output-root" -> out.toString
        )
      )
      .fold(why => fail(why), identity)

  /** (run-manifest label, load-manifest labels, export counters) of the pass-through link table. */
  private def labels(dir: String): (String, Set[String], Map[String, Long]) = {
    val m = Contracts
      .read[SparkRunManifest](Files.readString(Paths.get(dir, RunOutputs.RunManifestName)))
      .fold(vs => fail(vs.toString), identity)
    val load = Contracts
      .read[LoadManifest](Files.readString(Paths.get(dir, RunOutputs.LoadManifestName)))
      .fold(vs => fail(vs.toString), identity)
    val counters = m.jobs
      .filter(_.job == ParquetExport.Job)
      .flatMap(_.counters.toVector)
      .filter((k, _) => k.startsWith(s"passThrough/$Table/") && !k.contains("/task="))
      .toMap
    (
      m.outputs.find(_.name == Table).get.schemaVersion,
      load.entries.filter(_.name == Table).map(_.schemaVersion).toSet,
      counters
    )
  }

  private def lines(p: Path): Vector[String] =
    Files.readAllLines(p).asScala.toVector.filter(_.trim.nonEmpty)

  private def linkFiles(resolve: Path): Vector[Path] =
    ResolutionTask.values.toVector.map(t =>
      Paths.get(ResolutionRunInput(resolve.toString).linksFile(t))
    )

  /** Copies a run directory tree (same directory name, so the manifest run ID still matches). */
  private def copyTree(from: Path, toParent: Path): Path = {
    val to = toParent.resolve(from.getFileName.toString)
    Files.walk(from).iterator().asScala.toVector.foreach { p =>
      val q = to.resolve(from.relativize(p).toString)
      if (Files.isDirectory(p)) Files.createDirectories(q) else Files.copy(p, q)
    }
    to
  }

  private def setVersion(line: String, version: String): String = {
    val j = ujson.read(line)
    j("provenance")("schemaVersion") = version
    ujson.write(j)
  }

  private def isNonLinked(line: String) =
    Contracts.read[CanonicalLink](line).exists(_.linkStatus != LinkStatus.LINKED)

  // ---- task 1 -------------------------------------------------------------------------------------

  test(
    "task 1: a canonical-link-v1 resolver run (real-minimized) gives a canonical-link-v1 table"
  ) {
    // every one of the 31 link lines of er run-0109b636... is canonical-link-v1; 13 are not LINKED
    val all = linkFiles(RealResolve).flatMap(lines)
    assertEquals(all.size, 31)
    assert(all.forall(_.contains(s""""schemaVersion":"$V1"""")))
    assertEquals(all.count(isNonLinked), 13)
    val dir = execute(RealHadoop, RealResolve, tempDir("p11r09-v1"))
    val (run, load, counters) = labels(dir)
    assertEquals(run, V1)
    assertEquals(load, Set(V1))
    assertEquals(
      counters,
      Map(
        s"passThrough/$Table/copiedSchemaVersion/$V1" -> 13L,
        s"passThrough/$Table/inputSchemaVersion/$V1" -> 31L
      )
    )
  }

  test("task 1: a canonical-link-v2 resolver run gives a canonical-link-v2 table") {
    val f = InputFixture().work("z", 2004, "A", "u:X", "c:Y", "s:Z").work("w", 2003, "A", "B")
    val (h, r) = f.write(tempDir("p11r09-v2"))
    val all = linkFiles(Paths.get(r.runDir)).flatMap(lines)
    assert(all.forall(_.contains(s""""schemaVersion":"$V2"""")), all)
    val dir = execute(Paths.get(h.runDir), Paths.get(r.runDir), tempDir("p11r09-v2-out"))
    val (run, load, counters) = labels(dir)
    assertEquals(run, V2)
    assertEquals(load, Set(V2))
    assertEquals(counters(s"passThrough/$Table/copiedSchemaVersion/$V2"), 3L)
    assertEquals(counters(s"passThrough/$Table/inputSchemaVersion/$V2"), all.size.toLong)
  }

  test("task 1: an empty table takes the version of the resolver links read (v1 input, no copy)") {
    // only LINKED links; every link line rewritten to canonical-link-v1 (no uncertainty: valid v1)
    val f = InputFixture().work("w1", 2001, "A", "B").work("w2", 2002, "A", "C")
    val (h, r) = f.write(tempDir("p11r09-empty"))
    linkFiles(Paths.get(r.runDir)).foreach { p =>
      Files.writeString(p, lines(p).map(l => setVersion(l, V1) + "\n").mkString, UTF_8)
    }
    val all = linkFiles(Paths.get(r.runDir)).flatMap(lines)
    assert(all.nonEmpty && !all.exists(isNonLinked))
    val dir = execute(Paths.get(h.runDir), Paths.get(r.runDir), tempDir("p11r09-empty-out"))
    val (run, load, counters) = labels(dir)
    assertEquals(run, V1)
    assertEquals(load, Set(V1))
    assertEquals(counters, Map(s"passThrough/$Table/inputSchemaVersion/$V1" -> all.size.toLong))
  }

  test("task 1: non-LINKED links of two schema versions are refused before anything is written") {
    val resolve = copyTree(RealResolve, tempDir("p11r09-mixed"))
    val p = linkFiles(resolve).head // RESEARCHER_IDENTITY
    val ls = lines(p)
    val i = ls.indexWhere(isNonLinked)
    Files.writeString(
      p,
      ls.updated(i, setVersion(ls(i), V2)).map(_ + "\n").mkString,
      UTF_8
    )
    val out = tempDir("p11r09-mixed-out")
    val e = intercept[InputException](execute(RealHadoop, resolve, out))
    assert(e.getMessage.contains(Table), e.getMessage)
    assert(e.getMessage.contains(s"$V1 (12)") && e.getMessage.contains(s"$V2 (1)"), e.getMessage)
    // no run directory content: the refusal comes before the preflight and every write
    val written = Files.walk(out).iterator().asScala.toVector.filter(Files.isRegularFile(_))
    assertEquals(written, Vector.empty[Path])
  }

  // ---- task 3 (characterization) -------------------------------------------------------------------

  // Since P11-REPAIR-12 the flag is read: the node stays LINKED and merged (asserted here), and
  // RepairP11R12Spec checks that it is reported as a flagged merge (rejectedPairDecisionIds).
  test(
    "task 3: a flagged LINKED identity link is merged and keeps the status LINKED"
  ) {
    // A has two mentions linked by an ACCEPTED decision; Z's SINGLETON link carries a REJECTED
    // decision, which A's two links cite as CLUSTER_CONTAINS_REJECTED_PAIR (a v2 flag)
    val f = InputFixture().work("w1", 2001, "A", "B").work("w2", 2002, "A", "s:Z")
    val (h, r) = f.write(tempDir("p11r09-flag"))
    val task = ResolutionTask.RESEARCHER_IDENTITY
    val rejected = lines(
      Paths.get(r.decisionFiles(task).find(_.contains(s"outcome=${MatchOutcome.REJECTED}/")).get)
    ).map(l => Contracts.read[ResolutionDecision](l).fold(vs => fail(vs.toString), identity))
    assertEquals(rejected.size, 1)
    val flag =
      LinkUncertainty(
        LinkUncertaintyReason.CLUSTER_CONTAINS_REJECTED_PAIR,
        Vector(rejected.head.decisionId)
      )
    val linksPath = Paths.get(r.linksFile(task))
    val flagged = lines(linksPath).map { line =>
      val l = Contracts.read[CanonicalLink](line).fold(vs => fail(vs.toString), identity)
      if (l.canonicalId == f.node("A")) InputFixture.json(l.copy(uncertainty = Vector(flag)))
      else line
    }
    Files.writeString(linksPath, flagged.map(_ + "\n").mkString, UTF_8)
    val readBack = flagged.map(l => Contracts.read[CanonicalLink](l).toOption.get)
    assertEquals(readBack.count(_.uncertainty.nonEmpty), 2)
    // the flagged lines are LINKED, so the pass-through table does not copy them
    assert(flagged.filter(_.contains("CLUSTER_CONTAINS_REJECTED_PAIR")).forall(!isNonLinked(_)))

    val p = Pipeline.run(sc, h, r, graphConfig(), settings(), 1)
    assertEquals(droppedByReason(p), Map.empty[String, Long])
    assertEquals(failures(p), Vector.empty[InvariantFailure])
    val a = p.tables.resolutions.collect().find(_.researcherId == f.node("A")).get
    assertEquals(a.status, ResearcherResolutionStatus.LINKED)
    assert(!a.status.isUncertain)
    assertEquals(a.mentionIds.size, 2) // both mentions merged into one node
    // the record names the two links and their ACCEPTED decision only; nothing names the REJECTED one
    assertEquals(a.canonicalLinkIds.size, 2)
    assert(!a.decisionIds.contains(rejected.head.decisionId), a.decisionIds)
    assert(!InputFixture.json(a).contains("CLUSTER_CONTAINS_REJECTED_PAIR"))
    // the merged node is counted among LINKED positions (the disclosure's "not LINKED" share)
    assertEquals(p.ledger.counterValue(jobs.CanonicalTablesJob.Job, "positions/LINKED"), 3L)
  }
}
