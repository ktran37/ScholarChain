#!/usr/bin/env bash
# analyse.sh - build results/<UTC>/summary.md (tables only) from the raw files of one rehearsal
# session (BONUS-EMU-WO-01 item 8). Offline: no AWS or emulator call, no network. Reproducible:
# the same raw files give a byte-identical summary (no clock, no host name, sorted file lists).
#
#   experiments/aws-emulator/bin/analyse.sh <results/<UTC>> [--out <file>]
#
# Reads whatever stages exist: stage1/ (inventory-summary.json, steps.tsv), iam-probe/
# (result.json), c-backlog/{enqueue,depth,consumer}/ (sent.tsv, depth.csv, consumed.csv),
# f-poison/run/ (timeline.csv, result.json). It never changes a raw file; summary.md is new (an
# existing one is refused; use --out for another path).
#
# Experiment C definitions (depth.csv and consumed.csv; sampling resolution = the interval):
#   backlog(t)       = visible + not_visible of the job queue at sample t
#   peak backlog     = max backlog(t); t_peak = first sample at the peak
#   t_first_delete   = the earliest "deleted" row of consumed.csv (the stand-in's first delete)
#   t_drained        = first sample at or after both t_peak and t_first_delete with visible = 0
#                      and not_visible = 0
#   drain seconds    = t_drained - t_first_delete (review R1 finding 6: it starts when draining
#                      starts, so the operator's delay before starting the consumer is excluded;
#                      the same definition is printed in summary.md)
#   achieved rate    = (deleted - 1) / (last delete epoch - first delete epoch), from consumed.csv
# Identity: each part's identity.json (emulator caller or an assumed role) is shown (finding 2).
# Experiment F: a run directory without result.json, or with status FAILED, is reported as "run
# started but failed ...", never as not rehearsed (finding 3).
# SC2016: the backticks in the printf formats are Markdown code spans, not command substitutions.
# shellcheck disable=SC2016
set -Cuo pipefail

BIN="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"
# shellcheck source=lib/common.sh
. "${BIN}/lib/common.sh"
emu_require_tools jq awk

[[ $# -ge 1 ]] || emu_usage_error "give a results/<UTC> directory"
R="${1%/}"
shift
OUT="$R/summary.md"
while [[ $# -gt 0 ]]; do
  case "$1" in
    --out) emu_need_value "$@"; OUT="$2"; shift 2 ;;
    *) emu_usage_error "unknown argument $1" ;;
  esac
done
[[ -d "$R" ]] || emu_usage_error "not a directory: $R"
[[ ! -e "$OUT" ]] || emu_usage_error "${OUT} exists; raw and derived files are never overwritten (use --out)"
RUN="$(basename "$R")"

md_files() {
  local f
  (cd "$R" && find . -type f ! -name summary.md | sed 's#^\./##' | LC_ALL=C sort) | while IFS= read -r f; do
    printf '| `%s` | `%s` |\n' "$f" "$(emu_sha256 "$R/$f")"
  done
}

stage1() {
  local s="$R/stage1/inventory-summary.json"
  printf '\n## Stage 1: course Terraform modules applied to the emulator\n\n'
  if [[ ! -f "$s" ]]; then
    printf 'No `stage1/inventory-summary.json`: Stage 1 was not run in this session, or it stopped before the inventory.\n'
    return
  fi
  printf 'Source: `stage1/inventory-summary.json`, `stage1/inventory.tsv`, `stage1/steps.tsv`.\n\n'
  printf '| Status | Rows |\n|---|---|\n'
  jq -r '.byStatus | to_entries | sort_by(.key)[] | "| \(.key) | \(.value) |"' "$s"
  printf '\n| Module | CREATED | FAILED | NOT ATTEMPTED | NOT ATTEMPTED (plan failed) |\n|---|---|---|---|---|\n'
  jq -r '.byModule | to_entries | sort_by(.key)[]
    | "| \(.key) | \(.value.CREATED // 0) | \(.value.FAILED // 0) | \(.value["NOT ATTEMPTED"] // 0) | \(.value["NOT ATTEMPTED (plan failed)"] // 0) |"' "$s"
  printf '\nHTTP status of failures (from the AWS SDK error text):\n\n| HTTP status | Rows |\n|---|---|\n'
  jq -r '.httpStatusOfFailures | to_entries | sort_by(.key)[] | "| \(.key) | \(.value) |"' "$s"
  printf '\nError code of failures:\n\n| Error code | Rows |\n|---|---|\n'
  jq -r '.errorCodeOfFailures | to_entries | sort_by(.key)[] | "| \(.key) | \(.value) |"' "$s"
  printf '\nSteps (exit 124 = the step timeout stopped it):\n\n| Step | Plan exit | Apply exit |\n|---|---|---|\n'
  jq -r '.steps[] | "| \(.step) | \(.planExit) | \(.applyExit) |"' "$s"
}

iam() {
  local f="$R/iam-probe/result.json"
  printf '\n## Stage 1 IAM probe: the Phase 14 loader permission gap\n\n'
  if [[ ! -f "$f" ]]; then
    printf 'No `iam-probe/result.json`: the probe was not run in this session.\n'
    return
  fi
  printf 'Source: `iam-probe/result.json`, `iam-probe/calls.tsv`.\n\n'
  printf '| Item | Value |\n|---|---|\n'
  jq -r '"| assume role | \(.emulator.assumeRole) |",
    "| A: PutObject rag semantic-context/ (emulator) | exit \(.emulator.A_putSemanticContext.exit) \(.emulator.A_putSemanticContext.errorCode) - \(.emulator.A_putSemanticContext.outcome) |",
    "| A: same call on real AWS (cited) | \(.expectedOnAws.A) - \(.expectedOnAws.source) |",
    "| B: PutObject reports/load-reports/ (emulator) | exit \(.emulator.B_putLoadReports.exit) |",
    "| C: GetObject of B (emulator) | exit \(.emulator.C_getLoadReports.exit) |",
    "| D: PutObject ungranted prefix (emulator) | exit \(.emulator.D_putUngrantedPrefix.exit) |",
    "| deviation | \(.deviation) |"' "$f"
}

c_backlog() {
  local d="$R/c-backlog"
  printf '\n## Stage 3, Experiment C rehearsal: backlog and drain (STAND-IN consumer)\n\n'
  if [[ ! -d "$d" ]]; then
    printf 'No `c-backlog/`: Experiment C was not rehearsed in this session.\n'
    return
  fi
  printf 'Sources: `c-backlog/enqueue/sent.tsv`, `c-backlog/depth/depth.csv`, `c-backlog/consumer/consumed.csv`. The consumer is a stand-in, not the embedding worker.\n\n'
  printf '| Metric | Value |\n|---|---|\n'
  local part fd="" fu=""
  for part in enqueue depth consumer; do
    [[ -f "$d/$part/identity.json" ]] && identity_row "$part" "$d/$part/identity.json"
  done
  if [[ -f "$d/consumer/consumed.csv" ]]; then
    fd="$(awk -F',' 'NR > 1 && $7 == "deleted" { if (f == "" || $2 + 0 < f + 0) { f = $2; u = $1 } } END { if (f != "") print f " " u }' "$d/consumer/consumed.csv")"
    fu="${fd#* }"
    fd="${fd%% *}"
  fi
  if [[ -f "$d/enqueue/sent.tsv" ]]; then
    awk -F'\t' 'NR > 1 { req += $4; ok += $5; bad += $6; n++ }
      END { printf "| messages requested | %d |\n| messages sent (Successful) | %d |\n| messages failed | %d |\n| SendMessageBatch calls | %d |\n", req, ok, bad, n }' "$d/enqueue/sent.tsv"
  fi
  if [[ -f "$d/depth/depth.csv" ]]; then
    awk -F',' -v fd="$fd" -v fu="$fu" '
      NR == 1 { next }
      $4 != "" && $5 != "" {
        n++; e[n] = $2 + 0; u[n] = $1; b[n] = $4 + $5; z[n] = ($4 + 0 == 0 && $5 + 0 == 0)
        if ($7 != "" && $7 + 0 > dlq) dlq = $7 + 0
        if (b[n] > peak) { peak = b[n]; ip = n }
      }
      END {
        printf "| depth samples (with both values) | %d |\n", n
        if (n > 1) printf "| sample span (s) | %d |\n", e[n] - e[1]
        printf "| peak backlog (visible + in flight) | %d |\n", peak
        if (ip) printf "| first sample at the peak (UTC) | %s |\n", u[ip]
        if (fd == "") {
          printf "| drain start: first stand-in delete (UTC) | n/a (no deleted row in consumer/consumed.csv) |\n"
          printf "| drain seconds (first delete to first drained sample) | n/a |\n"
        } else {
          printf "| drain start: first stand-in delete (UTC) | %s |\n", fu
          id = 0
          if (ip) for (i = ip; i <= n; i++) if (z[i] && e[i] >= fd + 0) { id = i; break }
          if (id) printf "| first drained sample (UTC) | %s |\n| drain seconds (first delete to first drained sample) | %d |\n", u[id], e[id] - fd
          else printf "| first drained sample (UTC) | not drained within the samples |\n| drain seconds (first delete to first drained sample) | n/a |\n"
        }
        printf "| max DLQ visible | %d |\n", dlq
      }' "$d/depth/depth.csv"
  fi
  if [[ -f "$d/consumer/consumed.csv" ]]; then
    awk -F',' 'NR > 1 && $7 == "deleted" && $8 == "0" { n++; if (!f || $2 < f) f = $2; if ($2 > l) l = $2 }
      NR > 1 && $7 == "left-on-queue" { left++ }
      END {
        printf "| messages deleted by the stand-in | %d |\n| messages left on the queue (not embedding-job-v1) | %d |\n", n, left
        if (n > 1 && l > f) printf "| achieved delete rate (msg/s) | %.2f |\n", (n - 1) / (l - f)
        else printf "| achieved delete rate (msg/s) | n/a |\n"
      }' "$d/consumer/consumed.csv"
  fi
  printf '\nDrain seconds = the first depth sample with visible 0 and in flight 0 at or after the first stand-in delete (and at or after the peak), minus the time of that delete (`consumer/consumed.csv`). It starts when draining starts, so the delay before the consumer was started is not included; the resolution is the collector interval.\n'
  if [[ -f "$d/depth/depth.csv" ]]; then
    printf '\nDepth over time (at most 30 rows, evenly spaced, first and last always shown):\n\n| UTC | visible | in flight | DLQ visible |\n|---|---|---|---|\n'
    awk -F',' 'NR > 1 { n++; r[n] = "| " $1 " | " $4 " | " $5 " | " $7 " |" }
      END { step = (n > 30) ? (n - 1) / 29 : 1; last = 0
        for (k = 0; k < 30 && k * step + 1 <= n; k++) { i = int(k * step + 1.5); if (i > n) i = n; if (i != last) print r[i]; last = i }
        if (last != n && n > 0) print r[n] }' "$d/depth/depth.csv"
  fi
}

identity_row() { # identity_row <part> <identity.json>; a per-step file (F) gives one row per step
  jq -r --arg p "$1" '
    def plabel: (if .policyNamed == true then " (the role the queue policy names)"
                elif .policyNamed == false and (.identity // .mode) == "emulator-user" then " (bypasses the queue policy; not evidence for AWS)"
                elif .policyNamed == false then " (NOT the role the queue policy names)"
                elif (.identity // .mode) == "emulator-user" then " (not restricted by the queue policy)"
                else "" end);
    def row($name): "| identity (\($name)) | \(.identity // .mode)\(if .roleArn then " " + .roleArn elif (.callerArn // "") != "" then " " + .callerArn else "" end)\(plabel) |";
    if .mode == "per-step" then
      (["queue-attributes", "send", "receive-delete", "move-task"][]) as $s | (.steps[$s] // empty) | row($s)
    elif .mode == "assume-failed" then "| identity (\($p)) | assume-failed \(.roleArn // "") \(.errorCode // "") |"
    else row($p) end' "$2"
}

f_poison() {
  local d="$R/f-poison/run"
  printf '\n## Stage 3, Experiment F rehearsal: poison message, DLQ and redrive\n\n'
  if [[ ! -d "$d" ]]; then
    printf 'No `f-poison/run/`: Experiment F was not rehearsed in this session.\n'
    return
  fi
  if [[ ! -f "$d/result.json" ]]; then
    printf 'Experiment F: run started but failed before writing result.json (`f-poison/run/` holds %s file(s); see its timeline.csv and errors.log).\n' \
      "$(find "$d" -type f | wc -l | tr -d ' ')"
    if [[ -f "$d/timeline.csv" ]]; then
      printf '\n| UTC | event | message | receive count | detail |\n|---|---|---|---|---|\n'
      awk -F',' 'NR > 1 { printf "| %s | %s | %s | %s | %s |\n", $1, $3, $4, $5, $6 }' "$d/timeline.csv"
    fi
    return
  fi
  jq -r 'if (.status // "COMPLETED") == "FAILED" then
      "Experiment F: run started but failed at \(.failedStep // "unknown step")"
      + (if .errorCode then " (\(.errorCode)" + (if .httpStatus then ", HTTP \(.httpStatus)" else "" end) + ")" else "" end)
      + ". The run is kept and labelled; the table shows how far it got.\n"
    else empty end' "$d/result.json"
  printf 'Sources: `f-poison/run/result.json`, `f-poison/run/timeline.csv`.\n\n'
  printf '| Item | Emulator (this run) | Expected on AWS |\n|---|---|---|\n'
  if [[ -f "$d/identity.json" ]]; then
    identity_row run "$d/identity.json" | sed 's/ |$/ | - |/'
  fi
  jq -r '"| run status | \(.status // "COMPLETED")\(if .failedStep then " at " + .failedStep else "" end) | COMPLETED |",
    "| receives before the DLQ | \(.receivesBeforeDlq) | \(.expectedOnAws.receivesBeforeDlq) (maxReceiveCount \(.maxReceiveCount)) |",
    "| reached the DLQ | \(.reachedDlq) | true |",
    "| same MessageId in the DLQ | \(.sameMessageIdInDlq) | true |",
    "| StartMessageMoveTask status | \(.moveTaskStatus) | COMPLETED |",
    "| back in the job queue | \(.backInSourceQueue) | true |",
    "| error codes seen | \(if (.errorCodes | length) == 0 then "none" else (.errorCodes | join(", ")) end) | - |",
    "| any 501 NotImplemented | \(.notImplemented501) | - |"' "$d/result.json"
  printf '\nExpected-on-AWS column: %s.\n' "$(jq -r '.expectedOnAws.source' "$d/result.json")"
  if [[ -f "$d/timeline.csv" ]]; then
    printf '\n| UTC | event | message | receive count | detail |\n|---|---|---|---|---|\n'
    awk -F',' 'NR > 1 { printf "| %s | %s | %s | %s | %s |\n", $1, $3, $4, $5, $6 }' "$d/timeline.csv"
  fi
}

FILES_MD="$(md_files)"   # listed before summary.md is written
{
  printf '# AWS Emulator rehearsal: raw-result tables (%s)\n\n' "$RUN"
  printf 'Generated by `experiments/aws-emulator/bin/analyse.sh` from the raw files listed at the end, without any network call. '
  printf 'These are emulator results; none of them is a measurement of AWS scaling, latency or cost. '
  printf 'Interpretation belongs to the bonus write-up (Part 3), written from these files.\n'
  stage1
  iam
  c_backlog
  f_poison
  printf '\n## Raw files read (sha256)\n\n| File | sha256 |\n|---|---|\n'
  printf '%s\n' "$FILES_MD"
} >"$OUT"
emu_say "wrote ${OUT#"${EMU_REPO_ROOT}/"}"
