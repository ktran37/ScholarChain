# Phase 15 pipeline approval: Experiment A attempt 4, stage 3 (Spark step on Apache Spark 3.5.9/2.13, fixed capacity)

approval: bounded-pipeline-run
environment: course
engine: workflow
capacity: fixed
max-instances: 2
max-minutes: 60
instance-type: m6g.xlarge
estimated-cost-usd: 0.25
max-cost-usd: 0.45

## What this approves

The Spark step of Experiment A, attempt 4 (`experiments/p15-a3-spark-10k-r4/manifest.json`: `--no-hadoop --run-spark`, `--attempt 4`), on A1-r4's Hadoop run `run-d45e79bbbbc141029d204a77133d9e61` and A2-r4's ER run `run-53dbf126e1f5140cd9925dda63d3dabe` (`snapshot-2026-11-20`), with the staged Spark jar (sha256 `2497e6ca…79e3`, the `9c58624` build with the P15-WO-26 S3A fix) and the rendered configuration, run on the staged Apache Spark 3.5.9 for Scala 2.13 on EMR's YARN (P15-WO-24; stated deviation from EMR's own Spark 3.5.6/2.12). Values printed by `next_record.py` at HEAD `0150e59`; instance type from the Terraform output `emr_bounds.instance_type` (m6g.xlarge, as in the manifest).

Spark runtime files (verified against Apache sha512 and Maven sha1 on 2026-11-21; staged under `bounded-run/course/inputs/spark-runtime/`; the values below are exported in my terminal as `SC_SPARK_TGZ_SHA256`, `SC_HADOOP_AWS_SHA256`, `SC_AWS_SDK_BUNDLE_SHA256` and checked by `run-bounded-pipeline.sh` and again on the node):

- `spark-3.5.9-bin-hadoop3-scala2.13.tgz`: `0c14459a7fead2a4e2e6ce43086cf3f43cae7d61575e519b67ca9a8af49364c0`
- `hadoop-aws-3.3.4.jar`: `53f9ae03c681a30a50aa17524bd9790ab596b28481858e54efd989a826ed3a4a`
- `aws-java-sdk-bundle-1.12.262.jar`: `873fe7cf495126619997bec21c44de5d992544aea7e632fdc77adb1a0915bae5`

## My checks

- [x] Cost: one EMR execution of at most 2 x m6g.xlarge for at most 60 minutes (Spark step bound 840 s server-side), at most $0.39. Estimate $0.25, maximum $0.45.
- [x] The previous stages A1-r4 and A2-r4 SUCCEEDED; no change outside `docs/agent-runs/` and no apply since A1-r4.
- [x] A failure here means a full attempt-5 restart (condition C3).

Approved by: Kim Ngan Tran
Date: 2026-11-21
