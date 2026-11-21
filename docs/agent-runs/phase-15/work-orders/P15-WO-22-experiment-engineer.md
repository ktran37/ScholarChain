# P15-WO-22 experiment-engineer: A1-A4 attempt-2 retry manifests (live-day repair)

Owner: experiment-engineer. Routed by the orchestrator on 2026-11-21 on the human's decision "Yes, fix and restart" (saved after the fact from the brief sent inline; review finding 5).

Situation: A1 (attempt 1) SUCCEEDED; A2 FAILED at start (ER task exit 4, embedding model and provider disagreed). The Terraform fix P15-WO-21a is outside `docs/agent-runs/` and changes a compared Terraform output, so per `experiments/README.md` "Retry procedure (A and B)" A restarts from A1 with `--attempt 2` under `snapshot-2026-11-20` (nothing loaded).

Task (offline; no AWS call, no sbt; write only under `experiments/**`):
1. Add `experiments/p15-a1-hadoop-10k-r2/`, `p15-a2-er-10k-r2/`, `p15-a3-spark-10k-r2/`, `p15-a4-loader-10k-r2/` manifests: `--attempt 2`, new outputDirs `target/experiments/<id>/raw-run-01`, `--previous`/`--previous-id` chained to the r2 outputs, new `--record` names (`human-gate-pipeline-p15-a-hadoop-r2.md`, `human-gate-batch-p15-a-er-r2.md`, `human-gate-pipeline-p15-a-spark-r2.md`, `human-gate-batch-p15-a-loader-r2.md`); Region, cost, wall-clock, query bounds and the vector-cap share unchanged; no existing manifest modified, deleted or renamed.
2. Verify with the experiment test suite (retry rule) and the runner's schema check; show the output.
3. Report per manifest path, sha256, diff against the canonical, the records to sign, and the commit order.

Result: `agent-reports/P15-WO-22-experiment-engineer.md`.
