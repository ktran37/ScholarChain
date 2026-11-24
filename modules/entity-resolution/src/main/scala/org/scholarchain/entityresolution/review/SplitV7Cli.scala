package org.scholarchain.entityresolution.review

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, Paths}
import java.time.{Instant, LocalDate, ZoneOffset}

import org.scholarchain.core.{Hashing, ResolutionTask}
import org.scholarchain.entityresolution.model.SafeJson
import scala.util.Try

/** Command lines of the `/7` split, the calibration firewall, label corrections and the held-out
  * evaluation (P13B-A1; repaired in P13B-A1-REPAIR-01). Reached through `ReviewCli <command>`.
  *
  *   - `dry-run-split-v7 --queue F --labels F --rule2-labels F --out F.json`: writes the DRY_RUN
  *     manifest and the Markdown report `F.md` beside it. No metric.
  *   - `check-split-v7 --queue F --labels F --rule2-labels F --manifest F [--approval-record F]`: a
  *     FROZEN manifest needs `--approval-record`.
  *   - `freeze-split-v7 --queue F --labels F --rule2-labels F --dry-run-manifest F
  *     --approval-record F --out F`: needs the canonical approval record
  *     `docs/agent-runs/phase-13b/human-gate-er-split-v7.md` holding the line `APPROVED dry-run
  *     manifestSha256: <the dry-run manifestSha256>`, and dry-run file bytes equal to the rendered
  *     regenerated dry run.
  *   - `calibration-inputs --queue F --split-labels F --rule2-labels F --approval-record F
  *     --split-manifest F --labels F --out F`: the firewall; verifies the split in full, then
  *     refuses any HELD_OUT pair in `--labels` (exit 1, nothing written).
  *   - `apply-corrections --queue F --rule2-labels F --approval-record F --labels F --corrections F
  *     --split-manifest F --out F.csv [--split-labels F] [--previous-provenance F]`: writes `F.csv`
  *     and `F.provenance.json`, never over an existing file. `--split-labels` (the label file the
  *     split was made from) defaults to `--labels`.
  *   - `evaluate-held-out --queue F --labels F --rule2-labels F --split-manifest F
  *     --approval-record F --run-dir D --out-dir D [--corrected-labels F --corrections-provenance
  *     F]`: the explicitly named held-out evaluation of a FROZEN /7 split; refuses a DRY_RUN.
  *
  * Every approval record is resolved by `StratifiedSplit.ApprovalRecord.load` against an anchored
  * root (P13B-A3a, review round 2 finding 2): in production
  * `StratifiedSplit.ApprovalRoot.production` (derived from the code source location; the root must
  * hold `build.sbt`, `.git`, `CLAUDE.md` and `docs/agents.md`, and the working directory must lie
  * inside it), never the working directory or a flag; tests use [[runForTests]] with a TEST-ONLY
  * root under `java.io.tmpdir`. Only the canonical path is accepted, normalized, a regular file,
  * with no symbolic link below the root. The anchor kind and the module's code location RELATIVE to
  * the root (`codeLocationRelativeToRoot`; production: under `modules/entity-resolution/`,
  * otherwise the root is refused as a shadow root) are recorded in `freeze` and in the held-out
  * report; no absolute path is recorded or printed on success (P13B-A3c, human decision H2).
  *
  * The same anchored root is used for every root-relative path of a command (P13B-A3c, review round
  * 4 finding 3): the recorded input and output paths, the review-queue output check and the
  * resolution of the relative paths of a provenance chain. A command that needs it and cannot
  * anchor the root is refused (exit 1).
  *
  * `check-split-v7` of a DRY_RUN given `--approval-record` also prints the anchor kind and the code
  * location relative to the root that a `freeze-split-v7` launched the same way records, and then
  * freeze line 4 verbatim (the same function; P13B-A3e, review round 5b finding 1), so the value is
  * measured before the freeze.
  *
  * Exit codes: 0 ok; 1 a refusal (validation, binding, firewall, an existing different file, an
  * unanchored root, and EVERY problem with the approval record FILE named by `--approval-record`:
  * missing, unreadable, not a regular file, not the canonical path, or not approving; the record is
  * the human gate, so it is never an input error; also a FROZEN `check-split-v7` without the flag,
  * which that command takes as optional); 2 a usage or input error (an unknown flag, a flag without
  * its value, a missing REQUIRED flag, including `--approval-record` for `freeze-split-v7`,
  * `calibration-inputs`, `apply-corrections` and `evaluate-held-out`; an empty `--run-dir` or
  * `--out-dir` of `evaluate-held-out`; an unreadable input file other than the approval record; an
  * unresolvable output path). P13B-A3e, review round 5b finding 5: the FLAG and the FILE differ.
  */
object SplitV7Cli {

  private val Flags: Map[String, (Set[String], Set[String])] = Map(
    "dry-run-split-v7" -> (Set("--queue", "--labels", "--rule2-labels", "--out"), Set.empty),
    "check-split-v7" -> (
      Set("--queue", "--labels", "--rule2-labels", "--manifest", "--approval-record"),
      Set.empty
    ),
    "freeze-split-v7" -> (
      Set(
        "--queue",
        "--labels",
        "--rule2-labels",
        "--dry-run-manifest",
        "--approval-record",
        "--out"
      ),
      Set.empty
    ),
    "calibration-inputs" -> (
      Set(
        "--queue",
        "--split-labels",
        "--rule2-labels",
        "--approval-record",
        "--labels",
        "--split-manifest",
        "--out"
      ),
      Set.empty
    ),
    "apply-corrections" -> (
      Set(
        "--queue",
        "--split-labels",
        "--rule2-labels",
        "--approval-record",
        "--labels",
        "--corrections",
        "--split-manifest",
        "--out",
        "--previous-provenance"
      ),
      Set.empty
    ),
    "evaluate-held-out" -> (
      Set(
        "--queue",
        "--labels",
        "--rule2-labels",
        "--split-manifest",
        "--approval-record",
        "--run-dir",
        "--out-dir",
        "--corrected-labels",
        "--corrections-provenance"
      ),
      Set.empty
    ),
    // P13B-ER1: the adjudication firewall artifact (pair IDs, endpoint keys and partitions only)
    "firewall-artifact-v7" -> (
      Set("--split-manifest", "--queue", "--approval-record", "--out"),
      Set.empty
    )
  )

  private val Required: Map[String, Vector[String]] = Map(
    "dry-run-split-v7" -> Vector("--queue", "--labels", "--rule2-labels", "--out"),
    "check-split-v7" -> Vector("--queue", "--labels", "--rule2-labels", "--manifest"),
    "freeze-split-v7" -> Vector(
      "--queue",
      "--labels",
      "--rule2-labels",
      "--dry-run-manifest",
      "--approval-record",
      "--out"
    ),
    "calibration-inputs" -> Vector(
      "--queue",
      "--split-labels",
      "--rule2-labels",
      "--approval-record",
      "--labels",
      "--split-manifest",
      "--out"
    ),
    "apply-corrections" -> Vector(
      "--queue",
      "--rule2-labels",
      "--approval-record",
      "--labels",
      "--corrections",
      "--split-manifest",
      "--out"
    ),
    "evaluate-held-out" -> Vector(
      "--queue",
      "--labels",
      "--rule2-labels",
      "--split-manifest",
      "--approval-record",
      "--run-dir",
      "--out-dir"
    ),
    "firewall-artifact-v7" -> Vector("--split-manifest", "--queue", "--approval-record", "--out")
  )

  val Commands: Set[String] = Flags.keySet

  val ReportFile = "held-out-evaluation-report.json"
  val ReportMarkdown = "held-out-evaluation-report.md"

  /** Longest provenance chain that is replayed (a longer one is refused). */
  val MaxChain = 64

  private final case class Fail(code: Int, message: String)
  private type R[A] = Either[Fail, A]
  private def refuse(m: String): Fail = Fail(1, m)
  private def input(m: String): Fail = Fail(2, m)

  private def sha(text: String): String =
    SourceRecords.sha256(text.getBytes(StandardCharsets.UTF_8))

  /** A path as recorded in a manifest: relative to the anchored root when inside it. */
  private def recorded(p: String, root: Path): String =
    ReviewCli.recordedOutputDir(Paths.get(p), root)

  /** A recorded path read back: absolute as is, relative against the anchored root. */
  private def resolveRecorded(p: String, root: Path): Path = {
    val g = Paths.get(p)
    if (g.isAbsolute) g else root.resolve(g)
  }

  private def readText(o: Map[String, String], k: String): R[String] =
    Try(Files.readString(Paths.get(o(k)), StandardCharsets.UTF_8)).toEither.left
      .map(e => input(s"$k: cannot read ${o(k)}: ${e.getClass.getSimpleName}"))

  private def queueOf(text: String): R[Vector[QueueEntry]] =
    QueueIO.read(text).left.map(ps => input("--queue: " + ps.take(3).mkString("; ")))

  private def labelsOf(
      flag: String,
      text: String,
      queue: Vector[QueueEntry],
      check: String => Option[String],
      now: Instant
  ): R[Vector[Label]] =
    LabelFile
      .validateWith(text, queue, now, check)
      .left
      .map(e => refuse(s"$flag: $e"))
      .flatMap { rep =>
        if (rep.rejected.isEmpty) Right(rep.accepted)
        else
          Left(
            refuse(
              s"$flag: ${rep.rejected.size} rejected row(s); first: " + rep.rejected
                .take(3)
                .map(x => s"record ${x.record} ${x.pairId}: ${x.reason}")
                .mkString("; ")
            )
          )
      }

  private def json(flag: String, text: String): R[ujson.Value] =
    Try(SafeJson.parse(text)).toEither.left.map(_ => refuse(s"$flag is not JSON"))

  private def outFile(p: String, root: Path): R[Path] =
    Try(Paths.get(p)).toEither.left.map(_ => input(s"output path $p is not valid")).flatMap {
      path =>
        val dir = Option(path.toAbsolutePath.getParent).getOrElse(Paths.get("."))
        if (EvaluateCli.cannotResolve(dir))
          Left(input(s"cannot resolve the output directory of $p"))
        else if (EvaluateCli.insideReviewQueue(dir, root))
          Left(refuse(s"refusing to write inside a review-queue directory ($p)"))
        else Right(path)
    }

  /** Writes all files of one command, all or nothing; an existing file with different content is
    * never replaced, and `fresh` files may not exist at all.
    */
  private def writeFiles(files: Vector[(Path, String)], fresh: Boolean): R[Unit] = {
    val clash = files.filter((p, c) =>
      Files.exists(p) && (fresh || Try(
        Files.readString(p, StandardCharsets.UTF_8)
      ).toOption != Some(c))
    )
    if (clash.nonEmpty)
      Left(
        refuse(
          s"refusing to write over an existing ${if (fresh) "" else "different "}file: ${clash.map(_._1).mkString(", ")}"
        )
      )
    else
      files
        .groupBy(x => Option(x._1.toAbsolutePath.getParent).getOrElse(Paths.get(".")))
        .toVector
        .foldLeft[R[Unit]](
          Right(())
        ) { case (acc, (dir, fs)) =>
          acc.flatMap(_ =>
            Try(
              AtomicFiles.writeAll(dir, fs.map((p, c) => p.getFileName.toString -> c).toMap)
            ).toEither.left
              .map(e => input(s"cannot write ${dir}: ${e.getMessage}"))
          )
        }
  }

  /** The production approval root: anchored from the code source location, and the working
    * directory must lie inside it (a JVM started in another directory holding a `build.sbt` and a
    * same-named record is refused, not resolved against that directory).
    */
  private def productionRoot: Either[String, StratifiedSplit.ApprovalRoot] =
    StratifiedSplit.ApprovalRoot.production.flatMap { r =>
      val cwd = Try(Paths.get(".").toRealPath()).getOrElse(Paths.get(".").toAbsolutePath.normalize)
      Either.cond(
        cwd.startsWith(Paths.get(r.real)),
        r,
        s"the working directory is not inside the anchored repository root (the root that holds the module code at ${r.codeLocation}); run the command from the repository root"
      )
    }

  /** Production entry (through `ReviewCli`): the approval root is [[productionRoot]]. Tests pass a
    * reviewer check that accepts the TEST-ONLY reviewer.
    */
  private[review] def run(
      cmd: String,
      args: Vector[String],
      check: String => Option[String],
      now: Instant = Instant.now()
  ): Int = runWith(cmd, args, check, now, productionRoot, HeldOutLlmEvaluation.gitClaimTracked)

  /** TEST-ONLY entry: the approval root is a temporary directory under `java.io.tmpdir`
    * (`StratifiedSplit.ApprovalRoot.forTests`); no command line reaches it, and a manifest frozen
    * through it records the TEST-ONLY anchor, so it never verifies against the production root.
    */
  private[review] def runForTests(
      cmd: String,
      args: Vector[String],
      check: String => Option[String],
      testRoot: Path,
      now: Instant = Instant.now(),
      claimTracked: HeldOutLlmEvaluation.ClaimTrackedCheck = (_, _) => Right(false)
  ): Int =
    runWith(cmd, args, check, now, StratifiedSplit.ApprovalRoot.forTests(testRoot), claimTracked)

  private def runWith(
      cmd: String,
      args: Vector[String],
      check: String => Option[String],
      now: Instant,
      approvalRoot: Either[String, StratifiedSplit.ApprovalRoot],
      claimTracked: HeldOutLlmEvaluation.ClaimTrackedCheck
  ): Int = {
    val (vf, bf) = Flags(cmd)
    CliArgs.parse(args, vf, bf) match {
      case Left(e)  => System.err.println(s"$cmd: usage error: $e"); 2
      case Right(o) =>
        val missing = Required(cmd).filterNot(o.contains)
        if (missing.nonEmpty) { System.err.println(s"$cmd: missing ${missing.mkString(", ")}"); 2 }
        else {
          val ctx = Ctx(check, now, approvalRoot, claimTracked)
          val r: R[Vector[String]] = cmd match {
            case "dry-run-split-v7"     => dryRun(o, ctx)
            case "check-split-v7"       => checkSplit(o, ctx)
            case "freeze-split-v7"      => freeze(o, ctx)
            case "calibration-inputs"   => calibrationInputs(o, ctx)
            case "apply-corrections"    => applyCorrections(o, ctx)
            case "firewall-artifact-v7" => firewallArtifact(o, ctx)
            case _                      => evaluateHeldOut(o, ctx)
          }
          r match {
            case Left(f) =>
              f.message.linesIterator.foreach(l => System.err.println(s"$cmd: $l")); f.code
            case Right(lines) => lines.foreach(println); 0
          }
        }
    }
  }

  private final case class Ctx(
      check: String => Option[String],
      now: Instant,
      approvalRoot: Either[String, StratifiedSplit.ApprovalRoot],
      claimTracked: HeldOutLlmEvaluation.ClaimTrackedCheck = HeldOutLlmEvaluation.gitClaimTracked
  ) {
    def today: LocalDate = LocalDate.ofInstant(now, ZoneOffset.UTC)

    /** The anchored root every root-relative path of the command is resolved against (P13B-A3c,
      * review round 4 finding 3): the approval root, never the working directory.
      */
    def root: R[Path] =
      approvalRoot.map(_.path).left.map(e => refuse(s"the repository root is not anchored: $e"))
  }

  private final case class SplitInputs(
      queueText: String,
      queue: Vector[QueueEntry],
      labelsText: String,
      labels: Vector[Label],
      rule2Text: String,
      rule2: Vector[Label]
  )

  /** Queue, the label file the split was made from (`labelsFlag`) and the rule-2 label file. */
  private def splitInputs(o: Map[String, String], ctx: Ctx, labelsFlag: String): R[SplitInputs] =
    for {
      qt <- readText(o, "--queue")
      lt <- readText(o, labelsFlag)
      rt <- readText(o, "--rule2-labels")
      q <- queueOf(qt)
      l <- labelsOf(labelsFlag, lt, q, ctx.check, ctx.now)
      r <- labelsOf("--rule2-labels", rt, q, ctx.check, ctx.now)
    } yield SplitInputs(qt, q, lt, l, rt, r)

  private def inputFiles(o: Map[String, String], in: SplitInputs, root: Path) =
    StratifiedSplit.InputFiles(
      StratifiedSplit.InputFile(recorded(o("--queue"), root), sha(in.queueText)),
      StratifiedSplit.InputFile(recorded(o("--labels"), root), sha(in.labelsText)),
      StratifiedSplit.InputFile(recorded(o("--rule2-labels"), root), sha(in.rule2Text))
    )

  private def verifyProblems(
      m: ujson.Value,
      in: SplitInputs,
      approval: Option[StratifiedSplit.ApprovalRecord]
  ): Vector[String] =
    StratifiedSplit.verify(
      m,
      in.labels,
      in.queue,
      in.rule2,
      sha(in.labelsText),
      sha(in.queueText),
      sha(in.rule2Text),
      approval
    )

  /** The approval record of `--approval-record`, loaded from the canonical path only. */
  private def approval(
      o: Map[String, String],
      ctx: Ctx
  ): R[Option[StratifiedSplit.ApprovalRecord]] =
    o.get("--approval-record") match {
      case None    => Right(None)
      case Some(p) =>
        ctx.approvalRoot
          .flatMap(StratifiedSplit.ApprovalRecord.load(_, p))
          .left
          .map(refuse)
          .map(Some(_))
    }

  private def requiredApproval(
      o: Map[String, String],
      ctx: Ctx
  ): R[StratifiedSplit.ApprovalRecord] =
    approval(o, ctx).flatMap(_.toRight(refuse("--approval-record is required")))

  /** Full verification of a FROZEN manifest (the only way to a VerifiedSplit). */
  private def verified(
      m: ujson.Value,
      in: SplitInputs,
      rec: StratifiedSplit.ApprovalRecord,
      prefix: String
  ): R[StratifiedSplit.VerifiedSplit] =
    StratifiedSplit
      .verifiedFrozen(
        m,
        in.labels,
        in.queue,
        in.rule2,
        sha(in.labelsText),
        sha(in.queueText),
        sha(in.rule2Text),
        Some(rec)
      )
      .left
      .map(ps => refuse(prefix + ps.mkString("\n")))

  // ---- dry-run-split-v7 ------------------------------------------------------------------------

  private def dryRun(o: Map[String, String], ctx: Ctx): R[Vector[String]] =
    for {
      _ <- Either.cond(o("--out").endsWith(".json"), (), input("--out must name a .json file"))
      root <- ctx.root
      out <- outFile(o("--out"), root)
      in <- splitInputs(o, ctx, "--labels")
      ps <- StratifiedSplit.labelled(in.labels, in.queue, in.rule2).left.map(refuse)
      plan = StratifiedSplit.assign(ps)
      leaks = StratifiedSplit.leakage(plan.assignments, in.queue, plan.dividedComponent)
      _ <- Either.cond(leaks.isEmpty, (), refuse(leaks.mkString("\n")))
      manifest = StratifiedSplit.withHash(
        StratifiedSplit.dryRunBody(plan, inputFiles(o, in, root), in.rule2.size)
      )
      text = StratifiedSplit.render(manifest)
      report = StratifiedSplit.dryRunReport(manifest)
      reportPath = out.resolveSibling(out.getFileName.toString.stripSuffix(".json") + ".md")
      _ <- writeFiles(Vector(out -> text, reportPath -> report), fresh = false)
    } yield {
      val strata = manifest("strata").arr.map { s =>
        s"stratum ${s("stratum").str}: total ${s("total").num.toInt}, target ${s("target").num.toInt}, achieved ${s("achieved").num.toInt}, difference ${s("difference").num.toInt}, leak-free ${s("leakFreeHeldOut").num.toInt}"
      }
      Vector(
        s"status ${StratifiedSplit.StatusDryRun}: wrote ${recorded(out.toString, root)} and ${recorded(reportPath.toString, root)} (no metric computed)",
        s"sha256 ${sha(text)}  ${out.getFileName}",
        s"sha256 ${sha(report)}  ${reportPath.getFileName}",
        s"manifestSha256 ${manifest("manifestSha256").str}",
        s"labelled ${manifest("labelledPairs").num.toInt}, CALIBRATION ${manifest("calibrationPairs").num.toInt}, HELD_OUT ${manifest("heldOutPairs").num.toInt}",
        s"shared group keys ${manifest("sharedGroupKeyCount").num.toInt} (entity ${manifest("sharedEntityKeyCount").num.toInt}, work ${manifest("sharedWorkKeyCount").num.toInt}); leak-free HELD_OUT ${manifest("leakFree")("leakFreePairs").num.toInt}"
      ) ++ strata
    }

  // ---- check-split-v7 --------------------------------------------------------------------------

  /** The line naming the anchor kind and the code location relative to the root that a freeze from
    * the root `rec` was loaded from records (`freeze.repositoryRootAnchor`,
    * `freeze.codeLocationRelativeToRoot`): line 4 of `freeze-split-v7`, and the last line of
    * `check-split-v7` of a DRY_RUN given `--approval-record` (P13B-A3e, review round 5b finding 1:
    * the value is measured before the freeze by the same function and the same text).
    */
  private def codeLocationLine(rec: StratifiedSplit.ApprovalRecord): String =
    s"code location ${rec.codeLocation} relative to the repository root (anchor: ${rec.rootAnchor})"

  private def checkSplit(o: Map[String, String], ctx: Ctx): R[Vector[String]] =
    for {
      mt <- readText(o, "--manifest")
      in <- splitInputs(o, ctx, "--labels")
      appr <- approval(o, ctx)
      m <- json("--manifest", mt)
      problems = verifyProblems(m, in, appr)
      _ <- Either.cond(problems.isEmpty, (), refuse(problems.mkString("\n")))
    } yield Vector(
      s"split verified: ${m("splitVersion").str} status ${m("status").str}; listed shared keys equal the recomputed keys; no refused leak" +
        (if (m("status").str == StratifiedSplit.StatusFrozen)
           s"; approval record ${StratifiedSplit.ApprovalRecordPath} verified (path, sha256 ${appr.map(_.sha256).getOrElse("")}, approval line for the dry-run manifestSha256, root anchored ${appr.map(_.rootAnchor).getOrElse("")}, code location ${appr.map(_.codeLocation).getOrElse("")} relative to the root; frozen with code location ${m("freeze")("codeLocationRelativeToRoot").str})"
         else "")
    ) ++ (appr match {
      // P13B-A3e (review round 5b finding 1): a DRY_RUN checked with the record prints, before any
      // freeze, the two values a freeze launched the same way records, and freeze line 4 verbatim
      case Some(a) if m("status").str == StratifiedSplit.StatusDryRun =>
        Vector(
          s"approval record ${a.path} loaded (sha256 ${a.sha256}); not frozen. A freeze-split-v7 launched the same way records freeze.repositoryRootAnchor '${a.rootAnchor}' and freeze.codeLocationRelativeToRoot '${a.codeLocation}', and prints as its line 4:",
          codeLocationLine(a)
        )
      case _ => Vector.empty
    })

  // ---- freeze-split-v7 -------------------------------------------------------------------------

  private def freeze(o: Map[String, String], ctx: Ctx): R[Vector[String]] =
    for {
      rec <- requiredApproval(o, ctx)
      root <- ctx.root
      out <- outFile(o("--out"), root)
      _ <- Either.cond(
        Paths
          .get(o("--out"))
          .toAbsolutePath
          .normalize != Paths.get(o("--dry-run-manifest")).toAbsolutePath.normalize,
        (),
        refuse("--out may not be the dry-run manifest")
      )
      dt <- readText(o, "--dry-run-manifest")
      in <- splitInputs(o, ctx, "--labels")
      m <- json("--dry-run-manifest", dt)
      _ <- Either.cond(
        m.objOpt.flatMap(_.get("status")).flatMap(_.strOpt).contains(StratifiedSplit.StatusDryRun),
        (),
        refuse("--dry-run-manifest is not a DRY_RUN manifest")
      )
      problems = verifyProblems(m, in, None)
      _ <- Either.cond(problems.isEmpty, (), refuse(problems.mkString("\n")))
      regen <- StratifiedSplit
        .regenerate(
          m,
          in.labels,
          in.queue,
          in.rule2,
          sha(in.labelsText),
          sha(in.queueText),
          sha(in.rule2Text)
        )
        .left
        .map(refuse)
      // review finding 5: the file bytes must be the rendered regenerated dry run (verify of the
      // frozen manifest requires exactly this, so a reformatted dry run would never verify later)
      regenText = StratifiedSplit.render(regen)
      _ <- Either.cond(
        dt == regenText,
        (),
        refuse(
          s"the dry-run manifest file (sha256 ${sha(dt)}) is not byte-identical to the rendered regenerated dry run (sha256 ${sha(regenText)}); re-run dry-run-split-v7 and have that file approved"
        )
      )
      approved = regen("manifestSha256").str
      // review finding 1, P13B-A3a (round 2 finding 3): the record must hold the fixed approval
      // line for the dry run it approves
      _ <- StratifiedSplit
        .approvalProblem(rec.text, approved)
        .map(p =>
          refuse(
            s"the approval record ${rec.path} does not approve the dry-run manifestSha256 $approved: $p"
          )
        )
        .toLeft(())
      frozen = StratifiedSplit.frozenFromDryRun(
        regen,
        sha(dt),
        rec.path,
        rec.sha256,
        rec.codeLocation,
        rec.rootAnchor
      )
      self = verifyProblems(frozen, in, Some(rec))
      _ <- Either.cond(
        self.isEmpty,
        (),
        refuse("the frozen manifest does not verify:\n" + self.mkString("\n"))
      )
      text = StratifiedSplit.render(frozen)
      _ <- writeFiles(Vector(out -> text), fresh = false)
    } yield Vector(
      s"status ${StratifiedSplit.StatusFrozen}: wrote ${recorded(o("--out"), root)}",
      s"sha256 ${sha(text)}  ${out.getFileName}",
      s"approval record ${rec.path} sha256 ${rec.sha256}; dry-run manifest file sha256 ${sha(dt)}; approved manifestSha256 $approved",
      codeLocationLine(rec)
    )

  // ---- calibration-inputs ----------------------------------------------------------------------

  private def calibrationInputs(o: Map[String, String], ctx: Ctx): R[Vector[String]] =
    for {
      root <- ctx.root
      out <- outFile(o("--out"), root)
      st <- readText(o, "--split-manifest")
      m <- json("--split-manifest", st)
      // a DRY_RUN is refused before anything else is read
      _ <- Either.cond(
        !m.objOpt
          .flatMap(_.get("status"))
          .flatMap(_.strOpt)
          .contains(StratifiedSplit.StatusDryRun),
        (),
        refuse(
          "calibration refused: the split manifest is a DRY_RUN; calibration reads only a FROZEN entity-work-grouped-split/7 manifest"
        )
      )
      rec <- requiredApproval(o, ctx)
      in <- splitInputs(o, ctx, "--split-labels")
      vs <- StratifiedSplit
        .verifiedFrozen(
          m,
          in.labels,
          in.queue,
          in.rule2,
          sha(in.labelsText),
          sha(in.queueText),
          sha(in.rule2Text),
          Some(rec)
        )
        .left
        .map(ps => refuse(CalibrationInputs.splitRefusal(ps)))
      lt <- readText(o, "--labels")
      l <- labelsOf("--labels", lt, in.queue, ctx.check, ctx.now)
      set <- CalibrationInputs.require(vs, l).left.map(refuse)
      body = ujson.Obj(
        "schema" -> CalibrationInputs.Version,
        "splitManifestSha256" -> set.splitManifestSha256,
        "splitManifestFileSha256" -> sha(st),
        "splitVerified" -> "full StratifiedSplit.verify: regenerated from the queue, the split label file and the rule-2 label file; approval record path, sha256 and approved hash checked",
        "splitLabelsSha256" -> sha(in.labelsText),
        "queueSha256" -> sha(in.queueText),
        "rule2LabelsSha256" -> sha(in.rule2Text),
        "approvalRecordSha256" -> rec.sha256,
        "labelsSha256" -> sha(lt),
        "partition" -> "CALIBRATION",
        "pairs" -> ujson.Arr.from(set.labels.map { x =>
          ujson.Obj(
            "pairId" -> x.pairId,
            "task" -> x.task.toString,
            "label" -> x.value.toString
          ): ujson.Value
        }),
        "unsureExcluded" -> set.unsureExcluded,
        "disputedExcluded" -> set.disputedExcluded,
        "rule" -> "every input pair is a CALIBRATION pair of the fully verified frozen split; a HELD_OUT pair refuses the whole input"
      )
      text = ujson.write(body, indent = 2) + "\n"
      _ <- writeFiles(Vector(out -> text), fresh = true)
    } yield Vector(
      s"calibration inputs: ${set.labels.size} CALIBRATION pairs written to ${recorded(o("--out"), root)} (sha256 ${sha(text)})"
    )

  // ---- firewall-artifact-v7 (P13B-ER1) ---------------------------------------------------------

  private def readBytes(o: Map[String, String], k: String): R[Array[Byte]] =
    Try(Files.readAllBytes(Paths.get(o(k)))).toEither.left
      .map(e => input(s"$k: cannot read ${o(k)}: ${e.getClass.getSimpleName}"))

  /** `firewall-artifact-v7 --split-manifest F --queue F --approval-record F --out F`: derives the
    * adjudication firewall artifact (`review.FirewallArtifact.derive`: pair IDs, endpoint keys and
    * partitions only) from the canonical FROZEN `/7` manifest and the queue it records, after
    * checking the approval record's sha256 against `freeze.approvalRecordSha256` and its approval
    * line for `freeze.approvedManifestSha256`. Reads no label file and computes no metric. An
    * existing different `--out` file is never replaced; a byte-identical rerun succeeds.
    */
  private def firewallArtifact(o: Map[String, String], ctx: Ctx): R[Vector[String]] = {
    for {
      root <- ctx.root
      _ <- Either.cond(
        recorded(o("--split-manifest"), root) == FirewallArtifact.SplitManifestPath,
        (),
        refuse(
          s"--split-manifest must be the canonical frozen manifest ${FirewallArtifact.SplitManifestPath}"
        )
      )
      out <- outFile(o("--out"), root)
      mb <- readBytes(o, "--split-manifest")
      qb <- readBytes(o, "--queue")
      m <- json("--split-manifest", new String(mb, StandardCharsets.UTF_8))
      queuePath <- Try(m("inputs")("queue")("path").str).toEither.left
        .map(_ => refuse("the split manifest records no queue path"))
      _ <- Either.cond(
        recorded(o("--queue"), root) == queuePath,
        (),
        refuse(s"--queue must be the queue the split records ($queuePath)")
      )
      rec <- requiredApproval(o, ctx)
      frozenSha <- Try(m("freeze")("approvalRecordSha256").str).toEither.left
        .map(_ => refuse("the split manifest has no freeze record"))
      approved <- Try(m("freeze")("approvedManifestSha256").str).toEither.left
        .map(_ => refuse("the split manifest has no freeze record"))
      _ <- Either.cond(
        rec.sha256 == frozenSha,
        (),
        refuse(
          s"the approval record (sha256 ${rec.sha256}) is not the one the split was frozen with (sha256 $frozenSha)"
        )
      )
      _ <- StratifiedSplit
        .approvalProblem(rec.text, approved)
        .map(p => refuse(s"the approval record does not approve $approved: $p"))
        .toLeft(())
      text <- FirewallArtifact.derive(mb, qb).left.map(refuse)
      _ <- writeFiles(Vector(out -> text), fresh = false)
    } yield {
      val a = ujson.read(text)
      Vector(
        s"firewall artifact ${FirewallArtifact.SchemaVersion}: wrote ${recorded(o("--out"), root)} (no label file read, no metric computed)",
        s"sha256 ${sha(text)}  ${out.getFileName}",
        s"contentSha256 ${a("contentSha256").str}",
        s"split ${a("splitVersion").str} ${a("splitStatus").str}, seed ${a("seed").str}, manifest file sha256 ${a("splitManifest")("fileSha256").str}, manifestSha256 ${a("splitManifest")("manifestSha256").str}",
        s"approval record ${rec.path} sha256 ${rec.sha256} (equals freeze.approvalRecordSha256; approves $approved)",
        s"queue ${a("queue")("path").str} sha256 ${a("queue")("sha256").str}",
        s"pairs ${a("counts")("pairs").num.toInt}: CALIBRATION ${a("counts")("CALIBRATION").num.toInt}, HELD_OUT ${a("counts")("HELD_OUT").num.toInt}"
      )
    }
  }

  // ---- provenance chain replay (review finding 4) ----------------------------------------------

  private def readRecorded(what: String, p: String, root: Path): R[String] =
    Try(Files.readString(resolveRecorded(p, root), StandardCharsets.UTF_8)).toEither.left
      .map(e => refuse(s"$what: cannot read $p: ${e.getClass.getSimpleName}"))

  /** Replays one provenance file and, through `previousProvenance`, every earlier one, from the
    * original label file of the frozen split. Each correction log named in the chain is read (path
    * and sha256), validated again with `LabelCorrections.validate` against the VERIFIED split and
    * applied again; every recorded hash must hold. Returns the replayed output text.
    */
  private def replayChain(
      provText: String,
      frozenFileSha: String,
      original: String,
      split: Map[String, Split],
      ctx: Ctx,
      depth: Int = 0
  ): R[String] =
    if (depth >= MaxChain) Left(refuse(s"provenance chain is longer than $MaxChain; refused"))
    else {
      val where = if (depth == 0) "provenance" else s"provenance (previous $depth)"
      for {
        root <- ctx.root
        pj <- json(where, provText)
        f <- Try {
          (
            pj("schema").str,
            pj("splitManifest")("sha256").str,
            pj("originalLabelsSha256").str,
            pj("inputLabels")("sha256").str,
            pj("corrections")("path").str,
            pj("corrections")("sha256").str,
            pj("output")("sha256").str,
            pj("previousProvenance")
          )
        }.toEither.left.map(_ =>
          refuse(
            s"$where: a required field (schema, splitManifest.sha256, originalLabelsSha256, inputLabels.sha256, corrections.path, corrections.sha256, output.sha256, previousProvenance) is missing or of the wrong type"
          )
        )
        (schema, smSha, origSha, inSha, logPath, logSha, outSha, prev) = f
        _ <- Either.cond(
          schema == LabelCorrections.ProvenanceSchema,
          (),
          refuse(s"$where: schema is not ${LabelCorrections.ProvenanceSchema}")
        )
        _ <- Either.cond(
          smSha == frozenFileSha,
          (),
          refuse(s"$where: splitManifest.sha256 does not bind this frozen split manifest")
        )
        _ <- Either.cond(
          origSha == sha(original),
          (),
          refuse(
            s"$where: originalLabelsSha256 is not the label file the frozen split was made from"
          )
        )
        base <- prev match {
          case ujson.Null => Right(original)
          case pv         =>
            for {
              pp <- Try((pv("path").str, pv("sha256").str)).toEither.left
                .map(_ => refuse(s"$where: previousProvenance must be null or {path, sha256}"))
              text <- readRecorded(s"$where previousProvenance", pp._1, root)
              _ <- Either.cond(
                sha(text) == pp._2,
                (),
                refuse(
                  s"$where: previousProvenance ${pp._1} changed (sha256 ${sha(text)}, recorded ${pp._2})"
                )
              )
              out <- replayChain(text, frozenFileSha, original, split, ctx, depth + 1)
            } yield out
        }
        _ <- Either.cond(
          inSha == sha(base),
          (),
          refuse(s"$where: inputLabels.sha256 is not the replayed input label file")
        )
        log <- readRecorded(s"$where corrections", logPath, root)
        _ <- Either.cond(
          sha(log) == logSha,
          (),
          refuse(s"$where: correction log $logPath changed (sha256 ${sha(log)}, recorded $logSha)")
        )
        out <- LabelCorrections
          .replayStep(base, log, split, ctx.today, ctx.check, logSha)
          .left
          .map(e => refuse(s"$where: the correction log $logPath does not validate on replay:\n$e"))
        _ <- Either.cond(
          sha(out) == outSha,
          (),
          refuse(
            s"$where: replaying $logPath gives sha256 ${sha(out)}, not the recorded output.sha256 $outSha"
          )
        )
      } yield out
    }

  // ---- apply-corrections -----------------------------------------------------------------------

  private def applyCorrections(o: Map[String, String], ctx: Ctx): R[Vector[String]] = {
    val splitLabelsFlag = if (o.contains("--split-labels")) "--split-labels" else "--labels"
    for {
      _ <- Either.cond(o("--out").endsWith(".csv"), (), input("--out must name a .csv file"))
      root <- ctx.root
      out <- outFile(o("--out"), root)
      prov = out.resolveSibling(out.getFileName.toString.stripSuffix(".csv") + ".provenance.json")
      inputsPaths = Vector(
        "--labels",
        "--split-labels",
        "--corrections",
        "--split-manifest",
        "--previous-provenance",
        "--queue",
        "--rule2-labels",
        "--approval-record"
      )
        .flatMap(o.get)
        .map(p => Paths.get(p).toAbsolutePath.normalize)
      _ <- Either.cond(
        !inputsPaths.contains(out.toAbsolutePath.normalize) && !inputsPaths.contains(
          prov.toAbsolutePath.normalize
        ),
        (),
        refuse("refusing to write over an input file")
      )
      st <- readText(o, "--split-manifest")
      m <- json("--split-manifest", st)
      _ <- Either.cond(
        !m.objOpt
          .flatMap(_.get("status"))
          .flatMap(_.strOpt)
          .contains(StratifiedSplit.StatusDryRun),
        (),
        refuse(StratifiedSplit.DryRunRefusal)
      )
      rec <- requiredApproval(o, ctx)
      in <- splitInputs(o, ctx, splitLabelsFlag)
      // review finding 3: the partitions are trusted only after the full verification
      vs <- verified(
        m,
        in,
        rec,
        s"--split-manifest did not pass full verification against $splitLabelsFlag (when --labels is a corrected file, pass --split-labels with the label file the split was made from):\n"
      )
      lt <- readText(o, "--labels")
      ct <- readText(o, "--corrections")
      rows <- LabelCorrections.labelRows(lt).left.map(refuse)
      prev <- (o.get("--previous-provenance") match {
        case None    => Right(None)
        case Some(_) => readText(o, "--previous-provenance").map(Some(_))
      }): R[Option[String]]
      original = in.labelsText
      _ <- prev match {
        case None =>
          Either.cond(
            sha(lt) == sha(original),
            (),
            refuse(
              s"--labels (sha256 ${sha(lt)}) is not the label file the split was made from (${sha(original)}); pass --previous-provenance of the correction that produced it"
            )
          )
        case Some(pt) =>
          // review finding 4: the previous chain is replayed, not trusted
          replayChain(pt, sha(st), original, vs.split, ctx).flatMap(replayed =>
            Either.cond(
              replayed == lt,
              (),
              refuse(
                "--previous-provenance does not replay to --labels byte for byte (a corrected label file is accepted only as the replayed output of its provenance chain)"
              )
            )
          )
      }
      cs <- LabelCorrections
        .validate(ct, rows.map(r => r(0) -> r(1)).toMap, vs.split, ctx.today, ctx.check)
        .left
        .map(es => refuse(es.mkString("\n")))
      text = LabelCorrections.applyTo(rows, cs, sha(ct))
      provJson = ujson.Obj(
        "schema" -> LabelCorrections.ProvenanceSchema,
        "toolVersion" -> LabelCorrections.ToolVersion,
        "inputLabels" -> ujson.Obj("path" -> recorded(o("--labels"), root), "sha256" -> sha(lt)),
        "corrections" -> ujson
          .Obj("path" -> recorded(o("--corrections"), root), "sha256" -> sha(ct)),
        "splitManifest" -> ujson.Obj(
          "path" -> recorded(o("--split-manifest"), root),
          "sha256" -> sha(st),
          "manifestSha256" -> vs.manifestSha256,
          "splitVersion" -> m("splitVersion").str
        ),
        "previousProvenance" -> prev.fold[ujson.Value](ujson.Null)(t =>
          ujson.Obj("path" -> recorded(o("--previous-provenance"), root), "sha256" -> sha(t))
        ),
        "originalLabelsSha256" -> sha(original),
        "output" -> ujson.Obj("path" -> recorded(o("--out"), root), "sha256" -> sha(text)),
        "rowsApplied" -> cs.size,
        "perSplit" -> ujson.Obj(
          "CALIBRATION" -> cs.count(_.split == Split.CALIBRATION),
          "HELD_OUT" -> cs.count(_.split == Split.HELD_OUT)
        ),
        "changes" -> ujson.Arr.from(cs.map { c =>
          ujson.Obj(
            "record" -> c.record,
            "pairId" -> c.pairId,
            "oldLabel" -> c.oldLabel.toString,
            "newLabel" -> c.newLabel.toString,
            "split" -> c.split.toString,
            "date" -> c.date.toString,
            "reviewer" -> c.reviewer
          ): ujson.Value
        }),
        "heldOutIndependenceRule" -> LabelCorrections.IndependenceRule,
        "splitBinding" -> "a correction never moves a pair between splits: the frozen assignments stay keyed by pairId; evaluate-held-out replays this chain (every correction log read by path and sha256, validated again against the fully verified frozen split and applied again from the original labels) and requires byte equality with the corrected file",
        "pathResolution" -> "a relative path in this file is relative to the repository root",
        "firewall" -> "corrected HELD_OUT labels are never an input to calibration: calibration-inputs refuses any HELD_OUT pair, in an original or a corrected file"
      )
      provText = ujson.write(provJson, indent = 2) + "\n"
      _ <- writeFiles(Vector(out -> text, prov -> provText), fresh = true)
    } yield Vector(
      s"applied ${cs.size} correction(s) (CALIBRATION ${cs.count(_.split == Split.CALIBRATION)}, HELD_OUT ${cs.count(_.split == Split.HELD_OUT)})",
      s"sha256 ${sha(text)}  ${recorded(o("--out"), root)}",
      s"sha256 ${sha(provText)}  ${recorded(prov.toString, root)}"
    )
  }

  // ---- evaluate-held-out -----------------------------------------------------------------------

  /** What `evaluate-held-out` and `evaluate-held-out-llm` have verified before a run is read. */
  private final case class HeldOutPrep(
      st: String,
      m: ujson.Value,
      in: SplitInputs,
      rec: StratifiedSplit.ApprovalRecord,
      vs: StratifiedSplit.VerifiedSplit,
      after: Option[(Vector[Label], String, String)],
      root: Path,
      outDir: Path
  )

  /** The shared checks of both held-out commands, in this order: the FROZEN status (a DRY_RUN is
    * refused before anything else is read or written), the corrections flag pair, the run and
    * output directory flags, the inputs, the split approval record, the FULL split verification and
    * the replayed corrections.
    */
  private def heldOutPrepare(o: Map[String, String], ctx: Ctx, cmd: String): R[HeldOutPrep] = {
    val corrected = Vector("--corrected-labels", "--corrections-provenance").filter(o.contains)
    for {
      // the status is checked first: a DRY_RUN is refused before anything else is read or written
      st <- readText(o, "--split-manifest")
      m <- json("--split-manifest", st)
      _ <- m.objOpt.flatMap(_.get("status")).flatMap(_.strOpt) match {
        case Some(StratifiedSplit.StatusDryRun) => Left(refuse(StratifiedSplit.DryRunRefusal))
        case Some(StratifiedSplit.StatusFrozen) => Right(())
        case _                                  =>
          Left(refuse(s"$cmd reads only a FROZEN ${StratifiedSplit.Version} manifest"))
      }
      _ <- Either.cond(
        corrected.isEmpty || corrected.size == 2,
        (),
        input("--corrected-labels and --corrections-provenance go together")
      )
      // P13B-A3c (test-engineer A3b RISK 6): an empty --run-dir would name the working directory;
      // it is refused here, before any directory is walked
      _ <- Either.cond(
        !o.contains("--run-dir") || o("--run-dir").nonEmpty,
        (),
        input("--run-dir is empty: name the run directory")
      )
      // P13B-A3e (review round 5b finding 4): an empty --out-dir would name the working directory
      // (the report would be written into the repository root); refused like an empty --run-dir
      _ <- Either.cond(
        o("--out-dir").nonEmpty,
        (),
        input("--out-dir is empty: name the output directory")
      )
      root <- ctx.root
      outDir <- Try(Paths.get(o("--out-dir"))).toEither.left.map(_ =>
        input("--out-dir is not a valid path")
      )
      _ <- Either.cond(!EvaluateCli.cannotResolve(outDir), (), input("cannot resolve --out-dir"))
      _ <- Either.cond(
        !EvaluateCli.insideReviewQueue(outDir, root),
        (),
        refuse("refusing to write inside a review-queue directory")
      )
      // P13B-A3a: the inputs (a production reviewer check refuses TEST-ONLY labels) are validated
      // before the approval record is loaded
      in <- splitInputs(o, ctx, "--labels")
      rec <- requiredApproval(o, ctx)
      vs <- verified(m, in, rec, "split check failed:\n")
      after <- (if (corrected.isEmpty) Right(None)
                else
                  for {
                    ct <- readText(o, "--corrected-labels")
                    pt <- readText(o, "--corrections-provenance")
                    cl <- labelsOf("--corrected-labels", ct, in.queue, ctx.check, ctx.now)
                    // review finding 4: the chain is replayed back to the original labels and the
                    // result must be the corrected file byte for byte
                    replayed <- replayChain(pt, sha(st), in.labelsText, vs.split, ctx)
                    _ <- Either.cond(
                      replayed == ct,
                      (),
                      refuse(
                        "--corrections-provenance does not replay to --corrected-labels byte for byte; only a corrected file produced by apply-corrections from the original labels of this frozen split is evaluated"
                      )
                    )
                    _ <- Either.cond(
                      cl.map(_.pairId).toSet == in.labels.map(_.pairId).toSet,
                      (),
                      refuse(
                        "the corrected label file does not hold exactly the pairs of the original label file"
                      )
                    )
                  } yield Some((cl, sha(ct), sha(pt)))): R[Option[(Vector[Label], String, String)]]
    } yield HeldOutPrep(st, m, in, rec, vs, after, root, outDir)
  }

  /** The model adjudication result of a final decision (P16-WO-01b), from the run's
    * `adjudication/adjudications.jsonl` (keyed by the decision the model was asked about). A
    * decision on the LLM path is `accept` or `reject` by its (origin) outcome.
    */
  private def llmResultOf(
      d: org.scholarchain.core.ResolutionDecision,
      adjudications: Map[String, ujson.Value]
  ): Option[String] = {
    import org.scholarchain.core.{MatchOutcome, ResolutionPath}
    val (origin, chain) = EvaluationTool.originPath(d)
    if (origin == ResolutionPath.LLM_ADJUDICATED) {
      val o =
        if (!chain) Some(d.outcome)
        else
          d.rulesFired
            .find(_.startsWith("chain-conflict.from="))
            .flatMap(r => Try(MatchOutcome.valueOf(r.dropWhile(_ != '/').drop(1))).toOption)
      o.map(x => if (x == MatchOutcome.ACCEPTED) "accept" else "reject")
    } else
      adjudications.get(d.decisionId).map { a =>
        val result = a("result").str
        a.obj.get("code").flatMap(_.strOpt).fold(result)(c => s"$result:$c")
      }
  }

  /** The shared second half: the run's decisions joined to the labels, the bindings checked, the
    * report built by `build` and written with `extraFiles`; `fresh` refuses any existing file.
    */
  /** The deterministic checks of a run's files against the verified inputs: the run reads, was made
    * from the queue, holds a valid HELD_OUT policy binding, and its adjudication records read
    * (keyed by decision ID). Shared by the report step and, on a rule-only run, the LLM precheck.
    */
  private def runChecks(
      prep: HeldOutPrep,
      runFiles: Map[String, String]
  ): R[(EvaluationTool.LoadedRun, Map[String, ujson.Value])] = {
    val in = prep.in
    val vs = prep.vs
    for {
      run <- EvaluationTool.loadRun(runFiles).left.map(refuse)
      runInput = run.manifest("input")("sha256").str.stripPrefix("sha256:")
      _ <- Either.cond(
        runInput == Hashing.textHash(in.queueText).stripPrefix("sha256:"),
        (),
        refuse(s"run was made from a different queue (run input sha256 $runInput)")
      )
      binding = PolicyBinding.assess(
        run.manifest,
        sha(in.labelsText),
        vs.manifestSha256,
        ResolutionTask.values.toVector.map(_.toString)
      )
      _ <- Either.cond(
        binding.heldOutValid,
        (),
        refuse("HELD_OUT binding INVALID:\n" + binding.warnings.mkString("\n"))
      )
      adjudications <- Try(
        runFiles
          .get("adjudication/adjudications.jsonl")
          .toVector
          .flatMap(_.linesIterator.filter(_.trim.nonEmpty))
          .map(l => SafeJson.parse(l))
          .map(a => a("decisionId").str -> a)
          .toMap
      ).toEither.left.map(_ => refuse("the run's adjudication records are not readable")): R[
        Map[String, ujson.Value]
      ]
    } yield (run, adjudications)
  }

  private def heldOutReport(
      o: Map[String, String],
      prep: HeldOutPrep,
      runFiles: Map[String, String],
      extraInputs: Vector[(String, ujson.Value)],
      build: (Vector[HeldOutReport.Row], Option[Vector[HeldOutReport.Row]], ujson.Obj) => ujson.Obj,
      extraFiles: Vector[(Path, String)],
      fresh: Boolean
  ): R[(ujson.Obj, String, String)] = {
    val HeldOutPrep(st, m, in, rec, vs, after, _, outDir) = prep
    for {
      checked <- runChecks(prep, runFiles)
      (run, adjudications) = checked
      report = {
        val decisions = run.decisions.groupBy(_.provenance.sourceRecordId)
        val leak = m("assignments").arr.map(r => r("pairId").str -> r("leakFree").bool).toMap
        val split = vs.split
        def rows(ls: Vector[Label]): Vector[HeldOutReport.Row] = {
          val disputed = EvaluationTool.disputedDecisiveIds(ls)
          ls.filter(l => split.contains(l.pairId)).map { l =>
            // P13B-A3c (review round 4 finding 4): a pair is scored only from exactly one decision
            // of its task; more than one decision, or one of another task, is an ambiguous join,
            // counted and listed in the report (never folded into noDecision)
            val ds = decisions.getOrElse(l.pairId, Seq.empty)
            val (decision, ambiguous) = ds match {
              case Seq()                                             => (None, None)
              case Seq(d) if d.task == EvaluationTool.taskOf(l.task) => (Some(d), None)
              case Seq(_) => (None, Some(HeldOutReport.WrongTaskDecision))
              case _      => (None, Some(HeldOutReport.MultipleDecisions))
            }
            HeldOutReport.Row(
              l.pairId,
              l.task,
              split(l.pairId),
              l.value,
              decision.map(_.outcome),
              leak.getOrElse(l.pairId, false),
              disputed.contains(l.pairId),
              Some(l.reviewer),
              Some(l.adjudicationStatus),
              ambiguous,
              decision.map(d => EvaluationTool.originPath(d)._1),
              decision.flatMap(d => llmResultOf(d, adjudications)),
              decision
            )
          }
        }
        val inputs = ujson.Obj(
          "queueSha256" -> sha(in.queueText),
          "labelsSha256" -> sha(in.labelsText),
          "splitVersion" -> m("splitVersion").str,
          "splitStatus" -> m("status").str,
          "splitManifestSha256" -> vs.manifestSha256,
          "splitManifestFileSha256" -> sha(st),
          "approvalRecordPath" -> rec.path,
          "approvalRecordSha256" -> rec.sha256,
          // P13B-A3a (review round 2 finding 2) and P13B-A3c (human decision H2): the anchor kind
          // of the root the record was read from and the code location relative to it; no
          // absolute path
          "repositoryRootAnchor" -> rec.rootAnchor,
          "codeLocationRelativeToRoot" -> rec.codeLocation,
          "runId" -> run.runId,
          "runManifestSha256" -> run.manifestSha256
        )
        after.foreach { (_, cSha, pSha) =>
          inputs("correctedLabelsSha256") = cSha
          inputs("correctionsProvenanceSha256") = pSha
          inputs("correctionsReplayed") = true
        }
        extraInputs.foreach((k, v) => inputs(k) = v)
        val evaluated = after.fold(rows(in.labels))(x => rows(x._1))
        val before = after.map(_ => rows(in.labels))
        build(evaluated, before, inputs)
      }
      jsonText = ujson.write(report, indent = 2) + "\n"
      md = HeldOutReport.markdown(report)
      _ <- writeFiles(
        Vector(outDir.resolve(ReportFile) -> jsonText, outDir.resolve(ReportMarkdown) -> md) ++
          extraFiles,
        fresh = fresh
      )
    } yield (report, jsonText, md)
  }

  private def heldOutLines(
      o: Map[String, String],
      root: Path,
      report: ujson.Obj,
      jsonText: String,
      md: String
  ): Vector[String] = {
    val aj = report("ambiguousJoins")("HELD_OUT")
    def n(k: String) = Task.values.toVector.map(t => aj(t.toString)(k).num.toLong).sum
    Vector(
      s"held-out evaluation written to ${recorded(o("--out-dir"), root)}",
      s"sha256 ${sha(jsonText)}  $ReportFile",
      s"sha256 ${sha(md)}  $ReportMarkdown",
      s"HELD_OUT ambiguous joins: ${n("total")} (${HeldOutReport.MultipleDecisions} ${n(HeldOutReport.MultipleDecisions)}, ${HeldOutReport.WrongTaskDecision} ${n(HeldOutReport.WrongTaskDecision)}); never scored, listed in the report"
    )
  }

  private def evaluateHeldOut(o: Map[String, String], ctx: Ctx): R[Vector[String]] =
    for {
      prep <- heldOutPrepare(o, ctx, "evaluate-held-out")
      // P16-WO-01b review A, F4: once the evaluation-only LLM run has claimed the single held-out
      // run, the plain command is refused too (a second held-out evaluation needs a human record)
      _ <- Either.cond(
        !Files.exists(
          prep.root.resolve(HeldOutLlmEvaluation.ClaimPath),
          java.nio.file.LinkOption.NOFOLLOW_LINKS
        ),
        (),
        refuse(
          s"the single held-out run has been claimed (${HeldOutLlmEvaluation.ClaimPath} exists); evaluate-held-out does not run again without a new human record"
        )
      )
      // review A re-review, N1: a claim committed in HEAD refuses too, even when it is absent from
      // the working tree or the index
      _ <- ctx.claimTracked(prep.root, HeldOutLlmEvaluation.ClaimPath) match {
        case Right(false) => Right(())
        case Right(true)  =>
          Left(
            refuse(
              s"the single held-out run has been claimed (${HeldOutLlmEvaluation.ClaimPath} is tracked by git); evaluate-held-out does not run again without a new human record"
            )
          )
        case Left(e) => Left(refuse(s"the claim path cannot be checked: $e"))
      }
      runFiles <- Try(Paths.get(o("--run-dir"))).toEither.left
        .map(_ => input("--run-dir is not a valid path"))
        .flatMap(p => EvaluateCli.runFiles(p).left.map(input))
      r <- heldOutReport(
        o,
        prep,
        runFiles,
        Vector.empty,
        HeldOutReport.build,
        Vector.empty,
        fresh = false
      )
    } yield heldOutLines(o, prep.root, r._1, r._2, r._3)

  // ---- evaluate-held-out-llm (P16-WO-01b, evaluation only) -------------------------------------

  private val LlmFlags: Set[String] =
    Flags("evaluate-held-out")._1 - "--run-dir" + "--evaluation-approval-record"
  private val LlmRequired: Vector[String] =
    Required("evaluate-held-out").filterNot(_ == "--run-dir") :+ "--evaluation-approval-record"

  /** What the LLM precheck verified (everything before the claim). */
  private final case class LlmPre(
      cfg: HeldOutLlmEvaluation.FrozenConfig,
      prep: HeldOutPrep,
      gate: HeldOutLlmEvaluation.HeldOutOnlyGate,
      rec: StratifiedSplit.ApprovalRecord,
      queueName: String
  )

  private def parseLlm(args: Vector[String]): R[Map[String, String]] =
    CliArgs.parse(args, LlmFlags).left.map(e => input(s"usage error: $e")).flatMap { o =>
      val missing = LlmRequired.filterNot(o.contains)
      Either.cond(missing.isEmpty, o, input(s"missing ${missing.mkString(", ")}"))
    }

  /** Entry of `evaluate-held-out-llm` (see `HeldOutLlmEvaluation`). `production` selects the
    * production cross-checks (the bundled firewall must name the same HELD_OUT pairs). Exit codes
    * as the other commands: 0 written, 1 refused (every check, the approval record, the claim, a
    * failed run after the claim), 2 a usage or input error.
    */
  private[review] def runHeldOutLlm(
      args: Vector[String],
      provider: EvaluationProvider,
      check: String => Option[String],
      now: Instant,
      approvalRoot: Either[String, StratifiedSplit.ApprovalRoot],
      config: Either[String, HeldOutLlmEvaluation.FrozenConfig],
      tracked: HeldOutLlmEvaluation.TrackedCheck,
      claimTracked: HeldOutLlmEvaluation.ClaimTrackedCheck,
      production: Boolean
  ): Int = {
    val cmd = HeldOutLlmEvaluation.Command
    parseLlm(args).flatMap(o =>
      heldOutLlm(
        o,
        Ctx(check, now, approvalRoot, claimTracked),
        provider,
        config,
        tracked,
        claimTracked,
        production
      )
    ) match {
      case Left(f) =>
        f.message.linesIterator.foreach(l => System.err.println(s"$cmd: $l")); f.code
      case Right(lines) => lines.foreach(println); 0
    }
  }

  /** Review A, F2: the provider-free precheck of `evaluate-held-out-llm` (see
    * `HeldOutLlmEvaluation.precheck`). Writes nothing.
    */
  private[review] def precheckHeldOutLlm(
      args: Vector[String],
      check: String => Option[String],
      now: Instant,
      approvalRoot: Either[String, StratifiedSplit.ApprovalRoot],
      config: Either[String, HeldOutLlmEvaluation.FrozenConfig],
      tracked: HeldOutLlmEvaluation.TrackedCheck,
      claimTracked: HeldOutLlmEvaluation.ClaimTrackedCheck,
      production: Boolean
  ): Either[String, Unit] =
    parseLlm(args)
      .flatMap(o =>
        llmPrecheck(
          o,
          Ctx(check, now, approvalRoot, claimTracked),
          config,
          tracked,
          claimTracked,
          production
        )
      )
      .map(_ => ())
      .left
      .map(f => s"${HeldOutLlmEvaluation.Command} precheck refused: ${f.message}")

  /** TEST-ONLY entry of `evaluate-held-out-llm`: a TEST-ONLY root, a synthetic config, injected git
    * checks; the production cross-checks are off (the TEST-ONLY split is not the frozen one).
    */
  private[review] def runHeldOutLlmForTests(
      args: Vector[String],
      provider: EvaluationProvider,
      check: String => Option[String],
      testRoot: Path,
      config: HeldOutLlmEvaluation.FrozenConfig,
      tracked: HeldOutLlmEvaluation.TrackedCheck,
      now: Instant = Instant.now(),
      claimTracked: HeldOutLlmEvaluation.ClaimTrackedCheck = (_, _) => Right(false)
  ): Int =
    if (!config.synthetic) {
      System.err.println(
        s"${HeldOutLlmEvaluation.Command}: the TEST-ONLY entry takes a synthetic config only"
      )
      1
    } else
      runHeldOutLlm(
        args,
        provider,
        check,
        now,
        StratifiedSplit.ApprovalRoot.forTests(testRoot),
        Right(config),
        tracked,
        claimTracked,
        production = false
      )

  /** TEST-ONLY precheck (see [[runHeldOutLlmForTests]]). */
  private[review] def precheckHeldOutLlmForTests(
      args: Vector[String],
      check: String => Option[String],
      testRoot: Path,
      config: HeldOutLlmEvaluation.FrozenConfig,
      tracked: HeldOutLlmEvaluation.TrackedCheck,
      claimTracked: HeldOutLlmEvaluation.ClaimTrackedCheck
  ): Either[String, Unit] =
    if (!config.synthetic) Left("the TEST-ONLY precheck takes a synthetic config only")
    else
      precheckHeldOutLlm(
        args,
        check,
        Instant.now(),
        StratifiedSplit.ApprovalRoot.forTests(testRoot),
        Right(config),
        tracked,
        claimTracked,
        production = false
      )

  /** Every check before the claim, with no provider (review A, F2 and F3). */
  private def llmPrecheck(
      o: Map[String, String],
      ctx: Ctx,
      configE: Either[String, HeldOutLlmEvaluation.FrozenConfig],
      tracked: HeldOutLlmEvaluation.TrackedCheck,
      claimTracked: HeldOutLlmEvaluation.ClaimTrackedCheck,
      production: Boolean
  ): R[LlmPre] = {
    import org.scholarchain.entityresolution.run.{ResolveEntry, ResolveSource, Resolver}
    val E = HeldOutLlmEvaluation
    for {
      cfg <- configE.left.map(refuse)
      prep <- heldOutPrepare(o, ctx, E.Command)
      HeldOutPrep(st, _, in, _, vs, _, root, outDir) = prep
      // the frozen config binds the split manifest file, the queue, the HELD_OUT count and policies
      _ <- Either.cond(
        sha(st) == cfg.splitManifestFileSha256,
        (),
        refuse(
          s"the split manifest file sha256 ${sha(st)} is not the one the evaluation config freezes (${cfg.splitManifestFileSha256})"
        )
      )
      _ <- Either.cond(
        sha(in.queueText) == cfg.queueSha256,
        (),
        refuse(
          s"the queue sha256 ${sha(in.queueText)} is not the one the evaluation config freezes"
        )
      )
      heldN = vs.split.count(_._2 == Split.HELD_OUT)
      _ <- Either.cond(
        heldN == cfg.heldOutPairs,
        (),
        refuse(
          s"the verified split has $heldN HELD_OUT pairs, the evaluation config freezes ${cfg.heldOutPairs}"
        )
      )
      _ <- Either.cond(
        cfg.maxCalls <= cfg.heldOutPairs,
        (),
        refuse(
          s"the config's maxCalls ${cfg.maxCalls} exceeds the HELD_OUT pair count ${cfg.heldOutPairs}"
        )
      )
      _ <- E.policyProblem(cfg).map(p => refuse(p)).toLeft(())
      gate <- E.gateOf(in.queueText, vs.split).left.map(refuse)
      _ <- Either.cond(
        gate.heldOutPairs == heldN,
        (),
        refuse("the evaluation gate does not hold every HELD_OUT pair")
      )
      _ <-
        if (!production) Right(())
        else
          AdjudicationFirewall
            .load()
            .flatMap(fw => E.firewallAgrees(in.queueText, vs.split, fw))
            .left
            .map(e => refuse(s"production firewall cross-check: $e"))
      // the human's evaluation approval record: canonical path, approval line, committed in HEAD
      rec <- ctx.approvalRoot
        .flatMap(r =>
          StratifiedSplit.ApprovalRecord.loadAt(
            r,
            o("--evaluation-approval-record"),
            E.ApprovalRecordPath,
            s"the human evaluation approval record ${E.ApprovalRecordPath} does not exist; the held-out LLM evaluation does not run without it"
          )
        )
        .left
        .map(refuse)
      _ <- E.approvalProblem(rec.text, cfg.sha256).map(refuse).toLeft(())
      _ <- tracked(root, E.ApprovalRecordPath).left.map(refuse)
      // the claim: absent in the working tree and not tracked in HEAD (review A, F4)
      _ <- Either.cond(
        !Files.exists(root.resolve(cfg.claimPath), java.nio.file.LinkOption.NOFOLLOW_LINKS),
        (),
        refuse(
          s"the single held-out LLM evaluation has already run (claim ${cfg.claimPath} exists)"
        )
      )
      _ <- claimTracked(root, cfg.claimPath) match {
        case Right(false) => Right(())
        case Right(true)  =>
          Left(
            refuse(
              s"the claim path ${cfg.claimPath} is tracked by git: the single held-out LLM evaluation has already run (the claim was committed)"
            )
          )
        case Left(e) => Left(refuse(s"the claim path cannot be checked: $e"))
      }
      // nothing may be in the way of the outputs
      _ <- Either.cond(
        !Files.exists(outDir.resolve(ReportFile)) && !Files.exists(
          outDir.resolve(ReportMarkdown)
        ) && !Files.exists(outDir.resolve("run")) && !Files.exists(outDir.resolve(E.FailureFile)),
        (),
        refuse(
          s"--out-dir already holds a report, a run directory or a failure record; ${E.Command} writes new files only"
        )
      )
      queueName = recorded(o("--queue"), root)
      // review A, F3: the deterministic run checks (run input, policy binding, adjudication records)
      // on a rule-only in-memory run with no adjudicator, so they cannot fail after the claim
      dry <- Try(
        Resolver.run(
          ResolveEntry.input(
            ResolveEntry.prepare(ResolveSource.Queue(in.queueText, queueName)),
            cfg.decidedAt,
            None,
            llmPolicyOverride = true
          )
        )
      ).toEither.left
        .map(e => s"the rule-only check run threw ${e.getClass.getSimpleName}")
        .flatten
        .left
        .map(e => refuse(s"precheck: $e"))
      _ <- runChecks(prep, dry.files).left.map(f =>
        f.copy(message = s"precheck (rule-only run): ${f.message}")
      )
    } yield LlmPre(cfg, prep, gate, rec, queueName)
  }

  private def heldOutLlm(
      o: Map[String, String],
      ctx: Ctx,
      provider: EvaluationProvider,
      configE: Either[String, HeldOutLlmEvaluation.FrozenConfig],
      tracked: HeldOutLlmEvaluation.TrackedCheck,
      claimTracked: HeldOutLlmEvaluation.ClaimTrackedCheck,
      production: Boolean
  ): R[Vector[String]] = {
    import org.scholarchain.entityresolution.adjudicate.{
      BoundedAdjudicator,
      InMemoryAdjudicationCache
    }
    import org.scholarchain.entityresolution.run.{ResolveEntry, ResolveSource, Resolver}
    val E = HeldOutLlmEvaluation
    for {
      cfg0 <- configE.left.map(refuse)
      _ <- E.providerProblem(provider, cfg0).map(p => refuse(s"provider refused: $p")).toLeft(())
      pre <- llmPrecheck(o, ctx, configE, tracked, claimTracked, production)
      LlmPre(cfg, prep, gate, rec, queueName) = pre
      root = prep.root
      outDir = prep.outDir
      // the once-only claim: after every check, before the first provider call
      claimSha <- E
        .claim(root, cfg.claimPath, E.claimText(cfg, rec.sha256, prep.vs.manifestSha256, ctx.now))
        .left
        .map(refuse)
      adj = BoundedAdjudicator.firewalled(
        cfg.adjudicationConfig,
        provider.adjudicator,
        new InMemoryAdjudicationCache,
        gate
      )
      lines <- {
        // review A, F3: from here every failure keeps what was paid for and is labelled FAILED
        var runId: Option[String] = None
        var runFilesWritten = false
        val post: R[Vector[String]] = for {
          out <- {
            val r =
              try
                Try(
                  Resolver.run(
                    ResolveEntry.input(
                      ResolveEntry.prepare(ResolveSource.Queue(prep.in.queueText, queueName)),
                      cfg.decidedAt,
                      Some(adj),
                      llmPolicyOverride = true
                    )
                  )
                ).toEither.left.map(e => s"the resolver threw ${e.getClass.getSimpleName}").flatten
              finally adj.close()
            r.left.map(e => refuse(s"the resolver run failed: $e"))
          }
          runRel = s"run/${out.runId}"
          _ = runId = Some(out.runId)
          // the run files (decisions and every verdict) are written first, before any report check
          _ <- writeFiles(
            out.files.toVector.sortBy(_._1).map((p, c) => outDir.resolve(runRel).resolve(p) -> c),
            fresh = true
          )
          _ = runFilesWritten = true
          _ <- Either.cond(
            adj.callCount <= cfg.maxCalls,
            (),
            refuse(s"the run made ${adj.callCount} calls, more than maxCalls ${cfg.maxCalls}")
          )
          llmInputs = llmInputsOf(cfg, rec, claimSha, gate, provider, adj, runRel)
          r <- heldOutReport(
            o,
            prep,
            out.files,
            Vector("llmEvaluation" -> llmInputs),
            (rows, before, inputs) => {
              val rep = HeldOutReport.buildWithPaths(rows, before, inputs)
              rep("llmConsistency") = E.consistency(rep, adj.callCount)
              rep
            },
            Vector.empty,
            fresh = true
          )
        } yield heldOutLines(o, root, r._1, r._2, r._3) ++ Vector(
          s"evaluation-only LLM run ${out.runId}: ${adj.callCount} provider call(s) of at most ${cfg.maxCalls}; claim ${cfg.claimPath} sha256 $claimSha; config sha256 ${cfg.sha256}",
          s"provider calls consistent with the report: ${r._1("llmConsistency")("consistent").bool} (sent + sentExcludedUnsureOrDisputed ${r._1("llmConsistency")("sentPlusExcluded")}, providerCalls ${adj.callCount})",
          s"run files under ${recorded(outDir.resolve(runRel).toString, root)}"
        )
        post.left.map { f =>
          val written =
            recordFailure(
              root,
              outDir,
              cfg,
              claimSha,
              runId,
              runFilesWritten,
              adj,
              f.message,
              ctx.now
            )
          f.copy(
            code = 1,
            message =
              s"after the claim (the single run is used): ${E.redactPaths(f.message, root, outDir)}\n$written"
          )
        }
      }
    } yield lines
  }

  private def llmInputsOf(
      cfg: HeldOutLlmEvaluation.FrozenConfig,
      rec: StratifiedSplit.ApprovalRecord,
      claimSha: String,
      gate: HeldOutLlmEvaluation.HeldOutOnlyGate,
      provider: EvaluationProvider,
      adj: org.scholarchain.entityresolution.adjudicate.BoundedAdjudicator,
      runRel: String
  ): ujson.Obj =
    ujson.Obj(
      "tool" -> HeldOutLlmEvaluation.Version,
      "configSha256" -> cfg.sha256,
      "configVersion" -> cfg.configVersion,
      "configStatus" -> cfg.status,
      "synthetic" -> cfg.synthetic,
      "modelId" -> cfg.modelId,
      "promptVersion" -> cfg.promptVersion,
      "erPromptVersion" -> cfg.erPromptVersion,
      "maxCalls" -> cfg.maxCalls,
      "maxFieldChars" -> cfg.maxFieldChars,
      "maxPromptChars" -> cfg.maxPromptChars,
      "timeoutMillis" -> cfg.timeoutMillis,
      "decidedAt" -> cfg.decidedAt,
      "policies" -> ujson.Obj.from(ResolutionTask.values.toVector.map { t =>
        val p = cfg.policies(t)
        t.toString -> (ujson.Obj(
          "resource" -> p.resource,
          "hash" -> p.hash,
          "accept" -> p.accept,
          "reject" -> p.reject
        ): ujson.Value)
      }),
      "evaluationApprovalRecordPath" -> rec.path,
      "evaluationApprovalRecordSha256" -> rec.sha256,
      "claimPath" -> cfg.claimPath,
      "claimSha256" -> claimSha,
      "gate" -> gate.descriptor,
      "provider" -> Try(provider.adjudicator.describe).getOrElse("unknown"),
      "adjudicatorDescriptor" -> adj.describe,
      "providerCalls" -> adj.callCount,
      "adjudicationCounts" -> ujson.Obj.from(
        adj.counts.toVector.sorted.map((k, v) => k -> (ujson.Num(v.toDouble): ujson.Value))
      ),
      "runDirectory" -> runRel,
      "sentPairs" -> "HELD_OUT gold pairs whose rule-path decision is UNRESOLVED (no identifier conflict, not cross-script guarded), at most maxCalls; every other pair is skipped by the evaluation gate before any prompt, cache read or call",
      "noTuning" -> "evaluation only: no output of this run feeds calibration, a threshold, a prompt or a policy"
    )

  /** Review A, F3: the failure record of a run that failed after its claim, written create-new into
    * `--out-dir` and beside the claim (best effort; the outcome is returned as text). It names the
    * claim, the run ID, whether the run files were written, the provider calls and the reason.
    */
  private def recordFailure(
      root: Path,
      outDir: Path,
      cfg: HeldOutLlmEvaluation.FrozenConfig,
      claimSha: String,
      runId: Option[String],
      runFilesWritten: Boolean,
      adj: org.scholarchain.entityresolution.adjudicate.BoundedAdjudicator,
      reason: String,
      now: Instant
  ): String = {
    val E = HeldOutLlmEvaluation
    val text = ujson.write(
      ujson.Obj(
        "schema" -> E.FailureSchema,
        "tool" -> E.Version,
        "status" -> "FAILED",
        "configSha256" -> cfg.sha256,
        "claimPath" -> cfg.claimPath,
        "claimSha256" -> claimSha,
        "runId" -> runId.fold[ujson.Value](ujson.Null)(ujson.Str(_)),
        "runFilesWritten" -> runFilesWritten,
        "runDirectory" -> runId.fold[ujson.Value](ujson.Null)(id => ujson.Str(s"run/$id")),
        "providerCalls" -> adj.callCount,
        "adjudicationCounts" -> ujson.Obj.from(
          adj.counts.toVector.sorted.map((k, v) => k -> (ujson.Num(v.toDouble): ujson.Value))
        ),
        "reason" -> E.redactPaths(reason, root, outDir).take(2000),
        "recordedAt" -> now.toString,
        "rule" -> "the single held-out LLM run failed after its claim; the claim stays, the run files (when written) hold every verdict that was paid for, and no further run is made without a new human decision"
      ),
      indent = 2
    ) + "\n"
    def put(p: Path, shown: String): String =
      Try {
        Files.createDirectories(p.getParent)
        Files.write(
          p,
          text.getBytes(StandardCharsets.UTF_8),
          java.nio.file.StandardOpenOption.CREATE_NEW
        )
        s"failure recorded at $shown"
      }.getOrElse(s"the failure record could not be written at $shown")
    // review A re-review, N2: the record locations are printed without any absolute path
    Vector(
      put(outDir.resolve(E.FailureFile), s"--out-dir/${E.FailureFile}"),
      put(root.resolve(E.failedClaimPath(cfg.claimPath)), E.failedClaimPath(cfg.claimPath))
    ).mkString("; ")
  }
}
