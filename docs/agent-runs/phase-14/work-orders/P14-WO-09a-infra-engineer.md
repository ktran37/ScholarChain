# P14-WO-09a (infra-engineer): close the code-reviewer conditions on P14-WO-09

Owner: infra-engineer. Paths: `scripts/**` and `infra/terraform/README.md` only. Builds on the uncommitted P14-WO-09 change (`scripts/cleanup.sh`, `scripts/test/fakes/terraform`, `scripts/test/test-cleanup.sh`); keep it.

Source: `docs/agent-runs/phase-14/reviews/p14-wo-09-code-reviewer.md` (APPROVE WITH CONDITIONS). Read it first; line numbers below are the reviewer's.

## Do

1. **Finding 1 (required): rerun test.** Add a test where the two `KEEP_ADDRESSES` are already absent from the real (fake) state: list mode succeeds; `--execute` succeeds with the same record count; no `state rm` call is made; the output says "removed now: 0".
2. **Finding 2 (required): recovery runbook.** In `infra/terraform/README.md` (teardown section, about 369-378), document what to do when `--execute` fails (a) after step 5 but before apply (role out of state; rerun works; if the teardown is abandoned, `terraform import` both role addresses, otherwise a later deploy hits EntityAlreadyExists), and (b) after a partly failed apply (a rerun is expected to die at "nothing is deployed", the deleted reports bucket, or a count mismatch; recovery is a fresh list mode plus a new human record, or a human-run `plan -destroy` and apply of what remains under a new record). Make `cleanup.sh`'s failure messages after step 5 and after a failed apply point to that section. Write only what the code does; mark anything inferred as inferred.
3. **Finding 3 (recommended): messages.** Make the die at about line 295 say that the state lost more than the role addresses; make a failing after-list say the role may already be removed; make failures after step 5 say the role is now out of state.
4. **Finding 4 (recommended):** if it is a small change, also check the real destroy plan with `plan_protected_deletes` (`scripts/lib/common.sh:387-391`) so the attachment and any role under another address are refused by value. Add a test.
5. **Finding 5 (recommended):** replace the negated `if <cmd> | grep -q …; then fail` checks (`test-cleanup.sh` 114, 129, 158, 318, 321) with the `grep … >/dev/null` form.
6. **Finding 6 (recommended):** let the fake fail the after-list (second `state list`) and add a test that it dies before any plan, on the copy and on the real state.
7. **Raw evidence (required, finding 7 and condition 3).** Write raw logs, unedited, under `target/p14-wo-09a/` (Bash `tee`; you cannot write `docs/agent-runs/**`, the orchestrator copies them):
   - `fail-before-rerun.log` only if the new rerun test fails against the P14-WO-09 script (otherwise state in the report that it passes before and after and why);
   - `test-cleanup.log` (`scripts/test/test-cleanup.sh`), `run-all.log` (`scripts/test/run-all.sh`), `shellcheck.log` (`shellcheck -x` on every changed script, with the exit code), `bash-n.log`;
   - No real-Terraform replay: do not run `terraform` against any copy of the state (dropped by the orchestrator; the human's read-only list-mode preview exercises the same sequence on a copy). Instead, by reading, make sure `cleanup.sh` deletes at the end of the preview every state copy and backup it wrote in the run directory, whatever file name Terraform 1.16.5 gives a backup (for example a glob over `<copy>*.backup`), and add a fake-based test for it.
   - Do not read, hash or copy `infra/terraform/envs/course/terraform.tfstate`.

Run long commands in the foreground.

## Do not

- No AWS call, no `cleanup.sh --execute` or list mode against AWS, no change to the real state file, no `terraform apply`/`destroy`/`import`, no credentials. No change outside `scripts/**` and `infra/terraform/README.md`.

## Report

The structured contract (STATUS … NEXT GATE), naming each finding as fixed, skipped (with reason) or not needed.
