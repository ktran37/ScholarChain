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
  * What the JDK 17 server does (read in the JDK 17.0.20 sources, `sun.net.httpserver.ServerImpl`;
  * P10-repair-02 finding 1): its dispatcher thread accepts connections and waits for the first byte
  * without using a thread; then it hands the connection to the executor, and the EXECUTOR thread
  * reads the request line and headers with blocking reads. `maxReqTime` runs from that first byte
  * until the request body has been read completely (immediately after the headers when there is no
  * body); past it the JDK closes the connection, which also frees a thread blocked reading it.
  * `maxRspTime` runs from there until the response is sent. A connection that never sends a byte
  * holds no thread and is closed after the smaller of `idleInterval` and `maxReqTime`. A task the
  * executor refuses makes the JDK close the connection without a response.
  *
  * Two bounded pools, and an optional third listener:
  *   - The front pool (`frontThreads`) is the server's executor. A stalled client (partial headers)
  *     holds one front thread until `maxReqTime`, so the pool is sized to absorb many. A bodyless
  *     `GET` or `HEAD` of `/healthz` or `/readyz` is answered there; nothing else is, and no body
  *     is ever read on a front thread: every other request goes to the work pool.
  *   - The work pool (`threads` workers, `queue` waiting exchanges) reads bodies and runs routes. A
  *     request it cannot take is answered at once with 503 `SERVER_BUSY` and `Retry-After: 1`
  *     (nothing runs on the dispatcher; no caller-runs). An exchange that waited longer than
  *     `queueWaitMs` for a worker is answered 503 `SERVER_BUSY` instead of being run, so a queued
  *     request gets a typed answer with its trace ID before the JDK timer could close it (LOW 7).
  *   - `probePort` (optional): a second listener with its own small executor that serves only
  *     bodyless `GET`/`HEAD` `/healthz` and `/readyz`, on `probeHost` (default: `host`). Stalled
  *     clients on the main port cannot reach its threads, so it is the probe target to use when the
  *     main port is exposed to clients; bind it to an address clients cannot reach.
  *
  * `HEAD` of a probe is answered by the probe's `GET` handler (the router's `headAsGet`) with the
  * same status and headers and no body, on a front thread and on the work pool (a `HEAD` that
  * announces a body), and, for a bodyless `HEAD`, on the probe listener (P10-repair-03, R3-1). On
  * the probe listener a `HEAD` that announces a body is closed without a response, like any probe
  * listener request with a body (`probeOnly`; P10-repair-04, review R4-5).
  *
  * Binding (P10-repair-03, R3-2): the probe listener is bound before the main port, so a probe bind
  * failure leaves nothing bound; a main bind failure after the probe was bound starts and stops the
  * probe listener, because the JDK closes a bound but never started listener's socket only when its
  * selector runs (`ServerSocketChannelImpl` defers the close of a registered channel). Either
  * failure is `HttpHost.BindRefused`, a fixed message without a stack trace.
  *
  * The request body is read up to `maxBodyBytes` (413 beyond). Every response carries
  * `X-Request-Id`, `X-Trace-Id`, `Cache-Control: no-store` and `X-Content-Type-Options: nosniff`.
  * An unexpected exception becomes 500 `INTERNAL_ERROR` with the trace ID and a fixed message; no
  * exception text or stack trace is ever written to a response.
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
    frontThreads: Int = 64,
    queueWaitMs: Long = 10000L,
    probePort: Option[Int] = None,
    probeHost: Option[String] = None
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

  private def bounded(n: Int, prefix: String): ThreadPoolExecutor = {
    val e = new ThreadPoolExecutor(
      n,
      n,
      60L,
      TimeUnit.SECONDS,
      new ArrayBlockingQueue[Runnable](1024),
      factory(prefix),
      new ThreadPoolExecutor.AbortPolicy()
    )
    e.allowCoreThreadTimeOut(true) // idle front threads are not kept
    e
  }

  // front tasks: header parsing (by the JDK), a bodyless probe, or a hand-off; a rejection here
  // makes the JDK close the connection, it never runs the exchange on the dispatcher
  private val front = bounded(frontThreads, "services-http-front")

  private val probeExecutor = probePort.map(_ => bounded(4, "services-http-probe"))

  private def pools(): Unit = {
    front.shutdownNow(); work.shutdownNow(); probeExecutor.foreach(_.shutdownNow()); ()
  }

  // the probe listener first: its bind failure leaves nothing bound (R3-2)
  private val probeServer: Option[HttpServer] = probePort.map { p =>
    val ps =
      try HttpServer.create(new InetSocketAddress(probeHost.getOrElse(host), p), 16)
      catch { case NonFatal(_) => pools(); throw new HttpHost.BindRefused("probe") }
    ps.createContext("/", new HttpHandler { def handle(x: HttpExchange): Unit = probeOnly(x) })
    ps.setExecutor(probeExecutor.get)
    ps
  }

  private val server: HttpServer =
    try HttpServer.create(new InetSocketAddress(host, port), 64)
    catch {
      case NonFatal(_) =>
        // a bound, never started listener keeps its socket until its selector runs: start and
        // stop the probe listener so its port is released too
        probeServer.foreach(ps => scala.util.Try { ps.start(); ps.stop(0) })
        pools()
        throw new HttpHost.BindRefused("main")
    }

  server.createContext("/", new HttpHandler { def handle(x: HttpExchange): Unit = dispatch(x) })
  server.setExecutor(front)

  def start(): HttpHost = { server.start(); probeServer.foreach(_.start()); this }

  /** Work-pool workers busy now and exchanges waiting for one (operations and tests). */
  def workActive: Int = work.getActiveCount
  def workQueued: Int = work.getQueue.size

  /** Front threads busy now (tests). */
  def frontActive: Int = front.getActiveCount

  /** The bound port (the ephemeral port when started with 0). */
  def boundPort: Int = server.getAddress.getPort

  /** The bound probe port, when a probe listener was asked for. */
  def boundProbePort: Option[Int] = probeServer.map(_.getAddress.getPort)

  def stop(graceMs: Long = 0L): Unit = {
    probeServer.foreach(_.stop(0))
    probeExecutor.foreach(_.shutdownNow())
    server.stop(math.max(0L, (graceMs + 999) / 1000).toInt)
    front.shutdownNow()
    work.shutdown()
    if (!work.awaitTermination(math.max(0L, graceMs), TimeUnit.MILLISECONDS)) work.shutdownNow()
    ()
  }

  private def isProbePath(x: HttpExchange): Boolean =
    Option(x.getRequestURI)
      .flatMap(u => Paths.segments(Option(u.getRawPath).getOrElse("")))
      .exists(s => s == Vector("healthz") || s == Vector("readyz"))

  /** No request body: no `Transfer-Encoding`, and `Content-Length` absent or 0. */
  private def bodyless(x: HttpExchange): Boolean = {
    val h = x.getRequestHeaders
    h.getFirst("Transfer-Encoding") == null &&
    Option(h.getFirst("Content-Length")).forall(_.trim == "0")
  }

  /** A probe a front (or probe-listener) thread may answer: bodyless `GET` or `HEAD` of a probe. */
  private def frontProbe(x: HttpExchange): Boolean = {
    val m = Option(x.getRequestMethod).getOrElse("")
    (m == "GET" || m == "HEAD") && isProbePath(x) && bodyless(x)
  }

  /** On a front thread: bodyless probes are answered here (no body is read); everything else goes
    * to the work pool with the time it was handed over.
    */
  private def dispatch(x: HttpExchange): Unit =
    if (frontProbe(x)) serve(x, readBody = false)
    else {
      val handedAt = System.nanoTime()
      try work.execute(() => fromQueue(x, handedAt))
      catch { case _: RejectedExecutionException => busy(x, System.nanoTime()) }
    }

  /** On a work thread: an exchange that waited longer than `queueWaitMs` is answered 503. */
  private def fromQueue(x: HttpExchange, handedAt: Long): Unit = {
    val t0 = System.nanoTime()
    if ((t0 - handedAt) / 1000000L > queueWaitMs) busy(x, t0) else serve(x, readBody = true)
  }

  private def busy(x: HttpExchange, t0: Long): Unit = {
    val (requestId, traceId) = ids(headersOf(x))
    respond(
      x,
      ApiResponse.error(
        ApiError.hinted(ErrorCode.SERVER_BUSY, "the service is busy; retry later"),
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

  /** The probe listener: bodyless probes only. Anything else is 404 `ROUTE_NOT_FOUND`, except a
    * request with a body, whose connection is closed without reading it (no thread waits on it).
    */
  private def probeOnly(x: HttpExchange): Unit =
    if (frontProbe(x)) serve(x, readBody = false)
    else if (!bodyless(x)) x.close() // no response was started: the JDK closes the connection
    else {
      val t0 = System.nanoTime()
      val (requestId, traceId) = ids(headersOf(x))
      respond(
        x,
        ApiResponse.error(
          ApiError(ErrorCode.ROUTE_NOT_FOUND, "the probe listener serves /healthz and /readyz"),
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

  private def serve(x: HttpExchange, readBody: Boolean): Unit = {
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
        val body =
          if (readBody) x.getRequestBody.readNBytes(maxBodyBytes + 1) else Array.emptyByteArray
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

object HttpHost {

  /** A listener could not be bound (address in use, unknown host, no permission). The message is
    * fixed (which listener, no address or exception text) and the exception has no stack trace.
    */
  final class BindRefused(val listener: String)
      extends RuntimeException(s"the $listener listener could not be bound", null, false, false)

  /** The JDK httpserver system properties of the given limits (seconds). The JDK reads them once,
    * when its first server is created in the JVM, so `Main` sets them before starting.
    */
  def jdkLimitProperties(maxRequestSeconds: Int, maxResponseSeconds: Int, idleSeconds: Int) =
    Vector(
      "sun.net.httpserver.maxReqTime" -> maxRequestSeconds.toString,
      "sun.net.httpserver.maxRspTime" -> maxResponseSeconds.toString,
      "sun.net.httpserver.idleInterval" -> idleSeconds.toString
    )
}
