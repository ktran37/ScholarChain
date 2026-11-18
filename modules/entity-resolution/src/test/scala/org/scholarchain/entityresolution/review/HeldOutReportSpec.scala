package org.scholarchain.entityresolution.review

import org.scholarchain.core.MatchOutcome

/** P13B-A1 D4: the held-out report format, on hand-made TEST-ONLY rows only. */
class HeldOutReportSpec extends munit.FunSuite {
  import HeldOutReport.*
  import MatchOutcome.*

  private def close(a: Double, b: Double) = assert(math.abs(a - b) < 1e-6, s"$a vs $b")

  test("Wilson 95 % intervals equal hand-computed values (z = 1.959963984540054)") {
    // hand computation: p = k/n; centre = (p + z^2/2n)/(1 + z^2/n);
    // half = z/(1 + z^2/n) * sqrt(p(1-p)/n + z^2/4n^2)
    val cases = Vector(
      (8, 10, 0.490162, 0.943318),
      (0, 10, 0.0, 0.277533),
      (10, 10, 0.722467, 1.0),
      (1, 2, 0.094531, 0.905469),
      (45, 50, 0.786398, 0.956524)
    )
    cases.foreach { (k, n, lo, hi) =>
      val i = wilson(k, n).get
      close(BigDecimal(i.lower).setScale(6, BigDecimal.RoundingMode.HALF_EVEN).toDouble, lo)
      close(BigDecimal(i.upper).setScale(6, BigDecimal.RoundingMode.HALF_EVEN).toDouble, hi)
    }
    assertEquals(wilson(0, 0), None)
    assertEquals(wilson(3, 2), None)
    assertEquals(Z, 1.959963984540054)
  }

  private def r(
      id: String,
      gold: LabelValue,
      out: Option[MatchOutcome],
      split: Split = Split.HELD_OUT,
      task: Task = Task.RESEARCHER_IDENTITY,
      leakFree: Boolean = true,
      disputed: Boolean = false
  ) = Row(id, task, split, gold, out, leakFree, disputed)

  import LabelValue.*

  /** TEST-ONLY rows: 8 TP, 2 FP, 5 TN, 1 FN, 1 UNRESOLVED match, 1 no-decision match, 1 UNSURE, 1
    * DISPUTED; 6 of the TP and 1 FP are leak-free.
    */
  private val rows: Vector[Row] =
    (1 to 8).map(i => r(s"tp$i", MATCH, Some(ACCEPTED), leakFree = i <= 6)).toVector ++
      Vector(
        r("fp1", NON_MATCH, Some(ACCEPTED)),
        r("fp2", NON_MATCH, Some(ACCEPTED), leakFree = false),
        r("fn1", MATCH, Some(REJECTED), leakFree = false),
        r("un1", MATCH, Some(UNRESOLVED), leakFree = false),
        r("nd1", MATCH, None, leakFree = false),
        r("us1", UNSURE, Some(ACCEPTED)),
        r("dp1", MATCH, Some(REJECTED), disputed = true)
      ) ++ (1 to 5).map(i => r(s"tn$i", NON_MATCH, Some(REJECTED), leakFree = false)) ++
      Vector(
        r("cal1", MATCH, Some(ACCEPTED), split = Split.CALIBRATION),
        r("w1", MATCH, Some(ACCEPTED), task = Task.WORK_RESOLUTION)
      )

  test("a cell: confusion with numerators and denominators, exclusions counted, not scored") {
    val c = cell(rows.filter(x => x.split == Split.HELD_OUT && x.task == Task.RESEARCHER_IDENTITY))
    val k = c("confusion")
    assertEquals((k("tp").num, k("fp").num, k("tn").num, k("fn").num), (8.0, 2.0, 5.0, 1.0))
    assertEquals(k("unresolvedMatch").num, 1.0)
    assertEquals(c("precision")("numerator").num, 8.0)
    assertEquals(c("precision")("denominator").num, 10.0)
    close(c("precision")("value").num, 0.8)
    close(c("precision")("wilson95")("lower").num, 0.490162)
    close(c("precision")("wilson95")("upper").num, 0.943318)
    // recall: tp / labelled MATCH with a decision (8 TP + 1 FN + 1 UNRESOLVED)
    assertEquals(c("recall")("denominator").num, 10.0)
    assertEquals(c("recallEndToEnd")("denominator").num, 11.0)
    close(c("f1")("value").num, 0.8)
    assert(c("f1")("wilson95").isNull)
    assertEquals(c("unsureExcluded").num, 1.0)
    assertEquals(c("disputedExcluded").num, 1.0)
    assertEquals(c("noDecision")("MATCH").num, 1.0)
    assertEquals(c("decisivePairs").num, 18.0)
  }

  test("an empty cell has null ratios, never 0") {
    val c = cell(Vector.empty)
    assert(c("precision")("value").isNull)
    assert(c("precision")("wilson95").isNull)
    assert(c("f1")("value").isNull)
  }

  private val inputs =
    ujson.Obj("splitVersion" -> "entity-work-grouped-split/7", "note" -> "TEST-ONLY")

  test(
    "report: partitions apart, leak-free cells, limitations with the actual n, /6 history line"
  ) {
    val rep = build(rows, None, inputs)
    assertEquals(rep("results")("CALIBRATION")("RESEARCHER_IDENTITY")("confusion")("tp").num, 1.0)
    assertEquals(rep("results")("HELD_OUT")("WORK_RESOLUTION")("confusion")("tp").num, 1.0)
    val lf = rep("leakFreeHeldOut")("RESEARCHER_IDENTITY")
    assertEquals(lf("confusion")("tp").num, 6.0)
    assertEquals(lf("confusion")("fp").num, 1.0)
    val lim = rep("limitations").str
    assert(lim.contains("RESEARCHER_IDENTITY n = 18 (11 MATCH, 7 NON_MATCH)"), lim)
    assert(lim.contains("WORK_RESOLUTION n = 1 (1 MATCH, 0 NON_MATCH)"), lim)
    assert(
      lim.contains("Leak-free HELD_OUT subset: RESEARCHER_IDENTITY n = 7 (6 MATCH, 1 NON_MATCH)"),
      lim
    )
    assert(lim.contains("RESEARCHER_IDENTITY precision 10, recall 10"), lim)
    // smallest positive HELD_OUT denominator is 1 (WORK_RESOLUTION), so one pair moves 100 points
    assert(lim.contains("up to 100.0 percentage points"), lim)
    assert(rep("historicalNote").str.contains("entity-work-grouped-split/6"))
    assert(rep("historicalNote").str.contains("23 HELD_OUT pairs"))
    assert(rep("beforeAndAfterCorrections").isNull)
    assertEquals(rep("wilson")("z").num, Z)
  }

  test("report: before and after corrections lists the changed pairs and both result sets") {
    val after = rows.map(x => if (x.pairId == "fp1") x.copy(gold = MATCH) else x)
    val rep = build(after, Some(rows), inputs)
    val ba = rep("beforeAndAfterCorrections")
    assertEquals(ba("correctionsApplied").num, 1.0)
    assertEquals(ba("changedPairs").arr.head("pairId").str, "fp1")
    assertEquals(
      ba("before")("results")("HELD_OUT")("RESEARCHER_IDENTITY")("confusion")("fp").num,
      2.0
    )
    assertEquals(
      ba("after")("results")("HELD_OUT")("RESEARCHER_IDENTITY")("confusion")("fp").num,
      1.0
    )
    assertEquals(rep("results"), ba("after")("results"))
  }

  test("review finding 6: the smallest denominator includes the leak-free cells") {
    // HELD_OUT identity: precision 10, recall 10; only one work pair would give 1, so leave work
    // out; the leak-free identity cell has precision 7 and recall 6, so the step is 100 / 6
    val id = rows.filter(_.task == Task.RESEARCHER_IDENTITY)
    val lim = limitations(id)
    assert(
      lim.contains("Leak-free HELD_OUT denominators: RESEARCHER_IDENTITY precision 7, recall 6"),
      lim
    )
    assert(lim.contains("up to 16.7 percentage points"), lim)
    assert(
      lim.contains("the smallest denominator is 6, leak-free HELD_OUT RESEARCHER_IDENTITY recall"),
      lim
    )
    // without the leak-free cells the smallest would have been 10 (10.0 points)
    assert(!lim.contains("up to 10.0 percentage points"), lim)
  }

  test("review finding 6: clustering caveat and a reviewer statement derived from the labels") {
    val one =
      rows.map(_.copy(reviewer = Some("TEST-ONLY A"), adjudicationStatus = Some("SINGLE_REVIEWER")))
    val l1 = limitations(one)
    assert(l1.contains("labelled by one reviewer"), l1)
    assert(l1.contains(s"SINGLE_REVIEWER ${one.size}; no label was reviewed a second time"), l1)
    assert(l1.contains("clustered"), l1)
    assert(l1.contains("Wilson intervals assume independent trials"), l1)
    assert(l1.contains("optimistic"), l1)
    assert(!l1.contains("TEST-ONLY A"), "no reviewer name is printed")
    val two = one.zipWithIndex.map((x, i) =>
      if (i % 2 == 0) x
      else x.copy(reviewer = Some("TEST-ONLY B"), adjudicationStatus = Some("ADJUDICATED"))
    )
    val l2 = limitations(two)
    assert(l2.contains("labelled by 2 distinct reviewers"), l2)
    assert(l2.contains("ADJUDICATED"), l2)
    assert(!l2.contains("no label was reviewed a second time"), l2)
    // rows that carry no reviewer say so instead of claiming one reviewer
    val l3 = limitations(rows)
    assert(l3.contains("reviewers that these rows do not record"), l3)
    assert(l3.contains("adjudication status not recorded"), l3)
    assert(!l3.contains("by one reviewer"), l3)
  }

  test(
    "P13B-A3c (review round 4 finding 4): ambiguous joins are counted apart from noDecision, never scored, and listed for HELD_OUT"
  ) {
    val amb = rows ++ Vector(
      r("am1", MATCH, None).copy(ambiguousJoin = Some(MultipleDecisions)),
      r("am2", NON_MATCH, None).copy(ambiguousJoin = Some(WrongTaskDecision)),
      r("amc", MATCH, None, split = Split.CALIBRATION).copy(ambiguousJoin = Some(MultipleDecisions))
    )
    val c = cell(amb.filter(x => x.split == Split.HELD_OUT && x.task == Task.RESEARCHER_IDENTITY))
    // noDecision unchanged (only nd1); the two ambiguous pairs are under ambiguousJoin
    assertEquals(c("noDecision")("MATCH").num, 1.0)
    assertEquals(c("noDecision")("NON_MATCH").num, 0.0)
    assertEquals(c("ambiguousJoin")("MATCH").num, 1.0)
    assertEquals(c("ambiguousJoin")("NON_MATCH").num, 1.0)
    assertEquals(c("ambiguousJoin")(MultipleDecisions).num, 1.0)
    assertEquals(c("ambiguousJoin")(WrongTaskDecision).num, 1.0)
    // never scored: the confusion is the same as without them; end-to-end recall counts the
    // ambiguous MATCH as a miss (11 + 1)
    // 17 scored pairs (8 TP, 2 FP, 5 TN, 1 FN, 1 UNRESOLVED), with or without the ambiguous ones
    assertEquals(c("pairsWithDecision").num, 17.0)
    assertEquals(
      cell(rows.filter(x => x.split == Split.HELD_OUT && x.task == Task.RESEARCHER_IDENTITY))(
        "pairsWithDecision"
      ).num,
      17.0
    )
    assertEquals(c("recall")("denominator").num, 10.0)
    assertEquals(c("recallEndToEnd")("denominator").num, 12.0)
    assertEquals(c("decisivePairs").num, 20.0)
    val rep = build(amb, None, inputs)
    assertEquals(rep("tool").str, "er-held-out-report/2")
    assertEquals(rep("reportSchemaVersion").str, "held-out-report-v2")
    val aj = rep("ambiguousJoins")
    assertEquals(aj("HELD_OUT")("RESEARCHER_IDENTITY")("total").num, 2.0)
    assertEquals(aj("CALIBRATION")("RESEARCHER_IDENTITY")("total").num, 1.0)
    assertEquals(
      aj("heldOutPairs").arr.map(x => (x("pairId").str, x("kind").str)).toVector,
      Vector("am1" -> MultipleDecisions, "am2" -> WrongTaskDecision)
    )
    // a CALIBRATION ambiguous join is counted, never listed
    assert(!ujson.write(aj("heldOutPairs")).contains("amc"))
    val md = markdown(rep)
    assert(md.contains("## Ambiguous joins"), md)
    assert(
      md.contains("- HELD_OUT RESEARCHER_IDENTITY: 2 (multipleDecisions 1, wrongTaskDecision 1)"),
      md
    )
    assert(md.contains("| Ambiguous join |"), md)
    assert(!md.contains("amc"), md)
  }

  test("markdown: every section and the hand-checked numbers") {
    val md = markdown(build(rows, Some(rows), inputs))
    for (
      h <- Seq(
        "## Results",
        "## Before and after label corrections",
        "## Limitations",
        "## History"
      )
    )
      assert(md.contains(h), h)
    assert(md.contains("0.8000 (8/10; 95 % CI [0.4902, 0.9433])"), md)
    assert(md.contains("| HELD_OUT leak-free RESEARCHER_IDENTITY |"), md)
  }
}
