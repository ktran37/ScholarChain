# Work order P13B-B9 round 3: re-review of P13B-B2-REPAIR-01 and review of P13B-B7 (code-reviewer)

Issued by: the orchestrator, 2026-11-18. Phase 13b Part B. Read-only; you write nothing.

Scope (uncommitted working tree):
- B2-REPAIR-01: `project/ClasspathFence.scala`, `build.sbt`, `project/src/test/scala/VersionLedgerSpec.scala`, `docker/batch/Dockerfile`. Report: `docs/agent-runs/phase-13b/agent-reports/p13b-b2-repair-01-build-engineer-report.md`. Close or keep open R1-04, R1-05, R1-06, R1-07, R1-08 from `reviews/part-b-round-01-b1-b2-code-reviewer.md`. Check log: `docs/agent-runs/phase-13b/part-b/verification/p13b-b2-repair-01-sbt-check.txt`.
- B7: everything under `infra/terraform/**` and `scripts/**` in `git status`. Work order `work-orders/P13B-B7-infra-engineer.md`; report `agent-reports/p13b-b7-infra-engineer-report.md`; the finding it implements, R2-01 in `reviews/part-b-round-02-b3-code-reviewer.md`.

Check at least: the fence and source scan cannot pass vacuously; the batch ENTRYPOINT and the B7 `[family] + args` contract agree end to end (Dockerfile, state machine input check, `run-batch-task.sh`, task definitions, embedding-worker command); per-task env and Secrets Manager grants agree and come from one map; no deployment can set endpoint overrides, base URLs or localhost URLs; the deployer role change (ECR push on the batch repository) is the minimum needed; `package.sh` manifest v2 and `deploy.sh` refusal of v1 manifests, and what that means for rollback to a pre-B7 SHA; the offline tests really make no AWS call (mock provider) and the fail-before evidence is credible; nothing in B7 applies, plans against AWS or changes state outside the repository.

Bash: only your allowlisted read-only commands, one plain command per call; do not run sbt or terraform. Never run a Bash command containing "secret", "credentials" or ".key"; use Read for such files.

Report: verdict; findings `P13B-R3-NN` with severity, file:line, owner, fix; the R1 findings closed or open; report contract (STATUS ... NEXT GATE).
