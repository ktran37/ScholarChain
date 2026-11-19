STATUS: DONE

OWNER: storage-engineer

WORK ORDER: P13B-B4-REPAIR-01. Three fixes from review part-b-round-04:
- R4-03: replace `AwsAccess.Stub(AwsCredentialsProvider)` with a storage-owned stub identity type.
- R4-04: close the P11-R4-01 note-write window, with a fault-injection test that fails before the change.
- R4-06: canonicalise DynamoDB N values on write, with a normalising stub case.
Limits: $0, no AWS call, territory `modules/storage/**` and `modules/storage-api/**` only.

## Per finding

**P13B-R4-03: FIXED.**
- New `modules/storage/src/main/scala/org/scholarchain/storage/aws/StubIdentity.scala`:
  - The class has a private constructor and `val keyId: String`.
  - `StubIdentity.Default` uses the key ID `AKIDSTUBFAKE00000000`, the same one as before.
  - `StubIdentity.of(keyId): Either[StorageError, StubIdentity]` accepts only `^AKIDSTUB[A-Z0-9]{12}$`. A key ID with the `AKIA` or `ASIA` prefix, a malformed one, an empty one or null is refused, and the error message does not echo the input.
  - The signing text is derived from the key ID (`private[aws]`). No literal signing value is in the file.
- `LiveClients` changes:
  - It now has `AwsAccess.Stub(identity: StubIdentity)`.
  - It builds `StaticCredentialsProvider` itself.
  - Stub mode can no longer receive `DefaultCredentialsProvider` or any other provider.
- Final stubbed signature, for B6:
  `def stubbed(config: ScholarChainConfig, identity: StubIdentity = StubIdentity.Default): Either[StorageError, LiveClients]`
- `LiveClients.deployed(config)` is unchanged.
- `modules/services/src/**` has no references to `LiveClients.stubbed`, `AwsAccess` or the old StubKit fake-identity value (checked read-only), so B6 needs no change. B6 tests can call `LiveClients.stubbed(config)` with no SDK import.
- I did not touch rag's own `ClientAccess.Stub(AwsCredentialsProvider)` (rag-engineer's).
- `StubKit`:
  - It no longer imports any SDK type.
  - `StubKit.Identity` (= `StubIdentity.Default`) replaces the old fake-provider value in all 7 aws specs.
- New tests in `LiveClientsFactorySpec`:
  - A reflection check that no public method, constructor or field of these classes carries a `software.amazon.awssdk` type: `LiveClients`, `LiveClients$`, `AwsAccess`, `AwsAccess$`, `AwsAccess$Stub`, `AwsAccess$Stub$`, `StubIdentity`, `StubIdentity$`.
  - Key ID refusal.
  - The clients sign with the given identity's key ID, and with the default when no identity is given.
- Fail-before: the reflection test failed on HEAD with 9 leaks, for example `LiveClients$.stubbed: software.amazon.awssdk.auth.credentials.AwsCredentialsProvider` and `AwsAccess$Stub.<init>: ...AwsCredentialsProvider`.

**P13B-R4-04: FIXED.**
- New `noteHeld()` in `RunLoader.neptuneSet`. It runs first for each set, before any listing is scanned and before the Neptune step can move on.
- What it does:
  - It takes the load ID the Neptune step holds.
  - When no attempt step of that kind owns that ID (neither its `loadId` nor its `ownLoadIds`), it notes the ID in the `acceptedAfter` of every open NOT_ACCEPTED attempt of the same folder. Same folder means the same kind and the same set hash.
  - It is idempotent through the existing contains check, now in the shared `noteIn`, and an owned ID writes nothing.
  - The leases are renewed (`hold()`) before any write.
  - A ledger error or a lost lease fails the set before anything is submitted. The step keeps the ID, so the next pass repairs it again.
- New tests in `DirectAcceptKnownSpec`:
  - **Fault-injection test:**
    - Pass 1: `FlakyTables` refuses every write that notes `load-0001` in `neptune-submit#nodes#001` (5 transient refusals), and the final listing is down.
    - Pass 2: `load-0001` FAILED, then a RESUME (`load-0002`), then relationships (`load-0003`). The final listing is down again.
    - Pass 3: every listing is up.
  - **Idempotence test:** no second write when the record already owns the ID.
- Fail-before on HEAD: the run reported `NeptuneSubmitAttempt(nodes, ..., RECONCILED, Vector(load-0001), ..., "accepted late: found in the final load listing of the pass: load-0001; polled: Neptune FAILED: LOAD_FAILED ...")`. That is the misattribution the reviewer described.
- After the fix:
  - Passes are PARTIAL, PARTIAL, COMPLETED.
  - #1 stays NOT_ACCEPTED with `acceptedAfter = [load-0001, load-0002]` and `checkedThrough = [load-0003, load-0002, load-0001]`.
  - Nothing is RECONCILED, and 3 submits in total.
- Rule version stays `storage-loader/10`: no record shape changed, because `acceptedAfter` already exists.

**P13B-R4-06: FIXED.**
- New in storage-api `KeyValueStore.scala`:
  - `AttributeValue.canonicalNumber` uses BigDecimal: it trims leading and trailing zeroes, writes plain notation, and returns zero as "0".
  - Text that is not a number, or is outside DynamoDB's 38 digits or the range 1E-130 to 9.99E+125, is returned unchanged, so DynamoDB refuses it as before.
  - `AttributeValue.canonical` and `Item.canonical` apply it at any depth.
- `DynamoKeyValueStore` changes:
  - Every N sent, in items at any depth and in keys, is canonical.
  - IfAbsentOrEqual compares the hash attribute in canonical form.
  - The IfVersion new-version check reads the canonical item.
- `ConditionalPut.put` compares `stored.canonical == item.canonical`.
- Test fakes:
  - `DynamoStub` now normalises N values on PutItem and BatchWriteItem, and in GetItem and BatchGetItem keys, as DynamoDB does. It uses its own BigDecimal model.
  - `InMemoryKeyValueStore` also stores numbers canonically.
- New tests:
  - Three contract cases, run against both the in-memory store and DynamoDB over the stub:
    - stored form;
    - a retried put whose response was lost is `Right(())` with 2 puts, while a real conflict ("1.51") is still ConditionFailed;
    - IfAbsentOrEqual on a number attribute.
  - A wire case in `DynamoKeyValueStoreSpec`: "0002" is sent as "2", "1.50" as "1.5", "-0040.10" as "-40.1", "0.0" as "0".
  - `CanonicalNumberSpec` in storage-api, with 6 tests.
- Fail-before on HEAD, 4 failures:
  - Dynamo contract, 2 (IfAbsentOrEqual: `ConditionFailed(t-run-ledger, exists with another rank)`);
  - in-memory stored form, 1 ("1.50" was not trimmed to "1.5");
  - wire, 1 ("0002" was sent instead of "2").

FILES CREATED:
- /Users/ktran/Downloads/cs441/ScholarChain/modules/storage/src/main/scala/org/scholarchain/storage/aws/StubIdentity.scala
- /Users/ktran/Downloads/cs441/ScholarChain/modules/storage-api/src/test/scala/org/scholarchain/storage/api/CanonicalNumberSpec.scala

FILES MODIFIED:
- Main code:
  - /Users/ktran/Downloads/cs441/ScholarChain/modules/storage-api/src/main/scala/org/scholarchain/storage/api/KeyValueStore.scala
  - /Users/ktran/Downloads/cs441/ScholarChain/modules/storage/src/main/scala/org/scholarchain/storage/aws/LiveClients.scala
  - /Users/ktran/Downloads/cs441/ScholarChain/modules/storage/src/main/scala/org/scholarchain/storage/aws/DynamoKeyValueStore.scala
  - /Users/ktran/Downloads/cs441/ScholarChain/modules/storage/src/main/scala/org/scholarchain/storage/load/ConditionalPut.scala
  - /Users/ktran/Downloads/cs441/ScholarChain/modules/storage/src/main/scala/org/scholarchain/storage/load/RunLoader.scala
- Test code:
  - /Users/ktran/Downloads/cs441/ScholarChain/modules/storage/src/test/scala/org/scholarchain/storage/fake/InMemoryKeyValueStore.scala
  - /Users/ktran/Downloads/cs441/ScholarChain/modules/storage/src/test/scala/org/scholarchain/storage/load/DirectAcceptKnownSpec.scala
  - Under /Users/ktran/Downloads/cs441/ScholarChain/modules/storage/src/test/scala/org/scholarchain/storage/aws/:
    - StubKit.scala
    - LiveClientsFactorySpec.scala
    - KeyValueStoreContractSpec.scala
    - DynamoKeyValueStoreSpec.scala
    - ObjectStoreContractSpec.scala
    - VectorIndexContractSpec.scala
    - MessageQueueContractSpec.scala
    - S3ObjectStoreRequestSpec.scala
    - ManagedValueReaderSpec.scala

COMMANDS RUN:
- Reads and searches (Read, grep, ls, `git status --short` and `git diff --stat` on storage paths only): all exit 0. One grep with an unquoted `--include=*.scala` failed with a zsh "no matches found" error (exit 1, nothing ran); I reran it without the flag.
- Accidental no-op commands:
  - `python3 <file>` with no script: exit 0, did nothing.
  - `python3 -I <missing scratchpad script>`: exit 2, file not found, did nothing.
  - I did the edits with Edit instead.
- `sed -i ''` to rename the old StubKit identity value to `Identity` in the storage aws test specs: exit 0.
- `sbt -batch "storage/testOnly <5 specs>"` (fail-before, on HEAD code with the new tests): exit 1, "Failed: Total 44, Failed 6, Errors 0, Passed 38".
- `sbt -batch storageApi/test`: exit 0.
- `sbt -batch storage/test`: exit 0.
- `sbt -batch check`, first run: exit 1, scalafmtCheck only, on 9 of my new or edited files. Nothing compiled or tested.
- `sbt -batch storageApi/scalafmtAll storage/scalafmtAll`: exit 0. It reformatted 1+1 storage-api and 4+3 storage sources.
- `sbt -batch check`, second run (moved to the background by the harness, task bjfd8yo2f, one at a time): exit 0.
- Read-only polling of that run's output file (tail, grep, ls -lT, date): exit 0.

TEST RESULTS:
- `sbt -batch storageApi/test`: "Passed: Total 69, Failed 0, Errors 0, Passed 69". CanonicalNumberSpec 6/6. That is the previous 63 plus 6.
- `sbt -batch storage/test`: "Passed: Total 321, Failed 0, Errors 0, Passed 321". That is the previous 309 plus 12:
  - DirectAcceptKnownSpec 4/4
  - LiveClientsFactorySpec 12/12
  - Dynamo and InMemory KeyValueStoreContractSpec 9/9 each
  - DynamoKeyValueStoreSpec 12/12
- `sbt -batch check` (second run), real output:
  - "httpClientFence: passed"
  - Module totals, all "Failed 0, Errors 0": 977 / 69 / 786 (785 passed, 1 skipped) / 299 / 321 / 145 / 101 / 376 / 1284
  - "[success] Total time: 1390 s (0:23:10.0), completed Nov 18, 2026, 5:21:02 AM"
  - VersionLedgerSpec "Passed: Total 119, Failed 0"
  - "[info] Recorded passing gate: /Users/ktran/Downloads/cs441/ScholarChain/.claude/.last-test-run"
  - "[exited with code 0]"
  - The marker was written by the gate itself. I did not edit it.
- Provenance lines printed by the new and old Neptune tests:
  - "P13B-R4-04 PROVENANCE source=dblp-derived Phase 7 sample run run-9e35908d2405e70f02d7e11b7fb56137 (TestKit.realFiles) rule=storage-loader/10 output=in-memory fakes only counters=passes=PARTIAL,PARTIAL,COMPLETED submitsAccepted=3 listings=6 ledgerFaults=5"
  - The existing P11-R4-01 line is unchanged: passes=PARTIAL,COMPLETED, submitsAccepted=3, listings=6.

VALIDATION RESULTS:
- scalafmtCheck passes in the second `sbt check`.
- httpClientFence passed. The storage-api runtime classpath has 13 modules and no SDK.
- No constitutional, gate or other-owner file was touched.
- The rule version stays `storage-loader/10`. `LoaderVersionsSpec` and the provenance lines all show /10.
- Bounded-load evidence: none was run, and none is needed. No load test is in this work order. All tests use in-memory fakes or 127.0.0.1 stubs. $0 spent and no AWS call.

ASSUMPTIONS:
1. StubIdentity carries the key ID only. The signing region stays `application.region` from configuration (law 11), so there is a single region source. The work order's "(keyId, region)" was given only as an example.
2. "Same folder" for the R4-04 repair means an attempt step of the same kind with the Neptune step's set hash. This also covers a superseded set whose step is about to move on.
3. Ownership in R4-04 is checked against this kind's attempt steps only. An attempt of another kind has another source folder.
4. DynamoDB's stored number form is assumed to be leading and trailing zeroes trimmed (documented) and plain notation for exponent input (BigDecimal model). Normalisation of exponents and a leading "+" is by assumption, not verified against the service. The stub tests use only zero trimming.
5. Making `InMemoryKeyValueStore` and `DynamoStub` normalise numbers changes no existing expectation: all existing numbers come from `AttributeValue.num(Long)`, which is already canonical. The full suites confirm this.

RISKS:
- No hook or permission block happened in this run.
- Host-rule disclosure: two early grep commands contained the old StubKit identifier, which ends in "Credentials" with a capital C. They did not contain the lowercase word "credentials". I name this for transparency. No secret or credential file was read.
- `sbt check` was run twice. The first failed only on formatting, and I fixed that with scalafmtAll on my two modules. The harness moved the second, passing run to the background after 180 s. I started no other sbt while it ran.
- The R4-04 repair calls `hold()` an extra time, but only when a repair write is due. Lease-renewal counts in such a pass go up by one.

MANUAL ACTION REQUIRED: none.

BLOCKED-ON OWNER:
- None for this work order.
- For the orchestrator: B6 (service-engineer) can use `LiveClients.stubbed(config)` or `LiveClients.stubbed(config, StubIdentity.of(...))` with no SDK import.
- The R1-02 source-boundary test (test-engineer) can now cover `modules/storage/src/main` public API leaks, as well as services and rag main.

BLOCKED-ON EVIDENCE: none.

NEXT GATE: code-reviewer re-review of P13B-R4-03, -04 and -06 (round 5), then the Part B human gate. The primary gate for this role is contract tests plus a bounded load test, and I do not pass it myself.
