# P6-WO-09 orchestrator gate before review round 3 (current gate)

Run by the orchestrator on 2026-11-11, after repairs R8, R9 and R10. Raw log: `p6-wo-09-orchestrator-gate-round3.log`. The tree-identity script is `p6-wo-09-tree-digest.sh`. Earlier gates (`p6-wo-09-gate-round2.md`) are history.

## Tree identity (identical before and after the gate)

| Field | Value |
|---|---|
| HEAD | `3321533f1be6d77ea619df1e6882357c5c7ab836` |
| `git diff HEAD --binary` digest (excluding `docs/agent-runs/phase-06/`) | `7d3823e5049a47b40cbb76e61d92442f33f67c83c534335e0d590284c18714c7` (tracked files unchanged since round 2; every R8/R9/R10 change is in untracked files) |
| Untracked files (excluding `docs/agent-runs/phase-06/` and ignored paths) | 72 files, aggregate sha256 `2a7b969b2153782b9b23e37ccd6d161f0eff7d31654a362ceea49b7abf8d9ec9` |

## `sbt -batch check`: EXIT 0 (log line 1404)

| Project | Passed | Failed |
|---|---:|---:|
| core | 769 | 0 |
| sparkAnalytics | 64 | 0 |
| entityResolution | 292 | 0 |
| hadoop | 682 (1 skipped) | 0 |
| adversarial | 911 | 0 |
| meta-build (VersionLedgerSpec) | 83 | 0 |

The gate marker was recorded by the build. The `evaluate:`, `queue:` and `candidate-recall:` lines in the log are the expected output of existing entity-resolution negative tests.

## Determinism double run on the current tree (log lines 1405 to 1422)

The replay of the documented LocalRun command into `target/phase6/spark-gate-r3` exited 0 with run `run-9e35908d2405e70f02d7e11b7fb56137` and configHash `sha256:8cca54b54397b3deb34ce06f2fa4e71bec3982df7e498fa5e0207a985b6764b3`. Both equal those of the R8 run (`target/phase6/spark-r8`).

- The comparison printed inside the raw log: `DIGESTS_EQUAL_IGNORING_CONTENTHASH True` (replay `_table-digests.json` against `r8-run-manifests/_table-digests.json`).
- 57 invariants checked, 0 invariant failures.
- Sidecars and the 32 lineage files are saved in `p6-wo-09-gate-r3-run-manifests/`.

## Not run

The bounded EMR Spark run is **NOT RUN**, deferred to after Phase 14 (no `human-gate-emr-spark-run.md`; the Scala 2.12 versus 2.13 runtime question is open).
