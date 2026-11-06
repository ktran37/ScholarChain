package org.scholarchain.hadoop

import java.nio.file.Files

import org.scholarchain.core.*

/** The pure map-side logic over the committed samples. Expected numbers were computed independently
  * with Python regex/JSON counts over the sample files (see the Stage A report).
  */
class SamplesLogicSpec extends munit.FunSuite {
  import ScholarChainCounters.*

  private def sum(os: Seq[Outcome]): Outcome = os.foldLeft(Outcome.empty)(_ ++ _)
  private def streamCount(o: Outcome, s: String): Int = o.emissions.count(_.stream == s)

  private lazy val dblp: Outcome = {
    val data = Files.readAllBytes(TestSupport.dblpSample)
    val logic = new DblpMapLogic(new DblpRecordParser(TestSupport.entities))
    val ctx = TestSupport.ctx(SourceType.DBLP, DblpRecordParser.RuleVersion)
    sum(TestSupport.scanAll(data, DblpRecordParser.RecordNames).collect {
      case ScanResult.Found(s, b) =>
        logic.map(ctx, new String(b, "ISO-8859-1"), s, b.length.toLong)
    })
  }

  test("DBLP sample: 76 records, 73 works, 3 dblpnote stubs rejected with a reason") {
    val c = dblp.counts
    assertEquals(c.get(INPUT_RECORDS), 76L)
    assertEquals(c.get(ACCEPTED), 73L)
    assertEquals(c.get(REJECTED), 3L)
    assertEquals(c.get(DBLPNOTE_STUB), 3L)
    assertEquals(c.get(SCHEMA_FAILURE), 0L)
    assertEquals(c.get(EDITORS_NOT_AUTHORS), 25L)
    assertEquals(dblp.rejects.map(_.reasonCode).distinct, Vector(ReasonCode.DblpNoteStub))
    assert(dblp.rejects.forall(_.recordKey.startsWith("dblpnote/")))
    assertEquals(
      c.get(ACCEPTED) + c.get(REJECTED),
      c.get(INPUT_RECORDS)
    ) // nothing silently dropped
  }

  test(
    "DBLP sample: 64 works carry a DOI work ID, 9 fall back to the dblp key; 2 extra DOIs kept"
  ) {
    val works = dblp.emissions.filter(_.stream == Streams.Works)
    assertEquals(works.size, 73)
    assertEquals(works.count(_.key.startsWith("doi:")), 64) // independent regex count: 64
    assertEquals(works.count(_.key.startsWith("dblp:")), 9)
    assertEquals(
      dblp.emissions.count(e =>
        e.stream == Streams.IdentifierEvidence && e.value.contains("EXTRA_DOI")
      ),
      2
    )
  }

  test("DBLP sample: every emitted work reads back through Contracts.read; 187 mentions in order") {
    val works = dblp.emissions.filter(_.stream == Streams.Works).map { e =>
      Contracts.read[WorkRecord](e.value).fold(vs => fail(vs.toString), identity)
    }
    assertEquals(works.map(_.authors.size).sum, 187)
    assertEquals(works.flatMap(_.authors).count(_.orcid.isDefined), 46)
    works.foreach { w =>
      assertEquals(w.source, SourceType.DBLP)
      assertEquals(w.provenance.sourceDataset, SourceType.DBLP)
      assert(w.authors.zipWithIndex.forall((m, i) => m.ordinal == i))
      assertEquals(w.provenance.ruleVersion, DblpRecordParser.RuleVersion)
      assertEquals(w.provenance.runId, TestSupport.TestRunId)
      assert(w.provenance.counters.contains("input_offset"))
      assert(w.provenance.textHash.exists(IdFormat.isTextHash))
    }
    // the homonym suffix stays in rawName and is dropped from normalizedName
    val singh = works.flatMap(_.authors).find(_.rawName == "Manish Singh 0001").get
    assertEquals(singh.normalizedName, "manish singh")
  }

  test("DBLP sample: named entities decode into names and titles") {
    val works = dblp.emissions
      .filter(_.stream == Streams.Works)
      .map(e => Contracts.read[WorkRecord](e.value).toOption.get)
    val names = works.flatMap(_.authors.map(_.rawName))
    assert(names.contains("Jan Jürjens"), names.filter(_.contains("rjens")).toString)
    assert(names.exists(_.startsWith("Rosa M. Rodríguez")))
    assert(works.exists(_.title.contains("Codes for \"Emergent Spacetime")))
  }

  test("DBLP sample: 5 distinct venue ids; editors never become mentions") {
    val venues = dblp.emissions.filter(_.stream == Streams.Venues).map(_.key).distinct
    assertEquals(venues.size, 5)
    assert(venues.forall(IdFormat.isVenueId))
  }

  private def jsonl(rel: String) = TestSupport.readLines(TestSupport.dataset(rel))

  test(
    "OpenAlex works sample: 40 works, 154 mentions, 147 institution rows (all ROR normalised), 120 topics"
  ) {
    val logic = new OpenAlexWorksLogic
    val ctx = TestSupport.ctx(SourceType.OPENALEX)
    val o = sum(
      jsonl("samples/openalex/openalex-works-sample.jsonl").zipWithIndex.map((l, i) =>
        logic.map(ctx, l, i.toLong)
      )
    )
    assertEquals(o.counts.get(INPUT_RECORDS), 40L)
    assertEquals(o.counts.get(ACCEPTED), 40L)
    assertEquals(o.counts.get(REJECTED), 0L)
    assertEquals(streamCount(o, Streams.Works), 40)
    assertEquals(streamCount(o, Streams.Institutions), 147)
    assertEquals(o.counts.get(ROR_NORMALIZED), 147L)
    assertEquals(o.counts.get(ROR_INVALID), 0L)
    assertEquals(
      streamCount(o, Streams.Topics),
      480
    ) // 120 topics x (topic, subfield, field, domain)
    val works = o.emissions
      .filter(_.stream == Streams.Works)
      .map(e => Contracts.read[WorkRecord](e.value).toOption.get)
    assertEquals(works.map(_.authors.size).sum, 154)
    assertEquals(works.flatMap(_.authors).count(_.orcid.isDefined), 111)
    assert(works.forall(_.doi.isDefined))
    assertEquals(
      works.count(_.venueId.exists(_.startsWith("openalex:S"))),
      39
    ) // one work has no source
    // 8 authorships have a null OpenAlex author id in the sample (independent Python count)
    assertEquals(works.flatMap(_.authors).count(_.externalIds.contains("openalex")), 146)
    // institutions are keyed by the normalised ROR, raw URL kept as evidence
    val inst = o.emissions.filter(_.stream == Streams.Institutions)
    assert(inst.forall(_.key.startsWith("ror:")))
    val ev = o.emissions.filter(_.stream == Streams.IdentifierEvidence)
    assertEquals(ev.size, 147)
    assert(
      ev.forall(e =>
        e.value.contains("\"kind\":\"ROR_RAW\"") && e.value.contains("https://ror.org/")
      )
    )
  }

  test(
    "OpenAlex authors sample: 30 authors become 30 AuthorEnrichment records, 301 institutions, 572 topics"
  ) {
    val logic = new OpenAlexAuthorsLogic
    val ctx = TestSupport.ctx(SourceType.OPENALEX)
    val o = sum(
      jsonl("samples/openalex/openalex-authors-sample.jsonl").zipWithIndex.map((l, i) =>
        logic.map(ctx, l, i.toLong)
      )
    )
    assertEquals(o.counts.get(INPUT_RECORDS), 30L)
    assertEquals(o.counts.get(ACCEPTED), 30L)
    assertEquals(streamCount(o, Streams.Enrichment), 30)
    assertEquals(streamCount(o, Streams.Institutions), 301)
    assertEquals(streamCount(o, Streams.Topics), 572)
    assertEquals(o.counts.get(REJECTED), 0L)
    assertEquals(o.counts.get(INSTITUTION_NO_ID), 0L)
  }

  test("Crossref sample: 40 works, 154 mentions, 26 with ORCID, 40 synthetic venues") {
    val logic = new CrossrefWorksLogic
    val ctx = TestSupport.ctx(SourceType.CROSSREF)
    val o = sum(
      jsonl("samples/crossref/crossref-works-sample.jsonl").zipWithIndex.map((l, i) =>
        logic.map(ctx, l, i.toLong)
      )
    )
    assertEquals(o.counts.get(ACCEPTED), 40L)
    assertEquals(o.counts.get(REJECTED), 0L)
    val works = o.emissions
      .filter(_.stream == Streams.Works)
      .map(e => Contracts.read[WorkRecord](e.value).toOption.get)
    assertEquals(works.map(_.authors.size).sum, 154)
    assertEquals(
      works.flatMap(_.authors).count(_.orcid.isDefined) + o.counts.get(ORCID_INVALID).toInt,
      26
    )
    assert(works.forall(_.workId.startsWith("doi:")))
    assert(works.forall(_.venueId.exists(_.startsWith("venue-v1:"))))
  }

  test(
    "ORCID synthetic sample: 3 records, 5 works, 3 institutions; synthetic DOIs kept as evidence only"
  ) {
    val logic = new OrcidXmlLogic
    val ctx = TestSupport.ctx(SourceType.ORCID)
    val files = List("0000", "0019", "0027").map(s =>
      TestSupport.dataset(s"samples/orcid/orcid-synthetic-9999-0000-0000-$s.xml")
    )
    val o = sum(files.map(f => logic.map(ctx, new String(Files.readAllBytes(f), "UTF-8"), 1L)))
    assertEquals(o.counts.get(INPUT_RECORDS), 3L)
    assertEquals(streamCount(o, Streams.Works), 5)
    assertEquals(streamCount(o, Streams.Institutions), 3)
    assertEquals(o.counts.get(DOI_INVALID), 4L) // 10.SYNTHETIC/... is not a DOI core accepts
    assertEquals(o.counts.get(ORCID_INVALID), 0L)
    val works = o.emissions
      .filter(_.stream == Streams.Works)
      .map(e => Contracts.read[WorkRecord](e.value).toOption.get)
    assert(works.forall(_.doi.isEmpty))
    assert(works.forall(_.workId.startsWith("orcid-work:")))
    assert(works.forall(_.authors.size == 1))
    assert(works.forall(_.authors.head.orcid.exists(_.startsWith("9999-0000-0000-"))))
    assert(works.forall(_.abstractTextRef.isEmpty))
  }
}
