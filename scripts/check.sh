#!/usr/bin/env bash
# check.sh - every non-cloud gate of the repository, in one command (owner: infra-engineer;
# decision D3; README Phase 13 work order item 1).
#
# Usage (from the repository root; the script changes to the root itself):
#   scripts/check.sh                      # full run: every step below, in order
#   scripts/check.sh --skip <step> ...    # partial run: every step except the named ones
#   scripts/check.sh --only <step> ...    # partial run: only the named steps
#   scripts/check.sh --list | --help
# --skip and --only may be repeated; they cannot be combined. (--in-step <step> is internal: the
# runner uses it to bound the shell-code steps json-config, shell-syntax, shell-lint and
# terraform-fmt, see "timeout" below; it runs one such step's body, writes no log, and cannot be
# combined with --skip or --only.)
#
# Steps, in this order; each prints "::step:: <name>" and one result line
# "check.sh: <name> PASSED|FAILED|SKIPPED ...", and the run stops at the first failed gate:
#   agent-files         .claude/hooks/validate-agent-files.sh --all (the agent control plane)
#   json-config         jq parse of .claude/settings.json and .mcp.json (read only)
#   shell-syntax        bash -n on scripts/**/*.sh, scripts/test/fakes/*, .claude/hooks/*.sh and
#                       datasets/**/*.sh
#   shell-lint          shellcheck -x on scripts/**/*.sh and scripts/test/fakes/* (every severity),
#                       and on .claude/hooks/*.sh at severity warning: the hooks have info-level
#                       findings today (SC2016, SC2015, SC2013; factory-engineer's files, reported,
#                       not fixed), whose count is printed in the step log
#   sbt-check           sbt -batch -no-colors check: the repository definition of done (scalafmt
#                       checks, Test/compile, every module test and the meta-build tests;
#                       run-status.md override O7). On success sbt itself records the test marker
#                       (build.sbt markTestRunRecord); check.sh never writes it
#   smoke-local         scripts/test/smoke-local.sh --build: builds the services assembly
#                       (sbt "print services/assembly"), starts the real services process in local
#                       mode on 127.0.0.1 with the shipped fixtures and a throw-away token, and runs
#                       scripts/smoke-test.sh against it (health, readiness, a bounded collaboration
#                       query, evidence fetch, Idempotency-Key replay, the 401 path; decision D10).
#                       Needs java 17; no AWS, loopback only; evidence in the step's smoke-local/ dir
#   datasets            python3 -I datasets/scripts/validate_manifest.py: the dataset manifest,
#                       sample and schema validation that exists (its --xml-checks needs cached
#                       XSDs, which a clean checkout fetches over the network, so it is not run).
#                       It fails when the validator is tracked at HEAD but missing on disk
#                       (P13-R1-06); "NOT PRESENT" passes only when HEAD has no validator either.
#                       No other contract or schema validation exists outside sbt; the query
#                       contract extraction (scripts/test/query-contract.sh) runs in script-tests
#   terraform-fmt       terraform fmt -check -recursive in infra/terraform
#   terraform-init      terraform init -backend=false -lockfile=readonly in each environment root
#                       (fetches the pinned provider when it is not installed; the committed lock
#                       file is never rewritten)
#   terraform-validate  terraform validate in each environment root
#   terraform-test      scripts/test/test-terraform-offline.sh (terraform test with a mock provider)
#   trivy               trivy config --exit-code 1 --skip-check-update infra/terraform; offline: the
#                       checks come from trivy's local cache, or from the checks embedded in the
#                       binary when there is no cache (the log says which); no download
#   script-tests        scripts/test/run-all.sh (offline script tests with fakes; sbt-free,
#                       network-free)
#
# Partial mode exists for development only: every skipped step prints SKIPPED, and a run with any
# skipped step ends with "check.sh: PARTIAL RUN - NOT A PASS" and exit code 3, so a partial run can
# never read as a pass. Only a full run can end with the line "check.sh: ALL GATES PASSED".
#
# Exit codes: 0 every gate passed (full run); 1 a gate failed (the run stopped there); 2 usage error
# (unknown option or step, --skip with --only); 3 partial run: every step that ran passed, and at
# least one was skipped.
#
# Logs: target/check/<UTC time>/NN-<step>.log for each step, and summary.txt (the result lines).
# Prerequisites (documented versions in scripts/README.md): bash, git, jq, perl (every step's run_timed
# bound, smoke-local, and test-archive-evidence.sh in script-tests), curl (smoke-local), shellcheck, sbt with java 17,
# python3, terraform, trivy, timeout. No environment variable is required. Network: only what sbt
# (dependency resolution) and terraform init (the pinned provider) fetch.
# It never calls AWS, never runs terraform plan or apply, never writes the test marker, and never
# prints a secret. Every one of the 13 steps has a timeout (sbt-check 5400 s, smoke-local 2400 s,
# terraform-test and script-tests 1800 s, terraform-init 900 s per environment root; agent-files,
# json-config, shell-syntax, shell-lint, datasets, terraform-fmt, trivy 600 s, terraform-validate
# 600 s per environment root) under lib/common.sh run_timed: the step's command and all its
# children (java under the sbt launcher) are one process group, signalled together at the bound,
# KILLed 30 s later if still running; Ctrl-C is forwarded to it (P13-R1-10). The four shell-code
# steps (json-config, shell-syntax, shell-lint, terraform-fmt) are bounded as one process each,
# `bash scripts/check.sh --in-step <step>` (P13-R2-02). A timeout is a failed gate.
set -euo pipefail

# shellcheck source=scripts/lib/common.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib/common.sh"

usage() { sed -n '2,/^set -euo pipefail/p' "${BASH_SOURCE[0]}" | sed '$d' | sed 's/^# \{0,1\}//'; }
usage_error() {
  echo "::fail:: $*" >&2
  echo "check.sh: USAGE ERROR (see --help)" >&2
  exit 2
}

readonly STEPS=(agent-files json-config shell-syntax shell-lint sbt-check smoke-local datasets terraform-fmt
  terraform-init terraform-validate terraform-test trivy script-tests)
# The steps that are shell code (P13-R2-02). A timeout can bound a process, not a shell function, so
# each of them runs as `bash scripts/check.sh --in-step <step>` under run_timed (600 s). --in-step
# is internal: it runs that step's body only, in the repository root, and writes no log directory.
readonly IN_STEPS=(json-config shell-syntax shell-lint terraform-fmt)
readonly IN_STEP_TIMEOUT=600

SKIP=()
ONLY=()
IN_STEP=""
while [[ $# -gt 0 ]]; do
  case "$1" in
    --skip | --only)
      [[ -n "${2:-}" ]] || usage_error "$1 needs a step name"
      contains "$2" "${STEPS[@]}" || usage_error "unknown step '$2' (steps: ${STEPS[*]})"
      if [[ "$1" == --skip ]]; then SKIP+=("$2"); else ONLY+=("$2"); fi
      shift 2
      ;;
    --in-step)
      [[ -n "${2:-}" ]] || usage_error "--in-step needs a step name"
      contains "$2" "${IN_STEPS[@]}" || usage_error "--in-step runs only the shell-code steps (${IN_STEPS[*]}), not '$2'"
      IN_STEP="$2"
      shift 2
      ;;
    --list) printf '%s\n' "${STEPS[@]}"; exit 0 ;;
    -h | --help) usage; exit 0 ;;
    *) usage_error "unknown argument: $1" ;;
  esac
done
((${#SKIP[@]} == 0 || ${#ONLY[@]} == 0)) || usage_error "--skip and --only cannot be combined"
[[ -z "$IN_STEP" ]] || ((${#SKIP[@]} == 0 && ${#ONLY[@]} == 0)) || usage_error "--in-step cannot be combined with --skip or --only"

selected() { # selected <step>: 0 when the step runs in this invocation
  if ((${#ONLY[@]} > 0)); then
    contains "$1" "${ONLY[@]}"
  elif contains "$1" ${SKIP[@]+"${SKIP[@]}"}; then
    return 1
  fi
}

cd "$SC_REPO_ROOT"
LOG_DIR="" # set by the runner below; never in an --in-step run
result() { echo "$*" | tee -a "$SUMMARY"; }

# Files of the shell steps (sorted, so the logs are stable).
script_files() { find scripts -type f \( -name '*.sh' -o -path 'scripts/test/fakes/*' \) | LC_ALL=C sort; }
hook_files() { find .claude/hooks -maxdepth 1 -type f -name '*.sh' | LC_ALL=C sort; }
dataset_shell_files() { if [[ -d datasets ]]; then find datasets -type f -name '*.sh' | LC_ALL=C sort; fi; }
env_roots() { local e; for e in "${SC_KNOWN_ENVS[@]}"; do printf '%s\n' "infra/terraform/envs/${e}"; done; }

# ------------------------------------------------------------------ steps (each runs in a subshell)
# in_step_timed <step>: the shell-code step's body in its own check.sh process, bounded (P13-R2-02).
in_step_timed() { run_timed "$IN_STEP_TIMEOUT" bash scripts/check.sh --in-step "$1"; }

step_agent_files() {
  [[ -x .claude/hooks/validate-agent-files.sh ]] || { echo "missing or not executable: .claude/hooks/validate-agent-files.sh"; return 1; }
  run_timed 600 .claude/hooks/validate-agent-files.sh --all
}

step_json_config() { in_step_timed json-config; }
body_json_config() {
  local f
  require_tools jq
  for f in .claude/settings.json .mcp.json; do
    [[ -f "$f" ]] || { echo "missing: $f"; return 1; }
    jq empty "$f" || { echo "not valid JSON: $f"; return 1; }
    echo "valid JSON: $f"
  done
}

step_shell_syntax() { in_step_timed shell-syntax; }
body_shell_syntax() {
  local f n=0 bad=0
  while IFS= read -r f; do
    n=$((n + 1))
    if bash -n "$f"; then echo "ok   $f"; else echo "FAIL $f"; bad=$((bad + 1)); fi
  done < <(script_files; hook_files; dataset_shell_files)
  echo "bash -n: ${n} file(s), ${bad} failed"
  ((n > 0 && bad == 0))
}

step_shell_lint() { in_step_timed shell-lint; }
body_shell_lint() {
  local files=() hooks=() info f
  require_tools shellcheck
  shellcheck --version | sed -n '2p'
  while IFS= read -r f; do files+=("$f"); done < <(script_files)
  while IFS= read -r f; do hooks+=("$f"); done < <(hook_files)
  echo "shellcheck -x (every severity): ${#files[@]} file(s) under scripts/"
  shellcheck -x "${files[@]}" || return 1
  if ((${#hooks[@]} > 0)); then
    echo "shellcheck -x -S warning: ${#hooks[@]} hook file(s) under .claude/hooks/ (owner factory-engineer)"
    shellcheck -x -S warning "${hooks[@]}" || return 1
    info="$(shellcheck -x -f gcc "${hooks[@]}" 2>/dev/null | grep -c . || true)"
    echo "note: the hooks have ${info} finding(s) below severity warning at the default severity (reported, not fixed: factory-engineer's files)"
  fi
  echo "shellcheck: passed"
}

step_sbt_check() {
  require_tools sbt java
  run_timed 5400 sbt -batch -no-colors check
}

step_smoke_local() {
  run_timed 2400 bash scripts/test/smoke-local.sh --build --report-dir "${LOG_DIR}/smoke-local"
}

step_datasets() {
  local validator="datasets/scripts/validate_manifest.py"
  # P13-R1-06: a validator that HEAD tracks but the disk lacks (a deleted datasets/ tree) fails;
  # "NOT PRESENT" passes only for a checkout whose HEAD has no validator either.
  if [[ ! -e "$validator" ]] && git cat-file -e "HEAD:${validator}" 2>/dev/null; then
    echo "${validator} is tracked at HEAD but missing on disk; restore it (git checkout -- datasets)"
    return 1
  fi
  if [[ ! -e "$validator" && ! -e datasets/dataset-manifest.yaml ]]; then
    echo "NOT PRESENT: no datasets/dataset-manifest.yaml and no ${validator}, neither on disk nor at HEAD; nothing to validate"
    return 0
  fi
  [[ -f "$validator" ]] || { echo "datasets/dataset-manifest.yaml exists but ${validator} does not"; return 1; }
  require_tools python3
  echo "python3 -I ${validator} (without --xml-checks: needs the cached XSDs, fetched over the network on a clean checkout)"
  run_timed 600 python3 -I "$validator"
}

step_terraform_fmt() { in_step_timed terraform-fmt; }
body_terraform_fmt() {
  require_tools terraform
  terraform -chdir=infra/terraform fmt -check -recursive -no-color
  echo "terraform fmt -check -recursive: formatted"
}

step_terraform_init() {
  local r
  require_tools terraform
  while IFS= read -r r; do
    echo "terraform init -backend=false -lockfile=readonly in ${r}"
    run_timed 900 terraform -chdir="$r" init -input=false -no-color -backend=false -lockfile=readonly
  done < <(env_roots)
}

step_terraform_validate() {
  local r
  require_tools terraform
  while IFS= read -r r; do
    echo "terraform validate in ${r}"
    run_timed 600 terraform -chdir="$r" validate -no-color
  done < <(env_roots)
}

step_terraform_test() {
  run_timed 1800 bash scripts/test/test-terraform-offline.sh
}

step_trivy() {
  local out="${LOG_DIR}/trivy-config.out" rc
  require_tools trivy
  trivy --version
  set +e
  run_timed 600 trivy config --exit-code 1 --skip-check-update infra/terraform >"$out" 2>&1
  rc=$?
  set -e
  cat "$out"
  if grep -q 'Falling back to embedded checks' "$out"; then
    echo "note: trivy used the checks embedded in its binary (no local checks cache); nothing was downloaded (--skip-check-update)"
  else
    echo "note: trivy used its local checks cache; nothing was downloaded (--skip-check-update)"
  fi
  return "$rc"
}

step_script_tests() {
  run_timed 1800 bash scripts/test/run-all.sh "${LOG_DIR}/script-tests"
}

# ------------------------------------------------------------------ --in-step (internal)
# errexit is on (set -euo pipefail above), so the body's first failing command ends this process
# with its status, which run_timed returns to the step.
if [[ -n "$IN_STEP" ]]; then
  "body_${IN_STEP//-/_}"
  exit 0
fi

# ------------------------------------------------------------------ runner
STAMP="$(date -u +%Y%m%dT%H%M%SZ)"
LOG_DIR="${SC_REPO_ROOT}/target/check/${STAMP}"
mkdir -p "$LOG_DIR"
SUMMARY="${LOG_DIR}/summary.txt"
: >"$SUMMARY"
SKIPPED=()
n=0
for s in "${STEPS[@]}"; do
  n=$((n + 1))
  step "$s"
  log="${LOG_DIR}/$(printf '%02d' "$n")-${s}.log"
  if ! selected "$s"; then
    SKIPPED+=("$s")
    result "check.sh: ${s} SKIPPED"
    continue
  fi
  start=$SECONDS
  set +e
  # errexit inside the subshell: the first failing command of a step fails the step.
  (
    set -e
    "step_${s//-/_}"
  ) >"$log" 2>&1
  rc=$?
  set -e
  secs=$((SECONDS - start))
  if ((rc == 0)); then
    result "check.sh: ${s} PASSED (${secs} s; log ${log#"${SC_REPO_ROOT}/"})"
  else
    tail -n 40 "$log" >&2
    why="exit ${rc}"
    ((rc != 124 && rc != 137)) || why="timed out (exit ${rc})"
    result "check.sh: ${s} FAILED (${why}; ${secs} s; log ${log#"${SC_REPO_ROOT}/"})"
    result "check.sh: FAILED at ${s}; later steps did not run"
    exit 1
  fi
done

if ((${#SKIPPED[@]} > 0)); then
  result "check.sh: PARTIAL RUN - NOT A PASS (skipped: ${SKIPPED[*]}; logs ${LOG_DIR#"${SC_REPO_ROOT}/"})"
  exit 3
fi
result "check.sh: ALL GATES PASSED (${#STEPS[@]} steps; logs ${LOG_DIR#"${SC_REPO_ROOT}/"})"
