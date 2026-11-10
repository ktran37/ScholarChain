package org.scholarchain.entityresolution

import scala.jdk.CollectionConverters.*

import org.scholarchain.core.*
import org.scholarchain.entityresolution.model.*
import org.scholarchain.entityresolution.run.*

/** F4. The fixture under `src/test/resources/phase4-sample` is the full JSON-lines export of a real
  * local Phase 4 run over the committed samples (see its SOURCE.txt). No Hadoop class is used.
  */
class Phase4IntakeSpec extends munit.FunSuite {

  private def res(name: String): Vector[String] = {
    val in = getClass.getClassLoader.getResourceAsStream("phase4-sample/" + name)
    assert(in != null, name)
    try new String(in.readAllBytes(), "UTF-8").linesIterator.toVector
    finally in.close()
  }
  private lazy val works = res("selected-works.jsonl")
  private lazy val cands = res("match-candidates.jsonl")
  private lazy val pairs = res("pair-candidates.jsonl")
  private lazy val r = Phase4Intake.build(works, cands, pairs)

  /** Line counts of the committed fixture, derived (not hard-coded): non-blank lines per file. */
  private lazy val nCands = cands.count(_.trim.nonEmpty)
  private lazy val nPairs = pairs.count(_.trim.nonEmpty)

  test("every Phase 4 match candidate is accounted for: a pair, or an invalid line with a reason") {
    assertEquals(r.counters("matchCandidatesRead"), nCands.toLong)
    assertEquals(r.pairs.size + r.invalid.size, nCands)
    // the split of the fixture's candidates (measured on the committed export: 82 pairs; 44 duplicates
    // of one endpoint pair found by several block types, 5 invalid mentions, 2 invalid works)
    assertEquals(r.pairs.size, 82)
    assertEquals(
      r.invalid.groupBy(_.reason).view.mapValues(_.size).toMap,
      Map("DUPLICATE_PAIR" -> 44, "INVALID_MENTION" -> 5, "INVALID_WORK" -> 2)
    )
    assertEquals(r.invalid.map(_.file).toSet, Set(Phase4Intake.CandidatesFile))
    // the synthetic ORCID source records have ids (`orcid:<iD>/work/<n>`) that are not valid
    // source-qualified work ids: refused and counted, never guessed
    r.invalid
      .filter(_.reason.startsWith("INVALID_"))
      .foreach(i => assert(i.detail.startsWith("'orcid:"), i.detail))
    // the same endpoint pair found by several block types is kept once (smallest candidate id)
    assert(r.pairs.forall(_.pairId.startsWith("mc-v1:")))
    assertEquals(r.pairs.map(_.pairId), r.pairs.map(_.pairId).distinct)
  }

  test("mention views are source-qualified, one-based positions, with Phase 4 facts") {
    val ms = r.pairs
      .filter(_.task == ResolutionTask.RESEARCHER_IDENTITY)
      .flatMap(p => Vector(p.left, p.right))
      .collect { case m: MentionView => m }
    assert(ms.nonEmpty)
    ms.foreach { m =>
      assertEquals(m.position, m.ordinal + 1)
      assertEquals(AuthorPosition.toOrdinal(m.position), Right(m.ordinal))
      assert(m.id.startsWith("am-v1:"))
      assert(m.authorCount.exists(_ >= 1))
    }
    // an OpenAlex mention carries its OpenAlex author id as a researcher identifier
    val oa = ms.filter(_.source == SourceType.OPENALEX)
    assert(oa.exists(_.ids.canonicals(IdentifierKind.OPENALEX_AUTHOR).nonEmpty))
  }

  test("WORK views: an OpenAlex record's own ID is its OpenAlex work ID") {
    val ws = r.pairs
      .filter(_.task == ResolutionTask.WORK)
      .flatMap(p => Vector(p.left, p.right))
      .collect { case w: WorkView => w }
    val oa = ws.filter(_.source == SourceType.OPENALEX)
    assert(oa.nonEmpty)
    oa.foreach(w =>
      assertEquals(w.ids.canonicals(IdentifierKind.OPENALEX_WORK), Set(w.sourceRecordId))
    )
    assert(
      ws.filter(_.source != SourceType.OPENALEX)
        .forall(_.ids.canonicals(IdentifierKind.OPENALEX_WORK).isEmpty)
    )
  }

  test("an arXiv id on a Phase 4 work reaches the WORK view") {
    val first = cands.map(ujson.read(_)).find(_("kind").str == "WORK").get
    val wid = first("leftId").str
    val i = works.indexWhere(_.contains("\"workId\":\"" + wid + "\""))
    assert(i >= 0)
    val mutated =
      works.updated(i, works(i).replace("\"arxivId\":null", "\"arxivId\":\"2101.00001\""))
    val rr = Phase4Intake.build(mutated, cands, Seq.empty)
    val w = rr.pairs
      .flatMap(p => Vector(p.left, p.right))
      .collect { case w: WorkView => w }
      .find(_.ids.canonicals(IdentifierKind.ARXIV).nonEmpty)
    assert(w.isDefined, "no WorkView carries the arXiv id")
    assertEquals(w.get.ids.canonicals(IdentifierKind.ARXIV), Set("2101.00001"))
  }

  test("the resolver runs on the Phase 4 pairs: invariant holds, join key is the candidate id") {
    val out = Resolver
      .run(
        ResolveInput(
          "",
          "phase4:fixture",
          "sha256:fixture",
          "2026-11-06T00:00:00Z",
          None,
          intake = Some(r.asIntake)
        )
      )
      .fold(e => fail(e), identity)
    out.counters.values.foreach(c =>
      assertEquals(
        c.accepted + c.rejected + c.unresolved + c.conflict + c.overflow + c.invalid,
        c.input
      )
    )
    assertEquals(
      out.counters.values.map(_.input).sum,
      nCands.toLong
    ) // pairs + invalid, none dropped
    out.decisions.foreach { d =>
      assert(d.provenance.sourceRecordId.startsWith("mc-v1:"), d.provenance.sourceRecordId)
      assertEquals(summon[Validator[ResolutionDecision]].validate(d), Vector.empty[Violation])
    }
    val again = Resolver
      .run(
        ResolveInput(
          "",
          "phase4:fixture",
          "sha256:fixture",
          "2026-11-06T00:00:00Z",
          None,
          intake = Some(r.asIntake)
        )
      )
      .fold(e => fail(e), identity)
    assertEquals(again.files, out.files)
  }

  test("coauthor pair candidates (v2) are validated against the mentions and kept apart") {
    assertEquals(r.counters("coauthorPairsRead"), nPairs.toLong) // the full export
    assertEquals(r.coauthorPairs.size, nPairs)
    // distinct positions of one source record: the resolver's RI-D1 control rejects them
    val out = Resolver
      .run(
        ResolveInput(
          "",
          "phase4:fixture",
          "sha256:fixture",
          "2026-11-06T00:00:00Z",
          None,
          intake = Some(r.asIntakeWithCoauthorPairs)
        )
      )
      .fold(e => fail(e), identity)
    val ctrl = out.decisions.filter(_.provenance.sourceRecordId.startsWith("cp-"))
    // round 15 F1: a coauthor pair whose endpoint content conflicts with an earlier line is refused
    // as CONFLICTING_ENDPOINT before the duplicate rule (it is not dropped silently): every coauthor
    // pair is either a decision or a named refusal
    val refusedCp = r.asIntakeWithCoauthorPairs.invalid.filter(_.pairId.exists(_.startsWith("cp-")))
    assertEquals(ctrl.size + refusedCp.size, nPairs)
    assert(
      refusedCp.forall(i => i.reason == "CONFLICTING_ENDPOINT" || i.reason == "DUPLICATE_PAIR")
    )
    // two coauthors are never merged: RI-D1 rejects, or different identifiers conflict
    assert(
      ctrl.forall(d => d.outcome == MatchOutcome.REJECTED || d.outcome == MatchOutcome.CONFLICT)
    )
    assert(ctrl.count(d => d.rulesFired.contains("RI-D1")) > 0)
  }

  test("a v1 coauthor pair, a wrong position and an unknown mention are refused, not guessed") {
    val v1 = pairs.head.replace("coauthor-pair-candidate-v2", "coauthor-pair-candidate-v1")
    val a = Phase4Intake.build(works, Seq.empty, Seq(v1))
    assertEquals(a.invalid.map(_.reason), Vector("COAUTHOR_PAIR_INVALID"))
    val p = ujson.read(pairs.head)
    // swap the two positions: still distinct, but no longer the mentions' positions
    val (pa, pb) = (p("authorPositionA").num.toInt, p("authorPositionB").num.toInt)
    p("authorPositionA") = pb
    p("authorPositionB") = pa
    val b = Phase4Intake.build(works, Seq.empty, Seq(ujson.write(p)))
    assertEquals(b.invalid.map(_.reason), Vector("POSITION_MISMATCH"))
    val c = Phase4Intake.build(works.take(1), cands.take(5), Seq.empty)
    assert(c.invalid.nonEmpty && c.invalid.forall(i => i.reason.startsWith("UNKNOWN_")))
  }

  test("the works export with colliding mention ids is refused as ambiguous") {
    val i =
      works.indexWhere(l => l.contains("\"source\":\"crossref\"") && l.contains("\"authors\":[{"))
    assert(i >= 0)
    val twin = works(i)
      .replace("\"source\":\"crossref\"", "\"source\":\"dblp\"")
      .replace("\"sourceDataset\":\"crossref\"", "\"sourceDataset\":\"dblp\"")
    val rr = Phase4Intake.build(works :+ twin, cands, Seq.empty)
    assert(rr.invalid.exists(_.reason.startsWith("AMBIGUOUS_")), rr.invalid.map(_.reason).toString)
  }

  test("tab-prefixed lines (hadoop fs -text) and garbage lines are handled") {
    val withKey = works.map("someKey\t" + _)
    val a = Phase4Intake.build(withKey, cands.take(3), Seq.empty)
    assertEquals(a.counters("workRecordsRead"), works.size.toLong)
    val b = Phase4Intake.build(works :+ "not json", cands :+ "{\"x\":1}", Seq.empty)
    assert(b.invalid.exists(_.reason == "WORK_RECORD_INVALID"))
    assert(b.invalid.exists(_.reason == "MATCH_CANDIDATE_INVALID"))
  }

  test("ResolveCli reads Phase 4 exports with --phase4-* and is byte-identical on repeat") {
    val root = java.nio.file.Paths.get(".").toAbsolutePath.normalize
    val top = Iterator
      .iterate(root)(_.getParent)
      .takeWhile(_ != null)
      .find(p => java.nio.file.Files.exists(p.resolve("build.sbt")))
      .get
    val d = "modules/entity-resolution/src/test/resources/phase4-sample/"
    def run(out: java.nio.file.Path) = ResolveCli.exec(
      Array(
        "--repo-root",
        top.toString,
        "--phase4-works",
        d + "selected-works.jsonl",
        "--phase4-match-candidates",
        d + "match-candidates.jsonl",
        "--phase4-pair-candidates",
        d + "pair-candidates.jsonl",
        "--out-dir",
        out.toString
      )
    )
    val o1 = java.nio.file.Files.createTempDirectory("er-p4-1")
    val o2 = java.nio.file.Files.createTempDirectory("er-p4-2")
    assertEquals(run(o1), 0)
    assertEquals(run(o2), 0)
    def tree(p: java.nio.file.Path) =
      java.nio.file.Files
        .walk(p)
        .iterator
        .asScala
        .filter(java.nio.file.Files.isRegularFile(_))
        .map(x => p.relativize(x).toString -> java.nio.file.Files.readString(x))
        .toMap
    assertEquals(tree(o1), tree(o2))
    val m = ujson.read(tree(o1).filter(_._1.endsWith("manifest.json")).values.head)
    assert(m("input")("path").str.startsWith("phase4:"))
    assertEquals(
      ResolveCli.exec(
        Array(
          "--repo-root",
          top.toString,
          "--phase4-works",
          d + "selected-works.jsonl",
          "--out-dir",
          o1.toString
        )
      ),
      2
    )
  }
}

/** Optional identifier kinds on queue sides reach the decisions (F4). Synthetic lines. */
class QueueIdentifierKindsSpec extends munit.FunSuite {
  private def work(
      source: String,
      rec: String,
      extra: String = "",
      title: String = "Widgets of the north"
  ) =
    s"""{"ref":"$source:$rec","source":"$source","sourcePath":"p","sourceRecordId":"$rec","locator":"l","doi":null,"title":"$title","year":2020,"venue":"V","authors":["Alice Example"]$extra}"""
  private def line(id: String, a: String, b: String) =
    s"""{"schemaVersion":"review-queue-v1","pairId":"$id","task":"WORK_RESOLUTION","sideA":$a,"sideB":$b}"""
  private def decide(ls: String*) =
    Resolver
      .run(ResolveInput(ls.mkString("\n") + "\n", "q", "sha256:x", "2026-11-06T00:00:00Z", None))
      .fold(e => fail(e), identity)
      .decisions

  test("arXiv ids: equal ones ACCEPT by identifier, different ones CONFLICT") {
    val same = decide(
      line(
        "p1",
        work("DBLP", "a/1", ",\"arxiv\":\"2101.00001v1\""),
        work("CROSSREF", "10.1/x", ",\"arxiv\":\"2101.00001v2\"")
      )
    )
    assertEquals(
      same.map(d => (d.path, d.outcome)),
      Vector((ResolutionPath.EXACT_IDENTIFIER, MatchOutcome.ACCEPTED))
    )
    val diff = decide(
      line(
        "p1",
        work("DBLP", "a/1", ",\"arxiv\":\"2101.00001\""),
        work("CROSSREF", "10.1/x", ",\"arxiv\":\"2101.99999\"")
      )
    )
    assertEquals(diff.map(_.outcome), Vector(MatchOutcome.CONFLICT))
  }

  test("Semantic Scholar paper ids and OpenAlex work ids are compared as authoritative ids") {
    val h1 = "a" * 40
    val h2 = "b" * 40
    val s2 = decide(
      line(
        "p1",
        work("DBLP", "a/1", s",\"s2PaperId\":\"$h1\""),
        work("CROSSREF", "10.1/x", s",\"s2PaperId\":\"$h1\"")
      )
    )
    assertEquals(s2.map(_.outcome), Vector(MatchOutcome.ACCEPTED))
    val s2c = decide(
      line(
        "p1",
        work("DBLP", "a/1", s",\"s2PaperId\":\"$h1\""),
        work("CROSSREF", "10.1/x", s",\"s2PaperId\":\"$h2\"")
      )
    )
    assertEquals(s2c.map(_.outcome), Vector(MatchOutcome.CONFLICT))
    val oa = decide(line("p1", work("OPENALEX", "W1"), work("OPENALEX", "W2")))
    assertEquals(oa.map(_.outcome), Vector(MatchOutcome.CONFLICT))
    assert(oa.head.rulesFired.exists(_.contains("CONFLICT:OPENALEX_WORK")))
  }

  test("repository URLs are weak evidence: recorded on the view, never an identifier verdict") {
    val r = Intake.readQueue(
      line(
        "p1",
        work("DBLP", "a/1", ",\"repoUrls\":[\"https://github.com/x/y\"]"),
        work("CROSSREF", "10.1/x", ",\"repoUrls\":[\"https://github.com/x/y/\"]")
      ) + "\n"
    )
    val ws = r.pairs.flatMap(p => Vector(p.left, p.right))
    assert(ws.forall(_.ids.canonicals(IdentifierKind.REPOSITORY_URL).nonEmpty))
    val d = decide(
      line(
        "p1",
        work("DBLP", "a/1", ",\"repoUrls\":[\"https://github.com/x/y\"]"),
        work("CROSSREF", "10.1/x", ",\"repoUrls\":[\"https://github.com/x/y/\"]")
      )
    )
    assertNotEquals(d.head.path, ResolutionPath.EXACT_IDENTIFIER)
  }

  test(
    "Phase 4 end-to-end intake: ResolveCli --phase4-* over the JSON-lines export is reproducible"
  ) {
    val root = Iterator
      .iterate(java.nio.file.Paths.get(".").toAbsolutePath.normalize())(_.getParent)
      .takeWhile(_ != null)
      .find(p => java.nio.file.Files.exists(p.resolve("build.sbt")))
      .get
    val d = "modules/entity-resolution/src/test/resources/phase4-sample/"
    def runTo(out: java.nio.file.Path): ujson.Value = {
      val code = ResolveCli.exec(
        Array(
          "--repo-root",
          root.toString,
          "--phase4-works",
          d + "selected-works.jsonl",
          "--phase4-match-candidates",
          d + "match-candidates.jsonl",
          "--phase4-pair-candidates",
          d + "pair-candidates.jsonl",
          "--out-dir",
          out.toString
        )
      )
      assertEquals(code, 0)
      val runDir = java.nio.file.Files
        .list(out)
        .iterator
        .asScala
        .find(_.getFileName.toString.startsWith("run-"))
        .get
      ujson.read(java.nio.file.Files.readString(runDir.resolve("manifest.json")))
    }
    // the fixture's candidate count, derived from the file (non-blank lines)
    val nCands = java.nio.file.Files
      .readAllLines(root.resolve(d + "match-candidates.jsonl"))
      .asScala
      .count(_.trim.nonEmpty)
    val m1 = runTo(java.nio.file.Files.createTempDirectory("er-p4-a"))
    val m2 = runTo(java.nio.file.Files.createTempDirectory("er-p4-b"))
    assertEquals(m1("runId").str, m2("runId").str)
    assertEquals(ujson.write(m1("outputs")), ujson.write(m2("outputs"))) // identical output hashes
    // the disposition invariant holds per task and every candidate of the fixture is accounted for
    val inv = m1("invariants")
    for (t <- Seq("RESEARCHER_IDENTITY", "WORK")) assertEquals(inv(t)("holds").bool, true, t)
    assertEquals(
      inv("RESEARCHER_IDENTITY")("input").num.toInt + inv("WORK")("input").num.toInt,
      nCands
    )
    assertEquals(m1("counters")("UNATTRIBUTED")("invalid").num.toInt, 0)
    assert(m1("input")("path").str.startsWith("phase4:"))
  }
}
