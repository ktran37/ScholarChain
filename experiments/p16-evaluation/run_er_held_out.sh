#!/usr/bin/env bash
# experiments/p16-evaluation/run_er_held_out.sh - the command of the experiment p16-er-held-out
# (experiments/p16-evaluation/p16-er-held-out.manifest.json): the ONE held-out evaluation on the
# FROZEN split /7 (114 HELD_OUT pairs) with the D2b LLM path. Owner: experiment-engineer
# (P16-WO-01 round 2). Run only by scripts/run-experiment.sh --execute, by the HUMAN in their own
# terminal: the entry reads the Anthropic key from AWS Secrets Manager with the human's credentials.
# experiment-engineer runs the dry run, then collects (er_summary.py --held-out-report) and freezes.
#
# The entry (P16-WO-01b entity-resolution-engineer, P16-WO-01d service-engineer) is ONE command:
# the resolver run on the gold review queue AND the single held-out evaluation. Plain
# `evaluate-held-out` must NOT run as well. This wrapper builds exactly:
#   sbt -batch "set ThisBuild / bgCopyClasspath := false"
#     "services/runMain org.scholarchain.services.er.HeldOutLlmEvaluationMain evaluate-held-out-llm
#     --queue modules/entity-resolution/review-queue/review-queue.jsonl
#     --labels docs/agent-runs/phase-05/verification/rule2-evaluation/combined-labels-283.csv
#     --rule2-labels docs/agent-runs/phase-05/verification/rule2-evaluation/rule2-labels-approved.csv
#     --split-manifest docs/agent-runs/phase-13b/verification/split-manifest-v7.json
#     --approval-record docs/agent-runs/phase-13b/human-gate-er-split-v7.md
#     --evaluation-approval-record docs/agent-runs/phase-16/human-gate-experiment-p16-er-held-out.md
#     --out-dir <outputDir>/held-out"
#
# Refuses (exit 2, nothing run) when: SC_EXPERIMENT_OUTPUT_DIR is not an existing empty directory
# under target/; <outputDir>/held-out exists; the once-only claim
# docs/agent-runs/phase-16/verification/er-held-out-llm/run-claim.json exists; another sbt runs;
# SC_EXPERIMENT_MAX_TOTAL_QUERIES is not 114; ANY SCHOLARCHAIN_* variable is already set (the
# wrapper sets the entry's allowlist itself, see check_env and build_env below); AWS_PROFILE or
# AWS_ACCESS_KEY_ID is unset (the human exports short-lived environment values with
# `aws configure export-credentials --profile <own apply profile> --format env`, see below); any
# AWS_ENDPOINT_URL* variable is set; held_out_env.py refuses (a source disagrees).
# Before the run it writes held-out-env.json (rule p16-held-out-env/2: the key-store NAME and the
# ten non-secret NAME=VALUE lines, the sources' sha256); never a key or an access value.
# The entry runs under `env` with exactly the ten allowlisted SCHOLARCHAIN_* values added.
# It prints variable NAMES only (the --print-env values are non-secret: model IDs, limits, the
# region and the key-store NAME), never a key value.
#
# After the run (never retried): sbt.stdout and sbt.stderr; held-out-run.json with the entry's exit
# code (the summary line's exitCode, since sbt runMain is not forked; else sbt's own exit code),
# the summary line `held_out_llm_evaluation_run` (the last such line of stderr, then stdout),
# the report's inputs.llmEvaluation.providerCalls, and the claim file's sha256; counters.json with
# totalQueries = counters.modelCallsStarted of the summary line (written only when recorded: a
# missing count is never 0, so the runner reports QUERY_BOUND_UNVERIFIED); SHA256SUMS; read-only.
# Exit: the entry's exit code (0 written; 1 refused; 2 usage or input; 3 config; 4 dependency;
# 8 internal), or 2 when this wrapper refuses.
#
#   experiments/p16-evaluation/run_er_held_out.sh [--print-command | --print-env]
#     --print-command  print the argv that would run and exit 0 (no check of the environment,
#                      nothing run, nothing written)
#     --print-env      print the ten SCHOLARCHAIN_* NAME=VALUE lines the entry would get and exit 0
set -uo pipefail
export LC_ALL=C

here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"
repo="$(cd "$here/../.." && pwd -P)"
die() { echo "::error:: $*" >&2; exit 2; }
CLAIM="docs/agent-runs/phase-16/verification/er-held-out-llm/run-claim.json"
RECORD="docs/agent-runs/phase-16/human-gate-experiment-p16-er-held-out.md"
MAX_CALLS=114

print=0 print_env=0
while [[ $# -gt 0 ]]; do
  case "$1" in
    --print-command) print=1; shift ;;
    --print-env) print_env=1; shift ;;
    *) die "unknown argument: $1" ;;
  esac
done

# The entry's environment (follow-up of WO-01d round 2): HeldOutLlmEvaluationMain refuses (exit 3)
# any SCHOLARCHAIN_* outside its allowlist, so the wrapper refuses any SCHOLARCHAIN_* it inherits
# (names only) and sets exactly the allowlist, derived by held_out_env.py from the frozen config and
# course.tfvars (fail closed on a disagreement). None of these values is a key: the key is read by
# the entry from Secrets Manager with the human's exported short-lived environment values.
check_env() {
  local preset
  preset="$(env | sed -n 's/^\(SCHOLARCHAIN_[A-Za-z0-9_]*\)=.*/\1/p' | LC_ALL=C sort | tr '\n' ' ')"
  [[ -z "$preset" ]] || die "SCHOLARCHAIN_* variable(s) set in the environment: ${preset}(names only); unset them, the wrapper sets the allowlist itself"
}
ENVS=()
build_env() {
  local lines
  lines="$(python3 -I "$here/held_out_env.py")" || die "the held-out environment could not be derived (held_out_env.py refused)"
  ENVS=()
  while IFS= read -r l; do [[ -n "$l" ]] && ENVS+=("$l"); done <<< "$lines"
  [[ "${#ENVS[@]}" == 10 ]] || die "expected 10 allowlisted variables, got ${#ENVS[@]}"
}
if [[ "$print_env" == 1 ]]; then
  build_env
  printf '%s\n' "${ENVS[@]}"
  exit 0
fi

entry_argv() { # $1 = repository-relative --out-dir
  # review A finding 1: the setting comes first; without it sbt runs from target/bg-jobs/... and the
  # entry's approval-root anchor refuses (orchestrator measurement: exit 1 without, exit 0 with)
  printf '%s\n' sbt -batch "set ThisBuild / bgCopyClasspath := false" "services/runMain org.scholarchain.services.er.HeldOutLlmEvaluationMain evaluate-held-out-llm --queue modules/entity-resolution/review-queue/review-queue.jsonl --labels docs/agent-runs/phase-05/verification/rule2-evaluation/combined-labels-283.csv --rule2-labels docs/agent-runs/phase-05/verification/rule2-evaluation/rule2-labels-approved.csv --split-manifest docs/agent-runs/phase-13b/verification/split-manifest-v7.json --approval-record docs/agent-runs/phase-13b/human-gate-er-split-v7.md --evaluation-approval-record ${RECORD} --out-dir $1"
}
if [[ "$print" == 1 ]]; then
  entry_argv "target/experiments/p16-er-held-out/raw-run-01/held-out"
  exit 0
fi

OUT="${SC_EXPERIMENT_OUTPUT_DIR:-}"
[[ -n "$OUT" && -d "$OUT" && ! -L "$OUT" ]] || die "SC_EXPERIMENT_OUTPUT_DIR is not an existing directory (run through scripts/run-experiment.sh)"
[[ -z "$(ls -A "$OUT")" ]] || die "the output directory is not empty"
out_rel="${OUT#"$repo/"}"
[[ "$out_rel" == target/* && "$out_rel" != *..* ]] || die "the output directory must be under target/ (got a path outside)"
cd "$repo"
held="$out_rel/held-out"
[[ ! -e "$held" ]] || die "$held exists; the entry writes a new directory only"
[[ ! -e "$CLAIM" ]] || die "the once-only claim $CLAIM exists: the held-out evaluation already ran (Phase 13b H1); refused"
[[ "${SC_EXPERIMENT_MAX_TOTAL_QUERIES:-}" == "$MAX_CALLS" ]] || die "SC_EXPERIMENT_MAX_TOTAL_QUERIES must be $MAX_CALLS (the manifest's model-call bound)"
check_env
[[ -n "${AWS_PROFILE:-}" ]] || die "AWS_PROFILE is unset or empty (the human's own apply profile)"
# Review C finding 1: the Java SDK of this build has no sts, sso or signin module, so it cannot
# resolve an assume-role or `aws login` profile; the human exports short-lived environment values
# (aws configure export-credentials --profile <own apply profile> --format env) from a principal
# allowed secretsmanager:GetSecretValue on scholarchain-course/anthropic (ScholarChainReadOnly is
# not). Environment values take precedence over AWS_PROFILE. Checked by NAME only; never printed.
[[ -n "${AWS_ACCESS_KEY_ID:-}" ]] || die "AWS_ACCESS_KEY_ID is unset or empty: export the short-lived environment values first (aws configure export-credentials --profile <own apply profile> --format env)"
# Review C finding 3: no inherited endpoint override (names only)
endpoint_vars="$(env | sed -n 's/^\(AWS_ENDPOINT_URL[A-Za-z0-9_]*\)=.*/\1/p' | LC_ALL=C sort | tr '\n' ' ')"
[[ -z "$endpoint_vars" ]] || die "endpoint override variable(s) set: ${endpoint_vars}(names only); unset them"
if pgrep -f sbt-launch >/dev/null 2>&1; then die "another sbt is running; wait for it"; fi
build_env
# Review C finding 5: provenance of the environment, written before the run (non-secret values only)
python3 -I "$here/held_out_env.py" --provenance > "$OUT/held-out-env.json" || die "could not write the environment provenance"

ARGV=()
while IFS= read -r a; do ARGV+=("$a"); done < <(entry_argv "$held")
started="$(date -u +%Y-%m-%dT%H:%M:%SZ)"
echo "::step:: held-out LLM evaluation (once; started $started; SCHOLARCHAIN_* names set: ${#ENVS[@]})"
env "${ENVS[@]}" "${ARGV[@]}" > "$OUT/sbt.stdout" 2> "$OUT/sbt.stderr" < /dev/null
sbt_rc=$?
ended="$(date -u +%Y-%m-%dT%H:%M:%SZ)"

python3 -I - "$OUT" "$held" "$CLAIM" "$sbt_rc" "$started" "$ended" "$MAX_CALLS" <<'PY'
import hashlib, json, os, sys
out, held, claim, sbt_rc, started, ended, cap = sys.argv[1], sys.argv[2], sys.argv[3], int(sys.argv[4]), sys.argv[5], sys.argv[6], int(sys.argv[7])
def sha(p):
    with open(p, "rb") as fh:
        return hashlib.sha256(fh.read()).hexdigest()
summary, src = None, None
for name in ("sbt.stderr", "sbt.stdout"):
    with open(os.path.join(out, name), "r", encoding="utf-8", errors="replace") as fh:
        lines = [l for l in fh if "held_out_llm_evaluation_run" in l and "{" in l]
    for l in reversed(lines):
        try:
            summary = json.loads(l[l.index("{"):].strip()); src = name; break
        except ValueError:
            continue
    if summary is not None:
        break
rep_path = os.path.join(held, "held-out-evaluation-report.json")
provider_calls = "not recorded"
if os.path.isfile(rep_path):
    with open(rep_path, "r", encoding="utf-8") as fh:
        rep = json.load(fh)
    provider_calls = ((rep.get("inputs") or {}).get("llmEvaluation") or {}).get("providerCalls", "not recorded")
started_calls = ((summary or {}).get("counters") or {}).get("modelCallsStarted", "not recorded")
exit_code = (summary or {}).get("exitCode", sbt_rc)
rec = {"schema": "p16-er-held-out-run/1", "startedAtUtc": started, "endedAtUtc": ended, "sbtExitCode": sbt_rc,
       "entryExitCode": exit_code, "entryExitCodeSource": "summary line exitCode" if summary and "exitCode" in summary else "sbt exit code",
       "summaryLine": summary if summary is not None else "not recorded", "summaryLineSource": src or "not recorded",
       "modelCallsStarted": started_calls, "reportProviderCalls": provider_calls, "modelCallCap": cap,
       "report": rep_path if os.path.isfile(rep_path) else "not recorded",
       "runClaim": {"path": claim, "sha256": sha(claim)} if os.path.isfile(claim) else "not recorded",
       "status": "SUCCEEDED" if exit_code == 0 else "FAILED", "retried": False}
with open(os.path.join(out, "held-out-run.json"), "x", encoding="utf-8") as fh:
    json.dump(rec, fh, indent=1, sort_keys=True); fh.write("\n")
if isinstance(started_calls, int):
    with open(os.path.join(out, "counters.json"), "x", encoding="utf-8") as fh:
        json.dump({"schema": "experiment-counters-v1", "totalQueries": started_calls,
                   "unit": "model calls started (held_out_llm_evaluation_run counters.modelCallsStarted)"}, fh)
        fh.write("\n")
print("entryExitCode=%s modelCallsStarted=%s reportProviderCalls=%s" % (exit_code, started_calls, provider_calls))
sys.exit(exit_code if isinstance(exit_code, int) else 8)
PY
rc=$?
(cd "$OUT" && find . -type f ! -name SHA256SUMS | LC_ALL=C sort | while IFS= read -r f; do shasum -a 256 "$f"; done > SHA256SUMS)
chmod -R a-w "$OUT"
echo "::done:: p16-er-held-out exit $rc; $out_rel (sealed)"
exit "$rc"
