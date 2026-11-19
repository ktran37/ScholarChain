# BONUS-EMU-WO-01 R2 (repair of re-review findings N1-N3): experiment-engineer final report

Saved by the orchestrator, 2026-11-19. Human decision in chat: "Fix N1-N3". Orchestrator verification after hand-back: `bash experiments/aws-emulator/test/run-tests.sh` rerun, "237 passed, 0 failed"; `git status --short` shows only `docs/agent-runs/bonus-aws-emulator/` and `experiments/` untracked.

---

STATUS: DONE. OWNER: experiment-engineer.

FILES MODIFIED (under `experiments/aws-emulator/`): bin/lib/common.sh, bin/f-poison.sh, bin/analyse.sh, bin/c-enqueue.sh, bin/c-standin-consumer.sh, bin/c-depth-collector.sh (call sites only), README.md, demo-checklist.md, test/run-tests.sh, test/stubs/aws. FILES CREATED: none.

Fixes:
- N1: new `emu_assume` (common.sh) accepts an assume only if AccessKeyId, SecretAccessKey and SessionToken are all non-empty and `sts get-caller-identity` with those credentials returns an ARN starting `arn:aws:sts::000000000000:assumed-role/<role name>/` (plain prefix comparison); otherwise returns 4 with `EmptyCredentials` or `CallerMismatch`. The caller check passes the credentials to that one command only; nothing is exported until the checks pass. `emu_use_identity` writes `mode: assume-failed` (errorCode, `callerSeen`); the caller stops with exit 4 before any queue call.
- N2: f-poison.sh uses one identity per step: `--send-as-role` (submitter) for the poison SendMessage only; `--as-role` (worker) for receives, the DLQ receive and the cleanup delete; the emulator caller, explicitly, for step 1 GetQueueAttributes, DLQ depth checks, StartMessageMoveTask and ListMessageMoveTasks. Every call goes through `as_id <slot>`, which clears the three credential variables before and after and sets only that slot's credentials; a static check confirms no `emu_aws_to` call in F bypasses `as_id`. Both roles pass the same rails. identity.json is `{mode: "per-step", steps: {queue-attributes, send, receive-delete, move-task}}`, each with `policyNamed` (true only for `*-embedding-job-submitter` on send and `*-embedding-worker-task` on receive/delete; false for a wrong role or the emulator caller; null for unrestricted calls). The unconditional "Calls signed with the role the queue policy names" text is gone; a wrong role's note says "NOT the role the queue policy names". analyse.sh shows one row per step. README and demo-checklist shot 16 document `--send-as-role`, per-step identities, the N1 rule and the policyNamed rule.
- N3: the non-empty precheck exits 4 (record stays `precheck-not-empty`); the README exit-code table says "4 a step failed after the run started (... for example a refused assume-role or F's non-empty-queue precheck)".

TEST RESULTS: fail-before "221 passed, 15 failed" (exit 1), including "R2-N1 assume-role EMPTY / exit 0; identity: ... "mode": "assumed-role" ... sends: 1" (reproduces N1), "R2-N1 assume-role MISMATCH / exit 0 ... sends: 1", "R2-N1 consumer empty credentials / exit 0; receives: 1", "R2-N2 F with --send-as-role ... USAGE ERROR: unknown argument --send-as-role", "R1-3 F non-empty refusal / exit 2" (N3). Intermediate runs: "217 passed, 20 failed" (author's subshell/`set -u` bug, fixed), a jq compile error (`label` is a jq 1.7 keyword, renamed `plabel`), "236 passed, 1 failed" (caller ARN missing on emulator-user rows, added). Final "237 passed, 0 failed" (exit 0): 224 plus 13 new cases (N1 3, N2 8, N3 1 README case) with three existing cases updated (enqueue identity checks policyNamed true; F `--as-role`-only checks per-step identity with the send as the emulator user, policyNamed false; precheck expects exit 4). The stub issues per-role key IDs (`STUBKEY-<role name>`) and logs `[key=...]` per call, proving which role signed each call; new injections `STUB_ASSUME_EMPTY`, `STUB_ASSUME_CALLER_MISMATCH`. `sbt check` not run (no Scala or build file changed).

VALIDATION: `bash -n` OK on 14 files; `shellcheck -x -S warning` exit 0; `terraform fmt -check -recursive` exit 0; `terraform validate` not run (provider download). `target/aws-emulator/tests` empty after the run.

ASSUMPTIONS: role names from the module (`${name_prefix}-embedding-job-submitter`, embedding-worker/main.tf:235; `${name_prefix}-embedding-worker-task`, :271), matched by suffix; the assumed-role ARN uses the role name; F's attribute, depth and move-task calls run as the emulator caller by design, labelled policyNamed null with notes; earlier README caveats kept.

RISKS: no guard block; SQS-delete-verb files changed with Edit only; Bash wrote only under `target/aws-emulator/tests/` and stdout. Not verified (recorded in F's identity.json move-task note): on AWS the move task's sends into the job queue may be checked against the job-queue policy, so a Phase 15 redrive caller may need the submitter role; needs a real-AWS check in Phase 15. Assume-role behaviour tested against stubs only. N4 unchanged, as the review allows.

MANUAL ACTION REQUIRED (human): `terraform init -backend=false -lockfile=readonly` and `validate` (provider download) or let stage1-apply.sh init; check 1.0.523 in versions.json; earlier findings 9 (off-camera start) and 10 (optionally delete `/private/tmp/claude-501/emu-tests.out`); confirm the commit prefix and the Dockerfile location.

BLOCKED-ON OWNER: none. BLOCKED-ON EVIDENCE: `terraform validate` output; emulator run evidence (Part 2).

NEXT GATE: code-reviewer confirms N1, N2, N3; then the human runs Part 2.
