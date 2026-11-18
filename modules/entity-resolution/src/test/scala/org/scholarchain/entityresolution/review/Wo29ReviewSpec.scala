package org.scholarchain.entityresolution.review

import java.nio.file.Files

import scala.jdk.CollectionConverters.*

// P5-WO-29 review round 11 repairs: F5 (batch manifest without queueSha256), F8 (evaluate writes are
// all-or-nothing).
class Wo29ReviewSpec extends munit.FunSuite {
  // P13B-A3a: the first test of a JVM builds the shared TEST-ONLY /7 fixtures (dry runs, freezes
  // and a resolver run), which can take longer than the 30 s default
  override val munitTimeout = scala.concurrent.duration.Duration(300, "s")

  test("P5-WO-29 F5: a batch manifest without queueSha256 is refused for any queue") {
    val noQueue = BatchBinding.Batch("sha256:b", None, Set("p1"))
    val problems = BatchBinding.problems(noQueue, Some("sha256:s"), "sha256:q")
    assert(problems.exists(_.contains("no queueSha256")), problems.toString)
    // a batch that names the evaluated queue, and is the batch the split recorded, is still
    // accepted (P13B-A3c: the recorded sha256 is now compared too, so the fixture records "b")
    val bound = BatchBinding.Batch("sha256:b", Some("sha256:q"), Set("p1"))
    assertEquals(BatchBinding.problems(bound, Some("sha256:b"), "sha256:q"), Vector.empty[String])
  }

  // P13B-A3a: the retired evaluate wrote through EvaluateCli.write, which is gone; evaluate-held-out
  // writes its report files through the same all-or-nothing helper, AtomicFiles.writeAll
  test("P5-WO-29 F8: a failed report write rolls back every file (all-or-nothing)") {
    val dir = Files.createTempDirectory("er-eval-8")
    Files.writeString(dir.resolve("a.json"), "old")
    val r = scala.util.Try(
      AtomicFiles.writeAll(
        dir,
        Map("a.json" -> "new", "b.json" -> "x"),
        n => if (n == "b.json") throw new java.io.IOException("injected failure")
      )
    )
    assert(r.isFailure, r.toString)
    assertEquals(Files.readString(dir.resolve("a.json")), "old")
    assert(!Files.exists(dir.resolve("b.json")))
    val names = Files.list(dir).iterator().asScala.map(_.getFileName.toString).toSet
    assertEquals(names, Set("a.json"))
  }

  private lazy val queuePath = TestSupport.root.resolve(
    "modules/entity-resolution/review-queue/review-queue.jsonl"
  )

  test(
    "P5-WO-29 round 12 item 4: a pair with an empty groupKeys list is refused, not keyed by pairId"
  ) {
    val first = Files.readString(queuePath).linesIterator.next()
    val obj = ujson.read(first)
    obj("groupKeys") = ujson.Arr()
    val r = QueueIO.read(ujson.write(obj) + "\n")
    assert(r.isLeft, r.toString)
    assert(r.swap.toOption.get.mkString("\n").contains("must not be empty"), r.toString)
  }

  test("P5-WO-29 round 12 item 5: freeze-split refuses a batch manifest without queueSha256") {
    val queue = QueueIO.read(Files.readString(queuePath)).toOption.get
    val dir = Files.createTempDirectory("er-wo29-5")
    val labels = dir.resolve("TEST-ONLY-labels.csv")
    Files.writeString(labels, TestOnlySyntheticLabels.csv(queue))
    val batch = dir.resolve("batch.json")
    Files.writeString(batch, """{"pairs":[{"pairId":"p1"}]}""")
    val out = dir.resolve("split.json")
    def args(b: String) = Vector(
      "freeze-split",
      "--queue",
      queuePath.toString,
      "--labels",
      labels.toString,
      "--out",
      out.toString,
      "--batch-manifest",
      b
    )
    assertEquals(TestSupport.cli(args(batch.toString)), 2)
    assert(!Files.exists(out))
    // the same batch with the evaluated queue's hash is accepted (the shared rule, both branches)
    val qsha =
      SourceRecords.sha256(Files.readAllBytes(queuePath)) // bare hex, as freeze-batch writes it
    Files.writeString(batch, s"""{"queueSha256":"$qsha","pairs":[{"pairId":"p1"}]}""")
    assertEquals(TestSupport.cli(args(batch.toString)), 0)
    assert(Files.exists(out))
  }

  test("P5-WO-29 round 12 item 5: the F4 guard counts a notes-only label cell as begun labelling") {
    val dir = Files.createTempDirectory("er-wo29-5g")
    val header = "pairId,label,reviewer,reviewedAt,adjudicationStatus,notes\n"
    Files.writeString(dir.resolve("labels-notes.csv"), header + "p1,,,,,hard\n")
    assertEquals(QueueGuard.filledLabelFiles(dir), Vector("labels-notes.csv"))
    Files.delete(dir.resolve("labels-notes.csv"))
    Files.writeString(dir.resolve("labels-blank.csv"), header + "p1,,,,,\n")
    assertEquals(QueueGuard.filledLabelFiles(dir), Vector.empty[String])
  }

  test(
    "P5-WO-29 round 12 item 6: a failed restore neither masks the original exception nor skips files"
  ) {
    val dir = Files.createTempDirectory("er-wo29-6")
    Files.writeString(dir.resolve("a.txt"), "old-a")
    Files.writeString(dir.resolve("b.txt"), "old-b")
    val thrown = intercept[java.io.IOException] {
      AtomicFiles.writeAll(
        dir,
        Map("a.txt" -> "new-a", "b.txt" -> "new-b", "c.txt" -> "new-c"),
        n => {
          if (n == "b.txt") {
            // a.txt has moved; make its restore fail by replacing it with a non-empty directory
            Files.delete(dir.resolve("a.txt"))
            Files.createDirectories(dir.resolve("a.txt").resolve("x"))
          }
          if (n == "c.txt") throw new java.io.IOException("injected")
        }
      )
    }
    assertEquals(thrown.getMessage, "injected")
    assert(thrown.getSuppressed.nonEmpty, "the failed restore must be attached, not lost")
    assertEquals(Files.readString(dir.resolve("b.txt")), "old-b")
  }

  test(
    "P5-WO-29 round 16 F9: a deeply nested line is refused cleanly by the Crossref and OpenAlex loaders"
  ) {
    val dir = Files.createTempDirectory("er-wo29-9")
    val deep = ("[" * 5000) + ("]" * 5000)
    val crossref = dir.resolve("crossref.jsonl")
    Files.writeString(crossref, deep + "\n")
    val openalex = dir.resolve("openalex.jsonl")
    Files.writeString(openalex, "{\"id\":" + deep + "}\n")
    val c = SourceRecords.loadCrossref(crossref, "crossref.jsonl")
    val o = SourceRecords.loadOpenAlexWorks(openalex, "openalex.jsonl")
    assert(c.isRight, c.toString)
    assert(o.isRight, o.toString)
    assertEquals(c.toOption.get.works.size, 0)
    assertEquals(o.toOption.get.works.size, 0)
  }

  test("round 17 N5: a refused line is counted with its reason (NOT_JSON) as well as unusable") {
    val dir = Files.createTempDirectory("er-wo29-n5")
    val deep = ("[" * 5000) + ("]" * 5000)
    val crossref = dir.resolve("crossref-n5.jsonl")
    Files.writeString(crossref, deep + "\n")
    val openalex = dir.resolve("openalex-n5.jsonl")
    Files.writeString(openalex, "{\"id\":" + deep + "}\n")
    val c = SourceRecords.loadCrossref(crossref, "crossref-n5.jsonl").toOption.get
    val o = SourceRecords.loadOpenAlexWorks(openalex, "openalex-n5.jsonl").toOption.get
    assertEquals(c.counters.get("CROSSREF_LINE_REFUSED.NOT_JSON"), Some(1L))
    assertEquals(c.counters.get("CROSSREF_LINE_UNUSABLE"), Some(1L))
    assertEquals(o.counters.get("OPENALEX_LINE_REFUSED.NOT_JSON"), Some(1L))
    assertEquals(o.counters.get("OPENALEX_LINE_UNUSABLE"), Some(1L))
  }

  test(
    "round 16 C-1: the review-queue guard refuses case variants, a symlink into review-queue, and a dangling one"
  ) {
    import java.nio.file.{Paths, Files => F}
    assert(EvaluateCli.insideReviewQueue(Paths.get("modules/entity-resolution/Review-Queue")))
    assert(EvaluateCli.insideReviewQueue(Paths.get("x/REVIEW-QUEUE/y")))
    val tmp = F.createTempDirectory("er-wo29-c1")
    val rq = F.createDirectories(tmp.resolve("review-queue"))
    val link = tmp.resolve("link")
    F.createSymbolicLink(link, rq)
    assert(EvaluateCli.insideReviewQueue(link.resolve("out")), link.toString)
    val dangling = tmp.resolve("dangling")
    F.createSymbolicLink(dangling, rq.resolve("missing"))
    assert(EvaluateCli.insideReviewQueue(dangling.resolve("out")), dangling.toString)
    // negative control: an ordinary directory is not refused
    assert(!EvaluateCli.insideReviewQueue(tmp.resolve("other").resolve("out")))
  }

  test(
    "round 16 C-5: the bytes entry point parses exactly the records the path entry point reads"
  ) {
    val f = TestSupport.root.resolve("datasets/samples/expansion/crossref-works-expansion.jsonl")
    val bytes = Files.readAllBytes(f)
    val fromPath = SourceRecords
      .loadCrossref(f, "datasets/samples/expansion/crossref-works-expansion.jsonl")
      .toOption
      .get
    val fromBytes = SourceRecords.loadCrossrefBytes(
      bytes,
      "datasets/samples/expansion/crossref-works-expansion.jsonl"
    )
    assertEquals(fromBytes.works, fromPath.works)
    assertEquals(fromBytes.counters, fromPath.counters)
  }

  test(
    "round 16 C-2: an opt-in expansion run records its output directory in the expansion block"
  ) {
    val out = Files.createTempDirectory("er-wo29-c2").resolve("expansion-out")
    assertEquals(
      TestSupport.cli(Vector("queue", QueueBuilder.ExpansionOptIn, "--out-dir", out.toString)),
      0
    )
    val m = ujson.read(Files.readString(out.resolve("review-queue-manifest.json")))
    // round 22 F-1: the resolved real path (on macOS /var is /private/var)
    assertEquals(m("expansion")("outputDir").str, out.toRealPath().toString)
  }

  test(
    "round 19 F-1/F-2: the queue command refuses a case variant and a symlink to review-queue, default and opt-in, and writes nothing"
  ) {
    import java.nio.file.{Files => F}
    val repo = F.createTempDirectory("er-wo29-f1").resolve("repo")
    val frozen = F.createDirectories(repo.resolve("modules/entity-resolution/review-queue"))
    val frozenFile = frozen.resolve("review-queue.jsonl")
    F.writeString(frozenFile, "frozen\n")
    val link = repo.resolve("link")
    F.createSymbolicLink(link, frozen)
    val variants = Seq(repo.resolve("modules/entity-resolution/Review-Queue"), link)
    for (v <- variants; opt <- Seq(Vector.empty[String], Vector(QueueBuilder.ExpansionOptIn))) {
      val args = Vector(
        "queue",
        "--repo-root",
        repo.toString,
        "--out-dir",
        v.toString,
        "--force-regenerate"
      ) ++ opt
      val (code, err) = captureErr(ReviewCli.exec(args))
      assertEquals(code, 2, args.toString)
      // round 20 N-7: the refusal message is asserted, not only the exit code
      assert(err.contains("refuses an explicit --out-dir inside a review-queue directory"), err)
      assertEquals(F.readString(frozenFile), "frozen\n", args.toString)
    }
  }

  test(
    "round 19 F-5: a directory under an ancestor named review-queue is not refused; the root's own name is compared below the root"
  ) {
    import java.nio.file.{Files => F}
    val base = F.createTempDirectory("er-wo29-f5").resolve("review-queue")
    val root = F.createDirectories(base.resolve("repo"))
    assert(!EvaluateCli.insideReviewQueue(root.resolve("out"), root), root.toString)
    assert(EvaluateCli.insideReviewQueue(root.resolve("review-queue").resolve("x"), root))
  }

  // round 20 NEW-1 / NEW-5: a snapshot of every regular file under a directory (relative path -> content)
  private def snapshotDir(dir: java.nio.file.Path): Map[String, String] = {
    import java.nio.file.{Files => F}
    F.walk(dir)
      .iterator
      .asScala
      .filter(F.isRegularFile(_))
      .map(p => dir.relativize(p).toString -> F.readString(p))
      .toMap
  }

  test(
    "round 20 NEW-1: an out-dir of the form link/.. through a link into review-queue/deep is refused; nothing changes"
  ) {
    import java.nio.file.{Files => F}
    val repo = F.createTempDirectory("er-wo29-new1").resolve("repo")
    val frozen = F.createDirectories(repo.resolve("modules/entity-resolution/review-queue"))
    val deep = F.createDirectories(frozen.resolve("deep"))
    F.writeString(frozen.resolve("review-queue.jsonl"), "frozen\n")
    F.writeString(deep.resolve("x.txt"), "deep\n")
    F.createSymbolicLink(repo.resolve("link"), deep)
    val before = snapshotDir(frozen)
    // the OS resolves link/.. to review-queue (the parent of the link target), not to the repository
    val out = repo.resolve("link").resolve("..")
    for (opt <- Seq(Vector.empty[String], Vector(QueueBuilder.ExpansionOptIn))) {
      val args = Vector(
        "queue",
        "--repo-root",
        repo.toString,
        "--out-dir",
        out.toString,
        "--force-regenerate"
      ) ++ opt
      assertEquals(ReviewCli.exec(args), 2, args.toString)
      assertEquals(snapshotDir(frozen), before, args.toString)
    }
  }

  test(
    "round 20 NEW-5: the default queue run over the labelled committed queue is a byte-identical no-op; the frozen listing is unchanged"
  ) {
    // P5-WO-ADOPT-RULE2: the committed queue is the adopted rule-2 queue, which is exactly what the
    // builder writes, so the default run over the labelled directory writes nothing and exits 0
    import java.nio.file.{Files => F}
    val repo = F.createTempDirectory("er-wo29-new5").resolve("repo")
    copyTree(TestSupport.root.resolve("datasets"), repo.resolve("datasets"))
    val frozen = repo.resolve("modules/entity-resolution/review-queue")
    copyTree(TestSupport.root.resolve("modules/entity-resolution/review-queue"), frozen)
    val before = snapshotDir(frozen)
    val outBuf = new java.io.ByteArrayOutputStream()
    val (code, err) = captureErr(
      scala.Console.withOut(outBuf)(ReviewCli.exec(Vector("queue", "--repo-root", repo.toString)))
    )
    assertEquals(code, 0, err)
    assert(
      outBuf.toString("UTF-8").contains("byte-identical rerun; nothing written"),
      outBuf.toString
    )
    assertEquals(snapshotDir(frozen).keySet, before.keySet)
    assertEquals(snapshotDir(frozen), before)
  }

  test(
    "round 20 NEW-5: the default queue run over a labelled queue the builder no longer reproduces is REFUSED; nothing changes"
  ) {
    // P5-WO-B1-NEGATIVES: rule version 2 ADDS 83 candidate pairs to the rule-1 queue. A labelled
    // directory that still holds the rule-1 queue (here: the frozen rule-1 bytes copied into a
    // TEMPORARY repository) would be replaced, and labels already exist (batch-labels-reviewed.csv
    // holds 200 labels). The guard refuses with exit 1 and writes nothing: a regeneration of a
    // labelled queue is a human decision and goes to a NEW output directory.
    // P5-WO-POST-ACCEPT-B (B1): in this setup BOTH refusal conditions hold (filled label cells, and
    // batch-manifest.json binds the rule-1 queue hash, not the rebuilt one). The label guard runs
    // first; the binding guard's message also contains "label" ("...only before any label exists"),
    // so the label guard is pinned by its OWN message and by the absence of the binding message.
    // The two tests after this one isolate each guard.
    val frozen = rule1LabelledCopy("er-wo29-new5-rule1")
    val before = snapshotDir(frozen)
    val (code, err) = captureErr(ReviewCli.exec(Vector("queue", "--repo-root", repoOf(frozen))))
    assertEquals(code, 1, err)
    assert(err.toLowerCase.contains("label"), err)
    assert(err.contains("labelling has begun"), err)
    assert(err.contains("--force-regenerate does not override this"), err)
    assert(!err.contains("refusing to overwrite"), err)
    assertEquals(snapshotDir(frozen).keySet, before.keySet)
    assertEquals(snapshotDir(frozen), before)
  }

  test(
    "P5-WO-POST-ACCEPT-B B1: label guard alone (no binding file) refuses the rule-1 labelled copy; nothing changes"
  ) {
    import java.nio.file.{Files => F}
    val frozen = rule1LabelledCopy("er-wo29-b1-label-only")
    // remove every binding file (every *.json except the queue's own manifest) from the
    // TEMPORARY copy, so only the label condition holds
    listDir(frozen)
      .filter(n => n.endsWith(".json") && n != "review-queue-manifest.json")
      .foreach(n => F.delete(frozen.resolve(n)))
    assertEquals(QueueGuard.bindingFiles(frozen, "0" * 64), Vector.empty)
    assert(QueueGuard.filledLabelFiles(frozen).nonEmpty)
    val before = snapshotDir(frozen)
    val (code, err) = captureErr(ReviewCli.exec(Vector("queue", "--repo-root", repoOf(frozen))))
    assertEquals(code, 1, err)
    assert(err.contains("labelling has begun"), err)
    assert(!err.contains("refusing to overwrite"), err)
    assertEquals(snapshotDir(frozen).keySet, before.keySet)
    assertEquals(snapshotDir(frozen), before)
  }

  test(
    "P5-WO-POST-ACCEPT-B B1: binding guard alone (no label file) refuses the rule-1 copy bound by batch-manifest.json; nothing changes"
  ) {
    import java.nio.file.{Files => F}
    val frozen = rule1LabelledCopy("er-wo29-b1-binding-only")
    // remove every label file (the *.csv names the label guard reads) from the TEMPORARY copy,
    // so only the binding condition holds
    listDir(frozen)
      .filter(n => n.toLowerCase.endsWith(".csv") && n.toLowerCase.contains("label"))
      .foreach(n => F.delete(frozen.resolve(n)))
    assertEquals(QueueGuard.filledLabelFiles(frozen), Vector.empty)
    val before = snapshotDir(frozen)
    val (code, err) = captureErr(ReviewCli.exec(Vector("queue", "--repo-root", repoOf(frozen))))
    assertEquals(code, 1, err)
    assert(err.contains("refusing to overwrite"), err)
    assert(err.contains("batch-manifest.json binds queue"), err)
    assert(!err.contains("labelling has begun"), err)
    assertEquals(snapshotDir(frozen).keySet, before.keySet)
    assertEquals(snapshotDir(frozen), before)
  }

  /** A TEMPORARY repository whose review-queue/ holds the committed directory with the frozen
    * rule-1 queue files copied over it (the labels and the batch manifest stay). Returns that
    * review-queue/.
    */
  private def rule1LabelledCopy(prefix: String): java.nio.file.Path = {
    import java.nio.file.{Files => F}
    val repo = F.createTempDirectory(prefix).resolve("repo")
    copyTree(TestSupport.root.resolve("datasets"), repo.resolve("datasets"))
    val frozen = repo.resolve("modules/entity-resolution/review-queue")
    copyTree(TestSupport.root.resolve("modules/entity-resolution/review-queue"), frozen)
    val rule1 = TestSupport.root.resolve("modules/entity-resolution/review-queue-rule1")
    Vector(
      "review-queue.jsonl",
      "review-queue-manifest.json",
      "review-queue-synthetic-excluded.jsonl",
      "review-sheet.csv",
      "labels-template.csv"
    ).foreach(n =>
      F.copy(rule1.resolve(n), frozen.resolve(n), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
    )
    frozen
  }

  private def repoOf(frozen: java.nio.file.Path): String =
    frozen.getParent.getParent.getParent.toString

  private def listDir(dir: java.nio.file.Path): Vector[String] = {
    val st = java.nio.file.Files.list(dir)
    try st.iterator.asScala.map(_.getFileName.toString).toVector.sorted
    finally st.close()
  }

  private def copyTree(from: java.nio.file.Path, to: java.nio.file.Path): Unit = {
    import java.nio.file.{Files => F}
    F.walk(from).iterator.asScala.foreach { p =>
      val target = to.resolve(from.relativize(p).toString)
      if (F.isDirectory(p)) F.createDirectories(target)
      else { F.createDirectories(target.getParent); F.copy(p, target) }
    }
  }

  private def captureErr[T](f: => T): (T, String) = {
    import java.io.{ByteArrayOutputStream, PrintStream}
    val old = System.err
    val buf = new ByteArrayOutputStream()
    System.setErr(new PrintStream(buf, true, "UTF-8"))
    try { val r = f; (r, buf.toString("UTF-8")) }
    finally System.setErr(old)
  }

  // P13B-A3a: on the /7 path (evaluate-held-out over the TEST-ONLY frozen split of
  // V7TestFixtures.setup); the retired evaluate refuses every call before it looks at --out-dir
  test(
    "round 20 N-7: evaluate-held-out refuses the link/.. form through a link into review-queue/deep; nothing changes"
  ) {
    import java.nio.file.{Files => F}
    val repo = F.createTempDirectory("er-wo29-n7").resolve("repo")
    val frozen = F.createDirectories(repo.resolve("modules/entity-resolution/review-queue"))
    val deep = F.createDirectories(frozen.resolve("deep"))
    F.writeString(frozen.resolve("review-queue.jsonl"), "frozen\n")
    F.createSymbolicLink(repo.resolve("link"), deep)
    val before = snapshotDir(frozen)
    val out = repo.resolve("link").resolve("..")
    val (code, err) =
      V7TestFixtures.heldOut(V7TestFixtures.setup, V7TestFixtures.runDir, out)
    assertEquals(code, 1, err)
    assert(err.contains("refusing to write inside a review-queue directory"), err)
    assertEquals(snapshotDir(frozen), before)
    // the retired command refuses the same call outright
    val (c2, e2) = captureErr(EvaluateCli.exec(Vector("--out-dir", out.toString)))
    assertEquals(c2, 1)
    assert(e2.contains("evaluate is retired"), e2)
    assertEquals(snapshotDir(frozen), before)
  }

  test(
    "round 20 N-1: a symbolic link loop is an unresolvable output directory: queue and evaluate-held-out exit 2, nothing written"
  ) {
    import java.nio.file.{Files => F}
    val base = F.createTempDirectory("er-wo29-n1loop")
    val repo = F.createDirectories(base.resolve("repo"))
    F.createSymbolicLink(base.resolve("a"), base.resolve("b"))
    F.createSymbolicLink(base.resolve("b"), base.resolve("a"))
    val out = base.resolve("a").resolve("x")
    val (qc, qerr) = captureErr(
      ReviewCli.exec(Vector("queue", "--repo-root", repo.toString, "--out-dir", out.toString))
    )
    assertEquals(qc, 2)
    assert(qerr.contains("cannot resolve --out-dir"), qerr)
    val (ec, eerr) = V7TestFixtures.heldOut(V7TestFixtures.setup, V7TestFixtures.runDir, out)
    assertEquals(ec, 2, eerr)
    assert(eerr.contains("cannot resolve --out-dir"), eerr)
    assert(!F.exists(base.resolve("b").resolve("x")), "nothing may be created through the loop")
  }
  test(
    "round 20 N-2: an output directory OUTSIDE the repository is compared by its full resolved path (pinned over-refusal)"
  ) {
    import java.nio.file.{Files => F}
    val base = F.createTempDirectory("er-wo29-n2")
    val rq = F.createDirectories(base.resolve("review-queue"))
    val repo = F.createDirectories(base.resolve("repo"))
    // an outside directory whose ancestor is named review-queue is refused (conservative, documented)
    assert(EvaluateCli.insideReviewQueue(rq.resolve("outside").resolve("out"), repo))
    // an ordinary outside directory is not refused
    assert(!EvaluateCli.insideReviewQueue(base.resolve("other").resolve("out"), repo))
  }

  test(
    "round 22 F-1: the expansion outputDir records the RESOLVED out-dir of a link/.. form, not a lexical normalisation"
  ) {
    import java.nio.file.{Files => F}
    val base = F.createTempDirectory("er-wo29-f1r22")
    val target = F.createDirectories(base.resolve("outside").resolve("sub"))
    F.createSymbolicLink(base.resolve("link"), target)
    // the kernel resolves link/.. to base/outside (the parent of the link target), not to base
    val out = base.resolve("link").resolve("..")
    val expected = base.resolve("outside").toRealPath().toString
    assertEquals(
      ReviewCli.exec(
        Vector(
          "queue",
          "--repo-root",
          TestSupport.root.toString,
          QueueBuilder.ExpansionOptIn,
          "--out-dir",
          out.toString
        )
      ),
      0
    )
    val m =
      ujson.read(Files.readString(base.resolve("outside").resolve("review-queue-manifest.json")))
    assertEquals(m("expansion")("outputDir").str, expected)
  }

}
