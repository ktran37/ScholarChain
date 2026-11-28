curl -s -H @"$AUTH" -H 'Content-Type: application/json' -H 'Idempotency-Key: sc-demo-1' "$BASE/v1/query" -o "$HOME/sc-demo/d1.json" -d '{"question": "Who are the coauthors of Randal E. Bryant between 1996 and 2009?", "constraints": {"yearFrom": 1996, "yearTo": 2009}, "retrieval": {"graphLimit": 10, "vectorLimit": 5, "maxPathDepth": 2}}'
jq -c '{summary: .answer.summary[0:90], claims: [.claims[] | [.claimId, .verificationStatus, .evidenceIds[0]]]}' "$HOME/sc-demo/d1.json"
QUERY_ID="$(jq -r .queryId "$HOME/sc-demo/d1.json")"
