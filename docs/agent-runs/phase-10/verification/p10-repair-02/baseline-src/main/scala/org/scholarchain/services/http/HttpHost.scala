package org.scholarchain.services.http

import java.net.InetSocketAddress
import java.util.concurrent.{
  ArrayBlockingQueue,
  RejectedExecutionException,
  SynchronousQueue,
  ThreadFactory,
  ThreadPoolExecutor,
  TimeUnit
}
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
  * D1). One context `/` hands every request to `Router`.
  *
  * Two bounded pools (finding 5). The server's executor is a small front pool (`probeThreads`): the
  * JDK parses each request's line and headers there, then the handler answers `/healthz` and
  * `/readyz` itself on that thread and hands every other request to the work pool (`threads`
  * workers, `queue` waiting exchanges). A request the work pool cannot take is answered at once
  * with 503 `SERVER_BUSY` and `Retry-After: 1`; nothing ever runs on the dispatcher thread (no
  * caller-runs). Probes therefore never wait behind API requests. The request body is read up to
  * `maxBodyBytes` (413 beyond). Every response carries `X-Request-Id`, `X-Trace-Id`,
  * `Cache-Control: no-store` and `X-Content-Type-Options: nosniff`. An unexpected exception becomes
  * 500 `INTERNAL_ERROR` with the trace ID and a fixed message; no exception text or stack trace is
  * ever written to a response.
  *
  * `stop(graceMs)` stops accepting connections, lets in-flight exchanges finish for up to
  * `graceMs`, then closes what is left (finding 12).
  */
final class HttpHost(
    router: Router,
    observer: RequestObserver,
    host: String,
    port: Int,
    threads: Int,
    maxBodyBytes: Int,
    queue: Int = -1,
    probeThreads: Int = 2
) {

  private def factory(prefix: String): ThreadFactory = new ThreadFactory {
    private val n = new AtomicInteger(0)
    def newThread(r: Runnable): Thread = {
      val t = new Thread(r, s"$prefix-${n.incrementAndGet()}")
      t.setDaemon(true)
      t
    }
  }

  private val workQueue: java.util.concurrent.BlockingQueue[Runnable] = {
    val q = if (queue < 0) threads * 4 else queue
    if (q == 0) new SynchronousQueue[Runnable]() else new ArrayBlockingQueue[Runnable](q)
  }

  private val work = new ThreadPoolExecutor(
    threads,
    threads,
    60L,
    TimeUnit.SECONDS,
    workQueue,
    factory("services-http"),
    new ThreadPoolExecutor.AbortPolicy()
  )

  // front tasks are short (header parsing, a probe, a hand-off); a rejection here makes the JDK
  // close the connection, it never runs the exchange on the dispatcher
  private val front = new ThreadPoolExecutor(
    probeThreads,
    probeThreads,
    60L,
    TimeUnit.SECONDS,
    new ArrayBlockingQueue[Runnable](1024),
    factory("services-http-front"),
    new ThreadPoolExecutor.AbortPolicy()
  )

  private val server: HttpServer = HttpServer.create(new InetSocketAddress(host, port), 64)

  server.createContext("/", new HttpHandler { def handle(x: HttpExchange): Unit = dispatch(x) })
  server.setExecutor(front)

  def start(): HttpHost = { server.start(); this }

  /** Work-pool workers busy now and exchanges waiting for one (operations and tests). */
  def workActive: Int = work.getActiveCount
  def workQueued: Int = work.getQueue.size

  /** The bound port (the ephemeral port when started with 0). */
  def boundPort: Int = server.getAddress.getPort

  def stop(graceMs: Long = 0L): Unit = {
    server.stop(math.max(0L, (graceMs + 999) / 1000).toInt)
    front.shutdownNow()
    work.shutdown()
    if (!work.awaitTermination(math.max(0L, graceMs), TimeUnit.MILLISECONDS)) work.shutdownNow()
    ()
  }

  private def isProbe(x: HttpExchange): Boolean =
    Option(x.getRequestURI)
      .flatMap(u => Paths.segments(Option(u.getRawPath).getOrElse("")))
      .exists(s => s == Vector("healthz") || s == Vector("readyz"))

  /** On a front thread: probes are answered here, everything else goes to the work pool. */
  private def dispatch(x: HttpExchange): Unit =
    if (isProbe(x)) serve(x)
    else
      try work.execute(() => serve(x))
      catch {
        case _: RejectedExecutionException =>
          val t0 = System.nanoTime()
          val (requestId, traceId) = ids(headersOf(x))
          respond(
            x,
            ApiResponse.error(
              ApiError(ErrorCode.SERVER_BUSY, "the service is busy; retry later", Some(1)),
              traceId,
              requestId
            ),
            t0,
            "unmatched",
            None,
            requestId,
            traceId
          )
      }

  private def headersOf(x: HttpExchange): Map[String, Vector[String]] =
    try lowerHeaders(x)
    catch { case NonFatal(_) => Map.empty[String, Vector[String]] }

  private def ids(headers: Map[String, Vector[String]]): (String, String) =
    (
      Ids.requestId(headers.get("x-request-id").flatMap(_.headOption)),
      Ids.traceId(
        headers.get("traceparent").flatMap(_.headOption),
        headers.get("x-trace-id").flatMap(_.headOption)
      )
    )

  private def lowerHeaders(x: HttpExchange): Map[String, Vector[String]] =
    x.getRequestHeaders.asScala.toMap.map((k, v) => k.toLowerCase -> v.asScala.toVector)

  private def serve(x: HttpExchange): Unit = {
    val t0 = System.nanoTime()
    val headers = headersOf(x)
    val (requestId, traceId) = ids(headers)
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
    respond(x, response, t0, routeId, principal, requestId, traceId)
  }

  private def respond(
      x: HttpExchange,
      response: ApiResponse,
      t0: Long,
      routeId: String,
      principal: Option[String],
      requestId: String,
      traceId: String
  ): Unit = {
    val method = Option(x.getRequestMethod).getOrElse("")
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
