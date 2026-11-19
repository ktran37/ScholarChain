# Work order P13B-B9 round 6: re-review of P13B-B4-REPAIR-01, P13B-B5-REPAIR-01, P13B-B7-FOLLOW-01 (code-reviewer)

Issued by: the orchestrator, 2026-11-18. Phase 13b Part B. Read-only; you write nothing.

Scope (uncommitted working tree) and what to close:
- **B4-REPAIR-01** (storage-engineer): R4-03, R4-04, R4-06 from `reviews/part-b-round-04-b4-b7r-b1r-code-reviewer.md`. Report `agent-reports/p13b-b4-repair-01-storage-engineer-report.md`; log `part-b/verification/p13b-b4-repair-01-sbt-check.txt`.
- **B5-REPAIR-01** (rag-engineer): R5-03, -04, -05, -06, -08, -09, -10, -11 from `reviews/part-b-round-05-b5-code-reviewer.md`. Report `agent-reports/p13b-b5-repair-01-rag-engineer-report.md`; log `part-b/verification/p13b-b5-repair-01-sbt-check.txt`. Pay attention to: the local audit and run ID byte identity (the custom writer dropping `"client":null`); the descriptor entering the run ID for live providers (the human decides; give your view); `reattempt = false` semantics; `model-price-table/2` (Voyage $0.02/M from `https://docs.voyageai.com/docs/pricing`, read by the orchestrator's web-fetch agent 2026-11-18; Haiku 5.5 cache write at 2x as an upper bound); `model-call-log-v2` replacing v1; per-message isolation on `InvalidInput`; the rag `StubIdentity` and `private[clients]` constructors; that fail-before was shown by code reading only.
- **B7-FOLLOW-01** (infra-engineer): R4-01, R4-05, R4-07, R5-01 (the proposed 16000-token / 120 s budget as a gate decision), R5-07 (dashboard query). Report `agent-reports/p13b-b7-follow-01-infra-engineer-report.md`; evidence `scripts/test/evidence/p13b-b7-follow-01/` (SHA256SUMS; orchestrator check `shasum -a 256 -c` exit 0). Confirm GetIndex went to the loader only, the budget is per task and not in the common env, the query is correct Logs Insights and covers every model-calling log group, and the expected plan changes.

Bash: only your allowlisted read-only commands, one plain command per call; do not run sbt or terraform (service-engineer's sbt is running). Never run a Bash command containing "secret", "credentials" or ".key"; use Read for such files.

Report: verdict; each listed finding CLOSED or OPEN with reason; new findings `P13B-R6-NN` with severity, file:line, owner, fix; report contract (STATUS ... NEXT GATE).
