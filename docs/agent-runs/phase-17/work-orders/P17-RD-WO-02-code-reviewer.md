# P17-RD-WO-02 (code-reviewer): review of the elasticity experiment p17-g-elasticity

Orchestrator, 2026-11-29. Read-only review before a live AWS run (human decision D3, plan `target/p17-redeploy/redeploy-plan.md` section 5, step 14 and the design below it; work order `target/p17-redeploy/work-orders/P17-RD-WO-01-experiment-engineer.md`).

Files (uncommitted, main checkout; `git status --short --untracked-files=all` and `git diff` show them):

- new: `load-tests/elasticity_load.py`, `experiments/p17-g-elasticity/manifest.json` (sha256 `aca798c0…ca36`), `experiments/p17-g-elasticity/queryset.json`, `experiments/p17-g-elasticity/build_queryset.py`, `experiments/tests/test_p17g_elasticity.py`, `experiments/tests/fakes/curl_elasticity`
- modified: `experiments/tests/mutants.py`, `experiments/README.md`

Check, with the verdict format of your role:

1. LLM spend bound: at most 12 real `POST /v1/query` in the run; the cost gate (worst case $0.11 reserved before each POST, model budget $0.60, costBoundUsd $0.75); replays never start a workflow (verify the cited `modules/services` lines yourself); the replay guard charges an unconfirmed 2xx/5xx/no-answer at the worst case and stops replaying.
2. AWS safety: the command makes no AWS write call; every AWS call is read-only under `--read-profile scholarchain-readonly`; every network and AWS call is time-bounded; the token never reaches argv, logs, raw output or stdout/stderr.
3. Load bounds: request-rate ceilings (API about 240 per minute in the burst; graph at most 40 per second overall), client cap 13, wall clock 2700 s against the phase sum, stop rules (5xx, 429, p95) and what they do in each phase.
4. Measurement: what is collected per service (describe-services samples, CloudWatch CPU, LiveTaskCount, per target group RequestCountPerTarget, TargetResponseTime p50/p95/p99, 5xx, scaling activities in the window), and whether the target-group split by SEARCH label can silently drop data.
5. Runner fit: the manifest validates against `scripts/experiment-manifest.schema.json` and suits `scripts/run-experiment.sh` (clean tree, manifest at HEAD, outputDir new).
6. Tests: they fail before and pass after for the behaviour above; mutants; any gap that matters for a one-shot live run.
7. Ownership: only `experiments/**` and `load-tests/**` changed.

Commands you may run (family 4b allowlist): `git status`, `git diff`, `ls`, plus Read. You may not run the tests; the agent's recorded results are: `experiments/tests/run_tests.sh` "Ran 450 tests ... OK"; mutants 19 of 19 killed. Report findings ranked by severity (BLOCKER, HIGH, MEDIUM, LOW) with file:line, and a verdict APPROVE, APPROVE WITH CONDITIONS or REQUEST CHANGES.
