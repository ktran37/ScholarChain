# P6-WO-08 documentation-engineer final-pass report

Saved by the orchestrator, verbatim, from the agent's hand-back on 2026-11-11. Replay logs copied to `../verification/p6-wo-08-replay-localrun.log` (EXIT 0, `complete: …/spark-p6-wo-08-replay/run-7a0477f66d182b620ea0bbb8ce822db3`) and `../verification/p6-wo-08-replay-tabledump.log`.

Orchestrator routing note: RISKS 1, 2 and 4 (wording in the spark README, scaladoc and run manifest) and RISKS 3 (the distance-2 benchmark path runs through an unmerged IEEE/ACM twin pair) are held for the first review round, so spark-engineer gets them together with any reviewer findings. RISKS 3 is also a gate item for the human.

---

Summary: the final pass is done. `docs/graph-analytics.md` now covers jobs 1 to 11 with no placeholders left, and every number comes from the P6-WO-02/03/04 evidence, the source code, or a command I replayed. The LocalRun replay into a new output root exited 0 with the same run ID, and its `_table-digests.json` equals `p6-wo-04-run1-manifests` on all 29 tables once `contentHash` is ignored. The replay also turned up something new: the FOUND distance-2 benchmark path runs through the two IEEE/ACM twin records of one paper, so that benchmark result is largely a side effect of the known overcount (RISKS 3). Recommended next step: send both docs to `code-reviewer`, and route RISKS 1 to 4 to spark-engineer.

STATUS: DONE
OWNER: documentation-engineer
WORK ORDER: P6-WO-08 final pass. Complete every TO COMPLETE section of `docs/graph-analytics.md` from evidence and source: components, paths, distance estimate, communities, bridge measures, k-core, temporal, summaries, export, load and run manifests, partition and shuffle summary, determinism, real-sample results with the "communities = components / one researcher per window pair" statement, and limitations including EMR NOT RUN and the Scala 2.12/2.13 question. Update the disclosures with the run-manifest values, update the reproduction commands to P6-WO-04, then replay LocalRun into a new root once sbt is free and compare its digests with run 1, ignoring contentHash.

FILES CREATED: none. `docs/graph-analytics.md` was already created in the draft pass.

FILES MODIFIED:
- /Users/ktran/Documents/GitHub/ScholarChain1/docs/graph-analytics.md (rewritten, 15 sections)
- /Users/ktran/Documents/GitHub/ScholarChain1/docs/entity-resolution.md
  - The member-key note now records that Spark uses the core `StableIds.resolverMemberMentionId` and `StableIds.workId` (P6-WO-01b, P6-WO-04).
  - The draft's shorthand caveat is kept as history, so the note is no longer stale.

COMMANDS RUN:
- Reads of every listed report, the module README, the manifests, the sidecars and the counters; greps and reads of the Spark, core and entity-resolution sources: exit 0.
- `python3 -I` read-only summaries of `_run-manifest.json`, `_load-manifest.json`, `_spark-metrics.json` and `_table-digests.json` (run1 vs run2): exit 0.
- `grep -rniE "bedrock|openai|anthropic|HttpClient|sttp" modules/spark/src/main`: no match.
- Replay of the three section-14 snippets, extracted from the doc: exit 0. Output matches the doc: `464 464 130 130` / `594 [...]`; `360 [...]` plus the 5 DOI pairs; `29 True ['cross-community-edges', 'drop-records']` / `True`.
- Link check: all 25 relative links in `graph-analytics.md` resolve.
- `pgrep -f 'sbt-launch|xsbt.boot'` wait loop: free after 0 waits (2026-11-11T06:38:41Z).
- `sbt -batch "sparkAnalytics/Test/runMain org.scholarchain.spark.LocalRun ... --output-root $R/target/phase6/spark-p6-wo-08-replay --master local[4]"`: EXIT 0, `complete: …/spark-p6-wo-08-replay/run-7a0477f66d182b620ea0bbb8ce822db3`. Log: agent scratchpad `replay-localrun.log`
- `python3 -I` comparison of the replay against run 1, exit 0:
  - table digests without contentHash equal (29 True);
  - contentHash equal only for the 2 empty tables;
  - spark-metrics groups equal;
  - disclosures, jobs, algorithms, invariantsChecked, all 14 input hashes and configHash equal;
  - 0 invariant failures.
- pgrep check, then `sbt -batch` with four TableDump runMains (distance-estimates, component-summaries, window-summaries, path-evidence) on the replay output: EXIT 0. Log: agent scratchpad `replay-tabledump.log`. One parsing script failed with a KeyError on a field name and was rerun with the correct name.

TEST RESULTS: `sbt check` not run. This pass changed only documentation. Cited from the logs: `sbt -batch check` EXIT=0 with Spark `Passed: Total 40` (`verification/p6-wo-04-spark-engineer-sbt-check.log`, plus the orchestrator's independent log).

VALIDATION RESULTS:
- Link check: pass.
- Command replay:
  - LocalRun replayed and matches run 1 (above).
  - TableDump replayed.
  - The section 13 step 1 input regeneration was not replayed; the existing inputs were used, and their run IDs and hashes match the manifest inputs.
- Evidence review: every algorithm claim was checked against the source, including:
  - the `Iterate.fixedPoint` convergence and cap rule;
  - hash-min;
  - the BFS parent `minId` tie-break and its statuses;
  - effective diameter `cumulative*10 >= pairs*9`;
  - sample rank `hash32("sample/v1", seed, window, researcher)`;
  - the monotone rule;
  - the unweighted PC formula with `None` at degree 0;
  - betweenness scale `n/k/2`;
  - the h-index `min`;
  - Jaccard matching.
- Section 10 counts are cross-checked for internal consistency:
  - 66 = 10+20+36;
  - 48 = 66-18;
  - 268 temporal rows = 89+179;
  - 368 summaries;
  - coreness counts sum to the researchers per window.

ASSUMPTIONS:
1. Using TableDump (documented in the module README) on my own new replay output counts as an allowed replay. It supplied the distance, window-summary and path-hop values, which the recorded P6-WO-04 evidence lacks; the doc labels them as coming from the replay.
2. Largest-component fractions were first derived as largest/researchers and then confirmed against `component-summaries` from the replay.
3. The rates in the run manifest are decision counts. The Phase 5 gold-set rates are kept beside them, with denominators, because the handoff headline quotes those.
4. Updating the stale caveat in `docs/entity-resolution.md` is within my ownership and within this order.

RISKS (no hook or permission block happened in this run):
1. Discrepancy for spark-engineer: the module README says sampled betweenness "is exact only when every node is a source", while the `BridgesJob` scaladoc says "It is never exact betweenness". The doc records both and does not choose.
2. The run manifest `knownLimitations[0]` is labelled "Undercount" but describes the weight-2 OVERCOUNT. The label is ambiguous; spark-engineer should fix the wording.
3. New finding (replay `path-evidence`): the FOUND distance-2 benchmark path, scid-v1:b97f… → openalex:A5071709691 → scid-v1:f0ba…, uses `doi:10.1109/dac.2005.193824` for one hop and `doi:10.1145/1065579.1065662` for the other. These are one of the five IEEE/ACM twin pairs. So the path exists because the two records were not merged. Whether the two endpoints are one person is not established. The benchmark choice should be reviewed by spark-engineer, and the human should see it.
4. The module README still says "Nothing is unpersisted yet; that comes with the end-to-end runner (P6-WO-04)", but `Iterate.fixedPoint` does unpersist the previous round's state. This is a possible stale line; I did not verify it fully.
5. The replay logs are only in my scratchpad. The orchestrator may copy them to `verification/`. The new output root `target/phase6/spark-p6-wo-08-replay` is left in place, not deleted.
6. `docs/entity-resolution.md` section 9b still has a historical "three export files" sentence from the `hadoop-blocking/2` report. It is unchanged, as noted in the draft.

MANUAL ACTION REQUIRED: none. Open human decisions are recorded in the doc and not resolved: EMR is NOT RUN (deferred to after Phase 14), the Scala 2.12 (EMR 7.12) vs Scala 2.13 jar question is open, and the monotone label-propagation rule needs acceptance.

BLOCKED-ON OWNER: none blocking. Recommended routing: spark-engineer for RISKS 1 to 4.

BLOCKED-ON EVIDENCE: none. The input-regeneration replay (section 13 step 1) was not needed, because the inputs are unchanged and their hashes match.

NEXT GATE: The orchestrator and `code-reviewer` run the link check, command replay and evidence review on `docs/graph-analytics.md` and `docs/entity-resolution.md`, as part of P6-WO-09. Then the human gate.
