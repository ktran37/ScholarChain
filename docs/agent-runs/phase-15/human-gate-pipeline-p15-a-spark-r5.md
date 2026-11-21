# Phase 15 pipeline approval: Experiment A attempt 5, stage 3 (Spark step on Apache Spark 3.5.9/2.13, fixed capacity)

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

The Spark step of Experiment A, attempt 5 (`experiments/p15-a3-spark-10k-r5/manifest.json`: `--no-hadoop --run-spark`, `--attempt 5`), on A1-r5's Hadoop run `run-ffb7ec3c87d530292ca763cd9bc0b418` and A2-r5's ER run (`snapshot-2026-11-20`), with the staged Spark jar (sha256 `2497e6ca…79e3`, restaged after deploy 5) and the rendered configuration, on the staged Apache Spark 3.5.9 for Scala 2.13 on EMR's YARN, with the P15-WO-32 committer setting deployed in `a5be899`. It runs only after A2-r5 SUCCEEDED (`stage_run.py` checks the previous stage). Signed ahead of A2-r5's end to save a round trip; no value here depends on A2-r5's run ID.

Spark runtime files (verified against Apache sha512 and Maven sha1 on 2026-11-21; staged under `bounded-run/course/inputs/spark-runtime/`; exported in my terminal as `SC_SPARK_TGZ_SHA256`, `SC_HADOOP_AWS_SHA256`, `SC_AWS_SDK_BUNDLE_SHA256` and checked by `run-bounded-pipeline.sh` and again on the node):

- `spark-3.5.9-bin-hadoop3-scala2.13.tgz`: `0c14459a7fead2a4e2e6ce43086cf3f43cae7d61575e519b67ca9a8af49364c0`
- `hadoop-aws-3.3.4.jar`: `53f9ae03c681a30a50aa17524bd9790ab596b28481858e54efd989a826ed3a4a`
- `aws-java-sdk-bundle-1.12.262.jar`: `873fe7cf495126619997bec21c44de5d992544aea7e632fdc77adb1a0915bae5`

## My checks

- [x] Cost: one EMR execution of at most 2 x m6g.xlarge for at most 60 minutes (Spark step bound 840 s server-side), at most $0.39. Estimate $0.25, maximum $0.45.
- [x] A failure here means a full attempt-6 restart (condition C3).

Approved by: Kim Ngan Tran 
Date:2026-11-21
