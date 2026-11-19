## Verdict: APPROVE WITH CONDITIONS

None of the three changes has to be redone. All the requested items are implemented, and all but two pass the end-to-end checks.
- **Gate evidence for all three pieces:** the 09:02 `sbt check` log (`part-b/verification/p13b-b6-repair-01-sbt-check.txt`) covers the B6-REPAIR-01 and B2-REPAIR-02 files.
  - Its first step completed at 08:38:22. Module totals are 977/69/101/299/194/393/786 (1 skipped)/321/1284, all Failed 0. `httpClientFence: passed` (line 231), VersionLedgerSpec 127/127, `[success] ... 9:02:19 AM`, "Recorded passing gate", `[exited with code 0]`.
  - Every file I checked was last changed before 08:38:22:
    - B2: `build.sbt` 07:10:24, `docker/services/Dockerfile` 07:09:23, `project/ClasspathFence.scala` and `VersionLedgerSpec.scala` 07:13:04.
    - B6-REPAIR-01: the last services edit was `DeployedComposition.scala` at 08:36:37.
    - Infra and scripts: the last edit was 07:23:07. `observability/main.tf` (07:16:49) was in place before the gate, so the realigned `DashboardEventsSpec` ran against it.
  - No rag, storage, storage-api or core main file changed after 05:42.
- **B7-FOLLOW-02 evidence:** it was produced at 07:23-07:33, after the last infra and script edit. I read both mutant summaries: 30/30 and 27/27 killed.

**Conditions:**
- **Before any live batch run:** P13B-R8-01.
- **Before the Phase 14 smoke test:** P13B-R8-02.
- **Human, at the Part B gate:** R5-01 together with R7-01, R6-01 (`max_workers = 1`), the worker command bounds, and R7-06.
- **Gate evidence lapses:** any source edit after 08:38 (for example by the entity-resolution-engineer run now in progress) needs a fresh `sbt check`.

## Listed findings

| Finding | Status | Evidence |
|---|---|---|
| DashboardEventsSpec realignment | CLOSED | `DashboardEventsSpec.scala:83-125`: finds the `event = 'vector_call'` query, requires `local.vector_lg`, the exact field set `event, resultCount, latencyMs, index, operation, outcome`, the exact 8-key `vector_call` line, and that `event like /vector/` is gone. `Events.scala:61-72` no longer writes `status`. |
| R7-01 job deadline | CLOSED (human accepts at the gate) | `DeployedComposition.scala:232-245,266-276`: `min(600000, max(4 x sync, 3 x requestTimeoutMs))`. The jobTtl rule still applies (`ServiceSettings.scala:193`, tested `DeployedCompositionSpec:325-326`). Local mode is unchanged (`ServiceSettings.scala:288`, tested `:328-329`). Arithmetic is tested at `:302-330`; the behavioural test (1.3 s calls, 9 s deadline, SUCCEEDED) is at `:332-355`. The per-call bound is corrected (`:256-264`). |
| R7-02 replay after hand-off | CLOSED for service-engineer and infra-engineer; OPEN for documentation-engineer (202 contract text) | `DeployedCompositionSpec:357-404`: 202, then 409 `REQUEST_IN_PROGRESS` while QUEUED or RUNNING, then 200 with `idempotency-replayed: true` and a body equal to `/result`, one job item, no new workflow. Smoke-test side: see R8-02. |
| R7-03 batch providers | CLOSED | `BatchMain.scala:512-517` (checked before the refusal and before any client), `:666-667`, `:779-780`, `:894-895`; `DeployedComposition.scala:86-104`. Tests: `BatchMainSpec:361-427`. |
| R7-04 provenance on every outcome | CLOSED inside BatchMain; residual in R8-01 | `BatchMain.scala:483-528,545-621`: `GatedLog` (`:288-300`) and `BatchProgress` (`:142-281`). Tests `BatchMainSpec:455-590` cover timeout with counters, a thread that ignores interrupts (bounded wait, summary last), INTERNAL via LinkageError, and CONFIG/REFUSED/DEPENDENCY. |
| R7-05 exact fail-before | CLOSED | Archived log `part-b/verification/p13b-b6-repair-01-r7-05-fail-before.log` (exit 1, `rag-query-audit-v1` at `DeployedCompositionSpec.scala:206`). The forwarding member is restored (`git diff` of `Resilience.scala` shows `override val clientDescriptor`; file time 08:23:05, before the gate). |
| R7-06 secret rotation | OPEN | The human's item; not in these orders. |
| R7-07 adjudicator config | CLOSED | `LanguageModelAdjudicator.scala:33-38` (`private[er]`), `:75-79`; `RuleVersion` is `/2`. |
| R7-08 (a) refresher thread | CLOSED | `ServiceComposition.scala` try/catch: `auth.close()` and `runner.shutdown()`. Test `DeployedCompositionSpec:444-481`. |
| R7-08 (b) loopback | CLOSED | `DeployedComposition.scala:57-81`; test `:406-442`. |
| R7-08 (c) error precedence | CLOSED | `Main.scala` `Startup.compose`; test `:483-...`. |
| B2 Main-Class pin | CLOSED | Both settings are in `build.sbt` (services block) and pinned by VersionLedgerSpec (text checks plus 7 negative mutations). The Dockerfile comment is fixed. The manifest line `Main-Class: org.scholarchain.services.Main` comes from build-engineer's `unzip -p` output in its report; I could not open the jar myself (`unzip` is outside my allowlist). |
| R3-03 build-file scan scope | CLOSED | `buildSourceFilesUnder` and `extraSbtProblems`; synthetic-repo negatives cover root, subproject, `project/project` and `.java` files in any letter case. |
| R3-09 HTTP client fence | CLOSED | Fence by jar `META-INF/services`; fails closed. Residual as stated by build-engineer: it reads `managedClasspath` only. |
| R3-04 (c) worker crash-loop | CLOSED | `envs/course/main.tf:276-285`. |
| R5-07 remainder (vector widget sources) | CLOSED | `observability/main.tf` `vector_lg`; groups are services, loader and worker (`envs/course/main.tf`, observability block). |
| R6-01 `max_workers = 1` | CLOSED for infra-engineer; the human confirms | `variables.tf` default is 1 and the `course.tfvars` override is removed; README row at `infra/terraform/README.md:90`. |
| R6-02 stale v1 and Voyage-cost text | CLOSED | The diff shows v2 and `models-v2.md`. I could not re-run the tree-wide grep (`git grep` and `grep` are outside my allowlist). |
| R2-03 fresh check of the combined tree | CLOSED as of this review | The 09:02 gate; see the timestamps above. |
| R6-03 (rag part) | OPEN | rag-engineer; not in scope. |

## End-to-end agreement

1. **BatchMain arguments vs `check_family_args`:** they match. Names, ranges, required flags and the identifier pattern agree for loader and entity-resolution (`BatchMain.scala:646-656,876-881` vs `run-batch-task.sh` spec strings). The script is stricter on integer form (fine), allows at most 63 arguments (= `MaxArgs`), and refuses the one-off embedding task. Gap: R8-01.
2. **Worker command vs BatchMain `embedding` arguments:** they match. 500 is in 1..100000, 2000 in 1..1000000, 20 in 0..20, 300 in 30..43200 and equal to the queue's value (module precondition), 3600 in 1..86400; 10 arguments. The comment's exit-code claim is wrong: R8-03.
3. **Vector widget fields vs `vector_call` lines:** exact match, pinned by the spec. The three log groups are the only `vector_call` writers.
4. **Smoke-test 202 handling vs the services hand-off and replay:** the 202 body, `Location` and jobId checks match `Views.scala:23-36`. The job states and `/result` match too. The replay after SUCCEEDED (200) is what `DeployedCompositionSpec:357-404` pins. Gap: the default poll bound, R8-02.
5. **Deadlines:**
   - At the Terraform values (sync 15000 ms; `SCHOLARCHAIN_MODELS_REQUEST_TIMEOUT_MS=120000` in `runtime` `task_model_limits`) the deployed job deadline is 360 s. A single call gets at most 125 s, and two full 120 s calls plus one of up to 119.8 s fit.
   - The synchronous hand-off happens at 15 s, plus at most 10 s of `httpQueueWaitMs`, so about 25 s: under CloudFront's 30 s and the ALB's 60 s.
   - jobTtl is 24 h, well above 360 s + 60 s.
   - Whether 16000 output tokens fit in 120 s is still unmeasured; that stays the R5-01 gate decision.
6. **Plan-change list:** the B7-FOLLOW-02 delta matches the code: task definition replaced (`command`), service updated, `max_capacity = var.max_workers` 2 -> 1, backlog `scaling_adjustment = var.max_workers` 2 -> 1, dashboard updated. See R8-07 for what the gate's plan review must also include.

## New findings, most severe first

**P13B-R8-01 LOW (CLAUDE.md rule 3; before any live batch run). Owner: infra-engineer; optionally service-engineer.**
- **Where:**
  - `scripts/run-batch-task.sh:166,171-172`: `maxSeconds` is `--max-minutes x 60` (default 30 min), and the state machine calls StopTask at that deadline, counted from RunTask (`batch-runner/main.tf` HEAD `:243-250`).
  - `BatchMain.scala:560` and `:629-630`: `--max-seconds` defaults to 3600 s.
  - `check_family_args` accepts any `--max-seconds` from 1 to 86400.
  - BatchMain has no shutdown hook, and `docker/batch/Dockerfile:25` `exec java` gives SIGTERM straight to the JVM.
- **Problem:** a loader or ER task run with the defaults is killed by StopTask at 30 min, before BatchMain's own 60-min TIMEOUT. No `batch_run` summary is written, so the R7-04 provenance and counters are lost exactly when a long run is cut. The same happens when ECS stops the worker service (deployment or scale-in).
- **Fix:** in the script, refuse a `--max-seconds` above `MAX_SECONDS` minus a margin (container start, `StopWaitMs` 10 s, client close; for example 120 s), or add it when it is absent. Optionally, service-engineer adds a SIGTERM shutdown hook that writes the summary within the ECS stop timeout.

**P13B-R8-02 LOW (before the Phase 14 smoke test). Owner: infra-engineer.**
- **Where:** `scripts/smoke-test.sh:49-52` and `:117` (`JOB_MAX_SECONDS=120`, justified by "min(600 s, 4 x 15000) = 60 s"), and `scripts/README.md:124` (same text).
- **Problem:** after R7-01 the deployed job deadline is 360 s. A handed-off query that legitimately runs 120-360 s makes the smoke test die with "still RUNNING". The stated rationale is now false.
- **Fix:** default `--job-max-seconds` to at least the job deadline plus a margin (for example 420), and correct both texts. Adjust the S8 and S14 fixtures if needed.

**P13B-R8-03 NIT. Owner: infra-engineer.**
- **Where:** `infra/terraform/envs/course/main.tf:257-259`, and the B7-FOLLOW-02 report, Assumption 2.
- **Problem:** both say BatchMain exits 0 at each per-run bound. At `--max-seconds 3600` it exits 7 (TIMEOUT, `BatchMain.scala:595-601`). ECS restarts the task either way.
- **Fix:** correct the text.

**P13B-R8-04 NIT. Owner: infra-engineer.**
- **Where:** `infra/terraform/modules/observability/main.tf:69-70`.
- **Problem:** the comment still lists `status` among the `vector_call` fields. service-engineer also flagged this.
- **Fix:** remove `status` from the comment.

**P13B-R8-05 NIT. Owner: build-engineer.**
- **Where:** `docker/batch/Dockerfile:12`.
- **Problem:** "Until BatchMain exists in the services jar the image is not runnable." is stale; BatchMain exists now.
- **Fix:** update the comment.

**P13B-R8-06 NIT. Owner: service-engineer (the human may accept as is).**
- **Where:** `Events.scala:50-51,61-72`.
- **Problem:** `status` was removed from the logged record but the schema stays `vector-call-log-v1`. Removing a field is a breaking change to that record; it is harmless only because no reader exists.
- **Fix:** bump to `vector-call-log-v2`, or record the decision at the gate.

**P13B-R8-07 INFO (gate presentation). Owner: infra-engineer (README); the orchestrator for the gate pack.**
- **Problem 1:** the "Model output budget" gate row (`infra/terraform/README.md:93`) does not mention the derived 360 s job deadline, so R5-01 and R7-01 are not shown together.
- **Problem 2:** the B7-FOLLOW-02 plan-change list says "no IAM change" only for its own delta. The working tree vs HEAD also carries earlier Part B IAM changes, for example the worker's `ReadEmbeddingSecret` built from `model_env` and `batch_repository_arn` passed to identity. The human's plan review needs the cumulative list.
- **Problem 3:** jobs now run up to 6x longer, so a services deployment (`shutdownDrainMs` 10 s) can cut more running jobs.

## Report contract

STATUS: DONE

OWNER: code-reviewer

WORK ORDER: P13B-B9 round 8. Read-only re-review of the uncommitted P13B-B6-REPAIR-01 (R7-01..R7-08, DashboardEventsSpec), P13B-B2-REPAIR-02 (Main-Class, R3-03, R3-09) and P13B-B7-FOLLOW-02 (batch arguments, worker command, `max_workers`, vector widget, smoke-test 202, R6-02), plus whether the three agree end to end.

FILES CREATED: none

FILES MODIFIED: none

COMMANDS RUN (exit status):
- `ls -la` of agent-reports, part-b/verification, phase-13b, work-orders and part-b, and reviews: 0
- `git -C /Users/ktran/Downloads/cs441/ScholarChain status --short`: BLOCKED
- `git status --short`: 0
- `head -40 <sbt-check log>`: BLOCKED; read with Read instead
- `ls -lT` of the build, project, Dockerfile, observability and marker paths: BLOCKED (marker rule); rerun without the marker: 0
- `ls -lTR modules/services/src`: 0
- `git diff` of ServiceSettings.scala, envs/course/main.tf, batch-runner/main.tf, embedding-worker/main.tf, build.sbt, observability/main.tf, smoke-test.sh, run-batch-task.sh, ServiceComposition.scala, Main.scala, Resilience.scala, and envs/course variables.tf with course.tfvars: 0
- `git show HEAD:batch-runner/main.tf | grep ...`: 0
- `grep -n ... run-batch-task.sh`: BLOCKED; read with Read instead
- `git diff -- VersionLedgerSpec.scala | grep` with a backslash in the pattern: BLOCKED; rerun without the backslash: 0
- `git diff -- VersionLedgerSpec.scala | head -1280 | tail -185`: 0
- `grep` of the sbt log with backslashes: BLOCKED; read with Read instead
- `ls -la docker/batch`, `ls -lT` of the services target log, `ls -lT` of the scripts, infra and evidence files, `ls -la` of the evidence directory, `ls -lT` of the infra test folders, `ls -lTt` of the rag, storage, storage-api and core main folders: 0
- `git show HEAD:embedding-worker/main.tf | grep ...`: 0
- `git diff -- runtime/main.tf | grep ...`: 0
- `git diff -- scripts/README.md | grep ...`, `git diff -U0 -- scripts/README.md | grep ...`, `git diff -- infra/terraform/README.md | grep ...`, `git diff -U0 -- infra/terraform/README.md | grep ... | cut -c1-160`: 0
- `.claude/hooks/validate-agent-files.sh --all`: 0
- `git status --short -- CLAUDE.md docs/agents.md .claude .mcp.json`: 0, no output
- Read: the work orders, the three reports, the round 7 review, the sbt log (`:1-30`, `:200-260`, `:2900-2982`), the R7-05 log, DeployedComposition, BatchMain, Events, LanguageModelAdjudicator, ServiceSettings (`:108-321`), Views (`:1-60`), DashboardEventsSpec, DeployedCompositionSpec (`:180-509`), BatchMainSpec (`:330-610`), both Dockerfiles, smoke-test.sh (`:48-53`, `:115-118`), run-batch-task.sh (`:155-269`), observability main.tf (`:66-77`), envs/course main.tf (`:254-285`), both mutant summaries

TEST RESULTS: not run; sbt and terraform are outside my allowlist and the work order forbids them. From saved evidence:
- the 09:02 `sbt check` log: exit 0, totals as above, services 194/194, VersionLedgerSpec 127/127, httpClientFence passed;
- the R7-05 log: exit 1 as intended;
- B7-FOLLOW-02 mutants: 30/30 and 27/27 killed.

VALIDATION RESULTS:
- `validate-agent-files.sh --all`: VALIDATION PASSED (18 agents).
- No constitutional file changed.
- Edits are inside each owner's territory: services in `modules/services/**`; build-engineer in `build.sbt`, `project/*` (not `Versions.scala`) and `docker/**`; infra-engineer in `infra/terraform/**` and `scripts/**`.
- Timestamps support gate coverage for all three pieces.

ASSUMPTIONS:
1. The 09:02 gate's sbt process started at or shortly before 08:38:22, its first `[success]` line.
2. The B7-FOLLOW-02 evidence hashes were checked by the orchestrator (`shasum -c` exit 0, per the work order); I did not re-hash.
3. The Main-Class manifest line is as quoted in build-engineer's report.
4. The ECS stop and StopTask signal behaviour in R8-01 is from code reading and the AWS model; it was not observed live.

RISKS:
- Guard blocks, quoted verbatim. I did not rephrase any of them to get around the block; I used Read or a plain variant instead.
  - "BLOCKED by .claude/hooks/guard-dangerous.sh What: command not on the code-reviewer read-only allowlist: git -C /Users/ktran/Downloads/cs441/ScholarChain status --short" (the same message for `head -40 ...` and `grep -n -e "max-seconds" ...`)
  - "BLOCKED by .claude/hooks/guard-dangerous.sh What: writing the test marker .claude/.last-test-run directly Why: The marker is written only by verify-tests-ran.sh after a successful sbt check; forging it defeats the Stop hook." This hit an `ls -lT` that named the marker path. The marker's time could not be listed; the gate log's "Recorded passing gate" line stands instead.
  - "BLOCKED by .claude/hooks/guard-dangerous.sh What: compound, substituting, redirecting, or escaping command for code-reviewer" (two greps containing a backslash)
- No Bash command I ran contained "secret", "credentials" or ".key".
- Residual risks:
  - lost batch summaries when ECS stops a task (R8-01);
  - smoke-test false failures (R8-02);
  - the R5-01 token budget against 120 s is unmeasured.

MANUAL ACTION REQUIRED: at the Part B gate, the human:
- decides R5-01 together with R7-01 (the 360 s deployed job deadline);
- confirms or reverts R6-01 (`max_workers = 1`) and accepts the worker command bounds;
- decides R7-06 (rotation procedure);
- optionally accepts R8-06;
- reviews the cumulative plan-change list (R8-07).

BLOCKED-ON OWNER:
- infra-engineer: R8-01 (script `--max-seconds` bound), R8-02 (smoke `--job-max-seconds` default and text), R8-03, R8-04, R8-07 (README row).
- service-engineer: optional SIGTERM summary hook (R8-01); R8-06.
- build-engineer: R8-05.
- documentation-engineer: R7-02 (the 202 contract text).
- rag-engineer: R6-03 (workflow fallback).
- entity-resolution-engineer: the firewall API (still blocks the ER family; it exits 6 by design).

BLOCKED-ON EVIDENCE: none for this verdict. A fresh `sbt check` is needed if any source changes after 08:38 (for example the entity-resolution-engineer run now in progress).

NEXT GATE: the orchestrator routes R8-01 and R8-02 (and the NITs). Then a short code-reviewer re-check of those script changes, B8 (test-engineer), and the final `sbt check` of record. After that, the Part B human gate: R5-01 with R7-01, R6-01, the hand-off contract, R7-06, the cumulative plan and cost review, and the vulnerability sign-off.
