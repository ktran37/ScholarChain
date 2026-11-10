package org.scholarchain.entityresolution

import org.scholarchain.core.*
import org.scholarchain.entityresolution.model.MentionIds
import org.scholarchain.entityresolution.run.*

class IntakeSpec extends munit.FunSuite {

  private def side(
      source: String = "DBLP",
      rec: String = "journals/x/A1",
      position: Int = 1,
      ordinal: Int = 0,
      name: String = "Alice Example",
      doi: String = "10.1000/x1"
  ): String =
    s"""{"ref":"$source:$rec#$position","source":"$source","sourcePath":"p","sourceRecordId":"$rec","locator":"line 1","position":$position,"ordinal":$ordinal,"rawName":"$name","foldedName":"x","rawOrcid":null,"orcid":null,"sourceAuthorId":null,"affiliations":[],"work":{"workKey":"doi:$doi","doi":"$doi","title":"T","year":2020,"venue":"V","authorCount":2},"coauthors":["1. Alice Example","2. Bob Other"]}"""

  private def line(
      pairId: String = "pair-1",
      task: String = "RESEARCHER_IDENTITY",
      a: String = side(),
      b: String = side("OPENALEX", "W1"),
      schema: String = "review-queue-v1",
      extra: String = ""
  ): String =
    s"""{"schemaVersion":"$schema","pairId":"$pairId","task":"$task","sideA":$a,"sideB":$b$extra}"""

  private def read(lines: String*) = Intake.readQueue(lines.mkString("\n") + "\n")

  test(
    "H3: one-based positions are converted with AuthorPosition; the mention ordinal is zero-based"
  ) {
    val r = read(line(a = side(position = 3, ordinal = 2)))
    val p = r.pairs.head.left.asInstanceOf[model.MentionView]
    assertEquals(p.position, 3)
    assertEquals(p.ordinal, 2)
    assertEquals(AuthorPosition.toOrdinal(p.position), Right(p.ordinal))
  }

  test(
    "H3: position 0, negative positions and a position/ordinal mismatch are refused as invalid"
  ) {
    val r = read(
      line("p0", a = side(position = 0, ordinal = -1)),
      line("p1", a = side(position = 2, ordinal = 2)), // ordinal must be position - 1
      line("p2", a = side(position = -4, ordinal = -5))
    )
    assertEquals(r.pairs, Vector.empty)
    assertEquals(
      r.invalid.map(_.reason),
      Vector("INVALID_POSITION", "POSITION_ORDINAL_MISMATCH", "INVALID_POSITION")
    )
  }

  test("H4: pair candidate schema v1 is refused; v2 requires both positions") {
    assertEquals(
      Intake.checkPairSchemaVersion("coauthor-pair-candidate-v1").left.map(_.code),
      Left(ViolationCode.UNSUPPORTED_SCHEMA_VERSION)
    )
    assert(Intake.checkPairSchemaVersion("coauthor-pair-candidate-v2").isRight)
    val v1 =
      """{"researcherA":"orcid:0000-0002-1825-0097","researcherB":"orcid:0000-0001-5109-3700","workId":"doi:10.1000%2Fx","year":2020,"teamSize":3,"provenance":{"schemaVersion":"coauthor-pair-candidate-v1","sourceDataset":"derived","sourceVersion":"v","sourceRecordId":"r","inputPath":"i","ruleVersion":"r","runId":"run-00000000000000000000000000000000","outputPath":null,"counters":{},"textHash":null}}"""
    assert(Intake.readCoauthorPair(v1).isLeft)
    assert(Intake.readCoauthorPair("not json").isLeft)
  }

  test("queue lines with an unsupported schema version are invalid, not guessed") {
    val r =
      read(line(schema = "review-queue-v0"), line("p2", schema = "coauthor-pair-candidate-v1"))
    assertEquals(
      r.invalid.map(_.reason),
      Vector("UNSUPPORTED_SCHEMA_VERSION", "UNSUPPORTED_SCHEMA_VERSION")
    )
  }

  test(
    "H5: same work and position from two sources get different mention ids; both keep the shared work key"
  ) {
    val r = read(line())
    val p = r.pairs.head
    val (a, b) = (p.left.asInstanceOf[model.MentionView], p.right.asInstanceOf[model.MentionView])
    assertNotEquals(a.mentionId, b.mentionId)
    assertEquals(a.workKey, b.workKey)
    assert(a.ref.startsWith("DBLP:") && b.ref.startsWith("OPENALEX:"))
  }

  test("a pair of identical sides (same ref) is invalid") {
    val r = read(line(b = side()))
    assertEquals(r.invalid.map(_.reason), Vector("SELF_PAIR"))
  }

  test("unknown task, missing side, invalid JSON, blank name are invalid with a reason code") {
    val r = read(
      line("a", task = "NOPE"),
      """{"schemaVersion":"review-queue-v1","pairId":"b","task":"WORK_RESOLUTION"}""",
      "{not json",
      line("d", a = side(name = "   "))
    )
    assertEquals(
      r.invalid.map(_.reason),
      Vector("UNKNOWN_TASK", "MISSING_SIDE", "NOT_JSON", "INVALID_NAME")
    )
  }

  test(
    "duplicate pairs (same sides, either orientation) are invalid after the first in line order"
  ) {
    // round 15 F1: the first occurrence in (line, pair id) order is kept (it was the smallest pair id)
    val x = line("pair-b")
    val y = line("pair-a", a = side("OPENALEX", "W1"), b = side())
    val r = read(x, y)
    assertEquals(r.pairs.map(_.pairId), Vector("pair-b"))
    assertEquals(
      r.invalid.map(i => (i.pairId.getOrElse(""), i.reason)),
      Vector(("pair-a", "DUPLICATE_PAIR"))
    )
  }

  test("labels, reviewer fields, categories and queue features are never read") {
    val plain = read(line())
    val withLabels = read(
      line(extra =
        ""","categories":["POSITIVE_CANDIDATE"],"features":{"nameRelation":"EXACT"},"label":"MATCH","reviewer":"x","reviewedAt":"2026-01-01T00:00:00Z","adjudicationStatus":"SINGLE_REVIEWER","agentSuggestionUnreviewed":{"value":"MATCH"}"""
      )
    )
    assertEquals(plain.pairs.map(_.pairId), withLabels.pairs.map(_.pairId))
    assertEquals(plain.pairs.head.left, withLabels.pairs.head.left)
    assertEquals(plain.pairs.head.right, withLabels.pairs.head.right)
  }

  test("work pairs are read into work views with source-record work ids") {
    val ws = (src: String, rec: String) =>
      s"""{"ref":"$src:$rec","source":"$src","sourcePath":"p","sourceRecordId":"$rec","locator":"line 2","doiRaw":"https://doi.org/10.1000/ABC","doi":"10.1000/abc","title":"A title","year":2020,"venue":"V","authorCount":2,"authors":["A One","B Two"]}"""
    val r =
      read(line("w1", "WORK_RESOLUTION", ws("CROSSREF", "10.1000/abc"), ws("DBLP", "conf/x/Y")))
    val p = r.pairs.head
    assertEquals(p.task, ResolutionTask.WORK)
    val (a, b) = (p.left.asInstanceOf[model.WorkView], p.right.asInstanceOf[model.WorkView])
    assertNotEquals(a.workId, b.workId)
    assert(IdFormat.isWorkId(a.workId) && IdFormat.isWorkId(b.workId))
    assertEquals(a.ids.valid.map(_.canonical), Vector("10.1000/abc"))
    assertEquals(a.ids.valid.head.raw, "https://doi.org/10.1000/ABC")
  }

  test("an invalid DOI on a work is kept as an invalid identifier, not dropped silently") {
    val ws = (src: String, rec: String, doi: String) =>
      s"""{"ref":"$src:$rec","source":"$src","sourcePath":"p","sourceRecordId":"$rec","locator":"l","doiRaw":"$doi","doi":null,"title":"A title","year":2020,"venue":"V","authorCount":1,"authors":["A One"]}"""
    val r = read(
      line(
        "w1",
        "WORK_RESOLUTION",
        ws("CROSSREF", "r1", "bad doi"),
        ws("DBLP", "r2", "10.1000/abc")
      )
    )
    val a = r.pairs.head.left.asInstanceOf[model.WorkView]
    assertEquals(a.ids.invalid.size, 1)
    assertEquals(a.ids.valid, Vector.empty)
  }

  test("mention coauthors drop the own position and the numeric prefix") {
    val m = read(line()).pairs.head.left.asInstanceOf[model.MentionView]
    assertEquals(m.coauthors, Vector("Bob Other"))
  }

  test(
    "an OpenAlex source author id becomes an OPENALEX_AUTHOR identifier; a bad ORCID is invalid, raw kept"
  ) {
    val s =
      """{"ref":"OPENALEX:W1#1","source":"OPENALEX","sourcePath":"p","sourceRecordId":"W1","locator":"l","position":1,"ordinal":0,"rawName":"Alice Example","rawOrcid":"0000-0002-1825-0098","orcid":null,"sourceAuthorId":"A5064230639","affiliations":[],"work":{"workKey":"doi:10.1000/x1","doi":"10.1000/x1","title":"T","year":2020,"venue":"V","authorCount":2},"coauthors":[]}"""
    val m = read(line(b = s)).pairs.head.right.asInstanceOf[model.MentionView]
    assertEquals(m.ids.valid.map(_.kind), Vector(IdentifierKind.OPENALEX_AUTHOR))
    assertEquals(m.ids.invalid.map(_.raw), Vector("0000-0002-1825-0098"))
  }

  test("input position convention helpers refuse out-of-range values") {
    assertEquals(MentionIds.ordinalOfPosition(1), Right(0))
    assert(MentionIds.ordinalOfPosition(0).isLeft)
    assertEquals(MentionIds.positionOfOrdinal(0), Right(1))
    assert(MentionIds.positionOfOrdinal(-1).isLeft)
    assert(MentionIds.positionOfOrdinal(Int.MaxValue).isLeft)
  }
}
