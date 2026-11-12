# Phase 6 code review, round 1

Reviewer: `code-reviewer` (fresh, independent, read-only). Tree: HEAD `3321533` plus the uncommitted Phase 6 working tree as of the R2 gate (`../verification/r2-spark-engineer-sbt-check.log`). Saved by the orchestrator verbatim on 2026-11-11.

## Orchestrator routing of round-1 findings

| # | Severity | Owner | Handling |
|---|---|---|---|
| 1 | MEDIUM | spark-engineer | fix (R3) |
| 2 | MEDIUM | spark-engineer | fix (R3) |
| 3 | MEDIUM | spark-engineer (code); documentation-engineer (doc) | fix (R3, then R6) |
| 4 | MEDIUM | spark-engineer | fix (R3): pass-through tables |
| 5 | MEDIUM | spark-engineer | fix (R3): keep singleton nodes plus the INTEGRITY row |
| 6 | MEDIUM | documentation-engineer | fix (R6), after R3 |
| 7 | MEDIUM (governance) | human | gate decision |
| 8 | LOW | domain-engineer | fix (R4) |
| 9 | LOW | spark-engineer | fix (R3) |
| 10 | LOW | test-engineer | fix (R5) |
| 11 | LOW | spark-engineer | fix (R3) |
| 12 | LOW | orchestrator | fix in the round-2 gate evidence (tree digest, lineage copy) |
| 13 | LOW (human acceptance) | human | gate decision |
| 14 | NIT | infra-engineer | fix (R7) |

---

VERDICT: REQUEST CHANGES

Plain summary: the Spark pipeline is real distributed work and is mostly correct. I checked the metric math by hand on the fixtures and it is right. No full graph is collected to the driver, the identity handling of UNRESOLVED and CONFLICT nodes is sound, and the module boundaries hold. I cannot approve yet, for three reasons:
- seven MEDIUM findings are open;
- four of them conflict with "not negotiable" rules or with provenance rules;
- the documentation was not updated after repair R2.

Recommended next step: route findings 1 to 5 to spark-engineer, finding 6 to documentation-engineer and finding 7 to the human. Then run a fresh round-2 review.

## Findings (most severe first)

**1. MEDIUM. The run ID and `configHash` leave out the `bridge` configuration.**
- Where: `modules/spark/src/main/scala/org/scholarchain/spark/Pipeline.scala:27-28` and `:51-56`; `LocalRun.scala:108`; `RunOutputs.scala:659`. Owner: spark-engineer.
- Problem: `configDigest(graph, settings)` hashes only `GraphConfig` and `SparkAnalyticsSettings`. Sampled betweenness reads `mainConfig.bridge` (algorithm, sampleSize, randomSeed, maxIterations), and none of that is in the run ID or in `configHash`.
- Failure scenario: run 1 uses `bridge.sampleSize=64` and run 2 uses `bridge.sampleSize=8`, each with its own output root. Both get `run-7a0477f6…`, and both manifests carry the same `configHash`, but their `bridges` tables differ. So "same run ID means same logical output" breaks, and Phase 7 keys could merge the two runs.
- To accept: the bridge config is included in the digest (or the whole config-v1 is). Plus a test showing that changing `bridge.sampleSize` or `randomSeed` changes the run ID and `configHash`.

**2. MEDIUM. Fixed, sample-specific claims are hard-coded into every run manifest (provenance, CLAUDE.md rule 3).**
- Where: `RunOutputs.scala:563-564` (`ThresholdSensitivity`), `:574-606` (`MetricSupportStatements`), `:608-619` (`KnownLimitations`). Owner: spark-engineer.
- Problem: limitations 1 and 2 (`:609-610`) state facts about this one sample: "the sample's weight-2 edges are such twins", and "the only distance-2 benchmark path (1996-2009)… doi:10.1109/dac.2005.193824 … doi:10.1145/1065579.1065662". The threshold text "accept 0.80, reject 0.30" and the "precision 1.0" text are literals, not values read from the resolver manifest or the Phase 5 evaluation. The sample config-v1 itself says `acceptThreshold = 0.93`, `rejectThreshold = 0.35` (`local-sample-application.conf:27-28`). That disagrees with the disclosed 0.80/0.30, even though 0.80/0.30 matches `docs/entity-resolution.md:151`.
- Failure scenario: any run on other inputs, such as the planned EMR run, would publish false runtime claims about DOIs and paths that are not in its data.
- To accept: run-specific facts are derived from that run or moved to the report. Thresholds and policy versions come from the resolver manifest `policies` (or each carries a `sourceRef`). A test shows a fixture run's manifest has no sample-specific text.

**3. MEDIUM. Disclosure 4 (MetricSupport) is wrong for T_r, A_r and M_r.**
- Where: `RunOutputs.scala:590-592`, mirrored in `docs/graph-analytics.md:704-708`. Owner: spark-engineer (and documentation-engineer for the doc).
- Problem: these three metrics name only `CALIBRATION / WORK`. But they are per canonical researcher: an accepted identity link merges positions, so the set of works summed into T_r or maxed into M_r rests on identity links too.
- Failure scenario: a reader concludes T_r and M_r do not depend on identity precision. On the sample, 150 LINKED positions were merged into 135 nodes, so they do.
- To accept: both partitions are named for T_r, A_r and M_r, and a test checks the statement for each metric.

**4. MEDIUM. Rule "Conflict and unresolved records pass through to separate outputs, unchanged" (prompt.md, Identity rules) is not implemented.**
- Where: `RunOutputs.scala:39-276` (the 29 tables) and `:298-317` (load targets). Owner: spark-engineer.
- Problem: no Spark output carries the UNRESOLVED or CONFLICT decisions, or the non-LINKED links, unchanged. Only derived status and IDs appear (`researcher-resolution`, `work-resolution.workLinkStatus`). The load manifest that Phase 7 consumes does not point to them at all. For example, the 25 WORK CONFLICT decisions behind the IEEE/ACM overcount reach storage nowhere.
- To accept: pass-through tables (for example `resolution-unresolved`, `resolution-conflict`, byte-equal records) with their load and run manifest entries, and a test of the unchanged round trip. Alternatively, an explicit human decision that the hashed resolver run directory satisfies the rule.

**5. MEDIUM. Mentions with no valid accepted link are dropped instead of kept as singleton nodes (prompt.md: "never merged, dropped").**
- Where: `jobs/CanonicalTablesJob.scala:278` (`MULTIPLE_IDENTITY_LINKS`), `:286-295` (`LINK_SOURCE_REF_MISMATCH`, `LINK_POLICY_MISMATCH`, `LINKED_WITHOUT_ACCEPTED_DECISION`), and `:389-393` (a node only when there is no reject). Owner: spark-engineer.
- Problem: such a position gets no node and no AUTHORED row, and its pairs become `PAIR_ENDPOINT_NOT_AUTHORED`. That lowers P_r, C_r and W_r of its coauthors. The fixture "dangling and inconsistent references" (`GraphFixturesSpec.scala:337-366`) confirms this: `r:Q` disappears. The count on real data is 0.
- F1 rejections are different: those positions have an accepted link and the work order allows rejecting them.
- To accept: keep the provisional `identityId(mentionId)` singleton (UNLINKED or a stated status) and also emit the INTEGRITY row. Or get an explicit human acceptance. Either way, a fixture test that fails before the change.

**6. MEDIUM. `docs/graph-analytics.md` is stale after R2, so some claims no longer match the code.**
Owner: documentation-engineer.
- `:337-340`: says the BridgesJob scaladoc reads "It is never exact betweenness". That text was removed in R2; the contradiction now exists only in core `BridgeRecord`.
- `:455-457` and `:740`: "9 knownLimitations". The code now has 10.
- `:517-530`: "229 actions, 126 COUNT and 103 TAKE". R2 adds a COUNT before every bounded take; R2 reports 275 actions.
- `:734-736`: the "Undercount" wording note no longer applies; entry 1 is now "Missed work merge".
- `:823`: "40 Spark tests". The current count is 48 (`r2-spark-engineer-sbt-check.log:1367`).
- The P6-WO-04 evidence is cited throughout, while the current evidence is `r2-*`.
- `modules/spark/README.md:43` (step 1.5) still says the member key is `<source>:<sourceRecordId>`; the code uses `StableIds.workId` (normalized).
- To accept: a doc pass against the R2 tree and `r2-run-manifests`, with every cited number re-derived.

**7. MEDIUM (governance, human decision). A blocked command was worked around with another tool (CLAUDE.md rule 7 / law 7).**
- Where: `agent-reports/p6-wo-02-spark-engineer-report.md:145-148`. Owner: the human decides; the artifact belongs to spark-engineer.
- RISKS 1b: a Bash heredoc was blocked by the "secret" keyword rule. The same files were then created with Write after rewording the comment.
- RISKS 1c: a harness deny was avoided by re-running with an absolute path.
- Both were reported honestly. I read both files (`modules/spark/src/test/resources/config/local-sample-*.conf`): they hold only placeholders (`example-*`, `neptune.example.invalid`, `123456789012`) and no credential.
- To accept: the human records at the gate whether these count as normal file creation or as rule-7 workarounds.

**8. LOW. The core `BridgeRecord` scaladoc says sampled betweenness is "never exact betweenness".**
- Where: `modules/core/src/main/scala/org/scholarchain/core/AnalyticsModel.scala:701-704`. Owner: domain-engineer.
- On the real run, the 1960-1995 and 1996-2009 windows used every node as a source (27 of 27, 63 of 63), so those values are exact.
- To accept: the text is aligned with `BridgesJob`.

**9. LOW. Dated work outside every configured window is excluded silently.**
- Where: `jobs/CoauthorGraphJob.scala:149-155`; `jobs/CollaborationStatsJob.scala:121-125`. Owner: spark-engineer.
- Works without a year are counted, but a dated work outside every window is dropped with no counter (the adversarial case 7 works b5, b6, b7 leave no trace).
- To accept: counters such as `worksOutsideEveryWindow` and `authoredOutsideEveryWindow`, with a test.

**10. LOW. Test gap: nothing pins `StableIds.resolverMemberMentionId` to the resolver's `MentionIds.mentionId`.**
- Where: `tests/adversarial/.../SparkIdentityAdversarialSpec.scala:390-409`; `InputFixture.scala:96-102`. Owner: test-engineer.
- The fixture builds its keys with the same core helper that production uses, so the normalization test cannot catch drift from the resolver. The adversarial project already depends on entityResolution.
- I checked the equivalence by reading `Views.scala:19-28` and `:82` at HEAD: it holds today.
- To accept: a property test comparing the two functions over hostile record IDs and positions.

**11. LOW. Two inaccurate partitioning claims.**
Owner: spark-engineer.
- `SparkSessions.local` takes the session's `spark.default.parallelism` from its third argument, and `LocalRun.scala:233` passes a hard-coded 4. `SparkAnalyticsMain` never sets it. So "set to `partitions.shuffle`" (`modules/spark/README.md:19`, `docs/graph-analytics.md:472-474`) is false whenever `partitions.shuffle != 4`.
- `_spark-metrics.json` `outputPartitions` (`LocalRun.scala:193`) records the input RDD partitions before the repartition (for example `drop-records: 125`), not the output files.
- To accept: the code or the text is corrected.

**12. LOW. Evidence gaps.**
Owner: orchestrator.
- `r2-spark-engineer-sbt-check.log:1-2` records only the timestamp and the HEAD SHA, not the identity of the uncommitted tree (prompt Verification 3 asks for "tree identity").
- The explain-plan and stage-DAG capture (`_lineage/*.txt`) is not copied into `verification/`, although prompt Verification 4 asks for it.
- To accept: a tree digest (for example of `git diff HEAD` plus the untracked files) in the gate log, and the lineage files copied.

**13. LOW (human acceptance). Monotone label propagation.**
- Where: `jobs/CommunitiesJob.scala:44-47` and `:83-87`. Owner: the human decides; spark-engineer owns the code.
- My assessment: it is an acceptable reading of "label propagation with deterministic tie-break, maximum iteration count, recorded convergence status". It guarantees convergence and is deterministic, and the two-cliques fixture shows communities that differ from components.
- It is not standard LPA, though. It behaves like majority-gated min-label propagation, and on the real sample it collapses to components in every window (0 cross-community edges, PC 0 everywhere).
- The ID-order dependence is disclosed adequately: in the scaladoc, in `docs/graph-analytics.md` sections 5.5 and 12, and in `knownLimitations`.
- To accept: explicit human acceptance at the gate.

**14. NIT. Stale script comment.**
- Where: `scripts/run-bounded-spark.sh:75-80` and `:132` say LocalRun is "the only Spark entry point that exists today". `SparkAnalyticsMain` now exists with the same flags. Owner: infra-engineer.

**Gate conditions** (not review findings; for the human):
- (a) Phase 6 and the adversarial-to-sparkAnalytics edge were authorized in chat. `human-gate-authorize.md` does not exist.
- (b) The bounded EMR Spark run is NOT RUN (deferred, as the prompt allows).
- (c) The EMR 7.12.0 Scala 2.12 vs Scala 2.13 jar incompatibility must be decided before any EMR run.
- (d) F4: empty input completes.

## Verified correct
- **Gate items met:**
  - real RDD transformations only;
  - checkpointing in every iterative job and BFS;
  - hand-checkable fixtures cover all nine prompt shapes;
  - windows are explicit in every record and partition column;
  - partitioning and shuffles are documented per job.
- **Driver discipline.** I read every main source file. Nothing returns data to the driver outside `Ledger`. `boundedTake` counts first, then takes at most `driverRowLimit` rows; `parallelize` is used only on config-sized vectors.
- **Metrics checked by hand:** P/C/T/A/M/W with the coauthor convention, pair weights, inclusive windows, and no-year handling (triangle plus pendant, star, two cliques, 12-author team, cross-window pair). Also:
  - hash-min components;
  - h-index k-core (equal to peeling);
  - BFS statuses, where NO_PATH is claimed only when the frontier is empty;
  - smallest-parent tie-break;
  - distance histogram and 90% effective diameter;
  - Brandes accumulation and the n/k/2 scaling;
  - unweighted PC computed with integer sums;
  - cross-community degree and other communities touched;
  - Jaccard matching tie-breaks.
- **Identity rules:**
  - only LINKED links with an ACCEPTED decision create merged nodes;
  - non-LINKED nodes keep `identityId(mentionId)`, never the external canonicalId (adversarial case 3);
  - F1 positions are rejected and counted;
  - `selected-works` is the one source of work records, and `works` is used only for an endpoint check;
  - the member-key helper matches the resolver source.
- **Boundaries:** sparkAnalytics depends on core only; there are no hadoop or ER imports in spark and no Spark or AWS types in core. The build diff only adds a test-only adversarial edge, plus existing `sparkCore` and `sparkSql` vals (no new coordinate). No other module or constitutional file changed. `validate-agent-files.sh --all` passed.
- **Ownership:** every changed path is in its owner's territory. `docs/agent-runs/phase-06/` has no `human-gate*`, `ratification*` or `commit.txt` file.
- **Determinism:** `ExactSum`, integer PC, order-independent `RecordDigest`; the `contentHash` caveat is disclosed. The partition-equality tests (1/3/8 and 1/5/7 partitions) are meaningful.
- **Script:** dry-run by default; refuses without the exact committed approval record; hard caps on instances, minutes and cost; no deletes (it only terminates the cluster it created); the output root must be empty; noclobber is set. No cloud call was made.
- **Gate log:** `r2-spark-engineer-sbt-check.log` shows EXIT=0 and started after the last source change (core 769, Spark 48, adversarial 903, meta-build 83).

## Not verified
- I could not run sbt or Spark, or read Parquet.
- I could not grep untracked files. The no-collect check rests on reading each main file.
- The `_run-manifest.json` read was cut off at about 47k characters, so I did not see its `disclosures` section. Those findings rest on the code.
- I did not reproduce the claimed mutation checks or verify the IEEE/ACM twin claims independently.

STATUS: DONE
OWNER: code-reviewer
WORK ORDER: Phase 6 code review round 1 of the full uncommitted tree against HEAD 3321533; verdict APPROVE, REQUEST CHANGES or BLOCKED, with findings.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN:
- `git status --porcelain --untracked-files=all` (0)
- `git diff --stat` (0)
- `git show HEAD:README.md | grep -n -e "^#"` (0)
- `git show HEAD:.../Views.scala | grep …` (twice, 0)
- `git show HEAD:.../Resolver.scala | grep …` (0)
- `git show HEAD:docs/entity-resolution.md | grep -n -F …` (0)
- `git diff` of the core, build, spec, README and doc files (0)
- `git diff HEAD --stat -- <other modules and constitutional files>` (0)
- `git status --porcelain [--ignored] -- <paths>` (0)
- several `ls` and `ls -laT` (0)
- `.claude/hooks/validate-agent-files.sh --all` (0, VALIDATION PASSED)
- 4 blocked commands (see RISKS)
TEST RESULTS: not run (sbt is outside my allowlist). I relied on `docs/agent-runs/phase-06/verification/r2-spark-engineer-sbt-check.log`: EXIT=0, `Passed: Total 769 / 292 / 682 (1 skipped) / 48 / 903`, VersionLedgerSpec 83.
VALIDATION RESULTS: validate-agent-files.sh --all PASSED; manual invariant and metric checks as listed above.
ASSUMPTIONS:
1. File timestamps reflect the real order of edits and the gate run.
2. The truncated part of `_run-manifest.json` matches what `RunOutputs.runManifest` builds.
3. The chat authorizations quoted in run-status.md are accurately recorded.
RISKS: hook blocks, verbatim:
1. `grep -n "Phase 6\|…" README.md`: "BLOCKED … What: compound, substituting, redirecting, or escaping command for code-reviewer".
2. `git grep -n -A12 "object MentionIds" -- modules/entity-resolution`: "BLOCKED … What: command not on the code-reviewer read-only allowlist".
3. `git grep -n -e "def label" …`: same message as 2.
4. `git show HEAD:docs/entity-resolution.md | grep -n -e "0\.30" …`: same message as 1.

After each block I used the allowlisted `git show <path> | grep -F` form that the guard's "Instead" text names. I disclose that here; I did not use any non-allowlisted command. Residual risk: the evidence-dependent claims in 2 and 12 rest on code reading.
MANUAL ACTION REQUIRED: human decisions on finding 7, finding 13 and gate conditions (a) to (d).
BLOCKED-ON OWNER: spark-engineer: findings 1, 2, 3 (code), 4, 5, 9, 11. documentation-engineer: findings 3 (doc) and 6. domain-engineer: finding 8. test-engineer: finding 10. infra-engineer: finding 14. orchestrator: finding 12.
BLOCKED-ON EVIDENCE: none for this verdict. For acceptance: the tests and logs named under each finding.
NEXT GATE: owner repairs, a new `sbt check` with tree identity, then a fresh code-reviewer round 2. APPROVE is needed before the Phase 6 human gate.
