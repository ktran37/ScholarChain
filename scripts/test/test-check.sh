#!/usr/bin/env bash
# Offline tests of scripts/check.sh (decision D3; README Phase 13 work order item 1): the steps run
# in order, each with a "::step::" marker and a result line; the first failed gate stops the run
# with exit 1 and no later step runs (one case per step); a partial run (--skip/--only) prints
# SKIPPED and ends with exit 3 and a "PARTIAL RUN - NOT A PASS" line, never "ALL GATES PASSED";
# usage errors exit 2; logs go to target/check/<utc>/; check.sh writes no test marker and makes
# no AWS call; the datasets step fails when HEAD tracks the validator but the disk lacks it
# (P13-R1-06); every one of the 13 steps runs under run_timed with its stated bound (timeout -k 30,
# no --foreground; P13-R1-10, P13-R2-02), the shell-code steps as check.sh --in-step <step>.
# Runs in a temporary repository whose agent validator, terraform-test script and run-all.sh are
# stubs (so this test never runs the real suites, or itself), with fake sbt,
# terraform, shellcheck, trivy and python3. Real bash -n and jq.
set -euo pipefail
# shellcheck source=scripts/test/lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

setup_repo
cd "$REPO"

# ---------------------------------------------------------------- the temporary repository's stubs
mkdir -p .claude/hooks datasets/scripts "${T}/bin"
cat >.claude/hooks/validate-agent-files.sh <<'EOF'
#!/usr/bin/env bash
set -euo pipefail
echo "fake agent-file validation"
[[ "${FAKE_AGENT_FILES_RC:-0}" == 0 ]] || { echo "VALIDATION FAILED (fake)"; exit "$FAKE_AGENT_FILES_RC"; }
echo "VALIDATION PASSED"
EOF
chmod +x .claude/hooks/validate-agent-files.sh
echo '{"permissions": {}}' >.claude/settings.json
echo '{"mcpServers": {}}' >.mcp.json
echo "datasets: []" >datasets/dataset-manifest.yaml
echo "# fake validator; run by the fake python3" >datasets/scripts/validate_manifest.py
printf '#!/bin/sh\necho "fake dataset script"\n' >datasets/scripts/sample.sh
cat >scripts/test/test-terraform-offline.sh <<'EOF'
#!/usr/bin/env bash
set -euo pipefail
echo "stub terraform test"
exit "${FAKE_TF_TEST_RC:-0}"
EOF
cat >scripts/test/run-all.sh <<'EOF'
#!/usr/bin/env bash
set -euo pipefail
echo "stub run-all $*" >>"${FAKE_DIR}/run-all.log"
exit "${FAKE_RUN_ALL_RC:-0}"
EOF
cat >scripts/test/smoke-local.sh <<'EOF'
#!/usr/bin/env bash
set -euo pipefail
echo "stub smoke-local $*" >>"${FAKE_DIR}/smoke-local.log"
exit "${FAKE_SMOKE_LOCAL_RC:-0}"
EOF
cat >"${T}/bin/shellcheck" <<'EOF'
#!/usr/bin/env bash
printf '%s\n' "$*" >>"${FAKE_DIR}/shellcheck.log"
[[ "${1:-}" != --version ]] || { printf 'ShellCheck (fake)\nversion: 0.0.0-fake\n'; exit 0; }
exit "${FAKE_SHELLCHECK_RC:-0}"
EOF
cat >"${T}/bin/trivy" <<'EOF'
#!/usr/bin/env bash
printf '%s\n' "$*" >>"${FAKE_DIR}/trivy.log"
[[ "${1:-}" != --version ]] || { echo "Version: 0.0.0-fake"; exit "${FAKE_TRIVY_VERSION_RC:-0}"; }
echo "fake trivy config"
exit "${FAKE_TRIVY_RC:-0}"
EOF
cat >"${T}/bin/python3" <<'EOF'
#!/usr/bin/env bash
printf '%s\n' "$*" >>"${FAKE_DIR}/python3.log"
echo "summary: fake dataset validation"
exit "${FAKE_DATASETS_RC:-0}"
EOF
# A logging shim in front of the real timeout (P13-R1-10: how each step is bounded).
# shellcheck disable=SC2016 # $* expands in the shim, not here
printf '#!/usr/bin/env bash\nprintf "%%s\\n" "$*" >>"${FAKE_DIR}/timeout.log"\nexec %q "$@"\n' "$(command -v timeout)" >"${T}/bin/timeout"
chmod +x "${T}/bin/shellcheck" "${T}/bin/trivy" "${T}/bin/python3" "${T}/bin/timeout"
use_fake_java
export PATH="${T}/bin:${PATH}"
MARKER="${REPO}/.claude/.last-test-run"
STEPS=(agent-files json-config shell-syntax shell-lint sbt-check smoke-local datasets terraform-fmt terraform-init
  terraform-validate terraform-test trivy script-tests)

reset_all() { reset_fake_logs; rm -f "${FAKE_DIR}"/{shellcheck,trivy,python3,run-all,smoke-local,timeout}.log; }
C=(bash scripts/check.sh)
# run_status <out> <cmd...>: runs, prints the exit status
run_status() {
  local out="$1" st=0
  shift
  "$@" >"$out" 2>&1 || st=$?
  echo "$st"
}

# ---------------------------------------------------------------- full green run
reset_all
out="${T}/full.out"
st="$(run_status "$out" "${C[@]}")"
[[ "$st" == 0 ]] || fail "full run: exit ${st}: $(tail -n 30 "$out")"
[[ "$(tail -n 1 "$out")" == "check.sh: ALL GATES PASSED (13 steps; logs target/check/"* ]] || fail "last line: $(tail -n 1 "$out")"
prev=0
for s in "${STEPS[@]}"; do
  m="$(line_in "$out" "::step:: ${s}")"
  r="$(line_in "$out" "check.sh: ${s} PASSED (")"
  if ! { [[ -n "$m" && -n "$r" ]] && ((prev < m && m < r)); }; then fail "step ${s}: marker ${m:-none}, result ${r:-none}, previous ${prev}"; fi
  prev="$r"
done
ok "full run: 13 steps in order, each with a ::step:: marker and a PASSED line; last line 'check.sh: ALL GATES PASSED'; exit 0"
LOG_DIR="${REPO}/$(sed -n 's#^check.sh: ALL GATES PASSED (13 steps; logs \(.*\))$#\1#p' "$out")"
[[ -d "$LOG_DIR" && "$LOG_DIR" == "${REPO}/target/check/"* ]] || fail "log dir: ${LOG_DIR}"
[[ "$(find "$LOG_DIR" -maxdepth 1 -name '[0-9][0-9]-*.log' | wc -l | tr -d ' ')" == 13 ]] || fail "expected 13 step logs in ${LOG_DIR}"
[[ "$(grep -c '^check.sh: ' "${LOG_DIR}/summary.txt")" == 14 ]] || fail "summary.txt: $(cat "${LOG_DIR}/summary.txt")"
grep -qx -- "stub smoke-local --build --report-dir ${LOG_DIR}/smoke-local" "${FAKE_DIR}/smoke-local.log" ||
  fail "smoke-local: $(cat "${FAKE_DIR}/smoke-local.log")"
[[ "$(line_in "$out" "check.sh: sbt-check PASSED (")" -lt "$(line_in "$out" "::step:: smoke-local")" ]] || fail "smoke-local does not run after sbt-check"
ok "smoke-local runs right after sbt-check, as scripts/test/smoke-local.sh --build with its evidence under the run's log directory"
has "${LOG_DIR}/01-agent-files.log" "VALIDATION PASSED"
has "${LOG_DIR}/03-shell-syntax.log" "ok   datasets/scripts/sample.sh"
has "${LOG_DIR}/03-shell-syntax.log" "ok   .claude/hooks/validate-agent-files.sh"
ok "logs: one per step under target/check/<utc>/ and summary.txt with the 14 result lines"
grep -qx -- '-batch -no-colors check' "${FAKE_DIR}/sbt.log" || fail "sbt: $(cat "${FAKE_DIR}/sbt.log")"
grep -qx -- '-I datasets/scripts/validate_manifest.py' "${FAKE_DIR}/python3.log" || fail "datasets: $(cat "${FAKE_DIR}/python3.log")"
grep -qx -- 'fmt -check -recursive -no-color' "${FAKE_DIR}/terraform.log" || fail "terraform fmt: $(tf_calls)"
grep -qx -- 'init -input=false -no-color -backend=false -lockfile=readonly' "${FAKE_DIR}/terraform.log" || fail "terraform init: $(tf_calls)"
grep -qx -- 'validate -no-color' "${FAKE_DIR}/terraform.log" || fail "terraform validate: $(tf_calls)"
grep -qx -- 'config --exit-code 1 --skip-check-update infra/terraform' "${FAKE_DIR}/trivy.log" || fail "trivy: $(cat "${FAKE_DIR}/trivy.log")"
grep -q -- '^-x -S warning .claude/hooks/validate-agent-files.sh$' "${FAKE_DIR}/shellcheck.log" || fail "hooks shellcheck: $(cat "${FAKE_DIR}/shellcheck.log")"
grep -q -- '^-x \(.* \)\{0,1\}scripts/check\.sh .*scripts/test/smoke-local\.sh ' "${FAKE_DIR}/shellcheck.log" || fail "scripts shellcheck: $(cat "${FAKE_DIR}/shellcheck.log")"
grep -q -- "^stub run-all ${LOG_DIR}/script-tests$" "${FAKE_DIR}/run-all.log" || fail "run-all: $(cat "${FAKE_DIR}/run-all.log")"
ok "the steps call validate-agent-files --all, jq, bash -n, shellcheck -x (hooks at -S warning), sbt check, the dataset validator, terraform fmt/init -backend=false -lockfile=readonly/validate, trivy --exit-code 1 --skip-check-update and run-all.sh"
# P13-R2-02: all 13 steps are bounded, one bound per step (in STEPS order). The four steps that are
# shell code run as `bash scripts/check.sh --in-step <step>` under run_timed.
BOUNDED=("agent-files|-k 30 600 .claude/hooks/validate-agent-files.sh --all"
  "json-config|-k 30 600 bash scripts/check.sh --in-step json-config"
  "shell-syntax|-k 30 600 bash scripts/check.sh --in-step shell-syntax"
  "shell-lint|-k 30 600 bash scripts/check.sh --in-step shell-lint"
  "sbt-check|-k 30 5400 sbt -batch -no-colors check"
  "smoke-local|-k 30 2400 bash scripts/test/smoke-local.sh --build --report-dir ${LOG_DIR}/smoke-local"
  "datasets|-k 30 600 python3 -I datasets/scripts/validate_manifest.py"
  "terraform-fmt|-k 30 600 bash scripts/check.sh --in-step terraform-fmt"
  "terraform-init|-k 30 900 terraform -chdir=infra/terraform/envs/course init -input=false -no-color -backend=false -lockfile=readonly"
  "terraform-validate|-k 30 600 terraform -chdir=infra/terraform/envs/course validate -no-color"
  "terraform-test|-k 30 1800 bash scripts/test/test-terraform-offline.sh"
  "trivy|-k 30 600 trivy config --exit-code 1 --skip-check-update infra/terraform"
  "script-tests|-k 30 1800 bash scripts/test/run-all.sh ${LOG_DIR}/script-tests")
[[ "${#BOUNDED[@]}" == "${#STEPS[@]}" ]] || fail "the bound table has ${#BOUNDED[@]} rows for ${#STEPS[@]} steps"
for i in "${!STEPS[@]}"; do
  [[ "${BOUNDED[$i]%%|*}" == "${STEPS[$i]}" ]] || fail "bound table row ${i} is ${BOUNDED[$i]%%|*}, not ${STEPS[$i]}"
  want="${BOUNDED[$i]#*|}"
  grep -qxF -- "$want" "${FAKE_DIR}/timeout.log" || fail "step ${STEPS[$i]} not bounded as '${want}': $(cat "${FAKE_DIR}/timeout.log")"
done
[[ "$(grep -c . "${FAKE_DIR}/timeout.log")" == 13 ]] || fail "expected exactly 13 timeout calls (one per step, one environment root): $(cat "${FAKE_DIR}/timeout.log")"
hasnt "${FAKE_DIR}/timeout.log" "--foreground"
ok "P13-R1-10, P13-R2-02: all 13 steps run under timeout -k 30 with a stated bound and without --foreground (their whole process group is stopped at the bound); json-config, shell-syntax, shell-lint and terraform-fmt as check.sh --in-step"
[[ "$(find "${REPO}/target/check" -mindepth 1 -maxdepth 1 | wc -l | tr -d ' ')" == 1 ]] ||
  fail "a full run made more than one log directory (--in-step must make none): $(ls "${REPO}/target/check")"
ok "the --in-step runs write no log directory of their own"
[[ ! -e "$MARKER" ]] || fail "check.sh wrote the test marker"
no_aws_calls "check.sh"
if tf_calls | grep -Eq '^(plan|apply|output|state) '; then fail "check.sh ran a Terraform plan, apply, output or state command: $(tf_calls)"; fi
ok "check.sh writes no test marker, makes no AWS call and never plans or applies"

# ---------------------------------------------------------------- each failed gate stops the run
# fail_case <step> <setup command> <cleanup command>
fail_case() {
  local s="$1" setup="$2" undo="$3" st idx i out="${T}/fail-$1.out"
  reset_all
  eval "$setup"
  st="$(run_status "$out" "${C[@]}")"
  eval "$undo"
  [[ "$st" == 1 ]] || fail "failure at ${s}: exit ${st}, expected 1: $(tail -n 20 "$out")"
  has "$out" "check.sh: ${s} FAILED ("
  [[ "$(tail -n 1 "$out")" == "check.sh: FAILED at ${s}; later steps did not run" ]] || fail "last line: $(tail -n 1 "$out")"
  hasnt "$out" "ALL GATES PASSED"
  idx=-1
  for i in "${!STEPS[@]}"; do [[ "${STEPS[$i]}" != "$s" ]] || idx="$i"; done
  for ((i = idx + 1; i < ${#STEPS[@]}; i++)); do
    hasnt "$out" "::step:: ${STEPS[$i]}"
  done
  [[ ! -e "$MARKER" ]] || fail "marker written after a failure at ${s}"
  ok "a failure at ${s} stops the run: exit 1, 'FAILED at ${s}', no later step runs"
}
fail_case agent-files "export FAKE_AGENT_FILES_RC=1" "unset FAKE_AGENT_FILES_RC"
fail_case json-config "cp .mcp.json '${T}/mcp.bak'; echo '{not json' >.mcp.json" "cp '${T}/mcp.bak' .mcp.json"
fail_case shell-syntax "printf 'if then\n' >scripts/zz-broken.sh" "rm scripts/zz-broken.sh"
fail_case shell-lint "export FAKE_SHELLCHECK_RC=1" "unset FAKE_SHELLCHECK_RC"
fail_case sbt-check "export FAKE_SBT_CHECK_RC=1" "unset FAKE_SBT_CHECK_RC"
fail_case smoke-local "export FAKE_SMOKE_LOCAL_RC=1" "unset FAKE_SMOKE_LOCAL_RC"
fail_case datasets "export FAKE_DATASETS_RC=1" "unset FAKE_DATASETS_RC"
fail_case terraform-fmt "export FAKE_TF_FMT_RC=3" "unset FAKE_TF_FMT_RC"
fail_case terraform-init "export FAKE_TF_INIT_RC=1" "unset FAKE_TF_INIT_RC"
fail_case terraform-validate "export FAKE_TF_VALIDATE_RC=1" "unset FAKE_TF_VALIDATE_RC"
fail_case terraform-test "export FAKE_TF_TEST_RC=1" "unset FAKE_TF_TEST_RC"
fail_case trivy "export FAKE_TRIVY_RC=1" "unset FAKE_TRIVY_RC"
# A failing command that is not the step's last (trivy --version) still fails the step: errexit
# in the runner's subshell (mutant C6).
fail_case trivy "export FAKE_TRIVY_VERSION_RC=1" "unset FAKE_TRIVY_VERSION_RC"
# The same inside an --in-step process: terraform fmt fails, the echo after it must not pass the
# step (errexit of the --in-step dispatch, mutant N33).
fail_case terraform-fmt "export FAKE_TF_FMT_RC=3" "unset FAKE_TF_FMT_RC"
hasnt "${T}/fail-terraform-fmt.out" "terraform fmt -check -recursive: formatted"
fail_case script-tests "export FAKE_RUN_ALL_RC=1" "unset FAKE_RUN_ALL_RC"
fail_case json-config "mv .mcp.json '${T}/mcp.bak'" "mv '${T}/mcp.bak' .mcp.json"
has "${T}/fail-json-config.out" "missing: .mcp.json"
fail_case datasets "mv datasets/scripts/validate_manifest.py '${T}/v.bak'" "mv '${T}/v.bak' datasets/scripts/validate_manifest.py"
ok "a missing .mcp.json, or a dataset manifest without its validator, fails its step"

# ---------------------------------------------------------------- partial runs never read as a pass
reset_all
out="${T}/skip.out"
st="$(run_status "$out" "${C[@]}" --skip sbt-check)"
[[ "$st" == 3 ]] || fail "--skip sbt-check: exit ${st}, expected 3"
has "$out" "check.sh: sbt-check SKIPPED"
[[ "$(tail -n 1 "$out")" == "check.sh: PARTIAL RUN - NOT A PASS (skipped: sbt-check; logs target/check/"* ]] || fail "last line: $(tail -n 1 "$out")"
hasnt "$out" "ALL GATES PASSED"
[[ ! -s "${FAKE_DIR}/sbt.log" ]] || fail "sbt ran although skipped"
has "$out" "check.sh: script-tests PASSED ("
ok "--skip sbt-check: the step prints SKIPPED, the others run, exit 3 and a 'PARTIAL RUN - NOT A PASS' last line"
reset_all
st="$(run_status "$out" "${C[@]}" --only shell-syntax --only json-config)"
[[ "$st" == 3 ]] || fail "--only: exit ${st}, expected 3"
[[ "$(grep -c ' PASSED (' "$out")" == 2 && "$(grep -c ' SKIPPED$' "$out")" == 11 ]] || fail "--only counts: $(cat "$out")"
[[ "$(tail -n 1 "$out")" == "check.sh: PARTIAL RUN - NOT A PASS (skipped: agent-files shell-lint sbt-check smoke-local"* ]] || fail "last line: $(tail -n 1 "$out")"
ok "--only shell-syntax --only json-config: 2 steps run, 11 SKIPPED, exit 3"
reset_all
st="$(run_status "$out" "${C[@]}" --skip sbt-check --skip smoke-local)"
[[ "$st" == 3 ]] || fail "--skip sbt-check --skip smoke-local: exit ${st}"
has "$out" "check.sh: smoke-local SKIPPED"
[[ ! -s "${FAKE_DIR}/smoke-local.log" ]] || fail "smoke-local ran although skipped"
ok "--skip smoke-local: SKIPPED, not run, exit 3"
reset_all
export FAKE_TRIVY_RC=1
st="$(run_status "$out" "${C[@]}" --skip sbt-check)"
unset FAKE_TRIVY_RC
[[ "$st" == 1 ]] || fail "a failure in a partial run: exit ${st}, expected 1"
[[ "$(tail -n 1 "$out")" == "check.sh: FAILED at trivy; later steps did not run" ]] || fail "last line: $(tail -n 1 "$out")"
ok "a failure in a partial run still exits 1 (FAILED at trivy)"

# ---------------------------------------------------------------- usage, --help, --list, datasets absent
for bad in "--skip nosuch" "--only" "--frobnicate" "--skip sbt-check --only trivy" "--in-step" "--in-step sbt-check" \
  "--in-step json-config --skip trivy" "--only trivy --in-step json-config"; do
  # shellcheck disable=SC2086 # the cases are word lists on purpose
  st="$(run_status "$out" "${C[@]}" $bad)"
  [[ "$st" == 2 ]] || fail "usage error '${bad}': exit ${st}, expected 2"
  has "$out" "check.sh: USAGE ERROR"
done
[[ ! -s "${FAKE_DIR}/sbt.log" ]] || fail "--in-step sbt-check ran sbt"
ok "usage errors (unknown step, missing step name, unknown option, --skip with --only, --in-step with a step that is not shell code or with --skip/--only) exit 2"
st="$(run_status "$out" "${C[@]}" --help)"
[[ "$st" == 0 ]] || fail "--help exit ${st}"
has "$out" "Exit codes: 0 every gate passed (full run); 1 a gate failed"
has "$out" "3 partial run"
has "$out" "never writes the test marker"
has "$out" ".claude/hooks/*.sh at severity warning"
st="$(run_status "$out" "${C[@]}" --list)"
[[ "$st" == 0 && "$(tr '\n' ' ' <"$out")" == "${STEPS[*]} " ]] || fail "--list: $(cat "$out")"
ok "--help documents the exit codes, the partial mode, the hook severity and the marker rule; --list prints the 13 steps"
mv datasets "${T}/datasets.bak"
reset_all
out="${T}/nodata.out"
st="$(run_status "$out" "${C[@]}")"
mv "${T}/datasets.bak" datasets
[[ "$st" == 0 ]] || fail "run without datasets/: exit ${st}"
LOG_DIR="${REPO}/$(sed -n 's#^check.sh: ALL GATES PASSED (13 steps; logs \(.*\))$#\1#p' "$out")"
has "${LOG_DIR}/07-datasets.log" "NOT PRESENT: no datasets/dataset-manifest.yaml"
ok "without datasets/ (and none at HEAD) the datasets step says NOT PRESENT (nothing invented) and passes"
# P13-R1-06: once HEAD tracks the validator, a checkout that lacks it on disk fails the step.
commit_all "datasets tracked" >/dev/null
mv datasets "${T}/datasets.bak"
fail_case datasets ":" ":"
mv "${T}/datasets.bak" datasets
has "${T}/fail-datasets.out" "datasets/scripts/validate_manifest.py is tracked at HEAD but missing on disk"
[[ ! -s "${FAKE_DIR}/python3.log" ]] || fail "the validator ran although it is missing"
ok "P13-R1-06: a validator tracked at HEAD but missing on disk fails the datasets step (no NOT PRESENT pass)"
no_aws_calls "check.sh tests"

echo "PASS: ${PASS} checks (scripts/check.sh; offline, fakes and stubs only)"
