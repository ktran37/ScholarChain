# Phase 14 repair 02: the prompts did not state the full output formats the decoder requires

**Defect (live evidence).** Smoke test 2026-11-19T08:03:43Z (sample question, image `0f7a9e8`): `POST /v1/query` HTTP 502 `MODEL_FAILURE` "the language model gave no usable output (MODEL_INVALID_OUTPUT)". Services log: three `PLAN_QUERY` calls to `claude-haiku-5-5`, each HTTP 200, `stopReason end_turn`, all rejected by `QueryPlanner.decode`. The violation codes were not logged.

**Diagnosis.** Orchestrator: planner rejection, rule unknown; routed P14-WO-02 to rag-engineer. rag-engineer found the work order's premise wrong: the deployed client sends no JSON schema (`structuredOutputs = false`, `DeployedComposition.scala:199`), so the model sees only the prompt, and planner prompt v1 never named `limit` nor stated the full 9-key format (proven by test); it returned STATUS PARTIAL with BLOCKED-ON OWNER service-engineer (a contract pin and the log line in `modules/services/**`). code-reviewer (`reviews/p14-wo-02-03-code-reviewer.md`, finding 1, MEDIUM) found the same gap, wider, in synthesis prompt v7.

**Human decisions.** "Fix it, keep stack up"; then "Yes, fix S1 first" (synthesis before the next deploy).

**Routed to (each through the orchestrator; agents did not call each other).**
- rag-engineer, P14-WO-02 (`work-orders/P14-WO-02-rag-engineer.md`): planner prompt v2 (rule 9: the exact 9-key format), `limit` accepted up to 100, `ModelFailureLog` (safe codes only). Report `agent-reports/p14-wo-02-rag-engineer-report.md`.
- service-engineer, P14-WO-03 (`work-orders/P14-WO-03-service-engineer.md`): the failure-log line on the service log for a failed query; contract pin for planner v2. Report `agent-reports/p14-wo-03-service-engineer-report.md`.
- rag-engineer, P14-WO-04 (`work-orders/P14-WO-04-rag-engineer.md`): synthesis prompt v8 (rule 11: the whole `rag-synthesis-output-v1` format; rule 3 names the real keys); stricter `FormatStatements` check. PARTIAL, BLOCKED-ON OWNER service-engineer and test-engineer for out-of-path pins. Report `agent-reports/p14-wo-04-rag-engineer-report.md`.
- service-engineer P14-WO-05a and test-engineer P14-WO-05b (`work-orders/P14-WO-05-06-08-orchestrator-copies.md`): the synthesis v8 pins in `explain-response.json` and adversarial `P9Repair06Spec`. Reports `agent-reports/p14-wo-05-pin-updates-reports.md`.
- documentation-engineer P14-WO-06: prompt ids in `docs/rest-api.md` and `docs/runtime-agents.md` (review condition C2). Report `agent-reports/p14-wo-06-documentation-engineer-report.md`.

**Fail-before.** P14-WO-02 conformance 4 of 11; P14-WO-03 services spec 4 of 5; P14-WO-04 conformance 4 of 10 (`verification/p14-wo-02-03/`, `verification/p14-wo-02-05-check/`).

**Validated by.** code-reviewer APPROVE WITH CONDITIONS twice (`reviews/p14-wo-02-03-code-reviewer.md`, `reviews/p14-wo-04-05-code-reviewer.md`); `scripts/check.sh` over the full tree ALL GATES PASSED, 4,673 tests, 0 failed (`verification/p14-wo-02-05-check/`).

**Fix commit.** `54260c8` ("phase-14 rag-engineer, service-engineer, test-engineer, documentation-engineer: prompts state the full output format").

**Applied.** Plan `cd5c23df…b5ff` (image tag only, 0 destructive, 0 IAM), record `human-gate-deploy-prompts-54260c8.md` (`91d1bc0`), `deploy.sh --push-image --skip-smoke --execute` by the human; revision `54260c8` (`services:4`) verified.

**Re-run in a fresh context (live).** Smoke 12:42:05Z: `PLAN_QUERY` OK first time (1.9 s; v1 had failed 3 of 3), then a store timeout (HTTP 504). Smoke 12:43:07Z: `PLAN_QUERY` OK, `EMBED_QUERY` OK, vector search OK, `SYNTHESIZE_ANSWER` OK first time (12.0 s), no failure-log line; the query was handed off (202) and the next blocker was the smoke script (repair-03). Smoke of record 13:01:55Z: PASSED with 3 verified claims.
