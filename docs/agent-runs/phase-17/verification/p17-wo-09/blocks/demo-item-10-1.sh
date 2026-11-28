jq -c ".jobs[] | select(.job==\"components\" or .job==\"bridges\") | [.job, .counters]" docs/agent-runs/phase-15/verification/experiments/p15-b3-spark-50k/raw-run-01/spark/_run-manifest.json
