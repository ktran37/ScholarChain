package org.scholarchain.adversarial.erpipeline

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import java.time.Instant

import scala.jdk.CollectionConverters.*
import scala.util.{Try, Using}

import org.scholarchain.entityresolution.review.*
import org.scholarchain.entityresolution.run.ResolveCli

/** P13B-A3b: TEST-ONLY frozen `entity-work-grouped-split/7` fixtures for the adversarial ER specs.
  *
  * Human decision D-C (b) (P13B-A3a) retired the `evaluate` and `candidate-recall` commands: both
  * refuse every call (exit 1, nothing written). A FROZEN `/7` split is evaluated only by
  * `evaluate-held-out`; the report rules of the old commands live on as LIBRARY functions
  * (`EvaluationTool.prepare` / `evaluate` over a `StratifiedSplit.VerifiedSplit`,
  * `CandidateRecallTool.report`). This kit builds, in temporary directories only:
  *   - a synthetic queue (written by the spec) in a synthetic repository root (`ErpKit.fakeRoot`);
  *   - TEST-ONLY labels on it (the module's `TestOnlySyntheticLabels` rule, reviewer "TEST-ONLY
  *     Synthetic Fixture"; never a human label) and TEST-ONLY rule-2 rows;
  *   - a dry run and a freeze through the module's TEST-ONLY entry
  *     (`V7TestFixtures.freezeFixture`), each split frozen against its OWN TEST-ONLY approval root
  *     under `java.io.tmpdir` holding a TEST-ONLY record. The human's approval record and the real
  *     labels are never read;
  *   - a `/6` history split of the same queue and labels (`freeze-split`, kept for the history
  *     commands `freeze-split` and `check-split`);
  *   - a resolver run over the queue (no labels read).
  */
object ErpV7Kit {
  import ErpKit.{captured, fakeRoot, write as kitWrite}

  val Split7: String = StratifiedSplit.Version
  val EvalTool = "er-evaluation/7"
  val RecallTool = "er-candidate-recall/7"
  // P13B-A3d: the module constant (`er-held-out-report/2` since P13B-A3c), not a literal.
  val HeldOutTool: String = HeldOutReport.Version
  val RetiredCommands: Seq[String] = Seq("evaluate", "candidate-recall")

  def read(p: Path): String = Files.readString(p, StandardCharsets.UTF_8)
  def sha(text: String): String = SourceRecords.sha256(text.getBytes(StandardCharsets.UTF_8))

  lazy val phase4: Path =
    TestSupport.root.resolve("modules/entity-resolution/src/test/resources/phase4-sample")
  lazy val worksText: String = read(phase4.resolve("selected-works.jsonl"))
  lazy val candidatesText: String = read(phase4.resolve("match-candidates.jsonl"))

  /** One TEST-ONLY fixture. `s` is the module's `/7` setup (labels, rule-2 labels, dry run, frozen
    * manifest, TEST-ONLY approval record and root); `split6` is the `/6` history split of the same
    * queue and labels; `runOpt` the resolver run.
    */
  final case class Fx(
      root: Path,
      queue: Path,
      queueText: String,
      entries: Vector[QueueEntry],
      s: V7TestFixtures.Setup,
      split6: Path,
      runOpt: Option[Path]
  ) {
    def run: Path = runOpt.getOrElse(sys.error("this fixture has no resolver run"))
    def labels: Path = s.labels
    def frozen: Path = s.frozen
    lazy val labelsText: String = read(s.labels)

    /** The frozen split verified in full (the only input `EvaluationTool.prepare` accepts). */
    lazy val verified: StratifiedSplit.VerifiedSplit = V7TestFixtures.verifiedOf(s)
    lazy val manifest: ujson.Value = ujson.read(read(s.frozen))
    lazy val labelsBinding: String = V7TestFixtures.labelsBinding(s)
    lazy val splitBinding: String = V7TestFixtures.splitBinding(s)
  }

  /** Builds a fixture over `queueText` (see the object comment). */
  def build(prefix: String, queueText: String, withRun: Boolean = true): Fx = {
    val root = fakeRoot(prefix)
    val queue = kitWrite(root, "q/queue.jsonl", queueText)
    val entries = QueueIO.read(queueText).fold(e => sys.error(e.mkString("; ")), identity)
    val rows = V7TestFixtures.rowsOf(TestOnlySyntheticLabels.csv(entries))
    val (frozen, out) =
      captured(Try(V7TestFixtures.freezeFixture(s"erp-adv-$prefix-v7-", rows, queue)))
    val s = frozen.fold(e => sys.error(s"TEST-ONLY /7 fixture failed: $e\n$out"), identity)
    val split6 = root.resolve("q/TEST-ONLY-split-v6.json")
    val (c6, o6) = captured(
      TestSupport.cli(
        Vector(
          "freeze-split",
          "--queue",
          queue.toString,
          "--labels",
          s.labels.toString,
          "--out",
          split6.toString
        )
      )
    )
    require(c6 == 0, s"/6 history freeze failed: $o6")
    val run = Option.when(withRun) {
      val runOut = root.resolve("run-out")
      val (rc, ro) = captured(
        ResolveCli.exec(
          Array(
            "--repo-root",
            root.toString,
            "--queue",
            "q/queue.jsonl",
            "--out-dir",
            runOut.toString
          )
        )
      )
      require(rc == 0, s"resolve failed: $ro")
      Using.resource(Files.list(runOut))(
        _.iterator.asScala.filter(_.getFileName.toString.startsWith("run-")).next()
      )
    }
    Fx(root, queue, queueText, entries, s, split6, run)
  }

  // ---- commands -------------------------------------------------------------------------------

  /** The `/7` commands through the module's TEST-ONLY entry (approval root of `fx`), command first.
    */
  def v7(fx: Fx, args: Vector[String]): (Int, String) =
    captured(V7TestFixtures.v7(args, fx.s.approvalRoot))

  /** The full `evaluate-held-out` command line of `fx` with `run` and `out` (command first). */
  def ehoArgs(fx: Fx, run: Path, out: Path, extra: (String, String)*): Vector[String] =
    V7TestFixtures.heldOutArgs(fx.s, run, out, extra*)

  /** `evaluate-held-out` on `fx` (TEST-ONLY entry); exit code and everything printed. */
  def eho(fx: Fx, run: Path, out: Path, extra: (String, String)*): (Int, String) =
    v7(fx, ehoArgs(fx, run, out, extra*))

  /** A retired command through the module's TEST-ONLY dispatcher (`TestSupport.cli`). */
  def retired(cmd: String, args: Vector[String]): (Int, String) =
    captured(TestSupport.cli(cmd +: args))

  /** A retired command through the PRODUCTION dispatcher (`ReviewCli.exec`). */
  def retiredProd(cmd: String, args: Vector[String]): (Int, String) =
    captured(ReviewCli.exec(cmd +: args))

  // ---- library --------------------------------------------------------------------------------

  /** `EvaluationTool.prepare` over the verified split of `fx` with the run `run`. */
  def prepare(
      fx: Fx,
      run: Path,
      batch: Option[String] = None,
      labelsText: Option[String] = None
  ): Either[String, EvaluationTool.Inputs] =
    EvaluationTool.prepare(
      fx.queueText,
      labelsText.getOrElse(fx.labelsText),
      fx.verified,
      V7TestFixtures.runFilesOf(run),
      Instant.now(),
      TestSupport.AllowTestOnly,
      batch
    )

  /** The library evaluation (`prepare` then `evaluate`). */
  def lib(
      fx: Fx,
      run: Path,
      batch: Option[String] = None,
      labelsText: Option[String] = None
  ): Either[String, EvaluationTool.Output] =
    prepare(fx, run, batch, labelsText).map(EvaluationTool.evaluate)

  /** The report text of a library output (ordinary or INVALID name). */
  def reportText(o: EvaluationTool.Output): String =
    o.files.getOrElse(EvaluationTool.ReportFile, o.files(EvaluationTool.InvalidReportFile))

  /** The predictions text of a library output (ordinary or INVALID name). */
  def predictionsText(o: EvaluationTool.Output): String =
    o.files.getOrElse(
      EvaluationTool.PredictionsFile,
      o.files(EvaluationTool.InvalidPredictionsFile)
    )

  /** The candidate-recall LIBRARY report of `fx` (phase4 sample works and candidates). */
  def recall(fx: Fx, runManifestText: Option[String]): Either[String, (ujson.Obj, Vector[String])] =
    EvaluationTool
      .prepareLabelsOnly(
        fx.queueText,
        fx.labelsText,
        fx.verified,
        Instant.now(),
        TestSupport.AllowTestOnly
      )
      .flatMap { in =>
        val prov = CandidateRecallTool.provenance(
          Map(
            "--queue" -> fx.queue.toString,
            "--labels" -> fx.labels.toString,
            "--split-manifest" -> fx.frozen.toString,
            "--works" -> phase4.resolve("selected-works.jsonl").toString,
            "--match-candidates" -> phase4.resolve("match-candidates.jsonl").toString
          ),
          fx.queueText,
          fx.labelsText,
          read(fx.frozen),
          worksText,
          candidatesText,
          None,
          runManifestText
        )
        CandidateRecallTool.report(
          in,
          fx.queueText,
          worksText,
          candidatesText,
          None,
          runManifestText,
          prov
        )
      }

  // ---- independent views of the inputs ----------------------------------------------------------

  /** pairIds of one partition, read from the frozen manifest file (not from any report). */
  def idsIn(fx: Fx, sp: Split): Set[String] = V7TestFixtures.idsIn(fx.s, sp)

  /** pairIds of one partition whose recorded label is decisive (MATCH or NON_MATCH). */
  def decisiveIdsIn(fx: Fx, sp: Split): Set[String] =
    fx.manifest("assignments")
      .arr
      .filter(a => a("split").str == sp.toString && a("label").str != "UNSURE")
      .map(_("pairId").str)
      .toSet

  /** pairIds that have EXACTLY one decision in `run`, read here from the decision files on disk
    * (every `decisions/**/decisions.jsonl`, `provenance.sourceRecordId`), independent of
    * `EvaluationTool`.
    */
  def uniquelyDecided(run: Path): Set[String] =
    decisionCounts(run).collect { case (k, n) if n == 1 => k }.toSet

  /** pairIds with MORE than one decision in `run` (the `multipleDecisions` ambiguous join of
    * `er-held-out-report/2`), read from the decision files on disk like [[uniquelyDecided]].
    */
  def multiplyDecided(run: Path): Set[String] =
    decisionCounts(run).collect { case (k, n) if n > 1 => k }.toSet

  /** The number of decisions per pairId in `run` (`provenance.sourceRecordId` of every
    * `decisions/**/decisions.jsonl` line), independent of `EvaluationTool` and `HeldOutReport`.
    */
  def decisionCounts(run: Path): Map[String, Int] =
    Using.resource(Files.walk(run)) { st =>
      st.iterator.asScala
        .filter(Files.isRegularFile(_))
        .filter { p =>
          val rel = run.relativize(p).toString.replace('\\', '/')
          rel.startsWith("decisions/") && rel.endsWith("/decisions.jsonl")
        }
        .toVector
        .flatMap(p => read(p).linesIterator.filter(_.trim.nonEmpty))
        .map(l => ujson.read(l)("provenance")("sourceRecordId").str)
        .groupBy(identity)
        .map((k, v) => k -> v.size)
    }

  /** The ids of `ids` that occur in `text` as a JSON string. */
  def idsInText(ids: Set[String], text: String): Set[String] =
    ids.filter(id => text.contains(ujson.write(ujson.Str(id))))

  // ---- files ----------------------------------------------------------------------------------

  /** Every regular file under `dir` (relative path to text); empty when `dir` is missing. */
  def snapshot(dir: Path): Map[String, String] =
    if (!Files.exists(dir)) Map.empty
    else
      Using.resource(Files.walk(dir))(
        _.iterator.asScala
          .filter(Files.isRegularFile(_))
          .map(p => dir.relativize(p).toString -> read(p))
          .toMap
      )

  def copyDir(from: Path, to: Path): Unit = V7TestFixtures.copyDir(from, to)
}

/** Assertions shared by the migrated adversarial ER specs. */
trait ErpV7Asserts { self: munit.FunSuite =>
  import ErpV7Kit.*

  /** A retired command (D-C (b)): exit 1, the retirement message naming `evaluate-held-out`, and
    * nothing at `out`.
    */
  def assertRetired(cmd: String, r: (Int, String), out: Option[Path] = None): Unit = {
    val (code, text) = r
    assertEquals(code, 1, s"$cmd: $text")
    assert(text.contains(s"$cmd: REFUSED: $cmd is retired"), s"$cmd: $text")
    assert(text.contains("evaluate-held-out"), s"$cmd: $text")
    out.foreach(o => assert(!Files.exists(o), s"retired $cmd wrote $o: $text"))
  }

  /** Whole-text partition check WITH its positive control (review round 3 finding 1): no
    * CALIBRATION pairId of the frozen manifest occurs in `text` as a JSON string, AND the same
    * search finds at least one HELD_OUT pairId, so the absence check is shown to be able to see a
    * pair id in this text.
    */
  def assertHeldOutOnlyText(fx: Fx, text: String, where: String): Unit = {
    val cal = idsIn(fx, Split.CALIBRATION)
    val held = idsIn(fx, Split.HELD_OUT)
    assert(cal.nonEmpty, "fixture: the split has no CALIBRATION pair, nothing proven")
    assert(held.nonEmpty, "fixture: the split has no HELD_OUT pair, nothing proven")
    assertEquals(idsInText(cal, text), Set.empty[String], s"$where lists CALIBRATION pairs")
    assert(
      idsInText(held, text).nonEmpty,
      s"positive control: the same search finds no HELD_OUT pair id in $where, so its absence check would prove nothing"
    )
  }

  /** The `withheld` marker the library writes in place of a CALIBRATION-derived section. */
  def assertWithheld(v: ujson.Value, where: String): Unit = {
    val marks = Set("status", "invalidReasons")
    assertEquals(v("withheld").bool, true, where)
    assertEquals(v("splitVersion").str, Split7, where)
    assert(v("note").str.contains("HISTORY"), s"$where note: ${v("note")}")
    assertEquals(v.obj.keySet.toSet -- marks, Set("withheld", "splitVersion", "note"), where)
  }
}
