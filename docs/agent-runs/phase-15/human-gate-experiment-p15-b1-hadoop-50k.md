# Phase 15 experiment approval: p15-b1-hadoop-50k (Experiment B, stage 1 of 4, attempt 7)

approval: experiment
experiment-id: p15-b1-hadoop-50k
manifest: experiments/p15-b1-hadoop-50k/manifest.json
manifest-sha256: 94476de9af23df037ef7b3921aa1c450b5249a242897ecc9955a51751cee1e20
git-sha: c0477e1003d776a99280138e9c2bb184658fc019
max-cost-usd: 0.76

## What this approves

`scripts/run-experiment.sh --manifest experiments/p15-b1-hadoop-50k/manifest.json --approval-record docs/agent-runs/phase-15/human-gate-experiment-p15-b1-hadoop-50k.md --execute`, run by me after the dry run passes.

- Manifest updated in place and committed in `a64c4ac` (P15-WO-40c: `--attempt 7`, outputDir `raw-run-03`; reviewed, `reviews/P15-WO-42-40c-code-reviewer.md`). Attempt 1 was refused before any AWS write (the attempt-keyed output root `out/attempt-1/` was used by Experiment A; raw output `raw-run-01`); attempt 6 failed at EMR cluster creation on a zero-target Spot task fleet, no cluster, no cost (raw output `raw-run-02`; fixed in P15-WO-42). `next_record.py` reports no local use of `out/attempt-7/`.
- git-sha `c0477e1` as printed by `next_record.py`; it differs from the deployed `a64c4ac` only under `docs/agent-runs/`.
- max-cost-usd $0.76 = the manifest's `costBoundUsd`. B's total bound over B1-B4 is $6.36.
- The K=5 candidate cap is the policy deviation stated and accepted in `human-gate-pipeline-p15-b-hadoop.md`.

## My checks

- [x] The manifest sha256 above equals `shasum -a 256 experiments/p15-b1-hadoop-50k/manifest.json` at HEAD.
- [x] The pipeline record `human-gate-pipeline-p15-b-hadoop.md` (with `hadoop-max-candidates-per-member: 5`, `--attempt 7` in its text) is committed.
- [x] Running cost before this run + $0.76 stays below $25 minus the 30 % reserve.

Approved by:Kim Ngan Tran
Date:2026-11-22
