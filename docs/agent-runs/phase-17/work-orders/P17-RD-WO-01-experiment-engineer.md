# P17-RD-WO-01 (experiment-engineer): elasticity experiment p17-g-elasticity

Orchestrator, 2026-11-29. Human decision D3 of `docs/agent-runs/phase-17/redeploy-plan.md` ("Approve D1-D3, go"). Read that file's section 5 (step 14 and the design below the table) first; it is the design you implement.

## Goal

An approved, bounded experiment that makes BOTH runtime ECS services scale out and back in, with the LLM spend explicitly bounded, and measures task count, CPU and p95 latency per service. Phase 15 Experiment D (`docs/experiments.md` section 2.5, `experiments/p15-d-query-load-r1/manifest.json`, `load-tests/query_load.py`) is the base: reuse `experiments/lib/*` (query client, cost gate, collectors, summarizer) wherever it fits. D never scaled the API out (its 10-client level lasted about 4 minutes at about 174 requests per minute).

## The live shape (since late fix P10-LATE-01, `b3466a9`; read `infra/terraform/envs/course/course.tfvars`, `modules/runtime/main.tf`, `infra/terraform/README.md` "Scaling")

- ECS service `services` (API, role `api`): 1..3 tasks, target tracking on ALBRequestCountPerTarget, target 60 per task per minute, scale-out cooldown 60 s, scale-in 120 s; about 15 low one-minute points before a scale-in; no data points means no scale-in.
- ECS service `graph` (role `graph`): 1..2 tasks, target tracking on ECSServiceAverageCPUUtilization 60 %, same cooldowns; the ALB listener rule sends `/v1/graph/*` to its own target group; p95 alarm 5 s.
- Embedding worker 0..1 (not part of this experiment).
- Loaded data: only the Phase 7 sample run `run-9e35908d2405e70f02d7e11b7fb56137` (snapshot-2026-11-05). Known answerable question: "Who are the coauthors of Randal E. Bryant between 1996 and 2009?" (`--no-topic`, yearFrom 1996, yearTo 2009); known node `orcid:0000-0001-5024-6613`. Other sample questions are in `scripts/test/smoke-local.sh`, `docs/demo-script.md` D1 and `modules/storage/src/test/resources/fixtures/`.

## Deliverables (your paths only: `experiments/**`, `load-tests/**`)

1. `load-tests/elasticity_load.py` (rule `experiment-elasticity-load/1`), run only by `scripts/run-experiment.sh`:
   - Phases: baseline 3 min; burst 10 min; low 20 min; collection 5 min after the low phase (window [start - 5 min, end + 5 min] as D's collector /2).
   - API load, almost all without a model call: `GET /v1/evidence/{id}`, `GET /v1/explain/{queryId}` and `POST /v1/query` replays with an Idempotency-Key whose answer is already stored (check in `modules/services` that a replay returns the stored answer without running the workflow, and cite the file and line in the manifest). The IDs come from the real queries of the run. Rates: baseline about 6 requests per minute, burst about 240 per minute (paced, spread over 4 threads), low about 10 per minute.
   - Real queries: one client, at most 12 `POST /v1/query` in the whole run (`SC_EXPERIMENT_MAX_TOTAL_QUERIES`), the first in the baseline (to seed IDs), the rest spread over the burst; D's cost gate: reserve worst case $0.11 per query before each POST, settle at the explain counters (rule experiment-query/2), model budget $0.60; the call-log figure next to it.
   - Graph load: `GET /v1/graph/nodes/{id}` and `/v1/graph/nodes/{id}/neighbors?limit=5` over the researcher node IDs from the answers (plus the known node), closed loop, 2, 4 then 8 clients (3 + 3 + 4 minutes of the burst), hard ceiling 40 requests per second overall; low phase at most 1 per second.
   - Stop rules (each recorded with its time): 5xx rate above 5 % over any 60 s, or 429 on more than 20 % of requests over 60 s, or p95 above 5 s for 120 s: the burst ends early and the run goes to the low phase. Every request bounded by a timeout. Clients above `SC_EXPERIMENT_MAX_CLIENTS` refused before any request.
   - Base URL, auth: as D (Terraform output read one name at a time from the local state; `SC_API_AUTH_HEADER_FILE`, never read into output; token never printed or logged).
   - Raw output (append-only JSONL per request: phase, route, service, status, latency, model flag) and `summary.json`: per phase and per service request counts, rates, p50/p95/p99, status counts, stop-rule events; collected read-only with `--read-profile scholarchain-readonly`: `ecs describe-services` samples of both services (desired, running, pending) at every phase boundary and every 60 s; CloudWatch 60 s points over the window for both services' AWS/ECS CPUUtilization and LiveTaskCount (vended), AWS/ApplicationELB RequestCountPerTarget, RequestCount, TargetResponseTime p50/p95/p99 and HTTPCode_Target_5XX_Count per target group; `application-autoscaling describe-scaling-activities` for both services, filtered to the window (D's rule experiment-scaling-events/2); model cost (counters and call log). Scale-out and scale-in events with UTC times, per service.
2. `experiments/p17-g-elasticity/manifest.json`, valid against `scripts/experiment-manifest.schema.json`: costBoundUsd 0.75, wallClockBoundSeconds 2700, maxTotalQueries 12, resourceLimits.maxClients 13, region us-east-1, outputDir new; resourceLimits holds the reasoning as D's manifest does (scaling expectation per service, cost arithmetic with public prices from `docs/agent-runs/phase-17/redeploy-plan.md` section 2, the replay check, what is not guaranteed: the graph task may stay under 60 % CPU on the small sample graph).
3. Offline tests under `experiments/tests/` (fake server in `experiments/tests/fakes/` as the D tests do): caps hold exactly (12 queries, cost gate), replays and reads never count as queries, pacing ceilings, each stop rule, token never in output, manifest valid, scaling-event window filter. Run `experiments/tests/run_tests.sh` (or the narrowest command that runs the new tests plus `test_manifests.py`) and paste the real output.

## Rules

- You work in a separate git worktree; do not commit, push, or touch any path outside `experiments/**` and `load-tests/**`. Do not change `scripts/**` (infra-engineer's), `modules/**`, `docs/**`.
- No AWS call, no network call, no secret read. Offline only.
- Run long commands in the foreground. Your Bash text must not contain the words for key material or credentials (the guard blocks it); use Read for files.
- End with the report contract (STATUS, OWNER, WORK ORDER, FILES CREATED, FILES MODIFIED, COMMANDS RUN, TEST RESULTS, VALIDATION RESULTS, ASSUMPTIONS, RISKS, MANUAL ACTION REQUIRED, BLOCKED-ON OWNER, BLOCKED-ON EVIDENCE, NEXT GATE), and give the manifest's sha256.
