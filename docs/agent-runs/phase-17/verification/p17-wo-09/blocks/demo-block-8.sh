curl -s -H @"$AUTH" "$BASE/v1/explain/$QUERY_ID" | jq -c '{plan: .plan.operations, stagesExecuted, graphTemplates, prompts: [.prompts[].id], verification: .verification.counts, hiddenReasoning}'
