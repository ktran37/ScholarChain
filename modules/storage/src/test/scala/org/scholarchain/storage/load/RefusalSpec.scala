package org.scholarchain.storage.load

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.storage.api.*

import TestKit.*

/** Missing and malformed metadata, file selection, and the Neptune checks: each refuses the run (or
  * withholds one table) before any write.
  */
class RefusalSpec extends FunSuite {

  private def run(
      files: Map[String, Array[Byte]],
      inputs: LoadInputs = LoadInputs(embedder = Some(HashEmbedder))
  ): (LoadReport, Fakes) = {
    val f = fakes()
    seed(f, files)
    (loader(f).load(location, inputs), f)
  }

  private def refusedWith(files: Map[String, Array[Byte]], code: RefusalCode): LoadReport = {
    val (r, f) = run(files)
    assertEquals(r.status, RunStatus.REFUSED, r.toString)
    assert(r.refusal.exists(_.startsWith(code.toString)), s"expected $code, got ${r.refusal}")
    assertEquals(f.mutations, 0, "a refused run writes nothing")
    r
  }

  private def manifestJson(files: Map[String, Array[Byte]] = realFiles) = text(
    files("_load-manifest.json")
  )
  private def runJson = text(realFiles("_run-manifest.json"))

  // ---- missing and malformed metadata -----------------------------------------------------------

  test("round 11 LOW: a load manifest whose snapshot is not the run location's: RUN_MISMATCH") {
    val f = fakes()
    seed(f, realFiles)
    val r = loader(f).load(
      location.copy(snapshot = "snapshot-2026-11-06"),
      LoadInputs(embedder = Some(HashEmbedder))
    )
    assertEquals(r.status, RunStatus.REFUSED)
    assert(
      r.refusal.exists(_.startsWith("RUN_MISMATCH at loadManifest.provenance.sourceVersion")),
      r.refusal
    )
    assertEquals(f.mutations, 0)
  }

  test("missing load manifest: MANIFEST_MISSING") {
    refusedWith(realFiles - "_load-manifest.json", RefusalCode.MANIFEST_MISSING)
  }

  test("load manifest that is not JSON, not UTF-8, or lacks a required key: MANIFEST_MALFORMED") {
    refusedWith(
      realFiles.updated("_load-manifest.json", bytes("{\"runId\":")),
      RefusalCode.MANIFEST_MALFORMED
    )
    refusedWith(
      realFiles.updated("_load-manifest.json", Array[Byte](0x7b, 0xff.toByte, 0x7d)),
      RefusalCode.MANIFEST_MALFORMED
    )
    val noPolicy = manifestJson().replaceFirst("\"graphPolicyVersion\":\"coauthor-v1\",", "")
    refusedWith(
      realFiles.updated("_load-manifest.json", bytes(noPolicy)),
      RefusalCode.MANIFEST_MALFORMED
    )
    val unknownKey = manifestJson().replaceFirst("\\{", "{\"extra\":1,")
    refusedWith(
      realFiles.updated("_load-manifest.json", bytes(unknownKey)),
      RefusalCode.MANIFEST_MALFORMED
    )
  }

  test("load manifest that breaks a load-manifest-v1 rule: MANIFEST_INVALID") {
    val j = ujson.read(manifestJson())
    j("provenance") = ujson.Null
    refusedWith(
      realFiles.updated("_load-manifest.json", bytes(ujson.write(j))),
      RefusalCode.MANIFEST_INVALID
    )
    val badHash = manifestJson().replaceFirst(
      "\"contentHash\":\"sha256:[0-9a-f]{64}\"",
      "\"contentHash\":\"md5:00\""
    )
    refusedWith(
      realFiles.updated("_load-manifest.json", bytes(badHash)),
      RefusalCode.MANIFEST_INVALID
    )
  }

  test("a manifest of another run, a missing or invalid run manifest: refused") {
    val other = manifestJson().replace(RunId, "run-00000000000000000000000000000000")
    refusedWith(realFiles.updated("_load-manifest.json", bytes(other)), RefusalCode.RUN_MISMATCH)
    refusedWith(realFiles - "_run-manifest.json", RefusalCode.RUN_MANIFEST_MISSING)
    refusedWith(
      realFiles.updated("_run-manifest.json", bytes("[]")),
      RefusalCode.RUN_MANIFEST_MALFORMED
    )
    val policy = runJson.replace(
      "\"graphPolicyVersion\":\"coauthor-v1\"",
      "\"graphPolicyVersion\":\"coauthor-v2\""
    )
    refusedWith(realFiles.updated("_run-manifest.json", bytes(policy)), RefusalCode.RUN_MISMATCH)
  }

  test("a run manifest with any invariant failure refuses the run (review round 4 finding 4)") {
    assert(runJson.contains("\"invariantFailures\":[]"))
    // One failure, matched by a failing check so the run manifest stays valid.
    val run = Contracts.read[SparkRunManifest](runJson).toOption.get
    val check = run.invariantsChecked.head
    val failing = run.copy(
      invariantFailures = Vector(InvariantFailure(check.job, check.invariant, 1, Vector("k"))),
      invariantsChecked = run.invariantsChecked.updated(0, check.copy(violations = 1))
    )
    val json = Contracts.write(failing).fold(vs => fail(vs.mkString("; ")), identity)
    val r = refusedWith(
      realFiles.updated("_run-manifest.json", bytes(json)),
      RefusalCode.RUN_HAS_INVARIANT_FAILURES
    )
    assert(r.refusal.get.contains(check.invariant))
  }

  test("an entry path outside the run root is refused") {
    val m = loadManifest()
    val i = m.entries.indexWhere(e => e.name == "Venue" && e.format == OutputFormat.CSV)
    val moved = m.copy(entries =
      m.entries.updated(i, m.entries(i).copy(paths = Vector("/elsewhere/neptune/Venue")))
    )
    val json = Contracts.write(moved).fold(vs => fail(vs.mkString("; ")), identity)
    refusedWith(
      realFiles.updated("_load-manifest.json", bytes(json)),
      RefusalCode.PATH_OUTSIDE_RUN_ROOT
    )
  }

  test("settings with a missing name or a bad role ARN are refused before any read") {
    val f = fakes()
    seed(f)
    val r = loader(f, settings().copy(neptuneLoaderRoleArn = "AKIA-not-a-role"))
      .load(location, LoadInputs())
    assert(r.refusal.exists(_.startsWith("CONFIGURATION")), r.refusal)
    assertEquals(f.objects.calls.getOrElse("get", 0), 0)
  }

  // ---- file selection ----------------------------------------------------------------------------

  test("a stray data file next to the part files refuses the entry; markers never count") {
    val stray = realFiles.updated("neptune/Venue/notes.csv", bytes("x"))
    refusedWith(stray, RefusalCode.UNEXPECTED_DATA_FILE)
    // A marker-like name is left out and does not change the content hash (with its seeded
    // `._temporary.crc`, Venue then has 5 markers).
    val (r, _) = run(realFiles.updated("neptune/Venue/_temporary", bytes("x")))
    assertEquals(r.refusal, None)
    assertEquals(entry(r, LoadTarget.NEPTUNE, "Venue", OutputFormat.CSV).markerFiles, 5)
  }

  test("a changed part file no longer matches the manifest content hash") {
    val venue = neptune("Venue")
    val changed = realFiles.updated(
      "neptune/Venue/part-00000.csv",
      bytes(venue.replaceFirst("\n", "\n\n").stripSuffix("\n"))
    )
    refusedWith(changed, RefusalCode.CONTENT_HASH_MISMATCH)
    val extraPart =
      realFiles.updated("neptune/Venue/part-00001.csv", bytes(csvLines(venue)._1 + "\n"))
    refusedWith(extraPart, RefusalCode.CONTENT_HASH_MISMATCH)
  }

  test("a record count other than the manifest's is refused") {
    val m = loadManifest()
    val i = m.entries.indexWhere(e => e.name == "Venue" && e.format == OutputFormat.CSV)
    val wrong = m.copy(entries = m.entries.updated(i, m.entries(i).copy(recordCount = 34)))
    refusedWith(
      realFiles.updated("_load-manifest.json", bytes(Contracts.write(wrong).toOption.get)),
      RefusalCode.RECORD_COUNT_MISMATCH
    )
    val j = m.entries.indexWhere(e => e.name == "bridges" && e.format == OutputFormat.JSON_LINES)
    val wrong2 = m.copy(entries = m.entries.updated(j, m.entries(j).copy(recordCount = 1)))
    refusedWith(
      realFiles.updated("_load-manifest.json", bytes(Contracts.write(wrong2).toOption.get)),
      RefusalCode.RECORD_COUNT_MISMATCH
    )
  }

  test("a file larger than maxFileBytes is refused") {
    val f = fakes()
    seed(f)
    val r = loader(f, settings().copy(maxFileBytes = 1000)).load(location, LoadInputs())
    assert(r.refusal.exists(_.startsWith("FILE_TOO_LARGE")), r.refusal)
  }

  // ---- Neptune CSV -------------------------------------------------------------------------------

  test("Neptune CSV bytes that are not strict UTF-8 are refused by the core file check") {
    val venue = bytes(neptune("Venue"))
    val bad = venue.clone()
    bad(bad.length - 3) = 0xff.toByte
    refusedWith(
      rewrite(Map(csvKey("Venue") -> Map("part-00000.csv" -> bad))),
      RefusalCode.CSV_INVALID
    )
  }

  test("a :ID repeated across two part files of one table is refused") {
    val (header, rows) = csvLines(neptune("Venue"))
    val files = rewrite(
      Map(
        csvKey("Venue") -> Map(
          "part-00000.csv" -> csvText(header, rows),
          "part-00001.csv" -> csvText(header, rows.take(1))
        )
      )
    )
    val r = refusedWith(files, RefusalCode.DUPLICATE_ID_ACROSS_FILES)
    assert(r.refusal.get.contains("part-00001.csv"), r.refusal)
    // Split without overlap: accepted.
    val split = rewrite(
      Map(
        csvKey("Venue") -> Map(
          "part-00000.csv" -> csvText(header, rows.take(10)),
          "part-00001.csv" -> csvText(header, rows.drop(10))
        )
      )
    )
    val (ok, _) = run(split)
    assertEquals(entry(ok, LoadTarget.NEPTUNE, "Venue", OutputFormat.CSV).dataFiles, 2)
    assertEquals(ok.refusal, None)
  }

  test("a COAUTHORED_WITH endpoint that is not a Researcher node of the run is refused") {
    val (header, rows) = csvLines(neptune("COAUTHORED_WITH"))
    val start = NeptuneCsv.parse(rows.head).toOption.get.head(1)
    val (rh, rrows) = csvLines(neptune("Researcher"))
    val kept = rrows.filterNot(_.startsWith(start + ","))
    assertEquals(kept.size, rrows.size - 1)
    val files = rewrite(Map(csvKey("Researcher") -> Map("part-00000.csv" -> csvText(rh, kept))))
    val r = refusedWith(files, RefusalCode.DANGLING_ENDPOINT)
    assert(r.refusal.get.contains(start), r.refusal)
  }

  test("COAUTHORED_WITH evidence: a missing edge-support record refuses the run") {
    val lines = jsonl("edge-support").split("\n").toVector
    val files = rewrite(
      Map(
        dynamoKey("edge-support") -> Map(
          "part-00000.jsonl" -> bytes(lines.drop(1).mkString("", "\n", "\n"))
        )
      )
    )
    val r = refusedWith(files, RefusalCode.COAUTHOR_EVIDENCE_MISMATCH)
    assert(r.refusal.get.contains("edge-support records"), r.refusal)
  }

  test(
    "COAUTHORED_WITH evidence: a support record of an edge that is not in the file refuses the run"
  ) {
    val (header, rows) = csvLines(neptune("COAUTHORED_WITH"))
    val id = rows.head.takeWhile(_ != ',')
    val support = jsonl("edge-support").split("\n").toVector
    val files = rewrite(
      Map(
        csvKey("COAUTHORED_WITH") -> Map("part-00000.csv" -> csvText(header, rows.tail)),
        dynamoKey("edge-support") -> Map(
          "part-00000.jsonl" -> bytes(support.mkString("", "\n", "\n"))
        )
      )
    )
    val r = refusedWith(files, RefusalCode.COAUTHOR_EVIDENCE_MISMATCH)
    assert(r.refusal.get.contains(id), r.refusal)
  }

  test("COAUTHORED_WITH evidence: a run without an edge-support entry cannot load the edges") {
    val m = loadManifest()
    val noSupport = m.copy(entries = m.entries.filterNot(e => e.name == "edge-support"))
    val r = refusedWith(
      realFiles.updated("_load-manifest.json", bytes(Contracts.write(noSupport).toOption.get)),
      RefusalCode.COAUTHOR_EVIDENCE_MISMATCH
    )
    assert(r.refusal.get.contains("no DYNAMODB JSON_LINES edge-support"))
  }

  test("a tampered COAUTHORED_WITH :ID is refused by the core cross-field check") {
    val (header, rows) = csvLines(neptune("COAUTHORED_WITH"))
    val id = rows.head.takeWhile(_ != ',')
    val tampered =
      rows.head.replaceFirst(id.takeRight(4), if (id.endsWith("0000")) "1111" else "0000")
    refusedWith(
      rewrite(
        Map(
          csvKey("COAUTHORED_WITH") -> Map(
            "part-00000.csv" -> csvText(header, tampered +: rows.tail)
          )
        )
      ),
      RefusalCode.CSV_INVALID
    )
  }

  test(
    "DynamoDB keys must equal the Neptune IDs: a work-topic link without its HAS_TOPIC row is refused"
  ) {
    val (header, rows) = csvLines(neptune("HAS_TOPIC"))
    val files =
      rewrite(Map(csvKey("HAS_TOPIC") -> Map("part-00000.csv" -> csvText(header, rows.tail))))
    refusedWith(files, RefusalCode.ID_SET_MISMATCH)
  }

  test(
    "AFFILIATED_WITH MENTION_MAPPING without an AUTHORED row from its researcher withholds the table only"
  ) {
    val (header, rows) = csvLines(neptune("AFFILIATED_WITH"))
    val cols = header.split(",").toVector
    val mi = cols.indexOf("joinMentionId:String")
    val si = cols.indexOf(":START_ID")
    val (ah, arows) = csvLines(neptune("AUTHORED"))
    val acols = ah.split(",").toVector
    val target = rows.indexWhere(_.contains(",MENTION_MAPPING,"))
    val cells = NeptuneCsv.parse(rows(target)).toOption.get.head
    // Another researcher's mention: a valid am-v1 ID with an AUTHORED row, but not from :START_ID.
    val foreign = arows
      .map(r => NeptuneCsv.parse(r).toOption.get.head)
      .find(a => a(1) != cells(si))
      .get(acols.indexOf("mentionId:String"))
    val changed = cells.updated(mi, foreign).map(NeptuneCsv.field).mkString(",")
    val files = rewrite(
      Map(
        csvKey("AFFILIATED_WITH") -> Map(
          "part-00000.csv" -> csvText(header, rows.updated(target, changed))
        )
      )
    )
    val (r, f) = run(files)
    val aff = entry(r, LoadTarget.NEPTUNE, "AFFILIATED_WITH", OutputFormat.CSV)
    assertEquals(aff.status, EntryStatus.WITHHELD)
    assert(aff.detail.startsWith("MENTION_MAPPING_UNSUPPORTED"), aff.detail)
    assertEquals(
      entry(r, LoadTarget.DYNAMODB, "affiliation-edges", OutputFormat.JSON_LINES).status,
      EntryStatus.WITHHELD
    )
    assertEquals(
      entry(r, LoadTarget.NEPTUNE, "AUTHORED", OutputFormat.CSV).status,
      EntryStatus.LOADED
    )
    assert(
      !f.objects.keys("test-graph", "graph/neptune-load/").exists(_.contains("AFFILIATED_WITH"))
    )
  }

  // ---- review round 8 finding 11: both sides of an ID pair ------------------------------------

  test("a Neptune layout without its DynamoDB table, or the table without its layout, is refused") {
    val m = loadManifest()
    def without(p: LoadEntry => Boolean) = realFiles.updated(
      "_load-manifest.json",
      bytes(Contracts.write(m.copy(entries = m.entries.filterNot(p))).toOption.get)
    )
    val noLinks = refusedWith(
      without(e => e.name == "work-topic-links" && e.format == OutputFormat.JSON_LINES),
      RefusalCode.ID_SET_MISMATCH
    )
    assert(noLinks.refusal.get.contains("no DYNAMODB JSON_LINES work-topic-links"), noLinks.refusal)
    val noLayout = refusedWith(
      without(e => e.name == "HAS_TOPIC" && e.format == OutputFormat.CSV),
      RefusalCode.ID_SET_MISMATCH
    )
    assert(noLayout.refusal.get.contains("no NEPTUNE CSV HAS_TOPIC"), noLayout.refusal)
    refusedWith(
      without(e => e.name == "affiliation-edges" && e.format == OutputFormat.JSON_LINES),
      RefusalCode.ID_SET_MISMATCH
    )
  }

  // ---- review round 8 finding 10: object and manifest reads ------------------------------------

  test("transient object and manifest read errors are retried; the load still completes") {
    val f = seeded()
    f.objects.failNext("get", 2, StorageError.Transient("get", "SlowDown"))
    val s = new RecordingSleeper
    val r = loader(f, sleeper = s).load(location, fullInputs)
    assertEquals(r.status, RunStatus.COMPLETED, r.refusal.toString)
    assertEquals(s.slept.take(2), Vector(100L, 200L))
    val g = seeded()
    g.objects.failNext("head", 1, StorageError.Transient("head", "503"))
    g.objects.failNext("list", 1, StorageError.Transient("list", "503"))
    assertEquals(loader(g).load(location, fullInputs).status, RunStatus.COMPLETED)
  }

  test("a permanent object read error refuses the run with the error's message, not silently") {
    val f = seeded()
    f.objects.failNext("get", 1, StorageError.Invalid("AccessDenied on the manifest"))
    val r = loader(f).load(location, fullInputs)
    assertEquals(r.status, RunStatus.REFUSED)
    assert(r.refusal.exists(x => x.startsWith("STORAGE_FAILURE") && x.contains("AccessDenied")), r)
    assertEquals(f.mutations, 0)
    // A data file read (after the two manifests and the first listings) is reported the same way.
    val g = seeded()
    g.objects.failNext("head", 1, StorageError.Invalid("AccessDenied on a part file"))
    val r2 = loader(g).load(location, fullInputs)
    assert(r2.refusal.exists(_.contains("AccessDenied on a part file")), r2.refusal)
    assertEquals(g.mutations, 0)
  }
}
