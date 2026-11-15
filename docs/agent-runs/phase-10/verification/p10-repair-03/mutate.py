"""P10-repair-03 fault injection: each mutation reverts one repair (one or more exact, unique
replacements in one file), runs the targeted spec with sbt, expects the named test to FAIL, then
restores the file byte for byte (sha256 compared; plain write of the original bytes, no cp -p).
Writes mutation/<id>.log and appends to mutation/summary.tsv. Run from the repository root:
    python3 -I modules/services/target/p10-repair-03/mutate.py [ID ...]
"""
import hashlib, os, subprocess, sys

ROOT = os.getcwd()
SVC = os.path.join(ROOT, "modules/services")
OUT = os.path.join(SVC, "target/p10-repair-03/mutation")
M = "src/main/scala/org/scholarchain/services/"
P = "org.scholarchain.services."
R3 = "ReviewRound3Spec"

MUTATIONS = [
    ("M26", "R3-3 sync-timeout pending says same key", M + "app/QueryService.scala",
     [("first(QueryService.timeoutApiError, keyed)", "first(QueryService.timeoutApiError, pending)")],
     R3, "R3-3: a sync timeout whose TIMED_OUT write"),
    ("M27", "R3-3 failed job read says new key", M + "app/QueryService.scala",
     [("        case Left(e)     => Left(pending(e))", "        case Left(e)     => Left(keyed(e))")],
     R3, "R3-3: a failed read of the job"),
    ("M28", "R3-1 router: HEAD never answered", M + "http/Router.scala",
     [('    r.method == method || (method == "HEAD" && r.method == "GET" && headAsGet(r.routeId))',
       "    r.method == method")],
     R3, "R3-1: HEAD /healthz and /readyz"),
    ("M29", "R3-1 composition: no HEAD routes", M + "ServiceComposition.scala",
     [("new Router(Routes.all(services), auth, Routes.HeadAsGet)", "new Router(Routes.all(services), auth)")],
     R3, "R3-1: HEAD /healthz and /readyz"),
    ("M30", "R3-2 equal ports accepted", M + "Main.scala",
     [("      case Some(p) if p != 0 && p == mainPort =>", "      case Some(p) if false =>")],
     R3, "R3-2: startup refuses a probe port equal"),
    ("M31", "R3-2 main bound before the probe (lazy probe)", M + "http/HttpHost.scala",
     [("  private val probeServer: Option[HttpServer] = probePort.map { p =>",
       "  private lazy val probeServer: Option[HttpServer] = probePort.map { p =>")],
     R3, "R3-2: a probe bind failure is a typed refusal"),
    ("M32", "R3-2 probe not started before stop (port kept)", M + "http/HttpHost.scala",
     [("probeServer.foreach(ps => scala.util.Try { ps.start(); ps.stop(0) })",
       "probeServer.foreach(ps => scala.util.Try { ps.stop(0) })")],
     R3, "R3-2: a main-port bind failure"),
    ("M34", "R3-4 graph errors block SERVER_BUSY", M + "app/QueryService.scala",
     [("      else if (m.rejected.get > 0 && m.failures.get == 0)",
       "      else if (m.rejected.get > 0 && m.failures.get == 0 && graphErrors == 0)")],
     R3, "R3-4: a graph call refused"),
    ("M35", "R3-5 table JOB_NOT_FINISHED 2", M + "http/HttpTypes.scala",
     [("    case ErrorCode.JOB_NOT_FINISHED                                => Some(1)",
       "    case ErrorCode.JOB_NOT_FINISHED                                => Some(2)")],
     R3, "R3-5: direct answers carry the table's hint: JOB_NOT_FINISHED"),
    ("M36", "R3-5 direct literal JOB_NOT_FINISHED", M + "app/ReadServices.scala",
     [('          Left(ApiError.hinted(ErrorCode.JOB_NOT_FINISHED, "the job has not finished"))',
       '          Left(ApiError(ErrorCode.JOB_NOT_FINISHED, "the job has not finished", Some(2)))')],
     R3, "R3-5: direct answers carry the table's hint: JOB_NOT_FINISHED"),
    ("M37", "R3-5 table AUTH_UNAVAILABLE default 2", M + "http/HttpTypes.scala",
     [("    case ErrorCode.CAPACITY_EXCEEDED | ErrorCode.AUTH_UNAVAILABLE  => Some(30)",
       "    case ErrorCode.CAPACITY_EXCEEDED                               => Some(30)")],
     R3, "R3-5: direct answers carry the table's hint: AUTH_UNAVAILABLE"),
    ("M38", "R3-5 direct literal QUEUE_FULL", M + "app/QueryService.scala",
     [('          ApiError.hinted(ErrorCode.QUEUE_FULL, "the query queue is full; retry later")',
       '          ApiError(ErrorCode.QUEUE_FULL, "the query queue is full; retry later", Some(3))')],
     R3, "R3-5: direct answers carry the table's hint: JOB_NOT_FINISHED"),
    ("M39", "R3-6 no job TTL margin check", M + "app/ServiceSettings.scala",
     [("    Option.when(jobTtlSeconds * 1000L <= asyncDeadlineMs + ServiceSettings.JobTtlMarginMs)(",
       "    Option.when(false)(")],
     R3, "R3-6: the job TTL must exceed"),
    ("M40", "R3-6 retention shortened by 60 s (validation kept)", M + "ServiceComposition.scala",
     [("    Map(bundleTable -> s.jobTtlSeconds, sessionTable -> s.jobTtlSeconds)",
       "    Map(bundleTable -> (s.jobTtlSeconds - 60), sessionTable -> (s.jobTtlSeconds - 60))")],
     R3, "R3-6: a sweep forced just before"),
    ("M41", "R3-6 retention shortened by 60 s and validation removed", M + "ServiceComposition.scala",
     [("    Map(bundleTable -> s.jobTtlSeconds, sessionTable -> s.jobTtlSeconds)",
       "    Map(bundleTable -> (s.jobTtlSeconds - 60), sessionTable -> (s.jobTtlSeconds - 60))"),
      ("        retentionProblems(retention, in.settings).isEmpty,", "        true,")],
     R3, "R3-6: a sweep forced just before"),
    ("M42", "R3-8 no removal cap", M + "ports/MemoryKeyValueStore.scala",
     [("    while (visited < maxSweepRemovals && byExpiry.headOption.exists(_._1 <= nowS)) {",
       "    while (byExpiry.headOption.exists(_._1 <= nowS)) {")],
     R3, "R3-8: one sweep removes at most"),
    ("M43", "R3-8 backlog waits for the interval", M + "ports/MemoryKeyValueStore.scala",
     [("    if (backlog || lastSweepMs == Long.MinValue || ms - lastSweepMs >= sweepIntervalMs) {",
       "    if (lastSweepMs == Long.MinValue || ms - lastSweepMs >= sweepIntervalMs) {")],
     R3, "R3-8: one sweep removes at most"),
    # R3-9: repair-02 mutations rerun against the final files
    ("M02", "F1 front pool back to 2 threads (rerun)", M + "app/ServiceSettings.scala",
     [("    frontThreads: Int = 64,", "    frontThreads: Int = 2,")],
     "HardeningSpec", "finding 1: 16 stalled connections"),
    ("M13", "F3 per-attempt split of the budget (rerun)", M + "app/ServiceSettings.scala",
     [("    math.max(1L, ragTimeoutMs - math.max(10L, ragTimeoutMs / 10))",
       "    math.max(1L, (ragTimeoutMs - math.max(10L, ragTimeoutMs / 10) - 60) / 3)")],
     "HardeningSpec", "finding 3: one graph call of about 4.5 s"),
    ("M14", "F3 graph attempts from maxWorkflowRetries (rerun)", M + "app/ServiceSettings.scala",
     [("      readAttempts = attempts,", "      readAttempts = attempts,\n      graphAttempts = attempts,")],
     "HardeningSpec", "finding 3: one graph call of about 4.5 s"),
]


def sha(b):
    return hashlib.sha256(b).hexdigest()


def main(ids):
    os.makedirs(OUT, exist_ok=True)
    summary = os.path.join(OUT, "summary.tsv")
    if not os.path.exists(summary):
        with open(summary, "w") as f:
            f.write("id\tmutation\tfile\tspec\tverdict\tsbt\tsha256_before\tsha256_after\trestore\n")
    for mid, what, rel, pairs, spec, frag in MUTATIONS:
        if ids and mid not in ids:
            continue
        path = os.path.join(SVC, rel)
        with open(path, "rb") as f:
            orig = f.read()
        before = sha(orig)
        text = orig.decode("utf-8")
        bad = [old for old, _ in pairs if text.count(old) != 1]
        rc = -1
        if bad:
            verdict = "PATTERN-NOT-UNIQUE"
        else:
            mutated = text
            for old, new in pairs:
                mutated = mutated.replace(old, new)
            log = os.path.join(OUT, mid + ".log")
            try:
                with open(path, "wb") as f:
                    f.write(mutated.encode("utf-8"))
                with open(log, "wb") as lf:
                    lf.write(("# %s %s\n# file %s sha256 %s\n# spec %s test '%s'\n"
                              % (mid, what, rel, before, spec, frag)).encode())
                    lf.flush()
                    rc = subprocess.run(["sbt", "-batch", "services/testOnly " + P + spec],
                                        cwd=ROOT, stdout=lf, stderr=subprocess.STDOUT).returncode
                with open(log, "rb") as lf:
                    out = lf.read().decode("utf-8", "replace")
                if [l for l in out.splitlines() if "==> X" in l and frag in l]:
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
        row = (mid, what, rel, spec, verdict, "sbt exit %d" % rc, before, after, restored)
        with open(summary, "a") as f:
            f.write("\t".join(row) + "\n")
        print(mid, verdict, restored, flush=True)


if __name__ == "__main__":
    main(set(sys.argv[1:]))
