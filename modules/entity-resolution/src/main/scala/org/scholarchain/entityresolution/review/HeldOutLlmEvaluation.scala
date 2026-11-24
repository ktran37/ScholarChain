package org.scholarchain.entityresolution.review

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, LinkOption, Path, StandardOpenOption}
import java.time.Instant
import java.util.concurrent.TimeUnit

import scala.jdk.CollectionConverters.*
import scala.util.Try

import org.scholarchain.core.{Hashing, ResolutionTask}
import org.scholarchain.entityresolution.adjudicate.{
  AdjudicationConfig,
  AdjudicationGate,
  Adjudicator,
  PromptV1
}
import org.scholarchain.entityresolution.model.SafeJson
import org.scholarchain.entityresolution.policy.PolicyLoader
import org.scholarchain.entityresolution.run.Intake

/** What the services composition hands to the evaluation entry (P16-WO-01b): the model-backed
  * adjudicator and the names it sends under. `modelId`, `promptVersion` and `callTimeoutMillis`
  * must equal the frozen config (for the services adapter: `adapter.config(base).modelVersion`,
  * `.promptVersion` and `.timeoutMillis`); otherwise the entry refuses before any call. The entry
  * never builds a provider, reads a key or opens a connection itself.
  */
final case class EvaluationProvider(
    adjudicator: Adjudicator,
    modelId: String,
    promptVersion: String,
    callTimeoutMillis: Int
)

/** The evaluation-only LLM path of the single held-out run (P16-WO-01b; Phase 16 decision D2b,
  * human, chat 2026-11-23: "Accept, with D2b").
  *
  * Command `evaluate-held-out-llm` (flags: those of `evaluate-held-out` without `--run-dir`, plus
  * `--evaluation-approval-record`), reached ONLY through [[run]] with an [[EvaluationProvider]] (a
  * services main supplies it); `ReviewCli` refuses the command ([[NoProviderRefusal]]), and it is
  * not in `SplitV7Cli.Commands`. In one run it (1) verifies the FROZEN `/7` split in full, exactly
  * as `evaluate-held-out` does; (2) checks the frozen config ([[FrozenConfig]]: the bundled
  * resource, sha256 [[PinnedConfigSha256]]), the provider names, the split manifest file, the
  * queue, the HELD_OUT count and the task policies against it; (3) loads the human approval record
  * at the canonical path [[ApprovalRecordPath]] and requires the line `APPROVED held-out LLM
  * evaluation config sha256: <config sha256>` and that the record is tracked by git and equal to
  * HEAD ([[gitTracked]]); (4) creates the run claim ([[FrozenConfig.claimPath]], create-new only):
  * if it exists, the run is refused (the once-only rule, H1 of Phase 13b); (5) resolves the queue
  * with a bounded adjudicator behind the [[HeldOutOnlyGate]] (HELD_OUT gold pairs only, at most
  * `maxCalls` calls); (6) writes the `/3` report (`HeldOutReport.buildWithPaths`) and the run files
  * under `--out-dir/run/<runId>/`. Every refusal in (1)-(4) happens before any provider call, and a
  * refusal in (1)-(3) leaves no claim.
  *
  * Repair round 1 (review A): [[precheck]] runs every check before the claim with no provider (the
  * services composition calls it before building any client, F2); the record must be committed in
  * HEAD, not only staged (F6); the claim path may not be tracked in HEAD, and plain
  * `evaluate-held-out` refuses while the claim exists (F4); the run checks (run input, policy
  * binding) run on a rule-only in-memory run before the claim, the run files are written as soon as
  * the resolver returns, and a failure after the claim writes [[FailureFile]] and a record beside
  * the claim (F3); the report records [[consistency]] (F6).
  *
  * Firewall: the held-out firewall (`AdjudicationFirewall`, `BoundedAdjudicator.firewalled`) stays
  * in force on every other path. The gate here is `evaluationOnly`, so an adjudicator behind it is
  * not `firewalled` and `ResolveEntry.runInMemory` (the services batch path) refuses it; the gate
  * is built only by [[gateOf]] inside this command. Nothing here writes a policy, threshold, prompt
  * or calibration input.
  */
object HeldOutLlmEvaluation {
  val Command = "evaluate-held-out-llm"
  val Version = "er-held-out-llm-evaluation/1"
  val GateVersion = "held-out-llm-evaluation-gate/1"

  /** The skip code of a pair the evaluation gate refuses (it is not a HELD_OUT gold pair). */
  val GateCode = "NOT_HELD_OUT_EVALUATION_GATE"

  val ApprovalRecordPath = "docs/agent-runs/phase-16/human-gate-experiment-p16-er-held-out.md"
  val ApprovalLinePrefix = "APPROVED held-out LLM evaluation config sha256:"

  val ConfigResource = "evaluation/held-out-llm-evaluation-p16.json"
  val ConfigSchema = "er-held-out-llm-evaluation-config-v1"
  val ClaimSchema = "er-held-out-llm-evaluation-claim-v1"
  val FailureSchema = "er-held-out-llm-evaluation-failure-v1"

  /** The claim path of the bundled config (a test pins the equality); plain `evaluate-held-out`
    * refuses while a file exists there (review A, F4).
    */
  val ClaimPath = "docs/agent-runs/phase-16/verification/er-held-out-llm/run-claim.json"

  /** The failure record written into `--out-dir` when the run fails after the claim (F3). */
  val FailureFile = "held-out-llm-evaluation.FAILED.json"

  /** The failure record written beside the claim (create-new), e.g. `run-claim.FAILED.json`. */
  def failedClaimPath(claimPath: String): String = claimPath.stripSuffix(".json") + ".FAILED.json"

  /** sha256 of the bundled config bytes ([[ConfigResource]]), measured 2026-11-23 with `shasum -a
    * 256`. The human's approval line names this value.
    */
  val PinnedConfigSha256 = "e075b239239e42f22e85f3c5c5a81c920c62dce68064d44a4617132493cf7c71"

  val SyntheticStatus = "TEST-ONLY synthetic"
  val StatusFrozen = "FROZEN"

  val NoProviderRefusal: String =
    s"$Command refused: it runs only through HeldOutLlmEvaluation.run with a model provider supplied by the services composition; ReviewCli has no provider (no model is called from here)"

  // ---- the frozen config ------------------------------------------------------------------------

  final case class PolicyPin(resource: String, hash: String, accept: Double, reject: Double)

  /** The frozen inputs of the run, parsed from the config text (exact schema). `sha256` is the
    * sha256 of the text bytes; `synthetic` is true only for a TEST-ONLY config.
    */
  final case class FrozenConfig private[review] (
      text: String,
      sha256: String,
      status: String,
      configVersion: String,
      approvalRecordPath: String,
      claimPath: String,
      splitVersion: String,
      splitManifestPath: String,
      splitManifestFileSha256: String,
      heldOutPairs: Int,
      queuePath: String,
      queueSha256: String,
      firewallArtifactSha256: String,
      modelId: String,
      promptVersion: String,
      erPromptVersion: String,
      maxCalls: Int,
      maxFieldChars: Int,
      maxPromptChars: Int,
      timeoutMillis: Int,
      policyVersion: String,
      policies: Map[ResolutionTask, PolicyPin],
      decidedAt: String
  ) {

    /** True for a TEST-ONLY config ([[SyntheticStatus]]). */
    def synthetic: Boolean = status == SyntheticStatus

    /** The adjudication bounds of the run, taken from this config only. */
    def adjudicationConfig: AdjudicationConfig =
      AdjudicationConfig(
        enabled = true,
        maxCalls = maxCalls,
        maxFieldChars = maxFieldChars,
        maxPromptChars = maxPromptChars,
        timeoutMillis = timeoutMillis,
        modelVersion = modelId,
        promptVersion = promptVersion,
        policyVersion = policyVersion
      )
  }

  object FrozenConfig {
    private val TopKeys = Set(
      "schema",
      "configVersion",
      "status",
      "purpose",
      "approvalRecordPath",
      "claimPath",
      "split",
      "queue",
      "firewallArtifactSha256",
      "model",
      "prompt",
      "adjudication",
      "policies",
      "decidedAt",
      "sentPairs",
      "provenance"
    )
    private val Hex64 = "^[0-9a-f]{64}$".r

    private[review] def parse(text: String): Either[String, FrozenConfig] =
      Try {
        val m = SafeJson.parse(text)
        def need(c: Boolean, why: String): Either[String, Unit] =
          Either.cond(c, (), s"evaluation config refused: $why")
        def keys(v: ujson.Value, ks: String*) = v.obj.keySet.toSet == ks.toSet
        val sp = m("split")
        val q = m("queue")
        val ad = m("adjudication")
        val pols = m("policies")
        for {
          _ <- need(m.obj.keySet.toSet == TopKeys, "unexpected or missing top-level fields")
          _ <- need(m("schema").str == ConfigSchema, s"schema is not $ConfigSchema")
          _ <- need(
            keys(sp, "version", "manifestPath", "manifestFileSha256", "heldOutPairs") &&
              keys(q, "path", "sha256") && keys(m("model"), "modelId") &&
              keys(m("prompt"), "promptVersion", "erPromptVersion") &&
              keys(
                ad,
                "maxCalls",
                "maxFieldChars",
                "maxPromptChars",
                "timeoutMillis",
                "policyVersion"
              ) &&
              pols.obj.keySet.toSet == ResolutionTask.values.map(_.toString).toSet &&
              pols.obj.values.forall(p => keys(p, "resource", "hash", "accept", "reject")),
            "a section has unexpected or missing fields"
          )
          _ <- need(
            Hex64.matches(sp("manifestFileSha256").str) && Hex64.matches(q("sha256").str),
            "a sha256 is not 64 lower-case hex digits"
          )
          _ <- need(
            Try(Instant.parse(m("decidedAt").str)).isSuccess,
            "decidedAt is not an ISO-8601 instant"
          )
          ints = Vector("maxCalls", "maxFieldChars", "maxPromptChars", "timeoutMillis").map(k =>
            ad(k).num
          )
          _ <- need(
            ints.forall(x => x == x.toInt && x >= 1) && sp("heldOutPairs").num >= 1,
            "a bound is not a positive integer"
          )
          _ <- need(
            Vector(m("model")("modelId").str, m("prompt")("promptVersion").str)
              .forall(s => s.nonEmpty && !s.exists(_.isWhitespace)),
            "the model ID or the prompt version is empty or holds whitespace"
          )
        } yield FrozenConfig(
          text,
          FirewallArtifact.sha256(text.getBytes(StandardCharsets.UTF_8)),
          m("status").str,
          m("configVersion").str,
          m("approvalRecordPath").str,
          m("claimPath").str,
          sp("version").str,
          sp("manifestPath").str,
          sp("manifestFileSha256").str,
          sp("heldOutPairs").num.toInt,
          q("path").str,
          q("sha256").str,
          m("firewallArtifactSha256").str,
          m("model")("modelId").str,
          m("prompt")("promptVersion").str,
          m("prompt")("erPromptVersion").str,
          ad("maxCalls").num.toInt,
          ad("maxFieldChars").num.toInt,
          ad("maxPromptChars").num.toInt,
          ad("timeoutMillis").num.toInt,
          ad("policyVersion").str,
          ResolutionTask.values.toVector.map { t =>
            val p = pols(t.toString)
            t -> PolicyPin(p("resource").str, p("hash").str, p("accept").num, p("reject").num)
          }.toMap,
          m("decidedAt").str
        )
      }.toEither.left
        .map(e => s"evaluation config refused: unreadable (${e.getClass.getSimpleName})")
        .flatten

    /** The bundled config text (the class-path resource [[ConfigResource]]). */
    def bundledText: Either[String, String] =
      Try {
        val in = Option(getClass.getClassLoader.getResourceAsStream(ConfigResource))
          .getOrElse(throw new java.io.FileNotFoundException(ConfigResource))
        try new String(in.readAllBytes(), StandardCharsets.UTF_8)
        finally in.close()
      }.toEither.left.map(e =>
        s"evaluation config refused: cannot read the resource $ConfigResource (${e.getClass.getSimpleName})"
      )

    /** The production config: the bundled resource, its sha256 equal to [[PinnedConfigSha256]],
      * status FROZEN, the canonical record path, and the frozen `/7` manifest and firewall pins.
      */
    lazy val bundled: Either[String, FrozenConfig] =
      bundledText.flatMap { t =>
        val sha = FirewallArtifact.sha256(t.getBytes(StandardCharsets.UTF_8))
        if (sha != PinnedConfigSha256)
          Left(
            s"evaluation config refused: sha256 $sha is not the pinned $PinnedConfigSha256 (the bundled config was changed)"
          )
        else
          parse(t).flatMap { c =>
            if (c.status != StatusFrozen)
              Left("evaluation config refused: the bundled config is not FROZEN")
            else if (c.approvalRecordPath != ApprovalRecordPath)
              Left(s"evaluation config refused: the record path is not $ApprovalRecordPath")
            else if (c.splitManifestFileSha256 != FirewallArtifact.FrozenManifestFileSha256)
              Left("evaluation config refused: it does not name the frozen split manifest")
            else if (c.firewallArtifactSha256 != AdjudicationFirewall.PinnedArtifactSha256)
              Left("evaluation config refused: it does not name the pinned firewall artifact")
            else Right(c)
          }
      }

    /** TEST-ONLY constructor: refused unless MUnit is on the class path, the status is
      * [[SyntheticStatus]], the record path is the canonical one, and the config names neither the
      * frozen split manifest nor the pinned firewall artifact.
      */
    def syntheticFromText(text: String): Either[String, FrozenConfig] =
      if (!AdjudicationFirewall.testFrameworkPresent)
        Left("synthetic evaluation config refused: TEST-ONLY, and no test framework is present")
      else if (text == null) Left("synthetic evaluation config refused: no text")
      else
        parse(text).flatMap { c =>
          if (!c.synthetic)
            Left(s"synthetic evaluation config refused: status must be '$SyntheticStatus'")
          else if (c.approvalRecordPath != ApprovalRecordPath)
            Left(s"synthetic evaluation config refused: the record path is not $ApprovalRecordPath")
          else if (
            c.splitManifestFileSha256 == FirewallArtifact.FrozenManifestFileSha256 ||
            c.firewallArtifactSha256 == AdjudicationFirewall.PinnedArtifactSha256
          )
            Left(
              "synthetic evaluation config refused: it names the frozen split manifest or the pinned firewall artifact"
            )
          else Right(c)
        }
  }

  // ---- the evaluation-only gate ---------------------------------------------------------------

  /** Admits a pair only when its orientation-free endpoint key (`FirewallArtifact.endpointKey`) is
    * a HELD_OUT gold pair of the verified split; refuses every other pair and any null (fail
    * closed). `evaluationOnly`, so it never counts as the firewall.
    */
  final class HeldOutOnlyGate private[review] (
      heldOutKeys: Set[String],
      val heldOutPairs: Int,
      val descriptor: String
  ) extends AdjudicationGate {
    override def evaluationOnly: Boolean = true
    override def refusalCode: String = GateCode
    def refuses(task: ResolutionTask, leftId: String, rightId: String): Boolean =
      task == null || leftId == null || rightId == null ||
        !heldOutKeys.contains(FirewallArtifact.endpointKey(task, leftId, rightId))
    override def toString: String = s"HeldOutOnlyGate($descriptor, heldOut=$heldOutPairs)"
  }

  /** The gate of the HELD_OUT pairs of `split` (a VERIFIED frozen split's partitions), keyed by the
    * endpoint IDs the resolver intake gives each pair's queue line (the rule of the firewall
    * artifact). Refused when a HELD_OUT pair is not in the queue or does not read as one pair, or
    * when two HELD_OUT pairs share an endpoint key.
    */
  private[review] def gateOf(
      queueText: String,
      split: Map[String, Split]
  ): Either[String, HeldOutOnlyGate] =
    Try {
      val held = split.collect { case (id, Split.HELD_OUT) => id }.toSet
      val lineOf: Map[String, String] = queueText.linesIterator
        .filter(_.trim.nonEmpty)
        .map(l => SafeJson.parse(l)("pairId").str -> l)
        .toMap
      val keys = held.toVector.sorted.map { id =>
        lineOf.get(id).toRight(s"evaluation gate: a HELD_OUT pair is not in the queue").flatMap {
          l =>
            val in = Intake.readQueue(l + "\n")
            in.pairs match {
              case Vector(p) if in.invalid.isEmpty && p.pairId == id =>
                Right(FirewallArtifact.endpointKey(p.task, p.left.id, p.right.id))
              case _ => Left("evaluation gate: a HELD_OUT queue line does not read as one pair")
            }
        }
      }
      keys.collectFirst { case Left(e) => e } match {
        case Some(e) => Left(e)
        case None    =>
          val ks = keys.collect { case Right(k) => k }
          if (ks.distinct.size != ks.size)
            Left("evaluation gate: two HELD_OUT pairs share an endpoint key")
          else {
            val digest = Hashing.hash32(GateVersion, ks.sorted*)
            Right(
              new HeldOutOnlyGate(
                ks.toSet,
                ks.size,
                s"$GateVersion(EVALUATION-ONLY, HELD_OUT pairs ${ks.size}, keys $digest)"
              )
            )
          }
      }
    }.toEither.left
      .map(e => s"evaluation gate: cannot read the queue (${e.getClass.getSimpleName})")
      .flatten

  /** Production cross-check: every HELD_OUT pair of the gate is refused by the bundled firewall,
    * and the counts agree (the verified split and the firewall name the same HELD_OUT pairs).
    */
  private[review] def firewallAgrees(
      queueText: String,
      split: Map[String, Split],
      fw: AdjudicationFirewall
  ): Either[String, Unit] =
    Try {
      val held = split.collect { case (id, Split.HELD_OUT) => id }.toSet
      val pairs = Intake.readQueue(queueText).pairs.filter(p => held.contains(p.pairId))
      if (pairs.size != held.size || held.size != fw.heldOutCount)
        Left(
          s"the verified split has ${held.size} HELD_OUT pairs, the queue reads ${pairs.size} of them and the firewall holds ${fw.heldOutCount}"
        )
      else if (!pairs.forall(p => fw.refuses(p.task, p.left.id, p.right.id)))
        Left("a HELD_OUT pair of the verified split is not a HELD_OUT pair of the firewall")
      else Right(())
    }.toEither.left.map(e => s"firewall cross-check failed (${e.getClass.getSimpleName})").flatten

  // ---- the approval line ----------------------------------------------------------------------

  /** Why `text` does not approve `configSha256` (None when it does): at least one line exactly
    * `<ApprovalLinePrefix> <configSha256>` and no line with the prefix in another form or naming
    * another hash.
    */
  def approvalProblem(text: String, configSha256: String): Option[String] = {
    val ls = text.split("\n", -1).toVector.filter(_.startsWith(ApprovalLinePrefix))
    val want = s"$ApprovalLinePrefix $configSha256"
    if (ls.isEmpty)
      Some(s"the evaluation approval record has no approval line '$want'")
    else if (ls.exists(_ != want))
      Some(
        s"the evaluation approval record has an approval line other than '$want': ${ls.filter(_ != want).map(_.take(120)).mkString(" | ")}"
      )
    else None
  }

  // ---- the git check --------------------------------------------------------------------------

  /** `(root, record path relative to it)`: Right when the record may be used. */
  type TrackedCheck = (Path, String) => Either[String, Unit]

  /** The production check: `git -C <root> ls-files --error-unmatch -- <rel>` (tracked) and `git -C
    * <root> diff --quiet HEAD -- <rel>` (equal to HEAD, staged or not). Output is discarded; a git
    * that is missing, fails or takes more than 30 s refuses (fail closed).
    */
  private def git(root: Path, args: String*): Int = {
    val pb = new ProcessBuilder((Vector("git", "-C", root.toString) ++ args).asJava)
    pb.redirectErrorStream(true)
    pb.redirectOutput(ProcessBuilder.Redirect.DISCARD)
    val p = pb.start()
    if (!p.waitFor(30, TimeUnit.SECONDS)) { p.destroyForcibly(); -1 }
    else p.exitValue()
  }

  val gitTracked: TrackedCheck = (root, rel) =>
    Try {
      if (git(root, "ls-files", "--error-unmatch", "--", rel) != 0)
        Left(s"the evaluation approval record $rel is not tracked by git; it must be committed")
      // review A, F6: staged is not enough; the record must be in the HEAD commit
      else if (git(root, "cat-file", "-e", s"HEAD:$rel") != 0)
        Left(
          s"the evaluation approval record $rel is staged but not committed (not in HEAD); it must be committed"
        )
      else if (git(root, "diff", "--quiet", "HEAD", "--", rel) != 0)
        Left(
          s"the evaluation approval record $rel differs from the committed version (HEAD); it must be committed unchanged"
        )
      else Right(())
    }.toEither.left
      .map(e =>
        s"cannot check the evaluation approval record with git (${e.getClass.getSimpleName})"
      )
      .flatten

  /** `(root, claim path relative to it)`: Right(true) when the path is tracked by git (review A,
    * F4: a claim that was committed and then deleted from the working tree still refuses the run).
    */
  type ClaimTrackedCheck = (Path, String) => Either[String, Boolean]

  /** The production claim probe: tracked when `git ls-files --error-unmatch` exits 0 (in the index)
    * or, when it exits 1, when `git cat-file -e HEAD:<path>` exits 0 (in the HEAD commit); any
    * other `ls-files` result (no git, not a repository, a timeout) is a `Left` and refuses (fail
    * closed).
    */
  val gitClaimTracked: ClaimTrackedCheck = (root, rel) =>
    Try {
      git(root, "ls-files", "--error-unmatch", "--", rel) match {
        case 0 => Right(true)
        // review A re-review, N1: the index alone misses a committed claim that was removed with
        // `git rm` (or `git rm --cached`); a claim in the HEAD commit counts as tracked
        case 1 => Right(git(root, "cat-file", "-e", s"HEAD:$rel") == 0)
        case c => Left(s"cannot check the claim path with git (exit $c)")
      }
    }.toEither.left
      .map(e => s"cannot check the claim path with git (${e.getClass.getSimpleName})")
      .flatten

  /** Review A re-review, N2: `text` with the absolute forms of the repository root, the output
    * directory and the user's home directory replaced by `<repo>`, `<out-dir>` and `~` (longest
    * first), so a failure message or record frozen as evidence holds no local absolute path.
    */
  def redactPaths(text: String, root: Path, outDir: Path): String = {
    def forms(p: Path, tag: String): Vector[(String, String)] =
      Vector(
        Try(p.toAbsolutePath.normalize.toString).toOption,
        Try(p.toRealPath().toString).toOption
      ).flatten
        .filter(_.length > 1)
        .map(_ -> tag)
    val outForms = forms(outDir, "<out-dir>") ++
      Option(outDir.toAbsolutePath.getParent).toVector.flatMap(par => forms(par, "<out-dir>/.."))
    val home = Option(System.getProperty("user.home")).filter(_.length > 1).map(_ -> "~").toVector
    val subs = (forms(root, "<repo>") ++ outForms ++ home).distinct.sortBy(-_._1.length)
    subs.foldLeft(text)((t, kv) => t.replace(kv._1, kv._2))
  }

  /** Review A, F6: the runtime consistency check of a `/3` report: the pairs the model was asked
    * about (`sent` + `sentExcludedUnsureOrDisputed`, over every partition and task) against the
    * adjudicator's provider call count. A mismatch is recorded (`consistent` false), never hidden.
    */
  def consistency(report: ujson.Value, providerCalls: Int): ujson.Obj = {
    val sent = Try {
      report("byPath").obj.values
        .flatMap(_.obj.values)
        .map { t =>
          val o = t("LLM_ADJUDICATED")("adjudicationOutcomes")
          o("sent")("total").num.toInt + o("sentExcludedUnsureOrDisputed").num.toInt
        }
        .sum
    }.toOption
    ujson.Obj(
      "rule" -> "sent + sentExcludedUnsureOrDisputed over every partition and task equals providerCalls (every provider call is one pair asked once; the cache is per run and holds no earlier verdict)",
      "sentPlusExcluded" -> sent.fold[ujson.Value](ujson.Null)(n => ujson.Num(n.toDouble)),
      "providerCalls" -> providerCalls,
      "consistent" -> sent.contains(providerCalls)
    )
  }

  // ---- the claim -------------------------------------------------------------------------------

  /** Creates the run claim `rel` under `root` (CREATE_NEW: an existing claim refuses the run). No
    * component below the root may be a symbolic link. Returns the sha256 of the claim text.
    */
  private[review] def claim(root: Path, rel: String, text: String): Either[String, String] =
    Try {
      val p = root.resolve(rel).normalize
      if (!p.startsWith(root.normalize)) Left(s"the claim path $rel is outside the root")
      else {
        val r = root.normalize.relativize(p)
        val link = (1 to r.getNameCount)
          .map(n => root.normalize.resolve(r.subpath(0, n)))
          .find(Files.isSymbolicLink(_))
        if (link.nonEmpty) Left(s"the claim path $rel holds a symbolic link; refused")
        else if (Files.exists(p, LinkOption.NOFOLLOW_LINKS))
          Left(
            s"the single held-out LLM evaluation has already run (claim $rel exists); a second run needs a new human record and a new claim, never this one"
          )
        else {
          Files.createDirectories(p.getParent)
          Files.write(p, text.getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE_NEW)
          Right(FirewallArtifact.sha256(text.getBytes(StandardCharsets.UTF_8)))
        }
      }
    }.toEither.left.map {
      case _: java.nio.file.FileAlreadyExistsException =>
        s"the single held-out LLM evaluation has already run (claim $rel exists)"
      case e => s"cannot create the claim $rel (${e.getClass.getSimpleName})"
    }.flatten

  /** The claim text. */
  private[review] def claimText(
      cfg: FrozenConfig,
      approvalSha256: String,
      splitManifestSha256: String,
      now: Instant
  ): String =
    ujson.write(
      ujson.Obj(
        "schema" -> ClaimSchema,
        "tool" -> Version,
        "configSha256" -> cfg.sha256,
        "configVersion" -> cfg.configVersion,
        "evaluationApprovalRecordPath" -> cfg.approvalRecordPath,
        "evaluationApprovalRecordSha256" -> approvalSha256,
        "splitManifestSha256" -> splitManifestSha256,
        "claimedAt" -> now.toString,
        "rule" -> "created (create-new only) after every check passed and before the first provider call; while it exists the evaluation-only LLM run is refused. It is never deleted by any tool; a further run is a new human decision."
      ),
      indent = 2
    ) + "\n"

  /** Checks of the provider against the config (before any read or call). */
  private[review] def providerProblem(p: EvaluationProvider, cfg: FrozenConfig): Option[String] =
    if (p == null || p.adjudicator == null) Some("no provider was supplied")
    else if (p.modelId != cfg.modelId)
      Some(s"the provider's model ID '${p.modelId}' is not the frozen model ${cfg.modelId}")
    else if (p.promptVersion != cfg.promptVersion)
      Some(s"the provider's prompt version is not the frozen prompt ${cfg.promptVersion}")
    else if (p.callTimeoutMillis != cfg.timeoutMillis)
      Some(
        s"the provider's call timeout ${p.callTimeoutMillis} ms is not the frozen timeout ${cfg.timeoutMillis} ms"
      )
    else if (cfg.erPromptVersion != PromptV1.Version)
      Some(s"the config's candidate prompt ${cfg.erPromptVersion} is not ${PromptV1.Version}")
    else None

  /** Checks of the shipped task policies against the config's pins. */
  private[review] def policyProblem(cfg: FrozenConfig): Option[String] =
    ResolutionTask.values.toVector.flatMap { t =>
      PolicyLoader.load(t) match {
        case Left(e)   => Some(s"policy $t does not load: $e")
        case Right(lp) =>
          val pin = cfg.policies(t)
          Option.when(
            pin.hash != lp.hash || pin.resource != lp.resource ||
              pin.accept != lp.policy.thresholds.accept || pin.reject != lp.policy.thresholds.reject
          )(s"policy $t (${lp.resource}, ${lp.hash}) is not the policy the config freezes")
      }
    }.headOption

  /** Production entry (the services composition calls it with its model-backed provider): the
    * bundled config, the anchored production root and the git check.
    */
  def run(args: Vector[String], provider: EvaluationProvider): Int =
    SplitV7Cli.runHeldOutLlm(
      args,
      provider,
      LabelFile.reviewerProblem,
      Instant.now(),
      StratifiedSplit.ApprovalRoot.production,
      FrozenConfig.bundled,
      gitTracked,
      gitClaimTracked,
      production = true
    )

  /** Review A, F2: every check the run makes before its claim, with no provider: the flags, the
    * frozen config pin, the FROZEN split and its full verification, the split manifest file, the
    * queue, the HELD_OUT count, the policies, the gate and the firewall cross-check, the evaluation
    * approval record (canonical path, the exact approval line, committed and unchanged in HEAD),
    * the claim (absent, and not tracked in HEAD), the out-dir, and the deterministic run checks on
    * a rule-only in-memory run (run input, policy binding). Reads no key, builds no client and
    * writes nothing. The services composition calls it before it builds any model client; the run
    * makes the same checks again.
    */
  def precheck(args: Vector[String]): Either[String, Unit] =
    SplitV7Cli.precheckHeldOutLlm(
      args,
      LabelFile.reviewerProblem,
      Instant.now(),
      StratifiedSplit.ApprovalRoot.production,
      FrozenConfig.bundled,
      gitTracked,
      gitClaimTracked,
      production = true
    )
}
