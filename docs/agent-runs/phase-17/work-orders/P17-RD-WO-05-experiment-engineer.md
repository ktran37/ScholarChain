# P17-RD-WO-05 (experiment-engineer): derived tables and plots for experiment G

Orchestrator, 2026-11-30. Offline only. The stack was torn down on 2026-11-30 (`run-status.md`, "Phase 17 redeploy"). Read `P17-COMMON-rules.md`; its rules apply.

## Input (read only; never write into it)

- Raw output of the successful run: `target/experiments/p17-g-elasticity-r1/raw-run-01/` (runner directory `target/experiments/p17-g-elasticity-r1/20261129T112545Z/`). Redacted committed copy, value-equal: `docs/agent-runs/phase-17/verification/experiments/p17-g-elasticity-r1/raw-run-01/`.
- Failed attempt 1 (every request HTTP 401; stale API token): `target/experiments/p17-g-elasticity/raw-run-01/`, redacted copy `docs/agent-runs/phase-17/verification/experiments/p17-g-elasticity/raw-run-01/`.
- Files: `phases.jsonl` (baseline 180 s, burst 600 s with graph steps 2, 4, 8 clients, low 1200 s, collection 300 s), `service-samples.jsonl` (desired, running, pending for `services` and `graph`, every 60 s), `requests.jsonl` (one line per request: at, endedAt, service, route, phase, status, latencyMs, ...), `aws/api-scaling-activities.json`, `aws/graph-scaling-activities.json`, `aws/cloudwatch-metrics.json`, `summary.json`, `counters.json`.

## Deliverable (your paths only: `experiments/**`)

1. A derivation script under `experiments/derive/` (your choice of name, for example `derive_g.py`), offline, standard library only, the same style as `derive_tables.py` (hand-written SVG, no plotting library). Run it on the r1 raw directory with output to `target/derived-g/p17-g-elasticity-r1/`, and on the failed attempt with output to `target/derived-g/p17-g-elasticity/`. Output file names, fixed (the documentation work order cites them):
   - `tasks.csv` and `tasks.svg`: desired and running task count over time for the API service (`services`) and the graph service (`graph`), with the phase boundaries from `phases.jsonl` and each Successful scaling activity time marked.
   - `per-minute.csv` and `latency.svg`: per minute and per service: request count, p50 and p95 latency, and the count of non-2xx responses.
   - `phases.csv`: per phase and per service: requests, requests per minute, p50, p95, p99 latency, error rate.
   - `cpu.csv` and `cpu.svg`, if `aws/cloudwatch-metrics.json` holds ECS CPUUtilization for both services: average CPU per minute, with the graph service's 60 % target line. If it does not, say so and skip these two.
   Every number must be computed from the raw files. Each CSV names its source file and the rule version in a header comment or a sidecar `SOURCES.json`.
2. A check that the derived numbers agree with what the run already recorded: the scale-out at 11:34:38Z (1 -> 3), the scale-ins at 11:56:26Z (3 -> 2) and 11:59:26Z (2 -> 1) from `aws/api-scaling-activities.json`; the burst API requests per minute about 246.7 and p95 248 ms, the graph burst requests 12,823 and p95 403 ms (from `summary.json`). If a derived number differs from `summary.json`, report it; do not adjust either.
3. Tests in `experiments/tests/` (a new test file) on small fixtures: each output, the phase split, percentiles, the scaling marks, and a failed-attempt input (all 401). They fail before the script exists and pass after. Add mutants to `experiments/tests/mutants.py` if the harness covers derive scripts (it covers `derive_tables.py`; follow that). Run `experiments/tests/run_tests.sh` (full) and the new mutants; paste the real result lines.
4. The `experiments/README.md` row for G: link the derived outputs as `docs/agent-runs/phase-17/verification/derived/p17-g-elasticity-r1/` and `.../p17-g-elasticity/` (the orchestrator copies `target/derived-g/*` there after review).

## Rules

Main checkout (the repository root), only `experiments/**`, Write and Edit tools. No commit, no stash, no AWS, no network, no secret, no change to `load-tests/**` or to any manifest. Do not write under `docs/`. Long commands in the foreground. End with the report contract, the exact list of files created or modified, the sha256 of each new file, and the derived output listing.
