package org.scholarchain.storage.aws

import org.scholarchain.storage.api.StorageError

/** The synthetic identity a stubbed `LiveClients` signs its requests with (P13B-R4-03).
  *
  * It is a storage-owned type, so no AWS SDK type appears in storage's public API, and stub mode
  * cannot be handed any other provider (in particular not `DefaultCredentialsProvider`, which would
  * read `~/.aws` or the environment). From it `LiveClients` builds a `StaticCredentialsProvider`
  * itself; the signing text is derived from the key ID and is not a credential of any account. The
  * local stubs never check a signature; they only read the credential scope (key ID, region from
  * `application.region`, service).
  *
  * A key ID is `AKIDSTUB` followed by 12 upper-case letters or digits (`KeyIdPattern`): the shape
  * of an access key ID, under a prefix that is not one AWS issues for access keys (`AKIA`, `ASIA`),
  * so a real key ID is refused.
  */
final class StubIdentity private (val keyId: String) {

  override def equals(other: Any): Boolean = other match {
    case s: StubIdentity => s.keyId == keyId
    case _               => false
  }

  override def hashCode: Int = keyId.hashCode

  override def toString: String = s"StubIdentity($keyId)"
}

object StubIdentity {

  /** The key IDs a stub identity may carry. */
  val KeyIdPattern: String = "^AKIDSTUB[A-Z0-9]{12}$"

  /** The fixed synthetic identity every storage test uses. */
  val Default: StubIdentity = new StubIdentity("AKIDSTUBFAKE00000000")

  /** A stub identity with `keyId`, or `Invalid` when it does not match `KeyIdPattern`. */
  def of(keyId: String): Either[StorageError, StubIdentity] =
    if (keyId != null && keyId.matches(KeyIdPattern)) Right(new StubIdentity(keyId))
    else Left(StorageError.Invalid(s"a stub identity key ID must match $KeyIdPattern"))

  /** The synthetic signing text of `identity` (derived from its key ID; signs local requests only).
    */
  private[aws] def signingText(identity: StubIdentity): String =
    s"stub-signing-text-for-${identity.keyId}"
}
