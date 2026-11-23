# P15-WO-55 experiment-engineer: derived tables, plots, UTC, masking, reproducible script (final report, condensed by the orchestrator)

STATUS: DONE.

## Commands

**Regenerate the derived set** from the repository root, into a NEW directory:
`python3 -I experiments/derive/derive_all.py --list experiments/derive/final-runs.json --out <new directory>`

**Redact C attempt 1:**
`python3 -I experiments/derive/redact_raw.py --raw target/experiments/p15-c-embedding-backlog/raw-run-01 --runner-dir target/experiments/p15-c-embedding-backlog/20261121T175656Z --no-raw-sums --out docs/agent-runs/phase-15/verification/experiments/p15-c-embedding-backlog/raw-run-01/`

## Files

**New:**
- `experiments/derive/derived_output.py` (`6b5ef260…526b`). Rule experiment-derived-output/1: UTC conversion, account masking and a fail-closed check.
- `experiments/derive/derive_all.py` (`4b8a9dfa…1612`). Rule experiment-derive-all/1.
- `experiments/derive/final-runs.json` (`e14784a4…f0`). The committed run list.
- `experiments/tests/test_wo55.py` (`79cb1993…c6b1`). 25 tests.
- `experiments/tests/wo55_logs.sh` (`7b2376ab…2410`).

**Modified:**
- `experiments/derive/derive_tables.py` (`50afc631…92f5`). Now experiment-derive/2.
  - E-r2 `modes.csv` (11 groups × graph-only, vectors-only and fused; recall, hit rate, MRR, recall/precision@5/10 and nDCG@5/10) and `answers.csv` (answered and abstained per group, plus the unsupported row: 8 queries, 8 abstained).
  - New SVG plots: D latency and throughput by clients, EMR capacity over time, E modes.
  - Every timestamp is in UTC; the raw value is kept in `atRaw`.
- `experiments/derive/redact_raw.py` (`2d523a15…9279`). Adds `--no-raw-sums`; the rule stays experiment-redact/3. The flag refuses a directory that has sums, a non-regular file, an `--out` inside `--raw`, and a file that changes during the run. Without the flag, behaviour is unchanged.
- `experiments/pipeline/combine_stages.py` (`6a646fd1…f2f5`). Now experiment-combine/2: UTC timestamps and fail-closed masking.
- `experiments/tests/mutants.py` (`d007e50f…8deca`). Adds M222 to M244.
- `experiments/tests/test_wo53.py` (`e59029fc…838deca`). The expected copies-only ledger is now 9,700, or 9,700 + 300 when the C-r2 redacted copy exists.
- `experiments/README.md` (`573c6ef2…5198`). Documents `--no-raw-sums` and adds a "Derived tables and plots (P15-WO-55)" section.

## Evidence

**Test logs** (`verification/test-logs/`):
- `wo55-fail-before.log` (`628693c8…c6b1`): "Ran 25 tests … FAILED (failures=18, errors=5)", exit 1. The 2 tests that pass are the default-unchanged guards.
- `wo55-pass-after.log` (`e3607e9e…6478`): "Ran 25 tests … OK", exit 0.
- `experiment-tests-wo55.log` (`d18f150e…8f6e`): "Ran 388 tests … OK"; "mutants: 242; killed: 242; problems … 0"; exit 0.

**Reproducibility.** Two `derive_all` runs gave byte-identical trees: 34 files plus INDEX.json and SHA256SUMS. The output contains no clock values and no absolute paths. Every raw input matched its SHA256SUMS.

**Masking.** The INDEX `accountCheck` passed: 1 known ID, 34 files checked. Combined A and combined B each masked 2 ARNs.

**UTC.** These rows and timestamps were converted from −06:00:
- `capacity.csv` rows: A1 6, A3 6, B1-03 9, B1-04 9, B3 9;
- combined summaries: A 24 timestamps, B 36.

C and F were already in UTC.

**Runs labelled FAILED.** INDEX carries each run's status, so C-r2, C-r3 and B4-r3 (inside combined B) appear as FAILED. They are not dropped.

**Plots.** Rendered to PNG and checked by eye.

## Risks reported

1. **Combined B cost changed** from $0.3723 to $0.4040. `final-runs.json` passes `--er-task-usd-per-hour 0.24132`, the value the B2 manifest states (a test checks this quote). The earlier orchestrator output in `target/derived/phase-15-20261123T022508Z/` is superseded.
2. **`test_wo53` expected value.** The uncommitted C-r2 redacted copy adds 300 vectors to the copies-only ledger, so the expected value now accepts both states.
3. **Safety check.** A built-in Claude Code safety check denied one command: "Dangerous rm operation detected in `rm -f $S/*`". It was meant to clear the engineer's own scratchpad and test output. Nothing ran, and the command was not retried.
4. **INDEX and tool hashes.** INDEX records the tools' sha256, so a later tool edit changes INDEX.json but not the derived tables.
5. **C attempt 1 is not in `final-runs.json`**, because the work order does not name it.
6. **Limits.** No AWS command, no sbt, no commit. No raw directory, manifest or evidence was modified.
