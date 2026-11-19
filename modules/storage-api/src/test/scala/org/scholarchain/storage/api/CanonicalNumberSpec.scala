package org.scholarchain.storage.api

import munit.FunSuite

/** P13B-R4-06: the stored form of DynamoDB numbers (`AttributeValue.canonicalNumber`,
  * `AttributeValue.canonical`, `Item.canonical`). Pure; no store and no network.
  */
class CanonicalNumberSpec extends FunSuite {

  import AttributeValue.canonicalNumber

  test("leading and trailing zeroes are trimmed; zero is 0; integers stay integers") {
    Vector(
      "1.50" -> "1.5",
      "007" -> "7",
      "-0040.10" -> "-40.1",
      "0.000" -> "0",
      "-0" -> "0",
      "20.0" -> "20",
      "100" -> "100",
      "0.0015" -> "0.0015",
      "12345678901234567890" -> "12345678901234567890",
      "-9223372036854775808" -> "-9223372036854775808"
    ).foreach((in, out) => assertEquals(canonicalNumber(in), out, in))
  }

  test("exponent notation is written in plain notation") {
    assertEquals(canonicalNumber("1E+2"), "100")
    assertEquals(canonicalNumber("2.0E+1"), "20")
    assertEquals(canonicalNumber("15e-4"), "0.0015")
  }

  test("every Long is already canonical (AttributeValue.num)") {
    Vector(0L, 1L, -1L, 42L, Long.MaxValue, Long.MinValue).foreach { n =>
      assertEquals(AttributeValue.canonical(AttributeValue.num(n)), AttributeValue.num(n))
    }
  }

  test("text that is not a number, or outside DynamoDB's precision or range, is unchanged") {
    Vector(
      "",
      "abc",
      " 1",
      "1 ",
      "1.2.3",
      "NaN",
      "Infinity",
      "1" * 39, // 39 significant digits
      "1E+126",
      "1E-131",
      "1e999999999",
      "9" * 201
    ).foreach(in => assertEquals(canonicalNumber(in), in, in))
    assertEquals(canonicalNumber("1" * 38), "1" * 38)
    assertEquals(canonicalNumber("9.99E+125"), "999" + "0" * 123)
    assertEquals(canonicalNumber("1E-130"), "0." + "0" * 129 + "1")
  }

  test("canonical reaches every N in L and M, and leaves S and BOOL alone") {
    val v = AttributeValue.M(
      Map(
        "a" -> AttributeValue.N("1.50"),
        "s" -> AttributeValue.S("1.50"),
        "b" -> AttributeValue.Bool(true),
        "l" -> AttributeValue.L(Vector(AttributeValue.N("007"), AttributeValue.M(Map()))),
        "m" -> AttributeValue.M(Map("x" -> AttributeValue.N("0.0")))
      )
    )
    assertEquals(
      AttributeValue.canonical(v),
      AttributeValue.M(
        Map(
          "a" -> AttributeValue.N("1.5"),
          "s" -> AttributeValue.S("1.50"),
          "b" -> AttributeValue.Bool(true),
          "l" -> AttributeValue.L(Vector(AttributeValue.N("7"), AttributeValue.M(Map()))),
          "m" -> AttributeValue.M(Map("x" -> AttributeValue.N("0")))
        )
      )
    )
  }

  test("Item.canonical: two items that differ only in number text are the same stored item") {
    val a = Item(Map("k" -> AttributeValue.S("x"), "n" -> AttributeValue.N("1.0")))
    val b = Item(Map("k" -> AttributeValue.S("x"), "n" -> AttributeValue.N("1")))
    assertNotEquals(a, b)
    assertEquals(a.canonical, b.canonical)
    assertEquals(b.canonical, b)
    assertNotEquals(
      a.canonical,
      Item(Map("k" -> AttributeValue.S("x"), "n" -> AttributeValue.N("1.01")))
    )
  }
}
