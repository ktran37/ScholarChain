#!/usr/bin/env bash
# Offline tests of scripts/cleanup.sh (P12-R1-03, -09, -10): list mode never changes the real
# state (the preview plan runs on a state copy without the read-only role); resources outside
# state (RUNNING executions, active ScholarChain EMR clusters, RUNNING one-off tasks) are listed and
# refuse the teardown; in execute mode the destroy count is checked against the record BEFORE any
# state rm; the real destroy plan must match the preview; the read-only role is kept. The fake
# terraform refuses a destroy plan while the role is in the state it plans on, like
# prevent_destroy does.
set -euo pipefail
# shellcheck source=scripts/test/lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

setup_repo
cd "$REPO"
write_outputs "$(head_of)"
# --execute runs Terraform under the human's own credentials (P12-R4-04); the fake caller is a
# human administrator role. The read-only and deployment roles are refused below.
HUMAN_ARN="arn:aws:sts::111122223333:assumed-role/HumanAdmin/someone"
echo "$HUMAN_ARN" >"${FAKE_DIR}/caller-arn"
ROOT="${REPO}/infra/terraform/envs/course"
STATE="${ROOT}/terraform.tfstate"
git_repo check-ignore -q "infra/terraform/envs/course/terraform.tfstate" || fail "terraform.tfstate is not gitignored"
reset_state() {
  printf '%s\n' \
    'module.foundation.aws_iam_role.readonly' \
    'module.foundation.aws_iam_role_policy_attachment.readonly' \
    'module.data_lake.aws_s3_bucket.this["raw"]' \
    'module.data_lake.aws_s3_bucket.this["curated"]' \
    'module.dynamodb.aws_dynamodb_table.this["RunLedger"]' \
    'module.neptune.aws_neptune_cluster.this' \
    'module.network.aws_vpc.this' >"$STATE"
  cp "$STATE" "${T}/state.before"
}
state_unchanged() { cmp -s "$STATE" "${T}/state.before" || fail "$1: the real state changed: $(cat "$STATE")"; }
real_state_rm() { tf_calls | grep -E '^state rm ' | grep -v -- '-state=' || true; }

echo 0 >"${T}/n"
record() { # record <destroy-count> [data-loss-acknowledged]: writes and commits; prints the path
  local n rel
  n=$(($(cat "${T}/n") + 1))
  echo "$n" >"${T}/n"
  rel="docs/agent-runs/test/human-gate-cleanup-${n}.md"
  write_record "$rel" "approval: cleanup" "environment: course" "destroy-count: $1" "data-loss-acknowledged: ${2:-yes}"
  commit_all "human: cleanup record ${n}" >/dev/null
  printf '%s' "$rel"
}

# ---------------------------------------------------------------- Terraform-level protection (P12-R1-10)
FOUNDATION="${REAL_ROOT}/infra/terraform/modules/foundation/main.tf"
for r in 'aws_iam_role" "readonly' 'aws_iam_role_policy_attachment" "readonly'; do
  awk -v r="resource \"${r}\"" 'index($0, r) { inblock = 1 } inblock && /prevent_destroy = true/ { found = 1 } inblock && /^}/ { exit }
    END { exit !found }' "$FOUNDATION" || fail "prevent_destroy missing on ${r}"
done
ok "the read-only role and its attachment carry prevent_destroy = true in modules/foundation"

# Objects in the reports bucket: three under evidence/ (one key with spaces), one under
# log-exports/ plus a zero-byte folder marker (a key ending in "/", P13-R1-09), one elsewhere (not
# preserved), and one in another bucket.
REPORTS="scholarchain-course-reports-abc123"
SPACED="evidence/evidence-20261117T000000Z/notes from the final run.txt"
printf '%s\n' "${REPORTS}/evidence/evidence-20261117T000000Z/INDEX.md" "${REPORTS}/evidence/evidence-20261117T000000Z/SHA256SUMS" \
  "${REPORTS}/${SPACED}" "${REPORTS}/log-exports/" "${REPORTS}/log-exports/api-final.json.gz" "${REPORTS}/log-exports/console-folder/" \
  "${REPORTS}/reports/load-rejections/run-1/part-00000" "scholarchain-course-logs-abc123/evidence/not-this-bucket" >"${FAKE_DIR}/s3-objects"

# ---------------------------------------------------------------- list mode
reset_state
reset_fake_logs
out="${T}/list.out"
run_ok "list mode" "$out" bash scripts/cleanup.sh --env course
has "$out" "DESTROY count: 5"
has "$out" "KEEP	-	module.foundation.aws_iam_role.readonly"
has "$out" "stateful	aws_s3_bucket	module.data_lake.aws_s3_bucket.this[\"raw\"]"
has "$out" "blockers: 0"
state_unchanged "list mode"
[[ -z "$(real_state_rm)" ]] || fail "list mode removed addresses from the real state: $(real_state_rm)"
tf_calls | grep -q -- "-state=.*preview.tfstate -out=" || fail "the preview plan did not use the state copy: $(tf_calls)"
[[ -z "$(find "${REPO}/target/cleanup" -name 'preview.tfstate')" ]] || fail "the state copy was not deleted"
tf_calls | grep -qx -- 'init -input=false -no-color -lockfile=readonly' || fail "init without -lockfile=readonly"
no_apply "list mode"
ok "list mode: preview on a deleted state copy, 5 to destroy, role KEEP, real state untouched, no apply"

# ---------------------------------------------------------------- decision D7: the preserve list
has "$out" "PRESERVE	local-state	infra/terraform/envs/course/terraform.tfstate (and terraform.tfstate.backup): never deleted"
has "$out" "PRESERVE	s3-prefix	s3://${REPORTS}/evidence/ (3 object(s))"
has "$out" "PRESERVE	s3-prefix	s3://${REPORTS}/log-exports/ (1 object(s))"
aws_calls | grep -qxF -- "s3api list-objects-v2 --region us-east-1 --bucket ${REPORTS} --prefix evidence/ --query Contents[].Key --output json" ||
  fail "prefix listing: $(aws_calls | grep list-objects-v2)"
ok "P13-R1-09: the prefix count reads the JSON key list; a key with spaces counts once, folder markers (keys ending in /) not at all"
has "$out" "PRESERVE	run-logs	target/cleanup/course-"
has "$out" "PRESERVE	iam-role	module.foundation.aws_iam_role.readonly (in AWS; removed from state only)"
pres_l="$(line_in "$out" "PRESERVE	local-state")"
for later in "::step:: check for resources outside Terraform state" "::step:: list mode: terraform plan -destroy" "DESTROY	"; do
  l="$(line_in "$out" "$later")"
  if ! { [[ -n "$pres_l" && -n "$l" ]] && ((pres_l < l)); }; then fail "the preserve list is not printed before '${later}'"; fi
done
[[ -z "$(find "${REPO}/target/cleanup" -path '*/preserved/*' -type f)" ]] || fail "list mode downloaded objects"
if aws_calls | grep -q '^s3 '; then fail "list mode made an s3 transfer call: $(aws_calls)"; fi
if grep -F 'DESTROY' "$out" | grep -Fq 'terraform.tfstate'; then fail "the state file is in the destroy list"; fi
ok "D7: list mode prints the preserve list (state, evidence/ and log-exports/ with counts, run logs, role) before any plan or DESTROY line, and downloads nothing"
usage_out="${T}/cleanup-help.out"
run_ok "cleanup --help" "$usage_out" bash scripts/cleanup.sh --help
has "$usage_out" "KEPT (the preserve list, decision D7)"
has "$usage_out" "REMOVED by --execute"
has "$usage_out" "s3://<reports bucket>/evidence/"
has "$usage_out" "s3://<reports bucket>/log-exports/"
ok "D7: --help says what is kept and what is removed"

# P12-R6-03: a workspace other than default is refused after init, before any plan or call.
echo "empty" >"${FAKE_DIR}/workspace"
reset_fake_logs
run_refused "cleanup in a non-default workspace" "the selected Terraform workspace is 'empty', not 'default'" bash scripts/cleanup.sh --env course
if tf_calls | grep -Eq '^(plan|state|output|apply) '; then fail "cleanup went on in a non-default workspace: $(tf_calls)"; fi
no_aws_calls "non-default workspace"
state_unchanged "non-default workspace"
rm "${FAKE_DIR}/workspace"
ok "P12-R6-03: cleanup.sh refuses a non-default workspace before any output read, plan, state change or AWS call"

# ---------------------------------------------------------------- resources outside state
printf '%s\n' "arn:aws:states:us-east-1:111122223333:execution:scholarchain-course-bounded-pipeline:run-1" \
  "arn:aws:states:us-east-1:111122223333:execution:scholarchain-course-batch-task:loader-a1-0123" >"${FAKE_DIR}/running-executions"
printf 'j-ABC123\tj-OTHER9\n' >"${FAKE_DIR}/active-clusters"
echo "ScholarChain" >"${FAKE_DIR}/cluster-project-j-ABC123"
echo "SomethingElse" >"${FAKE_DIR}/cluster-project-j-OTHER9"
echo "arn:aws:ecs:us-east-1:111122223333:task/scholarchain-course/loader1" >"${FAKE_DIR}/running-tasks-scholarchain-course-loader"
echo "None" >"${FAKE_DIR}/running-tasks-scholarchain-course-embedding"
reset_fake_logs
run_refused "list mode with resources outside state" "4 resource(s) outside Terraform state would break the destroy" bash scripts/cleanup.sh --env course
has "${T}/refused.out" "step-functions execution RUNNING	arn:aws:states:us-east-1:111122223333:execution:scholarchain-course-bounded-pipeline:run-1"
has "${T}/refused.out" "step-functions execution RUNNING	arn:aws:states:us-east-1:111122223333:execution:scholarchain-course-batch-task:loader-a1-0123"
has "${T}/refused.out" "EMR cluster not terminated (Project=ScholarChain)	j-ABC123"
hasnt "${T}/refused.out" "j-OTHER9	"
has "${T}/refused.out" "one-off ECS task RUNNING (scholarchain-course-loader)"
has "${T}/refused.out" "DESTROY count: 5"
state_unchanged "list mode with blockers"
ok "list mode lists the pipeline and batch-task executions (P12-R3-04), the ScholarChain cluster (not the other one) and the loader task, and exits non-zero"
for c in "stepfunctions list-executions --region us-east-1 --state-machine-arn arn:aws:states:us-east-1:111122223333:stateMachine:scholarchain-course-bounded-pipeline --status-filter RUNNING" \
  "stepfunctions list-executions --region us-east-1 --state-machine-arn arn:aws:states:us-east-1:111122223333:stateMachine:scholarchain-course-batch-task --status-filter RUNNING" \
  "emr list-clusters --region us-east-1 --active" "ecs list-tasks --region us-east-1 --cluster scholarchain-course --family scholarchain-course-entity-resolution --desired-status RUNNING"; do
  aws_calls | grep -qF -- "$c" || fail "missing read-only call: ${c}"
done
if aws_calls | grep -Ev '^(stepfunctions list-executions|emr list-clusters|emr describe-cluster|ecs list-tasks|s3api list-objects-v2) ' | grep -q .; then
  fail "non-read AWS call: $(aws_calls)"
fi
ok "the out-of-state check uses only list/describe calls"

REC_BLOCKED="$(record 5)"
reset_fake_logs
run_refused "execute with resources outside state" "nothing was changed" bash scripts/cleanup.sh --env course --execute --approval-record "$REC_BLOCKED"
state_unchanged "execute with blockers"
[[ -z "$(real_state_rm)" ]] || fail "state rm ran despite blockers"
no_apply "execute with blockers"
ok "execute refuses before any state change while resources outside state exist (P12-R1-09)"
rm -f "${FAKE_DIR}/running-executions" "${FAKE_DIR}/active-clusters" "${FAKE_DIR}"/running-tasks-*

export FAKE_AWS_FAIL="emr list-clusters"
run_refused "out-of-state check cannot list clusters" "cannot list active EMR clusters (read-only call failed); refusing" bash scripts/cleanup.sh --env course
unset FAKE_AWS_FAIL

# ---------------------------------------------------------------- execute: count checked before state rm
reset_fake_logs
run_refused "record count differs" "the destroy plan has 5 resources; the record approved 7; nothing was changed" \
  bash scripts/cleanup.sh --env course --execute --approval-record "$(record 7)"
state_unchanged "count mismatch"
[[ -z "$(real_state_rm)" ]] || fail "state rm ran before the count check: $(real_state_rm)"
no_apply "count mismatch"
run_ok "list mode after the mismatch" "${T}/relist.out" bash scripts/cleanup.sh --env course
has "${T}/relist.out" "DESTROY count: 5"
ok "a count mismatch refuses BEFORE any state rm; a rerun of list mode still prints the same count (P12-R1-09)"
run_refused "record without data-loss acknowledgement" "record lacks data-loss-acknowledged: yes" \
  bash scripts/cleanup.sh --env course --execute --approval-record "$(record 5 no)"
run_refused "execute without a record" "--approval-record is required" bash scripts/cleanup.sh --env course --execute
state_unchanged "record refusals"

# ---------------------------------------------------------------- P12-R4-04, -05: before any Terraform call
REC_ID="$(record 5)"
reset_fake_logs
run_refused "TF_VAR_ set (list mode)" "Terraform environment inputs are set" env TF_VAR_cleanup_mode=false bash scripts/cleanup.sh --env course
has "${T}/refused.out" "  TF_VAR_cleanup_mode"
run_refused "TF_CLI_ARGS set (execute)" "Terraform environment inputs are set" env TF_CLI_ARGS=-target=x bash scripts/cleanup.sh --env course \
  --execute --approval-record "$REC_ID"
mkdir -p infra/terraform/modules/foundation
echo '# local' >infra/terraform/modules/foundation/keep_override.tf
run_refused "ignored *_override.tf (list mode)" "gitignored Terraform files that Terraform loads automatically exist" bash scripts/cleanup.sh --env course
run_refused "ignored *_override.tf (execute)" "gitignored Terraform files that Terraform loads automatically exist" bash scripts/cleanup.sh --env course \
  --execute --approval-record "$REC_ID"
rm infra/terraform/modules/foundation/keep_override.tf
[[ ! -s "${FAKE_DIR}/terraform.log" && ! -s "${FAKE_DIR}/aws.log" ]] || fail "an environment or ignored-file refusal called terraform or aws"
ok "cleanup.sh refuses TF_VAR_*/TF_CLI_ARGS* and ignored override files before any Terraform or AWS call, in both modes"
# P12-R5-03: git is a required tool, and a failing git refuses (fails closed) before any call.
mkdir -p "${T}/badgit"
printf '#!/bin/sh\necho "fatal: fake git failure" >&2\nexit 128\n' >"${T}/badgit/git"
chmod +x "${T}/badgit/git"
reset_fake_logs
run_refused "cleanup with a failing git" "cannot list gitignored files under infra/terraform (git ls-files failed); refusing" \
  env PATH="${T}/badgit:${PATH}" bash scripts/cleanup.sh --env course
mkdir -p "${T}/nogit"
for f in /bin/* /usr/bin/*; do
  [[ "$(basename "$f")" == git ]] || ln -sf "$f" "${T}/nogit/$(basename "$f")"
done
ln -sf "$(command -v jq)" "${T}/nogit/jq"
run_refused "cleanup without git on PATH" "required tool not found: git" env PATH="${TEST_LIB_DIR}/fakes:${T}/nogit" bash scripts/cleanup.sh --env course
[[ ! -s "${FAKE_DIR}/terraform.log" && ! -s "${FAKE_DIR}/aws.log" ]] || fail "a git refusal called terraform or aws"
ok "cleanup.sh requires git and refuses when git fails, before any Terraform or AWS call"
for role in ScholarChainReadOnly scholarchain-course-deployer; do
  echo "arn:aws:sts::111122223333:assumed-role/${role}/someone" >"${FAKE_DIR}/caller-arn"
  reset_fake_logs
  run_refused "cleanup --execute as ${role}" "Terraform would run as the ${role} role, which cannot apply" \
    bash scripts/cleanup.sh --env course --execute --approval-record "$REC_ID"
  [[ "$(aws_calls)" == "sts get-caller-identity --query Arn --output text" && ! -s "${FAKE_DIR}/terraform.log" ]] ||
    fail "calls before the identity refusal: $(aws_calls) $(tf_calls)"
done
state_unchanged "identity refusals"
ok "cleanup --execute refuses Terraform as ScholarChainReadOnly or the deployment role before any Terraform call"
echo "$HUMAN_ARN" >"${FAKE_DIR}/caller-arn"

# ---------------------------------------------------------------- D7: a failed preserve refuses before any state change
REC="$(record 5)"
reset_fake_logs
export FAKE_S3_CP_DROP=1
run_refused "evidence download incomplete" "lists 3 object(s) but 2 file(s) are in" bash scripts/cleanup.sh --env course --execute --approval-record "$REC"
has "${T}/refused.out" "nothing was changed"
unset FAKE_S3_CP_DROP
export FAKE_AWS_FAIL="s3 cp"
run_refused "evidence download fails" "download of s3://${REPORTS}/evidence/ failed" bash scripts/cleanup.sh --env course --execute --approval-record "$REC"
unset FAKE_AWS_FAIL
export FAKE_AWS_FAIL="s3api list-objects-v2"
run_refused "evidence prefix cannot be listed" "cannot list s3://${REPORTS}/evidence/ (read-only call failed); refusing" bash scripts/cleanup.sh --env course
unset FAKE_AWS_FAIL
state_unchanged "preserve failures"
[[ -z "$(real_state_rm)" ]] || fail "state rm ran although the preserve step failed: $(real_state_rm)"
no_apply "preserve failures"
ok "D7: an incomplete or failed download of a preserved prefix, or an unlistable prefix, refuses before any state rm or apply"

# ---------------------------------------------------------------- execute: positive
reset_fake_logs
out="${T}/exec.out"
run_ok "cleanup execute" "$out" bash scripts/cleanup.sh --env course --execute --approval-record "$REC"
has "$out" "cleanup complete; ScholarChainReadOnly kept"
[[ ! -s "$STATE" ]] || fail "state not empty after cleanup: $(cat "$STATE")"
# D7: preserved items. The state file still exists; the two prefixes were downloaded (and only
# they); the preserve step ran before the state rm and the apply; nothing was written to S3.
[[ -f "$STATE" ]] || fail "the local state file was deleted"
run_dir="$(sed -n 's#^PRESERVE	run-logs	\(target/cleanup/[^ ]*\)/ .*#\1#p' "$out" | head -n 1)"
[[ -n "$run_dir" && -d "${REPO}/${run_dir}" ]] || fail "run directory not found: ${run_dir}"
for f in evidence/evidence-20261117T000000Z/INDEX.md evidence/evidence-20261117T000000Z/SHA256SUMS log-exports/api-final.json.gz "$SPACED"; do
  [[ "$(cat "${REPO}/${run_dir}/preserved/${f}")" == "object ${REPORTS}/${f}" ]] || fail "preserved ${f} missing or wrong"
done
[[ "$(find "${REPO}/${run_dir}/preserved" -type f | wc -l | tr -d ' ')" == 4 ]] || fail "unexpected preserved files: $(find "${REPO}/${run_dir}/preserved" -type f)"
[[ -d "${REPO}/${run_dir}/preserved/log-exports/console-folder" ]] || fail "the folder marker did not become a directory"
has "$out" "preserved s3://${REPORTS}/evidence/: 3 object(s)"
has "$out" "preserved s3://${REPORTS}/log-exports/: 1 object(s)"
ok "P13-R1-09: a key with spaces is downloaded and counted once; the folder markers count neither as listed objects nor as files, so --execute is not refused"
pres_l="$(line_in "$out" "::step:: preserve the evidence and log-export prefixes")"
list_l="$(line_in "$out" "PRESERVE	local-state")"
rm_l="$(line_in "$out" "::step:: remove the hand-made read-only role from state")"
apply_l="$(line_in "$out" "::step:: terraform apply (destroy plan)")"
if ! { [[ -n "$list_l" && -n "$pres_l" && -n "$rm_l" && -n "$apply_l" ]] && ((list_l < pres_l && pres_l < rm_l && rm_l < apply_l)); }; then
  fail "order of preserve list, download, state rm and apply: ${list_l} ${pres_l} ${rm_l} ${apply_l}"
fi
if aws_calls | grep '^s3 ' | grep -Ev "^s3 cp --region us-east-1 --recursive --only-show-errors s3://${REPORTS}/(evidence|log-exports)/ ${REPO}/target/cleanup/[^ ]+/preserved/(evidence|log-exports)/$" | grep -q .; then
  fail "an s3 call other than the two downloads: $(aws_calls | grep '^s3 ')"
fi
if tf_calls | grep -F 'terraform.tfstate' | grep -v 'preview.tfstate' | grep -q .; then fail "a terraform call named the real state file: $(tf_calls)"; fi
has "$out" "preserved: infra/terraform/envs/course/terraform.tfstate (no resources)"
ok "D7: execute prints the preserve list, downloads evidence/ (2) and log-exports/ (1) before the state rm and the apply, keeps the state file, and never writes to S3"
preview="$(tf_calls | grep -n -- '-state=.*preview.tfstate -out=' | head -n 1 | cut -d: -f1)"
rm_line="$(tf_calls | grep -n -E '^state rm -no-color module\.foundation\.aws_iam_role\.readonly$' | head -n 1 | cut -d: -f1)"
real_plan="$(tf_calls | grep -n -E '^plan -destroy .*-out=.*/destroy\.tfplan$' | head -n 1 | cut -d: -f1)"
apply_line="$(tf_calls | grep -n -E '^apply -input=false -no-color .*/destroy\.tfplan$' | head -n 1 | cut -d: -f1)"
[[ -n "$preview" && -n "$rm_line" && -n "$real_plan" && -n "$apply_line" ]] || fail "missing steps: $(tf_calls)"
((preview < rm_line && rm_line < real_plan && real_plan < apply_line)) || fail "wrong order: $(tf_calls)"
ok "execute order: preview (copy) -> count check -> state rm of the role -> real destroy plan -> apply; state empty"
[[ "$(real_state_rm | wc -l | tr -d ' ')" == 2 ]] || fail "expected exactly two real state rm calls: $(real_state_rm)"
ok "only the two read-only role addresses are removed from state; they are never planned for destroy"

# ---------------------------------------------------------------- inputs
run_refused "no --env" "--env is required" bash scripts/cleanup.sh
run_refused "unknown env" "unknown environment 'dev'" bash scripts/cleanup.sh --env dev
jq 'del(.image_tag)' "${FAKE_DIR}/outputs.json" >"${T}/o.json" && mv "${T}/o.json" "${FAKE_DIR}/outputs.json"
run_refused "nothing deployed" "no image_tag output: nothing is deployed in course" bash scripts/cleanup.sh --env course

echo "PASS: ${PASS} checks (scripts/cleanup.sh; offline, fakes only)"
