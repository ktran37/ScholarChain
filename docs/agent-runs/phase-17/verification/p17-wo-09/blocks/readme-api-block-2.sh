BASE=http://127.0.0.1:8080
AUTH="$HOME/sc-demo/auth.header"
curl -s "$BASE/readyz"
ANSWER="$(curl -s -H @"$AUTH" -H 'Content-Type: application/json' -H 'Idempotency-Key: demo-1' "$BASE/v1/query" -d '{
  "question": "Who are the coauthors of Randal E. Bryant between 1996 and 2009?",
  "constraints": {"yearFrom": 1996, "yearTo": 2009},
  "retrieval": {"graphLimit": 10, "vectorLimit": 5, "maxPathDepth": 2}}')"
printf '%s\n' "$ANSWER"
QUERY_ID="$(printf '%s' "$ANSWER" | jq -r .queryId)"
EVIDENCE_ID="$(printf '%s' "$ANSWER" | jq -r '.claims[0].evidenceIds[0]')"
curl -s -H @"$AUTH" "$BASE/v1/evidence/$EVIDENCE_ID"
curl -s -H @"$AUTH" "$BASE/v1/queries/$QUERY_ID/evidence"
curl -s -H @"$AUTH" "$BASE/v1/explain/$QUERY_ID"
curl -s -H @"$AUTH" "$BASE/v1/graph/nodes/orcid%3A0000-0001-5024-6613/neighbors?limit=5"
