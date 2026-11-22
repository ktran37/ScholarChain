# Phase 15 experiment approval: p15-d-query-load-r1 (Experiment D, query load on A's data)

approval: experiment
experiment-id: p15-d-query-load-r1
manifest: experiments/p15-d-query-load-r1/manifest.json
manifest-sha256: 2e04203b265e0f90f2907b4047aa1bcaf7eba5755b8ea8775f2bb38bb6b5eb3c
git-sha: d13177e5f011cd08244796a6f5b05597b58c9db2
max-cost-usd: 2.50

## What this approves

`scripts/run-experiment.sh --manifest experiments/p15-d-query-load-r1/manifest.json --approval-record docs/agent-runs/phase-15/human-gate-experiment-p15-d-query-load-r1.md --execute`, run by me with `SC_API_AUTH_HEADER_FILE` set, at least 10 minutes after E-r2 ends, after the dry run passes. Four concurrency levels 1, 3, 5 and 10 clients (154 queries in all) over the 24 graph-style questions of E's query set, against the deployed stack (`a5be899`, one ECS service, 1 to 3 tasks, target tracking on requests per target).

- Manifest committed in `d13177e` (reviewed with conditions, all cleared or fixed).
- Cost: expected about $0.87; counter-estimated model budget $2.40, which tolerates about 4 worst-case settles; cost bound $2.50 = the manifest's `costBoundUsd`.
- **Deviation I accept (review condition C2):** the levels are 1, 3, 5 and 10, not "1, 10, 50, and 100" (README Phase 15 allows "adjusted for budget"): each in-flight query reserves the $0.11 worst case, and the service holds at most 3 tasks x 4 workflows, so 50 or 100 clients would mostly measure queueing. Expected: a scale-out is plausible at 10 clients (partly driven by D's own job polling, recorded); saturation (429) and scale-in are not expected inside D's window. The final report's limitations section states this.

## My checks

- [x] The manifest sha256 above equals `shasum -a 256 experiments/p15-d-query-load-r1/manifest.json` at HEAD.
- [x] E-r2 has ended at least 10 minutes before I start D-r1.
- [x] Running cost before this run + $2.50 stays below $25 minus the 30% reserve.

Approved by:Kim Ngan Tran
Date:2026-11-21
