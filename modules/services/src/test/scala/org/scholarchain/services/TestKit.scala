package org.scholarchain.services

import java.net.URI
import java.net.http.{HttpClient, HttpRequest, HttpResponse}
import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, Paths}
import java.time.{Duration, Instant}
import java.util.concurrent.atomic.{AtomicInteger, AtomicLong}

import scala.collection.mutable
import scala.jdk.CollectionConverters.*

import org.scholarchain.core.config.ScholarChainConfig
import org.scholarchain.rag.llm.{
  LanguageModel,
  LocalLanguageModel,
  ModelError,
  ModelRequest,
  ModelResponse
}
import org.scholarchain.services.app.*
import org.scholarchain.services.auth.*
import org.scholarchain.storage.api.*

/** Test-only helpers: fixture tokens, a manual clock, fault-injecting port wrappers, a capturing
  * log sink, and a running service on an ephemeral localhost port with a real HTTP client.
  */
object TestKit {

  // Test-only fixture tokens (fake values for tests; never used outside this test tree).
  val AliceToken: String = "fixture-token-alice-0000000000000000000000000001"
  val BobToken: String = "fixture-token-bob-00000000000000000000000000000002"
  val ReaderToken: String = "fixture-token-reader-00000000000000000000000003"
  val WrongToken: String = "fixture-token-wrong-000000000000000000000000000009"

  def credentials: Vector[Credential] = Vector(
    Credential.of(Principal("alice", Scope.All), AliceToken).toOption.get,
    Credential.of(Principal("bob", Scope.All), BobToken).toOption.get,
    Credential.of(Principal("reader", Set(Scope.READ, Scope.GRAPH)), ReaderToken).toOption.get
  )

  def tokens: TokenSource = new StaticTokenSource(credentials)

  lazy val config: ScholarChainConfig =
    ServiceComposition.localConfig(Map.empty).fold(e => sys.error(e), identity)

  def settings: ServiceSettings = ServiceSettings.from(config)

  /** A clock that moves only when told to (and by 1 ms per nanoTime call, for deterministic
    * latencies).
    */
  final class ManualClock(start: Instant) extends ServiceClock {
    private val ms = new AtomicLong(start.toEpochMilli)
    private val nanos = new AtomicLong(0L)
    def now(): Instant = Instant.ofEpochMilli(ms.get)
    def nanoTime(): Long = nanos.addAndGet(1000000L)
    def advance(d: Duration): Unit = ms.addAndGet(d.toMillis)
  }

  /** A real-time clock (wall time, `System.nanoTime`). */
  def realClock: ServiceClock = ServiceClock.system

  /** Wall time shifted by an offset the test moves forward; real `nanoTime` (deadlines and timers
    * run in real time while TTLs see the shifted wall time).
    */
  final class ShiftedClock extends ServiceClock {
    private val offsetMs = new AtomicLong(0L)
    def now(): Instant = Instant.now().plusMillis(offsetMs.get)
    def nanoTime(): Long = System.nanoTime()
    def advance(d: Duration): Unit = { offsetMs.addAndGet(d.toMillis); () }
  }

  final class CapturingLog extends LogSink {
    val lines = new java.util.concurrent.ConcurrentLinkedQueue[String]()
    def line(json: String): Unit = lines.add(json)
    def all: Vector[String] = lines.asScala.toVector
  }

  /** A graph port wrapper: optional delay, optional failure, call counter. */
  final class FaultyGraph(underlying: GraphQuery) extends GraphQuery {
    @volatile var delayMs: Long = 0L
    @volatile var failing: Boolean = false
    @volatile var failFirst: Int = 0
    val calls = new AtomicInteger(0)
    def run(q: ParameterizedQuery): Either[StorageError, Vector[Map[String, GraphValue]]] = {
      val n = calls.incrementAndGet()
      if (delayMs > 0) Thread.sleep(delayMs)
      if (failing || n <= failFirst) Left(StorageError.Transient("graph", "injected failure"))
      else underlying.run(q)
    }
  }

  /** A key-value port wrapper that can fail every call, or chosen puts: `failPut` refuses a put
    * before it reaches the store; `ambiguousPut` lets the put land and then reports a transient
    * failure (the write happened, the caller cannot tell); `beforePut` runs first (to stage a
    * competing writer).
    */
  final class FaultyStore(underlying: KeyValueStore) extends KeyValueStore {
    @volatile var failing: Boolean = false
    @volatile var failPut: (String, Item) => Boolean = (_, _) => false
    @volatile var ambiguousPut: (String, Item) => Boolean = (_, _) => false
    @volatile var beforePut: (String, Item) => Unit = (_, _) => ()
    @volatile var failGet: String => Boolean = _ => false
    @volatile var refusal: StorageError = StorageError.Transient("kv", "injected failure")
    val refusedPuts = new AtomicInteger(0)
    private def injected = Left(StorageError.Transient("kv", "injected failure"))
    private def f[A](a: => Either[StorageError, A]) =
      if (failing) injected else a
    def put(t: String, i: Item, c: PutCondition): Either[StorageError, ItemPutOutcome] =
      if (failing) injected
      else {
        beforePut(t, i)
        if (failPut(t, i)) { refusedPuts.incrementAndGet(); Left(refusal) }
        else if (ambiguousPut(t, i)) { underlying.put(t, i, c); injected }
        else underlying.put(t, i, c)
      }
    def get(t: String, k: ItemKey) = if (failGet(t)) injected else f(underlying.get(t, k))
    def batchGet(t: String, k: Vector[ItemKey]) = f(underlying.batchGet(t, k))
    def batchPut(t: String, i: Vector[Item]) = f(underlying.batchPut(t, i))
    def query(
        t: String,
        p: (String, AttributeValue),
        s: Option[String],
        l: Int,
        a: Option[ItemKey]
    ) =
      f(underlying.query(t, p, s, l, a))
  }

  /** Polls `cond` every 20 ms for at most `timeoutMs`; true when it held. */
  def waitFor(timeoutMs: Long)(cond: => Boolean): Boolean = {
    val end = System.nanoTime() + timeoutMs * 1000000L
    var ok = cond
    while (!ok && System.nanoTime() < end) { Thread.sleep(20); ok = cond }
    ok
  }

  /** The local model, counting its calls (a replay must not call it again). */
  final class CountingModel extends LanguageModel {
    private val local = new LocalLanguageModel
    val modelId: String = local.modelId
    val calls = new AtomicInteger(0)
    def complete(r: ModelRequest): Either[ModelError, ModelResponse] = {
      calls.incrementAndGet(); local.complete(r)
    }
  }

  final case class Resp(status: Int, headers: Map[String, Vector[String]], body: String) {
    def json: ujson.Value = ujson.read(body)
    def header(n: String): Option[String] = headers.get(n.toLowerCase).flatMap(_.headOption)
  }

  /** A running service on 127.0.0.1 with an ephemeral port. */
  final class Running(
      val rt: ServiceRuntime,
      val log: CapturingLog,
      withProbePort: Boolean = false
  ) extends AutoCloseable {
    val port: Int = rt.start("127.0.0.1", 0, Option.when(withProbePort)(0))
    private val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()

    def send(
        method: String,
        path: String,
        token: Option[String] = Some(AliceToken),
        body: Option[Array[Byte]] = None,
        headers: Vector[(String, String)] = Vector.empty,
        contentType: Option[String] = Some("application/json")
    ): Resp = {
      val b = HttpRequest
        .newBuilder(URI.create(s"http://127.0.0.1:$port$path"))
        .timeout(Duration.ofSeconds(60))
      token.foreach(t => b.header("Authorization", "Bearer " + t))
      if (body.isDefined) contentType.foreach(ct => b.header("Content-Type", ct))
      headers.foreach((k, v) => b.header(k, v))
      b.method(
        method,
        body.fold(HttpRequest.BodyPublishers.noBody())(HttpRequest.BodyPublishers.ofByteArray)
      )
      val r = client.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
      Resp(
        r.statusCode,
        r.headers.map.asScala.toMap.map((k, v) => k.toLowerCase -> v.asScala.toVector),
        r.body
      )
    }

    def get(
        path: String,
        token: Option[String] = Some(AliceToken),
        headers: Vector[(String, String)] = Vector.empty
    ): Resp =
      send("GET", path, token, None, headers)

    def post(
        path: String,
        json: ujson.Value,
        token: Option[String] = Some(AliceToken),
        headers: Vector[(String, String)] = Vector.empty
    ): Resp =
      send("POST", path, token, Some(ujson.write(json).getBytes(StandardCharsets.UTF_8)), headers)

    def query(question: String, extra: (String, ujson.Value)*): Resp =
      post("/v1/query", ujson.Obj.from(Vector("question" -> ujson.Str(question)) ++ extra))

    /** Polls a job until it is terminal or `timeoutMs` passes. */
    def awaitJob(
        jobId: String,
        token: Option[String] = Some(AliceToken),
        timeoutMs: Long = 30000
    ): ujson.Value = {
      val end = System.nanoTime() + timeoutMs * 1000000L
      var last = get(s"/v1/jobs/$jobId", token)
      while (
        System.nanoTime() < end && last.status == 200 &&
        Set("QUEUED", "RUNNING").contains(last.json("state").str)
      ) {
        Thread.sleep(20)
        last = get(s"/v1/jobs/$jobId", token)
      }
      last.json
    }

    def close(): Unit = rt.stop()
  }

  def start(in: RuntimeInputs, log: CapturingLog, withProbePort: Boolean = false): Running =
    new Running(ServiceComposition.build(in).fold(e => sys.error(e), identity), log, withProbePort)

  /** A running service with the given adjustments (`syncWaitGraceMs`: the R4-1 test seam). */
  def running(
      adjust: ServiceSettings => ServiceSettings = identity,
      clock: ServiceClock = realClock,
      model: LanguageModel = new LocalLanguageModel,
      wrapGraph: GraphQuery => GraphQuery = identity,
      wrapStore: KeyValueStore => KeyValueStore = identity,
      tokenSource: TokenSource = tokens,
      withProbePort: Boolean = false,
      syncWaitGraceMs: Long = 0L,
      runtimeTables: Map[String, String] = ServiceComposition.DefaultRuntimeTables
  ): Running = {
    val log = new CapturingLog
    start(
      RuntimeInputs(
        config,
        adjust(settings),
        tokenSource,
        clock = clock,
        log = log,
        model = model,
        wrapGraph = wrapGraph,
        wrapStore = wrapStore,
        syncWaitGraceMs = syncWaitGraceMs,
        runtimeTables = runtimeTables
      ),
      log,
      withProbePort
    )
  }

  val BryantMetrics: String =
    "How many distinct coauthors does Randal E. Bryant have between 1996 and 2009?"
  val BryantCoauthors: String = "Who are the coauthors of Randal E. Bryant between 1996 and 2009?"
  val Bryant: String = "orcid:0000-0001-5024-6613"

  /** The error-model shape every error response must have. */
  def assertErrorShape(r: Resp, status: Int, code: String): Unit = {
    assertEq(r.status, status, r.body)
    val j = r.json
    assertEq(
      j.obj.keySet.toSet,
      Set("error", "message", "traceId", "requestId", "retryable"),
      r.body
    )
    assertEq(j("error").str, code, r.body)
    assert(j("traceId").str.matches("^trace-[0-9a-f]{32}$"), r.body)
    assertEq(r.header("x-trace-id"), Some(j("traceId").str), r.body)
    assertEq(r.header("x-request-id"), Some(j("requestId").str), r.body)
    assert(
      !r.body.contains("Exception") && !r.body.contains("\tat ") && !r.body.contains(".scala:"),
      r.body
    )
  }

  private def assertEq[A](a: A, b: A, clue: => String): Unit =
    if (a != b) throw new AssertionError(s"$a != $b: $clue")

  /** The repository file of this module (tests run with the module directory as working dir). */
  def moduleFile(relative: String): Path = Paths.get(relative).toAbsolutePath.normalize

  def resource(path: String): String = {
    val in = getClass.getResourceAsStream(path)
    require(in != null, s"missing test resource $path")
    try new String(in.readAllBytes(), StandardCharsets.UTF_8)
    finally in.close()
  }

  /** The example mode of a run. `Write` only when `SERVICES_WRITE_EXAMPLES=1`: the produced JSON is
    * written to `target/contract-examples/` (for review; never into `src/`) and the run then FAILS
    * on purpose (`ExampleMode.verdict`), so a run in write mode can never pass as if the examples
    * had been compared (finding 11).
    */
  enum ExampleMode {
    case Compare, Write
  }

  object ExampleMode {
    def of(env: Map[String, String]): ExampleMode =
      if (env.get("SERVICES_WRITE_EXAMPLES").contains("1")) Write else Compare

    /** The outcome of a run that checked or wrote `n` examples: `Left` (a failure) in write mode.
      */
    def verdict(mode: ExampleMode, n: Int): Either[String, Int] = mode match {
      case Compare => Right(n)
      case Write   =>
        Left(
          s"SERVICES_WRITE_EXAMPLES=1: $n examples written to target/contract-examples/ and NOT " +
            "compared; this run fails by design (unset the variable to compare)"
        )
    }
  }

  lazy val exampleMode: ExampleMode = ExampleMode.of(sys.env)

  /** The canonical example `name`, or `None` after writing `produced` in write mode. */
  def example(name: String, produced: String): Option[String] =
    exampleMode match {
      case ExampleMode.Write =>
        val dir = moduleFile("target/contract-examples")
        Files.createDirectories(dir)
        Files.writeString(dir.resolve(name), produced)
        None
      case ExampleMode.Compare => Some(resource(s"/contract/$name").stripLineEnd)
    }

  /** JSON pretty form with two spaces (the form of the example files). */
  def pretty(json: String): String = ujson.write(ujson.read(json), indent = 2)

  def keysDeep(v: ujson.Value, path: String = "$"): Vector[String] = v match {
    case o: ujson.Obj =>
      o.value.toVector.flatMap((k, x) => Vector(s"$path.$k") ++ keysDeep(x, s"$path.$k"))
    case a: ujson.Arr => a.value.headOption.toVector.flatMap(x => keysDeep(x, s"$path[]"))
    case _            => Vector.empty
  }

}
