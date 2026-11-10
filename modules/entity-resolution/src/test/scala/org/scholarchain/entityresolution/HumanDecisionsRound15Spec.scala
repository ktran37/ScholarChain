package org.scholarchain.entityresolution

import org.scholarchain.core.*
import org.scholarchain.entityresolution.policy.PolicyLoader
import org.scholarchain.entityresolution.resolve.*
import org.scholarchain.entityresolution.review.*
import org.scholarchain.entityresolution.run.*

// Round 15 human decisions (docs/agent-runs/phase-05/human-decisions-2026-11-07.md): 1 (identity),
// 3 (reviewer names, narrowed) and 4 (manifest schema v2).
class HumanDecisionsRound15Spec extends munit.FunSuite {
  import Fixtures.*

  private val O1 = "0000-0002-1825-0097"
  private lazy val rpol = PolicyLoader.load(ResolutionTask.RESEARCHER_IDENTITY).toOption.get
  private lazy val rp = Pipelines.researcher(rpol, ctx)

  // ---- decision 1: FORBID merging two positions of one source record -------------------------

  test(
    "decision 1: two distinct positions of one source record with one ORCID are a CONFLICT for review, never ACCEPTED"
  ) {
    val a =
      mention(recordId = "journals/x/P1", position = 1, name = "Alice Example", orcid = Some(O1))
    val b =
      mention(recordId = "journals/x/P1", position = 2, name = "Alice Example", orcid = Some(O1))
    val r = rp.resolve(a, b).fold(v => fail(v.toString), identity)
    assertEquals(r.decision.outcome, MatchOutcome.CONFLICT)
    assertEquals(r.decision.path, ResolutionPath.EXACT_IDENTIFIER)
    assert(r.decision.reasonCodes.contains("SAME_RECORD_DISTINCT_POSITIONS_IDENTIFIER_AGREE"))
    assertEquals(
      summon[Validator[ResolutionDecision]].validate(r.decision),
      Vector.empty[Violation]
    )
  }

  test("decision 1: the same ORCID on two DIFFERENT source records is still ACCEPTED") {
    val a =
      mention(recordId = "journals/x/P1", position = 1, name = "Alice Example", orcid = Some(O1))
    val b = mention(
      source = SourceType.OPENALEX,
      recordId = "W9",
      position = 1,
      name = "Alice B. Example",
      orcid = Some(O1)
    )
    val r = rp.resolve(a, b).fold(v => fail(v.toString), identity)
    assertEquals(r.decision.outcome, MatchOutcome.ACCEPTED)
  }

  test(
    "decision 1: an exact repeated copy of one author mention still collapses (DUPLICATE_PAIR)"
  ) {
    val a =
      mention(recordId = "journals/x/P1", position = 1, name = "Alice Example", orcid = Some(O1))
    val b =
      mention(recordId = "journals/x/P1", position = 2, name = "Alice Example", orcid = Some(O1))
    val copies = Vector(
      InputPair(1, "copy-1", ResolutionTask.RESEARCHER_IDENTITY, a, b),
      InputPair(2, "copy-2", ResolutionTask.RESEARCHER_IDENTITY, a, b)
    )
    val out = Intake.resolveDuplicates(IntakeResult(copies, Vector.empty))
    assertEquals(out.pairs.map(_.pairId), Vector("copy-1"))
    assertEquals(out.invalid.map(_.reason), Vector("DUPLICATE_PAIR"))
  }

  // ---- decision 3: reviewer names, NARROW --------------------------------------------------------

  test(
    "decision 3: real names that merely contain a tool, model or placeholder word are accepted"
  ) {
    for (
      who <- Seq(
        "Anna Mistral",
        "Mistral Kim",
        "Dana Opus",
        "Ilia Haiku",
        "Anna Claude Lee",
        "Ilia Judge"
      )
    ) {
      assertEquals(LabelFile.reviewerProblem(who), None, who)
    }
  }

  test(
    "decision 3: a name that contains entity or resolution is accepted; the whole project name is refused"
  ) {
    for (who <- Seq("Resolution Kim", "Ellen Entity", "Entity Lee")) {
      assertEquals(LabelFile.reviewerProblem(who), None, who)
    }
    for (who <- Seq("entity resolution", "EntityResolution", "entity-resolution")) {
      assert(LabelFile.reviewerProblem(who).isDefined, who)
    }
  }

  test(
    "N/A (human choice A, 2026-11-07): the raw N/A is a placeholder; the surname Na is accepted"
  ) {
    for (who <- Seq("N/A", "n/a", " N/A ")) {
      assert(LabelFile.reviewerProblem(who).isDefined, who)
    }
    for (who <- Seq("Na", "Na Kim")) {
      assertEquals(LabelFile.reviewerProblem(who), None, who)
    }
  }

  test(
    "D3 (accepted packet, 2026-11-07): Na, Bard, Auto, Entity, Resolution, System, Model are no longer whole-value refusals"
  ) {
    for (
      who <- Seq(
        "Na Kim",
        "Bard Lee",
        "Auto Ruiz",
        "Entity Park",
        "Resolution Ortiz",
        "System Wu",
        "Model Ng"
      )
    ) {
      assertEquals(LabelFile.reviewerProblem(who), None, who)
    }
    for (who <- Seq("Na", "Bard", "Auto", "Entity", "Resolution", "System", "Model")) {
      assertEquals(LabelFile.reviewerProblem(who), None, who)
    }
  }

  test(
    "D3 (accepted packet, 2026-11-07): Test, Human, Name, Unknown, Claude, Mistral, Bot, Opus, Haiku stay refused as whole values"
  ) {
    for (
      who <- Seq("Test", "Human", "Name", "Unknown", "Claude", "Mistral", "Bot", "Opus", "Haiku")
    ) {
      assert(LabelFile.reviewerProblem(who).isDefined, who)
    }
  }

  test(
    "round 21 F6: tool plus updater or responder is refused; a real given name plus the role is not"
  ) {
    for (
      who <- Seq(
        "Claude Updater",
        "Mistral Responder",
        "Test Engineer",
        "Service Engineer",
        "Storage Updater"
      )
    ) {
      assert(LabelFile.reviewerProblem(who).isDefined, who)
    }
    for (who <- Seq("Ilia Updater", "Ilia Responder")) {
      assertEquals(LabelFile.reviewerProblem(who), None, who)
    }
  }

  test(
    "round 20 finding 1: a tool or model word followed by a role word, as the whole value, is refused"
  ) {
    for (
      who <- Seq(
        "Claude Engineer",
        "LLM Engineer",
        "Mistral Engineer",
        "claude_engineer",
        "Claude.Engineer",
        "Assistant Engineer"
      )
    ) {
      assert(LabelFile.reviewerProblem(who).isDefined, who)
    }
    for (who <- Seq("Ilia Engineer", "Anna Mistral")) {
      assertEquals(LabelFile.reviewerProblem(who), None, who)
    }
  }

  test(
    "round 19 finding 1: an unhyphenated agent-role identity is refused; ordinary surnames are not"
  ) {
    for (
      who <- Seq(
        "buildengineer",
        "codereviewer",
        "agentengineer",
        "build engineer",
        "build_engineer",
        "code reviewer",
        "code_reviewer",
        "agent engineer"
      )
    ) {
      assert(LabelFile.reviewerProblem(who).isDefined, who)
    }
    for (who <- Seq("Ilia Judge", "Anna Mistral", "Kim", "Lee", "Abbot", "Judge")) {
      assertEquals(LabelFile.reviewerProblem(who), None, who)
    }
  }

  test("decision 3: a standalone tool, model, agent or placeholder identity is refused") {
    for (
      who <- Seq(
        "Mistral",
        "Bot",
        "Agent",
        "GPT-4",
        "Claude",
        "TEST-ONLY",
        "placeholder",
        "Claude 3 Opus",
        "Mistral 7B",
        "LLM judge",
        "AI assistant",
        "GPT judge"
      )
    ) {
      assert(LabelFile.reviewerProblem(who).isDefined, who)
    }
  }

  // ---- decision 4: manifest schema v2 ------------------------------------------------------------

  test("decision 4: a resolution-manifest-v1 run is refused by the run reader, not migrated") {
    val v1 =
      """{"runId":"r1","input":{"sha256":"x"},"labelsRead":false,"manifestSchemaVersion":"resolution-manifest-v1"}"""
    val refused = EvaluationTool.runManifestShape(v1)
    assert(refused.isLeft, refused.toString)
    assert(refused.left.toOption.get.contains("resolution-manifest-v2"), refused.toString)
  }

  test("decision 4: a resolution-manifest-v2 run is read; the resolver writes v2") {
    val v2 =
      s"""{"runId":"r1","input":{"sha256":"x"},"labelsRead":false,"manifestSchemaVersion":"${Resolver.ManifestSchema}"}"""
    assertEquals(Resolver.ManifestSchema, "resolution-manifest-v2")
    assert(EvaluationTool.runManifestShape(v2).isRight)
  }
}
