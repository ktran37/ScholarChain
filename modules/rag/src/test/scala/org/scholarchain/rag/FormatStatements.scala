package org.scholarchain.rag

import java.util.regex.Pattern

/** P14-WO-04 (test only): does a system prompt STATE an output format, key by key, as the schema
  * file defines it? The deployed composition sends no JSON schema, so the prompt's format rule is
  * the only definition a live model sees. A key counts as stated only by an explicit key statement
  * in that rule, a line `- key: ...` (or `- key1, key2: ...`), never by the key appearing as a word
  * somewhere in the prompt (the P14-WO-02 check, which passed falsely on
  * `rag-synthesis-prompt-v7`).
  *
  * The format rule is the numbered rule whose line starts `N. The format <format ID>`, up to the
  * next numbered rule or blank line. Its lines form blocks: a header line, then the key statements
  * under it. For each object level of the schema (the root and every `#/$defs/<name>` object it
  * reaches) one block must state exactly that level's keys, and:
  *   - its header says "no other key" (and the root header says "at any level" when there are
  *     nested objects); it says "always present" for a level whose keys are all required, and
  *     "`<key>`, always present" and "left out" for a level with optional keys;
  *   - each key's statement states the key's type ("list", "object", "string", "whole number"; an
  *     enum may be stated by "one of" or "one name from"), "null" when the key may be null, every
  *     enum value (or an input allowlist "from allowedX"), "distinct" for `uniqueItems`, "at most
  *     N" (or an input bound "at most maxX") for `maxItems`, "N characters" for `maxLength`, "MIN
  *     to MAX" (or "four-digit" for 1000 to 9999) for `minimum` and `maximum`, and the literal
  *     regular expression for `pattern`; the same for the keywords of an array's `items`.
  *
  * Every problem is a short fixed sentence naming the level and the key.
  */
object FormatStatements {

  final case class Statement(keys: Vector[String], text: String)
  final case class Block(header: String, statements: Vector[Statement])

  private val KeyLine = "^\\s*- ([A-Za-z_]+(?:, [A-Za-z_]+)*): (.*)$".r

  /** The format rule of `prompt` for `formatId`, or None when the prompt has none. */
  def formatRule(prompt: String, formatId: String): Option[Vector[String]] = {
    val lines = prompt.linesIterator.toVector
    val start = lines.indexWhere(
      _.matches("^[0-9]+\\. The format " + Pattern.quote(formatId) + "(?![A-Za-z0-9-]).*")
    )
    Option.when(start >= 0)(
      lines(start) +: lines
        .drop(start + 1)
        .takeWhile(l => l.trim.nonEmpty && !l.matches("^[0-9]+\\. .*"))
    )
  }

  def blocks(lines: Vector[String]): Vector[Block] =
    lines.foldLeft(Vector.empty[Block]) { (acc, l) =>
      l match {
        case KeyLine(keys, rest) if acc.nonEmpty =>
          acc.init :+ acc.last.copy(statements =
            acc.last.statements :+ Statement(keys.split(", ").toVector, rest)
          )
        case KeyLine(keys, rest) =>
          Vector(Block("", Vector(Statement(keys.split(", ").toVector, rest))))
        case _ => acc :+ Block(l, Vector.empty)
      }
    }

  /** Object levels of the schema: (name, object schema), root first. */
  def levels(schema: ujson.Value): Vector[(String, ujson.Value)] = {
    def refOf(p: ujson.Value): Option[String] =
      p.obj
        .get("$ref")
        .map(_.str)
        .orElse(p.obj.get("items").flatMap(i => i.obj.get("$ref").map(_.str)))
    def walk(name: String, s: ujson.Value, seen: Set[String]): Vector[(String, ujson.Value)] = {
      val props = s.obj.get("properties").map(_.obj.toVector).getOrElse(Vector.empty)
      (name, s) +: props.flatMap { (_, p) =>
        refOf(p).map(_.stripPrefix("#/$defs/")).filterNot(seen).toVector.flatMap { d =>
          walk(d, schema("$defs")(d), seen + d)
        }
      }
    }
    walk("$", schema, Set.empty).distinctBy(_._1)
  }

  private def types(p: ujson.Value): Vector[String] =
    if (p.obj.contains("$ref")) Vector("object")
    else
      p.obj.get("type") match {
        case Some(ujson.Str(t)) => Vector(t)
        case Some(a: ujson.Arr) => a.arr.map(_.str).toVector
        case _                  => Vector.empty
      }

  private def num(v: ujson.Value): String =
    if (v.num.isWhole) v.num.toLong.toString else v.num.toString

  /** Problems of one key statement `t` for the property schema `p`. */
  private def keyProblems(at: String, p: ujson.Value, t: String): Vector[String] = {
    val ts = types(p)
    val o = p.obj
    def need(ok: Boolean, what: String) =
      Option.when(!ok)(s"$at: the statement does not state $what")
    val enumValues = o.get("enum").toVector.flatMap(_.arr.collect { case ujson.Str(s) => s })
    val fromInput = "from allowed[A-Z]".r.findFirstIn(t).isDefined
    Vector(
      need(!ts.contains("array") || t.contains("list"), "that it is a list"),
      need(!ts.contains("object") || t.contains("object"), "that it is an object"),
      need(
        !ts.contains("string") || t.contains("string") ||
          (enumValues.nonEmpty && (t.contains("one of") || t.contains("one name from"))),
        "that it is a string"
      ),
      need(!ts.contains("integer") || t.contains("whole number"), "that it is a whole number"),
      need(!ts.contains("number") || t.contains("number"), "that it is a number"),
      need(!ts.contains("boolean") || t.contains("true or false"), "that it is true or false"),
      need(!ts.contains("null") || t.contains("null"), "that it may be null"),
      need(
        fromInput || enumValues.forall(v =>
          ("\\b" + Pattern.quote(v) + "\\b").r.findFirstIn(t).isDefined
        ),
        "every allowed value"
      ),
      need(
        !o.get("uniqueItems").exists(_.bool) || t.contains("distinct"),
        "that items are distinct"
      ),
      o.get("maxItems")
        .flatMap(n =>
          need(
            t.contains(s"at most ${num(n)}") || "at most max[A-Z]".r.findFirstIn(t).isDefined,
            s"at most ${num(n)} items"
          )
        ),
      o.get("maxLength")
        .flatMap(n => need(t.contains(s"${num(n)} characters"), s"${num(n)} characters")),
      (o.get("minimum"), o.get("maximum")) match {
        case (Some(lo), Some(hi)) =>
          need(
            t.contains(s"${num(lo)} to ${num(hi)}") ||
              (num(lo) == "1000" && num(hi) == "9999" && t.contains("four-digit")),
            s"the range ${num(lo)} to ${num(hi)}"
          )
        case (None, None) => None
        case _            => need(false, "its bound")
      },
      o.get("pattern").flatMap(r => need(t.contains(r.str), s"the pattern ${r.str}"))
    ).flatten ++
      o.get("items").filterNot(_.obj.contains("$ref")).toVector.flatMap { i =>
        val itemEnum = i.obj.get("enum").toVector.flatMap(_.arr.collect { case ujson.Str(s) => s })
        Vector(
          need(
            !types(i).contains("string") || itemEnum.nonEmpty || t.contains("string"),
            "that its items are strings"
          ),
          need(
            fromInput || itemEnum
              .forall(v => ("\\b" + Pattern.quote(v) + "\\b").r.findFirstIn(t).isDefined),
            "every allowed item value"
          ),
          i.obj
            .get("maxLength")
            .flatMap(n =>
              need(t.contains(s"${num(n)} characters"), s"${num(n)} characters per item")
            ),
          i.obj.get("pattern").flatMap(r => need(t.contains(r.str), s"the item pattern ${r.str}"))
        ).flatten
      } ++
      o.get("items")
        .filter(_.obj.contains("$ref"))
        .toVector
        .flatMap(_ => need(t.contains("object"), "that its items are objects"))
  }

  /** Every way the prompt fails to state the format; empty when it states all of it. */
  def problems(prompt: String, formatId: String, schema: ujson.Value): Vector[String] = {
    val rule = formatRule(prompt, formatId)
    // with no format rule, the key statements are searched in the whole prompt, so the report still
    // names every key that has none
    val bs = blocks(rule.getOrElse(prompt.linesIterator.toVector))
    val statements = bs.flatMap(_.statements)
    def statementOf(k: String) = statements.find(_.keys.contains(k)).map(_.text)
    val ls = levels(schema)
    rule.fold(Vector(s"no rule starting 'N. The format $formatId'"))(_ => Vector.empty) ++
      ls.flatMap { (level, s) =>
        val props = s("properties").obj
        val keys = props.keys.toVector
        val required = s.obj.get("required").toVector.flatMap(_.arr.map(_.str))
        val block =
          bs.find(b => b.statements.nonEmpty && b.statements.flatMap(_.keys).toSet == keys.toSet)
        val keyLevel = keys.flatMap { k =>
          statementOf(k) match {
            case None    => Vector(s"$level.$k: no key statement")
            case Some(t) => keyProblems(s"$level.$k", props(k), t)
          }
        }
        val header = block.map(_.header).getOrElse("")
        val headerLevel =
          if (block.isEmpty) Vector(s"$level: no block of key statements lists exactly its keys")
          else
            Vector(
              Option.when(!header.contains("no other key"))(
                s"$level: the header does not say no other key"
              ),
              Option.when(level == "$" && ls.size > 1 && !header.contains("at any level"))(
                s"$level: the header does not say no other key at any level"
              ),
              Option.when(required.toSet == keys.toSet && !header.contains("always present"))(
                s"$level: the header does not say every key is always present"
              ),
              Option.when(required.toSet != keys.toSet && !header.contains("left out"))(
                s"$level: the header does not say which keys may be left out"
              )
            ).flatten ++ required
              .filterNot(_ => required.toSet == keys.toSet)
              .filterNot(r => header.contains(s"$r, always present"))
              .map(r => s"$level.$r: the header does not say it is always present")
        headerLevel ++ keyLevel
      }
  }
}
