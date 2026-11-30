# P17-RD-WO-07 (deploy-engineer): deployment execution report and release record for the Phase 17 redeploy

Orchestrator, 2026-11-30. Offline only: the stack was torn down on 2026-11-30. You write reports from committed evidence; you run NO script and make NO AWS call (every `--execute` was run by the human). Read `P17-COMMON-rules.md`; its rules apply.

## Evidence (read)

- `docs/agent-runs/phase-17/run-status.md`, section "Phase 17 redeploy, 2026-11-29 to 2026-11-30": every step, time, plan hash, task-definition revision, failure and recovery.
- Signed records in `docs/agent-runs/phase-17/`: `human-gate-deploy-bootstrap-da9fe95.md`, `-deploy-full-188caf2.md`, `-batch-loader-p17.md`, `-batch-loader-p17-a2.md`, `-deploy-image-da9fe95.md`, `-rollback-course-188caf2.md`, `-rollback-course-da9fe95.md`, `-cleanup-course-2026-11-29.md`.
- Redacted run output in `docs/agent-runs/phase-17/verification/p17-redeploy/`: `plan-bootstrap-da9fe95/`, `plan-full-188caf2/` (with `plan-review.md`), `plan-image-da9fe95/`, `cleanup-list-20261129T101236Z/`, and `live/` (deployment.json of `course-20261129T093130Z` and `course-20261129T102542Z`; the apply summary of the failed full deploy `course-20261129T093943Z`; `rollbacks/*/rollback.json` and `no-drift.log`; `smoke/*/` bodies of the three smoke runs; `batch-tasks/*/batch-task.json`; `describe-services-20261129T1032Z.txt`; the inventories before and after cleanup; the cleanup summaries; `terraform-state-after-cleanup.txt`).
- Your earlier report and record: `reports/deployments/phase-14-course-2026-11-19.md`, `releases/release-manifest.json`, `releases/README.md`, `releases/course-54260c8.json`.

## Deliverable (your paths only: `reports/deployments/**`, `releases/**`)

1. `reports/deployments/phase-17-course-2026-11-29.md`, the same structure as the Phase 14 report: environment and window (bootstrap 2026-11-29T09:31:30Z to cleanup finished 2026-11-30 about 06:47Z); every deployment, the failed graph deploy and its recovery by the image-only deploy, the loader runs (attempt 1 INCOMPLETE exit 5, attempt 2 SUCCEEDED), the live rollback to `188caf2` and the roll forward to `da9fe95` with the no-drift check and the smoke test after each, the three ECS services seen live (`describe-services`), the cleanup (251 destroyed, state 0) and the inventories (259 before, 154 after, every remaining entry explained in `run-status.md`). Each statement links to its record or evidence file. Image digests: only those that the committed `deployment.json` or `rollback.json` files state; do not invent any.
2. `releases/release-manifest.json` and, if your Phase 14 pattern calls for it, a release record `releases/course-da9fe95.json`: record that commit `da9fe95` was deployed live (with deployment IDs, plan hashes, task-definition revisions and the digests from the committed files), the rollback evidence, and the teardown. Change the existing `"deployed": "no: ..."` statement only to what the evidence shows; keep earlier entries as they are. Keep the JSON valid (check with `python3 -I -m json.tool`).
3. No account ID, e-mail address or home path in anything you write.

End with the report contract and the exact list of files created or modified.
