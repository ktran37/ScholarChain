package org.scholarchain.entityresolution

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*
import scala.util.Using

import org.scholarchain.core.*
import org.scholarchain.entityresolution.features.{
  FeatureParams,
  ResearcherFeatures,
  Scoring,
  Similarity
}
import org.scholarchain.entityresolution.model.MentionView
import org.scholarchain.entityresolution.norm.{NameParser, Normalizer}
import org.scholarchain.entityresolution.policy.PolicyLoader
import org.scholarchain.entityresolution.resolve.Pipelines
import org.scholarchain.entityresolution.run.*

/** P5-WO-26 (review round 12, part A): resolve-side findings A1 to A9 and the pins of A10. Every
  * line is a synthetic fixture written for the test.
  */
class Round12ResolveSpec extends munit.FunSuite {
  import Fixtures.ctx

  private val O1 = "0000-0002-1825-0097"
  private val O2 = "0000-0001-5109-3700"

  /** A queue side. `ordinal`, `workKey` and `coauthors` are raw JSON so a test can break them. */
  private def side(
      source: String = "DBLP",
      rec: String = "journals/x/A1",
      position: Int = 1,
      name: String = "Alice Example",
      orcid: Option[String] = None,
      doi: String = "10.1000/x1",
      ordinal: Option[String] = None,
      workKey: Option[String] = None,
      coauthors: String = "[\"1. Alice Example\",\"2. Bob Other\"]",
      title: String = "T"
  ): String = {
    val o = orcid.fold("null")(x => "\"" + x + "\"")
    val ord = ordinal.getOrElse((position - 1).toString)
    val wk = workKey.getOrElse("doi:" + doi)
    s"""{"ref":"$source:$rec#$position","source":"$source","sourcePath":"p","sourceRecordId":"$rec","locator":"line 1","position":$position,"ordinal":$ord,"rawName":"$name","foldedName":"x","rawOrcid":$o,"orcid":$o,"sourceAuthorId":null,"affiliations":[],"work":{"workKey":"$wk","doi":"$doi","title":"$title","year":2020,"venue":"V","authorCount":2},"coauthors":$coauthors}"""
  }

  private def line(
      id: String,
      a: String,
      b: String,
      task: String = "RESEARCHER_IDENTITY"
  ): String =
    s"""{"schemaVersion":"review-queue-v1","pairId":"$id","task":"$task","sideA":$a,"sideB":$b}"""

  private val other = side("OPENALEX", "W1", name = "Alice Example")

  private def resolve(lines: String*): ResolveOutput =
    Resolver
      .run(
        ResolveInput(
          lines.mkString("\n") + "\n",
          "synthetic.jsonl",
          "sha256:x",
          "2026-11-06T00:00:00Z",
          None
        )
      )
      .fold(e => fail(e), identity)

  // ---- A1 ----

  test("A1: a queue coauthor prefix that overflows an Int is a plain name, never an abort") {
    val prefixes = Vector(
      "99999999999. Bob Other",
      "2147483648. Bob Other",
      "9" * 400 + ". Bob Other",
      "00000000000000000000001. Alice Example" // a long, valid-looking prefix of position 1
    )
    prefixes.zipWithIndex.foreach { (p, i) =>
      val l = line(
        s"p$i",
        side(coauthors = s"""["$p","2. Carol Third"]"""),
        other
      )
      val r = Intake.readQueue(l + "\n")
      assertEquals(r.invalid, Vector.empty[InvalidInput], p.take(30))
      assertEquals(r.pairs.size, 1, p.take(30))
      val m = r.pairs.head.left.asInstanceOf[MentionView]
      assert(m.coauthors.contains("Carol Third"), m.coauthors.toString)
    }
  }

  test("A1: the own-position prefix is still dropped from the coauthor list") {
    val r = Intake.readQueue(line("p", side(), other) + "\n")
    val m = r.pairs.head.left.asInstanceOf[MentionView]
    assertEquals(m.coauthors, Vector("Bob Other"))
  }

  // ---- A2 ----

  test("A2: two lines naming one endpoint id with different content: later line is refused") {
    val x1 = side("DBLP", "journals/x/A1", 1, orcid = Some(O1))
    val x2 = side("DBLP", "journals/x/A1", 1, orcid = Some(O2)) // same mention id, other ORCID
    val y = side("OPENALEX", "W1", 1, name = "Alice Example")
    val z = side("OPENALEX", "W2", 1, name = "Alice Example")
    val out = resolve(line("p1", x1, y), line("p2", x2, z))
    val c = out.counters(ResolutionTask.RESEARCHER_IDENTITY)
    assertEquals(
      out.invalid.map(i => (i.pairId, i.reason)),
      Vector((Some("p2"), "CONFLICTING_ENDPOINT"))
    )
    assertEquals(c.invalid, 1L)
    assertEquals(c.input, 2L)
    assertEquals(
      c.accepted + c.rejected + c.unresolved + c.conflict + c.overflow + c.invalid,
      c.input
    )
    // the kept line is the first one in line order, and its view is the one that was clustered
    assertEquals(out.decisions.size, 1)
    val m = ujson.read(out.manifestJson)
    assertEquals(m("intake")("conflictingEndpointLines").num.toInt, 1)
  }

  test("A2: the same endpoint repeated with identical content is not a conflict") {
    val x = side("DBLP", "journals/x/A1", 1)
    val y = side("OPENALEX", "W1", 1)
    val z = side("OPENALEX", "W2", 1)
    val out = resolve(line("p1", x, y), line("p2", x, z))
    assertEquals(out.invalid, Vector.empty[InvalidInput])
    assertEquals(out.decisions.size, 2)
  }

  // ---- A3 ----

  test("A3: a non-integer, string, fractional or huge ordinal is refused") {
    Vector("\"0\"", "0.5", "true", "[0]", "{}", "1e10", "\"abc\"").foreach { ord =>
      val r = Intake.readQueue(line("p", side(ordinal = Some(ord)), other) + "\n")
      assertEquals(r.pairs, Vector.empty[InputPair], ord)
      assertEquals(r.invalid.map(_.reason), Vector("INVALID_ORDINAL"), ord)
    }
  }

  test("A3: an absent or null ordinal is still accepted (position decides)") {
    val noOrd = side().replace(""""ordinal":0,""", "")
    val nullOrd = side(ordinal = Some("null"))
    assertEquals(Intake.readQueue(line("p", noOrd, other) + "\n").pairs.size, 1)
    assertEquals(Intake.readQueue(line("p", nullOrd, other) + "\n").pairs.size, 1)
  }

  test("A3: a workKey that disagrees with the work DOI is refused; a matching one is read") {
    val bad = side(workKey = Some("doi:10.9999/other"))
    val r = Intake.readQueue(line("p", bad, other) + "\n")
    assertEquals(r.pairs, Vector.empty[InputPair])
    assertEquals(r.invalid.map(_.reason), Vector("WORK_KEY_DOI_MISMATCH"))
    assertEquals(Intake.readQueue(line("p", side(), other) + "\n").pairs.size, 1)
  }

  // ---- A4 ----

  private def scratch(): Path = Files.createTempDirectory("er-r12")

  private def cli(extra: String*): (Int, Path) = {
    val out = scratch().resolve("out")
    (ResolveCli.exec((extra ++ Seq("--out-dir", out.toString)).toArray), out)
  }

  private def writtenFiles(out: Path): Long =
    if (!Files.exists(out)) 0L else Using.resource(Files.walk(out))(_.iterator.asScala.size.toLong)

  test("A4: a duplicated flag is a usage error (exit 2) and nothing is written") {
    val root = ResolveCliRoot.path
    val (code, out) = cli(
      "--repo-root",
      root.toString,
      "--decided-at",
      "2026-11-06T00:00:00Z",
      "--decided-at",
      "2026-11-07T00:00:00Z"
    )
    assertEquals(code, 2)
    assertEquals(writtenFiles(out), 0L)
  }

  test("A4: --queue together with a --phase4-* flag is a usage error") {
    val root = ResolveCliRoot.path
    val (code, out) = cli(
      "--repo-root",
      root.toString,
      "--queue",
      "modules/entity-resolution/review-queue/review-queue.jsonl",
      "--phase4-works",
      "modules/entity-resolution/src/test/resources/phase4-sample/selected-works.jsonl",
      "--phase4-match-candidates",
      "modules/entity-resolution/src/test/resources/phase4-sample/match-candidates.jsonl"
    )
    assertEquals(code, 2)
    assertEquals(writtenFiles(out), 0L)
  }

  test("A4: --phase4-pair-candidates alone, or the include flag without works and candidates") {
    val root = ResolveCliRoot.path
    val (c1, o1) = cli("--repo-root", root.toString, "--phase4-pair-candidates", "x")
    assertEquals(c1, 2)
    assertEquals(writtenFiles(o1), 0L)
    val (c2, o2) = cli("--repo-root", root.toString, "--phase4-include-coauthor-pairs")
    assertEquals(c2, 2)
    assertEquals(writtenFiles(o2), 0L)
  }

  // ---- A5 ----

  private def res(name: String): Vector[String] = {
    val in = getClass.getClassLoader.getResourceAsStream("phase4-sample/" + name)
    try new String(in.readAllBytes(), StandardCharsets.UTF_8).linesIterator.toVector
    finally in.close()
  }
  private lazy val works = res("selected-works.jsonl")
  private lazy val cands = res("match-candidates.jsonl")
  private lazy val pairs = res("pair-candidates.jsonl")

  private def invalidFile(r: Phase4Intake.Result, include: Boolean): Vector[ujson.Value] = {
    val intake = if (include) r.asIntakeWithCoauthorPairs else r.asIntake
    val out = Resolver
      .run(
        ResolveInput(
          "",
          "phase4:t",
          "sha256:t",
          "2026-11-06T00:00:00Z",
          None,
          intake = Some(intake)
        )
      )
      .fold(e => fail(e), identity)
    out
      .files("invalid/invalid-input.jsonl")
      .linesIterator
      .filter(_.nonEmpty)
      .map(ujson.read(_))
      .toVector
  }

  test("A5: every invalid record names its source file") {
    val r = Phase4Intake.build("not json" +: works, "not json" +: cands, "not json" +: pairs)
    val recs = invalidFile(r, include = true)
    val files = recs.map(_("file").str).toSet
    assertEquals(files.contains("selected-works"), true)
    assertEquals(files.contains("match-candidates"), true)
    assertEquals(files.contains("pair-candidates"), true)
  }

  test("A5: counter definition: a bad coauthor-pair line only counts for the task when included") {
    val base = Phase4Intake.build(works, cands, pairs)
    val bad = Phase4Intake.build(works, cands, "not json" +: pairs)
    def input(r: Phase4Intake.Result, include: Boolean): (Long, Long) = {
      val intake = if (include) r.asIntakeWithCoauthorPairs else r.asIntake
      val out = Resolver
        .run(
          ResolveInput(
            "",
            "phase4:t",
            "sha256:t",
            "2026-11-06T00:00:00Z",
            None,
            intake = Some(intake)
          )
        )
        .fold(e => fail(e), identity)
      (out.counters(ResolutionTask.RESEARCHER_IDENTITY).input, out.unattributedInvalid)
    }
    // not included: the bad line is not an identity input; it is reported, unattributed
    assertEquals(input(bad, include = false)._1, input(base, include = false)._1)
    assertEquals(input(bad, include = false)._2, input(base, include = false)._2 + 1)
    // included: it was meant to be a RESEARCHER_IDENTITY pair, so it is counted there
    assertEquals(input(bad, include = true)._1, input(base, include = true)._1 + 1)
  }

  test("A5: an identical duplicate work line behaves like an identical duplicate mention line") {
    val base = Phase4Intake.build(works, cands, Seq.empty)
    // a work that a WORK candidate names, so an ambiguous work id would be reported
    val wid = cands.map(ujson.read(_)).find(_("kind").str == "WORK").get("leftId").str
    val line = works.find(_.contains("\"workId\":\"" + wid + "\"")).get
    assert(line.contains("\"input_offset\""), "the fixture records where each line was read")
    // the copy was read from another offset: only the provenance counters differ
    val copy = line.replaceAll("\"input_offset\":\\s*[0-9]+", "\"input_offset\":999999999")
    assertNotEquals(copy, line)
    val dup = Phase4Intake.build(works :+ copy, cands, Seq.empty)
    assertEquals(dup.invalid.map(_.reason).count(_ == "AMBIGUOUS_WORK_ID"), 0)
    assertEquals(dup.pairs.map(_.pairId), base.pairs.map(_.pairId))
    assertEquals(dup.invalid.size, base.invalid.size)
    // a copy that DIFFERS in content stays ambiguous
    val other = Phase4Intake.build(
      works :+ line.replaceFirst("\"title\":\"", "\"title\":\"Changed "),
      cands,
      Seq.empty
    )
    assert(
      other.invalid.exists(_.reason == "AMBIGUOUS_WORK_ID"),
      other.invalid.map(_.reason).toString
    )
  }

  test("A5: the manifest says what input.lines counts") {
    val out = resolve(line("p1", side(), other))
    val i = ujson.read(out.manifestJson)("input")
    assertEquals(i("lines").num.toInt, 1)
    assert(i.obj.contains("linesDefinition"), i.toString)
  }

  // ---- A6 ----

  test("A6: every decision's ruleVersion names the resolver code, norm and CJK key versions") {
    val out = resolve(line("p1", side(), other))
    assert(out.decisions.nonEmpty)
    out.decisions.foreach { d =>
      val rv = d.provenance.ruleVersion
      assert(rv.contains(Resolver.CodeVersion), rv)
      assert(rv.contains(Normalizer.Version), rv)
      assert(rv.contains(org.scholarchain.entityresolution.blocking.CjkNameKeys.Version), rv)
      assert(rv.contains(d.policyVersion), rv)
    }
    out.links.foreach(l => assert(l.provenance.ruleVersion.contains(Resolver.CodeVersion)))
  }

  // ---- A7 ----

  private lazy val pol = PolicyLoader.load(ResolutionTask.RESEARCHER_IDENTITY).toOption.get

  test(
    "A7: flipped-order name score can depend on argument order whenever both sides have given names, whatever the token count (pinned)"
  ) {
    // P5-WO-POST-ACCEPT-B (B3): the swapped term is jaroWinkler(flip(a), b.looseFull) * orderPenalty,
    // computed from the FIRST argument only; the reverse call computes jaroWinkler(flip(b), a.looseFull).
    // The two strings differ for any pair with given names on both sides, so the term is not
    // symmetric in general, whatever the token count. The name score is max(inOrder, swapped), so the
    // asymmetry reaches the score only when the swapped term wins in at least one order.
    // Three tokens per side:
    val a = NameParser.parse("Kim Min Su", dblp = false).toOption.get
    val b = NameParser.parse("Su Kim Min", dblp = false).toOption.get
    val ab = ResearcherFeatures.nameSimilarity(a, b, 0.9).get
    val ba = ResearcherFeatures.nameSimilarity(b, a, 0.9).get
    assertNotEquals(ab, ba, "documented asymmetry: the flipped score uses only the first argument")
    // Two tokens per side (one given name, one surname): the names of the two order-sensitive
    // adopted-queue pairs pinned below (pair-59f95d9e46ea759fd9727e5f22e69782 `Fangxin Liu` vs
    // `Qi Liu 0017`; pair-d6b926826513eb3dcefbf5a1b8314278 `Fangzhou Liu 0005` vs `Qi Liu 0017`; DBLP
    // suffixes left out). The in-order term is the same both ways, so the difference in the name score
    // comes from the swapped term winning the max in at least one order.
    val f = NameParser.parse("Qi Liu", dblp = false).toOption.get
    for (first <- Seq("Fangxin", "Fangzhou")) {
      val e = NameParser.parse(s"$first Liu", dblp = false).toOption.get
      assertEquals((e.givenNames.size, f.givenNames.size), (1, 1), first)
      assertEquals(
        Similarity.jaroWinkler(e.looseFull, f.looseFull),
        Similarity.jaroWinkler(f.looseFull, e.looseFull),
        first
      )
      assertNotEquals(
        ResearcherFeatures.nameSimilarity(e, f, 0.9),
        ResearcherFeatures.nameSimilarity(f, e, 0.9),
        s"two-token names are order-sensitive too: $first Liu vs Qi Liu"
      )
    }
    // An exact token swap scores orderPenalty (flip(a) equals b.looseFull) in BOTH orders. That is a
    // special case, not symmetry in general.
    val c = NameParser.parse("Min Su", dblp = false).toOption.get
    val d = NameParser.parse("Su Min", dblp = false).toOption.get
    assertEquals(ResearcherFeatures.nameSimilarity(c, d, 0.9), Some(0.9))
    assertEquals(ResearcherFeatures.nameSimilarity(d, c, 0.9), Some(0.9))
  }

  /** A7 measurement: the researcher-identity pairs of `queueRel` whose name similarity, and whose
    * outcome (accept / reject / undecided), differ when the two sides are swapped. Returns the
    * queue pair IDs (sorted) and, for each, the raw names `left | right` (left id first).
    */
  private def a7Flips(queueRel: String): (Vector[(String, String)], Vector[(String, String)]) = {
    val root = ResolveCliRoot.path
    val text = Files.readString(root.resolve(queueRel), StandardCharsets.UTF_8)
    val intake = Intake.readQueue(text)
    val fp = FeatureParams.from(pol.policy)
    val ms = intake.pairs.filter(_.task == ResolutionTask.RESEARCHER_IDENTITY).collect {
      case p if p.left.isInstanceOf[MentionView] && p.right.isInstanceOf[MentionView] =>
        val (l, r) = (p.left.asInstanceOf[MentionView], p.right.asInstanceOf[MentionView])
        if (l.id < r.id) (p.pairId, l, r) else (p.pairId, r, l)
    }
    assert(ms.nonEmpty)
    val differingName = ms.filter { (_, l, r) =>
      ResearcherFeatures.nameSimilarity(l.name, r.name, fp.orderPenalty) !=
        ResearcherFeatures.nameSimilarity(r.name, l.name, fp.orderPenalty)
    }
    def outcome(x: MentionView, y: MentionView) = {
      val s = Scoring.score(ResearcherFeatures.compute(x, y, fp), pol.policy).score
      if (s >= pol.policy.thresholds.accept) 'A'
      else if (s <= pol.policy.thresholds.reject) 'R'
      else 'U'
    }
    val differingOutcome = ms.filter((_, l, r) => outcome(l, r) != outcome(r, l))
    def ids(v: Vector[(String, MentionView, MentionView)]) =
      v.map((id, l, r) => (id, s"${l.rawName} | ${r.rawName}")).sorted
    (ids(differingName.toVector), ids(differingOutcome.toVector))
  }

  test("A7: measured effect on the frozen rule-1 queue (pairs whose name score or outcome flips)") {
    // measured 2026-11-06 with this test against the then-committed rule-1 review queue (now kept
    // under review-queue-rule1/): no pair differs
    val (name, outcome) = a7Flips("modules/entity-resolution/review-queue-rule1/review-queue.jsonl")
    assertEquals((name.size, outcome.size), (0, 0))
  }

  test(
    "A7: measured effect on the adopted rule-2 queue (pairs whose name score or outcome flips)"
  ) {
    // RE-MEASURED 2026-11-10 (P5-WO-ADOPT-RULE2) against the adopted review-queue-rules/2 queue:
    // the name similarity of these pairs depends on side order; no outcome flips. Both are new
    // R5_CROSS_WORK_SURNAME_DIFFERENT_GIVEN hard-negative candidates (neither is in the rule-1
    // queue), so the rule-1 measurement above is unchanged.
    val (name, outcome) = a7Flips("modules/entity-resolution/review-queue/review-queue.jsonl")
    assertEquals(name, A7Rule2NameFlips)
    assertEquals(outcome, Vector.empty[(String, String)])
  }

  private val A7Rule2NameFlips: Vector[(String, String)] = Vector(
    "pair-59f95d9e46ea759fd9727e5f22e69782" -> "Fangxin Liu | Qi Liu 0017",
    "pair-d6b926826513eb3dcefbf5a1b8314278" -> "Fangzhou Liu 0005 | Qi Liu 0017"
  )

  // ---- A8 ----

  private def policyText: String =
    new String(
      PolicyLoader.rawBytes(ResolutionTask.RESEARCHER_IDENTITY).toOption.get,
      StandardCharsets.UTF_8
    )

  private def withParam(k: String, v: String): String =
    policyText.replaceAll("\"" + k + "\":\\s*[0-9.]+", "\"" + k + "\": " + v)

  test("A8: out-of-range or non-integral policy params are refused") {
    val bad = Vector(
      "orderPenalty" -> "0",
      "orderPenalty" -> "-0.5",
      "orderPenalty" -> "1.5",
      "nameHardRejectBelow" -> "-0.1",
      "nameHardRejectBelow" -> "1.2",
      "minSharedCoauthors" -> "0",
      "minSharedCoauthors" -> "2.5",
      "minSharedCoauthors" -> "-1",
      "yearWindow" -> "0",
      "yearWindow" -> "10.7",
      "yearWindow" -> "3000000000"
    )
    bad.foreach { (k, v) =>
      assert(PolicyLoader.parse(withParam(k, v)).isLeft, s"$k=$v accepted")
    }
    assert(PolicyLoader.parse(policyText).isRight)
  }

  test("A8: work policy title thresholds are range-checked") {
    val wt =
      new String(PolicyLoader.rawBytes(ResolutionTask.WORK).toOption.get, StandardCharsets.UTF_8)
    assert(PolicyLoader.parse(wt).isRight)
    assert(
      PolicyLoader
        .parse(
          wt.replaceAll("\"titleHardRejectBelow\":\\s*[0-9.]+", "\"titleHardRejectBelow\": 1.5")
        )
        .isLeft
    )
    assert(
      PolicyLoader
        .parse(
          wt.replaceAll("\"titleHardRejectBelow\":\\s*[0-9.]+", "\"titleHardRejectBelow\": -1")
        )
        .isLeft
    )
    assert(
      PolicyLoader
        .parse(wt.replaceAll("\"titleAcceptYearGap\":\\s*[0-9.]+", "\"titleAcceptYearGap\": -1"))
        .isLeft
    )
  }

  test("A8: huge weights cannot make the score infinite; an empty weights object is refused") {
    val huge = policyText
      .replaceAll("\"name.similarity\":\\s*3.0", "\"name.similarity\": 1e308")
      .replaceAll("\"external.ids\":\\s*3.0", "\"external.ids\": 1e308")
    assert(PolicyLoader.parse(huge).isLeft)
    val emptyWeights = policyText.replaceAll("(?s)\"weights\":\\s*\\{.*?\\}", "\"weights\": {}")
    assert(PolicyLoader.parse(emptyWeights).isLeft)
  }

  test("A8: round6 never throws on a non-finite value") {
    import org.scholarchain.entityresolution.features.Similarity
    assertEquals(Similarity.round6(Double.NaN).isNaN, true)
    assertEquals(Similarity.round6(Double.PositiveInfinity), Double.PositiveInfinity)
  }

  test("A8: a non-string commonSurnames element is an error, as the message promises") {
    val bad = policyText.replace("\"wang\",", "42, \"wang\",")
    PolicyLoader.parse(bad) match {
      case Left(es) => assert(es.exists(_.contains("commonSurnames")), es.toString)
      case Right(_) => fail("a numeric commonSurnames element was accepted")
    }
  }

  // ---- A9 ----

  test("A9: a deeply nested line and an oversized line are invalid input, not a crash") {
    val deep = "[" * 20000 + "]" * 20000
    val huge =
      """{"schemaVersion":"review-queue-v1","pairId":"p","pad":"""" + "x" * (2 * 1024 * 1024) + """"}"""
    val deepIn = line("deep", side(), other).dropRight(1) + s""","x":$deep}"""
    val r = Intake.readQueue(
      Vector(deep, huge, deepIn, line("ok", side(rec = "journals/x/OK"), other))
        .mkString("\n") + "\n"
    )
    assertEquals(r.pairs.map(_.pairId), Vector("ok"))
    assertEquals(r.invalid.map(_.reason).toSet, Set("NOT_JSON", "TOO_LARGE"))
    assertEquals(r.invalid.size, 3)
  }

  // ---- B10 support (the resolver marks an in-band cross-script decision) ----

  test(
    "B10: an in-band cross-script PROBABILISTIC UNRESOLVED decision carries a GUARD_ reason code"
  ) {
    import Fixtures.mention
    val han = mention(
      name = "山田 太郎",
      workKey = "doi:10.1000/a",
      doi = Some("10.1000/a"),
      year = Some(1990),
      title = Some("Quantum chromodynamics on a lattice"),
      venue = Some("Phys Rev D"),
      affiliations = Vector("Dept of Physics, Univ A"),
      coauthors = Vector("p1", "p2", "p3")
    )
    val latin = mention(
      source = SourceType.OPENALEX,
      recordId = "W1",
      name = "Taro Yamada",
      workKey = "doi:10.1000/a",
      doi = Some("10.1000/a"),
      year = Some(1990),
      title = Some("Quantum chromodynamics on a lattice"),
      venue = Some("Phys Rev D"),
      affiliations = Vector("Dept of Physics, Univ A"),
      coauthors = Vector("p1", "p2", "p3")
    )
    val r = Pipelines.researcher(pol, ctx).resolve(han, latin).toOption.get
    assert(r.crossScriptInBand)
    assertEquals(r.decision.path, ResolutionPath.PROBABILISTIC)
    assert(r.decision.reasonCodes.exists(_.startsWith("GUARD_")), r.decision.reasonCodes.toString)
    assert(r.decision.reasonCodes.contains("SCORE_IN_UNRESOLVED_BAND"))
  }

  // ---- A10 ----

  // round 15 human decision 1 (FORBID): this pinned test was ACCEPTED under the old rule
  test(
    "A10 (round 15 decision 1): an exact ORCID agreement between two positions of one source record is a CONFLICT for review, not ACCEPTED; the disagreement is flagged"
  ) {
    import Fixtures.mention
    // one source record, two positions, cross-script names, one valid ORCID on both
    val a = mention(SourceType.DBLP, "journals/x/G1", 1, "Alice Example", orcid = Some(O1))
    val b = mention(SourceType.DBLP, "journals/x/G1", 2, "爱丽丝", orcid = Some(O1))
    val r = Pipelines.researcher(pol, ctx).resolve(a, b).toOption.get
    assertEquals(r.decision.path, ResolutionPath.EXACT_IDENTIFIER)
    assertEquals(r.decision.outcome, MatchOutcome.CONFLICT)
    assert(r.decision.reasonCodes.contains("SAME_RECORD_DISTINCT_POSITIONS_IDENTIFIER_AGREE"))
    assertEquals(r.shadowOutcome, Some(MatchOutcome.REJECTED))
    assert(r.disagreement)
  }
}

/** Repository root for the tests that need the committed queue. */
private object ResolveCliRoot {
  lazy val path: Path =
    Iterator
      .iterate(java.nio.file.Paths.get(".").toAbsolutePath.normalize())(_.getParent)
      .takeWhile(_ != null)
      .find(p => Files.exists(p.resolve("build.sbt")))
      .getOrElse(sys.error("build.sbt not found"))
}
