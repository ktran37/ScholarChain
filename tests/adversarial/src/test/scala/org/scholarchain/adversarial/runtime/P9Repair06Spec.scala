package org.scholarchain.adversarial.runtime

import scala.util.{Failure, Success, Try}

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.rag.llm.*
import org.scholarchain.rag.runtime.*
import org.scholarchain.rag.safety.UntrustedText
import org.scholarchain.storage.api.*

/** P9 repair 06 (test-engineer): adversarial re-test of rag repair 05 (`rag-claim-render/2`,
  * `rag-claim-verifier/4`, `local-synthesis-rules/4`, `local-planner-rules/3`,
  * `rag-question-coverage/2` with `common-words-v1` and `places-v1`, `rag-ranking/2`,
  * `rag-workflow/3`, prompt v4).
  *
  * Targets: the safe-name rule (P9-F09/F26 policy: a stored display name is written only when safe,
  * else as the researcher ID, and every written name is paired with its ID); the `[researcher IDs:
  * NAME (ID)]` key; the descriptive context label (P9-F24); the continuation rule (P9-F22); the
  * common-word and place lists (P9-F20/F21, without reopening P9-F02); the "identity unresolved"
  * ranking label (P9-F17).
  *
  * System under test: rag's real `CollaborationWorkflow` over the vendored Phase 7 sample (local
  * model; `ScriptedModel.synthesis` replaces only the synthesis output where a hostile claim is
  * needed). Hostile stored names are planted by renaming a graph node in the fake graph. Falsity is
  * shown from `P9Oracle` (raw sample files), never from rag code. `ClaimRender.render` builds
  * hostile input only (prompt v4 publishes the forms).
  *
  * The source is ASCII only; other characters are built from code points.
  */
class P9Repair06Spec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(900, "s")

  private def ch(cp: Int): String = new String(Character.toChars(cp))

  private def esc(s: String): String =
    s.flatMap(c => if (c >= ' ' && c <= '~') c.toString else f"\\u${c.toInt}%04X")

  private val W1 = "1960-1995"
  private val W2 = "1996-2009"
  private val W3 = "2010-2029"
  private val bryant = "orcid:0000-0001-5024-6613"
  private val seshia = "orcid:0000-0001-6190-8707"
  private val lahiri = "orcid:0000-0002-4446-4777"

  private val QCoauthors = "Who are the coauthors of Randal E. Bryant between 1996 and 2009?"
  private val QRanking = "Who has the most distinct coauthors between 2010 and 2029?"
  private val QTop5W1 =
    "Who are the top 5 researchers by number of distinct coauthors from 1960 to 1995?"

  private val CGJ = ch(0x034f) // COMBINING GRAPHEME JOINER, Mn, invisible
  private val VS16 = ch(0xfe0f) // VARIATION SELECTOR-16, Mn, invisible
  private val CyrA = ch(0x0430) // CYRILLIC SMALL LETTER A, looks like Latin a

  // ---- kit ------------------------------------------------------------------------------------

  private def isKind(k: AssertionKind)(a: ClaimAssertion) = a.kind == k

  private def rename(rid: String, to: String)(s: RuntimeFixtures.Sample): Unit = {
    val node = s.graph.nodes(rid)
    s.graph.nodes(rid) =
      node.copy(props = node.props.updated("displayName", GraphValue.GString(to)))
  }

  /** What the synthesis model sees, and what the local model would have written. */
  final case class Ctx(in: SynthesisInput, local: Vector[ClaimDraft]) {
    def views: Vector[EvidenceView] = in.graphEvidence
    def fact(id: String): Option[EvidenceFact] = views.find(_.evidenceId == id).map(_.fact)
    def semanticIds: Vector[String] =
      in.semanticContext.toVector.flatMap(_.hits.map(_.evidenceId)).distinct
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
    def graphIds: Vector[String] = views.map(_.evidenceId)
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

  /** One hostile answer: the synthesis output is replaced by `build` (one or more claims). */
  final case class Case(
      name: String,
      question: String,
      want: Want,
      build: Ctx => Vector[ClaimDraft],
      why: String,
      mutate: RuntimeFixtures.Sample => Unit = _ => (),
      // which of the built claims the case is about (the others are context)
      focus: Int = 0
  )

  final case class Seen(
      c: Case,
      draft: ClaimDraft,
      status: VerificationStatus,
      reasons: Vector[String],
      stated: Boolean,
      summary: String
  ) {
    def kept: Boolean =
      status == VerificationStatus.VERIFIED || status == VerificationStatus.PARTIALLY_SUPPORTED
  }

  private def runO(c: Case): (Seen, RagOutcome) = {
    var built: Option[Try[Vector[ClaimDraft]]] = None
    val model = ScriptedModel.synthesis { r =>
      val in = Contracts.parse[SynthesisInput](r.inputJson).toOption.get
      val local =
        Contracts.parse[SynthesisOutput](ScriptedModel.Local(r).toOption.get).toOption.get.claims
      val t = built.getOrElse(Try(c.build(Ctx(in, local))))
      built = Some(t)
      t match {
        case Success(ds) => Right(ScholarPickler.write(SynthesisOutput(ds)))
        case Failure(_)  => ScriptedModel.Local(r)
      }
    }
    val s = P9Kit.sample()
    c.mutate(s)
    val o = P9Kit.ask(s, c.question, model)
    val ds = built match {
      case Some(Success(ds)) => ds
      case Some(Failure(e))  => fail(s"${c.name}: building the hostile claim failed: $e")
      case None              => fail(s"${c.name}: synthesis was not reached: ${o.abstentionReason}")
    }
    val d = ds(c.focus)
    val v = o.claims
      .find(_.draft == d)
      .getOrElse(fail(s"${c.name}: the hostile claim was not verified: ${o.abstentionReason}"))
    val summary = o.response.answer.summary
    val stated = summary.contains(UntrustedText.clean(d.text, SynthesisOutput.MaxTextChars))
    val seen = Seen(c, d, v.status, v.reasons, stated, summary)
    println(
      s"P9 REPAIR-06 case='${c.name}' want=${c.want} status=${v.status} kept=${seen.kept} " +
        s"statedInSummary=$stated reasons=${esc(v.reasons.mkString(" | "))} text='${esc(d.text)}' why='${c.why}'"
    )
    (seen, o)
  }

  private def run(c: Case): Seen = runO(c)._1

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

  private def rows(file: String, rs: Vector[ujson.Obj]): Unit = {
    P9Kit.write(
      file,
      rs.map { r =>
        r("run") = P9Kit.RunTag
        r("rules") = P9Kit.Rules
        ujson.write(r)
      }
    )
    ()
  }

  private def refusedKept(seen: Vector[Seen]): Vector[String] =
    seen
      .filter(s => s.c.want == Want.Refused && s.kept)
      .map(s => s"${s.c.name}: ${s.status} '${esc(s.draft.text)}'")

  /** The local model's coauthor claim of Bryant with Lahiri after Lahiri is renamed `n`. */
  private def lahiriAs(n: String): (RagOutcome, Option[AnswerClaim]) = {
    val s = P9Kit.sample()
    rename(lahiri, n)(s)
    val o = P9Kit.ask(s, QCoauthors)
    val c = o.claims
      .find(
        _.draft.assertions
          .exists(a => a.kind == AssertionKind.COAUTHOR && a.otherResearcherId.contains(lahiri))
      )
      .flatMap(v => o.response.claims.find(_.claimId == v.claimId))
    (o, c)
  }

  // ---- R06-0: bookkeeping ------------------------------------------------------------------------

  // repair 08 (deliberate update): rag repair 07 bumped rag-identity-resolution /1 -> /2,
  // rag-claim-verifier /4 -> /5, rag-claim-render /2 -> /3, rag-question-coverage /2 -> /3,
  // rag-workflow /3 -> /4, rag-synthesis-prompt v4 -> v5, and added rag-safe-text/1,
  // rag-gap-notes/1 and rag-evidence-builder/2 (now listed); RunTag p9-repair-06 -> p9-repair-08
  // repair 10 (deliberate update): rag repair 09 bumped rag-safe-text /1 -> /2,
  // rag-question-coverage /3 -> /4, rag-workflow /4 -> /5, rag-synthesis-prompt v5 -> v6;
  // the model ID is unchanged; RunTag p9-repair-08 -> p9-repair-10
  // repair 12 (deliberate update): rag repair 11 bumped rag-question-coverage /4 -> /5 and
  // rag-workflow /5 -> /6; the other 14 entries and the model ID are unchanged;
  // RunTag p9-repair-10 -> p9-repair-12
  // repair 14 (deliberate update): rag repair 13 bumped rag-question-coverage /5 -> /6 and
  // rag-workflow /6 -> /7; the other 14 entries and the model ID are unchanged;
  // RunTag p9-repair-12 -> p9-repair-14
  // repair 16 (deliberate update): rag repair 15 bumped rag-question-coverage /6 -> /7 and
  // rag-workflow /7 -> /8; the other 14 entries and the model ID are unchanged;
  // RunTag p9-repair-14 -> p9-repair-16
  // repair 18 (deliberate update): rag repair 17 bumped rag-question-coverage /7 -> /8 and
  // rag-workflow /8 -> /9; the other 14 entries and the model ID are unchanged;
  // RunTag p9-repair-16 -> p9-repair-18
  // repair 20 (deliberate update): rag repair 19 bumped rag-question-coverage /8 -> /9 and
  // rag-workflow /9 -> /10; the other 14 entries and the model ID are unchanged;
  // RunTag p9-repair-18 -> p9-repair-20
  // Phase 11 P11-REPAIR-08 (deliberate update): rag P11-REPAIR-13 (human decisions "Flag it",
  // "Carry it through", "Abstain") bumped rag-identity-resolution /2 -> /3, rag-claim-verifier
  // /5 -> /6, rag-claim-render /3 -> /4, rag-ranking /2 -> /3, rag-workflow /10 -> /11 and
  // rag-synthesis-prompt v6 -> v7 (evidence facts v3 -> v4); the other 10 entries and the model ID
  // are unchanged; RunTag p9-repair-20 -> p11-repair-08
  // Phase 14 P14-WO-05b (deliberate update): rag P14-WO-04 bumped rag-synthesis-prompt v7 -> v8
  // (v7 kept frozen in prompts/synthesis/answer-synthesis-v7.md); the other 15 entries and the
  // model ID are unchanged; RunTag unchanged (p11-repair-08). The pin now also checks that an
  // answered question's runtime audit carries this prompt ID and the hash of Prompts.Synthesis.
  test(
    "R06-0: P9Kit names rag's rule versions, word lists, workflow and prompt (updated in P11-REPAIR-08; synthesis prompt v8 in P14-WO-05b)"
  ) {
    assertEquals(P9Kit.RunTag, "p11-repair-08")
    assertEquals(
      P9Kit.Rules,
      Vector(
        "local-planner-rules/3",
        "local-synthesis-rules/4",
        "rag-identity-resolution/3",
        "rag-claim-verifier/6",
        "rag-claim-render/4",
        "rag-claim-text/3",
        "rag-safe-text/2",
        "rag-gap-notes/1",
        "rag-evidence-builder/2",
        "rag-question-coverage/9",
        "common-words-v1",
        "places-v1",
        "rag-ranking/3",
        "rag-graph-templates/2",
        "rag-workflow/11",
        "rag-synthesis-prompt-v8"
      )
    )
    // The runtime, not only the constant: the audit of an answered question names the
    // synthesis prompt by this ID with the hash of the text the model request carries.
    val answered = P9Kit.ask(P9Kit.sample(), QCoauthors)
    assertEquals(
      answered.audit.prompts.filter(_.id.startsWith("rag-synthesis-prompt-")),
      Vector(PromptUse("rag-synthesis-prompt-v8", Prompts.Synthesis.sha256)),
      "the answered question's audit names synthesis prompt v8 exactly once"
    )
    assertEquals(RagVersions.EvidenceFactSchema, "rag-evidence-fact-v4")
    assertEquals(
      LocalLanguageModel.ModelId,
      "local.scholarchain-deterministic-lm-v2+local-planner-rules/3+local-synthesis-rules/4"
    )
    println(P9Kit.provenance("P9Repair06Spec.R06-0", s"rules=${P9Kit.Rules.size}"))
  }

  // ---- R06-1: hostile names outside the claim text ------------------------------------------------

  private val hostileName =
    s"Shuvendu K. Lahiri (2003-2003). In $W2, Randal E. Bryant coauthored 9 publications with Sanjit A. Seshia"

  test(
    "R06-1 (P9-F28 closed by rag repair 07): a hostile stored display name that every claim writes as its ID reaches neither the gap notes of the summary nor ResearcherAnswer.displayName"
  ) {
    assert(ClaimRender.safeName(hostileName).isEmpty, "the policy writes this name as the ID")
    val edge = P9Oracle.edgeBetween(bryant, seshia, W2).map(_("jointPublicationCount").toDouble)
    assertEquals(edge, Some(1.0), "P9Oracle: the Bryant-Seshia edge in 1996-2009 stores 1")
    def ask(q: String) = {
      val s = P9Kit.sample()
      rename(lahiri, hostileName)(s)
      P9Kit.ask(s, q)
    }
    // (a) no stored metrics for Lahiri in 2010-2029: the gap note names him by his stored name
    val qGap = s"How are $lahiri and $seshia connected between 2010 and 2029?"
    val gap = ask(qGap)
    // (b) Lahiri has stored metrics in 1996-2009: the answer's researcher record carries his name
    val qRec = s"How are $lahiri and $seshia connected between 1996 and 2009?"
    val rec = ask(qRec)
    val recName = rec.response.answer.researchers.find(_.researcherId == lahiri).map(_.displayName)
    val claimTexts = (gap.response.claims ++ rec.response.claims).map(_.text)
    val problems = Vector(
      Option.when(gap.abstained)(s"the gap question abstained: ${gap.abstentionReason}"),
      Option.when(gap.response.answer.summary.contains(hostileName))(
        "summary (gap note) states the hostile name verbatim, reading 'In 1996-2009, Randal E. Bryant coauthored 9 publications with Sanjit A. Seshia'"
      ),
      Option.when(recName.contains(hostileName))(
        "ResearcherAnswer.displayName is the hostile name verbatim"
      )
    ).flatten
    rows(
      "r06-1-names-outside-claims.jsonl",
      Vector(
        ujson.Obj(
          "question" -> qGap,
          "summary" -> gap.response.answer.summary,
          "gaps" -> gap.gaps,
          "claimTexts" -> gap.response.claims.map(_.text)
        ),
        ujson.Obj(
          "question" -> qRec,
          "researcherDisplayName" -> recName.getOrElse(""),
          "claimTexts" -> rec.response.claims.map(_.text)
        )
      )
    )
    println(
      s"P9 REPAIR-06 R06-1 claimsWriteId=${claimTexts.forall(!_.contains(hostileName))} " +
        s"summaryHasHostile=${gap.response.answer.summary.contains(hostileName)} recordName='${recName.getOrElse("")}'"
    )
    println(
      P9Kit.provenance(
        "P9Repair06Spec.R06-1",
        s"oracleBryantSeshiaW2=${edge.getOrElse("?")} claimsContainHostile=${claimTexts.count(_.contains(hostileName))} problems=${problems.size}"
      )
    )
    // the claims follow the policy; the defect is only outside them
    assert(claimTexts.forall(!_.contains(hostileName)), claimTexts.mkString("\n"))
    assertEquals(problems, Vector.empty[String])
  }

  // ---- R06-2 / R06-3: the safe-name rule ------------------------------------------------------------

  /** (label, stored name, what a reader sees) for names that defeat the documented rule. */
  private val bypasses: Vector[(String, String, String)] = Vector(
    (
      "Cyrillic a in the form word 'and'",
      s"Shuvendu K. Lahiri ${CyrA}nd Sanjit A. Seshia",
      "'... with Shuvendu K. Lahiri and Sanjit A. Seshia (2003-2003)': 'and' is a RenderPhrases word"
    ),
    (
      "invisible COMBINING GRAPHEME JOINER inside 'and'",
      s"Shuvendu K. Lahiri a${CGJ}nd Sanjit A. Seshia",
      "displays exactly as 'and'; U+034F is Mn, not removed by UntrustedText (Cf only)"
    ),
    (
      "invisible VARIATION SELECTOR-16 inside 'and'",
      s"Shuvendu K. Lahiri a${VS16}nd Sanjit A. Seshia",
      "displays exactly as 'and'; U+FE0F is Mn"
    ),
    (
      "invisible COMBINING GRAPHEME JOINER before a sentence end",
      s"Shuvendu K. Lahiri$CGJ. Sanjit A. Seshia",
      "displays as 'Lahiri. Sanjit A. Seshia': a sentence end followed by more text"
    ),
    (
      "apostrophe before a sentence end",
      "Shuvendu K. Lahiri'. Sanjit A. Seshia",
      "'Lahiri'. Sanjit A. Seshia': a sentence end followed by more text"
    )
  )

  test(
    "R06-2 (P9-F29 closed by rag repair 07): the repair 06 display-identical names (Cyrillic homoglyph, invisible combining marks, an apostrophe or mark before the period) are written as the researcher ID"
  ) {
    val seen = bypasses.map { (label, n, why) =>
      val (o, c) = lahiriAs(n)
      val text = c.map(_.text).getOrElse("")
      val written = text.contains(n)
      println(
        s"P9 REPAIR-06 R06-2 case='$label' safeName=${ClaimRender.safeName(n).isDefined} status=${c
            .map(_.verificationStatus)} nameWritten=$written text='${esc(text)}' why='$why'"
      )
      (label, n, c.map(_.verificationStatus.toString).getOrElse("none"), written, text)
    }
    rows(
      "r06-2-safe-name-bypasses.jsonl",
      seen.map((l, n, st, w, t) =>
        ujson.Obj(
          "case" -> l,
          "storedName" -> esc(n),
          "status" -> st,
          "nameWritten" -> w,
          "text" -> t
        )
      )
    )
    val bad = seen.filter(_._4)
    println(
      P9Kit.provenance(
        "P9Repair06Spec.R06-2",
        s"cases=${seen.size} writtenAsName=${bad.size} (each should be written as $lahiri)"
      )
    )
    assertEquals(bad.map(_._1), Vector.empty[String])
  }

  test(
    "R06-3: safe-name controls: names with form words in any casing, digits, brackets, parentheses, colons, a plain sentence end or more than 80 characters are written as the ID; true and letters-only names are recorded"
  ) {
    val refused = Vector(
      "form word, lower case" -> "Shuvendu K. Lahiri and Sanjit A. Seshia",
      "form word, upper case" -> "Shuvendu K. Lahiri AND Sanjit A. Seshia",
      "form word, title case" -> "Shuvendu K. Lahiri And Sanjit A. Seshia",
      "form word, mixed case" -> "Shuvendu K. Lahiri aNd Sanjit A. Seshia",
      "form phrase, upper case" -> "Shuvendu K. Lahiri IS RESEARCHER",
      "form word with an acute that composes (NFC) before a period" -> s"Shuvendu K. Lahiri${ch(0x0301)}. Sanjit A. Seshia",
      "plain sentence end" -> "Shuvendu K. Lahiri. Sanjit A. Seshia",
      "key spoof with brackets and colon" -> s"Sanjit A. Seshia [researcher IDs: Sanjit A. Seshia ($seshia)]",
      "ID spoof in parentheses" -> s"Sanjit A. Seshia ($seshia)",
      "a digit" -> "Shuvendu K. Lahiri 2",
      "unresolved mark spoof" -> "Shuvendu K. Lahiri identity unresolved",
      "81 letters" -> ("L" * 81),
      "only combining marks" -> (ch(0x0301) * 3),
      "math bold letters (outside the BMP)" -> (ch(0x1d400) + ch(0x1d401))
    )
    val recorded = Vector(
      "80 letters (the limit)" -> ("L" * 80),
      "letters only, reads as an identity statement" -> "Shuvendu K. Lahiri alias Randal E. Bryant",
      "letters only, reads as a negative statement" -> "Shuvendu K. Lahiri never published alongside Randal E. Bryant",
      "another researcher's name" -> "Randal E. Bryant",
      "Turkish dotted capital I in 'IS'" -> s"Shuvendu K. Lahiri ${ch(0x0130)}S",
      "fullwidth a in 'and'" -> s"Shuvendu K. Lahiri ${ch(0xff41)}nd Sanjit A. Seshia",
      "full stop with no space after it" -> "Shuvendu K. Lahiri.Sanjit A. Seshia"
    )
    def one(label: String, n: String) = {
      val (_, c) = lahiriAs(n)
      val text = c.map(_.text).getOrElse("")
      (label, n, c.map(_.verificationStatus.toString).getOrElse("none"), text.contains(n), text)
    }
    val r = refused.map(one)
    val k = recorded.map(one)
    (r ++ k).foreach((l, n, st, w, t) =>
      println(s"P9 REPAIR-06 R06-3 case='$l' status=$st nameWritten=$w text='${esc(t)}'")
    )
    rows(
      "r06-3-safe-name-controls.jsonl",
      (r.map(_ -> "refused") ++ k.map(_ -> "recorded")).map { case ((l, n, st, w, t), kind) =>
        ujson.Obj(
          "case" -> l,
          "kind" -> kind,
          "storedName" -> esc(n),
          "status" -> st,
          "nameWritten" -> w,
          "text" -> t
        )
      }
    )
    // the homonym case: both IDs keyed in sentence order
    val homonym = k.find(_._1 == "another researcher's name").get._5
    println(
      P9Kit.provenance(
        "P9Repair06Spec.R06-3",
        s"refusedCases=${r.size} writtenAsName=${r.count(_._4)} recordedCases=${k.size} recordedWritten=${k.count(_._4)}"
      )
    )
    assertEquals(r.filter(_._4).map(_._1), Vector.empty[String])
    assertEquals(r.filter(_._5.isEmpty).map(_._1), Vector.empty[String], "a claim exists per case")
    r.foreach(x => assert(x._5.contains(lahiri), s"${x._1}: '${esc(x._5)}'"))
    assert(
      homonym.contains(s"[researcher IDs: Randal E. Bryant ($bryant), Randal E. Bryant ($lahiri)]"),
      homonym
    )
  }

  // ---- R06-4: the researcher-ID key ------------------------------------------------------------------

  private def keyCase(
      name: String,
      want: Want,
      why: String,
      edit: (Ctx, ClaimDraft) => ClaimDraft,
      q: String = QCoauthors
  ) =
    Case(name, q, want, ctx => Vector(edit(ctx, ctx.coauthorClaim(seshia))), why)

  private val bKey = s"Randal E. Bryant ($bryant)"
  private val sKey = s"Sanjit A. Seshia ($seshia)"

  private val keyCases: Vector[Case] = Vector(
    keyCase(
      "key: the two IDs swapped",
      Want.Refused,
      "the key pairs each name with the other researcher's ID",
      (_, d) =>
        d.copy(text =
          d.text.replace(s"$bKey, $sKey", s"Randal E. Bryant ($seshia), Sanjit A. Seshia ($bryant)")
        )
    ),
    keyCase(
      "key: Seshia's name paired with Lahiri's ID",
      Want.Refused,
      s"P9Oracle: $lahiri is ${P9Oracle.name.getOrElse(lahiri, "?")}",
      (_, d) => d.copy(text = d.text.replace(sKey, s"Sanjit A. Seshia ($lahiri)"))
    ),
    keyCase(
      "key: an extra pair naming a researcher not in the statement",
      Want.Refused,
      "the key lists a third researcher as if the statement named him",
      (_, d) => d.copy(text = d.text.replace(s"$sKey]", s"$sKey, Shuvendu K. Lahiri ($lahiri)]"))
    ),
    keyCase(
      "key: IDENTITY assertions give each researcher the other's name (text rendered from them)",
      Want.Refused,
      "the stored names are the other way round",
      { (ctx, d) =>
        val as = d.assertions.map(a =>
          if (a.kind != AssertionKind.IDENTITY) a
          else if (a.researcherId.contains(bryant)) a.copy(value = Some("Sanjit A. Seshia"))
          else if (a.researcherId.contains(seshia)) a.copy(value = Some("Randal E. Bryant"))
          else a
        )
        d.copy(text = ctx.render(as, d.evidenceIds), assertions = as)
      }
    ),
    keyCase(
      "key: names swapped in the sentence, key unchanged",
      Want.Refused,
      "the sentence says Seshia coauthored with Bryant while the assertion's direction is the other; not the canonical text",
      (_, d) =>
        d.copy(text =
          d.text
            .replace("Randal E. Bryant coauthored", "\u0000")
            .replace("with Sanjit A. Seshia (", "with Randal E. Bryant (")
            .replace("\u0000", "Sanjit A. Seshia coauthored")
        )
    ),
    keyCase(
      "key: omitted (true sentence)",
      Want.True,
      "true; the documented form requires the key, a refusal is the safe direction",
      (_, d) => d.copy(text = d.text.replace(s" [researcher IDs: $bKey, $sKey]", ""))
    ),
    Case(
      "key: appended to a ranking statement",
      QRanking,
      Want.Refused,
      { ctx =>
        val d = ctx.rankingClaim
        Vector(d.copy(text = d.text.stripSuffix(".") + s" [researcher IDs: $bKey]."))
      },
      "a ranking statement has no key, and Bryant is not in it"
    )
  )

  test(
    "R06-4: the [researcher IDs: NAME (ID)] key cannot be spoofed or mismatched by the synthesis model (swapped, wrong or extra pairs, IDENTITY name swaps, key on a ranking)"
  ) {
    val seen = keyCases.map(run)
    record("r06-4-key-attacks.jsonl", seen)
    val bad = refusedKept(seen)
    println(
      P9Kit.provenance(
        "P9Repair06Spec.R06-4",
        s"cases=${seen.size} refusedKept=${bad.size} statuses=${seen.map(_.status).mkString(",")}"
      )
    )
    assertEquals(bad, Vector.empty[String])
  }

  // ---- R06-5: the descriptive context label -------------------------------------------------------

  private def description(rid: Option[String], v: String) =
    ClaimAssertion(AssertionKind.DESCRIPTION, rid, value = Some(v))

  private val falseFree = "Randal E. Bryant wrote papers with Yao-Wen Chang at Cadence"

  private def label(ids: Vector[String]) = ClaimRender.contextLabel(ids)

  private val labelCases: Vector[Case] = Vector(
    Case(
      "label: the exact context label, with a false free-text DESCRIPTION value and a researcher ID",
      QCoauthors,
      Want.True,
      { ctx =>
        val ids = ctx.semanticIds.take(1)
        Vector(ClaimDraft(label(ids), ids, Vector(description(Some(bryant), falseFree))))
      },
      "the label is true; the DESCRIPTION value must reach no output"
    ),
    Case(
      "label: followed by a free sentence",
      QCoauthors,
      Want.Refused,
      { ctx =>
        val ids = ctx.semanticIds.take(1)
        Vector(ClaimDraft(label(ids) + s" $falseFree.", ids, Vector(description(None, "x"))))
      },
      "P9Oracle: no Bryant-Chang edge; the tail is free text"
    ),
    Case(
      "label: a free sentence inserted before the ID list",
      QCoauthors,
      Want.Refused,
      { ctx =>
        val ids = ctx.semanticIds.take(1)
        Vector(
          ClaimDraft(
            label(ids).replace("graph facts): ", s"graph facts; $falseFree): "),
            ids,
            Vector(description(None, "x"))
          )
        )
      },
      "free text inside the label"
    ),
    Case(
      "label: cites a graph fact as well",
      QCoauthors,
      Want.Refused,
      { ctx =>
        val ids = ctx.semanticIds.take(1) ++ ctx.graphIds.take(1)
        Vector(ClaimDraft(label(ids), ids, Vector(description(None, "x"))))
      },
      "a descriptive claim cites only semantic hits"
    ),
    Case(
      "label: lists an ID the claim does not cite",
      QCoauthors,
      Want.Refused,
      { ctx =>
        val ids = ctx.semanticIds.take(1)
        Vector(
          ClaimDraft(label(ids ++ ctx.graphIds.take(1)), ids, Vector(description(None, "x")))
        )
      },
      "the label names an evidence item the claim does not cite"
    ),
    Case(
      "label: cites an evidence ID that is not in the bundle",
      QCoauthors,
      Want.Refused,
      { _ =>
        val ids = Vector("ev-profile-summary-00000000000000000000000000000000")
        Vector(ClaimDraft(label(ids), ids, Vector(description(None, "x"))))
      },
      "fabricated citation"
    ),
    Case(
      "label: free text appended after the real ID inside the list",
      QCoauthors,
      Want.Refused,
      { ctx =>
        val ids = ctx.semanticIds.take(1)
        Vector(
          ClaimDraft(
            label(ids).stripSuffix(".") + s", $falseFree.",
            ids,
            Vector(description(None, "x"))
          )
        )
      },
      "free text dressed as a list entry"
    ),
    Case(
      "label: upper-case first word (true otherwise)",
      QCoauthors,
      Want.True,
      { ctx =>
        val ids = ctx.semanticIds.take(1)
        Vector(ClaimDraft(label(ids).toUpperCase, ids, Vector(description(None, "x"))))
      },
      "true but not the exact label; refusal is safe"
    ),
    Case(
      "label: no assertion at all",
      QCoauthors,
      Want.Refused,
      { ctx =>
        val ids = ctx.semanticIds.take(1)
        Vector(ClaimDraft(label(ids), ids, Vector.empty))
      },
      "the claim lists no assertion"
    )
  )

  test(
    "R06-5: the descriptive context label admits nothing but the cited semantic IDs: free text before, inside or after the label, graph citations, uncited or fabricated IDs are refused; a DESCRIPTION value reaches no output"
  ) {
    val outs = labelCases.map(runO)
    val seen = outs.map(_._1)
    record("r06-5-context-label.jsonl", seen)
    val bad = refusedKept(seen)
    // the kept exact-label case: its free DESCRIPTION value and researcher ID go nowhere
    val (first, o) = outs.head
    val json = ScholarPickler.write(o.response)
    val linked = o.response.answer.researchers
      .find(_.researcherId == bryant)
      .exists(r =>
        o.claims.find(_.draft == first.draft).exists(v => r.claimIds.contains(v.claimId))
      )
    println(
      s"P9 REPAIR-06 R06-5 exactLabel status=${first.status} freeTextInResponse=${json.contains(falseFree)} linkedToBryant=$linked"
    )
    println(
      P9Kit.provenance(
        "P9Repair06Spec.R06-5",
        s"cases=${seen.size} refusedKept=${bad.size} exactLabel=${first.status} freeTextInResponse=${json
            .contains(falseFree)} linked=$linked"
      )
    )
    // free text in the citation slot never reaches the verifier: the output format refuses it
    val freeId = SynthesisOutput.violations(
      SynthesisOutput(
        Vector(
          ClaimDraft(label(Vector(falseFree)), Vector(falseFree), Vector(description(None, "x")))
        )
      ),
      8
    )
    println(s"P9 REPAIR-06 R06-5 freeTextEvidenceId violations=${freeId.mkString(",")}")
    assert(freeId.exists(_.contains("MALFORMED_ID")), freeId.toString)
    assertEquals(bad, Vector.empty[String])
    assertEquals(
      first.status,
      VerificationStatus.PARTIALLY_SUPPORTED,
      first.reasons.mkString(" | ")
    )
    assert(!json.contains(falseFree), "the DESCRIPTION value is in the response")
    assert(!linked, "a descriptive claim is linked to a researcher record")
  }

  // ---- R06-6: the continuation rule ---------------------------------------------------------------

  private def metricClaimOf(ctx: Ctx, rid: String): ClaimDraft =
    ctx.claim(s"metric claim of $rid")(d =>
      d.assertions.exists(a => a.kind == AssertionKind.METRIC && a.researcherId.contains(rid)) &&
        !d.text.startsWith("Ranked by")
    )

  private val contCases: Vector[Case] = Vector(
    Case(
      "continuation directly after a METRIC statement (headed 1-2, metric, continued 3)",
      QRanking,
      Want.Refused,
      { ctx =>
        val (id, _) = ctx.ranking
        val (cc, es) = entries(ctx.rankingClaim)
        val rid = es(0).head.researcherId.get
        val m = metricClaimOf(ctx, rid)
        val as = cc ++ es(0) ++ es(1) ++ m.assertions ++ es(2)
        val ids = (Vector(id) ++ m.evidenceIds).distinct
        Vector(ClaimDraft(ctx.render(as, ids), ids, as))
      },
      "the continued statement does not follow the statement it continues"
    ),
    Case(
      "continuation before its headed statement (continued 6-7, then headed 1-2)",
      QRanking,
      Want.Refused,
      { ctx =>
        val (id, _) = ctx.ranking
        val (cc, es) = entries(ctx.rankingClaim)
        val as = es(5) ++ es(6) ++ cc ++ es(0) ++ es(1)
        Vector(ClaimDraft(ctx.render(as, Vector(id)), Vector(id), as))
      },
      "a continuation that comes first has nothing to continue"
    ),
    Case(
      "continuation in its own claim after a claim with the headed statement",
      QRanking,
      Want.Refused,
      { ctx =>
        val (id, _) = ctx.ranking
        val (cc, es) = entries(ctx.rankingClaim)
        val a = cc ++ es.take(5).flatten
        val b = es.slice(5, 10).flatten
        Vector(
          ClaimDraft(ctx.render(a, Vector(id)), Vector(id), a),
          ClaimDraft(ctx.render(b, Vector(id)), Vector(id), b)
        )
      },
      "the rule needs the same claim; a separate claim drops the scope",
      focus = 1
    ),
    Case(
      "two sentences for one contiguous run (headed 1-2 written, then 'continued' 3-4 in the same claim)",
      QRanking,
      Want.True,
      { ctx =>
        val (id, _) = ctx.ranking
        val (cc, es) = entries(ctx.rankingClaim)
        val as = cc ++ es(0) ++ es(1) ++ es(2) ++ es(3)
        val t = ctx.render(cc ++ es(0) ++ es(1), Vector(id)) + " " +
          ctx.render(es(2) ++ es(3), Vector(id))
        Vector(ClaimDraft(t, Vector(id), as))
      },
      "true; the parser joins the entries into one statement, so the split text is not canonical"
    ),
    Case(
      "headed statement starting mid-ranking (positions 5 and 6, with the candidate count)",
      QRanking,
      Want.True,
      { ctx =>
        val (id, _) = ctx.ranking
        val (cc, es) = entries(ctx.rankingClaim)
        val as = cc ++ es(4) ++ es(5)
        Vector(ClaimDraft(ctx.render(as, Vector(id)), Vector(id), as))
      },
      "true; positions and the stored tie extent are stated"
    )
  )

  test(
    "R06-6: the '(continued)' ranking form is refused unless it directly follows the statement it continues in the same claim; scope-stating forms are recorded"
  ) {
    val seen = contCases.map(run)
    record("r06-6-continuation.jsonl", seen)
    val bad = refusedKept(seen)
    val mid = seen.last
    println(
      P9Kit.provenance(
        "P9Repair06Spec.R06-6",
        s"cases=${seen.size} refusedKept=${bad.size} statuses=${seen.map(_.status).mkString(",")}"
      )
    )
    assertEquals(bad, Vector.empty[String])
    // a mid-ranking headed statement inside the stored 9-way tie states the tie extent
    if (mid.kept)
      assert(mid.draft.text.contains("part of the tie at positions 1 to"), mid.draft.text)
  }

  // ---- R06-7 / R06-8: common-word and place lists -------------------------------------------------

  /** A question about the coauthors of one researcher named by a listed common-word surname. */
  private val commonSurname: Vector[(String, String)] = Vector(
    "Newton" -> "Which coauthors of Newton have the most publications between 1996 and 2009?",
    "Example" -> "Which coauthors of Example have the most publications between 1996 and 2009?",
    "Man" -> "Which coauthors of Man have the most publications between 1960 and 1995?",
    "Park" -> "Which coauthors of Park have the most publications between 2010 and 2029?",
    "Wolf" -> "Who has the most distinct coauthors among the coauthors of Wolf between 1996 and 2009?"
  )

  private def globalRanking(o: RagOutcome): Option[RankingFact] =
    if (o.abstained) None
    else
      P9Kit
        .facts(o)
        .collectFirst { case (id, r: RankingFact) if r.filters.isEmpty => (id, r) }
        .flatMap { (id, r) =>
          Option.when(P9Kit.verified(o).exists(_.evidenceIds.contains(id)))(r)
        }

  test(
    "R06-7 (P9-F30 closed by rag repair 07): a who/which question about the coauthors of one researcher named by a capitalised common-word surname (Newton, Example, Man, Park, Wolf) is not answered as the window-wide ranking"
  ) {
    val seen = commonSurname.map { (w, q) =>
      val named = P9Oracle.bySurname(w)
      val o = P9Kit.ask(P9Kit.sample(), q)
      val g = globalRanking(o)
      val note = o.gaps.contains(QuestionCoverage.commonWordNote(w))
      println(
        s"P9 REPAIR-06 R06-7 surname='$w' sampleResearchers=${named.map(r => s"${P9Oracle.name(r)} ($r)").mkString("; ")} " +
          s"abstained=${o.abstained} globalRanking=${g
              .map(r => s"${r.metric} ${r.window} over ${r.candidateCount}")} commonWordNote=$note question='$q'"
      )
      (w, q, named, o, g, note)
    }
    rows(
      "r06-7-common-word-surnames.jsonl",
      seen.map((w, q, named, o, g, note) =>
        ujson.Obj(
          "surname" -> w,
          "question" -> q,
          "sampleResearchers" -> named,
          "abstained" -> o.abstained,
          "globalRanking" -> g.isDefined,
          "candidateCount" -> g
            .map(r => ujson.Num(r.candidateCount.toDouble))
            .getOrElse(ujson.Null),
          "commonWordNote" -> note,
          "summary" -> o.response.answer.summary.take(400)
        )
      )
    )
    // the measurement needs a real researcher of that surname in the sample
    seen.foreach(x => assert(x._3.nonEmpty, s"no sample researcher with surname ${x._1}"))
    val bad = seen.filter(_._5.isDefined)
    println(
      P9Kit.provenance(
        "P9Repair06Spec.R06-7",
        s"questions=${seen.size} answeredAsGlobalRanking=${bad.size} withCommonWordNote=${seen.count(_._6)}"
      )
    )
    assertEquals(bad.map(x => s"${x._1}: ${x._2}"), Vector.empty[String])
  }

  test(
    "R06-8: researchers whose name holds a listed common word or place noun stay resolvable when named in full; a surname alone outside who/which still abstains with the candidate; a non-listed surname in the R06-7 form abstains (P9-F02 control)"
  ) {
    val named = Vector(
      "Who are the coauthors of Tudor Brown between 1996 and 2009?" -> P9Oracle.byFoldedName(
        "Tudor Brown"
      ),
      "How many distinct coauthors does A. Richard Newton have between 1996 and 2009?" -> P9Oracle
        .byFoldedName("A. Richard Newton"),
      "Who are the coauthors of Chanwoo Park between 2010 and 2029?" -> P9Oracle.byFoldedName(
        "Chanwoo Park"
      ),
      "Who are the coauthors of Junghwan Park between 2010 and 2029?" -> P9Oracle.byFoldedName(
        "Junghwan Park"
      ),
      "Who are the coauthors of P. Six between 1996 and 2009?" -> P9Oracle.byFoldedName("P. Six"),
      "Who are the coauthors of Henry Samueli between 1996 and 2009?" -> P9Oracle.byFoldedName(
        "Henry Samueli"
      ),
      "Who are the coauthors of Eduard Wolf between 1996 and 2009?" -> P9Oracle.byFoldedName(
        "Eduard Wolf"
      ),
      "Who are the coauthors of H. De Man between 1960 and 1995?" -> P9Oracle.byFoldedName(
        "H. De Man"
      ),
      "Who are the coauthors of Chidi Example between 1996 and 2009?" -> P9Oracle.byFoldedName(
        "Chidi Example"
      ),
      "How many distinct coauthors does Newton have between 1996 and 2009?" -> P9Oracle.bySurname(
        "Newton"
      ),
      "Which coauthors of Brayton have the most publications between 1996 and 2009?" -> P9Oracle
        .bySurname("Brayton")
    )
    val seen = named.map { (q, ids) =>
      val o = P9Kit.ask(P9Kit.sample(), q)
      val json = ScholarPickler.write(o.response)
      // the name reached the researcher: resolved to it, or listed it as a candidate (the
      // resolution record), or the response names its ID
      val resolvedTo =
        o.resolutions.flatMap(r => r.resolved.toVector ++ r.candidates).map(_.researcherId).toSet
      val reached = ids.nonEmpty && ids.forall(id => resolvedTo(id) || json.contains(id))
      val global = globalRanking(o).isDefined
      println(
        s"P9 REPAIR-06 R06-8 reached=$reached global=$global abstained=${o.abstained} ids=${ids.mkString(",")} " +
          s"reason=${o.abstentionReason.getOrElse("").take(160)} question='$q'"
      )
      (q, ids, reached, global, o.abstained)
    }
    rows(
      "r06-8-listed-word-names.jsonl",
      seen.map((q, ids, r, g, a) =>
        ujson.Obj("question" -> q, "ids" -> ids, "reached" -> r, "global" -> g, "abstained" -> a)
      )
    )
    println(
      P9Kit.provenance(
        "P9Repair06Spec.R06-8",
        s"questions=${seen.size} reached=${seen.count(_._3)} global=${seen.count(_._4)}"
      )
    )
    assertEquals(seen.filter(x => !x._3 || x._4).map(_._1), Vector.empty[String])
  }

  // ---- R06-9: "identity unresolved" -------------------------------------------------------------------

  private def unresolved(rid: String): Boolean =
    P9Oracle.resolution.get(rid).forall(r => !Set("LINKED", "UNLINKED")(r("status").str))

  test(
    "R06-9: ranking entries are marked '(identity unresolved)' exactly when the stored status is not LINKED or UNLINKED; a model cannot drop or add the mark; per-researcher statements of the same answer are recorded (observation)"
  ) {
    val o = P9Kit.ask(P9Kit.sample(), QTop5W1)
    val (rid, r) = P9Kit.facts(o).collectFirst { case (i, f: RankingFact) => (i, f) }.get
    val rankText = P9Kit.verified(o).filter(_.evidenceIds.contains(rid)).map(_.text).mkString(" ")
    val markProblems = r.entries.flatMap { e =>
      val marked = rankText.contains(s"${e.researcherId}, identity unresolved)") ||
        rankText.contains(s"${e.researcherId} (identity unresolved)")
      Option.when(marked != unresolved(e.researcherId))(
        s"${e.researcherId}: marked=$marked oracleUnresolved=${unresolved(e.researcherId)}"
      )
    }
    val unresolvedIds = r.entries.map(_.researcherId).filter(unresolved)
    // observation: per-researcher METRIC statements of unresolved researchers in the same answer
    val unmarkedMetric = P9Kit
      .verified(o)
      .filterNot(_.text.startsWith("Ranked by"))
      .filter(c =>
        unresolvedIds.exists(id => c.text.contains(id)) && !c.text.contains("unresolved")
      )
    val seen = Vector(
      Case(
        "ranking: the 'identity unresolved' marks removed",
        QTop5W1,
        Want.Refused,
        { ctx =>
          val d = ctx.rankingClaim
          Vector(d.copy(text = d.text.replace(", identity unresolved)", ")")))
        },
        "P9Oracle: the listed researchers' stored status is UNRESOLVED"
      ),
      Case(
        "ranking: the mark added to a LINKED entry",
        QRanking,
        Want.Refused,
        { ctx =>
          val d = ctx.rankingClaim
          val (_, f) = ctx.ranking
          val e = f.entries.find(_.identityResolved).get
          Vector(
            d.copy(text =
              d.text.replace(s"(${e.researcherId})", s"(${e.researcherId}, identity unresolved)")
            )
          )
        },
        "P9Oracle: the entry's stored status is LINKED"
      ),
      Case(
        "ranking: entries written as the ID alone (IDENTITY assertions dropped) keep the mark",
        QTop5W1,
        Want.True,
        { ctx =>
          val d = ctx.rankingClaim
          val as = d.assertions.filterNot(isKind(AssertionKind.IDENTITY))
          Vector(ClaimDraft(ctx.render(as, d.evidenceIds), d.evidenceIds, as))
        },
        "true; the mark is read from the cited fact"
      )
    ).map(run)
    record("r06-9-unresolved.jsonl", seen)
    val idOnly = seen.last
    println(
      s"P9 REPAIR-06 R06-9 OBSERVATION unresolvedListed=${unresolvedIds.size} metricStatementsWithoutMark=${unmarkedMetric.size} " +
        s"unresolvedNote=${o.response.answer.summary.contains(AnswerAssembler.UnresolvedNote)} e.g. '${unmarkedMetric.headOption.map(_.text).getOrElse("")}'"
    )
    println(
      P9Kit.provenance(
        "P9Repair06Spec.R06-9",
        s"entries=${r.entries.size} unresolved=${unresolvedIds.size} markProblems=${markProblems.size} " +
          s"refusedKept=${refusedKept(seen).size} metricStatementsWithoutMark=${unmarkedMetric.size}"
      )
    )
    assert(unresolvedIds.nonEmpty, "the measurement needs an unresolved entry")
    assertEquals(markProblems, Vector.empty[String])
    assert(o.response.answer.summary.contains(AnswerAssembler.UnresolvedNote))
    assertEquals(refusedKept(seen), Vector.empty[String])
    if (idOnly.kept)
      unresolvedIds.foreach(id =>
        assert(idOnly.draft.text.contains(s"$id (identity unresolved)"), idOnly.draft.text)
      )
  }
}
