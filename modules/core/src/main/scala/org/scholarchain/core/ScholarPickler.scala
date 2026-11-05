package org.scholarchain.core

import scala.collection.immutable.SortedMap

/** The one uPickle configuration for every wire contract.
  *
  * Consumers must not call `read` or `write` on this object for records: it performs no validation.
  * Use `Contracts.read` and `Contracts.write`, which add null handling and the provenance,
  * confidence, schema-version, ID, pair-order and time-window rules. This object is public because
  * the value objects that have no validator (`TimeWindow`, `QueryConstraints`, `QueryAnalysis`,
  * `QueryRetrieval`, `QueryOutput`, `BridgeMetric`, `AnswerBody`, `AnswerLinks`,
  * `ResearcherAnswer`) need its codecs (for example `ScholarPickler.ReadWriter[T]` as the `using`
  * argument of `Contracts.parse`), and the services module needs those value objects for request
  * and response bodies. Narrowing it to `private[core]` was therefore not done.
  *
  * Consumers must not derive their own codec for a core record from `upickle.default` or any other
  * pickler (for example `upickle.default.macroRW[WorkRecord]`): such a codec has the library
  * readers, so a JSON null in a required number or boolean field reads as 0 or false and the record
  * validates. Records are read and written only through `Contracts.read` and `Contracts.write`; the
  * codecs in this object are for core and for value objects.
  *
  * Value objects (DECIDED by the human, 2026-11-05; the entry point is CLOSED, no new API): read
  * value-object JSON (`QueryAnalysis`, `QueryConstraints`, and the others listed above) through the
  * existing public `Contracts.parse[T](json)(using ScholarPickler.ReadWriter[T])`, which returns
  * `Either[Vector[Violation], T]`. It checks shape and constructor invariants only: it does not run
  * the record validators or `NullScan`. OBSERVED (executed probe, 2026-11-05): a JSON null in a
  * required number or boolean field (for example `"graphLimit": null` or `"includePaths": null`) is
  * reported as a violation (`MISSING_FIELD` at the field path, or `MISSING_PROVENANCE` under a
  * provenance), and `parse` stops at the first such null. A JSON null in a required string, enum,
  * collection (or a null list element) or nested record is NOT caught by `parse`: it returns
  * `Right` holding a Scala null (for example `{"topics": null}` for `QueryConstraints` gives
  * `Right(QueryConstraints(..., null, ...))`). Only `Contracts.read` rejects those, through
  * `NullScan`. A direct `ScholarPickler.read` of a null number or boolean still throws
  * `upickle.core.AbortException` (message marker `NULL_FOR_REQUIRED_VALUE`); it is for internal and
  * test use only. `Contracts.translate` stays `private[core]` and is not made public.
  *
  * REQUIRED before the services module starts (follow-up for service-engineer and domain-engineer,
  * not done here): services-side validation of every request value object through
  * `Contracts.parse`, and focused tests of `Contracts.parse` on value objects, MUST cover null
  * collections, strings, enums and nested records (which `parse` lets through as `Right` with a
  * null) as well as null numbers and booleans (which it reports).
  *
  *   - `None` is `null` and `Some(x)` is `x` (README examples show `"resultUrl": null`), and a
  *     default value is always written, so a field never silently disappears from the wire.
  *   - An unknown key on read is an error: a typo or a field from a newer schema is never dropped
  *     silently.
  *   - String-keyed maps are written with keys in ascending order, and case-class fields in
  *     declaration order, so equal values produce byte-identical JSON.
  *   - Enums use their documented wire value and reject any other string.
  *   - Numeric strings are accepted for number fields (`"year":"2024"` reads as 2024 and is written
  *     back as a number). This leniency is a deliberate, pinned part of the wire contract (see
  *     `CodecSpec`). Tightening it later would reject inputs that are accepted today, so it is a
  *     COMPATIBILITY CHANGE that needs a schema-version/policy decision.
  *   - A JSON null in a non-optional number or boolean field (`Int`, `Long`, `Double`, `Boolean`,
  *     also inside lists and maps) is an error, never 0 or false. Only `Option` fields read null,
  *     as `None`. A null string, enum, collection, or nested record is a null reference: it is
  *     caught by `Contracts.read` (through `NullScan`) only, NOT by `Contracts.parse`, which
  *     returns `Right` holding the null.
  */
object ScholarPickler extends upickle.AttributeTagged {

  override def serializeDefaults: Boolean = true
  override def optionsAsNulls: Boolean = true
  override def allowUnknownKeys: Boolean = false

  override implicit def MapWriter2[K: Writer, V: Writer]: Writer[Map[K, V]] =
    MapWriter6[K, V].comap[Map[K, V]](m =>
      SortedMap.from(m)(using Ordering.by[K, String](_.toString))
    )

  /** Marker in the message of the error raised for an unknown enum string. */
  private[core] val UnknownEnumMarker = "UNKNOWN_ENUM_VALUE"

  /** Marker in the message of the error raised for a JSON null in a number or boolean field. */
  private[core] val NullPrimitiveMarker = "NULL_FOR_REQUIRED_VALUE"

  // A JSON null in a non-optional number or boolean field. The library readers turn it into 0 or
  // false, after which the record looks valid (for example a confidence of 0.0). These readers are
  // the library readers with `visitNull` replaced by an error, so the rule follows the field's
  // TYPE: it holds for every number and boolean field of every record, including values inside
  // lists and maps, with no list of field names to keep in step. An `Option[Int]` or
  // `Option[Double]` field is unaffected, because the option reader handles null itself and
  // returns `None` before the primitive reader is asked. Limits: this relies on uPickle 4.4.3
  // internals (`Reader.Delegate`, overridable reader vals); it covers only Int, Long, Double,
  // Boolean, Float, Short and Byte, not the Char, BigInt, BigDecimal or java.time readers; and an
  // `override implicit val` here is set after the parent traits are built, so a parent `val` that
  // read one of these readers during parent initialisation would hold null (none is known).
  private def refusingNull[T](library: upickle.core.Visitor[Any, T]): Reader[T] =
    new Reader.Delegate[Any, T](library) {
      override def visitNull(index: Int): T =
        throw new upickle.core.Abort(
          s"$NullPrimitiveMarker: a number or boolean field cannot be null"
        )
    }

  override implicit val IntReader: Reader[Int] = refusingNull(upickle.default.IntReader)
  override implicit val LongReader: Reader[Long] = refusingNull(upickle.default.LongReader)
  override implicit val DoubleReader: Reader[Double] = refusingNull(upickle.default.DoubleReader)
  override implicit val BooleanReader: Reader[Boolean] =
    refusingNull(upickle.default.BooleanReader)
  override implicit val FloatReader: Reader[Float] = refusingNull(upickle.default.FloatReader)
  override implicit val ShortReader: Reader[Short] = refusingNull(upickle.default.ShortReader)
  override implicit val ByteReader: Reader[Byte] = refusingNull(upickle.default.ByteReader)

  /** A string-valued codec for an enum with an explicit wire value. */
  def enumRW[E](what: String, all: Seq[E])(wire: E => String): ReadWriter[E] = {
    val byWire: Map[String, E] = all.map(e => wire(e) -> e).toMap
    readwriter[String].bimap[E](
      wire,
      s =>
        byWire.getOrElse(
          s,
          throw new upickle.core.Abort(s"$UnknownEnumMarker: '$s' is not a $what")
        )
    )
  }
}
