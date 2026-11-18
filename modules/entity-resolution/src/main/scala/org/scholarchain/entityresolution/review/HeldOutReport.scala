package org.scholarchain.entityresolution.review

import org.scholarchain.core.MatchOutcome
import org.scholarchain.entityresolution.eval.{Confusion, StratumMetrics}

/** Report format of the /7 held-out evaluation (P13B-A1 D4, Phase 13b decision 7, professor
  * condition 3). A pure function of its rows: no file, clock or random source is read.
  *
  * Reused from the existing evaluation: the confusion cells ([[Confusion]]: TP, FP, TN, FN and the
  * UNRESOLVED / CONFLICT cells per gold label) and the ratio definitions of [[StratumMetrics]]
  * (precision = TP / (TP + FP); recall = TP / labelled MATCH pairs WITH a decision, UNRESOLVED and
  * CONFLICT count as misses; F1 = 2PR / (P + R)). The exclusion rules are those of
  * `EvaluationTool`: UNSURE and DISPUTED rows are counted but never scored.
  *
  * New here: Wilson score 95 % intervals for every proportion, the leak-free HELD_OUT cells, the
  * before-and-after-corrections section, the filled sample-size limitations paragraph, the line
  * that labels Phase 5 results as from the old `/6` split, and a Markdown rendering.
  *
  * Wilson interval, z = 1.959963984540054 (the 0.975 quantile of the standard normal), for k
  * successes in n trials with p = k / n:
  * {{{
  * centre = (p + z^2 / (2n)) / (1 + z^2 / n)
  * half   = z / (1 + z^2 / n) * sqrt(p (1 - p) / n + z^2 / (4 n^2))
  * [lower, upper] = [centre - half, centre + half], clamped to [0, 1]; none when n = 0
  * }}}
  * F1 is not a binomial proportion and gets no interval.
  */
object HeldOutReport {

  /** `/2` (P13B-A3c, review round 4 finding 4): an ambiguous join (a pair with more than one run
    * decision, or with one decision of the wrong task) is counted under `ambiguousJoin`, no longer
    * under `noDecision`, and the report lists the HELD_OUT ones (`ambiguousJoins`). `/1` was never
    * produced on real data.
    */
  val Version = "er-held-out-report/2"
  val SchemaVersion = "held-out-report-v2"

  /** [[Row.ambiguousJoin]] values. */
  val MultipleDecisions = "multipleDecisions"
  val WrongTaskDecision = "wrongTaskDecision"
  val Z: Double = 1.959963984540054

  val WilsonFormula: String =
    "Wilson score interval, z = 1.959963984540054: centre = (p + z^2/(2n)) / (1 + z^2/n); half = z/(1 + z^2/n) * sqrt(p(1-p)/n + z^2/(4n^2)); [centre - half, centre + half] clamped to [0, 1]; null when n = 0"

  val Phase5Note: String =
    "Phase 5 results were computed on the OLD split entity-work-grouped-split/6 (seed scholarchain-er-split-seed/v1, not stratified, 23 HELD_OUT pairs: 18 identity, all MATCH, and 5 work). They are history and are not comparable with the entity-work-grouped-split/7 figures."

  final case class Interval(lower: Double, upper: Double)

  def wilson(k: Int, n: Int, z: Double = Z): Option[Interval] =
    if (n <= 0 || k < 0 || k > n) None
    else {
      val p = k.toDouble / n
      val z2 = z * z
      val denom = 1 + z2 / n
      val centre = (p + z2 / (2.0 * n)) / denom
      val half = z / denom * math.sqrt(p * (1 - p) / n + z2 / (4.0 * n * n))
      Some(Interval(math.max(0.0, centre - half), math.min(1.0, centre + half)))
    }

  /** One evaluated pair. `outcome` is None when the run has no usable decision for the pair.
    * `reviewer` and `adjudicationStatus` come from the label row (None when not known); they feed
    * only the reviewer statement of the limitations paragraph and are never printed per pair.
    * `ambiguousJoin` is [[MultipleDecisions]] or [[WrongTaskDecision]] when the run has decisions
    * for the pair but not exactly one of its task (then `outcome` is None and the pair is counted
    * under `ambiguousJoin`, not `noDecision`).
    */
  final case class Row(
      pairId: String,
      task: Task,
      split: Split,
      gold: LabelValue,
      outcome: Option[MatchOutcome],
      leakFree: Boolean,
      disputed: Boolean = false,
      reviewer: Option[String] = None,
      adjudicationStatus: Option[String] = None,
      ambiguousJoin: Option[String] = None
  )

  private def round6(x: Double): Double =
    BigDecimal(x).setScale(6, BigDecimal.RoundingMode.HALF_EVEN).toDouble
  private def num(n: Int): ujson.Value = ujson.Num(n.toDouble)

  private def proportion(k: Int, n: Int): ujson.Obj =
    ujson.Obj(
      "value" -> (if (n == 0) ujson.Null else ujson.Num(round6(k.toDouble / n))),
      "numerator" -> num(k),
      "denominator" -> num(n),
      "wilson95" -> wilson(k, n).fold[ujson.Value](ujson.Null)(i =>
        ujson.Obj("lower" -> round6(i.lower), "upper" -> round6(i.upper))
      )
    )

  def confusionOf(rows: Seq[Row]): Confusion = {
    import MatchOutcome.*
    val scored = rows.filter(r => r.gold != LabelValue.UNSURE && !r.disputed && r.outcome.isDefined)
    def n(f: Row => Boolean) = scored.count(f)
    val m = (r: Row) => r.gold == LabelValue.MATCH
    Confusion(
      n(r => r.outcome.contains(ACCEPTED) && m(r)),
      n(r => r.outcome.contains(ACCEPTED) && !m(r)),
      n(r => r.outcome.contains(REJECTED) && !m(r)),
      n(r => r.outcome.contains(REJECTED) && m(r)),
      n(r => r.outcome.contains(UNRESOLVED) && m(r)),
      n(r => r.outcome.contains(UNRESOLVED) && !m(r)),
      n(r => r.outcome.contains(CONFLICT) && m(r)),
      n(r => r.outcome.contains(CONFLICT) && !m(r))
    )
  }

  /** One cell (a task and a partition, or a subset of it). */
  def cell(rows: Seq[Row]): ujson.Obj = {
    val decisive = rows.filter(r => r.gold != LabelValue.UNSURE && !r.disputed)
    val noDecision = decisive.filter(r => r.outcome.isEmpty && r.ambiguousJoin.isEmpty)
    val ambiguous = decisive.filter(_.ambiguousJoin.isDefined)
    val c = confusionOf(rows)
    val sm = StratumMetrics(c)
    val noDecMatch = noDecision.count(_.gold == LabelValue.MATCH)
    val ambMatch = ambiguous.count(_.gold == LabelValue.MATCH)
    ujson.Obj(
      "decisivePairs" -> num(decisive.size),
      "MATCH" -> num(decisive.count(_.gold == LabelValue.MATCH)),
      "NON_MATCH" -> num(decisive.count(_.gold == LabelValue.NON_MATCH)),
      "pairsWithDecision" -> num(c.total),
      "unsureExcluded" -> num(rows.count(_.gold == LabelValue.UNSURE)),
      "disputedExcluded" -> num(rows.count(r => r.gold != LabelValue.UNSURE && r.disputed)),
      "noDecision" -> ujson.Obj(
        "MATCH" -> num(noDecMatch),
        "NON_MATCH" -> num(noDecision.size - noDecMatch)
      ),
      "ambiguousJoin" -> ujson.Obj(
        "MATCH" -> num(ambMatch),
        "NON_MATCH" -> num(ambiguous.size - ambMatch),
        MultipleDecisions -> num(ambiguous.count(_.ambiguousJoin.contains(MultipleDecisions))),
        WrongTaskDecision -> num(ambiguous.count(_.ambiguousJoin.contains(WrongTaskDecision)))
      ),
      "confusion" -> ujson.Obj(
        "tp" -> num(c.tp),
        "fp" -> num(c.fp),
        "tn" -> num(c.tn),
        "fn" -> num(c.fn),
        "unresolvedMatch" -> num(c.unresolvedMatch),
        "unresolvedNonMatch" -> num(c.unresolvedNonMatch),
        "conflictMatch" -> num(c.conflictMatch),
        "conflictNonMatch" -> num(c.conflictNonMatch)
      ),
      "precision" -> proportion(c.tp, c.tp + c.fp),
      "recall" -> proportion(c.tp, c.goldPositives),
      "recallEndToEnd" -> proportion(c.tp, c.goldPositives + noDecMatch + ambMatch),
      "f1" -> ujson.Obj(
        "value" -> sm.f1.fold[ujson.Value](ujson.Null)(x => ujson.Num(round6(x))),
        "precisionDenominator" -> num(c.tp + c.fp),
        "recallDenominator" -> num(c.goldPositives),
        "wilson95" -> ujson.Null,
        "note" -> "F1 is not a binomial proportion; no Wilson interval"
      )
    )
  }

  private val Partitions = Vector(Split.CALIBRATION, Split.HELD_OUT)

  private def results(rows: Seq[Row]): ujson.Obj =
    ujson.Obj.from(Partitions.map { sp =>
      sp.toString -> (ujson.Obj.from(Task.values.toVector.map { t =>
        t.toString -> (cell(rows.filter(r => r.task == t && r.split == sp)): ujson.Value)
      }): ujson.Value)
    })

  private def leakFreeCells(rows: Seq[Row]): ujson.Obj =
    ujson.Obj.from(Task.values.toVector.map { t =>
      t.toString -> (cell(
        rows.filter(r => r.task == t && r.split == Split.HELD_OUT && r.leakFree)
      ): ujson.Value)
    })

  /** The ambiguous joins (P13B-A3c, review round 4 finding 4): per partition and task the number of
    * labelled pairs (every label value) whose run decisions could not be joined to exactly one
    * decision of the pair's task, by kind; the HELD_OUT pairIds are listed (sorted) so the count
    * can be checked. CALIBRATION pairs are counted only, never listed.
    */
  def ambiguousJoins(rows: Seq[Row]): ujson.Obj = {
    def counts(rs: Seq[Row]): ujson.Obj = ujson.Obj(
      "total" -> num(rs.count(_.ambiguousJoin.isDefined)),
      MultipleDecisions -> num(rs.count(_.ambiguousJoin.contains(MultipleDecisions))),
      WrongTaskDecision -> num(rs.count(_.ambiguousJoin.contains(WrongTaskDecision)))
    )
    val held = rows.filter(r => r.split == Split.HELD_OUT && r.ambiguousJoin.isDefined)
    ujson.Obj(
      "rule" -> "a labelled pair is an ambiguous join when the run holds more than one decision for its pairId (multipleDecisions) or exactly one decision of another task (wrongTaskDecision); it is never scored and is counted here and under ambiguousJoin in its cell, not under noDecision",
      "HELD_OUT" -> ujson.Obj.from(Task.values.toVector.map { t =>
        t.toString -> (counts(
          rows.filter(r => r.split == Split.HELD_OUT && r.task == t)
        ): ujson.Value)
      }),
      "CALIBRATION" -> ujson.Obj.from(Task.values.toVector.map { t =>
        t.toString -> (counts(
          rows.filter(r => r.split == Split.CALIBRATION && r.task == t)
        ): ujson.Value)
      }),
      "heldOutPairs" -> ujson.Arr.from(
        held
          .sortBy(_.pairId)
          .map(r =>
            ujson.Obj(
              "pairId" -> r.pairId,
              "task" -> r.task.toString,
              "kind" -> r.ambiguousJoin.get
            ): ujson.Value
          )
      )
    )
  }

  /** The limitations paragraph: fixed text, filled with the actual n of each cell. */
  def limitations(rows: Seq[Row]): String = {
    def d(rs: Seq[Row]) = rs.filter(r => r.gold != LabelValue.UNSURE && !r.disputed)
    def part(sp: Split, leakFreeOnly: Boolean): String =
      Task.values.toVector
        .map { t =>
          val rs =
            d(rows.filter(r => r.task == t && r.split == sp && (!leakFreeOnly || r.leakFree)))
          val m = rs.count(_.gold == LabelValue.MATCH)
          s"$t n = ${rs.size} ($m MATCH, ${rs.size - m} NON_MATCH)"
        }
        .mkString("; ")
    // review finding 6: the smallest denominator over the HELD_OUT AND the leak-free HELD_OUT cells
    def heldOut(t: Task, leakFreeOnly: Boolean) =
      rows.filter(r => r.task == t && r.split == Split.HELD_OUT && (!leakFreeOnly || r.leakFree))
    val denoms: Vector[(String, Int)] = for {
      lf <- Vector(false, true)
      t <- Task.values.toVector
      (what, n) <- {
        val c = confusionOf(heldOut(t, lf))
        Vector("precision" -> (c.tp + c.fp), "recall" -> c.goldPositives)
      }
    } yield (s"${if (lf) "leak-free HELD_OUT" else "HELD_OUT"} $t $what", n)
    val positive = denoms.filter(_._2 > 0)
    val step =
      if (positive.isEmpty) "an undefined number of"
      else
        BigDecimal(100.0 / positive.map(_._2).min)
          .setScale(1, BigDecimal.RoundingMode.HALF_UP)
          .toString
    val smallest =
      if (positive.isEmpty) "no cell has a positive denominator"
      else {
        val (name, n) = positive.minBy(_._2)
        s"the smallest denominator is $n, $name"
      }
    def denomText(lf: Boolean) = Task.values.toVector
      .map { t =>
        val c = confusionOf(heldOut(t, lf))
        s"$t precision ${c.tp + c.fp}, recall ${c.goldPositives}"
      }
      .mkString("; ")
    // review finding 6: the reviewer statement is derived from the label rows (no name is printed)
    val reviewers = rows.flatMap(_.reviewer).distinct.size
    val noReviewer = rows.count(_.reviewer.isEmpty)
    val statuses = rows.flatMap(_.adjudicationStatus).groupBy(identity).toVector.sortBy(_._1)
    val who = reviewers match {
      case 0 => "by reviewers that these rows do not record"
      case 1 => "by one reviewer"
      case n => s"by $n distinct reviewers"
    }
    val whoMissing =
      if (reviewers > 0 && noReviewer > 0) s" (reviewer not recorded for $noReviewer pairs)" else ""
    val statusText =
      if (statuses.isEmpty) "adjudication status not recorded"
      else
        "adjudication status " + statuses.map((s, v) => s"$s ${v.size}").mkString(", ") +
          (if (
             noReviewer == 0 && statuses.size == 1 && statuses.head._1 == "SINGLE_REVIEWER" &&
             statuses.head._2.size == rows.size
           ) "; no label was reviewed a second time"
           else "")
    s"Sample-size limitations. These figures come from ${d(rows).size} decisive human-labelled pairs. " +
      s"HELD_OUT: ${part(Split.HELD_OUT, false)}. Leak-free HELD_OUT subset: ${part(Split.HELD_OUT, true)}. " +
      s"CALIBRATION: ${part(Split.CALIBRATION, false)}. " +
      s"HELD_OUT denominators: ${denomText(false)}. Leak-free HELD_OUT denominators: ${denomText(true)}. " +
      s"With denominators this small one pair moves a HELD_OUT ratio by up to $step percentage points ($smallest), so the Wilson 95 % intervals are wide; read the interval, not the point value. " +
      "The pairs are not independent trials: they are clustered, because pairs share entities and works (group keys) and whole-queue components. The Wilson intervals assume independent trials, so for these figures they are optimistic (too narrow). " +
      s"The pairs were chosen by the review-queue generation rules and labelled $who$whoMissing ($statusText), not sampled at random from DBLP, so the figures describe this gold set and are not population estimates. " +
      "F1 has no interval because it is not a binomial proportion. Differences smaller than the interval widths, including before-and-after differences from label corrections, are not evidence of a real change."
  }

  /** The report. `rows` are the pairs as evaluated (with corrected labels when corrections were
    * applied); `before` are the same pairs with the original labels (only when a correction
    * manifest was supplied). `inputs` is recorded as given (hashes and versions).
    */
  def build(rows: Vector[Row], before: Option[Vector[Row]], inputs: ujson.Obj): ujson.Obj = {
    val sorted = rows.sortBy(r => (r.task.toString, r.pairId))
    val beforeAfter: ujson.Value = before match {
      case None    => ujson.Null
      case Some(b) =>
        val bs = b.sortBy(r => (r.task.toString, r.pairId))
        val old = bs.map(r => r.pairId -> r.gold).toMap
        val changed = sorted.filter(r => old.get(r.pairId).exists(_ != r.gold))
        ujson.Obj(
          "correctionsApplied" -> num(changed.size),
          "changedPairs" -> ujson.Arr.from(changed.map { r =>
            ujson.Obj(
              "pairId" -> r.pairId,
              "task" -> r.task.toString,
              "split" -> r.split.toString,
              "before" -> old(r.pairId).toString,
              "after" -> r.gold.toString
            ): ujson.Value
          }),
          "before" -> ujson.Obj("results" -> results(bs), "leakFreeHeldOut" -> leakFreeCells(bs)),
          "after" -> ujson
            .Obj("results" -> results(sorted), "leakFreeHeldOut" -> leakFreeCells(sorted)),
          "note" -> "before = original labels; after = corrected labels (a new versioned file bound by its provenance manifest). Corrections never move a pair between splits."
        )
    }
    ujson.Obj(
      "reportSchemaVersion" -> SchemaVersion,
      "tool" -> Version,
      "inputs" -> inputs,
      "metricScope" -> "PAIRWISE DECISION METRICS per task and partition; CALIBRATION and HELD_OUT are never pooled",
      "definitions" -> ujson.Obj(
        "precision" -> "tp / (tp + fp)",
        "recall" -> "tp / labelled MATCH pairs with a decision (UNRESOLVED and CONFLICT count as misses)",
        "recallEndToEnd" -> "tp / (labelled MATCH pairs with a decision + labelled MATCH pairs with no decision + labelled MATCH pairs with an ambiguous join)",
        "f1" -> "2PR / (P + R); null when P or R is null or both are 0",
        "excluded" -> "UNSURE and DISPUTED labels are counted, never scored",
        "noDecision" -> "decisive pairs for which the run holds no decision",
        "ambiguousJoin" -> "decisive pairs for which the run holds more than one decision, or one decision of another task; never scored, counted apart from noDecision",
        "leakFree" -> "HELD_OUT pairs none of whose group keys appears on a CALIBRATION pair (from the frozen split manifest)"
      ),
      "wilson" -> ujson.Obj("z" -> Z, "confidence" -> 0.95, "formula" -> WilsonFormula),
      "results" -> results(sorted),
      "leakFreeHeldOut" -> leakFreeCells(sorted),
      "ambiguousJoins" -> ambiguousJoins(sorted),
      "beforeAndAfterCorrections" -> beforeAfter,
      "limitations" -> limitations(sorted),
      "historicalNote" -> Phase5Note
    )
  }

  private def fmt(v: ujson.Value): String = v match {
    case ujson.Null   => "n/a"
    case ujson.Num(x) => BigDecimal(x).setScale(4, BigDecimal.RoundingMode.HALF_EVEN).toString
    case other        => other.toString
  }

  private def ratioText(r: ujson.Value): String = {
    val w = r("wilson95")
    val ci = if (w.isNull) "n/a" else s"[${fmt(w("lower"))}, ${fmt(w("upper"))}]"
    s"${fmt(r("value"))} (${r("numerator").num.toLong}/${r("denominator").num.toLong}; 95 % CI $ci)"
  }

  private def cellLine(name: String, c: ujson.Value): String = {
    val k = c("confusion")
    def i(x: ujson.Value) = x.num.toLong
    s"| $name | ${i(c("decisivePairs"))} | ${i(k("tp"))} | ${i(k("fp"))} | ${i(k("tn"))} | ${i(k("fn"))} | ${i(k("unresolvedMatch")) + i(k("unresolvedNonMatch"))} | ${i(k("conflictMatch")) + i(k("conflictNonMatch"))} | ${i(c("noDecision")("MATCH")) + i(c("noDecision")("NON_MATCH"))} | ${i(c("ambiguousJoin")("MATCH")) + i(c("ambiguousJoin")("NON_MATCH"))} | ${ratioText(c("precision"))} | ${ratioText(c("recall"))} | ${fmt(c("f1")("value"))} |"
  }

  private val Header =
    "| Cell | n | TP | FP | TN | FN | UNRESOLVED | CONFLICT | No decision | Ambiguous join | Precision | Recall | F1 |\n|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---|---|---:|"

  private def resultTable(res: ujson.Value, leak: ujson.Value): String = {
    val lines = Vector.newBuilder[String]
    lines += Header
    for (sp <- Partitions; t <- Task.values.toVector)
      lines += cellLine(s"$sp $t", res(sp.toString)(t.toString))
    for (t <- Task.values.toVector)
      lines += cellLine(s"HELD_OUT leak-free $t", leak(t.toString))
    lines.result().mkString("\n")
  }

  /** Markdown rendering of a report made by [[build]]. */
  def markdown(r: ujson.Obj): String = {
    val sb = new StringBuilder
    def line(s: String = ""): Unit = sb.append(s).append('\n')
    line("# ER held-out evaluation report")
    line()
    line(s"Tool `${r("tool").str}`. ${r("metricScope").str}.")
    line()
    r("inputs").obj.foreach((k, v) =>
      line(s"- $k: `${v match { case ujson.Str(s) => s; case o => ujson.write(o) }}`")
    )
    line()
    line(s"Intervals: ${r("wilson")("formula").str}.")
    line()
    line("## Results")
    line()
    line(resultTable(r("results"), r("leakFreeHeldOut")))
    line()
    val aj = r("ambiguousJoins")
    line("## Ambiguous joins")
    line()
    line(s"${aj("rule").str}.")
    line()
    for (sp <- Partitions; t <- Task.values.toVector) {
      val x = aj(sp.toString)(t.toString)
      line(
        s"- $sp $t: ${x("total").num.toLong} (${MultipleDecisions} ${x(MultipleDecisions).num.toLong}, ${WrongTaskDecision} ${x(WrongTaskDecision).num.toLong})"
      )
    }
    if (aj("heldOutPairs").arr.nonEmpty)
      line(
        "- HELD_OUT pairs: " + aj("heldOutPairs").arr
          .map(p => s"`${p("pairId").str}` (${p("task").str}, ${p("kind").str})")
          .mkString(", ")
      )
    line()
    if (!r("beforeAndAfterCorrections").isNull) {
      val ba = r("beforeAndAfterCorrections")
      line("## Before and after label corrections")
      line()
      line(s"Corrections applied: ${ba("correctionsApplied").num.toLong}. ${ba("note").str}")
      line()
      line("### Before (original labels)")
      line()
      line(resultTable(ba("before")("results"), ba("before")("leakFreeHeldOut")))
      line()
      line("### After (corrected labels)")
      line()
      line(resultTable(ba("after")("results"), ba("after")("leakFreeHeldOut")))
      line()
    }
    line("## Limitations")
    line()
    line(r("limitations").str)
    line()
    line("## History")
    line()
    line(r("historicalNote").str)
    sb.toString
  }
}
