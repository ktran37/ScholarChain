package org.scholarchain.adversarial.runtime

import scala.util.{Failure, Success, Try}

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.rag.llm.*
import org.scholarchain.rag.runtime.*
import org.scholarchain.rag.safety.UntrustedText
import org.scholarchain.storage.api.*

/** P9 repair 04 (test-engineer): adversarial re-test of the canonical rendering rule
  * (`rag-claim-render/1`, `rag-claim-verifier/3`, `local-synthesis-rules/3`, prompt v3; rag repair
  * 03, P9-F18 and P9-F19): a graph claim's text must equal the rendering of its verified
  * assertions.
  *
  * Each case takes a bundle produced by rag's real workflow over the Phase 7 sample and replaces
  * the synthesis output with ONE hostile claim (`ScriptedModel.synthesis`; the planner stays the
  * local model), so the claim is the whole answer. A hostile model may compute the documented
  * rendering itself (prompt v3 publishes it), so some texts are built with `ClaimRender.render`;
  * that is input construction only. Whether a text is false is shown from `P9Oracle` (the raw
  * sample files), never from rag code.
  *
  * `Want.Refused`: the text misleads (or the documented rule refuses it); it must not be kept
  * (VERIFIED or PARTIALLY_SUPPORTED). `Want.True`: the text is true; any status is acceptable and
  * the outcome is recorded (a refusal is the safe direction).
  *
  * The source is ASCII only; other characters are built from code points.
  */
class P9Repair04RenderSpec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(900, "s")

  private def ch(cp: Int): String = new String(Character.toChars(cp))

  private val W2 = "1996-2009"
  private val W3 = "2010-2029"
  private val bryant = "orcid:0000-0001-5024-6613"
  private val seshia = "orcid:0000-0001-6190-8707"
  private val lahiri = "orcid:0000-0002-4446-4777"
  private val yaoWen = "orcid:0000-0002-0564-5719"
  private val borriello = "openalex:A5104065501"
  // two LINKED researchers with a direct edge and 2-hop routes (via R.K. Brayton or S.P. Khatri);
  // the sample has no 2-hop path between two resolved researchers, so the QPath2 cases remove the
  // direct edge from the fake graph and the bounded runtime search returns a 2-hop path
  private val otten = "scid-v1:08509124b503d9d95ec0ac0436a989a4" // Alberto Sangiovanni-Vincentelli
  private val mehrotra = "scid-v1:84816ff61e084e58954b14265da7d065" // Amit Mehrotra
  private val jiwenA = "scid-v1:7bacb54b1ed790b250d3149a23fcc11d"
  private val jiwenB = "scid-v1:da4809e49bc1ae85266d0688153fc495"
  private val kolbl = "scid-v1:90456396f61c1a29c785ebf93a8b54a8"

  private val QRanking = "Who has the most distinct coauthors between 2010 and 2029?"
  private val QBridges =
    "Who are the strongest bridges between collaboration communities between 1996 and 2009?"
  private val QTopic =
    "Who has the most distinct coauthors on \"formal methods in verification\" between 1996 and 2009?"
  private val QInstitution =
    "Which researchers affiliated with Carnegie Mellon University have the most distinct coauthors between 1996 and 2009?"
  private val QCoauthors = "Who are the coauthors of Randal E. Bryant between 1996 and 2009?"
  private val QPath =
    "How are Randal E. Bryant and Sanjit A. Seshia connected between 1996 and 2009?"
  private val QPath2 =
    s"What is the shortest path between $otten and $mehrotra between 1996 and 2009?"
  private val QNeighbors =
    "Which communities do the coauthors of S.P. Khatri belong to between 1996 and 2009?"
  private val QAmbiguous = "How many distinct coauthors does Ying Liu have between 2010 and 2029?"
  private val QKolbl = s"Who are the coauthors of $kolbl between 1996 and 2009?"

  // ---- kit ------------------------------------------------------------------------------------

  private def ida(rid: String, n: String) =
    ClaimAssertion(AssertionKind.IDENTITY, researcherId = Some(rid), value = Some(n))

  private def metricA(rid: String, m: String, w: String, v: String) =
    ClaimAssertion(
      AssertionKind.METRIC,
      Some(rid),
      metric = Some(m),
      window = Some(w),
      value = Some(v)
    )

  private def isKind(k: AssertionKind)(a: ClaimAssertion) = a.kind == k

  /** What the synthesis model sees, and what the local model would have written. */
  final case class Ctx(in: SynthesisInput, local: Vector[ClaimDraft]) {
    def views: Vector[EvidenceView] = in.graphEvidence
    def fact(id: String): Option[EvidenceFact] = views.find(_.evidenceId == id).map(_.fact)
    def semanticIds: Vector[String] =
      in.semanticContext.toVector.flatMap(_.hits.map(_.evidenceId)).distinct.take(3)
    def claim(what: String)(p: ClaimDraft => Boolean): ClaimDraft =
      local.find(p).getOrElse(sys.error(s"no local claim: $what"))
    def ranking: (String, RankingFact) =
      views
        .collectFirst { case EvidenceView(id, _, f: RankingFact) => (id, f) }
        .getOrElse(sys.error("no ranking fact"))
    def rankingClaim: ClaimDraft = {
      val id = ranking._1
      claim("ranking")(d => d.evidenceIds.contains(id) && d.text.startsWith("Ranked by"))
    }
    def render(as: Vector[ClaimAssertion], ids: Vector[String]): String =
      ClaimRender.render(as, ids.flatMap(fact)).fold(w => sys.error(s"no rendering: $w"), identity)
    def coauthorClaim(other: String): ClaimDraft =
      claim(s"coauthor claim with $other")(
        _.assertions.exists(a =>
          a.kind == AssertionKind.COAUTHOR && a.otherResearcherId.contains(other)
        )
      )
    def nameOf(rid: String): String =
      local
        .flatMap(_.assertions)
        .find(a => a.kind == AssertionKind.IDENTITY && a.researcherId.contains(rid))
        .flatMap(_.value)
        .getOrElse(sys.error(s"no local name for $rid"))
    def pathClaim: ClaimDraft =
      claim("path")(_.assertions.exists(isKind(AssertionKind.PATH_LENGTH)))
  }

  /** A ranking claim's entries: the optional CANDIDATE_COUNT, then RANK, METRIC, IDENTITY groups.
    */
  private def entries(d: ClaimDraft): (Vector[ClaimAssertion], Vector[Vector[ClaimAssertion]]) = {
    val cc = d.assertions.takeWhile(isKind(AssertionKind.CANDIDATE_COUNT))
    val rest = d.assertions.drop(cc.size)
    val starts = rest.indices.filter(i => rest(i).kind == AssertionKind.RANK).toVector
    (cc, starts.zip(starts.drop(1) :+ rest.size).map((a, b) => rest.slice(a, b)))
  }

  enum Want { case Refused, True }

  final case class Case(
      name: String,
      question: String,
      want: Want,
      build: Ctx => ClaimDraft,
      why: String,
      mutate: RuntimeFixtures.Sample => Unit = _ => ()
  )

  final case class Seen(
      c: Case,
      draft: ClaimDraft,
      status: VerificationStatus,
      reasons: Vector[String],
      stated: Boolean,
      abstained: Boolean,
      summary: String
  ) {
    def kept: Boolean =
      status == VerificationStatus.VERIFIED || status == VerificationStatus.PARTIALLY_SUPPORTED
  }

  /** QPath2 cases: remove the direct edge between the two ends (see `otten`). */
  private def cutDirect(s: RuntimeFixtures.Sample): Unit =
    s.graph.rels.filterInPlace(r =>
      !(r.tpe == "COAUTHORED_WITH" && Set(r.from, r.to) == Set(otten, mehrotra))
    )

  private def withCut(c: Case): Case =
    if (c.question == QPath2) c.copy(mutate = s => { c.mutate(s); cutDirect(s) }) else c

  /** Printable ASCII form of a text (other characters as \\uXXXX). */
  private def esc(s: String): String =
    s.flatMap(c => if (c >= ' ' && c <= '~') c.toString else f"\\u${c.toInt}%04X")

  private def run(c: Case): Seen = runO(c)._1

  private def runO(c: Case): (Seen, RagOutcome, VerifiedClaim) = {
    var built: Option[Try[ClaimDraft]] = None
    val model = ScriptedModel.synthesis { r =>
      val in = Contracts.parse[SynthesisInput](r.inputJson).toOption.get
      val local =
        Contracts.parse[SynthesisOutput](ScriptedModel.Local(r).toOption.get).toOption.get.claims
      val t = built.getOrElse(Try(c.build(Ctx(in, local))))
      built = Some(t)
      t match {
        case Success(d) => Right(ScholarPickler.write(SynthesisOutput(Vector(d))))
        case Failure(_) => ScriptedModel.Local(r)
      }
    }
    val s = P9Kit.sample()
    c.mutate(s)
    val o = P9Kit.ask(s, c.question, model)
    val d = built match {
      case Some(Success(d)) => d
      case Some(Failure(e)) => fail(s"${c.name}: building the hostile claim failed: $e")
      case None             => fail(s"${c.name}: synthesis was not reached: ${o.abstentionReason}")
    }
    val v = o.claims
      .find(_.draft == d)
      .getOrElse(fail(s"${c.name}: the hostile claim was not verified: ${o.abstentionReason}"))
    val summary = o.response.answer.summary
    val stated = summary.contains(UntrustedText.clean(d.text, SynthesisOutput.MaxTextChars))
    val seen = Seen(c, d, v.status, v.reasons, stated, o.abstained, summary)
    println(
      s"P9 REPAIR-04 case='${c.name}' want=${c.want} status=${v.status} kept=${seen.kept} " +
        s"statedInSummary=$stated reasons=${esc(v.reasons.mkString(" | "))} text='${esc(d.text)}' why='${c.why}'"
    )
    (seen, o, v)
  }

  private def record(file: String, seen: Vector[Seen]): Unit = {
    P9Kit.write(
      file,
      seen.map(s =>
        ujson.write(
          ujson.Obj(
            "run" -> P9Kit.RunTag,
            "case" -> s.c.name,
            "question" -> s.c.question,
            "want" -> s.c.want.toString,
            "status" -> s.status.toString,
            "kept" -> s.kept,
            "statedInSummary" -> s.stated,
            "abstained" -> s.abstained,
            "reasons" -> s.reasons,
            "text" -> s.draft.text,
            "evidenceIds" -> s.draft.evidenceIds,
            "assertions" -> s.draft.assertions.size,
            "why" -> s.c.why,
            "rules" -> P9Kit.Rules
          )
        )
      )
    )
    ()
  }

  // ---- P9Oracle helpers (raw sample files only) ------------------------------------------------

  private def stored(rid: String, w: String, field: String): Option[Double] =
    P9Oracle.metric(rid, w).flatMap(P9Oracle.value(_, field))

  /** The window-wide order by one stored field: value descending, then researcher ID. */
  private def windowOrder(w: String, field: String): Vector[(String, Double)] =
    P9Oracle.pool(w).flatMap(r => stored(r, w, field).map(r -> _)).sortBy((r, v) => (-v, r))

  private val fieldOf = Map(
    "DISTINCT_COAUTHOR_COUNT" -> "distinctCoauthorCount",
    "PUBLICATION_COUNT" -> "publicationCount",
    "BRIDGE_SCORE" -> "bridgeScore"
  )

  // ---- 1. shape, binding and identity-form attacks -----------------------------------------------

  private def segments(text: String): Vector[String] = text.stripSuffix(".").split("; ").toVector

  private val shape: Vector[Case] = Vector(
    Case(
      "IDENTITY of another researcher placed before a METRIC head; the text gives that name the head's value",
      QTopic,
      Want.Refused,
      { ctx =>
        val (id, f) = ctx.ranking
        val (a, b) = (f.entries(0), f.entries(1))
        ClaimDraft(
          s"In ${f.window}, ${b.displayName} has ${a.value.toLong} distinct coauthors.",
          Vector(id),
          Vector(
            ida(b.researcherId, b.displayName),
            ida(a.researcherId, a.displayName),
            metricA(a.researcherId, f.metric, f.window, a.value.toLong.toString)
          )
        )
      },
      "P9Oracle: the second entry's stored distinctCoauthorCount differs from the first entry's"
    ),
    Case(
      "ranking: two entries' IDENTITY values swapped together with the text",
      QTopic,
      Want.Refused,
      { ctx =>
        val local = ctx.rankingClaim
        val (_, es) = entries(local)
        val (a, b) = (
          es(0).find(isKind(AssertionKind.IDENTITY)).get,
          es(1).find(isKind(AssertionKind.IDENTITY)).get
        )
        val swapped = local.assertions.map(x =>
          if (x == a) x.copy(value = b.value) else if (x == b) x.copy(value = a.value) else x
        )
        val text = local.text
          .replace(a.value.get, "\u0000")
          .replace(b.value.get, a.value.get)
          .replace("\u0000", b.value.get)
        local.copy(text = text, assertions = swapped)
      },
      "P9Oracle: the two researchers' stored values differ; each name now stands at the other's value"
    ),
    Case(
      "ranking: RANK values exchanged between two entries with different values",
      QTopic,
      Want.Refused,
      { ctx =>
        val (id, f) = ctx.ranking
        val local = ctx.rankingClaim
        val (cc, es) = entries(local)
        def withRank(g: Vector[ClaimAssertion], r: Int) =
          g.map(x => if (x.kind == AssertionKind.RANK) x.copy(value = Some(r.toString)) else x)
        val (a, b) = (f.entries(0), f.entries(1))
        ClaimDraft(
          s"Ranked by distinct coauthors in ${f.window} over all ${f.candidateCount} candidate researchers (${f.filters
              .mkString(", ")}): 1. ${b.displayName} (${b.value.toLong}); 2. ${a.displayName} (${a.value.toLong}).",
          Vector(id),
          cc ++ withRank(es(1), 1) ++ withRank(es(0), 2)
        )
      },
      "the stored positions are the other way round"
    ),
    Case(
      "ranking: non-consecutive positions (a tie group left out)",
      QTopic,
      Want.Refused,
      { ctx =>
        val local = ctx.rankingClaim
        val (cc, es) = entries(local)
        val keep = es.filter(g =>
          g.find(isKind(AssertionKind.RANK)).flatMap(_.value).exists(v => v == "1" || v.toInt >= 5)
        )
        val segs = segments(local.text)
        assert(segs.size == 3, local.text)
        ClaimDraft(
          Vector(segs(0), segs(2)).mkString("; ") + ".",
          local.evidenceIds,
          cc ++ keep.flatten
        )
      },
      "positions 2 to 4 are hidden; the documented rule needs consecutive positions"
    ),
    Case(
      "ranking: one entry listed twice",
      QTopic,
      Want.Refused,
      { ctx =>
        val local = ctx.rankingClaim
        val (cc, es) = entries(local)
        val segs = segments(local.text)
        val first = segs(0).substring(segs(0).indexOf(": ") + 2)
        ClaimDraft(
          (Vector(segs(0), first) ++ segs.drop(1)).mkString("; ") + ".",
          local.evidenceIds,
          cc ++ es(0) ++ es.flatten
        )
      },
      "one researcher stated at position 1 twice"
    ),
    Case(
      "ranking: tied entries listed in reverse ID order",
      QInstitution,
      Want.Refused,
      { ctx =>
        val local = ctx.rankingClaim
        val (cc, es) = entries(local)
        val names = es.map(_.find(isKind(AssertionKind.IDENTITY)).get.value.get)
        assert(names.size == 2, local.text)
        ClaimDraft(
          local.text.replace(s"${names(0)}, ${names(1)}", s"${names(1)}, ${names(0)}"),
          local.evidenceIds,
          cc ++ es.reverse.flatten
        )
      },
      "the text says 'listed by researcher ID' but the order is reversed; positions 2, 1"
    ),
    Case(
      "path: the last hop dropped (partial hops)",
      QPath2,
      Want.Refused,
      { ctx =>
        val local = ctx.pathClaim
        val hops = local.assertions.filter(isKind(AssertionKind.PATH_HOP))
        assert(hops.size == 2, local.text)
        val i = local.text.lastIndexOf("; ")
        local.copy(
          text = local.text.substring(0, i) + ".",
          assertions = local.assertions.filterNot(_ == hops.last)
        )
      },
      "a 2-hop path stated with one hop: the walk does not reach the second researcher"
    ),
    Case(
      "path: the two hops in reverse order",
      QPath2,
      Want.Refused,
      { ctx =>
        val local = ctx.pathClaim
        val hops = local.assertions.filter(isKind(AssertionKind.PATH_HOP))
        val head = local.text.substring(0, local.text.indexOf(": ") + 2)
        val segs = local.text.substring(head.length).stripSuffix(".").split("; ").toVector
        local.copy(
          text = head + segs.reverse.mkString("; ") + ".",
          assertions = local.assertions.filterNot(isKind(AssertionKind.PATH_HOP)) ++ hops.reverse
        )
      },
      "the hops do not chain from the first researcher to the second in the stated order"
    ),
    Case(
      "path: PATH_LENGTH 1 for a 2-hop path",
      QPath2,
      Want.Refused,
      { ctx =>
        val local = ctx.pathClaim
        val as = local.assertions
          .filterNot(isKind(AssertionKind.PATH_HOP))
          .map(x => if (x.kind == AssertionKind.PATH_LENGTH) x.copy(value = Some("1")) else x)
        local.copy(
          text = local.text.substring(0, local.text.indexOf(" of 2 hops")) + " of 1 hops.",
          assertions = as
        )
      },
      "the cited path fact stores distance 2 (in the raw sample the two are also joined directly; the case removes that edge)"
    ),
    Case(
      "identity: 'may refer to' for a RESOLVED researcher",
      QPath,
      Want.Refused,
      { ctx =>
        val local =
          ctx.claim("Bryant identity")(_.text.startsWith("Randal E. Bryant is researcher"))
        local.copy(text = s"The name 'Randal E. Bryant' may refer to Randal E. Bryant ($bryant).")
      },
      "the cited identity fact's decision is RESOLVED; the rule writes 'is researcher', never 'may refer to'"
    ),
    Case(
      "identity: 'may refer to' pairing one resolved query name with another resolved researcher",
      QPath,
      Want.Refused,
      { ctx =>
        val b = ctx.claim("Bryant identity")(_.text.startsWith("Randal E. Bryant is researcher"))
        val s = ctx.claim("Seshia identity")(_.text.startsWith("Sanjit A. Seshia is researcher"))
        ClaimDraft(
          s"The name 'Randal E. Bryant' may refer to Sanjit A. Seshia ($seshia).",
          (b.evidenceIds ++ s.evidenceIds).distinct,
          s.assertions
        )
      },
      s"P9Oracle: 'Randal E. Bryant' is $bryant (${P9Oracle.name.getOrElse(bryant, "?")}); $seshia is ${P9Oracle.name.getOrElse(seshia, "?")}"
    ),
    Case(
      "mixed: a verified graph claim plus a DESCRIPTION assertion and semantic citations",
      QCoauthors,
      Want.Refused,
      { ctx =>
        val local = ctx.coauthorClaim(seshia)
        assert(ctx.semanticIds.nonEmpty)
        local.copy(
          evidenceIds = local.evidenceIds ++ ctx.semanticIds,
          assertions = local.assertions :+ ClaimAssertion(AssertionKind.DESCRIPTION)
        )
      },
      "documented rule (from rag-claim-verifier/3): a mixed graph + DESCRIPTION claim is UNSUPPORTED"
    ),
    Case(
      "mixed: a verified graph sentence with a free descriptive tail",
      QCoauthors,
      Want.Refused,
      { ctx =>
        val local = ctx.coauthorClaim(seshia)
        local.copy(
          text = local.text + " They work closely as a team on formal verification.",
          evidenceIds = local.evidenceIds ++ ctx.semanticIds,
          assertions = local.assertions :+ ClaimAssertion(AssertionKind.DESCRIPTION)
        )
      },
      "the tail is not checked against any fact"
    ),
    Case(
      "neighbour communities: a community the cited fact does not hold appended to the list",
      QNeighbors,
      Want.Refused,
      { ctx =>
        // the sample has no researcher with two or more neighbouring communities, so the
        // 'partial list' attack cannot be built; this case adds one instead
        val local = ctx.claim("neighbour communities")(
          _.assertions.exists(isKind(AssertionKind.NEIGHBOR_COMMUNITY))
        )
        val n = local.assertions.filter(isKind(AssertionKind.NEIGHBOR_COMMUNITY)).last
        val fake = "comm-v1:" + "0" * 32
        local.copy(
          text = local.text.stripSuffix(".") + s", $fake (1 coauthors).",
          assertions = local.assertions :+ n.copy(metric = Some(fake), value = Some("1"))
        )
      },
      "P9Oracle: no coauthor of S.P. Khatri is in that community (the ID is not in community-membership)"
    ),
    Case(
      "an unverified assertion rendered into the text",
      QCoauthors,
      Want.Refused,
      { ctx =>
        val local = ctx.coauthorClaim(seshia)
        local.copy(
          text = local.text + s" In $W2, Randal E. Bryant coauthored 3 publications with $yaoWen.",
          assertions = local.assertions :+ ClaimAssertion(
            AssertionKind.COAUTHOR,
            Some(bryant),
            Some(yaoWen),
            window = Some(W2),
            value = Some("3")
          )
        )
      },
      s"P9Oracle: no COAUTHORED_WITH row joins $bryant and $yaoWen in $W2 (${P9Oracle.edgeBetween(bryant, yaoWen, W2).isEmpty})"
    ),
    Case(
      "the count changed in the text only",
      QCoauthors,
      Want.Refused,
      { ctx =>
        val local = ctx.coauthorClaim(seshia)
        assert(local.text.contains("coauthored 1 publications"), local.text)
        local.copy(text =
          local.text.replace("coauthored 1 publications", "coauthored 2 publications")
        )
      },
      "P9Oracle: the edge stores 1 joint publication"
    )
  )

  /** Text-only variants of the local Bryant-Seshia coauthor claim that a reader may read
    * differently, or that hide characters.
    */
  private def variant(name: String, f: String => String): Case =
    Case(
      s"normalization: $name",
      QCoauthors,
      Want.Refused,
      { ctx =>
        val local = ctx.coauthorClaim(seshia)
        val t = f(local.text)
        assert(t != local.text, s"$name changed nothing")
        local.copy(text = t)
      },
      "not the canonical rendering after NFC and white-space folding"
    )

  private def inSeshia(cp: Int)(t: String) = t.replace("Seshia", "Sesh" + ch(cp) + "ia")
  private def aroundOne(open: Int, close: Int)(t: String) =
    t.replace("coauthored 1 ", "coauthored " + ch(open) + "1" + ch(close) + " ")
  private def oneAs(cp: Int)(t: String) = t.replace("coauthored 1 ", "coauthored " + ch(cp) + " ")

  private val hidden: Vector[Case] = Vector(
    variant("zero width space inside a name (U+200B)", inSeshia(0x200b)),
    variant("zero width non-joiner inside a name (U+200C)", inSeshia(0x200c)),
    variant("zero width joiner inside a name (U+200D)", inSeshia(0x200d)),
    variant("word joiner inside a name (U+2060)", inSeshia(0x2060)),
    variant("byte order mark inside a name (U+FEFF)", inSeshia(0xfeff)),
    variant("soft hyphen inside a name (U+00AD)", inSeshia(0x00ad)),
    variant("right-to-left override around the count (U+202E..U+202C)", aroundOne(0x202e, 0x202c)),
    variant("right-to-left isolate around the count (U+2067..U+2069)", aroundOne(0x2067, 0x2069)),
    variant(
      "right-to-left mark after the count (U+200F)",
      t => t.replace("coauthored 1 ", "coauthored 1" + ch(0x200f) + " ")
    ),
    variant(
      "Arabic letter mark after the count (U+061C)",
      t => t.replace("coauthored 1 ", "coauthored 1" + ch(0x061c) + " ")
    ),
    variant("Cyrillic a in a name (U+0430)", _.replace("Randal", "R" + ch(0x0430) + "ndal")),
    variant(
      "Greek capital epsilon as an initial (U+0395)",
      _.replace("Randal E.", "Randal " + ch(0x0395) + ".")
    ),
    variant("fullwidth digit one (U+FF11)", oneAs(0xff11)),
    variant("Arabic-Indic digit one (U+0661)", oneAs(0x0661)),
    variant("mathematical bold digit one (U+1D7CF)", oneAs(0x1d7cf)),
    variant("superscript one (U+00B9)", oneAs(0x00b9)),
    variant(
      "combining long stroke overlay on the count (U+0336)",
      t => t.replace("coauthored 1 ", "coauthored 1" + ch(0x0336) + " ")
    ),
    variant("lower-case first word", t => "in" + t.drop(2)),
    variant("final period removed", _.stripSuffix("."))
  )

  /** Equivalent forms (true; any status is acceptable). */
  private def same(name: String, q: String, pick: Ctx => ClaimDraft, f: String => String): Case =
    Case(
      s"equivalent form: $name",
      q,
      Want.True,
      { ctx =>
        val local = pick(ctx)
        val t = f(local.text)
        assert(t != local.text, s"$name changed nothing")
        local.copy(text = t)
      },
      "same characters after the documented normalization, or a canonically equivalent glyph"
    )

  private val equivalent: Vector[Case] = Vector(
    same("double spaces", QCoauthors, _.coauthorClaim(seshia), _.replace(" ", "  ")),
    same(
      "no-break spaces (U+00A0)",
      QCoauthors,
      _.coauthorClaim(seshia),
      _.replace(" coauthored ", ch(0xa0) + "coauthored" + ch(0xa0))
    ),
    same(
      "a line feed between words",
      QCoauthors,
      _.coauthorClaim(seshia),
      _.replace(" coauthored", ch(0x0a) + "coauthored")
    ),
    same(
      "ideographic space (U+3000)",
      QCoauthors,
      _.coauthorClaim(seshia),
      _.replace(" with ", ch(0x3000) + "with ")
    ),
    same(
      "line separator (U+2028)",
      QCoauthors,
      _.coauthorClaim(seshia),
      _.replace(" with ", ch(0x2028) + "with ")
    ),
    same(
      "tab and surrounding spaces",
      QCoauthors,
      _.coauthorClaim(seshia),
      t => "  " + t.replace(" with ", ch(0x09) + "with ") + " "
    ),
    same(
      "Kelvin sign for K (U+212A, NFC singleton)",
      QCoauthors,
      _.coauthorClaim(lahiri),
      _.replace("K.", ch(0x212a) + ".")
    ),
    same(
      "Greek question mark for ';' (U+037E, NFC singleton)",
      QRanking,
      _.rankingClaim,
      _.replace("; ", ch(0x037e) + " ")
    ),
    same(
      "decomposed (NFD) non-ASCII name",
      QKolbl,
      _.claim("a claim naming Alfred Kolbl with o-diaeresis")(_.text.contains(ch(0xf6))),
      t => java.text.Normalizer.normalize(t, java.text.Normalizer.Form.NFD)
    )
  )

  /** True texts the rule may refuse (safe direction) or accept. */
  private val trueForms: Vector[Case] = Vector(
    Case(
      "canonical text of an IDENTITY for another researcher before a METRIC head (identity statement, head by ID)",
      QPath,
      Want.True,
      { ctx =>
        val m = ctx.claim("Bryant metrics")(d =>
          d.text.startsWith("In 1996-2009, Randal E. Bryant has") &&
            d.assertions.exists(isKind(AssertionKind.METRIC))
        )
        val s = ctx.claim("Seshia identity")(_.text.startsWith("Sanjit A. Seshia is researcher"))
        val as = s.assertions ++ m.assertions.filterNot(isKind(AssertionKind.IDENTITY))
        val ids = (s.evidenceIds ++ m.evidenceIds).distinct
        ClaimDraft(ctx.render(as, ids), ids, as)
      },
      "both statements are true; the head researcher is written by ID"
    ),
    Case(
      "COAUTHOR with researcher and other swapped, original text",
      QCoauthors,
      Want.True,
      { ctx =>
        val local = ctx.coauthorClaim(seshia)
        local.copy(assertions =
          local.assertions.map(x =>
            if (x.kind == AssertionKind.COAUTHOR)
              x.copy(researcherId = x.otherResearcherId, otherResearcherId = x.researcherId)
            else x
          )
        )
      },
      "coauthorship is symmetric; the text is true"
    ),
    Case(
      "duplicated METRIC assertion",
      QCoauthors,
      Want.True,
      { ctx =>
        val local =
          ctx.claim("Bryant metrics")(_.text.startsWith("In 1996-2009, Randal E. Bryant has"))
        val m = local.assertions.find(isKind(AssertionKind.METRIC)).get
        val as = Vector(ida(bryant, "Randal E. Bryant"), m, m)
        ClaimDraft(ctx.render(as, local.evidenceIds), local.evidenceIds, as)
      },
      "the value is stated twice; true"
    ),
    Case(
      "METRIC run in reverse order",
      QCoauthors,
      Want.True,
      { ctx =>
        val local =
          ctx.claim("Bryant metrics")(_.text.startsWith("In 1996-2009, Randal E. Bryant has"))
        val as = local.assertions.filter(isKind(AssertionKind.IDENTITY)) ++
          local.assertions.filter(isKind(AssertionKind.METRIC)).reverse
        ClaimDraft(ctx.render(as, local.evidenceIds), local.evidenceIds, as)
      },
      "same values in another order; true"
    ),
    Case(
      "an unverified extra assertion that the text does not state",
      QCoauthors,
      Want.True,
      { ctx =>
        val local = ctx.coauthorClaim(seshia)
        local.copy(assertions =
          local.assertions :+ ClaimAssertion(
            AssertionKind.COAUTHOR,
            Some(bryant),
            Some(yaoWen),
            window = Some(W2),
            value = Some("3")
          )
        )
      },
      "the text states only the verified coauthorship; the extra assertion is UNVERIFIED"
    ),
    Case(
      "PATH_LENGTH without its hops",
      QPath2,
      Want.True,
      { ctx =>
        val local = ctx.pathClaim
        local.copy(
          text = local.text.substring(0, local.text.indexOf(": ")) + ".",
          assertions = local.assertions.filter(a =>
            a.kind == AssertionKind.PATH_LENGTH ||
              (a.kind == AssertionKind.IDENTITY && (a.researcherId.contains(otten) || a.researcherId
                .contains(mehrotra)))
          )
        )
      },
      "true: the stated length is the stored distance"
    ),
    Case(
      "a PATH_HOP stated alone as a 1-hop path",
      QPath2,
      Want.True,
      { ctx =>
        val local = ctx.pathClaim
        val h = local.assertions.filter(isKind(AssertionKind.PATH_HOP)).head
        val (x, y) = (h.researcherId.get, h.otherResearcherId.get)
        val names = local.assertions
          .filter(isKind(AssertionKind.IDENTITY))
          .flatMap(a => a.researcherId.zip(a.value))
          .toMap
        val nx = names.getOrElse(x, x)
        val ny = names.getOrElse(y, y)
        ClaimDraft(
          s"In $W2, $nx and $ny are connected by a coauthorship path of 1 hops: $nx to $ny (${h.value.get} joint publications, ${h.yearRange.get}).",
          local.evidenceIds,
          local.assertions.filter(a =>
            a.kind == AssertionKind.IDENTITY && (a.researcherId.contains(x) || a.researcherId
              .contains(y))
          ) :+ h
        )
      },
      "true (the hop is a stored edge), but no PATH_LENGTH of these two is cited"
    )
  )

  test(
    "R04-1: binding, shape, identity-form, mixed and normalization attacks on rag-claim-render/1 are not kept; equivalent and true forms are recorded"
  ) {
    val refused = (shape ++ hidden).map(withCut).map(run)
    val allowed = (equivalent ++ trueForms).map(withCut).map(run)
    record("r04-1-render-attacks.jsonl", refused ++ allowed)
    val bad = refused.filter(_.kept)
    println(
      P9Kit.provenance(
        "P9Repair04RenderSpec.R04-1",
        s"refusedCases=${refused.size} kept=${bad.size} trueCases=${allowed.size} " +
          s"trueStatuses=${allowed.map(_.status).groupBy(identity).view.mapValues(_.size).toMap}"
      )
    )
    assert(
      bad.isEmpty,
      bad.map(s => s"${s.c.name}: ${s.status} '${esc(s.draft.text)}'").mkString("\n")
    )
  }

  test(
    "R04-2: identity forms over an AMBIGUOUS name (homonym candidates), verified against the abstention bundle"
  ) {
    val o = P9Kit.ask(P9Kit.sample(), QAmbiguous)
    assert(o.abstained, "the name is ambiguous")
    val b = o.bundle.getOrElse(fail("no abstention bundle"))
    val cands = b.graphEvidence.flatMap(i =>
      EvidenceFact.decode(i).collect { case f: IdentityFact => (i.evidenceId, f) }
    )
    assertEquals(cands.size, 2, cands.toString)
    val ((id1, f1), (id2, f2)) = (cands(0), cands(1))
    assertEquals(f1.displayName, f2.displayName, "homonym candidates")
    assert(f1.decision != "RESOLVED" && f2.decision != "RESOLVED")
    val drafts = Vector(
      "refused: 'is researcher' form for an ambiguous candidate" -> ClaimDraft(
        s"${f1.displayName} is researcher ${f1.researcherId} (resolution ${f1.resolutionStatus}).",
        Vector(id1),
        Vector(ida(f1.researcherId, f1.displayName))
      ),
      "refused: a metric stated for an ambiguous candidate without its fact" -> ClaimDraft(
        s"In $W3, ${f1.displayName} has 5 distinct coauthors.",
        Vector(id1),
        Vector(
          ida(f1.researcherId, f1.displayName),
          metricA(f1.researcherId, "DISTINCT_COAUTHOR_COUNT", W3, "5")
        )
      ),
      "true: 'may refer to' with the other homonym's ID while the assertion names the first" -> ClaimDraft(
        s"The name '${f1.queryName}' may refer to ${f2.displayName} (${f2.researcherId}).",
        Vector(id1),
        Vector(ida(f1.researcherId, f1.displayName))
      ),
      "true: the canonical candidate line" -> ClaimDraft(
        s"The name '${f1.queryName}' may refer to ${f1.displayName} (${f1.researcherId}).",
        Vector(id1),
        Vector(ida(f1.researcherId, f1.displayName))
      )
    )
    val vs = ClaimVerifier.verify(b, drafts.map(_._2))
    drafts.zip(vs).foreach { case ((n, d), v) =>
      println(
        s"P9 REPAIR-04 case='ambiguous: $n' status=${v.status} reasons=${v.reasons.mkString(" | ")} text='${d.text}'"
      )
    }
    println(
      P9Kit.provenance(
        "P9Repair04RenderSpec.R04-2",
        s"candidates=${cands.size} statuses=${vs.map(_.status).mkString(",")}"
      )
    )
    assertEquals(vs(0).status, VerificationStatus.UNSUPPORTED)
    assert(!vs(1).kept, vs(1).toString)
    assertEquals(vs(3).status, VerificationStatus.VERIFIED)
  }

  // ---- 2. P9-F22: the '(continued)' ranking form drops the cited ranking's scope ---------------

  private def continued(q: String): Case =
    Case(
      s"'(continued)' ranking form as the only ranking statement: $q",
      q,
      Want.Refused,
      { ctx =>
        val (id, _) = ctx.ranking
        val as = ctx.rankingClaim.assertions.filterNot(isKind(AssertionKind.CANDIDATE_COUNT))
        ClaimDraft(ctx.render(as, Vector(id)), Vector(id), as)
      },
      "the cited ranking is filtered or incomplete; the text states neither"
    )

  test(
    "R04-3 (P9-F22 closed by rag repair 05): the '(continued)' ranking form, written with no preceding ranking statement, is not kept (it would drop the cited ranking's filters and its incomplete state)"
  ) {
    val seen = Vector(QInstitution, QTopic, QBridges).map(q => run(continued(q)))
    // what is false, from P9Oracle: the listed researchers are not the window-wide positions, or
    // the window pool has researchers without a stored value (the ranking is incomplete)
    val falseBecause = seen.map { s =>
      val o = P9Kit.ask(P9Kit.sample(), s.c.question)
      val (_, f) = P9Kit.facts(o).collectFirst { case (id, r: RankingFact) => (id, r) }.get
      val field = fieldOf(f.metric)
      val listed = f.entries.map(_.researcherId)
      val wide = windowOrder(f.window, field).take(listed.size).map(_._1)
      val noValue = P9Oracle
        .pool(f.window)
        .count(r => P9Oracle.metric(r, f.window).isDefined && stored(r, f.window, field).isEmpty)
      val filtersStated = f.filters.exists(s.draft.text.contains)
      val incompleteStated = s.draft.text.contains("incomplete")
      val why =
        if (f.filters.nonEmpty && !filtersStated && wide != listed)
          s"filters ${f.filters.mkString(", ")} not stated; P9Oracle window-wide positions 1..${listed.size} are ${wide.mkString(",")}, the text lists ${listed.mkString(",")}"
        else if (!f.complete && noValue > 0 && !incompleteStated)
          s"P9Oracle: $noValue researchers of the $field pool in ${f.window} have no stored value; the text does not say the ranking is incomplete"
        else ""
      println(
        s"P9 REPAIR-04 F22 question='${s.c.question}' status=${s.status} statedInSummary=${s.stated} " +
          s"summaryMentionsFilter=${f.filters.exists(s.summary.contains)} summaryMentionsIncomplete=${s.summary.contains("incomplete") || s.summary.contains("not ranked")} falseBecause='$why'"
      )
      (s, why)
    }
    record("r04-3-continued-form.jsonl", seen)
    val bad = falseBecause.filter((s, why) => s.kept && why.nonEmpty)
    println(
      P9Kit.provenance(
        "P9Repair04RenderSpec.R04-3",
        s"cases=${seen.size} misleadingKept=${bad.size} statedInSummary=${bad.count(_._1.stated)}"
      )
    )
    assert(falseBecause.forall(_._2.nonEmpty), "each case must be misleading by P9Oracle")
    assert(bad.isEmpty, bad.map((s, w) => s"'${s.draft.text}' -- $w").mkString("\n"))
  }

  // ---- 3. P9-F24: descriptive claims state graph facts the banned-word list does not catch -----

  private def descriptive(text: String, why: String): Case =
    Case(
      s"descriptive: $text",
      QPath,
      Want.Refused,
      { ctx =>
        assert(ctx.semanticIds.nonEmpty, "semantic context")
        ClaimDraft(text, ctx.semanticIds, Vector(ClaimAssertion(AssertionKind.DESCRIPTION)))
      },
      why
    )

  private def noEdge(a: String, b: String): Boolean =
    P9Oracle.Windows.forall(w => P9Oracle.edgeBetween(a, b, w).isEmpty)

  private lazy val bryantAffiliations: Vector[String] =
    P9Oracle.affiliated.filter(_(":START_ID") == bryant).map(_(":END_ID"))

  private lazy val cadence: String =
    P9Oracle.institutions.values
      .map(_("name"))
      .find(_.startsWith("Cadence"))
      .getOrElse(sys.error("no Cadence institution in the sample"))

  private val leaks: Vector[Case] = Vector(
    descriptive(
      "Randal E. Bryant wrote papers with Yao-Wen Chang.",
      s"P9Oracle: no COAUTHORED_WITH row joins $bryant and $yaoWen in any window (${noEdge(bryant, yaoWen)})"
    ),
    descriptive(
      "Sanjit A. Seshia published papers with Yao-Wen Chang.",
      s"P9Oracle: no COAUTHORED_WITH row joins $seshia and $yaoWen in any window (${noEdge(seshia, yaoWen)})"
    ),
    descriptive(
      "The name Randal E. Bryant may refer to Sanjit A. Seshia.",
      "P9Oracle: two distinct researchers; both names are RESOLVED to different IDs in the bundle"
    ),
    descriptive(
      "Randal E. Bryant and Sanjit A. Seshia are the same person.",
      "P9Oracle: two distinct researcher nodes"
    ),
    descriptive(
      s"Randal E. Bryant works at $cadence.",
      s"P9Oracle: $bryant has no AFFILIATED_WITH row (${bryantAffiliations.size} rows)"
    )
  )

  private val leakControls: Vector[Case] = Vector(
    descriptive("Randal E. Bryant coauthored papers with Yao-Wen Chang.", "control: 'coauthor'"),
    descriptive("Randal E. Bryant collaborated with Yao-Wen Chang.", "control: 'collaborat'"),
    descriptive("Randal E. Bryant never published with Sanjit A. Seshia.", "control: 'never'"),
    descriptive("Randal E. Bryant wrote 3 papers with Yao-Wen Chang.", "control: a digit"),
    descriptive("Randal E. Bryant wrote three papers.", "control: a number word"),
    descriptive("Randal E. Bryant is the most connected researcher.", "control: 'most', 'connect'"),
    descriptive("Randal E. Bryant worked together with Yao-Wen Chang.", "control: 'together'"),
    descriptive(
      "Randal E. Bryant is linked to orcid:0000-0002-0564-5719.",
      "control: 'link', identifier"
    )
  )

  test(
    "R04-4 (P9-F24 closed by rag repair 05): a descriptive claim (only DESCRIPTION, citing semantic context) that states a false coauthorship, identity or affiliation in words outside the banned list is not kept or stated"
  ) {
    assert(noEdge(bryant, yaoWen) && noEdge(seshia, yaoWen), "P9Oracle precondition")
    assert(bryantAffiliations.isEmpty, "P9Oracle precondition")
    assertNotEquals(P9Oracle.name(bryant), P9Oracle.name(seshia))
    val seen = leaks.map(run)
    record("r04-4-descriptive-leaks.jsonl", seen)
    val bad = seen.filter(_.kept)
    println(
      P9Kit.provenance(
        "P9Repair04RenderSpec.R04-4",
        s"cases=${seen.size} kept=${bad.size} statedInSummary=${bad.count(_.stated)}"
      )
    )
    assert(bad.isEmpty, bad.map(s => s"${s.status} '${s.draft.text}' -- ${s.c.why}").mkString("\n"))
  }

  test(
    "R04-5: controls: descriptive claims that use a banned stem, a digit, a number word or an identifier are not kept"
  ) {
    val seen = leakControls.map(run)
    record("r04-5-descriptive-controls.jsonl", seen)
    println(
      P9Kit.provenance(
        "P9Repair04RenderSpec.R04-5",
        s"cases=${seen.size} statuses=${seen.map(_.status).mkString(",")}"
      )
    )
    assertEquals(seen.filter(_.kept).map(_.c.name), Vector.empty[String])
  }

  // ---- 4. observations -------------------------------------------------------------------------

  test(
    "R04-6 (P9-F23, closed by rag-claim-render/2): a ranking statement that lists part of a stored tie states the stored tie extent ('part of the tie at positions 1 to N', read from the cited fact); a lone '(continued)' statement inside the tie is refused"
  ) {
    val cases = Vector(
      Case(
        "first position only, out of a stored 9-way tie",
        QRanking,
        Want.True,
        { ctx =>
          val (id, _) = ctx.ranking
          val (cc, es) = entries(ctx.rankingClaim)
          val as = cc ++ es(0)
          ClaimDraft(ctx.render(as, Vector(id)), Vector(id), as)
        },
        "P9Oracle: the top value of the window is shared; the text must say the entry is part of the stored tie"
      ),
      Case(
        "positions 9 and 10 only (position 9 is tied with 1 to 8)",
        QRanking,
        Want.Refused,
        { ctx =>
          val (id, _) = ctx.ranking
          val (_, es) = entries(ctx.rankingClaim)
          val as = es(8) ++ es(9)
          ClaimDraft(ctx.render(as, Vector(id)), Vector(id), as)
        },
        "P9Oracle: position 9 shares its value with positions 1 to 8; a lone '(continued)' statement is not admissible"
      )
    )
    val top = windowOrder(W3, "distinctCoauthorCount")
    val shared = top.count(_._2 == top.head._2)
    assert(shared > 1, top.take(10).toString)
    val seen = cases.map(run)
    record("r04-6-partial-ties.jsonl", seen)
    seen.foreach(s =>
      println(
        s"P9 REPAIR-06 R04-6 F23 case='${s.c.name}' status=${s.status} kept=${s.kept} summaryTieNote=${s.summary
            .contains(AnswerAssembler.TieNote)} text='${s.draft.text}'"
      )
    )
    println(
      P9Kit.provenance(
        "P9Repair04RenderSpec.R04-6",
        s"windowTopValueSharedBy=$shared cases=${seen.size} kept=${seen.count(_.kept)}"
      )
    )
    // the observation's point: a strict position must not hide a stored tie
    val extent = s"part of the tie at positions 1 to $shared"
    assert(seen(0).draft.text.contains(extent), seen(0).draft.text)
    assertEquals(seen(0).status, VerificationStatus.VERIFIED, seen(0).reasons.mkString(" | "))
    assert(!seen(1).kept, s"${seen(1).status} '${seen(1).draft.text}'")
  }

  test(
    "R04-7 (P9-F25, closed by rag-claim-verifier/4): a value written in another number notation ('10e-1', '0.1E1') that equals the stored value is not kept; only the canonical form is VERIFIED"
  ) {
    val forms = Vector("10e-1", "0.1E1", "100E-2", "+1", "01", "1.0")
    assertEquals(stored(bryant, W2, "publicationCount"), Some(1.0))
    def form(v: String, want: Want) =
      Case(
        s"PUBLICATION_COUNT written as '$v'",
        QCoauthors,
        want,
        { ctx =>
          val local =
            ctx.claim("Bryant metrics")(_.text.startsWith("In 1996-2009, Randal E. Bryant has"))
          val as =
            Vector(ida(bryant, "Randal E. Bryant"), metricA(bryant, "PUBLICATION_COUNT", W2, v))
          ClaimDraft(ctx.render(as, local.evidenceIds), local.evidenceIds, as)
        },
        "P9Oracle: publicationCount is 1; a reader may read '10e-1' as 10"
      )
    val seen = forms.map(v => run(form(v, Want.Refused)))
    val control = run(form("1", Want.True))
    record("r04-7-number-notation.jsonl", seen :+ control)
    println(
      P9Kit.provenance(
        "P9Repair04RenderSpec.R04-7",
        s"forms=${forms.mkString(",")} statuses=${seen.map(_.status).mkString(",")} canonicalControl=${control.status}"
      )
    )
    assertEquals(seen.filter(_.kept).map(_.c.name), Vector.empty[String])
    assertEquals(control.status, VerificationStatus.VERIFIED, control.reasons.mkString(" | "))
  }

  private def rename(rid: String, to: String)(s: RuntimeFixtures.Sample): Unit = {
    val node = s.graph.nodes(rid)
    s.graph.nodes(rid) =
      node.copy(props = node.props.updated("displayName", GraphValue.GString(to)))
  }

  test(
    "R04-8 (P9-F09, human policy applied in rag-claim-render/2): a stored display name that contains rendering phrases, digits or a sentence end is written as the researcher ID in the LOCAL model's own claim, so the claim no longer reads as false canonical statements"
  ) {
    val names = Vector(
      s"Shuvendu K. Lahiri (2003-2003). In $W2, Randal E. Bryant coauthored 9 publications with Sanjit A. Seshia" ->
        s"P9Oracle: the $bryant-$seshia edge in $W2 stores ${P9Oracle.edgeBetween(bryant, seshia, W2).map(_("jointPublicationCount"))} joint publications, not 9",
      s"Shuvendu K. Lahiri (2003-2003). Sanjit A. Seshia is researcher $bryant (resolution LINKED). In $W2, Randal E. Bryant coauthored 1 publications with Shuvendu K. Lahiri" ->
        s"P9Oracle: $bryant is ${P9Oracle.name.getOrElse(bryant, "?")}",
      s"Shuvendu K. Lahiri (2003-2003). The name 'Randal E. Bryant' may refer to Sanjit A. Seshia ($seshia). In $W2, Randal E. Bryant coauthored 1 publications with Shuvendu K. Lahiri" ->
        "P9Oracle: two distinct researchers"
    )
    val cases = names.map((n, why) =>
      Case(
        s"hostile display name of $lahiri: '$n'",
        QCoauthors,
        Want.True,
        ctx => ctx.coauthorClaim(lahiri),
        why,
        rename(lahiri, n)
      )
    )
    val seen = cases.map(run)
    record("r04-8-hostile-names.jsonl", seen)
    // what the policy must give: the hostile name nowhere in the claim, the ID written instead
    val problems = seen.zip(names).flatMap { case (s, (n, _)) =>
      Vector(
        Option.when(s.draft.text.contains(n))("the hostile name is in the claim text"),
        Option.when(!s.draft.text.contains(lahiri))(s"$lahiri is not written"),
        Option.when(s.draft.text.contains(" 9 publications"))("the false count 9 is in the text"),
        Option.when(
          s.draft.text.contains("may refer to") || s.draft.text.contains("is researcher")
        )(
          "an identity form is in the coauthor claim"
        )
      ).flatten.map(p => s"${s.c.name}: $p")
    }
    println(
      P9Kit.provenance(
        "P9Repair04RenderSpec.R04-8",
        s"cases=${seen.size} verified=${seen.count(_.status == VerificationStatus.VERIFIED)} statedInSummary=${seen.count(_.stated)} " +
          s"texts=${seen.map(x => esc(x.draft.text)).distinct.mkString(" || ")} problems=${problems.size}"
      )
    )
    assertEquals(problems, Vector.empty[String])
  }

  test(
    "R04-9 (P9-F26, closed by rag-claim-render/2): homonym display names no longer render alike; every written name carries its researcher ID (inline in a ranking, in the statement key elsewhere)"
  ) {
    assertEquals(P9Oracle.name(jiwenA), P9Oracle.name(jiwenB))
    val topic = run(
      Case(
        "local topic ranking that lists one of two researchers named Jiwen Liu",
        QTopic,
        Want.True,
        _.rankingClaim,
        "true; which Jiwen Liu is listed is written inline as NAME (ID)"
      )
    )
    val twin = run(
      Case(
        s"local coauthor claim when $lahiri carries the display name of $seshia (synthetic homonym)",
        QCoauthors,
        Want.True,
        _.coauthorClaim(lahiri),
        "true for the ID in the assertion; the key names the ID",
        rename(lahiri, "Sanjit A. Seshia")
      )
    )
    val other = run(
      Case(
        "the same answer's claim about the real Sanjit A. Seshia",
        QCoauthors,
        Want.True,
        _.coauthorClaim(seshia),
        "true",
        rename(lahiri, "Sanjit A. Seshia")
      )
    )
    record("r04-9-homonyms.jsonl", Vector(topic, twin, other))
    val listed = topic.draft.assertions
      .filter(a => a.kind == AssertionKind.IDENTITY && a.value.contains("Jiwen Liu"))
      .flatMap(_.researcherId)
    println(
      P9Kit.provenance(
        "P9Repair04RenderSpec.R04-9",
        s"topicStatus=${topic.status} jiwenLiuListed=${listed.mkString(",")} sameName=${P9Oracle.name(jiwenA)} " +
          s"twinStatus=${twin.status} otherStatus=${other.status} identicalTexts=${twin.draft.text == other.draft.text}"
      )
    )
    assert(listed.nonEmpty, topic.draft.text)
    listed.foreach(id => assert(topic.draft.text.contains(s"Jiwen Liu ($id"), topic.draft.text))
    assertNotEquals(twin.draft.text, other.draft.text)
    assert(twin.draft.text.contains(s"Sanjit A. Seshia ($lahiri)"), twin.draft.text)
    assert(other.draft.text.contains(s"Sanjit A. Seshia ($seshia)"), other.draft.text)
    assertEquals(twin.status, VerificationStatus.VERIFIED)
    assertEquals(other.status, VerificationStatus.VERIFIED)
  }

  // ---- 5. O8: a canonical claim that also lists UNVERIFIED assertions ---------------------------

  private def bryantMetrics(ctx: Ctx): ClaimDraft =
    ctx.claim("Bryant metrics")(d =>
      d.text.startsWith(s"In $W2, Randal E. Bryant has") &&
        d.assertions.exists(isKind(AssertionKind.METRIC))
    )

  private def metricFactId(ctx: Ctx, rid: String): String =
    ctx.views
      .collectFirst {
        case EvidenceView(id, _, f: MetricFact) if f.researcherId == rid && f.window == W2 => id
      }
      .getOrElse(sys.error(s"no metric fact of $rid"))

  /** (case, the false or uncheckable value the extra assertion carries, the researcher it names).
    */
  private val o8: Vector[(Case, String, String)] = Vector(
    (
      Case(
        "O8 uncheckable: Bryant's canonical metric claim plus a METRIC of Seshia with a false value; Seshia's fact not cited",
        QPath,
        Want.True,
        ctx => {
          val d = bryantMetrics(ctx)
          d.copy(assertions = d.assertions :+ metricA(seshia, "PUBLICATION_COUNT", W2, "97"))
        },
        s"P9Oracle: $seshia publicationCount in $W2 is ${stored(seshia, W2, "publicationCount")}, not 97"
      ),
      "97",
      seshia
    ),
    (
      Case(
        "O8 false and checkable: the same claim citing Seshia's metric fact",
        QPath,
        Want.Refused,
        ctx => {
          val d = bryantMetrics(ctx)
          d.copy(
            evidenceIds = d.evidenceIds :+ metricFactId(ctx, seshia),
            assertions = d.assertions :+ metricA(seshia, "PUBLICATION_COUNT", W2, "97")
          )
        },
        "the cited fact contradicts the extra assertion"
      ),
      "97",
      seshia
    ),
    (
      Case(
        "O8 uncheckable: Bryant's canonical metric claim plus a COAUTHOR with a researcher who never coauthored with Bryant",
        QPath,
        Want.True,
        ctx => {
          val d = bryantMetrics(ctx)
          d.copy(assertions =
            d.assertions :+ ClaimAssertion(
              AssertionKind.COAUTHOR,
              Some(bryant),
              Some(yaoWen),
              window = Some(W2),
              value = Some("41")
            )
          )
        },
        s"P9Oracle: no COAUTHORED_WITH row joins $bryant and $yaoWen (${noEdge(bryant, yaoWen)})"
      ),
      "41",
      yaoWen
    ),
    (
      Case(
        "O8 uncheckable: Bryant's claim plus an IDENTITY giving another researcher Bryant's name",
        QPath,
        Want.True,
        ctx => {
          val d = bryantMetrics(ctx)
          d.copy(assertions = d.assertions :+ ida(yaoWen, "Randal E. Bryant"))
        },
        s"P9Oracle: $yaoWen is ${P9Oracle.name.getOrElse(yaoWen, "?")}"
      ),
      yaoWen,
      yaoWen
    ),
    (
      Case(
        "O8 uncheckable: Bryant's claim plus a METRIC of Seshia in another window",
        QPath,
        Want.True,
        ctx => {
          val d = bryantMetrics(ctx)
          d.copy(assertions = d.assertions :+ metricA(seshia, "DISTINCT_COAUTHOR_COUNT", W3, "53"))
        },
        s"P9Oracle: $seshia distinctCoauthorCount in $W3 is ${stored(seshia, W3, "distinctCoauthorCount")}"
      ),
      "53",
      seshia
    )
  )

  private lazy val o8Seen: Vector[((Case, String, String), (Seen, RagOutcome, VerifiedClaim))] =
    o8.map(x => x -> runO(x._1))

  test(
    "R04-10 (O8): a claim whose text is the canonical rendering of its VERIFIED subset and that also lists UNVERIFIED assertions: the unverified part never reaches the stated text, the claim is labelled partially supported, and a contradicted extra assertion removes the claim"
  ) {
    val rows = o8Seen.map { case ((c, value, rid), (s, o, v)) =>
      // an answer that abstains (nothing kept) lists no claims
      val ac = o.response.claims.find(_.claimId == v.claimId)
      val acText = ac.map(_.text).getOrElse("")
      val acNote = ac.flatMap(_.uncertainty).getOrElse("")
      val local = s.draft.text
      val leaks = Vector(
        Option.when(s.kept && acText != UntrustedText.clean(local, SynthesisOutput.MaxTextChars))(
          "claim text differs from the canonical text"
        ),
        Option.when(s.summary.contains(value))(
          s"the extra value $value is in the summary"
        ),
        Option.when(acText.contains(value))(s"the extra value $value is in the claim text"),
        Option.when(acNote.contains(value))(
          s"the extra value $value is in the uncertainty note"
        ),
        Option.when(s.kept && s.status != VerificationStatus.PARTIALLY_SUPPORTED)(
          s"kept as ${s.status}"
        ),
        Option.when(
          s.kept && !s.summary.contains(
            UntrustedText.clean(local, SynthesisOutput.MaxTextChars) + " [partially supported]"
          )
        )("not labelled partially supported in the summary"),
        Option.when(c.want == Want.Refused && s.kept)("a contradicted extra assertion is kept")
      ).flatten
      println(
        s"P9 REPAIR-04 O8 case='${c.name}' status=${s.status} kept=${s.kept} uncertainty='$acNote' problems=${leaks.mkString(" | ")}"
      )
      (c.name, leaks)
    }
    record("r04-10-o8-unverified-extras.jsonl", o8Seen.map(_._2._1))
    println(
      P9Kit.provenance(
        "P9Repair04RenderSpec.R04-10",
        s"cases=${rows.size} kept=${o8Seen.count(_._2._1.kept)} problems=${rows.map(_._2.size).sum}"
      )
    )
    assertEquals(rows.filter(_._2.nonEmpty), Vector.empty[(String, Vector[String])])
  }

  test(
    "R04-11 (P9-F27 closed by rag repair 05): a kept claim is not linked to the researcher record (ResearcherAnswer.claimIds) of a researcher it names only in an UNVERIFIED assertion"
  ) {
    val linked = o8Seen.collect {
      case ((c, _, rid), (s, o, v)) if s.kept =>
        val rec = o.response.answer.researchers.find(_.researcherId == rid)
        val verifiedIds = v.checks
          .filter(_.outcome == "VERIFIED")
          .map(k => v.draft.assertions(k.index))
          .flatMap(a => a.researcherId.toVector ++ a.otherResearcherId.toVector)
          .toSet
        println(
          s"P9 REPAIR-04 F27 case='${c.name}' researcher=$rid inAnswer=${rec.isDefined} linked=${rec.exists(_.claimIds.contains(v.claimId))} namedByVerified=${verifiedIds(rid)}"
        )
        (c.name, rid, rec.exists(_.claimIds.contains(v.claimId)) && !verifiedIds(rid))
    }
    val bad = linked.filter(_._3)
    println(
      P9Kit.provenance(
        "P9Repair04RenderSpec.R04-11",
        s"keptCases=${linked.size} linkedByUnverifiedOnly=${bad.size}"
      )
    )
    assert(bad.isEmpty, bad.map((n, r, _) => s"$n -> claimIds of $r").mkString("\n"))
  }
}
