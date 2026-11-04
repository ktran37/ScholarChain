/** Validation of the local services image reference (owner: build-engineer).
  *
  * Accepts `[registry[:port]/]repository[:tag]` where the tag is required. A registry host may
  * carry a port (`registry.example.com:5000/scholarchain/services:0.1.0`). Rejected: untagged
  * references, the `latest` tag (any case), digests, uppercase repository paths, and empty input.
  */
object ImageReference {

  private val pattern: String =
    """(?:[A-Za-z0-9.-]+(?::[0-9]+)?/)?[a-z0-9][a-z0-9._/-]*:[A-Za-z0-9._-]+"""

  def check(ref: String): Either[String, String] =
    if (!ref.matches(pattern))
      Left("not a valid image reference: expected [registry[:port]/]name:tag")
    else if (ref.substring(ref.lastIndexOf(':') + 1).equalsIgnoreCase("latest"))
      Left("the latest tag is not allowed; use an explicit tag")
    else Right(ref)
}
