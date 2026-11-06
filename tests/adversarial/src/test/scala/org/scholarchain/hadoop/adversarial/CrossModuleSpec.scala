package org.scholarchain.hadoop.adversarial

import java.nio.file.Files

import scala.jdk.CollectionConverters.*

import org.scholarchain.core.*
import org.scholarchain.hadoop.*

/** Category 7: hadoop output against the `core` contracts. One pipeline run over the committed
  * samples (harness executor: real task classes, SIMULATED shuffle) is read back through
  * `Contracts.read` and checked with the core ID functions; the committed sample identifiers are
  * checked with the same functions; three runs with different run id, reducers and split sizes must
  * be logically equivalent.
  */
class CrossModuleSpec extends AdvSuite {
  import Kit.*

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(300, "s")

  private val out = tmp("adv-cross")

  private lazy val runA: PipeRun =
    runPipeline(SampleInputs, attempt = 1, reducers = 3, split = 20000L, out = Some(out))
      .fold(e => throw new AssertionError(e), identity)

  private def read[T](stream: String)(using
      rw: ScholarPickler.ReadWriter[T],
      v: Validator[T]
  ): Vector[(String, T)] =
    runA.seq(stream).map { (k, json) =>
      k -> Contracts.read[T](json).fold(vs => fail(s"$stream $k: $vs"), identity)
    }

  // ---- every record reads back ---------------------------------------------------------------------

  test("every row of every entity export reads back through Contracts.read, keyed by its own id") {
    val works = read[WorkRecord](Streams.Works)
    assert(works.nonEmpty)
    works.foreach((k, w) => assertEquals(k, w.workId))
    read[AuthorMention](Streams.Mentions).foreach((k, m) => assertEquals(k, m.mentionId))
    read[WorkRecord](Streams.SelectedWorks).foreach((k, w) => assertEquals(k, w.workId))
    read[Venue](Streams.Venues).foreach((k, v) => assertEquals(k, v.venueId))
    read[Topic](Streams.Topics).foreach((k, t) => assertEquals(k, t.topicId))
    read[Institution](Streams.Institutions).foreach((k, i) => assertEquals(k, i.institutionId))
    assert(read[AuthorEnrichment](Streams.Enrichment).nonEmpty)
    assert(read[WorkTopicLink](Streams.WorkTopicLinks).nonEmpty)
    read[PublicationTeam](Streams.Teams).foreach((k, t) => assertEquals(k, t.workId))
    read[AuthorshipRecord](Streams.AuthorPapers).foreach((k, a) =>
      assertEquals(k, s"${a.mentionId}|${a.workId}")
    )
    read[CoauthorPairCandidate](Streams.PairCandidates).foreach { (k, c) =>
      assertEquals(k, s"${c.researcherA}|${c.researcherB}|${c.workId}")
    }
    val mc = read[MatchCandidate](Streams.MatchCandidates)
    assert(mc.nonEmpty)
    mc.foreach((k, c) => assertEquals(k, c.candidateId))
  }

  test("text exports are valid JSON lines with their documented schema versions") {
    val schema = Map(
      Streams.Rejects -> ("rejectSchemaVersion", "reject-v1"),
      Streams.Conflicts -> ("conflictSchemaVersion", "conflict-v1"),
      "overflow" -> ("overflowSchemaVersion", "overflow-v1"),
      Streams.InvalidOrcid -> ("evidenceSchemaVersion", "identifier-evidence-v1"),
      Streams.IdentifierEvidence -> ("evidenceSchemaVersion", "identifier-evidence-v1")
    )
    schema.foreach { case (s, (field, ver)) =>
      runA.lines(s).foreach(l => assertEquals(ujson.read(l)(field).str, ver, s"$s: $l"))
    }
    runA.lines(Streams.Rejects).map(ujson.read(_)).foreach { r =>
      assert(r("offset").isInstanceOf[ujson.Num], "offset must be a JSON number")
      assert(r("reasonCode").str.nonEmpty)
    }
  }

  // ---- identifiers against the core functions ------------------------------------------------------

  test(
    "ids in the output pass the core ID functions; DOIs equal Doi.canonical; ORCIDs have valid check digits"
  ) {
    read[WorkRecord](Streams.Works).foreach { (_, w) =>
      assert(IdFormat.isWorkId(w.workId), w.workId)
      w.doi.foreach { d =>
        assertEquals(Doi.canonical(d), Right(d))
        assert(Doi.isCanonical(d))
        assertEquals(w.workId, "doi:" + d)
      }
      if (w.doi.isEmpty) assert(!w.workId.startsWith("doi:"), w.workId)
      w.venueId.foreach(v => assert(IdFormat.isVenueId(v), v))
      w.authors.foreach { m =>
        assert(IdFormat.isMentionId(m.mentionId))
        assertEquals(Right(m.mentionId), StableIds.mentionId(w.workId, m.ordinal))
        m.orcid.foreach(o => assertEquals(StableIds.canonicalOrcid(o), Right(o)))
        assertEquals(m.normalizedName, TextNorm.normalizeName(m.rawName))
      }
      assertEquals(w.authors.map(_.ordinal), w.authors.indices.toVector)
      assertEquals(w.normalizedTitle, TextNorm.normalizeTitle(w.title))
    }
    read[Institution](Streams.Institutions).foreach((_, i) =>
      assert(IdFormat.isInstitutionId(i.institutionId))
    )
    read[Topic](Streams.Topics).foreach((_, t) => assert(IdFormat.isTopicId(t.topicId)))
    read[AuthorshipRecord](Streams.AuthorPapers).foreach { (_, a) =>
      assert(IdFormat.isResearcherId(a.researcherId), a.researcherId)
      assertEquals(StableIds.identityId(a.mentionId), Right(a.researcherId))
      assertEquals(a.resolutionConfidence, 0.0)
    }
    read[PublicationTeam](Streams.Teams).foreach { (_, t) =>
      assert(t.researcherIds.forall(IdFormat.isResearcherId))
      assertEquals(t.researcherIds, t.researcherIds.distinct.sorted)
      assertEquals(t.unresolvedMentionIds, Vector.empty)
    }
    read[CoauthorPairCandidate](Streams.PairCandidates).foreach { (_, c) =>
      assert(IdFormat.isResearcherId(c.researcherA) && IdFormat.isResearcherId(c.researcherB))
      assert(c.researcherA.compareTo(c.researcherB) < 0)
      assert(IdFormat.isWorkId(c.workId))
    }
    read[MatchCandidate](Streams.MatchCandidates).foreach { (_, c) =>
      assert(IdFormat.isMatchCandidateId(c.candidateId))
      assert(c.leftId.compareTo(c.rightId) < 0)
      assert(
        c.features.values.forall(v => !v.isNaN && !v.isInfinite && v >= 0.0 && v <= 1.0),
        c.features.toString
      )
      assertEquals(c.featureVersion, BlockingLogic.FeatureVersion)
      assert(c.blockSize >= 2 && c.blockSize <= RunConfig.DefaultMaxBlockSize)
      c.kind match {
        case MatchCandidateKind.RESEARCHER_MENTION =>
          assert(IdFormat.isMentionId(c.leftId) && IdFormat.isMentionId(c.rightId))
        case _ => assert(IdFormat.isWorkId(c.leftId) && IdFormat.isWorkId(c.rightId))
      }
    }
  }

  test(
    "the committed sample identifiers pass the core ID functions (DBLP ee DOIs, OpenAlex ids/DOIs/ORCIDs/ROR, Crossref DOIs)"
  ) {
    def lines(rel: String): Vector[String] =
      Files.readAllLines(TestSupport.dataset(rel)).asScala.toVector.filter(_.trim.nonEmpty)
    // DBLP: every doi.org ee link
    val xml = new String(Files.readAllBytes(TestSupport.dblpSample), "UTF-8")
    val dois =
      "<ee>(https?://(?:dx\\.)?doi\\.org/[^<]+)</ee>".r.findAllMatchIn(xml).map(_.group(1)).toVector
    assert(dois.nonEmpty)
    val badDblp = dois.filter(d => Doi.canonical(d).isLeft)
    // OpenAlex works and authors
    val oaw = lines("samples/openalex/openalex-works-sample.jsonl").map(ujson.read(_))
    oaw.foreach { w =>
      val id = w("id").str.stripPrefix("https://openalex.org/")
      assert(StableIds.workId("openalex", id).isRight, id)
      w.obj
        .get("doi")
        .collect { case ujson.Str(d) => d }
        .foreach(d => assert(Doi.canonical(d).isRight || d.contains('%'), d))
      w("authorships").arr.foreach { a =>
        a("author").obj
          .get("id")
          .collect { case ujson.Str(i) => i }
          .foreach(i =>
            assert(IdFormat.isBareOpenAlexAuthor(i.stripPrefix("https://openalex.org/")), i)
          )
        a("author").obj
          .get("orcid")
          .collect { case ujson.Str(o) => o }
          .foreach(o =>
            assert(StableIds.canonicalOrcid(o).isRight, s"sample ORCID fails core check: $o")
          )
      }
    }
    val oaa = lines("samples/openalex/openalex-authors-sample.jsonl").map(ujson.read(_))
    oaa.foreach { a =>
      assert(
        IdFormat.isBareOpenAlexAuthor(a("id").str.stripPrefix("https://openalex.org/")),
        a("id").str
      )
      a.obj
        .get("orcid")
        .collect { case ujson.Str(o) => o }
        .foreach(o =>
          assert(StableIds.canonicalOrcid(o).isRight, s"sample ORCID fails core check: $o")
        )
      val rors = "https://ror.org/[0-9a-z]+".r.findAllIn(ujson.write(a)).toVector
      rors.foreach(r => assert(Ror.normalize(r).isRight, s"sample ROR fails checksum: $r"))
    }
    val cr = lines("samples/crossref/crossref-works-sample.jsonl").map(ujson.read(_))
    val badCrossref = cr.map(_("DOI").str).filter(d => Doi.canonical(d).isLeft)
    assert(badDblp.isEmpty, s"DBLP sample DOIs rejected by core: $badDblp")
    assert(badCrossref.isEmpty, s"Crossref sample DOIs rejected by core: $badCrossref")
    // the sibling list the dataset-engineer committed next to the DBLP sample
    lines("samples/dblp/dblp-2026-11-01-sample-dois.txt").foreach { d =>
      assert(Doi.canonical(d).isRight || d.contains('%'), d)
    }
    assert(oaw.nonEmpty && oaa.nonEmpty && cr.nonEmpty)
  }

  // ---- provenance --------------------------------------------------------------------------------

  test(
    "provenance on every record of every provenance-carrying stream: dataset, version, record id, input path, rule version, run id"
  ) {
    def check(p: Provenance, what: String, expectDerived: Boolean): Unit = {
      assert(p.schemaVersion.nonEmpty, what)
      assert(p.sourceVersion.nonEmpty, what)
      assert(p.sourceRecordId.nonEmpty, what)
      assert(p.inputPath.nonEmpty, what)
      assert(p.ruleVersion.nonEmpty, what)
      assert(IdFormat.isRunId(p.runId), what)
      if (expectDerived) assertEquals(p.sourceDataset, SourceType.DERIVED, what)
      else assert(p.sourceDataset != SourceType.DERIVED, what)
    }
    read[WorkRecord](Streams.Works).foreach { (_, w) =>
      check(w.provenance, s"work ${w.workId}", false)
      assertEquals(w.provenance.sourceDataset, w.source)
      w.authors.foreach(m => check(m.provenance, s"mention ${m.mentionId}", false))
    }
    read[AuthorMention](Streams.Mentions).foreach((k, m) =>
      check(m.provenance, s"mention $k", false)
    )
    read[Venue](Streams.Venues).foreach((k, v) => check(v.provenance, s"venue $k", false))
    read[Topic](Streams.Topics).foreach((k, v) => check(v.provenance, s"topic $k", false))
    read[Institution](Streams.Institutions).foreach((k, v) =>
      check(v.provenance, s"institution $k", false)
    )
    read[AuthorEnrichment](Streams.Enrichment).foreach((k, v) =>
      check(v.provenance, s"enrichment $k", false)
    )
    read[WorkTopicLink](Streams.WorkTopicLinks).foreach((k, v) =>
      check(v.provenance, s"link $k", false)
    )
    read[PublicationTeam](Streams.Teams).foreach((k, v) => check(v.provenance, s"team $k", true))
    read[AuthorshipRecord](Streams.AuthorPapers).foreach((k, v) =>
      check(v.provenance, s"authorship $k", true)
    )
    read[CoauthorPairCandidate](Streams.PairCandidates).foreach((k, v) =>
      check(v.provenance, s"pair $k", true)
    )
    read[MatchCandidate](Streams.MatchCandidates).foreach((k, v) =>
      check(v.provenance, s"candidate $k", true)
    )
    // mapper-side provenance points at the input file and the byte offset
    read[WorkRecord](Streams.Works).filter(_._2.source == SourceType.DBLP).foreach { (_, w) =>
      assert(w.provenance.inputPath.endsWith("dblp-2026-11-01-sample.xml"), w.provenance.inputPath)
      assert(w.provenance.counters.contains("input_offset"))
      assertEquals(w.provenance.sourceVersion, "2026-11-01")
    }
    // rejects name their input path and run id
    runA.lines(Streams.Rejects).map(ujson.read(_)).foreach { r =>
      assert(r("inputPath").str.nonEmpty && r("runId").str == runA.config.runId, r.toString)
    }
  }

  // ---- referential integrity across streams ---------------------------------------------------------

  test(
    "references between streams resolve: authorships, pairs, links, venues, topics, candidates"
  ) {
    val works = read[WorkRecord](Streams.Works).map(_._2.workId).toSet
    val mentionsOfSelected =
      read[WorkRecord](Streams.SelectedWorks).flatMap(_._2.authors.map(_.mentionId)).toSet
    val selected = read[WorkRecord](Streams.SelectedWorks).map(_._2.workId).toSet
    assert(selected.subsetOf(works))
    val teams = read[PublicationTeam](Streams.Teams).map(_._2.workId).toSet
    assert(teams.subsetOf(selected))
    read[AuthorshipRecord](Streams.AuthorPapers).foreach { (_, a) =>
      assert(selected.contains(a.workId), a.workId)
      assert(mentionsOfSelected.contains(a.mentionId), a.mentionId)
    }
    read[CoauthorPairCandidate](Streams.PairCandidates).foreach((_, c) =>
      assert(teams.contains(c.workId), c.workId)
    )
    val topics = read[Topic](Streams.Topics).map(_._2.topicId).toSet
    read[WorkTopicLink](Streams.WorkTopicLinks).foreach { (_, l) =>
      assert(works.contains(l.workId), s"link to unknown work ${l.workId}")
      assert(topics.contains(l.topicId), s"link to unknown topic ${l.topicId}")
    }
    read[MatchCandidate](Streams.MatchCandidates).foreach { (_, c) =>
      val known =
        if (c.kind == MatchCandidateKind.RESEARCHER_MENTION) mentionsOfSelected else selected
      assert(
        known.contains(c.leftId) && known.contains(c.rightId),
        s"candidate ${c.candidateId} references an unselected member"
      )
    }
    val insts = read[Institution](Streams.Institutions).map(_._2.institutionId).toSet
    read[AuthorEnrichment](Streams.Enrichment).foreach { (_, e) =>
      val missing = e.institutionIds.filterNot(insts.contains)
      assertEquals(
        missing,
        Vector.empty[String],
        s"enrichment ${e.sourceAuthorId} cites institutions that were not exported"
      )
      val missingTopics = e.topicIds.filterNot(topics.contains)
      assertEquals(
        missingTopics,
        Vector.empty[String],
        s"enrichment ${e.sourceAuthorId} cites topics that were not exported"
      )
    }
  }

  test(
    "every WorkRecord.venueId resolves to an exported Venue row (no dangling venue reference)"
  ) {
    val venues = read[Venue](Streams.Venues).map(_._2.venueId).toSet
    val missing =
      read[WorkRecord](Streams.Works).flatMap(_._2.venueId).filterNot(venues.contains).distinct
    assertEquals(missing, Vector.empty[String], "works point at venues that were never exported")
  }

  test(
    "counters tie to rows: *_EMITTED equals the number of rows of the stream, in the job and in the export"
  ) {
    val dbl = runA.jobCounters("dblp-extract")
    val src = runA.jobCounters("source-normalize")
    val total = (k: String) => dbl.getOrElse(k, 0L) + src.getOrElse(k, 0L)
    assertEquals(total("WORKS_EMITTED"), runA.seq(Streams.Works).size.toLong)
    assertEquals(total("MENTIONS_EMITTED"), runA.seq(Streams.Mentions).size.toLong)
    assertEquals(total("VENUES_EMITTED"), runA.seq(Streams.Venues).size.toLong)
    assertEquals(src("TOPICS_EMITTED"), runA.seq(Streams.Topics).size.toLong)
    assertEquals(src("INSTITUTIONS_EMITTED"), runA.seq(Streams.Institutions).size.toLong)
    assertEquals(
      total("REJECTED"),
      runA
        .lines(Streams.Rejects)
        .count(l => Set("dblp-extract", "source-normalize")(ujson.read(l)("stage").str))
        .toLong
    )
    val tp = runA.jobCounters("team-pair")
    assertEquals(tp("TEAMS_EMITTED"), runA.seq(Streams.Teams).size.toLong)
    assertEquals(tp("AUTHOR_PAPERS_EMITTED"), runA.seq(Streams.AuthorPapers).size.toLong)
    assertEquals(tp("EMITTED_PAIRS"), runA.seq(Streams.PairCandidates).size.toLong)
    assertEquals(
      runA.jobCounters("blocking")("MATCH_CANDIDATES_EMITTED"),
      runA.seq(Streams.MatchCandidates).size.toLong
    )
    // the run manifest records the harness executor honestly
    assertEquals(runA.result.manifest("executor").str, JobSupport.HarnessExecutor)
  }

  // ---- repeat-run logical equivalence ---------------------------------------------------------------

  private val RunIdRe = "run-[0-9a-f]{32}".r
  private def norm(s: String): String = RunIdRe.replaceAllIn(s, "run-X")

  private def logicalRows(p: PipeRun, s: String): Vector[(String, String)] =
    p.seq(s).map((k, v) => (norm(k), norm(v))).sorted
  private def logicalLines(p: PipeRun, s: String): Vector[String] = p.lines(s).map(norm).sorted

  test(
    "three runs with different run id, reducer count and split size are logically equivalent in every export stream"
  ) {
    val b = runPipeline(SampleInputs, attempt = 2, reducers = 1, split = 7777L, out = Some(out))
      .fold(e => fail(e), identity)
    val c = runPipeline(SampleInputs, attempt = 3, reducers = 5, split = 300000L, out = Some(out))
      .fold(e => fail(e), identity)
    assertNotEquals(runA.config.runId, b.config.runId)
    assertNotEquals(b.config.runId, c.config.runId)
    List(b, c).foreach { other =>
      PipelineDriver.ExportMap.map(_._1).foreach { s =>
        if (PipelineDriver.TextExports.contains(s))
          assertEquals(logicalLines(other, s), logicalLines(runA, s), s)
        else assertEquals(logicalRows(other, s), logicalRows(runA, s), s)
      }
      assertEquals(other.result.observed, runA.result.observed)
      runA.result.jobs.foreach { j =>
        assertEquals(other.jobCounters(j.jobName), j.counters, s"counters of ${j.jobName}")
      }
    }
  }

  test(
    "re-running a completed run id is a no-op that returns the existing manifest; an incomplete directory is refused"
  ) {
    val again = PipelineDriver.run(
      PipelineChecks.smallSplits(new org.apache.hadoop.conf.Configuration(), 20000L),
      runA.config,
      HarnessExecutor
    )
    assert(again.toOption.exists(_.alreadyComplete), again.toString)
    val incompleteRoot = tmp("adv-incomplete")
    val first = runPipeline(SampleInputs, attempt = 9, out = Some(incompleteRoot))
      .fold(e => fail(e), identity)
    Files.delete(first.dir.resolve("_SUCCESS"))
    val refused =
      PipelineDriver.run(new org.apache.hadoop.conf.Configuration(), first.config, HarnessExecutor)
    assert(refused.left.exists(_.contains("refusing")), refused.toString)
    assert(
      Files.exists(first.dir.resolve("_run-manifest.json")),
      "the refused run must leave the earlier output untouched"
    )
  }
}
