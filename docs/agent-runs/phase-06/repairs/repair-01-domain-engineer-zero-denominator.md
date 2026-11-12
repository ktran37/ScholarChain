# Repair R1: zero-denominator resolution-rate disclosure (finding F3, contract side)

| Field | Value |
|---|---|
| Defect | P6-WO-07 finding F3 (case 9d): the core `SparkRunManifest` validator required `denominator >= 1` for both resolution tasks, so a resolver run with zero decisions for a task could never produce a valid run manifest |
| Source | `../agent-reports/p6-wo-07-test-engineer-report.md` |
| Owner | domain-engineer (contract side); spark-engineer (Spark side, repair R2) |
| Fix | `ResolutionRate.noDecisions: Boolean = false` (defaulted trailing field; `spark-run-manifest-v1` kept). A no-decisions row has `denominator = 0`, counts 0, placeholder rates 0.0 and `noDecisions = true`. Both tasks are still required |
| Commit | none (no commits in Phase 6 until the human gate) |
| Validation | `../verification/r1-domain-engineer-sbt-check-expected-4-failures.log`: core 769/769; `sbt check` EXIT 1 with exactly 4 failures, all in `SparkEndToEndAdversarialSpec` (cases 9a, 9d, 12 and 13b), checked by the orchestrator with `grep "==> X"` |
| Re-review | pending; part of the P6-WO-09 review round |

Agent report, verbatim:

---

STATUS: DONE
OWNER: domain-engineer
WORK ORDER: Repair R1 (Phase 6, finding F3 contract side, case 9d). In modules/core only and additively, let `SparkRunManifest` disclose a resolution task with zero decisions (denominator 0), while still requiring both tasks and rejecting negative counts and numerators above the denominator. Add round-trip and negative tests, then run sbt check.

Summary: the contract side of F3 is fixed. A task with zero decisions can now be disclosed with denominator 0 and an explicit `noDecisions` marker, and both tasks are still required. Core tests pass (769/769). `sbt check` exits 1 only on the 4 expected adversarial cases (9a, 9d, 12, 13b). 9d will pass once spark-engineer emits the zero-denominator row. Recommended next step: route the F3 Spark side to spark-engineer with the semantics below.

DECISION: keep the `Double` rate fields and add an explicit marker; do not change the rates to `Option[Double]`. modules/spark builds `ResolutionRate` positionally with `Double` rates (`RunOutputs.scala` around lines 476, 498, 521). Changing the field types would break the Spark compile, which I may not edit, and `sbt check` would then show compile failures as well as the 4 expected ones.

EXACT FIELD SEMANTICS FOR spark-engineer: `ResolutionRate` in modules/core/src/main/scala/org/scholarchain/core/SparkManifestModel.scala.
- New trailing field: `noDecisions: Boolean = false`. Existing 8-argument calls still compile, and JSON without the key reads as `false`. `spark-run-manifest-v1` is kept.
- Decisions shape (as before): `denominator >= 1`, `noDecisions = false`, counts >= 0, `unresolvedCount + conflictCount <= denominator`, and each rate equal to count/denominator (within 1e-9) and within [0,1].
- No-decisions shape (new): `denominator = 0`, `noDecisions = true`, `unresolvedCount = conflictCount = 0`, and `unresolvedRate = conflictRate = 0.0` exactly.
  - These rates are PLACEHOLDERS, not measured values, because 0/0 is undefined. A reader checks `noDecisions` before quoting a rate, and a report says "no decisions", never "0%".
- `noDecisions` must be true exactly when `denominator == 0`; otherwise `INCONSISTENT_RECORD` at `…noDecisions`.
- Still enforced:
  - both `RESEARCHER_IDENTITY` and `WORK` listed (`INCONSISTENT_RECORD` at `disclosures.resolutionRates` if one is missing);
  - `(task, scope)` distinct;
  - a negative denominator or count gives `INVALID_VALUE`;
  - non-zero counts with denominator 0 give `INCONSISTENT_RECORD` at `…denominator`;
  - a non-zero rate with denominator 0 gives `INCONSISTENT_RECORD` at `…unresolvedRate` or `…conflictRate`.
- What Spark should emit for a task with `counters.<task>.input = 0` (instead of skipping it):
  `ResolutionRate(task, scope, 0L, 0L, 0L, 0.0, 0.0, s"$ref counters.$task", noDecisions = true)`
  An empty resolver run, with both tasks at 0, also validates (tested).
- Suggestion for the Spark side of F3: run `SparkRunManifest.validator.validate` (or `Contracts.write`) on the manifest BEFORE writing any output, so a bad disclosure cannot leave a run directory without `_SUCCESS`.

FILES CREATED: none

FILES MODIFIED:
- modules/core/src/main/scala/org/scholarchain/core/SparkManifestModel.scala: `ResolutionRate.noDecisions`, the validator rules, and scaladoc on `ResolutionRate` and `RunDisclosures`
- modules/core/src/test/scala/org/scholarchain/core/AnalyticsContractsSpec.scala: 4 new tests, and one existing test updated (see below)

COMMANDS RUN:
- `grep` and `sed` reads of the test-engineer report and modules/spark `RunOutputs.scala` (read only): exit 0
- `sbt -batch core/scalafmt core/Test/scalafmt "core/testOnly org.scholarchain.core.AnalyticsContractsSpec"`: exit 0, 69/69 passed
- `sbt -batch check` (log: agent scratchpad `sbt-check-r1.log`, sha256 f45ececdbb60bed0da47e6a2b740516d16f3ad676c2b24ab7d59de8142f3dbac; copied to `../verification/r1-domain-engineer-sbt-check-expected-4-failures.log`): EXIT=1, as expected

TEST RESULTS: `sbt -batch check`, START 2026-11-11T07:23:03Z, END 2026-11-11T07:31:23Z, tree = HEAD 3321533f1be6d77ea619df1e6882357c5c7ab836 plus the uncommitted Phase 6 working tree. EXIT=1. Real lines:
```
[info] Passed: Total 769, Failed 0, Errors 0, Passed 769          <- core
[info] Passed: Total 40, Failed 0, Errors 0, Passed 40
[info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
[error] Failed: Total 903, Failed 4, Errors 0, Passed 899         <- adversarial
[error] Failed tests:
[error] 	org.scholarchain.adversarial.spark.SparkEndToEndAdversarialSpec
[error] (adversarial / Test / test) sbt.TestsFailedException: Tests unsuccessful
EXIT=1
```
- Exactly 4 `==> X` lines in the log: P6-07 case 9a, case 9d, case 12 and case 13b, all in `SparkEndToEndAdversarialSpec`.
- No compile or scalafmt errors. modules/spark compiled and its 40 tests passed.
- Core is 769, up from 765 (4 new tests).
- Because the alias stops at the first failing project, the meta-build `VersionLedgerSpec` did not run in this gate.
- 9d still fails until spark-engineer emits the zero-denominator row; the core contract no longer blocks it.

VALIDATION RESULTS:
- New tests:
  - round trip of a manifest with a WORK no-decisions row, byte-identical on rewrite, with `"noDecisions":true` on the wire;
  - both tasks at zero validates;
  - denominator 0 is rejected with a non-zero unresolved or conflict count, a non-zero rate, or the marker missing;
  - the marker is rejected on a row that has decisions;
  - negative count or denominator gives `INVALID_VALUE`;
  - a missing task is still rejected, also when the only listed row is a no-decisions row;
  - old JSON without `noDecisions` reads unchanged, and old-shape JSON with denominator 0 and no marker is still rejected.
- Updated test: the existing case "denominator 0 gives INVALID_VALUE" now expects `INCONSISTENT_RECORD` at `…denominator` (denominator 0 with counts 123 and 5 is not a no-decisions row). I added a "denominator -1 gives INVALID_VALUE" case. This is the intended behavior change.

ASSUMPTIONS:
1. Keeping `spark-run-manifest-v1` is acceptable: the change is a defaulted trailing field, old JSON still reads with unchanged meaning, and no stored manifest exists.
2. A 0.0 placeholder with an explicit marker is acceptable instead of `None` rates. `None` would need an `Option[Double]` type change that breaks the current Spark source.

RISKS:
- No hook or permission block.
- Contract change (additive):
  - modules/spark must emit the no-decisions row (F3 Spark side) and needs no code change to keep compiling;
  - modules/storage and storage-api (Phase 7) and documentation (docs/graph-analytics.md) must not show the placeholder rates as 0% when `noDecisions` is true.
- Residual: a consumer that ignores `noDecisions` could misread the 0.0 placeholders as measured rates. This is documented on the type.

MANUAL ACTION REQUIRED: none

BLOCKED-ON OWNER: spark-engineer: F3 Spark side. In `RunOutputs.resolutionRates`, emit `ResolutionRate(..., 0L, 0L, 0L, 0.0, 0.0, ..., noDecisions = true)` for a task with input 0 instead of skipping it, and validate the manifest before writing outputs. F1, F2 and F4 are also with spark-engineer, as routed. This does not block domain-engineer.

BLOCKED-ON EVIDENCE: a passing `sbt check`. It waits on spark-engineer's F1 to F4 fixes (or a human decision on F4); the core side is complete.

NEXT GATE: spark-engineer's fixes, then `sbt -batch check` with the adversarial suite passing, then the `code-reviewer` verdict on the core diff (P6-WO-01, 01b and R1).
