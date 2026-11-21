# P15-WO-22 experiment-engineer report (condensed by the orchestrator, 2026-11-21)

STATUS DONE, no guard block. Four ADDED retry manifests (canonical manifests unchanged):
- `experiments/p15-a1-hadoop-10k-r2/manifest.json` sha256 `a7743ff87de4a3fe3e62bc8da08da1cdceee7265ed520610b75f305329854c59`
- `experiments/p15-a2-er-10k-r2/manifest.json` sha256 `34aaac6ff4b5766c404701face2aea0160f871e798db453ff77d41709517c26d`
- `experiments/p15-a3-spark-10k-r2/manifest.json` sha256 `941af30388dc400148fe55b54ec629e8cc121975741289a74c510b0b47d8a457`
- `experiments/p15-a4-loader-10k-r2/manifest.json` sha256 `abe0079251cf0871ae1a5faa822485d4aa325eb061603d90431cc6e25c21c895`

Diff against canonical: id `-r2`; outputDir and metricLocations[0] `target/experiments/<id>-r2/raw-run-01`; `--attempt 2`; `--record` and `resourceLimits.approvalRecordStage` -> `human-gate-pipeline-p15-a-hadoop-r2.md`, `human-gate-batch-p15-a-er-r2.md`, `human-gate-pipeline-p15-a-spark-r2.md`, `human-gate-batch-p15-a-loader-r2.md`; A2-A4 `--previous`/`--previous-id`/`previousStage` chained to the r2 outputs; `resourceLimits.attempt` 2; added `retryOf`, `retryReason`. Unchanged: Region, cost bounds (0.45/0.45/0.45/0.25), wall clock, queries, snapshot `snapshot-2026-11-20`, fixed capacity 2, A4 vector cap 1000.

Tests: `experiments/tests/test_retry.py` sandboxes now copy canonical manifests only (6 FileExistsError errors before; assertions unchanged); new `experiments/tests/test_retry_a_r2.py` (7 tests: schema, diff limits, chain, records, vector cap, parse_args, retry_rule_problems refuses them if added between stages). `experiments/tests/run_tests.sh --mutants`: "Ran 126 tests ... OK"; "mutants: 59; killed: 59". Attempt-claim ledger: only attempt-1 exists for the snapshot.

Commit order: the four manifests and both test files in HEAD before A1-r2; the infra fix applied before A1-r2; for stage_run one commit or two is the same; deploy.sh refuses a commit outside `docs/agent-runs/` between the plan and the deploy, so the manifests go in the same commit as the infra fix (or before the plan).

Risks flagged: (1) inside the attempt-2 chain no single-stage retry is possible (a later failure means a full attempt-3 restart); (2) `RETRY_SUFFIX_RE` accepts `-r2-r2` compared with the r2 manifest, unlike the README. Neither changed.
