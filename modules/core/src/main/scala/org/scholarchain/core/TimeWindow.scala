package org.scholarchain.core

import ViolationCode.*

/** An inclusive range of calendar years. The constructor rejects a start year after the end year
  * and years outside `MinYear..MaxYear`, by throwing `ContractViolationException` (decoding turns
  * that into a `Left`). A single-year window (`start == end`) is valid.
  */
final case class TimeWindow(startYear: Int, endYear: Int) {
  TimeWindow.check("$", startYear, endYear) match {
    case vs if vs.nonEmpty => throw new ContractViolationException(vs)
    case _                 => ()
  }

  /** Stable text form used in IDs: `2015-2026`. */
  def label: String = s"$startYear-$endYear"

  def contains(year: Int): Boolean = year >= startYear && year <= endYear
}

object TimeWindow {

  given rw: ScholarPickler.ReadWriter[TimeWindow] = ScholarPickler.macroRW

  /** Smallest and largest accepted year: four-digit years. */
  val MinYear: Int = 1000
  val MaxYear: Int = 9999

  /** All violations of a window with these ends; empty when valid. */
  def check(path: String, startYear: Int, endYear: Int): Vector[Violation] = {
    val order =
      if (startYear > endYear)
        Vector(
          Violation(
            INVALID_TIME_WINDOW,
            path,
            s"start year $startYear exceeds end year $endYear"
          )
        )
      else Vector.empty
    order ++ yearRange(s"$path.startYear", startYear) ++ yearRange(s"$path.endYear", endYear)
  }

  /** Like `check` for a pair of optional ends (for example `yearFrom` and `yearTo`): the order is
    * checked only when both are present, and each present year is range-checked.
    */
  def checkOptional(path: String, from: Option[Int], to: Option[Int]): Vector[Violation] =
    (from, to) match {
      case (Some(s), Some(e)) => check(path, s, e)
      case _                  =>
        from.toVector.flatMap(yearRange(s"$path.from", _)) ++
          to.toVector.flatMap(yearRange(s"$path.to", _))
    }

  /** The window, or the violation instead of an exception. */
  def of(startYear: Int, endYear: Int): Either[Violation, TimeWindow] =
    check("$", startYear, endYear).headOption match {
      case Some(v) => Left(v)
      case None    => Right(TimeWindow(startYear, endYear))
    }

  /** Violation for a year outside the accepted range; empty when in range. A `Long` is checked
    * before any narrowing, so a value such as 4294969296 (2^32 + 2000) is rejected rather than
    * truncated to 2000.
    */
  def yearRange(path: String, year: Long): Vector[Violation] =
    if (year >= MinYear && year <= MaxYear) Vector.empty
    else
      Vector(
        Violation(INVALID_TIME_WINDOW, path, s"year $year is outside $MinYear..$MaxYear")
      )

  /** Violation for a year outside the accepted range; empty when in range. */
  def yearRange(path: String, year: Int): Vector[Violation] = yearRange(path, year.toLong)
}
