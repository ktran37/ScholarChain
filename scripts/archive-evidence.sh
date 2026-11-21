#!/usr/bin/env bash
# archive-evidence.sh - gathers the evidence of a run into one versioned, checksummed, redacted
# directory (owner: infra-engineer; decision D6; README Phase 13 work order item 8; run-status.md
# override O5).
#
# Usage:
#   scripts/archive-evidence.sh --out <dir> [--metrics <file>]... [--upload s3://<reports bucket>/evidence/<path>/ --profile <AWS CLI profile>]
#   scripts/archive-evidence.sh --help
#
# --out is required and must not exist or be an empty directory. The documented location is
# docs/agent-runs/<phase>/verification/evidence-<UTC>/ (human-owned evidence; the orchestrator or
# the human runs this script and commits the result). It may not be inside a directory that the
# script gathers from.
#
# Gathered when present (each item that is absent is listed in INDEX.md under "Absent"):
#   test-reports/   target/check/ (scripts/check.sh logs), target/script-tests/ (run-all.sh logs),
#                   target/smoke/ (smoke-test.sh and smoke-local.sh evidence), target/test-reports/
#                   and modules/*/target/test-reports/ (sbt test reports)
#   plans/          target/plans/<env>/*.plan.log (the full plan text) and *.plan-record.json (plan
#                   checksum, commit, Region, masked account, add/change/destroy, IAM and stateful
#                   changes); the *.tfplan files themselves are NOT copied: their sha256 goes to
#                   plans/plan-checksums.txt
#   package/        target/package/<tag>/manifest.json and SHA256SUMS (jar checksums, image tag and
#                   local image ID), and package/image-ids.txt (tag, image reference, image ID)
#   deployments/    target/deployments/*/, target/rollbacks/*/ and target/cleanup/*/ (deployment.json,
#                   rollback.json, plan text and apply logs; image digests and task-definition
#                   revisions)
#   runs/           run manifests: build/bounded-run-report/*/ and build/bounded-spark-report/*/
#                   (pipeline), target/batch-tasks/*/ (batch), target/experiments/ (experiment run
#                   records, command logs and outputs under target/), and the outputDir of every
#                   experiment run record that lies outside target/
#   metrics/        each file given with --metrics (CloudWatch metric exports; required to exist)
#   release/        release.json (HEAD, branch, tree state, UTC time, tool versions) and
#                   git-status.txt (git status --porcelain)
#
# Never copied (listed in INDEX.md under "Excluded", each with its rule; P13-R1-01, -03):
#   by name   *.tfstate* (state and its backups), *.tfplan, plan JSON (*.plan.json, *.tfplan.json,
#             plan.json, no-drift.json: `terraform show -json` of a plan holds the whole prior
#             state, sensitive values in plain text), .env and .env.* files, token, key, secret
#             and credential files (names containing token, secret or credential, *.pem, *.key,
#             auth.header), anything under a .terraform/ directory, symlinks (never followed), and
#             compressed or archive files (*.gz, *.tgz, *.zip, *.bz2, *.xz, *.zst, *.7z, *.tar,
#             *.jar: "not redactable");
#   by content, whatever the name: JSON whose top level has format_version together with
#             prior_state, planned_values or values (`terraform show -json` of a plan or of a
#             state), and JSON whose top level has terraform_version, lineage and resources (a
#             state file); a text file (for example a log) that contains the JSON key
#             prior_state, or the JSON keys format_version and resource_changes together, each
#             quoted and followed by a colon (`terraform show -json` output next to other text;
#             P13-R2-05; a key named in prose without a colon does not count, P13-R3-01); any
#             other file that is not text (a NUL byte anywhere in it, the whole file is read;
#             P13-R2-05), so a
#             text substitution could neither redact nor keep it intact: "not redactable", listed
#             with its sha256 so a human can review it and archive it by hand).
# Compressed files are excluded rather than decompressed, redacted and recompressed: the archive
# then holds only bytes the redaction has read as text, and a recompressed copy would no longer
# match the source's checksum anyway.
#
# Redaction (perl, on every copied file and every destination path): a 12-digit number between
# word boundaries is replaced by <ACCOUNT-ID>, except 127311923021 (AWS's public Elastic Load
# Balancing account in us-east-1) and 111122223333 (the AWS documentation example account);
# AROA, AIDA, AKIA and ASIA unique IDs become <prefix><REDACTED>; an e-mail address
# (local@domain.tld, for example a budget alert subscription in a plan log or a cleanup DESTROY
# line, or an SSO session name in an AWS CLI error log; P13-R1-02) becomes <EMAIL>. In
# destination paths the brackets are dropped (ACCOUNT-ID, REDACTED, EMAIL). INDEX.md gives the
# count per file and the e-mail count separately. Experiment raw output,
# target/experiments/**/raw-run-*/, is NOT archived (P15-WO-16a, review finding 12): each file is
# listed under Excluded with a rule naming experiments/derive/redact_raw.py, the one redaction of
# raw experiment output, which keeps 12-digit metric values that the bare rule above would rewrite
# (README D15). Every other experiment file (run records, command logs) is redacted as above.
#
# Destinations (P15-WO-06, Phase 14 final review): <category>/<source path> with every "target"
# directory segment dropped (target/check/x -> test-reports/check/x), because .gitignore ignores
# every target/ directory; two sources that map to one destination are refused. An --out inside
# the repository that .gitignore ignores is refused before anything is gathered, and after the
# archive is written every file in it is checked with git check-ignore (any ignored file fails).
#
# Output: the gathered files under --out, INDEX.md (source path, destination, sha256 after
# redaction, the redaction count and the e-mail redaction count of every file; checksum-only plan
# files; absent items; excluded files) and SHA256SUMS (every file under --out except itself,
# including a gathered SHA256SUMS deeper in the tree,
# shasum -a 256 format; check with `cd <out> && shasum -a 256 -c SHA256SUMS`).
#
# --upload (optional; not used in Phase 13, which is $0 AWS): copies --out to an S3 prefix under
# evidence/ of the reports bucket (the prefix scripts/cleanup.sh preserves) with the AWS CLI profile
# given by --profile (required with --upload). It first refuses a prefix that already holds an
# object (one read-only list-objects-v2 call; evidence is never overwritten), then runs one
# `aws s3 cp --recursive` (a write: never retried). Each AWS call runs under timeout (120 s for the
# list, 1800 s for the copy; KILL 30 s after the TERM; --foreground, because the profile may ask
# for an MFA code on the terminal).
# Approval (P13-R2-01, a documented exception decided by the human on 2026-11-17): --upload is the
# ONE action of scripts/ that changes AWS without a human-written approval record. It only adds
# objects under a new evidence/ prefix of the reports bucket, refuses a prefix that already holds
# an object, needs --profile, and is not used in Phase 13 (override O5). Every other script that
# changes AWS requires a docs/agent-runs/<phase>/human-gate*.md record.
#
# Exit codes: 0 archived (and uploaded when asked); 1 refused or failed before the archive was
# complete; 2 usage error; 3 the local archive is complete but the upload was refused or failed.
# Prints no secret and no account ID; needs no environment variable.
set -euo pipefail

# shellcheck source=scripts/lib/common.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib/common.sh"

usage() { sed -n '2,/^set -euo pipefail/p' "${BASH_SOURCE[0]}" | sed '$d' | sed 's/^# \{0,1\}//'; }
usage_error() {
  echo "::fail:: $*" >&2
  exit 2
}

need_value() { [[ $# -ge 2 && -n "$2" ]] || usage_error "$1 needs a value"; }

OUT=""
METRICS=()
UPLOAD=""
PROFILE=""
while [[ $# -gt 0 ]]; do
  case "$1" in
    --out) need_value "$@"; OUT="$2"; shift 2 ;;
    --metrics) need_value "$@"; METRICS+=("$2"); shift 2 ;;
    --upload) need_value "$@"; UPLOAD="$2"; shift 2 ;;
    --profile) need_value "$@"; PROFILE="$2"; shift 2 ;;
    -h | --help) usage; exit 0 ;;
    *) usage_error "unknown argument: $1 (see --help)" ;;
  esac
done
[[ -n "$OUT" ]] || usage_error "--out <dir> is required"
if [[ -n "$UPLOAD" || -n "$PROFILE" ]]; then
  [[ -n "$UPLOAD" && -n "$PROFILE" ]] || usage_error "--upload and --profile go together"
  [[ "$UPLOAD" =~ ^s3://[a-z0-9][a-z0-9.-]{1,61}[a-z0-9]/evidence/([A-Za-z0-9._=-]+/)*$ ]] ||
    usage_error "--upload must be s3://<reports bucket>/evidence/[<path>/] (ending with /)"
  [[ "$PROFILE" =~ ^[A-Za-z0-9._-]{1,64}$ ]] || usage_error "--profile must be 1..64 of [A-Za-z0-9._-]"
fi

step "check inputs"
require_tools git jq perl find
[[ -z "$UPLOAD" ]] || require_tools aws timeout
if [[ -e "$OUT" || -L "$OUT" ]]; then
  [[ -d "$OUT" && ! -L "$OUT" ]] || die "--out ${OUT} exists and is not a directory"
  [[ -z "$(ls -A "$OUT")" ]] || die "--out ${OUT} is not empty; evidence directories are never overwritten (use a new one)"
fi
for f in ${METRICS[@]+"${METRICS[@]}"}; do
  [[ -f "$f" && ! -L "$f" ]] || die "--metrics file not found, or a symlink: ${f}"
done
mkdir -p "$OUT"
OUT="$(cd "$OUT" && pwd -P)"
cd "$SC_REPO_ROOT"
# Source roots: --out must not lie inside one (the archive would gather itself).
SOURCES=(target/check target/script-tests target/smoke target/test-reports target/plans target/package
  target/deployments target/rollbacks target/cleanup target/batch-tasks target/experiments build)
for s in "${SOURCES[@]}"; do
  if [[ "$OUT" == "${SC_REPO_ROOT}/${s}" || "$OUT" == "${SC_REPO_ROOT}/${s}/"* ]]; then
    rmdir "$OUT" 2>/dev/null || true
    die "--out may not be inside ${s}/, which this script gathers from"
  fi
done
if [[ "$OUT" == "${SC_REPO_ROOT}/modules/"*/target* ]]; then
  rmdir "$OUT" 2>/dev/null || true
  die "--out may not be inside a module's target/ directory"
fi
# P15-WO-06: an --out inside the repository must not be gitignored, or the archive could not be
# committed (Phase 14: a target/ path segment ignored all but 6 of about 981 files).
OUT_REL=""
if [[ "$OUT" == "${SC_REPO_ROOT}/"* ]]; then
  OUT_REL="${OUT#"${SC_REPO_ROOT}/"}"
  # git check-ignore: 0 = ignored, 1 = not ignored, anything else = an error (P15-WO-06a, review
  # finding 7: an error is never read as "not ignored").
  ci_rc=0
  git -C "$SC_REPO_ROOT" check-ignore -q --no-index -- "${OUT_REL}/INDEX.md" || ci_rc=$?
  if ((ci_rc == 0)); then
    rmdir "$OUT" 2>/dev/null || true
    die "--out ${OUT_REL} is ignored by .gitignore; the archive could not be committed (use docs/agent-runs/<phase>/verification/evidence-<UTC>/)"
  elif ((ci_rc != 1)); then
    rmdir "$OUT" 2>/dev/null || true
    die "git check-ignore failed (exit ${ci_rc}) for --out ${OUT_REL}; cannot tell whether the archive could be committed"
  fi
fi
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
: >"${WORK}/files.tsv"
: >"${WORK}/absent.txt"
: >"${WORK}/excluded.tsv"
: >"${WORK}/checksums.tsv"
ok "archive ${OUT}"

# Terraform JSON recognised by content (P13-R1-01), whatever the file is called: `terraform show
# -json` of a plan (format_version with prior_state or planned_values) or of a state
# (format_version with values), and a raw state file (terraform_version, lineage, resources).
# Every top-level value of the file is checked (jq -s), so a JSON stream is covered too.
readonly TF_PLAN_JSON_JQ='any(.[]; type == "object" and has("format_version") and (has("prior_state") or has("planned_values") or has("values")))'
readonly TF_STATE_JSON_JQ='any(.[]; type == "object" and has("terraform_version") and has("lineage") and has("resources"))'

# is_text <file>: an empty file, or one with no NUL byte anywhere. The WHOLE file is read, in
# 64 KiB blocks (P13-R2-05: BSD grep -I looks at the first buffer only, so a NUL byte late in a
# file passed as text). A read error counts as not text (fail closed).
# shellcheck disable=SC2016 # perl code, not shell expansions
is_text() {
  perl -e 'binmode STDIN; my $b; while (1) { my $n = read(STDIN, $b, 65536); exit 2 unless defined $n; exit 0 if $n == 0; exit 1 if index($b, "\0") >= 0 }' <"$1"
}

# holds_tf_json_text <file> (P13-R2-05): the file contains `terraform show -json` output next to
# other text (a log), which the JSON rules above cannot parse as a whole: the JSON key prior_state,
# or the JSON keys format_version and resource_changes together. P13-R3-01: a key counts only as a
# JSON key, quoted and followed (after optional white space) by a colon, as `terraform show -json`
# and jq write it; a key named in prose (quoted, no colon after it), such as a test's ok line, is
# not a match.
holds_tf_json_text() {
  LC_ALL=C grep -qE '"prior_state"[[:space:]]*:' "$1" ||
    { LC_ALL=C grep -qE '"format_version"[[:space:]]*:' "$1" && LC_ALL=C grep -qE '"resource_changes"[[:space:]]*:' "$1"; }
}

# excluded_rule <path>: prints why the file is never copied, or nothing. Name rules first, then
# content rules (P13-R1-01: Terraform plan and state JSON under any name; P13-R1-03: files that are
# not text).
excluded_rule() {
  local p="$1" b lb
  b="${p##*/}"
  lb="$(printf '%s' "$b" | tr '[:upper:]' '[:lower:]')"
  if [[ -L "$p" ]]; then echo "symlink (not followed)"; return; fi
  if is_experiment_raw "$p"; then echo "$EXPERIMENT_RAW_RULE"; return; fi
  case "/${p}/" in */.terraform/*) echo ".terraform directory"; return ;; esac
  case "$lb" in
    *.tfstate*) echo "Terraform state"; return ;;
    *.tfplan) echo "plan file (its sha256 is in plans/plan-checksums.txt when it is under target/plans/)"; return ;;
    *.plan.json | *.tfplan.json | plan.json | no-drift.json) echo "plan JSON by name (holds the prior state, sensitive values in plain text)"; return ;;
    .env | .env.*) echo "environment file"; return ;;
    *token* | *secret* | *credential* | *.pem | *.key | auth.header) echo "token, key, secret or credential file"; return ;;
    *.gz | *.tgz | *.zip | *.bz2 | *.xz | *.zst | *.7z | *.tar | *.jar) echo "not redactable: compressed or archive file (sha256 $(sha256_of "$p"))"; return ;;
  esac
  if jq -e -s "$TF_PLAN_JSON_JQ" "$p" >/dev/null 2>&1; then
    echo "Terraform plan or state JSON by content (format_version with prior_state, planned_values or values)"
    return
  fi
  if jq -e -s "$TF_STATE_JSON_JQ" "$p" >/dev/null 2>&1; then
    echo "Terraform state by content (terraform_version, lineage, resources)"
    return
  fi
  if holds_tf_json_text "$p"; then
    echo "Terraform plan or state JSON inside a text file (the JSON key prior_state, or the JSON keys format_version and resource_changes)"
    return
  fi
  is_text "$p" || echo "not redactable: not a text file (sha256 $(sha256_of "$p"))"
}

# The redaction rules, in one place. Kept: 127311923021 (AWS's public ELB account) and
# 111122223333 (the AWS documentation example account).
readonly REDACT_ACCOUNT='s/\b(?!127311923021\b|111122223333\b)[0-9]{12}\b/<ACCOUNT-ID>/g'
# is_experiment_raw <repo-relative source> (P15-WO-16a, review finding 12): a file of an
# experiment's raw output directory (outputDir target/experiments/<id>/raw-run-NN,
# experiments/README.md, at any depth below; also a raw-run-* outputDir outside target/ named by a
# run record). The bare rule above would rewrite 12-digit metric values there (for example the
# Hadoop counter MB_MILLIS_MAPS; README D15 keeps raw metrics), and a second, in-context copy of
# the rules here would drift from the experiment package's. So this script does not archive raw
# output at all: excluded_rule refuses each such file, naming experiments/derive/redact_raw.py
# (rule experiment-redact/1), the one redaction of experiment raw output.
is_experiment_raw() { [[ "/$1" == */raw-run-*/* && ( "$1" == target/experiments/* || "$1" != target/* ) ]]; }
readonly EXPERIMENT_RAW_RULE="experiment raw output: not archived here; redact it with experiments/derive/redact_raw.py --raw <outputDir> --out <new dir> (rule experiment-redact/1, the one redaction for raw metrics, README D15) and commit that directory"
# shellcheck disable=SC2016 # ${1} is perl's capture group, not a shell expansion
readonly REDACT_UNIQUE_ID='s/\b(AROA|AIDA|AKIA|ASIA)[A-Z0-9]{12,}\b/${1}<REDACTED>/g'
# P13-R1-02: e-mail addresses (budget alert subscriptions, SSO session names).
readonly REDACT_EMAIL='s/[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}/<EMAIL>/g'

# redact_file <file>: redacts in place; prints "<all replacements> <e-mail replacements>".
redact_file() {
  local n
  n="$(perl -0777 -i -pe "BEGIN { \$n = 0; \$e = 0 } \$n += ${REDACT_ACCOUNT}; \$n += ${REDACT_UNIQUE_ID}; \$e += ${REDACT_EMAIL}; END { print STDERR \$n + \$e, \" \", \$e, \"\\n\" }" "$1" 2>&1 >/dev/null)"
  [[ "$n" =~ ^[0-9]+\ [0-9]+$ ]] || die "redaction of ${1} failed"
  printf '%s' "$n"
}

# redact_path <relative path>: the destination path with the same redaction (no '<' or '>' in names).
redact_path() {
  printf '%s' "$1" | perl -pe "${REDACT_ACCOUNT}; ${REDACT_UNIQUE_ID}; ${REDACT_EMAIL}" |
    sed -e 's/<ACCOUNT-ID>/ACCOUNT-ID/g' -e 's/<REDACTED>/REDACTED/g' -e 's/<EMAIL>/EMAIL/g'
}

# drop_target_segments <relative path>: the path without its "target" directory segments
# (target/check/x -> check/x, modules/core/target/test-reports/x -> modules/core/test-reports/x).
# .gitignore ignores every directory named target/, so a destination with such a segment would not
# be committed with the archive (Phase 14 final review, HIGH finding; P15-WO-06). INDEX.md keeps the
# real source path.
drop_target_segments() {
  printf '%s' "$1" | sed -E -e ':a' -e 's#(^|/)target/#\1#' -e 'ta'
}

# record_copy <source label> <destination under --out>: redacts the copied file and adds its row
# (source, destination, sha256 after redaction, all redactions, e-mail redactions).
record_copy() {
  local counts sum
  counts="$(redact_file "${OUT}/${2}")"
  sum="$(sha256_of "${OUT}/${2}")"
  printf '%s\t%s\t%s\t%s\t%s\n' "$1" "$2" "$sum" "${counts% *}" "${counts#* }" >>"${WORK}/files.tsv"
}

# add_file <category> <repo-relative source>: copies, redacts and records one file (or records
# why it is excluded).
add_file() {
  local cat="$1" src="$2" rule dest
  rule="$(excluded_rule "$src")"
  if [[ -n "$rule" ]]; then
    printf '%s\t%s\n' "$src" "$rule" >>"${WORK}/excluded.tsv"
    return 0
  fi
  dest="${cat}/$(drop_target_segments "$(redact_path "$src")")"
  [[ ! -e "${OUT}/${dest}" ]] || die "two sources map to the same destination ${dest} (the second is ${src})"
  mkdir -p "$(dirname "${OUT}/${dest}")"
  cp "$src" "${OUT}/${dest}"
  record_copy "$src" "$dest"
}

# add_tree <category> <repo-relative dir>: every file under the directory (sorted).
add_tree() {
  local f
  while IFS= read -r f; do add_file "$1" "$f"; done < <(find "$2" \( -type f -o -type l \) | LC_ALL=C sort)
}

note_absent() { printf '%s: %s\n' "$1" "$2" >>"${WORK}/absent.txt"; } # note_absent <label> <what>

# gather_dirs <category> <label> <glob>...: every directory the globs match, or one "Absent" line.
gather_dirs() {
  local cat="$1" label="$2" g d n=0
  shift 2
  for g in "$@"; do
    for d in $g; do
      [[ -d "$d" && ! -L "$d" ]] || continue
      add_tree "$cat" "$d"
      n=$((n + 1))
    done
  done
  ((n > 0)) || note_absent "$label" "$*"
}

# gather_files <category> <label> <glob>...: every file the globs match, or one "Absent" line.
gather_files() {
  local cat="$1" label="$2" g f n=0
  shift 2
  for g in "$@"; do
    for f in $g; do
      [[ -e "$f" || -L "$f" ]] || continue
      add_file "$cat" "$f"
      n=$((n + 1))
    done
  done
  ((n > 0)) || note_absent "$label" "$*"
}

step "gather test reports"
gather_dirs test-reports "check.sh logs" target/check
gather_dirs test-reports "script test logs" target/script-tests
gather_dirs test-reports "smoke test evidence" target/smoke
gather_dirs test-reports "sbt test reports" target/test-reports 'modules/*/target/test-reports'

step "gather plan checksums and summaries"
gather_files plans "plan logs and plan records" 'target/plans/*/*.plan.log' 'target/plans/*/*.plan-record.json'
n=0
for f in target/plans/*/*.tfplan; do
  [[ -f "$f" && ! -L "$f" ]] || continue
  printf '%s\t%s\n' "$f" "$(sha256_of "$f")" >>"${WORK}/checksums.tsv"
  n=$((n + 1))
done
if ((n > 0)); then
  mkdir -p "${OUT}/plans"
  awk -F '\t' '{ print $2 "  " $1 }' "${WORK}/checksums.tsv" >"${WORK}/plan-checksums.txt"
  cp "${WORK}/plan-checksums.txt" "${OUT}/plans/plan-checksums.txt"
  record_copy "(generated: sha256 of each target/plans/*/*.tfplan)" "plans/plan-checksums.txt"
else
  note_absent "plan files (checksums)" "target/plans/*/*.tfplan"
fi

step "gather package manifests and image IDs"
gather_files package "package manifests" 'target/package/*/manifest.json' 'target/package/*/SHA256SUMS'
n=0
: >"${WORK}/image-ids.txt"
for f in target/package/*/manifest.json; do
  [[ -f "$f" ]] || continue
  jq -r '"\(.tag // "?")\t\(.image.reference // "?")\t\(.image.localImageId // "?")\t\(.image.platform // "?")"' "$f" >>"${WORK}/image-ids.txt" 2>/dev/null || true
  n=$((n + 1))
done
if ((n > 0)); then
  mkdir -p "${OUT}/package"
  cp "${WORK}/image-ids.txt" "${OUT}/package/image-ids.txt"
  record_copy "(generated: tag, image reference, local image ID, platform of each package manifest)" "package/image-ids.txt"
fi

step "gather deployment, rollback and cleanup records"
gather_dirs deployments "deployment records" 'target/deployments/*'
gather_dirs deployments "rollback records" 'target/rollbacks/*'
gather_dirs deployments "cleanup records" 'target/cleanup/*'

step "gather run manifests and experiment outputs"
gather_dirs runs "pipeline runs" 'build/bounded-run-report/*' 'build/bounded-spark-report/*'
gather_dirs runs "batch task runs" 'target/batch-tasks/*'
gather_dirs runs "experiment runs" target/experiments
for r in target/experiments/*/*/run-record.json; do
  [[ -f "$r" ]] || continue
  od="$(jq -r '.outputDir // empty' "$r" 2>/dev/null || true)"
  [[ -n "$od" && "$od" != target/* && "$od" != /* && "$od" != *..* ]] || continue
  if [[ -d "$od" ]]; then add_tree runs "$od"; else note_absent "experiment output (from ${r})" "$od"; fi
done
raw_excluded="$(grep -cF "	${EXPERIMENT_RAW_RULE}" "${WORK}/excluded.tsv" || true)"
((raw_excluded == 0)) || note "${raw_excluded} experiment raw file(s) not archived (target/experiments/**/raw-run-*); redact them with experiments/derive/redact_raw.py"

step "gather metric exports"
if ((${#METRICS[@]} == 0)); then
  note_absent "CloudWatch metric exports" "none given (--metrics <file>)"
fi
for f in ${METRICS[@]+"${METRICS[@]}"}; do
  # A file outside the repository is named by its basename only (an absolute path would show the
  # local user's home directory).
  src="$(cd "$(dirname "$f")" && pwd -P)/$(basename "$f")"
  if [[ "$src" == "${SC_REPO_ROOT}/"* ]]; then src="${src#"${SC_REPO_ROOT}/"}"; else src="(--metrics) $(basename "$f")"; fi
  rule="$(excluded_rule "$f")"
  if [[ -n "$rule" ]]; then
    printf '%s\t%s\n' "$src" "$rule" >>"${WORK}/excluded.tsv"
    continue
  fi
  dest="metrics/$(redact_path "$(basename "$f")")"
  [[ ! -e "${OUT}/${dest}" ]] || die "two --metrics files share the name $(basename "$f")"
  mkdir -p "${OUT}/metrics"
  cp "$f" "${OUT}/${dest}"
  record_copy "$src" "$dest"
done

step "record release metadata"
mkdir -p "${OUT}/release"
HEAD="$(head_sha)"
git status --porcelain --untracked-files=normal >"${OUT}/release/git-status.txt"
CHANGED="$(grep -c . "${OUT}/release/git-status.txt" || true)"
TREE="clean"
((CHANGED == 0)) || TREE="dirty"
SBT_VERSION="$(sed -n 's/^[[:space:]]*sbt\.version[[:space:]]*=[[:space:]]*//p' project/build.properties 2>/dev/null | tr -d '\r' | sed -n '1p' || true)"
JAVA_VERSION="$(java -version 2>&1 | sed -n '1p' | tr -d '\r' || true)"
TF_VERSION="$(terraform version -json 2>/dev/null | jq -r '.terraform_version // empty' 2>/dev/null || true)"
ARCHIVED_AT="$(date -u +%Y-%m-%dT%H:%M:%SZ)"
jq -n --arg head "$HEAD" --arg branch "$(git rev-parse --abbrev-ref HEAD)" --arg tree "$TREE" --argjson changed "$CHANGED" \
  --arg at "$ARCHIVED_AT" --arg bash "$BASH_VERSION" --arg git "$(git --version)" --arg jq "$(jq --version)" \
  --arg perl "$(perl -e 'print $^V')" --arg java "$JAVA_VERSION" --arg sbt "$SBT_VERSION" --arg tf "$TF_VERSION" \
  '{schema: "evidence-release-v1", headSha: $head, branch: $branch, tree: $tree, changedPaths: $changed, archivedAt: $at,
    tools: {bash: $bash, git: $git, jq: $jq, perl: $perl, java: (if $java == "" then null else $java end),
            sbt: (if $sbt == "" then null else $sbt end), terraform: (if $tf == "" then null else $tf end)},
    archivedBy: "scripts/archive-evidence.sh"}' >"${OUT}/release/release.json"
for f in release/release.json release/git-status.txt; do
  record_copy "(generated)" "$f"
done
ok "HEAD ${HEAD}; tree ${TREE} (${CHANGED} changed path(s))"

step "write INDEX.md and SHA256SUMS"
FILES="$(grep -c . "${WORK}/files.tsv" || true)"
REDACTIONS="$(awk -F '\t' '{ s += $4 } END { print s + 0 }' "${WORK}/files.tsv")"
EMAILS="$(awk -F '\t' '{ s += $5 } END { print s + 0 }' "${WORK}/files.tsv")"
{
  echo "# Evidence archive"
  echo
  echo "- Created (UTC): ${ARCHIVED_AT}, by scripts/archive-evidence.sh"
  echo "- Repository HEAD: ${HEAD}; tree ${TREE} (${CHANGED} changed path(s); release/git-status.txt)"
  echo "- Files: ${FILES}; redactions: ${REDACTIONS}, of which e-mail addresses: ${EMAILS} (12-digit account IDs other than 127311923021 and 111122223333 -> <ACCOUNT-ID>; AROA, AIDA, AKIA, ASIA IDs -> <prefix><REDACTED>; e-mail addresses -> <EMAIL>)"
  echo "- Experiment raw output (target/experiments/**/raw-run-*/): not archived (listed under Excluded); its committed form is made by experiments/derive/redact_raw.py (rule experiment-redact/1)"
  echo "- Check: \`cd <this directory> && shasum -a 256 -c SHA256SUMS\`"
  echo
  echo "## Files"
  echo
  echo "| Source | Destination | sha256 (after redaction) | Redactions | E-mail redactions |"
  echo "|---|---|---|---|---|"
  awk -F '\t' '{ printf "| %s | %s | %s | %s | %s |\n", $1, $2, $3, $4, $5 }' "${WORK}/files.tsv"
  echo
  echo "## Checksum only (not copied)"
  echo
  if [[ -s "${WORK}/checksums.tsv" ]]; then
    echo "| Plan file | sha256 |"
    echo "|---|---|"
    awk -F '\t' '{ printf "| %s | %s |\n", $1, $2 }' "${WORK}/checksums.tsv"
  else
    echo "none"
  fi
  echo
  echo "## Absent"
  echo
  if [[ -s "${WORK}/absent.txt" ]]; then sed 's/^/- /' "${WORK}/absent.txt"; else echo "none"; fi
  echo
  echo "## Excluded (never copied)"
  echo
  if [[ -s "${WORK}/excluded.tsv" ]]; then
    echo "| Source | Rule |"
    echo "|---|---|"
    awk -F '\t' '{ printf "| %s | %s |\n", $1, $2 }' "${WORK}/excluded.tsv"
  else
    echo "none"
  fi
} >"${OUT}/INDEX.md"
redact_file "${OUT}/INDEX.md" >/dev/null
# Every file but the top-level SHA256SUMS itself; a gathered SHA256SUMS deeper in the tree (for
# example package/package/<tag>/SHA256SUMS) is listed too (Phase 14 final review; P15-WO-06).
(cd "$OUT" && find . -type f ! -path ./SHA256SUMS | sed 's#^\./##' | LC_ALL=C sort | while IFS= read -r f; do
  printf '%s  %s\n' "$(sha256_of "$f")" "$f"
done) >"${WORK}/SHA256SUMS"
mv "${WORK}/SHA256SUMS" "${OUT}/SHA256SUMS"
if [[ -n "$OUT_REL" ]]; then
  find "${SC_REPO_ROOT}/${OUT_REL}" -type f | sed "s#^${SC_REPO_ROOT}/##" >"${WORK}/archive-files.txt"
  ci_rc=0
  git -C "$SC_REPO_ROOT" check-ignore --no-index --stdin <"${WORK}/archive-files.txt" >"${WORK}/ignored.txt" || ci_rc=$?
  ((ci_rc == 0 || ci_rc == 1)) ||
    die "git check-ignore failed (exit ${ci_rc}) on the archive's files; cannot tell whether they could be committed; the archive is in ${OUT}"
  if ((ci_rc == 0)) || [[ -s "${WORK}/ignored.txt" ]]; then
    head -n 20 "${WORK}/ignored.txt" >&2
    die "$(grep -c . "${WORK}/ignored.txt") file(s) of the archive are gitignored (above) and would not be committed; the archive is in ${OUT}"
  fi
fi
ok "${FILES} file(s), ${REDACTIONS} redaction(s) (${EMAILS} e-mail); $(grep -c . "${WORK}/absent.txt" || true) absent item(s); $(grep -c . "${WORK}/excluded.tsv" || true) excluded file(s); ${OUT}/INDEX.md and SHA256SUMS"

if [[ -n "$UPLOAD" ]]; then
  step "upload to ${UPLOAD} (profile ${PROFILE})"
  bucket="${UPLOAD#s3://}"
  bucket="${bucket%%/*}"
  prefix="${UPLOAD#s3://"${bucket}"/}"
  existing="$(timeout --foreground -k "$SC_TIMEOUT_KILL_AFTER" "$SC_AWS_CALL_TIMEOUT" aws --profile "$PROFILE" s3api list-objects-v2 --bucket "$bucket" \
    --prefix "$prefix" --max-keys 1 --query KeyCount --output text 2>/dev/null)" || {
    echo "::fail:: cannot list ${UPLOAD} (no permission, no credentials, no such bucket, or timed out; CLI error not shown); the local archive is complete" >&2
    exit 3
  }
  if ! [[ "$existing" =~ ^[0-9]+$ && "$existing" == 0 ]]; then
    echo "::fail:: ${UPLOAD} already holds objects (or the listing was unreadable: '${existing}'); evidence is never overwritten; the local archive is complete" >&2
    exit 3
  fi
  timeout --foreground -k "$SC_TIMEOUT_KILL_AFTER" 1800 aws --profile "$PROFILE" s3 cp --recursive "${OUT}/" "$UPLOAD" --only-show-errors || {
    echo "::fail:: upload to ${UPLOAD} failed or timed out (not retried); the local archive is complete" >&2
    exit 3
  }
  ok "uploaded to ${UPLOAD}"
fi
ok "evidence archived in ${OUT}"
