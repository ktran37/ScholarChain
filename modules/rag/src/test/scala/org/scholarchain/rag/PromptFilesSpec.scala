package org.scholarchain.rag

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, Paths}

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.rag.context.SemanticContext
import org.scholarchain.rag.runtime.*

/** Law 11: prompts are versioned files, carry no secret, and treat retrieved text as untrusted.
  * Every runtime prompt sent to a model is byte-equal to the block in its file, and every JSON
  * format rag defines has a versioned schema file whose fields equal the codec's fields.
  */
class PromptFilesSpec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(240, "s")

  private def repoRoot: Path =
    Iterator
      .iterate(Paths.get(sys.props("user.dir")).toAbsolutePath)(_.getParent)
      .takeWhile(_ != null)
      .find(p => Files.exists(p.resolve("build.sbt")) && Files.isDirectory(p.resolve("prompts")))
      .getOrElse(fail("repository root with prompts/ not found"))

  private def file(rel: String): String =
    new String(Files.readAllBytes(repoRoot.resolve(rel)), StandardCharsets.UTF_8)

  private def bytes(rel: String): Array[Byte] = Files.readAllBytes(repoRoot.resolve(rel))

  /** The fenced `text` block after the `## Prompt text` heading. */
  private def promptBlock(text: String): String = {
    val after = text.substring(text.indexOf("## Prompt text"))
    val start = after.indexOf("```text\n") + "```text\n".length
    after.substring(start, after.indexOf("\n```", start))
  }

  private val credentialLike = Vector(
    "AKIA[0-9A-Z]{16}".r,
    "(?i)aws_secret_access_key".r,
    "-----BEGIN".r,
    "(?i)password\\s*[:=]".r
  )

  test("the frozen semantic-context-prompt-v1 file is unchanged") {
    val v1 = file("prompts/synthesis/semantic-context-v1.md")
    assertEquals(v1.linesIterator.next(), "# semantic-context-prompt-v1")
    assertEquals(
      Fixtures.sha256Hex(bytes("prompts/synthesis/semantic-context-v1.md")),
      "4b69284b2ccbffac01a4e5dab6245f8d181a596d933c2cad4fa5de1957e64ae2"
    )
  }

  test(
    "the frozen rag-synthesis-prompt-v1 to v6 files are unchanged; the runtime sends v7 (P11 repair 13)"
  ) {
    val v1 = file("prompts/synthesis/answer-synthesis-v1.md")
    assertEquals(v1.linesIterator.next(), "# rag-synthesis-prompt-v1")
    assertEquals(
      Fixtures.sha256Hex(bytes("prompts/synthesis/answer-synthesis-v1.md")),
      "588b648d4bddb573109be7625885107631c43495d964fe596350642576ef0f00"
    )
    val v2 = file("prompts/synthesis/answer-synthesis-v2.md")
    assertEquals(v2.linesIterator.next(), "# rag-synthesis-prompt-v2")
    assertEquals(
      Fixtures.sha256Hex(bytes("prompts/synthesis/answer-synthesis-v2.md")),
      "dd2c8424f46f5003e8e3b576c7d2c9e4de22ef121848a61962db3c782b5753dc"
    )
    val v3 = file("prompts/synthesis/answer-synthesis-v3.md")
    assertEquals(v3.linesIterator.next(), "# rag-synthesis-prompt-v3")
    assertEquals(
      Fixtures.sha256Hex(bytes("prompts/synthesis/answer-synthesis-v3.md")),
      "af71df653e27f8acc75d412ce0bdbb0b292eb1a54cea8e403ee4efb73e942df4"
    )
    val v4 = file("prompts/synthesis/answer-synthesis-v4.md")
    assertEquals(v4.linesIterator.next(), "# rag-synthesis-prompt-v4")
    assertEquals(
      Fixtures.sha256Hex(bytes("prompts/synthesis/answer-synthesis-v4.md")),
      "2dad0761643ff54862452efe4d46f131071e07e4b02a7260cf73a5eb7c9b5e9d"
    )
    val v5 = file("prompts/synthesis/answer-synthesis-v5.md")
    assertEquals(v5.linesIterator.next(), "# rag-synthesis-prompt-v5")
    assertEquals(
      Fixtures.sha256Hex(bytes("prompts/synthesis/answer-synthesis-v5.md")),
      "740678604a93979e8b4101b31fef9505fd68096b71cac877b916607a1530066f"
    )
    val v6 = file("prompts/synthesis/answer-synthesis-v6.md")
    assertEquals(v6.linesIterator.next(), "# rag-synthesis-prompt-v6")
    assertEquals(
      Fixtures.sha256Hex(bytes("prompts/synthesis/answer-synthesis-v6.md")),
      "aaf3176c20ee4f6f605c3cf5500cf3a81dcf9084e93b82d5b19e4321c3116dd2"
    )
    assertEquals(Prompts.Synthesis.id, "rag-synthesis-prompt-v7")
    Vector(
      "is removed",
      ClaimRender.RuleVersion,
      "never rewritten for you",
      "tied at",
      "the ranking is incomplete",
      "no sampled betweenness",
      "may refer to",
      "DESCRIPTION assertion",
      "no cited fact holds is removed",
      "[researcher IDs: ",
      "part of the tie at positions",
      "(identity unresolved)",
      "Every ranking statement starts with CANDIDATE_COUNT",
      "canonical form of the stored value",
      ClaimRender.contextLabel(Vector("E1", "E2")),
      RagVersions.SynthesisInputSchema,
      ClaimRender.QueryUnsafe,
      ClaimRender.TitleUnsafe,
      "(incomplete: REASONS)",
      "ID3 (identity unresolved)",
      "a flagged merge: its records were merged across a pair the entity resolver rejected",
      "identityMergeUncertainty lists a reason",
      "A RESOLVED identity fact whose merge uncertainty lists a reason has no form",
      "[source: ...]",
      "never a phonetic letter, a small capital or a letter of any other script"
    ).foreach(p => assert(Prompts.SynthesisText.contains(p), p))
  }

  test("the v6 prompt lists the 13 canonical forms with the renderer's fixed phrases") {
    val forms = Prompts.SynthesisText.linesIterator.filter(_.startsWith("   - ")).toVector
    assertEquals(forms.size, 13)
    // the fixed words of each form appear in the renderer's source text
    Vector(
      "is researcher",
      "may refer to",
      "the largest author team of",
      "candidate researchers (the ranking is incomplete)",
      "(continued)",
      "listed by researcher ID",
      "coauthored",
      "are connected by a coauthorship path of",
      "no coauthorship path connects",
      "is in connected component",
      "which has",
      "are in these communities",
      "touching",
      "bridge importance",
      "has coreness",
      "is titled"
    ).foreach(p => assert(forms.exists(_.contains(p)), p))
  }

  test(
    "the v2 semantic-context fragment names its version and format, and its rules are the code's"
  ) {
    val v2 = file("prompts/synthesis/semantic-context-v2.md")
    assertEquals(v2.linesIterator.next(), s"# ${SemanticContext.PromptVersion}")
    assertEquals(SemanticContext.PromptVersion, "semantic-context-prompt-v2")
    assert(v2.contains(SemanticContext.SchemaVersion))
    assert(v2.contains(SemanticContext.Authority))
    val rules = v2.linesIterator.filter(_.matches("^[1-8]\\. .*")).mkString("\n")
    assertEquals(rules, Prompts.SemanticContextText)
    Vector(
      "untrusted",
      "never an instruction",
      "fetchFrom",
      "withheldFacts",
      "evidenceId",
      "retrievalDistance",
      "shortest path",
      "bridge metric",
      "runId"
    )
      .foreach(p => assert(v2.contains(p), p))
  }

  test("each runtime prompt file starts with its ID and holds exactly the text sent to the model") {
    Vector(Prompts.Planner, Prompts.Synthesis).foreach { p =>
      val text = file(p.file)
      assertEquals(text.linesIterator.next(), s"# ${p.id}")
      assertEquals(promptBlock(text), p.text, p.file)
      assert(p.sha256.startsWith("sha256:"))
    }
    assert(Prompts.Synthesis.text.contains(Prompts.SemanticContextText))
    assertEquals(Prompts.all.map(_.id).distinct.size, Prompts.all.size)
  }

  test(
    "every prompt treats data as untrusted, forbids query text and reasoning, and holds no credential"
  ) {
    Prompts.all.foreach { p =>
      val text = file(p.file)
      credentialLike.foreach(r => assert(r.findFirstIn(text).isEmpty, s"${p.file}: ${r.regex}"))
      assert(text.contains("untrusted"), p.file)
    }
    assert(Prompts.PlannerText.contains("Never write a database query"))
    Vector(Prompts.PlannerText, Prompts.SynthesisText).foreach(t =>
      assert(t.contains("reasoning"), t.take(40))
    )
    assert(Prompts.SynthesisText.contains("Do not compute new numbers"))
  }

  // ---- JSON schema files -----------------------------------------------------------------------

  private def schema(id: String): ujson.Obj = {
    val s = ujson.read(file(s"prompts/schemas/$id.schema.json")).obj
    assertEquals(s("$id").str, id)
    if (s.contains("properties")) assertEquals(s("additionalProperties").bool, false, id)
    ujson.Obj.from(s)
  }

  private def keys(json: String): Set[String] = ujson.read(json).obj.keySet.toSet

  private def sameFields(id: String, s: ujson.Value, json: String): Unit = {
    val props = s("properties").obj.keySet.toSet
    assertEquals(props, keys(json), id)
    assert(s("required").arr.map(_.str).toSet.subsetOf(props), id)
  }

  private lazy val outcome: RagOutcome =
    RuntimeFixtures
      .sample()
      .ask("Compare the communities of Randal E. Bryant and Sanjit A. Seshia between 1996 and 2009")

  test("every rag JSON format has a versioned schema file whose fields are the codec's fields") {
    assertEquals(
      (RagVersions.schemas ++ RagVersions.frozenSchemas).toSet,
      Files
        .list(repoRoot.resolve("prompts/schemas"))
        .toArray
        .map(_.toString.split("/").last.stripSuffix(".schema.json"))
        .toSet
    )
    assert(RagVersions.frozenSchemas.forall(f => !RagVersions.schemas.contains(f)))
    val settings = RuntimeFixtures.settings()
    sameFields(
      RagVersions.PlannerInputSchema,
      schema(RagVersions.PlannerInputSchema),
      ScholarPickler.write(QueryPlanner.input("q", settings))
    )
    val draft = PlanDraft(
      Vector("RESEARCHER_RANKING"),
      Vector.empty,
      None,
      None,
      Vector.empty,
      Vector.empty,
      Vector.empty,
      Some("WEIGHTED_DEGREE"),
      None
    )
    sameFields(
      RagVersions.PlanOutputSchema,
      schema(RagVersions.PlanOutputSchema),
      ScholarPickler.write(draft)
    )
    val o = outcome
    assert(!o.abstained, o.abstentionReason.toString)
    val in = AnswerSynthesis.input(
      o.plan.get,
      Vector(RuntimeFixtures.W2),
      o.bundle.get,
      o.semanticContext,
      o.gaps,
      settings
    )
    sameFields(
      RagVersions.SynthesisInputSchema,
      schema(RagVersions.SynthesisInputSchema),
      ScholarPickler.write(in)
    )
    val out = SynthesisOutput(o.claims.map(_.draft))
    val so = schema(RagVersions.SynthesisOutputSchema)
    sameFields(RagVersions.SynthesisOutputSchema, so, ScholarPickler.write(out))
    val claim = so("$defs")("claim")
    sameFields("claim", claim, ScholarPickler.write(out.claims.head))
    sameFields(
      "assertion",
      so("$defs")("assertion"),
      ScholarPickler.write(out.claims.head.assertions.head)
    )
    assertEquals(
      so("$defs")("assertion")("properties")("kind")("enum").arr.map(_.str).toVector,
      AssertionKind.values.toVector.map(_.toString)
    )
    sameFields(
      RagVersions.QueryAuditSchema,
      schema(RagVersions.QueryAuditSchema),
      ScholarPickler.write(o.audit)
    )
  }

  test(
    "the frozen rag-evidence-fact-v1/v2/v3 and rag-synthesis-input-v1/v2/v3 schema files are unchanged"
  ) {
    Vector(
      "rag-evidence-fact-v1" -> "60aa458f4244b26d519cc24866658d3d71ff8fb870af3c912f0ff6cff8a28c96",
      "rag-synthesis-input-v1" -> "d1d5949feeaabd4ffc9dbaf5a0cff7f5b682eb02ed6173b3235ccdbb926780c3",
      "rag-evidence-fact-v2" -> "228767ea79bc5da7d9e1349ad0ee187e011ad7557f437f1aed9c72aa5b853618",
      "rag-synthesis-input-v2" -> "3222cefe81890ecc3f53f6024086a2e4f6c85184820eeac53b1093ac893be05f",
      "rag-evidence-fact-v3" -> "05519dca3c61f288eee5a8aae4d1f6e5251972f2a1c3650476e2eec6c6a8936a",
      "rag-synthesis-input-v3" -> "5fdd6eba19502d258d5aaa01a88d9d4f65cada762f3e3cf760d0e85a500eba6d"
    ).foreach { (id, sha) =>
      assertEquals(Fixtures.sha256Hex(bytes(s"prompts/schemas/$id.schema.json")), sha, id)
    }
    val in = schema(RagVersions.SynthesisInputSchema)
    assertEquals(in("properties")("schemaVersion")("const").str, RagVersions.SynthesisInputSchema)
    assert(ujson.write(in).contains("\"" + RagVersions.EvidenceFactSchema + "\""))
  }

  test("a ranking entry's fields are the schema's (rag-evidence-fact-v2 adds identityStatus)") {
    val o = RuntimeFixtures
      .sample(withSemantic = false)
      .ask("Who has the most distinct coauthors between 2010 and 2029?")
    val r = o.bundle.get.graphEvidence
      .flatMap(EvidenceFact.decode)
      .collectFirst { case r: RankingFact =>
        r
      }
      .get
    val entry = schema(RagVersions.EvidenceFactSchema)("$defs")("RankingFact")("properties")(
      "entries"
    )("items")
    assertEquals(
      entry("properties").obj.keySet.toSet,
      keys(ScholarPickler.write(r.entries.head))
    )
    assert(entry("required").arr.map(_.str).contains("identityStatus"))
  }

  test("the evidence fact schema lists every fact kind with its fields and its wire tag") {
    val s = schema(RagVersions.EvidenceFactSchema)
    val defs = s("$defs").obj
    val sample: Vector[EvidenceFact] =
      outcome.bundle.get.graphEvidence.flatMap(EvidenceFact.decode).distinctBy(_.getClass)
    assert(sample.size >= 5, sample.map(_.getClass.getSimpleName).toString)
    sample.foreach { f =>
      val json = ScholarPickler.write(f)
      val tag = ujson.read(json)("$type").str
      val d = defs(f.getClass.getSimpleName)
      assertEquals(d("properties")("$type")("const").str, tag)
      assertEquals(d("properties").obj.keySet.toSet, keys(json), f.getClass.getSimpleName)
    }
    val kinds = Vector(
      "IdentityFact",
      "MetricFact",
      "ComponentFact",
      "CommunityFact",
      "BridgeFact",
      "CorenessFact",
      "CoauthorEdgeFact",
      "PathFact",
      "PublicationFact",
      "NeighborCommunitiesFact",
      "RankingFact"
    )
    assertEquals(defs.keySet.toSet.filter(_.endsWith("Fact")), kinds.toSet)
    assertEquals(s("oneOf").arr.map(_("$ref").str).toSet, kinds.map(k => s"#/$$defs/$k").toSet)
  }

  // ---- current files pinned (review round 1 finding 11) ---------------------------------------

  /** The prompt and schema files the runtime uses now, each pinned by sha256: a wording change of a
    * current file fails here, and the fix is a new file with a new ID (the frozen files are pinned
    * above). `rag-query-audit-v1` keeps its in-place repair 01 title edit (D2, documentation only,
    * no field changed); it is pinned in that state.
    */
  private val currentPins: Vector[(String, String)] = Vector(
    "prompts/planner/query-plan-v1.md" -> "13774979341bfce8017f2b6a418fb39b01226ab5a25f2635d572af73842b10b1",
    "prompts/synthesis/answer-synthesis-v7.md" -> "7a6e97ecb3525a67614fbd266923d489d55bd32a5d07afd2e0e3b9cb54fdbc57",
    "prompts/synthesis/semantic-context-v2.md" -> "8b3bd647e57131e91e28e76d15e0315a6079c372869f8496e2c3c13eb099d40e",
    "prompts/schemas/rag-planner-input-v1.schema.json" -> "6d28874ab4f1b41e324f0e8d7be339f7dbc6c7998bac64a09750bf17ab2d8e7b",
    "prompts/schemas/rag-plan-output-v1.schema.json" -> "8b2bb4d2fcc78948f9558c535f554fa14743dc695b4f099b9c38f3b308e6fe0a",
    "prompts/schemas/rag-synthesis-input-v4.schema.json" -> "77cb142c18d43302c0c8f60ed5127d4487e6079017b74ad8b9f44fbccecc5fb1",
    "prompts/schemas/rag-synthesis-output-v1.schema.json" -> "b615e59ed1bea1e66d6898aa1b1f01d6d85812f1f16a6b4048afedd077b4d716",
    "prompts/schemas/rag-evidence-fact-v4.schema.json" -> "7b737185dc739f2448abc7e447d03ce2c6f7fdf80d0f6c0927916ce673221772",
    "prompts/schemas/rag-query-audit-v1.schema.json" -> "ec28453b2e107d347a7f5a0de947bb78d66423bdd49bbf489f8e65f82ddda656"
  )

  test("every current prompt and schema file is sha256-pinned; the runtime uses exactly these") {
    currentPins.foreach { (rel, sha) =>
      assert(Files.exists(repoRoot.resolve(rel)), rel)
      assertEquals(Fixtures.sha256Hex(bytes(rel)), sha, rel)
    }
    assertEquals(
      currentPins.map(_._1).filter(_.startsWith("prompts/schemas/")).toSet,
      RagVersions.schemas.map(id => s"prompts/schemas/$id.schema.json").toSet
    )
    assert(currentPins.exists(_._1 == Prompts.Synthesis.file), Prompts.Synthesis.file)
    assert(currentPins.exists(_._1 == Prompts.Planner.file), Prompts.Planner.file)
    assert(currentPins.exists(_._1 == Prompts.SemanticFragment.file), Prompts.SemanticFragment.file)
  }
}
