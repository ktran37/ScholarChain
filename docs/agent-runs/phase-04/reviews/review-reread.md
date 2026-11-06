# code-reviewer re-review of the follow-up edits

CONDENSED by the orchestrator from the reviewer's final message, 2026-11-06. Read-only; no sbt run by the reviewer; it read `verification/final3-orchestrator-sbt-check.txt`. Several grep/tail calls were blocked by its allowlist and not worked around.

## Verdicts
(a) Code quality: **APPROVE**. (b) Gate acceptance: **REJECT**, unchanged: the human-written approval record does not exist (CONFIRMED by `ls`).

## Confirmed
- `TeamLogic.scala` (198-329): position computed inside the `ids` for-comprehension via `AuthorPosition.fromOrdinal`; a `Left` goes through `collectFirst` to the existing `fail` path (SCHEMA_FAILURE counter plus reject), no throw or `.get`; positions come from the selected work's authors in order; output identical for every reachable input.
- `LocalJobRunnerSpec`, `PipelineSpec` use `fold(fail ...)`; `TeamLogicSpec` uses `.toOption.get` (acceptable test style).
- `AuthorPosition` scaladoc matches the code (negative and `Int.MaxValue` rejected, `INVALID_VALUE`, path "ordinal"); `AuthorPositionSpec` covers `Int.MaxValue`.
- Draft is unsigned and says it is not a record; no `human-gate-library-hadoop-hadoop-mapreduce-client-common.md` exists.
- `ratification.md` in phase-04 is empty (0 bytes), not a library record.

## Findings
- MEDIUM: `ratification.md` exists (empty) while INDEX/summary said none exists. Corrected.
- MEDIUM: stale summary 0a item 1 and F3/F4 "open" lines, INDEX F3/F4 line. Corrected.
- LOW: draft wording ("0 findings", "existing exposure, not created by this approval", "ships in the job jar") overstated; reworded. Open LOW: README says "never the raw values" vs scaladoc "should"; `AuthorPositionSpec` does not assert the path; `TeamLogicSpec` `.toOption.get`.
- Reviewer could not run a repo-wide `ordinal + 1` search; the orchestrator's grep (only hit: inside `fromOrdinal`) closes that.
- The reviewer did not re-fetch the EMR or OSV facts; the EMR facts were re-read from AWS documentation by the orchestrator (see the proposal).
- Recorded deviations unchanged (dependency before record; Bash python edit by domain-engineer; adversarial module-graph change; earlier out-of-matrix edits): the human decides.
