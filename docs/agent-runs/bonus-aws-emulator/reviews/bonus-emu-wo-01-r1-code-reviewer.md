# BONUS-EMU-WO-01 R1: code-reviewer re-review

Saved by the orchestrator, 2026-11-19. Read-only re-review of experiment-engineer's fixes for findings 1-8 (report `agent-reports/bonus-emu-wo-01-r1-experiment-engineer.md`; orchestrator rerun "224 passed, 0 failed").

**VERDICT: APPROVE WITH CONDITIONS.** All eight findings are fixed in the code. The `--as-role` path keeps rails R1-R7 intact. The repair added three small defects; the one condition before Part 2 is N1.

## Findings 1-8

1. Fixed: `bin/redact-check.sh:26-28` allow-lists exactly `arn:aws:iam::127311923021:root`; lines 54-61 report it as INFO and remove only that ARN, so another ID on the same line is still a finding; line 43 catches `"`-delimited values; 000000000000 never a finding (line 62). Tests `test/run-tests.sh:530-550`.
2. Fixed: `README.md:161-177` caveat (a clean run without the role "is not evidence that the calls pass the queue policy on AWS"; even with it the emulator does not evaluate policies like AWS; real ecs-tasks and MFA trusts noted); `identity.json` per part, shown by `analyse.sh:104-107,162-164,189-191`. See N2.
3. Fixed: `bin/f-poison.sh:86-122` `trap finish EXIT` after the results directory exists; every exit writes `result.json`, `counters.json`, `SHA256SUMS`; write-once guard (line 89); `analyse.sh:169-186` says "not rehearsed" only when `f-poison/run/` is missing. Tests `run-tests.sh:607-651`.
4. Fixed: `f-poison.sh:146-153` DLQ depth only from the DLQ call's own line; failure records `dlqDepth=unknown (read failed)`. Test `run-tests.sh:653-659`.
5. Fixed: `c-standin-consumer.sh:94-107,126` batch floor(rate x visibility / 2) clamped 1..10; `--visibility-timeout-seconds` validated 1..43200 (lines 75-76); recorded in `params.json`; delete before pause.
6. Fixed: `analyse.sh:13-22,108-112,118-139,152` drain from the first stand-in delete; drained sample at or after both peak and that delete; definition printed.
7. Fixed: `README.md:15`.
8. Fixed: `Dockerfile:39` `ENV EMULATOR_TELEMETRY=off` before the RUN at line 43.

## `--as-role` rail check (`bin/lib/common.sh:248-309`)

- Credentials never written: stdout captured in a variable cleared after parsing (line 300); exported to the script's own environment only (296-301); stderr redacted into `assume-role.err`, scratch removed; `identity.json` holds role ARN, redacted caller ARN, expiration only. Test `run-tests.sh:570-574`.
- Assume only to the checked endpoint: line 283 `--endpoint-url "$EMU_ENDPOINT"`, after preflight in every caller (`c-enqueue.sh:74`/69, `c-standin-consumer.sh:90`/80, `f-poison.sh:134`/81, `c-depth-collector.sh:61`/56 no role).
- Only account 000000000000: `emu_check_role_arg` (`common.sh:262-265`) before preflight; test `run-tests.sh:581`.
- No fallback on a refused assume: returns 4, mode `assume-failed`; callers stop (`c-enqueue.sh:74-78`, `c-standin-consumer.sh:90`, `f-poison.sh:134`); test `run-tests.sh:582-589`.
- R2 order test still covers all six scripts (`run-tests.sh:505-509`).

## New defects

- N1 LOW, condition before Part 2, `bin/lib/common.sh:296-307`: if `sts assume-role` exits 0 without `Credentials`, empty variables are exported, the AWS CLI treats an empty `AWS_ACCESS_KEY_ID` as unset and falls back to the emulator credentials file, so calls are signed as `user/emulator` while `identity.json` says `assumed-role`; the `get-caller-identity` result is recorded but not compared. Defeats finding 2 and the "no silent fallback" claim (line 271). Fix (experiment-engineer): return 4 `assume-failed` (errorCode `EmptyCredentials` or `CallerMismatch`) unless all three fields are non-empty and the caller matches `^arn:aws:sts::000000000000:assumed-role/<role name>/`; add a stub case.
- N2 LOW, before Part 3, `f-poison.sh:9-12,134,165-167`, `README.md:167`, `demo-checklist.md:28`, `common.sh:259`: F signs the poison SendMessage with the worker role, but the job-queue policy allows SendMessage only to the submitter (`embedding-worker/main.tf:193-199`); F's `identity.json` says "Calls signed with the role the queue policy names", wrong for that send; step 1 GetQueueAttributes also runs as the worker (README line 177 says it has no such grant on AWS). Fix: a separate `--send-as-role` (submitter) for step 2, or state the limitation in the F header, README, `identity.json` and the REPORT.
- N3 INFO, `f-poison.sh:159`: the non-empty precheck exits 2 ("usage or argument error, nothing run", `README.md:185`) after preflight, identity and two attribute calls ran. Optional fix: exit 4 or reword the table.
- N4 INFO, `redact-check.sh:43`: the quote delimiter could flag any quoted 12-digit number; none expected (SQS timestamps 13 digits, epoch seconds 10); the README rule handles any finding.

## Other sections

TEST RESULTS: not run (allowlist); relied on the orchestrator's 224/224 and the author's 193/30 fail-before; read the new cases `run-tests.sh:528-659`.

ASSUMPTIONS: AWS CLI v2 treats an empty `AWS_ACCESS_KEY_ID` as unset (N1 rests on this); 224/224 accurate; the unread tails of `c-enqueue.sh` and `c-depth-collector.sh` hold no R1 change.

RISKS: one guard block (grep not on the reviewer allowlist), not retried; Read used instead. Assume-role behaviour untested against a real emulator. First-review findings 9, 10 and INFO 11, 12 remain human items.

BLOCKED-ON OWNER: experiment-engineer: N1 before Part 2; N2 before Part 3; N3 optional.

BLOCKED-ON EVIDENCE: `terraform validate` output; test output after the N1 fix.

NEXT GATE: experiment-engineer fixes N1, the orchestrator pastes the `run-tests.sh` output, code-reviewer confirms N1; then the human runs Part 2.
