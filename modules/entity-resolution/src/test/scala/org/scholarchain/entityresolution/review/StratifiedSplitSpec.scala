package org.scholarchain.entityresolution.review

import java.nio.file.Files

import V7TestFixtures.*

/** P13B-A1 D1: the stratified split /7 on an invented, TEST-ONLY in-memory queue. No real label is
  * read and no metric is computed.
  */
class StratifiedSplitSpec extends munit.FunSuite {
  // P13B-A3a: the first test of a JVM builds the shared TEST-ONLY /7 fixtures (dry runs, freezes
  // and a resolver run), which can take longer than the 30 s default
  override val munitTimeout = scala.concurrent.duration.Duration(300, "s")

  test("targets: round half up of 40 %, the work order table (159, 14, 59, 28, 23 -> 114)") {
    val table = Vector(159 -> 64, 14 -> 6, 59 -> 24, 28 -> 11, 23 -> 9)
    table.foreach((n, t) => assertEquals(StratifiedSplit.target(n), t, s"n = $n"))
    assertEquals(table.map(x => StratifiedSplit.target(x._1)).sum, 114)
    assertEquals(
      Vector(0, 1, 2, 3, 4, 5).map(StratifiedSplit.target),
      Vector(0, 0, 1, 1, 2, 2) // 0.4 -> 0, 0.8 -> 1, 1.2 -> 1, 1.6 -> 2, 2.0 -> 2
    )
  }

  test("strata: task x label x source; a rule-2 MATCH joins its task's MATCH stratum") {
    import StratifiedSplit.*
    assertEquals(
      stratumOf(Task.WORK_RESOLUTION, LabelValue.MATCH, SourceRule2),
      stratumOf(Task.WORK_RESOLUTION, LabelValue.MATCH, Source200)
    )
    assertNotEquals(
      stratumOf(Task.RESEARCHER_IDENTITY, LabelValue.NON_MATCH, SourceRule2),
      stratumOf(Task.RESEARCHER_IDENTITY, LabelValue.NON_MATCH, Source200)
    )
    val src = V7TestFixtures.labelled.map(p => p.pairId -> p.source).toMap
    assertEquals(src("pair-0004"), SourceRule2)
    assertEquals(src("pair-0003"), Source200)
    assertEquals(
      V7TestFixtures.labelled.find(_.pairId == "pair-0105").get.stratum,
      "WORK_RESOLUTION|MATCH|all-sources"
    )
  }

  test("the source must come from the recorded rule-2 file: unknown or differing rows refuse") {
    val extra = label(entry(999, Task.RESEARCHER_IDENTITY, Vector("name:z")), LabelValue.NON_MATCH)
    assert(StratifiedSplit.labelled(labels, queue, rule2 :+ extra).isLeft)
    val flipped =
      rule2.map(l => if (l.pairId == "pair-0004") l.copy(value = LabelValue.MATCH) else l)
    val e = StratifiedSplit.labelled(labels, queue, flipped)
    assert(e.left.exists(_.contains("different label")), e.toString)
    val unsure = labels.map(_.copy(value = LabelValue.UNSURE))
    assert(StratifiedSplit.labelled(unsure, queue, Vector.empty).isLeft)
  }

  test("every stratum meets its target exactly; whole components stay whole; no refused leak") {
    val as = plan.assignments
    labelled.groupBy(_.stratum).foreach { (s, ps) =>
      val held = ps.count(p => plan.split(p.pairId) == Split.HELD_OUT)
      assertEquals(held, StratifiedSplit.target(ps.size), s)
    }
    val divided = plan.dividedComponent.get
    assertEquals(divided, StratifiedSplit.dividedComponentOf(labelled).get)
    assertEquals(labelled.count(_.componentKey == divided), 66)
    as.filterNot(_.componentKey == divided).groupBy(_.componentKey).foreach { (k, xs) =>
      assertEquals(xs.map(_.split).distinct.size, 1, k)
    }
    assertEquals(StratifiedSplit.leakage(as, queue, plan.dividedComponent), Vector.empty[String])
    // every shared key belongs to the divided component
    val dividedKeys = as.filter(_.componentKey == divided).flatMap(_.groupKeys).toSet
    assert(StratifiedSplit.sharedKeys(as).forall(s => dividedKeys.contains(s.key)))
  }

  test("leak-free subset: HELD_OUT pairs none of whose keys is on a CALIBRATION pair") {
    val as = plan.assignments
    val calKeys = as.filter(_.split == Split.CALIBRATION).flatMap(_.groupKeys).toSet
    val expected = as
      .filter(a => a.split == Split.HELD_OUT && a.groupKeys.forall(k => !calKeys.contains(k)))
      .map(_.pairId)
      .toSet
    assertEquals(StratifiedSplit.leakFree(as), expected)
    assertEquals(
      dryRun("leakFree")("pairIds").arr.map(_.str).toSet,
      expected
    )
    assertEquals(
      dryRun("assignments").arr.filter(_("leakFree").bool).map(_("pairId").str).toSet,
      expected
    )
  }

  test("deterministic: the same inputs and seed give byte-identical manifests") {
    val again = StratifiedSplit.withHash(
      StratifiedSplit.dryRunBody(StratifiedSplit.assign(labelled), Inputs, rule2.size)
    )
    assertEquals(StratifiedSplit.render(again), StratifiedSplit.render(dryRun))
    // label order in the input does not matter
    val shuffled =
      StratifiedSplit.labelled(labels.reverse, queue.reverse, rule2.reverse).toOption.get
    assertEquals(StratifiedSplit.assign(shuffled).split, plan.split)
  }

  test("the annealing never ends worse than its greedy start (shared keys)") {
    val greedyOnly = StratifiedSplit.assign(labelled, steps = 0)
    assert(
      StratifiedSplit.sharedKeys(plan.assignments).size <=
        StratifiedSplit.sharedKeys(greedyOnly.assignments).size
    )
    val r = plan.restarts.find(_.restart == plan.bestRestart).get
    assertEquals(r.sharedKeys, StratifiedSplit.sharedKeys(plan.assignments).size)
    assertEquals(plan.restarts.size, StratifiedSplit.Restarts)
  }

  test("manifest: status DRY_RUN, seed, rounding rule, algorithm, inputs and per-stratum rows") {
    assertEquals(dryRun("status").str, "DRY_RUN")
    assertEquals(dryRun("splitVersion").str, "entity-work-grouped-split/7")
    assertEquals(dryRun("seed").str, "scholarchain-er-split-seed/v2")
    assertEquals(dryRun("algorithm").str, StratifiedSplit.Algorithm)
    assert(dryRun("roundingRule").str.contains("(80n + 100) / 200"))
    assertEquals(dryRun("inputs")("rule2Labels")("sha256").str, "r" * 64)
    dryRun("strata").arr.foreach { s =>
      assertEquals(s("difference").num, s("achieved").num - s("target").num)
      assert(s("withinTolerance").bool)
    }
    val shared = dryRun("sharedGroupKeys").arr
    assertEquals(dryRun("sharedGroupKeyCount").num.toInt, shared.size)
    shared.foreach { s =>
      assert(Set("entity", "work").contains(s("kind").str))
      assert(s("calibrationPairs").num > 0 && s("heldOutPairs").num > 0)
    }
    assert(StratifiedSplit.hashIntact(dryRun))
    assert(!StratifiedSplit.dryRunReport(dryRun).toLowerCase.contains("precision"))
  }

  test("report tables: every row has as many cells as its header (stratum ids hold '|')") {
    def cells(line: String) = line.replace("\\|", "").count(_ == '|')
    val tables = StratifiedSplit
      .dryRunReport(dryRun)
      .linesIterator
      .toVector
      .foldLeft(Vector.empty[Vector[String]]) { (acc, l) =>
        if (!l.startsWith("|")) acc :+ Vector.empty
        else if (acc.isEmpty) Vector(Vector(l))
        else acc.init :+ (acc.last :+ l)
      }
      .filter(_.nonEmpty)
    assert(tables.size >= 5, tables.size.toString)
    tables.foreach { t =>
      t.foreach(row => assertEquals(cells(row), cells(t.head), row))
    }
  }

  // ---- leakage refusals ----------------------------------------------------------------------

  private def moved(id: String) = plan.assignments.map(a =>
    if (a.pairId == id)
      a.copy(split = if (a.split == Split.HELD_OUT) Split.CALIBRATION else Split.HELD_OUT)
    else a
  )

  test("leakage: a whole component in both splits is refused, with its keys") {
    val probs = StratifiedSplit.leakage(moved("pair-0200"), queue, plan.dividedComponent)
    assert(probs.exists(_.contains("not the divided component")), probs.mkString("\n"))
    assert(probs.exists(_.contains("outside the divided component")), probs.mkString("\n"))
  }

  test("leakage: a pair assigned twice and a swapped-orientation duplicate are refused") {
    val as = plan.assignments
    val twice = StratifiedSplit.leakage(as :+ as.head, queue, plan.dividedComponent)
    assert(twice.exists(_.contains("assigned more than once")), twice.mkString("\n"))
    // two pairs of the divided component with the same sides in swapped orientation
    val a = queue.find(_.pairId == "pair-0000").get
    val dup = a.copy(pairId = "pair-9999", refA = a.refB, refB = a.refA)
    val q2 = queue :+ dup
    val other = if (plan.split("pair-0000") == Split.HELD_OUT) Split.CALIBRATION else Split.HELD_OUT
    val as2 = as :+ Assignment(
      "pair-9999",
      dup.task,
      other,
      as.head.componentKey,
      dup.groupKeys,
      LabelValue.MATCH
    )
    val probs = StratifiedSplit.leakage(as2, q2, plan.dividedComponent)
    assert(probs.exists(_.contains("duplicate pair")), probs.mkString("\n"))
  }

  // ---- verification --------------------------------------------------------------------------

  private def verify(m: ujson.Value) =
    StratifiedSplit.verify(m, labels, queue, rule2, "l" * 64, "q" * 64, "r" * 64, Some(memApproval))

  test("verify: the dry run and the frozen manifest recompute; input changes are reported") {
    assertEquals(verify(dryRun), Vector.empty[String])
    assertEquals(verify(frozen), Vector.empty[String])
    val probs = StratifiedSplit.verify(dryRun, labels, queue, rule2, "x" * 64, "q" * 64, "r" * 64)
    assert(probs.exists(_.contains("label file changed")), probs.mkString("\n"))
  }

  test(
    "verify (FROZEN, review finding 1): the record is required, must be the one frozen with and must hold the hash"
  ) {
    def v(a: Option[StratifiedSplit.ApprovalRecord]) =
      StratifiedSplit.verify(frozen, labels, queue, rule2, "l" * 64, "q" * 64, "r" * 64, a)
    assert(v(None).exists(_.contains("verified only with its human approval record")))
    // another canonical record (other bytes, same hash text): not the one frozen with
    val (r2, p2) = approvalRoot(approvalText(dryRun("manifestSha256").str) + "other\n")
    val other = v(Some(loadApproval(r2, p2)))
    assert(other.exists(_.contains("not the one the split was frozen with")), other.mkString("\n"))
    // a record without the hash text, recorded as the freeze record: the hash check fails
    val (r3, p3) = approvalRoot("TEST-ONLY no hash here\n")
    val noHash = loadApproval(r3, p3)
    val f3 = StratifiedSplit.frozenFromDryRun(
      dryRun,
      sha(StratifiedSplit.render(dryRun)),
      StratifiedSplit.ApprovalRecordPath,
      noHash.sha256,
      noHash.codeLocation,
      noHash.rootAnchor
    )
    val probs3 =
      StratifiedSplit.verify(f3, labels, queue, rule2, "l" * 64, "q" * 64, "r" * 64, Some(noHash))
    assert(
      probs3.exists(_.contains("does not approve the dry-run manifestSha256")),
      probs3.mkString("\n")
    )
    // a freeze record naming another path is refused even with the right record
    val f4 = StratifiedSplit.frozenFromDryRun(
      dryRun,
      sha(StratifiedSplit.render(dryRun)),
      "modules/entity-resolution/target/x/human-gate-er-split-v7.md",
      memApproval.sha256,
      memApproval.codeLocation,
      memApproval.rootAnchor
    )
    val probs4 = verify(f4)
    assert(probs4.exists(_.contains("not the canonical")), probs4.mkString("\n"))
    // P13B-A3a (review round 2 finding 2): a manifest that claims the production anchor never
    // verifies with a record from a TEST-ONLY root (the re-hash keeps it self-consistent)
    val f6 = ujson.read(ujson.write(frozen))
    assertEquals(f6("freeze")("repositoryRootAnchor").str, "TEST-ONLY temporary root")
    // P13B-A3c (human decision H2): the relative code location is recorded, no absolute root
    assertEquals(
      f6("freeze")("codeLocationRelativeToRoot").str,
      StratifiedSplit.ApprovalRoot.TestCodeLocation
    )
    assert(!f6("freeze").obj.contains("repositoryRoot"), f6("freeze").toString)
    f6("freeze")("repositoryRootAnchor") = StratifiedSplit.ApprovalRoot.ProductionAnchor
    val probs6 = verify(rehash(f6))
    assert(probs6.exists(_.contains("repositoryRootAnchor")), probs6.mkString("\n"))
    // a claimed production freeze whose code location is not under the module is refused too
    assert(
      probs6.exists(_.contains("is not under modules/entity-resolution/")),
      probs6.mkString("\n")
    )
    // the recorded code location is for audit: another relative location with the same record
    // bytes still verifies (another build layout of the same commit is not refused)
    val f7 = ujson.read(ujson.write(frozen))
    f7("freeze")("codeLocationRelativeToRoot") = "elsewhere/classes"
    assertEquals(verify(rehash(f7)), Vector.empty[String])
    // an absolute or escaping code location is refused
    for (bad <- Seq("/Users/someone/checkout/modules/entity-resolution", "../outside/classes")) {
      val f9 = ujson.read(ujson.write(frozen))
      f9("freeze")("codeLocationRelativeToRoot") = bad
      val p9 = verify(rehash(f9))
      assert(p9.exists(_.contains("must be a path relative")), s"$bad: ${p9.mkString("\n")}")
    }
    // a frozen manifest without the code location is refused by the shape check
    val f8 = ujson.read(ujson.write(frozen))
    f8("freeze").obj.remove("codeLocationRelativeToRoot")
    assert(verify(rehash(f8)).exists(_.contains("freeze.codeLocationRelativeToRoot")))
    // a manifest in the P13B-A3a form (with the absolute repositoryRoot) no longer verifies
    val f10 = ujson.read(ujson.write(frozen))
    f10("freeze")("repositoryRoot") = "/elsewhere/checkout"
    val p10 = verify(rehash(f10))
    assert(p10.exists(_.contains("freeze")), p10.mkString("\n"))
    // a freeze record whose approved hash is not the regenerated one
    val f5 = ujson.read(ujson.write(frozen))
    f5("freeze")("approvedManifestSha256") = "0" * 64
    val probs5 = verify(rehash(f5))
    assert(probs5.exists(_.contains("approvedManifestSha256")), probs5.mkString("\n"))
  }

  test("ApprovalRecord.load: canonical path only, relative to the root, no link, regular file") {
    import StratifiedSplit.ApprovalRecord
    val (root, rec) = approvalRoot("TEST-ONLY\n")
    // absolute and root-relative forms of the canonical path are accepted, also non-normalized
    assert(ApprovalRecord.load(testRoot(root), rec.toString).isRight)
    assert(ApprovalRecord.load(testRoot(root), StratifiedSplit.ApprovalRecordPath).isRight)
    assert(
      ApprovalRecord
        .load(
          testRoot(root),
          "docs/./agent-runs/phase-13b/../phase-13b/" + StratifiedSplit.ApprovalRecordName
        )
        .isRight
    )
    assertEquals(
      ApprovalRecord.load(testRoot(root), rec.toString).map(_.path),
      Right(StratifiedSplit.ApprovalRecordPath)
    )
    assertEquals(
      ApprovalRecord.load(testRoot(root), rec.toString).map(_.sha256),
      Right(sha("TEST-ONLY\n"))
    )
    // the same name elsewhere, a case variant, outside the root and a missing file are refused
    val elsewhere = Files
      .createDirectories(root.resolve("docs/agent-runs/phase-13c"))
      .resolve(StratifiedSplit.ApprovalRecordName)
    Files.writeString(elsewhere, "TEST-ONLY\n")
    assert(
      ApprovalRecord.load(testRoot(root), elsewhere.toString).left.exists(_.contains("canonical"))
    )
    assert(
      ApprovalRecord
        .load(testRoot(root), "docs/agent-runs/Phase-13b/" + StratifiedSplit.ApprovalRecordName)
        .isLeft
    )
    assert(
      ApprovalRecord
        .load(testRoot(root), "../" + StratifiedSplit.ApprovalRecordName)
        .left
        .exists(_.contains("outside"))
    )
    val (root2, rec2) = approvalRoot("x")
    Files.delete(rec2)
    assert(
      ApprovalRecord.load(testRoot(root2), rec2.toString).left.exists(_.contains("does not exist"))
    )
    // a directory at the canonical path is not a regular file
    Files.createDirectories(rec2)
    assert(
      ApprovalRecord
        .load(testRoot(root2), rec2.toString)
        .left
        .exists(_.contains("not a regular file"))
    )
    // a hard link
    val (root3, rec3) = approvalRoot("TEST-ONLY\n")
    Files.createLink(root3.resolve("hard-link.md"), rec3)
    assert(ApprovalRecord.load(testRoot(root3), rec3.toString).left.exists(_.contains("hard link")))
    // a symbolic link at the record and on the path
    val (root4, rec4) = approvalRoot("TEST-ONLY\n")
    val t = root4.resolve("t.md")
    Files.move(rec4, t)
    Files.createSymbolicLink(rec4, t)
    assert(
      ApprovalRecord.load(testRoot(root4), rec4.toString).left.exists(_.contains("symbolic link"))
    )
    val (root5, rec5) = approvalRoot("TEST-ONLY\n")
    val docs = root5.resolve("docs")
    Files.move(docs, root5.resolve("docs-real"))
    Files.createSymbolicLink(docs, root5.resolve("docs-real"))
    assert(
      ApprovalRecord.load(testRoot(root5), rec5.toString).left.exists(_.contains("symbolic link"))
    )
    // approves: the fixed approval line with the full 64-hex hash only (P13B-A3a)
    val h = "ab" * 32
    val (root6, rec6) = approvalRoot(s"TEST-ONLY\nAPPROVED dry-run manifestSha256: $h\n")
    val ok = loadApproval(root6, rec6)
    assert(ok.approves(h))
    assert(!ok.approves(h.take(63)))
    assert(!ok.approves("cd" * 32))
    // the loaded record carries the anchor of its root and the relative code location, never an
    // absolute path (P13B-A3c, human decision H2)
    assertEquals(ok.rootAnchor, StratifiedSplit.ApprovalRoot.TestAnchor)
    assertEquals(ok.codeLocation, StratifiedSplit.ApprovalRoot.TestCodeLocation)
  }

  // ---- P13B-A3a, review round 2 finding 3: the fixed approval line ------------------------------

  test("approval line: the hash only in prose does not approve") {
    val h = "ab" * 32
    for (
      text <- Seq(
        s"I approve the dry run $h.\n",
        s"approved $h\n",
        s"APPROVED dry-run manifestSha256 $h\n", // no colon
        s"  APPROVED dry-run manifestSha256: $h\n", // indented: not the fixed line
        s"> APPROVED dry-run manifestSha256: $h\n", // quoted
        s"NOT APPROVED dry-run manifestSha256: $h\n",
        s"(the record must hold `APPROVED dry-run manifestSha256: $h`)\n"
      )
    ) {
      val p = StratifiedSplit.approvalProblem(text, h)
      assert(p.exists(_.contains("no line")), s"$text -> $p")
    }
  }

  test("approval line: a wrong or malformed hash on the line, or a second line, is refused") {
    val h = "ab" * 32
    val other = "cd" * 32
    val wrong = StratifiedSplit.approvalProblem(s"APPROVED dry-run manifestSha256: $other\n", h)
    assert(wrong.exists(_.contains("another dry run")), wrong.toString)
    // the right line plus a second line for another hash: ambiguous, refused
    val both = StratifiedSplit.approvalProblem(
      s"APPROVED dry-run manifestSha256: $h\nAPPROVED dry-run manifestSha256: $other\n",
      h
    )
    assert(both.exists(_.contains("another dry run")), both.toString)
    for (
      bad <- Seq(
        s"APPROVED dry-run manifestSha256: ${h.toUpperCase}\n", // upper-case hex
        s"APPROVED dry-run manifestSha256: ${h.take(63)}\n", // 63 digits
        s"APPROVED dry-run manifestSha256: ${h}0\n", // 65 digits
        s"APPROVED dry-run manifestSha256:  $h\n", // two spaces
        s"APPROVED dry-run manifestSha256: $h (pending)\n" // trailing text
      )
    ) {
      val p = StratifiedSplit.approvalProblem(s"APPROVED dry-run manifestSha256: $h\n" + bad, h)
      assert(p.exists(_.contains("not exactly")), s"$bad -> $p")
      assert(StratifiedSplit.approvalProblem(bad, h).isDefined, bad)
    }
  }

  test("approval line: the exact line approves; trailing whitespace and CRLF are allowed") {
    val h = "ab" * 32
    for (
      text <- Seq(
        s"APPROVED dry-run manifestSha256: $h",
        s"APPROVED dry-run manifestSha256: $h\n",
        s"# title\n\nAPPROVED dry-run manifestSha256: $h   \nmore prose with $h\n",
        s"APPROVED dry-run manifestSha256: $h\t\r\n",
        s"x\r\nAPPROVED dry-run manifestSha256: $h\r\ny\r\n"
      )
    ) assertEquals(StratifiedSplit.approvalProblem(text, h), None, text)
    // the form of line 5 of the human's record (copied here as a string; the record is not read)
    val human =
      "# Split approval\n\nApproved by: X   Date: 2026-11-17\n\nAPPROVED dry-run manifestSha256: aa49b8fdae929d5966294fba25bcd2ca08ed7ed32512c71691d791e1efa19872\n\n(`freeze-split-v7` refuses unless this record ... contains this hash.)\n"
    assertEquals(
      StratifiedSplit.approvalProblem(
        human,
        "aa49b8fdae929d5966294fba25bcd2ca08ed7ed32512c71691d791e1efa19872"
      ),
      None
    )
    assert(StratifiedSplit.approvalProblem(human, h).isDefined)
  }

  // ---- P13B-A3a, review round 2 finding 2: the anchored approval root ---------------------------

  test("anchor: a fake root holding only build.sbt and a record is refused") {
    val fake = Files.createTempDirectory("er-fake-root")
    Files.writeString(fake.resolve("build.sbt"), "// TEST-ONLY fake root\n")
    val rec = fake.resolve(StratifiedSplit.ApprovalRecordPath)
    Files.createDirectories(rec.getParent)
    Files.writeString(rec, approvalText(dryRun("manifestSha256").str))
    val r = StratifiedSplit.ApprovalRoot.anchor(fake.resolve("docs"))
    assert(r.left.exists(_.contains("not the repository root")), r.toString)
    assert(r.left.exists(_.contains(".git")) && r.left.exists(_.contains("CLAUDE.md")), r.toString)
    // with every marker it anchors (the markers, not the record, make the root)
    Files.createDirectories(fake.resolve(".git"))
    Files.writeString(fake.resolve("CLAUDE.md"), "x")
    Files.writeString(fake.resolve("docs/agents.md"), "x")
    assertEquals(
      StratifiedSplit.ApprovalRoot.anchor(fake.resolve("docs")),
      Right(fake.toAbsolutePath.normalize)
    )
    // a directory with no build.sbt above it has no root
    val none = Files.createTempDirectory("er-no-root")
    assert(StratifiedSplit.ApprovalRoot.anchor(none).left.exists(_.contains("build.sbt")))
  }

  test("anchor: the production root is the repository, from the code location, with the markers") {
    val prod = StratifiedSplit.ApprovalRoot.production.fold(e => fail(e), identity)
    assertEquals(prod.anchor, StratifiedSplit.ApprovalRoot.ProductionAnchor)
    assertEquals(prod.real, TestSupport.root.toRealPath().toString)
    for (m <- StratifiedSplit.ApprovalRoot.Markers)
      assert(Files.exists(java.nio.file.Paths.get(prod.real).resolve(m)), m)
    // P13B-A3c (human decision H2): the code location relative to the root, under sbt
    // modules/entity-resolution/target/scala-3.x/classes; relative, never absolute
    assert(
      prod.codeLocation.startsWith("modules/entity-resolution/target/scala-3"),
      prod.codeLocation
    )
    assert(prod.codeLocation.endsWith("/classes"), prod.codeLocation)
    assert(!prod.codeLocation.contains(TestSupport.root.toRealPath().toString), prod.codeLocation)
  }

  /** A TEST-ONLY directory with every root marker (P13B-A3c). */
  private def markedRoot(at: java.nio.file.Path): java.nio.file.Path = {
    Files.createDirectories(at.resolve(".git"))
    Files.createDirectories(at.resolve("docs"))
    Files.writeString(at.resolve("build.sbt"), "// TEST-ONLY marked root\n")
    Files.writeString(at.resolve("CLAUDE.md"), "TEST-ONLY\n")
    Files.writeString(at.resolve("docs/agents.md"), "TEST-ONLY\n")
    at
  }

  test(
    "P13B-A3c (review round 4 finding 2): a shadow root whose relative code location is not under modules/entity-resolution/ is refused for production"
  ) {
    import StratifiedSplit.ApprovalRoot.productionAnchorOf
    // a full marked checkout: the code under modules/entity-resolution/ is accepted (control)
    val repo = markedRoot(Files.createTempDirectory("er-a3c-repo"))
    val classes = Files.createDirectories(
      repo.resolve("modules/entity-resolution/target/scala-3.3.9/classes")
    )
    assertEquals(
      productionAnchorOf(classes),
      Right((repo.toAbsolutePath.normalize, "modules/entity-resolution/target/scala-3.3.9/classes"))
    )
    // the round 4 scenario: marker files written into modules/entity-resolution/target/ make the
    // FIRST ancestor holding build.sbt a shadow root; the relative location is scala-3.3.9/classes
    markedRoot(repo.resolve("modules/entity-resolution/target"))
    val shadow = productionAnchorOf(classes)
    assert(shadow.left.exists(_.contains("'scala-3.3.9/classes'")), shadow.toString)
    assert(shadow.left.exists(_.contains("not under modules/entity-resolution/")), shadow.toString)
    // a marked root holding code directly (no module directory) is refused too
    val flat = markedRoot(Files.createTempDirectory("er-a3c-flat"))
    val flatClasses = Files.createDirectories(flat.resolve("scala-3.3.9/classes"))
    assert(productionAnchorOf(flatClasses).isLeft)
    // the module directory itself is not a code location under it
    val bare = markedRoot(Files.createTempDirectory("er-a3c-bare"))
    val mod = Files.createDirectories(bare.resolve("modules/entity-resolution"))
    assert(productionAnchorOf(mod).isLeft)
    // the refusals print no absolute path of the fake roots
    assert(!shadow.left.exists(_.contains(repo.toString)), shadow.toString)
    // sbt's background-job copy of the classpath (plain `sbt runMain`, measured 2026-11-17:
    // target/bg-jobs/sbt_<id>/job-1/target/<h>/<h>/scholarchain-entity-resolution_3-0.1.0-SNAPSHOT.jar
    // at the build root) is not under the module: refused, and the message names the sbt option
    val bg = markedRoot(Files.createTempDirectory("er-a3c-bg"))
    val jar = bg.resolve(
      "target/bg-jobs/sbt_00000000/job-1/target/0000/0000/scholarchain-entity-resolution_3-0.1.0-SNAPSHOT.jar"
    )
    val bgr = productionAnchorOf(jar)
    assert(bgr.left.exists(_.contains("background-job copy")), bgr.toString)
    assert(
      bgr.left.exists(_.contains(StratifiedSplit.ApprovalRoot.BgCopyOff)),
      bgr.toString
    )
    assertEquals(StratifiedSplit.ApprovalRoot.BgCopyOff, "set ThisBuild / bgCopyClasspath := false")
  }

  test("anchor: a TEST-ONLY root must be a temporary directory outside the repository") {
    val inRepo = Files.createDirectories(
      TestSupport.root.resolve("modules/entity-resolution/target/p13b-a3a-inrepo-root")
    )
    try {
      val r = StratifiedSplit.ApprovalRoot.forTests(inRepo)
      assert(r.left.exists(_.contains("java.io.tmpdir")) || r.left.exists(_.contains("repository")))
      assert(StratifiedSplit.ApprovalRoot.forTests(TestSupport.root).isLeft)
      assert(
        StratifiedSplit.ApprovalRoot
          .forTests(java.nio.file.Paths.get(System.getProperty("java.io.tmpdir")))
          .isLeft
      )
    } finally Files.deleteIfExists(inRepo)
    assertEquals(testRoot(memRoot._1).anchor, StratifiedSplit.ApprovalRoot.TestAnchor)
  }

  test("verify: the listed shared keys must equal the recomputed keys exactly") {
    val m = ujson.read(ujson.write(dryRun))
    val keys = m("sharedGroupKeys").arr
    assert(keys.nonEmpty, "the fixture must share at least one key")
    keys.remove(0)
    val probs = verify(rehash(m))
    assert(probs.exists(_.contains("sharedGroupKeys differs")), probs.mkString("\n"))
  }

  test("verify: a re-hashed manifest that splits a whole component is refused as a leak") {
    val m = ujson.read(ujson.write(dryRun))
    m("assignments").arr.foreach { r =>
      if (r("pairId").str == "pair-0200")
        r("split") = if (r("split").str == "HELD_OUT") "CALIBRATION" else "HELD_OUT"
    }
    val probs = verify(rehash(m))
    assert(probs.exists(_.contains("leak:")), probs.mkString("\n"))
    assert(probs.exists(_.contains("regenerated")), probs.mkString("\n"))
    assert(!verify(m).isEmpty)
  }

  test("verify: another seed, a DRY_RUN without status or a /6 manifest is refused") {
    val seed = ujson.read(ujson.write(dryRun))
    seed("seed") = "another-seed"
    assert(verify(rehash(seed)).exists(_.contains("design seed")))
    val noStatus = ujson.Obj.from(dryRun.value.toSeq.filterNot(_._1 == "status"))
    assert(verify(rehash(noStatus)).exists(_.contains("status")))
    val v6 = ujson.read(ujson.write(dryRun))
    v6("splitVersion") = SplitDesign.Version
    assert(verify(rehash(v6)).exists(_.contains("splitVersion")))
  }

  test("freeze record: status FROZEN, the approval record and the dry-run manifest by sha256") {
    assertEquals(frozen("status").str, "FROZEN")
    val f = frozen("freeze")
    assertEquals(f("approvalRecordSha256").str, memApproval.sha256)
    assertEquals(f("approvalRecordPath").str, StratifiedSplit.ApprovalRecordPath)
    assertEquals(f("approvedManifestSha256").str, dryRun("manifestSha256").str)
    assertEquals(
      f("dryRunManifestSha256").str,
      sha(StratifiedSplit.render(dryRun))
    )
    assertEquals(frozen("assignments"), dryRun("assignments"))
    assert(StratifiedSplit.hashIntact(frozen))
  }
}
