---
description: Run a bounded ScholarChain data pipeline through approved scripts
argument-hint: <environment> <dataset-sample> <max-cost> <approval-record-path>
---

Route this run to the `deploy-engineer` subagent, which executes approved scripts only. The pipeline script `scripts/run-bounded-pipeline.sh` is authored by `infra-engineer`; if it is missing or lacks bounds, route authoring to `infra-engineer` and stop.

Arguments: $ARGUMENTS

Gates:

1. The human has approved a cost bound, dataset sample size, environment, and maximum EMR size in a record under `docs/agent-runs/**`. No bound, no run.
2. The script defaults to sample-sized, bounded inputs and refuses larger ones without a new approval. Large scale-out and unreviewed EMR changes are blocked by hooks and are human decisions.
3. Inputs are dataset manifest entries from `datasets/**` with versions recorded; outputs record provenance (dataset, version, input path, code SHA, counters).
4. `sbt check` passed at the recorded commit SHA; the tree is clean.
5. No deletion of raw or curated data. Failed runs are kept and reported.

After the run: require the report contract with counters, rejected-record counts, output paths, and cost evidence. Route defects to the owning module agent. Route experiments to `/experiment`, not here.
