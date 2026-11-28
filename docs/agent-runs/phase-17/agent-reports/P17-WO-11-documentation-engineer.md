# P17-WO-11 documentation-engineer: final status update (final report, saved by the orchestrator; local paths made relative)

STATUS: DONE. All six items are applied. One suggested wording (item 5) was adapted, and D17 and D18 were left unchanged on purpose.
OWNER: documentation-engineer
WORK ORDER: P17-WO-11: final status update of the README submission part, the final report and the demo script from the P17-WO-09 evidence.

FILES CREATED: none

FILES MODIFIED (under <repository>):
- README.md (9 lines changed, line count unchanged), sha256 b8315c9796fcd628de4e8ec7f958b0c43f1ddcfc487f901ce5b29bc2449f23f3
- docs/demo-script.md (9 lines changed, line count unchanged), sha256 db2ba3c3f1c5534eb72ab55d8ba008134ebd6978905635c24d266fac07c876ae
- reports/final/final-report.md (6 lines changed, 5 link definitions added after line 528; 579 lines before, 584 now), sha256 5ed42baef93715ef8bbf2d492ee7ddc89e84011cc4a2a017e8c5a7328470620f

CHANGED LINES (the changed part of each; the rest of the line is unchanged)

README.md
- **87**
  - before: no final run label.
  - after: adds "**Final run** means run by `test-engineer` on 2026-11-24 in a fresh clone of the documentation commit `b84f7ba` (report, evidence); its code is the same as at `ad262f3` (git diff check in the run status)."
- **89**
  - before: "The changed blocks were syntax-checked in both shells (...), not run again as a whole."
  - after: "The changed blocks were syntax-checked in both shells (...). In the final run the two API blocks and `scripts/check.sh` ran as printed; the changed Terraform, deploy, experiment and archive blocks (comments and variable names only) were not run as whole blocks."
- **105**, `sbt check` row
  - before: ended with the Phase 16 exit 0.
  - after: adds "Final run of `sbt clean check`, two attempts: **attempt 1 FAILED** (exit 1; 1 of 4,850 tests, `RepairR2Spec` F3, ran into its 30 s limit, and `VersionLedgerSpec` did not run; the machine slept during the run, which is the likely cause and not proven); **attempt 2 passed** (exit 0; 4,977 tests, 4,975 passed, 0 failed, 2 skipped) (totals)".
- **106**, `check.sh` row
  - before: baseline only.
  - after: adds "; final run: exit 0, all 13 gates passed (steps)".
- **203**
  - before: "The replay put the service in the background and filled in the token file, `AUTH` and the two IDs by hand; the printed token, variable and `jq` lines are new, and only the `jq` filters were run on the archived answer."
  - after: "That replay filled in the token file, `AUTH` and the two IDs by hand. Final run: both blocks as printed, in bash, and the `rm -r` line, with exit 0; the same six calls answered 200, the `jq` lines filled both IDs, and added calls without a token answered 401 (status codes, bodies beside it). One deviation: the service ran in the background and was stopped with `kill` on its own process ID, not Ctrl-C. `EVIDENCE_ID` is the identity item of the first claim, not the coauthor edge of claim-3 below."
- **251**, Reproducibility row
  - before: "Fresh-clone build passes;"
  - after: "Fresh-clone build passes (in the final run only at the second attempt);"
- **435**
  - before: "Phase 17 pages still go through the final review."
  - after: "Phase 17 pages count as accepted only after the final review (review reports) and the human gate."
- **442**, D04
  - before: "done"
  - after: "done; in the final run the first `sbt clean check` attempt failed on one timed-out test and the second passed"; final run link added.
- **452**, D14
  - before: "partial: release record and smoke evidence exist; a rollback was only tested offline; the Phase 17 manifest is pending"
  - after: "partial: release record, smoke evidence and the Phase 17 release manifest are written; a rollback was only tested offline; the release commit itself was never deployed"; link to releases/release-manifest.json added, no number copied.
- **455 and 456**, D17 and D18: unchanged. "Accepted only after the final review" is true before and after it.

docs/demo-script.md
- **64**
  - before: "The replay ran the service in the background with its own token file and saved responses with `-o`. The token and header lines of step 3 were used only in an equivalent form (P17-WO-05)."
  - after: "In the final run at `b84f7ba` (report, results) all local blocks of sections 1 and 2, with D1 to D6 and G1, ran as printed in zsh with exit 0 and the same jar; the service ran in the background and was stopped with `kill` on its own process ID. Step 1 cloned from a scratch clone. **Not run:** the hook probes of item 4, the Neptune console of item 11, all of section 3 (live AWS), and the last line above, `rm -rf "$HOME/sc-demo"`, which the permission classifier denied in the agent's session, so it is not replayed."
- **96**, item 7
  - before: ended at "so it is not run on camera".
  - after: adds "Say the final result at `b84f7ba` (same code) too:" with both attempts and `check.sh` 13 gates (totals, steps).
- **120**, item 14
  - before: "PASSED in a fresh clone with `--build` (baseline)."
  - after: adds "and as printed (output)".
- **122**, item 16
  - before: "D4 sent under P17-WO-05 only."
  - after: "D4 and D5 as printed, HTTP 200 (output)."
- **170**
  - before: "The D4 line is from the P17-WO-05 session (report), which sent the same question with a longer request body; its response was not saved."
  - after: "The final run sent D1 to D6 as printed and its saved output matches these lines (blocks 6 to 10)."
- **197**, item 17
  - before: two replays at `ad262f3`.
  - after: adds "; as printed at `b84f7ba`: exit 0, 10 s, the same run ID (output)".
- **200**
  - before: "the replay used other new roots."
  - after: "the replay at `ad262f3` used other new roots, the final run the printed one."
- **215**
  - before: "Both replays wrote"
  - after: "Both replays at `ad262f3` wrote"
- **217**
  - before: "(replayed under P17-WO-05 with an added `--report-dir` in a scratch directory)"
  - after: "(run as printed in the final run, output)"

reports/final/final-report.md
- **5**
  - before: "at commit `ad262f3`."
  - after: "at commit `ad262f3`; the final test run at `b84f7ba` was added under P17-WO-11."
- **124** (R3-1)
  - before: "... the human's hand changes in Phase 14, including the upload of the sample run and the secret values (Phase 14 gate)."
  - after: adds ", and the human's hand uploads of the other pipeline inputs in Phase 15 (staging steps; run log lines 102, 125, 142 and 224)."
- **294**
  - before: baseline, then Phase 16.
  - after: between them, "The final run used a fresh clone of `b84f7ba`, whose code is the same (git diff check, run status). There `sbt clean check` **attempt 1 FAILED** (exit 1): 1 of 4,850 tests, `RepairR2Spec` F3, ran into its 30 s limit, and `VersionLedgerSpec` did not run. The machine slept during the run, which is the likely cause and not proven. **Attempt 2 passed** (4,977 tests, 4,975 passed, 0 failed, 2 skipped), and `scripts/check.sh` passed all 13 gates (totals, report)."
- **474**
  - before: "... it is a step of that run."
  - after: adds "At `b84f7ba` it passed again (exit 0, 2,408 s); section 15 gives both `sbt clean check` attempts there, of which the first failed." and "a step of both runs".
- **482**
  - before: "HTTP 200; without a token, 401"
  - after: adds ". At `b84f7ba` the README's two API blocks, run as printed, gave the same codes (codes)".
- **492**
  - before: "The final release manifest and the final test run are the orchestrator's and are not claimed here."
  - after: "Revisions, digests and run IDs are in the release manifest; the final test run is in section 15."
- **529 to 533**: new link definitions wo09, wo09t, wo09c, rs17, relman.

COMMANDS RUN (exit 0 unless noted)
- Read-only `cat`, `sed -n`, `grep`, `ls`, `jq`, `git status`, `git diff` over the evidence. Two compound read calls ended with exit 1 (truncated output, an unmatched glob); their needed content was re-read.
- `git diff --name-only ad262f3 b84f7ba` filtered to paths outside docs, README and reports/final: empty.
- `git diff --quiet ad262f3 b84f7ba -- modules project build.sbt infra scripts tests experiments load-tests datasets prompts docker packaging`: exit 0.
- `shasum -a 256 -c --quiet EVIDENCE-SHA256SUMS` in verification/p17-wo-09: exit 0. An earlier `find -execdir` form was refused by `find` itself (relative PATH entry).
- Inline `python3 -I` link, anchor, leak and block check, run from scratch (no file written).
- `scripts/test/test-doc-citations.sh`: "PASS: 3 checks".
- `git diff --check`: exit 0. `shasum` on the three files.
- `sed -i` once, on final-report.md line 474 ("that run" to "both runs"). It is my own file; every other edit used Edit.

TEST RESULTS: not run (rule 4 forbids sbt and check.sh here). All test figures come from p17-wo-09/08-test-totals.txt, 03-sbt-clean-check-attempt-1.log (line 1834: 75.774 s, "timed out after 30 seconds"), 05-check.log and steps/summary.txt.

VALIDATION RESULTS
- Links: 294 relative links and anchors, 0 broken, no undefined reference. After the last two edits, 283 file links rechecked (pure in-page anchors excluded), 0 broken.
- README course text is byte-identical to `b84f7ba`, with the same line count. All fenced blocks in README and the demo script are unchanged, so "as printed" still holds.
- Leak scan over the three files (before the last two small edits, which only change prose and add one link): no home path, 12-digit number or key prefix; the only e-mail is the student line.
- D1 to D6 saved output was compared by reading with the "Expected" lines: match.

ASSUMPTIONS
1. "2026-11-24" is local CST; the API and demo runs are 2026-11-25 in UTC.
2. Item 7's `tail -n 3` is printed as prose, so WO-09 filled in the file name; I count it as run.
3. "Same jar" rests on the sha256 in demo/item-14-1.stdout and steps/06-smoke-local.log.
4. The `rm -r` exit 0 rests on the WO-09 report; api/cleanup-check.txt shows only that the directory was gone.

RISKS
- Item 5's exact wording was not used. It would place the uploads inside "hand changes in Phase 14", but the evidence puts them in Phase 15 (run log 102, 125, 142, 224; scripts/README staging table, record "none" for the jars, DTD, bootstrap, samples and configuration). I used the reviewer's sentence with the phase. The Spark runtime files had the human's approval logged in the run status, not a signed record.
- README:435 also says "and the human gate", which the order did not ask for. It claims no approval.
- README:251, README D04 and several demo lines were not listed by number. I changed them because they stated the baseline or an outdated replay label.
- The manifest is still being edited by P17-WO-10b. D14 says "written", not "complete".
- Guard blocks: none. Permission denials: none.

MANUAL ACTION REQUIRED: the human removes `$HOME/sc-demo` (open from WO-09). Tag, video and access remain the human's. Commit p17-wo-09/, releases/, the WO-09 report and run-status.md with these edits, or the new links break in a clone.

BLOCKED-ON OWNER: none for this order. For information, releases/README.md (deploy-engineer) still says `tests.final` is filled later and that full digests exist only in `target/`; P17-WO-10b covers it.

BLOCKED-ON EVIDENCE (none blocks this order)
- The demo's final `rm -rf "$HOME/sc-demo"` has no run.
- The cause of attempt 1 has no controlled reproduction.
- Whole-block runs of the Terraform, deploy, experiment and archive blocks do not exist; they are labelled so.

NEXT GATE: code-reviewer re-read of these lines for review A's C4 and C5 and review B's C2 and C3, then the human Phase 17 gate.
