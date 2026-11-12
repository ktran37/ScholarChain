# P7-WO-06 step 2 test-engineer final report (and the P7-WO-08 combined-tree gate run)

Saved by the orchestrator on 2026-11-12 from the agent's hand-back. Orchestrator checks (this is the P7-WO-08 gate evidence):
- Logs copied from `tests/adversarial/target/p7-wo-06b/` to `verification/p7-wo-06b/` (15 files).
- `sbt-check.log`: 0 lines starting `[error]`; all suites pass (867, 17, 292, 682 with 1 skipped, 88, 143, 969, meta-build 88); `[success] Total time: 910 s ... 10:52:12 AM`; `Recorded passing gate`; `SBT_CHECK_EXIT=0`; 0 Scala files under modules, tests, project newer than `sbt-check.started` (16:36:57Z).
- No munit `.fail` tag in tests/adversarial/src (`grep -rn '\.fail\b' tests/adversarial/src | grep -v 'graph.fail('` empty).
- Storage sources equal repair 05 baseline-2 (`shasum -a 256 -c`: 0 lines not OK).
- Mutation round B: "Failed: Total 57, Failed 12" as reported.
- New LOW defect P7-WO-06b-1 recorded as a condition before Part B (`work-orders/p7-wo-05-storage-engineer.md`).

```text
STATUS: DONE
OWNER: test-engineer
WORK ORDER: P7-WO-06 step 2 (repair 05; review round 13), tests/adversarial/** test sources only: remove `.fail` from the D1 test and assert REFUSED RUN_CONTENT_CHANGED; rewrite the DynamoDB same-run test; add round 13 findings 1, 2, 3, 5, 7 tests and cheap NITs; test-side mutations (logs tests/adversarial/target/p7-wo-06b/, reverted with Edit, sha256 checked); sbt -batch adversarial/test, then sbt -batch check (P7-WO-08 gate run); report production defects without fixing them.

FILES CREATED: logs (gitignored) tests/adversarial/target/p7-wo-06b/: baseline-0-tests.sha256 (39 files), baseline-0-production.sha256 (167 modules/**/src/main files), run-1..3.log, scalafmt.log, baseline-1.sha256, mutation-B.log, revert-B.log, production-check.log, adversarial-test.started, adversarial-test.log, final.sha256, sbt-check.started (2026-11-12T16:36:57Z), sbt-check.log. No tests/adversarial/src/main.

FILES MODIFIED (tests/adversarial/src/test/scala/org/scholarchain/adversarial/storage/; Edit, then scalafmt): P7ExportToLoaderSpec.scala, P7LoaderContentionSpec.scala, P7VectorMetadataSpec.scala, P7AffiliationAdversarialSpec.scala. No production, build, docs or docs/agent-runs file touched.

COMMANDS RUN:
- read-only cat, sed, grep, find, ls, git status, shasum: exit 0
- sbt -batch "adversarial/testOnly org.scholarchain.adversarial.storage.*" (run-1.log): SBT_EXIT=1, 3 of 57 failed, all test-side mistakes corrected: (a) assumed a 256-byte bound for "source" (real bound min(declared, 256); "source" declared 32 bytes, VectorIndexes.scala:158, :182); (b) a resume fixture hashed a Parquet entry with no part file; (c) expected FAILED entries from the late loader after takeover (it finds the taker's COMPLETED steps, ALREADY_LOADED)
- same (run-2.log): SBT_EXIT=0, 57/57
- sbt -batch adversarial/Test/scalafmt adversarial/Test/scalafmtCheck: FMT_EXIT=0 (2 files reformatted)
- same testOnly (run-3.log): SBT_EXIT=0, 57/57
- mutations B1a-B1d, B2a-B2d with Edit (mutation-B.log): SBT_EXIT=1, "Failed: Total 57, Failed 12" (expected 12)
- reverted with Edit; shasum -c baseline-1.sha256: SHA_CHECK_EXIT=0 (39/39); shasum -c baseline-0-production.sha256: PROD_SHA_CHECK_EXIT=0
- sbt -batch adversarial/test (background): ADVERSARIAL_TEST_EXIT=0
- sbt -batch check (background, after the last edit): SBT_CHECK_EXIT=0
- grep for munit `.fail` tags: exit 1 (no match)

TEST RESULTS (sbt-check.log; 0 [error]; no Scala file newer than sbt-check.started; final.sha256 equals baseline-1.sha256):
    [info] Passed: Total 867, Failed 0, Errors 0, Passed 867
    [info] Passed: Total 17, Failed 0, Errors 0, Passed 17
    [info] Passed: Total 292, Failed 0, Errors 0, Passed 292
    [info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
    [info] Passed: Total 88, Failed 0, Errors 0, Passed 88
    [info] Passed: Total 143, Failed 0, Errors 0, Passed 143
    [info] Passed: Total 969, Failed 0, Errors 0, Passed 969
    [success] Total time: 910 s (0:15:10.0), completed Nov 12, 2026, 10:52:12 AM
    [info] Passed: Total 88, Failed 0, Errors 0, Passed 88
    [info] Recorded passing gate: .claude/.last-test-run
    SBT_CHECK_EXIT=0
adversarial 959 -> 969 (+10 new; 2 rewritten; none removed); storage specs 47 -> 57.

PER NEW OR CHANGED TEST (all PASS; "killed by" = the test-side mutation):
P7ExportToLoaderSpec (25):
- CHANGED "3. after a PARTIAL pass, a changed table for the same run ID never reaches the graph": `.fail` removed; REFUSED, refusal starts "RUN_CONTENT_CHANGED at RunLedger <run>/content: " naming exactly "NEPTUNE/Researcher/CSV changed"; nothing staged or loaded (graph requests, loaded set, staged files, items, vectors, objects unchanged; no 0.5 row); content step unchanged; nothing active; refused again on a third pass; teeth: the changed run COMPLETES on fresh fakes. Killed by B1a ("a graph load was submitted; pass 2: COMPLETED None").
- CHANGED "3. ... a changed DynamoDB table for the same run ID is not overwritten (REFUSED RUN_CONTENT_CHANGED)": names "DYNAMODB/path-evidence/JSON_LINES changed"; stored records equal pass 1's. Killed by B1a.
- NEW "3. round 13 finding 1: a same-run pass that ADDS keys to a DynamoDB table is refused; no new item written" (pass 1 researcher-resolution with one record fewer): REFUSED; added record never stored; count = reference minus 1. Killed by B1a.
- NEW "3. round 13 finding 1: a same-run pass that ADDS vectors after a pass that wrote vectors is refused; no vector written" (pass 1 PARTIAL, AFFILIATED_WITH withheld): REFUSED; added vector key absent. Killed by B1a.
- NEW "3. round 13 finding 2: COAUTHORED_WITH changed together with its edge-support evidence is refused; graph and evidence unchanged" (B-C count 2 -> 1 with years and representative work changed; one support record dropped; self-consistent, COMPLETES on its own): after PARTIAL, REFUSED naming both entries; graph keeps count 2 and both support items. Killed by B1a.
- NEW "3. round 13 finding 3a: AFFILIATED_WITH withheld in pass 1 (enrichment not curated) loads in pass 2: COMPLETED" (pass 1 WITHHELD "ENRICHMENT_NOT_CURATED..."; pass 2 COMPLETED, AFFILIATED_WITH IDs equal Spark's, exactly 1 new relationships request, content step unchanged, run active). Killed by B1b (over-refusing binding).
- NEW "3. round 13 finding 3b: a resume where only Parquet bytes, Parquet hashes and absolute paths differ: COMPLETED, nothing reloaded" (all Neptune and DynamoDB entries ALREADY_LOADED, vectors LOADED, no graph request, items unchanged, run step bound to the new manifest sha, run active). Killed by B1c.
- NEW "3. round 13 finding 5: quoted CSV values (comma, double quote, edge spaces) read back equal Spark's Parquet values" (test-side RFC 4180 reader agrees with core's parser on every staged file; Topic, Institution, Venue, Researcher and Work names equal Parquet; bytes contain "\"Topic, with a comma\"" and "\"Inst \"\"One\"\"\""). Killed by B1d (naive comma split).
- NITs: "1. AUTHORED ..." also tests swapped endpoints; "1. teeth (test helper): ... shifted, dropped, extra or missing ID" with an extra-ID case; "3. a shifted relationship :ID ..." expects only CSV_INVALID.
P7VectorMetadataSpec (10):
- NEW "4. boundary: a 'source' value of exactly its declared bound in UTF-8 bytes is stored; one byte more is refused" (bound read from the specs, 32 bytes: 32 stored; 33 ASCII refused; 17 characters taking 33 bytes refused). Killed by B2d.
- NIT: doc no longer names the nonexistent `extra` parameter; baseline test rejects any 24+ character piece of the rendered text in metadata.
P7LoaderContentionSpec (16):
- NEW "5. a foreign write between an entry's BatchGetItem and its BatchWriteItem is overwritten (documented: the run lease, not a condition, protects it)" (test-side KeyValueStore decorator; the fake's `beforePut` fires only on `put`): foreign item replaced silently; entry LOADED, rejected 0; run COMPLETED. Killed by B2a (conditional write emulated).
- NEW "5. the run lease expiring mid-entry (between BatchGetItem and BatchWriteItem): ...": taker COMPLETED and ACTIVATED; late loader PARTIAL with LEASE_LOST, no activation; stores equal one clean load; run step COMPLETED; registry names the taker's report. Killed by B2b.
- NEW "5. the run lease expiring mid-entry in the LAST entry (vectors): ...": same guarantees. Killed by B2c.
P7AffiliationAdversarialSpec (6): NITs: windows from the run manifest; violation count from Spark's Ledger.invariantsChecked (checked == 1). All 6 PASS.
`.fail`: none in tests/adversarial (the only ".fail" match is the fake's `f.graph.fail("load-0001")` method).

VALIDATION RESULTS: scalafmtCheck passed; only the existing adversarial -> storage and -> sparkAnalytics test edges used; all 8 mutations reverted (39/39); production unchanged against baseline-0 (167/167); deterministic.

ASSUMPTIONS: (1) a Parquet entry with no part file keeps its hash in a resumed attempt; (2) pass 1 of the added-keys tests is an earlier consistent export with one record fewer; pass 2 is Spark's real export; (3) the "256/257" NIT is covered by the declared bound min(key bound, 256), 32 bytes for "source"; (4) the extra-report finding is printed, not asserted, so a fix does not turn adversarial red.

RISKS:
- PRODUCTION DEFECT P7-WO-06b-1 (LOW, owner storage-engineer): after a loader's run lease expires mid-entry and another loader takes over and completes the run, the late loader still stores its own load-report object saying "status COMPLETED" while its own result is PARTIAL with LEASE_LOST, because `register` (RunLoader.scala around 1250-1254) runs without a lease renewal; the registry put returns Unchanged (contentHash condition), so the report is unreferenced. Evidence (run-3.log): "P7-WO-06b observation (DynamoDB mid-entry): 2 load-report objects; unreferenced: ...load-report.9bf7ff21c5d3d9c9.json status COMPLETED attempt 17; taker attempt 24, late loader report attempt 16" (vector case attempt 20). Registry, active pointer, items and vectors correct. Reproduce: sbt -batch "adversarial/testOnly org.scholarchain.adversarial.storage.P7LoaderContentionSpec -- *mid-entry*".
- DOCUMENTED LIMIT: BatchWriteItem silently overwrites an item another writer stored between BatchGet and the write (pinned by a test; real DynamoDB the same; Part B).
- The previous "DynamoDB entries are protected (proven)" line is withdrawn (round 13 finding 1). Under B1a (binding bypassed) DynamoDB items stayed unchanged by the defence-in-depth rule but vectors were written: the run-level binding is what stops the whole pass.
- Guard blocks: none; marker not touched; the build recorded the gate.

MANUAL ACTION REQUIRED: copy the logs (done by the orchestrator).
BLOCKED-ON OWNER: storage-engineer, P7-WO-06b-1 (LOW): renew the run lease before `register` (or re-read the run step) and stop on LEASE_LOST; when fixed the "observation" lines read 1 report object; no test change needed.
BLOCKED-ON EVIDENCE: none; bounded AWS integration tests (Part B) not authorized.
NEXT GATE: code-reviewer re-review of these tests; P7-WO-08 gate evidence (this sbt-check.log); Phase 7 human gate.
```
