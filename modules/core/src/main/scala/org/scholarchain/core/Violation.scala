package org.scholarchain.core

/** Stable machine-readable reasons a record, ID, or configuration value is rejected. Consumers
  * count rejects by code (for example Hadoop counters and rejected-record formats), so a code is
  * part of the contract: renaming one is a breaking change.
  */
enum ViolationCode {

  /** A record has no provenance, or its provenance lacks a mandatory field. */
  case MISSING_PROVENANCE

  /** A confidence, score, or threshold lies outside its allowed range (confidence: [0, 1]). */
  case INVALID_CONFIDENCE

  /** A schema version is not in the supported set for its record kind. */
  case UNSUPPORTED_SCHEMA_VERSION

  /** A stable ID does not match its documented format, or does not match its recomputed value. */
  case MALFORMED_ID

  /** An undirected pair is not in canonical order, or both ends are the same ID. */
  case INVALID_PAIR_ORDER

  /** A time window has start year after end year, or a year outside the four-digit range. */
  case INVALID_TIME_WINDOW

  /** A required field is absent from the input. */
  case MISSING_FIELD

  /** A field value is present but not allowed (empty, negative, non-finite, unknown, ...). */
  case INVALID_VALUE

  /** Fields of one record contradict each other (for example a count and a list size). */
  case INCONSISTENT_RECORD

  /** The input is not parseable JSON, or does not have the shape of the contract. */
  case MALFORMED_JSON

  /** An enum field holds a value that is not in the contract. */
  case UNKNOWN_ENUM_VALUE

  /** A configuration tree has a key that the configuration schema does not define. */
  case UNKNOWN_CONFIG_KEY

  /** A `${NAME}` placeholder in a configuration value names an environment variable that is unset.
    */
  case UNRESOLVED_PLACEHOLDER

  /** No HOCON or YAML parser is installed for the configuration file seam. */
  case CONFIG_PARSER_UNAVAILABLE

  /** A list holds more entries than its documented bound (for example the evidence of a
    * `ResolutionDecision`, bound `ResolutionDecision.DefaultMaxEvidence` or the configured
    * `entityResolution.maxEvidencePerDecision`). The record is rejected; its entries are never
    * truncated.
    */
  case EVIDENCE_LIMIT_EXCEEDED
}

/** One reason a value is rejected. `path` locates the offending field (`$` is the root). */
final case class Violation(code: ViolationCode, path: String, message: String) {
  override def toString: String = s"$code at $path: $message"
}

/** Thrown by constructors that enforce a structural invariant (time window, canonical pair order).
  * Decoding converts it to a `Left` of the same violations.
  */
final class ContractViolationException(val violations: Vector[Violation])
    extends IllegalArgumentException(violations.mkString("; "))

extension [A](result: Either[Violation, A]) {

  /** The value, or a `ContractViolationException` carrying the violation. */
  def orThrow: A = result match {
    case Right(a) => a
    case Left(v)  => throw new ContractViolationException(Vector(v))
  }
}
