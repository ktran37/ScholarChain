# Work order P13B-B7-FOLLOW-03: batch stop margin, smoke-test bound, text fixes (infra-engineer)

Issued by: the orchestrator, 2026-11-18. Phase 13b Part B. Source: `reviews/part-b-round-08-repairs-code-reviewer.md` findings P13B-R8-01, R8-02, R8-03, R8-04, R8-07 (Problem 1). All limits and host rules of `work-orders/P13B-B7-infra-engineer.md` apply: $0, **no AWS call of any kind**, no sbt, territory `infra/terraform/**` and `scripts/**`, one plain Bash command per call, no Bash command containing "secret", "credentials" or ".key".

**Timing rule (new):** run this order only when no `sbt check` is running (the orchestrator starts it between gates): services tests read `infra/terraform/modules/observability/main.tf`.

## Changes

1. **R8-01.** In `scripts/run-batch-task.sh`, make BatchMain's `--max-seconds` always at least 120 s below the state machine's `maxSeconds` (`--max-minutes × 60`): refuse a larger value, and insert `--max-seconds <maxSeconds − 120>` when it is absent, so BatchMain's own TIMEOUT (which writes the `batch_run` summary with provenance) fires before StopTask. Tests and mutants. Document the margin.
2. **R8-02.** In `scripts/smoke-test.sh` default `--job-max-seconds` to 420 (the deployed job deadline is now `min(600 s, max(4 × sync, 3 × requestTimeoutMs))` = 360 s at the course values, plus margin) and correct the rationale text there and in `scripts/README.md`; adjust fixtures.
3. **R8-03 (NIT).** Correct the comment in `envs/course/main.tf` (around 257-259): at `--max-seconds` BatchMain exits 7 (TIMEOUT), not 0; ECS restarts the task either way.
4. **R8-04 (NIT).** Remove `status` from the `vector_call` field list in the `modules/observability/main.tf` comment (lines 69-70). Do not change the query text.
5. **R8-07 Problem 1.** In `infra/terraform/README.md`, the "Model output budget" gate row also states the derived deployed job deadline (360 s at 120 s request timeout and 15 s sync deadline; human decision of 2026-11-18) so the two are read together.

## Verification and report

`terraform fmt -check -recursive`, `terraform validate` in `envs/course`, `scripts/test/test-terraform-offline.sh`, `scripts/test/run-all.sh`, `shellcheck -x` on changed scripts, mutants for items 1 and 2; evidence under `scripts/test/evidence/p13b-b7-follow-03/` with SHA256SUMS (check for real account IDs first). Report contract (STATUS ... NEXT GATE).
