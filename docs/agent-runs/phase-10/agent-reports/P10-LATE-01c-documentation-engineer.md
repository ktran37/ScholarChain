# P10-LATE-01c documentation-engineer report (assembled by the orchestrator, 2026-11-28)

STATUS: DONE
OWNER: documentation-engineer
WORK ORDER: P10-LATE-01c (`../work-orders/P10-LATE-01c-documentation-engineer.md`). Record the third ECS service (graph, added 2026-11-28 by late fix P10-LATE-01) in `README.md` (top part) and `docs/**` from the P10-LATE-01a and 01b reports and the round-1 review: defined in Terraform and tested offline only, not deployed or measured live; Phase 15 and 16 results stay as recorded on the two-service shape. Prose only.

FILES CREATED: none in the repository (scratch link checker and pre-edit copies in the session scratchpad).

FILES MODIFIED (`git diff --stat`: 9 files, 53 insertions, 16 deletions):
- `README.md` (top part only): architecture mermaid gains `CF -->|"/v1/graph/*"| GR[...]` (Terraform only, not deployed) and `GR --> NEP`; a sentence on the late fix, role switch, ALB rule, offline-only status, and that AWS results are from the two-service shape; the "Local service" environment row adds optional `SCHOLARCHAIN_SERVICES_ROLE`; the deploy and smoke paragraph notes the graph checks and smoke step 4b (offline only); Known limitations "Deployment shape" rewritten (three ECS services in Terraform: API, graph, embedding worker; vector retrieval and synthesis stay in the API service; not deployed; live minimum gate not shown; shared runtime task role); D11 rewritten the same way and stays "partial".
- `docs/architecture.md`: section 4 paragraph "Defined in Terraform since 2026-11-28, not deployed [DESIGN]"; optional-components row (graph retrieval [DESIGN]); section 6 alarm counts marked as of the deployed stack, three graph alarms named; section 7 graph row (CPU 60 %, 1 to 2 tasks, p95 alarm 5 s; not deployed); section 8 known-limit bullet.
- `docs/rest-api.md`: section 2 "Service role" paragraph (values, route sets, 404 `ROUTE_NOT_FOUND`, ALB routing, offline only, review finding 1 / C1); section 3 `started` line `role` key; startup table "Service role" row with the exact refusal text; check order mode, role, config, token, bind, probe; four link references.
- `docs/api-reference.md`: "Which process serves a route" paragraph.
- `docs/demo-script.md` section 3: idle cost marked as measured on the two-service shape; graph service about $0.0167 per hour, $0.40 per day at one task, up to about $0.0333 per hour at two, alarms and target group not priced; smoke step 4b never run live.
- `docs/runbook.md` section 3: graph smoke, deploy and rollback checks offline only; 503 until graph tasks are healthy; the "no researcher" smoke failure (review findings 6 and 8).
- `docs/service-limits.md`: section 4.7 P10-LATE-01 note (Fargate figures rise by up to 0.5 vCPU, derived 7.5 if everything runs at once; a rolling graph deployment not counted; line citations are to `0571b51`); section 5 qualifier; link `[p10l01b]`.
- `docs/threat-model.md` section 4.4: residual-risk bullet (graph task holds every API grant; deployer `ecs:DescribeServices` widened; review findings 2 and 3).
- `docs/experiments.md`: section 6 item 8 dated addendum (every run used the single API service; the graph service exists in Terraform only, no live scaling evidence); section 3 scaling row "As run:" prefix and a P10-LATE-01 sentence.

COMMANDS RUN (each exit 0): reads of the work order, evidence and docs; `git diff` and `git show HEAD:` fact checks (`enum ServiceRole`, `def forRole`, `def role`, `def startedLine`, the observability alarm keys, listener `priority = 10`, `graph_max_tasks <= 3`); Edit tool and `python3` unique-match replacements; `python3 -I <scratchpad>/tools/linkcheck.py` over the 9 files; `bash scripts/test/test-doc-citations.sh`; `git diff --stat -- README.md docs/`.

TEST RESULTS: test-doc-citations "PASS: 3 checks (infra/terraform/README.md deployment-role citations; read-only)". sbt not run (prose only).

VALIDATION RESULTS: link check "links checked: 47, broken: 0"; cost arithmetic 0.25 x $0.03238 + 1 x $0.00356 + $0.005 = $0.016655 per hour, $0.40 per day, $0.0333 at two tasks; mermaid not machine-checked (`mmdc` not installed); no documented command added or changed.

ASSUMPTIONS: README.md:2127-2128 and :3366 are course text below "# Course assignment (kept for reference)" and stay unchanged (they state requirements, not status); README.md:179 and docs/demo-script.md:46 unchanged (role `all` is the default); "minimum-gate status" means the Deployment shape limitation and D11; the untracked evidence under `docs/agent-runs/phase-10/` must be in the same commit for the links to resolve.

RISKS: `reports/final/final-report.md` (lines 284, 435, 452: "two ECS services", "One API service") is not updated (outside this work order's paths; accurate as history); `docs/service-limits.md` citations to `runtime/main.tf` and `course.tfvars:42` are correct at `0571b51` but moved in the uncommitted tree (dated note in 4.7); rest-api.md states that no deployed-path role test existed at review round 1, which stays true as history once C1 lands. No hook or permission block.

MANUAL ACTION REQUIRED: none for the documentation.

BLOCKED-ON OWNER: none. BLOCKED-ON EVIDENCE: no live evidence for the graph service exists; the docs claim nothing live.

NEXT GATE: orchestrator evidence review, code-reviewer re-review of P10-LATE-01, the human's approval before merge.

## Round 2 (2026-11-28): code-reviewer round 2, finding 1

STATUS: DONE. FILES MODIFIED: `docs/rest-api.md` section 2 "Service role": the sentence "At code review round 1 no test composed the role on the deployed composition path ([p10late01rev] finding 1, condition C1)." is replaced by "The deployed composition path is covered by `ServiceRoleDeployedSpec` ([roledeployedspec]): it composes through `DeployedComposition.compose` with `Access.Stub` for `api`, `graph` and `all`, and through `Startup.compose` in deployed mode, with local stubs and no AWS call. It was added in round 3 and closed code review condition C1 ([p10late01a] "Round 3"; [p10late01rev] "Round 2 re-review")."; new link reference `[roledeployedspec]`. A grep for the old `.p10-late-01b` gate-log path over the 9 changed files found no match (exit 1). Link check over `docs/rest-api.md`: "links checked: 7, broken: 0". No hook block, no sbt, no commit.
