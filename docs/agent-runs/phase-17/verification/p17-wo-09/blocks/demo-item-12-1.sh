jq -c '.[] | select(.step=="run" or (.step|startswith("neptune#"))) | {step,status,updatedAt,detail}' docs/agent-runs/phase-15/verification/b4-rerun/ledger-after-pass-2.redacted.json
