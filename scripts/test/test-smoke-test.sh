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
# P10-LATE-01b: one authenticated GET /v1/graph/nodes/{id} for the answer's first researcher,
# percent-encoded, through the same CloudFront URL as every other check.
has "$out" "graph node orcid:0000-0002-1825-0097 (Researcher) fetched"
[[ "$(cat "${FAKE_DIR}/graph-node-paths")" == "orcid%3A0000-0002-1825-0097" ]] ||
  fail "expected one graph node request for orcid%3A0000-0002-1825-0097, got: $(cat "${FAKE_DIR}/graph-node-paths" 2>/dev/null)"
graph_req="$(grep -F -- "/v1/graph/" "${FAKE_DIR}/curl.log" || true)"
[[ "$(grep -c . <<<"$graph_req")" == 1 && "$graph_req" == *"--request GET "* && "$graph_req" == *" --header @"* &&
  "$graph_req" == *" https://d1234abcd.cloudfront.net/v1/graph/nodes/orcid%3A0000-0002-1825-0097" ]] ||
  fail "the graph request is not one authenticated GET through the CloudFront URL: ${graph_req}"
[[ "$(line_in "$out" "graph node orcid:")" -gt "$(line_in "$out" "evidence ev-coauthor-edge-")" ]] || fail "the graph check must come after the evidence check"
ok "P10-LATE-01b: the smoke test fetches the answer's first researcher from /v1/graph/nodes/{id} (authenticated, percent-encoded, CloudFront URL) and keeps its other checks"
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

# P10-LATE-01b: the graph route check fails loudly when the request does not reach the graph
# service (the API service, role api, answers 404 ROUTE_NOT_FOUND), when the node body is not the
# researcher, and when the answer names no researcher.
touch "${FAKE_DIR}/graph-route-missing"
run_refused "graph route not served (misrouted to the API service)" "graph-node: HTTP 404, expected 200" "${S[@]}"
has "${T}/refused.out" "ROUTE_NOT_FOUND"
rm -f "${FAKE_DIR}/graph-route-missing" "${FAKE_DIR}"/idem-*
jq -n '{nodeId: "orcid:0000-0002-1825-0097", label: "Work", properties: {}, runId: null, links: {neighbors: "/x"}}' >"${FAKE_DIR}/graph-node.json"
run_refused "graph node is not a Researcher" "graph-node: the 200 body is not the node orcid:0000-0002-1825-0097 with label Researcher" "${S[@]}"
rm -f "${FAKE_DIR}/graph-node.json" "${FAKE_DIR}"/idem-*
jq -n '{queryId: "qry-17633000000001a2b3c4d5e6f7a8b", mode: "synchronous", answer: {summary: "s", researchers: []},
  claims: [{claimId: "claim-1", evidenceIds: ["ev-coauthor-edge-0123456789abcdef0123456789abcdef"]}], links: {}, provenance: {}}' >"${FAKE_DIR}/answer.json"
run_refused "answer names no researcher" "names no researcher (answer.researchers[].researcherId); the graph route check needs one" "${S[@]}"
rm -f "${FAKE_DIR}/answer.json" "${FAKE_DIR}"/idem-*
ok "P10-LATE-01b: a misrouted graph request, a non-Researcher node body and an answer without a researcher each fail the smoke test"

touch "${FAKE_DIR}/no-replay-header"
run_refused "replay without Idempotency-Replayed" "replay lacks Idempotency-Replayed: true" "${S[@]}"
rm -f "${FAKE_DIR}/no-replay-header" "${FAKE_DIR}"/idem-*

echo '{"error":"UNAUTHENTICATED","message":"no"}' >"${FAKE_DIR}/unauth-body.json"
run_refused "401 without the full error contract" "401 body does not follow the error contract" "${S[@]}"
rm -f "${FAKE_DIR}/unauth-body.json" "${FAKE_DIR}"/idem-*

# ---------------------------------------------------------------- P13B-B6 R6-05: 202 hand-off, then poll the job
# A deployed synchronous query not answered within operations.synchronousDeadlineMs answers 202
# (mode "asynchronous") and keeps running as its job; the smoke test polls GET /v1/jobs/{jobId}
# (bounded by --job-max-seconds) and reads GET /v1/jobs/{jobId}/result.
# P14-WO-07: the fake's 202 mode is the ResponseMode.ASYNC wire value read from QueryCommand.scala
# (the 202 body's "mode" is ResponseMode.ASYNC.wire, api/Views.scala), not a copy kept in the test,
# so the fake cannot drift from the API again (it used to answer "async").
VIEWS="${REAL_ROOT}/modules/services/src/main/scala/org/scholarchain/services/api/Views.scala"
sed -n 's/.*case ASYNC extends ResponseMode("\([^"]*\)").*/\1/p' "$QC" >"${FAKE_DIR}/async-mode"
[[ "$(cat "${FAKE_DIR}/async-mode")" == asynchronous ]] ||
  fail "QueryCommand.scala ResponseMode.ASYNC wire value is '$(cat "${FAKE_DIR}/async-mode")', not the documented 'asynchronous' (docs/rest-api.md section 6)"
grep -qF '"mode" -> ResponseMode.ASYNC.wire' "$VIEWS" || fail "api/Views.scala no longer writes the 202 mode as ResponseMode.ASYNC.wire"
ok "202 hand-off mode read from QueryCommand.scala: $(cat "${FAKE_DIR}/async-mode") (api/Views.scala writes ResponseMode.ASYNC.wire)"
JOB="job-17633000000001a2b3c4d5e6f7a8b"
async_reset() { rm -f "${FAKE_DIR}"/{async,async-body.json,no-location,job-states,job-polls,job-done,job-error.json,job-other-id,result.json} "${FAKE_DIR}"/idem-*; }
async_reset
touch "${FAKE_DIR}/async"
reset_fake_logs
out="${T}/smoke-async.out"
run_ok "202 hand-off" "$out" "${S[@]}" --report-dir "${T}/report-async"
for s in "query qry-17633000000001a2b3c4d5e6f7a8b handed off (202, mode asynchronous, status RUNNING); polling job ${JOB} every 3 s, at most 140 polls and 420 s" \
  "job ${JOB} state=RUNNING poll=1/140" "job ${JOB} state=SUCCEEDED poll=2/140" "job ${JOB} SUCCEEDED after 2 polls" \
  "query qry-17633000000001a2b3c4d5e6f7a8b; first evidence ev-coauthor-edge-" "evidence ev-coauthor-edge-" \
  "with Idempotency-Replayed: true" "401 UNAUTHENTICATED" "smoke test passed"; do
  has "$out" "$s"
done
[[ "$(grep -c -- "https://d1234abcd.cloudfront.net/v1/jobs/${JOB}\$" "${FAKE_DIR}/curl.log")" == 2 &&
  "$(grep -c -- "https://d1234abcd.cloudfront.net/v1/jobs/${JOB}/result\$" "${FAKE_DIR}/curl.log")" == 1 ]] ||
  fail "job requests: $(grep -- /v1/jobs "${FAKE_DIR}/curl.log")"
[[ "$(grep -c . "${FAKE_DIR}/sleep.log")" == 1 && "$(cat "${FAKE_DIR}/sleep.log")" == 3 ]] || fail "sleeps: $(cat "${FAKE_DIR}/sleep.log")"
[[ "$(grep -c -- '--data-binary' "${FAKE_DIR}/curl.log")" == 3 ]] || fail "expected 3 POST requests (query, replay, unauth)"
if grep -F "$FAKE_TOKEN" "${FAKE_DIR}/curl.log" "$out" >/dev/null || grep -rF "$FAKE_TOKEN" "${T}/report-async" >/dev/null; then
  fail "the token appeared in curl's argv, the output or the report (hand-off path)"
fi
grep -q 'GET.*--header @' "${FAKE_DIR}/curl.log" || fail "the job polls do not send the token from the header file"
[[ -f "${T}/report-async/job.body" && -f "${T}/report-async/result.body" ]] || fail "the job and result responses are not saved"
ok "202 hand-off: the job is polled every 3 s until SUCCEEDED (2 polls, 1 sleep), the answer comes from /v1/jobs/{jobId}/result, and evidence, replay and the 401 path follow; the token stays off argv and out of the report"

# A longer job: QUEUED, RUNNING, RUNNING, then SUCCEEDED.
async_reset
touch "${FAKE_DIR}/async"
printf 'QUEUED\nRUNNING\nRUNNING\nSUCCEEDED\n' >"${FAKE_DIR}/job-states"
reset_fake_logs
run_ok "202 hand-off, 4 polls" "${T}/smoke-async-4.out" "${S[@]}" --report-dir "${T}/report-async-4"
has "${T}/smoke-async-4.out" "job ${JOB} SUCCEEDED after 4 polls"
[[ "$(grep -c . "${FAKE_DIR}/sleep.log")" == 3 ]] || fail "sleeps: $(cat "${FAKE_DIR}/sleep.log")"
ok "QUEUED and RUNNING keep polling; each poll but the last is followed by one 3 s sleep"

# The bound: a job that never finishes. --job-max-seconds 7 gives ceil(7 / 3) = 3 polls.
async_reset
touch "${FAKE_DIR}/async"
echo RUNNING >"${FAKE_DIR}/job-states"
reset_fake_logs
run_refused "job never finishes (--job-max-seconds 7)" "job ${JOB} is still RUNNING after 3 polls (--job-max-seconds 7); stopped waiting (the job runs on to its own deadline)" \
  "${S[@]}" --job-max-seconds 7
[[ "$(grep -c -- "/v1/jobs/${JOB}\$" "${FAKE_DIR}/curl.log")" == 3 && "$(grep -c . "${FAKE_DIR}/sleep.log")" == 2 ]] ||
  fail "bounded wait: $(grep -c -- /v1/jobs "${FAKE_DIR}/curl.log") job requests, $(grep -c . "${FAKE_DIR}/sleep.log") sleeps"
if grep -q -- '/result' "${FAKE_DIR}/curl.log"; then fail "the result was requested for an unfinished job"; fi
async_reset
touch "${FAKE_DIR}/async"
echo RUNNING >"${FAKE_DIR}/job-states"
reset_fake_logs
run_refused "job never finishes (default bound)" "is still RUNNING after 140 polls (--job-max-seconds 420)" "${S[@]}"
[[ "$(grep -c -- "/v1/jobs/${JOB}\$" "${FAKE_DIR}/curl.log")" == 140 ]] || fail "default bound: $(grep -c -- /v1/jobs "${FAKE_DIR}/curl.log") job requests"
ok "the job wait is bounded: ceil(--job-max-seconds / 3) polls (140 by default: the 360 s deployed job deadline plus 60 s, R8-02), then the script stops waiting and fails"
# P13B-R8-02: the help states the default and the deployed job deadline it covers.
run_ok "help" "${T}/smoke-help.out" bash scripts/smoke-test.sh --help
has "${T}/smoke-help.out" "--job-max-seconds (1..900, default 420)"
has "${T}/smoke-help.out" "3 x SCHOLARCHAIN_MODELS_REQUEST_TIMEOUT_MS 120000)) = 360 s, plus a"
hasnt "${T}/smoke-help.out" "= 60 s, plus margin"
ok "R8-02: --help gives the 420 s default and the 360 s deployed job deadline it covers"

# A job that ends without an answer fails with the job's error code.
for st in FAILED TIMED_OUT CANCELLED; do
  async_reset
  touch "${FAKE_DIR}/async"
  printf 'RUNNING\n%s\n' "$st" >"${FAKE_DIR}/job-states"
  echo '{"code":"MODEL_UNAVAILABLE","message":"the model provider is unavailable"}' >"${FAKE_DIR}/job-error.json"
  run_refused "job ends ${st}" "job ${JOB} ended ${st}: MODEL_UNAVAILABLE: the model provider is unavailable" "${S[@]}"
done
async_reset
touch "${FAKE_DIR}/async"
echo PAUSED >"${FAKE_DIR}/job-states"
run_refused "job in an unknown state" "job ${JOB}: unknown state 'PAUSED'" "${S[@]}"

# The 202 must follow the hand-off contract (api/Views.scala:23-36).
async_reset
touch "${FAKE_DIR}/async"
# P14-WO-07: the mode is exactly the documented "asynchronous" (docs/rest-api.md section 6;
# QueryCommand.scala ResponseMode.ASYNC); the short "async" the script used to require is refused,
# as are "synchronous" and a case variant. The contract failure names "asynchronous".
HANDOFF_MSG='the 202 body does not follow the hand-off contract {queryId, mode: "asynchronous", jobId, status, statusUrl: /v1/jobs/<jobId>}'
for m in async synchronous ASYNCHRONOUS; do
  jq -nc --arg j "$JOB" --arg m "$m" '{queryId: "qry-17633000000001a2b3c4d5e6f7a8b", mode: $m, jobId: $j, status: "RUNNING", statusUrl: ("/v1/jobs/" + $j)}' >"${FAKE_DIR}/async-body.json"
  rm -f "${FAKE_DIR}"/idem-*
  run_refused "202 with mode ${m}" "$HANDOFF_MSG" "${S[@]}"
done
jq -nc --arg j "$JOB" '{queryId: "qry-17633000000001a2b3c4d5e6f7a8b", jobId: $j, status: "RUNNING", statusUrl: ("/v1/jobs/" + $j)}' >"${FAKE_DIR}/async-body.json"
rm -f "${FAKE_DIR}"/idem-*
run_refused "202 without mode" "$HANDOFF_MSG" "${S[@]}"
# The same body with mode "asynchronous" (the live Phase 14 202 body, target/smoke/course-20261119T124307Z/query.body,
# with this test's IDs) is accepted and followed to the job's result.
async_reset
touch "${FAKE_DIR}/async"
jq -nc --arg j "$JOB" '{queryId: "qry-17633000000001a2b3c4d5e6f7a8b", mode: "asynchronous", jobId: $j, status: "RUNNING", statusUrl: ("/v1/jobs/" + $j)}' >"${FAKE_DIR}/async-body.json"
reset_fake_logs
run_ok "202 with mode asynchronous" "${T}/smoke-async-mode.out" "${S[@]}" --report-dir "${T}/report-async-mode"
has "${T}/smoke-async-mode.out" "handed off (202, mode asynchronous, status RUNNING)"
has "${T}/smoke-async-mode.out" "job ${JOB} SUCCEEDED after 2 polls"
has "${T}/smoke-async-mode.out" "smoke test passed"
jq -e '.mode == "asynchronous"' "${T}/report-async-mode/query.body" >/dev/null || fail "the saved 202 body is not the asynchronous one: $(cat "${T}/report-async-mode/query.body")"
ok "P14-WO-07: a 202 with mode \"asynchronous\" is followed to its result; \"async\", \"synchronous\", \"ASYNCHRONOUS\" and a missing mode fail the hand-off contract"
async_reset
touch "${FAKE_DIR}/async"
jq -nc --arg j "$JOB" '{queryId: "qry-17633000000001a2b3c4d5e6f7a8b", mode: "asynchronous", jobId: $j, status: "RUNNING", statusUrl: "/v1/jobs/other"}' >"${FAKE_DIR}/async-body.json"
rm -f "${FAKE_DIR}"/idem-*
run_refused "202 with another statusUrl" "$HANDOFF_MSG" "${S[@]}"
jq -nc '{queryId: "qry-17633000000001a2b3c4d5e6f7a8b", mode: "asynchronous", jobId: "job-00000000other", status: "RUNNING", statusUrl: "/v1/jobs/job-00000000other"}' >"${FAKE_DIR}/async-body.json"
rm -f "${FAKE_DIR}"/idem-*
run_refused "202 for another query's job" "the 202 jobId is not the job of queryId qry-17633000000001a2b3c4d5e6f7a8b" "${S[@]}"
jq -nc '{queryId: "q-1", mode: "asynchronous", jobId: "job-1", status: "RUNNING", statusUrl: "/v1/jobs/job-1"}' >"${FAKE_DIR}/async-body.json"
rm -f "${FAKE_DIR}"/idem-*
run_refused "202 without a qry- queryId" "the 202 body has no qry- queryId" "${S[@]}"
async_reset
touch "${FAKE_DIR}/async" "${FAKE_DIR}/no-location"
run_refused "202 without Location" "the 202 lacks Location: /v1/jobs/${JOB}" "${S[@]}"
async_reset
touch "${FAKE_DIR}/async" "${FAKE_DIR}/job-other-id"
run_refused "job response for another job" "job: the response names another job" "${S[@]}"
ok "a 202 that breaks the hand-off contract (mode, statusUrl, jobId of the queryId, qry- queryId, Location) or a job response for another job fails"

# The result must be the handed-off query's answer, with evidence.
async_reset
touch "${FAKE_DIR}/async"
default_job_answer() { jq -nc '{queryId: "qry-17633000000001a2b3c4d5e6f7a8b", claims: [{evidenceIds: []}]}'; }
default_job_answer >"${FAKE_DIR}/answer.json"
run_refused "job result without evidence" "returned no claim with an evidence ID" "${S[@]}"
rm -f "${FAKE_DIR}/answer.json"
async_reset
touch "${FAKE_DIR}/async"
jq -nc '{queryId: "qry-99999999999990000000000000000000", claims: [{evidenceIds: ["ev-coauthor-edge-0123456789abcdef0123456789abcdef"]}]}' >"${FAKE_DIR}/result.json"
run_refused "job result for another query" "the job result is for query qry-99999999999990000000000000000000, not the handed-off qry-17633000000001a2b3c4d5e6f7a8b" "${S[@]}"
async_reset
ok "the job result is checked like a 200 answer"

run_refused "--job-max-seconds 0" "--job-max-seconds must be 1..900" "${S[@]}" --job-max-seconds 0
run_refused "--job-max-seconds 901" "--job-max-seconds must be 1..900" "${S[@]}" --job-max-seconds 901
run_refused "--job-max-seconds not a number" "--job-max-seconds must be 1..900" "${S[@]}" --job-max-seconds 1m
async_reset

# ---------------------------------------------------------------- local target (D10)
# The token file is a copy of the shipped placeholder, outside the repository, with the placeholder
# line replaced (modules/services/local/api-token.example, steps 1-3).
EXAMPLE="${REAL_ROOT}/modules/services/local/api-token.example"
LTOK="${T}/local-token"
sed "s/^REPLACE_WITH.*/${FAKE_TOKEN}/" "$EXAMPLE" >"$LTOK"
grep -q '^#' "$LTOK" || fail "the local token fixture lost the example's comment lines"
L=(bash scripts/smoke-test.sh --local-base-url http://127.0.0.1:18080 --local-token-file "$LTOK")
BRYANT=(--question "Who are the coauthors of Randal E. Bryant between 1996 and 2009?" --year-from 1996 --year-to 2009 --no-topic)
rm -f "${FAKE_DIR}"/idem-* "${FAKE_DIR}/terraform.log"
reset_fake_logs
out="${T}/smoke-local.out"
run_ok "local target" "$out" "${L[@]}" "${BRYANT[@]}" --report-dir "${T}/report-local"
for s in "target local; base URL http://127.0.0.1:18080" "API token read from the local token file into a mode-600 header file" \
  "SKIPPED for the local target" "healthz UP" "readyz READY" "query qry-" "evidence ev-coauthor-edge-" \
  "with Idempotency-Replayed: true" "401 UNAUTHENTICATED" "smoke test passed against http://127.0.0.1:18080"; do
  has "$out" "$s"
done
ok "local target: every step passes against http://127.0.0.1:<port>; the CloudFront redirect step is reported SKIPPED"
[[ ! -s "${FAKE_DIR}/aws.log" && ! -s "${FAKE_DIR}/terraform.log" ]] || fail "the local target called aws or terraform: $(aws_calls) $(tf_calls)"
ok "the local target makes no AWS and no Terraform call"
if grep -F "$FAKE_TOKEN" "${FAKE_DIR}/curl.log" "$out" >/dev/null || grep -rF "$FAKE_TOKEN" "${T}/report-local" >/dev/null; then
  fail "the local token appeared in curl's argv, the output or the report"
fi
grep -q -- '--header @' "${FAKE_DIR}/curl.log" || fail "the local token is not sent from a header file"
ok "the local token is sent from a header file and is never on a command line, in the output or in the report"
jq -e '.question == "Who are the coauthors of Randal E. Bryant between 1996 and 2009?"
  and .constraints == {yearFrom: 1996, yearTo: 2009} and .retrieval == {graphLimit: 10, vectorLimit: 5, maxPathDepth: 2}' \
  "${FAKE_DIR}/last-query.json" >/dev/null || fail "local query body: $(cat "${FAKE_DIR}/last-query.json")"
[[ "$(jq -r --slurpfile c "${FAKE_DIR}/contract.json" -f "${TEST_LIB_DIR}/query-validate.jq" "${FAKE_DIR}/last-query.json")" == OK ]] ||
  fail "the local query body breaks the QueryCommand contract"
ok "--question, --year-from, --year-to and --no-topic shape the body; retrieval stays bounded; the body meets QueryCommand's contract"
rm -f "${FAKE_DIR}"/idem-*
run_ok "local target with two --topic" "$out" "${L[@]}" --topic "formal methods" --topic "logic" --report-dir "${T}/report-local-2"
jq -e '.constraints.topics == ["formal methods", "logic"] and .constraints.yearFrom == 2015' "${FAKE_DIR}/last-query.json" >/dev/null ||
  fail "--topic: $(cat "${FAKE_DIR}/last-query.json")"
ok "--topic is repeatable and replaces the default topic"
rm -f "${FAKE_DIR}"/idem-*
async_reset
touch "${FAKE_DIR}/async"
run_ok "local target, 202 hand-off" "$out" "${L[@]}" "${BRYANT[@]}" --report-dir "${T}/report-local-async"
has "$out" "handed off (202, mode asynchronous,"
has "$out" "smoke test passed against http://127.0.0.1:18080"
async_reset
ok "the local target follows a 202 hand-off the same way"

reset_fake_logs
printf '# comment\n\n%s\n' "$FAKE_TOKEN" >"${T}/tok-min"
cp "$EXAMPLE" "${T}/tok-placeholder"
printf '%s\n%s\n' "$FAKE_TOKEN" "$FAKE_TOKEN" >"${T}/tok-two"
printf '%s\n' "short-token" >"${T}/tok-short"
ln -s "$LTOK" "${T}/tok-link"
cp "$LTOK" "${REPO}/target-token"
run_refused "placeholder token file" "still holds the REPLACE_WITH placeholder" "${L[@]:0:4}" --local-token-file "${T}/tok-placeholder"
run_refused "two token lines" "must hold exactly one token line" "${L[@]:0:4}" --local-token-file "${T}/tok-two"
run_refused "short token" "token is not well-formed" "${L[@]:0:4}" --local-token-file "${T}/tok-short"
hasnt "${T}/refused.out" "short-token"
run_refused "symlinked token file" "must be a readable regular file, not a symlink" "${L[@]:0:4}" --local-token-file "${T}/tok-link"
run_refused "token file inside the repository" "must be kept outside the repository" "${L[@]:0:4}" --local-token-file "${REPO}/target-token"
rm -f "${REPO}/target-token"
run_refused "missing token file" "must be a readable regular file" "${L[@]:0:4}" --local-token-file "${T}/no-such-file"
run_refused "non-loopback URL" "--local-base-url must be http://127.0.0.1:<port> or http://localhost:<port>" \
  bash scripts/smoke-test.sh --local-base-url http://10.0.0.5:8080 --local-token-file "$LTOK"
run_refused "https loopback URL" "--local-base-url must be http://127.0.0.1:<port>" \
  bash scripts/smoke-test.sh --local-base-url https://127.0.0.1:8443 --local-token-file "$LTOK"
run_refused "local target with --env" "cannot be combined with --env" "${L[@]}" --env course
run_refused "local target with --deployer-profile" "cannot be combined with" "${L[@]}" --deployer-profile scholarchain-deployer
run_refused "local URL without a token file" "needs both --local-base-url and --local-token-file" bash scripts/smoke-test.sh --local-base-url http://127.0.0.1:18080
run_refused "--token-file stays removed" "unknown argument: --token-file" "${L[@]}" --token-file "$LTOK"
run_refused "bad topic" "--topic must be 1..100 of" "${L[@]}" --topic 'x;rm'
run_refused "years reversed" "--year-from 2010 is after --year-to 2000" "${L[@]}" --year-from 2010 --year-to 2000
[[ ! -s "${FAKE_DIR}/curl.log" && ! -s "${FAKE_DIR}/aws.log" ]] || fail "a local-target refusal sent a request or called AWS"
ok "local-target refusals (placeholder, two lines, malformed, symlink, inside the repository, missing file, non-loopback or https URL, mixed with deployed options, the removed --token-file, bad topic, reversed years) send no request"
run_ok "minimal token file (comment, blank line, token)" "$out" "${L[@]:0:4}" --local-token-file "${T}/tok-min" "${BRYANT[@]}" --report-dir "${T}/report-local-3"
ok "comment and blank lines are ignored, as LocalFileTokenSource does"
rm -f "${FAKE_DIR}"/idem-*

echo "PASS: ${PASS} checks (scripts/smoke-test.sh; offline, fakes only)"
