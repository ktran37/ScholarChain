package org.scholarchain.adversarial.runtime

import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.rag.runtime.*

/** P9 repair 02 (test-engineer): the repair-01 fixes re-checked against this suite's own oracle
  * (`P9Oracle`, the raw Phase 7 sample files), not against rag code:
  *
  *   - QuestionCoverage (`rag-question-coverage/1`, P9-F02 fix): how often it makes an answerable
  *     question abstain, on the benchmark and on ordinary questions with common words that are also
  *     surnames in the sample;
  *   - ties (BQ-23, P9-F14): every tie among listed entries is stated in the checked form, the tied
  *     IDs are the lowest researcher IDs of the stored tie, and a cut through a tie is noted;
  *   - the affiliation-year rule (BQ-32, P9-F05, human decision 2026-11-14): every institution of
  *     the sample in every window, by typed constraint, against the overlap rule;
  *   - the ranking split (P9-F12): top-16 and top-20 rankings against the stored order;
  *   - the removed `SemanticRetriever.retrieve` has no caller left under `tests/` (any file).
  */
class P9Repair02OracleSpec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(900, "s")

  private def strs(v: ujson.Value): Vector[String] = v.arr.map(_.str).toVector

  private def show(v: Double): String =
    if (v == math.rint(v) && !v.isInfinite) v.toLong.toString else v.toString

  private def rankingOf(o: RagOutcome): Option[RankingFact] =
    P9Kit.facts(o).collectFirst { case (_, r: RankingFact) => r }

  private final case class Coverage(
      question: String,
      runs: Vector[String],
      probes: Vector[String],
      matched: Vector[String],
      abstained: Boolean,
      reason: String
  ) {
    def coverageAbstention: Boolean = abstained && matched.nonEmpty
  }

  private def coverage(question: String, o: RagOutcome): Coverage = {
    val runs = o.plan.toVector.flatMap(p => QuestionCoverage.unread(question, p))
    val probes = QuestionCoverage.probes(runs)
    val named = o.plan.toVector.flatMap(_.researcherNames).toSet
    val matched = o.resolutions
      .filter(n => probes.contains(n.queryName) && !named(n.queryName))
      .filter(_.decision != NameDecision.NOT_FOUND)
      .map(n => s"${n.queryName}:${n.decision}:${n.candidates.size}")
    Coverage(question, runs, probes, matched, o.abstained, o.abstentionReason.getOrElse("-"))
  }

  // ---- QuestionCoverage -------------------------------------------------------------------------

  test(
    "R02-4 MEASURE: QuestionCoverage on the benchmark: no answerable item abstains because of a coverage probe"
  ) {
    val rows = P9Bench.items.map { it =>
      val o = P9Kit.ask(P9Kit.sample(), it.question, constraints = it.constraints)
      (it, coverage(it.question, o))
    }
    rows.filter(_._2.runs.nonEmpty).foreach { (it, c) =>
      println(
        s"P9 REPAIR-02 COVERAGE benchmark ${it.id} expected=${it.outcome} abstained=${c.abstained} " +
          s"runs=${c.runs.mkString("[", "|", "]")} probes=${c.probes.mkString("[", "|", "]")} matched=${c.matched
              .mkString("[", "|", "]")} reason=${c.reason.take(160)}"
      )
    }
    val answerable = rows.filter(_._1.outcome == "ANSWER")
    val over = answerable.filter(_._2.coverageAbstention).map(_._1.id)
    val abstainItems = rows.filter(_._1.outcome == "ABSTAIN")
    val coverageCaught = abstainItems.filter(_._2.coverageAbstention).map(_._1.id)
    println(
      P9Kit.provenance(
        "P9Repair02OracleSpec.R02-4",
        s"items=${rows.size} withUnreadRuns=${rows.count(_._2.runs.nonEmpty)} withProbes=${rows
            .count(_._2.probes.nonEmpty)} " +
          s"answerable=${answerable.size} answerableAbstainedByCoverage=${over.size} ${over.mkString(",")} " +
          s"abstainItems=${abstainItems.size} abstainedThroughCoverage=${coverageCaught.size} ${coverageCaught.mkString(",")}"
      )
    )
    assertEquals(over, Vector.empty[String])
  }

  /** Ordinary global questions (each answerable from the sample with a ranking) that contain a word
    * which is also a surname in the sample; questions naming a place after "in"; and controls with
    * a capitalised word that is not a surname (must be answered, or the measurement means nothing).
    */
  private val ordinary: Vector[(String, String)] = Vector(
    "Six researchers have the most distinct coauthors between 2010 and 2029; who are they?" -> "Six (P. Six)",
    "Example: who has the most distinct coauthors between 1996 and 2009?" -> "Example (Chidi Example x2)",
    "Man, who has the most distinct coauthors between 2010 and 2029?" -> "Man (H. De Man)",
    "Who in Research Park has the most distinct coauthors between 2010 and 2029?" -> "Park (Chanwoo Park, Junghwan Park)",
    "Who published the most papers between 1996 and 2009, Brown or anyone else?" -> "Brown (Tudor Brown)",
    "Who has the most distinct coauthors between 2010 and 2029 according to Newton?" -> "Newton (A. Richard Newton)",
    "Who has the most distinct coauthors between 2010 and 2029 in Wolf territory?" -> "Wolf (Eduard Wolf), in a run",
    "Who has the most distinct coauthors between 1996 and 2009 in New York?" -> "York (Johnathan York), in a two-word run",
    "Who has the most distinct coauthors between 2010 and 2029 in Korea?" -> "place after in: no surname",
    "Who published the most papers between 1996 and 2009 according to DBLP?" -> "control: no surname",
    "Who has the most distinct coauthors between 2010 and 2029 in Hong Kong?" -> "place after in: no surname",
    "Which researchers have the broadest collaboration networks between 1996 and 2009?" -> "control: BQ-02 wording"
  )

  test(
    "R02-5 OBSERVATION (rag-engineer, LOW, P9-F20, P9-F21): ordinary questions abstain when a capitalised common word is a sample surname (coverage) or a place follows 'in' (read as a topic)"
  ) {
    val rows = ordinary.map { (q, note) =>
      val o = P9Kit.ask(P9Kit.sample(), q)
      val c = coverage(q, o)
      val ranked = rankingOf(o).isDefined
      println(
        s"P9 REPAIR-02 COVERAGE ordinary abstained=${c.abstained} byCoverage=${c.coverageAbstention} ranked=$ranked " +
          s"word=$note probes=${c.probes.mkString("[", "|", "]")} matched=${c.matched.mkString("[", "|", "]")} " +
          s"gapNote=${o.gaps.contains(QuestionCoverage.UnreadNote)} topics=${o.plan.map(_.constraints.topics).getOrElse(Vector.empty).mkString("[", "|", "]")} " +
          s"institutions=${o.plan.map(_.constraints.institutions).getOrElse(Vector.empty).mkString("[", "|", "]")} " +
          s"reason=${c.reason.take(200)} gaps=${o.gaps.mkString(" | ").take(200)} question='$q'"
      )
      (note, c, ranked)
    }
    val surnameRows = rows.filter(r => !r._1.startsWith("control") && !r._1.startsWith("place"))
    val placeRows = rows.filter(_._1.startsWith("place"))
    val controls = rows.filter(_._1.startsWith("control"))
    def topicAbstained(r: (String, Coverage, Boolean)) = r._2.abstained && !r._2.coverageAbstention
    println(
      P9Kit.provenance(
        "P9Repair02OracleSpec.R02-5",
        s"ordinaryWithSurnameWord=${surnameRows.size} abstainedByCoverage=${surnameRows.count(_._2.coverageAbstention)} " +
          s"abstainedOtherwise=${surnameRows.count(topicAbstained)} answered=${surnameRows.count(!_._2.abstained)} " +
          s"placeAfterIn=${placeRows.size} placeAbstained=${placeRows.count(_._2.abstained)} " +
          s"controls=${controls.size} controlsAbstained=${controls.count(_._2.abstained)}"
      )
    )
    // controls must answer: the measurement is meaningful only if a question without a surname word
    // is answered with a ranking
    assertEquals(controls.filter(c => c._2.abstained || !c._3).map(_._2.question), Vector.empty)
  }

  // ---- ties (BQ-23, P9-F14) ---------------------------------------------------------------------

  private val TieRe =
    "positions ([0-9]+) to ([0-9]+) \\(tied at ([0-9]+(?:\\.[0-9]+)?), listed by researcher ID\\)".r

  /** Problems of one ranking answer against the item's label (ties only). */
  private def tieProblems(it: BenchItem, o: RagOutcome): Vector[String] = {
    val e = it.expected
    val r = rankingOf(o).get
    val claims = P9Kit.verifiedCiting(o)(_ == r)
    val text = claims.map(_.text).mkString(" ")
    val stated =
      TieRe.findAllMatchIn(text).map(m => (m.group(1).toInt, m.group(2).toInt, m.group(3))).toVector
    val groups = r.entries
      .foldLeft(Vector.empty[Vector[RankEntry]]) { (gs, x) =>
        gs.lastOption match {
          case Some(g) if g.head.value == x.value => gs.init :+ (g :+ x)
          case _                                  => gs :+ Vector(x)
        }
      }
      .filter(_.size > 1)
    val boundary = e("boundaryValue").num
    val ties = strs(e("boundaryTies")).sorted
    val listedAtBoundary = r.entries.filter(_.value == boundary).map(_.researcherId)
    val cutSplits = ties.size > listedAtBoundary.size
    val cutNote = o.gaps.exists(_.contains("share the value of the last listed researcher"))
    val tieNote = o.response.answer.summary.contains(AnswerAssembler.TieNote)
    Vector(
      // each tie group is covered by stated ranges (a group may be split across continued claims)
      groups.flatMap { g =>
        val covered = stated.filter((a, b, _) => a >= g.head.rank && b <= g.last.rank)
        val ranks = covered.flatMap((a, b, _) => a to b).toSet
        val single = g.map(_.rank).filterNot(ranks)
        // a rank may be listed as a single entry only when the claim split (chunks of
        // LocalLanguageModel.RankingChunk entries) leaves it alone in its chunk
        val chunk = org.scholarchain.rag.llm.LocalSynthesizer.RankingChunk
        def alone(k: Int) = g.count(x => (x.rank - 1) / chunk == (k - 1) / chunk) == 1
        Option.when(single.exists(k => !alone(k)))(
          s"positions ${g.head.rank}-${g.last.rank} tied at ${show(g.head.value)}: not stated as a tie at ${single.mkString(",")}"
        ) ++ covered.collect {
          case (a, b, v) if scala.util.Try(v.toDouble).toOption.forall(_ != g.head.value) =>
            s"tie value $v at $a-$b differs from ${g.head.value}"
        }
      },
      groups.flatMap(g =>
        Option.when(g.map(_.researcherId) != g.map(_.researcherId).sorted)(
          s"tied group at ${g.head.rank} is not in researcher ID order"
        )
      ),
      Option
        .when(listedAtBoundary != ties.take(listedAtBoundary.size))(
          s"listed boundary-tied IDs are not the lowest IDs of the stored tie at ${show(boundary)}"
        )
        .toVector,
      Option
        .when(cutSplits != cutNote)(s"cut splits a tie=$cutSplits but cut note=$cutNote")
        .toVector,
      Option
        .when(groups.nonEmpty != tieNote)(
          s"tie groups=${groups.size} but summary tie note=$tieNote"
        )
        .toVector,
      Option
        .when(
          stated.exists((a, b, _) => !groups.exists(g => a >= g.head.rank && b <= g.last.rank))
        )(
          s"a stated tie is not a tie of the ranking: ${stated.mkString(",")}"
        )
        .toVector
    ).flatten
  }

  test(
    "R02-6: ties in every answered benchmark ranking match the stored values: stated in the checked form, lowest IDs of the tie listed, cut through a tie noted (BQ-23, P9-F14)"
  ) {
    val items = P9Bench.items.filter(it =>
      it.kind == "RANKING" && it.outcome == "ANSWER" && !P9Bench.knownIds(it.id)
    )
    val results = items.map { it =>
      val o = P9Kit.ask(P9Kit.sample(), it.question, constraints = it.constraints)
      val r = rankingOf(o)
      val ps = if (r.isEmpty) Vector("no ranking fact") else tieProblems(it, o)
      val groups = r.toVector.flatMap(_.entries.groupBy(_.value).values.filter(_.size > 1))
      println(
        s"P9 REPAIR-02 TIES ${it.id} metric=${r.map(_.metric).getOrElse("-")} values=${r
            .map(_.entries.map(x => show(x.value)).mkString(","))
            .getOrElse("-")} tieGroups=${groups.size} boundaryTies=${strs(it.expected("boundaryTies")).size} " +
          s"cutNote=${o.gaps.exists(_.contains("share the value of the last listed researcher"))} problems=${ps.mkString(" | ")}"
      )
      (it.id, ps)
    }
    val bq23 = P9Bench.items.find(_.id == "BQ-23").get
    val o23 = P9Kit.ask(P9Kit.sample(), bq23.question)
    val r23 = rankingOf(o23).get
    val pool0 = P9Oracle
      .pool("1996-2009")
      .filter(id =>
        P9Oracle.metric(id, "1996-2009").flatMap(P9Oracle.value(_, "bridgeScore")).isDefined
      )
    println(
      s"P9 REPAIR-02 TIES BQ-23 oracle valuedPool=${pool0.size} all0=${pool0.forall(id =>
          P9Oracle.metric(id, "1996-2009").flatMap(P9Oracle.value(_, "bridgeScore")).contains(0.0)
        )} " +
        s"listed=${r23.entries.map(_.researcherId).mkString(",")} complete=${r23.complete} gaps=${o23.gaps.mkString(" | ").take(400)}"
    )
    println(
      P9Kit.provenance(
        "P9Repair02OracleSpec.R02-6",
        s"rankingItems=${items.size} withProblems=${results.count(_._2.nonEmpty)}"
      )
    )
    assertEquals(
      r23.entries.map(_.researcherId),
      pool0.sorted.take(10),
      "BQ-23: lowest 10 IDs of the tie"
    )
    assertEquals(results.filter(_._2.nonEmpty), Vector.empty)
  }

  // ---- affiliation years (BQ-32, P9-F05) --------------------------------------------------------

  /** This suite's own institution pool under the system's documented filter (`institution contains
    * term`) and the human's overlap rule; `ignoreYears` gives the pre-repair pool for comparison.
    */
  private def institutionPool(term: String, w: String, ignoreYears: Boolean): Vector[String] = {
    val Array(lo, hi) = w.split("-").map(_.toInt)
    val iids = P9Oracle.institutions.collect {
      case (id, i) if i("normalizedName").contains(term) => id
    }.toSet
    val in = P9Oracle.pool(w).toSet
    P9Oracle.affiliated
      .filter(a =>
        iids(a(":END_ID")) && (ignoreYears || (a("firstYear").toInt <= hi && a(
          "lastYear"
        ).toInt >= lo))
      )
      .map(_(":START_ID"))
      .filter(in)
      .distinct
      .sorted
  }

  test(
    "R02-7: every sample institution in every window: the institution-filtered ranking pool equals the affiliation-year overlap rule (BQ-32, P9-F05)"
  ) {
    val terms = P9Oracle.affiliated
      .map(_(":END_ID"))
      .distinct
      .flatMap(P9Oracle.institutions.get)
      .map(_("normalizedName"))
      .distinct
      .sorted
    var changedByRule = 0
    var boundaryPairs = 0
    val problems = for {
      term <- terms
      w <- P9Oracle.Windows
    } yield {
      val Array(lo, hi) = w.split("-").map(_.toInt)
      val exp = institutionPool(term, w, ignoreYears = false)
      val noRule = institutionPool(term, w, ignoreYears = true)
      if (exp != noRule) changedByRule += 1
      val touching = P9Oracle.affiliated.exists(a =>
        P9Oracle.institutions.get(a(":END_ID")).exists(_("normalizedName").contains(term)) &&
          (a("lastYear").toInt == lo || a("firstYear").toInt == hi)
      )
      if (touching) boundaryPairs += 1
      val o = P9Kit.ask(
        P9Kit.sample(),
        s"Who has the most distinct coauthors between $lo and $hi?",
        constraints =
          Some(QueryConstraints(Some(lo), Some(hi), Vector.empty, Vector(term), Vector.empty))
      )
      val r = rankingOf(o)
      val expTop = exp
        .flatMap(id =>
          P9Oracle.metric(id, w).flatMap(P9Oracle.value(_, "distinctCoauthorCount")).map(id -> _)
        )
        .sortBy((id, v) => (-v, id))
        .take(10)
      val ok =
        if (exp.isEmpty) r.isEmpty
        else
          r.exists(x =>
            x.candidateCount == exp.size && x.entries
              .map(e => (e.researcherId, e.value)) == expTop &&
              x.filters == Vector(s"institution contains '$term'")
          )
      Option.when(!ok)(
        s"$term $w: expected ${exp.size} ${exp.mkString(",")} got ${r.map(x => s"${x.candidateCount} ${x.entries.map(_.researcherId).mkString(",")}").getOrElse(s"no ranking (abstained=${o.abstained} ${o.abstentionReason.getOrElse("")}) gaps=${o.gaps.mkString("|").take(160)}")}"
      )
    }
    problems.flatten.foreach(p => println(s"P9 REPAIR-02 AFFILIATION problem $p"))
    println(
      P9Kit.provenance(
        "P9Repair02OracleSpec.R02-7",
        s"institutionTerms=${terms.size} windows=${P9Oracle.Windows.size} pairs=${terms.size * P9Oracle.Windows.size} " +
          s"pairsWhereYearRuleChangesPool=$changedByRule pairsWithBoundaryTouchingAffiliation=$boundaryPairs problems=${problems.flatten.size}"
      )
    )
    assert(changedByRule > 0, "the sweep exercises the year rule")
    assertEquals(problems.flatten, Vector.empty)
  }

  // ---- ranking split (P9-F12) -------------------------------------------------------------------

  test(
    "R02-8: top-16 and top-20 rankings: split into VERIFIED claims of at most 15 entries that together list the stored order exactly (P9-F12)"
  ) {
    val w = "2010-2029"
    val stored = P9Oracle
      .pool(w)
      .flatMap(id =>
        P9Oracle.metric(id, w).flatMap(P9Oracle.value(_, "distinctCoauthorCount")).map(id -> _)
      )
      .sortBy((id, v) => (-v, id))
    val problems = Vector(16, 20).flatMap { n =>
      val o = P9Kit.ask(
        P9Kit.sample(),
        s"Who are the top $n researchers by number of distinct coauthors between 2010 and 2029?"
      )
      val r = rankingOf(o)
      val claims = r.toVector.flatMap(x => P9Kit.verifiedCiting(o)(_ == x))
      val all = r.toVector.flatMap(x =>
        o.claims.filter(
          _.draft.evidenceIds.exists(id => P9Kit.facts(o).exists(f => f._1 == id && f._2 == x))
        )
      )
      val listed = r.toVector.flatMap(_.entries.map(e => (e.researcherId, e.value)))
      val namesInOrder =
        r.toVector.flatMap(_.entries).forall(e => claims.exists(_.text.contains(e.displayName)))
      val maxAssertions = all.map(_.draft.assertions.size).maxOption.getOrElse(0)
      println(
        s"P9 REPAIR-02 SPLIT top=$n abstained=${o.abstained} rankingClaims=${all.size} verified=${claims.size} " +
          s"statuses=${all.map(_.status).mkString(",")} assertionsPerClaim=${all.map(_.draft.assertions.size).mkString(",")} " +
          s"entries=${listed.size} researchers=${o.response.answer.researchers.size}"
      )
      Vector(
        Option.when(o.abstained)(s"top $n abstained: ${o.abstentionReason}"),
        Option.when(listed != stored.take(n))(s"top $n order differs from the stored order"),
        Option.when(all.isEmpty || all.exists(_.status != VerificationStatus.VERIFIED))(
          s"top $n: ranking claims not all VERIFIED: ${all.map(_.status).mkString(",")}"
        ),
        Option.when(maxAssertions > SynthesisOutput.MaxAssertionsPerClaim)(
          s"top $n: $maxAssertions assertions"
        ),
        Option.when(!namesInOrder)(s"top $n: an entry is not stated"),
        Option.when(o.response.answer.researchers.map(_.researcherId) != listed.map(_._1))(
          s"top $n: answer.researchers differ from the ranking"
        )
      ).flatten
    }
    println(P9Kit.provenance("P9Repair02OracleSpec.R02-8", s"problems=${problems.size}"))
    assertEquals(problems, Vector.empty)
  }

  // ---- removed SemanticRetriever.retrieve ------------------------------------------------------

  test(
    "R02-9: the removed SemanticRetriever.retrieve has no method and no caller left under tests/**"
  ) {
    val methods =
      classOf[org.scholarchain.rag.context.SemanticRetriever].getMethods.map(_.getName).toSet
    assert(!methods("retrieve"), methods.toVector.sorted.mkString(","))
    assert(methods("retrieveInRun"))
    // tests/adversarial/src, found from the output directory tests/adversarial/target/<run>
    val src = new File(P9Kit.outDir.getParentFile.getParentFile, "src")
    assert(src.isDirectory, src.getPath)
    def files(f: File): Vector[File] =
      if (f.isDirectory) f.listFiles.toVector.flatMap(files)
      else Vector(f).filter(_.getName.endsWith(".scala"))
    val call = "\\bretrieve\\s*[\\(\\[]|\\.retrieve\\b(?!InRun|Each)".r
    def isCall(l: String): Boolean = {
      val t = l.trim
      call.findFirstIn(l).isDefined && !t.startsWith("*") && !t.startsWith("//")
    }
    val hits = files(src)
      .filterNot(_.getName.startsWith("P9Repair02OracleSpec"))
      .flatMap { f =>
        val lines = new String(Files.readAllBytes(f.toPath), StandardCharsets.UTF_8).linesIterator
        lines.zipWithIndex
          .filter((l, _) => isCall(l))
          .map((l, i) => s"${f.getName}:${i + 1}: ${l.trim}")
      }
    println(
      P9Kit.provenance(
        "P9Repair02OracleSpec.R02-9",
        s"scalaFiles=${files(src).size} callers=${hits.size}"
      )
    )
    assertEquals(hits, Vector.empty)
  }
}
