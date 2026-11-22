package org.scholarchain.hadoop

import java.nio.file.{Files, Paths}

import org.apache.hadoop.conf.Configuration
import org.scholarchain.core.*

/** P15-WO-38: the per-block candidate cap `--max-candidates-per-member K` (rule
  * `blocking-candidate-cap/1`, `BlockingLogic.CandidateCapVersion`).
  *
  * K = 0 identity: the pinned digests and run ID below were printed by the code BEFORE the cap
  * existed (HEAD `50dadca`, probe run 2026-11-21), so these tests show that K = 0 (default or given
  * explicitly) leaves the blocking output, the counters and the run ID byte for byte unchanged.
  */
class CandidateCapSpec extends munit.FunSuite {
  import PipelineChecks.*
  import ScholarChainCounters.*

  private def params(max: Int = 500, k: Int = 0) =
    BlockParams(
      TestSupport.TestRunId,
      "snap-test",
      "/in/works",
      max,
      100,
      BlockingLogic.ruleVersionFor(k),
      k
    )

  private def mkWork(i: Int, names: Seq[String], venue: Option[String] = Some("openalex:S99")) = {
    val in = WorkIn(
      s"rec-$i",
      "dblp",
      s"A distinct title number $i about subject$i",
      Some(2020),
      venue,
      Some(s"10.1000/cap$i"),
      None,
      names.toVector.map(n => MentionIn(n))
    )
    val o = WorkAssembler.assemble(TestSupport.ctx(SourceType.DBLP), in, 0L, -1L)
    val e = o.emissions.find(_.stream == Streams.Works).getOrElse(fail(s"no work: ${o.rejects}"))
    Contracts.read[WorkRecord](e.value).fold(vs => fail(vs.toString), identity)
  }

  /** What Hadoop does between map and reduce: sort by full key, group by block. */
  private def shuffle(ws: Seq[WorkRecord], p: BlockParams): Vector[(String, Vector[String])] =
    ws.map(BlockingLogic.mapWork(_, p))
      .flatMap(_.emissions)
      .filter(_.stream == BlockingLogic.ShuffleStream)
      .map(e => e.copy(key = Streams.shuffleKey(e.stream, e.key)))
      .sortBy(_.key)
      .groupBy(e => BlockingLogic.groupOf(e.key))
      .toVector
      .sortBy(_._1)
      .map((g, es) => g -> es.map(_.value).toVector)

  private def reduceAll(ws: Seq[WorkRecord], p: BlockParams): Outcome = {
    val sink = new CollectingSink
    shuffle(ws, p).foreach((g, vs) => BlockingLogic.reduce(g, vs.iterator, p, sink))
    sink.outcome
  }

  private def digest(o: Outcome): String =
    Hashing.textHash(
      (o.emissions.map(e => s"${e.stream}\u0001${e.key}\u0001${e.value}") :+ o.counts.render)
        .mkString("\n")
    )

  private def candidates(o: Outcome): Vector[MatchCandidate] =
    o.emissions.filter(_.stream == Streams.MatchCandidates).map { e =>
      Contracts.read[MatchCandidate](e.value).fold(vs => fail(vs.toString), identity)
    }

  private def pairCount(n: Long): Long = n * (n - 1) / 2

  /** 40 "Wei Zhang" works with distinct coauthors and 12 three-author works that share coauthor
    * context keys (so the smallest-common-key rule skips pairs too), all in one venue and year.
    */
  private lazy val fixture: Vector[WorkRecord] =
    Vector.tabulate(40)(i => mkWork(i, Seq("Wei Zhang", s"Co Author$i"))) ++
      Vector.tabulate(12)(i => mkWork(100 + i, Seq("Li Wang", "Wei Zhang", "Jo Smith")))

  private val sampleInputs: Map[String, String] = Map(
    "dblp" -> TestSupport.dblpSample.toString,
    "openalex-works" -> TestSupport
      .dataset("samples/openalex/openalex-works-sample.jsonl")
      .toString,
    "openalex-authors" -> TestSupport
      .dataset("samples/openalex/openalex-authors-sample.jsonl")
      .toString,
    "crossref-works" -> TestSupport
      .dataset("samples/crossref/crossref-works-sample.jsonl")
      .toString,
    "orcid-xml" -> (TestSupport.dataset("samples/orcid").toString +
      "/orcid-synthetic-9999-0000-0000-00*.xml")
  )

  // ---- K = 0: identical to before the cap -----------------------------------------------------

  private val PreCapUnitDigest =
    "sha256:6ef8c2bd4f1682a3eec9e9acc06832349049a5f01f19585f6b5d18c4758607c8"
  private val PreCapRunId = "run-c9a60b74dc1f2c7f44076e0a7101407d"
  private val PreCapSampleCandidates =
    "sha256:87082ad7bbb7a3782597987a4fbf94ce62b9bff6be5bb56320dd1386703791de"
  private val PreCapSampleBlocking = Vector(
    "ACCEPTED" -> 86L,
    "BLOCKING_KEYS_EMITTED" -> 1446L,
    "BLOCKS_SEEN" -> 1278L,
    "BLOCK_MEMBERS" -> 1446L,
    "BLOCK_SINGLETON" -> 1124L,
    "INPUT_RECORDS" -> 86L,
    "MATCH_CANDIDATES_EMITTED" -> 133L,
    "PAIR_DEDUP_SKIPPED" -> 52L
  )

  test("K=0: blocking reduction output and counters equal the pre-cap digest byte for byte") {
    assertEquals(digest(reduceAll(fixture, params())), PreCapUnitDigest)
    assertEquals(digest(reduceAll(fixture, params(k = 0))), PreCapUnitDigest)
    val o = reduceAll(fixture, params(k = 0))
    assert(o.counts.values.keySet.forall(!_.toString.startsWith("CAP_")), o.counts.render)
    assert(candidates(o).forall(c => c.provenance.ruleVersion == BlockingLogic.RuleVersion))
    assert(candidates(o).forall(c => c.provenance.counters.keySet == Set("block_size")))
  }

  test("K=0: run ID, properties and rule versions equal the pre-cap ones (flag absent or 0)") {
    val conf = new Configuration()
    val base = rc(Paths.get("/tmp/cap-probe"), 1, 3, sampleInputs)
    assertEquals(PipelineDriver.deriveRunId(conf, base, 1), Right(PreCapRunId))
    val zero = base.copy(maxCandidatesPerMember = 0)
    assertEquals(PipelineDriver.deriveRunId(conf, zero, 1), Right(PreCapRunId))
    assert(!zero.toProperties.contains("maxCandidatesPerMember"))
    assertEquals(PipelineDriver.ruleVersionsFor(zero), PipelineDriver.RuleVersions)
    assertEquals(BlockingJob.params(zero).ruleVersion, BlockingLogic.RuleVersion)
    assertEquals(BlockingJob.params(zero).maxCandidatesPerMember, 0)
    // the command line: no flag and `--max-candidates-per-member 0` give the same run config
    val args = Seq(
      "--output-root",
      "/o",
      "--snapshot",
      "snap-1",
      "--dblp",
      TestSupport.dblpSample.toString
    )
    def cfg(a: Seq[String]) = PipelineDriver
      .parseArgs(a)
      .flatMap(PipelineDriver.configFromArgs(conf, _))
      .fold(e => fail(e), identity)
    assertEquals(cfg(args ++ Seq("--max-candidates-per-member", "0")), cfg(args))
    assertEquals(cfg(args).maxCandidatesPerMember, 0)
  }

  test("K=0: the harness pipeline's match candidates and blocking counters equal the pre-cap run") {
    val c = rc(TestSupport.tempDir("cap-k0"), 1, 3, sampleInputs)
    val r = PipelineDriver
      .run(smallSplits(new Configuration(), 20000L), c, HarnessExecutor)
      .fold(e => fail(e), identity)
    val rows = OutputReader
      .sequence(Paths.get(PipelineDriver.runDir(c)), Streams.MatchCandidates)
      .map((k, v) => s"$k\u0001${v.replace(c.outputRoot, "<ROOT>")}")
      .sorted
    assertEquals(rows.size, 133)
    assertEquals(Hashing.textHash(rows.mkString("\n")), PreCapSampleCandidates)
    assertEquals(
      r.jobs.find(_.jobName == BlockingJob.Name).get.counters.toVector.sorted,
      PreCapSampleBlocking
    )
    assertEquals(r.manifest("config")("maxCandidatesPerMember").num, 0.0)
    assertEquals(r.manifest("config")("candidateCapRule").str, "off")
    assertEquals(r.manifest("ruleVersions")("blocking").str, BlockingLogic.RuleVersion)
  }

  // ---- K > 0: the cap ---------------------------------------------------------------------------

  test("cap: a 30-member block at K=5 keeps n*K pairs, every member has exactly 2K candidates") {
    val ws = Vector.tabulate(30)(i => mkWork(i, Seq("Wei Zhang"), venue = None))
    val o = reduceAll(ws, params(k = 5))
    val cs = candidates(o)
    // two blocks of 30 (NAME_INITIALS zhang|w, NAME_TOKEN wei+zhang); titles are distinct
    Seq("NAME_INITIALS", "NAME_TOKEN").foreach { t =>
      val b = cs.filter(_.blockType == t)
      assertEquals(b.size, 30 * 5)
      val degree = (b.map(_.leftId) ++ b.map(_.rightId)).groupBy(identity).view.mapValues(_.size)
      assertEquals(degree.size, 30)
      assert(degree.values.forall(_ == 10), degree.toMap.toString)
      assert(b.forall(_.blockSize == 30))
      assertEquals(b.map(_.candidateId).distinct.size, b.size)
    }
    assertEquals(o.counts.get(CAP_BLOCKS_CAPPED), 2L)
    assertEquals(o.counts.get(CAP_MEMBERS_CAPPED), 60L)
    assertEquals(o.counts.get(CAP_CANDIDATES_KEPT), 300L)
    assertEquals(o.counts.get(MATCH_CANDIDATES_EMITTED), 300L)
    assertEquals(o.counts.get(CAP_CANDIDATES_DROPPED), 2 * (pairCount(30) - 150))
    assert(cs.forall(c => c.provenance.ruleVersion == BlockingLogic.CappedRuleVersion))
    assert(cs.forall(c => c.provenance.counters(BlockingLogic.CapProvenanceCounter) == 5L))
    assert(cs.forall(c => c.provenance.counters("block_size") == 30L))
  }

  test("cap boundary: n = 2K+1 is not capped (all pairs), n = 2K+2 is capped (n*K pairs)") {
    val k = 5
    val at = reduceAll(Vector.tabulate(11)(i => mkWork(i, Seq("Wei Zhang"), None)), params(k = k))
    assertEquals(candidates(at).count(_.blockType == "NAME_INITIALS"), 55)
    assertEquals(at.counts.get(CAP_BLOCKS_CAPPED), 0L)
    assertEquals(at.counts.get(CAP_CANDIDATES_DROPPED), 0L)
    assertEquals(at.counts.get(CAP_CANDIDATES_KEPT), 110L) // both name blocks, nothing dropped
    val over = reduceAll(Vector.tabulate(12)(i => mkWork(i, Seq("Wei Zhang"), None)), params(k = k))
    assertEquals(candidates(over).count(_.blockType == "NAME_INITIALS"), 12 * k)
    assertEquals(over.counts.get(CAP_BLOCKS_CAPPED), 2L)
    assertEquals(over.counts.get(CAP_MEMBERS_CAPPED), 24L)
    assertEquals(over.counts.get(CAP_CANDIDATES_DROPPED), 2 * (pairCount(12) - 12 * k))
  }

  test("cap: kept + dropped = uncapped, the kept pairs are a subset, dedup skips do not change") {
    val off = reduceAll(fixture, params())
    Seq(1, 3, 5, 20, 26).foreach { k =>
      val on = reduceAll(fixture, params(k = k))
      assertEquals(
        on.counts.get(CAP_CANDIDATES_KEPT) + on.counts.get(CAP_CANDIDATES_DROPPED),
        off.counts.get(MATCH_CANDIDATES_EMITTED),
        s"K=$k"
      )
      assertEquals(on.counts.get(CAP_CANDIDATES_KEPT), on.counts.get(MATCH_CANDIDATES_EMITTED))
      assertEquals(on.counts.get(PAIR_DEDUP_SKIPPED), off.counts.get(PAIR_DEDUP_SKIPPED), s"K=$k")
      assertEquals(on.counts.get(BLOCKS_SEEN), off.counts.get(BLOCKS_SEEN))
      val offIds = candidates(off).map(c => c.candidateId -> c.features).toMap
      candidates(on).foreach(c => assertEquals(offIds.get(c.candidateId), Some(c.features)))
      // everything but the candidate streams is unchanged
      assertEquals(
        on.emissions.filter(_.stream != Streams.MatchCandidates),
        off.emissions.filter(_.stream != Streams.MatchCandidates)
      )
    }
    // K = 26 covers the largest block (52 members: 2K + 1 = 53 > 52), so nothing is capped
    val wide = reduceAll(fixture, params(k = 26))
    assertEquals(wide.counts.get(CAP_BLOCKS_CAPPED), 0L)
    assertEquals(
      wide.counts.get(MATCH_CANDIDATES_EMITTED),
      off.counts.get(MATCH_CANDIDATES_EMITTED)
    )
  }

  test("cap determinism: arrival order, repeated runs and member order give the same kept pairs") {
    val p = params(k = 3)
    val a = reduceAll(fixture, p)
    val b = reduceAll(fixture.reverse, p)
    def canon(o: Outcome) = (o.emissions.sortBy(e => (e.stream, e.key, e.value)), o.counts.render)
    assertEquals(canon(a), canon(b))
    assertEquals(digest(reduceAll(fixture, p)), digest(a)) // same input order: same bytes
    // one block fed in a scrambled order (not the job's sorted order): same candidate set
    val (g, vs) = shuffle(fixture, p).maxBy(_._2.size)
    val scrambled = vs.indices.map(i => vs((i * 17) % vs.size)).toVector
    assertEquals(scrambled.toSet, vs.toSet)
    val s1 = new CollectingSink
    BlockingLogic.reduce(g, vs.iterator, p, s1)
    val s2 = new CollectingSink
    BlockingLogic.reduce(g, scrambled.iterator, p, s2)
    assertEquals(
      s2.outcome.emissions.map(e => e.key -> e.value).toSet,
      s1.outcome.emissions.map(e => e.key -> e.value).toSet
    )
    assertEquals(s2.outcome.counts.render, s1.outcome.counts.render)
    // the ring depends only on block type, key and member ids (pinned rule: sha256 of the three)
    val members = vs.flatMap(Member.parse(_).toOption).sortBy(_.id)
    val parts = g.split('\u0001')
    val pos = BlockingLogic.ringPositions(parts(1), parts(2), members)
    assertEquals(pos.toSet, members.indices.toSet)
    val expected = members.indices
      .sortBy(i => (Hashing.textHash(s"${parts(1)}\u0001${parts(2)}\u0001${members(i).id}"), i))
    assertEquals(expected.map(pos(_)).toVector, members.indices.toVector)
    assertEquals(BlockingLogic.ringPositions(parts(1), parts(2), members).toVector, pos.toVector)
  }

  test("cap determinism: the kept set at K=3 is pinned (a change of hash or ring rule fails)") {
    val o = reduceAll(fixture, params(k = 3))
    val ids = candidates(o).map(_.candidateId).sorted
    assertEquals(o.counts.get(CAP_CANDIDATES_KEPT), ids.size.toLong)
    assertEquals(Hashing.textHash(ids.mkString("\n")), PinnedK3Ids)
  }

  private val PinnedK3Ids =
    "sha256:73853e2064d26f2f28e4ec4959a0f5c22e86e3b2338a2bd214f9e5c82e10e2e8"

  // ---- configuration, command line, manifest ----------------------------------------------------

  test("config: K is checked, round-trips through properties, and changes the run ID when > 0") {
    val base = rc(Paths.get("/tmp/cap-cfg"), 1, 3, sampleInputs)
    assert(base.copy(maxCandidatesPerMember = -1).problems.exists(_.contains("at least 0")))
    val ceiling = BlockingLogic.MaxCandidatesPerMemberCeiling
    assertEquals(ceiling, 10000)
    assert(base.copy(maxCandidatesPerMember = ceiling).problems.isEmpty)
    assert(base.copy(maxCandidatesPerMember = ceiling + 1).problems.exists(_.contains("ceiling")))
    val five = base.copy(maxCandidatesPerMember = 5)
    assertEquals(five.toProperties("maxCandidatesPerMember"), "5")
    assertEquals(RunConfig.fromProperties(five.toProperties), Right(five))
    assertEquals(RunConfig.fromProperties(base.toProperties), Right(base))
    assert(
      RunConfig
        .fromProperties(base.toProperties.updated("maxCandidatesPerMember", "x"))
        .left
        .exists(_.contains("maxCandidatesPerMember"))
    )
    val conf = new Configuration()
    val id0 = PipelineDriver.deriveRunId(conf, base, 1).toOption.get
    val id5 = PipelineDriver.deriveRunId(conf, five, 1).toOption.get
    val id6 =
      PipelineDriver.deriveRunId(conf, base.copy(maxCandidatesPerMember = 6), 1).toOption.get
    assertEquals(Set(id0, id5, id6).size, 3)
    assertEquals(PipelineDriver.ruleVersionsFor(five)("blocking"), BlockingLogic.CappedRuleVersion)
    assertEquals(BlockingLogic.CappedRuleVersion, "hadoop-blocking/2+blocking-candidate-cap/1")
    assertEquals(BlockingJob.params(five).ruleVersion, BlockingLogic.CappedRuleVersion)
    assertEquals(BlockingJob.params(five).maxCandidatesPerMember, 5)
  }

  test("command line: --max-candidates-per-member K parses; bad values are refused") {
    val args =
      Seq("--output-root", "/o", "--snapshot", "s", "--dblp", TestSupport.dblpSample.toString)
    val conf = new Configuration()
    def cfg(a: Seq[String]) =
      PipelineDriver.parseArgs(a).flatMap(PipelineDriver.configFromArgs(conf, _))
    assertEquals(
      cfg(args ++ Seq("--max-candidates-per-member", "5")).map(_.maxCandidatesPerMember),
      Right(5)
    )
    assert(
      cfg(args ++ Seq("--max-candidates-per-member", "five")).left.exists(_.contains("integer"))
    )
    assert(cfg(args ++ Seq("--max-candidates-per-member")).isLeft)
    assert(
      cfg(args ++ Seq("--max-candidates-per-member", "1", "--max-candidates-per-member", "2")).left
        .exists(_.contains("more than once"))
    )
    assert(cfg(args ++ Seq("--max-candidates-per-member=5")).isLeft)
    val neg = cfg(args ++ Seq("--max-candidates-per-member", "-1")).fold(e => fail(e), identity)
    assert(neg.problems.exists(_.contains("maxCandidatesPerMember")))
    assert(PipelineDriver.run(conf, neg, HarnessExecutor).isLeft) // refused before any job
  }

  test("K=1 on the samples (harness): counters, manifest provenance, deterministic over layouts") {
    def go(attempt: Int, reducers: Int, split: Long) = {
      val c = rc(TestSupport.tempDir(s"cap-k1-$attempt"), attempt, reducers, sampleInputs)
        .copy(maxCandidatesPerMember = 1)
      val r = PipelineDriver
        .run(smallSplits(new Configuration(), split), c, HarnessExecutor)
        .fold(e => fail(e), identity)
      (c, r)
    }
    val (a, ra) = go(61, 3, 20000L)
    val (b, rb) = go(62, 2, 7000L)
    val blk = ra.jobs.find(_.jobName == BlockingJob.Name).get.counters
    assert(blk("CAP_BLOCKS_CAPPED") > 0L, blk.toString)
    assert(blk("CAP_MEMBERS_CAPPED") >= 4L * blk("CAP_BLOCKS_CAPPED"))
    assertEquals(blk("CAP_CANDIDATES_KEPT"), blk("MATCH_CANDIDATES_EMITTED"))
    assertEquals(blk("CAP_CANDIDATES_KEPT") + blk("CAP_CANDIDATES_DROPPED"), 133L)
    assertEquals(blk("PAIR_DEDUP_SKIPPED"), 52L)
    assertEquals(ra.jobs.map(_.counters), rb.jobs.map(_.counters))
    def logical(c: RunConfig) = OutputReader
      .sequence(Paths.get(PipelineDriver.runDir(c)), Streams.MatchCandidates)
      .map((k, v) => (k, v.replace(c.outputRoot, "<ROOT>").replace(c.runId, "<RUN>")))
      .sorted
    assertEquals(logical(a), logical(b))
    assertEquals(logical(a).size.toLong, blk("MATCH_CANDIDATES_EMITTED"))
    val m = ra.manifest
    assertEquals(m("config")("maxCandidatesPerMember").num, 1.0)
    assertEquals(m("config")("candidateCapRule").str, BlockingLogic.CandidateCapVersion)
    assertEquals(m("ruleVersions")("blocking").str, BlockingLogic.CappedRuleVersion)
    assertEquals(m("ruleVersions")("team-pair").str, TeamLogic.RuleVersion)
    val graph = m("jobGraph").arr.find(_("job").str == BlockingJob.Name).get
    assertEquals(graph("ruleVersion").str, BlockingLogic.CappedRuleVersion)
    assertEquals(
      graph("counters")("CAP_CANDIDATES_DROPPED").num,
      blk("CAP_CANDIDATES_DROPPED").toDouble
    )
    val jobManifest = ujson.read(
      Files.readString(Paths.get(a.jobDir(BlockingJob.Name)).resolve("_job-manifest.json"))
    )
    assertEquals(jobManifest("ruleVersion").str, BlockingLogic.CappedRuleVersion)
    OutputReader.sequence(Paths.get(PipelineDriver.runDir(a)), Streams.MatchCandidates).foreach {
      (_, v) =>
        val c = Contracts.read[MatchCandidate](v).fold(vs => fail(vs.toString), identity)
        assertEquals(c.provenance.ruleVersion, BlockingLogic.CappedRuleVersion)
        assertEquals(c.provenance.counters(BlockingLogic.CapProvenanceCounter), 1L)
    }
  }
}
