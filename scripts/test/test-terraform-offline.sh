#!/usr/bin/env bash
# Offline Terraform tests (P12-WO-02b; items 23, 24, 27, 28, 29, 30): `terraform test` with a mock
# AWS provider (`mock_provider "aws"` in each *.tftest.hcl, plans only; no credentials, no AWS
# call, no state). It copies infra/terraform to a temporary directory and initialises each tested
# directory from the provider binary that `terraform init` already installed in envs/course
# (-plugin-dir; no registry download), so nothing is written under infra/.
#
# Tested directories: envs/course (root plan: variable validations, operations env, envName;
# tests/deployment_env.tftest.hcl applies to the mock provider and checks every task's environment,
# P13B-R2-01; tests/anthropic_secret_target.tftest.hcl plans plan.sh --anthropic-secret's target,
# P16-WO-01c),
# modules/identity (the deployment role), modules/observability (events pattern, task counts),
# modules/runtime, modules/dynamodb (the tables; P15-WO-10 EvidenceLookup), modules/embedding-worker,
# modules/batch-runner (the batch-task state machine,
# P12-R3-04), modules/workflow (EMR capacity modes, snapshot rule, client heap; P15-WO-06).
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd -P)"
PLUGINS="${ROOT}/infra/terraform/envs/course/.terraform/providers"
[[ -d "${PLUGINS}/registry.terraform.io/hashicorp/aws" ]] || {
  echo "FAIL: no local provider at ${PLUGINS}; run terraform init in infra/terraform/envs/course first (plan.sh does)" >&2
  exit 1
}
command -v terraform >/dev/null || { echo "FAIL: terraform not found" >&2; exit 1; }

# P15-WO-21a: the local embedding model ID that modules/runtime gives the roles without a Voyage key
# must be rag's EmbeddingModels.LocalHashId (read only; the Terraform tests pin the Terraform side).
EM_SCALA="${ROOT}/modules/rag/src/main/scala/org/scholarchain/rag/embedding/EmbeddingModels.scala"
EM_TF="${ROOT}/infra/terraform/modules/runtime/main.tf"
em_scala="$(sed -n 's/^ *val LocalHashId: String = "\([^"]*\)".*/\1/p' "$EM_SCALA" 2>/dev/null || true)"
em_tf="$(sed -n 's/^ *local_embedding_model *= *"\([^"]*\)".*/\1/p' "$EM_TF" 2>/dev/null || true)"
if [[ -z "$em_scala" || "$em_scala" != "$em_tf" ]]; then
  echo "FAIL: modules/runtime local_embedding_model (${em_tf:-missing}) differs from rag EmbeddingModels.LocalHashId (${em_scala:-missing})" >&2
  exit 1
fi
echo "modules/runtime local_embedding_model = rag EmbeddingModels.LocalHashId (${em_scala})"

T="$(cd "$(mktemp -d)" && pwd -P)"
trap 'rm -rf "$T"' EXIT
mkdir -p "${T}/tf"
(cd "${ROOT}/infra/terraform" && tar --exclude .terraform --exclude .terraform.lock.hcl --exclude 'terraform.tfstate*' -cf - .) | (cd "${T}/tf" && tar -xf -)

PASS=0
run_dir() { # run_dir <dir relative to infra/terraform> [terraform test args...]
  local d="$1" out
  shift
  out="${T}/$(echo "$d" | tr / _).log"
  terraform -chdir="${T}/tf/${d}" init -input=false -no-color -backend=false "-plugin-dir=${PLUGINS}" >"${out}.init" 2>&1 ||
    { cat "${out}.init" >&2; echo "FAIL: init ${d}" >&2; exit 1; }
  if ! terraform -chdir="${T}/tf/${d}" test -no-color "$@" >"$out" 2>&1; then
    cat "$out" >&2
    echo "FAIL: terraform test in ${d}" >&2
    exit 1
  fi
  grep -E '^  run "' "$out" | sed "s#^#${d}: #"
  local n
  n="$(sed -n 's/^Success! \([0-9]*\) passed, 0 failed\.$/\1/p' "$out")"
  [[ -n "$n" ]] || { cat "$out" >&2; echo "FAIL: no success line in ${d}" >&2; exit 1; }
  PASS=$((PASS + n))
}

run_dir envs/course -var-file=course.tfvars

# P12-R4-01: the rollback plan fixture is what this configuration really plans for an image_tag
# change. tests/image_tag_change.tftest.hcl applies tag A to the mock provider, plans tag A again
# (the no-drift plan, which must be empty; P12-R6-02) and plans tag B;
# its plan (the "test_plan" message of `terraform test -json -verbose`), normalized by
# normalize-plan-changes.jq, must equal scripts/test/fixtures/rollback-image-tag-plan.json, which
# test-rollback.sh feeds to rollback.sh. SC_REGENERATE_ROLLBACK_FIXTURE=1 rewrites the fixture
# (review the diff before committing it).
FIXTURE="${ROOT}/scripts/test/fixtures/rollback-image-tag-plan.json"
terraform -chdir="${T}/tf/envs/course" test -json -verbose -var-file=course.tfvars -filter=tests/image_tag_change.tftest.hcl \
  >"${T}/image-tag.json" 2>&1 || { tail -n 40 "${T}/image-tag.json" >&2; echo "FAIL: image_tag_change test" >&2; exit 1; }
jq -s --arg run rollback_plan_to_revision_b -f "${ROOT}/scripts/test/normalize-plan-changes.jq" "${T}/image-tag.json" >"${T}/image-tag-plan.json" ||
  { echo "FAIL: cannot normalize the image_tag_change plan" >&2; exit 1; }
# P12-R6-02: after the apply at revision A, a plan at revision A again (the no-drift plan that
# rollback.sh makes first) must change nothing: no create, update, delete, replace or import.
jq -s --arg run no_drift_plan_at_revision_a -f "${ROOT}/scripts/test/normalize-plan-changes.jq" "${T}/image-tag.json" >"${T}/no-drift-plan.json" ||
  { echo "FAIL: no plan for run no_drift_plan_at_revision_a in tests/image_tag_change.tftest.hcl" >&2; exit 1; }
if [[ "$(jq length "${T}/no-drift-plan.json")" != 0 ]]; then
  jq -r '.[] | "  \(.change.actions | join(","))\t\(.address)"' "${T}/no-drift-plan.json" >&2
  echo "FAIL: the no-drift plan (revision A again after the apply of revision A) changes resources (above); every rollback would be refused" >&2
  exit 1
fi
echo "envs/course: the no-drift plan (revision A planned again after its apply) changes nothing (P12-R6-02)"
[[ "$(jq length "${T}/image-tag-plan.json")" -gt 0 ]] || { echo "FAIL: the image_tag_change test produced no plan" >&2; exit 1; }
if [[ "${SC_REGENERATE_ROLLBACK_FIXTURE:-0}" == 1 ]]; then
  cp "${T}/image-tag-plan.json" "$FIXTURE"
  echo "fixture rewritten: ${FIXTURE}"
fi
if ! diff <(jq -r '.[] | "\(.change.actions | join(","))\t\(.address)"' "$FIXTURE") \
  <(jq -r '.[] | "\(.change.actions | join(","))\t\(.address)"' "${T}/image-tag-plan.json") >&2 ||
  ! cmp -s "$FIXTURE" "${T}/image-tag-plan.json"; then
  echo "FAIL: an image_tag change plans something other than scripts/test/fixtures/rollback-image-tag-plan.json (above: < fixture, > now)" >&2
  exit 1
fi
echo "envs/course: image_tag change plans exactly the $(jq length "$FIXTURE") changes of the rollback fixture:"
jq -r '.[] | "  \(.change.actions | join(","))\t\(.address)"' "$FIXTURE"

# P16-WO-01c: plan.sh --anthropic-secret. The HCL target of tests/anthropic_secret_target.tftest.hcl
# must be lib/common.sh SC_ANTHROPIC_SECRET_ADDR (the -target plan.sh passes), and the targeted plan
# must be exactly ONE create of that address: no import (the read-only role's import blocks are not
# targeted), no other resource, recovery_window_in_days = 0, no kms_key_id (AWS-managed key).
ANTH_ADDR="$(sed -n "s/^readonly SC_ANTHROPIC_SECRET_ADDR='\(.*\)'\$/\1/p" "${ROOT}/scripts/lib/common.sh")"
ANTH_TEST="${ROOT}/infra/terraform/envs/course/tests/anthropic_secret_target.tftest.hcl"
[[ -n "$ANTH_ADDR" ]] || { echo "FAIL: no SC_ANTHROPIC_SECRET_ADDR in scripts/lib/common.sh" >&2; exit 1; }
grep -qxF "    target = [${ANTH_ADDR}]" "$ANTH_TEST" ||
  { echo "FAIL: ${ANTH_TEST#"${ROOT}/"} does not target ${ANTH_ADDR} (plan.sh's -target)" >&2; exit 1; }
terraform -chdir="${T}/tf/envs/course" test -json -verbose -var-file=course.tfvars -filter=tests/anthropic_secret_target.tftest.hcl \
  >"${T}/anth.json" 2>&1 || { tail -n 40 "${T}/anth.json" >&2; echo "FAIL: anthropic_secret_target test" >&2; exit 1; }
jq -s --arg run anthropic_secret_plan -f "${ROOT}/scripts/test/normalize-plan-changes.jq" "${T}/anth.json" >"${T}/anth-plan.json" ||
  { echo "FAIL: no plan for run anthropic_secret_plan in tests/anthropic_secret_target.tftest.hcl" >&2; exit 1; }
anth_got="$(jq -c '[.[] | {address, actions: .change.actions, importing: (.change.importing // null)}]' "${T}/anth-plan.json")"
anth_want="$(jq -cn --arg a "$ANTH_ADDR" '[{address: $a, actions: ["create"], importing: null}]')"
if [[ "$anth_got" != "$anth_want" ]]; then
  jq -r '.[] | "  \(.change.actions | join(","))\t\(.address)\(if .change.importing then " (import)" else "" end)"' "${T}/anth-plan.json" >&2
  echo "FAIL: the --anthropic-secret target plans more or other than one create of ${ANTH_ADDR} (above)" >&2
  exit 1
fi
anth_vals="$(jq -s -c --arg a "$ANTH_ADDR" '[.[] | select(.type == "test_plan" and .["@testrun"] == "anthropic_secret_plan")][0].test_plan.resource_changes[]
  | select(.address == $a) | .change.after | [.name, .recovery_window_in_days, .kms_key_id]' "${T}/anth.json")"
[[ "$anth_vals" == '["scholarchain-course/anthropic",0,null]' ]] ||
  { echo "FAIL: the targeted entry's name, recovery window and key are ${anth_vals}, expected [\"scholarchain-course/anthropic\",0,null]" >&2; exit 1; }
echo "envs/course: plan.sh --anthropic-secret (-target=${ANTH_ADDR}) plans exactly 1 create, no import, name scholarchain-course/anthropic, recovery window 0 days, AWS-managed key (P16-WO-01c)"
run_dir modules/runtime
run_dir modules/dynamodb
run_dir modules/embedding-worker
run_dir modules/batch-runner
run_dir modules/identity
run_dir modules/observability
run_dir modules/workflow

# P15-WO-24: the Spark step wrapper, rendered by terraform console from the workflow module and run
# with a fake aws and a fake Apache Spark tarball (no AWS call, no download, no JVM). The only
# change to the rendered text is its work directory (/home/hadoop/... -> a temporary directory).
W="${T}/spark-wrapper"
mkdir -p "${W}/bin" "${W}/s3" "${W}/pkg/spark-3.5.9-bin-hadoop3-scala2.13/bin" "${W}/pkg/spark-3.5.9-bin-hadoop3-scala2.13/conf"
cat >"${T}/wf.tfvars" <<'EOF'
name_prefix = "scholarchain-course"
environment = "course"
account_id = "111122223333"
partition = "aws"
region = "us-east-1"
log_retention_days = 3
required_tags = { Project = "ScholarChain" }
private_subnet_ids = ["subnet-a"]
emr_security_group_ids = { primary = "sg-p", core = "sg-c", service_access = "sg-s" }
artifact_bucket_name = "artifact"
artifact_bucket_arn = "arn:aws:s3:::artifact"
logs_bucket_name = "logs"
logs_bucket_arn = "arn:aws:s3:::logs"
raw_bucket_arn = "arn:aws:s3:::raw"
curated_bucket_arn = "arn:aws:s3:::curated"
graph_bucket_arn = "arn:aws:s3:::graph"
emr_release = "emr-7.12.0"
instance_type = "m6g.xlarge"
core_nodes = 1
spot_task_max_nodes = 1
idle_timeout_seconds = 600
provision_timeout_seconds = 840
hadoop_step_timeout_seconds = 900
spark_step_timeout_seconds = 840
hadoop_client_heap_mb = 3072
EOF
render() { echo "$1" | terraform -chdir="${T}/tf/modules/workflow" console -no-color -var-file="${T}/wf.tfvars"; }
wrapper="$(render local.spark_step_script | jq -r .)" || { echo "FAIL: cannot render local.spark_step_script" >&2; exit 1; }
prefix="$(render local.spark_args_prefix | jq -r .)" || { echo "FAIL: cannot render local.spark_args_prefix" >&2; exit 1; }
[[ "$(jq -r '.[5]' <<<"$prefix")" == "$wrapper" ]] || { echo "FAIL: spark_args_prefix does not carry the wrapper as the bash -c script" >&2; exit 1; }
readonly NODE_WORK="/home/hadoop/scholarchain-spark-runtime"
[[ "$(grep -o "$NODE_WORK" <<<"$wrapper" | wc -l | tr -d ' ')" == 1 ]] || { echo "FAIL: the wrapper must name its work directory once" >&2; exit 1; }
bash -n <(printf '%s\n' "$wrapper") || { echo "FAIL: the wrapper is not valid bash" >&2; exit 1; }
# Fake aws: s3 cp s3://.../<name> <dst> copies ${W}/s3/<name>; every call is logged.
cat >"${W}/bin/aws" <<'EOF'
#!/usr/bin/env bash
printf '%s\n' "$*" >>"${WRAP_LOG}/aws.log"
[[ "$1 $2" == "s3 cp" ]] || exit 9
cp "${WRAP_S3}/${3##*/}" "$4"
EOF
# Fake spark-submit inside the fake tarball: logs its argv (one argument per line) and environment.
cat >"${W}/pkg/spark-3.5.9-bin-hadoop3-scala2.13/bin/spark-submit" <<'EOF'
#!/usr/bin/env bash
{ echo "== call"; printf '%s\n' "$@"; echo "HADOOP_CONF_DIR=${HADOOP_CONF_DIR:-} YARN_CONF_DIR=${YARN_CONF_DIR:-} SPARK_DIST_CLASSPATH=${SPARK_DIST_CLASSPATH:-unset}"; echo "SPARK_CONF_DIR=${SPARK_CONF_DIR:-}"; } >>"${WRAP_LOG}/submit.log"
EOF
chmod +x "${W}/bin/aws" "${W}/pkg/spark-3.5.9-bin-hadoop3-scala2.13/bin/spark-submit"
if ! command -v sha256sum >/dev/null; then
  printf '#!/usr/bin/env bash\nexec shasum -a 256 "$@"\n' >"${W}/bin/sha256sum"
  chmod +x "${W}/bin/sha256sum"
fi
tar -czf "${W}/s3/spark-3.5.9-bin-hadoop3-scala2.13.tgz" -C "${W}/pkg" spark-3.5.9-bin-hadoop3-scala2.13
printf 'hadoop-aws' >"${W}/s3/hadoop-aws-3.3.4.jar"
printf 'sdk-bundle' >"${W}/s3/aws-java-sdk-bundle-1.12.262.jar"
printf 'app' >"${W}/s3/scholarchain-spark-assembly.jar"
hex() { shasum -a 256 "$1" | cut -c 1-64; }
H_TGZ="$(hex "${W}/s3/spark-3.5.9-bin-hadoop3-scala2.13.tgz")"
H_AWS="$(hex "${W}/s3/hadoop-aws-3.3.4.jar")"
H_SDK="$(hex "${W}/s3/aws-java-sdk-bundle-1.12.262.jar")"
APP_ARGS=(--hadoop-run-dir s3://artifact/bounded-run/course/out/attempt-3/s/run-1 --hadoop-format sequencefile --attempt 3)
run_wrapper() { # run_wrapper <case> <tgz sha> <hadoop-aws sha> <sdk sha>: exit status in WRAP_RC
  local c="$1"
  mkdir -p "${W}/${c}"
  WRAP_RC=0
  env PATH="${W}/bin:${PATH}" WRAP_LOG="${W}/${c}" WRAP_S3="${W}/s3" SPARK_DIST_CLASSPATH=/usr/lib/spark/jars/x.jar \
    bash -c "${wrapper//"$NODE_WORK"/${W}/${c}/work}" scholarchain-spark-analytics \
    "$(jq -r '.[7]' <<<"$prefix")" "$(jq -r '.[8]' <<<"$prefix")" "$2" "$3" "$4" \
    s3://artifact/bounded-run/course/inputs/jars/scholarchain-spark-assembly.jar "${APP_ARGS[@]}" >"${W}/${c}/out" 2>&1 || WRAP_RC=$?
}
run_wrapper ok "$H_TGZ" "$H_AWS" "$H_SDK"
[[ "$WRAP_RC" == 0 ]] || { cat "${W}/ok/out" >&2; echo "FAIL: wrapper with matching sha256 values exited ${WRAP_RC}" >&2; exit 1; }
[[ "$(grep -c '^spark-runtime sha256 ok: ' "${W}/ok/out")" == 3 ]] || { cat "${W}/ok/out" >&2; echo "FAIL: expected three sha256 ok lines" >&2; exit 1; }
expected_call="$(
  echo "== call"
  echo "--version"
  echo "HADOOP_CONF_DIR=/etc/hadoop/conf YARN_CONF_DIR=/etc/hadoop/conf SPARK_DIST_CLASSPATH=unset"
  echo "SPARK_CONF_DIR=${W}/ok/work/spark-3.5.9-bin-hadoop3-scala2.13/conf"
  echo "== call"
  printf '%s\n' --master yarn --deploy-mode client --class org.scholarchain.spark.SparkAnalyticsMain \
    --driver-memory 4g --executor-memory 4g --executor-cores 2 \
    --jars "${W}/ok/work/hadoop-aws-3.3.4.jar,${W}/ok/work/aws-java-sdk-bundle-1.12.262.jar"
  for c in spark.yarn.maxAppAttempts=1 spark.dynamicAllocation.enabled=true spark.dynamicAllocation.shuffleTracking.enabled=true \
    spark.shuffle.service.enabled=false spark.hadoop.fs.s3.impl=org.apache.hadoop.fs.s3a.S3AFileSystem \
    spark.hadoop.fs.s3a.aws.credentials.provider=org.apache.hadoop.fs.s3a.auth.IAMInstanceCredentialsProvider \
    spark.hadoop.fs.s3a.endpoint=s3.us-east-1.amazonaws.com spark.hadoop.fs.s3a.endpoint.region=us-east-1 \
    spark.hadoop.fs.s3a.directory.marker.retention=keep spark.hadoop.fs.s3a.bucket.probe=0 \
    spark.hadoop.yarn.timeline-service.enabled=false \
    spark.hadoop.io.compression.codecs=org.apache.hadoop.io.compress.DefaultCodec,org.apache.hadoop.io.compress.GzipCodec,org.apache.hadoop.io.compress.BZip2Codec \
    spark.hadoop.mapred.output.committer.class=org.apache.hadoop.mapred.FileOutputCommitter; do
    printf '%s\n' --conf "$c"
  done
  printf '%s\n' "${W}/ok/work/app.jar" "${APP_ARGS[@]}"
  echo "HADOOP_CONF_DIR=/etc/hadoop/conf YARN_CONF_DIR=/etc/hadoop/conf SPARK_DIST_CLASSPATH=unset"
  echo "SPARK_CONF_DIR=${W}/ok/work/spark-3.5.9-bin-hadoop3-scala2.13/conf"
)"
diff <(printf '%s\n' "$expected_call") "${W}/ok/submit.log" >&2 || { echo "FAIL: the wrapper's spark-submit calls differ (above: < expected, > actual)" >&2; exit 1; }
cmp -s "${W}/ok/work/app.jar" "${W}/s3/scholarchain-spark-assembly.jar" || { echo "FAIL: the application jar was not copied" >&2; exit 1; }
echo "modules/workflow: Spark wrapper with matching sha256 values checks all three runtime files, then runs spark-submit --version and spark-submit --master yarn --deploy-mode client with SparkAnalyticsMain, the s3a jars and settings, and the unchanged application argv (P15-WO-24)"
for bad in tgz aws sdk; do
  case "$bad" in
    tgz) run_wrapper "bad-${bad}" "$H_AWS" "$H_AWS" "$H_SDK" ;;
    aws) run_wrapper "bad-${bad}" "$H_TGZ" "$H_TGZ" "$H_SDK" ;;
    sdk) run_wrapper "bad-${bad}" "$H_TGZ" "$H_AWS" "$H_AWS" ;;
  esac
  [[ "$WRAP_RC" == 3 ]] || { cat "${W}/bad-${bad}/out" >&2; echo "FAIL: a ${bad} sha256 mismatch exited ${WRAP_RC}, not 3" >&2; exit 1; }
  grep -q '^spark-runtime sha256 MISMATCH: ' "${W}/bad-${bad}/out" || { echo "FAIL: no MISMATCH line for ${bad}" >&2; exit 1; }
  [[ ! -e "${W}/bad-${bad}/submit.log" && ! -e "${W}/bad-${bad}/work/spark-3.5.9-bin-hadoop3-scala2.13" && ! -e "${W}/bad-${bad}/work/app.jar" ]] ||
    { echo "FAIL: a ${bad} sha256 mismatch still extracted, fetched the jar or ran spark-submit" >&2; exit 1; }
done
echo "modules/workflow: a sha256 mismatch of the tarball, hadoop-aws or the SDK bundle exits 3 before the jar copy, tar and spark-submit (P15-WO-24)"
mkdir -p "${W}/again/work"
run_wrapper again "$H_TGZ" "$H_AWS" "$H_SDK"
[[ "$WRAP_RC" != 0 && ! -e "${W}/again/aws.log" ]] || { echo "FAIL: an existing work directory must stop the wrapper before any copy" >&2; exit 1; }
echo "modules/workflow: an existing work directory stops the wrapper before any copy (P15-WO-24)"
echo "PASS: ${PASS} terraform test runs (mock provider: plans, plus one apply to the mock provider in image_tag_change and one in deployment_env; no AWS call)"
