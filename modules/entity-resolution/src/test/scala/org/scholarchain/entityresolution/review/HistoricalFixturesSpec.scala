package org.scholarchain.entityresolution.review

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}

import TestSupport.root

/** Reproducibility fixtures for the committed review-queue files. Each test reads a committed file
  * and compares its sha256; nothing here regenerates a committed file.
  *
  * P5-WO-ADOPT-RULE2 (2026-11-10): the committed queue under `review-queue/` is the ADOPTED
  * `review-queue-rules/2` queue (651 pairs), the queue the Phase 5 rule-2 evaluation was run on.
  * The `review-queue-rules/1` queue (568 pairs) that the 200-pair batch was frozen from is kept,
  * byte for byte, under `review-queue-rule1/`. The batch files (`batch-manifest.json`,
  * `batch-labeling-sheet.csv`, `batch-labels-template.csv`) and the human-labelled
  * `batch-labels-reviewed.csv` stay where they were, unchanged: they are the historical record of
  * the batch selected from the rule-1 queue, and `batch-manifest.json` still binds the rule-1 queue
  * hash, which resolves to the frozen copy.
  *
  * P5-WO-42: these pins are not an invariant for future datasets; the expansion outputs get their
  * own manifests and hashes.
  */
class HistoricalFixturesSpec extends munit.FunSuite {

  private val queueDir: Path = root.resolve("modules/entity-resolution/review-queue")
  private val rule1Dir: Path = root.resolve("modules/entity-resolution/review-queue-rule1")

  private def sha256(p: Path): String = SourceRecords.sha256(Files.readAllBytes(p))

  private def shaText(t: String): String =
    SourceRecords.sha256(t.getBytes(StandardCharsets.UTF_8))

  // ---- the adopted rule-2 queue (review-queue/) ------------------------------------------------

  /** The bytes the Phase 5 rule-2 evaluation is bound to (evaluation-report `inputs.queueSha256`).
    */
  private val Rule2Queue = "33532e28d658b3068037e0a90242784e4ded067a187518283c2a02124366bc2e"

  private val Rule2Files = Vector(
    "review-queue.jsonl" -> Rule2Queue,
    "review-queue-manifest.json" -> "cbf280b0602a3e5c3df21250d017eff8c8e64be0ecbe8d8acd5d20d55b122024",
    "labels-template.csv" -> "d7500ced8a7aa867882ad5069a2548dd2371a33619dac894b3222642a08f5cdc",
    "review-sheet.csv" -> "365f35627fef35c1c6c7c36281050564033a455e12dad5a9582f754c8a9d3357",
    "review-queue-synthetic-excluded.jsonl" ->
      "2e40230bedc10597b2c5aa1b58ab2bc5e805eb73c7f5c1a467953190f00f5c6f"
  )

  Rule2Files.foreach { case (file, expected) =>
    test(s"ADOPTED rule-2 queue: review-queue/$file sha256 is the evaluated value") {
      assertEquals(sha256(queueDir.resolve(file)), expected)
    }
  }

  test("ADOPTED rule-2 queue: the committed files are exactly what the committed builder writes") {
    // the committed tree reproduces the evaluated queue: a fresh build (no clock, no randomness)
    // gives the committed bytes for every builder output, manifest included
    val out = TestSupport.samples
    val built = out.files + ("review-queue-manifest.json" -> (ujson.write(
      out.manifest,
      indent = 2
    ) + "\n"))
    assertEquals(built.keySet, Rule2Files.map(_._1).toSet)
    built.foreach { case (file, text) =>
      assertEquals(shaText(text), sha256(queueDir.resolve(file)), file)
    }
  }

  test("ADOPTED rule-2 queue: 651 pairs, every one under review-queue-rules/2") {
    val text = Files.readString(queueDir.resolve("review-queue.jsonl"))
    val entries = QueueIO.read(text).toOption.get
    assertEquals(entries.size, 651)
    text.linesIterator
      .filter(_.trim.nonEmpty)
      .foreach(l => assertEquals(ujson.read(l)("ruleVersion").str, "review-queue-rules/2"))
    val m = ujson.read(Files.readString(queueDir.resolve("review-queue-manifest.json")))
    assertEquals(m("pairRuleVersion").str, "review-queue-rules/2")
    assertEquals(m("counts")("mainQueueTotal").num.toInt, 651)
    assertEquals(m("outputs")("review-queue.jsonl")("sha256").str, Rule2Queue)
  }

  // ---- the frozen rule-1 queue (review-queue-rule1/) -------------------------------------------

  private val Rule1Queue = "07c893309520da22e7dfc93063daba3edea7fd0ee96bd1788c68906a352836b3"

  private val Rule1Files = Vector(
    "review-queue.jsonl" -> Rule1Queue,
    "review-queue-manifest.json" -> "092b1bff0804b127e9ceb223c73dcd7d377aa005e8a2188b5531627b52b6c439",
    "labels-template.csv" -> "5b4352d27b9d0ce98810fe1bdc75767be888f8be59c6bbdd40f5e896aa6cd6f8",
    "review-sheet.csv" -> "ab81f1539c27a846e751aa21733e4f9c55c9ce1e0962076f482b5b1df57e006f",
    "review-queue-synthetic-excluded.jsonl" ->
      "72e66961464c9b86f2888a116255c7e7b6e246e1dedbc41ed12b4e80d37a80db"
  )

  Rule1Files.foreach { case (file, expected) =>
    test(s"HISTORICAL rule-1 queue: review-queue-rule1/$file sha256 is the frozen value") {
      assertEquals(sha256(rule1Dir.resolve(file)), expected)
    }
  }

  test("HISTORICAL rule-1 queue: 568 pairs, every one under review-queue-rules/1") {
    val text = Files.readString(rule1Dir.resolve("review-queue.jsonl"))
    assertEquals(QueueIO.read(text).toOption.get.size, 568)
    text.linesIterator
      .filter(_.trim.nonEmpty)
      .foreach(l => assertEquals(ujson.read(l)("ruleVersion").str, "review-queue-rules/1"))
    val m = ujson.read(Files.readString(rule1Dir.resolve("review-queue-manifest.json")))
    assertEquals(m("pairRuleVersion").str, "review-queue-rules/1")
    assertEquals(m("outputs")("review-queue.jsonl")("sha256").str, Rule1Queue)
  }

  // ---- the frozen batch and the signed labels (review-queue/, unchanged) -----------------------

  test("HISTORICAL fixture: batch-manifest.json sha256 is the committed value") {
    assertEquals(
      sha256(queueDir.resolve("batch-manifest.json")),
      "80dc698fbe9200a6c26c238339d15c0a722109597786f6da39446c043b4ee65e"
    )
  }

  test("HISTORICAL fixture: batch-labels-template.csv sha256 is the committed value") {
    assertEquals(
      sha256(queueDir.resolve("batch-labels-template.csv")),
      "5678da85103ba2aad81fc98a3871be79db00adf6bcfbe1ab63fe45fd903f39be"
    )
  }

  test("HISTORICAL fixture: batch-labeling-sheet.csv sha256 is the committed value") {
    assertEquals(
      sha256(queueDir.resolve("batch-labeling-sheet.csv")),
      "4dc682daa709b40c05645a1165d9d0fd136c3a6b68692c413c3224dd4d5371d0"
    )
  }

  test("SIGNED labels: batch-labels-reviewed.csv sha256 is the attested value") {
    assertEquals(
      sha256(queueDir.resolve("batch-labels-reviewed.csv")),
      "14bd319cd2ec448e48267e9b8fc7062b62419b755e8cf067f0a32977e71c1c9c"
    )
  }

  test("the batch manifest binds the frozen rule-1 queue, not the adopted rule-2 queue") {
    val b =
      BatchBinding.parse(Files.readString(queueDir.resolve("batch-manifest.json"))).toOption.get
    // the binding still resolves: the bound hash is the frozen rule-1 copy
    assertEquals(b.queueSha256, Some(Rule1Queue))
    assertEquals(sha256(rule1Dir.resolve("review-queue.jsonl")), Rule1Queue)
    assertEquals(BatchBinding.queueProblems(b, Rule1Queue), Vector.empty[String])
    // and it is refused against the adopted queue (a batch is never silently rebound)
    val problems = BatchBinding.queueProblems(b, sha256(queueDir.resolve("review-queue.jsonl")))
    assertEquals(problems.size, 1)
    assert(problems.head.contains(Rule1Queue), problems.head)
    // every batch pair is still a pair of the adopted queue (rule 2 only ADDS pairs)
    val adopted = QueueIO
      .read(Files.readString(queueDir.resolve("review-queue.jsonl")))
      .toOption
      .get
      .map(_.pairId)
      .toSet
    assertEquals(b.pairIds.size, 200)
    assert(b.pairIds.subsetOf(adopted))
  }

  test("the 200 signed labels validate against both the adopted and the frozen rule-1 queue") {
    val labels = Files.readString(queueDir.resolve("batch-labels-reviewed.csv"))
    val now = java.time.Instant.parse("2026-11-10T00:00:00Z")
    Vector(queueDir, rule1Dir).foreach { d =>
      val entries = QueueIO.read(Files.readString(d.resolve("review-queue.jsonl"))).toOption.get
      val rep = LabelFile.validate(labels, entries, now).toOption.get
      assertEquals(rep.accepted.size, 200, d.toString)
      assertEquals(rep.rejected.size, 0, d.toString)
    }
  }
}
