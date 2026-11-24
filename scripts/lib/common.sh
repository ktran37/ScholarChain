#!/usr/bin/env bash
# scripts/lib/common.sh - shared helpers for plan.sh, deploy.sh, rollback.sh, smoke-test.sh and
# cleanup.sh (owner: infra-engineer). Sourced, never executed. No AWS call happens here except in
# the functions that say so, and every one of those is read-only.
#
# Conventions every script follows (README Phase 12 script requirements):
#   - bash strict mode (set -euo pipefail) and no interactive prompt;
#   - an explicit --env that must be a known environment (only "course" exists);
#   - greppable step markers: "::step:: <name>", "::ok:: <what>", "::fail:: <why>";
#   - failures print the evidence and exit non-zero (die);
#   - terraform plan output is always printed in full and also kept in a log file;
#   - no secret is read or printed: secret values never pass through these scripts.

[[ -n "${BASH_VERSION:-}" ]] || {
  echo "bash required" >&2
  exit 1
}

SC_REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd -P)"
readonly SC_REPO_ROOT
readonly SC_KNOWN_ENVS=("course")
readonly SC_TF_ROOT_BASE="${SC_REPO_ROOT}/infra/terraform/envs"
readonly SC_READONLY_ROLE="ScholarChainReadOnly"

step() { echo "::step:: $*"; }
ok() { echo "::ok:: $*"; }
note() { echo "::note:: $*"; }
die() {
  echo "::fail:: $*" >&2
  exit 1
}

contains() {
  local needle="$1" x
  shift
  for x in "$@"; do
    [[ "$x" == "$needle" ]] && return 0
  done
  return 1
}

require_env() { # require_env <env>
  [[ -n "${1:-}" ]] || die "--env is required (one of: ${SC_KNOWN_ENVS[*]})"
  contains "$1" "${SC_KNOWN_ENVS[@]}" || die "unknown environment '$1' (allowed: ${SC_KNOWN_ENVS[*]})"
}

tf_root() { printf '%s/%s' "$SC_TF_ROOT_BASE" "$1"; }

require_tools() {
  local t
  for t in "$@"; do
    command -v "$t" >/dev/null 2>&1 || die "required tool not found: $t"
  done
}

is_sha() { [[ "$1" =~ ^[0-9a-f]{40}$ ]]; }

head_sha() { git -C "$SC_REPO_ROOT" rev-parse HEAD; }

# Credentials split (human decision P12-R2-01, option b). Terraform (init, plan, apply, output)
# always runs under the caller's own environment, i.e. the human's credentials. The AWS CLI calls
# that are not Terraform (image push and lookup, revision read-back, smoke-test token, batch tasks)
# go through `awsd`, which adds `--profile <name>` when a script got --deployer-profile <name>: a
# local AWS CLI profile that assumes the deployment role (terraform output deployer_role_arn, MFA).
# Nothing is exported, so Terraform never sees that profile.
SC_AWS_PROFILE_ARGS=()
set_deployer_profile() { # set_deployer_profile <profile name>
  [[ "$1" =~ ^[A-Za-z0-9._-]{1,64}$ ]] || die "--deployer-profile must be 1..64 of [A-Za-z0-9._-]"
  SC_AWS_PROFILE_ARGS=(--profile "$1")
}

# Timeouts on cloud calls (Phase 13 rule 2). Every AWS CLI call of plan.sh, deploy.sh, rollback.sh
# and cleanup.sh goes through aws_t (caller's credentials) or awsd (the deployer profile when
# given); smoke-test.sh and run-batch-task.sh use awsd too. Each call gets SC_AWS_CALL_TIMEOUT
# seconds; `aws ecs wait services-stable` gets SC_AWS_WAIT_TIMEOUT (awsd_wait; the CLI waiter
# itself gives up after 40 polls of 15 s); `terraform plan` gets SC_TF_PLAN_TIMEOUT (tf_plan_t;
# safe to interrupt: -lock=false, the plan file is written only at the end); docker push gets
# SC_DOCKER_PUSH_TIMEOUT. `terraform apply` is deliberately NOT wrapped: killing an apply part-way
# leaves resources half-created and the state behind them; Terraform's per-resource timeouts bound
# it. A timeout exits 124 (137 when the KILL below was needed) and the calling script refuses.
# These scripts retry no call (the AWS CLI's own standard retry mode retries throttled requests).
#
# Two forms (P13-R1-10). Both send TERM at the bound and KILL SC_TIMEOUT_KILL_AFTER (30) seconds
# later, so a command that ignores TERM is still stopped:
#   - `timeout --foreground -k 30`: ONLY for AWS CLI calls (aws_t, awsd, awsd_wait here; the
#     `aws` functions of run-bounded-pipeline.sh and run-bounded-spark.sh; the S3 copies of
#     cleanup.sh and archive-evidence.sh). The profile may assume a role with MFA, and the CLI then
#     asks for the code on the terminal; --foreground keeps the CLI in the terminal's foreground
#     process group so it can read it and gets Ctrl-C. --foreground signals the CLI only, not
#     its children; the CLI starts no long-running child (at most a credential_process helper).
#   - run_timed (below; no --foreground): every other long-running tool (terraform plan, sbt,
#     docker build and push, the check.sh steps). timeout makes the command a process group and
#     signals the whole group, so children are stopped too (the sbt launcher runs java as a child,
#     not by exec). Such a group is outside the terminal's foreground group, so run_timed forwards
#     INT and TERM that the script receives (Ctrl-C) to it. stdin is /dev/null (none of these tools
#     reads input; a read from the terminal would stop the group).
readonly SC_AWS_CALL_TIMEOUT=120
readonly SC_AWS_WAIT_TIMEOUT=1200
readonly SC_TF_PLAN_TIMEOUT=1800
readonly SC_TIMEOUT_KILL_AFTER=30
# shellcheck disable=SC2034 # read by deploy.sh
readonly SC_DOCKER_PUSH_TIMEOUT=1800
aws_t() { timeout --foreground -k "$SC_TIMEOUT_KILL_AFTER" "$SC_AWS_CALL_TIMEOUT" aws "$@"; }
awsd() { timeout --foreground -k "$SC_TIMEOUT_KILL_AFTER" "$SC_AWS_CALL_TIMEOUT" aws ${SC_AWS_PROFILE_ARGS[@]+"${SC_AWS_PROFILE_ARGS[@]}"} "$@"; }
awsd_wait() { timeout --foreground -k "$SC_TIMEOUT_KILL_AFTER" "$SC_AWS_WAIT_TIMEOUT" aws ${SC_AWS_PROFILE_ARGS[@]+"${SC_AWS_PROFILE_ARGS[@]}"} "$@"; }

# run_timed <seconds> <command...>: the command under `timeout -k 30 <seconds>` as its own process
# group (children included), stdin /dev/null, with INT and TERM forwarded to it; returns the
# command's exit status (124 timed out, 137 killed after the grace period, 143 stopped by a
# forwarded signal). The caller's own INT and TERM traps are restored afterwards.
#
# The command starts as a background job (`&`, so that `wait` can be interrupted by the trap). A
# non-interactive bash starts background jobs with INT and QUIT ignored, and a signal ignored at
# exec stays ignored in every descendant (no trap can undo it), so a script run under run_timed
# could no longer be stopped by INT, nor run its own INT trap. perl therefore resets INT and QUIT
# to their defaults and execs timeout in the same process (the PID that is waited for and
# signalled). Needs perl.
_SC_TIMED_PID=""
run_timed() {
  local secs="$1" rc saved
  shift
  command -v perl >/dev/null 2>&1 || die "required tool not found: perl (lib/common.sh run_timed)"
  saved="$(trap -p INT TERM)"
  # shellcheck disable=SC2016 # perl code, not shell expansions
  perl -e '$SIG{INT} = "DEFAULT"; $SIG{QUIT} = "DEFAULT"; exec { $ARGV[0] } @ARGV or die "run_timed: cannot run $ARGV[0]: $!\n"' \
    timeout -k "$SC_TIMEOUT_KILL_AFTER" "$secs" "$@" </dev/null &
  _SC_TIMED_PID=$!
  # timeout leads its own process group (pgid = its pid): signal the whole group; before timeout
  # has created it, signal timeout itself, which passes the signal on.
  trap 'kill -TERM -- "-$_SC_TIMED_PID" 2>/dev/null || kill -TERM "$_SC_TIMED_PID" 2>/dev/null || true' INT TERM
  while :; do
    rc=0
    wait "$_SC_TIMED_PID" || rc=$?
    # wait returns early when a trapped signal arrives; wait again until the group has ended.
    kill -0 "$_SC_TIMED_PID" 2>/dev/null || break
  done
  trap - INT TERM
  [[ -z "$saved" ]] || eval "$saved"
  _SC_TIMED_PID=""
  return "$rc"
}
tf_plan_t() { run_timed "$SC_TF_PLAN_TIMEOUT" terraform "$@"; }

# Refuse a dirty source tree (tracked changes or untracked files outside gitignored paths).
require_clean_tree() {
  local status
  status="$(git -C "$SC_REPO_ROOT" status --porcelain --untracked-files=normal)" || die "git status failed"
  if [[ -n "$status" ]]; then
    echo "$status" | head -n 40 >&2
    die "source tree is dirty; commit or remove the changes above before deploying"
  fi
  ok "clean source tree at $(head_sha)"
}

# require_no_ignored_tf_inputs: refuse when a gitignored file that Terraform loads by itself exists
# under infra/terraform (P12-R3-01). Terraform merges *override.tf / *override.tf.json files in
# every module directory and loads *.auto.tfvars(.json) and terraform.tfvars(.json) in the root
# without being asked, and .gitignore hides the override and auto.tfvars patterns, so the
# clean-tree check (git status) cannot see them. *.local.tfvars is NOT in this list: Terraform
# never loads it by itself, it is passed explicitly with --var-file and named in the output.
# Fails closed (P12-R5-03): if git cannot list the ignored files, the check refuses.
require_no_ignored_tf_inputs() {
  local f listing found=()
  listing="$(git -C "$SC_REPO_ROOT" ls-files --others --ignored --exclude-standard -- infra/terraform)" ||
    die "cannot list gitignored files under infra/terraform (git ls-files failed); refusing"
  while IFS= read -r f; do
    [[ -n "$f" ]] || continue
    case "${f##*/}" in
      *override.tf | *override.tf.json | *.auto.tfvars | *.auto.tfvars.json | terraform.tfvars | terraform.tfvars.json) found+=("$f") ;;
    esac
  done <<<"$listing"
  if ((${#found[@]} > 0)); then
    printf '  %s\n' "${found[@]}" >&2
    die "gitignored Terraform files that Terraform loads automatically exist (above); a plan would include configuration no commit contains. Remove them"
  fi
  ok "no gitignored override or auto-loaded variable file under infra/terraform"
}

# require_no_tf_env (P12-R4-05, P12-R5-02): exported Terraform environment inputs that change
# what a plan is made from, without any committed file
# (https://developer.hashicorp.com/terraform/cli/config/environment-variables):
#   TF_VAR_<name>                 sets a root variable;
#   TF_CLI_ARGS, TF_CLI_ARGS_<cmd> add arguments (-var, -target, -replace, -state, ...);
#   TF_WORKSPACE                  selects another workspace, so another local state;
#   TF_CLI_CONFIG_FILE (and its legacy name TERRAFORM_CONFIG) loads another CLI configuration,
#                                 whose provider_installation / dev_overrides can swap the provider;
#   TF_DATA_DIR                   moves .terraform (modules and providers installed elsewhere).
# Refused; only the names are printed. Not refused (README "Running a plan", residuals): the
# default CLI configuration file ~/.terraformrc, and TF_PLUGIN_CACHE_DIR (providers from the cache
# are still checked against the committed lock file's hashes).
readonly SC_TF_ENV_RE='^(TF_VAR_.*|TF_CLI_ARGS|TF_CLI_ARGS_.*|TF_WORKSPACE|TF_CLI_CONFIG_FILE|TERRAFORM_CONFIG|TF_DATA_DIR)$'
require_no_tf_env() {
  local names
  names="$(compgen -e | grep -E "$SC_TF_ENV_RE" | sort -u || true)"
  if [[ -n "$names" ]]; then
    printf '%s\n' "$names" | while IFS= read -r n; do printf '  %s\n' "$n"; done >&2
    die "Terraform environment inputs are set (above; TF_VAR_*, TF_CLI_ARGS*, TF_WORKSPACE, TF_CLI_CONFIG_FILE, TERRAFORM_CONFIG or TF_DATA_DIR); they change a plan without any committed file. Unset them"
  fi
  ok "no Terraform environment inputs (TF_VAR_*, TF_CLI_ARGS*, TF_WORKSPACE, TF_CLI_CONFIG_FILE, TERRAFORM_CONFIG, TF_DATA_DIR)"
}

# resolve_local_var_file <path>: an extra variable file must be a *.local.tfvars file (gitignored;
# for example budget alert e-mails, interpretation I5). Prints its canonical path.
resolve_local_var_file() {
  [[ -f "$1" ]] || die "--var-file not found: $1"
  [[ "$1" == *.local.tfvars ]] || die "--var-file must be a gitignored *.local.tfvars file"
  printf '%s/%s' "$(cd "$(dirname "$1")" && pwd -P)" "$(basename "$1")"
}

# refuse_terraform_identity <deployment role name>: Terraform in deploy.sh and rollback.sh must
# run under the human's own credentials (P12-R3-09). One read-only sts call with the caller's
# environment (not --deployer-profile). Refuses the read-only plan role and the deployment role,
# which cannot apply; prints the role name only, never the account ID.
refuse_terraform_identity() {
  local arn role
  arn="$(aws_t sts get-caller-identity --query Arn --output text 2>/dev/null)" ||
    die "no usable AWS credentials for Terraform (sts get-caller-identity failed)"
  role="$(printf '%s' "$arn" | sed -nE 's#^arn:aws[a-z-]*:sts::[0-9]{12}:assumed-role/([^/]+)/.*$#\1#p')"
  if [[ "$role" == "$SC_READONLY_ROLE" || "$role" == "$1" ]]; then
    die "Terraform would run as the ${role} role, which cannot apply; use your own credentials for Terraform and pass the deployment role only with --deployer-profile"
  fi
  ok "Terraform identity is not the read-only or the deployment role"
}

# Human-written approval record: a regular, non-empty, non-symlink, git-tracked and unmodified file
# under docs/agent-runs/ named human-gate*.md. Prints nothing secret. Sets SC_RECORD_CANON.
check_record_file() {
  local rec="$1" rdir rbase
  [[ -n "$rec" ]] || die "--approval-record is required"
  [[ ! -L "$rec" ]] || die "approval record must not be a symlink: $rec"
  [[ -f "$rec" && -r "$rec" && -s "$rec" ]] || die "approval record missing, unreadable or empty: $rec"
  rdir="$(cd "$(dirname "$rec")" && pwd -P)" || die "cannot resolve the approval record directory"
  rbase="$(basename "$rec")"
  SC_RECORD_CANON="${rdir}/${rbase}"
  [[ "$SC_RECORD_CANON" == "${SC_REPO_ROOT}/docs/agent-runs/"* ]] ||
    die "approval record must be inside docs/agent-runs/ (got $SC_RECORD_CANON)"
  [[ "$rbase" =~ ^human-gate[^/]*\.md$ ]] || die "approval record name must match human-gate*.md (got $rbase)"
  git -C "$SC_REPO_ROOT" ls-files --error-unmatch -- "$SC_RECORD_CANON" >/dev/null 2>&1 ||
    die "approval record is not tracked by git: $SC_RECORD_CANON"
  git -C "$SC_REPO_ROOT" diff --quiet HEAD -- "$SC_RECORD_CANON" ||
    die "approval record differs from HEAD: $SC_RECORD_CANON"
}

# require_source_sha <sha>: binds an approval record to the SOURCE commit it approves, not to HEAD
# (P12-R1-01). A commit cannot contain its own hash, and the record must quote the sha256 of a plan
# made at that commit, so the human commits the record after the plan: HEAD is then a descendant of
# the approved commit. Accepted only when <sha> is HEAD or an ancestor of HEAD and every path that
# differs between them is under docs/agent-runs/ (human gate records and assembled reports, which
# no build, image or Terraform root reads). Renames are split (--no-renames) so that moving a file
# out of infra/ or scripts/ into docs/agent-runs/ still shows the removed path. Read-only git calls.
# Sets SC_SOURCE_SHA.
require_source_sha() {
  local sha="$1" head path n=0 outside=()
  is_sha "$sha" || die "record git-sha must be a 40-character lowercase Git SHA (got '${sha}')"
  git -C "$SC_REPO_ROOT" cat-file -e "${sha}^{commit}" 2>/dev/null ||
    die "record git-sha ${sha} is not a commit in this repository"
  head="$(head_sha)"
  git -C "$SC_REPO_ROOT" merge-base --is-ancestor "$sha" "$head" ||
    die "record git-sha ${sha} is neither HEAD nor an ancestor of HEAD ${head}"
  while IFS= read -r -d '' path; do
    n=$((n + 1))
    [[ "$path" == docs/agent-runs/* ]] || outside+=("$path")
  done < <(git -C "$SC_REPO_ROOT" diff --no-renames --name-only -z "$sha" "$head" --)
  if ((${#outside[@]} > 0)); then
    printf '  %s\n' "${outside[@]:0:40}" >&2
    die "HEAD ${head} differs from the approved source ${sha} outside docs/agent-runs/ (paths above); plan and approve the current commit"
  fi
  # shellcheck disable=SC2034 # read by deploy.sh
  SC_SOURCE_SHA="$sha"
  ok "approved source ${sha}; HEAD ${head} differs from it only under docs/agent-runs/ (${n} path(s))"
}

# record_value <file> <key>: the value of the single "key: value" line; dies when absent or repeated.
record_value() {
  local file="$1" key="$2" n
  n="$(grep -cE "^${key}:[[:space:]]*" "$file" || true)"
  [[ "$n" == "1" ]] || die "approval record must contain exactly one '${key}:' line (found ${n})"
  grep -E "^${key}:[[:space:]]*" "$file" | sed -E "s/^${key}:[[:space:]]*//; s/[[:space:]]+\$//"
}

sha256_of() {
  if command -v shasum >/dev/null 2>&1; then
    shasum -a 256 "$1" | cut -d' ' -f1
  else
    sha256sum "$1" | cut -d' ' -f1
  fi
}

# Read-only identity check (sts get-caller-identity). Prints the role name only, never the
# account ID or the full ARN. Dies unless the caller is an assumed role named <role>.
# Sets SC_CALLER_ACCOUNT_MASKED: the caller's account as ********<last 4 digits> (taken from the
# same ARN, no extra call; Phase 13 rule 2: no account ID in any output), for plan records.
# shellcheck disable=SC2034 # read by plan.sh
SC_CALLER_ACCOUNT_MASKED="unknown"
require_caller_role() {
  local want="$1" arn role acct
  arn="$(aws_t sts get-caller-identity --query Arn --output text 2>/dev/null)" ||
    die "no usable AWS credentials (sts get-caller-identity failed); see MANUAL ACTION in infra/terraform/README.md"
  role="$(printf '%s' "$arn" | sed -nE 's#^arn:aws[a-z-]*:sts::[0-9]{12}:assumed-role/([^/]+)/.*$#\1#p')"
  [[ "$role" == "$want" ]] || die "caller is not the ${want} role (got role '${role:-<not an assumed role>}')"
  acct="$(printf '%s' "$arn" | sed -nE 's#^arn:aws[a-z-]*:sts::([0-9]{12}):.*$#\1#p')"
  # shellcheck disable=SC2034 # read by plan.sh
  [[ -z "$acct" ]] || SC_CALLER_ACCOUNT_MASKED="********${acct:8:4}"
  ok "caller role ${role}"
}

# Resource types whose delete or replace loses data or a stored secret (README Phase 13 work
# order item 3: "stateful-resource actions"); taken from the resource types in
# infra/terraform/modules, plus aws_kms_key and aws_opensearch_domain for when they are added.
readonly SC_STATEFUL_TYPES_JSON='["aws_s3_bucket","aws_s3vectors_vector_bucket","aws_s3vectors_index","aws_dynamodb_table",
  "aws_neptune_cluster","aws_neptune_cluster_instance","aws_secretsmanager_secret","aws_kms_key","aws_ecr_repository",
  "aws_cloudwatch_log_group","aws_sqs_queue","aws_opensearch_domain"]'

# plan_sensitive_changes <plan json>: prints every IAM change (any aws_iam_* resource that is
# created, updated, replaced or deleted) and every change of a stateful resource
# (SC_STATEFUL_TYPES_JSON), with actions and addresses. Sets SC_PLAN_IAM_CHANGES and
# SC_PLAN_STATEFUL_CHANGES to their counts.
plan_sensitive_changes() {
  local json="$1" changed
  changed='.resource_changes[]? | select(.change.actions != ["no-op"] and .change.actions != ["read"])'
  echo "-- IAM changes (aws_iam_*) --"
  jq -r "${changed} | select(.type | startswith(\"aws_iam_\")) | \"\\(.change.actions | join(\",\"))\\t\\(.address)\"" "$json"
  SC_PLAN_IAM_CHANGES="$(jq "[${changed} | select(.type | startswith(\"aws_iam_\"))] | length" "$json")"
  echo "-- stateful-resource changes (data stores, secrets, keys, repositories, log groups, queues) --"
  jq -r --argjson st "$SC_STATEFUL_TYPES_JSON" "${changed} | select(.type as \$t | \$st | index(\$t) != null) | \"\\(.change.actions | join(\",\"))\\t\\(.address)\"" "$json"
  SC_PLAN_STATEFUL_CHANGES="$(jq --argjson st "$SC_STATEFUL_TYPES_JSON" "[${changed} | select(.type as \$t | \$st | index(\$t) != null)] | length" "$json")"
  echo "IAM changes: ${SC_PLAN_IAM_CHANGES}"
  echo "stateful-resource changes: ${SC_PLAN_STATEFUL_CHANGES}"
}

# Prints the plan summary from `terraform show -json <planfile>`: counts and every delete or
# replace, with addresses. Exit status 0; sets SC_PLAN_DESTRUCTIVE to the number of destructive
# entries.
plan_summary() {
  local json="$1"
  echo "---- plan summary (from terraform show -json) ----"
  jq -r '
    [.resource_changes[]? | .change.actions | join(",")] as $a
    | "create: \([$a[] | select(. == "create")] | length)",
      "update: \([$a[] | select(. == "update")] | length)",
      "replace: \([$a[] | select(. == "delete,create" or . == "create,delete")] | length)",
      "delete: \([$a[] | select(. == "delete")] | length)",
      "no-op/read: \([$a[] | select(. == "no-op" or . == "read")] | length)",
      "import: \([.resource_changes[]? | select(.change.importing != null)] | length)"
  ' "$json"
  echo "-- resources by type (all actions) --"
  jq -r '[.resource_changes[]? | select(.change.actions != ["no-op"] and .change.actions != ["read"]) | .type] | group_by(.) | map("\(length)\t\(.[0])") | .[]' "$json"
  # P12-R5-06: replacing an ECS task definition is how every new image is deployed (a revision is
  # immutable; it holds no data), so those replacements are listed apart and not counted as
  # destructive. Every other delete or replace, of any type, and a task definition deleted
  # without a replacement, still counts.
  local routine='.type == "aws_ecs_task_definition" and ((.change.actions | sort) == ["create", "delete"])'
  echo "-- task-definition replacements (a new image; not counted as destructive) --"
  jq -r ".resource_changes[]? | select(${routine}) | \"\\(.change.actions | join(\",\"))\\t\\(.address)\"" "$json"
  SC_PLAN_TASKDEF_REPLACEMENTS="$(jq "[.resource_changes[]? | select(${routine})] | length" "$json")"
  echo "-- destructive entries (delete or replace) --"
  jq -r ".resource_changes[]? | select((.change.actions | index(\"delete\")) and (${routine} | not)) | \"\\(.change.actions | join(\",\"))\\t\\(.address)\"" "$json"
  SC_PLAN_DESTRUCTIVE="$(jq "[.resource_changes[]? | select((.change.actions | index(\"delete\")) and (${routine} | not))] | length" "$json")"
  echo "task-definition replacements: ${SC_PLAN_TASKDEF_REPLACEMENTS}"
  echo "destructive entries: ${SC_PLAN_DESTRUCTIVE}"
  echo "---------------------------------------------------"
}

# plan_scale_down <plan json>: prints every in-place update that lowers the service's capacity
# (P12-R1-04): the autoscaling target's min_capacity or max_capacity, or the ECS service's
# desired_count, below its current (refreshed) value. An unknown "after" value counts as 0, so an
# unknown capacity is treated as a scale-down. Sets SC_PLAN_SCALE_DOWN to the number of entries.
# Replacements and deletes are not listed here: plan_summary counts them as destructive.
plan_scale_down() {
  local json="$1" sel
  sel='.resource_changes[]? | select(.change.actions == ["update"])
    | select(
        (.type == "aws_appautoscaling_target" and
          (((.change.after.min_capacity // 0) < (.change.before.min_capacity // 0)) or
           ((.change.after.max_capacity // 0) < (.change.before.max_capacity // 0))))
        or (.type == "aws_ecs_service" and ((.change.after.desired_count // 0) < (.change.before.desired_count // 0))))'
  echo "-- capacity reductions of the running service (scale-down) --"
  jq -r "${sel} | \"\\(.address)\\tmin \\(.change.before.min_capacity // \"-\")->\\(.change.after.min_capacity // \"-\") max \\(.change.before.max_capacity // \"-\")->\\(.change.after.max_capacity // \"-\") desired \\(.change.before.desired_count // \"-\")->\\(.change.after.desired_count // \"-\")\"" "$json"
  SC_PLAN_SCALE_DOWN="$(jq "[${sel}] | length" "$json")"
  echo "scale-down entries: ${SC_PLAN_SCALE_DOWN}"
}

# plan_protected_deletes <plan json>: the number of plan entries that delete or replace the
# hand-made ScholarChainReadOnly role, its policy attachment or its inline policy (P12-R1-10,
# P15-WO-06; deploy.sh and cleanup.sh name all three in their refusal). Matched on the
# resource's values, not its address, so a refactor that moves or drops the Terraform block is
# still caught. No approval record can allow it.
plan_protected_deletes() {
  # P15-WO-06: an inline policy of the read-only role (aws_iam_role_policy, e.g.
  # ScholarChainPlanReadS3Vectors) is protected the same way.
  jq --arg r "$SC_READONLY_ROLE" '[.resource_changes[]? | select(.change.actions | index("delete"))
    | select((.type == "aws_iam_role" and .change.before.name == $r)
          or (.type == "aws_iam_role_policy_attachment" and .change.before.role == $r)
          or (.type == "aws_iam_role_policy" and .change.before.role == $r))] | length' "$1"
}

# The Anthropic API key entry (P16-WO-01c; docs/agent-runs/phase-16/prompt.md D2b): the one
# Terraform address of the targeted plan kind plan.sh --anthropic-secret, deploy.sh's
# "anthropic-secret" kind and cleanup.sh --anthropic-secret. Metadata only (modules/identity): the
# value is put in place by the human after the apply, outside Terraform. It is encrypted with the
# AWS-managed key aws/secretsmanager, so no customer KMS key, alias or key policy exists to target,
# and it has no resource policy. The ID the evaluation run reads is its name,
# scholarchain-<env>/anthropic.
readonly SC_ANTHROPIC_SECRET_ADDR='module.identity.aws_secretsmanager_secret.this["anthropic"]'

# The managed-resource addresses of a plan's prior state (`terraform show -json` .prior_state, the
# refreshed state the plan was made against), every module level; data sources are left out. An
# absent prior state (an empty state) gives []. P16-WO-01c review finding 1.
readonly SC_PRIOR_MANAGED_JQ='def mods: ., (.child_modules[]? | mods);
  [(.prior_state.values.root_module? // {}) | mods | .resources[]? | select(.mode == "managed") | .address]'

# plan_kind <plan json>: "bootstrap" when every change creates or updates only the ECR
# repositories and their lifecycle policies (plan.sh --bootstrap), "anthropic-secret" when every
# change or import is of SC_ANTHROPIC_SECRET_ADDR AND the prior state holds no managed resource
# other than that address (plan.sh --anthropic-secret against the otherwise empty Phase 16
# state), "none" when nothing changes, otherwise "full". P16-WO-01c review finding 1: an
# untargeted plan of a deployed environment whose only change is to the Anthropic entry is "full",
# so deploy.sh keeps the image, services-stable, revision and smoke checks for it. Item 29 deploy
# order: bootstrap first, then the full plan with the image pushed.
plan_kind() {
  jq -r --arg a "$SC_ANTHROPIC_SECRET_ADDR" "${SC_PRIOR_MANAGED_JQ}"' as $prior
    | [.resource_changes[]? | select(.change.actions != ["no-op"] and .change.actions != ["read"]) | .type] as $t
    | [.resource_changes[]? | select((.change.actions != ["no-op"] and .change.actions != ["read"]) or .change.importing != null)
        | .address] as $all
    | if ($t | length) == 0 then "none"
      elif ($all | all(. == $a)) and ($prior | all(. == $a)) then "anthropic-secret"
      elif ($t | all(. == "aws_ecr_repository" or . == "aws_ecr_lifecycle_policy")) then "bootstrap"
      else "full" end' "$1"
}

# anthropic_secret_plan_check <plan json> (P16-WO-01c): dies unless the plan changes exactly one
# resource, SC_ANTHROPIC_SECRET_ADDR, creates it or updates it in place, imports nothing, and
# keeps recovery_window_in_days = 0 (course.tfvars cleanup_mode = true), so that the teardown
# deletes it with no recovery window (ForceDeleteWithoutRecovery, as in Phase 15). Every other
# changed or imported address is printed. Prints nothing secret (the plan holds no value).
anthropic_secret_plan_check() {
  local json="$1" sel other n actions importing window
  sel='[.resource_changes[]? | select((.change.actions != ["no-op"] and .change.actions != ["read"]) or .change.importing != null)]'
  other="$(jq -r --arg a "$SC_ANTHROPIC_SECRET_ADDR" "${sel} | map(select(.address != \$a)) | .[] | \"\\(.change.actions | join(\",\"))\\t\\(.address)\"" "$json")" ||
    die "cannot read the plan $json"
  if [[ -n "$other" ]]; then
    printf '%s\n' "$other" | sed 's/^/  /' >&2
    die "the anthropic-secret plan changes or imports resources other than ${SC_ANTHROPIC_SECRET_ADDR} (above); refusing"
  fi
  n="$(jq "${sel} | length" "$json")"
  [[ "$n" == 1 ]] || die "the anthropic-secret plan has ${n} change(s), expected exactly 1 (${SC_ANTHROPIC_SECRET_ADDR})"
  # Review finding 1: the kind is for the otherwise empty Phase 16 state. A targeted plan of a
  # deployed environment would be classed "full" by plan_kind, so it is refused here, early.
  other="$(jq -r --arg a "$SC_ANTHROPIC_SECRET_ADDR" "${SC_PRIOR_MANAGED_JQ} | map(select(. != \$a)) | .[]" "$json")" ||
    die "cannot read the prior state of the plan $json"
  if [[ -n "$other" ]]; then
    printf '%s\n' "$other" | head -n 20 | sed 's/^/  /' >&2
    die "the state already holds resources other than ${SC_ANTHROPIC_SECRET_ADDR} (first 20 above); --anthropic-secret is only for an otherwise empty state; plan the environment without it"
  fi
  importing="$(jq -r "${sel}[0].change.importing // empty" "$json")"
  [[ -z "$importing" ]] || die "the anthropic-secret plan imports ${SC_ANTHROPIC_SECRET_ADDR}; refusing"
  actions="$(jq -r "${sel}[0].change.actions | join(\",\")" "$json")"
  [[ "$actions" == "create" || "$actions" == "update" ]] ||
    die "the anthropic-secret plan would ${actions} ${SC_ANTHROPIC_SECRET_ADDR}; only create or an in-place update is allowed (removal is scripts/cleanup.sh --anthropic-secret)"
  window="$(jq -r "${sel}[0].change.after.recovery_window_in_days | tostring" "$json")"
  [[ "$window" == 0 ]] ||
    die "the Anthropic secret would have recovery_window_in_days = ${window}, not 0 (course.tfvars cleanup_mode = true); the teardown could not delete it without a recovery window"
  ok "anthropic-secret plan: ${actions} ${SC_ANTHROPIC_SECRET_ADDR} only (recovery window 0 days, AWS-managed key aws/secretsmanager)"
}

# plan_output <plan json> <jq path under the output value>: a planned root output value, empty
# when the output is absent or not known at plan time (for example the repositories do not exist
# yet). Read from the reviewed plan, so the value belongs to that plan.
plan_output() {
  jq -r --arg n "$2" '.planned_values.outputs[$n].value // empty | if type == "string" then . else tojson end' "$1"
}

# tf_init <root> <log>: terraform init that may not change the committed provider lock file
# (P12-R1-13): -lockfile=readonly fails instead of rewriting .terraform.lock.hcl.
tf_init() {
  terraform -chdir="$1" init -input=false -no-color -lockfile=readonly >"$2" 2>&1 || {
    cat "$2" >&2
    die "terraform init failed (log $2)"
  }
}

# require_default_workspace <root> (P12-R6-03): run after tf_init. TF_WORKSPACE is refused by
# require_no_tf_env, but `terraform workspace select <ws>` stores the same choice in
# <root>/.terraform/environment (gitignored, inside .terraform/), so a plan or apply would use
# another local state (an empty workspace plans about 240 creates at a clean commit). Only the
# workspace "default" is accepted (the local state infra/terraform/envs/<env>/terraform.tfstate).
# Fails closed: if `terraform workspace show` fails, the script refuses.
require_default_workspace() {
  local ws
  ws="$(terraform -chdir="$1" workspace show 2>/dev/null)" ||
    die "terraform workspace show failed in ${1}; refusing (the selected workspace cannot be shown to be default)"
  ws="$(printf '%s' "$ws" | tr -d '\r' | sed -e 's/[[:space:]]*$//')"
  [[ "$ws" == "default" ]] ||
    die "the selected Terraform workspace is '${ws}', not 'default' (.terraform/environment; terraform workspace select default); refusing"
  ok "Terraform workspace default"
}

# show_plan_text <root> <plan file> <log>: the FULL human-readable plan, on the terminal and in a log
# (P12-R1-12), so the plan that is applied is the plan that was just shown.
show_plan_text() {
  local rc
  echo "---- full plan (terraform show ${2}) ----"
  set +e
  terraform -chdir="$1" show -no-color "$2" 2>&1 | tee "$3"
  rc=${PIPESTATUS[0]}
  set -e
  ((rc == 0)) || die "terraform show of the plan file failed (exit ${rc})"
  echo "---- end of full plan ----"
}

# tf_output <root> <name>: one output as raw JSON.
tf_output() { terraform -chdir="$1" output -json "$2"; }
