package org.scholarchain.entityresolution.review

import java.nio.file.{Files, Path}

import org.scholarchain.core.*

import TestSupport.root

class CandidateRecallToolSpec extends munit.FunSuite {
  private def res(name: String): Vector[String] = {
    val in = getClass.getClassLoader.getResourceAsStream("phase4-sample/" + name)
    try new String(in.readAllBytes(), "UTF-8").linesIterator.toVector
    finally in.close()
  }
  private lazy val workLines = res("selected-works.jsonl")
  private lazy val candLines = res("match-candidates.jsonl")
  private lazy val works = workLines.map(l => Contracts.read[WorkRecord](l).toOption.get)
  private lazy val cands = candLines.map(l => Contracts.read[MatchCandidate](l).toOption.get)

  private def refOf(m: AuthorMention): String = {
    val w = works.find(_.workId == m.workId).get
    s"${w.source}:${w.sourceRecordId}#${m.ordinal + 1}"
  }
  private val allMentions = () => works.flatMap(_.authors)
  private def mentionById(id: String) = allMentions().find(_.mentionId == id).get

  private def entry(id: String, a: String, b: String, t: Task = Task.RESEARCHER_IDENTITY) =
    QueueEntry(id, t, a, b, false, true, Vector.empty, Vector.empty)
  private def gold(id: String, t: Task = Task.RESEARCHER_IDENTITY, sp: Split = Split.HELD_OUT) =
    Assignment(id, t, sp, "k", Vector.empty, LabelValue.MATCH)

  test(
    "a labelled MATCH pair that Phase 4 blocking proposed is recalled; one it did not is missed"
  ) {
    val c = cands.find(_.kind == MatchCandidateKind.RESEARCHER_MENTION).get
    val hit = entry("p-hit", refOf(mentionById(c.leftId)), refOf(mentionById(c.rightId)))
    val pairs = cands
      .filter(_.kind == MatchCandidateKind.RESEARCHER_MENTION)
      .map(x => (x.leftId, x.rightId))
      .toSet
    // two mentions of different works that are not a candidate
    val ms = allMentions()
    val (x, y) = (for (
      a <- ms; b <- ms
      if a.mentionId < b.mentionId && a.workId != b.workId && !pairs((a.mentionId, b.mentionId))
    ) yield (a, b)).head
    val miss = entry("p-miss", refOf(x), refOf(y))
    val same = entry("p-same", refOf(x), refOf(x))
    val nowhere = entry("p-gone", "DBLP:no/such#1", refOf(x))
    val es = Vector(hit, miss, same, nowhere).map(e => e.pairId -> e).toMap
    val rep = CandidateRecallTool
      .measure(es.keys.toVector.sorted.map(gold(_)), es, workLines, candLines)
      .toOption
      .get
    val s = rep("results")("HELD_OUT")("RESEARCHER_IDENTITY")
    assertEquals(s("goldMatchPairs").num.toInt, 4)
    assertEquals(s("endpointNotInWorks").num.toInt, 1)
    assertEquals(s("collapsedSameId").num.toInt, 1)
    assertEquals(s("evaluated").num.toInt, 2)
    assertEquals(s("recalled").num.toInt, 1)
    assertEquals(s("candidateGenerationRecall")("numerator").num.toInt, 1)
    assertEquals(s("candidateGenerationRecall")("denominator").num.toInt, 2)
    assertEquals(s("missedPairIds").arr.map(_.str).toVector, Vector("p-miss"))
    assert(s("recalledByBlockType").obj.nonEmpty)
    // empty strata are null, not 0
    val w = rep("results")("CALIBRATION")("WORK_RESOLUTION")
    assertEquals(w("candidateGenerationRecall")("value"), ujson.Null)
  }

  test("WORK candidates are looked up by Phase 4 work id") {
    val c = cands.find(_.kind == MatchCandidateKind.WORK).get
    def ref(id: String) = {
      val w = works.find(_.workId == id).get; s"${w.source}:${w.sourceRecordId}"
    }
    val e = entry("w-hit", ref(c.leftId), ref(c.rightId), Task.WORK_RESOLUTION)
    val rep = CandidateRecallTool
      .measure(
        Vector(gold("w-hit", Task.WORK_RESOLUTION)),
        Map(e.pairId -> e),
        workLines,
        candLines
      )
      .toOption
      .get
    val s = rep("results")("HELD_OUT")("WORK_RESOLUTION")
    assertEquals((s("evaluated").num.toInt, s("recalled").num.toInt), (1, 1))
  }

  test("P5-WO-29 F9: one source record with two workIds refuses the works export") {
    val w0 = works.head
    val other = workLines.head.replace(w0.workId, w0.workId + "-other")
    // the contract reader already refuses a workId that is not derived from sourceRecordId, so the
    // end-to-end refusal is the validator's; the conflict check itself is exercised directly below
    CandidateRecallTool.measure(Vector.empty, Map.empty, workLines :+ other, candLines) match {
      case Left(msg) => assert(msg.contains("INCONSISTENT_RECORD"), msg)
      case Right(_)  => fail("a workId that is not derived from sourceRecordId must be refused")
    }
    // review round 12 item 2: the conflict check names the conflict
    CandidateRecallTool.sameRecordSameWork(
      Vector(w0, w0.copy(workId = w0.workId + "-other"))
    ) match {
      case Left(msg) => assert(msg.contains("appears with different workIds"), msg)
      case Right(_)  => fail("two workIds for one sourceRecordId must be refused")
    }
    assert(CandidateRecallTool.sameRecordSameWork(Vector(w0, w0)).isRight)
    // an identical repeated line names the same work and is not a conflict
    assert(
      CandidateRecallTool
        .measure(Vector.empty, Map.empty, workLines :+ workLines.head, candLines)
        .isRight
    )
  }

  test("P5-WO-29 round 12 item 3: one workId with two author lists refuses the works export") {
    // drop the LAST author so the remaining ordinals stay contiguous and the line still reads
    val (w, i) = works.zipWithIndex.find(_._1.authors.size >= 2).get
    val changed = ujson.read(workLines(i))
    changed("authors").arr.remove(changed("authors").arr.size - 1)
    val conflicting = workLines :+ ujson.write(changed)
    CandidateRecallTool.measure(Vector.empty, Map.empty, conflicting, candLines) match {
      case Left(msg) => assert(msg.contains("appears with different author lists"), msg)
      case Right(_)  => fail(s"two author lists for ${w.workId} must be refused")
    }
    // the same work written twice with one author list is still accepted
    assert(
      CandidateRecallTool
        .measure(Vector.empty, Map.empty, workLines :+ workLines(i), candLines)
        .isRight
    )
  }

  test("tab-prefixed export lines and a bad line are handled") {
    val keyed = candLines.map("k\t" + _.trim)
    assert(
      CandidateRecallTool.measure(Vector.empty, Map.empty, workLines.map("k\t" + _), keyed).isRight
    )
    assert(
      CandidateRecallTool.measure(Vector.empty, Map.empty, workLines :+ "{broken", candLines).isLeft
    )
  }

  test(
    "the command refuses an output directory inside review-queue and reports on TEST-ONLY labels"
  ) {
    val queuePath = root.resolve("modules/entity-resolution/review-queue/review-queue.jsonl")
    val queue = QueueIO.read(Files.readString(queuePath)).toOption.get
    val dir = Files.createTempDirectory("er-cr")
    val labels = dir.resolve("TEST-ONLY-labels.csv")
    Files.writeString(labels, TestOnlySyntheticLabels.csv(queue))
    val split = dir.resolve("TEST-ONLY-split.json")
    assertEquals(
      TestSupport.cli(
        Vector(
          "freeze-split",
          "--queue",
          queuePath.toString,
          "--labels",
          labels.toString,
          "--out",
          split.toString
        )
      ),
      0
    )
    val d = root.resolve("modules/entity-resolution/src/test/resources/phase4-sample")
    def args(out: Path) = Vector(
      "candidate-recall",
      "--queue",
      queuePath.toString,
      "--labels",
      labels.toString,
      "--split-manifest",
      split.toString,
      "--works",
      d.resolve("selected-works.jsonl").toString,
      "--match-candidates",
      d.resolve("match-candidates.jsonl").toString,
      "--out-dir",
      out.toString
    )
    assertEquals(TestSupport.cli(args(dir.resolve("review-queue").resolve("x"))), 1)
    val out = dir.resolve("out")
    assertEquals(TestSupport.cli(args(out)), 0)
    val j = ujson.read(Files.readString(out.resolve("candidate-recall-report.json")))
    // the report counts the fixture's match-candidates lines (derived, not hard-coded)
    assertEquals(j("matchCandidates").num.toInt, candLines.count(_.trim.nonEmpty))
    assert(j("results")("HELD_OUT").obj.contains("RESEARCHER_IDENTITY"))
    // P5-WO-29 F2: the report names the path and sha256 of every input it was computed from
    val inputs = j("inputs")
    def sha(text: String) = Hashing.textHash(text)
    assertEquals(inputs("queue")("path").str, queuePath.toString)
    assertEquals(inputs("queue")("sha256").str, sha(Files.readString(queuePath)))
    assertEquals(inputs("labels")("path").str, labels.toString)
    assertEquals(inputs("labels")("sha256").str, sha(Files.readString(labels)))
    assertEquals(inputs("splitManifest")("path").str, split.toString)
    assertEquals(inputs("splitManifest")("sha256").str, sha(Files.readString(split)))
    assertEquals(
      inputs("works")("sha256").str,
      sha(Files.readString(d.resolve("selected-works.jsonl")))
    )
    assertEquals(
      inputs("matchCandidates")("sha256").str,
      sha(Files.readString(d.resolve("match-candidates.jsonl")))
    )
    assertEquals(inputs("runManifest"), ujson.Null) // UNBOUND: no --run-dir was given
    // review round 12 item 7: the report names the path it is written to
    assertEquals(
      j("reportPath").str,
      out.resolve("candidate-recall-report.json").toString
    )
    assertEquals(TestSupport.cli(args(out)), 0) // idempotent
  }

  test("P5-WO-29 round 14 F5: a WORK record id that ends with #digits is found, not stripped") {
    val w0 = works.head
    val newRec = w0.sourceRecordId + "#7"
    val newId = StableIds.workId(w0.source.id, newRec).toOption.get
    val edited = ujson.read(workLines.head)
    edited("sourceRecordId") = newRec
    edited("workId") = newId
    edited("provenance")("sourceRecordId") = newRec
    // the author mention ids are derived from the work id and the ordinal
    edited("authors").arr.foreach { a =>
      a("mentionId") = StableIds.mentionId(newId, a("ordinal").num.toInt).toOption.get
    }
    val other = works.find(_.workId != w0.workId).get
    val e = entry(
      "w-hash",
      s"${w0.source}:$newRec",
      s"${other.source}:${other.sourceRecordId}",
      Task.WORK_RESOLUTION
    )
    val rep = CandidateRecallTool
      .measure(
        Vector(gold("w-hash", Task.WORK_RESOLUTION)),
        Map(e.pairId -> e),
        workLines.updated(0, ujson.write(edited)),
        candLines
      )
      .fold(m => fail(m), identity)
    val s = rep("results")("HELD_OUT")("WORK_RESOLUTION")
    assertEquals(s("endpointNotInWorks").num.toInt, 0)
    assertEquals(s("evaluated").num.toInt, 1)
  }

  test(
    "P5-WO-29 round 14 F6: a reversed MatchCandidate is refused, and a reversed labelled pair is found"
  ) {
    val c = cands.find(_.kind == MatchCandidateKind.RESEARCHER_MENTION).get
    // the constructor refuses a candidate that is not in canonical order (leftId < rightId)
    intercept[ContractViolationException](c.copy(leftId = c.rightId, rightId = c.leftId))
    // the reader refuses the same line written in reverse order
    val reversed = ujson.read(candLines.find(_.contains(c.leftId)).get)
    val l = reversed("leftId")
    reversed("leftId") = reversed("rightId")
    reversed("rightId") = l
    assert(Contracts.read[MatchCandidate](ujson.write(reversed)).isLeft)
    // a labelled pair written in the reverse orientation is still recalled (the lookup normalises)
    val rev = entry("p-rev", refOf(mentionById(c.rightId)), refOf(mentionById(c.leftId)))
    val rep = CandidateRecallTool
      .measure(
        Vector(gold("p-rev")),
        Map(rev.pairId -> rev),
        workLines,
        candLines
      )
      .toOption
      .get
    val s = rep("results")("HELD_OUT")("RESEARCHER_IDENTITY")
    assertEquals((s("evaluated").num.toInt, s("recalled").num.toInt), (1, 1))
  }

  test("P5-WO-29 round 15 F2: a 10-digit researcher suffix is a record id, not an exception") {
    val c = cands.find(_.kind == MatchCandidateKind.RESEARCHER_MENTION).get
    val a = refOf(mentionById(c.leftId))
    val big = a.substring(0, a.lastIndexOf('#')) + "#12345678901"
    val e = entry("p-big", big, refOf(mentionById(c.rightId)))
    val rep = CandidateRecallTool
      .measure(Vector(gold("p-big")), Map(e.pairId -> e), workLines, candLines)
      .fold(m => fail(m), identity)
    val s = rep("results")("HELD_OUT")("RESEARCHER_IDENTITY")
    assertEquals(s("endpointNotInWorks").num.toInt, 1)
  }

  /** A cross-source duplicate of winner `i`: another source's record of the same work. It has the
    * same DOI, so the same workId and the same mention IDs, and its record id is not in the winners
    * export. Returns (its sourceRecordId, its JSON line).
    */
  private def crossSourceLoser(i: Int): (String, String) = {
    val rec = "crossref-dup-" + works(i).sourceRecordId
    val json = ujson.read(workLines(i))
    json("source") = "crossref"
    json("sourceRecordId") = rec
    json("provenance")("sourceDataset") = "crossref"
    json("provenance")("sourceRecordId") = rec
    (rec, ujson.write(json))
  }

  test(
    "P5-WO-30 regression: the all-source lookup resolves a loser the winners export omits, and the winners-only default is unchanged"
  ) {
    val i = works.indexWhere(w => w.doi.isDefined && w.authors.nonEmpty)
    val w0 = works(i)
    val (rec, loserLine) = crossSourceLoser(i)
    val loserRef = s"CROSSREF:$rec#1"
    // (a) one endpoint is the loser, which the winners export does not hold; the other is a mention
    // of a different work, so the two IDs differ and the pair is evaluated
    val otherWork = works.find(w => w.workId != w0.workId && w.authors.nonEmpty).get
    val cross = entry("p-cross", loserRef, refOf(otherWork.authors.head))
    // (b) the winner's first author and the loser's first author are one mention ID (same DOI, same
    // ordinal): one Phase 4 ID for both sides, so the pair is COLLAPSED and leaves the denominator
    val collapse = entry("p-collapse", refOf(w0.authors.head), loserRef)
    val es = Vector(cross, collapse).map(e => e.pairId -> e).toMap
    val gs = Vector(gold("p-cross"), gold("p-collapse"))
    val allSource = workLines :+ loserLine

    val rep = CandidateRecallTool
      .measure(gs, es, workLines, candLines, Some(allSource))
      .fold(m => fail(m), identity)
    val s = rep("results")("HELD_OUT")("RESEARCHER_IDENTITY")
    assertEquals(s("goldMatchPairs").num.toInt, 2)
    assertEquals(s("endpointNotInWorks").num.toInt, 0)
    assertEquals(s("collapsedSameId").num.toInt, 1)
    assertEquals(s("evaluated").num.toInt, 1)

    // (c) without the option the winners export is the lookup: in each of the two pairs one side (the
    // loser) is missing, so the count of pairs with a missing side is 2 and the missing sides are 2
    val old = CandidateRecallTool
      .measure(gs, es, workLines, candLines)
      .fold(m => fail(m), identity)
    val t = old("results")("HELD_OUT")("RESEARCHER_IDENTITY")
    assertEquals(t("endpointNotInWorks").num.toInt, 2)
    assertEquals(t("collapsedSameId").num.toInt, 0)
    assertEquals(t("evaluated").num.toInt, 0)
    assertEquals(t("endpointNotInWorksByReason")("recordNotInLookup").num.toInt, 2)
  }

  test("P5-WO-30: a winners record that the all-source stream does not hold is refused") {
    val (_, loserLine) = crossSourceLoser(works.indexWhere(_.doi.isDefined))
    CandidateRecallTool.measure(
      Vector.empty,
      Map.empty,
      workLines :+ loserLine,
      candLines,
      Some(workLines)
    ) match {
      case Left(msg) => assert(msg.contains("all-source"), msg)
      case Right(_)  => fail("a winners record missing from the all-source stream must be refused")
    }
  }

  test("P5-WO-30: candidate-recall --all-source-works names the all-source input and uses it") {
    val queuePath = root.resolve("modules/entity-resolution/review-queue/review-queue.jsonl")
    val queue = QueueIO.read(Files.readString(queuePath)).toOption.get
    val dir = Files.createTempDirectory("er-cr-all")
    val labels = dir.resolve("TEST-ONLY-labels.csv")
    Files.writeString(labels, TestOnlySyntheticLabels.csv(queue))
    val split = dir.resolve("TEST-ONLY-split.json")
    assertEquals(
      TestSupport.cli(
        Vector(
          "freeze-split",
          "--queue",
          queuePath.toString,
          "--labels",
          labels.toString,
          "--out",
          split.toString
        )
      ),
      0
    )
    val d = root.resolve("modules/entity-resolution/src/test/resources/phase4-sample")
    val (_, loserLine) = crossSourceLoser(works.indexWhere(_.doi.isDefined))
    val allSource = dir.resolve("all-source-works.jsonl")
    Files.writeString(allSource, (workLines :+ loserLine).mkString("", "\n", "\n"))
    def args(out: Path, extra: Vector[String]) = Vector(
      "candidate-recall",
      "--queue",
      queuePath.toString,
      "--labels",
      labels.toString,
      "--split-manifest",
      split.toString,
      "--works",
      d.resolve("selected-works.jsonl").toString,
      "--match-candidates",
      d.resolve("match-candidates.jsonl").toString,
      "--out-dir",
      out.toString
    ) ++ extra
    val withAll = dir.resolve("with-all-source")
    assertEquals(
      TestSupport.cli(args(withAll, Vector("--all-source-works", allSource.toString))),
      0
    )
    val j1 = ujson.read(Files.readString(withAll.resolve("candidate-recall-report.json")))
    assertEquals(j1("lookupSource").str, "allSource")
    assertEquals(j1("inputs")("allSourceWorks")("path").str, allSource.toString)
    assertEquals(
      j1("inputs")("allSourceWorks")("sha256").str,
      Hashing.textHash(Files.readString(allSource))
    )
    val winnersOnly = dir.resolve("winners-only")
    assertEquals(TestSupport.cli(args(winnersOnly, Vector.empty)), 0)
    val j2 = ujson.read(Files.readString(winnersOnly.resolve("candidate-recall-report.json")))
    assertEquals(j2("lookupSource").str, "winners")
    assertEquals(j2("inputs")("allSourceWorks"), ujson.Null)
  }

  /** Review fix A(2): the endpoint result of a loser pair is the result of the lookup that was
    * used. With the all-source lookup the loser resolves; with the winners lookup it is missing, by
    * reason. A measure() that ignores the lookup but still reports `allSource` fails the all-source
    * assertions below.
    */
  test("review fix A(2): the endpoint result comes from the lookup the report names") {
    val i = works.indexWhere(w => w.doi.isDefined && w.authors.nonEmpty)
    val w0 = works(i)
    val (rec, loserLine) = crossSourceLoser(i)
    val loserRef = s"CROSSREF:$rec#1"
    val otherWork = works.find(w => w.workId != w0.workId && w.authors.nonEmpty).get
    val e = entry("p-lookup", loserRef, refOf(otherWork.authors.head))
    val gs = Vector(gold("p-lookup"))
    val es = Map(e.pairId -> e)
    val allSource = workLines :+ loserLine
    val withAll = CandidateRecallTool
      .measure(gs, es, workLines, candLines, Some(allSource))
      .fold(m => fail(m), identity)
    val winners = CandidateRecallTool
      .measure(gs, es, workLines, candLines)
      .fold(m => fail(m), identity)
    val a = withAll("results")("HELD_OUT")("RESEARCHER_IDENTITY")
    val b = winners("results")("HELD_OUT")("RESEARCHER_IDENTITY")
    // all-source: the loser resolves, so the pair is evaluated and nothing is missing
    assertEquals(withAll("lookupSource").str, "allSource")
    assertEquals(withAll("allSourceRecords").num.toInt, allSource.size)
    assertEquals(a("endpointNotInWorks").num.toInt, 0)
    assertEquals(a("endpointNotInWorksByReason").obj.size, 0)
    assertEquals(a("endpointNotInWorksPairs").arr.size, 0)
    assertEquals(a("evaluated").num.toInt, 1)
    // winners: the same pair is missing on the loser side, by reason
    assertEquals(winners("lookupSource").str, "winners")
    assertEquals(winners("allSourceRecords"), ujson.Null)
    assertEquals(b("endpointNotInWorks").num.toInt, 1)
    assertEquals(b("endpointNotInWorksByReason")("recordNotInLookup").num.toInt, 1)
    assertEquals(b("endpointNotInWorksPairs").arr.map(_("pairId").str).toVector, Vector("p-lookup"))
    assertEquals(b("endpointNotInWorksPairs")(0)("endpointA").str, "recordNotInLookup")
    assertEquals(b("evaluated").num.toInt, 0)
  }

  /** Review fix A(1): the CLI must change the endpoint result when `--all-source-works` is given.
    * The committed queue holds no loser, so the fixture is the committed queue plus ONE queue entry
    * whose side is the cross-source loser (its pairId derived by `ReviewPair.idOf`, labelled MATCH
    * by the TEST-ONLY rule). Only that pair can change between the two runs.
    */
  test(
    "review fix A(1): candidate-recall --all-source-works changes the endpoint result of the loser pair"
  ) {
    val queuePath = root.resolve("modules/entity-resolution/review-queue/review-queue.jsonl")
    val queueLines = Files.readString(queuePath).linesIterator.filter(_.trim.nonEmpty).toVector
    val dir = Files.createTempDirectory("er-cr-all-cli")
    val i = works.indexWhere(w => w.doi.isDefined && w.authors.nonEmpty)
    val w0 = works(i)
    val (rec, loserLine) = crossSourceLoser(i)
    val loserRef = s"CROSSREF:$rec#1"
    val otherWork = works.find(w => w.workId != w0.workId && w.authors.nonEmpty).get
    val otherRef = refOf(otherWork.authors.head)
    val (sideA, sideB) = if (loserRef < otherRef) (loserRef, otherRef) else (otherRef, loserRef)
    val pid = ReviewPair.idOf(Task.RESEARCHER_IDENTITY, sideA, sideB)
    val template = queueLines
      .map(ujson.read(_))
      .find(o => o("task").str == "RESEARCHER_IDENTITY" && o("countsTowardTarget").bool)
      .get
    template("pairId") = pid
    template("sideA")("ref") = sideA
    template("sideB")("ref") = sideB
    template("groupKeys") = ujson.Arr.from(Vector(ujson.Str("crossref-loser:" + rec)))
    val queueFile = dir.resolve("queue-with-loser.jsonl")
    Files.writeString(queueFile, (queueLines :+ ujson.write(template)).mkString("", "\n", "\n"))
    val queue =
      QueueIO.read(Files.readString(queueFile)).fold(p => fail(p.mkString("; ")), identity)
    val labels = dir.resolve("TEST-ONLY-labels.csv")
    Files.writeString(labels, TestOnlySyntheticLabels.csv(queue, Set(pid)))
    val split = dir.resolve("TEST-ONLY-split.json")
    assertEquals(
      TestSupport.cli(
        Vector(
          "freeze-split",
          "--queue",
          queueFile.toString,
          "--labels",
          labels.toString,
          "--out",
          split.toString
        )
      ),
      0
    )
    val d = root.resolve("modules/entity-resolution/src/test/resources/phase4-sample")
    val allFile = dir.resolve("all-source-works.jsonl")
    Files.writeString(allFile, (workLines :+ loserLine).mkString("", "\n", "\n"))
    def args(out: Path, extra: Vector[String]) = Vector(
      "candidate-recall",
      "--queue",
      queueFile.toString,
      "--labels",
      labels.toString,
      "--split-manifest",
      split.toString,
      "--works",
      d.resolve("selected-works.jsonl").toString,
      "--match-candidates",
      d.resolve("match-candidates.jsonl").toString,
      "--out-dir",
      out.toString
    ) ++ extra
    val winnersDir = dir.resolve("winners")
    val allDir = dir.resolve("all-source")
    assertEquals(TestSupport.cli(args(winnersDir, Vector.empty)), 0)
    assertEquals(TestSupport.cli(args(allDir, Vector("--all-source-works", allFile.toString))), 0)
    val jw = ujson.read(Files.readString(winnersDir.resolve("candidate-recall-report.json")))
    val ja = ujson.read(Files.readString(allDir.resolve("candidate-recall-report.json")))
    def sections(j: ujson.Value): Vector[ujson.Value] =
      for (
        sp <- Vector("CALIBRATION", "HELD_OUT");
        t <- Vector("WORK_RESOLUTION", "RESEARCHER_IDENTITY")
      )
        yield j("results")(sp)(t)
    def total(j: ujson.Value, key: String): Int = sections(j).map(_(key).num.toInt).sum
    // the by-reason counts are not capped (the pair list is capped at MissedCap and sorted by pairId,
    // and this fixture has more missing pairs than the cap), so the assertions use the counts
    def reasonTotal(j: ujson.Value, reason: String): Int =
      sections(j)
        .map(_("endpointNotInWorksByReason").obj.get(reason).map(_.num.toInt).getOrElse(0))
        .sum
    assertEquals(jw("lookupSource").str, "winners")
    assertEquals(ja("lookupSource").str, "allSource")
    assertEquals(ja("allSourceRecords").num.toInt, workLines.size + 1)
    // the loser pair has one side with no record in the winners lookup and resolves in the all-source
    // lookup: exactly one more missing side, one fewer missing pair, and one more evaluated pair;
    // every other queue pair is unchanged (the only record that differs is the loser)
    assertEquals(reasonTotal(jw, "recordNotInLookup") - reasonTotal(ja, "recordNotInLookup"), 1)
    assertEquals(total(jw, "endpointNotInWorks") - total(ja, "endpointNotInWorks"), 1)
    assertEquals(total(ja, "evaluated") - total(jw, "evaluated"), 1)
    assertEquals(total(ja, "goldMatchPairs"), total(jw, "goldMatchPairs"))
  }

  /** Review fix D: a labelled MATCH pair with no queue entry is counted in
    * `goldMatchPairsNotInQueue` (it is still in `goldMatchPairs`), not dropped silently.
    */
  test("review fix D: a gold MATCH pair absent from the queue is counted, not dropped") {
    val c = cands.find(_.kind == MatchCandidateKind.RESEARCHER_MENTION).get
    val hit = entry("p-hit2", refOf(mentionById(c.leftId)), refOf(mentionById(c.rightId)))
    val partial = CandidateRecallTool
      .measure(
        Vector(gold("p-hit2"), gold("p-absent")),
        Map(hit.pairId -> hit),
        workLines,
        candLines
      )
      .fold(m => fail(m), identity)
    val s = partial("results")("HELD_OUT")("RESEARCHER_IDENTITY")
    assertEquals(s("goldMatchPairs").num.toInt, 2)
    assertEquals(s("goldMatchPairsNotInQueue").num.toInt, 1)
    assertEquals(s("evaluated").num.toInt, 1)
    assertEquals(s("recalled").num.toInt, 1)
    // a gold pair that is in the queue is not counted; the other sections report 0
    val complete = CandidateRecallTool
      .measure(Vector(gold("p-hit2")), Map(hit.pairId -> hit), workLines, candLines)
      .fold(m => fail(m), identity)
    assertEquals(
      complete("results")("HELD_OUT")("RESEARCHER_IDENTITY")("goldMatchPairsNotInQueue").num.toInt,
      0
    )
    assertEquals(
      complete("results")("CALIBRATION")("RESEARCHER_IDENTITY")(
        "goldMatchPairsNotInQueue"
      ).num.toInt,
      0
    )
  }

  // VERSION PIN for er-candidate-recall/5 (the P5-WO-30 all-source change). The assertion on
  // CandidateRecallTool.Version and on the "tool" field is the pin. The key checks (lookupSource,
  // allSourceRecords, endpointNotInWorksByReason, endpointNotInWorksPairs, goldMatchPairsNotInQueue)
  // only check that the keys are present. They cannot by themselves distinguish /4 from /5: the
  // earlier /4 reports already carry most of these keys.
  test("version pin: er-candidate-recall/5 is the tool version; the all-source keys are present") {
    assertEquals(CandidateRecallTool.Version, "er-candidate-recall/5")
    val none = Map.empty[String, QueueEntry]
    val all = CandidateRecallTool
      .measure(Vector.empty, none, workLines, candLines, Some(workLines))
      .fold(m => fail(m), identity)
    assertEquals(all("tool").str, "er-candidate-recall/5")
    assertEquals(all("lookupSource").str, "allSource")
    assertEquals(all("allSourceRecords").num.toInt, workLines.count(_.trim.nonEmpty))
    val winners = CandidateRecallTool
      .measure(Vector.empty, none, workLines, candLines)
      .fold(m => fail(m), identity)
    assertEquals(winners("tool").str, "er-candidate-recall/5")
    assertEquals(winners("lookupSource").str, "winners")
    assertEquals(winners("allSourceRecords"), ujson.Null)
    for (sp <- Vector(Split.CALIBRATION, Split.HELD_OUT); t <- Task.values.toVector) {
      val s = winners("results")(sp.toString)(t.toString)
      assert(s.obj.contains("goldMatchPairsNotInQueue"), s"$sp $t")
      assert(s.obj.contains("endpointNotInWorksByReason"), s"$sp $t")
      assert(s.obj.contains("endpointNotInWorksPairs"), s"$sp $t")
    }
  }

  // CHARACTERIZATION TEST. A malformed JSON line in --works or in --all-source-works exits 1, and
  // the ordinary candidate-recall-report.json is not written in the output directory. Other files
  // in that directory are not checked.
  test(
    "characterization: a malformed JSON line in --works or --all-source-works exits 1 and the report file is not written"
  ) {
    val queuePath = root.resolve("modules/entity-resolution/review-queue/review-queue.jsonl")
    val queue = QueueIO.read(Files.readString(queuePath)).toOption.get
    val dir = Files.createTempDirectory("er-cr-malformed")
    val labels = dir.resolve("TEST-ONLY-labels.csv")
    Files.writeString(labels, TestOnlySyntheticLabels.csv(queue))
    val split = dir.resolve("TEST-ONLY-split.json")
    assertEquals(
      TestSupport.cli(
        Vector(
          "freeze-split",
          "--queue",
          queuePath.toString,
          "--labels",
          labels.toString,
          "--out",
          split.toString
        )
      ),
      0
    )
    val d = root.resolve("modules/entity-resolution/src/test/resources/phase4-sample")
    val badLines = (workLines :+ "{broken").mkString("", "\n", "\n")
    val badWorks = dir.resolve("bad-works.jsonl")
    Files.writeString(badWorks, badLines)
    val badAll = dir.resolve("bad-all-source-works.jsonl")
    Files.writeString(badAll, badLines)
    def args(works: Path, out: Path, extra: Vector[String]) = Vector(
      "candidate-recall",
      "--queue",
      queuePath.toString,
      "--labels",
      labels.toString,
      "--split-manifest",
      split.toString,
      "--works",
      works.toString,
      "--match-candidates",
      d.resolve("match-candidates.jsonl").toString,
      "--out-dir",
      out.toString
    ) ++ extra
    val o1 = dir.resolve("out-works")
    assertEquals(TestSupport.cli(args(badWorks, o1, Vector.empty)), 1)
    assert(!Files.exists(o1.resolve("candidate-recall-report.json")))
    val o2 = dir.resolve("out-all-source")
    assertEquals(
      TestSupport.cli(
        args(
          d.resolve("selected-works.jsonl"),
          o2,
          Vector("--all-source-works", badAll.toString)
        )
      ),
      1
    )
    assert(!Files.exists(o2.resolve("candidate-recall-report.json")))
  }
}
