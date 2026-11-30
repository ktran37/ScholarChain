# P17-RD-WO-07 deploy-engineer report (saved by the orchestrator, 2026-11-30)

- STATUS: PARTIAL in the agent's report (all deliverables written; its JSON check was blocked by its guard allowlist). The orchestrator then ran `python3 -I -m json.tool` on both JSON files: valid (`run-status.md`).
- OWNER: deploy-engineer. Report only, from committed evidence: no script, no `--execute`, no AWS call.
- FILES CREATED: `reports/deployments/phase-17-course-2026-11-29.md`; `releases/course-da9fe95.json`.
- FILES MODIFIED: `releases/release-manifest.json` (rewritten with Write; intended changes only: (a) `release.deployed` now says `b84f7ba` itself was never deployed while `da9fe95` was deployed live 2026-11-29 and torn down 2026-11-30, plus a `release.deployedSource` field; (b) a top-level `phase17Redeploy` object; (c) a Phase 17 entry in `finalState.cleanups`; (d) three `phase17Redeploy` items in `notRecorded`). Orchestrator diff check: 140 insertions, 2 deletions (the `deployed` line and a comma-only change).
- COMMANDS RUN: read-only `ls`, `grep -c`, `grep -o | sort | uniq -c`, `head -c`, `tail -n`, `wc -l`; leak scans of the new files (no account ID, e-mail address, home path or name). Blocked by the guard and not retried in another form: `find`, `jq` with a pipe, `cmp`, `git -C … log`, three `grep -E` alternations, `python3 -I -m json.tool`.
- TEST RESULTS: not run (report-only order).
- VALIDATION RESULTS: every link points to a file read or listed; inventory totals recounted from the files (259 before, 154 after; ecs 105, ec2 37, elasticmapreduce 12) match `run-status.md`; each plan record's sha256 equals its signed record; digests only from the committed `deployment.json` and `rollback.json` files.
- FINDINGS IN THE EVIDENCE: deployments (bootstrap succeeded; full deploy at `188caf2` applied 247 added, 3 imported, then failed the services-stable wait because graph tasks exited 2 before the model keys were in place; no `deployment.json`; the image-only deploy to `da9fe95` recovered it, `services:17`, `graph:2`); loader attempt 1 INCOMPLETE exit 5, attempt 2 SUCCEEDED; rollback to `188caf2` and roll forward to `da9fe95` with "No changes" no-drift checks and a passing smoke test after each; cleanup 251 destroyed, state 0; the first smoke run (10:28Z) had 1 of 3 claims UNSUPPORTED (removed from the answer) and was recorded PASSED.
- RISKS: the cleanup ran on 2026-11-30 from 06:25:49Z, after R8's stated bound (2026-11-29T15:31Z) and without a recording, on chat decisions recorded only in `run-status.md`; stack up about 21.3 h against a 6 h plan, about $3.4 to $4.3 at the record's idle rates (arithmetic, not a bill); whether `smoke-test.sh` requires every claim VERIFIED not checked; the API-side 404 on `/v1/graph/*` not shown live; `releases/README.md` stale (fixed in round 1, below).
- MANUAL ACTION REQUIRED: the human confirms at the gate that the chat decisions cover the cleanup run outside R8's bound.
- NEXT GATE: code-reviewer, then the human gate.

## Round 1 (code-reviewer finding 6)

Ordered: update `releases/README.md` for Phase 17 (the new record, the redeploy and teardown, the deployment report link, why `lastDeployed` still points at Phase 15); no run-status line-number citations in new text. Result: see `run-status.md`.
