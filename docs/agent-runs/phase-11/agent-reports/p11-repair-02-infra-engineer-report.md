# P11-REPAIR-02 infra-engineer report (finding P11-R1-16)

Saved by the orchestrator from the agent's final report (2026-11-16); the agent's full text is summarized field by field below, with its command results and residuals kept. Orchestrator rerun of the offline gates: `../verification/p11-repair-02/script-gates.log` (bash -n 0, shellcheck 0, test-run-bounded-pipeline.sh "PASS: 22 checks", test-timeout-cleanup.sh PASS). Diff: `../verification/p11-repair-02/diff.patch`.

```text
STATUS: DONE
OWNER: infra-engineer
WORK ORDER: P11-REPAIR-02. Close P11-R1-16 (MINOR): make the runtime bound in scripts/run-bounded-pipeline.sh hold on the EMR side as far as the script can, keep the client-side bound, refuse --execute when the server-side bound cannot be set, state the Phase 12 residual. scripts/** only; no sbt, AWS, terraform or --execute.

FILES CREATED: scripts/emr/test-run-bounded-pipeline.sh (offline regression test, 22 checks, no AWS call)
FILES MODIFIED: scripts/run-bounded-pipeline.sh; scripts/emr/README.md ("Limits" section rewritten)

BEFORE: one CUSTOM_JAR step and --auto-terminate, no auto-termination policy, no step timeout; the bound came only from the polling loop and an EXIT/INT/TERM trap, so a SIGKILL, lost network, or a signal during create-cluster left a hung step and its cluster running with no limit.
AFTER:
1. EMR-side step timeout: the single step is a command-runner.jar step running `timeout --kill-after=60 <STEP_TIMEOUT_SECONDS> bash -c "$STEP_SCRIPT" ...` (constant script; jar URI, main class and driver args passed positionally, never as shell text; jar copy inside the timeout); ActionOnFailure=TERMINATE_CLUSTER kept. New --step-timeout-minutes (1 to max-minutes - 1; default max-minutes - 10 when > 10, else max-minutes - 1; 20 min at the 30-min default). --max-minutes must be >= 2.
2. EMR-side idle auto-termination: --auto-termination-policy IdleTimeout=min(600, max-minutes*60) plus --auto-terminate.
3. Refusals: SC_EMR_RELEASE below emr-6.14.0 refused in every mode before any AWS call; a CLI without --auto-termination-policy fails create-cluster before a cluster exists.
4. Read-back after create-cluster (verify_server_side_bounds, read-only): IdleTimeout equals the plan, Cluster.AutoTerminate true, exactly one step whose args start `timeout --kill-after=60 <secs>`; any mismatch stops the run and the EXIT trap terminates the created cluster.
5. Tags BoundMaxMinutes, BoundStepTimeoutMinutes, BoundDeadlineUtc for a Phase 12 reaper; run-summary.json gains serverSideBounds.
6. Client-side bound unchanged (cleanup() and BOUND_EXCEEDED byte-identical; test-timeout-cleanup.sh still passes).
7. Two existing bugs fixed: `jq -n --args ... "${DRIVER_ARGS[@]}"` failed on driver args starting with `--` ("jq: Unknown option --output-root", exit 2), so every --execute run would have stopped before create-cluster; argv now passed NUL-separated to `jq -Rs`. `"${sec_args[@]}"` with an empty array under set -u failed on bash 3.2; now `${sec_args[@]+"${sec_args[@]}"}`.

COMMANDS RUN: bash -n on the three scripts (0); shellcheck 0.11.0 (0; one earlier run exited 1 on SC2016 info notices, now disabled with a reason); dry run `bash scripts/run-bounded-pipeline.sh --env dev --snapshot snapshot-2026-11-05` (0); test-run-bounded-pipeline.sh (exit 1 three times during development, then 0); the same new test against the HEAD script (exit 1 as expected: fails before, passes after); test-timeout-cleanup.sh (0); test-run-bounded-spark.sh (0, "PASS: 58 checks; no AWS CLI call was made"); demonstrations of the two old bugs (exit 2, exit 127); git status/diff (0); read-only AWS documentation lookups via the aws-docs MCP. No AWS account call, no terraform, no sbt, no --execute.

TEST RESULTS: sbt check not run (forbidden by the work order; no Scala source changed). Offline: "PASS: 22 checks (server-side step timeout and idle auto-termination are planned, built and verified; no AWS call)" covering dry-run output at defaults, --max-minutes 5 and --step-timeout-minutes 15; six refusals plus emr-6.14.0 accepted; steps.json built by the production code; the production STEP_SCRIPT run locally with aws/hadoop doubles (argv unchanged, no glob expansion, `$(touch PWNED)` not run, existing node jar refused); a hung step ended by timeout (exit 124); verify_server_side_bounds in eight pass/fail cases.

VALIDATION RESULTS: bash -n and shellcheck clean. Dry-run output now includes:
  server-side bound: step timeout 20 min (1200s, kill after +60s; ActionOnFailure=TERMINATE_CLUSTER)
  server-side bound: --auto-termination-policy IdleTimeout=600 (idle seconds) and --auto-terminate
  client-side bound: wall clock 30 min from create-cluster (polling loop and EXIT/INT/TERM trap)
terraform fmt/validate/plan not applicable (no infra/terraform/**). Own paths only: M scripts/emr/README.md, M scripts/run-bounded-pipeline.sh, ?? scripts/emr/test-run-bounded-pipeline.sh.

ASSUMPTIONS: 1. EMR accepts --auto-terminate with --auto-termination-policy (not testable without AWS; a rejection fails before any cluster exists). 2. The policy can be read back right after create-cluster (a race stops the run and terminates the cluster). 3. CLI prints Cluster.AutoTerminate as True (true also accepted). 4. `hadoop jar` treats the class word as the main class only while the assembly manifest has no Main-Class (true today: two mains in modules/hadoop). 5. EMR master image has GNU timeout, bash, aws. 6. PROVISIONING_ALLOWANCE_MINUTES=10 is an estimate. 7. If the driver does local work longer than IdleTimeout between MapReduce jobs, EMR terminates mid-run (run fails, no added cost).

RISKS: no hook block. Not covered on the EMR side: provisioning/bootstrap time, and the gap between --max-minutes and the EMR-side worst case (provisioning + step timeout + 60 s + termination). The idle policy needs network reach to the auto-termination endpoint (fails silently with an API Gateway interface endpoint with private DNS or without outbound 9443); the step timeout still fires. The step mechanism changed (command-runner + hadoop jar) and has never run on EMR. run-bounded-spark.sh still has a client-side-only bound (not changed; outside the finding).

MANUAL ACTION REQUIRED: human review of the script diff and the new test. Before any Phase 12 --execute, the approval record should reflect the new EMR-side worst case and the default step timeout. Phase 12 residual (Terraform, human plan review and apply): (a) a server-side wall-clock reaper terminating tagged clusters past BoundDeadlineUtc; (b) least-privilege operator IAM (RunJobFlow, Put/GetAutoTerminationPolicy, DescribeCluster, ListSteps, TerminateJobFlows scoped by tag/ARN; iam:PassRole limited); (c) VPC/security groups allowing the auto-termination metrics endpoint; (d) an AWS Budgets alert or action; (e) optionally the same bounds for run-bounded-spark.sh.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: sbt check not run (forbidden); no live EMR evidence for assumptions 1-5 (first approved Phase 12 run must confirm the read-back and a forced step timeout).
NEXT GATE: code-reviewer re-review of P11-R1-16, then human approval; Terraform validate/plan and the reaper at the Phase 12 gate.
```
