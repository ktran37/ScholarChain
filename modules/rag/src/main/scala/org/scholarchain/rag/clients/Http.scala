package org.scholarchain.rag.clients

import java.io.IOException
import java.net.URI
import java.net.http.{HttpClient, HttpRequest, HttpResponse, HttpTimeoutException}
import java.nio.charset.StandardCharsets
import java.time.Duration

import scala.jdk.CollectionConverters.*
import scala.util.control.NonFatal

import org.scholarchain.core.config.ConfigValidator

/** One HTTP answer: status, headers by lower-case name, body as UTF-8 text. */
final case class HttpReply(status: Int, headers: Map[String, Vector[String]], body: String) {
  def header(name: String): Option[String] =
    headers.get(name.toLowerCase(java.util.Locale.ROOT)).flatMap(_.headOption)
}

/** The HTTP boundary of the Anthropic and Voyage clients (P13B-B5, human decision 8: the JDK
  * `java.net.http.HttpClient`, no SDK). `post` never throws: a failure before a status line arrives
  * (connection refused, reset, timeout) is `Left` with a fixed failure class name, never the
  * exception message (which can hold the host or a proxy text).
  */
trait HttpTransport {
  def post(
      uri: URI,
      headers: Vector[(String, String)],
      body: String,
      timeout: Duration
  ): Either[String, HttpReply]
}

/** `HttpTransport` over the JDK client: HTTP/1.1, redirects never followed (a key is never sent to
  * a host the configuration did not name), the system default proxy selection of the JDK client
  * (none unless set), connect timeout from the caller.
  */
final class JdkHttpTransport(connectTimeout: Duration) extends HttpTransport {

  private val client: HttpClient =
    HttpClient
      .newBuilder()
      .version(HttpClient.Version.HTTP_1_1)
      .followRedirects(HttpClient.Redirect.NEVER)
      .connectTimeout(connectTimeout)
      .build()

  def post(
      uri: URI,
      headers: Vector[(String, String)],
      body: String,
      timeout: Duration
  ): Either[String, HttpReply] =
    try {
      val b = HttpRequest
        .newBuilder(uri)
        .timeout(timeout)
        .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
      headers.foreach((k, v) => b.header(k, v))
      val r = client.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
      val hs = r
        .headers()
        .map()
        .asScala
        .toMap
        .map((k, v) => k.toLowerCase(java.util.Locale.ROOT) -> v.asScala.toVector)
      Right(HttpReply(r.statusCode(), hs, Option(r.body()).getOrElse("")))
    } catch {
      case _: HttpTimeoutException => Left("TIMEOUT")
      case _: InterruptedException =>
        Thread.currentThread().interrupt(); Left("INTERRUPTED")
      case e: IOException => Left(s"IO:${e.getClass.getSimpleName}")
      case NonFatal(e)    => Left(s"CLIENT:${e.getClass.getSimpleName}")
    }

  override def toString: String = "JdkHttpTransport(HTTP/1.1, no redirects)"
}

/** How a configured base URL joins an API path (review P13B-R2-05 (c)).
  *
  * Rule `base-url-join/1`: the base URL must pass `ConfigValidator.endpointUrlAllowed` (an
  * `https://` URL, or `http://localhost` / `http://127.0.0.1`, optional port and path, no user
  * information, query, fragment or trailing `/`). The API path is `/v1/<resource>`. When the base
  * URL's path already ends with the segment `/v1`, only `/<resource>` is appended; otherwise the
  * whole `/v1/<resource>`. So `https://api.anthropic.com` gives
  * `https://api.anthropic.com/v1/messages`, `https://proxy.example/v1` gives
  * `https://proxy.example/v1/messages` (never `/v1/v1/messages`), and
  * `https://proxy.example/anthropic` gives `https://proxy.example/anthropic/v1/messages`.
  */
object BaseUrls {

  val RuleVersion: String = "base-url-join/1"

  /** `base` joined with `/v1/<resource>`; `resource` is one lower-case path segment. */
  def join(base: String, resource: String): Either[String, URI] =
    if (base == null || !ConfigValidator.endpointUrlAllowed(base))
      Left(
        "the base URL is not an https:// URL or an http://localhost or http://127.0.0.1 URL " +
          "(no user information, query, fragment or trailing /)"
      )
    else if (resource == null || !resource.matches("^[a-z][a-z0-9-]{0,63}$"))
      Left("the API resource must be one lower-case path segment")
    else {
      val uri = URI.create(base)
      val path = Option(uri.getRawPath).getOrElse("")
      val joined =
        if (path == "/v1" || path.endsWith("/v1")) s"$base/$resource" else s"$base/v1/$resource"
      try Right(URI.create(joined))
      catch { case NonFatal(_) => Left("the joined API URL is not a valid URI") }
    }

  /** True when `url` is a plain-http URL of the local host (a test stub). */
  def isLocal(url: String): Boolean =
    url != null && "^http://(127\\.0\\.0\\.1|localhost)(:[0-9]{1,5})?(/.*)?$".r.matches(url)
}

/** The bounded retry rule of the model clients (`models.maxRetries`; P13B-B3: idempotent requests
  * only). Every request these clients send is idempotent: Messages, Embeddings and Converse calls
  * change no state on the provider side (a repeat may cost tokens; every attempt is logged).
  *
  *   - at most `maxRetries` retries after the first attempt;
  *   - a `retry-after` header (whole or decimal seconds) is honoured when it is at most
  *     `maxRetryAfterMs`; a larger value ends the retries (the call fails as retryable, so a later
  *     call may succeed); an unparsable value falls back to the backoff;
  *   - otherwise exponential backoff `baseDelayMs * 2^(retry-1)`, capped at `maxDelayMs`, no jitter
  *     (deterministic; the call volume here is one process's sequential calls).
  *
  * Across layers (`RetryPolicy.RuleVersion` `model-retry/2`, review P13B-R5-04): when the retries
  * end on an answer that carried a `retry-after` the client did not wait out (above the bound, or
  * the retries ran out), the language-model clients return `ModelError.Transient` with `reattempt
  * = false`, so `StructuredCall` does not send its next attempt at once. The Anthropic client also
  * retries a `TIMEOUT` (no response within `models.requestTimeoutMs`) at most once per call, and a
  * chain with a timed-out request ends `reattempt = false`.
  */
final case class RetryPolicy(
    maxRetries: Int,
    baseDelayMs: Long = 500L,
    maxDelayMs: Long = 8000L,
    maxRetryAfterMs: Long = 20000L
) {

  /** The wait before retry number `retry` (1-based), or `None` when no retry may follow. */
  def delayBefore(retry: Int, retryAfter: Option[String]): Option[Long] =
    if (retry < 1 || retry > maxRetries) None
    else
      retryAfter.flatMap(RetryPolicy.parseRetryAfterMs) match {
        case Some(ms) if ms > maxRetryAfterMs => None
        case Some(ms)                         => Some(ms)
        case None                             =>
          Some(math.min(maxDelayMs, baseDelayMs * (1L << math.min(retry - 1, 20))))
      }
}

object RetryPolicy {

  /** The retry rule, including the cross-layer marks (`model-retry/1` had none). */
  val RuleVersion: String = "model-retry/2"

  /** True when `retryAfter` is a parsable, positive wait: a server instruction the caller must not
    * answer with an immediate new request.
    */
  def asksToWait(retryAfter: Option[String]): Boolean =
    retryAfter.flatMap(parseRetryAfterMs).exists(_ > 0)

  /** `retry-after` in whole or decimal seconds, as milliseconds; `None` for any other form (an HTTP
    * date is not used by these APIs' documented behaviour here and falls back to backoff).
    */
  def parseRetryAfterMs(value: String): Option[Long] =
    Option(value)
      .map(_.trim)
      .filter(_.matches("^[0-9]{1,6}(\\.[0-9]{1,3})?$"))
      .map(v => math.round(v.toDouble * 1000.0))
}

/** Text hygiene of every diagnostic the clients produce. */
object ClientText {

  /** `text` with every occurrence of `secret` replaced, control characters removed and the length
    * bounded. Used on every error detail as a second guard (details are built from fixed words,
    * status codes and provider error types only).
    */
  def scrub(text: String, secret: Option[String], max: Int = 160): String = {
    val base = Option(text).getOrElse("")
    val noKey = secret.filter(_.nonEmpty).fold(base)(s => base.replace(s, "<redacted>"))
    val clean = noKey.map(c => if (Character.isISOControl(c)) ' ' else c)
    if (clean.length <= max) clean else clean.take(max)
  }

  /** A provider request ID that is safe to log: 1 to 128 characters of `[A-Za-z0-9_.:-]` that do
    * not contain `secret` (a header echoing the key is dropped).
    */
  def requestId(raw: Option[String], secret: Option[String] = None): Option[String] =
    raw
      .map(_.trim)
      .filter(_.matches("^[A-Za-z0-9_.:-]{1,128}$"))
      .filterNot(id => secret.exists(s => s.nonEmpty && (id.contains(s) || s.contains(id))))
}
