package org.scholarchain.services.http

import java.net.InetSocketAddress
import java.util.concurrent.{ArrayBlockingQueue, ThreadFactory, ThreadPoolExecutor, TimeUnit}
import java.util.concurrent.atomic.AtomicInteger

import scala.jdk.CollectionConverters.*
import scala.util.control.NonFatal

import com.sun.net.httpserver.{HttpExchange, HttpHandler, HttpServer}

/** Called once per finished request (metrics and the access log). */
trait RequestObserver {
  def finished(
      method: String,
      routeId: String,
      status: Int,
      millis: Long,
      requestId: String,
      traceId: String,
      principal: Option[String],
      error: Option[String]
  ): Unit
}

/** The JDK built-in HTTP server (`com.sun.net.httpserver`, module `jdk.httpserver`; human decision
  * D1). One context `/` hands every request to `Router`. The executor is a bounded pool (`threads`
  * workers, `threads * 4` waiting exchanges; beyond that the dispatcher thread runs the exchange
  * itself, which stops accepting new connections until it is done: back-pressure, not an unbounded
  * queue). The request body is read up to `maxBodyBytes` (413 beyond). Every response carries
  * `X-Request-Id`, `X-Trace-Id`, `Cache-Control: no-store` and `X-Content-Type-Options: nosniff`.
  * An unexpected exception becomes 500 `INTERNAL_ERROR` with the trace ID and a fixed message; no
  * exception text or stack trace is ever written to a response.
  */
final class HttpHost(
    router: Router,
    observer: RequestObserver,
    host: String,
    port: Int,
    threads: Int,
    maxBodyBytes: Int
) {

  private val pool = new ThreadPoolExecutor(
    threads,
    threads,
    60L,
    TimeUnit.SECONDS,
    new ArrayBlockingQueue[Runnable](threads * 4),
    new ThreadFactory {
      private val n = new AtomicInteger(0)
      def newThread(r: Runnable): Thread = {
        val t = new Thread(r, s"services-http-${n.incrementAndGet()}")
        t.setDaemon(true)
        t
      }
    },
    new ThreadPoolExecutor.CallerRunsPolicy()
  )

  private val server: HttpServer = HttpServer.create(new InetSocketAddress(host, port), 64)

  server.createContext("/", new HttpHandler { def handle(x: HttpExchange): Unit = serve(x) })
  server.setExecutor(pool)

  def start(): HttpHost = { server.start(); this }

  /** The bound port (the ephemeral port when started with 0). */
  def boundPort: Int = server.getAddress.getPort

  def stop(): Unit = {
    server.stop(0)
    pool.shutdownNow()
  }

  private def lowerHeaders(x: HttpExchange): Map[String, Vector[String]] =
    x.getRequestHeaders.asScala.toMap.map((k, v) => k.toLowerCase -> v.asScala.toVector)

  private def serve(x: HttpExchange): Unit = {
    val t0 = System.nanoTime()
    val headers =
      try lowerHeaders(x)
      catch { case NonFatal(_) => Map.empty[String, Vector[String]] }
    val requestId = Ids.requestId(headers.get("x-request-id").flatMap(_.headOption))
    val traceId = Ids.traceId(
      headers.get("traceparent").flatMap(_.headOption),
      headers.get("x-trace-id").flatMap(_.headOption)
    )
    var routeId = "unmatched"
    var principal: Option[String] = None
    val method = Option(x.getRequestMethod).getOrElse("")
    val response: ApiResponse =
      try {
        val raw = x.getRequestURI
        val parsed = for {
          segs <- Paths.segments(Option(raw.getRawPath).getOrElse(""))
          q <- Paths.query(Option(raw.getRawQuery))
        } yield (segs, q)
        val body = x.getRequestBody.readNBytes(maxBodyBytes + 1)
        parsed match {
          case None =>
            ApiResponse.error(
              ApiError(ErrorCode.INVALID_PARAMETER, "the request URI is not valid"),
              traceId,
              requestId
            )
          case Some(_) if body.length > maxBodyBytes =>
            ApiResponse.error(
              ApiError(
                ErrorCode.PAYLOAD_TOO_LARGE,
                s"the request body exceeds $maxBodyBytes bytes"
              ),
              traceId,
              requestId
            )
          case Some((segs, q)) =>
            val req = ApiRequest(method, raw.getRawPath, segs, q, headers, body, requestId, traceId)
            val d = router.dispatch(req)
            routeId = d.routeId
            principal = d.principal.map(_.name)
            d.result match {
              case Right(r) => r
              case Left(e)  => ApiResponse.error(e, traceId, requestId)
            }
        }
      } catch {
        case NonFatal(_) =>
          ApiResponse.error(
            ApiError(ErrorCode.INTERNAL_ERROR, "unexpected internal failure"),
            traceId,
            requestId
          )
      }
    val status = response.status
    try {
      val h = x.getResponseHeaders
      h.set("Content-Type", response.contentType)
      h.set("X-Request-Id", requestId)
      h.set("X-Trace-Id", traceId)
      h.set("Cache-Control", "no-store")
      h.set("X-Content-Type-Options", "nosniff")
      response.headers.foreach((k, v) => h.add(k, v))
      if (method == "HEAD") { x.sendResponseHeaders(status, -1) }
      else {
        x.sendResponseHeaders(
          status,
          if (response.body.isEmpty) -1 else response.body.length.toLong
        )
        if (response.body.nonEmpty) x.getResponseBody.write(response.body)
      }
    } catch { case NonFatal(_) => () }
    finally x.close()
    val errorCode =
      if (status >= 400) scala.util.Try(ujson.read(response.body)("error").str).toOption else None
    try
      observer.finished(
        method,
        routeId,
        status,
        (System.nanoTime() - t0) / 1000000L,
        requestId,
        traceId,
        principal,
        errorCode
      )
    catch { case NonFatal(_) => () }
  }
}
