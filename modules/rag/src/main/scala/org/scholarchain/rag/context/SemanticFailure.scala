package org.scholarchain.rag.context

import org.scholarchain.rag.safety.PortFaults
import org.scholarchain.storage.api.{EmbedError, ServiceLimits, StorageError}

/** Why semantic retrieval gave no context (`rag-port-failure/1`, Phase 11 repair 16): a fixed code
  * and a fixed text per kind of failure. The text is what the workflow states (the gap note "No
  * semantic context: <text>.", `SemanticRetrievalReport.failure`, and through the gap notes the
  * synthesis input); no vector-index, embedder or physical-name error text is ever part of it,
  * because with a live adapter that text is the provider's (P11-R1-01, P11-R08-3d-2).
  */
enum SemanticFailure(val code: String, val text: String) {

  /** The workflow has no semantic ports. */
  case NOT_CONFIGURED
      extends SemanticFailure("SEMANTIC_NOT_CONFIGURED", "no semantic retrieval is configured")

  /** The query embedder is missing or is not the configured model (ID or dimension). */
  case EMBEDDER_MISMATCH
      extends SemanticFailure(
        "EMBEDDER_MISMATCH",
        "the query embedder is missing or is not the configured embedding model"
      )

  /** The active run ID is not a run ID. */
  case RUN_ID_INVALID extends SemanticFailure("RUN_ID_INVALID", "the active run ID is required")

  /** `topK` is outside `1..ServiceLimits.VectorQueryMaxTopK`. */
  case TOP_K_OUT_OF_RANGE
      extends SemanticFailure(
        "TOP_K_OUT_OF_RANGE",
        s"topK must be within 1..${ServiceLimits.VectorQueryMaxTopK}"
      )

  /** The embedder refused the query text (`EmbedError.InvalidInput`). */
  case EMBEDDING_INVALID_INPUT
      extends SemanticFailure(
        "EMBEDDING_INVALID_INPUT",
        "the query was not embedded: the embedder refused the input"
      )

  /** The embedder failed transiently (`EmbedError.Transient`). */
  case EMBEDDING_TRANSIENT
      extends SemanticFailure(
        "EMBEDDING_TRANSIENT",
        "the query was not embedded: the embedder call failed (retryable)"
      )

  /** The embedder is unavailable (`EmbedError.Unavailable`, or an unknown embedder error). */
  case EMBEDDING_UNAVAILABLE
      extends SemanticFailure(
        "EMBEDDING_UNAVAILABLE",
        "the query was not embedded: the embedder is unavailable"
      )

  /** A logical index has no valid configured physical name. */
  case INDEX_NAME_INVALID
      extends SemanticFailure(
        "INDEX_NAME_INVALID",
        "a vector index has no valid configured physical name"
      )

  /** The vector index query failed transiently (`StorageError.Transient`). */
  case INDEX_TRANSIENT
      extends SemanticFailure(
        "INDEX_TRANSIENT",
        PortFaults.text(PortFaults.Port.VECTOR_INDEX, PortFaults.Kind.TRANSIENT)
      )

  /** The vector index does not exist (`StorageError.NotFound`). */
  case INDEX_NOT_FOUND
      extends SemanticFailure(
        "INDEX_NOT_FOUND",
        PortFaults.text(PortFaults.Port.VECTOR_INDEX, PortFaults.Kind.NOT_FOUND)
      )

  /** The vector index refused the query (every other storage error). */
  case INDEX_REFUSED
      extends SemanticFailure(
        "INDEX_REFUSED",
        PortFaults.text(PortFaults.Port.VECTOR_INDEX, PortFaults.Kind.REFUSED)
      )

  /** The hits could not be built into a bounded context (model ID, run ID or limits invalid). */
  case CONTEXT_INVALID
      extends SemanticFailure("CONTEXT_INVALID", "the semantic context could not be built")

  /** True for the failures a later query may not have. */
  def retryable: Boolean = this == EMBEDDING_TRANSIENT || this == INDEX_TRANSIENT
}

object SemanticFailure {

  val RuleVersion: String = PortFaults.RuleVersion

  /** The failure of an embedder error, by its kind only (never `e.detail`). */
  def ofEmbed(e: EmbedError): SemanticFailure = e match {
    case _: EmbedError.InvalidInput => EMBEDDING_INVALID_INPUT
    case _: EmbedError.Transient    => EMBEDDING_TRANSIENT
    case _                          => EMBEDDING_UNAVAILABLE
  }

  /** The failure of a vector index query error, by its kind only (never `e.message`). */
  def ofIndex(e: StorageError): SemanticFailure = PortFaults.kind(e) match {
    case PortFaults.Kind.TRANSIENT => INDEX_TRANSIENT
    case PortFaults.Kind.NOT_FOUND => INDEX_NOT_FOUND
    case _                         => INDEX_REFUSED
  }

  /** Every text a semantic failure can give. */
  val Texts: Vector[String] = values.toVector.map(_.text)
}
