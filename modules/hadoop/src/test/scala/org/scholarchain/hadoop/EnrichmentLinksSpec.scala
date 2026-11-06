package org.scholarchain.hadoop

import java.nio.file.Files

import org.scholarchain.core.*

/** `AuthorEnrichment` (OpenAlex authors) and `WorkTopicLink` (OpenAlex works). Expected sample
  * numbers were counted independently with Python over the committed samples.
  */
class EnrichmentLinksSpec extends munit.FunSuite {
  import ScholarChainCounters.*

  private def lines(rel: String): Vector[String] =
    TestSupport.readLines(TestSupport.dataset(rel)).filter(_.trim.nonEmpty)

  private val ctx = TestSupport.ctx(SourceType.OPENALEX)
  private val authors = new OpenAlexAuthorsLogic
  private val works = new OpenAlexWorksLogic

  private def enrichments(o: Outcome): Vector[AuthorEnrichment] =
    o.emissions.filter(_.stream == Streams.Enrichment).map { e =>
      Contracts.read[AuthorEnrichment](e.value).fold(vs => fail(vs.toString), identity)
    }

  private lazy val sampleAuthors: Outcome =
    lines("samples/openalex/openalex-authors-sample.jsonl").zipWithIndex
      .map((l, i) => authors.map(ctx, l, i.toLong))
      .foldLeft(Outcome.empty)(_ ++ _)

  test("authors sample: counts of the carried facts equal the independent Python counts") {
    val es = enrichments(sampleAuthors)
    assertEquals(es.size, 30)
    assert(es.forall(_.source == SourceType.OPENALEX))
    assert(es.forall(e => IdFormat.isBareOpenAlexAuthor(e.sourceAuthorId)))
    assertEquals(es.count(_.orcid.isDefined), 22)
    assertEquals(es.count(_.institutionIds.isEmpty), 5) // last_known_institutions: null
    assertEquals(es.map(_.institutionIds.size).sum, 32)
    assertEquals(es.map(_.topicIds.size).sum, 143)
    assertEquals(es.map(_.affiliations.size).sum, 269)
    assertEquals(es.flatMap(_.affiliations).map(_.years.size).sum, 934)
    assertEquals(es.map(_.nameAlternatives.size).sum, 141)
    assertEquals(es.flatMap(_.worksCount).sum, 4669L)
    assertEquals(es.flatMap(_.citedByCount).sum, 154712L)
    // every key is unique, every provenance agrees with the key
    assertEquals(es.map(_.sourceAuthorId).distinct.size, 30)
    es.foreach { e =>
      assertEquals(e.provenance.sourceRecordId, e.sourceAuthorId)
      assertEquals(e.provenance.sourceDataset, SourceType.OPENALEX)
    }
    // the first author of the sample, checked by hand against the source line
    val first = es.head
    assertEquals(first.sourceAuthorId, "A5110371381")
    assertEquals(first.displayName, "Walden C. Rhines")
    assertEquals(first.orcid, None)
    assert(first.nameAlternatives.contains("W. C. Rhines"))
    assertEquals(first.affiliations.size, 4)
    assertEquals(first.affiliations.head.institutionId, "ror:03szxk541")
    assertEquals(first.affiliations.head.years, Vector(2007))
    assertEquals(
      first.affiliations(1).years,
      Vector(1997, 2003, 2004, 2005, 2006, 2009, 2014, 2015,
        2016) // ascending, source is descending
    )
  }

  test("authors: institution ids are normalised RORs and every referenced institution is emitted") {
    val es = enrichments(sampleAuthors)
    val emittedInstitutions =
      sampleAuthors.emissions.filter(_.stream == Streams.Institutions).map(_.key).toSet
    val referenced = es.flatMap(e => e.institutionIds ++ e.affiliations.map(_.institutionId))
    assert(referenced.forall(_.startsWith("ror:")))
    assert(referenced.forall(emittedInstitutions.contains))
    val emittedTopics = sampleAuthors.emissions.filter(_.stream == Streams.Topics).map(_.key).toSet
    assert(es.flatMap(_.topicIds).forall(emittedTopics.contains))
  }

  private def author(extra: (String, ujson.Value)*): String = {
    val base = ujson.Obj(
      "id" -> "https://openalex.org/A123",
      "display_name" -> "Ada Lovelace",
      "works_count" -> 3,
      "cited_by_count" -> 7
    )
    extra.foreach((k, v) => base(k) = v)
    ujson.write(base)
  }

  test("authors: null institutions, duplicates, bad years and un-id-able institutions") {
    val inst = (id: String, ror: ujson.Value, name: String) =>
      ujson.Obj("id" -> id, "ror" -> ror, "display_name" -> name)
    val line = author(
      "display_name_alternatives" -> ujson.Arr("A. Lovelace", "A. Lovelace", " ", "Ada L."),
      "last_known_institutions" -> ujson.Arr(
        inst("https://openalex.org/I1", "https://ror.org/03szxk541", "MG"),
        inst("https://openalex.org/I1", "https://ror.org/03szxk541", "MG"),
        ujson.Obj("display_name" -> "No id at all"), // dropped, counted
        inst("https://openalex.org/I9", ujson.Null, "") // blank name: would be rejected, dropped
      ),
      "affiliations" -> ujson.Arr(
        ujson.Obj(
          "institution" -> inst("https://openalex.org/I1", "https://ror.org/03szxk541", "MG"),
          "years" -> ujson.Arr(2016, 2015, 99999, 2015)
        ),
        ujson.Obj(
          "institution" -> inst("https://openalex.org/I1", "https://ror.org/03szxk541", "MG"),
          "years" -> ujson.Arr(2001)
        )
      ),
      "topics" -> ujson.Arr(
        ujson.Obj("id" -> "https://openalex.org/T1", "display_name" -> "Topic one"),
        ujson.Obj("id" -> "https://openalex.org/T1", "display_name" -> "Topic one"),
        ujson.Obj("id" -> "https://openalex.org/C42", "display_name" -> "A concept, not a topic")
      )
    )
    val o = authors.map(ctx, line, 0L)
    val e = enrichments(o).head
    assertEquals(e.nameAlternatives, Vector("A. Lovelace", "Ada L."))
    assertEquals(e.institutionIds, Vector("ror:03szxk541"))
    assertEquals(
      e.affiliations,
      Vector(AuthorAffiliation("ror:03szxk541", Vector(2001, 2015, 2016)))
    )
    assertEquals(e.topicIds, Vector("openalex:T1"))
    // dropped from the lists and counted: the one without any id, and the one without a name
    assertEquals(o.counts.get(INSTITUTION_NO_ID), 2L)
  }

  test("authors: invalid ORCID is evidence only; valid ORCID is the bare canonical iD") {
    val bad = authors.map(ctx, author("orcid" -> "https://orcid.org/0000-0002-1825-0098"), 0L)
    assertEquals(enrichments(bad).head.orcid, None)
    assertEquals(bad.counts.get(ORCID_INVALID), 1L)
    assertEquals(bad.emissions.count(_.stream == Streams.InvalidOrcid), 1)
    val good = authors.map(ctx, author("orcid" -> "https://orcid.org/0000-0002-1825-0097"), 0L)
    assertEquals(enrichments(good).head.orcid, Some("0000-0002-1825-0097"))
    assertEquals(good.counts.get(ORCID_INVALID), 0L)
  }

  test("authors: no display name is a reject, not a silent drop; counts stay consistent") {
    val o = authors.map(
      ctx,
      ujson.write(ujson.Obj("id" -> "https://openalex.org/A5", "display_name" -> " ")),
      3L
    )
    assertEquals(o.rejects.map(_.reasonCode), Vector(ReasonCode.BlankAuthorName))
    assertEquals(o.counts.get(NO_AUTHOR_NAME), 1L)
    assertEquals(o.counts.get(ACCEPTED), 0L)
    assertEquals(o.counts.get(INPUT_RECORDS), 1L)
    assertEquals(enrichments(o), Vector.empty)
  }

  // ---- work-topic links ------------------------------------------------------------------------

  private def topic(id: String, name: String, score: ujson.Value): ujson.Obj =
    ujson.Obj("id" -> id, "display_name" -> name, "score" -> score)

  private def work(topics: ujson.Value): String =
    ujson.write(
      ujson.Obj(
        "id" -> "https://openalex.org/W42",
        "title" -> "A title",
        "publication_year" -> 2020,
        "doi" -> "https://doi.org/10.1000/abc",
        "authorships" -> ujson.Arr(),
        "topics" -> topics
      )
    )

  private def links(o: Outcome): Vector[WorkTopicLink] =
    o.emissions.filter(_.stream == Streams.WorkTopicLinks).map { e =>
      Contracts.read[WorkTopicLink](e.value).fold(vs => fail(vs.toString), identity)
    }

  test("work topics: link per topic, rank is the source position, score kept in [0,1]") {
    val o = works.map(
      ctx,
      work(
        ujson.Arr(
          topic("https://openalex.org/T10", "One", 0.75),
          topic("https://openalex.org/T11", "Two", 0.0),
          topic("https://openalex.org/T10", "One again", 0.5), // duplicate: first position wins
          topic("https://openalex.org/T12", "Three", 1.7), // out of range: link without score
          topic("https://openalex.org/Tbad", "Bad id", 0.1), // no valid id: counted, no link
          topic("https://openalex.org/T13", "", 0.1) // no label: counted, no link
        )
      ),
      0L
    )
    val ls = links(o)
    assertEquals(
      ls.map(l => (l.topicId, l.rank, l.score)),
      Vector(
        ("openalex:T10", Some(0), Some(0.75)),
        ("openalex:T11", Some(1), Some(0.0)),
        ("openalex:T12", Some(3), None)
      )
    )
    assert(ls.forall(_.workId.startsWith("doi:10.1000")))
    assertEquals(o.counts.get(SCORE_INVALID), 1L)
    assertEquals(o.counts.get(TOPIC_NO_ID), 2L)
    assertEquals(o.counts.get(DUPLICATE), 1L)
    ls.foreach(l => assertEquals(l.provenance.sourceDataset, SourceType.OPENALEX))
    assertEquals(o.emissions.filter(_.stream == Streams.WorkTopicLinks).map(_.key).distinct.size, 3)
  }

  test("work topics: sample gives 120 links, 3 per work, ranks 0..2, scores within [0,1]") {
    val o = lines("samples/openalex/openalex-works-sample.jsonl").zipWithIndex
      .map((l, i) => works.map(ctx, l, i.toLong))
      .foldLeft(Outcome.empty)(_ ++ _)
    val ls = links(o)
    assertEquals(ls.size, 120)
    assertEquals(o.counts.get(SCORE_INVALID), 0L)
    assertEquals(ls.groupBy(_.workId).values.map(_.size).toSet, Set(3))
    assertEquals(ls.flatMap(_.rank).toSet, Set(0, 1, 2))
    assert(ls.flatMap(_.score).forall(s => s >= 0.0 && s <= 1.0))
    val emittedTopics = o.emissions.filter(_.stream == Streams.Topics).map(_.key).toSet
    assert(ls.forall(l => emittedTopics.contains(l.topicId)))
  }

  test("a work that is rejected emits no topic links") {
    val o = works.map(
      ctx,
      ujson.write(
        ujson.Obj(
          "id" -> "https://openalex.org/W7",
          "title" -> " ",
          "topics" -> ujson.Arr(topic("https://openalex.org/T1", "One", 0.5))
        )
      ),
      0L
    )
    assertEquals(links(o), Vector.empty)
    assertEquals(o.counts.get(REJECTED), 1L)
  }
}
