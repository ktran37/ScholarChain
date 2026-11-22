package org.scholarchain.entityresolution

import java.nio.charset.StandardCharsets
import java.security.MessageDigest

import org.scholarchain.core.Hashing
import org.scholarchain.entityresolution.run.*

/** P15-WO-43. Experiment B2 (snapshot-2026-11-25, Hadoop run run-7a83e0dad331461d1d7c784e9f91b3b4)
  * was refused with `in-memory resolution failed: NegativeArraySizeException`. Root cause: on JDK
  * 17, `String.getBytes(UTF_8)` of a String that holds any non-Latin-1 char allocates `new
  * byte[length * 3]` (`String.encodeUTF8_UTF16`), an Int product that wraps negative once the
  * length passes 715,827,882 chars. `ResolveEntry.prepare` hashed the whole
  * `match-candidates.jsonl` text with `Hashing.textHash`, which calls exactly that (B2: about
  * 812,970,000 chars; the local B K=5 export from P15-WO-38: 853,227,395 chars, 10 of them
  * non-Latin-1, giving -1,735,285,111).
  *
  * The size test builds one String just past the bound (1.43 GB of heap as UTF-16), so it needs a
  * test heap of at least 3 GiB; on a smaller heap it is skipped with a message, never silently.
  */
class LargeInputOverflowSpec extends munit.FunSuite {
  override val munitTimeout = scala.concurrent.duration.Duration(300, "s")

  // the first length whose `length * 3` wraps negative as an Int
  private val OverflowChars: Int = Int.MaxValue / 3 + 1

  test("the overflow bound: 715,827,883 chars * 3 wraps negative as an Int") {
    assertEquals(OverflowChars, 715827883)
    assert(OverflowChars * 3 < 0)
    assert((OverflowChars - 1) * 3 > 0)
    // B2's match-candidates.jsonl (812,970,409 bytes, so at most that many chars) and the local B
    // K=5 export (853,227,395 chars) are past it; A's (495,831,999 chars, Latin-1 only) is not
    assert(853227395 * 3 < 0)
    assertEquals(853227395 * 3, -1735285111)
    assert(495831999 * 3 > 0)
  }

  test(
    "a non-Latin-1 input text past the bound: Hashing.textHash throws, the resolver input hash and output bytes do not"
  ) {
    val need = 3L << 30
    assume(
      Runtime.getRuntime.maxMemory >= need,
      s"needs a test heap of at least $need bytes (max heap ${Runtime.getRuntime.maxMemory})"
    )
    val big = "ő" + "a".repeat(OverflowChars - 1)
    assertEquals(big.length, OverflowChars)
    // the condition is reached: this is the exception B2 recorded
    val e = intercept[NegativeArraySizeException](Hashing.textHash(big))
    assertEquals(e.getMessage, (OverflowChars * 3).toString)
    // the expected hash, computed independently: UTF-8 of U+0151 is C5 91, then 'a' bytes
    val md = MessageDigest.getInstance("SHA-256")
    md.update(Array(0xc5.toByte, 0x91.toByte))
    val block = Array.fill[Byte](1 << 20)('a'.toByte)
    var left = (OverflowChars - 1).toLong
    while (left > 0) {
      val k = math.min(left, block.length.toLong).toInt
      md.update(block, 0, k); left -= k
    }
    val expected = "sha256:" + Hashing.hex(md.digest())
    assertEquals(ResolveEntry.inputTextHash(big), expected)
    val bytes = ResolveEntry.outputBytes(big)
    assertEquals(bytes.length, OverflowChars + 1)
    assertEquals((bytes(0), bytes(1), bytes(2)), (0xc5.toByte, 0x91.toByte, 'a'.toByte))
    assertEquals(bytes(bytes.length - 1), 'a'.toByte)
  }

  test("the refusal detail names the exception, its message and where it was thrown") {
    val e = new NegativeArraySizeException("-1735285111")
    e.setStackTrace(
      Array(
        new StackTraceElement("java.lang.String", "encodeUTF8_UTF16", "String.java", 1288),
        new StackTraceElement("java.lang.String", "getBytes", "String.java", 1788),
        new StackTraceElement("org.scholarchain.core.Hashing$", "textHash", "Hashing.scala", 49),
        new StackTraceElement(
          "org.scholarchain.entityresolution.run.ResolveEntry$",
          "prepare",
          "ResolveEntry.scala",
          85
        )
      )
    )
    assertEquals(
      ResolveEntry.failureDetail(e),
      "in-memory resolution failed: NegativeArraySizeException: -1735285111" +
        " at java.lang.String.encodeUTF8_UTF16(String.java:1288)" +
        " <- org.scholarchain.core.Hashing$.textHash(Hashing.scala:49)"
    )
  }

  test("the refusal detail names the root cause, stays on one line and fits the job's 300 chars") {
    val root = new IllegalStateException("line one\nline two " + "x" * 500)
    root.setStackTrace(
      Array(new StackTraceElement("org.scholarchain.entityresolution.run.X", "f", "X.scala", 7))
    )
    val outer = new RuntimeException("wrapper", root)
    outer.setStackTrace(Array(new StackTraceElement("scala.util.Try$", "apply", "Try.scala", 1)))
    val d = ResolveEntry.failureDetail(outer)
    assert(
      d.startsWith(
        "in-memory resolution failed: RuntimeException; root cause IllegalStateException: line one line two x"
      ),
      d
    )
    assert(d.endsWith(" at org.scholarchain.entityresolution.run.X.f(X.scala:7)"), d)
    assert(!d.contains("\n"), d)
    assert(d.length <= 300, d.length.toString)
  }

  test("runInMemory reports the thrown exception with its frame, not only its class name") {
    val r = ResolveEntry.runInMemory(
      ResolveSource.Phase4(null, "", None, includeCoauthorPairs = false, "phase4:null"),
      ResolveCli.DefaultDecidedAt
    )
    val d = r.left.toOption.getOrElse(fail(s"expected a refusal, got $r"))
    assert(d.startsWith("in-memory resolution failed: NullPointerException"), d)
    assert(
      d.contains("org.scholarchain.entityresolution.run.ResolveEntry$.prepare(ResolveEntry.scala:"),
      d
    )
  }

  test("output bytes of an ordinary text are String.getBytes(UTF_8)") {
    val s = "Erdős 😀 Gödel 李\n"
    assert(ResolveEntry.outputBytes(s).sameElements(s.getBytes(StandardCharsets.UTF_8)))
    assertEquals(ResolveEntry.inputTextHash(s), Hashing.textHash(s))
  }
}
