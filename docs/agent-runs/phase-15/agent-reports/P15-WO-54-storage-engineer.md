# P15-WO-54 storage-engineer: wording, test gaps, emit (final report, condensed by the orchestrator)

STATUS: DONE.

## Changes

- `RunLoader.scala` (`a6d3b08a…6716`):
  - `emit(line: => String)` is now by name, so the line is built inside the try.
  - New defaulted constructor parameter `failureEvent: RunLoader.FailureEvent = NeptuneFailure.event`. It is the test seam; existing callers compile unchanged.
  - `logFailure` calls it. The class doc is updated.
- `NeptuneLoad.scala` (`2629816a…6682`), comment only:
  - Earlier passes FAILED, and their cause was not recorded before /13.
  - /13 recorded LOAD_CANCELLED_DUE_TO_ERRORS with one OUT_OF_MEMORY_ERROR (totalRecords 61,752, insertErrors 2; `verification/b4-diagnose/`).
  - B4 completed at LOW on db.r6g.large (`verification/b4-rerun/`).
  - Caveat: the instance class changed at the same time, so the run does not show which change was needed.
- `LoadModel.scala` (`b2111ec6…3d886`), comment only: a "P15-WO-54 (no new rule version, as P15-WO-41)" note.
- `NeptuneParallelismSpec.scala` (`15676128…3967`), doc only: the same wording, and the corrected test-1 doc (it fails at the settings-default assertion).
- New tests:
  - `RunLedgerCreateSpec.scala` (`182f54df…a393`, 5 tests): `RunLedger.create` with different content returns None and stays at v1; a ConditionFailed race returns None; the caller's own retried write is recognised.
  - `NeptuneFailureEdgeSpec.scala` (`10624860…f283`, 5 tests): the failure step is written but the `neptune#<kind>` record fails; the sink throws; building the line throws, both after a recorded failure and when it is not recorded; a COMPLETED load never calls the builder.
- The rule version stays `storage-loader/14`.

## Evidence (`verification/test-logs/`)

- `wo54-fail-before.log` (`e81af0a5…64d5`):
  - Run on the final test text with the main sources at HEAD, except that RunLoader keeps the seam and only `emit` is changed back to by value. The diff is in the header.
  - Result: "Failed: Total 10, Failed 2", sbt exit code 1. The two failing tests are the two tests of the `emit` change; the other 8 pin existing behaviour.
  - **Mutation run, in the same log:**
    - Change: `.create(` → `.record(` in `recordFailure`, plus `.map(_._2)` so that it compiles.
    - Result: "NeptuneFailureEdgeSpec … failure step written but the neptune#nodes FAILED record fails … :162" is killed (version 1 → 2); "Failed: Total 25, Failed 1", exit code 1.
    - NeptuneFailureSpec and NeptuneParallelismSpec all pass under the mutant, which confirms that it survived before this order.
    - RunLoader sha256 is the same before and after the restore ("equal to before: yes").
- `wo54-pass-after.log` (`f67e14e1…a234`): 25 of 25 across the 4 classes, exit code 0.
- `sbt-check-wo54.log` (`58de7196…fb99`):
  - Ran 01:18:48Z to 01:45:45Z, exit code 0, `[success] Total time: 1605 s`.
  - Every module Failed 0. Storage: 414 tests (404 + 10). VersionLedgerSpec 127/127.
  - Passing gate recorded. `[error]` 0, `==> X` 0.
  - After the run, the 6 changed storage files still match the hashes in the log header.

## Assumptions and risks reported

1. **No rule-version bump.** Item 4 changes error-path behaviour only. Before, a non-fatal exception while building the line crashed the pass after the failure step was written. Now the line is dropped and the pass continues. Nothing that a pass writes changes. If the reviewer judges this to be a loader behaviour change, the fix is to bump to /15 and update about 19 test literals.
2. An injection seam (`failureEvent`) is needed, because no real input throws there.
3. The fail-before variant is equivalent to HEAD's behaviour, but not byte-for-byte HEAD.
4. The mutation section is in the fail-before log, because only three log paths were allowed.
5. "db.r6g.large" in the comments comes from `run-status.md` and commit `eb18836`; the b4-rerun files do not name the instance class.
6. RunLoader's constructor gains a defaulted fifth parameter. services and tests/adversarial compiled and passed.
7. The `sbt check` covered the tree with WO-53's changes in it.
8. Still open: `docs/storage.md` says MEDIUM (documentation-engineer). No guard block.
