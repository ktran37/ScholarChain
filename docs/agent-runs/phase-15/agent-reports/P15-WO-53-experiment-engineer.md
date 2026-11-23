# P15-WO-53 experiment-engineer: stage_run unreadable inputs, ledger layouts, citation test (final report, condensed by the orchestrator)

STATUS: DONE.

## Changes

- `experiments/pipeline/stage_run.py` (`2696a882…1e6e`; version experiment-pipeline/3 → /4).
  - A `head-object` read that exits with a non-zero code, or that returns output that is not a JSON object, now goes to `unreadable` with its key, the recorded value, the exit code and the first stderr line. It no longer counts as a "difference".
  - `input-checksum-check.json` now has the keys `{compared, read, differences, unreadable}`.
  - New error: "N staged input(s) could not be read (first: <key>; <first stderr line>); refusing: an unread checksum is not a comparison". A real checksum change is still reported as "changed since the earlier stages".
  - The check still refuses with exit 3 and never passes.
- `experiments/lib/sc_tools.py` (`78a2ad3f…c7`): `Tools.last_call` now keeps the exit code and the stderr head.
- `experiments/lib/sc_vectors.py` (`f813bcb8…6d0c`; ledger version /2 → /3).
  - `redacted_dirs()` reads both flat `<id>/` copies and nested `<id>/raw-run-NN/` copies.
  - `missing_raw_dirs` uses `has_redacted_copy()`. For the nested layout, a missing raw dir is excused only by the copy with the same `raw-run-NN`.
  - A loader pass with no `sparkRunId` is keyed by `(experimentId, startedAt)`, so a raw dir and its copy are counted once.
- `experiments/tests/fakes/aws` (`cb066cbe…c5`): a `head/<key>.error.json` file makes that read fail.
- `experiments/tests/mutants.py` (`14b66514…d8f4`): new mutants M213 to M221.
- `experiments/tests/test_retry_a_r3.py` (`813cbea2…da63`) and `test_retry_c_r2.py` (`30227e58…f1`): the runtime version assertions are bumped to /4 and /3.
- `experiments/README.md` (`eb84bc10…dd76`): documents the unreadable rule, the two copy layouts and the stale citations.
- New: `experiments/tests/test_wo53.py` (`d36baa0e…aa4`, 19 tests) and `experiments/tests/wo53_logs.sh` (`603bb419…a9`, which produces the two short logs).
- No committed manifest or evidence file was changed.

## Evidence (`verification/test-logs/`)

- `wo53-fail-before.log` (`388961fa…5`): HEAD `45b644d`. The final tests were run with stage_run, sc_vectors and sc_tools at HEAD.
  - Result: "Ran 19 tests … FAILED (failures=12, errors=2)", exit code 1.
  - Under the old code, the 2-input case reports "2 staged input(s) changed", which reproduces the B4-r1 mislabel.
  - 5 tests pass before the change because they guard existing behaviour. For the citation checks, mutants M220 and M221 provide the fail-before evidence.
- `wo53-pass-after.log` (`383e8fec…f09`): "Ran 19 tests … OK", exit code 0.
- `experiment-tests-wo53.log` (`c31e7cbd…c5e`): "Ran 363 tests … OK"; "mutants: 219; killed: 219; problems … 0"; exit 0.
- No sbt was run in this order; storage-engineer ran it under P15-WO-54.

## Validation

- The real vector ledger is unchanged at 10,000 used. With only the committed redacted copies (as after `sbt clean`), it now counts 9,700 instead of 1,303; B4's nested copy counts 8,397.
- The C-r2 copy exists only under `target/`, which accounts for the 300 difference. This predates WO-53 and is covered by the README's sbt-clean rule.
- Line citations: 11 in all.
  - Current: `RunOrder.scala:45-64`, `RunOrder.scala:51`, `run-experiment.sh:141`.
  - Wrong when written: r1's `LoadModel.scala:511`.
  - Right when written but since moved by WO-48 and WO-50: `LoadModel.scala:517`, `582-583`; `RunLoader.scala:1571-1588`, `1571-1623`, `1617`, `2404-2416`.
  - Removed by this order: `stage_run.py:513-516`.
  - The test matches citations by content. The current line numbers are in the `test_wo53.py` docstring.

## Assumptions and risks reported

- Any read that exits with a non-zero code, including a 404, counts as unreadable. A read that exits 0 but has no `ChecksumSHA256` still counts as a difference.
- The citation test uses read-only `git show` and needs commits `2fc9483`, `e10a978` and `0dc8b94`.
- **Guard block (verbatim):** "experiment-engineer may not write …/scratchpad/wo53_logs.sh (outside its owned territory)". The engineer stopped that path and put the script under `experiments/tests/` instead.
- The three logs under `docs/agent-runs/` were written by Bash redirection. The work order authorizes this, but it is the known gap 1A in the Write fence.
- The Stop hook fired twice on storage-engineer's in-progress files. The engineer did not run sbt.
