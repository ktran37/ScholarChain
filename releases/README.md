# Releases

Nothing is deployed now. The Terraform state held 0 resources after the Phase 15 and Phase 16 cleanups ([inventory 15](../docs/agent-runs/phase-15/verification/inventory-after-cleanup/README.md), [inventory 16](../docs/agent-runs/phase-16/verification/inventory-cleanup/README.md)). It also held 0 after the Phase 17 teardown ([state list after cleanup](../docs/agent-runs/phase-17/verification/p17-redeploy/live/terraform-state-after-cleanup.txt), empty).

Phase 17 redeploy, 2026-11-29 to 2026-11-30. Commit `da9fe95` was deployed live. It was rolled back to `188caf2` and rolled forward to `da9fe95`, with a passing smoke test after each step. On 2026-11-30 the stack was torn down: 251 resources destroyed, state 0. The [deployment report](../reports/deployments/phase-17-course-2026-11-29.md) covers the details.

| File | What it is |
|---|---|
| [`release-manifest.json`](release-manifest.json) | The submission manifest (Phase 17, P17-WO-10 and P17-WO-10b; the Phase 17 redeploy was added by P17-RD-WO-07). It keeps apart the release commit, the last deployed revision before the redeploy, the 14 recorded applies, the measured revisions, the Phase 14 release, the Phase 17 redeploy (`phase17Redeploy`), the final state, and a local package that was never pushed. It also lists dataset snapshots, run IDs, prompt and model versions, test counts and artifact checksums. |
| [`course-da9fe95.json`](course-da9fe95.json) | The Phase 17 release record (2026-11-29 to 2026-11-30, sample data). It holds the image-only deploy of `da9fe95` and the two applies before it, the loader runs, the three smoke runs, the live rollback and roll forward, and the teardown. Its deployment report is [here](../reports/deployments/phase-17-course-2026-11-29.md). |
| [`course-54260c8.json`](course-54260c8.json) | The Phase 14 release record (2026-11-19, sample data). Kept unchanged. Its deployment report is [here](../reports/deployments/phase-14-course-2026-11-19.md). |

How to read the manifest:

- Every value names its source file. `"not recorded"` means that no repository file holds it, and `notRecorded` lists all of them.
- An abbreviated value is marked `"abbreviated": true`, and `abbreviatedValues` lists the two that remain.
- The full image digests and plan checksums of the applies are copied from [`deployment-digests.tsv`](../docs/agent-runs/phase-17/verification/deployment-digests.tsv). The orchestrator saved that file, read-only, from the local deployment records in the gitignored `target/` directory.
- `lastDeployed` still points at Phase 15 (`c7886db`). It was written on 2026-11-24 and kept unchanged. The `phase17Redeploy` label says that `phase17Redeploy` holds the last live deployment of the project (`da9fe95`), and that `lastDeployed` is the last deployment before it.
- `phase17Redeploy` takes its image digests only from the committed `deployment.json` and `rollback.json` copies in [`p17-redeploy/live/`](../docs/agent-runs/phase-17/verification/p17-redeploy/live/).
- `localPackage` holds local image IDs, not registry digests. It was built at `ad262f3`.
- `tests.final` holds the final test run at `b84f7ba` (P17-WO-09) in three parts: attempt 1 (failed), attempt 2 (passed) and `scripts/check.sh` (passed). The human sets the final commit and the tag after that.

The folder belongs to `deploy-engineer` ([ownership map](../docs/agents.md)).
