package org.scholarchain.services.http

import java.nio.charset.StandardCharsets
import java.security.SecureRandom

/** The typed error codes of the REST surface and the HTTP status each maps to (README "Error
  * model"). Every error response is `{"error", "message", "traceId", "requestId", "retryable"}`;
  * the message is a fixed text chosen here or by the application layer, never exception text, a
  * stack trace, a header value or a secret.
  */
enum ErrorCode(val status: Int, val retryable: Boolean) {
  // 400
  case MALFORMED_JSON extends ErrorCode(400, false)
  case INVALID_FIELD extends ErrorCode(400, false)
  case INVALID_PARAMETER extends ErrorCode(400, false)
  case INVALID_ID extends ErrorCode(400, false)
  case INVALID_IDEMPOTENCY_KEY extends ErrorCode(400, false)
  case INVALID_CURSOR extends ErrorCode(400, false)
  // 401, 403
  case UNAUTHENTICATED extends ErrorCode(401, false)
  case FORBIDDEN extends ErrorCode(403, false)
  // 404, 405
  case ROUTE_NOT_FOUND extends ErrorCode(404, false)
  case QUERY_NOT_FOUND extends ErrorCode(404, false)
  case JOB_NOT_FOUND extends ErrorCode(404, false)
  case EVIDENCE_NOT_FOUND extends ErrorCode(404, false)
  case NODE_NOT_FOUND extends ErrorCode(404, false)
  case METHOD_NOT_ALLOWED extends ErrorCode(405, false)
  // 409
  case IDEMPOTENCY_CONFLICT extends ErrorCode(409, false)
  case IDEMPOTENCY_KEY_EXPIRED extends ErrorCode(409, false)
  case REQUEST_IN_PROGRESS extends ErrorCode(409, true)
  case JOB_NOT_FINISHED extends ErrorCode(409, true)
  case JOB_CANCELLED extends ErrorCode(409, false)
  // 413, 415
  case PAYLOAD_TOO_LARGE extends ErrorCode(413, false)
  case UNSUPPORTED_MEDIA_TYPE extends ErrorCode(415, false)
  // 422
  case UNSUPPORTED_CONSTRAINT extends ErrorCode(422, false)
  case UNSUPPORTED_RETRIEVAL_PLAN extends ErrorCode(422, false)
  case UNSUPPORTED_NODE_TYPE extends ErrorCode(422, false)
  case UNSUPPORTED_EDGE_TYPE extends ErrorCode(422, false)
  // 429
  case QUEUE_FULL extends ErrorCode(429, true)
  // 500, 502, 503, 504
  case INTERNAL_ERROR extends ErrorCode(500, false)
  case DOWNSTREAM_FAILURE extends ErrorCode(502, true)
  case NOT_READY extends ErrorCode(503, true)
  case AUTH_UNAVAILABLE extends ErrorCode(503, true)
  case DOWNSTREAM_UNAVAILABLE extends ErrorCode(503, true)
  case SERVER_BUSY extends ErrorCode(503, true)
  case CAPACITY_EXCEEDED extends ErrorCode(503, true)
  case WORKFLOW_TIMEOUT extends ErrorCode(504, true)
  case DOWNSTREAM_TIMEOUT extends ErrorCode(504, true)
  // the language model (Phase 11 repair 03, P11-R1-08): rag's `RagOutcome.modelFailure`, or the
  // services model guard (breaker, deadline). The message names rag's `ModelFailure` code, never
  // provider text. MODEL_FAILURE: a retry does not help until the model or its configuration
  // changes; MODEL_TRANSIENT_FAILURE: throttling, a 5xx, or the model breaker open;
  // MODEL_TIMEOUT: the model did not answer within its timeout or the request deadline
  case MODEL_FAILURE extends ErrorCode(502, false)
  case MODEL_TRANSIENT_FAILURE extends ErrorCode(503, true)
  case MODEL_TIMEOUT extends ErrorCode(504, true)
}

object ErrorCode {
  def fromName(name: String): Option[ErrorCode] = values.find(_.toString == name)
}

/** The one Retry-After table (P10-repair-03, R3-5): the hint of a code is the same wherever it is
  * answered, directly or later from a stored job error. Every hint in the services comes from here
  * (`ApiError.hinted`, `Downstream.retryAfter`); only the final-failure and replay answers drop it
  * on purpose (`retryAfterSeconds = None`). `None` exactly for a code that is not retryable.
  */
object RetryHints {

  def of(code: ErrorCode): Option[Int] = code match {
    case ErrorCode.CAPACITY_EXCEEDED | ErrorCode.AUTH_UNAVAILABLE  => Some(30)
    case ErrorCode.DOWNSTREAM_UNAVAILABLE | ErrorCode.NOT_READY    => Some(5)
    case ErrorCode.MODEL_TRANSIENT_FAILURE                         => Some(5)
    case ErrorCode.MODEL_TIMEOUT                                   => Some(2)
    case ErrorCode.SERVER_BUSY | ErrorCode.REQUEST_IN_PROGRESS     => Some(1)
    case ErrorCode.JOB_NOT_FINISHED                                => Some(1)
    case ErrorCode.QUEUE_FULL | ErrorCode.DOWNSTREAM_FAILURE       => Some(2)
    case ErrorCode.DOWNSTREAM_TIMEOUT | ErrorCode.WORKFLOW_TIMEOUT => Some(2)
    case other if other.retryable => Some(2) // a new retryable code: the default until listed
    case _                        => None
  }
}

/** One typed failure. `retryAfterSeconds` becomes the `Retry-After` header. `retryableOverride`
  * replaces the code's default `retryable` (a replayed failure is not retryable with the same
  * Idempotency-Key even when its code is).
  */
final case class ApiError(
    code: ErrorCode,
    message: String,
    retryAfterSeconds: Option[Int] = None,
    headers: Vector[(String, String)] = Vector.empty,
    retryableOverride: Option[Boolean] = None
) {
  def status: Int = code.status
  def retryable: Boolean = retryableOverride.getOrElse(code.retryable)
}

object ApiError {

  /** A typed failure with the code's Retry-After hint from `RetryHints` (R3-5). */
  def hinted(
      code: ErrorCode,
      message: String,
      headers: Vector[(String, String)] = Vector.empty
  ): ApiError = ApiError(code, message, RetryHints.of(code), headers)
}

/** A parsed request, with the identifiers assigned at the edge. Header names are lower case. The
  * body is raw bytes, at most the configured bound.
  */
final case class ApiRequest(
    method: String,
    rawPath: String,
    segments: Vector[String],
    query: Map[String, Vector[String]],
    headers: Map[String, Vector[String]],
    body: Array[Byte],
    requestId: String,
    traceId: String
) {
  def header(name: String): Option[String] = headers.get(name.toLowerCase).flatMap(_.headOption)
  def headerCount(name: String): Int = headers.get(name.toLowerCase).map(_.size).getOrElse(0)
  def param(name: String): Option[String] = query.get(name).flatMap(_.headOption)
  def paramCount(name: String): Int = query.get(name).map(_.size).getOrElse(0)
}

/** A response: a status, a JSON (or text) body and extra headers. */
final case class ApiResponse(
    status: Int,
    body: Array[Byte],
    contentType: String = "application/json; charset=utf-8",
    headers: Vector[(String, String)] = Vector.empty
) {
  def withHeader(name: String, value: String): ApiResponse =
    copy(headers = headers :+ (name -> value))
}

object ApiResponse {

  def json(status: Int, value: ujson.Value): ApiResponse =
    ApiResponse(status, ujson.write(value).getBytes(StandardCharsets.UTF_8))

  /** A body that is already a JSON document (for example `Contracts.write` output). */
  def rawJson(status: Int, json: String): ApiResponse =
    ApiResponse(status, json.getBytes(StandardCharsets.UTF_8))

  def text(status: Int, text: String, contentType: String): ApiResponse =
    ApiResponse(status, text.getBytes(StandardCharsets.UTF_8), contentType)

  /** The error body of the README error model, plus the request ID. */
  def error(e: ApiError, traceId: String, requestId: String): ApiResponse = {
    val base = json(
      e.status,
      ujson.Obj(
        "error" -> e.code.toString,
        "message" -> e.message,
        "traceId" -> traceId,
        "requestId" -> requestId,
        "retryable" -> e.retryable
      )
    )
    val withRetry = e.retryAfterSeconds.fold(base)(s => base.withHeader("Retry-After", s.toString))
    e.headers.foldLeft(withRetry)((r, h) => r.withHeader(h._1, h._2))
  }
}

/** Request and trace identifiers. A client `X-Request-Id` is kept when it is 1 to 128 of
  * `[A-Za-z0-9._:-]`; otherwise one is generated. The trace ID comes from a valid W3C `traceparent`
  * (its 32-hex trace ID) or a valid `X-Trace-Id`, else it is generated; it is always
  * `trace-<32 hex>`.
  */
object Ids {

  private val random = new SecureRandom()
  private val RequestIdRe = "^[A-Za-z0-9._:-]{1,128}$".r
  private val TraceparentRe = "^[0-9a-f]{2}-([0-9a-f]{32})-[0-9a-f]{16}-[0-9a-f]{2}$".r
  private val TraceIdRe = "^trace-([0-9a-f]{32})$".r

  def hex(bytes: Int): String = {
    val b = new Array[Byte](bytes)
    random.nextBytes(b)
    b.map(x => f"${x & 0xff}%02x").mkString
  }

  def requestId(header: Option[String]): String =
    header.filter(RequestIdRe.matches).getOrElse("req-" + hex(16))

  def traceId(traceparent: Option[String], xTraceId: Option[String]): String =
    traceparent
      .collect { case TraceparentRe(t) if t != "0" * 32 => t }
      .orElse(xTraceId.collect { case TraceIdRe(t) => t })
      .map("trace-" + _)
      .getOrElse("trace-" + hex(16))
}
