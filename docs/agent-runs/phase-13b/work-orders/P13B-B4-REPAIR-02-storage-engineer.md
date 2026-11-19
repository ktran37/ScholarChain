# Work order P13B-B4-REPAIR-02: canonical duplicate-key checks (storage-engineer)

Issued by: the orchestrator, 2026-11-18. Phase 13b Part B. Source: `reviews/part-b-round-06-repairs-code-reviewer.md` P13B-R6-06 (NIT). All limits and host rules of `work-orders/P13B-B4-storage-engineer.md` apply.

## Change

`DynamoKeyValueStore` batchGet and batchPut duplicate-key checks (around lines 208 and 251) compare raw N keys, so "1" and "1.0" pass the local check and DynamoDB then refuses the batch. Compare canonical keys (`AttributeValue.canonical`), with a test that shows the local refusal now happens before any request (and fails before the change).

## Verification and report

`sbt -batch storage/test`, then one `sbt -batch check`. Report contract (STATUS ... NEXT GATE), real counts and exit codes.
