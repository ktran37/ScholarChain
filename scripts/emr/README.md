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

The runtime bound is client-side (polling loop plus trap). SIGKILL of the script leaves the cluster running until
its single step ends. Server-side step timeout or idle auto-termination is a recorded follow-up (not added; the
CLI option was not verified).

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
