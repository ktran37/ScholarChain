# P15-WO-14 (service-engineer): evidence-lookup writer on the amended rule, plus review findings 3 and 7

Owner: service-engineer. Paths: `modules/services/**`. Offline, no AWS. After P15-WO-13 (storage-engineer); read its report `agent-reports/P15-WO-13-storage-engineer.md` for the new `PutCondition` name and outcomes. Source: `work-orders/P15-WO-EV-shared-evidence-lookup.md` Amendment 1; `reviews/P15-WO-EV-code-reviewer.md` findings 1, 3, 7.

## Do

1. The writer uses `EvidenceLookupRecord.writeCondition` (already switched by storage); count `Replaced` as its own counter in the `evidence_lookup_write` log line (keep `Created`, `Unchanged`, `kept`, `skipped`); update the QueryService scaladoc ("keeps the first ...").
2. Implement the new condition in `ports/MemoryKeyValueStore.scala` (and `DeployedStubs` if it interprets conditions), same semantics as storage's fake; extend `PortsSpec`.
3. Finding 1 / 3(a) test: instance 1 answers Q1 citing `e` at t0 with job TTL short (test clock); instance 1 answers Q2 citing `e` later; after Q1's job expires but before Q2's, `GET /v1/evidence/e` on instance 2 returns 200 from Q2's bundle. Include the case where the expired Q1 item is still present in the store (the memory store's prompt purge must not hide the DynamoDB lag: model it explicitly). `HardeningSpec` and any test that relied on "first bundle kept" updated to the new rule, never weakened.
4. Finding 3(b): an end-to-end test that a failing lookup store (every put fails) still returns 200 for the answer and the answer is recorded.
5. Finding 7: `HeapPerInputByte` scaladoc "the highest need measured is 7.18" -> "at most 7.18" (comment only).
6. Fail-before: run the new tests of items 1 and 3 on the code before your change and paste the failures.

## Do not

No change outside `modules/services/**`. If rag `RuntimeFakes` needs a case, list it under BLOCKED-ON OWNER (rag-engineer). sbt: module-scoped tests first (`sbt services/test`, foreground, no other sbt in this checkout per `pgrep -f sbt-launch` and `lsof -a -p <pid> -d cwd`); then ONE `sbt check` (about 25 min; harness background mode if your foreground limit is shorter, waited on to completion) and paste the real summary. Never touch the test marker. Structured report contract.
