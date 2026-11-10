package org.scholarchain.entityresolution

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Paths}

import org.scholarchain.entityresolution.blocking.CjkNameKeys

/** Golden vectors for the CJK name-key policy `name-keys-cjk/1` (F8). The vector file
  * `modules/entity-resolution/golden/cjk-name-keys-golden-1.jsonl` is DATA: one JSON object per
  * line with `id`, `display` (informational), `nameUtf16Hex` (the input as UTF-16BE hex, so
  * unpaired surrogates and control characters survive any JSON/IO layer), `keys` (blockType, key,
  * coarse; in emission order) and `reason` (null, NAME_TOO_LONG or INVALID_TEXT). The Hadoop copy
  * of the policy can load the same file in its own tests (read the file by repository path); this
  * module never depends on Hadoop.
  *
  * Regenerate:
  * `sbt "entityResolution/Test/runMain org.scholarchain.entityresolution.GoldenVectorsGen"` (only
  * when the policy version changes; the test below fails on any drift).
  */
object GoldenVectors {
  val Path = "modules/entity-resolution/golden/cjk-name-keys-golden-1.jsonl"

  /** Inputs, curated by hand (the OUTPUT is generated). */
  val Inputs: Vector[(String, String)] = Vector(
    "han-3" -> "王小明",
    "han-2" -> "王伟",
    "han-1" -> "王",
    "han-spaced" -> "王 伟",
    "han-2-surname" -> "欧阳修",
    "han-2-surname-given2" -> "欧阳修文",
    "han-traditional" -> "王偉",
    "han-interpunct" -> "王・小明",
    "han-latin-mixed" -> "Wang 王小明",
    "hangul-spaced" -> "김 민준",
    "hangul-spaceless" -> "김민준",
    "katakana-fullwidth" -> "ヤマダ",
    "katakana-halfwidth" -> "ﾔﾏﾀﾞ",
    "katakana-long-vowel" -> "ジョーンズ",
    "hiragana" -> "やまだ",
    "kana-kanji" -> "山田 たろう",
    "supplementary-han" -> "𠮷野家",
    "compat-ideograph" -> "豈伟",
    "len-16" -> "一二三四五六七八九十甲乙丙丁戊己",
    "len-17" -> "一二三四五六七八九十甲乙丙丁戊己庚",
    "digits-only" -> "12345",
    "latin-only" -> "Alice Example",
    "empty" -> "",
    "raw-513" -> ("王" * 513),
    "raw-512" -> ("王" * 512)
  )

  /** Unpaired surrogates cannot be written as UTF-8 text; they are given as UTF-16 hex. */
  private val SurrogateInputs: Vector[(String, String)] = Vector(
    "lone-high-surrogate" -> ("王" + "\ud800" + "小"),
    "lone-low-surrogate" -> ("\udc00" + "王小")
  )

  def lines: Vector[String] =
    (Inputs ++ SurrogateInputs).map { (id, name) =>
      val r = CjkNameKeys.keys(name)
      val display =
        if (name.exists(Character.isSurrogate) && id.startsWith("lone")) ""
        else if (name.length > 40) name.take(8) + "..."
        else name
      ujson.write(
        ujson.Obj(
          "id" -> id,
          "display" -> display,
          "nameUtf16Hex" -> hex16Safe(name),
          "keys" -> ujson.Arr.from(
            r.keys.map(k =>
              ujson.Obj("blockType" -> k.blockType, "key" -> k.key, "coarse" -> k.coarse)
            )
          ),
          "reason" -> r.reason.fold[ujson.Value](ujson.Null)(ujson.Str(_))
        )
      )
    }

  /** UTF-16BE hex of the code units, including unpaired surrogates (getBytes would replace them).
    */
  private def hex16Safe(s: String): String =
    s.map(c => f"${c.toInt}%04x").mkString

  def fileText: String = lines.mkString("", "\n", "\n")
}

object GoldenVectorsGen {
  def main(args: Array[String]): Unit = {
    val root = Iterator
      .iterate(Paths.get(".").toAbsolutePath.normalize())(_.getParent)
      .takeWhile(_ != null)
      .find(p => Files.exists(p.resolve("build.sbt")))
      .get
    Files.writeString(
      root.resolve(GoldenVectors.Path),
      GoldenVectors.fileText,
      StandardCharsets.UTF_8
    )
    println("wrote " + GoldenVectors.Path)
  }
}

class GoldenVectorsSpec extends munit.FunSuite {
  private lazy val root = Iterator
    .iterate(Paths.get(".").toAbsolutePath.normalize())(_.getParent)
    .takeWhile(_ != null)
    .find(p => Files.exists(p.resolve("build.sbt")))
    .get

  private def decode(hex: String): String =
    new String(hex.grouped(4).map(h => Integer.parseInt(h, 16).toChar).toArray)

  test("the committed golden file is exactly what the policy produces (no drift)") {
    assertEquals(
      Files.readString(root.resolve(GoldenVectors.Path), StandardCharsets.UTF_8),
      GoldenVectors.fileText
    )
  }

  test("every vector in the committed file reproduces from its UTF-16 hex input") {
    val ls = Files.readAllLines(root.resolve(GoldenVectors.Path)).toArray.toVector.map(_.toString)
    assert(ls.size >= 20)
    ls.foreach { l =>
      val j = ujson.read(l)
      val r = CjkNameKeys.keys(decode(j("nameUtf16Hex").str))
      assertEquals(
        r.keys.map(k => (k.blockType, k.key, k.coarse)),
        j("keys").arr.toVector.map(k => (k("blockType").str, k("key").str, k("coarse").bool)),
        j("id").str
      )
      assertEquals(r.reason, j("reason").strOpt, j("id").str)
    }
  }

  test("the vectors pin the documented behaviour: bounds, coarse key, unpaired surrogates") {
    val byId = Files
      .readAllLines(root.resolve(GoldenVectors.Path))
      .toArray
      .toVector
      .map(l => ujson.read(l.toString))
      .map(j => j("id").str -> j)
      .toMap
    assertEquals(byId("len-16")("keys").arr.size, 4)
    assertEquals(byId("len-17")("reason").str, "NAME_TOO_LONG")
    assertEquals(byId("len-17")("keys").arr.size, 0)
    assertEquals(byId("raw-513")("reason").str, "NAME_TOO_LONG")
    assertEquals(byId("lone-high-surrogate")("reason").str, "INVALID_TEXT")
    assertEquals(byId("latin-only")("keys").arr.size, 0)
    assert(
      byId("han-3")("keys").arr.exists(k =>
        k("coarse").bool && k("blockType").str == "NAME_CJK_FIRST1_LEN"
      )
    )
  }
}
