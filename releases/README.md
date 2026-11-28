# Releases

Nothing is deployed now. The Terraform state held 0 resources after the Phase 15 and Phase 16 cleanups ([inventory 15](../docs/agent-runs/phase-15/verification/inventory-after-cleanup/README.md), [inventory 16](../docs/agent-runs/phase-16/verification/inventory-cleanup/README.md)).

| File | What it is |
|---|---|
| [`release-manifest.json`](release-manifest.json) | The submission manifest (Phase 17, P17-WO-10 and P17-WO-10b). It keeps apart the release commit, the last deployed revision, the 14 recorded applies, the measured revisions, the Phase 14 release, the final state, and a local package that was never pushed. It also lists dataset snapshots, run IDs, prompt and model versions, test counts and artifact checksums. |
| [`course-54260c8.json`](course-54260c8.json) | The Phase 14 release record (2026-11-19, sample data). Kept unchanged. Its deployment report is [here](../reports/deployments/phase-14-course-2026-11-19.md). |

How to read the manifest:

- Every value names its source file. `"not recorded"` means that no repository file holds it, and `notRecorded` lists all of them.
- An abbreviated value is marked `"abbreviated": true`, and `abbreviatedValues` lists the two that remain.
- The full image digests and plan checksums of the applies are copied from [`deployment-digests.tsv`](../docs/agent-runs/phase-17/verification/deployment-digests.tsv). The orchestrator saved that file, read-only, from the local deployment records in the gitignored `target/` directory.
- `localPackage` holds local image IDs, not registry digests. It was built at `ad262f3`.
- `tests.final` holds the final test run at `b84f7ba` (P17-WO-09) in three parts: attempt 1 (failed), attempt 2 (passed) and `scripts/check.sh` (passed). The human sets the final commit and the tag after that.

The folder belongs to `deploy-engineer` ([ownership map](../docs/agents.md)).
