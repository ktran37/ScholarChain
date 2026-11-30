# P17-RD-WO-06 documentation-engineer report (saved by the orchestrator, 2026-11-30)

- STATUS: DONE. OWNER: documentation-engineer. FILES CREATED: none.
- FILES MODIFIED:
  - `README.md` (submission part only, lines 22 to 459; course text below line 464 and the matrix unchanged): line 22; diagram label at 41; note at 52; the env-var row; rollback and smoke paragraphs at 167 and 169 (link to the Phase 17 deployment report); teardown count at 239; results row 247; the cost note; Known limitations "No live stack", "Where linkage is shown", "Scale", "Deployment shape", "Never run live"; Inventory, Cleanup date, Archived results; deliverable index rows D11, D13, D14, D19, D20.
  - `docs/experiments.md`: title, intro and 1.1 cover G; new section 2.8 (Experiment G: method, per-phase table, scaling events, CloudWatch maxima, model cost, what it shows and does not, plots and CSVs); section 3 elasticity row and scale-event table; new 4.4 (Phase 17 cost estimate); section 5 (G attempt 1, the retry, the redeploy failures); section 6 items 7, 8, 14 and new item 19; section 7 (Phase 17 teardown and inventories); section 8 sources.
  - `docs/runbook.md`: line 5, 2.3, 2.6, 2.7, section 3 (three Phase 17 smoke passes, step 4b live), section 4 (four P17 failure rows), section 5 (the two live rollback legs replace "Never run on AWS"), section 8 (Phase 17 teardown and inventory).
  - `docs/demo-script.md`: header and classes ("ARCHIVED 2026-11-29"; no LIVE class), items 4, 11, 12, 13, 16, 18 to 22, section 3 "What the 2026-11-29 redeploy showed" with the not-shown list, the checklist.
  - `reports/final/final-report.md`: lines 5, 9, 13, 24, 25, 164; sections 13, 15, 16, 17, 20, 21, 23, lesson 9, 25; seven reference definitions.
  - `docs/evaluation.md`: line 414 only.
  - Beyond the six named files, under the order's "find the others": `docs/architecture.md` (14, 186, 193, 229, 238, 239, 250), `docs/threat-model.md` (3, 171, 189, 202-203), `docs/service-limits.md` (175), `docs/rest-api.md` (196).
- COMMANDS RUN: read-only `cat`, `sed`, `find`, `ls`, `jq -c`, `wc -l`, `grep`; replays of the demo commands it added (graph-node body: Researcher, Randal E. Bryant; result body: claim-1 UNSUPPORTED, claims 2 and 3 VERIFIED; full plan record: 247 create, 3 import, destructive 0; describe-services: 1/1, 1/1, 0/0; G scaling events: 3 for the API, `[]` for the graph; inventories 259 and 154; cleanup summary "DESTROY count: 251", "251 destroyed", "cleanup complete; ScholarChainReadOnly kept"); three `python3 - <<EOF` heredoc edits of its own files (gap 1A, disclosed); `git diff --check`: exit 0.
- TEST RESULTS: not run (documentation only; COMMON rule 4).
- VALIDATION RESULTS: link check over the 10 changed files "TOTAL: 1111 relative links (99 with anchors), 0 bad"; leak scan of the added lines clean; README course text unchanged.
- ASSUMPTIONS: stale lines in its other docs are in scope; stack time 21.3 h (09:31:30Z to about 06:47Z) at the `redeploy-plan.md` rates plus the about $0.15 one-off estimate: about $3.5 to $4.4, an estimate with no bill read; facts found only in `run-status.md` cited there.
- RISKS: guard blocks, not worked around: two `jq` calls containing `.key` ("command references secret material: .key"); a Write of a link-check helper to the session scratchpad ("documentation-engineer may not write … (outside its owned territory)"), after which the checker ran as a read-only inline heredoc. Noted: `run-status.md` named the staging file `goal1-describe-services-1032Z.txt`, committed as `describe-services-20261129T1032Z.txt` (the orchestrator added a note). Left unchanged as not made stale by Phase 17: "Nothing has been called live yet" in embeddings.md, storage.md, runtime-agents.md and rest-api.md lines 36 and 43.
- MANUAL ACTION REQUIRED: the human records the video and adds its link (README line 3 and D19; final report section 6.2).

## Round 1 (code-reviewer findings 1, 4 and 5), Edit tool only

- Finding 1: `docs/experiments.md` 510-514: the first scale-in (3 to 2, 11:56:26.071) in the low phase, the second (2 to 1, 11:59:26.098) about 39 s into the collection wait after the low phase ended at 11:58:47.664 (cited to `phases.csv` and `tasks.csv` line 81).
- Finding 4: the G model calls row marked "(included in the row above; not added again)".
- Finding 5: the video is "not recorded yet … to be recorded from archived evidence" in `docs/experiments.md` item 14, README "No live stack" and D19 ("not done"), final report section 6.2 and section 23, and `docs/demo-script.md` line 5.
- Link check: "TOTAL 563 relative links, bad 0" (README 242, experiments 145, demo-script 78, final report 98). No guard block.
