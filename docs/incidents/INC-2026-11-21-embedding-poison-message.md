# INC-2026-11-21: embedding worker poison message (planned exercise)

**Status: CLOSED. This was a planned, approved exercise (Phase 15 Experiment F), not an accident.** No incident record
was open while it ran. This record was written afterwards, on 2026-11-24, by `incident-responder` (P17-WO-04), from
archived evidence only. No command was run, no AWS call was made and no recovery action was taken to write it. Times
are UTC; AWS times archived with a -06:00 offset are converted.

## Summary

| Field | Value |
|---|---|
| Incident ID | INC-2026-11-21-embedding-poison-message |
| Kind | planned failure exercise, run on AWS with real DBLP titles ([chunks]); cost bound $0.10 ([approval]) |
| Start | 2026-11-21 23:26:20.021 (poison message sent, [phases]) |
| End | 2026-11-21 23:56:51.496 (queue drained, worker at 0, [phases]). The runner ended at 23:56:59 ([runrec]) |
| Duration | 30 min 31 s (derived from the two times above) |
| Detection source | the experiment script's own polling, then the CloudWatch alarm `embedding-dlq-not-empty` (below) |
| User-visible impact | none by design; not measured (below) |
| Result | `POISON_DEAD_LETTERED_AND_RECOVERED`, exit 0 ([summary]; [runrec]) |
| Severity | not recorded (no severity scale was applied) |
| Approval | [approval], signed by the human architect before the run |

## Trace and run IDs

| Item | Value | Source |
|---|---|---|
| Experiment ID | `p15-f-failure-recovery`, runner directory `20261121T232616Z` | [runrec] `commandLog` |
| Run ID carried by the jobs | `run-72306cdfaad27673dd37fd12408109db` (never the served run) | [context] |
| Commit run; commit approved | `1048a4891d3749d17059eea380bd496e7ef87d8a`; `a5be8992a76e8ac0f6bd423a55fa2806dfd181c7` | [runrec] |
| Manifest sha256 | `650f7fdcf6fecdbb674fae778c039528a19b29866892506cfd315f0432458ba7` | [runrec]; [approval] |
| Job IDs sent | `p15f-v1`, `p15f-v2`, `p15f-poison`, `p15f-v1-duplicate`, `p15f-v3-recovery` | [failure] lines 74-79 |
| Worker log streams that received a message | `b0895d5ea9f2425ab9856020842ff3f5`, `0f1385abb58943afb80f5b65ba1026ac`, `f30adc6d0855495da125d8fd325b2870`, `1c6a759e200c4c8b8f987cccbee094e9` (prefix `embedding-worker/embedding-worker/`) | [workers] |
| Worker rule; code version | `rag-embedding-worker/2`; `services-batch-main/3` | [workers] |
| Scaling activity IDs | `85c568ba-b20b-4057-b15c-e37b62414333` (out), `28dde832-f885-4c01-916e-217c9c6cfab7` (in) | [scaling] |
| SQS message IDs; OpenTelemetry trace ID | not recorded in the evidence read for this record | |
| Runner log | archived but empty ([cmdlog]) | |

## Timeline

| Time (UTC) | Event | Evidence |
|---|---|---|
| 23:26:16.522 | Run started; worker at desired 0, queue and dead-letter queue (DLQ) empty (sample 23:26:18.402) | [context]; [timeline] |
| 23:26:20.021 | v1, v2 and the poison sent (3 accepted) | [phases] |
| 23:30:15.742 | Alarm `embedding-start` OK to ALARM; scale-out 0 to 1 from 23:30:15.925 to 23:30:51.778 | [alarmstart]; [scaling] |
| 23:30:44 to 23:31:24 | First worker run: received 4, written 2, alreadyStored 1, **invalid 1** (first refusal), exit 5 INCOMPLETE | [workers] |
| 23:31:04.019 | v1 and v2 processed; duplicate of v1 sent | [phases] |
| 23:36:37 to 23:37:12 | Worker run that received the poison again: **invalid 1** (second refusal), exit 5 | [workers] |
| 23:42:24 to 23:42:53 | Worker run that received the poison again: **invalid 1** (third refusal), exit 5 | [workers] |
| 23:48:55.386 | DLQ first seen at 1 (sample); condition recorded 23:48:58.172 | [timeline]; [phases] |
| 23:48:58.172 | v3, the corrected job for the poison's key and text, sent | [phases] |
| 23:49:45 to 23:50:15 | Worker run: received 1, **written 1** (recovery), exit 0 OK | [workers] |
| 23:51:07.324 | Alarm `embedding-dlq-not-empty` OK to ALARM (datapoint 1.0 for the 5-minute period starting 23:45:00) | [alarmdlq] |
| 23:56:07.976 | Alarm `embedding-queue-empty` OK to ALARM; scale-in 1 to 0 from 23:56:08.175 to 23:56:43.984 | [alarmempty]; [scaling] |
| 23:56:51.496 | Drained: queue empty, desired 0, running 0 | [phases]; [timeline] |

The poison came back after each visibility timeout (300 s, [manifest] `workerBounds`): the sampler saw it visible at
23:36:50, 23:42:03 and 23:48:23 ([timeline]). The queue's oldest message reached 1,322 s of age in the 23:48 minute
([metrics]).

## Detection

- **First:** the experiment's 30-second sampler saw the DLQ rise from 0 to 1 at 23:48:55.386 ([timeline]). The exercise
  was expected, so this is confirmation, not discovery.
- **Operator signal:** alarm `embedding-dlq-not-empty` at 23:51:07.324 ([alarmdlq]), about 2 min 12 s after the first
  sample and about 24 min 47 s after the poison was sent (derived). The alarm period is 300 s ([worker-tf] lines 669-683).
- The alarm's actions name the alerts topic ([worker-tf] line 681). Whether a notification was delivered or read: **not
  recorded**. Return of the alarm to OK: **not recorded** (the poison stayed in the DLQ).
- The worker also reports each refusal: exit 5, outcome INCOMPLETE, counter `invalid` ([workers]).

## User-visible impact

None was intended. The jobs carry a run ID that the API never serves, and the semantic retriever filters vector
queries on the served run ([jobs] lines 8-13). No API request was sent or measured during the exercise, so "no impact"
is by design and is **not recorded** as a measurement.

Cost-side effect: while the poison was in flight the queue did not count as empty, so one worker stayed at desired 1
for about 25 min 52 s (23:30:15.925 to 23:56:08.175, derived from [scaling]). 18 worker runs were counted; 14 of them
received no message ([summary] `runDetails`, counted).

Concurrent work, with no evidence of a link: loader pass A4-r5 started at 23:31:52 and failed because it could not read
its embedding provider key, and A4-r5-r1 ran from 23:50:35 ([rs] lines 181 and 187).

## Root cause

The fault was injected, so the cause is known by construction. How the system reacted is stated with its evidence.

| Statement | Evidence | Basis |
|---|---|---|
| The message's `textHash` did not match its text (`sha256:` followed by 64 zeros) | [jobs] `poison_body`, lines 88-95 | by construction |
| The worker's parser refuses such a job as `EMBEDDING_JOB_TEXT_HASH`, before any embedding | [jobcode] line 186 | by code; the archived summaries count `invalid` and do not carry the code, so the exact code is **not recorded** for this run |
| The poison was received 3 times and refused each time | `invalid` 3 ([summary] `observedWorkerTotals`); SQS received 7, sent 5, deleted 4 ([metrics], sums) | observed |
| The redrive policy moved it to the DLQ after `maxReceiveCount` 3 | [worker-tf] lines 178-181; DLQ 0 to 1 ([summary]) | move observed, rule by code |

## Recovery action

No rollback, purge or redrive was done. The steps were part of the approved experiment:

1. The redrive policy quarantined the poison in the DLQ; healthy messages were processed meanwhile ([workers]).
2. The corrected job (v3) was sent at 23:48:58.172 and written by the next worker run that received it ([phases];
   [workers]).
3. The queue drained and the worker scaled in to 0 ([scaling]).

The poison was left in the DLQ on purpose, "never deleted or redriven" ([summary] `poisonLeftInDlq`). The DLQ was
destroyed with the stack on 2026-11-23: the teardown record lists "2 SQS queues and their messages" ([cleanup];
teardown in [rs] lines 512-517).

## Data-integrity assessment

| Check | Result | Evidence |
|---|---|---|
| Valid jobs written once | `written` 3 (v1, v2, v3); `portVectorsPut` 2 + 1 | [summary]; [workers] |
| Poison wrote nothing and cost no model call | `embedRequests` 2, one in each of the two runs that wrote; 0 in the two runs that received only the poison | [workers] |
| Duplicate not written again (idempotency) | `alreadyStored` 1 | [summary] |
| Only processed messages deleted | 4 deleted of 5 sent (worker `portMessagesDeleted` 3 + 1; SQS sum 4); the poison was not deleted | [workers]; [metrics] |
| Failure counters | conflicts, embedFailed, embedRefused, writeFailed, deleteFailed, receiveErrors, workerErrors all 0 | [summary] |
| Observed against expected | written 3 of 3, invalid 3 of 3, alreadyStored 1 (at least 1), DLQ +1 of +1 | [summary] `expectedFromContract` |
| Served data | not touched by design (separate run ID) | [context]; [jobs] |
| Read-back of the three stored vectors after the run | **not recorded** in the evidence read | |

Assessment: no loss, duplication or corruption is visible in the counters. This was shown on AWS with 3 real DBLP
titles; it is not a load test.

## Follow-up owners

| Follow-up | Owner | State |
|---|---|---|
| Poison message in the DLQ | human architect | closed by the teardown ([cleanup]) |
| Collector fixes before the run (worker run lines, scaling window) | `experiment-engineer` | done before F, P15-WO-33 ([wo33]) |
| Poison jobs keep one worker cycling until the DLQ move | `infra-engineer` (queue settings) with `service-engineer` (worker) | **open, proposed by this record**; no work order exists |
| Assert the code `EMBEDDING_JOB_TEXT_HASH` by name in a unit test | `rag-engineer` | **open, proposed by this record** (see the next section) |
| DLQ inspection and redrive steps for an operator | `documentation-engineer` (runbook) | **open, proposed by this record**; no redrive was exercised |

## Preventive test or control

Controls that worked in this exercise:

- **Validation before the model call:** [jobcode] line 186.
- **Quarantine:** redrive to the DLQ after 3 receives, DLQ retention 14 days ([worker-tf] lines 163-182).
- **Alarm:** `embedding-dlq-not-empty` ([worker-tf] lines 669-683).
- **Bounded capacity:** at most one worker ([tfvars] lines 43-44), and scale-in only when no message is visible or in
  flight ([worker-tf] lines 629-666).

Tests (local, in-memory queue and index, no AWS), [workerspec]:

- a changed `text` with the old hash is refused by the parser (lines 97-106; the test asserts a refusal, not the code);
- invalid messages are counted `invalid` and not deleted (lines 246-259; the three cases are broken JSON, another model
  and a wrong document type, **not** a hash mismatch);
- a replayed job is found stored and is not embedded again (lines 279-303).

The whole path (hash mismatch, three receives, DLQ, recovery) is shown in this record only by the AWS run. Its reusable
form is the manifest [manifest] with [failure]; a new run needs a live stack and a new approval record.

## Provenance

| Item | Value |
|---|---|
| Source data | DBLP release 2026-11-01, 3 titles, rule `experiment-chunks/1`, sha256 `b02259a3decaeeaf69b1600d5d4a6f31885730fe8d401c0d5393ff9466bc8fd2` ([chunks]; [manifest]) |
| Evidence | redacted raw copy of the run, 20 files, value checks failed 0 ([rs] line 186); derived timeline, rule `experiment-derive/4` ([derived]) |
| Rule versions | `experiment-failure-recovery/2`, `experiment-worker-runs/2`, `experiment-scaling-events/2` ([summary]) |
| Written up in | [experiments.md section 2.7](../experiments.md#27-experiment-f-failure-and-recovery-poison-message) |
| Output | this file |

[approval]: ../agent-runs/phase-15/human-gate-experiment-p15-f-failure-recovery.md
[manifest]: ../../experiments/p15-f-failure-recovery/manifest.json
[chunks]: ../../experiments/p15-f-failure-recovery/chunks.jsonl
[failure]: ../../experiments/embedding/failure.py
[jobs]: ../../experiments/embedding/jobs.py
[summary]: ../agent-runs/phase-15/verification/experiments/p15-f-failure-recovery/summary.json
[context]: ../agent-runs/phase-15/verification/experiments/p15-f-failure-recovery/run-context.json
[phases]: ../agent-runs/phase-15/verification/experiments/p15-f-failure-recovery/phases.jsonl
[runrec]: ../agent-runs/phase-15/verification/experiments/p15-f-failure-recovery/runner/run-record.json
[cmdlog]: ../agent-runs/phase-15/verification/experiments/p15-f-failure-recovery/runner/command.log
[workers]: ../agent-runs/phase-15/verification/experiments/p15-f-failure-recovery/aws/worker-run-summaries.json
[scaling]: ../agent-runs/phase-15/verification/experiments/p15-f-failure-recovery/aws/scaling-activities.json
[metrics]: ../agent-runs/phase-15/verification/experiments/p15-f-failure-recovery/aws/cloudwatch-metrics.json
[alarmdlq]: ../agent-runs/phase-15/verification/experiments/p15-f-failure-recovery/aws/alarm-history-scholarchain-course-embedding-dlq-not-empty.json
[alarmstart]: ../agent-runs/phase-15/verification/experiments/p15-f-failure-recovery/aws/alarm-history-scholarchain-course-embedding-start.json
[alarmempty]: ../agent-runs/phase-15/verification/experiments/p15-f-failure-recovery/aws/alarm-history-scholarchain-course-embedding-queue-empty.json
[timeline]: ../agent-runs/phase-15/verification/derived/runs/p15-f-failure-recovery_raw-run-01/timeline.csv
[derived]: ../agent-runs/phase-15/verification/derived/runs/p15-f-failure-recovery_raw-run-01/provenance.json
[rs]: ../agent-runs/phase-15/run-status.md
[wo33]: ../agent-runs/phase-15/agent-reports/P15-WO-33-experiment-engineer.md
[cleanup]: ../agent-runs/phase-15/human-gate-cleanup-course-2026-11-23.md
[worker-tf]: ../../infra/terraform/modules/embedding-worker/main.tf
[tfvars]: ../../infra/terraform/envs/course/course.tfvars
[jobcode]: ../../modules/rag/src/main/scala/org/scholarchain/rag/worker/EmbeddingJob.scala
[workerspec]: ../../modules/rag/src/test/scala/org/scholarchain/rag/worker/EmbeddingWorkerSpec.scala
