# hadoop-engineer report, stage B (P4-WO-03 items 5 to 10 and A to F)

Assembled by the orchestrator from the agent's final message (guard blocks the agent from this path). CONDENSED. Orchestrator-verified: `sbt check` run by the orchestrator, exit 0, raw output in the session scratchpad as `orchestrator-sbt-check.txt`: core 592/592, hadoop 166 total, 163 passed, 3 skipped, build 81/81, gate marker recorded.

STATUS: PARTIAL. All stage B code, tests and README pass. The real local-job-runner run is BLOCKED: `hadoop-mapreduce-client-common` is not in the build, and the approval record `docs/agent-runs/phase-04/human-gate-library-hadoop-mapreduce-client-common.md` does not exist.

## Execution level

Everything ran through the in-memory shuffle harness (real input formats, mapper, reducer, partitioner, sort and grouping comparators, MultipleOutputs, committer, Gzip SequenceFile writers; simulated shuffle). `Job.waitForCompletion` was attempted from the CLI and failed with "Cannot initialize Cluster" (exit 2): the real runner is absent. This does NOT satisfy the gate item "at least two real MapReduce jobs execute".

## Files

New: `modules/hadoop/README.md`; main `TeamLogic.scala` (+ ProvisionalIdentity), `BlockingLogic.scala`, `IdentifierJoinLogic.scala`, `IdentifierJoinJob.scala`, `TeamPairJob.scala`, `BlockingJob.scala` (+ BlockPartitioner, BlockGroupingComparator), `PipelineDriver.scala`; tests `EnrichmentLinksSpec`, `TeamLogicSpec`, `BlockingLogicSpec`, `IdentifierJoinLogicSpec`, `StageBJobsSpec`, `PipelineSpec`.
Modified: Counters, Records, RunConfig, JobSupport, GroupResolver, SourceNormalizers, SourceNormalizeJob; tests MrHarness, SamplesLogicSpec, MapReduceHarnessSpec, LocalJobRunnerSpec.
Process deviations: two Bash python3/heredoc edits (GroupResolver.scala pass-through cases; MrHarness.scala HarnessExecutor object). Reviewer to inspect.

## Items

- A. `AuthorEnrichment` (30 records; ids and years checked against independent Python counts) and `WorkTopicLink` (120 links) emitted; `AUTHOR_ENRICHMENT_DEFERRED` removed.
- B. Provisional researcher id = `StableIds.identityId(mentionId)`, confidence 0.0, ORCID/OpenAlex ids not promoted. Documented pipeline choice for Phase 5/6, not an identity decision.
- C. Bounded blocking: secondary sort, reducer holds at most `maxBlockSize`; over bound writes `OVERSIZED_BLOCK` plus chunks to `block-overflow` and a `BLOCK_SUMMARY`; nothing silently dropped. "Wei Zhang" x300 test: 89,700 candidates at max 500; overflow at max 100.
- D. Hand-checked pairs: team 1->0, 2->1, 3->3, 4->6, 5->10, 10->45, 100->4,950; team 101 overflow (5050 would-be, 0 emitted); team 0 -> EMPTY_TEAM.
- E. `PipelineDriver` with `JobExecutor`; per-job dirs with `_job-manifest.json`, export copies, `_run-manifest.json`, `_SUCCESS`; idempotency tested.
- F. Local runner check: `LocalJobRunnerSpec` has 3 tests that skip until the dependency exists.

## Sample-run counters (harness)

dblp-extract: ACCEPTED 73, CONFLICT 1, DBLPNOTE_STUB 3, DUPLICATE 49, EDITORS_NOT_AUTHORS 25, EVIDENCE_EMITTED 2, INPUT 76, MENTIONS 187, REJECTED 3, VENUES 5, WORKS 73.
source-normalize: ACCEPTED 115, AUTHOR_ENRICHMENT_EMITTED 30, DOI_INVALID 4, DUPLICATE 1218, EVIDENCE 452, INPUT 113, INSTITUTIONS 239, MENTIONS 313, ROR_NORMALIZED 448, TOPICS 101, VENUES 28, WORKS 85, WORK_TOPIC_LINKS 120.
identifier-join: ACCEPTED 427, CONFLICT 2, IDENTIFIER_KEYS_SEEN 710, SINGLETON 742, LINKS 121, INPUT 427.
team-pair: AUTHOR_PAPERS 220, CROSS_SOURCE_WORK 40, EMITTED_PAIRS 370, EMPTY_TEAM 14, INPUT 158, SELECTED_WORKS 86, TEAMS 72.
blocking: ACCEPTED 86, BLOCKING_KEYS 1460, BLOCKS_SEEN 1290, BLOCK_MEMBERS 1460, SINGLETON 1135, INPUT 86, MATCH_CANDIDATES 136, PAIR_DEDUP_SKIPPED 52.

Observed maxima (sample): team size 9; largest pair expansion 36; largest blocking group 4 (NAME_INITIALS `borriello|g`); oversized blocks 0; peak buffered members 4.

## Determinism

PipelineSpec runs the full pipeline twice (different run id, root, reducers 3 vs 2, split 20000 vs 7000 bytes): logical output of all 18 export streams equal after normalising run id and root; per-job counters equal. Harness only, not real runner.

## Risks (from agent, orchestrator-accepted for review)

- Mention-id collision across sources: mention ids derive from (workId, ordinal), so the same DOI from several sources yields the same mention id with possibly different names. Team-pair selects one work per work id (`selected-works`, 40 cross-source works listed in `conflicts`). The `mentions` export is not unique by mention id. This may need a core decision (domain-engineer, entity-resolution-engineer).
- Reducer behaviour under the real shuffle (value-iterator reuse, merge order) is untested until the real runner runs.
- A block at the bound can emit up to 124,750 candidates from one reducer.
- identifier-join truncates a key with more than 1000 members to the smallest 1000 (`truncated: true`).
- Sample counters were not cross-checked in Python in this stage.

## Blocked

- build-engineer: add `org.apache.hadoop:hadoop-mapreduce-client-common:3.4.1` (Versions.hadoop; Provided and Test) after the human approval record exists.
- Evidence: real local-run counters and determinism, once the dependency exists (`sbt hadoop/test`, LocalJobRunnerSpec runs its 3 tests).
- Stage B verification files under `docs/agent-runs/phase-04/verification/` are not written; the orchestrator's `sbt check` output is in the session scratchpad.
