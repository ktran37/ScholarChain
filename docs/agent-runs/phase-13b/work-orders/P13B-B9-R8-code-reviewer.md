# Work order P13B-B9 round 8: re-review of P13B-B6-REPAIR-01, P13B-B2-REPAIR-02, P13B-B7-FOLLOW-02 (code-reviewer)

Issued by: the orchestrator, 2026-11-18. Phase 13b Part B. Read-only; you write nothing.

Scope (uncommitted working tree) and what to close:
- **B6-REPAIR-01** (service-engineer): R7-01 (implemented per the human's chat decision of 2026-11-18, "Derive from model budget": `min(600 s, max(4 × sync, 3 × requestTimeoutMs))`), R7-02 (test), R7-03, R7-04, R7-05 (log `part-b/verification/p13b-b6-repair-01-r7-05-fail-before.log`), R7-07, R7-08, and the `DashboardEventsSpec` realignment. Report `agent-reports/p13b-b6-repair-01-service-engineer-report.md`; check log `part-b/verification/p13b-b6-repair-01-sbt-check.txt`.
- **B2-REPAIR-02** (build-engineer): Main-Class pin, R3-03, R3-09. Report `agent-reports/p13b-b2-repair-02-build-engineer-report.md`. Its own gate failed on `DashboardEventsSpec` (a parallel infra change); the 09:02 gate above covers its files: confirm by timestamps.
- **B7-FOLLOW-02** (infra-engineer): per-family arguments, worker command and its cost bounds, `max_workers = 1` (gate decision R6-01), vector widget, smoke test 202 handling (R7-02 infra part), R6-02. Report `agent-reports/p13b-b7-follow-02-infra-engineer-report.md`; evidence `scripts/test/evidence/p13b-b7-follow-02/` (orchestrator `shasum -c` exit 0).

Check that the three pieces agree end to end: BatchMain argument lists vs `check_family_args`; worker command vs BatchMain `embedding` arguments; vector widget fields vs `vector_call` lines; smoke test 202 polling vs the services hand-off and replay; the deployed async deadline vs the 16000-token / 120 s per-task budget (still a gate decision) vs CloudFront 30 s and the sync deadline; the plan-change list.

Bash: only your allowlisted read-only commands, one plain command per call; do not run sbt or terraform (entity-resolution-engineer's sbt is running). Never run a Bash command containing "secret", "credentials" or ".key"; use Read for such files.

Report: verdict; each listed finding CLOSED or OPEN; new findings `P13B-R8-NN` with severity, file:line, owner, fix; report contract (STATUS ... NEXT GATE).
