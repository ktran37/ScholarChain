# Phase 15 pipeline approval: Experiment B stage 3 (Spark step at about 50,000 works, managed capacity, B attempt 8)

approval: bounded-pipeline-run
environment: course
engine: workflow
capacity: managed
max-instances: 3
max-minutes: 150
instance-type: m6g.xlarge
estimated-cost-usd: 0.45
max-cost-usd: 0.99

## What this approves

The Spark step of Experiment B (`experiments/p15-b3-spark-50k/manifest.json`: `--stage spark`, `--attempt 8`, `snapshot-2026-11-25`).

- Inputs: B1's Hadoop run `run-fb73e366d857909a7316b4b8b876963d` (cluster `j-0744500PEJZB105IG3T`) and B2's ER run `run-70320120dbbc82d5f01fe64f4132241a` (155,402 decisions).
- Capacity: EMR managed scaling (primary 1 + on-demand core fleet 1 -> 2, at most 3 nodes, m6g.xlarge).
- Code: the staged Spark jar (sha256 `2497e6ca…79e3`, the same as the one at the `3bdbe31` deploy) and the rendered configuration (`config/application.conf`, `config/spark-analytics.conf`), Hadoop format `sequencefile`.
- Runtime: the staged Apache Spark 3.5.9 for Scala 2.13 on EMR's YARN, with the P15-WO-32 committer setting.
- Deployed commit `3bdbe31`. The pipeline state machine is unchanged since `a64c4ac`: Spark step bound 4,200 s, execution bound 8,940 s.
- It runs only after B2 SUCCEEDED (it did: `raw-run-02`, committed in `42ac30d`); `stage_run.py` checks the previous stage.
- Values printed by `next_record.py` at HEAD `42ac30d`. The instance type is from the Terraform output `emr_bounds.instance_type` (m6g.xlarge in B2's `stage-result.json`, `terraformOutputs`).

Spark runtime files (verified against Apache sha512 and Maven sha1 on 2026-11-21; staged under `bounded-run/course/inputs/spark-runtime/`). They are exported in my terminal as `SC_SPARK_TGZ_SHA256`, `SC_HADOOP_AWS_SHA256` and `SC_AWS_SDK_BUNDLE_SHA256`, and checked by `run-bounded-pipeline.sh` and again on the node:

- `spark-3.5.9-bin-hadoop3-scala2.13.tgz`: `0c14459a7fead2a4e2e6ce43086cf3f43cae7d61575e519b67ca9a8af49364c0`
- `hadoop-aws-3.3.4.jar`: `53f9ae03c681a30a50aa17524bd9790ab596b28481858e54efd989a826ed3a4a`
- `aws-java-sdk-bundle-1.12.262.jar`: `873fe7cf495126619997bec21c44de5d992544aea7e632fdc77adb1a0915bae5`

The K=5 candidate cap accepted in `human-gate-pipeline-p15-b-hadoop.md` carries through: B's graph is built from capped candidates and is not comparable one-for-one with A's.

## My checks

- [x] Cost: one EMR execution with managed capacity up to 3 x m6g.xlarge. The cluster lifetime is bounded server-side at 5,880 s (provision 840 + Spark Task 4,440 + terminate 600). At about $0.6050 per cluster-hour (`verification/public-pricing-2026-11-20.md`) that is at most $0.99. A3-r5 at about 10k works took 989 s end to end; B has about 4.5 times the works. Estimate $0.45; maximum $0.99 (= the manifest's `costBoundUsd`).
- [x] The Terraform output `emr_bounds.execution_timeout_seconds` is 8940 (in B2's `stage-result.json`, `terraformOutputs`), so `--pipeline-max-minutes 150` covers the worst case.
- [x] A fresh `aws login --profile scholarchain` right before `--execute`, so the session does not expire during the Spark step.
- [x] From B1 until B4 ends: no change outside `docs/agent-runs/` and no apply. A failure means a full B restart or an added retry manifest under stage_run's retry rule.
- [x] Running cost: the last reading was 1.79 USD. Not yet billed: B1 attempts 7 and 8 plus B2 attempts 7 and 8, at most 2.72 together. That gives at most 4.51 before this run. Adding B3 and B4 ($5.00) gives at most 9.51 USD, below $17.50 ($25 minus the 30 % reserve).

Approved by:Kim Ngan Tran
Date:2026-11-22
