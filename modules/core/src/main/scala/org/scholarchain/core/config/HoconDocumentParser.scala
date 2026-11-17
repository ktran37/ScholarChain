package org.scholarchain.core.config

import com.typesafe.config.{
  ConfigException,
  ConfigFactory,
  ConfigIncludeContext,
  ConfigIncluder,
  ConfigIncluderClasspath,
  ConfigIncluderFile,
  ConfigIncluderURL,
  ConfigList,
  ConfigObject,
  ConfigParseOptions,
  ConfigSyntax,
  ConfigValue,
  ConfigValueType
}
import org.scholarchain.core.{Violation, ViolationCode}

import java.io.File
import java.net.URL
import scala.jdk.CollectionConverters.*
import scala.util.control.NonFatal

/** `ConfigDocumentParser` for HOCON text, backed by `com.typesafe:config` (approval:
  * `docs/agent-runs/phase-03/human-gate-library-typesafeConfig.md`). Pure: text in, JSON tree out.
  *
  * Containment, so the library reads nothing but the string it is given:
  *   - it uses `ConfigFactory.parseString` with explicit CONF syntax only. It never calls
  *     `ConfigFactory.load`, `defaultOverrides`, `defaultReference`, or `systemProperties`, so
  *     system properties and files are not consulted;
  *   - `resolve` is never called, so HOCON's own `${...}` substitution (which can read system
  *     properties and the process environment) never runs. A quoted string such as
  *     `"${SCHOLARCHAIN_X}"` stays a plain string and is handled by `ConfigResolver` under its
  *     allowlist. An UNQUOTED `${...}` or `${?...}` is a HOCON substitution; it stays unresolved,
  *     and the document is rejected (`INVALID_VALUE`, path = document name, no value in the
  *     message);
  *   - a custom includer implementing all four includer interfaces answers every `include` with an
  *     empty object and records it, so no file, URL, or classpath resource is opened; any include
  *     makes the document rejected.
  *
  * Supported HOCON features (each pinned by a test in `HoconDocumentParserSpec`):
  *   - objects (braced, `key { ... }`, or dotted `a.b = 1`), arrays, and scalars (string, number,
  *     boolean, null);
  *   - `=`, `:` and `{` as key/value separators; unquoted and quoted keys; `#` and `//` comments;
  *     trailing commas;
  *   - duplicate keys: scalars are last-wins, objects merge key by key;
  *   - value concatenation: strings and numbers join as a string (`a = 1 2` is `"1 2"`), arrays
  *     join (`[1] [2]` is `[1,2]`), objects merge (`{x=1} {y=2}`);
  *   - unit-style values such as `10s` are plain strings; no unit is interpreted here;
  *   - quoted `"${NAME}"` placeholders stay strings for `ConfigResolver`.
  *
  * Rejected by THIS PARSER as `INVALID_VALUE`, path = document name, no document content in the
  * message:
  *   - `include` in any form, including `required(...)`, even for a nonexistent target; nothing is
  *     opened or merged, and the message is always the same fixed text;
  *   - unquoted substitutions `${X}` and `${?X}` that SURVIVE parsing (alone, in a concatenation,
  *     in an array, or merged with a later object) and the `+=` append operator (it expands to an
  *     unresolved self-reference);
  *   - triple-quoted strings (`"""..."""`): raw strings follow different quoting rules, so they are
  *     outside the subset;
  *   - documents longer than `MaxDocumentChars`, brackets nested deeper than `MaxNestingDepth`, and
  *     keys with more than `MaxKeySegments` dot-separated segments;
  *   - malformed text.
  *
  * Parser behaviour that is NOT a rejection:
  *   - an unquoted substitution that a LATER scalar overrides (`a = ${HOME}` then `a = 5`) is
  *     discarded by the library during parsing and the document is ACCEPTED. It is never resolved,
  *     so no environment variable or system property is read.
  *   - an integer beyond +/- 2^53 is returned as `+Infinity` (a `Right`), never rounded. The PARSER
  *     does not reject it; direct callers of the parser get that sentinel. The RESOLVER rejects it
  *     with the field path. The exact value of the written token decides (P11-R1-05): the same
  *     sentinel is returned for ANY number token beyond +/- 2^53, in decimal or exponent form too
  *     (`9007199254740993.0` and `9.007199254740993e15`, which a double would round to 2^53, and
  *     `1e20`), and for a fractional token whose double is a whole number (`9007199254740991.5`,
  *     `42.000000000000000001`), so an integer field never receives a value that differs from the
  *     one written. Such tokens are therefore refused in decimal fields too (no decimal field has a
  *     meaningful value beyond 2^53); ordinary decimals (`0.93`, `1.5`, `2.0`, `1e2`) are
  *     unchanged.
  *   - a number too large for a double (for example 100,000 digits) is returned by the library as a
  *     plain string (a `Right`). The RESOLVER then rejects it for numeric fields (wrong type) and
  *     for text fields that have a format check.
  *
  * Library exceptions and `StackOverflowError` are caught here and never leave this class.
  */
object HoconDocumentParser extends ConfigDocumentParser {

  /** Highest integer magnitude a JSON double holds exactly (2^53). */
  private val MaxSafeLong: Long = 1L << 53

  /** 2^53 as an exact decimal, for number tokens the library returns as a double. */
  private val MaxSafeDecimal: java.math.BigDecimal = java.math.BigDecimal.valueOf(MaxSafeLong)

  /** Maximum accepted document length, in characters (1 MiB of text). */
  val MaxDocumentChars: Int = 1024 * 1024

  /** Maximum accepted nesting of `{` and `[`; the real schema nests about 4 deep. */
  val MaxNestingDepth: Int = 64

  /** Maximum number of dot-separated segments in one key (`a.b.c` has 3). Equal to
    * `MaxNestingDepth`, because every segment of a dotted key is a nested object level.
    */
  val MaxKeySegments: Int = MaxNestingDepth

  private enum Scan {
    case Ok, TooDeep, TripleQuoted, TooManySegments
  }

  /** Cheap pre-scan, outside quoted strings and comments, that stops at the first violation:
    *   - bracket depth above `MaxNestingDepth`;
    *   - a triple-quote `"""` outside a quoted string. HOCON raw strings follow different rules (no
    *     escapes, may hold `"` and a trailing `\`), so they cannot be scanned with the escape-aware
    *     quote logic below; they are outside the supported subset and rejected;
    *   - a key with more than `MaxKeySegments` dot-separated segments. Dots are counted in the text
    *     before an `=`, `:` or `{` on the same line (quoted parts skipped, so `"a.b"` is one
    *     segment); dots in values (`1.5`, `a.b.c` after `=`) are cleared at the line or `,` end and
    *     are never checked.
    */
  private def scan(text: String): Scan = {
    var depth = 0
    var inQuote = false
    var dots = 0
    var result = Scan.Ok
    var i = 0
    val n = text.length
    while (i < n && result == Scan.Ok) {
      val c = text.charAt(i)
      val comment = c == '#' || (c == '/' && i + 1 < n && text.charAt(i + 1) == '/')
      if (inQuote) {
        if (c == '\\') i += 1
        else if (c == '"') inQuote = false
      } else if (c == '"') {
        if (i + 2 < n && text.charAt(i + 1) == '"' && text.charAt(i + 2) == '"')
          result = Scan.TripleQuoted
        else inQuote = true
      } else if (comment) {
        while (i < n && text.charAt(i) != '\n') i += 1
        dots = 0
      } else if (c == '.') {
        dots += 1
      } else if (c == '=' || c == ':' || c == '{') {
        if (dots + 1 > MaxKeySegments) result = Scan.TooManySegments
        dots = 0
        if (c == '{') {
          depth += 1
          if (depth > MaxNestingDepth) result = Scan.TooDeep
        }
      } else if (c == '[') {
        dots = 0
        depth += 1
        if (depth > MaxNestingDepth) result = Scan.TooDeep
      } else if (c == '}' || c == ']') {
        dots = 0
        if (depth > 0) depth -= 1
      } else if (c == ',' || c == '\n') {
        dots = 0
      }
      i += 1
    }
    result
  }

  /** Includer that opens nothing: records that an include was seen, returns an empty object. */
  private final class RejectingIncluder
      extends ConfigIncluder
      with ConfigIncluderFile
      with ConfigIncluderURL
      with ConfigIncluderClasspath {
    @volatile var seen: Boolean = false
    private def empty: ConfigObject = { seen = true; ConfigFactory.empty().root() }
    override def withFallback(fallback: ConfigIncluder): ConfigIncluder = this
    override def include(context: ConfigIncludeContext, what: String): ConfigObject = empty
    override def includeFile(context: ConfigIncludeContext, what: File): ConfigObject = empty
    override def includeURL(context: ConfigIncludeContext, what: URL): ConfigObject = empty
    override def includeResources(context: ConfigIncludeContext, what: String): ConfigObject =
      empty
  }

  private final class Unsupported(val reason: String) extends Exception(reason)

  def parse(documentName: String, text: String): Either[Vector[Violation], ujson.Value] =
    parseWith(documentName, text, defaultBuild)

  /** The library parse plus tree conversion; the only step that can throw. */
  private val defaultBuild: (String, ConfigParseOptions) => ujson.Value =
    (text, options) => convert(ConfigFactory.parseString(text, options).root())

  /** Test seam: `build` replaces the library parse and conversion, so a test can make it throw (for
    * example `StackOverflowError`) and check that nothing escapes.
    */
  private[config] def parseWith(
      documentName: String,
      text: String,
      build: (String, ConfigParseOptions) => ujson.Value
  ): Either[Vector[Violation], ujson.Value] = {
    def bad(message: String) =
      Left(Vector(Violation(ViolationCode.INVALID_VALUE, documentName, message)))
    val includer = new RejectingIncluder
    if (text.length > MaxDocumentChars)
      bad(s"exceeds the maximum document size of $MaxDocumentChars characters")
    else
      scan(text) match {
        case Scan.TooDeep =>
          bad(s"is nested deeper than the maximum of $MaxNestingDepth levels")
        case Scan.TripleQuoted =>
          bad("contains a triple-quoted string, which is not supported; use a quoted string")
        case Scan.TooManySegments =>
          bad(s"has a key with more than $MaxKeySegments dot-separated segments")
        case Scan.Ok => guarded(bad, includer, text, build)
      }
  }

  private def guarded(
      bad: String => Left[Vector[Violation], ujson.Value],
      includer: RejectingIncluder,
      text: String,
      build: (String, ConfigParseOptions) => ujson.Value
  ): Either[Vector[Violation], ujson.Value] = {
    try {
      val options = ConfigParseOptions
        .defaults()
        .setSyntax(ConfigSyntax.CONF)
        .setAllowMissing(false)
        .setIncluder(includer)
      val tree = build(text, options)
      if (includer.seen) bad("include directives are not supported in configuration documents")
      else Right(tree)
    } catch {
      case e: ConfigException.Parse =>
        val line = Option(e.origin()).map(_.lineNumber()).filter(_ > 0)
        bad(s"is not valid HOCON${line.fold("")(n => s" (near line $n)")}")
      case _: Unsupported | _: ConfigException.NotResolved =>
        bad(
          "contains an unquoted ${...} substitution or a += append, which are not supported; quote a substitution as \"${NAME}\" so the configuration resolver handles it"
        )
      case _: StackOverflowError | NonFatal(_) => bad("is not a readable HOCON document")
    }
  }

  private def convert(value: ConfigValue): ujson.Value = value.valueType() match {
    case ConfigValueType.OBJECT =>
      val out = ujson.Obj()
      value.asInstanceOf[ConfigObject].asScala.foreach((k, v) => out.obj.put(k, convert(v)))
      out
    case ConfigValueType.LIST =>
      ujson.Arr.from(value.asInstanceOf[ConfigList].asScala.map(convert))
    case ConfigValueType.STRING  => ujson.Str(value.unwrapped().asInstanceOf[String])
    case ConfigValueType.BOOLEAN => ujson.Bool(value.unwrapped().asInstanceOf[java.lang.Boolean])
    case ConfigValueType.NULL    => ujson.Null
    case ConfigValueType.NUMBER  =>
      value.unwrapped() match {
        // An integer beyond 2^53 cannot be held exactly; infinity makes the resolver reject it for
        // every numeric field and for a text field, instead of silently rounding it.
        // The library also returns a whole-valued decimal token (`9007199254740993.0`) as a Long,
        // after rounding it through a double, so the written token is compared too.
        case n @ (_: java.lang.Long | _: java.lang.Integer) =>
          val l = n.asInstanceOf[Number].longValue()
          val inRange = l <= MaxSafeLong && l >= -MaxSafeLong
          if (inRange && writtenAs(value, java.math.BigDecimal.valueOf(l))) ujson.Num(l.toDouble)
          else ujson.Num(Double.PositiveInfinity)
        case n: Number => fractional(value, n.doubleValue())
        case _         => throw new Unsupported("number")
      }
  }

  /** True unless the written token of `value` is a number whose exact value differs from `x`. A
    * token that cannot be read as a decimal keeps the library's value (the earlier behaviour).
    *
    * The token text comes from the public string conversion of a number (`getString` on the value,
    * which the library implements with the number's original text; probed with config 1.4.9:
    * `9007199254740993.0` reads back as that text, while `render` and `unwrapped` give the rounded
    * `9007199254740992`).
    */
  private def writtenAs(value: ConfigValue, x: java.math.BigDecimal): Boolean =
    try new java.math.BigDecimal(value.atKey(TokenKey).getString(TokenKey).trim).compareTo(x) == 0
    catch { case NonFatal(_) => true }

  private val TokenKey = "token"

  /** A number token that the library returned as a double (a decimal or exponent token that is not
    * a whole number within the long range). A whole double beyond +/- 2^53 (for example `1e20`), or
    * a whole double that differs from the written token (for example `9007199254740991.5` or
    * `42.000000000000000001`), becomes the `+Infinity` sentinel, like an integer beyond 2^53
    * (P11-R1-05). Any other value keeps its double, so ordinary decimals such as `0.93` are
    * unchanged and are not re-parsed.
    */
  private def fractional(value: ConfigValue, d: Double): ujson.Value =
    // Only a whole, finite double can differ from its token in the way the resolver would miss
    // (every double above 2^53 is whole); a non-whole double is kept without parsing the token.
    if (d.isNaN || d.isInfinite || !d.isWhole) ujson.Num(d)
    else if (
      new java.math.BigDecimal(d).abs.compareTo(MaxSafeDecimal) > 0 ||
      !writtenAs(value, new java.math.BigDecimal(d))
    ) ujson.Num(Double.PositiveInfinity)
    else ujson.Num(d)
}
