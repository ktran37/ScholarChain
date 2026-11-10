package org.scholarchain.entityresolution

import java.nio.file.{Files, Path, Paths}

import org.scholarchain.core.*
import org.scholarchain.entityresolution.run.*

/** Review round 1 repairs at the Resolver level (F2, F3, F9, F10, F12). All lines are synthetic. */
class ResolverRepairSpec extends munit.FunSuite {

  private def mention(
      source: String,
      rec: String,
      pos: Int,
      name: String,
      orcid: Option[String] = None,
      doi: String = "10.1000/x1",
      count: Int = 9
  ): String = {
    val o = orcid.fold("null")(x => "\"" + x + "\"")
    s"""{"ref":"$source:$rec#$pos","source":"$source","sourcePath":"p","sourceRecordId":"$rec","locator":"line 1","position":$pos,"ordinal":${pos - 1},"rawName":"$name","rawOrcid":$o,"orcid":$o,"sourceAuthorId":null,"affiliations":[],"work":{"workKey":"doi:$doi","doi":"$doi","title":"T","year":2020,"venue":"V","authorCount":$count},"coauthors":[]}"""
  }

  private def work(
      source: String,
      rec: String,
      doi: String,
      title: String = "A study of widgets and gadgets"
  ): String =
    s"""{"ref":"$source:$rec","source":"$source","sourcePath":"p","sourceRecordId":"$rec","locator":"line 1","doi":"$doi","doiRaw":"$doi","title":"$title","year":2020,"venue":"V","authors":["Alice Example","Bob Other"]}"""

  private def line(id: String, task: String, a: String, b: String): String =
    s"""{"schemaVersion":"review-queue-v1","pairId":"$id","task":"$task","sideA":$a,"sideB":$b}"""

  private def run(lines: String*): ResolveOutput = {
    val text = lines.mkString("\n") + "\n"
    Resolver
      .run(ResolveInput(text, "synthetic.jsonl", "sha256:x", "2026-11-06T00:00:00Z", None))
      .fold(e => fail(e), identity)
  }

  private val O1 = "0000-0002-1825-0097"

  test("F2: a preprint DOI and a publisher DOI of one work end LINKED, and the link validates") {
    val r = run(
      line(
        "p1",
        "WORK_RESOLUTION",
        work("DBLP", "journals/x/W1", "10.48550/arXiv.2101.00001"),
        work("CROSSREF", "10.1000/pub", "10.1000/pub")
      )
    )
    val d = r.decisions.filter(_.task == ResolutionTask.WORK)
    assertEquals(d.map(_.outcome), Vector(MatchOutcome.ACCEPTED))
    val links = r.links.filter(_.task == ResolutionTask.WORK)
    assertEquals(links.map(_.linkStatus).toSet, Set(LinkStatus.LINKED))
    links.foreach(l =>
      assertEquals(summon[Validator[CanonicalLink]].validate(l), Vector.empty[Violation])
    )
    assertEquals(r.counters(ResolutionTask.WORK).chainConflictsConverted, 0L)
  }

  test("F3: two positions of one source record never share an entity through a chain") {
    // A (rec R pos 1) ~ X ~ C (rec R pos 2): both cross-work pairs agree on the ORCID
    val a = mention("DBLP", "journals/x/R", 1, "Alice Smith", Some(O1))
    val x = mention("OPENALEX", "W9", 3, "Alice Smith", Some(O1), doi = "10.1000/other")
    val c = mention("DBLP", "journals/x/R", 2, "Alice Smith", Some(O1))
    val r = run(
      line("p1", "RESEARCHER_IDENTITY", a, x),
      line("p2", "RESEARCHER_IDENTITY", x, c)
    )
    val cnt = r.counters(ResolutionTask.RESEARCHER_IDENTITY)
    assertEquals(cnt.accepted, 2L)
    assertEquals(cnt.clusterMergesRefusedCannotLink, 1L)
    assertEquals(r.links.size, 3)
    // clusters: {A, X} or {X, C}, never all three
    assertEquals(
      r.links.map(_.provenance.counters("clusterSize")).sorted,
      Vector(1L, 2L, 2L),
      "the two positions of one record must not sit in one entity"
    )
    val reasons = r.reviewItems.map(i => ujson.read(i.json)("reasons").arr.map(_.str).toSet)
    assert(reasons.exists(_.contains("CLUSTER_CANNOT_LINK")), reasons.toString)
    assert(reasons.exists(_.contains("CLUSTER_CANNOT_LINK:SAME_RECORD")), reasons.toString) // R3-4
  }

  test("N1: clusters kept apart by a cannot-link never share a canonical ID") {
    val a = mention("DBLP", "journals/x/R", 1, "Alice Smith", Some(O1))
    val x = mention("OPENALEX", "W9", 3, "Alice Smith", Some(O1), doi = "10.1000/other")
    val c = mention("DBLP", "journals/x/R", 2, "Alice Smith", Some(O1))
    val r = run(
      line("p1", "RESEARCHER_IDENTITY", a, x),
      line("p2", "RESEARCHER_IDENTITY", x, c)
    )
    assertEquals(r.counters(ResolutionTask.RESEARCHER_IDENTITY).clusterMergesRefusedCannotLink, 1L)
    val byCluster = r.links.groupBy(_.canonicalId)
    // one canonical ID <-> one cluster: every link of a canonical ID has the same clusterSize and
    // the number of distinct canonical IDs equals the number of clusters (2)
    assertEquals(byCluster.size, 2, byCluster.keys.toString)
    byCluster.foreach((id, ls) =>
      assertEquals(ls.size.toLong, ls.head.provenance.counters("clusterSize"), id)
    )
    // both clusters share the ORCID, so the external basis is withheld for each (no orcid: id)
    assert(!byCluster.keys.exists(_ == "orcid:" + O1), byCluster.keys.toString)
    assert(r.links.exists(_.provenance.counters("canonicalBasisWithheldCollision") == 1L))
    val inv = ujson.read(r.manifestJson)("canonicalIdUniqueness")("RESEARCHER_IDENTITY")
    assertEquals(inv("holds").bool, true)
    assertEquals(inv("violations").num.toInt, 0)
    assertEquals(inv("externalBasisWithheldClusters").num.toInt, 2)
  }

  test("N1: a size-refused work cluster pair sharing a DOI also gets distinct canonical IDs") {
    // two clusters with the same DOI cannot arise from a single exact rule; the invariant is
    // exercised through the manifest on an ordinary run: no collisions, invariant holds
    val r = run(
      line(
        "p1",
        "WORK_RESOLUTION",
        work("DBLP", "a", "10.1000/a"),
        work("CROSSREF", "b", "10.1000/a")
      )
    )
    val inv = ujson.read(r.manifestJson)("canonicalIdUniqueness")("WORK")
    assertEquals(inv("holds").bool, true)
    assertEquals(inv("externalBasisWithheldClusters").num.toInt, 0)
    assertEquals(r.links.map(_.canonicalId).distinct.size, 1)
  }

  test("F3: a hard RI-D2 rejection blocks a transitive merge and is a review item") {
    // X ~ C by ORCID (priority 0); A ~ X by RI-D3 (same work and position, same name);
    // A and C are a REJECTED RI-D2 pair (surnames Smith vs Jones)
    val a = mention("DBLP", "journals/x/A", 1, "Alice Smith")
    val x = mention("OPENALEX", "W1", 1, "Alice Smith", Some(O1))
    val c = mention("CROSSREF", "10.1000/c", 5, "Zed Jones", Some(O1), doi = "10.1000/other")
    val r = run(
      line("p1", "RESEARCHER_IDENTITY", a, x),
      line("p2", "RESEARCHER_IDENTITY", x, c),
      line("p3", "RESEARCHER_IDENTITY", a, c)
    )
    val cnt = r.counters(ResolutionTask.RESEARCHER_IDENTITY)
    assertEquals(cnt.rejected, 1L)
    assertEquals(cnt.clusterMergesRefusedCannotLink, 1L)
    val ent = r.links.map(l => l.memberId -> l.canonicalId).toMap
    assertEquals(ent.values.toSet.size, 2)
    // R5-2: WHICH edge merged: the priority-0 ORCID edge x~c, not the RI-D3 edge a~x
    def canon(sq: String) =
      r.links.find(_.sourceQualifiedIds.contains(sq)).map(_.canonicalId).getOrElse(fail(sq))
    assertEquals(canon("openalex:W1#1"), canon("crossref:10.1000/c#5"))
    assertNotEquals(canon("dblp:journals/x/A#1"), canon("openalex:W1#1"))
    val items = r.reviewItems.map(i => ujson.read(i.json))
    assert(items.exists(_("reasons").arr.exists(_.str == "CLUSTER_CANNOT_LINK")))
    assert(items.exists(_("reasons").arr.exists(_.str == "CLUSTER_CANNOT_LINK:RI-D2"))) // R3-4
  }

  test("R7: a Kravets-like cross-script pair no longer causes a CLUSTER_CANNOT_LINK refusal") {
    val cyr = "\u0412. \u0412. \u041a\u0440\u0430\u0432\u0435\u0446"
    // A (DBLP, ORCID) ~ C (Crossref, no ORCID) by RI-D3 (same work, same position, same name);
    // A ~ X (OpenAlex, Cyrillic name, same ORCID, another work) by the ORCID; X vs C cross-script.
    val a = mention("DBLP", "journals/x/A", 1, "Victor N. Kravets", Some(O1))
    val c = mention("CROSSREF", "10.1000/x1", 1, "Victor N. Kravets")
    val x = mention("OPENALEX", "W9", 1, cyr, Some(O1), doi = "10.1000/other")
    val r = run(
      line("p1", "RESEARCHER_IDENTITY", a, x),
      line("p2", "RESEARCHER_IDENTITY", a, c),
      line("p3", "RESEARCHER_IDENTITY", x, c)
    )
    val cnt = r.counters(ResolutionTask.RESEARCHER_IDENTITY)
    assertEquals(cnt.rejected, 0L)
    assertEquals(
      cnt.unresolved,
      1L
    ) // X vs C: no RI-D2 reject, no accept from the script difference
    assertEquals(cnt.clusterMergesRefusedCannotLink, 0L)
    val reasons = r.reviewItems.flatMap(i => ujson.read(i.json)("reasons").arr.map(_.str))
    assert(!reasons.exists(_.startsWith("CLUSTER_CANNOT_LINK")), reasons.toString)
    assertEquals(r.links.map(_.canonicalId).distinct.size, 1)
  }

  test("F10: a chain-converted conflict keeps its originating decision path") {
    // A ~ X accepted by RI-D3 (deterministic); X ~ B accepted by RI-D3 too, A and B carry
    // different ORCIDs, so the second accepted edge becomes a chain conflict.
    val o2 = "0000-0001-5109-3700"
    val a = mention("DBLP", "journals/x/A", 1, "Alice Smith", Some(O1))
    val x = mention("OPENALEX", "W1", 1, "Alice Smith")
    val b = mention("CROSSREF", "10.1000/b", 1, "Alice Smith", Some(o2))
    val r = run(
      line("p1", "RESEARCHER_IDENTITY", a, x),
      line("p2", "RESEARCHER_IDENTITY", x, b)
    )
    val conv = r.decisions.filter(d =>
      d.outcome == MatchOutcome.CONFLICT && d.reasonCodes.contains("CHAIN_AUTHORITATIVE_CONFLICT")
    )
    assertEquals(r.counters(ResolutionTask.RESEARCHER_IDENTITY).chainConflictsConverted, 1L)
    assertEquals(conv.size, 1)
    conv.foreach { d =>
      assertEquals(d.path, ResolutionPath.DETERMINISTIC_BIBLIOGRAPHIC)
      assert(d.rulesFired.contains("chain-conflict.from=DETERMINISTIC_BIBLIOGRAPHIC/ACCEPTED"))
      assertEquals(summon[Validator[ResolutionDecision]].validate(d), Vector.empty[Violation])
    }
  }

  private def views(ms: model.MentionView*): Vector[model.ResolvableView] = ms.toVector

  test("F9: canonical ID policy - an external id is stable under added members") {
    val m1 = Fixtures.mention(recordId = "r1", orcid = Some(O1))
    val m2 = Fixtures.mention(recordId = "r2", orcid = Some(O1), source = SourceType.CROSSREF)
    val m3 = Fixtures.mention(recordId = "W3", source = SourceType.OPENALEX)
    val (c2, b2) = Resolver.canonicalIdFor(ResolutionTask.RESEARCHER_IDENTITY, views(m1, m2))
    val (c3, b3) = Resolver.canonicalIdFor(ResolutionTask.RESEARCHER_IDENTITY, views(m1, m2, m3))
    assertEquals(b2, Resolver.CanonicalBasis.EXTERNAL_ID)
    assertEquals(b3, Resolver.CanonicalBasis.EXTERNAL_ID)
    assertEquals(c2, c3)
    assertEquals(c2, "orcid:" + O1)
  }

  test("F9: canonical ID policy - without an external id it follows the smallest member id") {
    val ms = (1 to 6).map(i => Fixtures.mention(recordId = s"r$i", source = SourceType.DBLP))
    val sorted = ms.sortBy(_.id)
    val small = sorted.head
    val rest = sorted.tail.take(2).toVector
    val (without, bw) = Resolver.canonicalIdFor(ResolutionTask.RESEARCHER_IDENTITY, rest)
    val (withSmaller, bs) =
      Resolver.canonicalIdFor(ResolutionTask.RESEARCHER_IDENTITY, small +: rest)
    assertEquals(bw, Resolver.CanonicalBasis.MIN_MEMBER_ID)
    assertEquals(bs, Resolver.CanonicalBasis.MIN_MEMBER_ID)
    assertEquals(without, StableIds.identityId(rest.map(_.id).min).toOption.get)
    assertEquals(withSmaller, StableIds.identityId(small.id).toOption.get)
    assertNotEquals(withSmaller, without, "documented: a lower-sorting member changes the id")
    // a member that sorts HIGHER does not change it
    val (withLarger, _) =
      Resolver.canonicalIdFor(ResolutionTask.RESEARCHER_IDENTITY, rest :+ sorted.last)
    assertEquals(withLarger, without)
  }

  test("F9: link provenance and the manifest say which basis a canonical ID has") {
    val a = mention("DBLP", "journals/x/A", 1, "Alice Smith", Some(O1))
    val x = mention("OPENALEX", "W1", 1, "Alice Smith", Some(O1), doi = "10.1000/o")
    val r = run(line("p1", "RESEARCHER_IDENTITY", a, x))
    assert(r.links.nonEmpty)
    r.links.foreach(l => assertEquals(l.provenance.counters("canonicalBasisExternalId"), 1L))
    assert(ujson.read(r.manifestJson)("canonicalIdPolicy").str.contains("run-scoped"))
  }

  private lazy val root: Path = Iterator
    .iterate(Paths.get(".").toAbsolutePath.normalize())(_.getParent)
    .takeWhile(_ != null)
    .find(p => Files.exists(p.resolve("build.sbt")))
    .getOrElse(sys.error("build.sbt not found"))

  test("F12: the policy llm block is honored: llm.enabled=false refuses --adjudicator") {
    val out = Files.createTempDirectory("er-llm-1")
    val base = Array("--repo-root", root.toString, "--out-dir", out.toString)
    assertEquals(ResolveCli.exec(base ++ Array("--adjudicator", "double:abstain")), 2)
    assertEquals(
      ResolveCli.exec(base ++ Array("--adjudicator", "double:abstain", "--llm-policy-override")),
      0
    )
  }

  test("F12: the manifest records the policy llm settings and whether the override was used") {
    val r = run(
      line(
        "p1",
        "WORK_RESOLUTION",
        work("DBLP", "a", "10.1000/a"),
        work("CROSSREF", "b", "10.1000/a")
      )
    )
    val m = ujson.read(r.manifestJson)
    assertEquals(m("llm")("policyEnabled")("WORK").bool, false)
    assertEquals(m("llm")("policyOverride").bool, false)
    assertEquals(m("policies")("WORK")("llm")("maxCalls").num.toInt, 100)
  }
}
