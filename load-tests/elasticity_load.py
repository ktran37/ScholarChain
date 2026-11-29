#!/usr/bin/env python3
"""Experiment G: elasticity of both runtime ECS services (owner: experiment-engineer; rule
experiment-elasticity-load/2; work order P17-RD-WO-01 (/1) and P17-RD-WO-03 (/2: the auth fail-fast), design D3 of the Phase 17 redeploy plan,
section 5 step 14). Run ONLY by scripts/run-experiment.sh. Base: Experiment D (load-tests/query_load.py,
experiments/lib/*), whose API never scaled out.

Phases (wall clock, each started when the previous one ends): baseline --baseline-seconds, burst
--burst-seconds, low --low-seconds, then a collection wait of --collect-after-seconds with service
samples, then one read-only collection over [start - 5 min, end + 5 min] (end = end of the low
phase; D's collector /2 window).

API load (ECS service `services`, ALB target group scholarchain-course-svc), almost all without a
model call, open loop and paced (request STARTS are at least 60/rpm seconds apart over all API
threads, so no 60 s window holds more than rpm + 1 starts): GET /v1/evidence/{evidenceId},
GET /v1/explain/{queryId} and POST /v1/query replays (the original body, resent unchanged, with the
original Idempotency-Key whose answer is already stored). A same-key, same-digest replay is decided
before any workflow permit and returns the stored outcome with `Idempotency-Replayed: true`
(modules/services QueryService.scala:252-255, :262, :292, :711-731; Views.scala:20-22, :36;
storage-api IdempotencyKeys.scala:272; the digest excludes every header, QueryCommand.scala:26-73).
Rates: baseline --api-rpm-baseline (1 thread), burst --api-rpm-burst over --api-threads-burst
threads, low --api-rpm-low (1 thread).

Replay safety rule (rule experiment-replay-guard/1): at most ONE replay is in flight at any time.
A replay counts as confirmed only for a 2xx WITH `Idempotency-Replayed: true`. The first replay
answered any other way stops all replays for the rest of the run (reads take their slots, so the
paced API rate is unchanged). If that answer is a 2xx without the header, a 5xx or no answer
(status 0), a workflow may have run, so it is charged the worst case. That worst case is reserved
in the cost gate from the start of the run, so even that charge cannot take the model spend past
--model-budget-usd. It is counted apart (replaysUnconfirmed, possibleWorkflowsFromReplays) and is
never a query. A 4xx starts no workflow (sc_query experiment-query/2) and is not charged.

Real queries: ONE client, --baseline-queries in the baseline (the first at once, to seed the IDs),
--burst-queries spread evenly over the burst (none after the burst ends). Each POST takes a permit
from the shared QueryBudget (cap SC_EXPERIMENT_MAX_TOTAL_QUERIES) after reserving the worst case
--worst-case-usd-per-query in the cost gate (D's gate; settled at the explain counters by
sc_query experiment-query/2). A query that could pass --model-budget-usd is not sent. Replays and
reads never take a permit and are never counted as queries.

Graph load (ECS service `graph`, target group scholarchain-course-graph; the ALB sends /v1/graph/*
there): GET /v1/graph/nodes/{id} and GET /v1/graph/nodes/{id}/neighbors?limit=N, alternating, over
the known node, the query set's subject IDs and the researcher IDs of the answers
(answer.researchers[].researcherId, as scripts/smoke-test.sh step 4b). Closed loop: each client
sends its next request when the previous one ends, subject to ONE shared pacer of --graph-max-rps
(starts at least 1/rps seconds apart over all graph clients). Burst: --graph-steps
"clients:seconds,..." (2, 4 then 8 clients). Baseline --graph-rpm-baseline (1 client); low phase
one client at most --graph-low-max-rps.

Stop rules (rule experiment-elasticity-stop/1; --stop-rules window=,eval=,min=,max5xx=,max429=,
p95ms=,p95hold=), per service over a sliding `window`-second window of completed requests,
evaluated every `eval` seconds once the window holds at least `min` requests: 5xx (and status 0,
no answer) share above `max5xx`; 429 share above `max429`; p95 latency above `p95ms` continuously
for `p95hold` seconds.
A rule that becomes true in the baseline or the burst ends the burst (the baseline still runs to its
end, then the burst is skipped) and the run goes to the low phase. In the low phase a rule is
recorded only. Each event is journalled with its time (stop-events.jsonl). Every request runs under
a client timeout (--read-timeout-seconds for reads, graph calls and replays; --query-timeout-seconds
for a real POST). Clients above SC_EXPERIMENT_MAX_CLIENTS (API threads + graph clients + the query
client, at the busiest moment) are refused before any request.

Authentication fail-fast (rule experiment-auth-fail-fast/1, P17-RD-WO-03; attempt 1 of
p17-g-elasticity ran 15,017 requests on a stale header file, every one HTTP 401): every request
carries the header file, so when each of the run's first 3 completed requests (any client, any
service) answers 401 or 403, all load stops at once, the burst and the low phase are not run, an
event is journalled (stop-events.jsonl, rule experiment-auth-fail-fast/1) and summary.json
authFailFast says so; the raw output is sealed as for any run and the command exits 5. A 401 or
403 later in the run is only journalled (it never trips this rule).

Raw output (create-only, append-only; experiments/lib/sc_experiment.py RawStore): requests.jsonl
(one line per request: at, endedAt, phase, step, service, route, kind, client, status, latencyMs,
modelCall, modelCallPossible, replayed), queries.jsonl (the real queries, answer text removed, the
IDs taken from it kept), phases.jsonl, stop-events.jsonl, replay-events.jsonl,
service-samples.jsonl (ecs describe-services of both services at every phase boundary and every
--sample-seconds), aws/*.json (the exact CLI output of each collection read), aws-calls.jsonl,
summary.json, counters.json, run-context.json, SHA256SUMS. The API bearer header file is passed to
curl by path (sc_tools.Api) and never read, printed or logged.
"""

import argparse
import collections
import datetime
import json
import os
import sys
import threading
import time
import urllib.parse

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "..", "experiments", "lib"))

from sc_experiment import (Context, ExperimentError, QueryBudget, iso, log,  # noqa: E402
                           main_wrapper, sha256_file, write_counters, NOT_RECORDED)
from sc_tools import Api, Tools, head_sha, tf_output, REPO_ROOT  # noqa: E402
import sc_query  # noqa: E402
import sc_summarize as S  # noqa: E402

VERSION = "experiment-elasticity-load/2"
REPLAY_RULE = "experiment-replay-guard/1"
STOP_RULE = "experiment-elasticity-stop/1"
AUTH_RULE = "experiment-auth-fail-fast/1"
AUTH_FIRST_N = 3      # the run's first N completed requests
AUTH_STATUSES = (401, 403)
AUTH_EXIT = 5
API_LOG_GROUP = "/scholarchain-course/services"
API_TG_NAME = "scholarchain-course-svc"
GRAPH_TG_NAME = "scholarchain-course-graph"
PHASES = ("baseline", "burst", "low")


# ---------------------------------------------------------------------- pacing
class Pacer:
    """Request starts at least `interval` seconds apart over every thread that shares it (the
    pacing ceiling: a window of W seconds holds at most floor(W / interval) + 1 starts). A slot
    missed because a request ran long is not made up later (no catch-up burst)."""

    def __init__(self, interval, clock=time.monotonic):
        if interval <= 0:
            raise ExperimentError("a pacer interval must be positive", 2)
        self.interval = float(interval)
        self.clock = clock
        self._next = None
        self._lock = threading.Lock()

    def reserve(self, deadline):
        """The start time of the next slot, or None when it would be at or after `deadline`."""
        with self._lock:
            now = self.clock()
            slot = now if self._next is None else max(self._next, now)
            if slot >= deadline:
                return None
            self._next = slot + self.interval
            return slot

    def wait(self, deadline, stop_event):
        """Blocks until the next slot; False when the slot is past the deadline or stop_event is set."""
        slot = self.reserve(deadline)
        if slot is None:
            return False
        delay = slot - self.clock()
        if delay > 0 and stop_event.wait(delay):
            return False
        return not stop_event.is_set()


# ---------------------------------------------------------------------- cost gate
class CostGate:
    """D's cost gate (load-tests/query_load.py CostGate) plus a standing reservation of one worst
    case for the one replay that could be unconfirmed (rule experiment-replay-guard/1). Invariant:
    spent + reserved <= budget whenever a reservation is granted, so the settled spend never passes
    the budget while every query settles at or below the worst case it reserved (the explain-counter
    cost of one query is far below 0.11 USD: 16,000 output tokens are 0.008 USD at model-price-table/2)."""

    def __init__(self, budget_usd, worst):
        self.budget, self.worst = float(budget_usd), float(worst)
        self.spent, self.reserved = 0.0, 0.0
        self.replay_reserve_held = False
        self.replay_charged = 0.0
        self.refusals = 0
        self.lock = threading.Lock()

    def hold_replay_reserve(self):
        with self.lock:
            if self.replay_reserve_held or self.spent + self.reserved + self.worst > self.budget + 1e-12:
                return False
            self.reserved += self.worst
            self.replay_reserve_held = True
            return True

    def charge_replay_reserve(self):
        """An unconfirmed replay: the held worst case becomes spend (once)."""
        with self.lock:
            if not self.replay_reserve_held:
                return 0.0
            self.reserved -= self.worst
            self.spent += self.worst
            self.replay_charged += self.worst
            self.replay_reserve_held = False
            return self.worst

    def release_replay_reserve(self):
        with self.lock:
            if self.replay_reserve_held:
                self.reserved -= self.worst
                self.replay_reserve_held = False

    def reserve(self):
        with self.lock:
            if self.spent + self.reserved + self.worst > self.budget + 1e-12:
                self.refusals += 1
                return False
            self.reserved += self.worst
            return True

    def settle(self, usd):
        """As D: the reservation is replaced by the settled cost (never capped, so never under-counted)."""
        with self.lock:
            self.reserved -= self.worst
            self.spent += float(usd)


# ---------------------------------------------------------------------- stop rules
class StopRules:
    """Per-service sliding-window stop rules (rule experiment-elasticity-stop/1)."""

    def __init__(self, window=60.0, min_requests=20, max_5xx=0.05, max_429=0.20, p95_ms=5000.0, p95_hold=120.0):
        self.window, self.min_requests = float(window), int(min_requests)
        self.max_5xx, self.max_429 = float(max_5xx), float(max_429)
        self.p95_ms, self.p95_hold = float(p95_ms), float(p95_hold)
        self.obs = collections.defaultdict(collections.deque)
        self.p95_since = {}
        self.active = set()
        self.lock = threading.Lock()

    def observe(self, service, t_end, status, latency_ms):
        with self.lock:
            self.obs[service].append((t_end, status, latency_ms))

    def evaluate(self, now):
        """Returns the rule transitions at `now`: [{"rule", "service", "state": "triggered"|"cleared", ...}]."""
        out = []
        with self.lock:
            for service in sorted(self.obs):
                q = self.obs[service]
                while q and q[0][0] < now - self.window:
                    q.popleft()
                n = len(q)
                states = {}
                if n >= self.min_requests:
                    f5 = sum(1 for _, s, _ in q if s == 0 or 500 <= s <= 599) / n
                    f4 = sum(1 for _, s, _ in q if s == 429) / n
                    p95 = S.percentile([l for _, _, l in q], 95)
                    states["5xx"] = (f5 > self.max_5xx, {"fraction": f5, "requests": n})
                    states["429"] = (f4 > self.max_429, {"fraction": f4, "requests": n})
                    above = isinstance(p95, (int, float)) and p95 > self.p95_ms
                    if above:
                        self.p95_since.setdefault(service, now)
                    else:
                        self.p95_since.pop(service, None)
                    held = (now - self.p95_since[service]) if service in self.p95_since else 0.0
                    states["p95"] = (above and held >= self.p95_hold, {"p95Ms": p95, "heldSeconds": held, "requests": n})
                else:
                    self.p95_since.pop(service, None)
                    for r in ("5xx", "429", "p95"):
                        states[r] = (False, {"requests": n})
                for rule, (on, detail) in sorted(states.items()):
                    key = (rule, service)
                    if on and key not in self.active:
                        self.active.add(key)
                        out.append(dict(detail, rule=rule, service=service, state="triggered"))
                    elif not on and key in self.active:
                        self.active.discard(key)
                        out.append(dict(detail, rule=rule, service=service, state="cleared"))
        return out


# ---------------------------------------------------------------------- run state
class Run:
    """Shared state of one run: phase, ID pools, journals, counters."""

    def __init__(self, store, stop_rules, clock=time.monotonic):
        self.clock = clock
        self.t0 = clock()
        self.phase = "setup"
        self.step = None
        self.burst_stop = threading.Event()     # set by a stop rule (baseline or burst)
        self.all_stop = threading.Event()       # set to end the run's load at once (errors, wall clock)
        self.stop_rules = stop_rules
        self.lock = threading.Lock()
        self.evidence_ids, self.query_ids, self.node_ids = [], [], []
        self.replayables = []                   # (key, body, queryId) of answered real queries
        self.rot = collections.Counter()
        self.counts = collections.Counter()
        self.requests = store.journal("requests.jsonl")
        self.stop_events = store.journal("stop-events.jsonl")
        self.replay_events = store.journal("replay-events.jsonl")
        self.replay_sem = threading.Semaphore(1)
        self.replay_enabled = True
        self.auth_first = []                    # statuses of the run's first AUTH_FIRST_N completed requests
        self.auth_failed = threading.Event()    # rule experiment-auth-fail-fast/1 tripped

    def add_ids(self, kind, ids):
        pool = {"evidence": self.evidence_ids, "query": self.query_ids, "node": self.node_ids}[kind]
        with self.lock:
            for i in ids:
                if isinstance(i, str) and i and i not in pool:
                    pool.append(i)

    def pick(self, kind):
        pool = {"evidence": self.evidence_ids, "query": self.query_ids, "node": self.node_ids}[kind]
        with self.lock:
            if not pool:
                return None
            self.rot[kind] += 1
            return pool[(self.rot[kind] - 1) % len(pool)]

    def record(self, row):
        try:
            self.requests.append(row)
        except ValueError:  # the journal was closed: a request that ended after the run's end (counted)
            with self.lock:
                self.counts[("lateRequests", row["phase"])] += 1
        self.stop_rules.observe(row["service"], self.clock(), row["status"], row["latencyMs"])
        tripped = False
        with self.lock:
            if len(self.auth_first) < AUTH_FIRST_N:
                self.auth_first.append(row["status"])
                tripped = len(self.auth_first) == AUTH_FIRST_N and all(s in AUTH_STATUSES for s in self.auth_first)
        if tripped:  # rule experiment-auth-fail-fast/1: a wrong or stale header file; stop all load at once
            self.auth_failed.set()
            self.all_stop.set()
            try:
                self.stop_events.append({"at": iso(), "rule": AUTH_RULE, "service": "all", "state": "triggered",
                                         "phase": self.phase, "firstStatuses": list(self.auth_first),
                                         "action": "all load stopped; burst and low phase not run; exit %d" % AUTH_EXIT})
            except ValueError:
                pass
            log("authentication failed: the first %d requests answered %s (rule %s); stopping before the burst; "
                "check SC_API_AUTH_HEADER_FILE (scripts/write-api-auth-header.sh)" % (AUTH_FIRST_N, self.auth_first, AUTH_RULE))


def route_of(method, path):
    p = path.split("?", 1)[0]
    parts = p.strip("/").split("/")
    if method == "POST" and p == "/v1/query":
        return "POST /v1/query"
    if p.startswith("/v1/graph/nodes/"):
        return "GET /v1/graph/nodes/{nodeId}/neighbors" if p.endswith("/neighbors") else "GET /v1/graph/nodes/{nodeId}"
    if p.startswith("/v1/jobs/"):
        return "GET /v1/jobs/{jobId}/result" if p.endswith("/result") else "GET /v1/jobs/{jobId}"
    if p.startswith("/v1/queries/") and p.endswith("/evidence"):
        return "GET /v1/queries/{queryId}/evidence"
    if p.startswith("/v1/evidence/"):
        return "GET /v1/evidence/{evidenceId}"
    if p.startswith("/v1/explain/"):
        return "GET /v1/explain/{queryId}"
    return "%s /%s" % (method, "/".join(parts[:2]))


class LoggedApi:
    """An sc_tools.Api that journals every call (requests.jsonl) and feeds the stop rules.
    `post_kind` names what a POST /v1/query of this client is: "query" (a real query, may run a
    workflow) or "replay"."""

    def __init__(self, api, run, client, post_kind):
        self.api, self.run, self.client, self.post_kind = api, run, client, post_kind
        self.last = None

    def call(self, method, path, body=None, extra_headers=()):
        phase, step = self.run.phase, self.run.step
        at = iso()
        status, payload, ms, headers = self.api.call(method, path, body, extra_headers=extra_headers)
        route = route_of(method, path)
        service = "graph" if path.startswith("/v1/graph/") else "api"
        is_post = route == "POST /v1/query"
        kind = self.post_kind if is_post else route.split(" ", 1)[1]
        replayed = header_true(headers, "Idempotency-Replayed") if is_post else None
        row = {"at": at, "endedAt": iso(), "phase": phase, "step": step, "service": service, "route": route,
               "kind": kind, "client": self.client, "status": status, "latencyMs": ms,
               "modelCall": bool(is_post and self.post_kind == "query"),
               "modelCallPossible": False, "replayed": replayed}
        if is_post and self.post_kind == "replay" and not replay_confirmed(status, headers):
            row["modelCallPossible"] = replay_may_have_run(status, headers)
        self.run.record(row)
        self.last = row
        return status, payload, ms, headers


def header_true(headers, name):
    for line in (headers or "").splitlines():
        k, sep, v = line.partition(":")
        if sep and k.strip().lower() == name.lower():
            return v.strip().lower() == "true"
    return False


def replay_confirmed(status, headers):
    return 200 <= status <= 299 and header_true(headers, "Idempotency-Replayed")


def replay_may_have_run(status, headers):
    """A replay answer that does not show the stored outcome: a 2xx without the header, a 5xx or
    no answer may hide a workflow (charged the worst case); a 4xx refuses before any workflow."""
    if replay_confirmed(status, headers):
        return False
    return not (400 <= status <= 499)


def ids_from_query(rec):
    """(evidence IDs, researcher IDs) of one answered query: the claims' evidenceIds (the route
    smoke-tested by scripts/smoke-test.sh), else the graphEvidence items of the evidence read; the
    answer's researchers[].researcherId."""
    ans = rec.get("answer") if isinstance(rec.get("answer"), dict) else {}
    ev = [e for c in (ans.get("claims") or []) if isinstance(c, dict) for e in (c.get("evidenceIds") or [])]
    if not ev and isinstance(rec.get("evidence"), dict):
        ev = [g.get("evidenceId") for g in (rec["evidence"].get("graphEvidence") or []) if isinstance(g, dict)]
    a2 = ans.get("answer") if isinstance(ans.get("answer"), dict) else {}
    people = [r.get("researcherId") for r in (a2.get("researchers") or []) if isinstance(r, dict)]
    return [e for e in ev if isinstance(e, str) and e], [p for p in people if isinstance(p, str) and p]


def enc(v):
    return urllib.parse.quote(v, safe="")


# ---------------------------------------------------------------------- arguments
def parse_steps(spec):
    out = []
    for part in spec.split(","):
        c, _, s = part.partition(":")
        try:
            c, s = int(c), float(s)
        except ValueError:
            raise ExperimentError("--graph-steps must look like 2:180,4:180,8:240", 2)
        if c < 1 or s <= 0:
            raise ExperimentError("--graph-steps must look like 2:180,4:180,8:240", 2)
        out.append((c, s))
    return out


def parse(argv):
    p = argparse.ArgumentParser()
    a = p.add_argument
    a("--queryset", required=True)
    a("--queryset-sha256", required=True)
    a("--known-node", required=True)
    a("--baseline-seconds", type=float, required=True)
    a("--burst-seconds", type=float, required=True)
    a("--low-seconds", type=float, required=True)
    a("--collect-after-seconds", type=float, required=True)
    a("--collect-reserve-seconds", type=float, default=300.0,
      help="wall-clock seconds kept for the collection reads and the summary")
    a("--baseline-queries", type=int, required=True)
    a("--burst-queries", type=int, required=True)
    a("--api-rpm-baseline", type=float, required=True)
    a("--api-rpm-burst", type=float, required=True)
    a("--api-threads-burst", type=int, required=True)
    a("--api-rpm-low", type=float, required=True)
    a("--graph-rpm-baseline", type=float, required=True)
    a("--graph-steps", required=True)
    a("--graph-max-rps", type=float, required=True)
    a("--graph-low-max-rps", type=float, required=True)
    a("--neighbors-limit", type=int, default=5)
    a("--graph-limit", type=int, required=True)
    a("--vector-limit", type=int, required=True)
    a("--max-path-depth", type=int, required=True)
    a("--worst-case-usd-per-query", type=float, required=True)
    a("--model-budget-usd", type=float, required=True)
    a("--read-timeout-seconds", type=int, default=10)
    a("--query-timeout-seconds", type=int, default=60)
    a("--job-max-seconds", type=int, default=420)
    a("--sample-seconds", type=float, default=60.0)
    a("--stop-rules", required=True,
      help="window=60,eval=1,min=20,max5xx=0.05,max429=0.20,p95ms=5000,p95hold=120 (every key required)")
    a("--read-profile", required=True)
    ns = p.parse_args(argv)
    ns.stop = parse_stop_rules(ns.stop_rules)
    return ns


STOP_KEYS = ("window", "eval", "min", "max5xx", "max429", "p95ms", "p95hold")


def parse_stop_rules(spec):
    out = {}
    for part in spec.split(","):
        k, sep, v = part.partition("=")
        if not sep or k not in STOP_KEYS or k in out:
            raise ExperimentError("--stop-rules must give each of %s once, as key=value" % ",".join(STOP_KEYS), 2)
        try:
            out[k] = float(v)
        except ValueError:
            raise ExperimentError("--stop-rules %s is not a number" % k, 2)
        if out[k] <= 0:
            raise ExperimentError("--stop-rules %s must be positive" % k, 2)
    if set(out) != set(STOP_KEYS):
        raise ExperimentError("--stop-rules must give each of %s once, as key=value" % ",".join(STOP_KEYS), 2)
    out["min"] = int(out["min"])
    return out


def check_bounds(a, ctx, steps):
    """Every refusal that must happen before any request. Concurrent clients: baseline and low
    phase 1 API thread + 1 graph client + the query client; burst the API threads + the largest graph
    step + the query client."""
    busiest = max(3, a.api_threads_burst + max(c for c, _ in steps) + 1)
    if busiest > ctx.max_clients:
        raise ExperimentError("refused: %d concurrent clients (API threads + graph clients + the query client) "
                              "exceed SC_EXPERIMENT_MAX_CLIENTS %d" % (busiest, ctx.max_clients), 2)
    if a.baseline_queries < 1 or a.burst_queries < 0:
        raise ExperimentError("--baseline-queries must be at least 1 (it seeds the IDs)", 2)
    if a.baseline_queries + a.burst_queries > ctx.max_total_queries:
        raise ExperimentError("the planned queries (%d) exceed SC_EXPERIMENT_MAX_TOTAL_QUERIES %d" % (
            a.baseline_queries + a.burst_queries, ctx.max_total_queries), 2)
    if a.model_budget_usd > ctx.cost_bound_usd:
        raise ExperimentError("--model-budget-usd is above costBoundUsd", 2)
    if a.model_budget_usd < 2 * a.worst_case_usd_per_query:
        raise ExperimentError("--model-budget-usd must hold the replay reserve plus one query's worst case", 2)
    if abs(sum(s for _, s in steps) - a.burst_seconds) > 1e-6:
        raise ExperimentError("--graph-steps must add up to --burst-seconds", 2)
    planned = a.baseline_seconds + a.burst_seconds + a.low_seconds + a.collect_after_seconds + a.collect_reserve_seconds
    if planned > ctx.wall_clock_seconds:
        raise ExperimentError("the phases plus the collection reserve (%.0f s) exceed the wall-clock bound %d s" % (
            planned, ctx.wall_clock_seconds), 2)
    for name in ("api_rpm_baseline", "api_rpm_burst", "api_rpm_low", "graph_rpm_baseline", "graph_max_rps",
                 "graph_low_max_rps"):
        if getattr(a, name) <= 0:
            raise ExperimentError("--%s must be positive" % name.replace("_", "-"), 2)
    if a.api_threads_burst < 1:
        raise ExperimentError("--api-threads-burst must be at least 1", 2)
    return busiest


# ---------------------------------------------------------------------- load clients
def api_worker(run, api, pacer, deadline, stop, gate, replay_stats, name):
    """Paced API reads and replays until the deadline or the stop event."""
    rot = 0
    while pacer.wait(deadline, stop) and not run.all_stop.is_set():
        rot += 1
        kind = ("evidence", "explain", "replay")[rot % 3]
        if kind == "replay":
            sent = False
            # at most ONE replay in flight (rule experiment-replay-guard/1): a busy permit makes this slot a read
            if run.replay_enabled and run.replayables and run.replay_sem.acquire(blocking=False):
                try:
                    if run.replay_enabled:  # re-checked under the permit: the guard may have just stopped replays
                        do_replay(run, api, gate, replay_stats, name)
                        sent = True
                finally:
                    run.replay_sem.release()
            if sent:
                continue
            kind = "evidence" if (rot // 3) % 2 else "explain"
        ident = run.pick("evidence" if kind == "evidence" else "query")
        if ident is None:
            ident = run.pick("query" if kind == "evidence" else "evidence")
            kind = "explain" if kind == "evidence" else "evidence"
        if ident is None:
            with run.lock:
                run.counts[("skippedNoIds", run.phase)] += 1
            continue
        path = ("/v1/evidence/%s" if kind == "evidence" else "/v1/explain/%s") % enc(ident)
        api.call("GET", path)


def do_replay(run, api, gate, replay_stats, name):
    with run.lock:
        run.rot["replay"] += 1
        key, body, qid = run.replayables[(run.rot["replay"] - 1) % len(run.replayables)]
    status, payload, ms, headers = api.call("POST", "/v1/query", body, extra_headers=("Idempotency-Key: %s" % key,))
    with run.lock:
        replay_stats["sent"] += 1
    if replay_confirmed(status, headers):
        got = None
        try:
            got = (json.loads(payload.decode("utf-8")) or {}).get("queryId")
        except (ValueError, AttributeError):
            got = None
        with run.lock:
            replay_stats["confirmed"] += 1
            if got != qid:
                replay_stats["queryIdMismatch"] += 1
        return
    may_have_run = replay_may_have_run(status, headers)
    charged = gate.charge_replay_reserve() if may_have_run else 0.0
    run.replay_enabled = False
    with run.lock:
        replay_stats["unconfirmed"] += 1
        if may_have_run:
            replay_stats["possibleWorkflows"] += 1
    ev = {"at": iso(), "rule": REPLAY_RULE, "client": name, "status": status, "phase": run.phase,
          "replayedHeader": header_true(headers, "Idempotency-Replayed"), "workflowMayHaveRun": may_have_run,
          "chargedUsd": charged, "action": "replays stopped for the rest of the run"}
    run.replay_events.append(ev)
    log("replay guard: status %s without a confirmed replay; replays stopped" % status)


def graph_worker(run, api, pacer, deadline, stop, limit, name):
    n = 0
    while pacer.wait(deadline, stop) and not run.all_stop.is_set():
        node = run.pick("node")
        if node is None:
            continue
        n += 1
        if n % 2:
            api.call("GET", "/v1/graph/nodes/%s" % enc(node))
        else:
            api.call("GET", "/v1/graph/nodes/%s/neighbors?limit=%d" % (enc(node), limit))


def run_phase_threads(specs):
    ts = [threading.Thread(target=f, args=args, daemon=True) for f, args in specs]
    for t in ts:
        t.start()
    return ts


# ---------------------------------------------------------------------- AWS reads
def service_sample(tools, tf, journal, note):
    rc, sv = tools.aws_read("ecs", "describe-services", ["--cluster", tf["ecs_cluster_name"], "--services",
                                                          tf["ecs_service_name"], tf["graph_service_name"]])
    by = {}
    if rc == 0 and isinstance(sv, dict):
        for svc in sv.get("services") or []:
            if isinstance(svc, dict):
                by[svc.get("serviceName")] = svc
    s = {"at": iso(), "note": note, "readError": rc != 0}
    for role, name in (("api", tf["ecs_service_name"]), ("graph", tf["graph_service_name"])):
        svc = by.get(name, {})
        s[role] = {"service": name, "desired": svc.get("desiredCount", NOT_RECORDED),
                   "running": svc.get("runningCount", NOT_RECORDED), "pending": svc.get("pendingCount", NOT_RECORDED)}
    journal.append(s)
    return s


def shift(ts, minutes):
    t = datetime.datetime.strptime(ts[:19], "%Y-%m-%dT%H:%M:%S") + datetime.timedelta(minutes=minutes)
    return t.strftime("%Y-%m-%dT%H:%M:%SZ")


def metric_queries(tf):
    """GetMetricData queries (60 s). ECS by exact dimensions (MetricStat, both services). ALB per
    target group by SEARCH over {LoadBalancer,TargetGroup}, because the API target group's ARN
    suffix is not a Terraform output of envs/course (only graph_target_group_arn_suffix is,
    outputs.tf:33). Every series of a SEARCH carries the query's own Id, and its default label holds
    the dimension values, for example "AWS/ApplicationELB app/scholarchain-course-alb/3058bfd407753f86
    RequestCount" (Experiment D raw-run-01 aws/cloudwatch-metrics.json), so with the TargetGroup
    dimension the label names the target group (targetgroup/scholarchain-course-svc/... or
    targetgroup/scholarchain-course-graph/...) and the summary splits the series by it."""
    cl = tf["ecs_cluster_name"]
    out = []
    for role, svc in (("api", tf["ecs_service_name"]), ("graph", tf["graph_service_name"])):
        for mid, metric, stat in (("cpuavg", "CPUUtilization", "Average"), ("cpumax", "CPUUtilization", "Maximum"),
                                  ("memavg", "MemoryUtilization", "Average"), ("tasks", "LiveTaskCount", "Maximum")):
            out.append({"Id": "%s%sx" % (role, mid), "Label": "%s %s %s" % (svc, metric, stat), "MetricStat": {
                "Metric": {"Namespace": "AWS/ECS", "MetricName": metric,
                           "Dimensions": [{"Name": "ClusterName", "Value": cl}, {"Name": "ServiceName", "Value": svc}]},
                "Period": 60, "Stat": stat}})
    for mid, metric, stat in (("albrpt", "RequestCountPerTarget", "Sum"), ("albreq", "RequestCount", "Sum"),
                              ("albp50", "TargetResponseTime", "p50"), ("albp95", "TargetResponseTime", "p95"),
                              ("albp99", "TargetResponseTime", "p99"), ("alb5xx", "HTTPCode_Target_5XX_Count", "Sum"),
                              ("alb4xx", "HTTPCode_Target_4XX_Count", "Sum"), ("albhealthy", "HealthyHostCount", "Maximum")):
        out.append({"Id": "%sx" % mid,
                    "Expression": "SEARCH('{AWS/ApplicationELB,LoadBalancer,TargetGroup} MetricName=\"%s\" scholarchain', '%s', 60)"
                                  % (metric, stat), "Period": 60})
    out.append({"Id": "elb5xxx", "Expression": "SEARCH('{AWS/ApplicationELB,LoadBalancer} MetricName=\"HTTPCode_ELB_5XX_Count\" scholarchain', 'Sum', 60)", "Period": 60})
    out.append({"Id": "npcpux", "Expression": "SEARCH('{AWS/Neptune,DBClusterIdentifier} MetricName=\"CPUUtilization\"', 'Maximum', 60)", "Period": 60})
    return out


def tg_role(label, graph_suffix):
    lab = str(label or "")
    if isinstance(graph_suffix, str) and graph_suffix and graph_suffix in lab:
        return "graph"
    if "/%s/" % GRAPH_TG_NAME in lab or lab.endswith(GRAPH_TG_NAME):
        return "graph"
    if "/%s/" % API_TG_NAME in lab or lab.endswith(API_TG_NAME):
        return "api"
    return "unclassified"


def split_metrics(doc, queries, graph_suffix):
    """{query id: {"api"|"graph"|"all"|"unclassified": {"series": [{label, points, max, count,
    statusCode}], "max"}}} from the raw response. Series are kept apart (a SEARCH can return a stale
    load balancer's empty series next to the live one); a role's max is the max over its series."""
    known = {q["Id"] for q in queries}
    out = {}
    for r in (doc or {}).get("MetricDataResults", []) or []:
        qid = r.get("Id", "")
        if qid not in known:
            role = "unclassified"
        elif qid.startswith("alb"):
            role = tg_role(r.get("Label"), graph_suffix)
        elif qid.startswith("api"):
            role = "api"
        elif qid.startswith("graph"):
            role = "graph"
        else:
            role = "all"
        pts = sorted([t, v] for t, v in zip(r.get("Timestamps") or [], r.get("Values") or []))
        vals = [v for _, v in pts if isinstance(v, (int, float))]
        slot = out.setdefault(qid, {}).setdefault(role, {"series": []})
        slot["series"].append({"label": r.get("Label"), "statusCode": r.get("StatusCode"), "points": pts,
                               "count": len(vals), "max": max(vals) if vals else NOT_RECORDED})
    for qid in out:
        for slot in out[qid].values():
            ms = [s["max"] for s in slot["series"] if isinstance(s["max"], (int, float))]
            slot["max"] = max(ms) if ms else NOT_RECORDED
    return out


def collect(tools, start, end, tf, baselines, workflows, seconds_left):
    s0, s1 = shift(start, -5), shift(end, 5)
    cl = tf["ecs_cluster_name"]
    out = {"window": {"start": s0, "end": s1}, "readsSkippedForWallClock": []}
    queries = metric_queries(tf)

    def room(name):
        if seconds_left() < 130:
            out["readsSkippedForWallClock"].append(name)
            return False
        return True

    if room("cloudwatch get-metric-data"):
        rc, doc = tools.aws_read("cloudwatch", "get-metric-data", [
            "--metric-data-queries", json.dumps(queries), "--start-time", s0, "--end-time", s1,
            "--scan-by", "TimestampAscending"], raw_rel="aws/cloudwatch-metrics.json")
        out["metrics"] = split_metrics(doc, queries, tf.get("graph_target_group_arn_suffix")) if rc == 0 else NOT_RECORDED
    for role, svc in (("api", tf["ecs_service_name"]), ("graph", tf["graph_service_name"])):
        if not room("%s scaling activities" % role):
            out["%sScaling" % role] = NOT_RECORDED
            continue
        rc, acts = tools.aws_read("application-autoscaling", "describe-scaling-activities",
                                  ["--service-namespace", "ecs", "--resource-id", "service/%s/%s" % (cl, svc)],
                                  raw_rel="aws/%s-scaling-activities.json" % role)
        b = baselines.get(role) or {}
        out["%sScaling" % role] = (S.scaling_events(acts or {}, baseline_desired=b.get("desired", NOT_RECORDED),
                                                    window=(s0, s1),
                                                    not_before=b.get("at") if isinstance(b.get("desired"), int) else None)
                                   if rc == 0 else NOT_RECORDED)

    def ms(ts):
        return str(int(datetime.datetime.strptime(ts[:19], "%Y-%m-%dT%H:%M:%S").replace(
            tzinfo=datetime.timezone.utc).timestamp() * 1000))

    if room("model_call log lines"):
        rc, doc = tools.aws_read("logs", "filter-log-events", ["--log-group-name", API_LOG_GROUP, "--start-time", ms(s0),
                                                               "--end-time", ms(s1), "--filter-pattern", '"model_call"'],
                                 raw_rel="aws/api-log-model_call.json")
        events = (doc or {}).get("events", []) if rc == 0 else None
        out["modelCallCosts"] = S.model_call_costs(events, workflows=workflows) if events is not None else NOT_RECORDED
    else:
        out["modelCallCosts"] = NOT_RECORDED
    return out


# ---------------------------------------------------------------------- summary
def read_rows(store, rel):
    with open(store.path(rel), "r", encoding="utf-8") as f:
        return [json.loads(x) for x in f if x.strip()]


def group_stats(rows, seconds):
    lat = [r.get("latencyMs") for r in rows]
    statuses = collections.Counter(str(r.get("status")) for r in rows)
    kinds = collections.Counter(str(r.get("kind")) for r in rows)
    return {"requests": len(rows),
            "ratePerMinute": (len(rows) * 60.0 / seconds) if seconds and seconds > 0 else NOT_RECORDED,
            "latencyMs": S.latency_stats(lat), "statusCounts": dict(sorted(statuses.items())),
            "kinds": dict(sorted(kinds.items())),
            "fraction5xxOrNoAnswer": (sum(1 for r in rows if r.get("status") == 0 or 500 <= (r.get("status") or 0) <= 599)
                                      / len(rows)) if rows else NOT_RECORDED,
            "fraction429": (sum(1 for r in rows if r.get("status") == 429) / len(rows)) if rows else NOT_RECORDED}


def sample_transitions(samples, role):
    out, prev = [], None
    for s in samples:
        v = (s.get(role) or {}).get("desired")
        r = (s.get(role) or {}).get("running")
        if isinstance(v, int) and (prev is None or (v, r) != prev):
            out.append({"at": s.get("at"), "note": s.get("note"), "desired": v, "running": r})
            prev = (v, r)
    return out


def scaling_summary(coll, role):
    sc = coll.get("%sScaling" % role) if isinstance(coll, dict) else None
    if not isinstance(sc, dict):
        return NOT_RECORDED
    return {"scaleOut": sc.get("scaleOut"), "scaleIn": sc.get("scaleIn"), "kindNotRecorded": sc.get("kindNotRecorded"),
            "events": [{"kind": e.get("kind"), "startTimeUtc": e.get("startTimeUtc"), "from": e.get("from"),
                        "to": e.get("to"), "statusCode": e.get("statusCode")} for e in sc.get("events", [])],
            "rule": sc.get("rule"), "excludedOutsideWindow": sc.get("excludedOutsideWindow"),
            "preBaselineExcluded": sc.get("preBaselineExcluded")}


# ---------------------------------------------------------------------- main
def spawn(threads, target, *args):
    t = threading.Thread(target=target, args=args, daemon=True)
    t.start()
    threads.append(t)
    return t


def main():
    ctx = Context()
    a = parse(sys.argv[1:])
    steps = parse_steps(a.graph_steps)
    busiest = check_bounds(a, ctx, steps)
    qpath = os.path.join(REPO_ROOT, a.queryset)
    if sha256_file(qpath) != a.queryset_sha256:
        raise ExperimentError("the query set differs from the frozen sha256 in the manifest", 3)
    with open(qpath, "r", encoding="utf-8") as f:
        qs = json.load(f)
    questions = qs["queries"]
    if len(questions) < a.baseline_queries + a.burst_queries:
        raise ExperimentError("the query set has fewer questions than planned queries", 2)
    # Terraform outputs one name at a time (sc_tools.tf_output; local state, no AWS call)
    tf = {n: tf_output(n) for n in ("cloudfront_url", "ecs_cluster_name", "ecs_service_name", "graph_service_name")}
    try:
        tf["graph_target_group_arn_suffix"] = tf_output("graph_target_group_arn_suffix")
    except ExperimentError:
        tf["graph_target_group_arn_suffix"] = NOT_RECORDED
    header_file = os.environ.get("SC_API_AUTH_HEADER_FILE", "")  # a path; the file is never read here
    read_api = Api(tf["cloudfront_url"], header_file, max_seconds=a.read_timeout_seconds)
    query_api = Api(tf["cloudfront_url"], header_file, max_seconds=a.query_timeout_seconds)
    run_nonce = datetime.datetime.now(datetime.timezone.utc).strftime("%Y%m%dT%H%M%SZ")
    ctx.record_start(sys.argv, {
        "version": VERSION, "replayRule": REPLAY_RULE, "stopRule": STOP_RULE, "queryRule": sc_query.QUERY_VERSION,
        "authRule": AUTH_RULE, "scalingRule": S.SCALING_RULE, "headSha": head_sha(),
        "querySet": {"path": a.queryset, "sha256": a.queryset_sha256, "rule": qs.get("rule")},
        "busiestConcurrentClients": busiest, "runNonce": run_nonce, "stopRules": a.stop,
        "terraformOutputsRead": sorted(tf), "graphSteps": [{"clients": c, "seconds": s} for c, s in steps]})
    store = ctx.store
    tools = Tools(store, ctx.region, read_profile=a.read_profile)
    budget = QueryBudget(ctx.max_total_queries)
    gate = CostGate(a.model_budget_usd, a.worst_case_usd_per_query)
    gate.hold_replay_reserve()
    st = a.stop
    rules = StopRules(st["window"], st["min"], st["max5xx"], st["max429"], st["p95ms"], st["p95hold"])
    run = Run(store, rules)
    run.add_ids("node", [a.known_node] + [q.get("subjectId") for q in questions])
    phases = store.journal("phases.jsonl")
    samples = store.journal("service-samples.jsonl")
    queries_raw = store.journal("queries.jsonl")
    sample_rows = []
    sample_lock = threading.Lock()
    replay_stats = collections.Counter()
    retrieval = {"graphLimit": a.graph_limit, "vectorLimit": a.vector_limit, "maxPathDepth": a.max_path_depth}
    phase_times = {}
    stopped = {"queries": None}
    burst_started = threading.Event()
    burst_over = threading.Event()
    done = threading.Event()
    never = threading.Event()
    load_threads, helper_threads = [], []

    def sample(note):
        try:
            s = service_sample(tools, tf, samples, note)
        except (ExperimentError, ValueError) as e:  # a refused read, or the journal already closed
            s = {"at": iso(), "note": note, "error": str(e)}
        with sample_lock:
            sample_rows.append(s)
        return s

    def send_query(n, q):
        if not gate.reserve():
            stopped["queries"] = stopped["queries"] or "model budget"
            return False
        if not budget.acquire():
            gate.settle(0.0)
            stopped["queries"] = stopped["queries"] or "query cap"
            return False
        phase = run.phase
        key = "p17g-%s-%04d" % (run_nonce, n)
        session = "p17g-%s" % run_nonce
        rec = sc_query.run_query(LoggedApi(query_api, run, "query", "query"), q, retrieval, session, key,
                                 job_max_seconds=a.job_max_seconds)
        usd, basis = sc_query.model_cost_usd(rec, a.worst_case_usd_per_query)
        gate.settle(usd)
        ev, people = ids_from_query(rec)
        answered = bool(rec.get("queryId")) and (rec.get("postStatus") == 200 or (
            rec.get("jobState") == "SUCCEEDED" and rec.get("resultStatus") == 200))
        if rec.get("queryId"):
            run.add_ids("query", [rec["queryId"]])
        run.add_ids("evidence", ev)
        run.add_ids("node", people)
        if answered:
            # the replay body is rebuilt by the same function from the same values: the same JSON as the original
            body = sc_query.body(q["question"], q.get("yearFrom"), q.get("yearTo"), retrieval, session)
            with run.lock:
                run.replayables.append((key, body, rec["queryId"]))
        rec.update({"seq": n, "phase": phase, "idempotencyKey": key, "modelCostUsd": usd, "modelCostBasis": basis,
                    "stageLatencyMs": sc_query.stage_latencies(rec), "evidenceIdsTaken": ev,
                    "researcherIdsTaken": people, "replayable": answered})
        rec.pop("answer", None)
        rec.pop("evidence", None)
        try:
            queries_raw.append(rec)
        except ValueError:
            with run.lock:
                run.counts[("lateQueries", phase)] += 1
        return True

    def query_client():
        n = 0
        try:
            for _ in range(a.baseline_queries):
                if run.all_stop.is_set() or run.phase != "baseline":
                    break
                n += 1
                if not send_query(n, questions[(n - 1) % len(questions)]):
                    return
            while not burst_started.wait(0.2):
                if done.is_set() or run.all_stop.is_set():
                    return
            if burst_over.is_set() or a.burst_queries == 0:
                return
            t_burst, dur = phase_times["burst"]["t"], phase_times["burst"]["planned"]
            spacing = dur / a.burst_queries
            for i in range(a.burst_queries):
                delay = t_burst + i * spacing - time.monotonic()
                if delay > 0 and burst_over.wait(delay):
                    break
                if burst_over.is_set() or run.all_stop.is_set() or ctx.seconds_left(a.collect_reserve_seconds) <= 0:
                    break
                n += 1
                if not send_query(n, questions[(n - 1) % len(questions)]):
                    return
        finally:
            stopped["queries"] = stopped["queries"] or "planned queries sent, or the burst ended"

    def monitor():
        while not done.is_set():
            for ev in rules.evaluate(time.monotonic()):
                ev.update({"at": iso(), "phase": run.phase, "step": run.step, "ruleVersion": STOP_RULE})
                if ev["state"] == "triggered" and run.phase in ("baseline", "burst") and not burst_over.is_set():
                    ev["action"] = ("burst ended early; the run goes to the low phase" if run.phase == "burst"
                                    else "burst skipped after the baseline; the run goes to the low phase")
                    run.burst_stop.set()
                    burst_over.set()
                elif ev["state"] == "triggered":
                    ev["action"] = "recorded only (%s phase)" % run.phase
                else:
                    ev["action"] = "cleared"
                try:
                    run.stop_events.append(ev)
                except ValueError:
                    pass
                log("stop rule %s %s (%s): %s" % (ev["rule"], ev["state"], ev["service"], ev["action"]))
            done.wait(st["eval"])

    def sampler():
        while not done.wait(a.sample_seconds):
            sample("every %g s" % a.sample_seconds)

    def start_phase(name, planned):
        run.phase, run.step = name, None
        t = time.monotonic()
        phase_times[name] = {"t": t, "planned": planned, "startedAt": iso()}
        phases.append({"at": iso(), "phase": name, "event": "start", "plannedSeconds": planned})
        sample("%s start" % name)
        log("phase %s (%g s planned)" % (name, planned))
        return t

    def end_phase(name, reason):
        t = time.monotonic()
        phase_times[name].update({"endedAt": iso(), "seconds": t - phase_times[name]["t"], "endReason": reason})
        phases.append({"at": iso(), "phase": name, "event": "end", "reason": reason,
                       "seconds": round(t - phase_times[name]["t"], 3)})

    def wait_until(deadline, event):
        """Waits to the deadline; True when `event` or the run's all_stop ended the wait early."""
        while True:
            left = deadline - time.monotonic()
            if left <= 0:
                return False
            if event.wait(min(left, 0.5)) or run.all_stop.is_set():
                return True

    def join(ts, seconds):
        end = time.monotonic() + seconds
        for th in ts:
            th.join(timeout=max(0.0, end - time.monotonic()))

    def one_client_phase(name, api_rpm, graph_interval):
        """Baseline or low phase: one paced API thread and one paced graph client."""
        planned = a.baseline_seconds if name == "baseline" else max(
            0.0, min(a.low_seconds, ctx.seconds_left(a.collect_reserve_seconds + a.collect_after_seconds)))
        t = start_phase(name, planned)
        dl = t + planned
        ts = [spawn(load_threads, api_worker, run, LoggedApi(read_api, run, "api-0", "replay"), Pacer(60.0 / api_rpm),
                    dl, never, gate, replay_stats, "api-0"),
              spawn(load_threads, graph_worker, run, LoggedApi(read_api, run, "graph-0", "replay"), Pacer(graph_interval),
                    dl, never, a.neighbors_limit, "graph-0")]
        return t, dl, ts, planned

    started_at = ctx.started_at
    end_iso = None
    try:
        spawn(helper_threads, monitor)
        spawn(helper_threads, sampler)
        # ---- baseline: one API thread, one graph client, the first real query at once
        t, dl, ts, _ = one_client_phase("baseline", a.api_rpm_baseline, 60.0 / a.graph_rpm_baseline)
        qt = spawn(load_threads, query_client)
        wait_until(dl, never)
        join(ts, a.read_timeout_seconds + 15)
        end_phase("baseline", "authentication failed" if run.auth_failed.is_set() else "planned duration")
        if run.auth_failed.is_set():  # rule experiment-auth-fail-fast/1: no burst, no low phase; sealed below
            raise ExperimentError("authentication failed: the first %d requests of the run answered 401 or 403 (rule %s); "
                                  "stopped before the burst; check SC_API_AUTH_HEADER_FILE "
                                  "(scripts/write-api-auth-header.sh)" % (AUTH_FIRST_N, AUTH_RULE), AUTH_EXIT)
        # ---- burst
        skip = run.burst_stop.is_set() or run.all_stop.is_set()
        if skip:
            burst_over.set()  # before burst_started, so the query client sends nothing in a skipped burst
        t = start_phase("burst", 0.0 if skip else a.burst_seconds)
        burst_started.set()
        if skip:
            end_phase("burst", "skipped: a stop rule triggered in the baseline")
        else:
            dl = t + a.burst_seconds
            api_pacer = Pacer(60.0 / a.api_rpm_burst)
            api_ts = [spawn(load_threads, api_worker, run, LoggedApi(read_api, run, "api-%d" % i, "replay"), api_pacer,
                            dl, run.burst_stop, gate, replay_stats, "api-%d" % i) for i in range(a.api_threads_burst)]
            graph_pacer = Pacer(1.0 / a.graph_max_rps)  # ONE pacer for every graph client: the overall ceiling
            step_start = t
            for clients, secs in steps:
                if run.burst_stop.is_set() or run.all_stop.is_set():
                    break
                run.step = clients
                phases.append({"at": iso(), "phase": "burst", "event": "graph step", "clients": clients,
                               "plannedSeconds": secs})
                sdl = min(step_start + secs, dl)
                gts = [spawn(load_threads, graph_worker, run, LoggedApi(read_api, run, "graph-%d" % c, "replay"),
                             graph_pacer, sdl, run.burst_stop, a.neighbors_limit, "graph-%d" % c) for c in range(clients)]
                wait_until(sdl, run.burst_stop)
                join(gts, a.read_timeout_seconds + 15)
                step_start = sdl
            wait_until(dl, run.burst_stop)
            burst_over.set()
            join(api_ts, a.read_timeout_seconds + 15)
            end_phase("burst", "stop rule" if run.burst_stop.is_set() else "planned duration")
        run.step = None
        # ---- low: target tracking does not scale in without data points, so a small rate continues
        t, dl, ts, low_planned = one_client_phase("low", a.api_rpm_low, 1.0 / a.graph_low_max_rps)
        wait_until(dl, never)
        join(ts, a.read_timeout_seconds + 15)
        end_phase("low", "planned duration" if low_planned >= a.low_seconds else "shortened to the wall-clock bound")
        qt.join(timeout=max(0.0, ctx.seconds_left(a.collect_reserve_seconds + a.collect_after_seconds)))
        end_iso = iso()
        # ---- collection wait (the service samples continue every --sample-seconds)
        run.phase = "collection"
        wait_s = max(0.0, min(a.collect_after_seconds, ctx.seconds_left(a.collect_reserve_seconds)))
        phases.append({"at": iso(), "phase": "collection", "event": "start", "plannedSeconds": wait_s})
        sample("collection start")
        wait_until(time.monotonic() + wait_s, never)
    finally:
        run.all_stop.set()
        burst_over.set()
        join(load_threads, max(0.0, min(a.read_timeout_seconds + 15, ctx.seconds_left(60))))
        done.set()
        join(helper_threads, max(0.0, min(125.0, ctx.seconds_left(150))))
        end_iso = end_iso or iso()
        final = sample("after the collection wait") if ctx.seconds_left(0) > 130 else {}
        gate.release_replay_reserve()
        for j in (run.requests, run.stop_events, run.replay_events, phases, queries_raw):
            j.close()
        with sample_lock:
            rows_s = list(sample_rows)
        qrows = read_rows(store, "queries.jsonl")
        workflows = sum(1 for r in qrows if r.get("postStatus") in (200, 202))
        baselines = {}
        for role in ("api", "graph"):
            first = next((s for s in rows_s if isinstance((s.get(role) or {}).get("desired"), int)), None)
            baselines[role] = {"desired": (first or {}).get(role, {}).get("desired", NOT_RECORDED),
                               "at": (first or {}).get("at")}
        try:
            collected = collect(tools, started_at, end_iso, tf, baselines, workflows, lambda: ctx.seconds_left(0))
        except ExperimentError as e:
            collected = {"collectorError": str(e)}
        samples.close()
        reqs = read_rows(store, "requests.jsonl")
        per_phase = {}
        for ph in PHASES:
            pt = phase_times.get(ph) or {}
            secs = pt.get("seconds")
            per_phase[ph] = {"startedAt": pt.get("startedAt", NOT_RECORDED), "endedAt": pt.get("endedAt", NOT_RECORDED),
                             "seconds": secs if secs is not None else NOT_RECORDED,
                             "endReason": pt.get("endReason", NOT_RECORDED)}
            for svc in ("api", "graph"):
                per_phase[ph][svc] = group_stats([r for r in reqs if r.get("phase") == ph and r.get("service") == svc],
                                                 secs)
        steps_out = []
        for c, s in steps:
            rows = [r for r in reqs if r.get("phase") == "burst" and r.get("service") == "graph" and r.get("step") == c]
            steps_out.append(dict(group_stats(rows, None), clients=c, plannedSeconds=s))
        mc = collected.get("modelCallCosts") if isinstance(collected, dict) else None
        store.write_json("summary.json", {
            "schema": "experiment-g-summary-v1", "version": VERSION, "replayRule": REPLAY_RULE, "stopRule": STOP_RULE,
            "scalingRule": S.SCALING_RULE, "startedAt": started_at, "loadEndedAt": end_iso,
            "collectionWindow": collected.get("window", NOT_RECORDED) if isinstance(collected, dict) else NOT_RECORDED,
            "phases": per_phase, "burstGraphSteps": steps_out,
            "queriesSent": budget.issued, "queriesPlanned": a.baseline_queries + a.burst_queries,
            "queryStop": stopped["queries"], "costGateRefusals": gate.refusals,
            "queriesAnswered": sum(1 for r in qrows if r.get("replayable")),
            "modelCostUsdEstimate": round(gate.spent + gate.reserved, 6), "modelBudgetUsd": a.model_budget_usd,
            "modelCostUsdInFlightAtSummary": round(gate.reserved, 6),
            "modelCostBasis": "explain counters only for queries whose model calls all succeeded in one attempt, else "
                              "the worst case (experiment-query/2), plus the worst case for an unconfirmed replay "
                              "(experiment-replay-guard/1) and for a query still in flight when the summary was written "
                              "(modelCostUsdInFlightAtSummary); a counter estimate, not billed tokens",
            "modelCostUsdFromCallLog": mc.get("estimatedCostUsd", NOT_RECORDED) if isinstance(mc, dict) else NOT_RECORDED,
            "queriesSettledAtWorstCase": sum(1 for r in qrows if str(r.get("modelCostBasis", "")).startswith("worst case")),
            "replays": {"sent": replay_stats["sent"], "confirmed": replay_stats["confirmed"],
                        "unconfirmed": replay_stats["unconfirmed"],
                        "possibleWorkflowsFromReplays": replay_stats["possibleWorkflows"],
                        "queryIdMismatch": replay_stats["queryIdMismatch"],
                        "chargedUsd": round(gate.replay_charged, 6), "replaysStopped": not run.replay_enabled,
                        "events": read_rows(store, "replay-events.jsonl")},
            "stopRuleEvents": read_rows(store, "stop-events.jsonl"),
            "authFailFast": {"rule": AUTH_RULE, "firstRequests": AUTH_FIRST_N, "statuses": list(AUTH_STATUSES),
                             "triggered": run.auth_failed.is_set(), "firstStatuses": list(run.auth_first),
                             "exitCode": AUTH_EXIT if run.auth_failed.is_set() else None},
            "idPools": {"evidenceIds": len(run.evidence_ids), "queryIds": len(run.query_ids), "nodeIds": len(run.node_ids)},
            "skippedNoIds": {k[1]: v for k, v in run.counts.items() if k[0] == "skippedNoIds"},
            "lateRequests": sum(v for k, v in run.counts.items() if k[0] in ("lateRequests", "lateQueries")),
            "services": {role: {"baseline": baselines[role], "sampleTransitions": sample_transitions(rows_s, role),
                                "final": final.get(role, NOT_RECORDED), "scaling": scaling_summary(collected, role)}
                         for role in ("api", "graph")},
            "collected": collected,
            "knownFactors": [
                "ALBRequestCountPerTarget (the API scaling metric) counts every API request of the run: reads, replays, "
                "the real POSTs and their job polls, evidence and explain reads",
                "the graph service scales on ECSServiceAverageCPUUtilization 60 %; on the small Phase 7 sample graph its "
                "task may stay below 60 % CPU, so a graph scale-out is not guaranteed",
                "CloudFront caching is disabled for the API (Managed-CachingDisabled, modules/runtime/main.tf:862), so "
                "every request reaches the ALB",
                "one client host: every request is one curl process; latencies include CloudFront and the VPC origin"]})
        write_counters(store, budget.issued, {
            "unit": "POST /v1/query that may start a workflow (real queries); replays and reads are not queries",
            "replaysSent": replay_stats["sent"], "replaysConfirmed": replay_stats["confirmed"],
            "possibleWorkflowsFromReplays": replay_stats["possibleWorkflows"], "requestsSent": len(reqs)})
        tools.close()
        store.seal()
    return 0


if __name__ == "__main__":
    main_wrapper(main)
