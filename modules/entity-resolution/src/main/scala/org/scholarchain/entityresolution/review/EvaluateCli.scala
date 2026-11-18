package org.scholarchain.entityresolution.review

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, Paths}

import org.scholarchain.entityresolution.model.SafeJson
import scala.jdk.CollectionConverters.*
import scala.util.{Try, Using}

/** The RETIRED gold-set evaluation command `evaluate`, plus the run-directory and output-path
  * helpers that `evaluate-held-out` (`SplitV7Cli`) and `ReviewCli` share.
  *
  * P13B-A3a, human decision D-C (b) (record `docs/agent-runs/phase-13b/human-gate-er-split-v7.md`):
  * `evaluate` refuses EVERY split manifest outright: exit 1, the reason on stderr, nothing written,
  * whatever the flags (no flag is parsed, so a usage error is exit 1 too). A FROZEN
  * entity-work-grouped-split/7 split is evaluated only by `evaluate-held-out`; `/5` and `/6` splits
  * are history whose results stay in the committed Phase 5 reports
  * (`EvaluationTool.retiredCommandRefusal`). The report-building code stays as a library
  * (`EvaluationTool.prepare` takes only a verified frozen `/7` split; `EvaluationTool.evaluate`).
  *
  * Run directory (read by `evaluate-held-out` through [[runFiles]]): only the manifest, the
  * decision files and the overflow and invalid-input records are read, symbolic links are not
  * followed, and their total size is capped at [[MaxRunBytes]].
  */
object EvaluateCli {

  private def read(p: Path) = Files.readString(p, StandardCharsets.UTF_8)

  /** Cap on the total size of the run files that are read (256 MiB). A run directory over it is an
    * input error (exit 2); the files are read into memory.
    */
  val MaxRunBytes: Long = 256L * 1024 * 1024

  /** The run files `evaluate-held-out` uses: the manifest, every `decisions/**/decisions.jsonl` and
    * the overflow and invalid-input records. Nothing else in the directory is read.
    */
  private def needed(rel: String): Boolean =
    rel == "manifest.json" || rel == "overflow/overflow-input.jsonl" ||
      rel == "invalid/invalid-input.jsonl" ||
      (rel.startsWith("decisions/") && rel.endsWith("/decisions.jsonl"))

  /** Reads the needed files of a run directory. Symbolic links are NOT followed (neither a link to
    * a directory nor a link to a file is read: a link where a needed file belongs is a missing
    * file), and the total size of the needed files is capped at `maxBytes`. An empty path (which
    * would name the working directory) is refused before any directory walk (P13B-A3c).
    */
  private[review] def runFiles(
      dir: Path,
      maxBytes: Long = MaxRunBytes
  ): Either[String, Map[String, String]] =
    if (dir.toString.isEmpty)
      Left(
        "--run-dir is empty: name the run directory (an empty path is never the working directory)"
      )
    else
      runFilesOf(dir, maxBytes)

  private def runFilesOf(dir: Path, maxBytes: Long): Either[String, Map[String, String]] =
    Try {
      Using.resource(Files.walk(dir)) { st =>
        val wanted = st
          .iterator()
          .asScala
          .filter(Files.isRegularFile(_, java.nio.file.LinkOption.NOFOLLOW_LINKS))
          .map(p => dir.relativize(p).toString.replace('\\', '/') -> p)
          .filter(x => needed(x._1))
          .toVector
        val total = wanted.map(x => Files.size(x._2)).sum
        if (total > maxBytes)
          throw new IllegalStateException(
            s"the run files total $total bytes, more than the cap $maxBytes bytes"
          )
        wanted.map((rel, p) => rel -> read(p)).toMap
      }
    }.toEither.left
      .map(e => s"cannot read run directory $dir: ${e.getMessage}")
      .flatMap(fs =>
        Either.cond(
          fs.contains("manifest.json"),
          fs,
          s"run directory $dir has no manifest.json (--run-dir must be a directory holding one)"
        )
      )

  /** The parsed `manifest.json` of a run directory. */
  def runManifest(dir: Path): Either[String, ujson.Value] =
    Try(SafeJson.parse(read(dir.resolve("manifest.json")))).toEither.left
      .map(e => s"cannot read run manifest in $dir: ${e.getMessage}")

  /** Round 20 NEW-1: true when the directory the OS would write to lies in a `review-queue`
    * directory. The path is resolved the way the kernel does, component by component, BEFORE any
    * `..` is applied: a symbolic link is followed to its target, and `..` then takes the parent of
    * the resolved path. So `link/..` where `link` points into `review-queue/deep` is
    * `review-queue`, not the lexical parent. The comparison is case-insensitive, and only the
    * components below the repository root are compared (round 19 F-5). A dangling link is followed
    * through its target too.
    */
  def insideReviewQueue(
      p: Path,
      root: Path = ReviewCli.findRepoRoot(Paths.get(".")).getOrElse(Paths.get("."))
  ): Boolean = {
    def named(q: Path): Boolean =
      q.iterator.asScala.exists(_.toString.equalsIgnoreCase("review-queue"))
    // round 20 N-1: an unresolvable path (a symbolic link loop or too many links) FAILS CLOSED: it is refused
    (kernelResolve(p), kernelResolve(root)) match {
      case (Some(real), Some(realRoot)) =>
        // round 20 N-2: an output directory inside the repository is compared below the root only; one
        // outside the repository is compared as its full resolved path (a conservative over-refusal when an
        // ancestor outside the repository is named review-queue)
        val below = if (real.startsWith(realRoot)) realRoot.relativize(real) else real
        named(below)
      case _ => true
    }
  }

  /** True when the output path cannot be resolved. Three cases, all refused: a symbolic link loop;
    * a chain of links deeper than the link limit (40); and the step budget being exhausted (round
    * 22 F-2). Such a path is reported as a resolution failure (exit 2), distinct from the
    * review-queue refusal.
    */
  def cannotResolve(p: Path): Boolean = kernelResolve(p).isEmpty

  /** The path the kernel would open for `p` (absolute, `.` and `..` applied in kernel order,
    * symbolic links followed, existing components canonicalised). A component that does not exist
    * is kept as typed. `None` when the link limit is exceeded (round 20 N-1: no lexical fallback).
    */
  private[review] def kernelResolve(p: Path, budget: Long = KernelStepBudget): Option[Path] =
    kernelResolveWith(p, 0, new java.util.concurrent.atomic.AtomicLong(budget))

  /** Round 22 F-2: the total number of component steps one resolution may take, shared by every
    * recursive symbolic link resolution of that resolution. A fan-out of links can otherwise take
    * exponential time; when the budget is exhausted the path is refused (`None`, exit 2).
    */
  private[review] val KernelStepBudget: Long = 200000L

  private def kernelResolveWith(
      p: Path,
      depth: Int,
      budget: java.util.concurrent.atomic.AtomicLong
  ): Option[Path] =
    if (depth > 40) None
    else {
      val start = p.toAbsolutePath
      var cur: Path = start.getRoot
      var failed = false
      start.iterator.asScala.foreach { name =>
        val s = name.toString
        if (failed || s == ".") ()
        else if (budget.decrementAndGet() < 0) failed = true
        else if (s == "..") cur = Option(cur.getParent).getOrElse(cur)
        else {
          val next = cur.resolve(s)
          if (Files.isSymbolicLink(next)) {
            val target = Try(Files.readSymbolicLink(next)).toOption.getOrElse(next)
            kernelResolveWith(
              if (target.isAbsolute) target else cur.resolve(target),
              depth + 1,
              budget
            ) match {
              case Some(r) => cur = r
              case None    => failed = true
            }
          } else if (Files.exists(next)) cur = Try(next.toRealPath()).toOption.getOrElse(next)
          else cur = next
        }
      }
      if (failed) None else Some(cur)
    }

  def exec(args: Vector[String]): Int = run(args, LabelFile.reviewerProblem)

  /** Cap on the `--split-manifest` file a RETIRED command reads to explain its refusal (16 MiB; the
    * /7 dry run of record is about 105 KB). P13B-A3c, review round 4 finding 8.
    */
  val RetiredManifestMaxBytes: Long = 16L * 1024 * 1024

  /** The `--split-manifest` text a RETIRED command (`evaluate`, `candidate-recall`) reads to choose
    * its explanation: only when the flag names a regular file (a directory, FIFO, device or socket
    * is never opened) of at most [[RetiredManifestMaxBytes]] bytes; at most that many bytes plus
    * one are ever read, so a file that grows while it is read is refused too. None otherwise. Never
    * throws; nothing is written.
    */
  private[review] def retiredManifestText(
      args: Vector[String],
      maxBytes: Long = RetiredManifestMaxBytes
  ): Option[String] =
    args.indexOf("--split-manifest") match {
      case -1 => None
      case i  =>
        args.lift(i + 1).flatMap { p =>
          Try {
            val path = Paths.get(p)
            if (p.isEmpty || !Files.isRegularFile(path) || Files.size(path) > maxBytes) None
            else
              Using.resource(Files.newInputStream(path)) { in =>
                val bytes = in.readNBytes(math.min(maxBytes + 1, Int.MaxValue - 8).toInt)
                Option.when(bytes.length <= maxBytes)(new String(bytes, StandardCharsets.UTF_8))
              }
          }.toOption.flatten
        }
    }

  /** The retired command: refuses whatever it is given (exit 1, nothing written). Only the
    * `--split-manifest` file, when one is named and is a regular file of at most
    * [[RetiredManifestMaxBytes]], is read, to explain the refusal ([[retiredManifestText]]). The
    * reviewer check is not used (no label is read); the parameter keeps the `ReviewCli` dispatch.
    */
  private[review] def run(args: Vector[String], reviewerCheck: String => Option[String]): Int = {
    val manifest = retiredManifestText(args)
    EvaluationTool
      .retiredCommandRefusal("evaluate", manifest)
      .foreach(l => System.err.println(s"evaluate: $l"))
    1
  }

  def main(args: Array[String]): Unit = {
    val code = exec(args.toVector)
    if (code != 0) sys.exit(code)
  }
}
