# Work order P13B-B6-REPAIR-03: reserve time before starting an ER call (service-engineer)

Issued by: the orchestrator, 2026-11-18. Phase 13b Part B. Source: `reviews/part-b-round-11-repairs-docs-code-reviewer.md` P13B-R11-01 (LOW). All limits and host rules of `work-orders/P13B-B6-service-engineer.md` apply: $0; synthetic data; local stubs; one sbt at a time (you are the only sbt user).

**Human decision (chat, 2026-11-18, AskUserQuestion), verbatim answer:** "Fix it now (Recommended)". The option it answered: service-engineer starts a call only if 435 s plus the 60 s reserve remain, with a simulated-clock test.

## Change

1. In `EntityResolutionJob`, the pre-call check now starts a model call only when `leftMs >= callTimeoutMs + ErCallTimeout.ReserveMs`.
   - Today the check compares `leftMs` with `callTimeoutMs` alone.
   - A pair refused by this check stays `LLM_UNAVAILABLE: not started` and is counted as today.
2. Add a simulated-clock test:
   - with `callTimeoutMs + ReserveMs - 1` left, no call is started;
   - with exactly `callTimeoutMs + ReserveMs` left, the call starts.
   - Show fail-before.
3. Bump the job rule version (`services-er-job/3`). Keep the provenance fields consistent.
4. Leave `minMaxSeconds` (495) unchanged.

## Verification and report

- Run `sbt -batch services/test` while working.
- Then run one `sbt -batch check`. It takes about 25 minutes; if the harness moves it to the background, wait for it to finish.
- Report contract (STATUS ... NEXT GATE), with real totals, the completion time, the exit code, and the path of the full check log.
