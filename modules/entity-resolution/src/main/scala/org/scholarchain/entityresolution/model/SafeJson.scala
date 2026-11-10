package org.scholarchain.entityresolution.model

/** JSON parsing with a size and a nesting guard (P5-WO-26, A9 and B9).
  *
  * `ujson.read` is recursive: a line of a few thousand `[` raises `StackOverflowError`, which is a
  * `VirtualMachineError` and therefore NOT caught by `scala.util.Try`. The guard scans the text
  * once (string literals and escapes are skipped), rejects a text longer than `maxChars` or nested
  * deeper than [[MaxDepth]] before any recursive parse, and throws [[Rejected]], an ordinary
  * exception that the existing `Try` wrappers turn into a clean refusal. Syntax errors are left to
  * `ujson`.
  */
object SafeJson {

  /** Deepest accepted nesting of arrays and objects. The records of every contract read here nest
    * fewer than 10 levels.
    */
  val MaxDepth = 100

  /** Default size cap of one JSON text (16 MiB of characters). */
  val DefaultMaxChars = 16 * 1024 * 1024

  /** `reason` is `TOO_LARGE` or `NOT_JSON`. */
  final case class Rejected(reason: String, detail: String) extends RuntimeException(detail)

  /** The first reason the text is refused by the guard, or none. */
  def check(text: String, maxChars: Int = DefaultMaxChars): Option[(String, String)] =
    if (text.length > maxChars)
      Some(("TOO_LARGE", s"JSON text has ${text.length} characters, more than the cap $maxChars"))
    else {
      var depth = 0
      var i = 0
      var inString = false
      var result: Option[(String, String)] = None
      while (i < text.length && result.isEmpty) {
        val c = text.charAt(i)
        if (inString) {
          if (c == '\\') i += 1
          else if (c == '"') inString = false
        } else
          c match {
            case '"'       => inString = true
            case '[' | '{' =>
              depth += 1
              if (depth > MaxDepth)
                result = Some(("NOT_JSON", s"JSON nesting is deeper than $MaxDepth levels"))
            case ']' | '}' => depth -= 1
            case _         => ()
          }
        i += 1
      }
      result
    }

  /** Parses `text` after the guard; throws [[Rejected]] or the `ujson` parse exception. */
  def parse(text: String, maxChars: Int = DefaultMaxChars): ujson.Value =
    check(text, maxChars) match {
      case Some((reason, detail)) => throw Rejected(reason, detail)
      case None                   =>
        try ujson.read(text)
        catch {
          // belt and braces: the scan cannot see every pathological shape
          case _: StackOverflowError => throw Rejected("NOT_JSON", "JSON nesting is too deep")
        }
    }
}
