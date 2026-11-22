#!/usr/bin/env bash
# Offline tests of scripts/run-bounded-pipeline.sh, workflow engine --execute path and the Phase 12
# direct-engine widening (P12-R1-03, P12-R1-16). Runs the production script in a throw-away git
# repository (the approval record must be git-tracked) with the fake aws and sleep of
# scripts/test/fakes on PATH: no AWS call, no cluster, no credential.
#
# Covered: start-execution with the built input (the only write), read-only polling until the
# execution ends, output checks (one run directory, _SUCCESS, manifest executor and snapshot), the
# report files; refusals before start-execution (non-empty output prefix, missing input, record
# without engine: workflow, unset variables, attempt/snapshot bounds); failure after start (FAILED
# execution, bad outputs); --env course and m6g.xlarge on the direct engine.
#
# Input contract against the Terraform Validate state: the JSONata expression itself cannot be
# evaluated offline (no JSONata evaluator is installed; adding one is a new third-party dependency,
# and the only other evaluator is the AWS states:TestState API, an AWS call this round forbids).
# Instead the test reads the Validate block from infra/terraform/modules/workflow/main.tf and
# checks the script against it: the set of input fields it references equals the set of fields the
# script emits, and its attempt, snapshot-length, argument-count and key-prefix bounds equal the
# script's constants (the state machine's real evaluation happens at the first live execution).
# Re-checked for P15-WO-06a (review finding 6): the machine has node v24 but no `jsonata` module
# and no Python jsonata package, and `terraform test` has no JSONata function, so the capacityMode
# and snapshot rules of Validate are also checked by text (here and in
# infra/terraform/modules/workflow/tests/offline.tftest.hcl), not evaluated.
# The single-quoted grep and sed patterns match the literal JSONata text ($in., $count); nothing
# in them is meant to expand.
# shellcheck disable=SC2016
set -euo pipefail
# shellcheck source=scripts/test/lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/../test/lib.sh"

setup_repo
cd "$REPO"
TF_WORKFLOW="${REAL_ROOT}/infra/terraform/modules/workflow/main.tf"
SCRIPT="scripts/run-bounded-pipeline.sh"
SM="arn:aws:states:us-east-1:111122223333:stateMachine:scholarchain-course-bounded-pipeline"
# P15-WO-06: SC_EMR_MAX_NODES is the managed bound (3 with one scale-out core node, P15-WO-42), SC_EMR_FIXED_NODES
# the fixed bound (2); SC_CURATED_BUCKET names the export bucket; the client heap is recorded.
WF_ENV=(SC_PIPELINE_STATE_MACHINE_ARN="$SM" SC_ARTIFACT_BUCKET=example-artifact-bucket SC_EMR_INSTANCE_TYPE=m6g.xlarge
  SC_EMR_MAX_NODES=3 SC_EMR_FIXED_NODES=2 SC_EMR_HADOOP_CLIENT_HEAP_MB=3072 SC_CURATED_BUCKET=example-curated-bucket
  SC_PIPELINE_MAX_SECONDS=3600 SC_AWS_REGION=us-east-1)
# P15-WO-24: the human's expected sha256 of the three staged Spark-runtime files (here sha256(""),
# which the fake S3 stores for every staged input but the DBLP object).
EMPTY_HEX="e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
RT_KEYS=(bounded-run/course/inputs/spark-runtime/spark-3.5.9-bin-hadoop3-scala2.13.tgz bounded-run/course/inputs/spark-runtime/hadoop-aws-3.3.4.jar
  bounded-run/course/inputs/spark-runtime/aws-java-sdk-bundle-1.12.262.jar)
WF_ENV+=(SC_SPARK_TGZ_SHA256="$EMPTY_HEX" SC_HADOOP_AWS_SHA256="$EMPTY_HEX" SC_AWS_SDK_BUNDLE_SHA256="$EMPTY_HEX")
WF=(--engine workflow --env course --snapshot snapshot-test --instance-type m6g.xlarge --max-instances 2 --max-minutes 60)

write_record docs/agent-runs/test/human-gate-pipeline.md "approval: bounded-pipeline-run" "environment: course" \
  "max-instances: 2" "max-minutes: 60" "instance-type: m6g.xlarge" "estimated-cost-usd: 0.40" "max-cost-usd: 1" "engine: workflow" "capacity: fixed"
write_record docs/agent-runs/test/human-gate-pipeline-no-engine.md "approval: bounded-pipeline-run" "environment: course" \
  "max-instances: 2" "max-minutes: 60" "instance-type: m6g.xlarge" "estimated-cost-usd: 0.40" "max-cost-usd: 1" "capacity: fixed"
write_record docs/agent-runs/test/human-gate-pipeline-no-capacity.md "approval: bounded-pipeline-run" "environment: course" \
  "max-instances: 2" "max-minutes: 60" "instance-type: m6g.xlarge" "estimated-cost-usd: 0.40" "max-cost-usd: 1" "engine: workflow"
write_record docs/agent-runs/test/human-gate-pipeline-managed.md "approval: bounded-pipeline-run" "environment: course" \
  "max-instances: 3" "max-minutes: 60" "instance-type: m6g.xlarge" "estimated-cost-usd: 0.60" "max-cost-usd: 1" "engine: workflow" "capacity: managed"
# P15-WO-39: an Experiment B record (managed, 3 nodes, 150 minutes, the workflow engine's new cap).
write_record docs/agent-runs/test/human-gate-pipeline-b.md "approval: bounded-pipeline-run" "environment: course" \
  "max-instances: 3" "max-minutes: 150" "instance-type: m6g.xlarge" "estimated-cost-usd: 1.00" "max-cost-usd: 2" "engine: workflow" "capacity: managed" \
  "hadoop-max-candidates-per-member: 5"
write_record docs/agent-runs/test/human-gate-pipeline-b-nocap.md "approval: bounded-pipeline-run" "environment: course" \
  "max-instances: 3" "max-minutes: 150" "instance-type: m6g.xlarge" "estimated-cost-usd: 1.00" "max-cost-usd: 2" "engine: workflow" "capacity: managed"
commit_all "human: pipeline records" >/dev/null
REC=docs/agent-runs/test/human-gate-pipeline.md
REC_MANAGED=docs/agent-runs/test/human-gate-pipeline-managed.md

RUN_DIR="bounded-run/course/out/attempt-1/snapshot-test/run-20261116T000000Z-abcdef01/"
DBLP_KEY="bounded-run/course/inputs/dblp/dblp-2026-11-01-sample.xml"
DBLP_HEX="ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad" # sha256("abc")
DBLP_B64="ungWv48Bz+pBQUDeXa4iI7ADYaOWF3qctBD/YfIAFa0="                     # the same, as S3 returns it
CLAIMS="${REPO}/build/bounded-run-report/claims" # the fixed claim ledger (P15-WO-06b, R1)
# P15-WO-16 (spark-step-inputs/1): a valid Spark step argv for the Hadoop run RUN_DIR of attempt 1.
# spark_sa <attempt>: sets SA to the --spark-arg options (the Spark --attempt equals --attempt).
HRUN="s3://example-artifact-bucket/${RUN_DIR%/}"
ERUN="s3://example-curated-bucket/curated/entity-resolution/snapshot-test/run-fedcba9876543210fedcba9876543210"
APPCONF_KEY="bounded-run/course/inputs/config/application.conf"
SPCONF_KEY="bounded-run/course/inputs/config/spark-analytics.conf"
spark_sa() {
  local v
  SA=()
  for v in --hadoop-run-dir "$HRUN" --hadoop-format sequencefile --resolution-run-dir "$ERUN" \
    --config "s3://example-artifact-bucket/${APPCONF_KEY}" --spark-config "s3://example-artifact-bucket/${SPCONF_KEY}" \
    --output-root s3://example-graph-bucket/graph/spark/snapshot-test --attempt "$1"; do
    SA+=(--spark-arg "$v")
  done
}
# fake_success: a clean fake AWS world; also empties the claim ledger (each case reuses attempt 1),
# unless KEEP_CLAIMS=1 (the used-attempt cases below).
fake_success() {
  [[ "${KEEP_CLAIMS:-0}" == 1 ]] || rm -rf "$CLAIMS"
  rm -f "${FAKE_DIR}"/{exec-poll,missing-keys,existing-count,start-input.json,created-steps.json,created-idle-timeout,created-auto-terminate,cluster-state,step-state}
  printf 'RUNNING\nRUNNING\nSUCCEEDED\n' >"${FAKE_DIR}/exec-statuses"
  printf '%s\n' "$RUN_DIR" >"${FAKE_DIR}/run-prefixes"
  jq -n '{runId: "run-20261116T000000Z-abcdef01", executor: "hadoop-job-runner", datasetSnapshot: "snapshot-test"}' >"${FAKE_DIR}/manifest.json"
  # P15-WO-16a: every staged input carries a whole-object ChecksumSHA256 (one PUT with
  # --checksum-algorithm SHA256); the DBLP object's is sha256("abc"), the others sha256("").
  printf '%s\n' "${STAGED_KEYS[@]}" | jq -R -s --arg d "$DBLP_KEY" --arg dc "$DBLP_B64" --arg c "$EMPTY_B64" '
    split("\n") | map(select(length > 0)) | map({(.): {ContentLength: 4096, ChecksumSHA256: $c}}) | add
    + {($d): {ContentLength: 8388608, ChecksumSHA256: $dc}}' >"${FAKE_DIR}/head-objects.json"
  jq -n '{output: ({clusterId: "j-FAKE123", snapshot: "snapshot-test", attempt: 1, terminated: true} | tojson)}' >"${FAKE_DIR}/exec-detail.json"
  # The ORCID inputs exist (one object for the direct engine's count; two keys for the workflow
  # engine's key listing, P15-WO-16a); every other count listing (the output prefixes) is empty.
  jq -n '{"bounded-run/course/inputs/orcid/orcid-synthetic-9999-0000-0000-00": 1}' >"${FAKE_DIR}/list-counts.json"
  printf 'example-artifact-bucket/%s\n' "${ORCID_KEYS[@]}" >"${FAKE_DIR}/s3-objects"
}
# P15-WO-16a: the staged inputs the workflow engine reads with their checksums.
EMPTY_B64="47DEQpj8HBSa+/TImW+5JCeuQeRkm5NMpJWZG3hSuFU=" # sha256(""), as S3 returns it
ORCID_KEYS=(bounded-run/course/inputs/orcid/orcid-synthetic-9999-0000-0000-0000.xml bounded-run/course/inputs/orcid/orcid-synthetic-9999-0000-0000-0019.xml)
STAGED_KEYS=(bounded-run/course/inputs/jars/scholarchain-hadoop-assembly.jar bounded-run/course/inputs/bootstrap/fetch-dtd.sh
  bounded-run/course/inputs/dtd/dblp-2023-06-28.dtd bounded-run/course/inputs/openalex/openalex-works-sample.jsonl
  bounded-run/course/inputs/openalex/openalex-authors-sample.jsonl bounded-run/course/inputs/crossref/crossref-works-sample.jsonl
  "${ORCID_KEYS[@]}" bounded-run/course/inputs/jars/scholarchain-spark-assembly.jar bounded-run/course/inputs/jars/spark.jar
  bounded-run/course/inputs/config/application.conf bounded-run/course/inputs/config/spark-analytics.conf "${RT_KEYS[@]}")
starts() { aws_calls | grep -c '^stepfunctions start-execution ' || true; }

# ---------------------------------------------------------------- positive: execute
# A logging shim in front of the real timeout (Phase 13 rule 2: every AWS call under timeout).
REAL_TIMEOUT="$(command -v timeout)"
mkdir -p "${T}/shim"
printf '#!/usr/bin/env bash\nprintf "%%s\\n" "$*" >>"${FAKE_DIR}/timeout.log"\nexec %q "$@"\n' "$REAL_TIMEOUT" >"${T}/shim/timeout"
chmod +x "${T}/shim/timeout"
fake_success
reset_fake_logs
rm -f "${FAKE_DIR}/timeout.log"
out="${T}/wf-exec.out"
run_ok "workflow execute" "$out" env PATH="${T}/shim:${PATH}" "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --execute --approval-record "$REC" \
  --dblp-sha256 "$DBLP_HEX" --report-dir "${T}/report"
n_aws="$(grep -c . "${FAKE_DIR}/aws.log")"
n_timed="$(grep -c '^--foreground -k 30 120 aws ' "${FAKE_DIR}/timeout.log" || true)"
[[ "$n_aws" -gt 0 && "$n_aws" == "$n_timed" ]] || fail "AWS calls ${n_aws}, under timeout ${n_timed}: $(cat "${FAKE_DIR}/timeout.log" 2>/dev/null)"
ok "every one of the ${n_aws} AWS CLI calls of the execute path runs under timeout --foreground -k 30 120 (KILL 30 s after the TERM, P13-R1-10)"
has "$out" "SUCCEEDED; report ${T}/report; the state machine terminated its cluster"
has "$out" "hadoop run: run-20261116T000000Z-abcdef01"
[[ "$(starts)" == 1 ]] || fail "expected exactly one start-execution: $(aws_calls)"
aws_calls | grep -q "^stepfunctions start-execution --region us-east-1 --state-machine-arn ${SM} --name course-snapshot-test-a1-" ||
  fail "start-execution arguments: $(aws_calls)"
cmp -s "${FAKE_DIR}/start-input.json" "${T}/report/execution-input.json" || fail "the started input differs from the reported input"
[[ "$(grep -c '^stepfunctions describe-execution .*--query status ' "${FAKE_DIR}/aws.log")" == 3 ]] || fail "expected 3 status polls: $(aws_calls)"
[[ "$(wc -l <"${FAKE_DIR}/sleep.log" | tr -d ' ')" == 2 && "$(sort -u "${FAKE_DIR}/sleep.log")" == 30 ]] || fail "polling sleeps: $(cat "${FAKE_DIR}/sleep.log")"
ok "execute: one start-execution with the reported input, polled every 30 s until SUCCEEDED (3 polls, 2 sleeps)"
if aws_calls | grep -Ev '^(s3api head-object|s3api list-objects-v2|stepfunctions start-execution|stepfunctions describe-execution|s3 cp) ' | grep -q .; then
  fail "unexpected AWS call: $(aws_calls)"
fi
aws_calls | grep -q "^s3api head-object --region us-east-1 --bucket example-artifact-bucket --key ${RUN_DIR}_SUCCESS$" || fail "no _SUCCESS check"
aws_calls | grep -q "^s3 cp --region us-east-1 s3://example-artifact-bucket/${RUN_DIR}_run-manifest.json " || fail "no manifest copy"
ok "the only write is start-execution; outputs checked read-only (_SUCCESS, manifest copy)"
jq -e --arg sm "$SM" '.engine == "workflow" and .environment == "course" and .datasetSnapshot == "snapshot-test" and .attempt == 1
  and (.executionArn | startswith("arn:aws:states:")) and .approvalRecord == "docs/agent-runs/test/human-gate-pipeline.md"
  and .execution.status == "SUCCEEDED"' "${T}/report/run-summary.json" >/dev/null || fail "run-summary.json: $(cat "${T}/report/run-summary.json")"
[[ "$(jq -r .executor "${T}/report/_run-manifest.json")" == hadoop-job-runner ]] || fail "manifest not copied"
ok "report: run-summary.json (execution, record, cost) and _run-manifest.json"
# README Phase 13 work order item 6: dataset snapshot, run IDs, configuration, output locations.
jq -e --arg sm "$SM" --arg head "$(head_of)" --arg run "s3://example-artifact-bucket/${RUN_DIR}" '
  .gitSha == $head and .region == "us-east-1" and .stateMachineArn == $sm
  and (.configuration | del(.hadoopClientHeapEvidence)) == {instanceType: "m6g.xlarge", maxNodes: 2, maxMinutes: 60, executionTimeoutSeconds: 3600, runHadoop: true,
    runSpark: false, hadoopJarKey: "jars/scholarchain-hadoop-assembly.jar", sparkJarKey: null, executionInput: "execution-input.json",
    capacityMode: "fixed", hadoopClientHeapMbDeclared: 3072, hadoopMaxCandidatesPerMember: 0}
  and (.configuration.hadoopClientHeapEvidence | startswith("declared: SC_EMR_HADOOP_CLIENT_HEAP_MB as given by the caller")
    and contains("authoritative: the -XX:MaxHeapSize=<bytes> line at the top of the Hadoop step'"'"'s stdout"))
  and .runIds.executionArn == .executionArn and .runIds.hadoopRunId == "run-20261116T000000Z-abcdef01" and .runIds.emrClusterId == "j-FAKE123"
  and (.outputs | del(.jsonlExport, .stepLogs)) == {outputRoot: "s3://example-artifact-bucket/bounded-run/course/out/attempt-1", hadoopRunUri: $run, hadoopManifest: "_run-manifest.json"}' \
  "${T}/report/run-summary.json" >/dev/null || fail "item 6 fields of run-summary.json: $(cat "${T}/report/run-summary.json")"
ok "item 6: run-summary.json records the commit, Region, state machine, configuration (bounds, steps, jar, input file, capacity mode, client heap), run IDs (with the EMR cluster) and output locations"
# P15-WO-06: the DBLP input (object, S3 checksum verified against --dblp-sha256, bytes) and the
# expected Phase 4 export (keyed by snapshot and run ID) are recorded for the experiment collector.
jq -e --arg h "$DBLP_HEX" '.inputs.dblp == {object: "dblp-2026-11-01-sample.xml",
    uri: "s3://example-artifact-bucket/bounded-run/course/inputs/dblp/dblp-2026-11-01-sample.xml", release: "2026-11-01",
    expectedSha256: $h, s3Sha256: $h, bytes: 8388608, sha256Verified: true}
  and .outputs.jsonlExport.root == "s3://example-curated-bucket/curated/hadoop" and .outputs.jsonlExport.keyedBy == ["snapshot", "runId"]
  and .outputs.jsonlExport.uri == "s3://example-curated-bucket/curated/hadoop/snapshot-test/run-20261116T000000Z-abcdef01/phase4-jsonl/"
  and .outputs.jsonlExport.manifest == .outputs.jsonlExport.uri + "export-manifest.json"
  and (.outputs.jsonlExport.onFailure | test("new --attempt"))
  and .outputs.stepLogs == "<logs bucket>/logs/emr/j-FAKE123/steps/<stepId>/stdout.gz"' "${T}/report/run-summary.json" >/dev/null ||
  fail "P15-WO-06 fields of run-summary.json: $(cat "${T}/report/run-summary.json")"
aws_calls | grep -qxF "s3api head-object --region us-east-1 --bucket example-artifact-bucket --key ${DBLP_KEY} --checksum-mode ENABLED --output json" ||
  fail "no checksum head-object of the DBLP key: $(aws_calls)"
dblp_l="$(line_in "${FAKE_DIR}/aws.log" "--key ${DBLP_KEY} --checksum-mode")"
start_l="$(line_in "${FAKE_DIR}/aws.log" "stepfunctions start-execution")"
((dblp_l < start_l)) || fail "the DBLP check came after start-execution"
ok "P15-WO-06: the DBLP object's S3 SHA-256 is checked against --dblp-sha256 before start-execution; run-summary.json records it, the expected export URI and manifest, the cluster ID and its step-log location"
jq -e --arg h "s3://example-curated-bucket/curated/hadoop" '
  (.hadoopArgs | index("--export-jsonl-root")) as $i | $i != null and .hadoopArgs[$i + 1] == $h
  and (.hadoopArgs | length) <= 64 and .capacityMode == "fixed"
  and (.hadoopArgs | index("--attempt")) as $a | .hadoopArgs[$a + 1] == "1"
  and (.hadoopArgs[1] | endswith("/out/attempt-1"))' "${FAKE_DIR}/start-input.json" >/dev/null ||
  fail "the started input lacks the export root, the capacity mode or the attempt: $(cat "${FAKE_DIR}/start-input.json")"
ok "P15-WO-06: the started input carries capacityMode fixed, --export-jsonl-root s3://<curated>/curated/hadoop, and the same attempt in the output root and --attempt ($(jq '.hadoopArgs | length' "${FAKE_DIR}/start-input.json") hadoopArgs <= 64)"

# ---------------------------------------------------------------- failure after start
fake_success
printf 'RUNNING\nFAILED\n' >"${FAKE_DIR}/exec-statuses"
run_refused "execution FAILED" "execution ended FAILED" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --execute --approval-record "$REC" --report-dir "${T}/r-failed"
[[ "$(jq -r .status "${T}/r-failed/execution.json")" == FAILED ]] || fail "execution.json not written on failure"
has "${T}/refused.out" "rerun only with a NEW --attempt (attempt 1's output and any partial phase4-jsonl objects under s3://example-curated-bucket/curated/hadoop/snapshot-test/ stay)"
ok "a failed execution leaves execution.json as evidence and says to rerun with a new --attempt (P15-WO-01 review finding 1)"
# After the failed attempt 1 its output root is not empty, so the same attempt is refused before
# start-execution: a rerun always gets a new attempt, so a new run ID and a new export folder.
fake_success
echo 3 >"${FAKE_DIR}/existing-count"
reset_fake_logs
run_refused "same attempt after a failed run" "is not empty; use a new --attempt (a failed attempt's output and any partial phase4-jsonl export stay; nothing is deleted)" \
  env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --execute --approval-record "$REC" --report-dir "${T}/r-again"
[[ "$(starts)" == 0 ]] || fail "the same attempt was started again: $(aws_calls)"
ok "the attempt of a failed run is refused before start-execution (a fresh --attempt is required)"
fake_success
printf '%s\n%s\n' "$RUN_DIR" "bounded-run/course/out/attempt-1/snapshot-test/run-other/" | tr '\n' '\t' >"${FAKE_DIR}/run-prefixes"
run_refused "two run directories" "expected exactly one run directory" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --execute --approval-record "$REC" --report-dir "${T}/r-two"
fake_success
echo "${RUN_DIR}_SUCCESS" >"${FAKE_DIR}/missing-keys"
run_refused "no _SUCCESS" "_SUCCESS missing under" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --execute --approval-record "$REC" --report-dir "${T}/r-nosuccess"
fake_success
jq -n '{executor: "local", datasetSnapshot: "snapshot-test"}' >"${FAKE_DIR}/manifest.json"
run_refused "manifest executor" "manifest executor is not hadoop-job-runner" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --execute --approval-record "$REC" --report-dir "${T}/r-exec"
fake_success
jq -n '{executor: "hadoop-job-runner", datasetSnapshot: "other"}' >"${FAKE_DIR}/manifest.json"
run_refused "manifest snapshot" "manifest datasetSnapshot differs" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --execute --approval-record "$REC" --report-dir "${T}/r-snap"

# ---------------------------------------------------------------- refusals before start-execution
fake_success
reset_fake_logs
echo 1 >"${FAKE_DIR}/existing-count"
run_refused "output prefix not empty" "is not empty; use a new --attempt" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --execute --approval-record "$REC" --report-dir "${T}/r1"
fake_success
echo "bounded-run/course/inputs/dtd/dblp-2023-06-28.dtd" >"${FAKE_DIR}/missing-keys"
run_refused "missing input" "missing input in S3: s3://example-artifact-bucket/bounded-run/course/inputs/dtd/dblp-2023-06-28.dtd" \
  env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --execute --approval-record "$REC" --report-dir "${T}/r2"
fake_success
run_refused "record without engine: workflow" "record lacks 'engine: workflow'" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --execute \
  --approval-record docs/agent-runs/test/human-gate-pipeline-no-engine.md --report-dir "${T}/r3"
run_refused "unset variables" "unset environment variables: SC_PIPELINE_STATE_MACHINE_ARN" bash "$SCRIPT" "${WF[@]}" --execute --approval-record "$REC"
run_refused "no approval record" "--approval-record is required with --execute" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --execute
run_refused "attempt above the state machine's bound (P12-R1-16)" "--attempt 100 is outside the state machine's range 1..99" \
  env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --attempt 100
run_refused "attempt far above the bound" "outside the state machine's range 1..99" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --attempt 99999999999999999999
run_refused "snapshot longer than 64" "--snapshot is longer than the state machine's 64 characters" \
  env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --snapshot "$(printf 's%.0s' {1..65})"
run_refused "a '.' key segment" "may not contain a '.' segment" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --run-spark --spark-jar-key jars/./s.jar
# P15-WO-06: capacity mode, its node bound and its approval; the DBLP object and its checksum.
run_refused "record without capacity" "record 'capacity: ' does not match --capacity fixed" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --execute \
  --approval-record docs/agent-runs/test/human-gate-pipeline-no-capacity.md --report-dir "${T}/r-nocap"
run_refused "managed record, fixed run" "record 'capacity: managed' does not match --capacity fixed" \
  env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --approval-record "$REC_MANAGED"
run_refused "managed with the fixed node bound" "differs from the state machine's node bound 3 for --capacity managed" \
  env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --capacity managed --max-instances 2
run_refused "fixed with the managed node bound" "differs from the state machine's node bound 2 for --capacity fixed" \
  env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --max-instances 3
run_refused "managed without scale-out nodes" "--capacity managed needs scale-out nodes" \
  env "${WF_ENV[@]}" SC_EMR_MAX_NODES=2 bash "$SCRIPT" "${WF[@]}" --capacity managed --max-instances 2
run_refused "unset SC_CURATED_BUCKET on execute" "SC_CURATED_BUCKET" env "${WF_ENV[@]}" SC_CURATED_BUCKET= bash "$SCRIPT" "${WF[@]}" --execute --approval-record "$REC"
fake_success
jq -n --arg k "$DBLP_KEY" --arg c "$DBLP_B64" '{($k): {ContentLength: 8388608, ChecksumSHA256: $c}}' >"${FAKE_DIR}/head-objects.json"
run_refused "DBLP checksum mismatch" "has sha256 ${DBLP_HEX}, not the expected --dblp-sha256 $(printf '%064d' 0)" \
  env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --execute --approval-record "$REC" --dblp-sha256 "$(printf '%064d' 0)" --report-dir "${T}/r-sum"
jq -n --arg k "$DBLP_KEY" '{($k): {ContentLength: 8388608}}' >"${FAKE_DIR}/head-objects.json"
run_refused "DBLP object without an S3 checksum" "has no SHA-256 checksum in S3, so --dblp-sha256 cannot be verified" \
  env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --execute --approval-record "$REC" --dblp-sha256 "$DBLP_HEX" --report-dir "${T}/r-nosum"
fake_success
echo "bounded-run/course/inputs/dblp/dblp-2026-11-01-prefix-50k.xml" >"${FAKE_DIR}/missing-keys"
run_refused "DBLP prefix not staged" "missing input in S3: s3://example-artifact-bucket/bounded-run/course/inputs/dblp/dblp-2026-11-01-prefix-50k.xml (stage it with scripts/stage-dblp-prefix.sh)" \
  env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --execute --approval-record "$REC" --dblp-object dblp-2026-11-01-prefix-50k.xml --report-dir "${T}/r-nodblp"
run_refused "workflow snapshot starting with a dot" "--snapshot must match" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --snapshot .s
[[ "$(starts)" == 0 ]] || fail "a refusal started an execution: $(aws_calls)"
ok "no refusal started an execution"
out="${T}/wf-99.out"
run_ok "attempt 99" "$out" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --attempt 99
has "$out" '"attempt": 99'
ok "--attempt 99 (the bound) is accepted"

# P15-WO-06: Experiment B from the same stack: --capacity managed at the managed bound (3 nodes),
# approved by a record that says capacity: managed.
fake_success
reset_fake_logs
out="${T}/wf-managed.out"
run_ok "managed execute" "$out" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --capacity managed --max-instances 3 --snapshot snapshot-test \
  --execute --approval-record "$REC_MANAGED" --report-dir "${T}/report-managed"
jq -e '.capacityMode == "managed"' "${FAKE_DIR}/start-input.json" >/dev/null || fail "managed input: $(cat "${FAKE_DIR}/start-input.json")"
jq -e '.configuration.capacityMode == "managed" and .configuration.maxNodes == 3 and .inputs.dblp.sha256Verified == false
  and .inputs.dblp.s3Sha256 != null' "${T}/report-managed/run-summary.json" >/dev/null ||
  fail "managed run-summary.json: $(cat "${T}/report-managed/run-summary.json")"
has "$out" "capacity mode    : managed"
ok "P15-WO-06: --capacity managed --max-instances 3 starts one execution with capacityMode managed; without --dblp-sha256 the S3 checksum is recorded, not verified"
out="${T}/wf-snap.out"
run_ok "Phase 15 snapshot label" "$out" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --snapshot snapshot-2026-11-20
has "$out" '"snapshot": "snapshot-2026-11-20"'
ok "the Phase 15 snapshot label snapshot-2026-11-20 is accepted by the workflow engine"

# ---------------------------------------------------------------- P15-WO-06a review INFO (b): every driver input before start-execution
fake_success
reset_fake_logs
run_ok "workflow execute, all inputs present" "${T}/wf-inputs.out" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --execute --approval-record "$REC" --report-dir "${T}/r-inputs"
for k in openalex/openalex-works-sample.jsonl openalex/openalex-authors-sample.jsonl crossref/crossref-works-sample.jsonl; do
  aws_calls | grep -qxF "s3api head-object --region us-east-1 --bucket example-artifact-bucket --key bounded-run/course/inputs/${k} --checksum-mode ENABLED --output json" ||
    fail "no checksum head-object of ${k}: $(aws_calls)"
done
in_l="$(line_in "${FAKE_DIR}/aws.log" "--prefix bounded-run/course/inputs/orcid/orcid-synthetic-9999-0000-0000-00")"
start_l="$(line_in "${FAKE_DIR}/aws.log" "stepfunctions start-execution")"
if [[ -z "$in_l" ]] || ((in_l >= start_l)); then fail "the ORCID inputs were not listed before start-execution: $(aws_calls)"; fi
fake_success
reset_fake_logs
echo "bounded-run/course/inputs/crossref/crossref-works-sample.jsonl" >"${FAKE_DIR}/missing-keys"
run_refused "workflow: crossref input missing" "missing input in S3: s3://example-artifact-bucket/bounded-run/course/inputs/crossref/crossref-works-sample.jsonl" \
  env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --execute --approval-record "$REC" --report-dir "${T}/r-cr"
fake_success
: >"${FAKE_DIR}/s3-objects" # the workflow engine lists the ORCID keys (P15-WO-16a)
run_refused "workflow: no ORCID inputs" "no ORCID synthetic inputs under s3://example-artifact-bucket/bounded-run/course/inputs/orcid/" \
  env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --execute --approval-record "$REC" --report-dir "${T}/r-orcid"
[[ "$(starts)" == 0 ]] || fail "a missing input still started an execution"
ok "P15-WO-06a INFO (b): the workflow engine head-checks the OpenAlex and Crossref inputs and lists the ORCID inputs before start-execution; a missing one is refused"

# ---------------------------------------------------------------- P15-WO-06a review finding 1: an attempt is used once
# The output root expires after 14 days, the export folder never does. The script refuses an
# attempt that an earlier Hadoop run of the same environment and snapshot claimed in this
# repository's evidence (attempt-claim.json, run-summary.json), before any AWS call.
fake_success
reset_fake_logs
FIRST="${REPO}/build/bounded-run-report/course-first"
run_ok "first run of attempt 5" "${T}/a5.out" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --attempt 5 --execute --approval-record "$REC" --report-dir "$FIRST"
jq -e '.kind == "bounded-pipeline-attempt-claim" and .environment == "course" and .datasetSnapshot == "snapshot-test" and .attempt == 5
  and .runHadoop == true and .engine == "workflow" and .outputRoot == "s3://example-artifact-bucket/bounded-run/course/out/attempt-5"
  and .exportRoot == "s3://example-curated-bucket/curated/hadoop"' "${FIRST}/attempt-claim.json" >/dev/null ||
  fail "attempt-claim.json: $(cat "${FIRST}/attempt-claim.json" 2>/dev/null)"
# P15-WO-06b (R1): the same claim is in the fixed ledger, create-only, with the report directory.
cmp -s "${CLAIMS}/course/snapshot-test/attempt-5.json" "${FIRST}/attempt-claim.json" || fail "the ledger entry differs from the report claim"
jq -e --arg r "$FIRST" '.reportDir == $r' "${CLAIMS}/course/snapshot-test/attempt-5.json" >/dev/null || fail "ledger reportDir"
KEEP_CLAIMS=1 fake_success # the output root is empty again, as after the 14-day expiry
reset_fake_logs
run_refused "attempt 5 again after the output root expired" \
  "attempt 5 of snapshot snapshot-test (env course) was already used by a Hadoop run (build/bounded-run-report/claims/course/snapshot-test/attempt-5.json)" \
  env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --attempt 5 --execute --approval-record "$REC" --report-dir "${T}/r-a5"
has "${T}/refused.out" "use a new --attempt"
no_aws_calls "a used attempt"
# Without the ledger entry the report directory's claim is still found by the scan.
rm -f "${CLAIMS}/course/snapshot-test/attempt-5.json"
run_refused "attempt 5, report claim only" "(build/bounded-run-report/course-first/attempt-claim.json)" \
  env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --attempt 5
# R1 / review condition C4: a --report-dir outside build/bounded-run-report/ and docs/agent-runs/
# is no longer a blind spot: the ledger entry is written whatever --report-dir is.
KEEP_CLAIMS=1 fake_success
reset_fake_logs
run_ok "attempt 10 with a report dir outside the scanned trees" "${T}/a10.out" \
  env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --attempt 10 --execute --approval-record "$REC" --report-dir "${T}/outside/a10"
[[ -f "${T}/outside/a10/attempt-claim.json" && -f "${CLAIMS}/course/snapshot-test/attempt-10.json" ]] || fail "attempt 10: claim and ledger entry"
KEEP_CLAIMS=1 fake_success
reset_fake_logs
run_refused "attempt 10 again (its report dir is outside the scanned trees)" \
  "was already used by a Hadoop run (build/bounded-run-report/claims/course/snapshot-test/attempt-10.json)" \
  env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --attempt 10 --execute --approval-record "$REC" --report-dir "${T}/outside/a10-again"
no_aws_calls "attempt 10 again"
# A relative --report-dir is refused (dry run and execute), before any AWS call.
run_refused "relative --report-dir (dry run)" "--report-dir must be an absolute path (got 'rel/report')" \
  env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --attempt 11 --report-dir rel/report
run_refused "relative --report-dir (execute)" "--report-dir must be an absolute path (got './r')" \
  env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --attempt 11 --execute --approval-record "$REC" --report-dir ./r
run_refused "relative --report-dir (direct engine)" "--report-dir must be an absolute path (got 'r')" \
  bash "$SCRIPT" --env course --snapshot snapshot-test --instance-type m6g.xlarge --report-dir r
no_aws_calls "relative report dirs"
[[ ! -e "${REPO}/rel" && ! -e "${REPO}/r" ]] || fail "a relative report dir was created"
# An archived ledger entry (archive-evidence.sh copies build/bounded-run-report/*) counts too.
ARCHL="${REPO}/docs/agent-runs/test/verification/evidence-y/runs/build/bounded-run-report/claims/course/snapshot-test"
mkdir -p "$ARCHL"
jq -n '{kind: "bounded-pipeline-attempt-claim", environment: "course", datasetSnapshot: "snapshot-test", attempt: 12, runHadoop: true, engine: "workflow"}' >"${ARCHL}/attempt-12.json"
run_refused "attempt 12 in an archived ledger" \
  "was already used by a Hadoop run (docs/agent-runs/test/verification/evidence-y/runs/build/bounded-run-report/claims/course/snapshot-test/attempt-12.json)" \
  env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --attempt 12
ok "P15-WO-06b R1: every claim is also written to the fixed ledger build/bounded-run-report/claims/<env>/<snapshot>/attempt-<n>.json whatever --report-dir is (a report dir outside the scanned trees is seen), archived ledger entries are found, a relative --report-dir is refused"
run_refused "attempt 5 again, dry run" "was already used by a Hadoop run" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --attempt 5
run_ok "attempt 6" "${T}/a6.out" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --attempt 6
run_ok "attempt 5 of another snapshot" "${T}/a5b.out" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --attempt 5 --snapshot snapshot-other
spark_sa 5
run_ok "attempt 5, Spark only" "${T}/a5s.out" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --attempt 5 --no-hadoop --run-spark --spark-jar-key jars/spark.jar "${SA[@]}"
# A run-summary.json in a committed evidence archive counts too.
ARCH="${REPO}/docs/agent-runs/test/verification/evidence-x/runs/build/bounded-run-report/course-old"
mkdir -p "$ARCH"
jq -n '{engine: "workflow", environment: "course", datasetSnapshot: "snapshot-test", attempt: 7, configuration: {runHadoop: true}}' >"${ARCH}/run-summary.json"
run_refused "attempt 7 recorded in an evidence archive" \
  "attempt 7 of snapshot snapshot-test (env course) was already used by a Hadoop run (docs/agent-runs/test/verification/evidence-x/runs/build/bounded-run-report/course-old/run-summary.json)" \
  env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --attempt 7
# A refusal before the first AWS write claims nothing; a failed start-execution keeps its claim.
KEEP_CLAIMS=1 fake_success
echo "bounded-run/course/inputs/crossref/crossref-works-sample.jsonl" >"${FAKE_DIR}/missing-keys"
run_refused "attempt 8 refused before any write" "missing input in S3" \
  env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --attempt 8 --execute --approval-record "$REC" --report-dir "${REPO}/build/bounded-run-report/course-a8"
[[ ! -e "${REPO}/build/bounded-run-report/course-a8/attempt-claim.json" && ! -e "${CLAIMS}/course/snapshot-test/attempt-8.json" ]] ||
  fail "a refusal before any write claimed attempt 8"
run_ok "attempt 8 after the refusal" "${T}/a8.out" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --attempt 8
KEEP_CLAIMS=1 fake_success
run_refused "attempt 9, start-execution fails" "start-execution failed" \
  env "${WF_ENV[@]}" FAKE_AWS_FAIL="stepfunctions start-execution" bash "$SCRIPT" "${WF[@]}" --attempt 9 --execute --approval-record "$REC" \
  --report-dir "${REPO}/build/bounded-run-report/course-a9"
[[ -f "${REPO}/build/bounded-run-report/course-a9/attempt-claim.json" && -f "${CLAIMS}/course/snapshot-test/attempt-9.json" ]] ||
  fail "attempt 9 was not claimed before start-execution"
run_refused "attempt 9 again" "was already used by a Hadoop run" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --attempt 9
rm -rf "${REPO}/build" "${REPO}/docs/agent-runs/test/verification"
ok "P15-WO-06a finding 1: an attempt claimed by an earlier Hadoop run (attempt-claim.json written just before start-execution, or a run-summary.json in build/ or docs/agent-runs/) is refused before any AWS call; other attempts, snapshots and Spark-only runs are not; a refusal before the first write claims nothing"

# ---------------------------------------------------------------- P15-WO-06a review finding 5: composite checksum
fake_success
jq -n --arg k "$DBLP_KEY" '{($k): {ContentLength: 8388608, ChecksumSHA256: "ungWv48Bz+pBQUDeXa4iI7ADYaOWF3qctBD/YfIAFa0=-2"}}' >"${FAKE_DIR}/head-objects.json"
reset_fake_logs
run_refused "DBLP object with a composite checksum" \
  "has a composite (multipart) SHA-256 checksum 'ungWv48Bz+pBQUDeXa4iI7ADYaOWF3qctBD/YfIAFa0=-2', not a whole-file sha256; restage it with scripts/stage-dblp-prefix.sh" \
  env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --execute --approval-record "$REC" --report-dir "${T}/r-comp"
[[ "$(starts)" == 0 ]] || fail "a composite checksum still started an execution"
ok "P15-WO-06a finding 5: a composite (multipart) DBLP checksum is refused with a message before start-execution"

# ---------------------------------------------------------------- P15-WO-06a review finding 6: the direct engine's DBLP check
# The direct engine runs check_dblp_object after its other input checks and before create-cluster
# (the ORCID listing below is empty, so each case stops before any cluster).
D_ENV=(SC_ARTIFACT_BUCKET=example-artifact-bucket SC_CURATED_BUCKET=example-curated-bucket SC_EMR_SERVICE_ROLE=r SC_EMR_INSTANCE_PROFILE=p
  SC_EMR_SUBNET_ID=subnet-1 SC_EMR_LOG_URI=s3://example-logs/logs/emr/ SC_AWS_REGION=us-east-1)
D=(--env course --snapshot snapshot-test --instance-type m6g.xlarge --max-instances 2 --max-minutes 60 --execute
  --approval-record docs/agent-runs/test/human-gate-pipeline-no-engine.md --dblp-object dblp-2026-11-01-prefix-10k.xml)
D_KEY="bounded-run/course/inputs/dblp/dblp-2026-11-01-prefix-10k.xml"
fake_success
echo '{}' >"${FAKE_DIR}/list-counts.json"
echo "$D_KEY" >"${FAKE_DIR}/missing-keys"
reset_fake_logs
run_refused "direct: DBLP prefix not staged" "missing input in S3: s3://example-artifact-bucket/${D_KEY} (stage it with scripts/stage-dblp-prefix.sh)" \
  env "${D_ENV[@]}" bash "$SCRIPT" "${D[@]}" --report-dir "${T}/d1"
rm -f "${FAKE_DIR}/missing-keys"
jq -n --arg k "$D_KEY" --arg c "$DBLP_B64" '{($k): {ContentLength: 4096, ChecksumSHA256: $c}}' >"${FAKE_DIR}/head-objects.json"
run_refused "direct: DBLP checksum mismatch" "has sha256 ${DBLP_HEX}, not the expected --dblp-sha256 $(printf '%064d' 0)" \
  env "${D_ENV[@]}" bash "$SCRIPT" "${D[@]}" --dblp-sha256 "$(printf '%064d' 0)" --report-dir "${T}/d2"
reset_fake_logs
run_refused "direct: DBLP checksum verified, then stops at the empty ORCID listing" "no ORCID synthetic inputs" \
  env "${D_ENV[@]}" bash "$SCRIPT" "${D[@]}" --dblp-sha256 "$DBLP_HEX" --report-dir "${T}/d3"
has "${T}/refused.out" "dblp input: s3://example-artifact-bucket/${D_KEY} bytes=4096 sha256=${DBLP_HEX}"
aws_calls | grep -qxF "s3api head-object --region us-east-1 --bucket example-artifact-bucket --key ${D_KEY} --checksum-mode ENABLED --output json" ||
  fail "direct engine: no checksum head-object of the DBLP key: $(aws_calls)"
if aws_calls | grep -q '^emr '; then fail "direct engine: an EMR call was made: $(aws_calls)"; fi
ok "P15-WO-06a finding 6: the direct engine checks the DBLP object (missing, checksum mismatch, verified) with head-object --checksum-mode ENABLED before any EMR call"

# ---------------------------------------------------------------- P15-WO-06b R2: the direct engine's claim, filter and heap fields
# The whole direct --execute path against the fake EMR (scripts/test/fakes/aws: create-cluster
# keeps its steps and bounds for the read-back; the cluster ends TERMINATED, the step COMPLETED).
D_RUN_DIR="bounded-run/course/out/attempt-3/snapshot-test/run-20261120T000000Z-direct01/"
fake_success
printf '%s\n' "$D_RUN_DIR" >"${FAKE_DIR}/run-prefixes"
jq -n --arg k "$D_KEY" --arg c "$DBLP_B64" '{($k): {ContentLength: 4096, ChecksumSHA256: $c}}' >"${FAKE_DIR}/head-objects.json"
reset_fake_logs
DREP="${T}/outside/direct-a3" # outside the scanned trees: only the ledger sees this run's claim
out="${T}/direct-exec.out"
run_ok "direct execute" "$out" env "${D_ENV[@]}" bash "$SCRIPT" "${D[@]}" --attempt 3 --dblp-sha256 "$DBLP_HEX" --report-dir "$DREP"
has "$out" "OK: run run-20261120T000000Z-direct01"
[[ "$(aws_calls | grep -c '^emr create-cluster ')" == 1 ]] || fail "expected one create-cluster: $(aws_calls)"
jq -e '.[0].Args[0:3] == ["timeout", "--kill-after=60", "3000"] and .[0].Args[3:5] == ["env", "HADOOP_CLIENT_OPTS=-Xmx3072m -XX:+PrintCommandLineFlags"]' \
  "${FAKE_DIR}/created-steps.json" >/dev/null || fail "direct step argv: $(cat "${FAKE_DIR}/created-steps.json")"
# The claim (line before create-cluster): in the report dir and the fixed ledger, engine direct.
LEDGER3="${CLAIMS}/course/snapshot-test/attempt-3.json"
jq -e --arg r "$DREP" '.kind == "bounded-pipeline-attempt-claim" and .engine == "direct" and .attempt == 3 and .runHadoop == true
  and .environment == "course" and .datasetSnapshot == "snapshot-test" and .capacityMode == "fixed" and .reportDir == $r
  and .outputRoot == "s3://example-artifact-bucket/bounded-run/course/out/attempt-3"' "$LEDGER3" >/dev/null ||
  fail "direct ledger claim: $(cat "$LEDGER3" 2>/dev/null)"
cmp -s "$LEDGER3" "${DREP}/attempt-claim.json" || fail "the direct report claim differs from the ledger entry"
# The heap fields of the direct run-summary.json (declared value and where the authoritative one is).
jq -e '.engine == "direct" and .attempt == 3 and .clusterId == "j-FAKEDIRECT1" and .capacityMode == "fixed"
  and .hadoopClientHeapMbDeclared == 3072
  and (.hadoopClientHeapEvidence | startswith("declared: the -Xmx this script put in the step argv (HADOOP_CLIENT_ENV)")
    and contains("authoritative: the -XX:MaxHeapSize=<bytes> line at the top of the Hadoop step stdout"))
  and .stepLogs == "s3://example-logs/logs/emr/j-FAKEDIRECT1/steps/<stepId>/stdout.gz"
  and .inputs.dblp.sha256Verified == true
  and .jsonlExport.sortSpill.key == "scholarchain.jsonl-export.spill-dir" and .jsonlExport.sortSpill.setByThisScript == false
  and (.jsonlExport.sortSpill.effective | startswith("default: java.io.tmpdir"))' "${DREP}/run-summary.json" >/dev/null ||
  fail "direct run-summary.json: $(cat "${DREP}/run-summary.json")"
ok "R2: the direct engine runs end to end against the fake EMR; its claim is written to the report dir and the ledger before create-cluster; run-summary.json carries hadoopClientHeapMbDeclared 3072, its evidence note, and the export's sort-spill record (P15-WO-06b item 5)"
# The claim comes before create-cluster: a failed create-cluster keeps it, and the attempt is used.
fake_success
jq -n --arg k "$D_KEY" --arg c "$DBLP_B64" '{($k): {ContentLength: 4096, ChecksumSHA256: $c}}' >"${FAKE_DIR}/head-objects.json"
reset_fake_logs
run_refused "direct attempt 4, create-cluster fails" "create-cluster failed (fake)" \
  env "${D_ENV[@]}" FAKE_EMR_CREATE_RC=255 bash "$SCRIPT" "${D[@]}" --attempt 4 --report-dir "${T}/outside/direct-a4"
aws_calls | grep -q '^emr create-cluster ' || fail "create-cluster was not reached: $(aws_calls)"
jq -e '.engine == "direct" and .attempt == 4' "${CLAIMS}/course/snapshot-test/attempt-4.json" >/dev/null || fail "attempt 4 not claimed before create-cluster"
reset_fake_logs
run_refused "direct attempt 4 again" "attempt 4 of snapshot snapshot-test (env course) was already used by a Hadoop run (build/bounded-run-report/claims/course/snapshot-test/attempt-4.json)" \
  env "${D_ENV[@]}" bash "$SCRIPT" "${D[@]}" --attempt 4 --report-dir "${T}/outside/direct-a4b"
no_aws_calls "direct attempt 4 again"
# The .engine == "direct" filter: a direct run-summary.json (no kind, no configuration.runHadoop)
# in the scanned trees marks its attempt used, with no claim file anywhere.
rm -rf "$CLAIMS"
mkdir -p "${REPO}/build/bounded-run-report/course-direct-old"
cp "${DREP}/run-summary.json" "${REPO}/build/bounded-run-report/course-direct-old/run-summary.json"
jq -e 'has("kind") or has("configuration") | not' "${REPO}/build/bounded-run-report/course-direct-old/run-summary.json" >/dev/null ||
  fail "the direct summary unexpectedly has kind or configuration"
run_refused "direct attempt 3, only a direct run-summary.json" \
  "attempt 3 of snapshot snapshot-test (env course) was already used by a Hadoop run (build/bounded-run-report/course-direct-old/run-summary.json)" \
  bash "$SCRIPT" --env course --snapshot snapshot-test --instance-type m6g.xlarge --attempt 3
run_ok "direct attempt 3 of another environment" "${T}/d3dev.out" bash "$SCRIPT" --env dev --snapshot snapshot-test --attempt 3
rm -rf "${REPO}/build"
ok "R2: a direct create-cluster failure keeps the claim (the attempt is used); a direct run-summary.json alone marks its attempt used (the .engine == \"direct\" filter), for that environment only"

# ---------------------------------------------------------------- P15-WO-06b R4: a malformed, non-composite checksum
for bad in "${DBLP_B64%=}" "${DBLP_B64}=" "${DBLP_B64:0:20}!${DBLP_B64:21}" "${DBLP_B64}-x"; do
  fake_success
  jq -n --arg k "$DBLP_KEY" --arg c "$bad" '{($k): {ContentLength: 8388608, ChecksumSHA256: $c}}' >"${FAKE_DIR}/head-objects.json"
  reset_fake_logs
  run_refused "DBLP checksum '${bad}'" "has an unexpected ChecksumSHA256 '${bad}'" \
    env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --execute --approval-record "$REC" --dblp-sha256 "$DBLP_HEX" --report-dir "${T}/r-bad"
  [[ "$(starts)" == 0 ]] || fail "a malformed checksum still started an execution"
done
ok "R4: malformed non-composite DBLP checksums (no padding, extra padding, a non-base64 character, a non-numeric suffix; each a corruption of the right value) are refused with a message before start-execution"

# ---------------------------------------------------------------- P15-WO-16: Spark-only execute after the Hadoop stage
# The A and B stage runs start the Spark step as a second execution with the SAME --attempt as the
# Hadoop step (experiments/pipeline/integrated_run.py), whose output root out/attempt-1/ the Hadoop
# step has filled. Before P15-WO-16 the emptiness check of that root refused every such run.
fake_success
echo 5 >"${FAKE_DIR}/existing-count" # the Hadoop step of attempt 1 wrote its output root
jq -n '{output: ({clusterId: "j-FAKESPARK", snapshot: "snapshot-test", attempt: 1, ranHadoop: false, ranSpark: true, terminated: true} | tojson)}' \
  >"${FAKE_DIR}/exec-detail.json"
reset_fake_logs
spark_sa 1
out="${T}/wf-spark-exec.out"
run_ok "Spark-only execute after the Hadoop stage of the same attempt" "$out" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" \
  --no-hadoop --run-spark "${SA[@]}" --execute --approval-record "$REC" --report-dir "${T}/r-spark"
[[ "$(starts)" == 1 ]] || fail "expected exactly one start-execution: $(aws_calls)"
if aws_calls | grep -F -- "--prefix bounded-run/course/out/attempt-1/" | grep -q .; then
  fail "a Spark-only run listed the Hadoop output root: $(aws_calls)"
fi
start_l="$(line_in "${FAKE_DIR}/aws.log" "stepfunctions start-execution")"
for k in bounded-run/course/inputs/jars/scholarchain-spark-assembly.jar "$APPCONF_KEY" "$SPCONF_KEY" "${RUN_DIR}_SUCCESS" "${RUN_DIR}_run-manifest.json" "${RT_KEYS[@]}"; do
  l="$(line_in "${FAKE_DIR}/aws.log" "s3api head-object --region us-east-1 --bucket example-artifact-bucket --key ${k}")"
  [[ -n "$l" && "$l" -lt "$start_l" ]] || fail "no head-object of ${k} before start-execution: $(aws_calls)"
done
jq -e --arg h "$EMPTY_HEX" '.runSpark == true and .runHadoop == false and (.sparkArgs | length) == 14
  and .sparkRuntimeSha256 == [$h, $h, $h]' "${FAKE_DIR}/start-input.json" >/dev/null ||
  fail "started input: $(cat "${FAKE_DIR}/start-input.json")"
jq -e --arg h "$HRUN" --arg e "$ERUN" '.configuration.runHadoop == false and .configuration.runSpark == true
  and .configuration.sparkJarKey == "jars/scholarchain-spark-assembly.jar" and .runIds.hadoopRunId == null and .runIds.emrClusterId == "j-FAKESPARK"
  and .inputs.dblp == null and .inputs.spark.rule == "spark-step-inputs/1" and .inputs.spark.mainClass == "org.scholarchain.spark.SparkAnalyticsMain"
  and .inputs.spark.hadoopRunDir == $h and .inputs.spark.hadoopFormat == "sequencefile" and .inputs.spark.resolutionRunDir == $e
  and .inputs.spark.config == "s3://example-artifact-bucket/bounded-run/course/inputs/config/application.conf"
  and .inputs.spark.sparkConfig == "s3://example-artifact-bucket/bounded-run/course/inputs/config/spark-analytics.conf"
  and .inputs.spark.outputRoot == "s3://example-graph-bucket/graph/spark/snapshot-test" and .inputs.spark.attempt == 1
  and (.inputs.spark.notChecked | test("resolutionRunDir"))
  and .inputs.sparkRuntime.rule == "spark-runtime/1" and (.inputs.sparkRuntime.files | length) == 3
  and ([.inputs.sparkRuntime.files[] | .expectedSha256 == $hx and .s3Sha256 == $hx and .sha256Verified == true] | all)
  and ([.inputs.sparkRuntime.files[].key] == $rt)' --arg hx "$EMPTY_HEX" --argjson rt "$(printf '%s\n' "${RT_KEYS[@]}" | jq -R . | jq -sc .)" \
  "${T}/r-spark/run-summary.json" >/dev/null ||
  fail "Spark-only run-summary.json: $(cat "${T}/r-spark/run-summary.json")"
[[ ! -e "${CLAIMS}/course/snapshot-test/attempt-1.json" && ! -e "${T}/r-spark/attempt-claim.json" ]] || fail "a Spark-only run claimed the Hadoop attempt"
ok "P15-WO-24: the Spark-only execution head-checks the three staged Spark-runtime objects before start-execution, passes the expected sha256 values as sparkRuntimeSha256 and records them (spark-runtime/1)"
ok "P15-WO-16: a Spark-only execution with the Hadoop stage's attempt starts although out/attempt-1/ is not empty (that root is not listed), head-checks the jar, both configuration documents and the Hadoop run's _SUCCESS and _run-manifest.json before start-execution, claims no attempt, and records the Spark inputs (spark-step-inputs/1) in run-summary.json"
for k in "$APPCONF_KEY" "$SPCONF_KEY" "${RUN_DIR}_SUCCESS" "${RUN_DIR}_run-manifest.json"; do
  fake_success
  echo "$k" >"${FAKE_DIR}/missing-keys"
  reset_fake_logs
  run_refused "Spark-only execute without ${k##*/}" "input in S3: s3://example-artifact-bucket/${k} (nothing started)" \
    env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --no-hadoop --run-spark "${SA[@]}" --execute --approval-record "$REC" --report-dir "${T}/r-spark-${k##*/}"
  [[ "$(starts)" == 0 ]] || fail "a missing Spark input still started an execution: $(aws_calls)"
done
ok "P15-WO-16: a missing configuration document or an incomplete Hadoop run refuses the Spark-only run before start-execution"
# The Hadoop step keeps its emptiness check (a run with both steps too).
fake_success
echo 1 >"${FAKE_DIR}/existing-count"
reset_fake_logs
run_refused "Hadoop and Spark, output root not empty" "is not empty; use a new --attempt" \
  env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --run-spark "${SA[@]}" --execute --approval-record "$REC" --report-dir "${T}/r-both"
[[ "$(starts)" == 0 ]] || fail "a run with the Hadoop step started on a non-empty output root"
ok "P15-WO-16: a run with the Hadoop step still refuses a non-empty output root"

# ---------------------------------------------------------------- P15-WO-16a (review finding 2b): staged-input checksums
fake_success
reset_fake_logs
run_ok "Hadoop execute with checksummed inputs" "${T}/wf-sums.out" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --execute --approval-record "$REC" \
  --dblp-sha256 "$DBLP_HEX" --report-dir "${T}/r-sums"
want_h="$(jq -n --arg d "$DBLP_KEY" --arg dc "$DBLP_B64" --arg c "$EMPTY_B64" '{
  "bounded-run/course/inputs/jars/scholarchain-hadoop-assembly.jar": $c, "bounded-run/course/inputs/bootstrap/fetch-dtd.sh": $c,
  "bounded-run/course/inputs/dtd/dblp-2023-06-28.dtd": $c, ($d): $dc,
  "bounded-run/course/inputs/openalex/openalex-works-sample.jsonl": $c, "bounded-run/course/inputs/openalex/openalex-authors-sample.jsonl": $c,
  "bounded-run/course/inputs/crossref/crossref-works-sample.jsonl": $c,
  "bounded-run/course/inputs/orcid/orcid-synthetic-9999-0000-0000-0000.xml": $c, "bounded-run/course/inputs/orcid/orcid-synthetic-9999-0000-0000-0019.xml": $c}')"
jq -e --argjson w "$want_h" '.inputs.checksumsSha256 == $w' "${T}/r-sums/run-summary.json" >/dev/null ||
  fail "Hadoop inputs.checksumsSha256: $(jq -c .inputs.checksumsSha256 "${T}/r-sums/run-summary.json")"
start_l="$(line_in "${FAKE_DIR}/aws.log" "stepfunctions start-execution")"
for k in $(jq -r 'keys[]' <<<"$want_h"); do
  l="$(line_in "${FAKE_DIR}/aws.log" "s3api head-object --region us-east-1 --bucket example-artifact-bucket --key ${k} --checksum-mode ENABLED --output json")"
  [[ -n "$l" && "$l" -lt "$start_l" ]] || fail "no checksum head-object of ${k} before start-execution: $(aws_calls)"
done
fake_success
echo 5 >"${FAKE_DIR}/existing-count"
reset_fake_logs
spark_sa 1
run_ok "Spark-only execute with checksummed inputs" "${T}/wf-sums-s.out" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --no-hadoop --run-spark "${SA[@]}" \
  --execute --approval-record "$REC" --report-dir "${T}/r-sums-s"
jq -e --arg c "$EMPTY_B64" '.inputs.checksumsSha256 == {"bounded-run/course/inputs/jars/scholarchain-spark-assembly.jar": $c,
  "bounded-run/course/inputs/config/application.conf": $c, "bounded-run/course/inputs/config/spark-analytics.conf": $c,
  "bounded-run/course/inputs/spark-runtime/spark-3.5.9-bin-hadoop3-scala2.13.tgz": $c,
  "bounded-run/course/inputs/spark-runtime/hadoop-aws-3.3.4.jar": $c,
  "bounded-run/course/inputs/spark-runtime/aws-java-sdk-bundle-1.12.262.jar": $c}' \
  "${T}/r-sums-s/run-summary.json" >/dev/null || fail "Spark inputs.checksumsSha256: $(jq -c .inputs.checksumsSha256 "${T}/r-sums-s/run-summary.json")"
ok "P15-WO-16a: every staged input is read with head-object --checksum-mode ENABLED before start-execution and recorded in run-summary.json inputs.checksumsSha256 (S3 key -> base64): 9 Hadoop inputs (each ORCID object), 6 Spark inputs (jar, both configuration documents and the three Spark-runtime files; the Hadoop run's _SUCCESS and manifest are not staged inputs)"
# Refused before start-execution: no checksum, a composite (multipart) checksum, a malformed one.
sum_refuse() { # sum_refuse <label> <key> <ChecksumSHA256 or "none"> <message> [extra args]
  local label="$1" k="$2" c="$3" msg="$4"
  shift 4
  fake_success
  if [[ "$c" == none ]]; then
    jq --arg k "$k" '.[$k] |= del(.ChecksumSHA256)' "${FAKE_DIR}/head-objects.json" >"${FAKE_DIR}/h.tmp"
  else
    jq --arg k "$k" --arg c "$c" '.[$k].ChecksumSHA256 = $c' "${FAKE_DIR}/head-objects.json" >"${FAKE_DIR}/h.tmp"
  fi
  mv "${FAKE_DIR}/h.tmp" "${FAKE_DIR}/head-objects.json"
  reset_fake_logs
  run_refused "$label" "$msg" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --execute --approval-record "$REC" --report-dir "${T}/r-sum-$RANDOM" "$@"
  [[ "$(starts)" == 0 ]] || fail "${label}: an execution was started: $(aws_calls)"
}
sum_refuse "Hadoop jar without a SHA-256 checksum" bounded-run/course/inputs/jars/scholarchain-hadoop-assembly.jar none \
  "s3://example-artifact-bucket/bounded-run/course/inputs/jars/scholarchain-hadoop-assembly.jar has no SHA-256 checksum in S3; restage it with one PUT and --checksum-algorithm SHA256"
sum_refuse "ORCID object without a SHA-256 checksum" "${ORCID_KEYS[1]}" none "s3://example-artifact-bucket/${ORCID_KEYS[1]} has no SHA-256 checksum in S3"
sum_refuse "DBLP object without a checksum (no --dblp-sha256)" "$DBLP_KEY" none "s3://example-artifact-bucket/${DBLP_KEY} has no SHA-256 checksum in S3"
sum_refuse "Crossref sample with a composite checksum" bounded-run/course/inputs/crossref/crossref-works-sample.jsonl "${EMPTY_B64}-3" \
  "has a composite (multipart) SHA-256 checksum '${EMPTY_B64}-3', not the file's sha256"
sum_refuse "DTD with a malformed checksum" bounded-run/course/inputs/dtd/dblp-2023-06-28.dtd "${EMPTY_B64%=}" "has an unexpected ChecksumSHA256"
spark_sa 1
sum_refuse "Spark configuration without a checksum" bounded-run/course/inputs/config/spark-analytics.conf none \
  "s3://example-artifact-bucket/bounded-run/course/inputs/config/spark-analytics.conf has no SHA-256 checksum in S3" --no-hadoop --run-spark "${SA[@]}"
sum_refuse "Spark runtime tarball without a checksum" "${RT_KEYS[0]}" none \
  "s3://example-artifact-bucket/${RT_KEYS[0]} has no SHA-256 checksum in S3" --no-hadoop --run-spark "${SA[@]}"
sum_refuse "hadoop-aws jar with a composite checksum" "${RT_KEYS[1]}" "${EMPTY_B64}-2" "has a composite (multipart) SHA-256 checksum" --no-hadoop --run-spark "${SA[@]}"
ok "P15-WO-16a: a staged input without a whole-object SHA-256 checksum (none, composite, malformed; Hadoop and Spark inputs, each ORCID object, the DBLP object without --dblp-sha256) is refused before start-execution"

# ---------------------------------------------------------------- P15-WO-24: Spark-runtime sha256 values
# The S3 SHA-256 of each staged runtime file must equal the human's expected value (SC_*_SHA256),
# before start-execution; the same values go to the state machine, whose wrapper checks the copies.
OTHER_HEX="ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
rt_case() { # rt_case <label> <message> <env assignment>...: a Spark-only execute that is refused
  local label="$1" msg="$2"
  shift 2
  fake_success
  echo 5 >"${FAKE_DIR}/existing-count"
  reset_fake_logs
  spark_sa 1
  run_refused "$label" "$msg" env "${WF_ENV[@]}" "$@" bash "$SCRIPT" "${WF[@]}" --no-hadoop --run-spark "${SA[@]}" \
    --execute --approval-record "$REC" --report-dir "${T}/r-rt-$RANDOM"
  [[ "$(starts)" == 0 ]] || fail "${label}: an execution was started: $(aws_calls)"
}
rt_case "tarball sha256 differs" "s3://example-artifact-bucket/${RT_KEYS[0]} has sha256 ${EMPTY_HEX}, not the expected SC_SPARK_TGZ_SHA256 ${OTHER_HEX} (nothing started)" \
  SC_SPARK_TGZ_SHA256="$OTHER_HEX"
rt_case "hadoop-aws sha256 differs" "not the expected SC_HADOOP_AWS_SHA256 ${OTHER_HEX}" SC_HADOOP_AWS_SHA256="$OTHER_HEX"
rt_case "SDK bundle sha256 differs" "not the expected SC_AWS_SDK_BUNDLE_SHA256 ${OTHER_HEX}" SC_AWS_SDK_BUNDLE_SHA256="$OTHER_HEX"
rt_case "SDK bundle sha256 unset" "unset environment variables: SC_AWS_SDK_BUNDLE_SHA256" SC_AWS_SDK_BUNDLE_SHA256=
spark_sa 1
reset_fake_logs
run_refused "uppercase sha256" "SC_HADOOP_AWS_SHA256 must be 64 lowercase hex characters" \
  env "${WF_ENV[@]}" SC_HADOOP_AWS_SHA256="$(tr a-f A-F <<<"$EMPTY_HEX")" bash "$SCRIPT" "${WF[@]}" --no-hadoop --run-spark "${SA[@]}"
no_aws_calls "malformed Spark-runtime sha256 (dry run)"
out="${T}/wf-rt-unset.out"
run_ok "Spark dry run without the runtime sha256 values" "$out" env "${WF_ENV[@]}" SC_SPARK_TGZ_SHA256= SC_HADOOP_AWS_SHA256= SC_AWS_SDK_BUNDLE_SHA256= \
  bash "$SCRIPT" "${WF[@]}" --no-hadoop --run-spark "${SA[@]}"
has "$out" "unset now        : SC_SPARK_TGZ_SHA256 SC_HADOOP_AWS_SHA256 SC_AWS_SDK_BUNDLE_SHA256"
has "$out" "spark runtime    : spark-runtime/1"
no_aws_calls "Spark dry run without the runtime sha256 values"
fake_success
reset_fake_logs
run_ok "Hadoop-only execute without the runtime sha256 values" "${T}/wf-rt-h.out" env "${WF_ENV[@]}" SC_SPARK_TGZ_SHA256= SC_HADOOP_AWS_SHA256= SC_AWS_SDK_BUNDLE_SHA256= \
  bash "$SCRIPT" "${WF[@]}" --execute --approval-record "$REC" --dblp-sha256 "$DBLP_HEX" --report-dir "${T}/r-rt-h"
jq -e 'has("sparkRuntimeSha256") | not' "${FAKE_DIR}/start-input.json" >/dev/null || fail "a Hadoop-only input carries sparkRuntimeSha256"
if aws_calls | grep -F "spark-runtime/" | grep -q .; then fail "a Hadoop-only run read the Spark runtime: $(aws_calls)"; fi
fake_success # clears the attempt claim of that Hadoop run for the cases below
ok "P15-WO-24: a Spark-runtime object whose S3 SHA-256 differs from SC_SPARK_TGZ_SHA256, SC_HADOOP_AWS_SHA256 or SC_AWS_SDK_BUNDLE_SHA256, or an unset value, refuses --execute before start-execution; a malformed value is refused before any AWS call; a dry run lists unset values; a Hadoop-only run neither needs nor reads them"
# Ties: the script's runtime file names are the Terraform wrapper's (modules/workflow spark_runtime).
for f in spark-3.5.9-bin-hadoop3-scala2.13.tgz hadoop-aws-3.3.4.jar aws-java-sdk-bundle-1.12.262.jar; do
  grep -qF "= \"${f}\"" "$TF_WORKFLOW" || fail "modules/workflow spark_runtime does not name ${f}"
  grep -qF "inputs/spark-runtime/${f}" "${REAL_ROOT}/scripts/README.md" || fail "scripts/README.md does not document the key spark-runtime/${f}"
done
grep -qxF 'readonly SPARK_RUNTIME_FILES=(spark-3.5.9-bin-hadoop3-scala2.13.tgz hadoop-aws-3.3.4.jar aws-java-sdk-bundle-1.12.262.jar)' "$SCRIPT" ||
  fail "SPARK_RUNTIME_FILES changed"
grep -qF 'prefix     = "s3://${var.artifact_bucket_name}/bounded-run/${var.environment}/inputs/spark-runtime/"' "$TF_WORKFLOW" ||
  fail "modules/workflow spark_runtime.prefix is not bounded-run/<env>/inputs/spark-runtime/"
ok "P15-WO-24 ties: SPARK_RUNTIME_FILES = modules/workflow spark_runtime file names, under bounded-run/<env>/inputs/spark-runtime/, each documented in scripts/README.md"

# ---------------------------------------------------------------- P15-WO-39: --hadoop-max-candidates-per-member and the B bounds
# The flag goes into the execution input as hadoopMaxCandidatesPerMember (always sent with the Hadoop
# step; 0 = off, the default); the state machine appends --max-candidates-per-member K after the
# hadoopArgs only when K > 0 (modules/workflow HadoopStepCapped). The hadoopArgs themselves never
# change, so K = 0 (given or not) gives exactly the step argv of Experiment A.
sc() { sed -n "s/^readonly $1=\([0-9]*\).*/\1/p" "$SCRIPT"; }
B_ENV=("${WF_ENV[@]}" SC_PIPELINE_MAX_SECONDS=8940)
B=(--engine workflow --env course --snapshot snapshot-test --instance-type m6g.xlarge --capacity managed --max-instances 3 --max-minutes 149)
in_of() { sed -n '/^execution input  :$/,/^Planned actions/p' "$1" | sed '1d;$d'; }
fake_success
reset_fake_logs
run_ok "K absent" "${T}/k-absent.out" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}"
run_ok "K 0" "${T}/k-0.out" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --hadoop-max-candidates-per-member 0
run_ok "K 5" "${T}/k-5.out" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --hadoop-max-candidates-per-member 5
in_of "${T}/k-absent.out" >"${T}/k-absent.json"
in_of "${T}/k-0.out" >"${T}/k-0.json"
in_of "${T}/k-5.out" >"${T}/k-5.json"
cmp -s "${T}/k-absent.json" "${T}/k-0.json" || fail "K 0 and K absent give different execution inputs: $(diff "${T}/k-absent.json" "${T}/k-0.json")"
jq -e '.hadoopMaxCandidatesPerMember == 0 and (.hadoopArgs | index("--max-candidates-per-member")) == null' "${T}/k-0.json" >/dev/null ||
  fail "K 0 input: $(cat "${T}/k-0.json")"
jq -e --slurpfile z "${T}/k-0.json" '.hadoopMaxCandidatesPerMember == 5 and .hadoopArgs == $z[0].hadoopArgs and (del(.hadoopMaxCandidatesPerMember) == ($z[0] | del(.hadoopMaxCandidatesPerMember)))' \
  "${T}/k-5.json" >/dev/null || fail "K 5 input differs from K 0 in more than hadoopMaxCandidatesPerMember: $(cat "${T}/k-5.json")"
has "${T}/k-0.out" "candidate cap    : off (hadoopMaxCandidatesPerMember 0; the driver argv is Experiment A's)"
has "${T}/k-5.out" "candidate cap    : --max-candidates-per-member 5 (hadoopMaxCandidatesPerMember 5; the state machine appends it after the hadoopArgs)"
ok "P15-WO-39: K absent and K 0 give the same execution input (hadoopMaxCandidatesPerMember 0, no flag in hadoopArgs); K 5 differs only in hadoopMaxCandidatesPerMember 5 (the hadoopArgs are identical; the state machine appends the flag)"
for bad in -1 251 05 1.5 abc "" 99999999999999999999; do
  run_refused "K '${bad}'" "--hadoop-max-candidates-per-member must be an integer 0..250" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --hadoop-max-candidates-per-member "$bad"
done
run_ok "K 250 (the bound)" "${T}/k-250.out" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --hadoop-max-candidates-per-member 250
in_of "${T}/k-250.out" | jq -e '.hadoopMaxCandidatesPerMember == 250' >/dev/null || fail "K 250 input"
spark_sa 1
run_refused "K 5 without the Hadoop step" "--hadoop-max-candidates-per-member 5 needs the Hadoop step (it is the PipelineDriver's --max-candidates-per-member); remove it with --no-hadoop" \
  env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --no-hadoop --run-spark "${SA[@]}" --hadoop-max-candidates-per-member 5
run_ok "K 0 without the Hadoop step" "${T}/k-0-spark.out" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --no-hadoop --run-spark "${SA[@]}" --hadoop-max-candidates-per-member 0
in_of "${T}/k-0-spark.out" | jq -e 'has("hadoopMaxCandidatesPerMember") | not' >/dev/null || fail "a Spark-only input carries hadoopMaxCandidatesPerMember"
run_refused "K 5 on the direct engine" "--hadoop-max-candidates-per-member 5 needs --engine workflow" \
  bash "$SCRIPT" --env course --snapshot snapshot-test --instance-type m6g.xlarge --hadoop-max-candidates-per-member 5
run_ok "K 0 on the direct engine" "${T}/k-0-direct.out" bash "$SCRIPT" --env course --snapshot snapshot-test --instance-type m6g.xlarge --hadoop-max-candidates-per-member 0
no_aws_calls "P15-WO-39 flag dry runs"
ok "P15-WO-39: --hadoop-max-candidates-per-member accepts integers 0..250 only (no sign, leading zero, fraction or overflow), is refused above 0 without the Hadoop step or on the direct engine, and a Spark-only input carries no cap field"
# B at the new bounds: managed, 3 nodes, the 8940 s worst case, --max-minutes 149 (ceil(8940 / 60)).
fake_success
reset_fake_logs
out="${T}/wf-b.out"
run_ok "B1-style execute (managed, K 5, worst case 8940 s)" "$out" env "${B_ENV[@]}" bash "$SCRIPT" "${B[@]}" --hadoop-max-candidates-per-member 5 \
  --execute --approval-record docs/agent-runs/test/human-gate-pipeline-b.md --report-dir "${T}/report-b"
jq -e '.hadoopMaxCandidatesPerMember == 5 and .capacityMode == "managed" and (.hadoopArgs | index("--max-candidates-per-member")) == null' \
  "${FAKE_DIR}/start-input.json" >/dev/null || fail "B started input: $(cat "${FAKE_DIR}/start-input.json")"
cmp -s "${FAKE_DIR}/start-input.json" "${T}/report-b/execution-input.json" || fail "B: the started input differs from the reported input"
jq -e '.configuration.hadoopMaxCandidatesPerMember == 5 and .configuration.maxMinutes == 149 and .configuration.executionTimeoutSeconds == 8940
  and .configuration.capacityMode == "managed" and .configuration.maxNodes == 3' "${T}/report-b/run-summary.json" >/dev/null ||
  fail "B run-summary.json: $(jq -c .configuration "${T}/report-b/run-summary.json")"
ok "P15-WO-39: a B1-style run (managed, 3 nodes, worst case 8940 s, --max-minutes 149) starts with hadoopMaxCandidatesPerMember 5 in the execution input and records it in run-summary.json configuration"
fake_success # clears the attempt claim of that run for the dry runs below
reset_fake_logs
# The record approves the cap by value: K 5 needs "hadoop-max-candidates-per-member: 5"; a record
# with the cap refuses K 0; another K is refused.
run_refused "K 5, record without the cap" "record 'hadoop-max-candidates-per-member: ' does not match --hadoop-max-candidates-per-member 5" \
  env "${B_ENV[@]}" bash "$SCRIPT" "${B[@]}" --hadoop-max-candidates-per-member 5 --execute --approval-record docs/agent-runs/test/human-gate-pipeline-b-nocap.md --report-dir "${T}/r-b-nocap"
run_refused "K 3, record approves 5" "record 'hadoop-max-candidates-per-member: 5' does not match --hadoop-max-candidates-per-member 3" \
  env "${B_ENV[@]}" bash "$SCRIPT" "${B[@]}" --hadoop-max-candidates-per-member 3 --approval-record docs/agent-runs/test/human-gate-pipeline-b.md
run_refused "K 0, record approves 5" "record 'hadoop-max-candidates-per-member: 5' approves a cap, but --hadoop-max-candidates-per-member is 0 (off)" \
  env "${B_ENV[@]}" bash "$SCRIPT" "${B[@]}" --approval-record docs/agent-runs/test/human-gate-pipeline-b.md
run_ok "K 0, record without the cap" "${T}/b-k0.out" env "${B_ENV[@]}" bash "$SCRIPT" "${B[@]}" --approval-record docs/agent-runs/test/human-gate-pipeline-b-nocap.md
[[ "$(starts)" == 0 ]] || fail "a cap/record mismatch started an execution: $(aws_calls)"
ok "P15-WO-39: the approval record approves the cap by value (K 5 needs 'hadoop-max-candidates-per-member: 5'; another K or K 0 with a cap line is refused before start-execution; K 0 needs no line)"
run_refused "B with --max-minutes 148" "--max-minutes 148 is below the state machine's worst case 8940s" env "${B_ENV[@]}" bash "$SCRIPT" "${B[@]/149/148}"
run_refused "workflow above the hard cap" "--max-minutes 151 exceeds the hard cap 150" env "${B_ENV[@]}" bash "$SCRIPT" "${B[@]/149/151}"
run_ok "workflow at the hard cap" "${T}/wf-150.out" env "${B_ENV[@]}" bash "$SCRIPT" "${B[@]/149/150}"
run_refused "B with an A record (max-minutes 60)" "--max-minutes 149 exceeds approved 60" env "${B_ENV[@]}" bash "$SCRIPT" "${B[@]}" --approval-record "$REC_MANAGED"
run_refused "direct engine keeps its 60-minute cap" "--max-minutes 61 exceeds the hard cap 60" \
  bash "$SCRIPT" --env course --snapshot snapshot-test --instance-type m6g.xlarge --max-minutes 61
run_ok "direct engine at 60 minutes" "${T}/d-60.out" bash "$SCRIPT" --env course --snapshot snapshot-test --instance-type m6g.xlarge --max-minutes 60
no_aws_calls "P15-WO-39 bound refusals"
ok "P15-WO-39: the workflow engine's hard cap is 150 minutes (151 refused, 150 accepted; --max-minutes must still cover the 8940 s worst case; an A record's max-minutes 60 refuses a B run); the direct engine keeps 60"
# Ties to modules/workflow: the bound and the flag name of HadoopStepCapped, the cap of the worst case.
tf_k="$(sed -n 's/^  max_candidates_per_member *= \([0-9]*\).*/\1/p' "$TF_WORKFLOW")"
[[ -n "$tf_k" && "$tf_k" == "$(sc HADOOP_MAX_CANDIDATES_MAX)" ]] || fail "K bound: Terraform '${tf_k}' vs script '$(sc HADOOP_MAX_CANDIDATES_MAX)'"
grep -qF "['--max-candidates-per-member', \$string(" "$TF_WORKFLOW" || fail "modules/workflow HadoopStepCapped does not append --max-candidates-per-member"
grep -qF '$k <= ${local.max_candidates_per_member} and' "$TF_WORKFLOW" || fail "the Validate state does not bound hadoopMaxCandidatesPerMember by max_candidates_per_member"
grep -qxF 'readonly HADOOP_CAP_FLAG="--max-candidates-per-member"' "$SCRIPT" || fail "the script's driver flag name changed"
tf_cap="$(sed -n 's/^  max_execution_seconds *= \([0-9]*\).*/\1/p' "$TF_WORKFLOW")"
[[ -n "$tf_cap" && "$tf_cap" == $(($(sc HARD_MAX_MINUTES) * 60)) ]] || fail "worst-case cap: Terraform '${tf_cap}' vs script HARD_MAX_MINUTES $(sc HARD_MAX_MINUTES) x 60"
grep -qF 'condition     = local.execution_timeout <= local.max_execution_seconds' "$TF_WORKFLOW" || fail "the bounds precondition no longer uses max_execution_seconds"
[[ "$(sc DIRECT_HARD_MAX_MINUTES)" == 60 ]] || fail "DIRECT_HARD_MAX_MINUTES changed"
ok "P15-WO-39 ties: HADOOP_MAX_CANDIDATES_MAX ${tf_k} = modules/workflow max_candidates_per_member, the Validate state's bound; HadoopStepCapped appends --max-candidates-per-member; HARD_MAX_MINUTES x 60 = modules/workflow max_execution_seconds ${tf_cap} (the precondition); the direct engine's cap stays 60"

# ---------------------------------------------------------------- input contract vs the Validate state
awk '/^  validate = <<-EOT$/ { on = 1; next } on && /^  EOT$/ { exit } on { print }' "$TF_WORKFLOW" >"${T}/validate.jsonata"
[[ -s "${T}/validate.jsonata" ]] || fail "Validate block not found in ${TF_WORKFLOW}"
grep -o '\$in\.[A-Za-z0-9]*' "${T}/validate.jsonata" | sed 's/^\$in\.//' | sort -u >"${T}/validate-fields"
out="${T}/wf-dry-h.out"
run_ok "hadoop dry run" "$out" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}"
sed -n '/^execution input  :$/,/^Planned actions/p' "$out" | sed '1d;$d' >"${T}/in-hadoop.json"
out="${T}/wf-dry-s.out"
spark_sa 1
run_ok "spark dry run" "$out" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --run-spark --spark-jar-key jars/spark.jar "${SA[@]}"
sed -n '/^execution input  :$/,/^Planned actions/p' "$out" | sed '1d;$d' >"${T}/in-both.json"
jq -r 'keys[]' "${T}/in-hadoop.json" "${T}/in-both.json" | sort -u >"${T}/script-fields"
diff "${T}/validate-fields" "${T}/script-fields" >"${T}/fields.diff" || fail "Validate fields and script fields differ: $(cat "${T}/fields.diff")"
ok "the script emits exactly the input fields the Validate state reads: $(tr '\n' ' ' <"${T}/script-fields")"
jq -e '[.hadoopJarKey, .bootstrapKey, .dtdKey, .sparkJarKey] | map(select(. != null)) | all(startswith("bounded-run/"))
  and all(split("/") | all(test("^[A-Za-z0-9._=-]+$") and . != "." and . != ".."))' "${T}/in-both.json" >/dev/null ||
  fail "keys break the Validate key rule: $(cat "${T}/in-both.json")"
grep -qF "\$substring(\$k, 0, 12) = 'bounded-run/'" "${T}/validate.jsonata" || fail "Validate key prefix changed"
grep -qF "/^[A-Za-z0-9._=-]+\$/" "${T}/validate.jsonata" || fail "Validate key segment rule changed"
ok "every emitted key satisfies the Validate key rule (bounded-run/ prefix, [A-Za-z0-9._=-] segments, no . or ..)"
tf_attempt="$(sed -n 's/.*\$in\.attempt <= \([0-9]*\).*/\1/p' "${T}/validate.jsonata")"
# P15-WO-06: ^[A-Za-z0-9][A-Za-z0-9._-]{0,N}$ allows N + 1 characters and is no looser than the
# P15-WO-01 intersection ^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$ (same classes, N <= 127).
tf_snap_rest="$(sed -n 's/.*\$contains(\$in\.snapshot, \/^\[A-Za-z0-9\]\[A-Za-z0-9._-\]{0,\([0-9]*\)}\$\/).*/\1/p' "${T}/validate.jsonata")"
[[ -n "$tf_snap_rest" ]] || fail "Validate snapshot rule is not ^[A-Za-z0-9][A-Za-z0-9._-]{0,N}$: $(grep snapshot "${T}/validate.jsonata")"
((tf_snap_rest <= 127)) || fail "Validate snapshot rule is looser than the P15-WO-01 intersection"
tf_snap=$((tf_snap_rest + 1))
grep -qF "readonly SNAPSHOT_RE='^[A-Za-z0-9][A-Za-z0-9._-]{0,127}\$'" "$SCRIPT" || fail "the script's snapshot rule is not the P15-WO-01 intersection"
# The capacity modes the Validate state accepts (capacity_modes with scale-out nodes) equal the script's.
tf_modes="$(sed -n 's/^  capacity_modes *= var.spot_task_max_nodes > 0 ? \(\[[^]]*\]\) : \["fixed"\]$/\1/p' "$TF_WORKFLOW" | jq -c .)"
sc_modes="$(sed -n 's/^readonly ALLOWED_CAPACITY=(\([^)]*\)).*/\1/p' "$SCRIPT" | tr ' ' '\n' | jq -sc .)"
[[ -n "$tf_modes" && "$tf_modes" == "$sc_modes" ]] || fail "capacity modes: Terraform '${tf_modes}' vs script '${sc_modes}'"
grep -qF '$in.capacityMode in ${jsonencode(local.capacity_modes)}' "$TF_WORKFLOW" || fail "Validate no longer checks capacityMode against capacity_modes"
ok "the script's capacity modes ${sc_modes} equal the Validate state's capacity_modes; the snapshot rules are within the P15-WO-01 intersection"
tf_args="$(sed -n 's/.*\$count(\$a) <= \([0-9]*\).*/\1/p' "${T}/validate.jsonata")"
sc() { sed -n "s/^readonly $1=\([0-9]*\).*/\1/p" "$SCRIPT"; }
[[ -n "$tf_attempt" && "$tf_attempt" == "$(sc WORKFLOW_MAX_ATTEMPT)" ]] || fail "attempt bound: Terraform '${tf_attempt}' vs script '$(sc WORKFLOW_MAX_ATTEMPT)'"
[[ -n "$tf_snap" && "$tf_snap" == "$(sc WORKFLOW_MAX_SNAPSHOT_CHARS)" ]] || fail "snapshot bound: Terraform '${tf_snap}' vs script '$(sc WORKFLOW_MAX_SNAPSHOT_CHARS)'"
[[ -n "$tf_args" && "$tf_args" == "$(sc WORKFLOW_MAX_ARGS)" ]] || fail "argument bound: Terraform '${tf_args}' vs script '$(sc WORKFLOW_MAX_ARGS)'"
ok "the script's bounds equal the Validate state's: attempt <= ${tf_attempt}, snapshot <= ${tf_snap} chars, <= ${tf_args} args"
jq -e '(.hadoopArgs | length) <= 64 and (.sparkArgs | length) <= 64 and (.attempt | . >= 1 and . <= 99)
  and .runHadoop == true and .runSpark == true' "${T}/in-both.json" >/dev/null || fail "argument arrays: $(cat "${T}/in-both.json")"
ok "Hadoop and Spark argument arrays fit the bound"

# ---------------------------------------------------------------- direct engine widening (Phase 12)
reset_fake_logs
out="${T}/direct-course.out"
run_ok "direct engine on course with m6g.xlarge" "$out" bash "$SCRIPT" --env course --snapshot snapshot-test --instance-type m6g.xlarge --report-dir "${T}/d"
has "$out" "environment      : course"
has "$out" "type=m6g.xlarge"
has "$out" "DRY RUN (no AWS call made"
no_aws_calls "direct dry run"
ok "direct engine dry run accepts --env course and --instance-type m6g.xlarge; no AWS call"
run_refused "direct engine type outside the allowlist" "instance type 'm6g.2xlarge' not in allowlist" bash "$SCRIPT" --env course --snapshot s --instance-type m6g.2xlarge
run_refused "direct engine unknown env" "unknown environment 'prod'" bash "$SCRIPT" --env prod --snapshot s
run_refused "direct engine course without a record" "--approval-record is required with --execute" \
  env SC_ARTIFACT_BUCKET=b SC_CURATED_BUCKET=curated-b SC_EMR_SERVICE_ROLE=r SC_EMR_INSTANCE_PROFILE=p SC_EMR_SUBNET_ID=subnet-1 SC_EMR_LOG_URI=s3://l/ SC_AWS_REGION=us-east-1 \
  bash "$SCRIPT" --env course --snapshot s --instance-type m6g.xlarge --execute
no_aws_calls "direct refusals"
ok "direct engine refusals make no AWS call"

echo "PASS: ${PASS} checks (run-bounded-pipeline.sh workflow --execute and direct widening; offline, fakes only)"
