package org.scholarchain.core

import munit.FunSuite

import ViolationCode.*

/** Time-window rules: the start year must not exceed the end year, and both are four-digit years.
  */
class TimeWindowSpec extends FunSuite with TestSupport {

  test("a window with start before end is accepted and has a stable label") {
    val w = TimeWindow(2015, 2026)
    assertEquals(w.startYear, 2015)
    assertEquals(w.endYear, 2026)
    assertEquals(w.label, "2015-2026")
  }

  test("a single-year window is accepted") {
    assertEquals(TimeWindow(2020, 2020).label, "2020-2020")
  }

  test("a window whose start year exceeds its end year is rejected by the constructor") {
    val e = intercept[ContractViolationException](TimeWindow(2026, 2015))
    assertEquals(e.violations.map(_.code), Vector(INVALID_TIME_WINDOW))
  }

  test("of returns a violation instead of throwing") {
    assertEquals(codeOf(TimeWindow.of(2026, 2015)), INVALID_TIME_WINDOW)
    assertEquals(ok(TimeWindow.of(2000, 2005)), TimeWindow(2000, 2005))
  }

  test("years outside the four-digit range are rejected") {
    assertEquals(codeOf(TimeWindow.of(999, 2000)), INVALID_TIME_WINDOW)
    assertEquals(codeOf(TimeWindow.of(2000, 10000)), INVALID_TIME_WINDOW)
    assertEquals(codeOf(TimeWindow.of(-1, 2000)), INVALID_TIME_WINDOW)
  }

  test("check reports every problem with the given path") {
    val vs = TimeWindow.check("window", 2026, 2015)
    assertEquals(vs.map(_.code), Vector(INVALID_TIME_WINDOW))
    assertEquals(vs.head.path, "window")
    assertEquals(TimeWindow.check("window", 2015, 2026), Vector.empty)
    assertEquals(TimeWindow.check("window", 0, 0).size, 2)
  }

  test("contains is inclusive at both ends") {
    val w = TimeWindow(2015, 2026)
    assert(w.contains(2015))
    assert(w.contains(2026))
    assert(!w.contains(2014))
    assert(!w.contains(2027))
  }

  test("an optional year range checks only when both ends are present") {
    assertEquals(
      TimeWindow.checkOptional("c", Some(2026), Some(2015)).map(_.code),
      Vector(INVALID_TIME_WINDOW)
    )
    assertEquals(TimeWindow.checkOptional("c", Some(2015), None), Vector.empty)
    assertEquals(TimeWindow.checkOptional("c", None, Some(2015)), Vector.empty)
    assertEquals(TimeWindow.checkOptional("c", None, None), Vector.empty)
  }

  test("the boundary years 1000 and 9999 are accepted") {
    assertEquals(TimeWindow(1000, 1000).label, "1000-1000")
    assertEquals(TimeWindow(9999, 9999).label, "9999-9999")
    assertEquals(TimeWindow(1000, 9999).label, "1000-9999")
    assertEquals(ok(TimeWindow.of(1000, 9999)), TimeWindow(1000, 9999))
    assertEquals(TimeWindow.yearRange("y", 1000), Vector.empty[Violation])
    assertEquals(TimeWindow.yearRange("y", 9999), Vector.empty[Violation])
    assertEquals(TimeWindow.yearRange("y", 999).map(_.code), Vector(INVALID_TIME_WINDOW))
    assertEquals(TimeWindow.yearRange("y", 10000).map(_.code), Vector(INVALID_TIME_WINDOW))
  }
}
