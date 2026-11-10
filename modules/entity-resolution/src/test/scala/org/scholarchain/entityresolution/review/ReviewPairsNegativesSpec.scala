package org.scholarchain.entityresolution.review

import java.nio.file.Files

import org.scholarchain.core.Hashing

import TestSupport.*

/** P5-WO-B1-NEGATIVES: the rule-version-2 hard-negative candidate rules (`R5`, `W3`, `W4`, `W5`).
  *
  * These rules exist so that a labelled NON_MATCH can exist for BOTH tasks: before them the
  * remaining work-resolution candidates were all DOI-equal and the held-out researcher-identity
  * partition had no non-match candidate at all, so precision was 1.0 by construction.
  *
  * Nothing here labels anything. Every pair stays `UNREVIEWED` with an empty label, and the
  * tool-generated categories stay out of the human sheets.
  */
class ReviewPairsNegativesSpec extends munit.FunSuite {

  // ---- hard constraint 1: the pair ID derivation is pinned -----------------------------------

  test("pairId derivation is pinned (the committed labels join by pairId)") {
    assertEquals(ReviewPair.IdTag, "review-pair/v1")
    // the formula, spelled out: "pair-" + hash32(IdTag, task, refA, refB)
    assertEquals(
      ReviewPair.idOf(Task.RESEARCHER_IDENTITY, "DBLP:a#1", "DBLP:b#2"),
      "pair-" + Hashing.hash32("review-pair/v1", "RESEARCHER_IDENTITY", "DBLP:a#1", "DBLP:b#2")
    )
    // literal pins: a change of tag, task name, field order or ordering convention breaks these
    assertEquals(
      ReviewPair.idOf(Task.RESEARCHER_IDENTITY, "DBLP:a#1", "DBLP:b#2"),
      "pair-c62dbf87ad380ab036f9a8244ad430ae"
    )
    assertEquals(
      ReviewPair.idOf(Task.WORK_RESOLUTION, "DBLP:a", "DBLP:b"),
      "pair-fc6a639329e84455a34dfff2dde74720"
    )
    // the derivation is sensitive to task and to side order (sides are stored in canonical order)
    assertNotEquals(
      ReviewPair.idOf(Task.WORK_RESOLUTION, "DBLP:a", "DBLP:b"),
      ReviewPair.idOf(Task.RESEARCHER_IDENTITY, "DBLP:a", "DBLP:b")
    )
    assertNotEquals(
      ReviewPair.idOf(Task.WORK_RESOLUTION, "DBLP:a", "DBLP:b"),
      ReviewPair.idOf(Task.WORK_RESOLUTION, "DBLP:b", "DBLP:a")
    )
    // and every pair of the frozen rule-1 queue and of the adopted rule-2 queue recomputes from its
    // task and side references
    val rule1 = QueueIO.read(Files.readString(Rule1Frozen)).toOption.get
    assertEquals(rule1.size, 568)
    rule1.foreach(e => assertEquals(e.pairId, ReviewPair.idOf(e.task, e.refA, e.refB)))
    val adopted = QueueIO.read(Files.readString(Adopted)).toOption.get
    assertEquals(adopted.size, 651)
    adopted.foreach(e => assertEquals(e.pairId, ReviewPair.idOf(e.task, e.refA, e.refB)))
  }

  // ---- hard constraint 2: the rule-1 pairs are reproduced exactly -----------------------------

  /** The rule-1 baseline: the frozen copy of the `review-queue-rules/1` queue (568 pairs). Until
    * P5-WO-ADOPT-RULE2 these bytes were the committed queue under `review-queue/`; that directory
    * now holds the adopted rule-2 queue, so the baseline is read from `review-queue-rule1/`.
    */
  private lazy val Rule1Frozen =
    root.resolve("modules/entity-resolution/review-queue-rule1/review-queue.jsonl")

  /** The adopted `review-queue-rules/2` queue (651 pairs) under `review-queue/`. */
  private lazy val Adopted =
    root.resolve("modules/entity-resolution/review-queue/review-queue.jsonl")

  private lazy val out = samples
  private lazy val main = out.pairs.filterNot(_.synthetic)

  private def byId(text: String): Map[String, ujson.Obj] =
    text.linesIterator
      .filter(_.trim.nonEmpty)
      .map(l => ujson.read(l).obj)
      .map(o => o("pairId").str -> ujson.Obj.from(o.toSeq))
      .toMap

  test("every rule-1 pair is still generated, with the same fields (only the rules may grow)") {
    val before = byId(Files.readString(Rule1Frozen))
    val after = byId(out.files("review-queue.jsonl"))
    assertEquals(before.size, 568)
    // the adopted committed queue is the builder output the comparison runs against
    assertEquals(byId(Files.readString(Adopted)), after)
    before.foreach { case (id, oldLine) =>
      val newLine = after.getOrElse(id, fail(s"rule-1 pair $id disappeared"))
      // the rule version is the one field that MUST change (version 1 -> version 2)
      assertEquals(oldLine("ruleVersion").str, "review-queue-rules/1")
      assertEquals(newLine("ruleVersion").str, "review-queue-rules/2")
      // the generation rules may only grow (a new rule that hits an existing pair merges)
      val oldRules = oldLine("generationRules").arr.map(_.str).toSet
      val newRules = newLine("generationRules").arr.map(_.str).toSet
      assert(oldRules.subsetOf(newRules), s"$id lost a generation rule")
      assertEquals(newRules, oldRules, s"$id gained a rule; re-check the merge")
      // every other field, including features, categories, evidence, sides and group keys, is
      // byte-identical
      val skip = Set("ruleVersion", "generationRules")
      assertEquals(oldLine.value.keySet.toSet, newLine.value.keySet.toSet, id)
      oldLine.value.keys.filterNot(skip.contains).foreach { k =>
        assertEquals(ujson.write(newLine(k)), ujson.write(oldLine(k)), s"$id field $k changed")
      }
    }
  }

  test("the new rules only ADD pairs: the rule-1 pair set is a subset of the new one") {
    val before = byId(Files.readString(Rule1Frozen)).keySet
    val after = main.map(_.pairId).toSet
    assert(before.subsetOf(after))
    assertEquals(after.size - before.size, 83)
    assertEquals(main.size, 651)
    assertEquals(main.map(_.pairId).distinct.size, main.size)
    assert(main.forall(p => p.pairId == ReviewPair.idOf(p.task, p.a.ref, p.b.ref)))
  }

  // ---- measured yield of each new rule on the committed samples ------------------------------

  test("each new rule fires on the committed samples, with the measured counts") {
    def ps(rule: String) = main.filter(_.rules.contains(rule))
    def ri(rule: String) = ps(rule).count(_.task == Task.RESEARCHER_IDENTITY)
    def wr(rule: String) = ps(rule).count(_.task == Task.WORK_RESOLUTION)
    // MEASURED 2026-11-10 on the committed samples (review-queue-rules/2), 83 new pairs:
    //   R5 identity hard negatives  59 (RESEARCHER_IDENTITY)
    //   W3 title band [0.2, 0.5)     9 (WORK_RESOLUTION)
    //   W4 same venue and year      14 (WORK_RESOLUTION)
    //   W5 shared authors            1 (WORK_RESOLUTION)
    assertEquals(ri("R5_CROSS_WORK_SURNAME_DIFFERENT_GIVEN"), 59)
    assertEquals(wr("R5_CROSS_WORK_SURNAME_DIFFERENT_GIVEN"), 0)
    assertEquals(wr("W3_TITLE_BAND_BELOW_THRESHOLD"), 9)
    assertEquals(wr("W4_SAME_VENUE_YEAR_PARTIAL_TITLE"), 14)
    assertEquals(wr("W5_SHARED_AUTHORS_DIFFERENT_TITLE"), 1)
    assertEquals(ri("W3_TITLE_BAND_BELOW_THRESHOLD"), 0)
    // the work rules do not overlap each other on these samples: 24 distinct new work pairs
    val newWork = main
      .filter(p =>
        p.task == Task.WORK_RESOLUTION && p.rules.exists(
          Set(
            "W3_TITLE_BAND_BELOW_THRESHOLD",
            "W4_SAME_VENUE_YEAR_PARTIAL_TITLE",
            "W5_SHARED_AUTHORS_DIFFERENT_TITLE"
          ).contains
        )
      )
    assertEquals(newWork.size, 24)
    // the gating fact for this route: the WORK task now has non-match CANDIDATES (the label is the
    // human's; these are the pairs where a NON_MATCH can be given at all)
    assert(newWork.forall(_.categories.contains("HARD_NEGATIVE")))
    assertEquals(
      main.count(p =>
        p.task == Task.RESEARCHER_IDENTITY && p.rules
          .contains("R5_CROSS_WORK_SURNAME_DIFFERENT_GIVEN")
      ),
      59
    )
    // the rule-1 rules keep their exact yield
    assertEquals(ri("R1_SAME_WORK_SAME_POSITION"), 406)
    assertEquals(ri("R1B_SAME_WORK_NAME_AT_OTHER_POSITION"), 8)
    assertEquals(ri("R2_CROSS_WORK_SURNAME_BLOCK"), 42)
    assertEquals(ri("R3_CROSS_WORK_SAME_ORCID"), 1)
    assertEquals(ri("R4_CROSS_WORK_SAME_OPENALEX_AUTHOR_ID"), 2)
    assertEquals(wr("W1_DOI_EXACT"), 104)
    assertEquals(wr("W2_TITLE_YEAR_SIMILAR"), 7)
    assertEquals(main.count(_.task == Task.RESEARCHER_IDENTITY), 516)
    assertEquals(main.count(_.task == Task.WORK_RESOLUTION), 135)
  }

  test("every R5 pair really is a cross-work, same-surname, incompatible-given-name pair") {
    val r5 = main.filter(_.rules.contains("R5_CROSS_WORK_SURNAME_DIFFERENT_GIVEN"))
    assert(r5.nonEmpty)
    r5.foreach { p =>
      assertEquals(p.features("nameRelation").str, "DIFFERENT")
      assertEquals(p.features("sameWork").bool, false)
      assertNotEquals(p.features("orcidRelation").str, "EQUAL")
      assertNotEquals(p.features("sourceAuthorIdRelation").str, "EQUAL")
      assert(p.categories.contains("HARD_NEGATIVE"))
      assert(p.categories.contains("GIVEN_NAMES_INCOMPATIBLE"))
      // a DBLP homonym suffix ("Younghan Lee 0001") is a DBLP claim, not a name token
      def parsed(s: Side) =
        NameKey.parse(s.json("rawName").str, dblp = s.json("source").str == "DBLP")
      val an = parsed(p.a)
      val bn = parsed(p.b)
      assertEquals(an.surname, bn.surname)
      assert(an.givenNames.nonEmpty && bn.givenNames.nonEmpty)
      // the corroborating context is really there
      val sameVenue = (for {
        x <- p.a.json("work").obj.get("venue").flatMap(_.strOpt)
        y <- p.b.json("work").obj.get("venue").flatMap(_.strOpt)
      } yield TextNorm.tokens(x) == TextNorm.tokens(y)).contains(true)
      val yd = for {
        x <- p.a.json("work").obj.get("year").flatMap(_.numOpt)
        y <- p.b.json("work").obj.get("year").flatMap(_.numOpt)
      } yield math.abs(x - y)
      assert(
        sameVenue || yd.exists(_ <= PairBuilder.HardNegativeMaxYearDelta),
        s"${p.pairId} has no corroborating context"
      )
    }
  }

  test("every new work pair is below the positive-candidate title threshold") {
    main
      .filter(p =>
        p.task == Task.WORK_RESOLUTION && p.rules.exists(
          Set(
            "W3_TITLE_BAND_BELOW_THRESHOLD",
            "W4_SAME_VENUE_YEAR_PARTIAL_TITLE",
            "W5_SHARED_AUTHORS_DIFFERENT_TITLE"
          ).contains
        )
      )
      .foreach { p =>
        assert(p.features("titleJaccard").num < PairBuilder.SimilarTitleMin, p.pairId)
        assert(!p.rules.contains("W2_TITLE_YEAR_SIMILAR"), p.pairId)
        if (p.rules.contains("W3_TITLE_BAND_BELOW_THRESHOLD"))
          assert(p.features("titleJaccard").num >= PairBuilder.HardNegativeTitleMin, p.pairId)
      }
  }

  // ---- fixtures: each new rule, and what it must keep out ------------------------------------

  private val venue = "Design Automation Conference"

  private def w(
      id: String,
      doi: String,
      title: String,
      year: Int,
      authors: Vector[AuthorEntry],
      v: Option[String] = Some(venue),
      source: SourceKind = SourceKind.DBLP
  ): SourceWork =
    work(source, id, Some(doi), title, Some(year), authors).copy(venue = v)

  private def riPairs(ws: Vector[SourceWork]) =
    PairBuilder.build(ws, withSuggestions = false).filter(_.task == Task.RESEARCHER_IDENTITY)

  private def wrPairs(ws: Vector[SourceWork]) =
    PairBuilder.build(ws, withSuggestions = false).filter(_.task == Task.WORK_RESOLUTION)

  test("R5 fires on a same-surname, different-given-name pair with corroborating context") {
    val a = w("k1", "10.1/a", "Timing closure for accelerators", 2020, Vector(author(1, "Yu Chen")))
    val b = w("k2", "10.1/b", "Memory scheduling policies", 2022, Vector(author(1, "Wei Chen")))
    val p = riPairs(Vector(a, b))
    assertEquals(p.size, 1)
    assertEquals(p.head.rules, Vector("R5_CROSS_WORK_SURNAME_DIFFERENT_GIVEN"))
    assert(p.head.categories.contains("HARD_NEGATIVE"))
    assert(p.head.evidence.exists(_.contains("Candidate hard negative")))
    // the queue line is a question, never a label
    val line = ujson.read(QueueIO.render(p).trim).obj
    assertEquals(line("state").str, "UNREVIEWED")
    assertEquals(line("label").str, "")
    assertEquals(line("adjudicationStatus").str, "")
    assertEquals(line("ruleVersion").str, "review-queue-rules/2")
  }

  test(
    "R5 keeps shared-identifier pairs out: a shared ORCID or OpenAlex author id is a match case"
  ) {
    val orcid = Some("0000-0002-1825-0097")
    val a = w("k1", "10.1/a", "Timing closure", 2020, Vector(author(1, "Yu Chen", orcid)))
    val b = w("k2", "10.1/b", "Memory scheduling", 2022, Vector(author(1, "Wei Chen", orcid)))
    val shared = riPairs(Vector(a, b))
    assertEquals(shared.size, 1)
    assert(
      !shared.head.rules.contains("R5_CROSS_WORK_SURNAME_DIFFERENT_GIVEN"),
      shared.head.rules.toString
    )
    assertEquals(
      shared.head.rules,
      Vector("R2_CROSS_WORK_SURNAME_BLOCK", "R3_CROSS_WORK_SAME_ORCID")
    )
    // the same, with a shared OpenAlex author id instead of an ORCID
    def oa(id: String, name: String, authorId: String) =
      w(
        id,
        "10.1/" + id,
        "Title " + id,
        2020,
        Vector(
          AuthorEntry(
            1,
            name,
            NameKey.parse(name, dblp = false),
            None,
            None,
            Some(authorId),
            Vector.empty
          )
        ),
        source = SourceKind.OPENALEX
      )
    val sharedOa =
      riPairs(Vector(oa("W1", "Yu Chen", "A5000001"), oa("W2", "Wei Chen", "A5000001")))
    assertEquals(sharedOa.size, 1)
    assert(!sharedOa.head.rules.contains("R5_CROSS_WORK_SURNAME_DIFFERENT_GIVEN"))
    assertEquals(sharedOa.head.rules, Vector("R4_CROSS_WORK_SAME_OPENALEX_AUTHOR_ID"))
  }

  test("R5 needs corroborating context and given names on both sides") {
    // no shared venue, years 20 apart: not tempting, so not proposed
    val a = w("k1", "10.1/a", "Timing closure", 1998, Vector(author(1, "Yu Chen")), Some("DAC"))
    val b =
      w("k2", "10.1/b", "Memory scheduling", 2022, Vector(author(1, "Wei Chen")), Some("ICCAD"))
    assertEquals(riPairs(Vector(a, b)), Vector.empty[ReviewPair])
    // a surname-only mention has no incompatible given name: it is an ambiguity, not a negative
    val c = w("k3", "10.1/c", "Memory scheduling", 2021, Vector(author(1, "Chen")))
    assertEquals(riPairs(Vector(a, c)), Vector.empty[ReviewPair])
    // the same pair becomes a candidate once a year inside the window corroborates it
    val near =
      w("k4", "10.1/d", "Memory scheduling", 2000, Vector(author(1, "Wei Chen")), Some("ICCAD"))
    assertEquals(
      riPairs(Vector(a, near)).map(_.rules),
      Vector(Vector("R5_CROSS_WORK_SURNAME_DIFFERENT_GIVEN"))
    )
  }

  test("W3 fires inside the title band and nowhere else") {
    val a = w("k1", "10.1/a", "alpha beta gamma delta", 2020, Vector.empty, None)
    val b = w("k2", "10.1/b", "alpha beta epsilon zeta theta iota", 2001, Vector.empty, None)
    val inBand = wrPairs(Vector(a, b))
    assertEquals(inBand.size, 1)
    assertEquals(inBand.head.rules, Vector("W3_TITLE_BAND_BELOW_THRESHOLD"))
    assertEquals(inBand.head.features("titleJaccard").num, 0.25)
    assert(inBand.head.categories.contains("HARD_NEGATIVE"))
    // below the floor: one shared generic token is trivially distinct, so nothing is proposed
    val low = w("k3", "10.1/c", "alpha mu nu xi omicron pi rho", 2001, Vector.empty, None)
    assertEquals(wrPairs(Vector(a, low)), Vector.empty[ReviewPair])
    // at or above SimilarTitleMin the pair is W2, not W3
    val high = w("k4", "10.1/d", "alpha beta gamma theta", 2001, Vector.empty, None)
    assertEquals(wrPairs(Vector(a, high)).map(_.rules), Vector(Vector("W2_TITLE_YEAR_SIMILAR")))
  }

  test("W4 fires on the same venue and year with partial title overlap only") {
    val a = w("k1", "10.1/a", "alpha beta gamma delta epsilon zeta", 2024, Vector.empty)
    val b = w("k2", "10.1/b", "alpha eta theta iota kappa lambda", 2024, Vector.empty)
    val p = wrPairs(Vector(a, b))
    assertEquals(p.size, 1)
    assertEquals(p.head.rules, Vector("W4_SAME_VENUE_YEAR_PARTIAL_TITLE"))
    assert(p.head.features("titleJaccard").num < PairBuilder.HardNegativeTitleMin)
    // a different year, or no title overlap at all, proposes nothing
    assertEquals(wrPairs(Vector(a, b.copy(year = Some(2023)))), Vector.empty[ReviewPair])
    assertEquals(
      wrPairs(Vector(a, b.copy(title = "mu nu xi omicron pi rho"))),
      Vector.empty[ReviewPair]
    )
    // a different venue proposes nothing either
    assertEquals(wrPairs(Vector(a, b.copy(venue = Some("ICCAD")))), Vector.empty[ReviewPair])
  }

  test("W5 fires on the same author set with unrelated titles") {
    val team = Vector(author(1, "Ana Silva"), author(2, "Bo Yang"))
    val a = w("k1", "10.1/a", "alpha beta gamma", 2020, team, None)
    val b = w("k2", "10.1/b", "delta epsilon zeta", 2021, team, None)
    val p = wrPairs(Vector(a, b))
    assertEquals(p.size, 1)
    assertEquals(p.head.rules, Vector("W5_SHARED_AUTHORS_DIFFERENT_TITLE"))
    assert(p.head.categories.contains("SAME_AUTHORS_DIFFERENT_TITLE"))
    assert(p.head.evidence.exists(_.contains("Shared folded author names (2)")))
    // one shared author is not a team: below SharedAuthorMin nothing is proposed
    val one = b.copy(
      recordId = "k3",
      doi = Some("10.1/c"),
      doiRaw = Some("10.1/c"),
      authors = Vector(author(1, "Ana Silva"))
    )
    assertEquals(wrPairs(Vector(a, one)), Vector.empty[ReviewPair])
  }

  // ---- determinism, ordering, and no leakage into human sheets -------------------------------

  test("generation stays deterministic and input-order independent with the new rules") {
    val a = w("k1", "10.1/a", "alpha beta gamma delta", 2020, Vector(author(1, "Yu Chen")))
    val b =
      w("k2", "10.1/b", "alpha beta epsilon zeta theta iota", 2021, Vector(author(1, "Wei Chen")))
    val c = w("k3", "10.1/c", "alpha eta iota kappa lambda mu", 2021, Vector(author(1, "Ana Chen")))
    val x = PairBuilder.build(Vector(a, b, c), false)
    val y = PairBuilder.build(Vector(c, a, b), false)
    assertEquals(x.map(_.pairId), y.map(_.pairId))
    assertEquals(x.map(_.rules), y.map(_.rules))
    assertEquals(
      x.map(p => (p.task.ordinal, p.pairId)).sorted,
      x.map(p => (p.task.ordinal, p.pairId))
    )
    // two builds of the committed samples give identical bytes
    val again = QueueBuilder.run(root, withSuggestions = false).toOption.get
    assertEquals(again.files, out.files)
    assertEquals(ujson.write(again.manifest), ujson.write(out.manifest))
  }

  test("the new pairs are UNREVIEWED, unlabelled, and carry no suggestion by default") {
    val before = byId(Files.readString(Rule1Frozen)).keySet
    val lines = out
      .files("review-queue.jsonl")
      .linesIterator
      .map(l => ujson.read(l).obj)
      .filterNot(o => before.contains(o("pairId").str))
      .toVector
    assertEquals(lines.size, 83)
    lines.foreach { o =>
      assertEquals(o("state").str, "UNREVIEWED")
      Seq("label", "reviewer", "reviewedAt", "adjudicationStatus").foreach(f =>
        assertEquals(o(f).str, "")
      )
      assertEquals(o("agentSuggestionUnreviewed"), ujson.Null: ujson.Value)
      assertEquals(o("ruleVersion").str, "review-queue-rules/2")
      assertEquals(o("categoriesStatus").str, QueueIO.CategoriesStatus)
    }
  }

  test("no category and no suggestion reaches the human sheets") {
    val sheet = Csv.parse(out.files("review-sheet.csv")).toOption.get
    assertEquals(sheet.head, Vector("pairId", "task", "sideA", "sideB", "evidence"))
    assertEquals(sheet.tail.size, main.size)
    val cats = (PairBuilder.RequiredCategories ++ main.flatMap(_.categories)).distinct
    sheet.tail.foreach { row =>
      cats.foreach(c => assert(!row.exists(_.contains(c)), s"category $c leaked into the sheet"))
      Seq("LIKELY_MATCH", "LIKELY_NON_MATCH", "NO_SUGGESTION", "agentSuggestion").foreach(s =>
        assert(!row.exists(_.contains(s)), s"suggestion $s leaked into the sheet")
      )
    }
    // the label template still carries pair ids only
    val rows = Csv.parse(out.files("labels-template.csv")).toOption.get
    assertEquals(rows.head, LabelFile.Header)
    assert(rows.tail.forall(r => r.tail.forall(_.isEmpty)))
    assertEquals(rows.tail.size, main.size)
  }

  test("the bumped rule version is reported by the builder and the manifest") {
    assertEquals(PairBuilder.RuleVersion, "review-queue-rules/2")
    assertEquals(out.manifest("pairRuleVersion").str, "review-queue-rules/2")
  }
}
