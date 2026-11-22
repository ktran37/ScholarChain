#!/usr/bin/env bash
# run-bounded-pipeline.sh - bounded EMR smoke run of the Hadoop PipelineDriver (Phase 4).
#
# DRY-RUN BY DEFAULT. Without --execute the script makes NO AWS call (no CLI, no SDK, no
# credential lookup); it validates arguments and environment variable NAMES locally and prints the
# exact actions it would take.
#
# With --execute (and an approval record, and explicit bounds) it:
#   1. verifies the inputs exist in S3 (read-only head/list calls);
#   2. refuses if the output prefix for this attempt is not empty (idempotency; nothing is
#      deleted or overwritten);
#   3. creates ONE EMR cluster that auto-terminates when its single step ends, with an EMR
#      auto-termination policy (IdleTimeout, server-side) and ONE command-runner step that runs
#      org.scholarchain.hadoop.PipelineDriver under `timeout` (server-side step timeout;
#      ActionOnFailure=TERMINATE_CLUSTER), on the bounded samples;
#   4. reads the server-side bounds back from EMR (read-only) and terminates the cluster it created
#      if any bound is missing or differs (fail closed);
#   5. polls the cluster, and terminates the cluster it created if the runtime bound is exceeded
#      or the script is interrupted (trap);
#   6. checks _SUCCESS and _run-manifest.json (executor must be "hadoop-job-runner") and copies the
#      manifest and counters to a local report directory.
# It never deletes S3 data, never uses --force, never reads secrets, and holds no credential.
# AWS credentials come from the caller's standard AWS environment (profile or role); they are
# never read, printed or stored by this script.
#
# Usage:
#   scripts/run-bounded-pipeline.sh --env dev --snapshot snapshot-2026-11-05 [options]
#   scripts/run-bounded-pipeline.sh --env dev --snapshot snapshot-2026-11-05 --execute \
#       --approval-record docs/agent-runs/phase-04/human-gate-emr-smoke.md \
#       --max-instances 2 --max-minutes 30 --instance-type m5.xlarge
#
# Options:
#   --env <dev|staging>        required; unknown environments are refused
#   --snapshot <id>            required; dataset snapshot id (goes into the output path)
#   --attempt <n>              attempt number (default 1); a new attempt gives a new output root
#                              (workflow engine: 1..99, the state machine's input contract)
#   --max-instances <n>        total EMR instances, 1..HARD_MAX_INSTANCES (default 2)
#   --max-minutes <n>          wall-clock bound in minutes, 2..HARD_MAX_MINUTES (150) with --engine
#                              workflow, 2..DIRECT_HARD_MAX_MINUTES (60) with the direct engine
#                              (default 30; client-side; P15-WO-39)
#   --step-timeout-minutes <n> step timeout in minutes, 1..(max-minutes - 1); server-side. Default
#                              max-minutes - PROVISIONING_ALLOWANCE_MINUTES (10) when max-minutes > 10,
#                              else max-minutes - 1, so the server-side worst case stays near the
#                              approved wall-clock bound
#   --instance-type <type>     one of the allowlist below (default m5.xlarge)
#   --reducers <n>             reducers per job (default 2)
#   --capacity <fixed|managed> EMR capacity mode (default fixed; P15-WO-06). fixed: primary + core,
#                              no scaling (Experiment A). managed: workflow engine only, the state
#                              machine's managed scaling of the on-demand core fleet (no task
#                              fleet since P15-WO-42; Experiment B).
#                              --max-instances must equal the mode's node bound (workflow).
#   --dblp-object <name>       DBLP input object under <inputs>/dblp/ (default
#                              dblp-2026-11-01-sample.xml); must match
#                              ^dblp-2026-11-01-[A-Za-z0-9._-]+\.xml$, the release the driver's
#                              --sv dblp=2026-11-01 names (a test ties them). Staged create-only by
#                              scripts/stage-dblp-prefix.sh.
#   --dblp-sha256 <hex>        optional: the DBLP object's expected sha256 (64 hex). With --execute
#                              the object's S3 SHA-256 checksum (head-object --checksum-mode ENABLED)
#                              must equal it; it is recorded in run-summary.json either way.
#   --hadoop-max-candidates-per-member <K>
#                              P15-WO-39: integer 0..HADOOP_MAX_CANDIDATES_MAX (250); default 0 = off.
#                              Workflow engine with the Hadoop step only. K is sent as the execution
#                              input field hadoopMaxCandidatesPerMember (always, with the Hadoop
#                              step; recorded in execution-input.json and run-summary.json
#                              configuration); for K > 0 the state machine (modules/workflow
#                              HadoopStepCapped) appends `--max-candidates-per-member K` after the
#                              unchanged hadoopArgs, the PipelineDriver flag of P15-WO-38. K = 0 runs
#                              HadoopStep, so the driver argv (what follows the step's timeout and
#                              env tokens) is byte-identical to Experiment A's.
#   --approval-record <path>   human-written record; required with --execute
#   --report-dir <dir>         local report directory, an absolute path (default
#                              <repo>/build/bounded-run-report/<env>-<ts>); a relative path is refused.
#                              The attempt claim also goes to the fixed ledger
#                              <repo>/build/bounded-run-report/claims/<env>/<snapshot>/attempt-<n>.json
#                              whatever this directory is (see "used attempts" below)
#   --execute                  actually create the cluster (cost is incurred)
#   -h, --help
#
# Approval record format (human-written, git-tracked; this script never writes it). Key: value lines:
#   approval: bounded-pipeline-run
#   environment: dev                 (must equal --env)
#   max-instances: 2                 (--max-instances must not exceed it)
#   max-minutes: 30                  (--max-minutes must not exceed it)
#   instance-type: m5.xlarge         (must equal --instance-type)
#   estimated-cost-usd: 5            (the human's estimate; numeric)
#   max-cost-usd: 10                 (the human's ceiling; numeric; estimated-cost-usd must be <= it)
#   capacity: fixed                  (workflow engine: required, must equal --capacity)
#   hadoop-max-candidates-per-member: 5
#                                    (workflow engine, P15-WO-39: required and equal when
#                                    --hadoop-max-candidates-per-member is above 0; absent or 0
#                                    otherwise)
# The file must be a regular, non-empty, non-symlink file, tracked by git, whose canonical path is
# inside <repo>/docs/agent-runs/ and whose basename matches ^human-gate[^/]*\.md$. Tracked is
# required so the record is reviewable history, not an ad-hoc local file. The script holds no price
# table: it compares the human's two stated numbers and prints both; it does not compute cost.
#
# Runtime bounds. Server-side (hold after a SIGKILL of this script, a lost laptop or network):
#   - step timeout: the single step is `timeout --kill-after=KILL_AFTER_SECONDS <step seconds> bash -c
#     <copy jar to the master; exec hadoop jar ...>` run by command-runner.jar on the master. At
#     expiry the step process group gets TERM, then KILL after KILL_AFTER_SECONDS; the step fails and
#     ActionOnFailure=TERMINATE_CLUSTER ends the cluster (and its YARN jobs with it). The jar copy is
#     inside the timeout.
#   - idle auto-termination: --auto-termination-policy IdleTimeout=<min(IDLE_TIMEOUT_CAP_SECONDS,
#     max-minutes*60)> seconds, in addition to --auto-terminate (terminate after the last step).
#   - fail closed: --execute refuses an EMR release below MIN_RELEASE (auto-termination is
#     available from 6.14.0 in every listed Region); a CLI that does not know the option rejects
#     create-cluster before a cluster exists; after create-cluster the script reads back
#     get-auto-termination-policy, Cluster.AutoTerminate and the step's Args and terminates the
#     cluster if any of them differs from the plan.
# Client-side (kept): --max-minutes wall-clock polling loop plus an EXIT/INT/TERM trap that
# terminates the cluster this script created.
# Not covered server-side: provisioning and bootstrapping time before the step starts (EMR's own
# failure handling only), and the gap between the approved --max-minutes and the server-side
# worst case (provisioning + step timeout + KILL_AFTER_SECONDS + termination). A cluster that EMR
# marks idle mid-step (no YARN application for IdleTimeout seconds while the driver works locally)
# is terminated: that fails the run, it does not add cost. Bound tags (BoundMaxMinutes,
# BoundStepTimeoutMinutes, BoundDeadlineUtc) are set for a server-side reaper that does not exist
# yet (Phase 12, Terraform).
#
# Environment variable NAMES (values are supplied by the caller; none is read in dry-run except to
# report set/unset; values are never printed except non-secret resource names in execute mode):
#   SC_ARTIFACT_BUCKET        S3 bucket name holding jar, inputs and output (from terraform output)
#   SC_CURATED_BUCKET         curated bucket name (terraform output bucket_names.curated); both
#                             engines. The driver gets --export-jsonl-root
#                             s3://<SC_CURATED_BUCKET>/curated/hadoop (P15-WO-01 contract) and writes
#                             the Phase 4 JSON-lines export to
#                             s3://<SC_CURATED_BUCKET>/curated/hadoop/<snapshot>/<runId>/phase4-jsonl/
#                             (four *.jsonl, export-manifest.json last), keyed by (snapshot, runId)
#                             only; the run directory stays under <prefix>/<env>/out/attempt-<n>/.
#                             --attempt goes into BOTH the output root and the driver's --attempt.
#   SC_EMR_SERVICE_ROLE       EMR service role name (terraform output)
#   SC_EMR_INSTANCE_PROFILE   EMR EC2 instance profile name (terraform output)
#   SC_EMR_SUBNET_ID          subnet id for the cluster (terraform output)
#   SC_EMR_LOG_URI            s3:// log URI for EMR logs (terraform output)
#   SC_AWS_REGION             AWS Region (falls back to AWS_REGION)
#   SC_S3_PREFIX              optional key prefix (default bounded-run)
#   SC_EMR_RELEASE            optional EMR release label (default emr-7.12.0)
#   SC_EMR_SECURITY_CONFIG    optional EMR security configuration name (encryption at rest/in transit)
#   SC_HADOOP_JAR_KEY         optional jar key under the env inputs prefix (default jars/scholarchain-hadoop-assembly.jar)
#
# Engines (--engine, default direct):
#   direct    the behaviour above: this script creates and polls the cluster itself.
#   workflow  (Phase 12) the script starts ONE execution of the Terraform-defined Step Functions
#             state machine and polls it read-only. The state machine creates the cluster in the
#             private subnets, runs the Hadoop step and/or the Spark step under server-side
#             `timeout`, and terminates the cluster on success, failure and timeout without any
#             client (infra/terraform/modules/workflow). The instance type, node bound, step
#             timeouts and the execution worst case come from Terraform, not from this command
#             line: --instance-type and --max-instances must equal them, --step-timeout-minutes is
#             refused, and --max-minutes must cover the state machine's worst case. --env must be
#             course and SC_S3_PREFIX bounded-run (the state machine only reads bounded-run/ keys).
#             The approval record must also contain "engine: workflow".
#             Staged-input checksums (P15-WO-16a, review finding 2b): with --execute every staged
#             input (jars, bootstrap, DTD, DBLP object, OpenAlex, Crossref, each ORCID object, the
#             Spark configuration documents) is read with head-object --checksum-mode ENABLED and
#             must carry a whole-object ChecksumSHA256 (one PUT with --checksum-algorithm SHA256;
#             a missing or composite checksum is refused before start-execution); run-summary.json
#             records them as inputs.checksumsSha256 (S3 key -> base64). The approval record does
#             not carry expected values: the chain comparison is the experiment stages' job.
#             Workflow options: --no-hadoop (Spark only), --run-spark, --spark-jar-key <key under
#             <prefix>/<env>/inputs/> (default jars/scholarchain-spark-assembly.jar),
#             --spark-arg <value> (repeatable; [A-Za-z0-9._=:/,+-] only).
#             Spark step input contract (P15-WO-16, rule spark-step-inputs/1; checked before any
#             AWS call, dry runs too). The state machine runs spark-submit --class
#             org.scholarchain.spark.SparkAnalyticsMain <jar> <spark args> (modules/workflow
#             spark_args_prefix and spark_main_class; a test ties the class; since P15-WO-24 the
#             staged Apache Spark's spark-submit, header "Spark runtime"). The --spark-arg values are that entry
#             point's argv and must be exactly the seven flags of AnalyticsRunner.BaseFlags
#             (modules/spark LocalRun.scala; a test ties the list), each once, each with a value:
#               --hadoop-run-dir     s3://<SC_ARTIFACT_BUCKET>/bounded-run/course/out/attempt-<n>/<snapshot>/<hadoop run ID>
#                                    (the Hadoop step's run directory; <snapshot> = --snapshot)
#               --hadoop-format      sequencefile (PipelineDriver writes SequenceFile<Text,Text> parts)
#               --resolution-run-dir s3://<SC_CURATED_BUCKET>/curated/entity-resolution/<snapshot>/<ER run ID>
#               --config             s3://<SC_ARTIFACT_BUCKET>/bounded-run/course/inputs/config/application.conf
#               --spark-config       s3://<SC_ARTIFACT_BUCKET>/bounded-run/course/inputs/config/spark-analytics.conf
#               --output-root        s3://<graph bucket>/graph/spark/<snapshot> (the loader reads
#                                    graph/spark/<snapshot>/<Spark run ID>/)
#               --attempt            equal to --attempt (the Spark run ID depends on it)
#             With --execute it also checks read-only (head-object) that both configuration
#             documents and the Hadoop run's _SUCCESS and _run-manifest.json exist. Not checked:
#             the ER run directory (curated bucket) and the output root (graph bucket); the caller
#             has no read permission there. A Spark-only run (--no-hadoop) does not check or claim
#             the Hadoop output root out/attempt-<n>/ (the Hadoop step of the same attempt wrote it).
#             Spark runtime (P15-WO-24, rule spark-runtime/1): EMR 7.12.0's own Spark is 3.5.6 on
#             Scala 2.12, so the state machine's Spark step runs the staged Apache Spark 3.5.9 for
#             Scala 2.13 on YARN, with s3a for s3:// (modules/workflow spark_step_script). The three
#             runtime files are fixed keys under <prefix>/<env>/inputs/spark-runtime/
#             (SPARK_RUNTIME_FILES, tied to Terraform by a test), staged by the human after checking
#             Apache's sha512 and Maven Central's sha1 (scripts/README.md, Staging before
#             Experiment A, step 3a). With --run-spark the human's expected sha256 of each file
#             comes from SC_SPARK_TGZ_SHA256, SC_HADOOP_AWS_SHA256 and SC_AWS_SDK_BUNDLE_SHA256
#             (64 lowercase hex; a malformed value is refused before any AWS call, an unset one
#             is listed by a dry run and refused by --execute). With --execute each object's S3
#             SHA-256 (head-object --checksum-mode ENABLED) must equal its value before
#             start-execution; the values go to the state machine as sparkRuntimeSha256, and the
#             step's wrapper checks each copied file with sha256sum before extracting or running
#             anything. run-summary.json records them as inputs.sparkRuntime.
#             Workflow environment variable NAMES (terraform output values):
#               SC_PIPELINE_STATE_MACHINE_ARN   pipeline_state_machine_arn
#               SC_ARTIFACT_BUCKET              bucket_names.artifact
#               SC_EMR_INSTANCE_TYPE            emr_bounds.instance_type
#               SC_EMR_MAX_NODES                emr_bounds.max_nodes (the managed bound)
#               SC_EMR_FIXED_NODES              emr_bounds.fixed_max_nodes (the fixed bound)
#               SC_EMR_HADOOP_CLIENT_HEAP_MB    emr_bounds.hadoop_client_heap_mb (recorded)
#               SC_PIPELINE_MAX_SECONDS         emr_bounds.execution_timeout_seconds
#               SC_CURATED_BUCKET               bucket_names.curated
#               SC_AWS_REGION                   region
#
# Client heap (P15-WO-06 item 3): the Hadoop step's client JVM on the primary node gets
# HADOOP_CLIENT_OPTS=-Xmx<HADOOP_CLIENT_HEAP_MB>m -XX:+PrintCommandLineFlags (`env` inside the
# server-side timeout, before `bash -c`). Direct engine: the constant below, equal to the course
# Terraform default (a test ties them); workflow engine: Terraform's emr_hadoop_client_heap_mb.
# -XX:+PrintCommandLineFlags makes the step stdout show the MaxHeapSize the JVM really got.
#
# After a failed or timed-out run: use a NEW --attempt. The old attempt's output root and any
# partial phase4-jsonl objects stay (the EMR role cannot delete *.jsonl or export-manifest.json;
# P15-WO-01 review finding 1), and this script refuses an attempt whose output root is not empty.
# The export folder is keyed by (snapshot, runId), and the run ID changes with --attempt.
# Step output: this script does not read the step log. The driver prints `jsonl <file> lines=<n>
# sha256=<hex>` x4, `jsonl export: <uri>` and `complete: <run dir>/_run-manifest.json` to the step
# stdout, which EMR writes to <LogUri><clusterId>/steps/<stepId>/stdout.gz (workflow:
# s3://<logs bucket>/logs/emr/); the same four line counts and sha256 values are the files[] of
# <export uri>export-manifest.json. run-summary.json records the expected export URI, the cluster ID
# and the log prefix for an experiment collector (read-only role).
set -euo pipefail

readonly MAIN_CLASS="org.scholarchain.hadoop.PipelineDriver"
readonly HARD_MAX_INSTANCES=3
# P15-WO-39 (Experiment B at about 50,000 works): the workflow engine's cap is 150 minutes (was 60).
# HARD_MAX_MINUTES x 60 = modules/workflow max_execution_seconds (9000 s), the cap of the state
# machine's worst case (8940 s at the course bounds: Hadoop step 2880 s, Spark step 4200 s; a test
# ties them). The direct engine keeps its 60-minute cap (DIRECT_HARD_MAX_MINUTES): B runs on the
# workflow engine only, so nothing else is widened.
readonly HARD_MAX_MINUTES=150
readonly DIRECT_HARD_MAX_MINUTES=60
# P15-WO-39 item 1: the Hadoop candidate cap (P15-WO-29/38; PipelineDriver --max-candidates-per-member
# K, a hash ring per blocking key, each member keeps min(n - 1, 2K) candidates). 0 = off, the default,
# which leaves the Hadoop driver argv byte-identical to Experiment A's. Upper bound 250: the driver
# runs with --max-block-size 500 (DRIVER_ARGS), so n - 1 <= 499 < 2 x 250 and a larger K caps
# nothing. Equals the Validate state's bound (modules/workflow $capk; a test ties them).
readonly HADOOP_MAX_CANDIDATES_MAX=250
readonly HADOOP_CAP_FLAG="--max-candidates-per-member"
readonly DEFAULT_INSTANCES=2
readonly DEFAULT_MINUTES=30
readonly DEFAULT_TYPE="m5.xlarge"
readonly ALLOWED_TYPES=("m5.xlarge" "m5.2xlarge" "c5.xlarge" "m6g.xlarge")
readonly ALLOWED_ENVS=("dev" "staging" "course")
readonly ALLOWED_ENGINES=("direct" "workflow")
readonly WORKFLOW_MAX_ATTEMPT=99 # equals the attempt bound of the state machine's Validate state (a test ties them)
readonly WORKFLOW_MAX_SNAPSHOT_CHARS=64 # equals the snapshot bound of the Validate state (a test ties them)
readonly WORKFLOW_MAX_ARGS=64           # equals the argument-count bound of the Validate state (a test ties them)
readonly ALLOWED_CAPACITY=("fixed" "managed") # the Validate state's capacity_modes with scale-out nodes (a test ties them)
# Snapshot rule: the P15-WO-01 intersection (driver export segment, S3Layout, entity resolution);
# the workflow engine also caps the length at WORKFLOW_MAX_SNAPSHOT_CHARS.
readonly SNAPSHOT_RE='^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$'
readonly DBLP_RELEASE="2026-11-01" # the pinned release; the driver's --sv dblp= below
readonly DBLP_OBJECT_RE="^dblp-${DBLP_RELEASE}-[A-Za-z0-9._-]+\\.xml$"
readonly DEFAULT_DBLP_OBJECT="dblp-${DBLP_RELEASE}-sample.xml"
readonly HADOOP_CLIENT_HEAP_MB=3072 # direct engine; equals emr_hadoop_client_heap_mb's default (a test ties them)
# Same element as hadoop_client_env in infra/terraform/modules/workflow/main.tf (a test ties them).
readonly HADOOP_CLIENT_ENV="HADOOP_CLIENT_OPTS=-Xmx${HADOOP_CLIENT_HEAP_MB}m -XX:+PrintCommandLineFlags"
readonly POLL_SECONDS=30
# Server-side bounds (see "Runtime bounds" above).
readonly KILL_AFTER_SECONDS=60
readonly PROVISIONING_ALLOWANCE_MINUTES=10 # assumed cluster start-up time, for the default step timeout
readonly IDLE_TIMEOUT_MIN_SECONDS=60       # EMR minimum
readonly IDLE_TIMEOUT_CAP_SECONDS=600
readonly MIN_RELEASE_MAJOR=6
readonly MIN_RELEASE_MINOR=14
readonly MIN_RELEASE="emr-${MIN_RELEASE_MAJOR}.${MIN_RELEASE_MINOR}.0"
readonly NODE_JAR="/home/hadoop/scholarchain-hadoop-assembly.jar"
readonly STEP_NAME="scholarchain-pipeline-driver"
# Constant step script; data is passed as positional parameters, never interpolated into it.
# The $ references below are expanded by bash on the EMR master, not here.
# shellcheck disable=SC2016
readonly STEP_SCRIPT='set -euo pipefail; jar_uri="$1"; node_jar="$2"; shift 2; test ! -e "$node_jar"; aws s3 cp "$jar_uri" "$node_jar" --only-show-errors; exec hadoop jar "$node_jar" "$@"'
readonly DTD_LOCAL="/home/hadoop/dblp-2023-06-28.dtd"
readonly DTD_FILE="dblp-2023-06-28.dtd"

# Input files (names under the committed bounded samples; uploaded by a human/dataset step). The
# DBLP object is --dblp-object (a real prefix staged by scripts/stage-dblp-prefix.sh).
readonly OPENALEX_WORKS_FILE="openalex-works-sample.jsonl"
readonly OPENALEX_AUTHORS_FILE="openalex-authors-sample.jsonl"
readonly CROSSREF_FILE="crossref-works-sample.jsonl"
readonly ORCID_GLOB="orcid-synthetic-9999-0000-0000-00*.xml"
readonly ORCID_PREFIX_FILTER="orcid-synthetic-9999-0000-0000-00"

# Spark step inputs (P15-WO-16; rule spark-step-inputs/1; header "Spark step input contract").
readonly SPARK_INPUTS_RULE="spark-step-inputs/1"
# The state machine's Spark entry point (modules/workflow spark_args_prefix; a test ties them).
readonly SPARK_MAIN_CLASS="org.scholarchain.spark.SparkAnalyticsMain"
# AnalyticsRunner.BaseFlags (modules/spark LocalRun.scala; a test ties the set). All seven are
# required here (AnalyticsRunner defaults --attempt to 1; this script requires it equal --attempt).
readonly SPARK_FLAGS=(--hadoop-run-dir --hadoop-format --resolution-run-dir --config --spark-config --output-root --attempt)
# PipelineDriver writes SequenceFile<Text, Text> parts (modules/hadoop JobSupport.scala); the
# other PartFormat value, jsonl, is for local JSON-lines fixtures only.
readonly SPARK_HADOOP_FORMAT="sequencefile"
# Keys under <prefix>/<env>/inputs/ (staged by the human; scripts/README.md "Staging before
# Experiment A"). The configuration documents are copies of the committed
# modules/spark/src/test/resources/config/local-sample-{application,spark-analytics}.conf unless
# the human stages others under the same keys.
readonly SPARK_JAR_KEY_DEFAULT="jars/scholarchain-spark-assembly.jar"
readonly SPARK_APP_CONFIG_KEY="config/application.conf"
readonly SPARK_ANALYTICS_CONFIG_KEY="config/spark-analytics.conf"
readonly SPARK_RUN_DIR_RE='^run-[A-Za-z0-9._-]+$'
readonly BUCKET_NAME_RE='^[a-z0-9][a-z0-9.-]{1,61}[a-z0-9]$'
# Spark runtime (P15-WO-24; header "Spark runtime"). Keys under <prefix>/<env>/inputs/spark-runtime/;
# the names equal modules/workflow spark_runtime (a test ties them); SPARK_RUNTIME_SHA_VARS name the
# environment variables with the human's expected sha256 of each file, in the same order (the order
# of the execution input sparkRuntimeSha256 and of the wrapper's $3 $4 $5).
readonly SPARK_RUNTIME_RULE="spark-runtime/1"
readonly SPARK_RUNTIME_DIR="spark-runtime"
readonly SPARK_RUNTIME_FILES=(spark-3.5.9-bin-hadoop3-scala2.13.tgz hadoop-aws-3.3.4.jar aws-java-sdk-bundle-1.12.262.jar)
readonly SPARK_RUNTIME_SHA_VARS=(SC_SPARK_TGZ_SHA256 SC_HADOOP_AWS_SHA256 SC_AWS_SDK_BUNDLE_SHA256)

die() {
  echo "ERROR: $*" >&2
  exit 1
}

usage() {
  sed -n '2,/^set -euo pipefail/p' "$0" | sed '$d' | sed 's/^# \{0,1\}//'
}

contains() {
  local needle="$1"
  shift
  local x
  for x in "$@"; do
    [[ "$x" == "$needle" ]] && return 0
  done
  return 1
}

is_pos_int() { [[ "$1" =~ ^[1-9][0-9]*$ ]]; }

# Timeouts on cloud calls (Phase 13 rule 2): every AWS CLI call of this script goes through this
# function and runs under timeout: AWS_CALL_TIMEOUT_SECONDS per call, AWS_WAIT_TIMEOUT_SECONDS for
# `aws emr wait` (the CLI waiter itself stops after 60 polls of 30 s). `timeout` runs the aws
# executable found on PATH, not this function. A timed-out call exits 124 (137 when the KILL
# AWS_KILL_AFTER_SECONDS after the TERM was needed) and fails like any failed call; the EXIT trap
# still terminates a cluster this script created. No call is retried. --foreground stays: the
# workflow engine runs with AWS_PROFILE=<deployment-role profile>, which may ask for an MFA code
# on the terminal (P13-R1-10; lib/common.sh explains the two timeout forms).
readonly AWS_CALL_TIMEOUT_SECONDS=120
readonly AWS_WAIT_TIMEOUT_SECONDS=2400
readonly AWS_KILL_AFTER_SECONDS=30
aws() {
  local t="$AWS_CALL_TIMEOUT_SECONDS"
  [[ "${2:-}" != wait ]] || t="$AWS_WAIT_TIMEOUT_SECONDS"
  timeout --foreground -k "$AWS_KILL_AFTER_SECONDS" "$t" aws "$@"
}
require_aws_cli() { # the executable, not the function above, plus timeout
  type -P aws >/dev/null 2>&1 || die "aws CLI not found"
  command -v timeout >/dev/null 2>&1 || die "timeout not found (every AWS call runs under timeout)"
}

# ---------------------------------------------------------------- arguments
ENVIRONMENT=""
SNAPSHOT=""
ATTEMPT=1
MAX_INSTANCES="$DEFAULT_INSTANCES"
MAX_MINUTES="$DEFAULT_MINUTES"
STEP_TIMEOUT_MINUTES=""
INSTANCE_TYPE="$DEFAULT_TYPE"
REDUCERS=2
APPROVAL_RECORD=""
REPORT_DIR=""
EXECUTE=0
ENGINE="direct"
RUN_HADOOP=1
RUN_SPARK=0
SPARK_JAR_KEY=""
SPARK_ARGS=()
STEP_TIMEOUT_GIVEN=0
CAPACITY="fixed"
DBLP_FILE="$DEFAULT_DBLP_OBJECT"
DBLP_SHA256=""
HADOOP_MAX_CANDIDATES=0

while [[ $# -gt 0 ]]; do
  case "$1" in
    --env) ENVIRONMENT="${2:-}"; shift 2 ;;
    --snapshot) SNAPSHOT="${2:-}"; shift 2 ;;
    --attempt) ATTEMPT="${2:-}"; shift 2 ;;
    --max-instances) MAX_INSTANCES="${2:-}"; shift 2 ;;
    --max-minutes) MAX_MINUTES="${2:-}"; shift 2 ;;
    --step-timeout-minutes) STEP_TIMEOUT_MINUTES="${2:-}"; STEP_TIMEOUT_GIVEN=1; shift 2 ;;
    --instance-type) INSTANCE_TYPE="${2:-}"; shift 2 ;;
    --reducers) REDUCERS="${2:-}"; shift 2 ;;
    --approval-record) APPROVAL_RECORD="${2:-}"; shift 2 ;;
    --report-dir) REPORT_DIR="${2:-}"; shift 2 ;;
    --execute) EXECUTE=1; shift ;;
    --engine) ENGINE="${2:-}"; shift 2 ;;
    --no-hadoop) RUN_HADOOP=0; shift ;;
    --run-spark) RUN_SPARK=1; shift ;;
    --spark-jar-key) SPARK_JAR_KEY="${2:-}"; shift 2 ;;
    --spark-arg) SPARK_ARGS+=("${2:-}"); shift 2 ;;
    --capacity) CAPACITY="${2:-}"; shift 2 ;;
    --dblp-object) DBLP_FILE="${2:-}"; shift 2 ;;
    --dblp-sha256) DBLP_SHA256="${2:-}"; shift 2 ;;
    --hadoop-max-candidates-per-member) HADOOP_MAX_CANDIDATES="${2:-}"; shift 2 ;;
    -h | --help) usage; exit 0 ;;
    *) die "unknown argument: $1 (see --help)" ;;
  esac
done

[[ -n "$ENVIRONMENT" ]] || die "--env is required (one of: ${ALLOWED_ENVS[*]})"
contains "$ENVIRONMENT" "${ALLOWED_ENVS[@]}" || die "unknown environment '$ENVIRONMENT' (allowed: ${ALLOWED_ENVS[*]})"
[[ -n "$SNAPSHOT" ]] || die "--snapshot is required"
[[ "$SNAPSHOT" =~ $SNAPSHOT_RE ]] ||
  die "--snapshot must match ${SNAPSHOT_RE} (letters, digits, dot, underscore, hyphen; first a letter or digit; at most 128)"
contains "$CAPACITY" "${ALLOWED_CAPACITY[@]}" || die "--capacity must be one of: ${ALLOWED_CAPACITY[*]}"
[[ "$DBLP_FILE" =~ $DBLP_OBJECT_RE ]] ||
  die "--dblp-object must match ${DBLP_OBJECT_RE} (an object of the pinned DBLP release ${DBLP_RELEASE}, the driver's --sv dblp=${DBLP_RELEASE})"
[[ -z "$DBLP_SHA256" || "$DBLP_SHA256" =~ ^[0-9a-f]{64}$ ]] || die "--dblp-sha256 must be 64 lowercase hex characters"
is_pos_int "$ATTEMPT" || die "--attempt must be a positive integer"
is_pos_int "$MAX_INSTANCES" || die "--max-instances must be a positive integer"
is_pos_int "$MAX_MINUTES" || die "--max-minutes must be a positive integer"
is_pos_int "$REDUCERS" || die "--reducers must be a positive integer"
((MAX_INSTANCES <= HARD_MAX_INSTANCES)) || die "--max-instances $MAX_INSTANCES exceeds the hard cap $HARD_MAX_INSTANCES"
# P15-WO-39: the cap of the chosen engine (workflow 150, direct 60). An unknown --engine is refused
# below; it gets the direct cap here, the smaller one.
MINUTES_CAP="$DIRECT_HARD_MAX_MINUTES"
[[ "$ENGINE" != "workflow" ]] || MINUTES_CAP="$HARD_MAX_MINUTES"
((MAX_MINUTES <= MINUTES_CAP)) || die "--max-minutes $MAX_MINUTES exceeds the hard cap $MINUTES_CAP"
# P15-WO-39: --hadoop-max-candidates-per-member, a plain decimal integer 0..HADOOP_MAX_CANDIDATES_MAX
# (the length test keeps an over-long number away from arithmetic). Above 0 it needs the Hadoop
# step and the workflow engine (the state machine appends the driver flag; checked below).
if ! [[ "$HADOOP_MAX_CANDIDATES" =~ ^(0|[1-9][0-9]{0,2})$ ]] || ((HADOOP_MAX_CANDIDATES > HADOOP_MAX_CANDIDATES_MAX)); then
  die "--hadoop-max-candidates-per-member must be an integer 0..${HADOOP_MAX_CANDIDATES_MAX} (0 = off; got '${HADOOP_MAX_CANDIDATES}')"
fi
((HADOOP_MAX_CANDIDATES == 0 || RUN_HADOOP == 1)) ||
  die "--hadoop-max-candidates-per-member ${HADOOP_MAX_CANDIDATES} needs the Hadoop step (it is the PipelineDriver's ${HADOOP_CAP_FLAG}); remove it with --no-hadoop"
((MAX_MINUTES >= 2)) || die "--max-minutes must be at least 2 (the server-side step timeout must be below it)"
if [[ -z "$STEP_TIMEOUT_MINUTES" ]]; then
  if ((MAX_MINUTES > PROVISIONING_ALLOWANCE_MINUTES)); then
    STEP_TIMEOUT_MINUTES=$((MAX_MINUTES - PROVISIONING_ALLOWANCE_MINUTES))
  else
    STEP_TIMEOUT_MINUTES=$((MAX_MINUTES - 1))
  fi
fi
is_pos_int "$STEP_TIMEOUT_MINUTES" || die "--step-timeout-minutes must be a positive integer"
((STEP_TIMEOUT_MINUTES < MAX_MINUTES)) ||
  die "--step-timeout-minutes $STEP_TIMEOUT_MINUTES must be below --max-minutes $MAX_MINUTES"
STEP_TIMEOUT_SECONDS=$((STEP_TIMEOUT_MINUTES * 60))
IDLE_TIMEOUT_SECONDS=$((MAX_MINUTES * 60))
((IDLE_TIMEOUT_SECONDS <= IDLE_TIMEOUT_CAP_SECONDS)) || IDLE_TIMEOUT_SECONDS="$IDLE_TIMEOUT_CAP_SECONDS"
((IDLE_TIMEOUT_SECONDS >= IDLE_TIMEOUT_MIN_SECONDS)) || die "idle timeout ${IDLE_TIMEOUT_SECONDS}s is below the EMR minimum ${IDLE_TIMEOUT_MIN_SECONDS}s"
contains "$INSTANCE_TYPE" "${ALLOWED_TYPES[@]}" || die "instance type '$INSTANCE_TYPE' not in allowlist: ${ALLOWED_TYPES[*]}"

# ---------------------------------------------------------------- configuration (names only)
PREFIX="${SC_S3_PREFIX:-bounded-run}"
RELEASE="${SC_EMR_RELEASE:-emr-7.12.0}"
JAR_KEY="${SC_HADOOP_JAR_KEY:-jars/scholarchain-hadoop-assembly.jar}"
REGION="${SC_AWS_REGION:-${AWS_REGION:-}}"
BUCKET="${SC_ARTIFACT_BUCKET:-}"

[[ "$PREFIX" =~ ^[A-Za-z0-9._/-]+$ && "$PREFIX" != /* && "$PREFIX" != *..* ]] || die "SC_S3_PREFIX has unsafe characters"
[[ "$JAR_KEY" =~ ^[A-Za-z0-9._/-]+$ && "$JAR_KEY" != /* && "$JAR_KEY" != *..* ]] || die "SC_HADOOP_JAR_KEY has unsafe characters"
[[ "$RELEASE" =~ ^emr-([0-9]+)\.([0-9]+)\.[0-9]+$ ]] || die "SC_EMR_RELEASE must look like emr-7.12.0"
# The server-side idle bound needs an auto-termination-capable release; refuse (in every mode) rather
# than run with a client-side bound only. 10# forces base 10 for components such as "08".
release_major=$((10#${BASH_REMATCH[1]}))
release_minor=$((10#${BASH_REMATCH[2]}))
if ((release_major < MIN_RELEASE_MAJOR || (release_major == MIN_RELEASE_MAJOR && release_minor < MIN_RELEASE_MINOR))); then
  die "SC_EMR_RELEASE ${RELEASE} is below ${MIN_RELEASE}; the server-side auto-termination bound cannot be set, refusing"
fi

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd -P)"
if [[ -z "$REPORT_DIR" ]]; then
  # Under the repository whatever the working directory.
  REPORT_DIR="${REPO_ROOT}/build/bounded-run-report/${ENVIRONMENT}-$(date -u +%Y%m%dT%H%M%SZ)"
fi
# P15-WO-06b (re-review R1): a relative report directory would depend on the working directory.
[[ "$REPORT_DIR" == /* ]] ||
  die "--report-dir must be an absolute path (got '${REPORT_DIR}'); the attempt claim is also written to the fixed ledger under ${REPO_ROOT}/build/bounded-run-report/claims/"

CURATED="${SC_CURATED_BUCKET:-}"
[[ -z "$CURATED" || "$CURATED" =~ ^[a-z0-9][a-z0-9.-]{1,61}[a-z0-9]$ ]] || die "SC_CURATED_BUCKET is not an S3 bucket name"

readonly REQUIRED_VARS=(SC_ARTIFACT_BUCKET SC_CURATED_BUCKET SC_EMR_SERVICE_ROLE SC_EMR_INSTANCE_PROFILE SC_EMR_SUBNET_ID SC_EMR_LOG_URI)

missing=()
for v in "${REQUIRED_VARS[@]}"; do
  [[ -n "${!v:-}" ]] || missing+=("$v")
done
[[ -n "$REGION" ]] || missing+=("SC_AWS_REGION")

INPUT_BASE="s3://${BUCKET:-<SC_ARTIFACT_BUCKET>}/${PREFIX}/${ENVIRONMENT}/inputs"
OUTPUT_ROOT="s3://${BUCKET:-<SC_ARTIFACT_BUCKET>}/${PREFIX}/${ENVIRONMENT}/out/attempt-${ATTEMPT}"
JAR_URI="${INPUT_BASE}/${JAR_KEY}"
BOOTSTRAP_URI="${INPUT_BASE}/bootstrap/fetch-dtd.sh"
DTD_URI="${INPUT_BASE}/dtd/${DTD_FILE}"
SNAPSHOT_PREFIX_URI="${OUTPUT_ROOT}/${SNAPSHOT}/"
DBLP_KEY="${PREFIX}/${ENVIRONMENT}/inputs/dblp/${DBLP_FILE}"
# P15-WO-01 contract: the export root; the driver appends /<snapshot>/<runId>/phase4-jsonl/.
EXPORT_ROOT="s3://${CURATED:-<SC_CURATED_BUCKET>}/curated/hadoop"

# Driver arguments. Source versions are fixed by the committed sample provenance files; the DBLP
# object is a prefix of the pinned release (--sv dblp=DBLP_RELEASE). --attempt is the same number as
# the output root's attempt-<n> (both change together; the run ID depends on it).
DRIVER_ARGS=(
  --output-root "$OUTPUT_ROOT"
  --export-jsonl-root "$EXPORT_ROOT"
  --snapshot "$SNAPSHOT"
  --dtd "$DTD_LOCAL"
  --dblp "${INPUT_BASE}/dblp/${DBLP_FILE}"
  --openalex-works "${INPUT_BASE}/openalex/${OPENALEX_WORKS_FILE}"
  --openalex-authors "${INPUT_BASE}/openalex/${OPENALEX_AUTHORS_FILE}"
  --crossref-works "${INPUT_BASE}/crossref/${CROSSREF_FILE}"
  --orcid-xml "${INPUT_BASE}/orcid/${ORCID_GLOB}"
  --sv "dblp=${DBLP_RELEASE}" --sv openalex=2026-11-04 --sv crossref=2026-11-04 --sv orcid=SYNTHETIC
  --reducers "$REDUCERS"
  --max-team-size 100
  --max-block-size 500
  --attempt "$ATTEMPT"
)

# Step argv for command-runner.jar (server-side step timeout). Positional parameters of the
# constant STEP_SCRIPT: $0 step name, $1 jar URI, $2 node jar path, then hadoop jar's main class and
# driver arguments. Everything after STEP_SCRIPT is data, never parsed as shell on the master.
STEP_ARGS=(
  timeout "--kill-after=${KILL_AFTER_SECONDS}" "$STEP_TIMEOUT_SECONDS"
  env "$HADOOP_CLIENT_ENV"
  bash -c "$STEP_SCRIPT" "$STEP_NAME" "$JAR_URI" "$NODE_JAR" "$MAIN_CLASS" "${DRIVER_ARGS[@]}"
)
AUTO_TERMINATION_POLICY="IdleTimeout=${IDLE_TIMEOUT_SECONDS}"

# ---------------------------------------------------------------- approval record
# Format (key: value lines), written by the human; this script never writes it:
#   approval: bounded-pipeline-run
#   environment: dev
#   max-instances: 2
#   max-minutes: 30
#   instance-type: m5.xlarge
#   estimated-cost-usd: 5
#   max-cost-usd: 10
# (full description in the header comment)
record_value() {
  # prints the value of "key: value" from the record (first match), empty if absent
  local key="$1"
  grep -E "^${key}:[[:space:]]*" "$APPROVAL_RECORD" | head -n 1 | sed -E "s/^${key}:[[:space:]]*//; s/[[:space:]]+\$//" || true
}

check_approval_record() {
  [[ -n "$APPROVAL_RECORD" ]] || die "--approval-record is required with --execute"
  if [[ -L "$APPROVAL_RECORD" ]]; then die "approval record must not be a symlink: $APPROVAL_RECORD"; fi
  [[ -f "$APPROVAL_RECORD" && -r "$APPROVAL_RECORD" ]] || die "approval record not found or unreadable: $APPROVAL_RECORD"
  [[ -s "$APPROVAL_RECORD" ]] || die "approval record is empty: $APPROVAL_RECORD"
  local rdir rbase canon
  rdir="$(cd "$(dirname "$APPROVAL_RECORD")" && pwd -P)" || die "cannot resolve approval record directory"
  rbase="$(basename "$APPROVAL_RECORD")"
  canon="${rdir}/${rbase}"
  [[ "$canon" == "${REPO_ROOT}/docs/agent-runs/"* ]] ||
    die "approval record must be inside ${REPO_ROOT}/docs/agent-runs/ (canonical path: $canon)"
  [[ "$rbase" =~ ^human-gate[^/]*\.md$ ]] || die "approval record basename must match human-gate*.md (got: $rbase)"
  git -C "$REPO_ROOT" ls-files --error-unmatch -- "$canon" >/dev/null 2>&1 ||
    die "approval record is not tracked by git (commit the human gate record first): $canon"
  local a e mi mm it cost maxcost
  a="$(record_value approval)"
  e="$(record_value environment)"
  mi="$(record_value max-instances)"
  mm="$(record_value max-minutes)"
  it="$(record_value instance-type)"
  cost="$(record_value estimated-cost-usd)"
  maxcost="$(record_value max-cost-usd)"
  [[ "$a" == "bounded-pipeline-run" ]] || die "record lacks 'approval: bounded-pipeline-run'"
  [[ "$e" == "$ENVIRONMENT" ]] || die "record environment '$e' does not match --env '$ENVIRONMENT'"
  is_pos_int "$mi" || die "record lacks a numeric max-instances"
  is_pos_int "$mm" || die "record lacks a numeric max-minutes"
  [[ "$cost" =~ ^[0-9]+(\.[0-9]+)?$ ]] || die "record lacks a numeric estimated-cost-usd"
  [[ "$maxcost" =~ ^[0-9]+(\.[0-9]+)?$ ]] || die "record lacks a numeric max-cost-usd"
  awk -v c="$cost" -v m="$maxcost" 'BEGIN { exit !(c + 0 <= m + 0) }' ||
    die "estimated-cost-usd ${cost} exceeds approved ceiling max-cost-usd ${maxcost}"
  ((MAX_INSTANCES <= mi)) || die "--max-instances $MAX_INSTANCES exceeds approved $mi"
  ((MAX_MINUTES <= mm)) || die "--max-minutes $MAX_MINUTES exceeds approved $mm"
  [[ "$it" == "$INSTANCE_TYPE" ]] || die "--instance-type '$INSTANCE_TYPE' differs from approved '$it'"
  APPROVED_COST="$cost"
  APPROVED_MAX_COST="$maxcost"
}
APPROVED_COST="n/a"
APPROVED_MAX_COST="n/a"

# ---------------------------------------------------------------- DBLP input object (P15-WO-06)
# b64_to_hex <base64>: the hex form of an S3 ChecksumSHA256 value.
b64_to_hex() { printf '%s' "$1" | base64 --decode 2>/dev/null | od -An -tx1 | tr -d ' \n'; }
# input_checksum <key> (P15-WO-16a, review finding 2b; workflow engine, --execute): read-only
# head-object of one staged input with --checksum-mode ENABLED; refuses a missing object, an object
# stored without a SHA-256 checksum, and a composite (multipart) checksum, which is not the file's
# sha256; adds "<key>": "<base64>" to CHECKSUMS_JSON (run-summary.json inputs.checksumsSha256).
# Staging uploads use one PUT with --checksum-algorithm SHA256 (scripts/README.md "Staging before
# Experiment A"), so S3 stores the whole-object SHA-256.
CHECKSUMS_JSON='{}'
input_checksum() {
  local head b64
  head="$(aws s3api head-object --region "$REGION" --bucket "$BUCKET" --key "$1" --checksum-mode ENABLED --output json 2>/dev/null)" ||
    die "missing input in S3: s3://${BUCKET}/${1} (nothing started)"
  b64="$(jq -r '.ChecksumSHA256 // empty' <<<"$head")"
  [[ -n "$b64" ]] ||
    die "s3://${BUCKET}/${1} has no SHA-256 checksum in S3; restage it with one PUT and --checksum-algorithm SHA256 (scripts/README.md, Staging before Experiment A; nothing started)"
  [[ ! "$b64" =~ -[0-9]+$ ]] ||
    die "s3://${BUCKET}/${1} has a composite (multipart) SHA-256 checksum '${b64}', not the file's sha256; restage it with one PUT (aws s3api put-object --checksum-algorithm SHA256; nothing started)"
  [[ "$b64" =~ ^[A-Za-z0-9+/]{43}=$ ]] || die "s3://${BUCKET}/${1} has an unexpected ChecksumSHA256 '${b64}' (nothing started)"
  CHECKSUMS_JSON="$(jq -c --arg k "$1" --arg v "$b64" '. + {($k): $v}' <<<"$CHECKSUMS_JSON")"
}
DBLP_BYTES=""
DBLP_S3_SHA256=""
# check_dblp_object: read-only head-object of the DBLP key with its checksum; records the size and
# the S3 SHA-256 (empty when the object was stored without one); with --dblp-sha256 the checksum
# must exist and equal it. Uploads by scripts/stage-dblp-prefix.sh always carry a SHA-256 checksum.
check_dblp_object() {
  local head b64
  head="$(aws s3api head-object --region "$REGION" --bucket "$BUCKET" --key "$DBLP_KEY" --checksum-mode ENABLED --output json 2>/dev/null)" ||
    die "missing input in S3: s3://${BUCKET}/${DBLP_KEY} (stage it with scripts/stage-dblp-prefix.sh)"
  DBLP_BYTES="$(jq -r '.ContentLength // empty' <<<"$head")"
  b64="$(jq -r '.ChecksumSHA256 // empty' <<<"$head")"
  if [[ -n "$b64" ]]; then
    # P15-WO-06a (review finding 5): only the whole-object form (base64 of 32 bytes) is a file's
    # sha256; a composite "<base64>-<parts>" (multipart upload) is refused, never decoded.
    [[ ! "$b64" =~ -[0-9]+$ ]] ||
      die "s3://${BUCKET}/${DBLP_KEY} has a composite (multipart) SHA-256 checksum '${b64}', not a whole-file sha256; restage it with scripts/stage-dblp-prefix.sh (one PUT with a full-object SHA-256)"
    [[ "$b64" =~ ^[A-Za-z0-9+/]{43}=$ ]] || die "s3://${BUCKET}/${DBLP_KEY} has an unexpected ChecksumSHA256 '${b64}'"
    DBLP_S3_SHA256="$(b64_to_hex "$b64")"
    [[ "$DBLP_S3_SHA256" =~ ^[0-9a-f]{64}$ ]] || die "cannot decode the ChecksumSHA256 of s3://${BUCKET}/${DBLP_KEY}"
  fi
  if [[ -n "$DBLP_SHA256" ]]; then
    [[ -n "$DBLP_S3_SHA256" ]] ||
      die "s3://${BUCKET}/${DBLP_KEY} has no SHA-256 checksum in S3, so --dblp-sha256 cannot be verified (stage it with scripts/stage-dblp-prefix.sh)"
    [[ "$DBLP_S3_SHA256" == "$DBLP_SHA256" ]] ||
      die "s3://${BUCKET}/${DBLP_KEY} has sha256 ${DBLP_S3_SHA256}, not the expected --dblp-sha256 ${DBLP_SHA256}"
  fi
  echo "dblp input: s3://${BUCKET}/${DBLP_KEY} bytes=${DBLP_BYTES:-unknown} sha256=${DBLP_S3_SHA256:-<no S3 checksum>}"
}
# dblp_json: the run-summary record of the DBLP input.
dblp_json() {
  jq -n --arg object "$DBLP_FILE" --arg key "s3://${BUCKET}/${DBLP_KEY}" --arg release "$DBLP_RELEASE" \
    --arg expected "$DBLP_SHA256" --arg s3 "$DBLP_S3_SHA256" --arg bytes "$DBLP_BYTES" \
    '{object:$object, uri:$key, release:$release, expectedSha256:(if $expected == "" then null else $expected end),
      s3Sha256:(if $s3 == "" then null else $s3 end), bytes:(if $bytes == "" then null else ($bytes | tonumber) end),
      sha256Verified:($expected != "" and $expected == $s3)}'
}
# The export's sort spill (P15-WO-01a; P15-WO-06b item 5). PipelineDriver.main builds
# `new Configuration()` and its parser refuses -D options, so scholarchain.jsonl-export.spill-dir
# and .sort-buffer-bytes could reach it on EMR only through a *-site.xml (a core-site configuration
# classification); HADOOP_CLIENT_OPTS cannot set the key. Neither engine sets them: the defaults
# apply (64 MiB sort buffer; spill under the client JVM's java.io.tmpdir, /tmp unless set). Reason:
# emr-7.x runs on AL2023 (https://docs.aws.amazon.com/linux/al2023/ug/emr.html), whose /tmp is a
# tmpfs of up to 50% of RAM (https://docs.aws.amazon.com/linux/al2023/ug/compare-al2-al2023-tmp.html),
# about 8 GiB on the 16 GiB m6g.xlarge primary, against an estimated ~105 MB of sort runs at 50k
# works; the EBS root volume (15 GiB gp3 from EMR 6.15) and the 2 x 32 GiB data volumes of a
# *.xlarge (https://docs.aws.amazon.com/emr/latest/ManagementGuide/emr-plan-storage.html) are not
# used. The EMR docs do not name the data volumes' mount path, so a spill dir there would be an
# unverified path whose absence fails the export after the run (a lost attempt). Recorded below.
readonly SPILL_DIR_RECORD='{"key":"scholarchain.jsonl-export.spill-dir","setByThisScript":false,"effective":"default: java.io.tmpdir of the Hadoop client JVM on the primary (/tmp unless set; AL2023 tmpfs, up to 50% of RAM)","sortBufferBytes":"default (scholarchain.jsonl-export.sort-buffer-bytes not set; 64 MiB)","settableOnlyBy":"a *-site.xml on the cluster (core-site configuration classification); not -D, not HADOOP_CLIENT_OPTS","evidence":"declared, not observed: the driver does not print the spill directory"}'
# export_json <run id or "">: the expected Phase 4 JSON-lines export (P15-WO-01 contract).
export_json() {
  jq -n --arg root "$EXPORT_ROOT" --arg snap "$SNAPSHOT" --arg run "$1" --argjson spill "$SPILL_DIR_RECORD" \
    '{root:$root, keyedBy:["snapshot","runId"], sortSpill:$spill,
      uri:(if $run == "" then null else "\($root)/\($snap)/\($run)/phase4-jsonl/" end),
      manifest:(if $run == "" then null else "\($root)/\($snap)/\($run)/phase4-jsonl/export-manifest.json" end),
      stepStdoutLines:"jsonl <file> lines=<n> sha256=<hex> (x4), then jsonl export: <uri>, then complete: <run dir>/_run-manifest.json",
      onFailure:"partial *.jsonl objects stay (the EMR role cannot delete them); rerun with a new --attempt (new run ID, new folder) or a human cleanup"}'
}

# ---------------------------------------------------------------- used attempts (P15-WO-06a, review finding 1)
# The export folder curated/hadoop/<S>/<runId>/ never expires, while the output root
# <prefix>/<env>/out/attempt-<n>/ expires after 14 days, so the output-root emptiness check alone
# would let a used attempt start again after the expiry: the cluster would be provisioned and the
# driver would then refuse the existing export (wasted provisioning, no data loss). The callers
# cannot read the curated bucket (the deployment role has no curated permission; widening it is a
# human security decision), so the check reads this repository's own evidence instead: before any
# AWS call it refuses an attempt of the same environment and snapshot that an earlier Hadoop run
# claimed, as recorded in attempt-claim.json (written just before start-execution or
# create-cluster) or in a run-summary.json, under <repo>/build/bounded-run-report/ or
# <repo>/docs/agent-runs/ (committed evidence archives).
# P15-WO-06b (re-review R1): every claim is ALSO written, create-only, to one fixed ledger path in
# this repository, <repo>/build/bounded-run-report/claims/<env>/<snapshot>/attempt-<n>.json,
# whatever --report-dir is, and that path is checked first; so a run whose --report-dir lies
# outside the scanned trees is still seen (this removes review condition C4). Archived ledger
# entries (archive-evidence.sh copies build/bounded-run-report/*) are found by the scan.
# Limit: a run started from another clone or machine is not seen (the ledger is this checkout's).
readonly CLAIM_FILE="attempt-claim.json"
claim_ledger_path() { printf '%s' "${REPO_ROOT}/build/bounded-run-report/claims/${ENVIRONMENT}/${SNAPSHOT}/attempt-${ATTEMPT}.json"; }
used_attempt_die() { # used_attempt_die <evidence path>
  die "attempt ${ATTEMPT} of snapshot ${SNAPSHOT} (env ${ENVIRONMENT}) was already used by a Hadoop run (${1#"${REPO_ROOT}/"}); its export folder under ${EXPORT_ROOT}/${SNAPSHOT}/ never expires and the driver would refuse it after the cluster is provisioned; use a new --attempt"
}
check_attempt_unused() {
  ((RUN_HADOOP == 1)) || return 0
  local f roots=() hit="" ledger
  ledger="$(claim_ledger_path)"
  [[ ! -e "$ledger" ]] || used_attempt_die "$ledger"
  for f in "${REPO_ROOT}/build/bounded-run-report" "${REPO_ROOT}/docs/agent-runs"; do [[ ! -d "$f" ]] || roots+=("$f"); done
  ((${#roots[@]} > 0)) || return 0
  while IFS= read -r -d '' f; do
    if jq -e --arg e "$ENVIRONMENT" --arg s "$SNAPSHOT" --argjson a "$ATTEMPT" '
        (.environment == $e and .datasetSnapshot == $s and .attempt == $a)
        and ((.kind == "bounded-pipeline-attempt-claim" and .runHadoop == true)
          or (.engine == "workflow" and .configuration.runHadoop == true) or .engine == "direct")' "$f" >/dev/null 2>&1; then
      hit="$f"
      break
    fi
  done < <(find "${roots[@]}" -type f \( -name "$CLAIM_FILE" -o -name run-summary.json -o -path '*/claims/*/attempt-*.json' \) -print0 2>/dev/null)
  [[ -z "$hit" ]] || used_attempt_die "$hit"
}
write_attempt_claim() { # just before the first AWS write; a refused run before it burns no attempt
  ((RUN_HADOOP == 1)) || return 0
  local ledger
  ledger="$(claim_ledger_path)"
  mkdir -p "$(dirname "$ledger")"
  # Create-only (noclobber): a ledger entry that appeared after check_attempt_unused (a concurrent
  # run of the same attempt) stops this run before its first AWS write.
  (
    set -o noclobber
    jq -n --arg e "$ENVIRONMENT" --arg s "$SNAPSHOT" --argjson a "$ATTEMPT" --arg engine "$ENGINE" --arg cap "$CAPACITY" \
      --arg out "$OUTPUT_ROOT" --arg export "$EXPORT_ROOT" --arg at "$(date -u +%Y-%m-%dT%H:%M:%SZ)" --arg report "$REPORT_DIR" \
      --arg git "$(git -C "$REPO_ROOT" rev-parse HEAD 2>/dev/null || echo unknown)" \
      '{kind:"bounded-pipeline-attempt-claim", environment:$e, datasetSnapshot:$s, attempt:$a, runHadoop:true, engine:$engine,
        capacityMode:$cap, outputRoot:$out, exportRoot:$export, reportDir:$report, claimedAt:$at, gitSha:$git}' >"$ledger"
  ) 2>/dev/null || used_attempt_die "$ledger"
  cp "$ledger" "${REPORT_DIR}/${CLAIM_FILE}"
}

# ---------------------------------------------------------------- Spark step inputs (P15-WO-16)
# The values the checks below accept are set in SPARK_V_* for the execute-path checks and the run
# summary. No AWS call; dry runs too. A refusal before start-execution costs nothing, while a
# wrong value found by SparkAnalyticsMain costs a provisioned cluster.
SPARK_V_HADOOP_RUN_DIR="" SPARK_V_HADOOP_FORMAT="" SPARK_V_RESOLUTION_RUN_DIR="" SPARK_V_CONFIG=""
SPARK_V_SPARK_CONFIG="" SPARK_V_OUTPUT_ROOT="" SPARK_V_ATTEMPT="" SPARK_V_HADOOP_KEY=""
# s3_bucket_ok <bucket> <expected or "">: equal to the expected name, or a bucket name when unset.
s3_bucket_ok() { if [[ -n "$2" ]]; then [[ "$1" == "$2" ]]; else [[ "$1" =~ $BUCKET_NAME_RE ]]; fi; }
# spark_uri_parts <uri>: sets SPARK_URI_BUCKET and SPARK_URI_KEY (trailing "/" dropped) or fails.
spark_uri_parts() {
  [[ "$1" == s3://*/* ]] || return 1
  local rest="${1#s3://}"
  SPARK_URI_BUCKET="${rest%%/*}"
  SPARK_URI_KEY="${rest#*/}"
  SPARK_URI_KEY="${SPARK_URI_KEY%/}"
  [[ -n "$SPARK_URI_KEY" && "$SPARK_URI_KEY" != *//* ]]
}
check_spark_step_args() {
  local n=${#SPARK_ARGS[@]} i flag value seen=" " f known
  ((n % 2 == 0)) || die "--spark-arg values must be flag/value pairs (${SPARK_INPUTS_RULE}): got ${n} values"
  for ((i = 0; i < n; i += 2)); do
    flag="${SPARK_ARGS[i]}"
    value="${SPARK_ARGS[i + 1]}"
    known=0
    for f in "${SPARK_FLAGS[@]}"; do [[ "$flag" != "$f" ]] || known=1; done
    ((known == 1)) || die "--spark-arg '${flag}' is not a flag of ${SPARK_MAIN_CLASS} (allowed: ${SPARK_FLAGS[*]})"
    [[ "$seen" != *" ${flag} "* ]] || die "--spark-arg ${flag} is given twice"
    seen="${seen}${flag} "
    [[ -n "$value" && "$value" != --* ]] || die "--spark-arg ${flag} needs a value"
    case "$flag" in
      --hadoop-run-dir) SPARK_V_HADOOP_RUN_DIR="$value" ;;
      --hadoop-format) SPARK_V_HADOOP_FORMAT="$value" ;;
      --resolution-run-dir) SPARK_V_RESOLUTION_RUN_DIR="$value" ;;
      --config) SPARK_V_CONFIG="$value" ;;
      --spark-config) SPARK_V_SPARK_CONFIG="$value" ;;
      --output-root) SPARK_V_OUTPUT_ROOT="$value" ;;
      --attempt) SPARK_V_ATTEMPT="$value" ;;
    esac
  done
  for f in "${SPARK_FLAGS[@]}"; do
    [[ "$seen" == *" ${f} "* ]] || die "--spark-arg ${f} is missing (${SPARK_INPUTS_RULE} needs all of: ${SPARK_FLAGS[*]})"
  done
  [[ "$SPARK_V_HADOOP_FORMAT" == "$SPARK_HADOOP_FORMAT" ]] ||
    die "--spark-arg --hadoop-format must be ${SPARK_HADOOP_FORMAT} (PipelineDriver writes SequenceFile parts), not '${SPARK_V_HADOOP_FORMAT}'"
  [[ "$SPARK_V_ATTEMPT" == "$ATTEMPT" ]] ||
    die "--spark-arg --attempt ${SPARK_V_ATTEMPT} differs from --attempt ${ATTEMPT} (the Spark run ID depends on it; one attempt number per run)"
  # Hadoop run directory: <artifact>/<prefix>/<env>/out/attempt-<n>/<snapshot>/<run ID>.
  local out_prefix="${PREFIX}/${ENVIRONMENT}/out/attempt-" rest hn hs hr
  spark_uri_parts "$SPARK_V_HADOOP_RUN_DIR" && s3_bucket_ok "$SPARK_URI_BUCKET" "$BUCKET" && [[ "$SPARK_URI_KEY" == "${out_prefix}"* ]] ||
    die "--spark-arg --hadoop-run-dir must be s3://${BUCKET:-<SC_ARTIFACT_BUCKET>}/${out_prefix}<n>/${SNAPSHOT}/<Hadoop run ID>, not '${SPARK_V_HADOOP_RUN_DIR}'"
  rest="${SPARK_URI_KEY#"${out_prefix}"}"
  hn="${rest%%/*}"
  rest="${rest#*/}"
  hs="${rest%%/*}"
  hr="${rest#*/}"
  [[ "$hn" =~ ^[1-9][0-9]?$ && "$hs" == "$SNAPSHOT" && "$hr" =~ $SPARK_RUN_DIR_RE ]] ||
    die "--spark-arg --hadoop-run-dir must be s3://${BUCKET:-<SC_ARTIFACT_BUCKET>}/${out_prefix}<n>/${SNAPSHOT}/<Hadoop run ID> (snapshot = --snapshot), not '${SPARK_V_HADOOP_RUN_DIR}'"
  SPARK_V_HADOOP_KEY="$SPARK_URI_KEY"
  # Entity-resolution run directory: <curated>/curated/entity-resolution/<snapshot>/<ER run ID>.
  local er_prefix="curated/entity-resolution/${SNAPSHOT}/"
  spark_uri_parts "$SPARK_V_RESOLUTION_RUN_DIR" && s3_bucket_ok "$SPARK_URI_BUCKET" "$CURATED" &&
    [[ "$SPARK_URI_KEY" == "${er_prefix}"* && "${SPARK_URI_KEY#"${er_prefix}"}" =~ $SPARK_RUN_DIR_RE ]] ||
    die "--spark-arg --resolution-run-dir must be s3://${CURATED:-<SC_CURATED_BUCKET>}/${er_prefix}<ER run ID>, not '${SPARK_V_RESOLUTION_RUN_DIR}'"
  # Configuration documents: the fixed keys under <prefix>/<env>/inputs/.
  local inputs="${PREFIX}/${ENVIRONMENT}/inputs"
  spark_uri_parts "$SPARK_V_CONFIG" && s3_bucket_ok "$SPARK_URI_BUCKET" "$BUCKET" && [[ "$SPARK_URI_KEY" == "${inputs}/${SPARK_APP_CONFIG_KEY}" ]] ||
    die "--spark-arg --config must be s3://${BUCKET:-<SC_ARTIFACT_BUCKET>}/${inputs}/${SPARK_APP_CONFIG_KEY}, not '${SPARK_V_CONFIG}'"
  spark_uri_parts "$SPARK_V_SPARK_CONFIG" && s3_bucket_ok "$SPARK_URI_BUCKET" "$BUCKET" && [[ "$SPARK_URI_KEY" == "${inputs}/${SPARK_ANALYTICS_CONFIG_KEY}" ]] ||
    die "--spark-arg --spark-config must be s3://${BUCKET:-<SC_ARTIFACT_BUCKET>}/${inputs}/${SPARK_ANALYTICS_CONFIG_KEY}, not '${SPARK_V_SPARK_CONFIG}'"
  # Output root: graph/spark/<snapshot> in the graph bucket (no variable names it; the EMR role can
  # write only graph/spark/ there, modules/workflow emr_out).
  spark_uri_parts "$SPARK_V_OUTPUT_ROOT" && [[ "$SPARK_URI_BUCKET" =~ $BUCKET_NAME_RE && "$SPARK_URI_KEY" == "graph/spark/${SNAPSHOT}" ]] ||
    die "--spark-arg --output-root must be s3://<graph bucket>/graph/spark/${SNAPSHOT} (the loader reads graph/spark/<snapshot>/<Spark run ID>/), not '${SPARK_V_OUTPUT_ROOT}'"
}
# spark_inputs_json: the run-summary record of the Spark step inputs (provenance).
spark_inputs_json() {
  jq -n --arg rule "$SPARK_INPUTS_RULE" --arg cls "$SPARK_MAIN_CLASS" --arg h "$SPARK_V_HADOOP_RUN_DIR" \
    --arg f "$SPARK_V_HADOOP_FORMAT" --arg r "$SPARK_V_RESOLUTION_RUN_DIR" --arg c "$SPARK_V_CONFIG" \
    --arg s "$SPARK_V_SPARK_CONFIG" --arg o "$SPARK_V_OUTPUT_ROOT" --argjson a "$SPARK_V_ATTEMPT" \
    '{rule:$rule, mainClass:$cls, hadoopRunDir:$h, hadoopFormat:$f, resolutionRunDir:$r, config:$c, sparkConfig:$s,
      outputRoot:$o, attempt:$a,
      checkedReadOnlyBeforeStart:["config (head-object)", "sparkConfig (head-object)", "hadoopRunDir/_SUCCESS", "hadoopRunDir/_run-manifest.json"],
      notChecked:"resolutionRunDir (curated bucket) and outputRoot (graph bucket): the caller has no read permission there; SparkAnalyticsMain refuses a missing input or an existing run directory"}'
}

# spark_runtime_keys: the three staged runtime keys, one per line (SPARK_RUNTIME_FILES order).
spark_runtime_keys() {
  local f
  for f in "${SPARK_RUNTIME_FILES[@]}"; do echo "${PREFIX}/${ENVIRONMENT}/inputs/${SPARK_RUNTIME_DIR}/${f}"; done
}
# spark_runtime_sha_json: the expected values as a JSON array ("" for an unset one; dry runs only).
spark_runtime_sha_json() {
  local v
  for v in "${SPARK_RUNTIME_SHA_VARS[@]}"; do printf '%s\0' "${!v:-}"; done | jq -Rs 'split("\u0000") | .[:-1]'
}
# check_spark_runtime_sums (--execute, after input_checksum read every staged key): each runtime
# object's S3 SHA-256 must equal the human's expected value; nothing has started yet.
check_spark_runtime_sums() {
  local i key v b64 hex
  for i in "${!SPARK_RUNTIME_FILES[@]}"; do
    key="${PREFIX}/${ENVIRONMENT}/inputs/${SPARK_RUNTIME_DIR}/${SPARK_RUNTIME_FILES[i]}"
    v="${SPARK_RUNTIME_SHA_VARS[i]}"
    b64="$(jq -r --arg k "$key" '.[$k] // empty' <<<"$CHECKSUMS_JSON")"
    hex="$(b64_to_hex "$b64")"
    [[ "$hex" == "${!v}" ]] ||
      die "s3://${BUCKET}/${key} has sha256 ${hex:-<none>}, not the expected ${v} ${!v} (nothing started)"
    echo "spark runtime: s3://${BUCKET}/${key} sha256=${hex} = ${v}"
  done
}
# spark_runtime_json: the run-summary record of the Spark runtime (provenance).
spark_runtime_json() {
  local i key v files='[]'
  for i in "${!SPARK_RUNTIME_FILES[@]}"; do
    key="${PREFIX}/${ENVIRONMENT}/inputs/${SPARK_RUNTIME_DIR}/${SPARK_RUNTIME_FILES[i]}"
    v="${SPARK_RUNTIME_SHA_VARS[i]}"
    files="$(jq -c --arg k "$key" --arg v "$v" --arg e "${!v}" --arg s "$(b64_to_hex "$(jq -r --arg k "$key" '.[$k] // empty' <<<"$CHECKSUMS_JSON")")" \
      '. + [{key:$k, expectedFrom:$v, expectedSha256:$e, s3Sha256:$s, sha256Verified:($e == $s)}]' <<<"$files")"
  done
  jq -n --arg rule "$SPARK_RUNTIME_RULE" --argjson files "$files" \
    '{rule:$rule, files:$files, runtime:"Apache Spark 3.5.9 for Scala 2.13 (prebuilt, hadoop3) with hadoop-aws 3.3.4 and aws-java-sdk-bundle 1.12.262 (s3a), on EMR YARN",
      deviation:"Apache Spark 3.5.9/2.13 instead of EMR 7.12.0 Spark 3.5.6/2.12 (P15-WO-24)",
      onClusterCheck:"the step wrapper checks each copied file with sha256sum against sparkRuntimeSha256 before tar and spark-submit; its stdout has one sha256 line per file and spark-submit --version"}'
}

# ---------------------------------------------------------------- workflow engine (Phase 12)
# Starts one execution of the Terraform-defined state machine; the cluster lifecycle and every
# server-side bound live in the state machine (infra/terraform/modules/workflow). Read-only polling.
build_workflow_input() { # prints the execution input JSON (the state machine input contract)
  local base="${PREFIX}/${ENVIRONMENT}/inputs"
  local hadoop_json='[]' spark_json='[]'
  # capacityMode is always sent (the Validate state requires it, P15-WO-06).
  if ((RUN_HADOOP == 1)); then
    hadoop_json="$(printf '%s\0' "${DRIVER_ARGS[@]}" | jq -Rs 'split("\u0000") | .[:-1]')"
  fi
  if ((RUN_SPARK == 1)) && ((${#SPARK_ARGS[@]} > 0)); then
    spark_json="$(printf '%s\0' "${SPARK_ARGS[@]}" | jq -Rs 'split("\u0000") | .[:-1]')"
  fi
  jq -n --arg snap "$SNAPSHOT" --argjson attempt "$ATTEMPT" --arg capacity "$CAPACITY" \
    --argjson runHadoop "$([[ $RUN_HADOOP == 1 ]] && echo true || echo false)" \
    --argjson runSpark "$([[ $RUN_SPARK == 1 ]] && echo true || echo false)" \
    --arg hjar "${base}/${JAR_KEY}" --arg boot "${base}/bootstrap/fetch-dtd.sh" --arg dtd "${base}/dtd/${DTD_FILE}" \
    --arg sjar "${base}/${SPARK_JAR_KEY}" --argjson hargs "$hadoop_json" --argjson sargs "$spark_json" \
    --argjson rtsha "$( ((RUN_SPARK == 1)) && spark_runtime_sha_json || echo '[]')" \
    --argjson capk "$HADOOP_MAX_CANDIDATES" \
    '{snapshot:$snap, attempt:$attempt, capacityMode:$capacity, runHadoop:$runHadoop, runSpark:$runSpark}
     + (if $runHadoop then {hadoopJarKey:$hjar, bootstrapKey:$boot, dtdKey:$dtd, hadoopArgs:$hargs,
         hadoopMaxCandidatesPerMember:$capk} else {} end)
     + (if $runSpark then {sparkJarKey:$sjar, sparkArgs:$sargs, sparkRuntimeSha256:$rtsha} else {} end)'
}

workflow_main() {
  [[ "$ENVIRONMENT" == "course" ]] || die "--engine workflow needs --env course (the Terraform environment)"
  [[ "$PREFIX" == "bounded-run" ]] || die "--engine workflow needs SC_S3_PREFIX=bounded-run (the state machine reads bounded-run/ keys only)"
  ((STEP_TIMEOUT_GIVEN == 0)) || die "--step-timeout-minutes is fixed by Terraform in workflow mode (emr_bounds); remove it"
  # The state machine's Validate state accepts attempt 1..WORKFLOW_MAX_ATTEMPT only; refuse here,
  # before start-execution, instead of failing inside the execution (P12-R1-16).
  # The length test comes first so that an over-long number never reaches arithmetic (overflow).
  if ! [[ "$ATTEMPT" =~ ^[1-9][0-9]*$ && ${#ATTEMPT} -le ${#WORKFLOW_MAX_ATTEMPT} ]] || ((ATTEMPT > WORKFLOW_MAX_ATTEMPT)); then
    die "--attempt ${ATTEMPT} is outside the state machine's range 1..${WORKFLOW_MAX_ATTEMPT}"
  fi
  ((${#SNAPSHOT} <= WORKFLOW_MAX_SNAPSHOT_CHARS)) ||
    die "--snapshot is longer than the state machine's ${WORKFLOW_MAX_SNAPSHOT_CHARS} characters"
  ((${#DRIVER_ARGS[@]} <= WORKFLOW_MAX_ARGS)) || die "more than ${WORKFLOW_MAX_ARGS} Hadoop driver arguments"
  # P15-WO-39: the cap flag reaches the driver only through hadoopMaxCandidatesPerMember (the
  # Validate state refuses it inside hadoopArgs).
  local da
  for da in "${DRIVER_ARGS[@]}"; do
    [[ "$da" != "$HADOOP_CAP_FLAG" ]] || die "the driver arguments must not carry ${HADOOP_CAP_FLAG} (it is passed as hadoopMaxCandidatesPerMember)"
  done
  ((RUN_HADOOP == 1 || RUN_SPARK == 1)) || die "nothing to run: --no-hadoop without --run-spark"
  if ((RUN_SPARK == 1)); then
    [[ -n "$SPARK_JAR_KEY" ]] || SPARK_JAR_KEY="$SPARK_JAR_KEY_DEFAULT" # P15-WO-16
    [[ "$SPARK_JAR_KEY" =~ ^[A-Za-z0-9._/=-]+\.jar$ && "$SPARK_JAR_KEY" != /* && "$SPARK_JAR_KEY" != *..* && "$SPARK_JAR_KEY" != *//* ]] ||
      die "--spark-jar-key must be a relative .jar key without '..'"
    ((${#SPARK_ARGS[@]} <= WORKFLOW_MAX_ARGS)) || die "at most ${WORKFLOW_MAX_ARGS} --spark-arg values"
    local a
    for a in ${SPARK_ARGS[@]+"${SPARK_ARGS[@]}"}; do
      [[ "$a" =~ ^[A-Za-z0-9._=:/,+-]+$ ]] || die "--spark-arg has characters outside [A-Za-z0-9._=:/,+-]"
    done
  else
    [[ -z "$SPARK_JAR_KEY" && ${#SPARK_ARGS[@]} -eq 0 ]] || die "--spark-jar-key/--spark-arg need --run-spark"
  fi
  # Both keys are already limited to [A-Za-z0-9._/=-] without ".." (no glob characters), so the
  # unquoted split on "/" below is safe. The Validate state also refuses a "." segment.
  local seg
  # shellcheck disable=SC2086
  for seg in ${JAR_KEY//\// } ${SPARK_JAR_KEY//\// }; do
    [[ "$seg" != "." ]] || die "a jar key may not contain a '.' segment (the state machine refuses it)"
  done
  ((RUN_SPARK == 0)) || check_spark_step_args # P15-WO-16, spark-step-inputs/1
  if ((RUN_SPARK == 1)); then # P15-WO-24, spark-runtime/1: a malformed value is refused at once
    for v in "${SPARK_RUNTIME_SHA_VARS[@]}"; do
      [[ -z "${!v:-}" || "${!v}" =~ ^[0-9a-f]{64}$ ]] || die "${v} must be 64 lowercase hex characters (the sha256 of the staged file)"
    done
  fi
  local wf_missing=() v
  for v in SC_PIPELINE_STATE_MACHINE_ARN SC_ARTIFACT_BUCKET SC_CURATED_BUCKET SC_EMR_INSTANCE_TYPE SC_EMR_MAX_NODES SC_EMR_FIXED_NODES \
    SC_EMR_HADOOP_CLIENT_HEAP_MB SC_PIPELINE_MAX_SECONDS; do
    [[ -n "${!v:-}" ]] || wf_missing+=("$v")
  done
  [[ -n "$REGION" ]] || wf_missing+=("SC_AWS_REGION")
  if ((RUN_SPARK == 1)); then
    for v in "${SPARK_RUNTIME_SHA_VARS[@]}"; do [[ -n "${!v:-}" ]] || wf_missing+=("$v"); done
  fi
  if ((${#wf_missing[@]} == 0)); then
    [[ "$SC_EMR_INSTANCE_TYPE" == "$INSTANCE_TYPE" ]] ||
      die "--instance-type ${INSTANCE_TYPE} differs from the state machine's ${SC_EMR_INSTANCE_TYPE} (terraform output emr_bounds)"
    [[ "$SC_EMR_MAX_NODES" =~ ^[1-3]$ && "$SC_EMR_FIXED_NODES" =~ ^[1-3]$ ]] ||
      die "SC_EMR_MAX_NODES and SC_EMR_FIXED_NODES must be 1..3 (terraform output emr_bounds)"
    ((SC_EMR_FIXED_NODES <= SC_EMR_MAX_NODES)) || die "SC_EMR_FIXED_NODES ${SC_EMR_FIXED_NODES} exceeds SC_EMR_MAX_NODES ${SC_EMR_MAX_NODES}"
    # The node bound of the chosen capacity mode (P15-WO-06): fixed = primary + core, managed = the
    # state machine's whole bound. managed needs scale-out nodes (max above fixed; P15-WO-42: core
    # nodes added by managed scaling, counted by emr_spot_task_max_nodes, a name kept).
    local mode_nodes="$SC_EMR_FIXED_NODES"
    if [[ "$CAPACITY" == "managed" ]]; then
      ((SC_EMR_MAX_NODES > SC_EMR_FIXED_NODES)) ||
        die "--capacity managed needs scale-out nodes (emr_spot_task_max_nodes > 0): the state machine's bound ${SC_EMR_MAX_NODES} equals its fixed bound"
      mode_nodes="$SC_EMR_MAX_NODES"
    fi
    [[ "$mode_nodes" == "$MAX_INSTANCES" ]] ||
      die "--max-instances ${MAX_INSTANCES} differs from the state machine's node bound ${mode_nodes} for --capacity ${CAPACITY}"
    [[ "$SC_EMR_HADOOP_CLIENT_HEAP_MB" =~ ^[1-9][0-9]{2,3}$ ]] || die "SC_EMR_HADOOP_CLIENT_HEAP_MB must be a number of MiB (terraform output emr_bounds.hadoop_client_heap_mb)"
    [[ "$SC_PIPELINE_MAX_SECONDS" =~ ^[1-9][0-9]*$ ]] || die "SC_PIPELINE_MAX_SECONDS must be a positive integer"
    ((SC_PIPELINE_MAX_SECONDS <= MAX_MINUTES * 60)) ||
      die "--max-minutes ${MAX_MINUTES} is below the state machine's worst case ${SC_PIPELINE_MAX_SECONDS}s"
    [[ "$SC_PIPELINE_STATE_MACHINE_ARN" =~ ^arn:aws[a-z-]*:states:[a-z0-9-]+:[0-9]{12}:stateMachine:[A-Za-z0-9_-]+$ ]] ||
      die "SC_PIPELINE_STATE_MACHINE_ARN is not a state machine ARN"
  fi

  local exec_name input_file
  exec_name="$(printf '%s' "${ENVIRONMENT}-${SNAPSHOT}-a${ATTEMPT}-$(date -u +%Y%m%dT%H%M%SZ)" | tr -c 'A-Za-z0-9_-' '-' | cut -c1-80)"
  input_file="$(mktemp)"
  build_workflow_input >"$input_file"

  echo "== run-bounded-pipeline (engine workflow): $( ((EXECUTE == 1)) && echo EXECUTE || echo 'DRY RUN (no AWS call made)') =="
  echo "environment      : ${ENVIRONMENT}"
  echo "dataset snapshot : ${SNAPSHOT}"
  echo "attempt          : ${ATTEMPT}"
  echo "capacity mode    : ${CAPACITY}"
  echo "steps            : hadoop=$( ((RUN_HADOOP == 1)) && echo yes || echo no) spark=$( ((RUN_SPARK == 1)) && echo yes || echo no)"
  if ((RUN_HADOOP == 1)); then
    echo "dblp input       : s3://${BUCKET:-<SC_ARTIFACT_BUCKET>}/${DBLP_KEY} (expected sha256 ${DBLP_SHA256:-<not given>})"
    echo "jsonl export     : ${EXPORT_ROOT}/${SNAPSHOT}/<runId>/phase4-jsonl/ (client heap ${SC_EMR_HADOOP_CLIENT_HEAP_MB:-<unset>} MiB)"
    if ((HADOOP_MAX_CANDIDATES == 0)); then
      echo "candidate cap    : off (hadoopMaxCandidatesPerMember 0; the driver argv is Experiment A's)"
    else
      echo "candidate cap    : ${HADOOP_CAP_FLAG} ${HADOOP_MAX_CANDIDATES} (hadoopMaxCandidatesPerMember ${HADOOP_MAX_CANDIDATES}; the state machine appends it after the hadoopArgs)"
    fi
  fi
  if ((RUN_SPARK == 1)); then
    echo "spark inputs     : ${SPARK_INPUTS_RULE} OK; ${SPARK_MAIN_CLASS} s3://${BUCKET:-<SC_ARTIFACT_BUCKET>}/${PREFIX}/${ENVIRONMENT}/inputs/${SPARK_JAR_KEY}"
    echo "  hadoop run dir : ${SPARK_V_HADOOP_RUN_DIR} (${SPARK_V_HADOOP_FORMAT})"
    echo "  ER run dir     : ${SPARK_V_RESOLUTION_RUN_DIR}"
    echo "  config         : ${SPARK_V_CONFIG}"
    echo "  spark config   : ${SPARK_V_SPARK_CONFIG}"
    echo "  output root    : ${SPARK_V_OUTPUT_ROOT} (attempt ${SPARK_V_ATTEMPT})"
    echo "spark runtime    : ${SPARK_RUNTIME_RULE} Apache Spark 3.5.9 for Scala 2.13 on YARN, s3a (EMR's own Spark 3.5.6 is Scala 2.12)"
    local i
    for i in "${!SPARK_RUNTIME_FILES[@]}"; do
      echo "  s3://${BUCKET:-<SC_ARTIFACT_BUCKET>}/${PREFIX}/${ENVIRONMENT}/inputs/${SPARK_RUNTIME_DIR}/${SPARK_RUNTIME_FILES[i]} expected sha256 ${SPARK_RUNTIME_SHA_VARS[i]}=$(v="${SPARK_RUNTIME_SHA_VARS[i]}"; echo "${!v:-<unset>}")"
    done
  fi
  echo "state machine    : ${SC_PIPELINE_STATE_MACHINE_ARN:-<unset: SC_PIPELINE_STATE_MACHINE_ARN>}"
  echo "execution name   : ${exec_name}"
  echo "server-side bound: state machine (Task TimeoutSeconds, step timeout, provisioning bound, Catch -> terminateCluster, IdleTimeout); worst case ${SC_PIPELINE_MAX_SECONDS:-<unset>}s"
  echo "client-side bound: read-only polling for ${MAX_MINUTES} min; the client never creates or terminates the cluster"
  echo "bounds           : nodes fixed=${SC_EMR_FIXED_NODES:-<unset>} managed=${SC_EMR_MAX_NODES:-<unset>} (cli ${MAX_INSTANCES}, --capacity ${CAPACITY}), type=${SC_EMR_INSTANCE_TYPE:-<unset>} (cli ${INSTANCE_TYPE})"
  if ((${#wf_missing[@]} > 0)); then echo "unset now        : ${wf_missing[*]}"; else echo "unset now        : none"; fi
  echo "execution input  :"
  jq . "$input_file"
  echo "Planned actions (in order):"
  echo "  1. check the approval record (also 'engine: workflow'); read-only head-object --checksum-mode ENABLED for each staged input (refused without a whole-object SHA-256 checksum; recorded as inputs.checksumsSha256)"
  ((RUN_SPARK == 0)) || echo "     Spark runtime: each spark-runtime/ object's S3 SHA-256 must equal ${SPARK_RUNTIME_SHA_VARS[*]} (refused otherwise; recorded as inputs.sparkRuntime)"
  if ((RUN_HADOOP == 1)); then
    echo "  2. refuse if ${OUTPUT_ROOT}/ already has any object (no delete, no overwrite)"
  else
    echo "  2. Spark only: read-only head-object of both configuration documents and of the Hadoop run's _SUCCESS and _run-manifest.json (the Hadoop output root is not checked: its Hadoop step wrote it)"
  fi
  echo "  3. aws stepfunctions start-execution --name ${exec_name} (the only write)"
  echo "  4. poll describe-execution every ${POLL_SECONDS}s (read-only) until it ends or ${MAX_MINUTES} min pass"
  echo "  5. on SUCCEEDED: require one run directory with _SUCCESS and _run-manifest.json (hadoop runs), copy the manifest and a run summary to ${REPORT_DIR}/"

  check_workflow_record() {
    check_approval_record
    [[ "$(record_value engine)" == "workflow" ]] || die "record lacks 'engine: workflow'"
    # P15-WO-06: the human approves the capacity mode (A: fixed, B: managed) by name.
    [[ "$(record_value capacity)" == "$CAPACITY" ]] || die "record 'capacity: $(record_value capacity)' does not match --capacity ${CAPACITY}"
    # P15-WO-39: the candidate cap is a stated policy deviation the human re-approves by value. K > 0
    # needs "hadoop-max-candidates-per-member: K" in the record; K = 0 accepts the key absent or 0.
    local rk
    rk="$(record_value hadoop-max-candidates-per-member)"
    if ((HADOOP_MAX_CANDIDATES > 0)); then
      [[ "$rk" == "$HADOOP_MAX_CANDIDATES" ]] ||
        die "record 'hadoop-max-candidates-per-member: ${rk}' does not match --hadoop-max-candidates-per-member ${HADOOP_MAX_CANDIDATES} (the cap is a policy deviation the record must approve by value)"
    else
      [[ -z "$rk" || "$rk" == 0 ]] ||
        die "record 'hadoop-max-candidates-per-member: ${rk}' approves a cap, but --hadoop-max-candidates-per-member is 0 (off)"
    fi
  }
  if ((EXECUTE == 0)); then
    if [[ -n "$APPROVAL_RECORD" ]]; then
      check_workflow_record
      echo "approval record OK (local check): estimated-cost-usd=${APPROVED_COST} max-cost-usd=${APPROVED_MAX_COST}"
    fi
    rm -f "$input_file"
    exit 0
  fi

  ((${#wf_missing[@]} == 0)) || die "unset environment variables: ${wf_missing[*]}"
  check_workflow_record
  require_aws_cli
  mkdir -p "$REPORT_DIR"
  cp "$input_file" "${REPORT_DIR}/execution-input.json"

  echo "-- read-only input checks"
  # P15-WO-16a (review finding 2b): every staged input is read with its S3 SHA-256 checksum
  # (head-object --checksum-mode ENABLED); an input without a whole-object ChecksumSHA256 is
  # refused, and the values go to run-summary.json inputs.checksumsSha256 (S3 key -> base64), which
  # the experiment stages compare across the chain. The Hadoop run's _SUCCESS and _run-manifest.json
  # (written by EMR, not staged) are checked for existence only.
  local key base_inputs="${PREFIX}/${ENVIRONMENT}/inputs" staged=()
  while IFS= read -r key; do staged+=("$key"); done < <(jq -r '[.hadoopJarKey, .bootstrapKey, .dtdKey, .sparkJarKey] | map(select(. != null)) | .[]' "$input_file")
  if ((RUN_HADOOP == 1)); then
    check_dblp_object
    # P15-WO-06a (review INFO b): the other driver inputs too, as the direct engine does.
    staged+=("$DBLP_KEY" "${base_inputs}/openalex/${OPENALEX_WORKS_FILE}" "${base_inputs}/openalex/${OPENALEX_AUTHORS_FILE}"
      "${base_inputs}/crossref/${CROSSREF_FILE}")
    local orcid_keys
    orcid_keys="$(aws s3api list-objects-v2 --region "$REGION" --bucket "$BUCKET" \
      --prefix "${base_inputs}/orcid/${ORCID_PREFIX_FILTER}" --query 'Contents[].Key' --output json)" ||
      die "could not list ORCID inputs (AWS call failed; nothing started)"
    jq -e 'type == "array" and length > 0 and all(type == "string")' <<<"$orcid_keys" >/dev/null 2>&1 ||
      die "no ORCID synthetic inputs under s3://${BUCKET}/${base_inputs}/orcid/"
    while IFS= read -r key; do staged+=("$key"); done < <(jq -r '.[]' <<<"$orcid_keys")
  fi
  if ((RUN_SPARK == 1)); then
    # P15-WO-16: the Spark step's inputs that the caller can read (artifact bucket), before any write.
    staged+=("${base_inputs}/${SPARK_APP_CONFIG_KEY}" "${base_inputs}/${SPARK_ANALYTICS_CONFIG_KEY}")
    while IFS= read -r key; do staged+=("$key"); done < <(spark_runtime_keys) # P15-WO-24
    for key in "${SPARK_V_HADOOP_KEY}/_SUCCESS" "${SPARK_V_HADOOP_KEY}/_run-manifest.json"; do
      aws s3api head-object --region "$REGION" --bucket "$BUCKET" --key "$key" >/dev/null 2>&1 ||
        die "missing Spark input in S3: s3://${BUCKET}/${key} (nothing started)"
    done
  fi
  CHECKSUMS_JSON='{}'
  for key in "${staged[@]}"; do input_checksum "$key"; done
  ((RUN_SPARK == 0)) || check_spark_runtime_sums # P15-WO-24, spark-runtime/1
  if ((RUN_HADOOP == 1)); then
    # The Hadoop output root of this attempt must be empty. Not for a Spark-only run (P15-WO-16):
    # the Hadoop step of the same attempt wrote it, and the Spark step writes only under
    # --output-root (graph/spark/<snapshot>/); SparkAnalyticsMain refuses an existing run directory.
    local existing
    # shellcheck disable=SC2016 # JMESPath literal
    existing="$(aws s3api list-objects-v2 --region "$REGION" --bucket "$BUCKET" \
      --prefix "${PREFIX}/${ENVIRONMENT}/out/attempt-${ATTEMPT}/" --max-keys 1 \
      --query 'length(Contents || `[]`)' --output text)" || die "could not list the output prefix (AWS call failed)"
    [[ "$existing" =~ ^[0-9]+$ ]] || die "unexpected listing result '${existing}'"
    ((existing == 0)) || die "output prefix ${OUTPUT_ROOT}/ is not empty; use a new --attempt (a failed attempt's output and any partial phase4-jsonl export stay; nothing is deleted)"
  fi

  write_attempt_claim
  echo "-- starting execution ${exec_name}"
  local exec_arn status="" start=$SECONDS
  exec_arn="$(aws stepfunctions start-execution --region "$REGION" --state-machine-arn "$SC_PIPELINE_STATE_MACHINE_ARN" \
    --name "$exec_name" --input "file://${input_file}" --query executionArn --output text)" || die "start-execution failed"
  echo "execution: ${exec_arn}"
  while ((SECONDS - start <= MAX_MINUTES * 60)); do
    status="$(aws stepfunctions describe-execution --region "$REGION" --execution-arn "$exec_arn" --query status --output text)" ||
      die "describe-execution failed; the state machine still bounds and terminates the cluster: ${exec_arn}"
    echo "  $(date -u +%H:%M:%S)Z status=${status} elapsed=$((SECONDS - start))s"
    [[ "$status" == "RUNNING" ]] || break
    sleep "$POLL_SECONDS"
  done
  aws stepfunctions describe-execution --region "$REGION" --execution-arn "$exec_arn" \
    --query '{status:status, startDate:startDate, stopDate:stopDate, error:error, cause:cause, output:output}' \
    --output json >"${REPORT_DIR}/execution.json" || true
  [[ "$status" == "SUCCEEDED" ]] ||
    die "execution ended ${status:-unknown} (or polling bound reached); evidence ${REPORT_DIR}/execution.json; cluster logs under SC_EMR_LOG_URI; the state machine terminates the cluster on every failure path; rerun only with a NEW --attempt (attempt ${ATTEMPT}'s output and any partial phase4-jsonl objects under ${EXPORT_ROOT}/${SNAPSHOT}/ stay)"

  local run_uri="" run_id=""
  if ((RUN_HADOOP == 1)); then
    echo "-- verifying Hadoop outputs"
    local run_prefixes runs
    run_prefixes="$(aws s3api list-objects-v2 --region "$REGION" --bucket "$BUCKET" \
      --prefix "${PREFIX}/${ENVIRONMENT}/out/attempt-${ATTEMPT}/${SNAPSHOT}/" --delimiter / \
      --query 'CommonPrefixes[].Prefix' --output text)"
    read -r -a runs <<<"$run_prefixes"
    ((${#runs[@]} == 1)) || die "expected exactly one run directory under ${SNAPSHOT_PREFIX_URI}, found ${#runs[@]}"
    run_uri="s3://${BUCKET}/${runs[0]}"
    run_id="$(basename "${runs[0]}")"
    aws s3api head-object --region "$REGION" --bucket "$BUCKET" --key "${runs[0]}_SUCCESS" >/dev/null || die "_SUCCESS missing under ${run_uri}"
    aws s3 cp --region "$REGION" "${run_uri}_run-manifest.json" "${REPORT_DIR}/_run-manifest.json" --only-show-errors ||
      die "_run-manifest.json missing under ${run_uri}"
    [[ "$(jq -r '.executor // ""' "${REPORT_DIR}/_run-manifest.json")" == "hadoop-job-runner" ]] || die "manifest executor is not hadoop-job-runner"
    [[ "$(jq -r '.datasetSnapshot // ""' "${REPORT_DIR}/_run-manifest.json")" == "$SNAPSHOT" ]] || die "manifest datasetSnapshot differs"
    echo "hadoop run: ${run_id} (${run_uri})"
  fi
  # README Phase 13 work order item 6: dataset snapshot, run IDs (execution ARN, Hadoop run ID),
  # configuration (Region, state machine, bounds, steps, the execution input file) and output
  # locations (output root, Hadoop run URI), plus the commit the run was started from.
  jq -n --arg env "$ENVIRONMENT" --arg snap "$SNAPSHOT" --arg exec "$exec_arn" --arg record "$APPROVAL_RECORD" \
    --arg cost "$APPROVED_COST" --argjson attempt "$ATTEMPT" --slurpfile out "${REPORT_DIR}/execution.json" \
    --arg region "$REGION" --arg sm "$SC_PIPELINE_STATE_MACHINE_ARN" --arg git "$(git -C "$REPO_ROOT" rev-parse HEAD 2>/dev/null || echo unknown)" \
    --arg type "$INSTANCE_TYPE" --argjson nodes "$MAX_INSTANCES" --argjson minutes "$MAX_MINUTES" \
    --argjson maxSeconds "$SC_PIPELINE_MAX_SECONDS" --argjson hadoop "$( ((RUN_HADOOP == 1)) && echo true || echo false)" \
    --argjson spark "$( ((RUN_SPARK == 1)) && echo true || echo false)" --arg sparkJar "$SPARK_JAR_KEY" --arg jar "$JAR_KEY" \
    --arg outRoot "$OUTPUT_ROOT" --arg runId "$run_id" --arg runUri "$run_uri" \
    --arg capacity "$CAPACITY" --argjson heap "$SC_EMR_HADOOP_CLIENT_HEAP_MB" --argjson capk "$HADOOP_MAX_CANDIDATES" \
    --arg heapEvidence "declared: SC_EMR_HADOOP_CLIENT_HEAP_MB as given by the caller (terraform output emr_bounds.hadoop_client_heap_mb), not read from the deployed state machine; authoritative: the -XX:MaxHeapSize=<bytes> line at the top of the Hadoop step's stdout (outputs.stepLogs)" \
    --argjson dblp "$( ((RUN_HADOOP == 1)) && dblp_json || echo null)" \
    --argjson sparkInputs "$( ((RUN_SPARK == 1)) && spark_inputs_json || echo null)" \
    --argjson sparkRuntime "$( ((RUN_SPARK == 1)) && spark_runtime_json || echo null)" \
    --argjson checksums "$CHECKSUMS_JSON" \
    --argjson export "$( ((RUN_HADOOP == 1)) && export_json "$run_id" || echo null)" \
    '($out[0].output // "{}" | (try fromjson catch {}) | .clusterId // null) as $cluster |
     {engine:"workflow", environment:$env, datasetSnapshot:$snap, attempt:$attempt, executionArn:$exec,
      approvalRecord:$record, approvedEstimatedCostUsd:$cost, execution:$out[0],
      gitSha:$git, region:$region, stateMachineArn:$sm,
      configuration:{instanceType:$type, maxNodes:$nodes, maxMinutes:$minutes, executionTimeoutSeconds:$maxSeconds,
        runHadoop:$hadoop, runSpark:$spark, hadoopJarKey:(if $hadoop then $jar else null end),
        sparkJarKey:(if $spark then $sparkJar else null end), executionInput:"execution-input.json",
        capacityMode:$capacity, hadoopClientHeapMbDeclared:(if $hadoop then $heap else null end),
        hadoopClientHeapEvidence:(if $hadoop then $heapEvidence else null end),
        hadoopMaxCandidatesPerMember:(if $hadoop then $capk else null end)},
      inputs:{dblp:$dblp, spark:$sparkInputs, sparkRuntime:$sparkRuntime, checksumsSha256:$checksums,
        checksumsNote:"S3 key -> ChecksumSHA256 (base64 of the whole-object sha256) of every staged input, read with head-object --checksum-mode ENABLED before start-execution (P15-WO-16a)"},
      runIds:{executionArn:$exec, hadoopRunId:(if $runId == "" then null else $runId end), emrClusterId:$cluster},
      outputs:{outputRoot:$outRoot, hadoopRunUri:(if $runUri == "" then null else $runUri end),
        hadoopManifest:(if $runUri == "" then null else "_run-manifest.json" end),
        jsonlExport:$export,
        stepLogs:(if $cluster == null then null else "<logs bucket>/logs/emr/\($cluster)/steps/<stepId>/stdout.gz" end)}}' >"${REPORT_DIR}/run-summary.json"
  rm -f "$input_file"
  echo "OK: execution ${exec_arn} SUCCEEDED; report ${REPORT_DIR}; the state machine terminated its cluster"
  exit 0
}

contains "$ENGINE" "${ALLOWED_ENGINES[@]}" || die "unknown engine '$ENGINE' (allowed: ${ALLOWED_ENGINES[*]})"
check_attempt_unused # both engines, dry run too; local files only, no AWS call
if [[ "$ENGINE" == "workflow" ]]; then
  workflow_main
fi
if ((RUN_HADOOP == 0 || RUN_SPARK == 1)) || [[ -n "$SPARK_JAR_KEY" ]] || ((${#SPARK_ARGS[@]} > 0)); then
  die "--no-hadoop, --run-spark, --spark-jar-key and --spark-arg need --engine workflow"
fi
# The direct engine creates instance groups without scaling: fixed capacity only.
[[ "$CAPACITY" == "fixed" ]] || die "--capacity ${CAPACITY} needs --engine workflow (the direct engine has fixed capacity only)"
# P15-WO-39: the candidate cap is plumbed through the state machine only (Experiment B runs there).
((HADOOP_MAX_CANDIDATES == 0)) ||
  die "--hadoop-max-candidates-per-member ${HADOOP_MAX_CANDIDATES} needs --engine workflow (the state machine appends ${HADOOP_CAP_FLAG}; the direct engine's step argv is unchanged)"

# ---------------------------------------------------------------- dry-run
print_plan() {
  local mode="$1"
  echo "== run-bounded-pipeline: ${mode} =="
  echo "environment      : ${ENVIRONMENT}"
  echo "dataset snapshot : ${SNAPSHOT}"
  echo "attempt          : ${ATTEMPT}"
  echo "bounds           : instances<=${MAX_INSTANCES} (hard cap ${HARD_MAX_INSTANCES}), minutes<=${MAX_MINUTES} (hard cap ${DIRECT_HARD_MAX_MINUTES}), type=${INSTANCE_TYPE}"
  echo "server-side bound: step timeout ${STEP_TIMEOUT_MINUTES} min (${STEP_TIMEOUT_SECONDS}s, kill after +${KILL_AFTER_SECONDS}s; ActionOnFailure=TERMINATE_CLUSTER)"
  echo "server-side bound: --auto-termination-policy ${AUTO_TERMINATION_POLICY} (idle seconds) and --auto-terminate"
  echo "server-side bound: worst case after a lost client = provisioning + ${STEP_TIMEOUT_SECONDS}s + ${KILL_AFTER_SECONDS}s + termination (provisioning not bounded by this script)"
  echo "client-side bound: wall clock ${MAX_MINUTES} min from create-cluster (polling loop and EXIT/INT/TERM trap)"
  if ((MAX_MINUTES - STEP_TIMEOUT_MINUTES < PROVISIONING_ALLOWANCE_MINUTES)); then
    echo "NOTE             : less than ${PROVISIONING_ALLOWANCE_MINUTES} min between step timeout and wall-clock bound; provisioning may use it up, so the client-side bound may fire first"
  fi
  echo "emr release      : ${RELEASE} (minimum ${MIN_RELEASE} for the server-side idle bound)"
  echo "region           : ${REGION:-<unset: SC_AWS_REGION>}"
  echo "jar              : ${JAR_URI}"
  echo "main class       : ${MAIN_CLASS}"
  echo "output root      : ${OUTPUT_ROOT} (driver appends /${SNAPSHOT}/<runId>/)"
  echo "dblp input       : ${INPUT_BASE}/dblp/${DBLP_FILE} (expected sha256 ${DBLP_SHA256:-<not given>})"
  echo "jsonl export     : ${EXPORT_ROOT}/${SNAPSHOT}/<runId>/phase4-jsonl/ (keyed by snapshot and runId)"
  echo "client heap      : ${HADOOP_CLIENT_ENV}"
  echo "report dir       : ${REPORT_DIR}"
  echo "approval record  : ${APPROVAL_RECORD:-<none>}"
  echo "env var names    : required ${REQUIRED_VARS[*]} SC_AWS_REGION (or AWS_REGION)"
  if ((${#missing[@]} > 0)); then
    echo "unset now        : ${missing[*]}"
  else
    echo "unset now        : none"
  fi
  echo "driver arguments : ${DRIVER_ARGS[*]}"
  echo "step (command-runner.jar) args: ${STEP_ARGS[*]}"
  echo
  echo "Planned actions (in order):"
  echo "  1. check approval record covers env/instances/minutes/type (local file read only)"
  echo "  2. read-only S3 checks: head-object for jar, bootstrap script, DTD and each input file; list orcid inputs"
  echo "  3. refuse if ${OUTPUT_ROOT}/ already has any object (no delete, no overwrite)"
  echo "  4. aws emr create-cluster: 1 master + $((MAX_INSTANCES - 1)) core of ${INSTANCE_TYPE}, --auto-terminate,"
  echo "     --auto-termination-policy ${AUTO_TERMINATION_POLICY},"
  echo "     tags BoundMaxMinutes=${MAX_MINUTES} BoundStepTimeoutMinutes=${STEP_TIMEOUT_MINUTES} BoundDeadlineUtc=<create time + ${MAX_MINUTES} min>,"
  echo "     bootstrap action fetch-dtd.sh (${DTD_URI} -> ${DTD_LOCAL} on every node),"
  echo "     ONE command-runner.jar step (ActionOnFailure=TERMINATE_CLUSTER): timeout --kill-after=${KILL_AFTER_SECONDS} ${STEP_TIMEOUT_SECONDS}"
  echo "     around [copy ${JAR_URI} -> ${NODE_JAR}; hadoop jar ${NODE_JAR} ${MAIN_CLASS} <driver arguments>]"
  echo "  5. read-only: get-auto-termination-policy must return IdleTimeout=${IDLE_TIMEOUT_SECONDS}, Cluster.AutoTerminate must be"
  echo "     true, and the step Args must start with timeout --kill-after=${KILL_AFTER_SECONDS} ${STEP_TIMEOUT_SECONDS}; otherwise terminate the created cluster and stop"
  echo "  6. poll every ${POLL_SECONDS}s; at ${MAX_MINUTES} min or on interrupt: aws emr terminate-clusters (the created cluster only)"
  echo "  7. read-only: find the single run directory under ${SNAPSHOT_PREFIX_URI}; require _SUCCESS and _run-manifest.json"
  echo "  8. require executor == hadoop-job-runner and datasetSnapshot == ${SNAPSHOT}"
  echo "  9. copy manifest, counters and a run summary to ${REPORT_DIR}/"
  echo " 10. verify the cluster is TERMINATED; print cleanup status"
  echo "Not done by this script: building the jar (sbt hadoop/assembly), uploading jar/samples/DTD/bootstrap script,"
  echo "creating roles/bucket/log bucket (Terraform), any S3 deletion."
}

if ((EXECUTE == 0)); then
  if [[ -n "$APPROVAL_RECORD" ]]; then
    check_approval_record
    echo "approval record OK (local check): estimated-cost-usd=${APPROVED_COST} max-cost-usd=${APPROVED_MAX_COST}"
  fi
  print_plan "DRY RUN (no AWS call made; pass --execute with --approval-record to run)"
  exit 0
fi

# ---------------------------------------------------------------- execute
if ((${#missing[@]} > 0)); then
  die "unset environment variables: ${missing[*]}"
fi
check_approval_record
require_aws_cli
command -v jq >/dev/null 2>&1 || die "jq not found"
print_plan "EXECUTE (cost bound approved: estimated-cost-usd=${APPROVED_COST} <= max-cost-usd=${APPROVED_MAX_COST})"

mkdir -p "$REPORT_DIR"
WORK_DIR="$(mktemp -d)"
CLUSTER_ID=""
CLUSTER_DONE=0

cleanup() {
  local rc=$?
  if [[ -n "$CLUSTER_ID" && "$CLUSTER_DONE" -eq 0 ]]; then
    echo "cleanup: terminating cluster ${CLUSTER_ID} created by this script" >&2
    aws emr terminate-clusters --region "$REGION" --cluster-ids "$CLUSTER_ID" >/dev/null 2>&1 ||
      echo "WARNING: could not terminate ${CLUSTER_ID}; terminate it manually" >&2
  fi
  rm -rf "$WORK_DIR"
  exit "$rc"
}
trap cleanup EXIT
trap 'exit 130' INT TERM

s3_exists() { # read-only
  local uri="$1" rest bucket key
  rest="${uri#s3://}"
  bucket="${rest%%/*}"
  key="${rest#*/}"
  aws s3api head-object --region "$REGION" --bucket "$bucket" --key "$key" >/dev/null 2>&1
}

echo "-- read-only input checks"
for uri in "$JAR_URI" "$BOOTSTRAP_URI" "$DTD_URI" \
  "${INPUT_BASE}/openalex/${OPENALEX_WORKS_FILE}" \
  "${INPUT_BASE}/openalex/${OPENALEX_AUTHORS_FILE}" \
  "${INPUT_BASE}/crossref/${CROSSREF_FILE}"; do
  s3_exists "$uri" || die "missing input in S3: $uri"
done
check_dblp_object
# Fail closed: a failed AWS call (AccessDenied, throttling, network) aborts; it is never read as "empty".
# The backticks below are JMESPath literals, not shell command substitution.
# shellcheck disable=SC2016
orcid_count="$(aws s3api list-objects-v2 --region "$REGION" --bucket "$BUCKET" \
  --prefix "${PREFIX}/${ENVIRONMENT}/inputs/orcid/${ORCID_PREFIX_FILTER}" \
  --query 'length(Contents || `[]`)' --output text 2>"${WORK_DIR}/orcid-list.err")" ||
  die "could not list ORCID inputs (AWS call failed; aborting before create-cluster): $(head -c 300 "${WORK_DIR}/orcid-list.err")"
[[ "$orcid_count" =~ ^[1-9][0-9]*$ ]] || die "no ORCID synthetic inputs under ${INPUT_BASE}/orcid/"

# Successful listing with count 0 means empty. A failed listing aborts before create-cluster.
# shellcheck disable=SC2016
existing="$(aws s3api list-objects-v2 --region "$REGION" --bucket "$BUCKET" \
  --prefix "${PREFIX}/${ENVIRONMENT}/out/attempt-${ATTEMPT}/" --max-keys 1 \
  --query 'length(Contents || `[]`)' --output text 2>"${WORK_DIR}/existing-list.err")" ||
  die "could not list output prefix ${OUTPUT_ROOT}/ (AWS call failed; aborting before create-cluster): $(head -c 300 "${WORK_DIR}/existing-list.err")"
[[ "$existing" =~ ^[0-9]+$ ]] || die "unexpected listing result '${existing}' for ${OUTPUT_ROOT}/; aborting before create-cluster"
if ((existing > 0)); then
  die "output prefix ${OUTPUT_ROOT}/ is not empty; use a new --attempt (nothing is deleted or overwritten; a failed attempt's partial phase4-jsonl export stays too)"
fi

jar_info="$(aws s3api head-object --region "$REGION" --bucket "$BUCKET" --key "${PREFIX}/${ENVIRONMENT}/inputs/${JAR_KEY}" \
  --query '{size:ContentLength,etag:ETag,modified:LastModified}' --output json)"

# Step definition as JSON (avoids comma escaping in shorthand). command-runner.jar runs STEP_ARGS on
# the master; `timeout` there is the server-side step bound. The argv goes to jq NUL-separated on
# stdin, not through `jq --args`: jq parses later words that start with "--" (for example
# --kill-after=60 or --output-root) as its own options and fails.
printf '%s\0' "${STEP_ARGS[@]}" | jq -Rs --arg name "$STEP_NAME" \
  'split("\u0000") | .[:-1] | [{Type:"CUSTOM_JAR",Name:$name,ActionOnFailure:"TERMINATE_CLUSTER",Jar:"command-runner.jar",Args:.}]' \
  >"${WORK_DIR}/steps.json"

utc_after_minutes() { # prints now + $1 minutes as ISO-8601 UTC (GNU date, then BSD date)
  local epoch=$(($(date -u +%s) + $1 * 60))
  date -u -d "@${epoch}" +%Y-%m-%dT%H:%M:%SZ 2>/dev/null || date -u -r "$epoch" +%Y-%m-%dT%H:%M:%SZ
}

# Read the server-side bounds back from EMR (read-only calls) and fail closed. Any failed call or
# mismatch dies; the EXIT trap then terminates the cluster this script created (CLUSTER_DONE=0).
verify_server_side_bounds() {
  local idle auto args_head want
  idle="$(aws emr get-auto-termination-policy --region "$REGION" --cluster-id "$CLUSTER_ID" \
    --query 'AutoTerminationPolicy.IdleTimeout' --output text)" ||
    die "could not read the auto-termination policy of ${CLUSTER_ID}; terminating (server-side bound unverified)"
  [[ "$idle" == "$IDLE_TIMEOUT_SECONDS" ]] ||
    die "auto-termination policy of ${CLUSTER_ID} is IdleTimeout='${idle}', expected ${IDLE_TIMEOUT_SECONDS}; terminating"
  auto="$(aws emr describe-cluster --region "$REGION" --cluster-id "$CLUSTER_ID" \
    --query 'Cluster.AutoTerminate' --output text)" ||
    die "could not read Cluster.AutoTerminate of ${CLUSTER_ID}; terminating (server-side bound unverified)"
  [[ "$auto" == "True" || "$auto" == "true" ]] ||
    die "Cluster.AutoTerminate of ${CLUSTER_ID} is '${auto}', expected true; terminating"
  args_head="$(aws emr list-steps --region "$REGION" --cluster-id "$CLUSTER_ID" \
    --query 'Steps[].[Config.Jar, Config.Args[0], Config.Args[1], Config.Args[2]]' --output text)" ||
    die "could not read the step configuration of ${CLUSTER_ID}; terminating (server-side bound unverified)"
  want="$(printf '%s\t%s\t%s\t%s' command-runner.jar timeout "--kill-after=${KILL_AFTER_SECONDS}" "$STEP_TIMEOUT_SECONDS")"
  [[ "$args_head" == "$want" ]] ||
    die "step of ${CLUSTER_ID} does not carry the server-side timeout (got '${args_head}'); terminating"
  echo "server-side bounds verified: IdleTimeout=${idle}s, AutoTerminate=${auto}, step timeout ${STEP_TIMEOUT_SECONDS}s (+${KILL_AFTER_SECONDS}s kill)"
}

if ((MAX_INSTANCES > 1)); then
  IG="InstanceGroupType=MASTER,InstanceCount=1,InstanceType=${INSTANCE_TYPE} InstanceGroupType=CORE,InstanceCount=$((MAX_INSTANCES - 1)),InstanceType=${INSTANCE_TYPE}"
else
  IG="InstanceGroupType=MASTER,InstanceCount=1,InstanceType=${INSTANCE_TYPE}"
fi

sec_args=()
if [[ -n "${SC_EMR_SECURITY_CONFIG:-}" ]]; then
  sec_args=(--security-configuration "$SC_EMR_SECURITY_CONFIG")
fi

DEADLINE_UTC="$(utc_after_minutes "$MAX_MINUTES")"
[[ "$DEADLINE_UTC" =~ ^[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}Z$ ]] ||
  die "could not compute the bound deadline tag; aborting before create-cluster"

write_attempt_claim
echo "-- creating cluster (auto-terminates when the step ends; ${AUTO_TERMINATION_POLICY}; step timeout ${STEP_TIMEOUT_SECONDS}s)"
# If the installed CLI does not know --auto-termination-policy it rejects the call before any
# cluster exists, and set -e stops here (fail closed).
# IG is intentionally word-split into one argument per instance group.
# shellcheck disable=SC2086
CLUSTER_ID="$(aws emr create-cluster --region "$REGION" \
  --name "scholarchain-bounded-${ENVIRONMENT}-${SNAPSHOT}-a${ATTEMPT}" \
  --release-label "$RELEASE" \
  --applications Name=Hadoop \
  --instance-groups $IG \
  --service-role "$SC_EMR_SERVICE_ROLE" \
  --ec2-attributes "InstanceProfile=${SC_EMR_INSTANCE_PROFILE},SubnetId=${SC_EMR_SUBNET_ID}" \
  --log-uri "$SC_EMR_LOG_URI" \
  --bootstrap-actions "Path=${BOOTSTRAP_URI},Name=fetch-dtd,Args=[${DTD_URI},${DTD_LOCAL}]" \
  --steps "file://${WORK_DIR}/steps.json" \
  --auto-terminate \
  --auto-termination-policy "$AUTO_TERMINATION_POLICY" \
  --no-termination-protected \
  --tags "Project=ScholarChain" "Environment=${ENVIRONMENT}" "Purpose=bounded-smoke-run" "Snapshot=${SNAPSHOT}" \
  "BoundMaxMinutes=${MAX_MINUTES}" "BoundStepTimeoutMinutes=${STEP_TIMEOUT_MINUTES}" "BoundDeadlineUtc=${DEADLINE_UTC}" \
  ${sec_args[@]+"${sec_args[@]}"} \
  --query 'ClusterId' --output text)"
[[ "$CLUSTER_ID" =~ ^j-[A-Z0-9]+$ ]] || die "unexpected cluster id from create-cluster"
echo "cluster: ${CLUSTER_ID}"
verify_server_side_bounds

echo "-- polling (bound ${MAX_MINUTES} min)"
START=$SECONDS
STATE=""
while true; do
  STATE="$(aws emr describe-cluster --region "$REGION" --cluster-id "$CLUSTER_ID" --query 'Cluster.Status.State' --output text)"
  echo "  $(date -u +%H:%M:%S)Z state=${STATE} elapsed=$((SECONDS - START))s"
  case "$STATE" in
    TERMINATED | TERMINATED_WITH_ERRORS)
      CLUSTER_DONE=1
      break
      ;;
  esac
  if ((SECONDS - START > MAX_MINUTES * 60)); then
    echo "runtime bound of ${MAX_MINUTES} min exceeded; terminating ${CLUSTER_ID}" >&2
    aws emr terminate-clusters --region "$REGION" --cluster-ids "$CLUSTER_ID" >/dev/null
    BOUND_EXCEEDED=1
    break
  fi
  sleep "$POLL_SECONDS"
done
BOUND_EXCEEDED="${BOUND_EXCEEDED:-0}"

if ((BOUND_EXCEEDED == 1)); then
  # wait (bounded) for termination so cleanup status is truthful
  if aws emr wait cluster-terminated --region "$REGION" --cluster-id "$CLUSTER_ID"; then
    CLUSTER_DONE=1
    die "runtime bound exceeded; cluster termination confirmed; no output is trusted"
  else
    # Leave CLUSTER_DONE unset so the EXIT trap retries termination. A failed waiter does not
    # establish the cluster's state (it may still be running or the status call may have failed).
    die "runtime bound exceeded; termination of ${CLUSTER_ID} is unconfirmed; cleanup will retry; verify termination manually; no output is trusted"
  fi
fi

STEP_STATE="$(aws emr list-steps --region "$REGION" --cluster-id "$CLUSTER_ID" --query 'Steps[0].Status.State' --output text)"
echo "step state: ${STEP_STATE}; cluster state: ${STATE}"
[[ "$STEP_STATE" == "COMPLETED" ]] ||
  die "step did not complete (state ${STEP_STATE}; exit 124 or 137 in the step log means the ${STEP_TIMEOUT_SECONDS}s server-side timeout fired); see EMR logs at ${SC_EMR_LOG_URI}; rerun only with a NEW --attempt (partial output and phase4-jsonl objects stay)"

echo "-- verifying outputs"
run_prefixes="$(aws s3api list-objects-v2 --region "$REGION" --bucket "$BUCKET" \
  --prefix "${PREFIX}/${ENVIRONMENT}/out/attempt-${ATTEMPT}/${SNAPSHOT}/" --delimiter / \
  --query 'CommonPrefixes[].Prefix' --output text)"
read -r -a runs <<<"$run_prefixes"
((${#runs[@]} == 1)) || die "expected exactly one run directory under ${SNAPSHOT_PREFIX_URI}, found ${#runs[@]}"
RUN_KEY_PREFIX="${runs[0]}"
RUN_ID="$(basename "$RUN_KEY_PREFIX")"
RUN_URI="s3://${BUCKET}/${RUN_KEY_PREFIX}"
s3_exists "${RUN_URI}_SUCCESS" || die "_SUCCESS missing under ${RUN_URI}"
s3_exists "${RUN_URI}_run-manifest.json" || die "_run-manifest.json missing under ${RUN_URI}"

aws s3 cp --region "$REGION" "${RUN_URI}_run-manifest.json" "${REPORT_DIR}/_run-manifest.json" --only-show-errors
EXECUTOR="$(jq -r '.executor // ""' "${REPORT_DIR}/_run-manifest.json")"
MSNAP="$(jq -r '.datasetSnapshot // ""' "${REPORT_DIR}/_run-manifest.json")"
[[ "$EXECUTOR" == "hadoop-job-runner" ]] || die "manifest executor is '${EXECUTOR}', expected hadoop-job-runner"
[[ "$MSNAP" == "$SNAPSHOT" ]] || die "manifest datasetSnapshot '${MSNAP}' != '${SNAPSHOT}'"
jq '{runId, executor, datasetSnapshot, codeVersion, skippedJobs, jobs: [.jobGraph[]? | {job, counters}], observed}' \
  "${REPORT_DIR}/_run-manifest.json" >"${REPORT_DIR}/counters.json"

jq -n --arg env "$ENVIRONMENT" --arg snap "$SNAPSHOT" --arg run "$RUN_ID" --arg cluster "$CLUSTER_ID" \
  --arg out "$RUN_URI" --arg region "$REGION" --arg type "$INSTANCE_TYPE" --arg release "$RELEASE" \
  --arg record "$APPROVAL_RECORD" --arg cost "$APPROVED_COST" --arg final "$STATE" \
  --argjson inst "$MAX_INSTANCES" --argjson minutes "$MAX_MINUTES" --argjson jar "$jar_info" \
  --argjson elapsed "$((SECONDS - START))" \
  --argjson stepTimeout "$STEP_TIMEOUT_SECONDS" --argjson killAfter "$KILL_AFTER_SECONDS" \
  --argjson idle "$IDLE_TIMEOUT_SECONDS" --arg deadline "$DEADLINE_UTC" \
  --arg git "$(git -C "$REPO_ROOT" rev-parse HEAD 2>/dev/null || echo unknown)" \
  --argjson heap "$HADOOP_CLIENT_HEAP_MB" --argjson dblp "$(dblp_json)" --argjson export "$(export_json "$RUN_ID")" \
  --arg logUri "$SC_EMR_LOG_URI" --argjson attempt "$ATTEMPT" \
  '{engine:"direct", gitSha:$git, environment:$env, datasetSnapshot:$snap, attempt:$attempt, runId:$run, clusterId:$cluster, outputUri:$out, region:$region,
    capacityMode:"fixed", hadoopClientHeapMbDeclared:$heap,
    hadoopClientHeapEvidence:"declared: the -Xmx this script put in the step argv (HADOOP_CLIENT_ENV); authoritative: the -XX:MaxHeapSize=<bytes> line at the top of the Hadoop step stdout (stepLogs)",
    inputs:{dblp:$dblp}, jsonlExport:$export,
    stepLogs:"\($logUri | sub("/$"; ""))/\($cluster)/steps/<stepId>/stdout.gz",
    instanceType:$type, maxInstances:$inst, maxMinutes:$minutes, emrRelease:$release, jarObject:$jar,
    serverSideBounds:{stepTimeoutSeconds:$stepTimeout, killAfterSeconds:$killAfter,
      autoTerminationIdleTimeoutSeconds:$idle, autoTerminate:true, boundDeadlineUtc:$deadline},
    approvalRecord:$record, approvedEstimatedCostUsd:$cost, finalClusterState:$final,
    elapsedSeconds:$elapsed, executorChecked:"hadoop-job-runner"}' >"${REPORT_DIR}/run-summary.json"

FINAL="$(aws emr describe-cluster --region "$REGION" --cluster-id "$CLUSTER_ID" --query 'Cluster.Status.State' --output text)"
[[ "$FINAL" == "TERMINATED" || "$FINAL" == "TERMINATED_WITH_ERRORS" ]] || die "cluster ${CLUSTER_ID} state is ${FINAL}, expected terminated"
echo "OK: run ${RUN_ID}; output ${RUN_URI}; report ${REPORT_DIR}; cluster ${CLUSTER_ID} ${FINAL}"
