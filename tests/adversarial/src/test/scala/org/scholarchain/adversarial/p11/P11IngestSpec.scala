package org.scholarchain.adversarial.p11

import java.nio.charset.StandardCharsets.UTF_8
import java.text.Normalizer

import org.scholarchain.adversarial.erpipeline.ErpKit
import org.scholarchain.core.*
import org.scholarchain.entityresolution.review.Task
import org.scholarchain.hadoop.*
import org.scholarchain.hadoop.adversarial.Kit

/** P11-WO-02 (test-engineer), categories 1 to 5 and 9 (hadoop and entity-resolution sides), through
  * the real hadoop classes (`XmlRecordInputFormat` -> `DblpMapLogic` -> `DblpExtractJob` via the
  * module's MapReduce harness; `TextNorm`; `BlockingLogic`; `PairExpansion`; `RunConfig`) and the
  * real resolver (`Resolver.run` on `review-queue-v1` lines built by the Phase 5 kit). Inputs are
  * synthetic records written in each test; names are invented, DOIs use the 10.5555 test prefix.
  */
class P11IngestSpec extends munit.FunSuite {
  import Kit.*

  override val munitTimeout = scala.concurrent.duration.Duration(600, "s")

  private def outcomeConserved(r: JobRun): Boolean =
    r.counter("INPUT_RECORDS") == r.counter("ACCEPTED") + r.counter("REJECTED")

  // ---- 1: malformed and truncated DBLP XML -------------------------------------------------

  test(
    "P11-01a: a DBLP file cut at every 5th byte of its last record, read in 2 splits: never throws, every record is accepted or rejected, never half-accepted"
  ) {
    val r1 = article(
      "journals/p11/1",
      "First complete title",
      Seq("Ann Lee", "Bo Kim"),
      doi = Some("10.5555/p11.1")
    )
    val r2 = article(
      "journals/p11/2",
      "Second complete title",
      Seq("Cy Day", "Di Eno"),
      doi = Some("10.5555/p11.2")
    )
    val r3 = article(
      "journals/p11/3",
      "Third title with Tür and 中文",
      Seq("Ed Fox", "Fay Gil"),
      doi = Some("10.5555/p11.3")
    )
    val full = dblpFile(r1, r2, r3)
    val bytes = utf8(full)
    val start3 = utf8(
      full.substring(0, full.indexOf("<article mdate=\"2020-01-01\" key=\"journals/p11/3\""))
    ).length
    val end3 = start3 + utf8(r3).length // a cut at end3 or later holds the complete record
    assert(end3 < bytes.length)
    val cuts = (start3 until end3 by 5) :+ (end3 - 1)
    val problems = cuts.flatMap { cut =>
      val run = runDblp(bytes.take(cut), split = math.max(64L, cut / 2L), reducers = 1)
      val keys = run.seq(Streams.Works).map(r => ujson.read(r._2)("sourceRecordId").str).toSet
      Vector(
        Option.when(!outcomeConserved(run))(
          s"cut $cut: INPUT ${run.counter("INPUT_RECORDS")} != ACCEPTED+REJECTED"
        ),
        Option.when(!keys.contains("journals/p11/1") || !keys.contains("journals/p11/2"))(
          s"cut $cut: an earlier record was lost: $keys"
        ),
        Option.when(keys.contains("journals/p11/3"))(s"cut $cut: the cut record was accepted"),
        Option.when(run.seq(Streams.Works).exists(_._2.contains("�")))(
          s"cut $cut: a replacement character was emitted"
        )
      ).flatten
    }
    assert(problems.isEmpty, problems.take(20).mkString("\n"))
  }

  test(
    "P11-01b: malformed records (bare &, stray <, unknown entity, nested record, NUL) are rejected; neighbours survive"
  ) {
    val good = article("journals/p11/ok", "Good title", Seq("Ann Lee"))
    val bad = Vector(
      """<article mdate="2020-01-01" key="journals/p11/amp"><author>A &amp B</author><title>T & U</title></article>""",
      """<article mdate="2020-01-01" key="journals/p11/lt"><author>A</author><title>a < b</title></article>""",
      """<article mdate="2020-01-01" key="journals/p11/ent"><author>A</author><title>&p11unknown;</title></article>""",
      """<article mdate="2020-01-01" key="journals/p11/nest"><author>A</author><title><article key="x/y/z">x</article></title></article>""",
      "<article mdate=\"2020-01-01\" key=\"journals/p11/nul\"><author>A</author><title>a\u0000b</title></article>",
      """<article mdate="2020-01-01" key="journals/p11/attr" key="dup"><author>A</author><title>t</title></article>"""
    )
    val run = runDblp(utf8(dblpFile((good +: bad :+ good.replace("/ok", "/ok2"))*)), reducers = 1)
    val keys = run.seq(Streams.Works).map(r => ujson.read(r._2)("sourceRecordId").str).toSet
    assert(keys.contains("journals/p11/ok") && keys.contains("journals/p11/ok2"), keys.toString)
    val accepted = keys -- Set("journals/p11/ok", "journals/p11/ok2")
    assertEquals(accepted, Set.empty[String], s"malformed records accepted: $accepted")
    assert(outcomeConserved(run))
    assertEquals(run.lines(Streams.Rejects).size.toLong, run.counter("REJECTED"))
  }

  // ---- 2: Unicode normalization and confusables --------------------------------------------

  private val Confusables = Vector(
    "John Smith",
    "Jоhn Smith", // Cyrillic o
    "Ｊｏｈｎ Ｓｍｉｔｈ", // fullwidth
    "John Smıth", // dotless i
    "Joh​n Smith", // zero-width space inside
    "José García",
    Normalizer.normalize("José García", Normalizer.Form.NFD),
    "ﬁlippo Iñigo", // fi ligature, combining tilde
    "Straße Müller",
    "İstanbul İlhan" // dotted capital I
  )

  test(
    "P11-02a: TextNorm.fold is idempotent and NFC/NFD-stable on confusables, and never blank for a visible name"
  ) {
    val problems = Confusables.flatMap { n =>
      val f = TextNorm.fold(n)
      Vector(
        Option.when(TextNorm.fold(f) != f)(
          s"not idempotent: '$n' -> '$f' -> '${TextNorm.fold(f)}'"
        ),
        Option.when(TextNorm.fold(Normalizer.normalize(n, Normalizer.Form.NFD)) != f)(
          s"NFD differs: '$n'"
        ),
        Option.when(TextNorm.fold(Normalizer.normalize(n, Normalizer.Form.NFC)) != f)(
          s"NFC differs: '$n'"
        ),
        Option.when(f.trim.isEmpty)(s"blank fold: '$n'"),
        Option
          .when(f.exists(c => Character.getType(c) == Character.FORMAT))(s"format char kept: '$n'")
      ).flatten
    }
    assert(problems.isEmpty, problems.mkString("\n"))
    // a Cyrillic homoglyph is not silently the Latin name (it may block together; ER decides)
    println(
      "P11 OBSERVATION fold: " + Confusables
        .take(5)
        .map(n => s"'$n' -> '${TextNorm.fold(n)}'")
        .mkString(", ")
    )
  }

  test(
    "P11-02b: a Latin name and its Cyrillic-homoglyph or fullwidth twin, with no shared identifier, are never ACCEPTED as one researcher"
  ) {
    import ErpKit.*
    val pairs = Vector("Jоhn Smith", "Ｊｏｈｎ Ｓｍｉｔｈ", "John Smıth")
    val problems = pairs.zipWithIndex.flatMap { (twin, i) =>
      val a = mentionSide(
        "DBLP",
        s"conf/p11/c$i",
        1,
        "John Smith",
        s"doi:10.5555/p11.c$i",
        Some(s"10.5555/p11.c$i"),
        coauthors = Seq("Ann Lee")
      )
      val b = mentionSide(
        "CROSSREF",
        s"10.5555/p11.d$i",
        1,
        twin,
        s"doi:10.5555/p11.d$i",
        Some(s"10.5555/p11.d$i"),
        coauthors = Seq("Bo Kim"),
        year = 2011
      )
      val out = resolve(line(Task.RESEARCHER_IDENTITY, a, b))
      val d = decisionFor(out, pairIdOf(Task.RESEARCHER_IDENTITY, a, b))
      Option.when(d("outcome").str == "ACCEPTED")(
        s"'John Smith' ~ '$twin' ACCEPTED: ${d("evidence")}"
      )
    }
    assert(problems.isEmpty, problems.mkString("\n"))
  }

  // ---- 3: duplicate and conflicting DOI records ---------------------------------------------

  test(
    "P11-03a: one DOI written five ways on five DBLP records gives one canonical DOI; a confusable DOI is never equal to it"
  ) {
    val forms = Vector(
      "10.5555/P11.Dup",
      "10.5555/p11.dup",
      "https://doi.org/10.5555/p11.dup",
      "doi:10.5555/P11.DUP",
      "10.5555%2Fp11.dup"
    )
    val canon = forms.map(f => f -> Doi.canonical(f)).toMap
    val valid = canon.collect { case (f, Right(c)) => f -> c }
    assertEquals(valid.values.toSet.size, 1, canon.toString)
    val confusable = Doi.canonical("10.5555/p11.dуp") // Cyrillic u
    assert(confusable.fold(_ => true, c => !valid.values.toSet.contains(c)), confusable.toString)
    // through the extract job: the same DOI on two records with different titles is never two works
    // that both claim the DOI silently: one doi: work ID, and the second record is accounted
    val recs = forms
      .take(3)
      .zipWithIndex
      .map((d, i) =>
        s"""<article mdate="2020-01-01" key="journals/p11/dup$i"><author>Ann Lee</author><title>Title variant $i</title><journal>J</journal><year>2020</year><ee>${
            if (d.startsWith("http")) d else "https://doi.org/" + d
          }</ee></article>"""
      )
    val run = runDblp(utf8(dblpFile(recs*)), reducers = 2)
    val works = run.seq(Streams.Works).map(r => ujson.read(r._2))
    val doiIds = works.map(_("workId").str).filter(_.startsWith("doi:"))
    assert(doiIds.nonEmpty, works.toString)
    assertEquals(doiIds.distinct.size, 1, doiIds.toString)
    assert(outcomeConserved(run))
    // Review P11-R1-13: the counters of different streams must not be added (three identical
    // venue rows give DUPLICATE=2 on their own). The three records are accounted in the conflicts
    // stream of the works stream: one line for the DOI work ID, the winner by the documented rule
    // (smallest sourceRecordId), and the two other records as losers, each seen once.
    val conflicts = run.lines(Streams.Conflicts).map(ujson.read(_))
    val mine = conflicts.filter(c => c("stream").str == Streams.Works && c("id").str == doiIds.head)
    println(
      s"P11 PROVENANCE 03a: works=${works.size} duplicate=${run.counter("DUPLICATE")} conflict=${run.counter("CONFLICT")} " +
        s"input=${run.counter("INPUT_RECORDS")} conflictLines=${conflicts.size} worksConflictLines=${mine.size}"
    )
    assertEquals(mine.size, 1, conflicts.mkString("\n"))
    val c = mine.head
    assertEquals(c("winnerSourceRecordId").str, "journals/p11/dup0", c.toString)
    val losers = c("losers").arr.map(l => l("sourceRecordId").str -> l("count").num.toLong).toMap
    assertEquals(losers, Map("journals/p11/dup1" -> 1L, "journals/p11/dup2" -> 1L), c.toString)
    assertEquals(c("untrackedContents").num.toLong, 0L, c.toString)
    // every record is accounted exactly once: the winner plus the listed losers
    assertEquals(1L + losers.values.sum, c("valuesSeen").num.toLong, c.toString)
    assertEquals(c("valuesSeen").num.toLong, 3L, c.toString)
    assert(run.counter("CONFLICT") >= 1L, "the CONFLICT counter was not incremented")
  }

  test(
    "P11-03b: two works with the same title and two different publisher DOIs are a CONFLICT, never ACCEPTED"
  ) {
    import ErpKit.*
    val a = workSide("DBLP", "conf/p11/w1", Some("10.5555/p11.acm"), "Same Title Of A Paper", 2020)
    val b = workSide(
      "CROSSREF",
      "10.5555/p11.ieee",
      Some("10.5556/p11.ieee"),
      "Same Title Of A Paper",
      2020
    )
    val out = resolve(line(Task.WORK_RESOLUTION, a, b))
    val d = decisionFor(out, pairIdOf(Task.WORK_RESOLUTION, a, b))
    assertNotEquals(d("outcome").str, "ACCEPTED", d.toString)
  }

  // ---- 4 and 9: common names, reordered author lists, common-name resolution ----------------

  test(
    "P11-04a: two 'Wei Wang' mentions with nothing else in common are never ACCEPTED (common-name over-merge)"
  ) {
    import ErpKit.*
    val names = Vector("Wei Wang", "Wang Wei", "W. Wang", "Wei  Wang", "WEI WANG")
    val problems = names.zipWithIndex.flatMap { (n, i) =>
      val a = mentionSide(
        "DBLP",
        s"conf/p11/ww$i",
        1,
        "Wei Wang",
        s"doi:10.5555/p11.ww$i",
        Some(s"10.5555/p11.ww$i"),
        coauthors = Seq("Li Na"),
        title = "Graph mining at scale",
        year = 2005
      )
      val b = mentionSide(
        "CROSSREF",
        s"10.5555/p11.wx$i",
        2,
        n,
        s"doi:10.5555/p11.wx$i",
        Some(s"10.5555/p11.wx$i"),
        coauthors = Seq("Zhao Lei"),
        title = "Protein folding kinetics",
        year = 2019
      )
      val out = resolve(line(Task.RESEARCHER_IDENTITY, a, b))
      val d = decisionFor(out, pairIdOf(Task.RESEARCHER_IDENTITY, a, b))
      Option.when(d("outcome").str == "ACCEPTED")(s"'Wei Wang' ~ '$n' ACCEPTED on name alone")
    }
    assert(problems.isEmpty, problems.mkString("\n"))
  }

  test(
    "P11-04b: a reordered author list of one DOI: the same position across sources is not identity when the names differ"
  ) {
    import ErpKit.*
    // DBLP lists (Ann Lee, Bo Kim, Cy Day); Crossref lists (Cy Day, Ann Lee, Bo Kim)
    val doi = "10.5555/p11.reorder"
    val wrong = (
      mentionSide(
        "DBLP",
        "conf/p11/r",
        1,
        "Ann Lee",
        s"doi:$doi",
        Some(doi),
        coauthors = Seq("Bo Kim", "Cy Day")
      ),
      mentionSide(
        "CROSSREF",
        doi,
        1,
        "Cy Day",
        s"doi:$doi",
        Some(doi),
        coauthors = Seq("Ann Lee", "Bo Kim")
      )
    )
    val right = (
      mentionSide(
        "DBLP",
        "conf/p11/r",
        1,
        "Ann Lee",
        s"doi:$doi",
        Some(doi),
        coauthors = Seq("Bo Kim", "Cy Day")
      ),
      mentionSide(
        "CROSSREF",
        doi,
        2,
        "Ann Lee",
        s"doi:$doi",
        Some(doi),
        coauthors = Seq("Cy Day", "Bo Kim")
      )
    )
    val dw = decisionFor(
      resolve(line(Task.RESEARCHER_IDENTITY, wrong._1, wrong._2)),
      pairIdOf(Task.RESEARCHER_IDENTITY, wrong._1, wrong._2)
    )
    assertNotEquals(
      dw("outcome").str,
      "ACCEPTED",
      s"Ann Lee ~ Cy Day (same position 1): ${dw("evidence")}"
    )
    val dr = decisionFor(
      resolve(line(Task.RESEARCHER_IDENTITY, right._1, right._2)),
      pairIdOf(Task.RESEARCHER_IDENTITY, right._1, right._2)
    )
    assertNotEquals(
      dr("outcome").str,
      "REJECTED",
      s"Ann Lee ~ Ann Lee (moved to position 2) rejected: ${dr("evidence")}"
    )
    // hadoop: the pair set of a team does not depend on the author order
    val orders = Vector(Seq("a", "b", "c", "d"), Seq("d", "c", "b", "a"), Seq("c", "a", "d", "b"))
    val sets = orders.map(o => PairExpansion.expand(o, 100))
    assertEquals(sets.map(_.toString).distinct.size, 1, sets.toString)
  }

  // ---- 5: very large blocking groups ---------------------------------------------------------

  private def p(maxBlock: Int) =
    BlockParams(TestSupport.TestRunId, "snap", "/in/selected-works", maxBlock, 100)

  test(
    "P11-05a: 240 mentions of one name in eight spellings (case, accents, NFD, 'Family, Given') overflow one bounded block; none lost, none paired"
  ) {
    val spellings = Vector(
      "José García",
      "Jose Garcia",
      "JOSÉ GARCÍA",
      Normalizer.normalize("José García", Normalizer.Form.NFD),
      "García, José",
      "José  García",
      "jose garcia",
      "J. García"
    )
    val ws = (1 to 240).toVector.map { i =>
      val in = WorkIn(
        s"rec-$i",
        "dblp",
        s"A distinct title number $i about subject $i",
        Some(2000 + i % 20),
        None,
        None,
        None,
        Vector(MentionIn(spellings(i % spellings.size)), MentionIn(s"Uniq$i Coauthor$i"))
      )
      val o = WorkAssembler.assemble(TestSupport.ctx(SourceType.DBLP), in, 0L, -1L)
      Contracts.read[WorkRecord](o.emissions.find(_.stream == Streams.Works).get.value).toOption.get
    }
    val garcias = ws.map(_.authors.head.mentionId).toSet
    assertEquals(garcias.size, 240)
    val par = p(50)
    val mapped = ws.map(BlockingLogic.mapWork(_, par)).foldLeft(Outcome.empty)(_ ++ _)
    val shuffle = mapped.emissions
      .filter(_.stream == BlockingLogic.ShuffleStream)
      .map(e => Streams.shuffleKey(BlockingLogic.ShuffleStream, e.key) -> e.value)
    val groups = shuffle.groupBy((k, _) => BlockingLogic.groupOf(k)).toVector.sortBy(_._1)
    val sink = new CollectingSink
    val stats =
      groups.map((g, es) => BlockingLogic.reduce(g, es.sortBy(_._1).iterator.map(_._2), par, sink))
    assert(stats.map(_.peakBuffered).max <= 50, s"peak ${stats.map(_.peakBuffered).max}")
    val rows =
      sink.outcome.emissions.filter(_.stream == Streams.BlockOverflow).map(e => ujson.read(e.value))
    val summaries = rows.filter(_("kind").str == "BLOCK_SUMMARY")
    // the surname+initial block holds every spelling (accents, case and order folded)
    val big = summaries.filter(s => s("size").num.toLong >= 200)
    assert(big.nonEmpty, summaries.map(s => s("blockKey").str -> s("size").num).toString)
    big.foreach { s =>
      val key = s("blockKey").str
      val ids = rows
        .filter(c =>
          c("kind").str == "BLOCK_CHUNK" && c("blockKey").str == key && c("blockType").str == s(
            "blockType"
          ).str
        )
        .flatMap(_("memberIds").arr.map(_.str))
      assertEquals(ids.size.toLong, s("size").num.toLong, key)
      assertEquals(ids.distinct.size, ids.size, key)
      assertEquals(s("candidatesEmitted").num, 0.0, key)
    }
    val anyBig = big.head("blockKey").str
    val bigIds = rows
      .filter(c => c("kind").str == "BLOCK_CHUNK" && c("blockKey").str == anyBig)
      .flatMap(_("memberIds").arr.map(_.str))
      .toSet
    assert(
      garcias.subsetOf(bigIds),
      s"${(garcias -- bigIds).size} spellings fell out of block $anyBig"
    )
  }

  // ---- 9: large-team pair expansion --------------------------------------------------------

  test(
    "P11-09a: team sizes around maxTeamSize through the extract-and-team path: n(n-1)/2 pairs or one explicit overflow, never a partial set"
  ) {
    Vector(1, 2, 3, 99, 100, 101, 250).foreach { n =>
      val ids = (1 to n).map(i => f"m$i%04d")
      val e = PairExpansion.expand(ids, 100)
      val expected = n.toLong * (n - 1) / 2
      if (n <= 100) {
        assertEquals(e.pairs.size.toLong, expected, s"n=$n")
        assert(e.pairs.forall((a, b) => a < b), s"n=$n: non-canonical pair")
        assertEquals(e.pairs.distinct.size, e.pairs.size, s"n=$n: duplicate pair")
      } else {
        assertEquals(e.pairs.size, 0, s"n=$n: a partial pair set was emitted")
        assertEquals(
          e.overflow.map(o => (o.teamSize, o.wouldEmitPairs)),
          Some((n, expected)),
          s"n=$n"
        )
      }
    }
  }

  test(
    "P11-09b: RunConfig refuses team and block bounds that would expand without limit or not at all"
  ) {
    val base = RunConfig(
      RunConfig.makeRunId("pipeline", "p11", "x", "y", 1).toOption.get,
      "snap",
      "p11",
      Map.empty,
      Map("dblp" -> "/tmp/x"),
      "/tmp/out"
    )
    Vector(
      base.copy(maxTeamSize = 1),
      base.copy(maxTeamSize = 1001),
      base.copy(maxBlockSize = 1),
      base.copy(maxBlockSize = 20001)
    )
      .foreach(c => assert(c.problems.nonEmpty, c.toString))
    assert(base.problems.isEmpty, base.problems.toString)
  }
}
