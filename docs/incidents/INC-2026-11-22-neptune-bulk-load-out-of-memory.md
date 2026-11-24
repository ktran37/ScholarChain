# INC-2026-11-22: Neptune bulk load out of memory (Experiment B, stage B4)

**Status: CLOSED. This was an unplanned failure.** No incident record was open while it happened. This record was
written afterwards, on 2026-11-24, by `incident-responder` (P17-WO-04), from archived evidence only. No command was
run, no AWS call was made and no recovery action was taken to write it. Times are UTC.

## Summary

| Field | Value |
|---|---|
| Incident ID | INC-2026-11-22-neptune-bulk-load-out-of-memory |
| Kind | unplanned failure on AWS with real data (about 50,000 works; Researcher nodes 86,395, [rs] line 272) |
| Start | 2026-11-22 15:48:21, the B4 stage window start ([rs] line 280). The instant of the first failed load is **not recorded** |
| End | 2026-11-23 00:39:18.557, ledger step `run` COMPLETED ([ledger]) |
| Duration | 8 h 50 min 57 s (derived from the stage start, so an upper bound on the failure itself) |
| Detection source | manual, from the loader's exit code and a read-only ledger read (below). No alarm is recorded |
| User-visible impact | not recorded; a possible effect is described below |
| Result | B4 as designed FAILED and stays reported as FAILED. The graph was loaded later by separate, recorded direct tasks |
| Severity | not recorded (no severity scale was applied) |

## Trace and run IDs

| Item | Value | Source |
|---|---|---|
| Spark run being loaded | `run-6754312695924b7e3721448d02a21ed1` (`snapshot-2026-11-25`) | [b4task] |
| Runner directories | B4 `20261122T154808Z`; r1 `20261122T185518Z`; r2 `20261122T193045Z`; r3 `20261122T200651Z` | [b4rec]; [r1rec]; [r2rec]; [r3rec] |
| Batch executions | B4 `loader-a1-315298312b485e31ba56befc18f75a918ae2c2e6`; r2 `loader-a3-72acad6c80505056c100f5df7740c38b5e3b8c83`; r3 `loader-a4-ad020b37fefc11ffc44909778352fd977f80226c` | [b4task]; [r2task]; [r3task] |
| Diagnostic execution | `loader-a5-e98e33d27847c810d121199f8c00b173725fe312`, task definition `loader:14` | [diagtask] |
| Rerun executions | pass 1 `loader-a6-d9efd6153dfefce9e49b8a0d741fcfb40ca45020`; pass 2 `loader-a7-c30754a800690a15480ed83db897670c92455dda`, both `loader:15` | [pass1]; [pass2] |
| Neptune load IDs | next table | |
| OpenTelemetry trace ID | not recorded | |

### Neptune loads

| Submitted by | Nodes load | Relationships load | Outcome | Evidence |
|---|---|---|---|---|
| B4 | not recorded | not recorded | read as FAILED from the ledger version and code; error text overwritten | [rs] lines 346-354 |
| r2 | `dc9aa44e…` | `255e1861…` | read as FAILED by code; error text not kept | [rs] lines 349 and 389 |
| r3 (attribution from [diagapp], not in the ledger step) | `988a657f-0558-42b0-ad71-b86e31f8192d` | `96b86dde-d7da-4db4-90cf-436dcaa1036b` | nodes **`LOAD_CANCELLED_DUE_TO_ERRORS` with `OUT_OF_MEMORY_ERROR`**; relationships `LOAD_FAILED_BECAUSE_DEPENDENCY_NOT_SATISFIED` | [b4d] |
| Diagnostic pass | `3652c5e4-c655-4527-a26b-f4356d84d01a` | `be811ef8-9dd6-4b3a-a611-2b3f807dc941` | nodes `LOAD_FAILED`, no error log; relationships dependency not satisfied | [ledger] |
| Rerun pass 1 (parallelism LOW, db.r6g.large) | `5a49182c-20ad-4dcb-9410-f1f02979b7d2` | `ccd2831c-9f77-45e0-b71e-033657c2cf0e` | **COMPLETED**, 455,790 and 4,158,154 records | [ledger]; [rs] lines 488-497 |

The step versions agree with one FAILED record and one resubmission per pass (derived): 3 after r2, 9 after rerun pass 1
and 10 when LOADED ([rs] lines 349 and 490; [ledger]).

## Timeline

| Time (UTC) | Event | Evidence |
|---|---|---|
| 11-22 15:48:21 to 16:18:49 | B4: loader task exit 5 INCOMPLETE, runner exit 3. 975,287 DynamoDB items, 8,397 vectors (the cap) and 15,407 objects written; 2 Neptune loads submitted, 10 entries SUBMITTED. Read at the time as loads still pending, as in Experiment A | [b4rec]; [b4task]; [rs] lines 280-293 |
| 18:55:18 to 18:55:28 | r1: runner exit 3, **nothing ran**. All 16 input reads failed on an expired sign-in; the message said the inputs "changed" | [r1rec]; [rs] lines 305-311 |
| 19:30:45 to 19:33:36 | r2: task exit 5; 2 Neptune loads submitted **again**. First sign that the loads had failed | [r2rec]; [r2task]; [rs] lines 332-340 |
| time not recorded | Read-only diagnosis: run PARTIAL, both Neptune steps at version 3. Reading: both B4 loads FAILED, error text overwritten | [rs] lines 343-359 |
| 20:06:51 to 20:09:41 | r3: task exit 5, same shape. The signed **stop rule** applied: no r4 | [r3rec]; [r3task]; [r3app]; [rs] lines 384-390 |
| 20:36 to 21:03 | storage-loader/13 (failure cause kept): `sbt check` exit 0 | [wo48]; [sbt48] |
| 22:23:58 to 22:26:36 | Diagnostic pass on storage-loader/13: exit 5; **cause recorded at 22:25:41.154** | [diagtask]; [b4d]; [rs] line 443 |
| 22:40 to 23:06 | storage-loader/14 (parallelism LOW): `sbt check` exit 0 | [wo50]; [sbt50] |
| 11-23, about 00:01 | Deploy `c7886db`: loader/14 image, and Neptune writer db.t4g.medium to db.r6g.large (deployment record `course-20261123T000103Z`) | [deploy]; [rs] lines 478-486 |
| 00:16:25 to 00:19:01 | Rerun pass 1: exit 5 (expected); both loads resubmitted with RESUME at LOW | [pass1]; [rs] lines 488-492 |
| 00:37:21 to 00:39:58 | Rerun pass 2: **exit 0**; both loads LOADED; `run` COMPLETED at 00:39:18.557 | [pass2]; [ledger]; [rs] line 494 |
| about 00:47 to 01:05 | Teardown, planned and separately approved; the loaded graph was destroyed with the stack | [cleanup]; [rs] lines 512-517 |

## Detection

- **Not by an alarm.** The eight alarms of the observability module ([obs] lines 341-376) include one Neptune alarm, on
  CPU; none watches Neptune memory or load status. Whether any alarm fired in the window: **not recorded**.
- **By people reading exit codes.** Exit 5 also means "a load is still pending" ([rs] line 289), so B4 looked normal. The
  failure was suspected when r2 resubmitted the loads (19:30 to 19:33) and its cause was recorded at 22:25:41, 6 h 37 min
  after the B4 stage start (derived).
- **Why it took long:** each pass polls Neptune once ([loadmodel] line 635). Before storage-loader/13 the resubmission
  overwrote the error text, and Neptune's status API is reachable only inside the VPC ([rs] line 354).

## User-visible impact

No user query is recorded in the evidence read between B4's start and the teardown, so impact is **not recorded**.
Experiments E-r2 (02:05 to 02:12) and D-r1 (02:44 to 03:05) ran on 2026-11-22 **before** B4, so their results are not
affected ([rs] lines 207-208).

Possible effect, by code reading of the current tree and not observed: a run is activated only after it is COMPLETED
([runloader] lines 2470-2473), and DynamoDB and vector reads follow the active run, but graph reads do **not** filter on
it ([neptuneload] lines 458-461). A graph query in the window could have seen partly loaded B elements. The instance
change also takes the single writer offline for minutes ([deploy] "Outage"); the real outage time is **not recorded**.

Experiment impact, recorded: B as designed is reported FAILED at B4, and B's Neptune load (db.r6g.large) is not
like-for-like with A's (db.t4g.medium) ([experiments.md section
2.2](../experiments.md#22-experiment-b-hadoop-and-spark-burst-about-50000-works-managed-emr-up-to-3-nodes)).

## Root cause

Stated as hypotheses with evidence. The Neptune error code is observed; the rest is inference.

| # | Hypothesis | Evidence for | Evidence against or missing | Standing |
|---|---|---|---|---|
| H1 | The Neptune writer (db.t4g.medium) ran out of memory while bulk-loading `Researcher/part-00000.csv` at parallelism MEDIUM | `OUT_OF_MEMORY_ERROR` "Out of memory error. Resume load and try again." on that file, totalRecords 61,752, insertErrors 2 ([b4d]); A's smaller load fitted ([rs] line 449); the load completed on db.r6g.large, 16 GiB ([rs] line 500) | No memory metric is in the evidence read; one load shows the code, and the loads of B4 and r2 left no error text | supported |
| H2 | A data error in the CSV | none | parsingErrors 0, datatypeMismatchErrors 0 ([b4d]); loads of the same run, input `content` PINNED, later COMPLETED ([ledger]) | not supported |
| H3 | Each RESUME made progress, and more passes might have completed on the same instance | Neptune's text says to resume ([b4d]); the diagnostic pass's nodes load reached totalRecords 581,200 and its only listed failed feed is `Work/part-00000.csv`, not Researcher ([ledger]) | It ended `LOAD_FAILED` with no error log. The run log attributes that to the class change, which is an inference ([r54] finding 2). Not tested | open |
| H4 | Lower parallelism alone was the fix | storage-loader/14 (LOW) was deployed with the larger class ([deploy]) | Class and parallelism changed together, so the run does not show which was needed; with 2 vCPU, LOW and MEDIUM may both be one thread ([wo50]; [wo54]) | not shown |

The relationships load's recorded status is that its dependency, the nodes load, was not satisfied ([b4d]). The run log's
sentence "Every RESUME pass failed the same way" ([rs] line 449) is **not** shown for passes before storage-loader/13; the
code comments were corrected ([wo54]).

Contributing factors: error text not kept ([rs] line 354); one poll per pass ([loadmodel] line 635); one CSV part file per
loader table ([loadmodel] lines 552-555). A check of Neptune memory against the load size before B4: **not recorded**.

## Recovery action

There was no rollback. Deploys and loader tasks ran under human-signed records and were executed by the human; the
orchestrator only read the ledger ([rs] lines 343 and 446).

1. **Contained:** the r3 stop rule ended resubmission ([r3app]).
2. **Diagnosed:** storage-loader/13 deployed ([deploy13]); one diagnostic pass ([diagapp]).
3. **Fixed:** parallelism LOW (storage-loader/14) and writer class db.r6g.large, updated in place with the data kept
   ([deploy]; [r51]).
4. **Recovered:** two direct loader tasks on the unchanged Spark run ([rerun1]; [rerun2]).

Recorded departure: the completion came from direct batch tasks, not a `stage_run.py` stage, and the loader code and the
Neptune class changed after B3. The human approved it ("Commit, direct task", [rs] line 477).

Cost: the larger class added $0.2357 per hour at public prices ([deploy]). The Neptune I/O of the repeated loads is **not
recorded**.

## Data-integrity assessment

| Check | Result | Evidence |
|---|---|---|
| Input unchanged through the passes | staged set hashes `sha256:6262dc66…` (nodes) and `sha256:3a2cc1db…` (relationships) the same in every failure step; ledger `content` PINNED at version 1 since 15:50:04 | [b4d]; [ledger] |
| Final state | nodes LOADED 455,790 records, relationships LOADED 4,158,154 records, `run` COMPLETED version 228 | [ledger] |
| Meaning of "records" | Neptune counts property values as well as nodes and edges, so these are not element counts | [rs] line 501 |
| Failure records | four `neptune-failure#` steps, all at version 1 | [ledger] |
| DynamoDB and vectors | not reloaded in r2 and r3: ALREADY_LOADED 12, portVectorsPut 0, 21 items written per pass; vector cap 8,397 | [rs] lines 336 and 388 |
| Node and edge counts read back from Neptune after the load | **not recorded** | |
| Effect of the partial loads on earlier (Experiment A) graph elements | **not recorded**. By the loader's rule, the latest loaded run's values replace those of the same IDs | [neptuneload] lines 456-467 |
| Active pointer after completion | **not recorded** in the archived ledger copy | |

Assessment: the ledger shows a complete load of the pinned input. Graph content was not checked independently, and it no
longer exists (teardown).

## Follow-up owners

| Follow-up | Owner | State |
|---|---|---|
| Keep the failure cause in a create-only ledger step | `storage-engineer` | done, P15-WO-48 ([wo48]) |
| Failure events through the gated log | `service-engineer` | done, P15-WO-49 ([wo49]) |
| Bulk-load parallelism LOW | `storage-engineer` | done, P15-WO-50 ([wo50]) |
| Test gaps and corrected wording | `storage-engineer` | done, P15-WO-54 ([wo54]) |
| Report a failed input read as "could not be read", not "changed" (r1) | `experiment-engineer` | done, P15-WO-53 ([wo53]) |
| Larger writer for the load, then back to db.t4g.medium | `infra-engineer` | done, P15-WO-51 and P15-WO-52 ([wo51]; [wo52]; [tfvars] lines 64-68) |
| `docs/storage.md` still said MEDIUM | `documentation-engineer` | done ([storagemd] section 5.1) |
| Split the Researcher CSV into part files (option 2, [rs] line 451) | `spark-engineer` | no work order found in the evidence read |
| Read Neptune load status from inside the VPC ([rs] line 359) | `infra-engineer`, human approval | no work order found in the evidence read |
| Allowlist of Neptune instance classes ([r51] finding 5, optional) | `infra-engineer` | no work order found in the evidence read |
| CLI flag for the diagnosis-only switch `resubmitFailedLoads` | `service-engineer` | **not implemented** ([loadmodel] lines 598-604) |
| Alarm on Neptune free memory or on repeated FAILED loads | `infra-engineer` | **open, proposed by this record**; not in [obs] |

With db.t4g.medium restored, the committed note says to scale up only for a load of this size ([tfvars] lines 64-67).

## Preventive test or control

Tests (local fakes only, no AWS):

| Test | What it guards | Evidence |
|---|---|---|
| [NeptuneFailureSpec] | the cause of a FAILED load is kept and logged before any resubmission | 10 of 10 ([rs] line 412; [sbt48]); 7 of 10 fail when the write is skipped ([wo48]) |
| [NeptuneParallelismSpec] | default parallelism LOW; a MEDIUM ledger resumes at LOW | with the specs it changed: fail-before 17 of 78, pass-after 78 of 78 ([wo50]; [fb50]; [pa50]) |
| [RunLedgerCreateSpec], [NeptuneFailureEdgeSpec] | failure steps are create-only; edge cases | 25 of 25 across four classes; `sbt check` exit 0 ([wo54]; [pa54]; [sbt54]) |

Controls: the per-record stop rule ([r3app]; [rerun1]); the create-only failure steps, used live on AWS ([b4d]); the
in-place-update condition on the plan ([r51] C1, met in [deploy]). Not shown: a load of this size on db.t4g.medium at LOW.

## Provenance

| Item | Value |
|---|---|
| Source data | DBLP XML release 2026-11-01 prefix, object sha256 `2411bd77c01eb120a914ea2074691b491b095e4e5821e523c7166cee55e660c9` ([b4rec]) |
| Evidence | redacted copies of the B4, r1, r2 and r3 runs; `b4-diagnose/`; `b4-rerun/`; the run log ([rs]) |
| Rule versions | `storage-loader/13` (diagnosis) and `storage-loader/14` (rerun pass 1) as recorded in [b4d] and [ledger] |
| Written up in | [experiments.md section 5](../experiments.md#5-failures-and-attempts) |
| Output | this file |

[rs]: ../agent-runs/phase-15/run-status.md
[b4rec]: ../agent-runs/phase-15/verification/experiments/p15-b4-loader-50k/raw-run-01/runner/run-record.json
[b4task]: ../agent-runs/phase-15/verification/experiments/p15-b4-loader-50k/raw-run-01/stages/loader/report/batch-task.json
[r1rec]: ../agent-runs/phase-15/verification/experiments/p15-b4-loader-50k-r1/raw-run-01/runner/run-record.json
[r2rec]: ../agent-runs/phase-15/verification/experiments/p15-b4-loader-50k-r2/raw-run-01/runner/run-record.json
[r2task]: ../agent-runs/phase-15/verification/experiments/p15-b4-loader-50k-r2/raw-run-01/stages/loader/report/batch-task.json
[r3rec]: ../agent-runs/phase-15/verification/experiments/p15-b4-loader-50k-r3/raw-run-01/runner/run-record.json
[r3task]: ../agent-runs/phase-15/verification/experiments/p15-b4-loader-50k-r3/raw-run-01/stages/loader/report/batch-task.json
[b4d]: ../agent-runs/phase-15/verification/b4-diagnose/neptune-failure-steps.redacted.json
[diagtask]: ../agent-runs/phase-15/verification/b4-diagnose/batch-task.redacted.json
[pass1]: ../agent-runs/phase-15/verification/b4-rerun/pass-1-batch-task.redacted.json
[pass2]: ../agent-runs/phase-15/verification/b4-rerun/pass-2-batch-task.redacted.json
[ledger]: ../agent-runs/phase-15/verification/b4-rerun/ledger-after-pass-2.redacted.json
[r3app]: ../agent-runs/phase-15/human-gate-batch-p15-b-loader-r3.md
[diagapp]: ../agent-runs/phase-15/human-gate-batch-p15-b-loader-diagnose.md
[rerun1]: ../agent-runs/phase-15/human-gate-batch-p15-b-loader-rerun-1.md
[rerun2]: ../agent-runs/phase-15/human-gate-batch-p15-b-loader-rerun-2.md
[deploy13]: ../agent-runs/phase-15/human-gate-deploy-repair-0e4f441.md
[deploy]: ../agent-runs/phase-15/human-gate-deploy-repair-c7886db.md
[cleanup]: ../agent-runs/phase-15/human-gate-cleanup-course-2026-11-23.md
[wo48]: ../agent-runs/phase-15/agent-reports/P15-WO-48-storage-engineer.md
[wo49]: ../agent-runs/phase-15/agent-reports/P15-WO-49-service-engineer.md
[wo50]: ../agent-runs/phase-15/agent-reports/P15-WO-50-storage-engineer.md
[wo51]: ../agent-runs/phase-15/agent-reports/P15-WO-51-infra-engineer.md
[wo52]: ../agent-runs/phase-15/agent-reports/P15-WO-52-infra-engineer.md
[wo53]: ../agent-runs/phase-15/agent-reports/P15-WO-53-experiment-engineer.md
[wo54]: ../agent-runs/phase-15/agent-reports/P15-WO-54-storage-engineer.md
[r51]: ../agent-runs/phase-15/reviews/P15-WO-51-code-reviewer.md
[r54]: ../agent-runs/phase-15/reviews/P15-WO-54-code-reviewer.md
[sbt48]: ../agent-runs/phase-15/verification/test-logs/sbt-check-wo48.log
[sbt50]: ../agent-runs/phase-15/verification/test-logs/sbt-check-wo50.log
[sbt54]: ../agent-runs/phase-15/verification/test-logs/sbt-check-wo54.log
[fb50]: ../agent-runs/phase-15/verification/test-logs/wo50-fail-before.log
[pa50]: ../agent-runs/phase-15/verification/test-logs/wo50-pass-after.log
[pa54]: ../agent-runs/phase-15/verification/test-logs/wo54-pass-after.log
[obs]: ../../infra/terraform/modules/observability/main.tf
[tfvars]: ../../infra/terraform/envs/course/course.tfvars
[storagemd]: ../storage.md
[loadmodel]: ../../modules/storage/src/main/scala/org/scholarchain/storage/load/LoadModel.scala
[runloader]: ../../modules/storage/src/main/scala/org/scholarchain/storage/load/RunLoader.scala
[neptuneload]: ../../modules/storage/src/main/scala/org/scholarchain/storage/load/NeptuneLoad.scala
[NeptuneFailureSpec]: ../../modules/storage/src/test/scala/org/scholarchain/storage/load/NeptuneFailureSpec.scala
[NeptuneParallelismSpec]: ../../modules/storage/src/test/scala/org/scholarchain/storage/load/NeptuneParallelismSpec.scala
[RunLedgerCreateSpec]: ../../modules/storage/src/test/scala/org/scholarchain/storage/load/RunLedgerCreateSpec.scala
[NeptuneFailureEdgeSpec]: ../../modules/storage/src/test/scala/org/scholarchain/storage/load/NeptuneFailureEdgeSpec.scala
