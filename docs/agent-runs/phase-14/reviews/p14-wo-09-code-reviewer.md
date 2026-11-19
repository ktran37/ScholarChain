# P14-WO-09 code-reviewer report (final message, saved by the orchestrator)

## Verdict: APPROVE WITH CONDITIONS

The fix is correct. The reviewer found no defect in the diff that could destroy something it shouldn't. Before `--execute`, two medium findings (1, 2) need closing and the test evidence needs pasting raw. The reviewer could not run any test itself (`bash`, `shellcheck` and `run-all.sh` are not on its allowlist).

**Question 1: the new logic in `scripts/cleanup.sh`.** Correct.
- `state_addresses` (232-248) writes `terraform state list` to a file, never to a pipe; sorts with `LC_ALL=C`; dies on any non-zero exit.
- `remove_keep_addresses` (258-298): before-list; `grep -qxF` against the file (no pipe); one `state rm` of the present addresses with an exit-code check; after-list; dies if either KEEP address remains; expected = before minus `keep-addresses.txt` (`|| [[ $? == 1 ]]` accepts an empty result and rejects grep exit 2); `cmp -s` of expected against after.
- Exactly the two addresses are removed; any shortfall or extra removal dies before `destroy_plan`.
- A rerun with the role already out of state passes by reading (`present=()`, no rm, "removed now: 0").
- No `| grep -q` pipe on Terraform output remains in `cleanup.sh`; checked `deploy.sh`, `rollback.sh`, `plan.sh`, `archive-evidence.sh`, `run-bounded-pipeline.sh`, `smoke-test.sh` at HEAD: every other `grep -q` reads a file.
- Every other pipe in the `cleanup.sh` and `common.sh` paths ends in a reader that consumes all its input (`jq`, `tee` with `PIPESTATUS[0]`, `sort`, `sed`, `tr`, `wc`, `cut`). `common.sh:149` `echo | head` is not on the cleanup path.

**Question 2: execute order.** Holds, every check exits before apply: record check (141-149); preserve list (382); out-of-state blockers (385, 395); preview on the trimmed copy and count against the record (397-401); downloads (404); verified `state rm` on the real state (406-407); real destroy plan, role check, count and address equality with the preview (409-417); apply (419-424). Each step runs outside any conditional context, so `set -e` and `die` exit the script. A failure after step 5 but before apply is recoverable by a rerun (untested: finding 1).

**Question 3: fake and tests.** The fake exits 141 whenever `state list` writes into a pipe (`fakes/terraform:159`, default on in `test-cleanup.sh:19`); against the old script this reproduces the live "prevent_destroy set (fake)" failure. A regression to the pipe pattern would fail the list-mode and execute positive tests and the exact `state rm` call checks (lines 91, 325). No-op rm, over-removing rm and failing-list cases are covered for the copy and the real state, each asserting no plan and no apply. Fail-before and "PASS: 47 checks" accepted only as reported.

**Question 5: ownership.** Diff touches only `scripts/cleanup.sh`, `scripts/test/fakes/terraform`, `scripts/test/test-cleanup.sh`; the two untracked files are the orchestrator's work order and saved report. No privilege widened.

## Findings (most severe first)

1. **MEDIUM: the rerun path is untested** (`test-cleanup.sh:251-333`). No test runs list mode or `--execute` with the two role addresses already absent from the real state (the `present=()` branch, `cleanup.sh:276`). Scenario: a first `--execute` removes the role from state, the real plan then fails, the human reruns. Condition: add a test with the role removed from the real state expecting list-mode success, `--execute` success with the same record count, no `state rm` call, and "removed now: 0".
2. **MEDIUM (pre-existing): no recovery path after a partly failed apply** (`cleanup.sh:424`, `137`, `313-315`, `399`). The destroy plan sets every root output to null; outputs with no resource dependency may be removed early (expected, not verified). After a partial apply, a rerun would likely die at line 137 ("nothing is deployed"), or on the deleted reports bucket (329), or on a count that no longer matches the record (399). The only guidance printed is "resources may remain: terraform state list". Condition: the human acknowledges this, or the owner documents a recovery runbook (fresh list mode and new record, or a human-run `plan -destroy` and apply of what remains).
3. **LOW: misleading or missing "what changed" messages on the real-state path.** Line 270's text "may have lost only the read-only role addresses … nothing was destroyed" is reused by the die at 295, which fires exactly when more was lost. A failing after-list (284 → 244) does not say the role was already removed. Failures after step 5 (411, 414, 416, 417) do not say the role is out of state or how to recover (rerun; or, if abandoned, `terraform import` both addresses). If abandoned, a later `deploy.sh` would try to create `ScholarChainReadOnly` and fail with EntityAlreadyExists. Not in `infra/terraform/README.md` (369-378, 451-459).
4. **LOW: the role check covers only the role** (`cleanup.sh:413`). `common.sh:387-391` `plan_protected_deletes` covers role and attachment by value and would also catch a role under a different address.
5. **LOW: the tests use the same fail-open pattern.** `if <cmd> | grep -q …; then fail` at `test-cleanup.sh:114, 129, 158, 318, 321` pass silently on SIGPIPE under pipefail. Use `grep … >/dev/null` as `no_apply`/`no_plan` do.
6. **LOW: fake coverage gaps.** `FAKE_TF_STATE_LIST_RC` fails only the first `state list`, so an after-list failure is never exercised. The SIGPIPE model fires on any pipe, including `$(…)`: conservative, acceptable.
7. **INFO: live rerun checks.** The approval record must quote the new list-mode `DESTROY count:`. Confirm by `ls` of the scratch replay directory that `-backup=<copy>.backup` stops the extra `<copy>.<timestamp>.backup` (otherwise a second state copy is left under `target/cleanup/<run>/`). Delete the stale `target/cleanup/course-20261119T133622Z/preview.tfstate` (725770 bytes). Out-of-state blockers are checked before downloads of up to 1800 s each; a pipeline started in that window is not caught (pre-existing).

**Question 4, code never run live.** Proven by the failed live list-mode run: `tf_output` parsing (137, 164-171, 313-315), `prefix_count`, the Step Functions, EMR and ECS checks, the timed plan. Never run: `show -json` plus `list_destroy` on a real plan, `preserve_prefixes` (`aws s3 cp --recursive`), apply; no defect found by reading. Reports bucket is SSE-S3 with no storage transition (no Glacier). `cleanup_mode = true` in `course.tfvars` since `a2e262c`, so `force_destroy`, `skip_final_snapshot`, `deletion_protection` should already be in state. EMR security groups set `revoke_rules_on_delete`.

## Conditions for approval
1. Add the rerun test from finding 1.
2. The human acknowledges finding 2, or the owner documents the recovery runbook.
3. The orchestrator pastes raw output of `scripts/test/run-all.sh`, `shellcheck -x`, the fail-before run, and the real-Terraform scratch replay, including the scratch-directory `ls`.

Findings 3 to 5 are recommended, not required.

```text
STATUS: DONE
OWNER: code-reviewer
WORK ORDER: Read-only review of P14-WO-09 (infra-engineer) uncommitted changes to scripts/cleanup.sh, scripts/test/fakes/terraform, scripts/test/test-cleanup.sh
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: git diff/status/log/show and ls (read-only allowlist; full list in the session transcript)
TEST RESULTS: not run (outside the code-reviewer allowlist). Owner-reported only: test-cleanup.sh "PASS: 47 checks"; run-all.sh "script test files failed: 0"; bash -n and shellcheck -x clean; fail-before reproduced.
VALIDATION RESULTS: code reading. No pipe-induced false negative remains in cleanup.sh or the common.sh paths it calls. KEEP removal is exact and checked by cmp before any plan. Execute order is safe and every check dies before apply. Live plan log confirms prevent_destroy on the attachment was the only error.
ASSUMPTIONS: root outputs with no resource dependency are removed early in a destroy apply (not verified); deployed state holds cleanup_mode-derived values; the owner's real-Terraform replay is accurate as reported; data sources appear equally in preview and real plan.
RISKS: several commands blocked by the guard's reviewer allowlist (quoted verbatim in the transcript), each rephrased only into another read-only command. Live risk: findings 2 and 3.
MANUAL ACTION REQUIRED: human reruns list mode and quotes the new DESTROY count in the approval record; human acknowledges finding 2 (or requires the runbook) before --execute; human deletes target/cleanup/course-20261119T133622Z/preview.tfstate.
BLOCKED-ON OWNER: infra-engineer: rerun test (finding 1); recommended fixes for findings 3, 4, 5 and the finding 2 runbook.
BLOCKED-ON EVIDENCE: raw output of run-all.sh, shellcheck -x, the fail-before run, and the real-Terraform scratch replay with the scratch-directory ls.
NEXT GATE: owner closes the conditions; code-reviewer re-review; human list-mode rerun; human approval record; human-run --execute.
```
