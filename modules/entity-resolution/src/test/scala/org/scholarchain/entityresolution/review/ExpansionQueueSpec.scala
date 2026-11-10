package org.scholarchain.entityresolution.review

import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*

import TestSupport.root

/** P5-WO-43: the opt-in Crossref expansion (`queue --include-crossref-expansion --out-dir DIR`).
  *
  * Flag off must reproduce the historical bytes. Flag on appends the 30 expansion works, records
  * the file in the manifest, refuses (exit 2, nothing written) a missing or wrong-sha file, removes
  * duplicate DOIs (counted), and keeps every flag-off queue line byte for byte.
  */
class ExpansionQueueSpec extends munit.FunSuite {

  private val ExpansionRel = QueueBuilder.ExpansionRel
  private val ExpansionProvenanceRel = QueueBuilder.ExpansionProvenanceRel

  /** P5-WO-ADOPT-RULE2: the 200-pair batch was frozen from the rule-1 queue, which is kept byte for
    * byte under `review-queue-rule1/` (`review-queue/` now holds the adopted rule-2 queue).
    */
  private val rule1QueueFile: Path =
    root.resolve("modules/entity-resolution/review-queue-rule1/review-queue.jsonl")

  private def shaOf(text: String): String =
    SourceRecords.sha256(text.getBytes(java.nio.charset.StandardCharsets.UTF_8))

  private def shaFile(p: Path): String = SourceRecords.sha256(Files.readAllBytes(p))

  private def tmpDir(): Path = Files.createTempDirectory("expansion-queue-spec")

  private lazy val off: QueueBuilder.Output =
    QueueBuilder.run(root, withSuggestions = false).fold(e => sys.error(e), identity)

  private lazy val on: QueueBuilder.Output =
    QueueBuilder
      .run(root, withSuggestions = false, expansion = Some(QueueBuilder.defaultExpansion(root)))
      .fold(e => sys.error(e), identity)

  private def inputEntry(out: QueueBuilder.Output, path: String): ujson.Obj =
    out
      .manifest("inputs")
      .arr
      .find(_.obj.get("path").exists(_.str == path))
      .getOrElse(fail(s"no manifest input for $path"))
      .obj

  private def involvesExpansion(p: ReviewPair): Boolean =
    p.a.json("sourcePath").str == ExpansionRel || p.b.json("sourcePath").str == ExpansionRel

  // ---- flag off: historical bytes ----------------------------------------------------------

  test("flag off: queue, manifest and label template reproduce the rule-2 bytes") {
    // P5-WO-B1-NEGATIVES: the builder now runs `review-queue-rules/2`, which ADDS 83 candidate
    // pairs (R5, W3, W4, W5) to the 568 of rule 1, so the flag-off bytes are no longer the bytes
    // of the rule-1 queue. MEASURED 2026-11-10 with rule version 2. P5-WO-ADOPT-RULE2: these are
    // now also the bytes of the COMMITTED queue under `review-queue/` (pinned, with the frozen
    // rule-1 copy under `review-queue-rule1/`, by `HistoricalFixturesSpec`), and
    // `ReviewPairsNegativesSpec` pins that every rule-1 pair is reproduced field for field.
    assertEquals(
      shaOf(off.files("review-queue.jsonl")),
      "33532e28d658b3068037e0a90242784e4ded067a187518283c2a02124366bc2e"
    )
    assertEquals(
      shaOf(ujson.write(off.manifest, indent = 2) + "\n"),
      "cbf280b0602a3e5c3df21250d017eff8c8e64be0ecbe8d8acd5d20d55b122024"
    )
    assertEquals(
      shaOf(off.files("labels-template.csv")),
      "d7500ced8a7aa867882ad5069a2548dd2371a33619dac894b3222642a08f5cdc"
    )
    assertEquals(
      shaOf(off.files("review-sheet.csv")),
      "365f35627fef35c1c6c7c36281050564033a455e12dad5a9582f754c8a9d3357"
    )
  }

  test(
    "the frozen batch bytes reproduce from the frozen rule-1 queue (written to a temp dir)"
  ) {
    val dir = tmpDir()
    assertEquals(
      ReviewCli.exec(
        Vector("freeze-batch", "--queue", rule1QueueFile.toString, "--out-dir", dir.toString)
      ),
      0
    )
    assertEquals(
      shaFile(dir.resolve("batch-manifest.json")),
      "80dc698fbe9200a6c26c238339d15c0a722109597786f6da39446c043b4ee65e"
    )
    assertEquals(
      shaFile(dir.resolve("batch-labels-template.csv")),
      "5678da85103ba2aad81fc98a3871be79db00adf6bcfbe1ab63fe45fd903f39be"
    )
    assertEquals(
      shaFile(dir.resolve("batch-labeling-sheet.csv")),
      "4dc682daa709b40c05645a1165d9d0fd136c3a6b68692c413c3224dd4d5371d0"
    )
  }

  test("the manifest command names the opt-in only when the opt-in is used") {
    assert(!off.manifest("command").str.contains(QueueBuilder.ExpansionOptIn))
    assert(on.manifest("command").str.contains(QueueBuilder.ExpansionOptIn))
  }

  test("flag off: no expansion input, counter or block appears in the manifest") {
    assert(!off.manifest("inputs").arr.exists(_.obj.get("path").exists(_.str == ExpansionRel)))
    assert(!off.manifest.obj.contains("expansion"))
    assert(!off.manifest("loaderCounters").obj.contains("crossref_expansion"))
    assertEquals(off.expansion, None)
  }

  // ---- flag on: the expansion works are loaded and appended ---------------------------------

  test("flag on: the 30 expansion works are loaded and appended to the Crossref source") {
    val ex = on.expansion.getOrElse(fail("flag on produced no expansion block"))
    assertEquals(ex.works.size, QueueBuilder.ExpansionRecords)
    assertEquals(ex.recordsLoaded, QueueBuilder.ExpansionRecords)
    assert(ex.works.forall(w => w.path == ExpansionRel && w.source == SourceKind.CROSSREF))
    assertEquals(ex.duplicatesRemoved, 0)
    val before = off.manifest("inventory")("bySource")("CROSSREF")("workRecords").num.toInt
    val after = on.manifest("inventory")("bySource")("CROSSREF")("workRecords").num.toInt
    assertEquals(after - before, QueueBuilder.ExpansionRecords)
  }

  test("flag on: the manifest records the expansion path, sha256, bytes, records and provenance") {
    val e = inputEntry(on, ExpansionRel)
    assertEquals(e("sha256").str, QueueBuilder.ExpansionSha256)
    assertEquals(e("bytes").num.toLong, Files.size(root.resolve(ExpansionRel)))
    assertEquals(e("records").num.toInt, QueueBuilder.ExpansionRecords)
    val prov = e("provenance").obj
    assertEquals(prov("retrieval_date_timezone").str, "UTC")
    assertEquals(prov("retrieval_window_utc").arr.size, 2)
    assertEquals(prov("rule_version").str, "phase5-expansion-B-crossref-update-to/1")
    assertEquals(prov("provenance_sha256").str, QueueBuilder.ExpansionProvenanceSha256)
    assert(!prov.contains("records"), "per-record provenance is summarised, not copied")
    val block = on.manifest("expansion").obj
    assertEquals(block("optIn").bool, true)
    assertEquals(block("sha256").str, QueueBuilder.ExpansionSha256)
    assertEquals(block("recordsLoaded").num.toInt, QueueBuilder.ExpansionRecords)
    assertEquals(block("duplicatesRemoved").num.toInt, 0)
  }

  // ---- deduplication -----------------------------------------------------------------------

  test("duplicate DOIs are removed and counted: against a base work and within the expansion") {
    val dir = tmpDir()
    val crossrefFirst = Files.readAllLines(root.resolve(QueueBuilder.Crossref)).get(0)
    val expansionLines = Files.readAllLines(root.resolve(ExpansionRel))
    val first = expansionLines.get(0)
    val content = Vector(crossrefFirst, first, first).mkString("", "\n", "\n")
    val file = dir.resolve("dedupe.jsonl")
    Files.writeString(file, content)
    val src = QueueBuilder.ExpansionSource(
      file,
      "fixture/dedupe.jsonl",
      shaFile(file),
      3,
      root.resolve(ExpansionProvenanceRel),
      ExpansionProvenanceRel,
      QueueBuilder.ExpansionProvenanceSha256
    )
    val out = QueueBuilder.run(root, withSuggestions = false, expansion = Some(src)) match {
      case Right(o) => o
      case Left(e)  => fail(s"expected success, got: $e")
    }
    val ex = out.expansion.get
    assertEquals(ex.recordsLoaded, 3)
    assertEquals(ex.works.size, 1, "only the first expansion record survives")
    assertEquals(
      ex.duplicatesRemoved,
      2,
      "one duplicate of a base DOI, one duplicate within the file"
    )
    assertEquals(out.manifest("expansion")("duplicatesRemoved").num.toInt, 2)
  }

  // ---- refusal: missing or wrong-sha input --------------------------------------------------

  test("a missing expansion file, a wrong data sha or a wrong provenance sha is refused") {
    val dir = tmpDir()
    val missing = QueueBuilder.ExpansionSource(
      dir.resolve("absent.jsonl"),
      "fixture/absent.jsonl",
      QueueBuilder.ExpansionSha256,
      QueueBuilder.ExpansionRecords,
      root.resolve(ExpansionProvenanceRel),
      ExpansionProvenanceRel,
      QueueBuilder.ExpansionProvenanceSha256
    )
    assert(QueueBuilder.run(root, false, Some(missing)).isLeft)
    val wrongData = QueueBuilder.defaultExpansion(root).copy(expectedDataSha256 = "00" * 32)
    QueueBuilder.run(root, false, Some(wrongData)) match {
      case Left(e)  => assert(e.contains("does not match"), e)
      case Right(_) => fail("a wrong data sha must be refused")
    }
    val wrongProv = QueueBuilder.defaultExpansion(root).copy(expectedProvenanceSha256 = "00" * 32)
    QueueBuilder.run(root, false, Some(wrongProv)) match {
      case Left(e)  => assert(e.contains("provenance"), e)
      case Right(_) => fail("a wrong provenance sha must be refused")
    }
  }

  /** A copy of the inputs the queue reads, under a temp root (the expansion files are optional). */
  private def miniRoot(dst: Path, withExpansion: Boolean): Path = {
    val rels = Vector(
      QueueBuilder.DblpXml,
      QueueBuilder.DblpDtd,
      QueueBuilder.Crossref,
      QueueBuilder.OpenAlexWorks,
      QueueBuilder.OpenAlexAuthors
    ) ++ (if (withExpansion) Vector(ExpansionRel, ExpansionProvenanceRel) else Vector.empty)
    rels.foreach { rel =>
      val t = dst.resolve(rel)
      Files.createDirectories(t.getParent)
      Files.copy(root.resolve(rel), t)
    }
    val orcidOut = dst.resolve(QueueBuilder.OrcidDir)
    Files.createDirectories(orcidOut)
    scala.util.Using.resource(Files.list(root.resolve(QueueBuilder.OrcidDir))) { st =>
      st.iterator.asScala.toVector
        .filter(_.getFileName.toString.matches("orcid-synthetic-.*\\.xml"))
        .foreach(p => Files.copy(p, orcidOut.resolve(p.getFileName.toString)))
    }
    dst
  }

  test("CLI: a tampered expansion file exits 2 and writes nothing") {
    val base = tmpDir()
    val repo = miniRoot(base.resolve("repo"), withExpansion = true)
    val expansion = repo.resolve(ExpansionRel)
    Files.writeString(expansion, Files.readString(expansion) + " ")
    val out = base.resolve("out")
    val code = ReviewCli.exec(
      Vector(
        "queue",
        "--repo-root",
        repo.toString,
        "--include-crossref-expansion",
        "--out-dir",
        out.toString
      )
    )
    assertEquals(code, 2)
    assert(!Files.exists(out), "nothing may be written")
  }

  test("CLI: a missing expansion file exits 2 and writes nothing") {
    val base = tmpDir()
    val repo = miniRoot(base.resolve("repo"), withExpansion = false)
    val out = base.resolve("out")
    val code = ReviewCli.exec(
      Vector(
        "queue",
        "--repo-root",
        repo.toString,
        "--include-crossref-expansion",
        "--out-dir",
        out.toString
      )
    )
    assertEquals(code, 2)
    assert(!Files.exists(out), "nothing may be written")
  }

  test("CLI: the opt-in needs an explicit out dir, and refuses the frozen review-queue directory") {
    val noOut = ReviewCli.exec(Vector("queue", "--include-crossref-expansion"))
    assertEquals(noOut, 2)
    val frozen = root.resolve("modules/entity-resolution/review-queue")
    val before = shaFile(frozen.resolve("review-queue.jsonl"))
    val inside = ReviewCli.exec(
      Vector("queue", "--include-crossref-expansion", "--out-dir", frozen.toString)
    )
    assertEquals(inside, 2)
    assertEquals(shaFile(frozen.resolve("review-queue.jsonl")), before)
  }

  // ---- candidate generation and pair identity -----------------------------------------------

  test("flag on: every flag-off queue line is reproduced byte for byte (pair IDs unchanged)") {
    val offLines = off.files("review-queue.jsonl").linesIterator.toSet
    val onLines = on.files("review-queue.jsonl").linesIterator.toSet
    assert(offLines.subsetOf(onLines), "a flag-off pair changed or disappeared")
    val newPairs = on.pairs.filterNot(_.synthetic).count(involvesExpansion)
    assertEquals(onLines.size - offLines.size, newPairs)
  }

  test("flag on: the expansion works reach candidate generation (measured, rule version 2)") {
    val involving = on.pairs.filterNot(_.synthetic).filter(involvesExpansion)
    // MEASURED 2026-11-07 with review-queue-rules/1: 98 new pairs, every one between two expansion
    // works; 84 researcher-identity (R2) and 14 work (W2).
    // RE-MEASURED 2026-11-10 with review-queue-rules/2 (P5-WO-B1-NEGATIVES): 112 new pairs, 86
    // researcher-identity (84 R2 + 2 R5) and 26 work (14 W2 + 9 W3 + 4 W4 + 1 W5). Pinned so that
    // any change in candidate generation is visible.
    assertEquals(involving.size, 112)
    assertEquals(involving.count(_.task == Task.RESEARCHER_IDENTITY), 86)
    assertEquals(involving.count(_.task == Task.WORK_RESOLUTION), 26)
    assertEquals(involving.count(_.rules.contains("R2_CROSS_WORK_SURNAME_BLOCK")), 84)
    assertEquals(involving.count(_.rules.contains("R5_CROSS_WORK_SURNAME_DIFFERENT_GIVEN")), 2)
    assertEquals(involving.count(_.rules.contains("W2_TITLE_YEAR_SIMILAR")), 14)
    assertEquals(involving.count(_.rules.contains("W3_TITLE_BAND_BELOW_THRESHOLD")), 9)
    assertEquals(involving.count(_.rules.contains("W4_SAME_VENUE_YEAR_PARTIAL_TITLE")), 4)
    assertEquals(involving.count(_.rules.contains("W5_SHARED_AUTHORS_DIFFERENT_TITLE")), 1)
    // exactly one new pair links an expansion work to a base work (rule 1 had none): the title
    // band of W3 is the only rule that crosses the two input files here
    val crossFile = involving.filter(p => p.a.json("sourcePath").str != p.b.json("sourcePath").str)
    assertEquals(crossFile.size, 1)
    assertEquals(crossFile.head.rules, Vector("W3_TITLE_BAND_BELOW_THRESHOLD"))
  }

  test(
    "flag on: 14 of the 15 stratum-B selection pairs reach W2; the 15th is below the builder threshold"
  ) {
    val prov = ujson.read(Files.readString(root.resolve(ExpansionProvenanceRel)))
    val byPair: Map[String, Set[String]] = prov("records").arr
      .groupBy(_("pair_id").str)
      .map { case (pid, rs) => pid -> rs.map(_("record_id").str.stripPrefix("doi:")).toSet }
    assertEquals(byPair.size, 15)
    val w2Refs: Set[Set[String]] =
      on.pairs
        .filter(_.rules.contains("W2_TITLE_YEAR_SIMILAR"))
        .map(p => Set(p.a.ref, p.b.ref))
        .toSet
    def generated(dois: Set[String]): Boolean = w2Refs.contains(dois.map("CROSSREF:" + _))
    assertEquals(byPair.count(e => generated(e._2)), 14)
    val missing = byPair.collect { case (pid, dois) if !generated(dois) => pid }.toVector
    assertEquals(missing, Vector("B-10.1063/1.531810"))
    // the reason, measured on the loaded works: raw-title token Jaccard is below SimilarTitleMin
    val titles = on.expansion.get.works.map(w => w.doi.get -> w.title).toMap
    val j = TextNorm.jaccard(titles("10.1063/1.531810"), titles("10.1063/1.531796"))
    assert(j < PairBuilder.SimilarTitleMin, s"expected below threshold, was $j")
  }

  test("flag on: the 30 expansion works add two researcher-identity hard negatives (rule 2)") {
    // Under review-queue-rules/1 the expansion added no researcher-identity HARD_NEGATIVE at all
    // (measured 0). Under rule 2 the R5 rule finds 2 (same folded surname, incompatible given
    // names, no shared identifier, corroborated by venue or year). They are CANDIDATES: the label
    // is the human's and the queue stays unreviewed.
    val newRi = on.pairs
      .filterNot(_.synthetic)
      .filter(p =>
        involvesExpansion(p) && p.task == Task.RESEARCHER_IDENTITY && p.categories
          .contains("HARD_NEGATIVE")
      )
    assertEquals(newRi.size, 2)
    assert(newRi.forall(_.rules.contains("R5_CROSS_WORK_SURNAME_DIFFERENT_GIVEN")))
  }
}
