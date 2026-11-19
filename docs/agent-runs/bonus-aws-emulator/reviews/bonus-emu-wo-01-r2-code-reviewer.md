# BONUS-EMU-WO-01 R2: code-reviewer confirmation

Saved by the orchestrator, 2026-11-19. Read-only confirmation of experiment-engineer's fixes for N1-N3 (report `agent-reports/bonus-emu-wo-01-r2-experiment-engineer.md`; orchestrator rerun "237 passed, 0 failed").

**VERDICT: APPROVE.** N1, N2 and N3 are closed; rails R1-R7 hold on the new code paths; no defect above INFO. The human can run Part 2.

- N1 closed: `emu_assume` (`bin/lib/common.sh:309-343`) clears outputs on entry (311), refuses `EmptyCredentials` unless all three fields are non-empty (329-332), runs `sts get-caller-identity` with the new keys as prefix assignments on that one command at `$EMU_ENDPOINT` (334-336), refuses `CallerMismatch` unless the ARN starts `arn:aws:sts::000000000000:assumed-role/<role name>/` (338-341); every failure clears keys, returns 4, exports nothing. `emu_use_identity` (359-382) exports only after success (376), else writes `assume-failed` with `errorCode`, `callerSeen`. Callers stop before any queue call: `c-enqueue.sh:74-78`, `c-standin-consumer.sh:90`, F `assume_slot` -> `f_fail assume-role-<slot> 4` (`f-poison.sh:157-163`), both slots resolved at 173-176 before step 1 (205).
- N2 closed: `f-poison.sh:149` unsets the credential variables; role keys held only in unexported `S_*`/`W_*` (148, 166-171); `as_id` (188-201) unsets before and after each call and sets only its slot; every `emu_aws_to` goes through it (send 233; consume 244, 273, 313, 320; operator 205, 215, 257, 289, 296). Test `run-tests.sh:700-710` proves from per-role key logs that no key crosses slots. `emu_policy_label` (`common.sh:281-303`) sets `policyNamed` true only for the policy-named suffix per call kind; the old unconditional label is gone (test `run-tests.sh:742-746`); `identity.json` `mode: per-step` (181-183); `analyse.sh:162-174` one row per step; README 167, 175-177 and demo-checklist shot 16 updated.
- N3 closed: precheck exits 4 (`f-poison.sh:225-228`); README exit-code table line 187.
- Rails: both STS calls use the checked endpoint; role ARNs checked as account 000000000000 before preflight (`f-poison.sh:89-90`, `common.sh:272-275`); caller ARN must be account 000000000000; `identity.json` holds role ARN, redacted caller ARN, expiration only (test `run-tests.sh:720-724`); preflight before the first AWS call in every script; `--target aws` still refused; queue URLs pinned to 127.0.0.1.

INFO (no condition):
- I1 `common.sh:338`: a non-standard assumed-role ARN form from the emulator fails closed with `CallerMismatch`, leaving emulator-user runs only. Owner: human; record the ARN form; do not loosen the check without review.
- I2 `README.md:172`: "signs every SQS call with them" is broader than F (corrected by line 177). Optional wording fix (experiment-engineer).
- I3 `common.sh:292-293`: `policyNamed` by role-name suffix only; acceptable inside the emulator.

TEST RESULTS: not run (allowlist); relied on the orchestrator's 237/237 and reading the R2 cases.

RISKS: assume-role tested against stubs only; unverified until Phase 15: whether move-task sends are checked against the job-queue policy, and N4.

MANUAL ACTION REQUIRED (human): `terraform init/validate` or let `stage1-apply.sh` init; check 1.0.523 in `versions.json`; one off-camera emulator start; optionally delete `/private/tmp/claude-501/emu-tests.out`; confirm the commit prefix and the Dockerfile location; for I1 record the ARN form on a `CallerMismatch`.

NEXT GATE: the human runs Part 2; then experiment-engineer writes Part 3 (REPORT.md) from the raw results.
