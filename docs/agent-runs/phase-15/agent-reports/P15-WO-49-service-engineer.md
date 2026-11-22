# P15-WO-49 service-engineer: route loader failure events through the GatedLog (final report, condensed by the orchestrator)

STATUS: DONE.

## Change

- **`modules/services/src/main/scala/org/scholarchain/services/batch/BatchMain.scala`** (`cdd8967b…dc02`, +15/-5).
  - Adds `LoaderFamily.loadEvents(log: LogSink): LoadEvents = (json: String) => log.line(json)`.
  - `new RunLoader(LoadPorts(...), settings, Sleeper.real, loadEvents(log))`, where `log` is the dispatcher's `GatedLog`.
  - The `GatedLog` and `BatchMain` doc comments now name the `neptune_load_failed` line.
- **`modules/services/src/test/scala/org/scholarchain/services/BatchMainSpec.scala`** (`70df3387…3e27`, +274, appended).
  - Fakes: `FirstLoadFails`, where load-0001 is FAILED and later loads are COMPLETED; `HoldFailureStep`, which holds the `neptune-failure#` ledger put until it is released; `sampleObjects()`, which seeds the Phase 7 sample run.
  - Test 1: "P15-WO-49: a neptune_load_failed line goes through the run's log, before the one batch_run line".
  - Test 2: "P15-WO-49: a neptune_load_failed line after the gate is closed is dropped and counted; batch_run stays last".
- Both files were reformatted with `scalafmtOnly` (line wrapping only, by the engineer's report).
- No CLI flag was added and `CodeVersion` is unchanged (`services-batch-main/3`). `modules/storage/**`, `experiments/**`, `infra/**` and `scripts/**` were not touched.

## Evidence

- **Fail-before** (production code unchanged at HEAD `50a41fd`; log `verification/test-logs/wo49-fail-before.log`):
  - Test 1 fails at `BatchMainSpec.scala:1179` ("obtained 0"). The event went to stderr.
  - Test 2 fails at `:1253` ("the late event reached the gate").
  - Result: "Failed: Total 30, Failed 2, Errors 0, Passed 28".
- **Pass-after** (`verification/test-logs/wo49-pass-after.log`): "Passed: Total 30, Failed 0".
- **`sbt check`** (`verification/test-logs/sbt-check-wo49.log`, `a44642b7…8437`):
  - started 21:33:03Z, finished 21:59:03Z, exit code 0;
  - `[success] Total time: 1551 s`; every module Failed 0;
  - services 257 tests (255 at WO-48); BatchMainSpec 30/30;
  - both `P15-WO-49 PROVENANCE` lines present; 0 `[error]` lines.
- The engineer ran BatchMainSpec five times in sequence. Runs 1 to 3 were test debugging: test 2 first seeded the store on the dispatcher thread, so it never reached the put within 30 s. Run 4 was the clean fail-before run and run 5 the pass-after run.

## Assumptions and risks reported

1. Test 2 ends the run with an interrupt of the dispatcher (INTERNAL, exit 8) while the put is held, not with a `--max-seconds` timeout. Both go through the same `unfinished` path, and a 1-second timeout would be flaky.
2. The dropped count is read through the existing `gatedPorts` test seam.
3. The tests read storage's Phase 7 fixture in place and read-only, with no copy.
4. `CodeVersion` is not bumped.

Risks: the cross-tree fixture dependency; after a late drop the event exists only in the ledger failure step; 14 `neptune_load_failed` lines still reach stderr from storage and adversarial tests that use the storage default sink (test noise only). No guard or permission block.
