package org.scholarchain.entityresolution

import org.scholarchain.core.{MatchOutcome, ResolutionPath, ResolutionTask}
import org.scholarchain.entityresolution.eval.*

class MetricsSpec extends munit.FunSuite {
  import MatchOutcome.*
  import ResolutionPath.*

  private val R = ResolutionTask.RESEARCHER_IDENTITY
  private val W = ResolutionTask.WORK

  private def p(
      id: String,
      o: MatchOutcome,
      path: ResolutionPath = PROBABILISTIC,
      t: ResolutionTask = R
  ) =
    EvalPrediction(id, t, path, o)

  test("confusion counts, precision, recall and F1 with abstention counted as a miss") {
    val gold = Map("1" -> true, "2" -> true, "3" -> false, "4" -> false, "5" -> true, "6" -> false)
    val preds = Vector(
      p("1", ACCEPTED),
      p("2", REJECTED),
      p("3", ACCEPTED),
      p("4", REJECTED),
      p("5", UNRESOLVED),
      p("6", CONFLICT)
    )
    val m = Metrics.evaluate(preds, gold, R)
    val c = m.overall.confusion
    assertEquals((c.tp, c.fp, c.tn, c.fn), (1, 1, 1, 1))
    assertEquals(
      (c.unresolvedMatch, c.unresolvedNonMatch, c.conflictMatch, c.conflictNonMatch),
      (1, 0, 0, 1)
    )
    assertEqualsDouble(m.overall.precision.get, 0.5, 1e-9)
    // recall denominator: all gold positives (3), abstention is a miss
    assertEqualsDouble(m.overall.recall.get, 1.0 / 3.0, 1e-9)
    // recall among decided: tp / (tp + fn)
    assertEqualsDouble(m.overall.recallAmongDecided.get, 0.5, 1e-9)
    assertEqualsDouble(m.overall.f1.get, 2 * 0.5 * (1.0 / 3.0) / (0.5 + 1.0 / 3.0), 1e-9)
    assertEqualsDouble(m.overall.coverage.get, 4.0 / 6.0, 1e-9)
    assertEqualsDouble(m.overall.unresolvedRate.get, 1.0 / 6.0, 1e-9)
    assertEqualsDouble(m.overall.conflictRate.get, 1.0 / 6.0, 1e-9)
  }

  test("empty strata are undefined (None), not zero") {
    val m = Metrics.evaluate(Vector.empty, Map("1" -> true), R)
    assertEquals(m.overall.precision, None)
    assertEquals(m.overall.coverage, None)
    assertEquals(m.byPath(LLM_ADJUDICATED).precision, None)
    val none = Metrics.evaluate(Vector(p("1", ACCEPTED)), Map.empty, R)
    assertEquals(none.unlabelledPredictions, 1)
    assertEquals(none.overall.precision, None)
  }

  test("results are separate per task and per path; the other task's predictions are ignored") {
    val gold = Map("a" -> true, "b" -> false, "c" -> true)
    val preds = Vector(
      p("a", ACCEPTED, EXACT_IDENTIFIER),
      p("b", ACCEPTED, DETERMINISTIC_BIBLIOGRAPHIC),
      p("c", ACCEPTED, PROBABILISTIC, W)
    )
    val m = Metrics.evaluate(preds, gold, R)
    assertEquals(m.byPath(EXACT_IDENTIFIER).confusion.tp, 1)
    assertEquals(m.byPath(DETERMINISTIC_BIBLIOGRAPHIC).confusion.fp, 1)
    assertEquals(m.byPath(PROBABILISTIC).confusion.total, 0)
    assertEquals(m.overall.confusion.total, 2)
    assertEquals(Metrics.evaluate(preds, gold, W).overall.confusion.tp, 1)
  }

  test("errors are listed with their true count; nothing is invented when there are fewer") {
    val gold = Map("1" -> true, "2" -> false, "3" -> true)
    val preds = Vector(p("1", REJECTED), p("2", ACCEPTED), p("3", ACCEPTED))
    val m = Metrics.evaluate(preds, gold, R)
    assertEquals(m.falseNegatives.map(_.pairId), Vector("1"))
    assertEquals(m.falsePositives.map(_.pairId), Vector("2"))
    assertEquals((m.falseNegativeCount, m.falsePositiveCount), (1, 1))
  }

  test("threshold sensitivity re-scores PROBABILISTIC predictions only, on the supplied labels") {
    val gold = Map("1" -> true, "2" -> false, "3" -> true, "4" -> false)
    val scored = Vector(("1", 0.9), ("2", 0.6), ("3", 0.4), ("4", 0.1))
    val rows = Metrics.thresholdSensitivity(scored, gold, Vector(0.5 -> 0.2, 0.85 -> 0.2))
    assertEquals(rows.size, 2)
    val r1 = rows(0)
    // accept>=0.5: 1,2 accepted -> tp 1 fp 1; reject<=0.2: 4 rejected tn 1; 3 unresolved(match)
    assertEquals(
      (r1.confusion.tp, r1.confusion.fp, r1.confusion.tn, r1.confusion.unresolvedMatch),
      (1, 1, 1, 1)
    )
    val r2 = rows(1)
    assertEquals((r2.confusion.tp, r2.confusion.fp), (1, 0))
    assertEquals(r2.accept, 0.85)
  }

  test("sensitivity refuses an inverted band") {
    assert(Metrics.thresholdSensitivity(Vector.empty, Map.empty, Vector(0.2 -> 0.8)).isEmpty)
  }

  test("hooks take labels as plain data and do not depend on the label file format") {
    // the evaluation API has no reference to a path or to the review package (checked by IndependenceSpec)
    val m = Metrics.evaluate(Vector(p("x", ACCEPTED)), Map("x" -> true), R)
    assertEquals(m.overall.confusion.tp, 1)
  }
}
