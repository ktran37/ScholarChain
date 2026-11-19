package org.scholarchain.services.auth

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import java.security.MessageDigest

import scala.util.control.NonFatal

import org.scholarchain.services.http.{ApiError, ErrorCode}
import org.scholarchain.storage.api.{Redacted, SecretError, SecretReader}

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

  /** True for a source whose credentials change while the process runs (P13B-B6: the Secrets
    * Manager source). The `Authenticator` then never calls `load` on a request or a probe: it reads
    * `cached` only, and a background refresher calls `load` every `refreshCheckMillis` (the source
    * itself decides whether a read is due, so the read rate stays bounded). False (the default):
    * `load` is called once, at construction, as before.
    */
  def refreshing: Boolean = false

  /** The credentials last loaded, without any read (refreshing sources only). */
  def cached: Either[String, Vector[Credential]] = load()

  /** How often the `Authenticator`'s refresher asks a refreshing source to `load`. */
  def refreshCheckMillis: Long = 5000L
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
  * `ScholarChainConfig.secrets.apiTokenSecretId` (a name or ARN, never a value), read through the
  * storage `SecretReader` port (`LiveClients.secrets`, Secrets Manager `GetSecretValue`, P13B-B6).
  * The value is the bare token (`scripts/smoke-test.sh` reads it the same way): surrounding
  * whitespace and line ends are removed, and it must be a well-formed token of at least
  * `Credential.MinTokenChars` characters. The caller it authenticates is `principalName` with every
  * scope (the smoke test needs `query:write` and `results:read`).
  *
  * Bounded refresh (rule `services-token-refresh/1`), on the `nanoTime` clock:
  *   - after a successful read, the next read is due `refreshSeconds` later;
  *   - after a failed read, the next read is due `retrySeconds` later (never a tight loop);
  *   - a THROTTLED or retryable failure keeps the last good credentials for at most
  *     `maxStaleSeconds` after that good read, then fails closed;
  *   - `NotFound`, `AccessDenied`, a non-retryable failure or a value that is not a well-formed
  *     token fails closed at once (the secret was removed, access was revoked or the value is
  *     wrong): no last-good fallback, and never another token.
  *
  * Fail closed: until a read succeeds the source is unavailable, so readiness reports
  * `token-source` false (503) and every authenticated route answers 503 `AUTH_UNAVAILABLE`. No
  * message, `toString` or log line contains the token or the secret ID: messages are fixed text
  * plus the service error code of `SecretError`.
  */
final class SecretsManagerTokenSource(
    secretId: String,
    reader: SecretReader,
    principalName: String = SecretsManagerTokenSource.DefaultPrincipal,
    refreshSeconds: Long = SecretsManagerTokenSource.DefaultRefreshSeconds,
    retrySeconds: Long = SecretsManagerTokenSource.DefaultRetrySeconds,
    maxStaleSeconds: Long = SecretsManagerTokenSource.DefaultMaxStaleSeconds,
    nanoTime: () => Long = () => System.nanoTime(),
    checkEveryMillis: Long = 5000L
) extends TokenSource {
  import SecretsManagerTokenSource.*

  val kind: String = "secrets-manager"
  override def refreshing: Boolean = true
  override def refreshCheckMillis: Long = checkEveryMillis

  private var state: Either[String, Vector[Credential]] = Left(NotYetRead)
  private var lastGood: Option[(Vector[Credential], Long)] = None
  private var nextReadAt: Option[Long] = None
  private var readCount = 0L

  /** Secrets Manager reads made so far (tests and the refresh bound). */
  def reads: Long = synchronized(readCount)

  override def cached: Either[String, Vector[Credential]] = synchronized(state)

  /** Reads the secret when a read is due (the first call always reads), then returns the current
    * credentials or the fixed reason they are unavailable. Never throws.
    */
  def load(): Either[String, Vector[Credential]] = synchronized {
    val now = nanoTime()
    if (nextReadAt.forall(at => now - at >= 0)) read(now)
    state
  }

  private def secs(s: Long): Long = s * 1000000000L

  private def read(now: Long): Unit = {
    readCount += 1
    val result: Either[SecretError, Redacted] =
      if (secretId == null || secretId.isEmpty || reader == null)
        Left(SecretError.Failed("NotConfigured", retryable = false))
      else
        try Option(reader.read(secretId)).getOrElse(Left(SecretError.Failed("Null", false)))
        catch { case NonFatal(_) => Left(SecretError.Failed("Thrown", retryable = true)) }
    result match {
      case Right(value) =>
        credentialOf(value) match {
          case Right(c) =>
            state = Right(Vector(c))
            lastGood = Some((Vector(c), now))
            nextReadAt = Some(now + secs(refreshSeconds))
          case Left(why) =>
            state = Left(why); lastGood = None; nextReadAt = Some(now + secs(retrySeconds))
        }
      case Left(e) =>
        val why = s"the API token secret was not read: ${e.message}"
        val keep = e.retryable && lastGood.exists((_, at) => now - at < secs(maxStaleSeconds))
        state = if (keep) Right(lastGood.get._1) else Left(why)
        if (!keep) lastGood = if (e.retryable) lastGood else None
        nextReadAt = Some(now + secs(retrySeconds))
    }
  }

  private def credentialOf(value: Redacted): Either[String, Credential] =
    if (value == null) Left(InvalidValue)
    else {
      val token = value.reveal.trim
      if (!Credential.wellFormed(token) || token.length < Credential.MinTokenChars)
        Left(InvalidValue)
      else
        Credential.of(Principal(principalName, Scope.All), token).left.map(_ => InvalidValue)
    }

  override def toString: String = "SecretsManagerTokenSource(<reference>)"
}

object SecretsManagerTokenSource {
  val RuleVersion: String = "services-token-refresh/1"
  val DefaultPrincipal: String = "api-client"
  val DefaultRefreshSeconds: Long = 300L
  val DefaultRetrySeconds: Long = 15L
  val DefaultMaxStaleSeconds: Long = 900L

  val NotYetRead: String = "the API token secret has not been read yet"
  val InvalidValue: String =
    s"the API token secret value is not a well-formed token (${Credential.MinTokenChars} to " +
      s"${Credential.MaxTokenChars} characters of [A-Za-z0-9._~+/-]; value not shown)"
}

/** Bearer authentication: `Authorization: Bearer <token>`, exactly one header. The presented token
  * is hashed (SHA-256) and the digest compared with EVERY credential's digest by
  * `MessageDigest.isEqual` (constant time for equal lengths, and every comparison is made), so
  * neither the position of a mismatch nor the number of credentials checked depends on the token.
  * Missing, malformed and wrong tokens get the same 401 message; the token is never echoed, logged
  * or stored.
  */
final class Authenticator(source: TokenSource) {

  private def guarded(f: => Either[String, Vector[Credential]]) =
    try Option(f).getOrElse(Left("token source returned nothing"))
    catch { case NonFatal(e) => Left(s"token source failed (${e.getClass.getSimpleName})") }

  private val initial: Either[String, Vector[Credential]] = guarded(source.load())

  /** A refreshing source (P13B-B6) is refreshed by one daemon thread, never on a request or a probe
    * (readiness stays an in-process check; the read rate is bounded by the source).
    */
  private val refresher: Option[java.util.concurrent.ScheduledExecutorService] =
    Option.when(source.refreshing) {
      val ex = java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r =>
        val t = new Thread(r, "services-token-refresh")
        t.setDaemon(true)
        t
      }
      val every = math.max(10L, source.refreshCheckMillis)
      ex.scheduleWithFixedDelay(
        () => { guarded(source.load()); () },
        every,
        every,
        java.util.concurrent.TimeUnit.MILLISECONDS
      )
      ex
    }

  private def loaded: Either[String, Vector[Credential]] =
    if (source.refreshing) guarded(source.cached) else initial

  def available: Boolean = loaded.isRight

  /** Why the token source is unavailable (fixed text, no secret). */
  def problem: Option[String] = loaded.left.toOption

  def sourceKind: String = source.kind

  /** Stops the refresher (shutdown). */
  def close(): Unit = refresher.foreach(_.shutdownNow())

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
          ApiError.hinted(ErrorCode.AUTH_UNAVAILABLE, "authentication is not available")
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
