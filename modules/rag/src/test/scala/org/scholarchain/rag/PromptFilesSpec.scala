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
    "the frozen rag-synthesis-prompt-v1 to v6 files are unchanged; the runtime sends v8 (P14-WO-04)"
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
    assertEquals(Prompts.Synthesis.id, "rag-synthesis-prompt-v8")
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
    // rule 5's forms (from v8, P14-WO-04, rule 11 also has `   - ` lines: the key statements)
    val forms = Prompts.SynthesisText.linesIterator
      .dropWhile(!_.startsWith("5. "))
      .drop(1)
      .takeWhile(_.startsWith("   - "))
      .toVector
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
    Vector(Prompts.Planner, Prompts.Synthesis, Prompts.Adjudication).foreach { p =>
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
    Vector(Prompts.PlannerText, Prompts.SynthesisText, Prompts.AdjudicationText).foreach(t =>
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
      (RagVersions.schemas ++ RagVersions.frozenSchemas ++ RagVersions.clientSchemas).toSet,
      Files
        .list(repoRoot.resolve("prompts/schemas"))
        .toArray
        .map(_.toString.split("/").last.stripSuffix(".schema.json"))
        .toSet
    )
    assert(RagVersions.frozenSchemas.forall(f => !RagVersions.schemas.contains(f)))
    assert(RagVersions.clientSchemas.forall(f => !RagVersions.schemas.contains(f)))
    assert(RagVersions.clientSchemas.forall(f => !RagVersions.frozenSchemas.contains(f)))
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
    // P14-WO-02: planner prompt v2 (v1 is pinned as history below)
    "prompts/planner/query-plan-v2.md" -> "3e678af2f423015c1c471c39e30b9b42a01a9d4b950e6186012ebf0088ab9e1c",
    // P14-WO-04: synthesis prompt v8 (v7 is pinned as history below)
    "prompts/synthesis/answer-synthesis-v8.md" -> "64005c99151e23772c5e3b660764fedc8991a2eeaa6727168795c588c2eedbe3",
    "prompts/synthesis/semantic-context-v2.md" -> "8b3bd647e57131e91e28e76d15e0315a6079c372869f8496e2c3c13eb099d40e",
    "prompts/schemas/rag-planner-input-v1.schema.json" -> "6d28874ab4f1b41e324f0e8d7be339f7dbc6c7998bac64a09750bf17ab2d8e7b",
    "prompts/schemas/rag-plan-output-v1.schema.json" -> "8b2bb4d2fcc78948f9558c535f554fa14743dc695b4f099b9c38f3b308e6fe0a",
    "prompts/schemas/rag-synthesis-input-v4.schema.json" -> "77cb142c18d43302c0c8f60ed5127d4487e6079017b74ad8b9f44fbccecc5fb1",
    "prompts/schemas/rag-synthesis-output-v1.schema.json" -> "b615e59ed1bea1e66d6898aa1b1f01d6d85812f1f16a6b4048afedd077b4d716",
    "prompts/schemas/rag-evidence-fact-v4.schema.json" -> "7b737185dc739f2448abc7e447d03ce2c6f7fdf80d0f6c0927916ce673221772",
    "prompts/schemas/rag-query-audit-v1.schema.json" -> "ec28453b2e107d347a7f5a0de947bb78d66423bdd49bbf489f8e65f82ddda656",
    // P13B-B5: the live clients, the embedding worker and the ER adjudication call
    "prompts/adjudication/er-adjudication-v1.md" -> "696758d8e7d6e6b0dd65b3f68d837b86c6496481c05bc9b45d6f9f228591702f",
    "prompts/schemas/embedding-job-v1.schema.json" -> "530ebfac8d30851e1b244240f0f9fdd4f8225da66a9dbc3551d7307fb8457fb3",
    "prompts/schemas/er-adjudication-input-v1.schema.json" -> "412f0fb3e6147498c3817b30f16810b64934780e6ef2fdd3fea75b09310576d5",
    "prompts/schemas/er-adjudication-response-v1.schema.json" -> "c7b9cef2ad957d77c18326333793cef87aa8fb790d8893affa97255a08b33883",
    // P13B-B5-REPAIR-01: the call log v2 and the live-client audit v2; P13B-B5-REPAIR-03: the
    // models page v4 (v2 and v3 are kept as history below)
    "prompts/models/models-v4.md" -> "e0399dcd7acc60e282550955611407fa3b0d918734a38e23c38a4e74bd22ab54",
    "prompts/schemas/model-call-log-v2.schema.json" -> "6b659c3fd77f522041aa9891aa5fa6af0ab4943360dca6ef09954bdc99e12f6a",
    "prompts/schemas/rag-query-audit-v2.schema.json" -> "8a9af0d1c55a79fd8b0d583e9417cb94ac5161901a4e20117421feb0b902c0e5",
    // P14-WO-02: the service-log record of a failed model call
    "prompts/schemas/rag-model-failure-log-v1.schema.json" -> "18abee1102c095121e39e2fa3edefdff864cad34035fb5883795248a798f443d"
  )

  test("P14-WO-02: the planner prompt v1 is kept unchanged as history") {
    assertEquals(
      Fixtures.sha256Hex(bytes("prompts/planner/query-plan-v1.md")),
      "13774979341bfce8017f2b6a418fb39b01226ab5a25f2635d572af73842b10b1"
    )
    val v1 = file("prompts/planner/query-plan-v1.md")
    assertEquals(v1.linesIterator.next(), "# rag-planner-prompt-v1")
    // v2 is v1 plus rule 9 (the whole output format), nothing else
    assert(Prompts.PlannerText.startsWith(promptBlock(v1) + "\n9. "))
    assertEquals(Prompts.Planner.id, "rag-planner-prompt-v2")
  }

  test("P14-WO-04: the synthesis prompt v7 is kept unchanged as history") {
    assertEquals(
      Fixtures.sha256Hex(bytes("prompts/synthesis/answer-synthesis-v7.md")),
      "7a6e97ecb3525a67614fbd266923d489d55bd32a5d07afd2e0e3b9cb54fdbc57"
    )
    val v7 = file("prompts/synthesis/answer-synthesis-v7.md")
    assertEquals(v7.linesIterator.next(), "# rag-synthesis-prompt-v7")
    // v8 is v7 with rule 3 reworded (the real key names) and rule 11 (the whole output format)
    // added after rule 10, nothing else
    val v7Lines = promptBlock(v7).split("\n", -1).toVector
    val v8Lines = Prompts.Synthesis.text.split("\n", -1).toVector
    val rule11 = v8Lines.indexWhere(_.startsWith("11. "))
    val rule11End = v8Lines.indexWhere(_.isEmpty, rule11)
    val v8WithoutRule11 = v8Lines.take(rule11) ++ v8Lines.drop(rule11End)
    assertEquals(v8WithoutRule11.size, v7Lines.size)
    val changed = v7Lines.indices.filter(i => v7Lines(i) != v8WithoutRule11(i)).toVector
    assertEquals(changed.map(v7Lines(_).take(3)), Vector("3. "))
    assert(v7Lines(changed.head).contains("with its kind, researcher, metric and window"))
    assert(!Prompts.SynthesisText.contains("researcher, metric and window"))
    assert(v8Lines(rule11 - 1).startsWith("10. "))
    assertEquals(Prompts.Synthesis.id, "rag-synthesis-prompt-v8")
  }

  test("P13B-B5-REPAIR-01: models-v1 and model-call-log-v1 are kept unchanged as history") {
    Vector(
      "prompts/models/models-v1.md" -> "2197f828b7665714532203bbaa56966c45a9fcd6e19994b61347b865b6507a70",
      "prompts/schemas/model-call-log-v1.schema.json" -> "344664513c9a4e147d7b126f3453d644a97e3e117a5316f9f6599363d983ea5f"
    ).foreach((rel, sha) => assertEquals(Fixtures.sha256Hex(bytes(rel)), sha, rel))
    assert(RagVersions.frozenSchemas.contains("model-call-log-v1"))
  }

  test("P13B-B5-REPAIR-02: models-v2 is kept unchanged as history") {
    assertEquals(
      Fixtures.sha256Hex(bytes("prompts/models/models-v2.md")),
      "b3f8e67f0b23de562e3e2d82dfabac72789d588440d6d3803552959ffc40d941"
    )
    assertEquals(file("prompts/models/models-v2.md").linesIterator.next(), "# models-v2")
  }

  test("P13B-B5-REPAIR-03: models-v3 is kept unchanged as history") {
    assertEquals(
      Fixtures.sha256Hex(bytes("prompts/models/models-v3.md")),
      "53d55f065fb927e2f49f8fdaa0ce7533aa935bcfff9168cb9c7e145fb46c5d48"
    )
    assertEquals(file("prompts/models/models-v3.md").linesIterator.next(), "# models-v3")
  }

  test("every current prompt and schema file is sha256-pinned; the runtime uses exactly these") {
    currentPins.foreach { (rel, sha) =>
      assert(Files.exists(repoRoot.resolve(rel)), rel)
      assertEquals(Fixtures.sha256Hex(bytes(rel)), sha, rel)
    }
    assertEquals(
      currentPins.map(_._1).filter(_.startsWith("prompts/schemas/")).toSet,
      (RagVersions.schemas ++ RagVersions.clientSchemas)
        .map(id => s"prompts/schemas/$id.schema.json")
        .toSet
    )
    Prompts.all.foreach(p => assert(currentPins.exists(_._1 == p.file), p.file))
    assert(currentPins.exists(_._1 == ModelsPage), ModelsPage)
  }

  // ---- P13B-B5: client formats, schema resource copies, the models page -----------------------

  private val ModelsPage = "prompts/models/models-v4.md"

  test("P13B-B5-REPAIR-01: a live-client audit has the fields of rag-query-audit-v2") {
    import org.scholarchain.rag.llm.*
    val d = ClientDescriptor(
      ClientDescriptor.Version,
      "anthropic",
      Some("2026-10-21"),
      Some("low"),
      false,
      "model-turns/1",
      "repair-hint-v1",
      Some("base-url-join/1"),
      Some("voyage"),
      Some("voyage-4-lite")
    )
    val described = new LanguageModel {
      private val local = new LocalLanguageModel
      val modelId: String = local.modelId
      def complete(r: ModelRequest) = local.complete(r)
      override def clientDescriptor = Some(d)
    }
    val live = RuntimeFixtures
      .sample()
      .ask(
        "Compare the communities of Randal E. Bryant and Sanjit A. Seshia between 1996 and 2009",
        described
      )
      .audit
    val v2 = schema(RagVersions.QueryAuditSchemaV2)
    sameFields(RagVersions.QueryAuditSchemaV2, v2, ScholarPickler.write(live))
    sameFields("client", v2("properties")("client"), ClientDescriptor.canonical(d))
    assertEquals(v2("properties")("schemaVersion")("const").str, RagVersions.QueryAuditSchemaV2)
    assertEquals(
      v2("properties")("client")("properties")("descriptorVersion")("const").str,
      ClientDescriptor.Version
    )
    // v2 is v1 plus client, nothing else
    val v1 = schema(RagVersions.QueryAuditSchema)
    assertEquals(
      v2("properties").obj.keySet.toSet,
      v1("properties").obj.keySet.toSet + "client"
    )
    assertEquals(
      v2("required").arr.map(_.str).toVector,
      v1("required").arr.map(_.str).toVector :+ "client"
    )
    v1("properties").obj.keySet.filterNot(_ == "schemaVersion").foreach { k =>
      assertEquals(v2("properties")(k), v1("properties")(k), k)
    }
  }

  test("P13B-B5: each client format has a schema file whose fields are the codec's fields") {
    import org.scholarchain.rag.clients.*
    import org.scholarchain.rag.llm.TokenCountSource
    import org.scholarchain.rag.worker.EmbeddingJob
    import org.scholarchain.storage.api.MetadataValue
    val job = EmbeddingJob.of(
      "job-1",
      "researcher-profile-v1",
      "run-0123456789abcdef0123456789abcdef",
      "rs-1",
      "voyage-4-lite",
      "synthetic text",
      Map("runId" -> MetadataValue.Str("run-0123456789abcdef0123456789abcdef"))
    )
    val js = schema(RagVersions.EmbeddingJobSchema)
    sameFields(RagVersions.EmbeddingJobSchema, js, EmbeddingJob.write(job))
    assertEquals(js("properties")("schemaVersion")("const").str, EmbeddingJob.SchemaVersion)
    assertEquals(
      js("properties")("index")("enum").arr.map(_.str).toVector,
      org.scholarchain.storage.api.schema.VectorIndexes.ids
    )
    assertEquals(
      js("properties")("metadata")("required").arr.map(_.str).toVector,
      EmbeddingJob.RequiredMetadata
    )
    val log = ModelCallLog(
      ModelCallLog.SchemaVersion,
      ModelCallLog.Event,
      "anthropic",
      "claude-haiku-5-5",
      "PLAN_QUERY",
      Some("rag-planner-prompt-v1"),
      Some("req_1"),
      1,
      1,
      1,
      10,
      5,
      0,
      0,
      Some(TokenCountSource.MODEL),
      12L,
      CallOutcome.OK,
      Some(200),
      Some("end_turn"),
      Some(0.0000035),
      PriceTable.Version
    )
    val ls = schema(RagVersions.ModelCallLogSchema)
    sameFields(RagVersions.ModelCallLogSchema, ls, ModelCallLog.toJson(log))
    assertEquals(
      ls("properties")("outcome")("enum").arr.map(_.str).toVector,
      CallOutcome.values.toVector.map(_.toString)
    )
    assertEquals(
      ls("properties")("task")("enum").arr.map(_.str).toVector,
      org.scholarchain.rag.llm.ModelTask.values.toVector.map(_.toString) ++
        VoyageInputType.values.toVector.map(_.task)
    )
    assertEquals(ls("properties")("priceTableVersion")("const").str, PriceTable.Version)
    val in = schema(RagVersions.AdjudicationInputSchema)
    assertEquals(
      in("properties").obj.keySet.toSet,
      org.scholarchain.rag.llm.AdjudicationRequests.InputKeys
    )
    val out = schema(RagVersions.AdjudicationOutputSchema)
    sameFields(
      RagVersions.AdjudicationOutputSchema,
      out,
      """{"schema":"adjudication-response/1","verdict":"abstain","leftId":"a","rightId":"b","evidence":[],"rationale":"r"}"""
    )
    assertEquals(
      out("properties")("schema")("const").str,
      org.scholarchain.rag.llm.AdjudicationRequests.ResponseWireFormat
    )
  }

  test(
    "P13B-B5: each structured-output schema resource is byte-equal to its prompts/schemas file"
  ) {
    import org.scholarchain.rag.clients.OutputSchemas
    OutputSchemas.Ids.foreach { id =>
      val res = OutputSchemas.raw(id).getOrElse(fail(s"no resource for $id"))
      assertEquals(res, file(s"prompts/schemas/$id.schema.json"), id)
      assert(OutputSchemas.forRequest(id).isDefined, id)
    }
    assertEquals(OutputSchemas.raw("rag-unknown-v9"), None)
  }

  test("P13B-B5: the models page states the constants of the code and holds no credential") {
    import org.scholarchain.rag.clients.*
    import org.scholarchain.rag.llm.ClientDescriptor
    val page = file(ModelsPage)
    assertEquals(page.linesIterator.next(), "# models-v4")
    credentialLike.foreach(r => assert(r.findFirstIn(page).isEmpty, r.regex))
    val p = PriceTable.ClaudeHaiku55
    val v = PriceTable.Voyage4Lite
    Vector(
      AnthropicLanguageModel.ApiVersion,
      p.modelId,
      p.readOn,
      p.source,
      v.modelId,
      v.readOn,
      v.source,
      PriceTable.Version,
      ModelTurns.RuleVersion,
      ModelTurns.RepairHintTemplate,
      ModelTurns.RepairHintVersion,
      BaseUrls.RuleVersion,
      RetryPolicy.RuleVersion,
      ClientDescriptor.Version,
      RagVersions.QueryAuditSchemaV2,
      EmbeddingWorkerCode,
      StubIdentity.Default.keyId,
      org.scholarchain.core.config.VoyageModelConfig.DefaultModelId,
      ModelCallLog.SchemaVersion,
      "NOT verified",
      "| anthropic | claude-haiku-5-5 | 0.10 | 0.50 | 0.50 / 2.50 | 0.1x input | 2x input (upper bound) |",
      "| voyage | voyage-4-lite | 0.02 |",
      "200 million free tokens",
      "Bedrock is unused, and its quotas are 0",
      "`low` by default",
      "256, 512, 1024 or 2048",
      "1000 inputs per request",
      "1000000 bytes",
      "AwsRetryStrategy.doNotRetry",
      "500 ms × 2^(retry-1), capped at 8000 ms",
      "at most 20000 ms",
      "408, 409, 429, 500, 502, 503, 504 and 529",
      "never reads `secrets.modelEndpointSecretId`",
      // R5-04: the worst-case request count; R5-05: the ledger source
      "3 × 3 = 9 with the defaults",
      "at most `maxModelAttempts` + 1 = 4 timed out",
      "`AnthropicLanguageModel.MaxTimeoutRetries` = 1",
      "The $25 cost ledger is built from the call log's `estimatedCostUsd` (`model-call-log-v2`; one record per provider HTTP request",
      "never from the query audit",
      // R5-01 deployed values (pending the Part B gate); the defaults are unchanged
      "| `models.maxOutputTokens` (`SCHOLARCHAIN_MODELS_MAX_OUTPUT_TOKENS`) | 1024 | 16000 |",
      "| `models.requestTimeoutMs` (`SCHOLARCHAIN_MODELS_REQUEST_TIMEOUT_MS`) | 30000 | 120000 |",
      "PENDING the Part B human gate",
      "at most 9 × $0.010 = $0.090 per structured call",
      // R5-09: the concurrency limit
      "S3 Vectors has no conditional put",
      "ONE worker task at `concurrency` 1",
      // P13B-B5-REPAIR-02: R6-03 descriptor fallback, R6-04 budgets, R6-08 Bedrock, job deadline
      "A model whose ID is not `LocalLanguageModel.ModelId` (a null ID, or one that throws, included) and that reports no descriptor is also recorded as the fixed `invalid` descriptor (review P13B-R6-03)",
      "| Query planning (`PLAN_QUERY`) | 1000 (`RagLimits.plannerOutputTokens`) | services | 16000 | 1000 | 1000 |",
      "| Answer synthesis (`SYNTHESIZE_ANSWER`) | 16000 (`RagLimits.synthesisOutputTokens`) | services | 16000 | 16000 | 1024 |",
      "| ER adjudication (`ADJUDICATE_MATCH`) | 2048 (`AdjudicationRequests.DefaultMaxOutputTokens`) | entity-resolution | 16000 | 2048 | 1024 |",
      "thinking tokens count against `max_tokens`",
      "Phase 14 smoke-test checks",
      "Retry gap, NOT fixed (review P13B-R6-08)",
      "before `models.llmProvider = bedrock` is enabled anywhere",
      "`min(600 s, max(4 × operations.synchronousDeadlineMs, 3 × models.requestTimeoutMs))` = `min(600 s, max(4 × 15 s, 3 × 120 s))` = 360 s",
      "Per call (services): at most min(125 s, the job time left less the margin)",
      "Per query (services): at most 360 s for all its model calls together",
      // P13B-B5-REPAIR-03 (review P13B-R10-01 (b)): the ER per-call bound of services-er-call-timeout/1
      "`services-er-call-timeout/1`",
      "(1 + maxRetries) × (requestTimeoutMs + 10000) + Σ max(20000, backoff) + 5000",
      "435000 ms at the deployed settings (`models.requestTimeoutMs` 120000 ms, `models.maxRetries` 2)",
      "3 × 130000 + 2 × 20000 + 5000",
      "up to 3 HTTP requests of up to 120 s each",
      "does not start a new call once it is interrupted",
      // P13B-B5-REPAIR-04 (services P13B-B6-REPAIR-03, review P13B-R11-01): the admission rule
      // is one call's timeout plus the 60 s reserve; and the versions after B6-REPAIR-04
      "this version: P13B-B5-REPAIR-04",
      "less than one call's timeout plus the 60 s reserve (435 s + 60 s = 495 s) of job time is left",
      "`services-er-job/3`, review P13B-R11-01",
      "`LLM_UNAVAILABLE: not started`",
      "At exactly `--max-seconds 495` no call starts in practice",
      "`--max-minutes 11` appends `--max-seconds` 540 (11 × 60 − 120 s stop margin)",
      "which leaves 45 s for reading the input before the first call",
      "the job is `services-er-job/3` and the adapter is `services-er-adjudicator/4`",
      "with a single `sha256:` prefix (review P13B-R12-03; services P13B-B6-REPAIR-04)",
      "`--max-seconds` must be at least 495",
      "or the job exits 2",
      "300 HTTP requests and 614,400 output tokens (2048 each,",
      "input tokens on top",
      "may still be billed",
      "lines written after the run's log closes are dropped"
    ).foreach(s => assert(page.contains(s), s))
    // R10-01 (b): the stale v3 ER statements are gone
    Vector(
      "the code read here applies no job deadline to its model calls",
      "one structured call by 9 × 120 s",
      // REPAIR-04: the pre-R11-01 admission rule and the superseded versions are gone
      "less than one call's timeout (435 s) is left",
      "services-er-job/2",
      "services-er-adjudicator/3",
      "sha256:sha256:"
    ).foreach(s => assert(!page.contains(s), s))
    // the worst case per 100 counted calls follows from the stated constants
    assertEquals(100 * (1 + 2), 300)
    assertEquals(
      100 * (1 + 2) * math
        .min(org.scholarchain.rag.llm.AdjudicationRequests.DefaultMaxOutputTokens, 16000),
      614400
    )
    // and the 435000 ms bound from RetryPolicy(2), the policy ModelClients builds
    val rp = RetryPolicy(2)
    val waits =
      (1 to 2).map(r => math.max(rp.maxRetryAfterMs, rp.delayBefore(r, None).getOrElse(0L))).sum
    assertEquals(3L * (120000L + 10000L) + waits + 5000L, 435000L)
    assertEquals((435000L + 60000L + 999L) / 1000L, 495L)
    // REPAIR-04: admission needs 435 s + 60 s = 495 s; the run-batch-task.sh floor of
    // --max-minutes 11 appends 11 × 60 - 120 = 540 s, leaving 540 - 495 = 45 s before the first call
    assertEquals(435L + 60L, 495L)
    assertEquals(11L * 60L - 120L, 540L)
    assertEquals(540L - 495L, 45L)
    // R6-04: the budgets the page states are the code's, unchanged
    val limits = org.scholarchain.rag.runtime.RagLimits()
    assertEquals((limits.plannerOutputTokens, limits.synthesisOutputTokens), (1000, 16000))
    assertEquals(org.scholarchain.rag.llm.AdjudicationRequests.DefaultMaxOutputTokens, 2048)
    // the stale v2 wall-time statement is gone
    assert(!page.contains("rag does not bound that total time"))
    assertEquals(
      (p.inputUsdPerMTok, p.outputUsdPerMTok, p.longInputUsdPerMTok, p.longOutputUsdPerMTok),
      (0.10, 0.50, 0.50, 2.50)
    )
    assertEquals((p.longContextThresholdTokens, p.cacheReadMultiplier), (Some(100000), 0.1))
    assertEquals(p.cacheWriteMultiplier, 2.0)
    assertEquals((v.provider, v.inputUsdPerMTok, v.outputUsdPerMTok), ("voyage", 0.02, 0.0))
    assertEquals(PriceTable.entries.map(_.provider), Vector("anthropic", "voyage"))
    assertEquals(AnthropicLanguageModel.MaxTimeoutRetries, 1)
    // the deployed-value cost bound: 20000 input + 16000 output tokens, one Haiku request
    assertEqualsDouble(
      PriceTable
        .estimateUsd(PriceTable.entries, "anthropic", "claude-haiku-5-5", 20000, 16000, 0, 0)
        .get,
      0.010,
      1e-12
    )
    // the configuration defaults stay 1024 and 30000 (the deployed values are task settings)
    val defaults = org.scholarchain.core.config.ModelsConfig("e", "s", "s")
    assertEquals((defaults.maxOutputTokens, defaults.requestTimeoutMs), (1024, 30000))
    assertEquals(
      AnthropicLanguageModel.RetryableStatus,
      Set(408, 409, 429, 500, 502, 503, 504, 529)
    )
    assertEquals(VoyageEmbedder.SupportedDimensions, Vector(256, 512, 1024, 2048))
    assertEquals(
      (VoyageEmbedder.MaxInputsPerRequest, VoyageEmbedder.MaxBytesPerRequest),
      (1000, 1000000L)
    )
    assertEquals(RetryPolicy(2), RetryPolicy(2, 500L, 8000L, 20000L))
    assertEquals(AnthropicLanguageModel.DefaultEffort, "low")
    // the long-context tier: above 100K prompt tokens every token is priced at the higher rate
    assertEqualsDouble(
      PriceTable
        .estimateUsd(PriceTable.entries, "anthropic", "claude-haiku-5-5", 200000, 1000, 0, 0)
        .get,
      (200000 * 0.50 + 1000 * 2.50) / 1e6,
      1e-12
    )
    // Voyage is priced at list price (R5-06); Bedrock stays unpriced
    assertEqualsDouble(
      PriceTable.estimateUsd(PriceTable.entries, "voyage", "voyage-4-lite", 1000000, 0, 0, 0).get,
      0.02,
      1e-12
    )
    assertEquals(
      PriceTable
        .estimateUsd(PriceTable.entries, "bedrock", "anthropic.claude-haiku-5-5", 10, 1, 0, 0),
      None
    )
    // cache creation counted at 2x the input rate (an upper bound); 50K tokens stay in the
    // 100K-or-fewer tier: 50000 x $0.10/M x 2
    assertEqualsDouble(
      PriceTable
        .estimateUsd(PriceTable.entries, "anthropic", "claude-haiku-5-5", 0, 0, 50000, 0)
        .get,
      0.01,
      1e-12
    )
  }

  private val EmbeddingWorkerCode = org.scholarchain.rag.worker.EmbeddingWorker.CodeVersion

  test(
    "P13B-B5: the adjudication prompt file states the firewall and uses synthetic examples only"
  ) {
    val f = file(Prompts.Adjudication.file)
    Vector(
      "SYNTHETIC",
      "split-manifest-v7",
      "HELD_OUT",
      "did not read",
      "adjudication-response/1",
      "er-adjudication-input-v1",
      "er-adjudication-response-v1"
    ).foreach(s => assert(f.contains(s), s))
  }
}
