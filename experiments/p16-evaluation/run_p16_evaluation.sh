#!/usr/bin/env bash
# experiments/p16-evaluation/run_p16_evaluation.sh - the command of the experiment p16-evaluation
# (experiments/p16-evaluation/p16-evaluation.manifest.json). Owner: experiment-engineer (P16-WO-01;
# run once in WO-03, only by scripts/run-experiment.sh --execute after the human's record
# docs/agent-runs/phase-16/human-gate-experiment-p16-evaluation.md).
#
# Offline: no AWS call, no model call, no network (sbt resolves from the local cache; AWS_*
# variables are removed). Groups 1-7 of the README Phase 16 work order EXCEPT the held-out ER run
# (experiment p16-er-held-out). Every step runs once, in order, writes only below
# $SC_EXPERIMENT_OUTPUT_DIR (the fresh clone goes to its own new target/ directory), and is
# recorded in steps.jsonl with UTC start, end and exit code. A failed step is recorded and the
# remaining steps still run (failed runs are kept and labelled); the exit code is 1 when any step
# failed. counters.json reports totalQueries 0 (no query and no model call is made).
#
# Usage (by scripts/run-experiment.sh only):
#   experiments/p16-evaluation/run_p16_evaluation.sh --suite experiments/p16-evaluation/suite.json --suite-sha256 <hex> [--only replays]
#     --only replays  (experiment p16-replay, P16-WO-03b) only the replay-<n> and determinism-replay-<n>
#                     steps, same commands
set -uo pipefail
export LC_ALL=C PYTHONDONTWRITEBYTECODE=1
for v in $(env | sed -n 's/^\(AWS_[A-Za-z0-9_]*\)=.*/\1/p'); do unset "$v"; done

here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"
repo="$(cd "$here/../.." && pwd -P)"
die() { echo "::error:: $*" >&2; exit 2; }
suite="" suite_sha="" only="all"
while [[ $# -gt 0 ]]; do
  case "$1" in
    --suite) [[ $# -ge 2 ]] || die "--suite needs a value"; suite="$2"; shift 2 ;;
    --suite-sha256) [[ $# -ge 2 ]] || die "--suite-sha256 needs a value"; suite_sha="$2"; shift 2 ;;
    --only) [[ $# -ge 2 && "$2" == replays ]] || die "--only takes one value: replays"; only="$2"; shift 2 ;;
    *) die "unknown argument: $1" ;;
  esac
done
[[ -n "$suite" && "$suite_sha" =~ ^[0-9a-f]{64}$ ]] || die "--suite and a 64-hex --suite-sha256 are required"
OUT="${SC_EXPERIMENT_OUTPUT_DIR:-}"
[[ -n "$OUT" && -d "$OUT" ]] || die "SC_EXPERIMENT_OUTPUT_DIR is not an existing directory (run through scripts/run-experiment.sh)"
[[ -z "$(ls -A "$OUT")" ]] || die "the output directory is not empty"
cd "$repo"
got="$(shasum -a 256 "$suite" | cut -d' ' -f1)"
[[ "$got" == "$suite_sha" ]] || die "suite definitions sha256 $got differs from the approved $suite_sha"
out_rel="${OUT#"$repo/"}"
[[ "$out_rel" == target/* ]] || die "the output directory must be under target/ (got $out_rel)"
head_sha="$(git rev-parse HEAD)"
stamp="$(date -u +%Y%m%dT%H%M%SZ)"
clone="$repo/target/p16-fresh-clone-$stamp"
mkdir -p "$OUT/logs"
failed=0

step() { # name, command...
  local name="$1"; shift
  local t0 t1 rc
  t0="$(date -u +%Y-%m-%dT%H:%M:%SZ)"
  echo "::step:: $name ($t0)"
  "$@" > "$OUT/logs/$name.stdout" 2> "$OUT/logs/$name.stderr"; rc=$?
  t1="$(date -u +%Y-%m-%dT%H:%M:%SZ)"
  printf '{"step":"%s","startedAtUtc":"%s","endedAtUtc":"%s","exit":%d}\n' "$name" "$t0" "$t1" "$rc" >> "$OUT/steps.jsonl"
  if [[ "$rc" -ne 0 ]]; then failed=1; echo "::fail:: $name exit $rc"; else echo "::ok:: $name"; fi
  return 0
}
py() { python3 -I "$@"; }

if [[ "$only" == all ]]; then
step verify-inputs py "$here/run_suite.py" verify-inputs --manifest "$suite"
step suite-run-01 py "$here/run_suite.py" run --manifest "$suite" --suite-sha256 "$suite_sha" --out "$OUT/suite-run-01"
step suite-run-02 py "$here/run_suite.py" run --manifest "$suite" --suite-sha256 "$suite_sha" --out "$OUT/suite-run-02"
step suite-rerun-compare py "$here/determinism_compare.py" tree --a "$OUT/suite-run-01" --b "$OUT/suite-run-02" --out "$OUT/suite-rerun-compare"
fi
step replay-1 "$here/replay_local_10k.sh" --out-root "$out_rel/replay-1"
step determinism-replay-1 py "$here/determinism_compare.py" replay --manifest "$suite" --replay "$OUT/replay-1" --out "$OUT/determinism-replay-1"
step replay-2 "$here/replay_local_10k.sh" --out-root "$out_rel/replay-2"
step determinism-replay-2 py "$here/determinism_compare.py" replay --manifest "$suite" --replay "$OUT/replay-2" --out "$OUT/determinism-replay-2"
if [[ "$only" == replays ]]; then
clone=""
else
step derive-regenerate py "$repo/experiments/derive/derive_all.py" --list experiments/derive/final-runs.json --out "$OUT/derived-regenerated"
step derive-regenerated-compare py "$here/determinism_compare.py" tree --a "$OUT/derived-regenerated" \
  --b docs/agent-runs/phase-15/verification/derived --out "$OUT/derive-regenerated-compare"
step fresh-clone git clone --no-hardlinks --quiet "$repo" "$clone"
step fresh-clone-checkout git -C "$clone" -c advice.detachedHead=false checkout --quiet "$head_sha"
step fresh-clone-sbt-clean-check bash -c 'cd "$1" && sbt -batch -no-colors clean check' _ "$clone"
step fresh-clone-check-sh bash -c 'cd "$1" && scripts/check.sh' _ "$clone"
fi

printf '{"schema":"experiment-counters-v1","totalQueries":0,"unit":"none: offline suite, no query and no model call"}\n' > "$OUT/counters.json"
printf '{"schema":"p16-evaluation-run/1","only":"%s","commitSha":"%s","suite":"%s","suiteSha256":"%s","freshClone":"%s","status":"%s","awsCalls":"none","modelCalls":"none"}\n' \
  "$only" "$head_sha" "$suite" "$suite_sha" "$([[ -n "$clone" ]] && echo "${clone#"$repo/"}" || echo "not run")" "$([[ $failed -eq 0 ]] && echo SUCCEEDED || echo FAILED)" > "$OUT/run.json"
# a failing shasum: exit 1 (the runner records FAILED), SHA256SUMS.partial and no SHA256SUMS
if ! (cd "$OUT" && find . -type f ! -name SHA256SUMS ! -path ./SHA256SUMS.partial | LC_ALL=C sort | while IFS= read -r f; do shasum -a 256 "$f" || exit 1; done > SHA256SUMS.partial && mv SHA256SUMS.partial SHA256SUMS); then
  failed=1; echo "::error:: a shasum failed; $out_rel is NOT sealed" >&2
fi
chmod -R a-w "$OUT"
echo "::done:: ${SC_EXPERIMENT_ID:-p16-evaluation} $([[ $failed -eq 0 ]] && echo SUCCEEDED || echo FAILED); $out_rel"
exit "$failed"
