package org.scholarchain.hadoop

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, Paths}

/** F8 parity: hadoop's `CjkNameKeys` (name-keys-cjk/1) must produce exactly the keys and reasons of
  * the golden vectors published by the entity-resolution module
  * (`modules/entity-resolution/golden/cjk-name-keys-golden-1.jsonl`). The file is read as data by
  * repository-relative path; there is no code dependency on entity-resolution. A missing file fails
  * the suite (it never skips).
  */
class CjkGoldenParitySpec extends munit.FunSuite {
  private val Rel = "modules/entity-resolution/golden/cjk-name-keys-golden-1.jsonl"

  /** Walk up from the working directory until the golden file is found. */
  private def locate(): Path = {
    var dir: Path = Paths.get("").toAbsolutePath
    while (dir != null) {
      val p = dir.resolve(Rel)
      if (Files.isRegularFile(p)) return p
      dir = dir.getParent
    }
    fail(s"golden file $Rel not found from ${Paths.get("").toAbsolutePath} or any parent")
  }

  private def decodeUtf16Hex(h: String): String = {
    require(h.length % 4 == 0, s"hex length not a multiple of 4: $h")
    val sb = new java.lang.StringBuilder
    h.grouped(4).foreach(u => sb.append(Integer.parseInt(u, 16).toChar))
    sb.toString
  }

  private val lines: Vector[String] = {
    val p = locate()
    Files
      .readAllLines(p, StandardCharsets.UTF_8)
      .toArray
      .toVector
      .map(_.toString)
      .filter(_.nonEmpty)
  }

  test("golden file is present with the published 27 vectors") {
    assertEquals(lines.size, 27)
  }

  lines.foreach { line =>
    val j = ujson.read(line)
    val id = j("id").str
    test(s"golden vector $id") {
      val input = decodeUtf16Hex(j("nameUtf16Hex").str)
      val expKeys = j("keys").arr.toVector.map { k =>
        CjkKey(k("blockType").str, k("key").str, k("coarse").bool)
      }
      val expReason = j("reason") match {
        case ujson.Null => None
        case v          => Some(v.str)
      }
      val actual = CjkNameKeys.keys(input)
      assertEquals(
        (actual.keys, actual.reason),
        (expKeys, expReason),
        s"vector $id input(hex)=${j("nameUtf16Hex").str} expected=$expKeys/$expReason actual=${actual.keys}/${actual.reason}"
      )
    }
  }
}
