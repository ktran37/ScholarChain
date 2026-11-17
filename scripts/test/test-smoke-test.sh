#!/usr/bin/env bash
# Offline tests of scripts/smoke-test.sh (P12-R1-02, -03; P12-WO-02b item 21: the API token is read
# from Secrets Manager at run time, never printed, logged or put on a command line, and
# Authorization is redacted in every output). The fake curl plays the service and validates every
# POST /v1/query body against the contract that scripts/test/query-contract.sh reads from
# modules/services/.../app/QueryCommand.scala, so a body that QueryCommand.parse would reject (for
# example an `output` section without all three booleans) gets the same 400 here. The fake aws
# answers GetSecretValue from a fixture file.
set -euo pipefail
# shellcheck source=scripts/test/lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

setup_repo
cd "$REPO"
write_outputs
QC="${REAL_ROOT}/modules/services/src/main/scala/org/scholarchain/services/app/QueryCommand.scala"
bash "${TEST_LIB_DIR}/query-contract.sh" "$QC" >"${FAKE_DIR}/contract.json"

# The contract was really read from the Scala source (not empty, not a copy kept in this test).
jq -e '(.top | index("question") != null) and (.top | index("output") != null)
  and (.sections.output.bool_required | length > 0) and (.sections.retrieval.int_required | length > 0)
  and ([.sections[].allowed | length > 0] | all)' "${FAKE_DIR}/contract.json" >/dev/null ||
  fail "contract extraction from QueryCommand.scala is incomplete: $(cat "${FAKE_DIR}/contract.json")"
ok "request contract read from QueryCommand.scala: output requires $(jq -c .sections.output.bool_required "${FAKE_DIR}/contract.json")"

export FAKE_TOKEN="smoke-token-abcdef0123456789abcdef0123456789"
TOKEN_FIXTURE="${FAKE_DIR}/secret-string" # what the fake GetSecretValue returns
printf '%s\n' "$FAKE_TOKEN" >"$TOKEN_FIXTURE"
S=(bash scripts/smoke-test.sh --env course)
SECRET_ARN="$(jq -r .api_token_secret_arn "${FAKE_DIR}/outputs.json")"

# ---------------------------------------------------------------- positive path
out="${T}/smoke.out"
reset_fake_logs
run_ok "smoke test" "$out" "${S[@]}" --report-dir "${T}/report"
for s in "API token read into a mode-600 header file" "http redirect 301" "healthz UP" "readyz READY" "query qry-" \
  "evidence ev-coauthor-edge-" "with Idempotency-Replayed: true" "401 UNAUTHENTICATED" "smoke test passed"; do
  has "$out" "$s"
done
ok "all smoke steps pass against a service that enforces QueryCommand's contract"
[[ -f "${FAKE_DIR}/last-query.json" ]] || fail "no query body reached the fake service"
[[ "$(jq -r --slurpfile c "${FAKE_DIR}/contract.json" -f "${TEST_LIB_DIR}/query-validate.jq" "${FAKE_DIR}/last-query.json")" == OK ]] ||
  fail "the smoke query body breaks the QueryCommand contract: $(cat "${FAKE_DIR}/last-query.json")"
jq -e '.mode == "synchronous" and .retrieval == {graphLimit: 10, vectorLimit: 5, maxPathDepth: 2}
  and (.output | keys) == ["includeEvidence", "includeScores", "includeUncertainty"]' "${FAKE_DIR}/last-query.json" >/dev/null ||
  fail "unexpected smoke query body: $(cat "${FAKE_DIR}/last-query.json")"
ok "the smoke query is bounded (graphLimit 10, vectorLimit 5, maxPathDepth 2), synchronous, and sends all three output flags"
[[ "$(grep -c -- '--data-binary' "${FAKE_DIR}/curl.log")" == 3 ]] || fail "expected 3 POST requests (query, replay, unauth)"
ok "three POST /v1/query requests: query, replay with the same key and body, unauthenticated"
if grep -F "$FAKE_TOKEN" "${FAKE_DIR}/curl.log" "${FAKE_DIR}/aws.log" "$out" >/dev/null || grep -rF "$FAKE_TOKEN" "${T}/report" >/dev/null; then
  fail "the token appeared in curl's or aws's argv, the output or the report"
fi
ok "the token is never on a command line (curl, aws), in the output or in the report"
grep -q -- '--header @' "${FAKE_DIR}/curl.log" || fail "the token is not sent from a header file"
ok "the Authorization header comes from a temporary header file"
[[ "$(aws_calls)" == "secretsmanager get-secret-value --secret-id ${SECRET_ARN} --query SecretString --output text" ]] ||
  fail "AWS calls: $(aws_calls)"
ok "the only AWS call is GetSecretValue on the api-token entry named by the Terraform output (item 21)"
hasnt "$out" "111122223333"
ok "the output shows neither the entry ARN nor the account ID"

# ---------------------------------------------------------------- P12-R2-07: bash -x never shows the token
reset_fake_logs
rm -f "${FAKE_DIR}"/idem-*
out="${T}/smoke-xtrace.out"
run_ok "smoke test under bash -x" "$out" bash -x scripts/smoke-test.sh --env course --report-dir "${T}/report-x"
has "$out" "smoke test passed"
if grep -F "$FAKE_TOKEN" "$out" >/dev/null; then fail "bash -x printed the token"; fi
has "$out" "+ set +x"
ok "under bash -x the full trace never contains the token (set +x in the token subshell)"

# ---------------------------------------------------------------- P12-R2-01: deployment-role profile
reset_fake_logs
rm -f "${FAKE_DIR}"/idem-*
run_ok "smoke test with --deployer-profile" "${T}/smoke-profile.out" "${S[@]}" --deployer-profile scholarchain-deployer --report-dir "${T}/report-p"
[[ "$(aws_calls)" == "--profile scholarchain-deployer secretsmanager get-secret-value --secret-id ${SECRET_ARN} --query SecretString --output text" ]] ||
  fail "AWS calls: $(aws_calls)"
ok "with --deployer-profile the only AWS call is GetSecretValue on the api-token entry, under that profile"
rm -f "${FAKE_DIR}"/idem-*

# ---------------------------------------------------------------- the reviewer's failure (P12-R1-02)
# Same request with the pre-fix output section: the fake service answers like QueryCommand.parse.
jq -n '{question: "q", mode: "synchronous", output: {includeEvidence: true}}' >"${T}/prefix-body.json"
[[ "$(jq -r --slurpfile c "${FAKE_DIR}/contract.json" -f "${TEST_LIB_DIR}/query-validate.jq" "${T}/prefix-body.json")" == \
  '$.output.includeScores: is required' ]] || fail "the validator does not reproduce QueryCommand's 400 for a partial output section"
ok "a partial output section gets '\$.output.includeScores: is required' (QueryCommand.scala:261-269)"
jq -n '{question: "q", output: {includeEvidence: true, includeScores: false, includeUncertainty: true}, extra: 1}' >"${T}/extra.json"
[[ "$(jq -r --slurpfile c "${FAKE_DIR}/contract.json" -f "${TEST_LIB_DIR}/query-validate.jq" "${T}/extra.json")" == \
  "\$: unknown field 'extra'" ]] || fail "unknown top-level key accepted"
ok "unknown keys are refused at the top level, as QueryCommand does"

# ---------------------------------------------------------------- refusals before any request
reset_fake_logs
run_refused "no --env" "--env is required" bash scripts/smoke-test.sh
run_refused "unknown env" "unknown environment 'dev'" bash scripts/smoke-test.sh --env dev
run_refused "the removed --token-file option" "unknown argument: --token-file" "${S[@]}" --token-file /tmp/x
run_refused "--secret-id that is not an ARN" "--secret-id must be a Secrets Manager secret ARN" "${S[@]}" --secret-id api-token
run_refused "base URL not CloudFront" "--base-url must be https://<id>.cloudfront.net" "${S[@]}" --base-url http://example.com
run_refused "max-seconds out of range" "--max-seconds must be 1..99" "${S[@]}" --max-seconds 0
[[ ! -s "${FAKE_DIR}/curl.log" && ! -s "${FAKE_DIR}/aws.log" ]] || fail "a refusal sent a request or called AWS"
ok "no input refusal sent any request or AWS call"

# ---------------------------------------------------------------- token from Secrets Manager (item 21)
rm -f "$TOKEN_FIXTURE"
run_refused "entry not readable" "cannot read the api-token secret (no GetSecretValue permission, no credentials, or no such secret; CLI error not shown)" "${S[@]}"
hasnt "${T}/refused.out" "ResourceNotFoundException"
ok "the CLI error text (which could carry the account ID) is not shown"
: >"$TOKEN_FIXTURE"
run_refused "empty value" "the api-token secret has no value yet" "${S[@]}"
printf '%s\n' "short-token with spaces-0123456789abcdef0123" >"$TOKEN_FIXTURE"
run_refused "malformed value" "is not a well-formed token" "${S[@]}"
hasnt "${T}/refused.out" "with spaces"
ok "a malformed value is refused without showing it"
printf 'x%.0s' {1..20} >"$TOKEN_FIXTURE"
run_refused "value shorter than 32 characters" "is not a well-formed token" "${S[@]}"
[[ ! -s "${FAKE_DIR}/curl.log" ]] || fail "a token refusal sent a request"
ok "no request is sent without a usable token"
printf '%s\n' "wrong-token-but-well-formed-0123456789abcdef" >"$TOKEN_FIXTURE"
run_refused "wrong token" "query: HTTP 401, expected 200" "${S[@]}"

# A misbehaving origin echoes the Authorization header in a 400 body and a response header.
printf '%s\n' "$FAKE_TOKEN" >"$TOKEN_FIXTURE"
rm -f "${FAKE_DIR}"/idem-*
touch "${FAKE_DIR}/echo-auth"
run_refused "origin echoes Authorization" "query: HTTP 400, expected 200" "${S[@]}" --report-dir "${T}/report-echo"
hasnt "${T}/refused.out" "$FAKE_TOKEN"
has "${T}/refused.out" "Authorization: <redacted>"
if grep -rF "$FAKE_TOKEN" "${T}/report-echo" >/dev/null; then fail "a saved response still holds the token"; fi
grep -rq "authorization: <redacted>" "${T}/report-echo" || fail "the saved response header was not redacted"
ok "Authorization is redacted in the printed body and in the saved responses (item 21)"
rm -f "${FAKE_DIR}/echo-auth" "${FAKE_DIR}"/idem-*

# ---------------------------------------------------------------- failing service behaviour
reset_fake_logs
echo '{"status":"NOT_READY","checks":[{"name":"graph","ok":false,"required":true}],"traceId":"t","requestId":"r"}' >"${FAKE_DIR}/readyz.json"
echo 503 >"${FAKE_DIR}/readyz-status"
run_refused "readyz NOT_READY" "readyz: HTTP 503, expected 200" "${S[@]}"
has "${T}/refused.out" "NOT_READY"
ok "a 503 readiness body is shown on failure"
rm -f "${FAKE_DIR}/readyz.json" "${FAKE_DIR}/readyz-status"

jq -n '{queryId: "qry-17633000000001a2b3c4d5e6f7a8b", mode: "synchronous", answer: {summary: "", researchers: []},
  claims: [{claimId: "claim-1", text: "withheld", evidenceIds: [], verificationStatus: "UNSUPPORTED"}], links: {}, provenance: {}}' \
  >"${FAKE_DIR}/answer.json"
run_refused "answer without evidence" "returned no claim with an evidence ID" "${S[@]}"
jq -n '{queryId: "q-1", claims: [{evidenceIds: ["ev-coauthor-edge-0123456789abcdef0123456789abcdef"]}]}' >"${FAKE_DIR}/answer.json"
run_refused "answer without a qry- queryId" "has no qry- queryId" "${S[@]}"
rm -f "${FAKE_DIR}/answer.json" "${FAKE_DIR}"/idem-*

touch "${FAKE_DIR}/no-replay-header"
run_refused "replay without Idempotency-Replayed" "replay lacks Idempotency-Replayed: true" "${S[@]}"
rm -f "${FAKE_DIR}/no-replay-header" "${FAKE_DIR}"/idem-*

echo '{"error":"UNAUTHENTICATED","message":"no"}' >"${FAKE_DIR}/unauth-body.json"
run_refused "401 without the full error contract" "401 body does not follow the error contract" "${S[@]}"
rm -f "${FAKE_DIR}/unauth-body.json" "${FAKE_DIR}"/idem-*

echo "PASS: ${PASS} checks (scripts/smoke-test.sh; offline, fakes only)"
