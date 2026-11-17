#!/usr/bin/env bash
# smoke-local.sh - the local smoke test (owner: infra-engineer; decision D10, run-status.md
# override O2). It starts the REAL services process (the services assembly jar,
# SCHOLARCHAIN_SERVICES_MODE=local, the shipped fixtures, bound to 127.0.0.1 on an ephemeral port)
# and runs scripts/smoke-test.sh against it: health, readiness, a bounded collaboration query,
# evidence for one returned claim, an Idempotency-Key replay and the 401 error path. No AWS call,
# no network beyond the loopback interface.
#
# It is NOT one of the offline tests that scripts/test/run-all.sh runs (its name does not match
# test-*.sh): it needs a JVM and the jar. scripts/check.sh runs it as the step smoke-local, right
# after sbt-check, with --build.
#
# Usage:
#   scripts/test/smoke-local.sh [--jar <services assembly jar> | --build] [--report-dir <dir>]
#                               [--question <text> --year-from <yyyy> --year-to <yyyy>]
#                               [--start-timeout <seconds>]
#   --jar <path>          the jar to run
#   --build               build it first: sbt -batch -no-colors "print services/assembly" (under
#                         lib/common.sh run_timed 1800 s: the whole process group, java included,
#                         KILL 30 s after the TERM); the jar sbt prints is used. scripts/check.sh passes this,
#                         so the jar always matches the source that sbt-check just checked
#   (neither)             the newest target/package/*/jars/scholarchain-services-assembly-*.jar
#                         (scripts/package.sh), else the newest
#                         modules/services/target/scala-*/scholarchain-services-assembly-*.jar; none
#                         found: exit 4 (build it with scripts/package.sh or pass --build)
#   --report-dir <dir>    default target/smoke/local-run-<UTC>
#   --question etc.       default "Who are the coauthors of Randal E. Bryant between 1996 and
#                         2009?", 1996..2009 (a researcher, coauthor relation and window the shipped
#                         fixtures hold: modules/services/src/main/resources/fixtures, SOURCE.txt)
#   --start-timeout <s>   bound on startup plus readiness, 10..600 (default 120)
#
# Token: a copy of modules/services/local/api-token.example in a fresh mode-700 temporary
# directory outside the repository, with the placeholder line replaced by 72 random hex characters
# from /dev/urandom (perl). The token is never in a shell variable, a command line or the output;
# smoke-test.sh reads it from the file (SCHOLARCHAIN_API_TOKEN_FILE for the service). After the
# run, the report directory and the server log are searched for it and the run fails if it is
# found. The temporary directory is removed on every exit path.
#
# Process hygiene: the service runs under `env -i` (only PATH, HOME, LANG, JAVA_HOME when set,
# and the four SCHOLARCHAIN_* variables), so no AWS or other credential variable reaches it. An
# EXIT/INT/TERM trap always stops it (TERM, then KILL after 15 s); every wait is bounded
# (--start-timeout; smoke-test.sh under timeout -k 30 300 s with 20 s per request).
#
# Evidence in the report directory: server.log (the service's JSON log lines: fixture_load with
# rule, runId, sourceVersion and counts; started), smoke-test.out, responses/ (the saved,
# redacted responses of smoke-test.sh) and smoke-local.json (jar path and sha256, package tag,
# HEAD and tree state, the fixture provenance from server.log, the query, the port, UTC start and
# end, the result).
#
# Exit codes: 0 the smoke test passed; 1 the service did not start or become ready, the smoke test
# failed, or the token was found in the evidence; 2 usage error; 4 prerequisite missing (no jar,
# no java, no perl).
set -euo pipefail

# shellcheck source=scripts/lib/common.sh
source "$(dirname "${BASH_SOURCE[0]}")/../lib/common.sh"

usage() { sed -n '2,/^set -euo pipefail/p' "${BASH_SOURCE[0]}" | sed '$d' | sed 's/^# \{0,1\}//'; }
usage_error() {
  echo "::fail:: $*" >&2
  exit 2
}
missing() {
  echo "::fail:: $*" >&2
  exit 4
}

JAR=""
BUILD=0
REPORT_DIR=""
QUESTION="Who are the coauthors of Randal E. Bryant between 1996 and 2009?"
YEAR_FROM=1996
YEAR_TO=2009
START_TIMEOUT=120
need_value() { [[ $# -ge 2 && -n "$2" ]] || usage_error "$1 needs a value"; }
while [[ $# -gt 0 ]]; do
  case "$1" in
    --jar) need_value "$@"; JAR="$2"; shift 2 ;;
    --build) BUILD=1; shift ;;
    --report-dir) need_value "$@"; REPORT_DIR="$2"; shift 2 ;;
    --question) need_value "$@"; QUESTION="$2"; shift 2 ;;
    --year-from) need_value "$@"; YEAR_FROM="$2"; shift 2 ;;
    --year-to) need_value "$@"; YEAR_TO="$2"; shift 2 ;;
    --start-timeout) need_value "$@"; START_TIMEOUT="$2"; shift 2 ;;
    -h | --help) usage; exit 0 ;;
    *) usage_error "unknown argument: $1 (see --help)" ;;
  esac
done
[[ -z "$JAR" || "$BUILD" == 0 ]] || usage_error "--jar and --build cannot be combined"
if ! [[ "$START_TIMEOUT" =~ ^[0-9]{2,3}$ ]] || ((START_TIMEOUT < 10 || START_TIMEOUT > 600)); then
  usage_error "--start-timeout must be 10..600"
fi

step "check inputs"
command -v java >/dev/null 2>&1 || missing "required tool not found: java (Java 17)"
command -v perl >/dev/null 2>&1 || missing "required tool not found: perl"
require_tools curl jq timeout git
EXAMPLE="${SC_REPO_ROOT}/modules/services/local/api-token.example"
[[ -f "$EXAMPLE" ]] || die "missing ${EXAMPLE}"
[[ "$(grep -c '^REPLACE_WITH' "$EXAMPLE" || true)" == 1 ]] || die "${EXAMPLE} no longer has exactly one REPLACE_WITH placeholder line"
[[ -n "$REPORT_DIR" ]] || REPORT_DIR="${SC_REPO_ROOT}/target/smoke/local-run-$(date -u +%Y%m%dT%H%M%SZ)"
mkdir -p "$REPORT_DIR"
REPORT_DIR="$(cd "$REPORT_DIR" && pwd -P)"
[[ -z "$(ls -A "$REPORT_DIR")" ]] || usage_error "--report-dir ${REPORT_DIR} is not empty"
ok "report ${REPORT_DIR}"

# newest <glob pattern>: the newest existing file among the matches (empty when none).
newest() {
  local f best=""
  for f in $1; do
    [[ -f "$f" ]] || continue
    if [[ -z "$best" || "$f" -nt "$best" ]]; then best="$f"; fi
  done
  printf '%s' "$best"
}

step "locate the services assembly jar"
if ((BUILD == 1)); then
  command -v sbt >/dev/null 2>&1 || missing "required tool not found: sbt (for --build)"
  set +e
  (cd "$SC_REPO_ROOT" && run_timed 1800 sbt -batch -no-colors "print services/assembly") >"${REPORT_DIR}/sbt-assembly.log" 2>&1
  rc=$?
  set -e
  if ((rc != 0)); then
    tail -n 40 "${REPORT_DIR}/sbt-assembly.log" >&2
    die "sbt services/assembly failed (exit ${rc}; log ${REPORT_DIR}/sbt-assembly.log)"
  fi
  JAR="$(tr -d '\r' <"${REPORT_DIR}/sbt-assembly.log" | grep -E '^/.+\.jar$' | tail -n 1 || true)"
  [[ -n "$JAR" ]] || die "sbt printed no assembly jar path (log ${REPORT_DIR}/sbt-assembly.log)"
elif [[ -z "$JAR" ]]; then
  JAR="$(newest "${SC_REPO_ROOT}/target/package/*/jars/scholarchain-services-assembly-*.jar")"
  [[ -n "$JAR" ]] || JAR="$(newest "${SC_REPO_ROOT}/modules/services/target/scala-*/scholarchain-services-assembly-*.jar")"
  [[ -n "$JAR" ]] || missing "no services assembly jar found; build it with scripts/package.sh, or run this script with --build"
fi
[[ -f "$JAR" ]] || missing "the services jar does not exist: ${JAR}"
JAR="$(cd "$(dirname "$JAR")" && pwd -P)/$(basename "$JAR")"
JAR_SHA="$(sha256_of "$JAR")"
PKG_TAG=""
if [[ "$JAR" == "${SC_REPO_ROOT}/target/package/"*/jars/* ]]; then
  PKG_TAG="$(basename "$(dirname "$(dirname "$JAR")")")"
fi
HEAD="$(head_sha)"
TREE="clean"
[[ -z "$(git -C "$SC_REPO_ROOT" status --porcelain --untracked-files=normal)" ]] || TREE="dirty"
ok "jar ${JAR#"${SC_REPO_ROOT}/"} sha256 ${JAR_SHA}${PKG_TAG:+ (package ${PKG_TAG})}; HEAD ${HEAD} (tree ${TREE})"

step "prepare a local token file outside the repository (the value is never shown)"
WORK="$(mktemp -d)"
WORK="$(cd "$WORK" && pwd -P)"
[[ "$WORK" != "${SC_REPO_ROOT}/"* ]] || die "the temporary directory is inside the repository"
chmod 700 "$WORK"
SERVER_PID=""
stop_server() {
  local i
  [[ -n "$SERVER_PID" ]] || return 0
  if kill -0 "$SERVER_PID" 2>/dev/null; then
    kill -TERM "$SERVER_PID" 2>/dev/null || true
    for ((i = 0; i < 30; i++)); do
      kill -0 "$SERVER_PID" 2>/dev/null || break
      sleep 0.5
    done
    if kill -0 "$SERVER_PID" 2>/dev/null; then
      kill -KILL "$SERVER_PID" 2>/dev/null || true
      echo "::note:: the service did not stop within 15 s; killed" >&2
    fi
  fi
  wait "$SERVER_PID" 2>/dev/null || true
  SERVER_PID=""
}
cleanup() {
  stop_server
  rm -rf "$WORK"
}
trap cleanup EXIT
trap 'exit 1' INT TERM
(
  set +x
  umask 077
  # 36 random bytes as 72 hex characters, written straight to a file (never to stdout).
  perl -e 'open(my $u, "<", "/dev/urandom") or die "urandom\n"; read($u, my $b, 36) == 36 or die "short read\n";
           open(my $o, ">", $ARGV[0]) or die "open\n"; print $o unpack("H*", $b), "\n"; close($o) or die "close\n";' \
    "${WORK}/token-only"
  sed '/^REPLACE_WITH/d' "$EXAMPLE" >"${WORK}/api-token"
  cat "${WORK}/token-only" >>"${WORK}/api-token"
)
[[ -s "${WORK}/token-only" && "$(grep -c '^[0-9a-f]\{72\}$' "${WORK}/token-only")" == 1 ]] || die "could not generate the local token"
ok "token file ${WORK##*/}/api-token (mode 600; the example's comment lines plus one random token line)"

step "start the services (local mode, 127.0.0.1, ephemeral port)"
SERVER_LOG="${REPORT_DIR}/server.log"
STARTED_AT="$(date -u +%Y-%m-%dT%H:%M:%SZ)"
env_args=(PATH="$PATH" HOME="$WORK" LANG=C)
[[ -z "${JAVA_HOME:-}" ]] || env_args+=(JAVA_HOME="$JAVA_HOME")
env_args+=(SCHOLARCHAIN_SERVICES_MODE=local SCHOLARCHAIN_API_TOKEN_FILE="${WORK}/api-token"
  SCHOLARCHAIN_SERVICES_HOST=127.0.0.1 SCHOLARCHAIN_SERVICES_PORT=0)
env -i "${env_args[@]}" java -Xmx768m -jar "$JAR" >"${REPORT_DIR}/server.stdout" 2>"$SERVER_LOG" &
SERVER_PID=$!
deadline=$((SECONDS + START_TIMEOUT))
PORT=""
while ((SECONDS < deadline)); do
  if ! kill -0 "$SERVER_PID" 2>/dev/null; then
    tail -n 20 "$SERVER_LOG" >&2 || true
    die "the service exited during startup (log ${SERVER_LOG})"
  fi
  PORT="$(sed -nE 's/.*"event":"started".*"port":([0-9]+).*/\1/p' "$SERVER_LOG" | head -n 1)"
  [[ -z "$PORT" ]] || break
  sleep 0.5
done
[[ -n "$PORT" ]] || die "no started event within ${START_TIMEOUT} s (log ${SERVER_LOG})"
ok "service pid ${SERVER_PID} listening on 127.0.0.1:${PORT}"

step "wait for readiness (GET /readyz 200)"
code="000"
while ((SECONDS < deadline)); do
  kill -0 "$SERVER_PID" 2>/dev/null || die "the service exited before it became ready (log ${SERVER_LOG})"
  code="$(curl --silent --max-time 2 --output /dev/null --write-out '%{http_code}' "http://127.0.0.1:${PORT}/readyz" || true)"
  [[ "$code" != 200 ]] || break
  sleep 0.5
done
[[ "$code" == 200 ]] || die "readyz answered ${code} within the ${START_TIMEOUT} s bound (log ${SERVER_LOG})"
FIXTURE="$(grep -m 1 '"event":"fixture_load"' "$SERVER_LOG" || true)"
[[ -n "$FIXTURE" ]] || die "the service logged no fixture_load event (log ${SERVER_LOG})"
ok "ready; fixture load: $(printf '%s' "$FIXTURE" | jq -c '{rule, runId, sourceVersion, nodes, relationships, items}' 2>/dev/null || echo unparsed)"

step "run scripts/smoke-test.sh against the local process"
set +e
timeout -k "$SC_TIMEOUT_KILL_AFTER" 300 bash "${SC_REPO_ROOT}/scripts/smoke-test.sh" --local-base-url "http://127.0.0.1:${PORT}" \
  --local-token-file "${WORK}/api-token" --question "$QUESTION" --year-from "$YEAR_FROM" --year-to "$YEAR_TO" --no-topic \
  --report-dir "${REPORT_DIR}/responses" 2>&1 | tee "${REPORT_DIR}/smoke-test.out"
SMOKE_RC=${PIPESTATUS[0]}
set -e
stop_server
ENDED_AT="$(date -u +%Y-%m-%dT%H:%M:%SZ)"

step "check that the token appears nowhere in the evidence"
if grep -rqF -f "${WORK}/token-only" "$REPORT_DIR"; then
  die "the local token was found in the evidence under ${REPORT_DIR}; delete it"
fi
ok "the token is in none of the files under the report directory"

RESULT="passed"
((SMOKE_RC == 0)) || RESULT="failed (smoke-test.sh exit ${SMOKE_RC})"
jq -n --arg jar "${JAR#"${SC_REPO_ROOT}/"}" --arg sha "$JAR_SHA" --arg pkg "$PKG_TAG" --arg head "$HEAD" --arg tree "$TREE" \
  --arg q "$QUESTION" --argjson yf "$YEAR_FROM" --argjson yt "$YEAR_TO" --argjson port "$PORT" \
  --arg start "$STARTED_AT" --arg end "$ENDED_AT" --arg result "$RESULT" --argjson rc "$SMOKE_RC" --arg fixture "$FIXTURE" \
  '{schema: "smoke-local-v1", jar: $jar, jarSha256: $sha, packageTag: (if $pkg == "" then null else $pkg end),
    headSha: $head, tree: $tree, mode: "local", host: "127.0.0.1", port: $port,
    fixtureLoad: ($fixture | fromjson? // null),
    query: {question: $q, yearFrom: $yf, yearTo: $yt, retrieval: {graphLimit: 10, vectorLimit: 5, maxPathDepth: 2}},
    startedAt: $start, endedAt: $end, smokeTestExit: $rc, result: $result,
    responses: "responses/", serverLog: "server.log", smokeOutput: "smoke-test.out"}' >"${REPORT_DIR}/smoke-local.json"
((SMOKE_RC == 0)) || die "the local smoke test failed (exit ${SMOKE_RC}); evidence ${REPORT_DIR}"
ok "local smoke test passed against the real services process (evidence ${REPORT_DIR})"
