## Verdict: APPROVE WITH CONDITIONS

None of the repairs needs to be redone.
- **B6-REPAIR-02 (R10-01, R10-04): correct.** The formula is a true upper bound on one counted call's HTTP chain for both clients.
  - Anthropic: up to 1 + maxRetries requests. Each is bounded by `requestTimeoutMs` plus a connect timeout of at most 5 s, and waits are at most `max(retry-after ≤ 20000, backoff ≤ 8000)`.
  - Bedrock: `apiCallTimeout` is `requestTimeoutMs` + 10 s per attempt, and backoff only.
  - The fail-before logs and the 213/213 run are real.
- **Professor condition 3 still holds.** In `BoundedAdjudicator.adjudicate` (`Adjudication.scala:361-381`) the gate check runs before the prompt is rendered, before the cache is read and before `call`. The new `admit` runs only inside the adapter's `complete`, after all of that. `Adjudication.scala` (11:23:46), `ResolveEntry.scala`, `AdjudicationFirewall.scala` and the firewall artifact (09:15:35) have not changed since round 10.
- **Gate evidence:** B5-REPAIR-03's `sbt check` (`part-b/verification/p13b-b5-repair-03-sbt-check.txt:3005-3030`) ran from about 13:33:26 to 13:57:30 and exited 0.
  - Totals: 69 / 299 / 977 / 101 / 814 (1 skipped) / 399 / 323 / 213 / 1284, Failed 0 in every module; meta-build 127/127; "Recorded passing gate".
  - It started after every Scala or build edit in this round: services 12:59-13:01:54, `ModelCallLog.scala` 13:32:18, `PromptFilesSpec` 13:32:43, `build.sbt` 07:10, batch Dockerfile 12:23:53, `observability/main.tf` 10:02.
  - The script and README edits (13:33-13:35) are not read by any Scala test.

**Conditions:**
1. Before the human signs: the orchestrator fixes R11-02 to R11-05 in the two drafts.
2. At the gate: the human decides R11-01 (fix it or accept it).
3. Still pending: the B10 check of record and package on the final tree (B8 is still editing), and the separate B8 review.

## Earlier findings
| Finding | Status | Evidence |
|---|---|---|
| R10-01 | CLOSED (code, models page, G6) | `ErCallTimeout.scala:69-85` gives 435000 ms and `minMaxSeconds` 495. `EntityResolutionJob.scala:113-131` returns exit 2 before anything is built. The checks at `:264-273` refuse a call after an interrupt or when less than one call's timeout is left. The dispatcher's timer (`BatchMain.scala:644-648`) starts just before `family.run`, so the job's deadline matches it. `models-v4.md:116` matches the code. A stalled response body is still unbounded, and that is documented. Small leftover in R11-01. |
| R10-02 | CLOSED | The dry-run line in `run-batch-task.sh` prints N × 3 × 2048 tokens, "input tokens on top". |
| R10-03 | CLOSED | `infra/terraform/README.md` step 7: `embedding` is not a one-off family. |
| R10-04 | CLOSED | `LanguageModelAdjudicator.recordedClient:143-153`; `EntityResolutionJob.clientText:587-592`; tested at `ErBatchJobSpec:850-885`. |
| R8-05 | CLOSED | Only the comment changed in `docker/batch/Dockerfile:9-13`; no instruction line changed. The check started 12:24:04, after the edit at 12:23:53. |
| R4-05 (docs part) | CLOSED | `docs/storage.md` row 5.1 and section 16.3; `docs/embeddings.md` section 4 now says `/10`. |
| R7-02 (docs) | CLOSED | `docs/rest-api.md` section 21. The human still accepts it (draft condition 5). |
| R7-06 | Documented; the human decides (condition 6) | `docs/rest-api.md` section 21. |
| R8-07 (3) | CLOSED in the draft | Draft condition 4. |
| R9-07 | CLOSED in the plan | The firewall artifact is staged with `modules/entity-resolution/src`, and there is a check by name (plan :102). |
| R2-03, check of record | OPEN | Orchestrator, B10. |
| R1-01 | OPEN | Human, G1. README now states the difference from `CLAUDE.md` openly. |
| R1-02, R4-02, R5-02, R5-11 (test part), R9-06 | OPEN | B8. |
| R2-04 / G11, R4-08 / G5, R4-09 / G8, R6-01 / G4, R6-04 + R6-08 / G9, R8-06 / G10, R9-05 / G7, R3-07 (condition 8), R5-16 and R6-07 (process notes) | Carried in the draft | Human. |
| R5-01 / G2 | Carried, but the text is incomplete | See R11-03. |
| R8-01 remainder, R1-10 remainder (decision 8 table) | NOT carried | See R11-04. |
| R1-11, R3-08, R5-13, R5-14 | Not routed (informational) | |

## New findings, most severe first

**P13B-R11-01 LOW. Owner: service-engineer, or the human accepts it at the gate.**
- **Where:** `EntityResolutionJob.scala:268-272`, and `ErCallTimeout.scala:34-35, 46`.
- **Problem:** the check before each call compares the time left with `callTimeoutMs` only. `ReserveMs` (60 s for resolving and uploading) is used only in `minMaxSeconds`.
  - So a call that starts with just 435 s left can end right at the deadline. The job then times out (exit 7) with no `manifest.json` written.
  - Every billed call in that run is wasted, and a rerun pays for them again.
  - This only happens in the worst case (slow calls near the end of a run). The cost is at most one run's budget.
- **Fix:** start a call only when `leftMs >= callTimeoutMs + ReserveMs`, and add a test with a simulated clock.

**P13B-R11-02 LOW (before the gate). Owner: orchestrator.** Parts of `drafts/part-b-gate-record-proposal.md` are out of date:
- `:46` and `:95` call `models-v3.md` the current page. It is now `models-v4.md` (pin `a2e16c29…cd44`).
- The scope leaves out B5-REPAIR-03 (`:41-46`) and B6-REPAIR-02 (`:47-53`: `ErCallTimeout`, the pre-call checks, `services-er-job/2`, `-adjudicator/3`, `-batch-main/3`).
- `:66` says "FOLLOW-01 to -04". It should also cover -05 and -06, including the ER run-time floor.
- The list of question-card answers (`:22-25`) leaves out the R10-01 answer, "Derive from model budget (Recommended)".
- `:69` and `:81` say "rounds 1-9". It should be 1-11.
- The docs placeholder at `:68` can now be filled in (B10-DOCS and B10-DOCS-02).

**P13B-R11-03 LOW (before the gate). Owner: orchestrator.**
- **Where:** G2 (`:102`).
- **Problem:** G2 does not say that the 120000 ms timeout also sets:
  - the ER per-call timeout (435 s);
  - the run-time floor (`--max-seconds` 495, `--max-minutes` 11).
- If G2 is reverted, the `run-batch-task.sh` constants (`ER_CALL_TIMEOUT_SECONDS`, `ER_MIN_BATCH_MAX_SECONDS`) must be recomputed (165 s and 225 s at 30000 ms). Until then they are too strict, not unsafe. The infra README revert note already says this; G2 should too, because G2 is what the human approves.
- G6 (`:122-123`) is now correct against the code. Adding "`--max-minutes` at least 11" there would help.

**P13B-R11-04 LOW (before the gate). Owner: orchestrator.** Not every open item reaches the proposal's follow-ups or risks. Missing:
- the R8-01 remainder (an optional SIGTERM hook; service-engineer);
- R11-01;
- the ER manifest field `policies.<task>.llm.timeoutMillis` still shows 10000 while 435000 is in effect (B6-REPAIR-02 RISKS; optional, entity-resolution-engineer);
- the `run-batch-task.sh` ER constants are tied to Terraform and `maxRetries` only by a comment (B7-FOLLOW-06 RISKS);
- old models page citations (R11-06);
- `docs/rest-api.md` section 20: a replay block that cannot be re-run, and Phase 10 text `dependsOn(core, rag)` (B10-DOCS-02 RISKS 1 and 3);
- the decision 8 table remainder of R1-10;
- as a process note: documentation-engineer's Bash lines that contained a capital-S "Secret" (B10-DOCS RISKS).

**P13B-R11-05 LOW (before the commit). Owner: orchestrator.** The listing in `drafts/part-b-commit-plan.md` does not match its commands.
- `:32` leaves out `models-v4.md`. The command `prompts/models` stages it anyway.
- `:48` lists evidence up to follow-04 with "429 files". The command `scripts/test` also stages `p13b-b7-follow-05/` and `-06/`.
- The docs paths are still "listed at B10", but the docs pass is done. The paths are `README.md`, `docs/storage.md`, `docs/runtime-agents.md`, `docs/rest-api.md`, `docs/embeddings.md`, `docs/entity-resolution.md`.
- The message at `:125` says "rounds 1-9".
- Fix: update the listing; add the docs `git add` and the B8 `git add`; add checks that `models-v4.md` and both new `SHA256SUMS` are in the cached list.
- Cross-check: I compared the plan against `git status --short --untracked-files=all`. Once the docs and `tests/` adds are in, the commands stage every Part B path and nothing else. That includes:
  - every untracked spec under `modules/*/src`;
  - the firewall artifact;
  - `project/ClasspathFence.scala`, `docker/batch/`, `scripts/test/fail-before-terraform.sh`;
  - `deployment_env.tftest.hcl`, the reports, the 8 human records and the draft library records.

**P13B-R11-06 NIT. Owner: infra-engineer (optional).** Pointers to older models pages remain:
- the `run-batch-task.sh` constants comment (`models-v3.md`);
- `scripts/README.md` and `infra/terraform/README.md` (`models-v3.md`);
- `envs/course/main.tf` and `variables.tf` (`models-v2.md`).

The facts they cite are unchanged.

**P13B-R11-07 INFO.** The docs spot checks found no problem.
- Link targets exist: `[models4]`, `[p13b6r2]`, `[p13b7f6]`, `[p13b5r3]`, `split-manifest-v7.json`, `human-gate-er-split-v7.md`, `drafts/preparation.md`. `build.sbt:238` matches the README.
- The line numbers cited in replays (`ErCallTimeout:42`, adjudicator `:40`, job `:581`, BatchMain `:354`, log `:3011` and `:3014`) are right.
- No doc claims a live call. No doc gives a held-out metric (H1). README says plainly that it differs from `CLAUDE.md` (G1).
- The ER floor arithmetic in the script is right: ceil((495 + 120) / 60) = 11, and 11 × 60 − 120 = 540 ≥ 495. 480 is refused. A given `--max-seconds` is integer-checked before it is compared.

STATUS: DONE

OWNER: code-reviewer

WORK ORDER: P13B-B9 round 11. Read-only review of:
- B6-REPAIR-02 (R10-01, R10-04);
- B5-REPAIR-03 (`models-v4.md`, pins);
- B7-FOLLOW-05 and -06 (R10-02, R10-03, ER floor);
- B2-REPAIR-03 (R8-05);
- B10-DOCS and -02;
- the draft gate proposal and commit plan.

FILES CREATED: none

FILES MODIFIED: none

COMMANDS RUN (exit status):
- `git grep -n "RetryPolicy\|..."`: BLOCKED.
- `git show HEAD:.../AnthropicLanguageModel.scala | grep`: 128 (the file is not in HEAD).
- `git status --short -- modules/rag prompts modules/services modules/entity-resolution scripts infra docker docs README.md drafts`: 0.
- `grep ... BedrockLanguageModel.scala`: BLOCKED.
- `ls -la` of the services `batch` and `er` folders: 0.
- `grep ... BatchMain.scala`: BLOCKED.
- `ls -lT part-b/verification`: 0.
- `tail -30` of the sbt log: BLOCKED.
- `ls -lT prompts/models`: 0.
- `git diff --no-index --stat` of models-v3 against v4: BLOCKED (my error).
- `ls scripts/test/evidence`: 0.
- `ls -lT` of the script, README and evidence files: 0.
- `git diff -U2 -- scripts/run-batch-task.sh`: 0.
- `git diff -U0 -- infra/terraform/README.md scripts/README.md`: 0 (output persisted).
- The same diff of `infra/terraform/README.md` piped to grep: 0.
- `ls -lT docker/batch`: 0.
- `git diff -U0 -- README.md`: 0.
- `ls` of the drafts folder: 0.
- `git diff -U0 -- docs/entity-resolution.md | grep` (two calls): 0.
- `ls` of the cited evidence paths: 0.
- `git status --short -- project reports tests .gitignore part-b`: 0.
- `git status --short --untracked-files=all | grep -v ...` (three calls): 0.
- `ls -lTt` including the marker path: BLOCKED.
- The same command reissued without the marker path: 0.
- `git status --short --` the constitutional files, split record, verification folder and review-queue: 0, empty.
- `ls -lT` of the firewall folder: 0.
- `.claude/hooks/validate-agent-files.sh --all`: 0, VALIDATION PASSED (18 agents).
- `ls -lT` of the ER sources: 0.
- `git diff -U0` of 4 docs piped to grep: 0.
- The link-label grep with backslashes: BLOCKED. Reissued without them: 0.
- `git diff -U0 -- scripts/README.md | grep`: 0.
- `git diff -U0 -- infra scripts docs README.md | grep` for versions: 0.
- `git diff -U0 -- docs/storage.md docs/embeddings.md | grep`: 0.
- Read:
  - the R11 work order; the round 10 review; run-status;
  - the reports for B6-REPAIR-02, B5-REPAIR-03, B7-FOLLOW-06, B2-REPAIR-03, B10-DOCS and -02;
  - `ErCallTimeout`, `EntityResolutionJob`, `LanguageModelAdjudicator`, `BatchMain:1-698`, `Http.scala`, `ModelClients`, `AnthropicLanguageModel`, `BedrockLanguageModel:1-380`, `Adjudication.scala:280-449`, `ErBatchJobSpec:640-979`, `build.sbt:232-241`, `docker/batch/Dockerfile`;
  - `models-v4.md:1-30, 90-129`;
  - both fail-before logs; the B6-REPAIR-02 and B5-REPAIR-03 sbt logs (`:3000-3031`);
  - the gate proposal and the commit plan.

TEST RESULTS: I ran none. sbt and terraform are outside my allowlist, and the work order forbids them. From saved evidence:
- B6-REPAIR-02 `sbt check`: exit 0, 1484 s, done 13:28:11, services 213.
- B5-REPAIR-03 `sbt check`: exit 0, 1444 s, done 13:57:30 (totals above). It covers every Scala and build edit in this round.
- Fail-before:
  - `r10-01-fail-before.log`: `LLM_TIMEOUT` after 10.1 s.
  - `r10-01-r10-04-fail-before-2.log`: 5 of 12 tests failed (3 calls instead of 1; `none` instead of `invalid`).
- B2-REPAIR-03: exit 0, 12:24-12:47.
- B7-FOLLOW-05 and -06: script tests, mutants 32/32 and 42/42, and the orchestrator's `shasum -c` exit 0, all per the work order. I did not re-hash.

VALIDATION RESULTS:
- `validate-agent-files.sh --all`: PASSED.
- No change to `CLAUDE.md`, `docs/agents.md`, `.claude/**`, `.mcp.json`, the split record, the verification folder or `review-queue`. The firewall artifact is unchanged.
- Every edit is inside its owner's territory.
- The formula matches `RetryPolicy` and both clients' timeouts.

ASSUMPTIONS:
1. The JDK `HttpRequest.timeout` bounds the time to response headers, not the body. A stalled body is limited only by the derived per-call bound (documented by B6-REPAIR-02). Whether interrupting the request cancels it on the server side was not verified.
2. DNS lookup time is not covered by any client timeout. The 5 s margin is assumed to cover it.
3. The orchestrator's statement that no Scala test reads `run-batch-task.sh`, `scripts/README.md`, `infra/terraform/README.md` or `docs/*.md` was not re-verified.
4. I did not read the B7-FOLLOW-05 report in full. Its fixes were checked in the diff.

RISKS:
- Guard blocks, quoted exactly. None was worked around; I used Read or a plain allowlisted command instead.
  - "BLOCKED by .claude/hooks/guard-dangerous.sh What: compound, substituting, redirecting, or escaping command for code-reviewer Why: code-reviewer runs only read-only inspection; ; & backticks dollar-sign < > backslash and || can run or write other things." This happened twice: the `git grep` and the link-label grep with backslashes.
  - "BLOCKED by .claude/hooks/guard-dangerous.sh What: command not on the code-reviewer read-only allowlist: grep -n -i -e timeout ... BedrockLanguageModel.scala Why: code-reviewer may run only git status, git diff, git log, git show, ls, and validate-agent-files.sh --all." The same message came for the `BatchMain.scala` grep and `tail -30 .../p13b-b6-repair-02-sbt-check.txt`. These were my errors.
  - "BLOCKED by .claude/hooks/guard-dangerous.sh What: git option that writes files, runs external programs, or reads outside the repository: git diff --no-index --stat prompts/models/models-v3.md prompts/models/models-v4.md". This was my error; law 14 forbids `--no-index`.
  - "BLOCKED by .claude/hooks/guard-dangerous.sh What: writing the test marker .claude/.last-test-run directly Why: The marker is written only by verify-tests-ran.sh after a successful sbt check; forging it defeats the Stop hook." This was an `ls -lTt` that named the marker path. The guard read it as a write; nothing ran.
- I read no label file. No Bash command contained "secret", "credentials" or ".key".
- B8 is still editing, so the check of record is not final.

MANUAL ACTION REQUIRED: at the Part B gate, the human:
- decides R11-01 (fix it or accept it);
- reviews G2 once it is restated per R11-03;
- handles the G1-G12 items already in the draft.

BLOCKED-ON OWNER:
- orchestrator: R11-02, R11-03, R11-04, R11-05 (the drafts);
- service-engineer: R11-01, if the human chooses a fix; the R8-01 remainder (optional);
- infra-engineer: R11-06 (optional);
- entity-resolution-engineer: the manifest field `timeoutMillis` (optional);
- carried: test-engineer B8 (R1-02, R4-02, R5-02, R5-11, R9-06); factory-engineer for G1 after the human decides; UNASSIGNED R9-05.

BLOCKED-ON EVIDENCE: none for this verdict. Still to come: the B10 check of record and package on the final tree after B8, and the B8 report with its review.

NEXT GATE: the orchestrator fixes the drafts (R11-02 to R11-05). Then B8 finishes and gets its short review, followed by the B10 check of record and package and the Part B human gate.
