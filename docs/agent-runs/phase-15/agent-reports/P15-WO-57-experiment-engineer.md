# P15-WO-57 experiment-engineer: EMR pending-work output, experiment-derive/3 (final report, condensed by the orchestrator)

STATUS: DONE.

## Change
- `experiments/derive/derive_tables.py` (rule experiment-derive/3): a new `emr_metrics()` reads `emr/<sub>/cloudwatch-emr-metrics.json` through the SHA256SUMS-checked `use()`. For each EMR run it writes:
  - `emr-metrics.csv`, with the columns cluster, label, at (UTC), atRaw and value. Every label and every point is written.
  - `emr-metrics.svg`, with three panels on one UTC axis: pending work (ContainerPending, AppsPending, CoreNodesPending, TaskNodesPending), capacity (TotalUnitsRequested, TotalUnitsRunning, CoreNodesRunning) and YARN memory.
  - `provenance.emrMetrics`, with each label's points (0 included), max and first max time.

  It refuses with exit 2 and writes nothing on a repeated label, unpaired Timestamps and Values, a value that is not a number, or a timestamp without a zone.
- `experiments/derive/derive_all.py` (experiment-derive-all/2):
  - it refuses a provenance whose deriveVersion does not match;
  - it checks the per-run `expectOutputs`.
- `experiments/derive/final-runs.json`: `expectOutputs` for the 5 EMR runs (A1-r5, A3-r5, B1 raw-run-03 and raw-run-04, B3). No run was added or removed.
- Tests:
  - `experiments/tests/test_wo57.py` and `wo57_logs.sh` are new;
  - `mutants.py` gains M253 to M271;
  - `test_wo55.py` has one version assertion changed.
- `experiments/README.md`: rule versions and a paragraph on EMR pending work.

## Tests
- Fail-before (`wo57-fail-before.log`): 14 tests, failures=6 and errors=7, exit code 1.
- Pass-after (`wo57-pass-after.log`): 14 tests OK, exit code 0.
- Full suite with mutants (`experiment-tests-wo57.log`): 404 tests OK; 269 of 269 mutants killed; exit code 0.
- A golden test pins the experiment-derive/2 bytes. It was added after the first M265 survived.

## Trial generation (target/, gitignored)
- 44 indexed files on 12 steps; combine chain problems: none; accountCheck passed. The replay is byte-identical.
- INDEX.json `f977e799…`; SHA256SUMS `9d74b142…`.
- Against the committed set:
  - All 34 old files other than provenance and the index are byte-identical.
  - The non-EMR provenance files differ only in deriveVersion.
  - The EMR provenance files gain entries.
  - The 10 new files are emr-metrics.csv and .svg for each of the 5 EMR runs.

## Peak pending work (UTC)
| Run | ContainerPending peak | AppsPending peak |
|---|---|---|
| A1-r5 | 12 at 2026-11-21T22:52:00Z | 1 at 22:51:00Z |
| A3-r5 | 16 at 2026-11-21T23:17:00Z | 0 throughout |
| B1 raw-run-03 (attempt 7) | 14 at 2026-11-22T06:46:00Z | 1 at 06:45:00Z |
| B1 raw-run-04 (attempt 8) | 12 at 2026-11-22T08:49:00Z | 1 at 08:48:00Z |
| B3 | 32 at 2026-11-22T14:49:00Z | 0 throughout |

Labels with 0 points in every run: TotalNodesRequested, TotalNodesRunning, TaskNodesRunning and TaskNodesPending. A1-r5 and A3-r5 also have none for TotalUnitsRequested and TotalUnitsRunning.

## Limits kept
- No AWS command, no sbt and no commit.
- Raw data and `verification/derived/` were not touched.
- No guard block.

## Next
1. code-reviewer reviews the change.
2. The orchestrator regenerates the derived set into `verification/derived/`.
3. documentation-engineer updates `docs/experiments.md` §6.
