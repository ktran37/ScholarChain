package org.scholarchain.rag.clients

import java.util.Locale

/** The fake AWS identity of a stubbed Bedrock client (review P13B-R5-10; the same shape as
  * storage's `StubIdentity` of P13B-B4-REPAIR-01, defined here because rag depends on `storageApi`
  * only).
  *
  * It holds a key ID only, of the form `AKIDSTUB` plus 12 of `[A-Z0-9]` (never the `AKIA` or `ASIA`
  * prefix of a real key). `ModelClients` builds the SDK's static credentials provider from it
  * itself, so `ClientAccess.Stub` carries no SDK type and stub mode can never use the default
  * credentials chain (a test never reads local AWS settings and never sends a real key ID to a
  * stub). The signing text is derived from the key ID; no signing value is written in this file.
  */
final class StubIdentity private (val keyId: String) {

  /** The fake signing text, derived from the key ID (no literal value). */
  private[clients] def signingText: String =
    "stub-signing-" + keyId.toLowerCase(Locale.ROOT).reverse

  override def equals(o: Any): Boolean = o match {
    case s: StubIdentity => s.keyId == keyId
    case _               => false
  }

  override def hashCode: Int = keyId.hashCode

  override def toString: String = s"StubIdentity($keyId)"
}

object StubIdentity {

  /** The accepted key ID form. */
  val KeyIdPattern: String = "^AKIDSTUB[A-Z0-9]{12}$"

  /** The default fake identity (the key ID the client tests used before). */
  val Default: StubIdentity = new StubIdentity("AKIDSTUBFAKE00000000")

  /** A stub identity with `keyId`, or why it is refused. The message never echoes the input. */
  def of(keyId: String): Either[String, StubIdentity] =
    if (keyId == null || !keyId.matches(KeyIdPattern))
      Left("a stub key ID must be AKIDSTUB followed by 12 of [A-Z0-9]")
    else Right(new StubIdentity(keyId))
}
