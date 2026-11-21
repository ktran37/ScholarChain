# P15-WO-25 experiment-engineer: A attempt-3 manifests and the Spark-runtime input checks (live-day repair)

Owner: experiment-engineer. Routed 2026-11-21 on the human's decision "Fix Spark today" after P15-WO-23 (option (a)). infra-engineer is changing the Spark step in parallel (P15-WO-24: Apache Spark 3.5.9/2.13 tarball plus s3a jars staged under `bounded-run/<env>/inputs/spark-runtime/`, checked by `run-bounded-pipeline.sh` and recorded in `inputs.checksumsSha256`).

Task (offline; no AWS call, no sbt; only `experiments/**`):
1. `experiments/pipeline/stage_run.py`: make sure the Spark stage records and compares the new staged Spark-runtime objects' checksums like the other inputs (`inputChecksumRule`), and that the attempt-3 chain is accepted when everything is committed before A1-r3. Keep every other rule.
2. Add four ADDED retry manifests for attempt 3: `experiments/p15-a1-hadoop-10k-r3/`, `p15-a2-er-10k-r3/`, `p15-a3-spark-10k-r3/`, `p15-a4-loader-10k-r3/` (`--attempt 3`, outputDirs `target/experiments/<id>/raw-run-01`, chained `--previous`, new record names `human-gate-pipeline-p15-a-hadoop-r3.md`, `-batch-p15-a-er-r3.md`, `-pipeline-p15-a-spark-r3.md`, `-batch-p15-a-loader-r3.md`), same snapshot, bounds, vector cap. Canonical and r2 manifests unchanged. A3-r3's description may state the Spark runtime deviation if the schema allows; do not change bounds.
3. Update tests (the A r2 tests stay valid); run `experiments/tests/run_tests.sh --mutants`; show output.
4. Report per manifest path and sha256, the diff against the canonical, the records to sign, and the commit order with P15-WO-24 (one commit before the plan).

Also record, as a note in your report only (no code change): the redaction value-check false positive on `aws-calls.jsonl` (`a numeric string differs at /args[7]` even when the copy is byte-identical, A2 attempt 1) as a follow-up for after the experiments.

If the guard blocks a command, report it verbatim; never rephrase around it.
