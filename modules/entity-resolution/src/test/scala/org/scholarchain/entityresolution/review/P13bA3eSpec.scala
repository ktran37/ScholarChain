package org.scholarchain.entityresolution.review

import java.io.{ByteArrayOutputStream, PrintStream}
import java.nio.file.{Files, Path, Paths}

import scala.jdk.CollectionConverters.*
import scala.util.Using

import V7TestFixtures.*

/** P13B-A3e: code-reviewer round 5b findings 1, 4 and 5. Every label file is a TEST-ONLY synthetic
  * fixture in a temporary directory; no fixture reads the human's approval record or the real
  * labels, nothing is frozen against the production root, and no metric is computed on real
  * held-out labels.
  */
class P13bA3eSpec extends munit.FunSuite {
  override val munitTimeout = scala.concurrent.duration.Duration(300, "s")

  /** Runs `f`, returning its result, stdout (Scala `println` writes to Console.out) and stderr. */
  private def withIo[T](f: => T): (T, String, String) = {
    val oldErr = System.err
    val e = new ByteArrayOutputStream()
    val o = new ByteArrayOutputStream()
    System.setErr(new PrintStream(e, true, "UTF-8"))
    try {
      val r = scala.Console.withOut(new PrintStream(o, true, "UTF-8"))(f)
      (r, o.toString("UTF-8"), e.toString("UTF-8"))
    } finally System.setErr(oldErr)
  }

  private def lines(s: String): Vector[String] = s.linesIterator.toVector

  // ---- finding 1: the code location is printed before the freeze ----------------------------------

  test(
    "finding 1: check-split-v7 of a DRY_RUN with --approval-record prints the anchor kind and code location exactly as freeze-split-v7 then prints and records them"
  ) {
    val root = Files.createTempDirectory("er-a3e-root")
    val t = Files.createDirectories(root.resolve("TEST-ONLY"))
    val queue = t.resolve("queue.jsonl")
    Files.copy(queuePath, queue)
    val labels = t.resolve("labels.csv")
    Files.writeString(labels, Csv.render(LabelFile.Header +: fileLabelRows))
    val rule2 = t.resolve("rule2.csv")
    Files.writeString(rule2, Csv.render(LabelFile.Header +: fileRule2Rows))
    val base = Vector(
      "--queue",
      queue.toString,
      "--labels",
      labels.toString,
      "--rule2-labels",
      rule2.toString
    )
    val dry = root.resolve("out/split-manifest-v7-dry-run.json")
    val (c0, _, e0) =
      withIo(v7(Vector("dry-run-split-v7") ++ base ++ Vector("--out", dry.toString), root))
    assertEquals(c0, 0, e0)
    val dryBytes = read(dry)
    val rec = root.resolve(StratifiedSplit.ApprovalRecordPath)
    Files.createDirectories(rec.getParent)
    Files.writeString(rec, approvalText(ujson.read(dryBytes)("manifestSha256").str))
    val check = Vector("check-split-v7") ++ base ++ Vector("--manifest", dry.toString)

    // control: without the record the DRY_RUN check prints its one line and no code location
    val (c1, o1, e1) = withIo(v7(check, root))
    assertEquals(c1, 0, e1)
    assertEquals(lines(o1).size, 1, o1)
    assert(
      lines(o1).head.startsWith("split verified: entity-work-grouped-split/7 status DRY_RUN;"),
      o1
    )
    assert(!o1.contains("code location"), o1)

    // with the record: the same first line, then the two values and freeze line 4 verbatim
    val (c2, o2, e2) = withIo(v7(check ++ Vector("--approval-record", rec.toString), root))
    assertEquals(c2, 0, e2)
    val l2 = lines(o2)
    assertEquals(l2.size, 3, o2)
    assertEquals(l2.head, lines(o1).head)
    val anchor = StratifiedSplit.ApprovalRoot.TestAnchor
    val loc = StratifiedSplit.ApprovalRoot.TestCodeLocation
    assert(l2(1).contains(s"freeze.repositoryRootAnchor '$anchor'"), l2(1))
    assert(l2(1).contains(s"freeze.codeLocationRelativeToRoot '$loc'"), l2(1))
    assert(l2(1).contains(s"approval record ${StratifiedSplit.ApprovalRecordPath} loaded"), l2(1))
    assert(l2(1).contains("not frozen"), l2(1))
    assertEquals(l2(2), s"code location $loc relative to the repository root (anchor: $anchor)")
    // the check wrote nothing and left the dry run as it was
    assertEquals(read(dry), dryBytes)
    assert(!Files.exists(root.resolve("out/split-manifest-v7.json")))

    // the freeze from the same root prints the same line 4 and records the same two values
    val frozen = root.resolve("out/split-manifest-v7.json")
    val (c3, o3, e3) = withIo(
      v7(
        Vector("freeze-split-v7") ++ base ++ Vector(
          "--dry-run-manifest",
          dry.toString,
          "--approval-record",
          rec.toString,
          "--out",
          frozen.toString
        ),
        root
      )
    )
    assertEquals(c3, 0, e3)
    assertEquals(lines(o3)(3), l2(2))
    val f = ujson.read(read(frozen))("freeze")
    assertEquals(f("repositoryRootAnchor").str, anchor)
    assertEquals(f("codeLocationRelativeToRoot").str, loc)

    // a FROZEN check keeps its one line (the values are inside it)
    val (c4, o4, e4) = withIo(
      v7(
        Vector("check-split-v7") ++ base ++ Vector(
          "--manifest",
          frozen.toString,
          "--approval-record",
          rec.toString
        ),
        root
      )
    )
    assertEquals(c4, 0, e4)
    assertEquals(lines(o4).size, 1, o4)
    assert(lines(o4).head.contains(s"frozen with code location $loc"), o4)
    // no line names the temporary root
    val forms =
      Set(root.toString, root.toAbsolutePath.normalize.toString, root.toRealPath().toString)
    for (text <- Seq(o2, o3, o4); p <- forms) assert(!text.contains(p), s"$p in:\n$text")
  }

  // ---- finding 4: an empty --out-dir --------------------------------------------------------------

  test(
    "finding 4: evaluate-held-out --out-dir \"\" is refused (exit 2) by name, before the run directory is read; nothing is written into the working directory"
  ) {
    val s = setup
    val cwd = Paths.get("").toAbsolutePath
    def listing: Set[String] =
      Using.resource(Files.list(cwd))(_.iterator.asScala.map(_.getFileName.toString).toSet)
    val before = listing
    // a missing run directory: the empty --out-dir is named first (before the fix the command went
    // on and stopped at the run directory)
    val missingRun = s.dir.resolve("a3e-no-such-run")
    val (c1, _, e1) = withIo(v7(heldOutArgs(s, missingRun, Paths.get("")), s.approvalRoot))
    assertEquals(c1, 2, e1)
    assert(e1.contains("--out-dir is empty"), e1)
    // a real run directory: still refused, and nothing appears in the working directory
    val (c2, _, e2) = withIo(v7(heldOutArgs(s, runDir, Paths.get("")), s.approvalRoot))
    assertEquals(c2, 2, e2)
    assert(e2.contains("--out-dir is empty"), e2)
    assert(!Files.exists(cwd.resolve(SplitV7Cli.ReportFile)))
    assert(!Files.exists(cwd.resolve(SplitV7Cli.ReportMarkdown)))
    assertEquals(listing, before)
    // control: a named --out-dir succeeds
    val out = s.dir.resolve("a3e-out-dir-control")
    val (c3, _, e3) = withIo(v7(heldOutArgs(s, runDir, out), s.approvalRoot))
    assertEquals(c3, 0, e3)
    assert(Files.isRegularFile(out.resolve(SplitV7Cli.ReportFile)))
  }

  // ---- finding 5: the exit code of a missing flag and of a missing record file --------------------

  test(
    "finding 5: a missing or valueless --approval-record FLAG is exit 2; a missing record FILE, or a FROZEN check without the flag, is exit 1"
  ) {
    val s = setup
    val out = s.dir.resolve("a3e-frozen-again.json")
    val freeze = Vector("freeze-split-v7") ++ args(
      s,
      "--dry-run-manifest" -> s.dryRun.toString,
      "--out" -> out.toString
    )
    // the flag is missing: usage, exit 2
    val (c1, _, e1) = withIo(v7(freeze, s.approvalRoot))
    assertEquals(c1, 2, e1)
    assert(e1.contains("missing --approval-record"), e1)
    // the flag has no value: usage, exit 2
    val (c2, _, e2) = withIo(v7(freeze :+ "--approval-record", s.approvalRoot))
    assertEquals(c2, 2, e2)
    assert(e2.contains("usage error"), e2)
    // the flag names a record file that does not exist: refusal, exit 1
    val (r3, p3) = approvalRoot(approvalText("ab" * 32))
    Files.delete(p3)
    val (c3, _, e3) = withIo(v7(freeze ++ Vector("--approval-record", p3.toString), r3))
    assertEquals(c3, 1, e3)
    assert(e3.contains("does not exist"), e3)
    assert(!Files.exists(out))
    // check-split-v7 takes the flag as optional; a FROZEN manifest without it is a refusal, exit 1
    val (c4, _, e4) =
      withIo(v7(Vector("check-split-v7") ++ args(s, "--manifest" -> s.frozen.toString)))
    assertEquals(c4, 1, e4)
    assert(e4.contains("a FROZEN manifest is verified only with its human approval record"), e4)
  }
}
