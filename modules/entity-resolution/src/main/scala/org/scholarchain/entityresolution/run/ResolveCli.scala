package org.scholarchain.entityresolution.run

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, Paths}

import scala.util.Try

import org.scholarchain.core.Hashing
import org.scholarchain.entityresolution.adjudicate.*
import org.scholarchain.entityresolution.policy.PolicyLoader

/** Entry point: resolves the committed sample candidate pairs end to end, locally.
  *
  * {{{
  * sbt "entityResolution/runMain org.scholarchain.entityresolution.run.ResolveCli"
  *   --repo-root DIR     default: found from the working directory (the directory with build.sbt)
  *   --queue PATH        default modules/entity-resolution/review-queue/review-queue.jsonl (relative to root)
  *   --out-dir DIR       default modules/entity-resolution/resolution-output
  *   --decided-at ISO    logical timestamp stamped on decisions, default 2026-11-06T00:00:00Z
  *   --adjudicator NAME  none (default) | double:abstain | double:threshold
  *                       TEST DOUBLES ONLY: every other name, including every real provider, is a
  *                       usage error (exit 2); see "Adjudicator scope" below
  *   --phase4-works F --phase4-match-candidates F [--phase4-pair-candidates F]
  *   [--phase4-include-coauthor-pairs]
  *                       read Phase 4 exports (JSON lines of selected-works, match-candidates and
  *                       pair-candidates v2) through `Phase4Intake` INSTEAD OF --queue
  *   --llm-policy-override   (flag) allow --adjudicator although a task policy has llm.enabled=false;
  *                       recorded in the manifest (llm.policyOverride)
  * }}}
  * The policy `llm` block is honored: its `maxCalls`, `maxFieldChars`, `maxPromptChars` and
  * `timeoutMillis` bound the adjudicator (the strictest value of the two task policies applies),
  * and `enabled=false` (the shipped value) refuses `--adjudicator` unless the override flag is
  * given. Exit codes: 0 ok, 1 processing error, 2 usage error. It reads only the pair file: no
  * label file.
  *
  * Adjudicator scope ([[AdjudicatorScope]]; P13B-ER1-REPAIR-01, review round 9 finding R9-03): the
  * CLI adjudicator path accepts TEST DOUBLES ONLY (`Doubles.byName`, names `Doubles.Names`). That
  * path is NOT firewalled: it wraps the double in a plain `BoundedAdjudicator` with no held-out
  * gate, and the default queue is the gold review queue. It is safe only because no real provider
  * can be named here. A real model provider must come through `BoundedAdjudicator.firewalled` with
  * the production `AdjudicationFirewall` (as the services `entity-resolution` batch job does, and
  * as `ResolveEntry.runInMemory` requires), never through this CLI.
  */
object ResolveCli {

  /** The statement of the CLI adjudicator scope; printed with every refused `--adjudicator`. */
  val AdjudicatorScope: String =
    "ResolveCli accepts test doubles only (--adjudicator " + Doubles.Names.mkString(" | ") +
      "); its adjudicator path is not firewalled, so a real model provider must come through BoundedAdjudicator.firewalled with the production AdjudicationFirewall, never through this CLI"

  val DefaultQueue = "modules/entity-resolution/review-queue/review-queue.jsonl"
  val DefaultOut = "modules/entity-resolution/resolution-output"
  val DefaultDecidedAt = "2026-11-06T00:00:00Z"

  /** The usage-error line of a refused `--adjudicator` name. */
  def adjudicatorUsageError(reason: String): String = s"usage error: $reason. $AdjudicatorScope"

  def main(args: Array[String]): Unit = sys.exit(exec(args))

  private def findRoot(from: Path): Option[Path] =
    Iterator
      .iterate(from.toAbsolutePath.normalize())(_.getParent)
      .takeWhile(_ != null)
      .find(p => Files.exists(p.resolve("build.sbt")))

  private val Phase4Flags =
    Set("--phase4-works", "--phase4-match-candidates", "--phase4-pair-candidates")
  private val BoolFlags = Set("--llm-policy-override", "--phase4-include-coauthor-pairs")

  /** Cross-flag rules, checked before anything is read or written. */
  private def checkCombination(o: Map[String, String]): Either[String, Map[String, String]] = {
    val p4 =
      Phase4Flags.filter(o.contains) ++ o.keySet.filter(_ == "--phase4-include-coauthor-pairs")
    if (p4.isEmpty) Right(o)
    else if (o.contains("--queue"))
      Left(s"--queue cannot be combined with ${p4.toVector.sorted.mkString(", ")} (two inputs)")
    else if (!o.contains("--phase4-works") || !o.contains("--phase4-match-candidates"))
      Left(
        s"${p4.toVector.sorted.mkString(", ")} needs both --phase4-works and --phase4-match-candidates"
      )
    else Right(o)
  }

  private def parseArgs(args: Array[String]): Either[String, Map[String, String]] = {
    val allowed = Set(
      "--repo-root",
      "--queue",
      "--out-dir",
      "--decided-at",
      "--adjudicator",
      "--phase4-works",
      "--phase4-match-candidates",
      "--phase4-pair-candidates"
    )
    def go(i: Int, acc: Map[String, String]): Either[String, Map[String, String]] =
      if (i >= args.length) Right(acc)
      else if (BoolFlags.contains(args(i)))
        if (acc.contains(args(i))) Left(s"${args(i)} is given more than once")
        else go(i + 1, acc.updated(args(i), "true"))
      else if (!allowed.contains(args(i))) Left(s"unknown argument '${args(i)}'")
      else if (i + 1 >= args.length || args(i + 1).startsWith("--"))
        Left(s"${args(i)} needs a value")
      else if (acc.contains(args(i))) Left(s"${args(i)} is given more than once")
      else go(i + 2, acc.updated(args(i), args(i + 1)))
    go(0, Map.empty).flatMap(checkCombination)
  }

  def exec(args: Array[String]): Int =
    parseArgs(args) match {
      case Left(e)  => System.err.println("usage error: " + e); 2
      case Right(o) =>
        Doubles.byName(o.getOrElse("--adjudicator", "none")) match {
          case Left(e)       => System.err.println(adjudicatorUsageError(e)); 2
          case Right(adjOpt) =>
            val decidedAt = o.getOrElse("--decided-at", DefaultDecidedAt)
            if (Try(java.time.Instant.parse(decidedAt)).isFailure) {
              System.err.println("usage error: --decided-at must be an ISO-8601 UTC instant"); 2
            } else
              Try(
                o.get("--repo-root").map(Paths.get(_)).orElse(findRoot(Paths.get(".")))
              ).toOption.flatten match {
                case None =>
                  System.err.println("usage error: build.sbt not found; pass --repo-root"); 2
                case Some(root) => resolve(root.toAbsolutePath.normalize(), o, adjOpt, decidedAt)
              }
        }
    }

  private def resolve(
      root: Path,
      o: Map[String, String],
      adjOpt: Option[Adjudicator],
      decidedAt: String
  ): Int = {
    val phase4 = o.contains("--phase4-works") || o.contains("--phase4-match-candidates")
    val queueRel = o.getOrElse("--queue", DefaultQueue)
    val outE = Try(Paths.get(o.getOrElse("--out-dir", root.resolve(DefaultOut).toString))).toEither
    def readText(rel: String) =
      Try(new String(Files.readAllBytes(root.resolve(rel)), StandardCharsets.UTF_8)).toEither.left
        .map(e => s"cannot read $rel: ${e.getMessage}")
    // (queue text, input name, parsed intake when Phase 4, input digest)
    // P13B-ER1: the input is prepared by ResolveEntry.prepare, shared with the in-memory entry
    val loaded: Either[String, PreparedInput] =
      if (!phase4)
        readText(queueRel).map(t => ResolveEntry.prepare(ResolveSource.Queue(t, queueRel)))
      else
        for {
          wp <- o.get("--phase4-works").toRight("--phase4-works is required with Phase 4 input")
          cp <- o
            .get("--phase4-match-candidates")
            .toRight("--phase4-match-candidates is required with Phase 4 input")
          w <- readText(wp)
          c <- readText(cp)
          pp = o.get("--phase4-pair-candidates")
          p <- pp.fold[Either[String, String]](Right(""))(readText)
        } yield ResolveEntry.prepare(
          ResolveSource.Phase4(
            w,
            c,
            Some(p),
            o.contains("--phase4-include-coauthor-pairs"),
            s"phase4:$wp;$cp;${pp.getOrElse("-")}"
          )
        )
    loaded match {
      case _ if outE.isLeft =>
        System.err.println("usage error: --out-dir is not a valid path"); 2
      case Left(e)         => System.err.println(e); 2
      case Right(prepared) =>
        val out = outE.toOption.get
        val policies = org.scholarchain.core.ResolutionTask.values.toVector.map(PolicyLoader.load)
        val llm = policies.flatMap(_.toOption).map(_.policy.llm)
        val override_ = o.contains("--llm-policy-override")
        if (adjOpt.isDefined && !override_ && !(llm.nonEmpty && llm.forall(_.enabled))) {
          System.err.println(
            "usage error: the task policies have llm.enabled=false; pass --llm-policy-override to run an adjudicator anyway"
          )
          2
        } else
          run(root, adjOpt, decidedAt, llm, override_, out, prepared)
    }
  }

  private def run(
      root: Path,
      adjOpt: Option[Adjudicator],
      decidedAt: String,
      llm: Vector[org.scholarchain.entityresolution.policy.LlmPolicy],
      override_ : Boolean,
      out: Path,
      prepared: PreparedInput
  ): Int = {
    val adj = adjOpt.map { p =>
      val cfg = ResolveEntry.adjudicationConfig(llm, p.describe)
      new BoundedAdjudicator(cfg, p, new InMemoryAdjudicationCache)
    }
    val result = Resolver.run(ResolveEntry.input(prepared, decidedAt, adj, override_))
    adj.foreach(_.close())
    result.flatMap(Outputs.write(_, out)) match {
      case Left(e)  => System.err.println("error: " + e); 1
      case Right(w) =>
        val r = result.toOption.get
        println(s"run ${r.runId}: ${w.status} ${w.runDir}")
        r.counters.toVector.sortBy(_._1.toString).foreach { (t, c) =>
          println(
            s"  $t input=${c.input} accepted=${c.accepted} rejected=${c.rejected} unresolved=${c.unresolved} " +
              s"conflict=${c.conflict} overflow=${c.overflow} invalid=${c.invalid}"
          )
        }
        println(
          s"  unattributedInvalid=${r.unattributedInvalid} reviewItems=${r.reviewItems.size} manifestSha256=${w.manifestSha256}"
        )
        0
    }
  }
}
