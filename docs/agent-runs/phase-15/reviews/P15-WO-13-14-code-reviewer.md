# Re-review of the evidence-lookup write-rule amendment (P15-WO-13 storage-engineer, P15-WO-14 service-engineer), code-reviewer (condensed excerpt; full text in the session transcript)

VERDICT: APPROVE WITH CONDITIONS. The amendment's code is approved for commit. Condition: finding 1 (provenance text in experiment-engineer's files), before any Experiment D run; it does not block committing these files.

Earlier findings: 1 resolved (amendment implemented; tests model DynamoDB's lazy TTL); 3(a) resolved (`EvidenceAcrossTasksSpec.scala:257-296`, `:298-348`); 3(b) resolved (`:350-390`, coverage); 3(c) partly addressed (new tests have a real fail-before, `verification/test-logs/wo14-fail-before.log`: 39 tests, 7 failed); 7 resolved; 6 (`Unchanged` keeps the older expiry) confirmed harmless (an equal bundle means the same job and the same fixed `expiresAt`).

Checked by code reading: the expression `attribute_not_exists(#pk) OR (#exp < :exp AND NOT (#h = :h))` gives exactly the amended outcomes atomically (Created, Unchanged, Replaced, ConditionFailed; missing `bundleId` decided by expiry; missing or non-number expiry never overwritten; numeric comparison; refusal without item -> consistent GetItem, else Transient; invalid new item refused with zero requests); the DynamoDB adapter, storage fake (`InMemoryKeyValueStore.scala:143-160`), services memory store (`MemoryKeyValueStore.scala:236-255`) and storage's `DynamoStub` agree; authorization cannot be weakened (key fixes the principal; reads re-check bundle -> query -> job -> principal; `EvidenceLookupRecord.read` refuses a foreign key); a replacement needs a strictly later job `expiresAt`, so never a shorter-lived or foreign bundle; racing writers converge; `IfAbsentOrEqual` refactor verbatim; `services-evidence-lookup/2` bump justified.

Findings:
1. LOW (condition; experiment-engineer): stale `services-evidence-lookup/1` in `experiments/p15-d-query-load/manifest.json:24`, `load-tests/query_load.py:24`, `:258` (the `knownFactors` text written into `summary.json`), `experiments/lib/sc_summarize.py:368`: a false provenance claim in immutable raw results if D ran today.
2. INFO (storage-engineer; human awareness): DynamoDB's handling of a comparison with a missing attribute or between types is from documentation, not tested live; the stub encodes the same assumption. Limited to malformed stored items; the worst case is a refusal or error, never a wrong overwrite.
3. INFO (service-engineer): a test name in `DeployedCompositionSpec.scala` (about line 301) overstates; `DeployedStubs.scala:159-160` matches the expression string and delegates to the memory store.
4. INFO (storage-engineer): `EvidenceLookupTableSpec.scala:149-193` pins only the shape of `writeCondition`; real coverage is in the contract and adapter specs.
5. INFO: ties (same principal, same second, same TTL) keep the first writer; both jobs expire in the same second, so no live-job 404 window.
6. INFO (storage-engineer, optional): an item with a missing, non-number or huge `expiresAt` could never be replaced or TTL-deleted; unreachable through the contract writer (validated job `expiresAt`, IAM-limited writer); an upper bound in `violations` would close it.
7. INFO (rag-engineer): `RuntimeFakes.scala:296-302` treats the new condition as first-wins; no rag test uses it.
8. INFO: earlier finding 2 (up to about 200 sequential PutItems per answer) unchanged; refused conditional writes also consume write capacity.

Guard blocks (reviewer allowlist; quoted verbatim in the full report): standalone `grep` and `tail`; the reviewer used Read, no encoded retry. Note acted on: the fail-before logs lived only in the scratchpad; the orchestrator copied the Phase 15 test logs to `docs/agent-runs/phase-15/verification/test-logs/`.
