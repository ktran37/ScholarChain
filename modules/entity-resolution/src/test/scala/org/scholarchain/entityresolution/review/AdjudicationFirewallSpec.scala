package org.scholarchain.entityresolution.review

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, Paths}

import scala.jdk.CollectionConverters.*

import org.scholarchain.core.{Hashing, ResolutionTask}
import org.scholarchain.entityresolution.adjudicate.*
import org.scholarchain.entityresolution.ids.{IdComparison, IdVerdict}
import org.scholarchain.entityresolution.run.*

/** P13B-ER1: the production adjudication firewall (items (a)-(d)).
  *
  * Reads the frozen `/7` manifest and the review queue only to recompute the bundled artifact and
  * to find the endpoints of gold pairs; it reads no label file, runs no held-out evaluation,
  * computes no metric and prints no pair, label or text.
  *
  * Data used (P13B-ER1-REPAIR-01, review round 9 finding R9-04):
  *   - REAL queue side data of one HELD_OUT and one CALIBRATION gold pair (the `(a)` gate tests:
  *     the sides of their review-queue lines, which hold no label). It is never printed and never
  *     sent to a provider: the only adjudicator they meet is a `ScriptedDouble` that the test
  *     requires to get 0 calls.
  *   - The REAL committed Phase 4 sample export `src/test/resources/phase4-sample` (real
  *     DBLP/OpenAlex/Crossref samples, no label; see its `SOURCE.txt`) in the `(d)` Phase 4 run,
  *     with no adjudicator.
  *   - SYNTHETIC fixtures written by the test author for every other resolver run (`(d)` queue runs
  *     and the firewalled in-memory run).
  */
class AdjudicationFirewallSpec extends munit.FunSuite {

  private lazy val root: Path =
    ReviewCli.findRepoRoot(Paths.get(".")).getOrElse(sys.error("build.sbt not found"))
  private def bytesAt(rel: String): Array[Byte] = Files.readAllBytes(root.resolve(rel))
  private val QueuePath = "modules/entity-resolution/review-queue/review-queue.jsonl"

  private lazy val manifestBytes = bytesAt(FirewallArtifact.SplitManifestPath)
  private lazy val queueBytes = bytesAt(QueuePath)
  private lazy val bundled: Array[Byte] =
    AdjudicationFirewall.resourceBytes.fold(e => fail(e), identity)
  private lazy val bundledText = new String(bundled, StandardCharsets.UTF_8)
  private lazy val artifact = ujson.read(bundledText)

  /** A fresh mutable copy of the bundled artifact. */
  private def artifactObj(): ujson.Obj = ujson.read(bundledText) match {
    case o: ujson.Obj => o
    case _            => fail("the artifact is not a JSON object")
  }
  private lazy val fw: AdjudicationFirewall =
    AdjudicationFirewall.load().fold(e => fail(e), identity)

  private def idsOf(p: Split): Vector[String] =
    artifact("pairs").arr.toVector.filter(_("partition").str == p.toString).map(_("pairId").str)
  private lazy val heldId = idsOf(Split.HELD_OUT).head
  private lazy val calId = idsOf(Split.CALIBRATION).head
  private val unknownId = "pair-" + "0" * 32

  /** The raw queue line of one gold pair (sides only are used; the queue holds no label). */
  private def queueLine(pairId: String): String =
    new String(queueBytes, StandardCharsets.UTF_8).linesIterator
      .find(l => l.trim.nonEmpty && ujson.read(l)("pairId").str == pairId)
      .getOrElse(fail("pair not in the queue"))

  private def intakeOf(line: String): InputPair = {
    val r = Intake.readQueue(line + "\n")
    assertEquals(r.invalid.map(_.reason), Vector.empty[String])
    r.pairs match {
      case Vector(p) => p
      case other     => fail(s"expected one pair, got ${other.size}")
    }
  }

  private val noConflict = IdComparison(IdVerdict.NONE, Vector.empty, Vector.empty, Vector.empty)
  private val cfg = ResolveEntry.adjudicationConfig(Vector.empty, "test-double/firewall")

  // ---- (b) the artifact ------------------------------------------------------------------------

  test("(b) the bundled artifact is recomputed from the frozen manifest; both sha256 are pinned") {
    assertEquals(FirewallArtifact.sha256(manifestBytes), FirewallArtifact.FrozenManifestFileSha256)
    val derived = FirewallArtifact.derive(manifestBytes, queueBytes).fold(e => fail(e), identity)
    assertEquals(derived, bundledText)
    assertEquals(FirewallArtifact.derive(manifestBytes, queueBytes), Right(derived))
    assertEquals(FirewallArtifact.sha256(bundled), AdjudicationFirewall.PinnedArtifactSha256)
    // the class-path resource is the repository file
    assertEquals(
      FirewallArtifact.sha256(bytesAt(FirewallArtifact.RepositoryPath)),
      FirewallArtifact.sha256(bundled)
    )
    assert(FirewallArtifact.contentIntact(artifact))
    assertEquals(artifact("splitVersion").str, "entity-work-grouped-split/7")
    assertEquals(artifact("seed").str, "scholarchain-er-split-seed/v2")
    assertEquals(artifact("splitStatus").str, "FROZEN")
  }

  test("(b) the approval record named by the artifact is the one the split was frozen with") {
    val rec = artifact("splitManifest")("approvalRecordPath").str
    assertEquals(rec, "docs/agent-runs/phase-13b/human-gate-er-split-v7.md")
    assertEquals(
      FirewallArtifact.sha256(bytesAt(rec)),
      artifact("splitManifest")("approvalRecordSha256").str
    )
  }

  test("(b) the artifact holds pair IDs, endpoint keys and partitions only: no label field") {
    val rows = artifact("pairs").arr.toVector
    assert(rows.forall(_.obj.keySet.toSet == Set("pairId", "endpointKey", "partition")))
    def keys(v: ujson.Value): Vector[String] = v match {
      case o: ujson.Obj => o.value.toVector.flatMap((k, x) => k +: keys(x))
      case a: ujson.Arr => a.value.toVector.flatMap(keys)
      case _            => Vector.empty
    }
    def strings(v: ujson.Value): Vector[String] = v match {
      case o: ujson.Obj => o.value.values.toVector.flatMap(strings)
      case a: ujson.Arr => a.value.toVector.flatMap(strings)
      case ujson.Str(s) => Vector(s)
      case _            => Vector.empty
    }
    val forbiddenKey = "(?i).*(label|stratum|feature|component|groupkey|source|side|name|title).*".r
    assertEquals(keys(artifact).filter(forbiddenKey.matches).distinct, Vector.empty[String])
    assert(!bundledText.contains("MATCH"), "a label value appears in the artifact")
    assert(!bundledText.contains("UNSURE"), "a label value appears in the artifact")
    assertEquals(
      strings(artifact).filter(s => Set("MATCH", "NON_MATCH", "UNSURE").contains(s)),
      Vector.empty[String]
    )
    // counts and partitions equal the frozen manifest's (assignment pair IDs and splits only)
    val m = ujson.read(manifestBytes)
    assertEquals(fw.pairCount, m("labelledPairs").num.toInt)
    assertEquals(fw.heldOutCount, m("heldOutPairs").num.toInt)
    assertEquals(fw.calibrationCount, m("calibrationPairs").num.toInt)
    val manifestSplit = m("assignments").arr.map(r => r("pairId").str -> r("split").str).toMap
    val artifactSplit = rows.map(r => r("pairId").str -> r("partition").str).toMap
    assert(manifestSplit == artifactSplit, "the partitions differ from the frozen manifest")
    assertEquals(rows.map(_("endpointKey").str).distinct.size, rows.size)
  }

  test("(b) derivation refuses a manifest that is not the frozen file, and a different queue") {
    val other = manifestBytes.clone()
    other(other.length - 2) = ' '.toByte
    assert(FirewallArtifact.derive(other, queueBytes).left.exists(_.contains("not the frozen")))
    val q2 =
      (new String(queueBytes, StandardCharsets.UTF_8) + "\n").getBytes(StandardCharsets.UTF_8)
    assert(FirewallArtifact.derive(manifestBytes, q2).left.exists(_.contains("queueSha256")))
  }

  // ---- (a) the production firewall -------------------------------------------------------------

  test("(a) load verifies the pinned artifact; it is not synthetic and names its sha256") {
    assert(!fw.synthetic)
    assertEquals(fw.artifactSha256, AdjudicationFirewall.PinnedArtifactSha256)
    assert(fw.descriptor.contains(AdjudicationFirewall.PinnedArtifactSha256), fw.descriptor)
    assert(!fw.descriptor.contains("TEST-ONLY"))
    assertEquals(fw.splitVersion, "entity-work-grouped-split/7")
    assertEquals(fw.splitManifestSha256, artifact("splitManifest")("manifestSha256").str)
  }

  test(
    "(a) a HELD_OUT pair is refused with counts only; CALIBRATION and unknown pairs are admitted"
  ) {
    assertEquals(fw.admit(Seq(calId, unknownId, calId)), Right(Vector(calId, unknownId)))
    val r = fw.admit(Seq(calId, heldId, unknownId))
    assert(r.isLeft)
    val msg = r.left.toOption.get
    assert(msg.contains("1 of 3 pair(s) are HELD_OUT"), msg)
    assert(!msg.contains(heldId), "the refusal names a pair")
    assert(fw.admit(Seq(calId, null)).isLeft)
    assert(fw.admit(null).isLeft)
  }

  test(
    "(a) a gold HELD_OUT pair under another pair ID, orientation or reference spelling is refused"
  ) {
    val line = queueLine(heldId)
    val p = intakeOf(line)
    assert(fw.refuses(p.task, p.left.id, p.right.id))
    assert(fw.refuses(p.task, p.right.id, p.left.id))
    assert(
      !fw.refuses(p.task, p.left.id, "am-v1:" + "7" * 32),
      "one shared endpoint is not the pair"
    )
    val renamed = FirewallQuery("pair-renamed-by-a-caller", p.task, p.right.id, p.left.id)
    assert(fw.admitPairs(Seq(renamed)).left.exists(_.contains("1 of 1")))
    // the same source records with padded record IDs: other references, so rule 1 (the gold pair ID
    // recomputed from the references) misses it; the endpoint key (rule 2) catches it
    val o = ujson.read(line)
    o("pairId") = "pair-variant"
    o("sideA")("sourceRecordId") = "  " + o("sideA")("sourceRecordId").str + " "
    val v = intakeOf(ujson.write(o))
    assert(v.left.ref != p.left.ref || v.right.ref != p.right.ref)
    val task = Task.valueOf(o("task").str)
    val refs = Vector(v.left.ref, v.right.ref).sorted
    assert(fw.admit(Seq(ReviewPair.idOf(task, refs(0), refs(1)))).isRight)
    assert(fw.refuses(v.task, v.left.id, v.right.id))
    // a CALIBRATION pair's endpoints are admitted
    val c = intakeOf(queueLine(calId))
    assert(!fw.refuses(c.task, c.left.id, c.right.id))
    assert(fw.admitPairs(Seq(FirewallQuery(calId, c.task, c.left.id, c.right.id))).isRight)
  }

  test(
    "(a) a firewalled adjudicator never prompts, reads the cache for, or calls on a HELD_OUT pair"
  ) {
    val p = intakeOf(queueLine(heldId))
    val d = new ScriptedDouble(Left("must not be called"))
    val cache = new AdjudicationCache {
      def get(key: String): Option[AdjudicationVerdict] =
        fail("the cache was read for a HELD_OUT pair")
      def put(key: String, v: AdjudicationVerdict): Unit =
        fail("the cache was written for a HELD_OUT pair")
    }
    val a = BoundedAdjudicator.firewalled(cfg, d, cache, fw)
    val cand =
      AdjudicationCandidate(p.task, p.right.id, p.left.id, Map.empty, Map.empty, Vector("x"), 0.5)
    assertEquals(a.adjudicate(cand, noConflict), AdjudicationOutcome.Skipped("HELD_OUT_FIREWALL"))
    assertEquals(d.calls, 0)
    assert(a.firewalled)
    assert(a.describe.endsWith("+firewall=" + fw.descriptor), a.describe)
    assertEquals(a.counts.get("HELD_OUT_FIREWALL"), Some(1L))
    // a gate that throws refuses (fail closed)
    val broken = new AdjudicationGate {
      def refuses(t: ResolutionTask, l: String, r: String): Boolean = sys.error("boom")
      def descriptor: String = "broken"
    }
    val b = BoundedAdjudicator.firewalled(cfg, d, new InMemoryAdjudicationCache, broken)
    assertEquals(b.adjudicate(cand, noConflict), AdjudicationOutcome.Skipped("HELD_OUT_FIREWALL"))
    assertEquals(d.calls, 0)
    // without a gate nothing changes
    assertEquals(new BoundedAdjudicator(cfg, d, new InMemoryAdjudicationCache).describe, d.describe)
  }

  test("(a) a tampered artifact is refused, also when its content hash is recomputed") {
    val o = artifactObj()
    val row = o("pairs").arr.find(_("partition").str == "HELD_OUT").get
    row("partition") = "CALIBRATION"
    val c = o("counts")
    c("CALIBRATION") = c("CALIBRATION").num + 1
    c("HELD_OUT") = c("HELD_OUT").num - 1
    val plain = ujson.write(o, indent = 2) + "\n"
    assert(FirewallArtifact.parse(plain).left.exists(_.contains("contentSha256")))
    assert(AdjudicationFirewall.fromBytes(plain.getBytes(StandardCharsets.UTF_8)).isLeft)
    val rehashed = FirewallArtifact.render(o)
    assert(FirewallArtifact.parse(rehashed).isRight)
    val r = AdjudicationFirewall.fromBytes(rehashed.getBytes(StandardCharsets.UTF_8))
    assert(r.left.exists(_.contains("pinned")), r.toString)
    // a row with an extra field is refused even with a valid content hash
    val o2 = artifactObj()
    o2("pairs").arr.head.obj("note") = "x"
    assert(
      FirewallArtifact.parse(FirewallArtifact.render(o2)).left.exists(_.contains("other fields"))
    )
    assert(AdjudicationFirewall.fromBytes(null).isLeft)
  }

  // ---- (c) the synthetic constructor -----------------------------------------------------------

  private def fakeId(n: Int) = "pair-" + Hashing.hash32("firewall-spec/fixture", n.toString)
  private def fakeKey(n: Int) = "ek-v1:" + Hashing.hash32("firewall-spec/key", n.toString)

  test("(c) the synthetic constructor refuses the real inputs") {
    assert(AdjudicationFirewall.syntheticFromText(bundledText).left.exists(_.contains("bundled")))
    val manifestText = new String(manifestBytes, StandardCharsets.UTF_8)
    assert(
      AdjudicationFirewall
        .syntheticFromText(manifestText)
        .left
        .exists(_.contains("frozen split manifest"))
    )
    // the real artifact relabelled as synthetic, re-hashed: it still names the frozen manifest
    val o = artifactObj()
    o("splitStatus") = AdjudicationFirewall.SyntheticStatus
    assert(AdjudicationFirewall.syntheticFromText(FirewallArtifact.render(o)).isLeft)
    // a real pair ID or a real endpoint key cannot be relabelled
    val realKey = artifact("pairs").arr.head("endpointKey").str
    assert(
      AdjudicationFirewall
        .synthetic(Seq(FirewallEntry(heldId, fakeKey(1), Split.CALIBRATION)))
        .left
        .exists(_.contains("real gold pair"))
    )
    assert(
      AdjudicationFirewall
        .synthetic(Seq(FirewallEntry(fakeId(1), realKey, Split.CALIBRATION)))
        .left
        .exists(_.contains("real gold pair"))
    )
    assert(AdjudicationFirewall.syntheticFromText(null).isLeft)
  }

  test("(c) a synthetic firewall is marked TEST-ONLY and applies the same rules") {
    val s = AdjudicationFirewall
      .synthetic(
        Seq(
          FirewallEntry(fakeId(1), fakeKey(1), Split.HELD_OUT),
          FirewallEntry(fakeId(2), fakeKey(2), Split.CALIBRATION)
        )
      )
      .fold(e => fail(e), identity)
    assert(s.synthetic)
    assert(s.descriptor.contains("TEST-ONLY"), s.descriptor)
    assertEquals((s.pairCount, s.heldOutCount), (2, 1))
    assert(s.admit(Seq(fakeId(1))).isLeft)
    assertEquals(s.admit(Seq(fakeId(2), heldId)), Right(Vector(fakeId(2), heldId)))
  }

  // ---- (d) the in-memory resolver entry (SYNTHETIC fixtures) ------------------------------------

  private def mention(rec: String, pos: Int, name: String, doi: String, venue: String, year: Int) =
    s"""{"ref":"DBLP:$rec#$pos","source":"DBLP","sourcePath":"fixture","sourceRecordId":"$rec","locator":"line 1","position":$pos,"ordinal":${pos - 1},"rawName":"$name","rawOrcid":null,"orcid":null,"sourceAuthorId":null,"affiliations":[],"work":{"workKey":"doi:$doi","doi":"$doi","title":"Synthetic $rec","year":$year,"venue":"$venue","authorCount":3},"coauthors":[]}"""

  private def line(id: String, a: String, b: String) =
    s"""{"schemaVersion":"review-queue-v1","pairId":"$id","task":"RESEARCHER_IDENTITY","sideA":$a,"sideB":$b}"""

  /** SYNTHETIC queue text (fixture values written by the test author). */
  private val syntheticQueue: String = Vector(
    line(
      "pair-fx-1",
      mention("conf/fx/A1", 1, "Alice Example", "10.9999/fx.1", "Venue A", 2020),
      mention("conf/fx/B1", 2, "A. Example", "10.9999/fx.2", "Venue B", 2015)
    ),
    line(
      "pair-fx-2",
      mention("conf/fx/C1", 1, "Bob Sample", "10.9999/fx.3", "Venue C", 2018),
      mention("conf/fx/D1", 1, "Bob Sample", "10.9999/fx.4", "Venue C", 2019)
    ),
    line(
      "pair-fx-3",
      mention("conf/fx/E1", 2, "Carol Fixture", "10.9999/fx.5", "Venue D", 2010),
      mention("conf/fx/F1", 3, "C. Fixture", "10.9999/fx.6", "Venue E", 2021)
    )
  ).mkString("", "\n", "\n")

  private def walk(dir: Path): Map[String, Array[Byte]] =
    Files
      .walk(dir)
      .iterator()
      .asScala
      .filter(Files.isRegularFile(_))
      .map(p => dir.relativize(p).toString.replace('\\', '/') -> Files.readAllBytes(p))
      .toMap

  private def sameAsFiles(run: InMemoryRun, runDir: Path): Unit = {
    val onDisk = walk(runDir)
    assertEquals(run.files.map(_.path).toSet, onDisk.keySet)
    run.files.foreach { f =>
      assert(java.util.Arrays.equals(f.bytes, onDisk(f.path)), s"bytes differ: ${f.path}")
    }
    assertEquals(
      run.manifestSha256,
      Hashing.textHash(new String(onDisk("manifest.json"), StandardCharsets.UTF_8))
    )
  }

  test("(d) the in-memory queue run returns the bytes the file-based CLI writes") {
    val tmp = Files.createTempDirectory("er-firewall-inmem")
    Files.writeString(tmp.resolve("q.jsonl"), syntheticQueue, StandardCharsets.UTF_8)
    val out = tmp.resolve("out")
    val code = ResolveCli.exec(
      Array("--repo-root", tmp.toString, "--queue", "q.jsonl", "--out-dir", out.toString)
    )
    assertEquals(code, 0)
    val run = ResolveEntry
      .runInMemory(ResolveSource.Queue(syntheticQueue, "q.jsonl"), ResolveCli.DefaultDecidedAt)
      .fold(e => fail(e), identity)
    sameAsFiles(run, out.resolve(run.runId))
    assert(run.files.exists(_.path == "manifest.json"))
    assertEquals(run.files.map(_.path), run.files.map(_.path).sorted)
  }

  test("(d) the in-memory Phase 4 run returns the bytes the file-based CLI writes") {
    val res = root.resolve("modules/entity-resolution/src/test/resources/phase4-sample")
    val w = res.resolve("selected-works.jsonl")
    val c = res.resolve("match-candidates.jsonl")
    val pc = res.resolve("pair-candidates.jsonl")
    val out = Files.createTempDirectory("er-firewall-p4").resolve("out")
    val code = ResolveCli.exec(
      Array(
        "--repo-root",
        root.toString,
        "--phase4-works",
        w.toString,
        "--phase4-match-candidates",
        c.toString,
        "--phase4-pair-candidates",
        pc.toString,
        "--phase4-include-coauthor-pairs",
        "--out-dir",
        out.toString
      )
    )
    assertEquals(code, 0)
    def t(p: Path) = Files.readString(p, StandardCharsets.UTF_8)
    val run = ResolveEntry
      .runInMemory(
        ResolveSource
          .Phase4(t(w), t(c), Some(t(pc)), includeCoauthorPairs = true, s"phase4:$w;$c;$pc"),
        ResolveCli.DefaultDecidedAt
      )
      .fold(e => fail(e), identity)
    sameAsFiles(run, out.resolve(run.runId))
  }

  test("(d) the in-memory entry refuses an adjudicator without the firewall, and a bad decidedAt") {
    val src = ResolveSource.Queue(syntheticQueue, "q.jsonl")
    val plain = new BoundedAdjudicator(cfg, new AbstainDouble, new InMemoryAdjudicationCache)
    assertEquals(
      ResolveEntry
        .runInMemory(src, ResolveCli.DefaultDecidedAt, Some(plain), llmPolicyOverride = true),
      Left(ResolveEntry.UnfirewalledRefusal)
    )
    val gated =
      BoundedAdjudicator.firewalled(cfg, new AbstainDouble, new InMemoryAdjudicationCache, fw)
    assert(
      ResolveEntry
        .runInMemory(src, ResolveCli.DefaultDecidedAt, Some(gated))
        .left
        .exists(_.contains("llm.enabled=false"))
    )
    assert(ResolveEntry.runInMemory(src, "yesterday").isLeft)
    assert(ResolveEntry.runInMemory(null, ResolveCli.DefaultDecidedAt).isLeft)
  }

  test("(d) a firewalled in-memory run skips the HELD_OUT pairs before any provider call") {
    val src = ResolveSource.Queue(syntheticQueue, "q.jsonl")
    val pairs = Intake.readQueue(syntheticQueue).pairs
    assertEquals(pairs.size, 3)
    val keys = pairs.map(p => FirewallArtifact.endpointKey(p.task, p.left.id, p.right.id))
    def counting = new ScriptedDouble(Left("LLM_UNAVAILABLE: fixture"))
    // baseline: a synthetic firewall that holds none of these pairs; the provider is consulted
    val open = AdjudicationFirewall
      .synthetic(Seq(FirewallEntry(fakeId(9), fakeKey(9), Split.HELD_OUT)))
      .fold(e => fail(e), identity)
    val d0 = counting
    val a0 = BoundedAdjudicator.firewalled(cfg, d0, new InMemoryAdjudicationCache, open)
    val base = ResolveEntry
      .runInMemory(src, ResolveCli.DefaultDecidedAt, Some(a0), llmPolicyOverride = true)
      .fold(e => fail(e), identity)
    assert(d0.calls > 0, "no synthetic pair reached the adjudication stage (vacuous test)")
    // every synthetic pair HELD_OUT: the same run never calls the provider
    val held = AdjudicationFirewall
      .synthetic(keys.zipWithIndex.map((k, i) => FirewallEntry(fakeId(100 + i), k, Split.HELD_OUT)))
      .fold(e => fail(e), identity)
    val d1 = counting
    val a1 = BoundedAdjudicator.firewalled(cfg, d1, new InMemoryAdjudicationCache, held)
    val run = ResolveEntry
      .runInMemory(src, ResolveCli.DefaultDecidedAt, Some(a1), llmPolicyOverride = true)
      .fold(e => fail(e), identity)
    assertEquals(d1.calls, 0)
    val m = ujson.read(run.output.manifestJson)
    assertEquals(m("llm")("counts")("HELD_OUT_FIREWALL").num.toInt, d0.calls)
    assert(m("llm")("provider").str.contains("TEST-ONLY"), m("llm")("provider").str)
    val adj = run.files.find(_.path == "adjudication/adjudications.jsonl").get
    val codes = new String(adj.bytes, StandardCharsets.UTF_8).linesIterator
      .filter(_.nonEmpty)
      .map(l => ujson.read(l)("code").str)
      .toVector
    assertEquals(codes.count(_ == "HELD_OUT_FIREWALL"), d0.calls)
    assertNotEquals(run.runId, base.runId)
  }
}
