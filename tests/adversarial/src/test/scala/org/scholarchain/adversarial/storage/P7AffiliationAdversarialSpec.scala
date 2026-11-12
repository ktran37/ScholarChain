package org.scholarchain.adversarial.storage

import org.scholarchain.core.*
import org.scholarchain.spark.{AcceptedLinks, Ledger, Pipeline, SparkSuite}
import org.scholarchain.spark.jobs.LoaderEdgesJob
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.*
import org.scholarchain.storage.load.*

import P7Kit.*

/** P7-WO-06 item 6: AFFILIATED_WITH across Spark and storage.
  *
  *   - A MENTION_MAPPING edge whose named Work position lacks the author ID (it names B's x2
  *     mention, LINKED to B with its own link and ACCEPTED decisions and an AUTHORED row, but no
  *     OpenAlex author ID) is caught by Spark's own job-12 invariant, run here on the fixture's
  *     real job 1 tables; the failure Spark records makes the loader refuse the run.
  *   - A run manifest without the passed Work-position invariant withholds AFFILIATED_WITH (and its
  *     `affiliation-edges` items) only.
  */
class P7AffiliationAdversarialSpec extends SparkSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(20, "min")

  private lazy val x: SparkExport = P7Export.get(this)
  private def run = x.run

  /** The windows Spark recorded in the export's run manifest (review round 13 NIT: not hard-coded),
    * so the job 1 tables below are built with the export's own windows.
    */
  private def runWindows: Vector[TimeWindow] = run.run.windows

  private def withEdge(r: RunFixture, e: AffiliationEdge): RunFixture = {
    val row = NeptuneCsv.affiliatedWithRow(e).fold(vs => fail(vs.toString), identity)
    val cells = cellsOf(bytes(row + "\n")).head
    r.mapCsv("AFFILIATED_WITH")((_, rows) => rows.map(c => if (c.head == e.edgeId) cells else c))
      .mapJsonl("affiliation-edges")((_, ls) =>
        ls.map(l => if (readJson[AffiliationEdge](l).edgeId == e.edgeId) writeJson(e) else l)
      )
  }

  /** The bug edge, Spark's verdict on it, the failure Spark's ledger records, and the violation
    * count that ledger lists for the invariant in `invariantsChecked`.
    */
  private lazy val probe: (
      AffiliationEdge,
      AffiliationEdge,
      Set[String],
      Set[String],
      InvariantFailure,
      Long
  ) = {
    val f = x.fixture
    val p = Pipeline.run(sc, x.hadoop, x.resolution, graphConfig(runWindows), settings(), 1)
    val t = p.tables
    val accepted =
      AcceptedLinks.perLink(p.inputs.identityLinks, p.inputs.decisions, p.ctx.partitioner)
    val positions = LoaderEdgesJob.authorPositions(t.works)
    val edges = x.records[AffiliationEdge]("affiliation-edges")
    val mapped = edges.filter(_.researcherJoin.contains(ResearcherJoin.MENTION_MAPPING.wire))
    val carrier = StableIds.mentionId(f.workId("x1"), 1).toOption.get
    val sibling = StableIds.mentionId(f.workId("x2"), 0).toOption.get
    assertEquals(
      mapped.map(e => (e.researcherId, e.joinMentionId)).distinct,
      Vector((f.node("B"), Some(carrier)))
    )
    val s = t.mentions.collect().find(_.mentionId == sibling).get
    assertEquals((s.nodeId, s.status), (Some(f.node("B")), Some(ResearcherResolutionStatus.LINKED)))
    val decisions = s.decisionIds.distinct.sorted
    assert(decisions.nonEmpty && s.linkId.isDefined && s.linkId != mapped.head.joinLinkId, s)
    assertEquals(accepted.lookup(s.linkId.get), Seq(decisions))
    assertEquals(positions.lookup(sibling), Seq((f.workId("x2"), Map.empty[String, String])))
    val good = mapped.head
    val bug =
      good.copy(joinMentionId = Some(sibling), joinLinkId = s.linkId, joinDecisionIds = decisions)
    assert(Contracts.write(bug).isRight, "the bug edge is a valid core record")
    def check(es: Vector[AffiliationEdge]) =
      LoaderEdgesJob
        .mentionMappingViolations(
          sc.parallelize(es, 2),
          t.mentions,
          t.authored,
          accepted,
          positions,
          p.ctx.partitioner
        )
        .collect()
        .toSet
    val ledger = new Ledger(1000)
    ledger.invariant(
      LoaderEdgesJob.Job,
      LoaderEdgesJob.MentionMappingInvariant,
      LoaderEdgesJob.mentionMappingViolations(
        sc.parallelize(Vector(bug), 2),
        t.mentions,
        t.authored,
        accepted,
        positions,
        p.ctx.partitioner
      )
    )
    val checked = ledger.invariantsChecked
      .collectFirst {
        case (j, n, v) if j == LoaderEdgesJob.Job && n == LoaderEdgesJob.MentionMappingInvariant =>
          v
      }
      .getOrElse(fail(s"the ledger lists no such check: ${ledger.invariantsChecked}"))
    (good, bug, check(mapped), check(Vector(bug)), ledger.invariantFailures.head, checked)
  }

  private def notLoadedAffiliation(
      f: TestKit.Fakes,
      r: LoadReport,
      detail: String,
      clue: String
  ): Unit = {
    val aff = entryOf(r, LoadTarget.NEPTUNE, "AFFILIATED_WITH", OutputFormat.CSV)
    val items = entryOf(r, LoadTarget.DYNAMODB, "affiliation-edges", OutputFormat.JSON_LINES)
    assertEquals((aff.status, items.status), (EntryStatus.WITHHELD, EntryStatus.WITHHELD), clue)
    assert(aff.detail.startsWith(detail), s"$clue: ${aff.detail}")
    assertEquals(P7Kit.items(f, "affiliation-edges"), Vector.empty, clue)
    assert(!staged(f, run.runId).exists(_._1._3 == "AFFILIATED_WITH"), clue)
    assertEquals(
      entryOf(r, LoadTarget.NEPTUNE, "AUTHORED", OutputFormat.CSV).status,
      EntryStatus.LOADED,
      clue
    )
    assertEquals(r.status, RunStatus.PARTIAL, clue)
    assertEquals(activeRun(f), None, clue)
  }

  test(
    "6. Spark's job-12 invariant catches a MENTION_MAPPING edge whose Work position lacks the author ID"
  ) {
    val (good, bug, onReal, onBug, failure, checked) = probe
    assertEquals(onReal, Set.empty[String], "the exported edges pass")
    assertEquals(checked, 1L, "the ledger's invariantsChecked count")
    assertEquals(onBug, Set(s"${bug.edgeId}|authorId"), "only the Work-position side fails")
    assertEquals(
      (failure.job, failure.invariant, failure.count),
      (LoaderEdgesJob.Job, LoaderEdgesJob.MentionMappingInvariant, 1L)
    )
    assertEquals(failure.sampleKeys, Vector(s"${bug.edgeId}|authorId"))
    // the loader mirrors the phrase Spark puts in that invariant
    assert(
      LoaderEdgesJob.MentionMappingInvariant.contains(NeptuneLoad.SparkWorkPositionInvariantPhrase)
    )
    assertEquals(LoaderEdgesJob.Job, NeptuneLoad.SparkWorkPositionInvariantJob)
    assertEquals(bug.edgeId, good.edgeId, "the join fields are not part of the edge ID")
  }

  test(
    "6. the run carrying that edge and Spark's failure record is refused, nothing written (RUN_HAS_INVARIANT_FAILURES)"
  ) {
    val (_, bug, _, _, failure, checked) = probe
    // Both values come from Spark's Ledger for this edge (the failure record and its
    // invariantsChecked count); the test only places them in the run manifest, where Spark's job 12
    // would have recorded them (review round 13 NIT).
    val r = withEdge(run, bug).mapRun(m =>
      m.copy(
        invariantFailures = m.invariantFailures :+ failure,
        invariantsChecked = m.invariantsChecked.map(c =>
          if (c.job == failure.job && c.invariant == failure.invariant)
            c.copy(violations = checked)
          else c
        )
      )
    )
    assert(r.run.invariantFailures.nonEmpty)
    val f = x.seeded(r)
    val before = stateOf(f)
    val rep = loaderOf(f).load(r.location, x.inputs)
    assertEquals(
      (rep.status, refusalCode(rep)),
      (RunStatus.REFUSED, Some("RUN_HAS_INVARIANT_FAILURES")),
      rep.refusal
    )
    assertEquals(stateOf(f), before)
  }

  test(
    "6. teeth and boundary: without Spark's failure record the loader has no rule that stops this edge ('Spark checks it')"
  ) {
    val (_, bug, _, _, _, _) = probe
    val r = withEdge(run, bug)
    assertEquals(r.run.invariantFailures, Vector.empty)
    val f = x.seeded(r)
    val rep = loaderOf(f).load(r.location, x.inputs)
    // the sibling mention has an AUTHORED row from B, so the loader's AUTHORED re-check passes; the
    // Work-position check is Spark's alone (human decision "Spark checks it", run-status.md)
    assertEquals(
      entryOf(rep, LoadTarget.NEPTUNE, "AFFILIATED_WITH", OutputFormat.CSV).status,
      EntryStatus.LOADED
    )
    assert(
      stagedRows(f, run.runId)("AFFILIATED_WITH")
        .exists(_("joinMentionId") == bug.joinMentionId.get)
    )
  }

  test(
    "6. the loader's own AUTHORED re-check: a MENTION_MAPPING edge naming ANOTHER researcher's mention is withheld"
  ) {
    val (good, _, _, _, _, _) = probe
    val f0 = x.fixture
    // C's position on x1 (ordinal 2): an AUTHORED row exists, but from C, not from B
    val other = StableIds.mentionId(f0.workId("x1"), 2).toOption.get
    val wrong = good.copy(joinMentionId = Some(other))
    val r = withEdge(run, wrong)
    val f = x.seeded(r)
    val rep = loaderOf(f).load(r.location, x.inputs)
    notLoadedAffiliation(f, rep, "MENTION_MAPPING_UNSUPPORTED", "other researcher's mention")
  }

  private val Phrase = NeptuneLoad.SparkWorkPositionInvariantPhrase

  private def isMappingCheck(c: InvariantCheck) =
    c.invariant == LoaderEdgesJob.MentionMappingInvariant

  test(
    "6. a run manifest without the passed Work-position invariant withholds AFFILIATED_WITH only (4 forms)"
  ) {
    assert(run.run.invariantsChecked.exists(c => isMappingCheck(c) && c.violations == 0))
    val forms: Vector[(String, SparkRunManifest => SparkRunManifest)] = Vector(
      "older wording (repair-02 run)" -> (m =>
        m.copy(invariantsChecked =
          m.invariantsChecked.map(c =>
            if (isMappingCheck(c))
              c.copy(invariant =
                c.invariant.replace(
                  "joinDecisionIds are that link's ACCEPTED decisions, and that Work position carries " +
                    "externalIds(source) == sourceAuthorId",
                  "and joinDecisionIds are that link's ACCEPTED decisions"
                )
              )
            else c
          )
        )
      ),
      "invariant dropped" -> (m =>
        m.copy(invariantsChecked = m.invariantsChecked.filterNot(isMappingCheck))
      ),
      "phrase under another job" -> (m =>
        m.copy(invariantsChecked =
          m.invariantsChecked.map(c =>
            if (isMappingCheck(c)) c.copy(job = "loader-edges-v0") else c
          )
        )
      ),
      "phrase respaced" -> (m =>
        m.copy(invariantsChecked =
          m.invariantsChecked.map(c =>
            if (isMappingCheck(c)) c.copy(invariant = c.invariant.replace(" == ", "==")) else c
          )
        )
      )
    )
    forms.foreach { (clue, change) =>
      val r = run.mapRun(change)
      assert(
        !r.run.invariantsChecked.exists(c =>
          c.job == "loader-edges" && c.invariant.contains(Phrase)
        ),
        clue
      )
      val f = x.seeded(r)
      val rep = loaderOf(f).load(r.location, x.inputs)
      notLoadedAffiliation(f, rep, "WORK_POSITION_CHECK_MISSING", clue)
    }
    // the manifest as Spark wrote it: the same load completes (the withholding is the manifest's)
    val f = x.seeded()
    assertEquals(loaderOf(f).load(run.location, x.inputs).status, RunStatus.COMPLETED)
  }

  test(
    "6. the phrase with violations but no failure record is an invalid run manifest: refused, nothing written"
  ) {
    val changed = run.run.copy(invariantsChecked =
      run.run.invariantsChecked.map(c => if (isMappingCheck(c)) c.copy(violations = 1) else c)
    )
    assert(Contracts.write(changed).isLeft, "core refuses to write it")
    // written without the core check: a producer bug, not a valid manifest
    val bad = run.withFile(run.runRel, bytes(ScholarPickler.write(changed)))
    val f = x.seeded(bad)
    val before = stateOf(f)
    val rep = loaderOf(f).load(bad.location, x.inputs)
    assertEquals(
      (rep.status, refusalCode(rep)),
      (RunStatus.REFUSED, Some("RUN_MANIFEST_INVALID")),
      rep.refusal
    )
    assertEquals(stateOf(f), before)
  }
}
