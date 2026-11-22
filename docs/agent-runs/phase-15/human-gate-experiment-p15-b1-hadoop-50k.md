# Phase 15 experiment approval: p15-b1-hadoop-50k (Experiment B, stage 1 of 4, attempt 8)

approval: experiment
experiment-id: p15-b1-hadoop-50k
manifest: experiments/p15-b1-hadoop-50k/manifest.json
manifest-sha256: 668a9915b24f5a398b494658eacbca33d2e5ce43d93ef55d6f739bf28321e2f4
git-sha: 431a1a14abd1f4732744b5ee6a81eb0161f3ddd2
max-cost-usd: 0.76

## What this approves

`scripts/run-experiment.sh --manifest experiments/p15-b1-hadoop-50k/manifest.json --approval-record docs/agent-runs/phase-15/human-gate-experiment-p15-b1-hadoop-50k.md --execute`, run by me after the dry run passes.

- The manifest was updated in place and committed in `a630a3f` (P15-WO-44: `--attempt 8`, outputDir `raw-run-04`; reviewed, `reviews/P15-WO-44-code-reviewer.md`).
- Earlier raw outputs are kept:
  - `raw-run-01`: attempt 1, refused;
  - `raw-run-02`: attempt 6, EMR refused the fleet;
  - `raw-run-03`: attempt 7, SUCCEEDED, but superseded by the chain rule after the P15-WO-43 ER fix in `3bdbe31`.
- `next_record.py` reports no local use of `out/attempt-8/` (`verification/test-logs/preflight-wo44.txt`).
- git-sha `431a1a1` is as printed by `next_record.py`. B1 is the first stage, so stage_run's chain check starts from this commit; the deployed images are `3bdbe31`.
- max-cost-usd $0.76 = the manifest's `costBoundUsd`. B's total bound over B1-B4 is $6.36.
- The K=5 candidate cap is the policy deviation stated and accepted in `human-gate-pipeline-p15-b-hadoop.md`.

## My checks

- [x] The manifest sha256 above equals `shasum -a 256 experiments/p15-b1-hadoop-50k/manifest.json` at HEAD.
- [x] The pipeline record `human-gate-pipeline-p15-b-hadoop.md` (with `hadoop-max-candidates-per-member: 5`, `--attempt 8` in its text) is committed.
- [x] Running cost before this run + $0.76 stays below $25 minus the 30 % reserve.

Approved by:Kim Ngan Tran
Date:2026-11-22
