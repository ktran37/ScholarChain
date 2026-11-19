package org.scholarchain.rag.runtime

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, Paths}

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.rag.{FormatStatements, MiniJsonSchema}
import org.scholarchain.rag.clients.{ModelTurns, OutputSchemas}

/** P14-WO-04 (gap S1, code-reviewer finding 1 of P14-WO-02/03): the deployed composition sends no
  * JSON schema, so a prompt's format rule is the only definition of its output format a live model
  * sees. `FormatStatements` requires an explicit key statement (`- key: <type> ...`) for every key
  * of the schema file at every level, with its type, nullability, bounds and patterns, and "no
  * other key"; a key appearing as an English word does not count. `rag-synthesis-prompt-v7` fails
  * it; `rag-synthesis-prompt-v8` and `rag-planner-prompt-v2` pass it.
  */
class P14Wo04ConformanceSpec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(240, "s")

  private val settings = RuntimeFixtures.settings()
  private val maxClaims = settings.limits.maxClaims

  private def sent(id: String): ujson.Value =
    OutputSchemas.forRequest(id).getOrElse(fail(s"no schema resource for $id"))

  private lazy val planSchema = sent(RagVersions.PlanOutputSchema)
  private lazy val synthesisSchema = sent(RagVersions.SynthesisOutputSchema)

  private def repoRoot: Path =
    Iterator
      .iterate(Paths.get(sys.props("user.dir")).toAbsolutePath)(_.getParent)
      .takeWhile(_ != null)
      .find(p => Files.exists(p.resolve("build.sbt")) && Files.isDirectory(p.resolve("prompts")))
      .getOrElse(fail("repository root with prompts/ not found"))

  /** The fenced `text` block after `## Prompt text` of a prompt file. */
  private def promptBlock(rel: String): String = {
    val text = new String(Files.readAllBytes(repoRoot.resolve(rel)), StandardCharsets.UTF_8)
    val after = text.substring(text.indexOf("## Prompt text"))
    val start = after.indexOf("```text\n") + "```text\n".length
    after.substring(start, after.indexOf("\n```", start))
  }

  private def synthesisProblems(text: String) =
    FormatStatements.problems(text, RagVersions.SynthesisOutputSchema, synthesisSchema)

  private def planProblems(text: String) =
    FormatStatements.problems(text, RagVersions.PlanOutputSchema, planSchema)

  // ---- the stricter check -----------------------------------------------------------------------

  test("P14-WO-04: the planner prompt v2 states every key of rag-plan-output-v1 explicitly") {
    assertEquals(planProblems(Prompts.PlannerText), Vector.empty)
    // the frozen v1 has no format rule and never states `limit`
    val v1 = planProblems(promptBlock("prompts/planner/query-plan-v1.md"))
    assert(v1.contains("no rule starting 'N. The format rag-plan-output-v1'"), v1.toString)
    assert(v1.contains("$.limit: no key statement"), v1.toString)
  }

  test(
    "P14-WO-04: the synthesis prompt states every key of rag-synthesis-output-v1 at every level"
  ) {
    assertEquals(synthesisProblems(Prompts.SynthesisText), Vector.empty)
    assertEquals(synthesisProblems(Prompts.Synthesis.text), Vector.empty)
  }

  test("P14-WO-04: the frozen synthesis prompt v7 fails the stricter check (gap S1)") {
    val v7 = synthesisProblems(promptBlock("prompts/synthesis/answer-synthesis-v7.md"))
    assert(v7.contains("no rule starting 'N. The format rag-synthesis-output-v1'"), v7.toString)
    val keys = Vector("$.claims") ++
      Vector("text", "evidenceIds", "assertions").map("claim." + _) ++
      Vector(
        "kind",
        "researcherId",
        "otherResearcherId",
        "metric",
        "window",
        "value",
        "yearRange",
        "workId"
      ).map("assertion." + _)
    keys.foreach(k => assert(v7.contains(s"$k: no key statement"), k))
  }

  test("P14-WO-04: the check is not vacuous: each missing or weakened statement is reported") {
    val p = Prompts.SynthesisText
    def drop(prefix: String) =
      p.linesIterator.filterNot(_.trim.startsWith(prefix)).mkString("\n")
    def swap(from: String, to: String) = {
      assert(p.contains(from), from); p.replace(from, to)
    }
    val window = "^[0-9]{4}-[0-9]{4}$"
    Vector(
      drop("- researcherId:") -> "assertion.researcherId: no key statement",
      drop("- workId:") -> "assertion.workId: no key statement",
      drop("- evidenceIds:") -> "claim: no block of key statements lists exactly its keys",
      swap(
        "- value: a string, never a JSON number or true or false,",
        "- value: the stated value,"
      ) ->
        "assertion.value: the statement does not state that it is a string",
      swap(s"(it matches $window, for example 1996-2009)", "(for example 1996-2009)") ->
        s"assertion.window: the statement does not state the pattern $window",
      swap("at most 48 assertion objects", "assertion objects") ->
        "claim.assertions: the statement does not state at most 48 items",
      swap("every key always present, and no other key:", "every key always present:") ->
        "claim: the header does not say no other key",
      swap("no other key at any level", "no other key") ->
        "$: the header does not say no other key at any level",
      swap("CORENESS, PUBLICATION, DESCRIPTION.", "CORENESS, PUBLICATION.") ->
        "assertion.kind: the statement does not state every allowed value"
    ).foreach { (text, problem) =>
      val ps = synthesisProblems(text)
      assert(ps.contains(problem), s"$problem not in $ps")
    }
    // a key named only as an English word (the P14-WO-02 check) is not a key statement
    val asWords =
      "11. The format rag-synthesis-output-v1 has claims with text, evidenceIds and assertions."
    assert(synthesisProblems(asWords).contains("claim.text: no key statement"))
  }

  /** The keys `ClaimVerifier` requires for each kind (its "X is required" reason when every other
    * key is null), read from the verifier itself.
    */
  private lazy val verifierRequires: Vector[(String, Vector[String])] = {
    val bundle = RuntimeFixtures
      .sample(withSemantic = false)
      .ask(CoauthorsQuestion)
      .bundle
      .getOrElse(fail("no bundle"))
    val cases = AssertionKind.values.toVector
      .filterNot(_ == AssertionKind.DESCRIPTION)
      .map(k =>
        k.toString -> ClaimAssertion(k)
      ) :+ ("PUBLICATION maximumTeamWork" -> ClaimAssertion(
      AssertionKind.PUBLICATION,
      metric = Some("maximumTeamWork")
    ))
    cases.map { (name, a) =>
      val check = ClaimVerifier
        .verify(bundle, Vector(ClaimDraft("x", Vector.empty, Vector(a))))
        .head
        .checks
        .head
      assertEquals(check.outcome, "UNVERIFIED", name)
      assert(check.reason.endsWith(" is required"), s"$name: ${check.reason}")
      name -> check.reason
        .stripSuffix(" is required")
        .split(", | and ")
        .toVector
        .flatMap {
          case "both researchers" => Vector("researcherId", "otherResearcherId")
          case key                => Vector(key)
        }
    }
  }

  test("P14-WO-04: the synthesis format rule states each assertion kind with the keys it needs") {
    val rule = FormatStatements
      .formatRule(Prompts.SynthesisText, RagVersions.SynthesisOutputSchema)
      .getOrElse(fail("no format rule"))
    val statements = FormatStatements.blocks(rule).flatMap(_.statements)
    def statementOf(kind: String) =
      statements.find(_.keys.contains(kind)).map(_.text).getOrElse(fail(s"$kind: no key statement"))
    AssertionKind.values.foreach(k => statementOf(k.toString))
    val assertionKeys = synthesisSchema("$defs")("assertion")("properties").obj.keySet
    verifierRequires.foreach { (name, keys) =>
      assert(keys.nonEmpty && keys.forall(assertionKeys.contains), s"$name: $keys")
      val t = statementOf(name.takeWhile(_ != ' '))
      keys.foreach(key => assert(("\\b" + key + "\\b").r.findFirstIn(t).isDefined, s"$name: $key"))
      if (name.contains("maximumTeamWork")) assert(t.contains("maximumTeamWork"), name)
    }
    // the measure and metric names the verifier reads are stated where their kind is
    Vector(
      "BRIDGE" -> Vector(
        "degree",
        "crossCommunityDegree",
        "otherCommunitiesTouched",
        "participationCoefficient",
        "sampledBetweenness"
      ),
      "PUBLICATION" -> Vector("title", "year", "authorCount", "maximumTeamWork"),
      "METRIC" -> CollaborationMetric.values.toVector.map(_.toString)
    ).foreach((k, names) => names.foreach(n => assert(statementOf(k).contains(n), s"$k: $n")))
  }

  // ---- realistic replies --------------------------------------------------------------------------

  private val CoauthorsQuestion = "Who are the coauthors of Randal E. Bryant between 1996 and 2009?"
  private val RankingQuestion = "Who has the most distinct coauthors between 2010 and 2029?"

  private val Bryant = "orcid:0000-0001-5024-6613"
  private val Seshia = "orcid:0000-0001-6190-8707"
  private val Lahiri = "orcid:0000-0002-4446-4777"
  private val BryantIdentity = "ev-identity-resolution-21b51d6454d2f79520434307e3af9d33"
  private val BryantMetrics = "ev-metric-record-4b51c6de8eda2e5aaa87f52dd8f5a5ad"

  /** A reply a real model may write for the coauthors smoke question, following the v8 format rule:
    * pretty-printed, keys a kind does not use left out, string values, one COAUTHOR claim per
    * coauthor (researcherId, otherResearcherId, window, value, yearRange) and a largest-team claim
    * that uses workId.
    */
  private val coauthorsReply: String =
    s"""{
       |  "claims": [
       |    {
       |      "text": "Randal E. Bryant is researcher $Bryant (resolution LINKED).",
       |      "evidenceIds": ["$BryantIdentity"],
       |      "assertions": [
       |        {"kind": "IDENTITY", "researcherId": "$Bryant", "value": "Randal E. Bryant"}
       |      ]
       |    },
       |    {
       |      "text": "In 1996-2009, Randal E. Bryant coauthored 1 publications with Sanjit A. Seshia (2003-2003) [researcher IDs: Randal E. Bryant ($Bryant), Sanjit A. Seshia ($Seshia)].",
       |      "evidenceIds": ["ev-coauthor-edge-d6d61083e3a8ebcba9f3251c5d65577a", "$BryantIdentity"],
       |      "assertions": [
       |        {"kind": "IDENTITY", "researcherId": "$Bryant", "value": "Randal E. Bryant"},
       |        {"kind": "IDENTITY", "researcherId": "$Seshia", "value": "Sanjit A. Seshia"},
       |        {"kind": "COAUTHOR", "researcherId": "$Bryant", "otherResearcherId": "$Seshia", "window": "1996-2009", "value": "1", "yearRange": "2003-2003"}
       |      ]
       |    },
       |    {
       |      "text": "In 1996-2009, Randal E. Bryant coauthored 1 publications with Shuvendu K. Lahiri (2003-2003) [researcher IDs: Randal E. Bryant ($Bryant), Shuvendu K. Lahiri ($Lahiri)].",
       |      "evidenceIds": ["ev-coauthor-edge-6a68767bc51adbe674c0c180d9315998", "$BryantIdentity"],
       |      "assertions": [
       |        {"kind": "IDENTITY", "researcherId": "$Bryant", "value": "Randal E. Bryant"},
       |        {"kind": "IDENTITY", "researcherId": "$Lahiri", "value": "Shuvendu K. Lahiri"},
       |        {"kind": "COAUTHOR", "researcherId": "$Bryant", "otherResearcherId": "$Lahiri", "window": "1996-2009", "value": "1", "yearRange": "2003-2003"}
       |      ]
       |    },
       |    {
       |      "text": "In 1996-2009, the largest author team of Randal E. Bryant has 2 coauthors, on doi:10.1145/775832.775945 [researcher IDs: Randal E. Bryant ($Bryant)].",
       |      "evidenceIds": ["$BryantMetrics", "$BryantIdentity"],
       |      "assertions": [
       |        {"kind": "IDENTITY", "researcherId": "$Bryant", "value": "Randal E. Bryant"},
       |        {"kind": "METRIC", "researcherId": "$Bryant", "metric": "MAXIMUM_COAUTHORS_ON_ONE_PAPER", "window": "1996-2009", "value": "2"},
       |        {"kind": "PUBLICATION", "researcherId": "$Bryant", "metric": "maximumTeamWork", "window": "1996-2009", "workId": "doi:10.1145/775832.775945"}
       |      ]
       |    }
       |  ]
       |}""".stripMargin

  private val Ranking = "ev-metric-record-7be022df8631fb78253c4b826d851552"

  /** A reply for a ranking answer: the first three entries of a nine-way tie (with the tie's
    * extent), every null key written as null, and a METRIC claim of the tenth entry.
    */
  private val rankingReply: String = {
    val entries = Vector(
      ("orcid:0000-0001-5349-1825", "Tianshu Hou"),
      ("orcid:0000-0002-0726-0468", "Yuyang Ye"),
      ("orcid:0000-0002-1581-3536", "Jianwang Zhai")
    )
    def a(kind: String, rid: String, value: String, metric: String = "DISTINCT_COAUTHOR_COUNT") = {
      val r = if (rid == null) "null" else s"\"$rid\""
      val m = if (metric == null) "null" else s"\"$metric\""
      val w = if (kind == "IDENTITY") "null" else "\"2010-2029\""
      s"""{"kind":"$kind","researcherId":$r,"otherResearcherId":null,"metric":$m,"window":$w,"value":"$value","yearRange":null,"workId":null}"""
    }
    val listed = entries.map((id, n) => s"$n ($id)").mkString(", ")
    val rankingAssertions = a("CANDIDATE_COUNT", null, "117") +: entries.zipWithIndex.flatMap {
      case ((id, n), i) =>
        Vector(a("RANK", id, (i + 1).toString), a("METRIC", id, "8"), a("IDENTITY", id, n, null))
    }
    val quan = "orcid:0000-0001-5832-0347"
    s"""{"claims":[{"text":"Ranked by distinct coauthors in 2010-2029 over all 117 candidate researchers: positions 1 to 3 (tied at 8, listed by researcher ID): $listed (part of the tie at positions 1 to 9).","evidenceIds":["$Ranking"],"assertions":[${rankingAssertions
        .mkString(
          ","
        )}]},{"text":"In 2010-2029, Quan Chen has 7 distinct coauthors [researcher IDs: Quan Chen ($quan)].","evidenceIds":["ev-metric-record-334d960c449076c6bda4f1ed005666b6","$Ranking"],"assertions":[${a(
        "IDENTITY",
        quan,
        "Quan Chen",
        null
      )},${a("METRIC", quan, "7")}]}]}"""
  }

  private def answered(question: String, reply: String): RagOutcome =
    RuntimeFixtures
      .sample(withSemantic = false)
      .ask(question, ScriptedModel.synthesis(_ => Right(reply)))

  test("P14-WO-04: the realistic replies are valid under rag-synthesis-output-v1 and decode") {
    Vector("coauthors" -> coauthorsReply, "ranking" -> rankingReply).foreach { (name, json) =>
      assertEquals(MiniJsonSchema.errors(synthesisSchema, ujson.read(json)), Vector.empty, name)
      val o = SynthesisOutput.decode(json, maxClaims).fold(vs => fail(s"$name: $vs"), identity)
      assert(o.claims.nonEmpty, name)
    }
    val kinds = SynthesisOutput
      .decode(coauthorsReply, maxClaims)
      .toOption
      .get
      .claims
      .flatMap(_.assertions)
    assert(
      kinds.exists(a =>
        a.kind == AssertionKind.COAUTHOR && a.otherResearcherId.isDefined && a.yearRange.isDefined
      )
    )
    assert(kinds.exists(a => a.workId.isDefined))
  }

  test("P14-WO-04: the coauthors reply passes the workflow with every claim VERIFIED") {
    val o = answered(CoauthorsQuestion, coauthorsReply)
    assertEquals(o.modelFailure, None)
    assert(!o.abstained, o.abstentionReason.toString)
    assertEquals(o.claims.size, 4)
    o.claims.foreach(c =>
      assertEquals(c.status, VerificationStatus.VERIFIED, s"${c.claimId}: ${c.reasons}")
    )
    assertEquals(
      o.audit.modelCalls.map(_.attempts.map(_.outcome)),
      Vector(Vector("VALID"), Vector("VALID"))
    )
  }

  test("P14-WO-04: the ranking reply passes the workflow with every claim VERIFIED") {
    val o = answered(RankingQuestion, rankingReply)
    assertEquals(o.modelFailure, None)
    assert(!o.abstained, o.abstentionReason.toString)
    assertEquals(o.claims.size, 2)
    o.claims.foreach(c =>
      assertEquals(c.status, VerificationStatus.VERIFIED, s"${c.claimId}: ${c.reasons}")
    )
  }

  // ---- findings: what the decoder refuses (reported, not loosened) ------------------------------

  test("P14-WO-04 FINDING: a JSON number in value is refused by the schema, not by the decoder") {
    val numeric = coauthorsReply.replace("\"value\": \"1\"", "\"value\": 1")
    assert(numeric != coauthorsReply)
    assert(!MiniJsonSchema.valid(synthesisSchema, numeric))
    // the decoder (uPickle's String reader) is looser than the schema: it reads a JSON number or
    // boolean in a string field as its literal text, so the reply is not MALFORMED
    Vector(
      "1" -> Some("1"),
      "2.0" -> Some("2.0"),
      "1e0" -> Some("1e0"),
      "0.25" -> Some("0.25"),
      "true" -> Some("true"),
      "null" -> None
    ).foreach { (n, read) =>
      val json = coauthorsReply.replace("\"value\": \"1\"", s"\"value\": $n")
      val d = SynthesisOutput.decode(json, maxClaims)
      println(
        s"P14-WO-04 FINDING value $n -> schema ${MiniJsonSchema.valid(synthesisSchema, json)}, decoder ${d
            .map(_.claims(1).assertions(2).value)}"
      )
      assertEquals(MiniJsonSchema.valid(synthesisSchema, json), n == "null", n)
      assertEquals(d.map(_.claims(1).assertions(2).value), Right(read), n)
    }
    // end to end the verifier still decides: a canonical number (1) verifies, a non-canonical one
    // (1.0) leaves its assertion UNVERIFIED and its claim UNSUPPORTED
    val ok = answered(CoauthorsQuestion, numeric)
    assertEquals(ok.modelFailure, None)
    assertEquals(ok.claims.map(_.status).distinct, Vector(VerificationStatus.VERIFIED))
    val nonCanonical = answered(
      CoauthorsQuestion,
      coauthorsReply.replace("\"value\": \"1\"", "\"value\": 1.0")
    )
    println(
      s"P14-WO-04 FINDING value 1.0 end to end -> ${nonCanonical.claims.map(_.status)}"
    )
    assertEquals(nonCanonical.modelFailure, None)
    assertEquals(nonCanonical.claims(0).status, VerificationStatus.VERIFIED)
    assertEquals(nonCanonical.claims(1).status, VerificationStatus.UNSUPPORTED)
    assertEquals(nonCanonical.claims(2).status, VerificationStatus.UNSUPPORTED)
  }

  test("P14-WO-04 FINDING: a fenced reply is accepted only through the client's fence rule") {
    val fenced = "```json\n" + coauthorsReply + "\n```"
    // the decoder alone refuses it; the Anthropic and Bedrock clients strip one whole-text fence
    // (ModelTurns.answerJson) before the decoder sees it
    val raw = SynthesisOutput.decode(fenced, maxClaims)
    println(s"P14-WO-04 FINDING fenced (decoder alone) -> $raw".take(200))
    assert(raw.isLeft)
    assert(SynthesisOutput.decode(ModelTurns.answerJson(fenced), maxClaims).isRight)
    assert(
      SynthesisOutput
        .decode(ModelTurns.answerJson("```\n" + coauthorsReply + "\n```"), maxClaims)
        .isRight
    )
    // prose before or after the JSON, or a fence inside prose, is refused even after the fence rule
    Vector(
      "Here is the JSON object:\n" + coauthorsReply,
      coauthorsReply + "\nEvery claim cites its evidence.",
      "Here is the answer:\n```json\n" + coauthorsReply + "\n```",
      "```json\n" + coauthorsReply + "\n```\nDone."
    ).foreach { reply =>
      val codes = SynthesisOutput
        .decode(ModelTurns.answerJson(reply), maxClaims)
        .left
        .toOption
        .getOrElse(fail(s"accepted: ${reply.take(30)}"))
      println(s"P14-WO-04 FINDING prose-wrapped -> $codes")
      assertEquals(codes, Vector("$: MALFORMED_JSON"))
    }
  }
}
