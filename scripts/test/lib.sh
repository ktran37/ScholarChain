#!/usr/bin/env bash
# scripts/test/lib.sh - shared harness for the offline tests of the Phase 12 scripts (owner:
# infra-engineer). Sourced by scripts/test/test-*.sh and scripts/emr/test-run-bounded-pipeline-workflow.sh.
#
# Every test runs the production scripts inside a throw-away git repository with fake `aws`,
# `terraform`, `curl`, `docker`, `sbt` and `sleep` first on PATH (scripts/test/fakes). The fakes
# never call the real tools, hold no credential and make no network call; real `git`, `jq`,
# `shasum`, `awk` and `sed` are used. Nothing outside the temporary directory is written.
#
# SC_TEST_SCRIPTS_SRC=<dir> runs the tests against another copy of scripts/ (for example the
# pre-fix copy kept under target/), to show that a test fails before a fix.

set -euo pipefail

TEST_LIB_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"
REAL_ROOT="$(cd "${TEST_LIB_DIR}/../.." && pwd -P)"
SCRIPTS_SRC="${SC_TEST_SCRIPTS_SRC:-${REAL_ROOT}/scripts}"
T="$(cd "$(mktemp -d)" && pwd -P)" # canonical (macOS /var is /private/var), as the scripts resolve paths
trap 'rm -rf "$T"' EXIT
REPO="${T}/repo"
FAKE_DIR="${T}/fake"
export FAKE_DIR
mkdir -p "$FAKE_DIR"

export PATH="${TEST_LIB_DIR}/fakes:${PATH}"
for _t in aws terraform curl docker sbt sleep; do
  [[ "$(command -v "$_t")" == "${TEST_LIB_DIR}/fakes/${_t}" ]] || {
    echo "FATAL: ${_t} on PATH is not the test fake" >&2
    exit 2
  }
done
unset _t

# Deterministic git identity with no e-mail address; ignore the user's and the system git config.
export GIT_CONFIG_GLOBAL=/dev/null GIT_CONFIG_NOSYSTEM=1
export GIT_AUTHOR_NAME=script-test GIT_AUTHOR_EMAIL="" GIT_COMMITTER_NAME=script-test GIT_COMMITTER_EMAIL=""
export TZ=UTC

PASS=0
fail() {
  echo "FAIL: $*" >&2
  exit 1
}
ok() {
  PASS=$((PASS + 1))
  echo "ok - $*"
}
has() { grep -F -- "$2" "$1" >/dev/null || fail "expected '$2' in $(basename "$1"): $(tail -n 30 "$1")"; }
hasnt() { if grep -F -- "$2" "$1" >/dev/null; then fail "did not expect '$2' in $(basename "$1")"; fi; }

# The test repository: the scripts under test, the committed tfvars, .gitignore, the services and
# batch Dockerfiles and project/build.properties (the sbt version package.sh records).
setup_repo() {
  mkdir -p "${REPO}/infra/terraform/envs/course" "${REPO}/docker/services" "${REPO}/docker/batch" "${REPO}/docs/agent-runs/test" "${REPO}/project"
  cp -R "$SCRIPTS_SRC" "${REPO}/scripts"
  cp "${REAL_ROOT}/infra/terraform/envs/course/course.tfvars" "${REPO}/infra/terraform/envs/course/"
  cp "${REAL_ROOT}/.gitignore" "${REPO}/.gitignore"
  cp "${REAL_ROOT}/docker/services/Dockerfile" "${REPO}/docker/services/Dockerfile"
  cp "${REAL_ROOT}/docker/batch/Dockerfile" "${REPO}/docker/batch/Dockerfile"
  cp "${REAL_ROOT}/project/build.properties" "${REPO}/project/build.properties"
  echo "test repository" >"${REPO}/docs/agent-runs/test/README.md"
  git -C "$REPO" init -q -b main
  commit_all "base"
}

git_repo() { git -C "$REPO" "$@"; }
commit_all() { git_repo add -A && git_repo -c commit.gpgsign=false commit -q -m "$1"; }
head_of() { git_repo rev-parse HEAD; }

# write_record <relative path> <line>...: a human-gate record (the test plays the human).
write_record() {
  local rel="$1"
  shift
  mkdir -p "$(dirname "${REPO}/${rel}")"
  printf '%s\n' "$@" >"${REPO}/${rel}"
}

# A plan JSON in the shape of `terraform show -json` (only the fields the scripts read). The fake
# terraform's `show -json` prints the plan file itself, so the plan file IS this JSON.
# make_plan <file> <image_tag> [resource_changes JSON array] [repos-known yes|no (default yes)]
# repos-known no: the ECR repositories are not in state yet, so the plan has no repository URL
# (the situation before the bootstrap apply, item 29).
make_plan() {
  mkdir -p "$(dirname "$1")"
  jq -n --arg tag "$2" --argjson rc "${3:-[]}" --arg repos "${4:-yes}" '{
    format_version: "1.2",
    variables: {image_tag: {value: $tag}, cpu_architecture: {value: "ARM64"}, region: {value: "us-east-1"}},
    planned_values: {outputs: (if $repos == "yes" then {ecr_repository_urls: {sensitive: false, value: {
      services: "111122223333.dkr.ecr.us-east-1.amazonaws.com/scholarchain-course/services",
      batch: "111122223333.dkr.ecr.us-east-1.amazonaws.com/scholarchain-course/batch"}}} else {} end)},
    resource_changes: $rc}' >"$1"
}

# Terraform outputs the scripts read (fake `terraform output -json <name>`).
write_outputs() {
  jq -n --arg tag "${1:-0000000000000000000000000000000000000000}" '{
    region: "us-east-1",
    image_tag: $tag,
    ecs_cluster_name: "scholarchain-course",
    ecs_service_name: "services",
    services_task_definition_arn: "arn:aws:ecs:us-east-1:111122223333:task-definition/scholarchain-course-services:7",
    graph_service_name: "graph",
    graph_task_definition_arn: "arn:aws:ecs:us-east-1:111122223333:task-definition/scholarchain-course-graph:4",
    ecr_repository_urls: {services: "111122223333.dkr.ecr.us-east-1.amazonaws.com/scholarchain-course/services",
                          batch: "111122223333.dkr.ecr.us-east-1.amazonaws.com/scholarchain-course/batch"},
    cloudfront_url: "https://d1234abcd.cloudfront.net",
    bucket_names: {reports: "scholarchain-course-reports-abc123", logs: "scholarchain-course-logs-abc123"},
    api_token_secret_arn: "arn:aws:secretsmanager:us-east-1:111122223333:secret:scholarchain-course/api-token-AbCdEf",
    batch_task_state_machine_arn: "arn:aws:states:us-east-1:111122223333:stateMachine:scholarchain-course-batch-task",
    batch_task_bounds: {max_task_seconds: 7200, poll_seconds: 30, execution_timeout_seconds: 7800},
    pipeline_state_machine_arn: "arn:aws:states:us-east-1:111122223333:stateMachine:scholarchain-course-bounded-pipeline",
    batch_task_definition_arns: {
      loader: "arn:aws:ecs:us-east-1:111122223333:task-definition/scholarchain-course-loader:3",
      embedding: "arn:aws:ecs:us-east-1:111122223333:task-definition/scholarchain-course-embedding:3",
      "entity-resolution": "arn:aws:ecs:us-east-1:111122223333:task-definition/scholarchain-course-entity-resolution:3"}
  }' >"${FAKE_DIR}/outputs.json"
}

# run_ok <label> <out file> <cmd...>: the command must exit 0.
run_ok() {
  local label="$1" out="$2" status=0
  shift 2
  "$@" >"$out" 2>&1 || status=$?
  [[ "$status" == 0 ]] || fail "${label}: expected exit 0, got ${status}: $(tail -n 40 "$out")"
}

# run_refused <label> <expected message> <cmd...>: the command must exit non-zero with the message.
run_refused() {
  local label="$1" msg="$2" status=0 out="${T}/refused.out"
  shift 2
  "$@" >"$out" 2>&1 || status=$?
  [[ "$status" != 0 ]] || fail "${label}: expected a refusal, got exit 0: $(tail -n 20 "$out")"
  has "$out" "$msg"
  ok "${label}: refused (${msg})"
}

# use_fake_java: a `java` that prints a fixed version (package.sh records `java -version`), first
# on PATH for this test only; the shared fakes directory has no java, so a test that needs a real
# JVM is not affected.
use_fake_java() {
  mkdir -p "${T}/bin"
  printf '#!/bin/sh\necho "openjdk version \\"17.0.0-fake\\"" >&2\n' >"${T}/bin/java"
  chmod +x "${T}/bin/java"
  export PATH="${T}/bin:${PATH}"
}

# Log helpers for the fakes.
reset_fake_logs() { rm -f "${FAKE_DIR}"/{aws,terraform,curl,docker,sbt,sleep,events}.log; }
# Order helper: the first line number of a fixed string in a file (empty when absent).
line_in() { { grep -n -F -- "$2" "$1" || true; } | head -n 1 | cut -d: -f1; }
aws_calls() { cat "${FAKE_DIR}/aws.log" 2>/dev/null || true; }
tf_calls() { cat "${FAKE_DIR}/terraform.log" 2>/dev/null || true; }
no_aws_calls() { [[ ! -s "${FAKE_DIR}/aws.log" ]] || fail "$1: an AWS CLI call was made: $(aws_calls)"; }
no_apply() { if tf_calls | grep -E '^apply ' >/dev/null; then fail "$1: terraform apply was called"; fi; }
