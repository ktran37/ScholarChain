package org.scholarchain.entityresolution.review

import java.nio.file.Files

import TestSupport.root

/** Repair round 7 findings F1-F3 (independent test-engineer findings). */
class Round8ReviewSpec extends munit.FunSuite {

  test("F1: invisible characters, homoglyphs and de-separated TEST-ONLY are refused") {
    for (
      who <- Seq(
        "cl\u200baude",
        "cl\u200daude",
        "\u202eclaude",
        "\u0441laude", // Cyrillic es
        "cl\u0430ude", // Cyrillic a
        "g\u0440t4o", // Cyrillic er
        "\u03bfpenai", // Greek omicron
        "TESTONLY",
        "Test\u200bOnly",
        "T\u0435stOnly",
        "ENTITYRESOLUTION"
      )
    ) assert(LabelFile.reviewerProblem(who).isDefined, who)
  }

  test("F1: ordinary human names (including CJK, Cyrillic and Greek) are still accepted") {
    for (
      who <- Seq(
        "Jane Doe",
        "Eun-ji Na",
        "王小明",
        "田中太郎",
        "Иван Петров",
        "Αλέξανδρος Παπαδόπουλος",
        "Dr. Kim Reviewer-Lee",
        "Ahmed Al-Rashid"
      )
    ) assertEquals(LabelFile.reviewerProblem(who), None, who)
  }

  test("F2: CalibrationLabels.from excludes UNSURE instead of mapping it to NON_MATCH") {
    def a(id: String, v: LabelValue, sp: Split = Split.CALIBRATION) =
      Assignment(id, Task.RESEARCHER_IDENTITY, sp, "k", Vector.empty, v)
    val cal = EvaluationTool.CalibrationLabels.from(
      Vector(
        a("m", LabelValue.MATCH),
        a("n", LabelValue.NON_MATCH),
        a("u", LabelValue.UNSURE),
        a("h", LabelValue.MATCH, Split.HELD_OUT)
      )
    )
    assertEquals(cal.gold, Map("m" -> true, "n" -> false))
    assertEquals(cal.size, 2)
  }

  test("F3: freeze-batch on a queue line without `evidence` fails clearly and writes nothing") {
    val src = Files.readString(
      root.resolve("modules/entity-resolution/review-queue/review-queue.jsonl")
    )
    val dir = Files.createTempDirectory("er-f3")
    val broken = src.linesIterator.filter(_.trim.nonEmpty).toVector.map { l =>
      val j = ujson.read(l)
      j.obj.remove("evidence")
      ujson.write(j)
    }
    val q = dir.resolve("q.jsonl")
    Files.writeString(q, broken.mkString("\n") + "\n")
    val out = dir.resolve("out")
    val code =
      ReviewCli.exec(Vector("freeze-batch", "--queue", q.toString, "--out-dir", out.toString))
    assertEquals(code, 2)
    assert(!Files.exists(out))
  }
}
