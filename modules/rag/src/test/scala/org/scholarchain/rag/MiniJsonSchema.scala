package org.scholarchain.rag

/** A JSON Schema (draft 2020-12) checker for the keyword subset of rag's own schema files
  * (P14-WO-02, test only; no new library). It checks `type` (a name or a list), `enum`, `const`,
  * `properties`, `required`, `additionalProperties: false`, `items`, `maxItems`, `uniqueItems`,
  * `maxLength`, `minimum`, `maximum`, `pattern` (an unanchored search, as the standard says) and
  * local `$ref` (`#/$defs/<name>`). Each keyword applies only to values of its own type, as in the
  * standard (`minimum` ignores a null, `pattern` ignores a non-string). Annotations (`$schema`,
  * `$id`, `title`, `description`, `$comment`, `$defs` and every `x-*` key) are skipped. Any other
  * keyword is an error, so a constraint of a schema is never skipped silently: a schema that starts
  * using one fails the tests until this checker learns it.
  */
object MiniJsonSchema {

  private val Annotations = Set("$schema", "$id", "title", "description", "$comment", "$defs")

  private val Keywords = Set(
    "type",
    "enum",
    "const",
    "properties",
    "required",
    "additionalProperties",
    "items",
    "maxItems",
    "uniqueItems",
    "maxLength",
    "minimum",
    "maximum",
    "pattern",
    "$ref"
  )

  /** The errors of `value` under `schema` (the root, for `$ref`); empty when it is valid. */
  def errors(schema: ujson.Value, value: ujson.Value): Vector[String] =
    check(schema, schema, value, "$")

  def valid(schema: ujson.Value, value: ujson.Value): Boolean = errors(schema, value).isEmpty

  def valid(schema: ujson.Value, json: String): Boolean = valid(schema, ujson.read(json))

  private def typeOk(t: String, v: ujson.Value): Boolean = (t, v) match {
    case ("null", ujson.Null)       => true
    case ("boolean", _: ujson.Bool) => true
    case ("string", _: ujson.Str)   => true
    case ("array", _: ujson.Arr)    => true
    case ("object", _: ujson.Obj)   => true
    case ("number", _: ujson.Num)   => true
    case ("integer", ujson.Num(n))  => n.isWhole
    case (other, _)
        if !Set("null", "boolean", "string", "array", "object", "number", "integer")
          .contains(other) =>
      throw new IllegalArgumentException(s"unknown JSON type $other")
    case _ => false
  }

  private def check(
      root: ujson.Value,
      s: ujson.Value,
      v: ujson.Value,
      at: String
  ): Vector[String] = {
    val o = s.obj
    o.keys.foreach { k =>
      if (!Annotations.contains(k) && !k.startsWith("x-") && !Keywords.contains(k))
        throw new IllegalArgumentException(s"$at: keyword '$k' is not supported by MiniJsonSchema")
    }
    o.get("$ref") match {
      case Some(ujson.Str(ref)) if ref.startsWith("#/$defs/") =>
        check(root, root("$defs")(ref.stripPrefix("#/$defs/")), v, at)
      case Some(other) => throw new IllegalArgumentException(s"$at: unsupported ref $other")
      case None        =>
        val types = o.get("type").toVector.flatMap {
          case ujson.Str(t)  => Vector(t)
          case ujson.Arr(ts) => ts.toVector.map(_.str)
          case other         => throw new IllegalArgumentException(s"$at: type $other")
        }
        val typeErr =
          if (types.nonEmpty && !types.exists(typeOk(_, v)))
            Vector(s"$at: not ${types.mkString("|")}")
          else Vector.empty
        if (typeErr.nonEmpty) typeErr
        else {
          val enumErr = o.get("enum").toVector.collect {
            case ujson.Arr(vs) if !vs.contains(v) => s"$at: not in enum"
          }
          val constErr = o.get("const").toVector.collect {
            case c if c != v => s"$at: not the const"
          }
          val strErr = v match {
            case ujson.Str(str) =>
              o.get("maxLength").toVector.collect {
                case ujson.Num(n) if str.codePointCount(0, str.length) > n => s"$at: too long"
              } ++ o.get("pattern").toVector.collect {
                case ujson.Str(p) if p.r.findFirstIn(str).isEmpty => s"$at: pattern"
              }
            case _ => Vector.empty
          }
          val numErr = v match {
            case ujson.Num(n) =>
              o.get("minimum").toVector.collect {
                case ujson.Num(m) if n < m => s"$at: below minimum"
              } ++ o.get("maximum").toVector.collect {
                case ujson.Num(m) if n > m => s"$at: above maximum"
              }
            case _ => Vector.empty
          }
          val arrErr = v match {
            case ujson.Arr(xs) =>
              o.get("maxItems").toVector.collect {
                case ujson.Num(m) if xs.size > m => s"$at: too many items"
              } ++ o.get("uniqueItems").toVector.collect {
                case ujson.Bool(true) if xs.distinct.size != xs.size => s"$at: items not unique"
              } ++ o
                .get("items")
                .toVector
                .flatMap(item =>
                  xs.toVector.zipWithIndex.flatMap((x, i) => check(root, item, x, s"$at[$i]"))
                )
            case _ => Vector.empty
          }
          val objErr = v match {
            case ujson.Obj(fields) =>
              val props: Map[String, ujson.Value] =
                o.get("properties").map(_.obj.toMap).getOrElse(Map.empty)
              val missing = o.get("required").toVector.flatMap(_.arr.map(_.str)).collect {
                case k if !fields.contains(k) => s"$at.$k: required"
              }
              val extra = o.get("additionalProperties") match {
                case Some(ujson.Bool(false)) =>
                  fields.keys.toVector.collect {
                    case k if !props.contains(k) => s"$at.$k: additional property"
                  }
                case None    => Vector.empty
                case Some(x) =>
                  throw new IllegalArgumentException(s"$at: additionalProperties $x")
              }
              missing ++ extra ++ fields.toVector.flatMap((k, x) =>
                props.get(k).toVector.flatMap(ps => check(root, ps, x, s"$at.$k"))
              )
            case _ => Vector.empty
          }
          enumErr ++ constErr ++ strErr ++ numErr ++ arrErr ++ objErr
        }
    }
  }
}
