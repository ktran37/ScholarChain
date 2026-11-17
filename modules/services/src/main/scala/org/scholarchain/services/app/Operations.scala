package org.scholarchain.services.app

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.LongAdder

import scala.jdk.CollectionConverters.*

import org.scholarchain.services.resilience.{BreakerState, CircuitBreaker}

/** A sink for one structured log line (JSON). The default writes to standard error. A line never
  * holds a header value, a token, a request body, a query string or a configuration value.
  */
trait LogSink {
  def line(json: String): Unit
}

object LogSink {
  val stderr: LogSink = (json: String) => System.err.println(json)
}

/** Request counters for `/metrics`, labelled by route ID and status only (route IDs are fixed
  * names, never raw paths, so no ID or user text becomes a label).
  */
final class RequestMetrics {
  private val counts = new ConcurrentHashMap[(String, Int), LongAdder]()
  private val latency = new ConcurrentHashMap[String, LongAdder]()

  def record(routeId: String, status: Int, millis: Long): Unit = {
    counts.computeIfAbsent((routeId, status), _ => new LongAdder).increment()
    latency.computeIfAbsent(routeId, _ => new LongAdder).add(millis)
  }

  def snapshot: Vector[((String, Int), Long)] =
    counts.asScala.toVector.map((k, v) => k -> v.sum()).sortBy(_._1)

  def latencySnapshot: Vector[(String, Long)] =
    latency.asScala.toVector.map((k, v) => k -> v.sum()).sortBy(_._1)
}

/** One readiness check: a fixed name, whether it passes, and whether readiness requires it. No
  * value, path or secret. A failing check that is not `required` makes readiness `DEGRADED` (still
  * 200), not `NOT_READY` (Phase 11 repair 03, P11-R1-09).
  */
final case class Check(name: String, ok: Boolean, required: Boolean = true)

/** The readiness verdict: `READY` (200, every check passes), `DEGRADED` (200, every required check
  * passes and some optional one does not) or `NOT_READY` (503, a required check fails).
  */
enum Readiness(val status: Int) {
  case READY extends Readiness(200)
  case DEGRADED extends Readiness(200)
  case NOT_READY extends Readiness(503)
}

object Readiness {
  def of(checks: Vector[Check]): Readiness =
    if (!checks.filter(_.required).forall(_.ok)) NOT_READY
    else if (!checks.forall(_.ok)) DEGRADED
    else READY
}

/** Liveness and readiness. Liveness (`/healthz`) only says the process serves HTTP. Readiness
  * (`/readyz`) is ready (200) only when every REQUIRED check passes: the runtime data loaded and
  * verified, the token source available, the worker pool running (and not shutting down), the
  * in-memory store not fuller than `storeReadyFillPercent` (`store-capacity`; the check also runs
  * the store's periodic sweep when one is due, so a store without writes still recovers as items
  * expire; P10-repair-02 finding 2), and no required downstream breaker refusing calls (OPEN, or
  * HALF_OPEN with its one trial in flight; finding 1): `graph` and `key-value` (the job store). A
  * refusing breaker named in `optionalBreakers` (`semantic`, `model`; `QueryRuntime`) is reported
  * with `required: false` and makes readiness `DEGRADED`, still 200 (Phase 11 repair 03, P11-R1-09,
  * human decision "Stay ready"; before, every refusing breaker gave 503). Every check is a cheap
  * in-process check; none calls a paid or external service.
  */
final class Operations(
    checks: () => Vector[Check],
    val metrics: RequestMetrics,
    breakers: Vector[CircuitBreaker],
    runner: WorkflowRunner,
    jobsGauge: () => Map[String, Long],
    gauges: () => Vector[(String, String, Long)] = () => Vector.empty,
    optionalBreakers: Set[String] = Set.empty
) {

  def readiness: Vector[Check] =
    checks() ++ breakers.map(b =>
      Check(s"breaker-${b.name}", !b.refusing, required = !optionalBreakers.contains(b.name))
    )

  def verdict: Readiness = Readiness.of(readiness)

  /** Readiness is 200: every required check passes (`DEGRADED` is ready). */
  def ready: Boolean = verdict != Readiness.NOT_READY

  /** Prometheus text exposition (version 0.0.4). */
  def prometheus: String = {
    val b = new StringBuilder
    def line(s: String): Unit = { b ++= s; b += '\n' }
    line("# HELP scholarchain_http_requests_total HTTP requests by route and status.")
    line("# TYPE scholarchain_http_requests_total counter")
    metrics.snapshot.foreach { case ((route, status), n) =>
      line(s"""scholarchain_http_requests_total{route="$route",status="$status"} $n""")
    }
    line("# HELP scholarchain_http_request_duration_ms_sum Summed request latency by route.")
    line("# TYPE scholarchain_http_request_duration_ms_sum counter")
    metrics.latencySnapshot.foreach((route, ms) =>
      line(s"""scholarchain_http_request_duration_ms_sum{route="$route"} $ms""")
    )
    line("# HELP scholarchain_workflows_running Workflows running now.")
    line("# TYPE scholarchain_workflows_running gauge")
    line(s"scholarchain_workflows_running ${runner.runningCount}")
    line("# HELP scholarchain_workflows_queued Admitted workflows waiting for a worker.")
    line("# TYPE scholarchain_workflows_queued gauge")
    line(s"scholarchain_workflows_queued ${runner.queuedCount}")
    line("# HELP scholarchain_workflow_capacity Workers plus queue capacity.")
    line("# TYPE scholarchain_workflow_capacity gauge")
    line(s"scholarchain_workflow_capacity ${runner.workers + runner.queueCapacity}")
    line("# HELP scholarchain_circuit_open 1 when the downstream breaker is open.")
    line("# TYPE scholarchain_circuit_open gauge")
    breakers.foreach(br =>
      line(s"""scholarchain_circuit_open{dependency="${br.name}"} ${
          if (br.state == BreakerState.OPEN) 1 else 0
        }""")
    )
    line("# HELP scholarchain_circuit_openings_total Times the downstream breaker opened.")
    line("# TYPE scholarchain_circuit_openings_total counter")
    breakers.foreach(br =>
      line(s"""scholarchain_circuit_openings_total{dependency="${br.name}"} ${br.openings}""")
    )
    line(
      "# HELP scholarchain_store_items Items held by the in-memory runtime tables (logical IDs)."
    )
    line("# TYPE scholarchain_store_items gauge")
    jobsGauge().toVector.sorted.foreach((t, n) =>
      line(s"""scholarchain_store_items{table="$t"} $n""")
    )
    gauges().foreach { (name, help, v) =>
      line(s"# HELP $name $help")
      line(s"# TYPE $name gauge")
      line(s"$name $v")
    }
    b.result()
  }
}
