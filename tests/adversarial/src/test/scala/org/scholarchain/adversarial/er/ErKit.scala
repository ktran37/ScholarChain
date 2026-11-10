package org.scholarchain.adversarial.er

import org.scholarchain.core.*

/** Fixtures for the Phase 5 adversarial tests. Independent of the core test fixtures: every ID is
  * built through the public `StableIds` functions.
  */
object ErKit {
  val RunId = "run-085ea38cc16fcc8aa08f3268dfdf6c92"
  val Policy = "adv-policy-1"

  def prov(schema: SchemaVersion): Provenance = Provenance(
    schemaVersion = schema.current,
    sourceDataset = SourceType.DERIVED,
    sourceVersion = "2026-08-01",
    sourceRecordId = "adv/1",
    inputPath = "adv/in",
    ruleVersion = "adv-rule-1",
    runId = RunId,
    outputPath = Some("adv/out"),
    counters = Map("in" -> 2L)
  )

  def work(doi: String): String =
    StableIds.workId("doi", doi).fold(v => sys.error(v.toString), identity)

  def mention(workId: String, ordinal: Int): String =
    StableIds.mentionId(workId, ordinal).fold(v => sys.error(v.toString), identity)

  def decisionId(task: ResolutionTask, x: String, y: String, policy: String = Policy): String =
    StableIds.resolutionDecisionId(task, x, y, policy).fold(v => sys.error(v.toString), identity)

  /** A valid PROBABILISTIC researcher decision with the given score and outcome. */
  def probabilistic(
      score: Double,
      outcome: MatchOutcome,
      accept: Double = 0.8,
      reject: Double = 0.3
  ): ResolutionDecision = {
    val a = mention(work("10.1234/a"), 0)
    val b = mention(work("10.1234/b"), 0)
    val (l, r) = PairOrder.canonical(a, b).toOption.get
    ResolutionDecision(
      decisionId = decisionId(ResolutionTask.RESEARCHER_IDENTITY, l, r),
      task = ResolutionTask.RESEARCHER_IDENTITY,
      leftId = l,
      rightId = r,
      path = ResolutionPath.PROBABILISTIC,
      outcome = outcome,
      score = Some(score),
      thresholds = Some(DecisionThresholds(accept, reject)),
      evidence = Vector(DecisionEvidence.present("nameSim", 0.9, Vector("dblp:x"))),
      reasonCodes = Vector("SCORE"),
      policyVersion = Policy,
      featureVersion = "features-adv-1",
      decidedAt = "2026-08-02T00:00:00Z",
      runId = RunId,
      provenance = prov(SchemaVersions.ResolutionDecision)
    )
  }

  def violations[T](x: T)(using v: Validator[T]): Vector[Violation] = v.validate(x)

  def codes[T](x: T)(using Validator[T]): Set[ViolationCode] = violations(x).map(_.code).toSet
}
