package org.scholarchain.core

/** The author-index convention shared by all modules.
  *
  *   - An ORDINAL is zero-based: `AuthorMention.ordinal` and `AuthorshipRecord.authorOrdinal`.
  *   - A POSITION is one-based: `CoauthorPairCandidate.authorPositionA/B`, valid in
  *     `[1, teamSize]`.
  *   - `position = ordinal + 1`.
  *
  * A join between mentions/authorship and pair candidates should convert with this object;
  * comparing a raw ordinal to a position is off by one (ordinal 0 is position 1, and the last
  * author's ordinal `teamSize - 1` is position `teamSize`). This is a convention: no validator in
  * `core` enforces that callers use these helpers.
  */
object AuthorPosition {

  /** One-based position for a zero-based ordinal. Valid ordinals are `[0, Int.MaxValue)`. A
    * negative ordinal, and `Int.MaxValue` (because `ordinal + 1` would overflow), return an
    * `INVALID_VALUE` violation at path `"ordinal"`.
    */
  def fromOrdinal(ordinal: Int): Either[Violation, Int] =
    if (ordinal < 0 || ordinal == Int.MaxValue)
      Left(Violation(ViolationCode.INVALID_VALUE, "ordinal", "must be within [0, Int.MaxValue)"))
    else Right(ordinal + 1)

  /** Zero-based ordinal for a one-based position. A position below 1 returns an `INVALID_VALUE`
    * violation.
    */
  def toOrdinal(position: Int): Either[Violation, Int] =
    if (position < 1)
      Left(Violation(ViolationCode.INVALID_VALUE, "position", "must be at least 1"))
    else Right(position - 1)
}
