#!/usr/bin/env bash
# experiments/p16-evaluation/replay_local_10k.sh - one local 10k replay of the exact Phase 15 A
# input (Hadoop PipelineDriver --local, ResolveCli rule path, Spark LocalRun), in the SAME layout as
# P16-WO-P0 (target/p16-local-preflight), for the D8 determinism comparison
# (determinism_compare.py replay). Owner: experiment-engineer (P16-WO-01; run in WO-03 only).
#
# No AWS, no model call, no network: every input is a local file pinned by sha256 in the suite
# manifest; the resolver runs with no adjudicator (rule path); AWS_* variables are removed.
# P0's files do not hold its command lines (logs/*.start hold only the UTC start time). The
# source of every flag (replay rule p16-replay/3; flags as p16-replay/2,
# round 2 of P16-WO-01; /3, P16-WO-03b: the diff fix, the P0 pin and opens check, the seal and the stage locale):
#   [R] the P0 record: docs/agent-runs/phase-16/agent-reports/P16-WO-P0-experiment-engineer.md
#       (stages 1, 2 and 3b, COMMANDS RUN) and docs/agent-runs/phase-16/run-status.md (the
#       P16-WO-P0 entry):
#       Hadoop -Xmx6g, A1-r5 hadoopArgs and --attempt 5; ResolveCli -Xmx6g, --repo-root, --out-dir,
#       --decided-at 2026-11-21T23:02:19Z and the three --phase4-* files, includeCoauthorPairs
#       false ("same as the services ER batch job": NO --phase4-include-coauthor-pairs); Spark
#       -Xmx8g, the build's --add-opens set, --spark-config the local-checkpoint copy, --attempt 5,
#       --master local[*].
#   [H] P0's Hadoop _run-manifest.json: sourceInputs (the dblp, openalex, crossref and three orcid
#       files by path and sha256), sourceVersions (--sv), config (maxTeamSize 100, maxBlockSize 500,
#       defaultReducers 2) and snapshot-2026-11-20.
#   [A] A1-r5's hadoopArgs: scripts/run-bounded-pipeline.sh DRIVER_ARGS (the --output-root,
#       --export-jsonl-root, --snapshot, --dtd, the inputs, --sv, --reducers 2, --max-team-size 100,
#       --max-block-size 500, --attempt), with local paths in place of S3 and the DTD of the repo.
#   [E] P0's ER manifest: input = selected-works;match-candidates;pair-candidates, decidedAt, llm
#       provider none (no adjudicator flag), labelsRead false.
#   [S] P0's Spark _run-manifest.json inputs (the hadoop run dir, the ER run dir, config-v1 =
#       target/spark-config/application.conf, spark-analytics-config-v1 = the local-checkpoint copy)
#       and spark/config/derivation.diff (checkpointDir is the only changed line); the --add-opens
#       set is P0's logs/spark-jvm-opens.txt, which equals build.sbt sparkJavaOpens (a test checks).
# Whether the replay reproduces P0 is what determinism_compare.py measures.
#
# Usage:
#   experiments/p16-evaluation/replay_local_10k.sh --out-root target/p16-replay-<n> [--dry-run]
#     --out-root  a NEW directory under target/ (refused when it exists)
#     --dry-run   check the preconditions and print the commands; write nothing, run nothing
# Exit: 0 replay complete and sealed; 1 a stage failed (the root is sealed and labelled FAILED);
#       2 usage or precondition refused (nothing written).
set -euo pipefail
export LC_ALL=C
for v in $(env | sed -n 's/^\(AWS_[A-Za-z0-9_]*\)=.*/\1/p'); do unset "$v"; done

here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"
repo="$(cd "$here/../.." && pwd -P)"
manifest="$here/suite.json"
die() { echo "::error:: $*" >&2; exit 2; }

out_root="" dry=0
while [[ $# -gt 0 ]]; do
  case "$1" in
    --out-root) [[ $# -ge 2 ]] || die "--out-root needs a value"; out_root="$2"; shift 2 ;;
    --dry-run) dry=1; shift ;;
    *) die "unknown argument: $1" ;;
  esac
done
[[ -n "$out_root" ]] || die "--out-root is required"
case "$out_root" in
  /*) die "--out-root must be repository-relative (target/...)" ;;
  target/p16-local-preflight|target/p16-local-preflight/*) die "--out-root must not be the P0 root" ;;
  target/?*) ;;
  *) die "--out-root must be under target/" ;;
esac
[[ "$out_root" != *..* ]] || die "--out-root must not contain '..'"
cd "$repo"
[[ ! -e "$out_root" ]] || die "$out_root exists; a replay writes a new directory only"

# Inputs pinned by the manifest (sha256 checked before anything runs).
pin() { python3 -I -c 'import json,sys; m=json.load(open(sys.argv[1])); print(m["inputs"][sys.argv[2]][sys.argv[3]])' "$manifest" "$1" "$2"; }
check_pin() {
  local name="$1" path sha got
  path="$(pin "$name" path)"; sha="$(pin "$name" sha256)"
  [[ -f "$path" ]] || die "input $name ($path) is missing"
  got="$(shasum -a 256 "$path" | cut -d' ' -f1)"
  [[ "$got" == "$sha" ]] || die "input $name ($path): sha256 $got differs from the manifest's $sha"
  printf '%s' "$path"
}
DBLP="$(check_pin replay.dblp)"; DTD="$(check_pin replay.dtd)"
OA_WORKS="$(check_pin replay.openalexWorks)"; OA_AUTHORS="$(check_pin replay.openalexAuthors)"
CROSSREF="$(check_pin replay.crossrefWorks)"
ORCID0="$(check_pin replay.orcid0)"; ORCID1="$(check_pin replay.orcid1)"; ORCID2="$(check_pin replay.orcid2)"
APP_CONF="$(check_pin replay.sparkAppConfig)"; SPARK_CONF="$(check_pin replay.sparkAnalyticsConfig)"
p0_pin() { python3 -I -c 'import json,sys; print(json.load(open(sys.argv[1]))["p0"][sys.argv[2]])' "$manifest" "$1"; }
P0_ROOT="$(p0_pin root)"; p0_sha="$(p0_pin sha256sumsSha256)"
[[ -f "$P0_ROOT/SHA256SUMS" && "$(shasum -a 256 "$P0_ROOT/SHA256SUMS" | cut -d' ' -f1)" == "$p0_sha" ]] || die "the P0 SHA256SUMS is missing or differs from the manifest's $p0_sha"
(cd "$P0_ROOT" && grep '  \./logs/spark-jvm-opens\.txt$' SHA256SUMS | shasum -a 256 -c - >/dev/null 2>&1) || die "P0 file logs/spark-jvm-opens.txt is missing or differs from P0's SHA256SUMS"
OPENS_FILE="$P0_ROOT/logs/spark-jvm-opens.txt"
ORCID_GLOB="$(dirname "$ORCID0")/orcid-synthetic-9999-*.xml"
SNAPSHOT="snapshot-2026-11-20"; ATTEMPT=5; DECIDED_AT="2026-11-21T23:02:19Z"
# [R] the P0 record's export line: sbt -batch "export hadoop/Compile/fullClasspath" ... (P0 report
# line 10). Measured 2026-11-24 (round 4, classpath_check.py): Compile/fullClasspath equals P0's
# classpath/{hadoop,er,spark}.cp (148, 15 and 158 entries, same set and order); Runtime/fullClasspath
# drops the Provided Hadoop and Spark jars (hadoop 15 of 148, spark 15 of 158).
CP_CONFIG="Compile"

if [[ -n "$(git status --porcelain --untracked-files=no)" ]]; then die "tracked files are modified; a replay runs on a clean tree"; fi
head_sha="$(git rev-parse HEAD)"
if pgrep -f sbt-launch >/dev/null 2>&1; then die "another sbt is running; wait for it (no two sbt at once)"; fi

OUT="$repo/$out_root"
HADOOP_CMD=(java -Xmx6g -cp @HADOOP_CP@ org.scholarchain.hadoop.PipelineDriver --local
  --output-root "$OUT/hadoop/out" --export-jsonl-root "$OUT/hadoop/export" --snapshot "$SNAPSHOT"
  --dtd "$repo/$DTD" --dblp "$repo/$DBLP" --openalex-works "$repo/$OA_WORKS" --openalex-authors "$repo/$OA_AUTHORS"
  --crossref-works "$repo/$CROSSREF" --orcid-xml "$repo/$ORCID_GLOB"
  --sv dblp=2026-11-01 --sv openalex=2026-11-04 --sv crossref=2026-11-04 --sv orcid=SYNTHETIC
  --reducers 2 --max-team-size 100 --max-block-size 500 --attempt "$ATTEMPT")
echo "::step:: plan (HEAD $head_sha; out $out_root)"
printf '  sbt -batch export hadoop, entityResolution, sparkAnalytics %s/fullClasspath; then classpath_check.py against P0 classpath/*.cp (refuse on a difference)\n' "$CP_CONFIG"
printf '  %q ' "${HADOOP_CMD[@]}"; echo
printf '  java -Xmx6g -cp @ER_CP@ org.scholarchain.entityresolution.run.ResolveCli --repo-root %q --out-dir %q --decided-at %s --phase4-works <export>/selected-works.jsonl --phase4-match-candidates <export>/match-candidates.jsonl --phase4-pair-candidates <export>/pair-candidates.jsonl\n' "$repo" "$OUT/er/raw" "$DECIDED_AT"
printf '  java -Xmx8g <build add-opens> -cp @SPARK_CP@ org.scholarchain.spark.LocalRun --hadoop-run-dir <hadoop run dir> --hadoop-format sequencefile --resolution-run-dir <er run dir> --config %q --spark-config %q --output-root %q --attempt %s --master local[*]\n' "$repo/$APP_CONF" "$OUT/spark/config/spark-analytics.local-checkpoint.conf" "$OUT/spark/b-local-checkpoint" "$ATTEMPT"
if [[ "$dry" == 1 ]]; then echo "::ok:: dry run: preconditions hold; nothing written"; exit 0; fi

mkdir -p "$OUT/logs" "$OUT/classpath" "$OUT/hadoop" "$OUT/er" "$OUT/spark/config" "$OUT/spark/checkpoints"
status="SUCCEEDED"
stage_json="$OUT/logs/stages.jsonl"
# The stages run under a UTF-8 locale (Java 17 takes its default charset from it: US-ASCII under
# LC_ALL=C, UTF-8 with no locale variable; P0's own locale is not recorded); the shell tools of this script keep LC_ALL=C.
STAGE_LC_ALL="en_US.UTF-8"
run_stage() { # name, command...
  local name="$1"; shift
  local t0 t1 rc
  t0="$(date -u +%Y-%m-%dT%H:%M:%SZ)"; echo "$t0" > "$OUT/logs/$name.start"
  set +e; LC_ALL="$STAGE_LC_ALL" "$@" > "$OUT/logs/$name.stdout" 2> "$OUT/logs/$name.stderr"; rc=$?; set -e
  t1="$(date -u +%Y-%m-%dT%H:%M:%SZ)"; echo "$rc" > "$OUT/logs/$name.exit"
  printf '{"stage":"%s","startedAtUtc":"%s","endedAtUtc":"%s","exit":%d}\n' "$name" "$t0" "$t1" "$rc" >> "$stage_json"
  return "$rc"
}
replay_manifest() {
  printf '{"schemaVersion":"p16-replay-manifest/1","replayRule":"p16-replay/3","script":"experiments/p16-evaluation/replay_local_10k.sh","commitSha":"%s","outRoot":"%s","status":"%s","awsCalls":"none","modelCalls":"none","costBoundUsd":0,"attempt":%d,"snapshot":"%s","decidedAt":"%s","locale":"shell LC_ALL=%s; stages LC_ALL=%s"}\n' \
    "$head_sha" "$out_root" "$1" "$ATTEMPT" "$SNAPSHOT" "$DECIDED_AT" "$LC_ALL" "$STAGE_LC_ALL" > "$OUT/manifest.json"
}
seal() { # a failing shasum leaves the root labelled FAILED with SHA256SUMS.partial and no SHA256SUMS
  local st="$1"
  replay_manifest "$st"
  if ! (cd "$OUT" && find . -type f ! -path ./SHA256SUMS.partial | LC_ALL=C sort | while IFS= read -r f; do shasum -a 256 "$f" || exit 1; done > SHA256SUMS.partial && mv SHA256SUMS.partial SHA256SUMS); then
    replay_manifest FAILED
    chmod -R a-w "$OUT"
    echo "::error:: a shasum failed; $out_root is labelled FAILED and NOT sealed" >&2
    exit 1
  fi
  chmod -R a-w "$OUT"
  echo "::done:: replay $st; sealed $out_root/SHA256SUMS"
}
trap 'seal FAILED; exit 1' ERR

run_stage sbt-export sbt -batch "export hadoop/${CP_CONFIG}/fullClasspath" "export entityResolution/${CP_CONFIG}/fullClasspath" "export sparkAnalytics/${CP_CONFIG}/fullClasspath"
grep -v '^\[' "$OUT/logs/sbt-export.stdout" | grep -v '^$' > "$OUT/logs/classpaths.txt"
[[ "$(wc -l < "$OUT/logs/classpaths.txt" | tr -d ' ')" == 3 ]] || { echo "::error:: expected 3 classpath lines" >&2; false; }
sed -n 1p "$OUT/logs/classpaths.txt" > "$OUT/classpath/hadoop.cp"
sed -n 2p "$OUT/logs/classpaths.txt" > "$OUT/classpath/er.cp"
sed -n 3p "$OUT/logs/classpaths.txt" > "$OUT/classpath/spark.cp"
rm "$OUT/logs/classpaths.txt"
# Pre-run check (round 4, review B N1): the exported classpaths must hold the same entries as P0's
# classpath/{hadoop,er,spark}.cp (path-normalized, order-insensitive; P0 files verified against P0's
# SHA256SUMS). A difference stops the replay before any pipeline stage: the root is sealed FAILED,
# with the comparison in logs/classpath-check.json.
run_stage classpath-check python3 -I "$here/classpath_check.py" --p0-sums "$repo/$P0_ROOT/SHA256SUMS" --p0-root "$repo/$P0_ROOT" \
  --out "$OUT/logs/classpath-check.json" \
  --pair "hadoop=$repo/$P0_ROOT/classpath/hadoop.cp,$OUT/classpath/hadoop.cp" \
  --pair "er=$repo/$P0_ROOT/classpath/er.cp,$OUT/classpath/er.cp" \
  --pair "spark=$repo/$P0_ROOT/classpath/spark.cp,$OUT/classpath/spark.cp"

HADOOP_CMD=("${HADOOP_CMD[@]/@HADOOP_CP@/$(cat "$OUT/classpath/hadoop.cp")}")
run_stage hadoop "${HADOOP_CMD[@]}"
hrun="$(cd "$OUT/hadoop/out/$SNAPSHOT" && ls -d run-* | head -1)"
exp="$OUT/hadoop/export/$SNAPSHOT/$hrun/phase4-jsonl"
run_stage er-raw java -Xmx6g -cp "$(cat "$OUT/classpath/er.cp")" org.scholarchain.entityresolution.run.ResolveCli \
  --repo-root "$repo" --out-dir "$OUT/er/raw" --decided-at "$DECIDED_AT" \
  --phase4-works "$exp/selected-works.jsonl" --phase4-match-candidates "$exp/match-candidates.jsonl" \
  --phase4-pair-candidates "$exp/pair-candidates.jsonl"
erun="$(cd "$OUT/er/raw" && ls -d run-* | head -1)"

derived="$OUT/spark/config/spark-analytics.local-checkpoint.conf"
sed "s#^\\([[:space:]]*checkpointDir[[:space:]]*=[[:space:]]*\\).*#\\1\"$OUT/spark/checkpoints\"#" "$SPARK_CONF" > "$derived"
# diff exits 1 when the files differ (expected: one changed line), 2 or more on an error. `|| rc=$?` and
# not `set +e`: an ERR trap fires under `set +e` too (P16-WO-03b; both replays of p16-evaluation stopped here).
diff_rc=0
diff "$SPARK_CONF" "$derived" > "$OUT/spark/config/derivation.diff" || diff_rc=$?
[[ "$diff_rc" == 1 ]] || { echo "::error:: the config derivation's diff exited $diff_rc (expected 1)" >&2; false; }
[[ "$(grep -c '^[<>]' "$OUT/spark/config/derivation.diff")" == 2 ]] || { echo "::error:: the config derivation changed more than checkpointDir" >&2; false; }
read -r -a OPENS < "$OPENS_FILE"
run_stage spark-b java -Xmx8g "${OPENS[@]}" -cp "$(cat "$OUT/classpath/spark.cp")" org.scholarchain.spark.LocalRun \
  --hadoop-run-dir "$OUT/hadoop/out/$SNAPSHOT/$hrun" --hadoop-format sequencefile --resolution-run-dir "$OUT/er/raw/$erun" \
  --config "$repo/$APP_CONF" --spark-config "$derived" --output-root "$OUT/spark/b-local-checkpoint" --attempt "$ATTEMPT" --master "local[*]"
trap - ERR
seal "$status"
