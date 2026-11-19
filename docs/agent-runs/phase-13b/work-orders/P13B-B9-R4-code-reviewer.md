# Work order P13B-B9 round 4: review of P13B-B4, P13B-B7-REPAIR-01 and P13B-B1-REPAIR-01 (code-reviewer)

Issued by: the orchestrator, 2026-11-18. Phase 13b Part B. Read-only; you write nothing.

Scope (uncommitted working tree):
- **B4** (storage-engineer): `modules/storage-api/**` and `modules/storage/**` changes. Work order `work-orders/P13B-B4-storage-engineer.md`; report `agent-reports/p13b-b4-storage-engineer-report.md`; check log `part-b/verification/p13b-b4-sbt-check.txt`.
- **B7-REPAIR-01** (infra-engineer): `scripts/rollback.sh`, tests, fakes, `mutants.sh`, `fail-before-terraform.sh`, READMEs, runtime and embedding-worker modules and tests, envs/course. Report `agent-reports/p13b-b7-repair-01-infra-engineer-report.md`; evidence `scripts/test/evidence/p13b-b7/` (SHA256SUMS). Close or keep open R3-01, R3-02, R3-05, R3-06 from `reviews/part-b-round-03-b2r-b7-code-reviewer.md`.
- **B1-REPAIR-01** (dependency-updater): the addendum in `reports/dependency-updates/aws-sdk-2.57.8.md` and `reports/dependency-updates/aws-sdk-2.57.8-osv/`. Report `agent-reports/p13b-b1-repair-01-dependency-updater-report.md`. Close or keep open R1-03.

Check at least, for B4: no test can reach a real AWS endpoint or the default identity chain (the stub/deployed guards, the MUnit-on-classpath refusal); SDK retries off and `load/Retry` used only for idempotent calls (and `StartLoaderJob` never retried blindly); conditional writes and their error mapping; secret hygiene (no value in `toString`, logs, errors, JSON); the P11-R4-01 fix (`acceptedAfter`, `ownLoadIds`, rule version `storage-loader/10`) is correct, backwards compatible with older ledger records, and has a real fail-before; the IAM list against the B7 Terraform policies (B4 found `s3vectors:GetIndex` missing for the loader role: confirm, and list any other mismatch); the in-memory implementations in storage-api main sources cannot be wired into the deployed composition by accident; `AwsAccess.Stub` exposing an SDK type in storage's public API (consequence for services and for R1-02).
For B7-REPAIR-01: the rollback batch-image check and the `allow-missing-batch-image` key semantics; the refusal regex; the evidence really is what it claims (spot-check a few files against SHA256SUMS with `ls`/`git` and Read).
For B1-REPAIR-01: the coverage now matches the resolved classpath; the shaded Jackson identification; the raw OSV files support the `{}` claims; and give your view on the `secretsmanager` query method (request-body file so no Bash command line names the artifact) against CLAUDE.md rule 7, as information for the human.

Bash: only your allowlisted read-only commands, one plain command per call; do not run sbt or terraform (rag-engineer's sbt is running). Never run a Bash command containing "secret", "credentials" or ".key"; use Read for such files.

Report: verdict; findings `P13B-R4-NN` with severity, file:line, owner, fix; earlier findings closed or open; report contract (STATUS ... NEXT GATE).
