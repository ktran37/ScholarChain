# Phase 15 experiment approval: p15-e-retrieval-modes-r2 (Experiment E, retrieval modes on A's data)

approval: experiment
experiment-id: p15-e-retrieval-modes-r2
manifest: experiments/p15-e-retrieval-modes-r2/manifest.json
manifest-sha256: ab805dd40015cbd65052417627148171d18b269e6b43249e29721701029b6142
git-sha: d13177e5f011cd08244796a6f5b05597b58c9db2
max-cost-usd: 0.68

## What this approves

`scripts/run-experiment.sh --manifest experiments/p15-e-retrieval-modes-r2/manifest.json --approval-record docs/agent-runs/phase-15/human-gate-experiment-p15-e-retrieval-modes-r2.md --execute`, run by me with `SC_API_AUTH_HEADER_FILE` set, after the dry run passes. One client, 42 questions (query set sha256 `3bb3126e5ea319f8eb79b32786159b2c5b6f2b7fd2b033257d1ef0230a0ec5e5`, rule experiment-queryset/5), each run in graph-only, S3-Vectors-only and fused retrieval, against the deployed stack (`a5be899`) serving Experiment A's run `run-f0ef773361c316dad065439b2b9875f1`.

- Manifest committed in `d13177e` (P15-WO-37/37a-d, reviewed with conditions, all cleared or fixed: `reviews/P15-WO-37-code-reviewer.md`); the code change is under `experiments/**` and `load-tests/**` only, no deploy.
- Cost: expected about $0.24 (42 x $0.005637 audited per query); counter-estimated model budget $0.66, which tolerates 3 queries settled at the $0.11 worst case; cost bound $0.68 = the manifest's `costBoundUsd`. The call-log list-price estimate is reported beside it (not a bill).
- Limitations I accept: vectors-only and fused scores cover only the 1,000 loaded vectors (3.45 % of 28,976 summaries; v01-v06 target loaded works); ranking and topic questions abstain on this data (documented in P15-WO-36); E-r1 will not be run.

## My checks

- [x] The manifest sha256 above equals `shasum -a 256 experiments/p15-e-retrieval-modes-r2/manifest.json` at HEAD.
- [x] `target/` still holds A's loader outputs and the vector listing (`b40e8031…`).
- [x] Running cost before this run + $0.68 stays below $25 minus the 30% reserve.

Approved by: Kim Ngan Tran
Date:2026-11-21
