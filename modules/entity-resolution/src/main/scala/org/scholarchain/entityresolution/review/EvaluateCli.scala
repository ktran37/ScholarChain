package org.scholarchain.entityresolution.review

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, Paths}
import java.time.Instant

import org.scholarchain.entityresolution.model.SafeJson
import scala.jdk.CollectionConverters.*
import scala.util.{Try, Using}

/** Command line for the gold-set evaluation. Reads human labels, so it lives in the review package.
  *
  * {{{
  * evaluate --queue FILE --labels FILE --split-manifest FILE --run-dir DIR --out-dir DIR
  *          [--sensitivity-partition CALIBRATION] [--batch-manifest FILE]
  *          [--allow-invalid-held-out]
  * }}}
  * The report carries the run's policy calibration binding (`policyCalibration`, `heldOutValid`,
  * `status`, `invalidReasons`). When the binding is not valid (policy calibrated on another split
  * or labels, wrong recorded partition, policy hash not the bundled one, a supplied batch manifest
  * that cannot be bound) `evaluate` REFUSES: exit 1, the reasons on stderr, and NOTHING is written
  * (no overall, by-path, error-list or prediction artifact). `--allow-invalid-held-out` is the only
  * way to get output in that situation: it writes `evaluation-report.INVALID.json` and
  * `predictions.INVALID.jsonl` (never the ordinary names), every metrics node and every prediction
  * record carries `status = INVALID` and the reasons, and the exit code is 3, distinct from a valid
  * pass (0). Such output never satisfies a gate (`EvaluationTool.passesGate`). With a valid binding
  * the flag changes nothing. With `--batch-manifest` the labelled pairs outside the frozen batch
  * are reported (not refused). An existing file with different content is never overwritten. The
  * output directory may not be inside a `review-queue` directory.
  *
  * Exit codes: 0 valid report written, 1 refused by validation or binding (invalid labels, split
  * mismatch, queue mismatch, tuning on HELD_OUT, a malformed or too deeply nested queue, split
  * manifest or run manifest, invalid HELD_OUT binding without the flag, an output directory inside
  * `review-queue`, unwritable output), 2 usage or input error (including a flag without its value,
  * an unknown flag, an unreadable --queue, --labels, --split-manifest, --run-dir (a file, a
  * directory without a `manifest.json`, a run over [[MaxRunBytes]]) or --batch-manifest, and an
  * invalid --out-dir or --run-dir path), 3 INVALID diagnostic written.
  *
  * Run directory: only the manifest, the decision files and the overflow and invalid-input records
  * are read, symbolic links are not followed, and their total size is capped at [[MaxRunBytes]].
  */
object EvaluateCli {

  private val ValueFlags = Set(
    "--queue",
    "--labels",
    "--split-manifest",
    "--run-dir",
    "--out-dir",
    "--sensitivity-partition",
    "--batch-manifest"
  )
  private val BoolFlags = Set("--allow-invalid-held-out")

  private def read(p: Path) = Files.readString(p, StandardCharsets.UTF_8)

  /** Cap on the total size of the run files that are read (256 MiB). A run directory over it is an
    * input error (exit 2); the files are read into memory.
    */
  val MaxRunBytes: Long = 256L * 1024 * 1024

  /** The run files `evaluate` uses: the manifest, every `decisions/**/decisions.jsonl` and the
    * overflow and invalid-input records. Nothing else in the directory is read.
    */
  private def needed(rel: String): Boolean =
    rel == "manifest.json" || rel == "overflow/overflow-input.jsonl" ||
      rel == "invalid/invalid-input.jsonl" ||
      (rel.startsWith("decisions/") && rel.endsWith("/decisions.jsonl"))

  /** Reads the needed files of a run directory. Symbolic links are NOT followed (neither a link to
    * a directory nor a link to a file is read: a link where a needed file belongs is a missing
    * file), and the total size of the needed files is capped at `maxBytes`.
    */
  private[review] def runFiles(
      dir: Path,
      maxBytes: Long = MaxRunBytes
  ): Either[String, Map[String, String]] =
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

  /** Library-level entry with an explicit reviewer check, for tests only (no CLI path reaches it).
    */
  private[review] def run(args: Vector[String], reviewerCheck: String => Option[String]): Int =
    CliArgs.parse(args, ValueFlags, BoolFlags) match {
      case Left(e)  => System.err.println(s"evaluate: usage error: $e"); 2
      case Right(o) => runParsed(o, reviewerCheck)
    }

  private def runParsed(o: Map[String, String], reviewerCheck: String => Option[String]): Int = {
    val missing = Vector("--queue", "--labels", "--split-manifest", "--run-dir", "--out-dir")
      .filterNot(o.contains)
    if (missing.nonEmpty) {
      System.err.println(s"evaluate: missing ${missing.mkString(", ")}"); 2
    } else {
      val allowInvalid = o.contains("--allow-invalid-held-out")
      val outE = Try(Paths.get(o("--out-dir"))).toEither
      if (outE.isLeft) {
        System.err.println("evaluate: --out-dir is not a valid path"); 2
      } else if (cannotResolve(outE.toOption.get)) {
        System.err.println(
          "evaluate: cannot resolve --out-dir (symbolic link loop, too many links, or step budget exceeded); nothing written"
        ); 2
      } else if (insideReviewQueue(outE.toOption.get)) {
        System.err.println("evaluate: refusing to write inside a review-queue directory"); 1
      } else {
        // input phase: an unreadable input path is a usage/input error (exit 2)
        val inputs: Either[String, (String, String, String, Map[String, String], Option[String])] =
          for {
            q <- Try(read(Paths.get(o("--queue")))).toEither.left.map(e =>
              s"--queue: ${e.getMessage}"
            )
            l <- Try(read(Paths.get(o("--labels")))).toEither.left
              .map(e => s"--labels: ${e.getMessage}")
            s <- Try(read(Paths.get(o("--split-manifest")))).toEither.left
              .map(e => s"--split-manifest: ${e.getMessage}")
            files <- Try(Paths.get(o("--run-dir"))).toEither.left
              .map(e => s"--run-dir: ${e.getMessage}")
              .flatMap(runFiles(_))
            batch <- o.get("--batch-manifest") match {
              case None    => Right(None)
              case Some(b) =>
                Try(read(Paths.get(b))).toEither.left
                  .map(e => s"--batch-manifest: ${e.getMessage}")
                  .map(Some(_))
            }
          } yield (q, l, s, files, batch)
        inputs match {
          case Left(e) => System.err.println(s"evaluate: cannot read input: $e"); 2
          case Right((q, l, s, files, batchText)) =>
            runInputs(o, outE.toOption.get, allowInvalid, reviewerCheck, q, l, s, files, batchText)
        }
      }
    }
  }

  private def runInputs(
      o: Map[String, String],
      out: Path,
      allowInvalid: Boolean,
      reviewerCheck: String => Option[String],
      q: String,
      l: String,
      s: String,
      files: Map[String, String],
      batch: Option[String]
  ): Int = {
    val r: Either[String, (EvaluationTool.Output, Option[Vector[String]])] = for {
      in <- EvaluationTool.prepare(
        q,
        l,
        s,
        files,
        Instant.now(),
        o.getOrElse("--sensitivity-partition", "CALIBRATION"),
        reviewerCheck,
        batch
      )
      result <- Try(EvaluationTool.evaluate(in)).toEither.left
        .map(e => s"evaluation failed: ${e.getMessage}")
      written <-
        if (!result.valid && !allowInvalid) Right(None)
        else write(result.files, out).map(Some(_))
    } yield (result, written)
    r match {
      case Left(e)               => System.err.println(s"evaluate: $e"); 1
      case Right((result, None)) =>
        System.err.println(
          "evaluate: REFUSED: the HELD_OUT binding is INVALID, so no metrics are published and nothing was written. Reasons:"
        )
        result.invalidReasons.foreach(x => System.err.println(s"evaluate:   - $x"))
        System.err.println(
          "evaluate: to write a diagnostic (every artifact marked INVALID, never a valid pass) pass --allow-invalid-held-out; the exit code is then 3"
        )
        1
      case Right((result, Some(w))) if !result.valid =>
        result.invalidReasons.foreach(x => System.err.println(s"evaluate: WARNING INVALID $x"))
        println(
          s"INVALID diagnostic written to $out (${w.mkString(", ")}); it never satisfies a gate"
        )
        EvaluationTool.InvalidDiagnosticExit
      case Right((_, Some(w))) =>
        println(s"evaluation written to $out (${w.mkString(", ")})"); 0
    }
  }

  /** P5-WO-29 F8: all-or-nothing, through the same temporary-file and rollback helper that
    * `ReviewCli` uses (`AtomicFiles.writeAll`). `beforeMove` is a test seam.
    */
  private[review] def write(
      files: Map[String, String],
      dir: Path,
      beforeMove: String => Unit = _ => ()
  ): Either[String, Vector[String]] =
    Try {
      Files.createDirectories(dir)
      val clash = files.collect {
        case (n, c) if Files.exists(dir.resolve(n)) && read(dir.resolve(n)) != c => n
      }
      if (clash.nonEmpty)
        Left(
          s"refusing to overwrite different existing file(s): ${clash.toVector.sorted.mkString(", ")}"
        )
      else {
        AtomicFiles.writeAll(dir, files, beforeMove)
        Right(files.keys.toVector.sorted)
      }
    }.toEither.left.map(e => s"cannot write ${dir}: ${e.getMessage}").flatten

  def main(args: Array[String]): Unit = {
    val code = exec(args.toVector)
    if (code != 0) sys.exit(code)
  }
}
