# P10-LATE-01 code-reviewer, round 1 (assembled by the orchestrator, 2026-11-28)

Scope: P10-LATE-01a (service role switch) and P10-LATE-01b (graph ECS service, ALB rule, scripts), uncommitted on `graph-service-late-fix` against HEAD `0571b51`.

## Verdict: APPROVE WITH CONDITIONS

The role switch and the ALB, Terraform and script changes are correct. No blocking defect and no ownership violation. Five conditions before merge (C1 to C5). The most important gap: nothing tests the role on the deployed composition path, which is the path ECS runs.

## Checked and correct

- Role filtering (`modules/services/.../api/Routes.scala:70-78`): an unserved route is removed from the router, so `Router.dispatch` gives `unmatched`, 404 `ROUTE_NOT_FOUND` (`http/Router.scala:80-81`); a matching path with another method is 404 in a role that does not serve it, not 405 with `Allow`; unauthenticated requests to unserved routes get 404 before any auth check, like an unknown route. The wire spec compares the whole body (minus IDs), the header key set, the absence of `Allow` and the `route: unmatched` log line.
- Role `all`: `forRole(all)` returns `Routes.all` unchanged; unset or empty means `all`; the only change is the `role` field in `started`. Parsing is case-sensitive, untrimmed, after mode and before config.
- ALB rule (`infra/terraform/modules/runtime/main.tf:765-779`): `/v1/graph/*` covers both graph routes with or without a query string; with percent-encoded IDs only the part after `/v1/graph/` is encoded, so the rule matches whether the ALB compares the raw or decoded path. Misroutes fail closed because both sides filter (`/v1/gr%61ph/...` to the API, 404; `/v1/graph/../query` to graph, 404; `/v1/graph` to the API, 404 as today). The default action stays on the API target group (`runtime/tests/offline.tftest.hcl:717-728`).
- Graph ECS service, target group, scaling and alarm match the work order; both task definitions carry the role values; the graph environment equals the services environment except the role; it uses the runtime task role; three mutants each fail `graph_service` (`.p10-late-01b/fail-before-tf-*`).
- deploy.sh and rollback.sh wait for and check the graph service after the API with the same checks and refuse when graph outputs are missing. The rollback allowlist additions are necessary and minimal; a plan that replaces the graph service is still refused (tested).
- Report claims checked against logs: services 294 passed (`round2-check-test.log:108`); wire fail-before "Failed: Total 5, Failed 2" (`fail-before-wire.log:21`); "PASS: 134 terraform test runs" with exactly 10 image_tag changes (`test-terraform-offline.log:41-52,152`); `run-all rc=0`; smoke fail-before; cost $0.011655 + $0.005 = $0.0167/h, $0.40/day (`phase-15/verification/public-pricing-2026-11-20.md:13-14`).
- Ownership: every changed path belongs to the agent that changed it (`infra/terraform/README.md` is under `infra/terraform/**`). Root `README.md` and `docs/**` untouched. No secret material in the diff (fake ARNs, account 111122223333 only).

## Findings

1. MEDIUM. Nothing tests the role on the deployed path (`Main.scala:201`, `deployed/DeployedComposition.scala:300`, `:350`); every new role test composes in local mode (`ServiceRoleWireSpec.scala:38`, `ServiceRoleSpec.scala:116`). If `role = r` or `role = role` is dropped, the default `all` applies, all 294 tests pass, and on ECS both services serve every route; smoke step 4b still passes. A test is feasible: `DeployedCompositionSpec` already composes through `DeployedComposition.compose(w.config, Access.Stub, log)`. Owner: service-engineer.
2. MEDIUM (security change, human gate). Deployer IAM widening (`infra/terraform/modules/identity/main.tf:117`): `ecs:DescribeServices` now covers `[api_service_arn, graph_service_arn]`. Read-only, exactly these two ARNs, tested as the only `DescribeServices` statement. Acceptable, but the human reviews it in the plan. The Sid `ReadApiService` is now misleading (cosmetic).
3. LOW-MEDIUM. The recorded least-privilege limit is partly inaccurate (`runtime/main.tf` graph task comment about lines 590-596; `infra/terraform/README.md` scaling row). "Although it only reads the graph" is not true: role `graph` still builds the query workflow, the job store and the model clients (`withModels = true`, `DeployedComposition.scala:297`), and its readiness includes `model-clients` (`:336`); the grant list also omits S3 Get/Put, DynamoDB writes and Bedrock invoke. A future role built from that comment could break graph-task startup unless P10-LATE-01a optional item 5 is done first. Owner: infra-engineer.
4. LOW. Guard blocks not quoted verbatim in the assembled reports (law 7). Reviewer's view: switching to the Edit tool was legitimate, not a workaround (false positives on comment text; no secret read, no apply; Edit is the guard-policed tool, Bash writes are gap 1A). service-engineer's python and sed edits of Scala skipped the scalafmt hook (round-2 failure): a process note, not a violation.
5. LOW. Stale line citations in `scripts/smoke-test.sh:33-35`: the graph node route is now `Routes.scala:144-152`, and the `:102-112` evidence citation now points to other routes (evidence is 133-143). `test-doc-citations` covers only `infra/terraform/README.md`. Owner: infra-engineer.
6. LOW. The smoke test now requires a researcher in the answer (`scripts/smoke-test.sh:416`); if the deployed answer lists none, smoke fails after apply even with a healthy graph service. The Phase 15 live smoke answer had two `scid-v1:` researcher IDs; that such an ID resolves to a Researcher node has not been shown live, and `smoke-local.sh` was not run.
7. LOW. Gate logs untracked inside the Terraform tree (`infra/terraform/.p10-late-01b/`): move under `docs/agent-runs/phase-10/` or leave out of the commit.
8. INFO. `api-latency-p95` (observability main.tf about line 349, dimension `LoadBalancer` only) and the API p50/p95/p99 widget lines now include graph traffic. After the first apply `/v1/graph/*` returns 503 until the graph tasks are healthy. No refusal test for `graph_latency_p95_threshold_seconds`.

## Conditions before merge

- C1: F1, a deployed-composition role test (service-engineer).
- C2: F2, the human reviews the IAM widening in `scripts/plan.sh` output.
- C3: F3 and F5 rewording or fixes (infra-engineer).
- C4: the exact guard block messages in the assembled reports.
- C5: the orchestrator's `sbt check` passes, output pasted.

## Round 2 re-review (2026-11-28): APPROVE WITH CONDITIONS

C1 to C4 and F7 closed; the one blocking condition left is C5 (the final `sbt check` over the round-3 code, in progress at review time: `../verification/p10-late-01/sbt-check-final.log`).

- C1 closed: `ServiceRoleDeployedSpec.scala:86-98` composes through `DeployedComposition.compose(..., Access.Stub, role = ...)` for api, graph and all and checks the route table and wire behaviour; lines 100-114 cover `Startup.compose(env, log, Access.Stub)` in deployed mode. Fail-before logs match ("Failed: Total 2, Failed 2", `services-gates/round3-fail-before-A-deployedcomposition.log:41`; "Failed: Total 2, Failed 1", `round3-fail-before-B-startup.log:26`); pass "Passed: Total 296, Failed 0" (`round3-check-test.log:111`). The seam cannot weaken production: `Main.scala:222` calls `Startup.compose(sys.env, LogSink.stderr)`, no environment variable selects `access`, and the deployed refusals (`DeployedComposition.scala:292`) run whenever access is `Deployed`.
- C3 / F3 closed, and the round-1 list was wrong: `s3_put.runtime = []` (`runtime/main.tf:277`); `s3_get` and `s3_list` cover the three prefixes (`:247-251`, `:290-294`); write tables (`:213`); secrets api-token, anthropic, voyage (`:224`); Bedrock only when enabled (`:238`). The reviewer withdraws the S3 Put part of round-1 F3.
- C3 / F5 closed: every `api/Routes.scala` range in `scripts/smoke-test.sh` matches the current file.
- C3 / F2 closed: Sid `ReadRuntimeServices`, asserted by the identity test.
- C4 closed: verbatim block text in both reports; the move to the Edit tool was legitimate (both blocks were rules matching comment text, not blocked actions).
- F7 closed: `infra/terraform/` holds only `README.md`, `envs`, `modules`; logs under `../verification/p10-late-01/infra-gates/`.
- P10-LATE-01c: nothing claims a live graph deployment; numbers match the reports; the README course section (from HEAD `README.md:462`) is untouched.

Findings:
1. LOW: `docs/rest-api.md`, new paragraph after line 185, last sentence, still says no test composed the role on the deployed path at round 1 and cites only the local-mode specs; say C1 was closed by `ServiceRoleDeployedSpec` in round 3 (documentation-engineer; does not block).
2. LOW: the infra report names the moved folder `infra/terraform/.p10-late-01b/` (lines 7 and 48); add a relocation note (orchestrator).
3. INFO: the test seam is public; `Access.Stub` skips `DeployedRules.problems` (`DeployedComposition.scala:292`); no production caller passes it today and no test pins `Main` to the default.
4. INFO: README and docs link files under `docs/agent-runs/phase-10/` that are untracked; stage them by path in the same commit.
5. INFO: service-engineer ran `pkill -f` on its own wait-loop text (no sbt process killed); pattern kills are better avoided.
6. MANUAL: the deployer `ecs:DescribeServices` widening needs the human's review in the plan before apply.

Guard block on the reviewer's command, verbatim: "BLOCKED by .claude/hooks/guard-dangerous.sh What: command not on the code-reviewer read-only allowlist: grep -c \"\" .../sbt-check-round1.log Why: code-reviewer may run only git status, git diff, git log, git show, ls, and validate-agent-files.sh --all." Not retried. The reviewer did not verify the 4,996-test claim in `sbt-check-round1.log`.

## Report contract (as returned, round 1)

STATUS: DONE. OWNER: code-reviewer. FILES CREATED: none. FILES MODIFIED: none. COMMANDS RUN: `git diff` and `git show ... | grep` over the changed files, `ls` of several directories; files read with the Read tool. TEST RESULTS: not run (reviewer); read from logs as above. RISKS: guard blocks on the reviewer's own commands, verbatim: (a) "BLOCKED by .claude/hooks/guard-dangerous.sh What: piped command not allowed for code-reviewer: priority"; (b) "What: command not on the code-reviewer read-only allowlist: grep -n -E \"Failed"; (c) "What: command not on the code-reviewer read-only allowlist: tail -n 6 .../round2-check-test.log" (also tail on run-all.log and test-terraform-offline.log); (d) "What: piped command not allowed for code-reviewer: prefix"; (e) "What: compound, substituting, redirecting, or escaping command for code-reviewer"; (f) "What: piped command not allowed for code-reviewer: .[0:3]\"". None rephrased to get around the block. MANUAL ACTION REQUIRED: the human reviews the deployer DescribeServices widening and the services task-definition replacement in the plan, and decides later on a separate graph task role. NEXT GATE: owner fixes for C1 and C3, the orchestrator's `sbt check`, re-review, then the human's plan review and approval.
