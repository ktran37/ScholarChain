#!/usr/bin/env python3
"""P10-WO-03 mutation runs: one mutation at a time, targeted spec, restore byte for byte."""
import hashlib, os, re, subprocess, sys, time

ROOT = "/Users/ktran/Downloads/cs441/ScholarChain"
SRC = ROOT + "/modules/services/src/main/scala/org/scholarchain/services/"
OUT = ROOT + "/modules/services/target/p10-wo-03/mutation"
os.makedirs(OUT, exist_ok=True)
P = "org.scholarchain.services."

M = [
  ("M01-auth-accepts-wrong-token", "auth/Auth.scala",
   "found.toRight(unauthenticated(true))",
   "found.orElse(credentials.headOption.map(_.principal)).toRight(unauthenticated(true))",
   P + "AuthSpec", "unauthorized request"),
  ("M02-replay-starts-new-workflow", "app/QueryService.scala",
   "case Right(IdempotencyDecision.Replay(rec)) => replay(rec, p)",
   "case Right(IdempotencyDecision.Replay(rec)) => start(cmd, p, routeId, digest, None)",
   P + "QueryApiSpec", "idempotent repeated request"),
  ("M03-sync-waits-without-deadline", "app/QueryService.scala",
   "try slot.get(remaining, TimeUnit.MILLISECONDS)",
   "try slot.get()",
   P + "ResilienceSpec", "timeout: a synchronous query"),
  ("M04-readiness-ignores-runtime-data", "ServiceComposition.scala",
   'Check("runtime-data", loaded())',
   'Check("runtime-data", true)',
   P + "OperationsSpec", "health and readiness distinction"),
  ("M05-malformed-json-wrong-code", "app/QueryCommand.scala",
   'ApiError(ErrorCode.MALFORMED_JSON, "the request body is not valid JSON")',
   'ApiError(ErrorCode.INVALID_FIELD, "the request body is not valid JSON")',
   P + "QueryApiSpec", "invalid JSON"),
  ("M06-venue-constraint-accepted", "app/QueryCommand.scala",
   "if (cs.exists(_.venues.nonEmpty))",
   "if (false)",
   P + "QueryApiSpec", "unsupported query constraint"),
  ("M07-evidence-id-not-validated", "app/ReadServices.scala",
   "if (!IdFormat.isEvidenceId(evidenceId))",
   "if (false)",
   P + "LifecycleSpec", "missing evidence"),
  ("M08-async-returns-200", "api/Views.scala",
   "          202,\n",
   "          200,\n",
   P + "QueryApiSpec", "asynchronous query: 202"),
  ("M09-evidence-not-indexed", "app/QueryService.scala",
   "evidence.put(i.evidenceId, b.bundleId)",
   "()",
   P + "LifecycleSpec", "full query-to-evidence lifecycle"),
  ("M10-downstream-abstention-served", "app/QueryService.scala",
   "else if ((o.abstained && troubled) || o.auditStored.isLeft)",
   "else if (o.auditStored.isLeft)",
   P + "ResilienceSpec", "downstream failure: a failing graph"),
  ("M11-error-without-trace-id", "http/HttpTypes.scala",
   '"traceId" -> traceId,',
   '"traceId" -> "none",',
   P + "QueryApiSpec", "invalid JSON"),
  ("M12-sync-answer-wrong-status", "api/Views.scala",
   "ApiResponse.rawJson(200, json)",
   "ApiResponse.rawJson(201, json)",
   P + "QueryApiSpec", "successful synchronous query"),
]

only = set(sys.argv[1:])
ansi = re.compile(r"\x1b\[[0-9;]*m")
results = []
for (mid, rel, old, new, spec, expect) in M:
    if only and mid not in only:
        continue
    path = SRC + rel
    orig = open(path, "rb").read()
    text = orig.decode("utf-8")
    n = text.count(old)
    if n != 1:
        results.append((mid, rel, "SKIPPED", f"pattern count {n}", "", "", "", ""))
        print(results[-1], flush=True)
        continue
    h0 = hashlib.sha256(orig).hexdigest()
    try:
        open(path, "wb").write(text.replace(old, new).encode("utf-8"))
        log = OUT + f"/{mid}.log"
        with open(log, "w") as f:
            rc = subprocess.call(["sbt", "-batch", f"services/testOnly {spec}"], cwd=ROOT,
                                 stdout=f, stderr=subprocess.STDOUT, timeout=900)
        out = ansi.sub("", open(log).read())
        failed = [l.split("==> X ", 1)[1].strip() for l in out.splitlines() if "==> X " in l]
        totals = [l.strip() for l in out.splitlines() if "Failed: Total" in l or "Passed: Total" in l]
        hit = any(expect in f for f in failed)
        results.append((mid, rel, f"exit={rc}", "targeted test failed" if hit else "TARGET NOT FAILED",
                        "; ".join(totals), " | ".join(f[:110] for f in failed[:6])))
    finally:
        open(path, "wb").write(orig)
        h1 = hashlib.sha256(open(path, "rb").read()).hexdigest()
        results[-1] = results[-1] + ("RESTORED" if h0 == h1 else "RESTORE FAILED", h0)
    print(results[-1], flush=True)

with open(OUT + "/summary.tsv", "a") as f:
    for r in results:
        f.write("\t".join(str(x) for x in r) + "\n")
print("DONE")
