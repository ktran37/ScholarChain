# Work order P13B-B7-FOLLOW-02: batch arguments, worker command, vector widget, smoke test, worker count, stale text (infra-engineer)

Issued by: the orchestrator, 2026-11-18. Phase 13b Part B. Sources: `agent-reports/p13b-b6-service-engineer-report.md` ("Main classes and arguments", "Log groups", RISKS, BLOCKED-ON OWNER infra-engineer); `reviews/part-b-round-06-repairs-code-reviewer.md` (P13B-R6-01, R6-02); B7 item 9 (left as a TODO). All limits and host rules of `work-orders/P13B-B7-infra-engineer.md` apply: $0, **no AWS call of any kind**, no sbt, territory `infra/terraform/**` and `scripts/**`, one plain Bash command per call, no Bash command containing "secret", "credentials" or ".key".

## Changes

1. **`check_family_args`** in `scripts/run-batch-task.sh`: enforce the exact per-family argument lists from the B6 report (`loader --snapshot S --run-id R [--max-vectors 1..100000] [--max-seconds 1..86400]`; `embedding` is refused for the one-off task because it runs only in the worker service (B7: the one-off role cannot receive from the queue); `entity-resolution --snapshot S --run-id R [--max-pairs 1..10000] [--max-seconds 1..86400]`), `--name value` pairs each at most once, the identifier pattern `^[A-Za-z0-9][A-Za-z0-9._:-]{0,127}$`. Tests and mutants. Note that `entity-resolution` currently exits 6 (REFUSED, held-out firewall not yet available) by design.
2. **`embedding_worker_command`**: set the worker's default command to `["embedding", "--max-receives", <n>, "--max-messages", <n>, ...]` with conservative course values (your call, stated with the cost reasoning), so a scaled worker no longer crash-loops (R3-04 c).
3. **R6-01 (orchestrator proposal; the human confirms at the gate):** default `max_workers = 1` so the one-worker contract (R5-09) holds; README note as a gate decision with the revert path.
4. **Vector widget:** the vector-call widget queries all log groups that write `vector_call` lines (services, loader, embedding-worker), multi-SOURCE like the model widget, grouped by index, operation, outcome. Asserts.
5. **`scripts/smoke-test.sh`:** a deployed `POST /v1/query` may now answer 202 (mode async) and must then poll the job until it finishes or a bound expires (B6 R6-05 hand-off). Tests with the fakes.
6. **R6-02 (LOW):** correct the stale text: `model-call-log-v1` → `model-call-log-v2` in `infra/terraform/README.md` and the observability comments; the README "LLM usage" row now that `model-price-table/2` prices voyage-4-lite ($0.02/M; ledger is an upper bound); the "Model output budget" row cites `prompts/models/models-v2.md`.

## Verification and report

`terraform fmt -check -recursive`, `terraform validate` in `envs/course`, `scripts/test/test-terraform-offline.sh`, `scripts/test/run-all.sh`, offline trivy, `shellcheck -x` on changed scripts, mutants for each new rule; evidence under `scripts/test/evidence/p13b-b7-follow-02/` with SHA256SUMS (check for real account IDs or ARNs first). Report contract (STATUS ... NEXT GATE), FIXED / NOT FIXED per item, expected extra plan changes, real output and exit codes.
