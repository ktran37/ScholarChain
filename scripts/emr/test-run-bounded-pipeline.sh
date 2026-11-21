#!/usr/bin/env bash
# Local regression test for the server-side runtime bounds of scripts/run-bounded-pipeline.sh
# (review finding P11-R1-16). No AWS CLI call, credential, approval record, cluster or network
# access is used: a fake `aws` on PATH fails and logs any call during dry runs, and the execute-path
# pieces (step JSON, step script, read-back verification) are extracted from the production script
# and driven with shell doubles.
# The single-quoted '$(touch PWNED)' strings are deliberate literal payloads (they must NOT expand).
# shellcheck disable=SC2016
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd -P)"
# SC_TEST_SCRIPTS_SRC=<dir> tests another copy of scripts/ (fail-before runs, scripts/test/mutants.sh).
SCRIPT="${SC_TEST_SCRIPTS_SRC:-$ROOT/scripts}/run-bounded-pipeline.sh"
TEST_DIR="$(mktemp -d)"
trap 'rm -rf "$TEST_DIR"' EXIT

mkdir -p "$TEST_DIR/bin"
cat >"$TEST_DIR/bin/aws" <<'EOF'
#!/usr/bin/env bash
echo "$*" >>"$AWS_CALL_LOG"
exit 99
EOF
chmod +x "$TEST_DIR/bin/aws"
export AWS_CALL_LOG="$TEST_DIR/aws-calls.log"
export PATH="$TEST_DIR/bin:$PATH"
unset SC_EMR_RELEASE SC_EMR_SECURITY_CONFIG SC_ARTIFACT_BUCKET

PASS=0
fail() {
  echo "FAIL: $*" >&2
  exit 1
}
ok() {
  PASS=$((PASS + 1))
  echo "ok - $*"
}
no_aws_calls() { [[ ! -s "$AWS_CALL_LOG" ]] || fail "$1: an AWS CLI call was made: $(cat "$AWS_CALL_LOG")"; }
has() { grep -F -- "$2" "$1" >/dev/null || fail "expected '$2' in output: $(cat "$1")"; }

BASE=(--env dev --snapshot snapshot-test --report-dir "$TEST_DIR/report")

# ---------------------------------------------------------------- dry run shows the server-side bound
out="$TEST_DIR/dry-default.out"
bash "$SCRIPT" "${BASE[@]}" >"$out" 2>&1 || fail "default dry run exited non-zero: $(cat "$out")"
no_aws_calls "default dry run"
has "$out" "server-side bound: step timeout 20 min (1200s, kill after +60s; ActionOnFailure=TERMINATE_CLUSTER)"
has "$out" "server-side bound: --auto-termination-policy IdleTimeout=600 (idle seconds) and --auto-terminate"
has "$out" "--auto-termination-policy IdleTimeout=600,"
has "$out" "ONE command-runner.jar step (ActionOnFailure=TERMINATE_CLUSTER): timeout --kill-after=60 1200"
has "$out" "step (command-runner.jar) args: timeout --kill-after=60 1200 env HADOOP_CLIENT_OPTS=-Xmx3072m -XX:+PrintCommandLineFlags bash -c "
has "$out" "BoundMaxMinutes=30 BoundStepTimeoutMinutes=20"
has "$out" "client-side bound: wall clock 30 min"
ok "default dry run prints the server-side step timeout and idle auto-termination policy, no AWS call"

out="$TEST_DIR/dry-small.out"
bash "$SCRIPT" "${BASE[@]}" --max-minutes 5 >"$out" 2>&1 || fail "small dry run exited non-zero: $(cat "$out")"
no_aws_calls "small dry run"
has "$out" "step timeout 4 min (240s"
has "$out" "IdleTimeout=300 (idle seconds)"
ok "--max-minutes 5: idle timeout capped by the wall-clock bound (300s), step timeout 240s"

out="$TEST_DIR/dry-explicit.out"
bash "$SCRIPT" "${BASE[@]}" --max-minutes 45 --step-timeout-minutes 15 >"$out" 2>&1 ||
  fail "explicit dry run exited non-zero: $(cat "$out")"
has "$out" "timeout --kill-after=60 900"
has "$out" "IdleTimeout=600 (idle seconds)"
ok "explicit --step-timeout-minutes 15 gives 900s; idle timeout capped at 600s"

# ---------------------------------------------------------------- refusals (local, before any AWS call)
refuse() { # refuse <label> <expected message> -- <args...>
  local label="$1" msg="$2" status=0
  shift 3
  out="$TEST_DIR/refuse.out"
  "$@" >"$out" 2>&1 || status=$?
  [[ "$status" != 0 ]] || fail "$label: expected refusal, got exit 0"
  has "$out" "$msg"
  no_aws_calls "$label"
  ok "$label refused"
}
refuse "--max-minutes 1" "--max-minutes must be at least 2" -- bash "$SCRIPT" "${BASE[@]}" --max-minutes 1
refuse "step timeout equal to max-minutes" "must be below --max-minutes 30" -- bash "$SCRIPT" "${BASE[@]}" --step-timeout-minutes 30
refuse "step timeout zero" "--step-timeout-minutes must be a positive integer" -- bash "$SCRIPT" "${BASE[@]}" --step-timeout-minutes 0
refuse "release emr-6.13.0" "below emr-6.14.0; the server-side auto-termination bound cannot be set" -- env SC_EMR_RELEASE=emr-6.13.0 bash "$SCRIPT" "${BASE[@]}"
refuse "release emr-5.36.0" "below emr-6.14.0" -- env SC_EMR_RELEASE=emr-5.36.0 bash "$SCRIPT" "${BASE[@]}"
refuse "execute release emr-6.3.1" "below emr-6.14.0" -- env SC_EMR_RELEASE=emr-6.3.1 bash "$SCRIPT" "${BASE[@]}" --execute

out="$TEST_DIR/dry-614.out"
SC_EMR_RELEASE=emr-6.14.0 bash "$SCRIPT" "${BASE[@]}" >"$out" 2>&1 || fail "emr-6.14.0 refused: $(cat "$out")"
has "$out" "emr release      : emr-6.14.0"
ok "release emr-6.14.0 accepted"

# ---------------------------------------------------------------- step JSON carries the timeout
# Extract the production constants and the steps.json builder rather than re-implementing them.
grep -E '^readonly (KILL_AFTER_SECONDS|NODE_JAR|STEP_NAME|STEP_SCRIPT|HADOOP_CLIENT_HEAP_MB|HADOOP_CLIENT_ENV)=' "$SCRIPT" >"$TEST_DIR/consts.sh"
awk '/^STEP_ARGS=\(/ { copying=1 } copying { print } copying && /^\)$/ { exit }' "$SCRIPT" >"$TEST_DIR/step-args.sh"
awk '/^printf .%s\\0. "\$\{STEP_ARGS\[@\]\}" \| jq / { copying=1 } copying { print } copying && /steps\.json"$/ { exit }' \
  "$SCRIPT" >"$TEST_DIR/steps-json.sh"
awk '/^verify_server_side_bounds\(\) \{/ { copying=1 } copying { print } copying && /^\}/ { exit }' \
  "$SCRIPT" >"$TEST_DIR/verify.sh"
[[ -s "$TEST_DIR/consts.sh" && -s "$TEST_DIR/step-args.sh" && -s "$TEST_DIR/steps-json.sh" && -s "$TEST_DIR/verify.sh" ]] ||
  fail "could not extract production code from $SCRIPT"
[[ "$(wc -l <"$TEST_DIR/consts.sh" | tr -d ' ')" == 6 ]] || fail "expected 6 extracted constants"

# shellcheck disable=SC2034
(
  MAIN_CLASS=org.example.Main
  JAR_URI=s3://example-bucket/jars/app.jar
  STEP_TIMEOUT_SECONDS=1200
  WORK_DIR="$TEST_DIR"
  DRIVER_ARGS=(--orcid-xml 's3://example-bucket/orcid/x-00*.xml' --attempt 1 --name 'a b;$(touch PWNED)')
  # shellcheck source=/dev/null
  source "$TEST_DIR/consts.sh"
  # shellcheck source=/dev/null
  source "$TEST_DIR/step-args.sh"
  # shellcheck source=/dev/null
  source "$TEST_DIR/steps-json.sh"
) || fail "steps.json builder failed"
jq -e 'length == 1 and .[0].Jar == "command-runner.jar" and .[0].ActionOnFailure == "TERMINATE_CLUSTER"
  and .[0].Args[0:3] == ["timeout", "--kill-after=60", "1200"]
  and .[0].Args[3:5] == ["env", "HADOOP_CLIENT_OPTS=-Xmx3072m -XX:+PrintCommandLineFlags"] and .[0].Args[5:7] == ["bash", "-c"]
  and .[0].Args[8:11] == ["scholarchain-pipeline-driver", "s3://example-bucket/jars/app.jar", "/home/hadoop/scholarchain-hadoop-assembly.jar"]
  and .[0].Args[11] == "org.example.Main" and .[0].Args[12:14] == ["--orcid-xml", "s3://example-bucket/orcid/x-00*.xml"]
  and (.[0] | has("MainClass") | not)' \
  "$TEST_DIR/steps.json" >/dev/null || fail "steps.json does not carry the server-side timeout and the client heap: $(cat "$TEST_DIR/steps.json")"
ok "steps.json: one command-runner.jar step, Args start with timeout --kill-after=60 1200, then env HADOOP_CLIENT_OPTS=-Xmx3072m (P15-WO-06), TERMINATE_CLUSTER"

# The production constants, in this shell from here on (readonly; sourced once).
# shellcheck source=/dev/null
source "$TEST_DIR/consts.sh"

# P15-WO-06 item 3: the client heap set by `env` reaches the hadoop process the step script execs.
mkdir -p "$TEST_DIR/heap/bin"
printf '#!/usr/bin/env bash\n[[ "$1 $2" == "s3 cp" ]] || exit 98\n: >"$4"\n' >"$TEST_DIR/heap/bin/aws"
printf '#!/usr/bin/env bash\nprintf "%%s\\n" "${HADOOP_CLIENT_OPTS:-<unset>}"\n' >"$TEST_DIR/heap/bin/hadoop"
chmod +x "$TEST_DIR/heap/bin/aws" "$TEST_DIR/heap/bin/hadoop"
heap_out="$(cd "$TEST_DIR/heap" && PATH="$TEST_DIR/heap/bin:$PATH" env -u HADOOP_CLIENT_OPTS \
  timeout --kill-after=1 10 env "$HADOOP_CLIENT_ENV" bash -c "$STEP_SCRIPT" "$STEP_NAME" s3://b/app.jar "$TEST_DIR/heap/app.jar" org.example.Main)" ||
  fail "step with the client heap failed locally"
[[ "$heap_out" == "-Xmx3072m -XX:+PrintCommandLineFlags" ]] || fail "hadoop saw HADOOP_CLIENT_OPTS='${heap_out}'"
ok "the hadoop client process sees HADOOP_CLIENT_OPTS=-Xmx3072m -XX:+PrintCommandLineFlags from the step argv"
COURSE_VARS="$ROOT/infra/terraform/envs/course/variables.tf"
tf_heap_default="$(awk '/^variable "emr_hadoop_client_heap_mb"/ { on = 1 } on && /^  default *=/ { print $3; exit }' "$COURSE_VARS")"
tf_heap_tfvars="$(sed -n 's/^emr_hadoop_client_heap_mb *= *\([0-9]*\).*/\1/p' "$ROOT/infra/terraform/envs/course/course.tfvars")"
[[ "$tf_heap_default" == "$HADOOP_CLIENT_HEAP_MB" && "$tf_heap_tfvars" == "$HADOOP_CLIENT_HEAP_MB" ]] ||
  fail "client heap: script ${HADOOP_CLIENT_HEAP_MB}, Terraform default '${tf_heap_default}', course.tfvars '${tf_heap_tfvars}'"
tf_env="$(sed -n 's/^  hadoop_client_env = "\(.*\)"$/\1/p' "$ROOT/infra/terraform/modules/workflow/main.tf")"
[[ "${tf_env//\$\{var.hadoop_client_heap_mb\}/$HADOOP_CLIENT_HEAP_MB}" == "$HADOOP_CLIENT_ENV" ]] ||
  fail "state machine hadoop_client_env '${tf_env}' differs from HADOOP_CLIENT_ENV '${HADOOP_CLIENT_ENV}'"
ok "the direct engine's client heap equals the course Terraform default and tfvars (${HADOOP_CLIENT_HEAP_MB} MiB), and its env element equals the state machine's"

# ---------------------------------------------------------------- the step script passes data as argv
# Run the production STEP_SCRIPT locally with doubles for aws (jar copy) and hadoop (echo argv).
mkdir -p "$TEST_DIR/node/bin" "$TEST_DIR/node/cwd"
cat >"$TEST_DIR/node/bin/aws" <<'EOF'
#!/usr/bin/env bash
[[ "$1 $2" == "s3 cp" ]] || exit 98
: >"$4"
EOF
cat >"$TEST_DIR/node/bin/hadoop" <<'EOF'
#!/usr/bin/env bash
printf '%s\n' "$@"
EOF
chmod +x "$TEST_DIR/node/bin/aws" "$TEST_DIR/node/bin/hadoop"
: >"$TEST_DIR/node/cwd/x-00match.xml" # a glob in a driver argument must not expand against this
node_jar="$TEST_DIR/node/app.jar"
step_out="$(cd "$TEST_DIR/node/cwd" && PATH="$TEST_DIR/node/bin:$PATH" \
  timeout "--kill-after=${KILL_AFTER_SECONDS}" 30 bash -c "$STEP_SCRIPT" "$STEP_NAME" \
  s3://example-bucket/jars/app.jar "$node_jar" org.example.Main --orcid-xml 'x-00*.xml' --name 'a b;$(touch PWNED)')" ||
  fail "step script failed locally"
expected="$(printf '%s\n' jar "$node_jar" org.example.Main --orcid-xml 'x-00*.xml' --name 'a b;$(touch PWNED)')"
[[ "$step_out" == "$expected" ]] || fail "step script changed the argv: $step_out"
[[ ! -e "$TEST_DIR/node/cwd/PWNED" ]] || fail "step script evaluated a driver argument as shell"
ok "step script copies the jar then execs hadoop jar with the argv unchanged (no glob, no eval)"

status=0
(cd "$TEST_DIR/node/cwd" && PATH="$TEST_DIR/node/bin:$PATH" \
  bash -c "$STEP_SCRIPT" "$STEP_NAME" s3://example-bucket/jars/app.jar "$node_jar" org.example.Main) >/dev/null 2>&1 || status=$?
[[ "$status" != 0 ]] || fail "step script overwrote an existing node jar"
ok "step script refuses when the node jar already exists"

# The timeout wrapper ends a hung step: a hadoop double that sleeps is killed at the bound.
cat >"$TEST_DIR/node/bin/hadoop" <<'EOF'
#!/usr/bin/env bash
sleep 30
EOF
rm -f "$node_jar"
status=0
SECONDS=0
(cd "$TEST_DIR/node/cwd" && PATH="$TEST_DIR/node/bin:$PATH" \
  timeout --kill-after=1 2 bash -c "$STEP_SCRIPT" "$STEP_NAME" s3://example-bucket/jars/app.jar "$node_jar" org.example.Main) \
  >/dev/null 2>&1 || status=$?
((status == 124 || status == 137)) || fail "hung step was not ended by timeout (exit $status)"
((SECONDS < 10)) || fail "hung step ran ${SECONDS}s, past the 2s bound"
ok "a hung step is ended by the timeout wrapper (exit ${status}), so ActionOnFailure=TERMINATE_CLUSTER applies"

# ---------------------------------------------------------------- read-back verification fails closed
verify_case() { # verify_case <label> <expect pass|fail> <idle> <auto> <steps text> [get-policy status]
  # dbl_* names: the production function declares locals idle/auto, which would shadow these
  # inside the aws double (bash dynamic scoping).
  local label="$1" expect="$2" dbl_idle="$3" dbl_auto="$4" dbl_steps="$5" dbl_get_status="${6:-0}" status=0
  # shellcheck disable=SC2034,SC2329
  (
    CLUSTER_ID=j-TEST123
    REGION=test-region
    IDLE_TIMEOUT_SECONDS=600
    STEP_TIMEOUT_SECONDS=1200
    [[ "$KILL_AFTER_SECONDS" == 60 ]] || exit 3 # readonly production value, sourced from consts.sh above
    aws() {
      case "$*" in
        'emr get-auto-termination-policy '*)
          ((dbl_get_status == 0)) || return "$dbl_get_status"
          echo "$dbl_idle"
          ;;
        'emr describe-cluster '*"Cluster.AutoTerminate"*) echo "$dbl_auto" ;;
        'emr list-steps '*) printf '%b\n' "$dbl_steps" ;;
        *) echo "unexpected AWS double call: $*" >&2; return 99 ;;
      esac
    }
    die() { echo "ERROR: $*" >&2; exit 1; }
    # shellcheck source=/dev/null
    source "$TEST_DIR/verify.sh"
    verify_server_side_bounds
  ) >"$TEST_DIR/verify.out" 2>&1 || status=$?
  if [[ "$expect" == pass ]]; then
    [[ "$status" == 0 ]] || fail "$label: expected pass: $(cat "$TEST_DIR/verify.out")"
    has "$TEST_DIR/verify.out" "server-side bounds verified: IdleTimeout=600s"
  else
    [[ "$status" == 1 ]] || fail "$label: expected die (exit 1), got $status: $(cat "$TEST_DIR/verify.out")"
    has "$TEST_DIR/verify.out" "terminating"
  fi
  ok "verify: $label -> $expect"
}
GOOD_STEPS='command-runner.jar\ttimeout\t--kill-after=60\t1200'
verify_case "all bounds present" pass 600 True "$GOOD_STEPS"
verify_case "policy IdleTimeout differs" fail 3600 True "$GOOD_STEPS"
verify_case "no policy (None)" fail None True "$GOOD_STEPS"
verify_case "policy read fails" fail 600 True "$GOOD_STEPS" 254
verify_case "AutoTerminate false" fail 600 False "$GOOD_STEPS"
verify_case "step without timeout" fail 600 True 's3://b/app.jar\t--output-root\ts3://b/out\t--snapshot'
verify_case "step timeout differs" fail 600 True 'command-runner.jar\ttimeout\t--kill-after=60\t3600'
verify_case "two steps" fail 600 True "${GOOD_STEPS}\n${GOOD_STEPS}"

# ---------------------------------------------------------------- workflow engine (Phase 12)
WF_ENV=(
  SC_PIPELINE_STATE_MACHINE_ARN=arn:aws:states:us-east-1:111122223333:stateMachine:scholarchain-course-bounded-pipeline
  SC_ARTIFACT_BUCKET=example-artifact-bucket SC_EMR_INSTANCE_TYPE=m6g.xlarge SC_EMR_MAX_NODES=2
  SC_EMR_FIXED_NODES=2 SC_EMR_HADOOP_CLIENT_HEAP_MB=3072 SC_CURATED_BUCKET=example-curated-bucket
  SC_PIPELINE_MAX_SECONDS=3600 SC_AWS_REGION=us-east-1
)
WF=(--engine workflow --env course --snapshot snapshot-test --report-dir "$TEST_DIR/wf-report"
  --instance-type m6g.xlarge --max-instances 2 --max-minutes 60)

out="$TEST_DIR/wf-dry.out"
env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" >"$out" 2>&1 || fail "workflow dry run exited non-zero: $(cat "$out")"
no_aws_calls "workflow dry run"
has "$out" "== run-bounded-pipeline (engine workflow): DRY RUN (no AWS call made) =="
has "$out" "unset now        : none"
has "$out" "client-side bound: read-only polling for 60 min; the client never creates or terminates the cluster"
sed -n '/^execution input  :$/,/^Planned actions/p' "$out" | sed '1d;$d' >"$TEST_DIR/wf-input.json"
jq -e '.snapshot == "snapshot-test" and .attempt == 1 and .runHadoop == true and .runSpark == false
  and .hadoopJarKey == "bounded-run/course/inputs/jars/scholarchain-hadoop-assembly.jar"
  and .bootstrapKey == "bounded-run/course/inputs/bootstrap/fetch-dtd.sh"
  and .dtdKey == "bounded-run/course/inputs/dtd/dblp-2023-06-28.dtd"
  and (.hadoopArgs | type == "array" and length <= 64 and all(type == "string"))
  and .hadoopArgs[0:2] == ["--output-root", "s3://example-artifact-bucket/bounded-run/course/out/attempt-1"]
  and (has("sparkJarKey") | not)' "$TEST_DIR/wf-input.json" >/dev/null ||
  fail "workflow input does not match the state machine contract: $(cat "$TEST_DIR/wf-input.json")"
ok "workflow dry run: no AWS call; execution input matches the state machine input contract"

# P15-WO-16 (rule spark-step-inputs/1): a valid Spark step argv, as the A and B stage runs pass it.
HRUN="s3://example-artifact-bucket/bounded-run/course/out/attempt-1/snapshot-test/run-0123456789abcdef0123456789abcdef"
ERUN="s3://example-curated-bucket/curated/entity-resolution/snapshot-test/run-fedcba9876543210fedcba9876543210"
APPCONF="s3://example-artifact-bucket/bounded-run/course/inputs/config/application.conf"
SPCONF="s3://example-artifact-bucket/bounded-run/course/inputs/config/spark-analytics.conf"
GOUT="s3://example-graph-bucket/graph/spark/snapshot-test"
SPARK_OK=(--hadoop-run-dir "$HRUN" --hadoop-format sequencefile --resolution-run-dir "$ERUN" --config "$APPCONF"
  --spark-config "$SPCONF" --output-root "$GOUT" --attempt 1)
spark_args() { # spark_args <value>...: one --spark-arg per value
  local v
  SA=()
  for v in "$@"; do SA+=(--spark-arg "$v"); done
}
spark_args "${SPARK_OK[@]}"
out="$TEST_DIR/wf-spark.out"
env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --no-hadoop --run-spark --spark-jar-key jars/spark.jar "${SA[@]}" >"$out" 2>&1 ||
  fail "workflow spark dry run exited non-zero: $(cat "$out")"
no_aws_calls "workflow spark dry run"
sed -n '/^execution input  :$/,/^Planned actions/p' "$out" | sed '1d;$d' >"$TEST_DIR/wf-spark.json"
jq -e --argjson want "$(printf '%s\n' "${SPARK_OK[@]}" | jq -R . | jq -s .)" '.runHadoop == false and .runSpark == true
  and .sparkJarKey == "bounded-run/course/inputs/jars/spark.jar" and .sparkArgs == $want
  and (has("hadoopArgs") | not)' "$TEST_DIR/wf-spark.json" >/dev/null || fail "spark-only input wrong: $(cat "$TEST_DIR/wf-spark.json")"
has "$out" "spark inputs     : spark-step-inputs/1 OK; org.scholarchain.spark.SparkAnalyticsMain"
has "$out" "2. Spark only: read-only head-object of both configuration documents and of the Hadoop run's _SUCCESS and _run-manifest.json"
ok "workflow spark-only dry run builds sparkJarKey and the seven sparkArgs, no Hadoop keys; prints the checked Spark inputs"
# Without --spark-jar-key the standard key is used (P15-WO-16).
out="$TEST_DIR/wf-spark-default.out"
env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --no-hadoop --run-spark "${SA[@]}" >"$out" 2>&1 ||
  fail "workflow spark dry run without --spark-jar-key exited non-zero: $(cat "$out")"
sed -n '/^execution input  :$/,/^Planned actions/p' "$out" | sed '1d;$d' >"$TEST_DIR/wf-spark-default.json"
jq -e '.sparkJarKey == "bounded-run/course/inputs/jars/scholarchain-spark-assembly.jar"' "$TEST_DIR/wf-spark-default.json" >/dev/null ||
  fail "default Spark jar key: $(cat "$TEST_DIR/wf-spark-default.json")"
ok "P15-WO-16: --run-spark without --spark-jar-key uses jars/scholarchain-spark-assembly.jar"
# spark_refuse <label> <message> <index> <new value>: SPARK_OK with one value replaced.
spark_refuse() {
  local label="$1" msg="$2" idx="$3" val="$4" v=("${SPARK_OK[@]}")
  v[idx]="$val"
  spark_args "${v[@]}"
  refuse "spark-step-inputs/1: ${label}" "$msg" -- env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --no-hadoop --run-spark "${SA[@]}"
}
spark_refuse "jsonl part format" "--spark-arg --hadoop-format must be sequencefile" 3 jsonl
spark_refuse "attempt differs" "--spark-arg --attempt 2 differs from --attempt 1" 13 2
spark_refuse "Hadoop run of another snapshot" "--spark-arg --hadoop-run-dir must be" 1 \
  "s3://example-artifact-bucket/bounded-run/course/out/attempt-1/snapshot-other/run-0123456789abcdef0123456789abcdef"
spark_refuse "Hadoop run in another bucket" "--spark-arg --hadoop-run-dir must be" 1 \
  "s3://other-bucket/bounded-run/course/out/attempt-1/snapshot-test/run-0123456789abcdef0123456789abcdef"
spark_refuse "Hadoop output root instead of the run" "--spark-arg --hadoop-run-dir must be" 1 \
  "s3://example-artifact-bucket/bounded-run/course/out/attempt-1/snapshot-test"
spark_refuse "ER run of another snapshot" "--spark-arg --resolution-run-dir must be" 5 \
  "s3://example-curated-bucket/curated/entity-resolution/snapshot-other/run-fedcba9876543210fedcba9876543210"
spark_refuse "ER run in the artifact bucket" "--spark-arg --resolution-run-dir must be" 5 \
  "s3://example-artifact-bucket/curated/entity-resolution/snapshot-test/run-fedcba9876543210fedcba9876543210"
spark_refuse "config under another key" "--spark-arg --config must be s3://example-artifact-bucket/bounded-run/course/inputs/config/application.conf" 7 \
  "s3://example-artifact-bucket/bounded-run/course/inputs/application.conf"
spark_refuse "spark config under another key" "--spark-arg --spark-config must be" 9 \
  "s3://example-artifact-bucket/bounded-run/course/inputs/config/spark.conf"
spark_refuse "output root of another snapshot" "--spark-arg --output-root must be s3://<graph bucket>/graph/spark/snapshot-test" 11 \
  "s3://example-graph-bucket/graph/spark/snapshot-other"
spark_refuse "output root under the Hadoop output" "--spark-arg --output-root must be" 11 \
  "s3://example-artifact-bucket/bounded-run/course/out/attempt-1/spark"
spark_refuse "unknown flag" "--spark-arg '--master' is not a flag of org.scholarchain.spark.SparkAnalyticsMain" 12 --master
spark_refuse "flag without a value" "--spark-arg --output-root needs a value" 11 --attempt
spark_refuse "repeated flag" "--spark-arg --config is given twice" 8 --config
spark_args "${SPARK_OK[@]:0:12}"
refuse "spark-step-inputs/1: --attempt missing" "--spark-arg --attempt is missing" -- env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --no-hadoop --run-spark "${SA[@]}"
spark_args "${SPARK_OK[@]}" --x
refuse "spark-step-inputs/1: odd count" "--spark-arg values must be flag/value pairs" -- env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --no-hadoop --run-spark "${SA[@]}"
refuse "spark-step-inputs/1: no arguments" "--spark-arg --hadoop-run-dir is missing" -- env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --no-hadoop --run-spark
ok "P15-WO-16: the Spark step argv is refused before any AWS call unless it is exactly the seven SparkAnalyticsMain flags with the A/B layout (Hadoop run of this snapshot in the artifact bucket, sequencefile, ER run of this snapshot in the curated bucket, the two fixed configuration keys, graph/spark/<snapshot>, the same attempt)"

# Ties (P15-WO-16): the flag set equals AnalyticsRunner.BaseFlags, the class equals the state
# machine's spark-submit --class, sequencefile is the PartFormat of PipelineDriver's output.
LOCALRUN="$ROOT/modules/spark/src/main/scala/org/scholarchain/spark/LocalRun.scala"
scala_flags="$(awk '/val BaseFlags: Set\[String\] =/ { on = 1 } on { print } on && /^    \)$/ { exit }' "$LOCALRUN" | grep -o '"--[a-z-]*"' | tr -d '"' | sort)"
script_flags="$(sed -n 's/^readonly SPARK_FLAGS=(\(.*\))$/\1/p' "$SCRIPT" | tr ' ' '\n' | sort)"
[[ -n "$scala_flags" && "$scala_flags" == "$script_flags" ]] || fail "SPARK_FLAGS '${script_flags}' differ from AnalyticsRunner.BaseFlags '${scala_flags}'"
grep -qxF '  spark_main_class = "org.scholarchain.spark.SparkAnalyticsMain"' "$ROOT/infra/terraform/modules/workflow/main.tf" ||
  fail "the state machine's Spark class is not SparkAnalyticsMain"
grep -qF '"bash", "-c", local.spark_step_script, "scholarchain-spark-analytics", local.spark_runtime.prefix, local.spark_main_class,' "$ROOT/infra/terraform/modules/workflow/main.tf" ||
  fail "the state machine's Spark wrapper does not take spark_main_class as its class (P15-WO-24)"
grep -qxF 'readonly SPARK_MAIN_CLASS="org.scholarchain.spark.SparkAnalyticsMain"' "$SCRIPT" || fail "SPARK_MAIN_CLASS changed"
grep -qF 'case "sequencefile" => Right(SequenceFile)' "$ROOT/modules/spark/src/main/scala/org/scholarchain/spark/Inputs.scala" ||
  fail "PartFormat no longer parses sequencefile"
grep -qF 'LazyOutputFormat.setOutputFormatClass(job, classOf[SequenceFileOutputFormat[Text, Text]])' "$ROOT/modules/hadoop/src/main/scala/org/scholarchain/hadoop/JobSupport.scala" ||
  fail "the Hadoop jobs no longer write SequenceFile<Text, Text>"
grep -qxF 'readonly SPARK_HADOOP_FORMAT="sequencefile"' "$SCRIPT" || fail "SPARK_HADOOP_FORMAT changed"
ok "P15-WO-16 ties: SPARK_FLAGS = AnalyticsRunner.BaseFlags ($(echo "$script_flags" | tr '\n' ' ')); class = modules/workflow spark_args_prefix; sequencefile = PartFormat of the SequenceFile<Text, Text> Hadoop output"
# The staging keys the README documents are the script's (scripts/README.md "Staging before Experiment A").
for k in jars/scholarchain-spark-assembly.jar config/application.conf config/spark-analytics.conf; do
  grep -qF "bounded-run/course/inputs/${k}" "$ROOT/scripts/README.md" || fail "scripts/README.md does not document the key ${k}"
done
for c in 'readonly SPARK_JAR_KEY_DEFAULT="jars/scholarchain-spark-assembly.jar"' 'readonly SPARK_APP_CONFIG_KEY="config/application.conf"' \
  'readonly SPARK_ANALYTICS_CONFIG_KEY="config/spark-analytics.conf"'; do
  grep -qxF "$c" "$SCRIPT" || fail "the Spark staging key changed: ${c}"
done
ok "P15-WO-16: the three Spark staging keys are the script's constants and are documented in scripts/README.md"

refuse "workflow env dev" "--engine workflow needs --env course" -- env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --env dev
refuse "workflow step timeout" "fixed by Terraform in workflow mode" -- env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --step-timeout-minutes 10
refuse "workflow type mismatch" "differs from the state machine's m6g.xlarge" -- env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --instance-type m5.xlarge
refuse "workflow nodes mismatch" "differs from the state machine's node bound 2" -- env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --max-instances 3
refuse "workflow bound too short" "is below the state machine's worst case 3600s" -- env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --max-minutes 30
refuse "workflow spark arg chars" "--spark-arg has characters outside" -- env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --run-spark --spark-jar-key jars/s.jar --spark-arg 'a;b'
refuse "workflow spark key traversal" "--spark-jar-key must be a relative .jar key" -- env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --run-spark --spark-jar-key ../x.jar
refuse "workflow nothing to run" "nothing to run" -- env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --no-hadoop
refuse "workflow unset vars on execute" "unset environment variables: SC_PIPELINE_STATE_MACHINE_ARN" -- bash "$SCRIPT" "${WF[@]}" --execute
refuse "spark flags on direct engine" "need --engine workflow" -- bash "$SCRIPT" "${BASE[@]}" --run-spark
refuse "unknown engine" "unknown engine 'emr'" -- bash "$SCRIPT" "${BASE[@]}" --engine emr

# ---------------------------------------------------------------- P15-WO-06: capacity, DBLP object, snapshot rule, export
refuse "--capacity managed on the direct engine" "--capacity managed needs --engine workflow" -- bash "$SCRIPT" "${BASE[@]}" --capacity managed
refuse "unknown --capacity" "--capacity must be one of: fixed managed" -- bash "$SCRIPT" "${BASE[@]}" --capacity burst
refuse "DBLP object of another release" "--dblp-object must match" -- bash "$SCRIPT" "${BASE[@]}" --dblp-object dblp-2026-12-01-prefix-10k.xml
refuse "DBLP object with a path" "--dblp-object must match" -- bash "$SCRIPT" "${BASE[@]}" --dblp-object ../dblp-2026-11-01-x.xml
refuse "DBLP sha256 not hex" "--dblp-sha256 must be 64 lowercase hex" -- bash "$SCRIPT" "${BASE[@]}" --dblp-sha256 ABC
refuse "snapshot starting with a dot" "--snapshot must match" -- bash "$SCRIPT" --env dev --snapshot .hidden
refuse "snapshot starting with a hyphen" "--snapshot must match" -- bash "$SCRIPT" --env dev --snapshot -x
refuse "snapshot of 129 characters" "--snapshot must match" -- bash "$SCRIPT" --env dev --snapshot "s$(printf 'x%.0s' {1..128})"
refuse "snapshot with a colon" "--snapshot must match" -- bash "$SCRIPT" --env dev --snapshot snapshot:2026
refuse "curated bucket name" "SC_CURATED_BUCKET is not an S3 bucket name" -- env SC_CURATED_BUCKET=Bad_Bucket bash "$SCRIPT" "${BASE[@]}"
out="$TEST_DIR/dry-p15.out"
env SC_CURATED_BUCKET=example-curated-bucket bash "$SCRIPT" --env dev --snapshot snapshot-2026-11-20 --report-dir "$TEST_DIR/r15" \
  --dblp-object dblp-2026-11-01-prefix-10k.xml --dblp-sha256 "$(printf '%064d' 0)" >"$out" 2>&1 || fail "P15 dry run: $(cat "$out")"
no_aws_calls "P15 dry run"
has "$out" "dblp input       : s3://<SC_ARTIFACT_BUCKET>/bounded-run/dev/inputs/dblp/dblp-2026-11-01-prefix-10k.xml"
has "$out" "jsonl export     : s3://example-curated-bucket/curated/hadoop/snapshot-2026-11-20/<runId>/phase4-jsonl/"
has "$out" "--export-jsonl-root s3://example-curated-bucket/curated/hadoop"
has "$out" "--dblp s3://<SC_ARTIFACT_BUCKET>/bounded-run/dev/inputs/dblp/dblp-2026-11-01-prefix-10k.xml"
has "$out" "--sv dblp=2026-11-01"
has "$out" "--output-root s3://<SC_ARTIFACT_BUCKET>/bounded-run/dev/out/attempt-1 "
has "$out" "--attempt 1"
has "$out" "env HADOOP_CLIENT_OPTS=-Xmx3072m -XX:+PrintCommandLineFlags bash -c"
ok "P15-WO-06 direct dry run: snapshot-2026-11-20 accepted; --dblp-object names the input; the driver gets --export-jsonl-root s3://<curated>/curated/hadoop and the same attempt in the output root and --attempt; the step sets the client heap"
# The release in --dblp-object's rule is the release the driver records (--sv dblp=).
if ! { grep -qF 'readonly DBLP_RELEASE="2026-11-01"' "$SCRIPT" && grep -qF -- '--sv "dblp=${DBLP_RELEASE}"' "$SCRIPT" &&
  grep -qF 'readonly DBLP_OBJECT_RE="^dblp-${DBLP_RELEASE}-' "$SCRIPT"; }; then
  fail "the --dblp-object rule and --sv dblp= no longer share DBLP_RELEASE"
fi
ok "--dblp-object and the driver's --sv dblp= share one release constant (2026-11-01, the pinned DBLP release)"

# The Terraform state machine runs the same constant step script as the direct engine.
TF_WORKFLOW="$ROOT/infra/terraform/modules/workflow/main.tf"
# STEP_SCRIPT is in scope: consts.sh was sourced above (its values are readonly).
tf_script="$(sed -n 's/^  step_script = "\(.*\)"$/\1/p' "$TF_WORKFLOW" | sed 's/\\"/"/g')"
[[ -n "$tf_script" && "$tf_script" == "$STEP_SCRIPT" ]] ||
  fail "state machine step_script differs from STEP_SCRIPT: '${tf_script}'"
grep -F '"timeout", "--kill-after=${local.hadoop_kill}", tostring(var.hadoop_step_timeout_seconds)' "$TF_WORKFLOW" >/dev/null ||
  fail "state machine Hadoop step does not start with the server-side timeout"
grep -F 'ActionOnFailure = "TERMINATE_CLUSTER"' "$TF_WORKFLOW" >/dev/null || fail "state machine steps lack TERMINATE_CLUSTER"
ok "state machine step script equals STEP_SCRIPT; its Hadoop step starts with timeout --kill-after"

echo "PASS: ${PASS} checks (server-side step timeout and idle auto-termination are planned, built and verified; no AWS call)"
