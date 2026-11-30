# Phase 17 human gate: redeploy results (2026-11-29 to 2026-11-30)

Reviewer:Kim Ngan Tran
Date: 2026-11-30

## Decision
- [x] ACCEPT WITH CONDITIONS (listed under "Conditions I accept").
- [ ] ACCEPT.
- [ ] REJECT (state what must change).

## Scope reviewed
- **Chronology:** `run-status.md`, section "Phase 17 redeploy, 2026-11-29 to 2026-11-30" and the entries after it.
- **Work orders:** P17-RD-WO-01 to WO-08 (`work-orders/`); agent reports WO-01, WO-05, WO-06, WO-07 (`agent-reports/`); reviews WO-02, WO-04, WO-08 (`reviews/`).
- **Signed records used:** `human-gate-deploy-bootstrap-da9fe95.md`, `-deploy-full-188caf2.md`, `-batch-loader-p17.md`, `-batch-loader-p17-a2.md`, `-deploy-image-da9fe95.md`, `-rollback-course-188caf2.md`, `-rollback-course-da9fe95.md`, `-experiment-p17-g-elasticity.md`, `-experiment-p17-g-elasticity-r1.md`, `-cleanup-course-2026-11-29.md`.
- **Evidence:** `verification/p17-redeploy/` (plans, cleanup list, `live/`), `verification/experiments/p17-g-elasticity*/` (redacted raw), `verification/derived/p17-g-elasticity*/` (tables and plots).
- **Changed documents:** `README.md` (submission part), `docs/experiments.md`, `docs/runbook.md`, `docs/demo-script.md`, `docs/evaluation.md` (line 414), `docs/architecture.md`, `docs/threat-model.md`, `docs/service-limits.md`, `docs/rest-api.md`, `reports/final/final-report.md`, `reports/deployments/phase-17-course-2026-11-29.md`, `releases/release-manifest.json`, `releases/course-da9fe95.json`, `releases/README.md`, `experiments/README.md`.
- **Code:** `experiments/derive/derive_g.py`, `experiments/tests/test_p17g_derive.py`, mutants M370-M388.

## Results I checked
| Item | My finding |
|---|---|
| Three ECS services live, smoke test incl. step 4b | [x] met (`live/describe-services-20261129T1032Z.txt`, `live/smoke/`). |
| Live rollback to `188caf2` and forward to `da9fe95`, smoke after each | [x] met (`live/rollbacks/`). |
| Elasticity run G: API scale-out and scale-in | [x] met (`p17-g-elasticity-r1`: 1 -> 3 at 11:34:38Z, 3 -> 2 at 11:56:26Z, 2 -> 1 at 11:59:26Z); graph service did not scale (CPU max 48 % < 60 %). |
| Cleanup and inventory before and after | [x] met (251 destroyed, state 0; 259 tagged entries before, 154 after, every remaining entry inactive or a deleted resource still in the tag index). |
| Final review | [x] APPROVE after round 1 (`reviews/P17-RD-WO-08-code-reviewer.md`). |
| `sbt check` | [x] passed on 2026-11-30: 4,998 tests, 0 failed, 1 skipped, exit 0 (`verification/p17-redeploy/sbt-check-20261130.log`). |
| Cost | [x] estimate about $3.5 to $4.4 for the window (public prices, within the $5 bound); I did not read the bill for this record. |

## Conditions I accept
1. **The cleanup ran outside the cleanup record's stated bounds.** `human-gate-cleanup-course-2026-11-29.md` said "ONLY after I have said in chat that the demonstration is recorded, and before the window's latest end (2026-11-29T15:31Z)". I extended the window in chat ("until i done the demo") and then decided "tear down now" without a live recording. These chat decisions cover the cleanup run of 2026-11-30 from 06:25:49Z and the overrun of the deploy window (R1, R2).
2. **The demonstration video is not recorded yet.** It is recorded from archived evidence and the results of 2026-11-29, with no live stack; I add the link to README D19 and the final report section 6.2 after recording.
3. **Failed attempts stay as recorded:** the first full deploy (graph service not stable; recovered by the image-only deploy), loader attempt 1 (INCOMPLETE, exit 5), and experiment G attempt 1 (stale API token, every request HTTP 401, no model cost).
4. **Not shown:** the graph service did not scale out; no EMR run in this window; the Phase 15 10k and 50k graphs were not reloaded; the API's 404 on `/v1/graph/*` is shown by offline tests only.
5. This record supersedes conditions 5 ("Two long-running services … the release commit was never deployed; a rollback was tested offline only") and 8 ("No demonstration redeploy") of `human-gate.md` (2026-11-28) for the facts above; `human-gate.md` itself is not edited.
6. Earlier committed files under `verification/p17-late*/` and two review files contain an absolute home path; they are left as committed.

## Confirmations (tick only what is true)
- [x] I ran every `--execute`, apply, rollback, experiment and cleanup command myself.
- [x] The Phase 14 Anthropic key was revoked.
- [x] The Anthropic, Voyage and API-token Secrets Manager entries were deleted by the cleanup, and I removed the local API auth header file.
- [x] I reviewed the diff of the changed documents.

Approved by: Kim Ngan Tran
Date:2026-11-30
