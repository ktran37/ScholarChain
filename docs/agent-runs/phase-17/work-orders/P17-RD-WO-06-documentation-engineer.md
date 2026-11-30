# P17-RD-WO-06 (documentation-engineer): record the Phase 17 redeploy results

Orchestrator, 2026-11-30. Offline only. Read `P17-COMMON-rules.md`; its rules apply. Write strictly from the committed evidence below. Never invent a number.

## What happened (the evidence is the authority; these are pointers)

Between 2026-11-29T09:31:30Z and 2026-11-30 about 06:47Z the human deployed commit `da9fe95` to the course environment and tore it down again. Source of every fact: `docs/agent-runs/phase-17/run-status.md`, section "Phase 17 redeploy, 2026-11-29 to 2026-11-30", plus the files it names. In short:

- **Three ECS services live**: `services` (API), `graph` and `embedding-worker` (0 tasks, idle), seen in `verification/p17-redeploy/live/describe-services-20261129T1032Z.txt`; smoke tests passed, including the graph-service step 4b (`live/smoke/`). The first graph deploy failed (tasks exited before the model keys were in place; circuit breaker), and the image-only deploy recovered it.
- **Live rollback**: to `188caf2` and forward to `da9fe95`, each with an empty no-drift plan and a passing smoke test (`live/rollbacks/`, records `human-gate-rollback-course-*.md`). The two commits run the same code, so the rollback shows the mechanism, not a behaviour change.
- **Experiment G, elasticity** (`experiments/p17-g-elasticity-r1/manifest.json`; redacted raw `verification/experiments/p17-g-elasticity-r1/raw-run-01/`): SUCCEEDED; API scale-out 1 -> 3 at 11:34:38Z and scale-in 3 -> 2 at 11:56:26Z and 2 -> 1 at 11:59:26Z; the graph service did not scale (CPU average max 48 % against its 60 % target); burst numbers and model cost in `summary.json` and `run-status.md`. Failed attempt 1 (`verification/experiments/p17-g-elasticity/raw-run-01/`): a stale API token, every request HTTP 401, no model cost; the retry added an authentication fail-fast. Derived plots (being made by experiment-engineer, P17-RD-WO-05): `docs/agent-runs/phase-17/verification/derived/p17-g-elasticity-r1/` with `tasks.svg`, `latency.svg`, `phases.csv`, `per-minute.csv`, `tasks.csv` and possibly `cpu.svg`; link them by these names; the reviewer checks the links after the copy.
- **Data**: a small sample run of the project's own pipeline (real DBLP records with OpenAlex and Crossref samples, three synthetic ORCID records), loaded by the loader task (attempt 1 INCOMPLETE exit 5, attempt 2 SUCCEEDED). The Phase 15 10k and 50k graphs were not reloaded; no EMR run in this window.
- **Cleanup**: 251 destroyed, Terraform state 0, read-only role kept; tagged inventory 259 before and 154 after, every remaining entry inactive or a deleted resource still in the tag index (breakdown in `run-status.md`; files in `live/`).
- **Cost**: no account cost call was made. Use the public prices and the estimate in `docs/agent-runs/phase-17/redeploy-plan.md` with the stack hours from `run-status.md`; state it as an estimate, and say the billed amount was not read.
- **Demonstration**: the video is recorded from archived evidence and these recorded results; there is no live stack at recording time. The human adds the video link.
- **Deployment report**: deploy-engineer writes `reports/deployments/phase-17-course-2026-11-29.md` and updates `releases/` (P17-RD-WO-07, in parallel); link that path.

## Deliverable (your paths only)

Update every statement that these results make stale. Known places (find the others with a search for "not deployed", "no live stack", "never scaled", "Never run on AWS", "not recorded yet"):

1. `README.md`: the architecture diagram label at line 41; the results row at line 247 (the API did scale out in G; the graph service did not); Known limitations "No live stack" (268) and "Deployment shape" (279: the three services were deployed and the graph service ran live; it has no scale-out evidence); "Inventory" (300: add the Phase 17 teardown); D11 (451), D14 (454) and D19 (459: keep "to be added by the human" for the link, and say the script and the recorded results exist). Do not change the matrix text or any statement that is not stale.
2. `docs/experiments.md`: add experiment G (a new section 2.8 with method, results, plots, failed attempt), and update sections 3 (elasticity table: API scale-out and in now shown; graph service not), 4 (costs: Phase 17 window estimate), 5 (attempts: G attempt 1), 6 (limitations, items 7 and 8 or wherever the "never scaled out" and "not deployed" text is), 7 (cleanup and inventory) and 8 (sources).
3. `docs/runbook.md`: line 5 if stale; the rollback section (line 182: "Never run on AWS" is now false; cite the two live rollbacks); section 8 if it describes the deploy or cleanup state.
4. `docs/demo-script.md`: the demonstration is recorded with no live stack; items shown live on 2026-11-29 are now archived evidence from that run (with their files); keep the honest list of what was not shown (no EMR run in the window, the graph service did not scale, the API's refusal of graph paths shown only by offline tests).
5. `reports/final/final-report.md`: lines 24, 328 and 437, and any other stale sentence.
6. `docs/evaluation.md`: line 414, one line only (the API scaled out in Phase 17's G); nothing else.

Keep Phase 15 and 16 results as recorded; the Phase 17 results are additions. Check every relative link and anchor you write. End with the report contract, the exact list of files modified, and the link check output.
