package org.scholarchain.rag.safety

import java.text.Normalizer
import java.util.Locale

/** The safe-text rule (`rag-safe-text/2`; `/1` Phase 9 repair 07; human decision 2026-11-14
  * "Sanitize + always show ID", extended to every stored or user string the runtime writes into an
  * answer, an abstention or an audit reason: review round 1 findings 1, 4 and 5, P9-F28, P9-F29).
  *
  * A string is written only when it is safe; otherwise the caller writes the stable identifier it
  * belongs to (researcher ID, work ID, institution ID) or a fixed phrase. Safe means that the
  * string, as a reader sees it, cannot read as a rendering form of `ClaimRender` (a statement of a
  * number, a relation, an identity or a context label):
  *
  *   1. it is cleaned (`UntrustedText.clean`) and normalized (NFC, one space per white-space run);
  *   2. it is in NFKC form already (no fullwidth or mathematical letters, ligatures, superscripts
  *      or other compatibility characters that display like ordinary letters, P9-F29);
  *   3. it holds no default-ignorable code point (invisible marks such as U+034F COMBINING GRAPHEME
  *      JOINER or the variation selectors, Hangul fillers), which `UntrustedText` keeps because
  *      they are not format characters (P9-F29);
  *   4. its letters are of one script (Common and Inherited aside; Han with Hiragana and Katakana,
  *      or Han with Hangul, count as one), so a homoglyph from another script cannot spell a word;
  *   5. a combining mark follows a letter, and at most `MaxMarks` marks follow one letter;
  *   6. its characters are of the kind's set (below), with no digit (except in a filter term);
  *   7. a full stop ends the string or ends an initial (one letter after the start, a space, a
  *      hyphen or another full stop: "K.", "F.P.", "J.-P."); an apostrophe stands between two
  *      letters; a hyphen stands between a letter (or an initial's full stop) and a letter; so no
  *      sentence end is followed by more text, whatever mark or apostrophe precedes it;
  *   8. none of the kind's form words is a word of its skeleton: the string decomposed (NFKD),
  *      combining marks removed, lower case (`Locale.ROOT`), and the Latin look-alike letters of
  *      the Cyrillic and Greek scripts mapped to Latin (`Confusables`), so "ІS", "İS", "аnd" are
  *      "is", "is", "and";
  *   9. (`/2`) every letter is of the allowlist and every combining mark of its letter's kind
  *      (`allowedLetter`, below).
  *
  * Kinds:
  *   - `name` (display names): at most 80 characters of letters, marks, spaces and `. - ' ’`; the
  *     form words are every `ClaimRender.RenderPhrases` entry, including the function words.
  *   - `queryName` (the user's name in a "may refer to" statement): a name that may also hold `, `
  *     (the `Family, Given` form).
  *   - `filter` terms (the folded question term of a ranking filter, quoted in `topic contains
  *     'TERM'`): a label of lower-case letters, ASCII digits and spaces. Digits are allowed here
  *     only: the term is the user's own folded text inside quotes, and without a form word no form
  *     can be spelled (every form holds a `DomainWords` word); the number check of
  *     `rag-claim-verifier/2` licenses the filter's digits (P9-F08).
  *   - `title` (publication titles) and `label` (institution names): at most 200 (title) or 120
  *     (label) characters, also `,`, `:` (followed by a space), `&`, and `?` or `!` as the last
  *     character; the form words are the rendering vocabulary (`DomainWords`, the `RenderPhrases`
  *     without the function words `and with has is in of the`). Without digits and without these
  *     words, no form can be spelled: every form states a number, an identifier or a form word.
  *
  * Choice (P9-F29): a full confusable skeleton (Unicode UTS #39) needs a data table that is not in
  * the JDK and no new library is approved, so the rule combines NFKC stability, default-ignorable
  * removal, single-script letters and a compact look-alike map for the two scripts whose letters
  * copy Latin ones. A name that is refused is still shown as its researcher ID, so the cost of a
  * false refusal is a less readable sentence, never a false one.
  *
  * `/2` (Phase 9 repair 09, P9-F31, test-engineer repair 08 R08-4): the letters are an allowlist,
  * not a list of look-alikes. `/1` let through any letter of one script, so a look-alike inside the
  * Latin script (LATIN SMALL LETTER ALPHA in "and", Latin small capitals spelling "AND") or a
  * script built from Latin shapes (Cherokee, Lisu) spelled a form word that the skeleton could not
  * see. Rule 9 (`allowedLetter`): every letter must be
  *   - Latin whose NFKD base (first code point of its compatibility decomposition) is an ASCII
  *     letter `A-Z a-z` (every accented letter: "é", "ş", "ễ", "İ");
  *   - or a letter of the closed set `LatinExtra`: the Latin letters without an ASCII base that the
  *     orthographies of personal names use (German, Nordic, Icelandic, Polish, South Slavic,
  *     Maltese, Turkish, Azerbaijani): `ß ẞ Æ æ Ø ø Œ œ Þ þ Ð ð Đ đ Ł ł Ħ ħ ı Ə ə`, plus the
  *     Katakana prolonged sound mark `ー` (script Common, used inside Katakana names). Those that
  *     look like an ASCII letter with a stroke are read as that letter in the skeleton (`ø`=o,
  *     `ð`=`đ`=d, `ł`=l, `ħ`=h, `ı`=i, `ə`=e), so "øf" is "of";
  *   - or Greek whose NFKD base is a letter of the Greek alphabet (U+0391 to U+03A9, U+03B1 to
  *     U+03C9, not the archaic or symbol letters such as lunate sigma U+03F2 or yot U+03F3);
  *   - or Cyrillic whose NFKD base is a basic Cyrillic letter (U+0400 to U+045F, and Ukrainian
  *     U+0490, U+0491; not the extended letters such as U+04BB SHHA or U+0501 KOMI DE); Greek and
  *     Cyrillic look-alikes of Latin letters are still read through `Confusables`;
  *   - or a letter of the scripts `OtherScripts` (Han, Hiragana, Katakana, Hangul, Arabic, Hebrew,
  *     Devanagari, Bengali, Gurmukhi, Gujarati, Tamil, Telugu, Kannada, Malayalam, Thai), none of
  *     which has letters shaped like Latin ones. Any other letter (IPA and phonetic letters, small
  *     capitals, Cherokee, Lisu, Armenian, Coptic, and every script not listed) makes the string
  *     unsafe: it is written as its ID. Combining marks (rule 5) after a Latin, Greek or Cyrillic
  *     letter must be Combining Diacritical Marks (U+0300 to U+036F); after a letter of another
  *     allowed script, a mark of that script or of the Inherited script. Justification: an
  *     allowlist fails closed (a script or letter nobody listed is refused), while a look-alike map
  *     fails open for every letter it misses; the cost of a refusal is the ID in place of the name.
  */
object SafeText {

  val RuleVersion: String = "rag-safe-text/2"

  val MaxNameChars: Int = 80
  val MaxTitleChars: Int = 200
  val MaxLabelChars: Int = 120
  val MaxMarks: Int = 2

  /** Words and phrases of the rendering forms (`ClaimRender`, `rag-claim-render/3`). */
  val RenderPhrases: Vector[String] = Vector(
    "is researcher",
    "may refer to",
    "the name",
    "a name of the question",
    "ranked by",
    "researcher",
    "researchers",
    "resolution",
    "identity",
    "unresolved",
    "coauthored",
    "coauthor",
    "coauthors",
    "coauthorship",
    "publication",
    "publications",
    "ranked",
    "candidate",
    "continued",
    "position",
    "positions",
    "tied",
    "tie",
    "incomplete",
    "connected",
    "path",
    "hop",
    "hops",
    "component",
    "community",
    "communities",
    "members",
    "joint",
    "largest",
    "team",
    "degree",
    "bridge",
    "importance",
    "participation",
    "coefficient",
    "betweenness",
    "coreness",
    "titled",
    "title",
    "authors",
    "semantic",
    "context",
    "source",
    "evidence",
    "and",
    "with",
    "has",
    "is",
    "in",
    "of",
    "the"
  )

  /** The function words of `RenderPhrases`; a title or label may hold them. */
  val FunctionWords: Set[String] = Set("and", "with", "has", "is", "in", "of", "the")

  /** `RenderPhrases` without the function words (the form words of titles and labels). */
  val DomainWords: Vector[String] = RenderPhrases.filterNot(FunctionWords)

  /** Default_Ignorable_Code_Point ranges (Unicode DerivedCoreProperties). */
  private val Ignorable: Vector[(Int, Int)] = Vector(
    0x00ad -> 0x00ad,
    0x034f -> 0x034f,
    0x061c -> 0x061c,
    0x115f -> 0x1160,
    0x17b4 -> 0x17b5,
    0x180b -> 0x180f,
    0x200b -> 0x200f,
    0x202a -> 0x202e,
    0x2060 -> 0x206f,
    0x3164 -> 0x3164,
    0xfe00 -> 0xfe0f,
    0xfeff -> 0xfeff,
    0xffa0 -> 0xffa0,
    0xfff0 -> 0xfff8,
    0x1bca0 -> 0x1bca3,
    0x1d173 -> 0x1d17a,
    0xe0000 -> 0xe0fff
  )

  def ignorable(cp: Int): Boolean = Ignorable.exists((a, b) => cp >= a && cp <= b)

  /** Cyrillic and Greek letters, in lower case, whose lower- or upper-case form looks like a Latin
    * letter, mapped to that letter (the skeleton is lower case, so a capital such as Cyrillic `Н`
    * or Greek `Η` arrives as `н` or `η` and is read as `h`).
    */
  val Confusables: Map[Int, Char] = Map(
    // Cyrillic
    0x0430 -> 'a',
    0x0432 -> 'b',
    0x0441 -> 'c',
    0x0501 -> 'd',
    0x0435 -> 'e',
    0x0451 -> 'e',
    0x04bb -> 'h',
    0x043d -> 'h',
    0x0456 -> 'i',
    0x0457 -> 'i',
    0x04cf -> 'i',
    0x0458 -> 'j',
    0x043a -> 'k',
    0x043c -> 'm',
    0x043e -> 'o',
    0x0440 -> 'p',
    0x051b -> 'q',
    0x0455 -> 's',
    0x0442 -> 't',
    0x0443 -> 'y',
    0x051d -> 'w',
    0x0445 -> 'x',
    // Greek
    0x03b1 -> 'a',
    0x03b2 -> 'b',
    0x03b5 -> 'e',
    0x03b6 -> 'z',
    0x03b7 -> 'h',
    0x03b9 -> 'i',
    0x03ba -> 'k',
    0x03bc -> 'm',
    0x03bd -> 'n',
    0x03bf -> 'o',
    0x03c1 -> 'p',
    0x03c4 -> 't',
    0x03c5 -> 'y',
    0x03c7 -> 'x',
    // Latin dotless i
    0x0131 -> 'i',
    // the closed Latin set (`LatinExtra`, `/2`): letters that look like an ASCII letter with a
    // stroke or a bar
    0x00f8 -> 'o',
    0x00f0 -> 'd',
    0x0111 -> 'd',
    0x0142 -> 'l',
    0x0127 -> 'h',
    0x0259 -> 'e'
  )

  /** The closed set of Latin letters with no ASCII base that personal names use (rule 9), and the
    * Katakana prolonged sound mark.
    */
  val LatinExtra: Set[Int] = Set(
    0x00df, // sharp s
    0x1e9e, // capital sharp s
    0x00c6, 0x00e6, // ae
    0x00d8, 0x00f8, // o with stroke
    0x0152, 0x0153, // oe
    0x00de, 0x00fe, // thorn
    0x00d0, 0x00f0, // eth
    0x0110, 0x0111, // d with stroke
    0x0141, 0x0142, // l with stroke
    0x0126, 0x0127, // h with stroke
    0x0131, // dotless i
    0x018f, 0x0259, // schwa
    0x30fc // Katakana-Hiragana prolonged sound mark (script Common)
  )

  /** The scripts other than Latin, Greek and Cyrillic whose letters are allowed (rule 9). */
  val OtherScripts: Set[Character.UnicodeScript] = {
    import Character.UnicodeScript.*
    Set(
      HAN,
      HIRAGANA,
      KATAKANA,
      HANGUL,
      ARABIC,
      HEBREW,
      DEVANAGARI,
      BENGALI,
      GURMUKHI,
      GUJARATI,
      TAMIL,
      TELUGU,
      KANNADA,
      MALAYALAM,
      THAI
    )
  }

  private def nfkdBase(cp: Int): Int =
    Normalizer.normalize(new String(Character.toChars(cp)), Normalizer.Form.NFKD).codePointAt(0)

  private def asciiLetter(cp: Int): Boolean = (cp >= 'A' && cp <= 'Z') || (cp >= 'a' && cp <= 'z')
  private def greekLetter(cp: Int): Boolean =
    (cp >= 0x0391 && cp <= 0x03a9 && cp != 0x03a2) || (cp >= 0x03b1 && cp <= 0x03c9)
  private def cyrillicLetter(cp: Int): Boolean =
    (cp >= 0x0400 && cp <= 0x045f) || cp == 0x0490 || cp == 0x0491

  /** Rule 9: a letter of the allowlist (see the object comment). */
  def allowedLetter(cp: Int): Boolean = {
    import Character.UnicodeScript.*
    Character.isLetter(cp) && {
      val base = nfkdBase(cp)
      LatinExtra(cp) || (Character.UnicodeScript.of(cp) match {
        case LATIN    => asciiLetter(base)
        case GREEK    => greekLetter(base)
        case CYRILLIC => cyrillicLetter(base)
        case s        => OtherScripts(s)
      })
    }
  }

  /** Rule 9 for a combining mark after the letter `base`. */
  private def allowedMark(mark: Int, base: Int): Boolean = {
    import Character.UnicodeScript.*
    Character.UnicodeScript.of(base) match {
      case LATIN | GREEK | CYRILLIC | COMMON => mark >= 0x0300 && mark <= 0x036f
      case s                                 =>
        val ms = Character.UnicodeScript.of(mark)
        ms == s || ms == INHERITED
    }
  }

  private enum Kind(
      val max: Int,
      val extra: Set[Int],
      val words: Vector[String],
      val digits: Boolean = false
  ) {
    case Name extends Kind(MaxNameChars, Set.empty, RenderPhrases)
    case QueryName extends Kind(MaxNameChars, Set(','), RenderPhrases)
    case Title extends Kind(MaxTitleChars, Set(',', ':', '&', '?', '!'), DomainWords)
    case Label extends Kind(MaxLabelChars, Set(',', ':', '&', '?', '!'), DomainWords)
    case Term extends Kind(MaxLabelChars, Set.empty, DomainWords, digits = true)
  }

  private val Space = "(?U)\\s+".r

  private def normalize(s: String): String =
    Space.replaceAllIn(Normalizer.normalize(s, Normalizer.Form.NFC), " ").trim

  /** The lower-case skeleton words of a string (see rule 8). */
  def skeletonWords(s: String): Vector[String] = {
    val decomposed = Normalizer.normalize(s, Normalizer.Form.NFKD).toLowerCase(Locale.ROOT)
    val sb = new StringBuilder
    decomposed.codePoints().forEach { cp =>
      if (isMark(cp)) ()
      else if (Character.isLetter(cp))
        Confusables.get(cp) match {
          case Some(c) => sb.append(c)
          case None    => sb.appendAll(Character.toChars(cp))
        }
      else sb.append(' ')
    }
    sb.toString.split(" ").toVector.filter(_.nonEmpty)
  }

  private def isMark(cp: Int): Boolean = {
    val t = Character.getType(cp)
    t == Character.NON_SPACING_MARK || t == Character.COMBINING_SPACING_MARK ||
    t == Character.ENCLOSING_MARK
  }

  private val CjkJapanese: Set[Character.UnicodeScript] = {
    import Character.UnicodeScript.*
    Set(HAN, HIRAGANA, KATAKANA)
  }
  private val CjkKorean: Set[Character.UnicodeScript] = {
    import Character.UnicodeScript.*
    Set(HAN, HANGUL)
  }

  private def oneScript(cps: Vector[Int]): Boolean = {
    import Character.UnicodeScript.*
    val scripts = cps
      .filter(cp => Character.isLetter(cp) || isMark(cp))
      .map(Character.UnicodeScript.of)
      .filterNot(s => s == COMMON || s == INHERITED)
      .toSet
    scripts.size <= 1 || scripts.subsetOf(CjkJapanese) || scripts.subsetOf(CjkKorean)
  }

  private def check(raw: String, kind: Kind): Option[String] = {
    val n = normalize(UntrustedText.clean(raw, 4 * kind.max))
    val cps = n.codePoints().toArray.toVector
    def at(i: Int): Int = if (i >= 0 && i < cps.size) cps(i) else -1
    def letter(i: Int) = at(i) >= 0 && Character.isLetter(at(i))
    val last = cps.size - 1
    def allowed(i: Int): Boolean = {
      val cp = cps(i)
      if (Character.isLetter(cp)) allowedLetter(cp)
      else if (kind.digits && cp >= '0' && cp <= '9') true
      else if (isMark(cp)) {
        // a mark follows a letter, at most MaxMarks marks after one letter, of the letter's kind
        val base = (i - 1 to 0 by -1).find(j => !isMark(cps(j)))
        base.exists(letter) && Character.getType(cp) != Character.ENCLOSING_MARK &&
        i - base.get <= MaxMarks && allowedMark(cp, cps(base.get))
      } else
        cp match {
          case ' ' => true
          case '.' =>
            // the end, or the end of an initial: one letter after start, space, hyphen or '.'
            i == last || (letter(i - 1) && Set(-1, ' '.toInt, '-'.toInt, '.'.toInt)(at(i - 2)))
          case '\'' | '’' => letter(i - 1) && letter(i + 1)
          case '-'        => (letter(i - 1) || at(i - 1) == '.') && letter(i + 1)
          case ','        => kind.extra(',') && letter(i - 1) && at(i + 1) == ' '
          case ':'        => kind.extra(':') && at(i + 1) == ' '
          case '&'        => kind.extra('&') && at(i - 1) == ' ' && at(i + 1) == ' '
          case '?' | '!'  => kind.extra(cp) && i == last
          case _          => false
        }
    }
    val words = skeletonWords(n)
    val joined = words.mkString(" ", " ", " ")
    Option.when(
      n.nonEmpty && n.length <= kind.max && cps.exists(Character.isLetter) &&
        Normalizer.normalize(n, Normalizer.Form.NFKC) == n && !cps.exists(ignorable) &&
        oneScript(cps) && cps.indices.forall(allowed) &&
        !kind.words.exists(p => joined.contains(s" $p "))
    )(n)
  }

  /** A display name as written, or None (write the researcher ID). */
  def name(s: String): Option[String] = Option(s).flatMap(check(_, Kind.Name))

  /** The user's query name as written, or None (write the fixed phrase). */
  def queryName(s: String): Option[String] = Option(s).flatMap(check(_, Kind.QueryName))

  /** A publication title as written, or None (write the work ID only). */
  def title(s: String): Option[String] = Option(s).flatMap(check(_, Kind.Title))

  /** An institution name or a filter term as written, or None (write the ID or a fixed phrase). */
  def label(s: String): Option[String] = Option(s).flatMap(check(_, Kind.Label))

  private val FilterRe = "^(topic|institution) contains '([^']*)'$".r

  /** A ranking filter (`topic contains 'TERM'`, `institution contains 'TERM'`, the folded question
    * term) as written: the term only when it is a safe label, else a fixed phrase.
    */
  def filter(f: String): String = Option(f).getOrElse("") match {
    case FilterRe(kind, term) =>
      Option(term)
        .flatMap(check(_, Kind.Term))
        .fold(s"$kind contains a term of the question (not shown: not safe text)")(t =>
          s"$kind contains '$t'"
        )
    case _ => "a filter (not shown: not safe text)"
  }
}
