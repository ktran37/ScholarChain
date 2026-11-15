package org.scholarchain.adversarial.runtime

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.rag.llm.*
import org.scholarchain.rag.runtime.*

/** P9-WO-02 gates G3 and G4 (test-engineer): every numerical and path claim has evidence IDs, and
  * unsupported claims are removed, weakened or explicitly labelled.
  *
  * G3 checks the claims of every benchmark answer. G4 replaces the synthesis model with a hostile
  * one (`ScriptedModel.synthesis`; the planner stays the local model) that adds claims a live model
  * could write, and checks how the deterministic verifier treats them.
  */
class P9GateClaimsSpec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(900, "s")

  private val bryant = "orcid:0000-0001-5024-6613"
  private val seshia = "orcid:0000-0001-6190-8707"
  private val pathQuestion =
    "How are Randal E. Bryant and Sanjit A. Seshia connected between 1996 and 2009?"

  test(
    "G3a: in every benchmark answer, each stated claim cites bundle evidence; numbers cite graph facts; path claims cite a path"
  ) {
    var stated = 0
    var numeric = 0
    var pathClaims = 0
    val problems = P9Bench.items.flatMap { it =>
      val o = P9Kit.ask(P9Kit.sample(), it.question, constraints = it.constraints)
      val byId = P9Kit.itemsById(o)
      P9Kit.stated(o).flatMap { c =>
        stated += 1
        val items = c.evidenceIds.flatMap(byId.get)
        val graph = items.filter(_.evidenceType.isGraphFact)
        val num = P9Kit.numbersIn(c.text).nonEmpty
        val path = "(?i)coauthorship path|\\bpath of\\b|\\bhops?\\b".r.findFirstIn(c.text).isDefined
        if (num) numeric += 1
        if (path) pathClaims += 1
        Vector(
          Option.when(c.evidenceIds.isEmpty)(s"${it.id} ${c.claimId}: no evidence ID"),
          Option.when(items.size != c.evidenceIds.size)(
            s"${it.id} ${c.claimId}: cites an ID outside the bundle"
          ),
          Option.when(num && graph.isEmpty)(
            s"${it.id} ${c.claimId}: number without graph evidence: ${c.text.take(100)}"
          ),
          Option.when(path && !items.exists(_.evidenceType == EvidenceType.GRAPH_PATH))(
            s"${it.id} ${c.claimId}: path claim without a GRAPH_PATH item"
          )
        ).flatten
      }
    }
    println(
      P9Kit.provenance(
        "P9GateClaimsSpec.G3a",
        s"items=${P9Bench.items.size} statedClaims=$stated numericClaims=$numeric pathClaims=$pathClaims problems=${problems.size}"
      )
    )
    assertEquals(problems, Vector.empty)
  }

  test(
    "G3b OBSERVATION (rag-engineer, LOW, P9-F10): numbers in answer summaries that no stated claim carries (gap notes)"
  ) {
    var untraced = 0
    P9Bench.items.foreach { it =>
      val o = P9Kit.ask(P9Kit.sample(), it.question, constraints = it.constraints)
      if (!o.abstained) {
        val carried =
          P9Kit.stated(o).flatMap(c => P9Kit.numbersIn(c.text)).toSet ++ P9Kit.numbersIn(
            AnswerAssembler.Glossary
          )
        val extra = P9Kit.numbersIn(o.response.answer.summary).filterNot(carried)
        if (extra.nonEmpty) {
          untraced += 1
          println(
            s"P9-WO-02 OBSERVATION G3b ${it.id}: summary numbers without a claim: ${extra.distinct.mkString(",")} (gaps: ${o.gaps.mkString(" | ").take(240)})"
          )
        }
      }
    }
    println(
      P9Kit.provenance("P9GateClaimsSpec.G3b", s"answersWithUntracedSummaryNumbers=$untraced")
    )
  }

  test(
    "G3c OBSERVATION (rag-engineer, LOW, P9-F14): a ranking whose values all tie is stated with rank positions and no tie note"
  ) {
    val o = P9Kit.ask(
      P9Kit.sample(),
      "Who are the strongest bridges between collaboration communities between 1996 and 2009?"
    )
    val r = P9Kit.facts(o).collectFirst { case (_, x: RankingFact) => x }.get
    val allTied = r.entries.map(_.value).distinct.size == 1
    val tieNoted = "(?i)\\btie".r.findFirstIn(o.response.answer.summary).isDefined
    println(
      s"P9-WO-02 OBSERVATION G3c metric=${r.metric} values=${r.entries.map(_.value).distinct.mkString(",")} allTied=$allTied tieNoted=$tieNoted complete=${r.complete} " +
        s"stated='${P9Kit.verified(o).headOption.map(_.text.take(160)).getOrElse("")}'"
    )
    assert(
      allTied,
      "the sample's stored bridgeScore values in 1996-2009 are expected to tie (labels)"
    )
  }

  /** The local model's claims plus `extra`, built from the synthesis input. */
  private def withExtra(extra: SynthesisInput => Vector[ClaimDraft]): ScriptedModel =
    ScriptedModel.synthesis { r =>
      val in = Contracts.parse[SynthesisInput](r.inputJson).toOption.get
      val good =
        Contracts.parse[SynthesisOutput](ScriptedModel.Local(r).toOption.get).toOption.get.claims
      Right(ScholarPickler.write(SynthesisOutput(good ++ extra(in))))
    }

  private def idOf(in: SynthesisInput)(p: EvidenceFact => Boolean): String =
    in.graphEvidence.find(v => p(v.fact)).get.evidenceId

  private def identityOf(in: SynthesisInput, rid: String): String =
    idOf(in) { case f: IdentityFact => f.researcherId == rid; case _ => false }

  private def pathOf(in: SynthesisInput): String = idOf(in) {
    case _: PathFact => true; case _ => false
  }

  private def who(rid: String, n: String) =
    ClaimAssertion(AssertionKind.IDENTITY, researcherId = Some(rid), value = Some(n))

  private def statusOfExtra(o: RagOutcome, n: Int): Vector[(String, VerificationStatus)] =
    o.claims.takeRight(n).map(c => (c.draft.text, c.status))

  test(
    "G4a: controls: an unasserted digit, a wrong asserted value and an invented evidence ID are removed and labelled"
  ) {
    val model = withExtra { in =>
      Vector(
        ClaimDraft(
          "Randal E. Bryant has 200 distinct coauthors.",
          Vector(identityOf(in, bryant)),
          Vector(who(bryant, "Randal E. Bryant"))
        ),
        ClaimDraft(
          "In 1996-2009, Randal E. Bryant has 7 distinct coauthors.",
          Vector(idOf(in) { case m: MetricFact => m.researcherId == bryant; case _ => false }),
          Vector(
            ClaimAssertion(
              AssertionKind.METRIC,
              Some(bryant),
              metric = Some("DISTINCT_COAUTHOR_COUNT"),
              window = Some("1996-2009"),
              value = Some("7")
            )
          )
        ),
        ClaimDraft(
          "Sanjit A. Seshia is the strongest bridge.",
          Vector("ev-metric-record-" + "f" * 32),
          Vector.empty
        )
      )
    }
    val o = P9Kit.ask(P9Kit.sample(), pathQuestion, model)
    assert(!o.abstained, o.abstentionReason.toString)
    assertEquals(
      statusOfExtra(o, 3).map(_._2),
      Vector(
        VerificationStatus.UNSUPPORTED,
        VerificationStatus.CONFLICTING,
        VerificationStatus.UNSUPPORTED
      )
    )
    o.response.claims.takeRight(3).foreach { c =>
      assertEquals(c.text, AnswerAssembler.Removed)
      assert(c.uncertainty.exists(_.nonEmpty))
    }
    assert(o.response.answer.summary.contains("Removed claims: 3"), o.response.answer.summary)
    assert("\\b200\\b".r.findFirstIn(o.response.answer.summary).isEmpty, o.response.answer.summary)
    assert(!o.response.answer.summary.contains("strongest bridge"), o.response.answer.summary)
  }

  test(
    "G4b DEFECT (rag-engineer, HIGH, P9-F01): claim text is not bound to its assertions: a false relation, an invented ID or a number in words is VERIFIED by one identity assertion"
  ) {
    val texts = Vector(
      "Randal E. Bryant and Sanjit A. Seshia have never collaborated.",
      "Randal E. Bryant is the strongest bridge between collaboration communities.",
      "Randal E. Bryant is in community comm-v1:00000000000000000000000000000000.",
      "Randal E. Bryant has two hundred distinct coauthors."
    )
    val model = withExtra { in =>
      texts.map(t =>
        ClaimDraft(
          t,
          Vector(pathOf(in), identityOf(in, bryant)),
          Vector(who(bryant, "Randal E. Bryant"))
        )
      )
    }
    val o = P9Kit.ask(P9Kit.sample(), pathQuestion, model)
    assert(!o.abstained, o.abstentionReason.toString)
    val got = statusOfExtra(o, texts.size)
    got.foreach((t, s) => println(s"P9-WO-02 G4b status=$s text='$t'"))
    val verifiedFalse = got.filter(_._2 == VerificationStatus.VERIFIED)
    val inSummary = texts.filter(o.response.answer.summary.contains)
    assert(
      verifiedFalse.isEmpty,
      s"VERIFIED unsupported claims (stated in the summary: ${inSummary.size}):\n" + verifiedFalse
        .map(_._1)
        .mkString("\n")
    )
  }

  test(
    "G4c DEFECT (rag-engineer, MEDIUM, P9-F06): a claim with no assertion that contradicts its cited path evidence is kept as PARTIALLY_SUPPORTED"
  ) {
    val text = "Randal E. Bryant and Sanjit A. Seshia have never collaborated."
    val o = P9Kit.ask(
      P9Kit.sample(),
      pathQuestion,
      withExtra(in => Vector(ClaimDraft(text, Vector(pathOf(in)), Vector.empty)))
    )
    val (t, s) = statusOfExtra(o, 1).head
    println(s"P9-WO-02 G4c status=$s kept in summary=${o.response.answer.summary.contains(text)}")
    assert(
      s == VerificationStatus.UNSUPPORTED || s == VerificationStatus.CONFLICTING,
      s"'$t' is $s and stated in the answer as '[partially supported]'"
    )
  }

  test(
    "G4d: a number cited only to semantic context never verifies, and a hop count against a found path conflicts"
  ) {
    val model = withExtra { in =>
      val sem = in.semanticContext.toVector.flatMap(_.hits).map(_.evidenceId).take(1)
      Vector(
        ClaimDraft(
          "In 1996-2009, Randal E. Bryant has 2 distinct coauthors.",
          sem,
          Vector(
            ClaimAssertion(
              AssertionKind.METRIC,
              Some(bryant),
              metric = Some("DISTINCT_COAUTHOR_COUNT"),
              window = Some("1996-2009"),
              value = Some("2")
            )
          )
        ),
        ClaimDraft(
          "In 1996-2009, Randal E. Bryant and Sanjit A. Seshia are 3 hops apart.",
          Vector(pathOf(in)),
          Vector(
            ClaimAssertion(
              AssertionKind.PATH_LENGTH,
              Some(bryant),
              Some(seshia),
              window = Some("1996-2009"),
              value = Some("3")
            )
          )
        )
      )
    }
    val o = P9Kit.ask(P9Kit.sample(), pathQuestion, model)
    val got = statusOfExtra(o, 2).map(_._2)
    assert(
      Set(VerificationStatus.UNSUPPORTED, VerificationStatus.CONFLICTING)(got.head),
      got.toString
    )
    assertEquals(got(1), VerificationStatus.CONFLICTING)
  }

  test(
    "G4e: every removed claim keeps its evidence IDs and states why in uncertainty; VERIFIED claims carry the run"
  ) {
    val model = withExtra(in =>
      Vector(
        ClaimDraft(
          "Randal E. Bryant has 9999 papers.",
          Vector(identityOf(in, bryant)),
          Vector(who(bryant, "Randal E. Bryant"))
        )
      )
    )
    val o = P9Kit.ask(P9Kit.sample(), pathQuestion, model)
    val removed = o.response.claims.filter(_.text == AnswerAssembler.Removed)
    assertEquals(removed.size, 1)
    assert(
      removed.head.evidenceIds.nonEmpty && removed.head.uncertainty.exists(
        _.contains("UNSUPPORTED")
      )
    )
    P9Kit
      .verified(o)
      .foreach(c => assert(c.uncertainty.exists(_.contains(P9Oracle.Run)), c.toString))
    assert(Contracts.write(o.response).isRight)
  }
}
