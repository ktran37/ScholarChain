package org.scholarchain.entityresolution

import java.nio.file.{Files, Path, Paths}
import java.security.MessageDigest

import scala.jdk.CollectionConverters.*

import org.scholarchain.core.*
import org.scholarchain.entityresolution.adjudicate.*
import org.scholarchain.entityresolution.run.*

class EndToEndSpec extends munit.FunSuite {

  private lazy val root: Path = Iterator
    .iterate(Paths.get(".").toAbsolutePath.normalize())(_.getParent)
    .takeWhile(_ != null)
    .find(p => Files.exists(p.resolve("build.sbt")))
    .getOrElse(sys.error("build.sbt not found"))

  private lazy val queueText = Files.readString(
    root.resolve("modules/entity-resolution/review-queue/review-queue.jsonl")
  )

  private def sha(bytes: Array[Byte]) =
    Hashing.hex(MessageDigest.getInstance("SHA-256").digest(bytes))

  private def tree(dir: Path): Map[String, String] =
    Files
      .walk(dir)
      .iterator()
      .asScala
      .filter(Files.isRegularFile(_))
      .map(p => dir.relativize(p).toString -> sha(Files.readAllBytes(p)))
      .toMap

  private def resolve(adj: Option[BoundedAdjudicator] = None, limitLines: Int = Int.MaxValue) = {
    val text = queueText.linesIterator.take(limitLines).mkString("\n") + "\n"
    Resolver
      .run(
        ResolveInput(
          text,
          "review-queue.jsonl",
          "sha256:" + sha(text.getBytes("UTF-8")),
          "2026-11-06T00:00:00Z",
          adj
        )
      )
      .fold(e => fail(e), identity)
  }

  private lazy val full = resolve()
  private lazy val l1 =
    Fixtures.mention(recordId = "journals/x/A1", position = 1, name = "Alice Example")
  private lazy val r1 = Fixtures.mention(
    recordId = "journals/x/B2",
    position = 1,
    name = "Bob Example",
    workKey = "doi:10.1000/x2",
    doi = Some("10.1000/x2")
  )

  test(
    "every input pair has exactly one disposition: input = accepted+rejected+unresolved+conflict+overflow+invalid"
  ) {
    for ((t, c) <- full.counters) {
      val sum = c.accepted + c.rejected + c.unresolved + c.conflict + c.overflow + c.invalid
      assertEquals(sum, c.input, t.toString)
    }
    assertEquals(
      full.counters.values.map(_.input).sum,
      queueText.linesIterator.count(_.trim.nonEmpty).toLong
    )
    assert(full.counters(ResolutionTask.RESEARCHER_IDENTITY).input > 0)
    assert(full.counters(ResolutionTask.WORK).input > 0)
  }

  test(
    "all decisions and links validate against the core contracts and are written through Contracts"
  ) {
    assert(full.decisions.nonEmpty && full.links.nonEmpty)
    full.decisions.foreach { d =>
      assertEquals(summon[Validator[ResolutionDecision]].validate(d), Vector.empty[Violation])
    }
    full.links.foreach { l =>
      assertEquals(summon[Validator[CanonicalLink]].validate(l), Vector.empty[Violation])
    }
  }

  test("the two tasks never share decisions, links or policy versions") {
    val byTask = full.decisions.groupBy(_.task)
    assertEquals(byTask.keySet, Set(ResolutionTask.RESEARCHER_IDENTITY, ResolutionTask.WORK))
    assertEquals(
      byTask.view.mapValues(_.map(_.policyVersion).toSet.size).toMap.values.toSet,
      Set(1)
    )
    assertNotEquals(
      byTask(ResolutionTask.WORK).head.policyVersion,
      byTask(ResolutionTask.RESEARCHER_IDENTITY).head.policyVersion
    )
    assert(
      full.links.filter(_.task == ResolutionTask.WORK).forall(l => IdFormat.isWorkId(l.memberId))
    )
    assert(
      full.links
        .filter(_.task == ResolutionTask.RESEARCHER_IDENTITY)
        .forall(l => IdFormat.isMentionId(l.memberId))
    )
  }

  test(
    "no decision is an authoritative-conflict merge: every CONFLICT has no accepted link between the endpoints"
  ) {
    val conflicts = full.decisions.filter(_.outcome == MatchOutcome.CONFLICT)
    val linkByMember = full.links.map(l => (l.task, l.memberId) -> l.canonicalId).toMap
    conflicts.foreach { d =>
      val a = linkByMember.get((d.task, d.leftId))
      val b = linkByMember.get((d.task, d.rightId))
      assert(
        a.isEmpty || b.isEmpty || a != b,
        s"conflict endpoints share a canonical entity: ${d.decisionId}"
      )
    }
  }

  test("one canonical link per member and task: unresolved mentions are preserved") {
    val keys = full.links.map(l => (l.task, l.memberId))
    assertEquals(keys.distinct.size, keys.size)
    val unresolvedEndpoints = full.decisions
      .filter(_.outcome == MatchOutcome.UNRESOLVED)
      .flatMap(d => Seq((d.task, d.leftId), (d.task, d.rightId)))
      .toSet
    val linked = keys.toSet
    assert(unresolvedEndpoints.subsetOf(linked), "an unresolved endpoint has no canonical link")
    // endpoints of every decision have links
    val all = full.decisions.flatMap(d => Seq((d.task, d.leftId), (d.task, d.rightId))).toSet
    assert(all.subsetOf(linked))
  }

  test(
    "every accepted pair ends in one cluster unless the clusterer refused it (and then it is counted)"
  ) {
    val byMember = full.links.map(l => (l.task, l.memberId) -> l.canonicalId).toMap
    val accepted = full.decisions.filter(_.outcome == MatchOutcome.ACCEPTED)
    val split = accepted.count(d => byMember((d.task, d.leftId)) != byMember((d.task, d.rightId)))
    val refused = full.counters.values
      .map(c => c.clusterMergesRefusedSize + c.clusterMergesRefusedCannotLink)
      .sum
    assertEquals(split.toLong, refused)
  }

  test("decisions are ordered deterministically and decision ids are unique") {
    val keys = full.decisions.map(d => (d.task.toString, d.leftId, d.rightId))
    assertEquals(keys, keys.sorted)
    assertEquals(full.decisions.map(_.decisionId).distinct.size, full.decisions.size)
  }

  test("input line order does not change decisions or links on conflict-free input") {
    val lines = queueText.linesIterator.filter(_.trim.nonEmpty).toVector
    def run(ls: Vector[String]) = {
      val t = ls.mkString("\n") + "\n"
      Resolver
        .run(ResolveInput(t, "review-queue.jsonl", "sha256:x", "2026-11-06T00:00:00Z", None))
        .fold(e => fail(e), identity)
    }
    val a = run(lines)
    val b = run(lines.reverse)
    assertEquals(a.decisions, b.decisions)
    assertEquals(a.links, b.links)
  }

  test(
    "replay is idempotent: two runs write byte-identical files; rerunning into the same directory is UNCHANGED"
  ) {
    val d1 = Files.createTempDirectory("er-out-1")
    val d2 = Files.createTempDirectory("er-out-2")
    val w1 = Outputs.write(full, d1).fold(e => fail(e), identity)
    val w2 = Outputs.write(resolve(), d2).fold(e => fail(e), identity)
    assertEquals(tree(d1), tree(d2))
    assertEquals(w1.status, WriteStatus.CREATED)
    val again = Outputs.write(full, d1).fold(e => fail(e), identity)
    assertEquals(again.status, WriteStatus.UNCHANGED)
    assertEquals(tree(d1), tree(d2))
    assertEquals(w1.manifestSha256, w2.manifestSha256)
  }

  test("an existing run directory with different content is never overwritten") {
    val d = Files.createTempDirectory("er-out-3")
    val w = Outputs.write(full, d).fold(e => fail(e), identity)
    val victim = w.runDir.resolve("manifest.json")
    Files.writeString(victim, "tampered")
    val again = Outputs.write(full, d)
    assert(again.isLeft)
    assertEquals(Files.readString(victim), "tampered")
  }

  test("P5-WO-29 F7: a failed write leaves no .tmp-<runId> directory") {
    val d = Files.createTempDirectory("er-out-7")
    // "zz" as a file and "zz/inner" under it cannot both be written: the write fails part-way
    val bad = full.copy(files = full.files ++ Map("zz" -> "a", "zz/inner" -> "b"))
    assert(Outputs.write(bad, d).isLeft)
    val leftovers = Files
      .list(d)
      .iterator()
      .asScala
      .map(_.getFileName.toString)
      .filter(_.startsWith(".tmp-"))
      .toVector
    assertEquals(leftovers, Vector.empty[String])
  }

  test("partition and file naming: task and outcome partitions, deterministic files") {
    val d = Files.createTempDirectory("er-out-4")
    val w = Outputs.write(full, d).fold(e => fail(e), identity)
    val files = tree(w.runDir).keySet
    for (
      t <- Seq("RESEARCHER_IDENTITY", "WORK");
      o <- Seq("ACCEPTED", "REJECTED", "UNRESOLVED", "CONFLICT")
    )
      assert(files.contains(s"decisions/task=$t/outcome=$o/decisions.jsonl"), s"$t $o")
    for (t <- Seq("RESEARCHER_IDENTITY", "WORK"))
      assert(files.contains(s"links/task=$t/canonical-links.jsonl"))
    assert(
      files.contains("manifest.json") && files.contains("review/resolution-review-queue.jsonl")
    )
    assert(w.runDir.getFileName.toString.startsWith("run-"))
  }

  test("written decisions and links round-trip through Contracts.read") {
    val d = Files.createTempDirectory("er-out-5")
    val w = Outputs.write(full, d).fold(e => fail(e), identity)
    val acc =
      w.runDir.resolve("decisions/task=RESEARCHER_IDENTITY/outcome=ACCEPTED/decisions.jsonl")
    val lines = Files.readAllLines(acc).asScala.toVector
    assertEquals(
      lines.size,
      full.decisions.count(x =>
        x.task == ResolutionTask.RESEARCHER_IDENTITY && x.outcome == MatchOutcome.ACCEPTED
      )
    )
    lines.foreach(l => assert(Contracts.read[ResolutionDecision](l).isRight, l))
    val links =
      Files.readAllLines(w.runDir.resolve("links/task=WORK/canonical-links.jsonl")).asScala.toVector
    links.foreach(l => assert(Contracts.read[CanonicalLink](l).isRight, l))
  }

  test("manifest records versions, hashes, counters, inputs and the UNCALIBRATED status") {
    val m = ujson.read(full.manifestJson)
    assertEquals(m("policyStatus")("RESEARCHER_IDENTITY").str, "UNCALIBRATED")
    assertEquals(m("idRulesVersion").str, "id-rules/2")
    assertEquals(m("featureVersion").str, "features/1")
    assert(m("policies")("WORK")("hash").str.startsWith("sha256:"))
    assertEquals(m("llm")("realModelMetrics").str, "NOT RUN")
    assertEquals(m("llm")("provider").str, "none")
    assert(m("counters")("WORK")("input").num > 0)
    assert(m("input")("sha256").str.startsWith("sha256:"))
    assertEquals(
      m("invariants")("WORK")("sumOfDispositions").num,
      m("counters")("WORK")("input").num
    )
    assertEquals(m("labelsRead").bool, false)
  }

  test("review queue holds every UNRESOLVED and CONFLICT decision and no label fields") {
    val ids = full.reviewItems.map(_.decisionId).toSet
    val must = full.decisions.filter(d =>
      d.outcome == MatchOutcome.UNRESOLVED || d.outcome == MatchOutcome.CONFLICT
    )
    must.foreach(d => assert(ids.contains(d.decisionId)))
    val json = full.reviewItems.map(_.json).map(ujson.read(_))
    json.foreach { j =>
      assertEquals(j("state").str, "UNREVIEWED")
      assertEquals(j("label").str, "")
      assertEquals(j("reviewer").str, "")
    }
  }

  test("with no adjudicator, no decision uses the LLM path") {
    assert(!full.decisions.exists(_.path == ResolutionPath.LLM_ADJUDICATED))
  }

  test("with a test double, only UNRESOLVED pairs are adjudicated, with versions on the decision") {
    val cfg = AdjudicationConfig(
      true,
      10000,
      120,
      6000,
      2000,
      "test-double/threshold-1",
      PromptV1.Version,
      "-"
    )
    val double = new ThresholdDouble(0.45, 0.4)
    val calls = new java.util.concurrent.atomic.AtomicInteger(0)
    val counting = new Adjudicator {
      def complete(prompt: String): Either[String, String] = {
        calls.incrementAndGet()
        double.complete(prompt)
      }
      override def describe: String = double.describe
    }
    val adj = new BoundedAdjudicator(cfg, counting, new InMemoryAdjudicationCache)
    val r = resolve(Some(adj))
    val llm = r.decisions.filter(_.path == ResolutionPath.LLM_ADJUDICATED)
    // R5-3: the test is not vacuous: the double was called and decided at least one pair
    assert(calls.get() > 0, "the adjudicator double was never called")
    assert(llm.nonEmpty, s"no pair was LLM-decided (double called ${calls.get()} times)")
    llm.foreach { d =>
      assertEquals(d.modelVersion, Some("test-double/threshold-1"))
      assertEquals(d.promptVersion, Some(PromptV1.Version))
      assert(Set(MatchOutcome.ACCEPTED, MatchOutcome.REJECTED).contains(d.outcome))
      assertEquals(summon[Validator[ResolutionDecision]].validate(d), Vector.empty[Violation])
    }
    // the set of pairs sent equals the baseline UNRESOLVED set (or less when abstained)
    val baseUnresolved =
      full.decisions.filter(_.outcome == MatchOutcome.UNRESOLVED).map(_.decisionId).toSet
    assert(llm.map(_.decisionId).toSet.subsetOf(baseUnresolved))
    // LLM never touched conflicts
    val baseConflicts =
      full.decisions.filter(_.outcome == MatchOutcome.CONFLICT).map(_.decisionId).toSet
    assertEquals(
      r.decisions.filter(_.outcome == MatchOutcome.CONFLICT).map(_.decisionId).toSet,
      baseConflicts
    )
    assertEquals(double.sawConflictPrompt, false)
  }

  test("bounded candidate expansion: pairs beyond the per-run bound are OVERFLOW and counted") {
    val text = queueText.linesIterator.filter(_.trim.nonEmpty).take(40).mkString("\n") + "\n"
    val r = Resolver
      .run(
        ResolveInput(
          text,
          "q",
          "sha256:x",
          "2026-11-06T00:00:00Z",
          None,
          overrideMaxPairs = Some(10)
        )
      )
      .fold(e => fail(e), identity)
    val c = r.counters.values.foldLeft(0L)(_ + _.overflow)
    assert(c > 0)
    r.counters.values.foreach(x =>
      assertEquals(
        x.accepted + x.rejected + x.unresolved + x.conflict + x.overflow + x.invalid,
        x.input
      )
    )
  }

  test("invalid input lines are counted as invalid and kept in the invalid list") {
    val text = "{broken\n" + queueText.linesIterator.take(3).mkString("\n") + "\n"
    val r = Resolver
      .run(ResolveInput(text, "q", "sha256:x", "2026-11-06T00:00:00Z", None))
      .fold(e => fail(e), identity)
    assertEquals(r.invalid.size, 1)
  }

  test("the CLI main resolves the committed sample queue end to end and is repeatable") {
    val out1 = Files.createTempDirectory("er-cli-1")
    val out2 = Files.createTempDirectory("er-cli-2")
    val args = (o: Path) => Array("--repo-root", root.toString, "--out-dir", o.toString)
    assertEquals(ResolveCli.exec(args(out1)), 0)
    assertEquals(ResolveCli.exec(args(out2)), 0)
    assertEquals(tree(out1), tree(out2))
    assertEquals(
      ResolveCli.exec(Array("--adjudicator", "provider:bedrock", "--out-dir", out1.toString)),
      2
    )
  }

  test("P5-WO-29 round 14 F1: a verdict whose decision cannot be built is recorded, not silent") {
    val d = full.decisions.head
    val recs = Vector.newBuilder[(String, Seq[(String, ujson.Value)])]
    val record = (k: String, extra: Seq[(String, ujson.Value)]) => { recs += ((k, extra)); () }
    // a built decision is adopted and nothing is recorded
    val ok = d.copy(outcome = MatchOutcome.ACCEPTED)
    assertEquals(Resolver.adoptVerdict(Right(ok), d, "accept", record), ok)
    assertEquals(recs.result(), Vector.empty)
    // a failed build keeps the pair UNRESOLVED and records DECISION_BUILD_FAILED with its violations
    val bad = Vector(Violation(ViolationCode.MISSING_FIELD, "modelVersion", "is required"))
    assertEquals(Resolver.adoptVerdict(Left(bad), d, "accept", record), d)
    val got = recs.result()
    assertEquals(got.map(_._1), Vector("DECISION_BUILD_FAILED"))
    val fields: Map[String, ujson.Value] = got.head._2.toMap
    assertEquals(fields.get("verdict"), Some(ujson.Str("accept")))
    assert(fields("detail").str.contains("is required"))
  }

  test(
    "P5-WO-29 round 14 F2 and round 15 F6: a run-level DUPLICATE_PAIR is counted in the manifest"
  ) {
    // a caller-supplied intake that repeats one endpoint pair under two pair ids: the run itself
    // refuses the second as DUPLICATE_PAIR (the intake reader would have dropped it first)
    val pairs = Vector(
      InputPair(1, "p1", ResolutionTask.RESEARCHER_IDENTITY, l1, r1),
      InputPair(2, "p2", ResolutionTask.RESEARCHER_IDENTITY, l1, r1)
    )
    val out = Resolver
      .run(
        ResolveInput(
          "",
          "fixtures/in.jsonl",
          "sha256:" + "b" * 64,
          "2026-11-06T00:00:00Z",
          None,
          intake = Some(IntakeResult(pairs, Vector.empty))
        )
      )
      .fold(e => fail(e), identity)
    val manifest = ujson.read(out.files("manifest.json"))
    val intake = manifest("intake")
    assertEquals(intake("runFailuresByReason")("DUPLICATE_PAIR").num.toInt, 1)
    assertEquals(
      intake("invalidRecordsIncludingRunFailures").num.toInt,
      intake("invalidRecords").num.toInt + 1
    )
    assert(out.invalid.exists(_.reason == "DUPLICATE_PAIR"))
  }
}
