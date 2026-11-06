package org.scholarchain.hadoop

import org.scholarchain.core.*

class GroupResolverSpec extends munit.FunSuite {
  import ScholarChainCounters.*

  private lazy val dblp = new DblpMapLogic(new DblpRecordParser(TestSupport.entities))
  private val resolver = new GroupResolver(TestSupport.TestRunId, "test-stage", "dblp")

  private def mapped(xml: String, offset: Long, path: String = "/in/a.xml"): String = {
    val ctx = TestSupport.ctx(SourceType.DBLP, DblpRecordParser.RuleVersion, path)
    dblp
      .map(ctx, xml, offset, xml.length.toLong)
      .emissions
      .find(_.stream == Streams.Works)
      .get
      .value
  }

  private val a1 =
    """<article key="journals/x/A1"><author>Ann Lee</author><author>Bo Ng</author><title>Same</title><year>2020</year><ee>https://doi.org/10.1234/shared</ee></article>"""
  private val a1Again = a1 // identical content, different location
  private val a2 =
    """<article key="journals/x/A2"><author>Ann Lee</author><title>Different title</title><year>2020</year><ee>https://doi.org/10.1234/shared</ee></article>"""
  private val a3 =
    """<article key="journals/x/A3"><author>Zed Q</author><title>Third</title><year>2020</year><ee>https://doi.org/10.1234/shared</ee></article>"""
  private val key = Streams.shuffleKey(Streams.Works, "doi:10.1234/shared")

  private def streams(o: Outcome, s: String) = o.emissions.filter(_.stream == s)

  test("a single value: one work and one mention per author, no duplicate or conflict") {
    val o = resolver.resolve(key, Iterator(mapped(a1, 10)))
    assertEquals(streams(o, Streams.Works).size, 1)
    assertEquals(streams(o, Streams.Mentions).size, 2)
    assertEquals(o.counts.get(DUPLICATE), 0L)
    assertEquals(o.counts.get(CONFLICT), 0L)
    assertEquals(o.counts.get(MENTIONS_EMITTED), 2L)
    // mention rows are the validated mention JSON, keyed by mention id
    streams(o, Streams.Mentions).foreach { e =>
      val m = Contracts.read[AuthorMention](e.value).fold(vs => fail(vs.toString), identity)
      assertEquals(m.mentionId, e.key)
    }
  }

  test("identical content at different offsets and paths is a duplicate: one winner, counted") {
    val vals = Seq(mapped(a1, 10), mapped(a1Again, 9000, "/in/b.xml"), mapped(a1Again, 77))
    val o = resolver.resolve(key, vals.iterator)
    assertEquals(o.counts.get(DUPLICATE), 2L)
    assertEquals(o.counts.get(CONFLICT), 0L)
    assertEquals(streams(o, Streams.Works).size, 1)
    assertEquals(streams(o, Streams.Conflicts).size, 0)
  }

  test("different content for one id is a conflict: deterministic winner, losers listed") {
    val vals = Seq(mapped(a1, 10), mapped(a2, 500), mapped(a3, 900), mapped(a1Again, 1200))
    val o = resolver.resolve(key, vals.iterator)
    assertEquals(o.counts.get(CONFLICT), 1L)
    assertEquals(o.counts.get(DUPLICATE), 1L)
    val conflict = ujson.read(streams(o, Streams.Conflicts).head.value)
    assertEquals(conflict("conflictSchemaVersion").str, "conflict-v1")
    assertEquals(conflict("winnerSourceRecordId").str, "journals/x/A1") // smallest sourceRecordId
    assertEquals(
      conflict("losers").arr.map(_("sourceRecordId").str).toSeq,
      Seq("journals/x/A2", "journals/x/A3")
    )
    assertEquals(conflict("valuesSeen").num.toInt, 4)
    val winner = Contracts.read[WorkRecord](streams(o, Streams.Works).head.value).toOption.get
    assertEquals(winner.sourceRecordId, "journals/x/A1")
  }

  test("the result does not depend on the order of the values (all permutations)") {
    val vals = Vector(mapped(a1, 10), mapped(a2, 500), mapped(a3, 900), mapped(a1Again, 1200))
    val results = vals.permutations.map { p =>
      val o = resolver.resolve(key, p.iterator)
      (o.emissions.map(e => (e.stream, e.key, e.value)).sorted, o.counts.render)
    }.toSet
    // the representative of identical content is the smallest raw JSON, so it is order independent too
    assertEquals(results.size, 1)
  }

  test("F5: more distinct contents than MaxDistinct: winner and counts are order independent") {
    val n = GroupResolver.MaxDistinct + 8
    def rec(i: Int) = mapped(
      s"""<article key="journals/x/N${"%03d".format(
          i
        )}"><author>Ann Lee</author><title>T$i</title><year>2020</year><ee>https://doi.org/10.1234/shared</ee></article>""",
      i.toLong
    )
    val vals = (0 until n).map(rec).toVector
    def run(vs: Seq[String]) = {
      val o = resolver.resolve(key, vs.iterator)
      (o.emissions.map(e => (e.stream, e.key, e.value)).sorted, o.counts.render)
    }
    val forward = run(vals)
    assertEquals(run(vals.reverse), forward)
    // the smallest sourceRecordId arrives LAST in the reversed order and is still the winner
    (1 to 4).foreach(s => assertEquals(run(new scala.util.Random(s).shuffle(vals)), forward))
    val o = resolver.resolve(key, vals.reverse.iterator)
    val conflict = ujson.read(streams(o, Streams.Conflicts).head.value)
    assertEquals(conflict("winnerSourceRecordId").str, "journals/x/N000")
    assertEquals(conflict("untrackedContents").num.toInt, 8)
    assertEquals(conflict("losers").arr.size, GroupResolver.MaxDistinct - 1)
    assertEquals(o.counts.get(CONFLICT), 1L)
  }

  test("a winner that fails Contracts.read is a SCHEMA_FAILURE reject, never emitted") {
    val broken =
      """{"workId":"doi:10.1234/shared","source":"dblp","sourceRecordId":"journals/x/Z"}"""
    val o = resolver.resolve(key, Iterator(broken))
    assertEquals(o.counts.get(SCHEMA_FAILURE), 1L)
    assertEquals(o.rejects.map(_.reasonCode), Vector(ReasonCode.SchemaFailure))
    assert(o.emissions.isEmpty)
  }

  test("values that are not JSON objects are a reject") {
    val o = resolver.resolve(key, Iterator("not json", "[1]"))
    assertEquals(o.rejects.map(_.reasonCode), Vector(ReasonCode.JsonMalformed))
  }

  test("grouping is per (source, id): the same id from two sources is not a conflict") {
    val k1 = Streams.shuffleKey(Streams.Works, "dblp\u0002doi:10.1234/shared")
    val o = resolver.resolve(k1, Iterator(mapped(a1, 10)))
    assertEquals(o.counts.get(CONFLICT), 0L)
    assertEquals(streams(o, Streams.Works).head.key, "doi:10.1234/shared") // the tag is stripped
  }

  test("venues, topics and institutions pass through Contracts.read; duplicates counted") {
    val prov = TestSupport.ctx(SourceType.DBLP).prov(SchemaVersions.Venue, "conf/dac")
    val v1 =
      Contracts.write(Venue("dblp-venue:conf/dac", "DAC", "dac", Map.empty, prov)).toOption.get
    val v2 = Contracts
      .write(Venue("dblp-venue:conf/dac", "DAC", "dac", Map.empty, prov.copy(inputPath = "/other")))
      .toOption
      .get
    val o =
      resolver.resolve(Streams.shuffleKey(Streams.Venues, "dblp-venue:conf/dac"), Iterator(v1, v2))
    assertEquals(o.counts.get(DUPLICATE), 1L)
    assertEquals(o.counts.get(VENUES_EMITTED), 1L)
  }
}
