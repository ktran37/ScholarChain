package org.scholarchain.adversarial.spark

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path, Paths}

import org.scholarchain.core.*
import org.scholarchain.core.config.ResearcherPair
import org.scholarchain.spark.*
import org.scholarchain.spark.jobs.*

/** Repair R5, optional part: adversarial probes of the behaviour changed by spark-engineer's review
  * repair R3 (`docs/agent-runs/phase-06/repairs/repair-03-spark-engineer-review-round-1.md`):
  *
  *   1. a position whose identity link is REJECTED (LINKED without an ACCEPTED decision, two links,
  *      a source reference that does not match) stays its own UNLINKED singleton with its AUTHORED
  *      row and pairs, plus an INTEGRITY drop row; every statistic equals the same position with NO
  *      link;
  *   2. the pass-through tables are byte-equal copies of the resolver's lines;
  *   3. changing config-v1 `bridge.randomSeed` changes the run ID and the config hash.
  */
class SparkR3AdversarialSpec extends SparkAdvSuite {

  private val CT = CanonicalTablesJob.Job

  // ---- 1. rejected-link positions -------------------------------------------------------------

  // Baseline: w1 (2001) A, n:Q (no link); w2 (2002) A, B.  Q's position is the singleton S.
  //   W1  researcher | P | C | T | A   | M | W
  //       A          | 2 | 2 | 2 | 1.0 | 1 | 2
  //       B          | 1 | 1 | 1 | 1.0 | 1 | 1
  //       S          | 1 | 1 | 1 | 1.0 | 1 | 1
  private def expectedTable(f: InputFixture): Map[String, Stat] = Map(
    f.node("A") -> Stat(2, 2, 2, 1.0, 1, 2),
    f.node("B") -> Stat(1, 1, 1, 1.0, 1, 1),
    f.singleton("w1", 1) -> Stat(1, 1, 1, 1.0, 1, 1)
  )

  private def assertLikeNoLink(
      label: String,
      f: InputFixture,
      r: PipelineResult,
      reason: Option[String]
  ): Unit = {
    val s = f.singleton("w1", 1)
    assertStats(statTable(r, W1), expectedTable(f), label)
    assertEquals(statusesOf(r).get(s), Some(ResearcherResolutionStatus.UNLINKED), label)
    assertEquals(statusesOf(r).keySet, Set(f.node("A"), f.node("B"), s), label)
    // the position keeps its AUTHORED row and its pair
    assert(
      r.tables.authored.collect().exists(a => a.researcherId == s && a.workId == f.workId("w1")),
      label
    )
    assertEquals(edgeTable(r, W1).get(pairKey(f.node("A"), s)).map(_._1), Some(1L), label)
    val integrity = dropsOf(r).filter(d => d.category == DropCategory.INTEGRITY)
    reason match {
      case None       => assertEquals(integrity, Vector.empty[DropRecord], label)
      case Some(code) =>
        assertEquals(integrity.map(_.reasonCode), Vector(code), label)
        assertEquals(integrity.head.recordKind, "identity-link", label)
        assertEquals(dropped(r, CT, s"INTEGRITY/$code"), 1L, label)
    }
    assertEquals(
      dropped(r, CoauthorGraphJob.Job, "INTEGRITY/PAIR_ENDPOINT_NOT_AUTHORED"),
      0L,
      label
    )
    assertEquals(failures(r), Vector.empty[InvariantFailure], label)
  }

  test(
    "R3a: a position with a rejected identity link is the same UNLINKED singleton as one with no link"
  ) {
    // baseline: no link
    val base = InputFixture().work("w1", 2001, "A", "n:Q").work("w2", 2002, "A", "B")
    val (h0, r0) = writeFixture(base, "r3-base")
    assertLikeNoLink("no link", base, jobs13(h0, r0), None)

    // LINKED link whose only decision is REJECTED
    val noAccept = InputFixture().work("w1", 2001, "A", "r:Q").work("w2", 2002, "A", "B")
    val (h1, r1) = writeFixture(noAccept, "r3-noaccept")
    val res1 = jobs13(h1, r1)
    assertLikeNoLink(
      "LINKED without ACCEPTED",
      noAccept,
      res1,
      Some("LINKED_WITHOUT_ACCEPTED_DECISION")
    )
    assert(!statusesOf(res1).contains(InputFixture.personId("r:Q")))

    // two identity links for one position (person Q plus a duplicate to C)
    val multi = InputFixture()
      .work("w1", 2001, "A", "Q")
      .work("w2", 2002, "A", "B")
      .duplicateIdentityLink("w1", 1, "C")
    val (h2, r2) = writeFixture(multi, "r3-multi")
    val res2 = jobs13(h2, r2)
    assertLikeNoLink("two links", multi, res2, Some("MULTIPLE_IDENTITY_LINKS"))
    assert(
      !statusesOf(res2).contains(multi.node("Q")) && !statusesOf(res2).contains(multi.node("C"))
    )

    // a LINKED, ACCEPTED link whose sourceQualifiedIds names another record
    val mismatch = InputFixture().work("w1", 2001, "A", "Q").work("w2", 2002, "A", "B")
    val (h3, r3) = writeFixture(mismatch, "r3-mismatch")
    rewriteIdentityLinks(r3)(l =>
      if (l.canonicalId == mismatch.node("Q"))
        l.copy(sourceQualifiedIds = Vector("crossref:10.5555/fixture.other#2"))
      else l
    )
    val res3 = jobs13(h3, r3)
    assertLikeNoLink("source ref mismatch", mismatch, res3, Some("LINK_SOURCE_REF_MISMATCH"))
    assert(!statusesOf(res3).contains(mismatch.node("Q")))
  }

  // ---- 2. pass-through tables ------------------------------------------------------------------

  private def prepared(f: InputFixture, prefix: String): (HadoopRunInput, ResolutionRunInput) = {
    val (h, rr) = writeFixture(f, prefix)
    writeResolverCounters(rr)
    (h, rr)
  }

  private val SampleBridge =
    "bridge { algorithm = approxBetweenness, sampleSize = 64, maxIterations = 10, randomSeed = 42 }"

  /** One end-to-end run on ALREADY WRITTEN run directories. Only the config-v1 bridge block (seed
    * and sample size) and the checkpoint directory vary; every other input byte is the same.
    */
  private def runWith(
      f: InputFixture,
      h: HadoopRunInput,
      rr: ResolutionRunInput,
      prefix: String,
      checkpoint: String,
      seed: Long = 42L,
      sampleSize: Int = 64
  ): String = {
    val dir = tempDir(s"$prefix-config")
    val main = mainConfig(dir, Windows)
    val text = Files.readString(main, UTF_8)
    assert(text.contains(SampleBridge), "sample bridge block not found")
    Files.writeString(
      main,
      text.replace(
        SampleBridge,
        s"bridge { algorithm = approxBetweenness, sampleSize = $sampleSize, maxIterations = 10, randomSeed = $seed }"
      ),
      UTF_8
    )
    val conf =
      sparkConfig(dir, Vector(ResearcherPair(f.node("A"), f.node("B"))), checkpointDir = checkpoint)
    endToEnd(h, rr, main, conf, tempDir(s"$prefix-out")).fold(why => fail(why), identity)
  }

  private def mixed() = InputFixture()
    .work("p1", 2001, "A", "u:X", "c:Y", "s:Z")
    .work("p2", 2002, "A", "B", "u:V")
    .dblpWork("p3", 2002, "A", "B")
    .sameWork("p2", "p3")

  private def sha256(bytes: Array[Byte]): String =
    java.security.MessageDigest
      .getInstance("SHA-256")
      .digest(bytes)
      .map(b => f"${b & 0xff}%02x")
      .mkString

  /** The raw lines of a file, each WITH its terminator (`\n`, or `\r\n`, or none at EOF). */
  private def rawLines(bytes: Array[Byte]): Vector[Array[Byte]] = {
    val out = Vector.newBuilder[Array[Byte]]
    var start = 0
    bytes.indices.foreach { i =>
      if (bytes(i) == '\n') {
        out += bytes.slice(start, i + 1)
        start = i + 1
      }
    }
    if (start < bytes.length) out += bytes.slice(start, bytes.length)
    out.result()
  }

  test(
    "R3b: pass-through data files are raw-byte copies: decision files sha256-equal, links the non-LINKED lines' bytes"
  ) {
    val f = mixed()
    val (h, rr) = prepared(f, "r3-pass")
    // Hostile byte form the copy must preserve: the identity UNRESOLVED decision file is rewritten
    // with CRLF line ends (Hadoop and the Spark reader accept it; a re-serializing or line-based
    // copy would not reproduce these bytes).
    val crlf = Paths.get(
      s"${rr.runDir}/decisions/task=${ResolutionTask.RESEARCHER_IDENTITY}/outcome=UNRESOLVED/decisions.jsonl"
    )
    Files.write(crlf, readLines(crlf).map(_ + "\r\n").mkString.getBytes(UTF_8))
    assert(new String(Files.readAllBytes(crlf), UTF_8).contains("\r\n"))
    val runDir = runWith(f, h, rr, "r3-pass", tempDir("r3-checkpoints").toString)
    val m = runManifest(runDir)
    def bytesOf(p: String): Array[Byte] = Files.readAllBytes(Paths.get(p))
    def part(table: String, task: ResolutionTask): Path = {
      val o = m.outputs.find(_.name == table).getOrElse(fail(s"no output table $table"))
      Paths.get(o.path, s"task=$task", "part-00000")
    }
    // Expected-value table, per (table, task partition):
    //   table                            | expected part-00000 bytes                         | records
    //   resolution-unresolved-decisions  | the whole resolver file outcome=UNRESOLVED (CRLF for | X, V = 2
    //                                    | identity), sha256-equal                              |
    //   resolution-conflict-decisions    | the whole resolver file outcome=CONFLICT, sha256-equal | Y = 1
    //   resolution-non-linked-links      | the resolver link file's lines whose linkStatus is   | X, Y, Z, V
    //                                    | not LINKED, raw bytes with terminators, in file order | = 4
    val records = scala.collection.mutable.Map.empty[String, Long].withDefaultValue(0L)
    for (task <- ResolutionTask.values.toVector) {
      for (
        (table, outcome) <- Vector(
          "resolution-unresolved-decisions" -> MatchOutcome.UNRESOLVED,
          "resolution-conflict-decisions" -> MatchOutcome.CONFLICT
        )
      ) {
        val source = bytesOf(s"${rr.runDir}/decisions/task=$task/outcome=$outcome/decisions.jsonl")
        val copy = Files.readAllBytes(part(table, task))
        assertEquals(sha256(copy), sha256(source), s"$table task=$task")
        records(table) += rawLines(source).count(l => new String(l, UTF_8).trim.nonEmpty)
      }
      val linkSource = bytesOf(rr.linksFile(task))
      val kept = rawLines(linkSource).filter { l =>
        val t = new String(l, UTF_8).trim
        t.nonEmpty && readRecord[CanonicalLink](t).linkStatus != LinkStatus.LINKED
      }
      val copy = Files.readAllBytes(part("resolution-non-linked-links", task))
      assertEquals(sha256(copy), sha256(kept.flatten.toArray), s"links task=$task")
      records("resolution-non-linked-links") += kept.size
    }
    assert(
      new String(
        Files.readAllBytes(
          part("resolution-unresolved-decisions", ResolutionTask.RESEARCHER_IDENTITY)
        ),
        UTF_8
      ).contains("\r\n")
    )
    assertEquals(
      records.toMap,
      Map(
        "resolution-non-linked-links" -> 4L,
        "resolution-unresolved-decisions" -> 2L,
        "resolution-conflict-decisions" -> 1L
      )
    )
    records.foreach((name, n) =>
      assertEquals(m.outputs.find(_.name == name).get.recordCount, n, name)
    )
    assertEquals(m.invariantFailures, Vector.empty[InvariantFailure])
  }

  // ---- 3. bridge seed in the run ID ------------------------------------------------------------

  test(
    "R3c: only the bridge block changes the run ID; equal bridge (and any checkpointDir) keeps it"
  ) {
    // One fixture, written ONCE (same Hadoop and resolver run directories and manifests for every
    // run), one checkpoint directory, byte-identical Spark config; only config-v1 `bridge` varies.
    val f = InputFixture().work("b1", 2001, "A", "B").work("b2", 2002, "B", "C")
    val (h, rr) = prepared(f, "r3c")
    val cp = tempDir("r3c-checkpoints").toString
    val base = runManifest(runWith(f, h, rr, "r3c-base", cp))
    val again = runManifest(runWith(f, h, rr, "r3c-again", cp)) // identical inputs, new output root
    val seed43 = runManifest(runWith(f, h, rr, "r3c-seed", cp, seed = 43L))
    val size32 = runManifest(runWith(f, h, rr, "r3c-size", cp, sampleSize = 32))
    // checkpointDir is a scratch path, excluded from the digest since repair R8 (Pipeline.scala)
    val otherCp = runManifest(runWith(f, h, rr, "r3c-cp", tempDir("r3c-checkpoints-2").toString))
    // expected-value table
    //   run      | bridge (seed, sampleSize) | checkpointDir | runId / configHash vs base
    //   again    | (42, 64)                  | same          | equal
    //   otherCp  | (42, 64)                  | different     | equal
    //   seed43   | (43, 64)                  | same          | different
    //   size32   | (42, 32)                  | same          | different (and different from seed43)
    def key(m: SparkRunManifest) = (m.runId, m.configHash)
    assertEquals(key(again), key(base), "same bridge, same everything: equal run ID")
    assertEquals(key(otherCp), key(base), "only checkpointDir differs: equal run ID")
    assertNotEquals(seed43.runId, base.runId)
    assertNotEquals(seed43.configHash, base.configHash)
    assertNotEquals(size32.runId, base.runId)
    assertNotEquals(size32.configHash, base.configHash)
    assertNotEquals(size32.runId, seed43.runId)
    // every data input (Hadoop exports and manifest, resolver files and manifest) is the same file
    // with the same hash in all five runs; the Spark config document is byte-equal except in otherCp
    def dataInputs(m: SparkRunManifest) =
      m.inputs
        .filterNot(i => i.path.endsWith(".conf") || i.name == "spark-checkpoint-dir")
        .map(i => (i.name, i.path, i.contentHash))
        .toSet
    // the scratch checkpoint path is still recorded as provenance, per run
    def checkpointOf(m: SparkRunManifest) =
      m.inputs.find(_.name == "spark-checkpoint-dir").map(_.path)
    assertEquals(checkpointOf(base), Some(cp))
    assertEquals(checkpointOf(seed43), Some(cp))
    assert(checkpointOf(otherCp).exists(_ != cp), checkpointOf(otherCp))
    assert(dataInputs(base).nonEmpty)
    Vector(again, seed43, size32, otherCp).foreach(m =>
      assertEquals(dataInputs(m), dataInputs(base))
    )
    def sparkDoc(m: SparkRunManifest) =
      m.inputs.find(_.path.endsWith("spark-analytics.conf")).map(_.contentHash)
    assert(sparkDoc(base).isDefined, base.inputs.map(_.path))
    Vector(again, seed43, size32).foreach(m => assertEquals(sparkDoc(m), sparkDoc(base)))
    assertNotEquals(sparkDoc(otherCp), sparkDoc(base))
    assertEquals(base.seeds.get("bridge.randomSeed"), Some(42L))
    assertEquals(seed43.seeds.get("bridge.randomSeed"), Some(43L))
  }
}
