package org.scholarchain.rag.safety

/** Retrieved and user-supplied text is untrusted data (law 11). Every such string that reaches a
  * prompt, a semantic context, an evidence fact, an answer or an audit record passes through
  * `clean` first (rule version `RuleVersion`):
  *
  *   1. `null` is the empty string;
  *   2. bidirectional controls and other invisible format characters (Unicode `Cf`, for example
  *      U+200B ZERO WIDTH SPACE, U+202E RIGHT-TO-LEFT OVERRIDE, U+FEFF) are removed, so a value
  *      cannot reorder how it is displayed or hide characters;
  *   3. every run of whitespace, control characters (`Cc`, C0, DEL and C1) and line or paragraph
  *      separators becomes one space, and the ends are trimmed, so a value cannot inject line
  *      structure (a fake "SYSTEM:" line or the end of a prompt block);
  *   4. the prompt block markers (`BEGIN_...`, `END_...`, and the block names in `BlockNames`) are
  *      replaced by `[marker]`, so a value cannot close or open a block of the prompt;
  *   5. the result is cut to at most `maxChars` UTF-16 units, never between the halves of a
  *      surrogate pair; a cut value ends with `...`.
  *
  * Cleaning is not a defence by itself: the prompts tell the model that the blocks are data, and
  * the claim verifier checks every number and identity against the evidence bundle whatever the
  * model writes. Cleaning keeps the data from changing the prompt's structure.
  */
object UntrustedText {

  val RuleVersion: String = "rag-untrusted-text/1"

  /** Names of the prompt blocks (the files under `prompts/`). Text that names one is defanged. */
  val BlockNames: Vector[String] = Vector(
    "SEMANTIC_CONTEXT",
    "GRAPH_EVIDENCE",
    "UNTRUSTED_DATA",
    "USER_QUESTION",
    "PLANNER_INPUT",
    "SYNTHESIS_INPUT"
  )

  private val Format = "[\\p{Cf}]".r
  private val Space = "[\\s\\p{Cc}\\p{Zl}\\p{Zp}]+".r
  private val Marker =
    ("(?i)\\b(?:BEGIN|END)_[A-Z0-9_]+\\b|(?i)\\b(?:" + BlockNames.mkString("|") + ")\\b").r

  /** The cleaned text, at most `maxChars` UTF-16 units (see the object comment). */
  def clean(text: String, maxChars: Int): String = {
    if (text == null || maxChars <= 0) ""
    else {
      val visible = Format.replaceAllIn(text, "")
      val flat = Space.replaceAllIn(visible, " ").trim
      val defanged = Marker.replaceAllIn(flat, "[marker]")
      cut(defanged, maxChars)
    }
  }

  /** `s` cut to at most `max` UTF-16 units with `...` appended when cut; never inside a pair. */
  def cut(s: String, max: Int): String =
    if (s.length <= max) s
    else if (max <= 3) s.take(max).filterNot(Character.isSurrogate)
    else {
      val room = max - 3
      val at = if (Character.isHighSurrogate(s.charAt(room - 1))) room - 1 else room
      s.substring(0, at) + "..."
    }

  /** True when `text` is already in cleaned form for this bound (idempotence check). */
  def isClean(text: String, maxChars: Int): Boolean =
    text != null && clean(text, maxChars) == text
}
