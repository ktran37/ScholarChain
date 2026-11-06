# code-reviewer final review (combined tree, after the Codex session's edits)

Assembled by the orchestrator from the reviewer's final message. CONDENSED. Read-only review, no sbt run by the reviewer; it read the orchestrator's `sbt check` log. HEAD was 9e72684.

## Verdicts

(a) Code quality: **APPROVE WITH CONDITIONS**. No blocking code defect found in what was read.
(b) Phase 4 gate acceptance: **REJECT in the current state**, because the dependency approval is UNRESOLVED. It converts to APPROVE WITH CONDITIONS only when the human completes C1 or C2 below.

## Blocking finding 1: unapproved library (CONFIRMED by `git diff`, `ls`)

`hadoop-mapreduce-client-common` is declared (`project/Dependencies.scala`, new val `hadoopMapReduceClientCommon`, `Versions.hadoop`, `Provided`) and wired into the `hadoop` module in `build.sbt`, citing `docs/agent-runs/phase-04/human-gate-library-hadoop-hadoop-mapreduce-client-common.md`. That record does not exist; only a non-authoritative DRAFT is in `docs/agent-runs/phase-04/drafts/`. The edit was made by a Codex session that is not bound by this repo's hooks, before any record. The "real MapReduce" gate item now rests on a library added out of order. No test or guard ties a coordinate to a record (prose-only rule, `docs/agents.md`).

- C1: the human reviews and personally writes and signs the record at that exact path; the draft's "Not verified" list (licence, transitive dependencies and their vulnerabilities, EMR 7.5.0's Hadoop 3.4.0 vs the 3.4.1 build, `Provided` scope) stays open until the human checks it. Then `code-reviewer` checks `org.apache.hadoop:hadoop-mapreduce-client-common:3.4.1`, Provided, `modules/hadoop` against it.
- C2: revert the coordinate in `project/Dependencies.scala` and `build.sbt`, and the matching `VersionLedgerSpec` additions; `LocalJobRunnerSpec` then fails (it asserts the runner is present rather than skipping) and the gate item returns to NOT MET.
- Only one library-related change exists (CONFIRMED): no other coordinate, plugin or version; `project/Versions.scala` and `project/plugins.sbt` are not in the diff. `VersionLedgerSpec` (+60 lines, read by the reviewer, not run by it; the orchestrator's log shows 83/83) covers the new `adversarial` project, the edge map, the aggregate and the coordinate's scope; no check was weakened by reading (negative tests for floating version, literal in Dependencies.scala, second JSON library untouched).

## Other findings

2. HIGH, not blocking by itself: the `adversarial` sbt project is a module-graph change that CLAUDE.md does not list (`adversarial -> core, hadoop`, test-to-test edge to hadoop's test helpers, ninth aggregate member, `Test / javaOptions += -Xmx3g`, `parallelExecution := false`). No reverse dependency. CLAUDE.md says a graph change is a build-engineer change needing human review: flagged for the human, who may also want `factory-engineer` to record it.
3. MEDIUM: `orchestrator-summary.md` and `INDEX.md` were stale (local runner absent, F8 open, adversarial outside `sbt check`, old test totals). Refreshed by the orchestrator after this review.
4. MEDIUM: the staging list omitted `build.sbt`, `project/Dependencies.scala`, `project/src/test/scala/VersionLedgerSpec.scala` and `PairPositionSpec.scala`. Corrected in the summary.
5. LOW: `LocalJobRunnerSpec` tests 1 and 3 do not assert non-empty output (a vacuous pass is unlikely given counter equality and the sample counters, but not excluded); test 2 checks pair positions only against the pipeline's own author-papers output (consistency, not correctness against source order).
6. LOW: `DefectsSpec.scala:68-77` BOM test title is stale (says JSON_MALFORMED; the README says the BOM is now stripped) and accepts either outcome. F8 positions are one-based while `AuthorMention.ordinal` and `AuthorshipRecord.authorOrdinal` are zero-based: a downstream join without conversion is off by one (documented; reviewer would keep one-based but add a shared helper / cross-field test in core and tell Phase 5/6). `Doi` trim and NBSP stay open (domain-engineer decision).
7. PROCESS: `docs/agent-runs/phase-03/human-gate.md` is modified (pre-existing, human-owned): do not stage unless intended.

## F8 (CoauthorPairCandidate v2): correct

Validator range `[1, teamSize]` and `A != B`; `canonical` assigns positions to the canonically ordered ids; schema `coauthor-pair-candidate-v2` (v1 provenance gives UNSUPPORTED_SCHEMA_VERSION); position comes from the SELECTED work's `ordinal + 1` (`TeamLogic.scala:208`, pairs built at 289-299). "Every consumer updated" rests on compilation (PLAUSIBLE).

## Local job runner honesty

`LocalJobRunnerSpec` sets `mapreduce.framework.name=local`, `fs.defaultFS=file:///`, uses the production entry points (`DblpExtractJob.run`, `PipelineDriver.run(..., HadoopExecutor)`, `SourceNormalizeJob.run`), asserts `executor == "hadoop-job-runner"`, compares with the harness, and runs the pipeline twice with reducers 3 vs 2 and splits 20000 vs 7000 (variable parts excluded: run id and root path). The runner-available guard is an `assert`, so absence fails rather than skips. That `HadoopExecutor` calls `Job.waitForCompletion` is PLAUSIBLE (not read). This demonstrates the local runner, not a distributed one.

## Scripts

`scripts/emr/test-timeout-cleanup.sh` stubs `aws` as a shell function inside a temp dir; no network or credentials; NOT FOUND any path that could touch cloud resources (caveat: a future `command aws` call would bypass the stub). `run-bounded-pipeline.sh`: dry-run default (`exit 0` before any AWS call), fail-closed prefix check, anchored git-tracked approval record, cost ceiling, timeout branch no longer claims termination unless the waiter succeeds; runtime bound still client-side only. Round-2 findings 3, 4, 5 FIXED; 6 and 8 OPEN as documented; 7 PARTLY (invalid UTF-8 still counted under XML_MALFORMED, disclosed).

## Conditions for Phase 4 acceptance

1. C1 or C2 on the dependency (human only).
2. The human reviews and accepts the `adversarial` project and its graph entry.
3. Evidence documents refreshed (done) and the staging list corrected (done).
4. The human decides whether to accept the Bash edits by Claude subagents and the out-of-matrix edits by the Codex session as recorded deviations.

## Reviewer's own process note

One `grep` call was blocked by the guard ("compound, substituting, redirecting, or escaping command for code-reviewer"); the reviewer did not retry and used the Read tool.
