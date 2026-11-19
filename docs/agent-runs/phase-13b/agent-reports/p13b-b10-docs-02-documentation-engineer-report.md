STATUS: DONE
OWNER: documentation-engineer
WORK ORDER: P13B-B10-DOCS-02. (1) Replace the "see the current models page / B6-REPAIR-02 had not reported" text about the ER per-call timeout with the recorded facts, in `docs/entity-resolution.md` section 14 and `docs/runtime-agents.md` section 0B. (2) Repoint every "current models page" link to `models-v4.md` and fix line citations that moved. (3) Mark `docs/rest-api.md` section 20 check M as superseded and give a plain replacement command. (4) Mark the split `/6` "current" and "no human labels" statements in `docs/entity-resolution.md` (header and section 10) as Phase 5 history, pointing to the frozen `/7`, with no metric.

All four items are done. The citation test passes, all 23 cited paths exist, and every replay block I changed or added was re-run and matches. No sbt was run.

FILES CREATED: none

FILES MODIFIED:
- /Users/ktran/Downloads/cs441/ScholarChain/docs/entity-resolution.md
  - Status line: "No human labels exist yet" is now marked as Phase 5 history.
  - New paragraph "Phase 5 history, not current". It names the frozen `/7` (`SplitDesign.Version7`), the gate record `docs/agent-runs/phase-13b/human-gate-er-split-v7.md` (D-A; 283 labels, CALIBRATION 169, HELD_OUT 114), and the frozen manifest (`splitVersion` `/7`, `status` FROZEN). It records D-C (b), with its implementation cited to the P13B-A3a row of run-status, and says no metric is given (H1).
  - The version list and the update-history sentence about `/6` are marked as history.
  - Section 10 has a Phase 5 history note, and the split `/6` bullet now reads "current in Phase 5, now history".
  - Section 14 sources now include B6-REPAIR-02, B7-FOLLOW-06, B5-REPAIR-03 and `models-v4.md`.
  - Section 14.4: the version bumps `services-er-job/2`, `services-er-adjudicator/3` and `services-batch-main/3`, plus the new summary counters.
  - Section 14.5 is rewritten:
    - rule `services-er-call-timeout/1` and its formula: 435 s, worked as 3 × 130000 + 2 × 20000 + 5000;
    - `--max-seconds` at least 495, or the job exits 2 before anything is built; the script refuses entity-resolution below `--max-minutes` 11, or a given `--max-seconds` below 495, before any AWS call;
    - no call starts after an interrupt or when less than one call's timeout is left (`LLM_UNAVAILABLE: not started`);
    - worst case 300 requests and 614,400 output tokens per 100 calls, input tokens on top;
    - a call abandoned at the bound may still be billed;
    - where the value is recorded; the ER manifest still shows `timeoutMillis` 10000;
    - the three version bumps; `models-v4.md` as the current page;
    - test evidence.
  - Section 14.7: six replay commands added (`ErCallTimeout`, the adjudicator, job and BatchMain versions, the `ER_` constants in `run-batch-task.sh`, and the `models-v4.md` sha256), with a note that the text cites names, not line numbers.
- /Users/ktran/Downloads/cs441/ScholarChain/docs/runtime-agents.md
  - `[models3]` became `[models4]`, pointing to `../prompts/models/models-v4.md`.
  - New labels `[p13b6r2]`, `[p13b7f6]` and `[p13b5r3]`.
  - Section 0B: the sources sentence is updated, a new bullet "ER per-call timeout" has the facts above, and the tests bullet adds rag 399 (B5-REPAIR-03).
- /Users/ktran/Downloads/cs441/ScholarChain/docs/embeddings.md
  - `[models3]` became `[models4]` (v4), and the sources line names `models-v4.md` with a repoint note.
  - Section 19.4 adds rag 399 and the archived log.
  - The note on the `BatchMain` line now says the line was re-replayed (still 889) and that the text cites the name.
  - New labels `[p13b6r2]` and `[p13b5r3]`.
- /Users/ktran/Downloads/cs441/ScholarChain/docs/rest-api.md
  - `[models3]` became `[models4]` (v4).
  - Section 20: new paragraph "Check M is SUPERSEDED" with a replayed plain replacement block (`grep -n -A1 "lazy val services" build.sbt` and `grep -n "\.dependsOn(" build.sbt`). It states that the original block, which uses pipes and subshells, cannot be replayed under this pass's host rules. The original block was not edited.
- /Users/ktran/Downloads/cs441/ScholarChain/README.md: the models page link now points to `prompts/models/models-v4.md` ("the current models page").
- `git diff --stat` on these 5 files against HEAD (this pass and the earlier B10-DOCS pass together): 759 insertions, 14 deletions.

COMMANDS RUN (one plain command each, absolute paths, no pipes and no cd):
- `grep -n` / `grep -rn` / `grep -c` / `grep -o` on the docs, reports, the run log, `Split.scala`, the services sources, `run-batch-task.sh`, `scripts/README.md`, `infra/terraform/README.md`, `build.sbt` and the sbt logs: exit 0.
  - One `grep --include=*.md` failed with a zsh glob error ("no matches found") and was re-run without the glob.
  - The Grep tool was unavailable ("No such tool available").
- `ls -1` on the phase-13b directories and on the 23 cited paths: exit 0.
- `shasum -a 256` on the firewall artifact, the frozen manifest and `models-v4.md`: exit 0. Results: `5d9c8052…2caf`, `5425fc49…52bb`, `a2e16c29…cd44` (equal to the pins).
- `git -C <root> diff --stat -- <5 files>`: exit 0.
- `bash scripts/test/test-doc-citations.sh`: exit 0.

TEST RESULTS:
- sbt: not run. The work order forbids it while test-engineer's gate runs, and this pass changes no code.
- `bash scripts/test/test-doc-citations.sh`: "ok - the least-privilege table cites no script line numbers / ok - each of the 12 action rows cites at least one script step or function / ok - each of the 22 citations names an existing step or function that contains the cited call / PASS: 3 checks".

VALIDATION RESULTS:
- Path check: one `ls -1` listed all 23 repository paths cited in this pass.
- Reference labels: no `[models3]` remains. `[models4]`, `[p13b6r2]`, `[p13b7f6]` and `[p13b5r3]` are each defined exactly once per file (runtime-agents 4, embeddings 3, rest-api 1).
- Replay, final, after all edits:
  - entity-resolution 14.7, all 10 commands (4 old, 6 new): match.
  - rest-api section 20 replacement block (2 commands): match.
  - embeddings 19.6 `BatchMain` line: 889, unchanged.
- Facts in v4 checked:
  - Every section cited through `[models4]` exists in `models-v4.md`.
  - v4 changed only the ER bullet, the title, the owner line and the change log (B5-REPAIR-03).

ASSUMPTIONS:
1. Section 0B had no "B6-REPAIR-02 had not reported" sentence. I added the facts there as a new bullet instead.
2. In my docs, no line of `EntityResolutionJob.scala` was cited. The only cited `BatchMain.scala` line (889) is unchanged. I now cite names, and the replay comments still show the line numbers grep prints.
3. I left the section 20 block's comment lines unedited, so that I did not change a block I cannot replay. "Superseded" is stated in prose right after it.
4. I treat the 283-label count and the CALIBRATION/HELD_OUT counts as counts, not metrics.
5. The approver's personal name in the gate record is left out; I write "the human".

Claims resting on a single report:
- The 10000 / 20000 / 5000 meanings, the exit 2 timing, the not-started behaviour and `ASSUMPTIONS 5`, the abandoned-call billing (code reading only), and the ER manifest's `timeoutMillis` 10000 rest on B6-REPAIR-02 alone. The constants and versions are also replayed in code.
- The 99 script checks and the 42/42 mutants rest on B7-FOLLOW-06.
- rag 399 rests on B5-REPAIR-03, plus the archived log at line 3010.

RISKS:
- No guard, hook or permission block occurred.
- Discrepancies I did not fix:
  1. `docs/rest-api.md`, around line 1585 (Phase 10 prose: "The build edge is `services.dependsOn(core, rag)`"), and line 120 ("check M") are stale history outside item 3's scope. I left them; they need a later docs pass or an explicit work order.
  2. `scripts/README.md` and `infra/terraform/README.md` still cite `prompts/models/models-v3.md`. `infra/terraform` `main.tf` and `variables.tf` cite `models-v2.md` (B5-REPAIR-03 RISKS). The cited facts are unchanged, but the links are not to the current page. Owner: infra-engineer.
  3. The section 20 block still fails REPLAY-MATCH (check M and the earlier drift) and cannot be replayed under no-pipe rules.
  4. The ER manifest field `policies.<task>.llm.timeoutMillis` shows 10000, not the 435000 in effect (B6-REPAIR-02 RISKS). This is documented, and an optional entity-resolution-engineer change.
  5. Line numbers in the replay blocks may move before the commit.
  6. D-C (b) being implemented is cited from the run-status Steps table and was not re-checked in code.
- Resolved since my last report: the `scripts/README.md` ER cost line now gives 614400 (B7-FOLLOW-06), and the `models-v3` ER text has been replaced by `models-v4`.

MANUAL ACTION REQUIRED: none from this pass. The Part B gate items (G1, G2, G6, the deployed token cap and timeout) remain the human's.

BLOCKED-ON OWNER:
- Optional, infra-engineer: repoint the `models-v3`/`v2` citations in `scripts/README.md`, `infra/terraform/README.md`, `envs/course/main.tf` and `variables.tf` to `models-v4.md`.
- factory-engineer, after a human decision: the `CLAUDE.md` module-graph amendment (G1).

BLOCKED-ON EVIDENCE: the B10 `sbt check` of record on the final tree, which belongs to the orchestrator. A full re-point and replay of the `docs/rest-api.md` section 20 block needs a pass whose host rules allow pipes and subshells.

NEXT GATE: link check, command replay and evidence review by code-reviewer in the short final round, then the Part B human gate. I do not pass my own gate.
