package org.scholarchain.core

import munit.FunSuite

// ROR institution IDs: "ror:" plus the 9-character unique string of
// https://ror.readme.io/docs/identifier (leading 0, 6 Crockford base32 characters without
// i, l, o, u, then 2 checksum digits). The checksum formula is from ROR's generator
// (ror-community/ror-api, generaterorid.py), not the prose docs.
//
// Hand-derivable case, 02mhbdp94: body 2mhbdp is N = 88649142;
// 88649142 * 100 mod 97 = 4; 98 - 4 = 94.
class RorIdSpec extends FunSuite {

  // Hard-coded (id, checksum) pairs from the real sources, independent of the helper: the
  // documented example, and the real sample IDs in datasets/samples (plus 05gq02987).
  private val real: Vector[(String, String)] = Vector(
    "02mhbdp94" -> "94",
    "046rm7j60" -> "60",
    "03bea9k73" -> "73",
    "035gt5s03" -> "03",
    "05gq02987" -> "87"
  )

  private def inst(value: String): Boolean = IdFormat.isNodeId(GraphNodeType.Institution, value)
  private def ror(value: String): Boolean = inst("ror:" + value)

  // Independent reference checksum over an arbitrary alphabet (used to build ids that would be
  // checksum-valid under a wrongly widened alphabet).
  private def refChecksum(body: String, alphabet: String): String = {
    val n = body.foldLeft(0L)((acc, c) => acc * alphabet.length + alphabet.indexOf(c.toInt))
    "%02d".formatLocal(java.util.Locale.ROOT, 98 - ((n * 100) % 97).toInt)
  }

  test("documented and real ROR IDs are valid institution IDs") {
    real.foreach((id, _) => assert(ror(id), id))
  }

  test("hard-coded checksums match the helper and the last two characters of each real ID") {
    real.foreach { (id, checksum) =>
      assertEquals(id.takeRight(2), checksum)
      assertEquals(IdFormat.rorChecksum(id.substring(1, 7)), Some(checksum), id)
      assert(IdFormat.rorChecksumOk(id), id)
    }
  }

  test("hand-derived checksum of 02mhbdp94") {
    assertEquals(IdFormat.rorChecksum("2mhbdp"), Some("94"))
  }

  test("length: 8 characters, 10 characters, and empty are rejected") {
    assert(!ror("02mhbdp9"))
    assert(!ror("02mhbdp940"))
    assert(!ror(""))
    assert(!inst("ror:"))
  }

  test("the leading character must be 0") {
    assert(!ror("146rm7j60"))
    assert(!ror("a46rm7j60"))
  }

  test("i, l, o, u are rejected in every body position, even with a matching checksum") {
    val base36 = "0123456789abcdefghijklmnopqrstuvwxyz"
    for (letter <- "ilou"; pos <- 0 until 6) {
      val body = "2mhbdp".updated(pos, letter)
      // checksum-valid if the alphabet were widened to base 36; must still be rejected
      assert(!ror("0" + body + refChecksum(body, base36)), s"$letter at $pos")
      assert(!ror("0" + body + "94"), s"$letter at $pos")
    }
  }

  test("upper-case input is rejected") {
    assert(!ror("02MHBDP94"))
    assert(!ror("02mhbDp94"))
    assert(!inst("ROR:02mhbdp94"))
  }

  test("a pipe and other non-alphanumeric characters are rejected") {
    assert(!ror("02mh|dp94"))
    assert(!ror("0|mhbdp94"))
    assert(!ror("02mhbdp9|"))
    assert(!ror("02mhb-p94"))
    assert(!ror("02mhb p94"))
    assert(!ror("02mhb.p94"))
    assert(!ror("02mhb/p94"))
    assert(!ror("02mhbép94"))
  }

  test("checksum format: non-digit, single-digit and letter checksum characters are rejected") {
    assert(!ror("02mhbdp9a"))
    assert(!ror("02mhbdpa4"))
    assert(!ror("02mhbdpab"))
    assert(!ror("02mhbdp9x"))
    assert(!ror("02mhbdpz9"))
  }

  test("an incorrect checksum is rejected") {
    assert(!ror("02mhbdp95"))
    assert(!ror("02mhbdp93"))
    assert(!ror("02mhbdp04"))
    assert(!ror("046rm7j61"))
  }

  test("swapping two body characters breaks the checksum") {
    assert(!ror("02mhdbp94"))
    assert(!ror("02hmbdp94"))
    assert(!ror("04r6m7j60"))
  }

  test("checksums 00, 01 and 99 never occur: such IDs are rejected") {
    assert(!ror("0abcdef00"))
    assert(!ror("0abcdef01"))
    assert(!ror("0abcdef99"))
    assert(!ror("000000000"))
    assert(!ror("000000099"))
    val alphabet = "0123456789abcdefghjkmnpqrstvwxyz"
    for (a <- alphabet; b <- alphabet; c <- alphabet) {
      val body = s"000$a$b$c"
      val cs = IdFormat.rorChecksum(body).getOrElse("xx")
      assert(cs >= "02" && cs <= "98", s"$body $cs")
    }
  }

  test("the ror: prefix is required; a bare unique string is not an institution node ID") {
    assert(!inst("02mhbdp94"))
    assert(!inst("ror02mhbdp94"))
    assert(!inst("ror::02mhbdp94"))
    assert(inst("ror:02mhbdp94"))
  }

  test("ROR IDs are institution IDs only") {
    real.foreach { (id, _) =>
      val full = "ror:" + id
      assert(IdFormat.isInstitutionId(full), full)
      assert(!IdFormat.isWorkId(full), full)
      assert(!IdFormat.isResearcherId(full), full)
      assert(!IdFormat.isVenueId(full), full)
      assert(!IdFormat.isTopicId(full), full)
      assertEquals(GraphNodeType.values.count(IdFormat.isNodeId(_, full)), 1, full)
    }
  }

  test("newline, carriage return and whitespace variants of a valid ID are rejected") {
    val variants = Vector(
      "ror:02mhbdp94\n",
      "ror:02mhbdp94\r\n",
      "ror:02mhbdp94 ",
      "ror:\n02mhbdp94",
      "ror:02mh\nbdp94",
      "\nror:02mhbdp94",
      " ror:02mhbdp94"
    )
    variants.foreach { v =>
      assert(!IdFormat.isInstitutionId(v), v)
      assert(!IdFormat.isNodeId(GraphNodeType.Institution, v), v)
    }
    assert(inst("ror:02mhbdp94"))
  }

  test("surrogate pairs, non-BMP and lone surrogates are rejected without throwing") {
    val smile = "😀"
    val cases = Vector(
      "0" + smile + "hbdp94", // UTF-16 length 9, pair in the body
      "02mhbdp" + smile, // UTF-16 length 9, pair as the last characters
      "02mhbdp94" + smile, // valid ID followed by a pair
      "02mhbdp9\uD83D", // lone high surrogate, length 9
      "02mhbdp9\uDE00", // lone low surrogate, length 9
      "02mhbd\uD83Dp94", // lone high surrogate in the body
      "02mhbd\uDE00p94" // lone low surrogate in the body
    )
    assertEquals(("0" + smile + "hbdp94").length, 9)
    assertEquals(("02mhbdp" + smile).length, 9)
    cases.foreach { v =>
      assert(!IdFormat.isInstitutionId("ror:" + v), v)
      assert(!IdFormat.isNodeId(GraphNodeType.Institution, "ror:" + v), v)
    }
  }

  test("full-width and Arabic-Indic digits are rejected in the checksum position") {
    assert(!ror("02mhbdp９４")) // full-width 94
    assert(!ror("02mhbdp9４"))
    assert(!ror("02mhbdp９" + "4"))
    assert(!ror("02mhbdp٩٤")) // Arabic-Indic 94
    assert(!ror("02mhbdp9٤"))
    assert(!ror("02mhbdp٩" + "4"))
    assert(ror("02mhbdp94"))
  }

  test("rorChecksum rejects a bad body and null") {
    assertEquals(IdFormat.rorChecksum("2mhbd"), None)
    assertEquals(IdFormat.rorChecksum("2mhbdl"), None)
    assertEquals(IdFormat.rorChecksum("2MHBDP"), None)
    assertEquals(IdFormat.rorChecksum(null), None)
    assert(!IdFormat.rorChecksumOk(null))
    assert(!IdFormat.rorChecksumOk("02mhbdp9"))
  }
}
