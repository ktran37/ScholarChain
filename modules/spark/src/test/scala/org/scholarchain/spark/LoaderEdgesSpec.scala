package org.scholarchain.spark

import org.apache.spark.HashPartitioner
import org.scholarchain.core.*
import org.scholarchain.spark.jobs.*

/** P7-WO-02 and repair 02 step B: job 12, the HAS_TOPIC and AFFILIATED_WITH tables, on
  * hand-checkable fixtures, plus the join functions on crafted inputs. Every expected value below
  * is derived by hand from the fixture and the rules in `LoaderEdgesJob`.
  */
class LoaderEdgesSpec extends SparkSuite {

  private def run(f: InputFixture): (PipelineResult, LoaderEdges) = {
    val (h, r) = f.write(tempDir("loader-edges"))
    val p = Pipeline.run(sc, h, r, graphConfig(), settings(), 1)
    (p, LoaderEdgesJob.run(p, h))
  }

  private def dropsByReason(x: LoaderEdges): Map[String, Long] =
    x.dropped
      .collect()
      .toVector
      .groupMapReduce(d => s"${d.category}/${d.reasonCode}")(_ => 1L)(_ + _)

  private def mention(workId: String, ordinal: Int): String =
    StableIds.mentionId(workId, ordinal).toOption.get

  private val T100 = "openalex:T100"
  private val T200 = "openalex:T200"
  private val T300 = "openalex:T300" // not exported

  private def topicFixture() = {
    val f = InputFixture()
      .work("h1", 2001, "A", "B")
      .work("h2", 2002, "B", "C")
      .work("h3", 2003, "B", "C", "D") // representative of the merged work (more authors)
      .work("h4", 2004, "D") // non-representative record of the same work
      .sameWork("h3", "h4")
      .topic(T100, "Topic 100")
      .topic(T200, "Topic 200")
    val h1 = f.workId("h1")
    val h2 = f.workId("h2")
    val h3 = f.workId("h3")
    val h4 = f.workId("h4")
    val absent = InputFixture.workIdOf("10.5555/fixture.absent")
    val derived = InputFixture
      .json(
        WorkTopicLink(
          h2,
          T100,
          Some(0.7),
          Some(3),
          InputFixture.prov(SchemaVersions.WorkTopicLink, SourceType.OPENALEX, h2)
        )
      )
      .replace("\"sourceDataset\":\"openalex\"", "\"sourceDataset\":\"derived\"")
    assert(derived.contains("\"sourceDataset\":\"derived\""), derived)
    f.topicLink(h1, T100, Some(0.9), Some(0)) // L1 kept
      .topicLink(h1, T200, Some(0.5), Some(1)) // L2 kept
      .topicLink(h2, T100, None, None) // L3 kept, no score or rank
      .topicLink(h2, T300, Some(0.1), Some(2)) // L4 topic not exported
      .topicLink(absent, T100, Some(0.2), Some(0)) // L5 work not exported
      .topicLink(h1, T100, Some(0.9), Some(0)) // L6 identical copy of L1
      .topicLink(h2, T200, Some(0.3), Some(0)) // L7 kept (smaller JSON than L7b)
      .topicLink(h2, T200, Some(0.4), Some(0)) // L7b same key, other score: dropped
      .topicLink(h1, T100, Some(0.8), Some(0), SourceType.CROSSREF) // L8 kept: another source
      .rawTopicLink(derived) // L9 source derived
      .topicLink(h4, T100, Some(0.6), Some(0)) // L10 moved to h3, kept
      .topicLink(h3, T200, Some(0.2), Some(1)) // L11 h3's own link, kept
      .topicLink(h4, T200, Some(0.1), Some(1)) // L12 moved to h3: same :ID as L11, dropped
    f
  }

  test(
    "HAS_TOPIC: links on unexported works or topics, duplicates and derived links are dropped; links on a non-representative merged record move to the representative"
  ) {
    val f = topicFixture()
    val (p, x) = run(f)
    val (h1, h2, h3, h4) = (f.workId("h1"), f.workId("h2"), f.workId("h3"), f.workId("h4"))
    // the fixture merges h4 into h3 as intended
    assertEquals(
      p.tables.workResolution
        .collect()
        .map(w => w.workId -> (w.included, w.representativeWorkId))
        .toMap
        .filter((k, _) => k == h3 || k == h4),
      Map(h3 -> (true, h3), h4 -> (false, h3))
    )
    // (work, topic, source, score, rank) of every exported link
    val exported = x.workTopicLinks.collect().toVector
    assertEquals(
      exported.map(l => (l.workId, l.topicId, l.provenance.sourceDataset, l.score, l.rank)).toSet,
      Set(
        (h1, T100, SourceType.OPENALEX, Some(0.9), Some(0)),
        (h1, T200, SourceType.OPENALEX, Some(0.5), Some(1)),
        (h2, T100, SourceType.OPENALEX, None, None),
        (h2, T200, SourceType.OPENALEX, Some(0.3), Some(0)),
        (h1, T100, SourceType.CROSSREF, Some(0.8), Some(0)),
        (h3, T100, SourceType.OPENALEX, Some(0.6), Some(0)), // L10, moved from h4
        (h3, T200, SourceType.OPENALEX, Some(0.2), Some(1)) // L11, h3's own (L12 dropped)
      )
    )
    assertEquals(exported.size, 7)
    // nothing stays on the non-representative record
    assert(exported.forall(_.workId != h4))
    // the moved link keeps its own Hadoop provenance: source dataset, and the record it came from
    val moved = exported.find(l => l.workId == h3 && l.topicId == T100).get
    assertEquals(moved.provenance.sourceRecordId, h4)
    assertEquals(moved.provenance.sourceDataset, SourceType.OPENALEX)
    // the derived link is refused either here (HAS_TOPIC_SOURCE_DERIVED) or, since P7-WO-01c, when
    // core reads it (SCHEMA_INVALID); never exported
    val drops = dropsByReason(x)
    val derivedReason =
      Set("INTEGRITY/HAS_TOPIC_SOURCE_DERIVED", "INTEGRITY/SCHEMA_INVALID").intersect(drops.keySet)
    assertEquals(derivedReason.size, 1, drops)
    assertEquals(
      drops - derivedReason.head,
      Map(
        "INTEGRITY/HAS_TOPIC_TOPIC_NOT_EXPORTED" -> 1L,
        "POLICY/HAS_TOPIC_WORK_NOT_EXPORTED" -> 1L,
        "INTEGRITY/DUPLICATE_WORK_TOPIC_LINK" -> 3L // L6, L7b, L12
      )
    )
    assertEquals(drops(derivedReason.head), 1L)
    // the moved duplicate's drop record names its original work and the move
    val movedDrop = x.dropped
      .filter(_.reasonCode == "DUPLICATE_WORK_TOPIC_LINK")
      .collect()
      .filter(_.recordKey.startsWith(h4))
      .toVector
    assertEquals(movedDrop.map(_.recordKey), Vector(s"$h4|$T200|openalex"))
    assert(movedDrop.head.detail.contains(s"moved from $h4"), movedDrop)
    // the kept links are the Hadoop records: their own provenance (the fixture's input rule
    // version and run), never re-stamped by Spark or turned into derived
    assert(
      exported.forall(l =>
        l.provenance.ruleVersion == "fixture/1" && l.provenance.runId != p.ctx.sparkRunId &&
          l.provenance.sourceDataset != SourceType.DERIVED
      )
    )
    val l = p.ledger
    val j = LoaderEdgesJob.Job
    val expected = Map(
      "hasTopic" -> 7L,
      "hasTopic/moved" -> 2L,
      "hasTopic/movedExported" -> 1L,
      "hasTopic/movedDuplicates" -> 1L
    )
    assertEquals(expected.map((k, _) => k -> l.counterValue(j, k)), expected)
    assertEquals(l.droppedValue(j, "INTEGRITY/DUPLICATE_WORK_TOPIC_LINK"), 3L)
    assertEquals(
      l.invariantsChecked.filter(_._1 == j).map(_._3).sum,
      0L,
      l.invariantFailures
    )
    assert(
      l.invariantsChecked.exists(_._2 == "HAS_TOPIC work is the representative record of its work")
    )
  }

  // ---- AFFILIATED_WITH, end to end -----------------------------------------------------------

  private val I1 = "ror:000063q30" // also openalex I4210087012
  private val I2 = "ror:0023y2x32"
  private val I3 = "ror:002b7nr53" // lists openalex I999
  private val I4 = "ror:002h8g185" // lists openalex I999 too
  private val NotExported = "ror:003xyzq10"

  /** The researcher ID of person `label` (`openalex:A0...`) as a bare OpenAlex author ID. */
  private def bare(label: String): String = InputFixture.personId(label).stripPrefix("openalex:")

  private def affiliationFixture() =
    InputFixture()
      .work("a1", 2001, "A", "B", "u:X")
      .work("a2", 2002, "C", "D")
      .work("a3", 2003, "E")
      .otherSourceCopy("a3", "E", "F")
      .linkOtherCopy("a3")
      .work("a4", 2004, "G", "G") // F1: two positions of one record on G
      .work("a5", 2005, "H") // merged into a6, not the representative
      .work("a6", 2006, "H", "K")
      .sameWork("a6", "a5")
      .work("a7", 2007, "r:Y", "n:Z")
      .work("a8", 2008, "B")
      .work("a9", 2009, "D")
      .institution(I1, "Inst One", "openalex" -> "I4210087012", "ror" -> "000063q30")
      .institution(I2, "Inst Two")
      .institution(I3, "Inst Three", "openalex" -> "I999")
      .institution(I4, "Inst Four", "openalex" -> "I999")
      .mentionExternalId("a1", 0, "openalex", bare("A")) // A's own ID: canonical + mapping
      .mentionExternalId("a1", 1, "openalex", "A5000000001") // B, LINKED
      .mentionExternalId("a8", 0, "openalex", "A5000000001") // B again: smallest mention wins
      .mentionExternalId("a1", 2, "openalex", "A5000000002") // u:X, UNRESOLVED, AUTHORED row
      .mentionExternalId("a2", 0, "openalex", "A5000000003") // C
      .mentionExternalId("a2", 1, "openalex", "A5000000003") // D: one author ID on two people
      .mentionExternalId("a3@dblp", 0, "openalex", "A5000000004") // E, only on the copy
      .mentionExternalId("a3@dblp", 1, "openalex", "A5000000005") // F, only on the copy
      .mentionExternalId("a4", 0, "openalex", "A5000000008") // G, F1
      .mentionExternalId("a5", 0, "openalex", "A5000000009") // H on the non-representative record
      .mentionExternalId("a7", 0, "openalex", "A5000000010") // r:Y, LINKED without ACCEPTED
      .mentionExternalId("a7", 1, "openalex", "A5000000011") // n:Z, no link
      .mentionExternalId("a6", 1, "openalex", "A5000000012") // K, LINKED on the representative
      .mentionExternalId("a9", 0, "openalex", bare("C")) // D carries C's own ID
      .enrichment("A5000000001", "Person B", Vector(I1 -> Vector(1999, 2001)), Vector(I1, I2))
      .enrichment("A5000000001", "Zz Duplicate", Vector.empty, Vector(I2))
      .enrichment("A5000000002", "Person X", Vector(I1 -> Vector(2000)), Vector.empty)
      .enrichment("A5000000003", "Person C or D", Vector.empty, Vector(I2))
      .enrichment("A5000000004", "Person E copy", Vector(I1 -> Vector(2003)), Vector.empty)
      .enrichment("A5000000005", "Person F", Vector(I2 -> Vector(2003)), Vector.empty)
      .enrichment(bare("A"), "Person A", Vector(I2 -> Vector.empty), Vector("openalex:I999"))
      .enrichment("A5000000007", "Nobody", Vector(I1 -> Vector(2001)), Vector.empty)
      .enrichment("A5000000008", "Person G", Vector(I1 -> Vector(2004)), Vector.empty)
      .enrichment("A5000000009", "Person H", Vector(I1 -> Vector(2005)), Vector.empty)
      .enrichment("A5000000010", "Person Y", Vector(I1 -> Vector(2007)), Vector.empty)
      .enrichment("A5000000011", "Person Z", Vector(I1 -> Vector(2007)), Vector.empty)
      .enrichment(
        "A5000000012",
        "Person K",
        Vector("openalex:I4210087012" -> Vector(2006)),
        Vector(NotExported)
      )
      .enrichment(bare("E"), "Person E", Vector.empty, Vector(I2))
      .enrichment(bare("C"), "Person C", Vector(I1 -> Vector(2002)), Vector.empty)

  private lazy val affiliationRun = run(affiliationFixture())

  test(
    "AFFILIATED_WITH: graph-backed joins only; ungraphed, non-LINKED, F1, merged-away and copy mentions, ambiguous authors and unmatched or ambiguous institutions are dropped"
  ) {
    val f = affiliationFixture()
    val (p, x) = affiliationRun
    def ev(id: String) = s"author-enrichment/openalex/$id"
    // (researcher, institution, inAffiliationHistory, lastKnown, years, sourceEvidence)
    val edges = x.affiliationEdges.collect().toVector
    assertEquals(
      edges
        .map(e =>
          (
            e.researcherId,
            e.institutionId,
            e.inAffiliationHistory,
            e.lastKnown,
            e.years,
            e.sourceEvidence.get
          )
        )
        .toSet,
      Set(
        (f.node("B"), I1, true, true, Vector(1999, 2001), ev("A5000000001")),
        (f.node("B"), I2, false, true, Vector.empty[Int], ev("A5000000001")),
        (f.node("A"), I2, true, false, Vector.empty[Int], ev(bare("A"))),
        (f.node("K"), I1, true, false, Vector(2006), ev("A5000000012")),
        (f.node("E"), I2, false, true, Vector.empty[Int], ev(bare("E")))
      )
    )
    // every edge is a valid core record with the run's graph policy and its recomputed ID
    edges.foreach { e =>
      assertEquals(AffiliationEdge.validator.validate(e), Vector.empty[Violation])
      assertEquals(e.basis, AffiliationBasis.AUTHOR_ENRICHMENT)
      assertEquals(e.policyVersion, p.ctx.graphPolicyVersion)
      assertEquals(e.provenance.ruleVersion, SparkVersions.LoaderEdgesRule)
      assertEquals(
        Right(e.edgeId),
        StableIds.affiliatedWithEdgeId(
          e.researcherId,
          e.institutionId,
          e.sourceEvidence.get,
          p.ctx.graphPolicyVersion
        )
      )
    }
    assertEquals(
      dropsByReason(x),
      Map(
        "INTEGRITY/DUPLICATE_ENRICHMENT_KEY" -> 1L, // the second A5000000001
        // ...002 u:X, ...004 and ...005 copy only, ...007 nobody, ...008 F1, ...009 merged away,
        // ...010 r:Y, ...011 n:Z
        "POLICY/ENRICHMENT_AUTHOR_UNMATCHED" -> 8L,
        "POLICY/ENRICHMENT_AUTHOR_AMBIGUOUS" -> 2L, // ...003 on C and D; C's own ID carried by D
        "POLICY/AFFILIATION_INSTITUTION_UNMATCHED" -> 1L, // K's ror:003xyzq10
        "POLICY/AFFILIATION_INSTITUTION_AMBIGUOUS" -> 1L // A's openalex:I999 (I3 and I4)
      )
    )
    def keysOf(reason: String) =
      x.dropped.filter(_.reasonCode == reason).map(_.recordKey).collect().toSet
    assertEquals(
      keysOf("ENRICHMENT_AUTHOR_UNMATCHED"),
      Set("002", "004", "005", "007", "008", "009", "010", "011").map(n => s"openalex/A5000000$n")
    )
    assertEquals(
      keysOf("ENRICHMENT_AUTHOR_AMBIGUOUS"),
      Set("openalex/A5000000003", s"openalex/${bare("C")}")
    )
    val j = LoaderEdgesJob.Job
    val l = p.ledger
    // counter -> expected
    val expected = Map(
      s"records/${LoaderEdgesJob.Enrichment}" -> 15L,
      "enrichmentAuthors" -> 14L,
      // graph positions carrying an enrichment author ID: a1 x3, a8, a2 x2, a4, a5, a7 x2, a6, a9
      "authorMentions" -> 12L,
      "authorMentions/MAPPED" -> 7L, // a1 A, a1 B, a8 B, a2 C, a2 D, a6 K, a9 D
      "authorMentions/NOT_LINKED" -> 4L, // u:X, G (F1), r:Y, n:Z
      "authorMentions/NO_GRAPH_NODE" -> 1L, // H on a5
      "authorsJoined" -> 4L,
      "authorsJoined/canonical" -> 1L, // E
      "authorsJoined/canonical+mentionMapping" -> 1L, // A
      "authorsJoined/mentionMapping" -> 2L, // B, K
      "authorsJoined/basis/CANONICAL_ID" -> 2L,
      "authorsJoined/basis/MENTION_MAPPING" -> 2L,
      "institutionReferences" -> 7L,
      "institutions/direct" -> 4L,
      "institutions/externalId" -> 1L,
      "affiliatedWith" -> 5L,
      "affiliatedWith/AUTHOR_ENRICHMENT" -> 5L,
      "affiliatedWith/RESEARCHER_RECORD" -> 0L,
      "affiliatedWith/join/CANONICAL_ID" -> 2L,
      "affiliatedWith/join/MENTION_MAPPING" -> 3L,
      "affiliatedWith/mentionMappingChecked" -> 3L
    )
    assertEquals(expected.map((k, _) => k -> l.counterValue(j, k)), expected)
    // the counters name only the rule that remains (no "selected" or "other" label)
    assert(
      l.jobCounters
        .find(_.job == j)
        .get
        .counters
        .keys
        .forall(k => !k.contains("selected") && !k.endsWith("/other")),
      l.jobCounters.find(_.job == j)
    )
    assertEquals(l.invariantsChecked.filter(_._1 == j).map(_._3).sum, 0L, l.invariantFailures)
    // job 1 is unchanged: the persons are LINKED nodes, F1 left no G node, u:X is a singleton
    val status = statusOf(p)
    Vector("A", "B", "C", "D", "E", "H", "K").foreach(n =>
      assertEquals(status.get(f.node(n)), Some(ResearcherResolutionStatus.LINKED), n)
    )
    assertEquals(status.get(f.node("G")), None)
    assertEquals(status.get(f.node("F")), None)
    assertEquals(
      status.get(f.singleton("a1", 2)),
      Some(ResearcherResolutionStatus.UNRESOLVED)
    )
  }

  test(
    "AFFILIATED_WITH join basis: CANONICAL_ID takes precedence; MENTION_MAPPING names the smallest graph mention, its link and its ACCEPTED decisions, with an AUTHORED row"
  ) {
    val f = affiliationFixture()
    val (p, x) = affiliationRun
    val edges = x.affiliationEdges.collect().toVector
    val states = p.tables.mentions.collect().map(m => m.mentionId -> m).toMap
    val authored = p.tables.authored.collect().map(a => a.mentionId -> a.researcherId).toMap
    // canonical: A (also carried by A's own a1 mention) and E (carried by no mention)
    edges
      .filter(e => e.researcherId == f.node("A") || e.researcherId == f.node("E"))
      .foreach { e =>
        assertEquals(e.researcherJoin, Some(ResearcherJoin.CANONICAL_ID.wire), e)
        assertEquals((e.joinMentionId, e.joinLinkId, e.joinDecisionIds), (None, None, Vector()))
      }
    // B: two LINKED graph mentions carry its author ID; the smaller mention ID is recorded
    val bMentions = Vector(mention(f.workId("a1"), 1), mention(f.workId("a8"), 0))
    val expectedMention = Map(
      f.node("B") -> bMentions.min,
      f.node("K") -> mention(f.workId("a6"), 1)
    )
    val mapped = edges.filter(_.join.contains(ResearcherJoin.MENTION_MAPPING))
    assertEquals(mapped.map(_.researcherId).toSet, expectedMention.keySet)
    assertEquals(mapped.size, 3)
    mapped.foreach { e =>
      val m = e.joinMentionId.get
      assertEquals(m, expectedMention(e.researcherId), e)
      val s = states(m)
      // job 1's own mapping of that mention: LINKED to the researcher, its link and decisions
      assertEquals(s.nodeId, Some(e.researcherId))
      assertEquals(s.status, Some(ResearcherResolutionStatus.LINKED))
      assertEquals(e.joinLinkId, s.linkId)
      assertEquals(e.joinDecisionIds, s.decisionIds)
      assert(e.joinDecisionIds.nonEmpty)
      // and its AUTHORED row points from that researcher
      assertEquals(authored.get(m), Some(e.researcherId))
    }
    // the decisions are the ACCEPTED decisions of the run behind the link
    val accepted = p.inputs.decisions
      .filter(_.outcome == MatchOutcome.ACCEPTED)
      .map(_.decisionId)
      .collect()
      .toSet
    assert(mapped.forall(_.joinDecisionIds.forall(accepted)))
    // the in-run cross-check ran on those 3 edges and found nothing
    assertEquals(
      p.ledger.invariantsChecked
        .find(_._2 == LoaderEdgesJob.MentionMappingInvariant)
        .map(_._3),
      Some(0L)
    )
  }

  test("AFFILIATED_WITH RESEARCHER_RECORD: none today (job 1 writes no affiliationIds)") {
    val (p, x) = affiliationRun
    assert(p.tables.researchers.collect().forall(_.affiliationIds.isEmpty))
    assert(x.affiliationEdges.collect().forall(_.basis == AffiliationBasis.AUTHOR_ENRICHMENT))
  }

  test(
    "canonical researcher ID rule (core AffiliationEdge.canonicalResearcherId): OpenAlex author IDs only"
  ) {
    assertEquals(
      AffiliationEdge.canonicalResearcherId(SourceType.OPENALEX, "A5000000001"),
      Some("openalex:A5000000001")
    )
    assertEquals(AffiliationEdge.canonicalResearcherId(SourceType.OPENALEX, "W1"), None)
    assertEquals(AffiliationEdge.canonicalResearcherId(SourceType.CROSSREF, "A1"), None)
  }

  // ---- the join functions on crafted inputs --------------------------------------------------

  private val R1 = "openalex:A5000000101"
  private val R2 = "openalex:A5000000102"
  private val L1 = "cl-v1:link-1"
  private val D1 = "rd-v1:d1"
  private val D2 = "rd-v1:d2"
  private val Dx = "rd-v1:not-accepted"
  private val LINKED = ResearcherResolutionStatus.LINKED

  private def state(
      mentionId: String = "am-v1:m1",
      nodeId: Option[String] = Some(R1),
      status: Option[ResearcherResolutionStatus] = Some(LINKED),
      linkId: Option[String] = Some(L1),
      decisionIds: Vector[String] = Vector(D1, D2),
      rejectReason: Option[String] = None,
      linkIssue: Option[String] = None
  ): MentionState =
    MentionState(
      mentionId,
      "doi:10.5555/w1",
      0,
      2,
      Some(2001),
      "scid-v1:provisional",
      Some("member"),
      nodeId,
      nodeId,
      status,
      linkId,
      decisionIds,
      rejectReason,
      "Name",
      "name",
      linkIssue
    )

  test("graphMapping: a LINKED job 1 mapping with ACCEPTED decisions and its AUTHORED row maps") {
    assertEquals(
      LoaderEdgesJob.graphMapping(state(), Vector(R1), Some(Vector(D1, D2)), Some(LINKED)),
      Right(GraphMapping("am-v1:m1", "doi:10.5555/w1", R1, L1, Vector(D1, D2)))
    )
  }

  test("graphMapping: every check refuses on its own, with its reason") {
    import LoaderEdgesJob.*
    val ok = (Vector(R1), Some(Vector(D1, D2)), Some(LINKED))
    // (case, state, authoredTo, accepted, target status) -> expected reason
    val cases = Vector(
      ("no job 1 node", state(nodeId = None), ok._1, ok._2, ok._3, NoGraphNode),
      (
        "rejected position",
        state(rejectReason = Some("MERGED_WORK_NON_REPRESENTATIVE_RECORD")),
        ok._1,
        ok._2,
        ok._3,
        PositionRejected
      ),
      (
        "status UNRESOLVED, all else as a LINKED mapping",
        state(status = Some(ResearcherResolutionStatus.UNRESOLVED)),
        ok._1,
        ok._2,
        ok._3,
        NotLinked
      ),
      (
        "status UNLINKED, all else as a LINKED mapping",
        state(status = Some(ResearcherResolutionStatus.UNLINKED)),
        ok._1,
        ok._2,
        ok._3,
        NotLinked
      ),
      ("no status", state(status = None), ok._1, ok._2, ok._3, NotLinked),
      (
        "link issue (F1)",
        state(linkIssue = Some("SAME_RECORD_POSITIONS_ONE_RESEARCHER")),
        ok._1,
        ok._2,
        ok._3,
        LinkNotUsed
      ),
      ("no link", state(linkId = None), ok._1, ok._2, ok._3, NoLink),
      (
        "no decisions",
        state(decisionIds = Vector()),
        ok._1,
        Some(Vector()),
        ok._3,
        DecisionsNotAccepted
      ),
      ("link has no ACCEPTED decision", state(), ok._1, None, ok._3, DecisionsNotAccepted),
      (
        "a decision that is not ACCEPTED",
        state(decisionIds = Vector(D1, Dx)),
        ok._1,
        Some(Vector(D1)),
        ok._3,
        DecisionsNotAccepted
      ),
      (
        "fewer decisions than the link's ACCEPTED ones",
        state(decisionIds = Vector(D1)),
        ok._1,
        ok._2,
        ok._3,
        DecisionsNotAccepted
      ),
      ("no AUTHORED row", state(), Vector(), ok._2, ok._3, NoAuthoredRow),
      ("AUTHORED row to another node", state(), Vector(R2), ok._2, ok._3, NoAuthoredRow),
      ("target not exported", state(), ok._1, ok._2, None, TargetNotLinked),
      (
        "target not LINKED",
        state(),
        ok._1,
        ok._2,
        Some(ResearcherResolutionStatus.UNLINKED),
        TargetNotLinked
      )
    )
    cases.foreach { (what, m, authoredTo, accepted, target, reason) =>
      assertEquals(LoaderEdgesJob.graphMapping(m, authoredTo, accepted, target), Left(reason), what)
    }
  }

  test(
    "graphMapping: a non-LINKED position as job 1 writes it (singleton node, AUTHORED row, link decisions of any outcome) does not map"
  ) {
    // job 1 for an UNRESOLVED (or CANDIDATE, CONFLICTED) link: the node is the provisional
    // singleton, the link ID and the link's own decisions are kept, the AUTHORED row is written
    val single = "scid-v1:provisional"
    val m = state(
      nodeId = Some(single),
      status = Some(ResearcherResolutionStatus.UNRESOLVED),
      decisionIds = Vector(Dx)
    )
    assertEquals(
      LoaderEdgesJob
        .graphMapping(m, Vector(single), None, Some(ResearcherResolutionStatus.UNRESOLVED)),
      Left(LoaderEdgesJob.NotLinked)
    )
    // even if its singleton were (wrongly) LINKED and its decision ACCEPTED, the status refuses
    assertEquals(
      LoaderEdgesJob.graphMapping(m, Vector(single), Some(Vector(Dx)), Some(LINKED)),
      Left(LoaderEdgesJob.NotLinked)
    )
  }

  private def mapping(mentionId: String, researcherId: String = R1) =
    GraphMapping(mentionId, "doi:10.5555/w1", researcherId, L1, Vector(D1))

  test("chooseJoin: unmatched, ambiguous, canonical precedence, smallest mention") {
    import ResearcherJoin.*
    assertEquals(
      LoaderEdgesJob.chooseJoin(Vector()).left.map(_._1),
      Left("ENRICHMENT_AUTHOR_UNMATCHED")
    )
    // two researchers by two mappings
    assertEquals(
      LoaderEdgesJob
        .chooseJoin(
          Vector(
            JoinCandidate(R1, Some(mapping("am-v1:a", R1))),
            JoinCandidate(R2, Some(mapping("am-v1:b", R2)))
          )
        )
        .left
        .map(_._1),
      Left("ENRICHMENT_AUTHOR_AMBIGUOUS")
    )
    // a canonical researcher and a mapping to another one
    assertEquals(
      LoaderEdgesJob
        .chooseJoin(
          Vector(JoinCandidate(R1, None), JoinCandidate(R2, Some(mapping("am-v1:b", R2))))
        )
        .left
        .map(_._1),
      Left("ENRICHMENT_AUTHOR_AMBIGUOUS")
    )
    // canonical and a mapping to the same researcher: CANONICAL_ID, no mapping named
    assertEquals(
      LoaderEdgesJob.chooseJoin(
        Vector(JoinCandidate(R1, Some(mapping("am-v1:a"))), JoinCandidate(R1, None))
      ),
      Right(AuthorJoin(R1, CANONICAL_ID, None, "canonical+mentionMapping"))
    )
    assertEquals(
      LoaderEdgesJob.chooseJoin(Vector(JoinCandidate(R1, None))),
      Right(AuthorJoin(R1, CANONICAL_ID, None, "canonical"))
    )
    // mappings only: the smallest mention ID, whatever the input order
    val ms = Vector("am-v1:c", "am-v1:a", "am-v1:b").map(m => JoinCandidate(R1, Some(mapping(m))))
    Vector(ms, ms.reverse).foreach(cs =>
      assertEquals(
        LoaderEdgesJob.chooseJoin(cs),
        Right(AuthorJoin(R1, MENTION_MAPPING, Some(mapping("am-v1:a")), "mentionMapping"))
      )
    )
  }

  test(
    "MENTION_MAPPING cross-check: each failing condition of an edge gives a violation; a correct edge none"
  ) {
    val part = new HashPartitioner(2)
    def edge(id: String, mentionId: String, link: String, decisions: Vector[String]) =
      AffiliationEdge(
        id,
        R1,
        "ror:000063q30",
        AffiliationBasis.AUTHOR_ENRICHMENT,
        Some(SourceType.OPENALEX),
        Some("A5000000901"),
        true,
        false,
        Vector.empty,
        "coauthor-v1",
        InputFixture.derived(SchemaVersions.AffiliationEdge, id),
        researcherJoin = Some(ResearcherJoin.MENTION_MAPPING.wire),
        joinMentionId = Some(mentionId),
        joinLinkId = Some(link),
        joinDecisionIds = decisions
      )
    def authoredRow(mentionId: String, researcherId: String) =
      AuthorshipRecord(
        mentionId,
        "doi:10.5555/w1",
        researcherId,
        0,
        2,
        Some(2001),
        0.0,
        InputFixture.derived(SchemaVersions.AuthorshipRecord, mentionId)
      )
    val L2 = "cl-v1:link-2"
    val mentions = Vector(
      state("am-v1:ok"),
      state("am-v1:noauthored"),
      state("am-v1:authoredother"),
      state("am-v1:othernode", nodeId = Some(R2)),
      state("am-v1:otherlink", linkId = Some(L2)),
      state("am-v1:unresolved", status = Some(ResearcherResolutionStatus.UNRESOLVED))
    )
    val authored = Vector(
      authoredRow("am-v1:ok", R1),
      authoredRow("am-v1:authoredother", R2),
      authoredRow("am-v1:othernode", R1),
      authoredRow("am-v1:otherlink", R1),
      authoredRow("am-v1:unresolved", R1),
      authoredRow("am-v1:nostate", R1)
    )
    val accepted = Vector(L1 -> Vector(D1, D2), L2 -> Vector(D1, D2))
    // every mention's Work position carries the edges' author ID, so only the mapping and
    // decision sides fail here (an edge with no LINKED state names no position: authorId too)
    val positions = (mentions.map(_.mentionId) :+ "am-v1:nostate").map(m =>
      (m, ("doi:10.5555/w1", Map("openalex" -> "A5000000901")))
    )
    val edges = Vector(
      edge("ok", "am-v1:ok", L1, Vector(D1, D2)),
      edge("noauthored", "am-v1:noauthored", L1, Vector(D1, D2)),
      edge("authoredother", "am-v1:authoredother", L1, Vector(D1, D2)),
      edge("othernode", "am-v1:othernode", L1, Vector(D1, D2)),
      edge("otherlink", "am-v1:otherlink", L1, Vector(D1, D2)),
      edge("unresolved", "am-v1:unresolved", L1, Vector(D1, D2)),
      edge("nostate", "am-v1:nostate", L1, Vector(D1, D2)),
      edge("subset", "am-v1:ok", L1, Vector(D1)),
      edge("extra", "am-v1:ok", L1, Vector(D1, D2, Dx)),
      edge("noaccepted", "am-v1:ok", "cl-v1:no-accepted", Vector(D1, D2))
    )
    val violations = LoaderEdgesJob
      .mentionMappingViolations(
        sc.parallelize(edges, 2),
        sc.parallelize(mentions, 2),
        sc.parallelize(authored, 2),
        sc.parallelize(accepted, 2),
        sc.parallelize(positions, 2),
        part
      )
      .collect()
      .toSet
    assertEquals(
      violations,
      Set(
        "noauthored|mapping",
        "authoredother|mapping",
        "othernode|mapping",
        "otherlink|mapping",
        "unresolved|mapping",
        "nostate|mapping",
        "subset|decisions",
        "extra|decisions",
        // the link of "noaccepted" is not job 1's link of am-v1:ok either
        "noaccepted|mapping",
        "noaccepted|decisions",
        // no job 1 state LINKED to the researcher through the edge's link names a position
        "othernode|authorId",
        "otherlink|authorId",
        "unresolved|authorId",
        "nostate|authorId",
        "noaccepted|authorId"
      )
    )
  }

  test(
    "MENTION_MAPPING cross-check: the Work position named by joinMentionId must carry externalIds(source) == sourceAuthorId"
  ) {
    val part = new HashPartitioner(2)
    val W1 = "doi:10.5555/w1"
    val W2 = "doi:10.5555/w2"
    val L2 = "cl-v1:link-2"
    val author = "A5000000901"
    def edge(id: String, mentionId: String, link: String, source: Option[SourceType]) =
      AffiliationEdge(
        id,
        R1,
        "ror:000063q30",
        AffiliationBasis.AUTHOR_ENRICHMENT,
        source,
        Some(author),
        true,
        false,
        Vector.empty,
        "coauthor-v1",
        InputFixture.derived(SchemaVersions.AffiliationEdge, id),
        researcherJoin = Some(ResearcherJoin.MENTION_MAPPING.wire),
        joinMentionId = Some(mentionId),
        joinLinkId = Some(link),
        joinDecisionIds = Vector(D1, D2)
      )
    def authoredRow(mentionId: String) =
      AuthorshipRecord(
        mentionId,
        W1,
        R1,
        0,
        2,
        Some(2001),
        0.0,
        InputFixture.derived(SchemaVersions.AuthorshipRecord, mentionId)
      )
    // four LINKED mentions of R1, each with its own link and that link's ACCEPTED decisions and
    // an AUTHORED row from R1: every mapping and decision check holds for each of them
    val mentions = Vector(
      state("am-v1:carrier"),
      state("am-v1:sibling", linkId = Some(L2)),
      state("am-v1:othervalue"),
      state("am-v1:otherwork")
    )
    val authored = mentions.map(m => authoredRow(m.mentionId))
    val accepted = Vector(L1 -> Vector(D1, D2), L2 -> Vector(D1, D2))
    val positions = Vector(
      "am-v1:carrier" -> (W1, Map("openalex" -> author, "orcid" -> "0000-0002-1825-0097")),
      "am-v1:sibling" -> (W1, Map.empty[String, String]), // carries no author ID
      "am-v1:othervalue" -> (W1, Map("openalex" -> "A5000000999")),
      "am-v1:otherwork" -> (W2, Map("openalex" -> author)) // not the work of job 1's state
    )
    val edges = Vector(
      edge("correct", "am-v1:carrier", L1, Some(SourceType.OPENALEX)),
      // the producer bug: another LINKED mention of the same researcher, with that mention's own
      // link and ACCEPTED decisions, that does not carry the author ID
      edge("sibling", "am-v1:sibling", L2, Some(SourceType.OPENALEX)),
      edge("othervalue", "am-v1:othervalue", L1, Some(SourceType.OPENALEX)),
      edge("otherwork", "am-v1:otherwork", L1, Some(SourceType.OPENALEX)),
      // the position carries the ID under openalex, not under the edge's source
      edge("othersource", "am-v1:carrier", L1, Some(SourceType.CROSSREF)),
      edge("nosource", "am-v1:carrier", L1, None)
    )
    def violationsOf(es: Vector[AffiliationEdge]) =
      LoaderEdgesJob
        .mentionMappingViolations(
          sc.parallelize(es, 2),
          sc.parallelize(mentions, 2),
          sc.parallelize(authored, 2),
          sc.parallelize(accepted, 2),
          sc.parallelize(positions, 2),
          part
        )
        .collect()
        .toSet
    assertEquals(
      violationsOf(edges),
      Set(
        "sibling|authorId",
        "othervalue|authorId",
        "otherwork|authorId",
        "othersource|authorId",
        "nosource|authorId"
      )
    )
    // the correct edge alone gives none
    assertEquals(violationsOf(edges.take(1)), Set.empty[String])
  }

  test(
    "MENTION_MAPPING cross-check end to end: an edge naming another LINKED mention of the same researcher fails the run's invariant"
  ) {
    val f = InputFixture()
      .work("b1", 2001, "B")
      .work("b2", 2002, "B")
      .institution(I1, "Inst One")
      .mentionExternalId("b1", 0, "openalex", "A5000000001")
      .enrichment("A5000000001", "Person B", Vector(I1 -> Vector(2001)), Vector.empty)
    val (p, x) = run(f)
    val t = p.tables
    val carrier = mention(f.workId("b1"), 0)
    val sibling = mention(f.workId("b2"), 0)
    // the correct run: one MENTION_MAPPING edge naming b1's mention; the invariant holds
    val edges = x.affiliationEdges.collect().toVector
    assertEquals(
      edges.map(e => (e.researcherId, e.joinMentionId)),
      Vector((f.node("B"), Some(carrier)))
    )
    assertEquals(
      p.ledger.invariantsChecked.find(_._2 == LoaderEdgesJob.MentionMappingInvariant).map(_._3),
      Some(0L)
    )
    assertEquals(
      p.ledger.counterValue(LoaderEdgesJob.Job, "affiliatedWith/mentionMappingChecked"),
      1L
    )
    // b2's mention is LINKED to B too, with its own link and that link's ACCEPTED decisions, and
    // has an AUTHORED row from B: every earlier side of the check holds for it
    val s = t.mentions.collect().find(_.mentionId == sibling).get
    assertEquals(s.nodeId, Some(f.node("B")))
    assertEquals(s.status, Some(ResearcherResolutionStatus.LINKED))
    assert(s.linkId.isDefined && s.linkId != edges.head.joinLinkId, s)
    val accepted =
      AcceptedLinks.perLink(p.inputs.identityLinks, p.inputs.decisions, p.ctx.partitioner)
    val decisions = s.decisionIds.distinct.sorted
    assert(decisions.nonEmpty, s)
    assertEquals(accepted.lookup(s.linkId.get), Seq(decisions))
    // b2's Work position carries no OpenAlex author ID
    assertEquals(
      LoaderEdgesJob.authorPositions(t.works).lookup(sibling),
      Seq((f.workId("b2"), Map.empty[String, String]))
    )
    val bug = edges.head.copy(
      joinMentionId = Some(sibling),
      joinLinkId = s.linkId,
      joinDecisionIds = decisions
    )
    def check(es: Vector[AffiliationEdge]) =
      LoaderEdgesJob
        .mentionMappingViolations(
          sc.parallelize(es, 2),
          t.mentions,
          t.authored,
          accepted,
          LoaderEdgesJob.authorPositions(t.works),
          p.ctx.partitioner
        )
        .collect()
        .toSet
    assertEquals(check(edges), Set.empty[String])
    assertEquals(check(Vector(bug)), Set(s"${bug.edgeId}|authorId"))
    // as an in-run invariant the failure has a count, so the run manifest's invariantFailures is
    // not empty (the storage loader refuses such a run)
    val ledger = p.ledger
    ledger.invariant(
      "probe",
      LoaderEdgesJob.MentionMappingInvariant,
      LoaderEdgesJob.mentionMappingViolations(
        sc.parallelize(Vector(bug), 2),
        t.mentions,
        t.authored,
        accepted,
        LoaderEdgesJob.authorPositions(t.works),
        p.ctx.partitioner
      )
    )
    assertEquals(
      ledger.invariantFailures.filter(_.job == "probe").map(x => (x.invariant, x.count)),
      Vector((LoaderEdgesJob.MentionMappingInvariant, 1L))
    )
  }
}
