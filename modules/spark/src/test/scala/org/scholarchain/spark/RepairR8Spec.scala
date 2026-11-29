package org.scholarchain.spark

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path, Paths}

import scala.jdk.CollectionConverters.*

import org.scholarchain.core.*

/** Repair R8 (code review round 2, findings 2 and 5). The finding 1 and 3 tests are in
  * `RepairR3Spec`; the F1 expectations are in `GraphFixturesSpec`.
  */
class RepairR8Spec extends SparkSuite {

  // the finding-2 test runs the whole production pipeline: 9.935 s
  // (docs/agent-runs/phase-17/verification/p17-late/spark-test-reports/), about a third of the
  // 30 s default; Phase 17 attempt 1 slowed tests 5 to 8 times (RepairR2Spec failed at 75.8 s)
  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(300, "s")

  private val W1 = TimeWindow(2000, 2005)

  private def config(name: String) =
    Paths.get(getClass.getResource(s"/config/$name").toURI).toString

  private def execute(h: HadoopRunInput, r: ResolutionRunInput, out: Path): String =
    AnalyticsRunner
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

  private def manifestOf(dir: String) =
    Contracts
      .read[SparkRunManifest](Files.readString(Paths.get(dir, RunOutputs.RunManifestName)))
      .fold(vs => fail(vs.toString), identity)

  // ---- finding 5: node-ID collision keeps the positions ------------------------------------------

  test(
    "finding 5: a LINKED canonical ID equal to a singleton node ID rejects the mapping, not the positions"
  ) {
    // w1 2001: A B   w2 2002: A s:Z. A's two LINKED links are rewritten to name Z's singleton ID.
    val f = InputFixture().work("w1", 2001, "A", "B").work("w2", 2002, "A", "s:Z")
    val (h, r) = f.write(tempDir("r8-5"))
    val z = f.singleton("w2", 1)
    val linksPath = Paths.get(r.linksFile(ResolutionTask.RESEARCHER_IDENTITY))
    val rewritten = Files.readAllLines(linksPath).asScala.toVector.filter(_.nonEmpty).map { line =>
      val l = Contracts.read[CanonicalLink](line).fold(vs => fail(vs.toString), identity)
      if (l.canonicalId != f.node("A")) line
      else
        InputFixture.json(
          l.copy(
            canonicalId = z,
            linkId = StableIds
              .canonicalLinkId(l.task, z, l.memberId, l.policyVersion)
              .fold(v => fail(v.message), identity)
          )
        )
    }
    Files.writeString(linksPath, rewritten.map(_ + "\n").mkString, UTF_8)
    val p = Pipeline.run(sc, h, r, graphConfig(), settings(), 1)
    val (a1, a2) = (f.singleton("w1", 0), f.singleton("w2", 0))
    val d = droppedByReason(p)
    assertEquals(d.get("INTEGRITY/NODE_ID_COLLISION"), Some(2L))
    assertEquals(d.get("INTEGRITY/PAIR_ENDPOINT_NOT_AUTHORED"), None)
    // w2: A@w2 would be z under the rejected mapping, and z is the other position of w2, so their
    // pair is a resolution self-pair (R11: dropped and counted); w1's pair stays
    assertEquals(d.get("POLICY/RESOLUTION_SELF_PAIR"), Some(1L))
    // both A positions keep their own singleton (UNLINKED) and AUTHORED row; Z keeps its node
    val status = statusOf(p)
    assertEquals(status.get(a1), Some(ResearcherResolutionStatus.UNLINKED))
    assertEquals(status.get(a2), Some(ResearcherResolutionStatus.UNLINKED))
    assert(status.contains(z), status)
    assert(!status.contains(f.node("A")), status)
    assertEquals(p.tables.authored.count(), 4L)
    val w1 = W1 // a local value: the closure must not capture the suite
    val edges = p.graph.edges
      .filter(_.window == w1)
      .collect()
      .map(e => Set(e.researcherA, e.researcherB))
      .toSet
    assertEquals(edges, Set(Set(a1, f.node("B"))))
    val rows = p.tables.dropped.filter(_.reasonCode == "NODE_ID_COLLISION").collect().toVector
    assert(rows.forall(_.detail.contains(s"mapping to $z rejected")), rows)
    assertEquals(failures(p), Vector.empty[InvariantFailure])
  }

  // ---- finding 5: the shapes of adversarial cases 1 and 2 under the R8 and R11 rules ----------

  /** `(P, C, T, A, M, W)` per researcher ID in W1. */
  private def stats(p: PipelineResult): Map[String, (Long, Long, Long, Double, Long, Long)] = {
    val w1 = W1
    p.collaboration.stats
      .filter(_.window == w1)
      .collect()
      .map(s =>
        s.researcherId -> (
          s.publicationCount,
          s.distinctCoauthorCount,
          s.totalCoauthorOccurrences,
          s.averageCoauthorsPerPaper,
          s.maximumCoauthorsOnOnePaper,
          s.weightedDegree
        )
      )
      .toMap
  }
  private def edgeSet(p: PipelineResult): Set[Set[String]] = {
    val w1 = W1
    p.graph.edges.filter(_.window == w1).collect().map(e => Set(e.researcherA, e.researcherB)).toSet
  }

  test(
    "finding 5 (R11): F1 on s1 = A B A keeps both A positions as singletons; their mutual pair is dropped (adversarial case 1 shape)"
  ) {
    val f = InputFixture().work("s1", 2001, "A", "B", "A").work("s2", 2002, "A", "C")
    val p = runFixture(f)
    val (a, b, c) = (f.node("A"), f.node("B"), f.node("C"))
    val (x0, x2) = (f.singleton("s1", 0), f.singleton("s1", 2))
    // W1    | P | C | T | A   | M | W
    // A     | 1 | 1 | 1 | 1.0 | 1 | 1   (s2: C)
    // B     | 1 | 2 | 2 | 2.0 | 2 | 2   (s1: x0, x2; one person for the resolver, so C OVERSTATES)
    // C     | 1 | 1 | 1 | 1.0 | 1 | 1
    // x0,x2 | 1 | 1 | 2 | 2.0 | 2 | 1   (s1: B only; x0-x2 is the dropped self-pair)
    assertEquals(
      stats(p),
      Map(
        a -> (1L, 1L, 1L, 1.0, 1L, 1L),
        b -> (1L, 2L, 2L, 2.0, 2L, 2L),
        c -> (1L, 1L, 1L, 1.0, 1L, 1L),
        x0 -> (1L, 1L, 2L, 2.0, 2L, 1L),
        x2 -> (1L, 1L, 2L, 2.0, 2L, 1L)
      )
    )
    assertEquals(edgeSet(p), Set(Set(a, c), Set(b, x0), Set(b, x2)))
    val d = droppedByReason(p)
    assertEquals(d.get("INTEGRITY/SAME_RECORD_POSITIONS_ONE_RESEARCHER"), Some(2L))
    assertEquals(d.get("POLICY/RESOLUTION_SELF_PAIR"), Some(1L))
    assertEquals(d.get("INTEGRITY/PAIR_ENDPOINT_NOT_AUTHORED"), None)
    assertEquals(p.ledger.counterValue(jobs.CoauthorGraphJob.Job, "resolutionSelfPairsDropped"), 1L)
    val s1 = f.workId("s1")
    assertEquals(
      p.tables.authored.filter(_.workId == s1).map(_.researcherId).collect().toSet,
      Set(b, x0, x2)
    )
    assertEquals(p.tables.authored.count(), 5L)
    assertEquals(
      p.tables.resolutions.collect().find(_.researcherId == a).get.mentionIds,
      Vector(StableIds.mentionId(f.workId("s2"), 0).toOption.get)
    )
    assertEquals(failures(p), Vector.empty[InvariantFailure])
  }

  test(
    "finding 5 (R11): F1 groups on f = A A and g = B C B C keep 6 singletons; 3 mutual pairs dropped (adversarial case 2 shape)"
  ) {
    val f = InputFixture()
      .work("f", 2003, "A", "A")
      .work("g", 2003, "B", "C", "B", "C")
      .work("h", 2004, "D", "E")
    val p = runFixture(f)
    val singles = Vector(("f", 0), ("f", 1), ("g", 0), ("g", 1), ("g", 2), ("g", 3))
      .map((w, i) => f.singleton(w, i))
    val status = statusOf(p)
    assertEquals(status.keySet, Set(f.node("D"), f.node("E")) ++ singles)
    assert(singles.forall(x => status(x) == ResearcherResolutionStatus.UNLINKED))
    assertEquals(p.tables.authored.count(), 8L)
    val d = droppedByReason(p)
    assertEquals(d.get("INTEGRITY/SAME_RECORD_POSITIONS_ONE_RESEARCHER"), Some(6L))
    // mutual pairs: f (1,2) A-A, g (1,3) B-B, g (2,4) C-C = 3, dropped and counted
    assertEquals(d.get("POLICY/RESOLUTION_SELF_PAIR"), Some(3L))
    assertEquals(p.ledger.counterValue(jobs.CoauthorGraphJob.Job, "resolutionSelfPairsDropped"), 3L)
    assertEquals(d.get("INTEGRITY/PAIR_ENDPOINT_NOT_AUTHORED"), None)
    assertEquals(p.tables.works.count(), 3L)
    // edges W1: D-E plus the 4 g pairs between a B position and a C position (1,2) (1,4) (2,3) (3,4)
    val g = singles.drop(2)
    assertEquals(
      edgeSet(p),
      Set(
        Set(f.node("D"), f.node("E")),
        Set(g(0), g(1)),
        Set(g(0), g(3)),
        Set(g(1), g(2)),
        Set(g(2), g(3))
      )
    )
    assertEquals(failures(p), Vector.empty[InvariantFailure])
  }

  // ---- finding 2: byte-level pass-through ----------------------------------------------------------

  /** One JSON line with its keys in REVERSE order and spaces after `:` and `,`: valid JSON whose
    * bytes differ from any canonical re-serialization.
    */
  private def scrambled(line: String): String = {
    val o = ujson.read(line).obj
    o.toVector.reverse
      .map((k, v) => s"${ujson.write(ujson.Str(k))}: ${ujson.write(v)}")
      .mkString("{", ", ", "}")
  }

  /** Rewrites a resolver file with scrambled lines, CRLF terminators and (when `blank`) a blank
    * line; returns the new bytes.
    */
  private def hostile(file: String, blank: Boolean): Array[Byte] = {
    val p = Paths.get(file)
    val lines = Files.readAllLines(p).asScala.toVector.filter(_.nonEmpty).map(scrambled)
    val text = (if (blank && lines.nonEmpty) lines.head +: "" +: lines.tail else lines)
      .map(_ + "\r\n")
      .mkString
    Files.write(p, text.getBytes(UTF_8))
    Files.readAllBytes(p)
  }

  private def part(dir: String, table: String, task: ResolutionTask): Array[Byte] =
    Files.readAllBytes(Paths.get(dir, table, s"task=$task", "part-00000"))

  /** The raw lines of `bytes`, each with its own terminator. */
  private def rawLines(bytes: Array[Byte]): Vector[String] = {
    val s = new String(bytes, UTF_8)
    s.split("(?<=\n)").toVector.filter(_.nonEmpty)
  }

  test(
    "finding 2: pass-through copies are byte for byte (CRLF, blank line, key order and spacing kept)"
  ) {
    // u: an UNRESOLVED link and decision; c: a CONFLICTED link and CONFLICT decision; s: SINGLETON
    val f = InputFixture().work("z", 2004, "A", "u:X", "c:Y", "s:Z").work("w", 2003, "A", "B")
    val (h, r) = f.write(tempDir("r8-2"))
    val task = ResolutionTask.RESEARCHER_IDENTITY
    def decisionFile(o: MatchOutcome) = r.decisionFiles(task).find(_.contains(s"outcome=$o/")).get
    val unresolved = hostile(decisionFile(MatchOutcome.UNRESOLVED), blank = true)
    val conflict = hostile(decisionFile(MatchOutcome.CONFLICT), blank = false)
    val links = hostile(r.linksFile(task), blank = true)
    val dir = execute(h, r, tempDir("r8-2-out"))

    // keep-all tables: the copy IS the resolver file (blank line and CRLF included)
    assertEquals(
      part(dir, "resolution-unresolved-decisions", task).toVector,
      unresolved.toVector
    )
    assertEquals(part(dir, "resolution-conflict-decisions", task).toVector, conflict.toVector)
    // filtered table: exactly the raw bytes of the non-LINKED lines, in source order
    val expected = rawLines(links).filter(l =>
      l.trim.nonEmpty && Contracts
        .read[CanonicalLink](l.trim)
        .exists(_.linkStatus != LinkStatus.LINKED)
    )
    assertEquals(expected.size, 3)
    assert(expected.forall(_.endsWith("\r\n")))
    assertEquals(
      new String(part(dir, "resolution-non-linked-links", task), UTF_8),
      expected.mkString
    )

    // the manifest: counts are records (non-blank lines); file sha256 of a keep-all copy equals the
    // resolver file's sha256; the byte invariant holds
    val m = manifestOf(dir)
    val outputs = m.outputs.map(o => o.name -> o.recordCount).toMap
    assertEquals(outputs("resolution-unresolved-decisions"), 1L)
    assertEquals(outputs("resolution-non-linked-links"), 3L)
    val sha = (b: Array[Byte]) =>
      "sha256:" + Hashing.hex(java.security.MessageDigest.getInstance("SHA-256").digest(b))
    assertEquals(
      sha(part(dir, "resolution-unresolved-decisions", task)),
      sha(Files.readAllBytes(Paths.get(decisionFile(MatchOutcome.UNRESOLVED))))
    )
    val checks = m.invariantsChecked.filter(_.invariant.startsWith("pass-through "))
    assertEquals(checks.size, 3)
    assert(checks.forall(_.violations == 0L), checks)
    assert(checks.forall(_.invariant.endsWith("are byte copies of the kept source lines (sha256)")))
    assertEquals(m.invariantFailures, Vector.empty[InvariantFailure])
  }

  test(
    "finding 2: PassThrough.check, the invariant write runs, flags a re-serialized copy, a changed source and a count mismatch"
  ) {
    val dir = tempDir("r8-2c")
    val src = dir.resolve("src.jsonl")
    val line = """{"b": 1, "a": 2}"""
    Files.write(src, s"$line\r\n\r\n$line\n".getBytes(UTF_8))
    val conf = sc.hadoopConfiguration
    val all = PassThrough.copyFile(conf, "task=X", src.toString, dir.resolve("all").toString, None)
    assertEquals(Files.readAllBytes(dir.resolve("all")).toVector, Files.readAllBytes(src).toVector)
    assertEquals(all.keptSha256, all.sourceSha256)
    assertEquals((all.sourceLines, all.keptRecords, all.keptAll), (3L, 2L, true))
    val some = PassThrough.copyFile(
      conf,
      "task=X",
      src.toString,
      dir.resolve("some").toString,
      Some(_ => true)
    )
    // blank lines are not records of a filtered table; the kept lines keep their terminators
    assertEquals(
      new String(Files.readAllBytes(dir.resolve("some")), UTF_8),
      s"$line\r\n$line\n"
    )
    assertEquals((some.keptRecords, some.keptAll), (2L, false))

    // the invariant as write evaluates it (hashes read back from the files)
    def fileSha(name: String) = PassThroughBytes.sha(Files.readAllBytes(dir.resolve(name)))
    def run(lines: Long, source: String = PassThroughBytes.sha(Files.readAllBytes(src))) =
      PassThrough.check(
        dir.toString,
        Vector(all, some),
        Vector("all" -> fileSha("all"), "some" -> fileSha("some")),
        Map(src.toString -> source),
        lines
      )
    // faithful copies, 4 kept records, 4 lines read back: no violation
    assertEquals(run(4L), (0L, Vector.empty[String]))
    // the count part is a COUNT check
    assertEquals(run(3L), (1L, Vector.empty[String]))
    // a copy re-serialized after the fact (same JSON, other bytes) is a violation for that file
    val reserialized = ujson.write(ujson.read(line))
    Files.write(dir.resolve("some"), s"$reserialized\r\n$reserialized\n".getBytes(UTF_8))
    assertEquals(run(4L), (1L, Vector("some")))
    // a keep-all copy whose source reads differently on the independent driver read
    Files.write(dir.resolve("some"), s"$line\r\n$line\n".getBytes(UTF_8))
    assertEquals(
      run(4L, source = PassThroughBytes.sha("changed".getBytes(UTF_8))),
      (1L, Vector("all"))
    )
  }
}

/** sha256 of bytes in the `sha256:<hex>` form (test helper). */
object PassThroughBytes {
  def sha(b: Array[Byte]): String =
    "sha256:" + Hashing.hex(java.security.MessageDigest.getInstance("SHA-256").digest(b))
}
