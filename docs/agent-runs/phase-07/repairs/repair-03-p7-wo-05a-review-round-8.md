# Repair 03: P7-WO-05 Part A review round 8

Routed by the orchestrator on 2026-11-12. Source: `reviews/round-08-p7-wo-05a-code-reviewer.md`. Human decisions: `run-status.md`, "Graph policy and Work-position check". Order: step 1 (P7-WO-01e, already running) -> step 2 -> step 3. One sbt user at a time.

## Step 1: domain-engineer, P7-WO-01e (running)

Config-v1 fields (round 8 owner gap a): DynamoDbConfig table names, NeptuneConfig.loaderRoleArn, S3VectorsConfig dimension and metric (validate against `models.embeddingModel` where the contract allows), optional reports and logs buckets.

## Step 2: spark-engineer, P7-WO-02b (replaces the `works` export request)

- Human "Spark checks it": add to the job-12 MENTION_MAPPING invariant that the works position named by `joinMentionId` carries `externalIds(source) == sourceAuthorId` (closes round 6 finding 1 at the source). Test plus mutation.
- Re-run the real sample into `modules/spark/target/p7-wo-02b/sample-run/`; 0 invariant failures; Phase 6 recordDigests unchanged; report which files differ from the repair-02 run (expected: the run manifest only).
- No `works` export.

## Step 3: storage-engineer, repair 03 (after steps 1 and 2)

| Item | Action |
|---|---|
| Round 8 finding 1 (HIGH) | Neptune status step: SUBMITTED is not complete; poll stored load IDs; LOADED only on Neptune COMPLETED; FAILED reopens for resubmission; record COMPLETED, write the report and register only after every Neptune step is LOADED. Fake status returns IN_PROGRESS and FAILED; tests and a mutation |
| Round 8 finding 2 | Staged-set hash in the staging key; NEW for a new folder; resume only the same folder; tests for adding and removing a staged table |
| Round 8 finding 3 + human "Latest run wins" | Keep `updateSingleCardinalityProperties` TRUE; refuse a run older than the ArtifactRegistry active run (define "older" from run metadata and justify); document that runtime reads filter on `runId` and that stale elements need human repair |
| Round 8 finding 4 | Stop when the STARTED condition fails; ledger lease with owner and expiry via `IfVersion`; `ConsistentRead` required in the port contract |
| Round 8 finding 5 | Retryable error type for the embedder; any rejection other than plainly invalid input keeps the entry FAILED or PARTIAL; tests |
| Round 8 finding 6 (condition) | Not required now; record as a condition before Part B and any full-scale load, with the current per-file and whole-run memory bounds stated |
| Round 8 findings 7 to 11 | Report and registry before COMPLETED (or checked on ALREADY_LOADED); verify the enrichment hash before copying; fakes model status, UnprocessedKeys and the 16 MB batch limit; surface permanent read errors and retry object and manifest reads; `idSets` one-sided pairs, empty `textHash` rejected, embedding-model key in vector metadata, re-embedding with another model not "unchanged" |
| Human "Spark checks it" | Remove the WITHHELD-for-no-works path; AFFILIATED_WITH loads when the run has no invariant failures; keep the `:START_ID` / AUTHORED re-check that needs no works file |
| Step 1 config | Build `LoadSettings` from the new config-v1 fields; no literals. Follow the P7-WO-01e report's switch-over list. Review round 9 finding 2: a missing `dynamoDb` section, `neptune.loaderRoleArn`, `s3Vectors.dimension` or `s3Vectors.distanceMetric` is each a CONFIGURATION refusal, never a fallback or a hard-coded value; mapping the metric string fails closed for any value storage does not know. Optional (round 9 finding 3): align the `LoadSettings` role-ARN regex with core's |
| Fixtures | Refresh the vendored real-sample fixture from the step 2 Spark run (update SOURCE.txt sha256 list) |

Gate: tests and mutations per item; fresh `sbt check`; the next code-reviewer round (round 11; round 9 and 10 were used for P7-WO-01e and P7-WO-02b).
