STATUS: DONE
OWNER: storage-engineer
WORK ORDER: P13B-B4-REPAIR-02 (docs/agent-runs/phase-13b/work-orders/P13B-B4-REPAIR-02-storage-engineer.md; source review finding P13B-R6-06). The duplicate-key checks in `DynamoKeyValueStore` batchGet and batchPut now compare keys in canonical form (`AttributeValue.canonical`), so "1" and "1.0" are caught locally before any request is sent. Two tests show this; both failed before the change.

FILES CREATED: none

FILES MODIFIED:
- /Users/ktran/Downloads/cs441/ScholarChain/modules/storage/src/main/scala/org/scholarchain/storage/aws/DynamoKeyValueStore.scala
  - New private helper `canonicalKey(k: ItemKey)`: the partition and sort values are put through `AttributeValue.canonical`.
  - New private helper `hasDuplicateKeys(ks) = ks.map(canonicalKey).distinct.size != ks.size`.
  - batchGet (was `keys.distinct.size != keys.size`) and batchPut (was `ks.distinct.size != ks.size`) now call `hasDuplicateKeys`.
  - The class scaladoc for batchGet and batchPut now says keys must be distinct in canonical form. No other behavior changed.
- /Users/ktran/Downloads/cs441/ScholarChain/modules/storage/src/test/scala/org/scholarchain/storage/aws/DynamoKeyValueStoreSpec.scala
  - Two new tests against the local AWS JSON stub:
    - "P13B-R6-06: BatchGetItem keys equal in canonical form (N 1 and 1.0) are duplicates, refused before any request"
    - "P13B-R6-06: BatchWriteItem keys equal in canonical form (N 1 and 1.00) are duplicates, refused before any request"
  - Each asserts: `server.requests.size == 0` after the duplicate call; the result is `Left(StorageError.Invalid("duplicate keys in one BatchGetItem"/"BatchWriteItem"))`; keys that differ in canonical form ("1" and "1.5") are still sent, giving exactly 1 request.
  - Both git-untracked files predate this run (P13B-B4 work), so `git diff` does not show these edits.

COMMANDS RUN:
1. `sbt -batch "storage/testOnly org.scholarchain.storage.aws.DynamoKeyValueStoreSpec"` (single combined test, before the fix): exit 1. Expected failure: `server.requests.size` was 1, expected 0.
2. Same command after splitting into two tests, still before the fix: exit 1, `Failed: Total 14, Failed 2, Errors 0, Passed 12`. Both new tests failed at "refused before any request" (obtained 1, expected 0).
3. `sbt -batch storage/test` (after the fix): exit 0.
4. `sbt -batch check`: exit 1. It stopped at the format check: "scalafmt: .../DynamoKeyValueStore.scala isn't formatted properly!". The PostToolUse format hook had not reformatted my edit. No compile or test step ran.
5. `sbt -batch storage/scalafmtAll`: exit 0, "Reformatted 1 Scala sources". This only rewrapped the scaladoc lines I edited.
6. `git -C <repo> diff -- modules/storage` (read-only): exit 0.
7. `sbt -batch check`: exit 0. The harness moved it to background task bmydtj1iw after 180 s; it completed with exit 0.
- I also ran read-only `grep`, `tail`, `ls -l` and `date` on the background output file while waiting.
- No AWS calls, $0.

TEST RESULTS:
- Before the fix (command 2): `[error] Failed: Total 14, Failed 2, Errors 0, Passed 12`. Both P13B-R6-06 tests failed with "refused before any request: Obtained 1, expected 0".
- After the fix, `sbt -batch storage/test`: `[info] Passed: Total 323, Failed 0, Errors 0, Passed 323`, `[success] Total time: 36 s`. DynamoKeyValueStoreSpec: 0 failed, 14 total.
- Final `sbt -batch check` (exit 0) per-module test totals:
  - 977, 69, 299, 814 (813 passed, 1 skipped), 101, 398, 323 (storage), 203, 1284. All have Failed 0, Errors 0.
  - `[success] Total time: 1421 s (0:23:41.0), completed Nov 18, 2026, 12:22:30 PM`.
  - Then the meta-build: `Passed: Total 127, Failed 0`, `[success] ... 12:22:31 PM`.
  - Sum across modules: 4468 tests (4467 passed, 1 skipped), plus 127 meta-build tests.
  - Full log: /private/tmp/claude-501/-Users-ktran-Downloads-cs441-ScholarChain/a87792e7-da08-45d0-93d6-0c6b338daa9b/tasks/bmydtj1iw.output (lines 3007-3024 hold the totals).

VALIDATION RESULTS:
- scalafmt check passed in the final `sbt -batch check` after `storage/scalafmtAll`.
- Compile passed for all modules.
- Invariant: the duplicate refusal now happens before any SDK call. The stub request count was 0 for both BatchGetItem and BatchWriteItem.
- Unchanged: the existing raw-duplicate tests (`Vector(key, key)`), the request-size limits, and the P13B-R4-06 canonical-send test all pass.

ASSUMPTIONS:
1. No configured table has an N key attribute (`Tables.scala` defines S keys only). The adapter's `checkKey` checks key names only, not types. So the tests use numeric values on the configured `t-run-ledger` (RunLedger) schema to exercise the N duplicate path through the real adapter. No schema or config change was made.
2. `AttributeValue.canonical` (storage-api) is the agreed canonical form, as the work order names it. I did not change storage-api.
3. The refusal message text is kept unchanged ("duplicate keys in one BatchGetItem" / "BatchWriteItem"), so existing callers and tests see the same error.

RISKS:
- No guard or permission block happened.
- I ran `sbt -batch check` twice, not once. The first run failed at scalafmtCheck before any compile or test. Between the two runs I ran a formatter-only `storage/scalafmtAll`. All sbt runs were one at a time.
- The passing `sbt check` was moved to the background by the harness (180 s foreground limit). The Stop hook kept reporting "the test marker is older than your source changes" while it ran. I did not touch `.claude/.last-test-run`. If the `--record` PostToolUse hook does not fire for a backgrounded Bash command, the marker may still be stale even though the check passed (exit 0, output above). The orchestrator may need to account for that.
- Pre-existing, not changed: the adapter does not check key attribute types against the schema (`checkKey` compares names only).
- The working tree has many other uncommitted Phase 13b changes in `modules/storage` (`ConditionalPut`, `LoadModel`, `NeptuneSubmit`, `RunLoader`, `InMemoryKeyValueStore`, specs) from earlier work orders. This run did not change them.

MANUAL ACTION REQUIRED: none

BLOCKED-ON OWNER: none

BLOCKED-ON EVIDENCE: none (no bounded load test is in scope for this repair, and none was run)

NEXT GATE: code-reviewer re-review of P13B-R6-06 (contract tests in DynamoKeyValueStoreSpec), then the Phase 13b Part B human gate.
