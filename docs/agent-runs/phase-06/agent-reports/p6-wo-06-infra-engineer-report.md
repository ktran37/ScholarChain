# P6-WO-06 infra-engineer final report

Saved by the orchestrator, verbatim, from the agent's hand-back on 2026-11-11. No EMR run was made; no approval record exists.

---

**Summary:** P6-WO-06 is done for authoring and offline checks. I added a sibling script, `scripts/run-bounded-spark.sh`, plus an offline test. Dry-run is the default and makes no AWS call. Execute is refused unless the exact human approval record exists, is committed and unchanged, and covers the bounds on the command line. No cloud call, sbt, Terraform or apply was run.

**What needs a decision first:** EMR 7.12.0 ships Spark 3.5.6 built on Scala 2.12.18 (AWS docs, emr-7120-release.html). The Spark module compiles against Scala 2.13 Spark artifacts (`for3Use2_13`). So the cluster jar will probably fail at runtime on EMR. spark-engineer / build-engineer and the human must decide this before any EMR run (see BLOCKED-ON OWNER).

STATUS: DONE
OWNER: infra-engineer
WORK ORDER: P6-WO-06. Add a Spark step for a bounded EMR run. It must: be dry-run by default; require the exact approval record `docs/agent-runs/phase-06/human-gate-emr-spark-run.md`; take explicit instance, runtime and cost bounds; never delete or overwrite; take the main class, jar, inputs, configs and output root as arguments; copy the run manifest back; and follow the conventions of `run-bounded-pipeline.sh`. Authoring and offline checks only.

FILES CREATED:
- /Users/ktran/Documents/GitHub/ScholarChain1/scripts/run-bounded-spark.sh (908 lines, sha256 0958fdd58318685c51d4872b94325d6a5b2d4229f5a16e218cea3c93b94c587d)
- /Users/ktran/Documents/GitHub/ScholarChain1/scripts/emr/test-run-bounded-spark.sh (319 lines, sha256 803122b0544a7dcdbc070c2c9d2b5231ac27243da636ad888e206a08af1d31c1)

FILES MODIFIED:
- /Users/ktran/Documents/GitHub/ScholarChain1/scripts/emr/README.md (added a short "Spark step (Phase 6)" section)
- `scripts/run-bounded-pipeline.sh` is unchanged.

Why a sibling script and not an extension:
1. `scripts/emr/test-timeout-cleanup.sh` pulls code blocks out of `run-bounded-pipeline.sh` by pattern. Editing that accepted Phase 4 script would put its regression test at risk.
2. The Spark run needs a different exact approval path, different record keys (account, region), different inputs and a step timeout. One script with two modes would make both harder to review.
3. The guard allowlist treats both scripts the same (see RISKS 3), so neither choice changes who may run them.

Design (details are in the script's `--help` header):
- **Cluster:** one new cluster (Hadoop and Spark) with `--auto-terminate` and `--no-termination-protected`. Every step has `ActionOnFailure=TERMINATE_CLUSTER`. The trap terminates only the cluster the script created. The script never adds steps to an existing cluster, because it could neither bound nor terminate one. The printed step JSON is also valid input for `aws emr add-steps`.
- **Server-side step timeout:** command-runner.jar runs `timeout --kill-after=120 <secs> spark-submit --master yarn --deploy-mode client ...`. Client mode keeps the driver inside the spark-submit process, so `timeout` stops the application. `spark.yarn.maxAppAttempts=1` prevents a retry from writing a second time. Dynamic allocation is off, and `--num-executors` is the core-node count.
- **Client-side wall-clock bound:** `--max-minutes`, enforced by polling, as in the Hadoop script.
- **Required arguments, no defaults:** `--env`, `--account`, `--region`, `--max-instances` (1..3), `--instance-type` (allowlist), `--max-minutes` (2..60), `--step-timeout-minutes` (1..max-1), `--max-cost-usd` (above 0, at most 25), `--main-class` (taken as given, never guessed), `--jar`, `--hadoop-run-dir`, `--resolution-run-dir`, `--config` (config-v1), `--spark-config` (spark-analytics-config-v1), `--output-root`.
- **Optional arguments:** `--hadoop-format` (sequencefile|jsonl), `--attempt`, `--config-arg-form` (local|s3), repeatable `--app-arg`, `--manifest-name` (default `_run-manifest.json`), `--evidence-dir`.
- **Config delivery:** in `local` form (the default), a first step copies both config documents to `/home/hadoop/scholarchain-spark/config/` on the master, refusing existing files, and the application gets local paths. This matches how `LocalRun` reads them today (`java.nio`). In `s3` form the application gets the s3:// URIs.
- **How the approval record is read:**
  - The path must be literally `docs/agent-runs/phase-06/human-gate-emr-spark-run.md` (or its absolute form), and its canonical path must match.
  - The file must be regular, not a symlink, non-empty, tracked by git and identical to HEAD.
  - It must hold exactly one line for each key: `approval: bounded-emr-spark-run`, `account`, `region`, `environment`, `max-instances`, `instance-type`, `max-minutes`, `estimated-cost-usd`, `max-cost-usd`.
  - Command-line values must equal or stay within the record's values. The cost rule is: estimate ≤ `--max-cost-usd` ≤ record `max-cost-usd`.
  - At execute time, `sts get-caller-identity` must return the record's account.
  - The script has no price table. It compares the human's numbers and prints them.
- **No delete or overwrite:**
  - The code has no `rm`, `s3 rm`, sync, `--delete` or `--overwrite`; a static test checks this.
  - `set -o noclobber` is on.
  - `--output-root` must be empty (fail closed: a failed listing aborts) and must not overlap any input or the EMR log URI.
  - The evidence directory must be new and not under `docs/agent-runs/`.
  - `--app-arg` values containing overwrite, delete, purge, truncate or force are refused.
- **After a run (read-only checks, then copy-back):**
  - Every step must be COMPLETED, with exactly one run directory holding `_SUCCESS` and the manifest.
  - The manifest's `provenance.runId` (or `runId`/`sparkRunId`) must equal the directory name.
  - The script copies the manifest, `_counters.json` if present, and both input manifests to the evidence directory.
  - It writes `run-summary.json` with provenance: account, region, cluster, release, bounds, record path/sha256/commit, main class, input URIs with ETags, output URI, manifest sha256, script sha256/commit, and times.

COMMANDS RUN:
- `chmod +x` on both new scripts: exit 0
- `bash -n scripts/run-bounded-spark.sh`: exit 0; `bash -n scripts/emr/test-run-bounded-spark.sh`: exit 0
- `shellcheck` (0.11.0) on both new scripts: first run exit 1 (SC1003 info at the JSON backslash pattern); fixed; rerun exit 0
- `bash scripts/emr/test-run-bounded-spark.sh`: first run exit 1 (bash 3.2 `%q` escapes commas, so a string check failed); fixed the printer; rerun exit 0
- Mutation check in the scratchpad (copy with the non-empty-output refusal removed): the test fails with `FAIL: non-empty output root must be refused`
- `bash scripts/emr/test-timeout-cleanup.sh`: exit 0; `bash -n scripts/run-bounded-pipeline.sh`: exit 0; `shellcheck` on `run-bounded-pipeline.sh`, `fetch-dtd.sh`, `test-timeout-cleanup.sh`: exit 0
- Dry-run with placeholder arguments (below): script exit 0. The chained `ls build/bounded-spark-report` exited 1 ("No such file or directory"), which confirms the dry-run created nothing.
- Read-only lookups: `ls`, `wc`, `git status --short`, `shasum`; aws-docs MCP (EMR 7.12.0 application versions; command-runner page)
- Blocked (see RISKS 1): a read-only `grep` of `guard-dangerous.sh` and `run-pipeline.md`

TEST RESULTS:
- `bash scripts/emr/test-run-bounded-spark.sh` → `PASS: 58 checks; no AWS CLI call was made`, exit 0, run under macOS `/bin/bash` 3.2.57. It covers:
  - dry-run prints the exact plan, makes no AWS call and writes nothing; the step JSON is valid in both config forms;
  - each of the 15 required arguments is refused when missing;
  - 24 cases of out-of-range, unsafe, overlapping, overwrite/delete, repeated or unknown arguments are refused;
  - execute is refused with no record, unset env vars, another human-gate record, a non-normalized record path, or the exact path absent; the dry-run reports the absent record;
  - the static no-delete check passes;
  - with a sourced AWS double: non-empty output refused; failed listing fails closed; empty output passes; the wall-clock bound terminates once with a confirmed waiter, and an unconfirmed waiter makes the trap retry; a failed step is refused; a missing run directory (`None`) is refused; manifest and counters are copied; a run-id mismatch is refused; an existing local file is never replaced.
- `bash scripts/emr/test-timeout-cleanup.sh` → `PASS: failed waiter retries cleanup without claiming termination; successful waiter confirms termination`.
- `sbt check`: not run. The work order forbids sbt (spark-engineer is the only sbt user now), and no Scala or build file changed. Recorded under BLOCKED-ON EVIDENCE for the orchestrator's P6-WO-09 tree check.

Dry-run output (placeholder arguments, SC_EMR_* unset; exact stdout):
```
approval record docs/agent-runs/phase-06/human-gate-emr-spark-run.md does not exist: --execute would be refused
== run-bounded-spark: DRY RUN (no AWS call made; --execute needs --approval-record docs/agent-runs/phase-06/human-gate-emr-spark-run.md) ==
environment      : dev
account / region : 111122223333 / us-east-1
bounds           : instances<=2 (hard cap 3), type=m5.xlarge,
                   wall clock<=45 min (hard cap 60, client-side),
                   step timeout 30 min (1800s, server-side, kill after +120s)
cost ceiling     : 5 USD (hard cap 25); record estimate=n/a ceiling=n/a
emr release      : emr-7.12.0 (applications Hadoop, Spark)
main class       : org.example.PlaceholderMain
jar              : s3://example-bucket/jars/scholarchain-spark-assembly.jar
hadoop run dir   : s3://example-bucket/bounded-run/dev/out/attempt-1/snapshot-2026-11-05/run-b0a79192d40ed5333bdd078e11be8650 (format sequencefile)
resolution run   : s3://example-bucket/bounded-run/dev/resolve/run-0109b636da94fba846cb97d3dc893c64
config-v1        : s3://example-bucket/bounded-run/dev/inputs/config/application.conf
spark config     : s3://example-bucket/bounded-run/dev/inputs/config/spark-analytics.conf
config arg form  : local (application receives /home/hadoop/scholarchain-spark/config/application.conf and /home/hadoop/scholarchain-spark/config/spark-analytics.conf)
output root      : s3://example-bucket/bounded-run/dev/spark/attempt-1/ (must be empty; the application writes <output-root>/<sparkRunId>/)
run manifest     : _run-manifest.json (copied back to /Users/ktran/Documents/GitHub/ScholarChain1/build/bounded-spark-report/dev-20261111T043904Z/)
evidence dir     : /Users/ktran/Documents/GitHub/ScholarChain1/build/bounded-spark-report/dev-20261111T043904Z (must not exist)
approval record  : docs/agent-runs/phase-06/human-gate-emr-spark-run.md (required with --execute: docs/agent-runs/phase-06/human-gate-emr-spark-run.md)
env var names    : required SC_EMR_SERVICE_ROLE SC_EMR_INSTANCE_PROFILE SC_EMR_SUBNET_ID SC_EMR_LOG_URI; optional SC_EMR_RELEASE SC_EMR_SECURITY_CONFIG
unset now        : SC_EMR_SERVICE_ROLE SC_EMR_INSTANCE_PROFILE SC_EMR_SUBNET_ID SC_EMR_LOG_URI

Step JSON (exact content of /Users/ktran/Documents/GitHub/ScholarChain1/build/bounded-spark-report/dev-20261111T043904Z/steps.json):
[{"Type":"CUSTOM_JAR","Name":"scholarchain-spark-fetch-config","ActionOnFailure":"TERMINATE_CLUSTER","Jar":"command-runner.jar","Args":["timeout","300","bash","-c","set -euo pipefail; mkdir -p /home/hadoop/scholarchain-spark/config; test ! -e /home/hadoop/scholarchain-spark/config/application.conf; test ! -e /home/hadoop/scholarchain-spark/config/spark-analytics.conf; aws s3 cp s3://example-bucket/bounded-run/dev/inputs/config/application.conf /home/hadoop/scholarchain-spark/config/application.conf --only-show-errors; aws s3 cp s3://example-bucket/bounded-run/dev/inputs/config/spark-analytics.conf /home/hadoop/scholarchain-spark/config/spark-analytics.conf --only-show-errors; chmod 0444 /home/hadoop/scholarchain-spark/config/application.conf /home/hadoop/scholarchain-spark/config/spark-analytics.conf"]},{"Type":"CUSTOM_JAR","Name":"scholarchain-spark-analytics","ActionOnFailure":"TERMINATE_CLUSTER","Jar":"command-runner.jar","Args":["timeout","--kill-after=120","1800","spark-submit","--master","yarn","--deploy-mode","client","--name","scholarchain-spark-dev-a1","--class","org.example.PlaceholderMain","--num-executors","1","--conf","spark.dynamicAllocation.enabled=false","--conf","spark.yarn.maxAppAttempts=1","s3://example-bucket/jars/scholarchain-spark-assembly.jar","--hadoop-run-dir","s3://example-bucket/bounded-run/dev/out/attempt-1/snapshot-2026-11-05/run-b0a79192d40ed5333bdd078e11be8650","--hadoop-format","sequencefile","--resolution-run-dir","s3://example-bucket/bounded-run/dev/resolve/run-0109b636da94fba846cb97d3dc893c64","--config","/home/hadoop/scholarchain-spark/config/application.conf","--spark-config","/home/hadoop/scholarchain-spark/config/spark-analytics.conf","--output-root","s3://example-bucket/bounded-run/dev/spark/attempt-1","--attempt","1"]}]

Spark step command (command-runner.jar runs it on the master node):
timeout --kill-after=120 1800 spark-submit --master yarn --deploy-mode client --name scholarchain-spark-dev-a1 --class org.example.PlaceholderMain --num-executors 1 --conf spark.dynamicAllocation.enabled=false --conf spark.yarn.maxAppAttempts=1 s3://example-bucket/jars/scholarchain-spark-assembly.jar --hadoop-run-dir s3://example-bucket/bounded-run/dev/out/attempt-1/snapshot-2026-11-05/run-b0a79192d40ed5333bdd078e11be8650 --hadoop-format sequencefile --resolution-run-dir s3://example-bucket/bounded-run/dev/resolve/run-0109b636da94fba846cb97d3dc893c64 --config /home/hadoop/scholarchain-spark/config/application.conf --spark-config /home/hadoop/scholarchain-spark/config/spark-analytics.conf --output-root s3://example-bucket/bounded-run/dev/spark/attempt-1 --attempt 1

Config-fetch step command (runs first on the master node):
timeout 300 bash -c 'set -euo pipefail; mkdir -p /home/hadoop/scholarchain-spark/config; test ! -e /home/hadoop/scholarchain-spark/config/application.conf; test ! -e /home/hadoop/scholarchain-spark/config/spark-analytics.conf; aws s3 cp s3://example-bucket/bounded-run/dev/inputs/config/application.conf /home/hadoop/scholarchain-spark/config/application.conf --only-show-errors; aws s3 cp s3://example-bucket/bounded-run/dev/inputs/config/spark-analytics.conf /home/hadoop/scholarchain-spark/config/spark-analytics.conf --only-show-errors; chmod 0444 /home/hadoop/scholarchain-spark/config/application.conf /home/hadoop/scholarchain-spark/config/spark-analytics.conf'

Cluster command:
aws emr create-cluster --region us-east-1 --name scholarchain-spark-bounded-dev-a1 --release-label emr-7.12.0 --applications Name=Hadoop Name=Spark --instance-groups InstanceGroupType=MASTER,InstanceCount=1,InstanceType=m5.xlarge InstanceGroupType=CORE,InstanceCount=1,InstanceType=m5.xlarge --service-role '<SC_EMR_SERVICE_ROLE>' --ec2-attributes 'InstanceProfile=<SC_EMR_INSTANCE_PROFILE>,SubnetId=<SC_EMR_SUBNET_ID>' --log-uri '<SC_EMR_LOG_URI>' --steps file:///Users/ktran/Documents/GitHub/ScholarChain1/build/bounded-spark-report/dev-20261111T043904Z/steps.json --auto-terminate --no-termination-protected --tags Project=ScholarChain Environment=dev Purpose=bounded-spark-run Attempt=1 WorkOrder=P6-WO-06 --query ClusterId --output text

The step JSON above is also valid input for 'aws emr add-steps --steps file://...'. This script does
not add steps to an existing cluster: it could neither bound that cluster's size nor terminate it.

Planned actions with --execute (in order):
  1. local: approval record docs/agent-runs/phase-06/human-gate-emr-spark-run.md exists, is committed and unchanged, and covers
     account, region, environment, instances, type, minutes and cost
  2. read-only: aws sts get-caller-identity; the account must be 111122223333
  3. read-only: head-object for the jar, both configs, s3://example-bucket/bounded-run/dev/out/attempt-1/snapshot-2026-11-05/run-b0a79192d40ed5333bdd078e11be8650/_SUCCESS,
     s3://example-bucket/bounded-run/dev/out/attempt-1/snapshot-2026-11-05/run-b0a79192d40ed5333bdd078e11be8650/_run-manifest.json and s3://example-bucket/bounded-run/dev/resolve/run-0109b636da94fba846cb97d3dc893c64/manifest.json; copy both manifests to the evidence dir
  4. read-only: refuse if s3://example-bucket/bounded-run/dev/spark/attempt-1/ holds any object (no delete, no overwrite)
  5. write /Users/ktran/Documents/GitHub/ScholarChain1/build/bounded-spark-report/dev-20261111T043904Z/steps.json and plan.txt; aws emr create-cluster as above (2 step(s), each TERMINATE_CLUSTER on failure)
  6. poll every 30s; at 45 min or on interrupt: aws emr terminate-clusters (the created cluster only)
  7. read-only: every step COMPLETED; exactly one run directory under s3://example-bucket/bounded-run/dev/spark/attempt-1/ with _SUCCESS and _run-manifest.json
  8. copy _run-manifest.json (and _counters.json if present) to /Users/ktran/Documents/GitHub/ScholarChain1/build/bounded-spark-report/dev-20261111T043904Z/; require its run id to equal the directory name
  9. write run-summary.json (provenance); verify the cluster is TERMINATED
Not done by this script: building or uploading the jar, uploading inputs or configs, creating roles,
buckets or subnets (Terraform), any deletion, any reuse of a non-empty output root.
```

VALIDATION RESULTS:
- `bash -n`: pass on both new scripts and on `run-bounded-pipeline.sh`.
- shellcheck 0.11.0: pass (0 findings) on both new scripts and on the three existing scripts in `scripts/`.
- Terraform `fmt` / `validate` / `plan`: not applicable. No Terraform change was needed and `infra/terraform/` does not exist yet, so there is no plan, no cost estimate and no destroyed or replaced resources.
- Security scan: the work order names none. shellcheck plus the static no-delete/no-overwrite test are the checks run.
- Invariant: the dry-run made 0 AWS calls (proved by the logging fake `aws` on PATH) and created no evidence directory.

ASSUMPTIONS:
1. The application arguments follow `LocalRun`'s flags (`--hadoop-run-dir --hadoop-format --resolution-run-dir --config --spark-config --output-root --attempt`), because that is the only entry point that exists. If the P6-WO-04 cluster entry point differs, edit only the `APP_FLAG_*` constants. `--master` is not passed as an app argument.
2. The run manifest is `_run-manifest.json` (the Hadoop convention) and carries `provenance.runId` equal to the run directory name. `--manifest-name` overrides the name. The run directory name is the Spark run ID, as `LocalRun` writes today.
3. The Spark application reads config documents from local paths on the driver, which is why `local` config form is the default. `s3` form exists in case the cluster entry point reads S3 URIs.
4. The approval record format above is mine. The human has not written the record. If the human uses other keys, the script refuses, failing closed. The human either adds the keys or asks for a script change.
5. The record must be committed and identical to HEAD, like the Hadoop script's tracked-record convention. The human must commit it before `--execute`.
6. The default EMR release `emr-7.12.0` and the instance allowlist are carried over from the Hadoop script. Hard caps are 3 instances, 60 minutes and 25 USD; the 25 USD cost cap is new and my choice.
7. The spark-analytics config's checkpoint directory (inside the config document, which the script cannot see) points at a fresh path on the cluster, such as HDFS or a new S3 prefix.

RISKS:
1. Hook block, verbatim. The read-only command `grep -n "run-bounded\|scripts/" .claude/hooks/guard-dangerous.sh | head -30; grep -n ... .claude/commands/run-pipeline.md 2>/dev/null | head` was blocked:
   `PreToolUse:Bash hook error: [command hook]: BLOCKED by .claude/hooks/guard-dangerous.sh / What: shell command that may modify a constitutional file (CLAUDE.md, docs/agents.md, .claude/**, .mcp.json) / Why: Only factory-engineer may change constitutional files, and every change needs human ratification and a fresh session. / Instead: Return BLOCKED-ON OWNER: factory-engineer with the exact change you need.`
   It looks like a false positive: the `2>/dev/null` redirect matched the family-3 pattern. I did not retry it through Bash. I read the two files with the Read tool (reading, not changing) and edited nothing under `.claude/`.
2. **Likely runtime blocker:** the Scala version mismatch described in the summary. AWS docs show EMR 7.12.0 ships Spark 3.5.6-amzn-1 with Scala 2.12.18. The module builds Spark for Scala 2.13 (`for3Use2_13`, Spark 3.5.9). A jar built that way will probably fail on EMR's Scala 2.12 Spark runtime. Not verified by running.
3. The guard allowlist does not match the routing docs. `/run-pipeline` and `docs/agents.md` route bounded runs to `deploy-engineer`, but the guard lets `deploy-engineer` run only `scripts/(plan|deploy|rollback|smoke-test).sh`. It cannot run `run-bounded-pipeline.sh` or `run-bounded-spark.sh`, so in practice the human runs them.
4. Remaining runtime-bound gaps:
   - A SIGKILL of the script, a lost network, or an interruption during the `create-cluster` call skips the client-side bound.
   - Provisioning and bootstrapping are not covered by the step timeout.
   - The step timeout depends on GNU `timeout` being on the EMR master. command-runner runs arbitrary commands (AWS docs), but this was not tested on a cluster.
5. The empty-output check and the run happen at different moments, so a write to the output root in between would not be caught. If the step is killed, partial output may remain; it is never deleted, and the next attempt needs a new output root.
6. Pre-existing defect, outside this order, not fixed: `scripts/run-bounded-pipeline.sh` line 408 expands `"${sec_args[@]}"` while it may be empty. Under macOS `/bin/bash` 3.2 with `set -u` that aborts with "unbound variable" (reproduced: `/bin/bash -c 'set -u; a=(); printf "[%s]\n" "${a[@]}"'` gives `a[@]: unbound variable`). In execute mode with `SC_EMR_SECURITY_CONFIG` unset, the Hadoop script would abort before `create-cluster`, which fails safe. The new script uses the guarded form. A one-line fix to the Hadoop script needs its own work order.
7. `/bin/bash` here is 3.2. Both new scripts are written for and tested on it. The test script removes its own `mktemp` directory (`rm -rf`), the same pattern as the existing timeout test. The run script itself has no `rm`.

MANUAL ACTION REQUIRED:
1. Human: decide the Scala runtime problem (RISKS 2) before any EMR Spark run.
2. Human: to authorize a run, write and commit `docs/agent-runs/phase-06/human-gate-emr-spark-run.md` with the key lines listed under Design. Until then, the run stays NOT RUN, deferred to after Phase 14.
3. Human or a Terraform phase: provide the EMR service role, instance profile, subnet, log bucket and S3 bucket (no Terraform environment exists), and upload the jar, inputs and configs. The script does none of this.
4. The human runs `--execute`; no agent does.

BLOCKED-ON OWNER:
- spark-engineer and build-engineer (human decision needed): make the cluster jar compatible with EMR's Spark runtime, which is Scala 2.12.18 on emr-7.12.0. Also confirm the P6-WO-04 cluster entry point's class name, flags, manifest file name, and whether it reads config from local paths or S3.
- factory-engineer (human ratification needed): optionally add `scripts/run-bounded-pipeline.sh` and `scripts/run-bounded-spark.sh` to the `deploy-engineer` allowlist in `guard-dangerous.sh`, so the routing docs match the guard (RISKS 3).

BLOCKED-ON EVIDENCE:
- `sbt check` not run (forbidden by the work order; no Scala or build file changed). The orchestrator runs it in P6-WO-09.
- No EMR run evidence: the approval record is absent, and the Scala compatibility is unresolved.

NEXT GATE: Format, validate, plan, script syntax checks, security scan, human approval (role gate). Specifically: code-reviewer review of `scripts/run-bounded-spark.sh` and `scripts/emr/test-run-bounded-spark.sh`; then the human gate `docs/agent-runs/phase-06/human-gate-emr-spark-run.md` before any `--execute`.
