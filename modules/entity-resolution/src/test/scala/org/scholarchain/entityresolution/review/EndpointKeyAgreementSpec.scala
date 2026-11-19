package org.scholarchain.entityresolution.review

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, Paths}

import org.scholarchain.core.*
import org.scholarchain.entityresolution.model.MentionIds
import org.scholarchain.entityresolution.run.{InputPair, Intake, Phase4Intake}

/** P13B-ER1-REPAIR-01 item 1 (review round 9, finding P13B-R9-02): the firewall's rule 2 protects
  * the production path only if the Phase 4 intake (`Phase4Intake`, what the `entity-resolution`
  * batch job reads) gives a gold pair's sides the same endpoint IDs as the queue intake
  * (`Intake.readQueue`, what `FirewallArtifact.derive` reads). These tests write the SAME pair as a
  * review-queue line and as a Phase 4 export and compare `FirewallArtifact.endpointKey` on both
  * paths, with one DBLP side and one OpenAlex or Crossref side.
  *
  * Every pair here is SYNTHETIC (written by the test author: `Example`/`Fixture` names,
  * `10.9999/fx.eaN` DOIs, the `conf/fx/EA1` and `W9999000002` records). Like the real export, the
  * OpenAlex and Crossref records carry a DOI work ID (`doi:...`), so their core mention IDs are not
  * the resolver's view IDs; the view IDs come from source, record ID and position on both paths.
  *
  * The last test is the optional counts-only run of the REAL firewall over the committed Phase 4
  * sample export (`src/test/resources/phase4-sample`, real DBLP/OpenAlex/Crossref samples, no
  * label): it reads the bundled artifact and the export only, prints counts only (no pair ID, key
  * or text), calls no adjudicator and reads no label file.
  */
class EndpointKeyAgreementSpec extends munit.FunSuite {

  private val Snapshot = "2026-11-01"
  private val HadoopRun = "run-" + Hashing.hash32("endpoint-key-agreement-spec/hadoop-run", "1")

  private def ok[A](e: Either[?, A]): A = e.fold(x => fail(s"fixture: $x"), identity)

  private def prov(schema: SchemaVersion, dataset: SourceType, record: String): Provenance =
    Provenance(
      schemaVersion = schema.current,
      sourceDataset = dataset,
      sourceVersion = Snapshot,
      sourceRecordId = record,
      inputPath = "s3://example-raw/fixture/snapshot_date=2026-11-01/fixture.jsonl",
      ruleVersion = "fixture-v1",
      runId = HadoopRun,
      outputPath = None,
      counters = Map("recordsIn" -> 1L),
      textHash = None
    )

  /** A synthetic Phase 4 work record; `workId` is the export's work ID (source or DOI namespace).
    */
  private def work(
      source: SourceType,
      rec: String,
      workId: String,
      doi: String,
      year: Int,
      names: Vector[String],
      authorIds: Map[Int, String] = Map.empty
  ): WorkRecord =
    WorkRecord(
      workId = workId,
      source = source,
      sourceRecordId = rec,
      title = s"Synthetic Fixture Study $doi",
      normalizedTitle = s"synthetic fixture study $doi",
      year = Some(year),
      doi = Some(doi),
      authors = names.zipWithIndex.map((n, i) =>
        AuthorMention(
          mentionId = ok(StableIds.mentionId(workId, i)),
          workId = workId,
          ordinal = i,
          rawName = n,
          normalizedName = n.toLowerCase,
          externalIds = authorIds.get(i).fold(Map.empty[String, String])(a => Map("openalex" -> a)),
          provenance = prov(SchemaVersions.AuthorMention, source, rec)
        )
      ),
      provenance = prov(SchemaVersions.Work, source, rec)
    )

  private val dblpDoi = "10.9999/fx.ea1"
  private val oaDoi = "10.9999/fx.ea2"
  private val crDoi = "10.9999/fx.ea3"
  private val dblpRec = "conf/fx/EA1"
  private val oaRec = "W9999000002"
  private val crRec = crDoi

  private val dblp = work(
    SourceType.DBLP,
    dblpRec,
    ok(StableIds.workId("dblp", dblpRec)),
    dblpDoi,
    2019,
    Vector("Zed Fixture", "Alice Example", "Yan Fixture")
  )
  private val openalex = work(
    SourceType.OPENALEX,
    oaRec,
    ok(StableIds.workId("doi", oaDoi)),
    oaDoi,
    2020,
    Vector("Alice Example", "Wu Fixture"),
    Map(0 -> "A9999000001")
  )
  private val crossref = work(
    SourceType.CROSSREF,
    crRec,
    ok(StableIds.workId("doi", crDoi)),
    crDoi,
    2021,
    Vector("Vic Fixture", "Uma Fixture", "Zed Fixture")
  )

  private def candidate(kind: MatchCandidateKind, a: String, b: String, block: String) = {
    val (l, r) = ok(PairOrder.canonical(a, b))
    MatchCandidate(
      candidateId = ok(StableIds.matchCandidateId(kind, l, r, block)),
      kind = kind,
      leftId = l,
      rightId = r,
      blockKey = "fixture|key",
      blockType = block,
      blockSize = 2,
      features = Map("jaroWinkler" -> 0.8),
      featureVersion = "features-v1",
      provenance = prov(SchemaVersions.MatchCandidate, SourceType.DERIVED, "blocking/fixture")
    )
  }

  private def lines[A](
      xs: Vector[A]
  )(using ScholarPickler.ReadWriter[A], Validator[A]): Vector[String] =
    xs.map(x => ok(Contracts.write(x)))

  /** The three synthetic pairs, on the Phase 4 path: DBLP position 2 vs OpenAlex position 1 and
    * DBLP position 1 vs Crossref position 3 (RESEARCHER_IDENTITY), DBLP vs Crossref (WORK).
    */
  private lazy val phase4: Phase4Intake.Result = Phase4Intake.build(
    lines(Vector(dblp, openalex, crossref)),
    lines(
      Vector(
        candidate(
          MatchCandidateKind.RESEARCHER_MENTION,
          dblp.authors(1).mentionId,
          openalex.authors(0).mentionId,
          "NAME_INITIALS"
        ),
        candidate(
          MatchCandidateKind.RESEARCHER_MENTION,
          crossref.authors(2).mentionId,
          dblp.authors(0).mentionId,
          "NAME_INITIALS"
        ),
        candidate(MatchCandidateKind.WORK, dblp.workId, crossref.workId, "TITLE_YEAR")
      )
    )
  )

  // ---- the same pairs as review-queue lines (review-queue-v1, the format derive reads) ----------

  private def mentionSide(
      source: String,
      rec: String,
      pos: Int,
      name: String,
      doi: String,
      extra: String = ""
  ) =
    s"""{"ref":"$source:$rec#$pos","source":"$source","sourcePath":"fixture","sourceRecordId":"$rec","locator":"line 1","position":$pos,"ordinal":${pos - 1},"rawName":"$name","rawOrcid":null,"orcid":null$extra,"affiliations":[],"work":{"workKey":"doi:$doi","doi":"$doi","title":"Synthetic Fixture Study $doi","year":2020,"venue":"Venue Fixture","authorCount":3},"coauthors":[]}"""

  private def workSide(source: String, rec: String, doi: String) =
    s"""{"ref":"$source:$rec","source":"$source","sourcePath":"fixture","sourceRecordId":"$rec","locator":"line 1","doi":"$doi","title":"Synthetic Fixture Study $doi","year":2020,"authors":["Zed Fixture"]}"""

  private def queueLine(id: String, task: String, a: String, b: String) =
    s"""{"schemaVersion":"review-queue-v1","pairId":"$id","task":"$task","sideA":$a,"sideB":$b}"""

  private def queuePair(line: String): InputPair = {
    val r = Intake.readQueue(line + "\n")
    assertEquals(r.invalid.map(_.reason), Vector.empty[String])
    r.pairs match {
      case Vector(p) => p
      case other     => fail(s"expected one queue pair, got ${other.size}")
    }
  }

  private val dblpOa = mentionSide("DBLP", dblpRec, 2, "Alice Example", dblpDoi)
  private def oaSide(rec: String) =
    mentionSide("OPENALEX", rec, 1, "Alice Example", oaDoi, ""","sourceAuthorId":"A9999000001"""")
  private val dblpCr = mentionSide("DBLP", dblpRec, 1, "Zed Fixture", dblpDoi)
  private val crSide = mentionSide("CROSSREF", crRec, 3, "Zed Fixture", crDoi)

  private def key(p: InputPair): String =
    FirewallArtifact.endpointKey(p.task, p.left.id, p.right.id)

  /** The Phase 4 pair with these endpoint IDs (either orientation). */
  private def phase4Pair(task: ResolutionTask, ids: Set[String]): InputPair =
    phase4.pairs.find(p => p.task == task && Set(p.left.id, p.right.id) == ids) match {
      case Some(p) => p
      case None    => fail("the Phase 4 path has no pair with the queue pair's endpoints")
    }

  test("the synthetic Phase 4 export is read whole: three pairs, nothing invalid") {
    assertEquals(phase4.invalid.map(_.reason), Vector.empty[String])
    assertEquals(phase4.pairs.size, 3)
    assertEquals(
      phase4.pairs.map(_.task).sortBy(_.toString),
      Vector(
        ResolutionTask.RESEARCHER_IDENTITY,
        ResolutionTask.RESEARCHER_IDENTITY,
        ResolutionTask.WORK
      )
    )
    // the OpenAlex and Crossref exports carry DOI work IDs, so their core mention IDs differ from
    // the resolver view IDs (the agreement below is therefore not a coincidence of one ID scheme)
    assertNotEquals(
      openalex.authors(0).mentionId,
      ok(viewMentionId(SourceType.OPENALEX, oaRec, 1))
    )
  }

  private def viewMentionId(s: SourceType, rec: String, pos: Int): Either[Violation, String] =
    MentionIds.mentionId(s, rec, pos)

  test("RESEARCHER_IDENTITY, DBLP vs OpenAlex: the queue and Phase 4 endpoint keys are equal") {
    val q = queuePair(queueLine("pair-fx-oa", "RESEARCHER_IDENTITY", dblpOa, oaSide(oaRec)))
    val p = phase4Pair(ResolutionTask.RESEARCHER_IDENTITY, Set(q.left.id, q.right.id))
    assertEquals(key(p), key(q))
    assertEquals(
      Set(p.left.id, p.right.id),
      Set(
        ok(viewMentionId(SourceType.DBLP, dblpRec, 2)),
        ok(viewMentionId(SourceType.OPENALEX, oaRec, 1))
      )
    )
    // the other orientation of the queue line, and a URL-prefixed OpenAlex record ID (normalised
    // by the work-ID rule), give the same key
    val swapped = queuePair(queueLine("pair-fx-oa-2", "RESEARCHER_IDENTITY", oaSide(oaRec), dblpOa))
    assertEquals(key(swapped), key(p))
    val url = queuePair(
      queueLine(
        "pair-fx-oa-3",
        "RESEARCHER_IDENTITY",
        dblpOa,
        oaSide("https://openalex.org/" + oaRec)
      )
    )
    assertEquals(key(url), key(p))
  }

  test("RESEARCHER_IDENTITY, DBLP vs Crossref: the queue and Phase 4 endpoint keys are equal") {
    val q = queuePair(queueLine("pair-fx-cr", "RESEARCHER_IDENTITY", crSide, dblpCr))
    val p = phase4Pair(ResolutionTask.RESEARCHER_IDENTITY, Set(q.left.id, q.right.id))
    assertEquals(key(p), key(q))
    assertNotEquals(
      key(p),
      key(
        phase4Pair(
          ResolutionTask.RESEARCHER_IDENTITY,
          Set(
            ok(viewMentionId(SourceType.DBLP, dblpRec, 2)),
            ok(viewMentionId(SourceType.OPENALEX, oaRec, 1))
          )
        )
      )
    )
  }

  test("WORK, DBLP vs Crossref: the queue and Phase 4 endpoint keys are equal") {
    val q = queuePair(
      queueLine(
        "pair-fx-w",
        "WORK",
        workSide("DBLP", dblpRec, dblpDoi),
        workSide("CROSSREF", crRec, crDoi)
      )
    )
    val p = phase4Pair(ResolutionTask.WORK, Set(q.left.id, q.right.id))
    assertEquals(key(p), key(q))
    assertEquals(
      Set(p.left.id, p.right.id),
      Set(ok(StableIds.workId("dblp", dblpRec)), ok(StableIds.workId("crossref", crRec)))
    )
  }

  test("non-vacuous: another position, source or task gives another key") {
    val q = queuePair(queueLine("pair-fx-oa", "RESEARCHER_IDENTITY", dblpOa, oaSide(oaRec)))
    val otherPos = queuePair(
      queueLine(
        "pair-fx-x1",
        "RESEARCHER_IDENTITY",
        mentionSide("DBLP", dblpRec, 3, "Alice Example", dblpDoi),
        oaSide(oaRec)
      )
    )
    val otherSource = queuePair(
      queueLine(
        "pair-fx-x2",
        "RESEARCHER_IDENTITY",
        dblpOa,
        mentionSide("CROSSREF", oaRec, 1, "Alice Example", oaDoi)
      )
    )
    assertEquals(Set(key(q), key(otherPos), key(otherSource)).size, 3)
    assertNotEquals(
      FirewallArtifact.endpointKey(ResolutionTask.WORK, q.left.id, q.right.id),
      key(q)
    )
  }

  test("a synthetic firewall built from the queue-path key refuses the Phase 4 pair") {
    val q = queuePair(queueLine("pair-fx-oa", "RESEARCHER_IDENTITY", dblpOa, oaSide(oaRec)))
    val p = phase4Pair(ResolutionTask.RESEARCHER_IDENTITY, Set(q.left.id, q.right.id))
    val fakeId = "pair-" + Hashing.hash32("endpoint-key-agreement-spec/fixture", "1")
    val fw = ok(AdjudicationFirewall.synthetic(Seq(FirewallEntry(fakeId, key(q), Split.HELD_OUT))))
    assert(fw.refuses(p.task, p.left.id, p.right.id))
    assert(fw.refuses(p.task, p.right.id, p.left.id))
    // the Phase 4 pair ID is the candidate ID, not the gold pair ID: only rule 2 can catch it
    assert(p.pairId.startsWith("mc-v1:"), p.pairId)
    assert(fw.admit(Seq(p.pairId)).isRight)
    assert(fw.admitPairs(Seq(FirewallQuery(p.pairId, p.task, p.left.id, p.right.id))).isLeft)
    // the other synthetic Phase 4 pairs are admitted
    phase4.pairs.filterNot(_ == p).foreach(o => assert(!fw.refuses(o.task, o.left.id, o.right.id)))
  }

  // ---- optional: counts-only run of the REAL firewall over the committed Phase 4 sample ----------

  test("counts only: the real firewall's rule 2 over the committed phase4-sample export") {
    val root: Path =
      ReviewCli.findRepoRoot(Paths.get(".")).getOrElse(sys.error("build.sbt not found"))
    val res = root.resolve("modules/entity-resolution/src/test/resources/phase4-sample")
    def read(f: String) =
      Files.readString(res.resolve(f), StandardCharsets.UTF_8).linesIterator.toVector
    val r = Phase4Intake.build(
      read("selected-works.jsonl"),
      read("match-candidates.jsonl"),
      read("pair-candidates.jsonl")
    )
    val fw = AdjudicationFirewall.load().fold(e => fail(e), identity)
    val bundled = AdjudicationFirewall.resourceBytes.fold(e => fail(e), identity)
    val entries = FirewallArtifact
      .parse(new String(bundled, StandardCharsets.UTF_8))
      .fold(e => fail(e), identity)
      .entries
    val partitionOfKey = entries.map(e => e.endpointKey -> e.partition).toMap
    val goldIds = entries.map(_.pairId).toSet
    def partitions(ps: Vector[InputPair]): Vector[Split] =
      ps.flatMap(p => partitionOfKey.get(key(p)))
    val cand = partitions(r.pairs)
    val coauthor = partitions(r.coauthorPairs)
    val heldOut =
      (r.pairs ++ r.coauthorPairs).filter(p => fw.refuses(p.task, p.left.id, p.right.id))
    // rule 2 (the gate) refuses exactly the pairs whose key is a HELD_OUT key of the artifact
    assertEquals(heldOut.size, (cand ++ coauthor).count(_ == Split.HELD_OUT))
    // no Phase 4 pair ID is a gold pair ID: rule 1 cannot match on this path, only rule 2 can
    assertEquals((r.pairs ++ r.coauthorPairs).count(p => goldIds.contains(p.pairId)), 0)
    println(
      s"[counts-only] phase4-sample: candidatePairs=${r.pairs.size} coauthorPairs=${r.coauthorPairs.size} " +
        s"endpointKeyMatches: candidate CALIBRATION=${cand.count(_ == Split.CALIBRATION)} HELD_OUT=${cand.count(_ == Split.HELD_OUT)}; " +
        s"coauthor CALIBRATION=${coauthor.count(_ == Split.CALIBRATION)} HELD_OUT=${coauthor.count(_ == Split.HELD_OUT)}; " +
        s"gateRefused=${heldOut.size}"
    )
    // the gold queue was drawn from this Phase 4 run, so rule 2 must find gold pairs here
    assert(cand.size + coauthor.size > 0, "no Phase 4 sample pair has a gold endpoint key")
  }
}
