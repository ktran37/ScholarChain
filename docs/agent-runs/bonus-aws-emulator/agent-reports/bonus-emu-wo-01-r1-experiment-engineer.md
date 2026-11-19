# BONUS-EMU-WO-01 R1 (repair of review findings 1-8): experiment-engineer final report

Saved by the orchestrator, 2026-11-19. Human decision in chat: "Fix 1-8". Orchestrator verification after hand-back: `bash experiments/aws-emulator/test/run-tests.sh` rerun, "224 passed, 0 failed"; `git status --short` shows only `docs/agent-runs/bonus-aws-emulator/` and `experiments/` untracked.

---

STATUS: DONE. OWNER: experiment-engineer.

FILES MODIFIED (under `experiments/aws-emulator/`): Dockerfile, README.md, demo-checklist.md, bin/lib/common.sh, bin/redact-check.sh, bin/c-enqueue.sh, bin/c-depth-collector.sh, bin/c-standin-consumer.sh, bin/f-poison.sh, bin/analyse.sh, test/run-tests.sh, test/stubs/aws. FILES CREATED: none.

Fixes:
1. redact-check: account rule matches 12 digits between `:`, `/` or `"` (quoted JSON values are findings); `ALLOWED` holds `arn:aws:iam::127311923021:root` (us-east-1 ELB account, data-lake main.tf:207, :249), reported as INFO only in that full ARN form; a bare quoted `127311923021` is still a finding. Tests: a Stage 1-shaped plan and three foreign-account forms.
2. Queue policies: optional `--as-role <arn>` (account 000000000000 only) on c-enqueue (submitter), c-standin-consumer and f-poison (worker); `sts assume-role` at the checked endpoint; temporary credentials in the process environment only, never written (tested); a refused assume exits 4, no fallback; every part writes `identity.json` (`emulator-user`, `assumed-role`, `assume-failed`), shown per part in `summary.md`. README: without the role the emulator caller bypasses the policy, so a clean run "is not evidence that the calls pass the queue policy on AWS"; even with it the emulator does not evaluate the policy like AWS.
3. f-poison: an EXIT trap writes `result.json` (COMPLETED/FAILED, failedStep, errorCode, httpStatus 501 implied by `NotImplemented`), `counters.json` and `SHA256SUMS` on every exit after start; analyse.sh reports "run started but failed at <step> (<code>, HTTP <status>)" or "run started but failed before writing result.json", never "not rehearsed" for a started run. 501 path tested.
4. DLQ depth taken only from a line the DLQ call appended; a failed read records `dlqDepth=unknown (read failed)` and stops at `dlq-attributes`. Tested (job depth 7 plus DLQ read failure).
5. Consumer batch = floor(rate x VisibilityTimeout / 2), clamped 1..10; timeout from GetQueueAttributes or `--visibility-timeout-seconds`; recorded in params.json. Boundary tests 0.4/s->2, 0.1/s->1, 1.9/s->9, 2/s->10, 5/s->10 (10 s), 5/s with 1 s->2.
6. Drain starts at the first stand-in delete in consumed.csv; definition printed in summary.md; fixture expectation 35 s -> 30 s.
7. README: "Plan and apply in `terraform/` run only through `bin/stage1-apply.sh`" (preflight first), with the reason.
8. Dockerfile: `ENV EMULATOR_TELEMETRY=off` at line 39, before the first RUN (line 43).
Also: demo-checklist shots 12 and 14-16 use `--as-role` and show the batch size; f-poison cleanup branch is an `if` block (Edit tool).

TEST RESULTS: fail-before "193 passed, 30 failed" (exit 1), each new FAIL reproducing a finding (for example "R1-1 redact-check: ELB principal / exit 4: FINDING (other 12-digit account ID)", "R1-3 F 501 result / ... result.json: No such file or directory", "R1-4 F DLQ read / ... queueDepth=7 dlqDepth=7", "R1-5 ... receive batch '10' ... expected 2", "R1-8 Dockerfile ENV line ''"). After fixes, first run "223 passed, 1 failed" (a too-broad negative grep in the test, narrowed). Final "224 passed, 0 failed" (exit 0), twice. 28 new R1 cases (R1-1 four, R1-2 nine, R1-3 five, R1-4 one, R1-5 six, R1-7 one, R1-8 one). `sbt check` not run (no Scala or build file changed).

VALIDATION: `bash -n` OK on 14 files; `shellcheck -x -S warning` exit 0 after an SC2155 fix (12 intentional SC2015 info notes); `terraform fmt -check -recursive` exit 0; `terraform init/validate` not run (provider download). Temp dir `target/aws-emulator/tests` empty after the run.

ASSUMPTIONS: (1) ELB principal allow-listed only as the full us-east-1 ARN. (2) httpStatus recorded only where the CLI error code implies it (NotImplemented = 501). (3) An F run through every step is COMPLETED even if the message never reached the DLQ; FAILED means it stopped at a step. (4) The collector stays on the emulator caller (recorded). (5) With `--as-role` the consumer may need `--visibility-timeout-seconds` (README says so).

RISKS: no guard block this round; files with the SQS delete verb changed with Edit only; Bash wrote only under `target/aws-emulator/tests/run.<pid>/` and stdout. Untested against a real emulator: `sts assume-role` behaviour, including the submitter role's MFA condition and the worker role's ecs-tasks-only trust (a refused assume is recorded and stops the run). Not addressed (human items): review findings 9, 10 and INFO 11, 12.

MANUAL ACTION REQUIRED (human): `terraform init -backend=false -lockfile=readonly` and `validate` (provider download) or let stage1-apply.sh init; check 1.0.523 in versions.json; start the emulator once off camera; optionally delete `/private/tmp/claude-501/emu-tests.out`; confirm the commit prefix and the Dockerfile location.

BLOCKED-ON OWNER: none. BLOCKED-ON EVIDENCE: `terraform validate` output; emulator run evidence (Part 2).

NEXT GATE: code-reviewer re-review (at least findings 1 and 3); then the human runs Part 2.
