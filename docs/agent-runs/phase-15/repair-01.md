# Phase 15 repair 01: live-day repairs to the pipeline and Experiment A (2026-11-21)

This record was assembled by the orchestrator from `run-status.md`, the work orders, the reviews and the approval records. Each repair followed the same path:
- an agent wrote and tested the fix (`sbt check` or the experiment suite);
- code-reviewer reviewed it;
- the human signed a deploy record (`human-gate-deploy-repair-*.md`) and deployed it;
- a new retry manifest (with its own records) ran the stage again.

Failed runs were kept and labelled, never discarded.

| # | Failure (evidence) | Cause | Repair (owner, work order) | Deployed under | Result |
|---|---|---|---|---|---|
| 1 | Step Functions rejected the pipeline state machine at the first full deploy | invalid state machine definition | infra-engineer, P15-WO-19 | `human-gate-deploy-repair-f7c5517.md` | pipeline accepted; A1 SUCCEEDED (run-status:107) |
| 2 | **A2 FAILED**: ER task exit 4, outcome DEPENDENCY (run-status:112) | the ER role could not read the Voyage key, so its model clients were not built | infra-engineer, P15-WO-21a (a per-task local embedding model for roles without the Voyage key); experiment-engineer, P15-WO-22 (A attempt-2 manifests). P15-WO-28 (infra-engineer) separately assessed B2's ER input against its limit. | `human-gate-deploy-repair-374e269.md` | A1-r2 and A2-r2 SUCCEEDED (run-status:122, 124) |
| 3 | **A3-r2 FAILED**, exit 3 (run-status:126) | the Spark runtime on EMR did not match the build | infra-engineer, P15-WO-24 (Apache Spark 3.5.9 for Scala 2.13 on EMR, submitter trust, EMR list permission); experiment-engineer, P15-WO-25 (attempt-3 manifests and runtime input checks) | `human-gate-deploy-repair-e11f9a9.md` | A3-r3 ran on the new runtime (YARN and S3A reads worked), then failed in our code (row 4) |
| 4 | **A3-r3 FAILED**: `IllegalArgumentException: Wrong FS s3://…` in `PassThrough.copyFile` (run-status:150) | `copyFile` used the wrong FileSystem for the path (a double slash) | spark-engineer, P15-WO-26 (each path's own FileSystem in `copyFile`; every call site audited); experiment-engineer, P15-WO-27 (C and F send, ledger, redaction check, A-r4 and C-r2 manifests) | `human-gate-deploy-repair-9c58624.md` | A3-r4 ran |
| 5 | **A3-r4 FAILED**: the Spark step failed after about 398 s, EMR "Unknown Error" (run-status:166) | every analytics job ran, then the first loader export write raised `ClassNotFoundException` for the Hadoop output committer class (`work-orders/P15-WO-32-33.md`) | infra-engineer, P15-WO-32 (`spark.hadoop.mapred.output.committer.class=…FileOutputCommitter` in the workflow's Spark configuration) | `human-gate-deploy-repair-a5be899.md` | **A3-r5 SUCCEEDED**, the first successful Spark run (run-status:180) |
| 6 | **A4-r5 FAILED**: loader task exit 4 DEPENDENCY, "the voyage API key was not read … SdkClientException" (run-status:181); nothing was written | an intermittent client-side SDK error reading the key (P15-WO-34: not an access denial) | infra-engineer, P15-WO-34 (read-only diagnosis); experiment-engineer, P15-WO-35 (retry manifest `p15-a4-loader-10k-r5-r1`; the human accepted the departure from the canonical-ID rule), P15-WO-35b (resume manifest r5-r2) | no redeploy | r5-r1 ended PARTIAL (Neptune loads pending, as designed); **r5-r2 COMPLETED** (run-status:187, 189) |
| 7 | **C attempt 1 not working**: every `sqs send-message-batch` exited 252 (run-status:145) | the AWS CLI v2 on macOS refused `--cli-input-json file:///dev/stdin` | P15-WO-27 (send path) | `human-gate-deploy-repair-9c58624.md` | C-r2 sent 300 of 300 |
| 8 | **C-r2 runner exit 3** although the queue drained and the worker scaled in (run-status:164) | the collector found no worker run summaries (a log-filter and parse defect; P15-WO-31) | experiment-engineer, P15-WO-31 (read-only diagnosis) and P15-WO-33 (collector fixes 1 to 5: worker run filter and parser) | `human-gate-deploy-repair-a5be899.md` | **C-r3**: worker runs counted, stored check passed, scale-out and scale-in shown; runner exit 3 from a scale-in read while InProgress (a collector timing race; read-only recheck confirmed both events, run-status:178-179) |

Not repaired, and recorded as limitations in `docs/experiments.md` §6: the C-r3 collector timing race; D's API not scaling out.
