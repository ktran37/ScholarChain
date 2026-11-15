package org.scholarchain.rag.runtime

import java.nio.charset.StandardCharsets
import java.util.Locale

/** The versioned word lists of the question-coverage rule (`QuestionCoverage`, read since
  * `rag-question-coverage/2`) and the local planner (`local-planner-rules/3`), Phase 9 repair 05
  * (P9-F20, P9-F21; human decision 2026-11-14, "Fix now"). Each list is a resource file under
  * `modules/rag/src/main/resources/org/scholarchain/rag/coverage/`, named by its version, with its
  * provenance in its header; `Repair05Spec` pins each file's sha256. A change is a new file and a
  * new version.
  *
  *   - `common-words-v1`: ordinary English words that are also family names ("Six", "Example",
  *     "Man", "Brown", "Newton"). An unread run made only of these words is still resolved as a
  *     name (since `rag-question-coverage/3`); when it matches no researcher in a global who/which
  *     question that names no researcher, it is read as an ordinary word and the answer notes it
  *     (`QuestionCoverage.commonWordNote`); a match makes the question abstain.
  *   - `places-v1`: place names (countries, regions, US states, major cities) and place nouns
  *     ("park", "territory", "city"). A phrase directly after "in" or "at" is a place when it is a
  *     listed name, or ends with (or is directly followed by) a listed place noun (`places`). A
  *     place is never a topic filter or a name probe, and the answer notes it was not used; a place
  *     phrase that is a researcher name of the graph is not a place (since
  *     `rag-question-coverage/3`).
  */
object CoverageLists {

  val CommonWordsVersion: String = "common-words-v1"
  val PlacesVersion: String = "places-v1"

  val CommonWordsResource: String = s"/org/scholarchain/rag/coverage/$CommonWordsVersion.txt"
  val PlacesResource: String = s"/org/scholarchain/rag/coverage/$PlacesVersion.txt"

  private def lines(path: String): Vector[String] = {
    val in = getClass.getResourceAsStream(path)
    if (in == null) sys.error(s"rag resource $path is missing")
    val text =
      try new String(in.readAllBytes(), StandardCharsets.UTF_8)
      finally in.close()
    text.linesIterator.map(_.trim).filter(l => l.nonEmpty && !l.startsWith("#")).toVector
  }

  lazy val commonWords: Set[String] = lines(CommonWordsResource).map(lower).toSet

  private lazy val placeLines: Vector[(String, String)] =
    lines(PlacesResource).map { l =>
      val (k, v) = l.span(_ != ' ')
      (k, v.trim)
    }

  lazy val placeNames: Set[String] = placeLines.collect { case ("name", v) => lower(v) }.toSet
  lazy val placeNouns: Set[String] = placeLines.collect { case ("noun", v) => lower(v) }.toSet

  private def lower(s: String): String = s.toLowerCase(Locale.ROOT)

  private val Token = "[\\p{L}][\\p{L}\\p{M}'’.-]*|[0-9]+|[^\\s\\p{L}0-9]".r

  private def word(t: String) = Character.isLetter(t.codePointAt(0))
  private def capital(t: String) = Character.isUpperCase(t.codePointAt(0))
  private def norm(t: String) = lower(t).stripSuffix(".").stripSuffix("'s").stripSuffix("’s")

  private val Before: Set[String] = Set("in", "at")
  private val MaxPlaceWords = 4

  /** The place phrases of a question: the words after "in" or "at" that form a place (a listed name
    * of up to 4 words in any case, or a run of capitalised words that ends with, or is directly
    * followed by, a listed place noun), in order.
    */
  def places(question: String): Vector[String] = {
    val toks = Token.findAllIn(Option(question).getOrElse("")).toVector
    toks.indices.toVector.flatMap { i =>
      if (!Before(lower(toks(i))) || i + 1 >= toks.length) None
      else {
        val after = toks.drop(i + 1).takeWhile(word).take(MaxPlaceWords)
        // a listed name (the longest first)
        val named = (after.size to 1 by -1).iterator
          .map(after.take)
          .find(ws => placeNames(ws.map(norm).mkString(" ")))
        named.map(_.mkString(" ")).orElse {
          val caps = after.takeWhile(capital)
          if (caps.isEmpty) None
          else if (placeNouns(norm(caps.last))) Some(caps.mkString(" "))
          else
            after
              .lift(caps.size)
              .filter(t => !capital(t) && placeNouns(norm(t)))
              .map(n => (caps :+ n).mkString(" "))
        }
      }
    }.distinct
  }

  /** The lower-case words of every place phrase of the question, except the phrases in `except`
    * (researcher names of the graph, `rag-question-coverage/3`).
    */
  def placeWords(question: String, except: Set[String] = Set.empty): Set[String] =
    places(question)
      .filterNot(except)
      .flatMap(p => Token.findAllIn(p).filter(word).map(norm))
      .toSet

  /** `phrase` is one of the question's places, or every word of it is in one (a phrase in `except`
    * is not a place).
    */
  def isPlace(question: String, phrase: String, except: Set[String] = Set.empty): Boolean = {
    val ws = Token.findAllIn(phrase).filter(word).map(norm).toVector
    ws.nonEmpty && ws.forall(placeWords(question, except))
  }

  /** Every word of `run` is a listed common word. */
  def commonOnly(run: String): Boolean = {
    val ws = Token.findAllIn(run).filter(word).map(norm).toVector
    ws.nonEmpty && ws.forall(commonWords)
  }
}
