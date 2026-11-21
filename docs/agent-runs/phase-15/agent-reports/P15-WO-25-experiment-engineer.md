# P15-WO-25 experiment-engineer report (condensed by the orchestrator, 2026-11-21)

STATUS DONE (replaces an earlier BLOCKED-ON EVIDENCE: the work order file appeared while the agent ran). No guard block, no AWS call, no sbt.

Files created (sha256):
- `experiments/p15-a1-hadoop-10k-r3/manifest.json` `1cf747fe800811d513d6713bdc38bdaded73daa19af3c05948f972437aafb4de`
- `experiments/p15-a2-er-10k-r3/manifest.json` `fda83cd9e9a7a5c8920e2e86b196c2ccd022e8ce7b026ee6bede7ad3037b8f2f`
- `experiments/p15-a3-spark-10k-r3/manifest.json` `689343a0a0ab733f7d921181e7cec2c015a1c2462d6e2b3ccf39e5c0732914d6`
- `experiments/p15-a4-loader-10k-r3/manifest.json` `c4362437e53a7e140ca28d21c5abff7af0bef61a1e1e791690ca7a05f80df8c4`
- `experiments/tests/test_retry_a_r3.py` (15 tests)

Files modified: `experiments/pipeline/stage_run.py` (`experiment-pipeline/3`; `SPARK_RUNTIME_PREFIX = "bounded-run/course/inputs/spark-runtime/"`; live Hadoop and Spark stages refuse up front if the approved script does not stage the runtime; a SUCCEEDED Spark stage is FAILED unless `inputs.checksumsSha256` holds at least one runtime key; runtime keys merged into `inputChecksums` and re-compared by the loader stage; new `stage-result.json` fields `stageInputChecksums`, `sparkRuntimeChecksums`), `experiments/tests/test_stages.py`, `experiments/tests/mutants.py` (M62-M66), `experiments/README.md` (runtime checksum bullet; the submitter profile line now says it assumes the role from the admin profile, no MFA condition).

Manifests: same diff pattern as r2 with `--attempt 3`, records `human-gate-pipeline-p15-a-hadoop-r3.md`, `-batch-p15-a-er-r3.md`, `-pipeline-p15-a-spark-r3.md`, `-batch-p15-a-loader-r3.md`; A3-r3 adds `resourceLimits.sparkRuntime` stating the deviation (Apache Spark 3.5.9/2.13 on EMR 7.12.0 YARN instead of EMR's 3.5.6/2.12); description, bounds, snapshot, capacity, vector cap unchanged; canonical and r2 manifests unchanged.

Tests: `experiments/tests/run_tests.sh --mutants`: "Ran 141 tests ... OK"; "mutants: 64; killed: 64"; M62-M66 (the new checks) killed by `test_retry_a_r3`; r2 tests unchanged and passing. All four r3 manifests pass the runner schema.

Risks: a FAILED stage still records no input checksums (`run-summary.json` only for SUCCEEDED; optional infra follow-up); no single-stage retry inside the attempt-3 chain; C's drafted record quotes git-sha `29e327a` and must quote the commit that holds this work; the redaction value-check false positive on `aws-calls.jsonl` is a follow-up after the experiments.

Commit order: ONE commit by path with P15-WO-24 (`infra/terraform/**`, `scripts/**`) and this work, BEFORE the plan; then plan, apply, stage the runtime objects, records (docs only), A1-r3; nothing outside `docs/agent-runs/` after A1-r3 starts.
