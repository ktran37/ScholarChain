package org.scholarchain.entityresolution.review

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import java.time.Instant

import scala.jdk.CollectionConverters.*
import scala.util.Using

import org.scholarchain.entityresolution.run.ResolveCli

/** TEST-ONLY fixtures for the /7 split (P13B-A1; extended in P13B-A3a to carry the specs migrated
  * from the retired `/6` `evaluate` and `candidate-recall` commands). Nothing here is real gold-set
  * data: the in-memory queue is invented, and the file fixtures put TEST-ONLY synthetic labels on
  * pairs of the committed queue, in temporary directories only, each frozen against its own
  * TEST-ONLY approval root under `java.io.tmpdir` (`StratifiedSplit.ApprovalRoot.forTests`). No
  * fixture reads the human's approval record or the real labels.
  */
object V7TestFixtures {
  val Reviewer: String = TestOnlySyntheticLabels.Reviewer
  private val At = Instant.parse("2026-11-05T10:00:00Z")

  def entry(i: Int, task: Task, keys: Vector[String]): QueueEntry =
    QueueEntry(f"pair-$i%04d", task, s"A:$i", s"B:$i", false, true, Vector.empty, keys)

  def label(e: QueueEntry, v: LabelValue): Label =
    Label(e.pairId, e.task, v, Reviewer, At, "SINGLE_REVIEWER", "TEST-ONLY synthetic")

  /** In-memory TEST-ONLY queue: one giant component (12 works x 5 identity pairs linked by shared
    * name keys, plus 6 work pairs) and 12 whole components of 3 pairs each.
    */
  lazy val queue: Vector[QueueEntry] = {
    val giant = for (w <- 0 until 12; j <- 0 until 5) yield {
      val i = w * 5 + j
      entry(i, Task.RESEARCHER_IDENTITY, Vector(s"work:w$w", s"name:p${(w * 5 + j) % 17}"))
    }
    val giantWorks = (0 until 6).map(w => entry(100 + w, Task.WORK_RESOLUTION, Vector(s"work:w$w")))
    val whole = for (c <- 0 until 12; j <- 0 until 3) yield {
      val i = 200 + c * 3 + j
      val task = if (j == 2) Task.WORK_RESOLUTION else Task.RESEARCHER_IDENTITY
      entry(i, task, Vector(s"work:x$c", s"name:q$c"))
    }
    (giant ++ giantWorks ++ whole).toVector
  }

  /** Labels: giant identity pairs j < 3 MATCH, else NON_MATCH (j == 4 rule-2); giant work pairs
    * MATCH (pair-0105 is the one rule-2 MATCH); whole components alternate.
    */
  lazy val labels: Vector[Label] = queue.map { e =>
    val i = e.pairId.drop(5).toInt
    val v =
      if (i < 100) { if (i % 5 < 3) LabelValue.MATCH else LabelValue.NON_MATCH }
      else if (i < 200) LabelValue.MATCH
      else if ((i / 3) % 2 == 0 || e.task == Task.WORK_RESOLUTION) LabelValue.MATCH
      else LabelValue.NON_MATCH
    label(e, v)
  }

  lazy val rule2: Vector[Label] =
    labels.filter { l =>
      val i = l.pairId.drop(5).toInt
      (i < 100 && i % 5 == 4) || l.pairId == "pair-0105"
    }

  lazy val labelled: Vector[StratifiedSplit.Labelled] =
    StratifiedSplit.labelled(labels, queue, rule2).fold(e => sys.error(e), identity)

  val Inputs: StratifiedSplit.InputFiles = StratifiedSplit.InputFiles(
    StratifiedSplit.InputFile("TEST-ONLY/queue.jsonl", "q" * 64),
    StratifiedSplit.InputFile("TEST-ONLY/labels.csv", "l" * 64),
    StratifiedSplit.InputFile("TEST-ONLY/rule2.csv", "r" * 64)
  )

  lazy val plan: StratifiedSplit.Plan = StratifiedSplit.assign(labelled)
  lazy val dryRun: ujson.Obj =
    StratifiedSplit.withHash(StratifiedSplit.dryRunBody(plan, Inputs, rule2.size))

  /** A temporary repository root holding a TEST-ONLY approval record at the canonical path (P13B-A1
    * repair: only that path is accepted). Not a human record.
    */
  def approvalRoot(content: String): (Path, Path) = {
    val r = Files.createTempDirectory("er-v7-root")
    val p = r.resolve(StratifiedSplit.ApprovalRecordPath)
    Files.createDirectories(p.getParent)
    Files.writeString(p, content)
    (r, p)
  }

  /** A TEST-ONLY record text with the fixed approval line (P13B-A3a, review round 2 finding 3). */
  def approvalText(manifestSha256: String): String =
    s"TEST-ONLY approval fixture; not a human record.\n${StratifiedSplit.ApprovalLinePrefix} $manifestSha256\n"

  /** The TEST-ONLY approval root of a temporary directory (P13B-A3a: tests only). */
  def testRoot(root: Path): StratifiedSplit.ApprovalRoot =
    StratifiedSplit.ApprovalRoot.forTests(root).fold(e => sys.error(e), identity)

  def loadApproval(root: Path, p: Path): StratifiedSplit.ApprovalRecord =
    StratifiedSplit.ApprovalRecord
      .load(testRoot(root), p.toString)
      .fold(e => sys.error(e), identity)

  /** The in-memory TEST-ONLY approval record (canonical path in a temporary root). */
  lazy val memRoot: (Path, Path) = approvalRoot(approvalText(dryRun("manifestSha256").str))
  lazy val memApproval: StratifiedSplit.ApprovalRecord = loadApproval(memRoot._1, memRoot._2)

  lazy val frozen: ujson.Obj =
    StratifiedSplit.frozenFromDryRun(
      dryRun,
      SourceRecords.sha256(StratifiedSplit.render(dryRun).getBytes(StandardCharsets.UTF_8)),
      StratifiedSplit.ApprovalRecordPath,
      memApproval.sha256,
      memApproval.codeLocation,
      memApproval.rootAnchor
    )

  /** The in-memory frozen split, fully verified. */
  lazy val memVerified: StratifiedSplit.VerifiedSplit =
    StratifiedSplit
      .verifiedFrozen(frozen, labels, queue, rule2, "l" * 64, "q" * 64, "r" * 64, Some(memApproval))
      .fold(e => sys.error(e.mkString("; ")), identity)

  /** Re-hashes a manifest after an edit (a tamper that keeps the hash self-consistent). */
  def rehash(m: ujson.Value): ujson.Obj = StratifiedSplit.withHash(m.obj)

  // ---- file fixtures on the committed queue (TEST-ONLY labels, temporary directories) --------

  def read(p: Path): String = Files.readString(p, StandardCharsets.UTF_8)
  def sha(text: String): String = SourceRecords.sha256(text.getBytes(StandardCharsets.UTF_8))

  lazy val queuePath: Path =
    TestSupport.root.resolve("modules/entity-resolution/review-queue/review-queue.jsonl")
  lazy val realQueue: Vector[QueueEntry] = QueueIO.read(read(queuePath)).toOption.get

  /** TEST-ONLY labels on the first 150 reviewable pairs of the committed queue (by pair ID): second
    * hex digit < 8 MATCH, else NON_MATCH; every 23rd row UNSURE.
    */
  lazy val fileLabelRows: Vector[Vector[String]] =
    realQueue.filter(_.countsTowardTarget).sortBy(_.pairId).take(150).zipWithIndex.map { (e, i) =>
      val v =
        if (i % 23 == 22) "UNSURE"
        else if (Integer.parseInt(e.pairId.drop(6).take(1), 16) < 8) "MATCH"
        else "NON_MATCH"
      Vector(
        e.pairId,
        v,
        Reviewer,
        "2026-11-05T10:00:00Z",
        "SINGLE_REVIEWER",
        "TEST-ONLY synthetic"
      )
    }

  /** TEST-ONLY rule-2 rows of a label file: every third NON_MATCH row, plus the first MATCH row. */
  def rule2RowsOf(rows: Vector[Vector[String]]): Vector[Vector[String]] = {
    val nm = rows.filter(_(1) == "NON_MATCH").zipWithIndex.collect {
      case (r, i) if i % 3 == 0 => r
    }
    (nm ++ rows.find(_(1) == "MATCH").toVector).sortBy(_(0))
  }

  /** TEST-ONLY rule-2 file of [[fileLabelRows]]. */
  lazy val fileRule2Rows: Vector[Vector[String]] = rule2RowsOf(fileLabelRows)

  final case class Setup(
      dir: Path,
      labels: Path,
      rule2: Path,
      dryRun: Path,
      dryRunReport: Path,
      approval: Path,
      frozen: Path,
      approvalRoot: Path,
      queue: Path = queuePath
  )

  def args(s: Setup, extra: (String, String)*): Vector[String] =
    Vector(
      "--queue",
      s.queue.toString,
      "--labels",
      s.labels.toString,
      "--rule2-labels",
      s.rule2.toString
    ) ++ extra.flatMap((k, v) => Vector(k, v))

  /** The /7 commands through the TEST-ONLY entry (the canonical record is looked up in `root`). */
  def v7(args: Vector[String], root: Path): Int =
    SplitV7Cli.runForTests(args.head, args.drop(1), TestSupport.AllowTestOnly, root)

  /** The /7 commands with the approval root of [[setup]]. */
  def v7(args: Vector[String]): Int = v7(args, setup.approvalRoot)

  /** A TEST-ONLY frozen /7 split of `queue` with the label rows `rows` (rule-2 rows by
    * [[rule2RowsOf]]): dry run and freeze through the command line, in a new temporary directory
    * with its own TEST-ONLY approval root. Nothing is written under the repository.
    */
  def freezeFixture(
      prefix: String,
      rows: Vector[Vector[String]],
      queue: Path = queuePath
  ): Setup = {
    val dir = Files.createTempDirectory(prefix)
    val labels = dir.resolve("TEST-ONLY-labels.csv")
    Files.writeString(labels, Csv.render(LabelFile.Header +: rows))
    val rule2 = dir.resolve("TEST-ONLY-rule2-labels.csv")
    Files.writeString(rule2, Csv.render(LabelFile.Header +: rule2RowsOf(rows)))
    val dry = dir.resolve("dry/split-manifest-v7-dry-run.json")
    val partial =
      Setup(
        dir,
        labels,
        rule2,
        dry,
        dir.resolve("dry/split-manifest-v7-dry-run.md"),
        dir,
        dir,
        dir,
        queue
      )
    val c1 = TestSupport.cli(Vector("dry-run-split-v7") ++ args(partial, "--out" -> dry.toString))
    require(c1 == 0, s"dry run failed: $c1")
    val (root, approval) = approvalRoot(approvalText(ujson.read(read(dry))("manifestSha256").str))
    val frozen = dir.resolve("split-manifest-v7.json")
    val c2 = v7(
      Vector("freeze-split-v7") ++ args(
        partial,
        "--dry-run-manifest" -> dry.toString,
        "--approval-record" -> approval.toString,
        "--out" -> frozen.toString
      ),
      root
    )
    require(c2 == 0, s"freeze failed: $c2")
    partial.copy(approval = approval, frozen = frozen, approvalRoot = root)
  }

  /** Dry run and freeze through the CLI, once per test JVM. */
  lazy val setup: Setup = freezeFixture("er-v7", fileLabelRows)

  /** The label rows of a TEST-ONLY label CSV text (header dropped). */
  def rowsOf(csv: String): Vector[Vector[String]] =
    Csv.parse(csv).fold(e => sys.error(e.toString), _.tail)

  /** The frozen split of `s`, fully verified (the library input of `EvaluationTool.prepare`). */
  def verifiedOf(s: Setup): StratifiedSplit.VerifiedSplit = {
    val q = read(s.queue)
    val queue = QueueIO.read(q).fold(e => sys.error(e.mkString("; ")), identity)
    def labels(p: Path) = LabelFile
      .validateWith(read(p), queue, Instant.now(), TestSupport.AllowTestOnly)
      .fold(e => sys.error(e), _.accepted)
    StratifiedSplit
      .verifiedFrozen(
        ujson.read(read(s.frozen)),
        labels(s.labels),
        queue,
        labels(s.rule2),
        sha(read(s.labels)),
        sha(q),
        sha(read(s.rule2)),
        Some(loadApproval(s.approvalRoot, s.approval))
      )
      .fold(e => sys.error(e.mkString("; ")), identity)
  }

  lazy val setupVerified: StratifiedSplit.VerifiedSplit = verifiedOf(setup)

  /** A TEST-ONLY frozen /7 split of the committed queue in which EVERY reviewable pair carries a
    * TEST-ONLY label by the rule of `TestOnlySyntheticLabels` (the label set the former `/6`
    * evaluation specs used), once per test JVM (P13B-A3a migration).
    */
  lazy val full: Setup =
    freezeFixture("er-v7-full", rowsOf(TestOnlySyntheticLabels.csv(realQueue)))
  lazy val fullVerified: StratifiedSplit.VerifiedSplit = verifiedOf(full)

  /** The library evaluation of [[full]] with the committed-queue run [[runDir]] (VALID binding). */
  lazy val fullOutput: EvaluationTool.Output =
    libEvaluate(full, fullVerified, runDir).fold(e => sys.error(e), identity)

  /** pairIds of the frozen split of `s` in one partition, read from the manifest (independent of
    * any report).
    */
  def idsIn(s: Setup, sp: Split): Set[String] =
    ujson
      .read(read(s.frozen))("assignments")
      .arr
      .filter(_("split").str == sp.toString)
      .map(_("pairId").str)
      .toSet

  /** The verification flags of a command that reads the frozen split of [[setup]]. */
  def verifyFlags(s: Setup): Vector[String] = Vector(
    "--queue",
    s.queue.toString,
    "--rule2-labels",
    s.rule2.toString,
    "--approval-record",
    s.approval.toString
  )

  /** `evaluate-held-out` on the frozen split of `s` with the run `run`, writing into `out`. */
  def heldOutArgs(s: Setup, run: Path, out: Path, extra: (String, String)*): Vector[String] =
    Vector("evaluate-held-out") ++ args(
      s,
      (Seq(
        "--split-manifest" -> s.frozen.toString,
        "--approval-record" -> s.approval.toString,
        "--run-dir" -> run.toString,
        "--out-dir" -> out.toString
      ) ++ extra)*
    )

  /** Runs `evaluate-held-out` (TEST-ONLY entry) and returns its exit code and stderr. */
  def heldOut(s: Setup, run: Path, out: Path, extra: (String, String)*): (Int, String) =
    withStderr(v7(heldOutArgs(s, run, out, extra*), s.approvalRoot))

  /** A resolver run over `queue` (no labels read) into a new directory under `dir`. */
  def resolve(queue: Path, dir: Path): Path = {
    val out = dir.resolve("run-out")
    val code = ResolveCli.exec(
      Array(
        "--repo-root",
        TestSupport.root.toString,
        "--queue",
        TestSupport.root.relativize(queue).toString,
        "--out-dir",
        out.toString
      )
    )
    require(code == 0, s"resolve failed: $code")
    Using.resource(Files.list(out))(
      _.iterator.asScala.filter(_.getFileName.toString.startsWith("run-")).next()
    )
  }

  /** A copy of a run directory. */
  def copyDir(from: Path, to: Path): Unit =
    Using.resource(Files.walk(from)) { st =>
      st.iterator.asScala.foreach { p =>
        val t = to.resolve(from.relativize(p).toString)
        if (Files.isDirectory(p)) Files.createDirectories(t) else Files.copy(p, t)
      }
    }

  /** A copy of `run` under `to` whose manifest claims the given policy binding for every policy
    * (TEST-ONLY fabrication of recorded metadata; the decisions are unchanged).
    */
  def fabricatedRun(
      run: Path,
      to: Path,
      status: String,
      labelsSha: Option[String],
      splitSha: Option[String],
      partition: String = "CALIBRATION",
      hash: Option[String] = None
  ): Path = {
    copyDir(run, to)
    val m = ujson.read(read(to.resolve("manifest.json")))
    for ((_, p) <- m("policies").obj) {
      val cal = ujson.Obj("status" -> status, "partition" -> partition)
      labelsSha.foreach(h => cal("labelsSha256") = h)
      splitSha.foreach(h => cal("splitManifestSha256") = h)
      p("calibration") = cal
      p("status") = status
      hash.foreach(h => p("hash") = h)
    }
    Files.writeString(to.resolve("manifest.json"), ujson.write(m, indent = 2) + "\n")
    to
  }

  /** The `sha256:` binding values of the labels and the frozen split of `s`. */
  def labelsBinding(s: Setup): String = "sha256:" + sha(read(s.labels))
  def splitBinding(s: Setup): String =
    "sha256:" + ujson.read(read(s.frozen))("manifestSha256").str

  /** The run files of a run directory, as `evaluate-held-out` reads them. */
  def runFilesOf(run: Path): Map[String, String] =
    EvaluateCli.runFiles(run).fold(e => sys.error(e), identity)

  /** LIBRARY evaluation (P13B-A3a: the `evaluate` command is retired) of the verified frozen split
    * of `s` with the run `run`; `labelsText` defaults to the labels the split was made from.
    */
  def libEvaluate(
      s: Setup,
      vs: StratifiedSplit.VerifiedSplit,
      run: Path,
      labelsText: Option[String] = None,
      batch: Option[String] = None
  ): Either[String, EvaluationTool.Output] =
    EvaluationTool
      .prepare(
        read(s.queue),
        labelsText.getOrElse(read(s.labels)),
        vs,
        runFilesOf(run),
        Instant.now(),
        TestSupport.AllowTestOnly,
        batch
      )
      .map(EvaluationTool.evaluate)

  /** The parsed report of a library evaluation (the ordinary or the INVALID name). */
  def reportOf(o: EvaluationTool.Output): ujson.Value =
    ujson.read(
      o.files.getOrElse(
        EvaluationTool.ReportFile,
        o.files(EvaluationTool.InvalidReportFile)
      )
    )

  /** The predictions text of a library evaluation (the ordinary or the INVALID name). */
  def predictionsOf(o: EvaluationTool.Output): String =
    o.files.getOrElse(
      EvaluationTool.PredictionsFile,
      o.files(EvaluationTool.InvalidPredictionsFile)
    )

  /** A resolver run over the committed queue (no labels read), once per test JVM. */
  lazy val runDir: Path = resolve(queuePath, setup.dir)

  def files(dir: Path): Vector[String] =
    if (!Files.exists(dir)) Vector.empty
    else
      Using.resource(Files.list(dir))(
        _.iterator.asScala.map(_.getFileName.toString).toVector.sorted
      )

  /** Runs `f` and returns its result with everything written to `System.err`. */
  def withStderr[T](f: => T): (T, String) = {
    val old = System.err
    val buf = new java.io.ByteArrayOutputStream()
    System.setErr(new java.io.PrintStream(buf, true, "UTF-8"))
    try {
      val r = f
      (r, buf.toString("UTF-8"))
    } finally System.setErr(old)
  }
}
