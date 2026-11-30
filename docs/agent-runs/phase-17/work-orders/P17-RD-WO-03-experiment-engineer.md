# P17-RD-WO-03 (experiment-engineer): retry manifest p17-g-elasticity-r1

Orchestrator, 2026-11-29, about 11:05Z. Live window open (latest end 15:31Z); keep this small.

## What happened

`p17-g-elasticity` (commit `1a60680`, record `docs/agent-runs/phase-17/human-gate-experiment-p17-g-elasticity.md`) ran from 10:49:55Z with a STALE `SC_API_AUTH_HEADER_FILE` (written 2026-11-21 for the Phase 15 stack; the human skipped `scripts/write-api-auth-header.sh`). Every one of 15,017 requests got HTTP 401 (11 real-query POSTs among them, refused before any workflow, so no model cost). The human stopped the runner with Ctrl-C at about 11:01Z; the load child processes kept running and the orchestrator sent them SIGTERM by process ID at 11:01:33Z; the load sealed its raw output (`target/experiments/p17-g-elasticity/raw-run-01/`, summary.json, SHA256SUMS). Both services stayed at 1 task. The attempt is a failed attempt, kept as is.

## Deliverable (your paths only)

1. `experiments/p17-g-elasticity-r1/manifest.json`: the same experiment, the same command, load, bounds and query set as `experiments/p17-g-elasticity/manifest.json`, with only: `id` `p17-g-elasticity-r1`; a new `outputDir` (`target/experiments/p17-g-elasticity-r1/raw-run-01`); `resourceLimits.retryOf` `p17-g-elasticity` and `resourceLimits.retryReason` (the facts above, briefly); the description adjusted if it names the id. Follow the Phase 15 retry pattern (for example `experiments/p15-d-query-load-r1/manifest.json` `retryOf`/`retryReason`). The original manifest stays unchanged.
2. Recommended, ONLY if it is a small, well-tested change: make `load-tests/elasticity_load.py` fail fast when authentication fails, so a wrong header cannot burn a run: if the first authenticated request of the run (or N consecutive authenticated requests, N small) returns 401 or 403, stop before the burst with a clear message and a non-zero exit, writing the raw output and summary as now. Add a test (fake server returning 401) that fails before and passes after, and a mutant if the mutation harness covers the load. If you do this, the r1 manifest cites the rule change. If it is not small, skip it and say so.
3. Tests: whatever makes `experiments/tests/run_tests.sh` and `test_manifests.py` cover the new manifest (schema, bounds, query-set pin, code citations), plus item 2's test if done. Run `experiments/tests/run_tests.sh` and the mutants for any changed code, and paste the real output lines.

## Rules

Main checkout `the repository root`, only `experiments/**` and `load-tests/**`, Write and Edit tools. No commit, no stash, no AWS, no network, no secret. Long commands in the foreground. End with the report contract, the new manifest sha256, and the exact list of files created or modified.
