#!/usr/bin/env bash
# mutants.sh - mutation runs for the offline script tests (owner: infra-engineer; Phase 13 rule 3:
# each new test is shown to fail on the defect it guards). It holds the mutants of P13-WO-01
# (folded in from the former target/p13-wo-01/mutate.sh, P13-R1-07), P13-WO-02, P13-REPAIR-01,
# P13-REPAIR-02 and P13-REPAIR-04.
#
# For each mutant: a fresh copy of scripts/, one or more literal find-and-replace edits in one file
# (each find text must occur exactly once), then the guarding test runs against the copy
# (SC_TEST_SCRIPTS_SRC, scripts/test/lib.sh). The two terraform-test mutants instead edit
# infra/terraform/envs/course/tests/image_tag_change.tftest.hcl in a copy of scripts/ and
# infra/terraform (the provider directory is linked, not copied) and run that copy's
# test-terraform-offline.sh. A mutant is KILLED when the test fails. Before the mutants, every test
# named below runs once against an unmutated copy and must pass (so a kill is caused by the
# mutation, not by the copy).
#
# Usage: scripts/test/mutants.sh [--log-dir <dir>] [<test file name>...]
#   <test file name>  run only the mutants of these tests (for example test-run-experiment.sh)
#   --log-dir         default target/mutants/<UTC>; one log per baseline and per mutant, summary.txt
# Exit codes: 0 every baseline passed and every mutant was applied and killed; 1 otherwise;
# 2 usage error. Offline: no AWS, no network, no sbt (the tests' own rules; the terraform-test
# mutants need the provider that terraform init installed in infra/terraform/envs/course).
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd -P)"
LOG_DIR=""
ONLY=()
while [[ $# -gt 0 ]]; do
  case "$1" in
    --log-dir) [[ -n "${2:-}" ]] || { echo "--log-dir needs a value" >&2; exit 2; }; LOG_DIR="$2"; shift 2 ;;
    -h | --help) sed -n '2,/^set -euo pipefail/p' "${BASH_SOURCE[0]}" | sed '$d' | sed 's/^# \{0,1\}//'; exit 0 ;;
    -*) echo "unknown option $1" >&2; exit 2 ;;
    *) ONLY+=("$1"); shift ;;
  esac
done
[[ -n "$LOG_DIR" ]] || LOG_DIR="${ROOT}/target/mutants/$(date -u +%Y%m%dT%H%M%SZ)"
mkdir -p "$LOG_DIR"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
SUMMARY="${LOG_DIR}/summary.txt"
: >"$SUMMARY"
say() { echo "$*" | tee -a "$SUMMARY"; }

selected() { # selected <test name>
  local t
  ((${#ONLY[@]} > 0)) || return 0
  for t in "${ONLY[@]}"; do [[ "$t" == "$1" ]] && return 0; done
  return 1
}
test_path() { # test_path <test name>: scripts/test/<name> or scripts/emr/<name>
  if [[ -f "${ROOT}/scripts/test/$1" ]]; then echo "${ROOT}/scripts/test/$1"; else echo "${ROOT}/scripts/emr/$1"; fi
}

N=0
KILLED=0
BAD=0
BASELINED=" "
baseline() { # baseline <test name>: the test passes against an unmutated copy
  local t="$1" rc=0
  [[ "$BASELINED" != *" ${t} "* ]] || return 0
  rm -rf "${WORK}/copy"
  cp -R "${ROOT}/scripts" "${WORK}/copy"
  SC_TEST_SCRIPTS_SRC="${WORK}/copy" bash "$(test_path "$t")" >"${LOG_DIR}/baseline-${t%.sh}.log" 2>&1 || rc=$?
  if ((rc == 0)); then
    say "BASELINE PASS ${t}"
  else
    say "BASELINE FAIL ${t} (exit ${rc}; log baseline-${t%.sh}.log)"
    BAD=$((BAD + 1))
  fi
  BASELINED="${BASELINED}${t} "
}

# apply_edits <file> <find> <replace> [<find> <replace>]...: every find text must occur exactly
# once (checked before any edit); prints the problem and returns 1 otherwise.
apply_edits() {
  local file="$1" count
  shift
  local args=("$@") i
  for ((i = 0; i < ${#args[@]}; i += 2)); do
    count="$(FIND="${args[$i]}" perl -0777 -ne '$c = () = /\Q$ENV{FIND}\E/g; print $c' "$file")"
    [[ "$count" == 1 ]] || { echo "the find text $((i / 2 + 1)) occurs ${count} times, expected once"; return 1; }
  done
  for ((i = 0; i < ${#args[@]}; i += 2)); do
    FIND="${args[$i]}" REPL="${args[$((i + 1))]}" perl -0777 -pi -e 's/\Q$ENV{FIND}\E/$ENV{REPL}/' "$file"
  done
}

# verdict <id> <test name> <exit status> <log> <defect>
verdict() {
  if (($3 != 0)); then
    KILLED=$((KILLED + 1))
    say "KILLED $1 ($2 exit $3: $(grep -m 1 '^FAIL' "$4" | cut -c1-160)): $5"
  else
    say "SURVIVED $1 ($2 passed): $5"
    BAD=$((BAD + 1))
  fi
}

# mutant <id> <test name> <file under scripts/> <find> <replace> <defect it represents>
mutant() { mutant_pairs "$1" "$2" "$3" "$6" "$4" "$5"; }

# mutant_pairs <id> <test name> <file under scripts/> <defect> <find> <replace> [<find> <replace>]...
mutant_pairs() {
  local id="$1" t="$2" file="$3" desc="$4" why rc=0
  shift 4
  selected "$t" || return 0
  baseline "$t"
  N=$((N + 1))
  rm -rf "${WORK}/copy"
  cp -R "${ROOT}/scripts" "${WORK}/copy"
  if ! why="$(apply_edits "${WORK}/copy/${file}" "$@")"; then
    say "NOT APPLIED ${id} (${file}: ${why}): ${desc}"
    BAD=$((BAD + 1))
    return 0
  fi
  SC_TEST_SCRIPTS_SRC="${WORK}/copy" bash "$(test_path "$t")" >"${LOG_DIR}/${id}.log" 2>&1 || rc=$?
  verdict "$id" "$t" "$rc" "${LOG_DIR}/${id}.log" "$desc"
}

# tf_copy: ${WORK}/tf = a copy of scripts/ and infra/terraform (no .terraform, no state), with the
# installed provider directory of envs/course linked in (test-terraform-offline.sh -plugin-dir).
TFTEST=infra/terraform/envs/course/tests/image_tag_change.tftest.hcl
tf_copy() {
  rm -rf "${WORK}/tf"
  mkdir -p "${WORK}/tf/infra" "${WORK}/tf/infra/terraform/envs/course/.terraform"
  cp -R "${ROOT}/scripts" "${WORK}/tf/scripts"
  (cd "${ROOT}/infra" && tar --exclude .terraform --exclude 'terraform.tfstate*' -cf - terraform) | (cd "${WORK}/tf/infra" && tar -xf -)
  mkdir -p "${WORK}/tf/infra/terraform/envs/course/.terraform"
  ln -s "${ROOT}/infra/terraform/envs/course/.terraform/providers" "${WORK}/tf/infra/terraform/envs/course/.terraform/providers"
}
TF_BASELINED=0
# tf_mutant <id> <find> <replace> <defect>: one literal edit of the tftest file in the copy.
tf_mutant() {
  local id="$1" desc="$4" why rc=0 t=test-terraform-offline.sh
  selected "$t" || return 0
  if ((TF_BASELINED == 0)); then
    tf_copy
    if bash "${WORK}/tf/scripts/test/test-terraform-offline.sh" >"${LOG_DIR}/baseline-test-terraform-offline.log" 2>&1; then
      say "BASELINE PASS ${t}"
    else
      say "BASELINE FAIL ${t} (log baseline-test-terraform-offline.log)"
      BAD=$((BAD + 1))
    fi
    TF_BASELINED=1
  fi
  N=$((N + 1))
  tf_copy
  if ! why="$(apply_edits "${WORK}/tf/${TFTEST}" "$2" "$3")"; then
    say "NOT APPLIED ${id} (${TFTEST}: ${why}): ${desc}"
    BAD=$((BAD + 1))
    return 0
  fi
  bash "${WORK}/tf/scripts/test/test-terraform-offline.sh" >"${LOG_DIR}/${id}.log" 2>&1 || rc=$?
  verdict "$id" "$t" "$rc" "${LOG_DIR}/${id}.log" "$desc"
}

# shellcheck disable=SC2016 # the find and replace texts are literal script source
{
  # ------------------------------------------------------------------ P13-WO-01 (P13-R1-07)
  # P12-R6-03: the selected workspace must be default
  mutant W1 test-plan.sh plan.sh $'\nrequire_default_workspace "$ROOT"\n' $'\n' "plan.sh skips the workspace check"
  mutant W2 test-deploy.sh deploy.sh $'\nrequire_default_workspace "$ROOT"\n' $'\n' "deploy.sh skips the workspace check"
  mutant W3 test-rollback.sh rollback.sh $'\nrequire_default_workspace "$ROOT"\n' $'\n' "rollback.sh skips the workspace check"
  mutant W4 test-cleanup.sh cleanup.sh $'\nrequire_default_workspace "$ROOT"\n' $'\n' "cleanup.sh skips the workspace check"
  mutant W5 test-plan.sh lib/common.sh '[[ "$ws" == "default" ]] ||' 'true ||' "any workspace is accepted"
  # P12-R6-04, -05: rollback record and import drift
  mutant B1 test-rollback.sh rollback.sh 'previousImageTag:$prev, headSha:$head, ' '' "rollback.json lacks headSha and previousImageTag"
  mutant B2 test-rollback.sh rollback.sh '| select((.change.actions != ["no-op"] and .change.actions != ["read"]) or .change.importing != null)' \
    '| select(.change.actions != ["no-op"] and .change.actions != ["read"])' "an importing entry is not drift"
  mutant B3 test-rollback.sh rollback.sh '(importing | not) and (' 'true and (' "an importing entry passes the rollback filter"
  # D7: cleanup preserve list
  mutant K1 test-cleanup.sh cleanup.sh $'\npreserve_prefixes\n' $'\n' "the evidence and log-export prefixes are not downloaded"
  mutant_pairs K2 test-cleanup.sh cleanup.sh "the preserve list is printed only at the end" \
    $'\nprint_preserve_list\n' $'\n' $'\nok "cleanup complete;' $'\nprint_preserve_list\nok "cleanup complete;'
  mutant K3 test-cleanup.sh cleanup.sh '[[ "$got" == "$want" ]] ||' 'true ||' "an incomplete download is accepted"
  mutant K4 test-cleanup.sh cleanup.sh 'n="$(prefix_count "$p")" || exit 1' 'n="$(prefix_count "$p" | cat || true)"' "an unlistable prefix is swallowed"
  # D4: package.sh and its reuse by deploy.sh
  mutant G1 test-package.sh package.sh '((ALLOW_DIRTY == 1)) || die "source tree is dirty' 'true || die "source tree is dirty' "a dirty tree is packaged without --allow-dirty"
  mutant G2 test-package.sh package.sh $'\nTAG="$COMMIT"\n' $'\nTAG="${COMMIT:0:12}"\n' "the tag is a short SHA"
  mutant G3 test-package.sh package.sh 'TAG="${COMMIT}-dirty"' 'TAG="${COMMIT}"' "a dirty build has no -dirty tag"
  mutant G4 test-package.sh package.sh '((${#JARS[@]} == ${#SBT_PROJECTS[@]})) || {' 'true || {' "a missing assembly jar is not noticed"
  mutant D2 test-deploy.sh deploy.sh 'if [[ "$tag" == *-dirty ||' 'if false && [[ "$tag" == *-dirty ||' "a -dirty tag is deployed"
  mutant D3 test-deploy.sh deploy.sh $'[[ "$(jq -r \'.dirty\' "$m")" == "false" ]] ||' 'true ||' "a manifest saying dirty: true is deployed"
  mutant D4 test-deploy.sh deploy.sh '[[ "$local_id" == "$PKG_IMAGE_ID" ]] ||' 'true ||' "a changed local image is pushed"
  mutant D5 test-deploy.sh deploy.sh '[[ "$path" == jars/* && -f "${dir}/${path}" && "$(sha256_of "${dir}/${path}")" == "$sum" ]] ||' 'true ||' "a tampered jar is accepted"
  # D3: check.sh
  mutant C3 test-check.sh check.sh $'later steps did not run"\n    exit 1\n' $'later steps did not run"\n' "a failed gate does not stop the run"
  mutant C4 test-check.sh check.sh $'\n  exit 3\n' $'\n  exit 0\n' "a partial run exits 0"
  mutant C5 test-check.sh check.sh 'result "check.sh: PARTIAL RUN - NOT A PASS' 'result "check.sh: ALL GATES PASSED' "a partial run says ALL GATES PASSED"
  mutant C6 test-check.sh check.sh $'(\n    set -e\n' $'(\n' "a step's failing command does not fail the step"
  mutant C7 test-check.sh check.sh 'trivy config --exit-code 1 --skip-check-update infra/terraform >"$out"' 'trivy config --skip-check-update infra/terraform >"$out"' "trivy findings do not fail the gate"
  # Phase 13 rule 2: timeouts
  mutant T1 test-common.sh lib/common.sh 'awsd() { timeout --foreground -k "$SC_TIMEOUT_KILL_AFTER" "$SC_AWS_CALL_TIMEOUT" aws' 'awsd() { aws' "awsd calls run without a timeout"
  # P12-R6-02: the no-drift plan in the offline terraform test
  tf_mutant F1 $'run "no_drift_plan_at_revision_a" {\n  command = plan\n  variables {\n    image_tag = "0123456789abcdef0123456789abcdef01234567"' \
    $'run "no_drift_plan_at_revision_a" {\n  command = plan\n  variables {\n    image_tag = "89abcdef0123456789abcdef0123456789abcdef"' "the no-drift run plans another revision"
  tf_mutant F2 'run "no_drift_plan_at_revision_a"' 'run "renamed_run"' "the no-drift run is missing"

  # ------------------------------------------------------------------ P13-WO-02
  # smoke-test.sh local target (D10)
  mutant S1 test-smoke-test.sh smoke-test.sh '[[ "$tok_canon" != "${SC_REPO_ROOT}/"* ]] ||' 'true ||' "a token file inside the repository is accepted"
  mutant S2 test-smoke-test.sh smoke-test.sh '[[ "$token" != REPLACE_WITH* ]] || exit 7' 'true' "the placeholder token line is not recognised"
  mutant S3 test-smoke-test.sh smoke-test.sh '((n == 1)) || exit 6' 'true' "a token file with two token lines is accepted"
  mutant S4 test-smoke-test.sh smoke-test.sh '^http://(127\.0\.0\.1|localhost):[1-9][0-9]{0,4}$' '^https?://[a-z0-9.]+:[1-9][0-9]{0,4}$' "a non-loopback local URL is accepted"
  mutant S5 test-smoke-test.sh smoke-test.sh '[[ -z "$ENVIRONMENT" && -z "$SECRET_ID" && -z "$BASE_URL" && "$DEPLOYER_PROFILE_GIVEN" == 0 ]] ||' 'true ||' "the local target mixes with deployed options"
  mutant S6 test-smoke-test.sh smoke-test.sh '--no-topic) TOPICS=(); TOPICS_GIVEN=1; shift ;;' '--no-topic) shift ;;' "--no-topic still sends the default topic"
  # check.sh smoke-local step
  mutant C1 test-check.sh check.sh 'sbt-check smoke-local datasets' 'sbt-check datasets' "check.sh does not run the local smoke test"
  mutant C2 test-check.sh check.sh 'smoke-local.sh --build --report-dir' 'smoke-local.sh --report-dir' "check.sh runs the smoke test on a possibly stale jar"
  # run-experiment.sh (D5)
  mutant E1 test-run-experiment.sh run-experiment.sh 'require_clean_tree' 'true' "a dirty tree is accepted"
  mutant E2 test-run-experiment.sh run-experiment.sh 'git -C "$SC_REPO_ROOT" ls-files --error-unmatch -- "$MANIFEST_REL" >/dev/null 2>&1 ||' 'true ||' "an untracked manifest is not reported as such"
  mutant E3 test-run-experiment.sh run-experiment.sh '[[ "$(record_value "$SC_RECORD_CANON" manifest-sha256)" == "$MANIFEST_SHA" ]] ||' 'true ||' "a record quoting another manifest sha256 is accepted"
  mutant E4 test-run-experiment.sh run-experiment.sh '[[ "$record_rel" =~ ^[^/]+/human-gate-experiment-${ID}\.md$ ]] ||' 'true ||' "a misnamed approval record is accepted"
  mutant E5 test-run-experiment.sh run-experiment.sh '      timeout -k "$KILL_AFTER_SECONDS" "$WALL" "${CMD[@]}"' '      timeout -k "$KILL_AFTER_SECONDS" "$WALL" "${CMD[@]}" || timeout -k "$KILL_AFTER_SECONDS" "$WALL" "${CMD[@]}"' "a failed command is retried"
  mutant E6 test-run-experiment.sh run-experiment.sh 'timeout -k "$KILL_AFTER_SECONDS" "$WALL" "${CMD[@]}"' '"${CMD[@]}"' "the command runs without the wall-clock timeout"
  mutant E7 test-run-experiment.sh run-experiment.sh 'if ((TOTAL <= MAXQ)); then BOUND_OK=true' 'if true; then BOUND_OK=true' "a query count above maxTotalQueries passes"
  mutant E8 test-run-experiment.sh run-experiment.sh 'awk -v a="$COST" -v b="$MAX_COST"' 'awk -v a="0" -v b="$MAX_COST"' "a cost bound above the record's ceiling passes"
  mutant E9 test-run-experiment.sh run-experiment.sh '[[ -z "$(ls -A "$OUT_DIR")" ]] || die "outputDir' 'true || die "outputDir' "raw results in a non-empty outputDir can be overwritten"
  mutant E10 test-run-experiment.sh lib/json-schema-subset.jq 'elif (($s | keys) - known | length) > 0 then' 'elif false then' "an unsupported schema keyword is silently ignored"
  mutant E11 test-run-experiment.sh lib/json-schema-subset.jq '(if ($s | has("pattern")) and (test($s.pattern) | not)' '(if false' "string patterns are not checked"
  mutant E12 test-run-experiment.sh run-experiment.sh 'require_source_sha "$(record_value "$SC_RECORD_CANON" git-sha)"' 'SC_SOURCE_SHA="$(record_value "$SC_RECORD_CANON" git-sha)"' "the approved commit is not bound to HEAD"
  # archive-evidence.sh (D6)
  mutant A1 test-archive-evidence.sh archive-evidence.sh '(?!127311923021\b|111122223333\b)' '(?!111122223333\b)' "the public ELB account is redacted"
  mutant A2 test-archive-evidence.sh archive-evidence.sh '  counts="$(redact_file "${OUT}/${2}")"' '  counts="0 0"' "copied files are not redacted"
  mutant A3 test-archive-evidence.sh archive-evidence.sh '(AROA|AIDA|AKIA|ASIA)' '(AIDA|AKIA|ASIA)' "AROA unique IDs are not masked"
  mutant A4 test-archive-evidence.sh archive-evidence.sh '*.tfstate*) echo "Terraform state"' '*.tfstate.*) echo "Terraform state"' "a terraform.tfstate file is copied"
  mutant A5 test-archive-evidence.sh archive-evidence.sh 'case "/${p}/" in */.terraform/*) echo ".terraform directory"; return ;; esac' ':' "files under .terraform/ are copied"
  mutant A6 test-archive-evidence.sh archive-evidence.sh 'note_absent() {' 'note_absent() { return 0;' "absent items are not listed"
  mutant A7 test-archive-evidence.sh archive-evidence.sh '[[ -z "$(ls -A "$OUT")" ]] || die "--out' 'true || die "--out' "a non-empty --out is accepted"
  mutant A8 test-archive-evidence.sh archive-evidence.sh 'if ! [[ "$existing" =~ ^[0-9]+$ && "$existing" == 0 ]]; then' 'if false; then' "an upload overwrites a non-empty evidence prefix"
  mutant A9 test-archive-evidence.sh archive-evidence.sh 'dest="${cat}/$(redact_path "$src")"' 'dest="${cat}/${src}"' "destination paths are not redacted"
  mutant A10 test-archive-evidence.sh archive-evidence.sh '*.plan.json | *.tfplan.json | plan.json | no-drift.json)' '*.plan.json | *.tfplan.json | no-drift.json)' "deploy.sh's plan.json is copied"
  # Gap check, item 3 (plan.sh)
  mutant P1 test-plan.sh plan.sh '>"${BASE}.plan-record.json"' '>/dev/null' "no plan record is written"
  mutant P2 test-plan.sh lib/common.sh 'SC_CALLER_ACCOUNT_MASKED="********${acct:8:4}"' 'SC_CALLER_ACCOUNT_MASKED="$acct"' "the full account ID is printed and recorded"
  mutant P3 test-plan.sh plan.sh 'plan_sensitive_changes "$PLAN_JSON"' 'SC_PLAN_IAM_CHANGES=0' "the IAM and stateful-resource summary is not printed"
  mutant P4 test-plan.sh lib/common.sh '"aws_dynamodb_table",' '' "a DynamoDB table is not treated as stateful"
  # Gap check, item 4 (deploy.sh)
  mutant D1 test-deploy.sh deploy.sh 'region:$region, planKind' 'planKind' "deployment.json lacks the Region"
  # Gap check, item 6 (run-bounded-pipeline.sh) and the AWS call timeouts (rule 2)
  mutant R1 test-run-bounded-pipeline-workflow.sh run-bounded-pipeline.sh 'hadoopRunId:(if $runId == "" then null else $runId end)' 'hadoopRunId:null' "the Hadoop run ID is not recorded"
  mutant R2 test-run-bounded-pipeline-workflow.sh run-bounded-pipeline.sh 'outputs:{outputRoot:$outRoot' 'outputs:{outputRootX:$outRoot' "the output locations are not recorded"
  mutant R3 test-run-bounded-pipeline-workflow.sh run-bounded-pipeline.sh '  timeout --foreground -k "$AWS_KILL_AFTER_SECONDS" "$t" aws "$@"' '  command aws "$@"' "AWS calls of run-bounded-pipeline.sh run without a timeout"
  mutant Q1 test-run-bounded-spark.sh run-bounded-spark.sh '  timeout --foreground -k "$AWS_KILL_AFTER_SECONDS" "$t" aws "$@"' '  command aws "$@"' "AWS calls of run-bounded-spark.sh run without a timeout"
  mutant Q2 test-run-bounded-spark.sh run-bounded-spark.sh '[[ "${2:-}" != wait ]] || t="$AWS_WAIT_TIMEOUT_SECONDS"' ':' "aws emr wait gets the 120 s bound and is cut off"

  # ------------------------------------------------------------------ P13-REPAIR-01
  # P13-R1-01: plan and state JSON never copied
  mutant N1 test-archive-evidence.sh archive-evidence.sh '*.plan.json | *.tfplan.json | plan.json | no-drift.json)' '*.plan.json | plan.json | no-drift.json)' "cleanup.sh's *.tfplan.json is copied"
  mutant N2 test-archive-evidence.sh archive-evidence.sh '*.plan.json | *.tfplan.json | plan.json | no-drift.json)' '*.plan.json | *.tfplan.json | plan.json)' "rollback.sh's no-drift.json is copied"
  mutant N3 test-archive-evidence.sh archive-evidence.sh 'if jq -e -s "$TF_PLAN_JSON_JQ" "$p" >/dev/null 2>&1; then' 'if false; then' "plan JSON under another name is copied"
  mutant N4 test-archive-evidence.sh archive-evidence.sh 'if jq -e -s "$TF_STATE_JSON_JQ" "$p" >/dev/null 2>&1; then' 'if false; then' "a state file under another name is copied"
  mutant N5 test-archive-evidence.sh archive-evidence.sh '*.tfstate*) echo "Terraform state"' '*.tfstate | *.tfstate.*) echo "Terraform state"' "a *.tfstate-<suffix> copy is copied"
  # P13-R1-02: e-mail redaction
  mutant N6 test-archive-evidence.sh archive-evidence.sh '\$e += ${REDACT_EMAIL}; ' '' "e-mail addresses stay in file contents"
  mutant N7 test-archive-evidence.sh archive-evidence.sh '"${REDACT_ACCOUNT}; ${REDACT_UNIQUE_ID}; ${REDACT_EMAIL}" |' '"${REDACT_ACCOUNT}; ${REDACT_UNIQUE_ID}" |' "e-mail addresses stay in destination paths"
  mutant N8 test-archive-evidence.sh archive-evidence.sh '"${counts% *}" "${counts#* }"' '"${counts% *}" 0' "INDEX.md does not count e-mail redactions"
  # P13-R1-03: files that are not text
  mutant N9 test-archive-evidence.sh archive-evidence.sh '*.gz | *.tgz | *.zip' '*.tgz | *.zip' "a .gz file whose bytes look like text is copied"
  mutant N10 test-archive-evidence.sh archive-evidence.sh 'is_text "$p" || echo "not redactable: not a text file' 'true || echo "not redactable: not a text file' "a binary file is copied unredacted"
  # P13-R1-04: the least-privilege table cites steps that exist
  mutant N11 test-doc-citations.sh deploy.sh '  step "verify the deployed revision"' '  step "verify revision"' "a cited step is renamed and the table goes stale"
  # P13-R1-06: datasets step
  mutant N12 test-check.sh check.sh 'if [[ ! -e "$validator" ]] && git cat-file -e "HEAD:${validator}" 2>/dev/null; then' 'if false; then' "a deleted datasets/ tree passes as NOT PRESENT"
  # P13-R1-09: cleanup object counts
  mutant N13 test-cleanup.sh cleanup.sh '[.[] | select(endswith("/") | not)] | length' 'length' "folder markers are counted as objects and --execute refuses forever"
  mutant N14 test-cleanup.sh cleanup.sh "--query 'Contents[].Key' --output json)" "--query 'Contents[].Key' --output text)" "the key list is read as whitespace-separated text"
  # P13-R1-10: timeouts
  mutant N15 test-common.sh lib/common.sh '    timeout -k "$SC_TIMEOUT_KILL_AFTER" "$secs" "$@" </dev/null &' '    timeout --foreground -k "$SC_TIMEOUT_KILL_AFTER" "$secs" "$@" </dev/null &' "run_timed signals only the command; its child survives"
  mutant N23 test-common.sh lib/common.sh '$SIG{INT} = "DEFAULT"; ' '' "a script under run_timed inherits INT as ignored and its INT trap never runs"
  mutant N16 test-common.sh lib/common.sh $'trap \'kill -TERM -- "-$_SC_TIMED_PID" 2>/dev/null || kill -TERM "$_SC_TIMED_PID" 2>/dev/null || true\' INT TERM' "trap ':' INT TERM" "a TERM to the script is not forwarded to the timed group"
  mutant N17 test-common.sh lib/common.sh 'aws_t() { timeout --foreground -k "$SC_TIMEOUT_KILL_AFTER" "$SC_AWS_CALL_TIMEOUT"' 'aws_t() { timeout --foreground "$SC_AWS_CALL_TIMEOUT"' "an AWS call that ignores TERM is never killed"
  mutant N18 test-check.sh check.sh 'run_timed 5400 sbt' 'timeout --foreground 5400 sbt' "sbt-check leaves java running after a timeout"
  mutant N19 test-deploy.sh deploy.sh 'run_timed "$SC_DOCKER_PUSH_TIMEOUT" docker push' 'timeout --foreground "$SC_DOCKER_PUSH_TIMEOUT" docker push' "docker push runs with --foreground and no kill-after"
  mutant N20 test-run-bounded-spark.sh run-bounded-spark.sh '"--kill-after=${KILL_AFTER_SECONDS}" "$FETCH_STEP_TIMEOUT_SECONDS"' '"$FETCH_STEP_TIMEOUT_SECONDS"' "the EMR fetch step has no kill-after"
  # P13-R1-11: image labels
  mutant N21 test-deploy.sh deploy.sh 'check_image_labels "$PKG_IMAGE_REF"' ':' "the image labels are not checked"
  mutant N22 test-deploy.sh deploy.sh '[[ "$rev" == "$SOURCE_SHA" ]] ||' 'true ||' "an image labelled with another commit is pushed"

  # ------------------------------------------------------------------ P13-REPAIR-02
  # P13-R2-02: every check.sh step is bounded
  mutant N24 test-check.sh check.sh 'in_step_timed() { run_timed "$IN_STEP_TIMEOUT" bash scripts/check.sh --in-step "$1"; }' \
    'in_step_timed() { "body_${1//-/_}"; }' "json-config, shell-syntax, shell-lint and terraform-fmt run without a timeout"
  mutant N25 test-check.sh check.sh 'contains "$2" "${IN_STEPS[@]}" ||' 'contains "$2" "${STEPS[@]}" ||' "--in-step accepts a step that is not shell code"
  mutant N26 test-check.sh check.sh '[[ -z "$IN_STEP" ]] || ((${#SKIP[@]} == 0 && ${#ONLY[@]} == 0)) ||' 'true ||' "--in-step combines with --skip or --only"
  mutant N33 test-check.sh check.sh $'  "body_${IN_STEP//-/_}"\n  exit 0\n' $'  set +e\n  "body_${IN_STEP//-/_}"\n  exit 0\n' "a shell-code step's failing command does not fail the step"
  # P13-R2-04: Ctrl-C forwarding and the dirty label
  mutant N27 test-common.sh lib/common.sh $'2>/dev/null || true\' INT TERM' $'2>/dev/null || true\' TERM' "Ctrl-C (INT) is not forwarded; the timed group runs on to its bound"
  mutant N28 test-deploy.sh deploy.sh '[[ "$dirty" == "false" ]] ||' 'true ||' "an image labelled org.scholarchain.dirty=true is pushed"
  # P13-R2-05: plan JSON inside a text file; NUL bytes anywhere in a file
  mutant N29 test-archive-evidence.sh archive-evidence.sh $'LC_ALL=C grep -qE \'"prior_state"[[:space:]]*:\' "$1" ||' 'false ||' "a log holding prior_state is copied"
  mutant N30 test-archive-evidence.sh archive-evidence.sh \
    $'{ LC_ALL=C grep -qE \'"format_version"[[:space:]]*:\' "$1" && LC_ALL=C grep -qE \'"resource_changes"[[:space:]]*:\' "$1"; }' 'false' \
    "a log holding format_version with resource_changes is copied"
  mutant N31 test-archive-evidence.sh archive-evidence.sh $' && LC_ALL=C grep -qE \'"resource_changes"[[:space:]]*:\' "$1"; }' '; }' "a log holding the JSON key format_version without resource_changes is excluded"
  mutant N32 test-archive-evidence.sh archive-evidence.sh 'my $b; while (1) {' 'my $b; for (1) {' "is_text reads the first 64 KiB only; a late NUL byte passes as text"

  # ------------------------------------------------------------------ P13-REPAIR-04
  # P13-R3-01: a key counts only as a JSON key (quoted, then a colon); prose naming it does not
  mutant_pairs N34 test-archive-evidence.sh archive-evidence.sh "the colon requirement is dropped; a log naming the keys in prose (a test's ok line) is excluded" \
    '"prior_state"[[:space:]]*:' '"prior_state"' '"format_version"[[:space:]]*:' '"format_version"' '"resource_changes"[[:space:]]*:' '"resource_changes"'
  mutant N35 test-archive-evidence.sh archive-evidence.sh '"prior_state"[[:space:]]*:' '"prior_state"' "a log naming prior_state in prose is excluded"
  mutant_pairs N36 test-archive-evidence.sh archive-evidence.sh "a log naming format_version and resource_changes in prose is excluded" \
    '"format_version"[[:space:]]*:' '"format_version"' '"resource_changes"[[:space:]]*:' '"resource_changes"'
  mutant N37 test-archive-evidence.sh archive-evidence.sh '"format_version"[[:space:]]*:' '"format_version":' "a JSON key with white space before its colon inside a log is copied"
}

say "mutants: ${N}; killed: ${KILLED}; problems (survived, not applied, failed baselines): ${BAD} (logs ${LOG_DIR})"
((BAD == 0 && KILLED == N))
