# P15-WO-13 (storage-engineer): evidence-lookup write rule "replace if expired or older" (design amendment 1)

Owner: storage-engineer. Paths: `modules/storage-api/**`, `modules/storage/**`. Offline, no AWS. Source: `work-orders/P15-WO-EV-shared-evidence-lookup.md` Amendment 1 (human decision "Fix and 1 demo day"), `reviews/P15-WO-EV-code-reviewer.md` finding 1 (and 6, minor `schemaVersion`).

## Do

1. A new `PutCondition` case in `modules/storage-api/.../KeyValueStore.scala` (name it, for example `IfAbsentEqualOrLonger(hashAttribute, expiryAttribute)`), documented like the others, with these outcomes:
   - no stored item -> `Created`;
   - stored `hashAttribute` equal (canonical compare, as `IfAbsentOrEqual`) -> `Unchanged`, nothing written;
   - stored `expiryAttribute` (a number) strictly less than the new item's -> `Replaced` (the item is overwritten);
   - otherwise -> `ConditionFailed`.
   It must be ONE atomic conditional `PutItem` in DynamoDB (for example `attribute_not_exists(#pk) OR #exp < :exp`, `ReturnValues ALL_OLD` to tell `Created` from `Replaced`, `ReturnValuesOnConditionCheckFailure ALL_OLD` to tell `Unchanged` from `ConditionFailed`), so two writers racing converge on the longest-lived item. A new item without a numeric `expiryAttribute` is refused as `Invalid` before any call. Existing conditions and their callers are unchanged.
2. `EvidenceLookupRecord.writeCondition` uses it (`BundleId`, `Tables.ExpiresAt`); `Tables.EvidenceLookup.writeRule` text updated; `EvidenceLookupTableSpec` pins updated.
3. Implement it in `DynamoKeyValueStore` and in the storage test fake `InMemoryKeyValueStore`; extend the shared `KeyValueStoreContractSpec` (fake and DynamoDB HTTP stub) and `DynamoKeyValueStoreSpec` (the exact condition expression and names/values sent). Cases: absent, equal bundle, older stored expiry (including an already-expired item still present), equal or newer stored expiry, missing expiry on the new item, the reviewer's Monday/Tuesday scenario at the store level.
4. Optional, small: finding 6 minor, a stored item with a newer `schemaVersion` reads as a miss rather than 500, only if it is a one-line, tested change; otherwise leave it and say so.
5. Fail-before: run the new tests before the implementation and paste the failures.

## Do not

No change outside your paths. Other modules that pattern-match on `PutCondition` (services `MemoryKeyValueStore`, services `DeployedStubs`, rag `RuntimeFakes`) belong to other owners: list each file and line that needs a new case (non-exhaustive match warnings are not fatal in this build, but list them) under BLOCKED-ON OWNER; service-engineer follows in P15-WO-14. Verify with module-scoped tests only (`sbt storageApi/test storage/test`, foreground, only when `pgrep -f sbt-launch` plus `lsof -a -p <pid> -d cwd` shows no sbt in this checkout). Do NOT run the full `sbt check`: the orchestrator runs one after P15-WO-14. When your module tests pass, finish your report; if the Stop hook then blocks you, run in the foreground `python3 -I /private/tmp/claude-501/-Users-ktran-Downloads-cs441-ScholarChain/f0ab18b3-b94c-4ac6-bfc7-f1f7e7f229c3/scratchpad/wait_gate.py 570` (read-only; repeat up to 8 times) and then stop. Never touch the test marker. Structured report contract.
