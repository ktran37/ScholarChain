package org.scholarchain.entityresolution.review

import java.io.{ByteArrayOutputStream, PrintStream}
import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import java.time.Instant

import TestSupport.root

/** P5-WO-42: validator version `review-label-validator/1` (recorded separately from the artifact
  * `toolVersion`) and split manifest `entity-work-grouped-split/6`, which records it in the field
  * `labelValidatorVersion`. Synthetic TEST-ONLY labels in temporary directories; the committed
  * review-queue/ files are read, never written.
  */
class ValidatorVersionSpec extends munit.FunSuite {

  private val queuePath = root.resolve("modules/entity-resolution/review-queue/review-queue.jsonl")
  private lazy val queue = QueueIO.read(Files.readString(queuePath)).toOption.get
  private def read(p: Path) = Files.readString(p, StandardCharsets.UTF_8)
  private def sha(t: String) = SourceRecords.sha256(t.getBytes(StandardCharsets.UTF_8))

  private lazy val dir = Files.createTempDirectory("er-p5wo42")
  private lazy val labelsPath: Path = {
    val p = dir.resolve("TEST-ONLY-labels.csv")
    Files.writeString(p, TestOnlySyntheticLabels.csv(queue))
    p
  }

  // the CLIs print with scala.Console (println), which System.setOut does not redirect
  private def withStdout[T](f: => T): (T, String) = {
    val buf = new ByteArrayOutputStream()
    val ps = new PrintStream(buf, true, "UTF-8")
    val r = scala.Console.withOut(ps)(f)
    ps.flush()
    (r, buf.toString("UTF-8"))
  }

  private def labelsOf(text: String): Vector[Label] =
    LabelFile
      .validateWith(text, queue, Instant.now(), TestSupport.AllowTestOnly)
      .toOption
      .get
      .accepted

  /** Recomputes `manifestSha256` over the body, as an edited manifest must be to reach `verify`. */
  private def rehash(obj: ujson.Obj)(edit: ujson.Obj => Unit): ujson.Obj = {
    val body = ujson.Obj.from(obj.value.toSeq.filterNot(_._1 == "manifestSha256"))
    edit(body)
    ujson.Obj.from(body.value.toSeq :+ ("manifestSha256" -> ujson.Str(sha(ujson.write(body)))))
  }

  private def writeManifest(name: String, m: ujson.Obj): Path = {
    val p = dir.resolve(name)
    Files.writeString(p, ujson.write(m, indent = 2) + "\n", StandardCharsets.UTF_8)
    p
  }

  // ---- identifiers -----------------------------------------------------------------------------

  test("the validator identifier is review-label-validator/1 and the split version is /6") {
    assertEquals(LabelFile.ValidatorVersion, "review-label-validator/1")
    assertEquals(SplitDesign.Version, "entity-work-grouped-split/6")
    // the artifact tool version is a different identifier and is not changed by this work order
    assertEquals(QueueBuilder.ToolVersion, "er-review-tooling/1")
  }

  // ---- writer and reader (library level) -------------------------------------------------------

  test("round trip: a v6 manifest records labelValidatorVersion after labelsSha256 and verifies") {
    val labels = labelsOf(read(labelsPath))
    val a = SplitDesign.assign(labels, queue)
    val m = SplitDesign.manifest(a, labels, "qsha", "lsha", queue = queue)
    assertEquals(m("splitVersion").str, "entity-work-grouped-split/6")
    assertEquals(m("labelValidatorVersion").str, "review-label-validator/1")
    val keys = m.obj.keys.toVector
    assertEquals(keys.indexOf("labelValidatorVersion"), keys.indexOf("labelsSha256") + 1)
    val back = ujson.read(ujson.write(m, indent = 2))
    assertEquals(SplitDesign.verify(back, labels, queue, "lsha", "qsha"), Vector.empty[String])
    assertEquals(SplitDesign.validatorVersionOf(back), "review-label-validator/1")
  }

  test(
    "v6 differs from the v5 writer output only in splitVersion, labelValidatorVersion and the hash"
  ) {
    val labels = labelsOf(read(labelsPath))
    val a = SplitDesign.assign(labels, queue)
    val v6 = SplitDesign.manifest(a, labels, "qsha", "lsha", queue = queue)
    val v5 = SplitDesign.manifest(
      a,
      labels,
      "qsha",
      "lsha",
      queue = queue,
      splitVersion = "entity-work-grouped-split/5"
    )
    assert(!v5.obj.contains("labelValidatorVersion"), "a v5 writer must not record a validator")
    val drop = Set("splitVersion", "labelValidatorVersion", "manifestSha256")
    def strip(o: ujson.Obj) = ujson.write(ujson.Obj.from(o.value.toSeq.filterNot(k => drop(k._1))))
    assertEquals(strip(v5), strip(v6))
    assertEquals(v5("assignments"), v6("assignments"))
    assertEquals(v5("labelsSha256"), v6("labelsSha256"))
  }

  test("v5 manifests stay readable: they verify and report 'validator version not recorded'") {
    val labels = labelsOf(read(labelsPath))
    val a = SplitDesign.assign(labels, queue)
    val v5 = SplitDesign.manifest(
      a,
      labels,
      "qsha",
      "lsha",
      queue = queue,
      splitVersion = "entity-work-grouped-split/5"
    )
    val back = ujson.read(ujson.write(v5))
    assertEquals(SplitDesign.verify(back, labels, queue, "lsha", "qsha"), Vector.empty[String])
    assertEquals(SplitDesign.validatorVersionOf(back), "validator version not recorded")
  }

  test("v6 requires labelValidatorVersion: a re-hashed v6 without it is refused") {
    val labels = labelsOf(read(labelsPath))
    val a = SplitDesign.assign(labels, queue)
    val v6 = SplitDesign.manifest(a, labels, "qsha", "lsha", queue = queue)
    val missing = rehash(v6)(o => { o.value.remove("labelValidatorVersion"); () })
    val problems = SplitDesign.verify(missing, labels, queue, "lsha", "qsha")
    assert(
      problems.exists(
        _.contains("'labelValidatorVersion' is required for entity-work-grouped-split/6")
      ),
      problems.toString
    )
  }

  test("v6 with a wrong validator version is reported; nothing else is reported") {
    val labels = labelsOf(read(labelsPath))
    val a = SplitDesign.assign(labels, queue)
    val v6 = SplitDesign.manifest(a, labels, "qsha", "lsha", queue = queue)
    val wrong = rehash(v6)(_("labelValidatorVersion") = "review-label-validator/0")
    val problems = SplitDesign.verify(wrong, labels, queue, "lsha", "qsha")
    assertEquals(
      problems,
      Vector(
        "split manifest labelValidatorVersion 'review-label-validator/0' is not the validator version 'review-label-validator/1' this tool implements"
      )
    )
  }

  test("a v5 manifest that records a validator version is refused") {
    val labels = labelsOf(read(labelsPath))
    val a = SplitDesign.assign(labels, queue)
    val v6 = SplitDesign.manifest(a, labels, "qsha", "lsha", queue = queue)
    val v5WithField = rehash(v6)(_("splitVersion") = "entity-work-grouped-split/5")
    val problems = SplitDesign.verify(v5WithField, labels, queue, "lsha", "qsha")
    assert(
      problems.exists(_.contains("'labelValidatorVersion' is not defined for splitVersion")),
      problems.toString
    )
  }

  // ---- CLI --------------------------------------------------------------------------------------

  private def freezeV6(): Path = {
    val out = dir.resolve("TEST-ONLY-split-v6.json")
    val args = Vector(
      "freeze-split",
      "--queue",
      queuePath.toString,
      "--labels",
      labelsPath.toString,
      "--out",
      out.toString
    )
    assertEquals(TestSupport.cli(args), 0)
    out
  }

  private def checkSplit(manifest: Path): (Int, String) =
    withStdout(
      TestSupport.cli(
        Vector(
          "check-split",
          "--queue",
          queuePath.toString,
          "--labels",
          labelsPath.toString,
          "--manifest",
          manifest.toString
        )
      )
    )

  test("freeze-split writes v6 with the validator field, and check-split verifies and reports it") {
    val out = freezeV6()
    val m = ujson.read(read(out))
    assertEquals(m("splitVersion").str, "entity-work-grouped-split/6")
    assertEquals(m("labelValidatorVersion").str, "review-label-validator/1")
    val (code, stdout) = checkSplit(out)
    assertEquals(code, 0, stdout)
    assert(stdout.contains("labelValidatorVersion: review-label-validator/1"), stdout)
    assert(stdout.contains("split verified"), stdout)
  }

  test("check-split reads a v5 manifest (no validator field) and reports it as not recorded") {
    val v6 = ujson.read(read(freezeV6())).obj
    val v5 = rehash(ujson.Obj.from(v6.toSeq))(o => {
      o.value.remove("labelValidatorVersion")
      o("splitVersion") = "entity-work-grouped-split/5"
      ()
    })
    val p = writeManifest("TEST-ONLY-split-v5.json", v5)
    val (code, stdout) = checkSplit(p)
    assertEquals(code, 0, stdout)
    assert(stdout.contains("labelValidatorVersion: validator version not recorded"), stdout)
  }

  test(
    "check-split refuses a re-hashed v6 manifest without the field, and one with a wrong value"
  ) {
    val v6 = ujson.Obj.from(ujson.read(read(freezeV6())).obj.toSeq)
    val missing = rehash(v6)(o => { o.value.remove("labelValidatorVersion"); () })
    val (c1, s1) = checkSplit(writeManifest("TEST-ONLY-split-missing.json", missing))
    assertEquals(c1, 1, s1)
    assert(s1.contains("'labelValidatorVersion' is required"), s1)
    val wrong = rehash(v6)(_("labelValidatorVersion") = "review-label-validator/0")
    val (c2, s2) = checkSplit(writeManifest("TEST-ONLY-split-wrong.json", wrong))
    assertEquals(c2, 1, s2)
    assert(s2.contains("labelValidatorVersion 'review-label-validator/0' is not the validator"), s2)
  }

  test("validate-labels prints validatorVersion separately and never the artifact toolVersion") {
    val (code, stdout) = withStdout(
      TestSupport.cli(
        Vector(
          "validate-labels",
          "--queue",
          queuePath.toString,
          "--labels",
          labelsPath.toString
        )
      )
    )
    assertEquals(code, 0, stdout)
    assert(stdout.contains("validatorVersion=review-label-validator/1"), stdout)
    assert(!stdout.contains("er-review-tooling"), stdout)
  }

  // ---- what review-label-validator/1 accepts today (characterization, documented in README) ----

  private val now = Instant.parse("2026-11-06T12:00:00Z")
  private def entry(id: String) =
    QueueEntry(
      id,
      Task.WORK_RESOLUTION,
      "A:" + id,
      "B:" + id,
      false,
      true,
      Vector.empty,
      Vector.empty
    )
  private val tinyQueue = Vector(entry("p1"), entry("p2"), entry("p3"), entry("p4"), entry("p5"))
  private def csvRows(rows: String*) =
    (LabelFile.Header.mkString(",") +: rows).mkString("\n") + "\n"
  private def accepted(row: String): Boolean =
    LabelFile.validate(csvRows(row), tinyQueue, now).toOption.get.accepted.size == 1

  test(
    "date/time rule: Instant or OffsetDateTime is accepted; a missing offset, a date only, a future instant is not"
  ) {
    assert(accepted("p1,MATCH,Jane Doe,2026-11-05T10:00:00Z,SINGLE_REVIEWER,"))
    assert(accepted("p1,MATCH,Jane Doe,2026-11-05T10:00:00+01:00,SINGLE_REVIEWER,"))
    assert(
      accepted("p1,MATCH,Jane Doe,2026-11-06T12:00:00Z,SINGLE_REVIEWER,"),
      "equal to now is not future"
    )
    assert(!accepted("p1,MATCH,Jane Doe,2026-11-05T10:00:00,SINGLE_REVIEWER,"), "no offset")
    assert(!accepted("p1,MATCH,Jane Doe,2026-11-05,SINGLE_REVIEWER,"), "date only")
    assert(!accepted("p1,MATCH,Jane Doe,2026-11-06T12:00:01Z,SINGLE_REVIEWER,"), "future")
  }

  test("adjudicationStatus must be exactly one of SINGLE_REVIEWER, ADJUDICATED, DISPUTED") {
    assertEquals(LabelFile.AdjudicationStatuses, Set("SINGLE_REVIEWER", "ADJUDICATED", "DISPUTED"))
    assert(accepted("p1,MATCH,Jane Doe,2026-11-05T10:00:00Z,ADJUDICATED,"))
    assert(accepted("p1,MATCH,Jane Doe,2026-11-05T10:00:00Z,DISPUTED,"))
    assert(!accepted("p1,MATCH,Jane Doe,2026-11-05T10:00:00Z,adjudicated,"), "case-sensitive")
    assert(!accepted("p1,MATCH,Jane Doe,2026-11-05T10:00:00Z,,"))
  }

  test("label grammar: exact MATCH, NON_MATCH or UNSURE; suggestion values are never labels") {
    assert(!accepted("p1,match,Jane Doe,2026-11-05T10:00:00Z,SINGLE_REVIEWER,"), "case-sensitive")
    assert(!accepted("p1,LIKELY_NON_MATCH,Jane Doe,2026-11-05T10:00:00Z,SINGLE_REVIEWER,"))
    assert(accepted("p1,UNSURE,Jane Doe,2026-11-05T10:00:00Z,SINGLE_REVIEWER,"))
  }

  test(
    "reviewer rule: a real name containing a tool-like word is accepted; a whole placeholder is refused"
  ) {
    assert(accepted("p1,MATCH,Anna Mistral,2026-11-05T10:00:00Z,SINGLE_REVIEWER,"))
    assert(accepted("p1,MATCH,Na Kim,2026-11-05T10:00:00Z,SINGLE_REVIEWER,"))
    assert(!accepted("p1,MATCH,n/a,2026-11-05T10:00:00Z,SINGLE_REVIEWER,"))
    assert(!accepted("p1,MATCH,Claude,2026-11-05T10:00:00Z,SINGLE_REVIEWER,"))
    assert(!accepted("p1,MATCH,Jane Doe Synthetic,2026-11-05T10:00:00Z,SINGLE_REVIEWER,"))
  }
}
