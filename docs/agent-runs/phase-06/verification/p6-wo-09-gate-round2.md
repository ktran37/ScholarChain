# P6-WO-09 orchestrator gate before review round 2

Run by the orchestrator on 2026-11-11, after repairs R1 to R7. Raw log: `p6-wo-09-orchestrator-gate-round2.log`. The tree-identity script is `p6-wo-09-tree-digest.sh`. This record answers review round 1 finding 12 (tree identity; lineage capture).

## Tree identity (identical before and after the gate)

| Field | Value |
|---|---|
| HEAD | `3321533f1be6d77ea619df1e6882357c5c7ab836` |
| `git diff HEAD --binary` digest (excluding `docs/agent-runs/phase-06/`) | `7d3823e5049a47b40cbb76e61d92442f33f67c83c534335e0d590284c18714c7` |
| Untracked source files (excluding `docs/agent-runs/phase-06/` and ignored paths) | 71 files, aggregate sha256 `34e3cbe2b9e0128a1785896f986643e371adc9dedfedbaae53ebe1891ffd96f9` |

## `sbt -batch check`: EXIT 0

| Project | Passed | Failed |
|---|---:|---:|
| core | 769 | 0 |
| hadoop | 682 (1 skipped) | 0 |
| sparkAnalytics | 57 | 0 |
| entityResolution | 292 | 0 |
| adversarial | 911 | 0 |
| meta-build (VersionLedgerSpec) | 83 | 0 |

The gate marker was recorded by the build. The `evaluate:`, `queue:` and `candidate-recall:` lines in the log are the expected output of existing entity-resolution negative tests, not failures.

## Determinism double run on the current tree

The replay of the documented LocalRun command into `target/phase6/spark-gate-r2` exited 0 with run `run-faea26b8bc1d943913f12e6e6811c99e` and configHash `sha256:24df3187ecdf3eb78999a1c60eb854178eeec3f2692dabce0503d3be1f066a16`. Both equal those of the R3 run (`target/phase6/spark-r3b`).

- Its `_table-digests.json` equals `r3-run-manifests/_table-digests.json` once `contentHash` is ignored (orchestrator `python3 -I`: `True`). `contentHash` differs across JVMs because of the Parquet footer encoding order (disclosed).
- 57 invariants checked, 0 failures.
- Sidecars are saved in `p6-wo-09-gate-r2-run-manifests/`. The lineage (stage DAG capture) for the R3 run is saved in `r3-run-manifests/_lineage/` (32 files).

## Not run

The bounded EMR Spark run is **NOT RUN**, deferred to after Phase 14 (no `human-gate-emr-spark-run.md`; Scala 2.12 versus 2.13 runtime question open).
