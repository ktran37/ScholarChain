package org.scholarchain.entityresolution

import org.scholarchain.core.*
import org.scholarchain.entityresolution.run.*

// P5-WO-29 round 14 F3 and round 15 F1 and F3: the duplicate rule of the intake.
class IntakeDedupeSpec extends munit.FunSuite {
  private val l = Fixtures.mention(recordId = "journals/x/A1", position = 1, name = "Alice Example")
  private val r = Fixtures.mention(recordId = "journals/x/A1", position = 2, name = "Bob Example")

  test("a dropped duplicate names the kept pair id, its file and its line") {
    // the real Phase 4 file names: the candidate (rank 1) is kept, the coauthor record (rank 2) dropped
    val kept =
      InputPair(1, "p-a", ResolutionTask.RESEARCHER_IDENTITY, l, r, Phase4Intake.CandidatesFile)
    val dropped =
      InputPair(7, "p-b", ResolutionTask.RESEARCHER_IDENTITY, r, l, Phase4Intake.PairsFile)
    val (keptPairs, dups) = Intake.dedupe(Vector(dropped, kept))
    assertEquals(keptPairs.map(_.pairId), Vector("p-a"))
    assertEquals(dups.map(_.pairId), Vector(Some("p-b")))
    assertEquals(dups.head.file, Phase4Intake.PairsFile)
    assert(
      dups.head.detail.contains(s"kept pair p-a (${Phase4Intake.CandidatesFile}, line 1)"),
      dups.head.detail
    )
  }

  test("round 15 F1: the first occurrence in (line, pair id) order fixes the endpoint content") {
    // the same endpoint mention id at line 1 (pair b, different name) and at line 5 (pair a, the
    // name of the other reading): pair b is first and is kept; pair a is refused as a conflict, and
    // the decision cannot use the content of the later line
    val lAlt = Fixtures.mention(recordId = "journals/x/A1", position = 1, name = "Alicia Other")
    val b1 = InputPair(1, "b", ResolutionTask.RESEARCHER_IDENTITY, lAlt, r)
    val a5 = InputPair(5, "a", ResolutionTask.RESEARCHER_IDENTITY, l, r)
    assertEquals(lAlt.id, l.id)
    val out = Intake.resolveDuplicates(IntakeResult(Vector(a5, b1), Vector.empty))
    assertEquals(out.pairs.map(_.pairId), Vector("b"))
    assertEquals(
      out.invalid.map(i => (i.reason, i.pairId)),
      Vector(("CONFLICTING_ENDPOINT", Some("a")))
    )
    assertEquals(out.pairs.head.left, lAlt)
  }

  test("round 15 F1: identical content is still one pair with a DUPLICATE_PAIR record") {
    val first = InputPair(1, "p-a", ResolutionTask.RESEARCHER_IDENTITY, l, r)
    val again = InputPair(9, "p-z", ResolutionTask.RESEARCHER_IDENTITY, l, r)
    val out = Intake.resolveDuplicates(IntakeResult(Vector(again, first), Vector.empty))
    assertEquals(out.pairs.map(_.pairId), Vector("p-a"))
    assertEquals(
      out.invalid.map(i => (i.reason, i.pairId)),
      Vector(("DUPLICATE_PAIR", Some("p-z")))
    )
  }

  test(
    "round 17 N3: across two files the match-candidates record ranks before the coauthor record"
  ) {
    // line numbers are per file: the coauthor record is on line 3 of pair-candidates, the candidate on
    // line 40 of match-candidates. The file rank decides, not the bare line number.
    val coauthor =
      InputPair(3, "co-1", ResolutionTask.RESEARCHER_IDENTITY, l, r, Phase4Intake.PairsFile)
    val candidate =
      InputPair(40, "cand-1", ResolutionTask.RESEARCHER_IDENTITY, l, r, Phase4Intake.CandidatesFile)
    val out = Intake.resolveDuplicates(IntakeResult(Vector(coauthor, candidate), Vector.empty))
    assertEquals(out.pairs.map(_.pairId), Vector("cand-1"))
    assertEquals(
      out.invalid.map(i => (i.pairId, i.reason, i.file)),
      Vector((Some("co-1"), "DUPLICATE_PAIR", Phase4Intake.PairsFile))
    )
  }
}
