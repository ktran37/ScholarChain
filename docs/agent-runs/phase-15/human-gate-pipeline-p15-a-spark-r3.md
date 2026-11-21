# Phase 15 pipeline approval: Experiment A attempt 3, stage 3 (Spark step on Apache Spark 3.5.9/2.13, fixed capacity)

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

The Spark step of Experiment A, attempt 3 (`experiments/p15-a3-spark-10k-r3/manifest.json`: `--no-hadoop --run-spark`, `--attempt 3`), on A1-r3's Hadoop run `run-f206576961cfa2f0fbbafc426157d10e` and A2-r3's ER run `run-e06d31b74485315db4f459296a87d30f` (`snapshot-2026-11-20`), with the staged Spark jar, the rendered `config/application.conf` (sha256 `0a858fbf…f4be71`) and `config/spark-analytics.conf` (`81e11a01…6ed6d`), run on the staged Apache Spark 3.5.9 for Scala 2.13 on EMR's YARN (P15-WO-24; stated deviation from EMR's own Spark 3.5.6/2.12).

Spark runtime files (verified against Apache sha512 and Maven sha1 on 2026-11-21; staged under `bounded-run/course/inputs/spark-runtime/`; the values below are exported in my terminal as `SC_SPARK_TGZ_SHA256`, `SC_HADOOP_AWS_SHA256`, `SC_AWS_SDK_BUNDLE_SHA256` and checked by `run-bounded-pipeline.sh` and again on the node):

- `spark-3.5.9-bin-hadoop3-scala2.13.tgz`: `0c14459a7fead2a4e2e6ce43086cf3f43cae7d61575e519b67ca9a8af49364c0`
- `hadoop-aws-3.3.4.jar`: `53f9ae03c681a30a50aa17524bd9790ab596b28481858e54efd989a826ed3a4a`
- `aws-java-sdk-bundle-1.12.262.jar`: `873fe7cf495126619997bec21c44de5d992544aea7e632fdc77adb1a0915bae5`

## My checks

- [x] Cost: one EMR execution of at most 2 x m6g.xlarge for at most 60 minutes (Spark step bound 840 s server-side), at most $0.39. Estimate $0.25, maximum $0.45.
- [x] The $0 local probe of this Spark runtime with our jar passed (exit 0, `complete:`, no Scala linkage error).
- [x] Time box (2026-11-21): if this stage fails on YARN or S3 wiring, Spark-on-EMR stops for today; C and F, then teardown.
- [x] A failure here means a full attempt-4 restart (condition C3).

Approved by:Kim Ngan Tran
Date:2026-11-21
