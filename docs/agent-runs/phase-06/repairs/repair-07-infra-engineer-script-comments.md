# Repair R7: stale entry-point comments in the Spark EMR script (review round 1, finding 14, NIT)

| Field | Value |
|---|---|
| Owner | infra-engineer |
| Change | Comments, help text and `scripts/emr/README.md` only; script behaviour unchanged; `--main-class` still required with no default |
| Validation | `bash -n` pass; shellcheck pass on all five scripts; `scripts/emr/test-run-bounded-spark.sh` 58/58, 0 AWS calls; timeout cleanup test pass. No sbt, no cloud |
| Re-review | round 2 |

Agent report, verbatim:

---

**Summary:** Repair R7 (review finding 14, NIT) is done. Only comments and help text changed: they now name `org.scholarchain.spark.SparkAnalyticsMain` as the cluster entry point and say config can be passed in local or s3 form. `--main-class` is still a required argument with no default. Script behaviour is unchanged. `bash -n` and shellcheck pass, the Spark script test passes 58 of 58, and the timeout cleanup test passes. No sbt, no cloud calls.

STATUS: DONE
OWNER: infra-engineer
WORK ORDER: Repair R7 (Phase 6 review round 1, finding 14, NIT). Fix the stale comments in `scripts/run-bounded-spark.sh` (about lines 75-80 and 132) that call LocalRun "the only Spark entry point that exists today". Name SparkAnalyticsMain as the cluster entry point in the comments, the help text and `scripts/emr/README.md`. Keep `--main-class` explicit and required. Note that config works in local or s3 form. Re-run `bash -n`, shellcheck and both script tests. No sbt, no cloud calls.

FILES CREATED: none

FILES MODIFIED:
- /Users/ktran/Documents/GitHub/ScholarChain1/scripts/run-bounded-spark.sh (sha256 8c529d4fe3883836c57731ddc3ac432f30e9738766dbfe8a01852bed2edbd59a; previously 0958fdd5...)
  - `--main-class` help: required, never defaulted; the cluster entry point is `org.scholarchain.spark.SparkAnalyticsMain`.
  - `--config-arg-form` help: SparkAnalyticsMain reads config documents through the Hadoop FileSystem API, so it accepts either form.
  - The "Application argument contract" block (old lines 75-80) is rewritten. It names SparkAnalyticsMain and where it is defined, says it takes the master from spark-submit and reads config through Hadoop FS (local or s3 form), says LocalRun is the local[4] entry point with the same flags plus `--master`, and says `--main-class` stays required.
  - The APP_FLAG comment (old line 132) now names SparkAnalyticsMain.
  - The dry-run NOTE printed when `--main-class` is LocalRun now names SparkAnalyticsMain as the cluster entry point. This is a text-only change to printed output.
- /Users/ktran/Documents/GitHub/ScholarChain1/scripts/emr/README.md (sha256 f9253c0859412f56f8fea545261bbdb5c201379c2b2a457fcb031666089cc5ed): the Spark-step section says `--main-class` is required with no default, names SparkAnalyticsMain, and says both `--config-arg-form local` and `s3` work.

COMMANDS RUN:
- `grep` (read-only) on `docs/agent-runs/phase-06/reviews/round-01-code-reviewer.md`, `scripts/run-bounded-spark.sh`, `scripts/emr/README.md` and `modules/spark/src/main/**` to find finding 14 and check the claims about the entry point: exit 0
- `bash -n scripts/run-bounded-spark.sh`: exit 0
- `bash -n scripts/emr/test-run-bounded-spark.sh`: exit 0
- `shellcheck scripts/run-bounded-spark.sh scripts/emr/test-run-bounded-spark.sh scripts/run-bounded-pipeline.sh scripts/emr/test-timeout-cleanup.sh scripts/emr/fetch-dtd.sh`: exit 0, no findings
- `bash scripts/emr/test-run-bounded-spark.sh`: exit 0. The first run piped through `tail`, and the exit status did not print because the tool shell is zsh; the rerun with output saved to a scratchpad log gave exit 0.
- `bash scripts/emr/test-timeout-cleanup.sh`: exit 0
- `grep` for the stale phrases ("only Spark entry point", "P6-WO-04 cluster entry point", "LocalRun contract") in both files: exit 1, so none are left
- `./scripts/run-bounded-spark.sh --help | grep SparkAnalyticsMain`: the help output shows the new text (lines 53, 66-68, 80)
- `shasum -a 256` on the two modified files: exit 0

TEST RESULTS:
- `bash scripts/emr/test-run-bounded-spark.sh` → `PASS: 58 checks; no AWS CLI call was made` (58 `ok -` lines), exit 0, under macOS `/bin/bash` 3.2.57. Log: agent scratchpad `r7-test.log`
- `bash scripts/emr/test-timeout-cleanup.sh` → `PASS: failed waiter retries cleanup without claiming termination; successful waiter confirms termination`, exit 0.
- `sbt check`: not run (forbidden by this repair order; no Scala or build file changed).

VALIDATION RESULTS:
- `bash -n`: pass on both Spark scripts.
- shellcheck 0.11.0: pass on all five scripts under `scripts/`.
- No stale entry-point wording remains in the script or `scripts/emr/README.md`.
- I checked the facts against the source myself (read-only):
  - `object SparkAnalyticsMain` is at `modules/spark/src/main/scala/org/scholarchain/spark/LocalRun.scala:258` and uses `SparkSession.builder().appName(...).getOrCreate()`, so no master is hard-coded.
  - `AnalyticsRunner.BaseFlags` (`LocalRun.scala:27-33`) is exactly `--hadoop-run-dir --hadoop-format --resolution-run-dir --config --spark-config --output-root --attempt`, the same flags and order as the script's `APP_FLAG_*` constants. So no change to the arguments is needed.
  - The `AnalyticsRunner` scaladoc (`LocalRun.scala:15`) says paths may be Hadoop file-system URIs read and written with the Hadoop `FileSystem` API.
- Terraform, plan and cost: not applicable (no infrastructure change).

ASSUMPTIONS:
1. The coordinator's description and the source I read agree. I did not run SparkAnalyticsMain; that the s3 config form works rests on the scaladoc and the code, not on a run.
2. The default `--config-arg-form` stays `local`. The repair asked only for documentation, and local form works with both entry points.

RISKS:
- No hook or permission block during this repair.
- Unchanged from the P6-WO-06 report: the EMR 7.12.0 runtime is Scala 2.12.18 while the jar is built for Scala 2.13 (review gate condition (c)); the deploy-engineer allowlist does not match the routing docs; the `run-bounded-pipeline.sh` line 408 empty-array issue under bash 3.2 is still unfixed and out of scope.

MANUAL ACTION REQUIRED: none for this repair. The earlier items are unchanged: the human decides the Scala runtime problem, and writes and commits `docs/agent-runs/phase-06/human-gate-emr-spark-run.md` before any `--execute`.

BLOCKED-ON OWNER: none for this repair.

BLOCKED-ON EVIDENCE: `sbt check` was not run here (forbidden; no source or build change); the orchestrator covers it in P6-WO-09.

NEXT GATE: code-reviewer re-review of finding 14 on the current tree (`scripts/run-bounded-spark.sh` sha256 8c529d4f..., `scripts/emr/README.md` sha256 f9253c08...). After that, the role gate (format, validate, plan, script syntax checks, security scan, human approval) and the `human-gate-emr-spark-run.md` record before any execution.
