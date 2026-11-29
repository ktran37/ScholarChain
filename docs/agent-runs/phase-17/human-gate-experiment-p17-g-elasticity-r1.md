# Phase 17 redeploy experiment approval: p17-g-elasticity-r1, retry of p17-g-elasticity (API and graph scale-out and scale-in)

approval: experiment
experiment-id: p17-g-elasticity-r1
manifest: experiments/p17-g-elasticity-r1/manifest.json
manifest-sha256: 583a84584ed88afc025f1878131191fe7f38133d2acf50f9f527c64cd7ee0682
git-sha: fb030dee9274fbda3ce7799f224808d29e16a743
max-cost-usd: 0.75

## What this approves

One run of `scripts/run-experiment.sh --manifest experiments/p17-g-elasticity-r1/manifest.json --approval-record docs/agent-runs/phase-17/human-gate-experiment-p17-g-elasticity-r1.md --execute`, goal 3 of the redeploy (deduction "No measured elasticity"; Phase 15 Experiment D never scaled the API out). Design D3 of `docs/agent-runs/phase-17/redeploy-plan.md` (section 5, step 14), approved in chat on 2026-11-29. Code: experiment-engineer P17-RD-WO-01 (commit `1a60680`, review P17-RD-WO-02 APPROVE WITH CONDITIONS, C1 to C4 met) and the retry P17-RD-WO-03 (commit `fb030de`: retry manifest, same command, bounds, load and query set; rule experiment-auth-fail-fast/1; review P17-RD-WO-04 APPROVE, LOW findings only).

## Why a retry

Attempt 1 (`p17-g-elasticity`, record `human-gate-experiment-p17-g-elasticity.md`) started 10:49:55Z (UTC) with a stale auth header (written 2026-11-21 for the Phase 15 stack; I had skipped `write-api-auth-header.sh`). All 15,017 requests got HTTP 401; its 11 query POSTs were refused at authentication, so no workflow and no model cost; both services stayed at 1 task. I stopped it about 11:01Z (Ctrl-C, then the orchestrator sent SIGTERM to the two load processes by ID at 11:01:33Z on my word); its raw output is kept unchanged as a failed attempt. The retry adds a fail-fast: if each of the first 3 completed requests answers 401 or 403, the run stops before the burst (exit 5). I wrote a fresh header at 11:19:58Z.

- Phases: baseline 180 s, burst 600 s, low 1,200 s, collection 300 s plus a 300 s reserve (2,580 s; wall-clock bound 2,700 s).
- API load: evidence reads, explain reads and Idempotency-Key replays of answers already stored (no model call), about 240 requests per minute in the burst, through CloudFront to the API service (target 60 per task per minute, 1 to 3 tasks).
- Graph load: `GET /v1/graph/nodes/{id}` and `/neighbors` over the loaded researcher IDs, 2, 4 then 8 clients, at most 40 requests per second, to the graph service (CPU target 60 %, 1 to 2 tasks).
- Low phase: API about 10 per minute and graph at most 1 per second, so target tracking can scale both back in before the demonstration.
- Collected read-only (`scholarchain-readonly`): describe-services samples of both services every 60 s, CloudWatch CPU, memory and LiveTaskCount per service, per target group RequestCountPerTarget, RequestCount, TargetResponseTime p50/p95/p99 and 5xx, scaling activities in the window, model cost from the explain counters and the call log.
- Stop rules (per service, sliding 60 s): 5xx above 5 %, 429 above 20 %, or p95 above 5 s for 120 s end the burst early.

## LLM spend (review condition C4)

At most 12 real `POST /v1/query` with new keys, **plus at most 1 possible replay workflow**: a replay whose key record is missing would start a workflow; it is charged the worst case from a standing reserve, counted as `possibleWorkflowsFromReplays` (not in `totalQueries`), and stops all replays (code-reviewer finding 4; by code reading unlikely, keys live 24 h). Cost gate: each query reserves the worst case $0.11 before its POST and settles at the explain counters; model budget $0.60. Model spend can therefore not pass $0.60, and 13 workflows at most can run. With this run the window's total is at most 3 (smoke tests) + 0 (attempt 1, all refused) + 12 + 1 = 16 of the 30 real queries planned.

## Cost

Model: expected 12 x $0.0056 (audited) = $0.07, bounded at $0.60 (Claude Haiku 5.5 $0.10/M input, $0.50/M output, https://platform.claude.com/docs/en/about-claude/pricing). AWS: up to 2 extra API tasks and 1 extra graph task for under 1 hour ($0.0167/h each with IPv4, https://aws.amazon.com/fargate/pricing/), about 3k DynamoDB reads ($0.125/M), about 15k CloudFront requests inside the always-free 10M, Neptune I/O ($0.20/M), CloudWatch reads: about $0.05. Estimate $0.12; maximum accepted $0.75 = the manifest's costBoundUsd.

## Review conditions

- [x] C1 provenance: the plan the manifests cite is committed at `docs/agent-runs/phase-17/redeploy-plan.md` (commit `c865560`).
- [x] C2 bytes: the retry's 7 files equal the bytes reviewed in P17-RD-WO-04 (`shasum -c`: 7 OK); the manifest blob at `fb030de` hashes to the value above.
- [x] C3 tests on the final bytes: `experiments/tests/run_tests.sh` "Ran 463 tests in 198.675s / OK"; Experiment G mutants M340-M358 and M360-M365 "mutants: 24; killed: 24; problems ...: 0" (orchestrator rerun from 2026-11-29T11:14:50Z).
- [x] C4 query count: stated above (12 plus at most 1).
- [x] LOW findings 5 to 9 not taken (changing the code would change the reviewed bytes); finding 7: I check the raw `aws/cloudwatch-metrics.json` after the run if a per-target-group value is "not recorded".

## My checks

- [x] The stack is at `da9fe95` (roll forward and its smoke test passed at 10:41Z) with the sample loaded.
- [x] The auth header was written fresh for this stack at 11:19:58Z (`scripts/write-api-auth-header.sh ... --replace --execute`), and I `export SC_API_AUTH_HEADER_FILE=$HOME/.scholarchain/api-auth-header` in the run's command; the file is a credential and is deleted after the demonstration.
- [x] I sign in again (`aws login --profile scholarchain`) right before the run, because the final read-only collection runs about 43 minutes after the start.
- [x] I run the command myself; the clean tree and the manifest at HEAD are checked by the runner. The run ends inside the live window (latest end 2026-11-29T15:31Z).

Approved by: Kim Ngan Tran 
Date:2026-11-29
