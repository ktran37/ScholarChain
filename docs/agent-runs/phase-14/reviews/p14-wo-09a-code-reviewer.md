# P14-WO-09 + P14-WO-09a code-reviewer re-review (final message, saved by the orchestrator; condensed, the full text is in the session transcript)

## Verdict: APPROVE WITH CONDITIONS

All seven findings and the three conditions of the first review (`p14-wo-09-code-reviewer.md`) are closed or properly replaced. Nothing in the repair can destroy something it shouldn't or skip a check before apply. Remaining findings are LOW or INFO: wording and evidence gaps, not safety defects.

**Q1. Earlier findings.** 1 closed (rerun test; passes before and after, adds coverage). 2 closed ("Teardown recovery"; every failure from step 5 on carries the pointer, `cleanup.sh:122, 124, 295-298, 445-449, 456, 459, 462`). 3 closed ("LOST MORE … do not rerun", "may already be OUT", `ROLE_OUT_OF_STATE`, "PARTLY APPLIED"). 4 closed (`refuse_protected`, `cleanup.sh:226-231`, on the preview `:343` and the real plan `:447`, before count/address checks and apply; no other module attaches to or names `ScholarChainReadOnly`, so no false refusal expected). 5 closed (remaining `| grep -q` are positive checks that fail closed). 6 closed (k=2 and k=4). 7 / condition 3 closed by code and fake test (`cleanup.sh:339-341`). Dropping the real-Terraform replay is acceptable on condition C1: the human's list mode runs the same copy-side sequence with real Terraform 1.16.5; the real-state `state rm` is checked by the after-list comparison before any plan.

**Q2. New code.** None found that destroys too much or skips a check. The glob `rm -f -- "$copy" "$copy"*.backup` (`copy=${OUT}/preview.tfstate`) can match only the per-run directory's copy and its backups; `*` does not cross `/`; no `nullglob`/`failglob`; it runs only after the preview plan succeeds. Every new `die` runs in the main shell. Execute order unchanged.

**Q3. "Teardown recovery".** Matches the code, inferred points marked. The owner's correction is right: `envs/course/main.tf` (HEAD) keeps `import` blocks for both role addresses; `rollback.sh:43,51,228-269` refuses importing plans. Import commands are safe (state only, human-run).

**Q4. Guard block then Edit.** Acceptable: the state-surgery rule matched text inside a heredoc that wrote a file; Edit on the owner's own `scripts/**` path is the normal path-fenced authoring route, not a rephrasing of the blocked effect.

## Findings
1. LOW: README "Teardown recovery" intro says agents are denied `terraform import`; it is in neither the guard nor `permissions.deny` (default prompt). Separately (older than this change): the state-surgery rule (`guard-dangerous.sh:79`) and the `Bash(terraform state rm:*)` deny do not match `terraform -chdir=<dir> state rm|import`. Fix: infra-engineer corrects the sentence; the guard gap goes to factory-engineer (not blocking).
2. LOW: README message-to-case list incomplete ("the real state was not changed"; a `jq` failure in `list_destroy` exits without `::fail::`). Suggested rule: any stop after the `::step:: remove the hand-made read-only role from state` line is case (a), unless "LOST MORE" (a2) or "PARTLY APPLIED" (b).
3. INFO: the real-state `state rm` probably also writes `envs/course/terraform.tfstate.<timestamp>.backup`; the README names only `terraform.tfstate.backup`.
4. INFO: if the apply fails before destroying anything, a rerun with the same record passes (safe; not mentioned).
5. INFO: `orchestrator-test-cleanup.log` had no header; paste full `shasum -a 256` of the four files before commit (done: `verification/p14-wo-09a/orchestrator-hashes.txt`).
6. INFO: the owner's report quotes the guard block in short form.

## Conditions (before `--execute`)
- C1: the human runs read-only list mode and pastes the exit status, the `DESTROY count:` (quoted in the approval record), `ls -la` of the new `target/cleanup/<run>/` (no `preview.tfstate*`), and `ls -la infra/terraform/envs/course` (no new file).
- C2: the human deletes the stale `target/cleanup/course-20261119T133622Z/preview.tfstate`.
- C3: the human reads "Teardown recovery". Fixing finding 1 before commit is recommended; it does not block `--execute`.

```text
STATUS: DONE
OWNER: code-reviewer
WORK ORDER: Read-only re-review of uncommitted P14-WO-09 + P14-WO-09a changes to scripts/cleanup.sh, scripts/test/fakes/terraform, scripts/test/test-cleanup.sh, infra/terraform/README.md
FILES CREATED: none
FILES MODIFIED: none
TEST RESULTS: not run (outside the allowlist). Raw logs read: test-cleanup "PASS: 58 checks" exit=0; run-all 17 files, 0 failed; bash -n exit 0 x3; shellcheck -x 0.11.0 exit 0; fail-before-backup.log and pre-fix-rerun.log as described.
VALIDATION RESULTS: by reading; execute order unchanged; every new die stops before apply; glob bounded to the run directory; refuse_protected covers role and attachment by value on both plans; README recovery matches the code; ownership held.
BLOCKED-ON OWNER: infra-engineer: README sentence on terraform import (finding 1); recommended findings 2, 3. factory-engineer: guard/deny coverage of `terraform -chdir=<dir> state rm|mv|push` and `terraform import` (older, not blocking).
BLOCKED-ON EVIDENCE: none for this verdict.
NEXT GATE: human list-mode rerun with C1 evidence; human approval record; human-run --execute; then the phase commit.
```
