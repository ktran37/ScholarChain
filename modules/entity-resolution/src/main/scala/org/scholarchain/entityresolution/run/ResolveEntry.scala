package org.scholarchain.entityresolution.run

import java.nio.charset.StandardCharsets

import scala.util.Try

import org.scholarchain.core.{Hashing, ResolutionTask}
import org.scholarchain.entityresolution.adjudicate.*
import org.scholarchain.entityresolution.policy.{LlmPolicy, PolicyLoader}

/** The text input of one resolution run, already in memory. */
sealed trait ResolveSource

object ResolveSource {

  /** A review-queue (`review-queue-v1`) JSON lines text; `name` is recorded as the input path. */
  final case class Queue(text: String, name: String) extends ResolveSource

  /** Phase 4 exports (selected-works, match-candidates and optionally pair-candidates JSON lines);
    * `name` is recorded as the input path (the CLI records
    * `phase4:<works>;<candidates>;<pairs|->`).
    */
  final case class Phase4(
      works: String,
      matchCandidates: String,
      pairCandidates: Option[String],
      includeCoauthorPairs: Boolean,
      name: String
  ) extends ResolveSource
}

/** An input ready for `Resolver.run`: the queue text (empty for Phase 4), the recorded input name,
  * the Phase 4 intake, and the input digest the run ID is derived from.
  */
final case class PreparedInput(
    queueText: String,
    inputName: String,
    intake: Option[IntakeResult],
    digest: String
)

/** One output file of a run: its path inside the run directory and its exact bytes (UTF-8). */
final case class OutputFile(path: String, bytes: Array[Byte]) {
  def sha256: String = Hashing.textHash(new String(bytes, StandardCharsets.UTF_8))
}

/** A run resolved in memory: `files` are exactly the files `Outputs.write` writes under
  * `<outDir>/<runId>/`, sorted by path; `manifestSha256` is `Hashing.textHash` of `manifest.json`.
  */
final case class InMemoryRun(
    runId: String,
    manifestSha256: String,
    files: Vector[OutputFile],
    output: ResolveOutput
)

/** The resolver entry shared by the command line (`ResolveCli`, which writes a local directory
  * through `Outputs.write`) and in-memory callers such as the services `entity-resolution` batch
  * family, which uploads the bytes itself (P13B-ER1 item (d)). Both build the same `ResolveInput`
  * through [[prepare]] and [[input]], so the same input text gives the same run ID and the same
  * bytes on both paths.
  */
object ResolveEntry {
  val Version = "er-resolve-entry/1"

  /** The input digest rule of the command line (`ResolveCli`, round 15 F8): the text hash of the
    * queue; for Phase 4 the text hash of the Phase 4 intake version, the three export hashes and
    * the coauthor flag.
    */
  def prepare(src: ResolveSource): PreparedInput = src match {
    case ResolveSource.Queue(text, name) =>
      PreparedInput(text, name, None, Hashing.textHash(text))
    case p: ResolveSource.Phase4 =>
      val pairs = p.pairCandidates.getOrElse("")
      val r = Phase4Intake.build(
        p.works.linesIterator.toSeq,
        p.matchCandidates.linesIterator.toSeq,
        pairs.linesIterator.toSeq
      )
      val intake = if (p.includeCoauthorPairs) r.asIntakeWithCoauthorPairs else r.asIntake
      val digest = Hashing.textHash(
        Vector(
          Phase4Intake.Version,
          Hashing.textHash(p.works),
          Hashing.textHash(p.matchCandidates),
          Hashing.textHash(pairs),
          p.includeCoauthorPairs.toString
        ).mkString("\n")
      )
      PreparedInput("", p.name, Some(intake), digest)
  }

  /** The `llm` blocks of the shipped task policies (both must load). */
  def policyLlm: Either[String, Vector[LlmPolicy]] = {
    val ps = ResolutionTask.values.toVector.map(PolicyLoader.load)
    ps.collectFirst { case Left(e) => e }.toLeft(ps.collect { case Right(p) => p.policy.llm })
  }

  /** The adjudication bounds of the command line: the strictest value of the two task policies
    * (`maxCalls`, `maxFieldChars`, `maxPromptChars`, `timeoutMillis`), `enabled = true`.
    */
  def adjudicationConfig(
      llm: Vector[LlmPolicy],
      modelVersion: String,
      promptVersion: String = PromptV1.Version
  ): AdjudicationConfig =
    AdjudicationConfig(
      enabled = true,
      maxCalls = if (llm.isEmpty) 100 else llm.map(_.maxCalls).min,
      maxFieldChars = if (llm.isEmpty) 200 else llm.map(_.maxFieldChars).min,
      maxPromptChars = if (llm.isEmpty) 6000 else llm.map(_.maxPromptChars).min,
      timeoutMillis = if (llm.isEmpty) 10000 else llm.map(_.timeoutMillis).min,
      modelVersion = modelVersion,
      promptVersion = promptVersion,
      policyVersion = "per-task"
    )

  /** The policy rule of the command line: an adjudicator needs every task policy to say
    * `llm.enabled = true`, or the explicit override (recorded in the manifest).
    */
  def llmPolicyProblem(
      adjudicatorPresent: Boolean,
      llm: Vector[LlmPolicy],
      llmPolicyOverride: Boolean
  ): Option[String] =
    if (adjudicatorPresent && !llmPolicyOverride && !(llm.nonEmpty && llm.forall(_.enabled)))
      Some(
        "the task policies have llm.enabled=false; pass the LLM policy override to run an adjudicator anyway"
      )
    else None

  /** The `ResolveInput` both paths run. */
  def input(
      prepared: PreparedInput,
      decidedAt: String,
      adjudicator: Option[BoundedAdjudicator],
      llmPolicyOverride: Boolean
  ): ResolveInput =
    ResolveInput(
      prepared.queueText,
      prepared.inputName,
      prepared.digest,
      decidedAt,
      adjudicator,
      llmPolicyOverride = llmPolicyOverride,
      intake = prepared.intake
    )

  /** The files of a run as bytes, sorted by path (the bytes `Outputs.write` writes). */
  def files(out: ResolveOutput): Vector[OutputFile] =
    out.files.toVector
      .sortBy(_._1)
      .map((p, c) => OutputFile(p, c.getBytes(StandardCharsets.UTF_8)))

  val UnfirewalledRefusal: String =
    "refused: an adjudicator on the in-memory resolver path must run behind the held-out firewall (BoundedAdjudicator.firewalled with AdjudicationFirewall.load()); HELD_OUT pairs are never adjudicated outside the named held-out evaluation path"

  /** Resolves `src` in memory and returns the output bytes (P13B-ER1 item (d)); nothing is read
    * from or written to a file system. Refused (`Left`) when `decidedAt` is not an ISO-8601
    * instant, when an adjudicator is given that is not firewalled ([[UnfirewalledRefusal]]), when
    * the policy rule refuses the adjudicator ([[llmPolicyProblem]]), or when the run fails. The
    * caller owns the adjudicator (and closes it). Never throws.
    */
  def runInMemory(
      src: ResolveSource,
      decidedAt: String,
      adjudicator: Option[BoundedAdjudicator] = None,
      llmPolicyOverride: Boolean = false
  ): Either[String, InMemoryRun] =
    Try {
      if (src == null) Left("refused: no input")
      else if (decidedAt == null || Try(java.time.Instant.parse(decidedAt)).isFailure)
        Left("refused: decidedAt must be an ISO-8601 UTC instant")
      else if (adjudicator.exists(a => a == null || !a.firewalled)) Left(UnfirewalledRefusal)
      else
        for {
          llm <- policyLlm
          _ <- llmPolicyProblem(adjudicator.isDefined, llm, llmPolicyOverride).toLeft(())
          out <- Resolver.run(input(prepare(src), decidedAt, adjudicator, llmPolicyOverride))
        } yield InMemoryRun(
          out.runId,
          Hashing.textHash(out.manifestJson),
          files(out),
          out
        )
    }.toEither.left
      .map(e => s"in-memory resolution failed: ${e.getClass.getSimpleName}")
      .flatten
}
