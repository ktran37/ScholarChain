package org.scholarchain.services.auth

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import java.security.MessageDigest

import scala.util.control.NonFatal

import org.scholarchain.services.http.{ApiError, ErrorCode}

/** Authorization scopes of the REST surface (README "403: authenticated caller lacks permission").
  */
enum Scope(val wire: String) {

  /** `POST /v1/query`. */
  case QUERY extends Scope("query:write")

  /** `GET /v1/jobs/{jobId}` and `/result`, `GET /v1/queries/{queryId}/evidence`,
    * `GET /v1/evidence/{evidenceId}`.
    */
  case READ extends Scope("results:read")

  /** `GET /v1/graph/nodes/{nodeId}` and its neighbors. */
  case GRAPH extends Scope("graph:read")

  /** `GET /v1/explain/{queryId}`. */
  case AUDIT extends Scope("audit:read")

  /** `GET /metrics`. */
  case METRICS extends Scope("metrics:read")
}

object Scope {
  val All: Set[Scope] = values.toSet
}

/** The authenticated caller: a stable, non-secret name (`[A-Za-z0-9._:@-]{1,128}`, the storage
  * `principal` shape) and its scopes. Never the token or anything derived from it.
  */
final case class Principal(name: String, scopes: Set[Scope])

object Principal {
  val Anonymous: Principal = Principal("anonymous", Set.empty)
  private val NameRe = "^[A-Za-z0-9._:@-]{1,128}$".r
  def validName(n: String): Boolean = n != null && NameRe.matches(n)
}

/** One accepted credential: the caller it authenticates and the SHA-256 digest of its bearer token.
  * The token itself is not kept. `toString` never shows the digest.
  */
final class Credential private (val principal: Principal, private val digest: Array[Byte]) {
  private[auth] def matches(presented: Array[Byte]): Boolean =
    MessageDigest.isEqual(digest, presented)
  override def toString: String = s"Credential(${principal.name}, <redacted>)"
}

object Credential {

  /** RFC 6750 `b64token`. */
  private val TokenRe = "^[A-Za-z0-9._~+/-]+=*$".r

  /** Shortest accepted configured token (entropy floor) and longest presented token. */
  val MinTokenChars: Int = 32
  val MaxTokenChars: Int = 4096

  def digestOf(token: String): Array[Byte] =
    MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII))

  def wellFormed(token: String): Boolean =
    token != null && token.length <= MaxTokenChars && TokenRe.matches(token)

  /** A credential from a configured token; the error never contains the token. */
  def of(principal: Principal, token: String): Either[String, Credential] =
    if (!Principal.validName(principal.name)) Left("the principal name is not valid")
    else if (principal.scopes.isEmpty) Left("a credential needs at least one scope")
    else if (!wellFormed(token) || token.length < MinTokenChars)
      Left(
        s"a configured token must be $MinTokenChars to $MaxTokenChars characters of [A-Za-z0-9._~+/-]"
      )
    else Right(new Credential(principal, digestOf(token)))
}

/** Where the accepted credentials come from (services-local port, human decision D2). */
trait TokenSource {

  /** A fixed, non-secret description for readiness and logs (never a path, ID or value). */
  def kind: String

  def load(): Either[String, Vector[Credential]]
}

/** Credentials given in code: tests and fixture tokens only. */
final class StaticTokenSource(credentials: Vector[Credential]) extends TokenSource {
  val kind: String = "static"
  def load(): Either[String, Vector[Credential]] =
    Either.cond(credentials.nonEmpty, credentials, "no credential is configured")
}

/** Local runs: one token in a file the developer creates OUTSIDE the repository from the approved
  * placeholder `modules/services/local/api-token.example` (lines starting with `#` and blank lines
  * are ignored; exactly one token line). The placeholder value itself is refused, so a copied but
  * unedited example never authenticates. The caller gets every scope. Error messages never contain
  * the file content or its path.
  */
final class LocalFileTokenSource(path: Path, principalName: String = "local-developer")
    extends TokenSource {
  val kind: String = "local-file"
  def load(): Either[String, Vector[Credential]] =
    try {
      if (path == null || !Files.isRegularFile(path)) Left("the local token file does not exist")
      else if (Files.size(path) > 8192) Left("the local token file is larger than 8 KiB")
      else {
        val lines = new String(Files.readAllBytes(path), StandardCharsets.UTF_8).linesIterator
          .map(_.trim)
          .filter(l => l.nonEmpty && !l.startsWith("#"))
          .toVector
        lines match {
          case Vector(t) if t.startsWith(LocalFileTokenSource.PlaceholderPrefix) =>
            Left(
              "the local token file still holds the placeholder; replace it with a local random token"
            )
          case Vector(t) => Credential.of(Principal(principalName, Scope.All), t).map(Vector(_))
          case _         => Left("the local token file must hold exactly one token line")
        }
      }
    } catch {
      case NonFatal(e) => Left(s"the local token file cannot be read (${e.getClass.getSimpleName})")
    }
}

object LocalFileTokenSource {

  /** The placeholder line of `api-token.example` starts with this text. */
  val PlaceholderPrefix: String = "REPLACE_WITH"
}

/** Deployed runs: the token is the value of the Secrets Manager entry named by
  * `ScholarChainConfig.secrets.apiTokenSecretId` (a name or ARN, never a value).
  *
  * STUB (human decision D2, P10-WO-03): reading Secrets Manager needs an AWS SDK client, which is a
  * new library (human-written approval record, `dependency-updater` and `build-engineer`) or a
  * storage-owned adapter; neither exists in this phase. Until then this source reports itself
  * unavailable, so a deployed service stays not ready and every authenticated route answers 503
  * `AUTH_UNAVAILABLE`. It never falls back to another token.
  */
final class SecretsManagerTokenSource(secretId: String) extends TokenSource {
  val kind: String = "secrets-manager"
  def load(): Either[String, Vector[Credential]] =
    Left("the Secrets Manager token source is not implemented in this build")
  override def toString: String = "SecretsManagerTokenSource(<reference>)"
}

/** Bearer authentication: `Authorization: Bearer <token>`, exactly one header. The presented token
  * is hashed (SHA-256) and the digest compared with EVERY credential's digest by
  * `MessageDigest.isEqual` (constant time for equal lengths, and every comparison is made), so
  * neither the position of a mismatch nor the number of credentials checked depends on the token.
  * Missing, malformed and wrong tokens get the same 401 message; the token is never echoed, logged
  * or stored.
  */
final class Authenticator(source: TokenSource) {

  private val loaded: Either[String, Vector[Credential]] =
    try source.load()
    catch { case NonFatal(e) => Left(s"token source failed (${e.getClass.getSimpleName})") }

  def available: Boolean = loaded.isRight

  /** Why the token source is unavailable (fixed text, no secret). */
  def problem: Option[String] = loaded.left.toOption

  def sourceKind: String = source.kind

  private val challenge = "WWW-Authenticate" -> "Bearer realm=\"scholarchain\""

  private def unauthenticated(invalid: Boolean) =
    ApiError(
      ErrorCode.UNAUTHENTICATED,
      "a valid bearer token is required",
      headers = Vector(
        if (invalid) "WWW-Authenticate" -> "Bearer realm=\"scholarchain\", error=\"invalid_token\""
        else challenge
      )
    )

  def authenticate(header: Option[String], headerCount: Int): Either[ApiError, Principal] =
    loaded match {
      case Left(_) =>
        Left(
          ApiError(
            ErrorCode.AUTH_UNAVAILABLE,
            "authentication is not available",
            retryAfterSeconds = Some(30)
          )
        )
      case Right(credentials) =>
        if (headerCount != 1 || header.isEmpty) Left(unauthenticated(headerCount > 1))
        else {
          val h = header.get
          val token =
            if (h.length > 7 && h.substring(0, 7).equalsIgnoreCase("bearer ")) Some(h.substring(7))
            else None
          token.filter(Credential.wellFormed) match {
            case None    => Left(unauthenticated(true))
            case Some(t) =>
              val presented = Credential.digestOf(t)
              var found: Option[Principal] = None
              credentials.foreach { c =>
                if (c.matches(presented) && found.isEmpty) found = Some(c.principal)
              }
              found.toRight(unauthenticated(true))
          }
        }
    }
}
