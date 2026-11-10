package org.scholarchain.entityresolution

import java.nio.file.{Files, Path}

import org.scholarchain.core.*
import org.scholarchain.entityresolution.norm.Normalizer
import org.scholarchain.entityresolution.review.LabelFile
import org.scholarchain.entityresolution.run.*

/** Review round 2 repairs that live in the matching packages: N3, N7, N8, N12. */
class RepairRound2Spec extends munit.FunSuite {

  private lazy val root: Path = Iterator
    .iterate(java.nio.file.Paths.get(".").toAbsolutePath.normalize())(_.getParent)
    .takeWhile(_ != null)
    .find(p => Files.exists(p.resolve("build.sbt")))
    .getOrElse(sys.error("build.sbt not found"))

  private def src(rel: String): String =
    Files.readString(
      root.resolve(
        "modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/" + rel
      )
    )

  test("R5-1: the README describes the real Names line and no removed wording") {
    val readme = Files.readString(root.resolve("modules/entity-resolution/README.md"))
    assert(readme.contains("Name words after case and accent folding"))
    for (w <- Seq("surname tokens", "by itself an identity decision", "folded relation"))
      assert(!readme.contains(w), w)
  }

  // ---- N8 -----------------------------------------------------------------------------------

  test("N8: prose with angle brackets survives tag stripping") {
    assertEquals(Normalizer.stripTitleMarkup("a<b and c>d").toOption.get, "a<b and c>d")
    assertEquals(
      Normalizer.stripTitleMarkup("if x<i and y>j then").toOption.get,
      "if x<i and y>j then"
    )
  }

  test("N8: real markup, with and without attributes, is still stripped") {
    assertEquals(
      Normalizer.stripTitleMarkup("On <i>p</i>-adic <span class=\"x\">n</span> case").toOption.get,
      "On p-adic n case"
    )
    assertEquals(Normalizer.stripTitleMarkup("a<br/>b").toOption.get.replaceAll("\\s+", " "), "a b")
  }

  // ---- N7 -----------------------------------------------------------------------------------

  test("N7: unhyphenated agent names, spaced agent names and digit model names are refused") {
    for (
      who <- Seq(
        "build engineer",
        "code reviewer",
        "Code Reviewer",
        "entity resolution engineer",
        "dependency updater",
        "GPT4",
        "gpt4o",
        "claude3",
        "Claude3Opus",
        "Gemini2",
        "llama3",
        "gemini"
      )
    ) assert(LabelFile.reviewerProblem(who).isDefined, who)
  }

  test("N7: legitimate human names are still accepted") {
    for (
      who <- Seq(
        "Jane Doe",
        "Na Hong",
        "Maria Gonzalez-Perez",
        "Eun-ji Na",
        "Wei System",
        "Rosa Model",
        "Ahmed Al-Rashid",
        "Dr. Kim Reviewer-Lee"
      )
    ) assertEquals(LabelFile.reviewerProblem(who), None, who)
  }

  test(
    "N7/item 5: the TEST-ONLY synthetic fixture reviewer is REJECTED by the production validator"
  ) {
    // supersedes the earlier "accepted by form (documented limit)" expectation: since the
    // 2026-11-06 human decision a TEST-ONLY/synthetic/fixture reviewer can never enter the gold set;
    // tests use the library-level variant (see Round7ReviewSpec). Authenticity stays a human check.
    assert(LabelFile.reviewerProblem("TEST-ONLY Synthetic Fixture").isDefined)
  }

  // ---- N12 ----------------------------------------------------------------------------------

  private val ForbiddenReadKeys =
    "categories|features|evidence|agentSuggestionUnreviewed|groupKeys|label|reviewer|reviewedAt|adjudicationStatus"
  // a quoted key that is NOT being written (`"key" ->`) is a read
  private val ReadOfForbidden = s"\"($ForbiddenReadKeys)\"(?!\\s*->)".r

  test("N12: Intake, Phase4Intake and Resolver never read categories, features, evidence, labels") {
    for (f <- Seq("run/Intake.scala", "run/Phase4Intake.scala", "run/Resolver.scala")) {
      val text = src(f).linesIterator
        .filterNot(_.trim.startsWith("*"))
        .filterNot(_.trim.startsWith("//"))
        .mkString("\n")
      val hits = ReadOfForbidden.findAllMatchIn(text).map(_.matched).toVector
      assertEquals(hits, Vector.empty[String], f)
    }
  }

  test(
    "N12: a queue line with different categories, features, evidence and suggestions resolves identically"
  ) {
    def line(extra: String) =
      """{"schemaVersion":"review-queue-v1","pairId":"p1","task":"WORK_RESOLUTION","sideA":""" + w(
        "DBLP",
        "a"
      ) + ""","sideB":""" + w("CROSSREF", "10.1000/a") +
        extra + "}"
    def w(source: String, rec: String) =
      s"""{"ref":"$source:$rec","source":"$source","sourcePath":"p","sourceRecordId":"$rec","locator":"line 1","doi":"10.1000/a","doiRaw":"10.1000/a","title":"A study of widgets","year":2020,"venue":"V","authors":["Alice Example"]}"""
    def go(extra: String) =
      Resolver
        .run(
          ResolveInput(
            line(extra) + "\n",
            "synthetic.jsonl",
            "sha256:x",
            "2026-11-06T00:00:00Z",
            None
          )
        )
        .fold(e => fail(e), identity)
    val a = go("")
    val b = go(
      ""","categories":["HARD_NEGATIVE"],"features":{"titleJaccard":0.0},"evidence":["Different works"],"groupKeys":["work:z"],"agentSuggestionUnreviewed":{"value":"LIKELY_NON_MATCH"},"label":"NON_MATCH","reviewer":"x","reviewedAt":"2026-01-01T00:00:00Z","adjudicationStatus":"SINGLE_REVIEWER""""
    )
    assertEquals(a.decisions, b.decisions)
    assertEquals(a.links, b.links)
  }

  // ---- N3 -----------------------------------------------------------------------------------

  private def mention(source: String, rec: String, pos: Int, orcid: String, doi: String): String =
    s"""{"ref":"$source:$rec#$pos","source":"$source","sourcePath":"p","sourceRecordId":"$rec","locator":"line 1","position":$pos,"ordinal":${pos - 1},"rawName":"Alice Smith","rawOrcid":"$orcid","orcid":"$orcid","sourceAuthorId":null,"affiliations":[],"work":{"workKey":"doi:$doi","doi":"$doi","title":"T","year":2020,"venue":"V","authorCount":9},"coauthors":[]}"""

  test(
    "N3: PINNED LIMIT - one work, two positions in two source records can join through a bridge"
  ) {
    // DBLP rec A pos 1 and CROSSREF rec B pos 2 carry the SAME DOI (one work, two positions) but are
    // different source records, so the same-source-record cannot-link does not apply. Both share an
    // ORCID with a mention of another work (the bridge), so they end in one cluster. A work+position
    // cannot-link is deliberately NOT enforced: author positions are not comparable across sources
    // (one source may omit an author), so a cross-record "same work, different position" is not a
    // safe hard rule. The run reports the limit in knownLimits; a human review item is required
    // before Phase 6 trusts clusters that hold two positions of one work.
    val o = "0000-0002-1825-0097"
    val a = mention("DBLP", "journals/x/A", 1, o, "10.1000/w")
    val b = mention("CROSSREF", "10.1000/w", 2, o, "10.1000/w")
    val x = mention("OPENALEX", "W9", 3, o, "10.1000/other")
    def l(id: String, p: String, q: String) =
      s"""{"schemaVersion":"review-queue-v1","pairId":"$id","task":"RESEARCHER_IDENTITY","sideA":$p,"sideB":$q}"""
    val r = Resolver
      .run(
        ResolveInput(
          Vector(l("p1", a, x), l("p2", x, b)).mkString("\n") + "\n",
          "synthetic.jsonl",
          "sha256:x",
          "2026-11-06T00:00:00Z",
          None
        )
      )
      .fold(e => fail(e), identity)
    assertEquals(r.counters(ResolutionTask.RESEARCHER_IDENTITY).clusterMergesRefusedCannotLink, 0L)
    assertEquals(r.links.map(_.provenance.counters("clusterSize")).toSet, Set(3L))
    // R3-5: raised as a review item, not a refusal
    val reasons = r.reviewItems.map(i => ujson.read(i.json)("reasons").arr.map(_.str).toSet)
    assert(reasons.exists(_.contains("CLUSTER_SAME_WORK_MULTI_POSITION")), reasons.toString)
    val limits = ujson.read(r.manifestJson)("knownLimits").arr.map(_.str)
    assert(limits.exists(_.contains("same work, different positions")), limits.toString)
  }

  test(
    "R3-5: no multi-position item when the two positions are in one record or the cluster is ordinary"
  ) {
    val o = "0000-0002-1825-0097"
    val a = mention("DBLP", "journals/x/A", 1, o, "10.1000/w")
    val x = mention("OPENALEX", "W9", 3, o, "10.1000/other")
    def l(id: String, p: String, q: String) =
      s"""{"schemaVersion":"review-queue-v1","pairId":"$id","task":"RESEARCHER_IDENTITY","sideA":$p,"sideB":$q}"""
    val r = Resolver
      .run(
        ResolveInput(
          l("p1", a, x) + "\n",
          "synthetic.jsonl",
          "sha256:x",
          "2026-11-06T00:00:00Z",
          None
        )
      )
      .fold(e => fail(e), identity)
    val reasons = r.reviewItems.flatMap(i => ujson.read(i.json)("reasons").arr.map(_.str))
    assert(!reasons.contains("CLUSTER_SAME_WORK_MULTI_POSITION"), reasons.toString)
  }
}
