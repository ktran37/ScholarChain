"""P10-repair-02 fault injection: each mutation reverts one repair, runs the targeted spec with sbt,
expects the named test to FAIL, then restores the file byte for byte (sha256 compared). Writes
mutation/<id>.log and mutation/summary.tsv. Run from the repository root:
    python3 -I modules/services/target/p10-repair-02/mutate.py [ID ...]
"""
import hashlib
import os
import subprocess
import sys

ROOT = os.getcwd()
SVC = os.path.join(ROOT, "modules/services")
OUT = os.path.join(SVC, "target/p10-repair-02/mutation")
M = "src/main/scala/org/scholarchain/services/"
P = "org.scholarchain.services."

MUTATIONS = [
    ("M01", "F1 bodies read on the front thread", M + "http/HttpHost.scala",
     "    if (frontProbe(x)) serve(x, readBody = false)\n    else {\n      val handedAt",
     "    if (isProbePath(x)) serve(x, readBody = true)\n    else {\n      val handedAt",
     "HardeningSpec", "finding 1: 16 stalled connections"),
    ("M02", "F1 front pool back to 2 threads", M + "app/ServiceSettings.scala",
     "    frontThreads: Int = 64,", "    frontThreads: Int = 2,",
     "HardeningSpec", "finding 1: 16 stalled connections"),
    ("M03", "F1 probe listener shares the front pool", M + "http/HttpHost.scala",
     "    ps.setExecutor(probeExecutor.get)", "    ps.setExecutor(front)",
     "HardeningSpec", "finding 1: the probe listener answers"),
    ("M04", "LOW7 no queue-wait bound", M + "http/HttpHost.scala",
     "if ((t0 - handedAt) / 1000000L > queueWaitMs) busy(x, t0)",
     "if (false) busy(x, t0)",
     "HardeningSpec", "LOW 7: a request queued longer"),
    ("M05", "F2 every refusal sweeps", M + "ports/MemoryKeyValueStore.scala",
     "      if (earliestExpiry.exists(_ <= now().getEpochSecond)) { sweep(); () }",
     "      { sweep(); () }",
     "HardeningSpec", "finding 2: a capacity refusal with nothing expired"),
    ("M06", "F2 no local retention", "src/main/scala/org/scholarchain/services/ServiceComposition.scala",
     "        localRetentionSeconds = Map(\n          bundleTable -> in.settings.jobTtlSeconds,\n          sessionTable -> in.settings.jobTtlSeconds\n        )",
     "        localRetentionSeconds = Map.empty",
     "HardeningSpec", "finding 2: local retention removes"),
    ("M07", "F2 no store-capacity readiness", "src/main/scala/org/scholarchain/services/ServiceComposition.scala",
     "    store.fill * 100.0 <= s.storeReadyFillPercent.toDouble",
     "    true",
     "HardeningSpec", "finding 2: local retention removes"),
    ("M08", "F2 readiness does not run the due sweep", "src/main/scala/org/scholarchain/services/ServiceComposition.scala",
     "{ store.maintain(); storeHasRoom(store, in.settings) }",
     "{ storeHasRoom(store, in.settings) }",
     "HardeningSpec", "finding 2: local retention removes"),
    ("M09", "F6 readiness does not run the due sweep (expired key)", "src/main/scala/org/scholarchain/services/ServiceComposition.scala",
     "{ store.maintain(); storeHasRoom(store, in.settings) }",
     "{ storeHasRoom(store, in.settings) }",
     "QueryApiSpec", "an expired idempotency key is 409"),
    ("M10", "F2 fixed byte cap", M + "app/ServiceSettings.scala",
     "      storeMaxBytes = StoreBudget.bytes(maxHeapBytes),\n",
     "",
     "HardeningSpec", "finding 2: the byte cap is derived"),
    ("M11", "F3 timeouts retried", M + "resilience/Resilience.scala",
     "(retryTimeouts || !timedOut)", "(true)",
     "HardeningSpec", "finding 3: a timed-out graph attempt"),
    ("M12", "F3 slow failures retried", M + "resilience/Resilience.scala",
     "(deadline.isEmpty || leftMs - retry.backoff(n) >= timeoutMs / 2)", "(true)",
     "HardeningSpec", "finding 3: fast transient graph failures"),
    ("M13", "F3 per-attempt split of the budget", M + "app/ServiceSettings.scala",
     "    math.max(1L, ragTimeoutMs - math.max(10L, ragTimeoutMs / 10))",
     "    math.max(1L, (ragTimeoutMs - math.max(10L, ragTimeoutMs / 10) - 60) / 3)",
     "HardeningSpec", "finding 3: one graph call of about 4.5 s"),
    ("M14", "F3 graph attempts from maxWorkflowRetries", M + "app/ServiceSettings.scala",
     "      readAttempts = attempts,", "      readAttempts = attempts,\n      graphAttempts = attempts,",
     "HardeningSpec", "finding 3: one graph call of about 4.5 s"),
    ("M15", "F4 no new-key message", M + "app/QueryService.scala",
     "    def keyed(e: ApiError): ApiError = if (key.isDefined) QueryService.keyUsedUp(e) else e",
     "    def keyed(e: ApiError): ApiError = e",
     "HardeningSpec", "finding 4: the first failure of a keyed request"),
    ("M16", "F4 (d) no may-be-used message", M + "app/QueryService.scala",
     "            Left(if (keyMayBeUsed) QueryService.keyMayBeUsed(e) else e)",
     "            Left(e)",
     "HardeningSpec", "finding 4 (d)"),
    ("M17", "F4 pending outcome says used up", M + "app/QueryService.scala",
     "                    case Some((e, true))  => Left(pending(e))",
     "                    case Some((e, true))  => Left(keyed(e))",
     "JobLifecycleSpec", "finding 2: a refused terminal write is reconciled"),
    ("M18", "LOW5 rejections not trouble", M + "resilience/Resilience.scala",
     "    failures.get > 0 || timeouts.get > 0 || refusedOpen.get > 0 || rejected.get > 0",
     "    failures.get > 0 || timeouts.get > 0 || refusedOpen.get > 0",
     "HardeningSpec", "LOW 5: a local pool refusal"),
    ("M19", "LOW8 no stopping check after active.put", M + "app/QueryService.scala",
     "                if (stopping.get) { slot.cancel(false); Created.Failed(stoppedError, false) }",
     "                if (false) { slot.cancel(false); Created.Failed(stoppedError, false) }",
     "HardeningSpec", "LOW 8: a request admitted after shutdown"),
    ("M20", "LOW9 reconciles on the deadline scheduler", M + "app/WorkflowRunner.scala",
     "    on(reconciler, delayMs, body)", "    on(watchdog, delayMs, body)",
     "HardeningSpec", "LOW 9: a slow reconcile"),
    ("M21", "LOW9 cancelled timers stay queued", M + "app/WorkflowRunner.scala",
     "    e.setRemoveOnCancelPolicy(true)", "    e.setRemoveOnCancelPolicy(false)",
     "HardeningSpec", "LOW 9: a slow reconcile"),
    ("M22", "LOW10 stale release clears the trial", M + "resilience/Resilience.scala",
     "    if (st == BreakerState.HALF_OPEN && ticket >= 1 && ticket == trialGeneration)",
     "    if (st == BreakerState.HALF_OPEN)",
     "HardeningSpec", "LOW 10: a stale trial"),
    ("M23", "item a result retryable", M + "app/ReadServices.scala",
     "          Left(QueryService.finalFailure(j))", "          Left(QueryService.errorOf(j))",
     "HardeningSpec", "item a: the result of a FAILED job"),
    ("M24", "item b fixed Retry-After 2", M + "app/QueryService.scala",
     "    ApiError(code, msg, Downstream.retryAfter(code))",
     "    ApiError(code, msg, Option.when(code.retryable)(2))",
     "HardeningSpec", "item b: a refused start"),
    ("M25", "item c permit before the replay decision", M + "app/QueryService.scala",
     "        case Some(k) => withKey(cmd, principal, routeId, digest, k, 1, permitHeld = false)",
     "        case Some(k) =>\n          holdingSyncWait(cmd.mode)(withKey(cmd, principal, routeId, digest, k, 1, permitHeld = true))",
     "HardeningSpec", "item c: a synchronous same-key replay"),
]


def sha(b):
    return hashlib.sha256(b).hexdigest()


def main(ids):
    os.makedirs(OUT, exist_ok=True)
    rows = []
    for mid, what, rel, old, new, spec, frag in MUTATIONS:
        if ids and mid not in ids:
            continue
        path = os.path.join(SVC, rel)
        with open(path, "rb") as f:
            orig = f.read()
        before = sha(orig)
        text = orig.decode("utf-8")
        if text.count(old) != 1:
            rows.append((mid, what, rel, spec, "PATTERN-NOT-UNIQUE", "n/a", before, before))
            print(mid, "PATTERN-NOT-UNIQUE", flush=True)
            continue
        log = os.path.join(OUT, mid + ".log")
        try:
            with open(path, "wb") as f:
                f.write(text.replace(old, new).encode("utf-8"))
            with open(log, "wb") as lf:
                lf.write(("# %s %s\n# file %s\n# spec %s test '%s'\n" % (mid, what, rel, spec, frag)).encode())
                lf.flush()
                rc = subprocess.run(
                    ["sbt", "-batch", "services/testOnly " + P + spec],
                    cwd=ROOT, stdout=lf, stderr=subprocess.STDOUT
                ).returncode
            with open(log, "rb") as lf:
                out = lf.read().decode("utf-8", "replace")
            failed_lines = [l for l in out.splitlines() if "==> X" in l and frag in l]
            if failed_lines:
                verdict = "CAUGHT (targeted test failed)"
            elif "Compilation failed" in out or "[error] (services / Compile" in out:
                verdict = "COMPILE-ERROR"
            else:
                verdict = "SURVIVED (targeted test passed)"
        finally:
            with open(path, "wb") as f:
                f.write(orig)
        with open(path, "rb") as f:
            after = sha(f.read())
        restored = "RESTORED" if after == before else "RESTORE-MISMATCH"
        rows.append((mid, what, rel, spec, verdict, "sbt exit %d" % rc, before, restored))
        print(mid, verdict, restored, flush=True)
    new_file = not os.path.exists(os.path.join(OUT, "summary.tsv"))
    with open(os.path.join(OUT, "summary.tsv"), "a") as f:
        if new_file:
            f.write("id\tmutation\tfile\tspec\tverdict\tsbt\tsha256_before\trestore\n")
        for r in rows:
            f.write("\t".join(r) + "\n")


if __name__ == "__main__":
    main(set(sys.argv[1:]))
