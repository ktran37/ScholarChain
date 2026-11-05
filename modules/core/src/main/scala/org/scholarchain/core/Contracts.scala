package org.scholarchain.core

import scala.util.control.NonFatal

import ViolationCode.*

/** The read and write boundary of every wire contract. Consumers (Hadoop mappers, Spark jobs,
  * storage loaders, services) must read and write records through this object.
  *
  * `read` parses (a JSON null in a non-optional number or boolean is refused by the reader itself,
  * see `ScholarPickler`), builds the record (running constructor invariants), rejects any other
  * null reference, then validates; `write` rejects null fields, validates, then renders. Neither
  * returns an invalid record or emits invalid JSON, and neither throws on bad input. A null is
  * reported as `MISSING_FIELD`, or `MISSING_PROVENANCE` at or under a `provenance`. uPickle stops
  * at the first null number or boolean, so for a record with several of them `read` reports only
  * that one and the rest on the next attempt; null references found after a successful parse are
  * all reported.
  *
  * Consumers must not derive their own codec for a core record from `upickle.default` or any other
  * pickler (for example `upickle.default.macroRW[WorkRecord]`): such a codec has the library
  * readers, so a JSON null in a required number or boolean field reads as 0 or false and the record
  * validates. Records are read and written only through `Contracts.read` and `Contracts.write`; the
  * codecs in `ScholarPickler` are for core and for value objects.
  *
  * `ScholarPickler.read` and `ScholarPickler.write` skip every validator; the record codecs are
  * public only because the Scala 3 `given` instances in the companions must be visible to these
  * methods and to tests. Using them directly bypasses the provenance, confidence, schema-version,
  * ID, pair-order and time-window rules.
  */
object Contracts {

  /** Compact JSON: case-class fields in declaration order, map keys ascending. */
  def write[T](value: T)(using
      rw: ScholarPickler.ReadWriter[T],
      validator: Validator[T]
  ): Either[Vector[Violation], String] = {
    val violations = NullScan.violations(value) match {
      case nulls if nulls.nonEmpty => nulls
      case _                       => validator.validate(value)
    }
    if (violations.nonEmpty) Left(violations) else Right(ScholarPickler.write(value))
  }

  /** The record parsed from `json`, or every violation found. */
  def read[T](json: String)(using
      rw: ScholarPickler.ReadWriter[T],
      validator: Validator[T]
  ): Either[Vector[Violation], T] =
    parse[T](json).flatMap { value =>
      val violations = NullScan.violations(value) match {
        case nulls if nulls.nonEmpty => nulls
        case _                       => validator.validate(value)
      }
      if (violations.isEmpty) Right(value) else Left(violations)
    }

  /** Parses without validating rules; shape and constructor invariants still apply. It does NOT run
    * `NullScan`: a JSON null in a required number or boolean is a violation (the reader refuses
    * it), but a null string, enum, collection, list element or nested record comes back as `Right`
    * holding a Scala null. Use `read` for records; a caller of `parse` on a value object must check
    * those fields itself.
    */
  def parse[T](json: String)(using
      rw: ScholarPickler.ReadWriter[T]
  ): Either[Vector[Violation], T] =
    try
      Option(ScholarPickler.read[T](json)) match {
        case Some(value) => Right(value)
        case None => Left(Vector(Violation(MALFORMED_JSON, "$", "JSON null is not a record")))
      }
    catch {
      case NonFatal(e) => Left(translate(e))
    }

  private val MissingKeys = """missing keys in dictionary: (.*?)(?: at index \d+)?$""".r
  private val UnknownKey = """Unknown Key: (.*?)(?: at index \d+)?$""".r
  private val TracePart = """\['([^']*)'\]""".r

  private def causes(e: Throwable): Vector[Throwable] =
    LazyList.iterate(e)(_.getCause).takeWhile(_ != null).take(8).toVector

  /** uPickle reports the failing location as `$['a']['b'][0]` in the message of its trace
    * exception; this turns it into `a.b[0]` (or `$` at the root).
    */
  private def locate(chain: Vector[Throwable]): String =
    chain
      .flatMap(t => Option(t.getMessage))
      .find(_.startsWith("$"))
      .map(raw =>
        TracePart.replaceAllIn(raw, m => "." + m.group(1)).stripPrefix("$").stripPrefix(".")
      )
      .filter(_.nonEmpty)
      .getOrElse("$")

  private def join(where: String, path: String): String = {
    val relative = path.stripPrefix("$").stripPrefix(".")
    if (where == "$") (if (relative.isEmpty) "$" else relative)
    else if (relative.isEmpty) where
    else s"$where.$relative"
  }

  private[core] def translate(e: Throwable): Vector[Violation] = {
    val chain = causes(e)
    val where = locate(chain)
    chain.collectFirst { case c: ContractViolationException => c.violations } match {
      case Some(vs) => vs.map(v => v.copy(path = join(where, v.path)))
      case None     =>
        val message = chain
          .flatMap(t => Option(t.getMessage))
          .filterNot(_.startsWith("$"))
          .lastOption
          .getOrElse(e.getClass.getSimpleName)
        message match {
          case MissingKeys(keys) =>
            keys.split(",").toVector.map(_.trim).filter(_.nonEmpty).map { key =>
              if (NullScan.underProvenance(join(where, key)))
                Violation(MISSING_PROVENANCE, join(where, key), "provenance is required")
              else Violation(MISSING_FIELD, join(where, key), s"required field '$key' is missing")
            }
          case UnknownKey(key) =>
            Vector(Violation(MALFORMED_JSON, join(where, key), s"unknown field '$key'"))
          case m if m.contains(ScholarPickler.NullPrimitiveMarker) =>
            // Same classification as NullScan: null under a provenance is MISSING_PROVENANCE.
            Vector(NullScan.nullAt(where))
          case m if m.contains(ScholarPickler.UnknownEnumMarker) =>
            Vector(Violation(UNKNOWN_ENUM_VALUE, where, m))
          case m => Vector(Violation(MALFORMED_JSON, where, m))
        }
    }
  }
}

/** Finds null fields in a decoded record. uPickle reads JSON `null` into a required collection,
  * map, or nested record as a Scala null (only `Option` fields become `None`), and the validators
  * assume non-null values, so this runs first. A null `provenance`, or a null anywhere under one,
  * is `MISSING_PROVENANCE`; any other null is `MISSING_FIELD`.
  */
private[core] object NullScan {

  /** True if a dotted path is a `provenance` field or lies inside one (`authors[0].provenance.x`).
    */
  def underProvenance(path: String): Boolean =
    path.split('.').exists(_.takeWhile(_ != '[') == "provenance")

  private def at(path: String, name: String): String = if (path.isEmpty) name else s"$path.$name"

  def nullAt(path: String): Violation =
    if (underProvenance(path)) Violation(MISSING_PROVENANCE, path, "provenance is required")
    else Violation(MISSING_FIELD, path, "must not be null")

  def violations(value: Any): Vector[Violation] = scan(value, "")

  private def scan(value: Any, path: String): Vector[Violation] = value match {
    case null         => if (path.isEmpty) Vector(nullAt("$")) else Vector(nullAt(path))
    case None         => Vector.empty
    case Some(x)      => scan(x, path)
    case m: Map[?, ?] =>
      m.toVector.sortBy(_._1.toString).flatMap((k, v) => scan(v, s"$path.$k"))
    case it: Iterable[?] =>
      it.toVector.zipWithIndex.flatMap((e, i) => scan(e, s"$path[$i]"))
    case p: Product =>
      p.productElementNames.zip(p.productIterator).toVector.flatMap((n, e) => scan(e, at(path, n)))
    case _ => Vector.empty
  }
}
