package org.scholarchain.entityresolution

import org.scholarchain.core.*
import org.scholarchain.entityresolution.run.*

/** P5-WO-17 item 5: two input pairs with the same endpoints can never overwrite each other. */
class Wo17ResolverSpec extends munit.FunSuite {

  private def mention(rec: String, pos: Int, name: String): String =
    s"""{"ref":"DBLP:$rec#$pos","source":"DBLP","sourcePath":"p","sourceRecordId":"$rec","locator":"line 1","position":$pos,"ordinal":${pos - 1},"rawName":"$name","rawOrcid":null,"orcid":null,"sourceAuthorId":null,"affiliations":[],"work":{"workKey":"doi:10.1000/x1","doi":"10.1000/x1","title":"T","year":2020,"venue":"V","authorCount":9},"coauthors":[]}"""

  private def line(id: String): String =
    s"""{"schemaVersion":"review-queue-v1","pairId":"$id","task":"RESEARCHER_IDENTITY","sideA":${mention(
        "r1",
        1,
        "Alice Example"
      )},"sideB":${mention("r2", 2, "Alice Example")}}"""

  private def resolve(intake: Option[IntakeResult], text: String) =
    Resolver
      .run(
        ResolveInput(
          text,
          "synthetic.jsonl",
          "sha256:x",
          "2026-11-06T00:00:00Z",
          None,
          intake = intake
        )
      )
      .fold(e => fail(e), identity)

  test("Intake.readQueue turns a same-endpoint pair under another pairId into DUPLICATE_PAIR") {
    val r = Intake.readQueue(line("pair-a") + "\n" + line("pair-b") + "\n")
    assertEquals(r.pairs.map(_.pairId), Vector("pair-a"))
    assertEquals(r.invalid.map(_.reason), Vector("DUPLICATE_PAIR"))
  }

  test(
    "Resolver.run with an intake that still holds duplicates: clean DUPLICATE_PAIR, no overwrite"
  ) {
    val a = Intake.readQueue(line("pair-a") + "\n").pairs
    val b = Intake.readQueue(line("pair-b") + "\n").pairs
    assertEquals(a.size + b.size, 2)
    val out = resolve(Some(IntakeResult(a ++ b, Vector.empty)), "")
    val c = out.counters(ResolutionTask.RESEARCHER_IDENTITY)
    assertEquals(c.input, 2L)
    assertEquals(out.decisions.count(_.task == ResolutionTask.RESEARCHER_IDENTITY), 1)
    assertEquals(c.invalid, 1L)
    assert(out.invalid.exists(i => i.reason == "DUPLICATE_PAIR" && i.pairId.contains("pair-b")))
    assertEquals(
      c.accepted + c.rejected + c.unresolved + c.conflict + c.overflow + c.invalid,
      c.input
    )
  }
}
