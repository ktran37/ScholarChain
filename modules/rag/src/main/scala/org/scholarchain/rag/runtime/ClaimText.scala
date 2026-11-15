package org.scholarchain.rag.runtime

import java.util.Locale

/** The number rule of `ClaimVerifier` (`rag-claim-text/3`; Phase 9 repair 01, narrowed in repairs
  * 03 and 05).
  *
  * `/3` (repair 05, P9-F24): the descriptive rule (2. below) is retired and no longer applied. It
  * checked free descriptive text against a banned-word list (`GraphStems`), and a word list cannot
  * bound what free text states ("wrote papers with", "works at", "are the same person" passed). A
  * descriptive claim now states no words of its own: its text is the context label of its cited
  * semantic hits (`ClaimRender.contextLabel`, `rag-claim-render/2`). `descriptiveProblems` is kept
  * unchanged as the record of the retired rule (tests show it does not catch those texts).
  *
  * `/1` (repair 01, P9-F01, P9-F06) bound the text of a graph claim by a closed vocabulary: words
  * licensed by the claim's verified assertions. That checked which words a claim used, not what
  * they said together (P9-F18: swapped names or values, a value on the wrong researcher, an ID on
  * the wrong name were VERIFIED), and some phrases were licensed by the assertion kind whatever the
  * stored value (P9-F19). From `/2` a graph claim's text is bound by `ClaimRender`
  * (`rag-claim-render/1`): it must equal the canonical rendering of its verified assertions. The
  * vocabulary (`Glue`, `KindPhrases`, `MetricPhrases`, `unbound`) is retired. What remains here,
  * unchanged from `/1`:
  *
  *   1. Number masking: literal spans licensed by the claim's VERIFIED assertions (researcher and
  *      work IDs, text values such as names, titles, component and community IDs, the neighbouring
  *      community ID, and from the cited facts an identity fact's resolution status and quoted
  *      query name, and a ranking fact's filter strings) are masked before the verifier reads the
  *      numbers of the text (`digits`), so a number inside a masked span is not a number of the
  *      claim (P9-F08); any other number needs an assertion.
  *   2. (retired in `/3`, not applied) The descriptive rule: a descriptive claim (only DESCRIPTION
  *      assertions) states no graph value; its text is free, but it may not use the graph-relation
  *      vocabulary (`GraphStems`), number words or identifiers, and states no number
  *      (`descriptiveProblems`).
  */
object ClaimText {

  val RuleVersion: String = "rag-claim-text/3"

  /** Number words: never licensed (a number is written in digits and carried by an assertion). */
  val NumberWords: Set[String] = Set(
    "zero",
    "one",
    "two",
    "three",
    "four",
    "five",
    "six",
    "seven",
    "eight",
    "nine",
    "ten",
    "eleven",
    "twelve",
    "thirteen",
    "fourteen",
    "fifteen",
    "sixteen",
    "seventeen",
    "eighteen",
    "nineteen",
    "twenty",
    "thirty",
    "forty",
    "fifty",
    "sixty",
    "seventy",
    "eighty",
    "ninety",
    "hundred",
    "hundreds",
    "thousand",
    "thousands",
    "million",
    "millions",
    "billion",
    "dozen",
    "dozens",
    "once",
    "twice",
    "thrice",
    "single",
    "double",
    "triple",
    "half",
    "first",
    "second",
    "third",
    "fourth",
    "fifth",
    "tenth",
    "last"
  )

  /** Word stems (prefixes) that state a graph fact; a descriptive claim may not use them. */
  val GraphStems: Vector[String] = Vector(
    "collaborat",
    "coauthor",
    "co-author",
    "path",
    "hop",
    "connect",
    "link",
    "bridg",
    "broker",
    "communit",
    "component",
    "rank",
    "degree",
    "coreness",
    "betweenness",
    "central",
    "neighbo",
    "joint",
    "together",
    "partner",
    "colleague",
    "mentor",
    "advis",
    "supervis",
    "strongest",
    "strongly",
    "stronger",
    "weakest",
    "largest",
    "biggest",
    "smallest",
    "most",
    "least",
    "best",
    "worst",
    "top",
    "highest",
    "lowest",
    "greatest",
    "leading",
    "more",
    "fewer",
    "less",
    "never",
    "not",
    "no",
    "none",
    "neither",
    "nor",
    "without",
    "cannot",
    "many",
    "few",
    "several",
    "numerous",
    "multiple",
    "sole",
    "all",
    "every",
    "prolific",
    "frequent",
    "often",
    "rarely",
    "isolated",
    "distance",
    "separat",
    "team",
    "member"
  )

  private val Placeholder = " \u0001 "

  private def boundary(s: String, caseInsensitive: Boolean): scala.util.matching.Regex = {
    val q = java.util.regex.Pattern.quote(s)
    ((if (caseInsensitive) "(?iu)" else "") + s"(?<![\\p{L}\\p{N}])$q(?![\\p{L}\\p{N}])").r
  }

  private def mask(text: String, spans: Iterable[String], caseInsensitive: Boolean): String =
    spans.toVector.distinct
      .filter(_.trim.nonEmpty)
      .sortBy(s => -s.length)
      .foldLeft(text)((t, s) => boundary(s, caseInsensitive).replaceAllIn(t, Placeholder))

  private val Token = "[\\p{L}\\p{N}][\\p{L}\\p{N}\\p{M}'’:/#._-]*[\\p{L}\\p{N}]|[\\p{L}\\p{N}]".r
  private val NumberLike = "^[0-9][0-9.,-]*$".r

  /** What a text holds outside its licensed spans and phrases. */
  final case class Residue(words: Vector[String], identifiers: Vector[String]) {
    def numberWords: Vector[String] = words.filter(NumberWords)
  }

  private def residue(masked: String): Residue = {
    val toks = Token.findAllIn(masked).toVector
    val ids = toks.filter(t =>
      NumberLike.findFirstIn(t).isEmpty && (t.exists(c => c == ':' || c == '/' || c == '#') ||
        (t.exists(_.isDigit) && t.exists(Character.isLetter)))
    )
    val words = toks
      .filterNot(ids.contains)
      .filter(t => NumberLike.findFirstIn(t).isEmpty)
      .map(_.toLowerCase(Locale.ROOT).stripSuffix("."))
    Residue(words, ids)
  }

  /** Literal spans the verified assertions (and the cited facts that verified them) license. */
  def literals(verified: Vector[ClaimAssertion], facts: Vector[EvidenceFact]): Vector[String] = {
    def hasLetter(s: String) = s.exists(Character.isLetter)
    val fromAssertions = verified.flatMap { a =>
      a.researcherId.toVector ++ a.otherResearcherId.toVector ++ a.workId.toVector ++
        a.value.filter(hasLetter).toVector ++
        a.metric.filter(_ => a.kind == AssertionKind.NEIGHBOR_COMMUNITY).toVector
    }
    val identities = verified.filter(_.kind == AssertionKind.IDENTITY).flatMap(_.researcherId).toSet
    val rankings = verified
      .filter(a =>
        Set(AssertionKind.RANK, AssertionKind.CANDIDATE_COUNT, AssertionKind.METRIC)(a.kind)
      )
      .flatMap(a => a.metric.zip(a.window))
      .toSet
    val fromFacts = facts.flatMap {
      case f: IdentityFact if identities(f.researcherId) =>
        Vector(f.resolutionStatus, s"'${f.queryName}'")
      case f: RankingFact if rankings((f.metric, f.window)) => f.filters
      case _                                                => Vector.empty
    }
    (fromAssertions ++ fromFacts).filter(hasLetter).distinct
  }

  private val YearPair = "(?<![0-9])([0-9]{4})-([0-9]{4})(?![0-9])".r
  private val Digits = "[0-9]+(?:\\.[0-9]+)?".r

  /** Every number written in a text whose licensed spans are already masked: both years of each
    * `YYYY-YYYY`, then every other digit sequence, whatever surrounds it (`1-99`, `4:` and digits
    * inside an identifier no assertion carries all count).
    */
  def digits(masked: String): Vector[String] = {
    val pairs = YearPair.findAllMatchIn(masked).toVector
    val rest = YearPair.replaceAllIn(masked, " ")
    pairs.flatMap(m => Vector(m.group(1), m.group(2))) ++ Digits.findAllIn(rest).toVector
  }

  /** The text with every licensed literal span masked (for the number check). */
  def withoutLiterals(
      text: String,
      verified: Vector[ClaimAssertion],
      facts: Vector[EvidenceFact]
  ): String = mask(text, literals(verified, facts), caseInsensitive = false)

  /** The retired `/2` descriptive rule (not applied from `/3`): why a free descriptive text uses a
    * banned word, a number word, an identifier or a number (empty when it does not).
    */
  def descriptiveProblems(text: String): Vector[String] = {
    val r = residue(text)
    problems(Residue(r.words.filter(graphWord), r.identifiers)) ++
      (if (digits(text).nonEmpty) Vector("a descriptive claim states a number")
       else Vector.empty)
  }

  private def graphWord(w: String): Boolean =
    NumberWords(w) || w.endsWith("n't") || w.endsWith("n’t") ||
      GraphStems.exists(s => w == s || w == s + "s" || (s.length >= 4 && w.startsWith(s)))

  private def problems(r: Residue): Vector[String] = {
    val nw = r.numberWords.size
    val other = r.words.size - nw
    Vector(
      Option.when(other > 0)(s"words no verified assertion licenses: $other"),
      Option.when(nw > 0)(s"number words: $nw"),
      Option.when(r.identifiers.nonEmpty)(
        s"identifiers no verified assertion carries: ${r.identifiers.size}"
      )
    ).flatten
  }
}
