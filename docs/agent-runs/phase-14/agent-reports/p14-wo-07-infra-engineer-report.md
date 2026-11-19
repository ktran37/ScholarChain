# P14-WO-07 infra-engineer report (final message, saved by the orchestrator; condensed excerpt, the full text is in the session transcript)

STATUS: DONE. OWNER: infra-engineer.

FILES MODIFIED: `scripts/smoke-test.sh` (the 202 hand-off check requires exactly `.mode == "asynchronous"`, citing `QueryCommand.scala:10`, `Views.scala:29`, `docs/rest-api.md:596, 2074, 2084`; message and note updated); `scripts/test/fakes/curl` (the default 202 body takes its mode from `$FAKE_DIR/async-mode`, exit 97 if missing); `scripts/test/test-smoke-test.sh` (reads `ResponseMode.ASYNC`'s wire value from `QueryCommand.scala` and asserts `Views.scala` writes it, so the fake cannot drift; new cases: `async`, `synchronous`, `ASYNCHRONOUS` and a missing mode are refused with the exact message; `"asynchronous"` is followed to SUCCEEDED and "smoke test passed"); `scripts/README.md:124` (mode `"asynchronous"`). Historical evidence under `scripts/test/evidence/**` left unchanged.

TEST RESULTS: fail-before against the pre-fix script reproduces the live failure ("the 202 body does not follow the hand-off contract {queryId, mode: async, …}") and shows the old script accepted `async`; after: `bash scripts/test/test-smoke-test.sh` "PASS: 85 checks"; `bash scripts/test/run-all.sh` all 17 files PASS ("script test files failed: 0"). `bash -n` and `shellcheck -x` clean on the three changed scripts. sbt check not run (scripts only).

RISKS: `mutants.sh` not re-run (no new mutant for the mode value; the fail-before runs stand in). The live smoke has not been re-run with the fixed script.
