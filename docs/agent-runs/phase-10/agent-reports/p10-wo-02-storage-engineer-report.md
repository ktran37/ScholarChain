# P10-WO-02 storage-engineer report

Saved by the orchestrator from the agent's final hand-back (2026-11-15). Content as reported; layout condensed. Orchestrator verification is at the end.

STATUS: DONE

OWNER: storage-engineer

WORK ORDER: P10-WO-02. Add `QueryJob` (IfVersion state machine) and `IdempotencyKey` (IfAbsent, TTL) to the storage-api `Tables`, with contract tests; module tests then full `sbt check`, logged to `modules/storage-api/target/p10-wo-02/sbt-check.log`.

FILES CREATED:
- `modules/storage-api/src/main/scala/org/scholarchain/storage/api/schema/QueryJobs.scala` (`JobState`, `JobError`, `JobResult`, `QueryJobRecord`, `JobWrite`)
- `modules/storage-api/src/main/scala/org/scholarchain/storage/api/schema/IdempotencyKeys.scala` (`IdempotencyMode`, `IdempotencyRecord`, `IdempotencyDecision`)
- `modules/storage-api/src/main/scala/org/scholarchain/storage/api/schema/RuntimeFields.scala` (shared field shapes and bounds, secret and stack-trace guards, item helpers)
- `modules/storage-api/src/test/scala/org/scholarchain/storage/api/QueryRuntimeTablesSpec.scala` (18 tests)
- Logs: `modules/storage-api/target/p10-wo-02/sbt-check.log` (sha256 `d71336e4b46ab14bc82e2a94122902ce6f55935181fde53356dc90820ee2511b`), `storage-api-test.log`, `mutation.log`

FILES MODIFIED:
- `modules/storage-api/src/main/scala/org/scholarchain/storage/api/schema/Tables.scala`: adds `QueryJob`, `IdempotencyKey`, `queryRuntime`, `defined` (= `all ++ queryRuntime`); `TableNames.of` accepts logical IDs in `defined`; `all` unchanged.
- `modules/storage-api/src/main/scala/org/scholarchain/storage/api/KeyValueStore.scala`: doc comments only.
- Nothing in `modules/storage/**` (no loader or adapter references these tables); core, rag, services, `build.sbt`, infra, docs untouched; domain-engineer's uncommitted core changes left alone.

COMMANDS RUN:
1. `sbt -batch 'storageApi/scalafmtAll' 'storageApi/test'`: exit 0.
2. Mutation run: three temporary edits in main sources, `sbt -batch 'storageApi/testOnly org.scholarchain.storage.api.QueryRuntimeTablesSpec'`, originals restored from scratch copies and confirmed byte for byte with `cmp` ("RESTORED"): exit 1 as expected.
3. `sbt -batch check > modules/storage-api/target/p10-wo-02/sbt-check.log`: `SBT_CHECK_EXIT=0`.
4. Read-only commands (grep, sed, git status/diff, pgrep). One foreground `sleep 170` blocked by the harness (RISKS).

TEST RESULTS:
- `storageApi/test`: `Passed: Total 43, Failed 0, Errors 0, Passed 43` (EmbeddingPortsSpec 8, StorageApiSpec 17, QueryRuntimeTablesSpec 18 new).
- Fails before: the new spec does not compile before the change. Mutation run: `Failed: Total 18, Failed 3, Errors 0, Passed 15`, each mutation caught by its own test (SUCCEEDED → RUNNING allowed: "JobState: the exact transition table"; expiry `<=` → `<`: "decide: absent, replay ..."; `TableNames` checking `Tables.all`: "runtime tables are defined, accepted by TableNames ...").
- `sbt check` (`[success] Total time: 869 s`, `SBT_CHECK_EXIT=0`): per-project totals 886, 168, 292, 682 (1 skipped), 267, 43 (storageApi), 88, 1176, 93; 3,695 tests, 0 failed, 0 errors, 1 skipped.

VALIDATION RESULTS: scalafmt reformatted 4 files before tests; `scalafmtCheckAll` passes in `sbt check`. `TableSchema.violations` empty for both new tables. The cross-check "config-v1 dynamoDb logical table IDs are exactly the storage table schemas" still passes (`Tables.all` unchanged). Bounds tested against `ServiceLimits`: longest scoped key 449 bytes, longest jobId 68 bytes (under 2,048); largest SUCCEEDED item (300 KB inline answer plus maximum identity fields) under 400 KB.

ASSUMPTIONS:
1. New tables kept out of `Tables.all`, which must equal core's 16 `DynamoDbConfig.LogicalTableIds`; adding them would break storage and rag tests and needs a core change.
2. QueryJob also has TTL `expiresAt` and is disposable (operational state; evidence stays in `EvidenceBundle`, audit in `QuerySession`).
3. IdempotencyKey is IfAbsent only, even after expiry; an expired, not-yet-purged item is `ExpiredNotPurged`, not replaced. Allowing takeover of an expired key needs a human decision.
4. Timestamps ISO-8601 UTC strings; `expiresAt` epoch seconds.
5. Stage names belong to rag (shape `[A-Z][A-Z0-9_]{0,63}` only); route IDs and principal names chosen by service-engineer (shape only).
6. The canonical request form behind `requestDigest` is service-engineer's; it must exclude the `Authorization` header and the Idempotency-Key value.

RISKS:
- Harness block, verbatim: "Blocked: sleep 170 followed by: cd /Users/ktran/Downloads/cs441/ScholarChain grep -c . modules/storage-api/target/p10-wo-02/sbt-check.log grep SBT_CHECK_EXIT modules/storage-api/target/p10-wo-02/sbt-check.log. To wait for a condition, use Monitor with an until-loop (e.g. `until <check>; do sleep 2; done`). To wait for a command you started, use run_in_background: true. Do not chain shorter sleeps to work around this block." Waited with until-loops instead.
- Stop hook feedback mid-run, verbatim: "BLOCKED by verify-tests-ran.sh: the test marker is older than your source changes. ... Run: sbt check and fix failures before stopping. Do not edit .claude/.last-test-run." `sbt check` then finished with exit 0; the marker was not read or touched.
- The secret and stack-trace guards on `errorMessage` are deny-list matchers, not proof; writers should store a fixed message per code, never caught-exception text.
- No live AWS, so no bounded load test.

MANUAL ACTION REQUIRED: none for this work order. Later: decide whether expired idempotency keys may be taken over (Assumption 3).

BLOCKED-ON OWNER (follow-up, does not block this work order):
- domain-engineer: core `config-v1` `DynamoDbConfig` has no physical names for `QueryJob` and `IdempotencyKey`; needs two names and the `LogicalTableIds` change, after which storage-engineer moves the tables into the config-backed set. Until then `TableNames.of` accepts them but physical names cannot come from `config-v1`.
- infra-engineer (later): Terraform for both tables (partition key S, TTL on `expiresAt`).

BLOCKED-ON EVIDENCE: bounded load test not run (no adapter for these tables, no approved environment); that gate stays open.

NEXT GATE: contract tests plus bounded load test, `code-reviewer`; then P10-WO-03.

## Contract summary for service-engineer (as reported)

Package `org.scholarchain.storage.api.schema`. Physical names: `TableNames.of(Tables.QueryJob)`, `TableNames.of(Tables.IdempotencyKey)`; both in `Tables.queryRuntime` and `Tables.defined`, not `Tables.all`. Every read is a strongly consistent GetItem; an item with `expiresAt <= now` is absent.

`QueryJob` (codec `QueryJobRecord`, schema `query-job-v1`): partition `jobId` (S), no sort key; TTL `expiresAt` (N), fixed at creation. Attributes: `jobId` (`job-` + 8-64 of [0-9A-Za-z]), `queryId` (`IdFormat.isQueryId`), `sessionId`, `principal` (non-secret caller name, never the token or anything derived from it), `routeId` (`[a-z][a-z0-9.-]{0,63}`), `requestDigest` (`sha256:` + 64 hex), `status`, `version` (N), `stage` (optional), `createdAt`, `updatedAt`, `startedAt`, `finishedAt`, `errorCode`+`errorMessage` (together), `resultAnswerHash`, `resultBundleId`, `resultRecord` (inline answer JSON at most 300 KB), `schemaVersion`; other attributes refused on decode. States QUEUED, RUNNING, SUCCEEDED, FAILED, TIMED_OUT, CANCELLED; terminal SUCCEEDED, FAILED, TIMED_OUT, CANCELLED. Transitions: QUEUED → RUNNING/FAILED/TIMED_OUT/CANCELLED; RUNNING → RUNNING (stage must change)/SUCCEEDED/FAILED/TIMED_OUT/CANCELLED; nothing re-enters QUEUED; terminal never left. Writes: `QueryJobRecord.create(...)` QUEUED, version 1, IfAbsent, TTL 60 s to 30 days; `QueryJobRecord.transition(current, to, at, stage, error, result)` version+1 with `IfVersion("version", current.version)`, refusing terminal current state, illegal moves, same-stage RUNNING → RUNNING, expired job, `at` before `updatedAt`, SUCCEEDED without result, FAILED/TIMED_OUT without error, error on QUEUED/RUNNING/SUCCEEDED, result on non-SUCCEEDED. On `ConditionFailed`: re-read and decide again; never retry the same write. `JobError(code, message)`: code `[A-Z][A-Z0-9_]{0,63}`; message one line at most 512 bytes, refused with line break, tab, stack frame, qualified exception class, or secret-looking content. `JobResult(answerHash, bundleId, answerRecord)`; `Hashing.textHash(answerRecord)` must equal `answerHash`. Reads: `QueryJobRecord.liveFromItem(itemOpt, now)`; `QueryJobRecord.key(jobId)`.

`IdempotencyKey` (codec `IdempotencyRecord`, schema `idempotency-key-v1`): partition `scopedKey` = `<routeId>#<principal>#<clientKey>` (`IdempotencyRecord.scopedKey`/`.key`); `clientKey` 1-255 of `[A-Za-z0-9._~:+/=-]`; no part contains `#`; TTL `expiresAt`, 60 s to 7 days; no version attribute. Attributes: `scopedKey`, `routeId`, `principal`, `clientKey`, `requestDigest`, `mode` (SYNC/ASYNC), `queryId`, `sessionId`, `jobId` (required when ASYNC), `createdAt`, `expiresAt`, `schemaVersion`. Write: `IdempotencyRecord.createCondition` = IfAbsent only, never rewritten. `IdempotencyRecord.decide(storedItemOpt, routeId, principal, clientKey, requestDigest, now)`: `Absent` (create with IfAbsent; on `ConditionFailed` re-read and decide again), `Replay(stored)` (same digest; return the original outcome, start nothing), `Conflict(stored)` (different digest; write nothing; README maps to 409), `ExpiredNotPurged(stored)` (client must use a new key; service-engineer picks the status), `Left(Invalid)`. `IdempotencyRecord.jobLinkViolations(rec, job)` must be empty (same jobId, queryId, sessionId, principal, routeId, requestDigest; `rec.expiresAt <= job.expiresAt`).

## Orchestrator verification (2026-11-15)

- `modules/storage-api/target/p10-wo-02/sbt-check.log` ends `SBT_CHECK_EXIT=0`, 0 `[error]` lines, the nine `Passed: Total` lines match (sum 3695); sha256 matches the report. Copied with `SHA256SUMS` to `verification/p10-wo-02/`.
- `git status`: only `Tables.scala` and `KeyValueStore.scala` modified and the four new files under `modules/storage-api`, besides P10-WO-01's core files.
