"""P10-repair-01 fault injection: each mutation reverts one repair (restoring the pre-repair
behaviour), runs the targeted spec, and expects the named test to FAIL. Every mutated file is
restored byte for byte and its sha256 compared with the value before the mutation.

Run from the repository root: python3 -I modules/services/target/p10-repair-01/mutate.py [ids...]
"""
import hashlib
import os
import subprocess
import sys

ROOT = os.getcwd()
MAIN = "modules/services/src/main/scala/org/scholarchain/services/"
OUT = "modules/services/target/p10-repair-01/mutation"
PKG = "org.scholarchain.services."

QS = MAIN + "app/QueryService.scala"

MUTATIONS = [
    ("M01", "finding 1: an interrupted half-open trial is not given back", "ResilienceSpec",
     "finding 1: an interrupted half-open trial",
     [(MAIN + "resilience/Resilience.scala",
       "                resolve(breaker.release())\n                Left(StorageError.Transient(op, \"caller interrupted\"))",
       "                resolve(())\n                Left(StorageError.Transient(op, \"caller interrupted\"))")]),
    ("M02", "finding 1: readiness fails only on OPEN (pre-repair rule)", "ResilienceSpec",
     "finding 1: readiness is false while",
     [(MAIN + "app/Operations.scala", "!b.refusing", "b.state != BreakerState.OPEN")]),
    ("M03", "finding 2: a refused job write is dropped, never reconciled", "JobLifecycleSpec",
     "finding 2: a refused terminal write is reconciled",
     [(QS, "      case Left(_) => reconcile(jobId, decide, onLanded, 1, clock.nanoTime())",
       "      case Left(_) => ()")]),
    ("M04", "finding 2: the watchdog acts only when the slot is not done (pre-repair)", "JobLifecycleSpec",
     "finding 2: the watchdog decides from the stored record",
     [(QS, "    active.computeIfPresent(jobId, (_, _) => None)\n    settle(jobId, timeOutDecide)",
       "    active.computeIfPresent(jobId, (_, _) => None)\n    if (!slot.isDone) settle(jobId, timeOutDecide)")]),
    ("M05", "finding 2: no watchdog for synchronous jobs (pre-repair)", "JobLifecycleSpec",
     "finding 2: the watchdog decides from the stored record",
     [(QS, "            val watchdog = runner.schedule(untilDeadline)(() => deadlineReached(jobId, slot))",
       "            val watchdog = if (cmd.mode == ResponseMode.SYNC) None else runner.schedule(untilDeadline)(() => deadlineReached(jobId, slot))")]),
    ("M06", "finding 2: a refused job start leaves the job QUEUED", "JobLifecycleSpec",
     "finding 2: a refused job start fails the job",
     [(QS, "        settle(job.jobId, c => Option.when(!c.state.terminal)(failed))\n        Some(e)",
       "        Some(e)")]),
    ("M07", "finding 3: graph attempt timeout equal to rag's (pre-repair) and no composition check",
     "ResilienceSpec", "finding 3: a hung graph opens the graph breaker",
     [(MAIN + "app/ServiceSettings.scala",
       "      graphTimeoutMs = GraphBudget.perAttempt(\n        math.max(1L, c.neptune.queryTimeoutMs.toLong),\n        attempts,\n        base.backoffMs,\n        base.maxBackoffMs\n      ),",
       "      graphTimeoutMs = math.max(1L, c.neptune.queryTimeoutMs.toLong),"),
      (MAIN + "ServiceComposition.scala",
       "        in.settings.graphProblems(rag.queryTimeoutMs).isEmpty,",
       "        true,")]),
    ("M08", "finding 4: a replayed failure keeps retryable true and Retry-After (pre-repair)",
     "JobLifecycleSpec", "finding 4: a same-key replay of a failed query",
     [(QS, "      case JobState.FAILED | JobState.TIMED_OUT | JobState.CANCELLED if replayed =>",
       "      case JobState.FAILED | JobState.TIMED_OUT | JobState.CANCELLED if false =>")]),
    ("M09", "finding 4: an ambiguous key write cancels the job without reading the key (pre-repair)",
     "JobLifecycleSpec", "finding 4: an ambiguous key write is read again",
     [(QS, "                      if rec.jobId.contains(job.jobId) =>",
       "                      if false =>")]),
    ("M10", "finding 5: probes go through the shared work pool", "CapacitySpec",
     "finding 5: with every HTTP worker busy",
     [(MAIN + "http/HttpHost.scala", "    if (isProbe(x)) serve(x)", "    if (false) serve(x)")]),
    ("M11", "finding 5: caller-runs on a full work queue (pre-repair policy)", "CapacitySpec",
     "finding 5: with every HTTP worker busy",
     [(MAIN + "http/HttpHost.scala",
       "    factory(\"services-http\"),\n    new ThreadPoolExecutor.AbortPolicy()",
       "    factory(\"services-http\"),\n    new ThreadPoolExecutor.CallerRunsPolicy()")]),
    ("M12", "finding 5: synchronous waits not bounded (pre-repair)", "CapacitySpec",
     "finding 5: concurrent synchronous waits are bounded",
     [(QS, "    if (mode != ResponseMode.SYNC) body", "    if (true) body")]),
    ("M13", "finding 6: no TTL sweep (pre-repair)", "CapacitySpec",
     "finding 6: TTL deletion is emulated",
     [(MAIN + "ports/MemoryKeyValueStore.scala",
       "    if (lastSweepMs == Long.MinValue || ms - lastSweepMs >= sweepIntervalMs) { sweep(); () }",
       "    ()")]),
    ("M14", "finding 6: no capacity cap (pre-repair)", "CapacitySpec",
     "finding 6: a full store answers",
     [(MAIN + "ports/MemoryKeyValueStore.scala", "    if (fits) Right(())", "    if (true) Right(())")]),
    ("M15", "finding 7: cleanup cancels a job it does not own (pre-repair)", "JobLifecycleSpec",
     "finding 7: a job ID already taken",
     [(QS, "      case Left(JobStore.CreateError(e, ambiguous)) => Created.Failed(e, cancelOwnJob = ambiguous)",
       "      case Left(JobStore.CreateError(e, ambiguous)) => Created.Failed(e, cancelOwnJob = true)"),
      (QS, "          j => Option.when(!j.state.terminal && owns(j))(Move(JobState.CANCELLED))",
       "          j => Option.when(!j.state.terminal)(Move(JobState.CANCELLED))")]),
    ("M16", "finding 8: the decision is not signalled when creation throws (pre-repair)",
     "JobLifecycleSpec", "finding 8: a failure between admission",
     [(QS, "          } finally gate.countDown()",
       "          } finally if (admitted.get.isDefined) gate.countDown()")]),
    ("M17", "finding 9: evidence lookup not scoped to the caller (pre-repair)", "LifecycleSpec",
     "finding 9: GET /v1/evidence/{id} is scoped",
     [(QS, "    synchronized(map.put((principal, evidenceId), bundleId))",
       "    synchronized(map.put((\"\", evidenceId), bundleId))"),
      (QS, "    synchronized(Option(map.get((principal, evidenceId))))",
       "    synchronized(Option(map.get((\"\", evidenceId))))"),
      (MAIN + "app/ReadServices.scala",
       "            _ <- jobs\n              .get(jobId, p)\n              .left\n              .map(e => if (e.code == ErrorCode.JOB_NOT_FOUND) missing else e)\n",
       "")]),
    ("M18", "finding 10: offset + limit computed in Int, not capped (pre-repair)", "GraphApiSpec",
     "finding 10: a cursor offset near Int.MaxValue",
     [(MAIN + "app/GraphExplorer.scala",
       "          val from = math.min(q.offset, all.size)\n          val end = math.min(all.size.toLong, from.toLong + q.limit).toInt",
       "          val from = q.offset\n          val end = from + q.limit")]),
    ("M19", "finding 11: the /readyz 503 body without traceId and requestId (pre-repair)",
     "OperationsSpec", "a fixture that fails verification",
     [(MAIN + "api/Routes.scala", "        if (!ok) { body(", "        if (false) { body(")]),
    ("M20", "finding 12: abrupt shutdown (pre-repair: no drain, stop(0))", "JobLifecycleSpec",
     "finding 12: graceful shutdown",
     [(MAIN + "ServiceComposition.scala",
       "    services.queries.shutdown()\n    host.foreach(_.stop(math.min(2000L, inputs.settings.shutdownDrainMs)))",
       "    host.foreach(_.stop(0L))")]),
    ("M21", "finding 12: unbounded downstream pool (pre-repair)", "ResilienceSpec",
     "finding 12: the downstream pool is bounded",
     [(MAIN + "resilience/Resilience.scala", "    maxThreads,\n    30L,", "    Int.MaxValue,\n    30L,")]),
    ("M22", "scope addition: a storage-api table import in api/ is caught", "UnitSpec",
     "routes do not embed retrieval",
     [(MAIN + "api/Views.scala", "import org.scholarchain.storage.api.schema.{JobState, QueryJobRecord}",
       "import org.scholarchain.storage.api.schema.{JobState, QueryJobRecord, Tables}")]),
]


def sha(path):
    with open(path, "rb") as f:
        return hashlib.sha256(f.read()).hexdigest()


def run(mid, desc, spec, test_name, edits):
    os.makedirs(OUT, exist_ok=True)
    files = sorted({f for f, _, _ in edits})
    saved = {}
    for f in files:
        with open(f, "rb") as h:
            saved[f] = h.read()
    before = {f: sha(f) for f in files}
    try:
        texts = {f: saved[f].decode("utf-8") for f in files}
        for f, old, new in edits:
            if texts[f].count(old) != 1:
                return (mid, "MUTATION-NOT-APPLIED", f, "")
            texts[f] = texts[f].replace(old, new)
        for f in files:
            with open(f, "wb") as h:
                h.write(texts[f].encode("utf-8"))
        log = os.path.join(OUT, mid + ".log")
        with open(log, "wb") as h:
            p = subprocess.run(["sbt", "-batch", "services/testOnly " + PKG + spec],
                               stdout=h, stderr=subprocess.STDOUT)
        with open(log, "r", encoding="utf-8", errors="replace") as h:
            text = h.read()
        failed_target = any(("==> X" in line and test_name in line) for line in text.splitlines())
        verdict = "targeted test failed" if (p.returncode != 0 and failed_target) else \
            ("FAILED BUT NOT THE TARGET" if p.returncode != 0 else "TEST PASSED (mutation survived)")
        return (mid, "exit=%d" % p.returncode, verdict, log)
    finally:
        for f in files:
            with open(f, "wb") as h:
                h.write(saved[f])
        for f in files:
            if sha(f) != before[f]:
                print("RESTORE MISMATCH", f, file=sys.stderr)
                sys.exit(3)


def main():
    wanted = set(sys.argv[1:])
    rows = []
    for m in MUTATIONS:
        if wanted and m[0] not in wanted:
            continue
        r = run(*m)
        files = ",".join(sorted({f.split("/services/")[-1] for f, _, _ in m[4]}))
        row = "\t".join([r[0], m[1], m[2], m[3], r[1], r[2], files, "RESTORED"])
        print(row, flush=True)
        rows.append(row)
    with open(os.path.join(OUT, "summary.tsv"), "a") as h:
        for row in rows:
            h.write(row + "\n")


if __name__ == "__main__":
    main()
