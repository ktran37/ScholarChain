jq -c 'select(.queryRef=="p01") | [.question, .explain.graphCalls, .explain.versions.graphRunId]' docs/agent-runs/phase-15/verification/experiments/p15-e-retrieval-modes-r2/queries.jsonl
