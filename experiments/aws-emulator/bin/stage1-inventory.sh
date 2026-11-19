#!/usr/bin/env bash
# stage1-inventory.sh - per-resource inventory of a Stage 1 run (BONUS-EMU-WO-01 item 4), computed
# only from the raw files that bin/stage1-apply.sh wrote. No AWS or emulator call; reproducible
# (the same raw files give byte-identical output). stage1-apply.sh calls it; it can be re-run on a
# copy of a results directory with --out <dir>.
#
#   experiments/aws-emulator/bin/stage1-inventory.sh <results/<UTC>/stage1> [--out <dir>]
#
# Inputs: NN-<step>.plan.json (terraform show -json of each saved plan), NN-<step>.plan.jsonl and
# NN-<step>.apply.jsonl (terraform -json UI streams: "diagnostic", "apply_errored",
# "apply_complete" messages), state.json (terraform show -json of the final state), steps.tsv.
#
# Status of each resource address:
#   CREATED        in the final state and not tainted (failedAttempts > 0: created at a later step)
#   FAILED         an error diagnostic or apply_errored names it, or it is tainted in the state;
#                  httpStatus and errorCode come from the AWS SDK message ("StatusCode: 501",
#                  "api error NotImplemented"); a 501 is the emulator's "not implemented yet"
#   NOT ATTEMPTED  planned, but never created and never errored (a dependency failed first, or the
#                  step timed out)
# A step whose plan failed adds one row per target: NOT ATTEMPTED (plan failed), with the error.
# Outputs (new files): inventory.tsv, inventory-summary.json.
set -Cuo pipefail

BIN="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"
# shellcheck source=lib/common.sh
. "${BIN}/lib/common.sh"
emu_require_tools jq

[[ $# -ge 1 ]] || emu_usage_error "give the stage1 results directory"
RES="$1"
shift
OUT="$RES"
while [[ $# -gt 0 ]]; do
  case "$1" in
    --out) emu_need_value "$@"; OUT="$2"; shift 2 ;;
    *) emu_usage_error "unknown argument $1" ;;
  esac
done
[[ -d "$RES" ]] || emu_usage_error "not a directory: $RES"
[[ -f "$RES/steps.tsv" ]] || emu_usage_error "no steps.tsv in $RES (not a Stage 1 results directory)"
mkdir -p "$OUT"

step_of() { local b; b="$(basename "$1")"; printf '%s' "${b%%.*}"; }

events() {
  local f
  for f in "$RES"/[0-9][0-9]-*.plan.jsonl "$RES"/[0-9][0-9]-*.apply.jsonl; do
    [[ -f "$f" ]] || continue
    local phase=plan
    [[ "$f" == *.apply.jsonl ]] && phase=apply
    jq -c -R --arg step "$(step_of "$f")" --arg phase "$phase" '
      fromjson? | select(type == "object")
      | select(.type == "diagnostic" or .type == "apply_errored" or .type == "apply_complete")
      | {step: $step, phase: $phase, type,
         address: (.diagnostic.address // .hook.resource.addr // null),
         severity: (.diagnostic.severity // .["@level"] // ""),
         text: ((.diagnostic.summary // .["@message"] // "") + (if (.diagnostic.detail // "") != "" then " | " + .diagnostic.detail else "" end))}' "$f"
  done
}

planned() {
  local f
  for f in "$RES"/[0-9][0-9]-*.plan.json; do
    [[ -f "$f" ]] || continue
    jq -c --arg step "$(step_of "$f")" '
      (.resource_changes // [])[] | select(.mode == "managed")
      | select(.change.actions != ["no-op"]) | {step: $step, address, type}' "$f" 2>/dev/null
  done
}

state() {
  [[ -f "$RES/state.json" ]] || return 0
  jq -c 'def mods: ., (.child_modules[]? | mods);
    (.values.root_module // {}) | mods | (.resources // [])[] | select(.mode == "managed")
    | {address, type, tainted: (.tainted // false)}' "$RES/state.json" 2>/dev/null
}

steps() {
  jq -c -R 'split("\t") | select(.[0] != "step")
    | {step: (.[0] + "-" + .[1]), name: .[1], targets: .[2], planExit: .[3], applyExit: .[4]}' "$RES/steps.tsv"
}

REPORT="$(jq -n \
  --slurpfile ev <(events) --slurpfile pl <(planned) --slurpfile st <(state) --slurpfile sp <(steps) '
  def clean: gsub("[\t\r\n]+"; " ") | .[0:400];
  def http: (capture("StatusCode: (?<c>[0-9]{3})") | .c) // "";
  def apierr: (capture("api error (?<e>[A-Za-z0-9._]+)") | .e) // "";
  def modof: (capture("^(?<m>(module\\.[A-Za-z0-9_-]+(\\[[^\\]]*\\])?\\.)*)") | .m | rtrimstr(".")) as $m
             | if $m == "" then "root" else $m end;
  def typeof: (capture("(^|\\.)(data\\.)?(?<t>aws_[a-z0-9_]+|terraform_data)\\.[A-Za-z0-9_-]+(\\[[^\\]]*\\])?$") | .t) // "-";
  ($ev | map(select(.type == "diagnostic" and .severity == "error"))) as $errs
  | ($ev | map(select(.type == "apply_errored") | .address)) as $aerr
  | ((($pl | map(.address)) + ($st | map(.address)) + ($errs | map(select(.address != null) | .address))
      + $aerr) | unique) as $addrs
  | [ $addrs[] as $a
      | ($st | map(select(.address == $a)) | first) as $s
      | ($errs | map(select(.address == $a))) as $e
      | ($e | last) as $le
      | {address: $a,
         kind: (if ($a | test("(^|\\.)data\\.")) then "data" else "managed" end),
         module: ($a | modof),
         type: ($a | typeof),
         status: (if $s != null and ($s.tainted | not) then "CREATED"
                  elif $s != null then "FAILED"
                  elif ($e | length) > 0 or ($aerr | index($a)) != null then "FAILED"
                  else "NOT ATTEMPTED" end),
         httpStatus: (if $le then ($le.text | http) else "" end),
         errorCode: (if $le then ($le.text | apierr) else "" end),
         failedAttempts: (($e | length) as $n | ($aerr | map(select(. == $a)) | length) as $m | if $n > $m then $n else $m end),
         firstStep: (($pl | map(select(.address == $a)) | first | .step) // ($e | first | .step) // "-"),
         lastError: (if $le then ($le.step + " " + $le.phase + ": " + ($le.text | clean)) else "" end)} ]
  as $rows
  | [ $sp[] | select(.planExit != "0") as $s
      | ($errs | map(select(.step == $s.step and .phase == "plan")) | first) as $pe
      | ($s.targets | if . == "-" then ["(all)"] else split(" ") end)[]
      | {address: ., kind: "step",
         module: ((capture("^(?<m>module\\.[A-Za-z0-9_-]+)") | .m) // "-"), type: "-",
         status: "NOT ATTEMPTED (plan failed)",
         httpStatus: (if $pe then ($pe.text | http) else "" end),
         errorCode: (if $pe then ($pe.text | apierr) else "" end),
         failedAttempts: 0, firstStep: $s.step,
         lastError: (if $pe then ($s.step + " plan: " + (($pe.address // "-") + " " + $pe.text | clean))
                     else ($s.step + " plan exit " + $s.planExit) end)} ]
  as $steprows
  | ($rows + $steprows) as $all
  | {rows: $all,
     summary: {
       schema: "aws-emulator-stage1-inventory-v1",
       rowCount: ($all | length),
       byStatus: ($all | group_by(.status) | map({key: .[0].status, value: length}) | from_entries),
       byModule: ($all | group_by(.module) | map({key: .[0].module,
                   value: (group_by(.status) | map({key: .[0].status, value: length}) | from_entries)}) | from_entries),
       httpStatusOfFailures: ($all | map(select(.status != "CREATED" and .httpStatus != "")) | group_by(.httpStatus)
                   | map({key: .[0].httpStatus, value: length}) | from_entries),
       errorCodeOfFailures: ($all | map(select(.status != "CREATED" and .errorCode != "")) | group_by(.errorCode)
                   | map({key: .[0].errorCode, value: length}) | from_entries),
       steps: $sp,
       note: "Emulator outcomes, not AWS behaviour. 501 = the emulator has not implemented the operation."}}')" ||
  emu_fail "the inventory could not be computed from ${RES}"

{
  printf 'address\tkind\tmodule\ttype\tstatus\thttp_status\terror_code\tfailed_attempts\tfirst_step\tlast_error\n'
  printf '%s' "$REPORT" | jq -r '.rows | sort_by(.module, .address)[]
    | [.address, .kind, .module, .type, .status, .httpStatus, .errorCode, (.failedAttempts | tostring), .firstStep, .lastError] | @tsv'
} >"$OUT/inventory.tsv"
printf '%s' "$REPORT" | jq '.summary' >"$OUT/inventory-summary.json"
emu_say "inventory: $(printf '%s' "$REPORT" | jq -r '.summary.byStatus | to_entries | map("\(.key) \(.value)") | join(", ")')"
