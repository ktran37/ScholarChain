# Work order P13B-B9 round 2: review of P13B-B3 and P13B-B3-FOLLOW-01 (code-reviewer)

Issued by: the orchestrator, 2026-11-18. Phase 13b Part B. Read-only; you write nothing (the orchestrator saves your final message verbatim under `docs/agent-runs/phase-13b/reviews/`).

Scope (uncommitted working tree): `modules/core/src/main/scala/org/scholarchain/core/config/{ConfigModel,ConfigSchema,ConfigValidator,ConfigResolver}.scala`, the core config tests (`LiveClientConfigSpec.scala` and the updated fixtures and specs listed in the B3 report), and the two services golden files `modules/services/src/test/resources/contract/{query-response-sync,explain-response}.json`.

Read: `work-orders/P13B-B3-domain-engineer.md`, `work-orders/P13B-B3-FOLLOW-01-service-engineer.md` (with amendment 1: the human's chat decision on `answerHash`), the reports `agent-reports/p13b-b3-domain-engineer-report.md`, `agent-reports/p13b-b3-follow-01-service-engineer-report.md`, `agent-reports/p13b-b3-follow-01-service-engineer-report-2.md`; `docs/agent-runs/phase-13b/human-gate-professor-approval-2026-11-17.md` condition 5; `docs/agent-runs/phase-13b/drafts/preparation.md` decisions 9-12; the Phase 12 Terraform env wiring (`infra/terraform/modules/runtime/main.tf` lines 342-370, `infra/terraform/envs/course/main.tf` around 175-185), read only.

Check at least: backwards compatibility (a Phase 12 config and env still load); the secret-ID fields hold identifiers only and nothing in core reads a secret; `modelEndpointSecretId` cannot hand one provider the other's key; the URL rule (no plain http beyond localhost/127.0.0.1; no userinfo); the queue env-name change (`SCHOLARCHAIN_QUEUES_*` replaces `EMBEDDING_QUEUE_URL`) and what Terraform must change; the dimension rule (256, equality with S3 Vectors); the design choices in the B3 ASSUMPTIONS (one `llmProvider`; recorded model IDs must equal called IDs; `null` means unset) and whether any of them is a hidden behaviour change; that the `withoutNulls` change has a fail-before test; that the golden-file diff is exactly the 9 digest-derived lines.

Bash: only your allowlisted read-only commands, one plain command per call; do not run sbt. Never run a Bash command containing "secret", "credentials" or ".key"; use Read for such files.

Report: verdict APPROVE, APPROVE WITH CONDITIONS, or REQUEST CHANGES; findings `P13B-R2-NN` with severity, file and line, owner, fix; then the report contract (STATUS ... NEXT GATE).
