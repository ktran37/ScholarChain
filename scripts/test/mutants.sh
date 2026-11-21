#!/usr/bin/env bash
# mutants.sh - mutation runs for the offline script tests (owner: infra-engineer; Phase 13 rule 3:
# each new test is shown to fail on the defect it guards). It holds the mutants of P13-WO-01
# (folded in from the former target/p13-wo-01/mutate.sh, P13-R1-07), P13-WO-02, P13-REPAIR-01,
# P13-REPAIR-02, P13-REPAIR-04, P13B-B7, P13B-B7-REPAIR-01, P13B-B7-FOLLOW-01, P13B-B7-FOLLOW-02,
# P13B-B7-FOLLOW-03, P13B-B7-FOLLOW-04, P13B-B7-FOLLOW-05, P13B-B7-FOLLOW-06, P15-WO-06b,
# P15-WO-09, P15-WO-10 and P15-WO-16.
#
# For each mutant: a fresh copy of scripts/, one or more literal find-and-replace edits in one file
# (each find text must occur exactly once), then the guarding test runs against the copy
# (SC_TEST_SCRIPTS_SRC, scripts/test/lib.sh). The terraform-test mutants (F*, TX*) instead edit one
# file under infra/terraform (F*: envs/course/tests/image_tag_change.tftest.hcl; TX*: a module or
# root configuration file) in a copy of scripts/ and infra/terraform (the provider directory is
# linked, not copied) and run that copy's test-terraform-offline.sh. A mutant is KILLED when the test fails. Before the mutants, every test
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
tf_mutant() { tf_mutant_in "$1" "$TFTEST" "$2" "$3" "$4"; }
# tf_mutant_in <id> <file under infra/terraform, repo-relative> <find> <replace> <defect>: one
# literal edit of that Terraform file (configuration or test) in the copy (P13B-B7-REPAIR-01).
tf_mutant_in() {
  local id="$1" file="$2" desc="$5" why rc=0 t=test-terraform-offline.sh
  shift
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
  if ! why="$(apply_edits "${WORK}/tf/${file}" "$2" "$3")"; then
    say "NOT APPLIED ${id} (${file}: ${why}): ${desc}"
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
  mutant D4 test-deploy.sh deploy.sh '[[ "$local_id" == "$want" ]] ||' 'true ||' "a changed local image is pushed"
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
  mutant A9 test-archive-evidence.sh archive-evidence.sh 'dest="${cat}/$(drop_target_segments "$(redact_path "$src")")"' 'dest="${cat}/$(drop_target_segments "$src")"' "destination paths are not redacted"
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
  mutant N21 test-deploy.sh deploy.sh 'check_image_labels "$ref"' ':' "the image labels are not checked"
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

  # ------------------------------------------------------------------ P13B-B7
  # package.sh builds the batch image (docker/batch/Dockerfile, the same services jar)
  mutant V1 test-package.sh package.sh 'build_image "$BATCH_IMAGE_NAME" "$BATCH_DOCKERFILE" docker-build-batch.log' ':' "the batch image is not built"
  mutant V2 test-package.sh package.sh 'build_image "$BATCH_IMAGE_NAME" "$BATCH_DOCKERFILE"' 'build_image "$BATCH_IMAGE_NAME" "$DOCKERFILE"' "the batch image is built from the services Dockerfile"
  mutant V3 test-package.sh package.sh '[[ -f "$BATCH_DOCKERFILE" ]] || die' 'true || die' "a missing batch Dockerfile is noticed only at the build"
  # deploy.sh pushes and requires both images
  mutant V4 test-deploy.sh deploy.sh 'for key in services batch; do' 'for key in services; do' "the batch image is never pushed"
  mutant V5 test-deploy.sh deploy.sh '--repository-name "$BATCH_REPO_NAME"' '--repository-name "$REPO_NAME"' "the apply goes ahead without the batch image in ECR"
  mutant V6 test-deploy.sh deploy.sh $'[[ "$(jq -r \'.batchImage.platform // empty\' "$m")" == "$PLATFORM" ]] ||' 'true ||' "a batch image for another platform is pushed"
  mutant V7 test-deploy.sh deploy.sh $'[[ "$(jq -r \'.manifestVersion // empty\' "$m")" == 2 ]] ||' 'true ||' "a manifest of version 1 is accepted"
  mutant V8 test-deploy.sh deploy.sh '[[ "$PKG_BATCH_IMAGE_ID" != "$PKG_IMAGE_ID" ]] ||' 'true ||' "the services image is pushed as the batch image"
  # run-batch-task.sh: the command is [<family>, <args>...] for the BatchMain dispatcher
  mutant V9 test-run-batch-task.sh run-batch-task.sh $'jq -c --arg f "$FAMILY" \'[$f] + .\'' $'jq -c --arg f "$FAMILY" \'.\'' "the family is not the command's first element"
  mutant V10 test-run-batch-task.sh run-batch-task.sh 'length <= 63' 'length <= 64' "65 command elements are sent (the state machine allows 64)"

  # ------------------------------------------------------------------ P13B-B7-REPAIR-01
  # P13B-R3-01: rollback.sh checks <batch repository>:<target>
  mutant RB1 test-rollback.sh rollback.sh '--repository-name "$BATCH_REPO_NAME"' '--repository-name "$REPO_NAME"' "the batch image is never looked up (the services repository twice)"
  mutant RB2 test-rollback.sh rollback.sh '[[ "$ALLOW_MISSING_BATCH" == yes ]] ||' 'true ||' "a missing batch image is accepted without the record key"
  mutant RB3 test-rollback.sh rollback.sh '[[ "$ALLOW_MISSING_BATCH" == yes ]] ||' 'false ||' "'allow-missing-batch-image: yes' is ignored"
  mutant RB4 test-rollback.sh rollback.sh $'elif grep -q \'ImageNotFoundException\' "$BATCH_ERR"; then' 'elif true; then' "a denied lookup counts as a missing image"
  mutant RB5 test-rollback.sh rollback.sh '[[ "$v" == yes || "$v" == no ]] ||' 'true ||' "any allow-missing-batch-image value is accepted"
  mutant RB6 test-rollback.sh rollback.sh $'    *) die "approval record must contain at most one \'$2:\' line (found ${n})" ;;' '    *) echo no; return 0 ;;' "a repeated allow-missing-batch-image key is ignored"
  mutant RB7 test-rollback.sh rollback.sh 'batchImage:$bstatus, ' '' "rollback.json lacks the batch image status"
  mutant RB8 test-rollback.sh rollback.sh '  code="$(sed -nE' '  cat "$BATCH_ERR" >&2; code="$(sed -nE' "the AWS CLI error text is printed"
  # P13B-R3-05: AWS SDK endpoint overrides and JVM option variables refused in config_env
  tf_mutant_in TX1 infra/terraform/modules/runtime/main.tf '(?i)^AWS_ENDPOINT_URL($|_)|^(JAVA_TOOL_OPTIONS' '(?i)^(JAVA_TOOL_OPTIONS' "runtime config_env accepts AWS_ENDPOINT_URL*"
  tf_mutant_in TX2 infra/terraform/modules/runtime/main.tf '|^(JAVA_TOOL_OPTIONS|JAVA_OPTS|JDK_JAVA_OPTIONS)$", k))]) == 0' '", k))]) == 0' "runtime config_env accepts JVM option variables"
  tf_mutant_in TX3 infra/terraform/modules/embedding-worker/main.tf '(?i)^AWS_ENDPOINT_URL($|_)|^(JAVA_TOOL_OPTIONS|JAVA_OPTS|JDK_JAVA_OPTIONS)$' '^NONE$' "worker config_env accepts AWS_ENDPOINT_URL* and JVM option variables"
  tf_mutant_in TX4 infra/terraform/modules/runtime/main.tf 'java_tool_options = "-Djava.io.tmpdir=/tmp"' 'java_tool_options = "-Djava.io.tmpdir=/tmp -Daws.endpointUrl=https://s3.example.invalid"' "the module's own JAVA_TOOL_OPTIONS carries a -Daws.* property"
  tf_mutant_in TX5 infra/terraform/modules/runtime/main.tf 'embedding         = merge(local.common_env, local.task_model_env["embedding"])' 'embedding         = merge(local.common_env, local.task_model_env["embedding"], { AWS_ENDPOINT_URL_S3 = "https://s3.example.invalid" })' "a batch task sets an AWS_ENDPOINT_URL_<SERVICE> override"
  # P13B-R3-06: the worker's env and grant from model_env (modules/runtime role_secrets)
  tf_mutant_in TX6 infra/terraform/modules/embedding-worker/main.tf 'Resource = local.worker_secret_arns }' 'Resource = ["arn:aws:secretsmanager:us-east-1:111122223333:secret:other"] }' "the worker's secret grant is not built from model_env"
  tf_mutant_in TX7 infra/terraform/envs/course/main.tf 'model_env            = module.runtime.task_model_env["embedding"]' 'model_env            = module.runtime.task_model_env["runtime"]' "the root passes another role's key IDs (the API role's three) to the worker"
  tf_mutant_in TX8 infra/terraform/modules/embedding-worker/main.tf '!contains(keys(var.model_env), "SCHOLARCHAIN_SECRETS_MODEL_ENDPOINT_SECRET_ID")' '!contains(keys(var.model_env), "NOT_A_NAME")' "model_env accepts modelEndpointSecretId"

  # ------------------------------------------------------------------ P13B-B7-FOLLOW-01
  # P13B-R4-01: s3vectors:GetIndex for the loader only
  tf_mutant_in TX9 infra/terraform/modules/runtime/main.tf '"s3vectors:QueryVectors", "s3vectors:GetIndex"], Resource = local.index_arns },' '"s3vectors:QueryVectors"], Resource = local.index_arns },' "the loader cannot call GetIndex (its index check is refused)"
  tf_mutant_in TX10 infra/terraform/modules/runtime/main.tf '{ Sid = "WriteVectors", Effect = "Allow", Action = ["s3vectors:PutVectors", "s3vectors:GetVectors", "s3vectors:ListVectors"]' '{ Sid = "WriteVectors", Effect = "Allow", Action = ["s3vectors:PutVectors", "s3vectors:GetVectors", "s3vectors:ListVectors", "s3vectors:GetIndex"]' "the embedding task role is widened with GetIndex"
  # P13B-R5-01: the model limits on services and entity-resolution only, per task
  tf_mutant_in TX11 infra/terraform/modules/runtime/main.tf $',\n    lookup(local.task_model_limits, r, {})\n' $'\n' "no task gets the model limits (the 1024-token default stays)"
  tf_mutant_in TX12 infra/terraform/modules/runtime/main.tf $'    runtime = {\n      SCHOLARCHAIN_MODELS_MAX_OUTPUT_TOKENS  = "16000"' $'    loader = {\n      SCHOLARCHAIN_MODELS_MAX_OUTPUT_TOKENS  = "16000"' "the limits go to the loader instead of the services task"
  tf_mutant_in TX13 infra/terraform/modules/runtime/main.tf $'    entity-resolution = {\n      SCHOLARCHAIN_MODELS_MAX_OUTPUT_TOKENS  = "16000"' $'    entity-resolution = {\n      SCHOLARCHAIN_MODELS_MAX_OUTPUT_TOKENS  = "1024"' "entity-resolution keeps a 1024-token cap"
  tf_mutant_in TX14 infra/terraform/modules/runtime/main.tf 'common_env = merge(var.config_env, { SCHOLARCHAIN_SERVICES_MODE = "deployed" })' 'common_env = merge(var.config_env, { SCHOLARCHAIN_SERVICES_MODE = "deployed", SCHOLARCHAIN_MODELS_REQUEST_TIMEOUT_MS = "120000" })' "the timeout is set in the common env (every task)"
  # P13B-R5-07: the model_call query over every model-calling task's log group
  tf_mutant_in TX15 infra/terraform/modules/observability/main.tf "filter event = 'model_call' | stats" "filter ispresent(inputTokens) | stats" "the widget counts any record with token fields, not model_call records"
  tf_mutant_in TX16 infra/terraform/modules/observability/main.tf 'count(*) as requests by provider, modelId, outcome"' 'count(*) as requests by provider"' "Haiku and Voyage models and failed attempts are not separated"
  tf_mutant_in TX17 infra/terraform/modules/observability/main.tf 'query = "${local.model_lg} | filter' 'query = "${local.lg} | filter' "the widget reads the services log group only"
  tf_mutant_in TX18 infra/terraform/envs/course/main.tf 'model_call_log_groups = concat(values(module.runtime.log_group_names), [module.embedding_worker.log_group_name])' 'model_call_log_groups = values(module.runtime.log_group_names)' "the embedding worker's log group is not queried"

  # ------------------------------------------------------------------ P13B-B7-FOLLOW-02
  # Item 1: run-batch-task.sh check_family_args (BatchMain argument lists, P13B-B6)
  mutant V11 test-run-batch-task.sh run-batch-task.sh 'elif $missing != null then' 'elif false then' "a required argument (--snapshot, --run-id) may be missing"
  mutant V12 test-run-batch-task.sh run-batch-task.sh 'elif $dup != null then' 'elif false then' "a name may be given twice"
  mutant V13 test-run-batch-task.sh run-batch-task.sh 'if $unknown != null then' 'if false then' "any name is accepted (another family's bound, a JVM option, --name=value)"
  mutant V14 test-run-batch-task.sh run-batch-task.sh '(.v | test("^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$")' '(.v | test("^.+$")' "an identifier may hold a path, a space or 129 characters"
  mutant V15 test-run-batch-task.sh run-batch-task.sh ' or (.v | tonumber) > $s[.n].max)' ')' "an integer above its upper bound is accepted"
  mutant V16 test-run-batch-task.sh run-batch-task.sh '(.v | test("^[1-9][0-9]{0,8}$") | not)' '(.v | test("^[+0-9e]+$") | not)' "a sign, a leading zero or an exponent is accepted"
  mutant V17 test-run-batch-task.sh run-batch-task.sh '"--max-vectors":{"min":1,"max":100000}' '"--max-vectors":{"min":1,"max":1000000}' "the loader's --max-vectors bound is 10x BatchMain's"
  mutant V18 test-run-batch-task.sh run-batch-task.sh '"--max-pairs":{"min":1,"max":10000}' '"--max-pairs":{"min":1,"max":100000}' "the entity-resolution --max-pairs bound is 10x BatchMain's"
  mutant V19 test-run-batch-task.sh run-batch-task.sh $'    embedding)\n      die "the embedding family' $'    embedding)\n      return 0\n      die "the embedding family' "the one-off embedding task is accepted"
  # V20 updated by P13B-B7-FOLLOW-04 (P13B-R9-01): the dry-run note is the firewalled behaviour, not "exits 6 today"
  mutant V20 test-run-batch-task.sh run-batch-task.sh 'if [[ "$FAMILY" == "entity-resolution" ]]; then' 'if false; then' "the entity-resolution dry run states neither the firewalled behaviour nor its call budget"
  # Item 5: smoke-test.sh follows a 202 hand-off and polls the job, bounded
  mutant S7 test-smoke-test.sh smoke-test.sh 'if [[ "$code" == 202 ]]; then' 'if false; then' "a 202 hand-off fails the smoke test"
  mutant S8 test-smoke-test.sh smoke-test.sh 'MAX_POLLS=$(((JOB_MAX_SECONDS + JOB_POLL_SECONDS - 1) / JOB_POLL_SECONDS))' 'MAX_POLLS=$((JOB_MAX_SECONDS * 10))' "the job wait is not bounded by --job-max-seconds"
  mutant S9 test-smoke-test.sh smoke-test.sh '      FAILED | TIMED_OUT | CANCELLED)' '      NONE)' "a failed job is not reported with its error code"
  mutant S10 test-smoke-test.sh smoke-test.sh '  ANSWER="result"' '  ANSWER="query"' "the job result is never read (the 202 body is taken as the answer)"
  mutant S11 test-smoke-test.sh smoke-test.sh '[[ -z "$HANDED_OFF_QUERY_ID" || "$QUERY_ID" == "$HANDED_OFF_QUERY_ID" ]] ||' 'true ||' "the result of another query passes"
  mutant S12 test-smoke-test.sh smoke-test.sh '[[ "$JOB_ID" == "job-${HANDED_OFF_QUERY_ID#qry-}" ]] ||' 'true ||' "a 202 naming another query's job is followed"
  mutant S13 test-smoke-test.sh smoke-test.sh '[[ "$(header_value query Location)" == "/v1/jobs/${JOB_ID}" ]] ||' 'true ||' "a 202 without Location passes"
  mutant S14 test-smoke-test.sh smoke-test.sh '((JOB_MAX_SECONDS > 900))' '((JOB_MAX_SECONDS > 9000))' "--job-max-seconds above 900 is accepted"
  mutant S15 test-smoke-test.sh smoke-test.sh $'    sleep "$JOB_POLL_SECONDS"\n' $'\n' "the job is polled without a pause"
  # Item 2: the worker's default command; item 3: one worker task
  tf_mutant_in TX19 infra/terraform/envs/course/main.tf '  worker_command       = local.embedding_worker_command' '  worker_command       = []' "the worker gets no command and crash-loops (BatchMain exits 2)"
  tf_mutant_in TX20 infra/terraform/envs/course/main.tf '"--visibility-timeout-seconds", tostring(var.embedding_visibility_timeout_seconds),' '"--visibility-timeout-seconds", "300",' "the worker's per-receive visibility timeout ignores the queue's"
  tf_mutant_in TX21 infra/terraform/envs/course/main.tf '    "--max-messages", "2000",' '    "--max-messages", "20000",' "the per-run message bound is 10x the stated cost bound"
  tf_mutant_in TX22 infra/terraform/envs/course/variables.tf 'contains(var.embedding_worker_command, "--max-receives") && contains(var.embedding_worker_command, "--max-messages")' 'true' "an override without BatchMain's required bounds is accepted"
  tf_mutant_in TX23 infra/terraform/modules/embedding-worker/main.tf '!contains(var.worker_command, "--visibility-timeout-seconds") ||' 'true ||' "the module accepts a command visibility timeout other than the queue's"
  tf_mutant_in TX24 infra/terraform/envs/course/variables.tf $'  type        = number\n  default     = 1\n  validation {\n    condition     = var.max_workers' $'  type        = number\n  default     = 2\n  validation {\n    condition     = var.max_workers' "two worker tasks by default (R5-09 broken)"
  # Item 4: the vector widget over every vector_call log group
  tf_mutant_in TX25 infra/terraform/modules/observability/main.tf 'query = "${local.vector_lg} | filter' 'query = "${local.lg} | filter' "the vector widget reads the services log group only"
  tf_mutant_in TX26 infra/terraform/modules/observability/main.tf 'by index, operation, outcome"' 'by event, status"' "vector calls are not split by index, operation and outcome"
  tf_mutant_in TX27 infra/terraform/modules/observability/main.tf "filter event = 'vector_call' | stats" "filter event like /vector/ | stats" "the widget counts any record mentioning vector"
  tf_mutant_in TX28 infra/terraform/envs/course/main.tf 'module.runtime.log_group_names["loader"], module.embedding_worker.log_group_name]' 'module.runtime.log_group_names["loader"]]' "the embedding worker's vector calls are not queried"

  # ------------------------------------------------------------------ P13B-B7-FOLLOW-03
  # Item 1 (P13B-R8-01): BatchMain's --max-seconds at least 120 s below the state machine's maxSeconds
  mutant V21 test-run-batch-task.sh run-batch-task.sh $'. + ["--max-seconds", $s]\'' $'.\'' "a missing --max-seconds is not appended (BatchMain's 3600 s default outlives the 30 min StopTask)"
  mutant V22 test-run-batch-task.sh run-batch-task.sh 'readonly STOP_MARGIN_SECONDS=120' 'readonly STOP_MARGIN_SECONDS=0' "no stop margin (BatchMain's TIMEOUT races StopTask)"
  mutant V23 test-run-batch-task.sh run-batch-task.sh 'elif ((GIVEN_MAX_SECONDS > BATCH_MAX_SECONDS)); then' 'elif false; then' "a --max-seconds above maxSeconds - 120 is accepted"
  mutant V24 test-run-batch-task.sh run-batch-task.sh 'elif ((GIVEN_MAX_SECONDS > BATCH_MAX_SECONDS)); then' 'elif ((GIVEN_MAX_SECONDS >= BATCH_MAX_SECONDS)); then' "--max-seconds exactly maxSeconds - 120 is refused (off by one)"
  mutant V25 test-run-batch-task.sh run-batch-task.sh '((BATCH_MAX_SECONDS >= 60)) ||' 'true ||' "--max-minutes 1 or 2 is accepted (BatchMain gets no time or a non-positive bound)"
  mutant V26 test-run-batch-task.sh run-batch-task.sh $'jq -c --arg s "$BATCH_MAX_SECONDS"' $'jq -c --arg s "$MAX_SECONDS"' "the appended --max-seconds equals maxSeconds (no margin)"
  mutant V27 test-run-batch-task.sh run-batch-task.sh 'BATCH_MAX_SECONDS=$((MAX_SECONDS - STOP_MARGIN_SECONDS))' 'BATCH_MAX_SECONDS=$((1800 - STOP_MARGIN_SECONDS))' "the margin is computed from the default 30 min, not from --max-minutes"
  # Item 2 (P13B-R8-02): the smoke test's job wait covers the 360 s deployed job deadline
  mutant S16 test-smoke-test.sh smoke-test.sh $'\nJOB_MAX_SECONDS=420\n' $'\nJOB_MAX_SECONDS=120\n' "the default job wait is the old 120 s, below the 360 s job deadline"
  mutant S17 test-smoke-test.sh smoke-test.sh '3 x SCHOLARCHAIN_MODELS_REQUEST_TIMEOUT_MS 120000)) = 360 s, plus a' '3 x SCHOLARCHAIN_MODELS_REQUEST_TIMEOUT_MS 120000)) = 60 s, plus a' "the help gives a wrong job deadline"
  mutant S18 test-smoke-test.sh smoke-test.sh '--job-max-seconds (1..900, default 420)' '--job-max-seconds (1..900, default 120)' "the help gives the old default"

  # ------------------------------------------------------------------ P13B-B7-FOLLOW-04
  # Item 1 (P13B-R9-01): --run-id is ^run-[0-9a-f]{32}$ for both families
  mutant V28 test-run-batch-task.sh run-batch-task.sh 'elif $badrun != null then' 'elif false then' "any identifier is accepted as --run-id (BatchMain exits 3 after the task started)"
  mutant V29 test-run-batch-task.sh run-batch-task.sh 'test("^run-[0-9a-f]{32}$")' 'test("^run-[0-9a-fA-F]{32}$")' "an upper-case hex run ID is accepted (IdFormat.isRunId refuses it)"
  mutant V30 test-run-batch-task.sh run-batch-task.sh 'test("^run-[0-9a-f]{32}$")' 'test("^run-[0-9a-f]{32}")' "a run ID with a trailing suffix is accepted (the pattern is not anchored at the end)"
  mutant V31 test-run-batch-task.sh run-batch-task.sh '"--run-id":{"req":true,"run":true},"--max-pairs"' '"--run-id":{"req":true,"id":true},"--max-pairs"' "the entity-resolution --run-id is only an identifier"
  mutant V32 test-run-batch-task.sh run-batch-task.sh '"--run-id":{"req":true,"run":true},"--max-vectors"' '"--run-id":{"req":true,"id":true},"--max-vectors"' "the loader --run-id is only an identifier"
  # Item 1: the entity-resolution dry run states the real behaviour and its call budget
  mutant_pairs V33 test-run-batch-task.sh run-batch-task.sh "the stale 'exits 6 today' note comes back instead of the firewalled behaviour" \
    '  note "entity-resolution (P13B-B6-ER-01): firewalled' $'  note "entity-resolution: BatchMain exits 6 (REFUSED, the held-out firewall is not available yet; P13B-B6) before any client is built, so an execution today ends FAILED"\n  : "entity-resolution (P13B-B6-ER-01): firewalled'
  mutant V34 test-run-batch-task.sh run-batch-task.sh 'ER_CALLS=$((ER_MAX_PAIRS < ER_POLICY_MAX_CALLS ? ER_MAX_PAIRS : ER_POLICY_MAX_CALLS))' 'ER_CALLS=$ER_MAX_PAIRS' "the call budget is not capped at llm.maxCalls 100 (--max-pairs 10000 shows 10000 calls)"
  mutant V35 test-run-batch-task.sh run-batch-task.sh 'ER_CALLS=$((ER_MAX_PAIRS < ER_POLICY_MAX_CALLS ? ER_MAX_PAIRS : ER_POLICY_MAX_CALLS))' 'ER_CALLS=$ER_POLICY_MAX_CALLS' "the call budget ignores a smaller --max-pairs"
  mutant V36 test-run-batch-task.sh run-batch-task.sh 'readonly ER_DEFAULT_MAX_PAIRS=100' 'readonly ER_DEFAULT_MAX_PAIRS=10' "the budget without --max-pairs uses another default than BatchMain's 100"
  mutant V37 test-run-batch-task.sh run-batch-task.sh 'readonly ER_MAX_OUTPUT_TOKENS=2048' 'readonly ER_MAX_OUTPUT_TOKENS=1024' "the per-call output bound is not adjudication's 2048 tokens"

  # ------------------------------------------------------------------ P13B-B7-FOLLOW-05
  # R10-02: the ER call budget is N counted calls x up to 3 HTTP requests x 2048, input tokens on top
  mutant V38 test-run-batch-task.sh run-batch-task.sh 'readonly ER_HTTP_REQUESTS_PER_CALL=3' 'readonly ER_HTTP_REQUESTS_PER_CALL=1' "one HTTP request per counted call (retries left out of the bound, the pre-R10-02 N x 2048)"
  mutant V39 test-run-batch-task.sh run-batch-task.sh '$((ER_CALLS * ER_HTTP_REQUESTS_PER_CALL * ER_MAX_OUTPUT_TOKENS))' '$((ER_CALLS * ER_MAX_OUTPUT_TOKENS))' "the printed total drops the per-call request factor while the text still says 3 requests"
  mutant V40 test-run-batch-task.sh run-batch-task.sh '), input tokens on top"' ')"' "the bound is printed without the input-token qualifier"

  # ------------------------------------------------------------------ P13B-B7-FOLLOW-06
  # The entity-resolution run-time floor (P13B-B6-REPAIR-02): BatchMain --max-seconds at least 495
  mutant V41 test-run-batch-task.sh run-batch-task.sh '((effective >= ER_MIN_BATCH_MAX_SECONDS)) ||' 'true ||' "no floor: an entity-resolution run that BatchMain refuses with exit 2 after the task started is accepted"
  mutant V42 test-run-batch-task.sh run-batch-task.sh 'readonly ER_MIN_BATCH_MAX_SECONDS=495' 'readonly ER_MIN_BATCH_MAX_SECONDS=494' "the floor is one below BatchMain's 495 (--max-seconds 494 is accepted)"
  mutant V43 test-run-batch-task.sh run-batch-task.sh '((effective >= ER_MIN_BATCH_MAX_SECONDS)) ||' '((effective > ER_MIN_BATCH_MAX_SECONDS)) ||' "--max-seconds exactly 495 (the floor) is refused (off by one)"
  mutant V44 test-run-batch-task.sh run-batch-task.sh '      effective="$given"' '      effective="$3"' "a given --max-seconds below 495 passes (the floor checks only the appended value)"
  mutant V45 test-run-batch-task.sh run-batch-task.sh 'check_family_args "$FAMILY" "$ARGS_COMPACT" "$BATCH_MAX_SECONDS" "$MAX_MINUTES"' 'check_family_args "$FAMILY" "$ARGS_COMPACT" "$MAX_SECONDS" "$MAX_MINUTES"' "the floor ignores the 120 s stop margin (--max-minutes 10 passes while BatchMain gets 480 s)"
  mutant V46 test-run-batch-task.sh run-batch-task.sh '  if [[ "$1" == "entity-resolution" ]]; then' '  if true; then' "the entity-resolution floor is applied to the loader too"
  mutant V47 test-run-batch-task.sh run-batch-task.sh '(ER_MIN_BATCH_MAX_SECONDS + STOP_MARGIN_SECONDS + 59) / 60' '(ER_MIN_BATCH_MAX_SECONDS + 59) / 60' "the refusal names --max-minutes 9, which is still below the floor"
  mutant V48 test-run-batch-task.sh run-batch-task.sh '      effective="$3"' '      effective=86400' "an appended --max-seconds below 495 passes (the floor checks only a given value)"
  mutant V49 test-run-batch-task.sh run-batch-task.sh 'echo "  ER run-time floor:' ': "  ER run-time floor:' "the entity-resolution dry run does not state the floor"
  mutant V50 test-run-batch-task.sh run-batch-task.sh 'readonly ER_CALL_TIMEOUT_SECONDS=435' 'readonly ER_CALL_TIMEOUT_SECONDS=360' "the message gives a per-call timeout other than the derived 435 s"

  # ------------------------------------------------------------------ P15-WO-06b (re-review of P15-WO-06a: R1-R4, item 5)
  # R1: the fixed claim ledger, its scan, and the absolute --report-dir rule
  mutant_pairs P1 test-run-bounded-pipeline-workflow.sh run-bounded-pipeline.sh "the claim goes to the report dir only (the pre-06b blind spot, review condition C4)" \
    $'>"$ledger"\n  ) 2>/dev/null || used_attempt_die "$ledger"\n  cp "$ledger" "${REPORT_DIR}/${CLAIM_FILE}"' $'>"${REPORT_DIR}/${CLAIM_FILE}"\n  ) 2>/dev/null || used_attempt_die "$ledger"'
  mutant P2 test-run-bounded-pipeline-workflow.sh run-bounded-pipeline.sh " -o -path '*/claims/*/attempt-*.json'" '' "the scan does not find archived ledger entries"
  mutant P3 test-run-bounded-pipeline-workflow.sh run-bounded-pipeline.sh '[[ "$REPORT_DIR" == /* ]] ||' 'true ||' "a relative --report-dir is accepted"
  # R2: the direct engine's claim write, its .engine == "direct" filter and its declared-heap fields
  mutant P4 test-run-bounded-pipeline-workflow.sh run-bounded-pipeline.sh $'\nwrite_attempt_claim\necho "-- creating cluster' $'\necho "-- creating cluster' "the direct engine claims no attempt before create-cluster"
  mutant P5 test-run-bounded-pipeline-workflow.sh run-bounded-pipeline.sh ' or .engine == "direct")' ')' "a direct run-summary.json does not mark its attempt used"
  mutant P6 test-run-bounded-pipeline-workflow.sh run-bounded-pipeline.sh 'capacityMode:"fixed", hadoopClientHeapMbDeclared:$heap,' 'capacityMode:"fixed",' "the direct run-summary.json lacks the declared client heap"
  mutant P7 test-run-bounded-pipeline-workflow.sh run-bounded-pipeline.sh \
    $'    hadoopClientHeapEvidence:"declared: the -Xmx this script put in the step argv (HADOOP_CLIENT_ENV); authoritative: the -XX:MaxHeapSize=<bytes> line at the top of the Hadoop step stdout (stepLogs)",\n' '' \
    "the direct run-summary.json lacks the heap evidence note"
  # Item 5: the export's sort-spill record (both engines share export_json)
  mutant P8 test-run-bounded-pipeline-workflow.sh run-bounded-pipeline.sh ' sortSpill:$spill,' '' "the run summary does not record the sort-spill settings"
  # R4: a malformed, non-composite checksum
  mutant P9 test-run-bounded-pipeline-workflow.sh run-bounded-pipeline.sh $'[[ "$b64" =~ ^[A-Za-z0-9+/]{43}=$ ]] || die "s3://${BUCKET}/${DBLP_KEY} has an unexpected' $'true || die "s3://${BUCKET}/${DBLP_KEY} has an unexpected' \
    "run-bounded-pipeline.sh decodes a malformed DBLP checksum"
  mutant P10 test-stage-dblp-prefix.sh stage-dblp-prefix.sh '[[ "$b64" =~ ^[A-Za-z0-9+/]{43}=$ ]] || return 1' 'true || return 1' "stage-dblp-prefix.sh decodes a malformed stored checksum"
  # R3: an already-present object is recorded without a write or a writer it cannot know
  mutant P11 test-stage-dblp-prefix.sh stage-dblp-prefix.sh 'writtenByThisInvocation:$up,' 'writtenByThisInvocation:true,' "an already-present object is recorded as written by this invocation"
  mutant P12 test-stage-dblp-prefix.sh stage-dblp-prefix.sh 'writer:"unknown",' 'writer:"scripts/stage-dblp-prefix.sh",' "the record names a writer it cannot know"
  mutant P13 test-stage-dblp-prefix.sh stage-dblp-prefix.sh 'counters:{objectsWrittenByThisInvocation:(if $up then 1 else 0 end)}' 'counters:{objectsWritten:(if $up then 1 else 0 end)}' "the counter goes back to the ambiguous objectsWritten"

  # ------------------------------------------------------------------ P15-WO-09 (bigger ER task)
  # The entity-resolution task is 1 vCPU / 8 GB; only that family changes; the dry run states it.
  tf_mutant_in TX29 infra/terraform/modules/runtime/main.tf '    entity-resolution = { cpu = 1024, memory = 8192 }' '    entity-resolution = { cpu = 512, memory = 2048 }' "the entity-resolution task stays at 0.5 vCPU / 2 GB (the ~50k-work export is refused)"
  tf_mutant_in TX30 infra/terraform/modules/runtime/main.tf '    entity-resolution = { cpu = 1024, memory = 8192 }' '    entity-resolution = { cpu = 1024, memory = 9216 }' "an invalid Fargate size (1 vCPU takes at most 8 GB)"
  tf_mutant_in TX31 infra/terraform/modules/runtime/main.tf '    loader            = { cpu = 512, memory = 2048 }' '    loader            = { cpu = 1024, memory = 8192 }' "the loader is resized with the entity-resolution task"
  # ------------------------------------------------------------------ P15-WO-10 (shared evidence lookup)
  # The EvidenceLookup table, its config key, and GetItem and PutItem for the API task role only.
  tf_mutant_in TX32 infra/terraform/modules/runtime/main.tf 'Action = ["dynamodb:GetItem", "dynamodb:PutItem"], Resource = [local.t[local.evidence_lookup_table]]' 'Action = ["dynamodb:GetItem", "dynamodb:PutItem", "dynamodb:Query"], Resource = [local.t[local.evidence_lookup_table]]' "the API role may also Query the lookup table"
  tf_mutant_in TX33 infra/terraform/modules/runtime/main.tf 'Resource = [for n, arn in local.t : arn if n != local.evidence_lookup_table] },' 'Resource = values(local.t) },' "the general read covers the lookup table (BatchGetItem, Query, DescribeTable on it)"
  tf_mutant_in TX34 infra/terraform/modules/runtime/main.tf '    "community-membership", "bridges", "coreness", "path-evidence", "edge-support",' '    "community-membership", "bridges", "coreness", "path-evidence", "edge-support", "EvidenceLookup",' "the loader role gains the lookup table"
  tf_mutant_in TX35 infra/terraform/modules/dynamodb/main.tf '"EvidenceLookup" = { hash = "lookupKey", range = null, ttl = "expiresAt", config_key = "evidenceLookup" }' '"EvidenceLookup" = { hash = "lookupKey", range = null, ttl = null, config_key = "evidenceLookup" }' "the lookup table has no TTL (and so PITR on)"
  tf_mutant_in TX36 infra/terraform/modules/dynamodb/main.tf '"EvidenceLookup" = { hash = "lookupKey", range = null, ttl = "expiresAt", config_key = "evidenceLookup" }' '"EvidenceLookup" = { hash = "lookupKey", range = null, ttl = "expiresAt", config_key = "evidenceLookups" }' "the config key differs from the design's evidenceLookup"
  tf_mutant_in TX37 infra/terraform/modules/dynamodb/main.tf '"EvidenceLookup" = { hash = "lookupKey", range = null, ttl = "expiresAt", config_key = "evidenceLookup" }' '"EvidenceLookup" = { hash = "evidenceId", range = null, ttl = "expiresAt", config_key = "evidenceLookup" }' "the partition key is not the design's lookupKey"
  mutant ER1 test-run-batch-task.sh run-batch-task.sh 'readonly ER_TASK_MEMORY_MIB=8192' 'readonly ER_TASK_MEMORY_MIB=2048' "the script states the old 2 GB task (differs from Terraform)"
  mutant ER2 test-run-batch-task.sh run-batch-task.sh 'readonly FARGATE_ARM_GB_HOUR_E5=356' 'readonly FARGATE_ARM_GB_HOUR_E5=445' "the cost line uses another GB-hour price (x86)"
  mutant ER3 test-run-batch-task.sh run-batch-task.sh 'ER_HOUR_IP_E5=$((ER_HOUR_E5 + PUBLIC_IPV4_HOUR_E5))' 'ER_HOUR_IP_E5=$ER_HOUR_E5' "the cost bound leaves out the public IPv4"
  mutant ER4 test-run-batch-task.sh run-batch-task.sh 'ER_BOUND_E5=$(((ER_HOUR_IP_E5 * MAX_MINUTES + 59) / 60))' 'ER_BOUND_E5=$(((ER_HOUR_IP_E5 * 30 + 59) / 60))' "the cost bound ignores --max-minutes"
  mutant ER5 test-run-batch-task.sh run-batch-task.sh 'readonly ER_HEAP_PER_INPUT_BYTE=8' 'readonly ER_HEAP_PER_INPUT_BYTE=4' "the stated input limit uses another divisor than the services rule"

  # ------------------------------------------------------------------ P15-WO-16 (Spark step inputs, stage runs, API header file)
  # The Spark-only stage run: no Hadoop output-root check, the read-only input checks, the record.
  mutant S1 test-run-bounded-pipeline-workflow.sh run-bounded-pipeline.sh $'  if ((RUN_HADOOP == 1)); then\n    # The Hadoop output root of this attempt must be empty.' $'  if true; then\n    # The Hadoop output root of this attempt must be empty.' "a Spark-only run refuses the Hadoop stage's filled output root (the pre-16 defect)"
  mutant S2 test-run-bounded-pipeline-workflow.sh run-bounded-pipeline.sh '"${base_inputs}/${SPARK_APP_CONFIG_KEY}" "${base_inputs}/${SPARK_ANALYTICS_CONFIG_KEY}"' '"${base_inputs}/${SPARK_ANALYTICS_CONFIG_KEY}"' "a missing application.conf is not found before start-execution"
  mutant S3 test-run-bounded-pipeline-workflow.sh run-bounded-pipeline.sh '    for key in "${SPARK_V_HADOOP_KEY}/_SUCCESS" "${SPARK_V_HADOOP_KEY}/_run-manifest.json"; do' '    for key in "${SPARK_V_HADOOP_KEY}/_run-manifest.json"; do' "an incomplete Hadoop run (no _SUCCESS) is not found before start-execution"
  mutant S4 test-run-bounded-pipeline-workflow.sh run-bounded-pipeline.sh 'inputs:{dblp:$dblp, spark:$sparkInputs,' 'inputs:{dblp:$dblp,' "run-summary.json does not record the Spark inputs"
  mutant S5 test-run-bounded-pipeline-workflow.sh run-bounded-pipeline.sh '|| SPARK_JAR_KEY="$SPARK_JAR_KEY_DEFAULT"' '|| SPARK_JAR_KEY="jars/spark.jar"' "the default Spark jar key is not the staged one"
  # The argv contract (dry-run refusals in test-run-bounded-pipeline.sh).
  mutant S6 test-run-bounded-pipeline.sh run-bounded-pipeline.sh '[[ "$SPARK_V_HADOOP_FORMAT" == "$SPARK_HADOOP_FORMAT" ]] ||' 'true ||' "--hadoop-format jsonl is accepted for SequenceFile output"
  mutant S7 test-run-bounded-pipeline.sh run-bounded-pipeline.sh '[[ "$SPARK_V_ATTEMPT" == "$ATTEMPT" ]] ||' 'true ||' "a Spark --attempt other than --attempt is accepted"
  mutant S8 test-run-bounded-pipeline.sh run-bounded-pipeline.sh '"$hs" == "$SNAPSHOT"' '-n "$hs"' "a Hadoop run of another snapshot is accepted"
  mutant S9 test-run-bounded-pipeline.sh run-bounded-pipeline.sh '[[ "$SPARK_URI_KEY" == "${inputs}/${SPARK_APP_CONFIG_KEY}" ]]' '[[ "$SPARK_URI_KEY" == "${inputs}/"* ]]' "a configuration document under another key is accepted"
  mutant S10 test-run-bounded-pipeline.sh run-bounded-pipeline.sh '"$SPARK_URI_KEY" == "graph/spark/${SNAPSHOT}"' '"$SPARK_URI_KEY" == graph/spark/*' "an output root of another snapshot is accepted"
  mutant S11 test-run-bounded-pipeline.sh run-bounded-pipeline.sh 's3_bucket_ok "$SPARK_URI_BUCKET" "$CURATED"' 's3_bucket_ok "$SPARK_URI_BUCKET" ""' "an ER run outside the curated bucket is accepted"
  mutant S12 test-run-bounded-pipeline.sh run-bounded-pipeline.sh '[[ "$seen" != *" ${flag} "* ]] || die' 'true || die' "a repeated Spark flag is accepted"
  mutant S13 test-run-bounded-pipeline.sh run-bounded-pipeline.sh '((known == 1)) || die' 'true || die' "an unknown Spark flag is accepted"
  mutant S14 test-run-bounded-pipeline.sh run-bounded-pipeline.sh '((RUN_SPARK == 0)) || check_spark_step_args' 'true' "the Spark argv is not checked at all"
  # write-api-auth-header.sh
  mutant H1 test-write-api-auth-header.sh write-api-auth-header.sh '[[ "$out_dir_canon" != "$SC_REPO_ROOT" && "$out_dir_canon" != "${SC_REPO_ROOT}/"* ]] ||' 'true ||' "a header file inside the repository is accepted"
  mutant H2 test-write-api-auth-header.sh write-api-auth-header.sh '\( -perm -020 -o -perm -002 \)' '-perm -002' "a group-writable directory is accepted"
  mutant H3 test-write-api-auth-header.sh write-api-auth-header.sh '((REPLACE == 1)) || die "--out already exists' 'true || die "--out already exists' "an existing file is not refused before the AWS call"
  mutant H4 test-write-api-auth-header.sh write-api-auth-header.sh '[[ "$token" =~ ^[A-Za-z0-9._~+/-]+=*$ && ${#token} -ge 32 && ${#token} -le 4096 ]] || exit 5' 'true || exit 5' "a malformed secret is written"
  mutant H5 test-write-api-auth-header.sh write-api-auth-header.sh '[[ ! -L "$OUT" ]] || die "--out is a symlink; refusing: ${OUT}"' 'true' "a symlink at --out is replaced"
  # ------------------------------------------------------------------ P15-WO-16a (review findings 12 and 2b)
  # archive-evidence.sh refuses experiment raw output (one redaction: experiments/derive/redact_raw.py)
  mutant AR1 test-archive-evidence.sh archive-evidence.sh '  if is_experiment_raw "$p"; then echo "$EXPERIMENT_RAW_RULE"; return; fi' '' "experiment raw output is archived with the bare rule (its 12-digit metrics rewritten)"
  mutant AR2 test-archive-evidence.sh archive-evidence.sh '( "$1" == target/experiments/* || "$1" != target/* )' '"$1" == target/experiments/*' "a raw-run-* outputDir outside target/ is archived"
  mutant AR3 test-archive-evidence.sh archive-evidence.sh '((raw_excluded == 0)) || note' 'true || note' "the run does not say that raw files were left out"
  # run-bounded-pipeline.sh (workflow engine): every staged input carries a whole-object SHA-256
  mutant C1 test-run-bounded-pipeline-workflow.sh run-bounded-pipeline.sh '  [[ -n "$b64" ]] ||' '  true ||' "an input without a SHA-256 checksum is not refused with its own message"
  mutant C2 test-run-bounded-pipeline-workflow.sh run-bounded-pipeline.sh $'  [[ ! "$b64" =~ -[0-9]+$ ]] ||\n    die "s3://${BUCKET}/${1} has a composite' $'  true ||\n    die "s3://${BUCKET}/${1} has a composite' "a composite (multipart) checksum is not named as such"
  mutant C3 test-run-bounded-pipeline-workflow.sh run-bounded-pipeline.sh 'checksumsSha256:$checksums,' 'checksumsSha256:{},' "run-summary.json does not record the input checksums"
  mutant C4 test-run-bounded-pipeline-workflow.sh run-bounded-pipeline.sh $'    while IFS= read -r key; do staged+=("$key"); done < <(jq -r \'.[]\' <<<"$orcid_keys")' '    :' "the ORCID objects' checksums are not read"
  mutant C5 test-run-bounded-pipeline-workflow.sh run-bounded-pipeline.sh '  for key in "${staged[@]}"; do input_checksum "$key"; done' '  :' "no staged input is checked (the pre-16a head-object without checksum, or none)"
  mutant C6 test-run-bounded-pipeline-workflow.sh run-bounded-pipeline.sh '--key "$1" --checksum-mode ENABLED --output json' '--key "$1" --output json' "the checksum is not requested (head-object without --checksum-mode)"
  # ------------------------------------------------------------------ P15-WO-18 (loader --vector-cap)
  mutant VC1 test-run-batch-task.sh run-batch-task.sh '"--vector-cap":{"min":1,"max":100000},' '' "the loader refuses --vector-cap (the pre-18 spec)"
  mutant VC2 test-run-batch-task.sh run-batch-task.sh '"--vector-cap":{"min":1,"max":100000}' '"--vector-cap":{"min":1,"max":1000000}' "--vector-cap above 100000 is accepted"
  mutant VC3 test-run-batch-task.sh run-batch-task.sh '"--vector-cap":{"min":1,"max":100000}' '"--vector-cap":{"min":0,"max":100000}' "--vector-cap 0 is accepted (0 must never mean no cap)"
  # ------------------------------------------------------------------ P15-WO-16b (render-spark-config.sh, cloud-config-render/1)
  mutant RC1 test-render-spark-config.sh render-spark-config.sh '  [[ -n "${!v}" ]] || die' '  true || die' "an empty value is rendered"
  mutant RC2 test-render-spark-config.sh render-spark-config.sh '[[ "$port" == "$NEPTUNE_PORT" ]] || die' 'true || die' "a neptune_port other than 8182 is accepted"
  mutant RC3 test-render-spark-config.sh render-spark-config.sh '[[ "$indexes" == "$template_indexes" ]] ||' 'true ||' "index names that differ from the template's are accepted"
  mutant RC4 test-render-spark-config.sh render-spark-config.sh "! grep -qF '\${' \"\${WORK}/rendered\" ||" "true ||" "a remaining dollar-brace is written"
  mutant RC5 test-render-spark-config.sh render-spark-config.sh '|NEPTUNE_ENDPOINT|VECTOR_BUCKET|' '|NEPTUNE_ENDPOINT|' "one of the seven tokens is not replaced"
  mutant RC6 test-render-spark-config.sh render-spark-config.sh '    die "--out is inside the repository and not gitignored' '    true "--out is inside the repository and not gitignored' "the rendered file (with the account ID) may be written into a tracked path"
  mutant RC7 test-render-spark-config.sh render-spark-config.sh '((REPLACE == 1)) || die "--out already exists' 'true || die "--out already exists' "an existing rendered file is overwritten without --replace"
  mutant RC8 test-render-spark-config.sh render-spark-config.sh 'git -C "$SC_REPO_ROOT" diff --quiet HEAD -- "$TEMPLATE_REL" ||' 'true ||' "a template modified from HEAD is rendered"
  mutant RC9 test-render-spark-config.sh render-spark-config.sh '(content not shown: it holds the account ID)"' '(content not shown: it holds the account ID)"; cat "${WORK}/rendered"' "the rendered content (account ID) is printed"
  mutant RC10 test-render-spark-config.sh render-spark-config.sh '[[ "${!v}" =~ $BUCKET_RE ]] ||' 'true ||' "a bucket value with a quote reaches the HOCON"
  mutant H6 test-write-api-auth-header.sh write-api-auth-header.sh 'if ((EXECUTE == 0)); then' 'if false; then' "the dry run reads the secret and writes the file"
}

say "mutants: ${N}; killed: ${KILLED}; problems (survived, not applied, failed baselines): ${BAD} (logs ${LOG_DIR})"
((BAD == 0 && KILLED == N))
