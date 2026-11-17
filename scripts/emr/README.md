# scripts/emr

Support files for `scripts/run-bounded-pipeline.sh` (owner: infra-engineer).

## Approval record format

`--execute` requires a human-written record passed with `--approval-record`. This script never writes it.

Location and file rules (all enforced before any AWS call):

- a regular file, not a symlink, non-empty;
- canonical path inside `<repo>/docs/agent-runs/`;
- basename matches `^human-gate[^/]*\.md$`;
- tracked by git (`git ls-files --error-unmatch`), so the record is reviewable history.

Content: one `key: value` per line (first match wins).

```text
approval: bounded-pipeline-run
environment: dev
max-instances: 2
max-minutes: 30
instance-type: m5.xlarge
estimated-cost-usd: 5
max-cost-usd: 10
```

- `environment` must equal `--env`; `max-instances` and `max-minutes` must be at least the CLI values;
  `instance-type` must equal `--instance-type`.
- `estimated-cost-usd` and `max-cost-usd` must be numeric and `estimated-cost-usd <= max-cost-usd`,
  otherwise the script refuses. Both are printed. The script holds no price table and does not compute cost;
  the numbers are the human's.
- Hard caps in the script (3 instances, 60 minutes) apply regardless of the record.

## Limits

Server-side bounds (hold after a SIGKILL of the script or a lost network; review finding P11-R1-16):

- step timeout: the single step is a `command-runner.jar` step running
  `timeout --kill-after=60 <step seconds> bash -c <copy jar to the master; exec hadoop jar ...>` with
  `ActionOnFailure=TERMINATE_CLUSTER`. `--step-timeout-minutes` (1..max-minutes - 1) sets it; the default is
  max-minutes - 10 when max-minutes > 10, else max-minutes - 1.
- idle auto-termination: `--auto-termination-policy IdleTimeout=min(600, max-minutes*60)` plus `--auto-terminate`.
- fail closed: an EMR release below `emr-6.14.0` is refused in every mode; after `create-cluster` the script reads
  back `get-auto-termination-policy`, `Cluster.AutoTerminate` and the step `Args`, and terminates the cluster it
  created if any of them differs from the plan.
- tags `BoundMaxMinutes`, `BoundStepTimeoutMinutes`, `BoundDeadlineUtc` are set for a future server-side reaper.

The `--max-minutes` wall-clock bound stays client-side (polling loop plus trap). Not covered server-side:
provisioning and bootstrapping before the step starts, and anything a Terraform-managed reaper would add (Phase 12).

Offline test (no AWS call): `bash scripts/emr/test-run-bounded-pipeline.sh`.

## Spark step (Phase 6): `scripts/run-bounded-spark.sh`

A sibling script, not a mode of `run-bounded-pipeline.sh`. It is dry-run by default (no AWS call) and
needs explicit `--account`, `--region`, `--max-instances`, `--instance-type`, `--max-minutes`,
`--step-timeout-minutes` and `--max-cost-usd` (no defaults). `--execute` requires the approval record
at exactly `docs/agent-runs/phase-06/human-gate-emr-spark-run.md`, committed and unchanged from HEAD,
with the keys `approval: bounded-emr-spark-run`, `account`, `region`, `environment`, `max-instances`,
`instance-type`, `max-minutes`, `estimated-cost-usd` and `max-cost-usd`, each exactly once. The
full format is in the script header (`--help`). The Spark step runs `spark-submit` under `timeout`
(server-side step timeout). `--main-class` is a required argument with no default. The cluster
entry point is `org.scholarchain.spark.SparkAnalyticsMain`, which takes the master from spark-submit
and reads config documents through the Hadoop file system, so `--config-arg-form local` (copied to
the master first) and `--config-arg-form s3` both work. The output root must be empty. The run manifest is copied to a new
local evidence directory. Offline test: `bash scripts/emr/test-run-bounded-spark.sh`.

## Local timeout regression check

Run `bash scripts/emr/test-timeout-cleanup.sh` to check the timeout branch with a shell AWS double
(no network or cloud resources). A successful termination waiter confirms cleanup; a failed waiter
leaves termination unconfirmed and the EXIT handler retries the termination request.
