jq -c 'select(.queryRef=="g04") | .evidence.semanticContext[0] | {evidenceType, sourceRecordId, textS3Uri}' docs/agent-runs/phase-15/verification/experiments/p15-e-retrieval-modes-r2/queries.jsonl
