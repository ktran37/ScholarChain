# Phase 17 redeploy experiment approval: p17-g-elasticity (API and graph scale-out and scale-in)

approval: experiment
experiment-id: p17-g-elasticity
manifest: experiments/p17-g-elasticity/manifest.json
manifest-sha256: aca798c044947fbb6416e5fb4326f1dd8a6577c2b688d28527997c22b56cca36
git-sha: 1a60680a11eab4fbaa1a5e02706b11c16d9950f7
max-cost-usd: 0.75

## What this approves

One run of `scripts/run-experiment.sh --manifest experiments/p17-g-elasticity/manifest.json --approval-record docs/agent-runs/phase-17/human-gate-experiment-p17-g-elasticity.md --execute`, goal 3 of the redeploy (deduction "No measured elasticity"; Phase 15 Experiment D never scaled the API out). Design D3 of `docs/agent-runs/phase-17/redeploy-plan.md` (section 5, step 14), approved in chat on 2026-11-29. Code: experiment-engineer P17-RD-WO-01, commit `1a60680` (8 files); code-reviewer P17-RD-WO-02 APPROVE WITH CONDITIONS, conditions C1 to C4 met (below).

- Phases: baseline 180 s, burst 600 s, low 1,200 s, collection 300 s plus a 300 s reserve (2,580 s; wall-clock bound 2,700 s).
- API load: evidence reads, explain reads and Idempotency-Key replays of answers already stored (no model call), about 240 requests per minute in the burst, through CloudFront to the API service (target 60 per task per minute, 1 to 3 tasks).
- Graph load: `GET /v1/graph/nodes/{id}` and `/neighbors` over the loaded researcher IDs, 2, 4 then 8 clients, at most 40 requests per second, to the graph service (CPU target 60 %, 1 to 2 tasks).
- Low phase: API about 10 per minute and graph at most 1 per second, so target tracking can scale both back in before the demonstration.
- Collected read-only (`scholarchain-readonly`): describe-services samples of both services every 60 s, CloudWatch CPU, memory and LiveTaskCount per service, per target group RequestCountPerTarget, RequestCount, TargetResponseTime p50/p95/p99 and 5xx, scaling activities in the window, model cost from the explain counters and the call log.
- Stop rules (per service, sliding 60 s): 5xx above 5 %, 429 above 20 %, or p95 above 5 s for 120 s end the burst early.

## LLM spend (review condition C4)

At most 12 real `POST /v1/query` with new keys, **plus at most 1 possible replay workflow**: a replay whose key record is missing would start a workflow; it is charged the worst case from a standing reserve, counted as `possibleWorkflowsFromReplays` (not in `totalQueries`), and stops all replays (code-reviewer finding 4; by code reading unlikely, keys live 24 h). Cost gate: each query reserves the worst case $0.11 before its POST and settles at the explain counters; model budget $0.60. Model spend can therefore not pass $0.60, and 13 workflows at most can run. With this run the window's total is at most 3 + 12 + 1 = 16 of the 30 real queries planned.

## Cost

Model: expected 12 x $0.0056 (audited) = $0.07, bounded at $0.60 (Claude Haiku 5.5 $0.10/M input, $0.50/M output, https://platform.claude.com/docs/en/about-claude/pricing). AWS: up to 2 extra API tasks and 1 extra graph task for under 1 hour ($0.0167/h each with IPv4, https://aws.amazon.com/fargate/pricing/), about 3k DynamoDB reads ($0.125/M), about 15k CloudFront requests inside the always-free 10M, Neptune I/O ($0.20/M), CloudWatch reads: about $0.05. Estimate $0.12; maximum accepted $0.75 = the manifest's costBoundUsd.

## Review conditions

- [x] C1 provenance: the plan the manifest cites is committed at `docs/agent-runs/phase-17/redeploy-plan.md` in the same commit as this record (the manifest sha256 is unchanged).
- [x] C2 bytes: the 8 committed files equal the reviewed bytes (`shasum -c` of the 8 checksums recorded at review time: 8 OK; the manifest blob at `1a60680` hashes to the value above).
- [x] C3 tests on the final bytes: `experiments/tests/run_tests.sh` "Ran 450 tests ... OK"; Experiment G mutants "mutants: 19; killed: 19; problems ...: 0" (orchestrator rerun 2026-11-29T09:09Z).
- [x] C4 query count: stated above (12 plus at most 1).
- [x] LOW findings 5 to 9 not taken (changing the code would change the reviewed bytes); finding 7: I check the raw `aws/cloudwatch-metrics.json` after the run if a per-target-group value is "not recorded".

## My checks

- [x] The stack is at `da9fe95` (roll forward and its smoke test passed at 10:41Z) with the sample loaded.
- [x] Before the run I write the auth header with `scripts/write-api-auth-header.sh --env course --out ~/.scholarchain/api-auth-header --replace --execute` and `export SC_API_AUTH_HEADER_FILE=~/.scholarchain/api-auth-header`; the file is a credential and is deleted after the demonstration.
- [x] I run the command myself; the clean tree and the manifest at HEAD are checked by the runner. The run ends inside the live window (latest end 2026-11-29T15:31Z).

Approved by:Kim Ngan Tran 
Date:2026-11-29
