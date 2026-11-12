# P6-WO-08 documentation-engineer draft-pass report

Saved by the orchestrator, verbatim, from the agent's hand-back on 2026-11-11. This is the DRAFT pass; a final pass follows P6-WO-04.

---

Summary: I drafted `docs/graph-analytics.md` from recorded evidence and the current source. It covers jobs 1 to 3 only. Sections for jobs 4 to 11 are marked TO COMPLETE and have nothing drafted in them. I also fixed the stale three-file export description in `docs/entity-resolution.md` and added the resolver member-key note there. The source code confirms that note, with one caveat (RISKS 2). I did not replay the sbt commands, because this work order forbids running sbt, so the final pass still needs that replay. Recommended next step: send both files to `code-reviewer` together with the P6-WO-02 diff.

STATUS: DONE
OWNER: documentation-engineer
WORK ORDER: P6-WO-08 DRAFT pass. Create `docs/graph-analytics.md` (P/C/T/A/M/W as implemented, identity rules, partition and shuffle summary for jobs 1-3, the four uncertainty disclosures with Phase 5 rates and denominators, undercount and overcount sources, reproduction commands, TO COMPLETE placeholders for jobs 4-11). Fix the three-file export text in `docs/entity-resolution.md` and add a note on the resolver link member-key convention, checked against the source. Do not run sbt.

FILES CREATED:
- /Users/ktran/Documents/GitHub/ScholarChain1/docs/graph-analytics.md

FILES MODIFIED:
- /Users/ktran/Documents/GitHub/ScholarChain1/docs/entity-resolution.md
  - Section 9b: now lists the four `.jsonl` files plus the manifest (`hadoop-jsonl-export/2`, adds `works.jsonl`), with sources cited. Also changed "the three `.jsonl` files" to say there are four under v2.
  - "Canonical-link contract for Phase 6": new paragraph "Resolver member-key convention (observed)".

COMMANDS RUN:
- Reads (cat/sed/grep/wc) of the role file, work orders, run-status, both agent reports, counters JSON, regeneration log, module READMEs, README sections, Phase 5 handoff and evaluation summary, and the Spark, core, Hadoop and entity-resolution sources: exit 0. Two early commands failed with exit 1 only because zsh treated a literal `=====` echo separator as a command; nothing was written.
- `python3 -I` read-only inspection of `target/phase6/p4-jsonl/export-manifest.json` (exportVersion `hadoop-jsonl-export/2`, 4 files: 86/133/370/158 lines): exit 0
- `ls` and `grep` of the committed fixture `phase4-sample/`: 3 `.jsonl` files, `exportVersion` `hadoop-jsonl-export/1`: exit 0
- `python3 -I` link-shape check on `target/phase6/resolve/run-0109b636…/links`: exit 0
- `python3 -I` scratchpad script `scripts/memberkey.py`, an independent hash32 recomputation of the member key: 464/464 identity and 130/130 work links match, exit 0
- `python3 -I` edge-weight count on `target/phase6/spark-p6-wo-02/run-95c4ab5d…/coauthor-edges`: exit 0
- Replay of the two section-8 snippets, extracted from the doc into scratchpad `replay/block1.sh` and `block2.sh`: both exit 0, and the output matches the doc exactly (`464 464 130 130` / `594 [...]`; `360 [...]` plus the 5 DOI pairs)
- Link and path check (shell loop over markdown links and cited code paths): all OK, 0 missing
- Counters cross-check (`python3 -I`): 60 driver actions (maxRows 1×48, 2×1, 1000×11), 16 invariants with 0 violations, 62 uncertain-coauthor rows: exit 0
- One `sed -i ''` on `docs/entity-resolution.md` (wording of the OpenAlex prefix), then corrected with Edit: exit 0
- `date -u`, `git rev-parse HEAD`, `git status --short docs/`: exit 0

TEST RESULTS: not run. The work order forbids sbt in this pass, and these are documentation-only changes. The sbt figures in the doc are cited from `docs/agent-runs/phase-06/verification/p6-wo-02-spark-engineer-sbt-check.log` (EXIT=0, 25 Spark tests), not from my own runs.

VALIDATION RESULTS:
- Link check: every relative markdown link in `docs/graph-analytics.md` resolves (10 targets). Every code or evidence path cited in both docs exists (16 checked).
- Command replay: the two read-only Python checks in section 8 were replayed and the output matches the doc. The sbt reproduction commands (PipelineDriver, Phase4JsonlExport, ResolveCli, LocalRun) were NOT replayed, and the doc says so.
- Evidence review against the source:
  - Metric definitions match `CollaborationStatsJob.scala`: P_r comes from AUTHORED rows with a year in the window; T_r and M_r use teamSize-1; A_r = T/P; C_r is the edge count; W_r is the sum of jointPublicationCount.
  - The maxTeamSize guard is strictly `teamSize > maxTeamSize` (`CoauthorGraphJob`).
  - Windows are inclusive (`TimeWindow.contains`).
  - The representative work is chosen by `sortBy(-authors.size, workId)`.
  - A position with no link becomes an UNLINKED singleton (`CanonicalTablesJob`).
- The rates in the disclosures match `phase-05/evaluation-summary.md` section 2 and the resolver-run counts in the regeneration log.

ASSUMPTIONS:
1. The Spark sources and `modules/spark/README.md` are still changing under P6-WO-03 (SparkSupport line numbers moved while I was reading). The doc therefore cites Spark code by symbol, not by line, and states the tree and time it was read (HEAD 3321533 plus uncommitted work, 2026-11-11T04:30Z).
2. For disclosure 2 I give both the gold-pair rates (evaluation summary) and the decision counts of the reference resolver run, each labelled with its denominator. The handoff headline 41.6%/47.8% is quoted verbatim.
3. That each weight-2 edge is "one paper" is spark-engineer's finding. My replay confirms only the weights and the 10.1109/10.1145 DOI prefixes, and the doc says that. The double count in P_r, T_r and W_r of those endpoints is labelled as derived from the definitions, not measured.
4. In disclosure 4, I assign "every metric of a LINKED node" to the CALIBRATION / RESEARCHER_IDENTITY precision figure. The per-metric MetricSupport entries are left TO COMPLETE for P6-WO-04.

RISKS:
1. No hook or permission block happened in this run.
2. Member-key caveat, found by reading the code. The resolver computes `StableIds.mentionId(StableIds.workId(source.id, recordId), position-1)`. Spark's `Keys.resolverMentionId` uses the raw string `"<source>:<sourceRecordId>"`. The two are equal only if `workId` leaves the record ID unchanged: no surrounding whitespace, no percent-encoding, no `http(s)://openalex.org/` prefix. This holds for all 464 links of the reference run. Otherwise the position would quietly become an UNLINKED singleton, which undercounts merges. I documented this and did not change any code. The orchestrator may want to route it to spark-engineer (a test or a check) or to domain-engineer (a named StableIds helper, as P6-WO-02 already recommended).
3. `docs/entity-resolution.md` around line 573 (section 9b, "Version change") still says "the three export files are byte-identical before and after". This is a historical hadoop report claim about the `hadoop-blocking/2` change. I have no evidence of how many files existed at that time, so I left it as it was.
4. The reproduction commands in `docs/graph-analytics.md` section 7 are copied from the logs and reports and have not been replayed. Until the final pass replays them, they are recorded evidence, not verified commands.

MANUAL ACTION REQUIRED: none

BLOCKED-ON OWNER: none for this pass. Optional routing for the orchestrator: spark-engineer or domain-engineer for RISKS 2.

BLOCKED-ON EVIDENCE:
- The sbt command replay for the final pass (PipelineDriver, Phase4JsonlExport, ResolveCli, LocalRun), blocked by this work order's no-sbt limit.
- Every TO COMPLETE section waits on P6-WO-03 and P6-WO-04 outputs: components, paths, communities, bridge-measure definitions and limitations, k-core, temporal analysis, summaries, export, run manifest with MetricSupport, stage DAG and shuffle metrics, metric distributions.

NEXT GATE: Link check, command replay and evidence review by the orchestrator and `code-reviewer` on this draft. Then the P6-WO-08 final pass after P6-WO-03 and P6-WO-04 land, including the sbt command replay. Then the human gate.
