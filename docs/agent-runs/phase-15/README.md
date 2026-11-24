# Phase 15: start here

Phase 15 ran the data pipeline and the elasticity experiments on AWS (README "Phase 15"). It covers Experiments A to F, the B4 fix, and teardown.

This page is a map of this folder. **Nothing has been moved:** scripts, manifests and run records reference the files at their committed paths. The results report is [`docs/experiments.md`](../../experiments.md).

## Status (2026-11-23)

| Item | State |
|---|---|
| Experiments A, C, D, E, F | done (C's two runner exits of 3 were collector defects, not scaling failures) |
| Experiment B (attempt 8) | B1, B2 and B3 succeeded. **B4 failed:** Neptune ran out of memory on `db.t4g.medium` |
| B4 fix (a separate follow-up run) | storage-loader/14 at parallelism LOW on `db.r6g.large`; **COMPLETED** |
| Scale-out and scale-in shown | ECS embedding worker (C-r3, C-r2, F) and EMR (B1 attempt 7); API autoscaling configured but never triggered (D) |
| Raw data, derived tables and plots | committed; the derived set is reproducible with `derive_all.py` |
| Teardown and inventory | 242 resources destroyed; no live billable resource; read-only role kept |
| Billed cost (read 2026-11-23) | AWS $3.78 + Anthropic $0.63 + Voyage $0 = **$4.41**, a lower bound because of billing lag |
| Still open | final bill reading, **demo video** (needs a redeploy; deferred), the Phase 15 gate |

## Where things are

| You want | Go to |
|---|---|
| **The results, costs, failures and limitations** | [`../../experiments.md`](../../experiments.md) |
| The full step-by-step log of every run and decision | [`run-status.md`](run-status.md) (long; newest entries at the end) |
| The Phase 15 prompt and its approved amendments | [`prompt.md`](prompt.md) |
| **Raw experiment data** (redacted copies of every run, including failed runs) | [`verification/experiments/<run>/`](verification/experiments/) |
| **Derived tables and plots** (CSV, SVG, combined A and B summaries) | [`verification/derived/`](verification/derived/) (start with `INDEX.json`) |
| The B4 diagnosis (Neptune out-of-memory evidence) | [`verification/b4-diagnose/`](verification/b4-diagnose/) |
| The B4 fix runs and the final ledger | [`verification/b4-rerun/`](verification/b4-rerun/) |
| Teardown inventory | [`verification/inventory-after-cleanup/`](verification/inventory-after-cleanup/README.md) |
| Terraform plan evidence for each deploy | `verification/plan-*` |
| Test logs (sbt check, experiment suites, fail-before and pass-after) | [`verification/test-logs/`](verification/test-logs/) |
| Smoke test after A4; ER heap sweep; public prices | `verification/smoke-after-a4/`, `verification/er-heap-sweep/`, `verification/public-pricing-2026-11-20.md` |

## Process records (audit trail)

| Folder or files | What it holds |
|---|---|
| `human-gate-*.md` (72 files, in this folder) | Your signed approval records: deploy, stage, pipeline, batch, experiment and cleanup. One record per run, bound to exact hashes. They stay in this folder because the scripts require that path. |
| [`drafts/`](drafts/) | The orchestrator's unsigned proposals for those records |
| [`work-orders/`](work-orders/) | Each task sent to an agent (P15-WO-01 to P15-WO-56) |
| [`agent-reports/`](agent-reports/) | Each agent's final report, condensed |
| [`reviews/`](reviews/) | Each code-reviewer verdict and its findings |

## How to regenerate the derived set

```bash
python3 -I experiments/derive/derive_all.py --list experiments/derive/final-runs.json --out <new directory>
```

The orchestrator's replay produced output byte-identical to `verification/derived/`. See [`verification/test-logs/derive-all-replay-wo56.log`](verification/test-logs/derive-all-replay-wo56.log).
