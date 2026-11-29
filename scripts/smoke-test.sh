#!/usr/bin/env bash
# smoke-test.sh - end-to-end smoke test through the CloudFront URL (owner: infra-engineer;
# decision 21). Every route, header, request field and response field below is taken from
# modules/services (paths relative to modules/services/src/main/scala/org/scholarchain/services/,
# line numbers at the time of writing; re-checked in P12-REPAIR-01 finding P12-R1-02; the
# api/Routes.scala ranges re-checked in P10-LATE-01b round 2 after P10-LATE-01a's role table):
#   GET /healthz -> 200 {"status":"UP"}, no auth                   api/Routes.scala:176-182
#   GET /readyz  -> 200 READY|DEGRADED, 503 NOT_READY; body
#                   {"status","checks":[{name,ok,required}]}       api/Routes.scala:183-205
#   POST /v1/query, scope query:write                               api/Routes.scala:81-101, auth/Auth.scala:16
#     Content-Type application/json required (415 otherwise)        api/Routes.scala:48-55
#     at most one Idempotency-Key, 1..255 of [A-Za-z0-9._~:+/=-]    api/Routes.scala:90-95, app/QueryService.scala:227-232
#     body: unknown keys refused at every level                     app/QueryCommand.scala:76-82, 98-110
#       mode "synchronous"                                          app/QueryCommand.scala:199-204
#       constraints {yearFrom,yearTo,topics,institutions,venues}    app/QueryCommand.scala:205-223
#         (venues must be empty: 422)                               app/QueryCommand.scala:305-310
#       retrieval: graphLimit, vectorLimit, maxPathDepth all required app/QueryCommand.scala:252-260
#         (maxPathDepth <= 6)                                       rag/runtime/RagSettings.scala:229 (modules/rag)
#       output: includeEvidence, includeScores, includeUncertainty
#         ALL required when the section is present                  app/QueryCommand.scala:261-269
#     200 answer = core AnswerResponse via Contracts.write          api/Views.scala:19-22, core AnswerModel.scala:208-216
#       queryId "qry-" + 13 digits + 16 hex                         rag/runtime/CollaborationWorkflow.scala:911-915, core IdFormat.scala:64
#       claims[].evidenceIds (ev-<kind>-<32 hex>)                   core AnswerModel.scala:149-156, core IdFormat.scala:63
#     202 hand-off (deployed, P13B-B6 R6-05: a synchronous query not answered within
#       operations.synchronousDeadlineMs keeps running as a job)    app/QueryService.scala:318-324, 419-436
#       body {queryId, mode "asynchronous" (exactly; app/QueryCommand.scala:10, docs/rest-api.md:596), jobId, status, statusUrl}
#       + Location: /v1/jobs/<jobId>; jobId = "job-" + the queryId body  api/Views.scala:23-36, app/QueryService.scala:212-213
#   GET /v1/jobs/{jobId}, scope results:read: 200 {jobId, queryId, state, ..., error}  api/Routes.scala:102-110, api/Views.scala:40-56
#     state QUEUED | RUNNING | SUCCEEDED | FAILED | TIMED_OUT | CANCELLED   storage-api schema/QueryJobs.scala:19-20
#   GET /v1/jobs/{jobId}/result, scope results:read: 200 the AnswerResponse  api/Routes.scala:111-121
#     replay (same key, same body) -> 200 + Idempotency-Replayed: true  api/Views.scala:20-22
#       (a synchronous key replays the job's result once it SUCCEEDED; app/QueryService.scala:696-717)
#   GET /v1/evidence/{evidenceId}, scope results:read               api/Routes.scala:133-143, auth/Auth.scala:21
#   GET /v1/graph/nodes/{nodeId}, scope graph:read: 200 {nodeId, label, properties, runId,
#     links.neighbors}; a researcher ID is a Researcher node        api/Routes.scala:144-152, api/Views.scala:69-79
#     (path segment percent-decoded)                                http/Paths.scala:38-42
#   error body {"error","message","traceId","requestId","retryable"} http/HttpTypes.scala:157-171
#   401 UNAUTHENTICATED + WWW-Authenticate: Bearer realm=...        auth/Auth.scala:173-183, http/HttpTypes.scala:20
# The token therefore needs the scopes query:write, results:read and graph:read (the deployed
# SecretsManagerTokenSource and the local LocalFileTokenSource grant every scope, auth/Auth.scala). CloudFront forwards the
# Authorization header on every method: the Managed-AllViewerExceptHostHeader origin request policy
# includes all viewer headers except Host
# (https://docs.aws.amazon.com/AmazonCloudFront/latest/DeveloperGuide/using-managed-origin-request-policies.html).
#
# Usage:
#   scripts/smoke-test.sh --env course [--secret-id <api-token secret ARN>] [--deployer-profile <AWS CLI profile>]
#                         [--base-url https://<id>.cloudfront.net] [--max-seconds 20] [--job-max-seconds 420]
#                         [--report-dir <dir>] [query options]
#   (--secret-id and --base-url default to the Terraform outputs api_token_secret_arn and
#   cloudfront_url; --deployer-profile makes the token read run under the deployment role, which
#   may read that one secret, P12-R2-01; it is passed to that AWS CLI call only)
#   scripts/smoke-test.sh --local-base-url http://127.0.0.1:<port> --local-token-file <path>
#                         [--max-seconds 20] [--job-max-seconds 420] [--report-dir <dir>] [query options]
#   --max-seconds bounds each HTTP request (1..99). --job-max-seconds (1..900, default 420) bounds the
#   wait for a handed-off query job (step 3): at most ceil(job-max-seconds / 3) polls, 3 s apart,
#   and the wait stops once job-max-seconds of wall time have passed. 420 s covers the deployed
#   job's own deadline at the course values (P13B-R7-01, R8-02), min(600 s, max(4 x
#   synchronousDeadlineMs 15000, 3 x SCHOLARCHAIN_MODELS_REQUEST_TIMEOUT_MS 120000)) = 360 s, plus a
#   60 s margin for the hand-off and the last polls.
#   (local target, decision D10: the services process started with SCHOLARCHAIN_SERVICES_MODE=local
#   on a loopback address, for example by scripts/test/smoke-local.sh. No AWS and no Terraform call:
#   the token comes from the local token file, a copy of modules/services/local/api-token.example
#   kept OUTSIDE the repository, holding exactly one token line (the rule of
#   auth/Auth.scala:105-129: trimmed lines, '#' comments and blank lines ignored; a line starting
#   REPLACE_WITH is the placeholder and refused). --env, --secret-id, --base-url and
#   --deployer-profile are refused with the local target; step 0 (HTTP redirect) is CloudFront's and
#   is reported SKIPPED. The old --token-file option stays removed.)
# Query options (both targets; defaults are the deployed smoke query):
#   --question <text>              default "Who are the most collaborative researchers in
#                                  distributed systems?"; 1..500 characters
#   --year-from <yyyy> --year-to <yyyy>   default 2015 and 2026
#   --topic <text>                 repeatable; replaces the default topic "distributed systems";
#                                  1..100 of [A-Za-z0-9 ._-]
#   --no-topic                     send no topics constraint
#   The retrieval bounds are fixed (graphLimit 10, vectorLimit 5, maxPathDepth 2), so the query is
#   always bounded.
#
# Exit codes: 0 every check passed; 1 a check failed or an input was refused (the "::fail::" line
# says which).
#
# Checks, in order (each prints "::step::" and "::ok::" or fails loudly with the HTTP status and
# the response body, which never contains the token):
#   0. plain HTTP is redirected to HTTPS by CloudFront
#   1. GET  /healthz            200, {"status":"UP"}
#   2. GET  /readyz             200 with status READY or DEGRADED (503 NOT_READY fails, body shown)
#   3. POST /v1/query           bounded synchronous query (mode synchronous, graphLimit 10,
#                               vectorLimit 5, maxPathDepth 2, all three output flags) with an
#                               Idempotency-Key: 200, a qry- queryId, at least one claim with an
#                               evidence ID. Or 202 (P13B-B6 R6-05 hand-off): the body says mode
#                               "asynchronous" with the job, the job ID belongs to the queryId, Location is
#                               the statusUrl; then GET /v1/jobs/{jobId} every 3 s until SUCCEEDED
#                               (FAILED, TIMED_OUT or CANCELLED fail with the job's error code), at
#                               most --job-max-seconds, and GET /v1/jobs/{jobId}/result gives the
#                               answer checked as above, with the same queryId
#   4. GET  /v1/evidence/{id}   200 for the first evidence ID of the first claim
#   4b. GET /v1/graph/nodes/{id} 200 for the first researcher of the answer
#                               (answer.researchers[0].researcherId): {nodeId: that ID, label
#                               "Researcher", links.neighbors}. Deployed, /v1/graph/* is the graph
#                               retrieval service's (ALB listener rule, P10-LATE-01b), so this
#                               request reaches it through the same CloudFront URL
#   5. POST /v1/query again     same Idempotency-Key and body: 200, header Idempotency-Replayed:
#                               true, the same queryId
#   6. expected error path      POST /v1/query without Authorization: 401 with the error body
#                               {"error","message","traceId","requestId","retryable"} and a
#                               WWW-Authenticate Bearer challenge
# The deployed SecretsManagerTokenSource exists since P13B-B6 (auth/Auth.scala); until it has read
# the api-token secret the service answers 503 (not ready), and the smoke test fails, as it should.
#
# Token (item 21): read at run time from the api-token Secrets Manager entry
# (`aws secretsmanager get-secret-value`; the caller needs GetSecretValue on that secret only, which
# the deployment role has, modules/identity). The value is the bare token (auth/Auth.scala:136-137);
# it goes from the CLI's stdout straight into a temporary curl header file with mode 600, which is
# deleted on exit. It is never printed, logged, or put on a command line (only the builtin printf
# sees it), and its format is checked without showing it. Every line this script prints from a
# response passes through `redact`, which masks any Authorization header and Bearer value, and the
# saved responses are redacted the same way. CLI errors are not shown (an AccessDenied message
# would print the account ID). Every request has a time bound.
set -euo pipefail

# shellcheck source=scripts/lib/common.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib/common.sh"

usage() { sed -n '2,/^set -euo pipefail/p' "${BASH_SOURCE[0]}" | sed '$d' | sed 's/^# \{0,1\}//'; }

ENVIRONMENT=""
SECRET_ID=""
BASE_URL=""
MAX_SECONDS=20
JOB_MAX_SECONDS=420
readonly JOB_POLL_SECONDS=3
REPORT_DIR=""
LOCAL_BASE_URL=""
LOCAL_TOKEN_FILE=""
DEPLOYER_PROFILE_GIVEN=0
QUESTION="Who are the most collaborative researchers in distributed systems?"
YEAR_FROM=2015
YEAR_TO=2026
TOPICS=("distributed systems")
TOPICS_GIVEN=0

while [[ $# -gt 0 ]]; do
  case "$1" in
    --env) ENVIRONMENT="${2:-}"; shift 2 ;;
    --secret-id) SECRET_ID="${2:-}"; shift 2 ;;
    --deployer-profile) set_deployer_profile "${2:-}"; DEPLOYER_PROFILE_GIVEN=1; shift 2 ;;
    --base-url) BASE_URL="${2:-}"; shift 2 ;;
    --max-seconds) MAX_SECONDS="${2:-}"; shift 2 ;;
    --job-max-seconds) JOB_MAX_SECONDS="${2:-}"; shift 2 ;;
    --report-dir) REPORT_DIR="${2:-}"; shift 2 ;;
    --local-base-url) LOCAL_BASE_URL="${2:-}"; shift 2 ;;
    --local-token-file) LOCAL_TOKEN_FILE="${2:-}"; shift 2 ;;
    --question) QUESTION="${2:-}"; shift 2 ;;
    --year-from) YEAR_FROM="${2:-}"; shift 2 ;;
    --year-to) YEAR_TO="${2:-}"; shift 2 ;;
    --topic)
      ((TOPICS_GIVEN == 1)) || TOPICS=()
      TOPICS_GIVEN=1
      TOPICS+=("${2:-}")
      shift 2
      ;;
    --no-topic) TOPICS=(); TOPICS_GIVEN=1; shift ;;
    -h | --help) usage; exit 0 ;;
    *) die "unknown argument: $1 (see --help)" ;;
  esac
done

LOCAL=0
[[ -z "$LOCAL_BASE_URL" && -z "$LOCAL_TOKEN_FILE" ]] || LOCAL=1

step "check inputs"
[[ "$MAX_SECONDS" =~ ^[1-9][0-9]?$ ]] || die "--max-seconds must be 1..99"
if ! [[ "$JOB_MAX_SECONDS" =~ ^[1-9][0-9]{0,2}$ ]] || ((JOB_MAX_SECONDS > 900)); then die "--job-max-seconds must be 1..900"; fi
((${#QUESTION} >= 1 && ${#QUESTION} <= 500)) || die "--question must be 1..500 characters"
[[ "$YEAR_FROM" =~ ^(19|20)[0-9]{2}$ && "$YEAR_TO" =~ ^(19|20)[0-9]{2}$ ]] || die "--year-from and --year-to must be years 1900..2099"
((YEAR_FROM <= YEAR_TO)) || die "--year-from ${YEAR_FROM} is after --year-to ${YEAR_TO}"
topic_re='^[A-Za-z0-9 ._-]{1,100}$'
for t in ${TOPICS[@]+"${TOPICS[@]}"}; do
  [[ "$t" =~ $topic_re ]] || die "--topic must be 1..100 of [A-Za-z0-9 ._-]"
done
if ((LOCAL == 1)); then
  [[ -z "$ENVIRONMENT" && -z "$SECRET_ID" && -z "$BASE_URL" && "$DEPLOYER_PROFILE_GIVEN" == 0 ]] ||
    die "the local target (--local-base-url, --local-token-file) cannot be combined with --env, --secret-id, --base-url or --deployer-profile"
  [[ -n "$LOCAL_BASE_URL" && -n "$LOCAL_TOKEN_FILE" ]] || die "the local target needs both --local-base-url and --local-token-file"
  [[ "$LOCAL_BASE_URL" =~ ^http://(127\.0\.0\.1|localhost):[1-9][0-9]{0,4}$ ]] ||
    die "--local-base-url must be http://127.0.0.1:<port> or http://localhost:<port> (loopback only)"
  require_tools curl jq timeout
  BASE_URL="$LOCAL_BASE_URL"
  TARGET="local"
else
  require_env "$ENVIRONMENT"
  require_tools curl jq aws timeout
  if [[ -z "$SECRET_ID" || -z "$BASE_URL" ]]; then
    require_tools terraform
  fi
  if [[ -z "$SECRET_ID" ]]; then
    SECRET_ID="$(tf_output "$(tf_root "$ENVIRONMENT")" api_token_secret_arn | jq -r .)" ||
      die "no api_token_secret_arn output; pass --secret-id"
  fi
  [[ "$SECRET_ID" =~ ^arn:aws[a-z-]*:secretsmanager:[a-z0-9-]+:[0-9]{12}:secret:[A-Za-z0-9/_+=.@-]+$ ]] ||
    die "--secret-id must be a Secrets Manager secret ARN"
  if [[ -z "$BASE_URL" ]]; then
    BASE_URL="$(tf_output "$(tf_root "$ENVIRONMENT")" cloudfront_url | jq -r .)" ||
      die "no cloudfront_url output; pass --base-url"
  fi
  [[ "$BASE_URL" =~ ^https://[a-z0-9]+\.cloudfront\.net$ ]] || die "--base-url must be https://<id>.cloudfront.net"
  TARGET="$ENVIRONMENT"
fi
[[ -n "$REPORT_DIR" ]] || REPORT_DIR="${SC_REPO_ROOT}/target/smoke/${TARGET}-$(date -u +%Y%m%dT%H%M%SZ)"
mkdir -p "$REPORT_DIR"
ok "target ${TARGET}; base URL ${BASE_URL}; report ${REPORT_DIR}"

# redact: masks Authorization headers and Bearer values in anything this script prints or keeps.
redact() { sed -E -e 's/([Aa][Uu][Tt][Hh][Oo][Rr][Ii][Zz][Aa][Tt][Ii][Oo][Nn][[:space:]]*:)[^,"}]*/\1 <redacted>/g' -e 's/([Bb]earer[[:space:]]+)[A-Za-z0-9._~+\/=-]+/\1<redacted>/g'; }

WORK="$(mktemp -d)"
redact_report() { # redacts every saved response in place, on every exit path
  local f
  for f in "${REPORT_DIR}"/*.body "${REPORT_DIR}"/*.headers; do
    [[ -f "$f" ]] || continue
    redact <"$f" >"${WORK}/redacted" && cat "${WORK}/redacted" >"$f"
  done
}
trap 'redact_report; rm -rf "$WORK"' EXIT
HDR="${WORK}/auth.header"

if ((LOCAL == 1)); then
  # Local target: the token file named by --local-token-file, parsed as LocalFileTokenSource does
  # (auth/Auth.scala:105-129). The value goes straight into the mode-600 header file, as below.
  step "read the API token from the local token file (the value is never shown)"
  [[ ! -L "$LOCAL_TOKEN_FILE" && -f "$LOCAL_TOKEN_FILE" && -r "$LOCAL_TOKEN_FILE" ]] ||
    die "--local-token-file must be a readable regular file, not a symlink"
  tok_canon="$(cd "$(dirname "$LOCAL_TOKEN_FILE")" && pwd -P)/$(basename "$LOCAL_TOKEN_FILE")"
  [[ "$tok_canon" != "${SC_REPO_ROOT}/"* ]] ||
    die "the local token file must be kept outside the repository (modules/services/local/api-token.example says so)"
  (($(wc -c <"$LOCAL_TOKEN_FILE") <= 8192)) || die "the local token file is larger than 8 KiB"
  status=0
  (
    set +x # as below: no xtrace while the token is in a variable
    umask 077
    n=0
    token=""
    while IFS= read -r line || [[ -n "$line" ]]; do
      line="${line//$'\r'/}"
      line="${line#"${line%%[![:space:]]*}"}"
      line="${line%"${line##*[![:space:]]}"}"
      if [[ -z "$line" || "$line" == \#* ]]; then continue; fi
      n=$((n + 1))
      token="$line"
    done <"$LOCAL_TOKEN_FILE"
    ((n == 1)) || exit 6
    [[ "$token" != REPLACE_WITH* ]] || exit 7
    [[ "$token" =~ ^[A-Za-z0-9._~+/-]+=*$ && ${#token} -ge 32 && ${#token} -le 4096 ]] || exit 5
    printf 'Authorization: Bearer %s\n' "$token" >"$HDR"
  ) || status=$?
  case "$status" in
    0) ok "API token read from the local token file into a mode-600 header file" ;;
    5) die "the local token file's token is not well-formed (32..4096 of [A-Za-z0-9._~+/-]); value not shown" ;;
    6) die "the local token file must hold exactly one token line (comments and blank lines aside)" ;;
    7) die "the local token file still holds the REPLACE_WITH placeholder; put a local random token in a copy outside the repository" ;;
    *) die "reading the local token file failed (exit ${status})" ;;
  esac
else
step "read the API token from Secrets Manager (api-token secret; the value is never shown)"
status=0
(
  # P12-R2-07: no xtrace inside this subshell, so `bash -x smoke-test.sh` never prints the token
  # (xtrace would show the assignment, the checks and the printf with the expanded value).
  set +x
  umask 077
  token="$(awsd secretsmanager get-secret-value --secret-id "$SECRET_ID" --query SecretString --output text 2>/dev/null)" || exit 4
  token="${token//$'\r'/}"
  token="${token//$'\n'/}"
  [[ -n "$token" && "$token" != "None" ]] || exit 3
  # Credential.of rule (auth/Auth.scala:60-80): 32..4096 of [A-Za-z0-9._~+/-] with optional '=' padding.
  [[ "$token" =~ ^[A-Za-z0-9._~+/-]+=*$ && ${#token} -ge 32 && ${#token} -le 4096 ]] || exit 5
  printf 'Authorization: Bearer %s\n' "$token" >"$HDR"
) || status=$?
case "$status" in
  0) ok "API token read into a mode-600 header file" ;;
  3) die "the api-token secret has no value yet (MANUAL ACTION: put the token into Secrets Manager)" ;;
  4) die "cannot read the api-token secret (no GetSecretValue permission, no credentials, or no such secret; CLI error not shown)" ;;
  5) die "the api-token secret value is not a well-formed token (32..4096 of [A-Za-z0-9._~+/-]); value not shown" ;;
  *) die "reading the api-token secret failed (exit ${status})" ;;
esac
fi

# req <name> <method> <path> <auth|noauth> <body file or ""> [extra header]...
# Writes <name>.body and <name>.headers to the report dir; prints the HTTP status.
req() {
  local name="$1" method="$2" path="$3" auth="$4" body="$5"
  shift 5
  local args=(--silent --show-error --max-time "$MAX_SECONDS" --request "$method"
    --output "${REPORT_DIR}/${name}.body" --dump-header "${REPORT_DIR}/${name}.headers"
    --write-out '%{http_code}' --header "Accept: application/json")
  [[ "$auth" == "auth" ]] && args+=(--header "@${HDR}")
  [[ -n "$body" ]] && args+=(--header "Content-Type: application/json" --data-binary "@${body}")
  local h
  for h in "$@"; do args+=(--header "$h"); done
  curl "${args[@]}" "${BASE_URL}${path}" || echo "000"
}

expect_status() { # expect_status <name> <got> <want>
  [[ "$2" == "$3" ]] && return 0
  echo "---- ${1}: response body ----" >&2
  head -c 2000 "${REPORT_DIR}/${1}.body" | redact >&2 || true
  echo >&2
  die "${1}: HTTP ${2}, expected ${3}"
}

header_value() { # header_value <name> <header>
  grep -i "^${2}:" "${REPORT_DIR}/${1}.headers" | tail -n 1 | sed -E 's/^[^:]+:[[:space:]]*//' | tr -d '\r'
}

step "HTTP is redirected to HTTPS"
if ((LOCAL == 1)); then
  note "SKIPPED for the local target: the redirect is CloudFront's (no CloudFront locally)"
else
  code="$(curl --silent --max-time "$MAX_SECONDS" --output /dev/null --write-out '%{http_code}' "http://${BASE_URL#https://}/healthz" || echo 000)"
  [[ "$code" == "301" || "$code" == "302" || "$code" == "307" || "$code" == "308" ]] || die "http:// returned ${code}, expected a redirect"
  ok "http redirect ${code}"
fi

step "GET /healthz"
code="$(req healthz GET /healthz noauth "")"
expect_status healthz "$code" 200
[[ "$(jq -r '.status' "${REPORT_DIR}/healthz.body")" == "UP" ]] || die "healthz status is not UP"
ok "healthz UP"

step "GET /readyz"
code="$(req readyz GET /readyz noauth "")"
expect_status readyz "$code" 200
ready="$(jq -r '.status' "${REPORT_DIR}/readyz.body")"
[[ "$ready" == "READY" || "$ready" == "DEGRADED" ]] || die "readyz status ${ready}"
jq -c '[.checks[] | {name, ok, required}]' "${REPORT_DIR}/readyz.body" | redact
ok "readyz ${ready}"

step "POST /v1/query (bounded, synchronous, Idempotency-Key)"
KEY="smoke-$(date -u +%Y%m%dT%H%M%SZ)-$$"
QUERY="${WORK}/query.json"
topics_json="$(printf '%s\n' ${TOPICS[@]+"${TOPICS[@]}"} | jq -R . | jq -s 'map(select(length > 0))')"
jq -n --arg q "$QUESTION" --argjson yf "$YEAR_FROM" --argjson yt "$YEAR_TO" --argjson topics "$topics_json" '{
  question: $q,
  mode: "synchronous",
  constraints: ({yearFrom: $yf, yearTo: $yt} + (if ($topics | length) > 0 then {topics: $topics} else {} end)),
  retrieval: {graphLimit: 10, vectorLimit: 5, maxPathDepth: 2},
  output: {includeEvidence: true, includeScores: false, includeUncertainty: true}
}' >"$QUERY"
note "query: $(jq -c '{question, constraints, retrieval}' "$QUERY")"
code="$(req query POST /v1/query auth "$QUERY" "Idempotency-Key: ${KEY}")"
ANSWER="query" # the response that holds the answer: query, or result after a 202 hand-off
HANDED_OFF_QUERY_ID=""
if [[ "$code" == 202 ]]; then
  # P13B-B6 R6-05: the synchronous wait ended at operations.synchronousDeadlineMs and the query
  # was handed off to its job, which runs on to its own (asynchronous) deadline. P14-WO-07: the mode
  # is exactly the documented "asynchronous" (ResponseMode.ASYNC, app/QueryCommand.scala:10; api/Views.scala:29;
  # docs/rest-api.md:596, 2074, 2084); the short "async" is not the contract and is refused.
  jq -e '.mode == "asynchronous" and (.queryId | type == "string") and (.jobId | type == "string")
    and (.status | type == "string") and .statusUrl == ("/v1/jobs/" + .jobId)' "${REPORT_DIR}/query.body" >/dev/null ||
    die "query: the 202 body does not follow the hand-off contract {queryId, mode: \"asynchronous\", jobId, status, statusUrl: /v1/jobs/<jobId>}"
  HANDED_OFF_QUERY_ID="$(jq -r '.queryId' "${REPORT_DIR}/query.body")"
  JOB_ID="$(jq -r '.jobId' "${REPORT_DIR}/query.body")"
  [[ "$HANDED_OFF_QUERY_ID" =~ ^qry-[0-9A-Za-z]{8,64}$ ]] || die "query: the 202 body has no qry- queryId"
  [[ "$JOB_ID" == "job-${HANDED_OFF_QUERY_ID#qry-}" ]] || die "query: the 202 jobId is not the job of queryId ${HANDED_OFF_QUERY_ID}"
  [[ "$(header_value query Location)" == "/v1/jobs/${JOB_ID}" ]] || die "query: the 202 lacks Location: /v1/jobs/${JOB_ID}"
  MAX_POLLS=$(((JOB_MAX_SECONDS + JOB_POLL_SECONDS - 1) / JOB_POLL_SECONDS))
  note "query ${HANDED_OFF_QUERY_ID} handed off (202, mode asynchronous, status $(jq -r '.status' "${REPORT_DIR}/query.body")); polling job ${JOB_ID} every ${JOB_POLL_SECONDS} s, at most ${MAX_POLLS} polls and ${JOB_MAX_SECONDS} s"
  step "GET /v1/jobs/{jobId} until the handed-off query finishes"
  polls=0
  wait_start=$SECONDS
  while true; do
    code="$(req job GET "/v1/jobs/${JOB_ID}" auth "")"
    expect_status job "$code" 200
    polls=$((polls + 1))
    [[ "$(jq -r '.jobId' "${REPORT_DIR}/job.body")" == "$JOB_ID" ]] || die "job: the response names another job"
    state="$(jq -r '.state' "${REPORT_DIR}/job.body")"
    echo "  $(date -u +%H:%M:%S)Z job ${JOB_ID} state=${state} poll=${polls}/${MAX_POLLS}"
    case "$state" in
      SUCCEEDED) break ;;
      QUEUED | RUNNING) ;;
      FAILED | TIMED_OUT | CANCELLED)
        die "job ${JOB_ID} ended ${state}: $(jq -r '[.error.code // "no error code", .error.message // ""] | join(": ")' "${REPORT_DIR}/job.body" | redact)"
        ;;
      *) die "job ${JOB_ID}: unknown state '${state}'" ;;
    esac
    if ((polls >= MAX_POLLS || SECONDS - wait_start >= JOB_MAX_SECONDS)); then
      die "job ${JOB_ID} is still ${state} after ${polls} polls (--job-max-seconds ${JOB_MAX_SECONDS}); stopped waiting (the job runs on to its own deadline)"
    fi
    sleep "$JOB_POLL_SECONDS"
  done
  ok "job ${JOB_ID} SUCCEEDED after ${polls} polls"
  code="$(req result GET "/v1/jobs/${JOB_ID}/result" auth "")"
  expect_status result "$code" 200
  ANSWER="result"
elif [[ "$code" != 200 ]]; then
  expect_status query "$code" "200 or 202"
fi
QUERY_ID="$(jq -r '.queryId // empty' "${REPORT_DIR}/${ANSWER}.body")"
[[ "$QUERY_ID" == qry-* ]] || die "query response has no qry- queryId"
[[ -z "$HANDED_OFF_QUERY_ID" || "$QUERY_ID" == "$HANDED_OFF_QUERY_ID" ]] ||
  die "the job result is for query ${QUERY_ID}, not the handed-off ${HANDED_OFF_QUERY_ID}"
EVIDENCE_ID="$(jq -r '[.claims[]?.evidenceIds[]?][0] // empty' "${REPORT_DIR}/${ANSWER}.body")"
[[ -n "$EVIDENCE_ID" ]] || die "query ${QUERY_ID} returned no claim with an evidence ID (an abstention is not a smoke pass)"
ok "query ${QUERY_ID}; first evidence ${EVIDENCE_ID}"

step "GET /v1/evidence/{evidenceId}"
enc="$(jq -rn --arg v "$EVIDENCE_ID" '$v | @uri')"
code="$(req evidence GET "/v1/evidence/${enc}" auth "")"
expect_status evidence "$code" 200
ok "evidence ${EVIDENCE_ID} fetched"

# P10-LATE-01b: the graph route. Deployed, the ALB listener rule sends /v1/graph/* to the graph
# retrieval service (SCHOLARCHAIN_SERVICES_ROLE=graph) through the same CloudFront URL, and the API
# service (role api) does not serve it, so a 200 here shows the request reached the graph service.
# The node ID is the first researcher of the answer checked above (answer.researchers[].researcherId,
# core AnswerModel ResearcherAnswer): a researcher ID is a Researcher node (docs/rest-api.md section 11).
step "GET /v1/graph/nodes/{nodeId} (graph service)"
NODE_ID="$(jq -r '[.answer.researchers[]?.researcherId | select(type == "string" and length > 0)][0] // empty' "${REPORT_DIR}/${ANSWER}.body")"
[[ -n "$NODE_ID" ]] || die "query ${QUERY_ID} names no researcher (answer.researchers[].researcherId); the graph route check needs one"
enc="$(jq -rn --arg v "$NODE_ID" '$v | @uri')"
code="$(req graph-node GET "/v1/graph/nodes/${enc}" auth "")"
expect_status graph-node "$code" 200
jq -e --arg id "$NODE_ID" '.nodeId == $id and .label == "Researcher" and (.links.neighbors | type == "string")' \
  "${REPORT_DIR}/graph-node.body" >/dev/null ||
  die "graph-node: the 200 body is not the node ${NODE_ID} with label Researcher and a neighbors link"
ok "graph node ${NODE_ID} (Researcher) fetched"

step "Idempotency-Key replay"
code="$(req replay POST /v1/query auth "$QUERY" "Idempotency-Key: ${KEY}")"
expect_status replay "$code" 200
[[ "$(header_value replay Idempotency-Replayed)" == "true" ]] || die "replay lacks Idempotency-Replayed: true"
[[ "$(jq -r '.queryId' "${REPORT_DIR}/replay.body")" == "$QUERY_ID" ]] || die "replay returned another queryId"
ok "replay returned ${QUERY_ID} with Idempotency-Replayed: true"

step "expected error path: POST /v1/query without a token"
code="$(req unauth POST /v1/query noauth "$QUERY")"
expect_status unauth "$code" 401
jq -e '.error == "UNAUTHENTICATED" and (.message | type == "string") and (.traceId | type == "string")
  and (.requestId | type == "string") and .retryable == false' "${REPORT_DIR}/unauth.body" >/dev/null ||
  die "401 body does not follow the error contract {error: UNAUTHENTICATED, message, traceId, requestId, retryable: false}"
[[ "$(header_value unauth WWW-Authenticate)" == Bearer* ]] || die "401 lacks a WWW-Authenticate: Bearer challenge"
ok "401 $(jq -r '.error' "${REPORT_DIR}/unauth.body" | redact)"

ok "smoke test passed against ${BASE_URL} (responses in ${REPORT_DIR})"
