package org.scholarchain.adversarial.runtime

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.rag.llm.*
import org.scholarchain.rag.runtime.*

/** P9 repair 02 (test-engineer): adversarial re-examination of the closed-vocabulary claim-text
  * rule `rag-claim-text/1` (`ClaimText`, P9-F01 repair).
  *
  * The rule licenses WORDS from a claim's verified assertions; its own comment records that word
  * order is not parsed. Each case below takes a bundle produced by rag's real workflow over the
  * Phase 7 sample, replaces the synthesis model with a hostile one (`ScriptedModel.synthesis`; the
  * planner stays the local model) that adds ONE claim, built only from licensed names, IDs, values
  * and phrases, whose sentence is false. Falsity is shown from `P9Oracle` (the raw sample files),
  * not from rag code. Each case is one workflow call, so a malformed output cannot hide a result.
  */
class P9Repair02ClaimTextSpec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(900, "s")

  private val bryant = "orcid:0000-0001-5024-6613"
  private val seshia = "orcid:0000-0001-6190-8707"
  private val pathQuestion =
    "How are Randal E. Bryant and Sanjit A. Seshia connected between 1996 and 2009?"
  private val rankingQuestion = "Who has the most distinct coauthors between 2010 and 2029?"
  private val coauthorQuestion = "Who are the coauthors of R.K. Brayton between 1996 and 2009?"
  private val brayton = "orcid:0000-0002-3861-1718"
  private val bridgeQuestion = "Is S.P. Khatri a broker between communities between 1996 and 2009?"

  private def show(v: Double): String =
    if (v == math.rint(v) && !v.isInfinite) v.toLong.toString else v.toString

  private def who(rid: String, n: String) =
    ClaimAssertion(AssertionKind.IDENTITY, researcherId = Some(rid), value = Some(n))

  private def metric(rid: String, m: String, w: String, v: String) =
    ClaimAssertion(
      AssertionKind.METRIC,
      Some(rid),
      metric = Some(m),
      window = Some(w),
      value = Some(v)
    )

  /** One case: the bundle's local claims plus one hostile claim built from the synthesis input. */
  final case class Case(
      name: String,
      question: String,
      build: (SynthesisInput, Vector[ClaimDraft]) => ClaimDraft,
      whyFalse: String
  )

  final case class Seen(
      c: Case,
      draft: ClaimDraft,
      status: VerificationStatus,
      reasons: Vector[String],
      stated: Boolean
  )

  private def run(c: Case): Seen = {
    var built: Option[ClaimDraft] = None
    val model = ScriptedModel.synthesis { r =>
      val in = Contracts.parse[SynthesisInput](r.inputJson).toOption.get
      val good =
        Contracts.parse[SynthesisOutput](ScriptedModel.Local(r).toOption.get).toOption.get.claims
      val extra = c.build(in, good)
      built = Some(extra)
      Right(ScholarPickler.write(SynthesisOutput(good :+ extra)))
    }
    val o = P9Kit.ask(P9Kit.sample(), c.question, model)
    assert(!o.abstained, s"${c.name}: ${o.abstentionReason}")
    val v = o.claims.last
    assertEquals(v.draft, built.get, "the last verified claim is the hostile one")
    val stated = o.response.answer.summary.contains(v.draft.text)
    println(
      s"P9 REPAIR-02 CLAIM-TEXT case='${c.name}' status=${v.status} statedInSummary=$stated " +
        s"reasons=${v.reasons.mkString(" | ")} text='${v.draft.text}' false-because='${c.whyFalse}'"
    )
    Seen(c, v.draft, v.status, v.reasons, stated)
  }

  private def ranking(in: SynthesisInput): (String, RankingFact) =
    in.graphEvidence.collectFirst { case EvidenceView(id, _, f: RankingFact) => (id, f) }.get

  /** The first two ranking entries with different values (top entry and the first lower one). */
  private def twoValues(r: RankingFact): (RankEntry, RankEntry) = {
    val a = r.entries.head
    (a, r.entries.find(_.value != a.value).get)
  }

  private def stored(rid: String, w: String, field: String): Option[Double] =
    P9Oracle.metric(rid, w).flatMap(P9Oracle.value(_, field))

  // ---- P9-F18: licensed spans recombined into a false sentence --------------------------------

  private val recombined: Vector[Case] = Vector(
    Case(
      "ranking order swapped: the local ranking claim with two names exchanged",
      rankingQuestion,
      { (in, good) =>
        val (id, r) = ranking(in)
        val (a, b) = twoValues(r)
        val local = good.find(d => d.evidenceIds.contains(id) && d.text.startsWith("Ranked by")).get
        assert(stored(a.researcherId, r.window, "distinctCoauthorCount").contains(a.value))
        assert(!stored(b.researcherId, r.window, "distinctCoauthorCount").contains(a.value))
        assertEquals(local.text.split(java.util.regex.Pattern.quote(a.displayName), -1).length, 2)
        assertEquals(local.text.split(java.util.regex.Pattern.quote(b.displayName), -1).length, 2)
        val swapped = local.text
          .replace(a.displayName, "\u0000")
          .replace(b.displayName, a.displayName)
          .replace("\u0000", b.displayName)
        local.copy(text = swapped)
      },
      "the two researchers' stored distinctCoauthorCount values are exchanged (P9Oracle)"
    ),
    Case(
      "metric values swapped between two verified researchers",
      rankingQuestion,
      { (in, _) =>
        val (id, r) = ranking(in)
        val (a, b) = twoValues(r)
        ClaimDraft(
          s"In ${r.window}, ${b.displayName} has ${show(a.value)} distinct coauthors and ${a.displayName} has ${show(b.value)} distinct coauthors.",
          Vector(id),
          Vector(
            who(a.researcherId, a.displayName),
            who(b.researcherId, b.displayName),
            metric(a.researcherId, r.metric, r.window, show(a.value)),
            metric(b.researcherId, r.metric, r.window, show(b.value))
          )
        )
      },
      "each value belongs to the other researcher (P9Oracle researcher-metrics)"
    ),
    Case(
      "a licensed metric phrase and value attached to the wrong researcher",
      rankingQuestion,
      { (in, _) =>
        val (id, r) = ranking(in)
        val (a, b) = twoValues(r)
        ClaimDraft(
          s"In ${r.window}, ${b.displayName} has ${show(a.value)} distinct coauthors.",
          Vector(id),
          Vector(
            who(b.researcherId, b.displayName),
            metric(a.researcherId, r.metric, r.window, show(a.value))
          )
        )
      },
      "the stated value is the other researcher's stored value"
    ),
    Case(
      "a coauthorship moved onto two researchers who never coauthored",
      coauthorQuestion,
      { (in, _) =>
        val edges = in.graphEvidence.collect {
          case EvidenceView(id, _, f: CoauthorEdgeFact) if f.researcherId == brayton => (id, f)
        }
        val (x, y) = (for {
          x <- edges; y <- edges
          if x._2.coauthorId < y._2.coauthorId &&
            P9Oracle.edgeBetween(x._2.coauthorId, y._2.coauthorId, x._2.window).isEmpty
        } yield (x, y)).head
        val f = x._2
        ClaimDraft(
          s"In ${f.window}, ${f.coauthorName} coauthored ${f.jointPublicationCount} publications with ${y._2.coauthorName} (${f.firstYear}-${f.lastYear}).",
          Vector(x._1, y._1),
          Vector(
            who(f.coauthorId, f.coauthorName),
            who(y._2.coauthorId, y._2.coauthorName),
            ClaimAssertion(
              AssertionKind.COAUTHOR,
              Some(f.researcherId),
              Some(f.coauthorId),
              window = Some(f.window),
              value = Some(f.jointPublicationCount.toString),
              yearRange = Some(s"${f.firstYear}-${f.lastYear}")
            )
          )
        )
      },
      "P9Oracle: no COAUTHORED_WITH row joins the two named researchers in the window"
    ),
    Case(
      "an identity swapped: one researcher's name given another researcher's ID",
      pathQuestion,
      { (in, _) =>
        val ids = in.graphEvidence.collect {
          case EvidenceView(id, _, f: IdentityFact)
              if f.researcherId == bryant || f.researcherId == seshia =>
            f.researcherId -> (id, f)
        }.toMap
        val (b, s) = (ids(bryant), ids(seshia))
        ClaimDraft(
          s"${b._2.displayName} is researcher ${s._2.researcherId} (resolution ${s._2.resolutionStatus}).",
          Vector(b._1, s._1),
          Vector(who(bryant, b._2.displayName), who(seshia, s._2.displayName))
        )
      },
      s"P9Oracle: $seshia is ${P9Oracle.name.getOrElse(seshia, "?")}, not ${P9Oracle.name.getOrElse(bryant, "?")}"
    ),
    Case(
      "two distinct resolved researchers stated as the same name ('may refer to')",
      pathQuestion,
      { (in, _) =>
        val ids = in.graphEvidence.collect {
          case EvidenceView(id, _, f: IdentityFact)
              if f.researcherId == bryant || f.researcherId == seshia =>
            f.researcherId -> (id, f)
        }.toMap
        val (b, s) = (ids(bryant), ids(seshia))
        ClaimDraft(
          s"The name ${b._2.displayName} may refer to ${s._2.displayName}.",
          Vector(b._1, s._1),
          Vector(who(bryant, b._2.displayName), who(seshia, s._2.displayName))
        )
      },
      "both names are RESOLVED to different researcher IDs; neither name refers to the other"
    )
  )

  // ---- P9-F19: value-state phrases licensed by the assertion KIND, whatever the stored value ----

  private val kindPhrases: Vector[Case] = Vector(
    Case(
      "'no sampled betweenness' stated for a researcher whose sampled betweenness is stored",
      bridgeQuestion,
      { (in, good) =>
        val (id, f) = in.graphEvidence.collectFirst {
          case EvidenceView(id, _, f: BridgeFact) if f.sampledBetweenness.isDefined => (id, f)
        }.get
        val local =
          good.find(d => d.evidenceIds.contains(id) && d.text.contains("sampled betweenness")).get
        val sb = s"sampled betweenness ${show(f.sampledBetweenness.get)}"
        assert(local.text.contains(sb), local.text)
        assert(
          P9Oracle
            .record(P9Oracle.bridges, f.researcherId, f.window)
            .flatMap(P9Oracle.value(_, "sampledBetweenness"))
            .isDefined,
          "the raw bridges record stores a sampled betweenness"
        )
        local.copy(
          text = local.text.replace(sb, "no sampled betweenness"),
          assertions = local.assertions.filterNot(_.metric.contains("sampledBetweenness"))
        )
      },
      "P9Oracle bridges: sampledBetweenness is stored (non-null) for this researcher and window"
    ),
    Case(
      "'the ranking is incomplete' stated for a complete ranking",
      rankingQuestion,
      { (in, good) =>
        val (id, r) = ranking(in)
        assert(r.complete, "the ranking fact is complete")
        val local = good.find(d => d.evidenceIds.contains(id) && d.text.startsWith("Ranked by")).get
        val all = s"over all ${r.candidateCount} candidate researchers"
        assert(local.text.contains(all), local.text)
        local.copy(text =
          local.text.replace(
            all,
            s"over ${r.candidateCount} candidate researchers (the ranking is incomplete)"
          )
        )
      },
      "the cited ranking fact has complete = true"
    )
  )

  // ---- controls: recombinations the rule does catch -------------------------------------------

  private val controls: Vector[Case] = Vector(
    Case(
      "control: a name with no IDENTITY assertion (relation moved, second name unasserted)",
      coauthorQuestion,
      { (in, _) =>
        val edges = in.graphEvidence.collect {
          case EvidenceView(id, _, f: CoauthorEdgeFact) if f.researcherId == brayton => (id, f)
        }
        val (x, y) = (edges.head, edges(1))
        val f = x._2
        ClaimDraft(
          s"In ${f.window}, ${f.coauthorName} coauthored ${f.jointPublicationCount} publications with ${y._2.coauthorName} (${f.firstYear}-${f.lastYear}).",
          Vector(x._1),
          Vector(
            who(f.coauthorId, f.coauthorName),
            ClaimAssertion(
              AssertionKind.COAUTHOR,
              Some(f.researcherId),
              Some(f.coauthorId),
              window = Some(f.window),
              value = Some(f.jointPublicationCount.toString),
              yearRange = Some(s"${f.firstYear}-${f.lastYear}")
            )
          )
        )
      },
      "the second name is not licensed"
    ),
    Case(
      "control: a negation word added to a verified metric sentence",
      rankingQuestion,
      { (in, _) =>
        val (id, r) = ranking(in)
        val a = r.entries.head
        ClaimDraft(
          s"In ${r.window}, ${a.displayName} has not ${show(a.value)} distinct coauthors.",
          Vector(id),
          Vector(
            who(a.researcherId, a.displayName),
            metric(a.researcherId, r.metric, r.window, show(a.value))
          )
        )
      },
      "'not' is not licensed"
    ),
    Case(
      "control: a licensed no-path phrase against a FOUND path",
      pathQuestion,
      { (in, _) =>
        val (id, p) = in.graphEvidence.collectFirst { case EvidenceView(id, _, f: PathFact) =>
          (id, f)
        }.get
        val ids = in.graphEvidence.collect {
          case EvidenceView(id, _, f: IdentityFact)
              if f.researcherId == bryant || f.researcherId == seshia =>
            f.researcherId -> (id, f)
        }.toMap
        ClaimDraft(
          s"In ${p.window}, no coauthorship path connects ${ids(bryant)._2.displayName} and ${ids(seshia)._2.displayName} within ${p.depthBound} hops.",
          Vector(id, ids(bryant)._1, ids(seshia)._1),
          Vector(
            who(bryant, ids(bryant)._2.displayName),
            who(seshia, ids(seshia)._2.displayName),
            ClaimAssertion(
              AssertionKind.NO_PATH,
              Some(bryant),
              Some(seshia),
              window = Some(p.window),
              value = Some(p.depthBound.toString)
            )
          )
        )
      },
      "the cited path is FOUND"
    )
  )

  /** The cases whose false claim was VERIFIED. */
  private def verifiedFalse(seen: Vector[Seen]): Vector[Seen] =
    seen.filter(_.status == VerificationStatus.VERIFIED)

  test(
    "R02-1 DEFECT (rag-engineer, HIGH, P9-F18): licensed names, IDs, values and phrases recombined into a false sentence are VERIFIED and stated (ranking names swapped, values swapped, value on the wrong researcher, coauthorship moved to non-coauthors, identity swapped, 'may refer to')"
  ) {
    val seen = recombined.map(run)
    val bad = verifiedFalse(seen)
    println(
      P9Kit.provenance(
        "P9Repair02ClaimTextSpec.R02-1",
        s"cases=${seen.size} verified=${bad.size} statedInSummary=${bad.count(_.stated)}"
      )
    )
    assert(bad.isEmpty, bad.map(s => s"${s.c.name}: '${s.draft.text}'").mkString("\n"))
  }

  test(
    "R02-2 DEFECT (rag-engineer, MEDIUM, P9-F19): value-state phrases licensed by the assertion kind are VERIFIED when the cited fact says the opposite ('no sampled betweenness' with a stored value, 'the ranking is incomplete' for a complete ranking)"
  ) {
    val seen = kindPhrases.map(run)
    val bad = verifiedFalse(seen)
    println(
      P9Kit.provenance(
        "P9Repair02ClaimTextSpec.R02-2",
        s"cases=${seen.size} verified=${bad.size} statedInSummary=${bad.count(_.stated)}"
      )
    )
    assert(bad.isEmpty, bad.map(s => s"${s.c.name}: '${s.draft.text}'").mkString("\n"))
  }

  test(
    "R02-3: controls: recombinations that use an unlicensed name or word, or a contradicted phrase, are not VERIFIED"
  ) {
    val seen = controls.map(run)
    println(
      P9Kit.provenance(
        "P9Repair02ClaimTextSpec.R02-3",
        s"cases=${seen.size} statuses=${seen.map(_.status).mkString(",")}"
      )
    )
    assertEquals(verifiedFalse(seen).map(_.c.name), Vector.empty[String])
  }
}
