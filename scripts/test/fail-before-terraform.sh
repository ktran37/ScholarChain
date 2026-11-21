#!/usr/bin/env bash
# fail-before-terraform.sh - fail-before evidence for the offline Terraform tests (owner:
# infra-engineer; Phase 13 rule 3; P13B-R3-02). Runs the CURRENT tests/*.tftest.hcl of each tested
# directory against a BASE copy of the configuration and against the current configuration, and
# lists every run's result in each. A run that fails or cannot run on the base and passes now is a
# test that the change under review makes pass.
#
# Variants (each a fresh copy of infra/terraform in a temporary directory; nothing under infra/ is
# written, no state is kept):
#   now            the current infra/terraform
#   base           the whole BASE infra/terraform, with the tested directory's current tests/ copied in
#   only:<dir>     the current infra/terraform with only <dir>'s non-test files taken from the BASE
#                  (isolates one module's change); runs <dir>'s own tests (when it has a tests/
#                  directory) and the envs/course tests (every module is used by the course root)
#
# Usage: scripts/test/fail-before-terraform.sh --log-dir <dir> (--base-rev <git rev> | --base-tar <tar>)
#          [--only <dir>]...
#   --base-rev   the base is <git rev>'s infra/terraform (git archive; read-only)
#   --base-tar   the base is the infra/terraform inside this tar file (for example a copy of the
#                working tree taken before a repair)
#   --only       the directories (relative to infra/terraform) for the only:<dir> variants
#   --split      run every run block in a test file of its own (the file's mock providers, overrides
#                and variables, then that one run): terraform test skips the rest of a file after a
#                failed run, so without --split a later run shows "skip", not its own result. Runs
#                that need an earlier run's state (image_tag_change) do not pass split; only runs
#                that pass split in "now" are compared
#   --log-dir    one terraform test log per variant and directory; results.tsv
#                (variant, dir, test file, run, status); summary.txt
# Exit codes: 0 every run passes in "now" (with --split: always, see above); 1 otherwise; 2 usage error. Offline: terraform init
# -backend=false -plugin-dir (the provider that terraform init installed in envs/course), terraform
# test with the mock providers the test files declare. No AWS call, no network, no sbt.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd -P)"
PLUGINS="${ROOT}/infra/terraform/envs/course/.terraform/providers"
TESTED_DIRS=(envs/course modules/runtime modules/dynamodb modules/embedding-worker modules/batch-runner modules/identity modules/observability modules/workflow)

LOG_DIR="" BASE_REV="" BASE_TAR="" SPLIT=0
ONLY=()
usage() { sed -n '2,/^set -euo pipefail/p' "${BASH_SOURCE[0]}" | sed '$d' | sed 's/^# \{0,1\}//'; }
while [[ $# -gt 0 ]]; do
  case "$1" in
    --log-dir) LOG_DIR="${2:-}"; shift 2 ;;
    --base-rev) BASE_REV="${2:-}"; shift 2 ;;
    --base-tar) BASE_TAR="${2:-}"; shift 2 ;;
    --only) ONLY+=("${2:-}"); shift 2 ;;
    --split) SPLIT=1; shift ;;
    -h | --help) usage; exit 0 ;;
    *) echo "unknown argument: $1" >&2; exit 2 ;;
  esac
done
[[ -n "$LOG_DIR" ]] || { echo "--log-dir is required" >&2; exit 2; }
[[ -n "$BASE_REV" || -n "$BASE_TAR" ]] && [[ -z "$BASE_REV" || -z "$BASE_TAR" ]] ||
  { echo "give exactly one of --base-rev and --base-tar" >&2; exit 2; }
[[ -d "${PLUGINS}/registry.terraform.io/hashicorp/aws" ]] ||
  { echo "FAIL: no local provider at ${PLUGINS}; run terraform init in infra/terraform/envs/course first" >&2; exit 1; }
for d in "${ONLY[@]+"${ONLY[@]}"}"; do
  [[ "$d" =~ ^(envs|modules)/[a-z0-9-]+$ && -d "${ROOT}/infra/terraform/${d}" ]] || { echo "--only: not a directory under infra/terraform: ${d}" >&2; exit 2; }
done
mkdir -p "$LOG_DIR"
LOG_DIR="$(cd "$LOG_DIR" && pwd -P)"

T="$(cd "$(mktemp -d)" && pwd -P)"
trap 'rm -rf "$T"' EXIT
RESULTS="${LOG_DIR}/results.tsv"
SUMMARY="${LOG_DIR}/summary.txt"
printf 'variant\tdir\tfile\trun\tstatus\n' >"$RESULTS"
: >"$SUMMARY"
say() { echo "$*" | tee -a "$SUMMARY"; }

# copy_tree <from infra/terraform dir> <to infra/terraform dir>: no .terraform, lock file or state.
copy_tree() {
  mkdir -p "$2"
  (cd "$1" && tar --exclude .terraform --exclude .terraform.lock.hcl --exclude 'terraform.tfstate*' -cf - .) | (cd "$2" && tar -xf -)
}

mkdir -p "${T}/base-src"
if [[ -n "$BASE_REV" ]]; then
  BASE_ID="$(git -C "$ROOT" rev-parse --verify "${BASE_REV}^{commit}")"
  git -C "$ROOT" archive --format=tar "$BASE_ID" infra/terraform | tar -xf - -C "${T}/base-src"
  BASE_DESC="git ${BASE_ID}"
else
  [[ -f "$BASE_TAR" ]] || { echo "--base-tar: no such file: ${BASE_TAR}" >&2; exit 2; }
  tar -xf "$BASE_TAR" -C "${T}/base-src" infra/terraform
  BASE_DESC="tar $(basename "$BASE_TAR") sha256 $(shasum -a 256 "$BASE_TAR" | cut -d' ' -f1)"
fi
BASE="${T}/base-src/infra/terraform"
say "fail-before-terraform: base = ${BASE_DESC}; now = working tree of ${ROOT}/infra/terraform; split = ${SPLIT}; $(terraform version | head -n 1)"

# split_tests <tests dir>: <stem>.tftest.hcl -> <stem>--NNN.tftest.hcl, one per top-level run block,
# each with every non-run line of the file (mock_provider, override_resource, variables, comments).
# Relies on terraform fmt layout: a run block starts with `run "<name>" {` and ends with `}` in
# column 1.
split_tests() {
  local f stem
  for f in "$1"/*.tftest.hcl; do
    stem="${f%.tftest.hcl}"
    awk -v out="$stem" '
      { line[NR] = $0 }
      END {
        inrun = 0; n = 0; pre = ""
        for (i = 1; i <= NR; i++) {
          l = line[i]
          if (!inrun && l ~ /^run "[^"]+" \{$/) { inrun = 1; n++; body[n] = l; continue }
          if (inrun) { body[n] = body[n] "\n" l; if (l == "}") inrun = 0; continue }
          pre = pre l "\n"
        }
        for (r = 1; r <= n; r++) {
          fn = sprintf("%s--%03d.tftest.hcl", out, r)
          printf "%s%s\n", pre, body[r] >fn
          close(fn)
        }
      }' "$f"
    rm -f "$f"
  done
}

# run_tests <variant> <tree> <dir>: terraform test in <tree>/<dir>; records each run's status.
run_tests() {
  local variant="$1" tree="$2" d="$3" log rc=0 file="" line name status
  log="${LOG_DIR}/$(printf '%s' "${variant}__${d}" | tr '/:' '__').log"
  ((SPLIT == 0)) || split_tests "${tree}/${d}/tests"
  if ! terraform -chdir="${tree}/${d}" init -input=false -no-color -backend=false "-plugin-dir=${PLUGINS}" >"${log}" 2>&1; then
    printf '%s\t%s\t%s\t%s\t%s\n' "$variant" "$d" "-" "-" "init-error" >>"$RESULTS"
    return 0
  fi
  local args=(test -no-color)
  [[ "$d" != envs/course ]] || args+=(-var-file=course.tfvars)
  terraform -chdir="${tree}/${d}" "${args[@]}" >>"${log}" 2>&1 || rc=$?
  while IFS= read -r line; do
    if [[ "$line" =~ ^(tests/[^ ]+)\.tftest\.hcl\.\.\.\ in\ progress$ ]]; then
      file="${BASH_REMATCH[1]}"
      file="${file%--[0-9][0-9][0-9]}.tftest.hcl" # a split file reports as its original
    elif [[ "$line" =~ ^\ \ run\ \"([^\"]+)\"\.\.\.\ ([a-z]+)$ ]]; then
      name="${BASH_REMATCH[1]}" status="${BASH_REMATCH[2]}"
      printf '%s\t%s\t%s\t%s\t%s\n' "$variant" "$d" "${file:--}" "$name" "$status" >>"$RESULTS"
    fi
  done <"$log"
  # A configuration error stops terraform test before any run is listed.
  if ((rc != 0)) && ! awk -F'\t' -v v="$variant" -v d="$d" '$1 == v && $2 == d { f = 1 } END { exit !f }' "$RESULTS"; then
    printf '%s\t%s\t%s\t%s\t%s\n' "$variant" "$d" "-" "-" "test-error" >>"$RESULTS"
  fi
}

# now
copy_tree "${ROOT}/infra/terraform" "${T}/now"
for d in "${TESTED_DIRS[@]}"; do run_tests now "${T}/now" "$d"; done

# base: the whole base, with the current tests of the tested directory
for d in "${TESTED_DIRS[@]}"; do
  rm -rf "${T}/b"
  copy_tree "$BASE" "${T}/b"
  rm -rf "${T}/b/${d}/tests"
  mkdir -p "${T}/b/${d}"
  cp -R "${ROOT}/infra/terraform/${d}/tests" "${T}/b/${d}/tests"
  run_tests base "${T}/b" "$d"
done

# only:<dir>: the current tree with <dir>'s non-test files from the base
for m in "${ONLY[@]+"${ONLY[@]}"}"; do
  rm -rf "${T}/o"
  copy_tree "${ROOT}/infra/terraform" "${T}/o"
  find "${T}/o/${m}" -mindepth 1 -maxdepth 1 ! -name tests -exec rm -rf {} +
  if [[ -d "${BASE}/${m}" ]]; then
    (cd "${BASE}/${m}" && tar --exclude ./tests --exclude tests --exclude .terraform --exclude .terraform.lock.hcl -cf - .) | (cd "${T}/o/${m}" && tar -xf -)
  fi
  dirs=()
  [[ ! -d "${ROOT}/infra/terraform/${m}/tests" ]] || dirs+=("$m")
  [[ "$m" == envs/course ]] || dirs+=(envs/course)
  for d in "${dirs[@]}"; do run_tests "only:${m}" "${T}/o" "$d"; done
done

# Summary: per variant, the runs that pass now and do not pass in the variant.
now_failed="$(awk -F'\t' 'NR > 1 && $1 == "now" && $5 != "pass"' "$RESULTS")"
say "now: $(awk -F'\t' 'NR > 1 && $1 == "now" && $5 == "pass"' "$RESULTS" | wc -l | tr -d ' ') runs pass; not passing: $(printf '%s' "$now_failed" | grep -c . || true)"
[[ -z "$now_failed" ]] || say "$now_failed"
((SPLIT == 0)) || say "(split: a run that needs an earlier run's state, as in image_tag_change, is expected not to pass here and is left out of the comparisons)"
for v in base $(for m in "${ONLY[@]+"${ONLY[@]}"}"; do echo "only:${m}"; done); do
  say ""
  say "== variant ${v}: runs that pass now and do not pass in ${v} (status in ${v}; 'absent' = the run was not reached or not listed)"
  awk -F'\t' -v v="$v" '
    NR == 1 { next }
    $1 == "now" && $5 == "pass" { now[$2 "\t" $3 "\t" $4] = 1; order[++n] = $2 "\t" $3 "\t" $4 }
    $1 == v { got[$2 "\t" $3 "\t" $4] = $5; dirs[$2] = 1; if ($4 == "-") direrr[$2] = $5 }
    END {
      fails = 0
      for (i = 1; i <= n; i++) {
        k = order[i]; split(k, p, "\t")
        if (!(p[1] in dirs)) continue
        s = (k in got) ? got[k] : ((p[1] in direrr) ? direrr[p[1]] : "absent")
        if (s != "pass") { printf "  FAILS-BEFORE  %s  %s  %s  (%s)\n", p[1], p[2], p[3], s; fails++ }
      }
      printf "  total: %d run(s) pass now and not in %s\n", fails, v
    }' "$RESULTS" | tee -a "$SUMMARY"
done
say ""
say "logs and results.tsv in ${LOG_DIR}"
[[ -z "$now_failed" || "$SPLIT" == 1 ]]
