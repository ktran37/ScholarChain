package org.scholarchain.rag.safety

import org.scholarchain.storage.api.StorageError

/** The fixed texts of a failed storageApi port call (`rag-port-failure/1`, Phase 11 repair 16; the
  * rule of P11-R1-01 and P11-R08-3d-2 applied to every port rag calls). A port error's own text
  * (`StorageError.message`, with a live adapter the provider's error, which can name the account, a
  * role ARN or key material) never leaves rag: it reaches no answer, abstention reason, gap note,
  * audit field, evidence item, retrieval report or model request. Only the error's kind is kept, as
  * one of the texts below; the port is named by a fixed label.
  */
object PortFaults {

  /** The rule of the fixed texts of a failed port call; the audit names it whenever one was stated.
    * Its texts (Phase 11 repair 18, P11-R2-03, named the last two, which existed before the rule
    * but were named by no version): `Texts` below; `SemanticFailure`; the bounded graph call
    * failure `<template>: <GraphCallFailure>: <detail>` (`GraphCallRunner`, outcome
    * `TIMEOUT_OR_FAILURE`); and the object-store texts of a rejected semantic hit
    * (`SemanticDocuments.StorageFaultTexts`, reason `DOCUMENT_UNAVAILABLE`). No text changed, so
    * the version stays `/1`.
    */
  val RuleVersion: String = "rag-port-failure/1"

  /** The ports rag calls through storageApi, each with a fixed label. */
  enum Port(val label: String) {
    case GRAPH extends Port("graph store")
    case KEY_VALUE extends Port("key-value store")
    case VECTOR_INDEX extends Port("vector index")
    case OBJECT_STORE extends Port("object store")
  }

  /** The kind of a storage error, which is all of it that is kept. */
  enum Kind(val code: String, val retryable: Boolean) {
    case TRANSIENT extends Kind("STORE_TRANSIENT", true)
    case NOT_FOUND extends Kind("STORE_NOT_FOUND", false)
    case LIMIT_EXCEEDED extends Kind("STORE_LIMIT_EXCEEDED", false)
    case CONDITION_FAILED extends Kind("STORE_CONDITION_FAILED", false)
    case REFUSED extends Kind("STORE_REFUSED", false)
  }

  /** The kind of `e`; an invalid request, an unknown error or `null` is `REFUSED`. */
  def kind(e: StorageError): Kind = e match {
    case _: StorageError.Transient       => Kind.TRANSIENT
    case _: StorageError.NotFound        => Kind.NOT_FOUND
    case _: StorageError.LimitExceeded   => Kind.LIMIT_EXCEEDED
    case _: StorageError.ConditionFailed => Kind.CONDITION_FAILED
    case _                               => Kind.REFUSED
  }

  /** The fixed text of a failed call of `port` of kind `k`. */
  def text(port: Port, k: Kind): String = k match {
    case Kind.TRANSIENT      => s"the ${port.label} call failed (retryable)"
    case Kind.NOT_FOUND      => s"the ${port.label} has no such resource"
    case Kind.LIMIT_EXCEEDED => s"the ${port.label} refused the call: a service limit was exceeded"
    case Kind.CONDITION_FAILED => s"the ${port.label} refused a conditional write"
    case Kind.REFUSED          => s"the ${port.label} refused the call"
  }

  /** The fixed text of `e` from `port`; never `e.message`. */
  def text(port: Port, e: StorageError): String = text(port, kind(e))

  /** Every text a storage error of any port can give. */
  val Texts: Vector[String] = for {
    p <- Port.values.toVector; k <- Kind.values.toVector
  } yield text(p, k)
}
