# Work order P13B-B5-REPAIR-03: models page v4, ER bound (rag-engineer)

Issued by: the orchestrator, 2026-11-18. Phase 13b Part B. Source: `reviews/part-b-round-10-repairs-code-reviewer.md` P13B-R10-01 (b); `agent-reports/p13b-b6-repair-02-service-engineer-report.md` (derived values). All limits and host rules of `work-orders/P13B-B5-rag-engineer.md` apply: $0, no network, territory `modules/rag/**` and `prompts/**`, one sbt at a time (you are the only sbt user).

## Change

`prompts/models/models-v3.md:114` describes the ER path wrongly: "no job deadline", "9 × 120 s". Add a new current page `prompts/models/models-v4.md`, keeping v3 (and v2) as pinned history, the same way B5-REPAIR-02 added v3. Update every pin and pointer that names the current page: `PromptFilesSpec`, `ModelCallLog.scala`, and any other.

v4 differs from v3 only in the ER bullet and the change-log line. The ER bullet must say, from the service-engineer report:
- the ER per-call timeout is derived from the model budget (human decision 2026-11-18, rule `services-er-call-timeout/1`): `(1 + maxRetries) × (requestTimeoutMs + 10000) + Σ max(20000, backoff) + 5000`, which is 435000 ms at the deployed settings (120000 ms, maxRetries 2);
- one counted call sends up to 3 HTTP requests of up to 120 s each;
- the job does not start a new call once it is interrupted, or when less than one call's timeout is left;
- `--max-seconds` must be at least 495, or the job exits 2;
- the worst case per 100 counted calls is 300 requests and 614,400 output tokens (2048 each), with input tokens on top;
- a call abandoned at the derived bound may still be billed, and lines written after the run's log closes are dropped.

Record the v4 sha256 where v3's is pinned. Do not change any other fact.

## Verification and report

- `sbt -batch rag/test` while iterating.
- One `sbt -batch check` at the end. It takes about 24 minutes; if the harness backgrounds it, wait for it to finish.
- End with the report contract (STATUS ... NEXT GATE), with real totals, completion time, exit code and the full check log path.
