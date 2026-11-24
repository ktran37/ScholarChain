#!/usr/bin/env bash
# Offline tests of scripts/cleanup.sh (P12-R1-03, -09, -10): list mode never changes the real
# state (the preview plan runs on a state copy without the read-only role); resources outside
# state (RUNNING executions, active ScholarChain EMR clusters, RUNNING one-off tasks) are listed and
# refuse the teardown; in execute mode the destroy count is checked against the record BEFORE any
# state rm; the real destroy plan must match the preview; the read-only role is kept. The fake
# terraform refuses a destroy plan while the role is in the state it plans on, like
# prevent_destroy does.
#
# P14-WO-09: the fake `state list` exits 141 when it writes into a pipe, as the real Terraform
# 1.16.5 does when `grep -q` closes the pipe at the first match (reproduced on a state copy); under
# pipefail that made the old `state list | grep -qxF` read the role as absent, so the state rm was
# skipped and the live destroy plan hit prevent_destroy. FAKE_TF_STATE_LIST_SIGPIPE=0 turns this
# model off (used to show the other fail-before cases separately). A `state rm` that does not remove
# (or removes too much) must be caught by the script's own check, before any plan.
set -euo pipefail
# shellcheck source=scripts/test/lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"
export FAKE_TF_STATE_LIST_SIGPIPE="${FAKE_TF_STATE_LIST_SIGPIPE-1}"
# P14-WO-09a: the fake `state rm` on the copy also writes <copy>.<timestamp>.backup, as Terraform
# 1.16.5 did with `-backup=-`; whether `-backup=<path>` stops it is not verified, so the tests
# assume it does not. FAKE_TF_STATE_RM_TS_BACKUP=0 turns this model off.
export FAKE_TF_STATE_RM_TS_BACKUP="${FAKE_TF_STATE_RM_TS_BACKUP-1}"
# Every check on a command's output reads the whole output (`grep ... >/dev/null`, never
# `| grep -q`), so a writer killed by SIGPIPE cannot turn a check into a silent pass under
# pipefail (P14-WO-09a, review finding 5).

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
for r in 'aws_iam_role" "readonly' 'aws_iam_role_policy_attachment" "readonly' 'aws_iam_role_policy" "readonly_s3vectors'; do
  awk -v r="resource \"${r}\"" 'index($0, r) { inblock = 1 } inblock && /prevent_destroy = true/ { found = 1 } inblock && /^}/ { exit }
    END { exit !found }' "$FOUNDATION" || fail "prevent_destroy missing on ${r}"
done
ok "the read-only role, its attachment and its inline policy readonly_s3vectors carry prevent_destroy = true in modules/foundation"
# P15-WO-06: every prevent_destroy address of modules/foundation is a KEEP address of cleanup.sh
# (removed from state before the destroy, so the teardown keeps it in AWS).
for a in module.foundation.aws_iam_role.readonly module.foundation.aws_iam_role_policy_attachment.readonly \
  module.foundation.aws_iam_role_policy.readonly_s3vectors; do
  grep -qxF "  \"${a}\"" scripts/cleanup.sh || fail "${a} is not in cleanup.sh KEEP_ADDRESSES"
done
[[ "$(grep -c 'prevent_destroy = true' "$FOUNDATION")" == 3 ]] || fail "modules/foundation has another prevent_destroy resource; add it to KEEP_ADDRESSES"
ok "P15-WO-06: the three prevent_destroy addresses of modules/foundation are exactly the KEEP_ADDRESSES of cleanup.sh"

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
[[ -z "$(find "${REPO}/target/cleanup" -name 'preview.tfstate*')" ]] || fail "the state copy or its backup was not deleted: $(find "${REPO}/target/cleanup" -name 'preview.tfstate*')"
tf_calls | grep -qx -- 'init -input=false -no-color -lockfile=readonly' || fail "init without -lockfile=readonly"
no_apply "list mode"
ok "list mode: preview on a deleted state copy, 5 to destroy, role KEEP, real state untouched, no apply"
# P14-WO-09: the trim of the copy is one state rm naming both addresses, with the backup next to
# the copy (deleted with it), and it is verified before the plan.
tf_calls | grep -Eq -- '^state rm -no-color -state=[^ ]*/preview\.tfstate -backup=[^ ]*/preview\.tfstate\.backup module\.foundation\.aws_iam_role\.readonly module\.foundation\.aws_iam_role_policy_attachment\.readonly$' ||
  fail "the copy's state rm: $(tf_calls | grep '^state rm' || true)"
has "$out" "the state copy no longer holds the 3 read-only role address(es); its other 5 address(es) are unchanged (removed now: 2)"
trim_l="$(line_in "$out" "the state copy no longer holds")"
plan_l="$(line_in "$out" "Plan: 0 to add")"
if ! { [[ -n "$trim_l" && -n "$plan_l" ]] && ((trim_l < plan_l)); }; then fail "the trim check is not before the preview plan: ${trim_l} ${plan_l}"; fi
ok "P14-WO-09: with a state list that dies of SIGPIPE in a pipe (real Terraform 1.16.5), the copy still loses both role addresses; the check runs before the plan"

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
if aws_calls | grep '^s3 ' >/dev/null; then fail "list mode made an s3 transfer call: $(aws_calls)"; fi
if grep -F 'DESTROY' "$out" | grep -F 'terraform.tfstate' >/dev/null; then fail "the state file is in the destroy list"; fi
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
if tf_calls | grep -E '^(plan|state|output|apply) ' >/dev/null; then fail "cleanup went on in a non-default workspace: $(tf_calls)"; fi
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
if aws_calls | grep -Ev '^(stepfunctions list-executions|emr list-clusters|emr describe-cluster|ecs list-tasks|s3api list-objects-v2) ' | grep . >/dev/null; then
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

# ---------------------------------------------------------------- P14-WO-09a finding 1: rerun with the role already out of state
# A first --execute removed the two role addresses from the real state and then failed before the
# apply; the human reruns with the same record. Both modes pass with the same DESTROY count, no
# state rm call is made (neither on the copy nor on the real state), and both checks say
# "removed now: 0".
reset_state
grep -vE '^module\.foundation\.aws_iam_role(_policy_attachment)?\.readonly$' "$STATE" >"${T}/state.norole"
cp "${T}/state.norole" "$STATE"
cp "$STATE" "${T}/state.before"
no_state_rm() { if tf_calls | grep -E '^state rm ' >/dev/null; then fail "$1: a state rm was made: $(tf_calls | grep -E '^state rm ')"; fi; }
reset_fake_logs
out="${T}/rerun-list.out"
run_ok "list mode, role already out of the real state" "$out" bash scripts/cleanup.sh --env course
has "$out" "DESTROY count: 5"
has "$out" "the state copy no longer holds the 3 read-only role address(es); its other 5 address(es) are unchanged (removed now: 0)"
no_state_rm "list mode rerun"
no_apply "list mode rerun"
state_unchanged "list mode rerun"
reset_fake_logs
out="${T}/rerun-exec.out"
run_ok "execute, role already out of the real state (same record, destroy-count 5)" "$out" \
  bash scripts/cleanup.sh --env course --execute --approval-record "$REC"
has "$out" "the state copy no longer holds the 3 read-only role address(es); its other 5 address(es) are unchanged (removed now: 0)"
has "$out" "the real state no longer holds the 3 read-only role address(es); its other 5 address(es) are unchanged (removed now: 0)"
[[ "$(grep -c -F 'DESTROY count: 5' "$out")" == 2 ]] || fail "expected 'DESTROY count: 5' for the preview and the real plan"
has "$out" "cleanup complete; ScholarChainReadOnly kept"
no_state_rm "execute rerun"
tf_calls | grep -E '^apply -input=false -no-color .*/destroy\.tfplan$' >/dev/null || fail "the rerun did not apply the destroy plan: $(tf_calls)"
[[ ! -s "$STATE" ]] || fail "state not empty after the rerun: $(cat "$STATE")"
ok "P14-WO-09a finding 1: with the role already out of the real state, list mode and --execute (same record count) pass, make no state rm call and report removed now: 0"
reset_state

# ---------------------------------------------------------------- P14-WO-09: unverified state rm
no_plan() { if tf_calls | grep -E '^plan ' >/dev/null; then fail "$1: a plan ran: $(tf_calls | grep '^plan ')"; fi; }
reset_fake_logs
run_refused "list mode, state rm on the copy removes nothing" \
  "terraform state rm reported success but module.foundation.aws_iam_role.readonly is still in the state copy" \
  env FAKE_TF_STATE_RM_NOOP=copy bash scripts/cleanup.sh --env course
has "${T}/refused.out" "the real state was not changed"
no_plan "no-op state rm on the copy"
state_unchanged "no-op state rm on the copy"
reset_fake_logs
run_refused "list mode, state rm on the copy removes too much" \
  "the state copy changed beyond the 3 read-only role address(es)" \
  env FAKE_TF_STATE_RM_EXTRA='module.network.aws_vpc.this' bash scripts/cleanup.sh --env course
has "${T}/refused.out" "< module.network.aws_vpc.this" # expected, not found
no_plan "over-removing state rm on the copy"
state_unchanged "over-removing state rm on the copy"
reset_fake_logs
run_refused "list mode, state list fails" "terraform state list of the state copy failed (exit 3)" \
  env FAKE_TF_STATE_LIST_RC=3 bash scripts/cleanup.sh --env course
no_plan "failing state list"
state_unchanged "failing state list"
ok "P14-WO-09: list mode refuses, before any plan, when the copy's state rm removes nothing or too much, or state list fails"

REC_NOOP="$(record 5)"
reset_fake_logs
run_refused "execute, state rm on the real state removes nothing" \
  "terraform state rm reported success but module.foundation.aws_iam_role.readonly is still in the real state" \
  env FAKE_TF_STATE_RM_NOOP=real bash scripts/cleanup.sh --env course --execute --approval-record "$REC_NOOP"
if tf_calls | grep -E '^plan -destroy .*/destroy\.tfplan$' >/dev/null; then fail "the real destroy plan ran after an unverified state rm"; fi
has "${T}/refused.out" "the real state may still have changed (compare target/cleanup/"
has "${T}/refused.out" 'see infra/terraform/README.md, section "Teardown recovery"'
no_apply "no-op state rm on the real state"
state_unchanged "no-op state rm on the real state"
reset_fake_logs
run_refused "execute, state rm on the real state removes too much" \
  "the real state changed beyond the 3 read-only role address(es)" \
  env FAKE_TF_STATE_RM_EXTRA='module.network.aws_vpc.this' FAKE_TF_STATE_RM_EXTRA_ON=real bash scripts/cleanup.sh --env course --execute --approval-record "$REC_NOOP"
has "${T}/refused.out" "nothing was destroyed"
# P14-WO-09a finding 3: this die fires exactly when MORE than the role was lost, and says so.
has "${T}/refused.out" "the real state LOST MORE than the read-only role addresses"
has "${T}/refused.out" "do not rerun: restore the lost addresses first"
hasnt "${T}/refused.out" "may have lost only the read-only role addresses"
if tf_calls | grep -E '^plan -destroy .*/destroy\.tfplan$' >/dev/null; then fail "the real destroy plan ran after an over-removing state rm"; fi
no_apply "over-removing state rm on the real state"
ok "P14-WO-09: execute refuses before the real destroy plan when the real state rm removes nothing or too much (P14-WO-09a: the messages say what changed and point to Teardown recovery)"
reset_state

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
if aws_calls | grep '^s3 ' | grep -Ev "^s3 cp --region us-east-1 --recursive --only-show-errors s3://${REPORTS}/(evidence|log-exports)/ ${REPO}/target/cleanup/[^ ]+/preserved/(evidence|log-exports)/$" | grep . >/dev/null; then
  fail "an s3 call other than the two downloads: $(aws_calls | grep '^s3 ')"
fi
if tf_calls | grep -F 'terraform.tfstate' | grep -v 'preview.tfstate' | grep . >/dev/null; then fail "a terraform call named the real state file: $(tf_calls)"; fi
has "$out" "preserved: infra/terraform/envs/course/terraform.tfstate (no resources)"
ok "D7: execute prints the preserve list, downloads evidence/ (2) and log-exports/ (1) before the state rm and the apply, keeps the state file, and never writes to S3"
preview="$(tf_calls | grep -n -- '-state=.*preview.tfstate -out=' | head -n 1 | cut -d: -f1)"
rm_line="$(tf_calls | grep -n -E '^state rm -no-color module\.foundation\.aws_iam_role\.readonly module\.foundation\.aws_iam_role_policy_attachment\.readonly$' | head -n 1 | cut -d: -f1)"
real_plan="$(tf_calls | grep -n -E '^plan -destroy .*-out=.*/destroy\.tfplan$' | head -n 1 | cut -d: -f1)"
apply_line="$(tf_calls | grep -n -E '^apply -input=false -no-color .*/destroy\.tfplan$' | head -n 1 | cut -d: -f1)"
[[ -n "$preview" && -n "$rm_line" && -n "$real_plan" && -n "$apply_line" ]] || fail "missing steps: $(tf_calls)"
((preview < rm_line && rm_line < real_plan && real_plan < apply_line)) || fail "wrong order: $(tf_calls)"
ok "execute order: preview (copy) -> count check -> state rm of the role -> real destroy plan -> apply; state empty"
[[ "$(real_state_rm | wc -l | tr -d ' ')" == 1 ]] || fail "expected exactly one real state rm call (both addresses): $(real_state_rm)"
has "$out" "the real state no longer holds the 3 read-only role address(es); its other 5 address(es) are unchanged"
ok "only the two read-only role addresses are removed from state (one verified state rm); they are never planned for destroy"

RECOVERY_REF='see infra/terraform/README.md, section "Teardown recovery"'
real_plan_ran() { tf_calls | grep -E '^plan -destroy .*/destroy\.tfplan$' >/dev/null; }

# ---------------------------------------------------------------- P14-WO-09a finding 6: the after-list fails
# The second `state list` (after the state rm) fails: on the copy (call 2, list mode) and on the
# real state (call 4, execute). Both die before the plan that follows; on the real state the
# message says the role may already be out of state, and a rerun then passes (finding 1).
reset_state
reset_fake_logs
run_refused "list mode, the after-list of the copy fails" \
  "terraform state list of the state copy failed (exit 3); the real state was not changed" \
  env FAKE_TF_STATE_LIST_RC=3 FAKE_TF_STATE_LIST_FAIL_AT=2 bash scripts/cleanup.sh --env course
has "${T}/refused.out" "Error: fake state list failure (call 2)"
no_plan "failing after-list of the copy"
no_apply "failing after-list of the copy"
state_unchanged "failing after-list of the copy"
REC6="$(record 5)"
reset_fake_logs
run_refused "execute, the after-list of the real state fails" \
  "terraform state list of the real state failed (exit 3); the state rm reported success, so the read-only role addresses may already be OUT of the real state" \
  env FAKE_TF_STATE_LIST_RC=3 FAKE_TF_STATE_LIST_FAIL_AT=4 bash scripts/cleanup.sh --env course --execute --approval-record "$REC6"
has "${T}/refused.out" "Error: fake state list failure (call 4)"
has "${T}/refused.out" "$RECOVERY_REF"
if real_plan_ran; then fail "the real destroy plan ran after a failed after-list"; fi
no_apply "failing after-list of the real state"
if grep -E 'readonly$' "$STATE" >/dev/null; then fail "the fake state rm did not remove the role: $(cat "$STATE")"; fi
reset_fake_logs
run_ok "execute rerun after the failed after-list" "${T}/rerun6.out" bash scripts/cleanup.sh --env course --execute --approval-record "$REC6"
has "${T}/rerun6.out" "the real state no longer holds the 3 read-only role address(es); its other 5 address(es) are unchanged (removed now: 0)"
[[ -z "$(real_state_rm)" ]] || fail "the rerun made a real state rm: $(real_state_rm)"
has "${T}/rerun6.out" "cleanup complete; ScholarChainReadOnly kept"
ok "P14-WO-09a finding 6: a failing after-list dies before any plan (copy) or before the real destroy plan (real state, saying the role may already be out of state); the rerun passes"

# ---------------------------------------------------------------- P14-WO-09a finding 4: protected deletes by value
# A role named ScholarChainReadOnly under another address is refused in the preview (list mode,
# nothing changed). An attachment to it under another address, seen only in the real plan, is
# refused after the real state rm and before the apply, with the role-out-of-state note.
reset_state
echo 'module.legacy.aws_iam_role.readonly_copy' >>"$STATE"
cp "$STATE" "${T}/state.before"
jq -n --arg r ScholarChainReadOnly '{"module.legacy.aws_iam_role.readonly_copy": {name: $r}}' >"${T}/before-role.json"
reset_fake_logs
run_refused "list mode, a ScholarChainReadOnly role under another address" \
  "the destroy plan deletes or replaces the hand-made ScholarChainReadOnly role, its policy attachment or its inline policy (1 entries, matched by value); refusing; the real state was not changed" \
  env FAKE_TF_DESTROY_BEFORE="${T}/before-role.json" bash scripts/cleanup.sh --env course
no_apply "role under another address"
state_unchanged "role under another address"
reset_state
echo 'module.foundation.aws_iam_role_policy_attachment.extra' >>"$STATE"
cp "$STATE" "${T}/state.before"
jq -n --arg r ScholarChainReadOnly '{"module.foundation.aws_iam_role_policy_attachment.extra": {role: $r}}' >"${T}/before-att.json"
REC_ATT="$(record 6)"
reset_fake_logs
run_refused "execute, an attachment to ScholarChainReadOnly in the real plan" \
  "the destroy plan deletes or replaces the hand-made ScholarChainReadOnly role, its policy attachment or its inline policy (1 entries, matched by value); refusing; the read-only role addresses are now OUT of the real state" \
  env FAKE_TF_DESTROY_BEFORE="${T}/before-att.json" FAKE_TF_DESTROY_BEFORE_ON=real bash scripts/cleanup.sh --env course --execute --approval-record "$REC_ATT"
has "${T}/refused.out" "$RECOVERY_REF"
real_plan_ran || fail "the refusal did not come from the real destroy plan: $(tf_calls)"
no_apply "attachment under another address"
ok "P14-WO-09a finding 4: the preview and the real destroy plan are checked with plan_protected_deletes (role and attachment by value, any address)"

# ---------------------------------------------------------------- P14-WO-09a finding 2: a failed apply
reset_state
REC_AP="$(record 5)"
reset_fake_logs
run_refused "execute, the apply fails" "destroy failed (exit 1); the destroy may be PARTLY APPLIED" \
  env FAKE_TF_APPLY_RC=1 bash scripts/cleanup.sh --env course --execute --approval-record "$REC_AP"
has "${T}/refused.out" "the read-only role is out of state (it stays in AWS); a rerun with this record is expected to refuse"
has "${T}/refused.out" "$RECOVERY_REF"
ok "P14-WO-09a finding 2: a failed apply says it may be partly applied and points to Teardown recovery"

# ---------------------------------------------------------------- P14-WO-09a item 7: no state copy or backup is left
# The fake `state rm` on the copy writes <copy>.backup (the -backup path) AND
# <copy>.1763560000.backup (FAKE_TF_STATE_RM_TS_BACKUP=1). A failed preview plan keeps them (for
# diagnosis), which shows the fake writes both; a successful preview deletes all of them.
reset_state
rm -rf "${REPO}/target/cleanup"
reset_fake_logs
run_refused "list mode, the preview plan fails" "terraform plan -destroy failed (exit 1); the real state was not changed" \
  env FAKE_TF_PLAN_RC=1 bash scripts/cleanup.sh --env course
kept="$(cd "${REPO}/target/cleanup" && find . -name 'preview.tfstate*' | LC_ALL=C sort | sed 's#^\./[^/]*/##' | tr '\n' ' ')"
[[ "$kept" == "preview.tfstate preview.tfstate.1763560000.backup preview.tfstate.backup " ]] || fail "after a failed preview: ${kept}"
rm -rf "${REPO}/target/cleanup"
reset_fake_logs
run_ok "list mode with a timestamped backup" "${T}/ts.out" bash scripts/cleanup.sh --env course
[[ -z "$(find "${REPO}/target/cleanup" -name 'preview.tfstate*')" ]] || fail "a state copy or backup is left: $(find "${REPO}/target/cleanup" -name 'preview.tfstate*')"
[[ -z "$(find "${REPO}/target/cleanup" -name '*.backup')" ]] || fail "a backup is left: $(find "${REPO}/target/cleanup" -name '*.backup')"
state_unchanged "timestamped backup"
ok "P14-WO-09a item 7: the preview deletes the state copy and every <copy>*.backup (also <copy>.<timestamp>.backup) it wrote"

# ---------------------------------------------------------------- P15-WO-06: the inline policy is kept too
# A state that holds the read-only role's inline policy (module.foundation.aws_iam_role_policy.
# readonly_s3vectors, prevent_destroy): list mode removes all three addresses from the copy in one
# state rm, so the preview plan (which the fake refuses like prevent_destroy while any of them is
# in the planned state) destroys the other 5 only; the real state is untouched.
reset_state
echo 'module.foundation.aws_iam_role_policy.readonly_s3vectors' >>"$STATE"
cp "$STATE" "${T}/state.before"
reset_fake_logs
out="${T}/list-inline.out"
run_ok "list mode with the inline policy in state" "$out" bash scripts/cleanup.sh --env course
has "$out" "DESTROY count: 5"
has "$out" "KEEP	-	module.foundation.aws_iam_role_policy.readonly_s3vectors"
has "$out" "the state copy no longer holds the 3 read-only role address(es); its other 5 address(es) are unchanged"
tf_calls | grep -Eq -- '^state rm -no-color -state=[^ ]*/preview\.tfstate -backup=[^ ]*/preview\.tfstate\.backup module\.foundation\.aws_iam_role\.readonly module\.foundation\.aws_iam_role_policy_attachment\.readonly module\.foundation\.aws_iam_role_policy\.readonly_s3vectors$' ||
  fail "the copy's state rm with the inline policy: $(tf_calls | grep '^state rm' || true)"
if grep -F 'readonly_s3vectors' "$out" | grep -F 'DESTROY' >/dev/null; then fail "the inline policy is listed for destroy"; fi
state_unchanged "inline policy, list mode"
ok "P15-WO-06: list mode keeps the read-only role's inline policy (state rm of all three addresses on the copy; not in the DESTROY list)"
# An inline policy of ScholarChainReadOnly under another address is refused by value.
reset_state
echo 'module.legacy.aws_iam_role_policy.copy' >>"$STATE"
cp "$STATE" "${T}/state.before"
jq -n --arg r ScholarChainReadOnly '{"module.legacy.aws_iam_role_policy.copy": {role: $r, name: "ScholarChainPlanReadS3Vectors"}}' >"${T}/before-inline.json"
reset_fake_logs
run_refused "list mode, an inline policy of ScholarChainReadOnly under another address" \
  "the destroy plan deletes or replaces the hand-made ScholarChainReadOnly role, its policy attachment or its inline policy (1 entries, matched by value); refusing; the real state was not changed" \
  env FAKE_TF_DESTROY_BEFORE="${T}/before-inline.json" bash scripts/cleanup.sh --env course
no_apply "inline policy under another address"
state_unchanged "inline policy under another address"
ok "P15-WO-06: plan_protected_deletes also refuses deleting an inline policy (aws_iam_role_policy) of ScholarChainReadOnly, by value"

# ---------------------------------------------------------------- P16-WO-01c: --anthropic-secret
# The targeted teardown of the one Phase 16 entry. The state holds only that address, with the
# root outputs a real targeted apply writes (review finding 4: region, environment, image_tag,
# secret_arns; no bucket, runtime or workflow output); the targeted mode reads none of them and
# makes no S3, EMR, ECS or Step Functions call. The fake plan -destroy deletes
# every address of the state file (one here) and ignores -target; the -target argument is checked
# in the call log.
ANTH_ADDR='module.identity.aws_secretsmanager_secret.this["anthropic"]'
anth_record() { # anth_record <destroy-count> [scope] [data-loss-acknowledged]: writes and commits; prints the path
  local n rel lines
  n=$(($(cat "${T}/n") + 1))
  echo "$n" >"${T}/n"
  rel="docs/agent-runs/test/human-gate-cleanup-${n}.md"
  lines=("approval: cleanup" "environment: course" "destroy-count: $1" "data-loss-acknowledged: ${3:-yes}")
  [[ "${2:-anthropic-secret}" == none ]] || lines+=("scope: ${2:-anthropic-secret}")
  write_record "$rel" "${lines[@]}"
  commit_all "human: cleanup record ${n}" >/dev/null
  printf '%s' "$rel"
}
# A scoped record never drives the full teardown.
reset_state
reset_fake_logs
REC_SCOPED="$(anth_record 5)"
run_refused "full cleanup with a scope: anthropic-secret record" \
  "record has a scope line (anthropic-secret); it approves a targeted teardown (--anthropic-secret), not the full cleanup" \
  bash scripts/cleanup.sh --env course --execute --approval-record "$REC_SCOPED"
state_unchanged "full cleanup with a scoped record"
no_apply "full cleanup with a scoped record"
ok "P16-WO-01c: the full cleanup refuses a record with a scope line, before any plan; the state is unchanged"

mv "${FAKE_DIR}/outputs.json" "${T}/outputs.saved.json"
# Review finding 4: the outputs a real targeted apply writes (those that depend only on variables or
# on the entry; none of the data lake, runtime or workflow outputs).
jq -n '{region: "us-east-1", environment: "course", image_tag: "0123456789abcdef0123456789abcdef01234567",
  secret_arns: {anthropic: "arn:aws:secretsmanager:us-east-1:111122223333:secret:scholarchain-course/anthropic-AbCdEf"},
  api_token_secret_arn: null}' >"${FAKE_DIR}/outputs.json"
printf '%s\n' "$ANTH_ADDR" >"$STATE"
cp "$STATE" "${T}/state.before"
# Review finding 4: the FULL cleanup on that state refuses before any change, and names --anthropic-secret.
reset_fake_logs
run_refused "full cleanup (list mode) on a state that holds only the Anthropic entry" \
  "the state holds only ${ANTH_ADDR}; the full cleanup does not remove it (no bucket_names output); nothing was changed; run scripts/cleanup.sh --env course --anthropic-secret" \
  bash scripts/cleanup.sh --env course
REC_FULL1="$(anth_record 1 none)"
run_refused "full cleanup --execute on a state that holds only the Anthropic entry" \
  "the state holds only ${ANTH_ADDR}; the full cleanup does not remove it (no bucket_names output); nothing was changed" \
  bash scripts/cleanup.sh --env course --execute --approval-record "$REC_FULL1"
state_unchanged "full cleanup on the Anthropic-only state"
no_apply "full cleanup on the Anthropic-only state"
if tf_calls | grep -E '^(plan|state rm) ' >/dev/null; then fail "the full cleanup planned or removed state on the Anthropic-only state: $(tf_calls)"; fi
if aws_calls | grep -v '^sts get-caller-identity' >/dev/null; then fail "the full cleanup made AWS calls other than the identity check: $(aws_calls)"; fi
ok "P16-WO-01c review finding 4: the full cleanup (list and --execute) on a state holding only the Anthropic entry, with the outputs a targeted apply writes, refuses before any plan, state rm, S3 or other AWS call, and names --anthropic-secret"
jq -n --arg a "$ANTH_ADDR" '{($a): {name: "scholarchain-course/anthropic", recovery_window_in_days: 0}}' >"${T}/before-anth.json"
export FAKE_TF_DESTROY_BEFORE="${T}/before-anth.json"
reset_fake_logs
out="${T}/anth-list.out"
run_ok "list mode --anthropic-secret" "$out" bash scripts/cleanup.sh --env course --anthropic-secret
has "$out" "PRESERVE	local-state	infra/terraform/envs/course/terraform.tfstate"
has "$out" "PRESERVE	iam-role	ScholarChainReadOnly (in AWS; not in this state, not touched)"
has "$out" "the state holds ${ANTH_ADDR} only"
has "$out" "DESTROY	stateful	aws_secretsmanager_secret	${ANTH_ADDR}"
has "$out" "DESTROY count: 1"
has "$out" "recovery window: 0 days (ForceDeleteWithoutRecovery; the stored key cannot be restored); KMS: AWS-managed key aws/secretsmanager (no pending-deletion window)"
has "$out" "a human writes the approval record with destroy-count: 1 and scope: anthropic-secret"
tf_calls | grep -F -- "plan -destroy -input=false -lock=false -refresh=true -no-color -var-file=${ROOT}/course.tfvars -var=image_tag=$(head_of) -target=${ANTH_ADDR} -out=" >/dev/null ||
  fail "targeted destroy plan arguments: $(tf_calls)"
if tf_calls | grep -E '^(state rm|output) ' >/dev/null; then fail "list mode --anthropic-secret ran state rm or read an output: $(tf_calls)"; fi
no_aws_calls "list mode --anthropic-secret"
no_apply "list mode --anthropic-secret"
state_unchanged "list mode --anthropic-secret"
ok "P16-WO-01c: list mode --anthropic-secret plans -destroy -target=${ANTH_ADDR} on the real state (no state rm, no output, no AWS call), lists 1 DESTROY with a 0-day recovery window, applies nothing"
# Refusals in list mode: another resource in state, a recovery window other than 0.
printf '%s\n' "$ANTH_ADDR" 'module.foundation.aws_iam_role.readonly' >"$STATE"
cp "$STATE" "${T}/state.before"
reset_fake_logs
run_refused "--anthropic-secret with the read-only role in state" \
  "the state holds resources other than ${ANTH_ADDR} (above); --anthropic-secret removes that entry only; use the full cleanup" \
  bash scripts/cleanup.sh --env course --anthropic-secret
if tf_calls | grep -E '^plan ' >/dev/null; then fail "planned with another resource in state"; fi
state_unchanged "--anthropic-secret with the read-only role in state"
printf '%s\n' "$ANTH_ADDR" 'module.data_lake.aws_s3_bucket.this["raw"]' >"$STATE"
run_refused "--anthropic-secret with a bucket in state" "the state holds resources other than ${ANTH_ADDR}" bash scripts/cleanup.sh --env course --anthropic-secret
printf '%s\n' "$ANTH_ADDR" >"$STATE"
cp "$STATE" "${T}/state.before"
jq -n --arg a "$ANTH_ADDR" '{($a): {name: "scholarchain-course/anthropic", recovery_window_in_days: 7}}' >"${T}/before-anth-7.json"
run_refused "--anthropic-secret with a 7-day recovery window" "the Anthropic secret has recovery_window_in_days = 7, not 0" \
  env FAKE_TF_DESTROY_BEFORE="${T}/before-anth-7.json" bash scripts/cleanup.sh --env course --anthropic-secret
state_unchanged "--anthropic-secret with a 7-day recovery window"
ok "P16-WO-01c: --anthropic-secret refuses a state holding anything else (before any plan) and a recovery window other than 0; nothing is changed"
# Execute: record checks, then the targeted destroy; the state is empty afterwards.
reset_fake_logs
REC_FULL="$(anth_record 1 none)"
run_refused "--anthropic-secret --execute with a full-cleanup record" "approval record must contain exactly one 'scope:' line (found 0)" \
  bash scripts/cleanup.sh --env course --anthropic-secret --execute --approval-record "$REC_FULL"
REC_OTHER="$(anth_record 1 full)"
run_refused "--anthropic-secret --execute with another scope" "record scope is not anthropic-secret" \
  bash scripts/cleanup.sh --env course --anthropic-secret --execute --approval-record "$REC_OTHER"
REC_TWO="$(anth_record 2)"
run_refused "--anthropic-secret --execute with destroy-count 2" "record destroy-count must be 1 for --anthropic-secret" \
  bash scripts/cleanup.sh --env course --anthropic-secret --execute --approval-record "$REC_TWO"
REC_NOACK="$(anth_record 1 anthropic-secret no)"
run_refused "--anthropic-secret --execute without data-loss-acknowledged" "record lacks data-loss-acknowledged: yes" \
  bash scripts/cleanup.sh --env course --anthropic-secret --execute --approval-record "$REC_NOACK"
run_refused "--anthropic-secret --execute without a record" "--approval-record is required" bash scripts/cleanup.sh --env course --anthropic-secret --execute
echo "arn:aws:sts::111122223333:assumed-role/ScholarChainReadOnly/someone" >"${FAKE_DIR}/caller-arn"
REC_ANTH="$(anth_record 1)"
run_refused "--anthropic-secret --execute as the read-only role" "Terraform would run as the ScholarChainReadOnly role, which cannot apply" \
  bash scripts/cleanup.sh --env course --anthropic-secret --execute --approval-record "$REC_ANTH"
echo "$HUMAN_ARN" >"${FAKE_DIR}/caller-arn"
no_apply "--anthropic-secret record refusals"
state_unchanged "--anthropic-secret record refusals"
ok "P16-WO-01c: --anthropic-secret --execute refuses a record without scope: anthropic-secret, with another scope, destroy-count other than 1, no data-loss acknowledgement, no record, and the read-only role as caller; nothing is changed"
reset_fake_logs
out="${T}/anth-exec.out"
run_ok "--anthropic-secret --execute" "$out" bash scripts/cleanup.sh --env course --anthropic-secret --execute --approval-record "$REC_ANTH"
has "$out" "cleanup --anthropic-secret complete: state empty; ScholarChainReadOnly untouched"
[[ -f "$STATE" && ! -s "$STATE" ]] || fail "the state after --anthropic-secret --execute: $(cat "$STATE" 2>/dev/null || echo missing)"
[[ "$(aws_calls)" == "sts get-caller-identity --query Arn --output text" ]] || fail "--anthropic-secret --execute AWS calls: $(aws_calls)"
grep -E '^terraform apply .*/anthropic-secret\.destroy\.tfplan$' "${FAKE_DIR}/events.log" >/dev/null || fail "the targeted destroy plan was not applied: $(cat "${FAKE_DIR}/events.log")"
if tf_calls | grep -E '^state rm ' >/dev/null; then fail "--anthropic-secret --execute ran a state rm: $(tf_calls)"; fi
ok "P16-WO-01c: --anthropic-secret --execute applies the targeted destroy plan; the state file stays and is empty; the only AWS call is the identity check; no state rm"
reset_fake_logs
out="${T}/anth-again.out"
run_ok "--anthropic-secret --execute again (empty state)" "$out" bash scripts/cleanup.sh --env course --anthropic-secret --execute --approval-record "$REC_ANTH"
has "$out" "the state holds no resources: nothing to do (nothing was changed)"
no_apply "--anthropic-secret on an empty state"
if tf_calls | grep -E '^plan ' >/dev/null; then fail "planned on an empty state"; fi
ok "P16-WO-01c: a rerun on the empty state changes nothing and exits 0 (idempotent)"
unset FAKE_TF_DESTROY_BEFORE
mv "${T}/outputs.saved.json" "${FAKE_DIR}/outputs.json"

# ---------------------------------------------------------------- inputs
run_refused "no --env" "--env is required" bash scripts/cleanup.sh
run_refused "unknown env" "unknown environment 'dev'" bash scripts/cleanup.sh --env dev
jq 'del(.image_tag)' "${FAKE_DIR}/outputs.json" >"${T}/o.json" && mv "${T}/o.json" "${FAKE_DIR}/outputs.json"
run_refused "nothing deployed" "no image_tag output: nothing is deployed in course" bash scripts/cleanup.sh --env course

echo "PASS: ${PASS} checks (scripts/cleanup.sh; offline, fakes only)"
