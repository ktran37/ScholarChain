# P13-WO-02: infra-engineer report (saved by the orchestrator)

Saved by the orchestrator from the agent's final message (2026-11-17T13:11Z); subagents cannot write report files. Text as returned, reflowed into Markdown; nothing added except this header and the orchestrator notes at the end.

STATUS: PARTIAL. All six items of P13-WO-02 are built, tested and mutation-checked, and the real local smoke test passed. PARTIAL only because `sbt check` and the full `scripts/check.sh` run belong to P13-WO-04 (rule 6; role law 8), as in P13-WO-01.

OWNER: infra-engineer

WORK ORDER: P13-WO-02. run-experiment.sh (D5), archive-evidence.sh (D6), the local smoke test (D10), scripts/README.md (D11), offline tests and mutation runs; gap check of README Phase 13 work-order items 3, 4 and 6. $0 AWS, no apply, no push, no docker, no `sbt check`.

## FILES CREATED (mode +x where run directly)
- scripts/run-experiment.sh
- scripts/experiment-manifest.schema.json
- scripts/lib/json-schema-subset.jq: a jq validator for the schema's keyword subset; any other keyword in the schema is reported, never ignored
- scripts/archive-evidence.sh
- scripts/README.md
- scripts/test/smoke-local.sh (not picked up by run-all.sh)
- scripts/test/mutants.sh: a committed mutation harness anyone can rerun (see RISKS)
- scripts/test/test-run-experiment.sh
- scripts/test/test-archive-evidence.sh
- scripts/test/fixtures/experiment-manifest.fixture.json
- scripts/test/fixtures/experiment-fixture-command.sh
- Generated, gitignored: target/p13-wo-02/** and target/check/20261117T130313Z/

## FILES MODIFIED (on top of P13-WO-01)
- scripts/smoke-test.sh: new local target `--local-base-url http://127.0.0.1|localhost:<port>` with `--local-token-file`. The token file is parsed as in auth/Auth.scala:105-129. Refused: a file inside the repo, a symlink, the placeholder, more than one token line, a malformed token, and any mix with --env, --secret-id, --base-url or --deployer-profile. The CloudFront redirect step prints SKIPPED for the local target. New query options: --question, --year-from, --year-to, --topic (repeatable), --no-topic; retrieval stays fixed at 10/5/2. Exit codes documented. Every deployed-target behaviour unchanged; `--token-file` still refused.
- scripts/check.sh: new step `smoke-local` right after sbt-check (`timeout 2400 bash scripts/test/smoke-local.sh --build`); 13 steps.
- scripts/plan.sh and scripts/lib/common.sh (item 3): masked account, Region, IAM and stateful-resource summary, and the plan record.
- scripts/deploy.sh (item 4): deployment.json records `region`.
- scripts/run-bounded-pipeline.sh (item 6): the workflow run-summary.json gains gitSha, region, stateMachineArn, configuration, runIds and outputs; the direct summary gains engine and gitSha.
- scripts/run-bounded-pipeline.sh and scripts/run-bounded-spark.sh (rule 2): every AWS CLI call goes through an `aws` function that runs the real executable under `timeout --foreground` (120 s, or 2400 s for `aws emr wait`); the existence check is `type -P aws`.
- Fakes: scripts/test/fakes/curl serves loopback http:// URLs as the service; scripts/test/fakes/aws handles an `s3 cp --recursive` upload and FAKE_S3_UPLOAD_RC.
- Tests: test-smoke-test.sh, test-check.sh, test-plan.sh, test-deploy.sh, scripts/emr/test-run-bounded-pipeline-workflow.sh, scripts/emr/test-run-bounded-spark.sh (its sourced section honours SC_TEST_SCRIPTS_SRC).
- infra/terraform/**: not changed.

## GAP CHECK (items 3, 4 and 6)
Item 3, plan.sh:
- Plan file: plan.sh:122, saved by the plan at :154 (present before).
- Plan checksum: plan.sh:165, printed at :168 (present before).
- Commit SHA: plan.sh:169 (present before).
- Target account and Region: gap, closed. Account masked to `********<last 4>` from the existing sts ARN (common.sh:243-252, no extra call). Region read at plan.sh:166, printed at :170.
- Add/change/destroy: common.sh:283 plan_summary (present before).
- IAM and stateful-resource summary: gap, closed. Types at common.sh:259, function plan_sensitive_changes at common.sh:267, called at plan.sh:163.
- No plan record file existed: gap, closed. plan.sh:173-193 writes `<base>.plan-record.json` (plan-record-v1) with all of the above and `applied: false`.
- Never applies: plan.sh:208; the test calls `no_apply`. Tests: test-plan.sh:37-68.

Item 4, deploy.sh:
- Dirty tree refused: deploy.sh:141-143 (present before). Approved checksum: deploy.sh:151-153 (present before).
- Image digest: deploy.sh:304-307, the ECR digest of an immutable tag (`image_tag_mutability = "IMMUTABLE"`, infra/terraform/modules/runtime/main.tf:70).
- Revisions: verified at deploy.sh:320-335, recorded at :344-349.
- Gap: Region not recorded; closed at deploy.sh:346-347. Test: test-deploy.sh:111-114 (also checks the exact digest).

Item 6, run-bounded-pipeline.sh:
- Direct engine: already recorded snapshot, runId, clusterId, outputUri, Region and bounds (:854); gitSha added.
- Workflow engine: had only the snapshot and the execution ARN. Gaps closed at :563-569: gitSha, Region, state machine, configuration (instance type, nodes, minutes, execution timeout, steps, jar keys, execution-input.json), runIds (execution ARN, Hadoop run ID), outputs (output root, Hadoop run URI, manifest).
- Tests: test-run-bounded-pipeline-workflow.sh:87-95; timeouts tested at :66 there and at test-run-bounded-spark.sh:212-222.

## COMMANDS RUN (exit status; single commands; logs under target/p13-wo-02/)
- `bash scripts/test/test-smoke-test.sh`: 0 (56 checks)
- `bash scripts/test/smoke-local.sh --jar target/package/a460bb8…-dirty/jars/scholarchain-services-assembly-0.1.0-SNAPSHOT.jar --report-dir target/p13-wo-02/smoke-local`: 0
- `pgrep -fl scholarchain-services-assembly`: 1 (no process left)
- `bash scripts/test/test-check.sh`: 0 (28), after fixing its own over-strict shellcheck-order assertion
- `bash scripts/test/test-run-experiment.sh`: 0 (33)
- `bash scripts/test/test-archive-evidence.sh`: two failures in the test, not the script (a 13-digit number matched the substring check; state files placed where nothing gathers them); after fixing the test: 0 (18)
- `bash scripts/test/test-plan.sh`: 0 (41)
- `bash scripts/test/run-all.sh target/p13-wo-02/run-all`: 1 (the test-check assertion above), then 0 inside check.sh
- `bash scripts/check.sh --only shell-syntax --only shell-lint`: 1 (SC2016 info, SC2034 warning), fixed; rerun 3 (partial, both PASSED)
- `bash scripts/test/mutants.sh --log-dir target/p13-wo-02/mutants`: 0
- `bash scripts/check.sh --skip sbt-check --skip smoke-local`: 3 (partial by design)
- Hygiene greps in scripts/: only 111122223333 and 127311923021; no e-mail addresses
- `chmod +x` on the 7 new executable files: 0

## TEST RESULTS
Real local smoke run (token never printed). Jar target/package/a460bb8df9e6e12eba65f514e0e784edf5de4975-dirty/jars/scholarchain-services-assembly-0.1.0-SNAPSHOT.jar, sha256 5cd88f5931f07828bffa7b37eb050dcfbdb74894faab5bd117e1af84c4b577a2, HEAD a460bb8 (tree dirty). Service pid 51080 on 127.0.0.1:59696. Fixture load: rule services-fixture-load/2, runId run-9e35908d2405e70f02d7e11b7fb56137, sourceVersion snapshot-2026-11-05, 631 nodes, 750 relationships, 1619 items, 368 semantic summaries.

| Step | Request | Status |
|---|---|---|
| HTTP redirect | (CloudFront only) | SKIPPED for the local target |
| Health | GET /healthz | 200 (UP) |
| Readiness | GET /readyz | 200 (READY; all 8 checks ok) |
| Query | POST /v1/query, Idempotency-Key, "Who are the coauthors of Randal E. Bryant between 1996 and 2009?", constraints {yearFrom 1996, yearTo 2009}, retrieval {graphLimit 10, vectorLimit 5, maxPathDepth 2} | 200 |
| Evidence | GET /v1/evidence/ev-identity-resolution-21b51d6454d2f79520434307e3af9d33 | 200 |
| Replay | POST /v1/query, same key and body | 200, Idempotency-Replayed: true, same queryId |
| Error path | POST /v1/query without a token | 401 UNAUTHENTICATED |

queryId qry-179491911083540efe29dde54f415, researcher orcid:0000-0001-5024-6613; claims 1-3 VERIFIED with evidence IDs, including ev-coauthor-edge-d6d61083e3a8ebcba9f3251c5d65577a. "the token is in none of the files under the report directory"; "local smoke test passed against the real services process"; service stopped (pgrep: none). No BLOCKED-ON service-engineer.

run-all inside check.sh (target/check/20261117T130313Z/13-script-tests.log): 16 files, 0 failed. New or changed: test-archive-evidence 18, test-check 28, test-plan 41, test-run-experiment 33, test-smoke-test 56, test-run-bounded-pipeline-workflow 31, test-run-bounded-spark 59. Unchanged and passing: test-cleanup 37, test-common 72, test-deploy 72, test-package 24, test-rollback 50, test-run-batch-task 27, test-terraform-offline 48 runs, test-run-bounded-pipeline 36, test-timeout-cleanup PASS.

Mutation runs (target/p13-wo-02/mutants.log): every baseline passed; 40 of 40 mutants applied once and killed: S1-S6 smoke local target; C1-C2 check.sh smoke-local step; E1-E12 run-experiment.sh (retry, no timeout, query bound, cost, git-sha binding, schema validator); A1-A10 archive-evidence.sh (ELB account, redaction, AROA IDs, tfstate, .terraform, absent items, non-empty --out, upload overwrite, path redaction, plan.json); P1-P4 plan record, masking, stateful list; D1 deploy Region; R1-R3 and Q1-Q2 pipeline fields and AWS call timeouts.

`sbt check`: not run (P13-WO-04).

## VALIDATION RESULTS
- check.sh partial run, exit 3: agent-files, json-config, shell-syntax, shell-lint (41 files plus hooks at -S warning), datasets, terraform-fmt, terraform-init, terraform-validate, terraform-test (13 s), trivy, script-tests (80 s) PASSED; sbt-check and smoke-local SKIPPED. Last line "check.sh: PARTIAL RUN - NOT A PASS (skipped: sbt-check smoke-local; logs target/check/20261117T130313Z)".
- Terraform unchanged; all green inside that run.
- Hygiene: no account-like number other than 111122223333 (documentation example) and 127311923021 (AWS's public ELB account); no e-mail address.

## ASSUMPTIONS
1. "Who are the coauthors of Randal E. Bryant between 1996 and 2009?" counts as the bounded collaboration query; it is the fixture-backed question from services' TestKit; the deployed default question has no fixture topic.
2. "Target account" is met by the masked form `********<last 4>`, because rule 2 forbids account IDs in output.
3. run-experiment.sh adds two record keys beyond the work order: `git-sha` binds the approved code (HEAD may differ from it only under docs/agent-runs/, as in deploy.sh); `max-cost-usd` must be at least costBoundUsd, which is capped at 25 (the course cap).
4. maxTotalQueries is enforced by the experiment command; the runner passes it in, checks `<outputDir>/counters.json` totalQueries afterwards (exit 5 if missing or over the bound), and relies on the wall-clock timeout as the hard stop.
5. archive-evidence.sh never copies plan JSON (it can hold sensitive values) but copies the plan text log. A --metrics file outside the repo is listed by basename only.
6. check.sh's smoke-local step uses `--build` (a fresh `sbt services/assembly`), so the jar matches the source sbt-check just checked and a clean checkout works.
7. The AWS-call timeouts in the two EMR scripts go beyond the item 6 text, under rule 2; P13-WO-01 had not covered them.
8. Item 4's "deployed image digests" is met by the ECR digest of an IMMUTABLE tag plus the task-definition and running-task checks.

## RISKS
- Guard blocks, verbatim, none worked around: (1) Write of target/p13-wo-02/lint.sh: "BLOCKED by .claude/hooks/guard-dangerous.sh What: infra-engineer may not write target/p13-wo-02/lint.sh (outside its owned territory) Why: One artifact class has exactly one owning agent; infra-engineer owns only: ^(infra/terraform/|scripts/|\.github/workflows/)"; (2) the same block for a scratchpad path; (3) a Bash grep over deploy.sh whose pattern contained the apply command text: "BLOCKED by .claude/hooks/guard-dangerous.sh What: terraform apply/destroy (or wrapper or -auto-approve) Why: Only a human, after reviewing the plan and cost, may change live infrastructure." Read tool used instead.
- The orchestrator's instruction to put helper scripts under target/p13-wo-02/ could not be followed (guard territory). Lint ran through check.sh's own steps; mutation runs are in the committed scripts/test/mutants.sh, a new artifact for the reviewer to accept or reject.
- The smoke run used the -dirty a460bb8 package jar. No modules/ file changed in Phase 13, but a clean-commit jar run is P13-WO-04's. check.sh's `smoke-local --build` path has not run yet (needs sbt).
- smoke-test.sh's token-file parsing re-implements Auth.scala's rule in bash; trimming can differ for exotic whitespace.
- The exclusion rules are heuristics (names containing token, secret or credential, *.pem, *.key) and may exclude a harmless file; every exclusion is listed in INDEX.md. The redaction can also mask a non-account 12-digit number.
- check.sh is now 13 steps and adds an sbt assembly plus a JVM start (about a minute). The hooks still have info-level shellcheck findings (factory-engineer's; unchanged).
- Cost: $0.

## MANUAL ACTION REQUIRED
- The human confirms assumptions 1, 2, 3 and 6.
- Orchestrator, P13-WO-04: full `scripts/check.sh` (including smoke-local --build) and `sbt check` of record, `scripts/package.sh` from a clean commit; optionally rerun `bash scripts/test/mutants.sh`.
- documentation-engineer, P13-WO-03: the root README subsection.

BLOCKED-ON OWNER: none. BLOCKED-ON EVIDENCE: the `sbt check` of record and the full `scripts/check.sh` run (P13-WO-04, by design).

NEXT GATE: P13-WO-03 and P13-WO-04, then P13-WO-05, then the human gate.

---

Orchestrator notes:
- The first call of this order (a chained tool-version probe) stalled 15 minutes on a permission prompt; the orchestrator stopped the agent at 11:30Z, ran the same read-only probe and resumed it with the output and a one-command-per-call rule.
- Copies of the evidence are in `../verification/p13-wo-02/` (smoke-local.log, smoke-test.out, smoke-local.json, mutants.log, check-partial.log, check-partial-summary.txt). The only 12-digit-plus numbers in them are inside the query ID `qry-179491911083540…`; no token.
