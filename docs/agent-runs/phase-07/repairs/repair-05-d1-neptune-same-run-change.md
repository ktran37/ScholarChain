# Repair 05: storage-engineer, defect D1 (changed Neptune table under the same run ID after a PARTIAL pass)

Routed by the orchestrator on 2026-11-12. Source: `agent-reports/p7-wo-06-test-engineer-report.md` (D1, MEDIUM). Owner: storage-engineer (modules/storage-api/**, modules/storage/**). Then test-engineer removes the munit `.fail` tag (tests/adversarial is test-engineer's).

## Defect

After a PARTIAL load, a changed Neptune table under the same run ID with a self-consistent load manifest is staged as a new set and loaded with mode NEW; with `updateSingleCardinalityProperties` TRUE it overwrites the shared graph, and the run reports COMPLETED with no refusal. DynamoDB entries are protected (entry steps are terminal on COMPLETED with a hash check, RunLoader.scala:953-1022); Neptune tables have only the content-addressed `neptune#<kind>` steps (RunLedger.scala:283-284, "Loaded not terminal"; RunLoader.scala:895-942 stageAndLoad). Realistic trigger: the Spark run ID does not change while the code version stays `spark-analytics/1`.

## Required change

The loader refuses, or does not submit, a Neptune set whose table content differs from what an earlier pass of the same run ID staged or loaded. Options (storage-engineer chooses and justifies): a per-entry Neptune ledger step with the COMPLETED-hash rule like DynamoDB entries; or refusing a run-step takeover with a different load manifest once any Neptune set is SUBMITTED or LOADED. A legitimate resume (same CSV content; only Parquet hashes or paths differ) must still be accepted. Record the refusal reason clearly.

## Widened on 2026-11-12 from review round 13 (sent to the running storage-engineer)

- Round 13 finding 1: DynamoDB (and likely vectors) are not protected either: a same-run-ID pass that adds keys writes them before the ledger refuses the new hash. The premise above ("DynamoDB entries are protected") is wrong.
- Round 13 finding 2: the Neptune phase runs before DynamoDB, so a changed relationship table plus its evidence can split the graph from its evidence.
- Preferred design: bind the run step to the set of text-entry content hashes (CSV and JSON-lines entries; Parquet hashes and absolute paths excluded) on the first write, and refuse any later pass of the same run ID with different text-entry hashes before any write (e.g. RUN_CONTENT_CHANGED). Still accept a Parquet-only or path-only difference, and a table withheld in pass 1 that loads in pass 2 with the same manifest.

## Tests

- storage-engineer: module tests for the refusal and for the legitimate resume, each with a killed mutation.
- test-engineer (step 2): remove `.fail` from P7ExportToLoaderSpec "3. after a PARTIAL pass, a changed table for the same run ID never reaches the graph" and confirm it passes; add review round 13 findings 1 (DynamoDB and vector added-keys variant; correct the "protected (proven)" claim), 2 (relationship table plus evidence variant), 3 (two cross-module legitimate resumes), 5 (quoted CSV value round trip against Parquet), 7 (a write interleaved between BatchGet and BatchPut via `beforePut`, and a lease expiring mid-entry), and the round 13 NITs where cheap; no `.fail` may remain (round 13 finding 4); then the full `sbt check` on the combined tree (this is the P7-WO-08 gate run).
