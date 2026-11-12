# P6-WO-09 orchestrator gate before review round 4 (current gate)

Run by the orchestrator on 2026-11-11, after repairs R11, R12 and R13 (human decision on round-3 finding 2: "Drop and count it"). Raw log: `p6-wo-09-orchestrator-gate-round4.log`. The tree-identity script is `p6-wo-09-tree-digest.sh`. Earlier gate records (`p6-wo-09-gate-round2.md`, `p6-wo-09-gate-round3.md`) are history.

## Tree identity (identical before and after the gate; log lines 3-6 and 1426-1429)

| Field | Value |
|---|---|
| HEAD | `3321533f1be6d77ea619df1e6882357c5c7ab836` |
| `git diff HEAD --binary` digest (excluding `docs/agent-runs/phase-06/`) | `7d3823e5049a47b40cbb76e61d92442f33f67c83c534335e0d590284c18714c7` (tracked files unchanged since round 2) |
| Untracked files (excluding `docs/agent-runs/phase-06/` and ignored paths) | 73 files, aggregate sha256 `df986d2452df1aba02c6e0b9309bafbb7dda8dba0406bb5d5cf58faed2351776` |

## `sbt -batch check`: EXIT 0 (log line 1406)

| Project | Passed | Failed |
|---|---:|---:|
| sparkAnalytics | 67 | 0 |
| core | 769 | 0 |
| hadoop | 682 (1 skipped) | 0 |
| entityResolution | 292 | 0 |
| adversarial | 912 | 0 |
| meta-build (VersionLedgerSpec) | 83 | 0 |

The gate marker was recorded by the build (line 1405). The `evaluate:`, `queue:` and `candidate-recall:` lines in the log are the expected output of existing entity-resolution negative tests.

## Determinism double run on the current tree (log lines 1407 to 1424)

The replay of the documented LocalRun command into `target/phase6/spark-gate-r4` exited 0 with run `run-9e35908d2405e70f02d7e11b7fb56137` and configHash `sha256:8cca54b54397b3deb34ce06f2fa4e71bec3982df7e498fa5e0207a985b6764b3`. Both equal those of the R11 run (`target/phase6/spark-r11`).

- The comparison printed inside the raw log: `DIGESTS_EQUAL_IGNORING_CONTENTHASH True` (replay `_table-digests.json` against `r11-run-manifests/_table-digests.json`).
- 57 invariants checked, 0 invariant failures.
- Sidecars and the 32 lineage files (no `.crc` sidecars) are saved in `p6-wo-09-gate-r4-run-manifests/`.

## Not run

The bounded EMR Spark run is **NOT RUN**, deferred to after Phase 14 (no `human-gate-emr-spark-run.md`; the Scala 2.12 versus 2.13 runtime question is open).
