package org.scholarchain.entityresolution.review

import java.nio.file.Files

import TestSupport.root

/** Repair round 8 defects D1 (combining marks inside tool names) and D2 (wrong JSON types in
  * freeze-batch queue lines).
  */
class Round9ReviewSpec extends munit.FunSuite {

  test("D1: a combining mark or precomposed accent on a letter of a tool name is refused") {
    for (
      who <- Seq(
        "cl\u00e1ude",
        "\u0107laude",
        "\u01f5pt",
        "cla\u0301ude",
        "c\u0301laude",
        "g\u0301pt",
        "Cl\u00e1ude 3",
        "g\u00e9mini",
        "\u00f2penai",
        "t\u00e9st-only",
        "T\u00e9st Only",
        "bu\u00efld engineer"
      )
    ) assert(LabelFile.reviewerProblem(who).isDefined, who)
  }

  test("D1: accented human names (and CJK, Cyrillic, Greek) are still accepted") {
    for (
      who <- Seq(
        "Cláudia Moreau",
        "José García",
        "Ahmed Al-Rashid",
        "Zoë Müller",
        "Søren Kierkegård",
        "Jörg Łukasiewicz",
        "王小明",
        "がぎぐ 太郎",
        "Иван Петров",
        "Йосип Бродский",
        "Αλέξανδρος Παπαδόπουλος"
      )
    ) assertEquals(LabelFile.reviewerProblem(who), None, who)
  }

  private def freeze(mutate: ujson.Value => Unit): (Int, java.nio.file.Path) = {
    val src = Files.readString(
      root.resolve("modules/entity-resolution/review-queue/review-queue.jsonl")
    )
    val dir = Files.createTempDirectory("er-d2")
    val lines = src.linesIterator.filter(_.trim.nonEmpty).toVector
    val mutated = lines.zipWithIndex.map { (l, i) =>
      val j = ujson.read(l)
      if (i == 1) mutate(j)
      ujson.write(j)
    }
    val q = dir.resolve("q.jsonl")
    Files.writeString(q, mutated.mkString("\n") + "\n")
    val out = dir.resolve("out")
    val code =
      ReviewCli.exec(Vector("freeze-batch", "--queue", q.toString, "--out-dir", out.toString))
    (code, out)
  }

  test(
    "D2 control: the same freeze with an UNMUTATED queue succeeds (exit 0) and writes the batch"
  ) {
    val (code, out) = freeze(_ => ())
    assertEquals(code, 0)
    assert(Files.exists(out.resolve("batch-manifest.json")))
    assert(Files.exists(out.resolve("batch-labels-template.csv")))
  }

  test("D2: `evidence` of the wrong JSON type returns exit 2 and writes nothing") {
    for (bad <- Seq[ujson.Value]("just a string", 5, ujson.Null, ujson.Obj(), ujson.Arr(1, 2))) {
      val (code, out) = freeze(j => j.obj("evidence") = bad)
      assertEquals(code, 2, ujson.write(bad))
      assert(!Files.exists(out), ujson.write(bad))
    }
  }

  test("D2: `sideA` / `sideB` / `pairId` of the wrong JSON type return exit 2, write nothing") {
    for (
      (key, bad) <- Seq[(String, ujson.Value)](
        "sideA" -> "x",
        "sideB" -> ujson.Arr(),
        "sideA" -> ujson.Null,
        "pairId" -> 7,
        "sideB" -> ujson.Obj("ref" -> 3)
      )
    ) {
      val (code, out) = freeze(j => j.obj(key) = bad)
      assertEquals(code, 2, s"$key ${ujson.write(bad)}")
      assert(!Files.exists(out), key)
    }
  }
}
